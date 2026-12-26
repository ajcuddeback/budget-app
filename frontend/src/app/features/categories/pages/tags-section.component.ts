import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiError, asApiError, isOldServer } from '../../../core/api-error';
import { I18nService } from '../../../core/i18n/i18n.service';
import { MessageKey } from '../../../core/i18n/messages';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ConfirmDialogComponent } from '../../../shared/components/confirm-dialog.component';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { TagDialogComponent, TagDialogMode } from '../components/tag-dialog.component';
import { Tag, tagKey } from '../data/tag.models';
import { TagsService } from '../data/tags.service';

/**
 * The Categories page's **Tags** section (#96, docs/features/transactions.md rule 21).
 *
 * Smart, like Pay a card's sheet: it fetches and writes the household's tags itself, so the
 * Categories page stays about categories. Each tag shows how many transactions carry it, and
 * **Rename**, **Merge into…** and **Delete**. None of them moves money, and the delete says so.
 * A `VIEWER` sees the list with no write action; the server refuses one regardless (`403`).
 *
 * Tag names are a person's own words and are rendered as text, in their own `dir="auto"`.
 */
@Component({
  selector: 'app-tags-section',
  imports: [
    RouterLink,
    TranslatePipe,
    ErrorAlertComponent,
    ConfirmDialogComponent,
    TagDialogComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (available()) {
      <section class="card" aria-labelledby="tags-heading">
        <h2 class="card-title" id="tags-heading">{{ 'tags.heading' | t }}</h2>
        <p class="card-note">{{ 'tags.lede' | t }}</p>
        <app-error-alert [error]="actionError()" [subject]="actionErrorTag()" />
        @if (notice(); as said) {
          <div class="alert alert-success" role="status">
            <p>{{ said | t }}</p>
          </div>
        }
        @if (loading()) {
          <p role="status">{{ 'common.loading' | t }}</p>
        } @else if (tags().length === 0) {
          <p class="card-note">{{ 'tags.empty' | t }}</p>
        } @else {
          <ul class="rows">
            @for (tag of tags(); track tag.id) {
              <li class="row">
                <div class="row-main">
                  <span class="row-title"
                    ><bdi dir="auto">{{ tag.name }}</bdi></span
                  >
                  <!-- The count opens the ledger on this tag, with its total. -->
                  <a
                    class="row-sub link"
                    routerLink="/transactions"
                    [queryParams]="{ tagId: tag.id }"
                  >
                    {{ countLabel(tag) }}
                  </a>
                </div>
                @if (canWrite()) {
                  <div class="row-actions">
                    <button
                      type="button"
                      class="btn btn-secondary btn-small"
                      [attr.aria-label]="'tags.renameFor' | t: { name: tag.name }"
                      [disabled]="busyId() === tag.id"
                      (click)="open(tag, 'rename')"
                    >
                      {{ 'tags.rename' | t }}
                    </button>
                    @if (tags().length > 1) {
                      <button
                        type="button"
                        class="btn btn-secondary btn-small"
                        [attr.aria-label]="'tags.mergeFor' | t: { name: tag.name }"
                        [disabled]="busyId() === tag.id"
                        (click)="open(tag, 'merge')"
                      >
                        {{ 'tags.merge' | t }}
                      </button>
                    }
                    <button
                      type="button"
                      class="btn btn-danger btn-small"
                      [attr.aria-label]="'tags.deleteFor' | t: { name: tag.name }"
                      [disabled]="busyId() === tag.id"
                      (click)="askToDelete(tag)"
                    >
                      {{ 'common.delete' | t }}
                    </button>
                  </div>
                }
              </li>
            }
          </ul>
        }
      </section>
    }

    @if (dialog(); as target) {
      <app-tag-dialog
        [tag]="target.tag"
        [initialMode]="target.mode"
        [tags]="tags()"
        [busy]="dialogBusy()"
        [error]="dialogError()"
        (renamed)="rename(target.tag, $event)"
        (merged)="merge(target.tag, $event)"
        (closed)="closeDialog()"
      />
    }

    @if (confirmText(); as text) {
      <app-confirm-dialog
        [heading]="text.heading"
        [message]="text.message"
        [confirmLabel]="text.action"
        tone="destructive"
        [busy]="busyId() !== null"
        (confirmed)="confirmDelete()"
        (cancelled)="pendingDelete.set(null)"
      />
    }
  `,
})
export class TagsSectionComponent {
  private readonly service = inject(TagsService);
  private readonly i18n = inject(I18nService);

  /** A `VIEWER` reads tags and changes none. */
  readonly canWrite = input(false);

  protected readonly tags = signal<readonly Tag[]>([]);
  protected readonly loading = signal(true);
  /** `false` on a server older than tags: the section is then not shown at all. */
  protected readonly available = signal(true);
  protected readonly busyId = signal<string | null>(null);
  protected readonly actionError = signal<ApiError | null>(null);
  protected readonly actionErrorTag = signal<string | null>(null);
  protected readonly notice = signal<MessageKey | null>(null);

  protected readonly dialog = signal<{ tag: Tag; mode: TagDialogMode } | null>(null);
  protected readonly dialogBusy = signal(false);
  protected readonly dialogError = signal<ApiError | null>(null);
  protected readonly pendingDelete = signal<Tag | null>(null);

  protected readonly confirmText = computed(() => {
    const tag = this.pendingDelete();
    if (!tag) {
      return null;
    }
    return {
      heading: this.i18n.t('tags.deleteHeading', { name: tag.name }),
      // Says no money moves: that is what somebody deleting a label is afraid of.
      message:
        tag.transactionCount === 1
          ? this.i18n.t('tags.deleteMessageOne')
          : this.i18n.t('tags.deleteMessage', { count: tag.transactionCount }),
      action: this.i18n.t('tags.deleteAction'),
    };
  });

  constructor() {
    void this.load();
  }

  protected countLabel(tag: Tag): string {
    return tag.transactionCount === 1
      ? this.i18n.t('tags.countOne')
      : this.i18n.t('tags.count', { count: tag.transactionCount });
  }

  protected open(tag: Tag, mode: TagDialogMode): void {
    if (!this.canWrite()) {
      return;
    }
    this.resetMessages();
    this.dialogError.set(null);
    this.dialogBusy.set(false);
    this.dialog.set({ tag, mode });
  }

  protected closeDialog(): void {
    this.dialog.set(null);
    this.dialogError.set(null);
  }

  protected async rename(tag: Tag, name: string): Promise<void> {
    if (name === tag.name) {
      this.closeDialog();
      return;
    }
    await this.write(
      () => this.service.rename(tag.id, name),
      'tags.renamed',
      (tags, renamed) => byName(tags.map((one) => (one.id === renamed.id ? renamed : one))),
    );
  }

  protected async merge(tag: Tag, intoTagId: string): Promise<void> {
    // The answer is the tag merged into, with its count after the merge.
    await this.write(
      () => this.service.merge(tag.id, intoTagId),
      'tags.merged',
      (tags, into) =>
        tags.filter((one) => one.id !== tag.id).map((one) => (one.id === into.id ? into : one)),
    );
  }

  protected askToDelete(tag: Tag): void {
    if (!this.canWrite()) {
      return;
    }
    this.resetMessages();
    this.pendingDelete.set(tag);
  }

  protected async confirmDelete(): Promise<void> {
    const tag = this.pendingDelete();
    if (!tag) {
      return;
    }
    this.busyId.set(tag.id);
    try {
      await firstValueFrom(this.service.remove(tag.id));
      this.pendingDelete.set(null);
      this.notice.set('tags.deleted');
      this.tags.update((tags) => tags.filter((one) => one.id !== tag.id));
    } catch (thrown) {
      this.pendingDelete.set(null);
      this.actionError.set(asApiError(thrown));
      this.actionErrorTag.set(tag.name);
    } finally {
      this.busyId.set(null);
    }
  }

  /**
   * A refused write keeps the dialog open with the reason; nothing on the list changes. One that
   * lands updates the list from the server's answer, rather than reading every tag again.
   */
  private async write(
    request: () => ReturnType<TagsService['rename']>,
    said: MessageKey,
    apply: (tags: readonly Tag[], answer: Tag) => readonly Tag[],
  ) {
    this.dialogBusy.set(true);
    this.dialogError.set(null);
    try {
      const answer = await firstValueFrom(request());
      this.dialog.set(null);
      this.notice.set(said);
      this.tags.update((tags) => apply(tags, answer));
    } catch (thrown) {
      this.dialogError.set(asApiError(thrown));
    } finally {
      this.dialogBusy.set(false);
    }
  }

  private resetMessages(): void {
    this.notice.set(null);
    this.actionError.set(null);
    this.actionErrorTag.set(null);
  }

  private async load(): Promise<void> {
    try {
      this.tags.set((await firstValueFrom(this.service.list())).content);
    } catch (thrown) {
      const failure = asApiError(thrown);
      if (isOldServer(failure)) {
        this.available.set(false);
      } else {
        this.actionError.set(failure);
      }
    } finally {
      this.loading.set(false);
    }
  }
}

/**
 * In the list's order, as `GET /api/tags` sends it: by name ignoring case, then id. A renamed tag
 * moves to where the next read would put it.
 */
function byName(tags: readonly Tag[]): readonly Tag[] {
  return [...tags].sort((a, b) => compare(tagKey(a.name), tagKey(b.name)) || compare(a.id, b.id));
}

function compare(a: string, b: string): number {
  return a < b ? -1 : a > b ? 1 : 0;
}
