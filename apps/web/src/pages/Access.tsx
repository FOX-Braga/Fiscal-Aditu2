import { QueryClientProvider, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { BrowserRouter, Link, Navigate, Route, Routes, useLocation, useParams, useSearchParams } from 'react-router';
import { z } from 'zod';
import { createQueryClient } from '../App';
import { AppShell } from '../components/AppShell';
import { Button, EmptyState, PageHeader, Panel, Section, cx } from '../components/ui';
import { formatCnpj } from '../lib/cnpj';
import { AuditDonut, RunValues, TotalsTable, type BreakdownKey } from './access/charts';
import { DashboardPage } from './access/dashboard';
import { AutomationPage } from './access/automation';
import { NfeDetailPage, NfeSearchSection } from './access/nfe';
import {
  AuditStatusTag, CompanySearchField, DivergencesPage, HistoryPage, IntegrationsPage, PortfolioOverview, RecoveriesPage, RetryPanel,
  SkeletonPanel, situationsFor, useAssignedCompanies, useOverview,
} from './access/fiscal';
import {
  AccessError, auditStateSchema, base, auditStatus, breakdownFromNotes, breakdownFromRun, dateLabel, dateTime, detailSchema, directorySchema,
  fieldClass, hasNationalReport, matchesCompany, money, monthLabel, nationalReportHref, noteSituation, scopeLabel, type NationalReport, officeCertificatesSchema, pdfHref, read, request, runSchema, sessionSchema, taxId,
  type AuditRun, type NoteSituation, type Session,
} from './access/shared';

const fiscalModules = [
  { path: 'divergencias', title: 'Divergências', description: 'Notas pendentes da última auditoria de cada empresa: faltam no SIEG, valores divergentes e notas só no SIEG.', page: DivergencesPage },
  { path: 'recuperacoes', title: 'Recuperações', description: 'Notas que faltam no SIEG e precisam ser importadas.', page: RecoveriesPage },
  { path: 'historico', title: 'Histórico', description: 'Todas as auditorias executadas na sua carteira.', page: HistoryPage },
];
const loginFormSchema = sessionSchema.pick({ csrfParameter: true, csrfToken: true });

const nameField = { name: 'name', required: true, className: fieldClass };

/** Empresas da carteira em cartões, com busca por nome ou CNPJ e a situação da última auditoria. */
function CompaniesPage({ session }: { session: Session }) {
  const overview = useOverview(session);
  const [params, setParams] = useSearchParams();
  const term = params.get('q') ?? '';
  if (overview.isPending) return <SkeletonPanel label="Carregando empresas" />;
  if (overview.isError) return <RetryPanel message={overview.error.message} onRetry={() => void overview.refetch()} />;
  const rows = overview.data.companies;
  const visible = rows.filter((c) => matchesCompany(c, term));
  return <>
    <div className="mt-5 flex flex-col gap-2 sm:flex-row sm:items-center sm:justify-between">
      <CompanySearchField value={term} onChange={(q) => setParams(q ? { q } : {}, { replace: true })} className="sm:w-96" />
      <p className="text-sm text-muted" aria-live="polite">{visible.length} de {rows.length} empresas</p>
    </div>
    {!rows.length ? <Panel className="mt-4"><EmptyState title="Nenhum CNPJ disponível">O administrador libera as empresas em Usuários e acessos.</EmptyState></Panel>
      : !visible.length ? <Panel className="mt-4"><EmptyState title="Nenhuma empresa encontrada">Nada corresponde a “{term}”. Confira a grafia ou digite parte do CNPJ.</EmptyState></Panel>
      : <ul className="mt-4 grid gap-3 sm:grid-cols-2 xl:grid-cols-3 2xl:grid-cols-4">
        {visible.map((c) => <li key={c.id}>
          <Link to={`/empresas/${c.id}`} aria-label={`Auditar ${c.name}`}
            className="group flex h-full flex-col rounded-md border border-rule bg-surface p-4 transition-[border-color,box-shadow] hover:border-brand/50 hover:shadow-[0_8px_22px_-14px_rgba(24,35,43,0.4)]">
            <span className="flex items-start justify-between gap-3">
              <span className="min-w-0">
                <span className="block truncate font-medium text-ink group-hover:text-brand">{c.name}</span>
                <span className="font-mono text-xs text-muted">{formatCnpj(c.cnpj)}</span>
              </span>
              <AuditStatusTag run={c.latest} />
            </span>
            <span className="mt-4 flex items-end justify-between gap-3 border-t border-rule pt-3 text-xs text-muted">
              <span>{c.latest ? <>Última: {monthLabel(c.latest.month)} · {scopeLabel(c.latest)}</> : 'Nenhuma auditoria registrada'}</span>
              <span className="shrink-0 font-medium text-brand">Auditar →</span>
            </span>
          </Link>
        </li>)}
      </ul>}
  </>;
}

function Administration({ session }: { session: Session }) {
  const client = useQueryClient();
  const directory = useQuery({ queryKey: ['access', 'directory', session.id], queryFn: () => read('/admin', directorySchema) });
  const [params, setParams] = useSearchParams();
  const selected = params.get('usuario') ?? '';
  const setSelected = (id: string) => setParams(id ? { usuario: id } : {}, { replace: true });
  const [companyTerm, setCompanyTerm] = useState('');
  const [confirmDelete, setConfirmDelete] = useState(false);
  const change = useMutation({
    mutationFn: async ({ path, method, body }: { path: string; method: string; body?: object }) => {
      await request(path, {
        method,
        headers: { [session.csrfHeader]: session.csrfToken, 'Content-Type': 'application/json' },
        body: body ? JSON.stringify(body) : null,
      });
    },
    onSuccess: () => Promise.all([
      client.invalidateQueries({ queryKey: ['access', 'directory'] }),
      client.invalidateQueries({ queryKey: ['access', 'companies'] }),
      client.invalidateQueries({ queryKey: ['access', 'overview'] }),
    ]),
  });
  if (directory.isPending) return <SkeletonPanel label="Carregando cadastros" />;
  if (directory.isError) return <RetryPanel message={directory.error.message} onRetry={() => void directory.refetch()} />;
  const user = directory.data.users.find((item) => item.id === selected && !item.administrator);
  const grants = new Set(directory.data.grants.filter((item) => item.userId === user?.id).map((item) => item.companyId));
  const companies = directory.data.companies.filter((item) => matchesCompany(item, companyTerm));

  return (
    <div className="mt-5 space-y-5">
      <div aria-live="polite">
        {change.isError ? <p role="alert" className="rounded-md bg-missing-tint px-3 py-2 text-sm text-missing">{change.error.message}</p> : null}
        {change.isSuccess ? <p className="rounded-md bg-matched-tint px-3 py-2 text-sm text-matched">Alteração salva.</p> : null}
      </div>
      <div className="grid gap-5 md:grid-cols-2">
        <Panel className="p-5" >
          <form id="novo-usuario" className="scroll-mt-24 space-y-3" onSubmit={(event) => {
            event.preventDefault();
            const form = event.currentTarget;
            const data = new FormData(form);
            change.mutate({ path: '/admin/credentials', method: 'POST', body: {
              username: data.get('username'), name: data.get('name'), password: data.get('password'),
            } }, { onSuccess: () => form.reset() });
          }}>
            <h2 className="font-semibold">Cadastrar login</h2>
            <label className="block text-sm">Usuário<input name="username" required minLength={3} maxLength={64} pattern="[a-zA-Z0-9._\-]{3,64}" autoComplete="off" className={fieldClass} /></label>
            <label className="block text-sm">Nome de exibição<input {...nameField} maxLength={120} /></label>
            <label className="block text-sm">Senha<input type="password" name="password" required minLength={12} maxLength={128} autoComplete="new-password" className={fieldClass} /></label>
            <p className="text-xs text-muted">Use pelo menos 12 caracteres.</p>
            <Button type="submit" variant="primary" disabled={change.isPending}>Adicionar usuário</Button>
          </form>
        </Panel>
        <Panel className="p-5">
          <form className="space-y-3" onSubmit={(event) => {
            event.preventDefault();
            const form = event.currentTarget;
            const data = new FormData(form);
            change.mutate({ path: '/admin/companies', method: 'POST', body: { cnpj: data.get('cnpj'), name: data.get('name') } }, { onSuccess: () => form.reset() });
          }}>
            <h2 className="font-semibold">Cadastrar empresa</h2>
            <label className="block text-sm">CNPJ<input name="cnpj" required maxLength={32} className={fieldClass} /></label>
            <label className="block text-sm">Nome da empresa<input {...nameField} maxLength={160} /></label>
            <Button type="submit" variant="primary" disabled={change.isPending}>Adicionar empresa</Button>
          </form>
        </Panel>
      </div>
      <Panel className="overflow-hidden">
        <div className="space-y-3 border-b border-rule p-5">
          <h2 className="font-semibold">Acesso por usuário</h2>
          <div className="flex flex-col gap-3 md:flex-row md:items-end">
            <label className="block text-sm md:w-72">Usuário
              <select className={fieldClass} value={user?.id ?? ''} onChange={(event) => {
                setSelected(event.target.value);
                setConfirmDelete(false);
              }}>
                <option value="">Selecione um usuário</option>
                {directory.data.users.filter((item) => !item.administrator)
                  .map((item) => <option value={item.id} key={item.id}>{item.name}</option>)}
              </select>
            </label>
            <CompanySearchField value={companyTerm} onChange={setCompanyTerm} label="Pesquisar empresa nos acessos" className="md:w-80" />
            {user && <p className="text-sm text-muted md:ml-auto">{grants.size} de {directory.data.companies.length} empresas liberadas</p>}
          </div>
          {!user && <p className="text-sm text-muted">Selecione um operador para conceder ou revogar o acesso a cada empresa. Administradores enxergam todas.</p>}
        </div>
        {companies.length ? <ul className="max-h-[32rem] divide-y divide-rule overflow-y-auto">
          {companies.map((item) => (
            <li className="flex flex-wrap items-center justify-between gap-2 px-5 py-2.5" key={item.id}>
              <span className="min-w-0"><span className="font-medium text-ink">{item.name}</span>
                <span className="ml-2 font-mono text-xs text-muted">{formatCnpj(item.cnpj)}</span></span>
              {user && <Button disabled={change.isPending} variant={grants.has(item.id) ? 'secondary' : 'primary'} onClick={() => change.mutate({
                path: `/admin/users/${user.id}/companies/${item.id}`,
                method: grants.has(item.id) ? 'DELETE' : 'PUT',
              })}>{grants.has(item.id) ? 'Revogar acesso' : 'Conceder acesso'}</Button>}
            </li>
          ))}
        </ul> : <EmptyState title={companyTerm ? 'Nenhuma empresa encontrada' : 'Nenhum CNPJ cadastrado'} />}
        {user && <div className="border-t border-rule p-5">
          {confirmDelete ? <div className="space-y-2">
            <p>Remover {user.name} do Fiscal Audit? Os CNPJs continuarão cadastrados.</p>
            <Button disabled={change.isPending} onClick={() => change.mutate({ path: `/admin/users/${user.id}`, method: 'DELETE' }, {
              onSuccess: () => { setSelected(''); setConfirmDelete(false); },
            })}>Confirmar remoção</Button>{' '}
            <Button onClick={() => setConfirmDelete(false)}>Cancelar</Button>
          </div> : <Button onClick={() => setConfirmDelete(true)}>Remover usuário</Button>}
        </div>}
      </Panel>
    </div>
  );
}

function CompanyAuditPage({ session }: { session: Session }) {
  const { id } = useParams();
  const companies = useAssignedCompanies(session);
  const selected = companies.data?.find((item) => item.id === id);
  if (companies.isPending) return <p role="status">Carregando empresa…</p>;
  if (companies.isError) return <p role="alert">{companies.error.message}</p>;
  if (!selected) return <PageHeader title="Empresa indisponível" />;
  return <>
    <Link to="/empresas" className="mb-3 inline-block text-sm text-brand hover:underline">Voltar a Empresas</Link>
    <PageHeader title={selected.name} description={formatCnpj(selected.cnpj)} />
    <AuditForm session={session} companyId={selected.id} />
    <AuditHistory session={session} companyId={selected.id} />
    <NfeSearchSection session={session} companyId={selected.id} />
  </>;
}

const certificateSlots = [
  { slot: 'pj', field: 'pj', title: 'Certificado do escritório — PJ (e-CNPJ)' },
  { slot: 'pf', field: 'pf', title: 'Certificado do escritório — PF (e-CPF)' },
] as const;

/** Mensagem do servidor para a recusa do certificado; nunca contém a senha. */
async function certificateError(response: Response): Promise<string> {
  if (response.status === 400) {
    const body = await response.json().catch(() => null) as { motivo?: string } | null;
    return body?.motivo ?? 'Confira o arquivo e a senha do certificado.';
  }
  if (response.status === 413) return 'Arquivo grande demais. Um certificado A1 tem poucos KB; confira se escolheu o arquivo certo.';
  if (response.status === 401) return 'Sua sessão expirou. Entre novamente e repita o envio.';
  if (response.status === 403) return 'Somente administradores podem cadastrar certificados.';
  if (response.status === 502 || response.status === 503) return 'O cofre de certificados (OpenBao) não respondeu. Confira se ele está aberto e tente de novo.';
  return `O servidor recusou o envio (HTTP ${response.status}).`;
}

function OfficeCertificates({ session }: { session: Session }) {
  const client = useQueryClient();
  const queryKey = ['access', 'office-certificates', session.id];
  const state = useQuery({ queryKey, queryFn: () => read('/admin/certificates', officeCertificatesSchema), retry: false });
  const [now] = useState(() => Date.now());
  const upload = useMutation({
    mutationFn: async ({ slot, form }: { slot: string; form: HTMLFormElement }) => {
      const file = form.querySelector<HTMLInputElement>('input[name="file"]')?.files?.[0];
      const password = form.querySelector<HTMLInputElement>('input[name="password"]')?.value;
      if (!file || !password) throw new Error('Escolha o arquivo .pfx e informe a senha.');
      const data = new FormData();
      data.append('file', file);
      data.append('password', password);
      const renewal = form.querySelector<HTMLInputElement>('input[name="renewal"]')?.files?.[0];
      if (renewal) data.append('renewal', renewal);
      let response: Response;
      try {
        response = await fetch(`/api/v1/access/admin/certificates/${slot}`, { method: 'PUT', body: data, headers: { [session.csrfHeader]: session.csrfToken } });
      } catch {
        throw new Error('Sem conexão com o servidor do Fiscal Audit. Confira se a API está em execução.');
      }
      if (!response.ok) throw new Error(await certificateError(response));
      form.reset();
    },
    onSuccess: () => Promise.all([
      client.invalidateQueries({ queryKey }),
      client.invalidateQueries({ queryKey: ['access', 'audit'] }),
    ]),
  });
  const failedSlot = upload.isError ? upload.variables.slot : null;
  const savedSlot = upload.isSuccess ? upload.variables.slot : null;
  return <section id="certificados" aria-label="Certificados do escritório" className="mt-5 scroll-mt-24"><Panel className="space-y-4 p-5">
    <div>
      <h2 className="font-semibold">Certificados do escritório</h2>
      <p className="text-sm text-muted">Usados por procuração para consultar o Ambiente Nacional de todas as empresas. A auditoria tenta o PJ e, se a empresa não tiver procuração para ele, o PF.
        Envie o arquivo A1 com a chave privada (.pfx ou .p12). O .cer sozinho não serve, porque não tem a chave; ele só completa um .pfx vencido cuja renovação manteve a mesma chave.</p>
    </div>
    {state.isPending && <p role="status">Consultando o cofre…</p>}
    {state.isError && <p role="alert">Não foi possível consultar o cofre de certificados.</p>}
    {state.data && !state.data.configured && <p role="alert">O servidor está sem acesso ao cofre (OpenBao). Rode scripts/powershell/Initialize-OpenBaoAppRole.ps1 e reinicie a API.</p>}
    <div className="grid gap-4 md:grid-cols-2">
      {certificateSlots.map(({ slot, field, title }) => {
        const current = state.data?.[field];
        const until = current ? new Date(current.expiresAt) : null;
        const expired = until ? until.getTime() < now : false;
        const busy = upload.isPending && upload.variables.slot === slot;
        return <form key={slot} className="space-y-3 rounded-md border border-rule p-3" aria-busy={busy} onSubmit={(event) => {
          event.preventDefault();
          if (state.data?.configured) upload.mutate({ slot, form: event.currentTarget });
        }}>
          <h3 className="text-sm font-semibold">{title}</h3>
          {current && until ? <div className="space-y-1 text-sm">
            <p className="break-words">{current.subject}</p>
            <p className={expired ? 'text-missing' : 'text-matched'}>{expired ? 'Vencido em ' : 'Válido até '}{until.toLocaleDateString('pt-BR', { timeZone: 'America/Sao_Paulo' })}</p>
          </div> : <p className="text-sm text-muted">Nenhum certificado cadastrado.</p>}
          <label className="block text-sm">Arquivo (.pfx ou .p12)
            <input type="file" name="file" accept=".pfx,.p12" required disabled={!state.data?.configured} className={fieldClass} />
          </label>
          <label className="block text-sm">Senha do certificado
            <input type="password" name="password" autoComplete="new-password" required maxLength={256} disabled={!state.data?.configured} className={fieldClass} />
          </label>
          <label className="block text-sm">Certificado renovado (.cer), opcional
            <input type="file" name="renewal" accept=".cer,.crt,.pem,.der,.p7b" disabled={!state.data?.configured} className={fieldClass} />
            <span className="text-xs text-muted">Use quando o .pfx está vencido e a renovação manteve a mesma chave: a aplicação confere a chave e junta os dois. Aceita .cer, .crt, .pem e .p7b.</span>
          </label>
          <Button variant="primary" type="submit" disabled={!state.data?.configured || upload.isPending}>{busy ? 'Enviando…' : current ? 'Substituir' : 'Enviar certificado'}</Button>
          <div aria-live="polite">
            {failedSlot === slot && <p role="alert" className="rounded-md bg-missing-tint px-3 py-2 text-sm text-missing">{upload.error?.message}</p>}
            {savedSlot === slot && <p role="status" className="text-sm text-matched">Certificado salvo no cofre.</p>}
          </div>
        </form>;
      })}
    </div>
  </Panel></section>;
}
function RunSummary({ run, companyId }: { run: AuditRun; companyId: string }) {
  const s = run.summary;
  const breakdown = run.status === 'CONCLUIDA' || run.status === 'CONCLUIDA_COM_AVISOS' || run.status === 'INCONCLUSIVA' ? breakdownFromRun(run) : null;
  const done = run.status !== 'EM_EXECUCAO';
  return <div className="space-y-4 border-t border-rule pt-4 text-sm">
    <p><strong>{auditStatus[run.status]}</strong> · {scopeLabel(run)} · mês {monthLabel(run.month)} · iniciada {dateTime(run.startedAt)}{run.finishedAt ? ` · concluída ${dateTime(run.finishedAt)}` : ''}</p>
    {run.message && <p role={run.status === 'FALHOU' || run.status === 'INCONCLUSIVA' ? 'alert' : undefined} className="text-review">{run.message}</p>}
    {breakdown && <AuditDonut breakdown={breakdown} provisional={run.status === 'INCONCLUSIVA'} />}
    {s && <dl className="grid grid-cols-2 gap-3 sm:grid-cols-4">
      {([['Ambiente Nacional', s.adn, ''], ['SIEG', s.sieg, ''], ['Conferem', Math.max(0, s.matched - s.divergent), 'text-matched'],
        ['Faltam no SIEG', s.missing, s.missing ? 'text-missing' : ''], ['Valores divergentes', s.divergent, s.divergent ? 'text-review' : ''],
        ['Só no SIEG', s.onlySieg, s.onlySieg ? 'text-review' : '']] as const).map(([label, value, tone]) =>
        <div key={label} className="rounded-md border border-rule p-3"><dt className="text-muted">{label}</dt><dd className={cx('num text-xl font-semibold text-ink', tone)}>{value}</dd></div>)}
    </dl>}
    {s && <RunValues adnValue={s.adnValue} siegValue={s.siegValue} />}
    {done && <div className="flex flex-wrap gap-4">
      <Link to={`/empresas/${companyId}/auditorias/${run.id}`} className="font-medium text-brand hover:underline">Ver notas desta auditoria</Link>
      <a href={pdfHref(companyId, run.id)} download className="font-medium text-brand hover:underline">Baixar relatório da auditoria (PDF)</a>
      {hasNationalReport(run) && <a href={nationalReportHref(companyId, run.id)} download className="font-medium text-brand hover:underline">Baixar relatório do Ambiente Nacional (PDF)</a>}
    </div>}
  </div>;
}
function AuditForm({ session, companyId }: { session: Session; companyId: string }) {
  const path = `/companies/${companyId}/audit`;
  const client = useQueryClient();
  const queryKey = ['access', 'audit', session.id, companyId];
  const audit = useQuery({ queryKey, queryFn: () => read(path, auditStateSchema),
    refetchInterval: (query) => query.state.data?.run?.status === 'EM_EXECUCAO' ? 5000 : false,
  });
  const start = useMutation({
    mutationFn: async ({ modelos, ...input }: { month: string; papel: string; base: string; modelos: string }) => {
      const headers = { [session.csrfHeader]: session.csrfToken, 'Content-Type': 'application/json' };
      // Só NF-e: rota própria da pesquisa. NFS-e (com ou sem NF-e): a auditoria; com NF-e, ela entra na fila do worker.
      if (modelos === 'NFE55') {
        await request(`/companies/${companyId}/nfe`, { method: 'POST', body: JSON.stringify({ month: input.month, papel: input.papel }), headers });
      } else {
        await request(path, { method: 'POST', body: JSON.stringify(modelos === 'AMBOS' ? { ...input, modelos } : input), headers });
      }
    },
    onSettled: () => Promise.all([client.invalidateQueries({ queryKey }), client.invalidateQueries({ queryKey: ['access', 'history', companyId] }),
      client.invalidateQueries({ queryKey: ['access', 'overview'] }), client.invalidateQueries({ queryKey: ['access', 'nfe'] }),
      client.invalidateQueries({ queryKey: ['access', 'nfe-history'] })]),
  });
  const current = new Intl.DateTimeFormat('sv-SE', { timeZone: 'America/Sao_Paulo', year: 'numeric', month: '2-digit' }).format(new Date());
  const run = audit.data?.run;
  return <Section title="Auditoria fiscal" description="NFS-e: compara nota a nota o Ambiente Nacional com o SIEG. NF-e (modelo 55): lista as notas guardadas no SIEG com a situação de cada uma. Somente leitura: nada é enviado, manifestado ou excluído.">
    <Panel className="space-y-4 p-5">
      <form className="space-y-4" onSubmit={(event) => {
        event.preventDefault();
        const data = new FormData(event.currentTarget);
        const [month, papel, base, modelos] = ['month', 'papel', 'base', 'modelos'].map((k) => data.get(k));
        if (typeof month === 'string' && typeof papel === 'string' && typeof base === 'string' && typeof modelos === 'string') {
          start.mutate({ month, papel, base, modelos });
        }
      }}>
        <div className="flex flex-wrap items-start gap-6">
          <label className="block text-sm">Mês<input type="month" name="month" required max={current} defaultValue={current} className={fieldClass} /></label>
          <fieldset className="text-sm">
            <legend className="mb-1">Notas</legend>
            <div className="flex flex-wrap gap-x-4 gap-y-1">
              {([['AMBOS', 'NFS-e e NF-e', 'serviço e produto (modelo 55); a NF-e roda depois da NFS-e'], ['NFSE', 'Só NFS-e', 'notas de serviço'],
                ['NFE55', 'Só NF-e', 'notas de produto, modelo 55']] as const).map(([value, label, hint]) =>
                <label key={value} className="inline-flex items-center gap-1.5" title={hint}>
                  <input type="radio" name="modelos" value={value} defaultChecked={value === 'AMBOS'} />{label}</label>)}
            </div>
          </fieldset>
          <fieldset className="text-sm">
            <legend className="mb-1">Tipo de nota</legend>
            <div className="flex flex-wrap gap-x-4 gap-y-1">
              {([['EMITIDAS', 'Emitidas', 'a empresa é a prestadora'], ['RECEBIDAS', 'Recebidas', 'a empresa é a tomadora'],
                ['AMBAS', 'Ambas', 'uma auditoria para cada tipo']] as const).map(([value, label, hint]) =>
                <label key={value} className="inline-flex items-center gap-1.5" title={hint}>
                  <input type="radio" name="papel" value={value} defaultChecked={value === 'EMITIDAS'} />{label}</label>)}
            </div>
          </fieldset>
          <fieldset className="text-sm">
            <legend className="mb-1">Período da NFS-e por</legend>
            <div className="flex flex-wrap gap-x-4 gap-y-1">
              <label className="inline-flex items-center gap-1.5"><input type="radio" name="base" value="COMPETENCIA" defaultChecked />Competência (como o Portal Nacional)</label>
              <label className="inline-flex items-center gap-1.5"><input type="radio" name="base" value="EMISSAO" />Data de emissão</label>
            </div>
          </fieldset>
        </div>
        <div className="flex flex-wrap items-center gap-3">
          <Button type="submit" variant="primary" disabled={!audit.data?.available || start.isPending || run?.status === 'EM_EXECUCAO'}>Iniciar auditoria</Button>
          <p className="text-xs text-muted">A NF-e é sempre pelo mês de emissão e o resultado aparece mais abaixo. A consulta às SEFAZ e a NFC-e ainda não estão integradas.</p>
        </div>
      </form>
      {audit.isPending && <p role="status">Verificando disponibilidade…</p>}
      {audit.isError && <p role="alert">{audit.error.message}</p>}
      {audit.data && !audit.data.available && <p role="alert" className="text-sm">{audit.data.reason}</p>}
      {start.isError && <p role="alert">{start.error instanceof AccessError && start.error.status === 409
        ? 'Já existe uma auditoria ou pesquisa em execução. Aguarde e tente novamente.'
        : start.error instanceof AccessError && start.error.status === 503 ? 'O worker não está disponível no servidor para este tipo de nota.' : start.error.message}</p>}
      {run?.status === 'EM_EXECUCAO' && <p role="status" className="text-sm">Lendo o Ambiente Nacional e o SIEG. Isso leva alguns minutos; pode sair desta página.</p>}
      {run && <RunSummary run={run} companyId={companyId} />}
    </Panel>
  </Section>;
}

function AuditHistory({ session, companyId }: { session: Session; companyId: string }) {
  const history = useQuery({ queryKey: ['access', 'history', companyId, session.id],
    queryFn: () => read(`/companies/${companyId}/audits`, z.array(runSchema)), refetchInterval: 10000 });
  if (!history.data?.length) return null;
  return <Section title="Histórico de auditorias">
    <Panel>
      <table className="w-full text-sm">
        <thead><tr className="text-left text-muted"><th className="p-3">Mês</th><th className="p-3">Tipo</th><th className="p-3">Iniciada</th><th className="p-3">Situação</th><th className="p-3">Faltam no SIEG</th><th className="p-3"></th></tr></thead>
        <tbody className="divide-y divide-rule">
          {history.data.map((run) => <tr key={run.id}>
            <td className="p-3">{monthLabel(run.month)}</td>
            <td className="p-3">{scopeLabel(run)}</td>
            <td className="p-3">{dateTime(run.startedAt)}</td>
            <td className="p-3">{auditStatus[run.status]}</td>
            <td className="p-3">{run.summary?.missing ?? '—'}</td>
            <td className="p-3">{run.status !== 'EM_EXECUCAO' && <Link className="text-brand hover:underline" to={`/empresas/${companyId}/auditorias/${run.id}`}>Abrir</Link>}</td>
          </tr>)}
        </tbody>
      </table>
    </Panel>
  </Section>;
}

const situationTone: Record<NoteSituation, string> = {
  CONFERE: 'text-matched', FALTA_NO_SIEG: 'text-missing font-semibold', CANCELADA_FORA_DO_SIEG: 'text-muted',
  DIVERGENTE: 'text-review font-semibold', SO_NO_SIEG: 'text-review font-semibold',
};
type NoteFilter = 'PROBLEMAS' | 'TODAS' | NoteSituation;
const filterSituations: NoteFilter[] = ['PROBLEMAS', 'FALTA_NO_SIEG', 'DIVERGENTE', 'SO_NO_SIEG', 'CONFERE', 'CANCELADA_FORA_DO_SIEG', 'TODAS'];

/** Resumo do relatório no formato do Portal Nacional (mesmos blocos), com os valores dos XMLs do ADN. */
function NationalSummary({ report, recebidas }: { report: NationalReport; recebidas: boolean }) {
  const r = report.resumo;
  const blocks: [string, [string, string | undefined][]][] = [
    ['Totais', [['Valor dos serviços', r.totais.vServ], ['Total retido', r.totais.vTotalRet], ['Descontos e deduções', r.totais.descontos], ['Valor líquido', r.totais.vLiq]]],
    ['Retenções', [['Contribuição previdenciária', r.retencoes.vRetCP], ['IRRF', r.retencoes.vRetIRRF], ['CSLL', r.retencoes.vRetCSLL], ['ISSQN retido', r.retencoes.issqnRetido]]],
    ['Impostos', [['ISSQN não retido', r.impostos.issqnNaoRetido], ['PIS/COFINS', r.impostos.pisCofins], ['IBS UF', r.impostos.vIBSUF],
      ['IBS Município', r.impostos.vIBSMun], ['CBS', r.impostos.vCBS], ['Total IBS/CBS', r.impostos.totalIbsCbs]]],
  ];
  return <Section title={`Relatório do Ambiente Nacional · notas ${recebidas ? 'recebidas' : 'emitidas'}`}
    description={`${r.quantidade} nota(s) no Ambiente Nacional${r.quantidadeCanceladas ? `, ${r.quantidadeCanceladas} cancelada(s) fora dos totais` : ''}. Valores somados dos XMLs originais, nos mesmos blocos do relatório do portal.`}>
    <Panel className="grid gap-5 p-5 sm:grid-cols-3">
      {blocks.map(([title, rows]) => <div key={title}>
        <h3 className="mb-2 text-xs font-semibold uppercase tracking-wide text-muted">{title}</h3>
        <dl className="space-y-1 text-sm">{rows.map(([label, value]) =>
          <div key={label} className="flex justify-between gap-3"><dt className="text-muted">{label}</dt><dd className="num text-ink">{money(value ?? '0')}</dd></div>)}</dl>
      </div>)}
    </Panel>
  </Section>;
}

function AuditDetailPage({ session }: { session: Session }) {
  const { id, run } = useParams();
  const [params] = useSearchParams();
  const initial = params.get('filtro');
  const [filter, setFilter] = useState<NoteFilter>(filterSituations.includes(initial as NoteFilter) ? initial as NoteFilter : 'PROBLEMAS');
  const [search, setSearch] = useState('');
  const detail = useQuery({ queryKey: ['access', 'audit-detail', session.id, id, run],
    queryFn: () => read(`/companies/${id}/audits/${run}`, detailSchema) });
  if (detail.isPending) return <p role="status">Carregando auditoria…</p>;
  if (detail.isError) return <><p role="alert">{detail.error.message}</p><Button onClick={() => void detail.refetch()}>Tentar de novo</Button></>;
  const d = detail.data;
  const notes = d.notas ?? [];
  const recebidas = d.execucao.papel === 'RECEBIDAS';
  const count = (s: NoteSituation) => notes.filter((n) => n.situacao === s).length;
  const pending = count('FALTA_NO_SIEG') + count('DIVERGENTE') + count('SO_NO_SIEG');
  const term = search.trim().toLowerCase();
  const visible = notes.filter((n) => (filter === 'TODAS' ? true
    : filter === 'PROBLEMAS' ? n.situacao !== 'CONFERE' && n.situacao !== 'CANCELADA_FORA_DO_SIEG' : n.situacao === filter)
    && (!term || [n.numero, n.chave, n.tomador, n.prestador, ...n.detalhes].some((v) => v?.toLowerCase().includes(term))));
  const label: Record<NoteFilter, string> = { PROBLEMAS: `Pendências (${pending})`, TODAS: `Todas (${notes.length})`,
    FALTA_NO_SIEG: `Faltam no SIEG (${count('FALTA_NO_SIEG')})`, DIVERGENTE: `Divergentes (${count('DIVERGENTE')})`,
    SO_NO_SIEG: `Só no SIEG (${count('SO_NO_SIEG')})`, CONFERE: `Conferem (${count('CONFERE')})`,
    CANCELADA_FORA_DO_SIEG: `Canceladas (${count('CANCELADA_FORA_DO_SIEG')})` };
  const breakdown = notes.length ? breakdownFromNotes(notes) : breakdownFromRun(d.execucao);
  const selected: BreakdownKey | null = filter === 'FALTA_NO_SIEG' ? 'missing' : filter === 'CONFERE' ? 'ok'
    : filter === 'CANCELADA_FORA_DO_SIEG' ? 'cancelled' : filter === 'PROBLEMAS' ? null : null;
  const done = d.execucao.status !== 'EM_EXECUCAO';
  return <>
    <Link to={`/empresas/${id}`} className="mb-3 inline-block text-sm text-brand hover:underline">Voltar à empresa</Link>
    <PageHeader title={`Auditoria ${monthLabel(d.execucao.month)} · ${scopeLabel(d.execucao)}`}
      description={`${auditStatus[d.execucao.status]} · iniciada ${dateTime(d.execucao.startedAt)} · concluída ${dateTime(d.execucao.finishedAt)}`}
      aside={done && id && run ? <div className="flex flex-wrap gap-2">
        <a href={pdfHref(id, run)} download className="inline-flex items-center rounded-md bg-brand px-3 py-1.5 text-sm font-medium text-white hover:bg-brand-strong">Relatório da auditoria (PDF)</a>
        {d.relatorioNacional && <a href={nationalReportHref(id, run)} download className="inline-flex items-center rounded-md border border-brand px-3 py-1.5 text-sm font-medium text-brand hover:bg-brand/5">Relatório do Ambiente Nacional (PDF)</a>}
      </div> : undefined} />
    {d.execucao.status === 'INCONCLUSIVA' && <Panel className="mt-5 p-4"><p role="alert"><strong>Resultado provisório.</strong> Uma das fontes não foi lida por completo, então as diferenças abaixo podem não ser reais.</p>
      <ul className="mt-2 list-disc pl-5 text-sm">{(d.resultado?.motivosInconclusiva ?? []).map((m) => <li key={m}>{m}</li>)}</ul></Panel>}
    {d.execucao.status === 'FALHOU' && <Panel className="mt-5 p-4"><p role="alert">{d.execucao.message ?? 'A execução falhou.'}</p></Panel>}
    <div className="mt-5 grid gap-4 lg:grid-cols-[minmax(0,1fr)_minmax(0,1fr)]">
      <Panel className="p-5"><h2 className="mb-3 text-sm font-semibold text-ink">Situação das notas</h2>
        {breakdown ? <AuditDonut breakdown={breakdown} provisional={d.execucao.status === 'INCONCLUSIVA'} selected={selected}
          onSelect={(k) => setFilter(k === 'review' ? 'PROBLEMAS' : situationsFor[k][0] ?? 'TODAS')} />
          : <EmptyState title="Sem notas para exibir" />}</Panel>
      <Panel className="p-5"><h2 className="mb-3 text-sm font-semibold text-ink">Valores somados</h2>
        {d.totais ? <TotalsTable totals={d.totais} /> : <RunValues adnValue={d.execucao.summary?.adnValue} siegValue={d.execucao.summary?.siegValue} />}
        <div className="mt-4 grid gap-2 border-t border-rule pt-3 text-sm sm:grid-cols-2">
          {([['Ambiente Nacional', d.ambienteNacional], ['SIEG', d.sieg]] as const).map(([name, src]) =>
            <p key={name}><span className="font-medium text-ink">{name}: </span>
              <span className={src?.completo ? 'text-matched' : 'text-review'}>{!src ? 'sem dados' : src.completo ? 'lido por completo' : `incompleto — ${src.motivoIncompleto ?? ''}`}</span></p>)}
        </div>
      </Panel>
    </div>
    {d.relatorioNacional && <NationalSummary report={d.relatorioNacional} recebidas={d.execucao.papel === 'RECEBIDAS'} />}
    {d.avisos && d.avisos.length > 0 && <Section title="Avisos da auditoria">
      <Panel className="p-4"><ul className="space-y-1 text-sm">{d.avisos.map((a) => <li key={a} className={a.startsWith('AVISO') ? 'text-review' : 'text-muted'}>{a}</li>)}</ul></Panel>
    </Section>}
    <Section title="Notas" description="Comparação nota a nota pela chave de acesso. Valores do XML do Ambiente Nacional.">
      <div className="mb-3 flex flex-wrap items-end gap-2">
        <div className="flex flex-wrap gap-2" aria-label="Filtrar notas">
          {filterSituations.filter((k) => k !== 'CANCELADA_FORA_DO_SIEG' || count('CANCELADA_FORA_DO_SIEG') > 0).map((key) =>
            <Button key={key} variant={filter === key ? 'primary' : 'secondary'} onClick={() => setFilter(key)} aria-pressed={filter === key}>{label[key]}</Button>)}
        </div>
        <label className="ml-auto block text-sm">Buscar nota<input type="search" value={search} onChange={(e) => setSearch(e.target.value)}
          placeholder={recebidas ? 'Número, chave ou prestador' : 'Número, chave ou tomador'} className="w-64 rounded-md border border-rule bg-surface px-3 py-1.5 text-sm" /></label>
      </div>
      <Panel className="overflow-x-auto">
        {visible.length === 0 ? <EmptyState title={term ? 'Nenhuma nota encontrada na busca' : filter === 'PROBLEMAS' ? 'Nenhuma pendência nesta auditoria' : 'Nenhuma nota neste filtro'} /> :
        <table className="w-full text-sm">
          <thead><tr className="text-left text-xs text-muted"><th className="p-3 font-medium">Nº</th><th className="p-3 font-medium">Emissão</th>
            <th className="p-3 text-right font-medium">Valor do serviço</th><th className="p-3 text-right font-medium">Valor líquido</th>
            <th className="p-3 font-medium">{recebidas ? 'Prestador' : 'Tomador'}</th><th className="p-3 font-medium">Situação</th><th className="p-3 font-medium">Chave de acesso</th></tr></thead>
          <tbody className="divide-y divide-rule">
            {visible.map((n) => <tr key={n.chave} className="align-top">
              <td className="p-3 font-medium text-ink">{n.numero ?? '—'}</td>
              <td className="p-3 whitespace-nowrap">{dateLabel(n.emissao)}</td>
              <td className="num p-3 text-right">{money(n.valorServico)}</td>
              <td className="num p-3 text-right">{money(n.valorLiquido)}</td>
              <td className="p-3 whitespace-nowrap">{taxId(recebidas ? n.prestador ?? null : n.tomador)}</td>
              <td className={`p-3 ${situationTone[n.situacao]}`}>{noteSituation[n.situacao]}
                {n.canceladaNoAdn && n.situacao !== 'CANCELADA_FORA_DO_SIEG' && <p className="text-xs font-normal text-muted">Cancelada no Ambiente Nacional</p>}
                {n.detalhes.map((x) => <p key={x} className="text-xs font-normal text-muted">{x}</p>)}
                {n.confirmacaoPorChave && <p className="text-xs font-normal text-muted">{n.confirmacaoPorChave === 'ENCONTRADA_POR_CHAVE' ? 'Encontrada no SIEG ao buscar pela chave' : n.confirmacaoPorChave === 'AUSENTE_CONFIRMADA' ? 'Ausência confirmada pela chave' : 'Busca pela chave sem resposta'}</p>}
              </td>
              <td className="p-3 break-all font-mono text-xs text-muted">{n.chave}</td>
            </tr>)}
          </tbody>
          <tfoot><tr className="text-sm"><th scope="row" colSpan={2} className="p-3 text-left font-medium text-muted">{visible.length} {visible.length === 1 ? 'nota' : 'notas'} neste filtro</th>
            <td className="num p-3 text-right font-semibold text-ink">{money(sumValues(visible.map((n) => n.valorServico)))}</td>
            <td className="num p-3 text-right font-semibold text-ink">{money(sumValues(visible.map((n) => n.valorLiquido)))}</td><td colSpan={3} /></tr></tfoot>
        </table>}
      </Panel>
    </Section>
  </>;
}

/** Soma exata de valores decimais em texto (em centavos), para o rodapé da tabela filtrada. */
function sumValues(values: (string | null)[]): string {
  let cents = 0n;
  for (const v of values) {
    if (!v) continue;
    const [int = '0', frac = ''] = v.replace('-', '').split('.');
    const units = BigInt(int + frac.padEnd(2, '0').slice(0, 2));
    cents += v.startsWith('-') ? -units : units;
  }
  const negative = cents < 0n;
  const digits = (negative ? -cents : cents).toString().padStart(3, '0');
  return `${negative ? '-' : ''}${digits.slice(0, -2)}.${digits.slice(-2)}`;
}
function LoginForm() {
  const form = useQuery({ queryKey: ['access', 'login'], queryFn: () => read('/login', loginFormSchema), retry: false });
  const status = new URLSearchParams(useLocation().search).get('login');
  return <>
    {status === 'erro' && <p role="alert">O login não foi concluído. Tente novamente.</p>}
    {status === 'limite' && <p role="alert">Muitas tentativas. Aguarde um minuto e tente novamente.</p>}
    {form.isPending && <p role="status">Preparando login…</p>}
    {form.isError && <><p role="alert">{form.error.message}</p><Button onClick={() => void form.refetch()}>Tentar de novo</Button></>}
    {form.data && <form action={`${base}/login`} method="post" className="space-y-3">
      <input type="hidden" name={form.data.csrfParameter} value={form.data.csrfToken} />
      <label className="block text-sm">Usuário<input name="username" autoComplete="username" required maxLength={64} className={fieldClass} /></label>
      <label className="block text-sm">Senha<input name="password" type="password" autoComplete="current-password" required maxLength={128} className={fieldClass} /></label>
      <Button variant="primary" type="submit" className="w-full">Entrar</Button>
    </form>}
    <a href="/oauth2/authorization/keycloak" className="inline-block text-sm font-medium text-brand hover:underline">Entrar com conta do escritório</a>
  </>;
}

function AccessPage() {
  const location = useLocation();
  const session = useQuery({
    queryKey: ['access', 'session'], queryFn: () => read('/session', sessionSchema),
    retry: false, refetchOnWindowFocus: true,
  });
  const identity = session.data;
  const logout = identity && <form action={base + '/logout'} method="post">
    <input type="hidden" name={identity.csrfParameter} value={identity.csrfToken} />
    <Button type="submit">Sair</Button>
  </form>;

  if (location.pathname === '/acesso') return <Navigate to={{ pathname: '/', search: location.search }} replace />;

  if (session.isSuccess && identity?.active) return (
      <Routes>
        <Route element={<AppShell identity={{ userName: identity.userName ?? 'Usuário', administrator: identity.administrator, logout }} />}>
          <Route index element={<DashboardPage session={identity} userName={identity.userName ?? 'Usuário'} />} />
          <Route path="empresas" element={<><PageHeader title="Empresas" description="Pesquise pelo nome ou CNPJ e abra a empresa para auditar uma competência." /><CompaniesPage session={identity} /></>} />
          <Route path="empresas/:id" element={<CompanyAuditPage session={identity} />} />
          <Route path="empresas/:id/auditorias/:run" element={<AuditDetailPage session={identity} />} />
          <Route path="empresas/:id/nfe/:run" element={<NfeDetailPage session={identity} />} />
          <Route path="auditorias" element={<><PageHeader title="Auditorias" description="Resultado da última auditoria de cada empresa: NFS-e do Ambiente Nacional comparadas com o SIEG, nota a nota." /><PortfolioOverview session={identity} /></>} />
          <Route path="integracoes" element={<><PageHeader title="Integrações" description="Fontes consultadas, modo de operação e certificados." />
            <IntegrationsPage session={identity} />
            {identity.administrator && <OfficeCertificates session={identity} />}</>} />
          {identity.administrator && <Route path="automacoes" element={<><PageHeader title="Automações" description="Auditoria periódica de todas as empresas, executada pelo servidor em segundo plano." /><AutomationPage session={identity} /></>} />}
          {identity.administrator && <Route path="usuarios" element={<><PageHeader title="Usuários e acessos" description="Logins, empresas cadastradas e quais CNPJs cada operador enxerga." /><Administration session={identity} /></>} />}
          {fiscalModules.map(({ path, title, description, page: Page }) => (
            <Route key={path} path={path} element={<><PageHeader title={title} description={description} /><Page session={identity} /></>} />
          ))}
          <Route path="*" element={<Navigate to="/" replace />} />
        </Route>
      </Routes>
  );

  return (
    <main className="grid min-h-screen place-items-center px-5 py-8">
      <Panel className="w-full max-w-sm space-y-4 p-7">
        <PageHeader title="Fiscal Audit" />
        {session.isPending ? <p role="status">Verificando sessão…</p> : null}
        {session.isError && (session.error instanceof AccessError && session.error.status === 401
          ? <LoginForm />
          : <><p role="alert">{session.error.message}</p><Button onClick={() => void session.refetch()}>Tentar de novo</Button></>)}
        {session.isSuccess && identity && !identity.active && <>
          <p role="alert">Este usuário está sem acesso. Consulte o administrador.</p>
          {logout}
        </>}
      </Panel>
    </main>
  );
}

export function AccessApp() {
  const [client] = useState(createQueryClient);
  return <QueryClientProvider client={client}><BrowserRouter><AccessPage /></BrowserRouter></QueryClientProvider>;
}
