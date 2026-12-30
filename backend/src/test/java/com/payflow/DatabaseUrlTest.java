package com.payflow;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DatabaseUrlTest {

    @Test
    void readsNeonStyleUrl() {
        var p = DatabaseUrl.toSpringProperties("postgresql://asha:p%40ss+1@db.example.com/payflow?sslmode=require&channel_binding=require");
        assertThat(p).containsEntry("spring.datasource.url", "jdbc:postgresql://db.example.com/payflow?sslmode=require")
                .containsEntry("spring.datasource.username", "asha")
                .containsEntry("spring.datasource.password", "p@ss+1");
    }

    @Test
    void alwaysEncryptsUnlessTurnedOff() {
        assertThat(DatabaseUrl.toSpringProperties("postgresql://u:p@h:5432/d").get("spring.datasource.url")).endsWith("?sslmode=require");
        assertThat(DatabaseUrl.toSpringProperties("postgresql://u:p@h:5432/d?sslmode=disable").get("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://h:5432/d");
    }
}
