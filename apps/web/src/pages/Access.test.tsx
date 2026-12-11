import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, expect, it, vi } from 'vitest';
import { AccessApp } from './Access';

const actor = 'ae3b40fb-b096-49be-9b1b-bdc106ae8e55';
const company = '65443e9b-1de7-44f9-9e3f-64af5d60edd1';

afterEach(() => {
  vi.unstubAllGlobals();
  window.history.replaceState({}, '', '/');
});

it('offers Keycloak login to unauthenticated visitors without loading companies', async () => {
  const fetcher = backend({
    'GET /api/v1/access/session': () => new Response(null, { status: 401 }),
    'GET /api/v1/access/login': () => Response.json({ csrfParameter: '_csrf', csrfToken: 'login-token' }),
  });
  render(<AccessApp />);
  expect(await screen.findByRole('link', { name: 'Entrar com conta do escritório' }))
    .toHaveAttribute('href', '/oauth2/authorization/keycloak');
  const form = (await screen.findByRole('button', { name: 'Entrar' })).closest('form');
  expect(form).toHaveAttribute('action', '/api/v1/access/login');
  expect(form?.querySelector('input[name="_csrf"]')).toHaveValue('login-token');
  expect(fetcher.mock.calls.map(([url]) => url)).toEqual(['/api/v1/access/session', '/api/v1/access/login']);
});

function session(overrides: Record<string, unknown> = {}) {
  return {
    id: actor, active: true, administrator: false, csrfHeader: 'X-CSRF-TOKEN',
    csrfParameter: '_csrf', csrfToken: 'token-csrf-teste', ...overrides,
  };
}

const linked = { id: company, name: 'Empresa vinculada', cnpj: '11222333000181' };
/** Visão geral da carteira (/overview) com a última execução de cada empresa. */
const overview = (companies: { id: string; name: string; cnpj: string; latest?: unknown; audits?: number }[] = [], recent: unknown[] = []) =>
  Response.json({ companies: companies.map((c) => ({ latest: null, audits: 0, ...c })), recent });

/** Responde por URL e método, como o backend, e registra as chamadas. */
function backend(routes: Record<string, () => Response>) {
  const fetcher = vi.fn(async (url: string, init?: RequestInit) => {
    const key = `${init?.method ?? 'GET'} ${url}`;
    const route = routes[key];
    if (!route) throw new Error(`rota não simulada: ${key}`);
    return route();
  });
  vi.stubGlobal('fetch', fetcher);
  return fetcher;
}

it('explains a failed login and offers to try again', async () => {
  window.history.pushState({}, '', '/acesso?login=erro');
  backend({
    'GET /api/v1/access/session': () => new Response(null, { status: 401 }),
    'GET /api/v1/access/login': () => Response.json({ csrfParameter: '_csrf', csrfToken: 'login-token' }),
  });
  render(<AccessApp />);
  expect(await screen.findByText('O login não foi concluído. Tente novamente.')).toBeInTheDocument();
  expect(screen.getByRole('link', { name: 'Entrar com conta do escritório' })).toBeInTheDocument();
  window.history.pushState({}, '', '/');
});

it('tells an authenticated identity without registration that it has no access', async () => {
  const fetcher = backend({ 'GET /api/v1/access/session': () => Response.json(session({ active: false })) });
  render(<AccessApp />);
  expect(await screen.findByText('Este usuário está sem acesso. Consulte o administrador.')).toBeInTheDocument();
  expect(fetcher).toHaveBeenCalledTimes(1);
});

it('logs out with a POST form carrying the CSRF token', async () => {
  backend({
    'GET /api/v1/access/session': () => Response.json(session()),
    'GET /api/v1/access/overview': () => overview(),
  });
  render(<AccessApp />);
  const button = await screen.findByRole('button', { name: 'Sair' });
  const form = button.closest('form');
  expect(form).toHaveAttribute('method', 'post');
  expect(form).toHaveAttribute('action', '/api/v1/access/logout');
  expect(form?.querySelector('input[name="_csrf"]')).toHaveValue('token-csrf-teste');
});

