package io.github.benjsicam.blog.search.query;

import java.util.List;

import io.github.benjsicam.blog.proto.search.HighlightPart;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SearchResultsTests {

    @Test
    void splitsAHighlightIntoTextAndMatches() {
        List<HighlightPart> parts = SearchResults.highlightParts("Hello \u0001spring\u0002 \u0001boot\u0002!");

        assertThat(parts).extracting(HighlightPart::getText).containsExactly("Hello ", "spring", " ", "boot", "!");
        assertThat(parts).extracting(HighlightPart::getMatch).containsExactly(false, true, false, true, false);
    }

    @Test
    void joinsMatchesThatTouch() {
        List<HighlightPart> parts = SearchResults.highlightParts("\u0001spring\u0002\u0001boot\u0002 rocks");

        assertThat(parts).extracting(HighlightPart::getText).containsExactly("springboot", " rocks");
        assertThat(parts).extracting(HighlightPart::getMatch).containsExactly(true, false);
    }

    @Test
    void readsAMatchWhoseTagsOpenSearchTrimmed() {
        List<HighlightPart> parts = SearchResults.highlightParts("Spring\u0002 Boot on \u0001Java");

        assertThat(parts).extracting(HighlightPart::getText).containsExactly("Spring", " Boot on ", "Java");
        assertThat(parts).extracting(HighlightPart::getMatch).containsExactly(true, false, true);
    }

    @Test
    void endsAnUnclosedMatchAtTheEnd() {
        assertThat(SearchResults.highlightParts("a \u0001b")).extracting(HighlightPart::getText)
                .containsExactly("a ", "b");
    }

    @Test
    void tellsQueriesWithOperatorsApart() {
        assertThat(SearchRequests.hasOperators("spring boot")).isFalse();
        assertThat(SearchRequests.hasOperators("\"spring boot\"")).isTrue();
        assertThat(SearchRequests.hasOperators("spring -boot")).isTrue();
        assertThat(SearchRequests.hasOperators("spr*")).isTrue();
        assertThat(SearchRequests.hasOperators("well-known")).isFalse();
    }
}
