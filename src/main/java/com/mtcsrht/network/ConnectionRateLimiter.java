package com.mtcsrht.network;

import java.net.InetAddress;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class ConnectionRateLimiter {

    private static final Duration CLEANUP_INTERVAL = Duration.ofMinutes(1);

    private final int burst;
    private final double nanosPerToken;
    private final Map<InetAddress, Bucket> buckets = new ConcurrentHashMap<>();

    public ConnectionRateLimiter(int burst, Duration refill) {
        this.burst = burst;
        this.nanosPerToken = refill.toNanos();
        Thread.ofVirtual().name("rate-limiter-cleanup").start(this::cleanupLoop);
    }

    private void cleanupLoop() {
        // After this long a bucket is full again, so forgetting it changes nothing.
        double nanosToFull = burst * nanosPerToken;
        try {
            while (!Thread.currentThread().isInterrupted()) {
                Thread.sleep(CLEANUP_INTERVAL);
                long now = System.nanoTime();
                buckets.values().removeIf(b -> now - b.lastRefill >= nanosToFull);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public boolean tryAcquire(InetAddress ip) {
        return buckets.computeIfAbsent(ip, _ -> new Bucket()).tryConsume();
    }

    private class Bucket {

        private double tokens = burst;
        private volatile long lastRefill = System.nanoTime();

        boolean tryConsume() {
            long now = System.nanoTime();
            tokens = Math.min(burst, tokens + (now - lastRefill) / nanosPerToken);
            lastRefill = now;

            if (tokens < 1) return false;
            tokens--;
            return true;
        }
    }
}
