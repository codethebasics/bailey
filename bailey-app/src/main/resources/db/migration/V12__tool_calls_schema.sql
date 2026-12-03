-- Auditoria de execucao de ferramentas (ARCHITECTURE.md secao 13/15, M4):
-- toda chamada de ToolPort composta pela aplicacao e auditada aqui -
-- entrada, saida, duracao, status. AuditingToolPort (bailey-adapters)
-- grava uma linha por execucao, decorando qualquer ToolPort.
CREATE TABLE tool_calls (
    id          uuid PRIMARY KEY,
    bot_id      text NOT NULL REFERENCES bots(id),
    conversation_id uuid NOT NULL,
    tool_name   text NOT NULL,
    input_json  text NOT NULL,
    output_json text,
    success     boolean NOT NULL,
    error       text,
    duration_ms bigint NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX idx_tool_calls_conversation_id ON tool_calls (conversation_id);
CREATE INDEX idx_tool_calls_bot_id ON tool_calls (bot_id);
