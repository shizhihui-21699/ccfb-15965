package com.example.wallet.core.fx;

import com.example.wallet.core.money.CurrencyInfo;
import com.example.wallet.core.util.Rational;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * An exact decimal FX quote: one unit of {@code base} is worth {@code rate}
 * units of {@code quote}.
 */
public record FxRate(
        CurrencyInfo base,
        CurrencyInfo quote,
        BigDecimal rate,
        Instant asOf) {

    public FxRate {
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(quote, "quote");
        Objects.requireNonNull(rate, "rate");
        Objects.requireNonNull(asOf, "asOf");
        if (rate.signum() <= 0) {
            throw new IllegalArgumentException("FX rate must be positive: " + rate);
        }
        if (rate.scale() > 30 || rate.precision() > 60) {
            throw new IllegalArgumentException("FX rate has excessive precision");
        }
    }

    public FxRate(CurrencyInfo base, CurrencyInfo quote, String rate) {
        this(base, quote, new BigDecimal(rate), Instant.now());
    }

    public FxRate(CurrencyInfo base, CurrencyInfo quote, BigDecimal rate) {
        this(base, quote, rate, Instant.now());
    }

    public Rational rational() {
        return Rational.fromDecimal(rate);
    }
}
