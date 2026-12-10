import { z } from 'zod';

/*
 * Contrato de leitura do frontend.
 *
 * Estes schemas descrevem o que a interface espera receber da API própria
 * (/api/v1). Toda resposta passa por eles antes de chegar às telas, venha
 * do adaptador de demonstração ou, no futuro, do backend. Os nomes de estado
 * seguem os agregados da Implementação Rev. 2.0 (AuditRun, Discrepancy,
 * RecoveryJob, Delivery).
 */

/** Valor monetário em texto decimal ("1234.56"). Nunca number: evita erro de ponto flutuante. */
export const decimalString = z.string().regex(/^-?\d+\.\d{2}$/, 'valor decimal com duas casas');
/** Data e hora ISO-8601 com fuso. */
export const isoDateTime = z.iso.datetime({ offset: true });
/** Competência fiscal AAAA-MM. */
export const competence = z.string().regex(/^\d{4}-(0[1-9]|1[0-2])$/, 'competência AAAA-MM');
export const cnpjDigits = z.string().regex(/^[0-9A-Z]{12}\d{2}$/, 'CNPJ sem máscara');

export const dataOrigin = z.enum(['DEMO', 'API']);

export const certificateStatus = z.enum(['VALIDO', 'EXPIRANDO', 'EXPIRADO', 'AUSENTE']);

export const companySchema = z.object({
  id: z.string(),
  name: z.string(),
  cnpj: cnpjDigits,
  municipality: z.string(),
  uf: z.string().length(2),
  monitoring: z.enum(['ATIVO', 'PAUSADO', 'BLOQUEADO']),
  blockedReason: z.string().optional(),
  certificate: z.object({
    status: certificateStatus,
    validUntil: z.iso.date().optional(),
    holder: z.enum(['EMPRESA', 'ESCRITORIO_PROCURACAO']),
  }),
  lastAuditId: z.string().optional(),
  openDiscrepancies: z.number().int().nonnegative(),
});

export const sourceId = z.enum(['ADN', 'SIEG', 'SEFIN', 'SEFAZ', 'PREFEITURA', 'DOMINIO', 'ACERVO']);

export const sourceSnapshotSchema = z.object({
  source: sourceId,
  role: z.enum(['REFERENCIA', 'DESTINO']),
  completeness: z.enum(['COMPLETA', 'INCOMPLETA', 'INDISPONIVEL']),
  documentCount: z.number().int().nonnegative().optional(),
  capturedAt: isoDateTime.optional(),
  note: z.string().optional(),
});

export const auditResultSchema = z.object({
  referenceCount: z.number().int().nonnegative(),
  destinationCount: z.number().int().nonnegative(),
  matched: z.number().int().nonnegative(),
  missingInDestination: z.number().int().nonnegative(),
  onlyInDestination: z.number().int().nonnegative(),
  amountMismatch: z.number().int().nonnegative(),
  statusMismatch: z.number().int().nonnegative(),
  recovery: z.object({
    confirmed: z.number().int().nonnegative(),
    inReview: z.number().int().nonnegative(),
    unavailable: z.number().int().nonnegative(),
    inProgress: z.number().int().nonnegative(),
  }),
});

export const auditStatus = z.enum(['EM_EXECUCAO', 'CONCLUIDA', 'CONCLUIDA_COM_PENDENCIAS', 'INCONCLUSIVA', 'BLOQUEADA']);

export const auditRunSchema = z.object({
  id: z.string(),
  companyId: z.string(),
  competence,
  fiscalModel: z.enum(['NFSE', 'NFE']),
  fiscalRole: z.enum(['PRESTADOR', 'TOMADOR']),
  status: auditStatus,
  statusReason: z.string().optional(),
  startedAt: isoDateTime,
  finishedAt: isoDateTime.optional(),
  sources: z.array(sourceSnapshotSchema),
  /** Ausente quando a auditoria não pôde comparar (fonte incompleta ou bloqueio). */
  result: auditResultSchema.optional(),
});

export const discrepancyKind = z.enum([
  'AUSENTE_NO_SIEG',
  'EXCLUSIVO_DO_SIEG',
  'VALOR_DIVERGENTE',
  'SITUACAO_DIVERGENTE',
  'DUPLICIDADE_NO_SIEG',
]);

export const discrepancyState = z.enum([
  'ABERTA',
  'EM_RECUPERACAO',
  'AGUARDANDO_REVISAO',
  'EM_INVESTIGACAO',
  'INDISPONIVEL_NAS_FONTES',
  'RESOLVIDA',
]);

export const fiscalSituation = z.enum(['NORMAL', 'CANCELADA', 'SUBSTITUIDA']);

export const fiscalDocumentSchema = z.object({
  accessKey: z.string().regex(/^[0-9A-Z]{50}$/, 'chave NFS-e de 50 posições (dígitos ou letras maiúsculas)'),
  number: z.string(),
  issuedAt: isoDateTime,
  providerCnpj: cnpjDigits,
  providerName: z.string(),
  takerName: z.string(),
  municipality: z.string(),
  amount: decimalString,
  situation: fiscalSituation,
});

