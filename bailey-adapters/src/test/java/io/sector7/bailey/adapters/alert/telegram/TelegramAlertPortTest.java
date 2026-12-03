package io.sector7.bailey.adapters.alert.telegram;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;

class TelegramAlertPortTest {

    private WireMockServer wireMock;
    private TelegramAlertPort port;

    @BeforeEach
    void setUp() {
        wireMock = new WireMockServer(0);
        wireMock.start();
        port = new TelegramAlertPort(RestClient.create(), wireMock.baseUrl(), "test-token", "123456");
    }

    @AfterEach
    void tearDown() {
        wireMock.stop();
    }

    @Test
    void postsTheSubjectAndMessageToTheConfiguredChat() {
        wireMock.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/bottest-token/sendMessage"))
                .willReturn(aResponse().withStatus(200)));

        port.alert("Provedor de IA fora", "Os dois provedores de LLM falharam.");

        wireMock.verify(postRequestedFor(urlEqualTo("/bottest-token/sendMessage"))
                .withRequestBody(matchingJsonPath("$.chat_id", equalTo("123456")))
                .withRequestBody(matchingJsonPath("$.text",
                        equalTo("Provedor de IA fora\n\nOs dois provedores de LLM falharam."))));
    }

    @Test
    void doesNotThrowWhenTheTelegramApiFails() {
        wireMock.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/bottest-token/sendMessage"))
                .willReturn(aResponse().withStatus(500)));

        port.alert("subject", "message");
        // nao lanca - so loga a falha.
    }

    @Test
    void doesNotThrowWhenTheHostIsUnreachable() {
        TelegramAlertPort unreachable = new TelegramAlertPort(
                RestClient.create(), "http://localhost:1", "test-token", "123456");

        unreachable.alert("subject", "message");
        // nao lanca - so loga a falha.
    }
}
