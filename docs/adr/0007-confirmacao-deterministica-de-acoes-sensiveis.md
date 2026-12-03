# 0007 — Confirmação de ações sensíveis é decidida pelas Políticas, não pelo LLM

- **Status:** Aceita
- **Data:** 2026-12-02
- **Contexto:** M4 (Ações) — `feature/pipeline-tool-confirmation`

## Contexto

O loop de ferramentas do `Agent` (`ToolPort`/`ToolCallRequest`/`ToolResult`)
já existia desde o M1, adiantado — mas uma ferramenta com
`requiresConfirmation() == true` nunca era executada, nem depois do
usuário responder "sim" ao convite do LLM: não havia nenhum estado
ligando a pergunta à resposta. Fechar esse ciclo (AGENTS.md regra 10:
"Ações sensíveis de ferramentas exigem confirmação explícita do
usuário") exigia decidir **quem** reconhece que o usuário confirmou — o
próprio LLM (olhando o histórico e decidindo) ou um mecanismo
determinístico do core.

## Decisão

A confirmação é reconhecida pelas **Políticas** (`Policies`,
deterministas, antes da IA), não pelo LLM. Quando o `Agent` propõe uma
ferramenta sensível, o core guarda o pedido
(`ConversationStore#savePendingToolCall`). A mensagem seguinte do
usuário passa por `Policies.evaluate()` *antes* de qualquer chamada ao
LLM: se houver um pedido pendente, a mensagem é classificada contra uma
lista fixa de palavras afirmativas ("sim", "confirmo", "confirmar",
"pode", "isso", "ok") — qualquer coisa fora dessa lista (incluindo
ambiguidade) conta como recusa. Só então `HandleInboundMessage` executa
a ferramenta de verdade.

## Motivo

- Alternativa descartada: o próprio LLM sinaliza confirmação via um
  campo `confirmed` por chamada de ferramenta no schema de saída — mais
  simples (sem estado novo no core), mas delega a uma IA a decisão de
  liberar uma ação potencialmente irreversível (agendar, cancelar,
  cobrar), o tipo de decisão que a regra 10 do AGENTS.md parece querer
  tirar da IA. Decisão tomada com o usuário (`AskUserQuestion`),
  escolhida a opção determinística.
- Uma lista fixa de palavras, não uma classificação mais "inteligente"
  (ex. sentimento), porque o custo de um falso positivo aqui é executar
  uma ação sensível sem intenção clara do usuário — errar para o lado
  da recusa é o comportamento seguro.

## Consequências

- Uma confirmação só vale uma vez: `takePendingToolCall` lê-e-limpa, e
  qualquer mensagem (confirmando, recusando, ou irrelevante) consome o
  pendente. Se o usuário demorar e mandar outra coisa antes de
  responder, a ferramenta proposta simplesmente não executa mais — sem
  re-perguntar.
- Uma conversa só tem uma confirmação pendente por vez (mesma
  simplificação já usada para `pending_callback_url`). Se o `Agent`
  propuser uma segunda ferramenta sensível antes da primeira ser
  resolvida, a mais recente sobrescreve a anterior.
- A lista de palavras afirmativas é compartilhada entre todas as
  ferramentas sensíveis do bot — não há (ainda) uma frase de
  confirmação específica por ferramenta. Sem caso real pedindo isso.
