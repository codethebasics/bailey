package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.BusinessHours;
import io.sector7.bailey.core.domain.HandoffReason;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.port.ConversationStore;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Politicas deterministicas, antes da IA (ARCHITECTURE.md secao 6.4).
 * Avaliadas nesta ordem: estado da conversa, opt-out, transbordo por
 * palavra-chave, horario de atendimento.
 */
public final class Policies {

    private static final Set<String> OPT_OUT_KEYWORDS = Set.of("parar", "sair");

    private final ConversationStore store;

    public Policies(ConversationStore store) {
        this.store = Objects.requireNonNull(store, "store");
    }

    public PolicyDecision evaluate(
            Conversation conversation,
            InboundMessage message,
            Contact contact,
            @Nullable BusinessHours businessHours,
            Set<String> handoffKeywords
    ) {
        Objects.requireNonNull(conversation, "conversation");
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(contact, "contact");
        Objects.requireNonNull(handoffKeywords, "handoffKeywords");

        if (!conversation.state().botMayRespond()) {
            return new PolicyDecision.BlockSilently();
        }

        if (contact.optedOut()) {
            return new PolicyDecision.BlockSilently();
        }

        String text = message.text();
        if (text != null) {
            String normalized = text.strip().toLowerCase(Locale.ROOT);

            if (OPT_OUT_KEYWORDS.contains(normalized)) {
                store.save(contact.withOptedOut(true));
                return new PolicyDecision.BlockSilently();
            }

            if (handoffKeywords.stream().anyMatch(keyword -> normalized.contains(keyword.toLowerCase(Locale.ROOT)))) {
                return new PolicyDecision.RequestHandoff(
                        HandoffReason.USER_REQUEST, "Cliente pediu atendente: \"" + text + "\"");
            }
        }

        if (businessHours != null && !businessHours.isOpenAt(message.timestamp())) {
            return switch (businessHours.offHoursBehavior()) {
                case REGISTER_ONLY -> new PolicyDecision.BlockSilently();
                case ANSWER_AND_NOTIFY -> new PolicyDecision.RespondWithNotice(businessHours.offHoursNotice());
                case ANSWER_NORMALLY -> new PolicyDecision.Continue();
            };
        }

        return new PolicyDecision.Continue();
    }
}
