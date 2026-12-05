# Guia de integração — Bailey (Atendente Kit)

> Para quem consome o Bailey de fora: um frontend, um n8n/Make, um CRM
> ou qualquer backend próprio. Descreve só a API HTTP pública — não a
> arquitetura interna (ver `ARCHITECTURE.md`) nem o histórico de como
> cada peça foi construída (ver `IMPLEMENTATION_CHECKLIST.md`).
>
> Cada cliente roda sua **própria instância** do Bailey (não é SaaS
> multi-tenant). Tudo abaixo assume que você já tem a URL base dessa
> instância (ex. `https://bailey.seu-dominio.com`).

---

## 1. Autenticação

Toda rota `/v1/*` (exceto os webhooks de canal, seção 6) exige uma API
key via header:

```
Authorization: Bearer <chave>
```

A chave não é auto-serviço: é gerada e inserida por quem opera a
instância (hash SHA-256 na tabela `api_keys`, nunca em texto puro). Uma
chave tem:

- **Escopos** (`scopes`): quais rotas ela pode chamar (tabela na seção
  2).
- **`bot_ids`**: quais bots ela pode usar (hoje sempre um único bot por
  instância — ver seção 7).

Sem a chave certa, ou com o escopo errado, a resposta é `401`
(não autenticado) ou `403` (autenticado, sem permissão).

Toda requisição autenticada passa por um **rate limit por chave**
(token bucket). Ao exceder, a resposta é `429`.

## 2. Mapa de rotas e escopos

| Rota | Método | Escopo | Para quê |
|---|---|---|---|
| `/v1/messages` | POST | `messages:write` | Enviar uma mensagem do usuário, receber a resposta do bot |
| `/v1/conversations/{id}/handoff/release` | POST | `handoff:write` | Atendente humano libera a conversa de volta pro bot |
| `/v1/conversations/{id}/close` | POST | `handoff:write` | Atendente humano encerra a conversa |
| `/v1/webhooks/subscriptions` | POST | `events:manage` | Assinar eventos de domínio por webhook |
| `/v1/webhooks/subscriptions/{id}` | DELETE | `events:manage` | Cancelar uma assinatura |
| `/v1/kb/documents` | POST / DELETE | `kb:write` | Administrar a base de conhecimento |
| `/v1/contacts/{externalId}/export` | GET | `lgpd:write` | Exportar todos os dados de um contato (LGPD) |
| `/v1/contacts/{externalId}` | DELETE | `lgpd:write` | Apagar todos os dados de um contato (LGPD) |

Erros seguem [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) (`application/problem+json`): `{"status", "title", "detail", ...}`.

---

## 3. Enviar uma mensagem — `POST /v1/messages`

Este é o endpoint principal: qualquer sistema externo manda a mensagem
de um usuário e recebe a resposta do bot, como se fosse "mais um
canal" (o Bailey trata essa chamada exatamente como trataria um
webhook do WhatsApp).

### Request

```json
{
  "bot_id": "clinica-sorriso",
  "reply_mode": "sync",
  "contact": {
    "external_id": "5561999990000",
    "phone": "5561999990000",
    "name": "Ana"
  },
  "message": {
    "id": "msg-001",
    "type": "text",
    "text": "quero agendar uma consulta",
    "timestamp": "2026-12-03T12:00:00Z"
  },
  "metadata": {}
}
```

Campos obrigatórios: `bot_id`, `contact.external_id`, `message.id`,
`message.type`, `message.timestamp`. `message.text` é obrigatório
quando `message.type` é `"text"`.

- **`contact.external_id`** é a sua chave de identidade do usuário —
  use algo estável (telefone, id do seu sistema, etc). A mesma
  `external_id` sempre volta pra mesma conversa.
- **`message.id`** é a sua chave de idempotência — reenviar a mesma
  `message.id` para a mesma conversa não duplica o processamento.
- ⚠️ **Só `message.type: "text"` funciona hoje por este endpoint.**
  `audio`/`image`/`document` são tipos válidos no domínio (usados
  pelos canais de WhatsApp), mas o adaptador HTTP genérico ainda não
  aceita um `media_url` de entrada — mandar um desses tipos aqui falha.
  Se seu caso de uso precisa de mídia de entrada, fale com quem mantém
  a instância antes de depender disso.

