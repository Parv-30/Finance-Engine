package com.financeengine.marketdata.internal.price;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * @param inboxDir where the owner places price files
 * @param jumpPercent a move larger than this between two stored days, with no action recorded, is
 *        flagged
 * @param zone decides which date is today
 */
@Validated
@ConfigurationProperties("finance.marketdata.price")
record PriceProperties(
        @DefaultValue("data/prices/inbox")
        @NotNull(message = "finance.marketdata.price.inbox-dir is required")
        Path inboxDir,
        @DefaultValue("40")
        @NotNull(message = "finance.marketdata.price.jump-percent is required")
        @DecimalMin(value = "0", inclusive = false,
                message = "finance.marketdata.price.jump-percent must be above 0")
        BigDecimal jumpPercent,
        @DefaultValue("Asia/Kolkata")
        @NotNull(message = "finance.marketdata.price.zone is required")
        ZoneId zone) {
}
