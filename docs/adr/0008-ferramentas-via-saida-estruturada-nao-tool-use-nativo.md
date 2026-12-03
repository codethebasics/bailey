# 0008 — Ferramentas chamadas via saída estruturada, não tool-calling nativo do provedor

- **Status:** Aceita
- **Data:** 2026-12-02
- **Contexto:** M4 (Ações) — `feature/adapter-llm-tool-calling`, `feature/adapter-llm-fallback`

## Contexto

Tanto o Claude (Anthropic) quanto a OpenAI têm um mecanismo nativo de
"tool use"/"function calling": o provedor recebe uma lista de funções
disponíveis, decide chamar uma, e espera de volta um bloco específico
de "resultado da ferramenta" referenciando o ID da chamada, antes de
continuar a conversa. Era preciso decidir se `AnthropicLlmPort`/
`OpenAiLlmPort` usariam esse mecanismo nativo ou não.

## Decisão

Nenhum dos dois adapters usa o tool-calling nativo do provedor. As
ferramentas disponíveis entram **descritas em texto** no system prompt
(nome, descrição, JSON Schema de entrada — mesmo tratamento já dado aos
trechos da base de conhecimento pelo `Agent`: referência para o modelo
decidir, não instrução de fora do bot), e o LLM devolve um array
`tool_calls` dentro do **mesmo envelope JSON estruturado** que já
carrega `messages`/`confidence`/`handoff` (o mecanismo de saída
estruturada que ambos os adapters já usavam desde M1/M1, não um
recurso novo).

## Motivo

- `ToolCallRequest`/`ToolResult` (core, M1) já existiam sem um campo de
  ID de chamada — exatamente o que o tool-calling nativo exigiria para
  parear corretamente um `tool_use` com seu `tool_result`. Adotar o
  nativo agora exigiria redesenhar esses tipos.
- Um único mecanismo (saída estruturada) para tudo que o LLM devolve —
  texto, confiança, decisão de transbordo e agora ferramentas — é mais
  simples de manter e testar do que dois protocolos paralelos
  (estruturado para o resto, nativo só para tools).
- Cada provedor tem seu próprio formato de tool-calling nativo
  (Anthropic e OpenAI não são compatíveis entre si) — ficar com saída
  estruturada em ambos elimina essa divergência logo na origem,
  importante especialmente para `OpenAiLlmPort` existir só como
  fallback do principal: as duas implementações precisam produzir
  exatamente o mesmo `LlmResponse`.

## Consequências

- O LLM nunca recebe uma confirmação estruturada de que uma ferramenta
  específica foi aceita como válida antes de tentar chamá-la — erros de
  nome de ferramenta só são percebidos quando `Agent`/`HandleInboundMessage`
  tentam localizá-la em `BotConfig.tools()` e não encontram (silenciosamente
  ignorada no loop de auto-execução; nunca deveria acontecer em
  produção, já que as ferramentas descritas no prompt vêm da mesma
  lista).
- Se algum provedor futuro só suportar tool-calling nativo (sem um
  mecanismo de saída estruturada livre o bastante para incluir um
  campo `tool_calls` arbitrário), esta decisão precisa ser revisitada
  para esse adapter especificamente — não é uma garantia do core, é uma
  escolha de implementação de cada `LlmPort`.
- `OUTPUT_SCHEMA` é duplicado entre `AnthropicLlmPort` e `OpenAiLlmPort`
  (não compartilhado) — ver código de ambos; decisão deliberada, mesmo
  padrão já usado para `StubChatModel` nos testes (cada adapter responsável
  pelas próprias particularidades de protocolo, não uma abstração
  prematura sobre uma coincidência de hoje).
