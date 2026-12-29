import { readFileSync } from 'node:fs';
import type { APIResponse, BrowserContext, Page } from '@playwright/test';
import { expect, test as base } from './base';

const INBOX = process.env['MAIL_URL'] ?? 'http://127.0.0.1:8303';

/** The newest code sent to this address, once there are this many mails. */
export async function code(context: BrowserContext, email: string, mails: number): Promise<string> {
  let found = '';
  await expect
    .poll(async () => {
      const answer = await context.request.get(`${INBOX}/api/v1/search?query=to:${email}`);
      const { messages } = (await answer.json()) as { messages: { Snippet: string }[] };
      found = /\d{6}/.exec(messages[0]?.Snippet ?? '')?.[0] ?? '';
      return messages.length;
    })
    .toBe(mails);
  return found;
}

/** Sends as our own page does: with the cookies of this browser context and the anti-forgery header. */
export async function sender(context: BrowserContext) {
  const send = async (method: string, path: string, data?: object): Promise<APIResponse> => {
    const cookies = await context.cookies();
    const token = cookies.find((c) => c.name === 'XSRF-TOKEN')?.value ?? '';
    return context.request.fetch(`/api/v1${path}`, {
      method,
      data,
      headers: { 'X-XSRF-TOKEN': token },
    });
  };
  await send('GET', '/session');
  return send;
}

/** A value from .env. Tests that use a password from there must not be recorded. */
export function setting(key: string): string | undefined {
  return new RegExp(`^${key}=(.+?)\\r?$`, 'm').exec(readFileSync('../.env', 'utf8'))?.[1];
}

/** Fills in the sign-in form of the admin's page with the keyboard. Gives the admin's address. */
export async function signInAsAdmin(page: Page): Promise<string> {
  const secret = setting('ADMIN_PASSWORD');
  if (!secret) throw new Error('No ADMIN_PASSWORD in .env: run start-services.bat');
  const email = setting('ADMIN_EMAIL') ?? 'admin@landalert.example';
  await page.getByLabel('Email').fill(email);
  // Not fill(): its error message would repeat the text.
  const box = page.getByLabel('Password', { exact: true });
  await box.evaluate((e, v) => {
    (e as HTMLInputElement).value = v;
    e.dispatchEvent(new Event('input'));
  }, secret);
  await box.press('Enter');
  return email;
}

/** Someone who has just signed up on the real server. Pages of this browser context are signed in. */
async function signUp(context: BrowserContext, name: string) {
  const id = `${Date.now()}${Math.floor(Math.random() * 1000)}`;
  const email = `${name}${id}@example.com`;
  const password = `made up ${id}`;
  const send = await sender(context);
  expect((await send('POST', '/account/code', { email, language: 'en' })).status()).toBe(202);
  const sent = await code(context, email, 1);
  expect((await send('POST', '/account', { email, code: sent, password })).status()).toBe(201);
  return {
    send,
    reports: async () => (await send('GET', '/me/reports')).json() as Promise<{ id: number }[]>,
    leave: async () => expect((await send('POST', '/me/delete', { password })).status()).toBe(204),
  };
}

type Person = Awaited<ReturnType<typeof signUp>>;

/** `person` signs somebody up. The account is deleted after the test, also when the test failed. */
export const test = base.extend<{
  person: (context: BrowserContext, name: string) => Promise<Person>;
}>({
  person: async ({ context }, use) => {
    void context; // asked for only so that it is still open when the accounts are deleted
    const all: Person[] = [];
    await use(async (context, name) => {
      const someone = await signUp(context, name);
      all.push(someone);
      return someone;
    });
    for (const someone of all) await someone.leave();
  },
});
