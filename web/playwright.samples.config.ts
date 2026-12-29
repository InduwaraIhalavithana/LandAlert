import { defineConfig } from '@playwright/test';
import site from './playwright.config';

/** Needs sample data that was loaded just before (load-sample-data.bat): it uses the sample people, and unblocks the one who is blocked. */
export default defineConfig(site, {
  testDir: 'e2e/samples',
  testIgnore: [],
  workers: 1,
  // The emails of "Notify me" are waited for twice, up to a minute each.
  timeout: 300_000,
});
