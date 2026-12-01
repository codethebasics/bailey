package io.sector7.bailey.core.domain;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ReplyPartTest {

    @Test
    void textPartExposesContent() {
        ReplyPart part = new ReplyPart.Text("ola");

        assertThat(part).isInstanceOf(ReplyPart.Text.class);
        assertThat(((ReplyPart.Text) part).text()).isEqualTo("ola");
    }

    @Test
    void buttonsPartExposesButtons() {
        ReplyPart part = new ReplyPart.Buttons("Escolha uma opcao", List.of(new ReplyPart.Button("1", "Sim")));

        assertThat(part).isInstanceOf(ReplyPart.Buttons.class);
        ReplyPart.Buttons buttons = (ReplyPart.Buttons) part;
        assertThat(buttons.buttons()).extracting(ReplyPart.Button::label).containsExactly("Sim");
    }

    @Test
    void listMenuPartExposesSections() {
        ReplyPart.SectionItem item = new ReplyPart.SectionItem("1", "Corte", null);
        ReplyPart part = new ReplyPart.ListMenu("Servicos", List.of(new ReplyPart.Section("Cabelo", List.of(item))));

        ReplyPart.ListMenu listMenu = (ReplyPart.ListMenu) part;
        assertThat(listMenu.sections()).hasSize(1);
        assertThat(listMenu.sections().get(0).items()).containsExactly(item);
    }

    @Test
    void templatePartExposesParams() {
        ReplyPart part = new ReplyPart.Template("confirmacao", "pt_BR", List.of("Ana", "10h"));

        ReplyPart.Template template = (ReplyPart.Template) part;
        assertThat(template.params()).containsExactly("Ana", "10h");
    }

    @Test
    void mediaPartAllowsNullCaption() {
        MediaRef media = new MediaRef(java.net.URI.create("https://cdn.example.com/a.png"), null, "image/png", null, null);
        ReplyPart part = new ReplyPart.Media(media, null);

        ReplyPart.Media mediaPart = (ReplyPart.Media) part;
        assertThat(mediaPart.caption()).isNull();
    }

    @Test
    void switchOverSealedInterfaceIsExhaustive() {
        ReplyPart part = new ReplyPart.Text("ola");

        String rendered = switch (part) {
            case ReplyPart.Text t -> t.text();
            case ReplyPart.Buttons b -> b.text();
            case ReplyPart.ListMenu l -> l.text();
            case ReplyPart.Template t -> t.name();
            case ReplyPart.Media m -> m.caption();
        };

        assertThat(rendered).isEqualTo("ola");
    }
}
