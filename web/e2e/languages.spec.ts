import { en } from '../src/app/i18n/en';
import { si } from '../src/app/i18n/si';
import { ta } from '../src/app/i18n/ta';
import { choose, expect, troubles } from './base';
import { openAt, setPin } from './map';
import { cleanUp, code, linkIn, mailText, signInAsAdmin, subjects, test } from './people';

// Uses the real server and its test inbox. Nothing is recorded, because passwords are typed.
test.use({ trace: 'off', screenshot: 'off', video: 'off' });

/** The account of this test. The sample data is refused while there is one, so it goes also when the test failed. */
let mine = { email: '', password: '' };
test.afterEach(async ({ context }, { status, expectedStatus }) => {
  if (status !== expectedStatus) await cleanUp(context, mine.email, [mine.password]);
});

/** In the dry zone, away from the other tests and from each other. Somewhere else each time. */
const WHERE = { si: 8.6, ta: 8.7 };
/** What people write is shown as it is, in any language. */
const COMMENT = { si: 'පාර තවම වැහිලා', ta: 'பாலம் மூடப்பட்டுள்ளது' };

for (const [language, t] of [
  ['si', si],
  ['ta', ta],
] as const)
  test(`the whole journey in ${language}: sign up, post, get the email, be hidden, delete the account`, async ({
    context,
    page,
    person,
    browser,
    tiles,
  }) => {
    void tiles;
    test.setTimeout(240_000);
    const problems = troubles(page);
    const id = `${Date.now()}${Math.floor(Math.random() * 1000)}`;
    const email = `${language}${id}@example.com`;
    const password = `made up ${id}`;
    mine = { email, password };
    const main = page.getByRole('main');
    const button = (name: string) => main.getByRole('button', { name, exact: true });
    await choose(page, language, 'light');
    await openAt(page, {
      latitude: WHERE[language] + Math.random() / 20,
      longitude: 80.6 + Math.random() / 10,
    });

    // Signs up on the page. The email with the code is in this language too.
    await page.goto('/sign-up');
    await expect(page.locator('html')).toHaveAttribute('lang', language);
    await main.getByLabel(t.email).fill(email);
    await button(t.sendCode).click();
    const digits = await code(context, email, 1);
    expect((await subjects(context, email))[0]).toContain(t.brandStart + t.brandEnd);
    await main.getByLabel(t.codeLabel).fill(digits);
    await main.getByLabel(t.signInWord, { exact: true }).fill(password);
    await button(t.signUp).click();
    await expect(page).toHaveURL(/\/warnings$/);

    // Posts a flood with the pin.
    await page.goto('/warnings/new');
    await main.getByRole('radio', { name: t.typeFlood, exact: true }).check({ force: true });
    await setPin(page);
    await button(t.postSend).click();
    await page.waitForURL(/warnings\/\d+$/);
    const report = Number(page.url().split('/').pop());
    await expect(page.locator('#said')).toHaveText(t.postDone);
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(t.typeFlood);
    const state = page.locator('.one-state .state');
    await expect(state).toHaveText(t.stateNew);
    await button(t.notify).click();
    await expect(page.locator('.notify-said')).toHaveText(t.notifyOn);

    // Three confirm it, the first one on the page. That one also reports it, so that the admin sees it.
    const reader = await browser.newContext();
    await person(reader, 'reader');
    const other = await reader.newPage();
    await choose(other, language, 'dark');
    await other.goto(`/warnings/${report}`);
    const press = (name: string) =>
      other.getByRole('main').getByRole('button', { name, exact: true }).click();
    await press(t.voteSeen);
    await expect(other.locator('.vote-said')).toHaveText(t.voteSaved);
    for (const name of ['second', 'third']) {
      const voter = await person(await browser.newContext(), name);
      const answer = await voter.send('PUT', `/me/votes/${report}`, { vote: 'SEEN' });
      expect(answer.status()).toBe(200);
    }
    await page.reload();
    await expect(state).toHaveText(t.stateConfirmed);
    await main.getByLabel(t.commentLabel).fill(COMMENT[language]);
    await button(t.commentSend).click();
    await expect(page.locator('.comments .vote-said')).toHaveText(t.commentSaid);
    await other.reload();
    const comment = other.locator('.comments li');
    await expect(comment.locator('strong')).toHaveText(t.commentPoster);
    await expect(comment.locator('.comment-text')).toHaveText(COMMENT[language]);
    await press(t.flagOpen);
    await press(t.flagSend);
    await expect(other.locator('#flagged')).toHaveText(t.flagDone);

    // One email, in the words of the page. Before the warning is hidden: only the newest state is sent.
    const area = await page.locator('.one-area').innerText();
    const subject = `${t.typeFlood}, ${area}: ${t.stateConfirmed}`;
    const text = await mailText(context, email, subject);
    expect(text).toContain(`“${t.notify}”`);
    expect(linkIn(text)).toBe(`/warnings/${report}`);
    expect(await subjects(context, email)).toHaveLength(2);

    // The admin signs in, changes the language and hides it.
    const admin = await (await browser.newContext()).newPage();
    await admin.goto('/admin');
    await signInAsAdmin(admin);
    await expect(admin.locator('#view')).toHaveText(en.viewCheck);
    await admin.locator(`.languages [lang=${language}]`).click();
    await expect(admin.locator('#view')).toHaveText(t.viewCheck);
    const card = admin.locator('.adm-card').filter({ has: admin.locator(`#card-${report}`) });
    await expect(card).toContainText(t.chipReported);
    await expect(card).toContainText(area);
    await card.getByRole('button', { name: t.hide }).click();
    await expect(admin.locator('#sure')).toContainText(t.hideSure);
    await card.locator('.sure').getByRole('button', { name: t.hide, exact: true }).click();
    await expect(admin.locator('.adm-note')).toHaveText(t.hideDone);
    await expect(card).toHaveCount(0);
    await page.reload();
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(t.warningGone);

    // Deletes the account on the page. Nothing is left to sign in to.
    await page.goto('/account');
    await button(t.deleteTitle).click();
    await main.getByLabel(t.signInWord, { exact: true }).fill(password);
    await button(t.deleteNow).click();
    await expect(page.getByText(t.accountDeleted)).toBeVisible();
    // Before the browser itself writes down the refusal.
    expect(problems).toEqual([]);
    await main.getByLabel(t.email).fill(email);
    await main.getByLabel(t.signInWord, { exact: true }).fill(password);
    await button(t.signIn).click();
    await expect(page.locator('app-trouble .problem')).toHaveText(t.wrongSignIn);
  });
