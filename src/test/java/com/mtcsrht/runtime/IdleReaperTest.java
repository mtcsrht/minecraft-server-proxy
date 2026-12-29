package com.mtcsrht.runtime;

import com.mtcsrht.routing.Backend;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class IdleReaperTest {
    private static final Backend MC1 = new Backend("mc1", "localhost", 25566);
    private static final Backend MC2 = new Backend("mc2", "localhost", 25567);

    private final BlockingQueue<Backend> stopped = new LinkedBlockingQueue<>();
    private final IdleReaper reaper = new IdleReaper(new ServerLifecycleManager(new RunningServers()),
            List.of(MC1, MC2), Duration.ofMillis(20), Duration.ofMillis(200));
    private Thread loop;

    @AfterEach
    void stopLoop() {
        if (loop != null) loop.interrupt();
    }

    @Test
    void stopsOnlyServersWithoutPlayers() throws Exception {
        reaper.playerJoined(MC1);
        loop = reaper.start();

        assertEquals(MC2, stopped.poll(5, TimeUnit.SECONDS));
        Thread.sleep(300);
        assertFalse(stopped.contains(MC1));
    }

    @Test
    void stopsServerOnceLastPlayerHasBeenGoneLongEnough() throws Exception {
        reaper.playerJoined(MC1);
        reaper.playerJoined(MC1);
        reaper.playerJoined(MC2);
        loop = reaper.start();

        reaper.playerLeft(MC1);
        assertNull(stopped.poll(300, TimeUnit.MILLISECONDS));

        long leftAt = System.nanoTime();
        reaper.playerLeft(MC1);
        assertEquals(MC1, stopped.poll(5, TimeUnit.SECONDS));
        assertTrue(System.nanoTime() - leftAt >= Duration.ofMillis(200).toNanos());
    }

    private class RunningServers implements ServerRuntime {
        @Override
        public void start(Backend backend) {
        }

        @Override
        public void stop(Backend backend) {
            stopped.add(backend);
        }

        @Override
        public boolean isReady(Backend backend) {
            return true;
        }
    }
}
