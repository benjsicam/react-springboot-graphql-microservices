package io.github.benjsicam.blog.posts;

import java.util.Collections;
import java.util.List;

import io.github.benjsicam.blog.data.testing.DataServiceContainers;
import io.github.benjsicam.blog.data.testing.GrpcTestClient;
import io.github.benjsicam.blog.proto.commons.BatchQuery;
import io.github.benjsicam.blog.proto.commons.Id;
import io.github.benjsicam.blog.proto.commons.Query;
import io.github.benjsicam.blog.proto.post.CreatePostInput;
import io.github.benjsicam.blog.proto.post.FindPostsBatchPayload;
import io.github.benjsicam.blog.proto.post.FindPostsPayload;
import io.github.benjsicam.blog.proto.post.Post;
import io.github.benjsicam.blog.proto.post.PostEdge;
import io.github.benjsicam.blog.proto.post.PostsServiceGrpc;
import io.github.benjsicam.blog.proto.post.UpdatePostInput;
import io.github.benjsicam.blog.proto.search.ListChangesInput;
import io.github.benjsicam.blog.proto.search.SearchDocument;
import io.github.benjsicam.blog.proto.search.SearchFeedServiceGrpc;
import io.grpc.Status;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.grpc.test.autoconfigure.LocalGrpcServerPort;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

import static io.github.benjsicam.blog.data.testing.GrpcTestClient.asUser;
import static io.github.benjsicam.blog.data.testing.GrpcTestClient.assertStatus;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "spring.grpc.server.port=0")
@Import(DataServiceContainers.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostsGrpcServiceTests {

    static final String ADA = "0199a1f0-0000-7000-8000-00000000000a";

    static final String GRACE = "0199a1f0-0000-7000-8000-00000000000b";

    @LocalGrpcServerPort
    int port;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    StringRedisTemplate redis;

    GrpcTestClient client;

    PostsServiceGrpc.PostsServiceBlockingStub posts;

    @BeforeAll
    void connect() {
        client = new GrpcTestClient(port);
        posts = PostsServiceGrpc.newBlockingStub(client.channel());
    }

    @AfterAll
    void disconnect() throws InterruptedException {
        client.close();
    }

    @BeforeEach
    void clean() {
        jdbc.sql("TRUNCATE posts, search_outbox").update();
        redis.getConnectionFactory().getConnection().serverCommands().flushAll();
    }

    @Test
    void createsPostsAsDraftsUnlessPublished() {
        Post draft = posts.create(newPost("Draft", ADA, false));
        Post published = posts.create(newPost("Published", ADA, true));

        assertThat(draft.getPublished()).isFalse();
        assertThat(draft.hasBody()).isFalse();
        assertThat(published.getPublished()).isTrue();
        assertThat(posts.count(Query.newBuilder().setWhere("{\"published\":false}").build()).getCount()).isEqualTo(1);
    }

    @Test
    void letsOnlyTheAuthorUpdateAPost() {
        Post post = posts.create(newPost("Title", ADA, false));
        UpdatePostInput publish = UpdatePostInput.newBuilder()
                .setId(post.getId())
                .setData(Post.newBuilder().setPublished(true))
                .build();

        assertStatus(Status.Code.PERMISSION_DENIED, () -> posts.update(publish));
        assertStatus(Status.Code.PERMISSION_DENIED, () -> asUser(posts, GRACE).update(publish));

        Post updated = asUser(posts, ADA).update(publish);
        assertThat(updated.getPublished()).isTrue();
        assertThat(updated.getTitle()).isEqualTo("Title");
        assertThat(updated.getVersion()).isEqualTo(1);
        assertThat(posts.findUnique(Id.newBuilder().setId(post.getId()).build())).isEqualTo(updated);
    }

    @Test
    void findsAPageOfPostsPerAuthor() {
        posts.create(newPost("Ada 1", ADA, true));
        posts.create(newPost("Grace 1", GRACE, true));
        posts.create(newPost("Ada 2", ADA, true));
        posts.create(newPost("Ada draft", ADA, false));

        FindPostsBatchPayload batch = posts.findManyBatch(BatchQuery.newBuilder()
                .setQuery(Query.newBuilder().setWhere("{\"published\":true}").setOrderBy("[{\"title\":\"desc\"}]"))
                .setField("author")
                .addAllValues(List.of(GRACE, ADA, "0199a1f0-0000-7000-8000-00000000000c"))
                .build());

        assertThat(batch.getResultsList()).hasSize(3);
        assertThat(titles(batch.getResults(0))).containsExactly("Grace 1");
        assertThat(titles(batch.getResults(1))).containsExactly("Ada 2", "Ada 1");
        assertThat(titles(batch.getResults(2))).isEmpty();

        assertStatus(Status.Code.INVALID_ARGUMENT, () -> posts.findManyBatch(BatchQuery.newBuilder()
                .setField("author")
                .addAllValues(Collections.nCopies(101, ADA))
                .build()));
    }

    @Test
    void feedsTheSearchIndexWithDrafts() {
        Post draft = posts.create(newPost("Draft", ADA, false));

        SearchDocument document = SearchFeedServiceGrpc.newBlockingStub(client.channel())
                .listChanges(ListChangesInput.getDefaultInstance())
                .getChanges(0)
                .getDocument();

        assertThat(document.getId()).isEqualTo(draft.getId());
        assertThat(document.getDraft()).isTrue();
        assertThat(document.getOwner()).isEqualTo(ADA);
        assertThat(document.getTitle()).isEqualTo("Draft");
    }

    private static CreatePostInput newPost(String title, String author, boolean published) {
        return CreatePostInput.newBuilder().setTitle(title).setAuthor(author).setPublished(published).build();
    }

    private static List<String> titles(FindPostsPayload payload) {
        return payload.getEdgesList().stream().map(PostEdge::getNode).map(Post::getTitle).toList();
    }
}
