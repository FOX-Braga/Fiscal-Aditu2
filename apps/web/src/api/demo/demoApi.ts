import type { z } from 'zod';
import {
  auditRunSchema,
  companySchema,
  discrepancySchema,
  historyEntrySchema,
  integrationSchema,
  recoveryJobSchema,
  sessionSchema,
  type AuditRun,
  type Company,
  type Discrepancy,
  type RecoveryJob,
} from '../../domain/schemas';
import {
  ForbiddenError,
  NotFoundError,
  UnavailableError,
  type DiscrepancyFilter,
  type FiscalAuditApi,
  type HistoryFilter,
  type RecoveryFilter,
} from '../port';
import { buildDemoState, type DemoState } from './seed';

/*
 * Adaptador de demonstração da porta FiscalAuditApi.
 *
 * Guarda a massa fictícia em memória (recarregar a página restaura o estado
 * inicial). Toda resposta é validada pelos mesmos schemas que validarão a API
 * real, e é devolvida como cópia, para que as telas nunca alterem o estado.
 * Nenhuma chamada de rede é feita.
 */

export interface DemoOptions {
  /** Latência simulada em ms. Os testes usam 0. */
  latencyMs?: number;
  /** Relógio injetável para os testes. */
  now?: () => Date;
}

export interface DemoControls {
  isUnavailable(): boolean;
  setUnavailable(value: boolean): void;
  reset(): void;
}

const OPEN_STATES = new Set<Discrepancy['state']>([
  'ABERTA',
  'EM_RECUPERACAO',
  'AGUARDANDO_REVISAO',
  'EM_INVESTIGACAO',
  'INDISPONIVEL_NAS_FONTES',
]);

function parseAll<T>(schema: z.ZodType<T>, items: readonly unknown[]): T[] {
  return items.map((item) => schema.parse(item));
}

function normalize(text: string): string {
  return text.normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase();
}

