package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.port.SpeechToTextPort;
import io.sector7.bailey.core.port.VisionPort;

import java.util.Objects;

/**
 * Processamento de midia (ARCHITECTURE.md secao 6.3): audio vira
 * transcricao, imagem vira descricao - o resultado alimenta o resto do
 * pipeline (Politicas, Agente) como {@code text()}. Nunca reescreve nem
 * repersiste a mensagem original (o audio/imagem fica guardado); produz
 * so uma copia em memoria com o texto resolvido.
 *
 * <p>Documento (extracao de texto) e midia multimodal direta ao LLM (sem
 * passar por descricao textual) ficam fora deste passo - ver
 * docs/IMPLEMENTATION_CHECKLIST.md.
 */
public final class MediaProcessing {

    private final SpeechToTextPort speechToText;
    private final VisionPort vision;

    public MediaProcessing(SpeechToTextPort speechToText, VisionPort vision) {
        this.speechToText = Objects.requireNonNull(speechToText, "speechToText");
        this.vision = Objects.requireNonNull(vision, "vision");
    }

    public InboundMessage resolveText(InboundMessage message) {
        Objects.requireNonNull(message, "message");

        String resolvedText = switch (message.type()) {
            case AUDIO -> speechToText.transcribe(message.media()).text();
            case IMAGE -> vision.describe(message.media(), null);
            default -> null;
        };

        if (resolvedText == null) {
            return message;
        }

        return new InboundMessage(message.id(), message.botId(), message.source(), message.contact(),
                message.conversationRef(), message.type(), resolvedText, message.media(),
                message.timestamp(), message.metadata());
    }
}
