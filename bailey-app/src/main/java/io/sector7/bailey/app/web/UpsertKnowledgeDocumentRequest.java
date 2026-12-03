package io.sector7.bailey.app.web;

import jakarta.validation.constraints.NotBlank;
import org.jspecify.annotations.Nullable;

import java.util.Map;

/** POST /v1/kb/documents (ARCHITECTURE.md seção 21, M5, escopo kb:write). */
public record UpsertKnowledgeDocumentRequest(
        @NotBlank String id,
        @NotBlank String content,
        @Nullable Map<String, Object> metadata
) {
}
