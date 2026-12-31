package com.financeengine.web.internal.ask;

import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.api.Scheme;
import com.financeengine.research.api.FundGroup;
import com.financeengine.research.api.FundRankings;
import com.financeengine.research.api.RankedFund;
import com.financeengine.research.api.Ranking;
import com.financeengine.research.api.RankingState;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/** Funds: finding the one named, its price and rank, and the best of a type. */
@Component
class FundAnswers {

    // Scheme codes have six digits, so that a year is not read as one.
    private static final Pattern BY_CODE = Pattern.compile("\\b(?:fund|scheme) (\\d{6,9})\\b");
    private static final int CHOICES = 8;
    private static final int TOP = 5;
    private static final Set<String> FUND_WORDS = Set.of("fund", "funds");
    private static final Set<String> PLAN_WORDS = Set.of("direct", "regular", "plan", "growth", "idcw", "option");

    private final NavHistory navs;
    private final FundRankings rankings;
    private final Words words;

    FundAnswers(NavHistory navs, FundRankings rankings, Words words) {
        this.navs = navs;
        this.rankings = rankings;
        this.words = words;
    }

    /** Answers or offers choices; false, adding nothing, if no fund matches. */
    boolean fund(List<String> question, Reply reply) {
        Matcher code = BY_CODE.matcher(String.join(" ", question));
        if (code.find()) {
            Optional<Scheme> scheme = navs.scheme(Integer.parseInt(code.group(1)));
            scheme.ifPresent(found -> describe(found, reply));
            return scheme.isPresent();
        }
        List<String> name = trimmed(question);
        if (name.stream().allMatch(FUND_WORDS::contains)) {
            return false;
        }
        List<Scheme> found = navs.search(String.join(" ", name), NavHistory.MAX_SEARCH_LIMIT);
        boolean cut = found.size() == NavHistory.MAX_SEARCH_LIMIT;
        if (found.isEmpty()) {
            List<String> wanted = name.stream().filter(word -> !FUND_WORDS.contains(word)).toList();
            Set<String> asking = words.vocabulary("fund.ignore", "fund.joining");
            List<String> looser = wanted.stream().filter(word -> !asking.contains(word)).toList();
            // The plan and option are not part of the stored name, so they cannot be searched for.
            List<Scheme> wider = looser.stream()
                    .filter(word -> !PLAN_WORDS.contains(word))
                    .max(Comparator.comparingInt(String::length))
                    .map(word -> navs.search(word, NavHistory.MAX_SEARCH_LIMIT))
                    .orElse(List.of());
            cut = wider.size() == NavHistory.MAX_SEARCH_LIMIT;
            found = having(wider, wanted);
            if (found.isEmpty()) {
                found = having(wider, looser);
            }
        }
        // A cut off list may hide others, and a name with words missing or moved may not be the one meant.
        if (found.size() == 1 && !cut && Words.holds(Words.of(label(found.getFirst())), name)) {
            describe(found.getFirst(), reply);
        } else {
            found.stream().limit(CHOICES)
                    .forEach(scheme -> reply.choice(label(scheme), "NAV of fund " + scheme.schemeCode()));
        }
        return !found.isEmpty();
    }

    /** The question without the asking words before and after the name; none inside it is dropped. */
    private List<String> trimmed(List<String> question) {
        Set<String> asking = words.vocabulary("fund.ignore");
        int from = 0;
        int to = question.size();
        while (from < to && asking.contains(question.get(from))) {
            from++;
        }
        while (to > from && asking.contains(question.get(to - 1))) {
            to--;
        }
        return question.subList(from, to);
    }

    private static List<Scheme> having(List<Scheme> schemes, List<String> wanted) {
        return schemes.stream().filter(scheme -> Words.of(label(scheme)).containsAll(wanted)).toList();
    }

