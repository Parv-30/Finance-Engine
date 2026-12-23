package com.financeengine.platform.trace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

@ExtendWith(OutputCaptureExtension.class)
class TraceIdFilterTest {

    private final TraceIdFilter filter = new TraceIdFilter();
    private final List<String> seenByTheApplication = new ArrayList<>();
    private final FilterChain application = (request, response) -> seenByTheApplication.add(MDC.get("traceId"));

    @Test
    void putsTheSameIdInTheHeaderAndTheLogContextThenClearsIt() throws Exception {
        String traceId = handle(new MockHttpServletRequest("GET", "/a"));

        assertThat(traceId).matches("[0-9a-f]{32}");
        assertThat(seenByTheApplication).containsExactly(traceId);
        assertThat(MDC.get("traceId")).isNull();
    }

    @Test
    void makesANewIdForEachRequestAndIgnoresTheCallers() throws Exception {
        var request = new MockHttpServletRequest("GET", "/a");
        request.addHeader("X-Trace-Id", "chosen-by-the-caller");

        assertThat(handle(request)).isNotEqualTo("chosen-by-the-caller")
                .isNotEqualTo(handle(new MockHttpServletRequest("GET", "/a")));
    }

    @Test
    void errorDispatchKeepsTheIdOfItsRequest() throws Exception {
        var request = new MockHttpServletRequest("GET", "/a");
        String traceId = handle(request);

        request.setDispatcherType(DispatcherType.ERROR);
        request.setAttribute("jakarta.servlet.error.request_uri", "/a");

        assertThat(handle(request)).isEqualTo(traceId);
        assertThat(seenByTheApplication).containsExactly(traceId, traceId);
    }

    @Test
    void logsThePathWithoutTheQueryString(CapturedOutput output) throws Exception {
        var request = new MockHttpServletRequest("GET", "/a");
        request.setQueryString("amount=12345");

        handle(request);

        assertThat(output).contains("GET /a 200").doesNotContain("12345");
    }

    @Test
    void failureIsLoggedAndPassedOnAndTheContextCleared(CapturedOutput output) {
        FilterChain broken = (request, response) -> {
            throw new ServletException("boom");
        };

        assertThatThrownBy(() -> filter.doFilter(
                new MockHttpServletRequest("GET", "/a"), new MockHttpServletResponse(), broken))
                .isInstanceOf(ServletException.class)
                .hasMessage("boom");
        assertThat(output).contains("GET /a failed", "boom");
        assertThat(MDC.get("traceId")).isNull();
    }

    private String handle(MockHttpServletRequest request) throws ServletException, IOException {
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, application);
        return response.getHeader("X-Trace-Id");
    }
}
