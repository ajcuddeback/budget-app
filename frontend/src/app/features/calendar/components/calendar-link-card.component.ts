import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { ApiError, asApiError } from '../../../core/api-error';
import { DateTimePipe } from '../../../core/i18n/format.pipes';
import { I18nService } from '../../../core/i18n/i18n.service';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { CalendarFeed } from '../data/calendar-feed.models';
import { CalendarFeedService } from '../data/calendar-feed.service';

type Pending = 'replace' | 'turnOff' | null;

/**
 * Preferences → Calendar link (#153, calendar-feed.md, ADR-0075).
 *
 * **The link is a credential.** It is shown once, the moment it is made, and never again: the
 * server keeps only its hash. Before it is made the card says who can read it and that a calendar
 * provider keeps a copy. Making a new one, or turning it off, ends the old one at once, so both ask
 * first.
 */
@Component({
  selector: 'app-calendar-link-card',
  imports: [TranslatePipe, DateTimePipe, ErrorAlertComponent, ConfirmDialogComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './calendar-link-card.component.html',
  styleUrl: './calendar-link-card.component.css',
})
export class CalendarLinkCardComponent {
  private readonly service = inject(CalendarFeedService);
  protected readonly i18n = inject(I18nService);

  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly available = signal(false);
  protected readonly feed = signal<CalendarFeed | null>(null);

  protected readonly includeAmounts = signal(false);
  protected readonly busy = signal(false);
  protected readonly actionError = signal<ApiError | null>(null);
  protected readonly pending = signal<Pending>(null);
  protected readonly turnedOff = signal(false);

  /** The full link, held only until the page is left. */
  protected readonly link = signal<string | null>(null);
  protected readonly copyState = signal<'idle' | 'copied' | 'manual'>('idle');
  private readonly linkField = viewChild<ElementRef<HTMLTextAreaElement>>('linkField');

  /** A link on plain http travels unencrypted every time a calendar fetches it: say so first. */
  protected readonly plainHttp = window.location.protocol !== 'https:';

  protected readonly pendingText = computed(() =>
    this.pending() === 'turnOff'
      ? {
          heading: this.i18n.t('calendar.turnOffHeading'),
          message: this.i18n.t('calendar.turnOffMessage'),
          action: this.i18n.t('calendar.turnOff'),
        }
      : {
          heading: this.i18n.t('calendar.replaceHeading'),
          message: this.i18n.t('calendar.replaceMessage'),
          action: this.i18n.t('calendar.replace'),
        },
  );

  constructor() {
    void this.load();
  }

  protected async load(): Promise<void> {
    this.loading.set(true);
    this.loadError.set(null);
    try {
      const feeds = await firstValueFrom(this.service.list());
      this.available.set(feeds.available);
      this.feed.set(feeds.feeds[0] ?? null);
    } catch (thrown) {
      this.loadError.set(asApiError(thrown));
    } finally {
      this.loading.set(false);
    }
  }

  protected toggleAmounts(event: Event): void {
    this.includeAmounts.set((event.target as HTMLInputElement).checked);
  }

  protected requestCreate(): void {
    if (this.feed()) {
      this.pending.set('replace');
    } else {
      void this.create();
    }
  }

  protected requestTurnOff(): void {
    this.pending.set('turnOff');
  }

  protected cancel(): void {
    this.pending.set(null);
  }

  protected confirm(): void {
    if (this.pending() === 'turnOff') {
      void this.turnOff();
    } else {
      void this.create();
    }
  }

  private async create(): Promise<void> {
    this.busy.set(true);
    this.actionError.set(null);
    this.turnedOff.set(false);
    try {
      const created = await firstValueFrom(this.service.create(this.includeAmounts()));
      this.link.set(CalendarFeedService.linkFor(created.path));
      this.copyState.set('idle');
      this.feed.set({
        id: created.id,
        createdAt: created.createdAt,
        lastUsedAt: null,
        includeAmounts: created.includeAmounts,
      });
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
    } finally {
      this.pending.set(null);
      this.busy.set(false);
    }
  }

  private async turnOff(): Promise<void> {
    const current = this.feed();
    if (!current) {
      this.pending.set(null);
      return;
    }
    this.busy.set(true);
    this.actionError.set(null);
    try {
      await firstValueFrom(this.service.delete(current.id));
      this.feed.set(null);
      this.link.set(null);
      this.turnedOff.set(true);
    } catch (thrown) {
      this.actionError.set(asApiError(thrown));
    } finally {
      this.pending.set(null);
      this.busy.set(false);
    }
  }

  /**
   * Copies the link. The async clipboard API needs a secure context, and a home instance is often
   * plain `http://`, so the fallback matters (as the invitation link's copy does).
   */
  protected async copy(): Promise<void> {
    const field = this.linkField()?.nativeElement;
    const link = this.link();
    if (!field || !link) {
      return;
    }
    field.focus();
    field.select();
    try {
      if (navigator.clipboard) {
        await navigator.clipboard.writeText(link);
        this.copyState.set('copied');
        return;
      }
    } catch {
      // Fall through to the legacy path.
    }
    this.copyState.set(document.execCommand?.('copy') ? 'copied' : 'manual');
  }

  protected selectLink(event: Event): void {
    (event.target as HTMLTextAreaElement).select();
  }
}
