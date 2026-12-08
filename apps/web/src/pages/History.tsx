import { useSearchParams } from 'react-router';
import { useCompanies, useHistory } from '../api/queries';
import { historyEntrySchema, type HistoryEntry } from '../domain/schemas';
import { formatDateTime } from '../lib/format';
import { EmptyState, Mono, PageHeader, Panel, QueryState, Td, Th, cx } from '../components/ui';

const categoryText: Record<HistoryEntry['category'], string> = {
  AUDITORIA: 'Auditoria',
  RECUPERACAO: 'Recuperação',
  ENTREGA: 'Entrega',
  ACESSO: 'Acesso',
  INTEGRACAO: 'Integração',
  CERTIFICADO: 'Certificado',
};

const outcomeStyle: Record<HistoryEntry['outcome'], { text: string; className: string }> = {
  SUCESSO: { text: 'Sucesso', className: 'text-matched' },
  ALERTA: { text: 'Alerta', className: 'text-review' },
  FALHA: { text: 'Falha', className: 'text-missing' },
  NEGADO: { text: 'Negado', className: 'font-semibold text-missing' },
};

const categories = historyEntrySchema.shape.category.options;

export function HistoryPage() {
  const [params, setParams] = useSearchParams();
  const category = historyEntrySchema.shape.category.safeParse(params.get('categoria')).data;
  const history = useHistory({ category });
  const companies = useCompanies();

  return (
    <>
      <PageHeader
        title="Histórico"
        description="Trilha de auditoria: o que o sistema e cada pessoa fizeram, com o identificador de correlação para rastrear nos logs."
      />
      <div className="mt-5 flex flex-wrap gap-2" role="group" aria-label="Filtrar por categoria">
        {[undefined, ...categories].map((option) => (
          <button
            key={option ?? 'todas'}
            type="button"
            aria-pressed={category === option}
            onClick={() => setParams(option ? { categoria: option } : {})}
            className={cx(
              'rounded-md border px-2.5 py-1 text-sm',
              category === option ? 'border-brand bg-brand-tint text-brand-strong' : 'border-rule bg-surface text-ink-soft hover:border-rule-strong',
            )}
          >
            {option ? categoryText[option] : 'Todas'}
          </button>
        ))}
      </div>
      <Panel className="mt-4 overflow-x-auto">
        <QueryState query={history}>
          {(items) =>
            items.length === 0 ? (
              <EmptyState title="Nenhum registro nessa categoria" />
            ) : (
              <table className="w-full min-w-[58rem]">
                <caption className="sr-only">Histórico de operações</caption>
                <thead>
                  <tr><Th>Quando</Th><Th>Quem</Th><Th>Categoria</Th><Th>O que aconteceu</Th><Th>Resultado</Th><Th>Correlação</Th></tr>
                </thead>
                <tbody>
                  {items.map((entry) => (
                    <tr key={entry.id}>
                      <Td className="whitespace-nowrap text-muted">{formatDateTime(entry.at)}</Td>
                      <Td className="whitespace-nowrap">{entry.actor}</Td>
                      <Td>{categoryText[entry.category]}</Td>
                      <Td>
                        {entry.summary}
                        {entry.companyId ? (
                          <span className="block text-xs text-muted">{companies.data?.find((c) => c.id === entry.companyId)?.name}</span>
                        ) : null}
                      </Td>
                      <Td className={outcomeStyle[entry.outcome].className}>{outcomeStyle[entry.outcome].text}</Td>
                      <Td><Mono className="text-xs text-muted">{entry.correlationId}</Mono></Td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )
          }
        </QueryState>
      </Panel>
    </>
  );
}
