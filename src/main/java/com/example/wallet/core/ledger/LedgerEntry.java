package com.example.wallet.core.ledger;

/**
 * One debit or credit ledger line in a single currency.
 *
 * <p>Exactly one of debitMinor and creditMinor is positive. All amounts are
 * integer minor units.
 */
public record LedgerEntry(
        String accountId,
        String currency,
        long debitMinor,
        long creditMinor) {

    public LedgerEntry {
        if (accountId == null || accountId.isBlank()) {
            throw new IllegalArgumentException("accountId is required");
        }
        if (currency == null || currency.isBlank()) {
            throw new IllegalArgumentException("currency is required");
        }
        if (debitMinor < 0L || creditMinor < 0L) {
            throw new IllegalArgumentException("ledger amounts cannot be negative");
        }
        if (debitMinor == 0L && creditMinor == 0L) {
            throw new IllegalArgumentException("zero-value ledger lines are not posted");
        }
        if (debitMinor > 0L && creditMinor > 0L) {
            throw new IllegalArgumentException("a ledger line cannot be both debit and credit");
        }
    }

    public static LedgerEntry debit(String accountId, String currency, long amountMinor) {
        if (amountMinor <= 0L) {
            throw new IllegalArgumentException("debit amount must be positive");
        }
        return new LedgerEntry(accountId, currency, amountMinor, 0L);
    }

    public static LedgerEntry credit(String accountId, String currency, long amountMinor) {
        if (amountMinor <= 0L) {
            throw new IllegalArgumentException("credit amount must be positive");
        }
        return new LedgerEntry(accountId, currency, 0L, amountMinor);
    }
}
