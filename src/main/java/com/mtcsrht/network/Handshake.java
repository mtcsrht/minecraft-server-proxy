package com.mtcsrht.network;

public record Handshake(String hostname, int nextState, byte[] rawBytes) {
    public boolean isPing() {
        return nextState == 1;
    }
}
