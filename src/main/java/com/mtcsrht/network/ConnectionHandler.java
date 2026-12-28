package com.mtcsrht.network;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;

public class ConnectionHandler {
    private static final Logger log = LoggerFactory.getLogger(ConnectionHandler.class);

    public void handle(Socket client) {
        try (client){
            client.setSoTimeout(5000);
            Handshake handshake = HandShakeParser.parse(client.getInputStream());
            if (!handshake.isPing()) {
                // hostname is client-controlled: strip control chars so it can't forge log lines
                log.info("{} connecting via {}", client.getInetAddress(),
                        handshake.hostname().replaceAll("\\p{Cntrl}", "?"));
            }

            client.setSoTimeout(0);
            forwardToBackend(handshake, client);
        } catch (IOException e) {
            log.warn("Error reading handshake from client {}: {}", client.getInetAddress(), e.getMessage());
        }

    }

    private void forwardToBackend(Handshake handshake, Socket client){
        try (Socket socket = new Socket()){
            socket.connect(new InetSocketAddress("localhost", 25566), 3000);
            socket.setTcpNoDelay(true);
            client.setTcpNoDelay(true);
            socket.getOutputStream().write(handshake.rawBytes());
            BytePipe.run(client, socket);
            if (!handshake.isPing()) {
                log.info("{} disconnected", client.getInetAddress());
            }
        } catch (IOException e) {
            log.warn("Couldn't reach backend: {}", e.getMessage());
        }
    }
}
