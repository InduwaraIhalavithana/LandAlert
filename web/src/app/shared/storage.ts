/** Remembers a choice on this device. When storage is blocked the site still works, it only forgets. */
export function remember(key: string, value: string): void {
  try {
    localStorage.setItem(key, value);
  } catch {
    console.warn(`Could not save "${key}": storage is blocked`);
  }
}
