package io.sector7.bailey.app.channel;

import io.sector7.bailey.core.port.ChannelPort;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Todo ChannelPort registrado como bean, chaveado por kind() - usado tanto
 * por ChannelWebhookController (webhook de entrada) quanto por
 * ProcessBufferedTurnHandler (despacho apos o debounce). Extraido dos dois
 * para nao duplicar o Map<String, ChannelPort> em cada lugar.
 */
public final class ChannelPortRegistry {

    private final Map<String, ChannelPort> byKind;

    public ChannelPortRegistry(List<ChannelPort> channelPorts) {
        Objects.requireNonNull(channelPorts, "channelPorts");
        this.byKind = channelPorts.stream().collect(Collectors.toMap(ChannelPort::kind, Function.identity()));
    }

    public Optional<ChannelPort> find(String kind) {
        return Optional.ofNullable(byKind.get(kind));
    }
}
