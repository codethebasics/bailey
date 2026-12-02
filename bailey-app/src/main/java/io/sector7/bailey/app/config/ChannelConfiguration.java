package io.sector7.bailey.app.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.sector7.bailey.adapters.channel.http.HttpChannelAdapter;
import io.sector7.bailey.app.channel.ChannelPortRegistry;
import io.sector7.bailey.app.web.CallbackNotifier;
import io.sector7.bailey.core.port.ChannelPort;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.util.List;
import java.util.concurrent.Executors;

/** Modo cerebro, canal http (M1). Canais reais (WhatsApp) entram em M2. */
@Configuration
public class ChannelConfiguration {

    @Bean
    public ChannelPort httpChannelPort(ObjectMapper objectMapper) {
        return new HttpChannelAdapter(objectMapper);
    }

    @Bean
    public ChannelPortRegistry channelPortRegistry(List<ChannelPort> channelPorts) {
        return new ChannelPortRegistry(channelPorts);
    }

    /**
     * {@code @Nullable} de proposito (feature/channel-brain-callback-mode):
     * sem um segredo configurado nao ha como assinar a entrega de verdade -
     * MessagesController responde 501 pra reply_mode=callback em vez de
     * compor este bean com um segredo vazio. Executor de virtual threads
     * dedicado (nao o pool de requisicoes HTTP) - a entrega roda depois da
     * resposta 202 original ja ter sido enviada.
     */
    @Bean
    public @Nullable CallbackNotifier callbackNotifier(RestClient restClient, ObjectMapper objectMapper, Clock clock,
            @Value("${bailey.channel.callback.secret:}") String secret) {
        if (secret == null || secret.isBlank()) {
            return null;
        }
        return new CallbackNotifier(restClient, objectMapper, clock, secret, Executors.newVirtualThreadPerTaskExecutor());
    }
}
