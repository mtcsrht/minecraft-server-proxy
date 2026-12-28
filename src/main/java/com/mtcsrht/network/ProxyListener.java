package com.mtcsrht.network;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;


public class ProxyListener implements AutoCloseable{
    private static final Logger log = LoggerFactory.getLogger(ProxyListener.class);

    private final ConnectionRateLimiter rateLimiter;
    private final ConnectionHandler handler;
    private final ExecutorService connections = Executors.newVirtualThreadPerTaskExecutor();
    private final int port;
    ServerSocket serverSocket;

    public ProxyListener(int port, ConnectionRateLimiter rateLimiter, ConnectionHandler handler) {
        this.port = port;
        this.rateLimiter = rateLimiter;
        this.handler = handler;
    }

    public void start() throws IOException{
        serverSocket = new ServerSocket(port);
        log.info("Proxy server started on port: {}", this.port);
        acceptLoop();
    }

    private void acceptLoop(){
        while (!serverSocket.isClosed()){
            try {
                Socket client = serverSocket.accept();
                if (!rateLimiter.tryAcquire(client.getInetAddress()))
                {
                    log.debug("Client with address {} got rate limited", client.getInetAddress());
                    client.close();
                    continue;
                }
                log.debug("Client with address {} accepted.", client.getInetAddress());
                connections.execute(() -> handler.handle(client));
            } catch (IOException e) {
               if (serverSocket.isClosed()) {
                   return;
               }
               log.error("Accept failed", e);
            }
        }
    }

    @Override
    public void close() throws IOException {
        serverSocket.close();
        connections.shutdown();
    }
}
