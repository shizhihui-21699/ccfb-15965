package com.example.wallet;

import com.example.wallet.core.fx.ConversionQuote;
import com.example.wallet.core.fx.FxQuoteCalculator;
import com.example.wallet.core.fx.FxRate;
import com.example.wallet.core.fx.FxRateBook;
import com.example.wallet.core.ledger.InMemoryLedger;
import com.example.wallet.core.money.Currencies;
import com.example.wallet.core.money.Money;
import com.example.wallet.core.risk.RiskGuard;
import com.example.wallet.core.wallet.AccountIds;
import com.example.wallet.core.wallet.ExchangeCommand;
import com.example.wallet.core.wallet.WalletExchangeService;
import com.example.wallet.core.wallet.WalletService;

import java.math.RoundingMode;

/** Small executable tour of the exact-money, rounding, and ledger core. */
public final class WalletCoreDemo {

    public static void main(String[] args) {
        InMemoryLedger ledger = new InMemoryLedger();
        WalletService wallets = new WalletService(ledger);
        wallets.openWallet("alice", Currencies.USD);
        wallets.openWallet("alice", Currencies.JPY);
        wallets.deposit("dep-1", "alice", Money.ofMinor(Currencies.USD, 100_000L), "initial deposit");

        FxRateBook rates = new FxRateBook(Currencies.USD)
                .add(new FxRate(Currencies.USD, Currencies.JPY, "150.50"))
                .add(new FxRate(Currencies.JPY, Currencies.USD, "0.0067"))
                .add(new FxRate(Currencies.USD, Currencies.KWD, "0.307"));
        FxQuoteCalculator quotes = new FxQuoteCalculator(rates);
        WalletExchangeService exchanges = new WalletExchangeService(
                ledger, quotes, RiskGuard.allowAll());

        ConversionQuote cross = quotes.fixedSource(
                Money.ofMinor(Currencies.JPY, 10_001L), Currencies.KWD, RoundingMode.FLOOR);
        System.out.println("JPY/KWD cross exact minor amount: " + cross.exactTargetMinor());
        System.out.println("JPY/KWD final rounded fils: " + cross.targetCredit().minorUnits());

        var result = exchanges.exchange(ExchangeCommand
                .fixedSource("fx-demo-1", "alice", Currencies.USD, Currencies.JPY, 100L)
                .payoutRounding(RoundingMode.HALF_UP)
                .build());

        System.out.println("Exchange journal: " + result.journal().journalId());
        System.out.println("Alice USD: " + wallets.balance("alice", Currencies.USD));
        System.out.println("Alice JPY: " + wallets.balance("alice", Currencies.JPY));
        System.out.println("JPY rounding P&L balance minor: "
                + ledger.account(AccountIds.roundingPnl(Currencies.JPY)).balanceMinor());

        InMemoryLedger.AuditReport audit = ledger.audit();
        System.out.println("Audit OK: journals=" + audit.journalCount()
                + ", accounts=" + audit.accountCount());
    }

    private WalletCoreDemo() {
    }
}
