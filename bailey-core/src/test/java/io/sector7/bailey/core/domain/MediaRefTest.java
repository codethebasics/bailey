package io.sector7.bailey.core.domain;

import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MediaRefTest {

    @Test
    void acceptsUrlOnly() {
        MediaRef media = new MediaRef(URI.create("https://cdn.example.com/a.png"), null, "image/png", null);

        assertThat(media.url()).isNotNull();
        assertThat(media.data()).isNull();
    }

    @Test
    void acceptsDataOnly() {
        MediaRef media = new MediaRef(null, new byte[]{1, 2, 3}, "image/png", null);

        assertThat(media.data()).isNotNull();
        assertThat(media.url()).isNull();
    }

    @Test
    void rejectsWhenNeitherUrlNorDataPresent() {
        assertThatThrownBy(() -> new MediaRef(null, null, "image/png", null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNullMimeType() {
        assertThatThrownBy(() -> new MediaRef(URI.create("https://cdn.example.com/a.png"), null, null, null))
                .isInstanceOf(NullPointerException.class);
    }
}
