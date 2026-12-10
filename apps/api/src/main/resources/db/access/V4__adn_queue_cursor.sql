-- Leitura incremental da fila de distribuição do ADN por empresa (ADR-016).
-- O cursor só avança na mesma transação que grava os documentos lidos até ele.

CREATE TABLE fiscal_access.adn_queue_cursor (
    company_id uuid PRIMARY KEY REFERENCES fiscal_access.company (id) ON DELETE CASCADE,
    -- Maior NSU cujos documentos já estão gravados em adn_document; a próxima leitura parte daqui (exclusive).
    last_nsu bigint NOT NULL CHECK (last_nsu >= 0),
    updated_at timestamptz NOT NULL
);

-- NFS-e e eventos de cancelamento distribuídos na fila da empresa. O XML original é guardado sem alteração
-- (GZip), com o SHA-256 do XML descompactado. Os demais eventos da fila não são guardados.
CREATE TABLE fiscal_access.adn_document (
    company_id uuid NOT NULL REFERENCES fiscal_access.company (id) ON DELETE CASCADE,
    nsu bigint NOT NULL CHECK (nsu > 0),
    category varchar(12) NOT NULL CHECK (category IN ('NFSE', 'CANCELAMENTO')),
    access_key varchar(60),
    document_type varchar(40) NOT NULL,
    event_type varchar(120),
    generated_at varchar(40),
    -- false: o XML não pôde ser lido; é lido de novo a cada auditoria e mantém a auditoria inconclusiva.
    readable boolean NOT NULL,
    read_error varchar(500),
    provider varchar(20),
    taker varchar(40),
    competence date,
    issued_at timestamptz,
    xml_gzip bytea,
    xml_sha256 char(64) CHECK (xml_sha256 ~ '^[0-9a-f]{64}$'),
    stored_at timestamptz NOT NULL,
    PRIMARY KEY (company_id, nsu),
    CONSTRAINT adn_document_readable_nfse CHECK (
        category <> 'NFSE' OR NOT readable
        OR (xml_gzip IS NOT NULL AND xml_sha256 IS NOT NULL AND issued_at IS NOT NULL AND provider IS NOT NULL
            AND access_key IS NOT NULL)),
    CONSTRAINT adn_document_cancel_key CHECK (category <> 'CANCELAMENTO' OR (access_key IS NOT NULL AND readable)),
    CONSTRAINT adn_document_xml_hash CHECK ((xml_gzip IS NULL) = (xml_sha256 IS NULL))
);

CREATE INDEX adn_document_competence ON fiscal_access.adn_document (company_id, competence) WHERE category = 'NFSE';
CREATE INDEX adn_document_issued ON fiscal_access.adn_document (company_id, issued_at) WHERE category = 'NFSE';
CREATE INDEX adn_document_key ON fiscal_access.adn_document (company_id, access_key);
CREATE INDEX adn_document_unreadable ON fiscal_access.adn_document (company_id) WHERE NOT readable;
