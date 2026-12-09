import { Link } from 'react-router';
import { useAudits, useCompanies, useDiscrepancies, useIntegrations, useRecoveries } from '../api/queries';
import { auditStatusLabel, integrationHealthLabel } from '../domain/labels';
import type { AuditRun, Company, Discrepancy, Integration, RecoveryJob } from '../domain/schemas';
import { formatCnpj } from '../lib/cnpj';
import { formatCompetence, formatDateTime, formatInteger } from '../lib/format';
import { NoComparisonStrip, ReconciliationStrip, StripLegend } from '../components/ReconciliationStrip';
import { IconChevronRight } from '../components/icons';
import { ErrorState, Mono, PageHeader, Panel, Section, SkeletonRows, StatusTag, cx, toneDot } from '../components/ui';

export function latestAuditByCompany(audits: AuditRun[]): Map<string, AuditRun> {
  const latest = new Map<string, AuditRun>();
  for (const audit of audits) {
    const current = latest.get(audit.companyId);
    if (!current || audit.competence > current.competence) latest.set(audit.companyId, audit);
  }
  return latest;
}

function noComparisonReason(audit: AuditRun): string {
  const failing = audit.sources.find((s) => s.completeness !== 'COMPLETA');
  const sourceName = failing?.source === 'SIEG' ? 'SIEG' : 'Ambiente Nacional';
  if (audit.status === 'BLOQUEADA') return audit.statusReason ?? 'Auditoria bloqueada.';
  if (failing?.completeness === 'INCOMPLETA') return `Sem comparação: inventário do ${sourceName} incompleto.`;
  if (failing?.completeness === 'INDISPONIVEL') return `Sem comparação: ${sourceName} fora do ar.`;
  return 'Sem comparação.';
}

export function CompanyRow({ company, audit, href }: {
  company: Pick<Company, 'id' | 'name' | 'cnpj'>;
  audit?: AuditRun | undefined;
  href?: string;
}) {
  const reference = audit?.sources.find((s) => s.role === 'REFERENCIA');
  const destination = audit?.sources.find((s) => s.role === 'DESTINO');
  const layout = 'group grid grid-cols-1 items-center gap-x-8 gap-y-3 px-5 py-4 md:grid-cols-[minmax(14rem,18rem)_1fr_8.5rem]';
  const row = <>
        <div className="min-w-0">
          <p className="truncate font-medium text-ink group-hover:text-brand">{company.name}</p>
          <p className="mt-0.5 flex flex-wrap items-center gap-2 text-xs text-muted">
            <Mono>{formatCnpj(company.cnpj)}</Mono>
            {audit ? <StatusTag label={auditStatusLabel[audit.status]} /> : null}
          </p>
        </div>
        <div className="min-w-0">
          {audit?.result ? (
            <ReconciliationStrip result={audit.result} />
          ) : audit ? (
            <NoComparisonStrip reason={noComparisonReason(audit)} />
          ) : (
            <NoComparisonStrip reason={href ? 'Nenhuma auditoria executada.' : 'Resultados fiscais indisponíveis no painel.'} />
          )}
        </div>
        <dl className="num grid grid-cols-[auto_auto] justify-end gap-x-3 text-right text-xs max-md:justify-start max-md:text-left">
          <dt className="text-muted">Nacional</dt>
          <dd className="text-ink">{reference?.documentCount !== undefined ? formatInteger(reference.documentCount) : '—'}</dd>
          <dt className="text-muted">SIEG</dt>
          <dd className="text-ink">{destination?.documentCount !== undefined ? formatInteger(destination.documentCount) : '—'}</dd>
        </dl>
      </>;
  return (
    <li className="border-b border-rule last:border-b-0">
      {href ? <Link to={href} className={`${layout} hover:bg-paper/70`}>{row}</Link> : <div className={layout}>{row}</div>}
    </li>
  );
}

interface ActionItem {
  key: string;
  count: number;
  text: string;
  to: string;
  tone: Parameters<typeof toneDot>[0];
}

export function buildActionItems(
  audits: AuditRun[],
  recoveries: RecoveryJob[],
  discrepancies: Discrepancy[],
  companies: Company[],
): ActionItem[] {
  const review = recoveries.filter((r) => r.state === 'AGUARDANDO_REVISAO' || r.state === 'AGUARDANDO_APROVACAO').length;
  const quarantine = recoveries.filter((r) => r.state === 'QUARENTENA').length;
  const unavailable = recoveries.filter((r) => r.state === 'INDISPONIVEL').length;
  const investigating = discrepancies.filter((d) => d.state === 'EM_INVESTIGACAO').length;
  const mismatch = discrepancies.filter(
    (d) => (d.kind === 'VALOR_DIVERGENTE' || d.kind === 'SITUACAO_DIVERGENTE') && d.state !== 'RESOLVIDA',
  ).length;
  const inconclusive = audits.filter((a) => a.status === 'INCONCLUSIVA').length;
  const blocked = audits.filter((a) => a.status === 'BLOQUEADA').length;
  const expiring = companies.filter((c) => c.certificate.status === 'EXPIRANDO').length;

  const items: ActionItem[] = [
    { key: 'review', count: review, text: 'XMLs recuperados aguardando sua revisão antes do envio ao SIEG', to: '/recuperacoes?estado=AGUARDANDO_REVISAO', tone: 'review' },
    { key: 'quarantine', count: quarantine, text: 'XML inválido isolado em quarentena', to: '/recuperacoes?estado=QUARENTENA', tone: 'missing' },
    { key: 'unavailable', count: unavailable, text: 'Notas que nenhuma fonte autorizada devolveu: peça o XML ao prestador', to: '/recuperacoes?estado=INDISPONIVEL', tone: 'neutral' },
    { key: 'mismatch', count: mismatch, text: 'Notas com valor ou situação diferente entre as fontes', to: '/divergencias?situacao=AGUARDANDO_REVISAO', tone: 'review' },
    { key: 'investigating', count: investigating, text: 'Notas que só existem no SIEG ou estão duplicadas lá', to: '/divergencias?situacao=EM_INVESTIGACAO', tone: 'extra' },
    { key: 'inconclusive', count: inconclusive, text: 'Auditorias inconclusivas por fonte incompleta ou fora do ar', to: '/auditorias?status=INCONCLUSIVA', tone: 'neutral' },
    { key: 'blocked', count: blocked, text: 'Empresas bloqueadas por certificado expirado', to: '/empresas', tone: 'missing' },
    { key: 'expiring', count: expiring, text: 'Certificados que expiram nos próximos 30 dias', to: '/empresas', tone: 'review' },
  ];
  return items.filter((item) => item.count > 0);
}

