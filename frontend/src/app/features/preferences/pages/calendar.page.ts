import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { CalendarLinkCardComponent } from '../../calendar/components/calendar-link-card.component';

/** Your private calendar feed of bills and paydays. Reached from Preferences. */
@Component({
  selector: 'app-calendar-page',
  imports: [RouterLink, TranslatePipe, CalendarLinkCardComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <a class="link" routerLink="/preferences">{{ 'preferences.back' | t }}</a>
    <h1 class="page-title">{{ 'preferences.calendar' | t }}</h1>
    <div class="page-narrow">
      <app-calendar-link-card />
    </div>
  `,
})
export class CalendarPage {}
