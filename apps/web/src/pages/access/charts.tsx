import { cx } from '../../components/ui';
import { money, subtractDecimal, type Breakdown, type Totals } from './shared';

/*
 * Gráfico da auditoria: anel com as notas que conferem, as que precisam de análise e as que faltam no SIEG.
 * A cor nunca é a única informação: a legenda traz rótulo, quantidade e percentual.
 */

export type BreakdownKey = keyof Breakdown;

export const breakdownMeaning: Record<BreakdownKey, { label: string; hint: string; color: string; swatch: string }> = {
  ok: { label: 'Conferem', hint: 'Nas duas fontes, com os mesmos dados', color: 'var(--color-matched)', swatch: 'bg-matched' },
  review: { label: 'Para auditar', hint: 'Valores divergentes ou presentes só no SIEG', color: 'var(--color-review)', swatch: 'bg-review' },
  missing: { label: 'Faltam no SIEG', hint: 'Emitidas no Ambiente Nacional e ausentes no SIEG', color: 'var(--color-missing)', swatch: 'bg-missing' },
  cancelled: { label: 'Canceladas', hint: 'Canceladas no Ambiente Nacional e fora do SIEG (sem pendência)', color: 'var(--color-neutral)', swatch: 'bg-neutral' },
};

const ORDER: BreakdownKey[] = ['ok', 'review', 'missing', 'cancelled'];

export function describeBreakdown(b: Breakdown): string {
  return ORDER.filter((k) => b[k] > 0 || k !== 'cancelled').map((k) => `${b[k]} ${breakdownMeaning[k].label.toLowerCase()}`).join(', ');
}

export function AuditDonut({ breakdown, provisional = false, size = 148, onSelect, selected }: {
  breakdown: Breakdown;
  provisional?: boolean;
  size?: number;
  onSelect?: (key: BreakdownKey) => void;
  selected?: BreakdownKey | null;
}) {
  const total = ORDER.reduce((sum, k) => sum + breakdown[k], 0);
  const radius = 42;
  const circumference = 2 * Math.PI * radius;
  const present = ORDER.filter((k) => breakdown[k] > 0);
  const lengths = present.map((k) => (breakdown[k] / total) * circumference);
  const arcs = present.map((k, i) => ({ key: k, length: lengths[i] ?? 0, offset: lengths.slice(0, i).reduce((a, b) => a + b, 0) }));
  const percent = (n: number) => total ? `${Math.round((n / total) * 1000) / 10}%`.replace('.', ',') : '0%';
  const pending = breakdown.review + breakdown.missing;

  return <div className="flex flex-wrap items-center gap-6">
    <figure className="relative shrink-0" style={{ width: size, height: size }}>
      <svg viewBox="0 0 100 100" className="size-full -rotate-90" role="img"
        aria-label={`Gráfico da auditoria${provisional ? ' (provisório)' : ''}: ${describeBreakdown(breakdown)}, de ${total} notas`}>
        <circle cx="50" cy="50" r={radius} fill="none" stroke="var(--color-neutral-tint)" strokeWidth="12" />
        {arcs.map((a) => <circle key={a.key} cx="50" cy="50" r={radius} fill="none" stroke={breakdownMeaning[a.key].color}
          strokeWidth={selected === a.key ? 15 : 12} strokeDasharray={`${a.length} ${circumference - a.length}`}
          strokeDashoffset={-a.offset} className="donut-arc"
          opacity={provisional ? 0.55 : selected && selected !== a.key ? 0.35 : 1} />)}
      </svg>
      <figcaption className="absolute inset-0 grid place-content-center text-center">
        <span className="num text-2xl font-semibold leading-none text-ink">{total}</span>
        <span className="text-xs text-muted">notas</span>
      </figcaption>
    </figure>
    <div className="min-w-0 flex-1 space-y-2">
      <p className={cx('text-sm font-medium', pending ? 'text-missing' : total ? 'text-matched' : 'text-muted')}>
        {provisional ? 'Resultado provisório: uma das fontes não foi lida por completo.'
          : !total ? 'Nenhuma nota no período.'
          : pending ? `${pending} ${pending === 1 ? 'nota precisa' : 'notas precisam'} de atenção.`
          : 'Todas as notas conferem nas duas fontes.'}
      </p>
      <ul className="space-y-1.5 text-sm">
        {ORDER.filter((k) => k !== 'cancelled' || breakdown.cancelled > 0).map((k) => {
          const content = <>
            <span className={cx('size-2.5 shrink-0 rounded-[2px]', breakdownMeaning[k].swatch)} aria-hidden="true" />
            <span className="min-w-0 flex-1 text-left"><span className="text-ink">{breakdownMeaning[k].label}</span>
              <span className="block text-xs text-muted">{breakdownMeaning[k].hint}</span></span>
            <span className="num w-10 text-right font-semibold text-ink">{breakdown[k]}</span>
            <span className="num w-14 text-right text-xs text-muted">{percent(breakdown[k])}</span>
          </>;
          return <li key={k}>{onSelect
            ? <button type="button" onClick={() => onSelect(k)} aria-pressed={selected === k}
              className={cx('flex w-full items-center gap-2 rounded-md px-2 py-1 hover:bg-paper', selected === k && 'bg-paper ring-1 ring-rule-strong')}>{content}</button>
            : <div className="flex items-center gap-2 px-2 py-1">{content}</div>}</li>;
        })}
      </ul>
    </div>
  </div>;
}

