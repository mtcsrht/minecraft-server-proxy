package com.mtcsrht.routing;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

public class Router {

    private final Map<String, Backend> backendRoutes;

    public Router(Map<String, Backend> routes) {
            backendRoutes = routes.entrySet().stream()
                    .collect(Collectors.toUnmodifiableMap(
                            entry -> normalize(entry.getKey()),
                            Map.Entry::getValue));

    }
    public Optional<Backend> route(String hostname){
        return Optional.ofNullable(backendRoutes.get(normalize(hostname)));
    }

    private static String normalize(String hostname) {
        return hostname.split("\0", 2)[0]
                .replaceFirst("\\.$", "")
                .toLowerCase(Locale.ROOT);
    }

}
