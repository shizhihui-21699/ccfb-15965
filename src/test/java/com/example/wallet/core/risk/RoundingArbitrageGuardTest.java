package com.example.wallet.core.risk;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoundingArbitrageGuardTest {

    @Test
    void scriptedAlternatingMicroRoundTripsWithRoundingUpliftAreBlocked() {
        AtomicLong time = new AtomicLong(1_000_000L);
        RoundingArbitrageGuard guard = new RoundingArbitrageGuard(
                RoundingArbitrageGuard.Config.defaults(), time::get);

        int blockedAt = -1;
        for (int i = 0; i < 10_000; i++) {
            boolean usdToJpy = i % 2 == 0;
            String from = usdToJpy ? "USD" : "JPY";
            String to = usdToJpy ? "JPY" : "USD";

            RiskRequest request = RiskRequest.builder("script", from, to)
                    .amounts(1L, 1L, 1L)
                    .purpose(ExchangePurpose.EXCHANGE)
                    .build();

            RiskDecision decision = guard.evaluate(request);
            if (decision.blocked()) {
                blockedAt = i;
                assertTrue(decision.reasonCodes().contains("ROUNDING_ARBITRAGE_PATTERN"));
                break;
            }

            long eventTime = time.addAndGet(100L);
            guard.recordSuccess(new RiskEvent(
                    "script", eventTime, from, to, 1L, 1L, 1L,
                    ExchangePurpose.EXCHANGE, null, null));
        }

        assertTrue(blockedAt >= 0, "expected arbitrage burst to be blocked");
        assertTrue(blockedAt < 20, "should block after a small repeated pattern, blockedAt=" + blockedAt);
    }

    @Test
    void tenThousandVerifiedSmallTipsAreNotBlocked() {
        RoundingArbitrageGuard guard = new RoundingArbitrageGuard();

        for (int i = 0; i < 10_000; i++) {
            RiskRequest request = RiskRequest.builder("creator-fan", "USD", "EUR")
                    .amounts(100L, 91L, 0L)
                    .purpose(ExchangePurpose.TIP)
                    .verifiedBusinessContext(true)
                    .counterpartyId("creator-" + (i % 500))
                    .linkedReference("tip-" + i)
                    .build();

            RiskDecision decision = guard.evaluate(request);
            assertFalse(decision.blocked(), "tiny verified tip must not be blocked: " + decision.reasonCodes());
            guard.recordSuccess(new RiskEvent(
                    "creator-fan", System.currentTimeMillis(), "USD", "EUR",
                    100L, 91L, 0L, ExchangePurpose.TIP,
                    "creator-" + (i % 500), "tip-" + i));
        }
    }

    @Test
    void manyVerifiedRefundsAreNotBlocked() {
        RoundingArbitrageGuard guard = new RoundingArbitrageGuard();

        for (int i = 0; i < 10_000; i++) {
            RiskRequest request = RiskRequest.builder("merchant", "EUR", "USD")
                    .amounts(100L, 108L, 0L)
                    .purpose(ExchangePurpose.REFUND)
                    .verifiedBusinessContext(true)
                    .linkedReference("original-payment-" + i)
                    .build();

            assertFalse(guard.evaluate(request).blocked());
        }
    }

    @Test
    void smallOneWayTransfersAloneAreNotArbitrage() {
        RoundingArbitrageGuard guard = new RoundingArbitrageGuard();
        RiskRequest request = RiskRequest.builder("user", "USD", "CNY")
                .amounts(1L, 7L, 0L)
                .purpose(ExchangePurpose.TRANSFER)
                .build();

        RiskDecision decision = guard.evaluate(request);
        assertTrue(decision.allowed());
        assertFalse(decision.reasonCodes().contains("ROUNDING_ARBITRAGE_PATTERN"));
    }
}
