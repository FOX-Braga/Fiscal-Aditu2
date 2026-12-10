import { z } from 'zod';

/*
 * Contrato do painel autenticado (/api/v1/access): esquemas, chamadas e rótulos.
 * Toda resposta passa por zod; um campo inesperado vira erro visível, nunca número inventado.
 */

export const base = '/api/v1/access';

export const company = z.object({ id: z.uuid(), name: z.string(), cnpj: z.string() });
export type Company = z.infer<typeof company>;

export const sessionSchema = z.object({
  id: z.uuid(), active: z.boolean(), administrator: z.boolean(), userName: z.string().optional(),
  csrfHeader: z.string(), csrfParameter: z.string(), csrfToken: z.string(),
});
export type Session = z.infer<typeof sessionSchema>;

/** Cadastros do escritório (somente administradores): usuários, empresas e vínculos. */
export const directorySchema = z.object({
  users: z.array(z.object({ id: z.uuid(), name: z.string(), administrator: z.boolean() })),
  companies: z.array(company),
  grants: z.array(z.object({ userId: z.uuid(), companyId: z.uuid() })),
});
export type Directory = z.infer<typeof directorySchema>;

export const certificateSchema =z.object({ subject: z.string(), thumbprint: z.string(), expiresAt: z.string() });
export const officeCertificatesSchema = z.object({
  configured: z.boolean(), pj: certificateSchema.nullable(), pf: certificateSchema.nullable(),
});

export const auditStatus = {
  EM_EXECUCAO: 'Auditoria em execução', CONCLUIDA: 'Concluída',
  CONCLUIDA_COM_AVISOS: 'Concluída com avisos', INCONCLUSIVA: 'Inconclusiva',
  FALHOU: 'A execução falhou. Confira o certificado e o acesso às fontes.',
  TEMPO_ESGOTADO: 'A execução excedeu o tempo limite.',
};
export type AuditStatus = keyof typeof auditStatus;
/** Rótulo curto para tabelas. */
export const auditStatusShort: Record<AuditStatus, string> = {
  EM_EXECUCAO: 'Em execução', CONCLUIDA: 'Concluída', CONCLUIDA_COM_AVISOS: 'Concluída com avisos',
  INCONCLUSIVA: 'Inconclusiva', FALHOU: 'Falhou', TEMPO_ESGOTADO: 'Tempo esgotado',
};

const decimal = z.string().regex(/^-?\d+(\.\d+)?$/);

export const runSchema = z.object({
  id: z.uuid(), month: z.string(), status: z.enum(Object.keys(auditStatus) as AuditStatus[]),
  summary: z.object({
    adn: z.number().int(), sieg: z.number().int(), matched: z.number().int(), differences: z.number().int(),
    missing: z.number().int(), divergent: z.number().int(), onlySieg: z.number().int(),
    adnValue: decimal.nullable().optional(), siegValue: decimal.nullable().optional(),
  }).nullable(),
  startedAt: z.string(), finishedAt: z.string().nullable(), message: z.string().nullable(),
  papel: z.enum(['EMITIDAS', 'RECEBIDAS']).nullable().optional(),
  base: z.enum(['COMPETENCIA', 'EMISSAO']).nullable().optional(),
});
export type AuditRun = z.infer<typeof runSchema>;
export const auditStateSchema = z.object({ available: z.boolean(), reason: z.string().nullable(), run: runSchema.nullable() });

/** Visão geral da carteira em uma chamada: última execução de cada empresa e as execuções mais recentes. */
export const overviewSchema = z.object({
  companies: z.array(company.extend({ latest: runSchema.nullable(), audits: z.number().int() })),
  recent: z.array(z.object({ companyId: z.uuid(), run: runSchema })),
});
export type Overview = z.infer<typeof overviewSchema>;
export type OverviewCompany = Overview['companies'][number];

/** Tom semântico de cada situação de execução (mesmas cores em todas as telas). */
export const auditTone: Record<AuditStatus, 'matched' | 'missing' | 'review' | 'brand' | 'neutral'> = {
  EM_EXECUCAO: 'brand', CONCLUIDA: 'matched', CONCLUIDA_COM_AVISOS: 'review', INCONCLUSIVA: 'review',
  FALHOU: 'missing', TEMPO_ESGOTADO: 'missing',
};

/** Pendências da execução: notas que faltam no SIEG, divergentes ou só no SIEG. */
export const pendingOf = (run: AuditRun | null | undefined) =>
  run?.summary ? run.summary.missing + run.summary.divergent + run.summary.onlySieg : 0;

