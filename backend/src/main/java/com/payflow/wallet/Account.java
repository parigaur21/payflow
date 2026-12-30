package com.payflow.wallet;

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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "accounts")
public class Account {

    public enum Type { USER, SYSTEM }

    /** The source of test money, created by the V1 migration. */
    public static final UUID SYSTEM_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_id")
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Type type;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 3)
    private String currency = "INR";

    /** No setter on purpose: change it only through debit and credit, together with ledger entries. */
    @Column(name = "balance_paise", nullable = false)
    private long balancePaise;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected Account() {} // for JPA

    static Account forUser(UUID userId) {
        Account account = new Account();
        account.userId = userId;
        account.type = Type.USER;
        return account;
    }

    /** Takes money out. Only the system account may go below zero. */
    public void debit(long amountPaise) {
        if (type == Type.USER && balancePaise < amountPaise) {
            throw new InsufficientFundsException();
        }
        balancePaise -= amountPaise;
    }

    /** Puts money in. */
    public void credit(long amountPaise) {
        balancePaise += amountPaise;
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public String getCurrency() { return currency; }
    public long getBalancePaise() { return balancePaise; }
}
