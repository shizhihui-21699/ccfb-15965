package com.wallet.fx;

import java.math.BigDecimal;

/**
 * 一次换汇的完整报价结果。
 *
 * @param source            用户卖出(被扣)的金额,精确最小单位
 * @param target            用户买入的币种
 * @param effectiveRate     实际生效汇率(直接、倒数或经中间币种合成的交叉汇率),全精度
 * @param exactTargetMinor  按全精度算出的目标币种金额(最小单位,可能带亚最小单位小数)
 * @param credited          实际贷记给用户的金额 = exactTargetMinor 按方向舍入后的整数最小单位
 * @param residualMinor     舍入差额 = exactTargetMinor - credited,恒 >= 0,记入平台损益账户
 */
public record FxQuote(
        Money source,
        Currency target,
        BigDecimal effectiveRate,
        BigDecimal exactTargetMinor,
        Money credited,
        BigDecimal residualMinor) {

    public FxQuote {
        if (residualMinor.signum() < 0)
            throw new IllegalStateException("residual must never be negative: " + residualMinor);
        if (!credited.currency().code().equals(target.code()))
            throw new IllegalStateException("credited currency mismatch");
    }
}
