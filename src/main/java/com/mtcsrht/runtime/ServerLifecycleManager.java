package com.mtcsrht.runtime;

import com.mtcsrht.routing.Backend;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;

public class ServerLifecycleManager {

    private static final Logger log = LoggerFactory.getLogger(ServerLifecycleManager.class);
    private static final Duration START_TIMEOUT = Duration.ofMinutes(3);

    private final ServerRuntime runtime;
    private final Map<String, ServerState> states = new ConcurrentHashMap<>();

    private final Map<String, ReentrantLock> locks = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<Void>> startups = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public ServerLifecycleManager(ServerRuntime runtime) {
        this.runtime = runtime;
    }

    public void stopIf(Backend backend, BooleanSupplier condition) {
        String id = backend.serverId();
        ReentrantLock lock = lockFor(id);
        if (!lock.tryLock()) {
            log.debug("Not stopping {}: it is already starting or stopping", id);
            return;
        }
        try {
            if (!condition.getAsBoolean() || !runtime.isReady(backend)) {
                return;
            }
            log.info("Stopping {}", id);
            states.put(id, ServerState.STOPPING);
            runtime.stop(backend);
            states.put(id, ServerState.STOPPED);
            log.info("{} stopped", id);
        } catch (RuntimeException e) {
            states.remove(id);
            throw e;
        } finally {
            lock.unlock();
        }
    }

    public CompletableFuture<Void> ensureRunning(Backend backend) {
        return startups.computeIfAbsent(backend.serverId(),
                _ -> CompletableFuture.runAsync(() -> startAndWait(backend), executor));
    }

    private void startAndWait(Backend backend) {
        String id = backend.serverId();
        ReentrantLock lock = lockFor(id);
        lock.lock();
        try {
            if (!runtime.isReady(backend)) {
                log.info("Waking up {}", id);
                long startedAt = System.nanoTime();
                states.put(id, ServerState.STARTING);
                runtime.start(backend);
                long deadline = startedAt + START_TIMEOUT.toNanos();
                while (!runtime.isReady(backend)) {
                    if (System.nanoTime() - deadline > 0) {
                        throw new IllegalStateException(id + " not ready after " + START_TIMEOUT);
                    }
                    Thread.sleep(1000);
                }
                log.info("{} ready after {}s", id, Duration.ofNanos(System.nanoTime() - startedAt).toSeconds());
            }
            states.put(id, ServerState.RUNNING);
        } catch (InterruptedException e) {
            states.remove(id);
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while starting " + id, e);
        } catch (RuntimeException e) {
            states.remove(id);
            throw e;
        } finally {
            startups.remove(id);
            lock.unlock();
        }
    }

    private ReentrantLock lockFor(String id) {
        return locks.computeIfAbsent(id, _ -> new ReentrantLock());
    }
}
