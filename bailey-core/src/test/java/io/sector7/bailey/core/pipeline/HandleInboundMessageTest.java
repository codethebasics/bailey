package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.ConversationState;
import io.sector7.bailey.core.domain.HandoffReason;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MediaRef;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.OffHoursBehavior;
import io.sector7.bailey.core.domain.OutboundReply;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.port.KnowledgeChunk;
import io.sector7.bailey.core.port.LlmResponse;
import io.sector7.bailey.core.port.Transcription;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class HandleInboundMessageTest {

    private final InMemoryConversationStore store = new InMemoryConversationStore();
    private final ScriptedLlm llm = new ScriptedLlm();
    private final StaticKnowledgePort knowledge = new StaticKnowledgePort();
    private final InMemoryHandoffPort handoffPort = new InMemoryHandoffPort();
    private final InMemoryEventPublisher events = new InMemoryEventPublisher();
    private final CountingTransactionRunner tx = new CountingTransactionRunner();
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-30T12:00:00Z"), ZoneOffset.UTC);

    private final Ingest ingest = new Ingest(store);
    private final Policies policies = new Policies(store);
    private final Agent agent = new Agent(llm, knowledge);
    private final Guardrails guardrails = new Guardrails();
    private final Dispatcher dispatcher = new Dispatcher(store, handoffPort, events, tx, clock);
    private final InMemoryJobScheduler jobScheduler = new InMemoryJobScheduler();
    private final Buffer buffer = new Buffer(jobScheduler);
    private final StaticSpeechToTextPort speechToText = new StaticSpeechToTextPort();
    private final StaticVisionPort vision = new StaticVisionPort();
    private final MediaProcessing media = new MediaProcessing(speechToText, vision);

    private final HandleInboundMessage handler = new HandleInboundMessage(
            ingest, policies, agent, guardrails, dispatcher, clock, store, buffer, Duration.ofSeconds(6), media);

    private final BotId botId = new BotId("clinica-sorriso");
    private final SourceRef source = new SourceRef("http", null, "n8n-exec-1");
    private final ContactRef contactRef = new ContactRef("5561999990000", null, "Ana");

    private BotConfig.Builder baseConfig() {
        return BotConfig.builder()
                .systemPrompt("Voce atende a Clinica Sorriso.")
                .strictKnowledge(true)
                .knowledgeTopK(5)
                .knowledgeMinScore(0.75)
                .tools(List.of())
                .maxToolIterations(2)
                .outputJsonSchema("{}")
                .guardrailLimits(new GuardrailLimits(3, 200, 0.6))
                .handoffKeywords(Set.of("atendente"));
    }

    private InboundMessage message(String id, String text) {
        return new InboundMessage(id, botId, source, contactRef, null,
                MessageType.TEXT, text, null, Instant.parse("2026-11-30T12:00:00Z"), java.util.Map.of());
    }

    @Test
    void duplicateMessageReturnsThePreviousReplyWithoutTouchingTheRestOfThePipeline() {
        OutboundReply previous = new OutboundReply(
                io.sector7.bailey.core.domain.ConversationId.newId(), List.of(new ReplyPart.Text("ja respondi")), null, List.of());
        store.recordIdempotentReply(botId, source, "msg-1", previous);

        Optional<OutboundReply> result = handler.handle(message("msg-1", "oi"), "trace-1", baseConfig().build());

        assertThat(result).contains(previous);
        assertThat(llm.callCount()).isZero();
        assertThat(tx.invocations()).isZero();
    }

    @Test
    void humanActiveBlocksSilentlyAndReturnsEmpty() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        Conversation pending = store.save(conversation.withState(ConversationState.HANDOFF_PENDING));
        store.save(pending.withState(ConversationState.HUMAN_ACTIVE));

        Optional<OutboundReply> result = handler.handle(message("msg-1", "oi"), "trace-1", baseConfig().build());

        assertThat(result).isEmpty();
        assertThat(llm.callCount()).isZero();
    }

    @Test
    void handoffPendingBlocksSilentlyAndDoesNotCallTheAgent() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        store.save(conversation.withState(ConversationState.HANDOFF_PENDING));

        Optional<OutboundReply> result = handler.handle(message("msg-1", "oi"), "trace-1", baseConfig().build());

        assertThat(result).isEmpty();
        assertThat(llm.callCount()).isZero();
    }

    @Test
    void humanActiveForwardsTheMessageToTheOpenHandoffTicketInsteadOfResponding() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        Conversation pending = store.save(conversation.withState(ConversationState.HANDOFF_PENDING));
        store.save(pending.withState(ConversationState.HUMAN_ACTIVE));
        io.sector7.bailey.core.port.HandoffTicket ticket =
                new io.sector7.bailey.core.port.HandoffTicket("ticket-1", botId, conversation.id(), "vendas");
        store.saveHandoffTicket(conversation.id(), ticket);

        InboundMessage message = message("msg-1", "ainda estou aqui");
        Optional<OutboundReply> result = handler.handle(message, "trace-1", baseConfig().build());

        assertThat(result).isEmpty();
        assertThat(handoffPort.forwardedMessages(ticket)).containsExactly(message);
    }

    @Test
    void handoffPendingWithoutAnOpenTicketDoesNotThrow() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        store.save(conversation.withState(ConversationState.HANDOFF_PENDING));

        Optional<OutboundReply> result = handler.handle(message("msg-1", "oi"), "trace-1", baseConfig().build());

        assertThat(result).isEmpty();
    }

    @Test
    void offHoursNoticeDispatchesCannedMessageWithoutCallingTheAgent() {
        var closedAllDay = new io.sector7.bailey.core.domain.BusinessHours(
                ZoneOffset.UTC, java.util.Map.of(), OffHoursBehavior.ANSWER_AND_NOTIFY, "Voltamos as 8h.");

        Optional<OutboundReply> result = handler.handle(
                message("msg-1", "oi"), "trace-1", baseConfig().businessHours(closedAllDay).build());

        assertThat(result).isPresent();
        assertThat(result.get().messages()).containsExactly(new ReplyPart.Text("Voltamos as 8h."));
        assertThat(result.get().handoff()).isNull();
        assertThat(llm.callCount()).isZero();
    }

    @Test
    void transbordoKeywordDispatchesAcknowledgementWithHandoffWithoutCallingTheAgent() {
        Optional<OutboundReply> result = handler.handle(
                message("msg-1", "quero falar com atendente"), "trace-1", baseConfig().build());

        assertThat(result).isPresent();
        assertThat(result.get().handoff().reason()).isEqualTo(HandoffReason.USER_REQUEST);
        assertThat(llm.callCount()).isZero();
        assertThat(handoffPort.openedTickets()).hasSize(1);
    }

    @Test
    void knowledgeMissDispatchesNaoSeiMessageWithHandoffAndEmitsKbMissEvent() {
        Optional<OutboundReply> result = handler.handle(
                message("msg-1", "Vocês atendem sábado?"), "trace-1", baseConfig().build());

        assertThat(result).isPresent();
        assertThat(result.get().handoff().reason()).isEqualTo(HandoffReason.KB_MISS);
        assertThat(result.get().events()).extracting(e -> e.type()).contains("kb.miss");
        assertThat(llm.callCount()).isZero();
    }

    @Test
    void approvedAgentResponseIsDispatched() {
        knowledge.withChunks(List.of(new KnowledgeChunk("doc-1", "Atendemos sabado das 8h as 12h.", 0.9, java.util.Map.of())));
        llm.willReturn(new LlmResponse(List.of(new ReplyPart.Text("Atendemos sim!")), List.of(), 0.9, null));

        Optional<OutboundReply> result = handler.handle(
                message("msg-1", "Vocês atendem sábado?"), "trace-1", baseConfig().build());

        assertThat(result).isPresent();
        assertThat(result.get().messages()).containsExactly(new ReplyPart.Text("Atendemos sim!"));
        assertThat(result.get().handoff()).isNull();
        assertThat(llm.callCount()).isEqualTo(1);
    }

    @Test
    void guardrailRejectionTriggersOneRetryThenSucceeds() {
        knowledge.withChunks(List.of(new KnowledgeChunk("doc-1", "info", 0.9, java.util.Map.of())));
        llm.willReturn(
                new LlmResponse(List.of(), List.of(), 0.9, null),
                new LlmResponse(List.of(new ReplyPart.Text("Atendemos sim!")), List.of(), 0.9, null));

        Optional<OutboundReply> result = handler.handle(
                message("msg-1", "Vocês atendem sábado?"), "trace-1", baseConfig().build());

        assertThat(result).isPresent();
        assertThat(result.get().messages()).containsExactly(new ReplyPart.Text("Atendemos sim!"));
        assertThat(result.get().handoff()).isNull();
        assertThat(llm.callCount()).isEqualTo(2);
    }

    @Test
    void guardrailRejectionTwiceFallsBackToASafeMessageWithHandoff() {
        knowledge.withChunks(List.of(new KnowledgeChunk("doc-1", "info", 0.9, java.util.Map.of())));
        llm.willReturn(new LlmResponse(List.of(), List.of(), 0.9, null));

        Optional<OutboundReply> result = handler.handle(
                message("msg-1", "Vocês atendem sábado?"), "trace-1", baseConfig().build());

        assertThat(result).isPresent();
        assertThat(result.get().handoff().reason()).isEqualTo(HandoffReason.POLICY);
        assertThat(result.get().messages()).isNotEmpty();
        assertThat(llm.callCount()).isEqualTo(2);
    }

    @Test
    void withBufferingEnabledAContinueDecisionSchedulesADebounceJobInsteadOfCallingTheAgent() {
        Optional<OutboundReply> result = handler.handle(
                message("msg-1", "Vocês atendem sábado?"), "trace-1", baseConfig().build(), true);

        assertThat(result).isEmpty();
        assertThat(llm.callCount()).isZero();
        assertThat(jobScheduler.scheduledJobs()).hasSize(1);
    }

    @Test
    void withBufferingEnabledATransbordoKeywordStillDispatchesImmediately() {
        // decisoes deterministicas das Politicas nao esperam o debounce - so a chamada
        // ao Agente (que precisa do lote completo) e afetada pelo buffer.
        Optional<OutboundReply> result = handler.handle(
                message("msg-1", "quero falar com atendente"), "trace-1", baseConfig().build(), true);

        assertThat(result).isPresent();
        assertThat(result.get().handoff().reason()).isEqualTo(HandoffReason.USER_REQUEST);
        assertThat(jobScheduler.scheduledJobs()).isEmpty();
    }

    @Test
    void withBufferingEnabledHumanActiveStillBlocksSilentlyWithoutSchedulingAnything() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        Conversation pending = store.save(conversation.withState(ConversationState.HANDOFF_PENDING));
        store.save(pending.withState(ConversationState.HUMAN_ACTIVE));

        Optional<OutboundReply> result = handler.handle(
                message("msg-1", "oi"), "trace-1", baseConfig().build(), true);

        assertThat(result).isEmpty();
        assertThat(jobScheduler.scheduledJobs()).isEmpty();
    }

    @Test
    void withBufferingEnabledAndACallbackUrlAContinueDecisionPersistsThePendingCallbackUrl() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);

        Optional<OutboundReply> result = handler.handle(
                message("msg-1", "Vocês atendem sábado?"), "trace-1", baseConfig().build(), true,
                "https://n8n.cliente.com/webhook/bailey-callback");

        assertThat(result).isEmpty();
        assertThat(store.takePendingCallbackUrl(conversation.id())).contains("https://n8n.cliente.com/webhook/bailey-callback");
    }

    @Test
    void withBufferingEnabledATransbordoKeywordWithACallbackUrlStillDispatchesImmediatelyWithoutPersistingAnything() {
        // decisao deterministica (transbordo) despacha na hora, sem passar por
        // deferToBuffer - o unico lugar que persiste o callback_url pendente.
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);

        Optional<OutboundReply> result = handler.handle(
                message("msg-1", "quero falar com atendente"), "trace-1", baseConfig().build(), true,
                "https://n8n.cliente.com/webhook/bailey-callback");

        assertThat(result).isPresent();
        assertThat(store.takePendingCallbackUrl(conversation.id())).isEmpty();
    }

    @Test
    void processBufferedTurnRunsTheAgentDirectlyForAnAlreadyKnownConversation() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        knowledge.withChunks(List.of(new KnowledgeChunk("doc-1", "Atendemos sabado das 8h as 12h.", 0.9, java.util.Map.of())));
        llm.willReturn(new LlmResponse(List.of(new ReplyPart.Text("Atendemos sim!")), List.of(), 0.9, null));

        InboundMessage combined = message("combined-turn-1", "oi\ntudo bem?\nvoces atendem sabado?");
        OutboundReply reply = handler.processBufferedTurn(conversation, combined, baseConfig().build());

        assertThat(reply.messages()).containsExactly(new ReplyPart.Text("Atendemos sim!"));
        assertThat(llm.callCount()).isEqualTo(1);
    }

    @Test
    void handleBufferedMessagesConcatenatesPendingMessagesIntoOneTurn() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        knowledge.withChunks(List.of(new KnowledgeChunk("doc-1", "Atendemos sabado das 8h as 12h.", 0.9, java.util.Map.of())));
        llm.willReturn(new LlmResponse(List.of(new ReplyPart.Text("Atendemos sim!")), List.of(), 0.9, null));

        List<InboundMessage> pending = List.of(message("msg-1", "oi"), message("msg-2", "tudo bem?"));

        OutboundReply reply = handler.handleBufferedMessages(conversation, pending, baseConfig().build());

        assertThat(reply.messages()).containsExactly(new ReplyPart.Text("Atendemos sim!"));
        assertThat(lastUserMessage()).isEqualTo("oi\ntudo bem?");
    }

    @Test
    void handleBufferedMessagesResolvesAudioAndImageMessagesBeforeConcatenating() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);
        knowledge.withChunks(List.of(new KnowledgeChunk("doc-1", "info", 0.9, java.util.Map.of())));
        llm.willReturn(new LlmResponse(List.of(new ReplyPart.Text("Recebido!")), List.of(), 0.9, null));
        speechToText.willReturn(new Transcription("quero agendar", "pt"));
        MediaRef audioRef = new MediaRef(URI.create("https://cdn.example.com/a.ogg"), null, "audio/ogg", 4, null);
        InboundMessage audio = new InboundMessage("msg-audio-1", botId, source, contactRef, null,
                MessageType.AUDIO, null, audioRef, Instant.parse("2026-11-30T12:00:00Z"), java.util.Map.of());

        List<InboundMessage> pending = List.of(message("msg-1", "oi"), audio);

        handler.handleBufferedMessages(conversation, pending, baseConfig().build());

        assertThat(lastUserMessage()).isEqualTo("oi\nquero agendar");
    }

    private String lastUserMessage() {
        List<io.sector7.bailey.core.port.LlmMessage> messages = llm.requests().get(llm.requests().size() - 1).messages();
        return messages.get(messages.size() - 1).content();
    }

    @Test
    void handleBufferedMessagesRejectsAnEmptyList() {
        Contact contact = store.findOrCreateContact(botId, contactRef);
        Conversation conversation = store.findOrCreateConversation(botId, contact, source);

        assertThat(org.assertj.core.api.Assertions.catchThrowable(
                        () -> handler.handleBufferedMessages(conversation, List.of(), baseConfig().build())))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anAudioMessageIsTranscribedBeforePoliciesAndTheAgentSeeTheText() {
        speechToText.willReturn(new Transcription("quero falar com atendente", "pt"));
        MediaRef audioRef = new MediaRef(URI.create("https://cdn.example.com/a.ogg"), null, "audio/ogg", 4, null);
        InboundMessage audio = new InboundMessage("msg-audio-1", botId, source, contactRef, null,
                MessageType.AUDIO, null, audioRef, Instant.parse("2026-11-30T12:00:00Z"), java.util.Map.of());

        Optional<OutboundReply> result = handler.handle(audio, "trace-1", baseConfig().build());

        // a transcricao contem a palavra-chave de transbordo - prova que as Politicas
        // avaliaram o texto transcrito, nao o audio cru (que nao tem texto nenhum).
        assertThat(result).isPresent();
        assertThat(result.get().handoff().reason()).isEqualTo(HandoffReason.USER_REQUEST);
        assertThat(llm.callCount()).isZero();
    }

    @Test
    void anImageMessageIsDescribedBeforeReachingTheAgent() {
        vision.willReturn("Foto de um comprovante de pagamento, sem pergunta clara.");
        knowledge.withChunks(List.of(new KnowledgeChunk("doc-1", "info", 0.9, java.util.Map.of())));
        llm.willReturn(new LlmResponse(List.of(new ReplyPart.Text("Recebido!")), List.of(), 0.9, null));
        MediaRef imageRef = new MediaRef(URI.create("https://cdn.example.com/a.png"), null, "image/png", null, null);
        InboundMessage image = new InboundMessage("msg-image-1", botId, source, contactRef, null,
                MessageType.IMAGE, null, imageRef, Instant.parse("2026-11-30T12:00:00Z"), java.util.Map.of());

        Optional<OutboundReply> result = handler.handle(image, "trace-1", baseConfig().build());

        assertThat(result).isPresent();
        assertThat(result.get().messages()).containsExactly(new ReplyPart.Text("Recebido!"));
        assertThat(llm.callCount()).isEqualTo(1);
    }

    @Test
    void aSensitiveToolProposalIsNotExecutedAndIsPersistedAsAPendingConfirmation() {
        knowledge.withChunks(List.of(new KnowledgeChunk("doc-1", "info", 0.9, java.util.Map.of())));
        StubTool sensitiveTool = new StubTool("cancelar_consulta", true);
        io.sector7.bailey.core.port.ToolCallRequest call =
                new io.sector7.bailey.core.port.ToolCallRequest("cancelar_consulta", "{\"id\":\"42\"}");
        llm.willReturn(new LlmResponse(
                List.of(new ReplyPart.Text("Posso cancelar sua consulta de quarta?")), List.of(call), 0.8, null));

        Optional<OutboundReply> result = handler.handle(
                message("msg-1", "quero cancelar minha consulta"), "trace-1",
                baseConfig().tools(List.of(sensitiveTool)).build());

        assertThat(result).isPresent();
        assertThat(result.get().messages()).containsExactly(new ReplyPart.Text("Posso cancelar sua consulta de quarta?"));
        assertThat(sensitiveTool.executionCount()).isZero();
        Conversation conversation = store.findOrCreateConversation(botId, store.findOrCreateContact(botId, contactRef), source);
        assertThat(store.takePendingToolCall(conversation.id())).contains(call);
    }

    @Test
    void confirmingAPendingToolCallExecutesItAndRunsTheAgentAgainWithTheResult() {
        knowledge.withChunks(List.of(new KnowledgeChunk("doc-1", "info", 0.9, java.util.Map.of())));
        StubTool sensitiveTool = new StubTool("cancelar_consulta", true);
        io.sector7.bailey.core.port.ToolCallRequest call =
                new io.sector7.bailey.core.port.ToolCallRequest("cancelar_consulta", "{\"id\":\"42\"}");
        llm.willReturn(
                new LlmResponse(List.of(new ReplyPart.Text("Posso cancelar sua consulta de quarta?")), List.of(call), 0.8, null),
                new LlmResponse(List.of(new ReplyPart.Text("Pronto, cancelada!")), List.of(), 0.9, null));
        BotConfig config = baseConfig().tools(List.of(sensitiveTool)).build();
        handler.handle(message("msg-1", "quero cancelar minha consulta"), "trace-1", config);

        Optional<OutboundReply> result = handler.handle(message("msg-2", "sim"), "trace-2", config);

        assertThat(result).isPresent();
        assertThat(result.get().messages()).containsExactly(new ReplyPart.Text("Pronto, cancelada!"));
        assertThat(sensitiveTool.executionCount()).isEqualTo(1);
        assertThat(llm.callCount()).isEqualTo(2);
        Conversation conversation = store.findOrCreateConversation(botId, store.findOrCreateContact(botId, contactRef), source);
        assertThat(store.takePendingToolCall(conversation.id())).isEmpty();
    }

    @Test
    void confirmingAPendingToolCallThatReportsAnEventIncludesItInTheOutboundReply() {
        knowledge.withChunks(List.of(new KnowledgeChunk("doc-1", "info", 0.9, java.util.Map.of())));
        io.sector7.bailey.core.domain.DomainEvent leadQualified = new io.sector7.bailey.core.domain.DomainEvent(
                java.util.UUID.randomUUID(), "lead.qualified", Instant.parse("2026-11-30T12:00:00Z"),
                botId, io.sector7.bailey.core.domain.ConversationId.newId(), java.util.Map.of());
        io.sector7.bailey.core.port.ToolCallRequest call =
                new io.sector7.bailey.core.port.ToolCallRequest("collect_lead", "{}");
        StubTool sensitiveTool = new StubTool("collect_lead", true, List.of(leadQualified));
        llm.willReturn(
                new LlmResponse(List.of(new ReplyPart.Text("Posso cadastrar seu contato?")), List.of(call), 0.8, null),
                new LlmResponse(List.of(new ReplyPart.Text("Cadastrado!")), List.of(), 0.9, null));
        BotConfig config = baseConfig().tools(List.of(sensitiveTool)).build();
        handler.handle(message("msg-1", "quero deixar meu contato"), "trace-1", config);

        Optional<OutboundReply> result = handler.handle(message("msg-2", "sim"), "trace-2", config);

        assertThat(result).isPresent();
        assertThat(result.get().events()).contains(leadQualified);
    }

    @Test
    void decliningAPendingToolCallDispatchesAFixedMessageWithoutExecutingItOrCallingTheLlmAgain() {
        knowledge.withChunks(List.of(new KnowledgeChunk("doc-1", "info", 0.9, java.util.Map.of())));
        StubTool sensitiveTool = new StubTool("cancelar_consulta", true);
        io.sector7.bailey.core.port.ToolCallRequest call =
                new io.sector7.bailey.core.port.ToolCallRequest("cancelar_consulta", "{\"id\":\"42\"}");
        llm.willReturn(new LlmResponse(
                List.of(new ReplyPart.Text("Posso cancelar sua consulta de quarta?")), List.of(call), 0.8, null));
        BotConfig config = baseConfig().tools(List.of(sensitiveTool)).build();
        handler.handle(message("msg-1", "quero cancelar minha consulta"), "trace-1", config);

        Optional<OutboundReply> result = handler.handle(message("msg-2", "não, deixa"), "trace-2", config);

        assertThat(result).isPresent();
        assertThat(sensitiveTool.executionCount()).isZero();
        assertThat(llm.callCount()).isEqualTo(1);
        Conversation conversation = store.findOrCreateConversation(botId, store.findOrCreateContact(botId, contactRef), source);
        assertThat(store.takePendingToolCall(conversation.id())).isEmpty();
    }

    @Test
    void prependsThePrivacyNoticeOnTheFirstMessageOfANewConversationWhenConfigured() {
        knowledge.withChunks(List.of(new KnowledgeChunk("doc-1", "info", 0.9, java.util.Map.of())));
        llm.willReturn(new LlmResponse(List.of(new ReplyPart.Text("Oi! Tudo sim.")), List.of(), 0.9, null));
        BotConfig config = baseConfig().privacyNotice("Tratamos seus dados conforme a LGPD.").build();

        Optional<OutboundReply> result = handler.handle(message("msg-1", "oi"), "trace-1", config);

        assertThat(result).isPresent();
        assertThat(result.get().messages()).containsExactly(
                new ReplyPart.Text("Tratamos seus dados conforme a LGPD."),
                new ReplyPart.Text("Oi! Tudo sim."));
    }

    @Test
    void doesNotRepeatThePrivacyNoticeOnASecondMessageOfTheSameConversation() {
        knowledge.withChunks(List.of(new KnowledgeChunk("doc-1", "info", 0.9, java.util.Map.of())));
        llm.willReturn(
                new LlmResponse(List.of(new ReplyPart.Text("Oi! Tudo sim.")), List.of(), 0.9, null),
                new LlmResponse(List.of(new ReplyPart.Text("De novo, oi!")), List.of(), 0.9, null));
        BotConfig config = baseConfig().privacyNotice("Tratamos seus dados conforme a LGPD.").build();
        handler.handle(message("msg-1", "oi"), "trace-1", config);

        Optional<OutboundReply> result = handler.handle(message("msg-2", "oi de novo"), "trace-2", config);

        assertThat(result).isPresent();
        assertThat(result.get().messages()).containsExactly(new ReplyPart.Text("De novo, oi!"));
    }
}
