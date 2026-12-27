import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';

/** One tab of a place: its words and its route. */
export interface PlaceTab {
  readonly label: string;
  readonly link: string;
}

/**
 * A place's tabs, under its `h1` (mobile-app.md, *Places, tabs and routes*). Each tab is its own
 * route, so they are links in a named `nav` with `aria-current="page"` on the current one, not
 * an ARIA tab widget. A sunk pill track; the current tab raised on the surface. Scrolls sideways
 * when the tabs are wider than the screen.
 */
@Component({
  selector: 'app-place-tabs',
  imports: [RouterLink, RouterLinkActive],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <nav [attr.aria-label]="label()">
      <ul>
        @for (tab of tabs(); track tab.link) {
          <li>
            <a [routerLink]="tab.link" routerLinkActive="current" ariaCurrentWhenActive="page">{{
              tab.label
            }}</a>
          </li>
        }
      </ul>
    </nav>
  `,
  styles: `
    :host {
      display: block;
      max-inline-size: 100%;
      overflow-x: auto;
    }
    ul {
      display: inline-flex;
      gap: var(--space-1);
      margin: 0;
      padding: var(--space-1);
      list-style: none;
      border-radius: var(--radius-pill);
      background: var(--surface-sunk);
    }
    a {
      display: inline-flex;
      align-items: center;
      min-block-size: var(--touch);
      padding-inline: var(--space-4);
      border-radius: var(--radius-pill);
      color: var(--ink-2);
      font-weight: var(--weight-medium);
      text-decoration: none;
      white-space: nowrap;
      transition: background var(--dur-base) var(--ease-out);
    }
    a:hover {
      color: var(--ink);
    }
    a.current {
      background: var(--surface);
      box-shadow: var(--shadow-1);
      color: var(--ink);
      font-weight: var(--weight-bold);
    }
  `,
})
export class PlaceTabsComponent {
  /** The `nav`'s name: the place's, *"Budget"*. */
  readonly label = input.required<string>();
  readonly tabs = input.required<readonly PlaceTab[]>();
}
