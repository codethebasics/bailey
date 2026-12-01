package io.sector7.bailey.adapters.stt.openai;

import io.sector7.bailey.core.domain.MediaRef;
import io.sector7.bailey.core.port.SpeechToTextPort;
import io.sector7.bailey.core.port.Transcription;
import org.springframework.ai.audio.transcription.AudioTranscriptionPrompt;
import org.springframework.ai.audio.transcription.AudioTranscriptionResponse;
import org.springframework.ai.audio.transcription.TranscriptionModel;
import org.springframework.ai.openai.metadata.OpenAiAudioTranscriptionResponseMetadata;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;

import java.util.Objects;

/**
 * SpeechToTextPort via transcricao da OpenAI (Spring AI TranscriptionModel,
 * autoconfigurado pelo spring-ai-starter-model-openai). ARCHITECTURE.md
 * secao 6.3 - audio do pipeline vira texto aqui.
 *
 * <p>MediaRef pode trazer os bytes prontos (data) ou so uma referencia
 * (url) - nesse caso o download e feito aqui, anexando
 * downloadAuthorization como header Authorization quando presente. Isso
 * mantem este adapter sem conhecer WhatsApp ou qualquer outro canal: a
 * referencia ja vem pronta para ser baixada por quem a criou.
 */
public final class OpenAiSpeechToTextPort implements SpeechToTextPort {

    private final TranscriptionModel transcriptionModel;
    private final RestClient restClient;

    public OpenAiSpeechToTextPort(TranscriptionModel transcriptionModel, RestClient restClient) {
        this.transcriptionModel = Objects.requireNonNull(transcriptionModel, "transcriptionModel");
        this.restClient = Objects.requireNonNull(restClient, "restClient");
    }

    @Override
    public Transcription transcribe(MediaRef media) {
        Objects.requireNonNull(media, "media");

        byte[] bytes = media.data() != null ? media.data() : download(media);
        ByteArrayResource resource = new NamedByteArrayResource(bytes, "audio." + extensionFor(media.mimeType()));

        AudioTranscriptionResponse response = transcriptionModel.call(new AudioTranscriptionPrompt(resource));
        String text = response.getResult().getOutput();
        String language = response.getMetadata() instanceof OpenAiAudioTranscriptionResponseMetadata openAiMetadata
                ? openAiMetadata.getLanguage()
                : null;

        return new Transcription(text, language);
    }

    private byte[] download(MediaRef media) {
        RestClient.RequestHeadersSpec<?> request = restClient.get().uri(media.url());
        if (media.downloadAuthorization() != null) {
            request = request.header(HttpHeaders.AUTHORIZATION, media.downloadAuthorization());
        }

        byte[] bytes = request.retrieve().body(byte[].class);
        if (bytes == null) {
            throw new IllegalStateException("Download de midia retornou corpo vazio: " + media.url());
        }
        return bytes;
    }

    /** "audio/ogg; codecs=opus" -> "ogg" - a extensao e so uma dica de formato para a API da OpenAI. */
    private static String extensionFor(String mimeType) {
        String subtype = mimeType.split(";")[0].trim();
        int slash = subtype.indexOf('/');
        return slash >= 0 ? subtype.substring(slash + 1) : subtype;
    }

    /** ByteArrayResource com getFilename() fixo - a API da OpenAI usa a extensao do nome para inferir o formato. */
    private static final class NamedByteArrayResource extends ByteArrayResource {

        private final String filename;

        NamedByteArrayResource(byte[] bytes, String filename) {
            super(bytes);
            this.filename = filename;
        }

        @Override
        public String getFilename() {
            return filename;
        }
    }
}
