package io.github.benjsicam.blog.comments;

import java.util.List;

import io.github.benjsicam.blog.data.testing.DataServiceContainers;
import io.github.benjsicam.blog.data.testing.GrpcTestClient;
import io.github.benjsicam.blog.proto.comment.Comment;
import io.github.benjsicam.blog.proto.comment.CommentEdge;
import io.github.benjsicam.blog.proto.comment.CommentsServiceGrpc;
import io.github.benjsicam.blog.proto.comment.CreateCommentInput;
import io.github.benjsicam.blog.proto.comment.PostVisibility;
import io.github.benjsicam.blog.proto.comment.UpdateCommentInput;
import io.github.benjsicam.blog.proto.commons.Id;
import io.github.benjsicam.blog.proto.commons.Query;
import io.github.benjsicam.blog.proto.search.ListChangesInput;
import io.github.benjsicam.blog.proto.search.SearchChange;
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
class CommentsGrpcServiceTests {

    static final String ADA = "0199a1f0-0000-7000-8000-00000000000a";

    static final String GRACE = "0199a1f0-0000-7000-8000-00000000000b";

    static final String POST = "0199a1f0-0000-7000-8000-0000000000f1";

    @LocalGrpcServerPort
    int port;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    StringRedisTemplate redis;

    GrpcTestClient client;

    CommentsServiceGrpc.CommentsServiceBlockingStub comments;

    @BeforeAll
    void connect() {
        client = new GrpcTestClient(port);
        comments = CommentsServiceGrpc.newBlockingStub(client.channel());
    }

    @AfterAll
    void disconnect() throws InterruptedException {
        client.close();
    }

    @BeforeEach
    void clean() {
        jdbc.sql("TRUNCATE comments, search_outbox").update();
        redis.getConnectionFactory().getConnection().serverCommands().flushAll();
    }

    @Test
    void letsOnlyTheAuthorEditTheText() {
        Comment comment = comments.create(newComment("First!", GRACE, false));
        UpdateCommentInput edit = UpdateCommentInput.newBuilder()
                .setId(comment.getId())
                .setData(Comment.newBuilder().setText("Second!").setPost(GRACE).setPostDraft(true))
                .build();

        assertStatus(Status.Code.PERMISSION_DENIED, () -> asUser(comments, ADA).update(edit));

        Comment edited = asUser(comments, GRACE).update(edit);
        assertThat(edited.getText()).isEqualTo("Second!");
        // Only the text changes
        assertThat(edited.getPost()).isEqualTo(POST);
        assertThat(edited.getPostDraft()).isFalse();
    }

    @Test
    void hidesAndShowsTheCommentsOfAPostWithoutUpdatingThem() {
        Comment first = comments.create(newComment("First", GRACE, false));
        comments.create(newComment("Second", ADA, false));
        comments.findUnique(Id.newBuilder().setId(first.getId()).build());

        int hidden = comments.setPostVisibility(visibility(true)).getCount();

        assertThat(hidden).isEqualTo(2);
        Comment firstHidden = comments.findUnique(Id.newBuilder().setId(first.getId()).build());
        assertThat(firstHidden.getPostDraft()).isTrue();
        assertThat(firstHidden.getPostAuthor()).isEqualTo(ADA);
        assertThat(firstHidden.getVersion()).isEqualTo(first.getVersion());
        assertThat(firstHidden.getUpdatedAt()).isEqualTo(first.getUpdatedAt());

        // Already hidden: nothing to change
        assertThat(comments.setPostVisibility(visibility(true)).getCount()).isZero();
        assertThat(comments.setPostVisibility(visibility(false)).getCount()).isEqualTo(2);
        assertThat(texts(Query.newBuilder().setWhere("{\"postDraft\":false}").setOrderBy("[{\"text\":\"asc\"}]")
                .build())).containsExactly("First", "Second");

        assertStatus(Status.Code.INVALID_ARGUMENT,
                () -> comments.setPostVisibility(PostVisibility.newBuilder().setPost(POST).build()));
    }

    @Test
    void feedsTheSearchIndexWithTheVisibilityOfThePost() {
        comments.create(newComment("On a draft", GRACE, true));

        SearchChange change = SearchFeedServiceGrpc.newBlockingStub(client.channel())
                .listChanges(ListChangesInput.getDefaultInstance())
                .getChanges(0);

        assertThat(change.getDocument().getDraft()).isTrue();
        assertThat(change.getDocument().getOwner()).isEqualTo(ADA);
        assertThat(change.getDocument().getAuthor()).isEqualTo(GRACE);
        assertThat(change.getDocument().getPost()).isEqualTo(POST);
        assertThat(change.getDocument().getText()).isEqualTo("On a draft");
    }

    private static CreateCommentInput newComment(String text, String author, boolean postDraft) {
        return CreateCommentInput.newBuilder()
                .setText(text)
                .setAuthor(author)
                .setPost(POST)
                .setPostDraft(postDraft)
                .setPostAuthor(ADA)
                .build();
    }

    private static PostVisibility visibility(boolean draft) {
        return PostVisibility.newBuilder().setPost(POST).setDraft(draft).setAuthor(ADA).build();
    }

    private List<String> texts(Query query) {
        return comments.findMany(query).getEdgesList().stream().map(CommentEdge::getNode).map(Comment::getText)
                .toList();
    }
}
