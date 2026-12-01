package io.sector7.bailey.core.pipeline;

import java.util.Objects;

/**
 * Resultado de {@link Buffer#schedule}: job de debounce (re)agendado,
 * nada a despachar agora (ARCHITECTURE.md secao 6.2). Quem decide ligar
 * ou desligar o buffer (modo canal x sincrono) e quem chama
 * {@link HandleInboundMessage} - o modo sincrono simplesmente nao invoca
 * este passo.
 */
public record BufferDecision(String jobId) {

    public BufferDecision {
        Objects.requireNonNull(jobId, "jobId");
    }
}
