package com.mtcsrht.network;

import com.mtcsrht.routing.Backend;
import com.mtcsrht.routing.Router;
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

    public ConnectionHandler(Router router, ServerLifecycleManager lifecycle){
        this.router = router;
        this.lifecycle = lifecycle;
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
            Optional<byte[]> held = handshake.isPing()
                    ? Optional.of(new byte[0])
                    : holdUntilRunning(client, resolvedBackend);
            if (held.isEmpty()) {
                return;
            }
            client.setSoTimeout(0);
            forwardToBackend(handshake, held.get(), client, resolvedBackend);
        } catch (IOException e) {
            log.warn("Error reading handshake from client {}: {}", client.getInetAddress(), e.getMessage());
        }

    }

    private Optional<byte[]> holdUntilRunning(Socket client, Backend backend) {
        try {
            return Optional.of(LoginHolder.hold(client, lifecycle.ensureRunning(backend), KEEP_ALIVE_INTERVAL));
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
