package io.sector7.bailey.app.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.OutboundReply;
import io.sector7.bailey.core.pipeline.BotConfig;
import io.sector7.bailey.core.pipeline.HandleInboundMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;

/**
 * Entrega assíncrona do modo callback de /v1/messages
 * (feature/channel-brain-callback-mode): roda o pipeline completo fora da
 * requisição HTTP original (já respondida com 202) e faz um POST assinado
 * com o resultado - mesmo esquema de assinatura (X-Bailey-Event-Id/Timestamp/Signature)
 * usado por WebhookHandoffPort/WebhookDeliveryJob, aqui com um segredo
 * único por instância (bailey.channel.callback.secret) em vez de um
 * segredo por assinatura - não há um cadastro de "quem assina o quê"
 * para o modo cérebro, é sempre o mesmo integrador chamando /v1/messages.
 *
 * <p>Sem retentativa nem persistência (ao contrário de webhook_deliveries):
 * se a entrega falhar, só loga - quem chamou /v1/messages com
 * reply_mode=callback já recebeu 202 e não tem como ser notificado de um
 * jeito diferente além do próprio callback. Se isso vier a importar na
 * prática, é o gatilho para dar a este modo o mesmo tratamento do outbox.
 */
public final class CallbackNotifier {

    private static final Logger log = LoggerFactory.getLogger(CallbackNotifier.class);
    private static final String EVENT_ID_HEADER = "X-Bailey-Event-Id";
    private static final String TIMESTAMP_HEADER = "X-Bailey-Timestamp";
    private static final String SIGNATURE_HEADER = "X-Bailey-Signature";

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final String secret;
    private final Executor executor;

    public CallbackNotifier(RestClient restClient, ObjectMapper objectMapper, Clock clock, String secret, Executor executor) {
        this.restClient = Objects.requireNonNull(restClient, "restClient");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.secret = Objects.requireNonNull(secret, "secret");
        this.executor = Objects.requireNonNull(executor, "executor");
    }

    public void deliverAsync(String callbackUrl, InboundMessage message, String traceId, BotConfig config,
                              HandleInboundMessage handleInboundMessage) {
        Objects.requireNonNull(callbackUrl, "callbackUrl");
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(traceId, "traceId");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(handleInboundMessage, "handleInboundMessage");

        executor.execute(() -> {
            try {
                Optional<OutboundReply> reply = handleInboundMessage.handle(message, traceId, config, true, callbackUrl);
                // reply vazio aqui significa BlockSilently (nada a entregar, mesmo
                // comportamento do modo sync) OU que a decisao foi Continue e o turno
                // foi deferido pro Buffer - nesse segundo caso, handle() ja persistiu
                // este callbackUrl (ConversationStore#savePendingCallbackUrl) e quem
                // entrega de verdade, mais tarde, e ProcessBufferedTurnHandler via
                // deliverComputedReply, nao aqui.
                if (reply.isPresent()) {
                    deliver(callbackUrl, message.id(), MessagesController.toResponseBody(reply));
                }
            } catch (Exception e) {
                log.error("Falha ao processar a mensagem {} para entrega via callback em {}: {}",
                        message.id(), callbackUrl, e.getMessage(), e);
            }
        });
    }

    /**
     * Entrega uma resposta ja computada (feature/channel-brain-callback-mode,
     * debounce no modo callback) - chamado por {@code ProcessBufferedTurnHandler}
     * quando o turno combinado termina e a conversa tinha um
     * {@code callback_url} pendente, sem rodar o pipeline de novo (ja rodou).
     */
    public void deliverComputedReply(String callbackUrl, String eventId, OutboundReply reply) {
        Objects.requireNonNull(callbackUrl, "callbackUrl");
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(reply, "reply");
        deliver(callbackUrl, eventId, MessagesController.toResponseBody(Optional.of(reply)));
    }

    private void deliver(String callbackUrl, String eventId, Map<String, Object> body) {
        String json;
        try {
            json = objectMapper.writeValueAsString(body);
        } catch (Exception e) {
            log.error("Falha ao serializar o corpo do callback para {}: {}", callbackUrl, e.getMessage(), e);
            return;
        }

        String timestamp = String.valueOf(clock.instant().getEpochSecond());
        String signature = "sha256=" + HexFormat.of().formatHex(
                hmacSha256((timestamp + "." + json).getBytes(StandardCharsets.UTF_8), secret));

        try {
            restClient.post()
                    .uri(callbackUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(EVENT_ID_HEADER, eventId)
                    .header(TIMESTAMP_HEADER, timestamp)
                    .header(SIGNATURE_HEADER, signature)
                    .body(json)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            log.error("Falha ao entregar o callback de {} em {}: {}", eventId, callbackUrl, e.getMessage());
        }
    }

    private static byte[] hmacSha256(byte[] body, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(body);
        } catch (Exception e) {
            throw new IllegalStateException("Falha ao calcular HMAC-SHA256", e);
        }
    }
}
