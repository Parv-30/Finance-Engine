package com.financeengine.web.internal.portfolio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.financeengine.portfolio.api.ChangeAction;
import com.financeengine.portfolio.api.EntryChange;
import com.financeengine.portfolio.api.Figures;
import com.financeengine.portfolio.api.FundSummary;
import com.financeengine.portfolio.api.HistoryPoint;
import com.financeengine.portfolio.api.InvalidPortfolioEntryException;
import com.financeengine.portfolio.api.NewSip;
import com.financeengine.portfolio.api.NewTransaction;
import com.financeengine.portfolio.api.NoReturnReason;
import com.financeengine.portfolio.api.PaymentStatus;
import com.financeengine.portfolio.api.Portfolio;
import com.financeengine.portfolio.api.PortfolioConflictException;
import com.financeengine.portfolio.api.PortfolioEntryNotFoundException;
import com.financeengine.portfolio.api.PortfolioSummary;
import com.financeengine.portfolio.api.Sip;
import com.financeengine.portfolio.api.Transaction;
import com.financeengine.portfolio.api.TransactionChange;
import com.financeengine.portfolio.api.TransactionKind;
import com.financeengine.portfolio.api.TransactionStatus;
import com.financeengine.portfolio.api.UnitsSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** The requests against a stand-in portfolio. Made-up values. */
@ExtendWith(OutputCaptureExtension.class)
class PortfolioApiTest {

    private static final String SIPS = "/api/v1/portfolio/sips";
    private static final String TRANSACTIONS = "/api/v1/portfolio/transactions";
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private final List<Object> received = new ArrayList<>();
    private RuntimeException failure;

    private final Portfolio portfolio = new Portfolio() {
        @Override
        public List<Sip> sips() {
            fail();
            return List.of(sip(LocalDate.parse("2024-01-01")));
        }

        @Override
        public Sip addSip(NewSip entry) {
            take(entry);
            return sip(entry.endDate());
        }

        @Override
        public Sip updateSip(UUID id, BigDecimal amount, LocalDate endDate) {
            take(id + " " + amount + " " + endDate);
            return sip(endDate);
        }

        @Override
        public List<Transaction> transactions() {
            return List.of(transaction());
        }

        @Override
        public Transaction addTransaction(NewTransaction entry) {
            take(entry);
            return transaction();
        }

        @Override
        public Transaction updateTransaction(UUID id, TransactionChange change) {
            take(change);
            return transaction();
        }

        @Override
        public void deleteTransaction(UUID id) {
            take(id);
        }

        @Override
        public void confirmPayments(List<UUID> ids) {
            take(ids);
        }

        @Override
        public List<EntryChange> changes(UUID id) {
            take(id);
            return List.of(new EntryChange(Instant.parse("2023-01-02T06:00:00Z"), ChangeAction.CREATED, false, null,
                    Map.of("amount", "1000.00")));
        }

        @Override
        public PortfolioSummary summary() {
            fail();
            Figures priced = new Figures(new BigDecimal("2E+4"), new BigDecimal("0"), new BigDecimal("22464.00"),
                    new BigDecimal("2464.00"), new BigDecimal("8.00"), false, BigDecimal.ZERO, null);
            Figures unpriced = new Figures(BigDecimal.ONE, BigDecimal.ZERO, null, null, null, false,
                    BigDecimal.TEN, NoReturnReason.NO_PRICE);
            return new PortfolioSummary(
                    List.of(new FundSummary(101, new BigDecimal("180.000"), null, unpriced, List.of(ID))),
                    priced, new PortfolioSummary.Unconfirmed(new BigDecimal("1E+4"), List.of(ID)));
        }

        @Override
        public List<HistoryPoint> history() {
            return List.of(new HistoryPoint(LocalDate.parse("2023-01-01"), new BigDecimal("20000.00"),
                    new BigDecimal("22464.00")));
        }
    };

    private void take(Object value) {
        fail();
        received.add(value);
    }

    private void fail() {
        if (failure != null) {
            throw failure;
        }
    }

    private static Sip sip(LocalDate end) {
        return new Sip(ID, 101, new BigDecimal("1E+3"), 5, LocalDate.parse("2023-01-01"), end);
    }

