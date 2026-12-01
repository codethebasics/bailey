package io.sector7.bailey.app.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.adapters.knowledge.pgvector.PgVectorKnowledgePort;
import io.sector7.bailey.adapters.llm.anthropic.AnthropicLlmPort;
import io.sector7.bailey.adapters.stt.openai.OpenAiSpeechToTextPort;
import io.sector7.bailey.adapters.vision.anthropic.AnthropicVisionPort;
import io.sector7.bailey.core.port.KnowledgePort;
import io.sector7.bailey.core.port.LlmPort;
import io.sector7.bailey.core.port.SpeechToTextPort;
import io.sector7.bailey.core.port.VisionPort;
import org.springframework.ai.audio.transcription.TranscriptionModel;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Monta os adapters de IA (Anthropic, OpenAI, pgvector) sobre os beans ja
 * autoconfigurados pelo Spring AI. VisionPort reaproveita o mesmo ChatModel
 * do Anthropic usado por LlmPort (Claude e nativamente multimodal) - ver
 * Historico de feature/adapter-vision.
 */
@Configuration
public class AiConfiguration {

    @Bean
    public RestClient restClient() {
        return RestClient.create();
    }

    @Bean
    public LlmPort llmPort(ChatModel chatModel, ObjectMapper objectMapper) {
        return new AnthropicLlmPort(chatModel, objectMapper);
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
    public VisionPort visionPort(ChatModel chatModel, RestClient restClient) {
        return new AnthropicVisionPort(chatModel, restClient);
    }
}
