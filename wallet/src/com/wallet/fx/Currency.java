package com.wallet.fx;

import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 币种注册表。每个币种按 ISO-4217 定义小数位(exponent),
 * 金额在系统内部一律以"最小单位的整数倍"(minor units)存储:
 *   USD: 1 元 = 100 分        (exponent = 2)
 *   JPY: 1 元 = 1 日元        (exponent = 0, 没有小数)
 *   KWD: 1 第纳尔 = 1000 费尔  (exponent = 3, 三位小数)
 */
public final class Currency {
    private static final Map<String, Currency> REGISTRY = new ConcurrentHashMap<>();

    public static final Currency USD = register("USD", 2);
    public static final Currency EUR = register("EUR", 2);
    public static final Currency GBP = register("GBP", 2);
    public static final Currency CNY = register("CNY", 2);
    public static final Currency HKD = register("HKD", 2);
    public static final Currency JPY = register("JPY", 0); // 日元无小数位
    public static final Currency KWD = register("KWD", 3); // 科威特第纳尔三位小数
    public static final Currency BHD = register("BHD", 3);
    public static final Currency VND = register("VND", 0);

    private final String code;
    private final int exponent;

    private Currency(String code, int exponent) {
        this.code = code;
        this.exponent = exponent;
    }

    public static Currency register(String code, int exponent) {
        Currency c = new Currency(code, exponent);
        REGISTRY.put(code, c);
        return c;
    }

    public static Currency of(String code) {
        Currency c = REGISTRY.get(code);
        if (c == null) throw new IllegalArgumentException("unknown currency: " + code);
        return c;
    }

    public String code() { return code; }

    /** 小数位:该币种 1 个主单位 = 10^exponent 个最小单位。 */
    public int exponent() { return exponent; }

    /** 主单位金额 -> 最小单位整数,要求精确可表示,否则抛异常(杜绝静默舍入)。 */
    public long toMinorUnits(BigDecimal majorAmount) {
        return majorAmount.movePointRight(exponent).longValueExact();
    }

    /** 最小单位 -> 主单位 BigDecimal(精确)。 */
    public BigDecimal minorToMajor(long minorUnits) {
        return BigDecimal.valueOf(minorUnits, exponent);
    }

    @Override public String toString() { return code; }
}
