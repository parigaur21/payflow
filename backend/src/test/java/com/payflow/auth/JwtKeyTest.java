package com.payflow.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.payflow.PostgresTestConfig;
import java.time.Duration;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class JwtKeyTest {

    @Autowired SecretKey key;
    @Autowired JdbcTemplate db;

    final JwtConfig config = new JwtConfig();

    @Test
    void everyCopyOfTheAppGetsTheSameStoredKey() {
        SecretKey again = config.jwtKey(new JwtProperties("", Duration.ofHours(1)), db);
        assertThat(again.getEncoded()).hasSize(32).isEqualTo(key.getEncoded());
    }

    @Test
    void aConfiguredSecretWinsAndAShortOneIsRefused() {
        String secret = "x".repeat(40);
        assertThat(config.jwtKey(new JwtProperties(secret, Duration.ofHours(1)), db).getEncoded()).isEqualTo(secret.getBytes());
        assertThatThrownBy(() -> config.jwtKey(new JwtProperties("short", Duration.ofHours(1)), db))
                .isInstanceOf(IllegalStateException.class);
    }
}
