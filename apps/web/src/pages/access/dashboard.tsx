import { useQuery } from '@tanstack/react-query';
import { useState, type ComponentType, type ReactNode, type SVGProps } from 'react';
import { Link } from 'react-router';
import { IconAlert, IconBuilding, IconChevronRight, IconCompare, IconMismatch } from '../../components/icons';
import { Button, EmptyState, Panel, cx } from '../../components/ui';
import { formatCnpj } from '../../lib/cnpj';
import { AutomationNotice } from './automation';
import { AuditStatusTag, CompanySearchField, RetryPanel, SkeletonPanel, daysUntil, finished, useOverview } from './fiscal';
import {
  auditStatusShort, dateLabel, directorySchema, matchesCompany, monthLabel, officeCertificatesSchema, pendingOf, read,
  scopeLabel, timeAgo, type Directory, type Overview, type Session,
} from './shared';

/*
 * Painel geral: o que exige atenção na carteira agora. Os resultados detalhados de cada empresa ficam em Auditorias.
 * Todos os avisos derivam de auditorias gravadas e do cofre de certificados; nada é estimado.
 */

type Tone = 'missing' | 'review' | 'brand' | 'neutral';
interface Notice { key: string; tone: Tone; title: string; detail: ReactNode; to: string; action: string }

const toneOrder: Record<Tone, number> = { missing: 0, review: 1, brand: 2, neutral: 3 };
const toneBar: Record<Tone, string> = { missing: 'bg-missing', review: 'bg-review', brand: 'bg-brand', neutral: 'bg-rule-strong' };
const toneText: Record<Tone, string> = { missing: 'text-missing', review: 'text-review', brand: 'text-brand', neutral: 'text-ink-soft' };

function greeting(now: Date) {
  const hour = Number(new Intl.DateTimeFormat('pt-BR', { timeZone: 'America/Sao_Paulo', hour: 'numeric', hour12: false }).format(now));
  return hour < 12 ? 'Bom dia' : hour < 18 ? 'Boa tarde' : 'Boa noite';
}

