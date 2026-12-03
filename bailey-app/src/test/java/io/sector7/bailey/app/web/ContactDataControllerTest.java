package io.sector7.bailey.app.web;

import io.sector7.bailey.core.domain.Contact;
import io.sector7.bailey.core.domain.ContactDataExport;
import io.sector7.bailey.core.domain.ContactId;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.ConversationState;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.pipeline.DeleteContactData;
import io.sector7.bailey.core.pipeline.ExportContactData;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ContactDataController.class)
class ContactDataControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ExportContactData exportContactData;

    @MockitoBean
    private DeleteContactData deleteContactData;

    private final ContactId contactId = new ContactId("5561999990000");

    @Test
    void exportsTheContactDataAsJson() throws Exception {
        Contact contact = new Contact(contactId, "5561999990000", "5561999990000", "Ana", false);
        ContactDataExport.ConversationExport conversation = new ContactDataExport.ConversationExport(
                ConversationId.newId(), ConversationState.BOT_ACTIVE,
                List.of(new ContactDataExport.StoredMessage(
                        "inbound", MessageType.TEXT, "oi", null, Instant.parse("2026-12-01T12:00:00Z"))));
        when(exportContactData.export(eq(contactId)))
                .thenReturn(Optional.of(new ContactDataExport(contact, List.of(conversation))));

        mockMvc.perform(get("/v1/contacts/5561999990000/export"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contact.external_id").value("5561999990000"))
                .andExpect(jsonPath("$.contact.name").value("Ana"))
                .andExpect(jsonPath("$.conversations[0].messages[0].content").value("oi"))
                .andExpect(jsonPath("$.conversations[0].messages[0].direction").value("inbound"));
    }

    @Test
    void returnsNotFoundWhenTheContactDoesNotExist() throws Exception {
        when(exportContactData.export(eq(contactId))).thenReturn(Optional.empty());

        mockMvc.perform(get("/v1/contacts/5561999990000/export"))
                .andExpect(status().isNotFound());
    }

    @Test
    void deletesTheContactData() throws Exception {
        mockMvc.perform(delete("/v1/contacts/5561999990000"))
                .andExpect(status().isNoContent());

        verify(deleteContactData).delete(eq(contactId));
    }
}
