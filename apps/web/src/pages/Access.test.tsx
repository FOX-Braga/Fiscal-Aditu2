import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, expect, it, vi } from 'vitest';
import { AccessApp } from './Access';

const actor = 'ae3b40fb-b096-49be-9b1b-bdc106ae8e55';
const company = '65443e9b-1de7-44f9-9e3f-64af5d60edd1';

afterEach(() => vi.unstubAllGlobals());

it('offers Keycloak login to unauthenticated visitors without loading companies', async () => {
  const fetcher = vi.fn().mockResolvedValue(new Response(null, { status: 401 }));
  vi.stubGlobal('fetch', fetcher);
  render(<AccessApp />);
  expect(await screen.findByRole('link', { name: 'Entrar com Keycloak' }))
    .toHaveAttribute('href', '/oauth2/authorization/keycloak');
  expect(fetcher.mock.calls.map(([url]) => url)).toEqual(['/api/v1/access/session']);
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
  backend({ 'GET /api/v1/access/session': () => new Response(null, { status: 401 }) });
  render(<AccessApp />);
  expect(await screen.findByText('O login não foi concluído. Tente novamente.')).toBeInTheDocument();
  expect(screen.getByRole('link', { name: 'Entrar com Keycloak' })).toBeInTheDocument();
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
    'GET /api/v1/access/admin': () => Response.json({ users: [], companies: [], grants: [] }),
    'POST /api/v1/access/admin/companies': () => new Response(null, { status: 201 }),
  });
  render(<AccessApp />);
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
  const fetcher = vi.fn()
    .mockResolvedValueOnce(Response.json({
      id: actor, active: true, administrator: false, csrfHeader: 'X-CSRF-TOKEN',
      csrfParameter: '_csrf', csrfToken: 'test',
    }))
    .mockResolvedValueOnce(Response.json([{ id: company, name: 'Empresa vinculada', cnpj: '11222333000181' }]));
  vi.stubGlobal('fetch', fetcher);
  render(<AccessApp />);
  expect(await screen.findByText('Empresa vinculada')).toBeInTheDocument();
  expect(screen.queryByText('Cadastrar empresa')).not.toBeInTheDocument();
  expect(fetcher.mock.calls.map(([url]) => url)).toEqual(['/api/v1/access/session', '/api/v1/access/companies']);
});
