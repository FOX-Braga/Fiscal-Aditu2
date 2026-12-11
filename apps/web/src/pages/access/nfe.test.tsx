import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router';
import { afterEach, expect, it, vi } from 'vitest';
import { NfeDetailPage, NfeSearchSection } from './nfe';

/* Dados fictícios: CNPJs e chaves sintéticos, nenhum serviço real. */
const company = '65443e9b-1de7-44f9-9e3f-64af5d60edd1';
const runId = '0f6d1c1e-8a55-4c8e-9a8e-2d7d1b0c9f11';
const session = { id: 'ae3b40fb-b096-49be-9b1b-bdc106ae8e55', active: true, administrator: false, csrfHeader: 'X-CSRF-TOKEN',
  csrfParameter: '_csrf', csrfToken: 'token-csrf-teste' };
const run = { id: runId, month: '2026-11', papel: 'EMITIDAS', status: 'CONCLUIDA', startedAt: '2026-12-01T10:00:00Z',
  finishedAt: '2026-12-01T10:08:00Z', message: null,
  summary: { notas: 2, valorTotal: '300.30', autorizadas: 1, canceladas: 1, denegadas: 0, semProtocolo: 0, contagemSieg: 2, siegCompleto: true } };
const note = (chave: string, numero: number, valor: string, situacao: string, nome: string) => ({
  chave, numero, serie: 1, emissao: '2026-11-10T10:00:00-04:00', tipoOperacao: 'SAIDA', naturezaOperacao: 'VENDA',
  emitente: '11222333000181', emitenteNome: 'EMITENTE FICTICIO', emitenteUf: 'MS', destinatario: '44555666000110',
  destinatarioNome: nome, destinatarioUf: 'GO', valor, situacao, statusProtocolo: 100, motivoProtocolo: 'Autorizado o uso da NF-e',
  protocolo: '150260000000001', ufChave: '50', tipoEmissao: '1',
  eventos: situacao === 'CANCELADA' ? [{ tipo: '110111', descricao: 'Cancelamento', data: '2026-11-20T10:00:00-04:00', status: 135, protocolo: '2' }] : [],
  sha256: 'a'.repeat(64),
});

afterEach(() => vi.unstubAllGlobals());

function backend(routes: Record<string, () => Response>) {
  const fetcher = vi.fn(async (url: string, init?: RequestInit) => {
    const route = routes[`${init?.method ?? 'GET'} ${url}`];
    if (!route) throw new Error(`rota não simulada: ${init?.method ?? 'GET'} ${url}`);
    return route();
  });
  vi.stubGlobal('fetch', fetcher);
  return fetcher;
}

function renderAt(path: string) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(<QueryClientProvider client={client}><MemoryRouter initialEntries={[path]}><Routes>
    <Route path="/empresas/:id" element={<NfeSearchSection session={session} companyId={company} />} />
    <Route path="/empresas/:id/nfe/:run" element={<NfeDetailPage session={session} />} />
  </Routes></MemoryRouter></QueryClientProvider>);
}

it('mostra a pesquisa na fila e o histórico com totais', async () => {
  const base = `/api/v1/access/companies/${company}/nfe`;
  const queued = { ...run, id: '1a2b3c4d-5e6f-4a1b-8c2d-3e4f5a6b7c8d', status: 'NA_FILA', finishedAt: null, summary: null };
  backend({
    [`GET ${base}`]: () => Response.json({ available: true, reason: null, run: queued }),
    [`GET ${base}/execucoes`]: () => Response.json([queued, run]),
  });
  renderAt(`/empresas/${company}`);
  expect(await screen.findByText(/na fila: a pesquisa começa quando a auditoria de NFS-e terminar/)).toBeInTheDocument();
  const links = await screen.findAllByRole('link', { name: 'Abrir' });
  expect(links).toHaveLength(1); // a pesquisa na fila ainda não tem resultado
  const row = links[0]?.closest('tr') as HTMLElement;
  expect(within(row).getByText(/R\$\s300,30/)).toBeInTheDocument();
  expect(screen.getByText('Na fila')).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: /Pesquisar/ })).not.toBeInTheDocument();
});

it('sem worker disponível, explica o motivo', async () => {
  const base = `/api/v1/access/companies/${company}/nfe`;
  backend({
    [`GET ${base}`]: () => Response.json({ available: false, reason: 'O worker de pesquisa não está disponível no servidor.', run: null }),
    [`GET ${base}/execucoes`]: () => Response.json([]),
  });
  renderAt(`/empresas/${company}`);
  expect(await screen.findByText('O worker de pesquisa não está disponível no servidor.')).toBeInTheDocument();
});

it('mostra notas por situação, filtra, busca e abre os eventos', async () => {
  backend({
    [`GET /api/v1/access/companies/${company}/nfe/execucoes/${runId}`]: () => Response.json({
      execucao: run,
      sieg: { completo: true, motivoIncompleto: null, contagemInformada: 2, xmlsRecebidos: 2, notasNoEscopo: 2, eventosCompletos: true,
        motivoEventos: null, eventosRecebidos: 1, foraDoEscopo: [], naoLidos: [], duplicadas: [] },
      sefaz: { consultada: false, motivo: 'Consulta de protocolo nas SEFAZ ainda não habilitada.' },
      totais: { quantidade: 2, valorTotal: '300.30', autorizadas: { quantidade: 1, valor: '100.10' }, canceladas: { quantidade: 1, valor: '200.20' },
        denegadas: { quantidade: 0, valor: '0' }, semProtocolo: { quantidade: 0, valor: '0' }, outras: { quantidade: 0, valor: '0' } },
      porUf: { '50': 2 },
      notas: [note('5'.repeat(44), 1, '100.10', 'AUTORIZADA', 'CLIENTE ALFA'), note('6'.repeat(44), 2, '200.20', 'CANCELADA', 'CLIENTE BETA')],
      avisos: [], resultado: { status: 'COMPLETA', motivos: [] },
    }),
  });
  renderAt(`/empresas/${company}/nfe/${runId}`);
  expect(await screen.findByText('CLIENTE ALFA')).toBeInTheDocument();
  expect(screen.getByText(/MS 2/)).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: 'Cancelada (1)' }));
  expect(screen.queryByText('CLIENTE ALFA')).not.toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: '1-2' }));
  expect(screen.getByText(/110111 Cancelamento/)).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: 'Todas (2)' }));
  await userEvent.type(screen.getByLabelText('Buscar nota'), 'alfa');
  expect(screen.queryByText('CLIENTE BETA')).not.toBeInTheDocument();
  expect(screen.getByText('CLIENTE ALFA')).toBeInTheDocument();
});

it('lista incompleta do SIEG aparece como incompleta, nunca como fechada', async () => {
  backend({
    [`GET /api/v1/access/companies/${company}/nfe/execucoes/${runId}`]: () => Response.json({
      execucao: { ...run, status: 'INCONCLUSIVA' }, notas: [],
      resultado: { status: 'INCOMPLETA', motivos: ['SIEG: o SIEG contou 4 NF-e e entregou 3 XMLs'] },
    }),
  });
  renderAt(`/empresas/${company}/nfe/${runId}`);
  expect(await screen.findByText('Lista incompleta.')).toBeInTheDocument();
  expect(screen.getByText('SIEG: o SIEG contou 4 NF-e e entregou 3 XMLs')).toBeInTheDocument();
});
