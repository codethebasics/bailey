package io.sector7.bailey.app.web;

import io.sector7.bailey.app.config.WhatsAppCloudProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Objects;

/**
 * GET /channels/whatsapp-cloud/{accountId}/webhook - handshake de
 * verificacao da Meta (hub.mode=subscribe, hub.verify_token, hub.challenge),
 * exigido ao cadastrar a URL do webhook no painel do WhatsApp Cloud API.
 * Especifico da Meta (nao faz parte do contrato generico ChannelPort) -
 * por isso e um controller separado de ChannelWebhookController, so para
 * o kind "whatsapp-cloud".
 */
@RestController
@RequestMapping("/channels/whatsapp-cloud/{accountId}/webhook")
@ConditionalOnProperty(prefix = "bailey.channels.whatsapp-cloud", name = "enabled", havingValue = "true")
public class WhatsAppCloudWebhookVerificationController {

    private final String verifyToken;

    public WhatsAppCloudWebhookVerificationController(WhatsAppCloudProperties properties) {
        this.verifyToken = Objects.requireNonNull(properties.verifyToken(), "verifyToken");
    }

    @GetMapping
    public ResponseEntity<String> verify(
            @PathVariable String accountId,
            @RequestParam(name = "hub.mode", required = false) String mode,
            @RequestParam(name = "hub.verify_token", required = false) String token,
            @RequestParam(name = "hub.challenge", required = false) String challenge) {
        if (!"subscribe".equals(mode) || challenge == null || !verifyToken.equals(token)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return ResponseEntity.ok(challenge);
    }
}
