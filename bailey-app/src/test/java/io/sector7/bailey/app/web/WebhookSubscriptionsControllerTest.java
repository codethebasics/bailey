package io.sector7.bailey.app.web;

import io.sector7.bailey.adapters.events.webhook.WebhookSubscription;
import io.sector7.bailey.adapters.events.webhook.WebhookSubscriptionRepository;
import io.sector7.bailey.app.config.BotProperties;
import io.sector7.bailey.core.domain.BotId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(WebhookSubscriptionsController.class)
class WebhookSubscriptionsControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private WebhookSubscriptionRepository repository;

    @MockitoBean
    private BotProperties botProperties;

    @Test
    void createsASubscriptionAndReturnsItWithA201() throws Exception {
        when(botProperties.id()).thenReturn("clinica-sorriso");
        WebhookSubscription created = new WebhookSubscription(
                "sub-1", new BotId("clinica-sorriso"), "https://crm.cliente.com/webhooks", List.of("handoff.requested"));
        when(repository.create(eq(new BotId("clinica-sorriso")), eq("https://crm.cliente.com/webhooks"),
                eq("segredo-123"), eq(List.of("handoff.requested")))).thenReturn(created);

        mockMvc.perform(post("/v1/webhooks/subscriptions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "url": "https://crm.cliente.com/webhooks",
                                  "secret": "segredo-123",
                                  "event_types": ["handoff.requested"]
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value("sub-1"))
                .andExpect(jsonPath("$.url").value("https://crm.cliente.com/webhooks"))
                .andExpect(jsonPath("$.event_types[0]").value("handoff.requested"));
    }

    @Test
    void usesTheConfiguredBotIdRegardlessOfTheRequestBody() throws Exception {
        when(botProperties.id()).thenReturn("clinica-sorriso");
        when(repository.create(any(), any(), any(), any())).thenReturn(
                new WebhookSubscription("sub-1", new BotId("clinica-sorriso"), "https://x.com", List.of("kb.miss")));

        mockMvc.perform(post("/v1/webhooks/subscriptions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"url": "https://x.com", "secret": "s", "event_types": ["kb.miss"]}
                                """))
                .andExpect(status().isCreated());

        verify(repository).create(eq(new BotId("clinica-sorriso")), eq("https://x.com"), eq("s"), eq(List.of("kb.miss")));
    }

    @Test
    void rejectsAMissingUrlWithBadRequest() throws Exception {
        mockMvc.perform(post("/v1/webhooks/subscriptions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"secret": "s", "event_types": ["kb.miss"]}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsAnEmptyEventTypesListWithBadRequest() throws Exception {
        mockMvc.perform(post("/v1/webhooks/subscriptions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"url": "https://x.com", "secret": "s", "event_types": []}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void deletesAnExistingSubscriptionAndReturnsA204() throws Exception {
        when(botProperties.id()).thenReturn("clinica-sorriso");
        java.util.UUID id = java.util.UUID.randomUUID();
        when(repository.delete(eq(new BotId("clinica-sorriso")), eq(id))).thenReturn(true);

        mockMvc.perform(delete("/v1/webhooks/subscriptions/" + id))
                .andExpect(status().isNoContent());
    }

    @Test
    void returnsA404WhenTheSubscriptionDoesNotExist() throws Exception {
        when(botProperties.id()).thenReturn("clinica-sorriso");
        java.util.UUID id = java.util.UUID.randomUUID();
        when(repository.delete(eq(new BotId("clinica-sorriso")), eq(id))).thenReturn(false);

        mockMvc.perform(delete("/v1/webhooks/subscriptions/" + id))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsAnInvalidIdWithBadRequest() throws Exception {
        mockMvc.perform(delete("/v1/webhooks/subscriptions/nao-e-um-uuid"))
                .andExpect(status().isBadRequest());
    }
}
