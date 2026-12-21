package io.github.benjsicam.blog.search.query;

import java.util.ArrayList;
import java.util.List;

import io.github.benjsicam.blog.proto.search.Highlight;
import io.github.benjsicam.blog.proto.search.HighlightPart;
import io.github.benjsicam.blog.proto.search.SearchHit;
import io.github.benjsicam.blog.proto.search.SearchPayload;
import tools.jackson.databind.JsonNode;

/** The page of results of an OpenSearch answer. */
public final class SearchResults {

    private SearchResults() {
    }

    public static SearchPayload toPayload(SearchQuery query, JsonNode response) {
        JsonNode hits = response.path("hits").path("hits");
        SearchPayload.Builder payload = SearchPayload.newBuilder()
                .setTotalCount(response.path("hits").path("total").path("value").asLong())
                .setHasNextPage(hits.size() > query.size());

        for (int i = 0; i < Math.min(hits.size(), query.size()); i++) {
            JsonNode hit = hits.get(i);
            SearchHit.Builder result = SearchHit.newBuilder()
                    .setType(RecordTypes.of(hit.path("_source").path("type").asString("")))
                    .setId(hit.path("_source").path("id").asString(""))
                    .setScore((float) hit.path("_score").asDouble(0))
                    .setCursor(SearchCursors.encode(query.sort(), hit.get("sort")));
            for (String field : SearchRequests.HIGHLIGHTED_FIELDS) {
                JsonNode fragments = hit.path("highlight").path(field);
                if (fragments.isArray() && !fragments.isEmpty()) {
                    result.addHighlights(Highlight.newBuilder()
                            .setField(field)
                            .addAllParts(highlightParts(fragments.get(0).asString())));
                }
            }
            payload.addHits(result);
        }
        return payload.build();
    }

    /**
     * Splits a highlighted fragment into the text between the matches, and the matches. OpenSearch trims each
     * fragment, which takes off the tags of a match at its very start or end, as they are control characters: a
     * fragment whose first tag ends a match starts with that match, and a match left open ends with the fragment.
     */
    public static List<HighlightPart> highlightParts(String fragment) {
        List<HighlightPart> parts = new ArrayList<>();
        String rest = fragment;

        int firstStart = rest.indexOf(SearchRequests.HIGHLIGHT_PRE_TAG);
        int firstEnd = rest.indexOf(SearchRequests.HIGHLIGHT_POST_TAG);
        if (firstEnd >= 0 && (firstStart < 0 || firstEnd < firstStart)) {
            rest = SearchRequests.HIGHLIGHT_PRE_TAG + rest;
        }

        while (!rest.isEmpty()) {
            int start = rest.indexOf(SearchRequests.HIGHLIGHT_PRE_TAG);
            if (start < 0) {
                parts.add(part(rest, false));
                break;
            }
            if (start > 0) {
                parts.add(part(rest.substring(0, start), false));
            }

            rest = rest.substring(start + SearchRequests.HIGHLIGHT_PRE_TAG.length());
            int end = rest.indexOf(SearchRequests.HIGHLIGHT_POST_TAG);
            if (end < 0) {
                end = rest.length();
            }

            String match = rest.substring(0, end);
            HighlightPart last = parts.isEmpty() ? null : parts.get(parts.size() - 1);
            if (last != null && last.getMatch() && start == 0) {
                // Matches that touch (two words of a phrase) are one part
                parts.set(parts.size() - 1, part(last.getText() + match, true));
            } else {
                parts.add(part(match, true));
            }

            rest = rest.substring(end);
            if (rest.startsWith(SearchRequests.HIGHLIGHT_POST_TAG)) {
                rest = rest.substring(SearchRequests.HIGHLIGHT_POST_TAG.length());
            }
        }
        return parts;
    }

    private static HighlightPart part(String text, boolean match) {
        return HighlightPart.newBuilder().setText(text).setMatch(match).build();
    }
}
