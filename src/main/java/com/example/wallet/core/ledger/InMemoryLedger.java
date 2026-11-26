package com.example.wallet.core.ledger;

import com.example.wallet.core.error.WalletException;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/**
 * In-memory double-entry ledger with per-account locks, deterministic lock
 * ordering, idempotency keys, and strict non-negative balance checks.
 *
 * <p>A production JDBC port should preserve the same transaction boundary:
 * insert the idempotency row, lock account rows in sorted order
 * ({@code SELECT ... FOR UPDATE}) or use a conditional versioned update,
 * verify balances, insert journal/entry rows, and commit atomically.
 */
public final class InMemoryLedger implements Ledger {

    private record CompletedPosting(Journal journal, String fingerprint) {
    }

    public record AuditReport(int journalCount, int accountCount, Map<String, Long> debitTotalsMinor,
                              Map<String, Long> creditTotalsMinor) {
    }

    private final Map<String, Account> accounts = new ConcurrentHashMap<>();
    private final Map<String, CompletedPosting> completed = new ConcurrentHashMap<>();
    private final Map<String, ReentrantLock> idempotencyLocks = new ConcurrentHashMap<>();
    private final AtomicLong journalSequence = new AtomicLong();
    private final Clock clock;

    public InMemoryLedger() {
        this(Clock.systemUTC());
    }

