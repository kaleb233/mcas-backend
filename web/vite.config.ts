import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';

const backend = (globalThis as { process?: { env: Record<string, string | undefined> } }).process?.env.MCAS_BACKEND ?? 'http://127.0.0.1:8420';

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': backend,
      '/healthz': backend,
    },
  },
  build: {
    outDir: 'dist',
    sourcemap: false,
    chunkSizeWarningLimit: 1500,
  },
  test: {
    include: ['src/**/*.test.ts'],
  },
});
