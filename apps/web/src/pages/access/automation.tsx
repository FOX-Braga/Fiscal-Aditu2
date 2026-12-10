import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { Link } from 'react-router';
import { z } from 'zod';
import { IconChevronRight, IconSchedule } from '../../components/icons';
import { Button, EmptyState, Panel, Section, StatusTag, Td, Th, cx } from '../../components/ui';
import { formatCnpj } from '../../lib/cnpj';
import { RetryPanel, SkeletonPanel } from './fiscal';
import { AccessError, auditStatusShort, dateTime, fieldClass, monthLabel, read, request, type AuditStatus, type Session } from './shared';

/*
 * Auditoria automática da carteira (somente administradores). O servidor audita todas as empresas no intervalo
 * escolhido, uma por vez e somente leitura, e guarda o resultado de cada uma. O gestor vê aqui e no Painel quais
 * empresas ficaram com notas que não batem.
 */

const scheduleSchema = z.object({
  enabled: z.boolean(), intervalDays: z.number(), runTime: z.string(), monthOffset: z.number(),
  papel: z.enum(['EMITIDAS', 'RECEBIDAS', 'AMBAS']), base: z.enum(['COMPETENCIA', 'EMISSAO']),
  nextRunAt: z.string().nullable(), updatedAt: z.string().nullable(),
});
const batchSchema = z.object({
  id: z.uuid(), origin: z.enum(['AGENDADA', 'MANUAL']), month: z.string(), papel: z.string(), base: z.string(),
  status: z.enum(['EM_EXECUCAO', 'CONCLUIDA', 'CANCELADA', 'INTERROMPIDA']), startedAt: z.string(), finishedAt: z.string().nullable(),
  total: z.number(), done: z.number(), mismatched: z.number(), unresolved: z.number(), skipped: z.number(),
});
const itemSchema = z.object({
  companyId: z.uuid(), companyName: z.string(), cnpj: z.string(), papel: z.enum(['EMITIDAS', 'RECEBIDAS']), status: z.string(),
  runId: z.uuid().nullable(), missing: z.number().nullable(), divergent: z.number().nullable(), onlySieg: z.number().nullable(),
  message: z.string().nullable(), finishedAt: z.string().nullable(),
});
export const automationSchema = z.object({
  configured: z.boolean(), schedule: scheduleSchema, running: batchSchema.nullable(), current: itemSchema.nullable(),
  cancelRequested: z.boolean(), latest: batchSchema.nullable(), attention: z.array(itemSchema), batches: z.array(batchSchema),
});
export type Automation = z.infer<typeof automationSchema>;
type Batch = z.infer<typeof batchSchema>;
type Item = z.infer<typeof itemSchema>;
type Schedule = z.infer<typeof scheduleSchema>;

export function useAutomation(session: Session) {
  return useQuery({
    queryKey: ['access', 'automation', session.id],
    queryFn: () => read('/admin/automation', automationSchema),
    enabled: session.administrator,
    retry: false,
    refetchInterval: (query) => query.state.data?.running ? 10_000 : 60_000,
  });
}

const papelLabel = { EMITIDAS: 'Emitidas', RECEBIDAS: 'Recebidas', AMBAS: 'Emitidas e recebidas' } as const;
const baseLabel = { COMPETENCIA: 'competência', EMISSAO: 'data de emissão' } as const;
const batchStatus: Record<Batch['status'], { text: string; tone: 'brand' | 'matched' | 'neutral' | 'review' }> = {
  EM_EXECUCAO: { text: 'Em andamento', tone: 'brand' }, CONCLUIDA: { text: 'Concluída', tone: 'matched' },
  CANCELADA: { text: 'Cancelada', tone: 'neutral' }, INTERROMPIDA: { text: 'Interrompida', tone: 'review' },
};
const INTERVALS = [[1, 'Diária'], [7, 'Semanal'], [15, 'Quinzenal'], [30, 'Mensal']] as const;

