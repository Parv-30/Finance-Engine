package com.financeengine.interestseval;

import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.marketdata.api.FundCatalogue;
import com.financeengine.marketdata.api.LeftOut;
import com.financeengine.marketdata.api.ListedFund;
import com.financeengine.marketdata.api.LoadedRange;
import com.financeengine.marketdata.api.NavPoint;
import com.financeengine.research.api.FundRankings;
import com.financeengine.research.api.Ranking;
import com.financeengine.research.api.RankingState;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * The made-up companies, funds and time that stand in for the other modules. Everything of the
 * interests module itself is the application's own.
 */
@TestConfiguration(proxyBeanMethods = false)
class StandIns {

    static class MadeUpCompanies implements Companies {

        private final Map<UUID, Company> companies = new LinkedHashMap<>();

        /** Company number {@code index} has the same ID and name every time. */
        static Company company(int index) {
            return new Company(new UUID(0, index + 1), "Made Up Company %05d".formatted(index),
                    Industry.GENERAL, ListingStatus.LISTED, List.of());
        }

        void holds(int count) {
            companies.clear();
            for (int i = 0; i < count; i++) {
                Company company = company(i);
                companies.put(company.id(), company);
            }
        }

        @Override
        public List<Company> all() {
            return List.copyOf(companies.values());
        }

        @Override
        public Optional<Company> company(UUID id) {
            return Optional.ofNullable(companies.get(id));
        }
    }

    static class MadeUpFunds implements FundCatalogue {

        volatile List<ListedFund> funds = List.of();

        @Override
        public List<ListedFund> directGrowthFunds() {
            return funds;
        }

        @Override
        public long priceRevision() {
            return 0;
        }

        @Override
        public List<LeftOut> leftOut(LocalDate pricedSince) {
            return List.of();
        }

        @Override
        public Optional<LoadedRange> loadedRange() {
            return Optional.empty();
        }

        @Override
        public Map<Integer, List<NavPoint>> series(List<Integer> schemeCodes, LocalDate from, LocalDate to) {
            return Map.of();
        }
    }

    /** Stands still until told to follow the system's clock, as the recovery measure needs. */
    static class EvaluationClock extends Clock {

        private static final Instant START = Instant.parse("2027-01-01T06:00:00Z");

        private volatile Instant fixed = START;

        void reset() {
            fixed = START;
        }

        void pass(long seconds) {
            fixed = fixed.plusSeconds(seconds);
        }

        void followSystem() {
            fixed = null;
        }

        /** Stands still at the present, so that nothing done while it followed the system lies ahead. */
        void stopNow() {
            fixed = Instant.now();
        }

        @Override
        public Instant instant() {
            Instant now = fixed;
            return now == null ? Instant.now() : now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            throw new UnsupportedOperationException();
        }
    }

    @Bean
    @Primary
    MadeUpCompanies madeUpCompanies() {
        return new MadeUpCompanies();
    }

    @Bean
    @Primary
    MadeUpFunds madeUpFunds() {
        return new MadeUpFunds();
    }

    /** Loaded, and ranking nothing, so that equal funds are ordered by name. */
    @Bean
    @Primary
    FundRankings madeUpRankings() {
        return (group, category, limit) -> new Ranking(RankingState.READY, LocalDate.of(2027, 1, 1), List.of(),
                Map.of(), 0, List.of());
    }

    @Bean
    @Primary
    EvaluationClock evaluationClock() {
        return new EvaluationClock();
    }
}
