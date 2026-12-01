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

class BufferTest {

    private final InMemoryJobScheduler scheduler = new InMemoryJobScheduler();
    private final Buffer buffer = new Buffer(scheduler);

    private final Conversation conversation = new Conversation(
            ConversationId.newId(), new BotId("clinica-sorriso"), new ContactId("5561999990000"),
            ConversationState.BOT_ACTIVE, 0, null, null);

    @Test
    void schedulesADebounceJobWithADeterministicIdPerConversation() {
        Instant now = Instant.parse("2026-11-30T12:00:00Z");

        BufferDecision decision = buffer.schedule(conversation, now, Duration.ofSeconds(6));

        var job = scheduler.scheduledJobs().get(decision.jobId());
        assertThat(job).isNotNull();
        assertThat(job.jobType()).isEqualTo("process_buffered_turn");
        assertThat(job.runAt()).isEqualTo(now.plusSeconds(6));
        assertThat(job.data()).containsEntry("conversationId", conversation.id().value().toString());
        assertThat(job.data()).containsEntry("botId", conversation.botId().value());
    }

    @Test
    void reschedulingForTheSameConversationOverwritesThePreviousJobInsteadOfAddingANewOne() {
        Instant first = Instant.parse("2026-11-30T12:00:00Z");
        Instant second = first.plusSeconds(2);

        BufferDecision firstDecision = buffer.schedule(conversation, first, Duration.ofSeconds(6));
        BufferDecision secondDecision = buffer.schedule(conversation, second, Duration.ofSeconds(6));

        assertThat(secondDecision.jobId()).isEqualTo(firstDecision.jobId());
        assertThat(scheduler.scheduledJobs()).hasSize(1);
        assertThat(scheduler.scheduledJobs().get(firstDecision.jobId()).runAt()).isEqualTo(second.plusSeconds(6));
    }

    @Test
    void differentConversationsGetIndependentJobIds() {
        Conversation other = new Conversation(ConversationId.newId(), conversation.botId(),
                new ContactId("5561999990001"), ConversationState.BOT_ACTIVE, 0, null, null);
        Instant now = Instant.parse("2026-11-30T12:00:00Z");

        BufferDecision first = buffer.schedule(conversation, now, Duration.ofSeconds(6));
        BufferDecision second = buffer.schedule(other, now, Duration.ofSeconds(6));

        assertThat(first.jobId()).isNotEqualTo(second.jobId());
        assertThat(scheduler.scheduledJobs()).hasSize(2);
    }
}
