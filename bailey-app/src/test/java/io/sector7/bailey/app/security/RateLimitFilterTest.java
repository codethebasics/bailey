package io.sector7.bailey.app.security;

import io.sector7.bailey.app.config.RateLimitProperties;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class RateLimitFilterTest {

    // periodo bem maior que a duracao do teste - garante que nao ha refill no meio do caminho.
    private final RateLimitFilter filter = new RateLimitFilter(new RateLimitProperties(2, Duration.ofMinutes(10)));

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private static void authenticateAs(String keyName) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(keyName, null, List.of(new SimpleGrantedAuthority("messages:write"))));
    }

    @Test
    void allowsRequestsUpToTheConfiguredCapacity() throws Exception {
        authenticateAs("chave-1");
        FilterChain chain = mock(FilterChain.class);
        MockHttpServletRequest request = new MockHttpServletRequest();

        filter.doFilter(request, new MockHttpServletResponse(), chain);
        filter.doFilter(request, new MockHttpServletResponse(), chain);

        verify(chain, times(2)).doFilter(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void blocksTheRequestThatExceedsTheCapacityWith429() throws Exception {
        authenticateAs("chave-2");
        FilterChain chain = mock(FilterChain.class);
        MockHttpServletRequest request = new MockHttpServletRequest();

        filter.doFilter(request, new MockHttpServletResponse(), chain);
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        MockHttpServletResponse thirdResponse = new MockHttpServletResponse();
        filter.doFilter(request, thirdResponse, chain);

        assertThat(thirdResponse.getStatus()).isEqualTo(429);
        verify(chain, times(2)).doFilter(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void eachApiKeyHasItsOwnIndependentBucket() throws Exception {
        authenticateAs("chave-3");
        FilterChain chain = mock(FilterChain.class);
        MockHttpServletRequest request = new MockHttpServletRequest();
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        MockHttpServletResponse exhausted = new MockHttpServletResponse();
        filter.doFilter(request, exhausted, chain);
        assertThat(exhausted.getStatus()).isEqualTo(429);

        authenticateAs("chave-4");
        MockHttpServletResponse otherKeyResponse = new MockHttpServletResponse();
        filter.doFilter(request, otherKeyResponse, chain);

        assertThat(otherKeyResponse.getStatus()).isEqualTo(200);
    }

    @Test
    void unauthenticatedRequestsAreNotRateLimited() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
                "key", "anonymous", List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))));
        FilterChain chain = mock(FilterChain.class);
        MockHttpServletRequest request = new MockHttpServletRequest();

        for (int i = 0; i < 5; i++) {
            filter.doFilter(request, new MockHttpServletResponse(), chain);
        }

        verify(chain, times(5)).doFilter(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }
}
