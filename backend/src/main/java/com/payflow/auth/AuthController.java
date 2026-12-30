package com.payflow.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
class AuthController {

    record RegisterRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 8, message = "must be at least 8 characters") String password,
            @NotBlank @Size(max = 100) String fullName) {

        /** BCrypt cannot use more than 72 bytes. */
        @AssertTrue(message = "password must be at most 72 bytes")
        boolean isPasswordShortEnough() {
            return password == null || password.getBytes(StandardCharsets.UTF_8).length <= 72;
        }

        @Override
        public String toString() {
            return "RegisterRequest[email=" + email + "]"; // keeps the password out of logs
        }
    }

    record LoginRequest(@NotBlank String email, @NotBlank String password) {
        @Override
        public String toString() {
            return "LoginRequest[email=" + email + "]";
        }
    }

    record AuthResponse(String accessToken, Instant expiresAt, UUID userId, String email, String fullName, Role role) {}

    private final AuthService auth;
    private final TokenService tokens;

    AuthController(AuthService auth, TokenService tokens) {
        this.auth = auth;
        this.tokens = tokens;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    AuthResponse register(@Valid @RequestBody RegisterRequest request) {
        return respond(auth.register(request.email(), request.password(), request.fullName()));
    }

    @PostMapping("/login")
    AuthResponse login(@Valid @RequestBody LoginRequest request) {
        return respond(auth.login(request.email(), request.password()));
    }

    private AuthResponse respond(User user) {
        TokenService.Token token = tokens.issueFor(user);
        return new AuthResponse(token.value(), token.expiresAt(), user.getId(), user.getEmail(), user.getFullName(), user.getRole());
    }
}
