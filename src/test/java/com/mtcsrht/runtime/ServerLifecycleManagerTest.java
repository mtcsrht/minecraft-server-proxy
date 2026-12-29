package com.mtcsrht.runtime;

import com.mtcsrht.routing.Backend;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ServerLifecycleManagerTest {
    private static final Backend MC = new Backend("mc", "localhost", 25566);

    private final StubRuntime runtime = new StubRuntime();
    private final ServerLifecycleManager lifecycle = new ServerLifecycleManager(runtime);

    @Test
    void concurrentCallersShareOneStartup() throws Exception {
        var first = lifecycle.ensureRunning(MC);
        var second = lifecycle.ensureRunning(MC);

        assertSame(first, second);
        assertTrue(runtime.started.await(5, TimeUnit.SECONDS));
        assertFalse(first.isDone());

        runtime.ready = true;
        first.get(5, TimeUnit.SECONDS);
        assertEquals(1, runtime.starts.get());
    }

    @Test
    void doesNotStartServerThatIsAlreadyReady() throws Exception {
        runtime.ready = true;

        lifecycle.ensureRunning(MC).get(5, TimeUnit.SECONDS);

        assertEquals(0, runtime.starts.get());
    }

    @Test
    void failedStartupReachesCallerAndCanBeRetried() throws Exception {
        runtime.failure = new IllegalStateException("boom");
        var failed = lifecycle.ensureRunning(MC);
        var thrown = assertThrows(ExecutionException.class, () -> failed.get(5, TimeUnit.SECONDS));
        assertSame(runtime.failure, thrown.getCause());

        runtime.failure = null;
        runtime.ready = true;
        lifecycle.ensureRunning(MC).get(5, TimeUnit.SECONDS);
    }

    @Test
    void stopIsSkippedWhileServerIsStarting() throws Exception {
        var startup = lifecycle.ensureRunning(MC);
        assertTrue(runtime.started.await(5, TimeUnit.SECONDS));

        lifecycle.stopIf(MC, () -> true);
        assertEquals(0, runtime.stops.get());

        runtime.ready = true;
        startup.get(5, TimeUnit.SECONDS);
        lifecycle.stopIf(MC, () -> true);
        assertEquals(1, runtime.stops.get());
    }

    @Test
    void startupWaitsForStopToFinish() throws Exception {
        runtime.ready = true;
        runtime.finishStop = new CountDownLatch(1);
        var stopping = Thread.ofVirtual().start(() -> lifecycle.stopIf(MC, () -> true));
        assertTrue(runtime.stopEntered.await(5, TimeUnit.SECONDS));

        var startup = lifecycle.ensureRunning(MC);
        assertThrows(TimeoutException.class, () -> startup.get(100, TimeUnit.MILLISECONDS));
        assertEquals(0, runtime.starts.get());

        runtime.finishStop.countDown();
        assertTrue(stopping.join(Duration.ofSeconds(5)));
        assertTrue(runtime.started.await(5, TimeUnit.SECONDS));
        runtime.ready = true;
        startup.get(5, TimeUnit.SECONDS);
        assertEquals(1, runtime.starts.get());
    }

    @Test
    void doesNotStopWhenConditionFailsOrServerIsNotReady() {
        lifecycle.stopIf(MC, () -> true);
        runtime.ready = true;
        lifecycle.stopIf(MC, () -> false);

        assertEquals(0, runtime.stops.get());
    }

    @Test
    void playerJoiningAfterIdleCheckGetsRestartedServer() throws Exception {
        runtime.ready = true;
        var joined = new AtomicReference<CompletableFuture<Void>>();

        lifecycle.stopIf(MC, () -> {
            joined.set(lifecycle.ensureRunning(MC));
            return true;
        });

        assertTrue(runtime.started.await(5, TimeUnit.SECONDS));
        assertEquals(1, runtime.stops.get());
        assertFalse(joined.get().isDone());
        runtime.ready = true;
        joined.get().get(5, TimeUnit.SECONDS);
    }

    private static class StubRuntime implements ServerRuntime {
        final AtomicInteger starts = new AtomicInteger();
        final CountDownLatch started = new CountDownLatch(1);
        final AtomicInteger stops = new AtomicInteger();
        final CountDownLatch stopEntered = new CountDownLatch(1);
        volatile CountDownLatch finishStop = new CountDownLatch(0);
        volatile boolean ready;
        volatile RuntimeException failure;

        @Override
        public void start(Backend backend) {
            starts.incrementAndGet();
            started.countDown();
            if (failure != null) throw failure;
        }

        @Override
        public void stop(Backend backend) {
            stops.incrementAndGet();
            stopEntered.countDown();
            try {
                finishStop.await();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            ready = false;
        }

        @Override
        public boolean isReady(Backend backend) {
            return ready;
        }
    }
}
