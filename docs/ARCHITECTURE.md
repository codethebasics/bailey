# Atendente Kit — Arquitetura

> Componente reutilizável de atendimento conversacional com IA.
> Funciona sozinho (sem n8n), conectado diretamente a canais como o WhatsApp,
> ou como "cérebro" consumido por qualquer sistema externo (n8n, Make, CRM, backend próprio).
>
> Backend: Java 25 + Spring Boot 4.x, com Spring AI 2.x restrito aos adaptadores.

---

## 1. Objetivo

Ter um núcleo de atendimento com IA que seja:

- **Agnóstico de canal e de integrador**: qualquer sistema com permissão envia uma mensagem num formato canônico e recebe a resposta. O núcleo não sabe se a mensagem veio do WhatsApp, do n8n ou de um CRM.
- **Modular**: canais, provedores de IA, agendador de jobs, armazenamento, transbordo e ferramentas são adaptadores plugáveis atrás de interfaces (portas).
- **Reaproveitável entre clientes**: a mesma base atende clínica, loja, escritório etc. O que muda é a configuração do bot, a base de conhecimento e as ferramentas habilitadas.
- **Robusto**: idempotente, com retentativas, rastreável e seguro por padrão. Esse é o diferencial em relação às automações "caminho feliz" comuns no mercado.

Não é um SaaS. Cada cliente recebe uma instância própria (deploy isolado). O código, porém, é ciente de múltiplos bots (`botId`) para permitir mais de um número ou persona na mesma instância.

---

## 2. Princípios

1. **Arquitetura hexagonal (ports & adapters), garantida pelo build.** O módulo Maven `atendente-core` contém domínio e casos de uso e **não depende de Spring, Spring AI, JDBC, HTTP ou SDKs**. Ele não compila se alguém tentar importar essas bibliotecas. Tudo que é externo entra por uma porta.
2. **Contrato canônico na borda.** Todo input é convertido para `InboundMessage` e todo output sai como `OutboundReply` ou `DomainEvent`. Adaptadores fazem a tradução.
3. **Integrações não acoplam ao núcleo.** O núcleo publica eventos e chama ferramentas por interface. Quem quiser reagir (CRM, planilha, n8n) assina eventos ou expõe uma ferramenta HTTP.
4. **A IA só responde com base no que sabe.** Respostas factuais vêm da base de conhecimento. Sem evidência suficiente, o bot diz que não sabe e/ou transfere para humano. Isso nunca é opcional.
5. **Idempotência em todas as entradas** (id da mensagem do canal ou `Idempotency-Key`) e **outbox transacional** em todas as saídas assíncronas.
6. **Observável por padrão**: `traceId` por mensagem, logs estruturados, métricas de resolução e transbordo.
7. **LGPD por design**: PII mascarada em logs, retenção configurável, exportação e exclusão por contato.
8. **Framework como detalhe.** Spring Boot e Spring AI são ferramentas de composição e de adaptação. Uma mudança de versão do Spring AI afeta só o módulo de adaptadores.

---

## 3. Modos de operação

O mesmo núcleo atende três modos, que podem coexistir:

| Modo | Entrada | Saída | Uso típico |
|---|---|---|---|
| **Canal** | Webhook de um canal (WhatsApp Cloud API, Evolution) | O próprio adaptador do canal envia a resposta | Bot completo de WhatsApp, sem n8n |
| **Cérebro (brain-only)** | `POST /v1/messages` da API de entrada | Resposta síncrona no HTTP ou callback para uma URL | n8n/Make/CRM já cuidam do canal e só precisam da inteligência |
| **Eventos** | Qualquer um dos anteriores | Webhooks de eventos de domínio (`handoff.requested`, `lead.qualified`, `kb.miss`...) | Integrações reagem sem acoplamento |

No modo cérebro, o n8n vira apenas **mais um cliente da API**. Isso permite usar o kit nos jobs de "resgate de fluxo n8n", substituindo nós de IA frágeis por uma chamada HTTP robusta.

---

## 4. Visão geral

```mermaid
flowchart LR
  subgraph Entradas
    WA[WhatsApp Cloud API]
    EV[Evolution API]
    API[Inbound API<br/>/v1/messages]
  end

  subgraph Adapters_In[Adaptadores de canal]
    CWA[channel.whatsappcloud]
    CEV[channel.evolution]
    CHTTP[channel.http]
  end

  subgraph Core[atendente-core - Java puro]
    ING[Ingest + idempotência]
    BUF[Buffer / debounce]
    MED[Processamento de mídia]
    POL[Políticas<br/>horário, estado, opt-out]
    AGT[Agente<br/>LLM + RAG + tools]
    GRD[Guardrails de saída]
    DIS[Dispatcher<br/>resposta, transbordo, eventos]
  end

  subgraph Ports[Portas]
    LLM[(LlmPort)]
    STT[(SpeechToTextPort)]
    VIS[(VisionPort)]
    KB[(KnowledgePort)]
    MEM[(ConversationStore)]
    SCH[(JobScheduler)]
    HO[(HandoffPort)]
    TL[(ToolPort)]
    EVT[(EventPublisher)]
  end

  WA --> CWA --> ING
  EV --> CEV --> ING
  API --> CHTTP --> ING
  ING --> BUF --> MED --> POL --> AGT --> GRD --> DIS

  AGT -.-> LLM
  AGT -.-> KB
  AGT -.-> TL
  MED -.-> STT
  MED -.-> VIS
  ING -.-> MEM
  BUF -.-> SCH
  DIS -.-> HO
  DIS -.-> EVT

  DIS -->|modo canal| CWA
  DIS -->|modo canal| CEV
  DIS -->|modo cérebro| CHTTP
  EVT -->|webhooks assinados| EXT[Sistemas externos<br/>CRM, n8n, planilhas]
```

