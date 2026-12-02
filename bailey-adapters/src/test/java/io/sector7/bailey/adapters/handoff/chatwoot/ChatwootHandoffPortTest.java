package io.sector7.bailey.adapters.handoff.chatwoot;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.HandoffReason;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.port.ConversationSnapshot;
import io.sector7.bailey.core.port.HandoffTicket;
import io.sector7.bailey.core.port.PermanentException;
import io.sector7.bailey.core.port.TransientException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChatwootHandoffPortTest {

    private static final String ACCOUNT_ID = "7";
    private static final String API_TOKEN = "test-chatwoot-token";
    private static final int INBOX_ID = 42;

    private WireMockServer wireMock;
    private ChatwootHandoffPort port;

    private final BotId botId = new BotId("clinica-sorriso");
    private final ConversationSnapshot conversation = new ConversationSnapshot(
            ConversationId.newId(), botId, new ContactRef("5561999990000", "5561999990000", "Ana"), List.of());

    @BeforeEach
    void setUp() {
        wireMock = new WireMockServer(0);
        wireMock.start();
        port = new ChatwootHandoffPort(RestClient.create(), wireMock.baseUrl(), ACCOUNT_ID, API_TOKEN, INBOX_ID, new ObjectMapper());
    }

    @AfterEach
    void tearDown() {
        wireMock.stop();
    }

    @Test
    void openCreatesContactConversationAndANoteWithTheSummary() {
        stubContactCreation(501);
        stubConversationCreation(901);
        stubMessageCreation(901, 5001);

        HandoffDecision decision = new HandoffDecision(HandoffReason.USER_REQUEST, "pediu atendente", "vendas");

        HandoffTicket ticket = port.open(conversation, decision);

        assertThat(ticket.id()).isEqualTo("901");
        assertThat(ticket.botId()).isEqualTo(botId);
        assertThat(ticket.conversationId()).isEqualTo(conversation.id());
        assertThat(ticket.department()).isEqualTo("vendas");

        wireMock.verify(postRequestedFor(urlEqualTo("/api/v1/accounts/7/contacts"))
                .withHeader("api_access_token", equalTo(API_TOKEN))
                .withRequestBody(matchingJsonPath("$.inbox_id", equalTo(String.valueOf(INBOX_ID))))
                .withRequestBody(matchingJsonPath("$.name", equalTo("Ana")))
                .withRequestBody(matchingJsonPath("$.identifier", equalTo("5561999990000"))));

        wireMock.verify(postRequestedFor(urlEqualTo("/api/v1/accounts/7/conversations"))
                .withHeader("api_access_token", equalTo(API_TOKEN))
                .withRequestBody(matchingJsonPath("$.inbox_id", equalTo(String.valueOf(INBOX_ID))))
                .withRequestBody(matchingJsonPath("$.contact_id", equalTo("501"))));

        wireMock.verify(postRequestedFor(urlEqualTo("/api/v1/accounts/7/conversations/901/messages"))
                .withHeader("api_access_token", equalTo(API_TOKEN))
                .withRequestBody(matchingJsonPath("$.private", equalTo("true")))
                .withRequestBody(matchingJsonPath("$.content", equalTo("pediu atendente"))));
    }

    @Test
    void openThrowsTransientExceptionWhenContactCreationFailsWithServerError() {
        wireMock.stubFor(post(urlEqualTo("/api/v1/accounts/7/contacts")).willReturn(aResponse().withStatus(503)));
        HandoffDecision decision = new HandoffDecision(HandoffReason.USER_REQUEST, "pediu atendente", null);

        assertThatThrownBy(() -> port.open(conversation, decision)).isInstanceOf(TransientException.class);
    }

    @Test
    void openThrowsPermanentExceptionWhenConversationCreationIsRejected() {
        stubContactCreation(501);
        wireMock.stubFor(post(urlEqualTo("/api/v1/accounts/7/conversations")).willReturn(aResponse().withStatus(422)));
        HandoffDecision decision = new HandoffDecision(HandoffReason.USER_REQUEST, "pediu atendente", null);

        assertThatThrownBy(() -> port.open(conversation, decision)).isInstanceOf(PermanentException.class);
    }

    @Test
    void forwardUserMessagePostsANonPrivateIncomingMessageToTheTicketedConversation() {
        stubMessageCreation(901, 5002);
        HandoffTicket ticket = new HandoffTicket("901", botId, conversation.id(), "vendas");
        InboundMessage message = new InboundMessage("msg-1", botId, new SourceRef("whatsapp-cloud", "123", null),
                conversation.contact(), null, MessageType.TEXT, "ainda estou aqui", null, Instant.parse("2026-12-02T12:00:00Z"), Map.of());

        port.forwardUserMessage(ticket, message);

        wireMock.verify(postRequestedFor(urlEqualTo("/api/v1/accounts/7/conversations/901/messages"))
                .withRequestBody(matchingJsonPath("$.content", equalTo("ainda estou aqui")))
                .withRequestBody(matchingJsonPath("$.message_type", equalTo("incoming")))
                .withRequestBody(matchingJsonPath("$.private", equalTo("false"))));
    }

    private void stubContactCreation(int contactId) {
        wireMock.stubFor(post(urlEqualTo("/api/v1/accounts/7/contacts"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"id\": " + contactId + "}")));
    }

    private void stubConversationCreation(int conversationId) {
        wireMock.stubFor(post(urlEqualTo("/api/v1/accounts/7/conversations"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"id\": " + conversationId + ", \"account_id\": 7, \"inbox_id\": " + INBOX_ID + "}")));
    }

    private void stubMessageCreation(int conversationId, int messageId) {
        wireMock.stubFor(post(urlEqualTo("/api/v1/accounts/7/conversations/" + conversationId + "/messages"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"id\": " + messageId + "}")));
    }
}
