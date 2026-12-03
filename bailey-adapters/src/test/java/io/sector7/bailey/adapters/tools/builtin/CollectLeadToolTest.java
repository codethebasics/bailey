package io.sector7.bailey.adapters.tools.builtin;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.port.ToolContext;
import io.sector7.bailey.core.port.ToolResult;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class CollectLeadToolTest {

    private static final Instant NOW = Instant.parse("2026-12-03T12:00:00Z");
    private final CollectLeadTool tool = new CollectLeadTool(new ObjectMapper(), Clock.fixed(NOW, ZoneOffset.UTC));
    private final ToolContext ctx = new ToolContext(new BotId("clinica-sorriso"), ConversationId.newId());

    @Test
    void doesNotRequireConfirmation() {
        assertThat(tool.requiresConfirmation()).isFalse();
    }

    @Test
    void executingWithAValidLeadReportsALeadQualifiedEvent() {
        ToolResult result = tool.execute("{\"name\":\"Ana\",\"phone\":\"5561999990000\"}", ctx);

        assertThat(result.success()).isTrue();
        assertThat(result.events()).hasSize(1);
        assertThat(result.events().get(0).type()).isEqualTo("lead.qualified");
        assertThat(result.events().get(0).botId()).isEqualTo(ctx.botId());
        assertThat(result.events().get(0).conversationId()).isEqualTo(ctx.conversationId());
        assertThat(result.events().get(0).occurredAt()).isEqualTo(NOW);
        assertThat(result.events().get(0).payload()).containsEntry("name", "Ana").containsEntry("phone", "5561999990000");
    }

    @Test
    void executingWithInvalidJsonReturnsAFailedResultWithoutAnyEvent() {
        ToolResult result = tool.execute("nao e um json", ctx);

        assertThat(result.success()).isFalse();
        assertThat(result.events()).isEmpty();
    }
}
