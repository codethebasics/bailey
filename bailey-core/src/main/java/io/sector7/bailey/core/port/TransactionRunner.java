package io.sector7.bailey.core.port;

import java.util.function.Supplier;

/** O core nao conhece @Transactional; quem implementa decide a estrategia. */
public interface TransactionRunner {

    <T> T inTransaction(Supplier<T> work);
}
