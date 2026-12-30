package com.payflow.auth;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("payflow.jwt")
public record JwtProperties(String secret, Duration lifetime) {}