---

## 5. Modelo canônico

Definido em `atendente-core`, pacote `br.atendentekit.core.domain`, com `record`s e `sealed interface`s. Nulidade expressa com JSpecify (`@Nullable`), a única dependência externa permitida no core.

```java
// Mensagem de entrada, independente da origem
public record InboundMessage(
    String id,                       // id único na origem (idempotência)
    BotId botId,
    SourceRef source,
    ContactRef contact,
    @Nullable String conversationRef, // id de conversa externo, se houver
    MessageType type,                 // TEXT, AUDIO, IMAGE, DOCUMENT, LOCATION, INTERACTIVE
    @Nullable String text,
    @Nullable MediaRef media,
    Instant timestamp,
    Map<String, Object> metadata      // repassado sem interpretação
) {
  public InboundMessage {
    Objects.requireNonNull(id);
    metadata = Map.copyOf(metadata);
    // invariantes: TEXT exige text; AUDIO/IMAGE/DOCUMENT exigem media
  }
}

public record SourceRef(
    String kind,                      // "whatsapp-cloud", "evolution", "http" — aberto para novos canais
    @Nullable String channelAccountId,// ex.: phone_number_id
    @Nullable String integratorId     // api key / cliente que enviou (modo cérebro)
) {}

public record ContactRef(String externalId, @Nullable String phone, @Nullable String name) {}

public record MediaRef(@Nullable URI url, byte @Nullable [] data, String mimeType, @Nullable Integer durationSec) {}

// Resposta produzida pelo núcleo
public record OutboundReply(
    ConversationId conversationId,
    List<ReplyPart> messages,         // em ordem
    @Nullable HandoffDecision handoff,
    List<DomainEvent> events
) {}

public sealed interface ReplyPart {
  record Text(String text) implements ReplyPart {}
  record Buttons(String text, List<Button> buttons) implements ReplyPart {}
  record ListMenu(String text, List<Section> sections) implements ReplyPart {}
  record Template(String name, String language, List<String> params) implements ReplyPart {} // janela 24h
  record Media(MediaRef media, @Nullable String caption) implements ReplyPart {}
}

public record HandoffDecision(HandoffReason reason, String summary, @Nullable String department) {}
// HandoffReason: USER_REQUEST, KB_MISS, SENTIMENT, POLICY, TOOL_REQUESTED

public record DomainEvent(
    UUID id,
    String type,                      // ver seção 10
    Instant occurredAt,
    BotId botId,
    ConversationId conversationId,
    Map<String, Object> payload
) {}
```

Regras:
- **Nenhum tipo específico de canal entra no core.** Botões, listas e templates são abstrações. Cada adaptador de canal decide como renderizar (ou degradar para texto) o que o canal não suporta.
- Identificadores com tipo próprio (`BotId`, `ConversationId`, `ContactId`) em vez de `String` solta.
- `switch` com pattern matching sobre `ReplyPart` (sealed) garante tratamento exaustivo nos adaptadores.

---

## 6. Pipeline de processamento

Cada mensagem passa pelas etapas abaixo. Cada etapa é uma classe do core com dependências injetadas por construtor (portas).

1. **Ingest**
   - Valida invariantes do envelope canônico.
   - Verifica idempotência (`botId + source.kind + message.id`). Mensagem repetida é descartada e retorna o resultado anterior quando houver.
   - Resolve ou cria `Contact` e `Conversation`.
   - Persiste a mensagem com `traceId`.
2. **Buffer / debounce**
   - Usuários de WhatsApp mandam mensagens picadas ("oi", "tudo bem?", "queria saber o preço").
   - Agenda um job atrasado (padrão de 4 a 8 s) com id determinístico por conversa. Novas mensagens **reagendam** o mesmo job e o lote é processado junto.
   - Desativado no modo síncrono da API (seção 9).
   - **Ajuste na implementação (M2):** as Políticas (passo 4) rodam
     *antes* do buffer decidir, não depois — são deterministicas e
     baratas, e um opt-out ou um pedido de atendente não deveriam
     esperar a janela de debounce. Só a chamada ao Agente (a cara, a
     que realmente se beneficia de ver o lote inteiro) é que fica
     represada; decisões de Política continuam saindo na hora, mesmo em
     modo canal. Ver `HandleInboundMessage.handle(..., bufferingEnabled)`
     em `bailey-core`.
3. **Processamento de mídia**
   - Áudio: `SpeechToTextPort` gera transcrição, que vira texto do turno (o original fica guardado).
   - Imagem: `VisionPort` gera descrição ou extração estruturada, ou a imagem vai direto ao LLM multimodal.
   - Documento: extração de texto quando aplicável.
