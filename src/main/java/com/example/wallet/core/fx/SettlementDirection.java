package com.example.wallet.core.fx;

import java.math.RoundingMode;

/**
 * Rounding direction for settlement.
 *
 * <p>The safe default is asymmetric:
 * <ul>
 *     <li>when value is paid out to a user, round down to the currency minimum;</li>
 *     <li>when the user must be charged for an exact target amount, round up.</li>
 * </ul>
 *
 * <p>Neither direction can create a free extra minor unit for the user.
 */
public enum SettlementDirection {
    /** Fixed source amount; destination amount leaves the platform. */
    CLIENT_RECEIVES(RoundingMode.FLOOR),

    /** Fixed target amount; source amount is collected from the user. */
    CLIENT_PAYS_EXACT_TARGET(RoundingMode.CEILING);

    private final RoundingMode roundingMode;

    SettlementDirection(RoundingMode roundingMode) {
        this.roundingMode = roundingMode;
    }

    public RoundingMode roundingMode() {
        return roundingMode;
    }
}
