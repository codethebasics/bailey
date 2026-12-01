package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.MediaRef;
import io.sector7.bailey.core.port.VisionPort;
import org.jspecify.annotations.Nullable;

/** Duble local de {@link VisionPort} (bailey-core nao pode depender de bailey-test-support). */
final class StaticVisionPort implements VisionPort {

    private String next = "";
    private MediaRef lastMedia;

    void willReturn(String description) {
        this.next = description;
    }

    @Override
    public String describe(MediaRef media, @Nullable String instruction) {
        this.lastMedia = media;
        return next;
    }

    MediaRef lastMedia() {
        return lastMedia;
    }
}
