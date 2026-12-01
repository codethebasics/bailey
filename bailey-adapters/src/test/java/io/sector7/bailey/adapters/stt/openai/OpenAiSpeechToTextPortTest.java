package io.sector7.bailey.adapters.stt.openai;

import com.github.tomakehurst.wiremock.WireMockServer;
import io.sector7.bailey.core.domain.MediaRef;
import io.sector7.bailey.core.port.SpeechToTextPort;
import io.sector7.bailey.core.port.Transcription;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.nio.charset.StandardCharsets;

import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

class OpenAiSpeechToTextPortTest {

    private WireMockServer wireMock;
    private StubTranscriptionModel transcriptionModel;
    private SpeechToTextPort port;

    @BeforeEach
    void setUp() {
        wireMock = new WireMockServer(0);
        wireMock.start();
        transcriptionModel = new StubTranscriptionModel();
        port = new OpenAiSpeechToTextPort(transcriptionModel, RestClient.create());
    }

    @AfterEach
    void tearDown() {
        wireMock.stop();
    }

    @Test
    void transcribesMediaThatAlreadyHasRawBytesWithoutAnyDownload() {
        transcriptionModel.willReturn("vocês atendem sábado?");
        MediaRef media = new MediaRef(null, "fake-ogg-bytes".getBytes(StandardCharsets.UTF_8), "audio/ogg", null, null);

        Transcription result = port.transcribe(media);

        assertThat(result.text()).isEqualTo("vocês atendem sábado?");
        assertThat(result.language()).isNull();
        assertThat(transcriptionModel.lastResourceBytes()).isEqualTo("fake-ogg-bytes".getBytes(StandardCharsets.UTF_8));
        assertThat(transcriptionModel.lastResourceFilename()).isEqualTo("audio.ogg");
    }

    @Test
    void downloadsMediaFromUrlWithTheGivenAuthorizationWhenDataIsAbsent() {
        wireMock.stubFor(get(urlEqualTo("/media/a.ogg"))
                .withHeader("Authorization", equalTo("Bearer wa-token"))
                .willReturn(aResponse().withStatus(200).withBody("remote-bytes".getBytes(StandardCharsets.UTF_8))));
        transcriptionModel.willReturn("oi");
        MediaRef media = new MediaRef(
                URI.create(wireMock.baseUrl() + "/media/a.ogg"), null, "audio/ogg; codecs=opus", null, "Bearer wa-token");

        Transcription result = port.transcribe(media);

        assertThat(result.text()).isEqualTo("oi");
        assertThat(transcriptionModel.lastResourceBytes()).isEqualTo("remote-bytes".getBytes(StandardCharsets.UTF_8));
        assertThat(transcriptionModel.lastResourceFilename()).isEqualTo("audio.ogg");
    }

    @Test
    void doesNotSendAnAuthorizationHeaderWhenDownloadAuthorizationIsAbsent() {
        wireMock.stubFor(get(urlEqualTo("/media/public.ogg"))
                .withHeader("Authorization", absent())
                .willReturn(aResponse().withStatus(200).withBody("public-bytes".getBytes(StandardCharsets.UTF_8))));
        transcriptionModel.willReturn("oi");
        MediaRef media = new MediaRef(URI.create(wireMock.baseUrl() + "/media/public.ogg"), null, "audio/ogg", null, null);

        Transcription result = port.transcribe(media);

        assertThat(transcriptionModel.lastResourceBytes()).isEqualTo("public-bytes".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void mapsTheDetectedLanguageFromOpenAiMetadataWhenPresent() {
        transcriptionModel.willReturnWithLanguage("hello", "en");
        MediaRef media = new MediaRef(null, "bytes".getBytes(StandardCharsets.UTF_8), "audio/mp4", null, null);

        Transcription result = port.transcribe(media);

        assertThat(result.text()).isEqualTo("hello");
        assertThat(result.language()).isEqualTo("en");
        assertThat(transcriptionModel.lastResourceFilename()).isEqualTo("audio.mp4");
    }

    @Test
    void languageIsNullWhenTheModelDoesNotReportMetadata() {
        transcriptionModel.willReturn("hello");
        MediaRef media = new MediaRef(null, "bytes".getBytes(StandardCharsets.UTF_8), "audio/mpeg", null, null);

        Transcription result = port.transcribe(media);

        assertThat(result.language()).isNull();
    }
}