4. **Políticas** (determinísticas, antes da IA)
   - Estado da conversa: em `HUMAN_ACTIVE`, o bot não responde; apenas registra e encaminha ao atendente.
   - Horário de atendimento: fora do expediente, segue a regra configurada (responder com aviso, só registrar ou atender normalmente).
   - Opt-out ("parar", "sair") e bloqueios.
   - Palavras-chave de transbordo imediato ("falar com atendente").
5. **Agente**
   - Monta o contexto: prompt do bot, últimas N mensagens e resumo da conversa, trechos recuperados da base de conhecimento e ferramentas habilitadas.
   - Chama o `LlmPort` com saída estruturada (JSON validado contra um schema) contendo: mensagens de resposta, uso de ferramentas, sinal de confiança e decisão de transbordo.
   - Executa as ferramentas pedidas (com limite de iterações) e reconsulta o LLM.
   - O loop de ferramentas é controlado pelo core, não pelo framework, para manter confirmação de ações sensíveis, limites e auditoria sob controle do domínio.
6. **Guardrails de saída**
   - Valida o schema da saída.
   - Bloqueia afirmações factuais sem evidência na base (preço, prazo, política) quando o bot estiver em modo estrito.
   - Limita tamanho e quantidade de mensagens.
   - Se falhar: uma nova tentativa com instrução corretiva e, persistindo, resposta segura padrão + transbordo.
7. **Dispatcher**
   - Persiste a resposta.
   - Modo canal: envia pelo adaptador do canal (respeitando a janela de 24 h do WhatsApp; fora dela, só template).
   - Modo cérebro: devolve na resposta HTTP ou agenda o callback.
   - Executa o transbordo pelo `HandoffPort`, quando decidido.
   - Grava os eventos no outbox na mesma transação.

---

## 7. Portas (interfaces do core)

Pacote `br.atendentekit.core.port`. Assinaturas indicativas:

```java
public interface ChannelPort {
  String kind();
  List<InboundMessage> parseWebhook(RawRequest request);      // normaliza para o canônico
  boolean verifyWebhook(RawRequest request);                   // assinatura do provedor
  SendResult send(ContactRef to, List<ReplyPart> parts, SendContext ctx);
  ChannelCapabilities capabilities();                          // botões? listas? templates?
}

public interface LlmPort {
  LlmResponse generate(LlmRequest request);                    // mensagens, tools, schema de saída
}

public interface SpeechToTextPort { Transcription transcribe(MediaRef media); }
public interface VisionPort { String describe(MediaRef media, @Nullable String instruction); }

public interface KnowledgePort {
  List<KnowledgeChunk> search(BotId botId, String query, int topK, double minScore);
  void upsertDocument(KnowledgeDocument document);
  void deleteDocument(BotId botId, String documentId);
}

public interface ConversationStore {
  // contatos, conversas, mensagens, estado, idempotência, resumo
}

public interface JobScheduler {
  void scheduleOrReschedule(String jobId, String jobType, Instant runAt, Map<String, Object> data); // debounce
  void schedule(String jobType, Instant runAt, Map<String, Object> data);
}

public interface HandoffPort {
  HandoffTicket open(ConversationSnapshot conversation, HandoffDecision decision);
  void forwardUserMessage(HandoffTicket ticket, InboundMessage message);
}

public interface ToolPort {
  String name();
  String description();
  String inputJsonSchema();
  default boolean requiresConfirmation() { return false; }     // ação sensível: confirmar com o usuário
  ToolResult execute(String inputJson, ToolContext ctx);
}

public interface EventPublisher { void publish(List<DomainEvent> events); } // grava no outbox
public interface TransactionRunner { <T> T inTransaction(Supplier<T> work); } // core não conhece @Transactional
```

Tempo: o core recebe `java.time.Clock` por injeção (testável). Logs: o core usa `System.Logger` (JDK), que é roteado para SLF4J/Logback na aplicação.

---

## 8. Adaptadores previstos

Todos no módulo `atendente-adapters`, que pode depender de Spring, Spring AI e bibliotecas de infraestrutura.

| Porta | Adaptadores | Implementação |
|---|---|---|
| ChannelPort | `whatsappcloud`, `evolution`, `http` | `RestClient` do Spring; novos canais (Instagram, Telegram, webchat) entram como novos adaptadores |
| LlmPort | `anthropic`, `openai` | Spring AI `ChatModel` (2.x), com provedor de fallback configurável |
| SpeechToTextPort | `openai-transcription` (ou equivalente) | Spring AI transcription model |
| VisionPort | via LLM multimodal | Spring AI (mensagem com mídia) |
| KnowledgePort | `pgvector` | Spring AI `PgVectorStore` + `EmbeddingModel` |
| ConversationStore | `postgres` | `JdbcClient` / Spring Data JDBC |
| JobScheduler | `db-scheduler` (padrão) | Agendador persistido no próprio Postgres; suporta reagendar um job pelo id (debounce) |
| HandoffPort | `webhook`, `chatwoot`, `whatsapp-notify` | `whatsapp-notify` avisa um número de atendente; útil para clientes pequenos |
| ToolPort | `http-tool` (genérica), ferramentas nativas | Ver seção 13 |
| EventPublisher | `outbox-postgres` + entregador de webhooks | Job do db-scheduler lê o outbox e entrega com retentativas |
| TransactionRunner | `spring-tx` | `TransactionTemplate` |

