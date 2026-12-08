import { createContext, useContext, type ReactNode } from 'react';
import { createDemoApi, type DemoControls } from './demo/demoApi';
import type { FiscalAuditApi } from './port';

/*
 * Seleção do adaptador de dados.
 *
 * VITE_DATA_SOURCE=demo (padrão): massa fictícia em memória.
 * Qualquer outro valor é recusado até existir um adaptador HTTP para /api/v1:
 * a interface nunca cai silenciosamente para dados de demonstração.
 */

export interface ApiBundle {
  api: FiscalAuditApi;
  /** Presente só no modo demonstração. */
  demo?: DemoControls;
}

export function createApiFromEnvironment(): ApiBundle {
  const source = import.meta.env.VITE_DATA_SOURCE ?? 'demo';
  if (source !== 'demo') {
    throw new Error(
      `VITE_DATA_SOURCE="${String(source)}" não é suportado ainda. A API real (/api/v1) não foi implementada; use "demo".`,
    );
  }
  const demoApi = createDemoApi();
  return { api: demoApi, demo: demoApi.controls };
}

const ApiContext = createContext<ApiBundle | null>(null);

export function ApiProvider({ value, children }: { value: ApiBundle; children: ReactNode }) {
  return <ApiContext.Provider value={value}>{children}</ApiContext.Provider>;
}

export function useApiBundle(): ApiBundle {
  const bundle = useContext(ApiContext);
  if (!bundle) throw new Error('useApi precisa estar dentro de <ApiProvider>.');
  return bundle;
}

export function useApi(): FiscalAuditApi {
  return useApiBundle().api;
}
