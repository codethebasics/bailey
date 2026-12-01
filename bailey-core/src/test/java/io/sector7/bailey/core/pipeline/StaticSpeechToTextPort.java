package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.MediaRef;
import io.sector7.bailey.core.port.SpeechToTextPort;
import io.sector7.bailey.core.port.Transcription;

/** Duble local de {@link SpeechToTextPort} (bailey-core nao pode depender de bailey-test-support). */
final class StaticSpeechToTextPort implements SpeechToTextPort {

    private Transcription next = new Transcription("", null);
    private MediaRef lastMedia;

    void willReturn(Transcription transcription) {
        this.next = transcription;
    }

    @Override
    public Transcription transcribe(MediaRef media) {
        this.lastMedia = media;
        return next;
    }

    MediaRef lastMedia() {
        return lastMedia;
    }
}
