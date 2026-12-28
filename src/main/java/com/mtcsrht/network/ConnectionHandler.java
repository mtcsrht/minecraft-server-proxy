package com.mtcsrht.network;

import com.mtcsrht.routing.Backend;
import com.mtcsrht.routing.Router;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;

public class ConnectionHandler {
    private static final Logger log = LoggerFactory.getLogger(ConnectionHandler.class);

    private final Router router;

    public ConnectionHandler(Router router){
        this.router = router;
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
            client.setSoTimeout(0);
            forwardToBackend(handshake, client, resolvedBackend);
        } catch (IOException e) {
            log.warn("Error reading handshake from client {}: {}", client.getInetAddress(), e.getMessage());
        }

    }

    private void forwardToBackend(Handshake handshake, Socket client, Backend backend){
        try (Socket socket = new Socket()){
            socket.connect(new InetSocketAddress(backend.host(), backend.port()), 3000);
            socket.setTcpNoDelay(true);
            client.setTcpNoDelay(true);
            socket.getOutputStream().write(handshake.rawBytes());
            BytePipe.run(client, socket);
            if (!handshake.isPing()) {
                log.info("{} disconnected", client.getInetAddress());
            }
        } catch (IOException e) {
            log.warn("Couldn't reach backend {}: {}", backend.serverId(), e.getMessage());
        }
    }
}
