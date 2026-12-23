package com.financeengine.marketdata.internal.price;

import com.financeengine.marketdata.api.ActionKind;
import com.financeengine.marketdata.api.CorporateAction;
import com.financeengine.marketdata.api.Price;
import com.financeengine.marketdata.api.PricePoint;
import com.financeengine.marketdata.api.PriceSeries;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Works out adjusted prices from original closes and recorded actions. Pure. */
final class Adjustments {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private Adjustments() {
    }

    /** A factor kept as a fraction, so that several are divided only once. */
    private record Ratio(BigDecimal above, BigDecimal below) {

        static final Ratio ONE = new Ratio(BigDecimal.ONE, BigDecimal.ONE);

        Ratio times(Ratio other) {
            return new Ratio(above.multiply(other.above), below.multiply(other.below));
        }

        boolean sameAs(Ratio other) {
            return above.multiply(other.below).compareTo(other.above.multiply(below)) == 0;
        }

        BigDecimal of(BigDecimal value) {
            return value.multiply(above).divide(below, MathContext.DECIMAL128);
        }
    }

    /** @param ratio empty if the effect on earlier prices is unknown */
    private record Effect(LocalDate exDate, Optional<Ratio> ratio) {
    }

    /** @param ambiguous dates for which different closes are stored under different ISINs */
    private record Daily(NavigableMap<LocalDate, BigDecimal> closes, Set<LocalDate> ambiguous) {
    }

    static Optional<Price> latest(Collection<Price> closes, LocalDate asOf) {
        var entry = daily(closes).closes().floorEntry(asOf);
        return Optional.ofNullable(entry).map(found -> new Price(found.getKey(), found.getValue()));
    }

    /**
     * @param closes every stored close up to {@code to}, those before {@code from} too: the first
     *        move in the window is measured from them
     * @param today actions with a later ex date have not happened and are not applied
     */
    static PriceSeries series(Collection<Price> closes, List<CorporateAction> actions, LocalDate from, LocalDate to,
            LocalDate today, BigDecimal jumpPercent) {
        Daily daily = daily(closes);
        List<Effect> effects = effects(actions);
        List<PricePoint> points = new ArrayList<>();
        Set<LocalDate> suspect = new TreeSet<>(daily.ambiguous());
        Map.Entry<LocalDate, BigDecimal> previous = null;
        for (var day : daily.closes().entrySet()) {
            if (previous != null && jumped(previous.getValue(), day.getValue(), jumpPercent)
                    && !hasAction(actions, previous.getKey(), day.getKey())) {
                suspect.add(day.getKey());
            }
            previous = day;
            if (isWithin(day.getKey(), from, to)) {
                BigDecimal adjusted = between(effects, day.getKey(), today)
                        .map(ratio -> ratio.of(day.getValue()))
                        .orElse(null);
                points.add(new PricePoint(day.getKey(), day.getValue(), adjusted));
            }
        }
        List<LocalDate> breaks = effects.stream()
                .filter(effect -> effect.ratio().isEmpty())
                .map(Effect::exDate)
                .filter(date -> date.isAfter(from) && !date.isAfter(today))
                .distinct()
                .sorted()
                .toList();
        return new PriceSeries(List.copyOf(points), breaks,
                suspect.stream().filter(date -> isWithin(date, from, to)).toList());
    }

    static Optional<BigDecimal> perShareFactor(List<CorporateAction> actions, LocalDate from, LocalDate to) {
        List<Effect> effects = effects(actions);
        if (to.isBefore(from)) {
            // The price is older than the figure, so the actions between are undone.
            return between(effects, to, from).map(ratio -> new Ratio(ratio.below(), ratio.above()).of(BigDecimal.ONE));
        }
        return between(effects, from, to).map(ratio -> ratio.of(BigDecimal.ONE));
    }

    /** The product of the effects after one date up to another; empty if one of them is unknown. */
    private static Optional<Ratio> between(List<Effect> effects, LocalDate after, LocalDate upTo) {
        Ratio product = Ratio.ONE;
        for (Effect effect : effects) {
            if (effect.exDate().isAfter(after) && !effect.exDate().isAfter(upTo)) {
                if (effect.ratio().isEmpty()) {
                    return Optional.empty();
                }
                product = product.times(effect.ratio().get());
            }
        }
        return Optional.of(product);
    }

    private record Occasion(LocalDate exDate, ActionKind kind) {
    }

    /**
     * One effect for each date and kind, since one action may be recorded under both ISINs of a
     * company. Records that disagree leave the effect unknown.
     */
    private static List<Effect> effects(List<CorporateAction> actions) {
        Map<Occasion, Optional<Ratio>> effects = new LinkedHashMap<>();
        for (CorporateAction action : actions) {
            if (action.cancelledAt() == null && action.kind() != ActionKind.DIVIDEND) {
                effects.merge(new Occasion(action.exDate(), action.kind()), ratio(action),
                        (first, next) -> first.filter(kept -> next.filter(kept::sameAs).isPresent()));
            }
        }
        return effects.entrySet().stream()
                .map(entry -> new Effect(entry.getKey().exDate(), entry.getValue()))
                .toList();
    }

    private static Optional<Ratio> ratio(CorporateAction action) {
        return switch (action.kind()) {
            case SPLIT -> Optional.of(new Ratio(action.ratioTo(), action.ratioFrom()));
            case BONUS -> Optional.of(new Ratio(action.ratioTo(), action.ratioFrom().add(action.ratioTo())));
            case RIGHTS, MERGER, DEMERGER -> Optional.ofNullable(action.factor())
                    .map(factor -> new Ratio(factor, BigDecimal.ONE));
            case DIVIDEND -> Optional.of(Ratio.ONE);
        };
    }

    private static Daily daily(Collection<Price> closes) {
        NavigableMap<LocalDate, BigDecimal> byDate = new TreeMap<>();
        Set<LocalDate> ambiguous = new TreeSet<>();
        for (Price price : closes) {
            BigDecimal other = byDate.putIfAbsent(price.date(), price.close());
            if (other != null && other.compareTo(price.close()) != 0) {
                ambiguous.add(price.date());
            }
        }
        byDate.keySet().removeAll(ambiguous);
        return new Daily(byDate, ambiguous);
    }

    private static boolean jumped(BigDecimal before, BigDecimal after, BigDecimal jumpPercent) {
        return after.subtract(before).abs().multiply(HUNDRED).compareTo(jumpPercent.multiply(before)) > 0;
    }

    private static boolean hasAction(List<CorporateAction> actions, LocalDate after, LocalDate upTo) {
        return actions.stream().anyMatch(action -> action.cancelledAt() == null
                && action.exDate().isAfter(after) && !action.exDate().isAfter(upTo));
    }

    private static boolean isWithin(LocalDate date, LocalDate from, LocalDate to) {
        return !date.isBefore(from) && !date.isAfter(to);
    }
}
