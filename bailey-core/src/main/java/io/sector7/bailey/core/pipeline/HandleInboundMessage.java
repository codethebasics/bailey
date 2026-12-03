package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.ConversationState;
import io.sector7.bailey.core.domain.DomainEvent;
import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.HandoffReason;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.OutboundReply;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.port.ConversationStore;
import io.sector7.bailey.core.port.LlmMessage;
import io.sector7.bailey.core.port.LlmRole;
import io.sector7.bailey.core.port.ToolCallRequest;
import io.sector7.bailey.core.port.ToolContext;
import io.sector7.bailey.core.port.ToolPort;
import io.sector7.bailey.core.port.ToolResult;
import org.jspecify.annotations.Nullable;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Orquestra o pipeline completo (ARCHITECTURE.md secao 6): Ingest -> Policies
 * -> Agent -> Guardrails -> Dispatcher. Retorna vazio quando a politica
 * decide silenciar o bot (ex.: HUMAN_ACTIVE) - nao ha nada para despachar.
 */
public final class HandleInboundMessage {

    private static final String TRANSBORDO_ACK = "Vou te transferir para um atendente, só um momento.";
    private static final String NAO_SEI_MESSAGE = "Não tenho essa informação com certeza. Vou te transferir para um atendente.";
    private static final String SAFE_FALLBACK_MESSAGE = "Desculpa, não consegui te ajudar agora. Vou te transferir para um atendente.";
    private static final String TOOL_DECLINED_MESSAGE = "Tudo bem, não vou seguir com essa ação.";

    private final Ingest ingest;
    private final Policies policies;
    private final Agent agent;
    private final Guardrails guardrails;
    private final Dispatcher dispatcher;
    private final Clock clock;
    private final ConversationStore store;
    private final @Nullable Buffer buffer;
    private final @Nullable Duration debounceWindow;
    private final @Nullable MediaProcessing media;

    public HandleInboundMessage(Ingest ingest, Policies policies, Agent agent, Guardrails guardrails,
                                 Dispatcher dispatcher, Clock clock, ConversationStore store) {
        this(ingest, policies, agent, guardrails, dispatcher, clock, store, null, null, null);
    }

    /**
     * @param buffer         so necessario quando {@code handle(..., true)} e usado (modo
     *                       canal, ARCHITECTURE.md secao 6.2); {@code null} no modo sincrono.
     * @param debounceWindow janela de debounce; {@code null} junto com {@code buffer == null}.
     */
    public HandleInboundMessage(Ingest ingest, Policies policies, Agent agent, Guardrails guardrails,
                                 Dispatcher dispatcher, Clock clock, ConversationStore store,
                                 @Nullable Buffer buffer, @Nullable Duration debounceWindow) {
        this(ingest, policies, agent, guardrails, dispatcher, clock, store, buffer, debounceWindow, null);
    }

    /**
     * @param media so necessario enquanto houver mensagem AUDIO/IMAGE de verdade
     *              (canal WhatsApp); {@code null} enquanto so o canal `http` (so
     *              TEXT) existir - mensagens TEXT passam direto, sem precisar
     *              deste parametro.
     */
    public HandleInboundMessage(Ingest ingest, Policies policies, Agent agent, Guardrails guardrails,
                                 Dispatcher dispatcher, Clock clock, ConversationStore store,
                                 @Nullable Buffer buffer, @Nullable Duration debounceWindow,
                                 @Nullable MediaProcessing media) {
        this.ingest = Objects.requireNonNull(ingest, "ingest");
        this.policies = Objects.requireNonNull(policies, "policies");
        this.agent = Objects.requireNonNull(agent, "agent");
        this.guardrails = Objects.requireNonNull(guardrails, "guardrails");
        this.dispatcher = Objects.requireNonNull(dispatcher, "dispatcher");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.store = Objects.requireNonNull(store, "store");
        this.buffer = buffer;
        this.debounceWindow = debounceWindow;
        this.media = media;
    }

    public Optional<OutboundReply> handle(InboundMessage message, String traceId, BotConfig config) {
        return handle(message, traceId, config, false);
    }

    /**
     * @param bufferingEnabled modo canal (ARCHITECTURE.md secao 6.2): uma decisao
     *                         {@code Continue} das Politicas agenda o debounce em vez de
     *                         chamar o Agente direto. Decisoes deterministicas (bloqueio,
     *                         aviso, transbordo por palavra-chave) despachiam imediatamente
     *                         de qualquer forma - so a chamada ao LLM espera o lote.
     */
    public Optional<OutboundReply> handle(InboundMessage message, String traceId, BotConfig config, boolean bufferingEnabled) {
        return handle(message, traceId, config, bufferingEnabled, null);
    }