export const discrepancySchema = z.object({
  id: z.string(),
  auditId: z.string(),
  companyId: z.string(),
  kind: discrepancyKind,
  state: discrepancyState,
  detectedAt: isoDateTime,
  document: fiscalDocumentSchema,
  /** Como o documento aparece no SIEG, quando aparece. */
  destination: z
    .object({
      amount: decimalString,
      situation: fiscalSituation,
      occurrences: z.number().int().positive(),
    })
    .optional(),
  recoveryJobId: z.string().optional(),
  note: z.string().optional(),
});

export const recoveryAttemptSchema = z.object({
  order: z.number().int().positive(),
  source: sourceId,
  at: isoDateTime,
  outcome: z.enum(['ENCONTRADO', 'NAO_ENCONTRADO', 'ERRO', 'XML_INVALIDO']),
  detail: z.string(),
});

export const xmlValidationSchema = z.object({
  check: z.enum(['PARSER_SEGURO', 'XSD', 'IDENTIDADE', 'EMPRESA', 'ASSINATURA', 'DUPLICIDADE']),
  passed: z.boolean(),
  detail: z.string(),
});

export const deliverySchema = z.object({
  state: z.enum([
    'AGUARDANDO_APROVACAO',
    'APROVADA',
    'ENVIADA',
    'TIMEOUT_EM_VERIFICACAO',
    'CONFIRMADA',
    'REJEITADA_PELO_DESTINO',
  ]),
  approvedBy: z.string().optional(),
  approvedAt: isoDateTime.optional(),
  sentAt: isoDateTime.optional(),
  confirmedAt: isoDateTime.optional(),
  confirmationEvidence: z.string().optional(),
  note: z.string().optional(),
});

export const recoveryState = z.enum([
  'BUSCANDO',
  'AGUARDANDO_APROVACAO',
  'ENVIANDO',
  'CONFIRMADA',
  'AGUARDANDO_REVISAO',
  'QUARENTENA',
  'INDISPONIVEL',
]);

export const recoveryJobSchema = z.object({
  id: z.string(),
  discrepancyId: z.string(),
  companyId: z.string(),
  accessKey: z.string(),
  state: recoveryState,
  reviewReason: z.string().optional(),
  attempts: z.array(recoveryAttemptSchema),
  xml: z
    .object({
      source: sourceId,
      sha256: z.string().regex(/^[0-9a-f]{64}$/),
      sizeBytes: z.number().int().positive(),
      storedAt: isoDateTime,
      validations: z.array(xmlValidationSchema),
    })
    .optional(),
  delivery: deliverySchema.optional(),
  updatedAt: isoDateTime,
});

export const integrationSchema = z.object({
  id: sourceId,
  name: z.string(),
  purpose: z.string(),
  mode: z.enum(['SIMULADA', 'SANDBOX', 'PRODUCAO']),
  documentation: z.enum(['NAO_LIDA', 'PARCIAL', 'CONFIRMADA']),
  authenticatedTest: z.enum(['PENDENTE', 'APROVADO', 'FALHOU']),
  writeEnabled: z.boolean(),
  health: z.enum(['OPERACIONAL', 'DEGRADADA', 'INDISPONIVEL', 'DESLIGADA']),
  healthDetail: z.string(),
  checkedAt: isoDateTime,
  pendingFromVendor: z.array(z.string()),
});

export const historyEntrySchema = z.object({
  id: z.string(),
  at: isoDateTime,
  actor: z.string(),
  actorKind: z.enum(['SISTEMA', 'USUARIO']),
  category: z.enum(['AUDITORIA', 'RECUPERACAO', 'ENTREGA', 'ACESSO', 'INTEGRACAO', 'CERTIFICADO']),
  outcome: z.enum(['SUCESSO', 'ALERTA', 'FALHA', 'NEGADO']),
  companyId: z.string().optional(),
  summary: z.string(),
  correlationId: z.string(),
});

export const sessionSchema = z.object({
  userName: z.string(),
  role: z.enum(['OPERADOR', 'SUPERVISOR', 'ADMINISTRADOR', 'AUDITOR']),
  officeName: z.string(),
  origin: dataOrigin,
});

export type Company = z.infer<typeof companySchema>;
export type CertificateStatus = z.infer<typeof certificateStatus>;
export type SourceId = z.infer<typeof sourceId>;
export type SourceSnapshot = z.infer<typeof sourceSnapshotSchema>;
export type AuditResult = z.infer<typeof auditResultSchema>;
export type AuditStatus = z.infer<typeof auditStatus>;
export type AuditRun = z.infer<typeof auditRunSchema>;
export type DiscrepancyKind = z.infer<typeof discrepancyKind>;
export type DiscrepancyState = z.infer<typeof discrepancyState>;
export type FiscalSituation = z.infer<typeof fiscalSituation>;
export type FiscalDocument = z.infer<typeof fiscalDocumentSchema>;
export type Discrepancy = z.infer<typeof discrepancySchema>;
export type RecoveryAttempt = z.infer<typeof recoveryAttemptSchema>;
export type RecoveryState = z.infer<typeof recoveryState>;
export type RecoveryJob = z.infer<typeof recoveryJobSchema>;
export type Delivery = z.infer<typeof deliverySchema>;
export type Integration = z.infer<typeof integrationSchema>;
export type HistoryEntry = z.infer<typeof historyEntrySchema>;
export type Session = z.infer<typeof sessionSchema>;
