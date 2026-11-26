package com.example.wallet.core.risk;

import java.util.List;

/**
 * Risk decision. REVIEW may continue while flagging the account; STEP_UP and
 * BLOCK are not allowed to settle without further verification.
 */
public record RiskDecision(
        boolean allowed,
        Action action,
        int score,
        List<String> reasonCodes) {

    public enum Action {
        ALLOW,
        REVIEW,
        STEP_UP,
        BLOCK
    }

    public RiskDecision {
        reasonCodes = reasonCodes == null ? List.of() : List.copyOf(reasonCodes);
    }

    public static RiskDecision allow() {
        return new RiskDecision(true, Action.ALLOW, 0, List.of());
    }

    public static RiskDecision review(int score, List<String> reasons) {
        return new RiskDecision(true, Action.REVIEW, score, reasons);
    }

    public static RiskDecision rejected(Action action, int score, List<String> reasons) {
        return new RiskDecision(false, action, score, reasons);
    }

    public boolean blocked() {
        return action == Action.BLOCK || action == Action.STEP_UP;
    }
}
