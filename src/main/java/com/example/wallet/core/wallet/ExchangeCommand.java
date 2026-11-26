package com.example.wallet.core.wallet;

import com.example.wallet.core.money.CurrencyInfo;
import com.example.wallet.core.risk.ExchangePurpose;

import java.math.RoundingMode;
import java.util.Objects;

/**
 * Command for a fixed-source or fixed-target currency conversion.
 *
 * <p>Exactly one of {@code sourceMinor} and {@code targetMinor} is non-null.
 */
public record ExchangeCommand(
        String idempotencyKey,
        String userId,
        CurrencyInfo sourceCurrency,
        CurrencyInfo targetCurrency,
        Long sourceMinor,
        Long targetMinor,
        RoundingMode payoutRounding,
        ExchangePurpose purpose,
        boolean verifiedBusinessContext,
        String counterpartyId,
        String linkedReference) {

    public ExchangeCommand {
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(sourceCurrency, "sourceCurrency");
        Objects.requireNonNull(targetCurrency, "targetCurrency");
        if ((sourceMinor == null) == (targetMinor == null)) {
            throw new IllegalArgumentException("exactly one of sourceMinor/targetMinor is required");
        }
        if (sourceMinor != null && sourceMinor <= 0L) {
            throw new IllegalArgumentException("sourceMinor must be positive");
        }
        if (targetMinor != null && targetMinor <= 0L) {
            throw new IllegalArgumentException("targetMinor must be positive");
        }
        if (sourceCurrency.equals(targetCurrency)) {
            throw new IllegalArgumentException("source and target currencies must differ");
        }
        purpose = purpose == null ? ExchangePurpose.EXCHANGE : purpose;
    }

    public static Builder fixedSource(
            String idempotencyKey,
            String userId,
            CurrencyInfo source,
            CurrencyInfo target,
            long sourceMinor) {
        return new Builder(idempotencyKey, userId, source, target).sourceMinor(sourceMinor);
    }

    public static Builder fixedTarget(
            String idempotencyKey,
            String userId,
            CurrencyInfo source,
            CurrencyInfo target,
            long targetMinor) {
        return new Builder(idempotencyKey, userId, source, target).targetMinor(targetMinor);
    }

    /** Mutable builder; {@link #build()} performs the record validation. */
    public static final class Builder {
        private final String idempotencyKey;
        private final String userId;
        private final CurrencyInfo source;
        private final CurrencyInfo target;
        private Long sourceMinor;
        private Long targetMinor;
        private RoundingMode payoutRounding;
        private ExchangePurpose purpose = ExchangePurpose.EXCHANGE;
        private boolean verifiedBusinessContext;
        private String counterpartyId;
        private String linkedReference;

        private Builder(
                String idempotencyKey,
                String userId,
                CurrencyInfo source,
                CurrencyInfo target) {
            this.idempotencyKey = idempotencyKey;
            this.userId = userId;
            this.source = source;
            this.target = target;
        }

        private Builder sourceMinor(long value) {
            this.sourceMinor = value;
            return this;
        }

        private Builder targetMinor(long value) {
            this.targetMinor = value;
            return this;
        }

        public Builder payoutRounding(RoundingMode roundingMode) {
            this.payoutRounding = roundingMode;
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

        public ExchangeCommand build() {
            return new ExchangeCommand(
                    idempotencyKey, userId, source, target, sourceMinor, targetMinor,
                    payoutRounding, purpose, verifiedBusinessContext,
                    counterpartyId, linkedReference);
        }
    }
}
