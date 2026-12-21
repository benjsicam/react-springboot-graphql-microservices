package io.github.benjsicam.blog.gateway.search;

import java.util.Map;

import io.github.benjsicam.blog.gateway.testing.GatewayClient;
import io.github.benjsicam.blog.gateway.testing.GatewayIntegrationTest;
import io.github.benjsicam.blog.proto.search.Highlight;
import io.github.benjsicam.blog.proto.search.HighlightPart;
import io.github.benjsicam.blog.proto.search.RecordType;
import io.github.benjsicam.blog.proto.search.SearchHit;
import io.github.benjsicam.blog.proto.search.SearchPayload;
import io.github.benjsicam.blog.proto.search.SearchSort;
import io.grpc.Status;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

class SearchIntegrationTests extends GatewayIntegrationTest {

    private static final String SEARCH = """
            query Search($q: String!) {
              search(q: $q, sort: newest, first: 10, types: [post, user]) {
                totalCount
                pageInfo { endCursor hasNextPage }
                edges {
                  cursor score
                  highlights { field parts { text match } }
                  node {
                    __typename
                    ... on Post { title }
                    ... on User { name }
                  }
                }
              }
            }""";

    @Test
    void searchShowsTheRecordsOfItsHitsThatTheViewerMaySee() {
        GatewayClient alice = signedIn("Alice", "alice@example.com");
        GatewayClient bob = signedIn("Bob", "bob@example.com");
        String published = createPost(alice, "Hello world", true);
        String draft = createPost(alice, "Hello draft", false);
        String aliceId = alice.execute("{ me { id } }").data("me.id").asString();
        BACKEND.answerSearch(() -> SearchPayload.newBuilder()
                .addHits(hit(RecordType.RECORD_TYPE_POST, published, "c1")
                        .addHighlights(Highlight.newBuilder().setField("title")
                                .addParts(HighlightPart.newBuilder().setText("Hello").setMatch(true))
                                .addParts(HighlightPart.newBuilder().setText(" world"))))
                .addHits(hit(RecordType.RECORD_TYPE_POST, draft, "c2"))
                .addHits(hit(RecordType.RECORD_TYPE_USER, aliceId, "c3"))
                .addHits(hit(RecordType.RECORD_TYPE_POST, "deleted-since", "c4"))
                .setTotalCount(4)
                .setHasNextPage(false)
                .build());

        GatewayClient.Response response = bob.execute(SEARCH, Map.of("q", "  hello "));

        assertThat(response.errors()).isEmpty();
        JsonNode edges = response.data("search.edges");
        assertThat(edges).hasSize(2);
        assertThat(edges.get(0).path("node").path("__typename").asString()).isEqualTo("Post");
        assertThat(edges.get(0).path("node").path("title").asString()).isEqualTo("Hello world");
        assertThat(edges.get(0).path("highlights").get(0).path("parts").get(0).path("match").asBoolean()).isTrue();
        assertThat(edges.get(1).path("node").path("__typename").asString()).isEqualTo("User");
        assertThat(edges.get(1).path("node").path("name").asString()).isEqualTo("Alice");
        assertThat(response.data("search.totalCount").asInt()).isEqualTo(2);
        assertThat(response.data("search.pageInfo.endCursor").asString()).isEqualTo("c4");

        assertThat(BACKEND.lastSearch().getQuery()).isEqualTo("hello");
        assertThat(BACKEND.lastSearch().getSort()).isEqualTo(SearchSort.SEARCH_SORT_NEWEST);
        assertThat(BACKEND.lastSearch().getFirst()).isEqualTo(10);
        assertThat(BACKEND.lastSearch().getTypesList())
                .containsExactly(RecordType.RECORD_TYPE_POST, RecordType.RECORD_TYPE_USER);
        assertThat(BACKEND.lastSearch().getViewer()).isNotEmpty().isNotEqualTo(aliceId);
    }

    @Test
    void searchSaysSoWhenItIsUnavailable() {
        BACKEND.answerSearch(() -> {
            throw Status.UNAVAILABLE.asRuntimeException();
        });

        GatewayClient.Response response = client.execute(SEARCH, Map.of("q", "hello"));

        assertThat(response.errorCode()).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(response.errorMessage()).isEqualTo("Search is unavailable right now. Try again in a moment.");
    }

    @Test
    void searchRefusesAPageSizeOutOfRange() {
        GatewayClient.Response response = client.execute("{ search(q: \"hello\", first: 51) { totalCount } }");

        assertThat(response.errorCode()).isEqualTo("BAD_USER_INPUT");
        assertThat(BACKEND.lastSearch()).isNull();
    }

    private static SearchHit.Builder hit(RecordType type, String id, String cursor) {
        return SearchHit.newBuilder().setType(type).setId(id).setCursor(cursor).setScore(1.5f);
    }
}
