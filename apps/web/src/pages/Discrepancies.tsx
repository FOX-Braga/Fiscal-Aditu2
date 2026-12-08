import { useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { useCompanies, useDiscrepancies } from '../api/queries';
import { discrepancyKindLabel, discrepancyStateLabel, situationLabel } from '../domain/labels';
import { discrepancyKind, discrepancyState, type Company, type Discrepancy } from '../domain/schemas';
import { formatCnpj } from '../lib/cnpj';
import { subtract } from '../lib/decimal';
import { formatAccessKey, formatDateTime, formatMoney } from '../lib/format';
import { Drawer } from '../components/Drawer';
import { IconSearch } from '../components/icons';
import { DefinitionList, EmptyState, Mono, PageHeader, Panel, QueryState, Section, StatusTag, Td, Th, cx } from '../components/ui';

function useFilters() {
  const [params, setParams] = useSearchParams();
  const filter = {
    companyId: params.get('empresa') ?? undefined,
    auditId: params.get('auditoria') ?? undefined,
    kind: discrepancyKind.safeParse(params.get('tipo')).data,
    state: discrepancyState.safeParse(params.get('situacao')).data,
    search: params.get('busca') ?? undefined,
  };
  const selectedId = params.get('id') ?? undefined;
  const update = (changes: Record<string, string | undefined>) => {
    const next = new URLSearchParams(params);
    for (const [key, value] of Object.entries(changes)) {
      if (value) next.set(key, value);
      else next.delete(key);
    }
    setParams(next);
  };
  return { filter, selectedId, update };
}

function Select({ label, value, onChange, options }: {
  label: string;
  value: string | undefined;
  onChange: (value: string | undefined) => void;
  options: Array<[string, string]>;
}) {
  return (
    <label className="flex flex-col gap-1 text-xs text-muted">
      {label}
      <select
        value={value ?? ''}
        onChange={(event) => onChange(event.target.value || undefined)}
        className="rounded-md border border-rule-strong bg-surface px-2 py-1.5 text-sm text-ink"
      >
        <option value="">Todas</option>
        {options.map(([optionValue, text]) => (
          <option key={optionValue} value={optionValue}>{text}</option>
        ))}
      </select>
    </label>
  );
}

function DiscrepancyDetail({ item, company }: { item: Discrepancy; company: Company | undefined }) {
  const doc = item.document;
  const difference = item.destination && item.kind === 'VALOR_DIVERGENTE' ? subtract(doc.amount, item.destination.amount) : undefined;
  return (
    <div className="space-y-6">
      <div className="flex flex-wrap gap-2">
        <StatusTag label={discrepancyKindLabel[item.kind]} />
        <StatusTag label={discrepancyStateLabel[item.state]} />
      </div>
      {item.note ? <p className="text-sm text-ink-soft">{item.note}</p> : null}

      <div>
        <h3 className="mb-2 text-sm font-semibold text-ink">Documento</h3>
        <DefinitionList
          items={[
            ['Chave de acesso', <Mono key="k" className="break-all">{formatAccessKey(doc.accessKey)}</Mono>],
            ['Número', doc.number],
            ['Emitida em', formatDateTime(doc.issuedAt)],
            ['Prestador', <span key="p">{company?.name ?? doc.providerName}<br /><Mono className="text-muted">{formatCnpj(doc.providerCnpj)}</Mono></span>],
            ['Tomador', doc.takerName],
            ['Município', doc.municipality],
          ]}
        />
      </div>

      <div>
        <h3 className="mb-2 text-sm font-semibold text-ink">Comparação entre as fontes</h3>
        <table className="w-full text-sm">
          <thead>
            <tr><Th>Campo</Th><Th align="right">Nacional</Th><Th align="right">SIEG</Th></tr>
          </thead>
          <tbody>
            <tr>
              <Td>Presença</Td>
              <Td align="right">{item.kind === 'EXCLUSIVO_DO_SIEG' ? 'Ausente' : 'Presente'}</Td>
              <Td align="right">
                {item.kind === 'AUSENTE_NO_SIEG' ? 'Ausente' : item.destination && item.destination.occurrences > 1 ? `${item.destination.occurrences} registros` : 'Presente'}
              </Td>
            </tr>
            <tr>
              <Td>Valor</Td>
              <Td align="right" className="num">{item.kind === 'EXCLUSIVO_DO_SIEG' ? '—' : formatMoney(doc.amount)}</Td>
              <Td align="right" className={cx('num', difference && 'font-semibold text-review')}>
                {item.destination ? formatMoney(item.destination.amount) : '—'}
              </Td>
            </tr>
            <tr>
              <Td>Situação</Td>
              <Td align="right">{item.kind === 'EXCLUSIVO_DO_SIEG' ? '—' : situationLabel[doc.situation]}</Td>
              <Td align="right" className={cx(item.kind === 'SITUACAO_DIVERGENTE' && 'font-semibold text-review')}>
                {item.destination ? situationLabel[item.destination.situation] : '—'}
              </Td>
            </tr>
          </tbody>
        </table>
        {difference ? (
          <p className="mt-2 text-sm text-ink-soft">Diferença: <span className="num font-medium text-ink">{formatMoney(difference)}</span> a mais no relatório nacional.</p>
        ) : null}
      </div>

      {item.recoveryJobId ? (
        <Link
          to={`/recuperacoes?id=${item.recoveryJobId}`}
          className="inline-flex rounded-md bg-brand px-3 py-1.5 text-sm font-medium text-white hover:bg-brand-strong"
        >
          Ver recuperação do XML
        </Link>
      ) : null}
      <p className="text-xs text-muted">Detectada em {formatDateTime(item.detectedAt)}. Divergência {item.id}.</p>
    </div>
  );
}

export function DiscrepanciesPage() {
  const { filter, selectedId, update } = useFilters();
  const [search, setSearch] = useState(filter.search ?? '');
  const companies = useCompanies();
  const discrepancies = useDiscrepancies(filter);
  const all = useDiscrepancies({});
  const selected = all.data?.find((d) => d.id === selectedId);

  return (
    <>
      <PageHeader
        title="Divergências"
        description="Notas que não batem entre o relatório nacional e o SIEG. Nada é excluído do SIEG automaticamente."
      />

      <form
        className="mt-5 flex flex-wrap items-end gap-3"
        role="search"
        onSubmit={(event) => {
          event.preventDefault();
          update({ busca: search.trim() || undefined });
        }}
      >
        <Select
          label="Empresa"
          value={filter.companyId}
          onChange={(v) => update({ empresa: v, auditoria: undefined })}
          options={(companies.data ?? []).map((c) => [c.id, c.name])}
        />
        <Select
          label="Tipo"
          value={filter.kind}
          onChange={(v) => update({ tipo: v })}
          options={discrepancyKind.options.map((k) => [k, discrepancyKindLabel[k].text])}
        />
        <Select
          label="Situação"
          value={filter.state}
          onChange={(v) => update({ situacao: v })}
          options={discrepancyState.options.map((s) => [s, discrepancyStateLabel[s].text])}
        />
        <label className="flex min-w-60 flex-1 flex-col gap-1 text-xs text-muted">
          Nota, chave ou tomador
          <span className="flex items-center gap-2 rounded-md border border-rule-strong bg-surface px-2 focus-within:outline-2 focus-within:outline-brand">
            <IconSearch size={16} />
            <input
              type="search"
              value={search}
              onChange={(event) => setSearch(event.target.value)}
              placeholder="Ex.: 1043"
              className="w-full bg-transparent py-1.5 text-sm text-ink outline-none"
            />
          </span>
        </label>
        <button type="submit" className="rounded-md border border-rule-strong bg-surface px-3 py-1.5 text-sm font-medium hover:border-ink-soft">
          Buscar
        </button>
        {filter.auditId ? (
          <button type="button" onClick={() => update({ auditoria: undefined })} className="text-sm text-brand hover:underline">
            Limpar filtro da auditoria
          </button>
        ) : null}
      </form>

      <Section title="Resultado" className="mt-6">
        <Panel className="overflow-x-auto">
          <QueryState query={discrepancies}>
            {(items) =>
              items.length === 0 ? (
                <EmptyState title="Nenhuma divergência com esses filtros">Mude a empresa, o tipo ou a situação para ver outras notas.</EmptyState>
              ) : (
                <table className="w-full min-w-[56rem]">
                  <caption className="sr-only">{items.length} divergências</caption>
                  <thead>
                    <tr><Th>Nota</Th><Th>Empresa</Th><Th>Tipo</Th><Th>Situação</Th><Th align="right">Valor nacional</Th><Th align="right">Valor SIEG</Th></tr>
                  </thead>
                  <tbody>
                    {items.map((d) => (
                      <tr key={d.id} className={cx('hover:bg-paper/70', d.id === selectedId && 'bg-brand-tint/60')}>
                        <Td>
                          <button type="button" onClick={() => update({ id: d.id })} className="text-left font-medium text-brand hover:underline">
                            Nota {d.document.number}
                          </button>
                          <Mono className="block text-xs text-muted">{d.document.accessKey.slice(0, 15)}…</Mono>
                        </Td>
                        <Td className="max-w-56 truncate">{companies.data?.find((c) => c.id === d.companyId)?.name ?? d.companyId}</Td>
                        <Td><StatusTag label={discrepancyKindLabel[d.kind]} /></Td>
                        <Td><StatusTag label={discrepancyStateLabel[d.state]} /></Td>
                        <Td align="right" className="num">{d.kind === 'EXCLUSIVO_DO_SIEG' ? '—' : formatMoney(d.document.amount)}</Td>
                        <Td align="right" className="num">{d.destination ? formatMoney(d.destination.amount) : '—'}</Td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              )
            }
          </QueryState>
        </Panel>
        {discrepancies.data ? <p className="mt-2 text-xs text-muted">{discrepancies.data.length} divergências</p> : null}
      </Section>

      <Drawer
        open={Boolean(selectedId)}
        onClose={() => update({ id: undefined })}
        title={selected ? `Nota ${selected.document.number}` : 'Divergência'}
        description={selected ? companies.data?.find((c) => c.id === selected.companyId)?.name : undefined}
      >
        {selected ? (
          <DiscrepancyDetail item={selected} company={companies.data?.find((c) => c.id === selected.companyId)} />
        ) : all.isPending ? (
          <p className="text-sm text-muted">Carregando…</p>
        ) : (
          <EmptyState title="Divergência não encontrada">O registro não existe ou não está na sua carteira.</EmptyState>
        )}
      </Drawer>
    </>
  );
}
