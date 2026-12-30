package com.mtcsrht.network;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HandshakeParserTest {

    @Test
    void readsHostnameStateAndOriginalBytes() throws IOException {
        byte[] bytes = packet(body(0, "MC1.localhost.", 2));

        Handshake handshake = parse(bytes);

        assertEquals("MC1.localhost.", handshake.hostname());
        assertEquals(2, handshake.nextState());
        assertArrayEquals(bytes, handshake.rawBytes());
    }

    @Test
    void leavesFollowingBytesInStream() throws IOException {
        var bytes = new ByteArrayOutputStream();
        bytes.write(packet(body(0, "mc1.localhost", 2)));
        bytes.write(new byte[]{1, 2, 3});
        var in = new ByteArrayInputStream(bytes.toByteArray());

        HandshakeParser.parse(in);

        assertArrayEquals(new byte[]{1, 2, 3}, in.readAllBytes());
    }

    @Test
    void acceptsHostnameLongEnoughForTwoByteLength() throws IOException {
        String host = "a".repeat(200);
        assertEquals(host, parse(packet(body(0, host, 2))).hostname());
    }

    @ParameterizedTest
    @CsvSource({"1, true", "2, false", "3, false"})
    void onlyStatusRequestIsPing(int nextState, boolean ping) throws IOException {
        assertEquals(ping, parse(packet(body(0, "mc1.localhost", nextState))).isPing());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 4})
    void rejectsUnknownNextState(int nextState) {
        assertRejected(packet(body(0, "mc1.localhost", nextState)));
    }

    @Test
    void rejectsOtherPacketId() {
        assertRejected(packet(body(1, "mc1.localhost", 2)));
    }

    @Test
    void rejectsPacketOverSizeLimit() {
        assertRejected(packet(new byte[1025]));
    }

    @ParameterizedTest
    @MethodSource("malformed")
    void rejectsMalformedPacket(byte[] bytes) {
        assertRejected(bytes);
    }

    static List<byte[]> malformed() {
        return List.of(
                new byte[]{},
                new byte[]{0},
                new byte[]{10, 0},
                new byte[]{-1, -1, -1, -1, -1, 1}, // VarInt longer than 5 bytes
                new byte[]{4, 0, 47, 50, 'a'}, // hostname longer than packet
                new byte[]{5, 0, 47, 1, 'a', 99}, // half a port
                new byte[]{6, 0, 47, 1, 'a', 99, -35}); // no next state
    }

    private static void assertRejected(byte[] bytes) {
        assertThrows(IOException.class, () -> parse(bytes));
    }

    private static Handshake parse(byte[] bytes) throws IOException {
        return HandshakeParser.parse(new ByteArrayInputStream(bytes));
    }

    private static byte[] body(int packetId, String host, int nextState) {
        byte[] name = host.getBytes(StandardCharsets.UTF_8);
        var body = new ByteArrayOutputStream();
        body.write(packetId);
        body.write(47); // protocol version
        writeVarInt(body, name.length);
        body.writeBytes(name);
        body.writeBytes(new byte[]{0x63, (byte) 0xDD}); // port 25565
        body.write(nextState);
        return body.toByteArray();
    }

    private static byte[] packet(byte[] body) {
        var packet = new ByteArrayOutputStream();
        writeVarInt(packet, body.length);
        packet.writeBytes(body);
        return packet.toByteArray();
    }

    private static void writeVarInt(ByteArrayOutputStream out, int value) {
        while (value > 0x7F) {
            out.write(value & 0x7F | 0x80);
            value >>>= 7;
        }
        out.write(value);
    }
}
