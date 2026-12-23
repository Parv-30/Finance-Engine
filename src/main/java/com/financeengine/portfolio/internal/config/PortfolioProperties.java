package com.financeengine.portfolio.internal.config;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * @param earliestDate no SIP start or trade date may be before it, so that a mistyped year is refused
 * @param stampDutyPercent taken from a purchase made on or after {@code stampDutyFrom}
 * @param allotmentMaxDays the longest gap between a trade date and the date of its price
 * @param zone decides which date is today
 */
@Validated
@ConfigurationProperties("finance.portfolio")
public record PortfolioProperties(
        @DefaultValue("0.005")
        @NotNull(message = "finance.portfolio.stamp-duty-percent is required")
        @DecimalMin(value = "0", message = "finance.portfolio.stamp-duty-percent must be at least 0")
        @DecimalMax(value = "1", message = "finance.portfolio.stamp-duty-percent must be at most 1")
        BigDecimal stampDutyPercent,
        @DefaultValue("2020-07-01")
        @NotNull(message = "finance.portfolio.stamp-duty-from is required")
        LocalDate stampDutyFrom,
        @DefaultValue("3")
        @Min(value = 0, message = "finance.portfolio.unit-decimals must not be negative")
        @Max(value = 8, message = "finance.portfolio.unit-decimals must be at most 8")
        int unitDecimals,
        @DefaultValue("10")
        @Min(value = 0, message = "finance.portfolio.allotment-max-days must not be negative")
        int allotmentMaxDays,
        @DefaultValue("Asia/Kolkata")
        @NotNull(message = "finance.portfolio.zone is required")
        ZoneId zone,
        @DefaultValue("1995-01-01")
        @NotNull(message = "finance.portfolio.earliest-date is required")
        LocalDate earliestDate) {
}
