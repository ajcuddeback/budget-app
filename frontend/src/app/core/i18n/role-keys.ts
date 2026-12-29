import { HouseholdRole } from '../auth.models';
import { MessageKey } from './messages';

/** Typed, so a template cannot ask for a role label that does not exist. */
export const ROLE_KEY: Readonly<Record<HouseholdRole, MessageKey>> = {
  OWNER: 'role.OWNER',
  MEMBER: 'role.MEMBER',
  VIEWER: 'role.VIEWER',
};

export const ROLE_DESCRIPTION_KEY: Readonly<Record<HouseholdRole, MessageKey>> = {
  OWNER: 'role.OWNER.description',
  MEMBER: 'role.MEMBER.description',
  VIEWER: 'role.VIEWER.description',
};

/** One fact a line for Household's "Who can do what". */
export const ROLE_FACT_KEY: Readonly<Record<HouseholdRole, MessageKey>> = {
  OWNER: 'role.OWNER.fact',
  MEMBER: 'role.MEMBER.fact',
  VIEWER: 'role.VIEWER.fact',
};

/** Household's "Make Sam a viewer?" confirm: its heading, its one line, and its button. */
export const ROLE_CHANGE_KEY: Readonly<
  Record<HouseholdRole, { heading: MessageKey; message: MessageKey; confirm: MessageKey }>
> = {
  OWNER: {
    heading: 'members.roleHeading.OWNER',
    message: 'members.roleMessage.OWNER',
    confirm: 'members.roleConfirm.OWNER',
  },
  MEMBER: {
    heading: 'members.roleHeading.MEMBER',
    message: 'members.roleMessage.MEMBER',
    confirm: 'members.roleConfirm.MEMBER',
  },
  VIEWER: {
    heading: 'members.roleHeading.VIEWER',
    message: 'members.roleMessage.VIEWER',
    confirm: 'members.roleConfirm.VIEWER',
  },
};
