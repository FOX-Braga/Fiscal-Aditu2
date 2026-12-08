import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useApi } from './context';
import type { DiscrepancyFilter, HistoryFilter, RecoveryFilter } from './port';

/*
 * Ganchos de leitura (TanStack Query). As chaves seguem o recurso da API,
 * para que uma mutação invalide exatamente o que mudou.
 */

export const keys = {
  session: ['session'] as const,
  companies: ['companies'] as const,
  company: (id: string) => ['companies', id] as const,
  audits: (companyId?: string) => ['audits', { companyId }] as const,
  audit: (id: string) => ['audits', 'detail', id] as const,
  discrepancies: (filter: DiscrepancyFilter) => ['discrepancies', filter] as const,
  recoveries: (filter: RecoveryFilter) => ['recoveries', filter] as const,
  recovery: (id: string) => ['recoveries', 'detail', id] as const,
  integrations: ['integrations'] as const,
  history: (filter: HistoryFilter) => ['history', filter] as const,
};

export function useSession() {
  const api = useApi();
  return useQuery({ queryKey: keys.session, queryFn: () => api.getSession(), staleTime: Infinity });
}

export function useCompanies() {
  const api = useApi();
  return useQuery({ queryKey: keys.companies, queryFn: () => api.listCompanies() });
}

export function useCompany(id: string) {
  const api = useApi();
  return useQuery({ queryKey: keys.company(id), queryFn: () => api.getCompany(id) });
}

export function useAudits(companyId?: string) {
  const api = useApi();
  return useQuery({ queryKey: keys.audits(companyId), queryFn: () => api.listAudits({ companyId }) });
}

export function useAudit(id: string) {
  const api = useApi();
  return useQuery({ queryKey: keys.audit(id), queryFn: () => api.getAudit(id) });
}

export function useDiscrepancies(filter: DiscrepancyFilter) {
  const api = useApi();
  return useQuery({ queryKey: keys.discrepancies(filter), queryFn: () => api.listDiscrepancies(filter) });
}

export function useRecoveries(filter: RecoveryFilter = {}) {
  const api = useApi();
  return useQuery({ queryKey: keys.recoveries(filter), queryFn: () => api.listRecoveries(filter) });
}

export function useRecovery(id: string | undefined) {
  const api = useApi();
  return useQuery({
    queryKey: keys.recovery(id ?? 'none'),
    queryFn: () => api.getRecovery(id ?? ''),
    enabled: Boolean(id),
  });
}

export function useIntegrations() {
  const api = useApi();
  return useQuery({ queryKey: keys.integrations, queryFn: () => api.listIntegrations() });
}

export function useHistory(filter: HistoryFilter = {}) {
  const api = useApi();
  return useQuery({ queryKey: keys.history(filter), queryFn: () => api.listHistory(filter) });
}

export function useApproveDelivery() {
  const api = useApi();
  const client = useQueryClient();
  return useMutation({
    mutationFn: (recoveryId: string) => api.approveDelivery(recoveryId),
    onSuccess: async () => {
      await Promise.all(
        ['recoveries', 'discrepancies', 'audits', 'companies', 'history'].map((key) =>
          client.invalidateQueries({ queryKey: [key] }),
        ),
      );
    },
  });
}
