package io.sector7.bailey.app.web;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ContactId;
import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.ConversationState;
import io.sector7.bailey.core.pipeline.CloseConversation;
import io.sector7.bailey.core.pipeline.ReleaseHandoff;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ConversationsController.class)
class ConversationsControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ReleaseHandoff releaseHandoff;

    @MockitoBean
    private CloseConversation closeConversation;

    private final ConversationId conversationId = ConversationId.newId();

    private Conversation conversationIn(ConversationState state) {
        return new Conversation(conversationId, new BotId("clinica-sorriso"), new ContactId("5561999990000"), state, 1L, null, null);
    }

    @Test
    void releaseReturnsTheUpdatedConversationState() throws Exception {
        when(releaseHandoff.release(eq(conversationId), eq("manual")))
                .thenReturn(Optional.of(conversationIn(ConversationState.BOT_ACTIVE)));

        mockMvc.perform(post("/v1/conversations/" + conversationId.value() + "/handoff/release"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversation_id").value(conversationId.value().toString()))
                .andExpect(jsonPath("$.state").value("BOT_ACTIVE"));
    }

    @Test
    void releaseReturnsNotFoundWhenTheConversationDoesNotExist() throws Exception {
        when(releaseHandoff.release(any(), any())).thenReturn(Optional.empty());

        mockMvc.perform(post("/v1/conversations/" + conversationId.value() + "/handoff/release"))
                .andExpect(status().isNotFound());
    }

    @Test
    void releaseReturnsBadRequestForAMalformedId() throws Exception {
        mockMvc.perform(post("/v1/conversations/nao-e-um-uuid/handoff/release"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void closeReturnsTheUpdatedConversationState() throws Exception {
        when(closeConversation.close(eq(conversationId), eq("manual")))
                .thenReturn(Optional.of(conversationIn(ConversationState.CLOSED)));

        mockMvc.perform(post("/v1/conversations/" + conversationId.value() + "/close"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("CLOSED"));
    }

    @Test
    void closeReturnsNotFoundWhenTheConversationDoesNotExist() throws Exception {
        when(closeConversation.close(any(), any())).thenReturn(Optional.empty());

        mockMvc.perform(post("/v1/conversations/" + conversationId.value() + "/close"))
                .andExpect(status().isNotFound());
    }

    @Test
    void closeReturnsConflictWhenTheTransitionIsInvalid() throws Exception {
        when(closeConversation.close(eq(conversationId), eq("manual")))
                .thenThrow(new IllegalStateException("Transicao invalida: HANDOFF_PENDING -> CLOSED"));

        mockMvc.perform(post("/v1/conversations/" + conversationId.value() + "/close"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Transicao invalida: HANDOFF_PENDING -> CLOSED"));
    }
}
