package io.sector7.bailey.adapters.vision.anthropic;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

/** Duble local de ChatModel: nenhum teste padrao chama o provedor de IA real (AGENTS.md). */
final class StubChatModel implements ChatModel {

    private String nextResponseText = "";
    private Prompt lastPrompt;

    void willRespondWith(String text) {
        this.nextResponseText = text;
    }

    Prompt lastPrompt() {
        return lastPrompt;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        this.lastPrompt = prompt;
        return new ChatResponse(java.util.List.of(new Generation(new AssistantMessage(nextResponseText))));
    }
}
