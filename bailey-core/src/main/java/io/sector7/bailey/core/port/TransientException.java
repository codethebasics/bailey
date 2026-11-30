package io.sector7.bailey.core.port;

/** Falha passageira numa chamada externa (timeout, 5xx) - segura para retentar. */
public class TransientException extends RuntimeException {

    public TransientException(String message) {
        super(message);
    }

    public TransientException(String message, Throwable cause) {
        super(message, cause);
    }
}
