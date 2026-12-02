package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.HandoffReason;

public sealed interface PolicyDecision {

    /** Nenhuma politica se aplicou; segue para o Agent. */
    record Continue() implements PolicyDecision {}

    /**
     * HANDOFF_PENDING/HUMAN_ACTIVE, contato em opt-out ou fora do horario
     * com register_only: so registra, nao responde. Nos dois primeiros
     * casos, {@link HandleInboundMessage} ainda encaminha a mensagem para
     * quem assumiu o transbordo (feature/pipeline-forward-to-handoff) -
     * "nao responde" e sobre o bot, nao sobre a mensagem ser descartada.
     */
    record BlockSilently() implements PolicyDecision {}

    /** Palavra-chave de transbordo imediato. */
    record RequestHandoff(HandoffReason reason, String summary) implements PolicyDecision {}

    /** Fora do horario com answer_and_notify: responde com o aviso configurado, sem chamar o Agent. */
    record RespondWithNotice(String notice) implements PolicyDecision {}
}
