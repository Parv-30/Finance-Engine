package com.financeengine.research.internal.calc;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/** The thresholds and weights of one scorecard version, read from a resource file. */
public final class Scorecard {

    private static final String CURRENT = "1";

    /** A metric scores 0 at or beyond {@code zero} and 100 at or beyond {@code full}. */
    public record Rule(ScoreComponent component, Metric metric, BigDecimal zero, BigDecimal full) {
    }

    private final String version;
    private final Map<ScoreComponent, BigDecimal> weights = new EnumMap<>(ScoreComponent.class);
    private final List<Rule> general;
    private final List<Rule> lender;

    private Scorecard(Properties file) {
        version = required(file, "version");
        for (ScoreComponent component : ScoreComponent.values()) {
            weights.put(component, new BigDecimal(required(file, "weight." + component)));
        }
        BigDecimal total = weights.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        if (total.compareTo(BigDecimal.valueOf(100)) != 0) {
            throw new IllegalStateException("Scorecard weights must add up to 100, not " + total);
        }
        general = rules(file, "general");
        lender = rules(file, "lender");
    }

    public static Scorecard current() {
        return load(CURRENT);
    }

    public static Scorecard load(String version) {
        String name = "/research/scorecard-" + version + ".properties";
        try (InputStream stream = Scorecard.class.getResourceAsStream(name)) {
            if (stream == null) {
                throw new IllegalStateException("No scorecard " + name);
            }
            Properties file = new Properties();
            file.load(stream);
            return from(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static Scorecard from(Properties file) {
        return new Scorecard(file);
    }

    public String version() {
        return version;
    }

    public BigDecimal weight(ScoreComponent component) {
        return weights.get(component);
    }

    /** By component; none for an insurer, which is not scored. */
    public List<Rule> metrics(CompanyKind kind) {
        return switch (kind) {
            case GENERAL -> general;
            case BANK, NBFC -> lender;
            case INSURER -> List.of();
        };
    }

    private static List<Rule> rules(Properties file, String group) {
        List<Rule> rules = new ArrayList<>();
        for (ScoreComponent component : ScoreComponent.values()) {
            for (String name : required(file, group + "." + component).split(",")) {
                rules.add(rule(file, group, component, Metric.valueOf(name)));
            }
        }
        return List.copyOf(rules);
    }

    private static Rule rule(Properties file, String group, ScoreComponent component,
            Metric metric) {
        String[] ends = required(file, group + "." + metric).split(",");
        Rule rule = new Rule(component, metric, new BigDecimal(ends[0]), new BigDecimal(ends[1]));
        if (rule.zero().compareTo(rule.full()) == 0) {
            throw new IllegalStateException("No range for " + group + "." + metric);
        }
        return rule;
    }

    private static String required(Properties file, String key) {
        String value = file.getProperty(key);
        if (value == null) {
            throw new IllegalStateException("Scorecard has no " + key);
        }
        return value.strip();
    }
}
