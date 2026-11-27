package com.wallet.fx;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 换汇引擎。三条铁律:
 *
 * 1. 全链路只用 BigDecimal(DECIMAL128),绝不经过 double/float。
 *
 * 2. 先算总价,再舍入,且只舍入一次。
 *    经中间币种(如 USD)的交叉汇率,先在全精度下合成有效汇率
 *    effectiveRate = rate(src->pivot) * rate(pivot->dst),
 *    算出目标币种的总价后才做唯一一次舍入;
 *    绝不允许"先换成中间币种舍入一次、再换成目标币种又舍入一次"。
 *
 * 3. 方向规定的舍入:用户实收金额一律 RoundingMode.DOWN(朝零截断),
 *    即任何一笔兑换用户最多损失不到 1 个目标币种最小单位,
 *    差额恒归平台损益账户。这样"拆单吃舍入零头"在结构上无利可图——
 *    每一笔的舍入方向都对用户不利,拆得越多亏得越多。
 */
public final class FxEngine {
    private static final MathContext MC = MathContext.DECIMAL128;

    private final Map<String, ExchangeRate> rates = new ConcurrentHashMap<>();
    private final Currency pivot;

    public FxEngine(Currency pivot) {
        this.pivot = pivot;
    }

    public void putRate(ExchangeRate rate) {
        rates.put(rate.base().code() + "->" + rate.quote().code(), rate);
    }

    /** 合成 src -> dst 的有效汇率(全精度,不舍入)。 */
    public BigDecimal effectiveRate(Currency src, Currency dst) {
        if (src.code().equals(dst.code())) return BigDecimal.ONE;

        ExchangeRate direct = rates.get(src.code() + "->" + dst.code());
        if (direct != null) return direct.rate();

        ExchangeRate inverse = rates.get(dst.code() + "->" + src.code());
        if (inverse != null)
            return BigDecimal.ONE.divide(inverse.rate(), MC);

        // 交叉汇率:经中间币种合成,全程 DECIMAL128 全精度
        BigDecimal toPivot = effectiveRate(src, pivot);
        BigDecimal fromPivot = effectiveRate(pivot, dst);
        return toPivot.multiply(fromPivot, MC);
    }

    /**
     * 报价:source -> target。
     * exact = sourceMinor * 10^-srcExp * effectiveRate * 10^dstExp  (全精度总价)
     * credited = floor(exact)                                        (唯一一次舍入,方向:对用户向下)
     * residual = exact - credited                                    (>= 0,归平台损益)
     */
    public FxQuote quote(Money source, Currency target) {
        if (!source.isPositive()) throw new IllegalArgumentException("source must be positive");

        BigDecimal rate = effectiveRate(source.currency(), target);
        BigDecimal exactMinor = new BigDecimal(source.minorUnits())
                .movePointLeft(source.currency().exponent())
                .multiply(rate, MC)
                .movePointRight(target.exponent());

        BigDecimal creditedMinor = exactMinor.setScale(0, RoundingMode.DOWN);
        BigDecimal residual = exactMinor.subtract(creditedMinor, MC);

        return new FxQuote(
                source,
                target,
                rate.stripTrailingZeros(),
                exactMinor.stripTrailingZeros(),
                Money.ofMinor(target, creditedMinor.longValueExact()),
                residual.stripTrailingZeros());
    }
}
