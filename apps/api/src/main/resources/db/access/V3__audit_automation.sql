-- Auditoria automática da carteira: agenda única do escritório, lotes executados e resultado por empresa.

CREATE TABLE fiscal_access.audit_schedule (
    id smallint PRIMARY KEY DEFAULT 1 CHECK (id = 1),
    enabled boolean NOT NULL,
    interval_days smallint NOT NULL CHECK (interval_days BETWEEN 1 AND 90),
    run_time time NOT NULL,
    -- 1 = mês anterior ao da execução (competência fechada); 0 = mês da execução.
    month_offset smallint NOT NULL CHECK (month_offset IN (0, 1)),
    papel varchar(10) NOT NULL CHECK (papel IN ('EMITIDAS', 'RECEBIDAS', 'AMBAS')),
    base varchar(12) NOT NULL CHECK (base IN ('COMPETENCIA', 'EMISSAO')),
    next_run_at timestamptz,
    updated_by uuid NOT NULL,
    updated_at timestamptz NOT NULL,
    CONSTRAINT audit_schedule_next_when_enabled CHECK (NOT enabled OR next_run_at IS NOT NULL)
);

CREATE TABLE fiscal_access.audit_batch (
    id uuid PRIMARY KEY,
    origin varchar(10) NOT NULL CHECK (origin IN ('AGENDADA', 'MANUAL')),
    month char(7) NOT NULL CHECK (month ~ '^[0-9]{4}-(0[1-9]|1[0-2])$'),
    papel varchar(10) NOT NULL CHECK (papel IN ('EMITIDAS', 'RECEBIDAS', 'AMBAS')),
    base varchar(12) NOT NULL CHECK (base IN ('COMPETENCIA', 'EMISSAO')),
    status varchar(12) NOT NULL CHECK (status IN ('EM_EXECUCAO', 'CONCLUIDA', 'CANCELADA', 'INTERROMPIDA')),
    requested_by uuid,
    started_at timestamptz NOT NULL,
    finished_at timestamptz,
    CONSTRAINT audit_batch_finished CHECK ((status = 'EM_EXECUCAO') = (finished_at IS NULL))
);

-- No máximo um lote em execução: duas disparadas simultâneas não duplicam auditorias.
CREATE UNIQUE INDEX audit_batch_single_running ON fiscal_access.audit_batch ((true)) WHERE status = 'EM_EXECUCAO';
CREATE INDEX audit_batch_started_idx ON fiscal_access.audit_batch (started_at DESC);

CREATE TABLE fiscal_access.audit_batch_item (
    batch_id uuid NOT NULL REFERENCES fiscal_access.audit_batch(id) ON DELETE CASCADE,
    company_id uuid NOT NULL REFERENCES fiscal_access.company(id) ON DELETE CASCADE,
    papel varchar(10) NOT NULL CHECK (papel IN ('EMITIDAS', 'RECEBIDAS')),
    seq integer NOT NULL,
    status varchar(24) NOT NULL CHECK (status IN ('PENDENTE', 'EM_EXECUCAO', 'CONCLUIDA', 'CONCLUIDA_COM_AVISOS',
        'INCONCLUSIVA', 'FALHOU', 'TEMPO_ESGOTADO', 'IGNORADA', 'CANCELADA')),
    run_id uuid,
    missing integer CHECK (missing >= 0),
    divergent integer CHECK (divergent >= 0),
    only_sieg integer CHECK (only_sieg >= 0),
    message varchar(500),
    finished_at timestamptz,
    PRIMARY KEY (batch_id, company_id, papel)
);

CREATE INDEX audit_batch_item_company_idx ON fiscal_access.audit_batch_item (company_id);
