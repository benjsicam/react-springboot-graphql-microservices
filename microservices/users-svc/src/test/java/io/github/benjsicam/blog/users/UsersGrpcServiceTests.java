package io.github.benjsicam.blog.users;

import java.util.List;

import io.github.benjsicam.blog.data.testing.DataServiceContainers;
import io.github.benjsicam.blog.data.testing.GrpcTestClient;
import io.github.benjsicam.blog.proto.commons.Id;
import io.github.benjsicam.blog.proto.commons.Query;
import io.github.benjsicam.blog.proto.search.AckChangesInput;
import io.github.benjsicam.blog.proto.search.ListChangesInput;
import io.github.benjsicam.blog.proto.search.ListChangesPayload;
import io.github.benjsicam.blog.proto.search.QueueReindexInput;
import io.github.benjsicam.blog.proto.search.RecordType;
import io.github.benjsicam.blog.proto.search.SearchChange;
import io.github.benjsicam.blog.proto.search.SearchFeedServiceGrpc;
import io.github.benjsicam.blog.proto.user.CreateUserInput;
import io.github.benjsicam.blog.proto.user.FindUsersPayload;
import io.github.benjsicam.blog.proto.user.UpdateUserInput;
import io.github.benjsicam.blog.proto.user.User;
import io.github.benjsicam.blog.proto.user.UserEdge;
import io.github.benjsicam.blog.proto.user.UsersServiceGrpc;
import io.grpc.Status;
import io.grpc.health.v1.HealthCheckRequest;
import io.grpc.health.v1.HealthCheckResponse;
import io.grpc.health.v1.HealthGrpc;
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

import static io.github.benjsicam.blog.data.testing.GrpcTestClient.assertStatus;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest(properties = {
        "spring.grpc.server.port=0",
        "spring.grpc.server.health.schedule.delay=100ms",
        "spring.grpc.server.health.schedule.period=200ms"})
