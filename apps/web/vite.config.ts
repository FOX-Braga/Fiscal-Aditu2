/// <reference types="vitest/config" />
import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import { defineConfig, loadEnv } from 'vite';
import { siegLocal } from './server/siegLocal.ts';

// O servidor de desenvolvimento escuta apenas em localhost: nada é exposto na rede.
export default defineConfig(({ command, mode }) => ({
  plugins: [
    react(),
    tailwindcss(),
    command === 'serve' && mode === 'development'
      ? siegLocal(loadEnv(mode, '.', 'FISCAL_AUDIT_LOCAL_BAO_TOKEN').FISCAL_AUDIT_LOCAL_BAO_TOKEN)
      : undefined,
  ],
  server: {
    host: '127.0.0.1',
    port: 5173,
    strictPort: true,
  },
  preview: {
    host: '127.0.0.1',
    port: 4173,
    strictPort: true,
  },
  build: {
    sourcemap: true,
  },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: ['./src/test/setup.ts'],
    css: false,
    restoreMocks: true,
  },
}));
