package io.github.benjsicam.blog.search.opensearch;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The OpenSearch cluster that holds the index, over its REST API. Each request is a client span named after its
 * operation and target (search blog-search, bulk blog-search-write), whose attributes never hold a query or a
 * document: they are users' words.
 */
public class OpenSearchClient {

    /**
     * How long one request may take, so that a node that hangs fails the search rather than holding it until the
     * gateway's deadline.
     */
    public static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);

    /**
     * How many times a request is sent again after a failure to reach the cluster or an overloaded node (429 too: a
     * node that sheds load says so), but not after a timeout: each attempt would wait for it once more.
     */
    private static final int MAX_RETRIES = 2;

    private static final Set<Integer> RETRY_STATUSES = Set.of(429, 502, 503, 504);

    private final HttpClient http;

    private final JsonMapper json;

    private final ObservationRegistry observations;

    private final String baseUrl;

    private final String authorization;

    public OpenSearchClient(String url, String username, String password, JsonMapper json,
            ObservationRegistry observations) {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException exception) {
            // Not the URL itself, which may hold a password
            throw new IllegalArgumentException("opensearch: invalid OPENSEARCH_URL");
        }

        // Credentials go in a header, never in the URL, which is logged and traced
        String user = username;
        String secret = password;
        if ((user == null || user.isEmpty()) && uri.getRawUserInfo() != null) {
            String[] userInfo = uri.getRawUserInfo().split(":", 2);
            user = URLDecoder.decode(userInfo[0], StandardCharsets.UTF_8);
            secret = userInfo.length > 1 ? URLDecoder.decode(userInfo[1], StandardCharsets.UTF_8) : "";
        }
        this.authorization = user == null || user.isEmpty() ? null : "Basic " + Base64.getEncoder()
                .encodeToString((user + ":" + (secret == null ? "" : secret)).getBytes(StandardCharsets.UTF_8));

        String port = uri.getPort() < 0 ? "" : ":" + uri.getPort();
        String path = uri.getRawPath() == null ? "" : uri.getRawPath().replaceAll("/+$", "");
        this.baseUrl = uri.getScheme() + "://" + uri.getHost() + port + path;
        this.http = HttpClient.newBuilder().connectTimeout(REQUEST_TIMEOUT).build();
        this.json = json;
        this.observations = observations;
    }

    /** A search on an index or alias: its hits, their sort values and highlights, and how many it found. */
    public JsonNode search(String target, Object body) {
        try {
            return request("search", target, "POST", "/" + encode(target) + "/_search", toJson(body), false);
        } catch (RuntimeException exception) {
            throw unavailable(exception);
        }
    }

    /**
     * Applies actions to the index of a write alias, with external versions: an action older than the document's
     * version (a change indexed twice, the later first) is refused with 409 and changes nothing, which is what it
     * should do. Returns the ids of the actions that failed otherwise, and how many failed of each error type.
     */
    public BulkResult bulk(String alias, List<BulkAction> actions) {
        StringBuilder lines = new StringBuilder();
        for (BulkAction action : actions) {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("_id", action.id());
            meta.put("version", action.version());
            meta.put("version_type", "external");
            if (action.document() != null) {
                lines.append(toJson(Map.of("index", meta))).append('\n');
                lines.append(toJson(action.document())).append('\n');
            } else {
                lines.append(toJson(Map.of("delete", meta))).append('\n');
            }
        }

        JsonNode response;
        try {
            // require_alias: if the index is gone, writing must fail rather than create an index without its mappings
            response = request("bulk", alias, "POST", "/" + encode(alias) + "/_bulk?require_alias=true",
                    lines.toString(), true);
        } catch (RuntimeException exception) {
            throw unavailable(exception);
        }

        List<String> failed = new ArrayList<>();
        Map<String, Integer> failures = new LinkedHashMap<>();
        for (JsonNode item : response.path("items")) {
            for (JsonNode outcome : item) {
                int status = outcome.path("status").asInt();
                // 409: an older version, which changes nothing; 404 not_found: a delete of a document never indexed
                boolean neverIndexed = status == 404 && "not_found".equals(outcome.path("result").asString());
                if (status < 300 || status == 409 || neverIndexed) {
                    continue;
                }
                String type = outcome.path("error").path("type").asString(String.valueOf(status));
                failed.add(outcome.path("_id").asString());
                failures.merge(type, 1, Integer::sum);
            }
        }

        // require_alias refuses each action when the index is gone: the index is to be created again, not the actions
        // retried one by one
        if (failures.containsKey("index_not_found_exception")) {
            throw unavailable(new OpenSearchStatusException(404, "index_not_found_exception"));
        }
        return new BulkResult(failed, failures);
    }

    /** Whether an index exists. */
    public boolean exists(String index) {
        try {
            request("indices.exists", index, "HEAD", "/" + encode(index), null, false);
            return true;
        } catch (OpenSearchStatusException exception) {
            if (exception.getStatus() == 404) {
                return false;
            }
            throw exception;
        }
    }

    /** Creates an index, with its settings and mappings, unless it exists. */
    public void create(String index, JsonNode definition) {
        try {
            request("indices.create", index, "PUT", "/" + encode(index), toJson(definition), false);
        } catch (OpenSearchStatusException exception) {
            if (!"resource_already_exists_exception".equals(exception.getType())) {
                throw exception;
            }
        }
    }

    /** Whether an index has every record: whether {@link #markFilled} marked it. */
    public boolean filled(String index) {
        JsonNode mappings = request("indices.get_mapping", index, "GET", "/" + encode(index) + "/_mapping", null,
                false);
        return mappings.path(index).path("mappings").path("_meta").path("filled").asBoolean(false);
    }

    /**
     * Marks an index as having every record, in its mapping's metadata, so that it survives restarts of search-svc:
     * until then, each start fills it again.
     */
    public void markFilled(String index) {
        request("indices.put_mapping", index, "PUT", "/" + encode(index) + "/_mapping",
                toJson(Map.of("_meta", Map.of("filled", true))), false);
    }

    /** The indices an alias points to: none when it does not exist. */
    public List<String> aliased(String alias) {
        try {
            JsonNode indices = request("indices.get_alias", alias, "GET", "/_alias/" + encode(alias), null, false);
            return new ArrayList<>(indices.propertyNames());
        } catch (OpenSearchStatusException exception) {
            if (exception.getStatus() == 404) {
                return List.of();
            }
            throw exception;
        }
    }

    /** Applies alias actions at once: a search sees the old index or the new one, never neither. */
    public void updateAliases(List<Map<String, Object>> actions) {
        request("indices.update_aliases", "_aliases", "POST", "/_aliases", toJson(Map.of("actions", actions)), false);
    }

    /** Deletes an index. */
    public void delete(String index) {
        request("indices.delete", index, "DELETE", "/" + encode(index), null, false);
    }

    /** Makes what was indexed searchable now, rather than within the index's refresh interval: for tests. */
    public void refresh(String target) {
        request("indices.refresh", target, "POST", "/" + encode(target) + "/_refresh", null, false);
    }

    /** Checks that the cluster answers, for the health service. */
    public void ping() {
        try {
            request("ping", "cluster", "HEAD", "/", null, false);
        } catch (RuntimeException exception) {
            throw unavailable(exception);
        }
    }

    /**
     * Sends a request of an operation on a target (an index or alias, for the span), with a JSON body or, for a bulk
     * request, NDJSON lines, and returns its JSON answer: an empty object when it has none.
     */
    private JsonNode request(String operation, String target, String method, String path, String body,
            boolean ndjson) {
        Observation observation = Observation.createNotStarted("opensearch", observations)
                .contextualName(operation + " " + target)
                .lowCardinalityKeyValue("db.system.name", "opensearch")
                .lowCardinalityKeyValue("db.operation.name", operation)
                .lowCardinalityKeyValue("db.collection.name", target);
        return observation.observe(() -> {
            HttpResponse<String> response = send(method, path, body, ndjson);
            observation.highCardinalityKeyValue("http.response.status_code", String.valueOf(response.statusCode()));
            if (response.statusCode() >= 300) {
                throw new OpenSearchStatusException(response.statusCode(), errorType(response));
            }
            if (response.body() == null || response.body().isEmpty()) {
                return json.createObjectNode();
            }
            return json.readTree(response.body());
        });
    }

    /** Sends a request, and again when the cluster cannot be reached or a node is overloaded. */
    private HttpResponse<String> send(String method, String path, String body, boolean ndjson) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(REQUEST_TIMEOUT)
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        if (body != null) {
            request.header("Content-Type", ndjson ? "application/x-ndjson" : "application/json");
        }
        if (authorization != null) {
            request.header("Authorization", authorization);
        }

        for (int attempt = 0; ; attempt++) {
            try {
                HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
                if (!RETRY_STATUSES.contains(response.statusCode()) || attempt == MAX_RETRIES) {
                    return response;
                }
            } catch (HttpTimeoutException exception) {
                // A node that hangs is not asked again: see MAX_RETRIES
                throw new IllegalStateException("opensearch: no answer within " + REQUEST_TIMEOUT.toMillis() + " ms",
                        exception);
            } catch (IOException exception) {
                if (attempt == MAX_RETRIES) {
                    throw new IllegalStateException("opensearch: " + exception, exception);
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("opensearch: interrupted", exception);
            }
            sleep(100L * (attempt + 1));
        }
    }

    /** The type of an error answer: an object with a type, or a sentence ("alias [blog-search] missing"), not kept. */
    private String errorType(HttpResponse<String> response) {
        try {
            JsonNode error = json.readTree(response.body()).path("error");
            if (error.isObject() && error.hasNonNull("type")) {
                return error.get("type").asString();
            }
        } catch (JacksonException | IllegalArgumentException exception) {
            // Not JSON, or no body (HEAD)
        }
        return String.valueOf(response.statusCode());
    }

    /**
     * An error as search-svc's callers see it: unavailable, unless OpenSearch refused the request itself (a 4xx answer
     * other than 404 and 429), which is a bug.
     */
    private static RuntimeException unavailable(RuntimeException exception) {
        if (exception instanceof OpenSearchStatusException statusException) {
            int status = statusException.getStatus();
            if (status != 404 && status != 429 && status < 500) {
                return exception;
            }
        }
        if (exception instanceof OpenSearchUnavailableException) {
            return exception;
        }
        return new OpenSearchUnavailableException(exception.getMessage(), exception);
    }

    private String toJson(Object value) {
        return json.writeValueAsString(value);
    }

    private static String encode(String name) {
        return URLEncoder.encode(name, StandardCharsets.UTF_8);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("opensearch: interrupted", exception);
        }
    }
}
