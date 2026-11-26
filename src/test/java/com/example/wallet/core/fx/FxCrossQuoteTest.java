package com.example.wallet.core.fx;

import com.example.wallet.core.error.WalletException;
import com.example.wallet.core.money.Currencies;
import com.example.wallet.core.money.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FxCrossQuoteTest {

    private final Clock fixedClock = Clock.fixed(Instant.parse("2026-11-27T00:00:00Z"), ZoneOffset.UTC);

    private FxQuoteCalculator calculatorWithUsdVehicle() {
        FxRateBook book = new FxRateBook(Currencies.USD)
                .add(new FxRate(Currencies.JPY, Currencies.USD, "0.0067"))
                .add(new FxRate(Currencies.USD, Currencies.KWD, "0.307"));
        return new FxQuoteCalculator(book, fixedClock, Duration.ofSeconds(30));
    }

    @Test
    void crossRateCalculatesTotalBeforeFinalRounding() {
        FxQuoteCalculator calculator = calculatorWithUsdVehicle();

        ConversionQuote quote = calculator.fixedSource(
                Money.ofMinor(Currencies.JPY, 10_001L),
                Currencies.KWD,
                RoundingMode.FLOOR);

        // Exact value is 20,571.0569 KWD fils. Only the final total is rounded.
        assertEquals(20_571L, quote.targetCredit().minorUnits());
        assertEquals(0, quote.roundingAdjustment().minorUnits());
        assertEquals(0, quote.exactTargetMinor()
                .toBigDecimal(4, RoundingMode.UNNECESSARY)
                .compareTo(new BigDecimal("20571.0569")));
    }

    @Test
    void intermediateVehicleRoundingProducesDifferentAndExploitableResult() {
        // Old buggy flow: JPY -> USD, round USD to cents, then USD -> KWD.
        long usdCents = new BigDecimal("10001")
                .multiply(new BigDecimal("0.0067"))
                .setScale(2, RoundingMode.HALF_UP)
                .movePointRight(2)
                .longValueExact();
        assertEquals(6_701L, usdCents);

        long intermediateKwdFils = BigDecimal.valueOf(usdCents)
                .movePointLeft(2)
                .multiply(new BigDecimal("0.307"))
                .movePointRight(3)
                .setScale(0, RoundingMode.FLOOR)
                .longValueExact();

        ConversionQuote totalFirst = calculatorWithUsdVehicle().fixedSource(
                Money.ofMinor(Currencies.JPY, 10_001L),
                Currencies.KWD,
                RoundingMode.FLOOR);

        assertEquals(20_572L, intermediateKwdFils);
        assertEquals(20_571L, totalFirst.targetCredit().minorUnits());
        assertNotEquals(intermediateKwdFils, totalFirst.targetCredit().minorUnits());
    }

    @Test
    void directionalRoundingProtectsPayoutAndChargesConservatively() {
        FxRateBook book = new FxRateBook(Currencies.USD)
                .add(new FxRate(Currencies.USD, Currencies.JPY, "150.50"));
        FxQuoteCalculator calculator = new FxQuoteCalculator(book, fixedClock, Duration.ofSeconds(30));

        ConversionQuote safePayout = calculator.fixedSource(
                Money.ofMinor(Currencies.USD, 100L), Currencies.JPY);
        assertEquals(RoundingMode.FLOOR, safePayout.targetRounding());
        assertEquals(150L, safePayout.targetCredit().minorUnits());
        assertEquals(0L, safePayout.roundingAdjustment().minorUnits());

        ConversionQuote halfUpPayout = calculator.fixedSource(
                Money.ofMinor(Currencies.USD, 100L), Currencies.JPY, RoundingMode.HALF_UP);
        assertEquals(151L, halfUpPayout.targetCredit().minorUnits());
        assertEquals(1L, halfUpPayout.roundingAdjustment().minorUnits());

        ConversionQuote exactTargetCharge = calculator.fixedTarget(
                Money.ofMinor(Currencies.JPY, 151L), Currencies.USD);
        assertEquals(RoundingMode.CEILING, exactTargetCharge.sourceRounding());
        assertEquals(101L, exactTargetCharge.sourceDebit().minorUnits());
        assertEquals(1L, exactTargetCharge.roundingAdjustment().minorUnits());
    }

    @Test
    void floorRoundTripAcrossTenThousandAmountsNeverMintsMinorUnits() {
        FxRateBook book = new FxRateBook(Currencies.USD)
                .add(new FxRate(Currencies.USD, Currencies.JPY, "150.50"));
        FxQuoteCalculator calculator = new FxQuoteCalculator(book, fixedClock, Duration.ofSeconds(30));

        for (long usdCents = 1L; usdCents <= 10_000L; usdCents++) {
            ConversionQuote outbound = calculator.fixedSource(
                    Money.ofMinor(Currencies.USD, usdCents),
                    Currencies.JPY,
                    RoundingMode.FLOOR);
            long jpy = outbound.targetCredit().minorUnits();

            try {
                ConversionQuote roundTrip = calculator.fixedSource(
                        Money.ofMinor(Currencies.JPY, jpy),
                        Currencies.USD,
                        RoundingMode.FLOOR);
                long usdCentsReturned = roundTrip.targetCredit().minorUnits();
                long originalUsdCents = usdCents;
                assertTrue(
                        usdCentsReturned <= originalUsdCents,
                        () -> "round trip created " + (usdCentsReturned - originalUsdCents) + " cents");
            } catch (WalletException.InvalidAmount dustRejected) {
                // The JPY leg converts back to zero cents. The service rejects
                // it instead of creating a zero-value payout or phantom balance.
            }
        }
    }
}
