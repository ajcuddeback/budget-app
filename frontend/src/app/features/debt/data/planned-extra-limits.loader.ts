import { Signal, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { PlannedExtraLimits } from './planned-extra.models';
import { PlannedExtrasService } from './planned-extras.service';

/**
 * Holds the limits for whatever month the planned-extra sheet is on (#128). A page makes one and
 * hands `value` to the sheet; the sheet asks for a month through `load`.
 *
 * Any failure leaves `value` as `null`, which the sheet reads as "no ceiling known": a server a
 * release behind answers 404, a past month is 422, and either way the server still decides on save.
 * A slow answer for a month the person has already left is dropped.
 */
export class PlannedExtraLimitsLoader {
  private readonly current = signal<PlannedExtraLimits | null>(null);
  private ticket = 0;

  readonly value: Signal<PlannedExtraLimits | null> = this.current.asReadonly();

  constructor(private readonly service: PlannedExtrasService) {}

  async load(month: string, excludeId?: string | null): Promise<void> {
    const mine = ++this.ticket;
    if (!/^\d{4}-\d{2}$/.test(month)) {
      this.current.set(null);
      return;
    }
    try {
      const result = await firstValueFrom(this.service.limits(month, excludeId ?? undefined));
      if (mine === this.ticket) {
        this.current.set(result);
      }
    } catch {
      if (mine === this.ticket) {
        this.current.set(null);
      }
    }
  }

  clear(): void {
    this.ticket++;
    this.current.set(null);
  }
}