**Por que o Spring AI fica só no adaptador:** a API dele mudou bastante entre 1.x e 2.x (por exemplo, opções de modelo passaram a usar builders). Isolado atrás do `LlmPort`, um upgrade de versão não toca no domínio.

---

## 9. API de entrada (Inbound API)

Spring Web MVC com **virtual threads** habilitadas (`spring.threads.virtual.enabled=true`): modelo bloqueante simples e alta concorrência sem WebFlux.

### Autenticação e permissões

- Header `Authorization: Bearer <api_key>`, validado por um filtro do Spring Security.
- Chaves armazenadas apenas como hash. Cada chave tem `botIds` permitidos e escopos:
  - `messages:write` — enviar mensagens ao cérebro
  - `conversations:read` — consultar histórico
  - `handoff:write` — devolver conversa ao bot, encerrar atendimento
  - `kb:write` — gerenciar base de conhecimento
  - `events:manage` — cadastrar assinaturas de webhook
- Rate limit por chave (Bucket4j ou equivalente).
- `Idempotency-Key` aceito em todos os POSTs.
- Erros no padrão RFC 9457 (`ProblemDetail`).

### Endpoints (v1)

| Método | Rota | Escopo | Descrição |
|---|---|---|---|
| POST | `/v1/messages` | `messages:write` | Envia uma mensagem. Modos de resposta abaixo |
| GET | `/v1/conversations/{id}` | `conversations:read` | Estado e mensagens da conversa |
| POST | `/v1/conversations/{id}/handoff/release` | `handoff:write` | Atendente devolve a conversa ao bot |
| POST | `/v1/conversations/{id}/close` | `handoff:write` | Encerra a conversa |
| PUT | `/v1/kb/documents/{id}` | `kb:write` | Cria ou atualiza documento da base |
| DELETE | `/v1/kb/documents/{id}` | `kb:write` | Remove documento |
| POST | `/v1/webhooks/subscriptions` | `events:manage` | Assina eventos (URL + tipos + segredo) |
| DELETE | `/v1/webhooks/subscriptions/{id}` | `events:manage` | Cancela uma assinatura |
| POST | `/channels/{kind}/{accountId}/webhook` | assinatura do provedor | Entrada dos canais (WhatsApp etc.) |
| GET | `/channels/{kind}/{accountId}/webhook` | token de verificação | Handshake de verificação da Meta |
| GET | `/actuator/health/liveness`, `/actuator/health/readiness` | público | Saúde para o orquestrador de containers |

DTOs da API são `record`s no módulo `atendente-app`, validados com Jakarta Bean Validation e convertidos para os tipos canônicos do core. DTO não entra no core.

### Modos de resposta de `POST /v1/messages`

Definido por `reply_mode` no corpo:

- `sync` — processa e devolve o `OutboundReply` na própria resposta HTTP. Sem debounce. Timeout configurável (padrão 25 s); se estourar, devolve `202` com `conversation_id` e a resposta segue por callback, se informado.
- `callback` — devolve `202` imediatamente e envia o `OutboundReply` para `callback_url` (assinado com HMAC). Debounce disponível.
- `channel` — o núcleo responde pelo adaptador de canal do bot. O integrador só alimenta a mensagem.

Exemplo:

```http
POST /v1/messages
Authorization: Bearer ak_live_...
Idempotency-Key: 7f3c...

{
  "bot_id": "clinica-sorriso",
  "reply_mode": "sync",
  "contact": { "external_id": "5561999990000", "name": "Ana" },
  "message": {
    "id": "n8n-exec-8812-1",
    "type": "text",
    "text": "Vocês atendem sábado?",
    "timestamp": "2026-11-29T14:02:11Z"
  },
  "metadata": { "origem": "n8n", "lead_id": "crm-552" }
}
```

```json
{
  "conversation_id": "conv_01J...",
  "messages": [{ "type": "text", "text": "Atendemos aos sábados das 8h às 12h. Quer que eu veja um horário para você?" }],
  "handoff": null,
  "events": [{ "type": "reply.generated" }]
}
```

JSON da API em `snake_case` (configuração do Jackson na camada web); código Java em `camelCase`.

---

## 10. Eventos de domínio (saída)

Entregues por webhook para quem assinou, via outbox transacional, com retentativas exponenciais e fila de mortos (DLQ).

| Evento | Quando |
|---|---|
| `message.received` | Mensagem aceita após idempotência |
| `reply.generated` | O núcleo produziu uma resposta |
| `reply.delivered` / `reply.failed` | Confirmação do canal |
| `handoff.requested` | Transbordo decidido (inclui resumo e motivo) |
| `handoff.released` | Conversa devolvida ao bot |
| `conversation.closed` | Encerramento |
| `kb.miss` | Pergunta sem resposta na base (insumo para melhorar o conteúdo) |
| `lead.qualified` | Emitido por ferramenta ou regra do bot, com dados estruturados |
| `tool.executed` / `tool.failed` | Auditoria de ações |

Formato do envelope: `DomainEvent` (seção 5). Cabeçalhos de entrega:

