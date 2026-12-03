package io.sector7.bailey.app.observability;

import io.sector7.bailey.app.config.BotProperties;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

class ObservabilityFilterTest {

    private final BotProperties botProperties = new BotProperties(
            "clinica-sorriso", "prompt", null, null, 1, null, null, null, null, null);
    private final ObservabilityFilter filter = new ObservabilityFilter(botProperties);

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void putsTraceIdAndBotIdInMdcAndAsARequestAttributeWhileTheChainRuns() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (req, res) -> {
            assertThat(MDC.get("botId")).isEqualTo("clinica-sorriso");
            assertThat(MDC.get("traceId")).isNotBlank();
            assertThat(req.getAttribute(ObservabilityFilter.TRACE_ID_ATTRIBUTE)).isEqualTo(MDC.get("traceId"));
        };

        filter.doFilter(request, response, chain);
    }

    @Test
    void clearsTheMdcAfterTheRequestFinishes() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertThat(MDC.get("traceId")).isNull();
        assertThat(MDC.get("botId")).isNull();
    }

    @Test
    void clearsTheMdcEvenWhenTheChainThrows() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);
        doThrow(new RuntimeException("falha")).when(chain).doFilter(any(), any());

        assertThatThrownBy(() -> filter.doFilter(request, response, chain)).isInstanceOf(RuntimeException.class);

        assertThat(MDC.get("traceId")).isNull();
    }
}
