import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { asApiError } from '../../../core/api-error';
import { DateOnlyPipe } from '../../../core/i18n/format.pipes';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { ErrorAlertComponent } from '../../../shared/components/error-alert.component';
import { ReleaseNotesService } from '../data/release-notes.service';

/**
 * What changed in each version, newest first. The server sends plain text, and it is shown as
 * text: nothing here is rendered as HTML.
 */
@Component({
  selector: 'app-whats-new-page',
  imports: [TranslatePipe, DateOnlyPipe, ErrorAlertComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './whats-new.page.html',
  styleUrl: './whats-new.page.css',
})
export class WhatsNewPage {
  private readonly service = inject(ReleaseNotesService);
  protected readonly releases = rxResource({ stream: () => this.service.list() });
  protected readonly failure = () =>
    this.releases.error() ? asApiError(this.releases.error()) : null;
}
