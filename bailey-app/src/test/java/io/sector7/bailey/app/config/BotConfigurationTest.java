package io.sector7.bailey.app.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.core.domain.OffHoursBehavior;
import io.sector7.bailey.core.pipeline.BotConfig;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;

import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Prova que BotProperties/BotConfiguration (M1: um unico bot por instancia,
 * via application.yml) montam um BotConfig valido. Carregar bots da tabela
 * `bots` (varios bots, versionado) e M5 - ver IMPLEMENTATION_CHECKLIST.md.
 * ToolsConfiguration/#botTools entra junto - BotConfig#tools() depende dele
 * desde feature/app-bot-tools-config; JdbcClient/RestClient aqui so
 * precisam existir (sem tools configuradas, nunca sao chamados de verdade).
 */
class BotConfigurationTest {

    @Test
    void bindsPropertiesIntoAWorkingBotConfigBean() {
        new ApplicationContextRunner()
                .withUserConfiguration(BotConfiguration.class, ToolsConfiguration.class)
                .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
                .withBean(RestClient.class, () -> mock(RestClient.class))
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .withBean(Clock.class, Clock::systemUTC)
                .withPropertyValues(
                        "bailey.bot.id=clinica-sorriso",
                        "bailey.bot.system-prompt=Voce atende a Clinica Sorriso.",
                        "bailey.bot.knowledge.strict=true",
                        "bailey.bot.knowledge.top-k=5",
                        "bailey.bot.knowledge.min-score=0.75",
                        "bailey.bot.guardrails.max-messages=3",
                        "bailey.bot.guardrails.max-message-length=600",
                        "bailey.bot.guardrails.min-confidence-when-strict=0.6",
                        "bailey.bot.max-tool-iterations=2",
                        "bailey.bot.business-hours.timezone=America/Sao_Paulo",
                        "bailey.bot.business-hours.off-hours-behavior=answer_and_notify",
                        "bailey.bot.business-hours.off-hours-notice=Fora do horario, voltamos as 8h.",
                        "bailey.bot.business-hours.schedule.monday[0]=08:00-18:00",
                        "bailey.bot.business-hours.schedule.saturday[0]=08:00-12:00",
                        "bailey.bot.handoff-keywords[0]=atendente",
                        "bailey.bot.handoff-keywords[1]=humano")
                .run(context -> {
                    assertThat(context).hasSingleBean(BotConfig.class);
                    BotConfig config = context.getBean(BotConfig.class);

                    assertThat(config.systemPrompt()).isEqualTo("Voce atende a Clinica Sorriso.");
                    assertThat(config.strictKnowledge()).isTrue();
                    assertThat(config.knowledgeTopK()).isEqualTo(5);
                    assertThat(config.knowledgeMinScore()).isEqualTo(0.75);
                    assertThat(config.guardrailLimits().maxMessages()).isEqualTo(3);
                    assertThat(config.guardrailLimits().maxMessageLength()).isEqualTo(600);
                    assertThat(config.guardrailLimits().minConfidenceWhenStrict()).isEqualTo(0.6);
                    assertThat(config.maxToolIterations()).isEqualTo(2);
                    assertThat(config.tools()).isEmpty();
                    assertThat(config.handoffKeywords()).containsExactlyInAnyOrder("atendente", "humano");

                    assertThat(config.businessHours()).isNotNull();
                    assertThat(config.businessHours().offHoursBehavior()).isEqualTo(OffHoursBehavior.ANSWER_AND_NOTIFY);
                    assertThat(config.businessHours().offHoursNotice()).isEqualTo("Fora do horario, voltamos as 8h.");
                });
    }

    @Test
    void businessHoursIsNullWhenNotConfigured() {
        new ApplicationContextRunner()
                .withUserConfiguration(BotConfiguration.class, ToolsConfiguration.class)
                .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
                .withBean(RestClient.class, () -> mock(RestClient.class))
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .withBean(Clock.class, Clock::systemUTC)
                .withPropertyValues(
                        "bailey.bot.id=clinica-sorriso",
                        "bailey.bot.system-prompt=oi",
                        "bailey.bot.knowledge.strict=false",
                        "bailey.bot.knowledge.top-k=5",
                        "bailey.bot.knowledge.min-score=0.75",
                        "bailey.bot.guardrails.max-messages=3",
                        "bailey.bot.guardrails.max-message-length=600",
                        "bailey.bot.guardrails.min-confidence-when-strict=0.6",
                        "bailey.bot.max-tool-iterations=2")
                .run(context -> {
                    BotConfig config = context.getBean(BotConfig.class);
                    assertThat(config.businessHours()).isNull();
                    assertThat(config.handoffKeywords()).isEmpty();
                });
    }

    @Test
    void loadsNativeAndHttpToolsFromProperties() {
        new ApplicationContextRunner()
                .withUserConfiguration(BotConfiguration.class, ToolsConfiguration.class)
                .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
                .withBean(RestClient.class, RestClient::create)
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .withBean(Clock.class, Clock::systemUTC)
                .withPropertyValues(
                        "bailey.bot.id=clinica-sorriso",
                        "bailey.bot.system-prompt=oi",
                        "bailey.bot.knowledge.strict=false",
                        "bailey.bot.knowledge.top-k=5",
                        "bailey.bot.knowledge.min-score=0.75",
                        "bailey.bot.guardrails.max-messages=3",
                        "bailey.bot.guardrails.max-message-length=600",
                        "bailey.bot.guardrails.min-confidence-when-strict=0.6",
                        "bailey.bot.max-tool-iterations=2",
                        "bailey.bot.tools.native-tools[0]=collect_lead",
                        "bailey.bot.tools.http[0].name=consultar_horarios",
                        "bailey.bot.tools.http[0].description=Consulta horarios disponiveis.",
                        "bailey.bot.tools.http[0].input-schema={\"type\":\"object\"}",
                        "bailey.bot.tools.http[0].url=https://n8n.cliente.com/webhook/horarios",
                        "bailey.bot.tools.http[0].method=POST",
                        "bailey.bot.tools.http[0].requires-confirmation=false")
                .run(context -> {
                    BotConfig config = context.getBean(BotConfig.class);

                    assertThat(config.tools()).hasSize(2);
                    assertThat(config.tools().stream().map(io.sector7.bailey.core.port.ToolPort::name))
                            .containsExactlyInAnyOrder("collect_lead", "consultar_horarios");
                });
    }

    @Test
    void unknownNativeToolNameFailsFast() {
        new ApplicationContextRunner()
                .withUserConfiguration(BotConfiguration.class, ToolsConfiguration.class)
                .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
                .withBean(RestClient.class, RestClient::create)
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .withBean(Clock.class, Clock::systemUTC)
                .withPropertyValues(
                        "bailey.bot.id=clinica-sorriso",
                        "bailey.bot.system-prompt=oi",
                        "bailey.bot.knowledge.strict=false",
                        "bailey.bot.knowledge.top-k=5",
                        "bailey.bot.knowledge.min-score=0.75",
                        "bailey.bot.guardrails.max-messages=3",
                        "bailey.bot.guardrails.max-message-length=600",
                        "bailey.bot.guardrails.min-confidence-when-strict=0.6",
                        "bailey.bot.max-tool-iterations=2",
                        "bailey.bot.tools.native-tools[0]=ferramenta_que_nao_existe")
                .run(context -> assertThat(context).hasFailed());
    }
}
