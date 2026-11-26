package com.example.wallet.core.ledger;

import java.util.List;

/** Append-only store for per-trade exact rounding traces. */
public interface RoundingAuditLog {

    void record(RoundingAuditRecord record);

    List<RoundingAuditRecord> records();
}
