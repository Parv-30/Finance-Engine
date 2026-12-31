package com.financeengine.web.internal.alerts;

import com.financeengine.engine.api.DeadDeliveries;
import com.financeengine.engine.api.EngineRuns;
import com.financeengine.engine.api.Repair;
import com.financeengine.engine.api.RepairStatus;
import com.financeengine.engine.api.Repairs;
import com.financeengine.engine.api.RunQuery;
import com.financeengine.engine.api.RunStatus;
import com.financeengine.engine.api.RunSummary;
import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.StatementReview;
import com.financeengine.marketdata.api.HeldReview;
import com.financeengine.marketdata.api.NavFreshness;
import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.api.NavPoint;
import com.financeengine.marketdata.api.NavStatus;
import com.financeengine.marketdata.api.PricePoint;
import com.financeengine.marketdata.api.PriceReview;
import com.financeengine.marketdata.api.PriceSeries;
import com.financeengine.marketdata.api.SharePrices;
import com.financeengine.portfolio.api.Portfolio;
import com.financeengine.portfolio.api.PortfolioAlerts;
import com.financeengine.portfolio.api.StuckPurchase;
import com.financeengine.research.api.ScreenEntry;
import com.financeengine.research.api.ShortlistAlerts;
import com.financeengine.research.api.Shortlists;
import com.financeengine.web.internal.alerts.Alert.Severity;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Worked out at each request and stored nowhere. Each part is tried on its own: one that fails is
 * reported as not checked, so that silence always means that it was looked at.
 */
@RestController
@RequestMapping("/api/v1/alerts")
@EnableConfigurationProperties(AlertProperties.class)
class AlertsController {

    private static final Logger log = LoggerFactory.getLogger(AlertsController.class);

    /** The most of anything that is counted; a full list is worded as "or more". */
    private static final int MOST = 200;

    /** Weekends and market holidays leave shorter gaps than this; a longer one is missing prices. */
    private static final int LONGEST_GAP_DAYS = 7;

    /** As in the shortlist's falls, which give no figure for a span that holds such a drop. */
    private static final BigDecimal SHARP_DROP_PERCENT = BigDecimal.valueOf(12);

    private static final String ENGINE = "#/engine";
    private static final String REVIEW = "#/review";
    private static final String INVESTMENTS = "#/investments";
    private static final String SHORTLIST = "#/shortlist";
    private static final String NOT_A_SELL_SIGNAL = " A fall is a reason to look, not a signal to sell.";

    /** What the owner calls each job; the pages use the same names. */
    private static final Map<String, String> JOBS = Map.of(
            "marketdata.nav-collection", "daily price download",
            "marketdata.nav-backfill", "price history download",
            "marketdata.nav-reload", "price reload",
            "filings.collect-site", "company website check",
            "filings.read-pdf", "report reading",
            "filings.risk-notes", "risk notes",
            "research.explain", "company explanation",
            "engine.repair", "repair check");

    private final AlertProperties settings;
    private final Clock clock;
    private final ZoneId zone;
    private final int sharePriceStaleDays;
    private final ObjectProvider<Repairs> repairs;
    private final EngineRuns runs;
    private final DeadDeliveries deliveries;
    private final NavFreshness freshness;
    private final HeldReview heldNavs;
    private final StatementReview statements;
    private final PriceReview heldPrices;
    private final PortfolioAlerts portfolioAlerts;
    private final Portfolio portfolio;
    private final ShortlistAlerts shortlistAlerts;
    private final Shortlists shortlists;
    private final Companies companies;
    private final SharePrices sharePrices;
    private final NavStatus navStatus;
    private final NavHistory navs;

    AlertsController(AlertProperties settings, Clock clock,
            @Value("${finance.marketdata.nav.zone:Asia/Kolkata}") String zone,
            @Value("${finance.research.stale-price-days:10}") int sharePriceStaleDays,
            ObjectProvider<Repairs> repairs, EngineRuns runs, DeadDeliveries deliveries, NavFreshness freshness,
            HeldReview heldNavs, StatementReview statements, PriceReview heldPrices,
            PortfolioAlerts portfolioAlerts, Portfolio portfolio, ShortlistAlerts shortlistAlerts,
            Shortlists shortlists, Companies companies, SharePrices sharePrices, NavStatus navStatus,
            NavHistory navs) {
        this.settings = settings;
        this.clock = clock;
        this.zone = ZoneId.of(zone);
        this.sharePriceStaleDays = sharePriceStaleDays;
        this.repairs = repairs;
        this.runs = runs;
        this.deliveries = deliveries;
        this.freshness = freshness;
        this.heldNavs = heldNavs;
        this.statements = statements;
        this.heldPrices = heldPrices;
        this.portfolioAlerts = portfolioAlerts;
        this.portfolio = portfolio;
        this.shortlistAlerts = shortlistAlerts;
        this.shortlists = shortlists;
        this.companies = companies;
        this.sharePrices = sharePrices;
        this.navStatus = navStatus;
        this.navs = navs;
    }

