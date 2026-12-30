package com.payflow.auth;

import com.payflow.wallet.WalletService;
import java.util.Locale;
import java.util.Optional;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final UserRepository users;
    private final WalletService wallets;
    private final PasswordEncoder passwords;
    private final String dummyHash;

    AuthService(UserRepository users, WalletService wallets, PasswordEncoder passwords) {
        this.users = users;
        this.wallets = wallets;
        this.passwords = passwords;
        this.dummyHash = passwords.encode("no-such-user");
    }

    /** One transaction: a user never exists without a wallet. */
    @Transactional
    public User register(String email, String password, String fullName) {
        String normalized = normalize(email);
        if (users.existsByEmail(normalized)) {
            throw new EmailTakenException();
        }
        // Two requests can both pass the check above. The unique index stops the second,
        // and ApiExceptionHandler turns that into the same 409.
        User user = users.saveAndFlush(new User(normalized, passwords.encode(password), fullName.trim()));
        wallets.createFor(user.getId());
        return user;
    }

    public User login(String email, String password) {
        Optional<User> user = users.findByEmail(normalize(email));
        // Always check a hash, so response time does not reveal which emails are registered.
        boolean matches = passwords.matches(password, user.map(User::getPasswordHash).orElse(dummyHash));
        if (user.isEmpty() || !matches) {
            throw new BadCredentialsException("Wrong email or password");
        }
        return user.get();
    }

    public Optional<User> findByEmail(String email) {
        return users.findByEmail(normalize(email));
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
