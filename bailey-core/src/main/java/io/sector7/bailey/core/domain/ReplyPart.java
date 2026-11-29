package io.sector7.bailey.core.domain;

import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Abstracao de resposta independente de canal. Cada adaptador decide como
 * renderizar (ou degradar para texto) o que o canal nao suporta.
 */
public sealed interface ReplyPart {

    record Text(String text) implements ReplyPart {}

    record Buttons(String text, List<Button> buttons) implements ReplyPart {}

    record ListMenu(String text, List<Section> sections) implements ReplyPart {}

    /** Template aprovado, usado fora da janela de 24h do WhatsApp. */
    record Template(String name, String language, List<String> params) implements ReplyPart {}

    record Media(MediaRef media, @Nullable String caption) implements ReplyPart {}

    record Button(String id, String label) {}

    record Section(String title, List<SectionItem> items) {}

    record SectionItem(String id, String title, @Nullable String description) {}
}
