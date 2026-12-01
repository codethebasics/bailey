package io.sector7.bailey.core.domain;

import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MediaRefTest {

    @Test
    void acceptsUrlOnly() {
        MediaRef media = new MediaRef(URI.create("https://cdn.example.com/a.png"), null, "image/png", null, null);

        assertThat(media.url()).isNotNull();
        assertThat(media.data()).isNull();
    }

    @Test
    void acceptsDataOnly() {
        MediaRef media = new MediaRef(null, new byte[]{1, 2, 3}, "image/png", null, null);

        assertThat(media.data()).isNotNull();
        assertThat(media.url()).isNull();
    }

    @Test
    void rejectsWhenNeitherUrlNorDataPresent() {
        assertThatThrownBy(() -> new MediaRef(null, null, "image/png", null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNullMimeType() {
        assertThatThrownBy(() -> new MediaRef(URI.create("https://cdn.example.com/a.png"), null, null, null, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void downloadAuthorizationIsOptionalAndDefaultsToNull() {
        MediaRef withoutAuth = new MediaRef(URI.create("https://cdn.example.com/a.png"), null, "image/png", null, null);
        MediaRef withAuth = new MediaRef(
                URI.create("https://graph.facebook.com/v21.0/media-1"), null, "audio/ogg", null, "Bearer token-123");

        assertThat(withoutAuth.downloadAuthorization()).isNull();
        assertThat(withAuth.downloadAuthorization()).isEqualTo("Bearer token-123");
    }
}
