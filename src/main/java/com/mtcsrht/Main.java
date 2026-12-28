package com.mtcsrht;

import com.mtcsrht.network.ConnectionHandler;
import com.mtcsrht.network.ConnectionRateLimiter;
import com.mtcsrht.network.ProxyListener;

import java.io.IOException;

public class Main {

    static final int PROXY_PORT = Integer.parseInt(Config.get("proxy.port"));
    static void main() {
        ConnectionRateLimiter rateLimiter = new ConnectionRateLimiter();
        ConnectionHandler connectionHandler = new ConnectionHandler();

        ProxyListener proxy = new ProxyListener(PROXY_PORT, rateLimiter, connectionHandler);
        try (proxy) {
            proxy.start();

        } catch (IOException e) {
            throw new RuntimeException(e);
        }

    }
}