    @GetMapping
    List<Alert> alerts() {
        List<Alert> alerts = new ArrayList<>();
        check(alerts, "Could not check for repairs waiting for you", ENGINE, this::waitingRepairs);
        check(alerts, "Could not check for failed jobs", ENGINE, this::failedRuns);
        check(alerts, "Could not check for failed updates between parts of the app", ENGINE, this::deadDeliveries);
        check(alerts, "Could not check how old the fund prices are", ENGINE, this::oldNavs);
        check(alerts, "Could not check for fund price rows waiting for review", REVIEW, () -> waiting(
                heldNavs.rows(MOST).stream().filter(row -> row.resolution() == null).count(), "fund price row"));
        check(alerts, "Could not check for company results waiting for review", REVIEW,
                () -> waiting(statements.held(MOST).size(), "company result"));
        check(alerts, "Could not check for share price rows waiting for review", REVIEW, () -> waiting(
                heldPrices.rows(MOST).stream().filter(row -> row.resolution() == null).count(), "share price row"));
        check(alerts, "Could not check for stuck SIP purchases", INVESTMENTS, this::stuckPurchases);
        check(alerts, "Could not check your funds for falls", INVESTMENTS, this::fundFalls);
        check(alerts, "Could not check that your funds have the prices needed", INVESTMENTS, this::uncheckedFunds);
        check(alerts, "Could not check your shortlisted shares for falls", SHORTLIST, this::shareFalls);
        check(alerts, "Could not check that your shortlisted shares have the prices needed", SHORTLIST,
                this::uncheckedShares);
        return alerts;
    }

    // Only the type is logged, as a message may hold private values.
    private static void check(List<Alert> alerts, String failure, String href, Supplier<List<Alert>> part) {
        try {
            alerts.addAll(part.get());
        } catch (RuntimeException e) {
            log.warn("{}: {}", failure, e.getClass().getName());
            alerts.add(notChecked(failure, "This is not an all clear. Reload the page later.", href));
        }
    }

    private static Alert notChecked(String title, String whatToDo, String href) {
        return new Alert("NOT_CHECKED", Severity.ACT, title, whatToDo, href, null);
    }

    private List<Alert> waitingRepairs() {
        List<Repair> proposed = repairs.getObject().repairs(MOST).stream()
                .filter(repair -> repair.status() == RepairStatus.PROPOSED)
                .toList();
        if (proposed.isEmpty()) {
            return List.of();
        }
        String title = proposed.size() == 1 ? "1 repair is waiting for your decision"
                : proposed.size() + " repairs are waiting for your decision";
        return List.of(new Alert("REPAIR_WAITING", Severity.ACT, title,
                "Open the Engine page, read what would change, then approve or reject it.", ENGINE,
                date(proposed.getFirst().createdAt())));
    }

    private List<Alert> failedRuns() {
        return runs.workflows().stream()
                .flatMap(workflow -> stillFailed(workflow.name()).stream())
                .toList();
    }

    private Optional<Alert> stillFailed(String workflow) {
        Optional<RunSummary> failed = newest(workflow, RunStatus.FAILED);
        Optional<RunSummary> succeeded = newest(workflow, RunStatus.SUCCEEDED);
        return failed
                .filter(run -> succeeded.isEmpty() || run.createdAt().isAfter(succeeded.get().createdAt()))
                .map(run -> new Alert("RUN_FAILED", Severity.ACT, "A background job failed: " + JOBS.getOrDefault(workflow, "another job"),
                        "Open the Engine page to see what failed and retry it.", ENGINE,
                        date(run.finishedAt() != null ? run.finishedAt() : run.createdAt())));
    }

    private Optional<RunSummary> newest(String workflow, RunStatus status) {
        return runs.runs(new RunQuery(Optional.of(workflow), Optional.of(status), 1)).stream().findFirst();
    }

