import { useQueryClient } from '@tanstack/react-query';
import { useState, type ComponentType, type ReactNode, type SVGProps } from 'react';
import { NavLink, Outlet, useLocation } from 'react-router';
import { useApiBundle } from '../api/context';
import { useSession } from '../api/queries';
import {
  IconBuilding,
  IconCompare,
  IconHistory,
  IconLedger,
  IconMismatch,
  IconPlug,
  IconRecover,
} from './icons';
import { cx } from './ui';

interface NavItem {
  to: string;
  label: string;
  icon: ComponentType<SVGProps<SVGSVGElement> & { size?: number }>;
}

const NAV_GROUPS: Array<{ label: string; items: NavItem[] }> = [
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
      className="flex flex-wrap items-center justify-between gap-x-6 gap-y-2 bg-demo px-6 py-2 text-sm text-demo-ink"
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

function Sidebar({ userName, role, officeName, logout }: { userName?: string | undefined; role?: string | undefined; officeName?: string | undefined; logout?: ReactNode }) {
  return (
    <aside className="flex w-60 shrink-0 flex-col bg-nav text-nav-text max-lg:w-full max-lg:flex-row max-lg:items-center max-lg:overflow-x-auto">
      <div className="flex items-center gap-2.5 px-5 pb-6 pt-5 max-lg:p-3">
        <svg viewBox="0 0 32 32" className="size-7 shrink-0" aria-hidden="true">
          <rect width="32" height="32" rx="6" fill="#1F5F6B" />
          <path d="M8 10h16M8 16h10M8 22h6" stroke="#fff" strokeWidth="2.4" strokeLinecap="round" />
          <path d="M20 21.5l2.2 2.2L26 19.6" stroke="#8FD1A8" strokeWidth="2.4" fill="none" strokeLinecap="round" strokeLinejoin="round" />
        </svg>
        <div className="leading-tight max-lg:hidden">
          <p className="font-semibold text-white">Fiscal Audit</p>
          <p className="text-xs">{officeName}</p>
        </div>
      </div>

      <nav aria-label="Navegação principal" className="flex-1 px-3 max-lg:flex max-lg:px-1">
        {NAV_GROUPS.map((group) => (
          <div key={group.label} className="mb-5 max-lg:mb-0 max-lg:flex">
            <p className="px-2 pb-1.5 text-xs text-nav-text/60 max-lg:sr-only">{group.label}</p>
            <ul className="space-y-0.5 max-lg:flex max-lg:space-y-0">
              {group.items.map(({ to, label, icon: Icon }) => (
                <li key={to}>
                  <NavLink
                    to={to}
                    end={to === '/'}
                    className={({ isActive }) =>
                      cx(
                        'flex items-center gap-2.5 whitespace-nowrap rounded-md px-2 py-1.5 text-sm transition-colors',
                        isActive ? 'bg-white/10 font-medium text-white' : 'hover:bg-white/5 hover:text-white',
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

      <div className="border-t border-white/10 px-5 py-4 text-xs max-lg:hidden">
        <p className="text-sm text-white">{userName}</p>
        <p>{role}</p>
      </div>
      {logout && <div className="px-5 pb-4 max-lg:px-2 max-lg:pb-0">{logout}</div>}
    </aside>
  );
}

function DemoSidebar() {
  const { data } = useSession();
  return <Sidebar userName={data?.userName} role={data && roleName[data.role]} officeName={data?.officeName} />;
}

export function AppShell({ identity }: { identity?: { userName: string; administrator: boolean; logout: ReactNode } } = {}) {
  const location = useLocation();
  return (
    <div className="flex min-h-screen max-lg:flex-col">
      <a
        href="#conteudo"
        className="sr-only z-50 rounded-md bg-surface px-3 py-2 focus:not-sr-only focus:fixed focus:left-3 focus:top-3"
      >
        Pular para o conteúdo
      </a>
      {identity ? <Sidebar userName={identity.userName} role={identity.administrator ? 'Administrador' : 'Operador fiscal'} logout={identity.logout} /> : <DemoSidebar />}
      <div className="flex min-w-0 flex-1 flex-col">
        {!identity && <DemoBanner />}
        <main id="conteudo" key={location.pathname} className="mx-auto w-full max-w-6xl flex-1 px-6 py-7 lg:px-10">
          <Outlet />
        </main>
      </div>
    </div>
  );
}
