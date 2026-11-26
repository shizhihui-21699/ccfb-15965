package com.example.wallet.core.util;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Exact rational number used while composing FX rates and currency scales.
 *
 * <p>Rates arriving as decimal strings are finite decimals and therefore
 * rational. Keeping inverses and cross-rate products as fractions prevents a
 * non-terminating inverse such as {@code 1 / 3} from being rounded before the
 * final converted amount is known.
 */
public record Rational(BigInteger numerator, BigInteger denominator) {

    public static final Rational ZERO = new Rational(BigInteger.ZERO, BigInteger.ONE);
    public static final Rational ONE = new Rational(BigInteger.ONE, BigInteger.ONE);

    public Rational {
        Objects.requireNonNull(numerator, "numerator");
        Objects.requireNonNull(denominator, "denominator");
        if (denominator.signum() == 0) {
            throw new ArithmeticException("Rational denominator is zero");
        }
        if (denominator.signum() < 0) {
            numerator = numerator.negate();
            denominator = denominator.negate();
        }
        BigInteger gcd = numerator.abs().gcd(denominator);
        if (!gcd.equals(BigInteger.ZERO)) {
            numerator = numerator.divide(gcd);
            denominator = denominator.divide(gcd);
        }
    }

    public static Rational of(long numerator) {
        return new Rational(BigInteger.valueOf(numerator), BigInteger.ONE);
    }

    public static Rational of(long numerator, long denominator) {
        return new Rational(BigInteger.valueOf(numerator), BigInteger.valueOf(denominator));
    }

    public static Rational of(BigInteger numerator, BigInteger denominator) {
        return new Rational(numerator, denominator);
    }

    public static Rational fromDecimal(BigDecimal decimal) {
        Objects.requireNonNull(decimal, "decimal");
        BigDecimal stripped = decimal.stripTrailingZeros();
        int scale = stripped.scale();
        BigInteger unscaled = stripped.unscaledValue();
        if (scale >= 0) {
            return new Rational(unscaled, BigInteger.TEN.pow(scale));
        }
        BigInteger powerOfTen = BigInteger.TEN.pow(-scale);
        return new Rational(unscaled.multiply(powerOfTen), BigInteger.ONE);
    }

    /** Returns exact 10<sup>exponent</sup>, including negative exponents. */
    public static Rational tenToThePower(int exponent) {
        if (exponent >= 0) {
            return new Rational(BigInteger.TEN.pow(exponent), BigInteger.ONE);
        }
        return new Rational(BigInteger.ONE, BigInteger.TEN.pow(-exponent));
    }

    public Rational multiply(Rational other) {
        return new Rational(
                numerator.multiply(other.numerator),
                denominator.multiply(other.denominator));
    }

    public Rational multiply(long value) {
        return multiply(new Rational(BigInteger.valueOf(value), BigInteger.ONE));
    }

    public Rational subtract(Rational other) {
        return new Rational(
                numerator.multiply(other.denominator)
                        .subtract(other.numerator.multiply(denominator)),
                denominator.multiply(other.denominator));
    }

    public Rational divideBy(Rational other) {
        return multiply(other.inverse());
    }

    public Rational inverse() {
        if (numerator.signum() == 0) {
            throw new ArithmeticException("Cannot invert zero");
        }
        return new Rational(denominator, numerator);
    }

    /**
     * The single settlement rounding point. This is where a fractional minor
     * amount becomes an integer ledger amount.
     */
    public long roundToLong(RoundingMode roundingMode) {
        Objects.requireNonNull(roundingMode, "roundingMode");
        BigDecimal quotient = new BigDecimal(numerator)
                .divide(new BigDecimal(denominator), 0, roundingMode);
        return quotient.longValueExact();
    }

    public long floorToLong() {
        return roundToLong(RoundingMode.FLOOR);
    }

    public boolean isIntegral() {
        return denominator.equals(BigInteger.ONE);
    }

    public BigDecimal toBigDecimal(int scale, RoundingMode roundingMode) {
        return new BigDecimal(numerator).divide(new BigDecimal(denominator), scale, roundingMode);
    }

    @Override
    public String toString() {
        if (denominator.equals(BigInteger.ONE)) {
            return numerator.toString();
        }
        return numerator + "/" + denominator;
    }
}
