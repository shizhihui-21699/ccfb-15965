package com.example.wallet.core.fx;

import com.example.wallet.core.money.Money;
import com.example.wallet.core.util.Rational;

import java.math.RoundingMode;
import java.time.Instant;
import java.util.Objects;

/**
 * An exact FX calculation and its single final rounding.
 *
 * @param sourceDebit              integer amount debited from the user
 * @param targetCredit             integer amount credited to the user
 * @param exactSourceMinor         exact source amount expressed in source minor units
 * @param exactTargetMinor         exact target amount expressed in target minor units
 * @param sourceRounding           final rounding applied to source, if any
 * @param targetRounding           final rounding applied to target, if any
 * @param roundingAdjustment       integer uplift versus floor(exact rounded leg)
 * @param adjustmentType           gain/loss/none classification
 * @param quotedAt                 quote creation time
 * @param expiresAt                quote expiry
 */
public record ConversionQuote(
        Money sourceDebit,
        Money targetCredit,
        Rational exactSourceMinor,
        Rational exactTargetMinor,
        RoundingMode sourceRounding,
        RoundingMode targetRounding,
        Money roundingAdjustment,
        RoundingAdjustmentType adjustmentType,
        Instant quotedAt,
        Instant expiresAt) {

    public ConversionQuote {
        Objects.requireNonNull(sourceDebit, "sourceDebit");
        Objects.requireNonNull(targetCredit, "targetCredit");
        Objects.requireNonNull(exactSourceMinor, "exactSourceMinor");
        Objects.requireNonNull(exactTargetMinor, "exactTargetMinor");
        Objects.requireNonNull(sourceRounding, "sourceRounding");
        Objects.requireNonNull(targetRounding, "targetRounding");
        Objects.requireNonNull(roundingAdjustment, "roundingAdjustment");
        Objects.requireNonNull(adjustmentType, "adjustmentType");
        Objects.requireNonNull(quotedAt, "quotedAt");
        Objects.requireNonNull(expiresAt, "expiresAt");
    }

    public boolean expiredAt(Instant now) {
        return !now.isBefore(expiresAt);
    }

    /**
     * Exact fractional-minor residual of the one final rounding, defined as
     * {@code settledInteger - exactRational}. This is audit data, not a
     * withdrawable balance. The whole-minor posting is
     * {@link #roundingAdjustment()}.
     */
    public Rational exactRoundingResidualMinor() {
        if (targetRounding != RoundingMode.UNNECESSARY) {
            return Rational.of(targetCredit.minorUnits()).subtract(exactTargetMinor);
        }
        return Rational.of(sourceDebit.minorUnits()).subtract(exactSourceMinor);
    }
}
