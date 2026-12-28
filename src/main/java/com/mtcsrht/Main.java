package com.mtcsrht;

import com.mtcsrht.network.ConnectionHandler;
import com.mtcsrht.network.ConnectionRateLimiter;
import com.mtcsrht.network.ProxyListener;
import com.mtcsrht.routing.Backend;
import com.mtcsrht.routing.Router;

import java.io.IOException;
import java.util.Map;

public class Main {

    static final int PROXY_PORT = Integer.parseInt(Config.get("proxy.port"));
    static void main() {


        Map<String, Backend> routes = Map.of(
                "mc1.localhost", new Backend("mc1", "localhost", 25566),
                "mc2.localhost", new Backend("mc2", "localhost", 25567)
        );

        ConnectionHandler connectionHandler = new ConnectionHandler(new Router(routes));
        ConnectionRateLimiter rateLimiter = new ConnectionRateLimiter();

        ProxyListener proxy = new ProxyListener(PROXY_PORT, rateLimiter, connectionHandler);
        try (proxy) {
            proxy.start();

        } catch (IOException e) {
            throw new RuntimeException(e);
        }

    }
}
