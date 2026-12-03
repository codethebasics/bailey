package io.sector7.bailey.app.web;

import io.sector7.bailey.app.config.BotProperties;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.pipeline.DeleteKnowledgeDocument;
import io.sector7.bailey.core.pipeline.UpsertKnowledgeDocument;
import io.sector7.bailey.core.port.KnowledgeDocument;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(KnowledgeAdminController.class)
class KnowledgeAdminControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UpsertKnowledgeDocument upsertKnowledgeDocument;

    @MockitoBean
    private DeleteKnowledgeDocument deleteKnowledgeDocument;

    @MockitoBean
    private BotProperties botProperties;

    @Test
    void upsertsADocumentUsingTheConfiguredBotId() throws Exception {
        when(botProperties.id()).thenReturn("clinica-sorriso");

        mockMvc.perform(post("/v1/kb/documents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"id": "doc-1", "content": "Atendemos sabado das 8h as 12h."}
                                """))
                .andExpect(status().isOk());

        verify(upsertKnowledgeDocument).upsert(new KnowledgeDocument(
                "doc-1", new BotId("clinica-sorriso"), "Atendemos sabado das 8h as 12h.", Map.of()));
    }

    @Test
    void rejectsAMissingContentWithBadRequest() throws Exception {
        mockMvc.perform(post("/v1/kb/documents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"id": "doc-1"}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void deletesADocumentUsingTheConfiguredBotId() throws Exception {
        when(botProperties.id()).thenReturn("clinica-sorriso");

        mockMvc.perform(delete("/v1/kb/documents/doc-1"))
                .andExpect(status().isNoContent());

        verify(deleteKnowledgeDocument).delete(new BotId("clinica-sorriso"), "doc-1");
    }
}
