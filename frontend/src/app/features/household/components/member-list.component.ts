import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { HOUSEHOLD_ROLES, HouseholdRole } from '../../../core/auth.models';
import { CurrencyNamePipe, DateOnlyPipe, LocaleNamePipe } from '../../../core/i18n/format.pipes';
import { ROLE_KEY } from '../../../core/i18n/role-keys';
import { TranslatePipe } from '../../../core/i18n/t.pipe';
import { AvatarComponent } from '../../../shared/components/avatar.component';
import { ChipComponent, ChipTone } from '../../../shared/components/chip.component';
import { IconName } from '../../../shared/components/icons.generated';
import { Member } from '../data/household.models';

interface MemberRow {
  member: Member;
  isMe: boolean;
  /** The only owner has no way out until they hand ownership to someone else. */
  soleOwner: boolean;
  /** Set only where the member's own choice differs from what the household shows. */
  seesCurrency: string | null;
  seesLocale: string | null;
}

export interface RoleChange {
  member: Member;
  role: HouseholdRole;
}

/**
 * Who is in the household, and what each of them may do.
 *
 * Presentational: it renders what it is given and reports what the user chose. The controls follow
 * the rules the server enforces — an owner changes anyone's role but their own, an owner removes
 * others, anyone may leave, and the last owner may do neither — but they are a courtesy, and the
 * server refuses what the UI should not have offered.
 */
@Component({
  selector: 'app-member-list',
  imports: [
    TranslatePipe,
    DateOnlyPipe,
    CurrencyNamePipe,
    LocaleNamePipe,
    AvatarComponent,
    ChipComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './member-list.component.html',
})
export class MemberListComponent {
  readonly members = input.required<readonly Member[]>();
  /** The caller's membership id. */
  readonly myMembershipId = input.required<string>();
  /** The household's main currency, so a member who sees another one can say so. */
  readonly baseCurrency = input.required<string>();
  readonly isOwner = input(false);
  readonly busy = input(false);

  readonly roleChanged = output<RoleChange>();
  readonly removeRequested = output<Member>();
  readonly leaveRequested = output<Member>();

  protected readonly roles = HOUSEHOLD_ROLES;
  protected readonly roleKey = ROLE_KEY;
  /** A pencil for someone who can change things, an eye for someone who only looks. */
  protected readonly chip: Readonly<
    Record<HouseholdRole, { tone: ChipTone; icon: IconName | null }>
  > = {
    OWNER: { tone: 'brand', icon: null },
    MEMBER: { tone: 'by-hand', icon: 'pencil' },
    VIEWER: { tone: 'info', icon: 'eye' },
  };

  protected readonly rows = computed<readonly MemberRow[]>(() => {
    const members = this.members();
    const owners = members.filter((member) => member.role === 'OWNER').length;
    const base = this.baseCurrency();
    return members.map((member) => ({
      member,
      isMe: member.id === this.myMembershipId(),
      soleOwner: member.role === 'OWNER' && owners === 1,
      seesCurrency:
        member.displayCurrency && member.displayCurrency !== base ? member.displayCurrency : null,
      seesLocale: member.locale,
    }));
  });

  protected changeRole(member: Member, event: Event): void {
    const role = (event.target as HTMLSelectElement).value;
    if (HOUSEHOLD_ROLES.includes(role as HouseholdRole) && role !== member.role) {
      this.roleChanged.emit({ member, role: role as HouseholdRole });
    }
    // The list is the truth. Put the control back; a successful change re-renders it with the
    // new role, and a refused one leaves it showing what is still the case.
    (event.target as HTMLSelectElement).value = member.role;
  }
}
