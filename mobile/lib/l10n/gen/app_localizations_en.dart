// ignore: unused_import
import 'package:intl/intl.dart' as intl;

import 'app_localizations.dart';

// ignore_for_file: type=lint

/// The translations for English (`en`).
class AppLocalizationsEn extends AppLocalizations {
  AppLocalizationsEn([String locale = 'en']) : super(locale);

  @override
  String get accounts_activeTag => 'In use';

  @override
  String get accounts_add => 'Add an account';

  @override
  String get accounts_addFirst => 'Add your first account';

  @override
  String get accounts_addTitle => 'Add an account';

  @override
  String get accounts_added => 'Account added.';

  @override
  String get accounts_apr => 'APR (%)';

  @override
  String get accounts_archive => 'Archive';

  @override
  String accounts_archiveHeading(String name) {
    return 'Archive $name?';
  }

  @override
  String get accounts_archiveMessage =>
      'It keeps its history, hides it from lists, and stops taking new transactions. Its balance leaves the subtotal for its currency, so that figure will change. You can bring it back whenever you like.';

  @override
  String get accounts_archiveMessagePhone =>
      'It keeps its history, hides it from lists, and stops taking new transactions. You can bring it back whenever you like.';

  @override
  String get accounts_archivedHeading => 'Archived';

  @override
  String get accounts_archivedNote => 'These keep their history and take no new transactions.';

  @override
  String get accounts_archivedNoteWritable =>
      'These keep their history and take no new transactions. Bring one back at any time.';

  @override
  String get accounts_archivedNotice => 'That account has been archived.';

  @override
  String get accounts_archivedTag => 'Archived';

  @override
  String get accounts_cardTerms => 'Card terms';

  @override
  String get accounts_cardTermsHint =>
      'All optional. With a limit, the card\'s page shows how much of it you\'re using.';

  @override
  String get accounts_conflictBody =>
      'Nothing you typed has been saved. This is what the account says now:';

  @override
  String accounts_conflictField(String field, String value) {
    return '$field: $value';
  }

  @override
  String get accounts_conflictOverwrite => 'Keep mine and save';

  @override
  String get accounts_conflictTitle => 'Somebody else saved first';

  @override
  String get accounts_conflictUseLatest => 'Use theirs';

  @override
  String get accounts_creditLimit => 'Credit limit';

  @override
  String get accounts_currency => 'Currency';

  @override
  String get accounts_currencyHint =>
      'The currency this account is held in. Nothing is ever converted behind your back.';

  @override
  String get accounts_currencyLocked =>
      'The currency cannot be changed once an account has transactions: the amounts already recorded would quietly start meaning something else.';

  @override
  String get accounts_dayHint =>
      'Days of the month, 1 to 31. A day a month doesn\'t have means its last day.';

  @override
  String get accounts_delete => 'Delete';

  @override
  String accounts_deleteHeading(String name) {
    return 'Delete $name?';
  }

  @override
  String get accounts_deleteMessage =>
      'This permanently removes the account, and it cannot be undone. To keep an account\'s history, archive it instead.';

  @override
  String get accounts_deletedNotice => 'That account has been deleted.';

  @override
  String get accounts_dueDay => 'Payment due day';

  @override
  String get accounts_edit => 'Edit';

  @override
  String get accounts_editTitle => 'Edit account';

  @override
  String get accounts_emptyBody =>
      'An account is a place money sits — a current account, a savings pot, a credit card, or cash in a tin. Add the ones you have and you can start recording what happens in them.';

  @override
  String get accounts_emptyReadOnly =>
      'Your role in this household is read-only, so someone else will need to add them.';

  @override
  String get accounts_group_CASH => 'Cash';

  @override
  String get accounts_group_CHECKING => 'Current accounts';

  @override
  String get accounts_group_CREDIT_CARD => 'Credit cards';

  @override
  String get accounts_group_INVESTMENT => 'Investments';

  @override
  String get accounts_group_SAVINGS => 'Savings';

  @override
  String get accounts_group_unknown => 'Other';

  @override
  String get accounts_groupTotal => 'Total';

  @override
  String get accounts_heading => 'Your accounts';

  @override
  String get accounts_hideArchived => 'Hide archived';

  @override
  String get accounts_import => 'Import';

  @override
  String get accounts_lastFour => 'Last four digits';

  @override
  String get accounts_lastFourHint =>
      'Optional, and only if it has a number. It is shown beside the name so you can tell two similar accounts apart. Clear this box to remove them.';

  @override
  String get accounts_lastFourNone => 'none';

  @override
  String get accounts_lede =>
      'Where your household\'s money sits. Tell Budget Owl about each account once, and transactions can be recorded against the right one.';

  @override
  String get accounts_name => 'Name';

  @override
  String get accounts_nameHint =>
      'Whatever you call it. Two accounts may share a name — the last four digits tell them apart.';

  @override
  String accounts_nameWithDigits(String name, String digits) {
    return '$name •$digits';
  }

  @override
  String accounts_notShown(String count) {
    return '$count more accounts are not shown here.';
  }

  @override
  String get accounts_notShownOne => '1 more account is not shown here.';

  @override
  String get accounts_openingBalance => 'Opening balance';

  @override
  String get accounts_openingBalanceHint =>
      'What the account held when you started tracking it. A credit card you owe on starts negative, like -400. Use digits and a dot.';

  @override
  String get accounts_save => 'Save account';

  @override
  String get accounts_saved => 'Account saved.';

  @override
  String accounts_showArchived(String count) {
    return 'Show $count archived';
  }

  @override
  String get accounts_state => 'Status';

  @override
  String get accounts_statementDay => 'Statement day';

  @override
  String get accounts_subtotal => 'Subtotal';

  @override
  String get accounts_subtotalUnavailable => 'Subtotal unavailable';

  @override
  String get accounts_title => 'Accounts';

  @override
  String get accounts_type => 'Type';

  @override
  String get accounts_type_CASH => 'Cash';

  @override
  String get accounts_type_CHECKING => 'Current account';

  @override
  String get accounts_type_CREDIT_CARD => 'Credit card';

  @override
  String get accounts_type_INVESTMENT => 'Investment';

  @override
  String get accounts_type_SAVINGS => 'Savings';

  @override
  String get accounts_type_unknown => 'Other';

  @override
  String get accounts_unarchive => 'Bring back';

  @override
  String get accounts_unarchivedNotice => 'That account is back in your lists.';

  @override
  String get admin_accountCountLabel => 'Accounts';

  @override
  String get admin_accountsEmpty => 'Nobody can sign in.';

  @override
  String get admin_accountsHeading => 'Accounts';

  @override
  String get admin_accountsLede =>
      'Everybody who can sign in to this server. Read-only here — suspending or removing an account is not something this screen does.';

  @override
  String get admin_administratorLabel => 'Administrator';

  @override
  String get admin_administratorTag => 'Administrator';

  @override
  String get admin_conflictChanged => 'What changed:';

  @override
  String get admin_conflictMessage =>
      'These settings changed after this page read them, so nothing has been saved and what you entered is still here.';

  @override
  String get admin_conflictNothingVisible =>
      'Nothing visible here changed, but somebody saved these settings while you were editing them.';

  @override
  String get admin_conflictTitle => 'Somebody else saved first';

  @override
  String get admin_field_oidcClientId => 'Client ID';

  @override
  String get admin_field_oidcClientSecret => 'Client secret';

  @override
  String get admin_field_oidcEnabled => 'Single sign-on';

  @override
  String get admin_field_oidcIssuerUri => 'Issuer URL';

  @override
  String get admin_field_oidcProvisioningEnabled => 'Account creation through the provider';

  @override
  String get admin_field_passwordLoginEnabled => 'Email and password sign-in';

  @override
  String get admin_field_registrationOpen => 'Registration';

  @override
  String get admin_instanceHeading => 'This instance';

  @override
  String admin_joined(String date) {
    return 'Joined $date';
  }

  @override
  String get admin_keepMine => 'Save my changes anyway';

  @override
  String get admin_lede =>
      'Who can sign in to this server, and how. Everything else an operator does — backups, upgrades, the database — is done on the machine, because the machine is yours.';

  @override
  String get admin_metalPrices_heading => 'Live metal prices';

  @override
  String get admin_metalPrices_off => 'Off. This server looks nothing up.';

  @override
  String get admin_metalPrices_on => 'On. This server looks up metal prices.';

  @override
  String get admin_metalPrices_savedOff => 'Live metal prices are off. Nothing more is sent.';

  @override
  String get admin_metalPrices_savedOn =>
      'Live metal prices are on. The first prices arrive within a few minutes.';

  @override
  String get admin_metalPrices_turnOff => 'Turn off live metal prices';

  @override
  String get admin_metalPrices_turnOn => 'Turn on live metal prices';

  @override
  String admin_metalPrices_whatIsSent(String host) {
    return 'When on, your server asks $host for the spot price of gold, silver, platinum and palladium: one request per metal, carrying only its symbol (XAU, XAG, XPT, XPD), at most every 4 hours. Nothing about your holdings, accounts or household is sent. $host sees your server\'s IP address.';
  }

  @override
  String get admin_metalPrices_whenOff =>
      'Off, nothing is sent anywhere. Holdings already following the price keep the last one stored, with its date, and any asset can be valued by hand.';

  @override
  String get admin_nothingChanged => 'Nothing had changed, so nothing was saved.';

  @override
  String get admin_oidcClientId => 'Client ID';

  @override
  String get admin_oidcClientIdHint => 'The identifier your provider issued for Budget Owl.';

  @override
  String get admin_oidcIssuer => 'Issuer URL';

  @override
  String get admin_oidcIssuerHint =>
      'Where your provider publishes its configuration, such as https://id.example.org. Use https: the client secret is sent to this host.';

  @override
  String get admin_oidcLede =>
      'Optional. If you already run an identity provider, this adds a second way in. It changes nothing about what anybody may see once they are signed in.';

  @override
  String get admin_oidcLegend => 'Single sign-on';

  @override
  String get admin_oidcNotProven =>
      'No owner has signed in through your provider yet. Until one has, email and password sign-in stays on.';

  @override
  String get admin_oidcOffConfirm => 'Turn it off';

  @override
  String get admin_oidcOffHeading => 'Turn off single sign-on?';

  @override
  String get admin_oidcOffMessage =>
      'Email and password sign-in will be switched back on, so that nobody is left without a way in. Your provider\'s details are cleared, and anybody who signed in through it will need a password instead.';

  @override
  String get admin_oidcOffWarning =>
      'Turning this off also switches email and password sign-in back on, so that nobody is left without a way in.';

  @override
  String admin_oidcProven(String date) {
    return 'An owner signed in through your provider on $date, so email and password sign-in can now be turned off.';
  }

  @override
  String get admin_oidcProvisioning =>
      'Create an account for anybody who signs in through the provider';

  @override
  String get admin_oidcProvisioningHint =>
      'An account on its own sees nothing. Joining the household still needs an invitation, so nobody in your provider\'s directory lands inside your finances.';

  @override
  String get admin_oidcSecret => 'Client secret';

  @override
  String get admin_oidcSecretHint =>
      'Budget Owl never shows a stored secret back — not to anybody, including you. Leave this empty to keep the one you have, or type a new one to replace it. If you cannot remember it, replace it.';

  @override
  String get admin_oidcSwitch => 'Offer sign-in through my provider';

  @override
  String get admin_passwordHint =>
      'Email and password is a permanent part of Budget Owl. Once another way in is working you can stop offering this one, but it is always in the build and can always be switched back on.';

  @override
  String get admin_passwordLegend => 'Email and password';

  @override
  String get admin_passwordLockedRule =>
      'An owner has to complete a sign-in through your provider first. Proving the new way in works before the old one is hidden is what stops you being locked out of your own records, on your own hardware, with nobody to call.';

  @override
  String get admin_passwordLockedTitle => 'This cannot be turned off yet';

  @override
  String get admin_passwordOffRecovery =>
      'If your provider later stops working, this is switched back on from the machine itself. On the server, run:';

  @override
  String get admin_passwordOffRecoveryAfter =>
      'Nothing in the browser can help once the browser is the thing you cannot get in through.';

  @override
  String get admin_passwordOffRecoveryCommand => 'deploy/restore-password-login.sh';

  @override
  String get admin_passwordOn => 'Email and password sign-in is on.';

  @override
  String get admin_passwordSwitch => 'Offer sign-in with an email address and a password';

  @override
  String get admin_registrationConsequence =>
      'While registration is open, anybody who can reach this server over the network can create themselves an account. If it is reachable from the internet, that means anybody at all. Leave it closed and invite the people you want instead.';

  @override
  String get admin_registrationLegend => 'Registration';

  @override
  String get admin_registrationOpening => 'Saving now will open registration.';

  @override
  String get admin_registrationSwitch => 'Let anyone create an account';

  @override
  String get admin_saved => 'Saved.';

  @override
  String get admin_secretNotSet => 'No secret set.';

  @override
  String get admin_secretSet => 'A secret is set.';

  @override
  String get admin_setupLabel => 'Set up';

  @override
  String get admin_setupUnrecorded => 'Not recorded';

  @override
  String get admin_signingInHeading => 'Signing in';

  @override
  String get admin_status_ACTIVE => 'Active';

  @override
  String get admin_status_DISABLED => 'Disabled';

  @override
  String get admin_status_unknown => 'Unknown status';

  @override
  String get admin_timeZone_choose => 'Choose a time zone';

  @override
  String get admin_timeZone_fromDevice =>
      'Set from this device\'s time zone. Change it here if it is not right.';

  @override
  String get admin_timeZone_heading => 'Time zone';

  @override
  String get admin_timeZone_label => 'Time zone';

  @override
  String get admin_timeZone_noMatch => 'No time zone matches.';

  @override
  String get admin_timeZone_note =>
      'Today and this month follow this zone, for everyone on this server.';

  @override
  String get admin_timeZone_save => 'Set time zone';

  @override
  String admin_timeZone_saved(String zone) {
    return 'Time zone saved: $zone.';
  }

  @override
  String get admin_timeZone_search => 'Search time zones';

  @override
  String get admin_title => 'Administration';

  @override
  String get admin_useLatest => 'Take the latest';

  @override
  String get admin_versionLabel => 'Version';

  @override
  String get app_name => 'Budget Owl';

  @override
  String get app_skipToContent => 'Skip to main content';

  @override
  String get assets_add => 'Add an asset';

  @override
  String assets_created(String name) {
    return '$name added.';
  }

  @override
  String get assets_delete_confirm => 'Delete';

  @override
  String get assets_delete_heading => 'Delete this asset?';

  @override
  String assets_delete_message(String name) {
    return '$name and every value you recorded for it will be deleted. A loan it secured stays.';
  }

  @override
  String assets_deleted(String name) {
    return '$name deleted.';
  }

  @override
  String get assets_dialog_addTitle => 'Add an asset';

  @override
  String get assets_dialog_editTitle => 'Edit asset';

  @override
  String get assets_empty_body =>
      'Add your home or car at a value you choose, or a metal holding by its weight and purity. Link a home to its mortgage to see your equity.';

  @override
  String get assets_empty_heading => 'No assets yet';

  @override
  String get assets_entries_add => 'Add an entry';

  @override
  String assets_entries_added(String quantity) {
    return 'Added. You now hold $quantity.';
  }

  @override
  String get assets_entries_back => 'Assets';

  @override
  String get assets_entries_date => 'Date';

  @override
  String get assets_entries_delete_confirm => 'Delete';

  @override
  String get assets_entries_delete_heading => 'Delete this entry?';

  @override
  String assets_entries_delete_message(String kind, String quantity, String date) {
    return '$kind $quantity on $date will be deleted.';
  }

  @override
  String assets_entries_deleteFor(String kind, String quantity, String date) {
    return 'Delete $kind $quantity, $date';
  }

  @override
  String get assets_entries_empty => 'No entries yet.';

  @override
  String get assets_entries_holding => 'You hold';

  @override
  String get assets_entries_kind => 'What happened';

  @override
  String get assets_entries_kind_BOUGHT => 'Bought';

  @override
  String get assets_entries_kind_SOLD => 'Sold';

  @override
  String get assets_entries_limit =>
      'This holding has 1,000 entries, the most it can have. Delete one first.';

  @override
  String get assets_entries_link => 'Bought and sold';

  @override
  String assets_entries_linkFor(String name) {
    return 'Bought and sold, $name';
  }

  @override
  String get assets_entries_list => 'Entries';

  @override
  String get assets_entries_notFound => 'That metal holding isn\'t here. It may have been deleted.';

  @override
  String assets_entries_qtyGrams(String quantity) {
    return '$quantity g';
  }

  @override
  String assets_entries_qtyOunces(String quantity) {
    return '$quantity troy oz';
  }

  @override
  String get assets_entries_quantity => 'Weight';

  @override
  String get assets_entries_quantityProblem =>
      'Enter a weight above zero, using digits and a dot, with up to 6 decimals.';

  @override
  String assets_entries_removed(String quantity) {
    return 'Deleted. You now hold $quantity.';
  }

  @override
  String get assets_entries_save => 'Add entry';

  @override
  String get assets_entries_title => 'Bought and sold';

  @override
  String assets_equity(String equity, String owed, String debt) {
    return 'Equity $equity · owes $owed on $debt';
  }

  @override
  String assets_equityCurrency(String owed, String debt) {
    return 'Owes $owed on $debt, in another currency, so no equity is worked out.';
  }

  @override
  String assets_equityNoValue(String owed, String debt) {
    return 'Owes $owed on $debt. Equity appears once this has a value.';
  }

  @override
  String get assets_field_chooseMetal => 'Choose a metal';

  @override
  String get assets_field_currency => 'Currency';

  @override
  String assets_field_currencyDefault(String currency) {
    return 'Your household\'s currency ($currency)';
  }

  @override
  String get assets_field_currencyHint => 'The currency this value is in.';

  @override
  String get assets_field_debt => 'Loan it secures';

  @override
  String get assets_field_debtHint =>
      'A mortgage for a home, a car loan for a car. Your equity is the value less what that loan owes.';

  @override
  String get assets_field_kind => 'What it is';

  @override
  String get assets_field_liveHint =>
      'Your server looks up the spot price every few hours. The value is in US dollars.';

  @override
  String get assets_field_liveOff =>
      'Live spot prices are off on this server. Your administrator can turn them on in Admin.';

  @override
  String get assets_field_metal => 'Metal';

  @override
  String get assets_field_name => 'Name';

  @override
  String get assets_field_noDebt => 'None';

  @override
  String get assets_field_note => 'Note';

  @override
  String get assets_field_purity => 'Purity';

  @override
  String get assets_field_purityHint =>
      'As a fraction: 0.9999 for fine gold, 0.9167 for 22 carat, 0.925 for sterling silver.';

  @override
  String get assets_field_quantity => 'Weight';

  @override
  String get assets_field_unit => 'Unit';

  @override
  String get assets_field_valuation => 'Value it at';

  @override
  String get assets_field_value => 'Value';

  @override
  String get assets_field_valueAsOf => 'Value as of';

  @override
  String get assets_history_change => 'Over this range';

  @override
  String assets_history_chartLabel(String metal) {
    return '$metal value over time';
  }

  @override
  String assets_history_currency(String currency) {
    return 'Values in $currency';
  }

  @override
  String get assets_history_empty => 'No price history yet. It builds as prices come in.';

  @override
  String get assets_history_heading => 'Metals over time';

  @override
  String get assets_history_liveOff => 'Live prices are off, so this uses the daily prices stored.';

  @override
  String get assets_history_noPrice => 'No price yet';

  @override
  String get assets_history_now => 'Now';

  @override
  String get assets_history_range_1m => '1 month';

  @override
  String get assets_history_range_1w => '1 week';

  @override
  String get assets_history_range_1y => '1 year';

  @override
  String get assets_history_range_3m => '3 months';

  @override
  String get assets_history_range_all => 'All';

  @override
  String get assets_history_range_label => 'Time range';

  @override
  String get assets_history_resolution_daily => 'One point a day';

  @override
  String get assets_history_resolution_four_hourly => 'One point every 4 hours';

  @override
  String get assets_history_resolution_monthly => 'One point a month';

  @override
  String get assets_history_resolution_readings => 'Every price update';

  @override
  String get assets_history_resolution_weekly => 'One point a week';

  @override
  String assets_history_said(String metal, String from, String fromDate, String to, String toDate) {
    return '$metal: $from on $fromDate to $to on $toDate';
  }

  @override
  String get assets_history_total => 'Total';

  @override
  String assets_holdingGrams(String quantity, String purity) {
    return '$quantity g, purity $purity';
  }

  @override
  String assets_holdingOunces(String quantity, String purity) {
    return '$quantity troy oz, purity $purity';
  }

  @override
  String get assets_kind_OTHER => 'Other assets';

  @override
  String get assets_kind_PRECIOUS_METAL => 'Precious metals';

  @override
  String get assets_kind_PROPERTY => 'Homes and property';

  @override
  String get assets_kind_VEHICLE => 'Vehicles';

  @override
  String get assets_lede =>
      'What you own that isn\'t in an account: a home, a car, gold and silver. Linked to the loan it secures, an asset shows your equity.';

  @override
  String get assets_metal_GOLD => 'Gold';

  @override
  String get assets_metal_PALLADIUM => 'Palladium';

  @override
  String get assets_metal_PLATINUM => 'Platinum';

  @override
  String get assets_metal_SILVER => 'Silver';

  @override
  String get assets_noPriceYet =>
      'No spot price yet. It appears within a few minutes of live prices being turned on.';

  @override
  String get assets_noValue => 'No value yet';

  @override
  String get assets_noValueShort => 'No value yet';

  @override
  String assets_notInTotal(String currency) {
    return 'In $currency: shown here, not added to your net worth.';
  }

  @override
  String get assets_notSpendable =>
      'Assets count towards net worth. They are never part of what\'s left to spend.';

  @override
  String assets_saved(String name) {
    return '$name saved.';
  }

  @override
  String get assets_seeNetWorth => 'Net worth';

  @override
  String assets_spotAgo(String price, String age) {
    return 'Spot $price/oz, $age ago';
  }

  @override
  String assets_spotOn(String price, String date) {
    return 'Spot $price/oz on $date';
  }

  @override
  String get assets_title => 'Assets';

  @override
  String get assets_unit_GRAM => 'grams';

  @override
  String get assets_unit_TROY_OUNCE => 'troy oz';

  @override
  String assets_updated(String month) {
    return 'Updated $month';
  }

  @override
  String get assets_valuation_LIVE_PRICE => 'The live spot price';

  @override
  String get assets_valuation_MANUAL => 'A value I type';

  @override
  String get bills_actualAmount => 'Amount paid';

  @override
  String get bills_actualAmountHint =>
      'What really left the account. The budgeted figure is filled in for you.';

  @override
  String get bills_actualAmountHintBlank => 'What really left the account.';

  @override
  String get bills_add => 'Add a bill';

  @override
  String get bills_addFirst => 'Add your first bill';

  @override
  String get bills_addTitle => 'Add a bill';

  @override
  String get bills_amountVaries => 'The amount varies';

  @override
  String get bills_amountVariesHint =>
      'For a bill that is never quite the same twice, like electricity.';

  @override
  String get bills_anchorDate => 'Counting from';

  @override
  String get bills_anchorDateHint =>
      'A date it was due. “Every other week” needs one, or it names two different sets of days.';

  @override
  String bills_beforeStart(String date) {
    return 'Recorded before it starts on $date · kept';
  }

  @override
  String get bills_billPaidFromHint =>
      'The account or card you usually pay it from. Mark paid uses it, and you can change it for one payment.';

  @override
  String get bills_billsCountEitherWay =>
      'Bills count here whether or not you have paid them. Money that has already gone is not money you still have, so ticking one off does not change this figure.';

  @override
  String get bills_byAccount_all => 'Every account';

  @override
  String get bills_byAccount_label => 'Show bills paid from';

  @override
  String bills_byAccount_summary(String account, String bills, String amount) {
    return 'On $account: $bills · $amount this month';
  }

  @override
  String get bills_category => 'Category';

  @override
  String get bills_choose => 'Choose…';

  @override
  String get bills_committed => 'Committed this month';

  @override
  String get bills_committed_addEnvelope => 'Add one';

  @override
  String get bills_committed_bills => 'Bills';

  @override
  String get bills_committed_debtPayments => 'Debt payments';

  @override
  String get bills_committed_envelopes => 'Envelopes';

  @override
  String bills_committed_envelopesFor(String month) {
    return 'Open envelopes for $month';
  }

  @override
  String get bills_committed_goals => 'Goals';

  @override
  String bills_committed_leftIs(String income, String committed) {
    return '$income income − $committed committed';
  }

  @override
  String bills_committed_noEnvelopes(String month) {
    return 'No envelopes for $month.';
  }

  @override
  String get bills_committed_none => 'Nothing here this month.';

  @override
  String get bills_committed_notCounted => 'Not counted this month:';

  @override
  String bills_committed_paidBy(String debt, String bill) {
    return '$debt · paid by $bill';
  }

  @override
  String get bills_committed_planExtra => 'Debt plan extra';

  @override
  String bills_committed_plannedExtraFor(String name) {
    return 'Planned extra: $name';
  }

  @override
  String get bills_committed_plannedExtraNotCounted => 'No debt can take it, so it is not counted.';

  @override
  String get bills_committed_plannedExtraPlan => 'Planned extra: let the plan decide';

  @override
  String bills_committed_plannedExtraPlanNow(String name) {
    return 'Planned extra: let the plan decide ($name now)';
  }

  @override
  String get bills_committed_reason_ARCHIVED => 'archived';

  @override
  String get bills_committed_reason_NOTHING_THIS_MONTH => 'nothing planned for this month';

  @override
  String get bills_committed_reason_OTHER_CURRENCY => 'in another currency';

  @override
  String bills_committed_repeatsFrom(String name, String month) {
    return '$name repeats from $month';
  }

  @override
  String get bills_committed_zeroWhy => 'Nothing counts here this month:';

  @override
  String get bills_created => 'Bill added.';

  @override
  String get bills_dayOfMonth => 'Day of the month';

  @override
  String get bills_dayOfMonthHint =>
      'The 29th, 30th and 31st fall on the last day of a shorter month.';

  @override
  String get bills_dayOfWeek => 'Day of the week';

  @override
  String get bills_debt_create => 'Create the debt now';

  @override
  String get bills_debt_createHint =>
      'Its minimum is this bill\'s amount and it\'s paid on this bill\'s dates, so you enter the amount once. Add what you owe and the rate.';

  @override
  String get bills_debt_link => 'Link a debt you already have';

  @override
  String bills_debt_linked(String debt) {
    return 'Pays off $debt.';
  }

  @override
  String get bills_debt_noneToLink =>
      'Every debt is already paid by a bill, or there are none yet.';

  @override
  String get bills_debt_openDebt => 'Change it on the debt';

  @override
  String get bills_debt_paysOff => 'This bill pays off a debt';

  @override
  String get bills_debt_which => 'Which debt';

  @override
  String bills_deleteHeading(String name) {
    return 'Delete $name?';
  }

  @override
  String get bills_deleteMessage =>
      'Everything recorded about this bill goes with it. Your transactions are kept — a bill is a plan, not a payment. This can\'t be undone.';

  @override
  String get bills_deleted => 'Bill deleted.';

  @override
  String get bills_dueDate => 'Date it was due';

  @override
  String get bills_dueDateHint =>
      'An irregular bill has no date of its own, so this is the date the payment is recorded against.';

  @override
  String get bills_editTitle => 'Edit bill';

  @override
  String get bills_emptyBody =>
      'A bill is something that leaves on a date — rent, a phone contract, a season ticket. Set one up and it is listed before it is due, so nothing surprises you.';

  @override
  String get bills_emptyReadOnly => 'Ask an owner or member of your household to set some up.';

  @override
  String get bills_envelopes_allocated => 'Set aside this month';

  @override
  String get bills_envelopes_body =>
      'The other half of the subtraction: what you have set aside for the spending that changes week to week. Envelopes have a screen of their own.';

  @override
  String get bills_envelopes_heading => 'Envelopes';

  @override
  String get bills_envelopes_open => 'Open envelopes';

  @override
  String get bills_expectedAmount => 'Amount';

  @override
  String bills_expectedAmountHint(String currency) {
    return 'What you expect it to be, in $currency.';
  }

  @override
  String get bills_expectedLabel => 'Budgeted';

  @override
  String get bills_firstPayment => 'First payment';

  @override
  String get bills_firstPaymentHint =>
      'The first date it is due. Nothing is due before it, and it repeats every other week from there.';

