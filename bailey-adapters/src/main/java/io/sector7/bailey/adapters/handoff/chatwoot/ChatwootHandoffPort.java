package io.sector7.bailey.adapters.handoff.chatwoot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.port.ConversationSnapshot;
import io.sector7.bailey.core.port.HandoffPort;
import io.sector7.bailey.core.port.HandoffTicket;
import io.sector7.bailey.core.port.PermanentException;
import io.sector7.bailey.core.port.TransientException;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * HandoffPort via Chatwoot (ARCHITECTURE.md secao 8, M3): cria um contato e
 * uma conversa na conta Chatwoot do cliente via a Application API
 * (autenticacao por header api_access_token - API de agente/conta, nao a
 * Client API publica de widget), e usa uma nota privada para dar contexto
 * do transbordo ao atendente. {@link HandoffTicket#id} guarda o id da
 * conversa criada no Chatwoot (nao um UUID aleatorio como os outros
 * adapters) - e o unico jeito de {@link #forwardUserMessage} saber pra
 * qual conversa Chatwoot postar sem precisar de uma tabela de mapeamento
 * separada.
 *
 * <p>Contrato da API confirmado na documentacao oficial
 * (developers.chatwoot.com/api-reference): POST .../contacts (exige
 * inbox_id), POST .../conversations (exige source_id), POST
 * .../conversations/{id}/messages (exige content). Nao verifica/reusa
 * contato existente pelo identifier - cada transbordo cria um contato novo;
 * aceitavel para o escopo atual (um HandoffTicket por transbordo), revisar
 * se duplicidade de contato no Chatwoot virar um problema real.
 */
public final class ChatwootHandoffPort implements HandoffPort {

    private static final String AUTH_HEADER = "api_access_token";

    private final RestClient restClient;
    private final String baseUrl;
    private final String accountId;
    private final String apiAccessToken;
    private final int inboxId;
    private final ObjectMapper objectMapper;

    public ChatwootHandoffPort(RestClient restClient, String baseUrl, String accountId, String apiAccessToken,
                                int inboxId, ObjectMapper objectMapper) {
        this.restClient = Objects.requireNonNull(restClient, "restClient");
        this.baseUrl = Objects.requireNonNull(baseUrl, "baseUrl");
        this.accountId = Objects.requireNonNull(accountId, "accountId");
        this.apiAccessToken = Objects.requireNonNull(apiAccessToken, "apiAccessToken");
        this.inboxId = inboxId;
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    @Override
    public HandoffTicket open(ConversationSnapshot conversation, HandoffDecision decision) {
        Objects.requireNonNull(conversation, "conversation");
        Objects.requireNonNull(decision, "decision");

        int contactId = createContact(conversation.contact());
        int chatwootConversationId = createConversation(conversation, contactId);
        postMessage(chatwootConversationId, decision.summary(), "outgoing", true);

        return new HandoffTicket(
                String.valueOf(chatwootConversationId), conversation.botId(), conversation.id(), decision.department());
    }

    @Override
    public void forwardUserMessage(HandoffTicket ticket, InboundMessage message) {
        Objects.requireNonNull(ticket, "ticket");
        Objects.requireNonNull(message, "message");

        postMessage(Integer.parseInt(ticket.id()), message.text(), "incoming", false);
    }

    private int createContact(ContactRef contact) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("inbox_id", inboxId);
        body.put("name", contact.name());
        body.put("phone_number", normalizePhone(contact.phone()));
        body.put("identifier", contact.externalId());
        JsonNode response = post("/api/v1/accounts/" + accountId + "/contacts", body);
        return response.path("id").asInt();
    }

    private int createConversation(ConversationSnapshot conversation, int contactId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("source_id", "bailey-" + conversation.id().value());
        body.put("inbox_id", inboxId);
        body.put("contact_id", contactId);
        body.put("status", "open");
        JsonNode response = post("/api/v1/accounts/" + accountId + "/conversations", body);
        return response.path("id").asInt();
    }

    private void postMessage(int chatwootConversationId, String content, String messageType, boolean isPrivate) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("content", content);
        body.put("message_type", messageType);
        body.put("private", isPrivate);
        post("/api/v1/accounts/" + accountId + "/conversations/" + chatwootConversationId + "/messages", body);
    }

    private JsonNode post(String path, Map<String, Object> body) {
        try {
            String response = restClient.post()
                    .uri(baseUrl + path)
                    .header(AUTH_HEADER, apiAccessToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
            return objectMapper.readTree(response == null ? "{}" : response);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().is5xxServerError()) {
                throw new TransientException("Chatwoot respondeu " + e.getStatusCode() + " em " + path, e);
            }
            throw new PermanentException("Chatwoot rejeitou a chamada a " + path + ": " + e.getStatusCode(), e);
        } catch (RestClientException e) {
            throw new TransientException("Falha ao chamar a API do Chatwoot em " + path, e);
        } catch (Exception e) {
            throw new PermanentException("Resposta invalida do Chatwoot em " + path, e);
        }
    }

    private static String normalizePhone(String phone) {
        if (phone == null) {
            return null;
        }
        return phone.startsWith("+") ? phone : "+" + phone;
    }
}
