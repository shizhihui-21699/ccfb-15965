package com.example.wallet.core.ledger;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Atomically posted journal. */
public record Journal(
        String journalId,
        String idempotencyKey,
        String reference,
        List<LedgerEntry> entries,
        Instant postedAt) {

    public Journal {
        Objects.requireNonNull(journalId, "journalId");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(postedAt, "postedAt");
        entries = List.copyOf(entries);
    }
}
