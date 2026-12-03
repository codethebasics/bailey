package io.sector7.bailey.app.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.kagkarlsson.scheduler.Scheduler;
import com.github.kagkarlsson.scheduler.SchedulerClient;
import com.github.kagkarlsson.scheduler.task.helper.OneTimeTask;
import com.github.kagkarlsson.scheduler.task.helper.RecurringTask;
import com.github.kagkarlsson.scheduler.task.helper.Tasks;
import com.github.kagkarlsson.scheduler.task.schedule.FixedDelay;
import io.sector7.bailey.adapters.events.webhook.WebhookDeliveryJob;
import io.sector7.bailey.adapters.scheduler.dbscheduler.DbSchedulerJobScheduler;
import io.sector7.bailey.app.channel.ChannelPortRegistry;
import io.sector7.bailey.app.scheduler.MessageRetentionHandler;
import io.sector7.bailey.app.scheduler.ProcessBufferedTurnHandler;
import io.sector7.bailey.app.scheduler.ReleaseHandoffTimeoutHandler;
import io.sector7.bailey.app.web.CallbackNotifier;
import io.sector7.bailey.core.pipeline.BotConfig;
import io.sector7.bailey.core.pipeline.Buffer;
import io.sector7.bailey.core.pipeline.HandleInboundMessage;
import io.sector7.bailey.core.pipeline.HandoffTimeout;
import io.sector7.bailey.core.pipeline.PurgeExpiredMessages;
import io.sector7.bailey.core.pipeline.ReleaseHandoff;
import io.sector7.bailey.core.port.AlertPort;
import io.sector7.bailey.core.port.ConversationStore;
import io.sector7.bailey.core.port.JobScheduler;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;

import javax.sql.DataSource;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;

/**
 * Scheduler real do db-scheduler (ARCHITECTURE.md secao 6.2 e 8,
 * feature/pipeline-buffer-scheduler-real): poll + executa o job
 * {@code process_buffered_turn} agendado por {@link Buffer}, substituindo
 * o {@code SchedulerClient} write-only usado isoladamente desde
 * feature/adapter-job-scheduler (Scheduler ja implementa SchedulerClient).
 * Tambem registra {@code webhook_delivery} (feature/adapter-webhook-delivery),
 * uma RecurringTask que roda {@link WebhookDeliveryJob} a cada 10s - nao
 * depende de nenhum agendamento externo (a diferenca de
 * {@code process_buffered_turn}, que so e agendado quando o Buffer decide).
 * Precisa de {@code .startTasks(...)} no builder para ganhar sua primeira
 * execucao de verdade - passar a RecurringTask so para {@code Scheduler.create(...)}
 * registra a task para resolucao, mas nao agenda nada (confirmado rodando
 * de verdade: sem {@code startTasks}, nunca disparava).
 *
 * <p>Condicional a {@code spring.flyway.enabled=true}: so faz sentido
 * fazer polling contra a tabela {@code scheduled_tasks} quando ela existe
 * de verdade (migrada pelo Flyway). O application.yml de teste padrao usa
 * H2 com Flyway desligado (contexto so para outros fins, ex.:
 * BaileyApplicationTests) - sem isso, o Scheduler falharia ao iniciar
 * procurando uma tabela que nao existe. Testes que precisam do debounce
 * de verdade (ex.: ChannelWebhookControllerTest) ja usam Testcontainers
 * Postgres com Flyway habilitado.
 *
 * <p>Ciclo de dependencia real entre beans (nao entre classes do core -
 * HandleInboundMessage/ProcessBufferedTurnHandler nao se conhecem):
 * {@code handleInboundMessage} (PipelineConfiguration) precisa de
 * {@code buffer} -> {@code jobScheduler} -> {@code scheduler} ->
 * {@code processBufferedTurnTask} -> {@code processBufferedTurnHandler},
 * que por sua vez precisa de volta de {@code handleInboundMessage} (para
 * chamar handleBufferedMessages quando o job dispara). Quebrado
 * recebendo um {@code ObjectProvider<HandleInboundMessage>} em
 * ProcessBufferedTurnHandler em vez do bean direto - resolvido so no
 * primeiro uso de verdade, nunca durante a criacao dos beans.
 * {@code @Lazy} nao funciona aqui: HandleInboundMessage e {@code final},
 * CGLIB nao consegue gerar uma subclasse-proxy para ela.
 */
@Configuration
@ConditionalOnProperty(prefix = "spring.flyway", name = "enabled", havingValue = "true")
public class SchedulerConfiguration {

    @Bean
    public ProcessBufferedTurnHandler processBufferedTurnHandler(
            ConversationStore conversationStore,
            org.springframework.beans.factory.ObjectProvider<HandleInboundMessage> handleInboundMessage,
            BotConfig botConfig, ChannelPortRegistry channelPorts, @Nullable CallbackNotifier callbackNotifier) {
        return new ProcessBufferedTurnHandler(conversationStore, handleInboundMessage, botConfig, channelPorts, callbackNotifier);
    }