    /**
     * @param callbackUrl destino do {@code reply_mode: callback} (feature/channel-brain-callback-mode) -
     *                     so usado se a decisao das Politicas for {@code Continue}
     *                     e {@code bufferingEnabled} for verdadeiro: persistido via
     *                     {@link ConversationStore#savePendingCallbackUrl} para o job
     *                     de debounce (fora do core) entregar depois, porque nada de
     *                     {@code InboundMessage.metadata()} sobrevive a passagem pelo
     *                     buffer. O core nao interpreta o valor - so repassa, mesmo
     *                     tratamento ja dado a {@code bufferingEnabled} (decidido por
     *                     quem chama, nao pelo core).
     */
    public Optional<OutboundReply> handle(
            InboundMessage message, String traceId, BotConfig config, boolean bufferingEnabled, @Nullable String callbackUrl) {
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(traceId, "traceId");
        Objects.requireNonNull(config, "config");

        IngestResult ingestResult = ingest.ingest(message, traceId);
        if (ingestResult instanceof IngestResult.Duplicate duplicate) {
            return Optional.of(duplicate.previousReply());
        }

        IngestResult.Accepted accepted = (IngestResult.Accepted) ingestResult;
        Conversation conversation = accepted.conversation();
        Contact contact = accepted.contact();

        // Resolve audio/imagem em texto antes das Politicas (secao 6.3 vem antes da 6.4) -
        // opt-out/transbordo por palavra-chave tem que funcionar em cima do texto
        // transcrito/descrito, nao so em mensagens TEXT. So muda esta copia em memoria -
        // Ingest ja persistiu a mensagem original (com a midia) um passo atras.
        InboundMessage resolvedMessage = media == null ? message : media.resolveText(message);

        PolicyDecision policyDecision = policies.evaluate(
                conversation, resolvedMessage, contact, config.businessHours(), config.handoffKeywords());

        Optional<OutboundReply> result = switch (policyDecision) {
            case PolicyDecision.BlockSilently blocked -> {
                if (isHandoffActive(conversation.state())) {
                    dispatcher.forwardToHandoff(conversation, resolvedMessage);
                }
                yield Optional.empty();
            }
            case PolicyDecision.RespondWithNotice notice -> Optional.of(dispatchReply(
                    resolvedMessage, conversation, List.of(new ReplyPart.Text(notice.notice())), null, List.of()));
            case PolicyDecision.RequestHandoff requestHandoff -> Optional.of(dispatchReply(
                    resolvedMessage, conversation, List.of(new ReplyPart.Text(TRANSBORDO_ACK)),
                    new HandoffDecision(requestHandoff.reason(), requestHandoff.summary(), null), List.of()));
            case PolicyDecision.Continue ignored -> bufferingEnabled
                    ? deferToBuffer(conversation, callbackUrl)
                    : Optional.of(runAgent(resolvedMessage, conversation, config, 0));
            case PolicyDecision.ConfirmToolCall confirm -> Optional.of(
                    executeConfirmedTool(confirm.call(), resolvedMessage, conversation, config));
            case PolicyDecision.DeclineToolCall ignored -> Optional.of(dispatchReply(
                    resolvedMessage, conversation, List.of(new ReplyPart.Text(TOOL_DECLINED_MESSAGE)), null, List.of()));
        };
        return prependPrivacyNoticeIfFirstContact(result, conversation, config);
    }

    /**
     * Aviso de privacidade no primeiro contato (ARCHITECTURE.md seção 16,
     * M5), configurável por bot. {@code countInboundMessages == 1} é o
     * sinal de "esta é a primeira mensagem desta conversa" (a mensagem
     * atual, já persistida pelo {@code Ingest}, é a única) -
     * aproximação de "primeiro contato", não uma garantia por contato
     * entre canais diferentes (se o mesmo contato falar por dois canais,
     * cada conversa nova dispara o aviso uma vez). {@code conversation.version()}
     * não serve pra isso: só muda em transição de estado, não a cada
     * turno. Limitação conhecida: só cobre o caminho síncrono - uma
     * primeira mensagem deferida pro Buffer (resposta vazia aqui) não
     * leva o aviso quando o turno combinado for despachado depois.
     */
    private Optional<OutboundReply> prependPrivacyNoticeIfFirstContact(
            Optional<OutboundReply> result, Conversation conversation, BotConfig config) {
        if (result.isEmpty() || config.privacyNotice() == null || store.countInboundMessages(conversation.id()) != 1) {
            return result;
        }
        OutboundReply reply = result.get();
        List<ReplyPart> messages = new ArrayList<>();
        messages.add(new ReplyPart.Text(config.privacyNotice()));
        messages.addAll(reply.messages());
        return Optional.of(new OutboundReply(reply.conversationId(), messages, reply.handoff(), reply.events()));
    }

