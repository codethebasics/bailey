package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.HandoffReason;

public sealed interface PolicyDecision {

    /** Nenhuma politica se aplicou; segue para o Agent. */
    record Continue() implements PolicyDecision {}

    /** HUMAN_ACTIVE, contato em opt-out ou fora do horario com register_only: so registra, nao responde. */
    record BlockSilently() implements PolicyDecision {}

    /** Palavra-chave de transbordo imediato. */
    record RequestHandoff(HandoffReason reason, String summary) implements PolicyDecision {}

    /** Fora do horario com answer_and_notify: responde com o aviso configurado, sem chamar o Agent. */
    record RespondWithNotice(String notice) implements PolicyDecision {}
}