  @override
  String get bills_forget => 'Forget';

  @override
  String get bills_forgetHeading => 'Forget what was recorded?';

  @override
  String get bills_forgetMessage =>
      'This removes what was recorded for that date, so it reads as planned again. It is not the same as marking it due: that is you saying it is unpaid, and this is saying nothing at all.';

  @override
  String bills_forgetRecordedMessage(String account) {
    return 'This removes what was recorded for that date, so it reads as planned again, and deletes the transaction this payment recorded in $account.';
  }

  @override
  String get bills_forgotten => 'Forgotten. That date reads as planned again.';

  @override
  String get bills_goalsNote =>
      'Goals count what you plan to set aside each month, or what you recorded if that is more. Money already saved before you started tracking a goal is never counted.';

  @override
  String get bills_heading => 'Your bills';

  @override
  String get bills_howOften => 'How often';

  @override
  String get bills_income_account => 'Account it lands in';

  @override
  String get bills_income_add => 'Add an income source';

  @override
  String get bills_income_addFirst => 'Add your first income source';

  @override
  String get bills_income_addTitle => 'Add an income source';

  @override
  String bills_income_addToAccount(String account) {
    return 'Add to $account';
  }

  @override
  String get bills_income_amount => 'Amount each time';

  @override
  String bills_income_amountHint(String currency) {
    return 'What arrives on each date, in $currency. The month\'s total is worked out from the schedule.';
  }

  @override
  String bills_income_arrivals(String count) {
    return '$count arrivals this month';
  }

  @override
  String get bills_income_arrivalsOne => '1 arrival this month';

  @override
  String get bills_income_created => 'Income source added.';

  @override
  String bills_income_deleteHeading(String name) {
    return 'Delete $name?';
  }

  @override
  String get bills_income_deleteMessage =>
      'This income source goes, along with what it contributed to any month\'s figures. Your transactions are kept. This can\'t be undone.';

  @override
  String get bills_income_deleted => 'Income source deleted.';

  @override
  String get bills_income_eachLabel => 'Each time';

  @override
  String get bills_income_editTitle => 'Edit income source';

  @override
  String get bills_income_emptyBody =>
      'An income source is money arriving on a schedule — a salary, a pension, a regular payment from a tenant. Add one and this page can say what is left once the predictable things are accounted for.';

  @override
  String get bills_income_endDate => 'Last day it counts';

  @override
  String get bills_income_endDateHint => 'Usually the date of the last paycheck.';

  @override
  String bills_income_endedOn(String date) {
    return 'Counts until $date';
  }

  @override
  String get bills_income_fromDate => 'From a date';

  @override
  String get bills_income_fromNext => 'From the next paycheck';

  @override
  String get bills_income_fromWhen => 'From when?';

  @override
  String get bills_income_fromWhenHint => 'Paychecks before it keep the pay they had.';

  @override
  String get bills_income_heading => 'Income';

  @override
  String get bills_income_hourlyRate => 'Take-home per hour';

  @override
  String bills_income_hourlyRateHint(String currency) {
    return 'What lands in the account for an hour\'s work, after tax and deductions, in $currency.';
  }

  @override
  String bills_income_hourlyTerms(String rate, String min, String max) {
    return '$rate an hour · $min–$max hours a week';
  }

  @override
  String get bills_income_hours => 'Hours per week';

  @override
  String get bills_income_hoursHint =>
      'The plan counts the fewest hours until a paycheck arrives, then what really arrived.';

  @override
  String bills_income_inAccount(String account) {
    return 'In $account';
  }

  @override
  String get bills_income_maxHours => 'Most';

  @override
  String get bills_income_minHours => 'Fewest';

  @override
  String get bills_income_name => 'Name';

  @override
  String get bills_income_nameHint => 'What you would call it out loud — “Salary”, “Pension”.';

  @override
  String get bills_income_noAccount => 'No account';

  @override
  String get bills_income_payKind => 'How it is paid';

  @override
  String get bills_income_payKind_FIXED => 'A fixed amount';

  @override
  String get bills_income_payKind_HOURLY => 'Hourly';

  @override
  String get bills_income_plannedLabel => 'Planned';

  @override
  String get bills_income_plannedTag => 'Planned';

  @override
  String bills_income_range(String low, String high) {
    return '$low to $high';
  }

  @override
  String get bills_income_receive => 'Received';

  @override
  String bills_income_receiveTitle(String name, String date) {
    return '$name on $date';
  }

  @override
  String get bills_income_receivedAmount => 'Amount that arrived';

  @override
  String bills_income_receivedAmountHint(String currency) {
    return 'Filled in with the plan. Change it to what really landed, in $currency; it replaces the plan for this paycheck.';
  }

  @override
  String get bills_income_receivedDone => 'Paycheck marked received.';

  @override
  String get bills_income_receivedLabel => 'Received';

  @override
  String get bills_income_receivedTag => 'Received';

  @override
  String get bills_income_restored => 'Income source restored.';

  @override
  String bills_income_retireHeading(String name) {
    return 'Retire $name?';
  }

  @override
  String get bills_income_retireMessage =>
      'Choose the last day it counts. Paychecks on or before it still count, so past months keep what came in; later months count nothing. You can restore it at any time.';

  @override
  String get bills_income_retired => 'Income source retired.';

  @override
  String get bills_income_retiredHeading => 'Retired income sources';

  @override
  String get bills_income_schedule => 'When it arrives';

  @override
  String get bills_income_startDate => 'First paid on (optional)';

  @override
  String get bills_income_startDateHint =>
      'No paycheck before this date counts. Leave it empty if it has always been paid.';

  @override
  String bills_income_startsOn(String date) {
    return 'Paid from $date';
  }

  @override
  String get bills_income_total => 'Expected this month';

  @override
  String get bills_income_undo => 'Undo';

  @override
  String get bills_income_undone => 'Paycheck back to the plan.';

  @override
  String get bills_income_updated => 'Income source saved.';

  @override
  String get bills_irregularHint =>
      'An irregular bill has no set date. It is listed here, and you record each payment as it happens.';

  @override
  String get bills_kind_FORTNIGHTLY => 'Every other week';

  @override
  String get bills_kind_IRREGULAR => 'Irregular';

  @override
  String get bills_kind_MONTHLY => 'Every month';

  @override
  String get bills_kind_WEEKLY => 'Every week';

  @override
  String get bills_kind_YEARLY => 'Every year';

  @override
  String get bills_kind_unknown => 'On a schedule';

  @override
  String get bills_lede =>
      'Bills are what you plan to pay. Mark one paid from an account to record the payment.';

  @override
  String get bills_left => 'left to spend';

  @override
  String get bills_leftHeading => 'What\'s left this month';

  @override
  String get bills_markDue => 'Mark as due';

  @override
  String get bills_markPaid => 'Mark paid';

  @override
  String get bills_markedDue => 'Marked as due.';

  @override
  String get bills_markedPaid => 'Marked paid.';

  @override
  String get bills_month => 'Month';

  @override
  String get bills_moreActions => 'Correct this';

  @override
  String get bills_name => 'Name';

  @override
  String get bills_nameHint => 'What you would call it out loud — “Rent”, “Phone”.';

  @override
  String get bills_nextMonth => 'Next month';

  @override
  String get bills_noCategory => 'No category';

  @override
  String get bills_noneIrregular =>
      'No set date, so nothing is due in particular. Record a payment when one happens.';

  @override
  String get bills_noneThisMonth => 'Nothing due this month.';

  @override
  String get bills_notCounted => 'not counted this month';

  @override
  String get bills_otherAmount => 'Paid a different amount…';

  @override
  String get bills_outstandingLabel => 'Still to pay';

  @override
  String get bills_overdue => 'Overdue';

  @override
  String get bills_overdueLabel => 'Overdue';

  @override
  String get bills_owed_asOfToday =>
      'These two totals and the count are as they stand today, not as they stood in the month shown — a balance as at a past month would need a day-by-day ledger Budget Owl does not keep.';

  @override
  String get bills_owed_body =>
      'What you owe in all. This is a balance, not a monthly commitment, so it is not taken off what is left — doing that would tell a household owing a year\'s wages that it has nothing to spend this month.';

  @override
  String bills_owed_count(String count) {
    return 'Across $count debts';
  }

  @override
  String get bills_owed_countOne => 'On one debt';

  @override
  String get bills_owed_heading => 'Owed';

  @override
  String get bills_owed_minimums => 'Minimums a month';

  @override
  String bills_owed_mixedCurrency(String currency) {
    return 'The count covers debts in every currency; the two totals are $currency only. They do not describe the same set of debts, because adding currencies together would need a rate this instance may not have.';
  }

  @override
  String get bills_owed_none => 'No debts recorded, so nothing here comes off what is left.';

  @override
  String bills_owed_notInBills(String amount) {
    return '$amount of those minimums is not already a bill row this month, and that is the part taken off what is left. The rest is already counted in your bills.';
  }

  @override
  String get bills_owed_open => 'Open the debt plan';

  @override
  String get bills_owed_total => 'Owed in all';

  @override
  String bills_paidByCardPayment(String date) {
    return 'Paid by a card payment · $date';
  }

  @override
  String get bills_paidDate => 'Date paid';

  @override
  String bills_paidFold(String count, String amount) {
    return 'Paid ($count) · $amount';
  }

  @override
  String get bills_paidFrom => 'Paid from';

  @override
  String bills_paidFromArchived(String account) {
    return '$account (archived)';
  }

  @override
  String bills_paidFromArchivedAsk(String account) {
    return '$account is archived. Choose the account you paid it from this time.';
  }

  @override
  String bills_paidFromArchivedLine(String account) {
    return 'Paid from $account · archived';
  }

  @override
  String bills_paidFromFixed(String account) {
    return 'Paid from $account, by the charge it was matched to.';
  }

  @override
  String get bills_paidFromHint => 'Records the payment in that account too.';

  @override
  String get bills_paidFromNone => 'Not set';

  @override
  String get bills_paidLabel => 'Paid';

  @override
  String get bills_paidOnLabel => 'Paid on';

  @override
  String bills_paidTitle(String name) {
    return 'What did you pay for $name?';
  }

  @override
  String bills_payAt(String host) {
    return 'Pay at $host ↗';
  }

  @override
  String get bills_payAtNewTab => '(opens in a new tab)';

  @override
  String get bills_payUrl => 'Where to pay (optional)';

  @override
  String get bills_payUrlHint =>
      'The web address you pay it at, starting https://. Budget Owl only links to it; it never visits it.';

  @override
  String get bills_payUrlInvalid => 'Use an address that starts with https://';

  @override
  String get bills_periodLabel => 'Choose a month';

  @override
  String get bills_previousMonth => 'Previous month';

  @override
  String get bills_recordIt => 'Record it';

  @override
  String get bills_recordPayment => 'Record a payment';

  @override
  String bills_recordTitle(String name) {
    return 'Record a payment for $name';
  }

  @override
  String get bills_restore => 'Restore';

  @override
  String get bills_restored => 'Bill restored.';

  @override
  String get bills_retire => 'Retire';

  @override
  String bills_retireHeading(String name) {
    return 'Retire $name?';
  }

  @override
  String get bills_retireMessage =>
      'It stops being listed in new months and keeps every payment you have already recorded. You can restore it at any time.';

  @override
  String get bills_retired => 'Bill retired.';

  @override
  String get bills_retiredHeading => 'Retired bills';

  @override
  String get bills_retiredNote =>
      'These are not listed in new months, and everything recorded against them is kept.';

  @override
  String bills_said_FORTNIGHTLY(String weekday, String from) {
    return 'Every other $weekday, counting from $from';
  }

  @override
  String get bills_said_IRREGULAR => 'Irregular — no set date';

  @override
  String bills_said_MONTHLY(String day) {
    return 'Every month on day $day';
  }

  @override
  String bills_said_WEEKLY(String weekday) {
    return 'Every $weekday';
  }

  @override
  String bills_said_YEARLY(String date) {
    return 'Every year on $date';
  }

  @override
  String get bills_schedule => 'When it is due';

  @override
  String get bills_short => 'short this month';

  @override
  String get bills_shortNote =>
      'Your income this month does not cover the bills and what you have set aside. Nothing is wrong with the figures — they are telling you something.';

  @override
  String get bills_skip => 'Skip';

  @override
  String get bills_skipped => 'Skipped for this month.';

  @override
  String get bills_source_AUTO_MATCHED => 'Matched automatically';

  @override
  String get bills_source_MANUAL => 'You recorded this';

  @override
  String get bills_source_unknown => 'Recorded';

  @override
  String get bills_startsOn => 'Starts on (optional)';

  @override
  String get bills_startsOnHint =>
      'Nothing is due before this date. Leave it empty for a bill you already pay.';

  @override
  String bills_startsOnLine(String date) {
    return 'Starts $date';
  }

  @override
  String get bills_status_DUE => 'Due';

  @override
  String get bills_status_PAID => 'Paid';

  @override
  String get bills_status_SKIPPED => 'Skipped';

  @override
  String get bills_status_unknown => 'Recorded';

  @override
  String bills_stillToPayOf(String outstanding, String total) {
    return '$outstanding of $total still to pay';
  }

  @override
  String get bills_surprising => 'Not what was budgeted';

  @override
  String get bills_termBills => 'Bills this month';

  @override
  String get bills_termDebtMinimums => 'Debt minimums';

  @override
  String get bills_termEnvelopes => 'Set aside in envelopes';

  @override
  String get bills_termGoals => 'Goals';

  @override
  String get bills_termIncome => 'Income expected';

  @override
  String get bills_title => 'Budget';

  @override
  String get bills_tolerance => 'Give or take';

  @override
  String bills_toleranceHint(String currency) {
    return 'How far from the expected amount is unremarkable, in $currency. A payment further out than that is flagged.';
  }

  @override
  String get bills_totalLabel => 'Bills this month';

  @override
  String get bills_truth_AUTO => 'From your history';

  @override
  String get bills_truth_MANUAL_ESTIMATE => 'Your estimate';

  @override
  String get bills_truth_unknown => 'Estimate';

  @override
  String get bills_updated => 'Bill saved.';

  @override
  String get bills_variesBy => 'Varies by up to';

  @override
  String get card_addToPlan => 'Add to debt plan';

  @override
  String card_addToPlanBody(String owed) {
    return 'The plan will count what this card owes, $owed today, and follow its spending and payments from here.';
  }

  @override
  String card_addToPlanTitle(String name) {
    return 'Add $name to your debt plan';
  }

  @override
  String get card_addedToPlan => 'Added to your debt plan.';

  @override
  String get card_allTransactions => 'See all this card\'s transactions';

  @override
  String card_aprValue(String apr) {
    return '$apr%';
  }

  @override
  String get card_back => 'Back to accounts';

  @override
  String get card_billsHeading => 'Bills paid with this card';

  @override
  String get card_billsLink => 'Open Budget';

  @override
  String card_billsTotal(String amount) {
    return '$amount this month. Each one becomes an unpaid purchase here when you mark it paid.';
  }

  @override
  String get card_chargeAmount => 'Amount';

  @override
  String get card_chargeAmountHint =>
      'As your statement shows it. It\'s recorded as spending on the card, under Interest & fees.';

  @override
  String get card_chargeAnnualFee => 'Annual fee';

  @override
  String get card_chargeDate => 'Date charged';

  @override
  String get card_chargeInterest => 'Interest';

  @override
  String get card_chargeSave => 'Log it';

  @override
  String get card_chooseAccount => 'Choose an account';

  @override
  String card_dayOfMonth(String day) {
    return 'Day $day of the month';
  }

  @override
  String get card_due => 'Payment due';

  @override
  String card_feeLogged(String amount) {
    return 'Annual fee of $amount logged.';
  }

  @override
  String card_feeTitle(String name) {
    return 'Log the annual fee on $name';
  }

  @override
  String get card_figures => 'What this card owes';

  @override
  String get card_inPlan => 'In your debt plan';

  @override
  String card_interestLogged(String amount) {
    return 'Interest of $amount logged.';
  }

  @override
  String card_interestTitle(String name) {
    return 'Log interest on $name';
  }

  @override
  String get card_itemsHeading => 'Unpaid';

  @override
  String card_itemsTruncated(String count) {
    return 'Showing the oldest 200 of $count.';
  }

  @override
  String get card_lede =>
      'Spending on a card is unpaid until a payment covers it. Pay from an account to record the payment and tick off what it paid.';

  @override
  String get card_logFee => 'Log annual fee';

  @override
  String get card_logInterest => 'Log interest';

  @override
  String get card_lumpSum => 'Part of a lump sum';

  @override
  String get card_minimum => 'Minimum payment';

  @override
  String get card_minimumPayment => 'Minimum payment';

  @override
  String get card_minimumPaymentHint => 'The monthly minimum on your statement.';

  @override
  String card_nextDue(String date) {
    return 'Next due $date';
  }

  @override
  String get card_noLimit =>
      'Add a credit limit with Edit on the accounts page to see how much of it you\'re using.';

  @override
  String get card_noPayee => 'No payee';

  @override
  String get card_noPayments => 'No payments into this card yet.';

  @override
  String get card_nothingUnpaid =>
      'Nothing unpaid. Spending you record on this card shows here until a payment covers it.';

  @override
  String card_ofLimit(String percent, String limit) {
    return '$percent of your $limit limit';
  }

  @override
  String get card_owes => 'Owes';

  @override
  String get card_paid => 'Paid';

  @override
  String card_paidChip(String account, String date) {
    return 'Paid · $account · $date';
  }

  @override
  String card_paidItems(String count) {
    return 'paid $count items';
  }

  @override
  String get card_paidLastMonth => 'Paid last month';

  @override
  String card_paidNotice(String amount) {
    return 'Payment of $amount recorded.';
  }

  @override
  String get card_paidOneItem => 'paid 1 item';

  @override
  String get card_paidThisMonth => 'Paid this month';

  @override
  String card_partPaid(String amount) {
    return 'of $amount';
  }

  @override
  String get card_payAmount => 'Amount';

  @override
  String card_payAmountHint(String owed) {
    return 'The card owes $owed. The oldest items the amount covers are ticked for you.';
  }

  @override
  String get card_payDate => 'Date';

  @override
  String get card_payFrom => 'Pay from';

  @override
  String get card_payFromAction => 'Pay from…';

  @override
  String get card_payFromHint =>
      'The money leaves this account and arrives on the card, as one transfer.';

  @override
  String get card_payItems => 'What this pays';

  @override
  String get card_payOverTicked =>
      'The ticked items come to more than the amount. Raise the amount or untick one.';

  @override
  String get card_paySave => 'Record payment';

  @override
  String card_payTicked(String ticked) {
    return 'Ticked: $ticked. Anything left over goes to the oldest unticked item.';
  }

  @override
  String card_payTitle(String name) {
    return 'Pay $name';
  }

  @override
  String get card_payWholeBalance => 'Pay the whole balance';

  @override
  String card_paymentFrom(String account) {
    return 'From $account';
  }

  @override
  String get card_paymentsHeading => 'Recent payments';

  @override
  String get card_rules_empty =>
      'No import rules yet. One is saved when you choose this card for a payment in an import.';

  @override
  String get card_rules_heading => 'Import rules';

  @override
  String get card_rules_intro =>
      'When an import sees this text, it suggests this card. You still confirm each one.';

  @override
  String get card_rules_remove => 'Remove';

  @override
  String get card_rules_removed => 'Rule removed.';

  @override
  String card_rules_saved(String date) {
    return 'Saved $date';
  }

  @override
  String get card_statement => 'Statement';

  @override
  String card_statementOn(String day) {
    return 'Statement on day $day';
  }

  @override
  String get card_undo => 'Undo';

  @override
  String card_undoBody(String amount, String date) {
    return 'The $amount payment on $date is deleted from both accounts, and the items it paid are unpaid again.';
  }

  @override
  String get card_undoConfirm => 'Undo payment';

  @override
  String get card_undoTitle => 'Undo this payment?';

  @override
  String card_undone(String amount) {
    return 'The $amount payment is undone. Its items are unpaid again.';
  }

  @override
  String get card_unpaid => 'Unpaid items';

  @override
  String card_unpaidDays(String days) {
    return 'Unpaid $days days';
  }

  @override
  String card_unpaidMany(String count) {
    return '$count items';
  }

  @override
  String get card_unpaidOne => '1 item';

  @override
  String get card_unpaidOneDay => 'Unpaid 1 day';

  @override
  String get card_unpaidToday => 'Unpaid since today';

  @override
  String get cardPay_action => 'Pay a card';

  @override
  String get cardPay_addAnother => 'Add another card';

  @override
  String get cardPay_amount => 'Amount';

  @override
  String get cardPay_balance => 'Balance';

  @override
  String cardPay_billPaid(String bill) {
    return '$bill bill marked paid.';
  }

  @override
  String get cardPay_card => 'Card';

  @override
  String cardPay_cardN(String number) {
    return 'Card $number';
  }

  @override
  String get cardPay_counted => 'Counted in your debt plan.';

  @override
  String get cardPay_debtNotUpdated_conflict =>
      'Your debt plan wasn\'t updated: that debt has as many payments as it can hold.';

  @override
  String get cardPay_debtNotUpdated_currency_mismatch =>
      'Your debt plan wasn\'t updated: the debt is in a different currency from the card.';

  @override
  String get cardPay_debtNotUpdated_invalid_date =>
      'Your debt plan wasn\'t updated: that date isn\'t one it can take.';

  @override
  String get cardPay_debtNotUpdated_unknown => 'Your debt plan wasn\'t updated.';

  @override
  String cardPay_forCard(String card, String what) {
    return '$card: $what';
  }

  @override
  String get cardPay_from => 'Paid from';

  @override
  String get cardPay_fromHint =>
      'The money leaves this account and arrives on each card, as one transfer a card. It isn\'t spending.';

  @override
  String get cardPay_minimum => 'Minimum';

  @override
  String get cardPay_other => 'Other amount';

  @override
  String get cardPay_otherAmount => 'Amount to pay';

  @override
  String cardPay_owes(String owed) {
    return 'Owes $owed';
  }

  @override
  String get cardPay_owesNothing => 'Nothing owed right now.';

  @override
  String cardPay_paidMany(String count, String total) {
    return 'Paid $count cards, $total in all.';
  }

  @override
  String cardPay_paidOne(String card, String amount) {
    return 'Paid $card $amount.';
  }

  @override
  String get cardPay_remove => 'Remove';

  @override
  String get cardPay_save => 'Record payment';

  @override
  String get cardPay_title => 'Pay a card';

  @override
  String cardPay_total(String total) {
    return 'Total: $total';
  }

  @override
  String get cardPay_totalPending => 'Enter an amount for every card to see the total.';

  @override
  String get categories_add => 'Add a category';

  @override
  String get categories_addChild => 'Add a sub-category';

  @override
  String get categories_addFirst => 'Add your first category';

  @override
  String get categories_addTitle => 'Add a category';

  @override
  String get categories_archive => 'Archive';

  @override
  String categories_archiveHeading(String name) {
    return 'Archive $name?';
  }

  @override
  String get categories_archiveMessage =>
      'It stops appearing when you record a transaction, and your past transactions still show it. You can restore it at any time.';

  @override
  String get categories_archived => 'Category archived.';

  @override
  String get categories_archivedHeading => 'Archived categories';

  @override
  String get categories_archivedNote =>
      'These don\'t appear when you record a transaction, but your past transactions still show them.';

  @override
  String categories_childLabel(String parent, String name) {
    return '$parent → $name';
  }

  @override
  String get categories_created => 'Category added.';

  @override
  String get categories_delete => 'Delete';

  @override
  String categories_deleteHeading(String name) {
    return 'Delete $name?';
  }

  @override
  String get categories_deleteMessage =>
      'Your transactions are kept — they\'ll just need a category again. This can\'t be undone.';

  @override
  String categories_deleteMessageWithChildren(String count) {
    return 'Its $count sub-categories are deleted too. Your transactions are kept — they\'ll just need a category again. This can\'t be undone.';
  }

  @override
  String get categories_deleted => 'Category deleted.';

  @override
  String get categories_editTitle => 'Edit category';

  @override
  String get categories_emptyBody =>
      'Categories let you see where your money goes. You started with a set — if you\'ve deleted them all, add the ones you want.';

  @override
  String get categories_emptyReadOnly => 'Ask an owner or member of your household to add some.';

  @override
  String get categories_hasChildrenHint =>
      'This category has sub-categories, so it can\'t sit under another one.';

  @override
  String get categories_heading => 'Your categories';

  @override
  String categories_hideArchived(String count) {
    return 'Hide $count archived';
  }

  @override
  String get categories_kind => 'Kind';

  @override
  String get categories_kind_EXPENSE => 'Spending';

  @override
  String get categories_kind_INCOME => 'Income';

  @override
  String get categories_kind_unknown => 'Other';

  @override
  String get categories_kindFixedHint =>
      'A category\'s kind can\'t change, because that would reinterpret everything already filed under it.';

  @override
  String get categories_kindFromParentHint =>
      'A sub-category uses the same kind as the category it sits under.';

  @override
  String get categories_lede =>
      'How you group what your money was for. Edit these to match how you actually think about your spending.';

  @override
  String get categories_name => 'Name';

  @override
  String get categories_noParent => 'Nothing — it\'s a top-level category';

  @override
  String get categories_parent => 'Sits under';

  @override
  String get categories_parentHint =>
      'Categories can be two levels deep, like Bills then Utilities.';

  @override
  String categories_showArchived(String count) {
    return 'Show $count archived';
  }

  @override
  String get categories_title => 'Categories';

  @override
  String get categories_unarchive => 'Restore';

  @override
  String get categories_unarchived => 'Category restored.';

  @override
  String get categories_updated => 'Category saved.';

  @override
  String checkIn_account(String name, String lastFour) {
    return '$name •$lastFour';
  }

  @override
  String checkIn_accountNoDigits(String name) {
    return '$name';
  }

  @override
  String get checkIn_answerConflict =>
      'Someone else answered this first. Their answer is shown below.';

  @override
  String checkIn_answeredBy(String name) {
    return 'Answered by $name';
  }

  @override
  String get checkIn_back => 'Back';

  @override
  String get checkIn_backToCurrent => 'Back to this week';

  @override
  String get checkIn_bills_amount => 'Amount';

  @override
  String get checkIn_bills_bill => 'Bill';

  @override
  String checkIn_bills_cardMinimum(String minimum) {
    return 'The minimum is $minimum.';
  }

  @override
  String checkIn_bills_cardOwes(String owed, String date) {
    return 'It owes $owed, due $date.';
  }

  @override
  String get checkIn_bills_date => 'Date';

  @override
  String checkIn_bills_didYouPay(String name) {
    return 'Did you pay $name?';
  }

  @override
  String checkIn_bills_due(String date) {
    return 'Due $date';
  }

  @override
  String get checkIn_bills_heading => 'Bills this month';

  @override
  String get checkIn_bills_mapHeading => 'One to map';

  @override
  String get checkIn_bills_notYet => 'Not yet';

  @override
  String get checkIn_bills_overdue => 'Overdue';

  @override
  String get checkIn_bills_paid => 'Paid';

  @override
  String get checkIn_bills_payItNow => 'Pay it now';

  @override
  String get checkIn_bills_skipped => 'Skipped';

  @override
  String get checkIn_bills_status => 'Status';

  @override
  String get checkIn_bills_stillToPay => 'Still to leave this month';

  @override
  String get checkIn_categorize_always => 'Always file this payee here';

  @override
  String get checkIn_categorize_category => 'Category';

  @override
  String checkIn_categorize_categoryPath(String parent, String name) {
    return '$parent → $name';
  }

  @override
  String get checkIn_categorize_choose => 'Choose a category';

  @override
  String checkIn_categorize_heading(String count) {
    return '$count charges need a category';
  }

  @override
  String get checkIn_categorize_headingOne => '1 charge needs a category';

  @override
  String get checkIn_categorize_headingPlaced => 'Placed by your rules';

  @override
  String checkIn_categorize_more(String count) {
    return 'And $count more in the ledger.';
  }

  @override
  String get checkIn_categorize_moreLink => 'See them all';

  @override
  String checkIn_categorize_placed(String placed, String total) {
    return '$placed of $total placed';
  }

  @override
  String checkIn_categorize_replacesRule(String category) {
    return 'Replaces your rule filing it under $category.';
  }

  @override
  String get checkIn_charge_attach => 'Attach';

  @override
  String get checkIn_charge_attachChosen => 'Attach to this bill';