    @Bean
    public OneTimeTask<Map> processBufferedTurnTask(ProcessBufferedTurnHandler handler) {
        return Tasks.oneTime("process_buffered_turn", Map.class)
                .execute((taskInstance, executionContext) -> handler.handle(taskInstance.getData()));
    }

    /**
     * feature/channel-handoff-api: handler real do job agendado por
     * {@link HandoffTimeout} (ARCHITECTURE.md secao 11) quando um
     * transbordo abre. Sem ciclo de dependencia como processBufferedTurnHandler -
     * ReleaseHandoff nao depende de nada que volte pro Scheduler, injetado
     * direto, sem ObjectProvider.
     */
    @Bean
    public ReleaseHandoffTimeoutHandler releaseHandoffTimeoutHandler(ReleaseHandoff releaseHandoff) {
        return new ReleaseHandoffTimeoutHandler(releaseHandoff);
    }

    @Bean
    public OneTimeTask<Map> releaseHandoffTimeoutTask(ReleaseHandoffTimeoutHandler handler) {
        return Tasks.oneTime("release_handoff_timeout", Map.class)
                .execute((taskInstance, executionContext) -> handler.handle(taskInstance.getData()));
    }

    @Bean
    public HandoffTimeout handoffTimeout(JobScheduler jobScheduler) {
        return new HandoffTimeout(jobScheduler);
    }

    /**
     * feature/adapter-webhook-delivery: fan-out de outbox_events pendentes
     * para webhook_deliveries + entrega assinada com retentativas. Intervalo
     * proprio (10s, via FixedDelay na propria RecurringTask) - mais espacado
     * que o polling do Scheduler (1s, usado pelo debounce) porque entrega de
     * webhook nao tem a mesma exigencia de latencia do buffer de mensagens.
     */
    @Bean
    public WebhookDeliveryJob webhookDeliveryJob(JdbcClient jdbcClient, RestClient restClient,
                                                   ObjectMapper objectMapper, Clock clock, @Nullable AlertPort alertPort) {
        return new WebhookDeliveryJob(jdbcClient, restClient, objectMapper, clock, alertPort);
    }

    @Bean
    public RecurringTask<Void> webhookDeliveryTask(WebhookDeliveryJob webhookDeliveryJob) {
        return Tasks.recurring("webhook_delivery", FixedDelay.of(Duration.ofSeconds(10)))
                .execute((taskInstance, executionContext) -> webhookDeliveryJob.run());
    }

    @Bean
    public MessageRetentionHandler messageRetentionHandler(PurgeExpiredMessages purgeExpiredMessages, BotProperties botProperties) {
        return new MessageRetentionHandler(purgeExpiredMessages, botProperties);
    }

    /**
     * feature/app-business-metrics: retencao/LGPD (ARCHITECTURE.md secao 15,
     * bot-YAML {@code retention.messages_days}) - purga mensagens vencidas
     * uma vez por dia (logica de verdade em {@link MessageRetentionHandler}).
     * Mesmo padrao RecurringTask de webhookDeliveryTask - precisa entrar em
     * startTasks(...) no builder do Scheduler.
     */
    @Bean
    public RecurringTask<Void> messageRetentionTask(MessageRetentionHandler messageRetentionHandler) {
        return Tasks.recurring("message_retention", FixedDelay.of(Duration.ofHours(24)))
                .execute((taskInstance, executionContext) -> messageRetentionHandler.run());
    }

    @Bean(initMethod = "start", destroyMethod = "stop")
    public Scheduler scheduler(DataSource dataSource, OneTimeTask<Map> processBufferedTurnTask,
                                OneTimeTask<Map> releaseHandoffTimeoutTask, RecurringTask<Void> webhookDeliveryTask,
                                RecurringTask<Void> messageRetentionTask) {
        // webhookDeliveryTask/messageRetentionTask so em startTasks(), nao tambem em
        // create(...) - passar a mesma task nos dois gera "Duplicate key" no
        // TaskResolver (startTasks ja registra a task para resolucao, alem de
        // agendar a primeira execucao).
        return Scheduler.create(dataSource, processBufferedTurnTask, releaseHandoffTimeoutTask)
                .pollingInterval(Duration.ofSeconds(1))
                // RecurringTask so ganha sua primeira execucao automaticamente se passada
                // aqui (OnStartup) - passar so para Scheduler.create(...) registra a task
                // para ser resolvida quando uma execucao dela aparecer, mas nao agenda
                // nenhuma execucao nova; confirmado rodando de verdade (webhook_delivery
                // nunca disparava sem isso, apesar de registrada).
                .startTasks(webhookDeliveryTask, messageRetentionTask)
                .build();
    }

    @Bean
    public JobScheduler jobScheduler(SchedulerClient scheduler) {
        return new DbSchedulerJobScheduler(scheduler);
    }

    @Bean
    public Buffer buffer(JobScheduler jobScheduler) {
        return new Buffer(jobScheduler);
    }
}