    /**
     * Executa de verdade a ferramenta que o usuario confirmou
     * (feature/pipeline-tool-confirmation, M4) e reconsulta o Agente com o
     * resultado na historia - mesmo padrao do loop de auto-execucao
     * (Agent#generate), so que disparado pela confirmacao explicita do
     * usuario em vez de automatico. Decisao imediata, nao represada pelo
     * Buffer: e uma resposta deliberada a um convite especifico, nao a
     * rajada de mensagens picadas que o debounce existe para resolver.
     */
    private OutboundReply executeConfirmedTool(
            ToolCallRequest call, InboundMessage message, Conversation conversation, BotConfig config) {
        ToolPort tool = findTool(config.tools(), call.toolName()).orElseThrow(() -> new IllegalStateException(
                "Ferramenta confirmada \"" + call.toolName() + "\" nao esta mais habilitada para este bot"));
        ToolResult result = tool.execute(call.inputJson(), new ToolContext(message.botId(), conversation.id()));

        AgentRequest request = buildAgentRequest(message, conversation, config, false,
                List.of(new LlmMessage(LlmRole.TOOL, result.outputJson())));
        AgentResult agentResult = agent.generate(request);
        return handleAgentResult(agentResult, message, conversation, config, 0, result.events());
    }

    private static Optional<ToolPort> findTool(List<ToolPort> tools, String name) {
        return tools.stream().filter(tool -> tool.name().equals(name)).findFirst();
    }

    private Optional<OutboundReply> deferToBuffer(Conversation conversation, @Nullable String callbackUrl) {
        if (buffer == null || debounceWindow == null) {
            throw new IllegalStateException(
                    "handle(..., bufferingEnabled=true) exige um Buffer - construa HandleInboundMessage com o construtor que recebe Buffer/Duration");
        }
        buffer.schedule(conversation, clock.instant(), debounceWindow);
        if (callbackUrl != null) {
            store.savePendingCallbackUrl(conversation.id(), callbackUrl);
        }
        return Optional.empty();
    }

    /**
     * Retoma o processamento depois que o job de debounce dispara
     * (feature/adapter-job-scheduler): Ingest/Politicas ja rodaram para
     * cada mensagem do lote quando elas chegaram; so falta Agente ->
     * Guardrails -> Dispatcher para o turno combinado.
     */
    public OutboundReply processBufferedTurn(Conversation conversation, InboundMessage combinedMessage, BotConfig config) {
        Objects.requireNonNull(conversation, "conversation");
        Objects.requireNonNull(combinedMessage, "combinedMessage");
        Objects.requireNonNull(config, "config");
        return runAgent(combinedMessage, conversation, config, 0);
    }

    /**
     * Monta o turno combinado a partir das mensagens pendentes
     * (ConversationStore#findPendingInboundMessages) e chama
     * {@link #processBufferedTurn} - feature/pipeline-buffer-scheduler-real.
     * Resolve midia (AUDIO/IMAGE) de cada mensagem de novo: a mensagem
     * persistida (Ingest) e a original, sem texto resolvido - essa
     * resolucao so existia em memoria na primeira passada por
     * {@link #handle}, nunca foi repersistida.
     */
    public OutboundReply handleBufferedMessages(Conversation conversation, List<InboundMessage> pendingMessages, BotConfig config) {
        Objects.requireNonNull(conversation, "conversation");
        Objects.requireNonNull(pendingMessages, "pendingMessages");
        Objects.requireNonNull(config, "config");
        if (pendingMessages.isEmpty()) {
            throw new IllegalArgumentException("pendingMessages nao pode ser vazio");
        }

        String combinedText = pendingMessages.stream()
                .map(this::resolveText)
                .filter(text -> text != null && !text.isBlank())
                .collect(Collectors.joining("\n"));

        InboundMessage last = pendingMessages.get(pendingMessages.size() - 1);
        InboundMessage combinedMessage = new InboundMessage(last.id(), last.botId(), last.source(), last.contact(),
                last.conversationRef(), MessageType.TEXT, combinedText, null, last.timestamp(), last.metadata());

        return processBufferedTurn(conversation, combinedMessage, config);
    }

    private static boolean isHandoffActive(ConversationState state) {
        return state == ConversationState.HANDOFF_PENDING || state == ConversationState.HUMAN_ACTIVE;
    }

    private @Nullable String resolveText(InboundMessage message) {
        InboundMessage resolved = media == null ? message : media.resolveText(message);
        return resolved.text();
    }

    private OutboundReply runAgent(InboundMessage message, Conversation conversation, BotConfig config, int retryCount) {
        return runAgent(message, conversation, config, retryCount, List.of());
    }