    private static Transaction transaction() {
        return new Transaction(ID, null, null, 101, TransactionKind.BUY, LocalDate.parse("2023-01-02"),
                new BigDecimal("1000.00"), TransactionStatus.ALLOTTED, new BigDecimal("8.000"), UnitsSource.NAV,
                new BigDecimal("125.0000"), LocalDate.parse("2023-01-02"), PaymentStatus.CONFIRMED);
    }

    private static final String SIP_JSON = "{\"id\":\"" + ID + "\",\"schemeCode\":101,\"amount\":\"1000\","
            + "\"dayOfMonth\":5,\"startDate\":\"2023-01-01\",\"endDate\":\"2024-01-01\"}";

    private static final String TRANSACTION_JSON = "{\"id\":\"" + ID + "\",\"sipId\":null,\"dueDate\":null,"
            + "\"schemeCode\":101,\"kind\":\"BUY\",\"tradeDate\":\"2023-01-02\",\"amount\":\"1000.00\","
            + "\"status\":\"ALLOTTED\",\"units\":\"8.000\",\"unitsSource\":\"NAV\",\"nav\":\"125.0000\","
            + "\"navDate\":\"2023-01-02\",\"payment\":\"CONFIRMED\"}";

    @Test
    void entriesAndFiguresHaveDecimalsAsStringsWithoutExponents() throws Exception {
        assertThat(call(get(SIPS)).getContentAsString()).isEqualTo("[" + SIP_JSON + "]");
        assertThat(call(get(TRANSACTIONS)).getContentAsString()).isEqualTo("[" + TRANSACTION_JSON + "]");
        assertThat(call(get("/api/v1/portfolio/summary")).getContentAsString()).isEqualTo(
                "{\"funds\":[{\"schemeCode\":101,\"units\":\"180.000\",\"navDate\":null,\"figures\":"
                        + "{\"invested\":\"1\",\"withdrawn\":\"0\",\"value\":null,\"gain\":null,"
                        + "\"xirrPercent\":null,\"shortPeriod\":false,\"pending\":\"10\",\"xirrReason\":\"NO_PRICE\"},"
                        + "\"shortSells\":[\"" + ID + "\"]}],\"total\":"
                        + "{\"invested\":\"20000\",\"withdrawn\":\"0\",\"value\":\"22464.00\","
                        + "\"gain\":\"2464.00\",\"xirrPercent\":\"8.00\",\"shortPeriod\":false,"
                        + "\"pending\":\"0\",\"xirrReason\":null},\"unconfirmed\":"
                        + "{\"count\":1,\"amount\":\"10000\",\"ids\":[\"" + ID + "\"]}}");
        assertThat(call(get("/api/v1/portfolio/history")).getContentAsString())
                .isEqualTo("[{\"date\":\"2023-01-01\",\"invested\":\"20000.00\",\"value\":\"22464.00\"}]");
    }

    @Test
    void aNewSipIsReadFromTheBody() throws Exception {
        var response = call(json(post(SIPS), """
                {"schemeCode":101,"amount":"1000.50","dayOfMonth":5,"startDate":"2023-01-01",
                 "endDate":"2024-01-01"}"""));
        call(json(post(SIPS), """
                {"schemeCode":101,"amount":"7","dayOfMonth":31,"startDate":"2023-01-01"}"""));

        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(response.getContentAsString()).isEqualTo(SIP_JSON);
        assertThat(received).containsExactly(
                new NewSip(101, new BigDecimal("1000.50"), 5, LocalDate.parse("2023-01-01"),
                        LocalDate.parse("2024-01-01")),
                new NewSip(101, new BigDecimal("7"), 31, LocalDate.parse("2023-01-01"), null));
    }

