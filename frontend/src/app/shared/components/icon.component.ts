import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Renderer2,
  effect,
  inject,
  input,
  viewChild,
} from '@angular/core';
import { ICONS, IconName } from './icons.generated';

const SVG = 'http://www.w3.org/2000/svg';

/**
 * One of the design's icons or mascots (`design/icons`, `design/mascot`), drawn inline so it takes
 * the text colour (`currentColor`) and, for the mascot, the theme's roles. Always decorative:
 * whatever it means is in words beside it. It is 1em square; size it with `font-size` or the host's size.
 *
 * The shapes come from `icons.generated.ts` (tools/icons.mjs) and are built as SVG elements, never
 * through innerHTML. A paint that names a role, `var(--brand)`, is set as a style: an SVG
 * presentation attribute does not take a custom property in every browser.
 */
@Component({
  selector: 'app-icon',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { 'aria-hidden': 'true' },
  template: `<svg #svg xmlns="http://www.w3.org/2000/svg" focusable="false"></svg>`,
  styles: `
    :host {
      display: inline-block;
      flex: none;
      inline-size: 1em;
      block-size: 1em;
      line-height: 0;
      vertical-align: -0.125em;
    }
    svg {
      inline-size: 100%;
      block-size: 100%;
      overflow: visible;
    }
  `,
})
export class IconComponent {
  readonly name = input.required<IconName>();

  private readonly svg = viewChild.required<ElementRef<SVGSVGElement>>('svg');
  private readonly renderer = inject(Renderer2);

  constructor() {
    effect(() => {
      const icon = ICONS[this.name()];
      const root = this.svg().nativeElement;
      root.replaceChildren();
      this.renderer.setAttribute(root, 'viewBox', icon.viewBox);
      this.paint(root, icon.paint);
      for (const shape of icon.shapes) {
        const element = this.renderer.createElement(shape.tag, SVG) as SVGElement;
        this.paint(element, shape.attrs);
        this.renderer.appendChild(root, element);
      }
    });
  }

  private paint(element: SVGElement, attrs: Readonly<Record<string, string>>): void {
    for (const [name, value] of Object.entries(attrs)) {
      if (value.startsWith('var(')) {
        this.renderer.setStyle(element, name, value);
      } else {
        this.renderer.setAttribute(element, name, value);
      }
    }
  }
}
