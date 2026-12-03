package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.port.KnowledgeDocument;
import io.sector7.bailey.core.port.KnowledgePort;

import java.util.Objects;

/**
 * Administração da base de conhecimento via API (ARCHITECTURE.md
 * seção 21, M5) - delega a {@link KnowledgePort} (já existe desde M1),
 * existe para que a camada web chame um serviço do core, não um
 * adaptador direto (regra do ArchUnit, ARCHITECTURE.md seção 18).
 */
public final class UpsertKnowledgeDocument {

    private final KnowledgePort knowledgePort;

    public UpsertKnowledgeDocument(KnowledgePort knowledgePort) {
        this.knowledgePort = Objects.requireNonNull(knowledgePort, "knowledgePort");
    }

    public void upsert(KnowledgeDocument document) {
        Objects.requireNonNull(document, "document");
        knowledgePort.upsertDocument(document);
    }
}
