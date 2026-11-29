package io.sector7.bailey.core.port;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ToolPortTest {

    @Test
    void requiresConfirmationDefaultsToFalse() {
        ToolPort tool = new ToolPort() {
            @Override
            public String name() {
                return "collect_lead";
            }

            @Override
            public String description() {
                return "Coleta dados de lead";
            }

            @Override
            public String inputJsonSchema() {
                return "{}";
            }

            @Override
            public ToolResult execute(String inputJson, ToolContext ctx) {
                return new ToolResult(true, "{}", null);
            }
        };

        assertThat(tool.requiresConfirmation()).isFalse();
    }

    @Test
    void sensitiveToolsCanOverrideConfirmationRequirement() {
        ToolPort tool = new ToolPort() {
            @Override
            public String name() {
                return "schedule_followup";
            }

            @Override
            public String description() {
                return "Agenda um compromisso";
            }

            @Override
            public String inputJsonSchema() {
                return "{}";
            }

            @Override
            public boolean requiresConfirmation() {
                return true;
            }

            @Override
            public ToolResult execute(String inputJson, ToolContext ctx) {
                return new ToolResult(true, "{}", null);
            }
        };

        assertThat(tool.requiresConfirmation()).isTrue();
    }
}
