package com.mtcsrht.network;

import com.mtcsrht.Config;

import java.net.InetAddress;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class ConnectionRateLimiter {

    private static final int CAPACITY = Integer.parseInt(Config.get("token.amount"));
    private static final double NANOS_PER_TOKEN =
            Duration.ofSeconds(Long.parseLong(Config.get("token.refill"))).toNanos();

    // After this long a bucket is full again, so forgetting it changes nothing.
    private static final double NANOS_TO_FULL = CAPACITY * NANOS_PER_TOKEN;
    private static final Duration CLEANUP_INTERVAL = Duration.ofMinutes(1);

    private final Map<InetAddress, Bucket> buckets = new ConcurrentHashMap<>();

    public ConnectionRateLimiter() {
        Thread.ofVirtual().name("rate-limiter-cleanup").start(this::cleanupLoop);
    }

    private void cleanupLoop() {
        try {
            while (!Thread.currentThread().isInterrupted()) {
                Thread.sleep(CLEANUP_INTERVAL);
                long now = System.nanoTime();
                buckets.values().removeIf(b -> now - b.lastRefill >= NANOS_TO_FULL);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public boolean tryAcquire(InetAddress ip) {
        return buckets.computeIfAbsent(ip, _ -> new Bucket()).tryConsume();
    }

    private static class Bucket {

        private double tokens = CAPACITY;
        private volatile long lastRefill = System.nanoTime();

        boolean tryConsume() {
            long now = System.nanoTime();
            tokens = Math.min(CAPACITY, tokens + (now - lastRefill) / NANOS_PER_TOKEN);
            lastRefill = now;

            if (tokens < 1) return false;
            tokens--;
            return true;
        }
    }
}
