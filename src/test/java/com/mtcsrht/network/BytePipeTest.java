package com.mtcsrht.network;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/** Runs over real loopback sockets: player <-> [client | BytePipe | backend] <-> server. */
class BytePipeTest {
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    private Socket player, client, backend, server;
    private Thread pipe;
    private final AtomicBoolean interruptedOnReturn = new AtomicBoolean();

    @BeforeEach
    void startPipe() throws IOException {
        try (var listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            player = new Socket(listener.getInetAddress(), listener.getLocalPort());
            client = listener.accept();
            backend = new Socket(listener.getInetAddress(), listener.getLocalPort());
            server = listener.accept();
        }
        // Reads fail instead of hanging the build when the pipe is broken.
        player.setSoTimeout((int) TIMEOUT.toMillis());
        server.setSoTimeout((int) TIMEOUT.toMillis());

        pipe = Thread.ofVirtual().start(() -> {
            BytePipe.run(client, backend);
            interruptedOnReturn.set(Thread.currentThread().isInterrupted());
        });
    }

    @AfterEach
    void closeSockets() throws IOException {
        for (Socket s : new Socket[]{player, client, backend, server}) {
            if (s != null) s.close();
        }
    }

    @Test
    void forwardsBothDirectionsWhileConnectionStaysOpen() throws IOException {
        for (int i = 0; i < 3; i++) {
            assertForwards(player, server, new byte[]{1, 0, (byte) i});
            assertForwards(server, player, new byte[]{(byte) 0xFF, (byte) i});
        }
        assertTrue(pipe.isAlive());
    }

    @Test
    void deliversLargePayloadIntactBeforeClosing() throws IOException {
        byte[] payload = new byte[4 * 1024 * 1024];
        new Random(42).nextBytes(payload);

        // Written from another thread: payload exceeds the socket buffers.
        Thread.startVirtualThread(() -> {
            try (Socket s = server) {
                s.getOutputStream().write(payload);
            } catch (IOException ignored) {
                // surfaces as a short read below
            }
        });

        assertArrayEquals(payload, player.getInputStream().readAllBytes());
    }

    @Test
    void clientDisconnectClosesBackend() throws Exception {
        player.close();
        assertEquals(-1, server.getInputStream().read());
        assertPipeFinishedAndClosed();
    }

    @Test
    void backendDisconnectClosesClient() throws Exception {
        server.close();
        assertEquals(-1, player.getInputStream().read());
        assertPipeFinishedAndClosed();
    }

    @Test
    void connectionResetClosesBothSides() throws Exception {
        player.setSoLinger(true, 0); // close() sends RST instead of FIN
        player.close();
        assertEquals(-1, server.getInputStream().read());
        assertPipeFinishedAndClosed();
    }

    @Test
    void interruptReturnsAndKeepsInterruptFlag() throws Exception {
        pipe.interrupt();
        assertTrue(pipe.join(TIMEOUT), "run() did not return");
        assertTrue(interruptedOnReturn.get());
    }

    private static void assertForwards(Socket from, Socket to, byte[] data) throws IOException {
        from.getOutputStream().write(data);
        assertArrayEquals(data, to.getInputStream().readNBytes(data.length));
    }

    private void assertPipeFinishedAndClosed() throws InterruptedException {
        assertTrue(pipe.join(TIMEOUT), "run() did not return");
        assertTrue(client.isClosed());
        assertTrue(backend.isClosed());
    }
}
