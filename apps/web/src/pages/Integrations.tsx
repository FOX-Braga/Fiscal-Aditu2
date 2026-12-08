import { useIntegrations } from '../api/queries';
import { authTestLabel, documentationLabel, integrationHealthLabel, integrationModeLabel } from '../domain/labels';
import { formatDateTime } from '../lib/format';
import { IconLock } from '../components/icons';
import { EmptyState, PageHeader, Panel, QueryState, StatusTag } from '../components/ui';

export function IntegrationsPage() {
  const integrations = useIntegrations();
  return (
    <>
      <PageHeader
        title="Integrações"
        description="Fontes e destinos fiscais. Nenhuma integração real está ativa: todas funcionam em modo simulado até haver credenciais autorizadas e contrato confirmado na documentação oficial."
      />
      <div className="mt-5 flex items-start gap-3 rounded-md border border-rule bg-surface px-4 py-3 text-sm text-ink-soft">
        <IconLock className="mt-0.5 shrink-0 text-muted" />
        <p>
          O envio ao SIEG está desligado. Para ligar, são exigidas três condições: integração testada com credencial real,
          escrita habilitada na configuração e aprovação de um supervisor para cada nota.
        </p>
      </div>
      <Panel className="mt-5">
        <QueryState query={integrations}>
          {(items) =>
            items.length === 0 ? (
              <EmptyState title="Nenhuma integração cadastrada" />
            ) : (
              <ul>
                {items.map((integration) => (
                  <li key={integration.id} className="grid gap-x-8 gap-y-3 border-b border-rule px-5 py-5 last:border-b-0 md:grid-cols-[1fr_16rem]">
                    <div>
                      <div className="flex flex-wrap items-center gap-2">
                        <h2 className="font-semibold text-ink">{integration.name}</h2>
                        <StatusTag label={integrationModeLabel[integration.mode]} />
                        <StatusTag label={integrationHealthLabel[integration.health]} />
                      </div>
                      <p className="mt-1 text-sm text-ink-soft">{integration.purpose}</p>
                      <p className="mt-1 text-sm text-muted">{integration.healthDetail}</p>
                      {integration.pendingFromVendor.length > 0 ? (
                        <div className="mt-3">
                          <p className="text-sm font-medium text-ink">Pendente para ativar</p>
                          <ul className="mt-1 list-disc space-y-0.5 pl-5 text-sm text-ink-soft">
                            {integration.pendingFromVendor.map((item) => <li key={item}>{item}</li>)}
                          </ul>
                        </div>
                      ) : null}
                    </div>
                    <ul className="space-y-1.5 text-sm text-ink-soft">
                      <li>{documentationLabel[integration.documentation]}</li>
                      <li>{authTestLabel[integration.authenticatedTest]}</li>
                      <li>{integration.writeEnabled ? 'Escrita habilitada' : 'Somente leitura'}</li>
                      <li className="text-xs text-muted">Verificado em {formatDateTime(integration.checkedAt)}</li>
                    </ul>
                  </li>
                ))}
              </ul>
            )
          }
        </QueryState>
      </Panel>
    </>
  );
}
