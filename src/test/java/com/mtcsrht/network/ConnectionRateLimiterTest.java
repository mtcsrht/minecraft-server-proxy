package com.mtcsrht.network;

import com.mtcsrht.Config;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class ConnectionRateLimiterTest {
    private static final int BURST = Integer.parseInt(Config.get("token.amount"));
    private static final Duration REFILL = Duration.ofSeconds(Long.parseLong(Config.get("token.refill")));

    private final ConnectionRateLimiter limiter = new ConnectionRateLimiter();

    @Test
    void limitsBurstPerAddressAndRefillsOneConnection() throws Exception {
        InetAddress first = InetAddress.ofLiteral("192.0.2.1");
        InetAddress second = InetAddress.ofLiteral("192.0.2.2");

        for (int i = 0; i < BURST; i++) {
            assertTrue(limiter.tryAcquire(first));
        }
        assertFalse(limiter.tryAcquire(first));
        assertTrue(limiter.tryAcquire(second));

        Thread.sleep(REFILL.plusMillis(100));
        assertTrue(limiter.tryAcquire(first));
        assertFalse(limiter.tryAcquire(first));
    }
}
