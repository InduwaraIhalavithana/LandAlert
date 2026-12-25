import type { APIResponse, BrowserContext } from '@playwright/test';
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

/** Someone who has just signed up on the real server. Pages of this browser context are signed in. */
async function signUp(context: BrowserContext, name: string) {
  const id = `${Date.now()}${Math.floor(Math.random() * 1000)}`;
  const email = `${name}${id}@example.com`;
  const password = `made up ${id}`;
  /** Sends the cookies and the anti-forgery header, as our own page does. */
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
  expect((await send('POST', '/account/code', { email, language: 'en' })).status()).toBe(202);
  const sent = await code(context, email, 1);
  expect((await send('POST', '/account', { email, code: sent, password })).status()).toBe(201);
  return {
    send,
    places: async () => (await send('GET', '/me/places')).json() as Promise<{ id: number }[]>,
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
