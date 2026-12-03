package io.sector7.bailey.app.web;

import io.sector7.bailey.app.config.BotProperties;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.pipeline.DeleteKnowledgeDocument;
import io.sector7.bailey.core.pipeline.UpsertKnowledgeDocument;
import io.sector7.bailey.core.port.KnowledgeDocument;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.Objects;

/**
 * POST/DELETE /v1/kb/documents (ARCHITECTURE.md seção 21, M5, escopo
 * kb:write - SecurityConfiguration). {@code KnowledgePort#upsertDocument}/
 * {@code deleteDocument} já existem desde M1 - só faltava expor via
 * HTTP; nenhuma lógica nova aqui, por isso bot_id vem de
 * {@code BotProperties} (instância de bot único, mesmo padrão de
 * {@code WebhookSubscriptionsController}), não do corpo da requisição.
 */
@RestController
@RequestMapping("/v1/kb/documents")
public class KnowledgeAdminController {

    private final UpsertKnowledgeDocument upsertKnowledgeDocument;
    private final DeleteKnowledgeDocument deleteKnowledgeDocument;
    private final BotProperties botProperties;

    public KnowledgeAdminController(UpsertKnowledgeDocument upsertKnowledgeDocument,
                                     DeleteKnowledgeDocument deleteKnowledgeDocument, BotProperties botProperties) {
        this.upsertKnowledgeDocument = Objects.requireNonNull(upsertKnowledgeDocument, "upsertKnowledgeDocument");
        this.deleteKnowledgeDocument = Objects.requireNonNull(deleteKnowledgeDocument, "deleteKnowledgeDocument");
        this.botProperties = Objects.requireNonNull(botProperties, "botProperties");
    }

    @PostMapping
    public ResponseEntity<Void> upsert(@Valid @RequestBody UpsertKnowledgeDocumentRequest request) {
        upsertKnowledgeDocument.upsert(new KnowledgeDocument(
                request.id(), new BotId(botProperties.id()), request.content(),
                request.metadata() == null ? Map.of() : request.metadata()));
        return ResponseEntity.ok().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable("id") String id) {
        deleteKnowledgeDocument.delete(new BotId(botProperties.id()), id);
        return ResponseEntity.noContent().build();
    }
}
