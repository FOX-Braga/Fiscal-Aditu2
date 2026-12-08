import { Link, useParams, useSearchParams } from 'react-router';
import { useAudit, useAudits, useCompanies, useDiscrepancies } from '../api/queries';
import { auditStatusLabel, discrepancyKindLabel, discrepancyStateLabel, sourceLabel } from '../domain/labels';
import { auditStatus, type AuditRun, type Company, type SourceSnapshot } from '../domain/schemas';
import { capitalizeFirst, formatCompetence, formatDateTime, formatInteger, formatMoney } from '../lib/format';
import { NoComparisonStrip, ReconciliationStrip, StripLegend } from '../components/ReconciliationStrip';
import { IconAlert, IconCheck, IconChevronLeft } from '../components/icons';
import { EmptyState, PageHeader, Panel, QueryState, Section, StatusTag, Td, Th, cx } from '../components/ui';

const completenessText: Record<SourceSnapshot['completeness'], { text: string; ok: boolean }> = {
  COMPLETA: { text: 'Completa', ok: true },
  INCOMPLETA: { text: 'Incompleta', ok: false },
  INDISPONIVEL: { text: 'Fora do ar ou não consultada', ok: false },
};

function companyName(companies: Company[] | undefined, id: string): string {
  return companies?.find((c) => c.id === id)?.name ?? id;
}

export function AuditsPage() {
  const [params, setParams] = useSearchParams();
  const status = auditStatus.safeParse(params.get('status')).data;
  const audits = useAudits();
  const companies = useCompanies();

  return (
    <>
      <PageHeader
        title="Auditorias"
        description="Cada auditoria compara o inventário nacional com o do SIEG para uma empresa e uma competência. Fonte incompleta nunca vira conciliação."
      />
      <div className="mt-5 flex flex-wrap gap-2" role="group" aria-label="Filtrar por resultado">
        {[undefined, ...auditStatus.options].map((option) => (
          <button
            key={option ?? 'todas'}
            type="button"
            aria-pressed={status === option}
            onClick={() => setParams(option ? { status: option } : {})}
            className={cx(
              'rounded-md border px-2.5 py-1 text-sm',
              status === option ? 'border-brand bg-brand-tint text-brand-strong' : 'border-rule bg-surface text-ink-soft hover:border-rule-strong',
            )}
          >
            {option ? auditStatusLabel[option].text : 'Todas'}
          </button>
        ))}
      </div>
      <Panel className="mt-4 overflow-x-auto">
        <QueryState query={audits}>
          {(items) => {
            const filtered = items.filter((a) => !status || a.status === status);
            if (filtered.length === 0) return <EmptyState title="Nenhuma auditoria com esse resultado" />;
            return (
              <table className="w-full min-w-[48rem]">
                <caption className="sr-only">Auditorias</caption>
                <thead>
                  <tr><Th>Empresa</Th><Th>Competência</Th><Th>Resultado</Th><Th className="w-[34%]">Conciliação</Th><Th>Concluída em</Th></tr>
                </thead>
                <tbody>
                  {filtered.map((audit) => (
                    <tr key={audit.id} className="hover:bg-paper/70">
                      <Td><Link to={`/auditorias/${audit.id}`} className="font-medium text-ink hover:text-brand hover:underline">{companyName(companies.data, audit.companyId)}</Link></Td>
                      <Td>{capitalizeFirst(formatCompetence(audit.competence))}</Td>
                      <Td><StatusTag label={auditStatusLabel[audit.status]} /></Td>
                      <Td>{audit.result ? <ReconciliationStrip result={audit.result} /> : <NoComparisonStrip reason="Sem comparação" />}</Td>
                      <Td className="text-muted">{audit.finishedAt ? formatDateTime(audit.finishedAt) : 'Em andamento'}</Td>
                    </tr>
                  ))}
                </tbody>
              </table>
            );
          }}
        </QueryState>
      </Panel>
    </>
  );
}

function SourceCard({ snapshot }: { snapshot: SourceSnapshot }) {
  const status = completenessText[snapshot.completeness];
  return (
    <div className="p-5">
      <p className="text-sm text-muted">{snapshot.role === 'REFERENCIA' ? 'Referência' : 'Destino'}</p>
      <p className="font-semibold text-ink">{sourceLabel[snapshot.source]}</p>
      <p className="num mt-2 text-2xl font-semibold text-ink">
        {snapshot.documentCount !== undefined ? formatInteger(snapshot.documentCount) : '—'}
        <span className="ml-1.5 text-sm font-normal text-muted">documentos</span>
      </p>
      <p className={cx('mt-2 flex items-center gap-1.5 text-sm', status.ok ? 'text-matched' : 'text-missing')}>
        {status.ok ? <IconCheck size={16} /> : <IconAlert size={16} />}
        <span>
          {status.text}
          {snapshot.capturedAt ? <span className="text-muted">, capturado em {formatDateTime(snapshot.capturedAt)}</span> : null}
        </span>
      </p>
      {snapshot.note ? <p className="mt-1 text-sm text-muted">{snapshot.note}</p> : null}
    </div>
  );
}

