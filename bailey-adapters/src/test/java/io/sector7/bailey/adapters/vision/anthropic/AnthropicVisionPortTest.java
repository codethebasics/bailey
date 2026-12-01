package io.sector7.bailey.adapters.vision.anthropic;

import com.github.tomakehurst.wiremock.WireMockServer;
import io.sector7.bailey.core.domain.MediaRef;
import io.sector7.bailey.core.port.VisionPort;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.content.Media;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.nio.charset.StandardCharsets;

import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

class AnthropicVisionPortTest {

    private WireMockServer wireMock;
    private StubChatModel chatModel;
    private VisionPort port;

    @BeforeEach
    void setUp() {
        wireMock = new WireMockServer(0);
        wireMock.start();
        chatModel = new StubChatModel();
        port = new AnthropicVisionPort(chatModel, RestClient.create());
    }

    @AfterEach
    void tearDown() {
        wireMock.stop();
    }

    @Test
    void describesMediaThatAlreadyHasRawBytesWithoutAnyDownload() {
        chatModel.willRespondWith("Foto de um comprovante de pagamento.");
        MediaRef media = new MediaRef(null, "fake-png-bytes".getBytes(StandardCharsets.UTF_8), "image/png", null, null);

        String description = port.describe(media, null);

        assertThat(description).isEqualTo("Foto de um comprovante de pagamento.");
        Media sentMedia = onlyMediaOf(chatModel.lastPrompt());
        assertThat(sentMedia.getDataAsByteArray()).isEqualTo("fake-png-bytes".getBytes(StandardCharsets.UTF_8));
        assertThat(sentMedia.getMimeType().toString()).isEqualTo("image/png");
    }

    @Test
    void usesTheGivenInstructionAsTheMessageText() {
        chatModel.willRespondWith("...");
        MediaRef media = new MediaRef(null, "bytes".getBytes(StandardCharsets.UTF_8), "image/jpeg", null, null);

        port.describe(media, "O que tem nessa imagem?");

        UserMessage userMessage = (UserMessage) chatModel.lastPrompt().getInstructions().get(0);
        assertThat(userMessage.getText()).isEqualTo("O que tem nessa imagem?");
    }

    @Test
    void fallsBackToADefaultInstructionWhenNoneIsGiven() {
        chatModel.willRespondWith("...");
        MediaRef media = new MediaRef(null, "bytes".getBytes(StandardCharsets.UTF_8), "image/jpeg", null, null);

        port.describe(media, null);

        UserMessage userMessage = (UserMessage) chatModel.lastPrompt().getInstructions().get(0);
        assertThat(userMessage.getText()).isNotBlank();
    }

    @Test
    void downloadsMediaFromUrlWithTheGivenAuthorizationWhenDataIsAbsent() {
        wireMock.stubFor(get(urlEqualTo("/media/a.jpg"))
                .withHeader("Authorization", equalTo("Bearer wa-token"))
                .willReturn(aResponse().withStatus(200).withBody("remote-bytes".getBytes(StandardCharsets.UTF_8))));
        chatModel.willRespondWith("...");
        MediaRef media = new MediaRef(
                URI.create(wireMock.baseUrl() + "/media/a.jpg"), null, "image/jpeg", null, "Bearer wa-token");

        port.describe(media, null);

        Media sentMedia = onlyMediaOf(chatModel.lastPrompt());
        assertThat(sentMedia.getDataAsByteArray()).isEqualTo("remote-bytes".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void doesNotSendAnAuthorizationHeaderWhenDownloadAuthorizationIsAbsent() {
        wireMock.stubFor(get(urlEqualTo("/media/public.jpg"))
                .withHeader("Authorization", absent())
                .willReturn(aResponse().withStatus(200).withBody("public-bytes".getBytes(StandardCharsets.UTF_8))));
        chatModel.willRespondWith("...");
        MediaRef media = new MediaRef(URI.create(wireMock.baseUrl() + "/media/public.jpg"), null, "image/jpeg", null, null);

        port.describe(media, null);

        Media sentMedia = onlyMediaOf(chatModel.lastPrompt());
        assertThat(sentMedia.getDataAsByteArray()).isEqualTo("public-bytes".getBytes(StandardCharsets.UTF_8));
    }

    private static Media onlyMediaOf(org.springframework.ai.chat.prompt.Prompt prompt) {
        UserMessage userMessage = (UserMessage) prompt.getInstructions().get(0);
        assertThat(userMessage.getMedia()).hasSize(1);
        return userMessage.getMedia().get(0);
    }
}
