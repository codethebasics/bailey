package io.sector7.bailey.core.port;

/** Entrada invalida numa borda do sistema (webhook malformado, DTO invalido). Nao e retentavel. */
public class ValidationException extends RuntimeException {

    public ValidationException(String message) {
        super(message);
    }

    public ValidationException(String message, Throwable cause) {
        super(message, cause);
    }
}
