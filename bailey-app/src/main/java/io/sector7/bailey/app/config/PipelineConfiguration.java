package io.sector7.bailey.app.config;

import io.sector7.bailey.core.pipeline.Agent;
import io.sector7.bailey.core.pipeline.Buffer;
import io.sector7.bailey.core.pipeline.CloseConversation;
import io.sector7.bailey.core.pipeline.DeleteContactData;
import io.sector7.bailey.core.pipeline.DeleteKnowledgeDocument;
import io.sector7.bailey.core.pipeline.Dispatcher;
import io.sector7.bailey.core.pipeline.ExportContactData;
import io.sector7.bailey.core.pipeline.Guardrails;
import io.sector7.bailey.core.pipeline.HandleInboundMessage;
import io.sector7.bailey.core.pipeline.HandoffTimeout;
import io.sector7.bailey.core.pipeline.Ingest;
import io.sector7.bailey.core.pipeline.MediaProcessing;
import io.sector7.bailey.core.pipeline.Policies;
import io.sector7.bailey.core.pipeline.PurgeExpiredMessages;
import io.sector7.bailey.core.pipeline.ReleaseHandoff;
import io.sector7.bailey.core.pipeline.UpsertKnowledgeDocument;
import io.sector7.bailey.core.port.ConversationStore;
import io.sector7.bailey.core.port.EventPublisher;
import io.sector7.bailey.core.port.HandoffPort;
import io.sector7.bailey.core.port.KnowledgePort;
import io.sector7.bailey.core.port.LlmPort;
import io.sector7.bailey.core.port.SpeechToTextPort;
import io.sector7.bailey.core.port.TransactionRunner;
import io.sector7.bailey.core.port.VisionPort;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.Duration;

/**
 * Instancia os servicos do core (sem anotacao Spring neles) a partir dos
 * adapters escolhidos (AGENTS.md secao "Composicao"). Nenhuma logica aqui -
 * so fiacao.
 */
@Configuration
public class PipelineConfiguration {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public Ingest ingest(ConversationStore conversationStore) {
        return new Ingest(conversationStore);
    }

    @Bean
    public Policies policies(ConversationStore conversationStore) {
        return new Policies(conversationStore);
    }

    @Bean
    public Agent agent(LlmPort llmPort, KnowledgePort knowledgePort) {
        return new Agent(llmPort, knowledgePort);
    }

    @Bean
    public Guardrails guardrails() {
        return new Guardrails();
    }

    /**
     * handoffTimeout e {@code @Nullable} (SchedulerConfiguration so compoe
     * esse bean quando spring.flyway.enabled=true, mesmo motivo do Buffer)
     * - contextos sem Scheduler real simplesmente nao agendam a liberacao
     * automatica do transbordo; ReleaseHandoff (chamado manualmente via API
     * ou pelo job quando ele existir) continua funcionando normalmente.
     */
    @Bean
    public Dispatcher dispatcher(ConversationStore conversationStore, HandoffPort handoffPort,
                                  EventPublisher eventPublisher, TransactionRunner transactionRunner, Clock clock,
                                  @Nullable HandoffTimeout handoffTimeout,
                                  @Value("${bailey.pipeline.handoff-timeout:PT30M}") Duration handoffTimeoutDuration) {
        return new Dispatcher(conversationStore, handoffPort, eventPublisher, transactionRunner, clock,
                handoffTimeout, handoffTimeout == null ? null : handoffTimeoutDuration);
    }

    @Bean
    public ReleaseHandoff releaseHandoff(ConversationStore conversationStore, EventPublisher eventPublisher,
                                           TransactionRunner transactionRunner, Clock clock) {
        return new ReleaseHandoff(conversationStore, eventPublisher, transactionRunner, clock);
    }

    @Bean
    public CloseConversation closeConversation(ConversationStore conversationStore, EventPublisher eventPublisher,
                                                  TransactionRunner transactionRunner, Clock clock) {
        return new CloseConversation(conversationStore, eventPublisher, transactionRunner, clock);
    }

    @Bean
    public PurgeExpiredMessages purgeExpiredMessages(ConversationStore conversationStore, Clock clock) {
        return new PurgeExpiredMessages(conversationStore, clock);
    }

    @Bean
    public ExportContactData exportContactData(ConversationStore conversationStore) {
        return new ExportContactData(conversationStore);
    }

    @Bean
    public DeleteContactData deleteContactData(ConversationStore conversationStore) {
        return new DeleteContactData(conversationStore);
    }

    @Bean
    public UpsertKnowledgeDocument upsertKnowledgeDocument(KnowledgePort knowledgePort) {
        return new UpsertKnowledgeDocument(knowledgePort);
    }

    @Bean
    public DeleteKnowledgeDocument deleteKnowledgeDocument(KnowledgePort knowledgePort) {
        return new DeleteKnowledgeDocument(knowledgePort);
    }

    @Bean
    public MediaProcessing mediaProcessing(SpeechToTextPort speechToTextPort, VisionPort visionPort) {
        return new MediaProcessing(speechToTextPort, visionPort);
    }

    /**
     * buffer e {@code @Nullable} (SchedulerConfiguration so compoe esse
     * bean quando spring.flyway.enabled=true - feature/pipeline-buffer-scheduler-real):
     * contextos sem uma tabela scheduled_tasks de verdade (ex.:
     * BaileyApplicationTests, H2 sem Flyway) ficam sem debounce, mas o
     * resto do pipeline continua funcionando (so quem chama
     * handle(..., bufferingEnabled=true) sem Buffer composto teria
     * problema, e nenhum teste nessa situacao faz isso).
     */
    @Bean
    public HandleInboundMessage handleInboundMessage(Ingest ingest, Policies policies, Agent agent,
                                                       Guardrails guardrails, Dispatcher dispatcher, Clock clock,
                                                       ConversationStore conversationStore, MediaProcessing mediaProcessing,
                                                       @Nullable Buffer buffer,
                                                       @Value("${bailey.pipeline.debounce-window:PT6S}") Duration debounceWindow) {
        return new HandleInboundMessage(ingest, policies, agent, guardrails, dispatcher, clock, conversationStore,
                buffer, buffer == null ? null : debounceWindow, mediaProcessing);
    }
}
