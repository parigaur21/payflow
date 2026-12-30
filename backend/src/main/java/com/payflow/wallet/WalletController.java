package com.payflow.wallet;

import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class WalletController {

    record WalletResponse(UUID accountId, String currency, long balancePaise) {}

    private final WalletService wallets;

    WalletController(WalletService wallets) {
        this.wallets = wallets;
    }

    /** The user id comes from the token, never the URL, so nobody can ask for another user's wallet. */
    @GetMapping("/api/wallet")
    WalletResponse myWallet(@AuthenticationPrincipal Jwt token) {
        Account account = wallets.walletOf(UUID.fromString(token.getSubject()));
        return new WalletResponse(account.getId(), account.getCurrency(), account.getBalancePaise());
    }
}
