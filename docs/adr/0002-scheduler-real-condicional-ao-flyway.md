# 0002 — Scheduler real do debounce composto condicionalmente ao Flyway

- **Status:** Aceita
- **Data:** 2026-12-01
- **Contexto:** M2 (WhatsApp) — `feature/pipeline-buffer-scheduler-real`

## Contexto

O `Buffer` (pipeline, desde `feature/pipeline-buffer`) já sabia *agendar*
o job `process_buffered_turn` via `JobScheduler`, mas nada o processava de
verdade — o item anterior (`feature/channel-webhook-endpoint`) deixou
`bufferingEnabled=false` deliberadamente, para não perder mensagens em
silêncio enquanto o handler do job não existisse.

Implementar o handler de verdade exigiu compor um
`com.github.kagkarlsson.scheduler.Scheduler` real (polling + task
registrada), que faz `SELECT`/`UPDATE` contínuos contra a tabela
`scheduled_tasks`. Essa tabela só existe quando o Flyway migrou o schema
(`V5__scheduled_tasks_schema.sql`) — e nem todo contexto da aplicação tem
isso: `BaileyApplicationTests` (smoke test, `@SpringBootTest` puro) usa
H2 em memória com `spring.flyway.enabled=false` (`application.yml` de
teste), justamente para não depender de infraestrutura externa num teste
que só verifica se o contexto sobe.

## Decisão

`SchedulerConfiguration` (bean do `Scheduler`, `JobScheduler`, `Buffer` e
`ProcessBufferedTurnHandler`) é anotada com
`@ConditionalOnProperty(prefix = "spring.flyway", name = "enabled", havingValue = "true")`.
`HandleInboundMessage` (bean em `PipelineConfiguration`) recebe
`@Nullable Buffer buffer` — contextos sem Flyway habilitado simplesmente
não têm debounce; `ChannelWebhookController` usa
`bufferingEnabled=true` incondicionalmente, mas isso só importa de
verdade quando alguém chama `handle()` com uma mensagem real (nenhum
teste sem Flyway faz isso).

## Motivo

- Reaproveitar `spring.flyway.enabled` (já existente, já usado por todo
  teste que precisa de um schema real via Testcontainers) evita inventar
  uma segunda flag só para isso — um `Scheduler` fazendo polling contra
  uma tabela que não existe falharia o startup, e ninguém que desligou o
  Flyway queria um `Scheduler` de verdade de qualquer forma.
- Quebrar com `@ConditionalOnBean`/criar dois `HandleInboundMessage`
  (um com buffer, outro sem) seria mais código para o mesmo resultado —
  `@Nullable` no parâmetro do método `@Bean` já é suficiente, e
  `HandleInboundMessage.handle(..., bufferingEnabled)` já tratava
  `buffer == null` como erro de uso (`IllegalStateException`) antes
  desta decisão, não precisou mudar.
- Isso também resolveu, de quebra, um ciclo real de dependência entre
  beans (`handleInboundMessage → buffer → jobScheduler → scheduler →
  processBufferedTurnTask → processBufferedTurnHandler → handleInboundMessage`
  de volta) — `ProcessBufferedTurnHandler` recebe um
  `ObjectProvider<HandleInboundMessage>` em vez do bean direto, porque
  `@Lazy` não funciona em `HandleInboundMessage` (é `final`, CGLIB não
  gera proxy).

## Consequências

- Qualquer teste de contexto completo que precise do debounce de
  verdade (`ChannelWebhookControllerTest`, `ProcessBufferedTurnEndToEndTest`,
  `EndToEndWhatsAppFaqTest`) já usa Testcontainers + `spring.flyway.enabled=true`
  — nada extra precisou ser feito ali.
- Se um dia `BaileyApplicationTests` precisar exercitar o debounce de
  verdade, vai precisar trocar para Testcontainers também (hoje não
  precisa — só verifica `contextLoads()`).
- Produção sempre tem `spring.flyway.enabled=true` (default do
  `application.yml` real) — o `Scheduler` real sempre é composto fora de
  teste.
