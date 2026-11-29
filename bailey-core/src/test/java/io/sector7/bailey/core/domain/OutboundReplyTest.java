package io.sector7.bailey.core.domain;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OutboundReplyTest {

    private final ConversationId conversationId = ConversationId.newId();

    @Test
    void allowsNullHandoff() {
        OutboundReply reply = new OutboundReply(conversationId, List.of(new ReplyPart.Text("ola")), null, List.of());

        assertThat(reply.handoff()).isNull();
        assertThat(reply.messages()).hasSize(1);
    }

    @Test
    void defensivelyCopiesMessagesAndEvents() {
        List<ReplyPart> mutableMessages = new ArrayList<>();
        mutableMessages.add(new ReplyPart.Text("ola"));

        OutboundReply reply = new OutboundReply(conversationId, mutableMessages, null, List.of());
        mutableMessages.add(new ReplyPart.Text("outra"));

        assertThat(reply.messages()).hasSize(1);
        assertThatThrownBy(() -> reply.messages().add(new ReplyPart.Text("x")))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsNullConversationId() {
        assertThatThrownBy(() -> new OutboundReply(null, List.of(), null, List.of()))
                .isInstanceOf(NullPointerException.class);
    }
}
