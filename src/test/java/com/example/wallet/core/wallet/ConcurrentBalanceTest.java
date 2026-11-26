package com.example.wallet.core.wallet;

import com.example.wallet.core.error.WalletException;
import com.example.wallet.core.fx.FxQuoteCalculator;
import com.example.wallet.core.fx.FxRate;
import com.example.wallet.core.fx.FxRateBook;
import com.example.wallet.core.ledger.InMemoryLedger;
import com.example.wallet.core.money.Currencies;
import com.example.wallet.core.money.Money;
import com.example.wallet.core.risk.RiskGuard;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConcurrentBalanceTest {

    @Test
    void onlyAvailableBalanceCanBeSpentUnderConcurrentTransfers() throws Exception {
        InMemoryLedger ledger = new InMemoryLedger();
        WalletService wallets = new WalletService(ledger);
        wallets.openWallet("alice", Currencies.USD);
        wallets.openWallet("bob", Currencies.USD);
        wallets.deposit("dep", "alice", Money.ofMinor(Currencies.USD, 100L), "fund");

        int taskCount = 200;
        ExecutorService pool = Executors.newFixedThreadPool(32);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < taskCount; i++) {
                int sequence = i;
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        wallets.transfer(
                                "transfer-" + sequence,
                                "alice",
                                "bob",
                                Money.ofMinor(Currencies.USD, 1L),
                                "tiny transfer");
                        return true;
                    } catch (WalletException.InsufficientFunds expected) {
                        return false;
                    }
                }));
            }

            start.countDown();
            int success = 0;
            int rejected = 0;
            for (Future<Boolean> future : futures) {
                if (future.get(10, TimeUnit.SECONDS)) {
                    success++;
                } else {
                    rejected++;
                }
            }

            assertEquals(100, success);
            assertEquals(100, rejected);
            assertEquals(0L, wallets.balance("alice", Currencies.USD).minorUnits());
            assertEquals(100L, wallets.balance("bob", Currencies.USD).minorUnits());
            ledger.audit();
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void concurrentRetriesWithOneIdempotencyKeyPostOnce() throws Exception {
        InMemoryLedger ledger = new InMemoryLedger();
        WalletService wallets = new WalletService(ledger);
        wallets.openWallet("alice", Currencies.USD);
        wallets.openWallet("bob", Currencies.USD);
        wallets.deposit("dep", "alice", Money.ofMinor(Currencies.USD, 100L), "fund");

        int concurrency = 32;
        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < concurrency; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return wallets.transfer(
                                    "same-idempotency-key",
                                    "alice",
                                    "bob",
                                    Money.ofMinor(Currencies.USD, 10L),
                                    "retry")
                            .journalId();
                }));
            }

            start.countDown();
            List<String> journalIds = new ArrayList<>();
            for (Future<String> future : futures) {
                journalIds.add(future.get(10, TimeUnit.SECONDS));
            }

            assertEquals(1L, journalIds.stream().distinct().count());
            assertEquals(90L, wallets.balance("alice", Currencies.USD).minorUnits());
            assertEquals(10L, wallets.balance("bob", Currencies.USD).minorUnits());
            ledger.audit();
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void concurrentFxTradesPreserveBalancesAndLedgerIdentity() throws Exception {
        InMemoryLedger ledger = new InMemoryLedger();
        WalletService wallets = new WalletService(ledger);
        wallets.openWallet("alice", Currencies.USD);
        wallets.openWallet("alice", Currencies.JPY);
        wallets.deposit("dep", "alice", Money.ofMinor(Currencies.USD, 1_000_000L), "fund");

        FxRateBook rates = new FxRateBook(Currencies.USD)
                .add(new FxRate(Currencies.USD, Currencies.JPY, "150.50"));
        FxQuoteCalculator quotes = new FxQuoteCalculator(rates, java.time.Clock.systemUTC(), Duration.ofSeconds(30));
        WalletExchangeService exchanges = new WalletExchangeService(
                ledger, quotes, RiskGuard.allowAll(), () -> 0L);

        int trades = 100;
        ExecutorService pool = Executors.newFixedThreadPool(16);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < trades; i++) {
                int sequence = i;
                futures.add(pool.submit(() -> {
                    start.await();
                    exchanges.exchange(ExchangeCommand.fixedSource(
                                    "fx-" + sequence,
                                    "alice",
                                    Currencies.USD,
                                    Currencies.JPY,
                                    100L)
                            .build());
                    return null;
                }));
            }

            start.countDown();
            for (Future<?> future : futures) {
                future.get(10, TimeUnit.SECONDS);
            }

            assertEquals(990_000L, wallets.balance("alice", Currencies.USD).minorUnits());
            // Safe FLOOR rounding of 150.50 exact JPY per $1 yields 150 each.
            assertEquals(15_000L, wallets.balance("alice", Currencies.JPY).minorUnits());
            ledger.audit();
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }
}
