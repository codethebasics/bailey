package io.sector7.bailey.app.web;

import io.sector7.bailey.core.domain.Conversation;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.pipeline.CloseConversation;
import io.sector7.bailey.core.pipeline.ReleaseHandoff;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * POST /v1/conversations/{id}/handoff/release e /close (ARCHITECTURE.md
 * secao 9, escopo handoff:write - SecurityConfiguration). "manual": quem
 * chama e um atendente humano via API, nao o job de timeout
 * (ReleaseHandoffTimeoutHandler usa "timeout" para o mesmo ReleaseHandoff).
 */
@RestController
@RequestMapping("/v1/conversations")
public class ConversationsController {

    private final ReleaseHandoff releaseHandoff;
    private final CloseConversation closeConversation;

    public ConversationsController(ReleaseHandoff releaseHandoff, CloseConversation closeConversation) {
        this.releaseHandoff = Objects.requireNonNull(releaseHandoff, "releaseHandoff");
        this.closeConversation = Objects.requireNonNull(closeConversation, "closeConversation");
    }

    @PostMapping("/{id}/handoff/release")
    public ResponseEntity<?> release(@PathVariable("id") String id) {
        Optional<ConversationId> conversationId = parseId(id);
        if (conversationId.isEmpty()) {
            return invalidIdResponse(id);
        }

        return releaseHandoff.release(conversationId.get(), "manual")
                .<ResponseEntity<?>>map(c -> ResponseEntity.ok(toBody(c)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/{id}/close")
    public ResponseEntity<?> close(@PathVariable("id") String id) {
        Optional<ConversationId> conversationId = parseId(id);
        if (conversationId.isEmpty()) {
            return invalidIdResponse(id);
        }

        try {
            return closeConversation.close(conversationId.get(), "manual")
                    .<ResponseEntity<?>>map(c -> ResponseEntity.ok(toBody(c)))
                    .orElseGet(() -> ResponseEntity.notFound().build());
        } catch (IllegalStateException e) {
            ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.CONFLICT);
            problem.setTitle("Transicao de estado invalida");
            problem.setDetail(e.getMessage());
            return ResponseEntity.status(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
        }
    }

    private static Optional<ConversationId> parseId(String id) {
        try {
            return Optional.of(new ConversationId(UUID.fromString(id)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static ResponseEntity<?> invalidIdResponse(String id) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        problem.setTitle("Id de conversa invalido");
        problem.setDetail("'" + id + "' nao e um UUID valido");
        return ResponseEntity.badRequest().contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }

    private static Map<String, Object> toBody(Conversation conversation) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("conversation_id", conversation.id().value().toString());
        body.put("state", conversation.state().name());
        return body;
    }
}
