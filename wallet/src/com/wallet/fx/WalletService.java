package com.wallet.fx;

import java.math.BigDecimal;
import java.util.List;

/**
 * 钱包服务:编排换汇、转账(打赏/退款)、充值,并保证:
 *  - 每笔换汇的舍入差额进入专门的舍入损益账户;
 *  - 每张凭证借贷恒等,不过校验不入账;
 *  - 余额校验与扣减原子完成,高并发下不透支。
 */
public final class WalletService {
    private final Ledger ledger;
    private final FxEngine fx;
    private final AntiAbuseGuard guard;

    public WalletService(Ledger ledger, FxEngine fx, AntiAbuseGuard guard) {
        this.ledger = ledger;
        this.fx = fx;
        this.guard = guard;
    }

    public void openUser(String userId, Currency... currencies) {
        for (Currency c : currencies)
            ledger.createAccount(Ledger.userWallet(userId, c), c, Ledger.AccountType.USER);
    }

    public void openHouse(Currency... currencies) {
        for (Currency c : currencies) {
            ledger.createAccount(Ledger.settlement(c), c, Ledger.AccountType.SETTLEMENT);
            ledger.createAccount(Ledger.roundingPl(c), c, Ledger.AccountType.ROUNDING_PL);
        }
    }

    /** 充值:平台清算户 -> 用户钱包(同币种,整数最小单位)。 */
    public void deposit(String userId, Money amount) {
        Currency c = amount.currency();
        ledger.post(List.of(
                new Ledger.Entry(Ledger.settlement(c), new BigDecimal(amount.minorUnits()).negate()),
                new Ledger.Entry(Ledger.userWallet(userId, c), new BigDecimal(amount.minorUnits()))));
    }

    /**
     * 换汇。凭证(以 USD->JPY 为例):
     *   借 用户USD钱包        s            (精确整数最小单位)
     *   贷 平台USD清算户      s
     *   借 平台JPY清算户      exact        (全精度,可带亚最小单位小数)
     *   贷 用户JPY钱包        credited     (整数最小单位,方向舍入后)
     *   贷 JPY舍入损益户      residual     (= exact - credited, >= 0)
     * 两个币种各自借贷之和精确为 0,全系统借贷恒等。
     */
    public FxQuote convert(String userId, Money source, Currency target, long nowMillis) {
        boolean alert = guard.checkFx(userId, source, nowMillis);
        FxQuote q = fx.quote(source, target);

        Currency sc = source.currency();
        ledger.post(List.of(
                new Ledger.Entry(Ledger.userWallet(userId, sc), new BigDecimal(source.minorUnits()).negate()),
                new Ledger.Entry(Ledger.settlement(sc), new BigDecimal(source.minorUnits())),
                new Ledger.Entry(Ledger.settlement(target), q.exactTargetMinor().negate()),
                new Ledger.Entry(Ledger.userWallet(userId, target), new BigDecimal(q.credited().minorUnits())),
                new Ledger.Entry(Ledger.roundingPl(target), q.residualMinor())));

        guard.recordResidual(userId, target, q.residualMinor());
        if (alert)
            System.err.println("[RISK] user " + userId + " cumulative rounding residual over threshold");
        return q;
    }

    /**
     * 同币种转账:打赏、退款都走这里。
     * 不涉及换汇、不产生舍入、不触发反套利闸门——
     * 合法的小额打赏/退款在结构上就不可能被误判为套利。
     */
    public void transfer(String fromUser, String toUser, Money amount) {
        if (!amount.isPositive()) throw new IllegalArgumentException("amount must be positive");
        Currency c = amount.currency();
        ledger.post(List.of(
                new Ledger.Entry(Ledger.userWallet(fromUser, c), new BigDecimal(amount.minorUnits()).negate()),
                new Ledger.Entry(Ledger.userWallet(toUser, c), new BigDecimal(amount.minorUnits()))));
    }
}