    public InMemoryLedger(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public void createAccount(Account account) {
        Objects.requireNonNull(account, "account");
        Account existing = accounts.putIfAbsent(account.id(), account);
        if (existing != null && !sameAccountDefinition(existing, account)) {
            throw new WalletException.AccountConflict(
                    "Account id " + account.id() + " already exists with a different definition");
        }
    }

    @Override
    public Journal post(PostingRequest request) {
        return postWithOutcome(request).journal();
    }

    @Override
    public PostOutcome postWithOutcome(PostingRequest request) {
        Objects.requireNonNull(request, "request");
        String fingerprint = request.fingerprint();
        ReentrantLock keyLock = idempotencyLocks.computeIfAbsent(
                request.idempotencyKey(), ignored -> new ReentrantLock());

        keyLock.lock();
        try {
            CompletedPosting previous = completed.get(request.idempotencyKey());
            if (previous != null) {
                if (!previous.fingerprint().equals(fingerprint)) {
                    throw new WalletException.IdempotencyConflict(
                            "Idempotency key " + request.idempotencyKey()
                                    + " was reused with a different posting");
                }
                return new PostOutcome(previous.journal(), false);
            }

            assertBalanced(request.entries());
            List<Account> lockedAccounts = lockAccountsSorted(request.entries());
            try {
                Map<String, Long> balanceDeltas = calculateDeltas(request.entries());
                Map<String, Long> nextBalances = new HashMap<>();

                // Check every affected account before changing any balance.
                for (Account account : lockedAccounts) {
                    long delta = balanceDeltas.getOrDefault(account.id(), 0L);
                    long current = account.balanceUnderLock();
                    long next = Math.addExact(current, delta);
                    if (!account.negativeBalanceAllowed() && next < 0L) {
                        throw new WalletException.InsufficientFunds(
                                "Insufficient funds on " + account.id()
                                        + ": current=" + current
                                        + ", requiredChange=" + delta
                                        + ", resulting=" + next);
                    }
                    nextBalances.put(account.id(), next);
                }

                for (Account account : lockedAccounts) {
                    account.storeBalanceUnderLock(nextBalances.get(account.id()));
                }

                String journalId = "J-" + journalSequence.incrementAndGet();
                Journal journal = new Journal(
                        journalId,
                        request.idempotencyKey(),
                        request.reference(),
                        request.entries(),
                        clock.instant());
                completed.put(request.idempotencyKey(), new CompletedPosting(journal, fingerprint));
                return new PostOutcome(journal, true);
            } finally {
                unlockReverse(lockedAccounts);
            }
        } finally {
            keyLock.unlock();
        }
    }

    @Override
    public Optional<Journal> findByIdempotencyKey(String idempotencyKey) {
        return Optional.ofNullable(completed.get(idempotencyKey)).map(CompletedPosting::journal);
    }

    @Override
    public Account.Snapshot account(String accountId) {
        Account account = accounts.get(accountId);
        if (account == null) {
            throw new WalletException.AccountNotFound("Account not found: " + accountId);
        }
        return account.snapshot();
    }

    public Account accountForService(String accountId) {
        Account account = accounts.get(accountId);
        if (account == null) {
            throw new WalletException.AccountNotFound("Account not found: " + accountId);
        }
        return account;
    }

    /** Verifies all journals and reconstructs every account balance. */
    public AuditReport audit() {
        Map<String, Long> debitTotals = new TreeMap<>();
        Map<String, Long> creditTotals = new TreeMap<>();
        Map<String, Long> reconstructedBalances = new HashMap<>();

        for (CompletedPosting posting : completed.values()) {
            Journal journal = posting.journal();
            assertBalanced(journal.entries());
            accumulateTotals(journal.entries(), debitTotals, creditTotals);

            for (LedgerEntry entry : journal.entries()) {
                Account account = accounts.get(entry.accountId());
                if (account == null) {
                    throw new WalletException.AccountNotFound(
                            "Journal references missing account " + entry.accountId());
                }
                long delta = signedBalanceDelta(account.type(), entry);
                reconstructedBalances.merge(account.id(), delta, Math::addExact);
            }
        }

        for (Account account : accounts.values()) {
            long expected = reconstructedBalances.getOrDefault(account.id(), 0L);
            long actual = account.snapshot().balanceMinor();
            if (expected != actual) {
                throw new IllegalStateException(
                        "Ledger audit failed for " + account.id()
                                + ": reconstructed=" + expected + ", stored=" + actual);
            }
        }

        return new AuditReport(
                completed.size(),
                accounts.size(),
                Map.copyOf(debitTotals),
                Map.copyOf(creditTotals));
    }

    public static void assertBalanced(List<LedgerEntry> entries) {
        if (entries == null || entries.size() < 2) {
            throw new WalletException.UnbalancedJournal("A journal needs at least two entries");
        }

        Map<String, long[]> totals = new TreeMap<>();
        for (LedgerEntry entry : entries) {
            long[] currencyTotals = totals.computeIfAbsent(entry.currency(), ignored -> new long[2]);
            currencyTotals[0] = Math.addExact(currencyTotals[0], entry.debitMinor());
            currencyTotals[1] = Math.addExact(currencyTotals[1], entry.creditMinor());
        }

        for (Map.Entry<String, long[]> currencyTotal : totals.entrySet()) {
            long debit = currencyTotal.getValue()[0];
            long credit = currencyTotal.getValue()[1];
            if (debit != credit) {
                throw new WalletException.UnbalancedJournal(
                        "Currency " + currencyTotal.getKey()
                                + " is not balanced: debit=" + debit + ", credit=" + credit);
            }
        }
    }

    private List<Account> lockAccountsSorted(List<LedgerEntry> entries) {
        List<String> accountIds = entries.stream()
                .map(LedgerEntry::accountId)
                .distinct()
                .sorted()
                .toList();

        List<Account> locked = new ArrayList<>(accountIds.size());
        try {
            for (String accountId : accountIds) {
                Account account = accounts.get(accountId);
                if (account == null) {
                    throw new WalletException.AccountNotFound("Account not found: " + accountId);
                }
                account.lock();
                locked.add(account);
            }
            return locked;
        } catch (RuntimeException e) {
            unlockReverse(locked);
            throw e;
        }
    }

    private Map<String, Long> calculateDeltas(List<LedgerEntry> entries) {
        Map<String, Long> deltas = new HashMap<>();
        for (LedgerEntry entry : entries) {
            Account account = accounts.get(entry.accountId());
            if (account == null) {
                throw new WalletException.AccountNotFound("Account not found: " + entry.accountId());
            }
            if (!account.currency().equals(entry.currency())) {
                throw new WalletException.UnbalancedJournal(
                        "Entry currency " + entry.currency()
                                + " does not match account " + account.id()
                                + " currency " + account.currency());
            }
            long delta = signedBalanceDelta(account.type(), entry);
            deltas.merge(account.id(), delta, Math::addExact);
        }
        return deltas;
    }

    private static long signedBalanceDelta(AccountType type, LedgerEntry entry) {
        if (type.normalSide() == NormalSide.DEBIT) {
            return Math.subtractExact(entry.debitMinor(), entry.creditMinor());
        }
        return Math.subtractExact(entry.creditMinor(), entry.debitMinor());
    }

    private static void accumulateTotals(
            List<LedgerEntry> entries,
            Map<String, Long> debitTotals,
            Map<String, Long> creditTotals) {
        for (LedgerEntry entry : entries) {
            debitTotals.merge(entry.currency(), entry.debitMinor(), Math::addExact);
            creditTotals.merge(entry.currency(), entry.creditMinor(), Math::addExact);
        }
    }

    private static void unlockReverse(List<Account> lockedAccounts) {
        for (int i = lockedAccounts.size() - 1; i >= 0; i--) {
            lockedAccounts.get(i).unlock();
        }
    }

    private static boolean sameAccountDefinition(Account a, Account b) {
        return a.currency().equals(b.currency())
                && a.type() == b.type()
                && a.negativeBalanceAllowed() == b.negativeBalanceAllowed();
    }
}
