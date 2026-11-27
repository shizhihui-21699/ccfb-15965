package com.wallet.fx;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 复式记账核心。
 *
 * 账户分三类:
 *   USER        用户钱包,余额必须是整数最小单位,且不允许透支;
 *   SETTLEMENT  平台清算户(内部户),允许亚最小单位小数和负余额(平台提供流动性);
 *   ROUNDING_PL 舍入损益专户(内部户),承接每一笔换汇的舍入差额。
 *
 * 恒等式:每一张凭证(journal)按币种分组,借贷之和必须精确为 0
 * (BigDecimal 精确比较,不是近似)。凭证不过校验就拒绝入账。
 *
 * 并发:按账户分条带锁(striped lock),一张凭证涉及的所有账户
 * 按账户名排序后依次加锁(全局一致的加锁顺序,杜绝死锁),
 * 余额校验与扣减在同一把锁内原子完成——高并发下不会出现
 * "校验通过但扣款时余额已不足"的 TOCTOU 竞争。
 */
public final class Ledger {

    public enum AccountType { USER, SETTLEMENT, ROUNDING_PL }

    /** 账户余额以"最小单位"计;内部户允许小数(亚最小单位),用户户必须整数。 */
    private static final class Account {
        final String name;
        final Currency currency;
        final AccountType type;
        BigDecimal balanceMinor = BigDecimal.ZERO;

        Account(String name, Currency currency, AccountType type) {
            this.name = name;
            this.currency = currency;
            this.type = type;
        }
    }

    /** 一条分录:amountMinor > 0 为贷记(增加余额),< 0 为借记(减少余额)。 */
    public record Entry(String account, BigDecimal amountMinor) {}

    private final Map<String, Account> accounts = new ConcurrentHashMap<>();
    private final ReentrantLock[] stripes = new ReentrantLock[64];

    public Ledger() {
        for (int i = 0; i < stripes.length; i++) stripes[i] = new ReentrantLock();
    }

    private int stripeIndex(String account) {
        return (account.hashCode() & 0x7fffffff) % stripes.length;
    }

    public void createAccount(String name, Currency currency, AccountType type) {
        accounts.putIfAbsent(name, new Account(name, currency, type));
    }

    public static String userWallet(String userId, Currency c) { return "user:" + userId + ":" + c.code(); }
    public static String settlement(Currency c) { return "house:settlement:" + c.code(); }
    public static String roundingPl(Currency c) { return "house:rounding-pl:" + c.code(); }

    /** 用户户余额(整数最小单位)。 */
    public long userBalanceMinor(String account) {
        Account a = mustGet(account);
        if (a.type != AccountType.USER) throw new IllegalArgumentException("not a user account");
        return a.balanceMinor.longValueExact();
    }

    /** 任意账户余额(最小单位,内部户可能带小数)。 */
    public BigDecimal balanceMinor(String account) {
        return mustGet(account).balanceMinor;
    }

    private Account mustGet(String name) {
        Account a = accounts.get(name);
        if (a == null) throw new IllegalArgumentException("unknown account: " + name);
        return a;
    }

    /**
     * 入账一张凭证。先校验借贷恒等,再在锁内原子完成余额校验与过账;
     * 任何一步失败都不产生任何副作用。
     */
    public void post(List<Entry> entries) {
        validate(entries);

        // 收集涉及的锁,按条带下标排序去重后依次加锁。
        // 注意:必须按"条带"而不是"账户名"排序——不同账户名可能映射到
        // 不同条带,按账户名排序时两张凭证的条带获取顺序可能相反,造成死锁。
        List<ReentrantLock> locks = entries.stream()
                .map(Entry::account)
                .map(this::stripeIndex)
                .distinct()
                .sorted()
                .map(i -> stripes[i])
                .toList();

        locks.forEach(ReentrantLock::lock);
        try {
            // 锁内重新做用户户校验:整数最小单位 + 不得透支
            for (Entry e : entries) {
                Account a = mustGet(e.account());
                BigDecimal next = a.balanceMinor.add(e.amountMinor());
                if (a.type == AccountType.USER) {
                    if (next.stripTrailingZeros().scale() > 0)
                        throw new IllegalStateException("user account must stay integral minor units: " + a.name);
                    if (next.signum() < 0)
                        throw new IllegalStateException("insufficient funds: " + a.name
                                + " balance=" + a.balanceMinor + " delta=" + e.amountMinor());
                }
            }
            for (Entry e : entries) {
                Account a = mustGet(e.account());
                a.balanceMinor = a.balanceMinor.add(e.amountMinor());
            }
        } finally {
            for (int i = locks.size() - 1; i >= 0; i--) locks.get(i).unlock();
        }
    }

    /** 借贷恒等校验:按币种分组,每组分录之和必须精确为 0。 */
    private void validate(List<Entry> entries) {
        if (entries.isEmpty()) throw new IllegalArgumentException("empty journal");
        Map<String, BigDecimal> sumByCurrency = new TreeMap<>();
        for (Entry e : entries) {
            Account a = mustGet(e.account());
            sumByCurrency.merge(a.currency.code(), e.amountMinor(), BigDecimal::add);
        }
        for (var en : sumByCurrency.entrySet()) {
            if (en.getValue().compareTo(BigDecimal.ZERO) != 0)
                throw new IllegalStateException(
                        "journal not balanced in " + en.getKey() + ": sum=" + en.getValue().toPlainString());
        }
    }

    /** 全局守恒检查(供审计/测试):按币种汇总所有账户余额。 */
    public Map<String, BigDecimal> totalsByCurrency() {
        Map<String, BigDecimal> totals = new TreeMap<>();
        for (Account a : accounts.values())
            totals.merge(a.currency.code(), a.balanceMinor, BigDecimal::add);
        return totals;
    }

    /** 导出账户快照(供审计)。 */
    public Map<String, BigDecimal> snapshot() {
        Map<String, BigDecimal> snap = new TreeMap<>();
        accounts.forEach((name, a) -> snap.put(name, a.balanceMinor));
        return snap;
    }
}
