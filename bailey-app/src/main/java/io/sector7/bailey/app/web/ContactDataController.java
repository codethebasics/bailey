package io.sector7.bailey.app.web;

import io.sector7.bailey.core.domain.ContactDataExport;
import io.sector7.bailey.core.domain.ContactId;
import io.sector7.bailey.core.pipeline.DeleteContactData;
import io.sector7.bailey.core.pipeline.ExportContactData;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * GET/DELETE /v1/contacts/{externalId} (ARCHITECTURE.md seção 16, LGPD,
 * M5, escopo lgpd:write - SecurityConfiguration): exportação e exclusão
 * de dados por contato.
 */
@RestController
@RequestMapping("/v1/contacts")
public class ContactDataController {

    private final ExportContactData exportContactData;
    private final DeleteContactData deleteContactData;

    public ContactDataController(ExportContactData exportContactData, DeleteContactData deleteContactData) {
        this.exportContactData = Objects.requireNonNull(exportContactData, "exportContactData");
        this.deleteContactData = Objects.requireNonNull(deleteContactData, "deleteContactData");
    }

    @GetMapping("/{externalId}/export")
    public ResponseEntity<Map<String, Object>> export(@PathVariable("externalId") String externalId) {
        Optional<ContactDataExport> export = exportContactData.export(new ContactId(externalId));
        return export.map(e -> ResponseEntity.ok(toBody(e))).orElseGet(() -> ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{externalId}")
    public ResponseEntity<Void> delete(@PathVariable("externalId") String externalId) {
        deleteContactData.delete(new ContactId(externalId));
        return ResponseEntity.noContent().build();
    }

    private static Map<String, Object> toBody(ContactDataExport export) {
        Map<String, Object> contact = new LinkedHashMap<>();
        contact.put("id", export.contact().id().value());
        contact.put("external_id", export.contact().externalId());
        contact.put("phone", export.contact().phone());
        contact.put("name", export.contact().name());
        contact.put("opted_out", export.contact().optedOut());

        List<Map<String, Object>> conversations = export.conversations().stream().map(c -> {
            Map<String, Object> conversation = new LinkedHashMap<>();
            conversation.put("conversation_id", c.conversationId().value().toString());
            conversation.put("state", c.state().name());
            conversation.put("messages", c.messages().stream().map(m -> {
                Map<String, Object> message = new LinkedHashMap<>();
                message.put("direction", m.direction());
                message.put("type", m.type().name());
                message.put("content", m.content());
                message.put("media_url", m.mediaUrl());
                message.put("created_at", m.createdAt().toString());
                return (Map<String, Object>) message;
            }).toList());
            return conversation;
        }).toList();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("contact", contact);
        body.put("conversations", conversations);
        return body;
    }
}
