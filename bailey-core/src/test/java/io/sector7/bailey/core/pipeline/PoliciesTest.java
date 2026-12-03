package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.BusinessHours;
import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.ContactId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.ConversationState;
import io.sector7.bailey.core.domain.HandoffReason;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.OffHoursBehavior;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.domain.TimeRange;
import io.sector7.bailey.core.port.ToolCallRequest;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PoliciesTest {

    private final InMemoryConversationStore store = new InMemoryConversationStore();
    private final Policies policies = new Policies(store);

    private final BotId botId = new BotId("clinica-sorriso");
    private final SourceRef source = new SourceRef("whatsapp-cloud", null, null);
    private final ContactId contactId = new ContactId("5561999990000");
    private final ConversationId conversationId = ConversationId.newId();
    private final Set<String> handoffKeywords = Set.of("atendente", "humano");

    // 2026-11-29 e um domingo; a janela abaixo cobre o dia todo para simplificar os testes de horario.
    private final BusinessHours alwaysOpen = new BusinessHours(
            ZoneOffset.UTC,
            Map.of(DayOfWeek.SUNDAY, java.util.List.of(new TimeRange(LocalTime.MIN, LocalTime.MAX))),
            OffHoursBehavior.ANSWER_NORMALLY, "Fora do horario de atendimento.");
    private final BusinessHours alwaysClosed = new BusinessHours(
            ZoneOffset.UTC, Map.of(), OffHoursBehavior.ANSWER_NORMALLY, "Fora do horario de atendimento.");

    private Contact newContact(boolean optedOut) {
        return new Contact(contactId, "5561999990000", null, "Ana", optedOut);
    }

    private Conversation newConversation(ConversationState state) {
        return new Conversation(conversationId, botId, contactId, state, 0L, null, null);
    }

    private InboundMessage message(String text) {
        return new InboundMessage("msg-1", botId, source, new ContactRef("5561999990000", null, "Ana"), null,
                MessageType.TEXT, text, null, Instant.parse("2026-11-29T12:00:00Z"), Map.of());
    }

    @Test
    void humanActiveBlocksSilentlyRegardlessOfMessage() {
        PolicyDecision decision = policies.evaluate(
                newConversation(ConversationState.HUMAN_ACTIVE), message("oi"), newContact(false),
                alwaysOpen, handoffKeywords);

        assertThat(decision).isInstanceOf(PolicyDecision.BlockSilently.class);
    }

    @Test
    void optedOutContactBlocksSilently() {
        PolicyDecision decision = policies.evaluate(
                newConversation(ConversationState.BOT_ACTIVE), message("oi"), newContact(true),
                alwaysOpen, handoffKeywords);

        assertThat(decision).isInstanceOf(PolicyDecision.BlockSilently.class);
    }

    @Test
    void optOutKeywordBlocksSilentlyAndPersistsTheFlag() {
        Contact contact = newContact(false);

        PolicyDecision decision = policies.evaluate(
                newConversation(ConversationState.BOT_ACTIVE), message("sair"), contact, alwaysOpen, handoffKeywords);

        assertThat(decision).isInstanceOf(PolicyDecision.BlockSilently.class);
        assertThat(store.findContactById(contact.id())).hasValueSatisfying(c -> assertThat(c.optedOut()).isTrue());
    }

    @Test
    void handoffKeywordRequestsHandoff() {
        PolicyDecision decision = policies.evaluate(
                newConversation(ConversationState.BOT_ACTIVE), message("quero falar com um atendente"),
                newContact(false), alwaysOpen, handoffKeywords);

        assertThat(decision).isInstanceOf(PolicyDecision.RequestHandoff.class);
        assertThat(((PolicyDecision.RequestHandoff) decision).reason()).isEqualTo(HandoffReason.USER_REQUEST);
    }

    @Test
    void offHoursRegisterOnlyBlocksSilently() {
        BusinessHours registerOnly = new BusinessHours(
                ZoneOffset.UTC, Map.of(), OffHoursBehavior.REGISTER_ONLY, "aviso");

        PolicyDecision decision = policies.evaluate(
                newConversation(ConversationState.BOT_ACTIVE), message("oi"), newContact(false),
                registerOnly, handoffKeywords);

        assertThat(decision).isInstanceOf(PolicyDecision.BlockSilently.class);
    }

    @Test
    void offHoursAnswerAndNotifyReturnsTheConfiguredNotice() {
        BusinessHours notify = new BusinessHours(
                ZoneOffset.UTC, Map.of(), OffHoursBehavior.ANSWER_AND_NOTIFY, "Voltamos as 8h.");

        PolicyDecision decision = policies.evaluate(
                newConversation(ConversationState.BOT_ACTIVE), message("oi"), newContact(false),
                notify, handoffKeywords);

        assertThat(decision).isEqualTo(new PolicyDecision.RespondWithNotice("Voltamos as 8h."));
    }

    @Test
    void offHoursAnswerNormallyContinues() {
        PolicyDecision decision = policies.evaluate(
                newConversation(ConversationState.BOT_ACTIVE), message("oi"), newContact(false),
                alwaysClosed, handoffKeywords);

        assertThat(decision).isInstanceOf(PolicyDecision.Continue.class);
    }

    @Test
    void withinBusinessHoursAndNoKeywordsContinues() {
        PolicyDecision decision = policies.evaluate(
                newConversation(ConversationState.BOT_ACTIVE), message("oi"), newContact(false),
                alwaysOpen, handoffKeywords);

        assertThat(decision).isInstanceOf(PolicyDecision.Continue.class);
    }

    @Test
    void confirmingAPendingSensitiveToolCallReturnsConfirmToolCallAndConsumesIt() {
        ToolCallRequest pending = new ToolCallRequest("cancelar_consulta", "{}");
        store.savePendingToolCall(conversationId, pending);

        PolicyDecision decision = policies.evaluate(
                newConversation(ConversationState.BOT_ACTIVE), message("sim"), newContact(false),
                alwaysOpen, handoffKeywords);

        assertThat(decision).isEqualTo(new PolicyDecision.ConfirmToolCall(pending));
        assertThat(store.takePendingToolCall(conversationId)).isEmpty();
    }

    @Test
    void anyNonAffirmativeReplyToAPendingSensitiveToolCallDeclinesIt() {
        store.savePendingToolCall(conversationId, new ToolCallRequest("cancelar_consulta", "{}"));

        PolicyDecision decision = policies.evaluate(
                newConversation(ConversationState.BOT_ACTIVE), message("não, deixa"), newContact(false),
                alwaysOpen, handoffKeywords);

        assertThat(decision).isInstanceOf(PolicyDecision.DeclineToolCall.class);
        assertThat(store.takePendingToolCall(conversationId)).isEmpty();
    }

    @Test
    void nullBusinessHoursSkipsTheScheduleCheck() {
        PolicyDecision decision = policies.evaluate(
                newConversation(ConversationState.BOT_ACTIVE), message("oi"), newContact(false),
                null, handoffKeywords);

        assertThat(decision).isInstanceOf(PolicyDecision.Continue.class);
    }
}
