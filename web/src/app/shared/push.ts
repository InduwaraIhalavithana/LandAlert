import type { NewDevice } from '../api/device';

/** Why alerts cannot be turned on here: an iPhone wants the site on its home screen first, or the browser cannot do it at all. */
export type Lack = 'home' | 'browser' | undefined;

export function lack(): Lack {
  if ('serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window)
    return undefined;
  // An iPad says it is a Mac, but no Mac has a touch screen.
  const apple =
    /iPhone|iPad|iPod/.test(navigator.userAgent) ||
    (navigator.userAgent.includes('Macintosh') && navigator.maxTouchPoints > 1);
  const added = matchMedia('(display-mode: standalone)').matches;
  return apple && !added ? 'home' : 'browser';
}

/** The visitor said no before. Only they can change that, in the browser's settings. */
export const forbidden = (): boolean =>
  'Notification' in window && Notification.permission === 'denied';

async function current(): Promise<PushSubscription | null> {
  if (lack()) return null;
  const worker = await navigator.serviceWorker.getRegistration('/');
  return (await worker?.pushManager.getSubscription()) ?? null;
}

/** The address of this browser at its push service, if it has one and may show alerts. */
export async function address(): Promise<string | undefined> {
  if (lack() || Notification.permission !== 'granted') return undefined;
  return (await current())?.endpoint;
}

export const text = (bytes: ArrayBuffer | null): string =>
  btoa(String.fromCharCode(...new Uint8Array(bytes ?? new ArrayBuffer())))
    .replaceAll('+', '-')
    .replaceAll('/', '_')
    .replace(/=+$/, '');

export const bytes = (base64url: string): Uint8Array<ArrayBuffer> =>
  Uint8Array.from(atob(base64url.replaceAll('-', '+').replaceAll('_', '/')), (c) =>
    c.charCodeAt(0),
  );

/** Undefined when the visitor said no. The question comes first: Safari allows it only right after a press. */
export async function subscribe(key: string): Promise<Omit<NewDevice, 'language'> | undefined> {
  if ((await Notification.requestPermission()) !== 'granted') return undefined;
  await navigator.serviceWorker.register('/sw.js');
  const worker = await navigator.serviceWorker.ready;
  let made = await worker.pushManager.getSubscription();
  if (made && text(made.options.applicationServerKey) !== key) {
    // Made with an older key of the server. The browser refuses a second one beside it.
    await made.unsubscribe();
    made = null;
  }
  made ??= await worker.pushManager.subscribe({
    userVisibleOnly: true,
    applicationServerKey: bytes(key),
  });
  return {
    endpoint: made.endpoint,
    p256dh: text(made.getKey('p256dh')),
    auth: text(made.getKey('auth')),
  };
}

/** Best done after the server has forgotten it. If it fails, the server still sends nothing. */
export async function unsubscribe(): Promise<void> {
  try {
    await (await current())?.unsubscribe();
  } catch {
    // The browser keeps an address that nobody uses.
  }
}
