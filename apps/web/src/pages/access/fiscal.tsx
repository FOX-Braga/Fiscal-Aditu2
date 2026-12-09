import { useQueries, useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { Button, EmptyState, Panel, Section, cx } from '../../components/ui';
import { formatCnpj } from '../../lib/cnpj';
import { AuditDonut, BreakdownBar, type BreakdownKey } from './charts';
import {
  auditPath, auditStateSchema, auditStatusShort, breakdownFromRun, company, dateLabel, dateTime, detailSchema, money,
  monthLabel, noteSituation, officeCertificatesSchema, pdfHref, read, runSchema, taxId,
  type AuditRun, type Breakdown, type Company, type Note, type NoteSituation, type Session,
} from './shared';
import { z } from 'zod';

/*
 * Páginas de acompanhamento com dados reais das auditorias já executadas: painel da carteira, divergências,
 * histórico, recuperações e integrações. Nada aqui é estimado: números vêm dos relatórios do worker.
 */

export function useAssignedCompanies(session: Session) {
  return useQuery({ queryKey: ['access', 'companies', session.id], queryFn: () => read('/companies', z.array(company)) });
}

/** Última auditoria de cada empresa da carteira. */
function usePortfolio(session: Session) {
  const companies = useAssignedCompanies(session);
  const list = companies.data ?? [];
  const states = useQueries({
    queries: list.map((c) => ({
      queryKey: ['access', 'audit', session.id, c.id],
      queryFn: () => read(`/companies/${c.id}/audit`, auditStateSchema),
      refetchInterval: (query: { state: { data?: z.infer<typeof auditStateSchema> | undefined } }) =>
        query.state.data?.run?.status === 'EM_EXECUCAO' ? 5000 : false,
    })),
  });
  const rows = list.map((c, i) => ({ company: c, state: states[i] }));
  return { companies, rows, loading: states.some((s) => s.isPending) };
}

const finished = (run: AuditRun | null | undefined): run is AuditRun => !!run && run.status !== 'EM_EXECUCAO';
const conclusive = (run: AuditRun) => run.status === 'CONCLUIDA' || run.status === 'CONCLUIDA_COM_AVISOS';

function StatusText({ run }: { run: AuditRun }) {
  const tone = run.status === 'FALHOU' || run.status === 'TEMPO_ESGOTADO' ? 'text-missing'
    : run.status === 'INCONCLUSIVA' ? 'text-review' : run.status === 'EM_EXECUCAO' ? 'text-brand' : 'text-ink';
  return <span className={cx('font-medium', tone)}>{auditStatusShort[run.status]}</span>;
}

export function PortfolioOverview({ session, title = true }: { session: Session; title?: boolean }) {
  const { companies, rows, loading } = usePortfolio(session);
  if (companies.isPending) return <p role="status" className="mt-5">Carregando empresas…</p>;
  if (companies.isError) return <p role="alert" className="mt-5">{companies.error.message}</p>;
  if (!rows.length) return <Panel className="mt-5"><EmptyState title="Nenhuma empresa na sua carteira">
    O administrador libera os CNPJs em Usuários e CNPJs.</EmptyState></Panel>;

  const runs = rows.map((r) => r.state?.data?.run ?? null);
  const total: Breakdown = { ok: 0, review: 0, missing: 0, cancelled: 0 };
  let counted = 0;
  for (const run of runs) {
    if (!finished(run) || !conclusive(run)) continue;
    const b = breakdownFromRun(run);
    if (!b) continue;
    counted++;
    total.ok += b.ok; total.review += b.review; total.missing += b.missing;
  }
  const audited = runs.filter(finished).length;
  const withPending = runs.filter((r) => finished(r) && r.summary && (r.summary.missing + r.summary.divergent + r.summary.onlySieg) > 0).length;
  const problems = runs.filter((r) => r && (r.status === 'FALHOU' || r.status === 'TEMPO_ESGOTADO' || r.status === 'INCONCLUSIVA')).length;

  return <>
    <dl className="mt-5 grid grid-cols-2 gap-3 lg:grid-cols-4">
      {[['Empresas na carteira', rows.length, ''], ['Com auditoria', audited, ''],
        ['Com notas pendentes', withPending, withPending ? 'text-missing' : 'text-matched'],
        ['Auditorias sem resultado final', problems, problems ? 'text-review' : '']].map(([label, value, tone]) =>
        <Panel key={label as string} className="p-4"><dt className="text-xs text-muted">{label}</dt>
          <dd className={cx('num mt-1 text-2xl font-semibold text-ink', tone as string)}>{loading ? '…' : value}</dd></Panel>)}
    </dl>
    <Section title={title ? 'Notas da última auditoria de cada empresa' : 'Situação das notas'}
      description={`Soma das auditorias concluídas (${counted} de ${rows.length} empresas). Auditorias inconclusivas ou com falha ficam fora do gráfico.`}>
      <Panel className="p-5">{counted ? <AuditDonut breakdown={total} />
        : <EmptyState title="Ainda não há auditoria concluída">Abra uma empresa e inicie a auditoria de uma competência.</EmptyState>}</Panel>
    </Section>
    <Section title="Empresas" description="Última auditoria de cada CNPJ. As cores seguem o gráfico acima.">
      <Panel className="overflow-x-auto">
        <table className="w-full text-sm">
          <thead><tr className="text-left text-xs text-muted">
            <th className="px-4 py-2 font-medium">Empresa</th><th className="px-4 py-2 font-medium">Competência</th>
            <th className="px-4 py-2 font-medium">Situação</th><th className="w-48 px-4 py-2 font-medium">Notas</th>
            <th className="px-4 py-2 text-right font-medium">Faltam no SIEG</th><th className="px-4 py-2 text-right font-medium">Valor no Ambiente Nacional</th>
            <th className="px-4 py-2"><span className="sr-only">Ações</span></th>
          </tr></thead>
          <tbody className="divide-y divide-rule">
            {rows.map(({ company: c, state }) => {
              const run = state?.data?.run ?? null;
              const b = run && conclusive(run) ? breakdownFromRun(run) : null;
              return <tr key={c.id} className="align-middle">
                <td className="px-4 py-3"><Link to={`/empresas/${c.id}`} className="font-medium text-ink hover:text-brand">{c.name}</Link>
                  <span className="block font-mono text-xs text-muted">{formatCnpj(c.cnpj)}</span></td>
                <td className="px-4 py-3">{run ? monthLabel(run.month) : '—'}</td>
                <td className="px-4 py-3">{state?.isPending ? <span className="text-muted">…</span> : state?.isError ? <span className="text-missing">Indisponível</span>
                  : run ? <StatusText run={run} /> : <span className="text-muted">Nunca auditada</span>}</td>
                <td className="px-4 py-3">{b ? <><BreakdownBar breakdown={b} /><span className="mt-1 block text-xs text-muted">{b.ok} conferem · {b.review} para auditar · {b.missing} faltam</span></>
                  : <span className="text-xs text-muted">{run?.status === 'INCONCLUSIVA' ? 'Provisório' : '—'}</span>}</td>
                <td className={cx('num px-4 py-3 text-right', run?.summary?.missing ? 'font-semibold text-missing' : '')}>{run?.summary ? run.summary.missing : '—'}</td>
                <td className="num px-4 py-3 text-right">{money(run?.summary?.adnValue)}</td>
                <td className="whitespace-nowrap px-4 py-3 text-right">
                  {finished(run) && <Link className="mr-3 text-brand hover:underline" to={`/empresas/${c.id}/auditorias/${run.id}`}>Ver notas</Link>}
                  <Link className="rounded-md border border-rule px-3 py-1.5 font-medium text-brand hover:bg-paper" to={`/empresas/${c.id}`} aria-label={`Auditar ${c.name}`}>Auditar</Link>
                </td>
              </tr>;
            })}
          </tbody>
        </table>
      </Panel>
    </Section>
  </>;
}

const pendingSituations: NoteSituation[] = ['FALTA_NO_SIEG', 'DIVERGENTE', 'SO_NO_SIEG'];

/** Notas pendentes da última auditoria de cada empresa. */
export function DivergencesPage({ session }: { session: Session }) {
  const [params, setParams] = useSearchParams();
  const filter = (params.get('situacao') ?? 'TODAS') as NoteSituation | 'TODAS';
  const [search, setSearch] = useState('');
  const { companies, rows } = usePortfolio(session);
  const targets = rows.flatMap((r) => { const run = r.state?.data?.run; return finished(run) ? [{ company: r.company, run }] : []; });
  const details = useQueries({ queries: targets.map((t) => ({
    queryKey: ['access', 'audit-detail', session.id, t.company.id, t.run.id],
    queryFn: () => read(auditPath(t.company.id, t.run.id), detailSchema),
  })) });
  if (companies.isPending) return <p role="status">Carregando…</p>;
  if (companies.isError) return <p role="alert">{companies.error.message}</p>;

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
    <div className="mt-5 flex flex-wrap items-end gap-3">
      <div className="flex flex-wrap gap-2" aria-label="Filtrar por situação">
        {([['TODAS', `Todas (${items.length})`], ...pendingSituations.map((s) => [s, `${noteSituation[s]} (${count(s)})`])] as [string, string][]).map(([key, label]) =>
          <Button key={key} variant={filter === key ? 'primary' : 'secondary'} aria-pressed={filter === key}
            onClick={() => setParams(key === 'TODAS' ? {} : { situacao: key })}>{label}</Button>)}
      </div>
      <label className="ml-auto block text-sm">Buscar<input type="search" value={search} onChange={(e) => setSearch(e.target.value)}
        placeholder="Número, chave, tomador ou empresa" className="w-72 rounded-md border border-rule bg-surface px-3 py-1.5 text-sm" /></label>
    </div>
    {failed > 0 && <p role="alert" className="mt-3 text-sm text-review">Não foi possível abrir {failed} relatório(s); a lista pode estar incompleta.</p>}
    {items.some((x) => x.provisional) && <p className="mt-3 text-sm text-review">Notas de auditorias inconclusivas aparecem marcadas como provisórias: a fonte não foi lida por completo.</p>}
    <Panel className="mt-4 overflow-x-auto">
      {loading && !items.length ? <p role="status" className="p-4">Carregando relatórios…</p>
        : !visible.length ? <EmptyState title={items.length ? 'Nenhuma nota neste filtro' : 'Nenhuma divergência nas últimas auditorias'}>
          {targets.length ? 'Todas as notas das últimas auditorias conferem.' : 'Nenhuma empresa tem auditoria concluída.'}</EmptyState>
        : <table className="w-full text-sm">
          <thead><tr className="text-left text-xs text-muted"><th className="px-4 py-2 font-medium">Empresa</th><th className="px-4 py-2 font-medium">Competência</th>
            <th className="px-4 py-2 font-medium">Nº</th><th className="px-4 py-2 font-medium">Emissão</th><th className="px-4 py-2 text-right font-medium">Valor do serviço</th>
            <th className="px-4 py-2 font-medium">Tomador</th><th className="px-4 py-2 font-medium">Situação</th><th className="px-4 py-2"><span className="sr-only">Abrir</span></th></tr></thead>
          <tbody className="divide-y divide-rule">
            {visible.map(({ company: c, run, note, provisional }) => <tr key={`${run.id}-${note.chave}`} className="align-top">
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

/** Todas as execuções da carteira, da mais recente para a mais antiga. */
export function HistoryPage({ session }: { session: Session }) {
  const companies = useAssignedCompanies(session);
  const list = companies.data ?? [];
  const histories = useQueries({ queries: list.map((c) => ({
    queryKey: ['access', 'history', c.id, session.id],
    queryFn: () => read(`/companies/${c.id}/audits`, z.array(runSchema)),
  })) });
  if (companies.isPending) return <p role="status">Carregando…</p>;
  if (companies.isError) return <p role="alert">{companies.error.message}</p>;
  const runs = histories.flatMap((h, i) => { const c = list[i]; return c ? (h.data ?? []).map((run) => ({ run, company: c })) : []; })
    .sort((a, b) => b.run.startedAt.localeCompare(a.run.startedAt));
  const loading = histories.some((h) => h.isPending);
  return <Panel className="mt-5 overflow-x-auto">
    {loading && !runs.length ? <p role="status" className="p-4">Carregando histórico…</p>
      : !runs.length ? <EmptyState title="Nenhuma auditoria executada">O histórico aparece aqui depois da primeira auditoria.</EmptyState>
      : <table className="w-full text-sm">
        <thead><tr className="text-left text-xs text-muted"><th className="px-4 py-2 font-medium">Iniciada</th><th className="px-4 py-2 font-medium">Empresa</th>
          <th className="px-4 py-2 font-medium">Competência</th><th className="px-4 py-2 font-medium">Situação</th>
          <th className="px-4 py-2 text-right font-medium">Ambiente Nacional</th><th className="px-4 py-2 text-right font-medium">SIEG</th>
          <th className="px-4 py-2 text-right font-medium">Conferem</th><th className="px-4 py-2 text-right font-medium">Faltam</th>
          <th className="px-4 py-2 text-right font-medium">Para auditar</th><th className="px-4 py-2"><span className="sr-only">Ações</span></th></tr></thead>
        <tbody className="divide-y divide-rule">
          {runs.map(({ run, company: c }) => {
            const b = breakdownFromRun(run);
            return <tr key={run.id} className="align-top">
              <td className="whitespace-nowrap px-4 py-2.5">{dateTime(run.startedAt)}</td>
              <td className="px-4 py-2.5">{c.name}</td><td className="px-4 py-2.5">{monthLabel(run.month)}</td>
              <td className="px-4 py-2.5"><StatusText run={run} />{run.message && <span className="block max-w-xs text-xs text-muted">{run.message}</span>}</td>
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
  const { companies, rows } = usePortfolio(session);
  if (companies.isPending) return <p role="status">Carregando…</p>;
  if (companies.isError) return <p role="alert">{companies.error.message}</p>;
  const missing = rows.flatMap((r) => {
    const run = r.state?.data?.run;
    const count = run?.summary?.missing ?? 0;
    return finished(run) && count > 0 ? [{ company: r.company, run, count }] : [];
  });
  const total = missing.reduce((s, r) => s + r.count, 0);
  return <>
    <Panel className="mt-5 p-5 text-sm">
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

const daysUntil = (iso: string, now: number) => Math.floor((new Date(iso).getTime() - now) / 86_400_000);

/** Fontes consultadas, modo de operação e certificados (para administradores). */
export function IntegrationsPage({ session }: { session: Session }) {
  const [now] = useState(() => Date.now());
  const certificates = useQuery({ queryKey: ['access', 'office-certificates', session.id],
    queryFn: () => read('/admin/certificates', officeCertificatesSchema), enabled: session.administrator, retry: false });
  const { rows } = usePortfolio(session);
  const latest = rows.map((r) => ({ company: r.company, run: r.state?.data?.run ?? null }))
    .filter((r): r is { company: Company; run: AuditRun } => finished(r.run))
    .sort((a, b) => b.run.startedAt.localeCompare(a.run.startedAt))[0];
  const detail = useQuery({ queryKey: ['access', 'audit-detail', session.id, latest?.company.id, latest?.run.id],
    queryFn: () => latest ? read(auditPath(latest.company.id, latest.run.id), detailSchema) : Promise.reject(new Error('sem auditoria')), enabled: !!latest });
  const source = (s: { completo: boolean; motivoIncompleto: string | null } | undefined) => !s ? '—'
    : s.completo ? 'Leitura completa' : `Incompleta: ${s.motivoIncompleto ?? 'motivo não informado'}`;

  return <div className="mt-5 grid gap-4 md:grid-cols-2">
    <Panel className="space-y-3 p-5 text-sm">
      <h2 className="font-semibold text-ink">Ambiente Nacional (ADN)</h2>
      <dl className="grid grid-cols-[9rem_1fr] gap-y-1.5">
        <dt className="text-muted">Operação</dt><dd>Leitura da distribuição de documentos por procuração (mTLS)</dd>
        <dt className="text-muted">Escrita</dt><dd>Nenhuma: o ADN só é consultado</dd>
        <dt className="text-muted">Última leitura</dt><dd>{latest ? <>{source(detail.data?.ambienteNacional)}<span className="block text-xs text-muted">{latest.company.name} · {dateTime(latest.run.startedAt)}</span></> : 'Nenhuma auditoria executada'}</dd>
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
        <Link to="/#cadastros" className="mt-2 inline-block text-brand hover:underline">Gerenciar certificados</Link>
      </div>}
    </Panel>
    <Panel className="space-y-3 p-5 text-sm">
      <h2 className="font-semibold text-ink">SIEG</h2>
      <dl className="grid grid-cols-[9rem_1fr] gap-y-1.5">
        <dt className="text-muted">Operação</dt><dd>Contagem e download de XMLs de NFS-e emitidas; busca por chave</dd>
        <dt className="text-muted">Escrita</dt><dd>Desativada: nenhum XML é enviado ao SIEG</dd>
        <dt className="text-muted">Última leitura</dt><dd>{latest ? <>{source(detail.data?.sieg)}<span className="block text-xs text-muted">{latest.company.name} · {dateTime(latest.run.startedAt)}</span></> : 'Nenhuma auditoria executada'}</dd>
      </dl>
    </Panel>
  </div>;
}

/** Atalho usado pela página de detalhe: notas conforme a categoria do gráfico. */
export const situationsFor: Record<BreakdownKey, NoteSituation[]> = {
  ok: ['CONFERE'], review: ['DIVERGENTE', 'SO_NO_SIEG'], missing: ['FALTA_NO_SIEG'], cancelled: ['CANCELADA_FORA_DO_SIEG'],
};
