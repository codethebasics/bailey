package io.sector7.bailey.adapters.tools.http;

import io.sector7.bailey.core.port.ToolContext;
import io.sector7.bailey.core.port.ToolPort;
import io.sector7.bailey.core.port.ToolResult;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.Map;
import java.util.Objects;

/**
 * {@code http-tool} genérica (ARCHITECTURE.md seção 13): configurada só por
 * dados - nome, descrição, JSON Schema de entrada, URL, método, headers já
 * resolvidos (quem compõe esta classe, bailey-app, resolve {@code secret_ref}
 * antes; o adapter nunca lida com uma referência, só com o valor) e se exige
 * confirmação. O sistema externo implementa a regra de negócio; este adapter
 * só repassa a chamada.
 *
 * <p>Timeout não é parâmetro desta classe: fica embutido no {@link RestClient}
 * que quem compõe injeta (um por ferramenta, se precisar de timeouts
 * diferentes) - mesmo padrão de outros adapters deste projeto que recebem um
 * {@code RestClient} já configurado em vez de montar o próprio.
 *
 * <p>Ao contrário de {@code WebhookHandoffPort}/{@code WebhookDeliveryJob}
 * (que lançam {@code TransientException}/{@code PermanentException} porque
 * rodam dentro da transação do {@code Dispatcher}, com re-tentativa via
 * job), uma falha aqui NÃO deve propagar: isso aconteceria no meio do loop
 * de ferramentas do {@code Agent}, sem nenhuma rede de segurança - por isso
 * falhas viram um {@link ToolResult} com {@code success=false}, pro LLM
 * reagir no próprio turno (pedir desculpa, oferecer transbordo etc.).
 */
public final class HttpToolPort implements ToolPort {

    private final String name;
    private final String description;
    private final String inputJsonSchema;
    private final String url;
    private final HttpMethod method;
    private final Map<String, String> headers;
    private final boolean requiresConfirmation;
    private final RestClient restClient;

    public HttpToolPort(String name, String description, String inputJsonSchema, String url, HttpMethod method,
                         Map<String, String> headers, boolean requiresConfirmation, RestClient restClient) {
        this.name = Objects.requireNonNull(name, "name");
        this.description = Objects.requireNonNull(description, "description");
        this.inputJsonSchema = Objects.requireNonNull(inputJsonSchema, "inputJsonSchema");
        this.url = Objects.requireNonNull(url, "url");
        this.method = Objects.requireNonNull(method, "method");
        this.headers = Map.copyOf(headers);
        this.requiresConfirmation = requiresConfirmation;
        this.restClient = Objects.requireNonNull(restClient, "restClient");
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String description() {
        return description;
    }

    @Override
    public String inputJsonSchema() {
        return inputJsonSchema;
    }

    @Override
    public boolean requiresConfirmation() {
        return requiresConfirmation;
    }

    @Override
    public ToolResult execute(String inputJson, ToolContext ctx) {
        Objects.requireNonNull(inputJson, "inputJson");
        Objects.requireNonNull(ctx, "ctx");

        try {
            String response = restClient.method(method)
                    .uri(url)
                    .headers(h -> headers.forEach(h::add))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(inputJson)
                    .retrieve()
                    .body(String.class);
            return new ToolResult(true, response == null ? "{}" : response, null);
        } catch (RestClientResponseException e) {
            return new ToolResult(false, "{}", "Ferramenta \"" + name + "\" respondeu " + e.getStatusCode());
        } catch (RestClientException e) {
            return new ToolResult(false, "{}", "Falha ao chamar a ferramenta \"" + name + "\": " + e.getMessage());
        }
    }
}
