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
    'GET /api/v1/access/companies': () => Response.json([]),
  });
  render(<AccessApp />);
  const button = await screen.findByRole('button', { name: 'Sair' });
  const form = button.closest('form');
  expect(form).toHaveAttribute('method', 'post');
  expect(form).toHaveAttribute('action', '/api/v1/access/logout');
  expect(form?.querySelector('input[name="_csrf"]')).toHaveValue('token-csrf-teste');
});

it('lets the administrator register a company, sending the CSRF header', async () => {
  const user = userEvent.setup();
  const fetcher = backend({
    'GET /api/v1/access/session': () => Response.json(session({ administrator: true })),
    'GET /api/v1/access/companies': () => Response.json([]),
    'GET /api/v1/access/admin': () => Response.json({ users: [], companies: [], grants: [] }),
    'GET /api/v1/access/admin/certificates': () => Response.json({ configured: true, pj: null, pf: null }),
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
  const user = userEvent.setup();
  backend({
    'GET /api/v1/access/session': () => Response.json(session({ administrator: true })),
    'GET /api/v1/access/companies': () => Response.json([]),
    'GET /api/v1/access/admin': () => Response.json({ users: [], companies: [], grants: [] }),
    'GET /api/v1/access/admin/certificates': () => Response.json({ configured: true, pj: null, pf: null }),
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
  const fetcher = backend({
    'GET /api/v1/access/session': () => Response.json(session()),
    'GET /api/v1/access/companies': () => Response.json([{ id: company, name: 'Empresa vinculada', cnpj: '11222333000181' }]),
    [`GET /api/v1/access/companies/${company}/audit`]: () => Response.json({ available: true, reason: null, run: null }),
  });
  render(<AccessApp />);
  expect(await screen.findByText('Empresa vinculada')).toBeInTheDocument();
  expect(await screen.findByText('Nunca auditada')).toBeInTheDocument();
  expect(screen.queryByText('Cadastrar empresa')).not.toBeInTheDocument();
  expect(screen.queryByText('Cadastrar login')).not.toBeInTheDocument();
  expect(new Set(fetcher.mock.calls.map(([url]) => url))).toEqual(new Set([
    '/api/v1/access/session', '/api/v1/access/companies', `/api/v1/access/companies/${company}/audit`]));
});

const finishedRun = (overrides: Record<string, unknown> = {}) => ({
  id: '0f1b8c2e-5d7a-4c3b-9e2f-1a2b3c4d5e6f', month: '2026-10', status: 'CONCLUIDA_COM_AVISOS',
  summary: { adn: 63, sieg: 61, matched: 61, differences: 3, missing: 2, divergent: 1, onlySieg: 0, adnValue: '1000.50', siegValue: '900.25' },
  startedAt: '2026-12-09T16:31:00Z', finishedAt: '2026-12-09T16:40:00Z', message: null, ...overrides,
});

it('charts the portfolio: notes that match, need review and are missing, with values', async () => {
  backend({
    'GET /api/v1/access/session': () => Response.json(session()),
    'GET /api/v1/access/companies': () => Response.json([{ id: company, name: 'Empresa vinculada', cnpj: '11222333000181' }]),
    [`GET /api/v1/access/companies/${company}/audit`]: () => Response.json({ available: true, reason: null, run: finishedRun() }),
  });
  render(<AccessApp />);
  const chart = await screen.findByRole('img', { name: /Gráfico da auditoria: 60 conferem, 1 para auditar, 2 faltam no sieg, de 63 notas/ });
  expect(chart).toBeInTheDocument();
  expect(screen.getByText('3 notas precisam de atenção.')).toBeInTheDocument();
  expect(screen.getByText('R$ 1.000,50')).toBeInTheDocument();
  expect(screen.getByRole('link', { name: 'Ver notas' })).toHaveAttribute('href', `/empresas/${company}/auditorias/${finishedRun().id}`);
});

it('shows a failed certificate upload inside its slot, with the server reason, keeping the password typed', async () => {
  const user = userEvent.setup();
  backend({
    'GET /api/v1/access/session': () => Response.json(session({ administrator: true })),
    'GET /api/v1/access/companies': () => Response.json([]),
    'GET /api/v1/access/admin': () => Response.json({ users: [], companies: [], grants: [] }),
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
  const user = userEvent.setup();
  backend({
    'GET /api/v1/access/session': () => Response.json(session({ administrator: true })),
    'GET /api/v1/access/companies': () => Response.json([]),
    'GET /api/v1/access/admin': () => Response.json({ users: [], companies: [], grants: [] }),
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
    'GET /api/v1/access/companies': () => Response.json([{ id: company, name: 'Empresa vinculada', cnpj: '11222333000181' }]),
    [`GET /api/v1/access/companies/${company}/audit`]: () => Response.json({ available: true, reason: null, run }),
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
    'GET /api/v1/access/companies': () => Response.json([{ id: company, name: 'Empresa vinculada', cnpj: '11222333000181' }]),
    [`GET ${endpoint}`]: () => Response.json({ available: true, reason: null, run: started ? {
      id: '0f1b8c2e-5d7a-4c3b-9e2f-1a2b3c4d5e6f', month: '2025-10', status: 'EM_EXECUCAO', summary: null,
      startedAt: '2025-11-01T12:00:00Z', finishedAt: null, message: null } : null }),
    [`GET ${endpoint}s`]: () => Response.json([]),
    [`POST ${endpoint}`]: () => { started = true; return new Response(null, { status: 202 }); },
  });
  render(<AccessApp />);
  await user.click(await screen.findByRole('link', { name: 'Auditar Empresa vinculada' }));
  fireEvent.change(await screen.findByLabelText('Competência'), { target: { value: '2025-10' } });
  await user.click(screen.getByRole('button', { name: 'Iniciar auditoria' }));
  expect(await screen.findByText('Auditoria em execução')).toBeInTheDocument();
  const call = fetcher.mock.calls.find(([url, init]) => url === endpoint && init?.method === 'POST');
  expect(call?.[1]?.headers).toMatchObject({ 'X-CSRF-TOKEN': 'token-csrf-teste' });
  expect(JSON.parse(String(call?.[1]?.body))).toEqual({ month: '2025-10' });
});

it('lets an administrator upload an office certificate (PJ) as multipart data with CSRF', async () => {
  const user = userEvent.setup();
  const endpoint = '/api/v1/access/admin/certificates/pj';
  const fetcher = backend({
    'GET /api/v1/access/session': () => Response.json(session({ administrator: true })),
    'GET /api/v1/access/companies': () => Response.json([]),
    'GET /api/v1/access/admin': () => Response.json({ users: [], companies: [], grants: [] }),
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
  expect(screen.getByRole('link', { name: 'Baixar relatório em PDF' }))
    .toHaveAttribute('href', `/api/v1/access/companies/${company}/audits/${run}/relatorio.pdf`);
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