# Runbook — provisionar uma instância nova da Bailey

> Para quem opera instâncias (manualmente ou automatizando um painel —
> ver `docs/adr/0011-saas-via-n-instancias-isoladas-nao-multi-tenant.md`).
> Cada instância = um bot, um banco, um deploy isolado. Isto documenta
> a sequência de passos; não é uma ferramenta nova.

## Pré-requisitos

- Docker + Docker Compose instalados no host de destino.
- Uma chave da Anthropic e uma da OpenAI (ver `docs/INTEGRATION_GUIDE.md`
  seção sobre chaves de IA — a da OpenAI também autentica embeddings e
  transcrição de áudio, não só o fallback de LLM).
- Se for rodar mais de uma instância no mesmo host: `DB_PORT`/`APP_PORT`
  distintos por instância (ver `docker/.env.example`).

## Passo a passo

1. **Nada a baixar manualmente** — `docker/docker-compose.yml` já
   referencia `ghcr.io/codethebasics/bailey:${BAILEY_IMAGE_TAG:-latest}`
   (CI publica a cada tag de marco e a cada push em `develop` — ver
   `.github/workflows/docker-publish.yml`); `docker compose up -d`
   puxa essa imagem sozinho. Só quem está desenvolvendo a própria
   Bailey precisa buildar local: `./mvnw -pl bailey-app -am package`
   (o Dockerfile só copia o `.jar` já compilado, não compila nada) e
   `docker compose up -d --build` em vez do comando do passo 3.

2. **Prepare a configuração do agente.** Copie
   `docker/.env.example` para `docker/.env` (nunca comitar — já está no
   `.gitignore`) e preencha:
   - `DB_PASSWORD`, `ANTHROPIC_API_KEY`, `OPENAI_API_KEY` (obrigatórios).
   - `BAILEY_SECURITY_BOOTSTRAP_API_KEY`: escolha uma chave forte
     (ex. `openssl rand -hex 32`) — vai ser a primeira API key da
     instância. **Guarde-a em local seguro agora**; depois do primeiro
     boot ela não aparece em lugar nenhum (só o hash fica no banco).
   - Persona do bot (`system-prompt`, `guardrails`, `tools` etc.): hoje
     isso **não** entra pelo `.env` — edite
     `bailey-app/src/main/resources/application.yml` (seção `bailey.bot`)
     antes de buildar a imagem, ou monte um arquivo de config externo
     via volume (ver seção "Configuração do agente" no
     `docs/INTEGRATION_GUIDE.md`). Isso é o maior ponto de atenção pra
     automatizar — cada agente novo precisa de uma imagem/config
     própria, não só de variáveis de ambiente diferentes.
   - Canal (WhatsApp), handoff e alerta: opcionais, preencha se essa
     instância usar.

3. **Suba a instância:**
   ```bash
   docker compose --env-file docker/.env -f docker/docker-compose.yml up -d
   ```
   O Postgres sobe, o app espera ele ficar saudável
   (`depends_on: condition: service_healthy`), o Flyway migra o
   schema automaticamente no boot, e `BotBootstrap` cria a linha do
   bot configurado na tabela `bots` (só uma âncora de integridade
   referencial, nunca lida pela aplicação, mas exigida pelas FKs de
   `conversations`/`outbox_events`/etc.) — nenhum passo manual de
   banco é necessário.

4. **Confirme que a API key de bootstrap foi criada** (só acontece se
   o passo 2 preencheu `BAILEY_SECURITY_BOOTSTRAP_API_KEY` **e** a
   tabela `api_keys` estava vazia): procure no log do container `app`
   por `API key de bootstrap criada para o bot '<id>'`. Se não
   configurou o bootstrap, crie a primeira chave manualmente (ver
   `docs/INTEGRATION_GUIDE.md`, seção 1).

5. **Smoke test** — confirme que a instância responde de ponta a ponta:
   ```bash
   curl -X POST http://localhost:${APP_PORT:-8080}/v1/messages \
     -H "Authorization: Bearer <a chave do passo 2>" \
     -H "Content-Type: application/json" \
     -d '{
       "bot_id": "<bailey.bot.id configurado>",
       "contact": {"external_id": "smoke-test"},
       "message": {"id": "smoke-1", "type": "text", "text": "oi", "timestamp": "2026-01-01T00:00:00Z"}
     }'
   ```
   Resposta `200` com `messages[]` preenchido = instância operacional.

6. **(Opcional) Popule a base de conhecimento** via
   `POST /v1/kb/documents` (escopo `kb:write`, mesma chave) — não exige
   reiniciar a instância (ver `docs/INTEGRATION_GUIDE.md` seção 7).

## Testar o canal Evolution (WhatsApp self-hosted) localmente

`docker/docker-compose.evolution.yml` sobe um servidor Evolution API
completo (Postgres + Redis próprios, independentes dos da Bailey) só
pra desenvolvimento/teste — não é infraestrutura de produção, e não é
parte da Bailey (ver ADR 0011: é um serviço externo, consumido via
`EvolutionChannelAdapter`, do jeito que a instância de produção de um
cliente também seria).

