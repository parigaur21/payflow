package com.payflow;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class PayFlowApplication {
    public static void main(String[] args) {
        // The app keeps its own connection pool, so prefer the direct address over Neon's pooled one.
        String url = System.getenv().getOrDefault("DATABASE_URL_UNPOOLED", System.getenv("DATABASE_URL"));
        if (url != null && !url.isBlank()) {
            DatabaseUrl.toSpringProperties(url).forEach(System::setProperty);
        }
        SpringApplication.run(PayFlowApplication.class, args);
    }
}