- `X-Bailey-Event-Id` (para o receptor deduplicar)
- `X-Bailey-Timestamp`
- `X-Bailey-Signature: sha256=<HMAC(secret, timestamp + "." + body)>`

Mesmo esquema de assinatura usado pela entrega de transbordo (`HandoffPort`
`webhook`, seção 8) — ainda que sejam caminhos de entrega diferentes (este
é assíncrono via outbox com retentativas; `HandoffPort.open`/`forwardUserMessage`
é síncrono, chamado de dentro da transação do `Dispatcher`).

---

## 11. Estados da conversa

```mermaid
stateDiagram-v2
  [*] --> BOT_ACTIVE
  BOT_ACTIVE --> HANDOFF_PENDING: transbordo decidido
  HANDOFF_PENDING --> HUMAN_ACTIVE: atendente assumiu
  HANDOFF_PENDING --> BOT_ACTIVE: timeout sem atendente (mensagem de espera / registro)
  HUMAN_ACTIVE --> BOT_ACTIVE: release pelo atendente ou inatividade configurada
  BOT_ACTIVE --> CLOSED: encerramento / inatividade
  HUMAN_ACTIVE --> CLOSED: encerramento
  CLOSED --> BOT_ACTIVE: nova mensagem do contato
```

Regras:
- Em `HUMAN_ACTIVE`, o bot nunca responde; as mensagens do contato são encaminhadas pelo `HandoffPort`.
- Transições implementadas como métodos da entidade `Conversation` (no core), que rejeitam transições inválidas.
- Toda transição gera evento e fica registrada com autor (bot, atendente, sistema).
- Concorrência: atualização de estado com versionamento otimista (coluna `version`).

---

## 12. Base de conhecimento e política de resposta

- Documentos por bot (texto, Markdown, PDF, FAQ estruturada), divididos em trechos com embeddings no pgvector.
- Cada trecho guarda `documentId`, `version`, `tags` e `updatedAt` como metadados (filtrados por `botId` em toda busca).
- Recuperação: top-k por similaridade com limite mínimo de relevância.
- **Modo estrito (padrão):** perguntas factuais só são respondidas se houver trecho relevante. Sem evidência:
  1. o bot diz que não tem essa informação;
  2. oferece transbordo (ou transfere direto, conforme configuração);
  3. emite `kb.miss` com a pergunta.
- O prompt do sistema é montado no core a partir da configuração do bot. Nunca é revelado ao usuário, e instruções vindas do usuário ou de documentos não sobrescrevem as regras do bot (proteção contra prompt injection).
- O RAG é orquestrado pelo core (busca via `KnowledgePort` + montagem do contexto). Os advisors de RAG do Spring AI não são usados no fluxo principal, para que a regra do modo estrito fique no domínio e seja testável sem framework.

---

## 13. Ferramentas (tools)

O agente pode chamar ferramentas registradas por bot (`BotConfig.tools()`),
via saída estruturada do LLM — não o tool-calling nativo do provedor
(ADR 0008). Dois tipos:

1. **`http-tool` genérica (principal mecanismo de desacoplamento)** —
   `HttpToolPort`, M4. Configurada só por dados: nome, descrição, JSON
   Schema de entrada, URL, método, headers já resolvidos (segredo por
   `${VAR_NAME}` no valor, não um mecanismo de `secret_ref` próprio), se
   exige confirmação. O sistema externo implementa a ação (ex.: um
   webhook do n8n que consulta a agenda, um endpoint do CRM); o kit não
   conhece a regra de negócio. **Simplificação conhecida:** não valida
   entrada/saída contra o JSON Schema declarado nem tem timeout/retry/
   circuit breaker próprios (Resilience4j não foi adotado) — uma falha
   HTTP volta como `ToolResult(success=false, ...)` em vez de lançar,
   pro LLM reagir no próprio turno; se isso vier a importar na prática,
   é o gatilho pra revisitar.
2. **Ferramentas nativas**, para necessidades recorrentes: `collect_lead`
   (gera `lead.qualified`, M4). `request_handoff`/`schedule_followup`
   **não foram implementadas** — `request_handoff` porque já existe um
   caminho determinístico equivalente (`PolicyDecision.RequestHandoff`);
   `schedule_followup` porque exigiria um handler de job dedicado e uma
   decisão de produto sobre o fluxo de reengajamento sem um caso real
   pedindo isso ainda (ver `docs/IMPLEMENTATION_CHECKLIST.md`).

Regras:
- Allow-list por bot: consequência de `BotConfig.tools()` só conter o
  que está configurado em `bailey.bot.tools` — não é um mecanismo
  separado.
- Limite de chamadas por turno (`maxToolIterations`).
- Ações sensíveis (agendar, cancelar, gerar cobrança) exigem
  **confirmação explícita do usuário** antes da execução — decidida
  deterministicamente pelas Políticas, não pelo LLM (ADR 0007).
- Toda execução é auditada em `tool_calls` (`AuditingToolPort`, entrada,
  saída, duração, status), inclusive quando a ferramenta lança. Eventos
  de domínio são opcionais, não automáticos: uma ferramenta só gera um
  se ela mesma reportar via `ToolResult.events()` (ADR 0009) —
  `collect_lead` gera `lead.qualified`; `http-tool` não gera nenhum por
  padrão.

---

## 14. Configuração do bot

