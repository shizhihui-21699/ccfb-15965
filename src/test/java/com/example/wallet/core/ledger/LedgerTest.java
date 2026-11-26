package com.example.wallet.core.ledger;

import com.example.wallet.core.error.WalletException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LedgerTest {

    @Test
    void rejectsJournalWhereDebitsDoNotEqualCreditsPerCurrency() {
        InMemoryLedger ledger = new InMemoryLedger();
        ledger.createAccount(Account.userWallet("wallet:a:USD", "USD"));
        ledger.createAccount(Account.internal("clearing:USD", "USD", AccountType.ASSET));

        PostingRequest bad = new PostingRequest(
                "bad-1",
                "unbalanced",
                List.of(
                        LedgerEntry.debit("wallet:a:USD", "USD", 100),
                        LedgerEntry.credit("clearing:USD", "USD", 99)));

        assertThrows(WalletException.UnbalancedJournal.class, () -> ledger.post(bad));
    }

    @Test
    void sameIdempotencyKeyWithDifferentPostingIsRejected() {
        InMemoryLedger ledger = new InMemoryLedger();
        ledger.createAccount(Account.internal("a", "USD", AccountType.ASSET));
        ledger.createAccount(Account.internal("b", "USD", AccountType.ASSET));

        PostingRequest first = new PostingRequest(
                "key",
                "first",
                List.of(
                        LedgerEntry.debit("a", "USD", 10),
                        LedgerEntry.credit("b", "USD", 10)));
        ledger.post(first);

        PostingRequest conflict = new PostingRequest(
                "key",
                "different",
                List.of(
                        LedgerEntry.debit("a", "USD", 11),
                        LedgerEntry.credit("b", "USD", 11)));

        assertThrows(WalletException.IdempotencyConflict.class, () -> ledger.post(conflict));
        assertEquals(10L, ledger.account("a").balanceMinor());
        assertEquals(-10L, ledger.account("b").balanceMinor());
    }

    @Test
    void rejectsNegativeUserBalance() {
        InMemoryLedger ledger = new InMemoryLedger();
        ledger.createAccount(Account.userWallet("a", "USD"));
        ledger.createAccount(Account.internal("vault", "USD", AccountType.ASSET));

        PostingRequest overdraw = new PostingRequest(
                "overdraw",
                null,
                List.of(
                        LedgerEntry.debit("a", "USD", 1),
                        LedgerEntry.credit("vault", "USD", 1)));

        assertThrows(WalletException.InsufficientFunds.class, () -> ledger.post(overdraw));
    }
}
