package com.financeengine.web.internal.research;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.support.DatabaseTest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The request against the running application and stored, made-up funds. */
@DatabaseTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class FundRankingApiIT {

    private static final String EQUITY = "/api/v1/research/fund-rankings?group=EQUITY";
    // A date no other test uses, as a result is kept for the loaded range.
    private static final LocalDate AS_OF = LocalDate.of(2026, 5, 29);

    @Autowired
    private Environment environment;

    @Autowired
    private JdbcClient jdbc;

    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    void readingNeedsTheLogin() throws Exception {
        assertThat(send(HttpRequest.newBuilder(uri(EQUITY))).statusCode()).isEqualTo(401);
        assertThat(get(EQUITY).statusCode()).isEqualTo(200);
    }

    @Test
    void badInputIsABadRequest() throws Exception {
        assertThat(get(EQUITY + "&limit=101").statusCode()).isEqualTo(400);
        assertThat(get(EQUITY + "&category=Liquid").statusCode()).isEqualTo(400);
    }

    @Test
    void storedFundsAreRankedOnceTheHistoryIsLoaded() throws Exception {
        assertThat(get(EQUITY).body()).contains("\"state\":\"HISTORY_NOT_LOADED\"", "\"funds\":[]");

        seed();

        assertThat(get(EQUITY + "&category=Large%20Cap").body()).contains("\"state\":\"READY\"",
                "\"asOf\":\"2026-05-29\"", "\"excluded\":{\"NO_PLAN_OR_OPTION\":1}", "\"position\":1,"
                        + "\"schemeCode\":5,\"name\":\"Fund 5\",\"category\":\"Large Cap\"",
                "\"completeness\":\"100.00\"");
    }

    private void seed() {
        jdbc.sql("insert into marketdata.nav_file (sha256, source, url, path, size_bytes, fetched_at) "
                + "values ('api', 'HISTORY', 'url', 'api.gz', 1, now())").update();
        jdbc.sql("insert into marketdata.nav_coverage (id, covered_through, full_from, files_from) "
                        + "values (1, ?, ?, ?)")
                .params(AS_OF, AS_OF.minusYears(6), AS_OF.minusYears(6))
                .update();
        jdbc.sql("""
                insert into marketdata.nav_scheme
                    (scheme_code, name, plan, option_name, latest_nav_date, category)
                select code, 'Fund ' || code, case when code < 6 then 'Direct Plan' end, 'Growth',
                    cast(:asOf as date), 'Open Ended Schemes(Equity Scheme - Large Cap Fund)'
                from generate_series(1, 6) as code
                """)
                .param("asOf", AS_OF)
                .update();
        // every weekday, rising faster the higher the code
        jdbc.sql("""
                insert into marketdata.nav (scheme_code, nav_date, nav, file_sha256, line_number)
                select code, day::date,
                    round(1000 + (day::date - cast(:from as date)) * code / 30.0, 4), 'api', 1
                from generate_series(1, 5) as code
                cross join generate_series(cast(:from as date), cast(:to as date), interval '1 day') as day
                where extract(isodow from day) < 6
                """)
                .param("from", AS_OF.minusYears(5).minusDays(14))
                .param("to", AS_OF)
                .update();
    }

    private HttpResponse<String> get(String path) throws Exception {
        String login = "owner:" + DatabaseTest.APP_PASSWORD;
        return send(HttpRequest.newBuilder(uri(path)).header("Authorization",
                "Basic " + Base64.getEncoder().encodeToString(login.getBytes(StandardCharsets.UTF_8))));
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + environment.getProperty("local.server.port") + path);
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
