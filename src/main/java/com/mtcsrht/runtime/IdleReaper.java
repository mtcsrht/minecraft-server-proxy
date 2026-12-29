package com.mtcsrht.runtime;

import com.mtcsrht.routing.Backend;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class IdleReaper {

    private static final Logger log = LoggerFactory.getLogger(IdleReaper.class);
    private static final Duration CHECK_INTERVAL = Duration.ofSeconds(60);
    private static final Duration IDLE_TIMEOUT = Duration.ofMinutes(5);

    private record Usage(int players, long emptySince) {
    }

    private final Map<Backend, Usage> usages = new ConcurrentHashMap<>();
    private final ServerLifecycleManager lifecycle;
    private final Duration checkInterval;
    private final Duration idleTimeout;

    public IdleReaper(ServerLifecycleManager lifecycle, Collection<Backend> backends) {
        this(lifecycle, backends, CHECK_INTERVAL, IDLE_TIMEOUT);
    }

    IdleReaper(ServerLifecycleManager lifecycle, Collection<Backend> backends,
               Duration checkInterval, Duration idleTimeout) {
        this.lifecycle = lifecycle;
        this.checkInterval = checkInterval;
        this.idleTimeout = idleTimeout;
        backends.forEach(backend -> usages.put(backend, new Usage(0, System.nanoTime())));
    }

    public Thread start() {
        return Thread.ofVirtual().name("idle-reaper").start(() -> {
            try {
                while (true) {
                    Thread.sleep(checkInterval);
                    stopIdles();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    public void playerJoined(Backend backend) {
        usages.computeIfPresent(backend, (_, usage) -> new Usage(usage.players() + 1, usage.emptySince()));
    }

    public void playerLeft(Backend backend) {
        usages.computeIfPresent(backend, (_, usage) -> new Usage(usage.players() - 1, System.nanoTime()));
    }

    private void stopIdles() {
        usages.keySet().stream()
                .filter(this::isIdle)
                .forEach(backend -> Thread.ofVirtual().start(() -> stopIfStillIdle(backend)));
    }

    private void stopIfStillIdle(Backend backend) {
        try {
            lifecycle.stopIf(backend, () -> isIdle(backend));
        } catch (RuntimeException e) {
            log.error("Couldn't stop {}", backend.serverId(), e);
        }
    }

    private boolean isIdle(Backend backend) {
        Usage usage = usages.get(backend);
        return usage.players() == 0 && System.nanoTime() - usage.emptySince() >= idleTimeout.toNanos();
    }
}
