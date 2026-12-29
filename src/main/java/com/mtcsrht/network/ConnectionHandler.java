package com.mtcsrht.network;

import com.mtcsrht.routing.Backend;
import com.mtcsrht.routing.Router;
import com.mtcsrht.runtime.IdleReaper;
import com.mtcsrht.runtime.ServerLifecycleManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ExecutionException;

public class ConnectionHandler {
    private static final Logger log = LoggerFactory.getLogger(ConnectionHandler.class);

    private static final Duration KEEP_ALIVE_INTERVAL = Duration.ofSeconds(10);

    private final Router router;
    private final ServerLifecycleManager lifecycle;
    private final IdleReaper reaper;
    private final Duration keepAliveInterval;

    public ConnectionHandler(Router router, ServerLifecycleManager lifecycle, IdleReaper reaper){
        this(router, lifecycle, reaper, KEEP_ALIVE_INTERVAL);
    }

    ConnectionHandler(Router router, ServerLifecycleManager lifecycle, IdleReaper reaper, Duration keepAliveInterval){
        this.router = router;
        this.lifecycle = lifecycle;
        this.reaper = reaper;
        this.keepAliveInterval = keepAliveInterval;
    }
    public void handle(Socket client) {
        try (client){
            client.setSoTimeout(5000);
            Handshake handshake = HandShakeParser.parse(client.getInputStream());
            String safeHostname = handshake.hostname().replaceAll("\\p{Cntrl}", "?");
            if (!handshake.isPing()) {
                log.info("{} connecting via {}", client.getInetAddress(),
                       safeHostname);
            }
            var resolvedHost = router.route(handshake.hostname());
            if (resolvedHost.isEmpty()){
                log.debug("Unknown hostname {} from {}", safeHostname, client.getInetAddress());
                return;
            }
            Backend resolvedBackend = resolvedHost.get();
            if (handshake.isPing()) {
                client.setSoTimeout(0);
                forwardToBackend(handshake, new byte[0], client, resolvedBackend);
            } else {
                handleLogin(handshake, client, resolvedBackend);
            }
        } catch (IOException e) {
            log.warn("Error reading handshake from client {}: {}", client.getInetAddress(), e.getMessage());
        }

    }

    private void handleLogin(Handshake handshake, Socket client, Backend backend) throws IOException {
        reaper.playerJoined(backend);
        try {
            Optional<byte[]> held = holdUntilRunning(client, backend);
            if (held.isPresent()) {
                client.setSoTimeout(0);
                forwardToBackend(handshake, held.get(), client, backend);
            }
        } finally {
            reaper.playerLeft(backend);
        }
    }

    private Optional<byte[]> holdUntilRunning(Socket client, Backend backend) {
        try {
            return Optional.of(LoginHolder.hold(client, lifecycle.ensureRunning(backend), keepAliveInterval));
        } catch (IOException e) {
            log.info("{} left while waiting for {}: {}", client.getInetAddress(), backend.serverId(), e.getMessage());
        } catch (ExecutionException e) {
            log.error("Couldn't start {}", backend.serverId(), e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return Optional.empty();
    }

    private void forwardToBackend(Handshake handshake, byte[] held, Socket client, Backend backend){
        try (Socket socket = new Socket()){
            socket.connect(new InetSocketAddress(backend.host(), backend.port()), 3000);
            socket.setTcpNoDelay(true);
            client.setTcpNoDelay(true);
            socket.getOutputStream().write(handshake.rawBytes());
            socket.getOutputStream().write(held);
            BytePipe.run(client, socket);
            if (!handshake.isPing()) {
                log.info("{} disconnected", client.getInetAddress());
            }
        } catch (IOException e) {
            log.warn("Couldn't reach backend {}: {}", backend.serverId(), e.getMessage());
        }
    }
}
