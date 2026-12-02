-- feature/pipeline-buffer-scheduler-real: o handler do job de debounce
-- precisa, dado so um conversation_id, saber (a) por qual canal despachar
-- a resposta (source_kind/channel_account_id - antes descartados por
-- findOrCreateConversation, apesar de ja receber SourceRef) e (b) quais
-- mensagens inbound ainda nao foram respondidas (last_outbound_at, cortado
-- pela ultima vez que o Dispatcher persistiu uma resposta).

ALTER TABLE conversations
    ADD COLUMN source_kind text,
    ADD COLUMN channel_account_id text,
    ADD COLUMN last_outbound_at timestamptz;