  @override
  String checkIn_charge_attachedTo(String bill, String date) {
    return 'Attached to $bill, due $date';
  }

  @override
  String get checkIn_charge_differentBill => 'Different bill';

  @override
  String get checkIn_charge_mapIt => 'Yes, map it';

  @override
  String checkIn_charge_matched(String bill) {
    return 'Matched to $bill by your mapping.';
  }

  @override
  String get checkIn_charge_notABill => 'Not a bill';

  @override
  String get checkIn_charge_notABillChosen => 'Not a bill';

  @override
  String checkIn_charge_outside(String amount, String bill, String expected) {
    return 'Charged $amount. Your $bill bill is $expected. Attach it?';
  }

  @override
  String get checkIn_charge_pickBill => 'Choose a bill';

  @override
  String checkIn_charge_recurring(String amount, String account, String bill) {
    return 'A repeating $amount has hit $account three months running. Map it to your $bill bill?';
  }

  @override
  String checkIn_charge_recurringPick(String amount, String account) {
    return 'A repeating $amount has hit $account three months running. Which bill is it?';
  }

  @override
  String get checkIn_charge_remember => 'Remember: this payee in this account pays this bill';

  @override
  String get checkIn_charge_whichBill => 'Which bill';

  @override
  String get checkIn_charge_whichDate => 'Which due date';

  @override
  String checkIn_chipDone(String number) {
    return '$number · done';
  }

  @override
  String checkIn_chipName(String number, String name) {
    return '$number · $name';
  }

  @override
  String checkIn_choice_debt(String debt) {
    return 'Pay down $debt';
  }

  @override
  String checkIn_choice_debtCarriesInterest(String debt, String interest) {
    return 'It would be $debt\'s first payment this month, so it carries this month\'s interest of $interest. Your regular payment later this month then comes off the balance in full.';
  }

  @override
  String checkIn_choice_debtMoves(String debt, String from, String to) {
    return 'Moves $debt from $from to $to.';
  }

  @override
  String checkIn_choice_debtNeverMoves(String amount, String debt) {
    return 'Records a $amount payment to $debt today. Make the payment at your bank — Budget Owl never moves money.';
  }

  @override
  String checkIn_choice_debtNoDate(String debt) {
    return '$debt has no payoff month to move yet.';
  }

  @override
  String checkIn_choice_debtSameMonth(String debt) {
    return 'Doesn\'t move $debt\'s payoff month.';
  }

  @override
  String checkIn_choice_goal(String goal) {
    return 'Put it towards $goal';
  }

  @override
  String checkIn_choice_goalMoves(String goal, String from, String to, String target) {
    return '$goal · $from → $to of $target';
  }

  @override
  String checkIn_choice_goalMovesPhone(String goal, String from, String to, String target) {
    return '$goal · $from › $to of $target';
  }

  @override
  String checkIn_choice_goalNeverMoves(String amount, String goal) {
    return 'Records $amount set aside for $goal today. Move the money yourself — Budget Owl never moves money.';
  }

  @override
  String checkIn_choice_rollOver(String amount) {
    return 'Weekly target becomes $amount.';
  }

  @override
  String get checkIn_choice_rollOverLabel => 'Roll it into next week';

  @override
  String get checkIn_choiceName_ATTACH => 'Attach';

  @override
  String get checkIn_choiceName_CATEGORY => 'A category';

  @override
  String get checkIn_choiceName_DEBT => 'A debt';

  @override
  String get checkIn_choiceName_GOAL => 'A goal';

  @override
  String get checkIn_choiceName_LEAVE => 'Left as it is';

  @override
  String get checkIn_choiceName_MARK_PAID => 'Mark paid';

  @override
  String get checkIn_choiceName_NOT_A_BILL => 'Not a bill';

  @override
  String get checkIn_choiceName_PREPAID => 'Prepaid';

  @override
  String get checkIn_choiceName_ROLL_OVER => 'Next week';

  @override
  String get checkIn_choiceName_SKIP => 'Skip this month';

  @override
  String checkIn_chosen(String choice) {
    return 'Chosen: $choice';
  }

  @override
  String get checkIn_clear => 'Clear answer';

  @override
  String get checkIn_completed => 'Check-in done';

  @override
  String checkIn_completedBy(String name, String date) {
    return 'Finished by $name on $date';
  }

  @override
  String get checkIn_completedLede =>
      'Here\'s what it recorded. Each record lives where it always does, and is corrected there.';

  @override
  String get checkIn_discard => 'Discard this draft';

  @override
  String get checkIn_discardMessage =>
      'Every answer in it is deleted. Nothing else changes, because nothing was recorded yet.';

  @override
  String get checkIn_discardTitle => 'Discard this check-in?';

  @override
  String get checkIn_discarded => 'The draft was discarded.';

  @override
  String checkIn_draftOpen(String week) {
    return 'There\'s an unfinished check-in for $week. Finish it or discard it before starting this one.';
  }

  @override
  String get checkIn_draftOpenDiscard => 'Discard it';

  @override
  String get checkIn_draftOpenOpen => 'Open it';

  @override
  String checkIn_eyebrow(String week, String range) {
    return 'Sunday check-in · week $week · $range';
  }

  @override
  String checkIn_eyebrowShort(String week) {
    return 'Sunday check-in · week $week';
  }

  @override
  String get checkIn_finish => 'Finish check-in';

  @override
  String get checkIn_finishMobile => 'Done for the week';

  @override
  String get checkIn_finishing => 'Finishing…';

  @override
  String get checkIn_income_heading => 'Paycheck received';

  @override
  String get checkIn_income_headingNotYet => 'Paycheck not marked received yet';

  @override
  String checkIn_income_hint(String amount, String date, String account) {
    return 'A deposit of $amount on $date in $account looks like it.';
  }

  @override
  String checkIn_income_landed(String name, String date, String amount) {
    return '$name · $date · $amount';
  }

  @override
  String get checkIn_income_markReceived => 'Mark received';

  @override
  String get checkIn_income_markReceivedNote =>
      'Marking a paycheck received counts it straight away, as it does on Budget. It isn\'t part of this check-in\'s answers.';

  @override
  String checkIn_income_notYet(String name, String date, String amount) {
    return '$name · due $date · $amount planned';
  }

  @override
  String get checkIn_keptAsYouGo =>
      'Your answers are kept as you go, on any device. Nothing changes in your budget until you finish.';

  @override
  String get checkIn_leaveIt => 'Leave it';

  @override
  String get checkIn_mapping_exact => 'exact match';

  @override
  String get checkIn_mapping_label => 'Mapped';

  @override
  String get checkIn_mapping_removed =>
      'The mapping was removed. The next check-in will ask about that charge again.';

  @override
  String get checkIn_mapping_unmap => 'Unmap';

  @override
  String checkIn_mapping_varies(String amount) {
    return 'amount varies ±$amount';
  }

  @override
  String checkIn_next_dueNextWeek(String bills) {
    return 'That\'s after $bills, which it already counts.';
  }

  @override
  String checkIn_next_dueOn(String bill, String date) {
    return '$bill on $date';
  }

  @override
  String get checkIn_next_headingFirst => 'Your first weekly figure';

  @override
  String get checkIn_next_headingOnTarget => 'Right on target';

  @override
  String checkIn_next_headingOver(String amount) {
    return 'You went $amount over';
  }

  @override
  String checkIn_next_headingUnder(String amount) {
    return 'You came in $amount under';
  }

  @override
  String get checkIn_next_negative =>
      'That\'s below zero: this month\'s plan has already spent more than it has.';

  @override
  String get checkIn_next_noTarget =>
      'This is your first check-in, so there was no target to measure this week against.';

  @override
  String checkIn_next_perDay(String amount) {
    return '≈ $amount/day';
  }

  @override
  String checkIn_next_perDayPhone(String amount) {
    return 'About $amount a day';
  }

  @override
  String get checkIn_next_short =>
      'The month is already short, even though this week came in under, so the only place for it is next week.';

  @override
  String checkIn_next_streak(String count) {
    return '$count weeks under target in a row.';
  }

  @override
  String checkIn_next_streakMoved(String count, String from, String to) {
    return '$count weeks under target in a row — that\'s what moved the debt-free date from $from to $to.';
  }

  @override
  String checkIn_next_target(String target, String spent) {
    return 'This week\'s target was $target, and $spent of unplanned spending went out.';
  }

  @override
  String get checkIn_next_where => 'Where should it go?';

  @override
  String get checkIn_next_youCanSpend => 'Next week you can spend';

  @override
  String get checkIn_nextStep_BILLS => 'Next: bills';

  @override
  String get checkIn_nextStep_CATEGORIZE => 'Next: categorize';

  @override
  String get checkIn_nextStep_NEXT_WEEK => 'Next: next week';

  @override
  String get checkIn_nextStep_WHATS_NEW => 'Next: what\'s new';

  @override
  String get checkIn_notStarted => 'Not started yet';

  @override
  String get checkIn_notStartedBody =>
      'This is how the week looks so far. Start the check-in to answer it.';

  @override
  String get checkIn_notStartedReadOnly =>
      'Nobody has started this week\'s check-in yet. You can read it, but only an owner or a member can answer it.';

  @override
  String get checkIn_odd_heading => 'Bigger than usual';

  @override
  String get checkIn_odd_noOffer =>
      'Budget Owl can\'t tell which bill this is, so there\'s nothing to record. It\'s here so you notice it.';

  @override
  String checkIn_odd_prepaid(String multiple, String bill, String skips) {
    return '$multiple times the $bill bill at once? Treat it as prepaid and skip the next $skips.';
  }

  @override
  String checkIn_odd_prepaidOne(String multiple, String bill) {
    return '$multiple times the $bill bill at once? Treat it as prepaid and skip the next one.';
  }

  @override
  String checkIn_odd_usually(String usual) {
    return 'Usually $usual';
  }

  @override
  String checkIn_odd_usuallyBill(String bill, String usual) {
    return 'Your $bill bill is usually $usual';
  }

  @override
  String get checkIn_odd_yesPrepaid => 'Yes, prepaid';

  @override
  String checkIn_otherCurrencies(String count) {
    return '$count transactions this week are in accounts in another currency. A check-in looks only at your base currency.';
  }

  @override
  String get checkIn_overdue_heading => 'Not marked paid';

  @override
  String get checkIn_overdue_markPaid => 'Mark paid';

  @override
  String checkIn_overdue_reason(String bill, String date, String amount) {
    return '$bill was due $date ($amount) and hasn\'t been marked paid.';
  }

  @override
  String get checkIn_overdue_skip => 'Skip this month';

  @override
  String checkIn_progress(String answered, String shown) {
    return '$answered of $shown answered';
  }

  @override
  String checkIn_progressBar(String current, String total) {
    return 'Step $current of $total';
  }

  @override
  String get checkIn_prompt_continue => 'Continue';

  @override
  String get checkIn_prompt_due => 'Due Sunday.';

  @override
  String get checkIn_prompt_label => 'Weekly check-in';

  @override
  String get checkIn_prompt_open => 'Open';

  @override
  String get checkIn_prompt_quiet => 'A few minutes to see where the week went.';

  @override
  String get checkIn_prompt_start => 'Start now';

  @override
  String checkIn_prompt_waiting(String count) {
    return '$count charges waiting on a category.';
  }

  @override
  String get checkIn_prompt_waitingOne => '1 charge waiting on a category.';

  @override
  String checkIn_range(String from, String to) {
    return '$from – $to';
  }

  @override
  String get checkIn_readOnly =>
      'You can read this check-in. Only an owner or a member can answer it.';

  @override
  String checkIn_recordAgainst(String debt) {
    return 'Also record this against $debt';
  }

  @override
  String get checkIn_rules_archived => 'Archived: suggests nothing until you restore the category.';

  @override
  String checkIn_rules_files(String category) {
    return 'files under $category';
  }

  @override
  String get checkIn_rules_hide => 'Hide payee rules';

  @override
  String checkIn_rules_more(String count) {
    return '$count more rules are not shown here.';
  }

  @override
  String get checkIn_rules_payeeBody =>
      'A weekly check-in remembers a payee when you tick \"Always file this payee here\". A rule only suggests: the next check-in arrives with that row already answered, and you can change it.';

  @override
  String get checkIn_rules_payeeEmpty => 'No payee rules yet.';

  @override
  String get checkIn_rules_payeeHeading => 'Payee rules';

  @override
  String get checkIn_rules_remove => 'Remove';

  @override
  String get checkIn_rules_removed => 'The rule was removed.';

  @override
  String checkIn_rules_show(String count) {
    return 'Show payee rules ($count)';
  }

  @override
  String get checkIn_saving => 'Saving…';

  @override
  String checkIn_spent(String amount) {
    return 'Spent $amount this week';
  }

  @override
  String checkIn_spentSoFar(String amount) {
    return 'Spent $amount so far this week';
  }

  @override
  String get checkIn_stale_already_recorded => 'This was recorded on Budget in the meantime.';

  @override
  String get checkIn_stale_basis_changed =>
      'The week changed while you were answering: new rows, a rule, a bill or a goal. Look it over and finish again.';

  @override
  String get checkIn_stale_bill_inactive => 'That bill has been retired.';

  @override
  String get checkIn_stale_debt_paid_off => 'That debt is paid off.';

  @override
  String get checkIn_stale_goal_archived => 'That goal has been archived.';

  @override
  String get checkIn_stale_limit_reached => 'That goal or debt has as many records as it can hold.';

  @override
  String get checkIn_stale_subject_changed =>
      'This changed in the ledger after you answered. Check it and answer again.';

  @override
  String get checkIn_stale_subject_gone => 'This is no longer part of the week.';

  @override
  String get checkIn_stale_surplus_changed => 'This week\'s surplus changed. Choose again.';

  @override
  String get checkIn_stale_target_archived =>
      'The category you chose has been archived. Choose another.';

  @override
  String get checkIn_stale_transaction_attached_elsewhere =>
      'This charge is now attached to something else.';

  @override
  String get checkIn_stale_unknown => 'This needs another look.';

  @override
  String get checkIn_staleIntro =>
      'Something changed while you were answering, so nothing was recorded. The marked items need another look.';

  @override
  String get checkIn_start => 'Start check-in';

  @override
  String checkIn_startedBy(String name) {
    return 'Started by $name';
  }

  @override
  String get checkIn_status_allHandled => 'All handled';

  @override
  String get checkIn_status_bothHandled => 'Both handled';

  @override
  String get checkIn_status_nothingToAnswer => 'Nothing to answer';

  @override
  String checkIn_status_waiting(String count) {
    return '$count waiting on you';
  }

  @override
  String get checkIn_status_waitingOne => '1 waiting on you';

  @override
  String get checkIn_statusChip_COMPLETED => 'Done';

  @override
  String get checkIn_statusChip_DRAFT => 'In progress';

  @override
  String get checkIn_statusChip_NOT_STARTED => 'Not started';

  @override
  String get checkIn_step_BILLS => 'Bills';

  @override
  String get checkIn_step_CATEGORIZE => 'Categorize';

  @override
  String get checkIn_step_NEXT_WEEK => 'Next week';

  @override
  String get checkIn_step_WHATS_NEW => 'What\'s new';

  @override
  String checkIn_stepNumbered(String number, String name) {
    return '$number · $name';
  }

  @override
  String get checkIn_stepsLabel => 'Steps';

  @override
  String checkIn_summary_attached(String bill) {
    return 'Marked $bill paid with its charge.';
  }

  @override
  String checkIn_summary_attachedRemembered(String bill) {
    return 'Marked $bill paid and remembered the mapping.';
  }

  @override
  String checkIn_summary_byRule(String count) {
    return '$count of them by your rules.';
  }

  @override
  String checkIn_summary_debt(String amount, String debt) {
    return 'Recorded a $amount payment to $debt.';
  }

  @override
  String checkIn_summary_filed(String count) {
    return 'Filed $count charges.';
  }

  @override
  String get checkIn_summary_filedOne => 'Filed 1 charge.';

  @override
  String checkIn_summary_goal(String amount, String goal) {
    return 'Recorded $amount to $goal.';
  }

  @override
  String checkIn_summary_markedPaid(String bill) {
    return 'Marked $bill paid.';
  }

  @override
  String checkIn_summary_nextWeek(String amount) {
    return 'Next week: $amount.';
  }

  @override
  String checkIn_summary_prepaid(String bill) {
    return 'Marked $bill prepaid.';
  }

  @override
  String checkIn_summary_remembered(String count) {
    return 'Remembered $count payees.';
  }

  @override
  String get checkIn_summary_rememberedOne => 'Remembered 1 payee.';

  @override
  String checkIn_summary_rolledOver(String amount) {
    return 'Rolled $amount into next week.';
  }

  @override
  String checkIn_summary_skipped(String bill) {
    return 'Skipped $bill this month.';
  }

  @override
  String checkIn_title(String week) {
    return 'Check-in for week $week';
  }

  @override
  String get checkIn_weekInOneLine => 'Week in one line';

  @override
  String get checkIn_whatsNew_forYourInfo => 'For your information';

  @override
  String checkIn_whatsNew_heading(String count) {
    return '$count things to look at';
  }

  @override
  String get checkIn_whatsNew_headingOne => 'One thing to look at';

  @override
  String get checkIn_whatsNew_headingQuiet => 'Nothing odd this week';

  @override
  String get checkIn_whatsNew_needsYou => 'Needs you';

  @override
  String get checkIn_whatsNew_quiet =>
      'Quiet week otherwise. Nothing else looks out of the ordinary.';

  @override
  String get checkIn_yourRule => 'Your rule';

  @override
  String get common_cancel => 'Cancel';

  @override
  String get common_close => 'Close';

  @override
  String get common_delete => 'Delete';

  @override
  String get common_dismiss => 'Dismiss';

  @override
  String get common_done => 'Done';

  @override
  String get common_edit => 'Edit';

  @override
  String get common_followDefault => 'Follow the default';

  @override
  String get common_loading => 'Loading…';

  @override
  String get common_next => 'Next';

  @override
  String get common_previous => 'Previous';

  @override
  String get common_retry => 'Try again';

  @override
  String get common_save => 'Save';

  @override
  String get common_saving => 'Saving…';

  @override
  String get common_you => 'You';

  @override
  String get connect_address => 'Server address';

  @override
  String get connect_addressHint =>
      'It starts with https:// — ask whoever set the server up if you are not sure.';

  @override
  String get connect_changeServer => 'Use a different server';

  @override
  String get connect_checking => 'Checking the server…';

  @override
  String get connect_connectedLede => 'This is a Budget Owl server. What would you like to do?';

  @override
  String connect_connectedTo(String host) {
    return 'Connected to $host';
  }

  @override
  String get connect_continue => 'Connect';

  @override
  String get connect_error_busy => 'The server is busy. Try again in a minute.';

  @override
  String get connect_error_certificateUntrusted =>
      'This phone doesn\'t trust the server\'s certificate, so Budget Owl sends nothing to it. If your server uses its own certificate authority, install that authority on this phone, then try again.';

  @override
  String get connect_error_certificateWrongName =>
      'The server\'s certificate is for a different name than the one you entered. Use the name on the certificate, or fix the certificate.';

  @override
  String get connect_error_hostNotFound =>
      'No server answers to that name. Check the spelling, and that this phone is on a network that can reach it.';

  @override
  String get connect_error_notBudgetOwl =>
      'Something answered at that address, but it isn\'t a Budget Owl server.';

  @override
  String get connect_error_phoneNotCleared =>
      'This phone could not clear what it held for the previous server, so nothing was connected. Try again.';

  @override
  String get connect_error_transport => 'The connection to the server failed part-way. Try again.';

  @override
  String get connect_error_unreachable =>
      'The server didn\'t answer. It may be switched off, or not reachable from the network this phone is on.';

  @override
  String connect_error_versionMismatch(String server, String app) {
    return 'This server\'s API is version $server, and this app needs version $app. Update whichever is older, then try again.';
  }

  @override
  String get connect_join => 'I have an invitation link';

  @override
  String get connect_lede =>
      'Budget Owl runs on your household\'s own server, and this app talks only to it. Enter the address you open Budget Owl at in a browser.';

  @override
  String get connect_problem_cleartext =>
      'That address starts with http://, so your password and balances would cross the network unencrypted. Budget Owl connects only over HTTPS.';

  @override
  String get connect_problem_cleartextHelp =>
      'The user guide\'s page “Give your server an HTTPS address” shows three ways to do it.';

  @override
  String get connect_problem_credentials =>
      'Take the user name and password out of the address. You sign in on the next screen.';

  @override
  String get connect_problem_empty => 'Enter your server\'s address.';

  @override
  String get connect_problem_invalid => 'That doesn\'t look like a server address.';

  @override
  String get connect_problem_path =>
      'Enter just the server\'s address, with nothing after its name — no /api and no other path.';

  @override
  String get connect_problem_query => 'Enter just the server\'s address, without a ? or # part.';

  @override
  String get connect_setUp => 'Set up a new server';

  @override
  String get connect_setUpHint =>
      'Nobody has an account on this server yet. The first account you create becomes its owner.';

  @override
  String get connect_signIn => 'Sign in with my account';

  @override
  String get connect_title => 'Connect to your server';

  @override
  String get debt_add => 'Add a debt';

  @override
  String get debt_addTitle => 'Add a debt';

  @override
  String get debt_arrangeHint =>
      'Move a debt up or down to set the order yourself; the dates are worked out again each time.';

  @override
  String debt_balance_confirmedLine(String source, String amount, String date) {
    return '$source. You last confirmed $amount on $date.';
  }

  @override
  String debt_balance_estimated(String months) {
    return 'An estimate — $months months assumed since you last confirmed it';
  }

  @override
  String get debt_balance_estimatedLabel => 'estimated — not confirmed';

  @override
  String debt_balance_estimatedLine(String months, String amount, String date) {
    return 'An estimate: $months months rolled forward from the $amount you confirmed on $date, assuming the minimum was paid and the interest in between was added.';
  }

  @override
  String get debt_balance_owedNow => 'owed now';

  @override
  String debt_balance_stale(String date) {
    return 'Estimated for over a year. Check a statement — last confirmed $date.';
  }

  @override
  String get debt_balance_staleLabel => 'last confirmed over a year ago';

  @override
  String debt_balance_staleLine(String amount, String date) {
    return 'Estimated for over a year, so this is the $amount you confirmed on $date rather than a year of guesses. A statement figure would put it right.';
  }

  @override
  String get debt_balanceConfirmed =>
      'Balance confirmed. Anything the arithmetic had wrong is recorded as a correction rather than tidied away.';

  @override
  String debt_balanceSource_CONFIRMED(String date) {
    return 'Confirmed $date';
  }

  @override
  String debt_balanceSource_ESTIMATED(String date) {
    return 'An estimate, from $date';
  }

  @override
  String debt_balanceSource_LINKED_STATEMENT(String date) {
    return 'From a statement on $date';
  }

  @override
  String debt_balanceSource_unknown(String date) {
    return 'Balance as at $date';
  }

  @override
  String get debt_balances_PAST_STATEMENT => 'Old statement';

  @override
  String get debt_balances_add => 'Add an old statement';

  @override
  String debt_balances_added(String date) {
    return 'Old statement added. Your history now reaches back to $date.';
  }

  @override
  String get debt_balances_balance => 'Balance';

  @override
  String debt_balances_caption(String name) {
    return 'Every balance kept for $name, newest first.';
  }

  @override
  String get debt_balances_date => 'Date';

  @override
  String get debt_balances_empty => 'No balances are kept for this debt yet.';

  @override
  String get debt_balances_heading => 'Kept balances';

  @override
  String get debt_balances_kind => 'Kind';

  @override
  String get debt_balances_lede =>
      'The balances this debt\'s history is built from. An old statement extends the history back without changing today\'s balance or the plan.';

  @override
  String get debt_balances_loadFailed => 'The kept balances could not be loaded.';

  @override
  String debt_balances_more(String count) {
    return 'Showing the newest $count. The rest are a page away.';
  }

  @override
  String get debt_balances_other => 'Confirmed balance';

  @override
  String get debt_balances_remove => 'Remove';

  @override
  String debt_balances_removeBody(String amount, String date) {
    return 'The balance of $amount on $date will be taken out of this debt\'s history. Today\'s balance and the plan do not change.';
  }

  @override
  String debt_balances_removeLabel(String date) {
    return 'Remove the old statement from $date';
  }

  @override
  String get debt_balances_removeTitle => 'Remove this old statement?';

  @override
  String get debt_balances_removed => 'Old statement removed.';

  @override
  String debt_bothDates(String own, String plan) {
    return 'Gone by $own on its own payment · $plan in your plan';
  }

  @override
  String debt_bothDatesRollOver(String own, String plan, String from) {
    return 'Gone by $own on its own payment · $plan in your plan (roll-over from $from)';
  }

  @override
  String debt_card_debtFree(String month) {
    return 'Debt-free $month';
  }

  @override
  String debt_card_firstWin(String month) {
    return 'First one gone $month';
  }

  @override
  String debt_card_noDate(String reason) {
    return 'No debt-free date, because $reason';
  }

  @override
  String get debt_card_noInterest => 'No interest total, because this order has no end date yet.';

  @override
  String debt_card_totalInterest(String amount) {
    return '$amount of interest along the way';
  }

  @override
  String get debt_changeExtraAmount => 'Change the extra';

  @override
  String debt_chart_assumes(String amount) {
    return 'Every line assumes $amount a month.';
  }

  @override
  String debt_chart_assumesWithExtra(String amount, String minimums, String extra) {
    return 'With your extra, every order puts $amount a month towards debt: $minimums of minimums and $extra extra. No extra puts $minimums, and freed minimums still roll down.';
  }

  @override
  String get debt_chart_atMinimum => 'At the minimum — the comparison';

  @override
  String get debt_chart_atMinimumNote =>
      'The comparison line assumes the minimum never changes. A card\'s real minimum falls as the balance falls, which stretches it out further still — so the comparison is kinder to the minimum than reality is.';

  @override
  String debt_chart_buying(String extra, String months, String soon, String lateValue) {
    return 'Paying $extra extra is buying you $months months: gone by $soon instead of $lateValue.';
  }

  @override
  String debt_chart_clearsMarker(String month) {
    return 'Gone by $month';
  }

  @override
  String debt_chart_coincide(String lines) {
    return 'One line here stands for all of these orders: $lines. Over this plan they stay closer together than the chart can draw. The cards below give each one\'s own figures.';
  }

  @override
  String debt_chart_detailAssumes(String amount) {
    return 'The first line assumes $amount a month.';
  }

  @override
  String debt_chart_marker(String month) {
    return 'Debt-free $month';
  }

  @override
  String get debt_chart_minimumsOnly => 'No extra (freed minimums still roll)';

  @override
  String debt_chart_noLine(String reason) {
    return 'There is no line to draw, because $reason.';
  }

  @override
  String get debt_chart_pace => 'What you are paying';

  @override
  String debt_chart_payoffMarker(String name, String month) {
    return '$name · $month';
  }

  @override
  String get debt_chart_payoffMarkers => 'When each debt clears';

  @override
  String debt_chart_said(String name, String from, String fromMonth, String to, String toMonth) {
    return '$name: $from in $fromMonth, down to $to in $toMonth.';
  }

  @override
  String debt_chart_saidNothing(String name, String reason) {
    return '$name: no line, because $reason.';
  }

  @override
  String get debt_chart_snowballSame => 'Snowball gives the same date.';

  @override
  String debt_chart_stride(String months) {
    return 'Each point stands for $months months.';
  }

  @override
  String debt_chart_withExtra(String name) {
    return '$name with your extra';
  }

  @override
  String get debt_chartHeading => 'Balance to zero';

  @override
  String debt_clears_atPayment(String month, String amount) {
    return '$month at $amount a month';
  }

  @override
  String get debt_clears_basisMinimums => 'on minimums';

  @override
  String debt_clears_basisPayment(String amount) {
    return 'at $amount a month';
  }

  @override
  String get debt_clears_never => 'Does not clear — the payment is under the interest';

  @override
  String debt_clears_on(String month) {
    return 'Clears $month';
  }

  @override
  String debt_clears_onMinimums(String month) {
    return '$month on minimums';
  }

  @override
  String get debt_clears_unknown => 'No date yet';

  @override
  String get debt_col_actions => 'Actions';

  @override
  String get debt_col_balance => 'Balance';

  @override
  String get debt_col_clears => 'Clears';

  @override
  String get debt_col_debt => 'Debt';

  @override
  String get debt_col_paying => 'Paying';

  @override
  String get debt_col_progress => 'Progress';

