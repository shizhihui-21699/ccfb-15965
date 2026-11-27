package com.wallet.fx;

import java.util.Objects;

/**
 * 不可变金额:定点十进制,内部表示为"最小单位的整数倍"(long)。
 * 全系统禁止用 double/float 表示金额——双精度浮点的表示误差
 * 正是旧系统"凭空多出余额"的根源。
 */
public final class Money implements Comparable<Money> {
    private final Currency currency;
    private final long minorUnits;

    private Money(Currency currency, long minorUnits) {
        this.currency = Objects.requireNonNull(currency);
        this.minorUnits = minorUnits;
    }

    public static Money ofMinor(Currency currency, long minorUnits) {
        return new Money(currency, minorUnits);
    }

    /** 以主单位构造,例如 Money.ofMajor(USD, new BigDecimal("12.34"))。 */
    public static Money ofMajor(Currency currency, java.math.BigDecimal majorAmount) {
        return new Money(currency, currency.toMinorUnits(majorAmount));
    }

    public Currency currency() { return currency; }
    public long minorUnits() { return minorUnits; }

    public boolean isPositive() { return minorUnits > 0; }
    public boolean isZero() { return minorUnits == 0; }
    public boolean isNegative() { return minorUnits < 0; }

    public Money plus(Money other) {
        requireSameCurrency(other);
        return new Money(currency, Math.addExact(minorUnits, other.minorUnits));
    }

    public Money minus(Money other) {
        requireSameCurrency(other);
        return new Money(currency, Math.subtractExact(minorUnits, other.minorUnits));
    }

    public Money negate() { return new Money(currency, Math.negateExact(minorUnits)); }

    private void requireSameCurrency(Money other) {
        if (!currency.code().equals(other.currency.code()))
            throw new IllegalArgumentException("currency mismatch: " + currency + " vs " + other.currency);
    }

    @Override public int compareTo(Money other) {
        requireSameCurrency(other);
        return Long.compare(minorUnits, other.minorUnits);
    }

    @Override public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Money m)) return false;
        return minorUnits == m.minorUnits && currency.code().equals(m.currency.code());
    }

    @Override public int hashCode() { return Objects.hash(currency.code(), minorUnits); }

    @Override public String toString() {
        return currency.minorToMajor(minorUnits).toPlainString() + " " + currency.code();
    }
}
