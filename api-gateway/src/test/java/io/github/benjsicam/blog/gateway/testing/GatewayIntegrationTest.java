package io.github.benjsicam.blog.gateway.testing;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The base of the gateway's integration tests: the gateway on a random port, with Redis in a container and the
 * microservices faked in memory ({@link FakeBackend}) behind an in-process gRPC server. Every test starts with no
 * records, no mails and an empty Redis.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.grpc.client.channel.users.target=in-process:" + GatewayIntegrationTest.BACKEND_NAME,
        "spring.grpc.client.channel.posts.target=in-process:" + GatewayIntegrationTest.BACKEND_NAME,
        "spring.grpc.client.channel.comments.target=in-process:" + GatewayIntegrationTest.BACKEND_NAME,
        "spring.grpc.client.channel.mailer.target=in-process:" + GatewayIntegrationTest.BACKEND_NAME,
        "spring.grpc.client.channel.search.target=in-process:" + GatewayIntegrationTest.BACKEND_NAME,
        "blog.jwt.access-token-secret=an-access-token-secret-of-at-least-32-bytes",
        "blog.jwt.refresh-token-secret=a-refresh-token-secret-of-at-least-32-bytes",
        "blog.jwt.issuer=application",
        "blog.jwt.audience=public",
        "blog.gateway.password-reset-url=http://localhost:8080/reset-password",
        "blog.gateway.cors-origins=" + GatewayIntegrationTest.WEB_APP_ORIGIN,
        "blog.gateway.comment-visibility-backfill=false",
        "logging.structured.format.console="
})
@Import(GatewayIntegrationTest.Containers.class)
public abstract class GatewayIntegrationTest {

    public static final String BACKEND_NAME = "fake-backend";

    public static final String WEB_APP_ORIGIN = "http://localhost:8080";

    public static final String PASSWORD = "correct horse battery";

    /** One backend for every test class: the test contexts that Spring caches all call it. */
    protected static final FakeBackend BACKEND = startBackend();

    @LocalServerPort
    protected int port;

    @Autowired
    protected StringRedisTemplate redis;

    protected GatewayClient client;

    @TestConfiguration(proxyBeanMethods = false)
    static class Containers {

        @Bean
        @ServiceConnection(name = "redis")
        GenericContainer<?> redis() {
            return new GenericContainer<>(DockerImageName.parse("redis:8.12-alpine")).withExposedPorts(6379);
        }
    }

    private static FakeBackend startBackend() {
        try {
            return new FakeBackend(BACKEND_NAME);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @BeforeEach
    void startClean() {
        BACKEND.reset();
        redis.getConnectionFactory().getConnection().serverCommands().flushAll();
        client = newClient();
    }

    /** Another browser, with no cookies yet. */
    protected GatewayClient newClient() {
        return new GatewayClient(port);
    }

    /** Signs up an account; returns its id. */
    protected String signup(String name, String email) {
        GatewayClient.Response response = newClient().execute("""
                mutation Signup($data: SignupUserInput!) {
                  signup(data: $data) { user { id } }
                }""", Map.of("data", Map.of("name", name, "email", email, "password", PASSWORD)));
        assertThat(response.errors()).as("signup errors").isEmpty();
        return response.data("signup.user.id").asString();
    }

    /** Logs a browser in; the gateway's cookies stay with it. */
    protected GatewayClient.Response login(GatewayClient browser, String email, String password) {
        return browser.execute("""
                mutation Login($data: LoginUserInput!) {
                  login(data: $data) { user { id name email } }
                }""", Map.of("data", Map.of("email", email, "password", password)));
    }

    /** A browser signed in to a new account. */
    protected GatewayClient signedIn(String name, String email) {
        signup(name, email);
        GatewayClient browser = newClient();
        GatewayClient.Response response = login(browser, email, PASSWORD);
        assertThat(response.errors()).as("login errors").isEmpty();
        return browser;
    }

    /** Creates a post as the browser's user; returns its id. */
    protected String createPost(GatewayClient browser, String title, boolean published) {
        GatewayClient.Response response = browser.execute("""
                mutation CreatePost($data: CreatePostInput!) {
                  createPost(data: $data) { post { id } }
                }""", Map.of("data", Map.of("title", title, "body", "Body of " + title, "published", published)));
        assertThat(response.errors()).as("createPost errors").isEmpty();
        return response.data("createPost.post.id").asString();
    }

    /** Comments on a post as the browser's user; returns the comment's id. */
    protected String createComment(GatewayClient browser, String postId, String text) {
        GatewayClient.Response response = browser.execute("""
                mutation CreateComment($data: CreateCommentInput!) {
                  createComment(data: $data) { comment { id } }
                }""", Map.of("data", Map.of("post", postId, "text", text)));
        assertThat(response.errors()).as("createComment errors").isEmpty();
        return response.data("createComment.comment.id").asString();
    }

    /** A field of the node of each edge of a connection. */
    protected static List<String> fieldOfEdges(JsonNode nodes, String field) {
        List<String> values = new ArrayList<>();
        for (JsonNode node : nodes) {
            values.add(node.path("node").path(field).asString());
        }
        return values;
    }
}
