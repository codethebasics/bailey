package io.sector7.bailey.adapters.tools.http;

import com.github.tomakehurst.wiremock.WireMockServer;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.port.ToolContext;
import io.sector7.bailey.core.port.ToolResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.web.client.RestClient;

import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

class HttpToolPortTest {

    private WireMockServer wireMock;
    private final ToolContext ctx = new ToolContext(new BotId("clinica-sorriso"), ConversationId.newId());

    @BeforeEach
    void setUp() {
        wireMock = new WireMockServer(0);
        wireMock.start();
    }

    @AfterEach
    void tearDown() {
        wireMock.stop();
    }

    private HttpToolPort tool(Map<String, String> headers, boolean requiresConfirmation) {
        return new HttpToolPort("consultar_horarios", "Consulta horarios disponiveis", "{\"type\":\"object\"}",
                wireMock.baseUrl() + "/horarios", HttpMethod.POST, headers, requiresConfirmation, RestClient.create());
    }

    @Test
    void postsTheInputJsonAndReturnsTheResponseBodyOnSuccess() {
        wireMock.stubFor(post(urlEqualTo("/horarios"))
                .willReturn(aResponse().withStatus(200).withBody("{\"slots\":[\"10:00\"]}")));

        ToolResult result = tool(Map.of(), false).execute("{\"date\":\"2026-12-05\"}", ctx);

        assertThat(result.success()).isTrue();
        assertThat(result.outputJson()).isEqualTo("{\"slots\":[\"10:00\"]}");
        wireMock.verify(postRequestedFor(urlEqualTo("/horarios")).withRequestBody(equalTo("{\"date\":\"2026-12-05\"}")));
    }

    @Test
    void sendsConfiguredHeaders() {
        wireMock.stubFor(post(urlEqualTo("/horarios")).willReturn(aResponse().withStatus(200).withBody("{}")));

        tool(Map.of("Authorization", "Bearer segredo-resolvido"), false).execute("{}", ctx);

        wireMock.verify(postRequestedFor(urlEqualTo("/horarios"))
                .withHeader("Authorization", equalTo("Bearer segredo-resolvido")));
    }

    @Test
    void returnsAFailedToolResultInsteadOfThrowingOnA5xxResponse() {
        wireMock.stubFor(post(urlEqualTo("/horarios")).willReturn(aResponse().withStatus(500)));

        ToolResult result = tool(Map.of(), false).execute("{}", ctx);

        assertThat(result.success()).isFalse();
        assertThat(result.error()).contains("500");
    }

    @Test
    void returnsAFailedToolResultInsteadOfThrowingWhenTheHostIsUnreachable() {
        HttpToolPort unreachable = new HttpToolPort("consultar_horarios", "desc", "{}",
                "http://localhost:1/unreachable", HttpMethod.POST, Map.of(), false, RestClient.create());

        ToolResult result = unreachable.execute("{}", ctx);

        assertThat(result.success()).isFalse();
        assertThat(result.error()).isNotBlank();
    }

    @Test
    void requiresConfirmationReflectsTheConfiguredFlag() {
        assertThat(tool(Map.of(), true).requiresConfirmation()).isTrue();
        assertThat(tool(Map.of(), false).requiresConfirmation()).isFalse();
    }
}
