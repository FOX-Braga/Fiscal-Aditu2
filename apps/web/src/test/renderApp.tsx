import { QueryClientProvider } from '@tanstack/react-query';
import { render } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { ApiProvider } from '../api/context';
import { createDemoApi } from '../api/demo/demoApi';
import { createQueryClient, routes } from '../App';

/** Monta a aplicação inteira numa rota, com o adaptador de demonstração sem latência. */
export function renderApp(path: string) {
  const demoApi = createDemoApi({ latencyMs: 0, now: () => new Date('2026-12-08T13:00:00.000Z') });
  const client = createQueryClient();
  client.setDefaultOptions({ queries: { ...client.getDefaultOptions().queries, retry: false } });
  const router = createMemoryRouter(routes, { initialEntries: [path] });
  const utils = render(
    <ApiProvider value={{ api: demoApi, demo: demoApi.controls }}>
      <QueryClientProvider client={client}>
        <RouterProvider router={router} />
      </QueryClientProvider>
    </ApiProvider>,
  );
  return { ...utils, api: demoApi, router };
}
