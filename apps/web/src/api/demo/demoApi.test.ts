import { describe, expect, it } from 'vitest';
import { ForbiddenError, NotFoundError, UnavailableError } from '../port';
import { createDemoApi } from './demoApi';

const fixedNow = () => new Date('2026-12-08T13:00:00.000Z');
const newApi = () => createDemoApi({ latencyMs: 0, now: fixedNow });

describe('adaptador de demonstração', () => {
  it('devolve cópias: alterar o retorno não altera o estado', async () => {
    const api = newApi();
    const [first] = await api.listCompanies();
    if (!first) throw new Error('sem empresas');
    first.name = 'alterado';
    const again = await api.getCompany(first.id);
    expect(again.name).not.toBe('alterado');
  });

  it('responde "não encontrado" para empresa inexistente, sem distinguir de falta de permissão', async () => {
    const api = newApi();
    await expect(api.getCompany('emp-de-outro-escritorio')).rejects.toBeInstanceOf(NotFoundError);
    await expect(api.getCompany('emp-de-outro-escritorio')).rejects.toThrow(/sem permissão/);
  });

  it('simula indisponibilidade quando ligada e volta ao normal quando desligada', async () => {
    const api = newApi();
    api.controls.setUnavailable(true);
    await expect(api.listCompanies()).rejects.toBeInstanceOf(UnavailableError);
    api.controls.setUnavailable(false);
    await expect(api.listCompanies()).resolves.toHaveLength(6);
  });

  it('filtra divergências por empresa, tipo, situação e busca', async () => {
    const api = newApi();
    const all = await api.listDiscrepancies();
    const byKind = await api.listDiscrepancies({ kind: 'VALOR_DIVERGENTE' });
    expect(byKind).toHaveLength(3);
    expect(byKind.every((d) => d.kind === 'VALOR_DIVERGENTE')).toBe(true);

    const companyA = 'emp-demo-a';
    const ofA = await api.listDiscrepancies({ companyId: companyA });
    expect(ofA).toHaveLength(30);
    expect(ofA.every((d) => d.companyId === companyA)).toBe(true);

    const target = all[7];
    if (!target) throw new Error('massa insuficiente');
    const byNumber = await api.listDiscrepancies({ search: target.document.number });
    expect(byNumber.map((d) => d.id)).toContain(target.id);
    const byKey = await api.listDiscrepancies({ search: target.document.accessKey.slice(0, 20) });
    expect(byKey.map((d) => d.id)).toEqual([target.id]);
  });

  it('deriva os contadores de recuperação a partir dos jobs', async () => {
    const api = newApi();
    const audit = await api.getAudit('aud-a-202611');
    expect(audit.result?.recovery).toEqual({ confirmed: 20, inReview: 3, unavailable: 2, inProgress: 0 });
  });

  it('aprova envio de XML válido: confirma, resolve a divergência, atualiza contadores e registra histórico', async () => {
    const api = newApi();
    const pending = (await api.listRecoveries({ companyId: 'emp-demo-a', state: 'AGUARDANDO_REVISAO' }))
      .find((job) => job.xml?.validations.every((v) => v.passed));
    if (!pending) throw new Error('sem recuperação aprovável');

    const result = await api.approveDelivery(pending.id);
    expect(result.state).toBe('CONFIRMADA');
    expect(result.delivery?.approvedBy).toMatch(/Ana Ribeiro/);
    expect(result.delivery?.confirmationEvidence).toMatch(/Reconsulta/);

    const discrepancy = await api.getDiscrepancy(pending.discrepancyId);
    expect(discrepancy.state).toBe('RESOLVIDA');

    const audit = await api.getAudit('aud-a-202611');
    expect(audit.result?.recovery.confirmed).toBe(21);
    expect(audit.result?.recovery.inReview).toBe(2);

    const history = await api.listHistory({ category: 'ENTREGA' });
    expect(history.filter((h) => h.correlationId === `corr-demo-${pending.id}`)).toHaveLength(2);
  });

  it('é idempotente: aprovar duas vezes não duplica a entrega', async () => {
    const api = newApi();
    const pending = (await api.listRecoveries({ state: 'AGUARDANDO_REVISAO' })).find((job) => job.xml?.validations.every((v) => v.passed));
    if (!pending) throw new Error('sem recuperação aprovável');
    await api.approveDelivery(pending.id);
    await expect(api.approveDelivery(pending.id)).rejects.toBeInstanceOf(ForbiddenError);
    const history = await api.listHistory();
    expect(history.filter((h) => h.id === `hist-approve-${pending.id}`)).toHaveLength(1);
  });

  it('bloqueia o envio quando o XML falhou em alguma validação', async () => {
    const api = newApi();
    const invalid = (await api.listRecoveries()).filter((job) => job.xml?.validations.some((v) => !v.passed));
    expect(invalid.length).toBeGreaterThanOrEqual(2);
    for (const job of invalid) {
      await expect(api.approveDelivery(job.id)).rejects.toBeInstanceOf(ForbiddenError);
    }
  });

  it('recusa aprovar recuperação inexistente', async () => {
    await expect(newApi().approveDelivery('rec-inexistente')).rejects.toBeInstanceOf(NotFoundError);
  });

  it('restaura o estado inicial', async () => {
    const api = newApi();
    const pending = (await api.listRecoveries({ state: 'AGUARDANDO_REVISAO' })).find((job) => job.xml?.validations.every((v) => v.passed));
    if (!pending) throw new Error('sem recuperação aprovável');
    await api.approveDelivery(pending.id);
    api.controls.reset();
    expect((await api.getRecovery(pending.id)).state).toBe('AGUARDANDO_REVISAO');
  });
});