it('lets the administrator register a company, sending the CSRF header', async () => {
  window.history.replaceState({}, '', '/usuarios');
  const user = userEvent.setup();
  const fetcher = backend({
    'GET /api/v1/access/session': () => Response.json(session({ administrator: true })),
    'GET /api/v1/access/admin': () => Response.json({ users: [], companies: [], grants: [] }),
    'POST /api/v1/access/admin/companies': () => new Response(null, { status: 201 }),
  });
  render(<AccessApp />);
  expect(await screen.findByRole('navigation', { name: 'Navegação principal' })).toBeInTheDocument();
  const form = (await screen.findByRole('heading', { name: 'Cadastrar empresa' })).closest('form') as HTMLFormElement;
  await user.type(within(form).getByLabelText('CNPJ'), '11.222.333/0001-81');
  await user.type(within(form).getByLabelText('Nome da empresa'), 'Empresa de teste');
  await user.click(within(form).getByRole('button', { name: 'Adicionar empresa' }));

  expect(await screen.findByText('Alteração salva.')).toBeInTheDocument();
  const call = fetcher.mock.calls.find(([url, init]) => url === '/api/v1/access/admin/companies' && init?.method === 'POST');
  expect(call?.[1]?.headers).toMatchObject({ 'X-CSRF-TOKEN': 'token-csrf-teste' });
  expect(JSON.parse(String(call?.[1]?.body))).toEqual({ cnpj: '11.222.333/0001-81', name: 'Empresa de teste' });
});

it('shows the backend refusal instead of pretending the change worked', async () => {
  window.history.replaceState({}, '', '/usuarios');
  const user = userEvent.setup();
  backend({
    'GET /api/v1/access/session': () => Response.json(session({ administrator: true })),
    'GET /api/v1/access/admin': () => Response.json({ users: [], companies: [], grants: [] }),
    'POST /api/v1/access/admin/companies': () => new Response(null, { status: 400 }),
  });
  render(<AccessApp />);
  const form = (await screen.findByRole('heading', { name: 'Cadastrar empresa' })).closest('form') as HTMLFormElement;
  await user.type(within(form).getByLabelText('CNPJ'), '11.222.333/0001-82');
  await user.type(within(form).getByLabelText('Nome da empresa'), 'Empresa');
  await user.click(within(form).getByRole('button', { name: 'Adicionar empresa' }));
  expect(await screen.findByRole('alert')).toHaveTextContent('Revise os dados informados.');
  expect(screen.queryByText('Alteração salva.')).not.toBeInTheDocument();
});

it('shows only the companies returned by the authorization endpoint for operators', async () => {
  window.history.replaceState({}, '', '/empresas');
  const fetcher = backend({
    'GET /api/v1/access/session': () => Response.json(session()),
    'GET /api/v1/access/overview': () => overview([linked]),
  });
  render(<AccessApp />);
  expect(await screen.findByText('Empresa vinculada')).toBeInTheDocument();
  expect(await screen.findByText('Nunca auditada')).toBeInTheDocument();
  expect(screen.queryByText('Cadastrar empresa')).not.toBeInTheDocument();
  expect(screen.queryByRole('link', { name: 'Usuários e acessos' })).not.toBeInTheDocument();
  // Uma chamada para a carteira inteira, em vez de uma por empresa.
  expect(new Set(fetcher.mock.calls.map(([url]) => url))).toEqual(new Set(['/api/v1/access/session', '/api/v1/access/overview']));
});

it('searches companies by name without accents or by CNPJ digits', async () => {
  window.history.replaceState({}, '', '/empresas');
  const user = userEvent.setup();
  backend({
    'GET /api/v1/access/session': () => Response.json(session()),
    'GET /api/v1/access/overview': () => overview([linked,
      { id: '11111111-1111-4111-8111-111111111111', name: 'Elesbão Serviços', cnpj: '44555666000110' }]),
  });
  render(<AccessApp />);
  const search = await screen.findByRole('searchbox', { name: 'Pesquisar empresa' });
  await user.type(search, 'elesbao');
  expect(screen.getByText('Elesbão Serviços')).toBeInTheDocument();
  expect(screen.queryByText('Empresa vinculada')).not.toBeInTheDocument();
  await user.clear(search);
  await user.type(search, '11.222.333');
  expect(screen.getByText('Empresa vinculada')).toBeInTheDocument();
  expect(screen.queryByText('Elesbão Serviços')).not.toBeInTheDocument();
  expect(screen.getByText('1 de 2 empresas')).toBeInTheDocument();
});

const finishedRun = (overrides: Record<string, unknown> = {}) => ({
  id: '0f1b8c2e-5d7a-4c3b-9e2f-1a2b3c4d5e6f', month: '2026-10', status: 'CONCLUIDA_COM_AVISOS',
  summary: { adn: 63, sieg: 61, matched: 61, differences: 3, missing: 2, divergent: 1, onlySieg: 0, adnValue: '1000.50', siegValue: '900.25' },
  startedAt: '2026-12-09T16:31:00Z', finishedAt: '2026-12-09T16:40:00Z', message: null, ...overrides,
});

