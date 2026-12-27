import { Injectable, inject, signal } from '@angular/core';
import { catchError, firstValueFrom, of } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { MessageKey } from '../../../core/i18n/messages';
import { HouseholdService } from '../../household/data/household.service';
import { Scenario } from './planner.models';
import { PlannerService } from './planner.service';

/**
 * The scenario list, shared by the list and the open scenario beside it, so a rename, duplicate or
 * delete made in the scenario shows in the list at once. Provided by the planner's route, so it
 * lives as long as the place is open.
 *
 * Members are read only to name who made each scenario. A failed read leaves the names out and the
 * list stands: a missing name is not a reason to hide anyone's scenarios.
 */
@Injectable()
export class PlannerListStore {
  private readonly service = inject(PlannerService);
  private readonly household = inject(HouseholdService);

  readonly scenarios = signal<readonly Scenario[]>([]);
  /** User id → display name. */
  readonly members = signal<ReadonlyMap<string, string>>(new Map());
  readonly loading = signal(true);
  readonly loadError = signal<ApiError | null>(null);
  readonly noHousehold = signal(false);
  /** What the last rename, duplicate or delete did, said beside the list. */
  readonly notice = signal<MessageKey | null>(null);

  async load(): Promise<void> {
    this.loadError.set(null);
    try {
      const [page, members] = await Promise.all([
        firstValueFrom(this.service.list()),
        firstValueFrom(this.household.members().pipe(catchError(() => of([])))),
      ]);
      this.scenarios.set(page.content);
      this.members.set(new Map(members.map((member) => [member.userId, member.displayName])));
    } catch (thrown) {
      const error = asApiError(thrown);
      if (error.status === 403) {
        this.noHousehold.set(true);
      } else {
        this.loadError.set(error);
      }
    } finally {
      this.loading.set(false);
    }
  }
}
