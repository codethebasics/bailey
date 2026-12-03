package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.ContactId;
import io.sector7.bailey.core.port.ConversationStore;

import java.util.Objects;

/**
 * Exclusão LGPD de dados por contato (ARCHITECTURE.md seção 16, M5) -
 * delega a {@link ConversationStore}, que apaga o contato e tudo
 * vinculado (cascade no schema - {@code V13__contact_data_cascade_delete.sql}).
 * Sem evento de domínio próprio: um evento gravado no outbox referenciaria
 * um {@code conversation_id} que está sendo apagado pela mesma operação
 * (cascade), então seria apagado junto - sem efeito. A prova operacional
 * de que a exclusão aconteceu é o log da chamada (`bailey-app`, MDC),
 * não o outbox.
 */
public final class DeleteContactData {

    private final ConversationStore store;

    public DeleteContactData(ConversationStore store) {
        this.store = Objects.requireNonNull(store, "store");
    }

    public void delete(ContactId contactId) {
        Objects.requireNonNull(contactId, "contactId");
        store.deleteContactData(contactId);
    }
}
