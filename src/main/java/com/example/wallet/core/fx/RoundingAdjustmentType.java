package com.example.wallet.core.fx;

/**
 * Explains the integer rounding adjustment posted to the rounding P&amp;L
 * account.
 */
public enum RoundingAdjustmentType {
    /** Exact minor amount was integral or safe rounding produced no uplift. */
    NONE,

    /** Destination was rounded up, granting an extra minor unit to the user. */
    ROUNDED_UP_PAYOUT_LOSS,

    /** Source charge was rounded up, collecting an extra minor unit. */
    ROUNDED_UP_CHARGE_GAIN
}
