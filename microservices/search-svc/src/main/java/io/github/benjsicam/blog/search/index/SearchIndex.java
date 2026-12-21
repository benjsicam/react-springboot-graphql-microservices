package io.github.benjsicam.blog.search.index;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.benjsicam.blog.search.opensearch.OpenSearchClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

/**
 * The search index: one OpenSearch index per mapping version (blog-search-v1, ...), a read alias that searches use
 * (blog-search), and a write alias that indexing uses (blog-search-write). Both point to the current version, except
 * while it fills: the read alias stays on the previous version until every record is in the new one.
 */
public class SearchIndex {

    /**
     * The version of search/index.json, the index's settings and mappings, which are the same in every implementation
     * of the blog. Change it with them: search-svc then builds an index of the new version beside the one it serves,
     * fills it, and swaps to it.
     */
    public static final int MAPPING_VERSION = 1;

    private static final Logger log = LoggerFactory.getLogger(SearchIndex.class);

    private final OpenSearchClient openSearch;

    private final JsonNode definition;

    private final String alias;

    private final String writeAlias;

    private final String name;

    public SearchIndex(OpenSearchClient openSearch, String prefix, JsonNode definition) {
        this.openSearch = openSearch;
        this.definition = definition;
        this.alias = prefix;
        this.writeAlias = prefix + "-write";
        this.name = prefix + "-v" + MAPPING_VERSION;
    }

    public OpenSearchClient openSearch() {
        return openSearch;
    }

    /** The read alias, which searches use. */
    public String alias() {
        return alias;
    }

    /** The write alias, which indexing uses. */
    public String writeAlias() {
        return writeAlias;
    }

    /** The index of the current version. */
    public String name() {
        return name;
    }

    /**
     * Creates the current version if it does not exist, and points the write alias to it. Returns whether the version
     * is to be filled, because it has not been filled yet: then every record is queued again (see {@link Indexer}),
     * and the read alias moves to it once they are all indexed ({@link #promote}, which marks it filled). With no
     * previous version to serve meanwhile, the read alias moves to it at once, and searches find more records as it
     * fills. A fill that stopped before every feed queued its records (a service down, search-svc restarted) starts
     * over.
     */
    public boolean prepare() {
        if (!openSearch.exists(name)) {
            openSearch.create(name, definition);
            log.atInfo().addKeyValue("index", name).log("Created the search index");
        }

        List<String> writing = openSearch.aliased(writeAlias);
        if (!isOnly(writing, name)) {
            openSearch.updateAliases(moveAlias(writeAlias, writing, name));
        }

        boolean filled = openSearch.filled(name);
        List<String> reading = openSearch.aliased(alias);
        if (filled && reading.contains(name)) {
            return false;
        }
        if (reading.isEmpty()) {
            openSearch.updateAliases(moveAlias(alias, List.of(), name));
        }
        return true;
    }

    /**
     * Moves the read alias to the current version, once it has every record, marks the version filled, and deletes the
     * versions it leaves.
     */
    public void promote() {
        List<String> reading = openSearch.aliased(alias);
        if (!isOnly(reading, name)) {
            openSearch.updateAliases(moveAlias(alias, reading, name));
            log.atInfo().addKeyValue("index", name).log("Searches use the new search index");
        }

        // Last: should it fail, the fill starts over, which changes nothing but the time it takes
        openSearch.markFilled(name);

        for (String old : reading) {
            if (old.equals(name)) {
                continue;
            }
            // The new version serves already: an old one left behind only takes space
            try {
                openSearch.delete(old);
            } catch (RuntimeException exception) {
                log.atWarn().addKeyValue("index", old).setCause(exception).log("Failed to delete an old search index");
            }
        }
    }

    /** The actions that point an alias to an index only, from the indices it pointed to. */
    static List<Map<String, Object>> moveAlias(String alias, List<String> from, String index) {
        List<Map<String, Object>> actions = new ArrayList<>();
        for (String old : from) {
            if (!old.equals(index)) {
                actions.add(Map.of("remove", aliasAction(old, alias)));
            }
        }
        actions.add(Map.of("add", aliasAction(index, alias)));
        return actions;
    }

    private static Map<String, Object> aliasAction(String index, String alias) {
        Map<String, Object> action = new LinkedHashMap<>();
        action.put("index", index);
        action.put("alias", alias);
        return action;
    }

    private static boolean isOnly(List<String> indices, String index) {
        return indices.size() == 1 && indices.get(0).equals(index);
    }
}
