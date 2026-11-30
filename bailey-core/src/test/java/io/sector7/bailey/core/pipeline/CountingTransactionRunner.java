package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.port.TransactionRunner;

import java.util.function.Supplier;

/** Nao abre transacao real; so conta quantas vezes foi chamado, para o Dispatcher provar que usou o runner. */
final class CountingTransactionRunner implements TransactionRunner {

    private int invocations = 0;

    @Override
    public <T> T inTransaction(Supplier<T> work) {
        invocations++;
        return work.get();
    }

    int invocations() {
        return invocations;
    }
}
