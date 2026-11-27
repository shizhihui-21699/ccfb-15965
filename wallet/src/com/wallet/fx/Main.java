package com.wallet.fx;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * 自包含测试与演示:定点存储、交叉汇率一次舍入、舍入损益入账、
 * 借贷恒等、拆单套利在结构上亏损、高并发不透支、打赏/退款不误伤。
 */
public final class Main {
    static int passed = 0;

    static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAILED: " + name);
        passed++;
        System.out.println("  ok - " + name);
    }

    public static void main(String[] args) throws Exception {
        testMinorUnitStorage();
        testCrossRateSingleRounding();
        testRoundingGoesToProfitLoss();
        testSplitOrderArbitrageLoses();
        testGuardRejectsAbuseButNotTips();
        testInsufficientFunds();
        testConcurrency();
        System.out.println("\nALL " + passed + " CHECKS PASSED");
    }

    /** 场景 1:JPY 无小数、KWD 三位小数,金额按最小单位定点存储。 */
    static void testMinorUnitStorage() {
        System.out.println("[1] minor-unit storage (JPY=0dp, KWD=3dp)");
        Money jpy = Money.ofMajor(Currency.JPY, new BigDecimal("14985"));
        check(jpy.minorUnits() == 14985, "JPY stored as whole yen");

        Money kwd = Money.ofMajor(Currency.KWD, new BigDecimal("0.001")); // 1 费尔
        check(kwd.minorUnits() == 1, "KWD 1 fils = 1 minor unit");

        Money usd = Money.ofMajor(Currency.USD, new BigDecimal("0.01"));
        check(usd.minorUnits() == 1, "USD 1 cent = 1 minor unit");

        boolean threw = false;
        try { Money.ofMajor(Currency.USD, new BigDecimal("0.001")); } // 千分之一美元无法精确表示
        catch (ArithmeticException e) { threw = true; }
        check(threw, "sub-minor-unit amounts rejected, never silently rounded");
    }

    /** 场景 2:经第三币种的交叉汇率,先算总价再舍入,只舍入一次。 */
    static void testCrossRateSingleRounding() {
        System.out.println("[2] cross rate via pivot: total first, round once");
        FxEngine fx = standardFx();
        // KWD -> JPY 无直接牌价,经 USD 合成: (1/0.3085) * 149.85
        FxQuote q = fx.quote(Money.ofMinor(Currency.KWD, 1), Currency.JPY); // 1 费尔 -> 日元
        BigDecimal expectedRate = BigDecimal.ONE
                .divide(new BigDecimal("0.3085"), MathContext128.MC)
                .multiply(new BigDecimal("149.85"), MathContext128.MC);
        check(q.effectiveRate().compareTo(expectedRate.stripTrailingZeros()) == 0,
                "cross rate composed at full precision: " + q.effectiveRate());

        // 全精度总价 = 0.001 * effectiveRate 日元,只舍入一次
        BigDecimal expectedExact = expectedRate.multiply(new BigDecimal("0.001"), MathContext128.MC);
        check(q.exactTargetMinor().compareTo(expectedExact.stripTrailingZeros()) == 0,
                "exact total computed before any rounding: " + q.exactTargetMinor());
        check(q.credited().minorUnits() == q.exactTargetMinor().longValue(),
                "single rounding at the very end (floor)");
        check(q.residualMinor().signum() >= 0, "residual never negative");
    }

    /** 场景 3:每一笔舍入差额进入专门的损益账户,凭证借贷恒等。 */
    static void testRoundingGoesToProfitLoss() {
        System.out.println("[3] rounding residual booked to P&L, journal balanced");
        FxEngine fx = standardFx();
        Ledger ledger = new Ledger();
        WalletService svc = new WalletService(ledger, fx, permissiveGuard(fx));
        svc.openHouse(Currency.USD, Currency.JPY);
        svc.openUser("alice", Currency.USD, Currency.JPY);
        svc.deposit("alice", Money.ofMinor(Currency.USD, 100)); // 1 美元

        FxQuote q = svc.convert("alice", Money.ofMinor(Currency.USD, 100), Currency.JPY, 0L);
        // 1 USD = 149.85 JPY,exact = 149.85 JPY -> 贷 149 JPY,0.85 进损益
        check(q.credited().minorUnits() == 149, "user credited floor(149.85)=149 JPY");
        check(q.residualMinor().compareTo(new BigDecimal("0.85")) == 0, "residual 0.85 JPY recorded");

        // 换一个产生零头的金额: 3 分 -> 4.4955 JPY -> 贷 4 JPY,0.4955 进损益
        svc.deposit("alice", Money.ofMinor(Currency.USD, 3));
        FxQuote q2 = svc.convert("alice", Money.ofMinor(Currency.USD, 3), Currency.JPY, 1L);
        check(q2.credited().minorUnits() == 4, "user credited floor(4.4955)=4 JPY");
        check(q2.residualMinor().compareTo(new BigDecimal("0.4955")) == 0,
                "residual 0.4955 JPY recorded");
        check(ledger.balanceMinor(Ledger.roundingPl(Currency.JPY)).compareTo(new BigDecimal("1.3455")) == 0,
                "residuals accumulate in the dedicated rounding P&L account");
        check(allTotalsZero(ledger), "ledger conserved (sum per currency == 0)");
    }

    /** 场景 4:复刻攻击——拆成上万笔极小金额来回兑换,证明结构上必亏。 */
    static void testSplitOrderArbitrageLoses() {
        System.out.println("[4] split-order rounding arbitrage is structurally unprofitable");
        FxEngine fx = standardFx();
        Ledger ledger = new Ledger();
        WalletService svc = new WalletService(ledger, fx, permissiveGuard(fx));
        svc.openHouse(Currency.USD, Currency.JPY);
        svc.openUser("attacker", Currency.USD, Currency.JPY);
        svc.deposit("attacker", Money.ofMinor(Currency.USD, 100_000)); // 1000 USD

        long t = 0;
        for (int i = 0; i < 10_000; i++) {
            // 攻击手法:把余额拆成 10 分一笔的极小单,来回兑换吃舍入零头
            long usd = ledger.userBalanceMinor(Ledger.userWallet("attacker", Currency.USD));
            long chunk = Math.min(usd, 10);
            if (chunk > 0) svc.convert("attacker", Money.ofMinor(Currency.USD, chunk), Currency.JPY, t++);
            long jpy = ledger.userBalanceMinor(Ledger.userWallet("attacker", Currency.JPY));
            if (jpy > 0) svc.convert("attacker", Money.ofMinor(Currency.JPY, jpy), Currency.USD, t++);
        }
        long finalUsd = ledger.userBalanceMinor(Ledger.userWallet("attacker", Currency.USD));
        check(finalUsd < 100_000, "after 10k round-trips attacker has LESS (" + finalUsd + " < 100000)");
        check(ledger.balanceMinor(Ledger.roundingPl(Currency.USD)).signum() >= 0
                && ledger.balanceMinor(Ledger.roundingPl(Currency.JPY)).signum() >= 0,
                "every residual flowed to house P&L, never to the user");
        check(allTotalsZero(ledger), "ledger still conserved after 20k conversions");
        System.out.println("    attacker final: " + finalUsd + " cents (started 100000), house P&L USD="
                + ledger.balanceMinor(Ledger.roundingPl(Currency.USD)).toPlainString()
                + " JPY=" + ledger.balanceMinor(Ledger.roundingPl(Currency.JPY)).toPlainString());
    }

    /** 场景 5:反套利闸门拦截异常换汇,但小额打赏/退款走的是转账,天然不受限。 */
    static void testGuardRejectsAbuseButNotTips() {
        System.out.println("[5] guard blocks abusive fx, never touches tips/refunds");
        FxEngine fx = standardFx();
        Ledger ledger = new Ledger();
        AntiAbuseGuard guard = new AntiAbuseGuard(fx, Currency.USD,
                5, 100, new BigDecimal("0.10"), new BigDecimal("1000"));
        WalletService svc = new WalletService(ledger, fx, guard);
        svc.openHouse(Currency.USD, Currency.JPY);
        svc.openUser("bob", Currency.USD, Currency.JPY);
        svc.openUser("carol", Currency.USD);
        svc.deposit("bob", Money.ofMinor(Currency.USD, 10_000));

        // 低于最小名义额(0.10 USD)的换汇被拒
        boolean rejected = false;
        try { svc.convert("bob", Money.ofMinor(Currency.USD, 1), Currency.JPY, 0L); }
        catch (AntiAbuseGuard.Rejected e) { rejected = true; }
        check(rejected, "dust-size fx below minimum notional rejected");

        // 频率限制:每分钟 5 笔
        for (int i = 0; i < 5; i++)
            svc.convert("bob", Money.ofMinor(Currency.USD, 50), Currency.JPY, 60_000);
        rejected = false;
        try { svc.convert("bob", Money.ofMinor(Currency.USD, 50), Currency.JPY, 60_001); }
        catch (AntiAbuseGuard.Rejected e) { rejected = true; }
        check(rejected, "fx velocity limit enforced");

        // 合法小额打赏/退款:同币种转账,无论多小、多频繁都不经过闸门
        svc.deposit("carol", Money.ofMinor(Currency.USD, 1_000));
        for (int i = 0; i < 1_000; i++)
            svc.transfer("carol", "bob", Money.ofMinor(Currency.USD, 1)); // 1000 笔 1 分钱打赏
        svc.transfer("bob", "carol", Money.ofMinor(Currency.USD, 1));     // 1 分钱退款
        check(ledger.userBalanceMinor(Ledger.userWallet("bob", Currency.USD)) == 10_000 - 250 + 999,
                "1000 one-cent tips + 1 refund all went through untouched");
    }

    /** 场景 6:余额不足必须拒绝,且不产生任何副作用。 */
    static void testInsufficientFunds() {
        System.out.println("[6] strict balance check");
        FxEngine fx = standardFx();
        Ledger ledger = new Ledger();
        WalletService svc = new WalletService(ledger, fx, permissiveGuard(fx));
        svc.openHouse(Currency.USD);
        svc.openUser("dave", Currency.USD);
        svc.deposit("dave", Money.ofMinor(Currency.USD, 100));

        boolean threw = false;
        try { svc.transfer("dave", "nobody", Money.ofMinor(Currency.USD, 101)); }
        catch (IllegalArgumentException e) {
            // 收款账户不存在,在恒等校验阶段即被拒
            threw = true;
        }
        check(threw, "transfer to unknown account rejected");
        svc.openUser("nobody", Currency.USD);
        threw = false;
        try { svc.transfer("dave", "nobody", Money.ofMinor(Currency.USD, 101)); }
        catch (IllegalStateException e) { threw = e.getMessage().contains("insufficient"); }
        check(threw, "overdraft rejected");
        check(ledger.userBalanceMinor(Ledger.userWallet("dave", Currency.USD)) == 100,
                "failed journal left no side effects");
    }

    /** 场景 7:高并发下换汇+转账混跑,余额恒非负、总量守恒。 */
    static void testConcurrency() throws Exception {
        System.out.println("[7] concurrent conversions + transfers");
        FxEngine fx = standardFx();
        Ledger ledger = new Ledger();
        WalletService svc = new WalletService(ledger, fx, permissiveGuard(fx));
        svc.openHouse(Currency.USD, Currency.JPY, Currency.KWD);

        int users = 8, iterations = 300;
        for (int u = 0; u < users; u++) {
            svc.openUser("u" + u, Currency.USD, Currency.JPY, Currency.KWD);
            svc.deposit("u" + u, Money.ofMinor(Currency.USD, 1_000_000));
        }

        ExecutorService pool = Executors.newFixedThreadPool(users);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        for (int u = 0; u < users; u++) {
            final String me = "u" + u;
            final String peer = "u" + (u + 1) % users;
            futures.add(pool.submit(() -> {
                try {
                    start.await();
                    long t = 0;
                    for (int i = 0; i < iterations; i++) {
                        long usd = ledger.userBalanceMinor(Ledger.userWallet(me, Currency.USD));
                        if (usd > 100) {
                            svc.convert(me, Money.ofMinor(Currency.USD, usd / 2), Currency.JPY, t++);
                            svc.transfer(me, peer, Money.ofMinor(Currency.USD, 1));
                        }
                        long jpy = ledger.userBalanceMinor(Ledger.userWallet(me, Currency.JPY));
                        if (jpy > 0) svc.convert(me, Money.ofMinor(Currency.JPY, jpy), Currency.KWD, t++);
                        long kwd = ledger.userBalanceMinor(Ledger.userWallet(me, Currency.KWD));
                        if (kwd > 0) svc.convert(me, Money.ofMinor(Currency.KWD, kwd), Currency.USD, t++);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
        }
        start.countDown();
        for (Future<?> f : futures) f.get();
        pool.shutdown();

        for (int u = 0; u < users; u++)
            for (Currency c : new Currency[]{Currency.USD, Currency.JPY, Currency.KWD})
                check(ledger.userBalanceMinor(Ledger.userWallet("u" + u, c)) >= 0,
                        "no negative balance: u" + u + " " + c);
        check(allTotalsZero(ledger), "ledger conserved under concurrency");
        check(ledger.balanceMinor(Ledger.roundingPl(Currency.USD)).signum() >= 0
                && ledger.balanceMinor(Ledger.roundingPl(Currency.JPY)).signum() >= 0
                && ledger.balanceMinor(Ledger.roundingPl(Currency.KWD)).signum() >= 0,
                "P&L accounts accumulated residuals, all >= 0");
    }

    // ---------- helpers ----------

    interface MathContext128 { MathContext MC = MathContext.DECIMAL128; }

    static FxEngine standardFx() {
        FxEngine fx = new FxEngine(Currency.USD);
        fx.putRate(new ExchangeRate(Currency.USD, Currency.JPY, new BigDecimal("149.85")));
        fx.putRate(new ExchangeRate(Currency.USD, Currency.KWD, new BigDecimal("0.3085")));
        fx.putRate(new ExchangeRate(Currency.USD, Currency.EUR, new BigDecimal("0.92")));
        fx.putRate(new ExchangeRate(Currency.USD, Currency.CNY, new BigDecimal("7.25")));
        return fx;
    }

    static AntiAbuseGuard permissiveGuard(FxEngine fx) {
        return new AntiAbuseGuard(fx, Currency.USD,
                Integer.MAX_VALUE, Integer.MAX_VALUE,
                BigDecimal.ZERO, new BigDecimal("1000000"));
    }

    static boolean allTotalsZero(Ledger ledger) {
        for (Map.Entry<String, BigDecimal> e : ledger.totalsByCurrency().entrySet())
            if (e.getValue().compareTo(BigDecimal.ZERO) != 0) return false;
        return true;
    }
}