it('charts the portfolio: notes that match, need review and are missing, with values', async () => {
  window.history.replaceState({}, '', '/auditorias');
  backend({
    'GET /api/v1/access/session': () => Response.json(session()),
    'GET /api/v1/access/overview': () => overview([{ ...linked, latest: finishedRun(), audits: 1 }]),
  });
  render(<AccessApp />);
  const chart = await screen.findByRole('img', { name: /Gráfico da auditoria: 60 conferem, 1 para auditar, 2 faltam no sieg, de 63 notas/ });
  expect(chart).toBeInTheDocument();
  expect(screen.getByText('3 notas precisam de atenção.')).toBeInTheDocument();
  expect(screen.getByText('R$ 1.000,50')).toBeInTheDocument();
  expect(screen.getByRole('link', { name: 'Ver notas' })).toHaveAttribute('href', `/empresas/${company}/auditorias/${finishedRun().id}`);
});

it('shows a failed certificate upload inside its slot, with the server reason, keeping the password typed', async () => {
  window.history.replaceState({}, '', '/integracoes');
  const user = userEvent.setup();
  backend({
    'GET /api/v1/access/session': () => Response.json(session({ administrator: true })),
    'GET /api/v1/access/overview': () => overview(),
    'GET /api/v1/access/admin/certificates': () => Response.json({ configured: true, pj: null, pf: null }),
    'PUT /api/v1/access/admin/certificates/pf': () => Response.json({ motivo: 'Certificado vencido em 04/04/2026.' }, { status: 400 }),
  });
  render(<AccessApp />);
  const form = (await screen.findByRole('heading', { name: /PF \(e-CPF\)/ })).closest('form') as HTMLFormElement;
  const file = within(form).getByLabelText(/Arquivo/);
  await waitFor(() => expect(file).toBeEnabled());
  await user.upload(file, new File(['synthetic'], 'old.pfx'));
  await user.upload(within(form).getByLabelText(/Certificado renovado/), new File(['cer'], 'novo.cer'));
  await user.type(within(form).getByLabelText('Senha do certificado'), 'synthetic-password');
  fireEvent.submit(form);
  expect(await within(form).findByRole('alert')).toHaveTextContent('Certificado vencido em 04/04/2026.');
  expect(within(form).getByLabelText('Senha do certificado')).toHaveValue('synthetic-password');
});

it('explains when the vault does not answer during a certificate upload', async () => {
  window.history.replaceState({}, '', '/integracoes');
  const user = userEvent.setup();
  backend({
    'GET /api/v1/access/session': () => Response.json(session({ administrator: true })),
    'GET /api/v1/access/overview': () => overview(),
    'GET /api/v1/access/admin/certificates': () => Response.json({ configured: true, pj: null, pf: null }),
    'PUT /api/v1/access/admin/certificates/pj': () => new Response(null, { status: 502 }),
  });
  render(<AccessApp />);
  const form = (await screen.findByRole('heading', { name: /PJ \(e-CNPJ\)/ })).closest('form') as HTMLFormElement;
  const file = within(form).getByLabelText(/Arquivo/);
  await waitFor(() => expect(file).toBeEnabled());
  await user.upload(file, new File(['synthetic'], 'pj.pfx'));
  await user.type(within(form).getByLabelText('Senha do certificado'), 'x');
  fireEvent.submit(form);
  expect(await within(form).findByRole('alert')).toHaveTextContent('O cofre de certificados (OpenBao) não respondeu.');
});

