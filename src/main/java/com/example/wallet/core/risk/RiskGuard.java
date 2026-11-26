package com.example.wallet.core.risk;

/** Port for rounding-arbitrage and velocity risk decisions. */
public interface RiskGuard {

    RiskDecision evaluate(RiskRequest request);

    void recordSuccess(RiskEvent event);

    /** Guard that performs no blocking; useful in tests or trusted workflows. */
    static RiskGuard allowAll() {
        return new RiskGuard() {
            @Override
            public RiskDecision evaluate(RiskRequest request) {
                return RiskDecision.allow();
            }

            @Override
            public void recordSuccess(RiskEvent event) {
                // no-op
            }
        };
    }
}
