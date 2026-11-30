package io.sector7.bailey.adapters.tx;

import io.sector7.bailey.core.port.TransactionRunner;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * TransactionRunner via TransactionTemplate (ARCHITECTURE.md secao 8): o
 * core nao conhece @Transactional, so chama inTransaction(). Se work()
 * lancar uma exception, o TransactionTemplate desfaz tudo e relanca -
 * e assim que Ingest/Policies/Dispatcher ficam atomicos de ponta a ponta.
 */
public final class SpringTransactionRunner implements TransactionRunner {

    private final TransactionTemplate transactionTemplate;

    public SpringTransactionRunner(TransactionTemplate transactionTemplate) {
        this.transactionTemplate = Objects.requireNonNull(transactionTemplate, "transactionTemplate");
    }

    @Override
    public <T> T inTransaction(Supplier<T> work) {
        return transactionTemplate.execute(status -> work.get());
    }
}