  @override
  String get debt_col_rate => 'Rate';

  @override
  String get debt_col_rung => 'Rung';

  @override
  String get debt_compareHeading => 'Avalanche or snowball';

  @override
  String debt_comparison_both(String cheaper, String sooner, String months) {
    return '$cheaper costs less in interest. $sooner clears your first debt $months months sooner. Either is a good answer.';
  }

  @override
  String debt_comparison_cheaperOnly(String cheaper) {
    return '$cheaper costs less in interest, and both clear your first debt in the same month. Either is a good answer.';
  }

  @override
  String get debt_comparison_same =>
      'Both orders cost the same and finish together, so take whichever you will stick to.';

  @override
  String get debt_created => 'Debt added.';

  @override
  String get debt_detail_back => 'Back to the debt plan';

  @override
  String get debt_detail_balanceHeading => 'Balance now';

  @override
  String get debt_detail_confirmBalance => 'Confirm the balance';

  @override
  String debt_detail_equity(String name, String equity, String value, String owed, String month) {
    return '$name equity $equity · value $value, owed $owed, updated $month';
  }

  @override
  String debt_detail_equityLive(String name, String equity, String value, String owed) {
    return '$name equity $equity · value $value at today\'s spot price, owed $owed';
  }

  @override
  String get debt_detail_fromCard =>
      'This card\'s balance comes from its transactions, so it\'s paid from the card\'s page.';

  @override
  String get debt_detail_logPayment => 'Log a payment';

  @override
  String debt_detail_next(String name) {
    return 'Next: $name';
  }

  @override
  String get debt_detail_openCard => 'Open the card';

  @override
  String get debt_detail_overTime => 'Balance over time';

  @override
  String debt_detail_previous(String name) {
    return 'Previous: $name';
  }

  @override
  String debt_detail_summary(String amount, String month) {
    return '$amount owed · Gone by $month';
  }

  @override
  String debt_detail_summaryNever(String amount, String reason) {
    return '$amount owed · $reason';
  }

  @override
  String debt_detail_summaryOwed(String amount) {
    return '$amount owed';
  }

  @override
  String get debt_detail_switcher => 'Your debts';

  @override
  String get debt_detail_tabs_label => 'Sections of this debt';

  @override
  String get debt_detail_tabs_overview => 'Overview';

  @override
  String get debt_detail_tabs_payments => 'Payments';

  @override
  String get debt_detail_tabs_schedule => 'Schedule';

  @override
  String get debt_detail_tabs_terms => 'Terms';

  @override
  String get debt_editTerms => 'Edit terms';

  @override
  String get debt_editTitle => 'Edit terms';

  @override
  String get debt_empty_body =>
      'A debt is a balance you are reducing, with terms. Add one and Budget Owl ranks it against the others, works out when each is gone, and shows you what the two usual orders of attack would cost you.';

  @override
  String get debt_empty_counted =>
      'If a debt\'s minimum is already a bill, say which bill — it is then counted once, not twice.';

  @override
  String get debt_empty_heading => 'Nothing owed here yet';

  @override
  String get debt_emptyReadOnly =>
      'You can see the plan, and only an owner or a member can add a debt.';

  @override
  String debt_estimate_assumed(String months, String minimum) {
    return 'That is an estimate. I have assumed $months months of $minimum payments since you last confirmed it, and added the interest in between.';
  }

  @override
  String get debt_estimate_balance => 'What the statement says';

  @override
  String get debt_estimate_balanceDate => 'The date it was true';

  @override
  String get debt_estimate_balanceHint => 'Digits and a dot, like 8900.00.';

  @override
  String debt_estimate_confirmAmount(String amount) {
    return 'Confirm $amount';
  }

  @override
  String get debt_estimate_correct => 'Correct it';

  @override
  String get debt_estimate_correctionNote =>
      'If your figure disagrees with my arithmetic, the difference is recorded as a correction in the history. Nothing already recorded is quietly changed.';

  @override
  String get debt_estimate_figureEstimate => 'my estimate of what is owed now';

  @override
  String get debt_estimate_figureStale => 'the last figure you confirmed';

  @override
  String debt_estimate_lastConfirmed(String amount, String date) {
    return 'Last confirmed: $amount on $date.';
  }

  @override
  String get debt_estimate_logInstead => 'Log a payment instead';

  @override
  String get debt_estimate_save => 'Save the balance';

  @override
  String debt_estimate_staleBody(String months, String amount) {
    return 'It has been $months months with nothing confirmed, so rather than carry a year of guesses forward this shows the $amount you last told me.';
  }

  @override
  String get debt_estimate_staleTitle => 'Time for a statement';

  @override
  String get debt_estimate_stopEstimating => 'Stop estimating — use the last figure I confirmed';

  @override
  String get debt_estimate_title => 'Is this still right?';

  @override
  String get debt_extraAmount => 'Extra towards debt each month';

  @override
  String get debt_extraAmountHint => 'On top of your minimums. Minimums are always paid.';

  @override
  String get debt_extraAmountSaved => 'Extra saved.';

  @override
  String debt_extraSaves_months(String months, String interest) {
    return '$months months sooner and $interest less interest than with no extra, where freed minimums still roll.';
  }

  @override
  String debt_extraSaves_oneMonth(String interest) {
    return 'A month sooner and $interest less interest than with no extra, where freed minimums still roll.';
  }

  @override
  String debt_extraSaves_sameMonth(String interest) {
    return '$interest less interest than with no extra, where freed minimums still roll, and debt-free the same month.';
  }

  @override
  String get debt_field_account => 'Held at';

  @override
  String get debt_field_accountHint =>
      'Optional. A debt you track by hand is ordinary — nothing here needs a bank.';

  @override
  String get debt_field_apr => 'Annual rate';

  @override
  String get debt_field_aprAlreadySolved =>
      'This rate is already worked out from your other figures. Untick to enter one of your own.';

  @override
  String get debt_field_aprHint =>
      'The percentage the statement prints — like 22.9. Zero is a real promotional rate and is accepted.';

  @override
  String get debt_field_aprSolved => 'Work the rate out for me';

  @override
  String get debt_field_aprSolvedHint =>
      'Hands the rate back to Budget Owl, which works it out from your other figures and marks it Solved. Your own figure is removed.';

  @override
  String get debt_field_balance => 'Balance now';

  @override
  String get debt_field_balanceDate => 'The date that balance was true';

  @override
  String get debt_field_balanceDateHint =>
      'Off the statement. The balance and its date travel together, so that later figures can say where they came from.';

  @override
  String debt_field_balanceHint(String currency) {
    return 'In $currency, digits and a dot — like 6180.00.';
  }

  @override
  String get debt_field_bill => 'The bill that pays its minimum';

  @override
  String get debt_field_billHint =>
      'Say which bill and the minimum is counted once. Budget Owl never guesses this from a name or an amount — the figure it decides is what you have left this month.';

  @override
  String get debt_field_currency => 'Currency';

  @override
  String debt_field_currencyDefault(String currency) {
    return 'Your household\'s ($currency)';
  }

  @override
  String get debt_field_currencyHint => 'Totals are worked out per currency, never converted.';

  @override
  String get debt_field_escrow => 'Escrow, each payment';

  @override
  String get debt_field_extraFromBill => 'Extra from your bill';

  @override
  String debt_field_extraFromBillHint(String bill) {
    return 'Worked out from your $bill bill, less the minimum and escrow.';
  }

  @override
  String debt_field_extraFromBillValue(String amount) {
    return '$amount a month';
  }

  @override
  String get debt_field_extraOnTopOfBill => 'Extra you pay on top of the bill';

  @override
  String get debt_field_extraOnTopOfBillHint => 'Only add money you pay separately.';

  @override
  String get debt_field_extraPerMonth => 'Your own extra each month';

  @override
  String get debt_field_extraPerMonthHint =>
      'Paid on top of the minimum every month, by you, outside the plan\'s extra. Leave empty for none.';

  @override
  String get debt_field_fees => 'Fees, each payment';

  @override
  String get debt_field_insurance => 'Mortgage insurance, each payment';

  @override
  String get debt_field_minimum => 'Minimum payment';

  @override
  String get debt_field_minimumHint =>
      'What the lender asks for each month. It never changes this debt\'s own forecast — it is the floor your plan allocates.';

  @override
  String get debt_field_name => 'What you call it';

  @override
  String get debt_field_nameHint => 'Whatever you would say out loud — “Visa”, “Car loan”.';

  @override
  String get debt_field_noAccount => 'Not an account I track';

  @override
  String get debt_field_noBill => 'No bill covers it';

  @override
  String get debt_field_noRollOver => 'Don\'t roll money onto this debt';

  @override
  String get debt_field_noRollOverHint =>
      'It is paid its own amount; money freed by other debts and your extra go to the next one.';

  @override
  String get debt_field_originalBalance => 'What it started at';

  @override
  String get debt_field_originalBalanceHint =>
      'Optional, and only used to show progress. Left blank, no progress figure is shown rather than a misleading 0%.';

  @override
  String get debt_field_originalTerm => 'Original term, in months';

  @override
  String get debt_field_originalTermHint =>
      'From the loan papers — 360 for 30 years. Used only to check the minimum.';

  @override
  String get debt_field_servicer => 'Who you owe it to';

  @override
  String get debt_field_servicerHint => 'Optional. The lender or servicer on the statement.';

  @override
  String get debt_field_splitHint =>
      'Part of the bill that does not reduce the loan. Leave empty for none.';

  @override
  String get debt_field_type => 'Type';

  @override
  String get debt_field_typeHint =>
      'A credit card\'s or a line of credit\'s balance can go up again. Every other type is a loan you pay down.';

  @override
  String debt_footer(String minimums) {
    return 'Minimums · each counted once in Budget, so a debt whose minimum is already a bill row is not asked for twice — $minimums';
  }

  @override
  String debt_freed_many(String extra, String freed, String count) {
    return 'Extra $extra · plus $freed freed from $count paid-off debts';
  }

  @override
  String debt_freed_one(String extra, String freed, String name) {
    return 'Extra $extra · plus $freed freed from $name';
  }

  @override
  String debt_groups_debtFree(String month) {
    return 'Debt-free $month';
  }

  @override
  String get debt_groups_heading => 'By type';

  @override
  String debt_groups_named(String typeValue) {
    return '$typeValue debts';
  }

  @override
  String get debt_groups_never => 'Not cleared on this plan';

  @override
  String get debt_groups_note =>
      'When each kind of debt is gone, soonest first. Grouping changes no order and no payment.';

  @override
  String debt_groups_owedMany(String owed, String count) {
    return '$owed across $count debts';
  }

  @override
  String debt_groups_owedOne(String owed) {
    return '$owed on 1 debt';
  }

  @override
  String debt_groups_paidOff(String month) {
    return 'Paid off $month';
  }

  @override
  String debt_header(String committed, String strategic) {
    return '$committed a month committed · $strategic of it strategic';
  }

  @override
  String debt_headline(String owed, String month) {
    return '$owed to clear · debt-free $month on this plan';
  }

  @override
  String debt_headline_noDate(String owed, String reason) {
    return '$owed to clear · no debt-free date yet, because $reason';
  }

  @override
  String get debt_history_actual => 'Actual';

  @override
  String debt_history_actualSaid(String from, String fromDate, String to, String toDate) {
    return 'Actual: $from on $fromDate, $to on $toDate.';
  }

  @override
  String get debt_history_add => 'Add a past payment';

  @override
  String debt_history_after(String amount) {
    return 'Balance after $amount';
  }

  @override
  String get debt_history_balanceAfter => 'Balance after';

  @override
  String debt_history_caption(String name) {
    return 'Every payment recorded against $name, with how each row got here.';
  }

  @override
  String debt_history_changedOn(String change, String date) {
    return '$change · $date';
  }

  @override
  String get debt_history_compounding =>
      'Interest is the balance times the annual rate, divided by twelve, until a statement says otherwise — then the statement wins and the gap is recorded as a correction. It is a simplification you can check with a calculator, and it is not what your lender will charge to the penny.';

  @override
  String debt_history_counts(String logged, String corrections) {
    return '$logged you logged · $corrections from a statement';
  }

  @override
  String get debt_history_date => 'Date';

  @override
  String get debt_history_empty =>
      'Nothing recorded against this one yet. The balance is the figure you confirmed, carried forward.';

  @override
  String debt_history_fromCard(String account) {
    return 'From a card payment · $account';
  }

  @override
  String get debt_history_fromCardLink => 'Open the card';

  @override
  String get debt_history_fromCardUndo =>
      'It belongs to that payment. To undo it, undo the payment on the card\'s page.';

  @override
  String get debt_history_heading => 'Payment history';

  @override
  String get debt_history_howItGotHere => 'How it got here';

  @override
  String get debt_history_interest => 'Interest';

  @override
  String get debt_history_markers => 'Today, milestones and payoffs';

  @override
  String debt_history_monthly(String from, String to) {
    return 'Monthly total $from → $to';
  }

  @override
  String get debt_history_noHistory =>
      'Your progress line appears once the plan has some history. Until then the chart shows where each order is heading.';

  @override
  String get debt_history_orderChanged => 'Your own order changed';

  @override
  String get debt_history_paid => 'Paid';

  @override
  String get debt_history_paidAmount => 'Paid';

  @override
  String get debt_history_paidCaption =>
      'What was paid towards the plan\'s debts in each month that has passed, most recent first.';

  @override
  String debt_history_paidFrom(String account) {
    return 'Paid from $account';
  }

  @override
  String get debt_history_paidHeading => 'Paid each month';

  @override
  String get debt_history_paidMonth => 'Month';

  @override
  String debt_history_paidOffOn(String name, String date) {
    return '$name paid off · $date';
  }

  @override
  String debt_history_paidPlannedExtra(String amount) {
    return 'of which planned extra $amount';
  }

  @override
  String debt_history_paidShowAll(String count) {
    return 'Show all $count months';
  }

  @override
  String get debt_history_paidShowLess => 'Show the last 12 months';

  @override
  String get debt_history_planChanged => 'Plan changed';

  @override
  String debt_history_plannedExtra(String partValue, String month) {
    return 'Counts $partValue toward $month\'s planned extra';
  }

  @override
  String get debt_history_principal => 'Principal';

  @override
  String get debt_history_range_all => 'All';

  @override
  String get debt_history_range_label => 'Time range';

  @override
  String get debt_history_range_oneYear => '1 year';

  @override
  String debt_history_showAll(String count) {
    return 'Showing the most recent $count. The rest are a page away.';
  }

  @override
  String debt_history_split(String interest, String principal) {
    return '$interest interest · $principal principal';
  }

  @override
  String debt_history_startsDebt(String date, String name) {
    return 'Actual progress starts $date, when $name\'s balance was first recorded.';
  }

  @override
  String debt_history_startsPlan(String date) {
    return 'Actual progress starts $date, when you first saved this plan.';
  }

  @override
  String get debt_history_switched_AVALANCHE => 'Switched to avalanche';

  @override
  String get debt_history_switched_CUSTOM => 'Switched to your own order';

  @override
  String get debt_history_switched_SNOWBALL => 'Switched to snowball';

  @override
  String get debt_history_today => 'Today';

  @override
  String debt_inCurrency(String currency) {
    return 'In $currency.';
  }

  @override
  String get debt_lede =>
      'Your balances, one order of attack. Minimums come from your bills; the extra comes from what is left after your goals.';

  @override
  String get debt_listHeading => 'Your debts';

  @override
  String get debt_mixedCurrency =>
      'Your debts are in more than one currency, so there is no single debt-free date and no combined interest total. Each currency is worked out on its own — converting would need a rate this instance may not have.';

  @override
  String get debt_monthlyAmount => 'Towards debt each month';

  @override
  String get debt_moveDown => 'Move down';

  @override
  String debt_moveDownNamed(String name) {
    return 'Move down: $name';
  }

  @override
  String get debt_moveUp => 'Move up';

  @override
  String debt_moveUpNamed(String name) {
    return 'Move up: $name';
  }

  @override
  String debt_movedTo(String name, String rung, String ofValue) {
    return '$name is now rung $rung of $ofValue.';
  }

  @override
  String debt_naming(String typeValue, String servicer) {
    return '$typeValue · $servicer';
  }

  @override
  String get debt_noProgress => 'No starting balance recorded';

  @override
  String get debt_oldStatement_balance => 'Balance on that date';

  @override
  String get debt_oldStatement_balanceHint =>
      'What was owed, as a number such as 1200.50. Not negative.';

  @override
  String get debt_oldStatement_date => 'Statement date';

  @override
  String debt_oldStatement_dateHint(String date) {
    return 'Before $date, when the current balance was recorded.';
  }

  @override
  String get debt_oldStatement_error_dateFuture => 'The date can\'t be in the future.';

  @override
  String get debt_oldStatement_error_dateRequired => 'Choose the statement\'s date.';

  @override
  String get debt_oldStatement_error_dateTooEarly => 'The date can\'t be before 1900.';

  @override
  String get debt_oldStatement_error_dateTooLate =>
      'The date must be before the current balance\'s date.';

  @override
  String debt_oldStatement_lede(String name) {
    return 'What $name owed on an earlier date, from a statement you have. It extends the history; it never changes today\'s balance.';
  }

  @override
  String get debt_oldStatement_save => 'Add statement';

  @override
  String debt_oldStatement_title(String name) {
    return 'Add an old statement for $name';
  }

  @override
  String get debt_open => 'Open';

  @override
  String get debt_openAny => 'Open any debt for its terms and payments.';

  @override
  String debt_order(String strategy) {
    return '$strategy order.';
  }

  @override
  String get debt_orderCustom => 'In the order you chose.';

  @override
  String debt_origination_agrees(String original, String term, String rate) {
    return 'Your minimum matches the formula for $original over $term months at $rate%.';
  }

  @override
  String debt_origination_differs(
    String formula,
    String original,
    String term,
    String rate,
    String minimum,
  ) {
    return 'The formula gives $formula for $original over $term months at $rate%; your minimum is $minimum. Your minimum is what the plan uses.';
  }

  @override
  String get debt_ownDatesNoteNothingPaid =>
      'Nothing is put towards these debts each month, so each debt is dated on its own payment. Add an extra with Change the extra, at the top of the page, to see your plan’s dates.';

  @override
  String get debt_ownDatesNoteNothingPaidReadOnly =>
      'Nothing is put towards these debts each month, so each debt is dated on its own payment.';

  @override
  String get debt_payExtra_action => 'Pay extra';

  @override
  String get debt_payExtra_lede =>
      'Money on top of what your plan already pays towards this one. Enter what you paid.';

  @override
  String debt_payExtra_named(String name) {
    return 'Pay extra on $name';
  }

  @override
  String debt_payExtra_title(String name) {
    return 'Pay extra on $name';
  }

  @override
  String debt_paying_clearsIt(String amount) {
    return '$amount — all that is left to clear it';
  }

  @override
  String debt_paying_minimumOnly(String amount) {
    return '$amount minimum';
  }

  @override
  String debt_paying_minimumPlusExtra(String minimum, String extra) {
    return '$minimum minimum + $extra extra';
  }

  @override
  String debt_paying_minimumUntil(String amount) {
    return 'Minimum $amount a month until the rung above clears';
  }

  @override
  String debt_paying_none(String amount) {
    return '$amount minimum';
  }

  @override
  String get debt_payment_amount => 'Amount paid';

  @override
  String get debt_payment_amountHint => 'Digits and a dot, like 445.00.';

  @override
  String debt_payment_carriesMonthInterest(String month, String interest) {
    return 'This includes $month\'s interest of $interest. Interest is charged once a month, on the first payment dated in that month — any further payment in $month comes off the balance in full.';
  }

  @override
  String debt_payment_countsToward(String month) {
    return 'Counts toward $month\'s planned extra';
  }

  @override
  String debt_payment_countsTowardHint(String remaining, String amount) {
    return '$remaining of the $amount planned is still unpaid. Counting this payment toward it keeps the plan from counting the same money twice.';
  }

  @override
  String get debt_payment_extraPart => 'How much of this payment counts toward it';

  @override
  String get debt_payment_extraPartHint =>
      'Filled in with what is left of the planned extra, up to the payment. Change it if only part of this payment is the planned money.';

  @override
  String get debt_payment_lede =>
      'Filled in with what your plan puts against this one. Change the amount if you paid something else.';

  @override
  String debt_payment_monthInterestAlreadyCharged(String month) {
    return 'No interest on this one: $month\'s interest was charged on an earlier payment, so all of it comes off the balance.';
  }

  @override
  String get debt_payment_noAccount => 'Somewhere I do not track';

  @override
  String get debt_payment_note => 'Note';

  @override
  String get debt_payment_paidDate => 'Date paid';

  @override
  String get debt_payment_paidFrom => 'Paid from';

  @override
  String get debt_payment_paidFromHint =>
      'Which of your accounts the money left. Nothing is recorded against that account and no transaction is created — this is only where a matching charge will be looked for later.';

  @override
  String debt_payment_preview(String interest, String principal, String balance) {
    return '$interest interest · $principal principal · balance after $balance';
  }

  @override
  String get debt_payment_previewUnavailable =>
      'I could not work out the split just now. You can still record the payment — the interest and the principal will be shown on it once it is.';

  @override
  String get debt_payment_record => 'Record it';

  @override
  String debt_payment_recorded(String interest, String principal, String balance) {
    return 'Payment recorded: $interest interest · $principal principal. Balance now $balance.';
  }

  @override
  String get debt_payment_splitNote =>
      'Budget Owl works out how much of this went on interest and how much came off the balance, using the rate in force on the day, and shows you both the moment it is recorded.';

  @override
  String debt_payment_title(String name) {
    return 'Log a payment to $name';
  }

  @override
  String debt_payment_useMore(String amount) {
    return '$amount';
  }

  @override
  String debt_payment_useScheduled(String amount) {
    return '$amount — what is scheduled';
  }

  @override
  String debt_progress(String paid, String percent, String original) {
    return '$paid paid off · $percent% of $original';
  }

  @override
  String debt_progressShort(String percent) {
    return '$percent% paid';
  }

  @override
  String get debt_provenance_AUTO_MATCHED => 'Matched automatically';

  @override
  String get debt_provenance_STATEMENT_CORRECTION => 'Statement correction';

  @override
  String get debt_provenance_USER_LOGGED => 'You logged it';

  @override
  String get debt_provenance_unknown => 'Recorded';

  @override
  String get debt_rate_notEntered => 'Rate not entered';

  @override
  String get debt_rate_unavailable => 'Rate not available';

  @override
  String debt_rate_value(String rate) {
    return '$rate%';
  }

  @override
  String get debt_rateReleased =>
      'Terms saved. The rate is now worked out from your other figures and is marked Solved.';

  @override
  String get debt_rationale_AVALANCHE =>
      'Highest rate first, so the money goes where it is costing you most.';

  @override
  String get debt_rationale_SNOWBALL =>
      'Smallest balance first, so the first debt is gone soonest — which some people need to keep going.';

  @override
  String get debt_reason_neverClears =>
      'the payment is less than the interest this balance builds up, so it grows';

  @override
  String get debt_reason_unknown => 'there is no projection for it';

  @override
  String debt_returned(String month, String amount) {
    return 'From $month, $amount a month is no longer needed by the plan and stays in What\'s left.';
  }

  @override
  String debt_rollOver_from(String month, String after, String amount, String own, String rolled) {
    return 'From $month, when $after clears, $amount a month goes here: its own $own plus $rolled freed and your extra.';
  }

  @override
  String get debt_rollOver_skips =>
      'You roll nothing onto this debt: freed money and your extra go to the next one.';

  @override
  String debt_rung(String rung) {
    return 'Rung $rung';
  }

  @override
  String debt_rungNamed(String rung, String name) {
    return '$rung $name';
  }

  @override
  String get debt_saved_balanceChart => 'Still owed';

  @override
  String debt_saved_baseline(String interest, String month) {
    return 'Each debt at its own minimum, nothing rolling over: $interest of interest, gone by $month.';
  }

  @override
  String get debt_saved_estimate =>
      'An estimate: interest is the balance × the rate ÷ 12, charged once a month.';

  @override
  String debt_saved_excludesMany(String count) {
    return 'This excludes $count debts with no rate.';
  }

  @override
  String get debt_saved_excludesOne => 'This excludes 1 debt with no rate.';

  @override
  String debt_saved_groupLine(String saved) {
    return 'Saves $saved against each at its own minimum.';
  }

  @override
  String debt_saved_groupLineExcludesMany(String saved, String count) {
    return 'Saves $saved against each at its own minimum (excludes $count debts with no rate).';
  }

  @override
  String debt_saved_groupLineExcludesOne(String saved) {
    return 'Saves $saved against each at its own minimum (excludes 1 debt with no rate).';
  }

  @override
  String get debt_saved_heading => 'Interest: before and after';

  @override
  String get debt_saved_interestChart => 'Interest paid so far';

  @override
  String get debt_saved_lineBaseline => 'Each debt at its own minimum';

  @override
  String get debt_saved_linePlan => 'Your plan';

  @override
  String debt_saved_months(String baseline, String plan, String saved, String months) {
    return 'You save $baseline − $plan = $saved, and finish $months months sooner.';
  }

  @override
  String debt_saved_oneMonth(String baseline, String plan, String saved) {
    return 'You save $baseline − $plan = $saved, and finish a month sooner.';
  }

  @override
  String debt_saved_plan(String interest, String month) {
    return 'Your plan: $interest of interest, gone by $month.';
  }

  @override
  String get debt_saved_reason_baseline_never_clears =>
      'There is no saving to show: at its own minimum, a debt here never clears.';

  @override
  String get debt_saved_reason_never_clears =>
      'There is no saving to show: this plan does not clear every debt.';

  @override
  String get debt_saved_reason_rate_unknown => 'Add the interest rate to see interest saved.';

  @override
  String debt_saved_sameMonth(String baseline, String plan, String saved) {
    return 'You save $baseline − $plan = $saved, finishing the same month.';
  }

  @override
  String get debt_schedule_col_interest => 'Interest';

  @override
  String get debt_schedule_col_month => 'Month';

  @override
  String get debt_schedule_col_owed => 'Owed after';

  @override
  String get debt_schedule_col_paid => 'Paid';

  @override
  String get debt_schedule_col_plannedExtra => 'Planned extra';

  @override
  String get debt_schedule_col_principal => 'Principal';

  @override
  String get debt_schedule_heading => 'Schedule';

  @override
  String debt_schedule_none(String reason) {
    return 'No schedule: $reason.';
  }

  @override
  String get debt_schedule_noteOwn =>
      'Month by month at what this debt pays on its own, by year. An estimate on the once-a-month interest rule.';

  @override
  String get debt_schedule_notePlan =>
      'Month by month in your plan, by year. An estimate on the once-a-month interest rule.';

  @override
  String debt_schedule_plannedExtraLine(String amount) {
    return 'Planned extra: $amount';
  }

  @override
  String get debt_schedule_show => 'Show the schedule';

  @override
  String debt_schedule_total(String interest, String month) {
    return '$interest of interest in all, gone by $month.';
  }

  @override
  String debt_schedule_year(String year, String paid, String interest, String closing) {
    return '$year: paid $paid, of which $interest interest — $closing owed at the end';
  }

  @override
  String get debt_selected => 'In use';

  @override
  String get debt_settledHeading => 'Not in the ladder';

  @override
  String get debt_source_ENTERED => 'You entered this';

  @override
  String get debt_source_FROM_PLAN => 'From your plan';

  @override
  String get debt_source_SOLVED => 'Solved';

  @override
  String get debt_source_unknown => 'Source not known';

  @override
  String debt_split_ask(String bill, String unexplained, String minimum) {
    return 'Your $bill bill is $unexplained more than the $minimum minimum. What is the rest?';
  }

  @override
  String get debt_split_askNote =>
      'Until you say, the plan counts only the minimum toward the loan. Whatever you do not name here is counted as extra.';

  @override
  String get debt_split_cadence_FORTNIGHTLY =>
      'Paid every two weeks: 26 payments a year, so two months a year have three.';

  @override
  String get debt_split_cadence_MONTHLY => 'Paid once a month, on the bill\'s date.';

  @override
  String get debt_split_cadence_WEEKLY => 'Paid every week: 52 payments a year.';

  @override
  String debt_split_escrow(String amount) {
    return '$amount escrow';
  }

  @override
  String debt_split_exceeds(String bill) {
    return 'The escrow, insurance and fees add up to more than the $bill bill, so none of it is counted toward the loan. Check the figures.';
  }

