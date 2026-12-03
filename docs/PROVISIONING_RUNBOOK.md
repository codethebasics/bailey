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

1. **Baixe a imagem publicada** (CI publica em
   `ghcr.io/<owner>/bailey:<tag>` a cada tag de marco e a cada push em
   `develop` — ver `.github/workflows/docker-publish.yml`) ou faça
   checkout do repositório e deixe o `docker compose build` buildar
   localmente a partir do `docker/Dockerfile`.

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
