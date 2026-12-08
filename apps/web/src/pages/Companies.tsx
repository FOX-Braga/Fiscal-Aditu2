import { Link, useParams } from 'react-router';
import { useAudits, useCompanies, useCompany, useDiscrepancies } from '../api/queries';
import { auditStatusLabel, certificateLabel, discrepancyKindLabel, discrepancyStateLabel } from '../domain/labels';
import type { Company } from '../domain/schemas';
import { formatCnpj } from '../lib/cnpj';
import { capitalizeFirst, formatCompetence, formatDate, formatDateTime, formatMoney } from '../lib/format';
import { NoComparisonStrip, ReconciliationStrip } from '../components/ReconciliationStrip';
import { IconChevronLeft, IconLock } from '../components/icons';
import { DefinitionList, EmptyState, Mono, PageHeader, Panel, QueryState, Section, StatusTag, Td, Th } from '../components/ui';

const holderText: Record<Company['certificate']['holder'], string> = {
  EMPRESA: 'Certificado da empresa',
  ESCRITORIO_PROCURACAO: 'Certificado do escritório com procuração',
};

export function CompaniesPage() {
  const companies = useCompanies();
  return (
    <>
      <PageHeader title="Empresas" description="Carteira monitorada, situação do certificado digital e divergências em aberto." />
      <Panel className="mt-6 overflow-x-auto">
        <QueryState query={companies}>
          {(items) =>
            items.length === 0 ? (
              <EmptyState title="Nenhuma empresa na sua carteira">Peça ao administrador para liberar o acesso às empresas que você acompanha.</EmptyState>
            ) : (
              <table className="w-full min-w-[46rem]">
                <caption className="sr-only">Empresas monitoradas</caption>
                <thead>
                  <tr>
                    <Th>Empresa</Th>
                    <Th>CNPJ</Th>
                    <Th>Município</Th>
                    <Th>Certificado</Th>
                    <Th align="right">Em aberto</Th>
                  </tr>
                </thead>
                <tbody>
                  {items.map((company) => (
                    <tr key={company.id} className="hover:bg-paper/70">
                      <Td>
                        <Link to={`/empresas/${company.id}`} className="font-medium text-ink hover:text-brand hover:underline">
                          {company.name}
                        </Link>
                        {company.monitoring === 'BLOQUEADO' ? (
                          <p className="mt-0.5 flex items-center gap-1 text-xs text-missing">
                            <IconLock size={14} /> Monitoramento bloqueado
                          </p>
                        ) : null}
                      </Td>
                      <Td><Mono>{formatCnpj(company.cnpj)}</Mono></Td>
                      <Td>{company.municipality}/{company.uf}</Td>
                      <Td>
                        <StatusTag label={certificateLabel[company.certificate.status]} />
                        {company.certificate.validUntil ? (
                          <p className="mt-0.5 text-xs text-muted">até {formatDate(company.certificate.validUntil)}</p>
                        ) : null}
                      </Td>
                      <Td align="right" className="num">{company.openDiscrepancies}</Td>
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

export function CompanyDetailPage() {
  const { id = '' } = useParams();
  const company = useCompany(id);
  const audits = useAudits(id);
  const discrepancies = useDiscrepancies({ companyId: id });

  return (
    <>
      <Link to="/empresas" className="mb-3 inline-flex items-center gap-1 text-sm text-brand hover:underline">
        <IconChevronLeft size={16} /> Empresas
      </Link>
      <QueryState query={company}>
        {(c) => (
          <>
            <PageHeader
              title={c.name}
              description={<><Mono>{formatCnpj(c.cnpj)}</Mono> <span className="mx-1.5 text-rule-strong">|</span> {c.municipality}/{c.uf}</>}
            />
            {c.monitoring === 'BLOQUEADO' ? (
              <div role="alert" className="mt-5 flex items-start gap-3 rounded-md border border-missing/30 bg-missing-tint px-4 py-3 text-sm">
                <IconLock className="mt-0.5 shrink-0 text-missing" />
                <p className="text-ink">
                  <strong className="font-semibold">Monitoramento bloqueado.</strong> {c.blockedReason} Enquanto isso, nenhuma
                  consulta é feita em nome desta empresa.
                </p>
              </div>
            ) : null}

            <Section title="Cadastro">
              <Panel className="p-5">
                <DefinitionList
                  items={[
                    ['Certificado', <span key="c" className="inline-flex flex-wrap items-center gap-2"><StatusTag label={certificateLabel[c.certificate.status]} />{c.certificate.validUntil ? `válido até ${formatDate(c.certificate.validUntil)}` : null}</span>],
                    ['Titular', holderText[c.certificate.holder]],
                    ['Monitoramento', c.monitoring === 'ATIVO' ? 'Ativo, auditoria diária' : c.monitoring === 'PAUSADO' ? 'Pausado' : 'Bloqueado'],
                    ['Divergências em aberto', String(c.openDiscrepancies)],
                  ]}
                />
              </Panel>
            </Section>
          </>
        )}
      </QueryState>

      <Section title="Auditorias">
        <Panel>
          <QueryState query={audits} skeletonRows={3}>
            {(items) =>
              items.length === 0 ? (
                <EmptyState title="Nenhuma auditoria executada ainda">A primeira rodada acontece no próximo agendamento.</EmptyState>
              ) : (
                <ul>
                  {items.map((audit) => (
                    <li key={audit.id} className="border-b border-rule last:border-b-0">
                      <Link to={`/auditorias/${audit.id}`} className="grid gap-x-6 gap-y-2 px-5 py-4 hover:bg-paper/70 md:grid-cols-[12rem_1fr]">
                        <div>
                          <p className="font-medium text-ink">{capitalizeFirst(formatCompetence(audit.competence))}</p>
                          <StatusTag label={auditStatusLabel[audit.status]} className="mt-1" />
                        </div>
                        {audit.result ? <ReconciliationStrip result={audit.result} /> : <NoComparisonStrip reason={audit.statusReason ?? 'Sem comparação.'} />}
                      </Link>
                    </li>
                  ))}
                </ul>
              )
            }
          </QueryState>
        </Panel>
      </Section>

      <Section
        title="Divergências"
        aside={<Link to={`/divergencias?empresa=${id}`} className="text-sm text-brand hover:underline">Abrir na lista de divergências</Link>}
      >
        <Panel className="overflow-x-auto">
          <QueryState query={discrepancies} skeletonRows={4}>
            {(items) =>
              items.length === 0 ? (
                <EmptyState title="Nenhuma divergência registrada" />
              ) : (
                <table className="w-full min-w-[40rem]">
                  <caption className="sr-only">Divergências da empresa</caption>
                  <thead>
                    <tr><Th>Nota</Th><Th>Tipo</Th><Th>Situação</Th><Th align="right">Valor</Th><Th>Detectada em</Th></tr>
                  </thead>
                  <tbody>
                    {items.slice(0, 8).map((d) => (
                      <tr key={d.id}>
                        <Td><Link className="text-brand hover:underline" to={`/divergencias?empresa=${id}&id=${d.id}`}>Nota {d.document.number}</Link></Td>
                        <Td><StatusTag label={discrepancyKindLabel[d.kind]} /></Td>
                        <Td><StatusTag label={discrepancyStateLabel[d.state]} /></Td>
                        <Td align="right" className="num">{formatMoney(d.document.amount)}</Td>
                        <Td className="text-muted">{formatDateTime(d.detectedAt)}</Td>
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
