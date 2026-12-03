package io.sector7.bailey.app.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.adapters.channel.evolution.EvolutionChannelAdapter;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.port.ChannelPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Canal Evolution API real (M2; composição pós-tag m2-whatsapp) - só
 * existe quando bailey.channels.evolution.enabled=true (ver
 * EvolutionProperties para o porquê do default false). O adaptador
 * (EvolutionChannelAdapter) já existia e tinha seu próprio teste de
 * contrato desde feature/adapter-channel-evolution; faltava só esta
 * composição - mesmo padrão de WhatsAppCloudChannelConfiguration, uma
 * instância Evolution por bot.
 */
@Configuration
@EnableConfigurationProperties(EvolutionProperties.class)
public class EvolutionChannelConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "bailey.channels.evolution", name = "enabled", havingValue = "true")
    public ChannelPort evolutionChannelPort(
            EvolutionProperties properties, BotProperties botProperties,
            RestClient restClient, ObjectMapper objectMapper) {
        return new EvolutionChannelAdapter(
                new BotId(botProperties.id()),
                properties.instanceName(),
                properties.apiKey(),
                properties.baseUrl(),
                restClient,
                objectMapper);
    }
}
