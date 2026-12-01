package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.port.JobScheduler;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * Buffer/debounce (ARCHITECTURE.md secao 6.2): so agenda/reagenda o job
 * que vai processar o lote - nao acumula o texto das mensagens aqui (o
 * {@link JobScheduler} e so escrita, sem leitura do estado atual de um
 * job). Quem le as mensagens pendentes e monta o turno combinado e o
 * handler do job (feature/adapter-job-scheduler), fora do core.
 *
 * <p>Desativado no modo sincrono por decisao de quem chama
 * {@link HandleInboundMessage} - este passo simplesmente nao e invocado
 * nesse modo, nao ha uma flag "desligado" aqui dentro.
 */
public final class Buffer {

    private static final String JOB_TYPE = "process_buffered_turn";

    private final JobScheduler scheduler;

    public Buffer(JobScheduler scheduler) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
    }

    public BufferDecision schedule(Conversation conversation, Instant now, Duration debounceWindow) {
        Objects.requireNonNull(conversation, "conversation");
        Objects.requireNonNull(now, "now");
        Objects.requireNonNull(debounceWindow, "debounceWindow");

        String jobId = "buffer:" + conversation.id().value();
        scheduler.scheduleOrReschedule(jobId, JOB_TYPE, now.plus(debounceWindow), Map.of(
                "conversationId", conversation.id().value().toString(),
                "botId", conversation.botId().value()));
        return new BufferDecision(jobId);
    }
}
