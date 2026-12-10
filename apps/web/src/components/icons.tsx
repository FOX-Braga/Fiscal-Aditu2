import type { SVGProps } from 'react';

/*
 * Iconografia do Fiscal Audit.
 * Desenhada para o produto: grade de 20 px, traço de 1,5 px, cantos arredondados,
 * sem preenchimento. Cada ícone representa um conceito do domínio fiscal.
 * Ícones são decorativos por padrão (aria-hidden); o texto ao lado dá o significado.
 */

type IconProps = SVGProps<SVGSVGElement> & { size?: number };

function Icon({ size = 18, children, ...props }: IconProps) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 20 20"
      fill="none"
      stroke="currentColor"
      strokeWidth={1.5}
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
      focusable="false"
      {...props}
    >
      {children}
    </svg>
  );
}

/** Painel: livro-razão com duas colunas conferidas. */
export const IconLedger = (p: IconProps) => (
  <Icon {...p}>
    <rect x="3" y="3" width="14" height="14" rx="1.5" />
    <path d="M10 3v14M5.5 7h2.5M5.5 10h2.5M12 7h2.5M12 10h2.5M12 13.5l1 1 2-2" />
  </Icon>
);

/** Empresa: edifício com janelas. */
export const IconBuilding = (p: IconProps) => (
  <Icon {...p}>
    <path d="M4 17V4.5A1.5 1.5 0 0 1 5.5 3h6A1.5 1.5 0 0 1 13 4.5V17M13 8h2.5A1.5 1.5 0 0 1 17 9.5V17M2.5 17h15" />
    <path d="M7 6.5h3M7 9.5h3M7 12.5h3" />
  </Icon>
);

/** Auditoria: duas listas lado a lado sendo comparadas. */
export const IconCompare = (p: IconProps) => (
  <Icon {...p}>
    <rect x="2.5" y="3.5" width="6" height="13" rx="1" />
    <rect x="11.5" y="3.5" width="6" height="13" rx="1" />
    <path d="M4.5 7h2M4.5 10h2M13.5 7h2M13.5 10h2M4.5 13h2" />
  </Icon>
);

/** Divergência: sinal de diferente sobre um documento. */
export const IconMismatch = (p: IconProps) => (
  <Icon {...p}>
    <path d="M5 2.5h6.5L15 6v11.5H5z" />
    <path d="M11.5 2.5V6H15M7.5 10.5h5M7.5 13.5h5M11 9l-2 6" />
  </Icon>
);

/** Recuperação: documento voltando para a bandeja. */
export const IconRecover = (p: IconProps) => (
  <Icon {...p}>
    <path d="M3 12.5v3A1.5 1.5 0 0 0 4.5 17h11a1.5 1.5 0 0 0 1.5-1.5v-3" />
    <path d="M10 3v9M6.5 8.5 10 12l3.5-3.5" />
  </Icon>
);

/** Integração: dois conectores encaixando. */
export const IconPlug = (p: IconProps) => (
  <Icon {...p}>
    <path d="M7 3v3.5M13 3v3.5M5 6.5h10v3a5 5 0 0 1-10 0z" />
    <path d="M10 14.5V17" />
  </Icon>
);

/** Histórico: relógio com trilha. */
export const IconHistory = (p: IconProps) => (
  <Icon {...p}>
    <path d="M3.5 10a6.5 6.5 0 1 0 1.9-4.6" />
    <path d="M3 3v3h3M10 6.5V10l2.5 1.5" />
  </Icon>
);

/** Certificado digital: selo com fita. */
export const IconCertificate = (p: IconProps) => (
  <Icon {...p}>
    <circle cx="10" cy="8" r="4.5" />
    <path d="m7.5 11.8-1 5.2 3.5-1.8 3.5 1.8-1-5.2" />
  </Icon>
);

export const IconCheck = (p: IconProps) => (
  <Icon {...p}>
    <path d="m4.5 10.5 3.5 3.5 7.5-8" />
  </Icon>
);

export const IconCross = (p: IconProps) => (
  <Icon {...p}>
    <path d="m5.5 5.5 9 9M14.5 5.5l-9 9" />
  </Icon>
);

export const IconAlert = (p: IconProps) => (
  <Icon {...p}>
    <path d="M10 3 2.5 16.5h15z" />
    <path d="M10 8.5v3.5M10 14.3v.2" />
  </Icon>
);

export const IconSearch = (p: IconProps) => (
  <Icon {...p}>
    <circle cx="8.5" cy="8.5" r="5" />
    <path d="m12.5 12.5 4 4" />
  </Icon>
);

export const IconChevronRight = (p: IconProps) => (
  <Icon {...p}>
    <path d="m8 5 5 5-5 5" />
  </Icon>
);

export const IconChevronLeft = (p: IconProps) => (
  <Icon {...p}>
    <path d="m12 5-5 5 5 5" />
  </Icon>
);

/** Cofre: armazenamento próprio dos XMLs. */
export const IconVault = (p: IconProps) => (
  <Icon {...p}>
    <rect x="3" y="3.5" width="14" height="13" rx="1.5" />
    <circle cx="10" cy="10" r="3" />
    <path d="M10 7v1M10 12v1M13 10h-1M8 10H7" />
  </Icon>
);

/** Bloqueio: cadeado. */
export const IconLock = (p: IconProps) => (
  <Icon {...p}>
    <rect x="4" y="9" width="12" height="8" rx="1.5" />
    <path d="M7 9V6.5a3 3 0 0 1 6 0V9" />
  </Icon>
);

export const IconRetry = (p: IconProps) => (
  <Icon {...p}>
    <path d="M16 10a6 6 0 1 1-1.8-4.3" />
    <path d="M16.5 3v3.5H13" />
  </Icon>
);

/** Usuários e acessos: duas pessoas, a da frente com chave de acesso. */
export const IconUsers = (p: IconProps) => (
  <Icon {...p}>
    <circle cx="7.5" cy="7" r="2.75" />
    <path d="M2.75 16.5c.5-2.9 2.4-4.5 4.75-4.5s4.25 1.6 4.75 4.5" />
    <path d="M12.5 4.6a2.6 2.6 0 0 1 0 4.8M14.25 12.3c1.6.5 2.6 1.9 3 4.2" />
  </Icon>
);

/** Menu de navegação (telas estreitas). */
export const IconMenu = (p: IconProps) => (
  <Icon {...p}>
    <path d="M3.5 5.5h13M3.5 10h13M3.5 14.5h13" />
  </Icon>
);

/** Automações: relógio com seta de repetição (execução periódica). */
export const IconSchedule = (p: IconProps) => (
  <Icon {...p}>
    <path d="M16.6 8.4A6.75 6.75 0 1 0 15.8 13.5" />
    <path d="M17 4.5v4h-4" />
    <path d="M10 6.5V10l2.25 1.5" />
  </Icon>
);
