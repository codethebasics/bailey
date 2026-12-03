-- Suporte a confirmacao de ferramentas sensiveis (ARCHITECTURE.md secao 13,
-- feature/pipeline-tool-confirmation, M4): quando o Agente propoe uma
-- ferramenta com requiresConfirmation()=true, o core guarda o pedido aqui
-- e so executa de verdade se a proxima mensagem do usuario confirmar
-- (Policies, deterministico - nao o LLM se autoconfirmando). Duas colunas
-- (nome + input), nao uma generica, porque precisam ser lidas/limpas juntas
-- - mesmo padrao de V10__conversations_pending_callback_url.sql.
ALTER TABLE conversations ADD COLUMN pending_tool_name text;
ALTER TABLE conversations ADD COLUMN pending_tool_input text;
