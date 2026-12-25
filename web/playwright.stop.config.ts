import { defineConfig } from '@playwright/test';
import site from './playwright.config';

/** Stops the mail server and the database for a while, so nothing else may use the site meanwhile. */
export default defineConfig(site, {
  testDir: 'e2e/stop',
  testIgnore: [],
  workers: 1,
  timeout: 240_000,
});
