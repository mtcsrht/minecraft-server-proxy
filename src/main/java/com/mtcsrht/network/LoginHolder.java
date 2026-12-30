package com.mtcsrht.network;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class LoginHolder {

    private static final int MAX_PACKET_LENGTH = 4096;
    private static final int LOGIN_PLUGIN_REQUEST = 4;
    private static final int LOGIN_PLUGIN_RESPONSE = 2;
    private static final byte[] KEEP_ALIVE = keepAlive();

    private LoginHolder() {
    }

    static byte[] hold(Socket client, CompletableFuture<Void> startup, Duration keepAliveInterval)
            throws IOException, InterruptedException, ExecutionException {
        byte[] loginStart = new byte[0];
        while (true) {
            try {
                startup.get(keepAliveInterval.toMillis(), TimeUnit.MILLISECONDS);
                return loginStart;
            } catch (TimeoutException e) {
                InputStream in = client.getInputStream();
                if (loginStart.length == 0) {
                    loginStart = readPacket(in);
                }
                client.getOutputStream().write(KEEP_ALIVE);
                byte[] reply = readPacket(in);
                // reply[0] is the length: one byte, because clients answer an unknown channel with an empty reply
                if (reply[1] != LOGIN_PLUGIN_RESPONSE) {
                    throw new IOException("Unexpected packet while holding login");
                }
            }
        }
    }

    private static byte[] readPacket(InputStream in) throws IOException {
        var raw = new ByteArrayOutputStream();
        int length = HandshakeParser.readVarInt(in, raw);
        if (length < 1 || length > MAX_PACKET_LENGTH) {
            throw new IOException("Bad packet length: " + length);
        }
        byte[] body = in.readNBytes(length);
        if (body.length < length) {
            throw new EOFException("Stream ended inside a packet");
        }
        raw.write(body);
        return raw.toByteArray();
    }

    private static byte[] keepAlive() {
        byte[] channel = "proxy:hold".getBytes(StandardCharsets.UTF_8);
        var packet = new ByteArrayOutputStream();
        packet.write(3 + channel.length);
        packet.write(LOGIN_PLUGIN_REQUEST);
        packet.write(0); // message ID
        packet.write(channel.length);
        packet.writeBytes(channel);
        return packet.toByteArray();
    }
}