    @Test
    void theKeyOfACreateRequestIsReadFromItsHeader() throws Exception {
        call(json(post(SIPS), """
                {"schemeCode":101,"amount":"7","dayOfMonth":31,"startDate":"2023-01-01"}""")
                .header("Idempotency-Key", ID.toString()));
        call(json(post(TRANSACTIONS), """
                {"schemeCode":101,"kind":"BUY","tradeDate":"2023-01-02","amount":"500"}""")
                .header("Idempotency-Key", ID.toString()));

        assertThat(received).containsExactly(
                new NewSip(101, new BigDecimal("7"), 31, LocalDate.parse("2023-01-01"), null, ID),
                new NewTransaction(101, TransactionKind.BUY, LocalDate.parse("2023-01-02"), new BigDecimal("500"),
                        null, ID));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "made-up-7391", "1-1-1-1-7391"})
    void aKeyThatIsNotOneIsRefused(String key, CapturedOutput output) throws Exception {
        assertRefused(call(json(post(SIPS), """
                {"schemeCode":101,"amount":"7","dayOfMonth":31,"startDate":"2023-01-01"}""")
                .header("Idempotency-Key", key)), output);
    }

    @Test
    void theHistoryOfOneEntryIsRead() throws Exception {
        var response = call(get("/api/v1/portfolio/entries/" + ID + "/changes"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).isEqualTo("[{\"at\":\"2023-01-02T06:00:00Z\","
                + "\"action\":\"CREATED\",\"automatic\":false,\"before\":null,\"after\":{\"amount\":\"1000.00\"}}]");
        assertThat(received).containsExactly(ID);
    }

    @Test
    void aSipChangeNamesItsAmountAndEnd() throws Exception {
        var response = call(json(put(SIPS + "/" + ID), "{\"amount\":\"2000\",\"endDate\":null}"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(received).containsExactly(ID + " 2000 null");
    }

    @Test
    void transactionsAreAddedChangedAndDeleted() throws Exception {
        var added = call(json(post(TRANSACTIONS), """
                {"schemeCode":101,"kind":"SELL","tradeDate":"2023-01-02","amount":"500","units":"4.0000"}"""));
        var changed = call(json(put(TRANSACTIONS + "/" + ID), "{\"skipped\":true,\"units\":null}"));
        var deleted = call(delete(TRANSACTIONS + "/" + ID));

        assertThat(added.getStatus()).isEqualTo(201);
        assertThat(added.getContentAsString()).isEqualTo(TRANSACTION_JSON);
        assertThat(changed.getStatus()).isEqualTo(200);
        assertThat(deleted.getStatus()).isEqualTo(204);
        assertThat(received).containsExactly(
                new NewTransaction(101, TransactionKind.SELL, LocalDate.parse("2023-01-02"),
                        new BigDecimal("500"), new BigDecimal("4.0000")),
                new TransactionChange(null, null, null, true), ID);
    }

    @Test
    void aSipPaymentIsMarkedFailedByName() throws Exception {
        var changed = call(json(put(TRANSACTIONS + "/" + ID), "{\"payment\":\"FAILED\"}"));

        assertThat(changed.getStatus()).isEqualTo(200);
        assertThat(received).containsExactly(new TransactionChange(null, null, null, null, PaymentStatus.FAILED));
    }

    @Test
    void theNamedPaymentsAreConfirmedTogether() throws Exception {
        var response = call(json(post(TRANSACTIONS + "/confirm"), "{\"ids\":[\"" + ID + "\"]}"));

        assertThat(response.getStatus()).isEqualTo(204);
        assertThat(received).containsExactly(List.of(ID));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{}", "{'ids':null}", "{'ids':[]}", "{'ids':'7391'}", "{'ids':[7391]}", "{'ids':[null]}",
        "{'ids':['made-up-7391']}", "{'ids':['1-1-1-1-7391']}",
        "{'ids':['00000000-0000-0000-0000-000000000001'],'f7391':1}"
    })
    void aConfirmationThatCannotBeReadIsRefused(String body, CapturedOutput output) throws Exception {
        assertRefused(call(json(post(TRANSACTIONS + "/confirm"), body.replace('\'', '"'))), output);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "", "null", "[]", "{", "7391", "{}",
        "{'schemeCode':101,'amount':7391,'dayOfMonth':5,'startDate':'2023-01-01'}",
        "{'schemeCode':101,'amount':'73,91','dayOfMonth':5,'startDate':'2023-01-01'}",
        "{'schemeCode':101,'amount':'7391e999999999','dayOfMonth':5,'startDate':'2023-01-01'}",
        "{'schemeCode':101,'amount':'-7391','dayOfMonth':5,'startDate':'2023-01-01'}",
        "{'schemeCode':101,'amount':'7391000000000','dayOfMonth':5,'startDate':'2023-01-01'}",
        "{'schemeCode':101,'amount':'7391.000000000','dayOfMonth':5,'startDate':'2023-01-01'}",
        "{'schemeCode':'101','amount':'7391','dayOfMonth':5,'startDate':'2023-01-01'}",
        "{'schemeCode':73910000000,'amount':'1','dayOfMonth':5,'startDate':'2023-01-01'}",
        "{'schemeCode':101,'amount':'7391','dayOfMonth':5.5,'startDate':'2023-01-01'}",
        "{'schemeCode':101,'amount':'7391','dayOfMonth':5,'startDate':'7391-02-30'}",
        "{'schemeCode':101,'amount':'7391','dayOfMonth':5,'startDate':'+73910-01-01'}",
        "{'schemeCode':101,'amount':'7391','dayOfMonth':5}",
        "{'schemeCode':101,'amount':'7391','dayOfMonth':5,'startDate':'2023-01-01','f7391':1}"
    })
    void aSipThatCannotBeReadIsRefusedWithoutRepeatingIt(String body, CapturedOutput output) throws Exception {
        var response = call(json(post(SIPS), body.replace('\'', '"')));

        assertRefused(response, output);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{'schemeCode':101,'kind':'7391','tradeDate':'2023-01-02','amount':'7391'}",
        "{'schemeCode':101,'kind':'BUY','tradeDate':'2023-01-02','amount':'7391','units':7391}",
        "{'schemeCode':101,'tradeDate':'2023-01-02','amount':'7391'}",
        "{'schemeCode':101,'kind':'BUY','tradeDate':'2023-01-02','amount':'7391','sipId':'x'}"
    })
    void aTransactionThatCannotBeReadIsRefused(String body, CapturedOutput output) throws Exception {
        assertRefused(call(json(post(TRANSACTIONS), body.replace('\'', '"'))), output);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{'skipped':'7391'}", "{'amount':7391}", "{'tradeDate':'7391'}", "{'status':'SKIPPED'}", "{'payment':'7391'}", "{'payment':true}"
    })
    void aChangeThatCannotBeReadIsRefused(String body, CapturedOutput output) throws Exception {
        assertRefused(call(json(put(TRANSACTIONS + "/" + ID), body.replace('\'', '"'))), output);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{'amount':'7391'}", "{'endDate':null}", "{'amount':'7391','endDate':'7391'}"})
    void aSipChangeMustGiveBothParts(String body, CapturedOutput output) throws Exception {
        assertRefused(call(json(put(SIPS + "/" + ID), body.replace('\'', '"'))), output);
    }

    @Test
    void anIdThatIsNotOneIsRefusedWithoutRepeatingIt(CapturedOutput output) throws Exception {
        assertRefused(call(delete(TRANSACTIONS + "/made-up-7391")), output);
    }

    @Test
    void theRefusalsOfThePortfolioKeepTheirReasons() throws Exception {
        String body = "{\"amount\":\"2000\",\"endDate\":null}";
        failure = new InvalidPortfolioEntryException("The end date is wrong");
        assertProblem(call(json(put(SIPS + "/" + ID), body)), 400, "The end date is wrong");
        failure = new PortfolioEntryNotFoundException("There is no such SIP");
        assertProblem(call(json(put(SIPS + "/" + ID), body)), 404, "There is no such SIP");
        failure = new PortfolioConflictException("A sell would exceed the units held");
        assertProblem(call(delete(TRANSACTIONS + "/" + ID)), 409, "A sell would exceed the units held");
    }

    @Test
    void anUnexpectedFailureLogsOnlyItsType(CapturedOutput output) throws Exception {
        failure = new IllegalStateException("Failing row contains (amount 7391.00)",
                new IllegalArgumentException("units 7391.000"));

        var response = call(json(post(SIPS),
                "{\"schemeCode\":101,\"amount\":\"1\",\"dayOfMonth\":5,\"startDate\":\"2023-01-01\"}"));

        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(response.getContentAsString()).doesNotContain("7391", "row", "Exception");
        assertThat(output.getAll()).contains("IllegalStateException", "IllegalArgumentException")
                .doesNotContain("7391", "Failing row");
    }

    private void assertRefused(MockHttpServletResponse response, CapturedOutput output) throws Exception {
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat(response.getContentAsString()).doesNotContain("7391");
        assertThat(output.getAll()).doesNotContain("7391");
        assertThat(received).isEmpty();
    }

    private static void assertProblem(MockHttpServletResponse response, int status, String detail)
            throws Exception {
        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(response.getContentAsString()).contains("\"detail\":\"" + detail + "\"");
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpServletResponse call(MockHttpServletRequestBuilder request) throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new PortfolioController(portfolio))
                .setControllerAdvice(new PortfolioExceptionHandler())
                .build();
        return mvc.perform(request).andReturn().getResponse();
    }
}
