package com.financeengine.filings.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Only years with an accepted XBRL statement are measured.
 *
 * @param switchedOnVersion the reader version automatic acceptance is switched on for, empty if none
 * @param yearsHeldXbrl company years with a basis left out because their XBRL is held for review
 * @param filesNotRead files with XBRL for the year that no read finished with a reader version, so that they
 *         are in no version's counts but as missing figures
 * @param versions the current one first; a version with nothing measured is left out
 */
public record AccuracyReport(String currentVersion, String switchedOnVersion, int filesNotRead,
        int yearsHeldXbrl, List<Version> versions) {

    /**
     * @param statements company years with a basis that this version read
     * @param statementsAccepted those the checks accept, or would accept if switched on, without XBRL
     * @param figures the XBRL figures of those statements
     * @param figuresAccepted how many of them are accepted, without XBRL
     * @param figuresJudged how many could be accepted by any of the files held, in any order of arrival and
     *         with XBRL of other years; the wrong figures are among these
     * @param uncheckedAccepted figures that could be accepted and that XBRL does not give, so nothing says
     *         they are right
     * @param filesNotRead files with XBRL for the year that other reads know of and this version has not read
     * @param reading every file with XBRL for the year, against XBRL, also where the checks held it; all
     *         the figures of a file in {@code filesNotRead} are missing
     * @param wrongAccepted the number that matters: figures that could be accepted and differ from XBRL
     */
    public record Version(String readerVersion, int statements, int statementsAccepted, int figures,
            int figuresAccepted, int figuresJudged, int uncheckedAccepted, int filesNotRead, Counts reading,
            List<OfCompany> companies,
            List<OfItem> items, List<WrongFigure> wrongAccepted) {
    }

    public record Counts(int correct, int wrong, int missing) {

        public int total() {
            return correct + wrong + missing;
        }
    }

    public record OfCompany(UUID companyId, String name, Counts reading) {
    }

    public record OfItem(Item item, Counts reading) {
    }

    /**
     * @param byChecks the checks did accept it, rather than only would have
     * @param read as printed, in units of {@code readUnitScale} rupees for money
     */
    public record WrongFigure(UUID companyId, String company, LocalDate periodEnd, Basis basis, Item item,
            BigDecimal read, BigDecimal readUnitScale, BigDecimal xbrl, BigDecimal xbrlUnitScale, UUID documentId,
            int page, boolean byChecks) {
    }
}