it('lists the pending notes of every company in Divergências', async () => {
  window.history.replaceState({}, '', '/divergencias');
  const run = finishedRun();
  backend({
    'GET /api/v1/access/session': () => Response.json(session()),
    'GET /api/v1/access/overview': () => overview([{ ...linked, latest: run, audits: 1 }]),
    [`GET /api/v1/access/companies/${company}/audits/${run.id}`]: () => Response.json({
      execucao: run, notas: [
        { chave: '1'.padStart(50, '0'), numero: '71', emissao: '2026-10-02', valorServico: '150.00', valorLiquido: null, tomador: '12345678909',
          canceladaNoAdn: false, situacao: 'FALTA_NO_SIEG', detalhes: [], confirmacaoPorChave: 'AUSENTE_CONFIRMADA' },
        { chave: '2'.padStart(50, '0'), numero: '72', emissao: '2026-10-02', valorServico: '10.00', valorLiquido: null, tomador: null,
          canceladaNoAdn: false, situacao: 'CONFERE', detalhes: [], confirmacaoPorChave: null }],
    }),
  });
  render(<AccessApp />);
  expect(await screen.findByText('71')).toBeInTheDocument();
  expect(screen.queryByText('72')).not.toBeInTheDocument();
  expect(screen.getByText('123.456.789-09')).toBeInTheDocument();
  expect(screen.getByRole('button', { name: 'Falta no SIEG (1)' })).toBeInTheDocument();
});
it('starts an audit for the selected company and shows the running status', async () => {
  window.history.replaceState({}, '', '/empresas');
  const user = userEvent.setup();
  const endpoint = `/api/v1/access/companies/${company}/audit`;
  let started = false;
  const fetcher = backend({
    'GET /api/v1/access/session': () => Response.json(session()),
    'GET /api/v1/access/overview': () => overview([linked]),
    'GET /api/v1/access/companies': () => Response.json([linked]),
    [`GET ${endpoint}`]: () => Response.json({ available: true, reason: null, run: started ? {
      id: '0f1b8c2e-5d7a-4c3b-9e2f-1a2b3c4d5e6f', month: '2025-10', status: 'EM_EXECUCAO', summary: null,
      startedAt: '2025-11-01T12:00:00Z', finishedAt: null, message: null } : null }),
    [`GET ${endpoint}s`]: () => Response.json([]),
    [`POST ${endpoint}`]: () => { started = true; return new Response(null, { status: 202 }); },
  });
  render(<AccessApp />);
  await user.click(await screen.findByRole('link', { name: 'Auditar Empresa vinculada' }));
  fireEvent.change(await screen.findByLabelText('Mês'), { target: { value: '2025-10' } });
  await user.click(screen.getByRole('radio', { name: 'Ambas' }));
  await user.click(screen.getByRole('button', { name: 'Iniciar auditoria' }));
  expect(await screen.findByText('Auditoria em execução')).toBeInTheDocument();
  const call = fetcher.mock.calls.find(([url, init]) => url === endpoint && init?.method === 'POST');
  expect(call?.[1]?.headers).toMatchObject({ 'X-CSRF-TOKEN': 'token-csrf-teste' });
  // Padrão: NFS-e e NF-e na mesma auditoria; a NF-e entra na fila do worker no servidor.
  expect(JSON.parse(String(call?.[1]?.body))).toEqual({ month: '2025-10', papel: 'AMBAS', base: 'COMPETENCIA', modelos: 'AMBOS' });
  expect(screen.getByText(/A NF-e é sempre pelo mês de emissão/)).toBeInTheDocument();
});

it('audits only NF-e through the NF-e search route, or only NFS-e without the NF-e flag', async () => {
  window.history.replaceState({}, '', `/empresas/${company}`);
  const user = userEvent.setup();
  const audit = `/api/v1/access/companies/${company}/audit`;
  const nfe = `/api/v1/access/companies/${company}/nfe`;
  const fetcher = backend({
    'GET /api/v1/access/session': () => Response.json(session()),
    'GET /api/v1/access/overview': () => overview([linked]),
    'GET /api/v1/access/companies': () => Response.json([linked]),
    [`GET ${audit}`]: () => Response.json({ available: true, reason: null, run: null }),
    [`GET ${audit}s`]: () => Response.json([]),
    [`GET ${nfe}`]: () => Response.json({ available: true, reason: null, run: null }),
    [`GET ${nfe}/execucoes`]: () => Response.json([]),
    [`POST ${nfe}`]: () => new Response(null, { status: 202 }),
    [`POST ${audit}`]: () => new Response(null, { status: 202 }),
  });
  render(<AccessApp />);
  fireEvent.change(await screen.findByLabelText('Mês'), { target: { value: '2025-10' } });
  await user.click(screen.getByRole('radio', { name: 'Só NF-e' }));
  await user.click(screen.getByRole('button', { name: 'Iniciar auditoria' }));
  await waitFor(() => expect(fetcher.mock.calls.some(([url, init]) => url === nfe && init?.method === 'POST')).toBe(true));
  const nfeCall = fetcher.mock.calls.find(([url, init]) => url === nfe && init?.method === 'POST');
  expect(JSON.parse(String(nfeCall?.[1]?.body))).toEqual({ month: '2025-10', papel: 'EMITIDAS' });
  expect(nfeCall?.[1]?.headers).toMatchObject({ 'X-CSRF-TOKEN': 'token-csrf-teste' });
  await user.click(screen.getByRole('radio', { name: 'Só NFS-e' }));
  await user.click(screen.getByRole('button', { name: 'Iniciar auditoria' }));
  await waitFor(() => expect(fetcher.mock.calls.some(([url, init]) => url === audit && init?.method === 'POST')).toBe(true));
  const auditCall = fetcher.mock.calls.find(([url, init]) => url === audit && init?.method === 'POST');
  expect(JSON.parse(String(auditCall?.[1]?.body))).toEqual({ month: '2025-10', papel: 'EMITIDAS', base: 'COMPETENCIA' });
});

