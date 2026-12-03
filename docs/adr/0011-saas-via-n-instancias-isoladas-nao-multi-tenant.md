# 0011 — SaaS de agentes via N instâncias isoladas, não multi-tenancy na Bailey

- **Status:** Aceita
- **Data:** 2026-12-03
- **Contexto:** proposta de produto — painel que provisiona agentes
  online para clientes, mantendo a opção de instalação isolada na
  máquina do próprio cliente

## Contexto

Surgiu a necessidade de decidir como oferecer a Bailey como produto: um
painel onde o operador cria um agente por cliente (mínimo 5 clientes =
5 agentes), cada cliente acessando e configurando só o seu, **mantendo
a opção** de um cliente preferir instalar a Bailey isolada na própria
infraestrutura em vez de usar o painel hospedado.

Havia duas arquiteturas candidatas:

1. **N instâncias isoladas da Bailey** (um processo + um banco por
   agente), orquestradas por um painel/control-plane **externo** ao
   repositório da Bailey.
2. **Multi-tenancy real dentro da Bailey** (um processo só, bots
   carregados de uma tabela em runtime, roteados por request).

## Decisão

**Opção 1.** A Bailey continua um bot por instância (`ARCHITECTURE.md`:
*"Não é SaaS. Cada cliente recebe uma instância própria"*) — essa
premissa, presente desde o M1, não muda. O painel de criação de
agentes é um **sistema novo, separado deste repositório**: ele não
importa a Bailey como biblioteca (não existe essa forma de uso — a
Bailey só é consumida via HTTP, ver `INTEGRATION_GUIDE.md`); ele
provisiona N processos da mesma imagem Docker, cada um com seu próprio
banco e configuração.

A Bailey em si recebe só os ajustes necessários para ser **provisionável
por automação** (checklist na seção M6 de `IMPLEMENTATION_CHECKLIST.md`),
não para virar multi-tenant.

## Motivo

- **Isolamento por processo/banco é o que já existe e já foi testado
  em 5 marcos** — trocar para multi-tenancy agora não é um ajuste, é
  reescrever `BotProperties`/`SecurityConfiguration`/
  `KnowledgeAdminController`/`ContactDataController` (todos resolvem
  `bot_id` de uma config fixa da instância, não do request) e todo o
  modelo de autenticação por API key.
- **O requisito de "cliente pode instalar isolado na própria máquina"
  só é trivial se o artefato publicado for exatamente o mesmo usado no
  modo hospedado.** Multi-tenancy exigiria ou manter duas formas de
  rodar a Bailey (isolada vs. multi-tenant) ou forçar todo cliente
  self-hosted a rodar a imagem multi-tenant mesmo sozinho — nenhuma das
  duas é mais simples do que manter uma única forma de rodar.
- **Isolamento forte por padrão** (banco separado por cliente) é bom
  default para LGPD — multi-tenancy exigiria provar isolamento de dados
  *dentro* da aplicação (row-level security, testes de vazamento entre
  tenants), carga de verificação que N instâncias não têm.
- **5 agentes não justificam o investimento de multi-tenancy.** O custo
  de operar N instâncias com automação (painel + orquestrador) é menor,
  hoje, do que o custo de construir e validar isolamento multi-tenant
  dentro da Bailey. Se o número de agentes crescer para a casa das
  centenas e a operação de N instâncias se tornar o gargalo real, essa
  decisão pode ser revisitada — mas como um marco novo, deliberado, não
  como consequência não planejada desta escolha.

## Consequências

- O painel (fora deste repositório) é responsável por: gerar a
  configuração de cada agente, provisionar banco, subir o container,
  gerar a API key inicial, expor cada agente por um host/caminho
  próprio (reverse proxy/ingress) e monitorar a saúde de cada instância.
  Nenhuma dessas responsabilidades entra no código da Bailey.
- Mudar a configuração de um agente já criado (persona, ferramentas,
  horário — tudo que não é KB) continua exigindo reiniciar **aquele**
  container. Como as instâncias são isoladas, isso não afeta os demais
  clientes — o painel só precisa reescrever o arquivo de config daquele
  agente e recriar o container dele.
- Ver `IMPLEMENTATION_CHECKLIST.md`, seção "M6 — Provisionamento
  automatizado (SaaS de agentes)" para os ajustes concretos que a
  Bailey precisa para esse modelo funcionar bem (nenhum deles é
  multi-tenancy).
