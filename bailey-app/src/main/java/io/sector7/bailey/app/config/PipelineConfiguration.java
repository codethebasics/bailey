package io.sector7.bailey.app.config;

import io.sector7.bailey.core.pipeline.Agent;
import io.sector7.bailey.core.pipeline.Dispatcher;
import io.sector7.bailey.core.pipeline.Guardrails;
import io.sector7.bailey.core.pipeline.HandleInboundMessage;
import io.sector7.bailey.core.pipeline.Ingest;
import io.sector7.bailey.core.pipeline.MediaProcessing;
import io.sector7.bailey.core.pipeline.Policies;
import io.sector7.bailey.core.port.ConversationStore;
import io.sector7.bailey.core.port.EventPublisher;
import io.sector7.bailey.core.port.HandoffPort;
import io.sector7.bailey.core.port.KnowledgePort;
import io.sector7.bailey.core.port.LlmPort;
import io.sector7.bailey.core.port.SpeechToTextPort;
import io.sector7.bailey.core.port.TransactionRunner;
import io.sector7.bailey.core.port.VisionPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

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

    @Bean
    public Dispatcher dispatcher(ConversationStore conversationStore, HandoffPort handoffPort,
                                  EventPublisher eventPublisher, TransactionRunner transactionRunner, Clock clock) {
        return new Dispatcher(conversationStore, handoffPort, eventPublisher, transactionRunner, clock);
    }

    @Bean
    public MediaProcessing mediaProcessing(SpeechToTextPort speechToTextPort, VisionPort visionPort) {
        return new MediaProcessing(speechToTextPort, visionPort);
    }

    /**
     * buffer/debounceWindow ficam null de proposito (feature/channel-webhook-endpoint):
     * o Scheduler real (polling + handler que le o lote e chama
     * processBufferedTurn) ainda nao existe - ver
     * docs/IMPLEMENTATION_CHECKLIST.md. media (STT/Vision) ja e real, pois
     * ja ha um canal de verdade (WhatsApp) que manda audio/imagem.
     */
    @Bean
    public HandleInboundMessage handleInboundMessage(Ingest ingest, Policies policies, Agent agent,
                                                       Guardrails guardrails, Dispatcher dispatcher, Clock clock,
                                                       MediaProcessing mediaProcessing) {
        return new HandleInboundMessage(ingest, policies, agent, guardrails, dispatcher, clock, null, null, mediaProcessing);
    }
}