    private static String label(Scheme scheme) {
        String kind = Stream.of(scheme.plan(), scheme.option()).filter(Objects::nonNull)
                .collect(Collectors.joining(", "));
        return kind.isEmpty() ? scheme.name() : scheme.name() + " (" + kind + ")";
    }

    private void describe(Scheme scheme, Reply reply) {
        navs.latest(scheme.schemeCode()).ifPresentOrElse(nav -> reply.value(
                label(scheme) + ": price of one unit (NAV) on " + nav.date(), nav.nav(), "INR",
                reply.source(Answer.Kind.NAV, "NAV of " + nav.date(), "#/funds", nav.date())),
                () -> reply.missing("No price is stored for " + label(scheme), "#/funds"));
        rank(scheme.schemeCode(), reply);
    }

    // Research has no look-up of one fund, so the lists are searched: all of a group, then by type.
    private void rank(int schemeCode, Reply reply) {
        List<Ranking> groups = new ArrayList<>();
        for (FundGroup group : FundGroup.values()) {
            Ranking all = rankings.top(group, Optional.empty(), FundRankings.MAX_LIMIT);
            groups.add(all);
            if (rankLine(all, schemeCode, reply)) {
                return;
            }
        }
        for (FundGroup group : FundGroup.values()) {
            for (String category : groups.get(group.ordinal()).categories()) {
                if (rankLine(rankings.top(group, Optional.of(category), FundRankings.MAX_LIMIT), schemeCode, reply)) {
                    return;
                }
            }
        }
        reply.missing("No rank found: only Direct Growth funds with a long enough price history are ranked",
                "#/top-funds");
    }

    private static boolean rankLine(Ranking ranking, int schemeCode, Reply reply) {
        Optional<RankedFund> fund = ranking.funds().stream()
                .filter(one -> one.schemeCode() == schemeCode)
                .findFirst();
        fund.ifPresent(one -> reply.value(
                "Rank among " + one.categorySize() + " " + one.category() + " funds, by past prices",
                String.valueOf(one.categoryRank()), "RANK", source(ranking, reply)));
        return fund.isPresent();
    }

    /** The best funds of the type or group named; otherwise the groups to choose from. */
    void top(List<String> question, Reply reply) {
        FundGroup chosen = null;
        String category = null;
        for (FundGroup group : FundGroup.values()) {
            for (String name : rankings.top(group, Optional.empty(), 1).categories()) {
                List<String> named = Words.of(name);
                if (Words.holds(question, named) && (category == null || named.size() > Words.of(category).size())) {
                    chosen = group;
                    category = name;
                }
            }
        }
        if (chosen == null) {
            chosen = Stream.of(FundGroup.values())
                    .filter(group -> words.has(question, "group." + group))
                    .findFirst()
                    .orElse(null);
        }
        if (chosen == null) {
            Stream.of("equity", "hybrid", "debt", "index")
                    .forEach(group -> reply.choice("Top " + group + " funds", "top " + group + " funds"));
            return;
        }
        list(rankings.top(chosen, Optional.ofNullable(category), TOP),
                category == null ? chosen.name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ') : category,
                reply);
    }

    private static void list(Ranking ranking, String type, Reply reply) {
        if (ranking.state() == RankingState.HISTORY_NOT_LOADED) {
            reply.missing("Funds cannot be ranked yet: their price history is not loaded", "#/top-funds");
        } else if (ranking.funds().isEmpty()) {
            reply.missing("No fund is ranked in " + type + " yet", "#/top-funds");
        }
        for (RankedFund fund : ranking.funds()) {
            reply.value(fund.position() + ". " + fund.name() + " (" + fund.category() + "), score out of 100",
                    fund.score(), "SCORE", source(ranking, reply));
        }
    }

    private static int source(Ranking ranking, Reply reply) {
        return reply.source(Answer.Kind.RANKING, "Fund ranking from past prices up to " + ranking.asOf(),
                "#/top-funds", ranking.asOf());
    }
}
