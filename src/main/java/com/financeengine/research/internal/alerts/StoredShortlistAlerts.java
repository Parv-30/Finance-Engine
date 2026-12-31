package com.financeengine.research.internal.alerts;

import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.marketdata.api.PricePoint;
import com.financeengine.marketdata.api.PriceSeries;
import com.financeengine.marketdata.api.SharePrices;
import com.financeengine.research.api.SavedShortlist;
import com.financeengine.research.api.ScreenEntry;
import com.financeengine.research.api.ShareFall;
import com.financeengine.research.api.ShortlistAlerts;
import com.financeengine.research.api.Shortlists;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class StoredShortlistAlerts implements ShortlistAlerts {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /**
     * A one day drop above this inside a fall may be an unrecorded bonus, split or demerger, which
     * the jump limit of the prices is too wide to mark: a one for five bonus is only 16.7 percent.
     */
    private static final BigDecimal SHARP_DROP_PERCENT = BigDecimal.valueOf(12);

    private final Shortlists shortlists;
    private final Companies companies;
    private final SharePrices prices;
    private final Clock clock;
    private final ZoneId zone;

    @Autowired
    StoredShortlistAlerts(Shortlists shortlists, Companies companies, SharePrices prices, Clock clock,
            @Value("${finance.marketdata.nav.zone:Asia/Kolkata}") ZoneId zone) {
        this.shortlists = shortlists;
        this.companies = companies;
        this.prices = prices;
        this.clock = clock;
        this.zone = zone;
    }

    @Override
    public List<ShareFall> falls(BigDecimal percent, int days) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), zone);
        return shortlisted().stream()
                .flatMap(entry -> fall(entry, percent, today.minusDays(days), today).stream())
                .toList();
    }

    private List<ScreenEntry> shortlisted() {
        return shortlists.shortlists(1).stream()
                .findFirst()
                .flatMap(newest -> shortlists.shortlist(newest.id()))
                .map(SavedShortlist::result)
                .map(result -> result.passed())
                .orElse(List.of());
    }

    // What cannot be compared is left out here; the caller reports such companies.
    private Optional<ShareFall> fall(ScreenEntry entry, BigDecimal percent, LocalDate from, LocalDate to) {
        // a move that may be an unrecorded split, bonus or consolidation makes any percentage a guess
        List<PricePoint> points = companies.company(entry.companyId())
                .map(Company::isins)
                .map(isins -> prices.series(isins, from, to))
                .filter(series -> series.suspectDates().isEmpty())
                .map(PriceSeries::points)
                .orElse(List.of());
        if (points.isEmpty() || points.getLast().adjustedClose() == null) {
            return Optional.empty();
        }
        PricePoint latest = points.getLast();
        PricePoint highest = points.stream()
                .filter(point -> point.adjustedClose() != null)
                .reduce((high, point) -> point.adjustedClose().compareTo(high.adjustedClose()) >= 0 ? point : high)
                .orElseThrow();
        if (dropsSharply(points.subList(points.indexOf(highest), points.size()))) {
            return Optional.empty();
        }
        BigDecimal drop = highest.adjustedClose().subtract(latest.adjustedClose()).multiply(HUNDRED);
        if (highest.adjustedClose().signum() <= 0
                || drop.compareTo(percent.multiply(highest.adjustedClose())) < 0) {
            return Optional.empty();
        }
        return Optional.of(new ShareFall(entry.companyId(), entry.companyName(), rupees(highest), highest.date(),
                rupees(latest), latest.date(),
                drop.divide(highest.adjustedClose(), 2, RoundingMode.HALF_UP)));
    }

    private static boolean dropsSharply(List<PricePoint> fromHigh) {
        for (int i = 1; i < fromHigh.size(); i++) {
            BigDecimal before = fromHigh.get(i - 1).adjustedClose();
            BigDecimal after = fromHigh.get(i).adjustedClose();
            if (before != null && after != null && before.subtract(after).multiply(HUNDRED)
                    .compareTo(SHARP_DROP_PERCENT.multiply(before)) > 0) {
                return true;
            }
        }
        return false;
    }

    private static BigDecimal rupees(PricePoint point) {
        return point.adjustedClose().setScale(2, RoundingMode.HALF_UP);
    }
}
