package com.payflow.payment;

import com.payflow.auth.AuthService;
import com.payflow.auth.User;
import com.payflow.common.NotFoundException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Payments requested over HTTP: the same as TransferService, but safe to retry. */
@Service
class PaymentRequests {

    private final IdempotencyKeys keys;
    private final TransferService transfers;
    private final AuthService auth;

    PaymentRequests(IdempotencyKeys keys, TransferService transfers, AuthService auth) {
        this.keys = keys;
        this.transfers = transfers;
        this.auth = auth;
    }

    @Transactional
    public IdempotencyKeys.Result topUp(UUID userId, String key, long amountPaise) {
        return keys.once(userId, key, "TOP_UP|" + amountPaise, () -> transfers.topUp(userId, amountPaise));
    }

    @Transactional
    public IdempotencyKeys.Result transfer(UUID userId, String key, String toEmail, long amountPaise, String note) {
        User receiver = auth.findByEmail(toEmail).orElseThrow(() -> new NotFoundException("No PayFlow user has this email"));
        String request = "TRANSFER|" + receiver.getId() + "|" + amountPaise + "|" + note;
        return keys.once(userId, key, request, () -> transfers.transfer(userId, receiver.getId(), amountPaise, note));
    }
}
