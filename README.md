# minecraft-server-proxy

[![Tests](https://github.com/mtcsrht/minecraft-server-proxy/actions/workflows/test.yml/badge.svg)](https://github.com/mtcsrht/minecraft-server-proxy/actions/workflows/test.yml)

A TCP proxy in Java 25 that starts Minecraft servers when a player joins and stops them when they are empty.

An idle Minecraft server still holds on to its memory. This proxy sits in front of several servers running in Docker, picks one by the hostname the player connects to, and keeps only the ones in use running. In a local test, a stopped server was playable about 12 seconds after a player joined.

**Built with:** Java 25 (virtual threads), Docker API through docker-java, JUnit, Maven. No Minecraft or networking libraries: the protocol parts are written from scratch.

## How it works

```mermaid
sequenceDiagram
    participant P as Player
    participant X as Proxy
    participant D as Docker
    participant S as Minecraft server
    P->>X: Handshake (mc1.localhost)
    X->>D: Start container
    loop Until healthy
        X->>P: Login plugin request
        P->>X: Response
        X->>D: Check health
    end
    X->>S: Replay handshake and login
    P->>S: Traffic passes through unchanged
    Note over X,D: Empty for 5 minutes: stop container
```

## Interesting problems

**Keeping the player connected during startup.** Minecraft clients give up after about 30 seconds of silence, which can be shorter than a server start. While waiting, the proxy sends login plugin requests, which the client must answer. It reads every answer itself, then replays the original login to the server, so the server sees a normal connection. See [`LoginHolder`](src/main/java/com/mtcsrht/network/LoginHolder.java).

**Many players, one startup.** Players joining a stopped server at the same time share one `CompletableFuture`, so the container starts once. If a player leaves, the startup continues for the others. See [`ServerLifecycleManager`](src/main/java/com/mtcsrht/runtime/ServerLifecycleManager.java).

**Joining while the server is being stopped.** A player could join just after the proxy decides a server is empty. Each server has a lock, and the player count is checked again while holding it. A player who joins after that check waits for the stop to finish, and then the server starts again. See [`IdleReaper`](src/main/java/com/mtcsrht/runtime/IdleReaper.java).

**Running is not the same as ready.** A container counts as running long before Minecraft accepts players. The proxy waits for Docker's health check to pass instead.

**Simple code for many connections.** Each connection runs on its own virtual thread, so the code uses plain blocking I/O instead of callbacks. New connections are limited per IP address with a token bucket.

## Quick start

You need JDK 25, Maven, and Docker with Compose.

> [!NOTE]
> The included `docker-compose.yaml` sets `EULA: "TRUE"`, which accepts the [Minecraft EULA](https://www.minecraft.net/en-us/eula) for you.

```bash
git clone https://github.com/mtcsrht/minecraft-server-proxy.git
cd minecraft-server-proxy
docker compose up --no-start
mvn compile exec:java
```

`--no-start` creates the containers without running them. The proxy starts them when needed. It is ready when you see:

```
INFO ProxyListener - Proxy server started on port: 25565
```

On the same computer, join `mc1.localhost` or `mc2.localhost` with a Minecraft 26.4.1 client. The log shows the server waking up:

```
INFO ServerLifecycleManager - Waking up mc
INFO ServerLifecycleManager - mc ready after 12s
```

If your system doesn't resolve `mc1.localhost`, add it to your hosts file.

## Tests

```bash
mvn test
```

The tests cover handshake parsing, routing, rate limiting, login holding, and the start and stop races above. They use local sockets and a stand-in for Docker, so they need neither Docker nor a Minecraft server.

## Limitations

- Servers see the proxy's IP address instead of the player's, so IP bans don't work as usual.
- Stopped servers look offline in the server list, although joining them works.
- Anyone who knows a hostname can wake its server, even if the server's whitelist would reject them.
- Stopping the proxy leaves running servers up. The next run stops them once they have been empty for 5 minutes.
- A server that never becomes healthy isn't stopped automatically.
- Routes are defined in [`Main.java`](src/main/java/com/mtcsrht/Main.java). Reading them from Docker labels is a possible next step.