export function createDemoApi(options: DemoOptions = {}): FiscalAuditApi & { controls: DemoControls } {
  const latency = options.latencyMs ?? 350;
  const now = options.now ?? (() => new Date());
  let state: DemoState = buildDemoState();
  let unavailable = false;

  async function respond<T>(produce: () => T): Promise<T> {
    if (latency > 0) {
      await new Promise((resolve) => setTimeout(resolve, latency * (0.6 + Math.random() * 0.8)));
    }
    if (unavailable) {
      throw new UnavailableError('A fonte de dados não respondeu (falha simulada no modo demonstração).');
    }
    return structuredClone(produce());
  }

  function recoveriesOf(auditId: string): RecoveryJob[] {
    const ids = new Set(state.discrepancies.filter((d) => d.auditId === auditId).map((d) => d.recoveryJobId));
    return state.recoveries.filter((job) => ids.has(job.id));
  }

  /** Os contadores de recuperação são derivados dos jobs, nunca guardados à parte. */
  function withDerivedCounts(audit: AuditRun): AuditRun {
    if (!audit.result) return audit;
    const jobs = recoveriesOf(audit.id);
    return {
      ...audit,
      result: {
        ...audit.result,
        recovery: {
          confirmed: jobs.filter((j) => j.state === 'CONFIRMADA').length,
          inReview: jobs.filter((j) => j.state === 'AGUARDANDO_REVISAO' || j.state === 'QUARENTENA' || j.state === 'AGUARDANDO_APROVACAO').length,
          unavailable: jobs.filter((j) => j.state === 'INDISPONIVEL').length,
          inProgress: jobs.filter((j) => j.state === 'BUSCANDO' || j.state === 'ENVIANDO').length,
        },
      },
    };
  }

  function withOpenCount(company: Company): Company {
    return {
      ...company,
      openDiscrepancies: state.discrepancies.filter((d) => d.companyId === company.id && OPEN_STATES.has(d.state)).length,
    };
  }

  function findCompany(id: string): Company {
    const company = state.companies.find((c) => c.id === id);
    if (!company) throw new NotFoundError('Empresa não encontrada ou sem permissão de acesso.');
    return company;
  }

  function sortByDateDesc<T>(items: T[], key: (item: T) => string): T[] {
    return [...items].sort((a, b) => key(b).localeCompare(key(a)));
  }

  const api: FiscalAuditApi & { controls: DemoControls } = {
    getSession: () => respond(() => sessionSchema.parse(state.session)),

    listCompanies: () =>
      respond(() => parseAll(companySchema, state.companies.map(withOpenCount)).sort((a, b) => a.name.localeCompare(b.name, 'pt-BR'))),

    getCompany: (id) => respond(() => companySchema.parse(withOpenCount(findCompany(id)))),

    listAudits: (filter = {}) =>
      respond(() => {
        const items = state.audits.filter((a) => !filter.companyId || a.companyId === filter.companyId);
        return sortByDateDesc(parseAll(auditRunSchema, items.map(withDerivedCounts)), (a) => a.startedAt);
      }),

    getAudit: (id) =>
      respond(() => {
        const audit = state.audits.find((a) => a.id === id);
        if (!audit) throw new NotFoundError('Auditoria não encontrada ou sem permissão de acesso.');
        return auditRunSchema.parse(withDerivedCounts(audit));
      }),

    listDiscrepancies: (filter: DiscrepancyFilter = {}) =>
      respond(() => {
        const search = filter.search ? normalize(filter.search.trim()) : '';
        const items = state.discrepancies.filter(
          (d) =>
            (!filter.companyId || d.companyId === filter.companyId) &&
            (!filter.auditId || d.auditId === filter.auditId) &&
            (!filter.kind || d.kind === filter.kind) &&
            (!filter.state || d.state === filter.state) &&
            (!search ||
              d.document.accessKey.includes(search.replace(/\s/g, '')) ||
              d.document.number.includes(search) ||
              normalize(d.document.takerName).includes(search)),
        );
        return parseAll(discrepancySchema, items);
      }),

    getDiscrepancy: (id) =>
      respond(() => {
        const item = state.discrepancies.find((d) => d.id === id);
        if (!item) throw new NotFoundError('Divergência não encontrada ou sem permissão de acesso.');
        return discrepancySchema.parse(item);
      }),

    listRecoveries: (filter: RecoveryFilter = {}) =>
      respond(() => {
        const items = state.recoveries.filter(
          (r) => (!filter.companyId || r.companyId === filter.companyId) && (!filter.state || r.state === filter.state),
        );
        return sortByDateDesc(parseAll(recoveryJobSchema, items), (r) => r.updatedAt);
      }),

    getRecovery: (id) =>
      respond(() => {
        const job = state.recoveries.find((r) => r.id === id);
        if (!job) throw new NotFoundError('Recuperação não encontrada ou sem permissão de acesso.');
        return recoveryJobSchema.parse(job);
      }),

    approveDelivery: (recoveryId) =>
      respond(() => {
        const job = state.recoveries.find((r) => r.id === recoveryId);
        if (!job) throw new NotFoundError('Recuperação não encontrada ou sem permissão de acesso.');
        if (state.session.role !== 'SUPERVISOR' && state.session.role !== 'ADMINISTRADOR') {
          throw new ForbiddenError('Só supervisores aprovam envios ao SIEG.');
        }
        if (job.state !== 'AGUARDANDO_REVISAO' && job.state !== 'AGUARDANDO_APROVACAO') {
          throw new ForbiddenError('Esta recuperação não está aguardando aprovação.');
        }
        if (!job.xml || job.xml.validations.some((v) => !v.passed)) {
          throw new ForbiddenError('O XML não passou em todas as validações. O envio está bloqueado.');
        }

        // Simulação do fluxo obrigatório: aprovar → enviar → reconsultar o SIEG → confirmar.
        const approvedAt = now().toISOString();
        const confirmedAt = new Date(now().getTime() + 1_000).toISOString();
        job.state = 'CONFIRMADA';
        delete job.reviewReason;
        job.delivery = {
          state: 'CONFIRMADA',
          approvedBy: state.session.userName,
          approvedAt,
          sentAt: approvedAt,
          confirmedAt,
          confirmationEvidence: 'Reconsulta ao SIEG (simulada) encontrou a chave com o mesmo valor e a mesma situação.',
        };
        job.updatedAt = confirmedAt;

        const discrepancy = state.discrepancies.find((d) => d.id === job.discrepancyId);
        if (discrepancy) discrepancy.state = 'RESOLVIDA';

        const correlationId = `corr-demo-${recoveryId}`;
        state.history.push(
          {
            id: `hist-approve-${recoveryId}`,
            at: approvedAt,
            actor: state.session.userName,
            actorKind: 'USUARIO',
            category: 'ENTREGA',
            outcome: 'SUCESSO',
            companyId: job.companyId,
            summary: `Envio ao SIEG aprovado para a nota ${discrepancy?.document.number ?? job.accessKey}.`,
            correlationId,
          },
          {
            id: `hist-confirm-${recoveryId}`,
            at: confirmedAt,
            actor: 'Sistema',
            actorKind: 'SISTEMA',
            category: 'ENTREGA',
            outcome: 'SUCESSO',
            companyId: job.companyId,
            summary: `Nota ${discrepancy?.document.number ?? job.accessKey} confirmada no SIEG por reconsulta (simulada).`,
            correlationId,
          },
        );
        return recoveryJobSchema.parse(job);
      }),

    listIntegrations: () => respond(() => parseAll(integrationSchema, state.integrations)),

    listHistory: (filter: HistoryFilter = {}) =>
      respond(() => {
        const items = state.history.filter(
          (h) => (!filter.companyId || h.companyId === filter.companyId) && (!filter.category || h.category === filter.category),
        );
        return sortByDateDesc(parseAll(historyEntrySchema, items), (h) => h.at);
      }),

    controls: {
      isUnavailable: () => unavailable,
      setUnavailable: (value) => {
        unavailable = value;
      },
      reset: () => {
        state = buildDemoState();
        unavailable = false;
      },
    },
  };

  return api;
}

export type DemoApi = ReturnType<typeof createDemoApi>;
