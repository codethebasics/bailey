package io.sector7.bailey.app.scheduler;

import io.sector7.bailey.app.channel.ChannelPortRegistry;
import io.sector7.bailey.app.web.CallbackNotifier;
import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.OutboundReply;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.pipeline.BotConfig;
import io.sector7.bailey.core.pipeline.HandleInboundMessage;
import io.sector7.bailey.core.port.ChannelPort;
import io.sector7.bailey.core.port.ConversationStore;
import io.sector7.bailey.core.port.SendContext;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Handler do job {@code process_buffered_turn} (ARCHITECTURE.md secao 6.2,
 * feature/pipeline-buffer-scheduler-real): dispara quando o debounce
 * expira (Buffer.schedule, ja agendado via JobScheduler desde
 * feature/pipeline-buffer). Le as mensagens pendentes, monta o turno
 * combinado e despacha a resposta pelo canal de origem.
 *
 * <p>Classe pura em termos de I/O direto (sem conhecer db-scheduler) -
 * quem a liga ao {@code Scheduler} real e a composicao
 * (SchedulerConfiguration). Testavel com fakes de ConversationStore/
 * ChannelPort, sem precisar de um Scheduler de verdade.
 *
 * <p>handleInboundMessage e um {@code ObjectProvider} (nao o bean
 * direto) para quebrar um ciclo de dependencia real entre beans:
 * handleInboundMessage precisa do Buffer, que precisa do Scheduler, que
 * precisa deste handler de volta. {@code @Lazy} nao funciona aqui porque
 * {@code HandleInboundMessage} e {@code final} (CGLIB nao consegue gerar
 * uma subclasse-proxy) - ObjectProvider resolve o bean so no primeiro
 * {@link #handle}, quando o contexto ja esta totalmente inicializado.
 */
public final class ProcessBufferedTurnHandler {

    private final ConversationStore conversationStore;
    private final ObjectProvider<HandleInboundMessage> handleInboundMessage;
    private final BotConfig botConfig;
    private final ChannelPortRegistry channelPorts;
    private final @Nullable CallbackNotifier callbackNotifier;

    /**
     * @param callbackNotifier {@code @Nullable} (mesmo padrao do bean em
     *                         {@code ChannelConfiguration}): so precisa existir se
     *                         alguma conversa de fato tiver um
     *                         {@code pending_callback_url} - o que so acontece se
     *                         reply_mode=callback foi usado, e isso ja exige o
     *                         segredo configurado (sem ele, MessagesController
     *                         nunca chega a persistir um callback_url pendente).
     */
    public ProcessBufferedTurnHandler(ConversationStore conversationStore,
                                       ObjectProvider<HandleInboundMessage> handleInboundMessage,
                                       BotConfig botConfig, ChannelPortRegistry channelPorts,
                                       @Nullable CallbackNotifier callbackNotifier) {
        this.conversationStore = Objects.requireNonNull(conversationStore, "conversationStore");
        this.handleInboundMessage = Objects.requireNonNull(handleInboundMessage, "handleInboundMessage");
        this.botConfig = Objects.requireNonNull(botConfig, "botConfig");
        this.channelPorts = Objects.requireNonNull(channelPorts, "channelPorts");
        this.callbackNotifier = callbackNotifier;
    }

    public void handle(Map<String, Object> payload) {
        Objects.requireNonNull(payload, "payload");
        ConversationId conversationId = new ConversationId(UUID.fromString(String.valueOf(payload.get("conversationId"))));

        Conversation conversation = conversationStore.findConversationById(conversationId)
                .orElseThrow(() -> new IllegalStateException("Conversa nao encontrada: " + conversationId));

        List<InboundMessage> pending = conversationStore.findPendingInboundMessages(conversationId);
        if (pending.isEmpty()) {
            // ja foi respondido por outro caminho (ex.: uma decisao deterministica de Politicas,
            // despachada direto por ChannelWebhookController) antes do job disparar - nada a fazer.
            return;
        }

        OutboundReply reply = handleInboundMessage.getObject().handleBufferedMessages(conversation, pending, botConfig);
        dispatch(conversation, pending, reply);
    }

    private void dispatch(Conversation conversation, List<InboundMessage> pending, OutboundReply reply) {
        Optional<String> pendingCallbackUrl = conversationStore.takePendingCallbackUrl(conversation.id());
        if (pendingCallbackUrl.isPresent()) {
            if (callbackNotifier == null) {
                throw new IllegalStateException("Ha um callback_url pendente para " + conversation.id()
                        + " mas CallbackNotifier nao esta configurado nesta instancia");
            }
            String eventId = pending.get(pending.size() - 1).id();
            callbackNotifier.deliverComputedReply(pendingCallbackUrl.get(), eventId, reply);
            return;
        }

        SourceRef source = conversationStore.findSourceRef(conversation.id())
                .orElseThrow(() -> new IllegalStateException("SourceRef nao encontrado para " + conversation.id()));
        ChannelPort channelPort = channelPorts.find(source.kind())
                .orElseThrow(() -> new IllegalStateException("Nenhum ChannelPort para kind=" + source.kind()));

        Contact contact = conversationStore.findContactById(conversation.contactId())
                .orElseThrow(() -> new IllegalStateException("Contato nao encontrado: " + conversation.contactId()));
        ContactRef contactRef = new ContactRef(contact.externalId(), contact.phone(), contact.name());

        SendContext ctx = new SendContext(
                conversation.botId(), conversation.id(), pending.get(pending.size() - 1).timestamp());
        channelPort.send(contactRef, reply.messages(), ctx);
    }
}
