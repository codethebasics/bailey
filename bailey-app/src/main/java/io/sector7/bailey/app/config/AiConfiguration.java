package io.sector7.bailey.app.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.adapters.knowledge.pgvector.PgVectorKnowledgePort;
import io.sector7.bailey.adapters.llm.FallbackLlmPort;
import io.sector7.bailey.adapters.llm.anthropic.AnthropicLlmPort;
import io.sector7.bailey.adapters.llm.openai.OpenAiLlmPort;
import io.sector7.bailey.adapters.stt.openai.OpenAiSpeechToTextPort;
import io.sector7.bailey.adapters.vision.anthropic.AnthropicVisionPort;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.port.AlertPort;
import io.sector7.bailey.core.port.KnowledgePort;
import io.sector7.bailey.core.port.LlmPort;
import io.sector7.bailey.core.port.SpeechToTextPort;
import io.sector7.bailey.core.port.VisionPort;
import org.jspecify.annotations.Nullable;
import org.springframework.ai.audio.transcription.TranscriptionModel;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Monta os adapters de IA (Anthropic, OpenAI, pgvector) sobre os beans ja
 * autoconfigurados pelo Spring AI. VisionPort reaproveita o mesmo ChatModel
 * do Anthropic usado por LlmPort (Claude e nativamente multimodal) - ver
 * Historico de feature/adapter-vision.
 *
 * <p>Dois ChatModel coexistem em produção desde que
 * OpenAiChatAutoConfiguration deixou de ser excluída (feature/adapter-llm-fallback,
 * M4): "anthropicChatModel" (principal) e "openAiChatModel" (fallback,
 * nomes dados pelas respectivas autoconfigurações do Spring AI) -
 * qualificados explicitamente para não ficarem ambíguos. No perfil de
 * teste (TestAiStubsConfiguration), só "anthropicChatModel" existe -
 * {@code openAiChatModel} fica {@code null} e {@link #llmPort} não compõe
 * o fallback, sem precisar de um segundo stub.
 */
@Configuration
public class AiConfiguration {

    @Bean
    public RestClient restClient() {
        return RestClient.create();
    }

    /**
     * @param openAiChatModel {@code @Nullable} de propósito: só existe quando
     *                        {@code OpenAiChatAutoConfiguration} está ativa (sempre em
     *                        produção; excluída no perfil de teste) - sem ele, o fallback
     *                        simplesmente não é composto, mesmo padrão de outros beans
     *                        opcionais deste projeto (ex. {@code CallbackNotifier}).
     */
    @Bean
    public LlmPort llmPort(@Qualifier("anthropicChatModel") ChatModel anthropicChatModel,
                            @Nullable @Qualifier("openAiChatModel") ChatModel openAiChatModel,
                            ObjectMapper objectMapper, BotProperties botProperties, @Nullable AlertPort alertPort) {
        LlmPort primary = new AnthropicLlmPort(anthropicChatModel, objectMapper);
        if (openAiChatModel == null) {
            return primary;
        }
        return new FallbackLlmPort(primary, new OpenAiLlmPort(openAiChatModel, objectMapper),
                new BotId(botProperties.id()), alertPort);
    }

    @Bean
    public KnowledgePort knowledgePort(VectorStore vectorStore) {
        return new PgVectorKnowledgePort(vectorStore);
    }

    @Bean
    public SpeechToTextPort speechToTextPort(TranscriptionModel transcriptionModel, RestClient restClient) {
        return new OpenAiSpeechToTextPort(transcriptionModel, restClient);
    }

    @Bean
    public VisionPort visionPort(@Qualifier("anthropicChatModel") ChatModel anthropicChatModel, RestClient restClient) {
        return new AnthropicVisionPort(anthropicChatModel, restClient);
    }
}
