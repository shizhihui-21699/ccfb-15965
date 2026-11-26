package com.example.wallet.core.ledger;

import java.util.Optional;

/** Ledger port. A JDBC implementation would use one database transaction. */
public interface Ledger {

    /** Result of an idempotent posting. */
    record PostOutcome(Journal journal, boolean newlyCreated) {
    }

    Journal post(PostingRequest request);

    PostOutcome postWithOutcome(PostingRequest request);

    Optional<Journal> findByIdempotencyKey(String idempotencyKey);

    Account.Snapshot account(String accountId);

    void createAccount(Account account);
}
