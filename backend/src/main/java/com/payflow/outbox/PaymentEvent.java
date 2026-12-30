package com.payflow.outbox;

import java.util.UUID;

/** fromUserId is null for a top-up, because the money comes from the system account. */
public record PaymentEvent(UUID paymentId, String type, long amountPaise, UUID fromUserId, UUID toUserId) {}
