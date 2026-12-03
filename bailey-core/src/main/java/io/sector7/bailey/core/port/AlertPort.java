package io.sector7.bailey.core.port;

/**
 * Notifica um humano sobre falhas recorrentes de infraestrutura (ARCHITECTURE.md
 * seção 17, M5) - ex.: token de um canal expirado, os dois provedores de
 * LLM (principal e fallback) fora do ar. Não é para erros pontuais de uma
 * única mensagem (esses já têm resposta de contingência própria,
 * ARCHITECTURE.md seção 17) - é para quando algo precisa de intervenção
 * humana fora do fluxo normal de uma conversa.
 */
public interface AlertPort {

    void alert(String subject, String message);
}
