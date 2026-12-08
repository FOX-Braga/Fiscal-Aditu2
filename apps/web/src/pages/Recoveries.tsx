import { Link, useSearchParams } from 'react-router';
import { useApproveDelivery, useCompanies, useRecoveries, useRecovery, useSession } from '../api/queries';
import { recoveryStateLabel, sourceLabel } from '../domain/labels';
import { recoveryState, type RecoveryJob } from '../domain/schemas';
import { formatAccessKey, formatBytes, formatDateTime, shortHash } from '../lib/format';
import { Drawer } from '../components/Drawer';
import { IconCheck, IconCross, IconVault } from '../components/icons';
import { Button, DefinitionList, EmptyState, ErrorState, Mono, PageHeader, Panel, QueryState, StatusTag, Td, Th, cx } from '../components/ui';

const outcomeText: Record<RecoveryJob['attempts'][number]['outcome'], { text: string; className: string }> = {
  ENCONTRADO: { text: 'Encontrado', className: 'text-matched' },
  NAO_ENCONTRADO: { text: 'Não encontrado', className: 'text-muted' },
  ERRO: { text: 'Erro', className: 'text-missing' },
  XML_INVALIDO: { text: 'XML inválido', className: 'text-missing' },
};

const checkText: Record<NonNullable<RecoveryJob['xml']>['validations'][number]['check'], string> = {
  PARSER_SEGURO: 'Leitura segura',
  XSD: 'Estrutura (XSD)',
  IDENTIDADE: 'Identidade fiscal',
  EMPRESA: 'Pertence à empresa',
  ASSINATURA: 'Assinatura digital',
  DUPLICIDADE: 'Sem duplicidade no SIEG',
};

function Cascade({ job }: { job: RecoveryJob }) {
  return (
    <ol className="relative ml-3 border-l border-rule">
      {job.attempts.map((attempt) => (
        <li key={attempt.order} className="relative pb-4 pl-6 last:pb-0">
          <span
            className={cx(
              'absolute -left-[9px] top-0.5 flex size-[18px] items-center justify-center rounded-full border bg-surface text-[0.65rem] font-semibold',
              attempt.outcome === 'ENCONTRADO' ? 'border-matched text-matched' : 'border-rule-strong text-muted',
            )}
            aria-hidden="true"
          >
            {attempt.order}
          </span>
          <p className="text-sm">
            <span className="font-medium text-ink">{sourceLabel[attempt.source]}</span>
            <span className={cx('ml-2', outcomeText[attempt.outcome].className)}>{outcomeText[attempt.outcome].text}</span>
          </p>
          <p className="text-sm text-muted">{attempt.detail}</p>
          <p className="text-xs text-muted">{formatDateTime(attempt.at)}</p>
        </li>
      ))}
    </ol>
  );
}

function canApprove(job: RecoveryJob): boolean {
  return (
    (job.state === 'AGUARDANDO_REVISAO' || job.state === 'AGUARDANDO_APROVACAO') &&
    Boolean(job.xml) &&
    (job.xml?.validations.every((v) => v.passed) ?? false)
  );
}

function RecoveryDetail({ job }: { job: RecoveryJob }) {
  const session = useSession();
  const approve = useApproveDelivery();
  const isSupervisor = session.data?.role === 'SUPERVISOR' || session.data?.role === 'ADMINISTRADOR';
  const blockedByValidation = job.xml?.validations.some((v) => !v.passed) ?? false;

  return (
    <div className="space-y-7">
      <div>
        <StatusTag label={recoveryStateLabel[job.state]} />
        {job.reviewReason ? <p className="mt-2 text-sm text-ink-soft">{job.reviewReason}</p> : null}
        <p className="mt-3 text-xs text-muted">Chave</p>
        <Mono className="break-all">{formatAccessKey(job.accessKey)}</Mono>
      </div>

      <section aria-label="Busca nas fontes">
        <h3 className="mb-3 text-sm font-semibold text-ink">Busca nas fontes autorizadas, em ordem</h3>
        <Cascade job={job} />
      </section>

      {job.xml ? (
        <section aria-label="XML recuperado">
          <h3 className="mb-2 flex items-center gap-2 text-sm font-semibold text-ink">
            <IconVault size={16} /> XML original guardado no cofre
          </h3>
          <DefinitionList
            items={[
              ['Origem', sourceLabel[job.xml.source]],
              ['SHA-256', <Mono key="h" className="break-all" >{job.xml.sha256}</Mono>],
              ['Tamanho', formatBytes(job.xml.sizeBytes)],
              ['Guardado em', formatDateTime(job.xml.storedAt)],
            ]}
          />
          <ul className="mt-3 divide-y divide-rule rounded-md border border-rule">
            {job.xml.validations.map((v) => (
              <li key={v.check} className="flex items-start gap-2.5 px-3 py-2 text-sm">
                {v.passed ? <IconCheck size={16} className="mt-0.5 shrink-0 text-matched" /> : <IconCross size={16} className="mt-0.5 shrink-0 text-missing" />}
                <span>
                  <span className="font-medium text-ink">{checkText[v.check]}</span>
                  <span className="block text-muted">{v.detail}</span>
                </span>
              </li>
            ))}
          </ul>
          <p className="mt-2 text-xs text-muted">Hash e validações simulados no modo demonstração. O XML original nunca é alterado.</p>
        </section>
      ) : null}

      {job.delivery ? (
        <section aria-label="Entrega ao SIEG">
          <h3 className="mb-2 text-sm font-semibold text-ink">Entrega ao SIEG</h3>
          <DefinitionList
            items={[
              ['Aprovada por', job.delivery.approvedBy ?? '—'],
              ['Aprovada em', job.delivery.approvedAt ? formatDateTime(job.delivery.approvedAt) : '—'],
              ['Enviada em', job.delivery.sentAt ? formatDateTime(job.delivery.sentAt) : '—'],
              ['Confirmada em', job.delivery.confirmedAt ? formatDateTime(job.delivery.confirmedAt) : 'Aguardando reconsulta'],
              ['Evidência', job.delivery.confirmationEvidence ?? '—'],
            ]}
          />
          {job.delivery.note ? <p className="mt-3 rounded-md bg-review-tint px-3 py-2 text-sm text-ink">{job.delivery.note}</p> : null}
        </section>
      ) : null}

      {job.state === 'AGUARDANDO_REVISAO' || job.state === 'AGUARDANDO_APROVACAO' ? (
        <section aria-label="Decisão" className="border-t border-rule pt-5">
          {blockedByValidation ? (
            <p className="text-sm text-missing">O envio está bloqueado: o XML não passou em todas as validações.</p>
          ) : !isSupervisor ? (
            <p className="text-sm text-muted">Só supervisores aprovam envios ao SIEG.</p>
          ) : (
            <>
              <p className="mb-3 text-sm text-ink-soft">
                Ao aprovar, o sistema confere de novo se a nota já existe no SIEG, envia o XML e só marca como confirmada depois
                de encontrá-la numa nova consulta.
              </p>
              <Button variant="primary" disabled={!canApprove(job) || approve.isPending} onClick={() => approve.mutate(job.id)}>
                {approve.isPending ? 'Enviando e reconsultando…' : 'Aprovar envio ao SIEG'}
              </Button>
              {approve.error ? <ErrorState error={approve.error} /> : null}
            </>
          )}
        </section>
      ) : null}
      {approve.isSuccess && job.state === 'CONFIRMADA' ? (
        <p role="status" className="rounded-md bg-matched-tint px-3 py-2 text-sm text-matched">Envio aprovado. Nota confirmada no SIEG por reconsulta.</p>
      ) : null}
    </div>
  );
}

