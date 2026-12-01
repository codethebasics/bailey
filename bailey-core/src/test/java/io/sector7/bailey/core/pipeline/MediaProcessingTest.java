package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MediaRef;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.port.Transcription;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Passo de processamento de midia (ARCHITECTURE.md secao 6.3): nunca
 * reescreve a mensagem original persistida - so produz uma copia em
 * memoria com o texto resolvido, usada pelo resto do pipeline.
 */
class MediaProcessingTest {

    private final StaticSpeechToTextPort speechToText = new StaticSpeechToTextPort();
    private final StaticVisionPort vision = new StaticVisionPort();
    private final MediaProcessing media = new MediaProcessing(speechToText, vision);

    private final BotId botId = new BotId("clinica-sorriso");
    private final SourceRef source = new SourceRef("whatsappcloud", null, null);
    private final ContactRef contactRef = new ContactRef("5561999990000", null, "Ana");
    private final MediaRef mediaRef = new MediaRef(URI.create("https://cdn.example.com/a.ogg"), null, "audio/ogg", 5, null);

    private InboundMessage message(MessageType type, String text, MediaRef mediaRef) {
        return new InboundMessage("msg-1", botId, source, contactRef, null, type, text, mediaRef,
                Instant.parse("2026-11-30T12:00:00Z"), Map.of());
    }

    @Test
    void transcribesAudioIntoTheMessageTextWithoutLosingTheOriginalMedia() {
        speechToText.willReturn(new Transcription("vocês atendem sábado?", "pt"));
        InboundMessage audio = message(MessageType.AUDIO, null, mediaRef);

        InboundMessage resolved = media.resolveText(audio);

        assertThat(resolved.text()).isEqualTo("vocês atendem sábado?");
        assertThat(resolved.media()).isEqualTo(mediaRef);
        assertThat(resolved.type()).isEqualTo(MessageType.AUDIO);
        assertThat(speechToText.lastMedia()).isEqualTo(mediaRef);
    }

    @Test
    void describesAnImageIntoTheMessageText() {
        vision.willReturn("Foto de um comprovante de pagamento.");
        MediaRef imageRef = new MediaRef(URI.create("https://cdn.example.com/a.png"), null, "image/png", null, null);
        InboundMessage image = message(MessageType.IMAGE, null, imageRef);

        InboundMessage resolved = media.resolveText(image);

        assertThat(resolved.text()).isEqualTo("Foto de um comprovante de pagamento.");
        assertThat(resolved.media()).isEqualTo(imageRef);
        assertThat(vision.lastMedia()).isEqualTo(imageRef);
    }

    @Test
    void textMessagesPassThroughUnchanged() {
        InboundMessage text = message(MessageType.TEXT, "oi", null);

        InboundMessage resolved = media.resolveText(text);

        assertThat(resolved).isEqualTo(text);
    }
}
