package io.sector7.bailey.adapters.stt.openai;

import org.springframework.ai.audio.transcription.AudioTranscription;
import org.springframework.ai.audio.transcription.AudioTranscriptionPrompt;
import org.springframework.ai.audio.transcription.AudioTranscriptionResponse;
import org.springframework.ai.audio.transcription.TranscriptionModel;
import org.springframework.ai.openai.metadata.OpenAiAudioTranscriptionResponseMetadata;

import java.io.IOException;
import java.io.UncheckedIOException;

/** Duble local de TranscriptionModel: nenhum teste padrao chama a OpenAI de verdade (AGENTS.md). */
final class StubTranscriptionModel implements TranscriptionModel {

    private String nextText = "";
    private String nextLanguage;
    private byte[] lastResourceBytes;
    private String lastResourceFilename;

    void willReturn(String text) {
        this.nextText = text;
        this.nextLanguage = null;
    }

    void willReturnWithLanguage(String text, String language) {
        this.nextText = text;
        this.nextLanguage = language;
    }

    byte[] lastResourceBytes() {
        return lastResourceBytes;
    }

    String lastResourceFilename() {
        return lastResourceFilename;
    }

    @Override
    public AudioTranscriptionResponse call(AudioTranscriptionPrompt prompt) {
        try {
            this.lastResourceBytes = prompt.getInstructions().getInputStream().readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        this.lastResourceFilename = prompt.getInstructions().getFilename();

        AudioTranscription transcription = new AudioTranscription(nextText);
        if (nextLanguage == null) {
            return new AudioTranscriptionResponse(transcription);
        }
        return new AudioTranscriptionResponse(
                transcription, new OpenAiAudioTranscriptionResponseMetadata(null, nextLanguage, null, null, null));
    }
}
