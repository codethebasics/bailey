package io.sector7.bailey.app.web;

import io.sector7.bailey.app.observability.ObservabilityFilter;
import io.sector7.bailey.core.port.RawRequest;
import jakarta.servlet.http.HttpServletRequest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Extrai RawRequest/traceId de um HttpServletRequest - compartilhado entre MessagesController e ChannelWebhookController. */
final class ServletRawRequests {

    private ServletRawRequests() {
    }

    static RawRequest rawRequestOf(HttpServletRequest request) {
        return new RawRequest(headersOf(request), bodyOf(request));
    }

    static String traceIdOf(HttpServletRequest request) {
        // ObservabilityFilter preenche este atributo (e o MDC) em todo request real; o fallback so
        // existe para testes de slice (@WebMvcTest) que nao registram o filtro.
        Object attribute = request.getAttribute(ObservabilityFilter.TRACE_ID_ATTRIBUTE);
        return attribute != null ? attribute.toString() : UUID.randomUUID().toString();
    }

    private static byte[] bodyOf(HttpServletRequest request) {
        try {
            return request.getInputStream().readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Falha ao ler o corpo da requisicao", e);
        }
    }

    private static Map<String, String> headersOf(HttpServletRequest request) {
        Map<String, String> headers = new LinkedHashMap<>();
        Enumeration<String> names = request.getHeaderNames();
        if (names == null) {
            return Collections.emptyMap();
        }
        while (names.hasMoreElements()) {
            String name = names.nextElement();
            headers.put(name, request.getHeader(name));
        }
        return headers;
    }
}
