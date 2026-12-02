package io.sector7.bailey.app.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.adapters.handoff.logging.LoggingHandoffPort;
import io.sector7.bailey.adapters.handoff.webhook.WebhookHandoffPort;
import io.sector7.bailey.core.port.HandoffPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import java.time.Clock;

/**
 * Seleciona o HandoffPort real da instancia via bailey.handoff.adapter
 * (M1: um bot por instancia, mesmo padrao de selecao unico-bean do
 * WhatsAppCloudChannelConfiguration). "logging" (default) so loga, sem
 * entrega real - existe desde M1 so para o Dispatcher conseguir ser
 * instanciado sem antecipar M3. "webhook" (M3) entrega de verdade via
 * WebhookHandoffPort.
 */
@Configuration
@EnableConfigurationProperties(HandoffProperties.class)
public class HandoffConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "bailey.handoff", name = "adapter", havingValue = "logging", matchIfMissing = true)
    public HandoffPort loggingHandoffPort() {
        return new LoggingHandoffPort();
    }

    @Bean
    @ConditionalOnProperty(prefix = "bailey.handoff", name = "adapter", havingValue = "webhook")
    public HandoffPort webhookHandoffPort(HandoffProperties properties, RestClient restClient,
                                           ObjectMapper objectMapper, Clock clock) {
        HandoffProperties.Webhook webhook = properties.webhook();
        if (webhook == null || webhook.url() == null || webhook.secret() == null) {
            throw new IllegalStateException(
                    "bailey.handoff.adapter=webhook exige bailey.handoff.webhook.url e bailey.handoff.webhook.secret");
        }
        return new WebhookHandoffPort(restClient, webhook.url(), webhook.secret(), objectMapper, clock);
    }
}
