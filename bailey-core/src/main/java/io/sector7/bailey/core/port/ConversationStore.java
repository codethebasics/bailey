package io.sector7.bailey.core.port;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.ContactDataExport;
import io.sector7.bailey.core.domain.ContactId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.OutboundReply;
import io.sector7.bailey.core.domain.SourceRef;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Persistencia de contatos, conversas, mensagens, estado e idempotencia
 * (ARCHITECTURE.md secao 7 e 15).
 */
public interface ConversationStore {

    /** Resultado armazenado para {@code botId + source.kind + messageId}, se a mensagem ja foi processada. */
    Optional<OutboundReply> findIdempotentReply(BotId botId, SourceRef source, String messageId);

    void recordIdempotentReply(BotId botId, SourceRef source, String messageId, OutboundReply reply);

    Contact findOrCreateContact(BotId botId, ContactRef contactRef);

    Optional<Contact> findContactById(ContactId id);

    /** Upsert simples; Contact nao tem versionamento otimista (ao contrario de Conversation). */
    Contact save(Contact contact);

    Conversation findOrCreateConversation(BotId botId, Contact contact, SourceRef source);

    Optional<Conversation> findConversationById(ConversationId id);

    /** Atualiza estado/versao; lanca {@link OptimisticLockException} se {@code conversation.version()} estiver desatualizada. */
    Conversation save(Conversation conversation);

    void appendMessage(ConversationId conversationId, InboundMessage message, String traceId);

    /**
     * Quantas mensagens inbound esta conversa já recebeu, da primeira até
     * agora (não só as pendentes de resposta, ao contrário de
     * {@link #findPendingInboundMessages}) - usado para detectar o
     * primeiro contato (ARCHITECTURE.md seção 16, M5: aviso de
     * privacidade). {@code conversation.version()} não serve pra isso:
     * só muda em transição de estado, não a cada turno - uma conversa
     * pode ficar em {@code version() == 0} por muitos turnos.
     */
    int countInboundMessages(ConversationId conversationId);

    /**
     * Mensagens inbound ainda nao respondidas (desde a ultima chamada a
     * {@link #markOutboundSent}, ou desde o inicio da conversa se nunca
     * houve resposta) - usado pelo handler do job de debounce
     * (feature/pipeline-buffer-scheduler-real) para montar o turno
     * combinado, em ordem cronologica.
     */
    List<InboundMessage> findPendingInboundMessages(ConversationId conversationId);

    /**
     * Marca que uma resposta foi despachada para o contato - corta o que
     * {@link #findPendingInboundMessages} considera pendente a partir
     * daqui. Sem parametro de instante de proposito: comparar um
     * {@code Instant} gerado pela aplicacao com {@code created_at} das
     * mensagens (gerado pelo banco) e arriscado sob qualquer desvio de
     * relogio entre app e banco (confirmado rodando de verdade: um skew
     * de ~19s entre host e container Docker tornava o corte
     * incorreto) - cada implementacao usa sua propria nocao de "agora"
     * de forma consistente com quem grava as mensagens.
     */
    void markOutboundSent(ConversationId conversationId);

    /** De qual canal/conta veio a mensagem que criou esta conversa (feature/pipeline-buffer-scheduler-real: para saber qual ChannelPort usar ao despachar um turno combinado). */
    Optional<SourceRef> findSourceRef(ConversationId conversationId);

    /**
     * Guarda o {@link HandoffTicket} aberto para esta conversa - sobrescreve
     * qualquer ticket anterior (uma conversa so tem um transbordo ativo por
     * vez). Usado por {@link ConversationStore} para {@link #findHandoffTicket}
     * saber pra onde {@code HandoffPort.forwardUserMessage} deve rotear
     * mensagens recebidas durante HANDOFF_PENDING/HUMAN_ACTIVE -
     * feature/pipeline-forward-to-handoff.
     */
    void saveHandoffTicket(ConversationId conversationId, HandoffTicket ticket);

    /** Ticket do transbordo ativo desta conversa, se algum foi aberto. */
    Optional<HandoffTicket> findHandoffTicket(ConversationId conversationId);

    /**
     * Guarda o {@code callback_url} de uma requisicao {@code reply_mode=callback}
     * cujo turno foi deferido pro Buffer/debounce (feature/channel-brain-callback-mode) -
     * mesma lacuna de {@link #findPendingInboundMessages}: nada de
     * {@code InboundMessage.metadata()} sobrevive a passagem pelo buffer, e
     * o job que despacha o turno combinado (fora do core) precisa saber
     * pra onde entregar quando a chamada HTTP original ja terminou ha
     * muito tempo.
     */
    void savePendingCallbackUrl(ConversationId conversationId, String callbackUrl);

    /**
     * Le e limpa o {@code callback_url} pendente desta conversa, se algum
     * foi guardado - leitura unica (quem chama consome, nao sobra pra uma
     * proxima leitura acidental).
     */
    Optional<String> takePendingCallbackUrl(ConversationId conversationId);

    /**
     * Guarda a chamada de ferramenta proposta pelo Agente que exigia
     * confirmacao explicita do usuario (ToolPort#requiresConfirmation,
     * feature/pipeline-tool-confirmation) - sobrescreve qualquer pendente
     * anterior (uma conversa so tem uma confirmacao pendente por vez,
     * mesma simplificacao de {@link #savePendingCallbackUrl}).
     */
    void savePendingToolCall(ConversationId conversationId, ToolCallRequest call);

    /**
     * Le e limpa a chamada de ferramenta pendente de confirmacao desta
     * conversa, se alguma foi guardada - leitura unica: a proxima mensagem
     * do usuario so vale como confirmacao/recusa uma vez, nao fica
     * respondivel indefinidamente.
     */
    Optional<ToolCallRequest> takePendingToolCall(ConversationId conversationId);

    /**
     * Apaga mensagens do bot mais antigas que {@code cutoff}
     * (ARCHITECTURE.md seção 16, M5: "job de retenção que expurga
     * mensagens e mídias vencidas") - devolve quantas foram apagadas.
     * Só mensagens, não conversas/contatos - a conversa continua
     * existindo, só sem o histórico vencido.
     */
    int purgeMessagesOlderThan(BotId botId, Instant cutoff);

    /**
     * Snapshot somente leitura de tudo que o core guarda sobre um
     * contato (ARCHITECTURE.md seção 16, LGPD) - vazio se o contato não
     * existir.
     */
    Optional<ContactDataExport> exportContactData(ContactId contactId);

    /**
     * Apaga o contato e tudo vinculado a ele (conversas, mensagens,
     * handoffs, eventos de outbox, entregas de webhook, tool_calls) -
     * ARCHITECTURE.md seção 16, LGPD. Sem efeito se o contato não existir.
     */
    void deleteContactData(ContactId contactId);
}
