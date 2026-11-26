package com.example.wallet.core.money;

import com.example.wallet.core.error.WalletException;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Locale;
import java.util.Objects;

/**
 * ISO-4217-style currency precision.
 *
 * <p>The number of decimal places is deliberate metadata: it must never be
 * inferred from the currency code or from platform locale. JPY has zero
 * decimal places while KWD has three.
 *
 * @param code          three-letter currency code
 * @param decimalPlaces number of minor units in one major unit
 */
public record CurrencyInfo(String code, int decimalPlaces) {

    public CurrencyInfo {
        Objects.requireNonNull(code, "code");
        code = code.trim().toUpperCase(Locale.ROOT);
        if (!code.matches("^[A-Z]{3}$")) {
            throw new WalletException.InvalidAmount("Invalid currency code: " + code);
        }
        if (decimalPlaces < 0 || decimalPlaces > 18) {
            throw new WalletException.InvalidAmount(
                    "decimalPlaces must be between 0 and 18 for " + code);
        }
    }

    /** Number of minor units in one major unit, for example 100 for USD. */
    public long minorFactor() {
        return BigInteger.TEN.pow(decimalPlaces).longValueExact();
    }

    public BigDecimal minorToMajor(long minorUnits) {
        return BigDecimal.valueOf(minorUnits).movePointLeft(decimalPlaces);
    }
}
