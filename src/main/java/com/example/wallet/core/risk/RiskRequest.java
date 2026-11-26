package com.example.wallet.core.risk;

import java.util.Objects;

/** Read-only facts used to evaluate one attempted conversion. */
public record RiskRequest(
        String userId,
        String fromCurrency,
        String toCurrency,
        long sourceMinor,
        long targetMinor,
        long roundingAdjustmentMinor,
        ExchangePurpose purpose,
        boolean verifiedBusinessContext,
        String counterpartyId,
        String linkedReference) {

    public RiskRequest {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(fromCurrency, "fromCurrency");
        Objects.requireNonNull(toCurrency, "toCurrency");
        Objects.requireNonNull(purpose, "purpose");
    }

    public static Builder builder(String userId, String fromCurrency, String toCurrency) {
        return new Builder(userId, fromCurrency, toCurrency);
    }

    /** Fluent builder because several contextual fields are optional. */
    public static final class Builder {
        private final String userId;
        private final String fromCurrency;
        private final String toCurrency;
        private long sourceMinor;
        private long targetMinor;
        private long roundingAdjustmentMinor;
        private ExchangePurpose purpose = ExchangePurpose.EXCHANGE;
        private boolean verifiedBusinessContext;
        private String counterpartyId;
        private String linkedReference;

        private Builder(String userId, String fromCurrency, String toCurrency) {
            this.userId = userId;
            this.fromCurrency = fromCurrency;
            this.toCurrency = toCurrency;
        }

        public Builder amounts(long sourceMinor, long targetMinor, long roundingAdjustmentMinor) {
            this.sourceMinor = sourceMinor;
            this.targetMinor = targetMinor;
            this.roundingAdjustmentMinor = roundingAdjustmentMinor;
            return this;
        }

        public Builder purpose(ExchangePurpose purpose) {
            this.purpose = purpose;
            return this;
        }

        public Builder verifiedBusinessContext(boolean value) {
            this.verifiedBusinessContext = value;
            return this;
        }

        public Builder counterpartyId(String counterpartyId) {
            this.counterpartyId = counterpartyId;
            return this;
        }

        public Builder linkedReference(String linkedReference) {
            this.linkedReference = linkedReference;
            return this;
        }

        public RiskRequest build() {
            return new RiskRequest(
                    userId, fromCurrency, toCurrency, sourceMinor, targetMinor,
                    roundingAdjustmentMinor, purpose, verifiedBusinessContext,
                    counterpartyId, linkedReference);
        }
    }
}