### Response (`reply_mode: "sync"`, o padrão)

`200 OK`, resposta já com a réplica do bot:

```json
{
  "conversation_id": "a1b2c3d4-...",
  "messages": [
    {"type": "text", "text": "Temos horário quarta às 10h. Confirma?"}
  ],
  "handoff": null,
  "events": []
}
```

- **`messages[]`**: cada item é um `type` (`text`, `buttons`, `list`,
  `template`, `media`) com os campos daquele tipo. Pra um frontend de
  chat simples, renderizar `text` já cobre o caso comum — os outros
  tipos existem para os canais de WhatsApp (botões, listas, templates
  aprovados).
- **`handoff`**: não nulo quando o bot decidiu transferir pra um
  humano (`{"reason", "summary", "department"}`). O humano continua
  "dentro" da mesma conversa — não é uma API separada do ponto de vista
  do usuário final; quem assume o atendimento usa as rotas da seção 4.
- **`events[]`**: eventos de domínio emitidos neste turno (ver catálogo
  na seção 5). Útil só como sinal rápido — para consumir de verdade,
  assine via webhook (seção 5), não fazendo polling disso aqui.
- **Confirmação de ações sensíveis**: quando o bot propõe uma ação que
  exige confirmação (ex. cancelar algo), a resposta já vem com a
  pergunta em `messages[].text` — não existe um campo especial pra
  isso. Só mande a resposta do usuário ("sim"/"não"/etc.) como a
  próxima mensagem normal; o Bailey decide por conta própria (contra
  uma lista fixa de palavras afirmativas, não pelo LLM) se isso conta
  como confirmação.

### Response (`reply_mode: "callback"`)

Para integrações assíncronas (ex. filas, workers que não podem travar
esperando o LLM responder): adicione `"callback_url"` no corpo. A
resposta imediata é `202 Accepted`, e a resposta de verdade chega depois
via `POST` assinado nesse `callback_url` — só funciona se a instância
tiver `BAILEY_CALLBACK_SECRET` configurado; sem isso, a resposta é
`501`.

```json
{
  "bot_id": "clinica-sorriso",
  "reply_mode": "callback",
  "callback_url": "https://seu-sistema.com/bailey/callback",
  "contact": {"external_id": "5561999990000", "phone": "5561999990000", "name": "Ana"},
  "message": {"id": "msg-001", "type": "text", "text": "oi", "timestamp": "2026-12-03T12:00:00Z"}
}
```

O `POST` recebido em `callback_url` carrega o mesmo corpo da resposta
`sync` (seção acima), mais os headers de assinatura:

| Header | Conteúdo |
|---|---|
| `X-Bailey-Timestamp` | epoch seconds do envio |
| `X-Bailey-Signature` | `sha256=<HMAC-SHA256(timestamp + "." + corpo, segredo)>` |

Verifique a assinatura antes de confiar no corpo — mesmo esquema usado
pelos webhooks de eventos (seção 5).

---

## 4. Transbordo humano

Quando o bot decide transferir (campo `handoff` na resposta, ou o
atendente humano assume manualmente fora do Bailey — ex. um painel de
atendimento), a conversa fica travada para o bot (`HANDOFF_PENDING`/
`HUMAN_ACTIVE`) até alguém chamar:

- `POST /v1/conversations/{conversation_id}/handoff/release` — devolve
  a conversa pro bot.
- `POST /v1/conversations/{conversation_id}/close` — encerra a
  conversa (não aceita mais mensagens até o usuário escrever de novo,
  o que abre uma conversa nova).

Ambos devolvem `{"conversation_id", "state"}`. `close` pode responder
`409` se a conversa já estiver num estado que não permite fechar.

Se a instância está configurada com um adaptador de transbordo real
(webhook, Chatwoot ou notificação por WhatsApp — ver seção 7), a
notificação de "handoff pedido" já sai automaticamente; essas duas
rotas são só para o lado de volta (atendente devolvendo/encerrando).

---

## 5. Eventos de domínio (webhooks assinados)

