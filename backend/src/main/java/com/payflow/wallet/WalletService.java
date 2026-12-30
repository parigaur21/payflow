package com.payflow.wallet;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WalletService {

    private final AccountRepository accounts;

    WalletService(AccountRepository accounts) {
        this.accounts = accounts;
    }

    /** MANDATORY: must run inside the registration transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void createFor(UUID userId) {
        accounts.save(Account.forUser(userId));
    }

    @Transactional(readOnly = true)
    public Account walletOf(UUID userId) {
        return accounts.findByUserId(userId)
                .orElseThrow(() -> new IllegalStateException("User " + userId + " has no wallet"));
    }
}
