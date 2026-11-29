package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.ReplyPart;
import org.jspecify.annotations.Nullable;

import java.util.List;

public sealed interface AgentResult {

    record Responded(List<ReplyPart> messages, double confidence, @Nullable HandoffDecision handoff) implements AgentResult {}

    /** Modo estrito sem trecho relevante na KB: o LLM nem foi chamado. */
    record KnowledgeMiss(String question) implements AgentResult {}
}
