package com.mtcsrht.network;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

public final class HandShakeParser {

    private static final int MAX_PACKET_LENGTH = 1024;

    public static Handshake parse(InputStream in) throws IOException {
        var raw = new ByteArrayOutputStream();

        int length = readVarInt(in, raw);

        if (length < 1 || length > MAX_PACKET_LENGTH) {
            throw new IOException("Bad packet length: " + length);
        }

        byte[] packet = in.readNBytes(length);
        if (packet.length < length) {
            throw new EOFException("Player disconnected during handshake");
        }
        raw.write(packet);

        var body = new ByteArrayInputStream(packet);
        int packetId = readVarInt(body);

        if (packetId != 0) {
            throw new IOException("Not a handshake, packet ID: " + packetId);
        }

        readVarInt(body);
        int hostLength = readVarInt(body);
        if (hostLength < 0 || hostLength > body.available()) {
            throw new IOException("Bad hostname length: " + hostLength);
        }
        String host = new String(body.readNBytes(hostLength), StandardCharsets.UTF_8);

        if (body.readNBytes(2).length < 2) { // port, not needed
            throw new EOFException("Handshake is missing the port");
        }

        int nextState = readVarInt(body);
        if (nextState < 1 || nextState > 3) {
            throw new IOException("Bad next state: " + nextState);
        }

        return new Handshake(cleanHostname(host), nextState, raw.toByteArray());
    }

    static int readVarInt(InputStream in) throws IOException {
        return readVarInt(in, OutputStream.nullOutputStream());
    }

    static int readVarInt(InputStream in, OutputStream copy) throws IOException {
        int result = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            int b = in.read();
            if (b == -1) {
                throw new EOFException("Stream ended inside a VarInt");
            }
            copy.write(b);
            result |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return result;
            }
        }
        throw new IOException("VarInt is longer than 5 bytes");
    }

    private static String cleanHostname(String host) {
        int zero = host.indexOf('\0');
        if (zero >= 0) {
            host = host.substring(0, zero);
        }
        if (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        return host.toLowerCase(Locale.ROOT);
    }
}
