package io.sector7.bailey.app.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.adapters.handoff.chatwoot.ChatwootHandoffPort;
import io.sector7.bailey.adapters.handoff.logging.LoggingHandoffPort;
import io.sector7.bailey.adapters.handoff.webhook.WebhookHandoffPort;
import io.sector7.bailey.adapters.handoff.whatsappnotify.WhatsAppNotifyHandoffPort;
import io.sector7.bailey.app.channel.ChannelPortRegistry;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.port.ChannelCapabilities;
import io.sector7.bailey.core.port.ChannelPort;
import io.sector7.bailey.core.port.HandoffPort;
import io.sector7.bailey.core.port.RawRequest;
import io.sector7.bailey.core.port.SendContext;
import io.sector7.bailey.core.port.SendResult;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HandoffConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(HandoffConfiguration.class, SupportBeans.class);

    @Test
    void defaultsToLoggingHandoffPortWhenNoAdapterIsConfigured() {
        contextRunner.run(context -> {
            assertThat(context).hasSingleBean(HandoffPort.class);
            assertThat(context.getBean(HandoffPort.class)).isInstanceOf(LoggingHandoffPort.class);
        });
    }

    @Test
    void explicitlySelectingLoggingStillUsesLoggingHandoffPort() {
        contextRunner.withPropertyValues("bailey.handoff.adapter=logging").run(context -> {
            assertThat(context).hasSingleBean(HandoffPort.class);
            assertThat(context.getBean(HandoffPort.class)).isInstanceOf(LoggingHandoffPort.class);
        });
    }

    @Test
    void selectingWebhookCreatesARealWebhookHandoffPort() {
        contextRunner
                .withPropertyValues(
                        "bailey.handoff.adapter=webhook",
                        "bailey.handoff.webhook.url=https://crm.cliente.com/handoffs",
                        "bailey.handoff.webhook.secret=segredo-123")
                .run(context -> {
                    assertThat(context).hasSingleBean(HandoffPort.class);
                    assertThat(context.getBean(HandoffPort.class)).isInstanceOf(WebhookHandoffPort.class);
                });
    }

    @Test
    void selectingWebhookWithoutUrlOrSecretFailsToStart() {
        contextRunner.withPropertyValues("bailey.handoff.adapter=webhook")
                .run(context -> assertThatThrownBy(() -> context.getBean(HandoffPort.class))
                        .hasRootCauseInstanceOf(IllegalStateException.class));
    }

    @Test
    void selectingWhatsappNotifyCreatesARealWhatsAppNotifyHandoffPort() {
        contextRunner
                .withPropertyValues(
                        "bailey.handoff.adapter=whatsapp-notify",
                        "bailey.handoff.whatsapp-notify.attendant-phone-number=5561988887777")
                .run(context -> {
                    assertThat(context).hasSingleBean(HandoffPort.class);
                    assertThat(context.getBean(HandoffPort.class)).isInstanceOf(WhatsAppNotifyHandoffPort.class);
                });
    }

    @Test
    void selectingWhatsappNotifyWithoutAttendantPhoneNumberFailsToStart() {
        contextRunner.withPropertyValues("bailey.handoff.adapter=whatsapp-notify")
                .run(context -> assertThatThrownBy(() -> context.getBean(HandoffPort.class))
                        .hasRootCauseInstanceOf(IllegalStateException.class));
    }

    @Test
    void selectingWhatsappNotifyWithAnUnknownChannelKindFailsToStart() {
        contextRunner
                .withPropertyValues(
                        "bailey.handoff.adapter=whatsapp-notify",
                        "bailey.handoff.whatsapp-notify.attendant-phone-number=5561988887777",
                        "bailey.handoff.whatsapp-notify.channel-kind=evolution")
                .run(context -> assertThatThrownBy(() -> context.getBean(HandoffPort.class))
                        .hasRootCauseInstanceOf(IllegalStateException.class));
    }

    @Test
    void selectingChatwootCreatesARealChatwootHandoffPort() {
        contextRunner
                .withPropertyValues(
                        "bailey.handoff.adapter=chatwoot",
                        "bailey.handoff.chatwoot.base-url=https://app.chatwoot.cliente.com",
                        "bailey.handoff.chatwoot.account-id=7",
                        "bailey.handoff.chatwoot.api-access-token=tok-123",
                        "bailey.handoff.chatwoot.inbox-id=42")
                .run(context -> {
                    assertThat(context).hasSingleBean(HandoffPort.class);
                    assertThat(context.getBean(HandoffPort.class)).isInstanceOf(ChatwootHandoffPort.class);
                });
    }

    @Test
    void selectingChatwootWithoutFullConfigFailsToStart() {
        contextRunner
                .withPropertyValues(
                        "bailey.handoff.adapter=chatwoot",
                        "bailey.handoff.chatwoot.base-url=https://app.chatwoot.cliente.com")
                .run(context -> assertThatThrownBy(() -> context.getBean(HandoffPort.class))
                        .hasRootCauseInstanceOf(IllegalStateException.class));
    }

    @Configuration
    static class SupportBeans {

        @Bean
        RestClient restClient() {
            return RestClient.create();
        }

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }

        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }

        @Bean
        ChannelPort stubWhatsAppCloudChannelPort() {
            return new StubChannelPort();
        }

        @Bean
        ChannelPortRegistry channelPortRegistry(List<ChannelPort> channelPorts) {
            return new ChannelPortRegistry(channelPorts);
        }
    }

    private static final class StubChannelPort implements ChannelPort {

        @Override
        public String kind() {
            return "whatsapp-cloud";
        }

        @Override
        public List<InboundMessage> parseWebhook(RawRequest request) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean verifyWebhook(RawRequest request) {
            throw new UnsupportedOperationException();
        }

        @Override
        public SendResult send(ContactRef to, List<ReplyPart> parts, SendContext ctx) {
            return new SendResult(true, "wamid.1", null);
        }

        @Override
        public ChannelCapabilities capabilities() {
            return new ChannelCapabilities(false, false, true);
        }
    }
}
