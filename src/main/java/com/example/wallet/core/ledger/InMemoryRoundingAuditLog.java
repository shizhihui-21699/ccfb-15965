package com.example.wallet.core.ledger;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Thread-safe in-memory rounding audit log. */
public final class InMemoryRoundingAuditLog implements RoundingAuditLog {

    private final List<RoundingAuditRecord> records = new CopyOnWriteArrayList<>();

    @Override
    public void record(RoundingAuditRecord record) {
        records.add(record);
    }

    @Override
    public List<RoundingAuditRecord> records() {
        return List.copyOf(records);
    }
}
