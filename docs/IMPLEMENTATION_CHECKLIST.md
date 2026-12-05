# Atendente Kit — Checklist de implementação

> Documento de apoio para retomar o trabalho caso a sessão/contexto seja perdido.
> Reflete o estado real do código nesta branch (`develop`).
> Leia junto com `AGENTS.md` (raiz) e `docs/ARCHITECTURE.md`.
>
> **Localização canônica**: este arquivo vive em `docs/IMPLEMENTATION_CHECKLIST.md`
> dentro do próprio repositório. Era mantido em `c:\dev\portfolio\docs` fora do
> projeto; a partir de 2026-11-29 esse arquivo externo só tem um ponteiro para
> aqui — toda edição passa a ser feita nesta cópia versionada com o código.

## Regra de processo

**Cada item não marcado deste checklist é implementado em uma branch própria**,
criada a partir de `develop`: `feature/<nome-descritivo>` (slug sugerido ao lado
de cada item). **A branch é criada antes da primeira edição de arquivo** — não
depois, como correção. Ao concluir: merge `--no-ff` em `develop`, branch
apagada. Não pular marcos futuros (ver seção "Roadmap" do `AGENTS.md`) —
terminar o item atual, com teste, antes de abrir o próximo.

Abordagem: **TDD** para código novo no `core` (teste antes da implementação,
contra fakes). Ordem de implementação é de dentro para fora (hexagonal):
pipeline do `core` primeiro, depois adaptadores de infraestrutura, depois a
camada web/segurança.

**Este documento é atualizado na mesma sessão em que o item é concluído** —
nunca depois, como tarefa separada. Isso inclui marcar o checkbox e escrever
a entrada em "Histórico de implementação" (motivo + o que resolve). Um item
só é considerado concluído quando o documento também reflete isso.

**O resumo (o que foi feito + qual problema resolve) só é entregue ao
concluir e commitar um item do checklist** — não a cada instrução ou passo
intermediário (ex.: criar branch, apagar branch, mergear). O mesmo texto é a
base da entrada em "Histórico de implementação" abaixo — não são dois
resumos diferentes.

---

## 1. Fundação (concluído)

- [x] Estrutura multi-módulo Maven (`bailey-core`, `bailey-adapters`,
      `bailey-app`, `bailey-test-support`) — `feature/config`
- [x] Domínio canônico (records/sealed interfaces, seção 5 do
      `ARCHITECTURE.md`) em `bailey-core`
- [x] Portas do core (interfaces, seção 7) em `bailey-core`
- [x] ArchUnit travando a pureza do core (sem Spring/Jackson/JDBC)
- [x] Testes unitários dos invariantes do domínio e das portas com validação
      — `feature/unit-tests`

## 2. Core — pipeline de casos de uso (próximo)

- [x] Definir os métodos concretos de `ConversationStore` (hoje é interface
      marcadora): idempotência, CRUD de contato/conversa, estado,
      versionamento otimista — `feature/conversation-store-contract`.
      Entidades `Contact` e `Conversation`/`ConversationState` (com
      transições válidas e `OptimisticLockException`) adicionadas ao core,
      cobertas por TDD.
- [x] Fakes em `bailey-test-support` (`FakeConversationStore`, `FakeLlm`,
      `FakeKnowledgePort`, `FakeEventPublisher`, `FakeJobScheduler`,
      `FakeHandoffPort`) — `feature/test-support-fakes`
- [x] **Ingest**: valida envelope, verifica idempotência
      (`botId + source.kind + message.id`), resolve/cria `Contact` e
      `Conversation`, persiste com `traceId` — `feature/pipeline-ingest`
- [x] **Policies**: estado `HUMAN_ACTIVE` (bot não responde), horário de
      atendimento, opt-out, palavras-chave de transbordo imediato —
      `feature/pipeline-policies`
- [x] **Agent**: monta contexto (persona + histórico + KB + tools), chama
      `LlmPort`, loop de ferramentas com limite de iterações, modo estrito de
      KB — `feature/pipeline-agent`
- [x] **Guardrails**: valida schema de saída, bloqueia afirmação factual sem
      evidência, limita tamanho/quantidade de mensagens, retry com instrução
      corretiva — `feature/pipeline-guardrails`
- [x] **Dispatcher**: persiste resposta, executa handoff, grava eventos no
      outbox na mesma transação — `feature/pipeline-dispatcher`. Escopo
      desta rodada é só o modo cérebro (M1); o envio por `ChannelPort`
      (modo canal) fica para quando o canal WhatsApp existir (M2) — ver
      histórico abaixo.
- [x] Caso de uso `HandleInboundMessage` orquestrando o pipeline completo
      (Ingest → Policies → Agent → Guardrails → Dispatcher) —
      `feature/handle-inbound-message`
- [x] Buffer/debounce — **implementado em M2** (era deliberadamente
      adiado no M1 — ver seção 6 abaixo) — `feature/pipeline-buffer`

## 3. Adapters — infraestrutura concreta

- [x] Migração Flyway inicial: `bots`, `contacts`, `conversations`,
      `messages`, `idempotency_keys` — `feature/flyway-initial-schema`
      (feita antes do adapter abaixo: o adapter precisa das tabelas existirem)
- [x] `ConversationStore` via Postgres (`JdbcClient`) —
      `feature/adapter-postgres-store`
- [x] `LlmPort` via Anthropic (Spring AI) — `feature/adapter-llm-anthropic`
- [x] `KnowledgePort` via pgvector — `feature/adapter-knowledge-pgvector`
- [x] `EventPublisher` via outbox Postgres — `feature/adapter-outbox`
- [x] `TransactionRunner` via `TransactionTemplate` —
      `feature/adapter-transaction-runner`
- [x] `ChannelPort` modo `http` (síncrono) para `POST /v1/messages` —
      `feature/adapter-channel-http`
- [x] **(item novo, não estava na lista original)** `HandoffPort` mínimo
      (só loga o ticket via SLF4J, não entrega nada) — necessário para o
      `Dispatcher` conseguir instanciar quando houver `HandoffDecision`.
      Entrega real (webhook/Chatwoot/whatsapp-notify, HMAC, retentativa) é
      M3 ("transbordo" no roadmap do `AGENTS.md`) — não antecipar.
      `feature/adapter-handoff-stub`
- [ ] **(item novo)** `JobScheduler` — **sem adapter necessário para M1**:
      nada no caminho síncrono (`reply_mode: sync`) usa buffer/debounce ou
      callback agendado; ambos são M2/M3. Não criar bean nenhum até que
      algo realmente precise dele — registrado aqui só para não parecer
      um esquecimento.

## 4. App — API, segurança, observabilidade

- [x] **(item novo)** Configuração de bot para M1: um único bot por
      instância, via `@ConfigurationProperties` lendo `application.yml`
      (persona, modo estrito, limites de KB/guardrails, horário,
      palavras-chave de transbordo) — monta o `BotConfig` do core. Carregar
      de verdade da tabela `bots` (múltiplos bots, versionado) é M5
      ("administração da base" no roadmap) — não antecipar para M1.
      `feature/bot-config-m1`
- [x] DTOs + controller `POST /v1/messages` (modo `sync`; `callback` e
      `channel` respondem claramente "não implementado ainda", não
      silenciosamente) — `feature/api-messages-endpoint`
- [x] Spring Security: filtro de API key (hash, escopos, `botIds`
      permitidos) — `feature/security-api-key`
- [x] Tabela `api_keys` + migração Flyway — `feature/flyway-api-keys`
- [x] Rate limit por chave (Bucket4j) — `feature/api-rate-limit`
- [x] Erros no padrão RFC 9457 (`ProblemDetail`) —
      `feature/api-problem-details`
- [x] Logging estruturado real: MDC (`traceId`, `botId`, `conversationId`) +
      mascaramento de PII no Logback — `feature/observability-logging`
- [x] `application.yml` de produção (datasource real, segredos via env) —
      `feature/infra-datasource-config`
- [x] Validar `docker-compose` local de ponta a ponta —
      `feature/infra-docker-validation`
- [x] **(item novo, pós-tag `m6-provisionamento`)** `BotBootstrap`:
      `bots` nunca teve nenhum mecanismo de seed — achado rodando o
      smoke test real de `docs/PROVISIONING_RUNBOOK.md` contra
      `docker-compose`, a primeira mensagem de uma instância nova
      falhava com violação de FK antes de qualquer conversa existir —
      `feature/app-bot-bootstrap`

## 5. Entrega do marco M1 (Cérebro)

- [x] Teste de ponta a ponta do modo cérebro síncrono com Testcontainers
      (Postgres + pgvector reais, `LlmPort` fake ou `-Plive` manual) —
      `feature/e2e-m1-sync`
- [x] Revisar `AGENTS.md`/`ARCHITECTURE.md`: marcar M1 como entregue, abrir
      decisões em aberto (seção 24) relevantes como ADR em `docs/adr/`
- [x] Criar a tag `m1-cerebro` (ver "Tags de entrega" abaixo)

---

## 6. M2 — Core: pipeline de buffer/debounce e mídia

Portas (`JobScheduler`, `SpeechToTextPort`, `VisionPort`) e pastas de
adapter já existem desde o scaffold inicial (`feature/config`), vazias.
M2 é escrever o conteúdo. Ordem de dentro para fora, como no M1: passo de
pipeline primeiro (testável com fakes), adapter real depois.

- [x] `Buffer` (novo passo do pipeline, entre Ingest e Políticas):
      agenda/reagenda um job de debounce por conversa via `JobScheduler`
      (ARCHITECTURE.md seção 6.2 — padrão de 4 a 8 s); **desativado** em
      `reply_mode: sync` (seção 9) — o modo cérebro continua processando
      direto, sem lote — `feature/pipeline-buffer`
- [x] Processamento de mídia (novo passo do pipeline, antes do Agente):
      áudio vira texto via `SpeechToTextPort`; imagem vira descrição via
      `VisionPort` ou segue direto pro LLM multimodal — `feature/pipeline-media`

## 7. M2 — Adapters: WhatsApp Cloud API e infraestrutura de job

- [x] `JobScheduler` real sobre `db-scheduler` + migração Flyway para a
      tabela que a biblioteca espera — `feature/adapter-job-scheduler`
- [x] `WhatsAppCloudChannelAdapter`: `parseWebhook` (payload da Meta →
      `InboundMessage`), `verifyWebhook` (assinatura HMAC), `send` de
      mensagem de texto livre — `feature/adapter-channel-whatsappcloud`
- [x] `send()` respeitando a janela de 24 h (mensagem livre dentro da
      janela desde a última mensagem do contato; só `template` fora
      dela) — `feature/channel-whatsapp-24h-window`
- [x] `SpeechToTextPort` via `openai-transcription` (ou equivalente) —
      `feature/adapter-stt-openai`
- [x] `VisionPort` via modelo multimodal — `feature/adapter-vision`

## 8. M2 — App: endpoint de canal e configuração

- [x] Endpoint `POST /channels/{kind}/{accountId}/webhook` (entrada real
      de canal, distinto de `/v1/messages`) + wiring na composição —
      `feature/channel-webhook-endpoint`
- [x] Configuração de credenciais do WhatsApp Cloud API (token, phone
      number id, verify token) via `application.yml`/env —
      `feature/channel-config-whatsappcloud`
- [x] Debounce de verdade: `Scheduler` real do db-scheduler (polling +
      handler registrado) + metodo de leitura das mensagens pendentes da
      conversa no `ConversationStore` (so existe `appendMessage`, escrita)
      + handler que monta o turno combinado e chama
      `HandleInboundMessage.processBufferedTurn` — **antes da tag
      `m2-whatsapp`** (ver Histórico de `feature/channel-webhook-endpoint`
      — decisão deliberada de adiar, `bufferingEnabled=false` por ora) —
      `feature/pipeline-buffer-scheduler-real`

## 9. M2 — Adapters: canal Evolution

- [x] `EvolutionChannelAdapter`, mesmo contrato `ChannelPort` do
      WhatsApp Cloud API (prova que a abstração de canal aguenta um
      segundo provedor sem mudar o core) — `feature/adapter-channel-evolution`
- [x] **(item novo, pós-tag `m2-whatsapp`)** Composição real em
      `bailey-app`: o adaptador existia e tinha teste de contrato desde
      o item acima, mas nenhum `@Bean`/propriedade o ligava numa
      instância (achado ao escrever `docs/INTEGRATION_GUIDE.md`) —
      `feature/app-evolution-channel-config`

## 10. Entrega do marco M2 (WhatsApp)

- [x] Teste de ponta a ponta de um fluxo de FAQ completo via webhook do
      WhatsApp (Testcontainers, `LlmPort` fake ou `-Plive` manual) —
      `feature/e2e-m2-whatsapp`
- [x] Revisar `AGENTS.md`/`ARCHITECTURE.md`: marcar M2 como entregue,
      abrir decisões em aberto relevantes como ADR
- [x] Criar a tag `m2-whatsapp` (ver "Tags de entrega" abaixo)

---

## 11. M3 — Core: timeout de handoff e novos casos de uso

Estados (`ConversationState`), handoff por palavra-chave (`Policies` →
`PolicyDecision.RequestHandoff`) e horário de atendimento (`BusinessHours`)
já existem desde M1/M2. O que falta no core é o que depende de haver
entrega real de transbordo (seções 12–13) e dos dois casos de uso que os
novos endpoints de API vão expor.

- [x] `HandoffTimeout` (novo passo do pipeline, mesmo padrão do
      `Buffer`/debounce): `Dispatcher` agenda, ao abrir um transbordo, um
      job `release_handoff_timeout` via `JobScheduler` (ARCHITECTURE.md
      seção 11). `ReleaseHandoff` (caso de uso novo): devolve a conversa
      pro bot (`HANDOFF_PENDING`/`HUMAN_ACTIVE` → `BOT_ACTIVE`), emite
      `handoff.released` — usado tanto pelo handler real do timeout
      (seção 14, quando o job dispara) quanto pela liberação manual via
      API (seção 14); nenhum cancelamento explícito de job é necessário
      — o handler do timeout confere o estado atual da conversa antes de
      agir e não faz nada se já não estiver mais em `HANDOFF_PENDING` (um
      humano já assumiu ou já foi liberada) — `feature/pipeline-handoff-timeout`
- [x] `CloseConversation` (caso de uso novo): encerra a conversa
      (→ `CLOSED`), emite `conversation.closed` — `feature/pipeline-close-conversation`

## 12. M3 — Adapters: entrega real de transbordo

`HandoffPort` já é chamado de verdade pelo `Dispatcher`; hoje o único
adapter é `LoggingHandoffPort` (só loga). Esta seção substitui/complementa
isso com entrega de fato, selecionável por configuração do bot.

- [x] `WebhookHandoffPort`: `open`/`forwardUserMessage` via `POST`
      assinado (HMAC, mesmo padrão de `X-Bailey-Signature` usado na
      entrega de eventos da seção 13), configurado por propriedade de
      instância (`bailey.handoff.adapter`/`bailey.handoff.webhook.*`,
      mesmo padrão de seleção único-bean do `WhatsAppCloudChannelAdapter`
      — M1: um bot por instância, ARCHITECTURE.md seção 14) —
      `feature/adapter-handoff-webhook`
- [x] `WhatsAppNotifyHandoffPort`: notifica um número humano via
      `ChannelPort` já existente (Cloud API/Evolution) — `feature/adapter-handoff-whatsapp-notify`
- [x] `ChatwootHandoffPort`: cria contato/conversa no Chatwoot via API
      real e encaminha as mensagens — `feature/adapter-handoff-chatwoot`
- [x] Rotear mensagens recebidas durante `HANDOFF_PENDING`/`HUMAN_ACTIVE`
      para `HandoffPort.forwardUserMessage` em vez de só silenciar
      (`Policies`/`HandleInboundMessage` hoje retornam `BlockSilently` e
      não chamam nada — AGENTS.md regra 9 ainda vale para a *resposta*
      do bot, mas a mensagem do usuário precisa chegar a quem assumiu).
      Exige persistir o `HandoffTicket` por conversa (migração Flyway
      para a tabela `handoffs`, ARCHITECTURE.md seção 15, e um novo
      método em `ConversationStore`) — gap identificado ao desenhar
      `feature/adapter-handoff-webhook`, não coberto por nenhum item
      anterior — `feature/pipeline-forward-to-handoff`

## 13. M3 — Adapters: entrega de eventos (webhooks de integração)

Outbox (`EventPublisher`/`PostgresOutboxEventPublisher`, tabela
`outbox_events`) já escreve eventos de verdade desde M1; falta o job que
lê os eventos pendentes e entrega por HTTP a quem assinou.

- [x] Endpoint `POST /v1/webhooks/subscriptions` (cadastro de assinatura
      por bot/tipos de evento — só o que o ARCHITECTURE.md seção 9
      documenta; listar/remover ficam para quando houver necessidade
      real) — migração `webhook_subscriptions` incluída aqui (precisa
      existir para o endpoint funcionar) — `feature/channel-webhook-subscriptions-api`
- [x] Endpoint `DELETE /v1/webhooks/subscriptions/{id}` (mesmo escopo
      `events:manage` do `POST` acima) — a necessidade real do item
      anterior apareceu: integração com cliente (Blobfish) removendo um
      agente do lado dele deixava a assinatura órfã do lado da Bailey
      pra sempre, sem jeito de cancelar; `204` se existia e foi
      cancelada, `404` se o `id` não existe (idempotente) —
      `feature/webhook-subscription-delete`
- [x] Migração Flyway para `webhook_deliveries` (ARCHITECTURE.md seção 15)
      — parte de `feature/adapter-webhook-delivery`
- [x] Job de entrega (`Scheduler`/db-scheduler, mesmo padrão do buffer):
      lê `outbox_events` pendentes, casa com `webhook_subscriptions`,
      assina (`X-Bailey-Event-Id`/`X-Bailey-Timestamp`/`X-Bailey-Signature`),
      entrega via `POST`, retentativa exponencial, move pra DLQ após o
      limite — `feature/adapter-webhook-delivery`

## 14. M3 — App: API de transbordo manual e modo `callback`

- [x] Endpoints `POST /v1/conversations/{id}/handoff/release` e
      `POST /v1/conversations/{id}/close`, gated pelo escopo de API key
      `handoff:write` (os dois — ARCHITECTURE.md seção 9, não
      `events:manage`; escopo já existe no modelo de `ApiKey` — é texto
      livre, não um enum) — `feature/channel-handoff-api`
- [x] Modo `callback` do canal cérebro: `reply_mode: callback` responde
      `202` imediato e entrega a resposta depois via `POST` assinado para
      `callback_url` (por requisição, não `BotConfig` — detalhes como
      segredo por instância e ausência de retentativa não estavam
      documentados em `ARCHITECTURE.md`, decididos ao implementar; ver
      Histórico) — `feature/channel-brain-callback-mode`
- [x] Debounce de verdade no modo `callback` (ARCHITECTURE.md seção 9 já
      prometia "Debounce disponível", mas `deliverAsync` chamava o
      pipeline sempre com `bufferingEnabled=false` — divergência
      descoberta e corrigida; ver Histórico) — addendum de
      `feature/channel-brain-callback-mode`

## 15. Entrega do marco M3 (Humano e eventos)

- [x] Teste de ponta a ponta: pedido de transbordo real (palavra-chave →
      `HANDOFF_PENDING` → entrega por um adapter real) + evento de outbox
      entregue por webhook assinado + `reply_mode: callback` — `feature/e2e-m3-humano-eventos`
- [x] Revisar `AGENTS.md`/`ARCHITECTURE.md`: marcar M3 como entregue,
      abrir decisões em aberto relevantes como ADR — `AGENTS.md`
      (roadmap) e `docs/ARCHITECTURE.md` (tabela de marcos) atualizados;
      ADRs `0004` (HandoffTicket.id reaproveita id externo), `0005`
      (jsonb em vez de array Postgres) e `0006` (callback_url por
      requisição, segredo por instância)
- [x] Criar a tag `m3-humano-eventos` (ver "Tags de entrega" abaixo)

---

## 16. M4 — Core: confirmação de ações sensíveis

> **Achado ao planejar**: o loop de ferramentas do `Agent`
> (`ToolPort`/`ToolCallRequest`/`ToolResult`, `maxToolIterations`) já existe
> desde o M1, adiantado — mas é código adormecido: `AnthropicLlmPort` nunca
> passa `request.tools()` pro LLM nem preenche `LlmResponse.toolCalls()`
> (sempre vazio). E mesmo o loop que já existe não fecha o ciclo de
> confirmação: uma ferramenta com `requiresConfirmation()=true` nunca é
> executada, nem depois do usuário responder "sim" ao convite do LLM — não
> há estado que ligue a pergunta à resposta. Decisão tomada com o usuário:
> confirmação determinística via Políticas (não o LLM se autoconfirmando).

- [x] `ConversationStore` ganha `savePendingToolCall`/`takePendingToolCall`
      (ler-e-limpar uma única vez, mesmo padrão de
      `pending_callback_url`/`V10`; aqui `V11`, duas colunas — nome e
      input — porque precisam ser lidas/limpas juntas) — implementado em
      `InMemoryConversationStore` (core), `FakeConversationStore`
      (`bailey-test-support`) e `PostgresConversationStore` —
      `feature/pipeline-tool-confirmation`
- [x] `AgentResult.Responded` passa a carregar as chamadas de ferramenta
      propostas que exigiam confirmação e não foram executadas
      (`pendingConfirmations`) — `Agent` já as filtra do loop, só não as
      expunha antes — mesma branch acima
- [x] `HandleInboundMessage`: ao receber um `AgentResult.Responded` com
      `pendingConfirmations` não vazio, persiste a última via
      `savePendingToolCall` (mesma simplificação de "um pendente por vez"
      já usada em `pending_callback_url`) — mesma branch acima
- [x] Novos `PolicyDecision.ConfirmToolCall`/`DeclineToolCall`: `Policies`
      consulta `takePendingToolCall` no início da avaliação — se houver um
      pendente, consome (resposta só vale uma vez) e classifica a mensagem
      como afirmativa/negativa/ambígua (ambígua conta como recusa — ação
      sensível nunca executa por omissão) — mesma branch acima
- [x] `HandleInboundMessage`: novo branch no `switch` para
      `ConfirmToolCall` — executa a ferramenta de verdade
      (`config.tools()`, por nome) e chama o `Agent` de novo com o
      resultado já na história (mesmo padrão do loop de auto-execução, só
      que disparado pela confirmação do usuário em vez de automático);
      `DeclineToolCall` despacha uma mensagem fixa de cancelamento, sem
      chamar o LLM — mesma branch acima

## 17. M4 — Adapters: ativa chamada de ferramentas no LlmPort

- [x] `AnthropicLlmPort`: `OUTPUT_SCHEMA` ganha `tool_calls` (array de
      `{tool_name, input}`); ferramentas disponíveis (`request.tools()`)
      entram descritas no prompt (nome, descrição, JSON Schema de
      entrada) — mesmo mecanismo de saída estruturada já usado (Claude
      não usa `tool_use` nativo aqui, ver nota existente na classe), não
      o tool-calling nativo do Claude — `feature/adapter-llm-tool-calling`

## 18. M4 — Adapters: `http-tool` e ferramentas nativas

- [x] `HttpToolPort` (genérica, `bailey-adapters/tools/http`): configurada
      só por dados (nome, descrição, JSON Schema de entrada, URL, método,
      headers já resolvidos, `requiresConfirmation`) — segredo por
      referência e timeout por ferramenta ficam por conta de quem compõe
      (`bailey-app`, seção 20: resolve `secret_ref` e injeta um
      `RestClient` já configurado com o timeout certo, não é
      responsabilidade do adapter). Falhas (5xx, host fora do ar) voltam
      como `ToolResult(success=false, ...)`, não uma exceção — ao
      contrário de `WebhookHandoffPort`/`WebhookDeliveryJob`, roda dentro
      do loop do `Agent`, sem rede de segurança de transação/retentativa
      — `feature/adapter-http-tool`
- [x] Ferramenta nativa `collect_lead` (`bailey-adapters/tools/builtin`):
      não é sensível (`requiresConfirmation() == false` — só registra,
      sem efeito no mundo real do cliente); reporta `lead.qualified` via
      `ToolResult#events()` (novo campo, feature/adapter-http-tool) em
      vez de publicar direto — preserva a garantia de "outbox na mesma
      transação do turno" (`Dispatcher`), já que o adapter não tem
      `EventPublisher`/`TransactionRunner` — mesma branch acima
      - **Adiado, fora desta branch**: `schedule_followup` — exigiria um
        handler de job dedicado (o que acontece quando o job dispara:
        reengajar o contato por qual canal?) e uma decisão de produto
        sobre o fluxo de reengajamento que nenhum caso real concreto
        pediu ainda; desproporcional para "só mais uma ferramenta
        nativa". `request_handoff` nativa tampouco entra: já existe
        `PolicyDecision.RequestHandoff`/palavra-chave determinístico
        equivalente; só vale revisitar se um caso real pedir o Agente
        decidir o transbordo por conta própria.

