package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.MediaRef;
import io.sector7.bailey.core.domain.ReplyPart;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GuardrailsTest {

    private final Guardrails guardrails = new Guardrails();
    private final GuardrailLimits limits = new GuardrailLimits(3, 20, 0.6);

    private AgentResult.Responded responded(List<ReplyPart> messages, double confidence) {
        return new AgentResult.Responded(messages, confidence, null, List.of(), List.of());
    }

    @Test
    void validResponseWithinLimitsIsApproved() {
        GuardrailResult result = guardrails.evaluate(
                responded(List.of(new ReplyPart.Text("Atendemos sim!")), 0.9), true, limits);

        assertThat(result).isInstanceOf(GuardrailResult.Approved.class);
        assertThat(((GuardrailResult.Approved) result).messages()).containsExactly(new ReplyPart.Text("Atendemos sim!"));
    }

    @Test
    void emptyMessagesIsRejected() {
        GuardrailResult result = guardrails.evaluate(responded(List.of(), 0.9), true, limits);

        assertThat(result).isInstanceOf(GuardrailResult.Rejected.class);
    }

    @Test
    void tooManyMessagesIsRejected() {
        GuardrailResult result = guardrails.evaluate(
                responded(List.of(
                        new ReplyPart.Text("1"), new ReplyPart.Text("2"),
                        new ReplyPart.Text("3"), new ReplyPart.Text("4")), 0.9),
                true, limits);

        assertThat(result).isInstanceOf(GuardrailResult.Rejected.class);
    }

    @Test
    void messageExceedingMaxLengthIsRejected() {
        GuardrailResult result = guardrails.evaluate(
                responded(List.of(new ReplyPart.Text("isso aqui tem mais de vinte caracteres com certeza")), 0.9),
                true, limits);

        assertThat(result).isInstanceOf(GuardrailResult.Rejected.class);
    }

    @Test
    void messageAtExactlyMaxLengthIsApproved() {
        String exactlyTwenty = "12345678901234567890";
        assertThat(exactlyTwenty).hasSize(21 - 1); // sanity: 20 chars
        GuardrailResult result = guardrails.evaluate(
                responded(List.of(new ReplyPart.Text(exactlyTwenty)), 0.9), true, limits);

        assertThat(result).isInstanceOf(GuardrailResult.Approved.class);
    }

    @Test
    void lowConfidenceInStrictModeIsRejected() {
        GuardrailResult result = guardrails.evaluate(responded(List.of(new ReplyPart.Text("ok")), 0.5), true, limits);

        assertThat(result).isInstanceOf(GuardrailResult.Rejected.class);
    }

    @Test
    void lowConfidenceIsAllowedWhenNotStrict() {
        GuardrailResult result = guardrails.evaluate(responded(List.of(new ReplyPart.Text("ok")), 0.1), false, limits);

        assertThat(result).isInstanceOf(GuardrailResult.Approved.class);
    }

    @Test
    void templateAndMediaPartsAreMeasuredByTheirOwnTextFields() {
        ReplyPart.Template template = new ReplyPart.Template("confirmacao", "pt_BR", List.of("Ana", "10h"));
        ReplyPart.Media media = new ReplyPart.Media(new MediaRef(URI.create("https://cdn.example.com/a.png"), null, "image/png", null, null), null);

        GuardrailResult result = guardrails.evaluate(responded(List.of(template, media), 0.9), true, limits);

        assertThat(result).isInstanceOf(GuardrailResult.Approved.class);
    }
}