    private OutboundReply runAgent(InboundMessage message, Conversation conversation, BotConfig config,
                                    int retryCount, List<DomainEvent> extraEvents) {
        AgentRequest request = buildAgentRequest(message, conversation, config, retryCount > 0, List.of());
        AgentResult result = agent.generate(request);
        return handleAgentResult(result, message, conversation, config, retryCount, extraEvents);
    }

    /**
     * @param extraEvents eventos reportados por uma ferramenta executada fora do
     *                     loop do {@link Agent} (feature/adapter-http-tool) - hoje
     *                     so acontece em {@link #executeConfirmedTool}, onde a
     *                     ferramenta confirmada roda antes desta chamada, nao
     *                     dentro dela. Repassado adiante numa retentativa de
     *                     guardrails pra nao perder o evento so porque a primeira
     *                     resposta foi rejeitada.
     */
    private OutboundReply handleAgentResult(AgentResult result, InboundMessage message, Conversation conversation,
                                             BotConfig config, int retryCount, List<DomainEvent> extraEvents) {
        if (result instanceof AgentResult.KnowledgeMiss miss) {
            DomainEvent kbMiss = new DomainEvent(UUID.randomUUID(), "kb.miss", clock.instant(),
                    message.botId(), conversation.id(), Map.of("question", miss.question()));
            HandoffDecision handoff = new HandoffDecision(
                    HandoffReason.KB_MISS, "Sem evidencia na base para: " + miss.question(), null);
            List<DomainEvent> events = new ArrayList<>(extraEvents);
            events.add(kbMiss);
            return dispatchReply(message, conversation, List.of(new ReplyPart.Text(NAO_SEI_MESSAGE)), handoff, events);
        }

        AgentResult.Responded responded = (AgentResult.Responded) result;
        if (!responded.pendingConfirmations().isEmpty()) {
            List<ToolCallRequest> pending = responded.pendingConfirmations();
            store.savePendingToolCall(conversation.id(), pending.get(pending.size() - 1));
        }
        GuardrailResult guardrailResult = guardrails.evaluate(responded, config.strictKnowledge(), config.guardrailLimits());

        if (guardrailResult instanceof GuardrailResult.Approved approved) {
            List<DomainEvent> events = new ArrayList<>(extraEvents);
            events.addAll(responded.events());
            return dispatchReply(message, conversation, approved.messages(), responded.handoff(), events);
        }

        GuardrailResult.Rejected rejected = (GuardrailResult.Rejected) guardrailResult;
        if (retryCount == 0) {
            return runAgent(message, conversation, config, retryCount + 1, extraEvents);
        }

        HandoffDecision fallbackHandoff = new HandoffDecision(
                HandoffReason.POLICY, "Guardrails rejeitou a resposta duas vezes: " + rejected.reason(), null);
        return dispatchReply(message, conversation, List.of(new ReplyPart.Text(SAFE_FALLBACK_MESSAGE)), fallbackHandoff, extraEvents);
    }

    private OutboundReply dispatchReply(
            InboundMessage message, Conversation conversation, List<ReplyPart> messages,
            @Nullable HandoffDecision handoff, List<DomainEvent> additionalEvents) {
        return dispatcher.dispatch(DispatchRequest.builder()
                .botId(message.botId())
                .source(message.source())
                .messageId(message.id())
                .conversation(conversation)
                .contact(message.contact())
                .recentMessages(List.of())
                .messages(messages)
                .handoff(handoff)
                .additionalEvents(additionalEvents)
                .build());
    }

    private AgentRequest buildAgentRequest(InboundMessage message, Conversation conversation, BotConfig config,
                                            boolean corrective, List<LlmMessage> extraHistory) {
        List<LlmMessage> history = new ArrayList<>();
        if (corrective) {
            history.add(new LlmMessage(LlmRole.SYSTEM,
                    "A resposta anterior foi rejeitada pelos guardrails. Responda novamente respeitando os "
                            + "limites de tamanho e quantidade de mensagens e, sem evidencia suficiente na base, diga que nao sabe."));
        }
        history.addAll(extraHistory);
        return AgentRequest.builder()
                .botId(message.botId())
                .conversationId(conversation.id())
                .systemPrompt(config.systemPrompt())
                .history(history)
                .userMessage(message.text())
                .strictKnowledge(config.strictKnowledge())
                .knowledgeTopK(config.knowledgeTopK())
                .knowledgeMinScore(config.knowledgeMinScore())
                .tools(config.tools())
                .maxToolIterations(config.maxToolIterations())
                .outputJsonSchema(config.outputJsonSchema())
                .build();
    }
}