  @override
  String debt_split_extraLine(String fromBill, String own) {
    return 'Extra each month: $fromBill from the bill + $own on your own.';
  }

  @override
  String debt_split_fees(String amount) {
    return '$amount fees';
  }

  @override
  String get debt_split_heading => 'What the bill pays';

  @override
  String debt_split_insurance(String amount) {
    return '$amount mortgage insurance';
  }

  @override
  String debt_split_line(String bill, String toward, String extra) {
    return '$bill payment: $toward to the loan ($extra extra).';
  }

  @override
  String debt_split_parts(String parts) {
    return 'The rest of each payment: $parts.';
  }

  @override
  String get debt_split_save => 'Save what the bill pays';

  @override
  String get debt_strategy_AVALANCHE => 'Avalanche';

  @override
  String get debt_strategy_CUSTOM => 'Your own order';

  @override
  String get debt_strategy_SNOWBALL => 'Snowball';

  @override
  String get debt_strategy_unknown => 'Your plan';

  @override
  String get debt_strategyHeading => 'Order of attack';

  @override
  String debt_strategyIs(String name) {
    return 'Your plan uses $name.';
  }

  @override
  String get debt_strategyNote =>
      'Changing this changes every date on this page. Both orders are worked out either way, so you can compare before you choose.';

  @override
  String get debt_strategySaved => 'Order of attack saved.';

  @override
  String debt_tableCaption(String strategy) {
    return 'Your debts in $strategy order, with what each one is paying and when it clears.';
  }

  @override
  String get debt_tableCaptionCustom =>
      'Your debts in the order you chose, with what each one is paying and when it clears.';

  @override
  String get debt_term_apr => 'Annual rate';

  @override
  String get debt_term_balance => 'Balance now';

  @override
  String get debt_term_minimum => 'Minimum payment';

  @override
  String get debt_term_monthsLeft => 'Months left';

  @override
  String get debt_term_neverClears => 'Never, at this payment';

  @override
  String get debt_term_noInterestTotal => 'No total — it never clears';

  @override
  String get debt_term_noOriginal => 'Not recorded';

  @override
  String get debt_term_noPayment => 'Not set';

  @override
  String get debt_term_noValue => 'No answer yet';

  @override
  String get debt_term_originalBalance => 'What it started at';

  @override
  String get debt_term_payment => 'What you are paying';

  @override
  String get debt_term_totalInterest => 'Interest still to come';

  @override
  String get debt_terms_balanceNeverSolved =>
      'The balance is never worked out from the other figures. It is the one number you can read off a statement, so it only ever changes when you say so.';

  @override
  String debt_terms_count(String entered, String solved) {
    return '$entered entered · $solved solved.';
  }

  @override
  String get debt_terms_heading => 'Loan terms';

  @override
  String get debt_terms_promise =>
      'Give me any three of the rate, the payment and the horizon and I will work out the fourth. Anything marked Solved is my arithmetic, not your word.';

  @override
  String get debt_title => 'Debt plan';

  @override
  String get debt_type_CAR_LOAN => 'Car loan';

  @override
  String get debt_type_CREDIT_CARD => 'Credit card';

  @override
  String get debt_type_LINE_OF_CREDIT => 'Line of credit / overdraft';

  @override
  String get debt_type_MEDICAL => 'Medical';

  @override
  String get debt_type_MORTGAGE => 'Mortgage';

  @override
  String get debt_type_OTHER => 'Other loan';

  @override
  String get debt_type_PERSONAL_LOAN => 'Personal loan';

  @override
  String get debt_type_STUDENT_LOAN => 'Student loan';

  @override
  String get debt_type_unknown => 'Debt';

  @override
  String get debt_updated => 'Terms saved.';

  @override
  String get debt_useAvalanche => 'Use avalanche';

  @override
  String debt_whatIf_months(String step, String month, String months) {
    return 'Adding $step a month would make you debt-free $month — $months months sooner.';
  }

  @override
  String debt_whatIf_noChange(String step, String month) {
    return 'Adding $step a month would not move the date: $month either way.';
  }

  @override
  String debt_whatIf_oneMonth(String step, String month) {
    return 'Adding $step a month would make you debt-free $month — a month sooner.';
  }

  @override
  String debt_yourOrder(String month, String amount) {
    return 'Your own order: debt-free $month, with $amount of interest along the way.';
  }

  @override
  String debt_yourOrder_noDate(String reason) {
    return 'Your own order has no debt-free date, because $reason.';
  }

  @override
  String get deviceLabel_android => 'Phone · Android';

  @override
  String get deviceLabel_ios => 'iPhone · iOS';

  @override
  String devices_browserOn(String browser, String system) {
    return '$browser on $system';
  }

  @override
  String get devices_confirmHeading => 'Sign out of this browser?';

  @override
  String get devices_confirmHeadingPhone => 'Sign out of this phone?';

  @override
  String get devices_confirmMessage =>
      'This is the browser you are using now. You will be signed out and taken to the sign-in screen.';

  @override
  String get devices_confirmMessagePhone =>
      'This is the phone you are using now. You will be signed out, and what Budget Owl keeps on it is erased.';

  @override
  String get devices_empty => 'Nothing is signed in.';

  @override
  String get devices_heading => 'Where you are signed in';

  @override
  String get devices_householdEmpty => 'Nobody else is in the household yet.';

  @override
  String get devices_householdHeading => 'Household devices';

  @override
  String get devices_householdLede =>
      'Where everyone else in the household is signed in. Sign one out and it stops working immediately. They can still sign in again with their password.';

  @override
  String get devices_kindApp => 'Mobile app';

  @override
  String get devices_kindSession => 'Web browser';

  @override
  String devices_lastUsed(String date) {
    return 'Last used $date';
  }

  @override
  String get devices_lede =>
      'Every browser and phone where you are signed in. Sign one out and it stops working immediately.';

  @override
  String get devices_revoked => 'That device has been signed out.';

  @override
  String get devices_signOut => 'Sign out';

  @override
  String get devices_signOutHere => 'Sign out here';

  @override
  String devices_signedInAt(String date) {
    return 'Signed in $date';
  }

  @override
  String get devices_thisDevice => 'This device';

  @override
  String get devices_thisPhone => 'This phone';

  @override
  String get devices_title => 'Devices';

  @override
  String get duration_hour => '1 hour';

  @override
  String duration_hours(String count) {
    return '$count hours';
  }

  @override
  String get duration_minute => '1 minute';

  @override
  String duration_minutes(String count) {
    return '$count minutes';
  }

  @override
  String duration_seconds(String count) {
    return '$count seconds';
  }

  @override
  String get envelopes_add => 'Add an envelope';

  @override
  String get envelopes_addFirst => 'Add your first envelope';

  @override
  String get envelopes_addTitle => 'Add an envelope';

  @override
  String envelopes_addToMonthTitle(String month) {
    return 'Add an envelope to $month';
  }

  @override
  String get envelopes_addToThisMonth => 'Add envelope to this month';

  @override
  String get envelopes_amount => 'Amount';

  @override
  String envelopes_amountHint(String currency) {
    return 'In $currency.';
  }

  @override
  String get envelopes_applyTo => 'Change which months?';

  @override
  String get envelopes_applyTo_THIS_AND_LATER => 'This month and later';

  @override
  String get envelopes_applyTo_THIS_MONTH => 'This month only';

  @override
  String get envelopes_archive => 'Archive';

  @override
  String envelopes_archiveHeading(String name) {
    return 'Archive $name?';
  }

  @override
  String get envelopes_archiveMessage =>
      'It stops taking new entries and drops out of this month\'s list. Everything you\'ve logged against it is kept. You can restore it at any time.';

  @override
  String get envelopes_archived => 'Envelope archived.';

  @override
  String get envelopes_archivedHeading => 'Archived envelopes';

  @override
  String get envelopes_archivedNote =>
      'These don\'t take new entries, but what you logged against them is still here.';

  @override
  String get envelopes_category => 'Category';

  @override
  String get envelopes_created => 'Envelope added.';

  @override
  String get envelopes_date => 'Date';

  @override
  String get envelopes_deleteEntryHeading => 'Remove this entry?';

  @override
  String envelopes_deleteEntryMessage(String name) {
    return 'The amount goes back to $name. If it came from a transaction, the transaction itself is kept.';
  }

  @override
  String envelopes_deleteHeading(String name) {
    return 'Delete $name?';
  }

  @override
  String envelopes_deleteMessage(String count) {
    return 'Its $count logged entries go with it. Your transactions are kept — only the envelope\'s own record of them is removed. This can\'t be undone.';
  }

  @override
  String envelopes_deleteRecordedEntryMessage(String name, String account) {
    return 'The amount goes back to $name, and the transaction it recorded in $account is deleted with it.';
  }

  @override
  String get envelopes_deleted => 'Envelope deleted.';

  @override
  String get envelopes_editEntryTitle => 'Edit this entry';

  @override
  String get envelopes_editTitle => 'Edit envelope';

  @override
  String get envelopes_emptyBody =>
      'An envelope is an amount you decide on and spend down — groceries, eating out, fuel. Set one up and you\'ll see what\'s left as you go.';

  @override
  String get envelopes_emptyReadOnly => 'Ask an owner or member of your household to set some up.';

  @override
  String get envelopes_entryDeleted => 'Entry removed.';

  @override
  String get envelopes_entryUpdated => 'Entry saved.';

  @override
  String get envelopes_heading => 'Your envelopes';

  @override
  String envelopes_hideArchived(String count) {
    return 'Hide $count archived';
  }

  @override
  String get envelopes_hideLog => 'Hide entries';

  @override
  String get envelopes_lede =>
      'Envelopes are what you\'ve decided to spend. Log spending paid with an account to record it there too.';

  @override
  String get envelopes_left => 'left';

  @override
  String get envelopes_logEmpty => 'Nothing logged against this envelope yet.';

  @override
  String get envelopes_logIt => 'Log it';

  @override
  String get envelopes_logSpend => 'Log spend';

  @override
  String envelopes_logTitle(String envelope) {
    return 'Log spend in $envelope';
  }

  @override
  String get envelopes_logged => 'Logged.';

  @override
  String envelopes_meterLabel(String name, String percent) {
    return '$name: $percent% of the amount spent';
  }

  @override
  String get envelopes_month => 'Month';

  @override
  String get envelopes_monthFixedHint =>
      'An envelope stays in the month it was set for. Make a new one for another month.';

  @override
  String get envelopes_name => 'Name';

  @override
  String get envelopes_nameHint =>
      'Keep them narrow — “Groceries” and “Eating out” are two envelopes, not one.';

  @override
  String get envelopes_nextMonth => 'Next month';

  @override
  String get envelopes_noCategory => 'No category';

  @override
  String get envelopes_note => 'Note';

  @override
  String envelopes_offerAction(String name) {
    return 'Repeat $name every month';
  }

  @override
  String envelopes_offerBody(String month) {
    return 'Last month had these envelopes, and $month has none like them yet.';
  }

  @override
  String get envelopes_offerHeading => 'Repeat this every month?';

  @override
  String get envelopes_optional => 'Optional.';

  @override
  String get envelopes_over => 'over';

  @override
  String envelopes_paidFromFixed(String account) {
    return 'Paid from $account. To use another account, delete this entry and log it again.';
  }

  @override
  String get envelopes_paidWith => 'Paid with';

  @override
  String get envelopes_paidWithHint =>
      'Records the spending in that account too. Choose Not from an account for cash.';

  @override
  String get envelopes_payee => 'Who it was with';

  @override
  String get envelopes_periodLabel => 'Choose a month';

  @override
  String get envelopes_previousMonth => 'Previous month';

  @override
  String get envelopes_repeated => 'It repeats every month now.';

  @override
  String get envelopes_repeats => 'Repeats every month';

  @override
  String get envelopes_repeatsHint =>
      'Each month gets its own copy, with the same name, category and amount, and its own spending.';

  @override
  String envelopes_repeatsUntil(String month) {
    return 'Repeats until $month';
  }

  @override
  String get envelopes_runningTotal => 'Spent so far';

  @override
  String envelopes_showArchived(String count) {
    return 'Show $count archived';
  }

  @override
  String envelopes_showLog(String count) {
    return 'Show $count entries';
  }

  @override
  String get envelopes_showLogOne => 'Show 1 entry';

  @override
  String get envelopes_source_MANUAL => 'Typed';

  @override
  String get envelopes_source_SYNCED => 'From a transaction';

  @override
  String get envelopes_source_unknown => 'Other';

  @override
  String get envelopes_stopFrom => 'First month without it';

  @override
  String get envelopes_stopHint =>
      'Earlier months keep their envelope. From that month on, a copy with nothing logged is removed, and one with spending is kept on its own.';

  @override
  String get envelopes_stopRepeating => 'Stop repeating';

  @override
  String envelopes_stopTitle(String name) {
    return 'Stop repeating $name?';
  }

  @override
  String get envelopes_stopped => 'It no longer repeats.';

  @override
  String get envelopes_thisMonth => 'This month';

  @override
  String get envelopes_title => 'Envelopes';

  @override
  String get envelopes_totalAllocated => 'Set aside';

  @override
  String get envelopes_totalRemaining => 'Left';

  @override
  String get envelopes_totalSpent => 'Spent';

  @override
  String get envelopes_unarchive => 'Restore';

  @override
  String get envelopes_unarchived => 'Envelope restored.';

  @override
  String get envelopes_updated => 'Envelope saved.';

  @override
  String get error_account_archived =>
      'That account is archived, so nothing new can be recorded against it. Restore it first — what\'s already recorded is kept.';

  @override
  String get error_account_currency_immutable =>
      'This account\'s currency cannot be changed now that it has transactions. The amounts already recorded would mean something different.';

  @override
  String get error_account_not_empty =>
      'This account has transactions recorded against it, so it cannot be deleted. Archive it instead — it keeps its history and disappears from your lists.';

  @override
  String get error_asset_debt_taken =>
      'That debt already secures another asset. A debt can secure one asset.';

  @override
  String get error_asset_limit_reached =>
      'This household has as many assets, or this asset as many values, as one household can hold. Delete one first.';

  @override
  String get error_authentication_failed => 'The email address or password is not right.';

  @override
  String get error_bill_inactive =>
      'This bill is retired, so nothing new can be recorded against it. Restore it first — what was already recorded is kept.';

  @override
  String get error_bill_name_taken => 'You already have a bill with that name.';

  @override
  String get error_bill_payment_linked =>
      'This payment is linked to a transaction that isn\'t only the bill\'s — a check-in\'s charge, or one half of a transfer — so it can\'t be moved or changed from here. Mark the bill due first, then record the payment again.';

  @override
  String get error_card_has_debt =>
      'This card\'s balance is already tracked by a debt in your plan, and a second one would count its payments twice. Remove the other debt first.';

  @override
  String get error_card_in_debt_plan => 'This card is already in your debt plan.';

  @override
  String get error_card_item_paid =>
      'A payment has already paid this. Undo the payment on the card\'s page first.';

  @override
  String get error_card_payment_allocated =>
      'This payment has paid items on a card. Undo it on the card\'s page instead.';

  @override
  String get error_card_payment_has_effects =>
      'This card payment has already updated your debt plan or marked a bill paid, so its amount and date can\'t change. Undo it on the card\'s page and pay again.';

  @override
  String get error_charge_rule_limit_reached =>
      'This household has as many bill mappings as it can hold. Unmap one on Budget first.';

  @override
  String get error_check_in_completed =>
      'This check-in is already done. A finished check-in can\'t be changed.';

  @override
  String get error_check_in_draft_open =>
      'There\'s already an unfinished check-in for another week. Finish or discard it first.';

  @override
  String get error_check_in_incomplete =>
      'Choose where this week\'s surplus goes before you finish.';

  @override
  String get error_check_in_stale =>
      'Something changed while you were answering, so nothing was recorded. Look the week over and finish again.';

  @override
  String get error_check_in_week_out_of_range =>
      'That week is too far back or too far ahead for a check-in.';

  @override
  String get error_conflict =>
      'That conflicts with a change made elsewhere. Reload the page and try again.';

  @override
  String get error_csrf_token_required =>
      'Your session could not be verified. Reload the page and try again.';

  @override
  String get error_current_password_incorrect => 'The current password is not right.';

  @override
  String get error_debt_balance_from_account =>
      'This card\'s balance comes from its transactions. Pay it, or log interest, from the card\'s page.';

  @override
  String get error_debt_paid_off => 'This debt is paid off, so its terms can\'t be changed.';

  @override
  String get error_debt_payment_from_card =>
      'This payment was logged by a card payment. Undo the card payment on the card\'s page instead.';

  @override
  String get error_envelope_limit_reached =>
      'As many envelopes repeat every month as a household can hold. Stop one repeating first.';

  @override
  String error_envelope_missing_in_month(String envelope, String month) {
    return '$envelope has no envelope in $month. Take this out of the envelope first, or add one to $month.';
  }

  @override
  String get error_envelope_period_past =>
      'A repeat can only stop from this month on. Earlier months keep their envelope.';

  @override
  String get error_forbidden => 'You do not have permission to do that.';

  @override
  String get error_generic => 'Something went wrong on our side. Try again in a moment.';

  @override
  String get error_goal_archived =>
      'This goal is archived. Restore it to set money aside or change its plan.';

  @override
  String get error_goal_currency_mismatch =>
      'That account is in a different currency from this goal, so it cannot hold it.';

  @override
  String get error_goal_limit_reached =>
      'This household has as many goals, or this goal as many records, as one household can hold. Archive or delete one first.';

  @override
  String get error_goal_name_taken =>
      'You already have a goal with this name. Choose a different one.';

  @override
  String get error_goal_plan_period_past =>
      'The plan can only change from this month on. To correct a past month, record or remove what was set aside then.';

  @override
  String get error_goal_plan_period_too_far =>
      'The plan can only change up to two years ahead. Choose an earlier month.';

  @override
  String get error_import_content_encoding_refused =>
      'That upload was compressed on the way, which Budget Owl doesn\'t accept. Reload the page and try again.';

  @override
  String get error_import_currency_mismatch =>
      'That statement is in a different currency from the account you chose.';

  @override
  String get error_import_encoding_unsupported =>
      'Budget Owl can\'t read that character set. Choose another one.';

  @override
  String get error_import_file_empty => 'That file is empty.';

  @override
  String get error_import_file_malformed => 'That file can\'t be read as a bank statement.';

  @override
  String get error_import_file_malformed_binary =>
      'That file isn\'t text. Check you chose the statement your bank exported, not a spreadsheet or a PDF.';

  @override
  String get error_import_file_malformed_compressed =>
      'That file is compressed. Unzip it and choose the statement inside.';

  @override
  String get error_import_file_malformed_dtd =>
      'That file contains a document type declaration. Bank statements don\'t need one, and Budget Owl doesn\'t read them.';

  @override
  String get error_import_file_malformed_element_too_long =>
      'One value in that file is far longer than a statement\'s.';

  @override
  String get error_import_file_malformed_encrypted =>
      'That file is password-protected. Export it again without a password.';

  @override
  String get error_import_file_malformed_header =>
      'The start of that file isn\'t a valid OFX header.';

  @override
  String get error_import_file_malformed_line_too_long =>
      'One line in that file is far longer than a statement\'s.';

  @override
  String get error_import_file_malformed_not_a_statement =>
      'That file doesn\'t contain a statement Budget Owl can read.';

  @override
  String get error_import_file_malformed_too_deep =>
      'That file is nested more deeply than any bank statement.';

  @override
  String get error_import_file_malformed_too_many_columns =>
      'That file has more columns than any statement Budget Owl reads.';

  @override
  String get error_import_file_malformed_too_many_elements =>
      'That file has more parts than any statement Budget Owl reads.';

  @override
  String get error_import_file_malformed_unclosed_quote =>
      'That file has a quote that\'s never closed, so its columns can\'t be read.';

  @override
  String get error_import_file_too_complex =>
      'That file took too long to read. Export a shorter date range and try again.';

  @override
  String get error_import_file_too_large =>
      'That file is larger than Budget Owl reads at once (5 MB). Export a shorter date range and import it in parts. If the file is smaller than that, the server in front of Budget Owl has a lower limit; ask whoever runs it.';

  @override
  String get error_import_format_mismatch =>
      'That file isn\'t in the format you chose. Check the Format setting.';

  @override
  String get error_import_multiple_accounts =>
      'That file holds statements for more than one account. Export one account at a time.';

  @override
  String get error_import_preview_stale =>
      'Your ledger changed since the preview, so nothing was imported. Preview the file again.';

  @override
  String get error_import_too_many_rows =>
      'That file has more than 10,000 transactions, the most Budget Owl reads at once. Export a shorter date range and import it in parts.';

  @override
  String get error_income_deposit_linked =>
      'This paycheck\'s deposit is linked elsewhere. Undo the paycheck, then mark it received again.';

  @override
  String get error_income_name_taken => 'You already have an income source with that name.';

  @override
  String get error_income_pay_kind_required =>
      'This pay is hourly. Update the app to change it — nothing has been saved.';

  @override
  String get error_income_receipt_outside_dates =>
      'A paycheck you marked received falls outside those dates. Undo that paycheck first, then change the dates.';

  @override
  String get error_internal_error => 'Something went wrong on our side. Try again in a moment.';

  @override
  String get error_invitation_refused =>
      'An invitation could not be created for that email address.';

  @override
  String get error_invitation_requires_sign_out =>
      'You are signed in. Sign out before accepting an invitation.';

  @override
  String get error_invitation_unusable =>
      'This invitation link cannot be used. It may have expired, been used already, or been cancelled. Ask the person who invited you for a new one.';

  @override
  String get error_last_owner =>
      'A household must keep at least one owner. Make someone else an owner first.';

  @override
  String get error_malformed_request =>
      'That request could not be understood. Reload the page and try again.';

  @override
  String get error_metal_prices_off =>
      'Live metal prices are switched off on this server. Type a value instead, or ask your administrator to turn them on.';

  @override
  String error_metal_quantity_negative(String date) {
    return 'You\'d hold less than zero on $date. Check the dates and weights.';
  }

  @override
  String get error_network =>
      'Budget Owl could not be reached. Check that the server is running and that you are connected, then try again.';

  @override
  String get error_not_a_member => 'You are not a member of this household.';

  @override
  String get error_not_authenticated => 'You are not signed in. Sign in and try again.';

  @override
  String get error_not_found => 'That could not be found. It may have been removed.';

  @override
  String get error_not_instance_admin =>
      'Only the person who administers this instance can do that. On a self-hosted Budget Owl that is whoever set it up.';

  @override
  String get error_own_role_unchangeable => 'Nobody can change their own role. Ask another owner.';

  @override
  String get error_owner_only => 'Only an owner of the household can do that.';

  @override
  String get error_password_login_locked =>
      'Email and password sign-in cannot be turned off yet. An owner has to complete a sign-in through your provider first, which proves the new way in works before the old one is hidden.';

  @override
  String get error_password_unacceptable => 'That password cannot be used. Choose a different one.';

  @override
  String get error_password_unacceptable_breached =>
      'That password appears on a list of commonly used passwords. Choose a different one.';

  @override
  String error_password_unacceptable_too_long(String maximumBytes) {
    return 'That password is too long. Use at most $maximumBytes bytes.';
  }

  @override
  String error_password_unacceptable_too_short(String minimumLength) {
    return 'That password is too short. Use at least $minimumLength characters.';
  }

  @override
  String get error_past_balance_limit_reached =>
      'This debt already has the most old statements it can keep. Remove one to add another.';

  @override
  String get error_payee_rule_limit_reached =>
      'This household has as many payee rules as it can hold. Remove one on the categories page first.';

  @override
  String get error_planned_extra_amount_required =>
      'Enter an amount: the debt you chose is in a different currency.';

  @override
  String get error_planned_extra_has_payments =>
      'Payments are counted toward this planned extra, so it can\'t be changed that way.';

  @override
  String get error_planned_extra_has_payments_below_paid =>
      'Payments are counted toward this planned extra, so it can\'t be less than what is paid.';

  @override
  String get error_planned_extra_has_payments_has_payments =>
      'Payments are counted toward this planned extra, so it can\'t move to another month or another debt.';

  @override
  String get error_planned_extra_limit_reached =>
      'You have as many planned extras as Budget Owl keeps (600). Delete some old ones to add more.';

  @override
  String get error_planned_extra_link_invalid =>
      'That payment can\'t count toward that planned extra.';

  @override
  String get error_planned_extra_link_invalid_currency_differs =>
      'That planned extra is in a different currency from this debt.';

  @override
  String get error_planned_extra_link_invalid_exceeds_planned_extra =>
      'That is more than is left of the planned extra.';

  @override
  String get error_planned_extra_link_invalid_month_differs =>
      'A payment can only count toward a planned extra for the month it is dated in.';

  @override
  String get error_planned_extra_link_invalid_other_debt =>
      'That planned extra is for a different debt.';

  @override
  String get error_planned_extra_link_invalid_part_exceeds_payment =>
      'The part that counts toward the planned extra can\'t be more than the payment.';

  @override
  String get error_planned_extra_month_past =>
      'A planned extra has to be for this month or a later one.';

  @override
  String error_rate_limited(String minutes) {
    return 'Too many attempts. Wait $minutes and try again.';
  }

  @override
  String get error_read_only_role => 'Your role in this household is read-only.';

  @override
  String get error_record_busy =>
      'Someone else is changing this right now. Nothing has been saved — try again in a moment.';

  @override
  String error_reference(String id) {
    return 'Reference: $id';
  }

  @override
  String get error_report_range_invalid =>
      'That range of months doesn\'t work. Choose a start month on or before the end month.';

  @override
  String error_report_range_too_long(String maximumMonths) {
    return 'Insights can show at most $maximumMonths months at a time.';
  }

  @override
  String get error_scenario_change_exists => 'This item already has a change. Edit that one.';

  @override
  String get error_scenario_change_limit_reached =>
      'This scenario has 100 changes, the most it keeps.';

  @override
  String get error_scenario_change_not_applicable =>
      'This change can\'t be applied. Its item is gone or unreadable.';

  @override
  String get error_scenario_limit_reached =>
      'You have 10 scenarios, the most Budget Owl keeps. Delete one first.';

  @override
  String get error_scenario_name_taken => 'You already have a scenario with that name.';

  @override
  String get error_setup_already_complete =>
      'This instance has already been set up. Sign in instead.';

  @override
  String get error_stale_version =>
      'Somebody else changed this while you were editing it. Nothing has been saved.';

  @override
  String get error_terms_first_row_required =>
      'The first terms have always applied, so they stay. Remove a later change instead.';

  @override
  String get error_transaction_recorded_by_bill =>
      'A bill payment recorded this transaction, so it already counts as that bill. It can\'t go in an envelope as well.';

  @override
  String get error_transaction_recorded_by_income =>
      'A paycheck recorded this deposit, so it already counts as that paycheck. It can\'t be linked to anything else.';

  @override
  String get error_transfer_leg_in_envelope =>
      'One of these rows is logged against an envelope. Moving money between your own accounts isn\'t spending, so take it out of the envelope first, then pair the rows.';

  @override
  String get error_transfer_leg_not_separate =>
      'This is one half of a transfer, and the two halves are always changed together. Edit or delete the transfer itself.';

  @override
  String get error_transfer_leg_pays_bill =>
      'One of these rows is a bill\'s payment. Moving money between your own accounts isn\'t paying a bill, so a row can\'t be both.';

  @override
  String get error_transfer_pair_mismatch => 'Those two rows can\'t be one transfer.';

  @override
  String get error_transfer_pair_mismatch_amounts_differ =>
      'The two amounts aren\'t equal. In one currency, what left one account has to be what arrived in the other.';

  @override
  String get error_transfer_pair_mismatch_same_account =>
      'Both rows are in the same account. A transfer moves money between two different accounts.';

  @override
  String get error_transfer_pair_mismatch_same_sign =>
      'Both rows went the same way. A transfer needs money leaving one account and arriving in the other.';

  @override
  String get error_validation_failed =>
      'Some of what you entered is not valid. Check the highlighted fields.';

  @override
  String get error_validation_failed_card_count => 'A card payment covers one to five cards.';

  @override
  String get error_validation_failed_currency_mismatch =>
      'The currencies don\'t match, so nothing was saved. No exchange rate is guessed.';

  @override
  String get error_validation_failed_duplicate_card =>
      'Each card can only be in a payment once. Remove the repeat, or add its amounts together.';

  @override
  String get error_validation_failed_goal_not_kept_in_an_account =>
      'This goal isn\'t kept in an account, so there is nowhere to move the money to. Choose the account it is kept in on the goal first.';

