package io.github.benjsicam.blog.gateway.posts;

import java.time.Duration;
import java.util.Map;

import io.github.benjsicam.blog.gateway.testing.GatewayClient;
import io.github.benjsicam.blog.gateway.testing.GatewayIntegrationTest;
import io.github.benjsicam.blog.gateway.testing.SubscriptionClient;
import io.github.benjsicam.blog.proto.comment.Comment;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

/** Posts and comments: who may read and change them, the nested fields that load them, and the subscriptions. */
class ContentIntegrationTests extends GatewayIntegrationTest {

    private static final String POSTS = """
            { posts(orderBy: [{createdAt: asc}]) { edges { node { title author { name } } } } }""";

    @Test
    void aDraftShowsToItsAuthorOnly() {
        GatewayClient alice = signedIn("Alice", "alice@example.com");
        GatewayClient bob = signedIn("Bob", "bob@example.com");
        createPost(alice, "Published", true);
        String draft = createPost(alice, "Draft", false);

        assertThat(fieldOfEdges(alice.execute(POSTS).data("posts.edges"), "title"))
                .containsExactly("Published", "Draft");
        assertThat(fieldOfEdges(bob.execute(POSTS).data("posts.edges"), "title")).containsExactly("Published");
        assertThat(fieldOfEdges(client.execute(POSTS).data("posts.edges"), "title")).containsExactly("Published");
        assertThat(client.execute("{ postCount }").data("postCount").asInt()).isEqualTo(1);

        GatewayClient.Response asBob = bob.execute("query Post($id: ID!) { post(id: $id) { title } }",
                Map.of("id", draft));
        assertThat(asBob.errorCode()).isEqualTo("NOT_FOUND");
        assertThat(asBob.errorMessage()).isEqualTo("Record not found.");
        assertThat(alice.execute("{ myPosts { edges { node { title published } } } }").data("myPosts.edges"))
                .hasSize(2);
    }

    @Test
    void nestedFieldsLoadTheirRecordsAndEveryCallCarriesTheRequestId() {
        GatewayClient alice = signedIn("Alice", "alice@example.com");
        GatewayClient bob = signedIn("Bob", "bob@example.com");
        String first = createPost(alice, "First", true);
        createPost(alice, "Second", true);
        createComment(bob, first, "Nice post");
        BACKEND.requestIds.clear();

        GatewayClient.Response response = client.execute("""
                {
                  posts(orderBy: [{createdAt: asc}]) {
                    edges { node { title author { name email } comments { edges { node { text author { name } } } } } }
                  }
                }""");

        assertThat(response.errors()).isEmpty();
        JsonNode edges = response.data("posts.edges");
        assertThat(edges.get(0).path("node").path("author").path("name").asString()).isEqualTo("Alice");
        // An email shows to its owner only
        assertThat(edges.get(0).path("node").path("author").path("email").isNull()).isTrue();
        JsonNode comment = edges.get(0).path("node").path("comments").path("edges").get(0).path("node");
        assertThat(comment.path("text").asString()).isEqualTo("Nice post");
        assertThat(comment.path("author").path("name").asString()).isEqualTo("Bob");
        assertThat(edges.get(1).path("node").path("comments").path("edges")).isEmpty();

        String requestId = response.headers().firstValue("x-request-id").orElseThrow();
        assertThat(BACKEND.requestIds).isNotEmpty().allSatisfy(id -> assertThat(id).isEqualTo(requestId));
        // posts, then the authors in one batch and the comments in one batch, then the comments' authors
        assertThat(BACKEND.requestIds).hasSizeLessThanOrEqualTo(4);
    }

    @Test
    void theCommentsOfADraftAreHiddenUntilItIsPublished() {
        GatewayClient alice = signedIn("Alice", "alice@example.com");
        String post = createPost(alice, "Post", true);
        createComment(alice, post, "Before");
        String comments = "{ comments { edges { node { text } } } }";
        assertThat(fieldOfEdges(client.execute(comments).data("comments.edges"), "text")).containsExactly("Before");

        GatewayClient.Response unpublished = alice.execute("""
                mutation Update($id: ID!) { updatePost(id: $id, data: {published: false}) { post { published } } }""",
                Map.of("id", post));
        assertThat(unpublished.data("updatePost.post.published").asBoolean()).isFalse();
        assertThat(client.execute(comments).data("comments.edges")).isEmpty();
        assertThat(client.execute("{ commentCount }").data("commentCount").asInt()).isZero();
        assertThat(alice.execute(comments).data("comments.edges")).hasSize(1);
        assertThat(BACKEND.comments.all()).allSatisfy(comment -> assertThat(comment.getPostDraft()).isTrue());

        alice.execute("""
                mutation Update($id: ID!) { updatePost(id: $id, data: {published: true}) { post { published } } }""",
                Map.of("id", post));
        assertThat(fieldOfEdges(client.execute(comments).data("comments.edges"), "text")).containsExactly("Before");
    }

