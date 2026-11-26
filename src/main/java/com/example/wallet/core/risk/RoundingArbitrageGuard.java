package com.example.wallet.core.risk;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Behavior-based guard for rounding-harvesting scripts.
 *
 * <p>The guard deliberately does <strong>not</strong> block a transfer because
 * it is small. Its primary signals are closed alternating conversions,
 * repeated velocity, and accumulated upward rounding adjustments. Verified
 * tips and refunds are not counted as self-exchange round trips.
 *
 * <p>This in-memory implementation is a correct single-node reference. A
 * production deployment should put the same sliding-window query in Redis or
 * a feature store and enforce the decision atomically enough for the risk
 * tolerance.
 */
public final class RoundingArbitrageGuard implements RiskGuard {

    public record Config(
            long windowMillis,
            int blockRoundTrips,
            long blockRoundingAdjustments,
            int stepUpRoundTrips,
            int reviewVelocity) {

        public static Config defaults() {
            return new Config(
                    15 * 60_000L,
                    5,
                    10L,
                    15,
                    200);
        }

        public Config {
            if (windowMillis <= 0) {
                throw new IllegalArgumentException("windowMillis must be positive");
            }
            if (blockRoundTrips <= 0 || stepUpRoundTrips <= 0 || reviewVelocity <= 0) {
                throw new IllegalArgumentException("thresholds must be positive");
            }
        }
    }

    private final Config config;
    private final LongSupplier clockMillis;
    private final Map<String, Deque<RiskEvent>> eventsByUser = new ConcurrentHashMap<>();

    public RoundingArbitrageGuard() {
        this(Config.defaults(), System::currentTimeMillis);
    }

    public RoundingArbitrageGuard(Config config, LongSupplier clockMillis) {
        this.config = Objects.requireNonNull(config, "config");
        this.clockMillis = Objects.requireNonNull(clockMillis, "clockMillis");
    }

    @Override
    public RiskDecision evaluate(RiskRequest request) {
        Objects.requireNonNull(request, "request");

        // Only server-verified contextual flows receive this exemption. The
        // caller must not set the flag merely because the client says "tip".
        if ((request.purpose() == ExchangePurpose.TIP
                || request.purpose() == ExchangePurpose.REFUND)
                && request.verifiedBusinessContext()) {
            return RiskDecision.allow();
        }

        long now = clockMillis.getAsLong();
        Deque<RiskEvent> events = eventsByUser.computeIfAbsent(
                request.userId(), ignored -> new ArrayDeque<>());

        synchronized (events) {
            prune(events, now);

            List<RiskEvent> exchangeEvents = new ArrayList<>();
            for (RiskEvent event : events) {
                if (event.purpose() == ExchangePurpose.EXCHANGE) {
                    exchangeEvents.add(event);
                }
            }

            long roundingAdjustments = request.roundingAdjustmentMinor();
            for (RiskEvent event : exchangeEvents) {
                roundingAdjustments = Math.addExact(
                        roundingAdjustments, event.roundingAdjustmentMinor());
            }

            int roundTrips = countAlternatingReversals(exchangeEvents, request, now);
            int velocity = events.size() + 1;

            List<String> reasons = new ArrayList<>();
            int score = 0;

            if (roundTrips >= 2) {
                reasons.add("ALTERNATING_FX_ROUND_TRIP");
                score += 35;
            }
            if (roundingAdjustments > 0L) {
                reasons.add("REPEATED_ROUNDING_UPLIFT");
                score += Math.min(35, (int) Math.min(35L, roundingAdjustments));
            }
            if (velocity >= config.reviewVelocity()) {
                reasons.add("HIGH_VELOCITY");
                score += 20;
            }

            if (roundTrips >= config.blockRoundTrips()
                    && roundingAdjustments >= config.blockRoundingAdjustments()) {
                reasons.add("ROUNDING_ARBITRAGE_PATTERN");
                return RiskDecision.rejected(RiskDecision.Action.BLOCK, Math.min(100, score + 30), reasons);
            }

            if (roundTrips >= config.stepUpRoundTrips()) {
                reasons.add("EXCESSIVE_FX_REVERSALS");
                return RiskDecision.rejected(RiskDecision.Action.STEP_UP, Math.min(100, score + 20), reasons);
            }

            if (velocity >= config.reviewVelocity() || score >= 50) {
                return RiskDecision.review(score, reasons);
            }

            return RiskDecision.allow();
        }
    }

    @Override
    public void recordSuccess(RiskEvent event) {
        Objects.requireNonNull(event, "event");
        Deque<RiskEvent> events = eventsByUser.computeIfAbsent(
                event.userId(), ignored -> new ArrayDeque<>());
        synchronized (events) {
            prune(events, event.atMillis());
            events.addLast(event);

            // Defensive bound for a single hot user in one window. Production
            // uses a distributed time-series store with TTL.
            while (events.size() > 50_000) {
                events.removeFirst();
            }
        }
    }

    private void prune(Deque<RiskEvent> events, long now) {
        long cutoff = now - config.windowMillis();
        while (!events.isEmpty() && events.peekFirst().atMillis() < cutoff) {
            events.removeFirst();
        }
    }

    private int countAlternatingReversals(
            List<RiskEvent> priorExchangeEvents,
            RiskRequest request,
            long now) {
        List<String[]> directions = new ArrayList<>(priorExchangeEvents.size() + 1);
        for (RiskEvent event : priorExchangeEvents) {
            directions.add(new String[] {event.fromCurrency(), event.toCurrency()});
        }
        if (request.purpose() == ExchangePurpose.EXCHANGE) {
            directions.add(new String[] {request.fromCurrency(), request.toCurrency()});
        }

        int reversals = 0;
        for (int i = 1; i < directions.size(); i++) {
            String[] previous = directions.get(i - 1);
            String[] current = directions.get(i);
            if (previous[1].equals(current[0]) && previous[0].equals(current[1])) {
                reversals++;
            }
        }
        return reversals;
    }
}
