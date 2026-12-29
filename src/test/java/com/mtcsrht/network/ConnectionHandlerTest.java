package com.mtcsrht.network;

import com.mtcsrht.routing.Backend;
import com.mtcsrht.routing.Router;
import com.mtcsrht.runtime.IdleReaper;
import com.mtcsrht.runtime.ServerLifecycleManager;
import com.mtcsrht.runtime.ServerRuntime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;

import static org.junit.jupiter.api.Assertions.*;

class ConnectionHandlerTest {
    private static final Duration TIMEOUT = Duration.ofSeconds(4); // below the handler's 5s handshake timeout
    private static final int STATUS = 1;
    private static final int LOGIN = 2;

    private ServerSocket mc1, mc2;
    private Socket player, client;
    private Thread handler;
    private final List<String> events = new CopyOnWriteArrayList<>();
    private final StubRuntime runtime = new StubRuntime();

    @BeforeEach
    void startHandler() throws IOException {
        mc1 = listen();
        mc2 = listen();
        try (var listener = listen()) {
            player = new Socket(listener.getInetAddress(), listener.getLocalPort());
            client = listener.accept();
        }
        player.setSoTimeout((int) TIMEOUT.toMillis());

        var router = new Router(Map.of(
                "mc1.localhost", backend("mc1", mc1),
                "mc2.localhost", backend("mc2", mc2)));
        var lifecycle = new ServerLifecycleManager(runtime);
        var reaper = new IdleReaper(lifecycle, List.of()) {
            @Override
            public void playerJoined(Backend backend) {
                events.add("joined " + backend.serverId());
            }

            @Override
            public void playerLeft(Backend backend) {
                events.add("left " + backend.serverId());
            }
        };
        handler = Thread.ofVirtual().start(() -> new ConnectionHandler(router, lifecycle, reaper, Duration.ofMillis(100)).handle(client));
    }

    @AfterEach
    void closeSockets() throws IOException {
        player.close();
        client.close();
        mc1.close();
        mc2.close();
    }

    @Test
    void routesLoginByHostnameAndForwardsBothDirections() throws Exception {
        assertProxiesTo(mc2, mc1, handshake("mc2.localhost", LOGIN));
    }

    @Test
    void forwardsStatusPing() throws Exception {
        assertProxiesTo(mc1, mc2, handshake("mc1.localhost", STATUS));
    }

    @Test
    void forwardsOriginalHandshakeBytesWhenHostnameNeedsCleaning() throws Exception {
        assertProxiesTo(mc1, mc2, handshake("MC1.localhost.\0FML3\0", LOGIN));
    }

    @Test
    void forwardsBytesSentTogetherWithHandshake() throws Exception {
        var bytes = new ByteArrayOutputStream();
        bytes.write(handshake("mc1.localhost", LOGIN));
        bytes.write(new byte[]{3, 0, 1, 'x'});
        assertProxiesTo(mc1, mc2, bytes.toByteArray());
    }

    @Test
    void clearsReadTimeoutAfterHandshake() throws Exception {
        send(handshake("mc1.localhost", LOGIN));
        try (Socket _ = mc1.accept()) {
            assertEquals(0, client.getSoTimeout());
        }
    }

    @Test
    void unknownHostnameClosesClientWithoutContactingBackend() throws Exception {
        send(handshake("unknown.localhost", LOGIN));
        assertClientClosed();
        assertNoConnection(mc1);
        assertNoConnection(mc2);
    }

    @Test
    void malformedHandshakeClosesClientWithoutContactingBackend() throws Exception {
        send(new byte[]{0}); // packet length 0
        assertClientClosed();
        assertNoConnection(mc1);
        assertNoConnection(mc2);
    }

    @Test
    void disconnectDuringHandshakeClosesClient() throws Exception {
        send(new byte[]{10, 0}); // announces 10 bytes, delivers 1
        player.shutdownOutput();
        assertClientClosed();
    }

    @Test
    void unreachableBackendClosesClient() throws Exception {
        mc1.close();
        send(handshake("mc1.localhost", LOGIN));
        assertClientClosed();
    }

    @Test
    void loginStartsStoppedServer() throws Exception {
        runtime.ready = false;
        assertProxiesTo(mc1, mc2, handshake("mc1.localhost", LOGIN));
        assertEquals(List.of("joined mc1", "start mc1", "left mc1"), events);
    }