1. **Suba os dois juntos** (mesma rede, Bailey enxerga o Evolution pelo
   nome do serviço):
   ```bash
   docker compose --env-file docker/.env -f docker/docker-compose.yml -f docker/docker-compose.evolution.yml up -d
   ```
   Preencha `EVOLUTION_GLOBAL_API_KEY`/`EVOLUTION_DB_PASSWORD`/`EVOLUTION_PORT`
   no `docker/.env` (ver `.env.example`) — são do **servidor** Evolution
   em si, diferentes de `EVOLUTION_API_KEY`/`EVOLUTION_INSTANCE_NAME`/
   `EVOLUTION_BASE_URL`, que são a Bailey *se conectando* a uma instance
   já criada.

2. **Crie uma instance e pareie:**
   ```bash
   curl -X POST http://localhost:${EVOLUTION_PORT:-8081}/instance/create \
     -H "Content-Type: application/json" -H "apikey: $EVOLUTION_GLOBAL_API_KEY" \
     -d '{"instanceName": "<nome>", "integration": "WHATSAPP-BAILEYS", "qrcode": true}'
   ```
   Abra `docker/evolution-pairing-tool.html` no navegador (preencha
   base URL/instance/API key no formulário — nada fica salvo além do
   seu próprio navegador) e escaneie o QR em **WhatsApp → Aparelhos
   conectados → Conectar aparelho**. O QR do Baileys expira em
   segundos; a ferramenta busca um novo sozinha a cada 5s até parear.

3. **Configure o webhook da instance** apontando pro container da
   Bailey (nome do serviço `app`, não `localhost`):
   ```bash
   curl -X POST http://localhost:${EVOLUTION_PORT:-8081}/webhook/set/<nome> \
     -H "Content-Type: application/json" -H "apikey: $EVOLUTION_GLOBAL_API_KEY" \
     -d '{"webhook": {"enabled": true, "url": "http://app:8080/channels/evolution/<nome>/webhook", "headers": {"apikey": "<a mesma EVOLUTION_GLOBAL_API_KEY>"}, "events": ["MESSAGES_UPSERT"]}}'
   ```

4. **Ligue o canal na Bailey** (`docker/.env`): `EVOLUTION_ENABLED=true`,
   `EVOLUTION_INSTANCE_NAME=<nome>`, `EVOLUTION_API_KEY=<mesma chave>`,
   `EVOLUTION_BASE_URL=http://evolution-api:8080` — recrie só o
   container `app` pra aplicar (`docker compose ... up -d app`).

**Se desconectar** (alguém remove o aparelho em "Aparelhos conectados"):
a instance continua existindo no Evolution, só com `state: close` —
não precisa recriar nada, só repetir o passo 2 (a ferramenta de
pareamento já busca um QR novo).

### Como isso funcionaria em produção (decisão do painel, não da Bailey)

A Evolution API, ao contrário da Bailey, **já é multi-tenant por
natureza** — um servidor Evolution aguenta várias `instance` (um número
de WhatsApp cada) ao mesmo tempo. Isso abre duas formas de organizar:

- **Um Evolution compartilhado**, uma `instance` por cliente dentro
  dele — mais barato de operar, mas os dados de sessão de todos os
  clientes ficam no mesmo banco do Evolution.
- **Um Evolution por cliente** (junto com a instância isolada da
  Bailey) — mais isolamento, mesmo modelo de N-instâncias-isoladas já
  adotado pra Bailey, custo de infra maior.

Em qualquer dos dois casos, **o pareamento (mostrar o QR pro cliente)
precisa de uma interface** — o cliente final não vai rodar `curl`. Essa
interface pertence ao **painel** (chama a API do Evolution direto:
criar a instance, buscar o QR, mostrar status de conexão), não à
Bailey — a Bailey só recebe/envia mensagem depois que o canal já está
pareado e configurado, do mesmo jeito que ela também não sabe nada
sobre como um número chegou a existir na Cloud API oficial.

## Decomissionar uma instância

Pare e remova o container e, se a instância for mesmo encerrada (não
uma pausa), rode `DELETE /v1/contacts/{externalId}` por contato
restante antes de descartar o volume do Postgres — ou descarte o
volume direto se não houver obrigação de reter os dados (LGPD: o
cliente é o controlador dos dados dos contatos, confirme com ele antes).

## Limitações conhecidas (ver seção M6 de `IMPLEMENTATION_CHECKLIST.md`)

- Mudar a persona/ferramentas de um agente já criado exige reconstruir
  a imagem ou remontar o arquivo de config e **recriar** o container
  dessa instância (não é hot-reload). Como as instâncias são isoladas,
  isso não afeta outros clientes.
- Nenhuma automação de provisionamento (criar banco, subir container,
  configurar reverse proxy) existe ainda neste repositório — este
  runbook é manual; um painel que automatize isso é um projeto externo
  (ver ADR 0011).