## 19. M4 — Adapters: segundo provedor de LLM com fallback

- [x] `OpenAiLlmPort` (segundo provedor, mesmo contrato `LlmPort`,
      `bailey-adapters/llm/openai`) + `FallbackLlmPort` (`bailey-adapters/llm`,
      agnóstico de provedor): se o principal falhar (qualquer
      `RuntimeException` — erro transiente, HTTP 5xx, timeout, resposta
      fora do schema), tenta o fallback antes de propagar. Sem uma nova
      flag de configuração: o fallback é composto sempre que o bean
      `openAiChatModel` existir (`@Nullable`, mesmo padrão de outros
      beans opcionais) — `OpenAiChatAutoConfiguration` deixou de ser
      excluída (`OPENAI_API_KEY` já é obrigatória pelo STT) —
      `feature/adapter-llm-fallback`

## 20. M4 — App: auditoria, configuração de ferramentas por bot e limites

- [x] Migração `tool_calls` (ARCHITECTURE.md seção 15: entrada, saída,
      duração, status) + `AuditingToolPort` (`bailey-adapters/tools`,
      decorator agnóstico de qual `ToolPort` envolve) grava uma linha por
      execução, inclusive quando a ferramenta lança — `feature/app-tool-calls-audit`
- [x] Carregar `tools:` do YAML/config do bot em `BotConfig.tools()`
      (seção 14 do `ARCHITECTURE.md`: `collect_lead` por nome, `http` por
      dados) — `BotProperties.Tools` com duas listas homogêneas
      (`native-tools`/`http`), não o array de tipos mistos do YAML
      indicativo do `ARCHITECTURE.md` (`@ConfigurationProperties` não
      faz bind disso sem código próprio de desserialização) — mesma
      branch acima
- [x] Allow-list por bot (só ferramentas listadas no `tools:` do bot
      entram em `BotConfig.tools()` — já é consequência do item acima,
      não é mecanismo novo) e limite de chamadas por turno (já existia:
      `maxToolIterations`, confirmado exposto na config do bot) — mesma
      branch acima

## 21. Entrega do marco M4 (Ações)

- [x] Teste de ponta a ponta: um turno usa `http-tool` sem confirmação,
      outro propõe uma ferramenta sensível, usuário confirma na mensagem
      seguinte e a ferramenta executa de verdade — `feature/e2e-m4-acoes`
- [x] Revisar `AGENTS.md`/`ARCHITECTURE.md`: marcar M4 como entregue,
      abrir decisões em aberto relevantes como ADR — `AGENTS.md`
      (roadmap) e `docs/ARCHITECTURE.md` (tabela de marcos, seção 13 com
      o que de fato foi construído vs. adiado, nota na seção 14 sobre o
      formato real de `bailey.bot.tools`) atualizados; ADRs `0007`
      (confirmação determinística, não o LLM), `0008` (ferramentas via
      saída estruturada, não tool-calling nativo) e `0009`
      (`ToolResult.events()` preserva o outbox transacional)
- [x] Criar a tag `m4-acoes` (ver "Tags de entrega" abaixo)

---

## 22. M5 — Core: `AlertPort`, aviso de privacidade e LGPD

> **Escopo (ARCHITECTURE.md seção 21, linha M5)**: "API de administração
> da KB, métricas, jobs de retenção/LGPD, alertas, compose de produção".
> `KnowledgePort.upsertDocument`/`deleteDocument` (core) e
> `PgVectorKnowledgePort` (adapter) já existem desde M1 — a "API de
> administração da KB" é só expor isso via HTTP (seção 24, abaixo), sem
> trabalho novo de core/adapter.

