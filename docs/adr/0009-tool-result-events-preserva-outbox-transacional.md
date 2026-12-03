# 0009 — `ToolResult.events()` em vez de uma ferramenta publicar direto

- **Status:** Aceita
- **Data:** 2026-12-03
- **Contexto:** M4 (Ações) — `feature/adapter-http-tool` (`CollectLeadTool`)

## Contexto

`CollectLeadTool` precisa emitir um `DomainEvent` (`lead.qualified`)
quando executa. O projeto já tem um `EventPublisher`
(`ARCHITECTURE.md` seção 6.7): o `Dispatcher` grava todos os eventos de
um turno no outbox **na mesma transação** do resto do turno (resposta
persistida, estado da conversa atualizado). Ferramentas executam dentro
do loop do `Agent`, bem antes do `Dispatcher` abrir essa transação — se
`CollectLeadTool` recebesse um `EventPublisher` e publicasse direto, o
evento sairia **fora** dessa transação, quebrando a garantia de
atomicidade que todo o resto do projeto preserva.

## Decisão

`ToolResult` ganha um campo `events()` (`List<DomainEvent>`). Uma
ferramenta não publica nada — só **reporta** os eventos que sua
execução deveria gerar. `Agent` (loop de auto-execução) e
`HandleInboundMessage` (`executeConfirmedTool`, caminho de confirmação)
acumulam esses eventos ao longo do turno e os entregam ao `Dispatcher`
junto com qualquer outro evento do turno (ex. `kb.miss`) — tudo gravado
na mesma transação de sempre.

## Motivo

- Alternativa descartada: injetar `EventPublisher`/`TransactionRunner`
  em `CollectLeadTool` e publicar direto — romperia a garantia de
  atomicidade (seção 6.7) logo na primeira ferramenta nativa que
  precisasse de um evento.
- Um construtor de 3 argumentos (`ToolResult(success, outputJson,
  error)`) continua existindo para o caso comum (nenhum evento) —
  `HttpToolPort`/a maioria das ferramentas nunca precisam saber que
  este campo existe.

## Consequências

- Qualquer ferramenta nativa futura que precise emitir um evento segue
  o mesmo padrão (`ToolResult` com `events()` preenchido) — nunca
  recebe `EventPublisher` diretamente.
- Eventos reportados por uma ferramenta cuja chamada acabou rejeitada
  pelos Guardrails na primeira tentativa, mas aprovada na retentativa
  corretiva, não se perdem: `HandleInboundMessage` repassa `extraEvents`
  através da recursão de retentativa (ver `handleAgentResult`).
- Isto não é uma auditoria de execução (isso é `AuditingToolPort`,
  `tool_calls`, ADR separado não escrito por ser mais implementação que
  decisão) — `events()` é para efeitos de domínio que outros sistemas
  externos precisam saber (ex. um CRM assinando `lead.qualified` via
  webhook), não para rastrear que a ferramenta rodou.
