package io.sector7.bailey.adapters.llm.anthropic;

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
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * LlmPort via Anthropic (Spring AI 2.0, backed pelo SDK oficial). Usa o
 * recurso nativo de saida estruturada do Claude (AnthropicChatOptions#outputSchema)
 * em vez de forcar uma "tool" de resposta - mais simples e e exatamente
 * para isso que o recurso existe.
 *
 * <p>Chamada de ferramentas (feature/adapter-llm-tool-calling, M4): tambem
 * nao usa o tool_use nativo do Claude - as ferramentas disponiveis
 * (request.tools()) entram descritas em texto no system prompt (nome,
 * descricao, JSON Schema de entrada), e o LLM devolve um array
 * "tool_calls" dentro do mesmo envelope JSON estruturado, igual a
 * "messages"/"handoff". Mesmo mecanismo ja usado para tudo nesta classe,
 * so que agora cobrindo tools tambem - nao o tool-calling nativo do Claude
 * (que exigiria pareamento tool_use/tool_result que ToolCallRequest/ToolResult
 * nao modelam hoje).
 */
public final class AnthropicLlmPort implements LlmPort {

    // "additionalProperties": false e obrigatorio em todo node "object" - a API da
    // Anthropic rejeita a chamada sem isso (so aparece chamando de verdade, nenhum
    // fake de ChatModel valida o schema enviado - ver AnthropicLlmPortTest).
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

    public AnthropicLlmPort(ChatModel chatModel, ObjectMapper objectMapper) {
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

        AnthropicChatOptions options = AnthropicChatOptions.builder()
                .outputSchema(OUTPUT_SCHEMA)
                .build();

        ChatResponse response = chatModel.call(new Prompt(messages, options));
        String json = response.getResult().getOutput().getText();
        return decode(json);
    }

    /**
     * Claude nao tem um jeito nativo de listar "funcoes disponiveis" fora
     * do tool_use real (nao usado aqui, ver nota da classe) - as
     * ferramentas entram descritas em texto, mesmo tratamento ja dado aos
     * trechos da KB em {@code Agent#buildSystemPrompt} (core): referencia
     * para o modelo decidir, nao instrucao vinda de fora do bot.
     */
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
            // Anthropic so aceita um bloco de sistema por conversa; instrucoes de sistema
            // que aparecem no meio do historico (ex.: retentativa corretiva dos Guardrails)
            // e resultado de ferramenta (sem tool_use nativo ainda, ver nota da classe)
            // entram como mensagem do usuario, marcadas.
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
            throw new IllegalStateException("Resposta do Anthropic nao bate com o schema esperado: " + json, e);
        }
    }
}
