package com.financeengine.web.internal.portfolio;

import static com.financeengine.web.internal.portfolio.Decimals.text;

import com.financeengine.portfolio.api.Figures;
import com.financeengine.portfolio.api.FundSummary;
import com.financeengine.portfolio.api.PortfolioSummary;
import java.time.LocalDate;
import java.util.List;

record SummaryResponse(List<Fund> funds, Totals total) {

    record Fund(int schemeCode, String units, LocalDate navDate, Totals figures) {

        static Fund of(FundSummary fund) {
            return new Fund(fund.schemeCode(), text(fund.units()), fund.navDate(), Totals.of(fund.figures()));
        }
    }

    record Totals(String invested, String withdrawn, String value, String gain, String xirrPercent,
            boolean shortPeriod, String pending) {

        static Totals of(Figures figures) {
            return new Totals(text(figures.invested()), text(figures.withdrawn()), text(figures.value()),
                    text(figures.gain()), text(figures.xirrPercent()), figures.shortPeriod(),
                    text(figures.pending()));
        }
    }

    static SummaryResponse of(PortfolioSummary summary) {
        return new SummaryResponse(summary.funds().stream().map(Fund::of).toList(), Totals.of(summary.total()));
    }
}