/** Uma linha por empresa com o que não bate em cada tipo de nota. */
export interface CompanyAttention { companyId: string; name: string; cnpj: string; items: Item[] }
export function groupAttention(items: Item[]): CompanyAttention[] {
  const byCompany = new Map<string, CompanyAttention>();
  for (const item of items) {
    const entry = byCompany.get(item.companyId) ?? { companyId: item.companyId, name: item.companyName, cnpj: item.cnpj, items: [] };
    entry.items.push(item);
    byCompany.set(item.companyId, entry);
  }
  return [...byCompany.values()];
}

/** Resumo legível do problema de um item: notas que faltam, divergentes, só no SIEG ou a situação sem resultado. */
export function problemOf(item: Item): { text: string; tone: 'missing' | 'review' | 'neutral' } {
  if (item.status === 'IGNORADA') return { text: 'Não auditada', tone: 'neutral' };
  if (['INCONCLUSIVA', 'FALHOU', 'TEMPO_ESGOTADO'].includes(item.status)) {
    return { text: auditStatusShort[item.status as AuditStatus], tone: item.status === 'INCONCLUSIVA' ? 'review' : 'missing' };
  }
  const parts: string[] = [];
  if (item.missing) parts.push(`${item.missing} ${item.missing === 1 ? 'falta' : 'faltam'} no SIEG`);
  if (item.divergent) parts.push(`${item.divergent} ${item.divergent === 1 ? 'divergente' : 'divergentes'}`);
  if (item.onlySieg) parts.push(`${item.onlySieg} só no SIEG`);
  return { text: parts.join(' · '), tone: item.missing ? 'missing' : 'review' };
}

const itemLink = (item: Item) => item.runId ? `/empresas/${item.companyId}/auditorias/${item.runId}` : `/empresas/${item.companyId}`;

export function AutomationPage({ session }: { session: Session }) {
  const automation = useAutomation(session);
  if (automation.isPending) return <SkeletonPanel label="Carregando automações" />;
  if (automation.isError) return <RetryPanel message={automation.error.message} onRetry={() => void automation.refetch()} />;
  const data = automation.data;
  return <div className="space-y-8">
    {data.running && <RunningBatch session={session} batch={data.running} current={data.current} cancelRequested={data.cancelRequested} />}
    <div className="grid gap-6 xl:grid-cols-[minmax(0,1.1fr)_minmax(0,1fr)]">
      <ScheduleForm key={data.schedule.updatedAt ?? 'novo'} session={session} schedule={data.schedule} configured={data.configured} />
      <RunNow session={session} schedule={data.schedule} busy={!!data.running} />
    </div>
    <AttentionList latest={data.latest} attention={data.attention} />
    <BatchHistory batches={data.batches} />
  </div>;
}

function useInvalidate(session: Session) {
  const client = useQueryClient();
  return () => Promise.all([client.invalidateQueries({ queryKey: ['access', 'automation', session.id] }),
    client.invalidateQueries({ queryKey: ['access', 'overview'] })]);
}