    @Test
    void statusPingDoesNotStartStoppedServer() throws Exception {
        runtime.ready = false;
        assertProxiesTo(mc1, mc2, handshake("mc1.localhost", STATUS));
        assertEquals(List.of(), events);
    }

    @Test
    void failedStartClosesClientWithoutContactingBackend() throws Exception {
        runtime.ready = false;
        runtime.failure = new IllegalStateException("boom");
        send(handshake("mc1.localhost", LOGIN));
        assertClientClosed();
        assertNoConnection(mc1);
        assertEquals(List.of("joined mc1", "start mc1", "left mc1"), events);
    }

    @Test
    void slowStartupKeepsPlayerAndReplaysOnlyOriginalLogin() throws Exception {
        byte[] login = handshake("mc1.localhost", LOGIN);
        byte[] loginStart = {5, 0, 3, 'b', 'o', 'b'};
        runtime.ready = false;
        runtime.readyAfterStart = false;
        send(login);
        send(loginStart);

        assertEquals(14, player.getInputStream().readNBytes(14).length);
        runtime.ready = true;
        send(new byte[]{3, 2, 0, 0});
        Thread.ofVirtual().start(new FutureTask<>(() -> {
            while (player.getInputStream().readNBytes(14).length == 14) {
                send(new byte[]{3, 2, 0, 0});
            }
            return null;
        }));

        try (Socket server = mc1.accept()) {
            server.setSoTimeout((int) TIMEOUT.toMillis());
            var expected = new ByteArrayOutputStream();
            expected.write(login);
            expected.write(loginStart);
            assertArrayEquals(expected.toByteArray(), server.getInputStream().readNBytes(expected.size()));
            player.shutdownOutput();
            assertEquals(-1, server.getInputStream().read());
        }
    }

    private void assertProxiesTo(ServerSocket expected, ServerSocket other, byte[] sent) throws Exception {
        send(sent);
        try (Socket server = expected.accept()) {
            server.setSoTimeout((int) TIMEOUT.toMillis());
            assertArrayEquals(sent, server.getInputStream().readNBytes(sent.length));

            byte[] reply = {1, 2, 3};
            server.getOutputStream().write(reply);
            assertArrayEquals(reply, player.getInputStream().readNBytes(reply.length));
        }
        assertClientClosed();
        assertNoConnection(other);
    }

    private void assertClientClosed() throws Exception {
        assertEquals(-1, player.getInputStream().read());
        assertTrue(handler.join(TIMEOUT), "handle() did not return");
        assertTrue(client.isClosed());
    }

    private static void assertNoConnection(ServerSocket server) throws IOException {
        server.setSoTimeout(50);
        assertThrows(SocketTimeoutException.class, server::accept);
    }

    private void send(byte[] bytes) throws IOException {
        player.getOutputStream().write(bytes);
    }

    private static ServerSocket listen() throws IOException {
        var socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        socket.setSoTimeout((int) TIMEOUT.toMillis());
        return socket;
    }

    private static Backend backend(String id, ServerSocket server) {
        return new Backend(id, server.getInetAddress().getHostAddress(), server.getLocalPort());
    }

    private class StubRuntime implements ServerRuntime {
        volatile boolean ready = true;
        volatile boolean readyAfterStart = true;
        volatile RuntimeException failure;

        @Override
        public void start(Backend backend) {
            events.add("start " + backend.serverId());
            if (failure != null) throw failure;
            ready = readyAfterStart;
        }

        @Override
        public void stop(Backend backend) {
        }

        @Override
        public boolean isReady(Backend backend) {
            return ready;
        }
    }

    /** Every length used here is below 128, so each VarInt is a single byte. */
    private static byte[] handshake(String host, int nextState) {
        byte[] name = host.getBytes(StandardCharsets.UTF_8);
        var body = new ByteArrayOutputStream();
        body.write(0); // packet ID
        body.write(47); // protocol version
        body.write(name.length);
        body.writeBytes(name);
        body.writeBytes(new byte[]{0x63, (byte) 0xDD}); // port 25565
        body.write(nextState);

        var packet = new ByteArrayOutputStream();
        packet.write(body.size());
        packet.writeBytes(body.toByteArray());
        return packet.toByteArray();
    }
}
