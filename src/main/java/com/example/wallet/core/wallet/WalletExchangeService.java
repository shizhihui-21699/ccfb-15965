package com.example.wallet.core.wallet;

import com.example.wallet.core.error.WalletException;
import com.example.wallet.core.fx.ConversionQuote;
import com.example.wallet.core.fx.FxQuoteCalculator;
import com.example.wallet.core.fx.RoundingAdjustmentType;
import com.example.wallet.core.ledger.Account;
import com.example.wallet.core.ledger.InMemoryRoundingAuditLog;
import com.example.wallet.core.ledger.InMemoryLedger;
import com.example.wallet.core.ledger.Journal;
import com.example.wallet.core.ledger.Ledger;
import com.example.wallet.core.ledger.LedgerEntry;
import com.example.wallet.core.ledger.PostingRequest;
import com.example.wallet.core.ledger.RoundingAuditLog;
import com.example.wallet.core.ledger.RoundingAuditRecord;
import com.example.wallet.core.money.CurrencyInfo;
import com.example.wallet.core.money.Money;
import com.example.wallet.core.risk.RiskDecision;
import com.example.wallet.core.risk.RiskEvent;
import com.example.wallet.core.risk.RiskGuard;
import com.example.wallet.core.risk.RiskRequest;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Posts an FX conversion as balanced multi-currency double entries.
 *
 * <p>For a fixed-source conversion, destination minor units are decomposed as
 * {@code floor(exactTarget) + roundingAdjustment}. The floor goes through the
 * FX clearing account and an upward rounding adjustment goes to the dedicated
 * rounding P&amp;L account. Thus every currency's debits equal its credits.
 */
public final class WalletExchangeService {

    private final InMemoryLedger ledger;
    private final FxQuoteCalculator quoteCalculator;
    private final RiskGuard riskGuard;
    private final LongSupplier clockMillis;
    private final RoundingAuditLog roundingAuditLog;

    public WalletExchangeService(
            InMemoryLedger ledger,
            FxQuoteCalculator quoteCalculator,
            RiskGuard riskGuard) {
        this(ledger, quoteCalculator, riskGuard, System::currentTimeMillis,
                new InMemoryRoundingAuditLog());
    }

    public WalletExchangeService(
            InMemoryLedger ledger,
            FxQuoteCalculator quoteCalculator,
            RiskGuard riskGuard,
            LongSupplier clockMillis) {
        this(ledger, quoteCalculator, riskGuard, clockMillis, new InMemoryRoundingAuditLog());
    }

    public WalletExchangeService(
            InMemoryLedger ledger,
            FxQuoteCalculator quoteCalculator,
            RiskGuard riskGuard,
            LongSupplier clockMillis,
            RoundingAuditLog roundingAuditLog) {
        this.ledger = Objects.requireNonNull(ledger, "ledger");
        this.quoteCalculator = Objects.requireNonNull(quoteCalculator, "quoteCalculator");
        this.riskGuard = Objects.requireNonNull(riskGuard, "riskGuard");
        this.clockMillis = Objects.requireNonNull(clockMillis, "clockMillis");
        this.roundingAuditLog = Objects.requireNonNull(roundingAuditLog, "roundingAuditLog");
    }

    public RoundingAuditLog roundingAuditLog() {
        return roundingAuditLog;
    }

    public ExchangeResult exchange(ExchangeCommand command) {
        Objects.requireNonNull(command, "command");

        ensureAccounts(command.userId(), command.sourceCurrency(), command.targetCurrency());

        ConversionQuote quote = quote(command);
        quoteCalculator.requireFresh(quote);

        RiskDecision decision = riskGuard.evaluate(toRiskRequest(command, quote));
        if (decision.blocked()) {
            throw new WalletException.RiskRejected(
                    "FX blocked by risk policy: " + decision.reasonCodes(), decision);
        }

        List<LedgerEntry> entries = command.sourceMinor() != null
                ? fixedSourceEntries(command, quote)
                : fixedTargetEntries(command, quote);

        String reference = command.linkedReference() != null
                ? command.linkedReference()
                : "FX " + command.sourceCurrency().code() + '/' + command.targetCurrency().code();

        Ledger.PostOutcome outcome = ledger.postWithOutcome(
                new PostingRequest(command.idempotencyKey(), reference, entries));
        Journal journal = outcome.journal();

        if (outcome.newlyCreated()) {
            roundingAuditLog.record(new RoundingAuditRecord(
                    journal.journalId(),
                    command.idempotencyKey(),
                    command.userId(),
                    command.sourceCurrency().code(),
                    command.targetCurrency().code(),
                    quote.sourceDebit().minorUnits(),
                    quote.targetCredit().minorUnits(),
                    quote.exactSourceMinor().toString(),
                    quote.exactTargetMinor().toString(),
                    quote.exactRoundingResidualMinor().toString(),
                    quote.roundingAdjustment().minorUnits(),
                    quote.adjustmentType().name(),
                    Instant.ofEpochMilli(clockMillis.getAsLong())));

            riskGuard.recordSuccess(new RiskEvent(
                    command.userId(),
                    clockMillis.getAsLong(),
                    command.sourceCurrency().code(),
                    command.targetCurrency().code(),
                    quote.sourceDebit().minorUnits(),
                    quote.targetCredit().minorUnits(),
                    quote.roundingAdjustment().minorUnits(),
                    command.purpose(),
                    command.counterpartyId(),
                    command.linkedReference()));
        }

        return new ExchangeResult(journal, quote, outcome.newlyCreated());
    }

