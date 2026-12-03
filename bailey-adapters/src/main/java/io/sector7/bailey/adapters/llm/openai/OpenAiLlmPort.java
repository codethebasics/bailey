package io.sector7.bailey.adapters.llm.openai;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.HandoffReason;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.port.LlmMessage;
import io.sector7.bailey.core.port.LlmPort;
import io.sector7.bailey.core.port.LlmRequest;
import io.sector7.bailey.core.port.LlmResponse;
import io.sector7.bailey.core.port.ToolCallRequest;
import io.sector7.bailey.core.port.ToolPort;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * LlmPort via OpenAI (Spring AI 2.0) - provedor de fallback
 * (feature/adapter-llm-fallback, M4; AGENTS.md roadmap, ARCHITECTURE.md
 * seção 8: "segundo provedor de LLM com fallback configurável").
 *
 * <p>Mesmo contrato e mesmas decisões de {@code AnthropicLlmPort} (provedor
 * principal): saída estruturada em vez de tool-calling nativo, schema
 * JSON duplicado em vez de compartilhado (cada adapter é responsável
 * pelas próprias particularidades de protocolo - mesmo motivo que mantém
 * {@code StubChatModel} duplicado por pacote nos testes deste projeto, não
 * uma heurística nova). {@code strict(false)} no {@code ResponseFormat}:
 * o modo estrito da OpenAI exige que todo campo apareça em "required"
 * (sem campos opcionais) - incompatível com {@code handoff}/{@code tool_calls}
 * opcionais deste schema; não vale a pena reforçar essa garantia extra só
 * para o provedor de fallback.
 */
public final class OpenAiLlmPort implements LlmPort {

    // mesmo schema do AnthropicLlmPort, por ora identico - texto puro de JSON
    // Schema, sem nada especifico de nenhum dos dois provedores.
    private static final String OUTPUT_SCHEMA = """
            {
              "type": "object",
              "properties": {
                "messages": {
                  "type": "array",
                  "items": {
                    "type": "object",
                    "properties": { "text": { "type": "string" } },
                    "required": ["text"],
                    "additionalProperties": false
                  }
                },
                "confidence": { "type": "number" },
                "handoff": {
                  "type": ["object", "null"],
                  "properties": {
                    "reason": {
                      "type": "string",
                      "enum": ["USER_REQUEST", "KB_MISS", "SENTIMENT", "POLICY", "TOOL_REQUESTED"]
                    },
                    "summary": { "type": "string" },
                    "department": { "type": ["string", "null"] }
                  },
                  "required": ["reason", "summary"],
                  "additionalProperties": false
                },
                "tool_calls": {
                  "type": "array",
                  "items": {
                    "type": "object",
                    "properties": {
                      "tool_name": { "type": "string" },
                      "input": { "type": "string" }
                    },
                    "required": ["tool_name", "input"],
                    "additionalProperties": false
                  }
                }
              },
              "required": ["messages", "confidence"],
              "additionalProperties": false
            }
            """;

    private final ChatModel chatModel;
    private final ObjectMapper objectMapper;

    public OpenAiLlmPort(ChatModel chatModel, ObjectMapper objectMapper) {
        this.chatModel = Objects.requireNonNull(chatModel, "chatModel");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    @Override
    public LlmResponse generate(LlmRequest request) {
        Objects.requireNonNull(request, "request");

        List<Message> messages = new ArrayList<>();
        messages.add(new SystemMessage(buildSystemPrompt(request.systemPrompt(), request.tools())));
        for (LlmMessage message : request.messages()) {
            messages.add(toSpringAiMessage(message));
        }

        OpenAiChatModel.ResponseFormat responseFormat = OpenAiChatModel.ResponseFormat.builder()
                .type(OpenAiChatModel.ResponseFormat.Type.JSON_SCHEMA)
                .jsonSchema(OUTPUT_SCHEMA)
                .strict(false)
                .build();
        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .responseFormat(responseFormat)
                .build();

        ChatResponse response = chatModel.call(new Prompt(messages, options));
        String json = response.getResult().getOutput().getText();
        return decode(json);
    }

    private static String buildSystemPrompt(String persona, List<ToolPort> tools) {
        if (tools.isEmpty()) {
            return persona;
        }
        StringBuilder sb = new StringBuilder(persona);
        sb.append("\n\nFerramentas disponiveis - preencha tool_calls na saida estruturada para usar uma; "
                + "\"input\" deve ser uma string JSON valida contra o schema de entrada da ferramenta:\n");
        for (ToolPort tool : tools) {
            sb.append("- ").append(tool.name()).append(": ").append(tool.description())
                    .append(" | schema de entrada: ").append(tool.inputJsonSchema()).append('\n');
        }
        return sb.toString();
    }

    private static Message toSpringAiMessage(LlmMessage message) {
        return switch (message.role()) {
            case USER -> new UserMessage(message.content());
            case ASSISTANT -> new AssistantMessage(message.content());
            case SYSTEM -> new UserMessage("[instrucao do sistema] " + message.content());
            case TOOL -> new UserMessage("[resultado da ferramenta] " + message.content());
        };
    }

    @SuppressWarnings("unchecked")
    private LlmResponse decode(String json) {
        try {
            Map<String, Object> root = objectMapper.readValue(json, Map.class);

            List<ReplyPart> messages = ((List<Map<String, Object>>) root.get("messages")).stream()
                    .map(m -> (ReplyPart) new ReplyPart.Text((String) m.get("text")))
                    .toList();
            double confidence = ((Number) root.get("confidence")).doubleValue();
            Map<String, Object> handoffMap = (Map<String, Object>) root.get("handoff");
            HandoffDecision handoff = handoffMap == null ? null : new HandoffDecision(
                    HandoffReason.valueOf((String) handoffMap.get("reason")),
                    (String) handoffMap.get("summary"),
                    (String) handoffMap.get("department"));

            List<Map<String, Object>> toolCallMaps =
                    (List<Map<String, Object>>) root.getOrDefault("tool_calls", List.of());
            List<ToolCallRequest> toolCalls = toolCallMaps.stream()
                    .map(m -> new ToolCallRequest((String) m.get("tool_name"), (String) m.get("input")))
                    .toList();

            return new LlmResponse(messages, toolCalls, confidence, handoff);
        } catch (Exception e) {
            throw new IllegalStateException("Resposta do OpenAI nao bate com o schema esperado: " + json, e);
        }
    }
}
