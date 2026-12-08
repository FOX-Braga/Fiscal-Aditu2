import type { AuditResult } from '../domain/schemas';
import { formatInteger } from '../lib/format';
import { cx } from './ui';

/*
 * Faixa de conciliação.
 *
 * Camada 1: barra em escala real com a união das duas fontes
 * (em comum | ausentes no SIEG | só no SIEG).
 * Camada 2: um quadrado por nota com problema, para que as exceções, que somem
 * na escala real (25 em 1.255), possam ser contadas com o olho. A cor de cada
 * quadrado diz o que aconteceu com a nota.
 */

export type UnitKind = 'recovered' | 'review' | 'unavailable' | 'open' | 'extra' | 'mismatch';

export const unitMeaning: Record<UnitKind, { text: string; swatch: string }> = {
  recovered: { text: 'Ausente, recuperada e confirmada', swatch: 'bg-matched' },
  open: { text: 'Ausente, ainda sem solução', swatch: 'bg-missing' },
  review: { text: 'Ausente, aguardando revisão', swatch: 'bg-review' },
  unavailable: { text: 'Ausente, indisponível nas fontes', swatch: 'bg-neutral' },
  extra: { text: 'Só no SIEG, em investigação', swatch: 'bg-extra' },
  mismatch: { text: 'Valor ou situação divergente', swatch: 'border-[1.5px] border-review bg-surface' },
};

const MAX_UNITS = 72;

export function exceptionUnits(result: AuditResult): UnitKind[] {
  const { confirmed, inReview, unavailable } = result.recovery;
  const open = Math.max(0, result.missingInDestination - confirmed - inReview - unavailable);
  return [
    ...Array<UnitKind>(confirmed).fill('recovered'),
    ...Array<UnitKind>(inReview).fill('review'),
    ...Array<UnitKind>(unavailable).fill('unavailable'),
    ...Array<UnitKind>(open).fill('open'),
    ...Array<UnitKind>(result.onlyInDestination).fill('extra'),
    ...Array<UnitKind>(result.amountMismatch + result.statusMismatch).fill('mismatch'),
  ];
}

export function describeResult(result: AuditResult): string {
  const parts = [
    `${formatInteger(result.matched)} em comum`,
    `${formatInteger(result.missingInDestination)} ausentes no SIEG`,
    `${formatInteger(result.onlyInDestination)} só no SIEG`,
  ];
  if (result.missingInDestination > 0) {
    parts.push(
      `das ausentes: ${result.recovery.confirmed} confirmadas, ${result.recovery.inReview} em revisão, ${result.recovery.unavailable} indisponíveis`,
    );
  }
  if (result.amountMismatch + result.statusMismatch > 0) {
    parts.push(`${result.amountMismatch + result.statusMismatch} com valor ou situação divergente`);
  }
  return parts.join('; ');
}

export function ReconciliationStrip({ result, size = 'regular' }: { result: AuditResult; size?: 'regular' | 'large' }) {
  const union = result.matched + result.missingInDestination + result.onlyInDestination;
  const segments = [
    { key: 'matched', value: result.matched, className: 'bg-matched' },
    { key: 'missing', value: result.missingInDestination, className: 'bg-missing' },
    { key: 'extra', value: result.onlyInDestination, className: 'bg-extra' },
  ].filter((s) => s.value > 0);
  const units = exceptionUnits(result);
  const shown = units.slice(0, MAX_UNITS);
  const hidden = units.length - shown.length;
  const unitSize = size === 'large' ? 'size-3' : 'size-2.5';

  return (
    <div role="img" aria-label={describeResult(result)} className="w-full">
      <div className={cx('flex w-full overflow-hidden rounded-sm bg-neutral-tint', size === 'large' ? 'h-3' : 'h-2')}>
        {segments.map((segment, index) => (
          <div
            key={segment.key}
            className={cx('strip-segment h-full', segment.className)}
            style={{
              width: `${(segment.value / union) * 100}%`,
              minWidth: segment.key === 'matched' ? undefined : '3px',
              animationDelay: `${index * 120}ms`,
            }}
          />
        ))}
      </div>
      {shown.length > 0 ? (
        <div className={cx('mt-2 flex flex-wrap', size === 'large' ? 'gap-1' : 'gap-[3px]')}>
          {shown.map((kind, index) => (
            <span
              key={index}
              className={cx(unitSize, 'rounded-[2px]', unitMeaning[kind].swatch)}
              style={{ animation: `fade-in 240ms ease-out ${400 + index * 12}ms both` }}
            />
          ))}
          {hidden > 0 ? <span className="ml-1 text-xs text-muted">+{hidden}</span> : null}
        </div>
      ) : (
        <p className="mt-1.5 text-xs text-matched">Todas as notas conferem nas duas fontes.</p>
      )}
    </div>
  );
}

/** Faixa para auditorias sem comparação (fonte incompleta, indisponível ou bloqueio). */
export function NoComparisonStrip({ reason }: { reason: string }) {
  return (
    <div className="w-full">
      <div
        className="h-2 w-full rounded-sm"
        style={{
          backgroundImage:
            'repeating-linear-gradient(135deg, var(--color-rule-strong) 0 4px, transparent 4px 8px)',
        }}
        aria-hidden="true"
      />
      <p className="mt-1.5 text-xs text-muted">{reason}</p>
    </div>
  );
}

export function StripLegend({ kinds }: { kinds?: UnitKind[] }) {
  const list = kinds ?? (Object.keys(unitMeaning) as UnitKind[]);
  return (
    <ul className="flex flex-wrap gap-x-5 gap-y-1.5 text-xs text-ink-soft">
      <li className="flex items-center gap-1.5">
        <span className="h-2 w-5 rounded-sm bg-matched" aria-hidden="true" />
        Em comum nas duas fontes
      </li>
      {list.map((kind) => (
        <li key={kind} className="flex items-center gap-1.5">
          <span className={cx('size-2.5 rounded-[2px]', unitMeaning[kind].swatch)} aria-hidden="true" />
          {unitMeaning[kind].text}
        </li>
      ))}
    </ul>
  );
}
