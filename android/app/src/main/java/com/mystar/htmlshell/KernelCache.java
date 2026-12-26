/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Kernel cache module: a concurrent approximate-LRU cache with both
 * an entry cap and a byte cap, plus hit/miss/eviction counters so
 * every budget change is measurable instead of guessed.
 *
 * Why not a synchronized access-order LinkedHashMap (the previous
 * LocalSite path cache): every get() mutated the access order under
 * one global lock, so the WebView intercept threads (one per
 * subresource) serialised on each other during a page load. Here
 * reads are lock-free ConcurrentHashMap lookups; recency is a
 * per-entry sequence stamp updated on get, and eviction (only on
 * put, only while over budget) samples the map for the coldest
 * entries. Eviction is therefore approximate-LRU: a just-touched
 * entry can in principle be evicted under heavy churn, which for
 * path/byte caches costs one re-resolve/re-read, never correctness
 * (callers revalidate existence / length+mtime before serving).
 *
 * Byte accounting is caller-supplied per entry (file bytes, bitmap
 * bytes, 1 for path entries) and maintained as a running total, so
 * a memory budget is a hard bound rather than an entry-count proxy
 * that a few huge entries can blow through.
 *
 * Pure Java (no Android types): unit-tested and benchmarked on the
 * desktop JVM. Null keys/values are refused (ConcurrentHashMap
 * semantics); a value larger than the whole byte budget is not
 * retained.
 */
final class KernelCache<K, V> {

    /** Bytes charged for one value. */
    interface Sizer<V> {
        long sizeOf(V value);
    }

    private static final class Slot<V> {
        final V value;
        final long bytes;
        volatile long stamp;

        Slot(V value, long bytes, long stamp) {
            this.value = value;
            this.bytes = bytes;
            this.stamp = stamp;
        }
    }

    private final ConcurrentHashMap<K, Slot<V>> map =
            new ConcurrentHashMap<>();
    private final Sizer<V> sizer;
    private final AtomicLong sequence = new AtomicLong();
    private final AtomicLong totalBytes = new AtomicLong();
    private final AtomicLong hits = new AtomicLong();
    private final AtomicLong misses = new AtomicLong();
    private final AtomicLong evictions = new AtomicLong();
    private volatile int maxEntries;
    private volatile long maxBytes;

    KernelCache(int maxEntries, long maxBytes, Sizer<V> sizer) {
        this.maxEntries = Math.max(1, maxEntries);
        this.maxBytes = Math.max(1L, maxBytes);
        this.sizer = sizer;
    }

    V get(K key) {
        if (key == null) return null;
        Slot<V> slot = map.get(key);
        if (slot == null) {
            misses.incrementAndGet();
            return null;
        }
        slot.stamp = sequence.incrementAndGet();
        hits.incrementAndGet();
        return slot.value;
    }

    /** Lookup without touching recency or counters (validation). */
    V peek(K key) {
        if (key == null) return null;
        Slot<V> slot = map.get(key);
        return slot == null ? null : slot.value;
    }

    void put(K key, V value) {
        if (key == null || value == null) return;
        long bytes = Math.max(1L, sizer.sizeOf(value));
        if (bytes > maxBytes) {
            // One entry bigger than the whole budget is never
            // retained; drop any previous smaller entry for the key
            // so a grown file cannot be served stale from cache.
            remove(key);
            return;
        }
        Slot<V> next = new Slot<>(value, bytes,
                sequence.incrementAndGet());
        Slot<V> prev = map.put(key, next);
        totalBytes.addAndGet(bytes - (prev == null ? 0L : prev.bytes));
        evictOverBudget();
    }

    V remove(K key) {
        if (key == null) return null;
        Slot<V> prev = map.remove(key);
        if (prev == null) return null;
        totalBytes.addAndGet(-prev.bytes);
        return prev.value;
    }

    void clear() {
        map.clear();
        totalBytes.set(0L);
    }

    int size() {
        return map.size();
    }

    long bytes() {
        return totalBytes.get();
    }

    long hits() {
        return hits.get();
    }

    long misses() {
        return misses.get();
    }

    long evictions() {
        return evictions.get();
    }

    /** Shrink/grow budgets live (perf mode / thermal step-down);
     *  a shrink evicts immediately so eco/severe-heat actually
     *  releases the memory instead of only capping future puts. */
    void setBudgets(int entries, long bytes) {
        maxEntries = Math.max(1, entries);
        maxBytes = Math.max(1L, bytes);
        evictOverBudget();
    }

    /**
     * Shed down to {@code keepFraction} of the current entry count
     * (graded onTrimMemory): 1 = keep all, 0 = clear. Coldest
     * entries go first.
     */
    void trimToFraction(double keepFraction) {
        if (keepFraction >= 1.0) return;
        if (keepFraction <= 0.0) {
            clear();
            return;
        }
        int target = (int) (map.size() * keepFraction);
        while (map.size() > target) {
            if (!evictColdest()) break;
        }
    }

    private void evictOverBudget() {
        // Bounded work per put: each pass removes at least one
        // entry or stops, so a racing putter cannot spin here.
        while (map.size() > maxEntries || totalBytes.get() > maxBytes) {
            if (!evictColdest()) break;
        }
    }

    /** Remove the entry with the oldest recency stamp. The scan is
     *  O(n) but runs only while over budget; n is the (small,
     *  capped) cache size, and concurrent puts may each evict one
     *  entry — the byte/entry totals stay consistent because only
     *  the thread that wins map.remove(key, slot) charges the
     *  accounting. */
    private boolean evictColdest() {
        K coldestKey = null;
        Slot<V> coldest = null;
        // Sampled scan: exact for small caches, bounded work for
        // large ones (a full 512-entry scan per put would cost
        // more than the file read the cache exists to avoid).
        int scanned = 0;
        for (Map.Entry<K, Slot<V>> e : map.entrySet()) {
            if (++scanned > 64 && map.size() > 64) break;
            Slot<V> slot = e.getValue();
            if (coldest == null || slot.stamp < coldest.stamp) {
                coldest = slot;
                coldestKey = e.getKey();
            }
        }
        if (coldestKey == null) return false;
        if (map.remove(coldestKey, coldest)) {
            totalBytes.addAndGet(-coldest.bytes);
            evictions.incrementAndGet();
            return true;
        }
        // Lost a race with a concurrent put/remove of that key;
        // report progress only if the map actually shrank is
        // unknowable cheaply — returning true lets the caller
        // re-check the budget, and the next scan sees fresh state.
        return true;
    }
}
