package com.example.wallet.core.money;

import com.example.wallet.core.error.WalletException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Immutable monetary amount stored as an integer number of the currency's
 * smallest unit.
 *
 * <p>Examples:
 * <ul>
 *     <li>USD 1.23 is {@code Money(USD, 123)}</li>
 *     <li>JPY 123 is {@code Money(JPY, 123)}</li>
 *     <li>KWD 1.234 is {@code Money(KWD, 1234)}</li>
 * </ul>
 *
 * <p>No {@code double} or {@code float} is accepted anywhere in this type.
 *
 * @param currency    currency precision
 * @param minorUnits  exact amount in minor units
 */
public record Money(CurrencyInfo currency, long minorUnits) implements Comparable<Money> {

    public Money {
        Objects.requireNonNull(currency, "currency");
    }

    public static Money ofMinor(CurrencyInfo currency, long minorUnits) {
        return new Money(currency, minorUnits);
    }

    public static Money zero(CurrencyInfo currency) {
        return new Money(currency, 0L);
    }

    /**
     * Parses a major-unit decimal and rejects digits smaller than the
     * currency's minimum unit. Callers must explicitly round FX outputs;
     * this method never silently discards precision from user-entered money.
     */
    public static Money ofMajor(CurrencyInfo currency, String majorUnits) {
        Objects.requireNonNull(majorUnits, "majorUnits");
        try {
            BigDecimal decimal = new BigDecimal(majorUnits);
            BigDecimal scaled = decimal.setScale(currency.decimalPlaces(), RoundingMode.UNNECESSARY);
            long minor = scaled.movePointRight(currency.decimalPlaces()).longValueExact();
            return new Money(currency, minor);
        } catch (ArithmeticException | NumberFormatException e) {
            throw new WalletException.InvalidAmount(
                    "Amount " + majorUnits + " is not exact for " + currency.code()
                            + " with " + currency.decimalPlaces() + " decimal places", e);
        }
    }

    public static Money ofMajor(CurrencyInfo currency, BigDecimal majorUnits) {
        return ofMajor(currency, majorUnits.toPlainString());
    }

    public boolean isZero() {
        return minorUnits == 0L;
    }

    public boolean isPositive() {
        return minorUnits > 0L;
    }

    public boolean isNegative() {
        return minorUnits < 0L;
    }

    public Money plus(Money other) {
        requireSameCurrency(other);
        return new Money(currency, Math.addExact(minorUnits, other.minorUnits));
    }

    public Money minus(Money other) {
        requireSameCurrency(other);
        return new Money(currency, Math.subtractExact(minorUnits, other.minorUnits));
    }

    public Money negate() {
        return new Money(currency, Math.negateExact(minorUnits));
    }

    public BigDecimal toMajorDecimal() {
        return currency.minorToMajor(minorUnits);
    }

    public String toMajorString() {
        return toMajorDecimal().toPlainString();
    }

    @Override
    public int compareTo(Money other) {
        requireSameCurrency(other);
        return Long.compare(minorUnits, other.minorUnits);
    }

    private void requireSameCurrency(Money other) {
        Objects.requireNonNull(other, "other");
        if (!currency.equals(other.currency)) {
            throw new WalletException.InvalidAmount(
                    "Currency mismatch: " + currency.code() + " vs " + other.currency.code());
        }
    }

    @Override
    public String toString() {
        return currency.code() + ' ' + toMajorString();
    }
}
