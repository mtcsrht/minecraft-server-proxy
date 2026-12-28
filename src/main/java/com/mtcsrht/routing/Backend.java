package com.mtcsrht.routing;

import java.net.InetAddress;

public record Backend(String serverId, String host, int port ) {
    public Backend{
        if (serverId.isBlank()) throw new IllegalArgumentException("Server ID cannot be blank.");
        if (host.isBlank()) throw new IllegalArgumentException("Host cannot be blank. " + serverId);
        if (port < 1 || port > 65535) throw new IllegalArgumentException("Port must be between 1 and 65535" + " " +  serverId + " " + port);
    }
}
