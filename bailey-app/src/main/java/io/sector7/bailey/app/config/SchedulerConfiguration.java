package io.sector7.bailey.app.config;

import com.github.kagkarlsson.scheduler.Scheduler;
import com.github.kagkarlsson.scheduler.SchedulerClient;
import com.github.kagkarlsson.scheduler.task.helper.OneTimeTask;
import com.github.kagkarlsson.scheduler.task.helper.Tasks;
import io.sector7.bailey.adapters.scheduler.dbscheduler.DbSchedulerJobScheduler;
import io.sector7.bailey.app.channel.ChannelPortRegistry;
import io.sector7.bailey.app.scheduler.ProcessBufferedTurnHandler;
import io.sector7.bailey.core.pipeline.BotConfig;
import io.sector7.bailey.core.pipeline.Buffer;
import io.sector7.bailey.core.pipeline.HandleInboundMessage;
import io.sector7.bailey.core.port.ConversationStore;
import io.sector7.bailey.core.port.JobScheduler;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.time.Duration;
import java.util.Map;

/**
 * Scheduler real do db-scheduler (ARCHITECTURE.md secao 6.2 e 8,
 * feature/pipeline-buffer-scheduler-real): poll + executa o job
 * {@code process_buffered_turn} agendado por {@link Buffer}, substituindo
 * o {@code SchedulerClient} write-only usado isoladamente desde
 * feature/adapter-job-scheduler (Scheduler ja implementa SchedulerClient).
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
            BotConfig botConfig, ChannelPortRegistry channelPorts) {
        return new ProcessBufferedTurnHandler(conversationStore, handleInboundMessage, botConfig, channelPorts);
    }

    @Bean
    public OneTimeTask<Map> processBufferedTurnTask(ProcessBufferedTurnHandler handler) {
        return Tasks.oneTime("process_buffered_turn", Map.class)
                .execute((taskInstance, executionContext) -> handler.handle(taskInstance.getData()));
    }

    @Bean(initMethod = "start", destroyMethod = "stop")
    public Scheduler scheduler(DataSource dataSource, OneTimeTask<Map> processBufferedTurnTask) {
        return Scheduler.create(dataSource, processBufferedTurnTask)
                .pollingInterval(Duration.ofSeconds(1))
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
