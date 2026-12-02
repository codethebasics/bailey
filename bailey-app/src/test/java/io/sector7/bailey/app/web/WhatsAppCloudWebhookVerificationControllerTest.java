package io.sector7.bailey.app.web;

import io.sector7.bailey.app.config.WhatsAppCloudProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

class WhatsAppCloudWebhookVerificationControllerTest {

    private final WhatsAppCloudWebhookVerificationController controller = new WhatsAppCloudWebhookVerificationController(
            new WhatsAppCloudProperties(true, "tok", "phone", "secret", "verify-123", null, null));

    @Test
    void returnsTheChallengeWhenModeAndTokenMatch() {
        ResponseEntity<String> response = controller.verify("fake-account", "subscribe", "verify-123", "challenge-xyz");

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isEqualTo("challenge-xyz");
    }

    @Test
    void rejectsAWrongVerifyToken() {
        ResponseEntity<String> response = controller.verify("fake-account", "subscribe", "token-errado", "challenge-xyz");

        assertThat(response.getStatusCode().value()).isEqualTo(403);
    }

    @Test
    void rejectsAModeOtherThanSubscribe() {
        ResponseEntity<String> response = controller.verify("fake-account", "unsubscribe", "verify-123", "challenge-xyz");

        assertThat(response.getStatusCode().value()).isEqualTo(403);
    }

    @Test
    void rejectsAMissingChallenge() {
        ResponseEntity<String> response = controller.verify("fake-account", "subscribe", "verify-123", null);

        assertThat(response.getStatusCode().value()).isEqualTo(403);
    }
}
