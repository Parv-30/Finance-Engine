package com.financeengine.web.internal.ask;

import com.financeengine.filings.api.StatementReview;
import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.api.NavStatus;
import com.financeengine.marketdata.api.NavSummary;
import com.financeengine.marketdata.api.PriceReview;
import com.financeengine.marketdata.api.Scheme;
import com.financeengine.portfolio.api.Figures;
import com.financeengine.portfolio.api.FundSummary;
import com.financeengine.portfolio.api.Portfolio;
import com.financeengine.portfolio.api.PortfolioSummary;
import java.time.Clock;
import java.time.LocalDate;
import org.springframework.stereotype.Component;

/** The owner's investments, and whether the stored data is current. */
@Component
class OwnerAnswers {

    private static final int HELD_ROWS_LOOKED_AT = 100;

    private final Portfolio portfolio;
    private final NavHistory navs;
    private final NavStatus navStatus;
    private final StatementReview statements;
    private final PriceReview prices;
    private final Clock clock;

    OwnerAnswers(Portfolio portfolio, NavHistory navs, NavStatus navStatus, StatementReview statements,
            PriceReview prices, Clock clock) {
        this.portfolio = portfolio;
        this.navs = navs;
        this.navStatus = navStatus;
        this.statements = statements;
        this.prices = prices;
        this.clock = clock;
    }

    void investments(Reply reply) {
        PortfolioSummary summary = portfolio.summary();
        if (summary.funds().isEmpty()) {
            reply.missing("You have not added any investments yet", "#/investments");
            return;
        }
        int entries = reply.source(Answer.Kind.OWN_ENTRIES, "Your own entries", "#/investments",
                LocalDate.now(clock));
        total(summary.total(), entries, reply);
        if (summary.funds().stream().anyMatch(fund -> !fund.shortSells().isEmpty())) {
            reply.missing("A sell is for more units than you held on its date, so these totals may be wrong",
                    "#/investments");
        }
        for (FundSummary fund : summary.funds()) {
            String name = navs.scheme(fund.schemeCode()).map(Scheme::name).orElse("Fund " + fund.schemeCode());
            if (fund.figures().value() == null) {
                reply.missing("No price is stored for " + name, "#/funds");
            } else if (fund.navDate() == null) {
                reply.value(name + ": value today", fund.figures().value(), "INR", entries);
            } else {
                int nav = reply.source(Answer.Kind.NAV, "NAV of " + fund.navDate(), "#/funds", fund.navDate());
                reply.value(name + ": value today", fund.figures().value(), "INR", entries, nav);
            }
        }
    }

    /** For a question about one fund or company: the totals of everything would not answer it. */
    void onlyAllTogether(Reply reply) {
        reply.missing("Ask can show your investments only all together, with the value of each fund. "
                + "For one fund or company, see the Investments page", "#/investments");
        reply.choice("All my investments together", "my investments");
    }

    void noPeriods(Reply reply) {
        reply.missing("Ask only has totals since your first entry, not for a day, month, year or other period",
                "#/investments");
        reply.choice("My totals since your first entry", "my investments");
    }

    private static void total(Figures total, int entries, Reply reply) {
        reply.value("Money you put in", total.invested(), "INR", entries);
        if (total.withdrawn() != null && total.withdrawn().signum() > 0) {
            reply.value("Money you took out", total.withdrawn(), "INR", entries);
        }
        reply.value("What it is worth", total.value(), "INR", entries);
        reply.value("Gain (a minus sign means a loss)", total.gain(), "INR", entries);
        reply.value("Yearly return (XIRR)" + (total.shortPeriod() ? ", over less than a year" : ""),
                total.xirrPercent(), "PERCENT", entries);
        if (total.pending() != null && total.pending().signum() > 0) {
            reply.value("Bought but not yet given units, not counted above", total.pending(), "INR", entries);
        }
        if (total.value() == null) {
            reply.missing("The total worth is not known: a fund has no price", "#/funds");
        } else if (total.xirrPercent() == null) {
            reply.missing("No yearly return can be worked out for these entries; the Investments page says why",
                    "#/investments");
        }
    }

    void dataStatus(Reply reply) {
        NavSummary summary = navStatus.summary();
        summary.latestNavDate().ifPresentOrElse(
                date -> reply.value("Newest fund price (NAV) stored is dated", date.toString(), "DATE",
                        reply.source(Answer.Kind.NAV, "Stored NAVs", "#/funds", date)),
                () -> reply.missing("No fund prices are stored yet", "#/funds"));
        if (summary.heldRows() > 0) {
            reply.value("Fund price rows waiting for your review", String.valueOf(summary.heldRows()), "COUNT",
                    reply.source(Answer.Kind.NAV, "Held NAV rows", "#/review", LocalDate.now(clock)));
        }
        if (!statements.held(1).isEmpty()) {
            reply.missing("Company figures are waiting for your review", "#/review");
        }
        if (prices.rows(HELD_ROWS_LOOKED_AT).stream().anyMatch(row -> row.resolution() == null)) {
            reply.missing("Share prices are waiting for your review", "#/review");
        }
    }
}
