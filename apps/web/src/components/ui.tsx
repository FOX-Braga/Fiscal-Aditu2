import type { ButtonHTMLAttributes, ReactNode } from 'react';
import { ForbiddenError, NotFoundError, UnavailableError } from '../api/port';
import type { Label, Tone } from '../domain/labels';
import { IconAlert, IconLock, IconRetry } from './icons';

/*
 * Componentes base do design system. Poucos, com responsabilidade clara.
 * Raio pequeno (3–5 px), sem sombra: a hierarquia vem de espaço, peso e filetes.
 */

export function cx(...classes: Array<string | false | null | undefined>): string {
  return classes.filter(Boolean).join(' ');
}

const toneClasses: Record<Tone, string> = {
  matched: 'bg-matched-tint text-matched',
  missing: 'bg-missing-tint text-missing',
  extra: 'bg-extra-tint text-extra',
  review: 'bg-review-tint text-review',
  neutral: 'bg-neutral-tint text-ink-soft',
  brand: 'bg-brand-tint text-brand-strong',
};

const dotClasses: Record<Tone, string> = {
  matched: 'bg-matched',
  missing: 'bg-missing',
  extra: 'bg-extra',
  review: 'bg-review',
  neutral: 'bg-neutral',
  brand: 'bg-brand',
};

export function toneDot(tone: Tone): string {
  return dotClasses[tone];
}

/** Estado com cor semântica fixa. O texto sempre acompanha a cor (não depende só de cor). */
export function StatusTag({ label, className }: { label: Label; className?: string }) {
  return (
    <span
      className={cx(
        'inline-flex items-center gap-1.5 whitespace-nowrap rounded-sm px-1.5 py-0.5 text-xs font-medium',
        toneClasses[label.tone],
        className,
      )}
    >
      <span className={cx('size-1.5 rounded-full', dotClasses[label.tone])} aria-hidden="true" />
      {label.text}
    </span>
  );
}

type ButtonVariant = 'primary' | 'secondary' | 'quiet';

export function Button({
  variant = 'secondary',
  className,
  type = 'button',
  ...props
}: ButtonHTMLAttributes<HTMLButtonElement> & { variant?: ButtonVariant }) {
  const variants: Record<ButtonVariant, string> = {
    primary: 'bg-brand text-white hover:bg-brand-strong disabled:bg-rule-strong',
    secondary: 'border border-rule-strong bg-surface text-ink hover:border-ink-soft disabled:text-muted',
    quiet: 'text-brand hover:bg-brand-tint disabled:text-muted',
  };
  return (
    <button
      type={type}
      className={cx(
        'inline-flex items-center justify-center gap-1.5 rounded-md px-3 py-1.5 text-sm font-medium transition-colors disabled:cursor-not-allowed',
        variants[variant],
        className,
      )}
      {...props}
    />
  );
}

export function PageHeader({ title, description, aside }: { title: string; description?: ReactNode; aside?: ReactNode }) {
  return (
    <header className="flex flex-col gap-4 border-b border-rule pb-5 sm:flex-row sm:flex-wrap sm:items-end sm:justify-between">
      <div className="max-w-3xl">
        <h1 className="text-xl font-semibold tracking-tight text-ink sm:text-2xl">{title}</h1>
        {description ? <p className="mt-1 text-sm text-muted">{description}</p> : null}
      </div>
      {aside ? <div className="flex items-center gap-2">{aside}</div> : null}
    </header>
  );
}

export function Section({ title, description, aside, children, className }: {
  title: string;
  description?: ReactNode;
  aside?: ReactNode;
  children: ReactNode;
  className?: string;
}) {
  return (
    <section className={cx('mt-8', className)} aria-label={title}>
      <div className="mb-3 flex flex-wrap items-baseline justify-between gap-2">
        <div>
          <h2 className="text-base font-semibold text-ink">{title}</h2>
          {description ? <p className="text-sm text-muted">{description}</p> : null}
        </div>
        {aside}
      </div>
      {children}
    </section>
  );
}

/** Superfície branca com filete. Usada para tabelas e blocos de detalhe, não para decorar. */
export function Panel({ children, className }: { children: ReactNode; className?: string }) {
  return <div className={cx('rounded-md border border-rule bg-surface', className)}>{children}</div>;
}

