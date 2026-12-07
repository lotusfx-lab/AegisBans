package dev.aegisbans.core.util;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** Tiny size-bounded TTL cache for expensive, rarely-changing lookups. */
public final class TtlCache<K, V> {

    private final ConcurrentHashMap<K, Entry<V>> entries = new ConcurrentHashMap<>();
    private final long ttlMillis;
    private final int maxEntries;

    public TtlCache(long ttlMillis, int maxEntries) {
        this.ttlMillis = ttlMillis;
        this.maxEntries = maxEntries;
    }

    public V get(K key, Function<K, V> loader) {
        long now = System.currentTimeMillis();
        Entry<V> entry = entries.get(key);
        if (entry != null && now - entry.createdAt < ttlMillis) {
            return entry.value;
        }
        V value = loader.apply(key);
        if (entries.size() > maxEntries) {
            entries.clear();
        }
        entries.put(key, new Entry<>(value, now));
        return value;
    }

    public void invalidate(K key) {
        entries.remove(key);
    }

    public void clear() {
        entries.clear();
    }

    private record Entry<V>(V value, long createdAt) {
    }
}
