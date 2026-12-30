package com.payflow.ratelimit;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.security.Principal;
import java.time.Clock;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@EnableConfigurationProperties(RateLimitConfig.Limits.class)
class RateLimitConfig {

    @ConfigurationProperties("payflow.rate-limit")
    record Limits(boolean redis, int authPerMinute, int paymentsPerMinute, String clientIpHeader) {}

    @Bean
    RateLimiter rateLimiter(Limits limits, StringRedisTemplate redis) {
        Clock clock = Clock.systemUTC();
        RateLimiter memory = new MemoryRateLimiter(clock);
        return limits.redis() ? new RedisRateLimiter(redis, memory, clock) : memory;
    }

    @Bean
    WebMvcConfigurer rateLimitRules(RateLimiter limiter, Limits limits) {
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(new Check(limiter, limits)).addPathPatterns("/api/**");
            }
        };
    }

    /** Login and sign-up are counted per IP address, everything that moves money per user. */
    private record Check(RateLimiter limiter, Limits limits) implements HandlerInterceptor {

        @Override
        public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
            if (!"POST".equals(request.getMethod())) {
                return true;
            }
            Principal user = request.getUserPrincipal();
            boolean allowed = user == null
                    ? limiter.allow("ip:" + clientIp(request), limits.authPerMinute())
                    : limiter.allow("user:" + user.getName(), limits.paymentsPerMinute());
            if (!allowed) {
                response.setStatus(429);
                response.setHeader("Retry-After", "60");
                response.setContentType("application/problem+json");
                response.getWriter().write("{\"title\":\"Too Many Requests\",\"status\":429,\"detail\":\"Too many requests. Try again in a minute.\"}");
            }
            return allowed;
        }

        private String clientIp(HttpServletRequest request) {
            String header = limits.clientIpHeader();
            String value = header == null || header.isBlank() ? null : request.getHeader(header);
            return value == null ? request.getRemoteAddr() : value.split(",")[0].trim();
        }
    }
}
