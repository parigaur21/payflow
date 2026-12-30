package com.payflow.payment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payments")
public class Payment {

    public enum Type { TOP_UP, TRANSFER, REFUND }

    public enum Status { PENDING, COMPLETED, FAILED }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Type type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    @Column(name = "amount_paise", nullable = false)
    private long amountPaise;

    @Column(name = "from_account_id", nullable = false)
    private UUID fromAccountId;

    @Column(name = "to_account_id", nullable = false)
    private UUID toAccountId;

    @Column(name = "initiated_by", nullable = false)
    private UUID initiatedBy;

    @Column(name = "refund_of")
    private UUID refundOf;

    private String note;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected Payment() {} // for JPA

    public static Payment completed(Type type, long amountPaise, UUID fromAccountId, UUID toAccountId, UUID initiatedBy, String note, UUID refundOf) {
        Payment payment = new Payment();
        payment.type = type;
        payment.status = Status.COMPLETED;
        payment.amountPaise = amountPaise;
        payment.fromAccountId = fromAccountId;
        payment.toAccountId = toAccountId;
        payment.initiatedBy = initiatedBy;
        payment.note = note;
        payment.refundOf = refundOf;
        return payment;
    }

    public UUID getId() { return id; }
    public Type getType() { return type; }
    public Status getStatus() { return status; }
    public long getAmountPaise() { return amountPaise; }
    public UUID getFromAccountId() { return fromAccountId; }
    public UUID getToAccountId() { return toAccountId; }
    public Instant getCreatedAt() { return createdAt; }
}
