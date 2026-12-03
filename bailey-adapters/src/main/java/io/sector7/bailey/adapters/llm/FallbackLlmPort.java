package io.sector7.bailey.adapters.llm;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.port.AlertPort;
import io.sector7.bailey.core.port.LlmPort;
import io.sector7.bailey.core.port.LlmRequest;
import io.sector7.bailey.core.port.LlmResponse;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;

/**
 * Compõe dois {@link LlmPort} com fallback configurável
 * (ARCHITECTURE.md seção 8, M4): se o provedor principal falhar (erro
 * transiente, HTTP 5xx, timeout, resposta fora do schema esperado),
 * tenta o fallback antes de propagar - só o AiConfiguration decide, por
 * composição, se este decorator entra ou não (sem fallback configurado,
 * o {@code LlmPort} do bot é o provedor principal direto, sem passar por
 * aqui).
 *
 * <p>Agnóstico de provedor de propósito: não sabe se "principal"/"fallback"
 * são Anthropic/OpenAI ou qualquer outra combinação - só orquestra a
 * tentativa, mesmo papel que outros decorators deste projeto desempenham
 * (nenhum tipo específico de provedor entra aqui).
 */
public final class FallbackLlmPort implements LlmPort {

    private static final Logger log = LoggerFactory.getLogger(FallbackLlmPort.class);

    private final LlmPort primary;
    private final LlmPort fallback;
    private final BotId botId;
    private final @Nullable AlertPort alertPort;

    /**
     * @param botId identifica, na mensagem do alerta, qual instância/bot falhou -
     *              {@code LlmRequest} não carrega isso (agnóstico de bot por
     *              desenho); sem essa identificação, centralizar o alerta de
     *              várias instâncias no mesmo canal (M6) não diria qual delas
     *              disparou.
     * @param alertPort {@code @Nullable} - sem AlertPort configurado na instância, o esgotamento dos dois provedores só é logado (ver catch abaixo).
     */
    public FallbackLlmPort(LlmPort primary, LlmPort fallback, BotId botId, @Nullable AlertPort alertPort) {
        this.primary = Objects.requireNonNull(primary, "primary");
        this.fallback = Objects.requireNonNull(fallback, "fallback");
        this.botId = Objects.requireNonNull(botId, "botId");
        this.alertPort = alertPort;
    }

    @Override
    public LlmResponse generate(LlmRequest request) {
        try {
            return primary.generate(request);
        } catch (RuntimeException primaryFailure) {
            log.warn("Provedor principal de LLM falhou, tentando o fallback: {}", primaryFailure.getMessage());
            try {
                return fallback.generate(request);
            } catch (RuntimeException fallbackFailure) {
                if (alertPort != null) {
                    alertPort.alert("LLM indisponível",
                            "Provedor principal e fallback de LLM falharam no bot " + botId.value()
                                    + ". Principal: " + primaryFailure.getMessage()
                                    + " | Fallback: " + fallbackFailure.getMessage());
                }
                throw fallbackFailure;
            }
        }
    }
}
