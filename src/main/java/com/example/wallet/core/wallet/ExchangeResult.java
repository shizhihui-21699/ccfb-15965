package com.example.wallet.core.wallet;

import com.example.wallet.core.fx.ConversionQuote;
import com.example.wallet.core.ledger.Journal;

/** Atomic exchange result. */
public record ExchangeResult(Journal journal, ConversionQuote quote, boolean newlyCreated) {
}
