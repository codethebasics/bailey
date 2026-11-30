package io.sector7.bailey.app.config;

import io.sector7.bailey.adapters.handoff.logging.LoggingHandoffPort;
import io.sector7.bailey.core.port.HandoffPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** HandoffPort minimo (M1, so loga) - entrega real de transbordo e M3. */
@Configuration
public class HandoffConfiguration {

    @Bean
    public HandoffPort handoffPort() {
        return new LoggingHandoffPort();
    }
}
