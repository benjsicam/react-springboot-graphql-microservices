package io.github.benjsicam.blog.gateway.testing;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import tools.jackson.databind.JsonNode;

/**
 * A GraphQL over WebSocket client (the graphql-transport-ws protocol of graphql-ws, which the web app uses), for the
 * subscription tests. Every message the gateway sends is queued for {@link #next}.
 */
public final class SubscriptionClient implements AutoCloseable {

    private static final Duration WAIT = Duration.ofSeconds(10);

    private final WebSocket webSocket;

    private final BlockingQueue<JsonNode> queue;

    private SubscriptionClient(WebSocket webSocket, BlockingQueue<JsonNode> queue) {
        this.webSocket = webSocket;
        this.queue = queue;
    }

    /** Opens a WebSocket to the gateway, with the cookies given, and waits for connection_ack. */
    public static SubscriptionClient connect(int port, String cookieHeader) {
        BlockingQueue<JsonNode> queue = new LinkedBlockingQueue<>();
        WebSocket.Builder builder = HttpClient.newHttpClient().newWebSocketBuilder()
                .subprotocols("graphql-transport-ws");
        if (cookieHeader != null && !cookieHeader.isEmpty()) {
            builder.header("Cookie", cookieHeader);
        }
        WebSocket webSocket = builder.buildAsync(URI.create("ws://localhost:" + port + "/"), new Listener(queue))
                .join();
        SubscriptionClient client = new SubscriptionClient(webSocket, queue);
        client.send(Map.of("type", "connection_init"));
        JsonNode ack = client.next();
        if (!"connection_ack".equals(ack.path("type").asString())) {
            throw new IllegalStateException("Expected connection_ack, got " + ack);
        }
        return client;
    }

    public void subscribe(String id, String query, Map<String, ?> variables) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("query", query);
        payload.put("variables", variables);
        send(Map.of("id", id, "type", "subscribe", "payload", payload));
    }

    /** The next message from the gateway, other than pings. Fails after 10 seconds without one. */
    public JsonNode next() {
        try {
            while (true) {
                JsonNode message = queue.poll(WAIT.toMillis(), TimeUnit.MILLISECONDS);
                if (message == null) {
                    throw new IllegalStateException("No message from the gateway in " + WAIT);
                }
                String type = message.path("type").asString();
                if (type.equals("ping")) {
                    send(Map.of("type", "pong"));
                } else if (!type.equals("pong")) {
                    return message;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** The next message, if one comes within the time given. */
    public JsonNode poll(Duration timeout) throws InterruptedException {
        return queue.poll(timeout.toMillis(), TimeUnit.MILLISECONDS);
    }

    private void send(Map<String, ?> message) {
        webSocket.sendText(GatewayClient.JSON.writeValueAsString(message), true).join();
    }

    @Override
    public void close() {
        webSocket.sendClose(WebSocket.NORMAL_CLOSURE, "done").exceptionally(e -> null).join();
    }

    private static final class Listener implements WebSocket.Listener {

        private final BlockingQueue<JsonNode> queue;

        private final StringBuilder text = new StringBuilder();

        Listener(BlockingQueue<JsonNode> queue) {
            this.queue = queue;
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            text.append(data);
            if (last) {
                queue.add(GatewayClient.JSON.readTree(text.toString()));
                text.setLength(0);
            }
            webSocket.request(1);
            return null;
        }
    }
}
