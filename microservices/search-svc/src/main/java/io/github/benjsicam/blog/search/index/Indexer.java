package io.github.benjsicam.blog.search.index;

import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.benjsicam.blog.proto.search.RecordType;
import io.github.benjsicam.blog.proto.search.SearchChange;
import io.github.benjsicam.blog.search.opensearch.BulkAction;
import io.github.benjsicam.blog.search.opensearch.BulkResult;
import io.github.benjsicam.blog.search.opensearch.OpenSearchUnavailableException;
import io.github.benjsicam.blog.search.query.RecordTypes;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/**
 * Keeps the index up to date with the services' records: it reads each service's feed in order, indexes the records
 * that changed, and acknowledges the changes it indexed, so that the feed keeps any it did not.
 *
 * <p>Each feed is followed by a thread of its own: it is read every poll interval while it is idle, at once again
 * while it has a backlog, and after a growing pause, up to {@link #MAX_BACKOFF}, while it or OpenSearch fails.
 */
public class Indexer implements SmartLifecycle {

    public static final int BATCH_SIZE = 500;

    public static final Duration MAX_BACKOFF = Duration.ofSeconds(30);

    private static final Logger log = LoggerFactory.getLogger(Indexer.class);

    private final SearchIndex index;

    private final List<Feed> feeds;

    private final Duration pollInterval;

    private final ObservationRegistry observations;

    private final List<Thread> threads = new ArrayList<>();

    private volatile boolean running;

    /**
     * While a new version of the index fills, the last change that the fill queued in each feed that has not passed it
     * yet. Guarded by this.
     */
    private Map<RecordType, Long> filling = new EnumMap<>(RecordType.class);

    public Indexer(SearchIndex index, List<Feed> feeds, Duration pollInterval, ObservationRegistry observations) {
        this.index = index;
        this.feeds = List.copyOf(feeds);
        this.pollInterval = pollInterval;
        this.observations = observations;
    }