    private List<Alert> deadDeliveries() {
        int dead = deliveries.dead(MOST).size();
        if (dead == 0) {
            return List.of();
        }
        return List.of(new Alert("DELIVERY_FAILED", Severity.ACT,
                "Updates between parts of the app failed: " + count(dead),
                "Some figures may be out of date. Open the Engine page to retry them.", ENGINE, null));
    }

    private List<Alert> oldNavs() {
        Optional<LocalDate> old = freshness.newerThan(settings.navStaleDays());
        if (old.isPresent()) {
            return List.of(new Alert("NAVS_OLD", Severity.ACT, "Fund prices are old",
                    "The newest price (NAV) is dated " + old.get()
                            + ". Check on the Engine page that the daily download is working.",
                    ENGINE, old.get()));
        }
        // no date is "old", so an empty table would otherwise read as all well
        if (navStatus.summary().latestNavDate().isEmpty()) {
            return List.of(notChecked("No fund prices are stored yet",
                    "Check on the Engine page that the daily download is working.", ENGINE));
        }
        return List.of();
    }

    private static List<Alert> waiting(long open, String what) {
        if (open == 0) {
            return List.of();
        }
        String title = open == 1 ? "1 " + what + " is waiting for your review"
                : count(open) + " " + what + "s are waiting for your review";
        return List.of(new Alert("ROWS_HELD", Severity.ACT, title,
                "These failed a check and are not used until you accept or reject them.", REVIEW, null));
    }

    private static String count(long number) {
        return number >= MOST ? MOST + " or more" : Long.toString(number);
    }

    private List<Alert> stuckPurchases() {
        return portfolioAlerts.stuck(settings.stuckDays()).stream()
                .map(stuck -> new Alert("PURCHASE_STUCK", Severity.ACT,
                        "A SIP purchase in " + stuck.fundName() + " is still waiting",
                        "The purchase of Rs " + stuck.amount().toPlainString() + " dated " + stuck.tradeDate()
                                + " has no units yet. " + whatToDo(stuck.why()),
                        INVESTMENTS, stuck.tradeDate()))
                .toList();
    }

    // Only the last one puts the payment in doubt; the others are the app's own missing prices.
    private static String whatToDo(StuckPurchase.Why why) {
        return switch (why) {
            case HISTORY_NOT_LOADED -> "The fund's price history has not been loaded back to that date. This does "
                    + "not mean the payment failed. Do not mark it as failed for this: open Investments and press "
                    + "Load past prices. If it still waits after that, enter the units from your statement.";
            case PRICE_NOT_CERTAIN -> "The price for that date is not stored, or is not certain. This does not "
                    + "mean the payment failed. Do not mark it as failed for this: look on the Review page for a "
                    + "price waiting for you and on the Engine page that the daily download works, or enter the "
                    + "units from your statement.";
            case UNEXPLAINED -> "Check with your bank that it was paid, then confirm it or mark it as failed.";
        };
    }

    private List<Alert> fundFalls() {
        return portfolioAlerts.falls(settings.fundFallPercent(), settings.fallDays()).stream()
                .map(fall -> new Alert("FUND_FELL", Severity.KNOW,
                        fall.fundName() + " is " + fall.percent().toPlainString() + "% below its recent high",
                        "It was " + fall.highestNav().toPlainString() + " on " + fall.highestDate() + " and "
                                + fall.latestNav().toPlainString() + " on " + fall.latestDate() + "."
                                + NOT_A_SELL_SIGNAL,
                        INVESTMENTS, fall.latestDate()))
                .toList();
    }

    // A fall not found in only part of the days says nothing about the rest of them.
    private List<Alert> uncheckedFunds() {
        LocalDate today = today();
        LocalDate from = today.minusDays(settings.fallDays());
        long unchecked = portfolio.summary().funds().stream()
                .filter(fund -> fund.units().signum() > 0)
                .filter(fund -> !covers(navs.series(fund.schemeCode(), from, today).stream().map(NavPoint::date)
                        .toList(), from, today.minusDays(settings.navStaleDays())))
                .count();
        if (unchecked == 0) {
            return List.of();
        }
        return List.of(notChecked("Falls could not be checked for " + unchecked + " of your funds",
                "Prices are missing for part of the last " + settings.fallDays()
                        + " days, so this is not an all clear. Check on the Engine page that the price history "
                        + "has been downloaded.",
                INVESTMENTS));
    }

