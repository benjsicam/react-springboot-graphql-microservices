package io.github.benjsicam.blog.search.index;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import io.github.benjsicam.blog.proto.search.HighlightPart;
import io.github.benjsicam.blog.proto.search.RecordType;
import io.github.benjsicam.blog.proto.search.SearchChange;
import io.github.benjsicam.blog.proto.search.SearchDocument;
import io.github.benjsicam.blog.proto.search.SearchHit;
import io.github.benjsicam.blog.proto.search.SearchInput;
import io.github.benjsicam.blog.proto.search.SearchPayload;
import io.github.benjsicam.blog.proto.search.SearchServiceGrpc;
import io.github.benjsicam.blog.proto.search.SearchSort;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.grpc.test.autoconfigure.LocalGrpcServerPort;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The index against OpenSearch: filled from feeds, searched through the SearchService. The feeds are fakes that the
 * tests fill; the indexer's threads are off, and each test steps it.
 */
@SpringBootTest(properties = {"spring.grpc.server.port=0", "blog.search.indexing=false"})
@Import(SearchIndexTests.OpenSearchContainer.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SearchIndexTests {

    static final String ADA = "0199a1f0-0000-7000-8000-00000000000a";

    static final String GRACE = "0199a1f0-0000-7000-8000-00000000000b";

    static final String OLD_VERSION = "blog-search-v0";

    @TestConfiguration(proxyBeanMethods = false)
    static class OpenSearchContainer {

        @Bean
        GenericContainer<?> openSearch() {
            return new GenericContainer<>("opensearchproject/opensearch:3.10.1")
                    .withEnv("discovery.type", "single-node")
                    .withEnv("DISABLE_SECURITY_PLUGIN", "true")
                    .withEnv("DISABLE_INSTALL_DEMO_CONFIG", "true")
                    .withEnv("OPENSEARCH_JAVA_OPTS", "-Xms512m -Xmx512m")
                    .withExposedPorts(9200)
                    .waitingFor(Wait.forHttp("/_cluster/health").forPort(9200)
                            .withStartupTimeout(Duration.ofMinutes(3)));
        }

        @Bean
        DynamicPropertyRegistrar openSearchUrl(GenericContainer<?> openSearch) {
            return registry -> registry.add("blog.search.opensearch-url",
                    () -> "http://" + openSearch.getHost() + ":" + openSearch.getMappedPort(9200));
        }
    }

    @LocalGrpcServerPort
    int port;

    @Autowired
    SearchIndex index;

    final FakeFeed users = new FakeFeed();

    final FakeFeed posts = new FakeFeed();

    final FakeFeed comments = new FakeFeed();

    List<Feed> feeds;

    Indexer indexer;

    ManagedChannel channel;

    SearchServiceGrpc.SearchServiceBlockingStub search;

    int nextId;

    @BeforeAll
    void connect() {
        channel = ManagedChannelBuilder.forAddress("localhost", port).usePlaintext().build();
        search = SearchServiceGrpc.newBlockingStub(channel);
        feeds = List.of(
                new Feed(RecordType.RECORD_TYPE_USER, users),
                new Feed(RecordType.RECORD_TYPE_POST, posts),
                new Feed(RecordType.RECORD_TYPE_COMMENT, comments));
    }

    @AfterAll
    void disconnect() {
        channel.shutdownNow();
    }

    @BeforeEach
    void startOver() {
        for (String name : List.of(index.name(), OLD_VERSION)) {
            if (index.openSearch().exists(name)) {
                index.openSearch().delete(name);
            }
        }
        users.clear();
        posts.clear();
        comments.clear();
        indexer = new Indexer(index, feeds, Duration.ofMillis(10), ObservationRegistry.NOOP);
    }

    @Test
    void searchesWhatTheFeedsIndexAndHidesDrafts() {
        indexer.prepare();
        posts.add(post("Spring Boot on Java 27", "Records, switch expressions and virtual threads.", ADA, false));
        posts.add(post("My draft about Spring", "Not yet.", ADA, true));
        users.add(user("Ada Lovelace"));
        comments.add(comment("Spring is here", GRACE, ADA, true));
        indexAll();

        SearchPayload anonymous = search.search(SearchInput.newBuilder().setQuery("spring").build());
        assertThat(anonymous.getTotalCount()).isEqualTo(1);
        SearchHit hit = anonymous.getHits(0);
        assertThat(hit.getType()).isEqualTo(RecordType.RECORD_TYPE_POST);
        assertThat(hit.getHighlights(0).getField()).isEqualTo("title");
        assertThat(hit.getHighlights(0).getPartsList()).filteredOn(HighlightPart::getMatch)
                .extracting(HighlightPart::getText).containsExactly("Spring");

        SearchPayload asAda = search.search(SearchInput.newBuilder().setQuery("spring").setViewer(ADA).build());
        assertThat(asAda.getTotalCount()).isEqualTo(3);

        // Typos forgiven, and the last word as it is typed
        assertThat(search.search(SearchInput.newBuilder().setQuery("lovelase").build()).getTotalCount()).isEqualTo(1);
        assertThat(search.search(SearchInput.newBuilder().setQuery("Ada Love").build()).getTotalCount()).isEqualTo(1);
    }

    @Test
    void pagesThroughResults() {
        indexer.prepare();
        for (int i = 0; i < 5; i++) {
            posts.add(post("Post number " + i, "", ADA, false));
        }
        indexAll();

        List<String> ids = new ArrayList<>();
        String after = "";
        boolean hasNextPage = true;
        while (hasNextPage) {
            SearchPayload page = search.search(SearchInput.newBuilder().setQuery("post").setFirst(2)
                    .setSort(SearchSort.SEARCH_SORT_NEWEST).setAfter(after).build());
            page.getHitsList().forEach(hit -> ids.add(hit.getId()));
            hasNextPage = page.getHasNextPage();
            after = page.getHits(page.getHitsCount() - 1).getCursor();
        }

        assertThat(ids).hasSize(5).doesNotHaveDuplicates();
    }

    @Test
    void deletesWhatIsGoneAndIgnoresOlderChanges() {
        indexer.prepare();
        SearchDocument post = post("Spring cleaning", "", ADA, false);
        posts.add(post);
        indexAll();

        // The deletion, then the record again from an older change: the deletion stands
        posts.changes.add(SearchChange.newBuilder().setSequence(1000).setId(post.getId()).build());
        indexAll();
        posts.changes.add(SearchChange.newBuilder().setSequence(500).setId(post.getId()).setDocument(post).build());
        indexAll();

        assertThat(search.search(SearchInput.newBuilder().setQuery("cleaning").build()).getTotalCount()).isZero();
    }

    @Test
    void fillsANewVersionAndThenServesIt() {
        // An index of an older version serves searches meanwhile
        index.openSearch().create(OLD_VERSION, JsonMapper.builder().build().createObjectNode());
        index.openSearch().updateAliases(SearchIndex.moveAlias(index.alias(), List.of(), OLD_VERSION));
        posts.add(post("Already here", "", ADA, false));

        indexer.prepare();
        assertThat(index.openSearch().aliased(index.alias())).containsExactly(OLD_VERSION);
        assertThat(posts.reindexed).isTrue();

        indexAll();
        assertThat(index.openSearch().aliased(index.alias())).containsExactly(index.name());
        assertThat(index.openSearch().filled(index.name())).isTrue();
        assertThat(index.openSearch().exists(OLD_VERSION)).isFalse();
        assertThat(search.search(SearchInput.newBuilder().setQuery("already").build()).getTotalCount()).isEqualTo(1);

        // Filled: a restart does not fill it again
        posts.reindexed = false;
        indexer.prepare();
        assertThat(posts.reindexed).isFalse();
    }

    @Test
    void answersUnavailableWithoutAnIndex() {
        StatusRuntimeException failure = assertThrows(StatusRuntimeException.class,
                () -> search.search(SearchInput.newBuilder().setQuery("spring").build()));

        assertThat(failure.getStatus().getCode()).isEqualTo(Status.Code.UNAVAILABLE);
        assertThat(failure.getStatus().getDescription()).isEqualTo("Search is unavailable.");
    }

    /** Indexes every change in the feeds, and makes it searchable. */
    private void indexAll() {
        for (Feed feed : feeds) {
            while (indexer.step(feed) > 0) {
                // Until the feed is empty
            }
        }
        index.openSearch().refresh(index.writeAlias());
    }

    private String newId() {
        nextId++;
        return String.format("0199a1f0-0000-7000-8000-%012d", nextId);
    }

    private SearchDocument post(String title, String body, String author, boolean draft) {
        String id = newId();
        return SearchDocument.newBuilder().setType(RecordType.RECORD_TYPE_POST).setId(id).setTitle(title)
                .setBody(body).setAuthor(author).setOwner(author).setDraft(draft)
                .setCreatedAt(String.format("2026-12-%02dT00:00:00.000Z", nextId % 28 + 1)).build();
    }

    private SearchDocument user(String name) {
        return SearchDocument.newBuilder().setType(RecordType.RECORD_TYPE_USER).setId(newId()).setName(name)
                .setCreatedAt("2026-12-01T00:00:00.000Z").build();
    }

    private SearchDocument comment(String text, String author, String postAuthor, boolean draft) {
        return SearchDocument.newBuilder().setType(RecordType.RECORD_TYPE_COMMENT).setId(newId()).setText(text)
                .setAuthor(author).setOwner(postAuthor).setDraft(draft).setPost(newId())
                .setCreatedAt("2026-12-01T00:00:00.000Z").build();
    }

    /** A feed in memory: listChanges returns its changes in order, until they are acknowledged. */
    static class FakeFeed implements FeedClient {

        final List<SearchChange> changes = new ArrayList<>();

        final List<SearchDocument> records = new ArrayList<>();

        boolean reindexed;

        private long sequence = 100;

        void add(SearchDocument document) {
            records.add(document);
            queue(document);
        }

        void clear() {
            changes.clear();
            records.clear();
            reindexed = false;
        }

        @Override
        public List<SearchChange> listChanges(int pageSize) {
            return List.copyOf(changes.subList(0, Math.min(pageSize, changes.size())));
        }

        @Override
        public void ackChanges(List<Long> sequences) {
            changes.removeIf(change -> sequences.contains(change.getSequence()));
        }

        @Override
        public long queueReindex() {
            reindexed = true;
            records.forEach(this::queue);
            return records.isEmpty() ? 0 : sequence;
        }

        private void queue(SearchDocument document) {
            sequence++;
            changes.add(SearchChange.newBuilder().setSequence(sequence).setId(document.getId())
                    .setDocument(document).build());
        }
    }
}
