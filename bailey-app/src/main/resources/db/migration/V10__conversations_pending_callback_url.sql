-- Suporte a debounce no modo callback de POST /v1/messages
-- (ARCHITECTURE.md secao 9: "callback - ... Debounce disponivel.").
-- O callback_url da requisicao original nao sobrevive a passagem pelo
-- buffer/debounce (a mesma lacuna documentada para InboundMessage.metadata
-- em geral - feature/pipeline-buffer-scheduler-real): precisa ser lembrado
-- em algum lugar para o job de debounce (ProcessBufferedTurnHandler) saber
-- pra onde entregar quando o turno combinado terminar. Mesmo padrao de
-- V6__conversations_source_and_outbound_tracking.sql (contexto extra na
-- propria linha da conversa, lido/limpo pelo handler do job).
ALTER TABLE conversations ADD COLUMN pending_callback_url text;
