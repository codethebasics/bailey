package io.sector7.bailey.app.config;

import io.sector7.bailey.core.domain.BusinessHours;
import io.sector7.bailey.core.domain.OffHoursBehavior;
import io.sector7.bailey.core.domain.TimeRange;
import io.sector7.bailey.core.pipeline.BotConfig;
import io.sector7.bailey.core.pipeline.GuardrailLimits;
import io.sector7.bailey.core.port.ToolPort;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Monta o BotConfig do core a partir de BotProperties (M1: um unico bot por instancia). */
@Configuration
@EnableConfigurationProperties(BotProperties.class)
public class BotConfiguration {

    /**
     * Condicional ao Flyway real (mesmo padrão de {@code SchedulerConfiguration},
     * ADR 0002): contextos de teste sem schema migrado (H2,
     * {@code spring.flyway.enabled=false}) não têm a tabela {@code bots} -
     * sem essa condição, {@link BotBootstrap#run} falharia neles.
     */
    @Bean
    @ConditionalOnProperty(prefix = "spring.flyway", name = "enabled", havingValue = "true")
    public BotBootstrap botBootstrap(JdbcClient jdbcClient, BotProperties properties) {
        return new BotBootstrap(jdbcClient, properties);
    }

    @Bean
    public BotConfig botConfig(BotProperties properties, List<ToolPort> botTools) {
        return BotConfig.builder()
                .systemPrompt(properties.systemPrompt())
                .strictKnowledge(properties.knowledge().strict())
                .knowledgeTopK(properties.knowledge().topK())
                .knowledgeMinScore(properties.knowledge().minScore())
                .tools(botTools)
                .maxToolIterations(properties.maxToolIterations())
                // o AnthropicLlmPort usa seu proprio schema fixo (ver feature/adapter-llm-anthropic);
                // este valor fica inerte at ate um adaptador realmente ler outputJsonSchema() do core.
                .outputJsonSchema("{}")
                .guardrailLimits(new GuardrailLimits(
                        properties.guardrails().maxMessages(),
                        properties.guardrails().maxMessageLength(),
                        properties.guardrails().minConfidenceWhenStrict()))
                .businessHours(toBusinessHours(properties.businessHours()))
                .handoffKeywords(properties.handoffKeywords() == null ? Set.of() : Set.copyOf(properties.handoffKeywords()))
                .privacyNotice(properties.privacyNotice())
                .build();
    }

    private static @Nullable BusinessHours toBusinessHours(BotProperties.@Nullable BusinessHours props) {
        if (props == null) {
            return null;
        }
        return new BusinessHours(
                ZoneId.of(props.timezone()),
                toSchedule(props.schedule()),
                OffHoursBehavior.valueOf(props.offHoursBehavior().toUpperCase(Locale.ROOT)),
                props.offHoursNotice());
    }

    private static Map<DayOfWeek, List<TimeRange>> toSchedule(@Nullable Map<String, List<String>> raw) {
        Map<DayOfWeek, List<TimeRange>> schedule = new EnumMap<>(DayOfWeek.class);
        if (raw == null) {
            return schedule;
        }
        raw.forEach((day, ranges) -> schedule.put(
                DayOfWeek.valueOf(day.toUpperCase(Locale.ROOT)),
                ranges.stream().map(BotConfiguration::toTimeRange).toList()));
        return schedule;
    }

    private static TimeRange toTimeRange(String range) {
        String[] parts = range.split("-", 2);
        return new TimeRange(LocalTime.parse(parts[0]), LocalTime.parse(parts[1]));
    }
}
