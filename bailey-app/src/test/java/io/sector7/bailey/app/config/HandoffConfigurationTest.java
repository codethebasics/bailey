package io.sector7.bailey.app.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.adapters.handoff.logging.LoggingHandoffPort;
import io.sector7.bailey.adapters.handoff.webhook.WebhookHandoffPort;
import io.sector7.bailey.core.port.HandoffPort;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import java.time.Clock;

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
    }
}