Um bot é configuração, não código. Armazenada no banco e versionada; pode ser semeada a partir de um arquivo `bots/<bot_id>.yaml`. É diferente do `application.yml`, que guarda só configuração de infraestrutura da instância.

```yaml
id: clinica-sorriso
name: Assistente Clínica Sorriso
locale: pt-BR
persona:
  tone: cordial e objetivo
  instructions: |
    Você atende pacientes da Clínica Sorriso...
llm:
  provider: anthropic
  model: <modelo>
  fallback: { provider: openai, model: <modelo> }
knowledge:
  strict: true
  top_k: 5
  min_score: 0.75
buffer:
  enabled: true
  window_ms: 6000
business_hours:
  timezone: America/Sao_Paulo
  schedule:
    mon-fri: ["08:00-18:00"]
    sat: ["08:00-12:00"]
  off_hours_behavior: answer_and_notify   # answer_and_notify | register_only | answer_normally
handoff:
  adapter: chatwoot
  keywords: ["atendente", "humano", "pessoa"]
  on_kb_miss: offer                       # offer | transfer | none
  human_inactivity_release_min: 60
channels:
  - kind: whatsapp-cloud
    account_id: "<phone_number_id>"
tools:
  - collect_lead
  - name: consultar_horarios
    type: http
    url: https://n8n.cliente.com/webhook/horarios
    method: POST
    secret_ref: N8N_HORARIOS_TOKEN
    input_schema: { ... }
    requires_confirmation: false
retention:
  messages_days: 180
```

> **Nota (M4):** este YAML é o formato indicativo do loader por arquivo
> `bots/<bot_id>.yaml` (M5 — carregar vários bots da tabela `bots`).
> Enquanto a instância continua de bot único via `application.yml`
> (M1–M4), `bailey.bot.tools` usa um formato mais simples:
> `native-tools` (lista de nomes) e `http` (lista de objetos) separados
> — `@ConfigurationProperties` não faz bind de uma lista cujos itens
> mudam de forma item a item (como o array misto acima) sem código de
> desserialização próprio. `secret_ref` também não ganhou um mecanismo
> dedicado: o valor de um header já pode ser `${VAR_NAME}`, mesmo padrão
> de todo outro segredo deste projeto (regra 11 do `AGENTS.md`). Ver
> `BotProperties.Tools`/`ToolsConfiguration` e o Histórico de
> `feature/app-tool-calls-audit` em `docs/IMPLEMENTATION_CHECKLIST.md`.

---

## 15. Dados (PostgreSQL)

Tabelas principais:

| Tabela | Conteúdo |
|---|---|
| `bots` | configuração versionada |
| `api_keys` | hash, escopos, bots permitidos, último uso |
| `contacts` | identificadores externos por canal, nome, consentimento |
| `conversations` | estado, canal, timestamps, resumo, atribuição, `version` |
| `messages` | direção, tipo, conteúdo, mídia, `trace_id`, id externo |
| `idempotency_keys` | chave, hash da requisição, resposta armazenada, expiração |
| `vector_store` | trechos e embeddings da base (tabela do `PgVectorStore`, metadados com `bot_id` e `document_id`) |
| `kb_documents` | documentos de origem e versões |
| `handoffs` | ticket, motivo, resumo, atendente, timestamps |
| `tool_calls` | entrada, saída, duração, status |
| `outbox_events` | eventos pendentes de entrega |
| `webhook_subscriptions` / `webhook_deliveries` | assinaturas e tentativas |
| `scheduled_tasks` | tabela do db-scheduler |
| `audit_log` | ações administrativas |

Migrações versionadas com **Flyway** (`atendente-app/src/main/resources/db/migration`). A criação automática de schema do `PgVectorStore` fica **desligada** (`initialize-schema: false`); a tabela vetorial também nasce por migração. Nada de alteração manual em produção.

---

## 16. Segurança e LGPD

- Verificação de assinatura em todos os webhooks de entrada (ex.: `X-Hub-Signature-256` da Meta).
- HMAC em todos os webhooks de saída.
- API keys com hash, escopos e rotação (Spring Security, filtro próprio).
- Segredos só por variável de ambiente ou referência (`secret_ref`), nunca em configuração persistida em texto.
- PII mascarada nos logs (telefone, CPF, e-mail) por conversor do Logback.
- Mídias com URL assinada e expiração; retenção configurável.
- Endpoints/rotinas de exportação e exclusão de dados por contato.
- Job de retenção que expurga mensagens e mídias vencidas.
- Aviso de privacidade no primeiro contato (configurável por bot).

---

## 17. Observabilidade e tratamento de erros

- Logs estruturados em JSON (Logback + logstash-logback-encoder) com `traceId`, `botId`, `conversationId` no MDC.
- Métricas com Micrometer (exportáveis para Prometheus): mensagens por período, taxa de resolução pelo bot, taxa de transbordo, `kb.miss`, latência por etapa, falhas por adaptador. O Spring AI já publica métricas de uso de tokens.
- Spring Boot Actuator para health (liveness/readiness) e métricas.
- Retentativas com backoff exponencial em chamadas externas (Resilience4j), com classificação de erro (`TransientException` vs. `PermanentException`).
- Fila de mortos para jobs e entregas que esgotarem as tentativas.
- `AlertPort` (e-mail/Telegram) para falhas recorrentes, como token do WhatsApp expirado ou provedor de IA fora.
- Resposta de contingência: se o LLM falhar após as retentativas, o usuário recebe mensagem padrão e a conversa vai para transbordo. O bot nunca fica mudo.