export function Mono({ children, className }: { children: ReactNode; className?: string }) {
  return <span className={cx('font-mono text-[0.8rem] tracking-tight', className)}>{children}</span>;
}

export function DefinitionList({ items }: { items: Array<[string, ReactNode]> }) {
  return (
    <dl className="grid grid-cols-[minmax(8rem,auto)_1fr] gap-x-6 gap-y-2 text-sm">
      {items.map(([term, value]) => (
        <div key={term} className="contents">
          <dt className="text-muted">{term}</dt>
          <dd className="min-w-0 break-words text-ink">{value}</dd>
        </div>
      ))}
    </dl>
  );
}

export function SkeletonRows({ rows = 5, label = 'Carregando' }: { rows?: number; label?: string }) {
  return (
    <div role="status" aria-label={label} className="space-y-3 p-4">
      {Array.from({ length: rows }, (_, i) => (
        <div key={i} className="skeleton h-5" style={{ width: `${92 - ((i * 13) % 35)}%` }} />
      ))}
      <span className="sr-only">{label}…</span>
    </div>
  );
}

export function EmptyState({ title, children }: { title: string; children?: ReactNode }) {
  return (
    <div className="px-6 py-10 text-center">
      <p className="font-medium text-ink">{title}</p>
      {children ? <div className="mx-auto mt-1 max-w-md text-sm text-muted">{children}</div> : null}
    </div>
  );
}

/**
 * Estado de erro. Diferencia indisponibilidade (tentar de novo), recurso
 * inexistente ou sem acesso, e erro inesperado. Nunca esconde a mensagem.
 */
export function ErrorState({ error, onRetry }: { error: unknown; onRetry?: () => void }) {
  if (error instanceof NotFoundError) {
    return (
      <div role="alert" className="flex items-start gap-3 px-6 py-8">
        <IconLock className="mt-0.5 shrink-0 text-muted" />
        <div>
          <p className="font-medium text-ink">Não encontrado</p>
          <p className="text-sm text-muted">
            O registro não existe ou não está na sua carteira de empresas. Se você deveria ter acesso, peça ao administrador.
          </p>
        </div>
      </div>
    );
  }
  const unavailable = error instanceof UnavailableError;
  const forbidden = error instanceof ForbiddenError;
  const message = error instanceof Error ? error.message : String(error);
  return (
    <div role="alert" className="flex items-start gap-3 px-6 py-8">
      <IconAlert className={cx('mt-0.5 shrink-0', unavailable ? 'text-review' : 'text-missing')} />
      <div>
        <p className="font-medium text-ink">
          {unavailable ? 'Dados indisponíveis no momento' : forbidden ? 'Ação não permitida' : 'Não foi possível carregar'}
        </p>
        <p className="text-sm text-muted">{message}</p>
        {onRetry ? (
          <Button className="mt-3" onClick={onRetry}>
            <IconRetry size={16} />
            Tentar de novo
          </Button>
        ) : null}
      </div>
    </div>
  );
}

/** Envolve uma consulta e resolve os estados de carregamento e erro de forma uniforme. */
export function QueryState<T>({
  query,
  children,
  skeletonRows,
}: {
  query: { data: T | undefined; error: unknown; isPending: boolean; refetch: () => unknown };
  children: (data: T) => ReactNode;
  skeletonRows?: number;
}) {
  if (query.isPending) return <SkeletonRows rows={skeletonRows ?? 5} />;
  if (query.error || query.data === undefined) {
    return <ErrorState error={query.error} onRetry={() => void query.refetch()} />;
  }
  return <>{children(query.data)}</>;
}

export function Th({ children, className, align = 'left' }: { children?: ReactNode; className?: string; align?: 'left' | 'right' }) {
  return (
    <th
      scope="col"
      className={cx(
        'border-b border-rule bg-paper/60 px-4 py-2 text-xs font-medium text-muted',
        align === 'right' ? 'text-right' : 'text-left',
        className,
      )}
    >
      {children}
    </th>
  );
}

export function Td({ children, className, align = 'left' }: { children?: ReactNode; className?: string; align?: 'left' | 'right' }) {
  return (
    <td className={cx('border-b border-rule px-4 py-2.5 align-top text-sm', align === 'right' && 'text-right', className)}>
      {children}
    </td>
  );
}
