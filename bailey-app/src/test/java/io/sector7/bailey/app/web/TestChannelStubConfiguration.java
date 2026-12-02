package io.sector7.bailey.app.web;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * Registra RecordingChannelPort como mais um ChannelPort, ao lado do
 * httpChannelPort real (ChannelConfiguration) - RecordingChannelPort ja
 * implementa ChannelPort, um unico bean basta: o Spring injeta o mesmo
 * objeto tanto no List<ChannelPort> do controller quanto no teste (por
 * tipo concreto, para inspecionar send()).
 *
 * <p>Publica para ser importada tambem por ProcessBufferedTurnEndToEndTest
 * (pacote io.sector7.bailey.app.scheduler).
 */
@TestConfiguration
public class TestChannelStubConfiguration {

    @Bean
    public RecordingChannelPort recordingChannelPort() {
        return new RecordingChannelPort();
    }
}
