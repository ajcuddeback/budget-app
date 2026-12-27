import { WritableSignal, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';

/** What the + button and the jump bar ask a page to open: `?do=add` on Transactions, … */
export type PageAction = 'add' | 'move' | 'pay-card' | 'envelope' | 'bill';

/**
 * The `?do=` a page was opened with, or asked for while it is open. The parameter is dropped from
 * the address at once, so Back or a reload never opens the form again. The page clears the signal
 * once it has opened the form, which it does only when its data is in and the member may write.
 */
export function pageAction(): WritableSignal<PageAction | null> {
  const route = inject(ActivatedRoute);
  const router = inject(Router);
  const asked = signal<PageAction | null>(null);
  route.queryParamMap.pipe(takeUntilDestroyed()).subscribe((query) => {
    const action = query.get('do');
    if (action === null) {
      return;
    }
    if (isPageAction(action)) {
      asked.set(action);
    }
    void router.navigate([], {
      relativeTo: route,
      queryParams: { do: null },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  });
  return asked;
}

function isPageAction(candidate: string): candidate is PageAction {
  return ['add', 'move', 'pay-card', 'envelope', 'bill'].includes(candidate);
}
