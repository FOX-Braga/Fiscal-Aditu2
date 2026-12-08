import { describe, expect, it } from 'vitest';
import {
  auditRunSchema,
  companySchema,
  discrepancySchema,
  historyEntrySchema,
  integrationSchema,
  recoveryJobSchema,
} from '../../domain/schemas';
import { isValidCnpj } from '../../lib/cnpj';
import { buildDemoState, DEMO_COMPETENCE } from './seed';

const state = buildDemoState();
const companyA = state.companies.find((c) => c.name.startsWith('Empresa Demonstrativa A'));
const auditA = state.audits.find((a) => a.companyId === companyA?.id && a.competence === DEMO_COMPETENCE);

describe('massa de demonstração: integridade', () => {
  it('passa em todos os schemas de contrato', () => {
    state.companies.forEach((c) => companySchema.parse(c));
    state.audits.forEach((a) => auditRunSchema.parse(a));
    state.discrepancies.forEach((d) => discrepancySchema.parse(d));
    state.recoveries.forEach((r) => recoveryJobSchema.parse(r));
    state.integrations.forEach((i) => integrationSchema.parse(i));
    state.history.forEach((h) => historyEntrySchema.parse(h));
  });

  it('é determinística: duas gerações produzem exatamente os mesmos dados', () => {
    expect(buildDemoState()).toEqual(buildDemoState());
  });

  it('usa CNPJs válidos e claramente fictícios (prefixo DEMO)', () => {
    for (const company of state.companies) {
      expect(isValidCnpj(company.cnpj)).toBe(true);
      expect(company.cnpj.startsWith('DEMO')).toBe(true);
      expect(company.name).toMatch(/Demonstrativa/);
    }
  });

  it('não repete chave de acesso nem identificador', () => {
    const keys = state.discrepancies.map((d) => d.document.accessKey);
    expect(new Set(keys).size).toBe(keys.length);
    const ids = [...state.discrepancies, ...state.recoveries, ...state.history].map((x) => x.id);
    expect(new Set(ids).size).toBe(ids.length);
  });

  it('nunca mistura empresas: divergência, recuperação e auditoria apontam para a mesma empresa', () => {
    for (const d of state.discrepancies) {
      const audit = state.audits.find((a) => a.id === d.auditId);
      expect(audit?.companyId).toBe(d.companyId);
      expect(d.document.providerCnpj).toBe(state.companies.find((c) => c.id === d.companyId)?.cnpj);
      if (d.recoveryJobId) {
        expect(state.recoveries.find((r) => r.id === d.recoveryJobId)?.companyId).toBe(d.companyId);
      }
    }
  });
});

describe('massa de demonstração: cenário obrigatório da Empresa A (CLAUDE.md, seção 18)', () => {
  it('tem 1.250 no nacional, 1.230 no SIEG, 1.225 em comum, 25 ausentes e 5 só no SIEG', () => {
    expect(auditA?.result).toMatchObject({
      referenceCount: 1250,
      destinationCount: 1230,
      matched: 1225,
      missingInDestination: 25,
      onlyInDestination: 5,
    });
  });

  it('dos 25 ausentes: 20 confirmados, 3 aguardando revisão, 2 indisponíveis', () => {
    const jobs = state.recoveries.filter((r) => r.companyId === companyA?.id);
    expect(jobs).toHaveLength(25);
    expect(jobs.filter((j) => j.state === 'CONFIRMADA')).toHaveLength(20);
    expect(jobs.filter((j) => j.state === 'AGUARDANDO_REVISAO')).toHaveLength(3);
    expect(jobs.filter((j) => j.state === 'INDISPONIVEL')).toHaveLength(2);
  });

  it('os 5 exclusivos do SIEG ficam em investigação, sem exclusão', () => {
    const extras = state.discrepancies.filter((d) => d.companyId === companyA?.id && d.kind === 'EXCLUSIVO_DO_SIEG');
    expect(extras).toHaveLength(5);
    expect(extras.every((d) => d.state === 'EM_INVESTIGACAO')).toBe(true);
  });
});

describe('massa de demonstração: regras invioláveis', () => {
  it('as contas fecham em toda auditoria comparada', () => {
    for (const audit of state.audits) {
      if (!audit.result) continue;
      const r = audit.result;
      expect(r.matched + r.missingInDestination).toBe(r.referenceCount);
      const duplicates = state.discrepancies.filter((d) => d.auditId === audit.id && d.kind === 'DUPLICIDADE_NO_SIEG')
        .reduce((total, d) => total + (d.destination?.occurrences ?? 1) - 1, 0);
      expect(r.matched + r.onlyInDestination + duplicates).toBe(r.destinationCount);
    }
  });

  it('fonte incompleta ou indisponível nunca produz resultado de conciliação', () => {
    for (const audit of state.audits) {
      const incomplete = audit.sources.some((s) => s.completeness !== 'COMPLETA');
      if (incomplete) {
        expect(audit.result).toBeUndefined();
        expect(['INCONCLUSIVA', 'BLOQUEADA']).toContain(audit.status);
        expect(state.discrepancies.some((d) => d.auditId === audit.id)).toBe(false);
      }
    }
  });

  it('toda entrega confirmada tem evidência de reconsulta e XML validado', () => {
    for (const job of state.recoveries.filter((r) => r.state === 'CONFIRMADA')) {
      expect(job.delivery?.state).toBe('CONFIRMADA');
      expect(job.delivery?.confirmationEvidence).toMatch(/Reconsulta/);
      expect(job.delivery?.confirmedAt).toBeDefined();
      expect(job.xml?.validations.every((v) => v.passed)).toBe(true);
    }
  });

  it('XML que falhou em alguma validação nunca foi entregue', () => {
    for (const job of state.recoveries) {
      if (job.xml?.validations.some((v) => !v.passed)) expect(job.delivery).toBeUndefined();
    }
  });

  it('valores monetários são texto decimal, nunca number', () => {
    for (const d of state.discrepancies) {
      expect(typeof d.document.amount).toBe('string');
      if (d.destination) expect(typeof d.destination.amount).toBe('string');
    }
  });

  it('todas as integrações estão simuladas e sem escrita habilitada', () => {
    expect(state.integrations.every((i) => i.mode === 'SIMULADA' && !i.writeEnabled)).toBe(true);
  });

  it('cobre os cenários exigidos de demonstração', () => {
    const kinds = new Set(state.discrepancies.map((d) => d.kind));
    expect(kinds).toEqual(new Set(['AUSENTE_NO_SIEG', 'EXCLUSIVO_DO_SIEG', 'VALOR_DIVERGENTE', 'SITUACAO_DIVERGENTE', 'DUPLICIDADE_NO_SIEG']));
    expect(state.discrepancies.some((d) => d.document.situation === 'CANCELADA')).toBe(true);
    expect(state.recoveries.some((r) => r.state === 'QUARENTENA')).toBe(true);
    expect(state.recoveries.some((r) => r.delivery?.note?.includes('sem resposta'))).toBe(true);
    expect(state.companies.some((c) => c.certificate.status === 'EXPIRADO')).toBe(true);
    expect(state.audits.some((a) => a.sources.some((s) => s.completeness === 'INCOMPLETA'))).toBe(true);
    expect(state.audits.some((a) => a.status === 'INCONCLUSIVA' && a.sources.some((s) => s.completeness === 'INDISPONIVEL'))).toBe(true);
    expect(state.history.some((h) => h.outcome === 'NEGADO' && h.category === 'ACESSO')).toBe(true);
  });
});
