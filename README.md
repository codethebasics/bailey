# Bailey (Atendente Kit)

Componente reutilizável de atendimento conversacional com IA, com foco inicial em WhatsApp.
Não é um SaaS: cada cliente recebe sua própria instância, mas o código já é ciente de
múltiplos bots por instância (`botId`). Um bot é **configuração** (persona, base de
conhecimento, horário, transbordo, ferramentas) — não código.

Funciona de três formas, que podem coexistir:

1. **Canal** — recebe webhooks do WhatsApp (Cloud API ou Evolution) e responde diretamente.
2. **Cérebro** — qualquer sistema com API key (n8n, Make, CRM, backend próprio) envia uma
   mensagem canônica para `POST /v1/messages` e recebe a resposta (síncrona ou por callback).
3. **Eventos** — emite webhooks assinados (`handoff.requested`, `lead.qualified`, `kb.miss`...)
   para integrações reagirem sem acoplamento.

## Arquitetura em uma frase

Hexagonal, garantida por módulos Maven: `bailey-core` (Java puro — domínio + pipeline +
portas) não tem Spring no classpath; `bailey-adapters` implementa as portas com Spring,
Spring AI e bibliotecas de infraestrutura; `bailey-app` (Spring Boot) compõe tudo, expõe a
API e roda os jobs. `bailey-test-support` guarda os dublês das portas usados pelos testes
de contrato dos adaptadores e pelos golden tests da aplicação.

Pipeline de cada mensagem: **ingest** (idempotência) → buffer/debounce → mídia (áudio/imagem)
→ **políticas** determinísticas (estado, horário, opt-out) → **agente** (LLM + base de
conhecimento + ferramentas) → **guardrails** → **dispatcher** (resposta, transbordo, eventos
via outbox). Detalhes completos em [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).

## Stack

Java 25 · Spring Boot 4.x · Spring AI 2.x (só em `bailey-adapters`) · Spring Web MVC com
virtual threads · Spring Security · PostgreSQL + pgvector · Flyway · db-scheduler ·
Resilience4j · Logback (JSON) · JUnit 5 + AssertJ · Testcontainers · WireMock · ArchUnit ·
Maven multi-módulo · Docker.

## Como rodar

```bash
# build + testes de todos os módulos
./mvnw verify              # Windows: mvnw.cmd verify

# só o core (rápido, sem Spring)
./mvnw -pl bailey-core test

# banco local (Postgres com pgvector)
docker compose -f docker/docker-compose.yml up -d postgres

# aplicação (requer o Postgres acima)
./mvnw -pl bailey-app spring-boot:run

# testes que chamam um provedor de IA real (manual, fora do build padrão)
./mvnw verify -Plive
```

## Estrutura do projeto

