package io.github.benjsicam.blog.gateway.web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.util.concurrent.CompletionException;

import io.github.benjsicam.blog.gateway.testing.GatewayClient;
import io.github.benjsicam.blog.gateway.testing.GatewayIntegrationTest;
import io.grpc.Status;
import io.grpc.health.v1.HealthCheckResponse.ServingStatus;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/** HTTP and WebSocket around the GraphQL API: request ids, CORS, limits, errors and health checks. */
class ProtocolIntegrationTests extends GatewayIntegrationTest {

    @Test
    void aRequestIdFromTheClientIsKeptAndPassedOn() {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(client.uri())
                .header("Content-Type", "application/json")
                .header("X-Request-Id", "test-request-1")
                .POST(HttpRequest.BodyPublishers.ofString("{\"query\":\"{ postCount }\"}"))
                .build());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("x-request-id")).hasValue("test-request-1");
        assertThat(BACKEND.requestIds).containsExactly("test-request-1");
    }

    @Test
    void anUnusableRequestIdIsReplaced() {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(client.uri())
                .header("Content-Type", "application/json")
                .header("X-Request-Id", "not usable!")
                .POST(HttpRequest.BodyPublishers.ofString("{\"query\":\"{ userCount }\"}"))
                .build());

        assertThat(response.headers().firstValue("x-request-id")).hasValueSatisfying(
                id -> assertThat(id).isNotEqualTo("not usable!").matches("[\\w.:-]+"));
    }

    @Test
    void theWebAppsOriginMayCallTheApiWithCredentials() {
        HttpResponse<String> preflight = client.send(HttpRequest.newBuilder(client.uri())
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header("Origin", WEB_APP_ORIGIN)
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "content-type")
                .build());

        assertThat(preflight.statusCode()).isEqualTo(204);
        assertThat(preflight.headers().firstValue("access-control-allow-origin")).hasValue(WEB_APP_ORIGIN);
        assertThat(preflight.headers().firstValue("access-control-allow-credentials")).hasValue("true");
        assertThat(preflight.headers().firstValue("access-control-allow-methods")).hasValue("GET, POST");
        assertThat(preflight.headers().firstValue("access-control-allow-headers")).hasValueSatisfying(
                headers -> assertThat(headers).contains("content-type"));
    }

    @Test
    void anotherOriginGetsNoCorsHeaders() {
        HttpResponse<String> preflight = client.send(HttpRequest.newBuilder(client.uri())
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header("Origin", "https://evil.example")
                .header("Access-Control-Request-Method", "POST")
                .build());

        assertThat(preflight.headers().firstValue("access-control-allow-origin")).isEmpty();
        assertThat(preflight.headers().allValues("vary")).anySatisfy(vary -> assertThat(vary).contains("Origin"));
    }

    @Test
    void onlyJsonIsAccepted() {
        GatewayClient.Response plainText = client.post("{\"query\":\"{ userCount }\"}", "text/plain");
        GatewayClient.Response form = client.post("query=%7B%20userCount%20%7D", "application/x-www-form-urlencoded");

        assertThat(plainText.status()).isEqualTo(415);
        assertThat(form.status()).isEqualTo(415);
    }

    @Test
    void aBodyOverTheLimitIsRefused() {
        String padding = "x".repeat(WebConfiguration.BODY_LIMIT + 1);
        GatewayClient.Response response = client.post(
                "{\"query\":\"{ userCount }\",\"extensions\":{\"padding\":\"" + padding + "\"}}", "application/json");

        assertThat(response.status()).isEqualTo(413);
    }

    @Test
    void anOperationNestedTooDeeplyIsRefusedBeforeItRuns() {
        // 11 levels of fields
        GatewayClient.Response response = client.execute("""
                { posts { edges { node { author { posts { edges { node { author { posts { edges { cursor } } } } } } } } } } }""");

        assertThat(response.errorMessage()).isEqualTo("Syntax Error: Query depth limit of 10 exceeded, found 11.");
        assertThat(response.data("posts").isMissingNode() || response.data("posts").isNull()).isTrue();
        assertThat(BACKEND.requestIds).isEmpty();
    }

    @Test
    void tooManyAliasesAreRefused() {
        StringBuilder query = new StringBuilder("{");
        for (int alias = 0; alias < 16; alias++) {
            query.append(" a").append(alias).append(": userCount");
        }
        GatewayClient.Response response = client.execute(query.append(" }").toString());

        assertThat(response.errorMessage()).isEqualTo("Syntax Error: Aliases limit of 15 exceeded, found 16.");
    }

    @Test
    void tooManyTokensAreRefused() {
        GatewayClient.Response response = client.execute("{ " + "userCount ".repeat(1001) + "}");

        assertThat(response.errorMessage()).isEqualTo("Syntax Error: Token limit of 1000 exceeded.");
        assertThat(BACKEND.requestIds).isEmpty();
    }

    @Test
    void anUnexpectedFailureIsMaskedAndCarriesTheRequestId() {
        BACKEND.answerSearch(() -> {
            throw Status.INTERNAL.withDescription("stack trace and secrets").asRuntimeException();
        });

        GatewayClient.Response response = client.execute("{ search(q: \"hello\") { totalCount } }");

        assertThat(response.errorMessage()).isEqualTo("Unexpected error.");
        assertThat(response.errorCode()).isEqualTo("INTERNAL_SERVER_ERROR");
        assertThat(response.errors().get(0).path("extensions").path("requestId").asString())
                .isEqualTo(response.headers().firstValue("x-request-id").orElseThrow());
        assertThat(response.body().toString()).doesNotContain("secrets");
    }

    @Test
    void healthChecksReportTheBackends() {
        HttpResponse<String> live = client.send(HttpRequest.newBuilder(client.uri().resolve("/healthz")).build());
        HttpResponse<String> ready = client.send(HttpRequest.newBuilder(client.uri().resolve("/readyz")).build());
        assertThat(live.statusCode()).isEqualTo(200);
        assertThat(ready.statusCode()).isEqualTo(200);
        assertThat(ready.body()).contains("\"status\":\"UP\"");

        BACKEND.health.setStatus("", ServingStatus.NOT_SERVING);
        HttpResponse<String> notReady = client.send(HttpRequest.newBuilder(client.uri().resolve("/readyz")).build());
        HttpResponse<String> stillLive = client.send(HttpRequest.newBuilder(client.uri().resolve("/healthz")).build());

        assertThat(notReady.statusCode()).isEqualTo(503);
        assertThat(stillLive.statusCode()).isEqualTo(200);
    }

    @Test
    void securityHeadersAreSet() {
        GatewayClient.Response response = client.execute("{ userCount }");

        assertThat(response.headers().firstValue("x-content-type-options")).hasValue("nosniff");
        assertThat(response.headers().firstValue("referrer-policy")).hasValue("no-referrer");
        assertThat(response.headers().firstValue("cross-origin-opener-policy")).hasValue("same-origin");
    }

    @Test
    void aWebSocketFromAnotherSiteIsRefused() {
        Throwable failure = catchThrowable(() -> HttpClient.newHttpClient().newWebSocketBuilder()
                .subprotocols("graphql-transport-ws")
                .header("Origin", "https://evil.example")
                .buildAsync(URI.create("ws://localhost:" + port + "/"), new WebSocket.Listener() {
                })
                .join());

        assertThat(failure).isInstanceOf(CompletionException.class)
                .cause().isInstanceOf(WebSocketHandshakeException.class);
        assertThat(((WebSocketHandshakeException) failure.getCause()).getResponse().statusCode()).isEqualTo(403);
    }
}
