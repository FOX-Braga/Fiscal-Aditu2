import { useQueries, useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { IconSearch } from '../../components/icons';
import { Button, EmptyState, Panel, Section, StatusTag, cx } from '../../components/ui';
import { formatCnpj } from '../../lib/cnpj';
import { AuditDonut, BreakdownBar, type BreakdownKey } from './charts';
import {
  auditPath, auditStatusShort, auditTone, breakdownFromRun, company, dateLabel, dateTime, detailSchema, matchesCompany,
  money, monthLabel, noteSituation, officeCertificatesSchema, overviewSchema, pdfHref, pendingOf, read, runSchema,
  scopeLabel, taxId, type AuditRun, type Breakdown, type Company, type Note, type NoteSituation, type OverviewCompany,
  type Session,
} from './shared';
import { z } from 'zod';

/*
 * Páginas de acompanhamento com dados reais das auditorias já executadas: auditorias da carteira, divergências,
 * histórico, recuperações e integrações. Nada aqui é estimado: números vêm dos relatórios do worker.
 */

export function useAssignedCompanies(session: Session) {
  return useQuery({ queryKey: ['access', 'companies', session.id], queryFn: () => read('/companies', z.array(company)) });
}

/** Última execução de cada empresa e as mais recentes da carteira, em uma chamada. */
export function useOverview(session: Session) {
  return useQuery({
    queryKey: ['access', 'overview', session.id],
    queryFn: () => read('/overview', overviewSchema),
    refetchInterval: (query) => query.state.data?.companies.some((c) => c.latest?.status === 'EM_EXECUCAO') ? 5000 : 30000,
  });
}

export const finished = (run: AuditRun | null | undefined): run is AuditRun => !!run && run.status !== 'EM_EXECUCAO';
export const conclusive = (run: AuditRun) => run.status === 'CONCLUIDA' || run.status === 'CONCLUIDA_COM_AVISOS';
const unresolved = (run: AuditRun | null) => !!run && (run.status === 'FALHOU' || run.status === 'TEMPO_ESGOTADO' || run.status === 'INCONCLUSIVA');

export function AuditStatusTag({ run }: { run: AuditRun | null }) {
  return run ? <StatusTag label={{ text: auditStatusShort[run.status], tone: auditTone[run.status] }} />
    : <StatusTag label={{ text: 'Nunca auditada', tone: 'neutral' }} />;
}

/** Campo de busca de empresas (nome ou CNPJ), com o termo guardado na URL para poder voltar e compartilhar. */
export function CompanySearchField({ value, onChange, label = 'Pesquisar empresa', className }: {
  value: string; onChange: (value: string) => void; label?: string; className?: string;
}) {
  return <label className={cx('relative block', className)}>
    <span className="sr-only">{label}</span>
    <IconSearch size={16} className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-muted" aria-hidden="true" />
    <input type="search" value={value} onChange={(e) => onChange(e.target.value)} placeholder="Nome ou CNPJ"
      className="w-full rounded-md border border-rule bg-surface py-2 pl-9 pr-3 text-sm shadow-[inset_0_1px_0_rgba(24,35,43,0.03)] transition-colors placeholder:text-muted/80 hover:border-rule-strong focus:border-brand focus:outline-none" />
  </label>;
}

type PortfolioFilter = 'todas' | 'pendencias' | 'sem-resultado' | 'conferem' | 'nunca';
const portfolioFilters: [PortfolioFilter, string][] = [
  ['todas', 'Todas'], ['pendencias', 'Com pendências'], ['sem-resultado', 'Sem resultado final'], ['conferem', 'Tudo confere'], ['nunca', 'Nunca auditadas'],
];
const filterRow: Record<PortfolioFilter, (c: OverviewCompany) => boolean> = {
  todas: () => true,
  pendencias: (c) => finished(c.latest) && pendingOf(c.latest) > 0,
  'sem-resultado': (c) => unresolved(c.latest),
  conferem: (c) => !!c.latest && conclusive(c.latest) && pendingOf(c.latest) === 0,
  nunca: (c) => !c.latest,
};

/** Auditorias da carteira: soma das últimas auditorias e a situação de cada empresa, com busca e filtros. */
export function PortfolioOverview({ session }: { session: Session }) {
  const overview = useOverview(session);
  const [params, setParams] = useSearchParams();
  const term = params.get('q') ?? '';
  const filter = (portfolioFilters.some(([k]) => k === params.get('filtro')) ? params.get('filtro') : 'todas') as PortfolioFilter;
  const update = (next: { q?: string; filtro?: PortfolioFilter }) => {
    const q = next.q ?? term; const f = next.filtro ?? filter;
    setParams({ ...(q ? { q } : {}), ...(f !== 'todas' ? { filtro: f } : {}) }, { replace: true });
  };
  if (overview.isPending) return <SkeletonPanel label="Carregando auditorias" />;
  if (overview.isError) return <RetryPanel message={overview.error.message} onRetry={() => void overview.refetch()} />;
  const rows = overview.data.companies;
  if (!rows.length) return <Panel className="mt-5"><EmptyState title="Nenhuma empresa na sua carteira">
    O administrador libera os CNPJs em Usuários e acessos.</EmptyState></Panel>;

  const total: Breakdown = { ok: 0, review: 0, missing: 0, cancelled: 0 };
  let counted = 0;
  for (const { latest } of rows) {
    if (!finished(latest) || !conclusive(latest)) continue;
    const b = breakdownFromRun(latest);
    if (!b) continue;
    counted++;
    total.ok += b.ok; total.review += b.review; total.missing += b.missing;
  }
  const visible = rows.filter((c) => filterRow[filter](c) && matchesCompany(c, term));
  const counts = Object.fromEntries(portfolioFilters.map(([k]) => [k, rows.filter(filterRow[k]).length])) as Record<PortfolioFilter, number>;

  return <>
    <Section title="Situação das notas" description={`Soma das últimas auditorias concluídas (${counted} de ${rows.length} empresas). Auditorias inconclusivas ou com falha ficam fora do gráfico.`}>
      <Panel className="p-5 sm:p-6">{counted ? <AuditDonut breakdown={total} />
        : <EmptyState title="Ainda não há auditoria concluída">Abra uma empresa e inicie a auditoria de uma competência.</EmptyState>}</Panel>
    </Section>
    <Section title="Empresas" description="Última auditoria de cada CNPJ. As cores seguem o gráfico acima.">
      <div className="mb-3 flex flex-col gap-3 md:flex-row md:items-center">
        <CompanySearchField value={term} onChange={(q) => update({ q })} className="md:w-80" />
        <div className="-mx-1 flex gap-1.5 overflow-x-auto px-1 pb-1 md:pb-0" role="group" aria-label="Filtrar empresas">
          {portfolioFilters.map(([key, label]) => <button key={key} type="button" aria-pressed={filter === key} onClick={() => update({ filtro: key })}
            className={cx('whitespace-nowrap rounded-full border px-3 py-1 text-xs font-medium transition-colors',
              filter === key ? 'border-brand bg-brand text-white' : 'border-rule bg-surface text-ink-soft hover:border-rule-strong')}>
            {label} <span className={cx('num ml-0.5', filter === key ? 'text-white/80' : 'text-muted')}>{counts[key]}</span></button>)}
        </div>
      </div>
      <Panel className="overflow-hidden">
        {!visible.length ? <EmptyState title="Nenhuma empresa encontrada">{term ? `Nada corresponde a “${term}” neste filtro.` : 'Nenhuma empresa neste filtro.'}</EmptyState>
          : <ul className="divide-y divide-rule">
            <li aria-hidden="true" className="hidden bg-paper/70 px-4 py-2 text-xs font-medium text-muted lg:grid lg:grid-cols-[minmax(0,2.2fr)_5.5rem_8.5rem_minmax(0,1.6fr)_6rem_8.5rem_9rem] lg:gap-4">
              <span>Empresa</span><span>Competência</span><span>Situação</span><span>Notas</span><span className="text-right">Faltam no SIEG</span><span className="text-right">Valor no ADN</span><span />
            </li>
            {visible.map((c) => <PortfolioRow key={c.id} item={c} />)}
          </ul>}
      </Panel>
      <p className="mt-2 text-xs text-muted">{visible.length} de {rows.length} empresas</p>
    </Section>
  </>;
}

function PortfolioRow({ item: c }: { item: OverviewCompany }) {
  const run = c.latest;
  const b = run && conclusive(run) ? breakdownFromRun(run) : null;
  return <li className="grid grid-cols-[minmax(0,1fr)_auto] items-center gap-x-4 gap-y-2 px-4 py-3 transition-colors hover:bg-paper/60 lg:grid-cols-[minmax(0,2.2fr)_5.5rem_8.5rem_minmax(0,1.6fr)_6rem_8.5rem_9rem]">
    <div className="min-w-0">
      <Link to={`/empresas/${c.id}`} className="block truncate font-medium text-ink hover:text-brand">{c.name}</Link>
      <span className="block font-mono text-xs text-muted">{formatCnpj(c.cnpj)}</span>
    </div>
    <div className="text-sm lg:order-none"><span className="text-xs text-muted lg:hidden">Competência </span>{run ? monthLabel(run.month) : '—'}</div>
    <div className="col-span-2 flex flex-wrap items-center gap-2 lg:col-span-1"><AuditStatusTag run={run} />
      {run && <span className="text-xs text-muted lg:hidden">{scopeLabel(run)}</span>}</div>
    <div className="col-span-2 lg:col-span-1">{b ? <><BreakdownBar breakdown={b} /><span className="mt-1 block text-xs text-muted">{b.ok} conferem · {b.review} para auditar · {b.missing} faltam</span></>
      : <span className="text-xs text-muted">{run?.status === 'INCONCLUSIVA' ? 'Resultado provisório' : '—'}</span>}</div>
    <div className={cx('num text-sm lg:text-right', run?.summary?.missing ? 'font-semibold text-missing' : '')}>
      <span className="text-xs font-normal text-muted lg:hidden">Faltam no SIEG </span>{run?.summary ? run.summary.missing : '—'}</div>
    <div className="num text-right text-sm"><span className="text-xs text-muted lg:hidden">ADN </span>{money(run?.summary?.adnValue)}</div>
    <div className="col-span-2 flex items-center justify-end gap-3 whitespace-nowrap text-sm lg:col-span-1">
      {finished(run) && <Link className="text-brand hover:underline" to={`/empresas/${c.id}/auditorias/${run.id}`}>Ver notas</Link>}
      <Link className="rounded-md border border-rule px-3 py-1.5 font-medium text-brand transition-colors hover:border-brand hover:bg-brand-tint" to={`/empresas/${c.id}`} aria-label={`Auditar ${c.name}`}>Auditar</Link>
    </div>
  </li>;
}

export function SkeletonPanel({ label }: { label: string }) {
  return <Panel className="mt-5 space-y-3 p-5" >
    <div role="status" aria-label={label} className="space-y-3">
      {[88, 72, 94, 64].map((w) => <div key={w} className="skeleton h-5" style={{ width: `${w}%` }} />)}
      <span className="sr-only">{label}…</span>
    </div>
  </Panel>;
}

export function RetryPanel({ message, onRetry }: { message: string; onRetry: () => void }) {
  return <Panel className="mt-5 flex flex-wrap items-center justify-between gap-3 p-5">
    <p role="alert" className="text-sm text-missing">{message}</p>
    <Button onClick={onRetry}>Tentar de novo</Button>
  </Panel>;
}

const pendingSituations: NoteSituation[] = ['FALTA_NO_SIEG', 'DIVERGENTE', 'SO_NO_SIEG'];

/** Notas pendentes da última auditoria de cada empresa. */
export function DivergencesPage({ session }: { session: Session }) {
  const [params, setParams] = useSearchParams();
  const filter = (params.get('situacao') ?? 'TODAS') as NoteSituation | 'TODAS';
  const [search, setSearch] = useState('');
  const overview = useOverview(session);
  const targets = (overview.data?.companies ?? []).flatMap((c) => finished(c.latest) && pendingOf(c.latest) > 0 ? [{ company: c as Company, run: c.latest }] : []);
  const details = useQueries({ queries: targets.map((t) => ({
    queryKey: ['access', 'audit-detail', session.id, t.company.id, t.run.id],
    queryFn: () => read(auditPath(t.company.id, t.run.id), detailSchema),
  })) });
  if (overview.isPending) return <SkeletonPanel label="Carregando divergências" />;
  if (overview.isError) return <RetryPanel message={overview.error.message} onRetry={() => void overview.refetch()} />;

  const items: { company: Company; run: AuditRun; note: Note; provisional: boolean }[] = [];
  details.forEach((d, i) => {
    const t = targets[i];
    if (!t) return;
    for (const note of d.data?.notas ?? []) {
      if (pendingSituations.includes(note.situacao)) items.push({ company: t.company, run: t.run, note, provisional: t.run.status === 'INCONCLUSIVA' });
    }
  });
  const term = search.trim().toLowerCase();
  const visible = items.filter((x) => (filter === 'TODAS' || x.note.situacao === filter)
    && (!term || [x.note.numero, x.note.chave, x.note.tomador, x.company.name].some((v) => v?.toLowerCase().includes(term))));
  const count = (s: NoteSituation) => items.filter((x) => x.note.situacao === s).length;
  const loading = details.some((d) => d.isPending);
  const failed = details.filter((d) => d.isError).length;

  return <>
    <div className="mt-5 flex flex-col gap-3 lg:flex-row lg:items-end">
      <div className="flex flex-wrap gap-2" aria-label="Filtrar por situação">
        {([['TODAS', `Todas (${items.length})`], ...pendingSituations.map((s) => [s, `${noteSituation[s]} (${count(s)})`])] as [string, string][]).map(([key, label]) =>
          <Button key={key} variant={filter === key ? 'primary' : 'secondary'} aria-pressed={filter === key}
            onClick={() => setParams(key === 'TODAS' ? {} : { situacao: key })}>{label}</Button>)}
      </div>
      <label className="block text-sm lg:ml-auto">Buscar<input type="search" value={search} onChange={(e) => setSearch(e.target.value)}
        placeholder="Número, chave, tomador ou empresa" className="mt-1 w-full rounded-md border border-rule bg-surface px-3 py-1.5 text-sm lg:w-72" /></label>
    </div>
    {failed > 0 && <p role="alert" className="mt-3 text-sm text-review">Não foi possível abrir {failed} relatório(s); a lista pode estar incompleta.</p>}
    {items.some((x) => x.provisional) && <p className="mt-3 text-sm text-review">Notas de auditorias inconclusivas aparecem marcadas como provisórias: a fonte não foi lida por completo.</p>}
    <Panel className="mt-4 overflow-x-auto">
      {loading && !items.length ? <p role="status" className="p-4">Carregando relatórios…</p>
        : !visible.length ? <EmptyState title={items.length ? 'Nenhuma nota neste filtro' : 'Nenhuma divergência nas últimas auditorias'}>
          {targets.length || overview.data.companies.some((c) => finished(c.latest)) ? 'Todas as notas das últimas auditorias conferem.' : 'Nenhuma empresa tem auditoria concluída.'}</EmptyState>
        : <table className="w-full min-w-[56rem] text-sm">
          <thead className="bg-paper/70"><tr className="text-left text-xs text-muted"><th className="px-4 py-2 font-medium">Empresa</th><th className="px-4 py-2 font-medium">Competência</th>
            <th className="px-4 py-2 font-medium">Nº</th><th className="px-4 py-2 font-medium">Emissão</th><th className="px-4 py-2 text-right font-medium">Valor do serviço</th>
            <th className="px-4 py-2 font-medium">Tomador</th><th className="px-4 py-2 font-medium">Situação</th><th className="px-4 py-2"><span className="sr-only">Abrir</span></th></tr></thead>
          <tbody className="divide-y divide-rule">
            {visible.map(({ company: c, run, note, provisional }) => <tr key={`${run.id}-${note.chave}`} className="align-top transition-colors hover:bg-paper/60">
              <td className="px-4 py-2.5">{c.name}</td><td className="px-4 py-2.5">{monthLabel(run.month)}</td>
              <td className="px-4 py-2.5 font-medium text-ink">{note.numero ?? '—'}</td><td className="px-4 py-2.5">{dateLabel(note.emissao)}</td>
              <td className="num px-4 py-2.5 text-right">{money(note.valorServico)}</td><td className="px-4 py-2.5">{taxId(note.tomador)}</td>
              <td className={cx('px-4 py-2.5', note.situacao === 'FALTA_NO_SIEG' ? 'font-semibold text-missing' : 'font-semibold text-review')}>{noteSituation[note.situacao]}
                {provisional && <span className="block text-xs font-normal text-muted">Provisório</span>}
                {note.detalhes.map((x) => <span key={x} className="block text-xs font-normal text-muted">{x}</span>)}</td>
              <td className="px-4 py-2.5 text-right"><Link className="text-brand hover:underline" to={`/empresas/${c.id}/auditorias/${run.id}`}>Abrir auditoria</Link></td>
            </tr>)}
          </tbody>
        </table>}
    </Panel>
  </>;
}

/** Todas as execuções da carteira, da mais recente para a mais antiga. Só consulta empresas que já têm auditoria. */
export function HistoryPage({ session }: { session: Session }) {
  const overview = useOverview(session);
  const list = (overview.data?.companies ?? []).filter((c) => c.audits > 0);
  const histories = useQueries({ queries: list.map((c) => ({
    queryKey: ['access', 'history', c.id, session.id],
    queryFn: () => read(`/companies/${c.id}/audits`, z.array(runSchema)),
  })) });
  if (overview.isPending) return <SkeletonPanel label="Carregando histórico" />;
  if (overview.isError) return <RetryPanel message={overview.error.message} onRetry={() => void overview.refetch()} />;
  const runs = histories.flatMap((h, i) => { const c = list[i]; return c ? (h.data ?? []).map((run) => ({ run, company: c })) : []; })
    .sort((a, b) => b.run.startedAt.localeCompare(a.run.startedAt));
  const loading = histories.some((h) => h.isPending);
  return <Panel className="mt-5 overflow-x-auto">
    {loading && !runs.length ? <p role="status" className="p-4">Carregando histórico…</p>
      : !runs.length ? <EmptyState title="Nenhuma auditoria executada">O histórico aparece aqui depois da primeira auditoria.</EmptyState>
      : <table className="w-full min-w-[60rem] text-sm">
        <thead className="bg-paper/70"><tr className="text-left text-xs text-muted"><th className="px-4 py-2 font-medium">Iniciada</th><th className="px-4 py-2 font-medium">Empresa</th>
          <th className="px-4 py-2 font-medium">Competência</th><th className="px-4 py-2 font-medium">Situação</th>
          <th className="px-4 py-2 text-right font-medium">Ambiente Nacional</th><th className="px-4 py-2 text-right font-medium">SIEG</th>
          <th className="px-4 py-2 text-right font-medium">Conferem</th><th className="px-4 py-2 text-right font-medium">Faltam</th>
          <th className="px-4 py-2 text-right font-medium">Para auditar</th><th className="px-4 py-2"><span className="sr-only">Ações</span></th></tr></thead>
        <tbody className="divide-y divide-rule">
          {runs.map(({ run, company: c }) => {
            const b = breakdownFromRun(run);
            return <tr key={run.id} className="align-top transition-colors hover:bg-paper/60">
              <td className="whitespace-nowrap px-4 py-2.5">{dateTime(run.startedAt)}</td>
              <td className="px-4 py-2.5">{c.name}</td><td className="px-4 py-2.5">{monthLabel(run.month)}</td>
              <td className="px-4 py-2.5"><AuditStatusTag run={run} />{run.message && <span className="mt-1 block max-w-xs text-xs text-muted">{run.message}</span>}</td>
              <td className="num px-4 py-2.5 text-right">{run.summary ? <>{run.summary.adn}<span className="block text-xs text-muted">{money(run.summary.adnValue)}</span></> : '—'}</td>
              <td className="num px-4 py-2.5 text-right">{run.summary ? <>{run.summary.sieg}<span className="block text-xs text-muted">{money(run.summary.siegValue)}</span></> : '—'}</td>
              <td className="num px-4 py-2.5 text-right">{b ? b.ok : '—'}</td>
              <td className={cx('num px-4 py-2.5 text-right', b?.missing ? 'font-semibold text-missing' : '')}>{b ? b.missing : '—'}</td>
              <td className={cx('num px-4 py-2.5 text-right', b?.review ? 'font-semibold text-review' : '')}>{b ? b.review : '—'}</td>
              <td className="whitespace-nowrap px-4 py-2.5 text-right">{finished(run) && <>
                <Link className="text-brand hover:underline" to={`/empresas/${c.id}/auditorias/${run.id}`}>Abrir</Link>
                <a className="ml-3 text-brand hover:underline" href={pdfHref(c.id, run.id)} download>PDF</a></>}</td>
            </tr>;
          })}
        </tbody>
      </table>}
  </Panel>;
}

/** Recuperação ainda não habilitada: mostra o que precisaria ser recuperado, sem botões sem efeito. */
export function RecoveriesPage({ session }: { session: Session }) {
  const overview = useOverview(session);
  if (overview.isPending) return <SkeletonPanel label="Carregando recuperações" />;
  if (overview.isError) return <RetryPanel message={overview.error.message} onRetry={() => void overview.refetch()} />;
  const missing = overview.data.companies.flatMap((c) => {
    const run = c.latest;
    const count = run?.summary?.missing ?? 0;
    return finished(run) && count > 0 ? [{ company: c, run, count }] : [];
  });
  const total = missing.reduce((s, r) => s + r.count, 0);
  return <>
    <Panel className="mt-5 border-l-4 border-l-review p-5 text-sm">
      <p className="font-medium text-ink">Recuperação e envio ao SIEG ainda não estão habilitados.</p>
      <p className="mt-1 text-muted">Nesta etapa o Fiscal Audit só lê o Ambiente Nacional e o SIEG. Nenhum XML é enviado, alterado ou excluído.
        As notas abaixo são as que faltam no SIEG nas últimas auditorias; elas precisam ser importadas no SIEG pelo processo atual do escritório.</p>
    </Panel>
    <Section title={`Notas a recuperar: ${total}`}>
      <Panel>{missing.length ? <ul className="divide-y divide-rule">
        {missing.map(({ company: c, run, count }) => <li key={c.id} className="flex flex-wrap items-center justify-between gap-3 px-4 py-3 text-sm">
          <span><span className="font-medium text-ink">{c.name}</span><span className="ml-2 text-muted">{monthLabel(run.month)}</span></span>
          <span className="flex items-center gap-4"><span className="num font-semibold text-missing">{count} faltam no SIEG</span>
            <Link className="text-brand hover:underline" to={`/empresas/${c.id}/auditorias/${run.id}?filtro=FALTA_NO_SIEG`}>Ver notas</Link></span>
        </li>)}
      </ul> : <EmptyState title="Nenhuma nota faltando no SIEG nas últimas auditorias" />}</Panel>
    </Section>
  </>;
}

export const daysUntil = (iso: string, now: number) => Math.floor((new Date(iso).getTime() - now) / 86_400_000);

/** Fontes consultadas, modo de operação e certificados (para administradores). */
export function IntegrationsPage({ session }: { session: Session }) {
  const [now] = useState(() => Date.now());
  const certificates = useQuery({ queryKey: ['access', 'office-certificates', session.id],
    queryFn: () => read('/admin/certificates', officeCertificatesSchema), enabled: session.administrator, retry: false });
  const overview = useOverview(session);
  const latest = overview.data?.recent.find((r) => finished(r.run));
  const latestCompany = overview.data?.companies.find((c) => c.id === latest?.companyId);
  const detail = useQuery({ queryKey: ['access', 'audit-detail', session.id, latest?.companyId, latest?.run.id],
    queryFn: () => latest ? read(auditPath(latest.companyId, latest.run.id), detailSchema) : Promise.reject(new Error('sem auditoria')), enabled: !!latest });
  const source = (s: { completo: boolean; motivoIncompleto: string | null } | undefined) => !s ? '—'
    : s.completo ? 'Leitura completa' : `Incompleta: ${s.motivoIncompleto ?? 'motivo não informado'}`;
  const last = latest && latestCompany ? <span className="block text-xs text-muted">{latestCompany.name} · {dateTime(latest.run.startedAt)}</span> : null;

  return <div className="mt-5 grid gap-4 md:grid-cols-2">
    <Panel className="space-y-3 p-5 text-sm">
      <h2 className="font-semibold text-ink">Ambiente Nacional (ADN)</h2>
      <dl className="grid grid-cols-1 gap-y-1.5 sm:grid-cols-[9rem_1fr]">
        <dt className="text-muted">Operação</dt><dd>Leitura da distribuição de documentos por procuração (mTLS)</dd>
        <dt className="text-muted">Escrita</dt><dd>Nenhuma: o ADN só é consultado</dd>
        <dt className="text-muted">Última leitura</dt><dd>{latest ? <>{source(detail.data?.ambienteNacional)}{last}</> : 'Nenhuma auditoria executada'}</dd>
      </dl>
      {session.administrator && <div className="border-t border-rule pt-3">
        <h3 className="mb-2 font-medium text-ink">Certificados do escritório</h3>
        {certificates.isPending ? <p role="status">Consultando o cofre…</p>
          : certificates.isError ? <p role="alert">Não foi possível consultar o cofre de certificados.</p>
          : <ul className="space-y-1.5">{(['pj', 'pf'] as const).map((slot) => {
            const c = certificates.data[slot];
            const days = c ? daysUntil(c.expiresAt, now) : null;
            return <li key={slot} className="flex flex-wrap justify-between gap-2"><span>{slot === 'pj' ? 'PJ (e-CNPJ)' : 'PF (e-CPF)'}</span>
              <span className={cx(days === null ? 'text-muted' : days < 0 ? 'text-missing' : days < 30 ? 'text-review' : 'text-matched')}>
                {!c || days === null ? 'Não cadastrado' : days < 0 ? `Vencido em ${dateLabel(c.expiresAt)}` : `Válido até ${new Date(c.expiresAt).toLocaleDateString('pt-BR', { timeZone: 'America/Sao_Paulo' })} (${days} dias)`}
              </span></li>;
          })}</ul>}
        <a href="#certificados" className="mt-2 inline-block text-brand hover:underline">Gerenciar certificados</a>
      </div>}
    </Panel>
    <Panel className="space-y-3 p-5 text-sm">
      <h2 className="font-semibold text-ink">SIEG</h2>
      <dl className="grid grid-cols-1 gap-y-1.5 sm:grid-cols-[9rem_1fr]">
        <dt className="text-muted">Operação</dt><dd>Contagem e download de XMLs de NFS-e emitidas (CnpjEmit) e recebidas (CnpjDest); busca por chave</dd>
        <dt className="text-muted">Escrita</dt><dd>Desativada: nenhum XML é enviado ao SIEG</dd>
        <dt className="text-muted">Última leitura</dt><dd>{latest ? <>{source(detail.data?.sieg)}{last}</> : 'Nenhuma auditoria executada'}</dd>
      </dl>
    </Panel>
  </div>;
}

/** Atalho usado pela página de detalhe: notas conforme a categoria do gráfico. */
export const situationsFor: Record<BreakdownKey, NoteSituation[]> = {
  ok: ['CONFERE'], review: ['DIVERGENTE', 'SO_NO_SIEG'], missing: ['FALTA_NO_SIEG'], cancelled: ['CANCELADA_FORA_DO_SIEG'],
};