  @override
  String get error_validation_failed_items_exceed_amount =>
      'The ticked items come to more than the amount.';

  @override
  String get error_validation_failed_no_account =>
      'This income has no account to add the deposit to. Untick the box, or set an account first.';

  @override
  String get error_validation_failed_not_a_card =>
      'That account isn\'t a credit card. Only a card has a limit, a statement day, a due day and an APR, and only a card can be paid this way.';

  @override
  String get error_validation_failed_not_a_card_item => 'That isn\'t spending on this card.';

  @override
  String get error_validation_failed_one_or_the_other =>
      'Add the deposit or link a transaction, not both.';

  @override
  String get error_validation_failed_pay_the_card =>
      'This bill pays off a credit card, so it is paid by paying the card. Use Pay a card on the Transactions page.';

  @override
  String get error_validation_failed_same_account => 'A card can\'t be paid from itself.';

  @override
  String get error_validation_failed_source_is_card =>
      'A card can\'t be paid from a card. Choose a bank or cash account.';

  @override
  String get error_validation_failed_withdrawal =>
      'Money taken out of a goal isn\'t recorded from an account.';

  @override
  String get goals_add => 'Add a goal';

  @override
  String get goals_archive_action => 'Archive';

  @override
  String get goals_archive_body =>
      'Its history stays, and it stops being part of the month\'s plan. Anything it planned or recorded this month stops coming off what\'s left to spend, so that figure goes up.';

  @override
  String get goals_archive_confirm => 'Archive';

  @override
  String get goals_archive_done => 'The goal is archived.';

  @override
  String goals_archive_heading(String name) {
    return 'Archive $name?';
  }

  @override
  String get goals_archived_body =>
      'An archived goal keeps its history but is no longer part of the month\'s plan, so nothing it planned or recorded comes off what\'s left to spend.';

  @override
  String get goals_archived_heading => 'Archived goals';

  @override
  String get goals_archived_hide => 'Hide archived goals';

  @override
  String get goals_archived_show => 'Show archived goals';

  @override
  String get goals_archivedTag => 'Archived';

  @override
  String get goals_back => '← All goals';

  @override
  String get goals_backToAll => 'Back to all goals';

  @override
  String get goals_contribute_amount => 'Amount';

  @override
  String get goals_contribute_date => 'Date';

  @override
  String goals_contribute_earmark(String account) {
    return 'The money is already in $account, so nothing moves.';
  }

  @override
  String get goals_contribute_from => 'From';

  @override
  String goals_contribute_fromHint(String account) {
    return 'Records the transfer into $account too. Choose $account itself when the money is already there.';
  }

  @override
  String get goals_contribute_inSave => 'Set aside';

  @override
  String goals_contribute_inTitle(String name) {
    return 'Set money aside for $name';
  }

  @override
  String get goals_contribute_noLedger =>
      'This records it against the goal only. Nothing is added to or taken from any account — move the money at your bank as usual.';

  @override
  String get goals_contribute_note => 'Note (optional)';

  @override
  String get goals_contribute_outSave => 'Take out';

  @override
  String goals_contribute_outTitle(String name) {
    return 'Take money out of $name';
  }

  @override
  String goals_contribute_prefilled(String month, String amount) {
    return 'Filled in with what is still to come for $month: $amount. Change it for a top-up.';
  }

  @override
  String get goals_contribute_recordedIn => 'Money set aside.';

  @override
  String get goals_contribute_recordedOut => 'Money taken out.';

  @override
  String get goals_countsTowardsLeft =>
      'Each goal\'s monthly amount is taken off what\'s left to spend this month, on Budget. It counts in full whether or not you have set it aside yet.';

  @override
  String goals_created(String name) {
    return '$name is added.';
  }

  @override
  String goals_currencyGroup(String currency) {
    return 'Goals in $currency';
  }

  @override
  String get goals_delete_action => 'Delete';

  @override
  String get goals_delete_body =>
      'This deletes the goal, its plan and everything recorded against it, permanently. No transaction is touched. To keep the history, archive it instead.';

  @override
  String get goals_delete_confirm => 'Delete permanently';

  @override
  String goals_delete_heading(String name) {
    return 'Delete $name permanently?';
  }

  @override
  String goals_detail_accountBalance(String account, String amount) {
    return '$account has $amount. That is the account\'s balance, not this goal\'s.';
  }

  @override
  String get goals_detail_actions => 'Actions';

  @override
  String goals_detail_alreadySaved(String amount) {
    return 'Already saved when you started tracking it: $amount';
  }

  @override
  String get goals_detail_amount => 'Amount';

  @override
  String goals_detail_by(String month) {
    return 'By $month';
  }

  @override
  String get goals_detail_date => 'Date';

  @override
  String get goals_detail_exactly => 'Reached, exactly.';

  @override
  String get goals_detail_history => 'History';

  @override
  String get goals_detail_historyCaption =>
      'Money set aside for this goal and taken out of it, newest first.';

  @override
  String goals_detail_keptIn(String account) {
    return 'Kept in $account';
  }

  @override
  String goals_detail_monthly(String amount, String month) {
    return '$amount a month in $month.';
  }

  @override
  String get goals_detail_noHistory => 'Nothing recorded yet.';

  @override
  String get goals_detail_noMonth => 'No target month';

  @override
  String get goals_detail_note => 'Note';

  @override
  String goals_detail_over(String amount) {
    return 'Reached, with $amount more than the target.';
  }

  @override
  String get goals_detail_plan => 'The plan';

  @override
  String get goals_detail_progress => 'How far along';

  @override
  String get goals_detail_remove => 'Remove';

  @override
  String get goals_detail_showMore => 'Show more';

  @override
  String goals_detail_step(String amount, String month) {
    return '$amount a month from $month.';
  }

  @override
  String goals_detail_thisMonth(String month, String planned, String recorded) {
    return 'For $month: $planned planned, $recorded recorded so far.';
  }

  @override
  String goals_detail_toGo(String amount) {
    return '$amount to go.';
  }

  @override
  String get goals_detail_withdrawal => 'Withdrawal';

  @override
  String get goals_dialog_addTitle => 'Add a goal';

  @override
  String get goals_dialog_editTitle => 'Edit goal';

  @override
  String get goals_empty_body =>
      'A goal is money you put aside for something — an emergency fund, a trip, a deposit. Give it a name and how much it needs, with a month if you have one, and see it fill up.';

  @override
  String get goals_empty_heading => 'Nothing you are saving for yet';

  @override
  String get goals_emptyReadOnly =>
      'Your role is read-only, so goals are added by an owner or a member.';

  @override
  String get goals_field_account => 'Where it is kept (optional)';

  @override
  String get goals_field_accountHint =>
      'For your reference. The goal\'s figure comes from what you record here, because one account often holds several goals.';

  @override
  String get goals_field_alreadySaved => 'Already saved (optional)';

  @override
  String get goals_field_alreadySavedHint =>
      'Money you had already put by before you started tracking it. It counts towards the goal and never towards any month\'s left-over figure.';

  @override
  String get goals_field_currency => 'Currency';

  @override
  String goals_field_currencyDefault(String currency) {
    return 'Your household\'s currency ($currency)';
  }

  @override
  String get goals_field_currencyHint =>
      'Fixed once the goal is added. A goal kept in an account is in that account\'s currency.';

  @override
  String get goals_field_month => 'Month you want it by (optional)';

  @override
  String get goals_field_monthHint =>
      'Leave it empty for a goal with no date, like an emergency fund.';

  @override
  String get goals_field_monthly => 'Each month (optional)';

  @override
  String get goals_field_monthlyHint =>
      'What you plan to set aside every month, from this month. It comes off what\'s left to spend.';

  @override
  String get goals_field_name => 'What it is for';

  @override
  String get goals_field_noAccount => 'Nowhere in particular';

  @override
  String get goals_field_target => 'How much it needs';

  @override
  String get goals_lede =>
      'Money you are putting aside for something. What you plan to set aside each month comes off what\'s left to spend.';

  @override
  String get goals_listLabel => 'Your goals';

  @override
  String get goals_noInterest => 'This assumes no interest or growth: a goal is what you put in.';

  @override
  String get goals_open => 'Open →';

  @override
  String goals_openNamed(String name) {
    return 'Open $name';
  }

  @override
  String get goals_openTrail => 'Open ›';

  @override
  String get goals_overdueTag => 'Overdue';

  @override
  String get goals_plan_amount => 'Each month';

  @override
  String get goals_plan_amountHint => 'Zero pauses the goal.';

  @override
  String get goals_plan_change => 'Change';

  @override
  String get goals_plan_from => 'Starting';

  @override
  String goals_plan_fromNext(String month) {
    return 'Next month, $month';
  }

  @override
  String goals_plan_fromThis(String month) {
    return 'This month, $month';
  }

  @override
  String get goals_plan_save => 'Save the plan';

  @override
  String goals_plan_saved(String month) {
    return 'The plan is changed from $month.';
  }

  @override
  String goals_plan_thisMonthUnchanged(String month) {
    return '$month stays as it is. The new amount applies from the month after.';
  }

  @override
  String goals_plan_title(String name) {
    return 'Change the plan for $name';
  }

  @override
  String get goals_previewUnavailable =>
      'The figures could not be worked out just now. You can still save.';

  @override
  String goals_projection_late(String monthly, String month, String count, String target) {
    return 'At $monthly a month you reach it in $month — $count months after $target.';
  }

  @override
  String goals_projection_lateOne(String monthly, String month, String target) {
    return 'At $monthly a month you reach it in $month — 1 month after $target.';
  }

  @override
  String goals_projection_onTime(String monthly, String month, String target) {
    return 'At $monthly a month you reach it in $month, in time for $target.';
  }

  @override
  String goals_projection_overdue(String target) {
    return 'Overdue since $target.';
  }

  @override
  String goals_projection_overdueReaches(String target, String monthly, String month) {
    return 'Overdue since $target — at $monthly a month you reach it in $month.';
  }

  @override
  String goals_projection_planLate(String month, String count, String target) {
    return 'Keeping to its plan, you reach it in $month — $count months after $target.';
  }

  @override
  String goals_projection_planLateOne(String month, String target) {
    return 'Keeping to its plan, you reach it in $month — 1 month after $target.';
  }

  @override
  String goals_projection_planOnTime(String month, String target) {
    return 'Keeping to its plan, you reach it in $month, in time for $target.';
  }

  @override
  String goals_projection_planOverdueReaches(String target, String month) {
    return 'Overdue since $target — keeping to its plan, you reach it in $month.';
  }

  @override
  String goals_projection_planReaches(String month) {
    return 'Keeping to its plan, you reach it in $month.';
  }

  @override
  String goals_projection_reaches(String monthly, String month) {
    return 'At $monthly a month you reach it in $month.';
  }

  @override
  String goals_projection_required(String amount, String target) {
    return '$amount a month gets you there by $target.';
  }

  @override
  String get goals_reachedTag => 'Reached';

  @override
  String goals_reason_beyondHorizon(String monthly) {
    return 'At $monthly a month it is more than fifty years away.';
  }

  @override
  String get goals_reason_noContribution => 'No monthly amount set.';

  @override
  String get goals_reason_noTargetMonth => 'There is no target month.';

  @override
  String goals_reason_notReachable(String target) {
    return 'This month started with the goal reached, so this month\'s plan no longer counts. Record the rest directly to make $target.';
  }

  @override
  String get goals_reason_reached => 'Reached.';

  @override
  String get goals_reason_targetMonthPassed => 'The month you picked has passed.';

  @override
  String get goals_removeContribution_body =>
      'The goal\'s figure changes to match. Nothing in any account is touched.';

  @override
  String get goals_removeContribution_confirm => 'Remove';

  @override
  String get goals_removeContribution_done => 'Removed.';

  @override
  String goals_removeContribution_heading(String name) {
    return 'Remove this from $name?';
  }

  @override
  String get goals_removeContribution_recordedBody =>
      'The goal\'s figure changes to match, and the transfer recorded with it is deleted too, so both accounts go back to what they were.';

  @override
  String get goals_required_beyondHorizon =>
      'The month you picked is more than fifty years away, so there is no monthly figure for it.';

  @override
  String get goals_required_noContribution => 'Set a monthly amount to see when you get there.';

  @override
  String get goals_required_noTargetMonth =>
      'There is no target month, so there is no monthly figure to aim for.';

  @override
  String get goals_required_targetMonthPassed =>
      'The month you picked has passed, so there is no monthly figure to reach it by then.';

  @override
  String goals_row_nameAndMonth(String name, String month) {
    return '$name, $month';
  }

  @override
  String goals_row_savedOf(String saved, String target) {
    return '$saved of $target';
  }

  @override
  String get goals_setAside => 'Set money aside';

  @override
  String get goals_takeOut => 'Take money out';

  @override
  String get goals_title => 'Goals';

  @override
  String get goals_unarchive => 'Restore';

  @override
  String get goals_unarchived => 'The goal is restored, and is part of the month\'s plan again.';

  @override
  String get goals_updated => 'The goal is updated.';

  @override
  String home_accounts_all(String count) {
    return 'All accounts ($count)';
  }

  @override
  String get home_accounts_empty => 'No accounts yet';

  @override
  String get home_accounts_heading => 'Accounts';

  @override
  String get home_comingUp_dueToday => 'Due today';

  @override
  String get home_comingUp_dueTomorrow => 'Due tomorrow';

  @override
  String get home_comingUp_empty => 'Nothing due in the next two weeks';

  @override
  String get home_comingUp_heading => 'Coming up';

  @override
  String home_comingUp_inDays(String count) {
    return 'In $count days';
  }

  @override
  String get home_comingUp_today => 'Today';

  @override
  String get home_comingUp_tomorrow => 'Tomorrow';

  @override
  String home_debt_count(String count) {
    return '$count debts';
  }

  @override
  String get home_debt_countOne => '1 debt';

  @override
  String get home_debt_heading => 'Debt';

  @override
  String home_debt_otherCurrencies(String count) {
    return 'and debts in $count other currencies';
  }

  @override
  String get home_debt_otherCurrencyOne => 'and debts in 1 other currency';

  @override
  String get home_debt_owed => 'owed';

  @override
  String home_debt_owedAmount(String owed) {
    return '$owed owed';
  }

  @override
  String get home_debt_seePlan => 'See the plan';

  @override
  String home_envelopes_all(String count) {
    return 'All envelopes ($count)';
  }

  @override
  String home_envelopes_empty(String month) {
    return 'No envelopes for $month';
  }

  @override
  String get home_envelopes_heading => 'Envelopes';

  @override
  String home_envelopes_leftOf(String left, String amount) {
    return '$left left of $amount';
  }

  @override
  String home_envelopes_overBy(String amount) {
    return 'Over by $amount';
  }

  @override
  String get home_failed => 'Couldn\'t load this.';

  @override
  String home_goals_all(String count) {
    return 'All goals ($count)';
  }

  @override
  String get home_goals_empty => 'No goals yet';

  @override
  String get home_goals_heading => 'Goals';

  @override
  String home_heading(String month, String day, String days) {
    return '$month · day $day of $days';
  }

  @override
  String home_left_empty(String month) {
    return 'Nothing planned for $month yet';
  }

  @override
  String get home_left_heading => 'What\'s left';

  @override
  String home_left_stillToPay(String outstanding, String bills) {
    return '$outstanding of $bills still to pay';
  }

  @override
  String get home_netWorth_heading => 'Net worth';

  @override
  String home_netWorth_parts(String assets, String accounts, String debts) {
    return 'Assets $assets · accounts $accounts · debts $debts';
  }

  @override
  String home_netWorth_sparkline(String from, String fromMonth, String to, String toMonth) {
    return 'Net worth over the past year: $from in $fromMonth to $to in $toMonth';
  }

  @override
  String home_openCard(String name) {
    return 'Open $name';
  }

  @override
  String get household_baseCurrency => 'Base currency';

  @override
  String get household_baseCurrencyHint =>
      'Totals are shown in this currency unless a member chooses another in their preferences.';

  @override
  String get household_detailsHeading => 'Details';

  @override
  String get household_lede =>
      'The household is the shared pot of money everyone here sees. This instance holds one.';

  @override
  String get household_name => 'Household name';

  @override
  String get household_ownerOnlyEdit => 'Only an owner can change these.';

  @override
  String get household_saved => 'Household saved.';

  @override
  String get household_title => 'Household';

  @override
  String get import_account => 'Account';

  @override
  String import_accountDiffers(String account) {
    return 'This file looks like it belongs to a different account from $account. Check you chose the right one before importing.';
  }

  @override
  String get import_another => 'Import another file';

  @override
  String get import_attention => 'Needs a look';

  @override
  String get import_attentionTruncated =>
      'There are more than are shown here. The counts above include all of them.';

  @override
  String get import_balanceAfter => 'After this import';

  @override
  String get import_balanceAfterWithSuspected => 'If you include every one that looks typed';

  @override
  String get import_balanceDiffers =>
      'Those two differ. That\'s usual when your opening balance or older transactions in Budget Owl don\'t match the bank\'s. Worth checking before you rely on either.';

  @override
  String get import_balanceMatches => 'They match.';

  @override
  String get import_balanceNow => 'Balance in Budget Owl now';

  @override
  String import_bankSays(String bank, String after) {
    return 'Your bank says the balance is $bank. After this import, Budget Owl will say $after.';
  }

  @override
  String get import_card_addPart => 'Add a card';

  @override
  String get import_card_addsUp => 'The parts add up.';

  @override
  String import_card_legend(String amount, String date) {
    return 'Card payment, $amount on $date: which card?';
  }

  @override
  String get import_card_notCard => 'Not a card payment';

  @override
  String import_card_pairLegend(String account, String date) {
    return 'Payment from $account on $date: same payment?';
  }

  @override
  String get import_card_pairNo => 'Not the same';

  @override
  String import_card_pairWith(String card, String date) {
    return 'Same payment as the one on $card on $date';
  }

  @override
  String get import_card_pairYes => 'Same payment';

  @override
  String import_card_partAmount(String n) {
    return 'Amount for part $n';
  }

  @override
  String import_card_partCard(String n) {
    return 'Card for part $n';
  }

  @override
  String import_card_remaining(String amount) {
    return 'Left to assign: $amount';
  }

  @override
  String get import_card_removePart => 'Remove part';

  @override
  String get import_card_split => 'Split across cards';

  @override
  String get import_card_suggested => 'suggested';

  @override
  String get import_cards_heading => 'Card payments';

  @override
  String get import_cards_intro =>
      'These look like payments to a card. Choose where each one goes.';

  @override
  String get import_cards_truncated =>
      'Only the first 500 card payments are asked about. The rest import as ordinary rows.';

  @override
  String import_cards_unresolved(String count) {
    return 'Answer $count more to import.';
  }

  @override
  String get import_cellSays => 'It says:';

  @override
  String get import_charset => 'Character set';

  @override
  String get import_charsetAuto => 'Work it out from the file';

  @override
  String get import_charsetHint =>
      'The file doesn\'t say which character set it uses. Choose the one where names and accents read correctly.';

  @override
  String get import_charsetQuestion => 'Does this text look right?';

  @override
  String import_charsetSamples(String charset) {
    return 'Read as $charset';
  }

  @override
  String get import_chooseAccount => 'Choose an account';

  @override
  String get import_chooseFile => 'Choose a file';

  @override
  String get import_chooseFormat => 'Choose a format';

  @override
  String import_chosenFile(String size) {
    return 'Selected: $size.';
  }

  @override
  String import_column(String number) {
    return 'Column $number';
  }

  @override
  String import_columnLabelled(String number, String label) {
    return 'Column $number · $label';
  }

  @override
  String import_columnRole(String number) {
    return 'What column $number holds';
  }

  @override
  String get import_columns => 'Columns';

  @override
  String get import_columnsCaption => 'The first rows of your file, with what each column holds';

  @override
  String get import_committing => 'Importing…';

  @override
  String import_confirm(String count, String account) {
    return 'Import $count transactions into $account';
  }

  @override
  String get import_count_duplicate => 'Already in your ledger';

  @override
  String get import_count_new => 'New';

  @override
  String get import_count_suspected => 'Look like ones you typed';

  @override
  String get import_count_unreadable => 'Couldn\'t be read';

  @override
  String get import_count_zero => 'For zero, skipped';

  @override
  String get import_dateFormat => 'Date format';

  @override
  String get import_dateFormat_compact => 'Year, month and day together (20260803)';

  @override
  String get import_dateFormat_dmy => 'Day/month/year (3/8/2026)';

  @override
  String get import_dateFormat_dmyDashes => 'Day-month-year (03-08-2026)';

  @override
  String get import_dateFormat_dmyDots => 'Day.month.year (03.08.2026)';

  @override
  String get import_dateFormat_dmyPadded => 'Day/month/year (03/08/2026)';

  @override
  String get import_dateFormat_dmyShort => 'Day/month/two-digit year (3/8/26)';

  @override
  String get import_dateFormat_mdy => 'Month/day/year (8/3/2026)';

  @override
  String get import_dateFormat_mdyPadded => 'Month/day/year (08/03/2026)';

  @override
  String get import_dateFormat_mdyQuicken => 'Quicken style (8/3\'26)';

  @override
  String get import_dateFormat_mdyShort => 'Month/day/two-digit year (8/3/26)';

  @override
  String get import_dateFormat_ymd => 'Year-month-day (2026-08-03)';

  @override
  String get import_dateFormatAmbiguous =>
      'The dates in this file can be read more than one way. Choose how your bank writes them.';

  @override
  String get import_dateFormatChoose => 'Choose a date format';

  @override
  String get import_dateFormatHint => 'Choose how your bank writes dates.';

  @override
  String import_dateRange(String from, String to) {
    return '$from to $to';
  }

  @override
  String get import_dates => 'Statement dates';

  @override
  String get import_decimal_comma => 'A comma (1,50)';

  @override
  String get import_decimal_dot => 'A dot (1.50)';

  @override
  String get import_decimalSeparator => 'Decimal separator';

  @override
  String get import_delimiter => 'Columns are separated by';

  @override
  String get import_delimiter_comma => 'Commas';

  @override
  String get import_delimiter_pipe => 'Vertical bars';

  @override
  String get import_delimiter_semicolon => 'Semicolons';

  @override
  String get import_delimiter_tab => 'Tabs';

  @override
  String get import_directionIn => 'Text that means money in';

  @override
  String get import_directionOut => 'Text that means money out';

  @override
  String import_done(String count, String account) {
    return 'Imported $count transactions into $account.';
  }

  @override
  String import_doneAdopted(String count) {
    return 'Matched to rows you\'d recorded: $count.';
  }

  @override
  String import_doneCardPayments(String count) {
    return 'Card payments recorded: $count.';
  }

  @override
  String get import_doneDetail => 'They\'re in Needs a category, ready for you to sort.';

  @override
  String get import_dropHint => 'Or drop the file onto this box.';

  @override
  String get import_duplicatesIntro =>
      'Already in your ledger from an earlier import, so they\'re skipped.';

  @override
  String get import_excludeAll => 'Leave all out';

  @override
  String get import_file => 'Statement file';

  @override
  String get import_fileHint =>
      'OFX, QFX, QIF or CSV, up to 5 MB. It is read by your own Budget Owl server and isn\'t kept after the import.';

  @override
  String get import_format => 'Format';

  @override
  String get import_format_CSV => 'CSV (a spreadsheet export)';

  @override
  String get import_format_OFX => 'OFX or QFX';

  @override
  String get import_format_QIF => 'QIF';

  @override
  String get import_formatHint =>
      'Picked from the file\'s name. Change it if that\'s wrong; the file is checked either way.';

  @override
  String get import_goToAccounts => 'Go to accounts';

  @override
  String get import_grouping_apostrophe => 'An apostrophe (1\'000)';

  @override
  String get import_grouping_comma => 'A comma (1,000)';

  @override
  String get import_grouping_dot => 'A dot (1.000)';

  @override
  String get import_grouping_narrow => 'A narrow space';

  @override
  String get import_grouping_nbsp => 'A non-breaking space';

  @override
  String get import_grouping_none => 'None';

  @override
  String get import_grouping_space => 'A space (1 000)';

  @override
  String get import_groupingSeparator => 'Thousands separator';

  @override
  String get import_headerRow => 'Header row';

  @override
  String get import_headerRowHint => 'Which line holds the column names. 0 if the file has none.';

  @override
  String get import_history => 'Recent imports';

  @override
  String import_historyCounts(
    String imported,
    String duplicate,
    String excluded,
    String unreadable,
  ) {
    return '$imported added · $duplicate already there · $excluded left out · $unreadable unreadable';
  }

  @override
  String get import_historyEmpty => 'Nothing imported yet.';

  @override
  String get import_historyNothingLeft => 'Nothing left to undo';

  @override
  String import_historyRow(String account, String format, String date) {
    return '$account · $format · $date';
  }

  @override
  String get import_historyUndo => 'Undo';

  @override
  String get import_identical => 'Identical rows';

  @override
  String import_identicalCount(String count) {
    return '× $count';
  }

  @override
  String get import_identicalIntro =>
      'These rows are exactly alike, which is normal (two coffees on one day). Each one is imported.';

  @override
  String get import_include => 'Include';

  @override
  String get import_includeAll => 'Include all';

  @override
  String import_kilobytes(String count) {
    return '$count kB';
  }

  @override
  String get import_lede =>
      'Bring in transactions from a file your bank exported. You\'ll see exactly what will be added before anything is.';

  @override
  String import_line(String row) {
    return 'Line $row';
  }

  @override
  String import_lineColumn(String row, String column) {
    return 'Line $row, column $column';
  }

  @override
  String get import_mappingChanged =>
      'This file\'s columns aren\'t the same as the last file you imported into this account. Check the settings before you update the preview.';

  @override
  String get import_mappingSaved => 'These are the settings you saved for this account.';

  @override
  String get import_mappingSuggested =>
      'Budget Owl guessed these settings from the file. Check them, then update the preview.';

  @override
  String get import_moneyIn => 'Money in';

  @override
  String get import_moneyOut_columns => 'A separate column';

  @override
  String get import_moneyOut_negative => 'A negative amount';

  @override
  String get import_moneyOut_positive => 'A positive amount (flip the signs)';

  @override
  String get import_moneyOutAs => 'Money out appears as';

  @override
  String get import_moneyOutColumnsHint =>
      'Mark the columns below as Money out and Money in, or as In or out.';

  @override
  String get import_moneyOutTotal => 'Money out';

  @override
  String get import_noAccountsBody =>
      'An import needs an account to put the transactions in. Add one first.';

  @override
  String get import_nothingNew => 'There\'s nothing new to add from this file.';

  @override
  String get import_nothingWritten => 'Nothing is added until you confirm.';

  @override
  String get import_outOfDate =>
      'You have changed how the file is read. Update the preview to see what that does before you import.';

  @override
  String get import_preview => 'Preview the import';

  @override
  String get import_readFailed => 'Your browser couldn\'t open that file. Try choosing it again.';

  @override
  String get import_readFailedPhone =>
      'This phone couldn\'t open that file. Try choosing it again.';

  @override
  String get import_ready => 'Preview ready.';

  @override
  String import_resembles(String date) {
    return 'Looks like the one already in your ledger on $date.';
  }

  @override
  String get import_reusedIdentifier =>
      'Your bank\'s file used the same reference for more than one transaction, so Budget Owl told them apart by date, amount and payee instead.';

  @override
  String get import_role_AMOUNT => 'Amount';

  @override
  String get import_role_CREDIT => 'Money in';

  @override
  String get import_role_CURRENCY => 'Currency';

  @override
  String get import_role_DATE => 'Date';

  @override
  String get import_role_DEBIT => 'Money out';

  @override
  String get import_role_DIRECTION => 'In or out';

  @override
  String get import_role_NOTE => 'Note';

  @override
  String get import_role_PAYEE => 'Payee';

  @override
  String get import_role_REFERENCE => 'Reference';

  @override
  String get import_role_none => 'Not used';

  @override
  String get import_row_row_amount_too_large => 'The amount is larger than Budget Owl records.';

  @override
  String get import_row_row_amount_too_precise => 'The amount has more than four decimal places.';

  @override
  String get import_row_row_amount_unreadable => 'The amount can\'t be read.';

  @override
  String get import_row_row_columns_short => 'It has fewer columns than the rows around it.';

  @override
  String get import_row_row_currency_mismatch => 'It\'s in a different currency from the account.';

  @override
  String get import_row_row_date_ambiguous => 'The date can be read more than one way.';

  @override
  String get import_row_row_date_out_of_range => 'The date is too far in the past or the future.';