it('lets an administrator upload an office certificate (PJ) as multipart data with CSRF', async () => {
  window.history.replaceState({}, '', '/integracoes');
  const user = userEvent.setup();
  const endpoint = '/api/v1/access/admin/certificates/pj';
  const fetcher = backend({
    'GET /api/v1/access/session': () => Response.json(session({ administrator: true })),
    'GET /api/v1/access/overview': () => overview(),
    'GET /api/v1/access/admin/certificates': () => Response.json({ configured: true, pj: null, pf: null }),
    [`PUT ${endpoint}`]: () => new Response(null, { status: 200 }),
  });
  render(<AccessApp />);
  const form = (await screen.findByRole('heading', { name: /PJ \(e-CNPJ\)/ })).closest('form') as HTMLFormElement;
  const file = within(form).getByLabelText(/Arquivo/);
  await waitFor(() => expect(file).toBeEnabled());
  await user.upload(file, new File(['synthetic'], 'fixture.pfx'));
  await user.type(within(form).getByLabelText('Senha do certificado'), 'synthetic-password');
  fireEvent.submit(form);
  expect(await screen.findByText('Certificado salvo no cofre.', {}, { timeout: 3000 })).toBeInTheDocument();
  const call = fetcher.mock.calls.find(([url, init]) => url === endpoint && init?.method === 'PUT');
  expect(call?.[1]?.headers).toMatchObject({ 'X-CSRF-TOKEN': 'token-csrf-teste' });
  const payload = call?.[1]?.body as FormData;
  expect(payload.get('file')).toHaveProperty('name', 'fixture.pfx');
  expect(payload.get('password')).toEqual('synthetic-password');
});

it('shows the notes of an audit, starting with what is missing in SIEG', async () => {
  const run = '0f1b8c2e-5d7a-4c3b-9e2f-1a2b3c4d5e6f';
  window.history.replaceState({}, '', `/empresas/${company}/auditorias/${run}`);
  const user = userEvent.setup();
  const note = (numero: string, situacao: string) => ({ chave: `NFS${numero.padStart(47, '0')}`, numero, emissao: '2025-10-02',
    valorServico: '100.00', valorLiquido: null, tomador: null, canceladaNoAdn: false, noAdn: true, noSieg: situacao !== 'FALTA_NO_SIEG',
    situacao, detalhes: [], confirmacaoPorChave: null });
  backend({
    'GET /api/v1/access/session': () => Response.json(session()),
    [`GET /api/v1/access/companies/${company}/audits/${run}`]: () => Response.json({
      execucao: { id: run, month: '2025-10', status: 'CONCLUIDA_COM_AVISOS', summary: null, startedAt: '2025-11-01T12:00:00Z', finishedAt: '2025-11-01T12:05:00Z', message: null },
      ambienteNacional: { completo: true, motivoIncompleto: null }, sieg: { completo: true, motivoIncompleto: null },
      resultado: { status: 'CONCLUSIVA' }, notas: [note('1', 'CONFERE'), note('2', 'FALTA_NO_SIEG')],
    }),
  });
  render(<AccessApp />);
  expect(await screen.findByText('Falta no SIEG')).toBeInTheDocument();
  expect(screen.queryByText('Confere')).not.toBeInTheDocument();
  await user.click(screen.getByRole('button', { name: 'Todas (2)' }));
  expect(await screen.findByText('Confere')).toBeInTheDocument();
  expect(screen.getByRole('link', { name: 'Relatório da auditoria (PDF)' }))
    .toHaveAttribute('href', `/api/v1/access/companies/${company}/audits/${run}/relatorio.pdf`);
  // Execução antiga, sem dados do relatório nacional: sem link para ele.
  expect(screen.queryByRole('link', { name: 'Relatório do Ambiente Nacional (PDF)' })).not.toBeInTheDocument();
  expect(screen.getByRole('heading', { name: /Emitidas · por data de emissão/ })).toBeInTheDocument();
});