function ScheduleForm({ session, schedule, configured }: { session: Session; schedule: Schedule; configured: boolean }) {
  const invalidate = useInvalidate(session);
  const [enabled, setEnabled] = useState(schedule.enabled);
  const [interval, setIntervalDays] = useState(String(schedule.intervalDays));
  const [time, setTime] = useState(schedule.runTime.slice(0, 5));
  const [startDate, setStartDate] = useState('');
  const [monthOffset, setMonthOffset] = useState(String(schedule.monthOffset));
  const [papel, setPapel] = useState<Schedule['papel']>(schedule.papel);
  const [base, setBase] = useState<Schedule['base']>(schedule.base);
  const save = useMutation({
    mutationFn: () => request('/admin/automation/schedule', {
      method: 'PUT', headers: { [session.csrfHeader]: session.csrfToken, 'Content-Type': 'application/json' },
      body: JSON.stringify({ enabled, intervalDays: Number(interval), runTime: time, startDate: startDate || null,
        monthOffset: Number(monthOffset), papel, base }),
    }),
    onSuccess: invalidate,
  });
  const days = Number(interval);
  const valid = Number.isInteger(days) && days >= 1 && days <= 90 && /^\d{2}:\d{2}$/.test(time);
  const today = new Intl.DateTimeFormat('sv-SE', { timeZone: 'America/Sao_Paulo' }).format(new Date());

  return <Section title="Agenda" description="De quantos em quantos dias a carteira inteira é auditada. O servidor executa sozinho, mesmo com o navegador fechado.">
    <Panel className="p-5">
      <form className="space-y-5" onSubmit={(e) => { e.preventDefault(); if (valid) save.mutate(); }}>
        <label className="flex items-start gap-3">
          <input type="checkbox" checked={enabled} onChange={(e) => setEnabled(e.target.checked)} className="mt-1 size-4 accent-[var(--color-brand)]" />
          <span><span className="block text-sm font-medium text-ink">Auditar todas as empresas automaticamente</span>
            <span className="block text-xs text-muted">Somente leitura: nada é enviado ao SIEG nem excluído.</span></span>
        </label>
        <fieldset disabled={!enabled} className="space-y-5 disabled:opacity-55">
          <div>
            <p className="mb-1.5 text-sm text-ink">Frequência</p>
            <div className="flex flex-wrap items-center gap-2">
              {INTERVALS.map(([value, label]) => <button key={value} type="button" aria-pressed={days === value} onClick={() => setIntervalDays(String(value))}
                className={cx('rounded-md border px-3 py-1.5 text-sm transition-colors', days === value
                  ? 'border-brand bg-brand-tint font-medium text-brand-strong' : 'border-rule bg-surface text-ink-soft hover:border-rule-strong')}>{label}</button>)}
              <label className="inline-flex items-center gap-2 text-sm text-ink-soft">a cada
                <input type="number" min={1} max={90} required value={interval} onChange={(e) => setIntervalDays(e.target.value)}
                  aria-label="Intervalo em dias" className="w-20 rounded-md border border-rule bg-surface px-2 py-1.5 text-sm" /> dias</label>
            </div>
          </div>
          <div className="grid gap-4 sm:grid-cols-2">
            <label className="block text-sm">Horário (Brasília)
              <input type="time" required value={time} onChange={(e) => setTime(e.target.value)} className={fieldClass} /></label>
            <label className="block text-sm">Primeira execução <span className="text-muted">(opcional)</span>
              <input type="date" min={today} value={startDate} onChange={(e) => setStartDate(e.target.value)} className={fieldClass} /></label>
          </div>
          <div className="grid gap-4 sm:grid-cols-2">
            <label className="block text-sm">Competência auditada
              <select value={monthOffset} onChange={(e) => setMonthOffset(e.target.value)} className={fieldClass}>
                <option value="1">Mês anterior (competência fechada)</option>
                <option value="0">Mês atual (parcial)</option>
              </select></label>
            <label className="block text-sm">Tipo de nota
              <select value={papel} onChange={(e) => setPapel(e.target.value as Schedule['papel'])} className={fieldClass}>
                {(['AMBAS', 'EMITIDAS', 'RECEBIDAS'] as const).map((p) => <option key={p} value={p}>{papelLabel[p]}</option>)}
              </select></label>
          </div>
          <fieldset className="text-sm">
            <legend className="mb-1">Período por</legend>
            <div className="flex flex-wrap gap-x-4 gap-y-1">
              <label className="inline-flex items-center gap-1.5"><input type="radio" name="automation-base" checked={base === 'COMPETENCIA'} onChange={() => setBase('COMPETENCIA')} />Competência</label>
              <label className="inline-flex items-center gap-1.5"><input type="radio" name="automation-base" checked={base === 'EMISSAO'} onChange={() => setBase('EMISSAO')} />Data de emissão</label>
            </div>
          </fieldset>
        </fieldset>
        <div className="flex flex-col gap-3 border-t border-rule pt-4 sm:flex-row sm:items-center sm:justify-between">
          <p className="text-sm text-muted" aria-live="polite">
            {!configured ? 'Agenda ainda não configurada.'
              : schedule.enabled && schedule.nextRunAt ? <>Próxima execução: <strong className="font-medium text-ink">{dateTime(schedule.nextRunAt)}</strong></>
              : 'Auditoria automática desligada.'}
          </p>
          <Button variant="primary" type="submit" disabled={!valid || save.isPending}>{save.isPending ? 'Salvando…' : 'Salvar agenda'}</Button>
        </div>
        {save.isError && <p role="alert" className="rounded-md bg-missing-tint px-3 py-2 text-sm text-missing">
          {save.error instanceof AccessError && save.error.status === 400 ? 'Revise a agenda: a primeira execução precisa ser uma data futura.' : save.error.message}</p>}
        {save.isSuccess && <p role="status" className="rounded-md bg-matched-tint px-3 py-2 text-sm text-matched">Agenda salva.</p>}
      </form>
    </Panel>
  </Section>;
}