@Import(DataServiceContainers.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class UsersGrpcServiceTests {

    @LocalGrpcServerPort
    int port;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    StringRedisTemplate redis;

    GrpcTestClient client;

    UsersServiceGrpc.UsersServiceBlockingStub users;

    SearchFeedServiceGrpc.SearchFeedServiceBlockingStub feed;

    @BeforeAll
    void connect() {
        client = new GrpcTestClient(port);
        users = UsersServiceGrpc.newBlockingStub(client.channel());
        feed = SearchFeedServiceGrpc.newBlockingStub(client.channel());
    }

    @AfterAll
    void disconnect() throws InterruptedException {
        client.close();
    }

    @BeforeEach
    void clean() {
        jdbc.sql("TRUNCATE users, search_outbox").update();
        redis.getConnectionFactory().getConnection().serverCommands().flushAll();
    }

    @Test
    void createsUsersAndKeepsThePasswordHashOutOfReads() {
        User created = users.create(newUser("Ada", "ada@example.com"));

        assertThat(created.getName()).isEqualTo("Ada");
        assertThat(created.getVersion()).isZero();
        assertThat(created.getCreatedAt()).matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z");
        assertThat(created.hasPassword()).isFalse();
        assertThat(created.hasAge()).isFalse();

        User found = users.findUnique(Id.newBuilder().setId(created.getId()).build());
        assertThat(found).isEqualTo(created);
        assertThat(redis.opsForValue().get("users-svc:user:v1:" + created.getId())).doesNotContain("hash");

        User withPassword = users.findFirst(Query.newBuilder()
                .setWhere("{\"email\":\"ada@example.com\"}")
                .addSelect("password")
                .build());
        assertThat(withPassword.getPassword()).isEqualTo("hash");
        assertThat(withPassword.hasName()).isFalse();
    }

    @Test
    void updatesOnlyTheFieldsGivenAndUncachesTheUser() {
        User created = users.create(newUser("Ada", "ada@example.com"));
        users.findUnique(Id.newBuilder().setId(created.getId()).build());

        User updated = users.update(UpdateUserInput.newBuilder()
                .setId(created.getId())
                .setData(User.newBuilder().setName("Ada Lovelace").setAge(36))
                .build());

        assertThat(updated.getName()).isEqualTo("Ada Lovelace");
        assertThat(updated.getEmail()).isEqualTo("ada@example.com");
        assertThat(updated.getAge()).isEqualTo(36);
        assertThat(updated.getVersion()).isEqualTo(1);
        assertThat(users.findUnique(Id.newBuilder().setId(created.getId()).build())).isEqualTo(updated);
    }

    @Test
    void refusesASecondAccountForAnEmail() {
        users.create(newUser("Ada", "ada@example.com"));

        assertStatus(Status.Code.ALREADY_EXISTS, () -> users.create(newUser("Another Ada", "ada@example.com")));
    }

    @Test
    void answersNotFoundAndInvalidArgument() {
        assertStatus(Status.Code.NOT_FOUND,
                () -> users.findUnique(Id.newBuilder().setId("0199a1f0-0000-7000-8000-000000000000").build()));
        assertStatus(Status.Code.INVALID_ARGUMENT, () -> users.findUnique(Id.newBuilder().setId("nope").build()));
        assertStatus(Status.Code.INVALID_ARGUMENT,
                () -> users.findMany(Query.newBuilder().setWhere("{not json").build()));
        assertStatus(Status.Code.INVALID_ARGUMENT,
                () -> users.findMany(Query.newBuilder().setWhere("{\"secret\":\"x\"}").build()));
        assertStatus(Status.Code.INVALID_ARGUMENT,
                () -> users.findMany(Query.newBuilder().setAfter("not-a-cursor").build()));
        assertStatus(Status.Code.NOT_FOUND, () -> users.update(UpdateUserInput.newBuilder()
                .setId("0199a1f0-0000-7000-8000-000000000000")
                .setData(User.newBuilder().setName("Nobody"))
                .build()));
    }

    @Test
    void pagesForwardAndBackward() {
        for (String name : List.of("Erin", "Ada", "Cleo", "Bea", "Dina")) {
            users.create(newUser(name, name.toLowerCase() + "@example.com"));
        }
        String byName = "[{\"name\":\"asc\"}]";

        FindUsersPayload first = users.findMany(Query.newBuilder().setOrderBy(byName).setTake(2).build());
        assertThat(names(first)).containsExactly("Ada", "Bea");
        assertThat(first.getPageInfo().getHasNextPage()).isTrue();
        assertThat(first.getPageInfo().getHasPreviousPage()).isFalse();

        FindUsersPayload second = users.findMany(Query.newBuilder().setOrderBy(byName).setTake(2)
                .setAfter(first.getPageInfo().getEndCursor()).build());
        assertThat(names(second)).containsExactly("Cleo", "Dina");
        assertThat(second.getPageInfo().getHasNextPage()).isTrue();
        assertThat(second.getPageInfo().getHasPreviousPage()).isTrue();

        FindUsersPayload last = users.findMany(Query.newBuilder().setOrderBy(byName).setTake(2)
                .setAfter(second.getPageInfo().getEndCursor()).build());
        assertThat(names(last)).containsExactly("Erin");
        assertThat(last.getPageInfo().getHasNextPage()).isFalse();

        FindUsersPayload back = users.findMany(Query.newBuilder().setOrderBy(byName).setTake(2)
                .setBefore(second.getPageInfo().getStartCursor()).build());
        assertThat(names(back)).containsExactly("Ada", "Bea");
        assertThat(back.getPageInfo().getHasPreviousPage()).isFalse();
        assertThat(back.getPageInfo().getHasNextPage()).isTrue();
    }

    @Test
    void filtersCountsAndDeletes() {
        users.create(newUser("Ada Lovelace", "ada@example.com"));
        users.create(newUser("Grace Hopper", "grace@example.com"));
        users.create(newUser("Alan Turing", "alan@example.com"));

        String where = "{\"OR\":[{\"name\":{\"contains\":\"ADA\",\"mode\":\"insensitive\"}},"
                + "{\"email\":{\"startsWith\":\"grace\"}}]}";
        assertThat(names(users.findMany(Query.newBuilder().setWhere(where).setOrderBy("[{\"name\":\"asc\"}]").build())))
                .containsExactly("Ada Lovelace", "Grace Hopper");
        assertThat(users.count(Query.newBuilder().setWhere("{\"NOT\":{\"name\":{\"startsWith\":\"A\"}}}").build())
                .getCount()).isEqualTo(1);

        assertStatus(Status.Code.INVALID_ARGUMENT, () -> users.deleteMany(Query.getDefaultInstance()));
        assertThat(users.deleteMany(Query.newBuilder().setWhere("{\"name\":{\"startsWith\":\"A\"}}").build())
                .getCount()).isEqualTo(2);
        assertThat(users.count(Query.getDefaultInstance()).getCount()).isEqualTo(1);
    }

    @Test
    void looksUpUsersByIdThroughTheCache() {
        User ada = users.create(newUser("Ada", "ada@example.com"));
        User grace = users.create(newUser("Grace", "grace@example.com"));
        String where = "{\"id\":{\"in\":[\"" + grace.getId() + "\",\"" + ada.getId() + "\"]}}";

        FindUsersPayload found = users.findMany(Query.newBuilder().setWhere(where).build());

        assertThat(names(found)).containsExactly("Ada", "Grace");
        assertThat(redis.hasKey("users-svc:user:v1:" + grace.getId())).isTrue();
    }

    @Test
    void feedsTheSearchIndexWithoutEmails() {
        User ada = users.create(newUser("Ada", "ada@example.com"));
        users.update(UpdateUserInput.newBuilder().setId(ada.getId()).setData(User.newBuilder().setAge(30)).build());

        ListChangesPayload changes = feed.listChanges(ListChangesInput.getDefaultInstance());
        // The age is not indexed: only the signup is queued
        assertThat(changes.getChangesList()).hasSize(1);
        SearchChange change = changes.getChanges(0);
        assertThat(change.getDocument().getType()).isEqualTo(RecordType.RECORD_TYPE_USER);
        assertThat(change.getDocument().getName()).isEqualTo("Ada");
        assertThat(change.getDocument().toString()).doesNotContain("ada@example.com");

        feed.ackChanges(AckChangesInput.newBuilder().addSequences(change.getSequence()).build());
        assertThat(feed.listChanges(ListChangesInput.getDefaultInstance()).getChangesList()).isEmpty();

        users.deleteMany(Query.newBuilder().setWhere("{\"id\":\"" + ada.getId() + "\"}").build());
        SearchChange deletion = feed.listChanges(ListChangesInput.getDefaultInstance()).getChanges(0);
        assertThat(deletion.getId()).isEqualTo(ada.getId());
        assertThat(deletion.hasDocument()).isFalse();

        users.create(newUser("Grace", "grace@example.com"));
        assertThat(feed.queueReindex(QueueReindexInput.getDefaultInstance()).getLastSequence()).isPositive();
        assertThat(feed.listChanges(ListChangesInput.newBuilder().setPageSize(10).build()).getChangesList())
                .hasSize(3);
        assertStatus(Status.Code.INVALID_ARGUMENT,
                () -> feed.listChanges(ListChangesInput.newBuilder().setPageSize(1001).build()));
    }

    @Test
    void reportsItsHealth() {
        HealthGrpc.HealthBlockingStub health = HealthGrpc.newBlockingStub(client.channel());

        for (String service : List.of("", "liveness", "user.UsersService", "search.SearchFeedService")) {
            await().untilAsserted(() -> assertThat(health.check(HealthCheckRequest.newBuilder()
                    .setService(service).build()).getStatus()).isEqualTo(HealthCheckResponse.ServingStatus.SERVING));
        }
    }

    private static CreateUserInput newUser(String name, String email) {
        return CreateUserInput.newBuilder().setName(name).setEmail(email).setPassword("hash").build();
    }

    private static List<String> names(FindUsersPayload payload) {
        return payload.getEdgesList().stream().map(UserEdge::getNode).map(User::getName).toList();
    }
}
