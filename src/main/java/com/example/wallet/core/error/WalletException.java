package com.example.wallet.core.error;

/**
 * Base type for all expected wallet-core failures.
 *
 * <p>Nested subtypes let callers catch a precise failure without importing a
 * large exception hierarchy.
 */
public class WalletException extends RuntimeException {

    public WalletException(String message) {
        super(message);
    }

    public WalletException(String message, Throwable cause) {
        super(message, cause);
    }

    public static class InvalidAmount extends WalletException {
        public InvalidAmount(String message) {
            super(message);
        }

        public InvalidAmount(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public static class InsufficientFunds extends WalletException {
        public InsufficientFunds(String message) {
            super(message);
        }
    }

    public static class UnbalancedJournal extends WalletException {
        public UnbalancedJournal(String message) {
            super(message);
        }
    }

    public static class AccountNotFound extends WalletException {
        public AccountNotFound(String message) {
            super(message);
        }
    }

    public static class AccountConflict extends WalletException {
        public AccountConflict(String message) {
            super(message);
        }
    }

    public static class IdempotencyConflict extends WalletException {
        public IdempotencyConflict(String message) {
            super(message);
        }
    }

    public static class FxRateUnavailable extends WalletException {
        public FxRateUnavailable(String message) {
            super(message);
        }
    }

    public static class QuoteExpired extends WalletException {
        public QuoteExpired(String message) {
            super(message);
        }
    }

    public static class RiskRejected extends WalletException {
        private final transient Object decision;

        public RiskRejected(String message, Object decision) {
            super(message);
            this.decision = decision;
        }

        public Object decision() {
            return decision;
        }
    }
}
