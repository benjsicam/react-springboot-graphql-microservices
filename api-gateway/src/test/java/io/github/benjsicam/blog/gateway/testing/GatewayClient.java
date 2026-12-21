package io.github.benjsicam.blog.gateway.testing;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A browser's view of the gateway, for the tests: it posts GraphQL operations as the web app does, and keeps the
 * cookies that the gateway sets (as a browser would, by name; a cookie set with Max-Age=0 is dropped).
 */
public final class GatewayClient {

    public static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpClient http = HttpClient.newHttpClient();

    private final URI uri;

    private final Map<String, String> cookies = new LinkedHashMap<>();

    public GatewayClient(int port) {
        this.uri = URI.create("http://localhost:" + port + "/");
    }

    /** A GraphQL response, with the HTTP status and headers it came with. */
    public record Response(int status, HttpHeaders headers, JsonNode body) {

        /** The value at a path of {@code data}, such as {@code "login.user.name"}. */
        public JsonNode data(String path) {
            JsonNode node = body.path("data");
            for (String name : path.split("\\.")) {
                node = node.path(name);
            }
            return node;
        }

        public JsonNode errors() {
            return body.path("errors");
        }

        /** The message of the first error, or null when there was none. */
        public String errorMessage() {
            return errors().isEmpty() ? null : errors().get(0).path("message").asString();
        }

        /** The code (extensions.code) of the first error, or null when there was none. */
        public String errorCode() {
            return errors().isEmpty() ? null : errors().get(0).path("extensions").path("code").asString();
        }

        /** The Set-Cookie headers of the response. */
        public List<String> setCookies() {
            return headers.allValues("set-cookie");
        }
    }

    public Response execute(String query) {
        return execute(query, Map.of());
    }

    public Response execute(String query, Map<String, ?> variables) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("query", query);
        body.put("variables", variables);
        return post(JSON.writeValueAsString(body), "application/json");
    }

    /** Posts a body as it is, with the content type given. */
    public Response post(String body, String contentType) {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri)
                .header("Content-Type", contentType)
                .header("Accept", "application/graphql-response+json, application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        String cookieHeader = cookieHeader();
        if (!cookieHeader.isEmpty()) {
            request.header("Cookie", cookieHeader);
        }
        HttpResponse<String> response = send(request.build());
        keepCookies(response.headers());
        JsonNode json = response.body().isEmpty() ? JSON.createObjectNode() : readOrEmpty(response.body());
        return new Response(response.statusCode(), response.headers(), json);
    }

    /** Sends any other request to the gateway, without cookies. */
    public HttpResponse<String> send(HttpRequest request) {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    public URI uri() {
        return uri;
    }

    public String cookie(String name) {
        return cookies.get(name);
    }

    public void setCookie(String name, String value) {
        cookies.put(name, value);
    }

    public void clearCookies() {
        cookies.clear();
    }

    public String cookieHeader() {
        List<String> pairs = new ArrayList<>();
        cookies.forEach((name, value) -> pairs.add(name + "=" + value));
        return String.join("; ", pairs);
    }

    private void keepCookies(HttpHeaders headers) {
        for (String setCookie : headers.allValues("set-cookie")) {
            String pair = setCookie.split(";", 2)[0];
            int equals = pair.indexOf('=');
            String name = pair.substring(0, equals).trim();
            String value = pair.substring(equals + 1).trim();
            if (value.isEmpty() || setCookie.contains("Max-Age=0")) {
                cookies.remove(name);
            } else {
                cookies.put(name, value);
            }
        }
    }

    private static JsonNode readOrEmpty(String body) {
        try {
            return JSON.readTree(body);
        } catch (RuntimeException e) {
            return JSON.createObjectNode().put("raw", body);
        }
    }
}
