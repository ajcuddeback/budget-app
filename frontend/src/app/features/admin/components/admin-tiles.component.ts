import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { DateTimePipe } from '../../../core/i18n/format.pipes';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { IconComponent } from '../../../shared/components/icon.component';
import { SystemHealth } from '../data/health.models';

/** What the system-health read has come back with so far. */
export type HealthRead =
  { state: 'loading' } | { state: 'failed' } | { state: 'ready'; health: SystemHealth };

/**
 * Admin's three status tiles (admin-console.md, *Redesign (A)*): is the server alright, when was
 * the last backup, which version runs. Health opens System health. Nothing here asks a server we
 * run whether a newer version exists (non-negotiable 9), so there is no "Up to date".
 */
@Component({
  selector: 'app-admin-tiles',
  imports: [RouterLink, TranslatePipe, DateTimePipe, IconComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ul class="tiles">
      <li>
        <a class="tile" routerLink="health">
          <span
            class="tile-mark"
            [class.is-positive]="healthy()"
            [class.is-warning]="warningCount() > 0"
          >
            <app-icon [name]="warningCount() > 0 ? 'alert' : 'check'" />
          </span>
          <span class="tile-text">
            <span class="tile-value" [class.is-warning]="warningCount() > 0">{{
              healthKey() | t: { count: warningCount() }
            }}</span>
            <span class="tile-link">{{ 'admin.health.heading' | t }}</span>
          </span>
        </a>
      </li>
      <li class="tile">
        <span class="tile-mark" [class.is-negative]="backup().state === 'none'">
          <app-icon [name]="backup().state === 'none' ? 'alert' : 'download'" />
        </span>
        <span class="tile-text">
          <span class="tile-value">{{ 'admin.tile.backup' | t }}</span>
          @switch (backup().state) {
            @case ('done') {
              <span class="tile-hint">{{ backupAt() | dateTime }}</span>
            }
            @case ('none') {
              <span class="tile-hint is-negative">{{ 'admin.tile.noBackup' | t }}</span>
            }
            @default {
              <span class="tile-hint">{{ statusKey() | t }}</span>
            }
          }
        </span>
      </li>
      <li class="tile">
        <span class="tile-mark"><app-icon name="server" /></span>
        <span class="tile-text">
          <span class="tile-value">{{ 'admin.tile.version' | t: { version: version() } }}</span>
        </span>
      </li>
    </ul>
  `,
  styles: `
    .tiles {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(14rem, 1fr));
      gap: var(--space-5);
      margin: 0;
      padding: 0;
      list-style: none;
    }
    .tile {
      display: flex;
      align-items: center;
      gap: var(--space-3);
      block-size: 100%;
      padding: var(--space-5);
      background: var(--surface);
      border-radius: var(--radius-lg);
      box-shadow: var(--ring-card), var(--shadow-2);
      color: var(--ink);
      text-decoration: none;
    }
    .tile-mark {
      display: grid;
      place-items: center;
      flex: none;
      inline-size: var(--avatar-md);
      block-size: var(--avatar-md);
      border-radius: var(--radius-pill);
      background: var(--surface-sunk);
      color: var(--ink-2);
      font-size: var(--text-body-lg);
    }
    .tile-mark.is-positive {
      background: var(--positive-soft);
      color: var(--positive);
    }
    .tile-mark.is-warning {
      background: var(--warning-soft);
      color: var(--warning);
    }
    .tile-mark.is-negative {
      background: var(--negative-soft);
      color: var(--negative);
    }
    .tile-text {
      display: flex;
      flex-direction: column;
      min-inline-size: 0;
    }
    .tile-value {
      font-weight: var(--weight-bold);
      font-variant-numeric: var(--numeric);
    }
    .tile-value.is-warning {
      color: var(--warning);
    }
    .tile-hint {
      font-size: var(--text-small);
      color: var(--ink-3);
    }
    .tile-hint.is-negative {
      color: var(--negative);
      font-weight: var(--weight-bold);
    }
    .tile-link {
      font-size: var(--text-small);
      color: var(--brand);
    }
    a.tile:hover .tile-link {
      text-decoration: underline;
    }
  `,
})
export class AdminTilesComponent {
  readonly read = input.required<HealthRead>();
  /** From the console's own read, so the tile shows even when the health read fails. */
  readonly version = input.required<string>();

  protected readonly warningCount = computed(() => {
    const read = this.read();
    return read.state === 'ready' ? read.health.warnings.length : 0;
  });

  protected readonly healthy = computed(
    () => this.read().state === 'ready' && this.warningCount() === 0,
  );

  protected readonly statusKey = computed<MessageKey>(() =>
    this.read().state === 'loading' ? 'admin.tile.checking' : 'admin.tile.unknown',
  );

  protected readonly healthKey = computed<MessageKey>(() => {
    const read = this.read();
    if (read.state !== 'ready') {
      return this.statusKey();
    }
    const count = read.health.warnings.length;
    if (count === 0) {
      return 'admin.tile.healthy';
    }
    return count === 1 ? 'admin.tile.lookAt.one' : 'admin.tile.lookAt.many';
  });

  protected readonly backupAt = computed(() => {
    const backup = this.backup();
    return backup.state === 'done' ? backup.at : null;
  });

  protected readonly backup = computed<
    { state: 'done'; at: string } | { state: 'none' } | { state: 'unknown' }
  >(() => {
    const read = this.read();
    if (read.state !== 'ready') {
      return { state: 'unknown' };
    }
    const { finishedAt, state } = read.health.backup;
    if (finishedAt) {
      return { state: 'done', at: finishedAt };
    }
    // An unreadable record is not the same as no backup: it says it could not tell.
    return state === 'NONE' ? { state: 'none' } : { state: 'unknown' };
  });
}
