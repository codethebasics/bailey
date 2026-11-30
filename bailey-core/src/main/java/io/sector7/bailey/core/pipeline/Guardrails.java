package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.ReplyPart;

import java.util.List;
import java.util.Objects;

/**
 * Valida a saida do Agent antes do Dispatcher (ARCHITECTURE.md secao 6.6):
 * tamanho/quantidade de mensagens e, em modo estrito, confianca minima como
 * proxy para "afirmacao factual sem evidencia suficiente". Nao decide o que
 * fazer com uma rejeicao (retry corretivo ou resposta segura + transbordo) -
 * isso e responsabilidade de quem orquestra o pipeline.
 */
public final class Guardrails {

    public GuardrailResult evaluate(AgentResult.Responded response, boolean strictKnowledge, GuardrailLimits limits) {
        Objects.requireNonNull(response, "response");
        Objects.requireNonNull(limits, "limits");

        List<ReplyPart> messages = response.messages();

        if (messages.isEmpty()) {
            return new GuardrailResult.Rejected("resposta vazia");
        }
        if (messages.size() > limits.maxMessages()) {
            return new GuardrailResult.Rejected("excesso de mensagens: " + messages.size());
        }
        for (ReplyPart part : messages) {
            int length = textLengthOf(part);
            if (length > limits.maxMessageLength()) {
                return new GuardrailResult.Rejected("mensagem excede o tamanho maximo (" + length + ")");
            }
        }
        if (strictKnowledge && response.confidence() < limits.minConfidenceWhenStrict()) {
            return new GuardrailResult.Rejected("confianca abaixo do minimo em modo estrito: " + response.confidence());
        }

        return new GuardrailResult.Approved(messages);
    }

    private static int textLengthOf(ReplyPart part) {
        return switch (part) {
            case ReplyPart.Text t -> t.text().length();
            case ReplyPart.Buttons b -> b.text().length();
            case ReplyPart.ListMenu l -> l.text().length();
            case ReplyPart.Template t -> 0;
            case ReplyPart.Media m -> m.caption() == null ? 0 : m.caption().length();
        };
    }
}
