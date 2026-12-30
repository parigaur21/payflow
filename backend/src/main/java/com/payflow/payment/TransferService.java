package com.payflow.payment;

import com.payflow.common.ConflictException;
import com.payflow.common.NotFoundException;
import com.payflow.ledger.LedgerEntry;
import com.payflow.ledger.LedgerEntry.Direction;
import com.payflow.ledger.LedgerEntryRepository;
import com.payflow.outbox.Outbox;
import com.payflow.outbox.PaymentEvent;
import com.payflow.wallet.Account;
import com.payflow.wallet.AccountRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The only place where money moves. */
@Service
public class TransferService {

    private final AccountRepository accounts;
    private final PaymentRepository payments;
    private final LedgerEntryRepository ledger;
    private final Outbox outbox;

    TransferService(AccountRepository accounts, PaymentRepository payments, LedgerEntryRepository ledger, Outbox outbox) {
        this.accounts = accounts;
        this.payments = payments;
        this.ledger = ledger;
        this.outbox = outbox;
    }

    /** Adds test money: the system account pays the user's wallet. */
    @Transactional
    public Payment topUp(UUID userId, long amountPaise) {
        return move(Payment.Type.TOP_UP, Account.SYSTEM_ID, walletId(userId), amountPaise, userId, null, null);
    }

    @Transactional
    public Payment transfer(UUID fromUserId, UUID toUserId, long amountPaise, String note) {
        return move(Payment.Type.TRANSFER, walletId(fromUserId), walletId(toUserId), amountPaise, fromUserId, note, null);
    }

    /** Sends the full amount of a transfer back. Fails if the receiver has already spent it. */
    @Transactional
    public Payment refund(UUID adminId, UUID paymentId) {
        // Locked, so two admins cannot refund the same payment at the same moment.
        Payment original = payments.lockById(paymentId).orElseThrow(() -> new NotFoundException("Payment not found"));
        if (original.getType() != Payment.Type.TRANSFER || original.getStatus() != Payment.Status.COMPLETED) {
            throw new InvalidPaymentException("Only completed transfers can be refunded");
        }
        if (payments.existsByRefundOf(paymentId)) {
            throw new ConflictException("This payment is already refunded");
        }
        return move(Payment.Type.REFUND, original.getToAccountId(), original.getFromAccountId(),
                original.getAmountPaise(), adminId, "Refund", paymentId);
    }

    private Payment move(Payment.Type type, UUID fromId, UUID toId, long amountPaise, UUID initiatedBy, String note, UUID refundOf) {
        if (amountPaise <= 0) {
            throw new InvalidPaymentException("The amount must be more than zero");
        }
        if (fromId.equals(toId)) {
            throw new InvalidPaymentException("You cannot send money to yourself");
        }

        List<Account> locked = accounts.lockInOrder(List.of(fromId, toId));
        boolean senderIsFirst = locked.get(0).getId().equals(fromId);
        Account from = locked.get(senderIsFirst ? 0 : 1);
        Account to = locked.get(senderIsFirst ? 1 : 0);

        from.debit(amountPaise);
        to.credit(amountPaise);

        // Flushed now, because the ledger rows refer to this payment.
        Payment payment = payments.saveAndFlush(
                Payment.completed(type, amountPaise, fromId, toId, initiatedBy, note, refundOf));
        ledger.save(new LedgerEntry(payment.getId(), fromId, Direction.DEBIT, amountPaise, from.getBalancePaise()));
        ledger.save(new LedgerEntry(payment.getId(), toId, Direction.CREDIT, amountPaise, to.getBalancePaise()));
        outbox.add(new PaymentEvent(payment.getId(), type.name(), amountPaise, from.getUserId(), to.getUserId()));
        return payment;
    }

    private UUID walletId(UUID userId) {
        return accounts.findIdByUserId(userId).orElseThrow(() -> new InvalidPaymentException("This user has no wallet"));
    }
}
