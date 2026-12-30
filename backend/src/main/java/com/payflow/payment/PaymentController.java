package com.payflow.payment;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
class PaymentController {

    static final long MAX_PAISE = 10_000_000; // ₹1,00,000 per payment
    static final String KEY = "[A-Za-z0-9_-]{8,100}";

    record TopUpRequest(@Positive @Max(MAX_PAISE) long amountPaise) {}

    record TransferRequest(@NotBlank String toEmail, @Positive @Max(MAX_PAISE) long amountPaise, @Size(max = 140) String note) {}

    record PaymentResponse(UUID paymentId, String type, String status, long amountPaise, Instant createdAt) {
        static PaymentResponse of(Payment p) {
            return new PaymentResponse(p.getId(), p.getType().name(), p.getStatus().name(), p.getAmountPaise(), p.getCreatedAt());
        }
    }

    record HistoryPage(List<PaymentHistory.Item> items, Long nextCursor) {}

    private final PaymentRequests requests;
    private final PaymentHistory history;

    PaymentController(PaymentRequests requests, PaymentHistory history) {
        this.requests = requests;
        this.history = history;
    }

    @PostMapping("/top-ups")
    ResponseEntity<PaymentResponse> topUp(@AuthenticationPrincipal Jwt token,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = KEY) String key, @Valid @RequestBody TopUpRequest body) {
        return respond(requests.topUp(userId(token), key, body.amountPaise()));
    }

    @PostMapping("/transfers")
    ResponseEntity<PaymentResponse> transfer(@AuthenticationPrincipal Jwt token,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = KEY) String key, @Valid @RequestBody TransferRequest body) {
        String note = body.note() == null || body.note().isBlank() ? null : body.note().trim();
        return respond(requests.transfer(userId(token), key, body.toEmail(), body.amountPaise(), note));
    }

    @GetMapping("/payments")
    HistoryPage myPayments(@AuthenticationPrincipal Jwt token, @RequestParam(defaultValue = "" + Long.MAX_VALUE) long before,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit) {
        List<PaymentHistory.Item> items = history.ofUser(userId(token), before, limit + 1); // one extra shows if more exist
        boolean more = items.size() > limit;
        List<PaymentHistory.Item> page = more ? items.subList(0, limit) : items;
        return new HistoryPage(page, more ? page.get(limit - 1).cursor() : null);
    }

    private static ResponseEntity<PaymentResponse> respond(IdempotencyKeys.Result result) {
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .header("Idempotent-Replayed", String.valueOf(result.replayed()))
                .body(PaymentResponse.of(result.payment()));
    }

    private static UUID userId(Jwt token) {
        return UUID.fromString(token.getSubject());
    }
}
