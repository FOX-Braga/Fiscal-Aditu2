import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { useState } from 'react';
import { createBrowserRouter, RouterProvider, type RouteObject } from 'react-router';
import { ApiProvider, type ApiBundle } from './api/context';
import { NotFoundError } from './api/port';
import { AppShell } from './components/AppShell';
import { AuditDetailPage, AuditsPage } from './pages/Audits';
import { CompaniesPage, CompanyDetailPage } from './pages/Companies';
import { Dashboard } from './pages/Dashboard';
import { DiscrepanciesPage } from './pages/Discrepancies';
import { HistoryPage } from './pages/History';
import { IntegrationsPage } from './pages/Integrations';
import { NotFoundPage } from './pages/NotFound';
import { RecoveriesPage } from './pages/Recoveries';

export const routes: RouteObject[] = [
  {
    path: '/',
    element: <AppShell />,
    children: [
      { index: true, element: <Dashboard /> },
      { path: 'empresas', element: <CompaniesPage /> },
      { path: 'empresas/:id', element: <CompanyDetailPage /> },
      { path: 'auditorias', element: <AuditsPage /> },
      { path: 'auditorias/:id', element: <AuditDetailPage /> },
      { path: 'divergencias', element: <DiscrepanciesPage /> },
      { path: 'recuperacoes', element: <RecoveriesPage /> },
      { path: 'integracoes', element: <IntegrationsPage /> },
      { path: 'historico', element: <HistoryPage /> },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
];

export function createQueryClient(): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: {
        staleTime: 30_000,
        refetchOnWindowFocus: false,
        // Recurso inexistente ou sem acesso não é repetido; falhas transitórias, uma vez.
        retry: (failureCount, error) => !(error instanceof NotFoundError) && failureCount < 1,
      },
    },
  });
}

export function App({ api }: { api: ApiBundle }) {
  const [client] = useState(createQueryClient);
  const [router] = useState(() => createBrowserRouter(routes));
  return (
    <ApiProvider value={api}>
      <QueryClientProvider client={client}>
        <RouterProvider router={router} />
      </QueryClientProvider>
    </ApiProvider>
  );
}
