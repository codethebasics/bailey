package io.sector7.bailey.core.domain;

import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.util.Objects;

/**
 * downloadAuthorization: valor pronto para o header HTTP {@code Authorization}
 * (ex.: {@code "Bearer xxx"}), quando {@code url} exige autenticacao para
 * ser baixado. Generico - nao especifico de canal: alguns canais (ex.:
 * WhatsApp Cloud API, cuja referencia de midia e so um id de consulta na
 * Graph API) precisam disso, outros deixam {@code null}. Quem baixa o
 * conteudo (SpeechToTextPort/VisionPort) usa isso sem precisar saber qual
 * canal originou a midia.
 */
public record MediaRef(
        @Nullable URI url,
        byte @Nullable [] data,
        String mimeType,
        @Nullable Integer durationSec,
        @Nullable String downloadAuthorization
) {

    public MediaRef {
        Objects.requireNonNull(mimeType, "mimeType");
        if (url == null && data == null) {
            throw new IllegalArgumentException("MediaRef precisa de url ou data");
        }
    }
}
