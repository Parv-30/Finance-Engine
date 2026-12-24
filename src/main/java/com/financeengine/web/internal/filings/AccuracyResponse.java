package com.financeengine.web.internal.filings;

import com.financeengine.filings.api.AccuracyReport;
import com.financeengine.filings.api.Basis;
import com.financeengine.filings.api.Item;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** The accuracy report as version 1 sends it. Decimals are strings. */
record AccuracyResponse(String currentVersion, String switchedOnVersion, int filesNotRead, int yearsHeldXbrl,
        List<Version> versions) {

    record Version(String readerVersion, int statements, int statementsAccepted, int figures, int figuresAccepted,
            int figuresJudged, int uncheckedAccepted, int filesNotRead, Counts reading,
        List<OfCompany> companies, List<OfItem> items,
            List<WrongFigure> wrongAccepted) {

        static Version of(AccuracyReport.Version version) {
            return new Version(version.readerVersion(), version.statements(), version.statementsAccepted(),
                    version.figures(), version.figuresAccepted(), version.figuresJudged(),
                    version.uncheckedAccepted(), version.filesNotRead(),
                    Counts.of(version.reading()),
                    version.companies().stream()
                            .map(one -> new OfCompany(one.companyId(), one.name(), Counts.of(one.reading())))
                            .toList(),
                    version.items().stream()
                            .map(one -> new OfItem(one.item(), Counts.of(one.reading())))
                            .toList(),
                    version.wrongAccepted().stream().map(WrongFigure::of).toList());
        }
    }

    record Counts(int correct, int wrong, int missing, int total) {

        static Counts of(AccuracyReport.Counts counts) {
            return new Counts(counts.correct(), counts.wrong(), counts.missing(), counts.total());
        }
    }

    record OfCompany(UUID companyId, String name, Counts reading) {
    }

    record OfItem(Item item, Counts reading) {
    }

    record WrongFigure(UUID companyId, String company, LocalDate periodEnd, Basis basis, Item item, String read,
            String readUnitScale, String xbrl, String xbrlUnitScale, UUID documentId, int page, boolean byChecks) {

        static WrongFigure of(AccuracyReport.WrongFigure wrong) {
            return new WrongFigure(wrong.companyId(), wrong.company(), wrong.periodEnd(), wrong.basis(),
                    wrong.item(), wrong.read().toPlainString(), wrong.readUnitScale().toPlainString(),
                    wrong.xbrl().toPlainString(), wrong.xbrlUnitScale().toPlainString(), wrong.documentId(),
                    wrong.page(), wrong.byChecks());
        }
    }

    static AccuracyResponse of(AccuracyReport report) {
        return new AccuracyResponse(report.currentVersion(), report.switchedOnVersion(), report.filesNotRead(),
                report.yearsHeldXbrl(), report.versions().stream().map(Version::of).toList());
    }
}
