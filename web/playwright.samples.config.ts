import { defineConfig } from '@playwright/test';
import site from './playwright.config';

/** Needs sample data that was loaded just before (load-sample-data.bat): only votes of accounts older than a day count. */
export default defineConfig(site, {
  testDir: 'e2e/samples',
  testIgnore: [],
  workers: 1,
  timeout: 120_000,
});
