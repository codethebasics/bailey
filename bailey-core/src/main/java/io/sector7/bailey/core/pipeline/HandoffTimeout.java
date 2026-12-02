package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.port.JobScheduler;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * Agenda a liberacao automatica de um transbordo sem atendente
 * (ARCHITECTURE.md secao 11), mesmo padrao do {@link Buffer}: so agenda o
 * job, nao le nem cancela nada. Quem dispara o job (fora do core) confere
 * se a conversa ainda esta em HANDOFF_PENDING antes de agir (ver
 * {@link ReleaseHandoff}) - se um humano ja assumiu ou ja liberou antes,
 * o job so encontra um no-op; por isso nao e necessario cancelar nada
 * aqui quando isso acontece.
 */
public final class HandoffTimeout {

    public static final String JOB_TYPE = "release_handoff_timeout";

    private final JobScheduler scheduler;

    public HandoffTimeout(JobScheduler scheduler) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
    }

    public void schedule(Conversation conversation, Instant now, Duration timeout) {
        Objects.requireNonNull(conversation, "conversation");
        Objects.requireNonNull(now, "now");
        Objects.requireNonNull(timeout, "timeout");

        scheduler.scheduleOrReschedule(jobId(conversation.id()), JOB_TYPE, now.plus(timeout), Map.of(
                "conversationId", conversation.id().value().toString(),
                "botId", conversation.botId().value()));
    }

    public static String jobId(ConversationId conversationId) {
        return "handoff-timeout:" + conversationId.value();
    }
}