    @Test
    void onlyTheAuthorMayChangeAPostOrAComment() {
        GatewayClient alice = signedIn("Alice", "alice@example.com");
        GatewayClient bob = signedIn("Bob", "bob@example.com");
        String post = createPost(alice, "Post", true);
        String comment = createComment(alice, post, "Mine");

        GatewayClient.Response postUpdate = bob.execute("""
                mutation Update($id: ID!) { updatePost(id: $id, data: {title: "Taken"}) { post { title } } }""",
                Map.of("id", post));
        GatewayClient.Response commentUpdate = bob.execute("""
                mutation Update($id: ID!) { updateComment(id: $id, data: {text: "Taken"}) { comment { text } } }""",
                Map.of("id", comment));
        GatewayClient.Response delete = bob.execute("mutation Delete($id: ID!) { deletePost(id: $id) { count } }",
                Map.of("id", post));

        assertThat(postUpdate.errorCode()).isEqualTo("FORBIDDEN");
        assertThat(commentUpdate.errorCode()).isEqualTo("FORBIDDEN");
        assertThat(delete.data("deletePost.count").asInt()).isZero();
        assertThat(BACKEND.posts.get(post).getTitle()).isEqualTo("Post");
        assertThat(BACKEND.comments.get(comment).getText()).isEqualTo("Mine");
    }

    @Test
    void deletingAPostDeletesItsComments() {
        GatewayClient alice = signedIn("Alice", "alice@example.com");
        String post = createPost(alice, "Post", true);
        createComment(alice, post, "Gone too");

        GatewayClient.Response delete = alice.execute(
                "mutation Delete($id: ID!) { deletePost(id: $id) { count } }", Map.of("id", post));

        assertThat(delete.data("deletePost.count").asInt()).isEqualTo(1);
        assertThat(BACKEND.posts.all()).isEmpty();
        assertThat(BACKEND.comments.all()).isEmpty();
    }

    @Test
    void inputsOutsideTheLimitsAreRefused() {
        GatewayClient alice = signedIn("Alice", "alice@example.com");

        GatewayClient.Response response = alice.execute("""
                mutation { createPost(data: {title: "", body: "Body", published: true}) { post { id } } }""");

        assertThat(response.errorCode()).isEqualTo("BAD_USER_INPUT");
        assertThat(BACKEND.posts.all()).isEmpty();
    }

    @Test
    void subscribersHearOfNewCommentsOnTheirPost() throws InterruptedException {
        GatewayClient alice = signedIn("Alice", "alice@example.com");
        String post = createPost(alice, "Post", true);
        String other = createPost(alice, "Other", true);

        try (SubscriptionClient subscriber = SubscriptionClient.connect(port, null)) {
            subscriber.subscribe("1", """
                    subscription Added($post: ID!) { commentAdded(post: $post) { text author { name } } }""",
                    Map.of("post", post));
            // The subscription listens once Redis has confirmed it: comment until a message comes
            JsonNode message = null;
            for (int attempt = 0; attempt < 20 && message == null; attempt++) {
                createComment(alice, other, "Elsewhere " + attempt);
                createComment(alice, post, "Hello " + attempt);
                message = subscriber.poll(Duration.ofMillis(500));
            }

            assertThat(message).as("a commentAdded message").isNotNull();
            assertThat(message.path("type").asString()).isEqualTo("next");
            assertThat(message.path("id").asString()).isEqualTo("1");
            JsonNode added = message.path("payload").path("data").path("commentAdded");
            assertThat(added.path("text").asString()).startsWith("Hello ");
            assertThat(added.path("author").path("name").asString()).isEqualTo("Alice");
        }
    }

    @Test
    void theCommentsOfADraftAreNotAnnounced() throws InterruptedException {
        GatewayClient alice = signedIn("Alice", "alice@example.com");
        String draft = createPost(alice, "Draft", false);
        String published = createPost(alice, "Published", true);

        try (SubscriptionClient subscriber = SubscriptionClient.connect(port, null)) {
            subscriber.subscribe("draft", "subscription Added($post: ID!) { commentAdded(post: $post) { text } }",
                    Map.of("post", draft));
            subscriber.subscribe("published", "subscription Added($post: ID!) { commentAdded(post: $post) { text } }",
                    Map.of("post", published));
            JsonNode message = null;
            for (int attempt = 0; attempt < 20 && message == null; attempt++) {
                createComment(alice, draft, "Secret");
                createComment(alice, published, "Public");
                message = subscriber.poll(Duration.ofMillis(500));
            }

            assertThat(message).isNotNull();
            assertThat(message.path("id").asString()).isEqualTo("published");
            assertThat(BACKEND.comments.all()).filteredOn(Comment::getPostDraft).isNotEmpty();
        }
    }
}
