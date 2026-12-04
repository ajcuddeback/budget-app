import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';
import { BillsService } from '../../bills/data/bills.service';
import { IncomeService } from '../../bills/data/income.service';
import { DebtPlanService } from '../../debt/data/debt-plan.service';
import { EnvelopesService } from '../../envelopes/data/envelopes.service';
import { RealItem, TargetType } from './planner.models';

/**
 * Reads the real item a change is about, through the services the real pages use.
 *
 * Two things need it: an edit's form (it starts from the real values, so only what differs is
 * sent) and the apply confirmation (it shows the real value now, and the `version` the apply
 * carries). Read-only: this never writes to the real plan; only the apply endpoint does.
 */
@Injectable({ providedIn: 'root' })
export class RealItemsService {
  private readonly bills = inject(BillsService);
  private readonly income = inject(IncomeService);
  private readonly envelopes = inject(EnvelopesService);
  private readonly plan = inject(DebtPlanService);

  /** `404` when the item is gone, which is what the apply says too. */
  read(type: TargetType, id: string | null, month: string): Observable<RealItem> {
    switch (type) {
      case 'BILL':
        return this.bills.get(id ?? '', month).pipe(
          map((bill) => ({
            name: bill.name,
            amount: bill.expectedAmount,
            schedule: bill.schedule,
            startDate: bill.startDate ?? null,
            version: bill.version,
          })),
        );
      case 'INCOME':
        return this.income.get(id ?? '', month).pipe(
          map((source) => ({
            name: source.name,
            amount: source.amount,
            schedule: source.schedule,
            startDate: source.startDate,
            version: source.version,
          })),
        );
      case 'ENVELOPE':
        return this.envelopes.get(id ?? '').pipe(
          map((envelope) => ({
            name: envelope.name,
            amount: envelope.amount,
            schedule: null,
            startDate: null,
            version: envelope.version,
          })),
        );
      default:
        return this.plan.get().pipe(
          map((plan) => ({
            name: '',
            amount: plan.extraAmount,
            schedule: null,
            startDate: null,
            version: plan.version,
          })),
        );
    }
  }
}
