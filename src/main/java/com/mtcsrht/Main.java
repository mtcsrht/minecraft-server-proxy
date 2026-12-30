package com.mtcsrht;

import com.mtcsrht.network.ConnectionHandler;
import com.mtcsrht.network.ConnectionRateLimiter;
import com.mtcsrht.network.ProxyListener;
import com.mtcsrht.routing.Backend;
import com.mtcsrht.routing.Router;
import com.mtcsrht.runtime.DockerServerRuntime;
import com.mtcsrht.runtime.IdleReaper;
import com.mtcsrht.runtime.ServerLifecycleManager;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;

public class Main {

    static void main() throws IOException {
        Map<String, Backend> routes = Map.of(
                "mc1.localhost", new Backend("mc", "localhost", 25566),
                "mc2.localhost", new Backend("mc2", "localhost", 25567)
        );

        ConnectionRateLimiter rateLimiter = new ConnectionRateLimiter(
                Config.getInt("rate-limit.burst"),
                Duration.ofSeconds(Config.getInt("rate-limit.refill-seconds")));

        try (DockerServerRuntime runtime = new DockerServerRuntime()) {
            ServerLifecycleManager lifecycle = new ServerLifecycleManager(runtime);
            IdleReaper reaper = new IdleReaper(lifecycle, routes.values());
            ConnectionHandler connectionHandler = new ConnectionHandler(new Router(routes), lifecycle, reaper);

            try (ProxyListener proxy = new ProxyListener(Config.getInt("proxy.port"), rateLimiter, connectionHandler)) {
                reaper.start();
                proxy.start();
            }
        }
    }
}
