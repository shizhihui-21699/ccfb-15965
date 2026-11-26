package com.example.wallet.core.wallet;

import com.example.wallet.core.fx.FxQuoteCalculator;
import com.example.wallet.core.fx.FxRate;
import com.example.wallet.core.fx.FxRateBook;
import com.example.wallet.core.ledger.InMemoryLedger;
import com.example.wallet.core.ledger.LedgerEntry;
import com.example.wallet.core.money.Currencies;
import com.example.wallet.core.money.Money;
import com.example.wallet.core.risk.RiskGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoundingPnlAndBalanceTest {

    private InMemoryLedger ledger;
    private WalletService wallets;
    private WalletExchangeService exchanges;

    @BeforeEach
    void setUp() {
        ledger = new InMemoryLedger(Clock.fixed(Instant.parse("2026-11-27T00:00:00Z"), ZoneOffset.UTC));
        wallets = new WalletService(ledger);

        FxRateBook rates = new FxRateBook(Currencies.USD)
                .add(new FxRate(Currencies.USD, Currencies.JPY, "150.50"));
        FxQuoteCalculator quotes = new FxQuoteCalculator(
                rates, Clock.systemUTC(), Duration.ofSeconds(30));
        exchanges = new WalletExchangeService(ledger, quotes, RiskGuard.allowAll(), () -> 1_000L);

        wallets.openWallet("alice", Currencies.USD);
        wallets.openWallet("alice", Currencies.JPY);
        wallets.deposit("dep-usd", "alice", Money.ofMinor(Currencies.USD, 100_000L), "opening");
    }

    @Test
    void halfUpPayoutDifferenceIsPostedToRoundingLossAndJournalBalances() {
        ExchangeCommand command = ExchangeCommand
                .fixedSource("fx-half-up", "alice", Currencies.USD, Currencies.JPY, 100L)
                .payoutRounding(RoundingMode.HALF_UP)
                .build();

        ExchangeResult result = exchanges.exchange(command);

        assertEquals(151L, result.quote().targetCredit().minorUnits());
        assertEquals(1L, result.quote().roundingAdjustment().minorUnits());
        assertEquals(99_900L, wallets.balance("alice", Currencies.USD).minorUnits());
        assertEquals(151L, wallets.balance("alice", Currencies.JPY).minorUnits());

        var pnl = ledger.account(AccountIds.roundingPnl(Currencies.JPY));
        // PNL is credit-normal; a one-unit debit is a loss, hence -1.
        assertEquals(-1L, pnl.balanceMinor());

        boolean hasRoundingLeg = result.journal().entries().stream()
                .anyMatch(e -> e.accountId().equals(AccountIds.roundingPnl(Currencies.JPY))
                        && e.debitMinor() == 1L
                        && e.currency().equals("JPY"));
        assertTrue(hasRoundingLeg);

        var roundingTrace = exchanges.roundingAuditLog().records().get(0);
        assertEquals(1L, roundingTrace.postedAdjustmentMinor());
        assertEquals("1/2", roundingTrace.exactResidualMinor());

        InMemoryLedger.AuditReport audit = ledger.audit();
        assertEquals(audit.debitTotalsMinor().get("JPY"), audit.creditTotalsMinor().get("JPY"));
        assertEquals(audit.debitTotalsMinor().get("USD"), audit.creditTotalsMinor().get("USD"));
    }

    @Test
    void safeFloorPayoutCreatesNoRoundingUplift() {
        ExchangeCommand command = ExchangeCommand
                .fixedSource("fx-floor", "alice", Currencies.USD, Currencies.JPY, 100L)
                .build();

        ExchangeResult result = exchanges.exchange(command);

        assertEquals(150L, result.quote().targetCredit().minorUnits());
        assertEquals(0L, result.quote().roundingAdjustment().minorUnits());
        assertEquals(150L, wallets.balance("alice", Currencies.JPY).minorUnits());
        assertEquals(0L, ledger.account(AccountIds.roundingPnl(Currencies.JPY)).balanceMinor());
        assertTrue(result.journal().entries().stream()
                .noneMatch(e -> e.accountId().startsWith("pnl:rounding:") && isNonZero(e)));
        ledger.audit();
    }

    @Test
    void fixedTargetCeilingPostsExtraChargeAsRoundingGain() {
        ExchangeCommand command = ExchangeCommand
                .fixedTarget("fx-target", "alice", Currencies.USD, Currencies.JPY, 151L)
                .build();

        ExchangeResult result = exchanges.exchange(command);

        assertEquals(101L, result.quote().sourceDebit().minorUnits());
        assertEquals(1L, result.quote().roundingAdjustment().minorUnits());
        assertEquals(99_899L, wallets.balance("alice", Currencies.USD).minorUnits());
        assertEquals(151L, wallets.balance("alice", Currencies.JPY).minorUnits());
        assertEquals(1L, ledger.account(AccountIds.roundingPnl(Currencies.USD)).balanceMinor());

        boolean hasGainLeg = result.journal().entries().stream()
                .anyMatch(e -> e.accountId().equals(AccountIds.roundingPnl(Currencies.USD))
                        && e.creditMinor() == 1L);
        assertTrue(hasGainLeg);
        ledger.audit();
    }

    private static boolean isNonZero(LedgerEntry entry) {
        return entry.debitMinor() > 0 || entry.creditMinor() > 0;
    }
}
