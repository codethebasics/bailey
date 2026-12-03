package io.sector7.bailey.app.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.adapters.channel.whatsappcloud.WhatsAppCloudChannelAdapter;
import io.sector7.bailey.core.port.ChannelPort;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;

class WhatsAppCloudChannelConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(WhatsAppCloudChannelConfiguration.class, SupportBeans.class, FakeBotProperties.class);

    @Test
    void bindsAllPropertiesAndDefaultsApiVersion() {
        contextRunner
                .withPropertyValues(
                        "bailey.channels.whatsapp-cloud.enabled=true",
                        "bailey.channels.whatsapp-cloud.access-token=tok-123",
                        "bailey.channels.whatsapp-cloud.phone-number-id=phone-123",
                        "bailey.channels.whatsapp-cloud.app-secret=secret-123",
                        "bailey.channels.whatsapp-cloud.verify-token=verify-123")
                .run(context -> {
                    WhatsAppCloudProperties properties = context.getBean(WhatsAppCloudProperties.class);
                    assertThat(properties.enabled()).isTrue();
                    assertThat(properties.accessToken()).isEqualTo("tok-123");
                    assertThat(properties.phoneNumberId()).isEqualTo("phone-123");
                    assertThat(properties.appSecret()).isEqualTo("secret-123");
                    assertThat(properties.verifyToken()).isEqualTo("verify-123");
                    assertThat(properties.apiVersion()).isEqualTo("v21.0");
                });
    }

    @Test
    void anExplicitApiVersionOverridesTheDefault() {
        contextRunner
                .withPropertyValues(
                        "bailey.channels.whatsapp-cloud.enabled=true",
                        "bailey.channels.whatsapp-cloud.access-token=tok",
                        "bailey.channels.whatsapp-cloud.phone-number-id=phone",
                        "bailey.channels.whatsapp-cloud.app-secret=secret",
                        "bailey.channels.whatsapp-cloud.verify-token=verify",
                        "bailey.channels.whatsapp-cloud.api-version=v99.0")
                .run(context -> assertThat(context.getBean(WhatsAppCloudProperties.class).apiVersion()).isEqualTo("v99.0"));
    }

    @Test
    void noChannelPortBeanWhenDisabled() {
        contextRunner
                .withPropertyValues("bailey.channels.whatsapp-cloud.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(ChannelPort.class));
    }

    @Test
    void noChannelPortBeanWhenTheEnabledFlagIsAbsent() {
        contextRunner.run(context -> assertThat(context).doesNotHaveBean(ChannelPort.class));
    }

    @Test
    void createsARealWhatsAppCloudChannelAdapterWhenEnabled() {
        contextRunner
                .withPropertyValues(
                        "bailey.channels.whatsapp-cloud.enabled=true",
                        "bailey.channels.whatsapp-cloud.access-token=tok",
                        "bailey.channels.whatsapp-cloud.phone-number-id=phone",
                        "bailey.channels.whatsapp-cloud.app-secret=secret",
                        "bailey.channels.whatsapp-cloud.verify-token=verify")
                .run(context -> {
                    assertThat(context).hasSingleBean(ChannelPort.class);
                    ChannelPort channelPort = context.getBean(ChannelPort.class);
                    assertThat(channelPort).isInstanceOf(WhatsAppCloudChannelAdapter.class);
                    assertThat(channelPort.kind()).isEqualTo("whatsapp-cloud");
                });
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

    @Configuration
    static class FakeBotProperties {

        @Bean
        BotProperties botProperties() {
            return new BotProperties("exemplo", "prompt", new BotProperties.Knowledge(true, 5, 0.75),
                    new BotProperties.Guardrails(3, 600, 0.6), 2, null, null, null, null, null);
        }
    }
}
