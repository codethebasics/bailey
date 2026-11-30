package io.sector7.bailey.app.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.adapters.channel.http.HttpChannelAdapter;
import io.sector7.bailey.core.port.ChannelPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Modo cerebro, canal http (M1). Canais reais (WhatsApp) entram em M2. */
@Configuration
public class ChannelConfiguration {

    @Bean
    public ChannelPort httpChannelPort(ObjectMapper objectMapper) {
        return new HttpChannelAdapter(objectMapper);
    }
}
