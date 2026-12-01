-- Tabela que o db-scheduler (JobScheduler - ARCHITECTURE.md secao 7)
-- espera. DDL oficial, copiado verbatim de
-- db-scheduler/src/test/resources/postgresql_tables.sql no repositorio
-- upstream (kagkarlsson/db-scheduler, versao 17.0.0) - nomes/tipos de
-- coluna nao podem ser inventados aqui, a biblioteca monta SQL
-- assumindo exatamente este schema.

create table scheduled_tasks (
  task_name text not null,
  task_instance text not null,
  task_data bytea,
  execution_time timestamp with time zone not null,
  picked BOOLEAN not null,
  picked_by text,
  last_success timestamp with time zone,
  last_failure timestamp with time zone,
  consecutive_failures INT,
  last_heartbeat timestamp with time zone,
  version BIGINT not null,
  priority SMALLINT,
  PRIMARY KEY (task_name, task_instance)
);

CREATE INDEX execution_time_idx ON scheduled_tasks (execution_time);
CREATE INDEX last_heartbeat_idx ON scheduled_tasks (last_heartbeat);
CREATE INDEX priority_execution_time_idx on scheduled_tasks (priority desc, execution_time asc);
