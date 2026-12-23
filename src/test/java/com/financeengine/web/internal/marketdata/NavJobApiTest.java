package com.financeengine.web.internal.marketdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.financeengine.marketdata.api.NavJob;
import com.financeengine.marketdata.api.NavJobKind;
import com.financeengine.marketdata.api.NavJobNotAllowedException;
import com.financeengine.marketdata.api.NavJobNotFoundException;
import com.financeengine.marketdata.api.NavJobStatus;
import com.financeengine.marketdata.api.NavJobs;
import com.financeengine.portfolio.api.Portfolio;
import com.financeengine.portfolio.api.Sip;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class NavJobApiTest {

    private static final String JOBS = "/api/v1/marketdata/nav-jobs";
    private static final UUID ID = UUID.fromString("11111111-2222-3333-4444-555555555555");

    private final List<String> calls = new ArrayList<>();
    private RuntimeException refusal;
    private List<Sip> sips = List.of();

    private final NavJobs jobs = new NavJobs() {
        @Override
        public UUID start(NavJobKind kind) {
            record("start " + kind);
            return ID;
        }

        @Override
        public UUID startBackfill(LocalDate targetFrom) {
            record("backfill " + targetFrom);
            return ID;
        }

        @Override
        public UUID startDirectGrowthBackfill() {
            record("direct growth");
            return ID;
        }

        @Override
        public List<NavJob> jobs() {
            return List.of(new NavJob(ID, NavJobKind.RELOAD, NavJobStatus.RUNNING, 2, null, null,
                    Instant.parse("2026-12-23T01:00:00Z")));
        }

        @Override
        public void cancel(UUID id) {
            record("cancel " + id);
        }

        private void record(String call) {
            if (refusal != null) {
                throw refusal;
            }
            calls.add(call);
        }
    };

    @Test
    void startingAnswersAcceptedWithTheJobsId() throws Exception {
        var response = send(start("{\"kind\":\"RELOAD\"}"));

        assertThat(response.getStatus()).isEqualTo(202);
        assertThat(response.getContentAsString()).isEqualTo("{\"jobId\":\"" + ID + "\"}");
        assertThat(calls).containsExactly("start RELOAD");
    }

    @Test
    void aBackfillGoesBackToTheEarliestSipsStart() throws Exception {
        sips = List.of(sip("2024-03-05"), sip("2023-11-10"), sip("2025-01-01"));

        assertThat(send(start("{\"kind\":\"BACKFILL\"}")).getStatus()).isEqualTo(202);
        assertThat(calls).containsExactly("backfill 2023-11-10");
    }

    @Test
    void aBackfillWithoutASipIsRefused() throws Exception {
        var response = send(start("{\"kind\":\"BACKFILL\"}"));

        assertThat(response.getStatus()).isEqualTo(409);
        assertThat(response.getContentAsString()).contains("There is no SIP");
        assertThat(calls).isEmpty();
    }

    @Test
    void aDirectGrowthBackfillNeedsNoSipAndAsksThePortfolioNothing() throws Exception {
        Portfolio untouched = mock(Portfolio.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new NavJobController(jobs, untouched))
                .setControllerAdvice(new NavExceptionHandler())
                .build();

        var response = mvc.perform(start("{\"kind\":\"BACKFILL\",\"scope\":\"DIRECT_GROWTH\"}"))
                .andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(202);
        assertThat(calls).containsExactly("direct growth");
        verifyNoInteractions(untouched);
    }

    @Test
    void theHeldScopeIsTheDefault() throws Exception {
        sips = List.of(sip("2024-03-05"));

        assertThat(send(start("{\"kind\":\"BACKFILL\",\"scope\":\"HELD\"}")).getStatus()).isEqualTo(202);
        assertThat(calls).containsExactly("backfill 2024-03-05");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"kind\":\"BACKFILL\",\"scope\":\"ALL\"}",
            "{\"kind\":\"RELOAD\",\"scope\":\"DIRECT_GROWTH\"}"})
    void anUnknownOrMisplacedScopeIsRefused(String body) throws Exception {
        assertThat(send(start(body)).getStatus()).isEqualTo(400);
        assertThat(calls).isEmpty();
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void anUnexpectedFailureIsLoggedByItsTypeAlone(CapturedOutput output) throws Exception {
        refusal = new IllegalStateException("made-up private detail", new IllegalArgumentException("made-up cause"));

        assertThat(send(start("{\"kind\":\"RELOAD\"}")).getStatus()).isEqualTo(500);

        assertThat(output).contains("java.lang.IllegalStateException")
                .doesNotContain("made-up private detail")
                .doesNotContain("made-up cause");
    }

    private static Sip sip(String start) {
        return new Sip(UUID.randomUUID(), 1, BigDecimal.TEN, 1, LocalDate.parse(start), null);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"kind\":null}", "{\"kind\":\"OTHER\"}", "not json", ""})
    void aRequestWithoutAKnownKindIsRefused(String body) throws Exception {
        assertThat(send(start(body)).getStatus()).isEqualTo(400);
        assertThat(calls).isEmpty();
    }

    @Test
    void theListShowsProgress() throws Exception {
        assertThat(send(get(JOBS)).getContentAsString()).isEqualTo("[{\"jobId\":\"" + ID + "\",\"kind\":\"RELOAD\","
                + "\"status\":\"RUNNING\",\"sequence\":2,\"targetFrom\":null,\"cursor\":null,"
                + "\"createdAt\":\"2026-12-23T01:00:00Z\"}]");
    }

    @Test
    void cancelAnswersAccepted() throws Exception {
        assertThat(send(post(JOBS + "/" + ID + "/cancel")).getStatus()).isEqualTo(202);
        assertThat(calls).containsExactly("cancel " + ID);
    }

    @Test
    void refusalsSayWhyAndAnUnknownJobIsNotFound() throws Exception {
        refusal = new NavJobNotAllowedException("made-up refusal");
        for (var request : List.of(start("{\"kind\":\"RELOAD\"}"), post(JOBS + "/" + ID + "/cancel"))) {
            var response = send(request);
            assertThat(response.getStatus()).isEqualTo(409);
            assertThat(response.getContentType()).isEqualTo("application/problem+json");
            assertThat(response.getContentAsString()).contains("made-up refusal");
        }

        refusal = new NavJobNotFoundException(ID);
        assertThat(send(post(JOBS + "/" + ID + "/cancel")).getStatus()).isEqualTo(404);
        assertThat(send(post(JOBS + "/abc/cancel")).getStatus()).isEqualTo(400);
    }

    private Portfolio portfolio() {
        Portfolio portfolio = mock(Portfolio.class);
        when(portfolio.sips()).thenReturn(sips);
        return portfolio;
    }

    private static MockHttpServletRequestBuilder start(String body) {
        return post(JOBS).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request) throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new NavJobController(jobs, portfolio()))
                .setControllerAdvice(new NavExceptionHandler())
                .build();
        return mvc.perform(request).andReturn().getResponse();
    }
}
