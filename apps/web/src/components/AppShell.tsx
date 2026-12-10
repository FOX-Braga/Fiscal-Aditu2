import { useQueryClient } from '@tanstack/react-query';
import { useEffect, useState, type ComponentType, type ReactNode, type SVGProps } from 'react';
import { NavLink, Outlet, useLocation } from 'react-router';
import { useApiBundle } from '../api/context';
import { useSession } from '../api/queries';
import {
  IconBuilding,
  IconCompare,
  IconCross,
  IconHistory,
  IconLedger,
  IconMenu,
  IconMismatch,
  IconPlug,
  IconRecover,
  IconSchedule,
  IconUsers,
} from './icons';
import { cx } from './ui';

interface NavItem {
  to: string;
  label: string;
  icon: ComponentType<SVGProps<SVGSVGElement> & { size?: number }>;
}
type NavGroup = { label: string; items: NavItem[] };

const NAV_GROUPS: NavGroup[] = [
  {
    label: 'Acompanhamento',
    items: [
      { to: '/', label: 'Painel', icon: IconLedger },
      { to: '/empresas', label: 'Empresas', icon: IconBuilding },
      { to: '/auditorias', label: 'Auditorias', icon: IconCompare },
    ],
  },
  {
    label: 'Tratamento',
    items: [
      { to: '/divergencias', label: 'Divergências', icon: IconMismatch },
      { to: '/recuperacoes', label: 'Recuperações', icon: IconRecover },
    ],
  },
  {
    label: 'Operação',
    items: [
      { to: '/integracoes', label: 'Integrações', icon: IconPlug },
      { to: '/historico', label: 'Histórico', icon: IconHistory },
    ],
  },
];

const ADMIN_GROUP: NavGroup = {
  label: 'Administração',
  items: [
    { to: '/automacoes', label: 'Automações', icon: IconSchedule },
    { to: '/usuarios', label: 'Usuários e acessos', icon: IconUsers },
  ],
};

const roleName = {
  OPERADOR: 'Operador fiscal',
  SUPERVISOR: 'Supervisor',
  ADMINISTRADOR: 'Administrador',
  AUDITOR: 'Auditor',
} as const;

function DemoBanner() {
  const { demo } = useApiBundle();
  const client = useQueryClient();
  const [failing, setFailing] = useState(() => demo?.isUnavailable() ?? false);
  if (!demo) return null;

  const toggleFailure = () => {
    const next = !failing;
    demo.setUnavailable(next);
    setFailing(next);
    void client.invalidateQueries();
  };
  const restore = () => {
    demo.reset();
    setFailing(false);
    void client.invalidateQueries();
  };

  return (
    <div
      role="region"
      aria-label="Aviso de modo demonstração"
      className="flex flex-wrap items-center justify-between gap-x-6 gap-y-2 bg-demo px-4 py-2 text-sm text-demo-ink sm:px-6"
    >
      <p>
        <strong className="font-semibold">Modo demonstração.</strong> Empresas, notas e valores são fictícios.
      </p>
      <div className="flex items-center gap-4">
        <label className="flex cursor-pointer items-center gap-2">
          <input
            type="checkbox"
            checked={failing}
            onChange={toggleFailure}
            className="size-4 accent-[var(--color-demo-ink)]"
          />
          Simular API fora do ar
        </label>
        <button type="button" onClick={restore} className="underline underline-offset-2 hover:no-underline">
          Restaurar dados iniciais
        </button>
      </div>
    </div>
  );
}

function Brand({ officeName }: { officeName?: string | undefined }) {
  return (
    <div className="flex items-center gap-2.5">
      <svg viewBox="0 0 32 32" className="size-8 shrink-0" aria-hidden="true">
        <rect width="32" height="32" rx="7" fill="#1F5F6B" />
        <path d="M8 10h16M8 16h10M8 22h6" stroke="#fff" strokeWidth="2.4" strokeLinecap="round" />
        <path d="M20 21.5l2.2 2.2L26 19.6" stroke="#8FD1A8" strokeWidth="2.4" fill="none" strokeLinecap="round" strokeLinejoin="round" />
      </svg>
      <div className="leading-tight">
        <p className="font-semibold tracking-tight text-white">Fiscal Audit</p>
        <p className="text-xs text-nav-text/80">{officeName ?? 'Auditoria de documentos fiscais'}</p>
      </div>
    </div>
  );
}

function NavLinks({ groups, onNavigate }: { groups: NavGroup[]; onNavigate?: () => void }) {
  return (
    <nav aria-label="Navegação principal" className="flex-1 overflow-y-auto px-3 py-2">
      {groups.map((group) => (
        <div key={group.label} className="mb-5">
          <p className="px-2.5 pb-1.5 text-[0.6875rem] font-medium uppercase tracking-[0.08em] text-nav-text/55">{group.label}</p>
          <ul className="space-y-0.5">
            {group.items.map(({ to, label, icon: Icon }) => (
              <li key={to}>
                <NavLink
                  to={to}
                  end={to === '/'}
                  onClick={onNavigate}
                  className={({ isActive }) =>
                    cx(
                      'relative flex items-center gap-2.5 whitespace-nowrap rounded-md px-2.5 py-2 text-sm transition-colors',
                      isActive
                        ? 'bg-white/10 font-medium text-white before:absolute before:inset-y-1.5 before:left-0 before:w-0.5 before:rounded-full before:bg-[#8FD1A8]'
                        : 'hover:bg-white/5 hover:text-white',
                    )
                  }
                >
                  <Icon size={18} />
                  {label}
                </NavLink>
              </li>
            ))}
          </ul>
        </div>
      ))}
    </nav>
  );
}