/** Busca por nome (sem acento, sem caixa) ou pelos dígitos do CNPJ, com ou sem máscara. */
export function matchesCompany(item: Pick<Company, 'name' | 'cnpj'>, term: string): boolean {
  const query = fold(term.trim());
  if (!query) return true;
  const digits = term.replace(/[^0-9A-Za-z]/g, '').toUpperCase();
  return fold(item.name).includes(query) || (digits.length >= 2 && /\d/.test(digits) && item.cnpj.includes(digits));
}
const fold = (value: string) => value.normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase();

/** "há 5 min", "há 3 h", "ontem", "há 4 dias" — para listas de atividade recente. */
export function timeAgo(iso: string, now: number): string {
  const minutes = Math.max(0, Math.round((now - new Date(iso).getTime()) / 60_000));
  if (minutes < 1) return 'agora';
  if (minutes < 60) return `há ${minutes} min`;
  const hours = Math.round(minutes / 60);
  if (hours < 24) return `há ${hours} h`;
  const days = Math.round(hours / 24);
  return days === 1 ? 'ontem' : `há ${days} dias`;
}

export const noteSituation = {
  CONFERE: 'Confere', FALTA_NO_SIEG: 'Falta no SIEG', CANCELADA_FORA_DO_SIEG: 'Cancelada (fora do SIEG)',
  DIVERGENTE: 'Valores divergentes', SO_NO_SIEG: 'Só no SIEG',
} as const;
export type NoteSituation = keyof typeof noteSituation;

export const noteSchema = z.object({
  chave: z.string(), numero: z.string().nullable(), emissao: z.string(), valorServico: z.string().nullable(),
  valorLiquido: z.string().nullable(), tomador: z.string().nullable(), prestador: z.string().nullable().optional(), canceladaNoAdn: z.boolean(),
  situacao: z.enum(Object.keys(noteSituation) as NoteSituation[]), detalhes: z.array(z.string()),
  confirmacaoPorChave: z.string().nullable(),
});
export type Note = z.infer<typeof noteSchema>;

const sourceTotals = z.object({
  quantidade: z.number().int(), valorServico: decimal, valorLiquido: decimal.optional(),
  quantidadeValidas: z.number().int().optional(), valorServicoValidas: decimal.optional(),
  quantidadeCanceladas: z.number().int().optional(), valorServicoCanceladas: decimal.optional(),
});
export const totalsSchema = z.object({
  ambienteNacional: sourceTotals, sieg: sourceTotals, espelhosMunicipais: sourceTotals.partial().optional(),
});
export type Totals = z.infer<typeof totalsSchema>;

export const sourceSchema = z.object({ completo: z.boolean(), motivoIncompleto: z.string().nullable() }).loose();
const nationalMoney = z.object(Object.fromEntries(['vServ', 'vTotalRet', 'descontos', 'vLiq'].map((k) => [k, decimal])) as Record<'vServ' | 'vTotalRet' | 'descontos' | 'vLiq', typeof decimal>);
export const nationalReportSchema = z.object({
  resumo: z.object({
    quantidade: z.number().int(), quantidadeValidas: z.number().int(), quantidadeCanceladas: z.number().int(),
    totais: nationalMoney,
    retencoes: z.record(z.string(), decimal), impostos: z.record(z.string(), decimal),
  }),
});
export type NationalReport = z.infer<typeof nationalReportSchema>;

export const detailSchema = z.object({
  execucao: runSchema,
  ambienteNacional: sourceSchema.optional(), sieg: sourceSchema.optional(),
  totais: totalsSchema.optional(),
  resultado: z.object({ status: z.string().optional(), motivosInconclusiva: z.array(z.string()).optional() }).optional(),
  avisos: z.array(z.string()).optional(), notas: z.array(noteSchema).optional(),
  relatorioNacional: nationalReportSchema.optional(),
});
export type AuditDetail = z.infer<typeof detailSchema>;

export class AccessError extends Error {
  constructor(readonly status: number) {
    super(status === 403 ? 'Este usuário não tem acesso. Consulte o administrador.'
      : status === 404 ? 'Registro não encontrado.'
      : status === 409 ? 'Já existe um cadastro com esse identificador ou a operação é protegida.'
      : status === 400 ? 'Revise os dados informados.'
      : status === 401 ? 'Sua sessão expirou. Entre novamente.'
      : 'Não foi possível concluir a operação.');
  }
}

