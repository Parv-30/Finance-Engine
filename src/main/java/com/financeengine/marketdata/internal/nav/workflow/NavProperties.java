package com.financeengine.marketdata.internal.nav.workflow;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * @param scheduleEnabled false stops the automatic daily run; runs can still be started by hand
 * @param zone decides which date is today
 * @param maxRangeDays the most dates one history request covers, its first and last included
 * @param backfillEnabled false stops a backfill being started, and a running one asking for more
 * @param backfillGap the shortest time between two requests of a backfill; at least 2 minutes unless
 *        the history is served by this computer
 * @param maxJumpPercent a new price further than this from the fund's earlier one is held for review
 * @param jumpMaxGapDays prices further apart than this are not compared
 */
@Validated
@ConfigurationProperties("finance.marketdata.nav")
public record NavProperties(
        @NotNull(message = "finance.marketdata.nav.latest-url is required")
        URI latestUrl,
        @NotNull(message = "finance.marketdata.nav.history-url is required")
        URI historyUrl,
        @DefaultValue("true") boolean historyEnabled,
        @DefaultValue("true") boolean scheduleEnabled,
        @DefaultValue("Asia/Kolkata")
        @NotNull(message = "finance.marketdata.nav.zone is required")
        ZoneId zone,
        @DefaultValue("data/nav")
        @NotNull(message = "finance.marketdata.nav.cache-dir is required")
        Path cacheDir,
        @DefaultValue("62914560")
        @Min(value = 1, message = "finance.marketdata.nav.max-bytes must be at least 1")
        long maxBytes,
        @DefaultValue("10000")
        @Min(value = 1, message = "finance.marketdata.nav.min-rows must be at least 1")
        int minRows,
        @DefaultValue("5")
        @NotNull(message = "finance.marketdata.nav.max-held-percent is required")
        @DecimalMin(value = "0", message = "finance.marketdata.nav.max-held-percent must be at least 0")
        @DecimalMax(value = "100", message = "finance.marketdata.nav.max-held-percent must be at most 100")
        BigDecimal maxHeldPercent,
        @DefaultValue("7")
        @Min(value = 0, message = "finance.marketdata.nav.overlap-days must not be negative")
        int overlapDays,
        @DefaultValue("31")
        @Max(value = 31, message = "finance.marketdata.nav.max-range-days must be at most 31")
        int maxRangeDays,
        @DefaultValue("true") boolean backfillEnabled,
        @DefaultValue("2m")
        @NotNull(message = "finance.marketdata.nav.backfill-gap is required")
        Duration backfillGap,
        @DefaultValue("25")
        @NotNull(message = "finance.marketdata.nav.max-jump-percent is required")
        @DecimalMin(value = "1", message = "finance.marketdata.nav.max-jump-percent must be at least 1")
        BigDecimal maxJumpPercent,
        @DefaultValue("30")
        @Min(value = 0, message = "finance.marketdata.nav.jump-max-gap-days must not be negative")
        int jumpMaxGapDays) {

    private static final Duration SHORTEST_PUBLISHER_GAP = Duration.ofMinutes(2);

    @AssertTrue(message = "finance.marketdata.nav.backfill-gap must not be negative")
    public boolean isBackfillGapNotNegative() {
        return backfillGap == null || !backfillGap.isNegative();
    }

    @AssertTrue(message = "finance.marketdata.nav.backfill-gap must be at least 2m for another computer's history-url")
    public boolean isBackfillGapLongEnoughForAPublisher() {
        return historyUrl == null || backfillGap == null || isThisComputer(historyUrl.getHost())
                || backfillGap.compareTo(SHORTEST_PUBLISHER_GAP) >= 0;
    }

    // By its text alone: a name is not looked up.
    private static boolean isThisComputer(String host) {
        return host != null && ("localhost".equalsIgnoreCase(host) || "[::1]".equals(host)
                || host.matches("127(\\.[0-9]{1,3}){3}"));
    }

    @AssertTrue(message = "finance.marketdata.nav.latest-url must be an http or https address")
    public boolean isLatestUrlAnAddress() {
        return latestUrl == null || isWebAddress(latestUrl);
    }

    // The dates are added as the query.
    @AssertTrue(message = "finance.marketdata.nav.history-url must be an http or https address without a query")
    public boolean isHistoryUrlAnAddressWithoutAQuery() {
        return historyUrl == null || isWebAddress(historyUrl) && historyUrl.getRawQuery() == null;
    }

    // A range starts overlap-days before what is covered, so a shorter one would never move forward.
    @AssertTrue(message = "finance.marketdata.nav.max-range-days must be more than overlap-days plus 1")
    public boolean isRangeLongEnoughToAdvance() {
        return maxRangeDays > overlapDays + 1L;
    }

    private static boolean isWebAddress(URI url) {
        return ("http".equalsIgnoreCase(url.getScheme()) || "https".equalsIgnoreCase(url.getScheme()))
                && url.getHost() != null;
    }
}
