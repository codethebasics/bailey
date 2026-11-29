package io.sector7.bailey.core.port;

import io.sector7.bailey.core.domain.MediaRef;

public interface SpeechToTextPort {

    Transcription transcribe(MediaRef media);
}