function UserCard({ userName, role, logout }: { userName?: string | undefined; role?: string | undefined; logout?: ReactNode }) {
  const initials = (userName ?? '?').split(/[\s@.]+/).filter(Boolean).slice(0, 2).map((p) => p.charAt(0).toUpperCase()).join('');
  return (
    <div className="flex items-center gap-3 border-t border-white/10 px-4 py-4">
      <span aria-hidden="true" className="grid size-9 shrink-0 place-items-center rounded-full bg-white/10 text-sm font-semibold text-white">{initials}</span>
      <div className="min-w-0 flex-1 text-xs">
        <p className="truncate text-sm text-white" title={userName}>{userName}</p>
        <p>{role}</p>
      </div>
      {logout && <div className="shrink-0 [&_button]:border-white/20 [&_button]:bg-transparent [&_button]:text-white [&_button:hover]:border-white/50">{logout}</div>}
    </div>
  );
}

/**
 * Navegação: barra lateral fixa a partir de 1024 px; abaixo disso, barra superior com menu que abre por cima
 * do conteúdo (fecha com Esc, com o fundo ou ao escolher uma tela).
 */
function Navigation({ groups, userName, role, officeName, logout }: {
  groups: NavGroup[]; userName?: string | undefined; role?: string | undefined; officeName?: string | undefined; logout?: ReactNode;
}) {
  const [open, setOpen] = useState(false);
  const { pathname } = useLocation();
  useEffect(() => {
    if (!open) return undefined;
    const close = (event: KeyboardEvent) => { if (event.key === 'Escape') setOpen(false); };
    window.addEventListener('keydown', close);
    document.body.style.overflow = 'hidden';
    return () => { window.removeEventListener('keydown', close); document.body.style.overflow = ''; };
  }, [open]);
  const current = groups.flatMap((g) => g.items).find((i) => (i.to === '/' ? pathname === '/' : pathname.startsWith(i.to)));

  return (
    <>
      <header className="sticky top-0 z-30 flex items-center justify-between gap-3 bg-nav px-4 py-2.5 text-nav-text shadow-[0_1px_0_rgba(255,255,255,0.06)] lg:hidden">
        <Brand officeName={current?.label} />
        <button type="button" onClick={() => setOpen(true)} aria-expanded={open} aria-controls="menu-principal"
          className="grid size-10 place-items-center rounded-md text-white hover:bg-white/10" aria-label="Abrir menu">
          <IconMenu size={20} />
        </button>
      </header>
      {open && <div className="drawer-overlay fixed inset-0 z-40 bg-ink/40 lg:hidden" onClick={() => setOpen(false)} aria-hidden="true" />}
      <aside id="menu-principal"
        className={cx(
          'flex w-64 shrink-0 flex-col bg-nav text-nav-text',
          'max-lg:fixed max-lg:inset-y-0 max-lg:left-0 max-lg:z-50 max-lg:w-[min(18rem,85vw)] max-lg:shadow-2xl max-lg:transition-transform max-lg:duration-200',
          open ? 'max-lg:translate-x-0' : 'max-lg:-translate-x-full max-lg:invisible',
          'lg:sticky lg:top-0 lg:h-screen',
        )}>
        <div className="flex items-center justify-between px-5 pb-5 pt-5">
          <Brand officeName={officeName} />
          <button type="button" onClick={() => setOpen(false)} className="grid size-9 place-items-center rounded-md text-white hover:bg-white/10 lg:hidden" aria-label="Fechar menu">
            <IconCross size={18} />
          </button>
        </div>
        <NavLinks groups={groups} onNavigate={() => setOpen(false)} />
        <UserCard userName={userName} role={role} logout={logout} />
      </aside>
    </>
  );
}

function DemoNavigation() {
  const { data } = useSession();
  return <Navigation groups={NAV_GROUPS} userName={data?.userName} role={data && roleName[data.role]} officeName={data?.officeName} />;
}

/** Ao trocar de tela, leva ao topo ou à âncora indicada (ex.: /integracoes#certificados). */
function useScrollOnNavigate() {
  const { pathname, hash } = useLocation();
  useEffect(() => {
    if (!hash) { window.scrollTo?.({ top: 0 }); return undefined; }
    const timer = window.setTimeout(() => document.getElementById(decodeURIComponent(hash.slice(1)))?.scrollIntoView?.({ behavior: 'smooth', block: 'start' }), 250);
    return () => window.clearTimeout(timer);
  }, [pathname, hash]);
}

export function AppShell({ identity }: { identity?: { userName: string; administrator: boolean; logout: ReactNode } } = {}) {
  const location = useLocation();
  useScrollOnNavigate();
  return (
    <div className="min-h-screen lg:flex">
      <a
        href="#conteudo"
        className="sr-only z-50 rounded-md bg-surface px-3 py-2 focus:not-sr-only focus:fixed focus:left-3 focus:top-3"
      >
        Pular para o conteúdo
      </a>
      {identity ? (
        <Navigation
          groups={identity.administrator ? [...NAV_GROUPS, ADMIN_GROUP] : NAV_GROUPS}
          userName={identity.userName}
          role={identity.administrator ? 'Administrador' : 'Operador fiscal'}
          logout={identity.logout}
        />
      ) : (
        <DemoNavigation />
      )}
      <div className="flex min-w-0 flex-1 flex-col">
        {!identity && <DemoBanner />}
        <main id="conteudo" key={location.pathname} className="page-enter mx-auto w-full max-w-[90rem] flex-1 px-4 py-6 sm:px-6 sm:py-7 lg:px-10 2xl:px-14">
          <Outlet />
        </main>
      </div>
    </div>
  );
}
