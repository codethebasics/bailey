# Bailey — Diagramas de fluxo e sequência

> Referência visual complementar a `ARCHITECTURE.md` (que tem a prosa
> completa) e aos ADRs (que têm o porquê de cada escolha). Os nomes de
> classe/porta aqui são os do repositório — isto é extraído do código,
> não um esboço à parte. Uma versão navegável com tema próprio está
> publicada como Artifact (link compartilhado separadamente); este
> arquivo é a versão versionada no git, a fonte de verdade.

## Índice

1. [Visão hexagonal](#1-visão-hexagonal)
2. [Turno síncrono](#2-turno-síncrono)
3. [Canal com debounce](#3-canal-com-debounce)
4. [Confirmação de ação sensível](#4-confirmação-de-ação-sensível)
5. [Ciclo de transbordo](#5-ciclo-de-transbordo)
6. [Eventos, webhooks e alertas](#6-eventos-webhooks-e-alertas)

---

## 1. Visão hexagonal

O núcleo (`bailey-core`) não importa Spring, JDBC ou SDK nenhum — só
enxerga o mundo através de portas (interfaces). Cada porta tem um ou
mais adaptadores em `bailey-adapters`; `bailey-app` decide, por
configuração, qual adaptador compõe cada porta numa instância.

```mermaid
flowchart LR
  subgraph EXT["mundo externo"]
    n8n["n8n / CRM / backend próprio"]
    wa["WhatsApp Cloud API"]
    claude["Anthropic"]
    openai["OpenAI"]
    pg[("Postgres + pgvector")]
    tg["Telegram"]
    hooks["assinantes de webhook"]
  end

  subgraph CORE["bailey-core — puro, sem Spring/JDBC"]
    pipe["Ingest → Policies → Agent →
Guardrails → Dispatcher"]
    ports["Portas: ChannelPort · LlmPort ·
KnowledgePort · ToolPort · HandoffPort ·
ConversationStore · EventPublisher · AlertPort"]
  end

  subgraph ADAPT["bailey-adapters — implementações"]
    httpc["HttpChannelAdapter"]
    wac["WhatsAppCloudChannelAdapter"]
    llm["AnthropicLlmPort + FallbackLlmPort"]
    kb["PgVectorKnowledgePort"]
    tool["HttpToolPort / CollectLeadTool"]
    hp["WebhookHandoffPort / ChatwootHandoffPort"]
    store["PostgresConversationStore"]
    pub["PostgresOutboxEventPublisher"]
    alert["TelegramAlertPort"]
  end

  subgraph APP["bailey-app — composição + API"]
    api["MessagesController /
ChannelWebhookController"]
    cfg["AiConfiguration / ChannelConfiguration /
HandoffConfiguration ..."]
  end

  n8n -->|"POST /v1/messages"| api
  wa -->|"webhook assinado"| api
  api --> httpc & wac
  httpc --> pipe
  wac --> pipe
  pipe --- ports
  ports -.implementa.-> llm & kb & tool & hp & store & pub & alert
  cfg -.monta.-> httpc & wac & llm & kb & tool & hp & store & pub & alert
  llm --> claude & openai
  kb --> pg
  store --> pg
  pub --> pg
  hp --> hooks
  alert --> tg
  pub -.outbox.-> hooks
```

**Regra viva:** troca de provedor de LLM, canal ou armazenamento = novo
adaptador, zero mudança no núcleo. `FallbackLlmPort` prova isso na
prática: compõe dois `LlmPort` sem o núcleo saber que há dois.

**Um bot por instância:** `bailey-app` monta tudo a partir de um único
`application.yml` — não há tabela de bots carregada em runtime
(decisão registrada na ADR 0011).

---

## 2. Turno síncrono

O caminho mais direto: qualquer integrador manda uma mensagem via
`POST /v1/messages` e recebe a resposta no próprio `POST`. Dois pontos
de retentativa interna não aparecem pro chamador: o Agente tenta de
novo uma vez se os Guardrails rejeitarem a resposta, e o `LlmPort` pode
cair para um segundo provedor sem o núcleo saber.

```mermaid
sequenceDiagram
  participant C as Integrador
  participant MC as MessagesController
  participant HC as HttpChannelAdapter
  participant HIM as HandleInboundMessage
  participant ING as Ingest
  participant POL as Policies
  participant AG as Agent
  participant GR as Guardrails
  participant DISP as Dispatcher

  C->>MC: POST /v1/messages
  MC->>HC: parseWebhook(raw)
  HC-->>MC: InboundMessage
  MC->>HIM: handle(message, traceId, config)
  HIM->>ING: ingest(message, traceId)
  ING-->>HIM: Accepted(conversation, contact)
  HIM->>POL: evaluate(conversation, message, ...)
  POL-->>HIM: Continue
  HIM->>AG: generate(request)
  AG->>AG: consulta KnowledgePort / LlmPort / ToolPort
  AG-->>HIM: Responded(messages, confidence)
  HIM->>GR: evaluate(responded, strict, limits)
  alt aprovado
    GR-->>HIM: Approved
  else rejeitado (1ª vez)
    GR-->>HIM: Rejected
    HIM->>AG: generate(request) — retry corretivo
    AG-->>HIM: Responded
    HIM->>GR: evaluate — 2ª vez
    GR-->>HIM: Approved ou Rejected final
  end
  HIM->>DISP: dispatch(request)
  DISP->>DISP: tx: idempotência + outbox (seção 6)
  DISP-->>HIM: OutboundReply
  HIM-->>MC: OutboundReply
  MC-->>C: 200 {messages, handoff, events}
```

**Sem evidência na KB:** se o Agente devolve `KnowledgeMiss` em vez de
`Responded`, o turno pula direto para transbordo com evento `kb.miss`
— Guardrails nem é chamado.

**Rejeição final:** se os Guardrails rejeitarem pela segunda vez, a
resposta vira a mensagem de contingência fixa e o turno abre transbordo
por política — o bot nunca fica mudo.

---

## 3. Canal com debounce

Mensagens picadas (três balões em cinco segundos) não geram três
chamadas ao LLM. Políticas determinísticas continuam respondendo de
imediato; só a resposta do Agente espera o usuário parar de digitar.

```mermaid
sequenceDiagram
  participant WA as WhatsApp
  participant CWC as ChannelWebhookController
  participant HIM as HandleInboundMessage
  participant BUF as Buffer
  participant SCH as db-scheduler
  participant PBH as ProcessBufferedTurnHandler
  participant CS as ConversationStore
  participant CP as ChannelPort

  WA->>CWC: POST /channels/whatsapp-cloud (msg 1)
  CWC->>HIM: handle(msg1, bufferingEnabled=true)
  HIM->>HIM: Ingest + Policies → Continue
  HIM->>BUF: schedule(conversation, now, janela)
  BUF->>SCH: agenda process_buffered_turn em now+janela

  WA->>CWC: POST /channels/whatsapp-cloud (msg 2, 3s depois)
  CWC->>HIM: handle(msg2, bufferingEnabled=true)
  HIM->>BUF: schedule(...) — reagenda a MESMA execução
  Note over BUF,SCH: cada mensagem nova empurra o disparo pra frente (debounce)

  SCH->>PBH: dispara quando o silêncio dura a janela inteira
  PBH->>CS: findPendingInboundMessages(conversation)
  PBH->>HIM: handleBufferedMessages(conversation, pendentes, config)
  HIM->>HIM: combina texto das mensagens pendentes
  HIM->>HIM: Agent → Guardrails → Dispatcher (seção 2)
  HIM-->>PBH: OutboundReply
  PBH->>CP: send(contact, parts, ctx)
  CP->>WA: entrega a resposta combinada
```

**Por que não polling:** `Buffer` só agenda uma execução futura via
`JobScheduler` — o `db-scheduler` faz o polling de verdade contra
`scheduled_tasks`, condicional a `spring.flyway.enabled=true`.

**Política determinística não espera:** bloqueio, aviso de horário e
transbordo por palavra-chave despacham na hora, mesmo com buffer
ligado — só a chamada ao LLM é represada.

---

## 4. Confirmação de ação sensível

Uma ferramenta com `requiresConfirmation` nunca executa no mesmo turno
em que é proposta. Quem reconhece a confirmação é uma lista fixa de
palavras afirmativas nas Políticas — determinístico, não uma
inferência do LLM sobre a própria permissão (ver ADR 0007).

```mermaid
sequenceDiagram
  participant U as Usuário
  participant AG as Agent
  participant HIM as HandleInboundMessage
  participant CS as ConversationStore
  participant POL as Policies
  participant TP as ToolPort

  U->>AG: "quero cancelar minha consulta"
  AG->>AG: LLM propõe tool_call (requiresConfirmation)
  AG-->>HIM: Responded(pendingConfirmations=[cancelar_consulta])
  HIM->>CS: savePendingToolCall(conversationId, call)
  HIM->>U: "Posso cancelar sua consulta de quarta?"

  U->>POL: próxima mensagem: "sim"
  POL->>CS: takePendingToolCall(conversationId)
  alt palavra afirmativa (sim / confirmo / pode / ok...)
    POL-->>HIM: ConfirmToolCall(call)
    HIM->>TP: execute(call.inputJson, ctx)
    TP-->>HIM: ToolResult(ok, events)
    HIM->>AG: generate(histórico + resultado da ferramenta)
    AG-->>HIM: Responded("Cancelada!")
    HIM->>U: "Cancelada!"
  else qualquer outra resposta
    POL-->>HIM: DeclineToolCall
    HIM->>U: "Tudo bem, não vou seguir com essa ação."
  end
```

**Consome uma vez:** `takePendingToolCall` lê-e-limpa — qualquer
resposta (confirmando, recusando, ou irrelevante) consome o pendente.
Sem re-perguntar.

**Erra para o lado seguro:** ambiguidade conta como recusa — o custo de
um falso positivo aqui é executar uma ação irreversível sem intenção
clara.

---

## 5. Ciclo de transbordo

Abrir um transbordo trava o bot na conversa (`HANDOFF_PENDING` →
`HUMAN_ACTIVE`). Duas formas de voltar: um atendente libera pela API,
ou o tempo limite expira e o sistema libera por conta própria.

```mermaid
sequenceDiagram
  participant DISP as Dispatcher
  participant CS as ConversationStore
  participant HP as HandoffPort
  participant HT as HandoffTimeout
  participant SCH as db-scheduler
  participant RHT as ReleaseHandoffTimeoutHandler
  participant RH as ReleaseHandoff
  participant ATT as Atendente

  DISP->>CS: save(state=HANDOFF_PENDING)
  DISP->>HP: open(snapshot, decision)
  HP->>HP: webhook assinado / WhatsApp-notify / Chatwoot
  DISP->>HT: schedule(conversation, now, janela)
  HT->>SCH: agenda release_handoff_timeout

  alt atendente responde a tempo
    ATT->>RH: POST /conversations/{id}/handoff/release
    RH->>CS: save(state=BOT_ACTIVE)
    RH->>RH: publish(handoff.released)
  else ninguém responde dentro da janela
    SCH->>RHT: dispara release_handoff_timeout
    RHT->>RH: release(conversationId, "timeout")
    RH->>CS: save(state=BOT_ACTIVE)
  end

  Note over RH: idempotente — liberar um transbordo já<br/>liberado é no-op, não erro
```

**Mensagens durante o transbordo:** enquanto `HANDOFF_PENDING`/
`HUMAN_ACTIVE`, o bot fica em silêncio e só encaminha a mensagem do
usuário pro ticket aberto — não responde por conta própria.

**Adapter plugável:** `HandoffPort` troca entre webhook genérico,
notificação por WhatsApp ou Chatwoot só por configuração — nenhum muda
este fluxo.

---

## 6. Eventos, webhooks e alertas

Todo evento nasce na mesma transação do turno que o gerou — nunca
existe um evento "perdido" entre responder e publicar. A entrega pra
quem assinou é um job separado, com retentativa e um alerta de última
instância quando esgota.

```mermaid
sequenceDiagram
  participant DISP as Dispatcher
  participant MEP as MetricsEventPublisher
  participant POP as PostgresOutboxEventPublisher
  participant DB as outbox_events
  participant WDJ as WebhookDeliveryJob
  participant SUB as Assinante
  participant AP as AlertPort

  DISP->>MEP: publish([DomainEvent]) — mesma tx do turno
  MEP->>MEP: conta bailey.events{type,bot_id}
  MEP->>POP: publish(events)
  POP->>DB: INSERT status=pending

  loop a cada 10s
    WDJ->>DB: SELECT pending
    WDJ->>WDJ: casa event_type com webhook_subscriptions
    WDJ->>SUB: POST assinado (HMAC-SHA256)
    alt 200 OK
      SUB-->>WDJ: 200
      WDJ->>DB: status=delivered
    else falha
      WDJ->>DB: attempts++, next_attempt_at = backoff
      alt esgotou 5 tentativas
        WDJ->>AP: alert("DLQ", bot_id, evento, erro)
        WDJ->>DB: status=dead
      end
    end
  end
```

**Catálogo real:** hoje só `reply.generated`, `handoff.requested`,
`handoff.released`, `conversation.closed`, `kb.miss` e `lead.qualified`
são emitidos de verdade (`reply.delivered`, `reply.failed`,
`tool.executed`, `tool.failed` são previstos no domínio, mas nenhum
código emite nenhum deles hoje).

**Segundo gatilho de alerta:** `FallbackLlmPort` dispara o mesmo
`AlertPort` quando os dois provedores de LLM falham — caminho separado
deste diagrama, mesma porta de saída.
