package io.sector7.bailey.app.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.adapters.channel.evolution.EvolutionChannelAdapter;
import io.sector7.bailey.core.port.ChannelPort;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Compõe o EvolutionChannelAdapter (já existente, testado isoladamente
 * desde feature/adapter-channel-evolution, M2) na instância - mesmo
 * padrão de WhatsAppCloudChannelConfigurationTest. Fecha a lacuna
 * encontrada ao revisar o INTEGRATION_GUIDE.md: o adaptador existia,
 * mas nenhum @Bean/propriedade o ligava.
 */
class EvolutionChannelConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(EvolutionChannelConfiguration.class, SupportBeans.class, FakeBotProperties.class);

    @Test
    void bindsAllProperties() {
        contextRunner
                .withPropertyValues(
                        "bailey.channels.evolution.enabled=true",
                        "bailey.channels.evolution.instance-name=clinica-sorriso",
                        "bailey.channels.evolution.api-key=chave-123",
                        "bailey.channels.evolution.base-url=http://evolution.local:8080")
                .run(context -> {
                    EvolutionProperties properties = context.getBean(EvolutionProperties.class);
                    assertThat(properties.enabled()).isTrue();
                    assertThat(properties.instanceName()).isEqualTo("clinica-sorriso");
                    assertThat(properties.apiKey()).isEqualTo("chave-123");
                    assertThat(properties.baseUrl()).isEqualTo("http://evolution.local:8080");
                });
    }

    @Test
    void noChannelPortBeanWhenDisabled() {
        contextRunner
                .withPropertyValues("bailey.channels.evolution.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(ChannelPort.class));
    }

    @Test
    void noChannelPortBeanWhenTheEnabledFlagIsAbsent() {
        contextRunner.run(context -> assertThat(context).doesNotHaveBean(ChannelPort.class));
    }

    @Test
    void createsARealEvolutionChannelAdapterWhenEnabled() {
        contextRunner
                .withPropertyValues(
                        "bailey.channels.evolution.enabled=true",
                        "bailey.channels.evolution.instance-name=clinica-sorriso",
                        "bailey.channels.evolution.api-key=chave-123",
                        "bailey.channels.evolution.base-url=http://evolution.local:8080")
                .run(context -> {
                    assertThat(context).hasSingleBean(ChannelPort.class);
                    ChannelPort channelPort = context.getBean(ChannelPort.class);
                    assertThat(channelPort).isInstanceOf(EvolutionChannelAdapter.class);
                    assertThat(channelPort.kind()).isEqualTo("evolution");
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
