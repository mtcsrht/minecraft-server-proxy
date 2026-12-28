package com.mtcsrht.routing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class RouterTest {
    private static final Backend MC1 = new Backend("mc1", "localhost", 25566);
    private static final Backend MC2 = new Backend("mc2", "localhost", 25567);

    private final Router router = new Router(Map.of("mc1.localhost", MC1, "mc2.localhost", MC2));

    @Test
    void routesEachHostnameToItsBackend() {
        assertEquals(Optional.of(MC1), router.route("mc1.localhost"));
        assertEquals(Optional.of(MC2), router.route("mc2.localhost"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "MC1.LocalHost",
            "mc1.localhost.",
            "mc1.localhost\0FML3\0",
            "MC1.localhost.\0FML3\0"
    })
    void normalizesRequestedHostname(String hostname) {
        assertEquals(Optional.of(MC1), router.route(hostname));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            ".",
            "\0",
            "localhost",
            "unknown.localhost",
            "sub.mc1.localhost",
            "mc1.localhost.evil.com",
            "mc1.localhost..",
            " mc1.localhost"
    })
    void unknownHostnameHasNoRoute(String hostname) {
        assertEquals(Optional.empty(), router.route(hostname));
    }

    @Test
    void normalizesConfiguredHostname() {
        var router = new Router(Map.of("MC1.LocalHost.", MC1));
        assertEquals(Optional.of(MC1), router.route("mc1.localhost"));
    }

    @Test
    void rejectsConfiguredHostnamesThatNormalizeToTheSameName() {
        var routes = Map.of("mc1.localhost", MC1, "MC1.localhost", MC2);
        assertThrows(IllegalStateException.class, () -> new Router(routes));
    }

    @Test
    void laterChangesToSourceMapDoNotAffectRoutes() {
        var routes = new HashMap<>(Map.of("mc1.localhost", MC1));
        var router = new Router(routes);
        routes.clear();
        assertEquals(Optional.of(MC1), router.route("mc1.localhost"));
    }
}
