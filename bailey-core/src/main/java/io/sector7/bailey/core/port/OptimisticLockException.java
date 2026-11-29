package io.sector7.bailey.core.port;

/** Lancada por {@link ConversationStore#save} quando a versao lida ja foi sobrescrita. */
public class OptimisticLockException extends RuntimeException {

    public OptimisticLockException(String message) {
        super(message);
    }
}
