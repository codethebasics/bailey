package io.sector7.bailey.adapters.vision.anthropic;

import io.sector7.bailey.core.domain.MediaRef;
import io.sector7.bailey.core.port.VisionPort;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.content.Media;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.util.MimeTypeUtils;
import org.springframework.web.client.RestClient;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * VisionPort via Claude (mesmo ChatModel do AnthropicLlmPort - ja
 * configurado e testado, Claude e nativamente multimodal). ARCHITECTURE.md
 * secao 6.3 - imagem do pipeline vira descricao aqui.
 *
 * <p>Escolha de provedor: o checklist nao especifica ("VisionPort via
 * modelo multimodal", ao contrario do STT que pedia OpenAI explicitamente)
 * - usar Anthropic evita precisar habilitar mais um provedor/credencial so
 * para isto, reaproveitando o ChatModel que ja fala com o Claude real.
 *
 * <p>MediaRef pode trazer os bytes prontos (data) ou so uma referencia
 * (url) - nesse caso o download e feito aqui, anexando
 * downloadAuthorization como header Authorization quando presente, mesmo
 * padrao do OpenAiSpeechToTextPort.
 */
public final class AnthropicVisionPort implements VisionPort {

    private static final String DEFAULT_INSTRUCTION =
            "Descreva esta imagem em portugues, de forma objetiva e curta, "
                    + "para um atendente de bot de WhatsApp entender o que o cliente enviou.";

    private final ChatModel chatModel;
    private final RestClient restClient;

    public AnthropicVisionPort(ChatModel chatModel, RestClient restClient) {
        this.chatModel = Objects.requireNonNull(chatModel, "chatModel");
        this.restClient = Objects.requireNonNull(restClient, "restClient");
    }

    @Override
    public String describe(MediaRef media, @Nullable String instruction) {
        Objects.requireNonNull(media, "media");

        byte[] bytes = media.data() != null ? media.data() : download(media);
        Media image = new Media(MimeTypeUtils.parseMimeType(stripParameters(media.mimeType())), new ByteArrayResource(bytes));

        String text = instruction == null || instruction.isBlank() ? DEFAULT_INSTRUCTION : instruction;
        UserMessage userMessage = UserMessage.builder().text(text).media(image).build();

        ChatResponse response = chatModel.call(new Prompt(userMessage));
        return response.getResult().getOutput().getText();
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

    /** "image/jpeg; foo=bar" -> "image/jpeg" - MimeTypeUtils.parseMimeType rejeita parametros inesperados. */
    private static String stripParameters(String mimeType) {
        return mimeType.split(";")[0].trim();
    }
}
