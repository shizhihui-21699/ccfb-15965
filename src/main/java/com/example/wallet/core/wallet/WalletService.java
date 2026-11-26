package com.example.wallet.core.wallet;

import com.example.wallet.core.ledger.Account;
import com.example.wallet.core.ledger.InMemoryLedger;
import com.example.wallet.core.ledger.Journal;
import com.example.wallet.core.ledger.LedgerEntry;
import com.example.wallet.core.ledger.PostingRequest;
import com.example.wallet.core.money.CurrencyInfo;
import com.example.wallet.core.money.Money;

import java.util.List;
import java.util.Objects;

/**
 * Basic wallet operations: account opening, test/library deposits, and
 * same-currency P2P transfers.
 */
public final class WalletService {

    private final InMemoryLedger ledger;

    public WalletService(InMemoryLedger ledger) {
        this.ledger = Objects.requireNonNull(ledger, "ledger");
    }

    public void openWallet(String userId, CurrencyInfo currency) {
        Objects.requireNonNull(userId, "userId");
        ledger.createAccount(Account.userWallet(AccountIds.userWallet(userId, currency), currency.code()));
    }

    public void ensureInternalAccounts(CurrencyInfo currency) {
        String code = currency.code();
        ledger.createAccount(Account.internal(AccountIds.fxClearing(code), code, com.example.wallet.core.ledger.AccountType.ASSET));
        ledger.createAccount(Account.internal(AccountIds.roundingPnl(code), code, com.example.wallet.core.ledger.AccountType.PNL));
        ledger.createAccount(Account.internal(AccountIds.depositVault(code), code, com.example.wallet.core.ledger.AccountType.ASSET));
    }

    /**
     * Credits a user balance. The offsetting deposit-vault account is an
     * internal account; in production this leg is the fiat/crypto custodian
     * asset account.
     */
    public Journal deposit(String idempotencyKey, String userId, Money amount, String reference) {
        ensureInternalAccounts(amount.currency());
        String wallet = AccountIds.userWallet(userId, amount.currency());
        List<LedgerEntry> entries = List.of(
                LedgerEntry.debit(AccountIds.depositVault(amount.currency()), amount.currency().code(), amount.minorUnits()),
                LedgerEntry.credit(wallet, amount.currency().code(), amount.minorUnits()));
        return ledger.post(new PostingRequest(idempotencyKey, reference, entries));
    }

    public Journal transfer(
            String idempotencyKey,
            String fromUserId,
            String toUserId,
            Money amount,
            String reference) {
        if (!amount.isPositive()) {
            throw new IllegalArgumentException("transfer amount must be positive");
        }
        String from = AccountIds.userWallet(fromUserId, amount.currency());
        String to = AccountIds.userWallet(toUserId, amount.currency());
        List<LedgerEntry> entries = List.of(
                LedgerEntry.debit(from, amount.currency().code(), amount.minorUnits()),
                LedgerEntry.credit(to, amount.currency().code(), amount.minorUnits()));
        return ledger.post(new PostingRequest(idempotencyKey, reference, entries));
    }

    public Money balance(String userId, CurrencyInfo currency) {
        var snapshot = ledger.account(AccountIds.userWallet(userId, currency));
        return Money.ofMinor(currency, snapshot.balanceMinor());
    }

    public InMemoryLedger ledger() {
        return ledger;
    }
}