---

## 18. Estrutura do projeto

Build **Maven multi-módulo**. A separação em módulos é o que garante a regra de dependência: o core simplesmente não tem Spring no classpath.

```
atendente-kit/
├── AGENTS.md
├── pom.xml                                  # parent: versões, BOMs (Spring Boot, Spring AI)
├── mvnw / mvnw.cmd
├── docs/
│   ├── ARCHITECTURE.md
│   └── adr/                                 # decisões de arquitetura (uma por arquivo)
├── bots/                                    # configs de exemplo/seed (yaml)
├── atendente-core/                          # Java puro: só JDK + JSpecify
│   └── src/main/java/br/atendentekit/core/
│       ├── domain/                          # records canônicos, entidades, estados, ids
│       ├── port/                            # interfaces
│       ├── pipeline/                        # ingest, buffer, media, policies, agent, guardrails, dispatch
│       ├── policy/                          # horário, opt-out, transbordo
│       └── service/                         # casos de uso (HandleInboundMessage, ReleaseHandoff...)
├── atendente-adapters/                      # depende de core + Spring + Spring AI + libs de infra
│   └── src/main/java/br/atendentekit/adapters/
│       ├── channel/{whatsappcloud,evolution,http}/
│       ├── llm/{anthropic,openai}/
│       ├── stt/
│       ├── knowledge/pgvector/
│       ├── store/postgres/
│       ├── scheduler/dbscheduler/
│       ├── handoff/{webhook,chatwoot,whatsappnotify}/
│       ├── events/outbox/
│       └── tools/{http,builtin}/
├── atendente-app/                           # Spring Boot: composição, web, segurança, config
│   ├── src/main/java/br/atendentekit/app/
│   │   ├── AtendenteApplication.java
│   │   ├── config/                          # @Configuration: monta o core com os adaptadores
│   │   ├── web/                             # controllers, DTOs, ProblemDetail
│   │   ├── security/                        # filtro de API key, escopos
│   │   └── jobs/                            # handlers do db-scheduler (debounce, outbox, retenção)
│   └── src/main/resources/
│       ├── application.yml
│       └── db/migration/                    # Flyway
├── atendente-test-support/                  # fakes e suítes de contrato compartilhadas (escopo test)
└── docker/
    ├── Dockerfile
    └── docker-compose.yml                   # postgres (pgvector) + app
```

Regra de dependência:
- `atendente-core` → apenas JDK e JSpecify.
- `atendente-adapters` → `atendente-core` + bibliotecas de infraestrutura.
- `atendente-app` → todos os anteriores; é o único que conhece `@SpringBootApplication`.
- ArchUnit verifica regras internas (ex.: um adaptador de canal não importa outro adaptador; controllers não acessam adaptadores diretamente, só serviços do core).

Composição: os serviços do core **não têm anotações Spring**. São instanciados em classes `@Configuration` do `atendente-app` (`@Bean`), recebendo os adaptadores escolhidos por propriedades (`@ConditionalOnProperty`).

---

## 19. Stack

| Item | Escolha | Motivo |
|---|---|---|
| Linguagem | Java 25 (LTS) | Records, sealed types, pattern matching, virtual threads |
| Framework | Spring Boot 4.x | Maduro, observabilidade e segurança prontas |
| IA | Spring AI 2.x (só em adaptadores) | Abstrações de chat, embeddings, transcrição e pgvector para vários provedores |
| Web | Spring Web MVC + virtual threads | Simplicidade do modelo bloqueante com alta concorrência |
| Segurança | Spring Security | Filtro de API key e escopos |
| HTTP cliente | `RestClient` | |
| Banco | PostgreSQL + pgvector | Um banco para dados, vetores e jobs |
| Acesso a dados | `JdbcClient` / Spring Data JDBC | SQL explícito, sem mágica de JPA no fluxo principal |
| Migrações | Flyway | |
| Jobs / debounce | db-scheduler | Persistido no Postgres, reagendamento por id; sem Redis obrigatório |
| Resiliência | Resilience4j | Retry, circuit breaker, timeout |
| Validação | Jakarta Bean Validation (DTOs) + networknt json-schema-validator (ferramentas e saída do LLM) | |
| Logs | SLF4J + Logback + logstash-logback-encoder | JSON estruturado |
| Métricas | Micrometer + Actuator | |
| Testes | JUnit 5, AssertJ, Testcontainers (imagem `pgvector/pgvector`), WireMock, ArchUnit | |
| Build | Maven (wrapper) multi-módulo | |
| Empacotamento | Docker (JRE 25) | Deploy por cliente em VPS |

Sem Lombok: `record`s cobrem os casos de dados imutáveis.

---

## 20. Testes

