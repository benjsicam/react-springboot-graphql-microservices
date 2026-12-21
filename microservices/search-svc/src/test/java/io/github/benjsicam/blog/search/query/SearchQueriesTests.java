package io.github.benjsicam.blog.search.query;

import java.time.Instant;

import io.github.benjsicam.blog.grpc.ServiceException;
import io.github.benjsicam.blog.proto.search.RecordType;
import io.github.benjsicam.blog.proto.search.SearchInput;
import io.github.benjsicam.blog.proto.search.SearchSort;
import io.github.benjsicam.blog.search.SearchErrors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SearchQueriesTests {

    @Test
    void readsASearch() {
        SearchQuery query = SearchQueries.parse(SearchInput.newBuilder()
                .setQuery("  spring boot  ")
                .addTypes(RecordType.RECORD_TYPE_POST)
                .addTypes(RecordType.RECORD_TYPE_USER)
                .setAuthor("0199A1F0-0000-7000-8000-00000000000A")
                .setFrom("2026-01-01T00:00:00Z")
                .setTo("2026-02-01T08:00:00+08:00")
                .setSort(SearchSort.SEARCH_SORT_NEWEST)
                .setViewer("0199a1f0-0000-7000-8000-00000000000b")
                .build());

        assertThat(query.text()).isEqualTo("spring boot");
        assertThat(query.types()).containsExactly("post", "user");
        assertThat(query.from()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
        assertThat(query.to()).isEqualTo(Instant.parse("2026-02-01T00:00:00Z"));
        assertThat(query.sort()).isEqualTo(SearchOrder.NEWEST);
        assertThat(query.size()).isEqualTo(SearchQueries.DEFAULT_PAGE_SIZE);
        assertThat(query.after()).isNull();
        assertThat(query.viewer()).isEqualTo("0199a1f0-0000-7000-8000-00000000000b");
    }

    @Test
    void refusesWhatIsNotASearch() {
        assertInvalid(SearchInput.newBuilder().setQuery("   "), SearchErrors.INVALID_QUERY);
        assertInvalid(SearchInput.newBuilder().setQuery("a".repeat(201)), SearchErrors.INVALID_QUERY);
        assertInvalid(SearchInput.newBuilder().setQuery("x").addTypes(RecordType.RECORD_TYPE_UNSPECIFIED),
                SearchErrors.INVALID_TYPE);
        assertInvalid(SearchInput.newBuilder().setQuery("x").setAuthor("ada"), SearchErrors.INVALID_AUTHOR);
        assertInvalid(SearchInput.newBuilder().setQuery("x").setFrom("2026-01-01"), SearchErrors.INVALID_DATE);
        assertInvalid(SearchInput.newBuilder().setQuery("x").setFrom("2026-02-01T00:00:00Z")
                .setTo("2026-01-01T00:00:00Z"), SearchErrors.INVALID_RANGE);
        assertInvalid(SearchInput.newBuilder().setQuery("x").setFirst(51), SearchErrors.INVALID_PAGE_SIZE);
        assertInvalid(SearchInput.newBuilder().setQuery("x").setFirst(-1), SearchErrors.INVALID_PAGE_SIZE);
    }

    @Test
    void countsCharactersNotUtf16Units() {
        // 200 emoji are 400 UTF-16 units, and 200 characters
        assertThat(SearchQueries.parse(SearchInput.newBuilder().setQuery("😀".repeat(200)).build()).text())
                .hasSize(400);
    }

    @ParameterizedTest
    @ValueSource(strings = {"not base64!", "e30", "eyJzIjoibmV3ZXN0IiwiYSI6WzEsMl19"})
    void refusesCursorsOfAnotherShape(String cursor) {
        assertInvalid(SearchInput.newBuilder().setQuery("x").setAfter(cursor), SearchErrors.INVALID_CURSOR);
    }

    @Test
    void readsBackItsOwnCursors() {
        SearchQuery first = SearchQueries.parse(SearchInput.newBuilder().setQuery("x").build());
        String cursor = SearchCursors.encode(first.sort(),
                tools.jackson.databind.json.JsonMapper.builder().build().readTree("[1.5, 1767225600000, \"post:1\"]"));

        SearchQuery next = SearchQueries.parse(SearchInput.newBuilder().setQuery("x").setAfter(cursor).build());

        assertThat(next.after().toString()).isEqualTo("[1.5,1767225600000,\"post:1\"]");
        // A cursor of one order is not one of another
        assertInvalid(SearchInput.newBuilder().setQuery("x").setAfter(cursor).setSort(SearchSort.SEARCH_SORT_NEWEST),
                SearchErrors.INVALID_CURSOR);
    }

    private static void assertInvalid(SearchInput.Builder input, String message) {
        assertThatThrownBy(() -> SearchQueries.parse(input.build()))
                .isInstanceOfSatisfying(ServiceException.class, exception -> assertThat(exception.getCode())
                        .isEqualTo(io.grpc.Status.Code.INVALID_ARGUMENT))
                .hasMessage(message);
    }
}
