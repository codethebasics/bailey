package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.ReplyPart;

import java.util.List;

public sealed interface GuardrailResult {

    record Approved(List<ReplyPart> messages) implements GuardrailResult {}

    /** Quem chama decide o proximo passo: nova tentativa com instrucao corretiva, ou resposta segura + transbordo. */
    record Rejected(String reason) implements GuardrailResult {}
}