    @Override
    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        Thread thread = new Thread(this::run, "indexer");
        thread.setDaemon(true);
        threads.add(thread);
        thread.start();
    }

    /** Stops indexing, once the batches being indexed are done. */
    @Override
    public void stop() {
        List<Thread> stopping;
        synchronized (this) {
            running = false;
            stopping = new ArrayList<>(threads);
            threads.clear();
        }
        for (Thread thread : stopping) {
            thread.interrupt();
        }
        for (Thread thread : stopping) {
            try {
                thread.join(Duration.ofSeconds(10));
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    /** Prepares the index, retrying until OpenSearch and the feeds answer, then follows every feed. */
    private void run() {
        Duration backoff = pollInterval;
        while (running) {
            try {
                prepare();
                break;
            } catch (RuntimeException exception) {
                log.atWarn().addKeyValue("retryInMs", backoff.toMillis()).setCause(exception)
                        .log("Failed to prepare the search index; retrying");
                if (!pause(backoff)) {
                    return;
                }
                backoff = longer(backoff);
            }
        }

        synchronized (this) {
            if (!running) {
                return;
            }
            for (Feed feed : feeds) {
                Thread thread = new Thread(() -> follow(feed), "indexer-" + RecordTypes.name(feed.type()));
                thread.setDaemon(true);
                threads.add(thread);
                thread.start();
            }
        }
    }

    /**
     * Prepares the index (see {@link SearchIndex#prepare}) and, when its version is to be filled, queues every record
     * of every feed again. A fill that a restart interrupted starts over: indexing a record twice changes nothing.
     */
    synchronized void prepare() {
        Observation.createNotStarted("search.prepare", observations)
                .contextualName("prepare " + index.name())
                .observe(() -> {
                    if (!index.prepare()) {
                        return;
                    }
                    Map<RecordType, Long> queued = new EnumMap<>(RecordType.class);
                    for (Feed feed : feeds) {
                        queued.put(feed.type(), feed.client().queueReindex());
                    }
                    filling = queued;
                    log.atInfo().addKeyValue("index", index.name()).log("Filling the search index with every record");
                });
    }

    /** Indexes a feed's changes until indexing stops. */
    private void follow(Feed feed) {
        Duration backoff = pollInterval;
        while (running) {
            int count;
            try {
                count = step(feed);
            } catch (RuntimeException exception) {
                if (!running) {
                    return;
                }
                log.atWarn().addKeyValue("feed", RecordTypes.name(feed.type()))
                        .addKeyValue("retryInMs", backoff.toMillis()).setCause(exception)
                        .log("Failed to index changes; retrying");

                // The index is gone (deleted by hand, a cluster restored empty): it is created and filled again
                if (exception instanceof OpenSearchUnavailableException unavailable && unavailable.hasStatus(404)) {
                    try {
                        prepare();
                    } catch (RuntimeException failure) {
                        log.atWarn().setCause(failure).log("Failed to prepare the search index");
                    }
                }
                if (!pause(backoff)) {
                    return;
                }
                backoff = longer(backoff);
                continue;
            }

            // A backlog: the next batch at once
            if (count < BATCH_SIZE && !pause(pollInterval)) {
                return;
            }
            backoff = pollInterval;
        }
    }

    /** Indexes a batch of a feed's changes, and returns how many it read. */
    int step(Feed feed) {
        List<SearchChange> changes = feed.client().listChanges(BATCH_SIZE);
        if (changes.isEmpty()) {
            passed(feed.type(), 0);
            return 0;
        }

        String name = RecordTypes.name(feed.type());
        Observation.createNotStarted("search.index", observations)
                .contextualName("index " + name)
                .highCardinalityKeyValue("app.search.changes", String.valueOf(changes.size()))
                .observe(() -> index(feed, name, changes));
        return changes.size();
    }

    private void index(Feed feed, String name, List<SearchChange> changes) {
        // One action per record, at its latest change: the record is the same in each of its changes, as it is now
        Map<String, SearchChange> latest = new LinkedHashMap<>();
        for (SearchChange change : changes) {
            SearchChange previous = latest.get(change.getId());
            if (previous == null || change.getSequence() > previous.getSequence()) {
                latest.put(change.getId(), change);
            }
        }

        List<BulkAction> actions = new ArrayList<>();
        for (SearchChange change : latest.values()) {
            IndexedDocument document = change.hasDocument() ? IndexedDocument.of(change.getDocument()) : null;
            actions.add(new BulkAction(IndexedDocument.documentId(name, change.getId()), change.getSequence(),
                    document));
        }

        BulkResult result = index.openSearch().bulk(index.writeAlias(), actions);
        if (!result.failed().isEmpty()) {
            // They stay in the feed, and are retried with the next batches
            log.atError().addKeyValue("feed", name).addKeyValue("count", result.failed().size())
                    .addKeyValue("errors", result.failures()).addKeyValue("ids", result.failed())
                    .log("Some records were not indexed");
        }

        Set<String> failed = new HashSet<>(result.failed());
        List<Long> acknowledged = new ArrayList<>();
        for (SearchChange change : changes) {
            if (!failed.contains(IndexedDocument.documentId(name, change.getId()))) {
                acknowledged.add(change.getSequence());
            }
        }

        // Should the acknowledgment fail, the changes are indexed again with the next batch, which changes nothing
        feed.client().ackChanges(acknowledged);

        if (acknowledged.size() == changes.size()) {
            passed(feed.type(), changes.get(0).getSequence());
        }
    }

    /**
     * Records that a feed's oldest pending change is now {@code lowest} (0 for none), and promotes the index once
     * every feed is past the changes its fill queued.
     */
    private synchronized void passed(RecordType type, long lowest) {
        Long last = filling.get(type);
        if (last == null || (lowest != 0 && lowest <= last)) {
            return;
        }
        filling.remove(type);
        if (!filling.isEmpty()) {
            return;
        }

        try {
            index.promote();
        } catch (RuntimeException exception) {
            // Tried again when a feed is next read
            filling.put(type, last);
            log.atWarn().setCause(exception).log("Failed to swap to the new search index");
        }
    }

    /** Waits, unless indexing stops meanwhile: false then. */
    private boolean pause(Duration duration) {
        try {
            Thread.sleep(duration);
            return running;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static Duration longer(Duration backoff) {
        Duration doubled = backoff.multipliedBy(2);
        return doubled.compareTo(MAX_BACKOFF) > 0 ? MAX_BACKOFF : doubled;
    }
}
