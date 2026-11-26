package com.example.wallet.core.ledger;

import java.util.concurrent.locks.ReentrantLock;

/**
 * A ledger account.
 *
 * <p>{@code balanceMinor} is expressed in the account currency's minimum unit
 * and is positive in the account type's normal direction. For example, a user
 * LIABILITY account with a balance of 123 USD represents $1.23 owed to the
 * user.
 *
 * <p>All balance mutations happen while holding {@link #lock}. The in-memory
 * lock models a database row lock / conditional optimistic update in a real
 * deployment.
 */
public final class Account {

    public record Snapshot(
            String id,
            String currency,
            AccountType type,
            long balanceMinor,
            long version,
            boolean negativeBalanceAllowed) {
    }

    private final String id;
    private final String currency;
    private final AccountType type;
    private final boolean negativeBalanceAllowed;
    private final ReentrantLock lock = new ReentrantLock();

    private long balanceMinor;
    private long version;

    public Account(String id, String currency, AccountType type, boolean negativeBalanceAllowed) {
        this(id, currency, type, negativeBalanceAllowed, 0L, 0L);
    }

    public Account(
            String id,
            String currency,
            AccountType type,
            boolean negativeBalanceAllowed,
            long initialBalanceMinor,
            long version) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("account id is required");
        }
        if (currency == null || currency.isBlank()) {
            throw new IllegalArgumentException("currency is required");
        }
        this.id = id;
        this.currency = currency;
        this.type = java.util.Objects.requireNonNull(type, "type");
        this.negativeBalanceAllowed = negativeBalanceAllowed;
        this.balanceMinor = initialBalanceMinor;
        this.version = version;
    }

    public static Account userWallet(String id, String currency) {
        return new Account(id, currency, AccountType.LIABILITY, false);
    }

    public static Account internal(String id, String currency, AccountType type) {
        return new Account(id, currency, type, true);
    }

    public String id() {
        return id;
    }

    public String currency() {
        return currency;
    }

    public AccountType type() {
        return type;
    }

    public boolean negativeBalanceAllowed() {
        return negativeBalanceAllowed;
    }

    void lock() {
        lock.lock();
    }

    void unlock() {
        lock.unlock();
    }

    long balanceUnderLock() {
        return balanceMinor;
    }

    long versionUnderLock() {
        return version;
    }

    void storeBalanceUnderLock(long newBalance) {
        this.balanceMinor = newBalance;
        this.version = Math.incrementExact(version);
    }

    public Snapshot snapshot() {
        lock.lock();
        try {
            return new Snapshot(
                    id,
                    currency,
                    type,
                    balanceMinor,
                    version,
                    negativeBalanceAllowed);
        } finally {
            lock.unlock();
        }
    }
}