function ActionList({ items }: { items: ActionItem[] }) {
  if (items.length === 0) {
    return <p className="px-5 py-6 text-sm text-muted">Nada aguarda ação humana nesta competência.</p>;
  }
  return (
    <ul>
      {items.map((item) => (
        <li key={item.key} className="border-b border-rule last:border-b-0">
          <Link to={item.to} className="group flex items-center gap-4 px-5 py-3 hover:bg-paper/70">
            <span className="num w-8 text-right text-lg font-semibold text-ink">{item.count}</span>
            <span className={cx('size-2 shrink-0 rounded-full', toneDot(item.tone))} aria-hidden="true" />
            <span className="flex-1 text-sm text-ink-soft group-hover:text-ink">{item.text}</span>
            <IconChevronRight size={16} className="text-muted" />
          </Link>
        </li>
      ))}
    </ul>
  );
}

function SourceHealth({ integrations }: { integrations: Integration[] }) {
  return (
    <ul>
      {integrations.map((integration) => (
        <li key={integration.id} className="flex items-start justify-between gap-3 border-b border-rule px-5 py-3 last:border-b-0">
          <div className="min-w-0">
            <p className="text-sm font-medium text-ink">{integration.name}</p>
            <p className="text-xs text-muted">{integration.healthDetail}</p>
          </div>
          <StatusTag label={integrationHealthLabel[integration.health]} />
        </li>
      ))}
    </ul>
  );
}

export function Dashboard() {
  const companies = useCompanies();
  const audits = useAudits();
  const recoveries = useRecoveries();
  const discrepancies = useDiscrepancies({});
  const integrations = useIntegrations();

  const queries = [companies, audits, recoveries, discrepancies, integrations];
  const failed = queries.find((q) => q.error);
  const loading = queries.some((q) => q.isPending);

  const latest = audits.data ? latestAuditByCompany(audits.data) : new Map<string, AuditRun>();
  const competence = [...latest.values()].map((a) => a.competence).sort().at(-1);
  const lastRun = [...latest.values()].map((a) => a.finishedAt ?? a.startedAt).sort().at(-1);

  return (
    <>
      <PageHeader
        title={competence ? `Conciliação de ${formatCompetence(competence)}` : 'Conciliação'}
        description={
          companies.data && lastRun
            ? `${companies.data.length} empresas monitoradas. Última rodada concluída em ${formatDateTime(lastRun)}. NFS-e emitidas: relatório nacional comparado com o SIEG, nota a nota.`
            : 'Relatório nacional comparado com o SIEG, nota a nota.'
        }
      />

      {failed ? (
        <Panel className="mt-6">
          <ErrorState error={failed.error} onRetry={() => queries.forEach((q) => void q.refetch())} />
        </Panel>
      ) : loading || !companies.data || !audits.data || !recoveries.data || !discrepancies.data || !integrations.data ? (
        <Panel className="mt-6">
          <SkeletonRows rows={6} label="Carregando conciliação" />
        </Panel>
      ) : (
        <>
          <Section title="Empresas" description="Cada quadrado é uma nota que não bateu. A cor diz o que aconteceu com ela.">
            <Panel>
              <ul>
                {companies.data.map((company) => {
                  const audit = latest.get(company.id);
                  return <CompanyRow key={company.id} company={company} audit={audit}
                    href={audit ? `/auditorias/${audit.id}` : `/empresas/${company.id}`} />;
                })}
              </ul>
            </Panel>
            <div className="mt-3">
              <StripLegend />
            </div>
          </Section>

          <div className="grid gap-x-8 lg:grid-cols-[3fr_2fr]">
            <Section title="Precisa de você" description="O resto o sistema resolve sozinho.">
              <Panel>
                <ActionList items={buildActionItems([...latest.values()], recoveries.data, discrepancies.data, companies.data)} />
              </Panel>
            </Section>
            <Section title="Fontes de dados" aside={<Link to="/integracoes" className="text-sm text-brand hover:underline">Ver integrações</Link>}>
              <Panel>
                <SourceHealth integrations={integrations.data} />
              </Panel>
            </Section>
          </div>
        </>
      )}
    </>
  );
}