function ResultTable({ audit }: { audit: AuditRun }) {
  const r = audit.result;
  if (!r) return null;
  const rows: Array<[string, number, string | undefined]> = [
    ['Em comum nas duas fontes', r.matched, undefined],
    ['Ausentes no SIEG', r.missingInDestination, `/divergencias?auditoria=${audit.id}&tipo=AUSENTE_NO_SIEG`],
    ['Recuperadas e confirmadas no SIEG', r.recovery.confirmed, `/recuperacoes?empresa=${audit.companyId}&estado=CONFIRMADA`],
    ['Aguardando revisão', r.recovery.inReview, `/recuperacoes?empresa=${audit.companyId}&estado=AGUARDANDO_REVISAO`],
    ['Indisponíveis nas fontes autorizadas', r.recovery.unavailable, `/recuperacoes?empresa=${audit.companyId}&estado=INDISPONIVEL`],
    ['Só no SIEG (em investigação, nunca excluídas)', r.onlyInDestination, `/divergencias?auditoria=${audit.id}&tipo=EXCLUSIVO_DO_SIEG`],
    ['Valor divergente', r.amountMismatch, `/divergencias?auditoria=${audit.id}&tipo=VALOR_DIVERGENTE`],
    ['Situação divergente', r.statusMismatch, `/divergencias?auditoria=${audit.id}&tipo=SITUACAO_DIVERGENTE`],
  ];
  return (
    <table className="w-full">
      <caption className="sr-only">Resultado da comparação</caption>
      <tbody>
        {rows.map(([label, value, to], index) => (
          <tr key={label}>
            <Td className={cx(index >= 2 && index <= 4 && 'pl-9 text-ink-soft')}>
              {to && value > 0 ? <Link to={to} className="hover:text-brand hover:underline">{label}</Link> : label}
            </Td>
            <Td align="right" className="num w-32 font-medium">{formatInteger(value)}</Td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}

export function AuditDetailPage() {
  const { id = '' } = useParams();
  const audit = useAudit(id);
  const companies = useCompanies();
  const discrepancies = useDiscrepancies({ auditId: id });

  return (
    <>
      <Link to="/auditorias" className="mb-3 inline-flex items-center gap-1 text-sm text-brand hover:underline">
        <IconChevronLeft size={16} /> Auditorias
      </Link>
      <QueryState query={audit}>
        {(a) => (
          <>
            <PageHeader
              title={`${companyName(companies.data, a.companyId)}`}
              description={`${capitalizeFirst(formatCompetence(a.competence))}, NFS-e emitidas, iniciada em ${formatDateTime(a.startedAt)}`}
              aside={<StatusTag label={auditStatusLabel[a.status]} />}
            />
            {a.statusReason ? <p className="mt-4 max-w-3xl text-ink-soft">{a.statusReason}</p> : null}

            <Section title="Fontes comparadas" description="A comparação só vale se as duas fontes estiverem completas e com o mesmo escopo.">
              <Panel className="grid divide-rule md:grid-cols-2 md:divide-x max-md:divide-y">
                {a.sources.map((s) => <SourceCard key={s.source} snapshot={s} />)}
              </Panel>
            </Section>

            <Section title="Resultado">
              {a.result ? (
                <Panel>
                  <div className="border-b border-rule p-5">
                    <ReconciliationStrip result={a.result} size="large" />
                    <div className="mt-4"><StripLegend /></div>
                  </div>
                  <ResultTable audit={a} />
                </Panel>
              ) : (
                <Panel className="p-5">
                  <NoComparisonStrip reason="Sem resultado de comparação. A auditoria será repetida quando as duas fontes estiverem completas." />
                </Panel>
              )}
            </Section>
          </>
        )}
      </QueryState>

      <Section title="Divergências desta auditoria">
        <Panel className="overflow-x-auto">
          <QueryState query={discrepancies} skeletonRows={4}>
            {(items) =>
              items.length === 0 ? (
                <EmptyState title="Nenhuma divergência">Ou as fontes conferem, ou a auditoria não chegou a comparar.</EmptyState>
              ) : (
                <table className="w-full min-w-[40rem]">
                  <caption className="sr-only">Divergências da auditoria</caption>
                  <thead><tr><Th>Nota</Th><Th>Tipo</Th><Th>Situação</Th><Th align="right">Valor</Th></tr></thead>
                  <tbody>
                    {items.map((d) => (
                      <tr key={d.id} className="hover:bg-paper/70">
                        <Td><Link className="text-brand hover:underline" to={`/divergencias?auditoria=${id}&id=${d.id}`}>Nota {d.document.number}</Link></Td>
                        <Td><StatusTag label={discrepancyKindLabel[d.kind]} /></Td>
                        <Td><StatusTag label={discrepancyStateLabel[d.state]} /></Td>
                        <Td align="right" className="num">{formatMoney(d.document.amount)}</Td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              )
            }
          </QueryState>
        </Panel>
      </Section>
    </>
  );
}
