package io.sector7.bailey.app.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring Boot 4 migrou para Jackson 3 (tools.jackson.*); nao existe bean
 * autoconfigurado de com.fasterxml.jackson.databind.ObjectMapper (Jackson
 * 2 classico), que os adapters usam (OutboundReplyJsonCodec,
 * AnthropicLlmPort, PostgresOutboxEventPublisher, HttpChannelAdapter).
 * Jackson 2 ja esta no classpath via com.anthropic:anthropic-java-core
 * (transitivo de spring-ai-anthropic); so falta o bean.
 */
@Configuration
public class JacksonConfiguration {

    @Bean
    public ObjectMapper objectMapper() {
        return new ObjectMapper();
    }
}