function RunNow({ session, schedule, busy }: { session: Session; schedule: Schedule; busy: boolean }) {
  const invalidate = useInvalidate(session);
  const formatter = new Intl.DateTimeFormat('sv-SE', { timeZone: 'America/Sao_Paulo', year: 'numeric', month: '2-digit' });
  const current = formatter.format(new Date());
  const [year = 0, month = 1] = current.split('-').map(Number);
  const previous = month === 1 ? `${year - 1}-12` : `${year}-${String(month - 1).padStart(2, '0')}`;
  const [target, setTarget] = useState(previous);
  const run = useMutation({
    mutationFn: () => request('/admin/automation/run', {
      method: 'POST', headers: { [session.csrfHeader]: session.csrfToken, 'Content-Type': 'application/json' },
      body: JSON.stringify({ month: target, papel: schedule.papel, base: schedule.base }),
    }),
    onSettled: invalidate,
  });
  return <Section title="Auditar a carteira agora" description="Dispara uma rodada fora da agenda, com o tipo de nota e o período da agenda.">
    <Panel className="space-y-4 p-5">
      <label className="block text-sm">Competência da rodada
        <input type="month" required max={current} value={target} onChange={(e) => setTarget(e.target.value)} className={fieldClass} /></label>
      <p className="text-xs text-muted">{papelLabel[schedule.papel]}, por {baseLabel[schedule.base]}. As empresas são auditadas uma por vez; a rodada pode levar horas.
        Enquanto ela roda, auditorias avulsas esperam a vez.</p>
      <Button variant="primary" disabled={busy || run.isPending || !target} onClick={() => run.mutate()}>
        {busy ? 'Rodada em andamento' : run.isPending ? 'Iniciando…' : 'Auditar todas as empresas'}</Button>
      {run.isError && <p role="alert" className="rounded-md bg-missing-tint px-3 py-2 text-sm text-missing">
        {run.error instanceof AccessError && run.error.status === 409 ? 'Já existe uma auditoria da carteira em andamento.'
          : run.error instanceof AccessError && run.error.status === 400 ? 'A competência não pode estar no futuro.' : run.error.message}</p>}
    </Panel>
  </Section>;
}

function RunningBatch({ session, batch, current, cancelRequested }: { session: Session; batch: Batch; current: Item | null; cancelRequested: boolean }) {
  const invalidate = useInvalidate(session);
  const cancel = useMutation({
    mutationFn: () => request(`/admin/automation/batches/${batch.id}/cancel`, { method: 'POST', headers: { [session.csrfHeader]: session.csrfToken } }),
    onSettled: invalidate,
  });
  const percent = batch.total ? Math.round((batch.done / batch.total) * 100) : 0;
  return <Panel className="border-brand/40 p-5">
    <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
      <div className="min-w-0">
        <p className="flex items-center gap-2 text-sm font-semibold text-ink"><IconSchedule size={17} className="text-brand" />
          Auditoria da carteira em andamento · {monthLabel(batch.month)}</p>
        <p className="mt-1 text-sm text-muted">{cancelRequested ? 'Cancelamento pedido: a empresa atual termina e as próximas não começam.'
          : current ? <>Auditando <span className="font-medium text-ink">{current.companyName}</span> ({papelLabel[current.papel].toLowerCase()})</> : 'Preparando a próxima empresa…'}</p>
      </div>
      <Button disabled={cancelRequested || cancel.isPending} onClick={() => cancel.mutate()}>Cancelar rodada</Button>
    </div>
    <div className="mt-4">
      <div className="flex justify-between text-xs text-muted"><span>{batch.done} de {batch.total} auditorias</span><span className="num">{percent}%</span></div>
      <div role="progressbar" aria-label="Progresso da auditoria da carteira" aria-valuemin={0} aria-valuemax={batch.total} aria-valuenow={batch.done}
        className="mt-1 h-2 overflow-hidden rounded-full bg-neutral-tint">
        <div className="h-full rounded-full bg-brand transition-[width] duration-500" style={{ width: `${percent}%` }} />
      </div>
      {(batch.mismatched > 0 || batch.unresolved > 0) && <p className="mt-2 text-xs text-muted">
        Até agora: <span className="text-missing">{batch.mismatched} com notas que não batem</span> · <span className="text-review">{batch.unresolved} sem resultado final</span></p>}
    </div>
  </Panel>;
}

