package io.sector7.bailey.adapters.alert.telegram;

import io.sector7.bailey.core.port.AlertPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Map;
import java.util.Objects;

/**
 * AlertPort via Telegram Bot API (ARCHITECTURE.md seção 17, M5):
 * {@code POST https://api.telegram.org/bot&lt;token&gt;/sendMessage}, sem SDK -
 * API HTTP simples o bastante pra não justificar uma dependência nova
 * (AGENTS.md regra 15), mesmo padrão de {@code RestClient} já usado
 * por todo adapter deste projeto. Preferida a e-mail (Spring Mail):
 * sem infraestrutura de SMTP pra configurar.
 *
 * <p>Sem retentativa: se o próprio envio do alerta falhar, só loga - é
 * o canal de notificação de última instância, não há outro lugar pra
 * escalar essa falha (mesmo raciocínio de {@code CallbackNotifier}).
 */
public final class TelegramAlertPort implements AlertPort {

    private static final Logger log = LoggerFactory.getLogger(TelegramAlertPort.class);

    private final RestClient restClient;
    private final String baseUrl;
    private final String botToken;
    private final String chatId;

    /** @param baseUrl normalmente {@code https://api.telegram.org}; parametrizado (não fixo) pra WireMock conseguir testar sem tocar a API real. */
    public TelegramAlertPort(RestClient restClient, String baseUrl, String botToken, String chatId) {
        this.restClient = Objects.requireNonNull(restClient, "restClient");
        this.baseUrl = Objects.requireNonNull(baseUrl, "baseUrl");
        this.botToken = Objects.requireNonNull(botToken, "botToken");
        this.chatId = Objects.requireNonNull(chatId, "chatId");
    }

    @Override
    public void alert(String subject, String message) {
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(message, "message");

        try {
            restClient.post()
                    .uri(baseUrl + "/bot{token}/sendMessage", botToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("chat_id", chatId, "text", subject + "\n\n" + message))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            log.error("Falha ao enviar alerta via Telegram (\"{}\"): {}", subject, e.getMessage());
        }
    }
}
