package io.sector7.bailey.app.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.adapters.channel.whatsappcloud.WhatsAppCloudChannelAdapter;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.port.ChannelPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import java.time.Clock;

/**
 * Canal WhatsApp Cloud API real (M2) - so existe quando
 * bailey.channels.whatsapp-cloud.enabled=true (ver WhatsAppCloudProperties
 * para o porque do default false). Sem isso, HttpChannelAdapter
 * (ChannelConfiguration) continua sendo o unico ChannelPort - o app sobe
 * normalmente, so o canal "whatsapp-cloud" nao existe no
 * ChannelWebhookController.
 */
@Configuration
@EnableConfigurationProperties(WhatsAppCloudProperties.class)
public class WhatsAppCloudChannelConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "bailey.channels.whatsapp-cloud", name = "enabled", havingValue = "true")
    public ChannelPort whatsAppCloudChannelPort(
            WhatsAppCloudProperties properties, BotProperties botProperties,
            RestClient restClient, ObjectMapper objectMapper, Clock clock) {
        return new WhatsAppCloudChannelAdapter(
                new BotId(botProperties.id()),
                properties.phoneNumberId(),
                properties.accessToken(),
                properties.appSecret(),
                properties.apiVersion(),
                properties.graphBaseUrl(),
                restClient,
                objectMapper,
                clock);
    }
}