it('shows received notes by provider with the national report summary and its download', async () => {
  const run = '0f1b8c2e-5d7a-4c3b-9e2f-1a2b3c4d5e6f';
  window.history.replaceState({}, '', `/empresas/${company}/auditorias/${run}?filtro=TODAS`);
  const money = (v: string) => ({ vServ: v, vTotalRet: '0.00', descontos: '0.00', vLiq: v });
  backend({
    'GET /api/v1/access/session': () => Response.json(session()),
    [`GET /api/v1/access/companies/${company}/audits/${run}`]: () => Response.json({
      execucao: { id: run, month: '2026-10', status: 'CONCLUIDA', summary: null, startedAt: '2026-12-09T16:31:00Z',
        finishedAt: '2026-12-09T16:40:00Z', message: null, papel: 'RECEBIDAS', base: 'COMPETENCIA' },
      notas: [{ chave: `NFS${'7'.padStart(47, '0')}`, numero: '7', emissao: '2026-10-02', valorServico: '197621.32', valorLiquido: '197621.32',
        tomador: '11222333000181', prestador: '44555666000110', canceladaNoAdn: false, noAdn: true, noSieg: true, situacao: 'CONFERE',
        detalhes: [], confirmacaoPorChave: null }],
      relatorioNacional: { resumo: { quantidade: 43, quantidadeValidas: 43, quantidadeCanceladas: 0, totais: money('197621.32'),
        retencoes: { vRetCP: '0.00', vRetIRRF: '0.00', vRetCSLL: '0.00', issqnRetido: '0.00' },
        impostos: { issqnNaoRetido: '1474.72', pisCofins: '0.00', vIBSUF: '10.52', vIBSMun: '0.00', vCBS: '94.68', totalIbsCbs: '105.20' } },
        linhas: [] },
    }),
  });
  render(<AccessApp />);
  expect(await screen.findByRole('heading', { name: /Recebidas · por competência/ })).toBeInTheDocument();
  expect(screen.getByRole('columnheader', { name: 'Prestador' })).toBeInTheDocument();
  expect(screen.getByText('44.555.666/0001-10')).toBeInTheDocument();
  expect(screen.getByText(/43 nota\(s\) no Ambiente Nacional/)).toBeInTheDocument();
  expect(screen.getByText(/1\.474,72/)).toBeInTheDocument();
  expect(screen.getByText(/105,20/)).toBeInTheDocument();
  expect(screen.getByRole('link', { name: 'Relatório do Ambiente Nacional (PDF)' }))
    .toHaveAttribute('href', `/api/v1/access/companies/${company}/audits/${run}/relatorio-nacional.pdf`);
});

it('shows the value totals of both sources and their difference in the audit detail', async () => {
  const run = '0f1b8c2e-5d7a-4c3b-9e2f-1a2b3c4d5e6f';
  window.history.replaceState({}, '', `/empresas/${company}/auditorias/${run}?filtro=TODAS`);
  backend({
    'GET /api/v1/access/session': () => Response.json(session()),
    [`GET /api/v1/access/companies/${company}/audits/${run}`]: () => Response.json({
      execucao: { id: run, month: '2026-10', status: 'CONCLUIDA', summary: null, startedAt: '2026-12-09T16:31:00Z', finishedAt: '2026-12-09T16:40:00Z', message: null },
      totais: {
        ambienteNacional: { quantidade: 2, valorServico: '0.30', valorLiquido: '0.30', quantidadeValidas: 2, valorServicoValidas: '0.30', quantidadeCanceladas: 0, valorServicoCanceladas: '0.00' },
        sieg: { quantidade: 2, valorServico: '0.10', valorLiquido: '0.10', quantidadeValidas: 2, valorServicoValidas: '0.10', quantidadeCanceladas: 0, valorServicoCanceladas: '0.00' },
        espelhosMunicipais: { quantidade: 2, valorServico: '0.30', quantidadeCanceladas: 0 },
      },
      notas: [],
    }),
  });
  render(<AccessApp />);
  expect(await screen.findByText(/Diferença no valor do serviço \(Ambiente Nacional − SIEG\): R\$\s0,20/)).toBeInTheDocument();
  expect(screen.getByText(/2 espelhos municipais/)).toBeInTheDocument();
});
it('shows the general dashboard: notices, latest audits and search, without the audit chart', async () => {
  const user = userEvent.setup();
  const other = { id: '22222222-2222-4222-8222-222222222222', name: 'Clínica Sem Auditoria', cnpj: '44555666000110' };
  const run = finishedRun();
  backend({
    'GET /api/v1/access/session': () => Response.json(session({ userName: 'Ana' })),
    'GET /api/v1/access/overview': () => overview([{ ...linked, latest: run, audits: 1 }, other], [{ companyId: company, run }]),
  });
  render(<AccessApp />);
  expect(await screen.findByRole('heading', { level: 1, name: /, Ana$/ })).toBeInTheDocument();
  const notices = await screen.findByRole('region', { name: /Avisos/ });
  expect(within(notices).getByText('2 notas faltam no SIEG')).toBeInTheDocument();
  expect(within(notices).getByText('1 nota para auditar')).toBeInTheDocument();
  expect(within(notices).getByText('1 empresa ainda não foi auditada')).toBeInTheDocument();
  const recent = screen.getByRole('region', { name: 'Últimas auditorias' });
  expect(within(recent).getByRole('link', { name: /Empresa vinculada/ })).toHaveAttribute('href', `/empresas/${company}/auditorias/${run.id}`);
  // O gráfico da carteira fica na tela Auditorias, não no painel.
  expect(screen.queryByRole('img', { name: /Gráfico da auditoria/ })).not.toBeInTheDocument();
  expect(screen.queryByRole('region', { name: 'Gestão de usuários' })).not.toBeInTheDocument();

  await user.type(screen.getByRole('searchbox', { name: 'Pesquisar empresa no painel' }), 'clinica');
  expect(await screen.findByText('1 empresa encontrada')).toBeInTheDocument();
  expect(screen.getByRole('link', { name: /Clínica Sem Auditoria/ })).toHaveAttribute('href', `/empresas/${other.id}`);
});

