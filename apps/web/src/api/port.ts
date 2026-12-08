import type {
  AuditRun,
  Company,
  Discrepancy,
  DiscrepancyKind,
  DiscrepancyState,
  HistoryEntry,
  Integration,
  RecoveryJob,
  RecoveryState,
  Session,
} from '../domain/schemas';

/*
 * Porta de dados do frontend (arquitetura hexagonal).
 *
 * As telas dependem só desta interface. Hoje existe um adaptador de
 * demonstração (dados fictícios em memória). Quando o backend expuser
 * /api/v1, um adaptador HTTP implementa a mesma interface e nenhuma tela muda.
 */

export interface DiscrepancyFilter {
  companyId?: string | undefined;
  auditId?: string | undefined;
  kind?: DiscrepancyKind | undefined;
  state?: DiscrepancyState | undefined;
  /** Trecho da chave de acesso, do número da nota ou do nome do tomador. */
  search?: string | undefined;
}

export interface RecoveryFilter {
  companyId?: string | undefined;
  state?: RecoveryState | undefined;
}

export interface HistoryFilter {
  companyId?: string | undefined;
  category?: HistoryEntry['category'] | undefined;
}

export interface FiscalAuditApi {
  getSession(): Promise<Session>;
  listCompanies(): Promise<Company[]>;
  getCompany(id: string): Promise<Company>;
  listAudits(filter?: { companyId?: string | undefined }): Promise<AuditRun[]>;
  getAudit(id: string): Promise<AuditRun>;
  listDiscrepancies(filter?: DiscrepancyFilter): Promise<Discrepancy[]>;
  getDiscrepancy(id: string): Promise<Discrepancy>;
  listRecoveries(filter?: RecoveryFilter): Promise<RecoveryJob[]>;
  getRecovery(id: string): Promise<RecoveryJob>;
  /** Supervisor aprova o envio de um XML já validado. A confirmação vem da reconsulta ao SIEG. */
  approveDelivery(recoveryId: string): Promise<RecoveryJob>;
  listIntegrations(): Promise<Integration[]>;
  listHistory(filter?: HistoryFilter): Promise<HistoryEntry[]>;
}

/** O recurso não existe ou o usuário não tem acesso. As duas situações têm a mesma resposta, para não revelar dados de outra empresa. */
export class NotFoundError extends Error {
  override readonly name = 'NotFoundError';
}

/** A ação é proibida para o perfil ou o estado atual. */
export class ForbiddenError extends Error {
  override readonly name = 'ForbiddenError';
}

/** A fonte de dados não respondeu. A tela deve oferecer nova tentativa. */
export class UnavailableError extends Error {
  override readonly name = 'UnavailableError';
}
