package com.example.wallet.core.money;

import com.example.wallet.core.error.WalletException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MoneyPrecisionTest {

    @Test
    void storesJpyWithZeroDecimals() {
        assertEquals(0, Currencies.JPY.decimalPlaces());
        Money yen = Money.ofMajor(Currencies.JPY, "12345");
        assertEquals(12_345L, yen.minorUnits());
        assertEquals("12345", yen.toMajorString());
    }

    @Test
    void storesKwdWithThreeDecimals() {
        assertEquals(3, Currencies.KWD.decimalPlaces());
        Money kwd = Money.ofMajor(Currencies.KWD, "12.345");
        assertEquals(12_345L, kwd.minorUnits());
        assertEquals("12.345", kwd.toMajorString());
    }

    @Test
    void storesUsdAsIntegerCents() {
        Money usd = Money.ofMajor(Currencies.USD, "12.34");
        assertEquals(1_234L, usd.minorUnits());
        assertEquals("12.34", usd.toMajorString());
    }

    @Test
    void rejectsDigitsBelowCurrencyMinimumUnit() {
        assertThrows(WalletException.InvalidAmount.class,
                () -> Money.ofMajor(Currencies.JPY, "1.5"));
        assertThrows(WalletException.InvalidAmount.class,
                () -> Money.ofMajor(Currencies.KWD, "1.2345"));
        assertThrows(WalletException.InvalidAmount.class,
                () -> Money.ofMajor(Currencies.USD, "1.239"));
    }

    @Test
    void arithmeticIsExactAndCurrencySafe() {
        Money a = Money.ofMinor(Currencies.KWD, 1_000);
        Money b = Money.ofMinor(Currencies.KWD, 234);
        assertEquals(1_234L, a.plus(b).minorUnits());
        assertEquals(766L, a.minus(b).minorUnits());
        assertThrows(WalletException.InvalidAmount.class,
                () -> a.plus(Money.ofMinor(Currencies.JPY, 1)));
    }

    @Test
    void unknownCurrencyIsNotSilentlyTreatedAsTwoDecimals() {
        assertThrows(WalletException.InvalidAmount.class, () -> Currencies.of("XYZ"));
    }
}