/** Barra empilhada compacta para listas (uma linha por empresa). */
export function BreakdownBar({ breakdown }: { breakdown: Breakdown }) {
  const total = ORDER.reduce((sum, k) => sum + breakdown[k], 0);
  if (!total) return <div className="h-2 w-full rounded-sm bg-neutral-tint" aria-hidden="true" />;
  return <div role="img" aria-label={describeBreakdown(breakdown)} className="flex h-2 w-full overflow-hidden rounded-sm bg-neutral-tint">
    {ORDER.filter((k) => breakdown[k] > 0).map((k) => <div key={k} className={cx('strip-segment h-full', breakdownMeaning[k].swatch)}
      style={{ width: `${(breakdown[k] / total) * 100}%`, minWidth: k === 'ok' ? undefined : '3px' }} />)}
  </div>;
}

/** Soma dos valores por fonte, com a diferença entre o Ambiente Nacional e o SIEG. */
export function TotalsTable({ totals }: { totals: Totals }) {
  const adn = totals.ambienteNacional;
  const sieg = totals.sieg;
  const diff = subtractDecimal(adn.valorServico, sieg.valorServico);
  const diffValid = adn.valorServicoValidas && sieg.valorServicoValidas
    ? subtractDecimal(adn.valorServicoValidas, sieg.valorServicoValidas) : null;
  const zero = (v: string) => /^-?0+(\.0+)?$/.test(v);
  const mirrors = totals.espelhosMunicipais;
  const rows: [string, typeof adn][] = [['Ambiente Nacional', adn], ['SIEG', sieg]];
  return <div className="space-y-3">
    <div className="overflow-x-auto">
      <table className="w-full text-sm">
        <thead><tr className="text-left text-xs text-muted">
          <th className="py-2 pr-4 font-medium">Fonte</th><th className="py-2 pr-4 text-right font-medium">Notas</th>
          <th className="py-2 pr-4 text-right font-medium">Valor do serviço</th><th className="py-2 pr-4 text-right font-medium">Valor líquido</th>
          <th className="py-2 pr-4 text-right font-medium">Canceladas</th><th className="py-2 text-right font-medium">Serviço sem canceladas</th>
        </tr></thead>
        <tbody className="divide-y divide-rule">
          {rows.map(([label, t]) => <tr key={label}>
            <th scope="row" className="py-2 pr-4 text-left font-medium text-ink">{label}</th>
            <td className="num py-2 pr-4 text-right">{t.quantidade}</td>
            <td className="num py-2 pr-4 text-right font-semibold text-ink">{money(t.valorServico)}</td>
            <td className="num py-2 pr-4 text-right">{money(t.valorLiquido)}</td>
            <td className="num py-2 pr-4 text-right">{t.quantidadeCanceladas ?? 0}{t.valorServicoCanceladas && !zero(t.valorServicoCanceladas) ? ` · ${money(t.valorServicoCanceladas)}` : ''}</td>
            <td className="num py-2 text-right">{money(t.valorServicoValidas)}</td>
          </tr>)}
        </tbody>
      </table>
    </div>
    <p className={cx('text-sm', zero(diff) ? 'text-matched' : 'font-semibold text-missing')}>
      {zero(diff) ? 'Os valores somados conferem: mesma soma do serviço no Ambiente Nacional e no SIEG.'
        : `Diferença no valor do serviço (Ambiente Nacional − SIEG): ${money(diff)}`}
      {diffValid && !zero(diffValid) && diffValid !== diff ? ` · sem canceladas: ${money(diffValid)}` : ''}
    </p>
    {mirrors?.quantidade ? <p className="text-xs text-muted">
      O SIEG também guarda {mirrors.quantidade} {mirrors.quantidade === 1 ? 'espelho municipal' : 'espelhos municipais'} (layout da prefeitura)
      somando {money(mirrors.valorServico)}. Eles são cópias das notas nacionais e não entram na soma do SIEG acima.
    </p> : null}
  </div>;
}

/** Totais resumidos a partir do resumo da execução (sem a tabela completa). */
export function RunValues({ adnValue, siegValue }: { adnValue?: string | null | undefined; siegValue?: string | null | undefined }) {
  if (!adnValue || !siegValue) return <p className="text-xs text-muted">Valores somados disponíveis nas auditorias executadas a partir de hoje.</p>;
  const diff = subtractDecimal(adnValue, siegValue);
  const equal = /^-?0+(\.0+)?$/.test(diff);
  return <dl className="grid grid-cols-1 gap-3 sm:grid-cols-3">
    <div className="rounded-md border border-rule p-3"><dt className="text-xs text-muted">Valor total no Ambiente Nacional</dt><dd className="num text-lg font-semibold text-ink">{money(adnValue)}</dd></div>
    <div className="rounded-md border border-rule p-3"><dt className="text-xs text-muted">Valor total no SIEG</dt><dd className="num text-lg font-semibold text-ink">{money(siegValue)}</dd></div>
    <div className={cx('rounded-md border p-3', equal ? 'border-rule' : 'border-missing bg-missing-tint')}><dt className="text-xs text-muted">Diferença</dt>
      <dd className={cx('num text-lg font-semibold', equal ? 'text-matched' : 'text-missing')}>{equal ? 'Sem diferença' : money(diff)}</dd></div>
  </dl>;
}
