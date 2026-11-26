package com.example.wallet.core.wallet;

import com.example.wallet.core.money.CurrencyInfo;

/** Canonical account identifiers. */
public final class AccountIds {

    private AccountIds() {
    }

    public static String userWallet(String userId, String currencyCode) {
        return "wallet:" + userId + ':' + currencyCode;
    }

    public static String userWallet(String userId, CurrencyInfo currency) {
        return userWallet(userId, currency.code());
    }

    public static String fxClearing(String currencyCode) {
        return "internal:fx-clearing:" + currencyCode;
    }

    public static String fxClearing(CurrencyInfo currency) {
        return fxClearing(currency.code());
    }

    public static String roundingPnl(String currencyCode) {
        return "pnl:rounding:" + currencyCode;
    }

    public static String roundingPnl(CurrencyInfo currency) {
        return roundingPnl(currency.code());
    }

    public static String depositVault(String currencyCode) {
        return "internal:deposit-vault:" + currencyCode;
    }

    public static String depositVault(CurrencyInfo currency) {
        return depositVault(currency.code());
    }
}
