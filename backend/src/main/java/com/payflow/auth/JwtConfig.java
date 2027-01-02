package com.payflow.auth;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

@Configuration
@EnableConfigurationProperties(JwtProperties.class)
class JwtConfig {

    static final String ISSUER = "payflow";

    /**
     * Uses JWT_SECRET if it is set. Otherwise the app makes a random key once and keeps it in the
     * database, so logins survive restarts and every running copy accepts the same tokens.
     */
    @Bean
    SecretKey jwtKey(JwtProperties properties, JdbcTemplate db) {
        byte[] bytes;
        if (properties.secret() == null || properties.secret().isBlank()) {
            bytes = Base64.getDecoder().decode(storedKey(db));
        } else {
            bytes = properties.secret().getBytes(StandardCharsets.UTF_8);
            if (bytes.length < 32) {
                throw new IllegalStateException("JWT_SECRET must be at least 32 characters");
            }
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    /** Safe when several copies start together: only the first insert wins, and all read that row. */
    private static String storedKey(JdbcTemplate db) {
        byte[] random = new byte[32];
        new SecureRandom().nextBytes(random);
        db.update("INSERT INTO app_secrets (name, value) VALUES ('jwt', ?) ON CONFLICT DO NOTHING",
                Base64.getEncoder().encodeToString(random));
        return db.queryForObject("SELECT value FROM app_secrets WHERE name = 'jwt'", String.class);
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey jwtKey) {
        return NimbusJwtEncoder.withSecretKey(jwtKey).algorithm(MacAlgorithm.HS256).build();
    }

    /** Checks the signature, expiry and issuer of every token. */
    @Bean
    JwtDecoder jwtDecoder(SecretKey jwtKey) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(jwtKey).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER));
        return decoder;
    }
}
