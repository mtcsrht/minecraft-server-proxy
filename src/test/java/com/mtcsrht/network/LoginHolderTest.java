package com.mtcsrht.network;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class LoginHolderTest {
    private static final byte[] LOGIN_START = {5, 0, 3, 'b', 'o', 'b'};
    private static final byte[] KEEP_ALIVE = {13, 4, 0, 10, 'p', 'r', 'o', 'x', 'y', ':', 'h', 'o', 'l', 'd'};
    private static final byte[] NOT_UNDERSTOOD = {3, 2, 0, 0};

    private final CompletableFuture<Void> startup = new CompletableFuture<>();
    private Socket player, client;

    @BeforeEach
    void connect() throws IOException {
        try (var listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            player = new Socket(listener.getInetAddress(), listener.getLocalPort());
            client = listener.accept();
        }
        player.setSoTimeout(4000);
        client.setSoTimeout(4000);
    }

    @AfterEach
    void close() throws IOException {
        player.close();
        client.close();
    }

    @Test
    void keepsClientAliveThenReturnsOnlyLoginStart() throws Exception {
        var held = hold(Duration.ofMillis(50));
        send(LOGIN_START);
        for (int i = 0; i < 3; i++) {
            assertArrayEquals(KEEP_ALIVE, player.getInputStream().readNBytes(KEEP_ALIVE.length));
            if (i == 2) startup.complete(null);
            send(NOT_UNDERSTOOD);
        }

        assertArrayEquals(LOGIN_START, held.get(4, TimeUnit.SECONDS));
        assertEquals(0, client.getInputStream().available());
    }

    @Test
    void leavesLoginStartInSocketWhenServerIsReady() throws Exception {
        startup.complete(null);
        send(LOGIN_START);

        assertEquals(0, hold(Duration.ofSeconds(10)).get(4, TimeUnit.SECONDS).length);
        assertArrayEquals(LOGIN_START, client.getInputStream().readNBytes(LOGIN_START.length));
    }

    @Test
    void failsWhenPlayerLeaves() throws Exception {
        var held = hold(Duration.ofMillis(50));
        send(LOGIN_START);
        player.shutdownOutput();

        assertFailsWithIOException(held);
        assertFalse(startup.isDone());
    }

    @Test
    void rejectsUnexpectedReply() throws Exception {
        var held = hold(Duration.ofMillis(50));
        send(LOGIN_START);
        send(LOGIN_START);

        assertFailsWithIOException(held);
    }

    @Test
    void rejectsOversizedPacket() throws Exception {
        var held = hold(Duration.ofMillis(50));
        send(new byte[]{(byte) 0x81, 0x20}); // length 4097

        assertFailsWithIOException(held);
    }

    private static void assertFailsWithIOException(FutureTask<byte[]> held) {
        var thrown = assertThrows(ExecutionException.class, () -> held.get(4, TimeUnit.SECONDS));
        assertInstanceOf(IOException.class, thrown.getCause());
    }

    private FutureTask<byte[]> hold(Duration interval) {
        var task = new FutureTask<>(() -> LoginHolder.hold(client, startup, interval));
        Thread.ofVirtual().start(task);
        return task;
    }

    private void send(byte[] bytes) throws IOException {
        player.getOutputStream().write(bytes);
    }
}
