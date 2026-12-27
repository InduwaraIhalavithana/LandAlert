import { Injector, afterNextRender, inject } from '@angular/core';

/** Moves the keyboard after something that was pressed is gone: to the first of these ids that is on the page then. Call it where a component is created. */
export function focusing() {
  const injector = inject(Injector);
  return (...ids: string[]): void => {
    afterNextRender(
      () =>
        ids
          .map((id) => document.getElementById(id))
          .find((e) => e)
          ?.focus(),
      { injector },
    );
  };
}