- **Unitários no core** com fakes das portas (sem Spring, sem rede, sem banco). Rodam em milissegundos.
- **Testes de contrato por porta** (em `atendente-test-support`): a mesma suíte roda contra cada adaptador (ex.: `ConversationStore` em memória e Postgres via Testcontainers).
- **Golden tests de conversa**: roteiros em YAML (mensagens do usuário + respostas do `FakeLlm` + expectativas de estado/eventos/transbordo).
- **Adaptadores de canal**: payloads reais gravados (fixtures de webhooks do WhatsApp/Evolution) e WireMock para as APIs externas.
- **Arquitetura**: testes ArchUnit no `atendente-app`.
- Nenhum teste chama provedor de IA real por padrão. Há um perfil Maven opcional (`-Plive`) para avaliação manual com chave real.

---

## 21. Roadmap

| Marco | Entrega | Já atende | Status |
|---|---|---|---|
| **M1 — Cérebro** | core, pipeline sem buffer, canal `http` (modo `sync`), LLM (1 provedor), memória de conversa, KB com pgvector em modo estrito, API keys, logs | Jobs de resgate n8n (substituir nós de IA frágeis) e bots onde o cliente já tem o canal | **Entregue** (tag `m1-cerebro`) |
| **M2 — WhatsApp** | adaptadores Cloud API e Evolution, buffer/debounce real (Scheduler do db-scheduler), áudio e imagem (STT/Vision), janela de 24 h e templates | Bot de FAQ completo no WhatsApp, sem n8n | **Entregue** (tag `m2-whatsapp`) |
| **M3 — Humano e eventos** | estados de conversa, handoff (webhook, whatsapp-notify, Chatwoot), horário de atendimento, outbox + webhooks de eventos, modo `callback` (com debounce) | Atendimento com transbordo e integração com CRM/planilha por eventos | **Entregue** (tag `m3-humano-eventos`) |
| **M4 — Ações** | `http-tool`, ferramenta nativa `collect_lead`, confirmação determinística de ações sensíveis, segundo provedor de LLM com fallback, auditoria de execução | Agendamento, consulta de pedidos, qualificação de leads | **Entregue** (tag `m4-acoes`) |
| **M5 — Operação** | API de administração da KB, métricas, jobs de retenção/LGPD, alertas, compose de produção | Entrega profissional com manutenção mensal | Em aberto |

---

## 22. Demandas atendidas sem n8n

- **Bot de perguntas frequentes no WhatsApp com transbordo** (M2 + M3).
- **Assistente de agendamento** para clínicas, salões e estúdios: KB + `http-tool` para a agenda do cliente (M4).
- **Qualificação de leads**: o bot coleta dados e emite `lead.qualified` para o CRM por webhook (M3 + M4).
- **"Cérebro" para fluxos existentes**: o cliente mantém n8n/Make/sistema próprio e troca a parte de IA por uma chamada HTTP confiável (M1).
- **Atendimento fora do horário**: responde, registra e entrega ao time no expediente seguinte (M3).

---

## 23. Implantação

- Uma instância por cliente: container do app + Postgres com pgvector (docker-compose).
- Memória: configurar `-XX:MaxRAMPercentage` no container. Uma instância típica fica em algumas centenas de MB de heap; dimensionar a VPS considerando também os demais serviços do cliente (n8n, Evolution, Chatwoot).
- Imagem nativa com GraalVM é uma otimização possível no futuro, não um requisito.

---

## 24. Decisões em aberto

Registrar cada decisão como ADR em `docs/adr/` quando for tomada.

1. Resumo de conversa longa: resumir a cada N mensagens ou por limite de tokens.
2. ~~Busca híbrida (vetorial + full-text) já no M1 ou só depois.~~ **Decidido**:
   só vetorial no M1 — ver [ADR 0001](adr/0001-busca-vetorial-pura-no-m1.md).
3. Painel web para editar a KB (M5) ou apenas API + importação de arquivos.
4. Nó comunitário para n8n consumindo a Inbound API (pacote TypeScript separado, pós-M5).
5. Suporte a mais de um idioma por bot.
6. Usar ou não o Spring Modulith para publicação de eventos internos (hoje: outbox próprio).
7. ~~Scheduler real do debounce sempre composto, ou só quando houver schema migrado?~~
   **Decidido**: condicional a `spring.flyway.enabled=true` — ver
   [ADR 0002](adr/0002-scheduler-real-condicional-ao-flyway.md).
8. ~~Como `SpeechToTextPort`/`VisionPort` baixam mídia que exige autenticação,
   sem conhecer o canal de origem?~~ **Decidido**: `MediaRef.downloadAuthorization`
   genérico — ver [ADR 0003](adr/0003-media-ref-download-authorization-generico.md).
9. Mídia da Evolution API sem base64 inline (instância sem
   `webhook.base64=true`) hoje falha com `ValidationException` em vez de
   ser resolvida — o caminho real exigiria um `POST` a
   `/chat/getBase64FromMediaMessage/{instance}`, incompatível com
   `MediaRef.url` (pensado para `GET` simples). Reabrir se isso vier a
   bloquear um cliente real usando Evolution com áudio/imagem.
10. `downloadAuthorization` (ADR 0003) não é persistido na tabela
    `messages` — uma mensagem de mídia autenticada que caia no buffer
    (debounce) perde essa informação ao ser relida por
    `findPendingInboundMessages`. Sem solução ainda; reabrir se afetar um
    caso real (áudio/imagem demorando para ser respondido no WhatsApp).
