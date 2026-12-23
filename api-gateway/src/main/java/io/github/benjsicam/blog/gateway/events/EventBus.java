package io.github.benjsicam.blog.gateway.events;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.observation.transport.ReceiverContext;
import io.micrometer.observation.transport.SenderContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.ReactiveRedisMessageListenerContainer;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

/**
 * The events of the subscriptions, between gateway replicas, through Redis pub/sub: the replica whose mutation
 * publishes an event is not the one its subscribers are connected to. Each event carries the trace context of its
 * publisher (W3C traceparent and tracestate) in its {@code _traceContext} member, named as in the other
 * implementations of the blog: publishing is a producer span, and each event that a subscription receives is a consumer
 * span of the mutation's trace. The trace shows who got the event, on which replica, and when; an event that the
 * subscription's filter drops is marked so.
 */
@Component
public class EventBus {

    public static final String POST_ADDED = "postAdded";

    public static final String COMMENT_ADDED = "commentAdded";

    /** The member of an event's JSON object that carries the trace context of its publisher. */
    static final String TRACE_CONTEXT_KEY = "_traceContext";

    private static final String CHANNEL_PREFIX = "gateway:";

    private static final String OBSERVATION_NAME = "gateway.pubsub";

    private final StringRedisTemplate redis;

    private final ReactiveRedisMessageListenerContainer listeners;

    private final JsonMapper jsonMapper;

    private final ObservationRegistry observations;

    public EventBus(StringRedisTemplate redis, ReactiveRedisMessageListenerContainer listeners, JsonMapper jsonMapper,
            ObservationRegistry observations) {
        this.redis = redis;
        this.listeners = listeners;
        this.jsonMapper = jsonMapper;
        this.observations = observations;
    }

    /** Publishes an event to a topic, in a producer span. */
    public void publish(String topic, Object event) {
        SenderContext<Map<String, String>> context = new SenderContext<>((carrier, key, value) -> carrier.put(key, value));
        context.setCarrier(new HashMap<>());
        context.setRemoteServiceName("redis");

        observation(topic, "send", context).observe(() -> {
            ObjectNode message = jsonMapper.valueToTree(event);
            if (!context.getCarrier().isEmpty()) {
                message.set(TRACE_CONTEXT_KEY, jsonMapper.valueToTree(context.getCarrier()));
            }
            redis.convertAndSend(CHANNEL_PREFIX + topic, jsonMapper.writeValueAsString(message));
        });
    }

    /** The events of a topic, from now on, that {@code keep} keeps; until the subscription ends. */
    public <T> Flux<T> subscribe(String topic, Class<T> type, Predicate<T> keep) {
        return listeners.receive(ChannelTopic.of(CHANNEL_PREFIX + topic))
                .handle((message, sink) -> {
                    T event = receive(topic, type, keep, message.getMessage());
                    if (event != null) {
                        sink.next(event);
                    }
                });
    }

    /** The event of a message, if the subscription keeps it, in a consumer span of the publisher's trace. */
    private <T> T receive(String topic, Class<T> type, Predicate<T> keep, String message) {
        ObjectNode json = (ObjectNode) jsonMapper.readTree(message);
        JsonNode traceContext = json.remove(TRACE_CONTEXT_KEY);

        Map<String, String> carrier = new HashMap<>();
        if (traceContext != null && traceContext.isObject()) {
            for (String key : traceContext.propertyNames()) {
                carrier.put(key, traceContext.get(key).asString());
            }
        }
        ReceiverContext<Map<String, String>> context = new ReceiverContext<>(Map::get);
        context.setCarrier(carrier);
        context.setRemoteServiceName("redis");

        Observation observation = observation(topic, "process", context).start();
        try {
            T event = jsonMapper.treeToValue(json, type);
            boolean kept = keep.test(event);
            if (!kept) {
                observation.highCardinalityKeyValue("messaging.event.filtered", "true");
            }
            return kept ? event : null;
        } catch (RuntimeException e) {
            observation.error(e);
            throw e;
        } finally {
            observation.stop();
        }
    }

    private Observation observation(String topic, String operation, Observation.Context context) {
        return Observation.createNotStarted(OBSERVATION_NAME, () -> context, observations)
                .contextualName(operation + " " + topic)
                .lowCardinalityKeyValue("messaging.system.name", "redis")
                .lowCardinalityKeyValue("messaging.destination.name", topic)
                .lowCardinalityKeyValue("messaging.operation.type", operation);
    }
}
