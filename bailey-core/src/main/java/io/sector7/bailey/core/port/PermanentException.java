package io.sector7.bailey.core.port;

/** Falha definitiva numa chamada externa (4xx exceto rate limit, erro de configuracao) - retentar nao ajuda. */
public class PermanentException extends RuntimeException {

    public PermanentException(String message) {
        super(message);
    }

    public PermanentException(String message, Throwable cause) {
        super(message, cause);
    }
}
