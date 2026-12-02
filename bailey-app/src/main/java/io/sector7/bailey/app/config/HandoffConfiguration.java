package io.sector7.bailey.app.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.adapters.handoff.chatwoot.ChatwootHandoffPort;
import io.sector7.bailey.adapters.handoff.logging.LoggingHandoffPort;
import io.sector7.bailey.adapters.handoff.webhook.WebhookHandoffPort;
import io.sector7.bailey.adapters.handoff.whatsappnotify.WhatsAppNotifyHandoffPort;
import io.sector7.bailey.app.channel.ChannelPortRegistry;
import io.sector7.bailey.core.port.ChannelPort;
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
 * instanciado sem antecipar M3. "webhook"/"whatsapp-notify" (M3) entregam
 * de verdade.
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

    /**
     * channelKind (default "whatsapp-cloud") escolhe, dentre os ChannelPort
     * ja compostos pela instancia (ChannelConfiguration/WhatsAppCloudChannelConfiguration/
     * EvolutionChannelConfiguration), qual usar para notificar o atendente -
     * falha no startup se esse canal nao estiver habilitado, mesmo padrao de
     * configuracao obrigatoria do adapter webhook acima.
     */
    @Bean
    @ConditionalOnProperty(prefix = "bailey.handoff", name = "adapter", havingValue = "whatsapp-notify")
    public HandoffPort whatsAppNotifyHandoffPort(HandoffProperties properties, ChannelPortRegistry channelPortRegistry) {
        HandoffProperties.WhatsappNotify config = properties.whatsappNotify();
        if (config == null || config.attendantPhoneNumber() == null) {
            throw new IllegalStateException(
                    "bailey.handoff.adapter=whatsapp-notify exige bailey.handoff.whatsapp-notify.attendant-phone-number");
        }
        ChannelPort channelPort = channelPortRegistry.find(config.channelKind()).orElseThrow(() -> new IllegalStateException(
                "bailey.handoff.whatsapp-notify.channel-kind='" + config.channelKind()
                        + "' nao corresponde a nenhum ChannelPort habilitado"));
        return new WhatsAppNotifyHandoffPort(channelPort, config.attendantPhoneNumber());
    }

    @Bean
    @ConditionalOnProperty(prefix = "bailey.handoff", name = "adapter", havingValue = "chatwoot")
    public HandoffPort chatwootHandoffPort(HandoffProperties properties, RestClient restClient, ObjectMapper objectMapper) {
        HandoffProperties.Chatwoot config = properties.chatwoot();
        if (config == null || config.baseUrl() == null || config.accountId() == null
                || config.apiAccessToken() == null || config.inboxId() == null) {
            throw new IllegalStateException("bailey.handoff.adapter=chatwoot exige bailey.handoff.chatwoot.base-url, "
                    + ".account-id, .api-access-token e .inbox-id");
        }
        return new ChatwootHandoffPort(
                restClient, config.baseUrl(), config.accountId(), config.apiAccessToken(), config.inboxId(), objectMapper);
    }
}
