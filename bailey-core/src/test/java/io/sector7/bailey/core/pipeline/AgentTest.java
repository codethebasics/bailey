package io.sector7.bailey.core.pipeline;

import io.sector7.bailey.core.domain.BotId;
import io.sector7.bailey.core.domain.ConversationId;
import io.sector7.bailey.core.domain.HandoffDecision;
import io.sector7.bailey.core.domain.HandoffReason;
import io.sector7.bailey.core.domain.ReplyPart;
import io.sector7.bailey.core.port.KnowledgeChunk;
import io.sector7.bailey.core.port.LlmResponse;
import io.sector7.bailey.core.port.ToolCallRequest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentTest {

    private final ScriptedLlm llm = new ScriptedLlm();
    private final StaticKnowledgePort knowledge = new StaticKnowledgePort();
    private final Agent agent = new Agent(llm, knowledge);

    private final BotId botId = new BotId("clinica-sorriso");
    private final ConversationId conversationId = ConversationId.newId();

    private AgentRequest.Builder baseRequest() {
        return AgentRequest.builder()
                .botId(botId)
                .conversationId(conversationId)
                .systemPrompt("Voce atende a Clinica Sorriso.")
                .history(List.of())
                .userMessage("Vocês atendem sábado?")
                .strictKnowledge(true)
                .knowledgeTopK(5)
                .knowledgeMinScore(0.75)
                .tools(List.of())
                .maxToolIterations(2)
                .outputJsonSchema("{}");
    }

    @Test
    void strictModeWithoutEvidenceReturnsKnowledgeMissWithoutCallingLlm() {
        AgentResult result = agent.generate(baseRequest().build());

        assertThat(result).isInstanceOf(AgentResult.KnowledgeMiss.class);
        assertThat(((AgentResult.KnowledgeMiss) result).question()).isEqualTo("Vocês atendem sábado?");
        assertThat(llm.callCount()).isZero();
    }

    @Test
    void withEvidenceCallsLlmAndReturnsItsResponse() {
        knowledge.withChunks(List.of(new KnowledgeChunk("doc-1", "Atendemos sabado das 8h as 12h.", 0.9, Map.of())));
        LlmResponse configured = new LlmResponse(
                List.of(new ReplyPart.Text("Atendemos sim, das 8h as 12h!")), List.of(), 0.95, null);
        llm.willReturn(configured);

        AgentResult result = agent.generate(baseRequest().build());

        assertThat(result).isInstanceOf(AgentResult.Responded.class);
        AgentResult.Responded responded = (AgentResult.Responded) result;
        assertThat(responded.messages()).isEqualTo(configured.messages());
        assertThat(responded.confidence()).isEqualTo(0.95);
        assertThat(llm.callCount()).isEqualTo(1);
    }

    @Test
    void retrievedChunksAreIncludedInTheSystemPrompt() {
        knowledge.withChunks(List.of(new KnowledgeChunk("doc-1", "Atendemos sabado das 8h as 12h.", 0.9, Map.of())));
        llm.willReturn(new LlmResponse(List.of(new ReplyPart.Text("ok")), List.of(), 0.9, null));

        agent.generate(baseRequest().build());

        assertThat(llm.requests().get(0).systemPrompt()).contains("Atendemos sabado das 8h as 12h.");
    }

    @Test
    void executesNonSensitiveToolAndRequeriesTheLlm() {
        knowledge.withChunks(List.of(new KnowledgeChunk("doc-1", "info", 0.9, Map.of())));
        StubTool tool = new StubTool("consultar_horarios", false);
        llm.willReturn(
                new LlmResponse(List.of(), List.of(new ToolCallRequest("consultar_horarios", "{}")), 0.5, null),
                new LlmResponse(List.of(new ReplyPart.Text("Tem horario as 10h.")), List.of(), 0.9, null));

        AgentResult result = agent.generate(baseRequest().tools(List.of(tool)).build());

        assertThat(result).isInstanceOf(AgentResult.Responded.class);
        assertThat(tool.executionCount()).isEqualTo(1);
        assertThat(llm.callCount()).isEqualTo(2);
        assertThat(((AgentResult.Responded) result).messages()).containsExactly(new ReplyPart.Text("Tem horario as 10h."));
        assertThat(((AgentResult.Responded) result).pendingConfirmations()).isEmpty();
    }

    @Test
    void neverAutoExecutesAToolThatRequiresConfirmation() {
        knowledge.withChunks(List.of(new KnowledgeChunk("doc-1", "info", 0.9, Map.of())));
        StubTool sensitiveTool = new StubTool("cancelar_consulta", true);
        LlmResponse responseWithSensitiveCall = new LlmResponse(
                List.of(new ReplyPart.Text("Vou cancelar sua consulta.")),
                List.of(new ToolCallRequest("cancelar_consulta", "{}")), 0.8, null);
        llm.willReturn(responseWithSensitiveCall);

        AgentResult result = agent.generate(baseRequest().tools(List.of(sensitiveTool)).build());

        assertThat(sensitiveTool.executionCount()).isZero();
        assertThat(result).isInstanceOf(AgentResult.Responded.class);
        assertThat(llm.callCount()).isEqualTo(1);
        assertThat(((AgentResult.Responded) result).pendingConfirmations())
                .containsExactly(new ToolCallRequest("cancelar_consulta", "{}"));
    }

    @Test
    void executingAToolThatReportsEventsExposesThemOnTheResponse() {
        knowledge.withChunks(List.of(new KnowledgeChunk("doc-1", "info", 0.9, Map.of())));
        io.sector7.bailey.core.domain.DomainEvent leadQualified = new io.sector7.bailey.core.domain.DomainEvent(
                java.util.UUID.randomUUID(), "lead.qualified", java.time.Instant.now(), botId, conversationId, Map.of());
        StubTool tool = new StubTool("collect_lead", false, List.of(leadQualified));
        llm.willReturn(
                new LlmResponse(List.of(), List.of(new ToolCallRequest("collect_lead", "{}")), 0.5, null),
                new LlmResponse(List.of(new ReplyPart.Text("Obrigado pelos dados!")), List.of(), 0.9, null));

        AgentResult result = agent.generate(baseRequest().tools(List.of(tool)).build());

        assertThat(((AgentResult.Responded) result).events()).containsExactly(leadQualified);
    }

    @Test
    void stopsTheToolLoopAtMaxIterations() {
        knowledge.withChunks(List.of(new KnowledgeChunk("doc-1", "info", 0.9, Map.of())));
        StubTool tool = new StubTool("loop_tool", false);
        LlmResponse alwaysRequestsTheTool = new LlmResponse(
                List.of(new ReplyPart.Text("chamando de novo")),
                List.of(new ToolCallRequest("loop_tool", "{}")), 0.5, null);
        llm.willReturn(alwaysRequestsTheTool);

        AgentResult result = agent.generate(baseRequest().tools(List.of(tool)).maxToolIterations(2).build());

        assertThat(result).isInstanceOf(AgentResult.Responded.class);
        assertThat(tool.executionCount()).isEqualTo(2);
        assertThat(llm.callCount()).isEqualTo(3);
    }

    @Test
    void propagatesTheHandoffDecisionFromTheLlmResponse() {
        knowledge.withChunks(List.of(new KnowledgeChunk("doc-1", "info", 0.9, Map.of())));
        HandoffDecision handoff = new HandoffDecision(HandoffReason.SENTIMENT, "cliente frustrado", null);
        llm.willReturn(new LlmResponse(List.of(new ReplyPart.Text("vou te transferir")), List.of(), 0.4, handoff));

        AgentResult result = agent.generate(baseRequest().build());

        assertThat(((AgentResult.Responded) result).handoff()).isEqualTo(handoff);
    }
}