Para reagir a algo que aconteceu sem fazer polling, assine um webhook:

```
POST /v1/webhooks/subscriptions
{
  "url": "https://seu-sistema.com/hooks/bailey",
  "secret": "um-segredo-que-voce-escolhe",
  "event_types": ["handoff.requested", "lead.qualified"]
}
```

Cada evento assinado chega como:

```json
{
  "id": "evt-uuid",
  "type": "handoff.requested",
  "occurred_at": "2026-12-03T12:00:00Z",
  "bot_id": "clinica-sorriso",
  "conversation_id": "conv-uuid",
  "payload": { "...": "..." }
}
```

com os mesmos headers de assinatura HMAC da seção 3
(`X-Bailey-Event-Id`/`-Timestamp`/`-Signature`). Entregas falhas
reagendam com backoff exponencial; depois de 5 tentativas, a entrega
some da fila ativa (DLQ) e a instância recebe um alerta interno — não
há reentrega automática além disso.

Para parar de receber, cancele a assinatura:

```
DELETE /v1/webhooks/subscriptions/{id}
```

`id` é o valor retornado no cadastro (`POST` acima). `204` se existia e
foi cancelada, `404` se o `id` não existe — chamar duas vezes não é erro
grave de quem chama (idempotente). Sem isso, a única forma de parar uma
entrega era pelo lado de quem opera a instância — se você removeu o
agente/integração que consumia o webhook do seu lado, cancele a
assinatura também, ou o Bailey continua tentando entregar pra sempre.

### Catálogo de eventos hoje disponíveis

| Tipo | Quando |
|---|---|
| `reply.generated` | O bot respondeu um turno (qualquer resposta, não só sucesso) |
| `handoff.requested` | O bot decidiu transferir pra um humano |
| `handoff.released` | Um atendente devolveu a conversa pro bot |
| `conversation.closed` | Uma conversa foi encerrada |
| `kb.miss` | O bot não tinha evidência suficiente na base de conhecimento pra responder |
| `lead.qualified` | A ferramenta nativa `collect_lead` capturou um lead |

> Nota: `ARCHITECTURE.md`/o domínio documentam também `reply.delivered`,
> `reply.failed`, `tool.executed` e `tool.failed` como tipos previstos
> — **nenhum deles é emitido por código nenhum hoje**. Não assine esses
> tipos esperando receber algo.

---

## 6. Canais já integrados

| Canal | Status | Como funciona |
|---|---|---|
| **HTTP genérico ("cérebro")** | ✅ Sempre disponível | `POST /v1/messages` (seção 3) — qualquer n8n, Make, CRM ou backend próprio. Único canal pensado para ser chamado por você. |
| **WhatsApp Cloud API** (Meta oficial) | ✅ Produção, opcional | Webhook próprio (`/channels/...`, autenticado pela assinatura do Meta, não por API key). Liga com `WHATSAPP_ENABLED=true` + credenciais. |
| **Evolution API** (WhatsApp self-hosted/Baileys) | ✅ Produção, opcional | Mesmo padrão do WhatsApp Cloud API acima. Liga com `EVOLUTION_ENABLED=true` + `EVOLUTION_INSTANCE_NAME`/`EVOLUTION_API_KEY`/`EVOLUTION_BASE_URL` (sua instância self-hosted). Suporta texto e mídia só quando a instância envia `base64` inline (`webhook.base64=true`); sem isso, mensagens de mídia falham ao chegar. |
| **Transbordo de saída**: webhook genérico, WhatsApp-notify (avisa um número humano), Chatwoot | ✅ Um por instância, escolhido por config | Não é um "canal" de entrada — é só pra onde o Bailey avisa quando decide transferir. |

**Resumindo a pergunta "somos agnósticos de cliente?"**: sim, pelo
canal HTTP — qualquer sistema com uma API key fala com o bot do mesmo
jeito, sem o núcleo saber quem está do outro lado. Canais de **entrada
por push** (alguém escrevendo direto pro WhatsApp) são limitados ao que
já tem adaptador composto: hoje só WhatsApp Cloud API.

---

## 7. Como um bot é definido (e por que ele não é "dinâmico" ainda)

