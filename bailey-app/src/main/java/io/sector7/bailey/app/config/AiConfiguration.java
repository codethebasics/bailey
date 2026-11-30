package io.sector7.bailey.app.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.adapters.knowledge.pgvector.PgVectorKnowledgePort;
import io.sector7.bailey.adapters.llm.anthropic.AnthropicLlmPort;
import io.sector7.bailey.core.port.KnowledgePort;
import io.sector7.bailey.core.port.LlmPort;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Monta os adapters de IA (Anthropic, pgvector) sobre os beans ja autoconfigurados pelo Spring AI. */
@Configuration
public class AiConfiguration {

    @Bean
    public LlmPort llmPort(ChatModel chatModel, ObjectMapper objectMapper) {
        return new AnthropicLlmPort(chatModel, objectMapper);
    }

    @Bean
    public KnowledgePort knowledgePort(VectorStore vectorStore) {
        return new PgVectorKnowledgePort(vectorStore);
    }
}
