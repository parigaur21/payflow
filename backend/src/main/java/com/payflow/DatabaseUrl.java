package com.payflow;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Turns postgresql://user:password@host/db, as given by Neon, into the settings Java needs. */
final class DatabaseUrl {

    private DatabaseUrl() {}

    static Map<String, String> toSpringProperties(String url) {
        URI uri = URI.create(url);
        String[] login = uri.getRawUserInfo().split(":", 2);
        String port = uri.getPort() == -1 ? "" : ":" + uri.getPort();
        String query = uri.getRawQuery() != null && uri.getRawQuery().contains("sslmode=disable") ? "" : "?sslmode=require";
        return Map.of(
                "spring.datasource.url", "jdbc:postgresql://" + uri.getHost() + port + uri.getPath() + query,
                "spring.datasource.username", decode(login[0]),
                "spring.datasource.password", decode(login[1]));
    }

    private static String decode(String value) {
        // URLDecoder would turn a plus into a space, so protect it first.
        return URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8);
    }
}
