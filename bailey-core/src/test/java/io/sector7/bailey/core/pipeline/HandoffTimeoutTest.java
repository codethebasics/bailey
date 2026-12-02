package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ContactId;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.ConversationState;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class HandoffTimeoutTest {

    private final InMemoryJobScheduler scheduler = new InMemoryJobScheduler();
    private final HandoffTimeout handoffTimeout = new HandoffTimeout(scheduler);

    private final Conversation conversation = new Conversation(
            ConversationId.newId(), new BotId("clinica-sorriso"), new ContactId("5561999990000"),
            ConversationState.HANDOFF_PENDING, 0, null, null);

    @Test
    void schedulesAReleaseJobWithADeterministicIdPerConversation() {
        Instant now = Instant.parse("2026-12-02T12:00:00Z");

        handoffTimeout.schedule(conversation, now, Duration.ofMinutes(30));

        var job = scheduler.scheduledJobs().get(HandoffTimeout.jobId(conversation.id()));
        assertThat(job).isNotNull();
        assertThat(job.jobType()).isEqualTo(HandoffTimeout.JOB_TYPE);
        assertThat(job.runAt()).isEqualTo(now.plus(Duration.ofMinutes(30)));
        assertThat(job.data()).containsEntry("conversationId", conversation.id().value().toString());
        assertThat(job.data()).containsEntry("botId", conversation.botId().value());
    }

    @Test
    void reschedulingForTheSameConversationOverwritesThePreviousJobInsteadOfAddingANewOne() {
        Instant first = Instant.parse("2026-12-02T12:00:00Z");
        Instant second = first.plusSeconds(5);

        handoffTimeout.schedule(conversation, first, Duration.ofMinutes(30));
        handoffTimeout.schedule(conversation, second, Duration.ofMinutes(30));

        assertThat(scheduler.scheduledJobs()).hasSize(1);
        assertThat(scheduler.scheduledJobs().get(HandoffTimeout.jobId(conversation.id())).runAt())
                .isEqualTo(second.plus(Duration.ofMinutes(30)));
    }

    @Test
    void differentConversationsGetIndependentJobIds() {
        Conversation other = new Conversation(ConversationId.newId(), conversation.botId(),
                new ContactId("5561999990001"), ConversationState.HANDOFF_PENDING, 0, null, null);
        Instant now = Instant.parse("2026-12-02T12:00:00Z");

        handoffTimeout.schedule(conversation, now, Duration.ofMinutes(30));
        handoffTimeout.schedule(other, now, Duration.ofMinutes(30));

        assertThat(scheduler.scheduledJobs()).hasSize(2);
        assertThat(HandoffTimeout.jobId(conversation.id())).isNotEqualTo(HandoffTimeout.jobId(other.id()));
    }
}
