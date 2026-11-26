package com.example.wallet.core.risk;

/** Successful conversion fact retained in the sliding risk window. */
public record RiskEvent(
        String userId,
        long atMillis,
        String fromCurrency,
        String toCurrency,
        long sourceMinor,
        long targetMinor,
        long roundingAdjustmentMinor,
        ExchangePurpose purpose,
        String counterpartyId,
        String linkedReference) {
}
