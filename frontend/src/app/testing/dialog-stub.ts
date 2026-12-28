import { afterAll, beforeEach } from 'vitest';

/**
 * The test DOM has no `<dialog>` methods, and the shared sheet (`app-sheet`) calls them. Between
 * each `beforeEach` and the end of the file these keep only the `open` attribute the real ones
 * would set; the prototype's own descriptors come back after the file.
 */
export function stubDialogs(): void {
  const names = ['show', 'showModal', 'close'] as const;
  const native = Object.getOwnPropertyDescriptors(HTMLDialogElement.prototype);
  beforeEach(() => {
    const open = function (this: HTMLDialogElement) {
      this.setAttribute('open', '');
    };
    Object.assign(HTMLDialogElement.prototype, {
      show: open,
      showModal: open,
      close(this: HTMLDialogElement) {
        this.removeAttribute('open');
      },
    });
  });
  // After the file, not each test: Angular destroys a test's fixtures after its own afterEach.
  afterAll(() => {
    for (const name of names) {
      const descriptor = native[name];
      if (descriptor) {
        Object.defineProperty(HTMLDialogElement.prototype, name, descriptor);
      } else {
        delete (HTMLDialogElement.prototype as Partial<HTMLDialogElement>)[name];
      }
    }
  });
}
