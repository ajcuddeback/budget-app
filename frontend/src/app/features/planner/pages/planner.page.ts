import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, NavigationEnd, Router, RouterOutlet } from '@angular/router';
import { filter, firstValueFrom, map, startWith } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { AuthService } from '../../../core/auth.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { NoHouseholdComponent } from '../../../shared/components/no-household.component';
import { ScenarioListComponent } from '../components/scenario-list.component';
import { ScenarioNameDialogComponent } from '../components/scenario-name-dialog.component';
import { PlannerListStore } from '../data/planner-list.store';
import { MAX_SCENARIOS } from '../data/planner.models';
import { PlannerService } from '../data/planner.service';

/** The desktop breakpoint (design/README.md, Sizes): the list and the scenario side by side. */
const SIDE_BY_SIDE = '(min-width: 64rem)';

/**
 * What if…: the household's scenarios, and the open one beside them on a desktop.
 *
 * Smart. A scenario is shared with the household: every member reads every one, and a `VIEWER`
 * gets the list with no control that writes (ADR-0061). The limit of ten is the server's; the page
 * only says so before it refuses. Rename, duplicate and delete live on the open scenario.
 */
@Component({
  selector: 'app-planner-page',
  imports: [
    RouterOutlet,
    TranslatePipe,
    ErrorAlertComponent,
    NoHouseholdComponent,
    ScenarioListComponent,
    ScenarioNameDialogComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './planner.page.html',
  styleUrl: './planner.page.css',
})
export class PlannerPage {
  protected readonly store = inject(PlannerListStore);
  private readonly service = inject(PlannerService);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  /** The scenario open in the child route, or null on the list alone. */
  protected readonly openId = toSignal(
    this.router.events.pipe(
      filter((event) => event instanceof NavigationEnd),
      startWith(null),
      // Before the first navigation ends the child's snapshot is not there yet.
      map(() => this.route.firstChild?.snapshot?.paramMap.get('id') ?? null),
    ),
    { initialValue: null },
  );

  protected readonly naming = signal(false);
  protected readonly busy = signal(false);
  protected readonly dialogError = signal<ApiError | null>(null);

  protected readonly canWrite = computed(() => {
    const role = this.auth.membership()?.role;
    return role === 'OWNER' || role === 'MEMBER';
  });
  protected readonly atLimit = computed(() => this.store.scenarios().length >= MAX_SCENARIOS);
  protected readonly limit = MAX_SCENARIOS;

  constructor() {
    void this.load();
    // On a desktop the list sits beside a scenario, so an empty right-hand side opens the first.
    effect(() => {
      const first = this.store.scenarios()[0];
      if (this.store.loading() || this.openId() !== null || !first) {
        return;
      }
      if (typeof matchMedia === 'function' && matchMedia(SIDE_BY_SIDE).matches) {
        untracked(() => void this.router.navigate(['/planner', first.id], { replaceUrl: true }));
      }
    });
  }

  private async load(): Promise<void> {
    await this.auth.ensureLoaded();
    if (!this.auth.membership()) {
      this.store.noHousehold.set(true);
      this.store.loading.set(false);
      return;
    }
    await this.store.load();
  }

  protected openNew(): void {
    this.dialogError.set(null);
    this.store.notice.set(null);
    this.naming.set(true);
  }

  /** A new scenario is the real plan until something changes: open it to change it. */
  protected async create(name: string): Promise<void> {
    this.busy.set(true);
    this.dialogError.set(null);
    try {
      const made = await firstValueFrom(this.service.create({ name }));
      this.naming.set(false);
      await this.store.load();
      await this.router.navigate(['/planner', made.id]);
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.busy.set(false);
    }
  }
}
