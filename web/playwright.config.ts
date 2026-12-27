import { defineConfig } from '@playwright/test';

/** Runs against the real containers (docker compose up), not the development server. */
export default defineConfig({
  testDir: 'e2e',
  // Those have a command of their own: stop/ must run alone, samples/ needs the sample data.
  testIgnore: ['stop/**', 'samples/**'],
  fullyParallel: true,
  forbidOnly: !!process.env['CI'],
  retries: 0,
  workers: process.env['CI'] ? 2 : 4,
  reporter: [['list'], ['html', { open: 'never' }]],
  use: {
    baseURL: process.env['SITE_URL'] ?? 'http://localhost:8300',
    // On the owner's computer use the installed Chrome, so nothing has to be downloaded.
    channel: process.env['CI'] ? undefined : 'chrome',
    contextOptions: { reducedMotion: 'reduce' },
    trace: 'retain-on-failure',
  },
});
