package io.sector7.bailey.app.observability;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.core.joran.spi.JoranException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Carrega o logback-spring.xml de verdade (nao uma reimplementacao em
 * Java) e prova que o mascaramento de PII (feature/observability-logging)
 * funciona na saida JSON real, nao so na teoria do XML. ConsoleAppender
 * sempre reamarra em System.out/err no proprio start() (ignora
 * setOutputStream feito depois) - por isso o redirecionamento precisa
 * acontecer antes de configurar o contexto, nao depois.
 */
class LogbackPiiMaskingTest {

    private PrintStream originalOut;
    private LoggerContext context;
    private ByteArrayOutputStream capturedOutput;

    @BeforeEach
    void setUp() throws IOException, JoranException {
        originalOut = System.out;
        capturedOutput = new ByteArrayOutputStream();
        System.setOut(new PrintStream(capturedOutput, true, StandardCharsets.UTF_8));

        context = new LoggerContext();
        // um LoggerContext criado manualmente (fora do bootstrap normal do SLF4J) nao
        // inicializa um MDCAdapter por conta propria - sem isso, qualquer log lanca NPE.
        context.setMDCAdapter(new ch.qos.logback.classic.util.LogbackMDCAdapter());
        JoranConfigurator configurator = new JoranConfigurator();
        configurator.setContext(context);
        try (InputStream xml = Files.newInputStream(Path.of("src/main/resources/logback-spring.xml"))) {
            configurator.doConfigure(xml);
        }
    }

    @AfterEach
    void tearDown() {
        context.stop();
        System.setOut(originalOut);
    }

    @Test
    void masksPhoneNumbersInTheRenderedJson() {
        Logger logger = context.getLogger("pii-masking-test");
        logger.info("contato criado: telefone={}", "5561999990000");

        String json = capturedOutput.toString(StandardCharsets.UTF_8);
        assertThat(json).doesNotContain("5561999990000");
        assertThat(json).contains("***TELEFONE***");
    }

    @Test
    void masksEmailAddressesInTheRenderedJson() {
        Logger logger = context.getLogger("pii-masking-test");
        logger.info("contato criado: email={}", "ana@example.com");

        String json = capturedOutput.toString(StandardCharsets.UTF_8);
        assertThat(json).doesNotContain("ana@example.com");
        assertThat(json).contains("***EMAIL***");
    }

    @Test
    void doesNotMaskFractionalSecondsOfAnIsoTimestamp() {
        // bug real, achado validando docker-compose de ponta a ponta (so aparece com a
        // resolucao de relogio do Linux/container, nao no Windows local - por isso o
        // teste fabrica o formato em vez de depender do relogio real da JVM):
        // \d{8,15} tambem casava os digitos fracionarios de um timestamp ISO-8601
        // (ex. "...T22:36:55.123456789Z"), apagando o horario de todo log em produção.
        Logger logger = context.getLogger("pii-masking-test");
        logger.info("evento em 2026-11-30T22:36:55.123456789Z, telefone={}", "5561999990000");

        String json = capturedOutput.toString(StandardCharsets.UTF_8);
        assertThat(json).contains("2026-11-30T22:36:55.123456789Z");
        assertThat(json).doesNotContain("5561999990000").contains("***TELEFONE***");
    }

    @Test
    void stillIncludesTheMdcFieldsAlongsideTheMaskedMessage() {
        // usa o MDCAdapter deste LoggerContext isolado diretamente - org.slf4j.MDC (estatico)
        // esta ligado ao adapter global da JVM, nao ao de um LoggerContext criado a mao.
        context.getMDCAdapter().put("traceId", "trace-123");
        context.getMDCAdapter().put("botId", "clinica-sorriso");
        try {
            Logger logger = context.getLogger("pii-masking-test");
            logger.info("mensagem sem pii");
        } finally {
            context.getMDCAdapter().clear();
        }

        String json = capturedOutput.toString(StandardCharsets.UTF_8);
        assertThat(json).contains("trace-123").contains("clinica-sorriso");
    }
}
