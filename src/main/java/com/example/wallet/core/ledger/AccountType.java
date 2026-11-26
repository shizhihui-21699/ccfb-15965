package com.example.wallet.core.ledger;

/** Account category and its normal balance side. */
public enum AccountType {
    ASSET(NormalSide.DEBIT),
    EXPENSE(NormalSide.DEBIT),
    LIABILITY(NormalSide.CREDIT),
    REVENUE(NormalSide.CREDIT),
    PNL(NormalSide.CREDIT);

    private final NormalSide normalSide;

    AccountType(NormalSide normalSide) {
        this.normalSide = normalSide;
    }

    public NormalSide normalSide() {
        return normalSide;
    }
}
