package com.wallet.fx;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * 汇率:1 个 base 主单位 = rate 个 quote 主单位。
 * rate 以 BigDecimal 高精度保存,永不经过 double。
 */
public final class ExchangeRate {
    private final Currency base;
    private final Currency quote;
    private final BigDecimal rate;

    public ExchangeRate(Currency base, Currency quote, BigDecimal rate) {
        if (rate.signum() <= 0) throw new IllegalArgumentException("rate must be positive");
        this.base = Objects.requireNonNull(base);
        this.quote = Objects.requireNonNull(quote);
        this.rate = rate;
    }

    public Currency base() { return base; }
    public Currency quote() { return quote; }
    public BigDecimal rate() { return rate; }

    public String pair() { return base.code() + "/" + quote.code(); }

    @Override public String toString() { return pair() + "=" + rate.toPlainString(); }
}