export function RecoveriesPage() {
  const [params, setParams] = useSearchParams();
  const state = recoveryState.safeParse(params.get('estado')).data;
  const companyId = params.get('empresa') ?? undefined;
  const selectedId = params.get('id') ?? undefined;
  const recoveries = useRecoveries({ companyId, state });
  const selected = useRecovery(selectedId);
  const companies = useCompanies();

  const setParam = (name: string, value: string | undefined) => {
    const next = new URLSearchParams(params);
    if (value) next.set(name, value);
    else next.delete(name);
    setParams(next);
  };

  return (
    <>
      <PageHeader
        title="Recuperações"
        description="Busca do XML original das notas ausentes no SIEG, validação, envio aprovado e confirmação por nova consulta."
      />
      <div className="mt-5 flex flex-wrap gap-2" role="group" aria-label="Filtrar por situação">
        {[undefined, ...recoveryState.options].map((option) => (
          <button
            key={option ?? 'todas'}
            type="button"
            aria-pressed={state === option}
            onClick={() => setParam('estado', option)}
            className={cx(
              'rounded-md border px-2.5 py-1 text-sm',
              state === option ? 'border-brand bg-brand-tint text-brand-strong' : 'border-rule bg-surface text-ink-soft hover:border-rule-strong',
            )}
          >
            {option ? recoveryStateLabel[option].text : 'Todas'}
          </button>
        ))}
        {companyId ? (
          <button type="button" onClick={() => setParam('empresa', undefined)} className="ml-2 text-sm text-brand hover:underline">
            Mostrar todas as empresas
          </button>
        ) : null}
      </div>

      <Panel className="mt-4 overflow-x-auto">
        <QueryState query={recoveries}>
          {(items) =>
            items.length === 0 ? (
              <EmptyState title="Nenhuma recuperação nessa situação" />
            ) : (
              <table className="w-full min-w-[52rem]">
                <caption className="sr-only">Recuperações</caption>
                <thead>
                  <tr><Th>Chave</Th><Th>Empresa</Th><Th>Situação</Th><Th>Fonte do XML</Th><Th>Atualizada em</Th></tr>
                </thead>
                <tbody>
                  {items.map((job) => (
                    <tr key={job.id} className={cx('hover:bg-paper/70', job.id === selectedId && 'bg-brand-tint/60')}>
                      <Td>
                        <button type="button" onClick={() => setParam('id', job.id)} className="text-left text-brand hover:underline">
                          <Mono>{job.accessKey.slice(0, 20)}…</Mono>
                        </button>
                      </Td>
                      <Td className="max-w-56 truncate">{companies.data?.find((c) => c.id === job.companyId)?.name ?? job.companyId}</Td>
                      <Td><StatusTag label={recoveryStateLabel[job.state]} /></Td>
                      <Td>{job.xml ? <>{sourceLabel[job.xml.source]} <Mono className="text-xs text-muted">{shortHash(job.xml.sha256)}</Mono></> : <span className="text-muted">Nenhuma fonte devolveu</span>}</Td>
                      <Td className="text-muted">{formatDateTime(job.updatedAt)}</Td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )
          }
        </QueryState>
      </Panel>

      <Drawer
        open={Boolean(selectedId)}
        onClose={() => setParam('id', undefined)}
        title="Recuperação do XML"
        description={selected.data ? companies.data?.find((c) => c.id === selected.data.companyId)?.name : undefined}
      >
        <QueryState query={selected} skeletonRows={6}>
          {(job) => (
            <>
              <RecoveryDetail key={job.id} job={job} />
              <p className="mt-6 text-xs text-muted">
                <Link to={`/divergencias?id=${job.discrepancyId}`} className="text-brand hover:underline">Ver a divergência de origem</Link>
              </p>
            </>
          )}
        </QueryState>
      </Drawer>
    </>
  );
}
