package io.sector7.bailey.app.security;

import io.sector7.bailey.app.config.BotProperties;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ApiKeyAuthenticationFilterTest {

    private final ApiKeyRepository apiKeyRepository = mock(ApiKeyRepository.class);
    private final BotProperties botProperties = new BotProperties(
            "clinica-sorriso", "prompt", null, null, 1, null, null, null, null, null);
    private final ApiKeyAuthenticationFilter filter = new ApiKeyAuthenticationFilter(apiKeyRepository, botProperties);

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void authenticatesWhenTheKeyIsActiveAndAllowsTheConfiguredBot() throws Exception {
        when(apiKeyRepository.findActiveByHash(anyString())).thenReturn(Optional.of(
                new ApiKeyRecord("id-1", "chave-n8n", List.of("messages:write"), List.of("clinica-sorriso"))));

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer chave-valida");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertThat(authentication).isNotNull();
        assertThat(authentication.getName()).isEqualTo("chave-n8n");
        assertThat(authentication.getAuthorities())
                .extracting(Object::toString)
                .containsExactly("messages:write");
        verify(chain).doFilter(request, response);
    }

    @Test
    void leavesTheRequestUnauthenticatedWhenThereIsNoAuthorizationHeader() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(chain).doFilter(request, response);
    }

    @Test
    void leavesTheRequestUnauthenticatedWhenTheHashIsUnknown() throws Exception {
        when(apiKeyRepository.findActiveByHash(anyString())).thenReturn(Optional.empty());

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer chave-invalida");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void leavesTheRequestUnauthenticatedWhenTheKeyDoesNotAllowTheConfiguredBot() throws Exception {
        when(apiKeyRepository.findActiveByHash(anyString())).thenReturn(Optional.of(
                new ApiKeyRecord("id-1", "chave-de-outro-bot", List.of("messages:write"), List.of("outro-bot"))));

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer chave-valida-mas-de-outro-bot");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }
}
