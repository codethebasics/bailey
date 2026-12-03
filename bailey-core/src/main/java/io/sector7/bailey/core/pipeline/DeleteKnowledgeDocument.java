package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.port.KnowledgePort;

import java.util.Objects;

/**
 * Administração da base de conhecimento via API (ARCHITECTURE.md
 * seção 21, M5) - delega a {@link KnowledgePort}, mesma razão de
 * {@link UpsertKnowledgeDocument}.
 */
public final class DeleteKnowledgeDocument {

    private final KnowledgePort knowledgePort;

    public DeleteKnowledgeDocument(KnowledgePort knowledgePort) {
        this.knowledgePort = Objects.requireNonNull(knowledgePort, "knowledgePort");
    }

    public void delete(BotId botId, String documentId) {
        Objects.requireNonNull(botId, "botId");
        Objects.requireNonNull(documentId, "documentId");
        knowledgePort.deleteDocument(botId, documentId);
    }
}
