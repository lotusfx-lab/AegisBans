package dev.aegisbans.core.api;

import dev.aegisbans.api.AegisEvent;
import dev.aegisbans.api.AegisSubscription;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Small, allocation-light event bus backing the public API. */
public final class EventBus {

    private final ConcurrentHashMap<Class<?>, CopyOnWriteArrayList<Consumer<?>>> listeners =
            new ConcurrentHashMap<>();

    public <T extends AegisEvent> AegisSubscription subscribe(Class<T> type, Consumer<T> listener) {
        listeners.compute(type, (key, existing) -> {
            CopyOnWriteArrayList<Consumer<?>> bucket =
                    existing == null ? new CopyOnWriteArrayList<>() : existing;
            bucket.add(listener);
            return bucket;
        });
        return () -> listeners.compute(type, (key, bucket) -> {
            if (bucket == null) {
                return null;
            }
            bucket.remove(listener);
            return bucket.isEmpty() ? null : bucket;
        });
    }

    @SuppressWarnings("unchecked")
    public <T extends AegisEvent> void publish(T event) {
        for (var entry : listeners.entrySet()) {
            if (!entry.getKey().isInstance(event)) {
                continue;
            }
            for (Consumer<?> listener : entry.getValue()) {
                try {
                    ((Consumer<T>) listener).accept(event);
                } catch (RuntimeException ignored) {
                    // A broken listener must never break a punishment.
                }
            }
        }
    }
}