it('warns the administrator on the dashboard about the vault and lists users with their access', async () => {
  const operator = '33333333-3333-4333-8333-333333333333';
  backend({
    'GET /api/v1/access/session': () => Response.json(session({ administrator: true })),
    'GET /api/v1/access/overview': () => overview([linked]),
    'GET /api/v1/access/admin/certificates': () => new Response(null, { status: 502 }),
    'GET /api/v1/access/admin': () => Response.json({
      users: [{ id: actor, name: 'Administrador Fiscal', administrator: true }, { id: operator, name: 'Operadora Teste', administrator: false }],
      companies: [linked], grants: [{ userId: operator, companyId: company }],
    }),
  });
  render(<AccessApp />);
  expect(await screen.findByText('Cofre de certificados indisponível')).toBeInTheDocument();
  const users = screen.getByRole('region', { name: 'Gestão de usuários' });
  expect(await within(users).findByText('Operadora Teste')).toBeInTheDocument();
  expect(within(users).getByText('Operador · 1 empresa')).toBeInTheDocument();
  expect(within(users).getByRole('link', { name: 'Gerenciar acessos de Operadora Teste' })).toHaveAttribute('href', `/usuarios?usuario=${operator}`);
  expect(screen.getAllByRole('link', { name: 'Usuários e acessos' })[0]).toHaveAttribute('href', '/usuarios');
});

it('filters the audits portfolio by pending notes', async () => {
  window.history.replaceState({}, '', '/auditorias?filtro=pendencias');
  const clean = { id: '44444444-4444-4444-8444-444444444444', name: 'Empresa Em Dia', cnpj: '44555666000110',
    latest: finishedRun({ id: '5f1b8c2e-5d7a-4c3b-9e2f-1a2b3c4d5e6f', status: 'CONCLUIDA',
      summary: { adn: 3, sieg: 3, matched: 3, differences: 0, missing: 0, divergent: 0, onlySieg: 0, adnValue: '30.00', siegValue: '30.00' } }), audits: 1 };
  backend({
    'GET /api/v1/access/session': () => Response.json(session()),
    'GET /api/v1/access/overview': () => overview([{ ...linked, latest: finishedRun(), audits: 1 }, clean]),
  });
  render(<AccessApp />);
  expect(await screen.findByRole('button', { name: /Com pendências 1/, pressed: true })).toBeInTheDocument();
  expect(screen.getByRole('link', { name: 'Empresa vinculada' })).toBeInTheDocument();
  expect(screen.queryByRole('link', { name: 'Empresa Em Dia' })).not.toBeInTheDocument();
});

/** Estado da automação (/admin/automation) com dados fictícios. */
const automationState = (overrides: Record<string, unknown> = {}) => Response.json({
  configured: true,
  schedule: { enabled: true, intervalDays: 7, runTime: '06:00', monthOffset: 1, papel: 'AMBAS', base: 'COMPETENCIA',
    nextRunAt: '2026-12-17T09:00:00Z', updatedAt: '2026-12-10T13:00:00Z' },
  running: null, current: null, cancelRequested: false, latest: null, attention: [], batches: [], ...overrides,
});
const finishedBatch = { id: '7d0c3c9e-0000-4000-8000-000000000001', origin: 'AGENDADA', month: '2026-11', papel: 'AMBAS',
  base: 'COMPETENCIA', status: 'CONCLUIDA', startedAt: '2026-12-10T09:00:00Z', finishedAt: '2026-12-10T11:00:00Z',
  total: 4, done: 4, mismatched: 1, unresolved: 1, skipped: 0 };
const attentionItem = (overrides: Record<string, unknown>) => ({ companyId: company, companyName: 'Empresa vinculada', cnpj: '11222333000181',
  papel: 'EMITIDAS', status: 'CONCLUIDA', runId: '0b0b0b0b-0000-4000-8000-000000000002', missing: 3, divergent: 0, onlySieg: 1,
  message: null, finishedAt: '2026-12-10T10:00:00Z', ...overrides });

