package io.sector7.bailey.core.port;

import io.sector7.bailey.core.domain.ContactRef;
import io.sector7.bailey.core.domain.InboundMessage;
import io.sector7.bailey.core.domain.ReplyPart;

import java.util.List;

public interface ChannelPort {

    String kind();

    /** Normaliza o payload do provedor para o modelo canonico. */
    List<InboundMessage> parseWebhook(RawRequest request);

    /** Verifica a assinatura do provedor (ex.: X-Hub-Signature-256). */
    boolean verifyWebhook(RawRequest request);

    SendResult send(ContactRef to, List<ReplyPart> parts, SendContext ctx);

    ChannelCapabilities capabilities();
}
