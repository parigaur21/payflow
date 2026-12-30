package com.payflow.payment;

import com.payflow.reconciliation.Reconciliation;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** SecurityConfig allows only admins here. */
@RestController
@RequestMapping("/api/admin")
class AdminController {

    private final PaymentHistory history;
    private final TransferService transfers;
    private final Reconciliation reconciliation;

    AdminController(PaymentHistory history, TransferService transfers, Reconciliation reconciliation) {
        this.history = history;
        this.transfers = transfers;
        this.reconciliation = reconciliation;
    }

    @GetMapping("/payments")
    List<PaymentHistory.AdminItem> payments() {
        return history.latest(50);
    }

    @PostMapping("/payments/{id}/refund")
    @ResponseStatus(HttpStatus.CREATED)
    PaymentController.PaymentResponse refund(@AuthenticationPrincipal Jwt token, @PathVariable UUID id) {
        return PaymentController.PaymentResponse.of(transfers.refund(UUID.fromString(token.getSubject()), id));
    }

    @GetMapping("/reconciliations")
    List<Reconciliation.Run> reconciliations() {
        return reconciliation.latest();
    }

    @PostMapping("/reconciliations")
    @ResponseStatus(HttpStatus.CREATED)
    Reconciliation.Run reconcile() {
        return reconciliation.run();
    }
}
