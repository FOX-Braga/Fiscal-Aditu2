import type { Plugin } from 'vite';
import { z } from 'zod';

const endpoint = '/api/local/sieg/connection';
const sieg = 'https://api.sieg.com/api/v1';
const secret = z.object({ data: z.object({ data: z.object({ TOKEN_TESTE: z.string().trim().min(1) }) }) });
const jwtPattern = /"(eyJ[\w-]+\.[\w-]+\.[\w-]+)"/;

async function checkConnection(baoToken: string) {
  const signal = AbortSignal.timeout(15000);
  try {
    const stored = await fetch('http://127.0.0.1:8200/v1/kv/data/SIEG', {
      headers: { 'X-Vault-Token': baoToken }, redirect: 'error', signal,
    });
    if (!stored.ok) return { status: 503, message: 'O OpenBao não liberou a leitura de kv/SIEG.' };

    const key = secret.safeParse(await stored.json());
    if (!key.success) return { status: 503, message: 'O campo TOKEN_TESTE não foi encontrado no OpenBao.' };

    const auth = await fetch(`${sieg}/create-jwt`, {
      method: 'POST', headers: { 'X-Access-Mode': 'direct' }, redirect: 'error', signal,
    });
    const jwt = auth.ok ? jwtPattern.exec(await auth.text())?.[1] : undefined;
    if (!jwt) return { status: 502, message: 'O SIEG não forneceu um JWT para a API direta.' };

    const response = await fetch(`${sieg}/consultar-nsu`, {
      headers: { Authorization: `Bearer ${jwt}`, 'X-API-Key': key.data.data.data.TOKEN_TESTE },
      redirect: 'error', signal,
    });
    await response.body?.cancel();
    if (!response.ok) return { status: 502, message: `A consulta de NSUs retornou HTTP ${response.status}.` };
    return { status: 200, message: 'Conexão confirmada. A API direta aceitou a consulta ao intervalo de NSUs.' };
  } catch {
    return { status: 502, message: 'A consulta ao OpenBao ou ao SIEG falhou. Confira os serviços e tente novamente.' };
  }
}

export function siegLocal(baoToken?: string): Plugin {
  let busy = false;
  return {
    name: 'fiscal-audit-sieg-local',
    apply: 'serve',
    configureServer(server) {
      if (server.config.server.host !== '127.0.0.1') return;
      const host = `127.0.0.1:${server.config.server.port}`;
      server.middlewares.use(async (request, response, next) => {
        if (request.url !== endpoint) return next();
        function reply(status: number, message: string) {
          response.writeHead(status, { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' });
          response.end(JSON.stringify({ message }));
        }
        if (request.method !== 'POST') return reply(405, 'Método não permitido.');
        if (request.headers.host !== host || request.headers.origin !== `http://${host}`) {
          return reply(403, 'A consulta está disponível apenas na aplicação local.');
        }
        if (!baoToken) return reply(503, 'Inicie o frontend com uma credencial de leitura do OpenBao.');
        if (busy) return reply(429, 'Já existe uma consulta em andamento.');
        busy = true;
        try {
          const result = await checkConnection(baoToken);
          reply(result.status, result.message);
        } finally {
          busy = false;
        }
      });
    },
  };
}