```text
bailey/
├── AGENTS.md                      # contexto e regras obrigatórias para quem (humano ou IA) for alterar o código
├── pom.xml                        # agregador Maven: versões, BOMs (Spring Boot, Spring AI), módulos
├── mvnw / mvnw.cmd                # Maven Wrapper — build sem precisar instalar Maven
├── docker/
│   ├── Dockerfile                 # imagem da app (JRE 25) a partir do jar de bailey-app
│   └── docker-compose.yml         # Postgres+pgvector e a app, para rodar localmente
├── docs/
│   ├── ARCHITECTURE.md            # arquitetura completa: princípios, pipeline, portas, dados, segurança
│   ├── IMPLEMENTATION_CHECKLIST.md# checklist de implementação, histórico de features, critério de tags
│   └── adr/                       # decisões de arquitetura registradas (uma por arquivo, ainda vazio)
├── bots/
│   └── example.yaml               # exemplo de configuração de bot (persona, horário, transbordo, tools)
│
├── bailey-core/                   # Java puro: só depende do JDK + JSpecify (regra travada por build)
│   ├── pom.xml
│   └── src/main/java/io/sector7/bailey/core/
│       ├── domain/                # modelo canônico: InboundMessage, OutboundReply, ReplyPart,
│       │                          # Contact, Conversation/ConversationState, BusinessHours,
│       │                          # DomainEvent e os ids tipados (BotId, ContactId, ConversationId)
│       ├── port/                  # interfaces que o core chama e não implementa: ChannelPort,
│       │                          # LlmPort, KnowledgePort, ConversationStore, ToolPort,
│       │                          # HandoffPort, JobScheduler, EventPublisher, TransactionRunner...
│       └── pipeline/               # casos de uso do pipeline, nesta ordem:
│           ├── Ingest.java         #   idempotência + resolve/cria Contact e Conversation
│           ├── IngestResult.java   #   resultado do Ingest (Accepted ou Duplicate)
│           ├── Policies.java       #   HUMAN_ACTIVE, opt-out, transbordo por palavra-chave, horário
│           └── PolicyDecision.java #   resultado das Policies (Continue/BlockSilently/...)
│                                   #   (Agent, Guardrails e Dispatcher ainda não existem — ver checklist)
│
├── bailey-adapters/                # único módulo que pode depender de Spring, Spring AI e infra
│   ├── pom.xml                     # starters declarados: Spring AI (Anthropic/OpenAI/pgvector),
│   │                                # db-scheduler, Resilience4j, json-schema-validator, Postgres
│   └── src/main/java/io/sector7/bailey/adapters/
│       ├── channel/{whatsappcloud,evolution,http}/   # adaptadores de ChannelPort (ainda vazios)
│       ├── llm/{anthropic,openai}/                   # adaptadores de LlmPort (ainda vazios)
│       ├── knowledge/pgvector/                       # adaptador de KnowledgePort (ainda vazio)
│       ├── store/postgres/                           # adaptador de ConversationStore (ainda vazio)
│       ├── scheduler/dbscheduler/                    # adaptador de JobScheduler (ainda vazio)
│       ├── handoff/{webhook,chatwoot,whatsappnotify}/# adaptadores de HandoffPort (ainda vazios)
│       ├── events/outbox/                            # adaptador de EventPublisher (ainda vazio)
│       └── tools/{http,builtin}/                     # implementações de ToolPort (ainda vazias)
│
├── bailey-app/                     # Spring Boot: único módulo que conhece @SpringBootApplication
│   ├── pom.xml                     # web, security, validation, actuator, Flyway, logstash-logback
│   └── src/main/java/io/sector7/bailey/app/
│       ├── BaileyApplication.java  # ponto de entrada (main)
│       ├── config/                 # @Configuration que monta o core com os adaptadores (vazio ainda)
│       ├── web/                    # controllers e DTOs da API (vazio ainda)
│       ├── security/               # filtro de API key e escopos (vazio ainda)
│       ├── jobs/                   # handlers do db-scheduler: debounce, outbox, retenção (vazio ainda)
│       └── resources/
│           ├── application.yml     # config de infraestrutura da instância (datasource, actuator...)
│           ├── logback-spring.xml  # log em JSON (logstash-logback-encoder) com traceId/botId/conversationId
│           └── db/migration/       # migrações Flyway (vazio ainda — nenhuma tabela criada)
│   └── src/test/.../architecture/
│       └── HexagonalArchitectureTest.java  # ArchUnit: falha o build se o core importar Spring/adapters
│
└── bailey-test-support/            # fakes das portas, reaproveitados entre módulos (escopo test)
    └── src/main/java/io/sector7/bailey/testsupport/
        ├── FakeConversationStore.java  # idempotência, contato/conversa, estado com versão otimista
        ├── FakeLlm.java                # resposta programável + último request recebido
        ├── FakeKnowledgePort.java      # chunks de busca configuráveis
        ├── FakeEventPublisher.java     # acumula eventos publicados
        ├── FakeJobScheduler.java       # jobs de debounce (por id) e avulsos
        └── FakeHandoffPort.java        # tickets de transbordo abertos e mensagens encaminhadas
```

> Cada classe em `domain/` e `port/` tem teste próprio em `src/test/...` (um arquivo
> `*Test.java` por classe com invariante real). Omitidos acima para não duplicar a árvore —
> ver `bailey-core/src/test/java/...` e `bailey-test-support/src/test/java/...`.

Por que os testes do pipeline (`Ingest`, `Policies`) não usam os fakes de
`bailey-test-support`: ver a nota de arquitetura em
[`docs/IMPLEMENTATION_CHECKLIST.md`](docs/IMPLEMENTATION_CHECKLIST.md) (criaria um ciclo de
módulos no Maven). Eles usam um duble local, `InMemoryConversationStore`, dentro do próprio
`bailey-core`.

## Testes e TDD

Código novo no `core` segue **TDD**: o teste é escrito antes da implementação. Nenhum teste
padrão chama um provedor de IA real — isso é feito manualmente com `-Plive`. Mais detalhes em
[`AGENTS.md`](AGENTS.md#testes).

## Estado atual

O projeto está em desenvolvimento ativo, marco **M1 — Cérebro** (ver roadmap em `AGENTS.md`).
Hoje já existem o domínio, as portas e os dois primeiros passos do pipeline (`Ingest`,
`Policies`); os adaptadores concretos (Postgres, pgvector, Anthropic), a API HTTP e a
segurança ainda não foram implementados. O progresso detalhado, item por item, com o motivo
de cada decisão, está em [`docs/IMPLEMENTATION_CHECKLIST.md`](docs/IMPLEMENTATION_CHECKLIST.md)
— esse é o documento para retomar o trabalho caso o contexto de uma sessão se perca.

## Documentação

| Arquivo | Conteúdo |
|---|---|
| [`AGENTS.md`](AGENTS.md) | Contexto e regras obrigatórias do projeto (o que não pode ser violado) |
| [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) | Arquitetura completa: princípios, modelo canônico, pipeline, portas, dados, segurança, roadmap |
| [`docs/IMPLEMENTATION_CHECKLIST.md`](docs/IMPLEMENTATION_CHECKLIST.md) | Checklist de implementação, histórico de features (motivo + o que resolve), critério de tags de entrega |
| [`docs/adr/`](docs/adr/) | Decisões de arquitetura relevantes, uma por arquivo |
