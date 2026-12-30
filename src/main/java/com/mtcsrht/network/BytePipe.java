package com.mtcsrht.network;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.Socket;

public final class BytePipe {
    private static final Logger log = LoggerFactory.getLogger(BytePipe.class);

    public static void run(Socket client, Socket backend) {
        Thread clientToBackend = Thread.ofVirtual().name("byte-pipe-client-to-backend")
                .start(() -> pipe(client, backend));
        Thread backendToClient = Thread.ofVirtual().name("byte-pipe-backend-to-client")
                .start(() -> pipe(backend, client));
        try {
            clientToBackend.join();
            backendToClient.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("Interrupted while waiting for pipe threads");
        }
    }

    private static void pipe(Socket from, Socket to) {
        try (from; to) {
            var fromInputStream = from.getInputStream();
            var toOutputStream = to.getOutputStream();
            fromInputStream.transferTo(toOutputStream);
        } catch (IOException e) {
            log.debug("Pipe failed: {} -> {}: {}", from.getInetAddress(), to.getInetAddress(), e.getMessage());
        }
    }
}
