import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import {
  AbstractControl,
  FormControl,
  FormGroup,
  ReactiveFormsModule,
  ValidationErrors,
} from '@angular/forms';
import { ApiError } from '../../../core/api-error';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { FieldErrorComponent } from '../../../shared/components/field-error.component';
import { ModalDirective } from '../../../shared/components/modal.directive';
import { TAG_NAME_MAX_LENGTH, Tag, cleanTagName } from '../data/tag.models';

export type TagDialogMode = 'rename' | 'merge';

/**
 * A name the server would take, judged as it judges one: after trimming ({@link cleanTagName}).
 * Nothing but spaces is no name; spaces around one that fits do not count against the length.
 */
function tagName(control: AbstractControl): ValidationErrors | null {
  const value: unknown = control.value;
  if (typeof value !== 'string' || cleanTagName(value) !== null) {
    return null;
  }
  return value.trim() === ''
    ? { required: true }
    : { maxlength: { requiredLength: TAG_NAME_MAX_LENGTH, actualLength: value.trim().length } };
}

/**
 * Rename a tag, or merge it into another (#96, rule 21).
 *
 * Presentational: it asks and reports. **A rename onto a name another tag has** comes back as
 * `409 tag-name-taken`; the dialog then offers *Merge into {that tag} instead*, which is what the
 * person almost always meant, rather than leaving them to find Merge on their own.
 */
@Component({
  selector: 'app-tag-dialog',
  imports: [
    ReactiveFormsModule,
    TranslatePipe,
    ModalDirective,
    ErrorAlertComponent,
    FieldErrorComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <dialog class="dialog" appModal aria-labelledby="tag-dialog-title" (dismissed)="closed.emit()">
      <form class="stack" [formGroup]="form" (ngSubmit)="submit()">
        <h2 class="card-title" id="tag-dialog-title">
          {{
            (mode() === 'rename' ? 'tags.renameTitle' : 'tags.mergeTitle') | t: { name: tag().name }
          }}
        </h2>

        <app-error-alert [error]="shownError()" />

        @if (mode() === 'rename') {
          <div class="field">
            <label for="tag-name">{{ 'tags.name' | t }}</label>
            <input
              id="tag-name"
              class="input"
              type="text"
              autocomplete="off"
              [maxlength]="maxLength"
              formControlName="name"
              aria-describedby="tag-name-error"
            />
            <app-field-error [control]="name" errorId="tag-name-error" />
          </div>
          @if (takenBy(); as other) {
            <div>
              <button type="button" class="btn btn-secondary" (click)="offerMerge(other)">
                {{ 'tags.mergeInstead' | t: { name: other.name } }}
              </button>
            </div>
          }
        } @else {
          @if (others().length === 0) {
            <p class="card-note">{{ 'tags.noOther' | t }}</p>
          } @else {
            <div class="field">
              <label for="tag-merge-into">{{ 'tags.mergeInto' | t }}</label>
              <select
                id="tag-merge-into"
                class="input"
                formControlName="into"
                aria-describedby="tag-merge-hint"
              >
                @for (other of others(); track other.id) {
                  <option [value]="other.id">{{ other.name }}</option>
                }
              </select>
              <p class="field-hint" id="tag-merge-hint">
                {{ 'tags.mergeHint' | t: { name: tag().name } }}
              </p>
            </div>
          }
        }

        <div class="cluster dialog-actions">
          <button
            type="submit"
            class="btn btn-primary"
            [disabled]="busy() || (mode() === 'merge' && others().length === 0)"
          >
            @if (busy()) {
              {{ 'common.saving' | t }}
            } @else {
              {{ (mode() === 'rename' ? 'common.save' : 'tags.mergeAction') | t }}
            }
          </button>
          <button
            type="button"
            class="btn btn-secondary"
            [disabled]="busy()"
            (click)="closed.emit()"
          >
            {{ 'common.cancel' | t }}
          </button>
        </div>
      </form>
    </dialog>
  `,
})
export class TagDialogComponent {
  readonly tag = input.required<Tag>();
  /** What the dialog opens as. A refused rename can turn it into a merge. */
  readonly initialMode = input<TagDialogMode>('rename');
  /** Every tag of the household, for "Merge into…" and to name the one a rename collided with. */
  readonly tags = input.required<readonly Tag[]>();
  readonly busy = input(false);
  readonly error = input<ApiError | null>(null);

  readonly renamed = output<string>();
  readonly merged = output<string>();
  readonly closed = output<void>();

  protected readonly maxLength = TAG_NAME_MAX_LENGTH;
  protected readonly mode = signal<TagDialogMode>('rename');

  readonly name = new FormControl('', {
    nonNullable: true,
    validators: [tagName],
  });
  readonly into = new FormControl('', { nonNullable: true });
  readonly form = new FormGroup({ name: this.name, into: this.into });

  protected readonly others = computed(() =>
    this.tags().filter((other) => other.id !== this.tag().id),
  );

  /**
   * The tag a refused rename collided with — the server names it, `params.tagId` — so the merge
   * it meant can be offered.
   */
  protected readonly takenBy = computed(() => {
    const failure = this.error();
    if (failure?.code !== 'tag-name-taken') {
      return null;
    }
    const takenId = failure.params['tagId'];
    return this.others().find((other) => other.id === takenId) ?? null;
  });

  /** A rename's "name taken" is answered by the merge on screen, so it is not said twice. */
  protected readonly shownError = computed(() => {
    const failure = this.error();
    return this.mode() === 'merge' && failure?.code === 'tag-name-taken' ? null : failure;
  });

  constructor() {
    effect(() => {
      const tag = this.tag();
      const mode = this.initialMode();
      untracked(() => {
        this.mode.set(mode);
        this.name.reset(tag.name);
        this.into.reset(this.others()[0]?.id ?? '');
      });
    });
  }

  protected offerMerge(other: Tag): void {
    this.into.setValue(other.id);
    this.mode.set('merge');
  }

  protected submit(): void {
    if (this.busy()) {
      return;
    }
    if (this.mode() === 'rename') {
      if (this.name.invalid) {
        this.name.markAsTouched();
        return;
      }
      this.renamed.emit(this.name.value.trim());
      return;
    }
    if (this.into.value !== '') {
      this.merged.emit(this.into.value);
    }
  }
}
