/// <reference types="vitest/config" />
import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import { defineConfig, loadEnv } from 'vite';
import { siegLocal } from './server/siegLocal.ts';

// O servidor de desenvolvimento escuta apenas em localhost: nada é exposto na rede.
export default defineConfig(({ command, mode }) => {
  const env = loadEnv(mode, '.', ['VITE_DATA_SOURCE', 'FA_ACCESS_DEV_API_PORT']);
  const identity = mode === 'identity' || env.VITE_DATA_SOURCE === 'identity';
  const javaApi = `http://127.0.0.1:${env.FA_ACCESS_DEV_API_PORT ?? '8083'}`;
  return {
    cacheDir: identity ? 'node_modules/.vite-identity' : undefined,
    plugins: [
      react(),
      tailwindcss(),
      command === 'serve' && mode === 'development' && !identity
        ? siegLocal(loadEnv(mode, '.', 'FISCAL_AUDIT_LOCAL_BAO_TOKEN').FISCAL_AUDIT_LOCAL_BAO_TOKEN)
        : undefined,
    ],
    server: {
      host: '127.0.0.1',
      port: identity ? 5174 : 5173,
      strictPort: true,
      cors: identity ? false : undefined,
      proxy: identity ? {
        '/api/v1/access': javaApi,
        '/oauth2/authorization/keycloak': javaApi,
        '/login/oauth2/code/keycloak': javaApi,
      } : undefined,
    },
    preview: {
      host: '127.0.0.1',
      port: 4173,
      strictPort: true,
    },
    build: { sourcemap: true },
    test: {
      environment: 'jsdom',
      globals: true,
      setupFiles: ['./src/test/setup.ts'],
      css: false,
      restoreMocks: true,
    },
  };
});