function AttentionList({ latest, attention }: { latest: Batch | null; attention: Item[] }) {
  const [term, setTerm] = useState('');
  const groups = groupAttention(attention);
  const query = term.trim().toLowerCase();
  const digits = query.replace(/\D/g, '');
  const shown = groups.filter((g) => !query || g.name.toLowerCase().includes(query) || (digits.length >= 2 && g.cnpj.includes(digits)));
  return <Section title="Empresas com notas que não batem"
    description={latest ? `Resultado da rodada de ${dateTime(latest.startedAt)} · competência ${monthLabel(latest.month)}.` : 'Aparece aqui depois da primeira rodada.'}
    aside={groups.length > 6 ? <label className="block w-full sm:w-60"><span className="sr-only">Pesquisar empresa na lista</span>
      <input type="search" value={term} onChange={(e) => setTerm(e.target.value)} placeholder="Pesquisar empresa"
        className="w-full rounded-md border border-rule bg-surface px-3 py-1.5 text-sm focus:border-brand focus:outline-none" /></label> : undefined}>
    <Panel className="overflow-hidden">
      {!latest ? <EmptyState title="Nenhuma rodada concluída">Configure a agenda ou audite a carteira agora.</EmptyState>
        : !groups.length ? <EmptyState title="Todas as empresas conferem">Nenhuma diferença entre o Ambiente Nacional e o SIEG na última rodada.</EmptyState>
        : <ul className="divide-y divide-rule">
          {shown.map((g) => <li key={g.companyId} className="flex flex-col gap-2 px-4 py-3 sm:flex-row sm:items-center sm:justify-between">
            <div className="min-w-0">
              <Link to={`/empresas/${g.companyId}`} className="block truncate text-sm font-medium text-ink hover:text-brand">{g.name}</Link>
              <span className="font-mono text-xs text-muted">{formatCnpj(g.cnpj)}</span>
            </div>
            <ul className="flex flex-wrap gap-2 sm:justify-end">
              {g.items.map((item) => { const problem = problemOf(item); return <li key={item.papel}>
                <Link to={itemLink(item)} title={item.message ?? undefined} className="group inline-flex items-center gap-1.5 rounded-md border border-rule px-2 py-1 text-xs transition-colors hover:border-rule-strong">
                  <span className="text-muted">{papelLabel[item.papel]}</span>
                  <StatusTag label={{ text: problem.text, tone: problem.tone }} />
                  <IconChevronRight size={12} className="text-muted group-hover:text-brand" />
                </Link></li>; })}
            </ul>
          </li>)}
          {!shown.length && <li><EmptyState title="Nenhuma empresa com esse nome ou CNPJ" /></li>}
        </ul>}
    </Panel>
  </Section>;
}

