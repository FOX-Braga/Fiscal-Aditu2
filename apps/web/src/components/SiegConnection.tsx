import { useMutation } from '@tanstack/react-query';
import { z } from 'zod';
import { Panel, StatusTag } from './ui';

const result = z.object({ message: z.string() });

async function testConnection() {
  const response = await fetch('/api/local/sieg/connection', {
    method: 'POST',
    signal: AbortSignal.timeout(18000),
  });
  const data = result.safeParse(await response.json().catch(() => null));
  if (!data.success) throw new Error('A consulta real está disponível apenas no servidor local de desenvolvimento.');
  if (!response.ok) throw new Error(data.data.message);
  return data.data.message;
}

export function SiegConnection() {
  const connection = useMutation({ mutationFn: testConnection });
  return (
    <Panel className="mt-5 p-5">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <div className="flex flex-wrap items-center gap-2">
            <h2 className="font-semibold text-ink">API direta do SIEG</h2>
            <StatusTag label={{ text: 'Consulta real', tone: 'brand' }} />
          </div>
          <p className="mt-1 text-sm text-ink-soft">
            Verifica o acesso ao intervalo de NSUs da conta vinculada à chave do OpenBao.
          </p>
        </div>
        <button
          type="button"
          onClick={() => connection.mutate()}
          disabled={connection.isPending}
          className="rounded-md bg-brand px-4 py-2 text-sm font-semibold text-white disabled:opacity-60"
        >
          {connection.isPending ? 'Verificando…' : 'Testar conexão'}
        </button>
      </div>
      <div role="status" aria-live="polite">
        {connection.isSuccess ? <p className="mt-3 text-sm text-ink">{connection.data}</p> : null}
        {connection.isError ? <p className="mt-3 text-sm text-ink">{connection.error.message}</p> : null}
      </div>
    </Panel>
  );
}