  @override
  String get import_row_row_date_unreadable => 'The date can\'t be read.';

  @override
  String get import_row_row_entity_unknown =>
      'It contains a character code Budget Owl doesn\'t recognise.';

  @override
  String get import_row_row_missing_field => 'It\'s missing a date or an amount.';

  @override
  String get import_row_unknown => 'It can\'t be read.';

  @override
  String get import_same_NEW => 'New one';

  @override
  String get import_same_SAME => 'Same one';

  @override
  String get import_same_SKIP => 'Skip';

  @override
  String get import_same_bank => 'On the statement';

  @override
  String get import_same_heading => 'Same one?';

  @override
  String get import_same_intro =>
      'These look like rows you already recorded. Anything you leave on Skip isn\'t imported.';

  @override
  String get import_same_keepsDate => 'Your row keeps its category, note and date.';

  @override
  String get import_same_legend => 'Is this the one you recorded?';

  @override
  String get import_same_notOffered =>
      'The recorded row came from a statement, so it can\'t be matched again.';

  @override
  String get import_same_recorded => 'You recorded';

  @override
  String get import_same_takesDate =>
      'Your row keeps its category and note, and takes the statement\'s date.';

  @override
  String get import_sample => 'The first rows to be added';

  @override
  String get import_saveMapping => 'Remember these settings for this account';

  @override
  String get import_saveMappingHint =>
      'Saved when you import, so the next file from this bank needs no setting up.';

  @override
  String get import_stale =>
      'Your ledger changed since this preview, so nothing was imported. This is the preview again, with what\'s there now.';

  @override
  String import_staleDuplicates(String count) {
    return '$count of these were added by somebody else a moment ago.';
  }

  @override
  String get import_startOver => 'Start over';

  @override
  String get import_stepFile => 'The file, and where it goes';

  @override
  String get import_stepMapping => 'How to read it';

  @override
  String get import_stepPreview => 'What will be added';

  @override
  String get import_summary => 'Summary';

  @override
  String get import_suspectedIntro =>
      'These look like transactions somebody already typed in, so they\'re left out unless you tick them.';

  @override
  String get import_textCut =>
      'Some payees or notes were longer than Budget Owl keeps, so they\'ve been shortened.';

  @override
  String get import_title => 'Import a statement';

  @override
  String get import_tooLarge =>
      'That file is larger than 5 MB, the most Budget Owl reads at once. Export a shorter date range from your bank and import it in parts.';

  @override
  String get import_undo => 'Undo this import';

  @override
  String get import_undoBlocked =>
      'Can\'t undo this import. A card payment it wrote has since been used to pay other items. Undo that first, then try again.';

  @override
  String get import_undoHeading => 'Undo this import?';

  @override
  String import_undoMessage(String count, String account) {
    return 'This removes the $count transactions this import added to $account. Any of them since linked to a bill, a debt payment or an envelope lose that link. Rows you have paired into a transfer stay.';
  }

  @override
  String import_undone(String count) {
    return 'Import undone. $count transactions removed.';
  }

  @override
  String get import_unreadableIntro =>
      'These lines couldn\'t be read and won\'t be imported. Fix them in the file and import it again if you need them.';

  @override
  String get import_updatePreview => 'Update preview';

  @override
  String get import_viewLedger => 'See them in the ledger';

  @override
  String get import_viewerBody =>
      'Your role in this household is read-only. An owner or a member can import a statement for you.';

  @override
  String get import_viewerHeading => 'Viewers can\'t import statements';

  @override
  String get import_working => 'Reading the file…';

  @override
  String insights_change_down(String percent) {
    return 'down $percent';
  }

  @override
  String get insights_change_downSmall => 'down less than 1%';

  @override
  String get insights_change_flat => 'flat';

  @override
  String get insights_change_new => 'new';

  @override
  String insights_change_up(String percent) {
    return 'up $percent';
  }

  @override
  String get insights_change_upSmall => 'up less than 1%';

  @override
  String get insights_chart_label => 'Income and spending by month';

  @override
  String get insights_chart_negative =>
      'A month where refunds were more than spending is drawn at zero. The table shows its real figure.';

  @override
  String get insights_coincident =>
      'Income and spending were the same every month, so they are drawn as one line.';

  @override
  String get insights_currency_label => 'Currency';

  @override
  String get insights_currency_note =>
      'Each currency is reported on its own, with no combined figure: adding them together would need an exchange rate.';

  @override
  String get insights_download => 'Download CSV';

  @override
  String get insights_downloadIncome => 'of income and spending by month';

  @override
  String insights_downloadWhere(String month) {
    return 'of where $month went';
  }

  @override
  String get insights_downloading => 'Preparing the file…';

  @override
  String insights_empty(String from, String to) {
    return 'Nothing recorded between $from and $to yet.';
  }

  @override
  String get insights_empty_link => 'Record a transaction';

  @override
  String get insights_envelopes =>
      'Insights counts the transactions in your ledger. Amounts logged straight into an envelope don\'t appear here.';

  @override
  String insights_figures_caption(String range, String currency) {
    return 'Income and spending by month, $range, in $currency.';
  }

  @override
  String get insights_figures_income => 'Income';

  @override
  String get insights_figures_kept => 'Kept';

  @override
  String get insights_figures_month => 'Month';

  @override
  String get insights_figures_show => 'Show the figures';

  @override
  String get insights_figures_spending => 'Spending';

  @override
  String get insights_figures_uncategorisedIn => 'Needs a category, in';

  @override
  String get insights_figures_uncategorisedOut => 'Needs a category, out';

  @override
  String get insights_income_heading => 'Income vs spending';

  @override
  String insights_keptLong(String amount, String month, String best) {
    return 'Kept an average of $amount a month. Best month was $month, at $best.';
  }

  @override
  String insights_keptLongPartial(String amount, String count, String month, String best) {
    return 'Kept an average of $amount a month over the $count complete months. Best month was $month, at $best.';
  }

  @override
  String insights_keptLongPartialOne(String amount, String month) {
    return 'Kept $amount in the one complete month so far, $month.';
  }

  @override
  String insights_keptShort(String amount) {
    return 'Avg kept $amount/mo';
  }

  @override
  String get insights_lede =>
      'What actually happened in your ledger, month by month. Every figure is added up from your transactions each time you open this page.';

  @override
  String get insights_legend_income => 'Income';

  @override
  String get insights_legend_spending => 'Spending';

  @override
  String insights_monthRange(String from, String to) {
    return '$from – $to';
  }

  @override
  String get insights_range_12 => '12 mo';

  @override
  String get insights_range_12_name => 'Last 12 months';

  @override
  String get insights_range_3 => '3 mo';

  @override
  String get insights_range_3_name => 'Last 3 months';

  @override
  String get insights_range_6 => '6 mo';

  @override
  String get insights_range_6_name => 'Last 6 months';

  @override
  String get insights_range_label => 'Range';

  @override
  String insights_said_income(String first, String firstMonth, String last, String lastMonth) {
    return 'Income: $first in $firstMonth, to $last in $lastMonth.';
  }

  @override
  String insights_said_spending(String first, String firstMonth, String last, String lastMonth) {
    return 'Spending: $first in $firstMonth, to $last in $lastMonth.';
  }

  @override
  String get insights_shareFailed =>
      'The share sheet could not open, so nothing was shared. Try again.';

  @override
  String insights_soFar(String month) {
    return '$month (so far)';
  }

  @override
  String insights_status_month(String month) {
    return 'Showing where $month went.';
  }

  @override
  String insights_status_range(String range) {
    return 'Showing $range.';
  }

  @override
  String get insights_title => 'Insights';

  @override
  String get insights_uncategorised_link => 'Give them a category';

  @override
  String insights_uncategorised_many_both(String count, String out, String inValue) {
    return '$count transactions need a category, so $out out and $inValue in aren\'t counted as income or spending.';
  }

  @override
  String insights_uncategorised_many_single(String count, String amount) {
    return '$count transactions need a category, so $amount isn\'t counted as income or spending.';
  }

  @override
  String insights_uncategorised_one_both(String out, String inValue) {
    return '1 transaction needs a category, so $out out and $inValue in aren\'t counted as income or spending.';
  }

  @override
  String insights_uncategorised_one_single(String amount) {
    return '1 transaction needs a category, so $amount isn\'t counted as income or spending.';
  }

  @override
  String get insights_where_archived => 'Archived';

  @override
  String insights_where_heading(String month) {
    return 'Where $month went';
  }

  @override
  String insights_where_headingSoFar(String month) {
    return 'Where $month has gone so far';
  }

  @override
  String insights_where_hideChildren(String name) {
    return 'Hide what\'s in $name';
  }

  @override
  String insights_where_list(String month) {
    return 'Spending by category in $month';
  }

  @override
  String get insights_where_navigation => 'Choose a month';

  @override
  String get insights_where_next => 'Next month';

  @override
  String insights_where_nothing(String month) {
    return 'Nothing was spent in $month.';
  }

  @override
  String get insights_where_previous => 'Previous month';

  @override
  String insights_where_showAll(String count) {
    return 'Show all $count categories';
  }

  @override
  String insights_where_showChildren(String name) {
    return 'Show what\'s in $name';
  }

  @override
  String get insights_where_showFewer => 'Show fewer categories';

  @override
  String insights_where_total(String amount, String compared, String comparedMonth) {
    return '$amount spent, against $compared in $comparedMonth.';
  }

  @override
  String insights_where_uncategorised_many(String amount, String count) {
    return 'Needs a category: $amount across $count transactions, not in the list above.';
  }

  @override
  String insights_where_uncategorised_one(String amount) {
    return 'Needs a category: $amount across 1 transaction, not in the list above.';
  }

  @override
  String get invite_another => 'Invite another person';

  @override
  String get invite_copied => 'Link copied.';

  @override
  String get invite_copy => 'Copy link';

  @override
  String get invite_copyManual => 'The link is selected. Copy it with your keyboard.';

  @override
  String get invite_create => 'Create link';

  @override
  String get invite_creating => 'Creating link…';

  @override
  String invite_credentialWarning(String role, String expires) {
    return 'Treat this link like a password: anyone who has it can join this household as $role. It works once and expires $expires.';
  }

  @override
  String get invite_email => 'Their email address';

  @override
  String get invite_emailHint =>
      'If they are new to this instance, this becomes the address they sign in with — so check it. The link is what lets them in; the address is who they become.';

  @override
  String get invite_intro =>
      'Create a link and send it to them however you like — a message, or read it out. There is no email.';

  @override
  String get invite_linkLabel => 'Invitation link';

  @override
  String get invite_linkUnavailable =>
      'The link could not be built. Cancel this invitation and create a new one.';

  @override
  String get invite_revoke => 'Revoke link';

  @override
  String get invite_revoked => 'This link has been revoked and can no longer be used.';

  @override
  String get invite_role => 'Their role';

  @override
  String invite_shareIntro(String email) {
    return 'Share this link with $email. This is the only time it is shown.';
  }

  @override
  String get invite_title => 'Invite someone';

  @override
  String get join_accept => 'Accept and join';

  @override
  String get join_accountNote =>
      'New here? Enter your name and choose a password. Already have an account on this instance? Leave both fields empty and you will be added with it.';

  @override
  String get join_disclosure_heading => 'Before you join: who can see your finances';

  @override
  String get join_disclosure_nothingHidden =>
      'Budget Owl does not hide your data from them, and everyone else in the household can see it too.';

  @override
  String get join_disclosure_operator =>
      'The person who runs this instance can see everything you record in it: every transaction, every balance, every note.';

  @override
  String get join_disclosure_trust =>
      'Only join if you are comfortable sharing your finances with the person who runs this server.';

  @override
  String get join_existingAccount => 'I already have an account on this server';

  @override
  String get join_formHeading => 'Accept the invitation';

  @override
  String join_joinedAccountCreated(String email) {
    return 'Your account has been created. Sign in with $email.';
  }

  @override
  String join_joinedHeading(String household) {
    return 'Welcome to $household';
  }

  @override
  String join_joinedRole(String role) {
    return 'You joined as $role.';
  }

  @override
  String get join_joinedTitle => 'You have joined';

  @override
  String get join_joining => 'Joining…';

  @override
  String get join_lede =>
      'Someone has invited you to share a household\'s budget on this Budget Owl instance.';

  @override
  String get join_name => 'Your name';

  @override
  String get join_password => 'Choose a password';

  @override
  String get join_pasteHeading => 'Paste your invitation link';

  @override
  String get join_pasteHint =>
      'The link you were sent. It starts with this server\'s address and has /join/ in it.';

  @override
  String get join_pasteLabel => 'Invitation link';

  @override
  String get join_problem_notALink =>
      'That isn\'t an invitation link. It should be this server\'s address followed by /join/ and a long code.';

  @override
  String join_problem_otherHost(String host) {
    return 'That invitation is for $host, not the server you entered. Change the server first if you meant that one.';
  }

  @override
  String get join_signInNow => 'Sign in';

  @override
  String get join_signedInBody =>
      'An invitation can only be accepted by someone who is signed out. Sign out here, and this page will let you accept it.';

  @override
  String get join_signedInHeading => 'You are already signed in';

  @override
  String get join_title => 'Join a household';

  @override
  String get join_toSignIn => 'Go to sign in';

  @override
  String get join_unusableTitle => 'This invitation cannot be used';

  @override
  String get login_deviceLabel => 'Name for this phone';

  @override
  String get login_deviceLabelHint =>
      'Shown on your devices list, so you can tell which phone to sign out.';

  @override
  String get login_email => 'Email address';

  @override
  String get login_heading => 'Your account';

  @override
  String get login_lede => 'Welcome back. Sign in to see your household\'s budget.';

  @override
  String get login_notice_created => 'Your account is ready. Sign in to continue.';

  @override
  String get login_notice_expired => 'Your session ended. Sign in again to continue.';

  @override
  String get login_notice_joined => 'You have joined the household. Sign in to continue.';

  @override
  String get login_password => 'Password';

  @override
  String get login_passwordLoginDisabled =>
      'This server has turned off signing in with an email and password, and the app can only sign in that way for now. Sign in on the web instead.';

  @override
  String login_server(String host) {
    return 'Signing in to $host';
  }

  @override
  String get login_signIn => 'Sign in';

  @override
  String get login_signingIn => 'Signing in…';

  @override
  String get login_title => 'Sign in';

  @override
  String get members_heading => 'Members';

  @override
  String get members_invite => 'Invite someone';

  @override
  String members_joined(String date) {
    return 'Joined $date';
  }

  @override
  String get members_leave => 'Leave';

  @override
  String get members_leaveHeading => 'Leave this household?';

  @override
  String get members_leaveMessage =>
      'You will lose access straight away. What you recorded stays in the household, and you will need a new invitation to come back.';

  @override
  String get members_remove => 'Remove';

  @override
  String members_removeHeading(String name) {
    return 'Remove $name?';
  }

  @override
  String members_removeMessage(String name) {
    return '$name will lose access to this household straight away and be signed out everywhere. What they recorded stays in the household.';
  }

  @override
  String members_roleFor(String name) {
    return 'Role for $name';
  }

  @override
  String get members_soleOwner =>
      'You are the only owner. Make someone else an owner before you can leave.';

  @override
  String moneyFlow_from(String account) {
    return 'From $account';
  }

  @override
  String moneyFlow_goalChip(String name) {
    return 'Goal: $name';
  }

  @override
  String get moneyFlow_notFromAnAccount => 'Not from an account';

  @override
  String moneyFlow_paidFrom(String account) {
    return 'Paid from $account';
  }

  @override
  String get more_about => 'About';

  @override
  String get more_appVersion => 'This app';

  @override
  String get more_changeServer => 'Change server';

  @override
  String get more_changeServerHeading => 'Change server?';

  @override
  String more_changeServerMessage(String host) {
    return 'You\'ll be signed out of $host, and everything Budget Owl keeps on this phone is erased. Your household\'s data stays on the server.';
  }

  @override
  String get more_server => 'Server';

  @override
  String get more_serverVersion => 'Your server';

  @override
  String get more_signOutHeading => 'Sign out?';

  @override
  String get more_signOutMessage =>
      'Everything Budget Owl keeps on this phone is erased. Your household\'s data stays on the server.';

  @override
  String get more_title => 'More';

  @override
  String get nav_accounts => 'Accounts';

  @override
  String get nav_admin => 'Admin';

  @override
  String get nav_assets => 'Assets';

  @override
  String get nav_bills => 'Budget';

  @override
  String get nav_categories => 'Categories';

  @override
  String get nav_checkIn => 'Check-in';

  @override
  String get nav_debtPlan => 'Debt plan';

  @override
  String get nav_devices => 'Devices';

  @override
  String get nav_envelopes => 'Envelopes';

  @override
  String get nav_goals => 'Goals';

  @override
  String get nav_home => 'Home';

  @override
  String get nav_household => 'Household';

  @override
  String get nav_import => 'Import';

  @override
  String get nav_insights => 'Insights';

  @override
  String get nav_label => 'Main';

  @override
  String get nav_more => 'More';

  @override
  String get nav_planner => 'Planner';

  @override
  String get nav_preferences => 'Preferences';

  @override
  String get nav_signOut => 'Sign out';

  @override
  String get nav_transactions => 'Transactions';

  @override
  String get nav_whatsNew => 'What\'s new';

  @override
  String get netWorth_accounts => 'Accounts';

  @override
  String get netWorth_assets => 'Assets';

  @override
  String get netWorth_byKind => 'Assets by kind';

  @override
  String get netWorth_countedOnce =>
      'Accounts are your open accounts\' balances, cards included. Debts are what the debt plan owes, except a card already counted as an account.';

  @override
  String get netWorth_debts => 'Debts';

  @override
  String get netWorth_headlineLabel => 'Net worth today';

  @override
  String get netWorth_history_body =>
      'Each day\'s closing figure, rebuilt from your accounts, debts and assets as they stand now.';

  @override
  String get netWorth_history_empty => 'Your net worth history starts today. Check back tomorrow.';

  @override
  String get netWorth_history_heading => 'Net worth over time';

  @override
  String get netWorth_history_line => 'Net worth';

  @override
  String get netWorth_history_month => 'Month';

  @override
  String get netWorth_history_range_all => 'All';

  @override
  String get netWorth_history_range_label => 'Time range';

  @override
  String get netWorth_history_range_oneYear => '1 year';

  @override
  String get netWorth_history_range_threeMonths => '3 months';

  @override
  String netWorth_history_said(String from, String fromMonth, String to, String toMonth) {
    return 'Net worth: $from in $fromMonth to $to in $toMonth';
  }

  @override
  String netWorth_history_startsBalance(String month, String name) {
    return 'History starts $month, when $name\'s balance was first recorded.';
  }

  @override
  String netWorth_history_startsValue(String month, String name) {
    return 'History starts $month, when $name\'s value was first recorded.';
  }

  @override
  String get netWorth_history_value => 'Net worth';

  @override
  String get netWorth_lede => 'What you own minus what you owe, with each thing counted once.';

  @override
  String get netWorth_notInTotal => 'Not in this total';

  @override
  String netWorth_notInTotalBody(String currency) {
    return 'These are in another currency, so they are shown in their own and not added to your total in $currency.';
  }

  @override
  String get netWorth_part_ACCOUNT => 'Account';

  @override
  String get netWorth_part_ASSET => 'Asset';

  @override
  String get netWorth_part_DEBT => 'Debt';

  @override
  String get netWorth_seeAssets => 'Assets';

  @override
  String get netWorth_title => 'Net worth';

  @override
  String get netWorth_trend_body =>
      'At the end of each month, from the values you recorded and the spot prices stored. Accounts and debts keep no history, so this is your assets alone.';

  @override
  String get netWorth_trend_heading => 'What your assets were worth';

  @override
  String get netWorth_trend_line => 'Assets';

  @override
  String get netWorth_trend_month => 'Month';

  @override
  String get netWorth_trend_notYet =>
      'A line appears once your assets have values in two different months.';

  @override
  String netWorth_trend_said(String from, String fromMonth, String to, String toMonth) {
    return 'Assets: $from in $fromMonth to $to in $toMonth';
  }

  @override
  String get netWorth_trend_value => 'Assets';

  @override
  String get noHousehold_body =>
      'You are signed in, but nobody has added you to a household. Ask the person who runs this instance for an invitation link, then open it in this browser.';

  @override
  String get noHousehold_bodyPhone =>
      'You are signed in, but nobody has added you to a household. Ask the person who runs this server for an invitation link, then paste it on the connect screen.';

  @override
  String get noHousehold_title => 'You are not part of a household yet';

  @override
  String get offline_dayAgo => '1 day ago';

  @override
  String offline_daysAgo(String count) {
    return '$count days ago';
  }

  @override
  String get offline_hourAgo => '1 hour ago';

  @override
  String offline_hoursAgo(String count) {
    return '$count hours ago';
  }

  @override
  String get offline_justNow => 'just now';

  @override
  String get offline_minuteAgo => '1 minute ago';

  @override
  String offline_minutesAgo(String count) {
    return '$count minutes ago';
  }

  @override
  String get offline_noCopy => 'You\'re offline, and this phone has no saved copy of this yet.';

  @override
  String offline_staleNoAnswer(String ago) {
    return 'Last updated $ago — the server didn\'t answer';
  }

  @override
  String offline_staleOffline(String ago) {
    return 'Last updated $ago — you\'re offline';
  }

  @override
  String get offline_versionUnconfirmed =>
      'Changes are off until the server confirms it runs a version this app works with. Refresh to check again.';

  @override
  String get offline_write => 'You\'re offline — this needs a connection';

  @override
  String get pairing_account => 'Other account';

  @override
  String get pairing_allAccounts => 'All other accounts';

  @override
  String pairing_candidate(String date, String account, String amount) {
    return '$date · $account · $amount';
  }

  @override
  String get pairing_candidatesLabel => 'Rows to choose from';

  @override
  String get pairing_chooseFirst => 'Choose the other row first.';

  @override
  String get pairing_confirm => 'Pair these two rows';

  @override
  String get pairing_intro =>
      'Choose the row in your other account that this money moved to or from. Nothing is chosen for you.';

  @override
  String get pairing_loading => 'Finding rows…';

  @override
  String get pairing_loss =>
      'Both rows will lose their category and payee, and stop counting as income or spending. Splitting them later brings back two rows with no category.';

  @override
  String get pairing_none => 'No rows match. Try another account or other dates.';

  @override
  String get pairing_paired => 'Paired into a transfer.';

  @override
  String get pairing_split => 'Split';

  @override
  String get pairing_splitDone => 'Split into two rows. Both need a category.';

  @override
  String get pairing_splitHeading => 'Split this transfer into two rows?';

  @override
  String get pairing_splitMessage =>
      'Both rows stay, with their amounts and dates, but come back with no category and no payee, so they\'ll be in Needs a category. They\'ll count as income and spending again.';

  @override
  String get pairing_thisRow => 'This row';

  @override
  String get pairing_title => 'Pair this with the other half of a transfer';

  @override
  String get plannedExtra_add => 'Add a planned extra';

  @override
  String get plannedExtra_added => 'Planned extra added. The plan now counts it for that month.';

  @override
  String get plannedExtra_budget_add => 'Add a planned extra debt payment';

  @override
  String plannedExtra_caption(String name) {
    return 'Planned extra payments for $name, one row for each month.';
  }

  @override
  String plannedExtra_deleteLabel(String month) {
    return 'Delete the planned extra for $month';
  }

  @override
  String get plannedExtra_dialog_addTitle => 'Add a planned extra payment';

  @override
  String get plannedExtra_dialog_amount => 'Amount';

  @override
  String get plannedExtra_dialog_amountHint => 'Digits and a dot, like 2000.00.';

  @override
  String plannedExtra_dialog_amountHintPaid(String paid) {
    return 'Digits and a dot. $paid is already paid toward this, so it cannot be less.';
  }

  @override
  String get plannedExtra_dialog_debt => 'Which debt';

  @override
  String get plannedExtra_dialog_editTitle => 'Change a planned extra payment';

  @override
  String plannedExtra_dialog_forMonth(String month) {
    return 'For $month.';
  }

  @override
  String get plannedExtra_dialog_lede =>
      'Extra money you know is coming this month, for a debt or for the plan to place. It goes on top of your minimums and your regular extra, for that month only.';

  @override
  String plannedExtra_dialog_ledeDebt(String name) {
    return 'Extra money for $name in one month, on top of your minimums and your regular extra. It counts for that month only.';
  }

  @override
  String get plannedExtra_dialog_month => 'Which month';

  @override
  String get plannedExtra_dialog_note => 'Note';

  @override
  String get plannedExtra_dialog_pinned =>
      'Payments are already counted toward this one, so it stays on its month and its debt, and it cannot go below what is paid.';

  @override
  String get plannedExtra_dialog_save => 'Save';

  @override
  String plannedExtra_editLabel(String month) {
    return 'Edit the planned extra for $month';
  }

  @override
  String get plannedExtra_empty =>
      'None planned. Add one when you know extra money is coming for a month.';

  @override
  String plannedExtra_forDebt(String name) {
    return '$name';
  }

  @override
  String get plannedExtra_heading => 'Planned extra payments';

  @override
  String get plannedExtra_history => 'A month that has passed';

  @override
  String get plannedExtra_lede =>
      'Extra money you know is coming for one month, such as a third paycheck or a bonus. It goes on top of your minimums and your regular extra, for that month only.';

  @override
  String get plannedExtra_letThePlanDecide => 'Let the plan decide';

  @override
  String plannedExtra_letThePlanDecideNow(String name) {
    return 'Let the plan decide ($name now)';
  }

  @override
  String get plannedExtra_none => 'No planned extra';

  @override
  String get plannedExtra_notNeeded => 'Not needed';

  @override
  String get plannedExtra_notNeededNote =>
      'No debt is left to take it, so the plan does not count it.';

  @override
  String get plannedExtra_paid => 'Paid';

  @override
  String plannedExtra_partlyPaid(String paid, String amount) {
    return 'Paid $paid of $amount';
  }

  @override
  String get plannedExtra_removeBody =>
      'The plan stops counting it. Payments you have already logged toward it are not touched; they just stop counting toward it.';

  @override
  String get plannedExtra_removeTitle => 'Delete this planned extra?';

  @override
  String get plannedExtra_removed =>
      'Planned extra deleted. Payments counted toward it stay, unlinked.';

  @override
  String plannedExtra_rollsOn(String name, String target) {
    return '$name is paid off by then, so this goes to $target.';
  }

  @override
  String get plannedExtra_saved => 'Planned extra saved.';

  @override
  String get plannedExtra_unpaid => 'Not paid yet';

  @override
  String get plannedExtra_upcoming_heading => 'Upcoming planned extras';

  @override
  String get planner_apply_already => 'That change was already applied or removed.';

  @override
  String get planner_apply_confirm => 'Apply';

  @override
  String planner_apply_done(String name) {
    return 'Applied. $name is updated in your budget.';
  }

  @override
  String planner_apply_doneAmount(String name, String amount) {
    return 'Applied. $name is now $amount in your budget.';
  }

  @override
  String get planner_apply_field_amount => 'Amount';

  @override
  String get planner_apply_field_effectiveFrom => 'Amount from';

  @override
  String get planner_apply_field_endDate => 'Last pay date';

  @override
  String get planner_apply_field_month => 'Month';

  @override
  String get planner_apply_field_name => 'Name';

  @override
  String get planner_apply_field_schedule => 'Schedule';

  @override
  String get planner_apply_field_startDate => 'Starts on';

  @override
  String get planner_apply_gone => 'This is gone from your real budget. Remove the change.';

  @override
  String get planner_apply_heading => 'Apply to my budget?';

  @override
  String get planner_apply_stale => 'Your real budget changed. Check the new values.';

  @override
  String planner_apply_sum_ADD_BILL(String name) {
    return 'Add $name to your real budget.';
  }

  @override
  String planner_apply_sum_ADD_ENVELOPE(String name, String month) {
    return 'Add $name for $month to your real budget.';
  }

  @override
  String planner_apply_sum_ADD_INCOME(String name) {
    return 'Add $name to your real budget.';
  }

  @override
  String planner_apply_sum_EDIT_BILL(String name) {
    return 'Change $name in your real budget.';
  }

  @override
  String get planner_apply_sum_EDIT_DEBT_PLAN =>
      'Change the debt plan\'s extra in your real budget.';

  @override
  String planner_apply_sum_EDIT_ENVELOPE(String name, String month) {
    return 'Change $name for $month in your real budget.';
  }

