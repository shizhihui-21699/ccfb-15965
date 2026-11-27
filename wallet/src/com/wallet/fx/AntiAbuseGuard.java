package com.wallet.fx;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 反套利闸门。设计原则:拦截的是"换汇行为本身的异常模式",
 * 而不是"小额资金"——合法的小额打赏和退款走的是同币种转账,
 * 根本不经过换汇引擎,天然不会被这里拦截。
 *
 * 对换汇行为施加三层限制:
 *   1. 频率:滑动窗口内每用户每分钟/每天的最大换汇笔数;
 *   2. 最小名义金额:低于门槛的换汇直接拒绝
 *      (拆单套利的经济基础是单笔足够小,门槛让脚本无利可图);
 *   3. 监控:累计该用户换汇产生的舍入差额,超阈值告警(不拦截),
 *      供风控复核,而不是误伤正常用户。
 */
public final class AntiAbuseGuard {
    private static final MathContext MC = MathContext.DECIMAL128;

    private final int maxFxPerMinute;
    private final int maxFxPerDay;
    private final BigDecimal minNotionalInPivot; // 最小换汇名义额(以中间币种计)
    private final BigDecimal residualAlertThresholdInPivot;

    private final FxEngine fx;
    private final Currency pivot;

    private static final class Window {
        final Deque<Long> minuteEvents = new ArrayDeque<>();
        final Deque<Long> dayEvents = new ArrayDeque<>();
        BigDecimal cumulativeResidualInPivot = BigDecimal.ZERO;
    }

    private final Map<String, Window> users = new ConcurrentHashMap<>();

    public AntiAbuseGuard(FxEngine fx, Currency pivot,
                          int maxFxPerMinute, int maxFxPerDay,
                          BigDecimal minNotionalInPivot,
                          BigDecimal residualAlertThresholdInPivot) {
        this.fx = fx;
        this.pivot = pivot;
        this.maxFxPerMinute = maxFxPerMinute;
        this.maxFxPerDay = maxFxPerDay;
        this.minNotionalInPivot = minNotionalInPivot;
        this.residualAlertThresholdInPivot = residualAlertThresholdInPivot;
    }

    public static final class Rejected extends RuntimeException {
        public Rejected(String msg) { super(msg); }
    }

    /** 换汇前检查。抛 Rejected 表示拒绝;返回 true 表示放行但触发风控告警。 */
    public boolean checkFx(String userId, Money source, long nowMillis) {
        BigDecimal notionalInPivot = toPivot(source);
        if (notionalInPivot.compareTo(minNotionalInPivot) < 0)
            throw new Rejected("fx amount below minimum notional: " + source
                    + " (~" + notionalInPivot.toPlainString() + " " + pivot + ")");

        Window w = users.computeIfAbsent(userId, k -> new Window());
        synchronized (w) {
            evict(w.minuteEvents, nowMillis, 60_000);
            evict(w.dayEvents, nowMillis, 86_400_000);
            if (w.minuteEvents.size() >= maxFxPerMinute)
                throw new Rejected("fx rate limit: " + maxFxPerMinute + "/min for user " + userId);
            if (w.dayEvents.size() >= maxFxPerDay)
                throw new Rejected("fx rate limit: " + maxFxPerDay + "/day for user " + userId);
            w.minuteEvents.addLast(nowMillis);
            w.dayEvents.addLast(nowMillis);
            return w.cumulativeResidualInPivot.compareTo(residualAlertThresholdInPivot) >= 0;
        }
    }

    /** 换汇入账后回填该笔的舍入差额,用于风控画像(只告警,不拦截)。 */
    public void recordResidual(String userId, Currency residualCurrency, BigDecimal residualMinor) {
        BigDecimal inPivot = toPivot(residualCurrency, residualMinor);
        Window w = users.computeIfAbsent(userId, k -> new Window());
        synchronized (w) {
            w.cumulativeResidualInPivot = w.cumulativeResidualInPivot.add(inPivot, MC);
        }
    }

    private BigDecimal toPivot(Money m) {
        return toPivot(m.currency(), new BigDecimal(m.minorUnits()));
    }

    private BigDecimal toPivot(Currency c, BigDecimal minorAmount) {
        if (c.code().equals(pivot.code()))
            return minorAmount.movePointLeft(c.exponent());
        BigDecimal major = minorAmount.movePointLeft(c.exponent());
        return major.multiply(fx.effectiveRate(c, pivot), MC);
    }

    private static void evict(Deque<Long> events, long now, long spanMillis) {
        while (!events.isEmpty() && now - events.peekFirst() > spanMillis) events.pollFirst();
    }
}
