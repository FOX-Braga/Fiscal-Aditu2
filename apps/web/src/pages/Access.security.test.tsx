import { render, screen, within } from '@testing-library/react';
import { afterEach, expect, it, vi } from 'vitest';
import { AccessApp } from './Access';

/**
 * XSS no painel: nomes de empresa, nomes de usuário e parâmetros de URL controlados por um atacante
 * devem aparecer como texto, sem criar elementos nem executar código. O React escapa o texto por
 * padrão; estes testes impedem que uma mudança futura (por exemplo, dangerouslySetInnerHTML) abra a
 * brecha sem ser percebida. Todos os dados são fictícios.
 */

const actor = 'ae3b40fb-b096-49be-9b1b-bdc106ae8e55';
const company = '65443e9b-1de7-44f9-9e3f-64af5d60edd1';

const payloads = [
  '<script>window.__xss = "script"</script>',
  '<img src=x onerror="window.__xss = \'img\'">',
  '"><svg onload="window.__xss = \'svg\'">',
  '<iframe src="javascript:window.__xss=\'iframe\'"></iframe>',
  '<a href="javascript:window.__xss=\'link\'">clique</a>',
];

declare global {
  interface Window { __xss?: string }
}

afterEach(() => {
  vi.unstubAllGlobals();
  delete window.__xss;
  window.history.replaceState({}, '', '/');
});

function session(overrides: Record<string, unknown> = {}) {
  return {
    id: actor, active: true, administrator: false, csrfHeader: 'X-CSRF-TOKEN',
    csrfParameter: '_csrf', csrfToken: 'token-csrf-teste', ...overrides,
  };
}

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

/** Nenhum elemento ativo pode ter nascido das cargas. */
function expectNoInjectedElements() {
  expect(document.querySelector('script, iframe, svg[onload], img[onerror], [onerror], [onload]')).toBeNull();
  expect(document.querySelector('a[href^="javascript:" i]')).toBeNull();
  expect(window.__xss).toBeUndefined();
}

it.each(payloads)('shows a malicious company name as plain text in the companies list: %s', async (payload) => {
  window.history.replaceState({}, '', '/empresas');
  backend({
    'GET /api/v1/access/session': () => Response.json(session()),
    'GET /api/v1/access/overview': () => Response.json({
      companies: [{ id: company, name: payload, cnpj: '11222333000181', latest: null, audits: 0 }], recent: [],
    }),
  });
  render(<AccessApp />);
  expect(await screen.findByText(payload)).toBeInTheDocument();
  expectNoInjectedElements();
});

it.each(payloads)('shows a malicious company name as plain text in the latest audits of the dashboard: %s', async (payload) => {
  const run = {
    id: '0f1b8c2e-5d7a-4c3b-9e2f-1a2b3c4d5e6f', month: '2026-10', status: 'CONCLUIDA',
    summary: { adn: 1, sieg: 1, matched: 1, differences: 0, missing: 0, divergent: 0, onlySieg: 0, adnValue: '10.00', siegValue: '10.00' },
    startedAt: '2026-12-09T16:31:00Z', finishedAt: '2026-12-09T16:40:00Z', message: null,
  };
  backend({
    'GET /api/v1/access/session': () => Response.json(session()),
    'GET /api/v1/access/overview': () => Response.json({
      companies: [{ id: company, name: payload, cnpj: '11222333000181', latest: run, audits: 1 }],
      recent: [{ companyId: company, run }],
    }),
  });
  render(<AccessApp />);
  const recent = await screen.findByRole('region', { name: 'Últimas auditorias' });
  expect(recent.textContent).toContain(payload);
  expectNoInjectedElements();
});

it.each(payloads)('shows a malicious user name as plain text in the greeting and the user list: %s', async (payload) => {
  const operator = '33333333-3333-4333-8333-333333333333';
  backend({
    'GET /api/v1/access/session': () => Response.json(session({ administrator: true, userName: payload })),
    'GET /api/v1/access/overview': () => Response.json({ companies: [], recent: [] }),
    'GET /api/v1/access/admin/certificates': () => new Response(null, { status: 502 }),
    'GET /api/v1/access/admin': () => Response.json({
      users: [{ id: actor, name: 'Administrador', administrator: true }, { id: operator, name: payload, administrator: false }],
      companies: [], grants: [],
    }),
  });
  render(<AccessApp />);
  const users = await screen.findByRole('region', { name: 'Gestão de usuários' });
  expect(await within(users).findByText(payload)).toBeInTheDocument();
  expect(screen.getByRole('heading', { level: 1 }).textContent).toContain(payload);
  expectNoInjectedElements();
});

it.each(payloads)('does not reflect a malicious login parameter from the URL: %s', async (payload) => {
  window.history.replaceState({}, '', `/acesso?login=${encodeURIComponent(payload)}`);
  backend({
    'GET /api/v1/access/session': () => new Response(null, { status: 401 }),
    'GET /api/v1/access/login': () => Response.json({ csrfParameter: '_csrf', csrfToken: 'login-token' }),
  });
  render(<AccessApp />);
  expect(await screen.findByRole('button', { name: 'Entrar' })).toBeInTheDocument();
  expect(document.body.textContent).not.toContain(payload);
  expectNoInjectedElements();
});

it('keeps the CSRF token out of the URL and only in the login form body', async () => {
  backend({
    'GET /api/v1/access/session': () => new Response(null, { status: 401 }),
    'GET /api/v1/access/login': () => Response.json({ csrfParameter: '_csrf', csrfToken: 'token-secreto' }),
  });
  render(<AccessApp />);
  const form = (await screen.findByRole('button', { name: 'Entrar' })).closest('form');
  expect(form).toHaveAttribute('method', 'post');
  expect(form?.getAttribute('action')).not.toContain('token-secreto');
  expect(window.location.href).not.toContain('token-secreto');
  expect(screen.getByLabelText('Senha')).toHaveAttribute('type', 'password');
});