function BatchHistory({ batches }: { batches: Batch[] }) {
  return <Section title="Rodadas anteriores">
    <Panel className="overflow-x-auto">
      {!batches.length ? <EmptyState title="Nenhuma rodada executada" />
        : <table className="w-full min-w-[40rem] text-sm">
          <thead><tr><Th>Início</Th><Th>Origem</Th><Th>Competência</Th><Th>Situação</Th><Th align="right">Auditorias</Th><Th align="right">Não batem</Th><Th align="right">Sem resultado</Th></tr></thead>
          <tbody className="divide-y divide-rule">
            {batches.map((b) => <tr key={b.id}>
              <Td>{dateTime(b.startedAt)}</Td>
              <Td>{b.origin === 'AGENDADA' ? 'Agenda' : 'Manual'}</Td>
              <Td>{monthLabel(b.month)} <span className="text-muted">· {papelLabel[b.papel as Schedule['papel']] ?? b.papel}</span></Td>
              <Td><StatusTag label={batchStatus[b.status]} /></Td>
              <Td align="right"><span className="num">{b.done}/{b.total}</span></Td>
              <Td align="right"><span className={cx('num', b.mismatched ? 'text-missing' : '')}>{b.mismatched}</span></Td>
              <Td align="right"><span className={cx('num', b.unresolved ? 'text-review' : '')}>{b.unresolved}</span></Td>
            </tr>)}
          </tbody>
        </table>}
    </Panel>
  </Section>;
}

/** Aviso do Painel do gestor: rodada em andamento e empresas da última rodada com notas que não batem. */
export function AutomationNotice({ session }: { session: Session }) {
  const automation = useAutomation(session);
  if (!automation.data) return null;
  const { running, latest, attention, schedule, configured } = automation.data;
  const groups = groupAttention(attention);
  // Itens concluídos só entram na lista quando têm diferença; os demais ficaram sem resultado final.
  const mismatched = groups.filter((g) => g.items.some((i) => i.status.startsWith('CONCLUIDA'))).length;
  return <section aria-labelledby="auditoria-automatica" className="mt-6">
    <Panel className={cx('overflow-hidden', groups.length ? 'border-missing/35' : '')}>
      <div className="flex flex-col gap-2 border-b border-rule bg-paper/70 px-4 py-3 sm:flex-row sm:items-center sm:justify-between">
        <div className="min-w-0">
          <h2 id="auditoria-automatica" className="flex items-center gap-2 text-sm font-semibold text-ink"><IconSchedule size={16} className="text-brand" />Auditoria automática</h2>
          <p className="text-xs text-muted">
            {running ? `Rodada em andamento: ${running.done} de ${running.total} auditorias · competência ${monthLabel(running.month)}.`
              : !configured || !schedule.enabled ? 'Desligada. Configure para auditar todas as empresas periodicamente.'
              : `A cada ${schedule.intervalDays} ${schedule.intervalDays === 1 ? 'dia' : 'dias'} · próxima em ${dateTime(schedule.nextRunAt)}.`}
          </p>
        </div>
        <Link to="/automacoes" className="shrink-0 text-sm font-medium text-brand hover:underline">{!configured ? 'Configurar' : 'Ver automações'}</Link>
      </div>
      {latest && (groups.length ? <>
        <p className="px-4 pt-3 text-sm font-medium text-missing">
          {groups.length} {groups.length === 1 ? 'empresa precisa' : 'empresas precisam'} de atenção na rodada de {dateTime(latest.startedAt)}
          {mismatched > 0 && <span className="font-normal text-muted"> · {mismatched} com notas que não batem</span>}
        </p>
        <ul className="divide-y divide-rule">
          {groups.slice(0, 5).map((g) => <li key={g.companyId}>
            <Link to={g.items[0] ? itemLink(g.items[0]) : `/empresas/${g.companyId}`} className="group flex flex-col gap-1 px-4 py-2.5 transition-colors hover:bg-paper/70 sm:flex-row sm:items-center sm:justify-between">
              <span className="truncate text-sm text-ink group-hover:text-brand">{g.name}</span>
              <span className="text-xs text-muted">{g.items.map((i) => `${papelLabel[i.papel]}: ${problemOf(i).text}`).join(' · ')}</span>
            </Link></li>)}
        </ul>
        {groups.length > 5 && <div className="border-t border-rule px-4 py-2 text-sm"><Link to="/automacoes" className="font-medium text-brand hover:underline">Ver todas as {groups.length} empresas</Link></div>}
      </> : <p className="px-4 py-3 text-sm text-matched">Na rodada de {dateTime(latest.startedAt)}, todas as empresas conferem.</p>)}
    </Panel>
  </section>;
}
