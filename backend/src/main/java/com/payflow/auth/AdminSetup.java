package com.payflow.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates the first admin from ADMIN_EMAIL and ADMIN_PASSWORD. An existing user is never promoted,
 * because emails are not verified and anyone could have registered that address.
 */
@Component
class AdminSetup implements ApplicationRunner {

    private final AuthService auth;
    private final UserRepository users;
    private final String email;
    private final String password;

    AdminSetup(AuthService auth, UserRepository users,
            @Value("${payflow.admin.email}") String email, @Value("${payflow.admin.password}") String password) {
        this.auth = auth;
        this.users = users;
        this.email = email;
        this.password = password;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (email.isBlank() || password.isBlank() || auth.findByEmail(email).isPresent()) {
            return;
        }
        if (password.length() < 12) {
            throw new IllegalStateException("ADMIN_PASSWORD must be at least 12 characters");
        }
        User admin = auth.register(email, password, "PayFlow Admin");
        admin.makeAdmin();
        users.save(admin);
    }
}