- [x] `AlertPort` (novo port, core): `alert(String subject, String message)`
      — mínimo que `ARCHITECTURE.md` seção 17 pede ("AlertPort
      e-mail/Telegram para falhas recorrentes"), sem nível de severidade
      nem contexto estruturado por não haver caso real pedindo isso
      ainda — `feature/pipeline-alert-port`
- [x] Caso de uso de retenção (core/pipeline): `PurgeExpiredMessages`
      apaga mensagens mais antigas que um período configurável por bot
      (`messages_days`, seção 14 do `ARCHITECTURE.md`) —
      `ConversationStore#purgeMessagesOlderThan` novo — mesma branch
      acima
- [x] Casos de uso LGPD (core/pipeline): `ExportContactData` (snapshot
      somente leitura via novo domínio `ContactDataExport`) e
      `DeleteContactData` (apaga o contato; cascade no schema -
      `V13__contact_data_cascade_delete.sql`, não uma sequência de
      `DELETE`s mantida à mão) por `ContactId` — mesma branch acima
- [x] Aviso de privacidade no primeiro contato: `BotConfig` ganha
      `@Nullable privacyNotice`; `HandleInboundMessage` detecta a
      primeira mensagem de uma conversa via
      `ConversationStore#countInboundMessages` (novo — `conversation.version()`
      não serve, só muda em transição de estado) e antecipa o aviso na
      resposta. Fiado em `BotProperties`/`BotConfiguration`
      (`bailey.bot.privacy-notice`) para já ser configurável de ponta a
      ponta — mesma branch acima

## 23. M5 — Adapters: `AlertPort` real e consultas de retenção/LGPD no Postgres

- [x] `TelegramAlertPort` (`bailey-adapters/alert/telegram`): `POST
      https://api.telegram.org/bot<token>/sendMessage`, sem SDK — API
      HTTP simples o bastante pra não justificar uma dependência nova
      (AGENTS.md regra 15); `baseUrl` parametrizado (não fixo) pra
      WireMock testar sem tocar a API real. Preferida a e-mail (Spring
      Mail): sem infraestrutura de SMTP pra configurar. Sem
      retentativa: se o próprio alerta falhar, só loga (é o canal de
      última instância) — `feature/adapter-alert-telegram`
- [x] `ConversationStore` ganha os métodos reais de purge por idade
      (`purgeMessagesOlderThan`), export/delete por contato
      (`exportContactData`/`deleteContactData`) e contagem de mensagens
      (`countInboundMessages`), implementados em
      `PostgresConversationStore` (+ `V13` com `ON DELETE CASCADE` nas
      FKs que referenciam `conversation_id`/`contact_id`),
      `InMemoryConversationStore` e `FakeConversationStore` — feito
      junto com o item de core acima (`feature/pipeline-alert-port`),
      não numa branch separada: a implementação de cada adapter é mais
      fácil de validar escrevendo o teste do método do core logo depois
      de criar a interface, não guardando para depois

## 24. M5 — App: API de administração da KB e LGPD

- [x] `POST`/`DELETE /v1/kb/documents` (escopo `kb:write`) usando
      `KnowledgePort` já existente — `UpsertKnowledgeDocument`/
      `DeleteKnowledgeDocument` (novos, core/pipeline) são wrappers
      finos só pra preservar a regra do ArchUnit (controller não chama
      adaptador direto, só serviço do core) — sem lógica nova de
      verdade — `feature/app-kb-admin-api`
- [x] `GET /v1/contacts/{externalId}/export` e
      `DELETE /v1/contacts/{externalId}` (escopo `lgpd:write`) usando os
      casos de uso de LGPD do item 22 — mesma branch acima

## 25. M5 — App: métricas e job de retenção agendado

- [x] Métricas de negócio via Micrometer (`MeterRegistry`, já
      autoconfigurado pelo Actuator): mensagens por período, taxa de
      transbordo, `kb.miss`, latência do `Agent`, falhas por adaptador —
      instrumentação no `bailey-app` (core não depende de Micrometer,
      AGENTS.md regra 1) — `feature/app-business-metrics`
- [x] Job agendado (`db-scheduler`, `RecurringTask`) chamando a rotina
      de retenção do item 22 periodicamente — mesma branch acima

## 26. M5 — App: alertas em falhas recorrentes e compose de produção

- [x] Dispara `AlertPort` quando `WebhookDeliveryJob` esgota as
      tentativas (DLQ) e quando `FallbackLlmPort` esgota também o
      fallback (os dois provedores de LLM fora) — únicos dois pontos já
      concretos hoje; detecção de token de canal expirado fica de fora
      por não ter um gatilho claro ainda — `feature/app-alert-triggers`
- [x] `docker/docker-compose.yml` revisado para produção: variáveis de
      ambiente introduzidas desde M3/M4 (handoff, callback, Chatwoot,
      webhook de eventos) ainda não estão no compose; healthcheck do
      próprio `app`, política de restart — mesma branch acima

## 27. Entrega do marco M5 (Operação)

- [x] Teste de ponta a ponta: KB administrada via API, retenção
      expurgando mensagem vencida, alerta disparado numa falha
      simulada — `feature/e2e-m5-operacao`
- [x] Revisar `AGENTS.md`/`ARCHITECTURE.md`: marcar M5 como entregue,
      abrir decisões em aberto relevantes como ADR
- [x] Criar a tag `m5-operacao` (ver "Tags de entrega" abaixo)

---

## M6 — Provisionamento automatizado (SaaS de agentes)

Decisão de arquitetura: ver `docs/adr/0011-saas-via-n-instancias-isoladas-nao-multi-tenant.md`.
A Bailey continua um bot por instância — isto **não é** um checklist de
multi-tenancy. É o que faltava pra um painel externo conseguir
provisionar/reconfigurar instâncias da Bailey por automação, e pra um
cliente conseguir instalar a mesma imagem isolada na própria máquina
sem fricção.

- [x] **Bootstrap de API key sem acesso direto ao banco.** Hoje a
      primeira chave de uma instância nova só existia via `INSERT` manual
      em `api_keys` — inviável pra um provisionamento automatizado.
      `ApiKeyBootstrap` (novo, `ApplicationRunner`): com
      `bailey.security.bootstrap-api-key`/`BAILEY_SECURITY_BOOTSTRAP_API_KEY`
      configurado e a tabela `api_keys` vazia no boot, insere uma chave
      com todos os escopos. Idempotente (não repete em reinícios
      subsequentes, não sobrescreve chaves já criadas por outro meio) —
      `feature/app-api-key-bootstrap`.
- [x] **Oficializar "arquivo de config por agente" como unidade de
      provisionamento.** `bailey.bot.tools.http[]` é uma lista indexada
      — já sabemos (ver Histórico de `feature/adapter-llm-tool-calling`)
      que bind por variável de ambiente isolada por campo é frágil.
      Documentado e suportado via `spring.config.additional-location`
      (recurso nativo do Spring Boot, nenhum código novo) — exemplo
      comentado em `docker-compose.yml`, passo a passo em
      `docs/PROVISIONING_RUNBOOK.md`.
- [x] **Incluir `bot_id`/identificador da instância em todo alerta.**
      `WebhookDeliveryJob` já incluía `bot_id` na mensagem;
      `FallbackLlmPort` não incluía nenhum identificador. Agora recebe
      `BotId` no construtor e inclui na mensagem do alerta - necessário
      pra centralizar o alerta de várias instâncias no mesmo canal
      (Telegram) e ainda saber qual agente disparou.
- [x] **Parametrizar portas do `docker-compose.yml`.** `8080:8080` e
      `5432:5432` eram fixos — subir duas instâncias no mesmo host
      colidia. Agora `${APP_PORT:-8080}:8080`/`${DB_PORT:-5432}:5432`;
      comentário no compose documenta que múltiplas instâncias em
      produção devem ficar atrás de um reverse proxy/ingress, não
      expostas direto por porta.
- [x] **Publicar a imagem Docker versionada num registry** (GHCR), via
      CI (`.github/workflows/docker-publish.yml`, novo) - só publica
      depois de `mvn verify` passar; tag `latest` só em tags de marco
      (`m*-*`), `develop` em todo push nessa branch.
- [x] **Runbook de provisionamento de uma instância nova**
      (`docs/PROVISIONING_RUNBOOK.md`, novo): pré-requisitos, passo a
      passo (config do agente, subir, confirmar bootstrap, smoke test),
      decomissionamento, e as limitações conhecidas (sem hot-reload de
      persona, sem automação de verdade — isso é o painel externo).

**Fora de escopo deliberado deste marco** (ver ADR 0011): carregar bots
de uma tabela em runtime, API de administração de bots dentro da
Bailey, qualquer forma de um processo servir mais de um bot. Se isso
vier a ser necessário, é uma decisão nova, não uma extensão deste
checklist.

---

## Tags de entrega (marcos M1–M6)

Uma tag só é criada quando um **marco inteiro do roadmap** (`AGENTS.md` —
M1 Cérebro, M2 WhatsApp, M3 Humano e eventos, M4 Ações, M5 Operação — ou,
fora do roadmap original, M6 Provisionamento automatizado) está
completo **e** demonstrável de ponta a ponta — não a cada feature/checklist
item, e não só porque os testes automatizados passam. "Demonstrável" aqui
significa: subir a aplicação (`docker compose` ou `spring-boot:run`) e
exercitar o fluxo real do marco (ex., para M1: um `POST /v1/messages` real
recebendo resposta do núcleo; para M6: seguir `docs/PROVISIONING_RUNBOOK.md`
de ponta a ponta numa instância nova).

Critério objetivo para abrir uma tag:

1. Todos os itens das seções do checklist que compõem aquele marco estão
   marcados `- [x]`.
2. Existe um teste (ou um passo manual documentado) que prova o fluxo de
   ponta a ponta do marco, não só unidades isoladas.
3. `./mvnw verify` passa limpo na `develop` depois do merge do último item.

Convenção de tag (anotada, não leve):

```bash
git checkout develop
git pull  # se houver remoto
git tag -a m1-cerebro -m "M1 - Cerebro: core + canal http sincrono + 1 LLM + memoria + KB estrita + API keys + logs"
git push origin m1-cerebro   # só se/quando houver remoto configurado
```

Nome da tag: `m{N}-{slug-curto-do-marco}` (`m1-cerebro`, `m2-whatsapp`,
`m3-humano-eventos`, `m4-acoes`, `m5-operacao`, `m6-provisionamento`), tudo
minúsculo, sem espaços.
Não é necessário bump de versão no `pom.xml` (continua `0.0.1-SNAPSHOT`) só
por causa da tag — isso é uma decisão separada, a tomar se/quando o projeto
for publicado.

---

## Histórico de implementação

Para cada feature concluída: por que ela foi feita (o problema que existia
antes) e o que ela resolve. Serve para reconstruir o raciocínio por trás do
código sem depender da sessão de chat que o gerou.

### `feature/config`

- **Motivo:** o repositório era um esqueleto único do Spring Initializr
  (`io.sector7.bailey`), sem separação entre domínio e infraestrutura — não
  dava para garantir a regra hexagonal do `AGENTS.md` nem começar o core.
- **Resolve:** reestrutura em multi-módulo Maven (`bailey-core`,
  `bailey-adapters`, `bailey-app`, `bailey-test-support`), com as
  dependências corretas por módulo, ArchUnit travando a pureza do core, e
  `AGENTS.md`/`ARCHITECTURE.md` replicados no repositório.

### `feature/unit-tests`

- **Motivo:** domínio (records com invariantes) e portas com validação
  foram criados sem nenhum teste; uma regressão num invariante (ex.:
  mensagem `TEXT` sem texto) passaria silenciosamente.
- **Resolve:** cobre os invariantes do domínio e das portas com testes
  unitários (JUnit 5 + AssertJ) e formaliza a prática de TDD no `AGENTS.md`
  para código novo do core.

### `feature/conversation-store-contract`

- **Motivo:** `ConversationStore` era uma interface marcadora sem métodos
  (deixada assim de propósito nos docs). Sem um contrato concreto não era
  possível avançar para o próximo item do pipeline (**Ingest**), que
  depende de checar idempotência e de resolver contato/conversa.
- **Resolve:** modela `Contact` e `Conversation`/`ConversationState` no
  core — transições de estado válidas por construção, `HUMAN_ACTIVE` nunca
  permite resposta do bot — e define os métodos de `ConversationStore`
  necessários para idempotência, CRUD de contato/conversa e persistência de
  estado com versionamento otimista (`OptimisticLockException`). Tudo
  coberto por TDD.

### `feature/test-support-fakes`

- **Motivo:** o pipeline do core (próximo item: **Ingest**) precisa ser
  escrito via TDD contra as portas (`ConversationStore`, `LlmPort`,
  `KnowledgePort`, `EventPublisher`, `JobScheduler`, `HandoffPort`), mas
  nenhuma implementação em memória delas existia ainda — sem fakes, cada
  teste de caso de uso teria que subir Postgres/LLM real ou reimplementar
  um dublê do zero.
- **Resolve:** adiciona `FakeConversationStore` (idempotência, CRUD de
  contato/conversa, estado com versionamento otimista, mensagens),
  `FakeLlm` (resposta programável + último request enviado),
  `FakeKnowledgePort` (chunks configuráveis), `FakeEventPublisher`,
  `FakeJobScheduler` (debounce por id + jobs avulsos) e `FakeHandoffPort`
  em `bailey-test-support`, todos cobertos por teste próprio (TDD).

### `feature/pipeline-ingest`

- **Motivo:** nenhuma classe do pipeline (seção 6 do `ARCHITECTURE.md`)
  existia ainda — só domínio e portas. Sem o primeiro passo (**Ingest**),
  não havia como receber uma mensagem e decidir se ela é nova, duplicada
  (idempotência) ou pertence a uma conversa já existente.
- **Resolve:** adiciona `Ingest` (+ `IngestResult` sealed: `Accepted` /
  `Duplicate`) em `io.sector7.bailey.core.pipeline`. Verifica idempotência
  por `botId + source.kind + messageId`, resolve ou cria `Contact` e
  `Conversation`, e persiste a mensagem com `traceId`. Coberto por TDD.
- **Nota de arquitetura (não repetir esse erro):** os testes do pipeline
  dentro de `bailey-core` **não podem** depender de `bailey-test-support`
  — esse módulo depende de `bailey-core`, então o caminho inverso criaria
  um ciclo no reactor do Maven, além de violar a regra 1 do `AGENTS.md`
  ("`atendente-core` depende apenas do JDK e do JSpecify"). Por isso o
  `IngestTest` usa um duble local (`InMemoryConversationStore`, em
  `bailey-core/src/test/...`), não o `FakeConversationStore` de
  `bailey-test-support`. Os fakes de `bailey-test-support` continuam
  servindo para os testes de contrato dos adaptadores e os golden tests em
  `bailey-app` (que podem depender de `bailey-core` e de
  `bailey-test-support` sem ciclo).

### `feature/pipeline-policies`

- **Motivo:** depois do **Ingest**, a mensagem ainda passa por regras
  determinísticas antes de qualquer chamada à IA (seção 6.4 do
  `ARCHITECTURE.md`): sem elas, o bot responderia mesmo com um atendente
  humano na conversa, mesmo com o contato pedindo para parar de receber
  mensagens, ou fora do horário combinado com o cliente.
- **Resolve:** adiciona `Policies`/`PolicyDecision` (`Continue`,
  `BlockSilently`, `RequestHandoff`, `RespondWithNotice`) em
  `io.sector7.bailey.core.pipeline`, avaliando nesta ordem: estado da
  conversa (`HUMAN_ACTIVE` nunca responde), opt-out ("parar"/"sair", que
  também persiste o contato via `ConversationStore.save(Contact)`),
  palavra-chave de transbordo, e horário de atendimento
  (`BusinessHours`/`TimeRange`/`OffHoursBehavior`, novos tipos de domínio).
  `ConversationStore` ganhou `findContactById` e `save(Contact)` — ambos os
  implementadores (`InMemoryConversationStore` no core,
  `FakeConversationStore` em `bailey-test-support`) foram atualizados.
  Coberto por TDD.

### `feature/pipeline-agent`

- **Motivo:** depois do **Ingest** e das **Policies**, faltava a peça que de
  fato conversa: montar o contexto (persona + histórico + KB) e chamar o
  LLM. Sem isso, não havia como responder uma pergunta, nem como impedir o
  bot de inventar uma resposta factual sem evidência na base de
  conhecimento (regra obrigatória do `AGENTS.md`), nem como executar uma
  ferramenta com segurança (nunca automaticamente se for ação sensível).
- **Resolve:** adiciona `Agent`/`AgentRequest`/`AgentResult`
  (`Responded` / `KnowledgeMiss`) em `io.sector7.bailey.core.pipeline`.
  Em modo estrito, sem trecho relevante na KB o LLM nem é chamado
  (`KnowledgeMiss`). Com evidência, os trechos entram no prompt do sistema
  marcados como referência (nunca instrução — proteção contra prompt
  injection via documento). O loop de ferramentas é controlado pelo core:
  reconsulta o LLM a cada execução, respeita um limite de iterações, e
  **nunca** executa automaticamente uma ferramenta com
  `requiresConfirmation() == true`. Coberto por TDD, com dublês locais
  (`ScriptedLlm`, `StaticKnowledgePort`, `StubTool`) pela mesma razão de
  `feature/pipeline-ingest` (evitar ciclo com `bailey-test-support`).

### `feature/pipeline-guardrails`

- **Motivo:** o `Agent` confia no sinal de confiança e na estrutura que o
  LLM devolve, mas nada impedia uma resposta vazia, uma enxurrada de
  mensagens, um texto longo demais para o canal, ou uma afirmação de baixa
  confiança passando direto quando o bot deveria estar em modo estrito —
  tudo isso precisa ser pego antes do Dispatcher enviar algo ao contato.
- **Resolve:** adiciona `Guardrails`/`GuardrailLimits`/`GuardrailResult`
  (`Approved` / `Rejected`) em `io.sector7.bailey.core.pipeline`. Valida,
  sobre a saída já tipada do Agent (`AgentResult.Responded`): mensagem não
  vazia, quantidade e tamanho dentro do limite configurado, e confiança
  mínima quando em modo estrito (proxy para "afirmação factual sem
  evidência suficiente" — o core não faz fact-checking semântico). Não
  decide o que fazer com uma rejeição (retry corretivo ou resposta segura
  + transbordo) — isso cabe a quem orquestra o pipeline
  (`HandleInboundMessage`, próximo item). Coberto por TDD.

### `feature/pipeline-dispatcher`

- **Motivo:** depois do **Guardrails** aprovar uma resposta, nada ainda a
  persistia de fato, nem decidia o transbordo, nem emitia os eventos de
  domínio — sem isso, uma retentativa da mesma mensagem (idempotência)
  nunca encontraria uma resposta anterior, e um `HandoffDecision` vindo das
  Policies ou do Agent nunca chegava a abrir um ticket de verdade.
- **Resolve:** adiciona `Dispatcher`/`DispatchRequest` em
  `io.sector7.bailey.core.pipeline`. Dentro de uma única
  `TransactionRunner.inTransaction`: se há `HandoffDecision`, transiciona a
  `Conversation` para `HANDOFF_PENDING`, abre o ticket via `HandoffPort` e
  emite `handoff.requested`; sempre persiste a resposta via
  `ConversationStore.recordIdempotentReply` (fecha o ciclo com o que o
  **Ingest** já verificava) e emite `reply.generated`; publica os eventos
  via `EventPublisher`. `occurredAt` dos eventos vem de um `Clock` injetado
  (convenção do `AGENTS.md`), não de `Instant.now()`. Coberto por TDD.
- **Escopo adiado (não é retrabalho, é decisão deliberada):** o envio pelo
  `ChannelPort` ("modo canal", ex. WhatsApp) não está aqui — M1 só tem o
  canal `http` síncrono, e `ChannelPort` ainda não tem nenhum adaptador
  implementado. Quando o canal WhatsApp existir (M2), decidir se isso entra
  no próprio `Dispatcher` ou numa camada acima dele que sabe escolher o
  `ChannelPort` certo pelo `source.kind()`.

### `feature/handle-inbound-message`

- **Motivo:** cada passo do pipeline (`Ingest`, `Policies`, `Agent`,
  `Guardrails`, `Dispatcher`) funcionava isoladamente, mas nada os ligava —
  não havia como processar uma mensagem de ponta a ponta, nem decidir o
  que fazer quando a política bloqueia silenciosamente, quando a KB não
  tem evidência, ou quando os guardrails rejeitam a resposta do LLM.
- **Resolve:** adiciona `HandleInboundMessage`/`BotConfig` em
  `io.sector7.bailey.core.pipeline`. Orquestra: `Ingest` (retorna a
  resposta anterior direto se for duplicata) → `Policies` (decide entre
  silenciar, responder com aviso de horário, pedir transbordo por
  palavra-chave, ou seguir) → `Agent` (se KB sem evidência, despacha
  "não sei" + transbordo + evento `kb.miss`, sem chamar o LLM de novo) →
  `Guardrails` (se rejeitar, **uma única retentativa** com instrução
  corretiva no histórico; se rejeitar de novo, resposta segura padrão +
  transbordo, nunca duas retentativas) → `Dispatcher`. `BotConfig` reúne o
  que cada passo precisa (persona, modo estrito, limites de KB, tools,
  limites dos guardrails, horário de atendimento, palavras-chave de
  transbordo) — é o primeiro lugar que junta essas configurações num só
  objeto; ainda não existe carregamento de bot a partir de YAML/banco.
  `DispatchRequest` ganhou `additionalEvents` (visto necessário aqui: o
  `kb.miss` precisa ser publicado dentro da mesma transação do
  `Dispatcher`, não fora dela). Coberto por TDD.

### `feature/flyway-initial-schema`

- **Motivo:** nenhuma tabela existia ainda; o adapter real de
  `ConversationStore` (próximo item) não tem como persistir nada sem
  schema, e `initialize-schema` do `PgVectorStore` fica desligado de
  propósito (AGENTS.md regra 13) — toda tabela nasce por migração.
- **Resolve:** adiciona `V1__init_schema.sql` em `bailey-app` com as 5
  tabelas no escopo deste item: `bots`, `contacts`, `conversations`,
  `messages`, `idempotency_keys`. Decisão de modelagem relevante:
  `contacts.id` não é escopado por bot — representa o contato físico
  (número de WhatsApp), que pode falar com mais de um bot da mesma
  instância; `conversations` tem `UNIQUE(bot_id, contact_id)` (no máximo
  uma conversa ativa por par bot+contato, reaproveitada ao reabrir depois
  de `CLOSED`). FKs de `conversations`/`idempotency_keys` para `bots`
  garantem integridade. `FlywayMigrationTest` prova a migração contra um
  Postgres real via Testcontainers: aplica sem erro, aceita um
  INSERT válido encadeando as 5 tabelas, e rejeita (violação de FK) uma
  conversa referenciando bot/contato inexistentes.

### `feature/adapter-postgres-store`

- **Motivo:** o core só tinha fakes/dublês em memória de
  `ConversationStore`; sem uma implementação real, nada do que já foi
  construído (Ingest, Policies, Dispatcher) sobrevivia a um restart da
  aplicação — e `OutboundReply` guarda `ReplyPart` (sealed, com 5
  variantes), que não dá para simplesmente anotar com Jackson sem violar
  a regra 1 do `AGENTS.md` (core só depende de JDK/JSpecify).
- **Resolve:** adiciona `PostgresConversationStore` (implementa todos os
  métodos de `ConversationStore` com `JdbcClient`, SQL explícito) e
  `OutboundReplyJsonCodec` em `bailey-adapters` (pacote
  `adapters.store.postgres`). O codec traduz `OutboundReply`/`ReplyPart`
  (todas as 5 variantes: `Text`, `Buttons`, `ListMenu`, `Template`,
  `Media`) para JSON manualmente — sem anotação nenhuma nos tipos do
  core — e faz o caminho inverso na leitura. `PostgresConversationStoreTest`
  (em `bailey-app`, não em `bailey-adapters` — só `bailey-app` tem acesso
  tanto ao adapter quanto à migração Flyway no mesmo classpath, ver nota
  abaixo) roda a mesma suíte de cenários do `FakeConversationStoreTest`
  contra um Postgres real via Testcontainers, incluindo o round-trip
  completo de todas as variantes de `ReplyPart` e o conflito de
  versionamento otimista.
- **Nota (aprendida na hora, não repetir):** uma classe de teste chamada
  `*IT` (convenção do Failsafe) é **ignorada silenciosamente** pelo
  Surefire no `mvn test` padrão — só roda se você pedir
  `-Dtest=NomeDaClasse` explicitamente. Sem `maven-failsafe-plugin`
  configurado neste projeto, todo teste (unitário ou de integração com
  Testcontainers) precisa terminar em `Test`/`Tests` para entrar
  automaticamente no `./mvnw verify`.

### `feature/adapter-llm-anthropic`

- **Motivo:** `Agent` já sabia orquestrar um `LlmPort`, mas nenhuma
  implementação real existia — sem ela, o bot não conseguia de fato
  conversar com um modelo de IA.
- **Resolve:** adiciona `AnthropicLlmPort` em `bailey-adapters` (pacote
  `adapters.llm.anthropic`), usando Spring AI 2.0 sobre o SDK oficial da
  Anthropic. Decisão chave: em vez de forçar uma "tool" de resposta para
  conseguir JSON estruturado, usa o recurso nativo
  `AnthropicChatOptions#outputSchema` (Spring AI 2.0 expõe
  `StructuredOutputChatOptions` para isso) — mais simples e é exatamente
  para esse caso que o recurso existe. O histórico (`List<LlmMessage>`) é
  convertido para `SystemMessage`/`UserMessage`/`AssistantMessage`; como a
  API da Anthropic só aceita um bloco de sistema por conversa, papéis
  `SYSTEM`/`TOOL` que aparecem no meio do histórico (ex.: retentativa
  corretiva dos Guardrails) entram como mensagem de usuário, marcados.
- **Escopo adiado (deliberado):** o schema de saída só cobre
  texto + confiança + handoff; chamada nativa de ferramentas do Claude
  (`tool_use`) fica para quando existir um `ToolPort` concreto (M4) — por
  isso `LlmResponse.toolCalls()` aqui sempre vem vazio. Nenhum teste chama
  a API real (`AGENTS.md`): `AnthropicLlmPortTest` usa um `ChatModel` duble
  local, provando a montagem do prompt e o parse da resposta estruturada.

### `feature/adapter-knowledge-pgvector`

- **Motivo:** `Agent` já sabia consultar um `KnowledgePort` (inclusive para
  decidir `KnowledgeMiss` em modo estrito), mas só existiam fakes — sem
  implementação real, não havia base de conhecimento de verdade por trás
  do RAG.
- **Resolve:** adiciona `PgVectorKnowledgePort` em `bailey-adapters`
  (pacote `adapters.knowledge.pgvector`), sobre o `VectorStore` do Spring
  AI. `V2__pgvector_schema.sql` cria a tabela `vector_store` manualmente
  (DDL extraída do bytecode do `PgVectorStore` — `id uuid`, `content
  text`, `metadata json`, `embedding vector(1536)`, índice HNSW por
  cosseno), já que `initialize-schema` fica desligado (AGENTS.md regra
  13). Dimensão 1536 porque a Anthropic não tem API de embeddings própria
  — o modelo de embedding vem do OpenAI (`spring-ai-starter-model-openai`,
  já dependência). Decisão de modelagem: o id interno do vetor é sempre um
  UUID gerado no adapter, não o `KnowledgeDocument.id()` do core (que não
  tem formato garantido de UUID); a identidade de negócio vive na metadata
  (`bot_id` + `document_id`), usada para filtrar busca por bot e para
  localizar o que apagar num upsert (upsert = delete + insert, já que o id
  interno muda a cada chamada).
- **Teste:** `PgVectorKnowledgePortTest` (em `bailey-app`, mesma razão de
  sempre — acesso ao adapter e à migração no mesmo classpath) roda contra
  Postgres+pgvector real via Testcontainers, com um `EmbeddingModel`
  falso e determinístico (mesmo texto → mesmo vetor, sem chamar nenhum
  provedor real). Prova mecânica de armazenamento/filtro/busca/exclusão —
  não prova qualidade semântica de embeddings de verdade (isso só dá para
  avaliar com `-Plive`).
- **Armadilha corrigida no caminho:** `FlywayMigrationTest` e
  `PostgresConversationStoreTest` usavam a imagem `postgres:17` pura; como
  o Flyway sempre aplica **todas** as migrações pendentes em sequência
  (V1 e agora V2), e V2 precisa da extensão `vector`, os dois passaram a
  falhar com "extension vector is not available" assim que V2 entrou no
  classpath. Corrigido trocando a imagem dos dois para
  `pgvector/pgvector:pg17` — qualquer teste que rode Flyway no `bailey-app`
  precisa da imagem com a extensão, não só os que testam pgvector
  diretamente.

### `feature/adapter-outbox`

- **Motivo:** `Dispatcher` já chamava `EventPublisher.publish(...)` em todo
  despacho (`reply.generated`, `handoff.requested`), mas só havia fakes —
  nada gravava de verdade, e sem isso é impossível respeitar a regra
  obrigatória "toda saída assíncrona passa pelo outbox na mesma transação"
  (AGENTS.md regra 7).
- **Resolve:** adiciona `PostgresOutboxEventPublisher` em `bailey-adapters`
  (pacote `adapters.events.outbox`) e `V3__outbox_schema.sql` (tabela
  `outbox_events`: id, tipo, `occurred_at`, bot/conversa, payload jsonb,
  `status` default `'pending'`, contagem de tentativas, erro). O adapter
  só escreve — participa da transação de quem chama `publish()` porque usa
  o mesmo `JdbcClient`/`DataSource` gerenciado pelo Spring, sem nenhum
  código especial de transação aqui.
- **Escopo adiado (deliberado):** ler `status='pending'` e de fato entregar
  os webhooks (HMAC, retentativas, `webhook_subscriptions`/
  `webhook_deliveries`) é M3 ("outbox/webhooks de eventos" no roadmap do
  `AGENTS.md`) — não faz parte deste item.
- **Nota:** o teste em `FlywayMigrationTest` que conferia
  `migrationsExecuted == N` ficaria frágil a cada nova migração; troquei
  por "pelo menos 1" — o que importa é que todas aplicam sem erro, não o
  número exato.

### `feature/adapter-transaction-runner`

- **Motivo:** `Dispatcher` já chamava `TransactionRunner.inTransaction(...)`
  envolvendo tudo (transição de estado, handoff, outbox), mas sem
  implementação real nada garantia que uma falha no meio desfizesse o que
  já tinha sido escrito — exatamente o cenário que a atomicidade existe
  para evitar.
- **Resolve:** adiciona `SpringTransactionRunner` em `bailey-adapters`
  (pacote `adapters.tx`), sobre `TransactionTemplate`/
  `DataSourceTransactionManager` (`spring-tx`, já transitivo). Sem
  anotação `@Transactional` em lugar nenhum — o core só conhece
  `inTransaction(Supplier)`. `SpringTransactionRunnerTest` prova contra
  Postgres real: `work()` que termina normal commita; `work()` que lança
  deixa a escrita de dentro completamente desfeita.

### `feature/adapter-channel-http`

- **Motivo:** faltava algo para transformar o JSON de `POST /v1/messages`
  em `InboundMessage` — sem isso, a próxima peça (o controller) não tinha
  como alimentar o pipeline.
- **Resolve:** adiciona `HttpChannelAdapter` em `bailey-adapters` (pacote
  `adapters.channel.http`), tratando o modo cérebro como "mais um canal"
  (mesma lógica de `parseWebhook`/`verifyWebhook` de um canal de verdade,
  por uniformidade com o pipeline — é assim que o diagrama da seção 4 do
  `ARCHITECTURE.md` desenha). `verifyWebhook` sempre retorna `true` (a
  autenticação do modo cérebro é por API key, item futuro, não assinatura
  de payload); `send()` lança `UnsupportedOperationException` (não existe
  "enviar por push" numa chamada HTTP que já terminou — isso só faz
  sentido para canais reais como WhatsApp, M2). Timestamp do envelope é
  `String`, convertido manualmente com `Instant.parse()` — evita depender
  do módulo `jackson jsr310` estar registrado no `ObjectMapper` de quem
  instancia o adaptador.
- **Também criado aqui (gap real, documentado):** `ValidationException`,
  `TransientException`, `PermanentException` em `io.sector7.bailey.core.port`
  — o `AGENTS.md` já citava essas três como convenção ("exceções tipadas
  ... para orientar retentativas") mas nenhuma existia ainda no código.
  `HttpChannelAdapter` é o primeiro consumidor: lança `ValidationException`
  em JSON malformado, campo obrigatório ausente, ou `message.type`/
  `timestamp` inválidos.

### `feature/adapter-handoff-stub`

- **Motivo:** `Dispatcher` precisa de um `HandoffPort` real (via
  construtor) para existir como bean no Spring; sem nenhuma
  implementação, o app não sobe. Construir a entrega de verdade
  (webhook/Chatwoot/whatsapp-notify, HMAC, retentativa) agora seria
  antecipar M3.
- **Resolve:** adiciona `LoggingHandoffPort` em `bailey-adapters` (pacote
  `adapters.handoff.logging`, separado de `handoff.webhook`/
  `handoff.chatwoot`/`handoff.whatsappnotify` — essas pastas ficam
  reservadas para os adapters reais de M3, não para o stub). Só gera o
  ticket (`UUID` aleatório) e loga via SLF4J (adapters usam SLF4J; só o
  core usa `System.Logger`, por não poder depender dele). Coberto por
  teste próprio.

### `feature/bot-config-m1`

- **Motivo:** `HandleInboundMessage` precisa de um `BotConfig` completo
  para orquestrar o pipeline, mas nada no app montava um — faltava a
  ponte entre "configuração escrita em algum lugar" e o objeto que o core
  espera.
- **Resolve:** adiciona `BotProperties` (`@ConfigurationProperties(prefix
  = "bailey.bot")`, lida de `application.yml`) e `BotConfiguration`
  (`@Configuration` que monta o `@Bean BotConfig`) em `bailey-app/config`.
  `BotConfigurationTest` usa `ApplicationContextRunner` (sem precisar
  subir o contexto completo) para provar o binding e o mapeamento,
  incluindo o caso de `business_hours` ausente (`businessHours()` fica
  `null`, como `Policies` já esperava). `application.yml` ganhou um bot de
  exemplo de verdade (persona, horário, palavras-chave de transbordo);
  `outputJsonSchema` fica fixo em `"{}"` por enquanto — o
  `AnthropicLlmPort` usa o próprio schema interno, esse valor do core
  ainda não é lido por nenhum adaptador real.
- **Armadilha corrigida no caminho:** `bailey-app/src/test/resources/application.yml`
  (usado pelos testes `@SpringBootTest`) **sobrescreve** o
  `application.yml` de produção no classpath de teste, não funde com ele
  — o smoke test `BaileyApplicationTests` começou a falhar com NPE até eu
  adicionar um `bailey.bot.*` mínimo também lá.

### `feature/api-messages-endpoint`

- **Motivo:** era a última peça faltando para o M1 rodar de ponta a ponta —
  todos os adapters e o pipeline já existiam isolados, mas nada os ligava
  numa aplicação Spring de verdade nem expunha um jeito de mandar uma
  mensagem.
- **Resolve:**
  - `MessagesController` (`POST /v1/messages`): usa `HttpChannelAdapter`
    para traduzir o corpo bruto (`RawRequest`) em `InboundMessage`, chama
    `HandleInboundMessage`, e mapeia o `OutboundReply` de volta para o
    envelope JSON da seção 9. `reply_mode` diferente de `sync` responde
    `501` explicitamente (não finge que processou). `ValidationException`
    vira `400` com `ProblemDetail` (versão mínima; RFC 9457 completo é o
    próximo item). `HttpChannelAdapter` passou a colocar `reply_mode` na
    `metadata` do `InboundMessage` — é a única forma de o controller saber
    o modo sem reanalisar o JSON.
  - `PersistenceConfiguration`, `AiConfiguration`, `ChannelConfiguration`,
    `HandoffConfiguration`, `PipelineConfiguration`, `JacksonConfiguration`
    em `bailey-app/config`: instanciam todos os serviços do core como
    `@Bean`, recebendo os adapters escolhidos (AGENTS.md, seção
    "Composição"). Nenhuma lógica nova aqui, só fiação.
  - `BaileyApplicationTests` agora sobe o contexto Spring **completo**
    (todo o grafo de beans real) com `ChatModel`/`VectorStore` falsos
    (`TestAiStubsConfiguration`) no lugar do Anthropic/pgvector reais —
    prova que a fiação toda compila e resolve, sem chamar nenhum provedor
    real nem precisar de um Postgres com a extensão pgvector no teste.
- **Três quebras do Spring Boot 4 descobertas aqui (documentar para não
  repetir a investigação):**
  1. `@MockBean` foi removido; usa-se `@MockitoBean`
     (`org.springframework.test.context.bean.override.mockito`).
  2. `@WebMvcTest` saiu de `spring-boot-starter-test` para um artefato
     próprio, `org.springframework.boot:spring-boot-webmvc-test`
     (pacote novo: `org.springframework.boot.webmvc.test.autoconfigure`).
  3. Jackson saiu do `spring-boot-starter-web` (precisa de
     `spring-boot-starter-jackson`) **e** o Spring Boot 4 migrou para
     Jackson 3 (`tools.jackson.*`) — não existe bean autoconfigurado de
     `com.fasterxml.jackson.databind.ObjectMapper` (Jackson 2 clássico),
     que todos os adapters usam. `JacksonConfiguration` declara esse bean
     manualmente; a classe em si já estava no classpath via
     `com.anthropic:anthropic-java-core` (transitivo do Spring AI).
- **Escopo adiado (deliberado):** validar isso contra um Postgres/Anthropic
  de verdade via `docker-compose` é o próximo item
  (`feature/infra-docker-validation`) — não antecipado aqui para não
  misturar "a fiação está correta" com "o ambiente real funciona".

### `feature/flyway-api-keys`

- **Motivo:** o filtro de Spring Security do próximo item
  (`feature/security-api-key`) precisa de um lugar para validar a chave
  recebida no header `Authorization: Bearer`; sem a tabela, não há como
  avançar.
- **Resolve:** `V4__api_keys_schema.sql` cria `api_keys` (`id`, `name`,
  `key_hash` único, `scopes`/`bot_ids` como `text[]`, `created_at`,
  `last_used_at`, `revoked_at`), conforme ARCHITECTURE.md seções 9 e 15.
  `scopes`/`bot_ids` ficam como array em vez de tabela de junção porque M1
  é single-tenant (`feature/bot-config-m1`) — Postgres não tem FK em
  array, então validar que os valores existem é responsabilidade do
  adapter que vai consumir essa tabela, não do schema. Teste novo em
  `FlywayMigrationTest` prova a unicidade de `key_hash` e que
  `last_used_at`/`revoked_at` nascem nulos.

### `feature/security-api-key`

- **Motivo:** `/v1/messages` estava aberto, sem autenticação nenhuma —
  qualquer um com a URL conseguia mandar mensagem para o bot.
- **Resolve:**
  - `ApiKeyHasher` (SHA-256 hex) e `ApiKeyRepository` (`JdbcClient` contra
    `api_keys`, `feature/flyway-api-keys`) — a chave crua nunca é
    comparada nem armazenada, só o hash.
  - `ApiKeyAuthenticationFilter` (`OncePerRequestFilter`): lê
    `Authorization: Bearer`, acha a chave pelo hash e só autentica se o
    `bot_ids` da chave contiver o bot desta instância (M1 é
    single-tenant — `feature/bot-config-m1`); chave ausente, desconhecida,
    revogada ou de outro bot segue sem autenticar.
  - `SecurityConfiguration`: stateless, sem form login/basic, exige a
    authority `messages:write` em `POST /v1/messages`, com
    `exceptionHandling` explícito (401 para não-autenticado, 403 para
    autenticado sem o escopo). Comportamento confirmado contra o
    comportamento real do Spring Security (anônimo negado → entry point →
    401; autenticado sem escopo → access denied handler → 403), não
    assumido.
  - `SecurityFilterChainTest` prova a cadeia inteira (`@SpringBootTest`
    completo, só `ApiKeyRepository`/`ChannelPort`/`HandleInboundMessage`
    dublados) nos 4 cenários: sem header (401), chave de outro bot (401),
    chave sem o escopo (403), chave válida (200). Confirmado que
    `@WebMvcTest` (usado em `MessagesControllerTest`) não carrega
    `SecurityConfiguration` por padrão — os dois testes continuam
    coexistindo sem conflito.
- **Escopo adiado (deliberado):** gerar/revogar chaves (endpoint ou CLI)
  não existe ainda — M1 assume que alguém insere a linha em `api_keys`
  manualmente. Rate limit por chave é o próximo item
  (`feature/api-rate-limit`).

### `feature/api-rate-limit`

- **Motivo:** uma chave de API comprometida ou um cliente com bug (retry
  em loop) conseguia martelar `/v1/messages` sem limite — cada chamada
  custa uma ida ao LLM.
- **Resolve:**
  - `RateLimitProperties` (`bailey.rate-limit.capacity` /
    `refill-period`) + `RateLimitConfiguration` seguem o mesmo par
    properties/configuration de `BotProperties`/`BotConfiguration`.
    Default de produção: 60 requisições/minuto por chave
    (`application.yml`); o teste usa 1000/min para não interferir nos
    MockMvc existentes.
  - `RateLimitFilter`: um token bucket (Bucket4j,
    `com.bucket4j:bucket4j_jdk17-core`) em memória por chave autenticada
    (`SecurityContextHolder`, mesmo nome usado por
    `ApiKeyAuthenticationFilter`). Roda depois do
    `ApiKeyAuthenticationFilter` na cadeia — só limita quem já foi
    autenticado; requisição anônima não é limitada aqui (vai cair no 401
    de autorização de todo jeito). Excedeu o bucket → `429` sem passar
    pelo resto da cadeia.
  - `RateLimitFilterChainTest` prova o 429 de verdade contra a cadeia
    real do Spring Security, isolado num contexto próprio
    (`@TestPropertySource` com `capacity=1`) para não compartilhar o
    bucket em memória com `SecurityFilterChainTest`.
- **Escopo adiado (deliberado):** bucket é local ao processo — M1 é uma
  única instância. Escalar horizontalmente exigiria um backend
  compartilhado (Redis, que o Bucket4j também suporta), fora do escopo
  de M1.

### `feature/api-problem-details`

- **Motivo:** o único erro padronizado até aqui era `ValidationException`
  (tratado dentro do próprio `MessagesController`); qualquer outra falha
  do core (conflito de versão, timeout do LLM, erro de configuração)
  vazava como um 500 genérico do Spring, sem forma previsível de o
  cliente (ex.: n8n) distinguir "tente de novo" de "não tente de novo".
- **Resolve:**
  - `ApiExceptionHandler` (`@RestControllerAdvice`, `bailey-app/web`)
    centraliza o mapeamento de `bailey-core/port` para HTTP: `
    ValidationException` → 400, `OptimisticLockException` → 409 (conflito
    de concorrência), `TransientException` → 503 (seguro retentar),
    `PermanentException` → 502 (dependência externa, retentar não
    ajuda). Fica fora de `MessagesController` de propósito — vale para
    qualquer controller futuro que lance os mesmos erros.
  - `spring.mvc.problemdetails.enabled: true` (`application.yml`,
    produção e teste) faz até os erros de framework (404, 405 etc.)
    saírem como `application/problem+json`, não só os nossos.
  - `ApiExceptionHandlerTest` prova o mapeamento isoladamente (sem
    MVC); `MessagesControllerTest` ganhou 4 cenários novos (conflito,
    falha transitória, falha permanente, `405` em método não suportado)
    provando que a cadeia real do Spring MVC entrega o status e o
    content-type certos.
- **Escopo adiado (deliberado):** nenhum `type` (URI) customizado por
  erro — RFC 9457 permite omitir (`about:blank` por padrão) e não há
  ainda um catálogo de erros documentado para justificar inventar URIs.

### `feature/observability-logging`

- **Motivo:** o `logback-spring.xml` já declarava os campos MDC
  (`traceId`/`botId`/`conversationId`) desde o scaffold inicial, mas nada
  os preenchia — e os dois únicos logs reais da aplicação (
  `LoggingHandoffPort`) podiam vazar PII (resumo gerado pelo LLM) sem
  nenhum controle.
- **Resolve:**
  - `ObservabilityFilter` (`OncePerRequestFilter`, registrado com
    `Ordered.HIGHEST_PRECEDENCE` via `ObservabilityConfiguration` — antes
    até da cadeia do Spring Security) gera um `traceId` por requisição e
    põe `traceId`/`botId` no MDC, limpando no `finally` (mesmo se a
    cadeia lançar). `MessagesController` passou a usar esse `traceId`
    (via atributo de request) em vez de gerar o seu próprio — unifica o
    que vai pro log com o que é persistido em `messages.trace_id`.
  - `conversationId` é preenchido dentro de
    `PostgresConversationStore.findOrCreateConversation` — é o ponto mais
    cedo possível no pipeline em que a conversa é conhecida, antes da
    chamada ao LLM e do handoff, então os logs de todo o resto da
    requisição já saem correlacionados.
  - Mascaramento de PII no `logback-spring.xml` via
    `MaskingJsonGeneratorDecorator` (nativo do
    `logstash-logback-encoder`, não uma reimplementação nossa): qualquer
    valor que pareça telefone (8–15 dígitos seguidos) ou e-mail é
    substituído antes de serializar o JSON — vale pra `message`, args e
    MDC, não só para os dois logs que existem hoje.
  - **Pegadinha de configuração XML descoberta e documentada aqui:** o
    jeito óbvio (`<jsonGeneratorDecorator class="MaskingJsonGeneratorDecorator">`
    direto sob `<encoder>`) é silenciosamente ignorado pelo Joran
    ("unknown property") porque esse método só existe no *formatter*
    interno do encoder, não no encoder em si; o encoder só expõe
    `addDecorator`, então a tag certa é `<decorator class="...">`. Além
    disso, `RegexValueMasker` não tem construtor sem argumentos (não é
    configurável via XML); quem é configurável é
    `MaskingJsonGeneratorDecorator$ValueMask`, daí `<valueMask><value>
    regex</value><mask>...</mask></valueMask>`.
  - `LogbackPiiMaskingTest` carrega o `logback-spring.xml` de verdade
    (não uma reimplementação em Java) via `JoranConfigurator` e prova a
    máscara na saída JSON real. Descoberta no caminho: um `LoggerContext`
    criado manualmente não inicializa um `MDCAdapter` por conta própria
    (lança NPE ao logar) nem compartilha o adapter estático do
    `org.slf4j.MDC` — o teste precisa do `context.getMDCAdapter()`
    próprio, não do `MDC.put` estático.
- **Escopo adiado (deliberado):** nenhuma tentativa de mascarar nomes
  (`Contact.name`) — não há um padrão determinístico pra reconhecer um
  nome próprio por regex sem arriscar mascarar texto legítimo; fica para
  quando houver um caso concreto de vazamento.

### `feature/infra-datasource-config`

- **Motivo:** ao investigar o `application.yml` de produção, apareceram
  três lacunas reais (não hipotéticas — confirmadas lendo o bytecode dos
  autoconfigures do Spring AI): `spring.ai.anthropic.api-key` e
  `spring.ai.openai.api-key` não têm *nenhum* default na biblioteca (a
  aplicação nunca mandou credencial nenhuma pro provedor de IA até
  agora); e nada excluía `OpenAiChatAutoConfiguration` nem
  `DbSchedulerAutoConfiguration` em produção — este último tentaria usar
  uma tabela `scheduled_tasks` que não existe em nenhuma migração (
  `JobScheduler` é explicitamente "sem adapter necessário para M1").
- **Resolve:**
  - `spring.datasource.url`/`username` passam a vir de `DB_URL`/
    `DB_USERNAME` (com default de dev local); `password` continua sem
    default (`DB_PASSWORD`), falha rápido se não configurado — AGENTS.md
    regra 11 (segredo só por variável de ambiente, nunca em texto no
    `application.yml` versionado — a chave do YAML é só a *referência*
    `${VAR}`, nunca o valor).
  - `spring.ai.anthropic.api-key: ${ANTHROPIC_API_KEY}` e
    `spring.ai.openai.api-key: ${OPENAI_API_KEY}` — o OpenAI é usado só
    para embeddings (pgvector), já que a Anthropic não tem API de
    embeddings própria (ver comentário em `V2__pgvector_schema.sql`).
  - `spring.autoconfigure.exclude` em produção ganha os autoconfigures
    do OpenAI que não usamos (chat/áudio/imagem/moderação) e o
    `DbSchedulerAutoConfiguration` — mantém só `AnthropicChatAutoConfiguration`,
    `OpenAiEmbeddingAutoConfiguration` e `PgVectorStoreAutoConfiguration`
    ativos, que é exatamente o que M1 usa.
  - `spring.ai.vectorstore.pgvector.initialize-schema: false` explícito
    (AGENTS.md regra 13) — o default da biblioteca já é `false` nesta
    versão, mas fica declarado para não depender disso silenciosamente
    numa atualização futura do Spring AI.
  - `ProductionApplicationYmlTest` carrega o `application.yml` real
    (`YamlPropertySourceLoader`, não uma cópia/reimplementação) e prova:
    nenhum segredo literal, defaults de dev corretos, exclusões certas e
    o flag do pgvector desligado.

### `feature/infra-docker-validation`

- **Motivo:** nenhum teste automatizado sobe a aplicação real via
  `docker compose` — só rodando de verdade (imagem construída do zero,
  Postgres fresco, HTTP real) é que lacunas de "cola" entre as peças
  (todas já testadas isoladamente) aparecem. Apareceram três, nenhuma
  coberta por teste nenhum antes disso.
- **Resolve (3 bugs reais, confirmados rodando o stack, não hipotéticos):**
  1. **Flyway nunca migrava nada em produção.** Spring Boot 4 moveu a
     autoconfiguração do Flyway de `spring-boot-autoconfigure` para o
     módulo dedicado `spring-boot-starter-flyway` — só `flyway-core` no
     classpath compila e sobe normal, mas nenhuma migração roda,
     *silenciosamente, sem erro nenhum* (confirmado com o relatório de
     condition evaluation do próprio Spring Boot: `FlywayAutoConfiguration`
     nem aparecia entre os candidatos avaliados). Nenhum teste existente
     pegava isso porque todos ou desligam o Flyway (`application.yml` de
     teste) ou chamam a API do Flyway direto, pulando a autoconfiguração
     do Spring Boot. `FlywayAutoConfigurationTest` (novo) fecha essa
     lacuna: sobe o contexto Spring de verdade contra um Postgres real
     (Testcontainers) e prova que `flyway_schema_history` e as 4 tabelas
     existem *sem nenhuma chamada manual ao Flyway* — exatamente o
     caminho que a aplicação real percorre.
  2. **`/actuator/health` exigia API key.** Uma sonda de orquestrador
     (Docker, Kubernetes) batendo sem credencial sempre veria `401` e
     reiniciaria a aplicação em loop achando que ela está fora do ar.
     `SecurityConfiguration` ganhou `permitAll()` para `/actuator/**`
     (só `health`/`info` são expostos). Novo teste em
     `SecurityFilterChainTest`.
  3. **Mascaramento de PII apagava o `@timestamp` de todo log** em
     relógios de alta resolução (Linux/container — não reproduzia no
     Windows local, só apareceu rodando o container de verdade): o
     regex de telefone (`\d{8,15}`) também casava os dígitos fracionários
     de um timestamp ISO-8601. Corrigido com `(?<!\.\d{0,20})` (exclui
     dígitos depois de um ponto decimal) e elevando o mínimo para 10
     dígitos (reduz, sem eliminar, a chance de um segmento de UUID
     bater por acaso — aceito como limitação conhecida). Novo teste em
     `LogbackPiiMaskingTest` fabrica o formato do timestamp em vez de
     depender da resolução real do relógio da máquina.
  - `docker-compose.yml`: `app` agora passa `ANTHROPIC_API_KEY`/
    `OPENAI_API_KEY` (sem default, vêm do `.env`/shell de quem roda) e
    usa `DB_URL`/`DB_USERNAME` em vez de `SPRING_DATASOURCE_*`, para
    casar com os placeholders introduzidos em
    `feature/infra-datasource-config`.
  - Validado manualmente de ponta a ponta: build da imagem, boot limpo,
    `/actuator/health` público, `POST /v1/messages` sem chave → 401, com
    chave válida inserida direto no Postgres → passa da autenticação e
    chega na validação do envelope (400 `ProblemDetail`), confirmando
    toda a cadeia (filtro de API key, rate limit, controller, pipeline,
    tratamento de erro) ligada corretamente no container real.
- **Escopo adiado (deliberado):** não foi testada uma resposta real de
  IA (exigiria credenciais reais, fora do que essa validação de infra
  deveria fazer — AGENTS.md reserva isso para testes manuais com
  `-Plive`).

### `feature/e2e-m1-sync`

- **Motivo:** cada peça do M1 já tinha teste próprio (adapters, pipeline,
  security, Flyway via autoconfiguração), mas nenhum teste exercitava a
  cadeia inteira junto — exatamente o tipo de lacuna que
  `feature/infra-docker-validation` mostrou que existe mesmo com
  cobertura unitária alta.
- **Resolve:** `EndToEndSyncMessageTest` (`@SpringBootTest` completo +
  Testcontainers Postgres real, migrado pela autoconfiguração real do
  Flyway) prova `POST /v1/messages` de ponta a ponta: chave de API lida
  de uma tabela `api_keys` de verdade, pipeline real
  (Ingest → Policies → Agent → Guardrails → Dispatcher), persistência
  real em `messages`/`conversations`. Só `ChatModel`/`VectorStore` são
  fakes (`TestAiStubsConfiguration`) — nunca chama um provedor de IA
  real. Dois cenários: (1) uma mensagem recebe a resposta do núcleo
  (`strict=false` só para este teste — em modo estrito com o
  `VectorStore` fake sempre vazio, o `Agent` desvia para handoff antes
  de chamar o LLM, o que mascararia exatamente o caminho que este teste
  existe para provar); (2) reenviar o mesmo `message.id` retorna a
  resposta idempotente em vez de processar de novo (confirmado também
  que `messages` não ganha uma segunda linha).

### Revisão de documentação: M1 entregue

- **Motivo:** `AGENTS.md` e `ARCHITECTURE.md` ainda diziam "M1 em
  construção" depois do marco inteiro já estar implementado e testado
  de ponta a ponta — documentação desatualizada é pior que nenhuma,
  porque mente com confiança.
- **Resolve:** `AGENTS.md` (cabeçalho do roadmap) e `ARCHITECTURE.md`
  (seção 21, tabela de roadmap) marcam M1 como entregue, com referência
  à tag `m1-cerebro`. Da seção 24 (decisões em aberto), só o item 2
  ("busca híbrida já no M1 ou só depois") foi de fato decidido pela
  implementação — virou [ADR 0001](adr/0001-busca-vetorial-pura-no-m1.md)
  (M1 entrega busca vetorial pura; híbrida fica para quando um caso real
  mostrar recall ruim em termos exatos). Os outros 5 itens da seção 24
  continuam em aberto de propósito — nada no M1 os decidiu de fato,
  então virar ADR agora seria inventar uma decisão que não foi tomada.

### Migração do documento para dentro do repositório

- **Motivo:** o checklist vivia em `c:\dev\portfolio\docs`, fora do
  controle de versão do projeto — divergia silenciosamente do código e não
  era revisável junto com o PR que ele descreve.
- **Resolve:** move o checklist para `docs/IMPLEMENTATION_CHECKLIST.md`
  dentro do repositório (acompanha `AGENTS.md` na raiz e
  `docs/ARCHITECTURE.md`, já copiados antes). Define o critério objetivo
  para quando um conjunto de features vira um entregável marcável com tag
  (seção "Tags de entrega" acima): só nos marcos M1–M5 do `AGENTS.md`,
  quando completos e demonstráveis de ponta a ponta — não a cada feature.

### `fix/security-error-dispatch` (pós-tag `m1-cerebro`)

- **Motivo:** testando manualmente contra Postgres e Claude reais (depois
  da tag `m1-cerebro`), uma pergunta real voltou `401` em vez de uma
  resposta ou de um erro mapeado. Investigando: qualquer exceção não
  coberta por `ApiExceptionHandler` (nesse caso, um erro do provedor
  Anthropic) aciona o forward interno do `ErrorPageFilter` do Spring Boot
  para `/error`; como a sessão é *stateless* (sem repositório de
  contexto), essa segunda passada pela cadeia de segurança não tem
  autenticação nenhuma para reaproveitar, cai anônima e é negada — o
  cliente via `401` em vez do erro real (`500`, ou um `404` de rota
  inexistente). Mascarava **qualquer** erro não mapeado da API inteira.
  Nenhum teste automatizado pegava isso: cada um testa a segurança OU o
  mapeamento de erro isoladamente (`@WebMvcTest` nem carrega
  `SecurityConfiguration`; os testes de segurança sempre usam exceções já
  mapeadas ou o caminho feliz) — nunca as duas coisas juntas com uma
  falha de verdade no meio.
- **Resolve:** `SecurityConfiguration` ganha `.requestMatchers("/error").permitAll()`,
  ao lado do `/actuator/**` já liberado. `ErrorDispatchSecurityTest`
  (novo) prova isso contra um servidor real (`webEnvironment = RANDOM_PORT`
  + `RestTemplate` simples) — `MockMvc` não reproduz o forward do
  `ErrorPageFilter` (é um mecanismo do container embarcado), por isso
  não dava pra testar isso nos moldes de `SecurityFilterChainTest`.
  **Pegadinha de Spring Boot 4 descoberta no caminho:** `TestRestTemplate`
  saiu de `spring-boot-test` para o módulo `spring-boot-resttestclient`
  (pacote `org.springframework.boot.resttestclient`), mas mesmo
  adicionando a dependência o bean não ficou disponível via
  `@Autowired` neste teste — a autoconfiguração dessa relocação ainda
  não está estável nesta versão; o teste usa um `RestTemplate` comum
  contra `@LocalServerPort` em vez disso.

### `fix/anthropic-output-schema-additional-properties` (pós-tag `m1-cerebro`)

- **Motivo:** testando manualmente contra o Claude de verdade (depois de
  resolver o bug acima e carregar créditos na conta Anthropic), a
  chamada chegou até o provedor e voltou `400`:
  `"output_config.format.schema: For 'object' type, 'additionalProperties'
  must be explicitly set to false"`. O `OUTPUT_SCHEMA` fixo de
  `AnthropicLlmPort` tinha três nodes `object` (raiz, item de `messages`,
  `handoff`) sem essa propriedade. Nenhum teste pegava isso porque todos
  usam um `ChatModel` fake (`StubChatModel`) que nunca valida o schema
  enviado — só a API real da Anthropic valida.
- **Resolve:** adiciona `"additionalProperties": false` aos três nodes
  `object` do `OUTPUT_SCHEMA`. `AnthropicLlmPortTest` ganha um teste que
  percorre o schema de verdade (lido de `AnthropicChatOptions` no
  `lastPrompt()` do `StubChatModel`) recursivamente e falha se qualquer
  node `object` não declarar isso — pega essa classe inteira de erro sem
  precisar de uma chamada real (que só roda manualmente, `-Plive`).

### `feature/pipeline-buffer` (M2)

- **Motivo:** primeiro item do M2 — sem buffer/debounce, cada mensagem
  "picada" do WhatsApp ("oi", "tudo bem?", "queria saber o preço")
  dispararia uma chamada ao Agente cada, gerando respostas fragmentadas
  e caras em vez de um turno só.
- **Resolve:** `Buffer` (novo, core): só agenda/reagenda o job de
  debounce via `JobScheduler` (porta já existia, sem uso até agora) —
  não acumula texto, porque `JobScheduler` não tem leitura, só escrita;
  quem concatena o lote é o handler do job
  (`feature/adapter-job-scheduler`, próximo item). `HandleInboundMessage`
  ganha `handle(..., bufferingEnabled)`: com o flag ligado, uma decisão
  `Continue` das Políticas agenda o debounce em vez de chamar o Agente;
  decisões deterministicas (bloqueio, aviso, transbordo por palavra-chave)
  despacham na hora de qualquer forma — só a chamada cara ao LLM espera
  o lote (ver ajuste documentado em `ARCHITECTURE.md` seção 6.2). Ganha
  também `processBufferedTurn(conversation, combinedMessage, config)`,
  chamado pelo handler do job quando o debounce dispara, reusando
  `runAgent` direto (Ingest/Políticas já rodaram mensagem a mensagem).
  Construtor antigo (sem `Buffer`/`Duration`) continua existindo,
  intacto — `PipelineConfiguration` (bailey-app) não precisa mudar
  nada ainda, porque não há `JobScheduler` real wired (próximo item).
- **Escopo adiado (deliberado):** nenhuma mudança em `bailey-app` —
  nada chama `handle(..., true)` de verdade ainda, só os testes deste
  item usam um `Buffer` real contra um `JobScheduler` fake.

### `feature/pipeline-media` (M2)

- **Motivo:** `InboundMessage` já suporta `AUDIO`/`IMAGE`/`DOCUMENT`
  desde o domínio do M1, mas nada no pipeline sabia o que fazer com
  eles — `Agent` sempre leu `message.text()`, que é `null` para esses
  tipos (só `media` é obrigatório). Sem resolver isso, uma mensagem de
  áudio/imagem chegaria vazia no Agente e nas Políticas (opt-out,
  transbordo por palavra-chave nunca disparariam).
- **Resolve:** `MediaProcessing` (novo, core): áudio vira texto via
  `SpeechToTextPort.transcribe`; imagem vira descrição via
  `VisionPort.describe`; `DOCUMENT` e mídia multimodal direta ao LLM
  ficam fora de escopo (nenhuma porta cobre extração de documento hoje,
  e multimodal direto exigiria mudar `LlmRequest`/`LlmMessage` — maior
  que o que este item pede). Produz só uma cópia em memória com o
  texto resolvido — nunca reescreve a mensagem persistida por `Ingest`
  (o áudio/imagem original continua guardado, como pede
  `ARCHITECTURE.md` seção 6.3).
  `HandleInboundMessage.handle()` aplica a resolução logo depois do
  Ingest, **antes** das Políticas — ordem que bate com a seção 6 do
  `ARCHITECTURE.md` (3. mídia vem antes de 4. Políticas): diferente do
  buffer (que não atrasa Políticas), aqui a ordem literal do documento
  está certa, porque Políticas precisa do texto resolvido para
  detectar opt-out/transbordo em mensagens de áudio.
  Parâmetro `MediaProcessing` no construtor é opcional (`@Nullable`,
  mesmo padrão do `Buffer`) — mensagens `TEXT` passam direto sem ele;
  `PipelineConfiguration` (bailey-app) não precisa mudar, porque ainda
  não há adapter de `SpeechToTextPort`/`VisionPort` (próximos itens).

### `feature/adapter-job-scheduler` (M2)

- **Motivo:** `Buffer` (item anterior) já sabe *chamar* `JobScheduler`,
  mas a porta não tinha nenhuma implementação real — sem isso, o
  debounce nunca persiste em lugar nenhum.
- **Resolve:** `V5__scheduled_tasks_schema.sql` cria a tabela
  `scheduled_tasks` com o DDL **oficial do projeto db-scheduler**
  (copiado verbatim de `postgresql_tables.sql` no repositório upstream,
  versão 17.0.0 — nomes/tipos de coluna não podem ser inventados, a
  biblioteca monta SQL assumindo esse schema exato).
  `DbSchedulerJobScheduler` (novo, `bailey-adapters`) usa
  `SchedulerClient` (não o `Scheduler` completo — não precisa de
  threads de polling nem de handlers registrados só para *enfileirar*
  trabalho) para implementar `scheduleOrReschedule`/`schedule`.
  **Descoberta real, só visível rodando contra Postgres de verdade:**
  `SchedulerClient.reschedule` não devolve `false` quando o job não
  existe (como a assinatura `boolean` sugeria) — ele lança
  `TaskInstanceNotFoundException`. O teste
  (`DbSchedulerJobSchedulerTest`, Testcontainers) pegou isso na
  primeira tentativa; o adapter trata a exceção para cair em
  `schedule()`, em vez de confiar no booleano de retorno.
- **Escopo adiado (deliberado):** nenhum `com.github.kagkarlsson.scheduler.Scheduler`
  real (com polling e handlers) é composto em `bailey-app` ainda — não
  há nenhum trabalho real para executar até o canal WhatsApp e o
  endpoint de webhook existirem (próximos itens). Compor o `Scheduler`
  de verdade, com o handler que lê o lote e chama
  `HandleInboundMessage.processBufferedTurn`, fica para quando essas
  peças existirem.

### `feature/adapter-channel-whatsappcloud` (M2)

- **Motivo:** `ChannelPort` (M1) tinha contrato mas nenhuma implementação
  real de canal externo — sem isso, `JobScheduler`/`Buffer` não têm
  nenhuma mensagem de verdade para processar.
- **Resolve:** `WhatsAppCloudChannelAdapter` (novo, `bailey-adapters`)
  implementa os três métodos de verdade do contrato (templates/janela de
  24h e config por conta ficam para os próximos dois itens do
  checklist):
  - `parseWebhook`: le o envelope oficial da Meta
    (`entry[].changes[].value.{contacts,messages}`) e normaliza para
    `InboundMessage`, cobrindo `text`, `image`, `audio` e `document`.
    Para mídia, a referência usada em `MediaRef.url` é sempre o endpoint
    de consulta da Graph API a partir do `id` opaco
    (`{graphBaseUrl}/{apiVersion}/{mediaId}`), não o campo `url` que a
    Meta vem adicionando ao payload — esse campo está em rollout gradual
    desde 12/11/2025 e "pode não estar disponível imediatamente" (doc.
    oficial da Meta), então não é uma base confiável para todas as
    contas; de qualquer forma os dois caminhos exigem o access token
    para baixar o conteúdo, e resolver isso em bytes de fato é
    responsabilidade de quem consome (`SpeechToTextPort`/`VisionPort`,
    itens seguintes), não deste adapter.
  - `verifyWebhook`: HMAC-SHA256 do corpo bruto da requisição com o app
    secret, comparado (`MessageDigest.isEqual`, à prova de timing
    attack) contra o header `X-Hub-Signature-256` (prefixo `sha256=`).
  - `send`: `POST {graphBaseUrl}/{apiVersion}/{phoneNumberId}/messages`
    só para `ReplyPart.Text` (demais variantes lançam
    `UnsupportedOperationException` — `capabilities()` retorna tudo
    falso de propósito, nada disso está implementado ainda).
- **Descoberta real, só visível rodando contra um HTTP de verdade (WireMock):**
  a primeira versão de `send()` montava a URL da Graph API como string
  absoluta (`"https://graph.facebook.com/..."`) dentro de
  `restClient.post().uri(...)`; um `RestClient` com `baseUrl` apontando
  pro WireMock **não tem efeito** quando a URI passada já é absoluta —
  o teste batia de verdade em `graph.facebook.com` (voltou um erro real
  da Meta, "Invalid OAuth access token", com `fbtrace_id`). Corrigido
  extraindo `graphBaseUrl` como parâmetro do construtor (produção usa
  `https://graph.facebook.com`; o teste aponta pro WireMock).
- **Ajuste de build (não-óbvio):** `org.wiremock:wiremock` depende por
  padrão de um servidor Jetty 11, mas o BOM do Spring Boot 4 gerencia
  `jetty-server`/`jetty-http`/`jetty-io` em 12.x sem gerenciar os
  artefatos `jetty-servlet`/`jetty-webapp` (que ficam em 11.x) —
  classpath misto, o `HttpServerFactoryLoader` do WireMock não encontra
  implementação válida. Troca: `wiremock-jetty12` no lugar do Jetty 11
  padrão (com exclusions no `wiremock` para não trazer os dois), mais
  `org.eclipse.jetty.ee10:*` fixado na mesma `${jetty.version}` do BOM
  (o `wiremock-jetty12` declara esses artefatos na própria versão,
  12.0.30, que não combina com o `jetty-util` 12.1.15 do BOM —
  `NoSuchMethodError` em tempo de execução até alinhar as duas).

### `feature/channel-whatsapp-24h-window` (M2)

- **Motivo:** o item anterior só implementava texto livre em `send()`;
  fora da janela de 24h desde a última mensagem do contato, a Graph API
  rejeita texto livre (erro 131047) — sem essa regra, `send()` mentiria
  sobre poder sempre mandar texto.
- **Resolve:** `SendContext` (core, `bailey-core`) ganhou
  `@Nullable Instant lastInboundMessageAt` — dado genérico (quando foi a
  última mensagem do contato), não específico de WhatsApp; cada canal
  decide se usa. `WhatsAppCloudChannelAdapter.send()`:
  - `ReplyPart.Text`: só envia se `lastInboundMessageAt` estiver dentro
    das últimas 24h (`Clock` injetado, não `Instant.now()` direto, mesmo
    padrão do `Dispatcher`). **Desconhecido (`null`) é tratado como fora
    da janela** — mandar texto livre sem certeza da janela é garantia de
    rejeição pela Meta, então o lado seguro é exigir template.
  - `ReplyPart.Template` (único na lista): sempre permitido, dentro ou
    fora da janela — monta `type: "template"` com `language.code` e,
    se houver `params`, um `components[0].type: "body"` com os
    parâmetros posicionais. `capabilities()` passa a marcar
    `templates: true`.
  - Fora da janela com `Text`: retorna `SendResult` com `success=false`
    (não lança exceção) — o chamador decide se tenta de novo com um
    template; nenhuma chamada HTTP é feita (verificado com
    `wireMock.verify(0, postRequestedFor(...))`).
- **Escopo adiado (deliberado):** quem preenche `lastInboundMessageAt`
  de verdade (consultando `ConversationStore`) é a composição da
  aplicação — ainda não existe, porque o endpoint de webhook e o wiring
  de config (próximos dois itens) ainda não compõem nada que chame
  `ChannelPort.send()`. Botões e listas continuam fora do `ChannelPort`
  WhatsApp (sem item no checklist ainda).

### `feature/adapter-stt-openai` (M2)

- **Motivo:** `MediaProcessing` (item anterior) já sabia *chamar*
  `SpeechToTextPort.transcribe(MediaRef)`, mas a porta não tinha
  implementação real — sem isso, áudio do WhatsApp nunca vira texto.
- **Resolve:** `OpenAiSpeechToTextPort` (novo, `bailey-adapters`) usa o
  `TranscriptionModel` do Spring AI (`spring-ai-starter-model-openai`,
  já dependência do projeto — mesmo padrão do `AnthropicLlmPort` sobre
  `ChatModel`). `MediaRef` ganhou `@Nullable String
  downloadAuthorization` (genérico, não específico de canal, mesmo
  espírito do `lastInboundMessageAt` do item anterior): quando a mídia
  só tem `url` (sem `data`), o adapter baixa o conteúdo anexando esse
  valor como header `Authorization`, se presente.
  **Decisão de design revisitada:** `WhatsAppCloudChannelAdapter`
  (`feature/adapter-channel-whatsappcloud`) sempre referencia mídia pelo
  endpoint de consulta da Graph API a partir do id — e tanto esse
  lookup quanto a URL temporária que ele devolve exigem o mesmo access
  token do WhatsApp para download. Esse adapter agora preenche
  `downloadAuthorization` com esse token (`"Bearer " + accessToken`) ao
  montar o `MediaRef`, mantendo `OpenAiSpeechToTextPort` sem precisar
  saber nada sobre WhatsApp — qualquer canal que precise de autenticação
  para servir sua `url` pode preencher o mesmo campo.
- **Escopo adiado (deliberado):** nenhum bean `SpeechToTextPort` é
  composto em `bailey-app` ainda — `OpenAiAudioTranscriptionAutoConfiguration`
  continua excluída em `application.yml` (só OpenAI para embeddings até
  agora) e `PipelineConfiguration` continua sem `MediaProcessing`
  (mesmo padrão já adotado para `Buffer`/`JobScheduler`: sem canal real
  nem endpoint de webhook compostos ainda, não há nada de verdade para
  processar). Fica para `feature/channel-webhook-endpoint`, que vai
  precisar compor todo esse fiação de uma vez.
- **Classificação de erro (Resilience4j, `TransientException`/
  `PermanentException` — ARCHITECTURE.md seção 18) não entra aqui**:
  é infraestrutura cross-cutting de M5, nenhum outro adapter usa ainda
  (nem `AnthropicLlmPort`); download/transcrição com falha simplesmente
  propaga a exceção do Spring, sem reclassificar.

### `feature/adapter-vision` (M2)

- **Motivo:** `MediaProcessing` já sabia chamar `VisionPort.describe`, mas
  a porta não tinha implementação real — sem isso, imagem do WhatsApp
  nunca vira descrição.
- **Resolve:** `AnthropicVisionPort` (novo, `bailey-adapters`) usa o
  mesmo `ChatModel` do Anthropic já injetado para `LlmPort`
  (`AnthropicLlmPort`) — Claude é nativamente multimodal. Monta um
  `UserMessage` com texto (instrução dada ou uma instrução padrão em
  português) e um `Media` (confirmado lendo o bytecode de
  `AnthropicChatModel`: ele converte `UserMessage.getMedia()` em
  `Base64ImageSource`, ou seja, **exige os bytes**, não aceita URL
  remota — por isso o download de `media.url()` continua necessário
  quando `data()` está ausente, mesmo padrão e mesmo
  `downloadAuthorization` do `OpenAiSpeechToTextPort`).
- **Escolha de provedor (não especificada no checklist, ao contrário do
  STT que pedia OpenAI explicitamente):** Anthropic em vez de OpenAI —
  evita habilitar/configurar mais um provedor só para isto, já que o
  `ChatModel` do Claude já existe, já está configurado via
  `ANTHROPIC_API_KEY` e já foi validado contra a API real nesta sessão
  (tag `m1-cerebro`).
- **Escopo adiado (deliberado):** mesmo padrão dos itens anteriores -
  nenhum bean `VisionPort` é composto em `bailey-app` ainda; fica para
  `feature/channel-webhook-endpoint`.

### `feature/channel-webhook-endpoint` (M2)

- **Motivo:** o único jeito de uma mensagem real de WhatsApp entrar no
  sistema era `/v1/messages` (modo cérebro, síncrono) — faltava a
  entrada de canal (push) de verdade, e os adapters de mídia/visão dos
  dois itens anteriores ainda não estavam compostos em `bailey-app`.
- **Resolve:** `ChannelWebhookController` — `POST
  /channels/{kind}/{accountId}/webhook`, genérico por `kind` (resolve o
  `ChannelPort` certo a partir de `List<ChannelPort>` injetado, chaveado
  por `.kind()` — qualquer novo canal registrado como bean já funciona
  sem mudar o controller). Fluxo: `verifyWebhook` (401 se falhar) →
  `parseWebhook` → `HandleInboundMessage.handle(..., bufferingEnabled=false)`
  para cada mensagem → se houver resposta, despacha via
  `ChannelPort.send()`. `SendContext.lastInboundMessageAt` usa o
  `timestamp()` da própria mensagem recebida — por definição é a última
  mensagem do contato, não precisa de consulta extra. `accountId` no
  path ainda não roteia nada (só existe uma conta por `kind` em M2) -
  reservado para `feature/channel-config-whatsappcloud`.
  **Wiring na composição** (`AiConfiguration`/`PipelineConfiguration`):
  `RestClient`, `SpeechToTextPort` (`OpenAiSpeechToTextPort` sobre
  `TranscriptionModel`), `VisionPort` (`AnthropicVisionPort`),
  `MediaProcessing`, e `HandleInboundMessage` passou a usar o construtor
  com `media` real. `application.yml` de produção parou de excluir
  `OpenAiAudioTranscriptionAutoConfiguration` (agora usado de verdade);
  o de teste continua excluindo (mesmo padrão de isolamento dos outros
  provedores de IA) com um `TranscriptionModel` fake em
  `TestAiStubsConfiguration`. `SecurityConfiguration` libera
  `/channels/**` (autenticação é a assinatura do provedor, não API key).
- **Decisão de escopo (consultado com o usuário):** `bufferingEnabled=false`
  — cada mensagem é processada e despachada na hora, sem agrupar lote.
  `Buffer` (que já sabe *chamar* `JobScheduler.scheduleOrReschedule`) e
  `DbSchedulerJobScheduler` continuam **sem compor** nenhum
  `com.github.kagkarlsson.scheduler.Scheduler` de verdade (com polling +
  handler registrado) — implementar isso de verdade exigiria também um
  método de **leitura** de mensagens pendentes no `ConversationStore`
  (hoje só existe `appendMessage`, escrita) para montar o turno
  combinado antes de chamar `HandleInboundMessage.processBufferedTurn`.
  Escopo grande o suficiente para não entrar de carona neste item - novo
  item dedicado (`feature/pipeline-buffer-scheduler-real`, seção 8),
  explicitamente **antes** da tag `m2-whatsapp` (sem isso, mensagens que
  caem em `PolicyDecision.Continue` com `bufferingEnabled=true` ficariam
  sem resposta).
- **Descoberta real, só visível rodando contra um Postgres de verdade:**
  o `ChannelWebhookControllerTest` falhou com violação de FK
  (`conversations_bot_id_fkey`) até inserir a linha do bot na tabela
  `bots` no `@BeforeEach` — mesmo padrão já usado em
  `EndToEndSyncMessageTest`, só não copiado na primeira tentativa deste
  teste novo.
- **Teste:** `ChannelWebhookControllerTest` usa `RecordingChannelPort`
  (`ChannelPort` falso, só para teste) para provar o ciclo completo sem
  depender de credenciais do WhatsApp — ainda não existem
  (`feature/channel-config-whatsappcloud`, próximo item).

### `feature/channel-config-whatsappcloud` (M2)

- **Motivo:** `WhatsAppCloudChannelAdapter` (desde `feature/adapter-channel-whatsappcloud`)
  só era instanciado em teste — faltava configurar as credenciais reais
  e compor o bean de verdade em `bailey-app`.
- **Resolve:** `WhatsAppCloudProperties` (`@ConfigurationProperties`,
  prefixo `bailey.channels.whatsapp-cloud`) lê `access-token`,
  `phone-number-id`, `app-secret`, `verify-token` (todas sem default -
  AGENTS.md regra 11) e `api-version` (default `v21.0`).
  `WhatsAppCloudChannelConfiguration` compõe o bean `ChannelPort` real
  **condicional** a `enabled=true` (`@ConditionalOnProperty`).
  `WhatsAppCloudWebhookVerificationController` — novo `GET
  /channels/whatsapp-cloud/{accountId}/webhook`, o handshake da Meta
  (`hub.mode=subscribe` + `hub.verify_token` + `hub.challenge`) que
  tinha ficado explicitamente adiado no item anterior — também
  condicional a `enabled=true`. Específico da Meta, por isso é um
  controller separado do `ChannelWebhookController` genérico (que só
  trata `POST`), não faz parte do contrato `ChannelPort`.
- **Decisão de design (não pedida explicitamente pelo checklist, mas
  necessária): por que `enabled` e não só checar se as credenciais
  estão em branco?** `WhatsAppCloudChannelAdapter` valida no construtor
  que `accessToken`/`phoneNumberId`/`appSecret`/`apiVersion` não sejam
  vazios (lança `IllegalArgumentException`) — se o bean fosse
  incondicional, qualquer ambiente sem essas variáveis (dev local,
  CI) **falharia o startup inteiro** da aplicação, quebrando o padrão
  já estabelecido para `ANTHROPIC_API_KEY`/`OPENAI_API_KEY` no
  `docker-compose.yml` ("sem eles o app ainda sobe, só falha ao usar").
  Por isso: uma flag booleana explícita (`enabled`, default `false`,
  `@ConditionalOnProperty`) em vez de inferir a partir do conteúdo das
  credenciais — explícito, sem ambiguidade sobre o que conta como
  "configurado".
- **Teste:** `WhatsAppCloudChannelConfigurationTest` usa
  `ApplicationContextRunner` (mesmo padrão de `RateLimitPropertiesTest`)
  para provar o binding das properties e, principalmente, que **nenhum**
  bean `ChannelPort` existe quando `enabled=false` (ou ausente) e que o
  bean real (`WhatsAppCloudChannelAdapter`, `kind()="whatsapp-cloud"`)
  aparece quando `enabled=true`. `WhatsAppCloudWebhookVerificationControllerTest`
  testa o handshake isoladamente (sem subir o Spring context).
  `application.yml`/`docker-compose.yml` de teste continuam com
  `enabled` ausente (= `false` por default) — nenhum teste de contexto
  completo precisa de credenciais fake do WhatsApp.

### `feature/pipeline-buffer-scheduler-real` (M2)

- **Motivo:** `Buffer` (desde `feature/pipeline-buffer`) só sabia *agendar*
  o job `process_buffered_turn` via `JobScheduler` — ninguém processava
  esse job de verdade. `ChannelWebhookController` usava
  `bufferingEnabled=false` por decisão deliberada (ver Histórico de
  `feature/channel-webhook-endpoint`), então o debounce nunca agrupava
  mensagens, só processava uma a uma.
- **Resolve (várias peças novas, todas necessárias para fechar o ciclo):**
  - `ConversationStore` ganhou três métodos: `findPendingInboundMessages`
    (mensagens inbound desde a última resposta), `markOutboundSent`
    (corta o que fica pendente), `findSourceRef` (de qual canal veio a
    conversa — `findOrCreateConversation` já recebia `SourceRef` mas
    descartava o parâmetro). `Dispatcher.dispatch()` chama
    `markOutboundSent` depois de persistir qualquer resposta.
  - `PostgresConversationStore` implementa os três sobre
    `V6__conversations_source_and_outbound_tracking.sql` (colunas novas
    em `conversations`: `source_kind`, `channel_account_id`,
    `last_outbound_at`).
  - `HandleInboundMessage.handleBufferedMessages(conversation, pending, config)`
    (novo, core): monta o turno combinado a partir das mensagens
    pendentes, resolvendo mídia de novo (áudio/imagem) — a mensagem
    persistida pelo `Ingest` é a original, sem o texto resolvido em
    memória da primeira passada por `handle()`, que nunca é
    repersistido.
  - `ProcessBufferedTurnHandler` (novo, `bailey-app`): o handler de
    verdade do job — lê o payload, busca mensagens pendentes, chama
    `handleBufferedMessages`, resolve o `ChannelPort` certo via
    `ChannelPortRegistry` (extraído de dentro de
    `ChannelWebhookController` para ser compartilhado) e despacha via
    `ChannelPort.send()`.
  - `SchedulerConfiguration` (novo, `bailey-app`): compõe um
    `com.github.kagkarlsson.scheduler.Scheduler` de verdade (ele mesmo
    implementa `SchedulerClient`, reaproveitado por
    `DbSchedulerJobScheduler`) com a task `process_buffered_turn`
    registrada (`Tasks.oneTime(...)`), com `pollingInterval(1s)`.
    `ChannelWebhookController` passa a usar `bufferingEnabled=true`.
  - `bailey.pipeline.debounce-window` (nova property, default `PT6S` —
    ARCHITECTURE.md seção 6.2) injetada via `@Value` direto em
    `PipelineConfiguration` (não criei uma classe `@ConfigurationProperties`
    só para um valor — não se justificava).
- **Ciclo de dependência real entre beans (não entre classes do core):**
  `handleInboundMessage` precisa de `buffer` → `jobScheduler` →
  `scheduler` → `processBufferedTurnTask` → `processBufferedTurnHandler`,
  que por sua vez precisa de volta de `handleInboundMessage` (para
  chamar `handleBufferedMessages` quando o job dispara). `@Lazy` não
  resolve — `HandleInboundMessage` é `final`, CGLIB não gera
  subclasse-proxy para ela. Quebrado com `ObjectProvider<HandleInboundMessage>`
  em `ProcessBufferedTurnHandler` em vez do bean direto — resolvido só
  no primeiro uso real, nunca durante a criação dos beans.
- **`SchedulerConfiguration` é condicional a `spring.flyway.enabled=true`:**
  só faz sentido fazer polling contra `scheduled_tasks` quando ela
  existe de verdade (migrada pelo Flyway). `BaileyApplicationTests`
  (H2, Flyway desligado) ficaria sem conseguir iniciar o `Scheduler` -
  `HandleInboundMessage` recebe `@Nullable Buffer`, resultado: contextos
  sem Flyway simplesmente não têm debounce (ninguém ali chama
  `handle(..., bufferingEnabled=true)` de qualquer forma).
- **Descoberta real, só visível rodando contra um Postgres de verdade
  (a mais cara desta sessão até agora): `markOutboundSent(ConversationId, Instant at)`**
  — a primeira versão aceitava um `Instant` vindo da aplicação e
  comparava com `created_at` das mensagens (gerado pelo Postgres via
  `now()`). Um teste que inseria uma mensagem, marcava
  `markOutboundSent(Instant.now())` e inseria outra mensagem logo depois
  falhava **de forma consistente e repetível** (não era timing/sleep
  insuficiente — uma hipótese inicial errada que só mascarou o
  problema). Investigado via query direta: `last_outbound_at` estava
  sendo gravado **19 segundos depois** dos `created_at` das duas
  mensagens, mesmo todas as operações acontecendo em menos de 1 segundo
  de parede. Causa: desvio de relógio entre o host (JVM, onde
  `Instant.now()` é lido) e o container do Postgres (onde `now()` é
  calculado) — comum em Docker Desktop/WSL2 no Windows depois de o host
  ficar suspenso/hibernado, até o NTP da VM resincronizar. **Fix
  correto:** `ConversationStore.markOutboundSent` perdeu o parâmetro
  `Instant` — `PostgresConversationStore` usa `now()` do próprio
  Postgres (mesma fonte de tempo de `created_at`, sem comparar relógios
  diferentes); os fakes em memória nunca dependeram do parâmetro de
  verdade (usam ordem/índice de inserção, não timestamp).
- **Teste:** `ProcessBufferedTurnEndToEndTest` (novo) prova o fluxo
  completo contra Postgres real via Testcontainers: duas mensagens
  rápidas sem decisão determinística de Políticas não geram resposta
  imediata; depois da janela de debounce (`PT1S` neste teste) e do
  Scheduler real processar o job, exatamente uma resposta combinada é
  despachada via `ChannelPort.send()` — `ChannelWebhookControllerTest`
  precisou trocar sua mensagem de teste para uma com palavra-chave de
  transbordo (decisão determinística, despachada na hora), já que
  `bufferingEnabled=true` manda qualquer mensagem neutra para o buffer
  assíncrono.
- **Limitação conhecida, não resolvida aqui (documentada para quem for
  usar áudio/imagem com buffer real):** `MediaRef.downloadAuthorization()`
  não é persistido na tabela `messages` — só `media_url`/`media_mime_type`.
  Uma mensagem de áudio/imagem que peça autenticação para download (ex.:
  WhatsApp) e caia no buffer perde essa informação ao ser relida por
  `findPendingInboundMessages`, impedindo `SpeechToTextPort`/`VisionPort`
  de baixar o conteúdo depois do debounce.

### `feature/adapter-channel-evolution` (M2)

- **Motivo:** o checklist pede provar que `ChannelPort` aguenta um
  segundo provedor sem mudar o core — até aqui só havia um canal real
  (WhatsApp Cloud API).
- **Resolve:** `EvolutionChannelAdapter` (novo, `bailey-adapters`) —
  canal WhatsApp "pessoal" via Baileys (Evolution API, self-hosted),
  contrato bem diferente do oficial, pesquisado contra fontes reais
  antes de implementar (nunca inventado):
  - `parseWebhook`: payload `{"event": "messages.upsert", "data":
    {"key": {remoteJid, fromMe, id}, "pushName", "message": {...}}}`.
    Ignora silenciosamente (`List.of()`, não erro) eventos que não são
    `messages.upsert`, mensagens com `fromMe=true` (eco do próprio bot)
    e mensagens de grupo (`remoteJid` terminando em `@g.us`) — nenhum
    desses é "mensagem nova de um contato", mas também não é payload
    malformado. Texto vem de `message.conversation` ou
    `message.extendedTextMessage.text` (mensagem com reply/contexto).
  - `verifyWebhook`: **não é HMAC do corpo** (diferente do WhatsApp
    Cloud) — a Evolution autentica webhooks com um header estático
    configurável (`apikey`, Bearer ou JWT, dependendo da instalação);
    implementado o caso mais simples e documentado: comparação
    timing-safe do header `apikey` contra o valor configurado.
  - `send`: `POST {baseUrl}/message/sendText/{instance}`, header
    `apikey`, corpo `{"number", "text"}` — só `ReplyPart.Text`.
    `capabilities()` é `(false, false, false)` **permanentemente**, não
    por escopo atual: Baileys não tem o conceito de template
    aprovado/janela de 24h (exclusivo da API oficial do WhatsApp
    Business) — diferente do WhatsApp Cloud, não há um item futuro de
    "janela de 24h" para este canal.
- **Limitação de design real, documentada em vez de contornada:**
  mensagens de mídia (áudio/imagem) no protocolo Baileys chegam
  **criptografadas** — a `url` do payload original exige `mediaKey`/
  `fileEncSha256` para descriptografar, não é um GET simples como no
  WhatsApp Cloud API. A Evolution só resolve isso sozinha quando a
  instância está configurada com `webhook.base64=true` (manda os bytes
  prontos em `message.base64`); sem essa configuração, o único caminho
  é uma chamada **POST** (não GET) a
  `/chat/getBase64FromMediaMessage/{instance}` — incompatível com
  `MediaRef.url` (pensado para GET simples, usado por
  `OpenAiSpeechToTextPort`/`AnthropicVisionPort`). Por isso: mídia sem
  base64 inline lança `ValidationException` com uma mensagem clara, em
  vez de criar um `MediaRef` que ninguém conseguiria resolver depois.
- **Teste:** `EvolutionChannelAdapterTest`, mesmo padrão do
  `WhatsAppCloudChannelAdapterTest` (WireMock para `send`, fixtures JSON
  reais para `parseWebhook`) — prova inclusive os casos de payload
  ignorado (evento errado, eco, grupo) e a rejeição de mídia sem base64
  inline.

### `feature/e2e-m2-whatsapp` (M2)

- **Motivo:** entrega do marco M2 — provar o fluxo completo de FAQ pelo
  canal WhatsApp real de ponta a ponta, não só por partes (os testes
  anteriores usavam `RecordingChannelPort`, um canal falso, para isolar
  o pipeline/scheduler do canal de verdade).
- **Resolve:** `EndToEndWhatsAppFaqTest` (novo, `bailey-app`) — dois
  testes contra o **stack real do WhatsApp Cloud API**:
  - Webhook com o payload oficial da Meta de verdade, assinado com
    `X-Hub-Signature-256` (HMAC-SHA256 real, calculado no teste com o
    mesmo `app-secret` configurado).
  - `WhatsAppCloudChannelAdapter` real (não falso) — `enabled=true`,
    `graphBaseUrl` apontando para um WireMock que simula o Graph API da
    Meta (`graph-base-url` ganhou suporte a configuração via
    `WhatsAppCloudProperties`/`WhatsAppCloudChannelConfiguration`, que
    só aceitavam o default `https://graph.facebook.com` até aqui).
  - Pipeline real completo: `bufferingEnabled=true` de verdade, a
    pergunta cai em `PolicyDecision.Continue` e só é respondida depois
    da janela de debounce (`PT1S` neste teste) pelo Scheduler real —
    por isso o teste faz polling (`awaitUntil`), igual
    `ProcessBufferedTurnEndToEndTest`, em vez de esperar a resposta
    dentro do próprio `POST` do webhook.
  - Resposta despachada de volta via uma chamada `POST` real ao Graph
    API simulado (WireMock), com o corpo exato esperado.
  - Um segundo teste prova que uma assinatura inválida é rejeitada
    **antes** de tocar no pipeline (nenhuma chamada ao Graph API).
  - `LlmPort`/`VectorStore` seguem fakes (`TestAiStubsConfiguration`,
    `knowledge.strict=false`) — AGENTS.md proíbe chamar um provedor de
    IA real em teste automatizado, e o RAG real contra pgvector já tem
    cobertura própria (`PgVectorKnowledgePortTest`). O ganho real deste
    teste é o canal, não o conteúdo gerado pelo LLM.
  - Precisou adicionar `wiremock`/`wiremock-jetty12` como dependência de
    teste de `bailey-app` (só existia em `bailey-adapters`, onde os
    adapters de canal são testados isoladamente) — primeira vez que
    `bailey-app` simula um provedor HTTP externo em teste, não só
    Testcontainers/MockMvc.

### `feature/pipeline-handoff-timeout` (M3)

- **Motivo:** primeiro item do marco M3 — hoje um transbordo
  (`HANDOFF_PENDING`) só volta pro bot se alguém chamar algo manualmente;
  sem um atendente real ainda disponível nos testes/produção, nada
  libera a conversa de volta automaticamente se o atendimento não
  acontecer (ARCHITECTURE.md seção 11).
- **Resolve:** dois novos casos de uso puros no core, testados com fakes
  (`HandoffTimeoutTest`, `ReleaseHandoffTest`, TDD):
  - `HandoffTimeout` (novo, mesmo padrão do `Buffer`): só agenda/reagenda
    um job `release_handoff_timeout` por conversa via `JobScheduler`,
    não lê nem cancela nada.
  - `ReleaseHandoff` (novo): devolve a conversa pro bot
    (`HANDOFF_PENDING`/`HUMAN_ACTIVE` → `BOT_ACTIVE`) e emite
    `handoff.released` com um `reason` livre (`"timeout"`/`"manual"`).
    Idempotente por desenho: se a conversa já não estiver em nenhum dos
    dois estados de origem (já liberada, ou fechada), não faz nada — por
    isso **não foi preciso adicionar cancelamento ao `JobScheduler`**: o
    job do timeout, ao disparar, encontra um no-op se um atendente já
    liberou/assumiu antes.
  - `Dispatcher` ganha um construtor novo (7 args) com
    `@Nullable HandoffTimeout`/`@Nullable Duration` — ao abrir um
    transbordo, agenda o timeout só se os dois estiverem presentes; o
    construtor antigo (5 args, usado por `PipelineConfiguration` hoje)
    delega para o novo com `null, null`, preservando o comportamento
    atual sem mudar nenhum call site existente.
  - **Deliberadamente não fez nesta branch** (mesmo padrão adotado para
    o `Buffer` em `feature/pipeline-buffer`, antes do Scheduler real
    existir): não registrou nenhum bean `HandoffTimeout` real em
    `PipelineConfiguration`/`SchedulerConfiguration`, nem um handler/task
    real para o job `release_handoff_timeout`. Fazer isso agora
    agendaria um job contra o `Scheduler`/db-scheduler real sem nenhum
    `OneTimeTask` registrado pra ele, o que falha em tempo de execução.
    Essa fiação (handler real + liberação manual via API) é o próximo
    item (seção 14 do checklist).

### `feature/pipeline-close-conversation` (M3)

- **Motivo:** terceiro e último caso de uso novo do core para M3 — hoje
  nada transiciona uma conversa para `CLOSED`; sem isso, não há como
  encerrar formalmente um atendimento nem emitir `conversation.closed`
  para quem assina eventos.
- **Resolve:** `CloseConversation` (novo, mesmo formato de
  `ReleaseHandoff`: `ConversationStore` + `EventPublisher` +
  `TransactionRunner` + `Clock`), testado com fakes (`CloseConversationTest`,
  TDD). Diferença deliberada em relação a `ReleaseHandoff`: só o caso
  "já fechada" é tratado como no-op idempotente (não reemite o evento);
  fechar uma conversa ainda em `HANDOFF_PENDING` propaga o
  `IllegalStateException` que `Conversation.withState` já lança para
  transições inválidas (`HANDOFF_PENDING` só pode ir para `HUMAN_ACTIVE`
  ou `BOT_ACTIVE` — ARCHITECTURE.md seção 11) em vez de engolir o erro —
  ao contrário do timeout automático, fechar é uma ação explícita de
  quem chama (futura API, seção 14), e um pedido de fechamento numa
  conversa que ainda não passou por um atendente deve ser um erro
  visível, não um no-op silencioso.
- Com isso, os três casos de uso novos do core do marco M3 (seção 11)
  estão completos; o próximo passo é a entrega real de transbordo
  (seção 12) e, antes disso, a fiação do handler real do timeout +
  endpoints de liberação/fechamento manual (seção 14), que finalmente
  liga `HandoffTimeout`/`ReleaseHandoff`/`CloseConversation` a
  infraestrutura de verdade.

### `feature/adapter-handoff-webhook` (M3)

- **Motivo:** primeiro adapter de entrega real de transbordo — hoje o
  único `HandoffPort` é `LoggingHandoffPort` (só loga); sem entrega de
  verdade, nenhum sistema externo (CRM, planilha, bot interno de
  atendimento) sabe que um transbordo foi aberto.
- **Resolve:** `WebhookHandoffPort` (novo, `bailey-adapters`, testado
  com WireMock): `open`/`forwardUserMessage` via `POST` assinado
  (`X-Bailey-Event-Id`/`X-Bailey-Timestamp`/`X-Bailey-Signature`, HMAC-SHA256
  sobre `timestamp + "." + body` — mesmo esquema documentado para a
  entrega de eventos de outbox na seção 10 do `ARCHITECTURE.md`, que
  também teve o nome dos headers corrigido de `X-Atendente-*` para
  `X-Bailey-*` nesta branch — resquício do nome antigo do projeto).
  Falhas HTTP virem `TransientException` (5xx/timeout) ou
  `PermanentException` (4xx) — primeiro uso real desses dois tipos,
  que existiam como scaffold desde M1 sem nenhum lançador; já mapeados
  por `ApiExceptionHandler`.
  - `HandoffConfiguration` ganha seleção por propriedade
    (`bailey.handoff.adapter=logging|webhook`, default `logging` —
    mesmo padrão único-bean do `WhatsAppCloudChannelConfiguration`,
    `HandoffConfigurationTest` novo); `webhook` exige
    `bailey.handoff.webhook.url`/`.secret` (falha no startup se
    ausentes, mesmo padrão de validação de configuração obrigatória
    usado em outros adapters reais).
  - **Deliberadamente não fez nesta branch**: não criou a tabela
    `handoffs` nem mudou o pipeline para chamar `forwardUserMessage` de
    verdade. Ao desenhar o payload de `open`, ficou claro que nada no
    pipeline hoje chama `forwardUserMessage` (mensagens recebidas
    durante `HANDOFF_PENDING`/`HUMAN_ACTIVE` só são silenciadas por
    `Policies`/`HandleInboundMessage` — AGENTS.md regra 9 é sobre a
    *resposta do bot*, não sobre rotear a mensagem do usuário pro
    atendente) — gap que nenhum item anterior cobria. Virou um item novo
    e explícito (`feature/pipeline-forward-to-handoff`, seção 12) em vez
    de ser resolvido por acidente dentro deste.

### `feature/adapter-handoff-whatsapp-notify` (M3)

- **Motivo:** segundo adapter de entrega de transbordo — para clientes
  pequenos sem CRM/webhook próprio, avisar um número humano direto pelo
  WhatsApp já configurado é mais simples que montar um receptor de
  webhook (ARCHITECTURE.md seção 8: "útil para clientes pequenos").
- **Resolve:** `WhatsAppNotifyHandoffPort` (novo, `bailey-adapters`):
  `open`/`forwardUserMessage` montam uma mensagem de texto legível
  (contato, departamento, resumo/texto da mensagem) e chamam
  `ChannelPort.send` do canal **já configurado** na instância (Cloud API
  ou Evolution) — não é um canal novo, reaproveita o que `ChannelWebhookController`
  já usa para falar com o cliente. `SendContext.lastInboundMessageAt`
  vai `null` de propósito: não há como saber quando o atendente mandou
  a última mensagem pro número do bot, e isso é correto mesmo no
  WhatsApp Cloud API real (mensagem livre só dentro da janela de sessão
  de quem recebe — notificar o atendente é, para a Meta, uma conversa
  de negócio como qualquer outra). Falha no `send()` vira
  `PermanentException` (um `SendResult.error()` não distingue
  transitório de definitivo, então não dá pra escolher entre
  `TransientException`/`PermanentException` com segurança aqui).
  - `HandoffConfiguration` ganha `bailey.handoff.adapter=whatsapp-notify`,
    resolvendo o `ChannelPort` pelo `ChannelPortRegistry` já existente
    (`bailey.handoff.whatsapp-notify.channel-kind`, default
    `whatsapp-cloud`) — falha no startup se o `attendant-phone-number`
    não vier configurado ou se o `channel-kind` não corresponder a
    nenhum canal habilitado (`HandoffConfigurationTest` ampliado).
  - Mesma lacuna observada em `feature/adapter-handoff-webhook`
    continua deliberadamente fora de escopo aqui: `forwardUserMessage`
    tem uma implementação real, mas nada no pipeline a chama ainda
    (`feature/pipeline-forward-to-handoff`, seção 12, segue pendente).

### `feature/adapter-handoff-chatwoot` (M3)

- **Motivo:** terceiro e último adapter de entrega de transbordo — para
  clientes que já usam Chatwoot como caixa de entrada de atendimento,
  o transbordo precisa aparecer lá como uma conversa de verdade, não só
  um webhook genérico ou uma mensagem de WhatsApp pro atendente.
- **Pesquisa (antes de implementar, sem inventar contrato)**: consultei
  a documentação oficial da **Application API** do Chatwoot
  (developers.chatwoot.com/api-reference — distinta da Client API
  pública de widget, que usa `inbox_identifier`/`contact_identifier`
  para visitantes de site, não se aplica aqui). Confirmei: autenticação
  por header `api_access_token` (token de agente/conta, não HMAC);
  `POST /api/v1/accounts/{account_id}/contacts` (exige `inbox_id`);
  `POST /api/v1/accounts/{account_id}/conversations` (exige `source_id`,
  aceita `contact_id`/`inbox_id`/`status`); `POST
  /api/v1/accounts/{account_id}/conversations/{id}/messages` (exige
  `content`, aceita `message_type` incoming/outgoing e `private`).
- **Resolve:** `ChatwootHandoffPort` (novo, `bailey-adapters`, testado
  com WireMock): `open` cria o contato, a conversa (`source_id` =
  `"bailey-" + conversationId`, estável e único por conversa Bailey) e
  uma **nota privada** (`private: true`) com o resumo da decisão — nota,
  não mensagem, porque essa conversa Chatwoot não está de fato ligada
  ao WhatsApp real do contato (quem entrega de verdade pro cliente
  continua sendo o `ChannelPort` do Bailey); `forwardUserMessage` posta
  a mensagem do usuário como `message_type: incoming`, não privada, pra
  aparecer no histórico da conversa como se fosse o próprio contato
  escrevendo — é exatamente isso que é, só relayado.
  - **Decisão de design**: `HandoffTicket.id()` guarda o **id da
    conversa criada no Chatwoot** (`String.valueOf(chatwootConversationId)`),
    não um UUID aleatório como os outros dois adapters — é o único jeito
    de `forwardUserMessage` saber em qual conversa Chatwoot postar sem
    precisar de uma tabela de mapeamento própria só para isso. Nada no
    contrato de `HandoffTicket`/`HandoffPort` exige um formato
    específico para `id()`, então isso não quebra nada.
  - `HandoffConfiguration` ganha `bailey.handoff.adapter=chatwoot`,
    exigindo `base-url`/`account-id`/`api-access-token`/`inbox-id`
    configurados (`HandoffConfigurationTest` ampliado outra vez).
  - **Limitação conhecida, não resolvida**: não verifica/reusa um
    contato Chatwoot existente pelo `identifier` — cada transbordo cria
    um contato novo, mesmo que seja o mesmo número de telefone de um
    transbordo anterior. Aceitável para o escopo atual (um
    `HandoffTicket` por transbordo); revisar se duplicidade de contato
    no Chatwoot virar um problema real em uso de verdade.
  - Com isso, os três adapters de entrega de transbordo da seção 12
    (`webhook`/`whatsapp-notify`/`chatwoot`) estão completos. A lacuna
    de roteamento de mensagens durante `HANDOFF_PENDING`/`HUMAN_ACTIVE`
    (`feature/pipeline-forward-to-handoff`) segue como o próximo item
    dessa seção.

### `feature/pipeline-forward-to-handoff` (M3)

- **Motivo:** fechar a lacuna identificada em todos os três adapters de
  entrega de transbordo anteriores — `HandoffPort.forwardUserMessage`
  tinha implementação real nos três, mas nada no pipeline a chamava.
  Mensagens do usuário recebidas depois de pedir um atendente
  simplesmente desapareciam (`BlockSilently` sem nenhum efeito).
- **Descoberta ao investigar, antes de implementar**: `ConversationState.botMayRespond()`
  só excluía `HUMAN_ACTIVE` (`this != HUMAN_ACTIVE`) — uma conversa em
  `HANDOFF_PENDING` (pedido feito, atendente ainda não assumiu) **não**
  era bloqueada, então o bot continuava respondendo normalmente nesse
  estado. Isso não era o item pedido originalmente, mas é o mesmo bug:
  sem bloquear `HANDOFF_PENDING` também, não haveria nenhum momento em
  que uma mensagem do usuário precisasse ser roteada em vez de
  respondida pelo bot. Resolvido como parte desta branch, não um item
  separado — a correção (`this == BOT_ACTIVE || this == CLOSED`,
  preservando o comportamento já existente de `CLOSED`) é uma linha,
  sem efeito colateral em nenhum teste existente (nenhum cobria esse
  caso) — `ConversationTest` ganhou um caso novo (`handoffPendingNeverResponds`).
- **Resolve:**
  - `ConversationStore` ganha `saveHandoffTicket`/`findHandoffTicket`
    (um ticket ativo por conversa, sobrescrito a cada novo transbordo) —
    implementado em `InMemoryConversationStore` (core), `FakeConversationStore`
    (`bailey-test-support`) e `PostgresConversationStore` (migração
    `V7__handoffs_schema.sql`, nova tabela `handoffs`).
  - `Dispatcher.dispatch()` agora guarda o `HandoffTicket` retornado por
    `handoffPort.open(...)` (antes descartado) via `saveHandoffTicket`.
  - `Dispatcher` ganha `forwardToHandoff(conversation, message)`: lê o
    ticket da conversa e chama `handoffPort.forwardUserMessage` se
    existir; no-op se não (handoff já liberado, ou nunca houve um).
    Sem transação própria — só leitura + uma chamada externa, nada pra
    manter atômico.
  - `HandleInboundMessage.handle()`: no caso `PolicyDecision.BlockSilently`,
    se o estado da conversa é `HANDOFF_PENDING`/`HUMAN_ACTIVE`, chama
    `dispatcher.forwardToHandoff` antes de retornar vazio — opt-out e
    off-hours `register_only` (os outros dois motivos de `BlockSilently`)
    continuam sem encaminhar nada, correto (não há transbordo ativo).
  - Testes novos em `DispatcherTest` (persistência do ticket,
    `forwardToHandoff` com e sem ticket) e `HandleInboundMessageTest`
    (`HANDOFF_PENDING` bloqueia e não chama o Agente; `HUMAN_ACTIVE`
    encaminha a mensagem pro ticket aberto) — TDD, com `InMemoryHandoffPort`
    (fake local do core) ganhando rastreamento real de mensagens
    encaminhadas (antes era um no-op comentado "não exercitado pelo
    Dispatcher").
  - Com isso, a seção 12 do marco M3 está completa de ponta a ponta:
    decisão de transbordo → entrega real (três adapters) → ticket
    persistido → mensagens subsequentes roteadas, não silenciadas.

### `feature/channel-webhook-subscriptions-api` (M3)

- **Motivo:** primeiro passo da entrega de eventos de integração — antes
  de existir qualquer job de entrega, precisa existir onde cadastrar
  quem quer receber o quê (`ARCHITECTURE.md` seção 9: `POST /v1/webhooks/subscriptions`,
  escopo `events:manage`).
- **Resolve:**
  - Migração `V8__webhook_subscriptions_schema.sql`: tabela
    `webhook_subscriptions` (`bot_id`, `url`, `secret`, `event_types`).
    `event_types` em `jsonb`, não `text[]` — evita a fricção de bind de
    array Postgres via `JdbcClient` (confirmada em `ApiKeyRepositoryTest`,
    que precisa de `Connection.createArrayOf` direto, não dá pra fazer
    só com `JdbcClient.param()`); mesmo padrão já usado para dados
    estruturados nesta base (`outbox_events.payload`).
  - `WebhookSubscriptionRepository`/`WebhookSubscription` (novos,
    `bailey-adapters`, testados com Testcontainers) — só escrita por
    enquanto (`create`); leitura para o job de entrega é
    `feature/adapter-webhook-delivery`.
  - `WebhookSubscriptionsController`/`WebhookSubscriptionRequest` (novos,
    `bailey-app`) — primeiro endpoint da API a de fato desserializar um
    corpo JSON num DTO Java (`@Valid @RequestBody`, Bean Validation,
    AGENTS.md regra 5); todo o resto da API até aqui usava
    `RawRequest`/`Map` crus. `event_types` ganhou `@JsonProperty`
    explícito (sem estratégia de naming snake_case global configurada
    no projeto — mudar isso agora teria efeito amplo e não testado em
    toda a API; escopo deste item é só o campo novo).
  - `SecurityConfiguration` ganha `requestMatchers(POST, "/v1/webhooks/subscriptions").hasAuthority("events:manage")`
    (escopo já documentado desde M1, nunca antes exigido por nenhum
    endpoint real) — `SecurityFilterChainTest` ampliado com os três
    casos (sem chave, sem escopo, escopo certo).
  - **Escopo deliberadamente menor que "CRUD"**: só `POST` (criar) —
    `ARCHITECTURE.md` não documenta `GET`/`DELETE` para este recurso;
    não inventei esses endpoints. Se precisar listar/remover assinaturas
    depois, é um item novo.
  - `bot_id` da assinatura vem de `BotProperties` (instância), não do
    corpo da requisição — mesmo modelo de M1 (um bot por instância) já
    usado por `ApiKeyAuthenticationFilter`.

### `feature/adapter-webhook-delivery` (M3)

- **Motivo:** último item da seção 13 — assinatura de webhook (item
  anterior) sem nada que de fato entregue é só metade do trabalho;
  fecha a entrega de eventos de integração de ponta a ponta.
- **Resolve:**
  - Migração `V9__webhook_deliveries_schema.sql`: uma linha por par
    (evento, assinatura), `UNIQUE (event_id, subscription_id)` — não
    reentrega o mesmo evento pra mesma assinatura duas vezes mesmo que
    o fan-out rode de novo antes do evento mudar de status.
  - `WebhookDeliveryJob` (novo, `bailey-adapters`, mesmo estilo SQL
    explícito de `PostgresOutboxEventPublisher`) com duas fases por
    execução: **fan-out** (todo `outbox_events` com `status='pending'`
    casa com `webhook_subscriptions` do mesmo bot via `jsonb_exists`
    — não o operador `?`, que conflita com o parser de parâmetros
    nomeados do `JdbcClient`/Spring; cada par gera uma linha em
    `webhook_deliveries`; o evento vira `'dispatched'` mesmo sem
    nenhuma assinatura combinar, estado terminal válido) e **entrega**
    (toda `webhook_deliveries` pendente e vencida tenta um `POST`
    assinado — mesmo esquema HMAC de `WebhookHandoffPort` — sucesso
    vira `'delivered'`, falha incrementa `attempts` e reagenda com
    backoff exponencial, `2^attempts` segundos capado em 5 min, calculado
    **no Postgres** (`now() + (:segundos || ' seconds')::interval`, não
    na JVM — mesma lição de clock-skew de `feature/pipeline-buffer-scheduler-real`),
    virando `'dead'` (DLQ) ao esgotar `MAX_ATTEMPTS` (5).
  - Testado com Testcontainers + WireMock (`WebhookDeliveryJobTest`,
    em `bailey-app` — não em `bailey-adapters`, que não tem
    Flyway/Testcontainers como dependência de teste; as migrações
    reais vivem em `bailey-app/resources`) — descoberto só ao tentar
    rodar o teste no módulo "errado" e ver o Flyway não achar
    `classpath:db/migration`.
  - `SchedulerConfiguration` ganha a `RecurringTask` `webhook_delivery`
    (`FixedDelay` de 10s — mais espaçado que o polling de 1s do
    `Scheduler`, que serve ao debounce). **Bug real encontrado rodando
    de verdade** (não só nos testes unitários do job, que chamam
    `job.run()` direto): passar a `RecurringTask` só para
    `Scheduler.create(dataSource, tasks...)` registra a task para
    *resolução* quando uma execução dela aparecer, mas **não agenda
    nenhuma execução** — precisa de `.startTasks(...)` no
    `SchedulerBuilder` pra ganhar a primeira execução automática (e
    não pode estar nos dois lugares ao mesmo tempo — `Duplicate key`
    no `TaskResolver`). `WebhookDeliveryEndToEndTest` (novo, Testcontainers
    + WireMock + Spring context completo) prova o Scheduler real
    entregando um evento publicado via `EventPublisher`, não só o job
    chamado direto — foi esse teste que expôs o bug acima.
  - Com isso, a seção 13 do M3 (entrega de eventos de integração) está
    completa de ponta a ponta: outbox já escrevia desde M1; agora
    alguém de fato entrega.

### `feature/channel-handoff-api` (M3, parte 1 — liberação/fechamento manual)

- **Motivo:** fechar a fiação deixada deliberadamente pendente em
  `feature/pipeline-handoff-timeout` ("handler real + liberação manual
  via API é o próximo item"): `HandoffTimeout`/`ReleaseHandoff`/`CloseConversation`
  existiam no core desde a seção 11, mas nenhum bean, nenhum endpoint e
  nenhum job real os usava.
- **Resolve:**
  - `PipelineConfiguration` ganha beans para `ReleaseHandoff`/`CloseConversation`
    (nenhum existia) e o `Dispatcher` passa a receber `@Nullable HandoffTimeout`
    + `bailey.pipeline.handoff-timeout` (default `PT30M`) — mesmo padrão
    `@Nullable` do `Buffer`/debounce; o construtor de 5 args de
    `Dispatcher` continua existindo, nenhum call site precisou mudar.
  - `SchedulerConfiguration` ganha o handler real do job
    `release_handoff_timeout`: `ReleaseHandoffTimeoutHandler` (novo,
    `bailey-app`) chama `ReleaseHandoff` direto — sem o `ObjectProvider`
    que `ProcessBufferedTurnHandler` precisa, porque `ReleaseHandoff`
    não depende de nada que volte pro Scheduler (nenhum ciclo aqui) —
    e o bean `HandoffTimeout` (antes sempre `null`, agora composto de
    verdade quando `spring.flyway.enabled=true`).
  - `ConversationsController` (novo): `POST /v1/conversations/{id}/handoff/release`
    e `/close`, escopo `handoff:write` nos dois (não `events:manage`
    como o checklist dizia antes de eu checar o `ARCHITECTURE.md` de
    verdade — corrigido). `close` captura o `IllegalStateException` de
    `Conversation.withState` (transição inválida, ex. tentar fechar uma
    conversa ainda em `HANDOFF_PENDING`) e devolve `409`, não deixa
    virar `500` — tratamento local no controller, não um
    `@ExceptionHandler` global pra `IllegalStateException` (esse tipo é
    usado por código do core pra motivos bem mais genéricos; um handler
    global mascararia bugs reais como falso-conflito).
  - `HandoffTimeoutEndToEndTest` (novo, Testcontainers + Spring context
    completo, `handoff-timeout=PT1S`): abre um transbordo via
    `Dispatcher.dispatch` de verdade e prova que a conversa volta sozinha
    pra `BOT_ACTIVE` depois do timeout, sem nenhum atendente assumir —
    primeira prova de ponta a ponta de que `HandoffTimeout`→Scheduler→`ReleaseHandoff`
    fecha o círculo.
  - **Pendente, deliberadamente fora desta branch**: modo `callback` do
    canal cérebro (segundo bullet desta seção) — item independente,
    `feature/channel-brain-callback-mode`.

### `feature/channel-brain-callback-mode` (M3, parte 2 — modo callback)

- **Motivo:** fecha a seção 14 do M3 — `reply_mode: callback` ainda
  respondia `501` desde M1 (`MessagesController` só suportava `sync`).
- **Correção (pós-merge):** a afirmação original aqui — de que
  `ARCHITECTURE.md` "não documenta o contrato do modo callback em lugar
  nenhum" — estava **errada**: a seção 9 já tem a linha `"callback" —
  devolve 202 imediatamente e envia o OutboundReply para callback_url
  (assinado com HMAC). Debounce disponível.`. O erro veio de uma busca
  textual que (por engano) não encontrou essas ocorrências na primeira
  tentativa. O que de fato não estava documentado em lugar nenhum — e
  continua sendo decisão só registrada aqui — são os detalhes abaixo:
  segredo por instância vs. por assinatura, `callback_url` por
  requisição, e ausência de retentativa. Pesquisando essas decisões
  (não o contrato em si, que já existia):
  - `callback_url` vem **por requisição** (campo no envelope de
    `POST /v1/messages`), não do `BotConfig` — cada chamada pode
    calar para um destino diferente (ex. múltiplos workflows n8n),
    mesmo modelo de "quem chama decide" já usado por `reply_mode`.
  - Assinatura reaproveita o esquema já estabelecido (`X-Bailey-Event-Id`/`Timestamp`/`Signature`,
    HMAC-SHA256 de `timestamp + "." + body`) — mesmo de `WebhookHandoffPort`/`WebhookDeliveryJob`,
    por consistência entre todo POST assinado que o Bailey emite.
  - O segredo é **único por instância** (`bailey.channel.callback.secret`),
    não um segredo por chamada/assinatura como em `webhook_subscriptions` —
    não há um cadastro de "quem assina o quê" para o modo cérebro, é
    sempre o mesmo integrador chamando `/v1/messages`.
  - **Sem retentativa nem persistência** (ao contrário de `webhook_deliveries`):
    se a entrega falhar, só loga. Quem chamou já recebeu `202` e não há
    outro canal pra avisar da falha. Documentado como limitação
    conhecida — se vier a importar na prática, é o gatilho para dar a
    este modo o mesmo tratamento do outbox.
- **Resolve:**
  - `InboundHttpEnvelope`/`HttpChannelAdapter` ganham `callback_url`,
    repassado pra metadata só quando presente (sem isso,
    `parseWebhookDefaultsMetadataToJustReplyModeWhenAbsent`, teste já
    existente, quebraria com uma chave de valor nulo).
  - `CallbackNotifier` (novo, `bailey-app`): roda o pipeline completo
    (`HandleInboundMessage.handle`) fora da requisição original, num
    `Executors.newVirtualThreadPerTaskExecutor()` dedicado, e entrega o
    mesmo formato de corpo que o modo `sync` já devolve
    (`MessagesController.toResponseBody`, agora package-private em vez
    de privado).
  - `@Nullable` de propósito (mesmo padrão do `Buffer`/`HandoffTimeout`):
    sem `bailey.channel.callback.secret` configurado, o bean não é
    composto (`ChannelConfiguration`) e `reply_mode=callback` responde
    `501` em vez de assinar com um segredo vazio — nunca assina
    inseguro.
  - `MessagesController.receive()`: `callback` vira um branch dedicado
    (valida `callback_url`, aceita com `202`, delega pro notifier);
    `channel` continua `501` (sem `ChannelPort` de push associado a uma
    chamada do modo cérebro).
  - `CallbackModeEndToEndTest` (novo, Testcontainers + Spring context
    completo + WireMock + API key real via `api_keys`): primeira prova
    de ponta a ponta do modo callback, passando pela cadeia real de
    segurança (não um teste isolado como os outros `/v1/messages`
    anteriores, que usam `@WebMvcTest` sem security) — primeira vez
    que um teste deste projeto chama `/v1/messages` com uma API key de
    verdade seedada na tabela `api_keys`.

### `feature/e2e-m3-humano-eventos` (M3)

- **Motivo:** entrega do marco M3 — provar as três peças centrais do
  marco (transbordo real, entrega de eventos, modo callback) funcionando
  **juntas**, não só isoladas uma da outra como nos testes de cada
  item anterior.
- **Resolve:** `EndToEndM3HumanEventsTest` (novo, Testcontainers +
  WireMock + Spring context completo) — um único pedido por
  palavra-chave ("atendente") amarra, numa chamada só:
  1. `Policies` decide `RequestHandoff` de verdade → `Dispatcher`
     transiciona pra `HANDOFF_PENDING` → `WebhookHandoffPort` real
     (não `LoggingHandoffPort`) entrega assinado.
  2. O evento `handoff.requested` (outbox, mesma transação do
     `Dispatcher`) é recolhido pelo `WebhookDeliveryJob` real — via o
     Scheduler de verdade (`RecurringTask webhook_delivery`), não uma
     chamada direta a `job.run()` — e entregue a uma
     `webhook_subscription` cadastrada de verdade.
  3. A chamada original a `POST /v1/messages` (`reply_mode: callback`)
     recebe `202` na hora, sem esperar nada disso; só depois o
     `CallbackNotifier` entrega a resposta final (já com o `handoff`
     decidido) assinada pro `callback_url`.
  - As três entregas (handoff, evento, callback) usam três endpoints
    WireMock diferentes no mesmo servidor, confirmadas dentro de ~10s
    cada (bem abaixo dos tempos limite usados nos testes) — prova que
    a composição real dos beans (`HandoffConfiguration`/`SchedulerConfiguration`/`ChannelConfiguration`)
    funciona de ponta a ponta, não só cada peça isolada.
  - Primeiro teste deste projeto a popular `api_keys` com `ARRAY['messages:write']`
    diretamente em SQL (`INSERT ... VALUES (..., ARRAY[...], ARRAY[...])`)
    em vez de `Connection.createArrayOf` manual — mais simples, descoberto
    ao ver esse padrão em `EndToEndSyncMessageTest`.
  - Com isso, as seções 11 a 15 (minus revisão de docs e tag) do M3
    estão completas: núcleo, adapters de transbordo, eventos de
    integração, API manual, modo callback e a prova de que tudo isso
    funciona junto.

### Addendum: debounce de verdade no modo `callback` (M3, pós-merge de `feature/channel-brain-callback-mode`)

- **Motivo:** ao revisar a entrada de Histórico acima para corrigir a
  afirmação errada sobre `ARCHITECTURE.md` não documentar o contrato do
  modo callback, apareceu uma divergência real: a seção 9 do
  `ARCHITECTURE.md` já promete `"callback" — ... Debounce disponível.`,
  mas `CallbackNotifier.deliverAsync` chamava
  `HandleInboundMessage.handle(message, traceId, config)` — a sobrecarga
  de 3 argumentos, sem `bufferingEnabled` — então uma decisão `Continue`
  sempre rodava o agente na hora, nunca esperava o Buffer combinar
  mensagens próximas. Opções levantadas (implementar de verdade,
  corrigir só a documentação, ou decidir depois); escolhido implementar
  de verdade.
- **Lacuna arquitetural descoberta ao investigar**: `InboundMessage.metadata()`
  (e por tabela `reply_mode`/`callback_url`) não sobrevive à passagem
  pelo buffer/debounce — `PostgresConversationStore.appendMessage()` nunca
  persiste metadata, e `mapPendingMessage()` reconstrói as mensagens
  pendentes com metadata vazia (`Map.of()`). Por isso não bastava só
  passar `bufferingEnabled=true`: era preciso um jeito específico de
  lembrar o `callback_url` através da fronteira do buffer.
- **Resolve:**
  - `conversations.pending_callback_url` (`V10__conversations_pending_callback_url.sql`):
    coluna dedicada na própria linha da conversa — mesmo padrão de
    `V6__conversations_source_and_outbound_tracking.sql` (contexto extra
    lido/limpo pelo handler do job), não uma solução genérica de
    metadata (que exigiria resolver a lacuna acima para todo tipo de
    metadata, fora do escopo deste addendum).
  - `ConversationStore` ganha `savePendingCallbackUrl`/`takePendingCallbackUrl`
    (ler-e-limpar uma única vez), implementado em `InMemoryConversationStore`
    (core, fakes locais), `FakeConversationStore` (`bailey-test-support`) e
    `PostgresConversationStore` — este último via SELECT seguido de UPDATE
    (não um `UPDATE ... RETURNING` atômico: essa forma devolvia vazio
    mesmo logo depois de salvar, causa não totalmente diagnosticada;
    abandonada pela alternativa mais simples que funciona).
  - `HandleInboundMessage.handle(...)` ganha uma sobrecarga de 5
    argumentos com `@Nullable String callbackUrl` — só usado se a decisão
    for `Continue` e `bufferingEnabled` for verdadeiro; persistido via
    `ConversationStore#savePendingCallbackUrl` antes de agendar o Buffer.
    Núcleo não interpreta o valor, só repassa (mesmo tratamento já dado a
    `bufferingEnabled`, AGENTS.md regra 3).
  - `CallbackNotifier.deliverAsync` agora chama a sobrecarga de 5
    argumentos com `bufferingEnabled=true`; só entrega quando o `Optional`
    volta presente (vazio passa a significar, legitimamente, "bloqueado
    em silêncio" OU "deferido pro Buffer" — os dois sem nada a entregar
    aqui). Novo método `deliverComputedReply(callbackUrl, eventId, reply)`
    entrega uma resposta já computada, sem rodar o pipeline de novo.
  - `ProcessBufferedTurnHandler.dispatch(...)`: antes de cair no
    `ChannelPort.send()` de sempre, consulta
    `takePendingCallbackUrl` — se houver um pendente, despacha via
    `CallbackNotifier.deliverComputedReply` em vez do canal de origem
    (lança `IllegalStateException` se não houver `CallbackNotifier`
    configurado, mesmo padrão de falha explícita já usado no projeto).
  - `CallbackModeEndToEndTest` ganha
    `twoQuickCallbackMessagesAreCombinedByDebounceAndDeliveredOnceViaTheCallbackUrl`:
    duas mensagens via `POST /v1/messages` com `reply_mode=callback` e
    texto neutro (sem keyword de transbordo) não geram entrega na hora;
    o Scheduler real combina as duas num único turno e entrega **uma**
    única resposta assinada pro `callback_url` — a prova de ponta a
    ponta que faltava.
  - Testes unitários em toda camada tocada (`HandleInboundMessageTest`,
    `PostgresConversationStoreTest`, `FakeConversationStoreTest`,
    `CallbackNotifierTest`, `ProcessBufferedTurnHandlerTest`) cobrindo
    o caminho novo e o caso de erro (callback pendente sem
    `CallbackNotifier` configurado).

### Entrega do marco M3 — revisão de docs e ADRs

- **Motivo:** fecha a seção 15 do M3 — com o addendum de debounce acima,
  todos os itens das seções 11 a 15 estão `- [x]`, o critério objetivo
  de "Tags de entrega" para abrir a tag `m3-humano-eventos`.
- **Resolve:**
  - `AGENTS.md` (seção Roadmap) e `docs/ARCHITECTURE.md` (tabela de
    marcos, linha M3): marcados como **Entregue** (tag
    `m3-humano-eventos`), mesmo padrão já usado para M1/M2.
  - Três ADRs novos para decisões tomadas ao longo do M3 que não
    estavam registradas em nenhum outro lugar:
    - `0004-handoff-ticket-id-reusa-id-externo.md`: por que
      `HandoffTicket.id()` guarda o id da conversa no sistema externo
      (ex. Chatwoot) em vez de um UUID aleatório.
    - `0005-jsonb-em-vez-de-array-postgres.md`: por que colunas de
      array novas (`webhook_subscriptions.event_types`) usam `jsonb`
      em vez de `text[]`, evitando a fricção de `Connection.createArrayOf`
      já exposta por `ApiKeyRepositoryTest`.
    - `0006-callback-url-por-requisicao-segredo-por-instancia.md`:
      consolida as decisões do modo `callback` (origem do
      `callback_url`, segredo único por instância, sem retentativa) e
      documenta a correção do debounce feita no addendum acima.

### `feature/pipeline-tool-confirmation` (M4, seção 16 — confirmação de ações sensíveis)

- **Motivo:** ao planejar o M4, descoberta de que o loop de ferramentas
  do `Agent` (`ToolPort`/`ToolCallRequest`/`ToolResult`,
  `maxToolIterations`) já existia desde o M1, adiantado — mas uma
  ferramenta com `requiresConfirmation()=true` nunca era executada, nem
  depois do usuário responder "sim" ao convite do LLM: não havia estado
  nenhum ligando a pergunta à resposta. Pergunta feita ao usuário (3
  opções: confirmação determinística via Políticas, o LLM se
  autoconfirmando, ou adiar); escolhido confirmação determinística — o
  núcleo decide se houve confirmação, não o LLM (AGENTS.md regra 10).
- **Resolve:**
  - `ConversationStore` ganha `savePendingToolCall`/`takePendingToolCall`
    (ler-e-limpar uma única vez, mesmo padrão de `pending_callback_url`) —
    implementado em `InMemoryConversationStore` (core),
    `FakeConversationStore` (`bailey-test-support`) e
    `PostgresConversationStore` (`V11__conversations_pending_tool_call.sql`,
    duas colunas — `pending_tool_name`/`pending_tool_input` — em vez de
    uma genérica, porque precisam ser lidas/limpas juntas; mesmo motivo
    de duas colunas em vez de uma só já usado antes neste projeto).
  - `AgentResult.Responded` ganha `pendingConfirmations()`: as chamadas
    de ferramenta que o LLM propôs e que `Agent` já filtrava do loop de
    auto-execução, agora expostas em vez de simplesmente descartadas.
  - `PolicyDecision` ganha `ConfirmToolCall`/`DeclineToolCall`:
    `Policies.evaluate()` consulta `takePendingToolCall` bem no início
    (depois do estado da conversa/opt-out, antes de qualquer outra
    palavra-chave) — se houver um pendente, consome e classifica a
    mensagem contra uma lista fixa de palavras afirmativas ("sim",
    "confirmo", "confirmar", "pode", "isso", "ok"); qualquer outra coisa
    (incluindo silêncio ambíguo) conta como recusa — uma ação sensível
    nunca executa por omissão.
  - `HandleInboundMessage`: `handleAgentResult` persiste a última
    `pendingConfirmation` quando o `Responded` trouxer alguma (mesma
    simplificação de "um pendente por vez" já usada para
    `pending_callback_url`); novo branch do `switch` para
    `ConfirmToolCall` (`executeConfirmedTool`) executa a ferramenta de
    verdade (`config.tools()`, por nome) e chama o `Agent` de novo com o
    resultado já na história (`LlmRole.TOOL`) — mesmo padrão do loop de
    auto-execução, só que disparado pela confirmação explícita do
    usuário; `DeclineToolCall` despacha uma mensagem fixa de
    cancelamento, sem chamar o LLM. Decisão imediata (não represada pelo
    Buffer): resposta deliberada a um convite específico, não a rajada
    de mensagens picadas que o debounce resolve.
  - Testes em toda camada tocada: `AgentTest` (pendingConfirmations
    exposto/vazio), `PoliciesTest` (confirma/recusa, consumo único),
    `HandleInboundMessageTest` (proposta não executa, confirmação
    executa e reconsulta o LLM, recusa não executa nem chama o LLM de
    novo), `FakeConversationStoreTest`/`PostgresConversationStoreTest`
    (save/take do pendente).

### `feature/adapter-llm-tool-calling` (M4, seção 17 — ativa chamada de ferramentas)

- **Motivo:** descoberta ao planejar o M4 (ver entrada acima): o loop de
  ferramentas do `Agent` nunca disparava de verdade porque
  `AnthropicLlmPort` nunca oferecia `request.tools()` ao LLM nem lia um
  `tool_calls` da resposta — o campo sempre vinha vazio por desenho (M1),
  documentado na própria classe como pendente para quando houvesse
  `ToolPort` concreto.
- **Resolve:**
  - `OUTPUT_SCHEMA` ganha a propriedade `tool_calls` (array de
    `{tool_name, input}`, `input` como string JSON — mesmo contrato de
    `ToolCallRequest`), com `additionalProperties: false` no node do
    item (obrigatório em todo node `object` para a Anthropic aceitar o
    schema, mesma regra já documentada na classe). Não marcada como
    `required`: ausente na resposta (ex. quando não há ferramentas) vira
    lista vazia por código, não erro.
  - Claude não tem um "cardápio de funções" fora do `tool_use` nativo
    (não usado aqui — teria que modelar o pareamento `tool_use`/`tool_result`
    que `ToolCallRequest`/`ToolResult` não cobrem hoje): as ferramentas
    disponíveis entram descritas em texto no system prompt (nome,
    descrição, JSON Schema de entrada), mesmo tratamento já dado aos
    trechos da KB pelo `Agent` (core) — referência pro modelo decidir,
    não instrução de fora do bot.
  - `AnthropicLlmPortTest` ganha `describesAvailableToolsInTheSystemPrompt`
    e `parsesToolCallsFromTheStructuredResponse`; o teste existente
    `theOutputSchemaDeclaresAdditionalPropertiesFalseOnEveryObjectNode`
    (recursivo sobre o schema inteiro) cobre o node novo sem precisar de
    alteração.

### `feature/adapter-http-tool` (M4, seção 18 — `http-tool` genérica e `collect_lead`)

- **Motivo:** fecha a primeira metade da seção 18 do M4 — o modo cérebro
  só tinha o loop de ferramentas ativado (seção 17); faltava uma
  ferramenta de verdade pra chamar.
- **Descoberta ao implementar `collect_lead`**: `ToolResult` não tinha
  como uma ferramenta reportar que sua execução deveria gerar um
  `DomainEvent` (ex. `lead.qualified`) sem o próprio `ToolPort` publicar
  direto - o que romperia a garantia de "outbox na mesma transação do
  turno" (ARCHITECTURE.md seção 6.7, já que a execução de ferramentas
  acontece dentro do loop do `Agent`, bem antes do `Dispatcher` abrir
  sua transação).
- **Resolve:**
  - `ToolResult` ganha `events()` (`List<DomainEvent>`, com um construtor
    de 3 argumentos mantido para o caso comum de nenhum evento) - a
    ferramenta só reporta, quem publica de verdade é o `Dispatcher`,
    depois de `Agent`/`HandleInboundMessage` acumularem estes eventos ao
    longo do turno (inclusive através de uma retentativa de guardrails,
    pra não perder o evento só porque a primeira resposta foi rejeitada).
    `AgentResult.Responded` ganha `events()` correspondente.
  - `HttpToolPort` (`bailey-adapters/tools/http`): configurada só por
    dados, igual ao desenho do ARCHITECTURE.md - segredo já resolvido e
    timeout por `RestClient` injetado, não responsabilidade do adapter
    (quem compõe por bot é a seção 20, ainda não feita). Falhas HTTP
    voltam como `ToolResult(success=false,...)`, não uma exceção -
    diferente de `WebhookHandoffPort`/`WebhookDeliveryJob` (que lançam
    `TransientException`/`PermanentException` porque rodam dentro da
    transação do `Dispatcher`, com retentativa via job): aqui não há
    rede de segurança nenhuma se a exceção escapar do loop do `Agent`.
  - `CollectLeadTool` (`bailey-adapters/tools/builtin`): não exige
    confirmação (só registra, sem efeito no mundo real); reporta
    `lead.qualified` com o payload do lead via `ToolResult#events()`.
  - **Adiado, documentado no checklist**: `schedule_followup` (exigiria
    um handler de job dedicado + decisão de produto sobre o fluxo de
    reengajamento, sem caso real pedindo isso ainda) e uma ferramenta
    nativa `request_handoff` (já existe o caminho determinístico
    `PolicyDecision.RequestHandoff`).
  - Testes: `HttpToolPortTest` (sucesso, headers, 5xx/host inalcançável
    sem lançar, `requiresConfirmation` configurável) e
    `CollectLeadToolTest` (evento reportado, falha sem evento) via
    WireMock, mesmo padrão dos outros adapters; `AgentTest`/`HandleInboundMessageTest`
    (core) cobrindo o novo campo `events()` nos dois caminhos
    (auto-execução e confirmação).

### `feature/adapter-llm-fallback` (M4, seção 19 — segundo provedor de LLM)

- **Motivo:** fecha a seção 19 do M4 — `ARCHITECTURE.md`/`AGENTS.md` já
  citam "segundo provedor de LLM com fallback configurável" no roadmap;
  a dependência `spring-ai-starter-model-openai` e o diretório
  `llm/openai/.gitkeep` já existiam desde a fundação do projeto,
  antecipando este item (sem código ainda).
- **Descoberta ao implementar**: `OpenAiChatAutoConfiguration` estava
  excluída em `application.yml` desde M1 — ativá-la cria um segundo bean
  `ChatModel` (`openAiChatModel`, ao lado de `anthropicChatModel`),
  tornando ambíguo qualquer ponto de injeção não qualificado
  (`AiConfiguration#llmPort`/`#visionPort`, que até então recebiam um
  `ChatModel chatModel` genérico porque só havia um candidato).
- **Resolve:**
  - `OpenAiLlmPort` (`bailey-adapters/llm/openai`): mesmo contrato e
    mesmas decisões do `AnthropicLlmPort` (saída estruturada em vez de
    tool-calling nativo) — schema JSON **duplicado**, não compartilhado
    entre os dois adapters (mesmo motivo que já mantém `StubChatModel`
    duplicado por pacote nos testes deste projeto: cada adapter é
    responsável pelas próprias particularidades de protocolo).
    `ResponseFormat.strict(false)`: o modo estrito da OpenAI exigiria
    todo campo em `required` (sem opcionais), incompatível com
    `handoff`/`tool_calls` opcionais deste schema.
  - `FallbackLlmPort` (`bailey-adapters/llm`, agnóstico de provedor):
    tenta o principal, e só em caso de `RuntimeException` tenta o
    fallback — propaga a falha do fallback se ele também falhar (não
    silencia).
  - `AiConfiguration#llmPort`/`#visionPort` passam a qualificar a
    injeção por nome (`@Qualifier("anthropicChatModel")`) — nome dado
    pela própria autoconfiguração do Spring AI, não escolhido por este
    projeto. O fallback é opcional (`@Nullable @Qualifier("openAiChatModel")`,
    mesmo padrão de outros beans opcionais, ex. `CallbackNotifier`): sem
    uma nova flag de configuração — o fallback é composto sempre que o
    bean `openAiChatModel` existir (sempre em produção agora;
    `OPENAI_API_KEY` já era obrigatória pelo STT desde M2/M3). Decidido
    não adicionar uma flag separada (`bailey.bot.llm.fallback-enabled`
    ou similar) porque habilitar/desabilitar por bot é configuração de
    bot (seção 14 do `ARCHITECTURE.md`, exemplo `llm.fallback`), e
    carregar bot a partir de dados é M5 — antecipar essa granularidade
    aqui seria desenhar para um marco futuro.
  - `TestAiStubsConfiguration` renomeia o bean `chatModel()` para
    `anthropicChatModel()` (usado por 15 arquivos de teste) - único
    ajuste necessário para o perfil de teste continuar resolvendo a
    injeção qualificada sem precisar de um segundo stub (o fallback
    simplesmente não existe nesse perfil, `OpenAiChatAutoConfiguration`
    continua excluída lá).
  - **Limitação conhecida**: assim como o schema de saída estruturada do
    Anthropic só foi validado chamando o provedor de verdade (`-Plive
    manual`, comentário existente em `AnthropicLlmPortTest`), o mesmo
    vale aqui — nenhum teste automatizado chama a OpenAI de verdade
    (AGENTS.md), então o wiring de `ResponseFormat`/schema não está
    validado contra a API real.
  - Testes: `OpenAiLlmPortTest` (mesma cobertura do `AnthropicLlmPortTest`,
    `StubChatModel` duplicado), `FallbackLlmPortTest` (sucesso direto,
    fallback acionado, falha de ambos propaga a do fallback).

### `feature/app-tool-calls-audit` (M4, seção 20 — auditoria e configuração de ferramentas por bot)

- **Motivo:** fecha a seção 20 do M4 — `ARCHITECTURE.md` seção 13 exige
  "Toda execução é auditada" e seção 14 mostra `tools:` como parte da
  configuração do bot; nenhum dos dois existia ainda (`BotConfig.tools()`
  estava hardcoded em `List.of()` desde M1).
- **Descoberta ao implementar**: o YAML indicativo da seção 14 do
  `ARCHITECTURE.md` mistura tipos no mesmo array (`collect_lead` como
  string solta, `http` como objeto) - `@ConfigurationProperties` não
  faz bind disso sem código de desserialização próprio. Decidido usar
  duas listas homogêneas (`bailey.bot.tools.native-tools`/`.http`) em
  vez de reproduzir o array misto - mais simples, e o loader por
  arquivo `bots/<bot_id>.yaml` (formato mais livre) é M5 de qualquer
  forma, não esta configuração de instância única.
- **Resolve:**
  - `V12__tool_calls_schema.sql`: `id, bot_id, conversation_id,
    tool_name, input_json, output_json, success, error, duration_ms,
    created_at` - `created_at` via `DEFAULT now()` do Postgres, não um
    `Instant` do JVM (mesma lição de `WebhookDeliveryJob`: nunca
    misturar relógio da aplicação com o do banco; só `duration_ms`,
    derivado do `Clock` injetado, precisa vir da aplicação).
  - `AuditingToolPort` (`bailey-adapters/tools`): decora qualquer
    `ToolPort` - grava uma linha por execução, inclusive quando a
    ferramenta decorada lança (`catch (RuntimeException e)`, grava como
    falha e relança, sem engolir nada que não seria engolido antes).
    Agnóstico de qual ferramenta envolve, mesmo papel de
    `FallbackLlmPort` para `LlmPort`.
  - `BotProperties.Tools` (novo registro em `BotProperties`):
    `nativeTools` (lista de nomes, hoje só `collect_lead`) e `http`
    (lista de `BotProperties.Tools.Http` - dados completos da
    `http-tool`). `secret_ref` do `ARCHITECTURE.md` não ganhou mecanismo
    próprio: o valor de um header já pode ser `${VAR_NAME}` (mesmo
    padrão de todo outro segredo neste projeto, AGENTS.md regra 11).
  - `ToolsConfiguration` (novo, `bailey-app`): monta `List<ToolPort>` a
    partir de `BotProperties.tools()`, decorando cada uma com
    `AuditingToolPort`; `BotConfiguration.botConfig(...)` passa a
    receber essa lista em vez do `List.of()` hardcoded. Allow-list por
    bot e limite de chamadas por turno (`maxToolIterations`) não
    precisaram de mecanismo novo - já são consequência de `BotConfig.tools()`
    só conter o que está configurado, e `maxToolIterations` já existia
    desde M1.
  - Testes: `AuditingToolPortTest` (`bailey-app/db`, Testcontainers +
    Flyway direto contra `V12`, mesmo padrão de
    `PostgresConversationStoreTest`) cobrindo sucesso, falha reportada
    pela própria ferramenta, e falha por exceção (grava e relança);
    `BotConfigurationTest` ganha carregamento de ferramenta nativa +
    http a partir de propriedades, e falha rápida para um nome de
    ferramenta nativa desconhecido.

### `feature/e2e-m4-acoes` (M4, seção 21 — entrega do marco)

- **Motivo:** fecha a seção 21 — provar as peças centrais do marco
  (chamada de ferramenta sem confirmação, confirmação de ferramenta
  sensível, auditoria) funcionando **juntas**, pelo stack real, não só
  isoladas uma da outra como nos testes de cada item anterior.
- **Descoberta ao implementar**: misturar `@TestPropertySource`
  (estático) com `@DynamicPropertySource` (porta do WireMock, só
  conhecida em `@BeforeAll`) para campos **diferentes do mesmo item**
  de uma lista indexada (`bailey.bot.tools.http[0].*`) não faz bind
  corretamente - `method` chegava `null` mesmo com a chave presente no
  outro source, apesar de `url` (vindo do `@DynamicPropertySource`)
  bindar bem. `BotConfigurationTest` (que usa só propriedades estáticas
  via `ApplicationContextRunner`) não reproduz o problema. Resolvido
  movendo **todos** os campos de cada item da lista para o mesmo
  mecanismo (`DynamicPropertyRegistry`), não misturado.
- **Resolve:** `EndToEndM4AcoesTest` (novo, Testcontainers + WireMock +
  Spring context completo + um `ChatModel` fake roteirizável - não
  `TestAiStubsConfiguration`, que devolve sempre a mesma resposta fixa;
  aqui o roteiro de respostas em sequência importa) — um único método
  de teste amarra:
  1. Uma `http-tool` sem confirmação (`consultar_horarios`): o `Agent`
     a executa sozinho dentro do próprio loop (duas chamadas ao LLM: a
     que propõe, a que vê o resultado) - prova `ToolsConfiguration` ->
     `AuditingToolPort` -> `HttpToolPort` -> WireMock de ponta a ponta.
  2. Uma `http-tool` sensível (`cancelar_consulta`): o `Agent` a propõe
     mas não executa; só a mensagem seguinte ("sim") - passando pelas
     Políticas, não pelo LLM - dispara a execução de verdade.
  3. `tool_calls` com exatamente 2 linhas ao final (uma por execução
     real) - a auditoria da seção 20 também comprovada de ponta a
     ponta, não só isolada.
- Com isso, as seções 16 a 21 do M4 estão completas: confirmação
  determinística, chamada de ferramentas ativada nos dois `LlmPort`,
  `http-tool` + `collect_lead`, fallback de LLM, auditoria + config por
  bot, e a prova de que tudo isso funciona junto.

### `feature/pipeline-alert-port` (M5, seções 22/23 — `AlertPort`, retenção e LGPD)

- **Motivo:** abre o M5 — `ARCHITECTURE.md` seção 21 lista "jobs de
  retenção/LGPD, alertas" como parte do marco; nada disso existia.
- **Descoberta ao implementar o aviso de privacidade**: a primeira
  tentativa usou `conversation.version() == 0` como sinal de "primeira
  mensagem desta conversa" (mesmo valor inicial de toda
  implementação de `findOrCreateConversation`) - mas `Dispatcher.dispatch()`
  já chama `markOutboundSent` em todo turno despachado, e
  `version()` só muda em transição de **estado**, não a cada turno. O
  teste que prova "não repete o aviso na segunda mensagem" falhou
  (repetia) porque a conversa continuava em `version() == 0`
  indefinidamente. Resolvido com um sinal direto e correto: `ConversationStore#countInboundMessages`
  (quantas mensagens inbound a conversa já recebeu no total).
- **Descoberta ao implementar `deleteContactData`**: apagar um contato
  precisa apagar tudo vinculado (conversas, mensagens, handoffs,
  eventos de outbox, entregas de webhook, `tool_calls`) - uma sequência
  de `DELETE`s na ordem certa, mantida à mão, ficaria desatualizada no
  dia que uma tabela nova passasse a referenciar `conversation_id`.
  Resolvido com `ON DELETE CASCADE` de verdade nas FKs existentes
  (`V13__contact_data_cascade_delete.sql`, nomes de constraint = padrão
  automático do Postgres `<tabela>_<coluna>_fkey`, já que nenhuma foi
  nomeada explicitamente) - `deleteContactData` fica um único
  `DELETE FROM contacts`. `tool_calls` (V12) nunca tinha FK nenhuma;
  ganhou uma agora, já com cascade - sem isso, `AuditingToolPortTest`
  (que grava `tool_calls` com um `conversation_id` sem conversa real
  por trás) passou a falhar com violação de chave estrangeira, corrigido
  inserindo uma conversa real no `setUp()` do teste.
- **Resolve:**
  - `AlertPort` (novo port, core): `alert(subject, message)` - mínimo
    que a seção 17 do `ARCHITECTURE.md` pede, sem adapter real ainda
    (seção 23, próximo item).
  - `ConversationStore` ganha `countInboundMessages`, `purgeMessagesOlderThan`,
    `exportContactData`/`deleteContactData`, implementados em
    `InMemoryConversationStore` (core), `FakeConversationStore`
    (`bailey-test-support`) e `PostgresConversationStore` (`bailey-adapters`,
    + `V13`).
  - `ContactDataExport` (novo domínio): snapshot somente leitura de um
    contato (estado de cada conversa + mensagens, `direction`/`type`/`content`/`mediaUrl`/`createdAt`).
  - `PurgeExpiredMessages`, `ExportContactData`, `DeleteContactData`
    (novos casos de uso, `core/pipeline`) - wrappers finos sobre
    `ConversationStore`, para a camada web chamar um serviço do core, não
    um adaptador direto (regra do ArchUnit).
  - Aviso de privacidade: `BotConfig`/`BotProperties` ganham
    `privacyNotice` (`bailey.bot.privacy-notice`); `HandleInboundMessage`
    antecipa o aviso na primeira resposta de uma conversa nova. Limitação
    conhecida, documentada no código: só cobre o caminho síncrono - uma
    primeira mensagem deferida pro Buffer não leva o aviso quando o
    turno combinado for despachado depois.
  - Testes em toda camada tocada: `PurgeExpiredMessagesTest`,
    `ExportContactDataTest`, `DeleteContactDataTest`,
    `HandleInboundMessageTest` (aviso de privacidade, primeira vs.
    segunda mensagem) no core; contratos equivalentes em
    `FakeConversationStoreTest`/`PostgresConversationStoreTest`.

### `feature/adapter-alert-telegram` (M5, seção 23 — `AlertPort` real)

- **Motivo:** fecha a seção 23 do M5 — `AlertPort` existia só como
  interface desde o item anterior, sem implementação real.
- **Resolve:** `TelegramAlertPort` (`bailey-adapters/alert/telegram`):
  `POST https://api.telegram.org/bot<token>/sendMessage`, sem SDK -
  API simples o bastante pra não justificar uma dependência nova
  (AGENTS.md regra 15). Escolhido sobre e-mail (Spring Mail) por não
  exigir infraestrutura de SMTP pra configurar - só um bot token e um
  chat id. `baseUrl` é parâmetro do construtor (não fixo no código),
  mesmo padrão de `ChatwootHandoffPort`/`WebhookHandoffPort`, pra
  `WireMock` testar sem apontar pra API real. Sem retentativa: se o
  próprio envio do alerta falhar, só loga - é o canal de notificação de
  última instância, não há outro lugar pra escalar essa falha (mesmo
  raciocínio de `CallbackNotifier`).
- Testes: `TelegramAlertPortTest` (sucesso, 5xx da API e host
  inalcançável sem lançar) via WireMock, mesmo padrão dos outros
  adapters.

### `feature/app-kb-admin-api` (M5, seção 24 — API de administração da KB e LGPD)

- **Motivo:** fecha a seção 24 do M5 — `KnowledgePort`/`ConversationStore`
  já tinham tudo que a API precisa desde itens anteriores; faltava só
  expor via HTTP.
- **Resolve:**
  - `UpsertKnowledgeDocument`/`DeleteKnowledgeDocument` (novos,
    core/pipeline): wrappers finos sobre `KnowledgePort` - sem lógica
    nova de verdade, existem só pra `KnowledgeAdminController` não
    chamar um adaptador direto (regra do ArchUnit).
  - `KnowledgeAdminController`: `POST`/`DELETE /v1/kb/documents`,
    escopo `kb:write`. `bot_id` vem de `BotProperties` (instância de
    bot único), não do corpo da requisição - mesmo padrão de
    `WebhookSubscriptionsController`.
  - `ContactDataController`: `GET /v1/contacts/{externalId}/export` e
    `DELETE /v1/contacts/{externalId}`, escopo `lgpd:write`, usando
    `ExportContactData`/`DeleteContactData` (seção 22). Resposta do
    export montada manualmente em `snake_case` (não o record
    `ContactDataExport` serializado direto) - mesmo padrão de
    `MessagesController`/`ConversationsController`, consistente com o
    resto da API.
  - `SecurityConfiguration`: `kb:write`/`lgpd:write` deixam de ser
    escopos "antecipados" (citados em comentário desde M3) e passam a
    valer de verdade nas novas rotas.
  - Testes: `KnowledgeAdminControllerTest`/`ContactDataControllerTest`
    (`@WebMvcTest`, mesmo padrão de `ConversationsControllerTest`/
    `WebhookSubscriptionsControllerTest`); `StaticKnowledgePort` (core,
    teste) ganha rastreamento de chamadas em vez de lançar
    `UnsupportedOperationException` - nenhum teste existente dependia
    do throw.

### `feature/app-business-metrics` (M5, seção 25 — métricas e job de retenção agendado)

- **Motivo:** fecha a seção 25 do M5 — faltava transformar `DomainEvent`
  em sinal observável (ARCHITECTURE.md seção 17) e dar ao job de retenção
  do item 22 (`PurgeExpiredMessages`, só chamado por teste até aqui) um
  gatilho de verdade.
- **Resolve:**
  - `MetricsEventPublisher` (novo, `bailey-app.observability`): decora
    `EventPublisher`, incrementa um contador Micrometer
    `bailey.events{type,bot_id}` por evento publicado - cobre mensagens
    por período, taxa de transbordo e `kb.miss` sem instrumentar nada
    dentro do core (que não pode depender de Micrometer, AGENTS.md regra
    1) nem decorar `Agent`/`HandleInboundMessage` (classes concretas, sem
    ponto de substituição). Fica em `bailey-app`, não em
    `bailey-adapters`, pra não criar uma dependência nova de Micrometer
    nesse módulo (AGENTS.md regra 15) - `bailey-app` já tem Micrometer de
    verdade via `spring-boot-starter-actuator`. Incrementa só depois que
    o `delegate.publish(...)` termina sem lançar - conta o que foi
    persistido, não o que foi tentado. Latência por passo do pipeline e
    "falhas por adaptador" ficaram de fora: sem ponto de decoração
    equivalente hoje (exigiriam um refactor maior, fora de escopo aqui).
  - `PersistenceConfiguration.eventPublisher(...)`: passa a envolver o
    `PostgresOutboxEventPublisher` com o `MetricsEventPublisher`.
  - `MessageRetentionHandler` (novo, `bailey-app.scheduler`): executa o
    `PurgeExpiredMessages.purge(...)` do item 22 usando
    `BotProperties.id()`/`retentionDays()` (com fallback de 180 dias,
    mesmo valor do exemplo de bot-YAML em ARCHITECTURE.md, quando não
    configurado). Extraído da `RecurringTask` pra ficar testável sem
    esperar o `FixedDelay` de verdade - diferente de
    `webhook_delivery`/`release_handoff_timeout`, cujos intervalos curtos
    (10s/imediato) permitem um teste de ponta a ponta com o Scheduler
    real (`WebhookDeliveryEndToEndTest`), um `FixedDelay` de 24h tornaria
    esse tipo de teste impraticável (primeira execução dispara no
    startup do contexto, antes de qualquer dado de teste existir - a
    segunda só aconteceria 24h depois).
  - `SchedulerConfiguration`: nova `RecurringTask<Void> messageRetentionTask`
    (`FixedDelay.of(Duration.ofHours(24))`), mesmo padrão de
    `webhookDeliveryTask` - precisa entrar em `.startTasks(...)` no
    builder do `Scheduler` pra ganhar sua primeira execução de verdade
    (mesma pegadinha já documentada ali: passar só para
    `Scheduler.create(...)` registra a task mas não agenda nada).
  - Testes: `MetricsEventPublisherTest` (incrementa só após delegação
    bem-sucedida, não incrementa se o delegate lançar);
    `MessageRetentionHandlerTest` (purga mensagens vencidas pelo
    `retentionDays` configurado; cai no fallback de 180 dias quando
    `null`) - ambos com fakes (`FakeConversationStore`,
    `SimpleMeterRegistry`), sem precisar do Scheduler/Postgres de
    verdade.

### `feature/app-alert-triggers` (M5, seção 26 — alertas em falhas recorrentes e compose de produção)

- **Motivo:** fecha a seção 26 do M5 — `AlertPort`/`TelegramAlertPort`
  existiam desde o item 23 mas sem nenhum gatilho de verdade nem bean
  Spring que os compusesse; o compose de produção também não acompanhou
  as variáveis de ambiente introduzidas desde M3/M4.
- **Resolve:**
  - `WebhookDeliveryJob`/`FallbackLlmPort` (ambos em `bailey-adapters`,
    podem depender de `AlertPort` do core direto) ganham um
    `@Nullable AlertPort` opcional: `WebhookDeliveryJob` alerta quando
    uma entrega esgota `MAX_ATTEMPTS` e cai na DLQ (status `dead`);
    `FallbackLlmPort` alerta quando o *fallback* também lança (os dois
    provedores de LLM fora). Sem `AlertPort` configurado, os dois
    continuam só logando - nenhum comportamento muda. Detecção de token
    de canal expirado ficou de fora por não ter hoje um gatilho claro
    (nenhum adaptador de canal distingue "token expirado" de qualquer
    outro erro HTTP).
  - `AlertConfiguration` (novo, `bailey-app.config`): compõe
    `TelegramAlertPort` só quando `bailey.alert.telegram.bot-token` e
    `.chat-id` estão configurados (`BAILEY_ALERT_TELEGRAM_BOT_TOKEN`/
    `_CHAT_ID`); sem eles o bean fica `null`, mesmo padrão de outros
    beans opcionais do projeto (`CallbackNotifier`). `AiConfiguration#llmPort`/
    `SchedulerConfiguration#webhookDeliveryJob` passam o bean pra dentro.
  - `FakeAlertPort` (novo, `bailey-test-support`): acumula alertas em
    memória, mesmo padrão de `FakeEventPublisher`; usado pelos novos
    testes de `FallbackLlmPortTest` (`bailey-adapters`) e
    `WebhookDeliveryJobTest` (`bailey-app`).
  - `docker/docker-compose.yml`: variáveis de `bailey.handoff.*`
    (webhook/whatsapp-notify/chatwoot - nunca tinham chegado ao compose,
    só existiam via *relaxed binding* direto do `HandoffProperties`),
    `BAILEY_CALLBACK_SECRET` e as novas `BAILEY_ALERT_TELEGRAM_*`;
    `healthcheck` do próprio `app` contra `/actuator/health` (exige
    `curl` na imagem - adicionado ao `Dockerfile`, única mudança nele) e
    `restart: unless-stopped` nos dois serviços.
  - `application.yml`/`ProductionApplicationYmlTest`: nova seção
    `bailey.alert.telegram.*`, mesmo padrão de placeholder-só-por-env-var
    (AGENTS.md regra 11) já coberto pelo teste existente.

### `feature/e2e-m5-operacao` (M5, seção 27 — entrega do marco)

- **Motivo:** fecha o M5 — cada capacidade do marco (KB admin, retenção,
  alertas) já tinha sua prova isolada; faltava um teste provando que
  convivem no mesmo app/Postgres de verdade, e os docs/tag de marco.
- **Resolve:**
  - `EndToEndM5OperacaoTest` (novo, `bailey-app.e2e`): sobe o contexto
    completo (Postgres real via Testcontainers, Flyway, WireMock) e
    exercita, em sequência, os três pedaços: `POST`/`DELETE
    /v1/kb/documents` via API (escopo `kb:write`); `MessageRetentionHandler`
    real purgando uma mensagem inserida com `created_at` no passado (SQL
    direto, mesma técnica de `PostgresConversationStoreTest`);
    `WebhookDeliveryJob` real esgotando `MAX_ATTEMPTS` contra um webhook
    que sempre devolve 500, disparando um `AlertPort` real
    (`TelegramAlertPort`) contra o mesmo WireMock. Retenção e alerta
    chamam os beans reais direto (não esperam o `Scheduler`/`RecurringTask`
    de verdade) - um `FixedDelay` de 24h (retenção) ou mesmo 10s (webhook)
    tornaria o teste lento ou impraticável; a execução agendada em si já
    está provada em `WebhookDeliveryEndToEndTest`.
  - `AlertConfiguration`/`TelegramAlertPort`: `base-url` passa a ser
    configurável (`bailey.alert.telegram.base-url`, default
    `https://api.telegram.org`) - exatamente o que o javadoc de
    `TelegramAlertPort` já previa ("parametrizado... pra WireMock
    conseguir testar"), usado aqui para redirecionar o alerta de verdade
    pro WireMock do teste.
  - `AGENTS.md`: roadmap atualizado de "M1 em construção" (desatualizado
    desde M2) para "M1–M5 entregues", cada marco marcado ✅.
    `ARCHITECTURE.md` seção 21 (tabela de roadmap): mesma marcação, com
    nota apontando pro Histórico deste arquivo e pros ADRs.
  - `docs/adr/0010-metricas-e-alertas-limitados-a-pontos-com-ponto-de-substituicao.md`
    (novo): registra por que métricas/alertas (seções 25/26) cobrem só
    `EventPublisher`/`WebhookDeliveryJob`/`FallbackLlmPort` - os únicos
    pontos com um ponto de substituição de verdade hoje - e não latência
    por passo do pipeline, "falhas por adaptador" genéricas, ou detecção
    de token de canal expirado.
  - Tag `m5-operacao` criada sobre o `develop` pós-merge (ver "Tags de
    entrega" abaixo).

### `feature/app-api-key-bootstrap` e commits diretos (M6 — provisionamento automatizado)

- **Motivo:** decisão de arquitetura (ADR 0011) escolheu N instâncias
  isoladas em vez de multi-tenancy — mas a Bailey ainda tinha vários
  pontos de fricção pra isso ser provisionado por automação (painel) ou
  instalado isolado por um cliente self-host, levantados numa revisão
  do código real, não antecipados em nenhum marco anterior.
- **Resolve:**
  - `ApiKeyBootstrap` (novo, `bailey-app.security`, `ApplicationRunner`):
    com `bailey.security.bootstrap-api-key` configurado e a tabela
    `api_keys` vazia no boot, cria a primeira chave (todos os escopos)
    - idempotente, não repete em reinícios nem sobrescreve chaves já
    criadas por outro meio. Sem o valor configurado, no-op completo.
  - `FallbackLlmPort` ganha um `BotId` obrigatório no construtor,
    incluído na mensagem do alerta de esgotamento dos dois provedores -
    sem isso, centralizar o alerta de várias instâncias no mesmo canal
    Telegram não permitia saber qual agente disparou (`WebhookDeliveryJob`
    já incluía `bot_id`, essa era a assimetria).
  - `docker-compose.yml`: `DB_PORT`/`APP_PORT` parametrizados (eram
    fixos, colidiam rodando duas instâncias no mesmo host); exemplo
    comentado de volume + `SPRING_CONFIG_ADDITIONAL_LOCATION` pra
    montar a persona/ferramentas de um agente como arquivo externo
    (recurso nativo do Spring Boot - `bailey.bot.tools.http[]` sendo
    uma lista indexada, já sabíamos que bind por env var isolada por
    campo é frágil, ver Histórico de `feature/adapter-llm-tool-calling`).
  - `.github/workflows/docker-publish.yml` (novo): publica
    `ghcr.io/<owner>/bailey` só depois de `mvn verify` passar - `develop`
    a cada push nessa branch, `latest` só em tags de marco (`m*-*`).
    Resolve o maior ponto de fricção pra self-host: antes, tanto o
    painel quanto um cliente precisavam clonar e buildar localmente.
  - `docs/PROVISIONING_RUNBOOK.md` (novo): sequência documentada de
    ponta a ponta pra provisionar uma instância - antes esse
    conhecimento estava espalhado entre `docker-compose.yml`,
    `.env.example` e a cabeça de quem implementou.
  - Testes: `ApiKeyBootstrapTest` (Testcontainers Postgres real - insere
    com chave configurada e tabela vazia, não insere com chave vazia,
    não duplica com a tabela já populada); `FallbackLlmPortTest` ganha
    assert de que a mensagem do alerta contém o `bot_id`.
  - Tag `m6-provisionamento` criada sobre o `develop` pós-merge (ver
    "Tags de entrega" abaixo) - fora do roadmap original do `AGENTS.md`,
    mas segue o mesmo critério objetivo de entrega dos marcos anteriores.

### `feature/app-evolution-channel-config` (M2, pós-tag `m2-whatsapp`)

- **Motivo:** ao escrever `docs/INTEGRATION_GUIDE.md`, uma revisão do
  código real (não da memória de implementação) encontrou que
  `EvolutionChannelAdapter` (item 9, M2) nunca foi composto em
  `bailey-app` - existia e tinha teste de contrato próprio, mas sem
  nenhum `@Bean`/propriedade, não era possível habilitá-lo numa
  instância real. Documentado como gap conhecido no guia antes de ser
  corrigido aqui.
- **Resolve:**
  - `EvolutionProperties` (novo, `@ConfigurationProperties`) e
    `EvolutionChannelConfiguration` (novo), mesmo padrão exato de
    `WhatsAppCloudProperties`/`WhatsAppCloudChannelConfiguration`:
    `ChannelPort` só é composto com
    `bailey.channels.evolution.enabled=true`; sem isso, a aplicação
    sobe normalmente e o canal simplesmente não existe. Sem default
    para `base-url` (self-hosted, sem endpoint único como o WhatsApp
    Cloud API tem) - diferente do `api-version` do WhatsApp, que tem.
  - `ChannelWebhookController`/`ChannelPortRegistry`/
    `ProcessBufferedTurnHandler` não precisaram de nenhuma mudança -
    já roteiam por `ChannelPort#kind()` de forma genérica; bastou o
    novo bean aparecer na lista para `POST /channels/evolution/{accountId}/webhook`
    funcionar.
  - `application.yml`/`docker-compose.yml`/`.env.example`: novas
    variáveis `EVOLUTION_ENABLED`/`EVOLUTION_INSTANCE_NAME`/
    `EVOLUTION_API_KEY`/`EVOLUTION_BASE_URL`, mesmo padrão `:-false`/
    `:-` do canal WhatsApp Cloud API.
  - `docs/INTEGRATION_GUIDE.md`: linha do Evolution na tabela de
    canais atualizada de "adaptador pronto, não composto" para
    "produção, opcional".
  - Testes: `EvolutionChannelConfigurationTest` (`ApplicationContextRunner`,
    mesmo padrão de `WhatsAppCloudChannelConfigurationTest`) - bean
    ausente por padrão/quando desabilitado, presente e com os
    campos certos quando habilitado; `ProductionApplicationYmlTest`
    ganha as mesmas asserções de regra 11 (segredo só por env var) e
    de desabilitado-por-padrão já aplicadas ao WhatsApp Cloud API.

### `feature/app-bot-bootstrap` (M1, pós-tag `m6-provisionamento`)

- **Motivo:** rodando o smoke test real de `docs/PROVISIONING_RUNBOOK.md`
  contra `docker-compose` (chaves reais de Anthropic/OpenAI, não
  Testcontainers) - a primeira mensagem de uma instância nova falhava
  com `violates foreign key constraint "conversations_bot_id_fkey"`.
  `bots` nunca teve nenhum mecanismo de seed desde o M1 (`feature/bot-config-m1`
  já previa isso: "carregar de verdade da tabela bots é M5" - nunca
  foi, nem em M5 nem em M6, porque `bots` não é lida pela aplicação em
  lugar nenhum, só existe como âncora de FK).
- **Resolve:**
  - `BotBootstrap` (novo, `ApplicationRunner`): garante uma linha em
    `bots` para `BotProperties.id()` no boot, `ON CONFLICT (id) DO
    NOTHING` (não sobrescreve um nome já definido manualmente).
    Diferente de `ApiKeyBootstrap`: sempre roda, sem flag de opt-in -
    não cria segredo nenhum, só espelha a config que já existe.
    Condicional a `spring.flyway.enabled=true` (mesmo padrão de
    `SchedulerConfiguration`, ADR 0002) - contextos de teste com H2 e
    Flyway desligado não têm a tabela `bots`.
  - `FlywayAutoConfigurationTest`: assert de `bots` vazio após o boot
    virou assert de 1 linha - o teste provava corretamente o
    comportamento *antigo* (nada semeava `bots`), precisou ser
    atualizado para o novo.
  - `docs/PROVISIONING_RUNBOOK.md`: passo 3 (subir a instância) agora
    menciona `BotBootstrap` explicitamente junto do Flyway.
  - Testes: `BotBootstrapTest` (Testcontainers Postgres real - insere
    quando não existe, não sobrescreve um nome já existente).

---

## Como retomar

1. Ver qual é o primeiro item não marcado (`- [ ]`) na seção mais no topo.
2. Criar a branch sugerida a partir de `develop`.
3. TDD quando o item for lógica de `core` (fakes já existentes ou criados
   nesse mesmo item).
4. Marcar o item como `- [x]` neste arquivo no commit que o conclui **e**
   adicionar uma entrada na seção "Histórico de implementação" acima, com
   o motivo (o que não dava para fazer antes) e o que a feature resolve.
5. Se o item concluído fecha um marco inteiro do roadmap (M1–M5), seguir a
   seção "Tags de entrega" antes de considerar o marco encerrado.
