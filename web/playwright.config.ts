import { defineConfig } from '@playwright/test';

const env = (globalThis as { process?: { env: Record<string, string | undefined> } }).process?.env ?? {};
const port = env.E2E_PORT ?? '18421';
const dataDir = env.E2E_DATA_DIR ?? `/tmp/mcas-e2e-${Date.now()}`;

// Runs the real server distribution (./gradlew :server:installDist) against the built web app (npm run build).
export default defineConfig({
  testDir: './e2e',
  timeout: 60_000,
  fullyParallel: false,
  workers: 1,
  reporter: [['list']],
  use: {
    baseURL: `http://127.0.0.1:${port}`,
    locale: 'de-DE',
    timezoneId: 'Europe/Berlin',
    viewport: { width: 1440, height: 900 },
    trace: 'off',
  },
  webServer: {
    command: '../server/build/install/mcas-server/bin/mcas-server',
    url: `http://127.0.0.1:${port}/healthz`,
    reuseExistingServer: false,
    timeout: 60_000,
    env: {
      MCAS_PORT: port,
      MCAS_HOST: '127.0.0.1',
      MCAS_DATA_DIR: dataDir,
      MCAS_WEB_DIR: 'dist',
      MCAS_AUTO_BACKUPS: 'false',
      MCAS_TZ: 'Europe/Berlin',
    },
  },
});
