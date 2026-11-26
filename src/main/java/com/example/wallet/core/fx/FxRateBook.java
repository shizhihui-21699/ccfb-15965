package com.example.wallet.core.fx;

import com.example.wallet.core.error.WalletException;
import com.example.wallet.core.money.CurrencyInfo;
import com.example.wallet.core.util.Rational;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe snapshot-like rate book. Direct and inverse quotes are used
 * before deriving a cross rate through the configured vehicle currency.
 */
public final class FxRateBook {

    private record RateKey(String base, String quote) {
    }

    private final Map<RateKey, FxRate> directRates = new ConcurrentHashMap<>();
    private final CurrencyInfo vehicleCurrency;

    public FxRateBook() {
        this(null);
    }

    public FxRateBook(CurrencyInfo vehicleCurrency) {
        this.vehicleCurrency = vehicleCurrency;
    }

    public FxRateBook add(FxRate rate) {
        directRates.put(new RateKey(rate.base().code(), rate.quote().code()), rate);
        return this;
    }

    public Optional<FxRate> findDirect(String baseCode, String quoteCode) {
        return Optional.ofNullable(directRates.get(new RateKey(baseCode, quoteCode)));
    }

    public Rational exchangeRate(CurrencyInfo from, CurrencyInfo to) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (from.equals(to)) {
            return Rational.ONE;
        }

        Rational direct = directOrInverse(from.code(), to.code());
        if (direct != null) {
            return direct;
        }

        if (vehicleCurrency == null) {
            throw new WalletException.FxRateUnavailable(
                    "No direct rate " + from.code() + "->" + to.code()
                            + " and no vehicle currency configured");
        }

        Rational toVehicle = directOrInverse(from.code(), vehicleCurrency.code());
        Rational fromVehicleToTarget = directOrInverse(vehicleCurrency.code(), to.code());
        if (toVehicle == null || fromVehicleToTarget == null) {
            throw new WalletException.FxRateUnavailable(
                    "No cross rate for " + from.code() + "->" + to.code()
                            + " through " + vehicleCurrency.code());
        }

        // Compose the full exact rate. Do not round an intermediate vehicle
        // amount or an intermediate cross rate.
        return toVehicle.multiply(fromVehicleToTarget);
    }

    private Rational directOrInverse(String from, String to) {
        if (from.equals(to)) {
            return Rational.ONE;
        }
        FxRate direct = directRates.get(new RateKey(from, to));
        if (direct != null) {
            return direct.rational();
        }
        FxRate inverse = directRates.get(new RateKey(to, from));
        if (inverse != null) {
            return inverse.rational().inverse();
        }
        return null;
    }
}