it('warns the manager on the dashboard about companies whose notes do not match in the automatic audit', async () => {
  backend({
    'GET /api/v1/access/session': () => Response.json(session({ administrator: true })),
    'GET /api/v1/access/overview': () => overview([linked]),
    'GET /api/v1/access/admin/certificates': () => Response.json({ configured: true, pj: null, pf: null }),
    'GET /api/v1/access/admin': () => Response.json({ users: [], companies: [], grants: [] }),
    'GET /api/v1/access/admin/automation': () => automationState({ latest: finishedBatch, batches: [finishedBatch], attention: [
      attentionItem({}),
      attentionItem({ papel: 'RECEBIDAS', status: 'INCONCLUSIVA', runId: null, missing: null, onlySieg: null, message: 'SIEG incompleto' }),
      attentionItem({ companyId: '9a9a9a9a-0000-4000-8000-000000000003', companyName: 'Outra Empresa (teste)', cnpj: '04252011000110' }),
    ] }),
  });
  render(<AccessApp />);
  const notice = await screen.findByRole('region', { name: 'Auditoria automática' });
  expect(await within(notice).findByText(/2 empresas precisam de atenção/)).toBeInTheDocument();
  expect(within(notice).getByText('Emitidas: 3 faltam no SIEG · 1 só no SIEG · Recebidas: Inconclusiva')).toBeInTheDocument();
  expect(within(notice).getByText(/A cada 7 dias/)).toBeInTheDocument();
  expect(within(notice).getByRole('link', { name: /Empresa vinculada/ }))
    .toHaveAttribute('href', `/empresas/${company}/auditorias/0b0b0b0b-0000-4000-8000-000000000002`);
  expect(screen.getByRole('link', { name: 'Automações' })).toBeInTheDocument();
});

it('does not load the automation for operators nor show the menu item', async () => {
  const fetcher = backend({
    'GET /api/v1/access/session': () => Response.json(session()),
    'GET /api/v1/access/overview': () => overview([linked]),
  });
  render(<AccessApp />);
  expect(await screen.findByRole('region', { name: /^Avisos/ })).toBeInTheDocument();
  expect(screen.queryByRole('link', { name: 'Automações' })).not.toBeInTheDocument();
  expect(screen.queryByRole('region', { name: 'Auditoria automática' })).not.toBeInTheDocument();
  expect(fetcher.mock.calls.some(([url]) => String(url).includes('/admin/automation'))).toBe(false);
});

it('saves the automatic audit schedule with CSRF and starts a portfolio audit on demand', async () => {
  window.history.pushState({}, '', '/automacoes');
  const fetcher = backend({
    'GET /api/v1/access/session': () => Response.json(session({ administrator: true })),
    'GET /api/v1/access/overview': () => overview(),
    'GET /api/v1/access/admin/automation': () => automationState({ configured: false,
      schedule: { enabled: false, intervalDays: 7, runTime: '06:00', monthOffset: 1, papel: 'AMBAS', base: 'COMPETENCIA', nextRunAt: null, updatedAt: null } }),
    'PUT /api/v1/access/admin/automation/schedule': () => Response.json({}),
    'POST /api/v1/access/admin/automation/run': () => Response.json({ id: finishedBatch.id }, { status: 202 }),
  });
  render(<AccessApp />);
  const enable = await screen.findByRole('checkbox', { name: /Auditar todas as empresas automaticamente/ });
  await userEvent.click(enable);
  await userEvent.click(screen.getByRole('button', { name: 'Quinzenal' }));
  fireEvent.change(screen.getByLabelText('Horário (Brasília)'), { target: { value: '07:30' } });
  await userEvent.click(screen.getByRole('button', { name: 'Salvar agenda' }));
  expect(await screen.findByText('Agenda salva.')).toBeInTheDocument();
  const put = fetcher.mock.calls.find(([url, init]) => url === '/api/v1/access/admin/automation/schedule' && init?.method === 'PUT');
  expect(put?.[1]?.headers).toMatchObject({ 'X-CSRF-TOKEN': 'token-csrf-teste' });
  expect(JSON.parse(String(put?.[1]?.body))).toEqual({ enabled: true, intervalDays: 15, runTime: '07:30', startDate: null,
    monthOffset: 1, papel: 'AMBAS', base: 'COMPETENCIA' });

  fireEvent.change(screen.getByLabelText('Competência da rodada'), { target: { value: '2026-10' } });
  await userEvent.click(screen.getByRole('button', { name: 'Auditar todas as empresas' }));
  await waitFor(() => expect(fetcher.mock.calls.some(([url, init]) => url === '/api/v1/access/admin/automation/run' && init?.method === 'POST')).toBe(true));
  const post = fetcher.mock.calls.find(([url, init]) => url === '/api/v1/access/admin/automation/run' && init?.method === 'POST');
  expect(JSON.parse(String(post?.[1]?.body))).toEqual({ month: '2026-10', papel: 'AMBAS', base: 'COMPETENCIA' });
  expect(post?.[1]?.headers).toMatchObject({ 'X-CSRF-TOKEN': 'token-csrf-teste' });
});