Um bot é **configuração, não código** — tudo abaixo vai em
`application.yml` (prefixo `bailey.bot`), lido na inicialização da
instância:

```yaml
bailey:
  bot:
    id: clinica-sorriso
    system-prompt: |
      Você atende a Clínica Sorriso. Seja cordial e objetivo.
    knowledge:
      strict: true        # só responde com evidência da KB; sem isso, diz que não sabe
      top-k: 5
      min-score: 0.75
    guardrails:
      max-messages: 3
      max-message-length: 600
      min-confidence-when-strict: 0.6
    max-tool-iterations: 2
    business-hours:
      timezone: America/Sao_Paulo
      off-hours-behavior: answer_and_notify
      off-hours-notice: "Fora do horário, retornamos no próximo dia útil."
      schedule:
        monday: ["08:00-18:00"]
    handoff-keywords: [atendente, humano, pessoa]
    privacy-notice: "Seus dados são usados só para este atendimento (LGPD)."
    retention-days: 180
    tools:
      native-tools: [collect_lead]
      http:
        - name: consultar_horarios
          description: "Consulta horários disponíveis na agenda."
          input-schema: '{"type":"object"}'
          url: "https://sua-agenda.com/api/horarios"
          method: POST
          requires-confirmation: false
          headers:
            Authorization: "Bearer ${AGENDA_API_KEY}"
```

- **Ferramentas** (`tools`): além de ferramentas nativas pré-construídas
  (hoje só `collect_lead`), qualquer API HTTP externa pode ser plugada
  como ferramenta via `tools.http` — sem escrever código. `requires-confirmation: true`
  faz o bot pedir confirmação explícita do usuário antes de executar
  (ARCHITECTURE.md/AGENTS.md regra sobre ações sensíveis).
- A base de conhecimento é alimentada via `POST`/`DELETE
  /v1/kb/documents` (escopo `kb:write`) — isso sim é dinâmico, em
  runtime, sem redeploy.

### O que NÃO é dinâmico hoje

- **Um bot por instância.** Não existe (ainda) um jeito de criar um
  segundo bot, ou alterar `system-prompt`/`guardrails`/`tools`, sem
  editar o `application.yml` e **reiniciar a instância**. Não há tabela
  `bots` carregada em runtime, nem endpoint de administração de bot.
- **Não é multi-tenant.** Cada cliente = uma instância própria, deploy
  isolado. Não dá para "criar um agente" via API para um cliente novo
  sem provisionar uma instância nova.
- Isso foi uma decisão deliberada até aqui (ver `AGENTS.md`: "não
  antecipe marcos futuros"), não uma limitação técnica de fundo — o
  núcleo (`BotConfig`) já é um objeto de configuração comum; o que falta
  é um carregador que leia de uma tabela versionada em vez do YAML
  estático, e uma API de administração por cima. Se isso for uma
  prioridade, é um próximo marco (M6) a ser desenhado, não uma extensão
  pequena do que existe.

---

## 8. LGPD

- `GET /v1/contacts/{externalId}/export` devolve todo o histórico do
  contato (conversas + mensagens).
- `DELETE /v1/contacts/{externalId}` apaga o contato e **tudo** que
  referencia ele em cascata (mensagens, conversas, handoffs, eventos,
  entregas de webhook) — irreversível.
- Mensagens mais antigas que `bailey.bot.retention-days` (padrão: 180
  dias, se não configurado) são apagadas automaticamente por um job
  diário — só as mensagens, a conversa e o contato continuam existindo.

---

## 9. Erros e confiabilidade — o que esperar

- Toda entrada é idempotente por `message.id`/`Idempotency-Key` — pode
  reenviar com segurança em caso de timeout de rede.
- Falha transitória num provedor externo (LLM, etc.) tenta um segundo
  provedor automaticamente antes de devolver erro ao chamador — o bot
  "nunca fica mudo": se os dois falharem, o usuário recebe uma mensagem
  de contingência e a conversa vai para transbordo, não um erro cru.
- `5xx` do Bailey não deveria acontecer em uso normal — reporte como bug.
  `4xx` (`400`/`401`/`403`/`404`/`409`/`429`) são esperados e carregam
  detalhe no corpo (RFC 9457).
