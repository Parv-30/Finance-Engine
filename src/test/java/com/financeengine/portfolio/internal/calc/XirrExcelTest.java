package com.financeengine.portfolio.internal.calc;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** {@link Xirr} against answers Excel gave; see generate-excel-xirr-cases.ps1. */
class XirrExcelTest {

    private static final String CASES = "/portfolio/xirr/excel-xirr-cases.txt";
    private static final String DEFAULT_GUESS = "0.1";
    private static final double FALSE_ANSWER_NPV = 1e-6;
    private static final String NONE = "none";

    @Test
    void agreesWithExcelApartFromTheKnownCases() {
        List<Case> cases = cases();
        Map<String, String> disagreements = new LinkedHashMap<>();
        for (Case one : cases) {
            Xirr ours = Xirr.of(one.flows);
            if (!agrees(ours, one)) {
                String shown = ours == null ? NONE : ours.percent().toPlainString();
                disagreements.put(one.id, shown);
                System.out.println(one.id + " ours=" + shown + " excel{" + one.excel + "} flows=" + one.flowText);
            }
        }
        System.out.println("XIRR cases: " + cases.size() + ", disagreements: " + disagreements.size()
                + ", plain XIRR false but right with a guess: "
                + cases.stream().filter(Case::needsGuess).count());

        assertThat(cases).hasSize(367);
        assertThat(disagreements).containsExactlyInAnyOrderEntriesOf(knownDisagreements());
    }

    /**
     * Against Excel's plain XIRR where that is a true rate, and otherwise against what Excel finds
     * when given a guess. No true rate from Excel at all means there should be none here.
     */
    private static boolean agrees(Xirr ours, Case one) {
        Map<String, Double> answers = one.trueAnswers();
        Double plain = answers.get(DEFAULT_GUESS);
        Collection<Double> references = plain == null ? answers.values() : List.of(plain);
        if (ours == null) {
            return references.isEmpty();
        }
        return references.stream().anyMatch(rate -> matches(ours, rate));
    }

    /** Where {@link Xirr} is known to differ, with what it answers. */
    private static Map<String, String> knownDisagreements() {
        Map<String, String> known = new LinkedHashMap<>();
        // the rate lies outside the searched range, about -99.94% to 3678% a year
        Stream.of("boundary-003", "short-big-move-005", "short-big-move-007", "short-big-move-008",
                "short-big-move-010", "short-big-move-013", "extreme-001", "extreme-002", "extreme-007",
                "extreme-008", "extreme-010", "extreme-011", "extreme-013", "extreme-015")
                .forEach(id -> known.put(id, NONE));
        // the sign is the same at both ends of the range although Excel finds a rate inside it
        Stream.of("two-rates-002", "two-rates-004", "two-rates-005", "two-rates-006", "sign-changes-010",
                "sign-changes-016", "sign-changes-023", "sign-changes-024", "sign-changes-025",
                "sign-changes-028", "sign-changes-035", "sign-changes-036", "sign-changes-038",
                "sign-changes-039", "sign-changes-040", "sign-changes-041", "sign-changes-045",
                "sign-changes-049")
                .forEach(id -> known.put(id, NONE));
        // several rates within the searched range, so none is given although Excel picks one
        Stream.of("three-rates-001", "three-rates-002", "sign-changes-004", "sign-changes-032")
                .forEach(id -> known.put(id, NONE));
        // one rate within the searched range; Excel finds another above it
        known.put("sign-changes-007", "69.20");
        return known;
    }

    /** Ours is rounded to 0.01 of a percent; the rest is how closely Excel itself converges. */
    private static boolean matches(Xirr ours, double excelRate) {
        double excelPercent = excelRate * 100;
        double excelError = Math.max(1e-5, Math.abs(excelPercent) * 1e-7);
        return Math.abs(ours.percent().doubleValue() - excelPercent) <= 0.005 + excelError;
    }

    private static List<Case> cases() {
        try (InputStream in = XirrExcelTest.class.getResourceAsStream(CASES)) {
            assertThat(in).as("test resource " + CASES).isNotNull();
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            return reader.lines().filter(line -> !line.startsWith("#")).map(XirrExcelTest::parse).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Case parse(String line) {
        String[] parts = line.split("\\|");
        List<CashFlow> flows = Arrays.stream(parts[2].split(","))
                .map(flow -> flow.split(":"))
                .map(flow -> new CashFlow(LocalDate.parse(flow[0]), new BigDecimal(flow[1])))
                .toList();
        return new Case(parts[0], parts[1], flows, parts[2]);
    }

    private record Case(String id, String excel, List<CashFlow> flows, String flowText) {

        /**
         * By guess. An error is left out, and so is a rate that does not bring the flows to zero,
         * which XIRR sometimes returns instead of an error.
         */
        Map<String, Double> trueAnswers() {
            Map<String, Double> answers = new LinkedHashMap<>();
            for (String answer : excel.split(";")) {
                String[] parts = answer.split("[=@]");
                if (parts.length == 3 && !parts[2].equals("ERR")
                        && Double.parseDouble(parts[2]) < FALSE_ANSWER_NPV) {
                    answers.put(parts[0], Double.parseDouble(parts[1]));
                }
            }
            return answers;
        }

        /** Excel's plain XIRR gave a number that is no rate, and a guess led it to a true one. */
        boolean needsGuess() {
            String plain = excel.split(";")[0];
            return !plain.contains("#") && !trueAnswers().containsKey(DEFAULT_GUESS) && !trueAnswers().isEmpty();
        }
    }
}
