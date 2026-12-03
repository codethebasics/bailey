package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.ContactDataExport;
import io.sector7.bailey.core.domain.ContactId;
import io.sector7.bailey.core.port.ConversationStore;

import java.util.Objects;
import java.util.Optional;

/**
 * Exportação LGPD de dados por contato (ARCHITECTURE.md seção 16, M5) -
 * delega a {@link ConversationStore}; existe para que a camada web
 * chame um serviço do core, não um adaptador direto (regra do
 * ArchUnit, ARCHITECTURE.md seção 18).
 */
public final class ExportContactData {

    private final ConversationStore store;

    public ExportContactData(ConversationStore store) {
        this.store = Objects.requireNonNull(store, "store");
    }

    public Optional<ContactDataExport> export(ContactId contactId) {
        Objects.requireNonNull(contactId, "contactId");
        return store.exportContactData(contactId);
    }
}