export function DashboardPage({ session, userName }: { session: Session; userName: string }) {
  const overview = useOverview(session);
  const [now] = useState(() => new Date());
  const [term, setTerm] = useState('');
  const today = new Intl.DateTimeFormat('pt-BR', { timeZone: 'America/Sao_Paulo', weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' }).format(now);

  return <>
    <header className="flex flex-col gap-5 border-b border-rule pb-6 md:flex-row md:items-end md:justify-between">
      <div>
        <p className="text-sm capitalize text-muted">{today}</p>
        <h1 className="mt-0.5 text-xl font-semibold tracking-tight text-ink sm:text-2xl">{greeting(now)}, {userName}</h1>
        <p className="mt-1 max-w-xl text-sm text-muted">O que precisa de atenção na carteira. Os resultados nota a nota de cada empresa ficam em Auditorias.</p>
      </div>
      <CompanySearchField value={term} onChange={setTerm} label="Pesquisar empresa no painel" className="w-full md:w-80" />
    </header>
    {overview.isPending ? <SkeletonPanel label="Carregando painel" />
      : overview.isError ? <RetryPanel message={overview.error.message} onRetry={() => void overview.refetch()} />
      : <>
        {term.trim() && <SearchResults overview={overview.data} term={term} />}
        <Metrics overview={overview.data} />
        {session.administrator && <AutomationNotice session={session} />}
        <div className="mt-6 grid gap-5 xl:grid-cols-[minmax(0,1.25fr)_minmax(0,1fr)]">
          <Notices overview={overview.data} session={session} now={now.getTime()} />
          <RecentAudits overview={overview.data} now={now.getTime()} />
        </div>
      </>}
    {session.administrator && <UsersOverview session={session} />}
  </>;
}

function SearchResults({ overview, term }: { overview: Overview; term: string }) {
  const found = overview.companies.filter((c) => matchesCompany(c, term));
  return <Panel className="mt-5 overflow-hidden shadow-[0_8px_24px_-16px_rgba(24,35,43,0.35)]">
    <div className="flex items-center justify-between gap-3 border-b border-rule bg-paper/70 px-4 py-2 text-xs text-muted">
      <span aria-live="polite">{found.length ? `${found.length} ${found.length === 1 ? 'empresa encontrada' : 'empresas encontradas'}` : 'Nenhuma empresa encontrada'}</span>
      {found.length > 8 && <Link to={`/auditorias?q=${encodeURIComponent(term.trim())}`} className="font-medium text-brand hover:underline">Ver todas em Auditorias</Link>}
    </div>
    {found.length ? <ul className="divide-y divide-rule">
      {found.slice(0, 8).map((c) => <li key={c.id}>
        <Link to={`/empresas/${c.id}`} className="group grid grid-cols-[minmax(0,1fr)_auto] items-center gap-x-4 gap-y-1 px-4 py-2.5 transition-colors hover:bg-brand-tint/50 sm:grid-cols-[minmax(0,1fr)_auto_auto]">
          <span className="min-w-0"><span className="block truncate font-medium text-ink group-hover:text-brand">{c.name}</span>
            <span className="font-mono text-xs text-muted">{formatCnpj(c.cnpj)}</span></span>
          <span className="justify-self-end"><AuditStatusTag run={c.latest} /></span>
          <span className="hidden items-center gap-1 text-sm text-muted sm:flex">{c.latest ? monthLabel(c.latest.month) : 'Auditar'}<IconChevronRight size={14} /></span>
        </Link>
      </li>)}
    </ul> : <EmptyState title="Nenhuma empresa com esse nome ou CNPJ">Confira a grafia ou digite parte do CNPJ.</EmptyState>}
  </Panel>;
}

function Metric({ icon: Icon, label, value, hint, tone, to }: {
  icon: ComponentType<SVGProps<SVGSVGElement> & { size?: number }>; label: string; value: number; hint: string; tone?: string; to: string;
}) {
  return <Link to={to} className="group rounded-md border border-rule bg-surface p-4 transition-[border-color,box-shadow] hover:border-rule-strong hover:shadow-[0_6px_18px_-12px_rgba(24,35,43,0.35)]">
    <div className="flex items-start justify-between gap-3">
      <dt className="text-sm text-muted">{label}</dt>
      <span className="grid size-8 place-items-center rounded-md bg-brand-tint text-brand transition-colors group-hover:bg-brand group-hover:text-white"><Icon size={17} /></span>
    </div>
    <dd className={cx('num mt-1 text-2xl font-semibold leading-tight text-ink', tone)}>{value}</dd>
    <dd className="mt-1 text-xs text-muted">{hint}</dd>
  </Link>;
}

function Metrics({ overview }: { overview: Overview }) {
  const rows = overview.companies;
  const audited = rows.filter((c) => c.latest).length;
  const pending = rows.filter((c) => finished(c.latest) && pendingOf(c.latest) > 0);
  const missingNotes = pending.reduce((sum, c) => sum + (c.latest?.summary?.missing ?? 0), 0);
  const unresolved = rows.filter((c) => c.latest && ['FALHOU', 'TEMPO_ESGOTADO', 'INCONCLUSIVA'].includes(c.latest.status)).length;
  const running = rows.filter((c) => c.latest?.status === 'EM_EXECUCAO').length;
  return <dl className="mt-6 grid grid-cols-1 gap-3 sm:grid-cols-2 xl:grid-cols-4">
    <Metric icon={IconBuilding} label="Empresas na carteira" value={rows.length} hint={`${audited} já auditadas`} to="/empresas" />
    <Metric icon={IconCompare} label="Auditorias em execução" value={running} hint={running ? 'Atualiza sozinho a cada 5 s' : 'Nenhuma no momento'} tone={running ? 'text-brand' : ''} to="/auditorias" />
    <Metric icon={IconMismatch} label="Empresas com pendências" value={pending.length} hint={`${missingNotes} ${missingNotes === 1 ? 'nota falta' : 'notas faltam'} no SIEG`}
      tone={pending.length ? 'text-missing' : 'text-matched'} to="/auditorias?filtro=pendencias" />
    <Metric icon={IconAlert} label="Sem resultado final" value={unresolved} hint="Inconclusivas, com falha ou tempo esgotado" tone={unresolved ? 'text-review' : ''} to="/auditorias?filtro=sem-resultado" />
  </dl>;
}

function Notices({ overview, session, now }: { overview: Overview; session: Session; now: number }) {
  const [expanded, setExpanded] = useState(false);
  const certificates = useQuery({ queryKey: ['access', 'office-certificates', session.id],
    queryFn: () => read('/admin/certificates', officeCertificatesSchema), enabled: session.administrator, retry: false });
  const notices: Notice[] = [];
  for (const c of overview.companies) {
    const run = c.latest;
    if (!run) continue;
    const where = `${c.name} · ${monthLabel(run.month)} · ${scopeLabel(run)}`;
    const open = { to: `/empresas/${c.id}/auditorias/${run.id}`, action: 'Ver notas' };
    if (run.status === 'EM_EXECUCAO') notices.push({ key: `run-${c.id}`, tone: 'brand', title: 'Auditoria em execução', detail: where, to: `/empresas/${c.id}`, action: 'Acompanhar' });
    else if (run.status === 'FALHOU' || run.status === 'TEMPO_ESGOTADO') notices.push({ key: `fail-${c.id}`, tone: 'missing', title: `Auditoria ${auditStatusShort[run.status].toLowerCase()}`,
      detail: <>{where}{run.message && <span className="block truncate">{run.message}</span>}</>, to: `/empresas/${c.id}`, action: 'Repetir' });
    else if (run.status === 'INCONCLUSIVA') notices.push({ key: `inc-${c.id}`, tone: 'review', title: 'Auditoria inconclusiva',
      detail: <>{where}{run.message && <span className="block truncate">{run.message}</span>}</>, to: `/empresas/${c.id}`, action: 'Repetir' });
    else {
      const missing = run.summary?.missing ?? 0;
      const review = (run.summary?.divergent ?? 0) + (run.summary?.onlySieg ?? 0);
      if (missing) notices.push({ key: `miss-${c.id}`, tone: 'missing', title: `${missing} ${missing === 1 ? 'nota falta' : 'notas faltam'} no SIEG`, detail: where, ...open });
      if (review) notices.push({ key: `rev-${c.id}`, tone: 'review', title: `${review} ${review === 1 ? 'nota' : 'notas'} para auditar`, detail: where, ...open });
    }
  }
  const never = overview.companies.filter((c) => !c.latest).length;
  if (never) notices.push({ key: 'never', tone: 'neutral', title: `${never} ${never === 1 ? 'empresa ainda não foi auditada' : 'empresas ainda não foram auditadas'}`,
    detail: 'Sem auditoria registrada no Fiscal Audit.', to: '/auditorias?filtro=nunca', action: 'Ver lista' });
  if (session.administrator) {
    const manage = { to: '/integracoes#certificados', action: 'Certificados' };
    if (certificates.isError || certificates.data?.configured === false) {
      notices.push({ key: 'vault', tone: 'missing', title: 'Cofre de certificados indisponível', detail: 'Sem o cofre, as auditorias não leem o Ambiente Nacional. Confira se o OpenBao está desbloqueado.', ...manage });
    } else if (certificates.data) {
      const slots = (['pj', 'pf'] as const).flatMap((slot) => { const cert = certificates.data[slot]; return cert ? [{ slot, cert }] : []; });
      if (!slots.length) notices.push({ key: 'nocert', tone: 'missing', title: 'Nenhum certificado do escritório cadastrado', detail: 'As auditorias precisam do A1 com procuração.', ...manage });
      for (const { slot, cert } of slots) {
        const days = daysUntil(cert.expiresAt, now);
        const name = slot === 'pj' ? 'e-CNPJ' : 'e-CPF';
        if (days < 0) notices.push({ key: `cert-${slot}`, tone: 'missing', title: `Certificado ${name} vencido`, detail: `Venceu em ${dateLabel(cert.expiresAt)}.`, ...manage });
        else if (days < 30) notices.push({ key: `cert-${slot}`, tone: 'review', title: `Certificado ${name} vence em ${days} ${days === 1 ? 'dia' : 'dias'}`, detail: 'Renove para não interromper as auditorias.', ...manage });
      }
    }
  }
  notices.sort((a, b) => toneOrder[a.tone] - toneOrder[b.tone]);
  const shown = expanded ? notices : notices.slice(0, 7);

  return <section aria-labelledby="avisos">
    <div className="mb-3 flex items-baseline justify-between gap-2">
      <h2 id="avisos" className="text-base font-semibold text-ink">Avisos <span className="num ml-1 rounded-full bg-neutral-tint px-2 py-0.5 text-xs font-medium text-ink-soft">{notices.length}</span></h2>
      <Link to="/divergencias" className="text-sm font-medium text-brand hover:underline">Divergências</Link>
    </div>
    <Panel className="overflow-hidden">
      {!notices.length ? <EmptyState title="Nenhum aviso">Todas as últimas auditorias conferem e não há nada pendente.</EmptyState>
        : <ul className="divide-y divide-rule">
          {shown.map((n) => <li key={n.key} className="relative flex items-start gap-3 py-3 pl-5 pr-4">
            <span aria-hidden="true" className={cx('absolute inset-y-2 left-0 w-1 rounded-r', toneBar[n.tone])} />
            <div className="min-w-0 flex-1">
              <p className={cx('text-sm font-medium', toneText[n.tone])}>{n.title}</p>
              <div className="mt-0.5 text-xs text-muted">{n.detail}</div>
            </div>
            <Link to={n.to} className="shrink-0 rounded-md px-2 py-1 text-sm font-medium text-brand transition-colors hover:bg-brand-tint">{n.action}</Link>
          </li>)}
        </ul>}
      {notices.length > 7 && <div className="border-t border-rule px-4 py-2">
        <Button variant="quiet" onClick={() => setExpanded((v) => !v)}>{expanded ? 'Mostrar menos' : `Mostrar todos os ${notices.length} avisos`}</Button>
      </div>}
    </Panel>
  </section>;
}

function RecentAudits({ overview, now }: { overview: Overview; now: number }) {
  const names = new Map(overview.companies.map((c) => [c.id, c.name]));
  return <section aria-labelledby="recentes">
    <div className="mb-3 flex items-baseline justify-between gap-2">
      <h2 id="recentes" className="text-base font-semibold text-ink">Últimas auditorias</h2>
      <Link to="/historico" className="text-sm font-medium text-brand hover:underline">Histórico completo</Link>
    </div>
    <Panel className="overflow-hidden">
      {!overview.recent.length ? <EmptyState title="Nenhuma auditoria executada">Abra uma empresa e inicie a primeira auditoria.</EmptyState>
        : <ol className="divide-y divide-rule">
          {overview.recent.map(({ companyId, run }) => <li key={run.id}>
            <Link to={finished(run) ? `/empresas/${companyId}/auditorias/${run.id}` : `/empresas/${companyId}`}
              className="group flex items-center gap-3 px-4 py-3 transition-colors hover:bg-paper/70">
              <div className="min-w-0 flex-1">
                <p className="truncate text-sm font-medium text-ink group-hover:text-brand">{names.get(companyId) ?? 'Empresa'}</p>
                <p className="text-xs text-muted">{monthLabel(run.month)} · {scopeLabel(run)}</p>
              </div>
              <div className="flex shrink-0 flex-col items-end gap-1">
                <AuditStatusTag run={run} />
                <time dateTime={run.startedAt} className="text-xs text-muted">{timeAgo(run.startedAt, now)}</time>
              </div>
            </Link>
          </li>)}
        </ol>}
    </Panel>
  </section>;
}

function UsersOverview({ session }: { session: Session }) {
  const directory = useQuery({ queryKey: ['access', 'directory', session.id], queryFn: () => read('/admin', directorySchema) });
  const [term, setTerm] = useState('');
  return <section aria-labelledby="gestao-usuarios" className="mt-8">
    <div className="mb-3 flex flex-wrap items-baseline justify-between gap-2">
      <div>
        <h2 id="gestao-usuarios" className="text-base font-semibold text-ink">Gestão de usuários</h2>
        <p className="text-sm text-muted">Quem acessa o Fiscal Audit e quantas empresas cada pessoa enxerga.</p>
      </div>
      <div className="flex gap-2">
        <Link to="/usuarios#novo-usuario" className="rounded-md bg-brand px-3 py-1.5 text-sm font-medium text-white transition-colors hover:bg-brand-strong">Novo usuário</Link>
        <Link to="/usuarios" className="rounded-md border border-rule-strong bg-surface px-3 py-1.5 text-sm font-medium text-ink transition-colors hover:border-ink-soft">Gerenciar acessos</Link>
      </div>
    </div>
    <Panel className="overflow-hidden">
      {directory.isPending ? <p role="status" className="p-4 text-sm">Carregando usuários…</p>
        : directory.isError ? <div className="flex flex-wrap items-center justify-between gap-3 p-4"><p role="alert" className="text-sm text-missing">{directory.error.message}</p>
          <Button onClick={() => void directory.refetch()}>Tentar de novo</Button></div>
        : <UsersTable directory={directory.data} term={term} setTerm={setTerm} />}
    </Panel>
  </section>;
}

function UsersTable({ directory, term, setTerm }: { directory: Directory; term: string; setTerm: (v: string) => void }) {
  const granted = (id: string) => directory.grants.filter((g) => g.userId === id).length;
  const query = term.trim().toLowerCase();
  const users = directory.users.filter((u) => !query || u.name.toLowerCase().includes(query));
  return <>
    <div className="flex flex-col gap-2 border-b border-rule bg-paper/70 px-4 py-2.5 sm:flex-row sm:items-center sm:justify-between">
      <p className="text-xs text-muted">{directory.users.length} {directory.users.length === 1 ? 'usuário' : 'usuários'} · {directory.companies.length} empresas cadastradas</p>
      <label className="block sm:w-60"><span className="sr-only">Pesquisar usuário</span>
        <input type="search" value={term} onChange={(e) => setTerm(e.target.value)} placeholder="Pesquisar usuário"
          className="w-full rounded-md border border-rule bg-surface px-3 py-1.5 text-sm focus:border-brand focus:outline-none" /></label>
    </div>
    {!users.length ? <EmptyState title={directory.users.length ? 'Nenhum usuário com esse nome' : 'Nenhum usuário cadastrado'} />
      : <ul className="grid divide-y divide-rule sm:grid-cols-2 sm:divide-y-0 lg:grid-cols-3">
        {users.map((u) => <li key={u.id} className="flex items-center gap-3 px-4 py-3 sm:border-b sm:border-rule">
          <span aria-hidden="true" className="grid size-9 shrink-0 place-items-center rounded-full bg-brand-tint text-sm font-semibold text-brand-strong">
            {u.name.split(/\s+/).slice(0, 2).map((p) => p.charAt(0).toUpperCase()).join('')}</span>
          <div className="min-w-0 flex-1">
            <p className="truncate text-sm font-medium text-ink">{u.name}</p>
            <p className="text-xs text-muted">{u.administrator ? 'Administrador · todas as empresas' : `Operador · ${granted(u.id)} ${granted(u.id) === 1 ? 'empresa' : 'empresas'}`}</p>
          </div>
          {!u.administrator && <Link to={`/usuarios?usuario=${u.id}`} className="shrink-0 text-sm font-medium text-brand hover:underline" aria-label={`Gerenciar acessos de ${u.name}`}>Acessos</Link>}
        </li>)}
      </ul>}
  </>;
}