export async function request(path: string, init?: RequestInit) {
  const response = await fetch(base + path, init);
  if (!response.ok) throw new AccessError(response.status);
  return response;
}

export async function read<T>(path: string, schema: z.ZodType<T>) {
  return schema.parse(await (await request(path)).json());
}

export const auditPath = (companyId: string, run: string) => `/companies/${companyId}/audits/${run}`;
export const pdfHref = (companyId: string, run: string) => `${base}${auditPath(companyId, run)}/relatorio.pdf`;

/** Relatório de NFSe no formato do Portal Nacional, montado com os XMLs do ADN da execução. */
export const nationalReportHref = (companyId: string, run: string) => `${base}${auditPath(companyId, run)}/relatorio-nacional.pdf`;

/** Execuções antigas não têm escopo gravado: eram emitidas por data de emissão. */
export const scopeLabel = (run: Pick<AuditRun, 'papel' | 'base'>) =>
  `${run.papel === 'RECEBIDAS' ? 'Recebidas' : 'Emitidas'} · por ${run.base === 'COMPETENCIA' ? 'competência' : 'data de emissão'}`;
/** Só execuções com escopo gravado têm os dados do relatório nacional. */
export const hasNationalReport = (run: Pick<AuditRun, 'papel'>) => run.papel !== null && run.papel !== undefined;

export const fieldClass = 'w-full rounded-md border border-rule bg-surface px-3 py-2 text-sm';
export const monthLabel = (month: string) => month.split('-').reverse().join('/');
export const dateTime = (iso: string | null) => iso
  ? new Date(iso).toLocaleString('pt-BR', { timeZone: 'America/Sao_Paulo', dateStyle: 'short', timeStyle: 'short' }) : '—';
export const dateLabel = (iso: string) => /^\d{4}-\d{2}-\d{2}/.test(iso) ? iso.slice(0, 10).split('-').reverse().join('/') : iso;

/**
 * Formata valor decimal recebido como texto. A conversão para número só acontece na exibição,
 * depois de a soma ter sido feita no servidor em BigDecimal.
 */
export const money = (value: string | null | undefined) => value === null || value === undefined ? '—'
  : Number(value).toLocaleString('pt-BR', { style: 'currency', currency: 'BRL' });

/** Diferença exata entre dois decimais em texto (centavos inteiros), sem erro de ponto flutuante. */
export function subtractDecimal(a: string, b: string): string {
  const scale = Math.max(fraction(a), fraction(b), 2);
  const diff = toUnits(a, scale) - toUnits(b, scale);
  const negative = diff < 0n;
  const digits = (negative ? -diff : diff).toString().padStart(scale + 1, '0');
  return `${negative ? '-' : ''}${digits.slice(0, -scale)}.${digits.slice(-scale)}`;
}
const fraction = (v: string) => v.includes('.') ? (v.split('.')[1] ?? '').length : 0;
function toUnits(v: string, scale: number): bigint {
  const negative = v.startsWith('-');
  const [int = '0', frac = ''] = v.replace('-', '').split('.');
  const units = BigInt(int + frac.padEnd(scale, '0'));
  return negative ? -units : units;
}

export const taxId = (value: string | null) => !value ? '—'
  : value.length === 14 ? value.replace(/^(\d{2})(\d{3})(\d{3})(\d{4})(\d{2})$/, '$1.$2.$3/$4-$5')
  : value.length === 11 ? value.replace(/^(\d{3})(\d{3})(\d{3})(\d{2})$/, '$1.$2.$3-$4') : value;

/** Categorias do gráfico: o que está certo, o que precisa de análise e o que falta no SIEG. */
export interface Breakdown { ok: number; review: number; missing: number; cancelled: number }

export function breakdownFromNotes(notes: Note[]): Breakdown {
  const count = (s: NoteSituation) => notes.filter((n) => n.situacao === s).length;
  return { ok: count('CONFERE'), review: count('DIVERGENTE') + count('SO_NO_SIEG'),
    missing: count('FALTA_NO_SIEG'), cancelled: count('CANCELADA_FORA_DO_SIEG') };
}

export function breakdownFromRun(run: AuditRun): Breakdown | null {
  const s = run.summary;
  // "matched" conta as notas presentes nas duas fontes, inclusive as com valor divergente.
  return s ? { ok: Math.max(0, s.matched - s.divergent), review: s.divergent + s.onlySieg, missing: s.missing, cancelled: 0 } : null;
}