    /** Whether the dates, oldest first, run from about {@code from} to a recent day without a hole. */
    private static boolean covers(List<LocalDate> dates, LocalDate from, LocalDate recent) {
        if (dates.isEmpty() || dates.getLast().isBefore(recent)) {
            return false;
        }
        LocalDate previous = from;
        for (LocalDate date : dates) {
            if (date.isAfter(previous.plusDays(LONGEST_GAP_DAYS))) {
                return false;
            }
            previous = date;
        }
        return true;
    }

    private List<Alert> shareFalls() {
        return shortlistAlerts.falls(settings.shareFallPercent(), settings.fallDays()).stream()
                .map(fall -> new Alert("SHARE_FELL", Severity.KNOW,
                        fall.companyName() + " is " + fall.percent().toPlainString() + "% below its recent high",
                        "The share price was Rs " + fall.highestClose().toPlainString() + " on "
                                + fall.highestDate() + " and Rs " + fall.latestClose().toPlainString() + " on "
                                + fall.latestDate() + "." + NOT_A_SELL_SIGNAL,
                        "#/companies/" + fall.companyId(), fall.latestDate()))
                .toList();
    }

    private List<Alert> uncheckedShares() {
        List<ScreenEntry> shortlisted = shortlists.shortlists(1).stream()
                .findFirst()
                .flatMap(newest -> shortlists.shortlist(newest.id()))
                .map(saved -> saved.result().passed())
                .orElse(List.of());
        LocalDate today = today();
        return shortlisted.stream()
                .flatMap(entry -> whyNotChecked(entry, today)
                        .map(why -> new Alert("NOT_CHECKED", Severity.ACT,
                                "Falls could not be checked for " + entry.companyName(),
                                why + " This is not an all clear.", "#/companies/" + entry.companyId(), null))
                        .stream())
                .toList();
    }

    /** Empty if the closes cover the days and can all be compared. */
    private Optional<String> whyNotChecked(ScreenEntry entry, LocalDate today) {
        LocalDate from = today.minusDays(settings.fallDays());
        Optional<PriceSeries> found = companies.company(entry.companyId())
                .map(Company::isins)
                .map(isins -> sharePrices.series(isins, from, today));
        if (found.isPresent() && !found.get().suspectDates().isEmpty()) {
            return Optional.of("The price moved sharply, or its listings disagreed, on "
                    + found.get().suspectDates().stream().map(LocalDate::toString)
                            .collect(Collectors.joining(", "))
                    + ". If there was a split, bonus or consolidation, record it on the company's page.");
        }
        if (found.isPresent() && !found.get().breakDates().isEmpty()) {
            return Optional.of("A merger, demerger or similar action has no known effect on the price. "
                    + "Record its effect on the company's page.");
        }
        List<PricePoint> points = found.map(PriceSeries::points).orElse(List.of());
        boolean covered = covers(points.stream().map(PricePoint::date).toList(), from,
                today.minusDays(sharePriceStaleDays));
        if (!covered || points.getLast().adjustedClose() == null) {
            return Optional.of("Share prices are missing for part of the last " + settings.fallDays()
                    + " days. Import them.");
        }
        return sharpDropAfterHigh(points).map(date -> "The share price dropped sharply on " + date
                + " with no action recorded, so any fall figure would be wrong if there was a bonus, split or "
                + "demerger. If there was one, record it on the company's page. If not, the price really did "
                + "fall: look into why.");
    }

    /** The first day after the highest close that fell by more than a sharp drop. */
    private static Optional<LocalDate> sharpDropAfterHigh(List<PricePoint> points) {
        int highest = 0;
        for (int i = 1; i < points.size(); i++) {
            if (points.get(i).adjustedClose().compareTo(points.get(highest).adjustedClose()) >= 0) {
                highest = i;
            }
        }
        for (int i = highest + 1; i < points.size(); i++) {
            BigDecimal before = points.get(i - 1).adjustedClose();
            if (before.subtract(points.get(i).adjustedClose()).multiply(BigDecimal.valueOf(100))
                    .compareTo(SHARP_DROP_PERCENT.multiply(before)) > 0) {
                return Optional.of(points.get(i).date());
            }
        }
        return Optional.empty();
    }

    private LocalDate today() {
        return date(clock.instant());
    }

    private LocalDate date(Instant instant) {
        return LocalDate.ofInstant(instant, zone);
    }
}
