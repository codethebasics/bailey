package io.sector7.bailey.app.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prova o application.yml de producao de verdade (nao uma copia) -
 * AGENTS.md regra 11 (segredos so por variavel de ambiente, nunca em
 * application.yml versionado) e regra 13 (initialize-schema do
 * PgVectorStore desligado). feature/infra-datasource-config.
 */
class ProductionApplicationYmlTest {

    @SuppressWarnings("unchecked")
    private Map<String, Object> loadProperties() throws IOException {
        YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
        List<PropertySource<?>> sources = loader.load("application",
                new FileSystemResource(Path.of("src/main/resources/application.yml").toFile()));
        return ((MapPropertySource) sources.get(0)).getSource();
    }

    private static List<String> excludedAutoconfigurations(Map<String, Object> props) {
        List<String> excluded = new ArrayList<>();
        for (int i = 0; props.containsKey("spring.autoconfigure.exclude[" + i + "]"); i++) {
            excluded.add(String.valueOf(props.get("spring.autoconfigure.exclude[" + i + "]")));
        }
        return excluded;
    }

    @Test
    void neverHardcodesASecretValueOnlyEnvVarReferences() throws IOException {
        Map<String, Object> props = loadProperties();

        assertThat(valueOf(props, "spring.datasource.password")).isEqualTo("${DB_PASSWORD}");
        assertThat(valueOf(props, "spring.ai.anthropic.api-key")).isEqualTo("${ANTHROPIC_API_KEY}");
        assertThat(valueOf(props, "spring.ai.openai.api-key")).isEqualTo("${OPENAI_API_KEY}");
        assertThat(valueOf(props, "bailey.channels.whatsapp-cloud.access-token")).isEqualTo("${WHATSAPP_ACCESS_TOKEN:}");
        assertThat(valueOf(props, "bailey.channels.whatsapp-cloud.app-secret")).isEqualTo("${WHATSAPP_APP_SECRET:}");
        assertThat(valueOf(props, "bailey.channels.whatsapp-cloud.verify-token")).isEqualTo("${WHATSAPP_VERIFY_TOKEN:}");
        assertThat(valueOf(props, "bailey.alert.telegram.bot-token")).isEqualTo("${BAILEY_ALERT_TELEGRAM_BOT_TOKEN:}");
        assertThat(valueOf(props, "bailey.alert.telegram.chat-id")).isEqualTo("${BAILEY_ALERT_TELEGRAM_CHAT_ID:}");
        assertThat(valueOf(props, "bailey.security.bootstrap-api-key")).isEqualTo("${BAILEY_SECURITY_BOOTSTRAP_API_KEY:}");
        assertThat(valueOf(props, "bailey.channels.evolution.api-key")).isEqualTo("${EVOLUTION_API_KEY:}");
        assertThat(valueOf(props, "bailey.channels.evolution.base-url")).isEqualTo("${EVOLUTION_BASE_URL:}");
    }

    @Test
    void whatsAppCloudChannelIsDisabledByDefault() throws IOException {
        Map<String, Object> props = loadProperties();

        assertThat(valueOf(props, "bailey.channels.whatsapp-cloud.enabled")).isEqualTo("${WHATSAPP_ENABLED:false}");
    }

    @Test
    void evolutionChannelIsDisabledByDefault() throws IOException {
        Map<String, Object> props = loadProperties();

        assertThat(valueOf(props, "bailey.channels.evolution.enabled")).isEqualTo("${EVOLUTION_ENABLED:false}");
    }

    @Test
    void datasourceUrlAndUsernameAreConfigurableByEnvVarWithLocalDevDefaults() throws IOException {
        Map<String, Object> props = loadProperties();

        assertThat(valueOf(props, "spring.datasource.url")).isEqualTo("${DB_URL:jdbc:postgresql://localhost:5432/bailey}");
        assertThat(valueOf(props, "spring.datasource.username")).isEqualTo("${DB_USERNAME:bailey}");
    }

    private static String valueOf(Map<String, Object> props, String key) {
        Object value = props.get(key);
        return value == null ? null : value.toString();
    }

    @Test
    void excludesUnusedOpenAiFeaturesAndTheJobSchedulerAutoconfig() throws IOException {
        Map<String, Object> props = loadProperties();
        List<String> excluded = excludedAutoconfigurations(props);

        assertThat(excluded).contains(
                "org.springframework.ai.model.openai.autoconfigure.OpenAiAudioSpeechAutoConfiguration",
                "org.springframework.ai.model.openai.autoconfigure.OpenAiImageAutoConfiguration",
                "org.springframework.ai.model.openai.autoconfigure.OpenAiModerationAutoConfiguration",
                "com.github.kagkarlsson.scheduler.boot.autoconfigure.DbSchedulerAutoConfiguration");
    }

    @Test
    void keepsAnthropicChatAndPgVectorAndOpenAiAudioTranscriptionAndChatAutoconfigurationsEnabled() throws IOException {
        Map<String, Object> props = loadProperties();
        List<String> excluded = excludedAutoconfigurations(props);

        // AnthropicChat/PgVector: usados desde M1. OpenAiAudioTranscription:
        // usado desde feature/adapter-stt-openai (SpeechToTextPort) -
        // composto de verdade em feature/channel-webhook-endpoint.
        // OpenAiChat: fallback do LlmPort desde feature/adapter-llm-fallback (M4) -
        // ver AiConfiguration#llmPort.
        assertThat(excluded).doesNotContain(
                "org.springframework.ai.model.anthropic.autoconfigure.AnthropicChatAutoConfiguration",
                "org.springframework.ai.model.openai.autoconfigure.OpenAiChatAutoConfiguration",
                "org.springframework.ai.model.openai.autoconfigure.OpenAiEmbeddingAutoConfiguration",
                "org.springframework.ai.model.openai.autoconfigure.OpenAiAudioTranscriptionAutoConfiguration",
                "org.springframework.ai.vectorstore.pgvector.autoconfigure.PgVectorStoreAutoConfiguration");
    }

    @Test
    void disablesPgVectorAutoSchemaInitialization() throws IOException {
        Map<String, Object> props = loadProperties();

        assertThat(String.valueOf(props.get("spring.ai.vectorstore.pgvector.initialize-schema"))).isEqualTo("false");
    }
}
