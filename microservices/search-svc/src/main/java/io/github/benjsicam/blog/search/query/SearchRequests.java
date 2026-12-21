package io.github.benjsicam.blog.search.query;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import io.github.benjsicam.blog.grpc.Timestamps;

/**
 * The OpenSearch search of a query: what it may find (the filters), how it matches (the query), how the hits are
 * ordered and paged, and the highlights of each. The same in every implementation of the blog.
 */
public final class SearchRequests {

    /**
     * The highlighter wraps each match in these: control characters, which the indexer takes out of every text, so
     * that the parts of a highlight are told apart without HTML, which a client would have to escape.
     */
    public static final String HIGHLIGHT_PRE_TAG = "\u0001";

    public static final String HIGHLIGHT_POST_TAG = "\u0002";

    /** The fields whose highlights a hit has, in the order they are given. */
    public static final List<String> HIGHLIGHTED_FIELDS = List.of("title", "name", "body", "text");

    /** The fields a query searches, a title or name weighing three times a body or comment. */
    private static final List<String> FIELDS = List.of("title^3", "name^3", "body", "text");

    /** The most words that are matched with typos forgiven: each is a query of its own. */
    private static final int MAX_FUZZY_TERMS = 10;

    /** The length, in characters, of the text of a body or comment around its matches. */
    private static final int SNIPPET_LENGTH = 160;

    private static final Pattern OPERATORS = Pattern.compile("[\"|+*()~]");

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private SearchRequests() {
    }

    /**
     * Whether a query uses the syntax of simple_query_string ("phrase", -word, either|or, prefix*, (...)): it is then
     * taken as written, without forgiving typos.
     */
    public static boolean hasOperators(String text) {
        if (OPERATORS.matcher(text).find()) {
            return true;
        }
        for (String word : words(text)) {
            if (word.startsWith("-")) {
                return true;
            }
        }
        return false;
    }

    /** The body of the search request. */
    public static Map<String, Object> body(SearchQuery query) {
        Map<String, Object> body = new LinkedHashMap<>();
        // One more than the page, to know whether there is a next page
        body.put("size", query.size() + 1);
        body.put("track_total_hits", true);
        body.put("track_scores", true);
        body.put("_source", List.of("type", "id"));
        body.put("query", Map.of("bool", Map.of(
                "filter", filters(query),
                "should", matches(query.text()),
                "minimum_should_match", 1)));
        body.put("sort", sort(query.sort()));
        body.put("highlight", highlight());
        if (query.after() != null) {
            body.put("search_after", query.after());
        }
        return body;
    }

    /** What a search may find: drafts, and the comments on them, only for their owner. */
    private static List<Object> filters(SearchQuery query) {
        List<Object> visible = new ArrayList<>();
        visible.add(Map.of("term", Map.of("draft", false)));
        if (query.viewer() != null) {
            visible.add(Map.of("term", Map.of("owner", query.viewer())));
        }

        List<Object> filters = new ArrayList<>();
        filters.add(Map.of("bool", Map.of("should", visible, "minimum_should_match", 1)));
        if (!query.types().isEmpty()) {
            filters.add(Map.of("terms", Map.of("type", query.types())));
        }
        if (query.author() != null) {
            filters.add(Map.of("term", Map.of("author", query.author())));
        }
        if (query.from() != null || query.to() != null) {
            Map<String, Object> range = new LinkedHashMap<>();
            if (query.from() != null) {
                range.put("gte", Timestamps.format(query.from()));
            }
            if (query.to() != null) {
                range.put("lt", Timestamps.format(query.to()));
            }
            filters.add(Map.of("range", Map.of("createdAt", range)));
        }
        return filters;
    }

    /**
     * How a search matches: every word, in any of the fields, as written (stemmed: "posts" finds "post"), and "a
     * phrase" exactly; without operators, also every word with a typo or two forgiven, and the last word as the start
     * of one, as the user types it.
     */
    private static List<Object> matches(String text) {
        Map<String, Object> asWritten = new LinkedHashMap<>();
        asWritten.put("query", text);
        asWritten.put("fields", FIELDS);
        asWritten.put("default_operator", "and");
        asWritten.put("flags", "AND|OR|NOT|PHRASE|PRECEDENCE|WHITESPACE|ESCAPE|PREFIX");
        asWritten.put("quote_field_suffix", ".exact");
        asWritten.put("lenient", true);
        asWritten.put("boost", 2);

        List<Object> should = new ArrayList<>();
        should.add(Map.of("simple_query_string", asWritten));
        if (hasOperators(text)) {
            return should;
        }

        List<String> words = words(text);
        if (words.size() <= MAX_FUZZY_TERMS) {
            List<Object> each = new ArrayList<>();
            for (String word : words) {
                Map<String, Object> fuzzy = new LinkedHashMap<>();
                fuzzy.put("query", word);
                fuzzy.put("fields", FIELDS);
                fuzzy.put("fuzziness", "AUTO");
                fuzzy.put("prefix_length", 1);
                fuzzy.put("max_expansions", 25);
                each.add(Map.of("multi_match", fuzzy));
            }
            should.add(Map.of("bool", Map.of("must", each)));
        }

        Map<String, Object> prefix = new LinkedHashMap<>();
        prefix.put("query", text);
        prefix.put("type", "bool_prefix");
        prefix.put("fields", FIELDS);
        prefix.put("operator", "and");
        should.add(Map.of("multi_match", prefix));
        return should;
    }

    /** Best match first (relevance) or not, then newest first, then by key, so that every hit has its place. */
    private static List<Object> sort(SearchOrder order) {
        List<Object> sort = new ArrayList<>();
        if (order == SearchOrder.RELEVANCE) {
            sort.add(Map.of("_score", "desc"));
        }
        sort.add(Map.of("createdAt", "desc"));
        sort.add(Map.of("key", "asc"));
        return sort;
    }

    /** A title or name whole, and the text of a body or comment around its first match. */
    private static Map<String, Object> highlight() {
        Map<String, Object> snippet = Map.of(
                "fragment_size", SNIPPET_LENGTH,
                "number_of_fragments", 1,
                "no_match_size", SNIPPET_LENGTH);
        Map<String, Object> whole = Map.of("number_of_fragments", 0);

        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("title", whole);
        fields.put("name", whole);
        fields.put("body", snippet);
        fields.put("text", snippet);

        Map<String, Object> highlight = new LinkedHashMap<>();
        highlight.put("pre_tags", List.of(HIGHLIGHT_PRE_TAG));
        highlight.put("post_tags", List.of(HIGHLIGHT_POST_TAG));
        // The words of a phrase are matched in the .exact fields: highlighted in the fields themselves too
        highlight.put("require_field_match", false);
        highlight.put("fields", fields);
        return highlight;
    }

    private static List<String> words(String text) {
        List<String> words = new ArrayList<>();
        for (String word : WHITESPACE.split(text.strip())) {
            if (!word.isEmpty()) {
                words.add(word);
            }
        }
        return words;
    }
}
