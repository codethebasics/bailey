package io.sector7.bailey.app.security;

import io.sector7.bailey.app.TestAiStubsConfiguration;
import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.MessageType;
import io.sector7.bailey.core.domain.SourceRef;
import io.sector7.bailey.core.pipeline.HandleInboundMessage;
import io.sector7.bailey.core.port.ChannelPort;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

/**
 * Prova um bug real achado testando manualmente contra Postgres/Claude de
 * verdade: qualquer exceção não mapeada por {@code ApiExceptionHandler}
 * (ex. um erro do provedor de IA) acionava o forward interno do
 * {@code ErrorPageFilter} do Spring Boot para {@code /error}; como a
 * sessão é stateless (sem repositório de contexto), essa segunda passada
 * pela cadeia de segurança não tinha nenhuma autenticação para
 * reaproveitar e caía anônima, negada - o cliente via {@code 401} em vez
 * do {@code 500} real. {@code MockMvc} não reproduz esse forward (é um
 * mecanismo do container embarcado), por isso este teste sobe um
 * servidor de verdade ({@code RANDOM_PORT}) e usa um {@code RestTemplate}
 * simples em vez de {@code TestRestTemplate} (relocado/instavel no Boot 4).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestAiStubsConfiguration.class)
class ErrorDispatchSecurityTest {

    @LocalServerPort
    private int port;

    private final RestTemplate restTemplate = new RestTemplate();

    @MockitoBean
    private ApiKeyRepository apiKeyRepository;

    @MockitoBean
    private ChannelPort httpChannelPort;

    @MockitoBean
    private HandleInboundMessage handleInboundMessage;

    @Test
    void anUnmappedExceptionReturnsTheRealServerErrorNotABlanketUnauthorized() {
        when(apiKeyRepository.findActiveByHash(anyString())).thenReturn(Optional.of(
                new ApiKeyRecord("id-1", "chave-valida", List.of("messages:write"), List.of("exemplo"))));

        InboundMessage message = new InboundMessage("msg-1", new BotId("exemplo"),
                new SourceRef("http", null, null), new ContactRef("5561999990000", null, "Ana"), null,
                MessageType.TEXT, "oi", null, Instant.parse("2026-11-30T12:00:00Z"), Map.of("reply_mode", "sync"));
        when(httpChannelPort.parseWebhook(any())).thenReturn(List.of(message));
        doThrow(new RuntimeException("falha nao mapeada, ex.: erro do provedor de IA"))
                .when(handleInboundMessage).handle(any(), anyString(), any());

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth("chave-valida");
        headers.setContentType(MediaType.APPLICATION_JSON);

        HttpStatus actualStatus;
        try {
            ResponseEntity<String> response = restTemplate.exchange(
                    "http://localhost:" + port + "/v1/messages", HttpMethod.POST, new HttpEntity<>("{}", headers), String.class);
            actualStatus = HttpStatus.valueOf(response.getStatusCode().value());
        } catch (HttpStatusCodeException e) {
            actualStatus = HttpStatus.valueOf(e.getStatusCode().value());
        }

        assertThat(actualStatus).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    }
}
