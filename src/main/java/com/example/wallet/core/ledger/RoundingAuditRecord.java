package com.example.wallet.core.ledger;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable audit trace for one FX rounding event.
 *
 * <p>{@code exactResidual} is the exact rational difference between the
 * settled integer and the unrounded value, while
 * {@code postedAdjustmentMinor} is the whole minimum-unit amount posted to
 * the rounding P&amp;L account. Rational values are stored as strings such as
 * {@code 205710569/10000} so they can be mapped to numeric columns or JSON.
 */
public record RoundingAuditRecord(
        String journalId,
        String idempotencyKey,
        String userId,
        String sourceCurrency,
        String targetCurrency,
        long sourceAmountMinor,
        long targetAmountMinor,
        String exactSourceMinor,
        String exactTargetMinor,
        String exactResidualMinor,
        long postedAdjustmentMinor,
        String adjustmentType,
        Instant recordedAt) {

    public RoundingAuditRecord {
        Objects.requireNonNull(journalId, "journalId");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(recordedAt, "recordedAt");
    }
}
