package io.sector7.bailey.app.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.adapters.tools.AuditingToolPort;
import io.sector7.bailey.adapters.tools.builtin.CollectLeadTool;
import io.sector7.bailey.adapters.tools.http.HttpToolPort;
import io.sector7.bailey.core.port.ToolPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Monta as ferramentas habilitadas para o bot (`BotProperties#tools`,
 * ARCHITECTURE.md seção 14, M4) e as decora com auditoria
 * (`AuditingToolPort`, feature/app-tool-calls-audit) - toda ferramenta
 * composta aqui passa a gravar em `tool_calls`, sem cada `ToolPort`
 * precisar saber disso.
 *
 * <p>Allow-list por bot é consequência direta disto, não um mecanismo
 * novo: `BotConfig#tools()` só contém o que está listado em
 * `bailey.bot.tools` - nenhuma ferramenta composta em outro lugar do
 * contexto Spring chega ao `Agent` sem passar por aqui.
 */
@Configuration
public class ToolsConfiguration {

    @Bean
    public List<ToolPort> botTools(BotProperties properties, JdbcClient jdbcClient, ObjectMapper objectMapper,
                                    RestClient restClient, Clock clock) {
        BotProperties.Tools tools = properties.tools();
        List<ToolPort> result = new ArrayList<>();
        if (tools == null) {
            return List.copyOf(result);
        }

        for (String name : tools.nativeTools() == null ? List.<String>of() : tools.nativeTools()) {
            result.add(audited(nativeTool(name, objectMapper, clock), jdbcClient, clock));
        }
        for (BotProperties.Tools.Http http : tools.http() == null ? List.<BotProperties.Tools.Http>of() : tools.http()) {
            result.add(audited(httpTool(http, restClient), jdbcClient, clock));
        }
        return List.copyOf(result);
    }

    private static ToolPort nativeTool(String name, ObjectMapper objectMapper, Clock clock) {
        return switch (name) {
            case "collect_lead" -> new CollectLeadTool(objectMapper, clock);
            default -> throw new IllegalArgumentException("Ferramenta nativa desconhecida em bailey.bot.tools.native-tools: \"" + name + "\"");
        };
    }

    private static ToolPort httpTool(BotProperties.Tools.Http http, RestClient restClient) {
        Map<String, String> headers = http.headers() == null ? Map.of() : http.headers();
        return new HttpToolPort(http.name(), http.description(), http.inputSchema(), http.url(),
                HttpMethod.valueOf(http.method().toUpperCase(Locale.ROOT)), headers, http.requiresConfirmation(), restClient);
    }

    private static ToolPort audited(ToolPort tool, JdbcClient jdbcClient, Clock clock) {
        return new AuditingToolPort(tool, jdbcClient, clock);
    }
}
