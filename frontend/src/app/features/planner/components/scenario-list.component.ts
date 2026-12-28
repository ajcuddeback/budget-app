import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ChipComponent } from '../../../shared/components/chip.component';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { Scenario } from '../data/planner.models';

/**
 * The household's scenarios, each with who made it, how many changes it holds, and a chip when
 * any needs a look. Presentational. A scenario whose maker has left (or whose maker the members
 * read could not name) shows the count alone.
 */
@Component({
  selector: 'app-scenario-list',
  imports: [RouterLink, TranslatePipe, ChipComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './scenario-list.component.html',
  styleUrl: './scenario-list.component.css',
})
export class ScenarioListComponent {
  readonly scenarios = input.required<readonly Scenario[]>();
  /** User id → display name. */
  readonly members = input<ReadonlyMap<string, string>>(new Map());
  readonly openId = input<string | null>(null);

  protected readonly rows = computed(() =>
    this.scenarios().map((scenario) => {
      const maker = scenario.createdBy ? this.members().get(scenario.createdBy) : undefined;
      const one = scenario.changeCount === 1;
      const key: MessageKey = maker
        ? one
          ? 'planner.row.byOne'
          : 'planner.row.by'
        : one
          ? 'planner.row.changesOne'
          : 'planner.row.changesMany';
      return {
        scenario,
        open: scenario.id === this.openId(),
        needsLookKey: (scenario.needsLookCount === 1
          ? 'planner.row.needsLookChipOne'
          : 'planner.row.needsLookChip') as MessageKey,
        meta: { key, params: { name: maker ?? '', count: scenario.changeCount } },
      };
    }),
  );
}
