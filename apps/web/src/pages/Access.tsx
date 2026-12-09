import { QueryClientProvider, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { z } from 'zod';
import { createQueryClient } from '../App';
import { Button, PageHeader, Panel } from '../components/ui';
import { formatCnpj } from '../lib/cnpj';

const base = '/api/v1/access';
const company = z.object({ id: z.uuid(), name: z.string(), cnpj: z.string() });
const sessionSchema = z.object({
  id: z.uuid(), active: z.boolean(), administrator: z.boolean(),
  csrfHeader: z.string(), csrfParameter: z.string(), csrfToken: z.string(),
});
const directorySchema = z.object({
  users: z.array(z.object({ id: z.uuid(), name: z.string(), administrator: z.boolean() })),
  companies: z.array(company),
  grants: z.array(z.object({ userId: z.uuid(), companyId: z.uuid() })),
});
type Session = z.infer<typeof sessionSchema>;
type Directory = z.infer<typeof directorySchema>;

class AccessError extends Error {
  constructor(readonly status: number) {
    super(status === 403 ? 'Este usuário não tem acesso. Consulte o administrador.'
      : status === 409 ? 'Já existe um cadastro com esse identificador ou a operação é protegida.'
      : status === 400 ? 'Revise os dados informados.'
      : status === 401 ? 'Sua sessão expirou. Entre novamente.'
      : 'Não foi possível concluir a operação.');
  }
}

async function request(path: string, init?: RequestInit) {
  const response = await fetch(base + path, init);
  if (!response.ok) throw new AccessError(response.status);
  return response;
}

async function read<T>(path: string, schema: z.ZodType<T>) {
  return schema.parse(await (await request(path)).json());
}

const fieldClass = 'w-full rounded-md border border-rule bg-surface px-3 py-2 text-sm';
const nameField = { name: 'name', required: true, className: fieldClass };

function CompanyList({ companies }: { companies: Directory['companies'] }) {
  return companies.length ? (
    <ul className="divide-y divide-rule">
      {companies.map((item) => <li className="px-4 py-3" key={item.id}>
        <span className="font-medium text-ink">{item.name}</span>
        <span className="ml-3 text-sm text-muted">{formatCnpj(item.cnpj)}</span>
      </li>)}
    </ul>
  ) : <p className="p-4 text-sm text-muted">Nenhum CNPJ disponível.</p>;
}

function Administration({ session }: { session: Session }) {
  const client = useQueryClient();
  const directory = useQuery({ queryKey: ['access', 'directory', session.id], queryFn: () => read('/admin', directorySchema) });
  const [selected, setSelected] = useState('');
  const [confirmDelete, setConfirmDelete] = useState(false);
  const change = useMutation({
    mutationFn: async ({ path, method, body }: { path: string; method: string; body?: object }) => {
      await request(path, {
        method,
        headers: { [session.csrfHeader]: session.csrfToken, 'Content-Type': 'application/json' },
        body: body ? JSON.stringify(body) : null,
      });
    },
    onSuccess: () => client.invalidateQueries({ queryKey: ['access', 'directory'] }),
  });
  if (directory.isPending) return <p role="status" className="mt-5">Carregando cadastros…</p>;
  if (directory.isError) return <p role="alert" className="mt-5">{directory.error.message}</p>;
  const user = directory.data.users.find((item) => item.id === selected && !item.administrator);
  const grants = new Set(directory.data.grants.filter((item) => item.userId === user?.id).map((item) => item.companyId));

  return (
    <div className="mt-5 space-y-5">
      <div aria-live="polite">
        {change.isError ? <p role="alert">{change.error.message}</p> : null}
        {change.isSuccess ? <p>Alteração salva.</p> : null}
      </div>
      <div className="grid gap-5 md:grid-cols-2">
        <Panel className="p-4">
          <form className="space-y-3" onSubmit={(event) => {
            event.preventDefault();
            const form = event.currentTarget;
            const data = new FormData(form);
            change.mutate({ path: '/admin/users', method: 'POST', body: { subject: data.get('subject'), name: data.get('name') } }, { onSuccess: () => form.reset() });
          }}>
            <h2 className="font-semibold">Vincular usuário do Keycloak</h2>
            <label className="block text-sm">ID do usuário no Keycloak<input name="subject" required pattern="[0-9a-fA-F\-]{36}" className={fieldClass} /></label>
            <label className="block text-sm">Nome de exibição<input {...nameField} maxLength={120} /></label>
            <Button type="submit" variant="primary" disabled={change.isPending}>Adicionar usuário</Button>
          </form>
        </Panel>
        <Panel className="p-4">
          <form className="space-y-3" onSubmit={(event) => {
            event.preventDefault();
            const form = event.currentTarget;
            const data = new FormData(form);
            change.mutate({ path: '/admin/companies', method: 'POST', body: { cnpj: data.get('cnpj'), name: data.get('name') } }, { onSuccess: () => form.reset() });
          }}>
            <h2 className="font-semibold">Cadastrar empresa</h2>
            <label className="block text-sm">CNPJ<input name="cnpj" required maxLength={32} className={fieldClass} /></label>
            <label className="block text-sm">Nome da empresa<input {...nameField} maxLength={160} /></label>
            <Button type="submit" variant="primary" disabled={change.isPending}>Adicionar empresa</Button>
          </form>
        </Panel>
      </div>
      <Panel className="p-4">
        <h2 className="font-semibold">Acesso por usuário</h2>
        <label className="mt-3 block max-w-md text-sm">Usuário
          <select className={fieldClass} value={user?.id ?? ''} onChange={(event) => {
            setSelected(event.target.value);
            setConfirmDelete(false);
          }}>
            <option value="">Selecione um usuário</option>
            {directory.data.users.filter((item) => !item.administrator)
              .map((item) => <option value={item.id} key={item.id}>{item.name} ({item.id})</option>)}
          </select>
        </label>
        {user ? (
          <>
            <ul className="my-3 divide-y divide-rule">
              {directory.data.companies.map((item) => (
                <li className="flex flex-wrap items-center justify-between gap-2 py-2" key={item.id}>
                  <span>{item.name} <span className="text-sm text-muted">{formatCnpj(item.cnpj)}</span></span>
                  <Button disabled={change.isPending} onClick={() => change.mutate({
                    path: `/admin/users/${user.id}/companies/${item.id}`,
                    method: grants.has(item.id) ? 'DELETE' : 'PUT',
                  })}>{grants.has(item.id) ? 'Revogar acesso' : 'Conceder acesso'}</Button>
                </li>
              ))}
            </ul>
            {confirmDelete ? <div className="space-y-2">
              <p>Remover {user.name} do Fiscal Audit? Os CNPJs continuarão cadastrados.</p>
              <Button disabled={change.isPending} onClick={() => change.mutate({ path: `/admin/users/${user.id}`, method: 'DELETE' }, {
                onSuccess: () => { setSelected(''); setConfirmDelete(false); },
              })}>Confirmar remoção</Button>{' '}
              <Button onClick={() => setConfirmDelete(false)}>Cancelar</Button>
            </div> : <Button onClick={() => setConfirmDelete(true)}>Remover usuário</Button>}
          </>
        ) : <CompanyList companies={directory.data.companies} />}
      </Panel>
    </div>
  );
}

function AssignedCompanies({ session }: { session: Session }) {
  const companies = useQuery({ queryKey: ['access', 'companies', session.id], queryFn: () => read('/companies', z.array(company)) });
  if (companies.isPending) return <p role="status" className="mt-5">Carregando CNPJs…</p>;
  if (companies.isError) return <p role="alert" className="mt-5">{companies.error.message}</p>;
  return <Panel className="mt-5"><CompanyList companies={companies.data} /></Panel>;
}

function AccessPage() {
  const session = useQuery({ queryKey: ['access', 'session'], queryFn: () => read('/session', sessionSchema), retry: false });
  const loginError = new URLSearchParams(window.location.search).get('login') === 'erro';
  return (
    <main className="mx-auto min-h-screen max-w-5xl px-5 py-8">
      <PageHeader title={session.data?.administrator ? 'Usuários e CNPJs' : 'Acesso ao Fiscal Audit'}
        description={session.data?.administrator ? 'Cadastre empresas e controle os vínculos dos usuários.' : undefined}
        aside={session.data ? <form action={base + '/logout'} method="post">
          <input type="hidden" name={session.data.csrfParameter} value={session.data.csrfToken} />
          <Button type="submit">Sair</Button>
        </form> : undefined} />
      {session.isPending ? <p role="status" className="mt-5">Verificando sessão…</p> : null}
      {session.isError ? <Panel className="mt-5 max-w-md space-y-3 p-5">
        {loginError ? <p role="alert">O login não foi concluído. Tente novamente.</p> : null}
        {session.error instanceof AccessError && session.error.status === 401
          ? <a href="/oauth2/authorization/keycloak" className="inline-block rounded-md bg-brand px-4 py-2 text-sm font-semibold text-white">Entrar com Keycloak</a>
          : <p role="alert">{session.error.message}</p>}
      </Panel> : null}
      {session.data && !session.data.active ? <p role="alert" className="mt-5">Este usuário está sem acesso. Consulte o administrador.</p> : null}
      {session.data?.active ? (session.data.administrator ? <Administration session={session.data} /> : <AssignedCompanies session={session.data} />) : null}
    </main>
  );
}

export function AccessApp() {
  const [client] = useState(createQueryClient);
  return <QueryClientProvider client={client}><AccessPage /></QueryClientProvider>;
}