    private ConversionQuote quote(ExchangeCommand command) {
        if (command.sourceMinor() != null) {
            Money source = Money.ofMinor(command.sourceCurrency(), command.sourceMinor());
            if (command.payoutRounding() == null) {
                return quoteCalculator.fixedSource(source, command.targetCurrency());
            }
            return quoteCalculator.fixedSource(
                    source, command.targetCurrency(), command.payoutRounding());
        }
        Money target = Money.ofMinor(command.targetCurrency(), command.targetMinor());
        return quoteCalculator.fixedTarget(target, command.sourceCurrency());
    }

    private List<LedgerEntry> fixedSourceEntries(
            ExchangeCommand command,
            ConversionQuote quote) {
        CurrencyInfo sourceCcy = command.sourceCurrency();
        CurrencyInfo targetCcy = command.targetCurrency();
        long sourceAmount = quote.sourceDebit().minorUnits();
        long targetAmount = quote.targetCredit().minorUnits();
        long adjustment = quote.roundingAdjustment().minorUnits();
        long targetFloor = Math.subtractExact(targetAmount, adjustment);

        String userSource = AccountIds.userWallet(command.userId(), sourceCcy);
        String clearingSource = AccountIds.fxClearing(sourceCcy);
        String userTarget = AccountIds.userWallet(command.userId(), targetCcy);
        String clearingTarget = AccountIds.fxClearing(targetCcy);
        String pnlTarget = AccountIds.roundingPnl(targetCcy);

        List<LedgerEntry> entries = new ArrayList<>();
        // Source currency: user liability decreases, clearing liability/position increases.
        entries.add(LedgerEntry.debit(userSource, sourceCcy.code(), sourceAmount));
        entries.add(LedgerEntry.credit(clearingSource, sourceCcy.code(), sourceAmount));

        // Target currency: clearing carries the truncated/floor amount; any
        // upward payout rounding is a realized rounding loss.
        if (targetFloor > 0L) {
            entries.add(LedgerEntry.debit(clearingTarget, targetCcy.code(), targetFloor));
        }
        if (adjustment > 0L) {
            if (quote.adjustmentType() != RoundingAdjustmentType.ROUNDED_UP_PAYOUT_LOSS) {
                throw new IllegalStateException("Expected payout rounding loss classification");
            }
            entries.add(LedgerEntry.debit(pnlTarget, targetCcy.code(), adjustment));
        }
        entries.add(LedgerEntry.credit(userTarget, targetCcy.code(), targetAmount));
        return List.copyOf(entries);
    }

    private List<LedgerEntry> fixedTargetEntries(
            ExchangeCommand command,
            ConversionQuote quote) {
        CurrencyInfo sourceCcy = command.sourceCurrency();
        CurrencyInfo targetCcy = command.targetCurrency();
        long sourceAmount = quote.sourceDebit().minorUnits();
        long targetAmount = quote.targetCredit().minorUnits();
        long adjustment = quote.roundingAdjustment().minorUnits();
        long sourceFloor = Math.subtractExact(sourceAmount, adjustment);

        String userSource = AccountIds.userWallet(command.userId(), sourceCcy);
        String clearingSource = AccountIds.fxClearing(sourceCcy);
        String pnlSource = AccountIds.roundingPnl(sourceCcy);
        String userTarget = AccountIds.userWallet(command.userId(), targetCcy);
        String clearingTarget = AccountIds.fxClearing(targetCcy);

        List<LedgerEntry> entries = new ArrayList<>();

        // Source currency: collect ceiling-rounded charge. The floor offsets
        // clearing and the extra uplift is rounding P&L gain.
        entries.add(LedgerEntry.debit(userSource, sourceCcy.code(), sourceAmount));
        if (sourceFloor > 0L) {
            entries.add(LedgerEntry.credit(clearingSource, sourceCcy.code(), sourceFloor));
        }
        if (adjustment > 0L) {
            if (quote.adjustmentType() != RoundingAdjustmentType.ROUNDED_UP_CHARGE_GAIN) {
                throw new IllegalStateException("Expected charge rounding gain classification");
            }
            entries.add(LedgerEntry.credit(pnlSource, sourceCcy.code(), adjustment));
        }

        // Target currency: exact requested target is paid.
        entries.add(LedgerEntry.debit(clearingTarget, targetCcy.code(), targetAmount));
        entries.add(LedgerEntry.credit(userTarget, targetCcy.code(), targetAmount));
        return List.copyOf(entries);
    }

    private RiskRequest toRiskRequest(ExchangeCommand command, ConversionQuote quote) {
        return RiskRequest.builder(
                        command.userId(),
                        command.sourceCurrency().code(),
                        command.targetCurrency().code())
                .amounts(
                        quote.sourceDebit().minorUnits(),
                        quote.targetCredit().minorUnits(),
                        quote.roundingAdjustment().minorUnits())
                .purpose(command.purpose())
                .verifiedBusinessContext(command.verifiedBusinessContext())
                .counterpartyId(command.counterpartyId())
                .linkedReference(command.linkedReference())
                .build();
    }

    private void ensureAccounts(String userId, CurrencyInfo... currencies) {
        for (CurrencyInfo currency : currencies) {
            ledger.createAccount(Account.userWallet(AccountIds.userWallet(userId, currency), currency.code()));
            ledger.createAccount(Account.internal(
                    AccountIds.fxClearing(currency),
                    currency.code(),
                    com.example.wallet.core.ledger.AccountType.ASSET));
            ledger.createAccount(Account.internal(
                    AccountIds.roundingPnl(currency),
                    currency.code(),
                    com.example.wallet.core.ledger.AccountType.PNL));
        }
    }

    /** Convenience for callers that want a deterministic event timestamp. */
    public static long nowMillis() {
        return Instant.now().toEpochMilli();
    }
}
