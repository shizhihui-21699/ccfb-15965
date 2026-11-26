package com.example.wallet.core.ledger;

import com.example.wallet.core.error.WalletException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * A balanced collection of ledger lines to post atomically.
 *
 * @param idempotencyKey caller-controlled unique key; retries must reuse it
 * @param reference      optional human-readable reference
 * @param entries        debit/credit lines
 */
public record PostingRequest(
        String idempotencyKey,
        String reference,
        List<LedgerEntry> entries) {

    public PostingRequest {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("idempotencyKey is required");
        }
        Objects.requireNonNull(entries, "entries");
        if (entries.isEmpty()) {
            throw new IllegalArgumentException("posting must contain entries");
        }
        entries = List.copyOf(entries);
        reference = reference == null ? "" : reference;
    }

    public String fingerprint() {
        StringBuilder canonical = new StringBuilder();
        canonical.append(reference).append('|');
        for (LedgerEntry entry : entries) {
            canonical.append(entry.accountId()).append(',')
                    .append(entry.currency()).append(',')
                    .append(entry.debitMinor()).append(',')
                    .append(entry.creditMinor()).append(';');
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new WalletException("SHA-256 unavailable", e);
        }
    }
}
