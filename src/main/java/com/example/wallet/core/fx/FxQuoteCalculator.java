package com.example.wallet.core.fx;

import com.example.wallet.core.error.WalletException;
import com.example.wallet.core.money.CurrencyInfo;
import com.example.wallet.core.money.Money;
import com.example.wallet.core.util.Rational;

import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Calculates FX conversions using exact rational arithmetic and performs
 * exactly one settlement rounding on the final total.
 */
public final class FxQuoteCalculator {

    private final FxRateBook rateBook;
    private final Clock clock;
    private final Duration quoteTtl;

    public FxQuoteCalculator(FxRateBook rateBook) {
        this(rateBook, Clock.systemUTC(), Duration.ofSeconds(30));
    }

    public FxQuoteCalculator(FxRateBook rateBook, Clock clock, Duration quoteTtl) {
        this.rateBook = Objects.requireNonNull(rateBook, "rateBook");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.quoteTtl = Objects.requireNonNull(quoteTtl, "quoteTtl");
        if (quoteTtl.isNegative() || quoteTtl.isZero()) {
            throw new IllegalArgumentException("quoteTtl must be positive");
        }
    }

    /** Fixed source amount; destination is conservatively rounded down. */
    public ConversionQuote fixedSource(Money source, CurrencyInfo targetCurrency) {
        return fixedSource(source, targetCurrency, SettlementDirection.CLIENT_RECEIVES.roundingMode());
    }

    /**
     * Fixed source amount with an explicit final rounding mode.
     *
     * <p>Tests or regulated commercial quote policies may use HALF_UP. Any
     * resulting upward integer adjustment is visible in the quote and must be
     * posted to rounding P&amp;L by the caller.
     */
    public ConversionQuote fixedSource(
            Money source,
            CurrencyInfo targetCurrency,
            RoundingMode targetRounding) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(targetCurrency, "targetCurrency");
        Objects.requireNonNull(targetRounding, "targetRounding");
        if (!source.isPositive()) {
            throw new WalletException.InvalidAmount("FX source amount must be positive");
        }

        Rational rate = rateBook.exchangeRate(source.currency(), targetCurrency);
        int scaleExponent = targetCurrency.decimalPlaces() - source.currency().decimalPlaces();

        Rational exactTargetMinor = Rational.of(source.minorUnits())
                .multiply(rate)
                .multiply(Rational.tenToThePower(scaleExponent));

        long targetMinor = exactTargetMinor.roundToLong(targetRounding);
        if (targetMinor <= 0L) {
            throw new WalletException.InvalidAmount(
                    "Converted amount rounds to zero " + targetCurrency.code()
                            + "; reject rather than crediting dust");
        }

        long floorTargetMinor = exactTargetMinor.floorToLong();
        long adjustmentMinor = Math.subtractExact(targetMinor, floorTargetMinor);
        RoundingAdjustmentType adjustmentType = adjustmentMinor == 0L
                ? RoundingAdjustmentType.NONE
                : RoundingAdjustmentType.ROUNDED_UP_PAYOUT_LOSS;

        Instant now = clock.instant();
        return new ConversionQuote(
                source,
                Money.ofMinor(targetCurrency, targetMinor),
                Rational.of(source.minorUnits()),
                exactTargetMinor,
                RoundingMode.UNNECESSARY,
                targetRounding,
                Money.ofMinor(targetCurrency, adjustmentMinor),
                adjustmentType,
                now,
                now.plus(quoteTtl));
    }

    /** Fixed target amount; source charge is conservatively rounded up. */
    public ConversionQuote fixedTarget(Money target, CurrencyInfo sourceCurrency) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(sourceCurrency, "sourceCurrency");
        if (!target.isPositive()) {
            throw new WalletException.InvalidAmount("FX target amount must be positive");
        }

        Rational rate = rateBook.exchangeRate(sourceCurrency, target.currency());
        int scaleExponent = sourceCurrency.decimalPlaces() - target.currency().decimalPlaces();

        // targetMinor = sourceMinor * rate * 10^(targetScale-sourceScale)
        // therefore sourceMinor = targetMinor * 10^(sourceScale-targetScale) / rate.
        Rational exactSourceMinor = Rational.of(target.minorUnits())
                .multiply(Rational.tenToThePower(scaleExponent))
                .multiply(rate.inverse());

        RoundingMode sourceRounding = SettlementDirection.CLIENT_PAYS_EXACT_TARGET.roundingMode();
        long sourceMinor = exactSourceMinor.roundToLong(sourceRounding);
        long floorSourceMinor = exactSourceMinor.floorToLong();
        long adjustmentMinor = Math.subtractExact(sourceMinor, floorSourceMinor);

        if (sourceMinor <= 0L) {
            throw new WalletException.InvalidAmount("Rounded source charge must be positive");
        }

        RoundingAdjustmentType adjustmentType = adjustmentMinor == 0L
                ? RoundingAdjustmentType.NONE
                : RoundingAdjustmentType.ROUNDED_UP_CHARGE_GAIN;

        Instant now = clock.instant();
        Money sourceDebit = Money.ofMinor(sourceCurrency, sourceMinor);
        return new ConversionQuote(
                sourceDebit,
                target,
                exactSourceMinor,
                Rational.of(target.minorUnits()),
                sourceRounding,
                RoundingMode.UNNECESSARY,
                Money.ofMinor(sourceCurrency, adjustmentMinor),
                adjustmentType,
                now,
                now.plus(quoteTtl));
    }

    public void requireFresh(ConversionQuote quote) {
        if (quote.expiredAt(clock.instant())) {
            throw new WalletException.QuoteExpired("FX quote has expired");
        }
    }
}
