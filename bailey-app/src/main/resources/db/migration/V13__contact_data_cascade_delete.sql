-- Suporte a exclusao de dados por contato (ARCHITECTURE.md secao 16,
-- LGPD, M5): apagar um contato deve apagar tudo vinculado a ele, sem
-- precisar de uma ordem de DELETEs mantida a mao em cada tabela que
-- vier a referenciar conversation_id no futuro. ON DELETE CASCADE nas
-- chaves estrangeiras existentes - nomes de constraint sao os gerados
-- automaticamente pelo Postgres (padrao <tabela>_<coluna>_fkey) para um
-- REFERENCES inline sem CONSTRAINT nomeado, como todas estas foram
-- declaradas.
ALTER TABLE messages DROP CONSTRAINT messages_conversation_id_fkey;
ALTER TABLE messages ADD CONSTRAINT messages_conversation_id_fkey
    FOREIGN KEY (conversation_id) REFERENCES conversations(id) ON DELETE CASCADE;

ALTER TABLE outbox_events DROP CONSTRAINT outbox_events_conversation_id_fkey;
ALTER TABLE outbox_events ADD CONSTRAINT outbox_events_conversation_id_fkey
    FOREIGN KEY (conversation_id) REFERENCES conversations(id) ON DELETE CASCADE;

ALTER TABLE handoffs DROP CONSTRAINT handoffs_conversation_id_fkey;
ALTER TABLE handoffs ADD CONSTRAINT handoffs_conversation_id_fkey
    FOREIGN KEY (conversation_id) REFERENCES conversations(id) ON DELETE CASCADE;

ALTER TABLE webhook_deliveries DROP CONSTRAINT webhook_deliveries_event_id_fkey;
ALTER TABLE webhook_deliveries ADD CONSTRAINT webhook_deliveries_event_id_fkey
    FOREIGN KEY (event_id) REFERENCES outbox_events(id) ON DELETE CASCADE;

ALTER TABLE conversations DROP CONSTRAINT conversations_contact_id_fkey;
ALTER TABLE conversations ADD CONSTRAINT conversations_contact_id_fkey
    FOREIGN KEY (contact_id) REFERENCES contacts(id) ON DELETE CASCADE;

-- tool_calls (V12) nunca teve FK nenhuma - so uma coluna uuid solta.
-- Ganha uma agora, ja com cascade, pela mesma razao.
ALTER TABLE tool_calls ADD CONSTRAINT tool_calls_conversation_id_fkey
    FOREIGN KEY (conversation_id) REFERENCES conversations(id) ON DELETE CASCADE;