  @override
  String planner_apply_sum_EDIT_INCOME(String name) {
    return 'Change $name in your real budget.';
  }

  @override
  String planner_apply_sum_REMOVE_BILL(String name) {
    return 'Retire $name in your real budget. Its paid months are kept.';
  }

  @override
  String planner_apply_sum_REMOVE_ENVELOPE(String name, String month) {
    return 'Delete $name for $month from your real budget.';
  }

  @override
  String planner_apply_sum_REMOVE_INCOME(String name) {
    return 'Retire $name in your real budget. Its paid months are kept.';
  }

  @override
  String get planner_apply_to => 'becomes';

  @override
  String get planner_back => 'All scenarios';

  @override
  String get planner_banner => 'Scenario: your real budget won\'t change.';

  @override
  String get planner_bills_add => 'Add a bill';

  @override
  String get planner_bills_heading => 'Bills';

  @override
  String get planner_change_apply => 'Apply to my budget…';

  @override
  String planner_change_applyNamed(String name) {
    return 'Apply $name to my budget';
  }

  @override
  String planner_change_editNamed(String name) {
    return 'Edit change to $name';
  }

  @override
  String get planner_change_none => 'No changes yet. This matches your real plan.';

  @override
  String get planner_change_remove => 'Remove';

  @override
  String get planner_change_undo => 'Undo change';

  @override
  String planner_change_undoNamed(String name) {
    return 'Undo change to $name';
  }

  @override
  String get planner_change_useReal => 'Use real value';

  @override
  String planner_changes_full(String count) {
    return 'This scenario has $count changes, the most it keeps.';
  }

  @override
  String get planner_changes_heading => 'Changes';

  @override
  String get planner_debt_heading => 'Debt plan';

  @override
  String get planner_debtExtra => 'Extra each month';

  @override
  String get planner_delete_done => 'Deleted.';

  @override
  String planner_delete_heading(String name) {
    return 'Delete $name?';
  }

  @override
  String get planner_delete_message => 'Your real budget isn\'t affected.';

  @override
  String get planner_dialog_addBill => 'Add a bill';

  @override
  String get planner_dialog_addEnvelope => 'Add an envelope';

  @override
  String get planner_dialog_addIncome => 'Add income';

  @override
  String get planner_dialog_amount => 'Amount';

  @override
  String get planner_dialog_debtPlan => 'Change the debt plan\'s extra';

  @override
  String get planner_dialog_editBill => 'Change a bill';

  @override
  String get planner_dialog_editEnvelope => 'Change an envelope';

  @override
  String get planner_dialog_editIncome => 'Change income';

  @override
  String get planner_dialog_extra => 'Extra each month';

  @override
  String planner_dialog_forMonth(String month) {
    return 'For $month.';
  }

  @override
  String get planner_dialog_from => 'Amount applies from';

  @override
  String get planner_dialog_fromHint => 'Only used when the amount changes.';

  @override
  String get planner_dialog_lastPay => 'Last pay date';

  @override
  String get planner_dialog_lastPayHint => 'Paychecks up to this day still count.';

  @override
  String get planner_dialog_name => 'Name';

  @override
  String get planner_dialog_nothingChanged => 'Change something first.';

  @override
  String get planner_dialog_retireIncome => 'Retire income';

  @override
  String get planner_dialog_start => 'Starts on (optional)';

  @override
  String planner_diff_less(String amount) {
    return '-$amount less';
  }

  @override
  String planner_diff_lessLeft(String amount) {
    return '-$amount less left';
  }

  @override
  String planner_diff_more(String amount) {
    return '+$amount more';
  }

  @override
  String planner_diff_moreLeft(String amount) {
    return '+$amount more left';
  }

  @override
  String get planner_diff_same => 'No change';

  @override
  String get planner_duplicate_done => 'Duplicated.';

  @override
  String planner_duplicate_name(String name) {
    return '$name copy';
  }

  @override
  String get planner_duplicate_title => 'Duplicate scenario';

  @override
  String get planner_empty => 'No scenarios yet. A new one starts as your real plan.';

  @override
  String get planner_envelopes_add => 'Add an envelope';

  @override
  String planner_envelopes_heading(String month) {
    return 'Envelopes in $month';
  }

  @override
  String get planner_figures_bills => 'Bills';

  @override
  String planner_figures_caption(String month) {
    return 'Real and scenario figures for $month';
  }

  @override
  String get planner_figures_committed => 'Committed';

  @override
  String get planner_figures_debt => 'Debt payments';

  @override
  String get planner_figures_difference => 'Difference';

  @override
  String get planner_figures_envelopes => 'Envelopes';

  @override
  String get planner_figures_goals => 'Goals';

  @override
  String get planner_figures_income => 'Income';

  @override
  String get planner_figures_item => 'Figure';

  @override
  String get planner_figures_left => 'What\'s left';

  @override
  String get planner_figures_real => 'Real';

  @override
  String get planner_figures_scenario => 'Scenario';

  @override
  String get planner_heading => 'Scenarios';

  @override
  String get planner_income_add => 'Add income';

  @override
  String get planner_income_heading => 'Income';

  @override
  String planner_kind_ADD_BILL(String name) {
    return 'Add bill $name';
  }

  @override
  String planner_kind_ADD_ENVELOPE(String name) {
    return 'Add envelope $name';
  }

  @override
  String planner_kind_ADD_INCOME(String name) {
    return 'Add income $name';
  }

  @override
  String planner_kind_EDIT_BILL(String name) {
    return 'Change bill $name';
  }

  @override
  String get planner_kind_EDIT_DEBT_PLAN => 'Change the debt plan\'s extra';

  @override
  String planner_kind_EDIT_ENVELOPE(String name) {
    return 'Change envelope $name';
  }

  @override
  String planner_kind_EDIT_INCOME(String name) {
    return 'Change income $name';
  }

  @override
  String planner_kind_REMOVE_BILL(String name) {
    return 'Remove bill $name';
  }

  @override
  String planner_kind_REMOVE_ENVELOPE(String name) {
    return 'Remove envelope $name';
  }

  @override
  String planner_kind_REMOVE_INCOME(String name) {
    return 'Retire income $name';
  }

  @override
  String get planner_kind_debtPlan => 'debt plan';

  @override
  String get planner_lede => 'Try changes without touching your real budget.';

  @override
  String planner_limit(String count) {
    return 'You have $count scenarios. Delete one to add more.';
  }

  @override
  String planner_line_editNamed(String name) {
    return 'Edit $name';
  }

  @override
  String get planner_line_noAmount => 'none';

  @override
  String get planner_line_none => 'Nothing this month.';

  @override
  String get planner_line_putBack => 'Put back';

  @override
  String planner_line_putBackNamed(String name) {
    return 'Put back $name';
  }

  @override
  String get planner_line_real => 'Real';

  @override
  String get planner_line_remove => 'Remove';

  @override
  String planner_line_removeNamed(String name) {
    return 'Remove $name from this scenario';
  }

  @override
  String get planner_line_scenario => 'Scenario';

  @override
  String get planner_line_undo => 'Undo';

  @override
  String planner_line_undoNamed(String name) {
    return 'Undo change to $name';
  }

  @override
  String get planner_mark_ADDED => 'Added';

  @override
  String get planner_mark_EDITED => 'Changed';

  @override
  String get planner_mark_REMOVED => 'Removed';

  @override
  String get planner_mark_STALE => 'Needs a look';

  @override
  String get planner_month_heading => 'One month';

  @override
  String get planner_month_hint => 'This month to 24 months ahead.';

  @override
  String get planner_month_label => 'Month';

  @override
  String get planner_name => 'Name';

  @override
  String get planner_new => 'New scenario';

  @override
  String get planner_new_title => 'New scenario';

  @override
  String get planner_notFound => 'That scenario could not be found.';

  @override
  String get planner_note_future_month_counts_todays_debts =>
      'Later months still count today\'s unpaid debts.';

  @override
  String get planner_phone_parts => 'Show what makes up Committed';

  @override
  String get planner_phone_partsHide => 'Hide the parts';

  @override
  String get planner_rename_done => 'Renamed.';

  @override
  String get planner_rename_title => 'Rename scenario';

  @override
  String planner_row_changes(String count) {
    return 'Changes: $count';
  }

  @override
  String planner_row_deleteNamed(String name) {
    return 'Delete $name';
  }

  @override
  String get planner_row_duplicate => 'Duplicate';

  @override
  String planner_row_duplicateNamed(String name) {
    return 'Duplicate $name';
  }

  @override
  String planner_row_needsLook(String count) {
    return 'Needs a look: $count';
  }

  @override
  String get planner_row_rename => 'Rename';

  @override
  String planner_row_renameNamed(String name) {
    return 'Rename $name';
  }

  @override
  String get planner_scenarioLede => 'Your real plan, plus the changes below.';

  @override
  String planner_status_TARGET_CHANGED(String name) {
    return '$name changed in your real plan. The scenario keeps its value.';
  }

  @override
  String planner_status_TARGET_GONE(String name) {
    return '$name is gone from your real plan.';
  }

  @override
  String get planner_status_UNREADABLE => 'Made by a newer version of Budget Owl.';

  @override
  String get planner_title => 'Planner';

  @override
  String get planner_viewer => 'You can look, not change.';

  @override
  String get preferences_currency => 'Show amounts in';

  @override
  String get preferences_currencyHint =>
      'Each account keeps its own currency; this is the one totals are shown in for you.';

  @override
  String get preferences_followDevice => 'Follow this device';

  @override
  String preferences_followHousehold(String currency) {
    return 'Follow the household ($currency)';
  }

  @override
  String get preferences_heading => 'Display';

  @override
  String get preferences_lede =>
      'These are yours alone. They change what you see, never what is recorded, so everyone in the household can read the same figures their own way.';

  @override
  String get preferences_locale => 'Language and number format';

  @override
  String get preferences_localeHint =>
      'Text appears in this language where a translation exists, and in English otherwise. Dates and numbers always follow your choice.';

  @override
  String get preferences_localeHintPhone =>
      'Saved with your membership, and used by Budget Owl on the web. This app is in English for now, with English dates and numbers, whatever you choose here.';

  @override
  String get preferences_saved => 'Preferences saved.';

  @override
  String get preferences_theme => 'Theme';

  @override
  String get preferences_themeDark => 'Dark';

  @override
  String get preferences_themeHeading => 'Appearance';

  @override
  String get preferences_themeHint =>
      'Automatic follows this phone’s own light or dark setting. Your choice is kept on this phone only, and is never sent to your server.';

  @override
  String get preferences_themeLight => 'Light';

  @override
  String get preferences_themeSystem => 'Automatic';

  @override
  String get preferences_title => 'Your preferences';

  @override
  String get privacy_hidden => 'Budget Owl is hidden while the app is in the background.';

  @override
  String get role_MEMBER => 'Member';

  @override
  String get role_MEMBER_description => 'can see and change the household\'s money';

  @override
  String get role_OWNER => 'Owner';

  @override
  String get role_OWNER_description => 'everything, including inviting and removing people';

  @override
  String get role_VIEWER => 'Viewer';

  @override
  String get role_VIEWER_description => 'can see the household\'s money, but not change it';

  @override
  String get setup_accountHeading => 'Your account';

  @override
  String get setup_baseCurrency => 'Base currency';

  @override
  String get setup_baseCurrencyHint =>
      'The currency totals are shown in by default. Each member can choose to see another.';

  @override
  String get setup_create => 'Create account';

  @override
  String get setup_creating => 'Creating account…';

  @override
  String get setup_email => 'Email address';

  @override
  String get setup_householdName => 'Household name';

  @override
  String get setup_lede =>
      'This instance is new. Create the first account — it becomes the owner of your household.';

  @override
  String get setup_name => 'Your name';

  @override
  String get setup_operatorNote =>
      'You are the person running this instance, so you will be able to see everything anyone in your household records. Anyone you invite is told that before they join.';

  @override
  String get setup_password => 'Password';

  @override
  String setup_passwordHint(String min) {
    return 'At least $min characters. A long phrase is stronger than a clever short one.';
  }

  @override
  String get setup_title => 'Set up Budget Owl';

  @override
  String get signOut_incomplete =>
      'This phone couldn\'t finish signing out. Try again, or remove Budget Owl from the phone.';

  @override
  String terms_bill_changesFrom(String date) {
    return 'Changes from $date';
  }

  @override
  String get terms_bill_fixed => 'no longer varies';

  @override
  String get terms_bill_fromInvalid => 'Choose a date from 1900 on.';

  @override
  String get terms_bill_fromWhen => 'From when?';

  @override
  String get terms_bill_fromWhenHint =>
      'Due dates before this keep the amount they had. An earlier date is fine.';

  @override
  String get terms_bill_heading => 'Amount history';

  @override
  String get terms_bill_lede =>
      'Each change applies from its date. Due dates before it keep the amount they had.';

  @override
  String get terms_bill_open => 'Amount history';

  @override
  String get terms_bill_removeBody =>
      'The amount goes back to what the row before it said. Payments you have already recorded are not touched.';

  @override
  String get terms_bill_removeTitle => 'Remove this change?';

  @override
  String terms_bill_toleranceChange(String from, String to) {
    return 'varies by $from → $to';
  }

  @override
  String terms_bill_varies(String tolerance) {
    return 'varies by $tolerance';
  }

  @override
  String terms_change(String from, String to) {
    return '$from → $to';
  }

  @override
  String terms_debt_changesFrom(String month) {
    return 'Changes from $month';
  }

  @override
  String get terms_debt_fromInvalid => 'Choose a month from 1900 on.';

  @override
  String get terms_debt_fromWhich => 'From which month?';

  @override
  String get terms_debt_fromWhichHint =>
      'Months before this keep the terms they had. An earlier month is fine.';

  @override
  String get terms_debt_heading => 'Changes over time';

  @override
  String get terms_debt_lede =>
      'Each change applies from its month. Earlier months keep the terms they had.';

  @override
  String get terms_debt_paidOff => 'This debt is paid off, so its history is kept as it is.';

  @override
  String get terms_debt_removeBody =>
      'The terms go back to what the row before it said. Payments you have already logged are not touched.';

  @override
  String get terms_debt_removeTitle => 'Remove this change?';

  @override
  String get terms_field_apr => 'rate';

  @override
  String get terms_field_escrow => 'escrow';

  @override
  String get terms_field_extra => 'extra a month';

  @override
  String get terms_field_fees => 'fees';

  @override
  String get terms_field_insurance => 'insurance';

  @override
  String get terms_field_minimum => 'minimum';

  @override
  String get terms_field_monthsLeft => 'months left';

  @override
  String get terms_field_originalTerm => 'original term';

  @override
  String get terms_field_payment => 'payment';

  @override
  String get terms_field_payoffMonth => 'payoff month';

  @override
  String terms_fromDate(String date) {
    return 'From $date';
  }

  @override
  String get terms_fromStart => 'From the start';

  @override
  String terms_historyOpen(String name) {
    return 'Amount history for $name';
  }

  @override
  String get terms_none => 'none';

  @override
  String get terms_none_yet => 'Nothing has changed yet.';

  @override
  String get terms_remove => 'Remove';

  @override
  String terms_removeLabel(String from) {
    return 'Remove the change — $from';
  }

  @override
  String get terms_removed => 'Change removed.';

  @override
  String get terms_solved => 'worked out';

  @override
  String get terms_unavailable => 'This server does not keep a history of changes.';

  @override
  String terms_value_months(String count) {
    return '$count months';
  }

  @override
  String terms_value_rate(String rate) {
    return '$rate%';
  }

  @override
  String get terms_year => 'Year';

  @override
  String get theme_toDark => 'Switch to dark theme';

  @override
  String get theme_toLight => 'Switch to light theme';

  @override
  String get title_accounts => 'Accounts';

  @override
  String get title_admin => 'Admin';

  @override
  String get title_assets => 'Assets';

  @override
  String get title_bills => 'Budget';

  @override
  String get title_card => 'Card';

  @override
  String get title_categories => 'Categories';

  @override
  String get title_checkIn => 'Weekly check-in';

  @override
  String get title_debtDetail => 'Debt';

  @override
  String get title_debtPlan => 'Debt plan';

  @override
  String get title_devices => 'Devices';

  @override
  String get title_envelopes => 'Envelopes';

  @override
  String get title_goalDetail => 'Goal';

  @override
  String get title_goals => 'Goals';

  @override
  String get title_home => 'Home';

  @override
  String get title_household => 'Household';

  @override
  String get title_import => 'Import a statement';

  @override
  String get title_insights => 'Insights';

  @override
  String get title_join => 'Join a household';

  @override
  String get title_login => 'Sign in';

  @override
  String get title_netWorth => 'Net worth';

  @override
  String get title_planner => 'Planner';

  @override
  String get title_preferences => 'Preferences';

  @override
  String get title_scenario => 'Scenario';

  @override
  String get title_setup => 'Set up';

  @override
  String get title_transactions => 'Transactions';

  @override
  String get title_whatsNew => 'What\'s new';

  @override
  String get transactions_account => 'Account';

  @override
  String get transactions_accountFixedHint =>
      'A transaction stays in the account it was recorded against. To move it, delete it and record it again.';

  @override
  String transactions_actionsFor(String name) {
    return 'Actions for $name';
  }

  @override
  String get transactions_actionsHint => 'Double tap for actions';

  @override
  String get transactions_actionsTapHint => 'open actions';

  @override
  String get transactions_add => 'Record a transaction';

  @override
  String get transactions_addFirst => 'Record your first transaction';

  @override
  String get transactions_addTitle => 'Record a transaction';

  @override
  String get transactions_allAccounts => 'All accounts';

  @override
  String get transactions_allCategories => 'All categories';

  @override
  String get transactions_amount => 'Amount';

  @override
  String transactions_amountHint(String currency) {
    return 'In $currency, the currency of the account you chose.';
  }

  @override
  String transactions_balanceOf(String account) {
    return '$account balance';
  }

  @override
  String get transactions_betweenAccounts => 'Between your accounts';

  @override
  String get transactions_categorise => 'Add a category';

  @override
  String get transactions_category => 'Category';

  @override
  String transactions_categoryPath(String parent, String name) {
    return '$parent → $name';
  }

  @override
  String transactions_categoryTrail(String parent, String name) {
    return '$parent › $name';
  }

  @override
  String get transactions_chooseCategory => 'Choose a category';

  @override
  String get transactions_chooseEnvelope => 'Choose an envelope';

  @override
  String get transactions_clearFilters => 'Clear filters';

  @override
  String get transactions_created => 'Transaction recorded.';

  @override
  String get transactions_date => 'Date';

  @override
  String get transactions_deleteHeading => 'Delete this transaction?';

  @override
  String get transactions_deleteMessage =>
      'Your account balance goes back to what it was. This can\'t be undone.';

  @override
  String get transactions_deleted => 'Transaction deleted.';

  @override
  String get transactions_direction => 'Which way did the money go?';

  @override
  String get transactions_directionIn => 'Money in';

  @override
  String get transactions_directionOut => 'Money out';

  @override
  String get transactions_editTitle => 'Edit transaction';

  @override
  String get transactions_emptyBody =>
      'Nothing recorded yet. Add what you\'ve spent and your account balances will start to mean something.';

  @override
  String get transactions_emptyReadOnly =>
      'Ask an owner or member of your household to record some.';

  @override
  String get transactions_envelope => 'Envelope';

  @override
  String get transactions_envelopeHint =>
      'Counts this spending against one of that month\'s envelopes.';

  @override
  String get transactions_filterButton => 'Filter';

  @override
  String get transactions_filtersLabel => 'Narrow the list';

  @override
  String get transactions_from => 'From';

  @override
  String transactions_fulfilsBill(String name) {
    return 'Bill: $name';
  }

  @override
  String transactions_fulfilsEnvelope(String name) {
    return 'Envelope: $name';
  }

  @override
  String get transactions_goToAccounts => 'Go to accounts';

  @override
  String get transactions_heading => 'Your transactions';

  @override
  String get transactions_importStatement => 'Import a statement';

  @override
  String get transactions_lede =>
      'Transactions are what actually happened in your accounts. Put one in an envelope to count it against your plan.';

  @override
  String get transactions_markCleared => 'Mark cleared';

  @override
  String get transactions_markClearedDone => 'Marked as cleared.';

  @override
  String transactions_markClearedFor(String payee) {
    return 'Mark $payee cleared';
  }

  @override
  String get transactions_mixedCurrencies => 'No total — this page mixes currencies.';

  @override
  String get transactions_needsCategory => 'Needs a category';

  @override
  String get transactions_needsCategoryFilter => 'Needs a category';

  @override
  String get transactions_noAccountsBody =>
      'A transaction has to go somewhere, so add an account first.';

  @override
  String get transactions_noEnvelope => 'No envelope';

  @override
  String get transactions_noMatches =>
      'Nothing matches what you\'re looking for. Try widening the dates, or clearing the filters.';

  @override
  String get transactions_noPayee => 'No payee';

  @override
  String get transactions_note => 'Note';

  @override
  String get transactions_noteHint => 'Optional.';

  @override
  String transactions_pageOf(String page, String pages) {
    return 'Page $page of $pages';
  }

  @override
  String get transactions_pageTotal => 'This page adds up to';

  @override
  String get transactions_pagerLabel => 'Pages of transactions';

  @override
  String get transactions_pair => 'This is a transfer…';

  @override
  String get transactions_payee => 'Who it was with';

  @override
  String get transactions_payeeHint =>
      'Optional. Start typing and we\'ll suggest ones you\'ve used before.';

  @override
  String get transactions_putInEnvelope => 'Put in envelope';

  @override
  String get transactions_putInEnvelopeDone => 'Put in the envelope.';

  @override
  String transactions_putInEnvelopeLede(String amount, String payee) {
    return 'Count $amount at $payee against one of that month\'s envelopes. The account is not touched.';
  }

  @override
  String get transactions_putInEnvelopeNone =>
      'That month has no open envelopes. Add one on Envelopes first.';

  @override
  String get transactions_readOnlyRow =>
      'Your role in this household can read transactions but not change them.';

  @override
  String get transactions_search => 'Search';

  @override
  String get transactions_searchHint => 'Looks in notes and payee names.';

  @override
  String get transactions_searchPlaceholder => 'Search payees and notes';

  @override
  String transactions_showing(String shown, String total) {
    return 'Showing $shown of $total';
  }

  @override
  String get transactions_split => 'Split into two rows';

  @override
  String get transactions_status_CLEARED => 'Cleared';

  @override
  String get transactions_status_PENDING => 'Pending';

  @override
  String get transactions_status_RECONCILED => 'Reconciled';

  @override
  String get transactions_status_unknown => 'Other';

  @override
  String get transactions_statusHint =>
      'Leave this as Cleared unless you\'re recording something you expect to settle later.';

  @override
  String get transactions_statusLabel => 'Status';

  @override
  String get transactions_title => 'Transactions';

  @override
  String get transactions_to => 'To';

  @override
  String get transactions_transfer => 'Transfer';

  @override
  String get transactions_transferIn => 'Transfer in';

  @override
  String get transactions_transferOut => 'Transfer out';

  @override
  String get transactions_transferPairOnly =>
      'Both halves of a transfer change together, so this row can\'t be edited on its own.';

  @override
  String get transactions_updated => 'Transaction saved.';

  @override
  String transfers_accountsFixed(String from, String to) {
    return '$from → $to';
  }

  @override
  String get transfers_accountsFixedHint =>
      'A transfer stays between the two accounts you made it with, so there\'s nothing to change here. To move it to different accounts, delete it and make it again.';

  @override
  String get transfers_accountsLabel => 'Accounts';

  @override
  String transfers_accountsTrail(String from, String to) {
    return '$from › $to';
  }

  @override
  String get transfers_addTitle => 'Move money between your accounts';

  @override
  String get transfers_amount => 'Amount that left';

  @override
  String transfers_amountHint(String currency) {
    return 'In $currency, the currency of the account it leaves. No minus sign — which way it went is the two accounts above.';
  }

  @override
  String get transfers_amountHintNoAccount =>
      'Choose the account it leaves and we\'ll tell you which currency this is in.';

  @override
  String get transfers_amountReceived => 'Amount that arrived';

  @override
  String transfers_amountReceivedHint(String received) {
    return 'These two accounts are in different currencies, so what arrived isn\'t the same number as what left — and only your statement knows it. Copy it from there, in $received.';
  }

  @override
  String get transfers_cardPaymentNote =>
      'This is a card payment. The purchases on the card were already counted as spending when you made them, and this payment just settles them, so it has no category.';

  @override
  String get transfers_chooseAccount => 'Choose an account';

  @override
  String get transfers_countsToward => 'Counts toward a goal';

  @override
  String get transfers_countsTowardHint =>
      'What arrives is set aside for that goal too. Only goals in the currency it arrives in are offered.';

  @override
  String get transfers_created => 'Money moved.';

  @override
  String get transfers_date => 'Date';

  @override
  String get transfers_deleteHeading => 'Delete this transfer?';

  @override
  String get transfers_deleteMessage =>
      'Both halves go, and both account balances go back to what they were. This can\'t be undone.';

  @override
  String get transfers_deleted => 'Transfer deleted.';

  @override
  String get transfers_editBothHalves =>
      'Changes here apply to both halves — what left one account and what arrived in the other stay in step.';

  @override
  String get transfers_editTitle => 'Edit this transfer';

  @override
  String get transfers_from => 'Out of';

  @override
  String transfers_impliedRate(String sent, String rate, String received) {
    return 'That works out at 1 $sent = $rate $received.';
  }

  @override
  String get transfers_impliedRateNote =>
      'Worked out by dividing the two figures above, just so you can see it. It isn\'t the rate your bank gave you — that had its fee inside it — and nothing in Budget Owl uses it.';

  @override
  String transfers_legDates(String from, String to) {
    return 'The two halves are dated $from and $to. A date saved here moves both to it; leave it as it is and each keeps its own.';
  }

  @override
  String get transfers_legNotes =>
      'The two halves have different notes. A note saved here replaces both; leave it as it is and each keeps its own.';

  @override
  String get transfers_move => 'Move money';

  @override
  String get transfers_noCategoryNote =>
      'Moving money between two of your own accounts isn\'t spending and isn\'t income, so a transfer has no category and nobody to pay.';

  @override
  String get transfers_noGoal => 'No goal';

  @override
  String get transfers_note => 'Note';

  @override
  String get transfers_noteHint => 'Optional. Both halves of the transfer get it.';

  @override
  String get transfers_to => 'Into';

  @override
  String get transfers_updated => 'Transfer saved.';

  @override
  String get trust_missing =>
      'The certificate authority this server was trusted through is no longer installed on this phone:';

  @override
  String trust_missingHelp(String action) {
    return 'Connections to the server will fail until it is installed again, or until you use “$action” below.';
  }

  @override
  String get trust_through => 'Trusted through a certificate authority installed on this phone:';

  @override
  String get trust_throughUnnamed =>
      'Trusted through a certificate authority installed on this phone. It has no name; its fingerprint begins:';

  @override
  String get validation_amount => 'Enter an amount using digits and a dot, like 1250.00 or -400.';

  @override
  String get validation_currency => 'Enter a three-letter currency code.';

  @override
  String get validation_email => 'Enter a valid email address.';

  @override
  String get validation_issuerUrl =>
      'Enter the provider\'s address starting with https:// — or http:// only if it runs on this same machine.';

  @override
  String get validation_lastFour => 'Enter exactly four digits, or leave this empty.';

  @override
  String validation_maxBytes(String max) {
    return 'That is too long. Use at most $max bytes.';
  }

  @override
  String validation_maxLength(String max) {
    return 'Use at most $max characters.';
  }

  @override
  String validation_minLength(String min) {
    return 'Use at least $min characters.';
  }

  @override
  String get validation_positiveAmount =>
      'Enter an amount using digits and a dot, like 200 or 49.99. No minus sign.';

  @override
  String get validation_required => 'This field is required.';

  @override
  String get validation_sameAccount =>
      'Choose a different account. Money can\'t move from an account to itself.';

  @override
  String get validation_server => 'This value was not accepted. Check it and try again.';

  @override
  String get whatsNew_empty => 'This server has no release notes.';

  @override
  String get whatsNew_fixed => 'Fixed';

  @override
  String get whatsNew_lede => 'What changed in each version of Budget Owl.';

  @override
  String get whatsNew_new => 'New';

  @override
  String whatsNew_notice(String version) {
    return 'Updated to $version';
  }

  @override
  String get whatsNew_seeIt => 'See what\'s new';

  @override
  String get whatsNew_title => 'What\'s new';
}
