package io.sector7.bailey.adapters.llm.anthropic;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.core.domain.HandoffReason;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.port.LlmMessage;
import io.sector7.bailey.core.port.LlmRequest;
import io.sector7.bailey.core.port.LlmResponse;
import io.sector7.bailey.core.port.LlmRole;
import io.sector7.bailey.core.port.ToolCallRequest;
import io.sector7.bailey.core.port.ToolContext;
import io.sector7.bailey.core.port.ToolPort;
import io.sector7.bailey.core.port.ToolResult;
import org.junit.jupiter.api.Test;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;

import java.util.Iterator;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AnthropicLlmPortTest {

    private final StubChatModel chatModel = new StubChatModel();
    private final AnthropicLlmPort llmPort = new AnthropicLlmPort(chatModel, new ObjectMapper());

    private LlmRequest request(List<LlmMessage> history, String userMessage) {
        return new LlmRequest("Voce atende a Clinica Sorriso.", history, List.of(), "{}");
    }

    private LlmRequest requestWithTools(List<ToolPort> tools) {
        return new LlmRequest("Voce atende a Clinica Sorriso.", List.of(), tools, "{}");
    }

    private static final class StubToolPort implements ToolPort {
        @Override
        public String name() {
            return "consultar_horarios";
        }

        @Override
        public String description() {
            return "Consulta horarios disponiveis na agenda.";
        }

        @Override
        public String inputJsonSchema() {
            return "{\"type\":\"object\"}";
        }

        @Override
        public ToolResult execute(String inputJson, ToolContext ctx) {
            throw new UnsupportedOperationException();
        }
    }

    @Test
    void sendsTheSystemPromptAndHistoryInOrder() {
        chatModel.willRespondWith("""
                {"messages": [{"text": "ok"}], "confidence": 0.9, "handoff": null}
                """);

        llmPort.generate(request(List.of(
                new LlmMessage(LlmRole.USER, "oi"),
                new LlmMessage(LlmRole.ASSISTANT, "Ola! Como posso ajudar?"),
                new LlmMessage(LlmRole.USER, "Vocês atendem sábado?")
        ), "Vocês atendem sábado?"));

        List<org.springframework.ai.chat.messages.Message> sent = chatModel.lastPrompt().getInstructions();
        assertThat(sent.get(0)).isInstanceOf(SystemMessage.class);
        assertThat(sent.get(0).getText()).isEqualTo("Voce atende a Clinica Sorriso.");
        assertThat(sent.get(1)).isInstanceOf(UserMessage.class);
        assertThat(sent.get(1).getText()).isEqualTo("oi");
        assertThat(sent.get(2)).isInstanceOf(AssistantMessage.class);
        assertThat(sent.get(3)).isInstanceOf(UserMessage.class);
        assertThat(sent.get(3).getText()).isEqualTo("Vocês atendem sábado?");
    }

    @Test
    void parsesATextOnlyResponseWithoutHandoff() {
        chatModel.willRespondWith("""
                {"messages": [{"text": "Atendemos sim!"}], "confidence": 0.95, "handoff": null}
                """);

        LlmResponse response = llmPort.generate(request(List.of(), "Vocês atendem sábado?"));

        assertThat(response.messages()).containsExactly(new ReplyPart.Text("Atendemos sim!"));
        assertThat(response.confidence()).isEqualTo(0.95);
        assertThat(response.handoff()).isNull();
        assertThat(response.toolCalls()).isEmpty();
    }

    @Test
    void parsesMultipleMessagesAndAHandoffDecision() {
        chatModel.willRespondWith("""
                {
                  "messages": [{"text": "Vou te transferir."}, {"text": "Um momento."}],
                  "confidence": 0.4,
                  "handoff": {"reason": "SENTIMENT", "summary": "cliente frustrado", "department": "atendimento"}
                }
                """);

        LlmResponse response = llmPort.generate(request(List.of(), "quero cancelar!!!"));

        assertThat(response.messages()).containsExactly(
                new ReplyPart.Text("Vou te transferir."), new ReplyPart.Text("Um momento."));
        assertThat(response.handoff().reason()).isEqualTo(HandoffReason.SENTIMENT);
        assertThat(response.handoff().department()).isEqualTo("atendimento");
    }

    @Test
    void describesAvailableToolsInTheSystemPrompt() {
        chatModel.willRespondWith("""
                {"messages": [{"text": "ok"}], "confidence": 0.9, "handoff": null}
                """);

        llmPort.generate(requestWithTools(List.of(new StubToolPort())));

        String systemPrompt = chatModel.lastPrompt().getInstructions().get(0).getText();
        assertThat(systemPrompt).contains("consultar_horarios");
        assertThat(systemPrompt).contains("Consulta horarios disponiveis na agenda.");
        assertThat(systemPrompt).contains("{\"type\":\"object\"}");
    }

    @Test
    void parsesToolCallsFromTheStructuredResponse() {
        chatModel.willRespondWith("""
                {
                  "messages": [],
                  "confidence": 0.5,
                  "handoff": null,
                  "tool_calls": [{"tool_name": "consultar_horarios", "input": "{}"}]
                }
                """);

        LlmResponse response = llmPort.generate(requestWithTools(List.of(new StubToolPort())));

        assertThat(response.toolCalls()).containsExactly(new ToolCallRequest("consultar_horarios", "{}"));
    }

    @Test
    void rejectsAResponseThatDoesNotMatchTheExpectedEnvelope() {
        chatModel.willRespondWith("nao e um json valido");

        assertThatThrownBy(() -> llmPort.generate(request(List.of(), "oi")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void theOutputSchemaDeclaresAdditionalPropertiesFalseOnEveryObjectNode() throws Exception {
        // bug real, achado chamando a Anthropic de verdade (-Plive manual): a API rejeita
        // qualquer schema de saida estruturada em que um node "object" nao declare
        // "additionalProperties": false explicitamente - erro so aparece na chamada real,
        // nenhum fake de ChatModel valida o schema enviado.
        chatModel.willRespondWith("""
                {"messages": [{"text": "ok"}], "confidence": 0.9, "handoff": null}
                """);

        llmPort.generate(request(List.of(), "oi"));

        AnthropicChatOptions options = (AnthropicChatOptions) chatModel.lastPrompt().getOptions();
        JsonNode schema = new ObjectMapper().readTree(options.getOutputSchema());
        assertEveryObjectNodeForbidsAdditionalProperties(schema);
    }

    private static void assertEveryObjectNodeForbidsAdditionalProperties(JsonNode node) {
        if (node.isObject() && declaresObjectType(node.path("type"))) {
            assertThat(node.path("additionalProperties").asBoolean(true))
                    .as("node sem additionalProperties:false: %s", node)
                    .isFalse();
        }
        if (node.has("properties")) {
            Iterator<Map.Entry<String, JsonNode>> fields = node.get("properties").fields();
            while (fields.hasNext()) {
                assertEveryObjectNodeForbidsAdditionalProperties(fields.next().getValue());
            }
        }
        if (node.has("items")) {
            assertEveryObjectNodeForbidsAdditionalProperties(node.get("items"));
        }
    }

    private static boolean declaresObjectType(JsonNode typeNode) {
        if (typeNode.isTextual()) {
            return "object".equals(typeNode.asText());
        }
        if (typeNode.isArray()) {
            for (JsonNode value : typeNode) {
                if ("object".equals(value.asText())) {
                    return true;
                }
            }
        }
        return false;
    }
}
