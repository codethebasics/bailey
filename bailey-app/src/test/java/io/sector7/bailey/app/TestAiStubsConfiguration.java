package io.sector7.bailey.app;

import org.springframework.ai.audio.transcription.AudioTranscription;
import org.springframework.ai.audio.transcription.AudioTranscriptionResponse;
import org.springframework.ai.audio.transcription.TranscriptionModel;
import org.springframework.ai.document.Document;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.util.ArrayList;
import java.util.List;

/**
 * ChatModel/VectorStore/TranscriptionModel falsos para testes que sobem o
 * contexto completo, sem chamar nenhum provedor de IA real (AGENTS.md) e
 * sem precisar de um Postgres com a extensao pgvector (o datasource de
 * teste e H2). Mantem AnthropicChatAutoConfiguration/
 * PgVectorStoreAutoConfiguration/OpenAiAudioTranscriptionAutoConfiguration
 * excluidas (application.yml de teste) - esses beans substituem o que elas
 * dariam. VisionPort usa o mesmo ChatModel fake (reaproveitado, nao precisa
 * de outro stub). Nome do bean "anthropicChatModel" (nao soh "chatModel")
 * por convencao: AiConfiguration#llmPort/visionPort qualificam a injecao
 * por esse nome em produçao, onde o Anthropic e o OpenAI (fallback,
 * feature/adapter-llm-fallback) coexistem como dois beans ChatModel.
 */
@TestConfiguration
public class TestAiStubsConfiguration {

    @Bean
    public ChatModel anthropicChatModel() {
        return prompt -> new ChatResponse(List.of(new Generation(new AssistantMessage(
                "{\"messages\":[{\"text\":\"ok\"}],\"confidence\":0.9,\"handoff\":null}"))));
    }

    @Bean
    public VectorStore vectorStore() {
        return new InMemoryVectorStore();
    }

    @Bean
    public TranscriptionModel transcriptionModel() {
        return prompt -> new AudioTranscriptionResponse(new AudioTranscription("transcricao de teste"));
    }

    private static final class InMemoryVectorStore implements VectorStore {

        private final List<Document> documents = new ArrayList<>();

        @Override
        public void add(List<Document> docs) {
            documents.addAll(docs);
        }

        @Override
        public void delete(List<String> idList) {
            documents.removeIf(doc -> idList.contains(doc.getId()));
        }

        @Override
        public void delete(Filter.Expression filterExpression) {
            // suficiente para o smoke test: nao ha busca por filtro exercitada aqui.
        }

        @Override
        public List<Document> similaritySearch(SearchRequest request) {
            return List.of();
        }
    }
}
