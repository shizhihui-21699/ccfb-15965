package com.example.wallet.core.money;

import com.example.wallet.core.error.WalletException;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Built-in currency precision table.
 *
 * <p>An unknown currency is rejected rather than silently treated as two
 * decimal places. Business teams can register additional currencies.
 */
public final class Currencies {

    public static final CurrencyInfo USD = new CurrencyInfo("USD", 2);
    public static final CurrencyInfo EUR = new CurrencyInfo("EUR", 2);
    public static final CurrencyInfo GBP = new CurrencyInfo("GBP", 2);
    public static final CurrencyInfo CNY = new CurrencyInfo("CNY", 2);
    public static final CurrencyInfo HKD = new CurrencyInfo("HKD", 2);
    public static final CurrencyInfo MOP = new CurrencyInfo("MOP", 2);
    public static final CurrencyInfo TWD = new CurrencyInfo("TWD", 2);
    public static final CurrencyInfo SGD = new CurrencyInfo("SGD", 2);
    public static final CurrencyInfo MYR = new CurrencyInfo("MYR", 2);
    public static final CurrencyInfo THB = new CurrencyInfo("THB", 2);
    public static final CurrencyInfo IDR = new CurrencyInfo("IDR", 2);
    public static final CurrencyInfo PHP = new CurrencyInfo("PHP", 2);
    public static final CurrencyInfo VND = new CurrencyInfo("VND", 0);

    public static final CurrencyInfo JPY = new CurrencyInfo("JPY", 0);
    public static final CurrencyInfo KRW = new CurrencyInfo("KRW", 0);
    public static final CurrencyInfo ISK = new CurrencyInfo("ISK", 0);
    public static final CurrencyInfo CLP = new CurrencyInfo("CLP", 0);

    public static final CurrencyInfo KWD = new CurrencyInfo("KWD", 3);
    public static final CurrencyInfo BHD = new CurrencyInfo("BHD", 3);
    public static final CurrencyInfo OMR = new CurrencyInfo("OMR", 3);
    public static final CurrencyInfo JOD = new CurrencyInfo("JOD", 3);
    public static final CurrencyInfo IQD = new CurrencyInfo("IQD", 3);
    public static final CurrencyInfo LYD = new CurrencyInfo("LYD", 3);
    public static final CurrencyInfo TND = new CurrencyInfo("TND", 3);

    public static final CurrencyInfo AED = new CurrencyInfo("AED", 2);
    public static final CurrencyInfo SAR = new CurrencyInfo("SAR", 2);
    public static final CurrencyInfo QAR = new CurrencyInfo("QAR", 2);
    public static final CurrencyInfo EGP = new CurrencyInfo("EGP", 2);
    public static final CurrencyInfo TRY = new CurrencyInfo("TRY", 2);
    public static final CurrencyInfo ILS = new CurrencyInfo("ILS", 2);

    public static final CurrencyInfo INR = new CurrencyInfo("INR", 2);
    public static final CurrencyInfo PKR = new CurrencyInfo("PKR", 2);
    public static final CurrencyInfo BDT = new CurrencyInfo("BDT", 2);
    public static final CurrencyInfo LKR = new CurrencyInfo("LKR", 2);

    public static final CurrencyInfo AUD = new CurrencyInfo("AUD", 2);
    public static final CurrencyInfo NZD = new CurrencyInfo("NZD", 2);
    public static final CurrencyInfo CAD = new CurrencyInfo("CAD", 2);

    public static final CurrencyInfo CHF = new CurrencyInfo("CHF", 2);
    public static final CurrencyInfo SEK = new CurrencyInfo("SEK", 2);
    public static final CurrencyInfo NOK = new CurrencyInfo("NOK", 2);
    public static final CurrencyInfo DKK = new CurrencyInfo("DKK", 2);
    public static final CurrencyInfo PLN = new CurrencyInfo("PLN", 2);
    public static final CurrencyInfo CZK = new CurrencyInfo("CZK", 2);
    public static final CurrencyInfo HUF = new CurrencyInfo("HUF", 2);
    public static final CurrencyInfo RON = new CurrencyInfo("RON", 2);

    public static final CurrencyInfo BRL = new CurrencyInfo("BRL", 2);
    public static final CurrencyInfo MXN = new CurrencyInfo("MXN", 2);
    public static final CurrencyInfo ARS = new CurrencyInfo("ARS", 2);
    public static final CurrencyInfo COP = new CurrencyInfo("COP", 2);
    public static final CurrencyInfo ZAR = new CurrencyInfo("ZAR", 2);
    public static final CurrencyInfo NGN = new CurrencyInfo("NGN", 2);
    public static final CurrencyInfo KES = new CurrencyInfo("KES", 2);

    private static final Map<String, CurrencyInfo> REGISTRY = new ConcurrentHashMap<>();

    static {
        for (var field : Currencies.class.getDeclaredFields()) {
            if (field.getType() == CurrencyInfo.class) {
                try {
                    register((CurrencyInfo) field.get(null));
                } catch (IllegalAccessException e) {
                    throw new ExceptionInInitializerError(e);
                }
            }
        }
    }

    private Currencies() {
    }

    public static CurrencyInfo of(String code) {
        String normalized = code == null ? "" : code.trim().toUpperCase();
        CurrencyInfo currency = REGISTRY.get(normalized);
        if (currency == null) {
            throw new WalletException.InvalidAmount(
                    "Unknown currency precision: " + code + ". Register it explicitly.");
        }
        return currency;
    }

    public static CurrencyInfo register(CurrencyInfo currency) {
        CurrencyInfo existing = REGISTRY.putIfAbsent(currency.code(), currency);
        if (existing != null && existing.decimalPlaces() != currency.decimalPlaces()) {
            throw new WalletException.AccountConflict(
                    "Currency " + currency.code() + " already registered with "
                            + existing.decimalPlaces() + " decimal places");
        }
        return currency;
    }

    public static Set<String> codes() {
        return Set.copyOf(REGISTRY.keySet());
    }
}
