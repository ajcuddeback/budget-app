import { InstanceSettings } from './admin.models';

/** The switches under Admin's *Optional features*, in the order the card lists them. */
const OPTIONAL_FEATURE_SWITCHES = [
  'bankConnectionsEnabled',
  'metalPricesEnabled',
  'securityPricesEnabled',
  'housePriceIndexEnabled',
  'vinLookupEnabled',
  'notificationsEnabled',
  'calendarFeedsEnabled',
] as const satisfies readonly (keyof InstanceSettings)[];

/**
 * How many optional features are on, for the collapsed card's *"Optional features (3 on)"*. A
 * switch an older server does not send is not on: the card draws no row for it either.
 */
export function optionalFeaturesOn(settings: InstanceSettings): number {
  return OPTIONAL_FEATURE_SWITCHES.filter((name) => settings[name] === true).length;
}
