package io.github.benjsicam.blog.gateway.search;

import java.util.List;

import io.github.benjsicam.blog.gateway.query.PageInfoModel;

/** The types of a search's answer: SearchConnection, SearchEdge, Highlight and HighlightPart. */
public final class SearchModels {

    private SearchModels() {
    }

    /** A page of search results, and how many records the search finds on every page. */
    public record SearchConnection(List<SearchEdge> edges, PageInfoModel pageInfo, int totalCount) {
    }

    /** A search result: its record (a PostModel, CommentModel or UserModel), its score and its highlights. */
    public record SearchEdge(String cursor, List<Highlight> highlights, Object node, double score) {
    }

    /** A field of a search result, around the parts that match the query. */
    public record Highlight(String field, List<HighlightPart> parts) {
    }

    /** A part of a highlighted field: the text between two matches, or a match. */
    public record HighlightPart(boolean match, String text) {
    }
}
