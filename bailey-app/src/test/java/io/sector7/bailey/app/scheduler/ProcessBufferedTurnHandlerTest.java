package io.sector7.bailey.app.scheduler;

import io.sector7.bailey.app.channel.ChannelPortRegistry;
import io.sector7.bailey.app.web.CallbackNotifier;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.pipeline.Agent;
import io.sector7.bailey.core.pipeline.BotConfig;
import io.sector7.bailey.core.pipeline.Dispatcher;
import io.sector7.bailey.core.pipeline.GuardrailLimits;
import io.sector7.bailey.core.pipeline.Guardrails;
import io.sector7.bailey.core.pipeline.HandleInboundMessage;
import io.sector7.bailey.core.pipeline.Ingest;
import io.sector7.bailey.core.pipeline.Policies;
import io.sector7.bailey.core.port.ChannelCapabilities;
import io.sector7.bailey.core.port.ChannelPort;
import io.sector7.bailey.core.port.LlmResponse;
import io.sector7.bailey.core.port.RawRequest;
import io.sector7.bailey.core.port.SendContext;
import io.sector7.bailey.core.port.SendResult;
import io.sector7.bailey.testsupport.FakeConversationStore;
import io.sector7.bailey.testsupport.FakeEventPublisher;
import io.sector7.bailey.testsupport.FakeHandoffPort;
import io.sector7.bailey.testsupport.FakeKnowledgePort;
import io.sector7.bailey.testsupport.FakeLlm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class ProcessBufferedTurnHandlerTest {

    private final FakeConversationStore store = new FakeConversationStore();
    private final FakeLlm llm = new FakeLlm();
    private final FakeKnowledgePort knowledge = new FakeKnowledgePort();
    private final FakeHandoffPort handoffPort = new FakeHandoffPort();
    private final FakeEventPublisher events = new FakeEventPublisher();
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-30T12:00:00Z"), ZoneOffset.UTC);
    private final RecordingChannelPort channelPort = new RecordingChannelPort();

    private final BotId botId = new BotId("clinica-sorriso");
    private final SourceRef source = new SourceRef("fake-push", "acc-1", null);
    private final ContactRef contactRef = new ContactRef("5561999990000", "5561999990000", "Ana");

    private BotConfig botConfig;
    private ProcessBufferedTurnHandler handler;
    private Conversation conversation;
    private final CallbackNotifier callbackNotifier = mock(CallbackNotifier.class);
    private org.springframework.beans.factory.ObjectProvider<HandleInboundMessage> handleInboundMessageProvider;
    private ChannelPortRegistry channelPortRegistry;

    @BeforeEach
    void setUp() {
        HandleInboundMessage handleInboundMessage = new HandleInboundMessage(
                new Ingest(store), new Policies(store), new Agent(llm, knowledge), new Guardrails(),
                new Dispatcher(store, handoffPort, events, new io.sector7.bailey.core.port.TransactionRunner() {
                    @Override
                    public <T> T inTransaction(java.util.function.Supplier<T> work) {
                        return work.get();
                    }
                }, clock), clock, store);

        botConfig = BotConfig.builder()
                .systemPrompt("prompt")
                .strictKnowledge(false)
                .knowledgeTopK(5)
                .knowledgeMinScore(0.5)
                .maxToolIterations(2)
                .outputJsonSchema("{}")
                .guardrailLimits(new GuardrailLimits(3, 600, 0.6))
                .build();

        channelPortRegistry = new ChannelPortRegistry(List.of(channelPort));
        handleInboundMessageProvider = new org.springframework.beans.factory.ObjectProvider<HandleInboundMessage>() {
            @Override
            public HandleInboundMessage getObject() {
                return handleInboundMessage;
            }

            @Override
            public HandleInboundMessage getObject(Object... args) {
                return handleInboundMessage;
            }

            @Override
            public HandleInboundMessage getIfAvailable() {
                return handleInboundMessage;
            }

            @Override
            public HandleInboundMessage getIfUnique() {
                return handleInboundMessage;
            }
        };
        handler = new ProcessBufferedTurnHandler(store, handleInboundMessageProvider, botConfig, channelPortRegistry, callbackNotifier);

        Contact contact = store.findOrCreateContact(botId, contactRef);
        conversation = store.findOrCreateConversation(botId, contact, source);
    }

    @Test
    void combinesPendingMessagesAndDispatchesTheReplyThroughTheOriginatingChannel() {
        store.appendMessage(conversation.id(), message("msg-1", "oi"), "trace-1");
        store.appendMessage(conversation.id(), message("msg-2", "tudo bem?"), "trace-2");
        llm.respondWith(new LlmResponse(List.of(new ReplyPart.Text("Oi! Tudo sim.")), List.of(), 0.9, null));

        handler.handle(Map.of("conversationId", conversation.id().value().toString(), "botId", botId.value()));

        assertThat(channelPort.sendCalls()).hasSize(1);
        RecordingChannelPort.SendCall call = channelPort.sendCalls().get(0);
        assertThat(call.to().externalId()).isEqualTo("5561999990000");
        assertThat(call.parts()).containsExactly(new ReplyPart.Text("Oi! Tudo sim."));
    }

    @Test
    void dispatchesThroughTheCallbackNotifierInsteadOfTheChannelPortWhenAPendingCallbackUrlExists() {
        store.appendMessage(conversation.id(), message("msg-1", "oi"), "trace-1");
        store.savePendingCallbackUrl(conversation.id(), "https://n8n.cliente.com/webhook/bailey-callback");
        llm.respondWith(new LlmResponse(List.of(new ReplyPart.Text("Oi! Tudo sim.")), List.of(), 0.9, null));

        handler.handle(Map.of("conversationId", conversation.id().value().toString(), "botId", botId.value()));

        assertThat(channelPort.sendCalls()).isEmpty();
        verify(callbackNotifier).deliverComputedReply(
                eq("https://n8n.cliente.com/webhook/bailey-callback"), eq("msg-1"), any());
        assertThat(store.takePendingCallbackUrl(conversation.id())).isEmpty();
    }

    @Test
    void throwsWhenAPendingCallbackUrlExistsButNoCallbackNotifierIsConfigured() {
        ProcessBufferedTurnHandler handlerWithoutCallbackNotifier = new ProcessBufferedTurnHandler(
                store, handleInboundMessageProvider, botConfig, channelPortRegistry, null);
        store.appendMessage(conversation.id(), message("msg-1", "oi"), "trace-1");
        store.savePendingCallbackUrl(conversation.id(), "https://n8n.cliente.com/webhook/bailey-callback");
        llm.respondWith(new LlmResponse(List.of(new ReplyPart.Text("Oi! Tudo sim.")), List.of(), 0.9, null));

        assertThatThrownBy(() -> handlerWithoutCallbackNotifier.handle(
                Map.of("conversationId", conversation.id().value().toString(), "botId", botId.value())))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void doesNothingWhenThereAreNoPendingMessages() {
        handler.handle(Map.of("conversationId", conversation.id().value().toString(), "botId", botId.value()));

        assertThat(channelPort.sendCalls()).isEmpty();
    }

    @Test
    void throwsWhenTheConversationDoesNotExist() {
        assertThatThrownBy(() -> handler.handle(
                Map.of("conversationId", io.sector7.bailey.core.domain.ConversationId.newId().value().toString(), "botId", "x")))
                .isInstanceOf(IllegalStateException.class);
    }

    private InboundMessage message(String id, String text) {
        return new InboundMessage(id, botId, source, contactRef, null,
                MessageType.TEXT, text, null, clock.instant(), Map.of());
    }

    /** ChannelPort falso local - mesmo papel do RecordingChannelPort usado em ChannelWebhookControllerTest, nao reutilizado por estar em outro pacote (package-private la). */
    private static final class RecordingChannelPort implements ChannelPort {

        private final List<SendCall> calls = new CopyOnWriteArrayList<>();

        record SendCall(ContactRef to, List<ReplyPart> parts, SendContext ctx) {}

        List<SendCall> sendCalls() {
            return List.copyOf(calls);
        }

        @Override
        public String kind() {
            return "fake-push";
        }

        @Override
        public List<InboundMessage> parseWebhook(RawRequest request) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean verifyWebhook(RawRequest request) {
            return true;
        }

        @Override
        public SendResult send(ContactRef to, List<ReplyPart> parts, SendContext ctx) {
            calls.add(new SendCall(to, parts, ctx));
            return new SendResult(true, "fake-id", null);
        }

        @Override
        public ChannelCapabilities capabilities() {
            return new ChannelCapabilities(false, false, false);
        }
    }
}
