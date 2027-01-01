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
      'History is kept, but it leaves lists and the subtotal. You can restore it.';

  @override
  String get accounts_archiveMessagePhone =>
      'History is kept, but it leaves lists. You can restore it.';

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
  String accounts_cards_apr(String apr) {
    return '$apr% APR';
  }

  @override
  String accounts_cards_dueOn(String day) {
    return 'Due on day $day';
  }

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
  String get accounts_correctBalance => 'Correct balance';

  @override
  String get accounts_correctBalance_asOf => 'On this date';

  @override
  String accounts_correctBalance_difference(String amount) {
    return 'Correction: $amount';
  }

  @override
  String accounts_correctBalance_have(String amount) {
    return 'Nightjar Budget has $amount';
  }

  @override
  String accounts_correctBalance_haveInCredit(String amount) {
    return 'Nightjar Budget has $amount in credit';
  }

  @override
  String accounts_correctBalance_haveOwed(String amount) {
    return 'Nightjar Budget has $amount owed';
  }

  @override
  String accounts_correctBalance_heading(String name) {
    return 'Correct the balance of $name';
  }

  @override
  String accounts_correctBalance_later(String date, String amount) {
    return 'Entries after $date still count. Today\'s balance will be $amount.';
  }

  @override
  String accounts_correctBalance_laterInCredit(String date, String amount) {
    return 'Entries after $date still count. Today it will be $amount in credit.';
  }

  @override
  String accounts_correctBalance_laterOwed(String date, String amount) {
    return 'Entries after $date still count. Today it will owe $amount.';
  }

  @override
  String get accounts_correctBalance_lede =>
      'Type what your bank says. One correction is added so it matches.';

  @override
  String accounts_correctBalance_lessOwed(String amount) {
    return 'Correction: $amount less owed';
  }

  @override
  String get accounts_correctBalance_matches => 'Already matches. Nothing to correct.';

  @override
  String accounts_correctBalance_moreOwed(String amount) {
    return 'Correction: $amount more owed';
  }

  @override
  String get accounts_correctBalance_note => 'Note (optional)';

  @override
  String get accounts_correctBalance_owed => 'Owed at the bank';

  @override
  String get accounts_correctBalance_save => 'Correct balance';

  @override
  String get accounts_correctBalance_saved =>
      'Balance corrected. Delete the correction in Transactions to undo.';

  @override
  String get accounts_correctBalance_stated => 'Balance at the bank';

  @override
  String get accounts_creditLimit => 'Credit limit';

  @override
  String get accounts_currency => 'Currency';

  @override
  String accounts_currencyCard_across(String count) {
    return 'Across $count accounts.';
  }

  @override
  String get accounts_currencyCard_acrossOne => 'Across 1 account.';

  @override
  String accounts_currencyCard_apartMany(String count) {
    return '$count accounts in other currencies are kept apart.';
  }

  @override
  String accounts_currencyCard_apartOne(String name) {
    return '$name is in another currency, so it\'s kept apart.';
  }

  @override
  String accounts_currencyCard_heading(String currency) {
    return 'Accounts in $currency';
  }

  @override
  String get accounts_currencyCard_netWorth => 'Net worth, with what you own and owe';

  @override
  String get accounts_currencyHint =>
      'The currency this account is held in. Nothing is ever converted behind your back.';

  @override
  String get accounts_currencyLocked =>
      'Currency can\'t change once there are transactions; amounts would change meaning.';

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
      'Permanently removes the account. To keep its history, archive it instead.';

  @override
  String get accounts_deletedNotice => 'That account has been deleted.';

  @override
  String get accounts_dueDay => 'Payment due day';

  @override
  String get accounts_edit => 'Edit';

  @override
  String get accounts_editTitle => 'Edit account';

  @override
  String get accounts_empty_body => 'Add one by hand, or link your bank to fill it in.';

  @override
  String get accounts_empty_linkBank => 'Link a bank';

  @override
  String get accounts_empty_title => 'No accounts yet';

  @override
  String get accounts_emptyReadOnly =>
      'Your role in this household is read-only, so someone else will need to add them.';

  @override
  String get accounts_follow_action => 'Follow this card';

  @override
  String accounts_follow_note(String name) {
    return '$name in your debt plan is kept by hand.';
  }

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
  String get accounts_groupFailed => 'Couldn\'t load this part. Try again.';

  @override
  String get accounts_hand_add => 'Add spending';

  @override
  String accounts_hand_cardOwe(String amount) {
    return 'Credit card · you owe $amount';
  }

  @override
  String get accounts_hand_chip => 'By hand';

  @override
  String accounts_hand_foreign(String typeValue, String currency, String baseValue) {
    return '$typeValue · in $currency, kept apart from $baseValue totals';
  }

  @override
  String get accounts_hand_heading => 'Kept by hand';

  @override
  String get accounts_hand_import => 'Import a statement';

  @override
  String get accounts_hand_lede =>
      'These don\'t link to a bank. Add spending as you go, or import a statement.';

  @override
  String get accounts_hand_pay => 'Pay this card';

  @override
  String get accounts_hand_update => 'Update the balance';

  @override
  String get accounts_hideArchived => 'Hide archived';

  @override
  String get accounts_import => 'Import';

  @override
  String get accounts_lastFour => 'Last four digits';

  @override
  String get accounts_lastFourHint =>
      'Optional. Shown beside the name to tell similar accounts apart. Clear to remove.';

  @override
  String get accounts_lastFourNone => 'none';

  @override
  String get accounts_lede => 'Where your money sits, and how each one stays up to date.';

  @override
  String get accounts_linked_checkNow => 'Check now';

  @override
  String get accounts_linked_checked => 'Checked with your bank.';

  @override
  String get accounts_linked_checking => 'Checking…';

  @override
  String get accounts_linked_every => 'Updated about every 6 hours.';

  @override
  String get accounts_linked_heading => 'Linked to your bank';

  @override
  String accounts_linked_lastOn(String date, String time) {
    return 'Last check $date at $time.';
  }

  @override
  String accounts_linked_lastToday(String time) {
    return 'Last check today at $time.';
  }

  @override
  String get accounts_linked_matches => 'Matches your bank';

  @override
  String accounts_linked_meta(String typeValue, String bank) {
    return '$typeValue · $bank';
  }

  @override
  String accounts_linked_nextOn(String date, String time) {
    return 'Next check $date around $time.';
  }

  @override
  String accounts_linked_nextToday(String time) {
    return 'Next check around $time.';
  }

  @override
  String get accounts_moreActions => 'More actions';

  @override
  String get accounts_name => 'Name';

  @override
  String get accounts_nameHint =>
      'Whatever you call it. The last four digits tell same-named accounts apart.';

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
  String get accounts_openingBalanceHint => 'What it held when you started tracking.';

  @override
  String get accounts_openingOwed => 'Owed when you started';

  @override
  String get accounts_openingOwedHint =>
      'What you owed when you started tracking, as your bank shows it.';

  @override
  String accounts_owed_apr(String apr) {
    return '$apr%';
  }

  @override
  String get accounts_owed_bank => 'Bank';

  @override
  String accounts_owed_byHandOn(String date) {
    return 'By hand · $date';
  }

  @override
  String get accounts_owed_estimate => 'Estimate';

  @override
  String get accounts_owed_heading => 'What you owe';

  @override
  String get accounts_owed_lede => 'Loans and cards you owe on, from your lender\'s statement.';

  @override
  String accounts_owed_minimum(String amount) {
    return '$amount minimum';
  }

  @override
  String accounts_owed_payment(String amount) {
    return '$amount a month';
  }

  @override
  String get accounts_owed_plan => 'Debt plan';

  @override
  String get accounts_owl_hand =>
      'By hand works for anything, like a mortgage your bank can\'t share.';

  @override
  String get accounts_owl_linked => 'Linked accounts fill in for you.';

  @override
  String get accounts_owl_title => 'Linked or by hand?';

  @override
  String get accounts_save => 'Save account';

  @override
  String get accounts_saved => 'Account saved.';

  @override
  String accounts_showArchived(String count) {
    return 'Show $count archived';
  }

  @override
  String get accounts_sign_cardLabel => 'Who owes whom';

  @override
  String get accounts_sign_held => 'Money in it';

  @override
  String get accounts_sign_inCredit => 'Card owes me';

  @override
  String get accounts_sign_label => 'Money in it or below zero';

  @override
  String get accounts_sign_overdrawn => 'Below zero (overdrawn)';

  @override
  String get accounts_sign_owed => 'I owe this';

  @override
  String get accounts_state => 'Status';

  @override
  String get accounts_statementDay => 'Statement day';

  @override
  String get accounts_tab_cards => 'Credit cards';

  @override
  String get accounts_tab_cardsLede => 'What each card owes, against its limit.';

  @override
  String get accounts_tab_cash => 'Cash & savings';

  @override
  String get accounts_tab_cashLede => 'Current accounts, savings and cash.';

  @override
  String get accounts_tab_investments => 'Investments';

  @override
  String get accounts_tab_investmentsLede => 'Investment accounts, at the balance each one holds.';

  @override
  String get accounts_tab_label => 'Accounts by type';

  @override
  String get accounts_tab_loans => 'Loans';

  @override
  String get accounts_tab_loansLede => 'What you owe your lenders, and when each is paid off.';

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
  String get admin_accountsFooter => 'Admins manage accounts, never household money.';

  @override
  String get admin_accountsHeading => 'People on this server';

  @override
  String get admin_administratorLabel => 'Administrator';

  @override
  String get admin_administratorTag => 'Instance admin';

  @override
  String get admin_bankConnections_heading => 'Bank connections';

  @override
  String get admin_bankConnections_noKey =>
      'Can’t be turned on: this server couldn’t make its key. The server’s log says why.';

  @override
  String get admin_bankConnections_off => 'Off. This server asks no bank for anything.';

  @override
  String get admin_bankConnections_on => 'On. Owners can link their household’s bank accounts.';

  @override
  String get admin_bankConnections_savedOff =>
      'Bank connections are off. No bank is asked for anything more.';

  @override
  String get admin_bankConnections_savedOn =>
      'Bank connections are on. Owners link banks on the Banks page.';

  @override
  String get admin_bankConnections_turnOff => 'Turn off bank connections';

  @override
  String get admin_bankConnections_turnOn => 'Turn on bank connections';

  @override
  String get admin_bankConnections_what_asks =>
      'Your server then asks SimpleFIN for balances and transactions every six hours.';

  @override
  String get admin_bankConnections_what_readOnly =>
      'Access is read-only. SimpleFIN sees your server’s IP address; your budget stays here.';

  @override
  String get admin_bankConnections_what_who =>
      'When on, each household owner links their own SimpleFIN account on the Banks page.';

  @override
  String get admin_bankConnections_whenOff =>
      'Off, nothing is asked. Connections and synced transactions stay for when it’s back on.';

  @override
  String get admin_calendarFeeds_heading => 'Calendar links';

  @override
  String get admin_calendarFeeds_off => 'Off. No calendar link works.';

  @override
  String get admin_calendarFeeds_on => 'On. Members can make a private calendar link.';

  @override
  String get admin_calendarFeeds_savedOff =>
      'Calendar links are off. Every link has stopped working.';

  @override
  String get admin_calendarFeeds_savedOn =>
      'Calendar links are on. Members make theirs in Preferences.';

  @override
  String get admin_calendarFeeds_turnOff => 'Turn off calendar links';

  @override
  String get admin_calendarFeeds_turnOn => 'Turn on calendar links';

  @override
  String get admin_calendarFeeds_what_anyone =>
      'Anyone who has a link can read it, with no sign-in. Each member makes their own.';

  @override
  String get admin_calendarFeeds_what_content =>
      'Names and dates only, and amounts if a member asks. Never accounts or balances.';

  @override
  String get admin_calendarFeeds_what_link =>
      'A link lets a calendar app read the household’s bills, debt payments and paydays.';

  @override
  String get admin_calendarFeeds_what_off =>
      'This server sends nothing. Turning this off ends every link for good.';

  @override
  String get admin_column_email => 'Email';

  @override
  String get admin_column_joined => 'Joined';

  @override
  String get admin_column_name => 'Name';

  @override
  String get admin_conflictChanged => 'What changed:';

  @override
  String get admin_conflictMessage =>
      'These settings changed since you opened them. Nothing was saved; your entries remain.';

  @override
  String get admin_conflictNothingVisible =>
      'Nothing visible changed, but someone saved these settings while you edited.';

  @override
  String get admin_conflictTitle => 'Somebody else saved first';

  @override
  String get admin_features_allOff => '(all off)';

  @override
  String get admin_features_heading => 'Optional features';

  @override
  String get admin_features_lede => 'All off by default. Each says what it sends.';

  @override
  String admin_features_onCount(String count) {
    return '($count on)';
  }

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
  String get admin_field_registrationOpen => 'New sign-ups';

  @override
  String get admin_health_heading => 'System health';

  @override
  String get admin_health_open => 'Open System health';

  @override
  String get admin_housePriceIndex_heading => 'House price index';

  @override
  String admin_housePriceIndex_ip(String host) {
    return '$host sees your server’s IP address.';
  }

  @override
  String admin_housePriceIndex_loadedAt(String date) {
    return 'Last downloaded $date.';
  }

  @override
  String get admin_housePriceIndex_notLoaded => 'Not downloaded yet.';

  @override
  String get admin_housePriceIndex_off => 'Off. This server downloads nothing.';

  @override
  String get admin_housePriceIndex_on =>
      'On. This server downloads the house price index once a month.';

  @override
  String get admin_housePriceIndex_public =>
      'It is a free public file. Nothing about your household or your homes is sent.';

  @override
  String get admin_housePriceIndex_savedOff =>
      'The house price index is off. Nothing more is downloaded.';

  @override
  String get admin_housePriceIndex_savedOn =>
      'The house price index is on. The first download starts within a few minutes.';

  @override
  String get admin_housePriceIndex_turnOff => 'Turn off the house price index';

  @override
  String get admin_housePriceIndex_turnOn => 'Turn on the house price index';

  @override
  String admin_housePriceIndex_whatIsSent(String host) {
    return 'When on, your server downloads FHFA’s House Price Index from $host once a month.';
  }

  @override
  String get admin_housePriceIndex_whenOff =>
      'Off, nothing is downloaded. Homes keep their last estimate, with its date.';

  @override
  String get admin_instanceHeading => 'This server';

  @override
  String get admin_keepMine => 'Save my changes anyway';

  @override
  String get admin_lede => 'This server. Only instance admins see this.';

  @override
  String get admin_logs_heading => 'Logs';

  @override
  String get admin_logs_lede => 'What the server did, kept for a set number of days.';

  @override
  String get admin_logs_open => 'Open Logs';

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
  String get admin_notifications_heading => 'Notifications';

  @override
  String get admin_notifications_lanAdd => 'Add';

  @override
  String get admin_notifications_lanDns =>
      'A name trusts your DNS. If you don’t control your DNS, use an IP address.';

  @override
  String get admin_notifications_lanEntry => 'Address on your network';

  @override
  String get admin_notifications_lanFormat =>
      'A name or address, with :port if it isn’t the usual one. Up to 10.';

  @override
  String get admin_notifications_lanHeading => 'Servers on your own network';

  @override
  String get admin_notifications_lanHelp =>
      'Only these addresses on your own network can receive notifications.';

  @override
  String get admin_notifications_lanNever =>
      'This server itself and cloud metadata addresses are always refused.';

  @override
  String get admin_notifications_lanNone => 'None listed.';

  @override
  String admin_notifications_lanRemove(String host) {
    return 'Remove $host';
  }

  @override
  String get admin_notifications_noKey =>
      'Can’t be turned on: this server couldn’t make its key. The server’s log says why.';

  @override
  String get admin_notifications_off => 'Off. This server sends no notifications.';

  @override
  String get admin_notifications_on =>
      'On. Members can send alerts to their own ntfy server or webhook.';

  @override
  String get admin_notifications_saved => 'Saved.';

  @override
  String get admin_notifications_sent_sealed =>
      'Addresses and tokens are stored encrypted and are never shown again.';

  @override
  String get admin_notifications_sent_what =>
      'By default a message says only that something is due, never what or how much.';

  @override
  String get admin_notifications_sent_where =>
      'Your server sends them to that address: an ntfy topic or a webhook.';

  @override
  String get admin_notifications_sent_who =>
      'When on, each member chooses where their own alerts go, in Preferences.';

  @override
  String get admin_notifications_turnOff => 'Turn off notifications';

  @override
  String get admin_notifications_turnOn => 'Turn on notifications';

  @override
  String get admin_oidcClientId => 'Client ID';

  @override
  String get admin_oidcClientIdHint => 'The identifier your provider issued for Nightjar Budget.';

  @override
  String get admin_oidcIssuer => 'Issuer URL';

  @override
  String get admin_oidcIssuerHint =>
      'Your provider\'s address, like https://id.example.org. Use https: the secret is sent here.';

  @override
  String get admin_oidcLede =>
      'Optional second way in, if you run an identity provider. Visibility is unchanged.';

  @override
  String get admin_oidcLegend => 'Single sign-on';

  @override
  String get admin_oidcNotProven =>
      'No owner has signed in via your provider yet, so password sign-in stays on.';

  @override
  String get admin_oidcOffConfirm => 'Turn it off';

  @override
  String get admin_oidcOffHeading => 'Turn off single sign-on?';

  @override
  String get admin_oidcOffMessage =>
      'Password sign-in turns back on and provider details are cleared. Its users need passwords.';

  @override
  String get admin_oidcOffWarning =>
      'Turning this off turns email and password sign-in back on, so nobody is locked out.';

  @override
  String admin_oidcProven(String date) {
    return 'An owner signed in via your provider on $date; password sign-in can be turned off.';
  }

  @override
  String get admin_oidcProvisioning =>
      'Create an account for anybody who signs in through the provider';

  @override
  String get admin_oidcProvisioningHint =>
      'An account alone sees nothing; joining still needs an invitation.';

  @override
  String get admin_oidcSecret => 'Client secret';

  @override
  String get admin_oidcSecretHint =>
      'Never shown back. Leave empty to keep the current one, or type a new one to replace it.';

  @override
  String get admin_oidcSwitch => 'Offer sign-in through my provider';

  @override
  String get admin_passwordHint =>
      'Always available in Nightjar Budget. You can stop offering it once another way in works.';

  @override
  String get admin_passwordLegend => 'Email and password';

  @override
  String get admin_passwordLockedRule =>
      'An owner must first sign in through your provider. This stops you locking yourself out.';

  @override
  String get admin_passwordLockedTitle => 'This cannot be turned off yet';

  @override
  String get admin_passwordOffRecovery =>
      'If your provider stops working, switch this back on from the machine. Run:';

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
  String get admin_registrationClosed => 'Invite only';

  @override
  String get admin_registrationConsequence =>
      'Anyone who can reach this server can make an account. Keep it closed and invite.';

  @override
  String get admin_registrationHint => 'Who can create an account here.';

  @override
  String get admin_registrationLegend => 'New sign-ups';

  @override
  String get admin_registrationOpen => 'Anyone';

  @override
  String get admin_registrationOpening => 'Saving now will open registration.';

  @override
  String get admin_saved => 'Saved.';

  @override
  String get admin_secretNotSet => 'No secret set.';

  @override
  String get admin_secretSet => 'A secret is set.';

  @override
  String get admin_securityPrices_heading => 'Investment prices';

  @override
  String get admin_securityPrices_noKey =>
      'Needs your own free Tiingo API key in BUDGETOWL_SECURITY_PRICES_API_KEY.';

  @override
  String get admin_securityPrices_off => 'Off. This server looks nothing up.';

  @override
  String get admin_securityPrices_on => 'On. This server looks up closing prices.';

  @override
  String get admin_securityPrices_savedOff => 'Investment prices are off. Nothing more is sent.';

  @override
  String get admin_securityPrices_savedOn =>
      'Investment prices are on. The first prices arrive within the hour.';

  @override
  String admin_securityPrices_sent_asks(String host) {
    return 'When on, your server asks $host for each held ticker’s latest closing price.';
  }

  @override
  String get admin_securityPrices_sent_carries =>
      'At most every 12 hours a ticker. Each request carries the ticker and your API key.';

  @override
  String admin_securityPrices_sent_ip(String host) {
    return '$host sees your server’s IP address. Shares, values and names are never sent.';
  }

  @override
  String admin_securityPrices_sent_learns(String host) {
    return 'Your key ties every ticker to this server, so $host learns which ones it holds.';
  }

  @override
  String admin_securityPrices_sent_timing(String host) {
    return '$host can also see roughly when a ticker starts and stops being held.';
  }

  @override
  String get admin_securityPrices_sent_which =>
      'Only tickers in US dollar investments valued from their holdings, one request each.';

  @override
  String get admin_securityPrices_turnOff => 'Turn off investment prices';

  @override
  String get admin_securityPrices_turnOn => 'Turn on investment prices';

  @override
  String get admin_securityPrices_whenOff =>
      'Off, nothing is sent. Prices already stored stay, with their dates.';

  @override
  String get admin_sends_bankConnections => 'SimpleFIN, with each household\'s own account.';

  @override
  String get admin_sends_calendarFeeds => 'A private link for each member\'s calendar app.';

  @override
  String get admin_sends_housePriceIndex => 'Downloads a public file. Sends nothing about you.';

  @override
  String get admin_sends_metalPrices => 'Sends only the metal names.';

  @override
  String get admin_sends_notifications => 'Each member chooses where theirs go.';

  @override
  String get admin_sends_securityPrices => 'Sends only the ticker symbols.';

  @override
  String get admin_sends_vinLookup => 'Sends only the VIN, to the US government\'s decoder.';

  @override
  String get admin_setupLabel => 'Set up';

  @override
  String get admin_setupUnrecorded => 'Not recorded';

  @override
  String get admin_signingInHeading => 'Sign-ups and sign-in';

  @override
  String get admin_status_ACTIVE => 'Active';

  @override
  String get admin_status_DISABLED => 'Disabled';

  @override
  String get admin_status_unknown => 'Unknown status';

  @override
  String get admin_tile_backup => 'Last backup';

  @override
  String get admin_tile_checking => 'Checking…';

  @override
  String get admin_tile_health => 'Health';

  @override
  String get admin_tile_healthy => 'Healthy';

  @override
  String admin_tile_lookAt_many(String count) {
    return '$count things to look at';
  }

  @override
  String get admin_tile_lookAt_one => '1 thing to look at';

  @override
  String get admin_tile_noBackup => 'No backup yet';

  @override
  String get admin_tile_unknown => 'Couldn\'t check';

  @override
  String admin_tile_version(String version) {
    return 'Version $version';
  }

  @override
  String admin_tiles_today(String time) {
    return 'Today, $time';
  }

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
  String get admin_useLatest => 'Take the latest';

  @override
  String get admin_versionLabel => 'Version';

  @override
  String get admin_vinLookup_heading => 'VIN lookup';

  @override
  String get admin_vinLookup_off => 'Off. This server sends no VIN anywhere.';

  @override
  String get admin_vinLookup_on => 'On. Members can look up a car’s VIN.';

  @override
  String get admin_vinLookup_savedOff => 'VIN lookup is off. Nothing more is sent.';

  @override
  String get admin_vinLookup_savedOn =>
      'VIN lookup is on. Members see Fill in from the VIN in a car’s details.';

  @override
  String admin_vinLookup_sent_ip(String host) {
    return '$host sees your server’s IP address.';
  }

  @override
  String get admin_vinLookup_sent_only =>
      'Only the VIN is sent. Nothing about the car’s value or your household.';

  @override
  String admin_vinLookup_sent_when(String host) {
    return 'Only when a member taps Fill in from the VIN, your server sends the VIN to $host.';
  }

  @override
  String admin_vinLookup_sent_who(String host) {
    return '$host is NHTSA’s free vehicle decoder, run by the US government.';
  }

  @override
  String get admin_vinLookup_turnOff => 'Turn off VIN lookup';

  @override
  String get admin_vinLookup_turnOn => 'Turn on VIN lookup';

  @override
  String get admin_vinLookup_whenOff => 'Off, nothing is sent. Details already saved stay.';

  @override
  String advice_overBy_bank(String amount, String account) {
    return '$amount more than planned came out of $account.';
  }

  @override
  String advice_overBy_card(String amount, String account) {
    return '$amount more than planned is on $account.';
  }

  @override
  String advice_overBy_cardDue(String amount, String account, String date) {
    return '$amount more than planned is on $account, due $date.';
  }

  @override
  String advice_overBy_cardShort(String date, String owed) {
    return 'Your pay before $date won\'t cover the $owed it owes, so interest may start.';
  }

  @override
  String advice_overBy_coverFrom(String account, String balance) {
    return 'You could cover it from $account, which holds $balance.';
  }

  @override
  String advice_overBy_heading(String amount) {
    return 'Where the $amount over came from';
  }

  @override
  String get advice_overBy_help =>
      'When What\'s left is below zero, this says where that came from. Spending past your plan is shown by the account it was in, starting with the most recent charges: the money spent once the plan had run out. A bank account names a savings account that could cover it. A card shows its due date, and is flagged only when your balance and the pay expected before that date, less the bills due first, won\'t pay what it owes. Anything left over is your plan needing more than your income. These are figures: to move money, make a transfer or pay the card.';

  @override
  String advice_overBy_noAccount(String amount) {
    return '$amount was spent from envelopes without an account.';
  }

  @override
  String get advice_overBy_note =>
      'Worked out from your plan and your accounts. Nothing here moves money.';

  @override
  String advice_overBy_planned(String amount) {
    return '$amount is planned spending your income doesn\'t cover. No money has moved for it.';
  }

  @override
  String advice_tips_cardSpending(String amount, String left) {
    return 'Your card spending outside your plan ($amount) is more than what\'s left ($left).';
  }

  @override
  String get advice_tips_cardSpendingSee => 'See what\'s outside your plan';

  @override
  String advice_tips_cardSpendingShare(String card, String amount) {
    return '$card: $amount this month';
  }

  @override
  String get advice_tips_dismiss => 'Dismiss';

  @override
  String get advice_tips_dismissLabel => 'Dismiss this tip for everyone in the household';

  @override
  String get advice_tips_dismissed => 'Tip dismissed.';

  @override
  String get advice_tips_heading => 'Tips';

  @override
  String get advice_tips_help =>
      'Tips are worked out from your own figures by fixed rules, never by an outside service. A card tip appears when the card has an APR and a due day, and a checking account can pay its whole balance today and still meet every bill due from it before that date. The interest is an estimate: the balance, at the card\'s APR, for as long as its unpaid items have been carried by the due date. A tip you dismiss stays hidden for everyone in your household until the next due date or month.';

  @override
  String get advice_tips_note => 'A tip never moves money. Pay opens Pay a card, where you choose.';

  @override
  String advice_tips_payButton(String card) {
    return 'Pay $card';
  }

  @override
  String advice_tips_payCard(
    String card,
    String amount,
    String account,
    String date,
    String interest,
  ) {
    return 'Pay $card $amount from $account before $date to avoid about $interest of interest.';
  }

  @override
  String advice_tips_payCardMath(String amount, String apr, String days, String interest) {
    return '$amount × $apr% a year ÷ 365 × $days days carried: about $interest.';
  }

  @override
  String advice_tips_runwayBefore(String date, String bills, String income) {
    return 'By $date: $bills of bills due from it and $income of pay expected.';
  }

  @override
  String advice_tips_runwayHas(String account, String balance) {
    return '$account has $balance.';
  }

  @override
  String advice_tips_runwayLowest(String lowest) {
    return 'Paid today, it still never drops below $lowest.';
  }

  @override
  String get app_name => 'Nightjar Budget';

  @override
  String get app_skipToContent => 'Skip to main content';

  @override
  String get assets_action_estimate => 'Estimate the value';

  @override
  String get assets_action_follow => 'Follow house prices';

  @override
  String get assets_action_sold => 'I sold it';

  @override
  String get assets_action_update => 'Update the value';

  @override
  String get assets_add => 'Add an asset';

  @override
  String get assets_addSomething => 'Add something';

  @override
  String get assets_buy_action => 'Add more';

  @override
  String get assets_buy_date => 'Date bought';

  @override
  String assets_buy_done_alone(String what) {
    return 'Added $what. No money moved.';
  }

  @override
  String assets_buy_done_from(String what, String amount, String account) {
    return 'Added $what. $amount paid from $account.';
  }

  @override
  String get assets_buy_from => 'From';

  @override
  String get assets_buy_fromNone => 'No account';

  @override
  String get assets_buy_noMoney => 'No money will move. This records the purchase only.';

  @override
  String get assets_buy_paid => 'What you paid (optional)';

  @override
  String get assets_buy_paidHint => 'Optional. Leave blank if you\'re not sure.';

  @override
  String assets_buy_paidIn(String currency) {
    return 'What you paid, optional ($currency)';
  }

  @override
  String get assets_buy_quantity => 'How much to add';

  @override
  String get assets_buy_submit => 'Add';

  @override
  String assets_buy_title(String name) {
    return 'Add more $name';
  }

  @override
  String get assets_buy_willTake => 'The amount is taken out of this account\'s balance.';

  @override
  String get assets_byType_heading => 'By type';

  @override
  String get assets_chip_estimate => 'Estimate';

  @override
  String assets_created(String name) {
    return '$name added.';
  }

  @override
  String get assets_debt_noValue => 'What\'s yours outright shows once this has a value.';

  @override
  String get assets_debt_otherCurrency =>
      'The loan is in another currency, so what\'s yours isn\'t worked out.';

  @override
  String get assets_debt_outright => 'Yours outright';

  @override
  String assets_debt_owed(String debt) {
    return '$debt still owed';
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
  String get assets_empty_body => 'A home, a car, gold or anything you\'d sell.';

  @override
  String get assets_empty_heading => 'Nothing here yet';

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
  String assets_estimated_purchase(String price, String month, String rate) {
    return 'Estimated: bought for $price in $month, about $rate% a year';
  }

  @override
  String assets_estimated_value(String price, String month, String rate) {
    return 'Estimated from $price in $month, about $rate% a year';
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
  String assets_group_countOne(String count) {
    return '$count thing';
  }

  @override
  String assets_group_countOther(String count) {
    return '$count things';
  }

  @override
  String get assets_group_homeAndVehicles => 'Home and vehicles';

  @override
  String get assets_group_homes => 'Homes';

  @override
  String get assets_group_investments => 'Investments';

  @override
  String get assets_group_metals => 'Precious metals';

  @override
  String get assets_group_other => 'Everything else';

  @override
  String get assets_group_vehicles => 'Vehicles';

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
  String get assets_history2_accountUnknown => 'an account';

  @override
  String assets_history2_bought(String quantity) {
    return 'Bought $quantity';
  }

  @override
  String assets_history2_deleteAlone(String quantity, String date) {
    return '$quantity bought on $date is removed. No account changes.';
  }

  @override
  String assets_history2_deleteFrom(String quantity, String amount, String account) {
    return '$quantity is removed, and $amount goes back into $account.';
  }

  @override
  String get assets_history2_deleteHeading => 'Delete this purchase?';

  @override
  String get assets_history2_empty => 'Nothing recorded yet.';

  @override
  String assets_history2_from(String account) {
    return 'From $account';
  }

  @override
  String get assets_history2_heading => 'History';

  @override
  String assets_history2_into(String account) {
    return 'Into $account';
  }

  @override
  String get assets_history2_link => 'Buy and sell';

  @override
  String get assets_history2_noAccount => 'No account changed';

  @override
  String get assets_history2_noPrice => 'No price recorded';

  @override
  String assets_history2_opening(String date) {
    return 'Owned before $date';
  }

  @override
  String assets_history2_paid(String amount) {
    return 'Paid $amount';
  }

  @override
  String assets_history2_paidIn(String currency) {
    return 'What you paid ($currency)';
  }

  @override
  String get assets_history2_paidNote => 'This records the price only. No money moves.';

  @override
  String get assets_history2_paidSaved => 'Saved. What you paid is recorded.';

  @override
  String get assets_history2_paidTitle => 'What you paid';

  @override
  String assets_history2_received(String amount) {
    return 'Received $amount';
  }

  @override
  String get assets_history2_setPaid => 'Set what you paid';

  @override
  String assets_history2_sold(String quantity) {
    return 'Sold $quantity';
  }

  @override
  String get assets_history2_soldNote => 'You\'ve sold all of this. Add more to hold it again.';

  @override
  String get assets_history2_title => 'Buy and sell';

  @override
  String assets_history2_undoAlone(String quantity) {
    return '$quantity is added back. No account changes.';
  }

  @override
  String get assets_history2_undoHeading => 'Undo this sale?';

  @override
  String assets_history2_undoInto(String quantity, String amount, String account) {
    return '$quantity is added back, and $amount comes out of $account.';
  }

  @override
  String get assets_history2_undoSale => 'Undo sale';

  @override
  String assets_history2_undone(String quantity) {
    return 'Sale undone. You now hold $quantity.';
  }

  @override
  String get assets_index_area => 'Area';

  @override
  String get assets_index_area_METRO => 'Metro area';

  @override
  String get assets_index_area_STATE => 'State';

  @override
  String get assets_index_choosePlace => 'Choose one';

  @override
  String get assets_index_follow => 'Follow house prices in your area';

  @override
  String get assets_index_fromValue =>
      'It starts from the value and date above, such as what you paid and when.';

  @override
  String get assets_index_heldBack =>
      'The latest figures moved this estimate more than expected, so the last one is kept.';

  @override
  String get assets_index_legend => 'House price index';

  @override
  String get assets_index_notYet =>
      'Your server hasn’t downloaded the index yet. Try again in a few minutes.';

  @override
  String get assets_index_place => 'Place';

  @override
  String get assets_index_sends => 'Downloads a public price index. Sends nothing about your home.';

  @override
  String get assets_index_typedStops =>
      'Typing a new value later stops this. Tick it again to follow from the new value.';

  @override
  String assets_index_waiting(String place) {
    return 'Follows house prices in $place. No newer figures yet.';
  }

  @override
  String get assets_index_waitingNoPlace => 'Follows the house price index. No newer figures yet.';

  @override
  String get assets_index_what =>
      'Your home’s value moves with FHFA’s index for your state or metro area.';

  @override
  String get assets_invest_add => 'Add holding';

  @override
  String get assets_invest_addEntry => 'Add';

  @override
  String get assets_invest_addHeading => 'Add a holding';

  @override
  String assets_invest_added(String name) {
    return '$name added.';
  }

  @override
  String get assets_invest_allocation => 'By type';

  @override
  String assets_invest_allocationUnpriced(String count) {
    return '$count without a price aren’t in this.';
  }

  @override
  String get assets_invest_amount => 'Amount';

  @override
  String get assets_invest_amountProblem => 'Enter an amount above zero.';

  @override
  String get assets_invest_bankNote =>
      'Your bank sets this value on every sync. The holdings show what it’s made of.';

  @override
  String get assets_invest_bankValuedHint =>
      'Your bank sets this value, so it can’t be worked out from what it holds.';

  @override
  String get assets_invest_cash => 'Cash';

  @override
  String assets_invest_changeDown(String amount) {
    return 'Down $amount';
  }

  @override
  String get assets_invest_changeNone => 'No change';

  @override
  String get assets_invest_changeOver => 'Change over';

  @override
  String assets_invest_changeUp(String amount) {
    return 'Up $amount';
  }

  @override
  String get assets_invest_currencyHint =>
      'Prices looked up online are in US dollars, so they only apply in USD.';

  @override
  String get assets_invest_date => 'Date';

  @override
  String get assets_invest_delete => 'Delete holding';

  @override
  String assets_invest_deleteBody(String name) {
    return '$name and everything recorded for it will be deleted. No money moves.';
  }

  @override
  String assets_invest_deleteEntryFor(String entry) {
    return 'Delete $entry';
  }

  @override
  String get assets_invest_deleteHeading => 'Delete this holding?';

  @override
  String assets_invest_deleted(String name) {
    return '$name deleted.';
  }

  @override
  String get assets_invest_details => 'Details';

  @override
  String assets_invest_detailsFor(String name) {
    return '$name, details';
  }

  @override
  String get assets_invest_entries => 'Bought and sold';

  @override
  String assets_invest_entry_added(String quantity) {
    return 'Added $quantity';
  }

  @override
  String assets_invest_entry_bought(String quantity) {
    return 'Bought $quantity';
  }

  @override
  String assets_invest_entry_fromBank(String date) {
    return '$date · from your bank';
  }

  @override
  String assets_invest_entry_heldFromBank(String held) {
    return '$held · from your bank';
  }

  @override
  String assets_invest_entry_sold(String quantity) {
    return 'Sold $quantity';
  }

  @override
  String assets_invest_entry_takenOut(String quantity) {
    return 'Took out $quantity';
  }

  @override
  String get assets_invest_entryAdded => 'Entry added.';

  @override
  String get assets_invest_entryDeleted => 'Entry deleted.';

  @override
  String get assets_invest_entryKind => 'What happened';

  @override
  String get assets_invest_feedOff =>
      'Type a price for each holding, or ask your administrator about prices.';

  @override
  String assets_invest_feedOn(String host) {
    return 'Closing prices come from $host, as your administrator allowed.';
  }

  @override
  String get assets_invest_fromHoldings => 'From what it holds';

  @override
  String get assets_invest_fromYourBank => 'From your bank';

  @override
  String get assets_invest_heldSince => 'Held since';

  @override
  String get assets_invest_holdings => 'What it holds';

  @override
  String get assets_invest_kind_added => 'Added';

  @override
  String get assets_invest_kind_bought => 'Bought';

  @override
  String get assets_invest_kind_sold => 'Sold';

  @override
  String get assets_invest_kind_takenOut => 'Taken out';

  @override
  String get assets_invest_manualNote =>
      'You type this value. Add a holding to work it out from what it holds.';

  @override
  String get assets_invest_name => 'Name, optional';

  @override
  String get assets_invest_noMoney =>
      'This records what it holds. No money moves, so no account changes.';

  @override
  String get assets_invest_noPrice => 'No price yet';

  @override
  String get assets_invest_noValue => 'No price';

  @override
  String get assets_invest_none => 'Nothing yet. Add the funds, shares and cash it holds below.';

  @override
  String get assets_invest_noneYet => 'No holdings yet';

  @override
  String get assets_invest_notFound => 'That investment isn’t here.';

  @override
  String get assets_invest_price_BANK => 'from your bank';

  @override
  String get assets_invest_price_FEED => 'closing price';

  @override
  String get assets_invest_price_MANUAL => 'typed';

  @override
  String get assets_invest_priceHint => 'Leave it blank if prices arrive by themselves.';

  @override
  String assets_invest_priceLine(String price, String source, String date) {
    return '$price a share · $source · $date';
  }

  @override
  String assets_invest_priceOptional(String currency) {
    return 'Price per share, optional ($currency)';
  }

  @override
  String assets_invest_pricePer(String currency) {
    return 'Price per share ($currency)';
  }

  @override
  String get assets_invest_priceProblem => 'Enter a price above zero, with up to 4 decimal places.';

  @override
  String assets_invest_priceSet(String name) {
    return 'Price set for $name.';
  }

  @override
  String get assets_invest_quantity => 'Shares or units';

  @override
  String get assets_invest_quantityProblem =>
      'Enter a number above zero, with up to 8 decimal places.';

  @override
  String get assets_invest_saveType => 'Save type';

  @override
  String get assets_invest_setPrice => 'Set price';

  @override
  String assets_invest_shares(String quantity) {
    return '$quantity shares';
  }

  @override
  String get assets_invest_ticker => 'Ticker or fund code';

  @override
  String get assets_invest_tickerHint => 'As your broker shows it: VTI, BRK.B, VFIAX';

  @override
  String get assets_invest_tickerProblem =>
      'Enter a ticker of up to 15 letters, numbers, dots or dashes.';

  @override
  String get assets_invest_title => 'Holdings';

  @override
  String get assets_invest_type_BOND => 'Bond';

  @override
  String get assets_invest_type_CASH => 'Cash';

  @override
  String get assets_invest_type_FUND => 'Fund';

  @override
  String get assets_invest_type_OTHER => 'Other';

  @override
  String get assets_invest_type_STOCK => 'Stock';

  @override
  String get assets_invest_typeLabel => 'Type';

  @override
  String assets_invest_typeSaved(String name) {
    return 'Type saved for $name.';
  }

  @override
  String assets_invest_unpriced(String count) {
    return '$count holdings have no price, so they aren’t counted';
  }

  @override
  String get assets_invest_unpricedOne => '1 holding has no price, so it isn’t counted';

  @override
  String get assets_invest_valuationHint =>
      'From what it holds: add each fund or share, and its value follows the prices.';

  @override
  String get assets_invest_valueHeading => 'Value';

  @override
  String get assets_jump_label => 'Go to a group';

  @override
  String get assets_kind_INVESTMENT => 'Investments';

  @override
  String get assets_kind_OTHER => 'Other assets';

  @override
  String get assets_kind_PRECIOUS_METAL => 'Precious metals';

  @override
  String get assets_kind_PROPERTY => 'Homes and property';

  @override
  String get assets_kind_VEHICLE => 'Vehicles';

  @override
  String assets_meta_grams(String quantity, String metal) {
    return '$quantity g of $metal';
  }

  @override
  String assets_meta_ounces(String quantity, String metal) {
    return '$quantity oz of $metal';
  }

  @override
  String assets_meta_tied(String kind, String debt) {
    return '$kind · tied to the $debt';
  }

  @override
  String get assets_metal_GOLD => 'Gold';

  @override
  String get assets_metal_PALLADIUM => 'Palladium';

  @override
  String get assets_metal_PLATINUM => 'Platinum';

  @override
  String get assets_metal_SILVER => 'Silver';

  @override
  String get assets_metalName_GOLD => 'gold';

  @override
  String get assets_metalName_PALLADIUM => 'palladium';

  @override
  String get assets_metalName_PLATINUM => 'platinum';

  @override
  String get assets_metalName_SILVER => 'silver';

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
  String get assets_noun_INVESTMENT => 'Investment';

  @override
  String get assets_noun_OTHER => 'Other';

  @override
  String get assets_noun_PROPERTY => 'Home';

  @override
  String get assets_noun_VEHICLE => 'Vehicle';

  @override
  String get assets_overTime_heading => 'Value over time';

  @override
  String get assets_overTime_line => 'Things you own';

  @override
  String get assets_overTime_note => 'What everything here was worth at each month end.';

  @override
  String assets_overTime_said(String from, String fromMonth, String to, String toMonth) {
    return 'Things you own: $from in $fromMonth to $to in $toMonth';
  }

  @override
  String assets_phone_holdingFor(String name) {
    return 'Buy and sell, $name';
  }

  @override
  String get assets_phone_needsAmount => 'An account needs an amount above zero.';

  @override
  String assets_phone_noMatching(String currency) {
    return 'No open account is in $currency, so no money can move.';
  }

  @override
  String assets_phone_setPriceFor(String quantity, String date) {
    return 'Set what you paid, $quantity owned before $date';
  }

  @override
  String assets_phone_undoEntryFor(String kind, String quantity, String date) {
    return 'Undo $kind $quantity, $date';
  }

  @override
  String assets_phone_undoSaleFor(String name) {
    return 'Undo sale of $name';
  }

  @override
  String get assets_phone_wholeNote =>
      'The whole asset is sold. It moves to Sold and keeps its history.';

  @override
  String assets_saved(String name) {
    return '$name saved.';
  }

  @override
  String get assets_sell_action => 'Sell';

  @override
  String get assets_sell_amount => 'What you got';

  @override
  String assets_sell_amountIn(String currency) {
    return 'What you got ($currency)';
  }

  @override
  String get assets_sell_date => 'Date sold';

  @override
  String assets_sell_done_alone(String what, String amount) {
    return 'Sold $what for $amount. No money moved.';
  }

  @override
  String assets_sell_done_into(String what, String amount, String account) {
    return 'Sold $what for $amount into $account.';
  }

  @override
  String get assets_sell_even => 'No gain or loss.';

  @override
  String assets_sell_gain(String amount) {
    return 'Gain $amount.';
  }

  @override
  String get assets_sell_into => 'Into';

  @override
  String get assets_sell_intoNone => 'No account';

  @override
  String get assets_sell_listHeading => 'Sold';

  @override
  String assets_sell_loss(String amount) {
    return 'Loss $amount.';
  }

  @override
  String get assets_sell_noMoney => 'No money will move. This records the sale only.';

  @override
  String get assets_sell_quantity => 'How much to sell';

  @override
  String assets_sell_quantityHint(String held) {
    return 'Leave blank to sell all $held.';
  }

  @override
  String get assets_sell_soldNoDate => 'Sold';

  @override
  String get assets_sell_soldNote => 'This is sold. Undo the sale to count it again.';

  @override
  String assets_sell_soldOn(String date, String amount) {
    return 'Sold $date for $amount';
  }

  @override
  String assets_sell_soldOnly(String date) {
    return 'Sold $date';
  }

  @override
  String get assets_sell_submit => 'Sell';

  @override
  String assets_sell_title(String name) {
    return 'Sell $name';
  }

  @override
  String get assets_sell_undo => 'Undo sale';

  @override
  String assets_sell_undoAlone(String name) {
    return '$name is back in your assets. No account changes.';
  }

  @override
  String get assets_sell_undoHeading => 'Undo this sale?';

  @override
  String assets_sell_undoInto(String name, String amount, String account) {
    return '$name is back in your assets, and $amount comes out of $account.';
  }

  @override
  String assets_sell_undone(String name) {
    return 'Sale undone. $name is back in your assets.';
  }

  @override
  String get assets_sell_willAdd => 'The amount is added to this account\'s balance.';

  @override
  String assets_source_bank(String date) {
    return 'From your bank · $date';
  }

  @override
  String assets_source_estimate(String date) {
    return 'Estimate · $date';
  }

  @override
  String assets_source_live(String whenValue) {
    return 'Live price · $whenValue';
  }

  @override
  String assets_source_yours(String date) {
    return 'Your value · $date';
  }

  @override
  String get assets_title => 'Things you own';

  @override
  String get assets_unit_GRAM => 'grams';

  @override
  String get assets_unit_TROY_OUNCE => 'troy oz';

  @override
  String assets_updated(String month) {
    return 'Updated $month';
  }

  @override
  String get assets_valuation_HOLDINGS => 'From what it holds';

  @override
  String get assets_valuation_LIVE_PRICE => 'The live spot price';

  @override
  String get assets_valuation_MANUAL => 'A value I type';

  @override
  String get assets_values_add => 'Add a value';

  @override
  String get assets_values_added => 'Value added.';

  @override
  String get assets_values_back => 'Assets';

  @override
  String assets_values_chartLabel(String name) {
    return '$name value over time';
  }

  @override
  String get assets_values_date => 'Date';

  @override
  String get assets_values_dateFuture => 'Choose today or an earlier date.';

  @override
  String get assets_values_delete_confirm => 'Delete';

  @override
  String get assets_values_delete_heading => 'Delete this value?';

  @override
  String assets_values_delete_message(String value, String date) {
    return '$value on $date will be deleted.';
  }

  @override
  String assets_values_deleteFor(String value, String date) {
    return 'Delete value $value, $date';
  }

  @override
  String get assets_values_empty => 'No values in this range yet.';

  @override
  String get assets_values_emptyList => 'No values yet.';

  @override
  String get assets_values_heading => 'Value over time';

  @override
  String get assets_values_lastHint =>
      'An asset keeps at least one value. Delete the asset to remove them all.';

  @override
  String get assets_values_link => 'Value history';

  @override
  String assets_values_linkFor(String name) {
    return 'Value history, $name';
  }

  @override
  String get assets_values_list => 'Values';

  @override
  String get assets_values_notFound => 'That asset isn\'t here, or it has no value history.';

  @override
  String get assets_values_now => 'Value now';

  @override
  String get assets_values_onePoint => 'One value so far. Add earlier values to draw a line.';

  @override
  String get assets_values_removed => 'Value deleted.';

  @override
  String assets_values_said(String name, String from, String fromDate, String to, String toDate) {
    return '$name: $from on $fromDate to $to on $toDate';
  }

  @override
  String get assets_values_save => 'Add value';

  @override
  String get assets_values_source_ESTIMATE => 'Estimated';

  @override
  String get assets_values_source_INDEX => 'Estimated from the house price index';

  @override
  String get assets_values_source_MANUAL => 'Entered by you';

  @override
  String get assets_values_source_other => 'From a price source';

  @override
  String get assets_values_steps =>
      'A value holds until the next one, so each line moves in steps.';

  @override
  String get assets_values_title => 'Value history';

  @override
  String get assets_values_total => 'Total';

  @override
  String get assets_values_value => 'Value';

  @override
  String assets_vehicle_bought(String price, String date) {
    return 'Bought for $price on $date';
  }

  @override
  String get assets_vehicle_boughtNew => 'Bought new';

  @override
  String get assets_vehicle_boughtUsed => 'Bought used';

  @override
  String get assets_vehicle_cancel => 'Cancel';

  @override
  String get assets_vehicle_condition_new => 'New';

  @override
  String get assets_vehicle_condition_unknown => 'Not sure';

  @override
  String get assets_vehicle_condition_used => 'Used';

  @override
  String get assets_vehicle_detailsLink => 'Edit car details: VIN, price paid, estimate';

  @override
  String get assets_vehicle_edit => 'Edit details';

  @override
  String get assets_vehicle_estimate_how =>
      'Cars lose about 15% a year, and a new one about 20% in its first year.';

  @override
  String get assets_vehicle_estimate_needsPurchase =>
      'Add the price paid and the date bought to estimate its value.';

  @override
  String get assets_vehicle_estimate_note =>
      'Worked out on your server from what you paid. Nothing is sent anywhere.';

  @override
  String get assets_vehicle_estimate_toggle => 'Estimate its value for me';

  @override
  String get assets_vehicle_estimate_typedOff =>
      'Entering a value yourself turns the estimate off.';

  @override
  String get assets_vehicle_field_condition => 'Bought new or used?';

  @override
  String get assets_vehicle_field_make => 'Make';

  @override
  String get assets_vehicle_field_model => 'Model';

  @override
  String get assets_vehicle_field_modelYear => 'Model year';

  @override
  String get assets_vehicle_field_purchaseDate => 'Date bought';

  @override
  String get assets_vehicle_field_purchasePrice => 'Price paid';

  @override
  String get assets_vehicle_field_trim => 'Trim';

  @override
  String get assets_vehicle_field_vin => 'VIN';

  @override
  String get assets_vehicle_field_vinHint =>
      '17 letters and digits, on your registration or insurance card.';

  @override
  String assets_vehicle_field_vinSaved(String ending) {
    return 'The saved VIN ends in $ending. Type a new one to replace it.';
  }

  @override
  String get assets_vehicle_field_yearlyRate => 'Yearly drop (%)';

  @override
  String get assets_vehicle_field_yearlyRateHint => 'From 5 to 40.';

  @override
  String get assets_vehicle_forgetVin => 'Forget the saved VIN';

  @override
  String get assets_vehicle_invalidRate => 'Enter a number from 5 to 40, with at most one decimal.';

  @override
  String get assets_vehicle_invalidVin => 'A VIN is 17 letters and digits, without I, O or Q.';

  @override
  String get assets_vehicle_invalidYear => 'Enter a year from 1900 to 2100.';

  @override
  String get assets_vehicle_lookedUp => 'Filled in from the VIN. Check it, then save.';

  @override
  String get assets_vehicle_lookup => 'Fill in from the VIN';

  @override
  String get assets_vehicle_none => 'No details yet.';

  @override
  String get assets_vehicle_notEstimated => 'Not estimated. Its value is what you enter.';

  @override
  String get assets_vehicle_save => 'Save details';

  @override
  String get assets_vehicle_saved => 'Details saved.';

  @override
  String get assets_vehicle_sends => 'Sends only the VIN, to the US government\'s free decoder.';

  @override
  String assets_vehicle_showsFrom(String date) {
    return 'Showing the value you entered until the estimate takes over on $date.';
  }

  @override
  String get assets_vehicle_startFrom => 'Start from';

  @override
  String get assets_vehicle_startFrom_PURCHASE => 'What I paid';

  @override
  String get assets_vehicle_startFrom_VALUE => 'My latest value';

  @override
  String get assets_vehicle_title => 'About this car';

  @override
  String assets_vehicle_vinEnding(String ending) {
    return 'VIN ends in $ending';
  }

  @override
  String assets_worth(String amount) {
    return 'Worth $amount today. It counts toward your net worth.';
  }

  @override
  String get bank_answer_NEW => 'New one';

  @override
  String get bank_answer_SAME => 'Same one';

  @override
  String get bank_answer_SKIP => 'Skip for good';

  @override
  String get bank_answer_after_NEW => 'Keep both';

  @override
  String get bank_answer_after_SAME => 'Keep yours, with the bank\'s details';

  @override
  String get bank_answer_after_SKIP => 'Remove the bank\'s copy';

  @override
  String get bank_answered_NEW => 'Added as a new transaction.';

  @override
  String get bank_answered_SAME => 'Matched to your entry.';

  @override
  String get bank_answered_SKIP => 'Skipped. It won\'t be asked again.';

  @override
  String get bank_answered_after_NEW => 'Kept both.';

  @override
  String get bank_answered_after_SAME => 'Kept yours and removed the bank\'s copy.';

  @override
  String get bank_answered_after_SKIP => 'Removed the bank\'s copy.';

  @override
  String bank_atBank(String date) {
    return 'at the bank, $date';
  }

  @override
  String get bank_back => 'Back to bank connections';

  @override
  String get bank_byHand_heading => 'Kept by hand';

  @override
  String get bank_byHand_import => 'Import';

  @override
  String get bank_byHand_lede =>
      'Not every bank can link. Add spending or import a statement for these.';

  @override
  String get bank_byHand_update => 'Update the balance';

  @override
  String bank_byHand_updated(String date) {
    return 'Last updated $date';
  }

  @override
  String bank_check_failing(String date) {
    return 'Couldn\'t reach your bank since $date. See Bank connections.';
  }

  @override
  String get bank_check_failingNever => 'Couldn\'t reach your bank yet. See Bank connections.';

  @override
  String bank_check_figure(String date) {
    return 'Your bank\'s latest figure is from $date';
  }

  @override
  String get bank_check_never => 'Not checked with your bank yet';

  @override
  String bank_check_on(String date, String time) {
    return 'Checked with your bank on $date at $time';
  }

  @override
  String bank_check_today(String time) {
    return 'Checked with your bank today at $time';
  }

  @override
  String get bank_checkNow => 'Check now';

  @override
  String get bank_checking => 'Checking…';

  @override
  String get bank_chip_failing => 'Can\'t reach the bank';

  @override
  String get bank_chip_paused => 'Paused';

  @override
  String get bank_chip_working => 'Working';

  @override
  String get bank_connect => 'Connect';

  @override
  String get bank_connect_noAnswer =>
      'No answer. Check the list; if it isn\'t there, make a new token.';

  @override
  String get bank_connect_pasteAgain =>
      'Paste the token again to retry. It is never kept on this phone.';

  @override
  String get bank_connectHeading => 'Connect your bank';

  @override
  String get bank_connected => 'Connected. Choose what to link.';

  @override
  String get bank_connecting => 'Connecting…';

  @override
  String get bank_detail_KEY_UNAVAILABLE =>
      'The server is missing the key this was saved with. Restore that key.';

  @override
  String get bank_detail_NEEDS_RECONNECT =>
      'SimpleFIN refused access. Reconnect with a new setup token.';

  @override
  String get bank_detail_OWNER_LOST_ROLE =>
      'Its owner is no longer an owner. Reconnect it or disconnect it.';

  @override
  String get bank_detail_PARTIAL => 'Some accounts or rows could not be synced. The rest came in.';

  @override
  String get bank_detail_PROVIDER_DOWN =>
      'SimpleFIN could not be reached or read. It will try again.';

  @override
  String get bank_detail_RATE_LIMITED => 'SimpleFIN asked for fewer requests. Syncing waits a day.';

  @override
  String get bank_detail_RESTORED => 'Paused after a restore. An owner confirms it to sync again.';

  @override
  String get bank_disconnect => 'Disconnect';

  @override
  String get bank_disconnectHeading => 'Disconnect this bank?';

  @override
  String get bank_disconnectMessage =>
      'Transactions stay. Links and questions go. Also disable the token at SimpleFIN.';

  @override
  String get bank_disconnected => 'Disconnected.';

  @override
  String get bank_error_account_already_linked => 'That account is already linked.';

  @override
  String get bank_error_account_bank_linked =>
      'Unlink it from the bank first, in Bank connections.';

  @override
  String get bank_error_acknowledgement_required => 'Read and accept the notice first.';

  @override
  String bank_error_bank_calls_limited(String whenValue) {
    return 'Nightjar asks SimpleFIN only so often, to keep your access safe. Try again at $whenValue.';
  }

  @override
  String get bank_error_bank_match_stale =>
      'The bank rows changed. Check your choice and try again.';

  @override
  String get bank_error_bank_pair_changed =>
      'That was changed since it was matched. Undo the card payment instead.';

  @override
  String get bank_error_bank_pair_stale => 'That changed since you looked. Check the list again.';

  @override
  String get bank_error_bank_row_fixed =>
      'The bank set this amount and date, so they can\'t change.';

  @override
  String get bank_error_connection_suspended => 'This connection is paused.';

  @override
  String get bank_error_connections_not_configured =>
      'Bank connections are not set up on this server.';

  @override
  String get bank_error_link_currency_mismatch => 'The two accounts are in different currencies.';

  @override
  String get bank_error_move_into_bank_opened_account =>
      'Rows can\'t move into an account opened with the bank\'s balance.';

  @override
  String get bank_error_move_needs_existing_account =>
      'Rows can only move to an account you already have.';

  @override
  String get bank_error_provider_error => 'SimpleFIN answered with an error. Try again later.';

  @override
  String get bank_error_provider_list_stale => 'The list of bank accounts is out of date.';

  @override
  String get bank_error_provider_payment_required =>
      'SimpleFIN says your subscription needs attention. Check your SimpleFIN account.';

  @override
  String bank_error_provider_rate_limited(String whenValue) {
    return 'SimpleFIN asked Nightjar Budget to slow down. Try again at $whenValue.';
  }

  @override
  String get bank_error_provider_redirected =>
      'SimpleFIN sent Nightjar elsewhere. Get a new setup token at beta-bridge.simplefin.org.';

  @override
  String get bank_error_provider_refused =>
      'SimpleFIN refused this connection. Get a new setup token and connect again.';

  @override
  String get bank_error_provider_unavailable => 'SimpleFIN could not be reached. Try again later.';

  @override
  String get bank_error_provider_unreadable =>
      'Nightjar couldn\'t read SimpleFIN\'s answer. Connect a bank there first, or try later.';

  @override
  String get bank_error_setup_token_rejected =>
      'That setup token was not accepted. Make a new one at SimpleFIN.';

  @override
  String get bank_error_sync_from_before_opening =>
      'Sync from can\'t be before the opening balance date.';

  @override
  String get bank_error_sync_in_progress => 'This connection is already syncing.';

  @override
  String bank_fact_around(String time) {
    return 'Around $time';
  }

  @override
  String bank_fact_aroundOn(String date, String time) {
    return '$date, around $time';
  }

  @override
  String bank_fact_asOf(String date) {
    return 'As of $date';
  }

  @override
  String get bank_fact_bankData => 'Your bank\'s own data';

  @override
  String get bank_fact_every => 'About every 6 hours';

  @override
  String get bank_fact_lag => 'Banks often lag a day.';

  @override
  String get bank_fact_lastChecked => 'Last checked';

  @override
  String get bank_fact_never => 'Not yet';

  @override
  String get bank_fact_nextCheck => 'Next check';

  @override
  String bank_fact_on(String date, String time) {
    return '$date, $time';
  }

  @override
  String bank_fact_today(String time) {
    return 'Today, $time';
  }

  @override
  String get bank_flag_CURRENCY_MISMATCH => 'The currency changed, so nothing from it was added.';

  @override
  String get bank_flag_MISSING => 'SimpleFIN no longer returns this account.';

  @override
  String get bank_flag_TOO_MANY_ROWS => 'Too many rows at once, so none were added.';

  @override
  String get bank_fromThisBank => 'Accounts from this bank';

  @override
  String bank_gap_later(String date) {
    return 'Entered after $date';
  }

  @override
  String get bank_gap_loadFailed => 'Couldn\'t load the reasons. Try again.';

  @override
  String bank_gap_more(String count) {
    return 'And $count more in Transactions.';
  }

  @override
  String bank_gap_notAtBankCount(String count) {
    return '$count charges you have aren\'t at the bank yet.';
  }

  @override
  String get bank_gap_notAtBankOne => '1 charge you have isn\'t at the bank yet.';

  @override
  String get bank_gap_nothing => 'Nothing you entered explains it.';

  @override
  String get bank_gap_pending => 'Pending at the bank';

  @override
  String bank_gap_pendingExplain(String amount) {
    return 'Pending charges explain $amount.';
  }

  @override
  String bank_gap_rest(String amount) {
    return 'These don\'t explain $amount of it.';
  }

  @override
  String bank_gap_saysLess(String bank, String difference) {
    return 'Your bank says $bank, which is $difference less.';
  }

  @override
  String bank_gap_saysMore(String bank, String difference) {
    return 'Your bank says $bank, which is $difference more.';
  }

  @override
  String bank_gap_stillUnexplained(String amount) {
    return '$amount is still unexplained.';
  }

  @override
  String get bank_gap_together => 'Together, these are the whole difference.';

  @override
  String get bank_gap_warn_arriveMany => 'They\'ll arrive on their own once they post.';

  @override
  String get bank_gap_warn_arriveOne => 'It\'ll arrive on its own once it posts.';

  @override
  String get bank_gap_warn_correctAnyway => 'Correct anyway';

  @override
  String bank_gap_warn_countMany(String count) {
    return '$count charges are still pending at the bank.';
  }

  @override
  String get bank_gap_warn_countOne => '1 charge is still pending at the bank.';

  @override
  String get bank_gap_warn_twiceMany => 'Correcting now would count them twice.';

  @override
  String get bank_gap_warn_twiceOne => 'Correcting now would count it twice.';

  @override
  String get bank_gap_whole => 'That\'s the whole difference.';

  @override
  String get bank_home_hide => 'Hide';

  @override
  String bank_home_matched(String count) {
    return '$count matched from your bank';
  }

  @override
  String get bank_home_matchedOne => '1 matched from your bank';

  @override
  String get bank_home_review => 'Review';

  @override
  String get bank_investment_flag_CURRENCY_MISMATCH =>
      'The bank now reports this account in another currency.';

  @override
  String get bank_investment_flag_MISSING => 'The bank didn’t send this account last time.';

  @override
  String get bank_investment_flag_NEGATIVE_BALANCE =>
      'The bank reported a balance below zero, so it wasn’t recorded.';

  @override
  String get bank_investment_flag_NOT_RECORDED =>
      'This sync couldn’t record the value. The next one tries again.';

  @override
  String bank_investment_skipped(String count) {
    return '$count of the bank’s holdings couldn’t be read.';
  }

  @override
  String get bank_investment_untrack => 'Stop tracking';

  @override
  String get bank_keyWarning_FILE_UNUSED =>
      'The key in the settings file is used, so the server’s own key file isn’t.';

  @override
  String get bank_keyWarning_STORED_UNREADABLE =>
      'Some saved connections need a key this server doesn’t have. Restore the old key.';

  @override
  String get bank_lastFailure_PAYMENT_REQUIRED =>
      'Last attempt failed: SimpleFIN says your subscription needs attention.';

  @override
  String bank_lastFailure_PROVIDER_ERROR(String status) {
    return 'Last attempt failed: SimpleFIN answered with error $status.';
  }

  @override
  String get bank_lastFailure_RATE_LIMITED =>
      'Last attempt failed: SimpleFIN asked for fewer requests.';

  @override
  String get bank_lastFailure_REDIRECTED =>
      'Last attempt failed: SimpleFIN sent Nightjar Budget elsewhere.';

  @override
  String get bank_lastFailure_REFUSED => 'Last attempt failed: SimpleFIN refused this connection.';

  @override
  String get bank_lastFailure_UNREACHABLE => 'Last attempt failed: SimpleFIN could not be reached.';

  @override
  String get bank_lastFailure_UNREADABLE =>
      'Last attempt failed: Nightjar Budget couldn\'t read SimpleFIN\'s answer.';

  @override
  String get bank_lastFailure_unknown => 'Last attempt failed.';

  @override
  String get bank_lede => 'Bank links are optional. Everything works by hand too.';

  @override
  String get bank_link_SKIP => 'Don\'t sync';

  @override
  String get bank_link_account => 'Account';

  @override
  String get bank_link_afterOpening => 'Starts after the opening balance.';

  @override
  String get bank_link_apr => 'Interest rate (APR %)';

  @override
  String get bank_link_debt => 'Debt';

  @override
  String get bank_link_debtName => 'Debt name';

  @override
  String get bank_link_debtType => 'Type';

  @override
  String get bank_link_earlier => 'Older rows can come in. The opening balance may need changing.';

  @override
  String get bank_link_elsewhere => 'Linked through another connection.';

  @override
  String get bank_link_empty =>
      'No accounts from SimpleFIN yet. Connect a bank there under Financial Institutions.';

  @override
  String bank_link_endsIn(String digits) {
    return 'ends in $digits';
  }

  @override
  String get bank_link_incomplete => 'Finish the highlighted fields.';

  @override
  String get bank_link_investHint =>
      'No transactions sync. Each sync records the bank’s balance as its value.';

  @override
  String get bank_link_investment => 'Investment';

  @override
  String get bank_link_investmentName => 'Investment name';

  @override
  String get bank_link_lede => 'Choose what to do with each bank account.';

  @override
  String bank_link_listedAt(String time) {
    return 'From SimpleFIN at $time';
  }

  @override
  String get bank_link_loading => 'Asking SimpleFIN for your accounts…';

  @override
  String get bank_link_loanHint =>
      'No transactions sync. Each sync updates the debt’s balance from the bank.';

  @override
  String get bank_link_minimumPayment => 'Monthly payment';

  @override
  String bank_link_move(String account) {
    return 'Move rows already synced from this bank account into $account';
  }

  @override
  String bank_link_moved(String count) {
    return 'Moved $count synced rows.';
  }

  @override
  String get bank_link_newDebt => 'A new debt';

  @override
  String get bank_link_newInvestment => 'A new investment';

  @override
  String get bank_link_noAnswer => 'No answer yet. Check the list before saving again.';

  @override
  String get bank_link_noCurrency => 'Nightjar Budget doesn\'t hold this currency.';

  @override
  String get bank_link_noneToLink => 'No free account in this currency.';

  @override
  String bank_link_openedFrom(String date) {
    return 'Opened with the bank\'s balance on $date, so earlier rows are already counted.';
  }

  @override
  String bank_link_openingHint(String date) {
    return 'The bank balance as of $date.';
  }

  @override
  String get bank_link_option_CREATE => 'A new account';

  @override
  String get bank_link_option_INVEST => 'An investment';

  @override
  String get bank_link_option_LINK => 'An existing account';

  @override
  String get bank_link_option_LOAN => 'A loan';

  @override
  String get bank_link_ownerOnly => 'Only an owner can link accounts.';

  @override
  String get bank_link_pick => 'Choose an account';

  @override
  String get bank_link_pickType => 'Choose a type';

  @override
  String get bank_link_refresh => 'Refresh';

  @override
  String get bank_link_reload => 'Load the list again';

  @override
  String get bank_link_save => 'Save links';

  @override
  String bank_link_suggestion(String name) {
    return 'Looks like $name.';
  }

  @override
  String get bank_link_syncFrom => 'Sync from';

  @override
  String get bank_link_syncFromHint => 'Rows dated before this are ignored.';

  @override
  String bank_link_tooEarly(String date) {
    return 'Choose $date or later, the date of the opening balance.';
  }

  @override
  String get bank_link_unlinkNote => 'Synced transactions stay. Open questions are dropped.';

  @override
  String get bank_link_unlinkTitle => 'Don\'t sync these accounts?';

  @override
  String get bank_link_useAs => 'Use it as';

  @override
  String get bank_link_vaults =>
      'Vaults not listed? Link savings once and use Goals for each vault.';

  @override
  String get bank_linkAccounts => 'Link accounts';

  @override
  String get bank_linkAnother => 'Link another bank';

  @override
  String get bank_linkMore => 'Link more accounts';

  @override
  String get bank_linked_balance => 'Linked · balance only';

  @override
  String get bank_linked_chip => 'Linked';

  @override
  String get bank_linked_transactions => 'Linked · new transactions come in';

  @override
  String get bank_linked_value => 'Linked · value only';

  @override
  String get bank_loan_flag_CURRENCY_MISMATCH =>
      'The bank now reports this loan in another currency.';

  @override
  String get bank_loan_flag_MISSING => 'The bank didn’t send this loan’s balance last time.';

  @override
  String get bank_loan_flag_NOT_RECORDED =>
      'This sync couldn’t update the debt. The next one tries again.';

  @override
  String get bank_match_removeBody => 'The bank\'s row is deleted, with any category you gave it.';

  @override
  String get bank_match_takesDate => 'Same one takes the bank\'s date.';

  @override
  String get bank_match_takesPayee => 'Same one takes the bank\'s payee.';

  @override
  String get bank_messages => 'SimpleFIN says:';

  @override
  String bank_messagesCount(String count) {
    return 'SimpleFIN says ($count)';
  }

  @override
  String bank_needsYou(String count) {
    return '$count bank transactions need an answer';
  }

  @override
  String bank_needsYouOne(String count) {
    return '$count bank transaction needs an answer';
  }

  @override
  String bank_next_on(String date, String time) {
    return 'Next check about $date at $time';
  }

  @override
  String bank_next_today(String time) {
    return 'Next check about $time';
  }

  @override
  String get bank_noLinks => 'No accounts linked yet.';

  @override
  String get bank_noneForYou => 'No bank is connected. An owner can connect one.';

  @override
  String get bank_notMoved_ATTACHED => 'Linked to something in your plan';

  @override
  String get bank_notMoved_CURRENCY => 'In a different currency';

  @override
  String get bank_notMoved_RECONCILED => 'Already reconciled';

  @override
  String get bank_notMoved_TRANSFER => 'Part of a transfer';

  @override
  String get bank_notMoved_heading => 'Some rows stayed where they were';

  @override
  String get bank_notMoved_lede => 'Links saved. Fix these rows by hand.';

  @override
  String get bank_note_answerFirst => 'Answer the bank questions first.';

  @override
  String bank_note_balance(String amount, String date) {
    return 'Bank balance $amount as of $date';
  }

  @override
  String get bank_note_correct => 'Use the bank\'s balance';

  @override
  String get bank_note_questions => 'Bank transactions need an answer';

  @override
  String get bank_notice_accept => 'I understand';

  @override
  String get bank_notice_continue => 'Continue';

  @override
  String get bank_notice_everyone => 'Everyone in your household sees everything that is synced.';

  @override
  String get bank_notice_heading => 'Before you connect';

  @override
  String get bank_notice_makers => 'Nightjar\'s makers never see your data.';

  @override
  String get bank_notice_own => 'You use your own SimpleFIN account, under SimpleFIN\'s terms.';

  @override
  String get bank_notice_readOnly => 'Access is read-only. Nightjar Budget cannot move money.';

  @override
  String get bank_notice_secure =>
      'You are responsible for keeping your Nightjar Budget server secure.';

  @override
  String get bank_off_admin => 'Bank connections are off until you turn them on in Admin.';

  @override
  String get bank_off_ask =>
      'Bank connections are off until whoever runs your server turns them on.';

  @override
  String get bank_off_noKey =>
      'Bank connections can’t be used until this server can make its key; its log says why.';

  @override
  String get bank_oldServer => 'Update your Nightjar Budget server to use bank connections.';

  @override
  String get bank_openPage => 'Open Bank connections';

  @override
  String get bank_pairs_answered_NONE => 'Got it. We won\'t ask about that one again.';

  @override
  String get bank_pairs_answered_OUTSIDE =>
      'Marked as paid from outside. Card charges stay unpaid.';

  @override
  String get bank_pairs_answered_PAIR => 'Paired. It now counts as money between your accounts.';

  @override
  String get bank_pairs_ask_no => 'No';

  @override
  String get bank_pairs_ask_title => 'Paid from an account Nightjar Budget doesn\'t track?';

  @override
  String get bank_pairs_ask_yes => 'Yes, mark it';

  @override
  String bank_pairs_candidate(String account, String date) {
    return '$account · $date';
  }

  @override
  String get bank_pairs_choose => 'Choose the account';

  @override
  String get bank_pairs_matchedTitle => 'Matched from your bank';

  @override
  String get bank_pairs_none => 'None of these';

  @override
  String bank_pairs_paired_card(String amount, String from, String fromDate, String toDate) {
    return 'Paired the $amount card payment from $from ($fromDate to $toDate)';
  }

  @override
  String bank_pairs_paired_transfer(
    String amount,
    String from,
    String to,
    String fromDate,
    String toDate,
  ) {
    return 'Paired the $amount from $from to $to ($fromDate to $toDate)';
  }

  @override
  String get bank_pairs_question_in => 'Which account paid this?';

  @override
  String get bank_pairs_question_out => 'Which account did this go to?';

  @override
  String bank_pairs_question_transfer(String account) {
    return 'Transfer to $account?';
  }

  @override
  String bank_pairs_rowIn(String amount, String account, String date) {
    return '$amount into $account · $date';
  }

  @override
  String bank_pairs_rowOut(String amount, String account, String date) {
    return '$amount from $account · $date';
  }

  @override
  String get bank_pairs_transferNo => 'No';

  @override
  String get bank_pairs_transferYes => 'Yes';

  @override
  String get bank_pairs_undo => 'Undo';

  @override
  String get bank_pairs_undone => 'Undone. Both are back as they were.';

  @override
  String get bank_pairs_waiting => 'Card payment · waiting for your bank account';

  @override
  String get bank_pairs_waitingCard => 'Waiting for the card\'s side';

  @override
  String get bank_pending_heading => 'Pending at the bank';

  @override
  String bank_pending_more(String count) {
    return 'And $count more.';
  }

  @override
  String get bank_pending_notCounted => 'Not in your balance until they post.';

  @override
  String bank_prompt_waiting(String count) {
    return '$count waiting on you.';
  }

  @override
  String get bank_provider => 'SimpleFIN Bridge';

  @override
  String get bank_providerNote => 'Your own SimpleFIN account · read-only';

  @override
  String get bank_question_afterFromFile =>
      'Yours came from a bank or file, so it can\'t take these details.';

  @override
  String get bank_question_afterLede => 'You recorded this after the bank brought it in.';

  @override
  String bank_question_amountChange(String yours, String bank) {
    return 'Your $yours → bank\'s $bank';
  }

  @override
  String get bank_question_amountHeld_BILL =>
      'It paid a bill, so its amount stays. Change it on the bill first.';

  @override
  String get bank_question_amountHeld_CARD => 'It\'s part of a card payment, so its amount stays.';

  @override
  String get bank_question_amountHeld_DEBT =>
      'It\'s a debt payment, so its amount stays. Change it there first.';

  @override
  String get bank_question_amountHeld_GOAL =>
      'It\'s a goal record, so its amount stays. Change it there first.';

  @override
  String get bank_question_amountHeld_INVESTMENT =>
      'It\'s money moved to an investment, so its amount stays.';

  @override
  String get bank_question_amountHeld_OTHER => 'Something else uses its amount, so it stays.';

  @override
  String get bank_question_amountHeld_PAYCHECK =>
      'It\'s a paycheck, so its amount stays. Change it there first.';

  @override
  String get bank_question_amountHeld_RECONCILED =>
      'It\'s in a reconciled statement, so its amount stays.';

  @override
  String get bank_question_amountHeld_SPLIT =>
      'It\'s split across categories, so its amount stays. Change the lines first.';

  @override
  String get bank_question_amountHeld_TRANSFER => 'It\'s part of a transfer, so its amount stays.';

  @override
  String bank_question_fromBank(String account) {
    return 'From the bank, in $account';
  }

  @override
  String get bank_question_gone => 'The entry it looked like has changed or gone.';

  @override
  String get bank_question_notAdoptable => 'That entry already came from a bank or file.';

  @override
  String get bank_question_recorded => 'You recorded';

  @override
  String get bank_question_skipAsk => 'Skip this for good?';

  @override
  String get bank_question_skipConfirm => 'Yes, skip it';

  @override
  String get bank_question_skipHint => 'Skip keeps the bank row out for good.';

  @override
  String get bank_question_yours => 'Already entered';

  @override
  String get bank_questions_lede => 'Things from your bank that need an answer.';

  @override
  String bank_questions_more(String count) {
    return '$count more show after these are answered.';
  }

  @override
  String get bank_questions_title => 'Needs you';

  @override
  String get bank_reconnect => 'Reconnect';

  @override
  String get bank_reconnect_lede => 'Paste a new setup token. Links that still match are kept.';

  @override
  String get bank_reconnected => 'Reconnected.';

  @override
  String get bank_removeContribution =>
      'The goal updates. Recorded rows are deleted; rows from the bank stay.';

  @override
  String get bank_resume => 'Resume';

  @override
  String get bank_resumeHeading => 'Resume syncing?';

  @override
  String get bank_resumeMessage =>
      'Deleted or skipped rows, and bank connections removed since that backup, can come back.';

  @override
  String get bank_resumed => 'Resumed.';

  @override
  String get bank_row_heading => 'Use the bank\'s row';

  @override
  String bank_row_headingFor(String account) {
    return 'Use the bank\'s row: $account';
  }

  @override
  String get bank_row_recordNew => 'Record a new one';

  @override
  String bank_row_use(String amount, String date) {
    return '$amount from the bank on $date';
  }

  @override
  String get bank_saved => 'Saved.';

  @override
  String bank_status_buriedOne(String date) {
    return 'Filed under $date, the date the bank gave it.';
  }

  @override
  String bank_status_buriedRange(String from, String to) {
    return 'Filed under $from to $to, the dates the bank gave them.';
  }

  @override
  String get bank_status_changeSyncFrom => 'Change Sync from';

  @override
  String bank_status_leftOutMany(String count, String date) {
    return '$count bank rows from before $date were left out because you\'d recorded up to then.';
  }

  @override
  String bank_status_leftOutOne(String date) {
    return '1 bank row from before $date was left out because you\'d recorded up to then.';
  }

  @override
  String bank_status_newMany(String count) {
    return '$count new transactions from your bank';
  }

  @override
  String get bank_status_newOne => '1 new transaction from your bank';

  @override
  String bank_status_pendingMany(String count) {
    return '$count charges pending at the bank. They\'ll show up here once they post.';
  }

  @override
  String get bank_status_pendingOne =>
      '1 charge pending at the bank. It\'ll show up here once it posts.';

  @override
  String bank_status_quiet(String bank, String date) {
    return '$bank hasn\'t sent anything new since $date.';
  }

  @override
  String get bank_status_quietSignIn => 'You may need to sign in again at SimpleFIN Bridge.';

  @override
  String get bank_status_yourBank => 'Your bank';

  @override
  String get bank_syncBlocked_inProgress => 'A check is running now.';

  @override
  String get bank_syncBlocked_key => 'Check now is off until the key is restored.';

  @override
  String get bank_syncBlocked_limited => 'Check now is off while SimpleFIN is limiting requests.';

  @override
  String get bank_syncBlocked_noLinks => 'Link an account to check it.';

  @override
  String get bank_syncBlocked_off => 'Bank connections are turned off on this server.';

  @override
  String get bank_syncBlocked_reconnect => 'Check now is off until you reconnect.';

  @override
  String get bank_syncBlocked_suspended => 'Check now is off while the connection is paused.';

  @override
  String bank_syncBlocked_until(String whenValue) {
    return 'Check now works up to 4 times a day, 15 minutes apart. Next: $whenValue.';
  }

  @override
  String get bank_synced_done => 'Synced.';

  @override
  String get bank_takeoverHeading => 'Replace their connection?';

  @override
  String get bank_takeoverMessage => 'This replaces their SimpleFIN connection with yours.';

  @override
  String get bank_title => 'Bank connections';

  @override
  String get bank_token_hint => 'Make one at SimpleFIN and paste it here. It works once.';

  @override
  String get bank_token_label => 'SimpleFIN setup token';

  @override
  String get bank_undoKeepsBankRows => 'Rows that came from the bank stay, as ordinary rows.';

  @override
  String bank_unreadable(String count) {
    return '$count bank rows couldn\'t be read. Type them by hand.';
  }

  @override
  String bank_unreadableOne(String count) {
    return '$count bank row couldn\'t be read. Type it by hand.';
  }

  @override
  String get billMatch_account_any => 'Any account';

  @override
  String get billMatch_account_label => 'Only in this account';

  @override
  String get billMatch_action_countExtra => 'Yes, count it';

  @override
  String get billMatch_action_dontCount => 'No, just mark paid';

  @override
  String get billMatch_action_dontCountCard => 'No';

  @override
  String billMatch_action_markBill(String bill) {
    return 'Mark $bill paid';
  }

  @override
  String get billMatch_action_markPaid => 'Mark paid';

  @override
  String get billMatch_action_notThisBill => 'Not this bill';

  @override
  String get billMatch_add => 'Add another name';

  @override
  String get billMatch_answer_undone => 'Undone.';

  @override
  String billMatch_ask_cardExtra(String card, String amount, String account, String date) {
    return '$card: $amount from $account on $date.';
  }

  @override
  String billMatch_ask_countExtra(String amount, String month) {
    return 'Count the extra $amount toward $month\'s planned extra?';
  }

  @override
  String billMatch_ask_countExtraFixed(String bill, String amount, String date, String usual) {
    return '$bill: $amount on $date. Usually $usual.';
  }

  @override
  String billMatch_ask_countExtraRange(
    String bill,
    String amount,
    String date,
    String low,
    String high,
  ) {
    return '$bill: $amount on $date. Usually $low–$high.';
  }

  @override
  String billMatch_ask_fixed(String amount) {
    return 'Usually $amount. Is it this bill?';
  }

  @override
  String billMatch_ask_noDate(String bill) {
    return 'No unpaid $bill bill near then.';
  }

  @override
  String get billMatch_ask_otherAnswers => 'Other answers';

  @override
  String billMatch_ask_range(String low, String high) {
    return 'Usually $low–$high. Is it this bill?';
  }

  @override
  String billMatch_ask_severalBills(String first, String second) {
    return 'It matches $first and $second.';
  }

  @override
  String billMatch_ask_title(String bill, String amount, String date) {
    return '$bill: $amount on $date';
  }

  @override
  String billMatch_ask_titlePayee(String amount, String payee, String date) {
    return '$amount to $payee on $date';
  }

  @override
  String billMatch_ask_twoDates(String bill) {
    return '$bill has 2 unpaid dates near then.';
  }

  @override
  String billMatch_cardPayment_detail(String payee, String amount, String account, String date) {
    return '$payee: $amount from $account on $date.';
  }

  @override
  String billMatch_cardPayment_done(String card) {
    return 'Recorded as a payment to $card.';
  }

  @override
  String get billMatch_cardPayment_no => 'No';

  @override
  String get billMatch_cardPayment_titleMany => 'Was this a card payment?';

  @override
  String billMatch_cardPayment_titleOne(String card) {
    return 'Was this a payment to $card?';
  }

  @override
  String get billMatch_cardPayment_which => 'Which card it paid';

  @override
  String get billMatch_cardPayment_yesMany => 'Yes, choose the card';

  @override
  String billMatch_cardPayment_yesOne(String card) {
    return 'Yes, it paid $card';
  }

  @override
  String get billMatch_claim_another => 'No, this is another one';

  @override
  String billMatch_claim_detail(String bill, String amount, String date) {
    return '$bill: $amount from your bank on $date.';
  }

  @override
  String billMatch_claim_done(String date) {
    return 'Counted as the $date payment.';
  }

  @override
  String get billMatch_claim_same => 'Yes, that was it';

  @override
  String billMatch_claim_title(String amount, String date, String due, String debt) {
    return 'Was your $amount payment on $date the $due payment for $debt?';
  }

  @override
  String get billMatch_field_hint =>
      'When a bank row has this name and the amount fits, the bill is marked paid.';

  @override
  String get billMatch_field_label => 'How it shows on your statement';

  @override
  String billMatch_field_placeholder(String name) {
    return 'For example, $name';
  }

  @override
  String get billMatch_field_saveFailed =>
      'The bill is saved, but not how it shows on your statement. Try again.';

  @override
  String get billMatch_field_text => 'Name on the statement';

  @override
  String get billMatch_field_unknownKind =>
      'This bill has a name this app can\'t read. Update the app to change its names.';

  @override
  String billMatch_held_detail(String debt) {
    return 'Recording it pays $debt down. Your accounts don\'t change.';
  }

  @override
  String get billMatch_held_leave => 'No, leave the debt as is';

  @override
  String get billMatch_held_left => 'Left as it is.';

  @override
  String get billMatch_held_record => 'Yes, record it';

  @override
  String billMatch_held_recorded(String debt) {
    return 'Recorded on $debt.';
  }

  @override
  String billMatch_held_title(String bill, String amount, String date, String debt) {
    return 'Your bank paid $bill $amount on $date. Record it on $debt?';
  }

  @override
  String get billMatch_held_undone =>
      'Undone. Nightjar Budget won\'t ask about this payment again.';

  @override
  String get billMatch_kind_CONTAINS => 'Contains this';

  @override
  String get billMatch_kind_EXACT => 'Is exactly this';

  @override
  String get billMatch_kind_STARTS_WITH => 'Starts with this';

  @override
  String get billMatch_kind_label => 'Match when the name';

  @override
  String get billMatch_more => 'More options';

  @override
  String get billMatch_others => 'Another name';

  @override
  String get billMatch_preview_none => 'No recent rows have this name.';

  @override
  String billMatch_preview_one(String payee, String amount, String date) {
    return 'Matches 1 recent row: $payee · $amount · $date';
  }

  @override
  String billMatch_preview_some(String count, String payee, String amount, String date) {
    return 'Matches $count recent rows, like $payee · $amount · $date';
  }

  @override
  String get billMatch_remove => 'Remove';

  @override
  String billMatch_review_item(String bill, String amount, String account, String date) {
    return 'Marked $bill paid: $amount from $account on $date';
  }

  @override
  String get billMatch_review_undo => 'Undo';

  @override
  String billMatch_review_undoFor(String bill) {
    return 'Undo $bill';
  }

  @override
  String get billMatch_row_action => 'Match to a bill or debt';

  @override
  String get billMatch_row_asked => 'Saved. Check it under Needs you in the check-in.';

  @override
  String billMatch_row_billHint(String payee) {
    return 'New rows named “$payee” will match the bill too.';
  }

  @override
  String get billMatch_row_bills => 'Bills';

  @override
  String get billMatch_row_cards => 'Paying a card? Use Pay a card on Transactions.';

  @override
  String get billMatch_row_debts => 'Debts';

  @override
  String billMatch_row_linkedDebt(String debt) {
    return 'Paid toward $debt';
  }

  @override
  String billMatch_row_marked(String bill) {
    return 'Saved. $bill is marked paid with this row.';
  }

  @override
  String get billMatch_row_nothing => 'Add a bill on Budget or a debt on Debt plan first.';

  @override
  String billMatch_row_paidDebt(String debt) {
    return 'Saved. This row is a payment on $debt.';
  }

  @override
  String get billMatch_row_pick => 'Match this row to';

  @override
  String get billMatch_row_remove => 'Remove';

  @override
  String get billMatch_row_removed => 'Removed. The row stays in your account.';

  @override
  String get billMatch_row_saved => 'Saved. New rows with this name will be matched.';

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
  String get bills_addAccountToRecord => 'Add an account to record this payment.';

  @override
  String get bills_addAnAccount => 'Add an account';

  @override
  String get bills_addFirst => 'Add your first bill';

  @override
  String get bills_addTitle => 'Add a bill';

  @override
  String bills_afterEnd(String date) {
    return 'Recorded after it ends on $date · kept';
  }

  @override
  String get bills_amountVaries => 'The amount varies';

  @override
  String get bills_amountVariesHint =>
      'For a bill that is never quite the same twice, like electricity.';

  @override
  String get bills_anchorDate => 'Counting from';

  @override
  String get bills_anchorDateHint => 'A date it was due. “Every other week” needs one.';

  @override
  String bills_beforeStart(String date) {
    return 'From before this bill started on $date · still counted';
  }

  @override
  String get bills_beforeStartSkipped => 'Before this bill started · not counted';

  @override
  String get bills_billPaidFromHint =>
      'Usually paid from this account or card. Mark paid uses it; change it per payment.';

  @override
  String get bills_billsCountEitherWay =>
      'Bills count whether or not they\'re paid; ticking one off doesn\'t change this.';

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
  String bills_chart_due(String amount) {
    return 'Still to pay: $amount';
  }

  @override
  String get bills_chart_heading => 'Paid so far';

  @override
  String bills_chart_label(String paid, String count, String month, String amount) {
    return '$paid of $count bills paid in $month. $amount still to pay.';
  }

  @override
  String bills_chart_overdue(String amount) {
    return 'Overdue: $amount';
  }

  @override
  String bills_chart_paid(String paid, String count) {
    return 'Paid: $paid of $count';
  }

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
  String bills_committed_noEnvelopes(String month) {
    return 'No envelopes for $month.';
  }

  @override
  String get bills_committed_none => 'Nothing here this month.';

  @override
  String get bills_committed_notCounted => 'Not counted this month:';

  @override
  String get bills_committed_notInPlan => 'Spent outside your plan';

  @override
  String get bills_committed_notInPlan_goalWithdrawals => 'Less money taken from goals';

  @override
  String bills_committed_notInPlan_more(String count) {
    return 'and $count more';
  }

  @override
  String get bills_committed_notInPlan_noPayee => 'No payee';

  @override
  String get bills_committed_overPlan => 'Spent past envelopes';

  @override
  String get bills_committed_overPlan_archived => 'archived';

  @override
  String bills_committed_overPlan_item(String spent, String allocated) {
    return 'spent $spent of $allocated';
  }

  @override
  String bills_committed_paidBy(String debt, String bill) {
    return '$debt · paid by $bill';
  }

  @override
  String get bills_committed_planExtra => 'Debt plan extra';

  @override
  String bills_committed_plannedExtraDelete(String label) {
    return 'Delete. $label';
  }

  @override
  String bills_committed_plannedExtraEdit(String label) {
    return 'Edit. $label';
  }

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
  String get bills_committed_reason_PAID_OFF_BY_PLAN => 'paid off by then in your debt plan';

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
      'The minimum uses this bill\'s amount and dates. Add what you owe and the rate.';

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
      'Everything recorded about it goes. Transactions stay. This can\'t be undone.';

  @override
  String get bills_deleted => 'Bill deleted.';

  @override
  String get bills_dueDate => 'Date it was due';

  @override
  String get bills_dueDateHint =>
      'Irregular bills have no date, so this is the date the payment is recorded.';

  @override
  String get bills_editTitle => 'Edit bill';

  @override
  String get bills_emptyBody =>
      'A bill leaves on a date: rent, a phone contract. Add one to see it before it\'s due.';

  @override
  String get bills_emptyReadOnly => 'Ask an owner or member of your household to set some up.';

  @override
  String get bills_endBeforeStart => 'A bill can\'t end before it starts.';

  @override
  String get bills_endedHeading => 'Ended bills';

  @override
  String bills_endedLine(String date) {
    return 'Ended $date';
  }

  @override
  String get bills_endedNote => 'Nothing is due after the end date; everything recorded is kept.';

  @override
  String get bills_endsOn => 'Ends on (optional)';

  @override
  String get bills_endsOnHint =>
      'Nothing is due after this date. Leave it empty if the bill goes on.';

  @override
  String bills_endsOnLine(String date) {
    return 'Ends $date';
  }

  @override
  String get bills_envelopes_allocated => 'Set aside this month';

  @override
  String get bills_envelopes_body =>
      'What you\'ve set aside for spending that varies week to week.';

  @override
  String get bills_envelopes_heading => 'Envelopes';

  @override
  String get bills_envelopes_open => 'Open envelopes';

  @override
  String get bills_everyMonths_after => 'months';

  @override
  String get bills_everyMonths_before => 'Every';

  @override
  String get bills_everyMonths_firstDue => 'First due';

  @override
  String get bills_everyMonths_firstPayday => 'First payday';

  @override
  String get bills_everyMonths_invalid => 'Enter 2 to 11 months.';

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
  String get bills_firstPaymentHint => 'First due date. It repeats every other week from there.';

  @override
  String get bills_forget => 'Forget';

  @override
  String bills_forgetDebtNote(String debt) {
    return 'Any debt payment recorded with it on $debt is removed too.';
  }

  @override
  String get bills_forgetHeading => 'Forget what was recorded?';

  @override
  String get bills_forgetMessage =>
      'Removes what was recorded for that date, so it reads as planned again.';

  @override
  String bills_forgetRecordedMessage(String account) {
    return 'Reads as planned again, and the transaction it recorded in $account is deleted.';
  }

  @override
  String get bills_forgotten => 'Forgotten. That date reads as planned again.';

  @override
  String get bills_goalsNote =>
      'Goals count the monthly plan, or what you recorded if more. Earlier savings never count.';

  @override
  String get bills_heading => 'Your bills';

  @override
  String get bills_howOften => 'How often';

  @override
  String get bills_income_account => 'Account it lands in';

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
    return 'What arrives each date, in $currency. The month\'s total comes from the schedule.';
  }

  @override
  String bills_income_arrivals(String count) {
    return '$count arrivals this month';
  }

  @override
  String get bills_income_arrivalsOne => '1 arrival this month';

  @override
  String get bills_income_changePlanned => 'Change the planned amount';

  @override
  String get bills_income_changeReceived => 'Change the amount received';

  @override
  String get bills_income_chooseDeposit => 'Choose a deposit';

  @override
  String get bills_income_created => 'Income source added.';

  @override
  String bills_income_deleteHeading(String name) {
    return 'Delete $name?';
  }

  @override
  String get bills_income_deleteMessage =>
      'This source and its part in any month\'s figures go. Transactions stay. Can\'t be undone.';

  @override
  String get bills_income_deleted => 'Income source deleted.';

  @override
  String get bills_income_deposit => 'Deposit';

  @override
  String get bills_income_eachLabel => 'Each time';

  @override
  String get bills_income_editSchedule => 'Edit the whole schedule';

  @override
  String get bills_income_editTitle => 'Edit income source';

  @override
  String get bills_income_emptyBody =>
      'Money arriving on a schedule: salary, pension. Add one to see what\'s left.';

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
  String get bills_income_hourlyRate => 'Take-home per hour';

  @override
  String bills_income_hourlyRateHint(String currency) {
    return 'Take-home pay per hour, after tax and deductions, in $currency.';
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
  String get bills_income_howArrived => 'How did it arrive?';

  @override
  String bills_income_inAccount(String account) {
    return 'In $account';
  }

  @override
  String get bills_income_irregularHint => 'No set date. Mark it received when it comes.';

  @override
  String get bills_income_keepsLinkedNote =>
      'The linked transaction isn\'t changed. Only this paycheck\'s figure is.';

  @override
  String get bills_income_keepsRecordedNote =>
      'The deposit stays in its account. Its amount changes to match.';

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
  String get bills_income_noDepositTag => 'No deposit';

  @override
  String get bills_income_noDeposits => 'No unlinked deposit near this date.';

  @override
  String get bills_income_oneTimeFixed =>
      'One-time income is a fixed amount. Hourly pay is not offered.';

  @override
  String get bills_income_openTransactions => 'Open Transactions';

  @override
  String get bills_income_payKind => 'How it is paid';

  @override
  String get bills_income_payKind_FIXED => 'A fixed amount';

  @override
  String get bills_income_payKind_HOURLY => 'Hourly';

  @override
  String get bills_income_plannedAmount => 'Planned for this paycheck';

  @override
  String get bills_income_plannedAmountHint =>
      'This and later paychecks plan this. Any later pay change is replaced. No money moves.';

  @override
  String get bills_income_plannedChanged => 'Planned amount saved.';

  @override
  String get bills_income_plannedLabel => 'Planned';

  @override
  String bills_income_range(String low, String high) {
    return '$low to $high';
  }

  @override
  String get bills_income_receive => 'Received';

  @override
  String get bills_income_receiveNoAccount =>
      'This income has no account. Use a deposit already recorded.';

  @override
  String bills_income_receiveTitle(String name, String date) {
    return '$name on $date';
  }

  @override
  String bills_income_receivedAgainHint(String currency) {
    return 'Prefilled with what you recorded. Enter what really landed, in $currency.';
  }

  @override
  String get bills_income_receivedAmount => 'Amount that arrived';

  @override
  String bills_income_receivedAmountHint(String currency) {
    return 'Prefilled from the plan. Enter what really landed, in $currency.';
  }

  @override
  String get bills_income_receivedDone => 'Paycheck marked received.';

  @override
  String get bills_income_receivedLabel => 'Received';

  @override
  String get bills_income_recordDepositFirst =>
      'Record the deposit in Transactions first, then come back and link it.';

  @override
  String get bills_income_restored => 'Income source restored.';

  @override
  String bills_income_retireHeading(String name) {
    return 'Retire $name?';
  }

  @override
  String get bills_income_retireMessage =>
      'Choose the last day it counts. Earlier paychecks still count; later months count nothing.';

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
  String get bills_income_useDeposit => 'Use a deposit already recorded';

  @override
  String get bills_irregularHint => 'No set date. Mark it paid when it comes.';

  @override
  String get bills_kind_EVERY_N_MONTHS => 'Every few months';

  @override
  String get bills_kind_FORTNIGHTLY => 'Every other week';

  @override
  String get bills_kind_IRREGULAR => 'Irregular';

  @override
  String get bills_kind_MONTHLY => 'Every month';

  @override
  String get bills_kind_ONE_TIME => 'One time';

  @override
  String get bills_kind_WEEKLY => 'Every week';

  @override
  String get bills_kind_YEARLY => 'Every year';

  @override
  String get bills_kind_unknown => 'On a schedule';

  @override
  String get bills_lede => 'What you plan to pay. Mark one paid from an account to record it.';

  @override
  String get bills_left => 'left to spend';

  @override
  String get bills_leftHeading => 'What\'s left this month';

  @override
  String get bills_linkATransaction => 'Link a transaction';

  @override
  String bills_linkATransactionFor(String name, String date) {
    return 'Link a transaction to $name, due $date';
  }

  @override
  String get bills_markDue => 'Mark as due';

  @override
  String get bills_markPaid => 'Mark paid';

  @override
  String bills_markPaid_linkFromSavings(String account) {
    return 'Link the bank\'s transfer from $account';
  }

  @override
  String bills_markPaid_moveFromSavings(String amount, String account) {
    return 'Also move $amount from $account';
  }

  @override
  String bills_markPaid_paysCard(String card) {
    return 'This bill pays $card. Use Pay a card, so its purchases are settled.';
  }

  @override
  String bills_markPaid_recordDebt(String debt) {
    return 'Also record this against $debt';
  }

  @override
  String bills_markPaid_recordDebtHint(String debt) {
    return 'Logs the payment on $debt, so its balance and history move too.';
  }

  @override
  String bills_markPaidLede(String amount, String date) {
    return '$amount, due $date. Pick where it came from.';
  }

  @override
  String bills_markPaidLedeCard(String amount, String date) {
    return '$amount, due $date.';
  }

  @override
  String bills_markPaidTitle(String name) {
    return 'Mark $name paid';
  }

  @override
  String get bills_markedDue => 'Marked as due.';

  @override
  String get bills_markedPaid => 'Marked paid.';

  @override
  String get bills_month => 'Month';

  @override
  String get bills_name => 'Name';

  @override
  String get bills_nameHint => 'What you would call it out loud — “Rent”, “Phone”.';

  @override
  String get bills_noCategory => 'No category';

  @override
  String get bills_notCounted => 'not counted this month';

  @override
  String get bills_oneTime_date => 'Date';

  @override
  String get bills_oneTime_dateHint =>
      'The day it is due or arrives. It counts in that month only.';

  @override
  String get bills_otherAmount => 'Paid a different amount…';

  @override
  String get bills_outstandingLabel => 'Still to pay';

  @override
  String get bills_overdue => 'Overdue';

  @override
  String get bills_overspentNote => 'You\'ve spent past your plan this month.';

  @override
  String get bills_owed_asOfToday => 'Totals are as of today, not the month shown.';

  @override
  String get bills_owed_body =>
      'A balance, not a monthly cost, so it isn\'t taken off what\'s left.';

  @override
  String bills_owed_count(String count) {
    return 'Across $count debts';
  }

  @override
  String get bills_owed_countOne => 'On one debt';

  @override
  String get bills_owed_heading => 'Owed';

  @override
  String get bills_owed_help =>
      'What you owe in all is a balance, not a monthly commitment, so it is not taken off what is left; doing so would tell a household owing a year\'s wages that it has nothing to spend this month. The totals and the count are as they stand today, not as they stood in the month shown, because Nightjar Budget keeps no day-by-day ledger. With debts in several currencies, the count covers all of them and the totals cover one, because adding currencies would need a rate this instance may not have.';

  @override
  String get bills_owed_minimums => 'Minimums a month';

  @override
  String bills_owed_mixedCurrency(String currency) {
    return 'Count covers every currency; totals are $currency only.';
  }

  @override
  String get bills_owed_none => 'No debts recorded, so nothing here comes off what is left.';

  @override
  String bills_owed_notInBills(String amount) {
    return '$amount of minimums isn\'t a bill yet; that part is taken off what\'s left.';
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
  String get bills_paidFromChoose => 'Choose an account';

  @override
  String bills_paidFromFixed(String account) {
    return 'Paid from $account, by the charge it was matched to.';
  }

  @override
  String get bills_paidFromHint => 'Records the payment in that account.';

  @override
  String get bills_paidFromNone => 'Not set';

  @override
  String get bills_paidFromOther => 'Paid from another account…';

  @override
  String get bills_paidLabel => 'Paid';

  @override
  String get bills_paidNoTransaction => 'Paid, no transaction';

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
      'Where you pay it, starting https://. Nightjar Budget only links to it.';

  @override
  String get bills_payUrlInvalid => 'Use an address that starts with https://';

  @override
  String get bills_periodLabel => 'Choose a month';

  @override
  String bills_phone_depositGoesTo(String account) {
    return 'The deposit is recorded in $account.';
  }

  @override
  String bills_phone_markPaidTitle(String name) {
    return 'How was $name paid?';
  }

  @override
  String get bills_phone_noDepositAccount =>
      'This paycheck has no account. Use a deposit you already recorded.';

  @override
  String get bills_phone_notInPlanOpen => 'Open this transaction in the ledger';

  @override
  String bills_phone_notInPlanWhere(String date, String account) {
    return '$date · $account';
  }

  @override
  String bills_phone_useDepositLede(String name) {
    return 'Pick the money in that was $name. Nothing new is recorded.';
  }

  @override
  String get bills_phone_useDepositNone => 'No unlinked deposits near this date.';

  @override
  String get bills_recordIt => 'Record it';

  @override
  String get bills_recordPayment => 'Record a payment';

  @override
  String bills_recordTitle(String name) {
    return 'Record a payment for $name';
  }

  @override
  String bills_recorded_use(String amount, String payee, String date) {
    return '$amount to $payee on $date, already recorded';
  }

  @override
  String bills_recorded_useDeposit(String amount, String payee, String date) {
    return '$amount from $payee on $date, already recorded';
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
      'Stops being listed in new months. Recorded payments are kept. Restorable.';

  @override
  String get bills_retired => 'Bill retired.';

  @override
  String get bills_retiredHeading => 'Retired bills';

  @override
  String get bills_retiredNote => 'Not listed in new months; everything recorded is kept.';

  @override
  String bills_said_EVERY_N_MONTHS(String months, String date) {
    return 'Every $months months · next $date';
  }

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
  String bills_said_ONE_TIME(String date) {
    return 'Once, on $date';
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
  String get bills_saveUp_alreadySaved => 'Already saved';

  @override
  String bills_saveUp_behind(String amount) {
    return '$amount behind';
  }

  @override
  String get bills_saveUp_choose => 'Choose a savings account';

  @override
  String bills_saveUp_due(String date) {
    return 'Due $date';
  }

  @override
  String get bills_saveUp_heading => 'Saving up';

  @override
  String get bills_saveUp_hint => 'A share counts each month, so the month it\'s due isn\'t hit.';

  @override
  String get bills_saveUp_into => 'Into';

  @override
  String get bills_saveUp_linkLater => 'Link the bank\'s transfer';

  @override
  String get bills_saveUp_linked => 'Linked the bank\'s transfer from savings.';

  @override
  String bills_saveUp_moveLater(String amount, String account) {
    return 'Move $amount from $account';
  }

  @override
  String get bills_saveUp_moved => 'Moved back from savings.';

  @override
  String bills_saveUp_offStays(String amount, String account) {
    return '$amount stays in $account.';
  }

  @override
  String bills_saveUp_paid(String month) {
    return 'Paid · saving again from $month';
  }

  @override
  String bills_saveUp_plan(String amount, String date) {
    return '$amount a month until $date.';
  }

  @override
  String bills_saveUp_row(String monthly, String saved, String target) {
    return 'Saving $monthly/mo · $saved of $target';
  }

  @override
  String get bills_saveUp_setAside => 'Set aside';

  @override
  String get bills_saveUp_setAsideDone => 'Set aside';

  @override
  String get bills_saveUp_switch => 'Save up for it';

  @override
  String get bills_schedule => 'When it is due';

  @override
  String get bills_setAside_amount => 'Amount';

  @override
  String get bills_setAside_date => 'Date';

  @override
  String get bills_setAside_done => 'Set aside.';

  @override
  String get bills_setAside_from => 'From';

  @override
  String get bills_setAside_link => 'Link it';

  @override
  String get bills_setAside_linkIt => 'Already moved it? Link it';

  @override
  String bills_setAside_noRows(String account) {
    return 'Nothing new in $account to link.';
  }

  @override
  String get bills_setAside_recordIt => 'Record a new one';

  @override
  String bills_setAside_title(String name) {
    return 'Set aside for $name';
  }

  @override
  String get bills_setAside_which => 'Which one?';

  @override
  String get bills_short => 'short this month';

  @override
  String get bills_shortNote => 'Income doesn\'t cover your bills and set-asides this month.';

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
  String get bills_suggest_add => 'Add it';

  @override
  String get bills_suggest_cadence_FORTNIGHTLY => 'every two weeks';

  @override
  String get bills_suggest_cadence_MONTHLY => 'monthly';

  @override
  String get bills_suggest_cadence_WEEKLY => 'weekly';

  @override
  String get bills_suggest_cadence_YEARLY => 'yearly';

  @override
  String bills_suggest_dismissed(String payee) {
    return '$payee won\'t be suggested again.';
  }

  @override
  String get bills_suggest_have => 'Already have it';

  @override
  String get bills_suggest_heading => 'Looks like a bill';

  @override
  String get bills_suggest_intro =>
      'These charges come regularly and no bill covers them. Nothing is added unless you add it.';

  @override
  String get bills_suggest_link => 'Link it';

  @override
  String get bills_suggest_linked => 'Linked. Its charges now count toward that bill.';

  @override
  String get bills_suggest_notABill => 'Not a bill';

  @override
  String bills_suggest_note(String amount, String cadence) {
    return 'Adding it plans $amount $cadence. No money moves.';
  }

  @override
  String bills_suggest_seen(String count, String account) {
    return 'Seen $count times in $account';
  }

  @override
  String bills_suggest_summary(String amount, String cadence, String date) {
    return '$amount $cadence, next about $date';
  }

  @override
  String get bills_suggest_undo => 'Undo';

  @override
  String get bills_suggest_whichBill => 'Which bill is it?';

  @override
  String get bills_summary_movedToInvestments => 'Moved to investments';

  @override
  String get bills_surprising => 'Not what was budgeted';

  @override
  String get bills_tab_add => 'Add';

  @override
  String get bills_tab_addPaycheck => 'Add a paycheck';

  @override
  String bills_tab_billCount(String count) {
    return '$count bills';
  }

  @override
  String get bills_tab_billCountOne => '1 bill';

  @override
  String bills_tab_billsPaid(String paid, String count) {
    return '$paid of $count paid';
  }

  @override
  String get bills_tab_comingIn => 'Coming in';

  @override
  String get bills_tab_dayLate => '1 day late';

  @override
  String bills_tab_daysLate(String count) {
    return '$count days late';
  }

  @override
  String bills_tab_dueWhen(String schedule, String whenValue) {
    return '$schedule · $whenValue';
  }

  @override
  String bills_tab_empty(String month) {
    return 'Nothing planned for $month yet.';
  }

  @override
  String bills_tab_expected(String whenValue, String account) {
    return 'Expected $whenValue · $account';
  }

  @override
  String bills_tab_expectedNoAccount(String whenValue) {
    return 'Expected $whenValue';
  }

  @override
  String bills_tab_matched(String date, String account) {
    return 'Matched from your bank · $date · $account';
  }

  @override
  String bills_tab_matchedNoAccount(String date) {
    return 'Matched from your bank · $date';
  }

  @override
  String get bills_tab_more => 'More';

  @override
  String bills_tab_moreFor(String name) {
    return 'More for $name';
  }

  @override
  String get bills_tab_noPaycheckHeading => 'No paycheck this month';

  @override
  String bills_tab_noPaychecks(String month) {
    return 'No paychecks in $month.';
  }

  @override
  String get bills_tab_noSetDate => 'No set date';

  @override
  String get bills_tab_notCountedUntilPaid => 'Not counted until paid';

  @override
  String get bills_tab_notDueHeading => 'Not due this month';

  @override
  String bills_tab_nothingPaid(String month) {
    return 'Nothing paid yet in $month.';
  }

  @override
  String bills_tab_nothingToPay(String month) {
    return 'Nothing left to pay in $month.';
  }

  @override
  String bills_tab_overdueAmount(String amount) {
    return '$amount overdue';
  }

  @override
  String bills_tab_paychecksReceived(String received, String count) {
    return '$received of $count paychecks received';
  }

  @override
  String bills_tab_paychecksReceivedOne(String received) {
    return '$received of 1 paycheck received';
  }

  @override
  String bills_tab_paysDebt(String debt) {
    return 'Pays the $debt';
  }

  @override
  String bills_tab_paysDebtFrom(String debt, String account) {
    return 'Pays the $debt · from $account';
  }

  @override
  String get bills_tab_planHeading => 'How the month adds up';

  @override
  String bills_tab_received(String date) {
    return 'Received $date';
  }

  @override
  String bills_tab_recorded(String date) {
    return 'You recorded this · $date';
  }

  @override
  String get bills_tab_seeAll => 'See all';

  @override
  String get bills_tab_seeAllLabel => 'See all in Needs you';

  @override
  String bills_tab_showAll(String count) {
    return 'Show all $count';
  }

  @override
  String get bills_tab_showFewer => 'Show fewer';

  @override
  String get bills_tab_today => 'today';

  @override
  String get bills_tab_tomorrow => 'tomorrow';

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
  String get bills_title => 'Bills & income';

  @override
  String get bills_tolerance => 'Give or take';

  @override
  String bills_toleranceHint(String currency) {
    return 'How far from expected is normal, in $currency. Further out is flagged.';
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
  String get bills_useTransaction => 'Use a transaction already recorded';

  @override
  String get bills_useTransactionAccount => 'Account';

  @override
  String get bills_useTransactionAny => 'All accounts';

  @override
  String get bills_useTransactionDone => 'Linked. The bill is marked paid.';

  @override
  String bills_useTransactionLede(String name) {
    return 'Pick the money out that paid $name. No second payment is recorded.';
  }

  @override
  String get bills_useTransactionNone =>
      'No unlinked spending near the due date. Use Paid from to record one.';

  @override
  String get bills_useTransactionUse => 'Use this one';

  @override
  String bills_useTransactionUseFor(String payee, String date, String name) {
    return 'Use $payee on $date for $name';
  }

  @override
  String get bills_variesBy => 'Varies by up to';

  @override
  String get budget_bills_all => 'All bills';

  @override
  String get budget_bills_allPaid => 'Every bill this month is paid.';

  @override
  String budget_bills_due(String date) {
    return 'Due $date';
  }

  @override
  String get budget_bills_heading => 'Bills this month';

  @override
  String get budget_bills_none => 'No bills this month.';

  @override
  String budget_bills_stillToPay(String outstanding, String total) {
    return '$outstanding still to pay of $total';
  }

  @override
  String get budget_card_addHint => 'Groceries, fuel, a night out…';

  @override
  String budget_card_entries(String count) {
    return '$count entries';
  }

  @override
  String get budget_card_entryOne => '1 entry';

  @override
  String get budget_card_everyMonth => 'Every month';

  @override
  String budget_card_name(String name, String left, String spent, String amount) {
    return '$name, $left left, spent $spent of $amount';
  }

  @override
  String budget_card_nameOver(String name, String over, String spent, String amount) {
    return '$name, over by $over, spent $spent of $amount';
  }

  @override
  String get budget_card_noAmount => 'No amount set';

  @override
  String get budget_card_nothingSpent => 'Nothing spent yet';

  @override
  String budget_card_overBy(String amount) {
    return 'Over by $amount';
  }

  @override
  String budget_card_spentOf(String spent, String amount) {
    return 'Spent $spent of $amount';
  }

  @override
  String get budget_cardError => 'Couldn\'t load this';

  @override
  String get budget_envelopes_heading => 'Envelopes';

  @override
  String get budget_envelopes_jarNote =>
      'A jar shows what\'s left: full means untouched, empty means spent.';

  @override
  String get budget_envelopes_lede => 'For spending that changes week to week.';

  @override
  String budget_envelopes_leftOf(String left, String amount) {
    return '$left left of $amount';
  }

  @override
  String get budget_fix_leave => 'Leave it';

  @override
  String get budget_fix_noMoneyMoves =>
      'Raising the plan moves no money. Still free stays the same.';

  @override
  String budget_fix_over(String name, String amount) {
    return '$name went $amount over.';
  }

  @override
  String budget_fix_raise(String amount) {
    return 'Raise to $amount';
  }

  @override
  String budget_fix_raised(String name, String amount) {
    return '$name\'s plan is now $amount.';
  }

  @override
  String get budget_fix_undo => 'Undo';

  @override
  String budget_fix_undone(String name, String amount) {
    return '$name\'s plan is back to $amount.';
  }

  @override
  String budget_free_daysToGo(String count) {
    return '$count days to go.';
  }

  @override
  String get budget_free_how => 'How is this worked out?';

  @override
  String get budget_free_label => 'Still free this month';

  @override
  String get budget_free_lastDay => 'Last day of the month.';

  @override
  String get budget_free_legend => 'What the month\'s income is planned for';

  @override
  String budget_free_ofIncome(String income, String committed) {
    return 'Of $income coming in, $committed is already planned.';
  }

  @override
  String get budget_free_overLabel => 'Over plan this month';

  @override
  String get budget_free_segment => 'Still free';

  @override
  String get budget_fresh_body => 'Envelopes hold money for spending that changes week to week.';

  @override
  String budget_fresh_had(String month, String count) {
    return '$month had $count.';
  }

  @override
  String budget_fresh_heading(String month) {
    return '$month is a fresh page';
  }

  @override
  String budget_fresh_repeatAll(String month, String count) {
    return 'Repeat $month\'s $count envelopes';
  }

  @override
  String budget_fresh_repeatOne(String month) {
    return 'Repeat $month\'s envelope';
  }

  @override
  String get budget_fresh_repeated => 'They repeat every month now.';

  @override
  String get budget_fresh_scratch => 'Start from scratch';

  @override
  String budget_fresh_stoppedAt(String name, String names) {
    return 'Stopped at $name. Repeated so far: $names.';
  }

  @override
  String budget_fresh_stoppedFirst(String name) {
    return '$name wasn\'t repeated, so nothing was.';
  }

  @override
  String get budget_lede => 'Your plan for the month, and how it\'s going.';

  @override
  String get budget_newEnvelope => 'New envelope';

  @override
  String get budget_spending_heading => 'Spending by category';

  @override
  String get budget_title => 'Budget';

  @override
  String get calendar_amounts => 'Amounts';

  @override
  String get calendar_amountsHidden => 'Left out';

  @override
  String get calendar_amountsShown => 'Shown in titles';

  @override
  String get calendar_copied => 'Copied.';

  @override
  String get calendar_copy => 'Copy link';

  @override
  String get calendar_copyManual => 'Selected. Copy it with your keyboard.';

  @override
  String get calendar_create => 'Make a calendar link';

  @override
  String get calendar_endsWhen =>
      'Changing your password or leaving the household turns your link off.';

  @override
  String get calendar_heading => 'Calendar link';

  @override
  String get calendar_howApple =>
      'Apple Calendar: File, then New Calendar Subscription. Paste the link.';

  @override
  String get calendar_howGoogle =>
      'Google Calendar: Other calendars, then +, then From URL. Paste the link.';

  @override
  String get calendar_howHeading => 'Add it to your calendar';

  @override
  String get calendar_howIphone =>
      'iPhone: Settings, Calendar, Accounts, Add Account, Other, Add Subscribed Calendar.';

  @override
  String get calendar_howOutlook =>
      'Outlook: Add calendar, then Subscribe from web. Paste the link.';

  @override
  String get calendar_includeAmounts => 'Include amounts in event titles';

  @override
  String get calendar_includeAmountsHint => 'Off, titles say only what is due, like “Rent due”.';

  @override
  String get calendar_lastRead => 'Last read by a calendar';

  @override
  String get calendar_lede =>
      'See your household’s bills, debt payments and paydays in your calendar app.';

  @override
  String get calendar_linkLabel => 'Your calendar link';

  @override
  String get calendar_made =>
      'Here is your link. It’s shown only now, so copy it before you leave.';

  @override
  String get calendar_madeOn => 'Made';

  @override
  String get calendar_neverRead => 'Not yet';

  @override
  String get calendar_none => 'You don’t have a calendar link.';

  @override
  String get calendar_off => 'Your server’s administrator hasn’t turned calendar links on.';

  @override
  String get calendar_plainHttp =>
      'This server isn’t using https, so your calendar app will fetch this link unencrypted.';

  @override
  String get calendar_privacyAnyone =>
      'Anyone who has the link can see what it shows, with no sign-in. Keep it to yourself.';

  @override
  String get calendar_privacyContents =>
      'It shows last month to a year ahead. Never accounts, numbers or balances.';

  @override
  String get calendar_privacyProvider =>
      'Google, Apple or Microsoft keep a copy of what it shows if you add it there.';

  @override
  String get calendar_reachable =>
      'Google and Outlook read it from the internet, so your server must be reachable.';

  @override
  String get calendar_replace => 'Make a new link';

  @override
  String get calendar_replaceHeading => 'Make a new link?';

  @override
  String get calendar_replaceMessage =>
      'Your current link stops working, and calendars using it stop updating.';

  @override
  String get calendar_turnOff => 'Turn off link';

  @override
  String get calendar_turnOffHeading => 'Turn off your calendar link?';

  @override
  String get calendar_turnOffMessage =>
      'Calendars using it stop updating. You can make a new link at any time.';

  @override
  String get calendar_turnedOffNotice => 'Your calendar link is off.';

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
  String get card_cashBack_amount => 'Amount';

  @override
  String get card_cashBack_changeRate => 'Change reward rate';

  @override
  String get card_cashBack_chooseAccount => 'Choose an account';

  @override
  String get card_cashBack_creditLine => 'Statement credit';

  @override
  String get card_cashBack_date => 'Date it arrived';

  @override
  String get card_cashBack_deposit => 'Deposit into an account';

  @override
  String get card_cashBack_depositAccount => 'Paid into';

  @override
  String card_cashBack_depositLine(String account) {
    return 'Deposit into $account';
  }

  @override
  String card_cashBack_earnedIn(String year) {
    return 'Earned in $year';
  }

  @override
  String card_cashBack_estimate(String amount) {
    return 'About $amount this month';
  }

  @override
  String card_cashBack_estimateFrom(String purchases) {
    return 'An estimate from $purchases of purchases this month. It moves no money.';
  }

  @override
  String get card_cashBack_fromBank => 'From the bank';

  @override
  String get card_cashBack_heading => 'Cash back';

  @override
  String get card_cashBack_lede =>
      'Cash back is money in: a credit on this card, or a deposit into an account.';

  @override
  String get card_cashBack_noRate => 'None set';

  @override
  String get card_cashBack_none => 'No cash back recorded yet.';

  @override
  String get card_cashBack_rate => 'Reward rate';

  @override
  String get card_cashBack_rateHint => 'For example 1.5. Used only for an estimate.';

  @override
  String get card_cashBack_rateInvalid => 'Enter a rate above 0 and up to 100, like 1.5.';

  @override
  String get card_cashBack_rateLabel => 'Cash back rate (%)';

  @override
  String get card_cashBack_rateRemove => 'Remove rate';

  @override
  String get card_cashBack_rateRemoved => 'Reward rate removed.';

  @override
  String get card_cashBack_rateSave => 'Save rate';

  @override
  String get card_cashBack_rateSaved => 'Reward rate saved.';

  @override
  String card_cashBack_rateTitle(String name) {
    return 'Reward rate for $name';
  }

  @override
  String card_cashBack_rateValue(String rate) {
    return '$rate%';
  }

  @override
  String get card_cashBack_recent => 'Recent cash back';

  @override
  String get card_cashBack_record => 'Record cash back';

  @override
  String card_cashBack_recordTitle(String name) {
    return 'Record cash back on $name';
  }

  @override
  String card_cashBack_recorded(String amount) {
    return 'Cash back of $amount recorded.';
  }

  @override
  String get card_cashBack_save => 'Record cash back';

  @override
  String get card_cashBack_setRate => 'Set reward rate';

  @override
  String get card_cashBack_statementCredit => 'Statement credit on this card';

  @override
  String get card_cashBack_statementCreditHint => 'Lowers what the card owes.';

  @override
  String get card_cashBack_undo => 'Undo';

  @override
  String card_cashBack_undoBody(String amount, String date, String account) {
    return 'The $amount of cash back on $date is removed from $account.';
  }

  @override
  String card_cashBack_undoBodyBank(String amount, String date, String account) {
    return 'The $amount on $date is no longer cash back. The row in $account stays.';
  }

  @override
  String get card_cashBack_undoConfirm => 'Undo cash back';

  @override
  String get card_cashBack_undoTitle => 'Undo this cash back?';

  @override
  String card_cashBack_undone(String amount) {
    return 'Cash back of $amount undone.';
  }

  @override
  String get card_cashBack_where => 'Where it went';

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
  String card_countsExtra(String partValue, String month) {
    return '$partValue counts toward $month\'s planned extra';
  }

  @override
  String get card_countsExtraHint => 'A planning figure: no money moves.';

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
  String get card_stopCounting => 'Stop counting this';

  @override
  String card_stopCountingFor(String date) {
    return 'Stop counting the $date payment toward the planned extra';
  }

  @override
  String get card_stoppedCounting => 'It no longer counts toward the planned extra. Nothing moved.';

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
  String cardPay_countedExtra(String partValue, String month) {
    return '$partValue counts toward $month\'s planned extra.';
  }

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
      'The money leaves this account and reaches each card as one transfer. Not spending.';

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
      'Hidden when recording new transactions; past ones still show it. Restorable.';

  @override
  String get categories_archived => 'Category archived.';

  @override
  String get categories_archivedHeading => 'Archived categories';

  @override
  String get categories_archivedNote => 'Hidden when recording; past transactions still show them.';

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
    return 'Its $count sub-categories go too. Transactions stay but need a category. Can\'t be undone.';
  }

  @override
  String get categories_deleted => 'Category deleted.';

  @override
  String get categories_editTitle => 'Edit category';

  @override
  String get categories_emptyBody =>
      'Categories show where your money goes. Add the ones you want.';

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
      'A category\'s kind can\'t change; it would reinterpret what\'s filed under it.';

  @override
  String get categories_kindFromParentHint =>
      'A sub-category uses the same kind as the category it sits under.';

  @override
  String get categories_lede => 'Group what your money was for. Edit them to fit how you spend.';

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
  String checkIn_bills_cardMinimum(String minimum) {
    return 'The minimum is $minimum.';
  }

  @override
  String checkIn_bills_cardOwes(String owed, String date) {
    return 'It owes $owed, due $date.';
  }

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
  String get checkIn_bills_matchedHeading => 'Matched for you';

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
  String checkIn_bills_stillToPayLine(String amount) {
    return '$amount still to pay this month.';
  }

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
  String get checkIn_categorize_lede => 'Pick one. Nightjar Budget can remember the shop.';

  @override
  String checkIn_categorize_more(String count) {
    return 'And $count more in the ledger.';
  }

  @override
  String get checkIn_categorize_moreLink => 'See them all';

  @override
  String get checkIn_categorize_other => 'Other…';

  @override
  String get checkIn_categorize_rememberShops => 'Remember these shops next time';

  @override
  String get checkIn_categorize_rememberShopsHint =>
      'Only the shops filed in this check-in. Their next rows are filed the same way.';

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
  String get checkIn_charge_mapIt => 'Yes, add it';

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
    return 'A repeating $amount has hit $account three months running. Map it to $bill?';
  }

  @override
  String checkIn_charge_recurringPick(String amount, String account) {
    return 'A repeating $amount has hit $account three months running. Which bill is it?';
  }

  @override
  String get checkIn_charge_remember =>
      'Remember: this payee\'s charges of this amount, in this account, pay this bill';

  @override
  String get checkIn_charge_whichBill => 'Which bill';

  @override
  String get checkIn_charge_whichDate => 'Which due date';

  @override
  String checkIn_choice_debt(String debt) {
    return 'Pay down $debt';
  }

  @override
  String checkIn_choice_debtCarriesInterest(String debt, String interest) {
    return '$debt\'s first payment this month: $interest interest. Later ones come off the balance.';
  }

  @override
  String checkIn_choice_debtMoves(String debt, String from, String to) {
    return 'Moves $debt from $from to $to.';
  }

  @override
  String checkIn_choice_debtNeverMoves(String amount, String debt) {
    return 'Records $amount paid to $debt today. Pay at your bank; Nightjar Budget moves no money.';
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
  String checkIn_choice_debtTakenFrom(String amount, String debt, String account) {
    return 'Records $amount paid to $debt today, taken out of $account.';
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
    return 'Records $amount set aside for $goal today. Move the money yourself.';
  }

  @override
  String checkIn_choice_goalSetAsideFrom(String amount, String goal, String account) {
    return 'Records $amount set aside for $goal today, from $account.';
  }

  @override
  String get checkIn_choice_noMoneyMoves => 'No money moves.';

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
  String get checkIn_clear => 'Clear answer';

  @override
  String checkIn_completedBy(String name, String date) {
    return 'Finished by $name on $date';
  }

  @override
  String get checkIn_completedLede => 'What it recorded. Each record lives where it always does.';

  @override
  String get checkIn_discard => 'Discard this draft';

  @override
  String get checkIn_discardMessage => 'Every answer in it is deleted. Nothing else changes.';

  @override
  String get checkIn_discardTitle => 'Discard this check-in?';

  @override
  String get checkIn_discarded => 'The draft was discarded.';

  @override
  String checkIn_doneForWeek(String week) {
    return 'Done for week $week.';
  }

  @override
  String checkIn_draftOpen(String week) {
    return 'A check-in for $week is unfinished. Finish or discard it first.';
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
  String get checkIn_finish => 'Finish check-in';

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
      'Marking a paycheck received counts it at once, as on Budget. It isn\'t a check-in answer.';

  @override
  String checkIn_income_notYet(String name, String date, String amount) {
    return '$name · due $date · $amount planned';
  }

  @override
  String get checkIn_leaveIt => 'Leave it';

  @override
  String get checkIn_mapping_exact => 'exact match';

  @override
  String get checkIn_mapping_label => 'Mapped';

  @override
  String get checkIn_mapping_removed =>
      'Mapping removed. The next check-in will ask about that charge again.';

  @override
  String get checkIn_mapping_unmap => 'Unmap';

  @override
  String checkIn_mapping_varies(String amount) {
    return 'amount varies ±$amount';
  }

  @override
  String checkIn_next_dueNextWeek(String count, String bills) {
    return '$count bills due next week: $bills.';
  }

  @override
  String checkIn_next_dueNextWeekOne(String bills) {
    return '1 bill due next week: $bills.';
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
      'Below zero: this month\'s plan has already spent more than it has.';

  @override
  String checkIn_next_perDay(String amount) {
    return 'About $amount a day';
  }

  @override
  String get checkIn_next_short =>
      'The month is already short, so next week is the only place for it.';

  @override
  String checkIn_next_streak(String count) {
    return '$count weeks in a row.';
  }

  @override
  String checkIn_next_streakMoved(String count, String from, String to) {
    return '$count weeks under target in a row moved the debt-free date from $from to $to.';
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
      'How the week looks so far. Start the check-in to answer it.';

  @override
  String get checkIn_notStartedReadOnly =>
      'No check-in started yet. Only an owner or member can answer it.';

  @override
  String checkIn_note_attach(String bill) {
    return 'Marks $bill paid with this charge. No new money is recorded.';
  }

  @override
  String get checkIn_note_markPaid => 'You\'ll choose the account it came from.';

  @override
  String get checkIn_nothingNew => 'Nothing new this week.';

  @override
  String get checkIn_odd_heading => 'Bigger than usual';

  @override
  String get checkIn_odd_noOffer =>
      'Nightjar Budget can\'t tell which bill this is, so there\'s nothing to record.';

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
    return '$count transactions are in other currencies. A check-in covers your base currency only.';
  }

  @override
  String get checkIn_overdue_heading => 'Not marked paid';

  @override
  String get checkIn_overdue_markPaid => 'Mark paid';

  @override
  String checkIn_overdue_paidFrom(String account) {
    return 'Paid from $account.';
  }

  @override
  String checkIn_overdue_reason(String bill, String date, String amount) {
    return '$bill was due $date ($amount) and hasn\'t been marked paid.';
  }

  @override
  String get checkIn_overdue_skip => 'Skip this month';

  @override
  String get checkIn_overdue_usesTransaction => 'Uses a transaction already recorded.';

  @override
  String checkIn_phone_listAnd(String rest, String last) {
    return '$rest and $last';
  }

  @override
  String checkIn_phone_paidFrom(String account) {
    return 'Finish records it from $account.';
  }

  @override
  String get checkIn_phone_paidFromHint => 'Finish records the payment from this account.';

  @override
  String get checkIn_phone_usingTransaction => 'Finish uses the transaction you picked.';

  @override
  String checkIn_progress(String answered, String shown) {
    return '$answered of $shown answered';
  }

  @override
  String get checkIn_prompt_continue => 'Continue';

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
      'Turn on \"Remember these shops next time\" to remember it; the next check-in pre-answers it.';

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
  String get checkIn_savedAsYouGo => 'Saved as you go. Stop any time.';

  @override
  String get checkIn_saving => 'Saving…';

  @override
  String checkIn_spent(String amount) {
    return 'You spent $amount this week.';
  }

  @override
  String checkIn_spentSoFar(String amount) {
    return 'You spent $amount so far this week.';
  }

  @override
  String get checkIn_stale_already_recorded => 'This was recorded on Budget in the meantime.';

  @override
  String get checkIn_stale_basis_changed =>
      'The week changed: new rows, a rule, a bill or a goal. Look it over and finish again.';

  @override
  String get checkIn_stale_bill_inactive => 'That bill has been retired.';

  @override
  String get checkIn_stale_debt_paid_off => 'That debt is paid off.';

  @override
  String get checkIn_stale_goal_archived => 'That goal has been archived.';

  @override
  String get checkIn_stale_limit_reached => 'That goal or debt has as many records as it can hold.';

  @override
  String get checkIn_stale_pay_the_card =>
      'A bill can\'t be paid from the card it pays. Choose another account.';

  @override
  String get checkIn_stale_subject_changed =>
      'This changed in the ledger after you answered. Check it again.';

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
      'Something changed, so nothing was recorded. Re-check the marked items.';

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
  String get checkIn_step_BILLS => 'Bills';

  @override
  String get checkIn_step_CATEGORIZE => 'Categorize';

  @override
  String get checkIn_step_NEXT_WEEK => 'Next week';

  @override
  String get checkIn_step_WHATS_NEW => 'What\'s new';

  @override
  String get checkIn_stepDone => 'done';

  @override
  String checkIn_stepper(String current, String total, String name, String done) {
    return 'Step $current of $total · $name · $done done';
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
  String get checkIn_surplus_from => 'From';

  @override
  String get checkIn_surplus_fromNone => 'Choose an account';

  @override
  String get checkIn_surplus_onTarget => 'Right on your weekly figure.';

  @override
  String checkIn_surplus_over(String amount) {
    return '$amount over your weekly figure.';
  }

  @override
  String checkIn_surplus_under(String amount) {
    return '$amount under your weekly figure.';
  }

  @override
  String get checkIn_title => 'Four small steps, then you\'re done';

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
  String get checkIn_whatsNew_justSoYouKnow => 'Just so you know. Nothing to answer.';

  @override
  String get checkIn_whatsNew_needsYou => 'Needs you';

  @override
  String get checkIn_whatsNew_quiet =>
      'Quiet week otherwise. Nothing else looks out of the ordinary.';

  @override
  String checkIn_youSaid(String choice) {
    return 'You said: $choice';
  }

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
  String get common_helpToggle => 'How is this worked out?';

  @override
  String get common_loading => 'Loading…';

  @override
  String get common_next => 'Next';

  @override
  String get common_nextMonth => 'Next month';

  @override
  String get common_previous => 'Previous';

  @override
  String get common_previousMonth => 'Previous month';

  @override
  String get common_retry => 'Try again';

  @override
  String get common_save => 'Save';

  @override
  String get common_saving => 'Saving…';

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
  String get connect_connectedLede =>
      'This is a Nightjar Budget server. What would you like to do?';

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
      'The server\'s certificate isn\'t trusted. Install its authority on this phone and retry.';

  @override
  String get connect_error_certificateWrongName =>
      'The certificate is for a different name. Use that name, or fix the certificate.';

  @override
  String get connect_error_hostNotFound =>
      'No server answers to that name. Check the spelling and this phone\'s network.';

  @override
  String get connect_error_notBudgetOwl =>
      'Something answered at that address, but it isn\'t a Nightjar Budget server.';

  @override
  String get connect_error_phoneNotCleared =>
      'This phone couldn\'t clear the previous server\'s data, so nothing connected. Try again.';

  @override
  String get connect_error_transport => 'The connection to the server failed part-way. Try again.';

  @override
  String get connect_error_unreachable =>
      'The server didn\'t answer. It may be off, or unreachable from this phone\'s network.';

  @override
  String connect_error_versionMismatch(String server, String app) {
    return 'Server API is version $server; this app needs $app. Update the older one.';
  }

  @override
  String get connect_join => 'I have an invitation link';

  @override
  String get connect_lede =>
      'Nightjar Budget runs on your household\'s server. Enter the address you use in a browser.';

  @override
  String get connect_problem_cleartext =>
      'That address starts with http://. Nightjar Budget only connects over HTTPS.';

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
  String creditUsage_available(String amount) {
    return '$amount available';
  }

  @override
  String get creditUsage_debtLimitHint =>
      'Optional. With a limit, the plan shows how much of it you\'re using.';

  @override
  String creditUsage_high(String percent) {
    return 'Over $percent used. This is close to the limit.';
  }

  @override
  String get creditUsage_highPercent => 'Strong warning above (%)';

  @override
  String get creditUsage_levels => 'Usage notes';

  @override
  String get creditUsage_levelsHint =>
      'Whole numbers from 1 to 100, each higher than the one before.';

  @override
  String get creditUsage_levelsLede =>
      'These apply to every card and line of credit in the household.';

  @override
  String get creditUsage_levelsOffSummary => 'Usage notes are off.';

  @override
  String get creditUsage_levelsOn => 'Show a note as a card fills up';

  @override
  String get creditUsage_levelsSaved => 'Usage notes saved.';

  @override
  String creditUsage_levelsSummary(String note, String warning, String high) {
    return 'Notes above $note, $warning and $high of a limit.';
  }

  @override
  String get creditUsage_levelsTitle => 'When to note card usage';

  @override
  String get creditUsage_limitOnCard => 'The limit is the card\'s. Change it on the accounts page.';

  @override
  String get creditUsage_meterLabel => 'Credit used';

  @override
  String creditUsage_meterLabelNamed(String name) {
    return '$name: credit used';
  }

  @override
  String creditUsage_meterText(String percent) {
    return '$percent of the limit used';
  }

  @override
  String creditUsage_note(String percent) {
    return 'Over $percent used. Keeping it lower can help your credit score.';
  }

  @override
  String get creditUsage_notePercent => 'Gentle note above (%)';

  @override
  String creditUsage_overBy(String amount) {
    return 'Over the limit by $amount';
  }

  @override
  String get creditUsage_overLimit => 'Over the limit. New spending may be declined.';

  @override
  String creditUsage_total(String percent, String limit, String available) {
    return 'Cards with a limit: $percent used of $limit, $available available';
  }

  @override
  String creditUsage_used(String percent) {
    return '$percent used';
  }

  @override
  String creditUsage_warning(String percent) {
    return 'Over $percent used. Paying some of it off soon would help.';
  }

  @override
  String get creditUsage_warningPercent => 'Warning above (%)';

  @override
  String get debt_add => 'Add a debt';

  @override
  String get debt_addTitle => 'Add a debt';

  @override
  String get debt_archive_confirmBody =>
      'It leaves the plan and net worth. Its history is kept, and you can put it back.';

  @override
  String debt_archive_confirmTitle(String name) {
    return 'Remove $name from the plan?';
  }

  @override
  String get debt_archive_heading => 'Archived';

  @override
  String get debt_archive_here => 'Out of the plan and net worth. Its history is kept.';

  @override
  String get debt_archive_hide => 'Hide archived';

  @override
  String get debt_archive_note => 'Out of the plan and net worth. Put one back to count it again.';

  @override
  String get debt_archive_putBack => 'Put back';

  @override
  String get debt_archive_putBackDone => 'Back in the plan.';

  @override
  String get debt_archive_remove => 'Remove from plan';

  @override
  String get debt_archive_removed => 'Removed from the plan. Its history is kept.';

  @override
  String debt_archive_show(String count) {
    return 'Show $count archived';
  }

  @override
  String get debt_arrangeHint => 'Move a debt up or down to set the order. Dates update each time.';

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
    return 'Estimate: $months months on from the $amount confirmed $date.';
  }

  @override
  String get debt_balance_help =>
      'An estimate rolls the balance you last confirmed forward, assuming the minimum was paid and the interest in between was added. After a year without a confirmation, the confirmed figure is shown instead of a year of guesses. A statement figure puts it right.';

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
    return 'Estimated too long: showing the $amount confirmed on $date.';
  }

  @override
  String get debt_balanceConfirmed =>
      'Balance confirmed. Any difference is recorded as a correction.';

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
    return 'Updated from your bank on $date';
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
      'The balances this debt\'s history is built from. An old statement extends it back.';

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
    return 'The balance of $amount on $date leaves this history. Today\'s balance is unchanged.';
  }

  @override
  String debt_balances_removeLabel(String date) {
    return 'Remove the old statement from $date';
  }

  @override
  String debt_balances_removeLabelOther(String date) {
    return 'Remove the balance from $date';
  }

  @override
  String get debt_balances_removeTitle => 'Remove this old statement?';

  @override
  String get debt_balances_removeTitleOther => 'Remove this balance?';

  @override
  String get debt_balances_removed => 'Old statement removed.';

  @override
  String get debt_balances_removedOther => 'Balance removed. Your history no longer reads it.';

  @override
  String debt_bothDates(String own, String plan) {
    return 'Gone by $own on its own payment · $plan in your plan';
  }

  @override
  String debt_bothDatesRollOver(String own, String plan, String from) {
    return 'Gone by $own on its own payment · $plan in your plan (roll-over from $from)';
  }

  @override
  String get debt_byHand => 'Kept by you, not your bank. Log each payment, or mark its bill paid.';

  @override
  String get debt_byHand_estimate =>
      'An estimate, kept by you. Confirm it from a statement to keep it current.';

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
    return 'With your extra: $amount a month to debt ($minimums minimums + $extra extra).';
  }

  @override
  String get debt_chart_atMinimum => 'At the minimum — the comparison';

  @override
  String get debt_chart_atMinimumNote => 'Assumes your minimum never changes.';

  @override
  String debt_chart_buying(String extra, String months, String soon, String lateValue) {
    return '$extra extra buys $months months: gone by $soon instead of $lateValue.';
  }

  @override
  String debt_chart_clearsMarker(String month) {
    return 'Gone by $month';
  }

  @override
  String get debt_chart_colMonth => 'Month';

  @override
  String debt_chart_detailAssumes(String amount) {
    return 'The first line assumes $amount a month.';
  }

  @override
  String get debt_chart_help =>
      'The comparison line assumes the minimum never changes. A card\'s real minimum falls as the balance falls, which stretches it out further, so the comparison is kinder to the minimum than reality is.';

  @override
  String get debt_chart_hideTable => 'Hide the table';

  @override
  String get debt_chart_inYourPlan => 'In your plan, with planned extras';

  @override
  String debt_chart_inYourPlanNote(String amount) {
    return 'Gone by uses your regular $amount a month. In your plan adds your planned extras.';
  }

  @override
  String get debt_chart_legend_minimums => 'Minimums only';

  @override
  String get debt_chart_legend_plan => 'Your plan';

  @override
  String debt_chart_marker(String month) {
    return 'Debt-free $month';
  }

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
  String get debt_chart_showTable => 'Show as a table';

  @override
  String get debt_chart_snowballSame => 'Smallest first gives the same date.';

  @override
  String debt_chart_stride(String months) {
    return 'Each point stands for $months months.';
  }

  @override
  String get debt_chart_tableCaption => 'What is still owed at the start of each month';

  @override
  String get debt_chartHeading => 'Balance to zero';

  @override
  String get debt_chip_bank => 'Bank';

  @override
  String debt_chip_byHand(String date) {
    return 'By hand · $date';
  }

  @override
  String get debt_chip_estimate => 'Estimate';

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
    return 'Gone $month';
  }

  @override
  String debt_clears_onMinimums(String month) {
    return '$month on minimums';
  }

  @override
  String get debt_clears_unknown => 'No date yet';

  @override
  String get debt_col_rung => 'Rung';

  @override
  String get debt_compareHeading => 'Highest rate first or smallest first';

  @override
  String debt_comparison_both(String cheaper, String sooner, String months) {
    return '$cheaper costs less interest. $sooner clears the first debt $months months sooner.';
  }

  @override
  String debt_comparison_cheaperOnly(String cheaper) {
    return '$cheaper costs less interest; both clear the first debt the same month.';
  }

  @override
  String get debt_comparison_same =>
      'Both orders cost the same and finish together. Pick whichever you\'ll stick to.';

  @override
  String get debt_created => 'Debt added.';

  @override
  String get debt_creditLimit => 'Credit limit';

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
      'A debt is a balance you\'re paying down. Add one to rank it and see when each is gone.';

  @override
  String get debt_empty_counted =>
      'If a minimum is already a bill, pick the bill so it\'s counted once.';

  @override
  String get debt_empty_heading => 'No debts. Nothing to plan.';

  @override
  String get debt_emptyReadOnly =>
      'You can see the plan, and only an owner or a member can add a debt.';

  @override
  String debt_estimate_assumed(String months, String minimum) {
    return 'Estimate: $months months of $minimum payments assumed since you last confirmed.';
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
      'A different figure is recorded as a correction; nothing recorded changes.';

  @override
  String get debt_estimate_figureEstimate => 'estimated balance now';

  @override
  String get debt_estimate_figureStale => 'the last figure you confirmed';

  @override
  String get debt_estimate_help =>
      'The balance is rolled forward from the last figure you confirmed, assuming each minimum was paid and the interest added. If your figure disagrees, the difference is recorded as a correction in the history. Nothing already recorded is quietly changed. After a year unconfirmed, the last confirmed figure is shown instead.';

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
    return '$months months unconfirmed, so this shows the $amount you last gave.';
  }

  @override
  String get debt_estimate_staleTitle => 'Time for a statement';

  @override
  String get debt_estimate_stopEstimating => 'Stop estimating; use the last confirmed figure';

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
    return '$months months sooner and $interest less interest than with no extra.';
  }

  @override
  String debt_extraSaves_oneMonth(String interest) {
    return 'A month sooner and $interest less interest than with no extra.';
  }

  @override
  String debt_extraSaves_sameMonth(String interest) {
    return '$interest less interest than with no extra; debt-free the same month.';
  }

  @override
  String get debt_extras_change => 'Change';

  @override
  String debt_extras_changeNamed(String month) {
    return 'Change the planned extra for $month';
  }

  @override
  String get debt_extras_heading => 'Planned extras';

  @override
  String debt_extras_monthly(String amount) {
    return '$amount every month';
  }

  @override
  String get debt_extras_monthlyNote => 'Goes to the debt at the top of the order.';

  @override
  String get debt_extras_noMonthly => 'No extra every month yet';

  @override
  String debt_extras_note(String amount, String name) {
    return 'When a $amount payment reaches $name, Nightjar Budget asks if it\'s this one.';
  }

  @override
  String debt_extras_paid(String month) {
    return 'Planned for $month · paid';
  }

  @override
  String get debt_extras_paidIt => 'I\'ve paid it';

  @override
  String debt_extras_paidItNamed(String amount, String name) {
    return 'I\'ve paid it: $amount to $name';
  }

  @override
  String debt_extras_partly(String month, String paid, String amount) {
    return 'Planned for $month · $paid of $amount paid';
  }

  @override
  String get debt_extras_planOne => 'Plan one';

  @override
  String get debt_extras_planOneLabel => 'Plan one extra payment';

  @override
  String debt_extras_to(String amount, String name) {
    return '$amount to $name';
  }

  @override
  String debt_extras_waiting(String month) {
    return 'Planned for $month · waiting for the payment';
  }

  @override
  String get debt_field_account => 'Held at';

  @override
  String get debt_field_accountHint =>
      'Only for a debt on a credit card. Leave a loan or mortgage empty.';

  @override
  String get debt_field_apr => 'Annual rate';

  @override
  String get debt_field_aprAlreadySolved =>
      'This rate is estimated from your other figures. Untick to enter your own.';

  @override
  String get debt_field_aprHint =>
      'As printed on the statement, like 22.9. Zero is a valid promotional rate.';

  @override
  String get debt_field_aprSolved => 'Estimate the rate';

  @override
  String get debt_field_aprSolvedHint =>
      'Let Nightjar Budget estimate the rate from your other figures. Your own figure is removed.';

  @override
  String get debt_field_balance => 'Balance now';

  @override
  String get debt_field_balanceDate => 'The date that balance was true';

  @override
  String get debt_field_balanceDateHint =>
      'From the statement. The balance and its date go together.';

  @override
  String debt_field_balanceHint(String currency) {
    return 'In $currency, digits and a dot — like 6180.00.';
  }

  @override
  String get debt_field_bill => 'The bill that pays its minimum';

  @override
  String get debt_field_billHint =>
      'Pick the bill so the minimum is counted once. Never guessed from a name or amount.';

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
      'Paid on top of the minimum each month, outside the plan\'s extra. Empty for none.';

  @override
  String get debt_field_fees => 'Fees, each payment';

  @override
  String get debt_field_insurance => 'Mortgage insurance, each payment';

  @override
  String get debt_field_minimum => 'Minimum payment';

  @override
  String get debt_field_minimumHint =>
      'What the lender asks each month. The plan treats it as a floor.';

  @override
  String get debt_field_name => 'What you call it';

  @override
  String get debt_field_nameHint => 'Whatever you would say out loud — “Visa”, “Car loan”.';

  @override
  String get debt_field_noAccount => 'Not tracked here';

  @override
  String get debt_field_noBill => 'No bill covers it';

  @override
  String get debt_field_noRollOver => 'Don\'t roll money onto this debt';

  @override
  String get debt_field_noRollOverHint =>
      'It pays its own amount; freed money and your extra go to the next debt.';

  @override
  String get debt_field_originalBalance => 'What it started at';

  @override
  String get debt_field_originalBalanceHint =>
      'Optional; only used to show progress. Blank shows no progress figure.';

  @override
  String get debt_field_originalTerm => 'Original term, in months';

  @override
  String get debt_field_originalTermHint =>
      'From the loan papers: 360 for 30 years. Only used to check the minimum.';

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
      'Cards and credit lines can grow again. Every other type is a loan you pay down.';

  @override
  String get debt_follow_action => 'Follow the linked card';

  @override
  String get debt_follow_archives =>
      'This debt is archived with its history, so the card counts once.';

  @override
  String get debt_follow_card => 'Card';

  @override
  String get debt_follow_confirm => 'Follow this card';

  @override
  String debt_follow_differenceBank(String card, String debt) {
    return 'The plan will use the bank\'s $card instead of $debt.';
  }

  @override
  String debt_follow_differenceHand(String card, String debt) {
    return 'The plan will use the card\'s $card instead of $debt.';
  }

  @override
  String get debt_follow_done =>
      'The plan now follows the card. The old debt is archived with its history.';

  @override
  String get debt_follow_keeps =>
      'Its name, rate and minimum stay. Payments into the card count from now on.';

  @override
  String get debt_follow_notCarried => 'Not carried over:';

  @override
  String get debt_follow_notCarriedExtra =>
      'The unpaid rest of a planned extra you\'ve paid part of';

  @override
  String get debt_follow_notCarriedSplit =>
      'Your bill\'s split, if it has one. You\'ll confirm it again.';

  @override
  String get debt_follow_notCarriedTerms => 'Changes of terms you set for later months';

  @override
  String debt_follow_offerBank(String card) {
    return '$card is linked to your bank. The plan can use its balance.';
  }

  @override
  String debt_follow_offerHand(String card) {
    return '$card is in your accounts. The plan can use its balance.';
  }

  @override
  String get debt_follow_open => 'Open it';

  @override
  String get debt_follow_replacedBy => 'The card\'s own debt took this one over.';

  @override
  String get debt_follow_replaces =>
      'This took over from a debt kept by hand, archived with its history.';

  @override
  String debt_follow_title(String card) {
    return 'Follow $card?';
  }

  @override
  String debt_footer(String minimums) {
    return 'Minimums, each counted once in Budget: $minimums';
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
      'When each kind of debt is gone, soonest first. Grouping changes no payment.';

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
      'Interest: balance × annual rate ÷ 12, until a statement says otherwise.';

  @override
  String debt_history_counts(String logged, String corrections) {
    return '$logged you logged · $corrections from a statement';
  }

  @override
  String get debt_history_date => 'Date';

  @override
  String get debt_history_empty =>
      'Nothing recorded yet. The balance is the figure you confirmed, carried forward.';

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
  String get debt_history_help =>
      'Interest is the balance times the annual rate, divided by twelve, until a statement says otherwise. Then the statement wins and the gap is recorded as a correction. It is a simplification you can check with a calculator, not what your lender will charge to the penny.';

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
  String get debt_history_noHistory => 'The progress line appears once the plan has history.';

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
  String get debt_interest_baseline => 'Minimums only';

  @override
  String get debt_interest_heading => 'Interest';

  @override
  String get debt_interest_plan => 'Your plan';

  @override
  String get debt_interest_saved => 'You save';

  @override
  String get debt_lede => 'Every debt, the order to clear them, and when you\'ll be free.';

  @override
  String get debt_mixedCurrency =>
      'Debts in several currencies are worked out per currency, never converted.';

  @override
  String get debt_more => 'More';

  @override
  String get debt_more_heading => 'More about this plan';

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
    return 'What $name owed on an earlier date. It extends the history, not today\'s balance.';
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
  String debt_order(String strategy) {
    return '$strategy order.';
  }

  @override
  String get debt_order_heading => 'Your debts, in order';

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
    return 'Formula: $formula for $original, $term months at $rate%. Plan uses your $minimum.';
  }

  @override
  String get debt_ownDatesNoteNothingPaid =>
      'Nothing goes towards these debts, so dates use each one\'s own payment. Add an extra.';

  @override
  String get debt_ownDatesNoteNothingPaidReadOnly =>
      'Nothing goes towards these debts, so dates use each one\'s own payment.';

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
    return '$amount, all that\'s left to clear it';
  }

  @override
  String debt_paying_minimumOnly(String amount) {
    return '$amount a month';
  }

  @override
  String debt_paying_minimumPlusExtra(String minimum, String extra) {
    return '$minimum + $extra extra a month';
  }

  @override
  String debt_paying_minimumUntil(String amount) {
    return '$amount a month until the one above is gone';
  }

  @override
  String debt_paying_none(String amount) {
    return '$amount a month';
  }

  @override
  String get debt_payment_amount => 'Amount paid';

  @override
  String get debt_payment_amountHint => 'Digits and a dot, like 445.00.';

  @override
  String get debt_payment_anotherPayment => 'This is another payment';

  @override
  String get debt_payment_anotherPaymentRequired =>
      'Tick this to record a second payment this month.';

  @override
  String debt_payment_billAnswered(String date) {
    return 'This also marks its bill paid for $date.';
  }

  @override
  String get debt_payment_billDate => 'Which bill date did this pay?';

  @override
  String get debt_payment_billDateNone => 'None of them';

  @override
  String debt_payment_carriesMonthInterest(String month, String interest) {
    return 'Includes $month\'s interest of $interest, charged on the month\'s first payment.';
  }

  @override
  String debt_payment_countsToward(String month) {
    return 'Counts toward $month\'s planned extra';
  }

  @override
  String debt_payment_countsTowardHint(String remaining, String amount) {
    return '$remaining of the $amount planned is unpaid. Counting this keeps it from counting twice.';
  }

  @override
  String get debt_payment_extraPart => 'How much of this payment counts toward it';

  @override
  String get debt_payment_extraPartHint =>
      'Prefilled with what\'s left of the planned extra. Lower it if only part is planned money.';

  @override
  String debt_payment_isThatPayment(String date) {
    return 'Is this the $date payment?';
  }

  @override
  String get debt_payment_isThatPaymentNo => 'No, it\'s extra';

  @override
  String get debt_payment_isThatPaymentYes => 'Yes';

  @override
  String get debt_payment_lede =>
      'Prefilled with what your plan puts here. Change it if you paid something else.';

  @override
  String debt_payment_monthInterestAlreadyCharged(String month) {
    return 'No interest: $month\'s was charged on an earlier payment.';
  }

  @override
  String get debt_payment_noAccount => 'Not tracked here';

  @override
  String get debt_payment_note => 'Note';

  @override
  String debt_payment_paidByItsBill(String amount, String date) {
    return 'This debt\'s bill already recorded $amount when it was paid on $date.';
  }

  @override
  String debt_payment_paidByItsBillFor(String amount, String due, String date) {
    return 'This debt\'s bill already recorded $amount for the $due payment, paid on $date.';
  }

  @override
  String get debt_payment_paidByItsBillOnlyIf =>
      'Tick “This is another payment” only if you really made a second payment.';

  @override
  String get debt_payment_paidDate => 'Date paid';

  @override
  String get debt_payment_paidFrom => 'Paid from';

  @override
  String get debt_payment_paidFromHint =>
      'Only notes where the money left. Nothing new is recorded in that account.';

  @override
  String debt_payment_preview(String interest, String principal, String balance) {
    return '$interest interest · $principal principal · balance after $balance';
  }

  @override
  String get debt_payment_previewUnavailable =>
      'Couldn\'t work out the split. You can still record the payment.';

  @override
  String get debt_payment_record => 'Record it';

  @override
  String debt_payment_recorded(String interest, String principal, String balance) {
    return 'Payment recorded: $interest interest · $principal principal. Balance now $balance.';
  }

  @override
  String get debt_payment_splitNote =>
      'Interest and principal are worked out using the rate in force that day.';

  @override
  String debt_payment_takeFrom(String account) {
    return 'Take it out of $account';
  }

  @override
  String debt_payment_takeFromHint(String account) {
    return 'Records this payment leaving $account. Untick it if your bank already shows it.';
  }

  @override
  String debt_payment_takenFrom(String account) {
    return 'Taken out of $account';
  }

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
  String get debt_payment_whichBillDate => 'Which bill date is this for?';

  @override
  String get debt_plan_belowMinimums => 'Below the minimums. This plan doesn\'t clear your debts.';

  @override
  String get debt_plan_changePlan => 'Change the plan';

  @override
  String debt_plan_debtFree(String month) {
    return 'Debt-free by $month.';
  }

  @override
  String get debt_plan_eachMonth => 'Each month';

  @override
  String get debt_plan_help =>
      'Interest saved compares your plan with paying each debt only its own minimum. It is an estimate, not your lender\'s figure: interest is worked out as balance × rate ÷ 12, charged monthly, and a lender may round or charge differently.';

  @override
  String get debt_plan_interestSaved => 'Interest saved';

  @override
  String get debt_plan_minimums => 'Minimums';

  @override
  String get debt_plan_onThisPlan => 'On this plan';

  @override
  String debt_plan_otherCurrencyMany(String count) {
    return 'And debts in $count other currencies, planned on their own.';
  }

  @override
  String get debt_plan_otherCurrencyOne => 'And debts in 1 other currency, planned on their own.';

  @override
  String debt_plan_soonerMany(String count) {
    return 'That\'s $count months sooner than minimums only.';
  }

  @override
  String get debt_plan_soonerOne => 'That\'s 1 month sooner than minimums only.';

  @override
  String debt_plan_toGoMany(String owed, String count) {
    return '$owed to go across $count debts.';
  }

  @override
  String debt_plan_toGoOne(String owed) {
    return '$owed to go on 1 debt.';
  }

  @override
  String get debt_plan_yourExtra => 'Your extra';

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
  String get debt_rateReleased => 'Terms saved. The rate is now estimated from your other figures.';

  @override
  String get debt_rationale_AVALANCHE =>
      'Highest rate first, so the money goes where it is costing you most.';

  @override
  String get debt_rationale_SNOWBALL =>
      'Smallest balance first: the first debt clears soonest, which helps motivation.';

  @override
  String get debt_reason_neverClears => 'the payment is below the interest, so the balance grows';

  @override
  String get debt_reason_unknown => 'there is no projection for it';

  @override
  String debt_returned(String month, String amount) {
    return 'From $month, $amount a month is no longer needed and stays in What\'s left.';
  }

  @override
  String debt_rollOver_once(String amount, String after) {
    return '$amount once $after is gone';
  }

  @override
  String get debt_rollOver_skips =>
      'Nothing rolls onto this debt: freed money and your extra go to the next one.';

  @override
  String debt_rung(String rung) {
    return 'Rung $rung';
  }

  @override
  String debt_rung_line(String progress, String clears) {
    return '$progress · $clears';
  }

  @override
  String debt_rung_meta(String rate, String paying) {
    return '$rate · $paying';
  }

  @override
  String debt_rungNamed(String rung, String name) {
    return '$rung $name';
  }

  @override
  String get debt_saved_balanceChart => 'Still owed';

  @override
  String debt_saved_baseline(String interest, String month) {
    return 'Minimums only, nothing rolling over: $interest interest, gone by $month.';
  }

  @override
  String get debt_saved_estimate => 'Estimate: interest is balance × rate ÷ 12, charged monthly.';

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
    return 'Saves $saved vs each at its own minimum ($count debts with no rate excluded).';
  }

  @override
  String debt_saved_groupLineExcludesOne(String saved) {
    return 'Saves $saved vs each at its own minimum (1 debt with no rate excluded).';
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
      'No saving to show: at its own minimum, a debt never clears.';

  @override
  String get debt_saved_reason_never_clears =>
      'No saving to show: this plan doesn\'t clear every debt.';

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
  String get debt_schedule_noteOwn => 'By year, at what this debt pays on its own. An estimate.';

  @override
  String get debt_schedule_notePlan => 'Month by month in your plan, by year. An estimate.';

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
  String get debt_source_SOLVED => 'Estimated';

  @override
  String get debt_source_unknown => 'Source not known';

  @override
  String debt_split_ask(String bill, String unexplained, String minimum) {
    return 'Your $bill bill is $unexplained more than the $minimum minimum. What is the rest?';
  }

  @override
  String get debt_split_askNote =>
      'Until you say, only the minimum counts toward the loan; the rest is extra.';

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
    return 'Escrow, insurance and fees exceed the $bill bill, so none counts toward the loan.';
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
  String get debt_strategy_AVALANCHE => 'Highest rate first';

  @override
  String get debt_strategy_CUSTOM => 'My order';

  @override
  String get debt_strategy_SNOWBALL => 'Smallest first';

  @override
  String get debt_strategy_unknown => 'Your plan';

  @override
  String get debt_strategyHeading => 'Order of attack';

  @override
  String debt_strategyIs(String name) {
    return 'Your plan uses $name.';
  }

  @override
  String get debt_strategySaved => 'Order of attack saved.';

  @override
  String debt_tableCaption(String strategy) {
    return 'Your debts in $strategy order, with what each pays and when it clears.';
  }

  @override
  String get debt_tableCaptionCustom =>
      'Your debts in your own order, with what each pays and when it clears.';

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
  String get debt_terms_balanceNeverSolved => 'The balance only changes when you confirm it.';

  @override
  String debt_terms_count(String entered, String solved) {
    return '$entered entered · $solved estimated.';
  }

  @override
  String get debt_terms_heading => 'Loan terms';

  @override
  String get debt_terms_help =>
      'Nightjar Budget works out the fourth of rate, payment and horizon from the other three. Anything marked Estimated is that arithmetic, not a figure you entered. The balance is never worked out this way: it is the one number you read off a statement.';

  @override
  String get debt_terms_promise =>
      'Enter any three of rate, payment and horizon; the fourth is estimated.';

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
  String get debt_useAvalanche => 'Use highest rate first';

  @override
  String debt_whatIf_months(String step, String month, String months) {
    return 'An extra $step a month: debt-free $month, $months months sooner.';
  }

  @override
  String debt_whatIf_noChange(String step, String month) {
    return 'An extra $step a month doesn\'t move $month.';
  }

  @override
  String debt_whatIf_oneMonth(String step, String month) {
    return 'An extra $step a month: debt-free $month, a month sooner.';
  }

  @override
  String debt_yourOrder(String month, String amount) {
    return 'My order: debt-free $month, with $amount of interest along the way.';
  }

  @override
  String debt_yourOrder_noDate(String reason) {
    return 'My order has no debt-free date, because $reason.';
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
  String get devices_confirmMessage => 'This is the browser you\'re using. You\'ll be signed out.';

  @override
  String get devices_confirmMessagePhone =>
      'This is this phone. You\'ll be signed out and its Nightjar Budget data erased.';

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
      'Where everyone else is signed in. Signing one out ends it; they can sign in again.';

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
      'Browsers and phones where you\'re signed in. Signing one out ends it at once.';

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
  String get envelopes_addTitle => 'Add an envelope';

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
      'Takes no new entries and leaves this month\'s list. Entries are kept. Restorable.';

  @override
  String get envelopes_archived => 'Envelope archived.';

  @override
  String get envelopes_archivedHeading => 'Archived envelopes';

  @override
  String get envelopes_archivedNote => 'No new entries; what you logged is kept.';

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
    return 'The amount goes back to $name. A transaction it came from stays.';
  }

  @override
  String envelopes_deleteHeading(String name) {
    return 'Delete $name?';
  }

  @override
  String envelopes_deleteMessage(String count) {
    return 'Its $count entries go too. Transactions stay. This can\'t be undone.';
  }

  @override
  String envelopes_deleteRecordedEntryMessage(String name, String account) {
    return 'The amount goes back to $name; the transaction it recorded in $account is deleted.';
  }

  @override
  String get envelopes_deleted => 'Envelope deleted.';

  @override
  String get envelopes_editEntryTitle => 'Edit this entry';

  @override
  String get envelopes_editTitle => 'Edit envelope';

  @override
  String get envelopes_entryDeleted => 'Entry removed.';

  @override
  String get envelopes_entryUpdated => 'Entry saved.';

  @override
  String envelopes_hideArchived(String count) {
    return 'Hide $count archived';
  }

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
  String get envelopes_month => 'Month';

  @override
  String get envelopes_monthFixedHint =>
      'An envelope stays in its month. Make a new one for another month.';

  @override
  String get envelopes_name => 'Name';

  @override
  String get envelopes_nameHint =>
      'Keep them narrow: “Groceries” and “Eating out” are two envelopes.';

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
  String envelopes_paidFromFixed(String account) {
    return 'Paid from $account. To change that, delete this entry and log it again.';
  }

  @override
  String get envelopes_paidWith => 'Paid with';

  @override
  String get envelopes_paidWithHint =>
      'Records the spending in that account too. Choose Not from an account for cash.';

  @override
  String get envelopes_payee => 'Who it was with';

  @override
  String get envelopes_previousMonth => 'Previous month';

  @override
  String get envelopes_repeated => 'It repeats every month now.';

  @override
  String get envelopes_repeats => 'Repeats every month';

  @override
  String get envelopes_repeatsHint =>
      'Each month gets a copy with the same name, category and amount.';

  @override
  String envelopes_repeatsUntil(String month) {
    return 'Repeats until $month';
  }

  @override
  String envelopes_showArchived(String count) {
    return 'Show $count archived';
  }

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
      'Earlier months keep it. Later copies are removed unless they have spending.';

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
  String get envelopes_unarchive => 'Restore';

  @override
  String get envelopes_unarchived => 'Envelope restored.';

  @override
  String get envelopes_updated => 'Envelope saved.';

  @override
  String get error_account_archived =>
      'That account is archived. Restore it to record anything new.';

  @override
  String get error_account_currency_immutable =>
      'Currency can\'t change once an account has transactions.';

  @override
  String get error_account_has_cash_back =>
      'This card has cash back recorded, so it stays a card. Undo its cash back first.';

  @override
  String get error_account_not_empty =>
      'This account has transactions, so it can\'t be deleted. Archive it instead.';

  @override
  String get error_account_saves_for_a_bill =>
      'A bill saves up in this account. Switch that off first.';

  @override
  String get error_asset_already_sold => 'This is already sold. Undo the sale first.';

  @override
  String get error_asset_debt_taken =>
      'That debt already secures another asset. A debt can secure one asset.';

  @override
  String get error_asset_limit_reached =>
      'This household has as many assets, or this asset as many values, as one household can hold. Delete one first.';

  @override
  String get error_asset_not_sold => 'This isn\'t sold, so there\'s no sale to undo.';

  @override
  String get error_asset_purchase_settled =>
      'The payment is matched to your bank, so it can\'t be undone here.';

  @override
  String get error_asset_sale_settled =>
      'The deposit is matched to your bank, so it can\'t be undone here.';

  @override
  String get error_asset_value_entries_not_for_metals =>
      'Metals have no typed values. Open the holding to sell it or add more.';

  @override
  String get error_asset_value_estimated =>
      'This is an estimate from the house price index. Stop following the index first.';

  @override
  String get error_asset_value_last =>
      'An asset keeps at least one value, so this one can\'t be deleted.';

  @override
  String get error_authentication_failed => 'The email address or password is not right.';

  @override
  String get error_balance_already_matches => 'The balance already matches. Nothing was changed.';

  @override
  String get error_balance_correction_fixed =>
      'A balance correction can\'t be changed. Delete it and correct again.';

  @override
  String get error_balance_out_of_range => 'That balance is too large to record.';

  @override
  String get error_bank_connections_no_key =>
      'Bank connections need the server’s key first. The server’s log says why it has none.';

  @override
  String get error_bank_connections_off => 'Bank connections are turned off on this server.';

  @override
  String get error_bill_fund_moved => 'Undo the move from savings first.';

  @override
  String get error_bill_inactive =>
      'This bill is retired. Restore it to record anything new; what\'s recorded is kept.';

  @override
  String get error_bill_name_taken => 'You already have a bill with that name.';

  @override
  String get error_bill_not_saving_up => 'This bill isn\'t saving up.';

  @override
  String get error_bill_paid_from_savings => 'It was paid from savings, so nothing needs moving.';

  @override
  String get error_bill_paid_needs_transaction =>
      'Marking a bill paid needs a payment. Pick an account or a transaction.';

  @override
  String get error_bill_payment_linked =>
      'Linked to a transaction that isn\'t only this bill\'s. Mark the bill due, then record again.';

  @override
  String get error_bill_payment_transaction_linked =>
      'This payment is matched to your bank, so it can\'t be undone here.';

  @override
  String get error_calendar_feeds_off => 'Calendar links aren’t turned on for this server.';

  @override
  String get error_card_has_debt =>
      'A debt in your plan already tracks this card. Remove it first to avoid double counting.';

  @override
  String get error_card_in_debt_plan => 'This card is already in your debt plan.';

  @override
  String get error_card_item_paid =>
      'A payment has already paid this. Undo the payment on the card\'s page first.';

  @override
  String get error_card_payment_allocated =>
      'This payment has paid items on a card. Undo it on the card\'s page instead.';

  @override
  String get error_card_payment_allocated_paid_since =>
      'Undo the later card payment first, then split this one.';

  @override
  String get error_card_payment_has_effects =>
      'This card payment already updated your plan or a bill. Undo it on the card\'s page first.';

  @override
  String get error_cash_back_transaction_linked =>
      'This cash back is matched to your bank, so it can\'t be undone here.';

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
      'Something changed, so nothing was recorded. Review the week and finish again.';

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
  String get error_debt_already_paid_this_month =>
      'This debt\'s bill already recorded the payment for that date.';

  @override
  String get error_debt_archived => 'This debt is archived. Put it back first.';

  @override
  String get error_debt_balance_from_account =>
      'A card\'s balance comes from its transactions. Pay or log interest on the card\'s page.';

  @override
  String get error_debt_follows_card =>
      'This debt and the card debt that took it over can\'t both be in the plan.';

  @override
  String get error_debt_paid_off => 'This debt is paid off, so its terms can\'t be changed.';

  @override
  String get error_debt_payment_from_card =>
      'A card payment logged this. Undo the card payment on the card\'s page.';

  @override
  String get error_debt_payment_transaction_linked =>
      'This payment\'s transaction is matched to your bank, so it can\'t change here.';

  @override
  String get error_deposit_not_replaceable =>
      'That deposit can\'t be replaced. Delete it in Transactions first.';

  @override
  String get error_envelope_entry_transaction_linked =>
      'This entry is matched to your bank, so it can\'t be removed here.';

  @override
  String get error_envelope_limit_reached =>
      'As many envelopes repeat every month as a household can hold. Stop one repeating first.';

  @override
  String error_envelope_missing_in_month(String envelope, String month) {
    return '$envelope has no envelope in $month. Take this out of it first, or add one.';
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
  String get error_goal_contribution_transaction_linked =>
      'This withdrawal\'s transaction is matched to your bank, so it can\'t be removed here.';

  @override
  String get error_goal_currency_mismatch =>
      'That account is in a different currency from this goal, so it cannot hold it.';

  @override
  String get error_goal_limit_reached =>
      'This household has reached its limit of goals or goal records. Archive or delete one.';

  @override
  String get error_goal_name_taken =>
      'You already have a goal with this name. Choose a different one.';

  @override
  String get error_goal_plan_period_past =>
      'Plans change from this month on. To fix a past month, edit what was set aside then.';

  @override
  String get error_goal_plan_period_too_far =>
      'The plan can only change up to two years ahead. Choose an earlier month.';

  @override
  String get error_house_price_index_no_data =>
      'The index has no figures for this area that far back. Try the state, or a later value.';

  @override
  String get error_house_price_index_not_newest =>
      'A newer value is already recorded. Start from that one, or delete it first.';

  @override
  String get error_house_price_index_off =>
      'The house price index is switched off on this server. Ask your administrator.';

  @override
  String get error_idempotency_body_too_large =>
      'That is too large to send safely. Nothing has been saved.';

  @override
  String get error_idempotency_key_invalid =>
      'This could not be sent safely. Reload the page and try again.';

  @override
  String get error_idempotency_key_reused =>
      'That was already sent with different details. Nothing has been changed — start again.';

  @override
  String get error_import_content_encoding_refused =>
      'That upload was compressed on the way, which Nightjar Budget doesn\'t accept. Reload the page and try again.';

  @override
  String get error_import_currency_mismatch =>
      'That statement is in a different currency from the account you chose.';

  @override
  String get error_import_encoding_unsupported =>
      'Nightjar Budget can\'t read that character set. Choose another one.';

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
      'That file contains a document type declaration. Bank statements don\'t need one, and Nightjar Budget doesn\'t read them.';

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
      'That file doesn\'t contain a statement Nightjar Budget can read.';

  @override
  String get error_import_file_malformed_too_deep =>
      'That file is nested more deeply than any bank statement.';

  @override
  String get error_import_file_malformed_too_many_columns =>
      'That file has more columns than any statement Nightjar Budget reads.';

  @override
  String get error_import_file_malformed_too_many_elements =>
      'That file has more parts than any statement Nightjar Budget reads.';

  @override
  String get error_import_file_malformed_unclosed_quote =>
      'That file has a quote that\'s never closed, so its columns can\'t be read.';

  @override
  String get error_import_file_too_complex =>
      'That file took too long to read. Export a shorter date range and try again.';

  @override
  String get error_import_file_too_large =>
      'That file is larger than Nightjar Budget reads at once (5 MB). Export a shorter date range and import it in parts. If the file is smaller than that, the server in front of Nightjar Budget has a lower limit; ask whoever runs it.';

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
      'That file has more than 10,000 transactions, the most Nightjar Budget reads at once. Export a shorter date range and import it in parts.';

  @override
  String get error_income_deposit_linked =>
      'This deposit is matched to your bank or linked elsewhere, so it can\'t change here.';

  @override
  String get error_income_name_taken => 'You already have an income source with that name.';

  @override
  String get error_income_pay_kind_required =>
      'That pay is hourly, so a single amount can\'t replace it. Nothing was saved.';

  @override
  String get error_income_receipt_outside_dates =>
      'A received paycheck falls outside those dates. Undo it first.';

  @override
  String get error_internal_error => 'Something went wrong on our side. Try again in a moment.';

  @override
  String get error_investment_bank_valued =>
      'Your bank sets this investment’s value while it’s linked.';

  @override
  String error_investment_move_already_filed(String date) {
    return 'Your bank\'s row from $date is already filed here.';
  }

  @override
  String get error_investment_move_settled =>
      'This is matched to your bank, so undo isn\'t possible here. Delete it in Transactions.';

  @override
  String get error_investment_position_exists => 'This investment already holds that.';

  @override
  String error_investment_quantity_negative(String date) {
    return 'You’d hold less than zero on $date. Check the dates and amounts.';
  }

  @override
  String error_investment_quantity_negative_short(String short, String date) {
    return 'You’d be $short short on $date. Check the dates and amounts.';
  }

  @override
  String get error_investment_value_too_large =>
      'That would make this investment worth more than a trillion.';

  @override
  String get error_invitation_refused =>
      'An invitation could not be created for that email address.';

  @override
  String get error_invitation_requires_sign_out =>
      'You are signed in. Sign out before accepting an invitation.';

  @override
  String get error_invitation_unusable =>
      'This invitation can\'t be used: expired, used, or cancelled. Ask for a new one.';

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
  String error_metal_quantity_negative_short(String short, String date) {
    return 'You\'d be $short short on $date. Check the dates and weights.';
  }

  @override
  String get error_network =>
      'Nightjar Budget couldn\'t be reached. Check the server and your connection, then retry.';

  @override
  String get error_not_a_member => 'You are not a member of this household.';

  @override
  String get error_not_authenticated => 'You are not signed in. Sign in and try again.';

  @override
  String get error_not_found => 'That could not be found. It may have been removed.';

  @override
  String get error_not_instance_admin => 'Only the instance administrator can do that.';

  @override
  String get error_notification_destination_invalid =>
      'That address isn’t accepted. Check it, or ask your administrator to allow it.';

  @override
  String get error_notification_destination_missing => 'Save where to send notifications first.';

  @override
  String get error_notification_token_host_changed =>
      'A saved token is kept only for the same server. Type it again.';

  @override
  String get error_notifications_no_key => 'Notifications need the server\'s key first.';

  @override
  String get error_notifications_off => 'Notifications are turned off on this server.';

  @override
  String get error_one_time_already_settled =>
      'This one-time item is already received or paid. Undo that first.';

  @override
  String get error_own_role_unchangeable => 'Nobody can change their own role. Ask another owner.';

  @override
  String get error_owner_only => 'Only an owner of the household can do that.';

  @override
  String get error_password_login_locked =>
      'Can\'t turn off password sign-in until an owner signs in through your provider.';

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
  String get error_paycheck_needs_deposit =>
      'Marking a paycheck received needs a deposit. Pick an account or a deposit.';

  @override
  String get error_payee_rule_limit_reached =>
      'This household has reached its payee rule limit. Remove one on Categories first.';

  @override
  String get error_plan_link_not_applicable => 'This transaction can\'t be linked to that.';

  @override
  String get error_plan_link_not_applicable_FOREIGN_CURRENCY =>
      'This transaction is in a different currency from your household\'s, so it can\'t be linked.';

  @override
  String get error_plan_link_not_applicable_TRANSFER =>
      'A transfer between your own accounts isn\'t a bill or a paycheck.';

  @override
  String get error_plan_link_not_applicable_WRONG_DIRECTION =>
      'Money out pays a bill and money in is a paycheck. This one goes the other way.';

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
      'Payments count toward this planned extra, so it can\'t move month or debt.';

  @override
  String get error_planned_extra_limit_reached =>
      'You have the most planned extras Nightjar Budget keeps (600). Delete old ones to add more.';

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
  String get error_rule_limit_reached =>
      'This household has as many rules as it can hold. Delete one first.';

  @override
  String get error_save_up_limit => 'No more bills can save up.';

  @override
  String get error_save_up_pays_a_debt => 'A bill that saves up can\'t pay off a debt.';

  @override
  String get error_save_up_schedule =>
      'This bill saves up. Switch that off to change how often it\'s due.';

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
      'You have 10 scenarios, the most Nightjar Budget keeps. Delete one first.';

  @override
  String get error_scenario_name_taken => 'You already have a scenario with that name.';

  @override
  String get error_security_prices_no_key =>
      'Investment prices need an API key on the server first.';

  @override
  String get error_setup_already_complete =>
      'This instance has already been set up. Sign in instead.';

  @override
  String get error_split_sum_mismatch =>
      'The lines don\'t add up to the amount. Check Left to split.';

  @override
  String get error_stale_version =>
      'Somebody else changed this while you were editing it. Nothing has been saved.';

  @override
  String get error_statement_name_limit_reached =>
      'This household has as many statement names as it can hold.';

  @override
  String get error_tag_limit_reached =>
      'That\'s too many tags: 10 on a transaction, 200 in a household.';

  @override
  String get error_tag_merge_self => 'A tag can\'t be merged into itself.';

  @override
  String get error_tag_name_taken => 'Another tag already has that name.';

  @override
  String get error_terms_first_row_required =>
      'The first terms have always applied, so they stay. Remove a later change instead.';

  @override
  String get error_transaction_already_planned =>
      'Something in your plan already counts this transaction. Unlink it first.';

  @override
  String get error_transaction_already_planned_check_in =>
      'Another answer this week already uses that transaction.';

  @override
  String get error_transaction_counts_toward_a_planned_extra =>
      'This counts toward a planned extra, so it stays in its month. Change its date on the debt.';

  @override
  String get error_transaction_pays_a_debt =>
      'This paid toward a debt. Remove that payment first to change the amount or month.';

  @override
  String get error_transaction_recorded_by_bill =>
      'A bill payment recorded this, so it can\'t also go in an envelope.';

  @override
  String get error_transaction_recorded_by_bill_bill_fund_move =>
      'This moved a bill\'s savings back. Undo the bill\'s payment instead.';

  @override
  String get error_transaction_recorded_by_debt_payment =>
      'A debt payment recorded this transaction, so it can\'t be linked to anything else.';

  @override
  String get error_transaction_recorded_by_goal =>
      'A goal recorded this transaction, so it can\'t be linked to anything else.';

  @override
  String get error_transaction_recorded_by_income =>
      'A paycheck recorded this deposit, so it can\'t be linked to anything else.';

  @override
  String get error_transaction_split =>
      'This transaction is split. Change its lines from Edit, or undo the split.';

  @override
  String get error_transaction_split_cash_back => 'Cash back can\'t be split.';

  @override
  String get error_transaction_split_envelope =>
      'A transaction in an envelope can\'t be split. Take it out first.';

  @override
  String get error_transfer_leg_in_envelope =>
      'One row is in an envelope. A transfer isn\'t spending; take it out first.';

  @override
  String get error_transfer_leg_not_separate =>
      'This is half of a transfer; the halves change together. Edit the transfer itself.';

  @override
  String get error_transfer_leg_pays_bill =>
      'One row pays a bill. A transfer isn\'t a bill payment, so a row can\'t be both.';

  @override
  String get error_transfer_pair_mismatch => 'Those two rows can\'t be one transfer.';

  @override
  String get error_transfer_pair_mismatch_amounts_differ =>
      'The amounts differ. In one currency, what left must equal what arrived.';

  @override
  String get error_transfer_pair_mismatch_same_account =>
      'Both rows are in the same account. A transfer moves money between two different accounts.';

  @override
  String get error_transfer_pair_mismatch_same_sign =>
      'Both rows went the same way. A transfer needs one out and one in.';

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
      'This goal isn\'t kept in an account. Choose one on the goal first.';

  @override
  String get error_validation_failed_items_exceed_amount =>
      'The ticked items come to more than the amount.';

  @override
  String get error_validation_failed_limit_on_card =>
      'This debt is a card\'s. Set its limit on the card.';

  @override
  String get error_validation_failed_link_amount => 'Link a row of exactly that amount.';

  @override
  String get error_validation_failed_link_is_spending =>
      'That\'s spending, not money saved. Pick a transfer into savings.';

  @override
  String get error_validation_failed_more_than_unclaimed =>
      'That\'s more than the account has free.';

  @override
  String get error_validation_failed_needs_paid_from =>
      'Choose the account it was paid from first.';

  @override
  String get error_validation_failed_no_account =>
      'This income has no account to add the deposit to. Untick the box, or set an account first.';

  @override
  String get error_validation_failed_not_a_card =>
      'That account isn\'t a credit card. Only cards can be paid this way.';

  @override
  String get error_validation_failed_not_a_card_item => 'That isn\'t spending on this card.';

  @override
  String get error_validation_failed_not_a_withdrawal =>
      'Into an account is only for money taken out of a goal.';

  @override
  String get error_validation_failed_not_revolving =>
      'Only a card or a line of credit has a credit limit.';

  @override
  String get error_validation_failed_not_the_move =>
      'Pick the bank\'s transfer of that amount from savings.';

  @override
  String get error_validation_failed_one_or_the_other =>
      'Add the deposit or link a transaction, not both.';

  @override
  String get error_validation_failed_only_a_card_holds_a_debt =>
      'Only a credit card can hold a debt. Leave a loan or mortgage empty.';

  @override
  String get error_validation_failed_paid_from_the_card =>
      'A bill can\'t be paid from the card it pays. Choose another account.';

  @override
  String get error_validation_failed_pay_the_card =>
      'This bill pays a credit card. Use Pay a card on the Transactions page.';

  @override
  String get error_validation_failed_plan_row_direction =>
      'This pays a bill, a debt or a paycheck, so it stays money out or in. Undo it there first.';

  @override
  String get error_validation_failed_same_account => 'A card can\'t be paid from itself.';

  @override
  String get error_validation_failed_save_up_account =>
      'Pick an open account in your currency, not a card.';

  @override
  String get error_validation_failed_save_up_schedule =>
      'Only bills due every 2 months or more can save up.';

  @override
  String get error_validation_failed_save_up_unavailable =>
      'This server can\'t save up for bills yet.';

  @override
  String get error_validation_failed_set_aside_month => 'Pick a date this month.';

  @override
  String get error_validation_failed_source_is_card =>
      'A card can\'t be paid from a card. Choose a bank or cash account.';

  @override
  String get error_validation_failed_split =>
      'A split transaction has no category of its own. Choose one or the other.';

  @override
  String get error_validation_failed_thresholds_out_of_order =>
      'Each level must be higher than the one before it.';

  @override
  String get error_validation_failed_withdrawal =>
      'Money taken out of a goal isn\'t recorded from an account.';

  @override
  String get error_vin_lookup_off => 'VIN lookup is off on this server.';

  @override
  String get error_vin_lookup_unavailable =>
      'The VIN lookup didn’t answer. Try again, or fill in the details yourself.';

  @override
  String get error_vin_not_decoded =>
      'Nothing is known about that VIN. Check it, or fill in the details yourself.';

  @override
  String get goals_add => 'Add a goal';

  @override
  String get goals_archive_action => 'Archive';

  @override
  String get goals_archive_body =>
      'History stays; it leaves this month\'s plan, so what\'s left to spend goes up.';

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
      'Archived goals keep their history but no longer come off what\'s left to spend.';

  @override
  String get goals_archived_heading => 'Finished goals';

  @override
  String get goals_archived_hide => 'Hide finished goals';

  @override
  String goals_archived_show(String count) {
    return 'Show $count finished goals';
  }

  @override
  String get goals_archived_showOne => 'Show 1 finished goal';

  @override
  String get goals_archivedTag => 'Archived';

  @override
  String get goals_back => '← All goals';

  @override
  String get goals_backToAll => 'Back to all goals';

  @override
  String goals_card_about(String amount, String month) {
    return 'At $amount a month, about $month.';
  }

  @override
  String get goals_card_madeIt => 'You made it.';

  @override
  String goals_card_metaKept(String month, String account) {
    return 'Target $month · kept in $account';
  }

  @override
  String get goals_card_metaNoDate => 'No date';

  @override
  String goals_card_metaNoDateKept(String account) {
    return 'No date · kept in $account';
  }

  @override
  String get goals_card_metaNoDateNotKept => 'No date · not kept in an account';

  @override
  String goals_card_metaNotKept(String month) {
    return 'Target $month · not kept in an account';
  }

  @override
  String goals_card_metaTarget(String month) {
    return 'Target $month';
  }

  @override
  String goals_card_of(String amount) {
    return 'of $amount';
  }

  @override
  String goals_card_required(String amount) {
    return '$amount a month gets you there.';
  }

  @override
  String goals_card_settingAside(String amount) {
    return 'You\'re setting aside $amount.';
  }

  @override
  String goals_chip_behind(String count) {
    return 'Behind by $count months';
  }

  @override
  String get goals_chip_behindOne => 'Behind by 1 month';

  @override
  String get goals_chip_onTrack => 'On track';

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
    return 'Also records the transfer into $account. Choose $account itself if the money is there.';
  }

  @override
  String get goals_contribute_inSave => 'Set aside';

  @override
  String goals_contribute_inTitle(String name) {
    return 'Set money aside for $name';
  }

  @override
  String get goals_contribute_noLedger =>
      'Recorded against the goal only. No account changes; move the money at your bank.';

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
    return 'Filled in with what\'s still to come for $month: $amount. Change it for a top-up.';
  }

  @override
  String get goals_contribute_recordedIn => 'Money set aside.';

  @override
  String get goals_contribute_recordedOut => 'Money taken out.';

  @override
  String goals_contribution_into(String account) {
    return 'Into $account';
  }

  @override
  String get goals_countsTowardsLeft =>
      'Each goal\'s monthly amount comes off what\'s left to spend, set aside yet or not.';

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
      'Deletes the goal, its plan and its records for good. No transaction is touched.';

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
  String get goals_done_action => 'Mark as done';

  @override
  String get goals_done_done => 'Marked as done. It\'s with your finished goals.';

  @override
  String goals_done_heading(String name) {
    return 'Mark $name as done?';
  }

  @override
  String get goals_empty_body => 'A trip, a laptop, a rainy-day fund.';

  @override
  String get goals_empty_heading => 'Nothing saved up for yet';

  @override
  String get goals_emptyReadOnly =>
      'Your role is read-only, so goals are added by an owner or a member.';

  @override
  String get goals_field_account => 'Where it is kept (optional)';

  @override
  String get goals_field_accountHint =>
      'For reference only. The goal\'s figure comes from what you record here.';

  @override
  String get goals_field_alreadySaved => 'Already saved (optional)';

  @override
  String get goals_field_alreadySavedHint =>
      'Saved before you started tracking. Counts toward the goal, not any month\'s left-over.';

  @override
  String get goals_field_currency => 'Currency';

  @override
  String goals_field_currencyDefault(String currency) {
    return 'Your household\'s currency ($currency)';
  }

  @override
  String get goals_field_currencyHint =>
      'Fixed once added. A goal kept in an account uses that account\'s currency.';

  @override
  String get goals_field_month => 'Month you want it by (optional)';

  @override
  String get goals_field_monthHint =>
      'Leave it empty for a goal with no date, like an emergency fund.';

  @override
  String get goals_field_monthly => 'Monthly amount (optional)';

  @override
  String get goals_field_monthlyHint =>
      'Planned each month. It comes off what\'s left to spend. No money moves.';

  @override
  String goals_field_monthlyLater(String amount, String month) {
    return '$amount from $month is planned. A new amount here replaces it.';
  }

  @override
  String get goals_field_name => 'What it is for';

  @override
  String get goals_field_noAccount => 'Nowhere in particular';

  @override
  String get goals_field_target => 'How much it needs';

  @override
  String get goals_lede => 'Things you\'re saving up for, together.';

  @override
  String get goals_listLabel => 'Your goals';

  @override
  String get goals_moves_body =>
      'It records a transfer into the goal\'s account. Undo removes only that.';

  @override
  String get goals_moves_heading => 'Setting money aside moves it.';

  @override
  String get goals_new => 'New goal';

  @override
  String get goals_noInterest => 'This assumes no interest or growth: a goal is what you put in.';

  @override
  String goals_openNamed(String name) {
    return 'Open $name';
  }

  @override
  String get goals_openTrail => 'Open ›';

  @override
  String get goals_overdueTag => 'Overdue';

  @override
  String get goals_plan_change => 'Change';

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
    return 'Already reached this month, so the plan doesn\'t count. Record the rest to make $target.';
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
      'The goal\'s figure updates and the transfer recorded with it is deleted too.';

  @override
  String get goals_required_beyondHorizon =>
      'The month you picked is over fifty years away, so there\'s no monthly figure.';

  @override
  String get goals_required_noContribution => 'Set a monthly amount to see when you get there.';

  @override
  String get goals_required_noTargetMonth => 'No target month, so no monthly figure to aim for.';

  @override
  String get goals_required_targetMonthPassed =>
      'The month you picked has passed, so there\'s no monthly figure.';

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
  String get goals_takeOut => 'Take some out';

  @override
  String get goals_title => 'Goals';

  @override
  String get goals_unarchive => 'Restore';

  @override
  String get goals_unarchived => 'The goal is restored, and is part of the month\'s plan again.';

  @override
  String get goals_updated => 'The goal is updated.';

  @override
  String get goals_withdraw_into => 'Into';

  @override
  String goals_withdraw_intoDepositHint(String account) {
    return 'Also records the money arriving in $account, so its balance moves.';
  }

  @override
  String goals_withdraw_intoHint(String from, String account) {
    return 'Also records the transfer from $from into $account, so both balances move.';
  }

  @override
  String get goals_withdraw_intoNone => 'Not into an account';

  @override
  String get health_allWell => 'Nothing needs a look right now.';

  @override
  String get health_back => 'Back to Admin';

  @override
  String get health_backupDisk => 'Backup folder\'s disk';

  @override
  String get health_backupEncrypted => 'Encrypted';

  @override
  String get health_backupFinished => 'Last backup';

  @override
  String get health_backupHeading => 'Backups';

  @override
  String get health_backupLabel => 'Label';

  @override
  String get health_backupSize => 'Size';

  @override
  String get health_backupUnreadable => 'There is a backup record, but it could not be read.';

  @override
  String health_bytes(String count) {
    return '$count bytes';
  }

  @override
  String health_checkedAt(String time) {
    return 'Checked $time';
  }

  @override
  String get health_connectionsKey => 'Connections key';

  @override
  String get health_connectionsKey_ENVIRONMENT => 'From the server’s settings file';

  @override
  String get health_connectionsKey_MANAGED => 'Kept by this server';

  @override
  String get health_connectionsKey_UNAVAILABLE => 'Unavailable. The server’s log says why';

  @override
  String get health_cuesTitle => 'Worth a look';

  @override
  String get health_databaseDisk => 'Database disk';

  @override
  String get health_databaseHeading => 'Database';

  @override
  String get health_databaseSize => 'Size';

  @override
  String health_diskFree(String free, String total) {
    return '$free free of $total';
  }

  @override
  String get health_diskHeading => 'Disk space';

  @override
  String get health_diskNotVisible =>
      'The app can\'t see the database\'s disk, so disk space shows after a backup.';

  @override
  String get health_diskNote =>
      'As the last backup saw it. The app can\'t see the database\'s disk itself.';

  @override
  String health_diskPercent(String percent) {
    return '$percent% free';
  }

  @override
  String get health_diskUnknown => 'Not recorded';

  @override
  String health_every(String span) {
    return 'Every $span';
  }

  @override
  String get health_failure_check => 'The copy could not be read back.';

  @override
  String get health_failure_database => 'Docker or the database wasn\'t running.';

  @override
  String get health_failure_dump => 'The database could not be copied.';

  @override
  String get health_failure_rotation =>
      'The backup was made, but old backups could not be removed.';

  @override
  String get health_failure_settings =>
      'A setting or the backup folder was refused before it started.';

  @override
  String get health_failure_sign => 'The copy could not be signed.';

  @override
  String get health_failure_unknown => 'It stopped before it finished.';

  @override
  String health_gigabytes(String count) {
    return '$count GB';
  }

  @override
  String get health_job_BANK_SYNC => 'Bank sync';

  @override
  String get health_job_HOUSE_PRICE_INDEX => 'House price index';

  @override
  String get health_job_IDEMPOTENCY_PURGE => 'Retry record clean-up';

  @override
  String get health_job_INVESTMENT_PRICES => 'Investment prices';

  @override
  String get health_job_LOG_PURGE => 'Log clean-up';

  @override
  String get health_job_METAL_PRICES => 'Live metal prices';

  @override
  String get health_job_METAL_PRICE_COMPRESSION => 'Metal price tidy-up';

  @override
  String get health_job_NET_WORTH_HISTORY => 'Net worth history';

  @override
  String get health_job_NOTIFICATIONS => 'Notifications';

  @override
  String get health_job_VEHICLE_ESTIMATES => 'Car value estimates';

  @override
  String get health_job_unknown => 'A background job';

  @override
  String get health_jobsHeading => 'Background jobs';

  @override
  String get health_jobsNote =>
      'Since the server last started. A restart clears this list\'s history.';

  @override
  String health_kilobytes(String count) {
    return '$count kB';
  }

  @override
  String get health_largestTables => 'Largest tables';

  @override
  String get health_lastAttempt => 'Last attempt';

  @override
  String health_lastAttemptFailed(String time) {
    return 'Failed $time';
  }

  @override
  String health_lastRun(String time) {
    return 'Last run $time';
  }

  @override
  String get health_lede => 'How this server is doing. Nothing on this page changes anything.';

  @override
  String health_megabytes(String count) {
    return '$count MB';
  }

  @override
  String get health_no => 'No';

  @override
  String get health_noBackupHint =>
      'Backups made with deploy/backup.sh show up here once one has run.';

  @override
  String get health_noBackupRecord => 'No backup record';

  @override
  String get health_notRecorded => 'Not recorded';

  @override
  String get health_open => 'Storage, backups and background jobs';

  @override
  String get health_postgres => 'PostgreSQL';

  @override
  String get health_refresh => 'Refresh';

  @override
  String get health_refreshing => 'Refreshing…';

  @override
  String get health_result_FAILED => 'Failed';

  @override
  String get health_result_PARTLY_FAILED => 'Partly failed';

  @override
  String get health_result_SKIPPED => 'Off';

  @override
  String get health_result_SUCCEEDED => 'Worked';

  @override
  String get health_result_notYet => 'Not run yet';

  @override
  String get health_result_running => 'Running';

  @override
  String get health_result_unknown => 'Ran';

  @override
  String get health_rows_DEBT_PAYMENTS => 'Debt payments';

  @override
  String get health_rows_METAL_PRICE_READINGS => 'Metal price readings';

  @override
  String get health_rows_NET_WORTH_POINTS => 'Net worth history points';

  @override
  String get health_rows_PHONE_SIGN_INS => 'Phone sign-ins';

  @override
  String get health_rows_TRANSACTIONS => 'Transactions';

  @override
  String get health_rows_WEB_SESSIONS => 'Browser sign-ins';

  @override
  String get health_rows_unknown => 'Other rows';

  @override
  String get health_rowsHeading => 'Rows';

  @override
  String get health_schema => 'Database schema';

  @override
  String health_schemaApplied(String time) {
    return 'Applied $time';
  }

  @override
  String health_schemaVersion(String version) {
    return 'Version $version';
  }

  @override
  String get health_serverHeading => 'Server';

  @override
  String health_since(String time) {
    return 'Since $time';
  }

  @override
  String get health_spanDay => '1 day';

  @override
  String health_spanDays(String count) {
    return '$count days';
  }

  @override
  String get health_spanHour => '1 hour';

  @override
  String health_spanHours(String count) {
    return '$count hours';
  }

  @override
  String get health_spanMinute => '1 minute';

  @override
  String health_spanMinutes(String count) {
    return '$count minutes';
  }

  @override
  String health_spanSeconds(String count) {
    return '$count seconds';
  }

  @override
  String health_terabytes(String count) {
    return '$count TB';
  }

  @override
  String get health_timeZone => 'Time zone';

  @override
  String get health_timeZoneNotChosen => 'Not chosen yet';

  @override
  String get health_title => 'System health';

  @override
  String get health_upFor => 'Running for';

  @override
  String get health_version => 'Version';

  @override
  String health_warning_BACKUP_DISK_LOW(String percent) {
    return 'The backup folder\'s disk had less than $percent% free at the last backup.';
  }

  @override
  String health_warning_BACKUP_FAILED(String time) {
    return 'The last backup failed at $time. Run deploy/backup.sh to see why.';
  }

  @override
  String health_warning_BACKUP_OLD(String age) {
    return 'The last backup is more than $age old.';
  }

  @override
  String get health_warning_BACKUP_UNREADABLE =>
      'The backup record could not be read. The next backup replaces it.';

  @override
  String health_warning_DATABASE_DISK_LOW(String percent) {
    return 'The database\'s disk had less than $percent% free at the last backup.';
  }

  @override
  String health_warning_JOB_FAILED(String job) {
    return '$job did not finish its last run cleanly. The server\'s log says why.';
  }

  @override
  String health_warning_JOB_OVERDUE(String job) {
    return '$job has not run when it should have. The server\'s log may say why.';
  }

  @override
  String get health_warning_NO_BACKUP_RECORD => 'No backup has been recorded here yet.';

  @override
  String get health_warning_unknown => 'Something on this server is worth a look.';

  @override
  String get health_yes => 'Yes';

  @override
  String get home_accounts_bank => 'Bank';

  @override
  String home_accounts_bankAt(String time) {
    return 'Bank · $time';
  }

  @override
  String get home_accounts_byHand => 'By hand';

  @override
  String get home_accounts_empty => 'No accounts yet';

  @override
  String get home_accounts_heading => 'Accounts';

  @override
  String home_accounts_limit(String limit) {
    return 'of $limit limit';
  }

  @override
  String home_accounts_overLimit(String limit) {
    return 'Over the $limit limit';
  }

  @override
  String home_allCount(String count) {
    return 'All $count';
  }

  @override
  String get home_bar_bills => 'Bills';

  @override
  String home_bar_caption(String month) {
    return '$month: what comes in and where it is planned';
  }

  @override
  String home_bar_comingIn(String amount) {
    return 'Coming in $amount';
  }

  @override
  String get home_bar_debtPayments => 'Debt payments';

  @override
  String get home_bar_empty => 'Your paychecks and bills fill this bar';

  @override
  String get home_bar_envelopes => 'Envelopes';

  @override
  String get home_bar_goals => 'Goals';

  @override
  String get home_bar_investments => 'Moved to investments';

  @override
  String home_bar_left(String amount) {
    return 'Left $amount';
  }

  @override
  String get home_bar_leftHeading => 'Left';

  @override
  String get home_bar_notInPlan => 'Not in plan';

  @override
  String get home_bar_overspent => 'Overspent';

  @override
  String get home_checkIn_title => 'Weekly check-in · due Sunday';

  @override
  String get home_checkIn_titleDone => 'Weekly check-in';

  @override
  String get home_comingUp_dueToday => 'Due today';

  @override
  String get home_comingUp_dueTomorrow => 'Due tomorrow';

  @override
  String get home_comingUp_empty => 'Nothing due in the next two weeks';

  @override
  String get home_comingUp_heading => 'Coming up';

  @override
  String get home_comingUp_list => 'Coming up in the next two weeks';

  @override
  String get home_comingUp_moneyIn => 'Money in';

  @override
  String get home_comingUp_moneyOut => 'Money out';

  @override
  String home_comingUp_more(String count) {
    return '+$count more';
  }

  @override
  String get home_comingUp_overdue => 'Overdue';

  @override
  String get home_comingUp_today => 'Today';

  @override
  String get home_comingUp_window => 'Next 2 weeks';

  @override
  String home_debt_otherCurrencies(String count) {
    return 'and debts in $count other currencies';
  }

  @override
  String get home_debt_otherCurrencyOne => 'and debts in 1 other currency';

  @override
  String home_debt_owedAmount(String owed) {
    return '$owed owed';
  }

  @override
  String get home_debt_seePlan => 'See the plan';

  @override
  String home_envelopes_empty(String month) {
    return 'No envelopes for $month';
  }

  @override
  String get home_envelopes_foot => 'Bars show what\'s left in each envelope.';

  @override
  String get home_envelopes_heading => 'Envelopes';

  @override
  String home_envelopes_leftOf(String amount, String total) {
    return '$amount left of $total';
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
  String home_goalsDebt_chart(String owed, String month) {
    return 'What\'s owed on the plan: $owed now, nothing by $month';
  }

  @override
  String home_goalsDebt_debtFree(String month) {
    return 'Debt-free $month';
  }

  @override
  String home_goalsDebt_goal(String saved, String target) {
    return '$saved of $target';
  }

  @override
  String home_goalsDebt_goalBy(String saved, String target, String month) {
    return '$saved of $target · by $month';
  }

  @override
  String get home_goalsDebt_heading => 'Goals and debt';

  @override
  String get home_goalsDebt_now => 'Now';

  @override
  String home_goalsDebt_owed(String owed, String count) {
    return '$owed owed across $count debts';
  }

  @override
  String home_goalsDebt_owedOne(String owed) {
    return '$owed owed on 1 debt';
  }

  @override
  String get home_goalsDebt_reached => 'Reached';

  @override
  String get home_hero_addPaycheck => 'Add a paycheck';

  @override
  String get home_hero_billsToPay => 'Bills to pay';

  @override
  String get home_hero_comingIn => 'Coming in';

  @override
  String home_hero_daysLeft(String count) {
    return '$count days to go';
  }

  @override
  String get home_hero_daysLeftOne => '1 day to go';

  @override
  String home_hero_empty(String month) {
    return 'Nothing planned for $month yet.';
  }

  @override
  String home_hero_failed(String month) {
    return 'Couldn\'t load $month.';
  }

  @override
  String get home_hero_help =>
      'What\'s left is what comes in this month, less everything already planned: bills, envelopes, debt payments and goals. The bar shows each part, and the empty end is what\'s left.';

  @override
  String home_hero_lastDay(String month) {
    return 'Last day of $month';
  }

  @override
  String home_hero_left(String amount, String month) {
    return '$amount left for $month';
  }

  @override
  String home_hero_overPlan(String amount) {
    return '$amount over plan';
  }

  @override
  String get home_hero_plannedOut => 'Planned out';

  @override
  String home_hero_when(String date, String days) {
    return '$date · $days';
  }

  @override
  String home_matched_namesMore(String first, String second, String count) {
    return '$first, $second and $count more are marked paid.';
  }

  @override
  String home_matched_namesOne(String name) {
    return '$name is marked paid.';
  }

  @override
  String home_matched_namesTwo(String first, String second) {
    return '$first and $second are marked paid.';
  }

  @override
  String home_netWorth_chart(String from, String day, String to) {
    return 'Net worth: $from on $day, $to today';
  }

  @override
  String get home_netWorth_heading => 'Net worth';

  @override
  String get home_netWorth_today => 'Today';

  @override
  String home_openCard(String name) {
    return 'Open $name';
  }

  @override
  String get home_setup_continue => 'Continue';

  @override
  String home_setup_line(String done) {
    return 'Set-up: $done of 3 done';
  }

  @override
  String home_spending_all(String count) {
    return 'All categories ($count)';
  }

  @override
  String home_spending_empty(String month) {
    return 'No spending yet in $month';
  }

  @override
  String get home_spending_heading => 'Spending by category';

  @override
  String home_spending_lastMonth(String month, String amount) {
    return '$month: $amount in all';
  }

  @override
  String home_spending_list(String month) {
    return 'Spending by category in $month, largest first';
  }

  @override
  String home_spending_needsCategory(String amount, String count) {
    return '$amount needs a category ($count)';
  }

  @override
  String home_spending_otherCurrencies(String count) {
    return 'and spending in $count other currencies';
  }

  @override
  String get home_spending_otherCurrencyOne => 'and spending in 1 other currency';

  @override
  String home_spending_soFar(String amount, String month) {
    return '$amount spent so far in $month';
  }

  @override
  String get home_welcome_accountsDetail => 'A checking account, a card, savings.';

  @override
  String get home_welcome_accountsNote =>
      'Some accounts, like many mortgages, can\'t link. They work by hand.';

  @override
  String get home_welcome_accountsTitle => 'Add where your money lives';

  @override
  String get home_welcome_addAccount => 'Add an account by hand';

  @override
  String get home_welcome_addBill => 'Add a bill';

  @override
  String get home_welcome_addEnvelope => 'Add an envelope';

  @override
  String get home_welcome_addPaycheck => 'Add a paycheck';

  @override
  String get home_welcome_envelopeDetail => 'Money for things that change week to week.';

  @override
  String get home_welcome_envelopeTitle => 'Fill your first envelope';

  @override
  String get home_welcome_hint => 'Three steps. Stop any time and pick up later.';

  @override
  String get home_welcome_lede => 'Let\'s set up your household.';

  @override
  String get home_welcome_linkBank => 'Link a bank';

  @override
  String get home_welcome_planDetail => 'Your paycheck and regular bills.';

  @override
  String get home_welcome_planTitle => 'Tell it what comes in and goes out';

  @override
  String get home_welcome_private => 'Your numbers stay on your server.';

  @override
  String get home_welcome_privateDetail => 'Nothing is sent anywhere unless you switch it on.';

  @override
  String home_welcome_step(String number) {
    return 'Step $number';
  }

  @override
  String get home_welcome_stepDone => 'Done';

  @override
  String home_welcome_title(String name) {
    return 'Welcome, $name';
  }

  @override
  String get home_welcome_viewer => 'Your household is still being set up.';

  @override
  String get household_baseCurrency => 'Main currency';

  @override
  String get household_baseCurrencyFieldHint =>
      'Totals use it. Accounts can still be in other currencies.';

  @override
  String household_baseCurrencyHint(String currency) {
    return '$currency. Totals use it.';
  }

  @override
  String get household_change => 'Change';

  @override
  String get household_detailsHeading => 'Household';

  @override
  String get household_name => 'Name';

  @override
  String get household_ownerOnlyEdit => 'Only an owner can change these.';

  @override
  String get household_rename => 'Rename';

  @override
  String get household_roles_heading => 'Who can do what';

  @override
  String get household_rulesLink => 'Rules for new rows';

  @override
  String get household_saved => 'Household saved.';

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
      'Those two differ. That\'s usual when your opening balance or older transactions in Nightjar Budget don\'t match the bank\'s. Worth checking before you rely on either.';

  @override
  String get import_balanceMatches => 'They match.';

  @override
  String get import_balanceNow => 'Balance in Nightjar Budget now';

  @override
  String import_bankSays(String bank, String after) {
    return 'Your bank says the balance is $bank. After this import, Nightjar Budget will say $after.';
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
      'OFX, QFX, QIF or CSV, up to 5 MB. It is read by your own Nightjar Budget server and isn\'t kept after the import.';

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
      'Nightjar Budget guessed these settings from the file. Check them, then update the preview.';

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
  String get import_phone_sharedNote =>
      'Received from another app. Choose the account, then preview before anything is imported.';

  @override
  String get import_phone_sharedUnsupported =>
      'Nightjar Budget couldn\'t use what was shared. Share a CSV, OFX, QFX or QIF statement file.';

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
      'Your bank\'s file used the same reference for more than one transaction, so Nightjar Budget told them apart by date, amount and payee instead.';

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
  String get import_row_row_amount_too_large =>
      'The amount is larger than Nightjar Budget records.';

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
      'It contains a character code Nightjar Budget doesn\'t recognise.';

  @override
  String get import_row_row_missing_field => 'It\'s missing a date or an amount.';

  @override
  String get import_row_unknown => 'It can\'t be read.';

  @override
  String import_rules_files(String category) {
    return '→ $category';
  }

  @override
  String import_rules_filesAndRenames(String category, String name) {
    return '→ $category, renamed $name';
  }

  @override
  String get import_rules_heading => 'Filed by your rules';

  @override
  String get import_rules_intro =>
      'Your rules will file or rename these rows. Untick a row to save it as the file has it.';

  @override
  String import_rules_renames(String name) {
    return '→ renamed $name';
  }

  @override
  String get import_rules_truncated => 'More rows are filed by your rules than are listed here.';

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
      'Some payees or notes were longer than Nightjar Budget keeps, so they\'ve been shortened.';

  @override
  String get import_title => 'Import a statement';

  @override
  String get import_tooLarge =>
      'That file is larger than 5 MB, the most Nightjar Budget reads at once. Export a shorter date range from your bank and import it in parts.';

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
  String get insights_cashBack_cards => 'Cash back by card';

  @override
  String insights_cashBack_earnedIn(String year) {
    return 'Earned in $year';
  }

  @override
  String get insights_cashBack_heading => 'Cash back';

  @override
  String insights_cashBack_lastYearOf(String amount, String year) {
    return '$amount in $year';
  }

  @override
  String get insights_cashBack_lede =>
      'Cash back recorded on your cards. It counts as money in, not as less spending.';

  @override
  String get insights_chart_heading => 'Coming in and going out';

  @override
  String get insights_chart_negative =>
      'Months where refunds beat spending are drawn at zero. The table has the real figure.';

  @override
  String insights_chart_unfinished(String month) {
    return '$month isn\'t finished yet.';
  }

  @override
  String insights_compared_heading(String month) {
    return 'Compared with $month';
  }

  @override
  String insights_compared_less(String amount, String month) {
    return '$amount less than $month';
  }

  @override
  String insights_compared_more(String amount, String month) {
    return '$amount more than $month';
  }

  @override
  String insights_compared_same(String month) {
    return 'Same as $month';
  }

  @override
  String get insights_currency_label => 'Currency';

  @override
  String get insights_currency_note =>
      'Each currency is reported separately; adding them would need an exchange rate.';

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
  String get insights_empty => 'Nothing to show yet. Insights fill in after a month.';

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
  String get insights_figures_show => 'Show as a table';

  @override
  String get insights_figures_spending => 'Spending';

  @override
  String get insights_figures_uncategorisedIn => 'Needs a category, in';

  @override
  String get insights_figures_uncategorisedOut => 'Needs a category, out';

  @override
  String get insights_lede => 'How your money moved over time.';

  @override
  String get insights_legend_income => 'Coming in';

  @override
  String get insights_legend_spending => 'Going out';

  @override
  String insights_monthRange(String from, String to) {
    return '$from – $to';
  }

  @override
  String get insights_range_12 => '12 months';

  @override
  String get insights_range_6 => '6 months';

  @override
  String get insights_range_label => 'Range';

  @override
  String get insights_shareFailed =>
      'The share sheet could not open, so nothing was shared. Try again.';

  @override
  String insights_soFar(String month) {
    return '$month (so far)';
  }

  @override
  String get insights_status_allTags => 'Showing all transactions.';

  @override
  String insights_status_range(String range) {
    return 'Showing $range.';
  }

  @override
  String insights_status_tag(String name) {
    return 'Showing transactions tagged $name.';
  }

  @override
  String get insights_tag_all => 'All transactions';

  @override
  String get insights_tag_label => 'Tag';

  @override
  String insights_tag_note(String name) {
    return 'Only transactions tagged $name.';
  }

  @override
  String get insights_tile_income => 'Average coming in';

  @override
  String get insights_tile_kept => 'Kept a month, on average';

  @override
  String insights_tile_over(String count) {
    return 'Over $count full months';
  }

  @override
  String get insights_tile_overOne => 'Over 1 full month';

  @override
  String insights_tile_soFar(String month) {
    return '$month so far';
  }

  @override
  String insights_tile_soFarBefore(String month, String amount) {
    return '$month: $amount in all';
  }

  @override
  String get insights_tile_spent => 'Average spent a month';

  @override
  String get insights_tiles => 'Figures for this range';

  @override
  String get insights_title => 'Insights';

  @override
  String get insights_where_archived => 'Archived';

  @override
  String insights_where_heading(String month) {
    return 'Where $month went';
  }

  @override
  String insights_where_hideChildren(String name) {
    return 'Hide what\'s in $name';
  }

  @override
  String insights_where_nothing(String month) {
    return 'Nothing was spent in $month.';
  }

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
  String insights_where_uncategorised(String amount) {
    return '$amount needs a category';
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
    return 'Like a password: anyone with it joins as $role. One use; expires $expires.';
  }

  @override
  String get invite_email => 'Their email address';

  @override
  String get invite_emailHint =>
      'New to this instance? This becomes their sign-in address, so check it.';

  @override
  String get invite_intro => 'Create a link and send it however you like. There is no email.';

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
      'New? Enter a name and password. Have an account here? Leave both empty.';

  @override
  String get join_disclosure_heading => 'Before you join: who can see your finances';

  @override
  String get join_disclosure_nothingHidden =>
      'Nightjar Budget doesn\'t hide it from them, and the rest of the household sees it too.';

  @override
  String get join_disclosure_operator =>
      'Whoever runs this instance can see everything: every transaction, balance and note.';

  @override
  String get join_disclosure_trust =>
      'Only join if you\'re comfortable sharing your finances with them.';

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
      'Someone has invited you to share a household\'s budget on this Nightjar Budget instance.';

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
      'That isn\'t an invitation link. It\'s the server\'s address plus /join/ and a code.';

  @override
  String join_problem_otherHost(String host) {
    return 'That invitation is for $host, not your server. Change the server first if needed.';
  }

  @override
  String get join_signInNow => 'Sign in';

  @override
  String get join_signedInBody =>
      'Invitations can only be accepted while signed out. Sign out to accept this one.';

  @override
  String get join_signedInHeading => 'You are already signed in';

  @override
  String get join_title => 'Join a household';

  @override
  String get join_toSignIn => 'Go to sign in';

  @override
  String get join_unusableTitle => 'This invitation cannot be used';

  @override
  String get jump_actions => 'Do';

  @override
  String get jump_bill => 'Add a bill';

  @override
  String get jump_checkIn => 'Start check-in';

  @override
  String get jump_envelope => 'New envelope';

  @override
  String get jump_label => 'Search or jump to';

  @override
  String get jump_move => 'Move money';

  @override
  String get jump_none => 'Nothing matches.';

  @override
  String get jump_open => 'Search or jump to…';

  @override
  String get jump_payCard => 'Pay a card';

  @override
  String jump_payeeHint(String payee) {
    return 'Transactions from $payee';
  }

  @override
  String get jump_payees => 'Payees';

  @override
  String get jump_places => 'Jump to';

  @override
  String get login_deviceLabel => 'Name for this phone';

  @override
  String get login_deviceLabelHint =>
      'Shown on your devices list, so you can tell which phone to sign out.';

  @override
  String get login_email => 'Email address';

  @override
  String get login_notice_created => 'Your account is ready. Sign in to continue.';

  @override
  String get login_notice_expired => 'Your session ended. Sign in again to continue.';

  @override
  String get login_notice_joined => 'You have joined the household. Sign in to continue.';

  @override
  String get login_notice_password => 'Password changed. Sign in again with the new one.';

  @override
  String get login_password => 'Password';

  @override
  String get login_passwordLoginDisabled =>
      'This server has turned off password sign-in, the only way this app signs in. Use the web.';

  @override
  String login_server(String host) {
    return 'Signing in to $host';
  }

  @override
  String get login_signIn => 'Sign in';

  @override
  String get login_signingIn => 'Signing in…';

  @override
  String get logs_area_APP => 'The whole app';

  @override
  String get logs_area_AUTH => 'Sign-in and accounts';

  @override
  String get logs_area_BANK_SYNC => 'Bank sync';

  @override
  String get logs_area_DEBT => 'Debt';

  @override
  String get logs_area_FRAMEWORK => 'Server software';

  @override
  String get logs_area_IMPORTS => 'Imports';

  @override
  String get logs_area_OTHER => 'Other Nightjar Budget';

  @override
  String get logs_area_PLANNER => 'Planner';

  @override
  String get logs_area_WEB_REQUESTS => 'Web requests';

  @override
  String get logs_back => 'Back to Admin';

  @override
  String logs_changes_by(String who, String time) {
    return '$who · $time';
  }

  @override
  String get logs_changes_downloadJson => 'Downloaded as a JSON file';

  @override
  String get logs_changes_downloadText => 'Downloaded as a text file';

  @override
  String get logs_changes_empty => 'No changes yet.';

  @override
  String get logs_changes_gone => 'A removed account';

  @override
  String get logs_changes_heading => 'Changes to logging';

  @override
  String get logs_changes_lede =>
      'Who changed these settings or downloaded the logs. Kept for a year, whatever is set above.';

  @override
  String logs_changes_level(String area, String level) {
    return '$area set to $level';
  }

  @override
  String logs_changes_levelNormal(String area) {
    return '$area back to normal';
  }

  @override
  String get logs_changes_other => 'A change to logging';

  @override
  String logs_changes_retention(String days) {
    return 'Logs kept for $days days';
  }

  @override
  String get logs_changes_you => 'You';

  @override
  String get logs_download_busy => 'Another download is still running. Try again in a moment.';

  @override
  String get logs_download_failed => 'Couldn\'t download the logs. Try again.';

  @override
  String get logs_download_heading => 'Download';

  @override
  String get logs_download_hint => 'Downloads what the filters show, up to 5,000 entries.';

  @override
  String get logs_download_json => 'JSON file';

  @override
  String get logs_download_privacy =>
      'No names, emails or amounts. Look it over before you share it.';

  @override
  String get logs_download_text => 'Text file';

  @override
  String get logs_download_truncated => 'Only the newest 5,000 entries were included.';

  @override
  String get logs_entry_area => 'Area';

  @override
  String get logs_entry_close => 'Close';

  @override
  String get logs_entry_correlationId => 'Request id';

  @override
  String get logs_entry_exception => 'Error details';

  @override
  String get logs_entry_heading => 'Log entry';

  @override
  String get logs_entry_level => 'Level';

  @override
  String get logs_entry_logger => 'Logger';

  @override
  String get logs_entry_message => 'Message';

  @override
  String get logs_entry_noCorrelationId => 'None';

  @override
  String get logs_entry_showRequest => 'Show everything from this request';

  @override
  String get logs_entry_thread => 'Thread';

  @override
  String get logs_entry_time => 'Time';

  @override
  String get logs_filters_area => 'Area';

  @override
  String get logs_filters_area_ALL => 'All areas';

  @override
  String get logs_filters_clear => 'Clear';

  @override
  String get logs_filters_heading => 'Filters';

  @override
  String get logs_filters_level => 'Level';

  @override
  String get logs_filters_level_ALL => 'Everything';

  @override
  String get logs_filters_level_DEBUG => 'Debug and above';

  @override
  String get logs_filters_level_ERROR => 'Errors only';

  @override
  String get logs_filters_level_INFO => 'Info and above';

  @override
  String get logs_filters_level_WARN => 'Warnings and errors';

  @override
  String get logs_filters_oneRequest => 'Showing one request';

  @override
  String get logs_filters_search => 'Search';

  @override
  String get logs_filters_searchHint => 'A word from the message';

  @override
  String get logs_filters_time => 'Time';

  @override
  String get logs_filters_time_DAY => 'Last 24 hours';

  @override
  String get logs_filters_time_FORTNIGHT => 'Last 14 days';

  @override
  String get logs_filters_time_HOUR => 'Last hour';

  @override
  String get logs_filters_time_MONTH => 'Last 30 days';

  @override
  String get logs_filters_time_QUARTER => 'Last 90 days';

  @override
  String get logs_lede => 'What the server did. Only the administrator can see this.';

  @override
  String get logs_level_DEBUG => 'Debug';

  @override
  String get logs_level_ERROR => 'Error';

  @override
  String get logs_level_INFO => 'Info';

  @override
  String get logs_level_TRACE => 'Trace';

  @override
  String get logs_level_WARN => 'Warning';

  @override
  String logs_list_count(String count) {
    return 'Entries: $count';
  }

  @override
  String get logs_list_empty => 'Nothing logged in this time.';

  @override
  String get logs_list_heading => 'Entries';

  @override
  String get logs_list_loadFailed => 'Couldn\'t load the logs. Try again.';

  @override
  String get logs_list_newer => 'Newer';

  @override
  String get logs_list_older => 'Older';

  @override
  String get logs_list_retry => 'Try again';

  @override
  String get logs_phone_back => 'Back to Logs';

  @override
  String get logs_phone_entryGone => 'This entry is no longer kept. It may have been cleaned up.';

  @override
  String get logs_phone_notOnServer =>
      'This server doesn\'t have Logs yet. Update it to the latest release.';

  @override
  String logs_phone_pageOf(String page, String pages) {
    return 'Page $page of $pages';
  }

  @override
  String get logs_settings_detail_apply => 'Apply';

  @override
  String get logs_settings_detail_duration => 'For how long';

  @override
  String get logs_settings_detail_heading => 'Detail';

  @override
  String get logs_settings_detail_lede =>
      'More detail helps find a problem. Debug and Trace switch off by themselves.';

  @override
  String logs_settings_detail_levelFor(String area) {
    return 'Level: $area';
  }

  @override
  String get logs_settings_detail_normal => 'Back to normal';

  @override
  String get logs_settings_detail_saved => 'Saved.';

  @override
  String logs_settings_detail_until(String level, String time) {
    return '$level until $time, then back to normal';
  }

  @override
  String get logs_settings_heading => 'Log settings';

  @override
  String get logs_settings_retention_heading => 'Keep logs for';

  @override
  String logs_settings_retention_hint(String min, String max) {
    return 'From $min to $max days. Older entries are deleted.';
  }

  @override
  String logs_settings_retention_invalid(String min, String max) {
    return 'Enter a number of days from $min to $max.';
  }

  @override
  String get logs_settings_retention_label => 'Days';

  @override
  String get logs_settings_retention_save => 'Save';

  @override
  String logs_settings_retention_saved(String days) {
    return 'Saved. Logs are kept for $days days.';
  }

  @override
  String get logs_settings_retention_stale => 'Someone else changed this. The latest is shown.';

  @override
  String get logs_settings_saveFailed => 'Couldn\'t save. Try again.';

  @override
  String get logs_settings_storage_bytes => 'Space used';

  @override
  String get logs_settings_storage_dropped => 'Entries skipped while busy';

  @override
  String get logs_settings_storage_heading => 'Storage';

  @override
  String get logs_settings_storage_maxRows => 'Most entries kept';

  @override
  String get logs_settings_storage_none => 'None yet';

  @override
  String get logs_settings_storage_oldest => 'Oldest entry';

  @override
  String get logs_settings_storage_rows => 'Entries stored';

  @override
  String get logs_title => 'Logs';

  @override
  String members_count_many(String count) {
    return '$count people';
  }

  @override
  String get members_count_one => '1 person';

  @override
  String get members_heading => 'People';

  @override
  String get members_invite => 'Invite someone';

  @override
  String members_joined(String date) {
    return 'joined $date';
  }

  @override
  String get members_leave => 'Leave';

  @override
  String get members_leaveHeading => 'Leave this household?';

  @override
  String get members_leaveMessage =>
      'You\'ll lose access straight away. Your records stay; you\'d need a new invitation.';

  @override
  String get members_remove => 'Remove';

  @override
  String members_removeHeading(String name) {
    return 'Remove $name?';
  }

  @override
  String members_removeMessage(String name) {
    return '$name loses access straight away and is signed out everywhere. Their records stay.';
  }

  @override
  String get members_roleConfirm_MEMBER => 'Make member';

  @override
  String get members_roleConfirm_OWNER => 'Make owner';

  @override
  String get members_roleConfirm_VIEWER => 'Make viewer';

  @override
  String members_roleFor(String name) {
    return 'Role for $name';
  }

  @override
  String members_roleHeading_MEMBER(String name) {
    return 'Make $name a member?';
  }

  @override
  String members_roleHeading_OWNER(String name) {
    return 'Make $name an owner?';
  }

  @override
  String members_roleHeading_VIEWER(String name) {
    return 'Make $name a viewer?';
  }

  @override
  String get members_roleMessage_MEMBER => 'Members can see and change the household\'s money.';

  @override
  String get members_roleMessage_OWNER =>
      'Owners can do everything, including inviting and removing people.';

  @override
  String get members_roleMessage_VIEWER => 'Viewers can see everything but can\'t change anything.';

  @override
  String members_seesBoth(String currency, String language) {
    return 'Sees $currency, in $language';
  }

  @override
  String members_seesCurrency(String currency) {
    return 'Sees $currency';
  }

  @override
  String members_seesLanguage(String language) {
    return 'Sees it in $language';
  }

  @override
  String get members_soleOwner =>
      'You are the only owner. Make someone else an owner before you can leave.';

  @override
  String get members_you => '(you)';

  @override
  String moneyFlow_from(String account) {
    return 'From $account';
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
    return 'You\'ll be signed out of $host and local data erased. Household data stays on the server.';
  }

  @override
  String get more_questionOne => '1 question';

  @override
  String more_questions(String count) {
    return '$count questions';
  }

  @override
  String get more_ruleOne => '1 rule';

  @override
  String more_rules(String count) {
    return '$count rules';
  }

  @override
  String get more_server => 'Server';

  @override
  String get more_serverVersion => 'Your server';

  @override
  String get more_signOutHeading => 'Sign out?';

  @override
  String get more_signOutMessage =>
      'This phone\'s Nightjar Budget data is erased. Household data stays on the server.';

  @override
  String get more_thisServer => 'This server';

  @override
  String get more_title => 'More';

  @override
  String get more_yourMoney => 'Your money';

  @override
  String moves_added(String account) {
    return 'Added from $account';
  }

  @override
  String moves_addedNotice(String amount, String account) {
    return 'Added $amount from $account.';
  }

  @override
  String get moves_field_cameFrom => 'Came from an investment';

  @override
  String get moves_field_movedTo => 'Moved to an investment';

  @override
  String get moves_field_recorded => 'Added from the investment. Undo it there.';

  @override
  String get moves_filed => 'Saved. It\'s money moved, not spending or income.';

  @override
  String moves_growth(String date, String putIn, String takenOut, String growth) {
    return 'Since $date you put in $putIn, took out $takenOut, and it grew $growth (worked out).';
  }

  @override
  String moves_growthDown(String date, String putIn, String takenOut, String growth) {
    return 'Since $date you put in $putIn, took out $takenOut, and it fell $growth (worked out).';
  }

  @override
  String moves_growthNone(String date, String putIn, String takenOut) {
    return 'Since $date you put in $putIn and took out $takenOut.';
  }

  @override
  String get moves_notAMove => 'Not an investment move';

  @override
  String get moves_open => 'Add or take out money';

  @override
  String moves_row_cameFrom(String name) {
    return 'Came from $name';
  }

  @override
  String moves_row_movedTo(String name) {
    return 'Moved to $name';
  }

  @override
  String get moves_rule_CASH_LINE => 'Its cash goes up or down by this.';

  @override
  String get moves_rule_FROM_BANK => 'Value comes from your bank. This only files the money.';

  @override
  String get moves_rule_VALUE_ENTRY => 'Value updated by this.';

  @override
  String moves_ruleOption(String name) {
    return 'Money moved: $name';
  }

  @override
  String get moves_sheet_add => 'Add money';

  @override
  String moves_sheet_amount(String currency) {
    return 'Amount ($currency)';
  }

  @override
  String get moves_sheet_chooseAccount => 'Choose an account';

  @override
  String get moves_sheet_chooseInvestment => 'Choose an investment';

  @override
  String get moves_sheet_date => 'Date';

  @override
  String get moves_sheet_direction => 'Which way';

  @override
  String get moves_sheet_from => 'From';

  @override
  String get moves_sheet_into => 'Into';

  @override
  String get moves_sheet_investment => 'Investment';

  @override
  String moves_sheet_noAccounts(String currency) {
    return 'No open account in $currency.';
  }

  @override
  String moves_sheet_none(String currency) {
    return 'No investment in $currency yet. Add one in Assets.';
  }

  @override
  String moves_sheet_rowLede(String amount, String payee) {
    return '$amount at $payee. It won\'t count as spending or income.';
  }

  @override
  String get moves_sheet_saveAdd => 'Add money';

  @override
  String get moves_sheet_saveTakeOut => 'Take money out';

  @override
  String get moves_sheet_takeOut => 'Take money out';

  @override
  String moves_sheet_title(String name) {
    return 'Move money: $name';
  }

  @override
  String moves_takenOut(String account) {
    return 'Taken out to $account';
  }

  @override
  String moves_takenOutNotice(String amount, String account) {
    return 'Took $amount out to $account.';
  }

  @override
  String get moves_undo => 'Undo';

  @override
  String moves_undoFor(String what) {
    return 'Undo $what';
  }

  @override
  String get moves_undone => 'Undone.';

  @override
  String get moves_unfiled => 'It needs a category again.';

  @override
  String get nav_admin => 'Admin';

  @override
  String get nav_categories => 'Categories';

  @override
  String get nav_debtPlan => 'Debt plan';

  @override
  String get nav_devices => 'Devices';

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
  String get nav_preferences => 'Preferences';

  @override
  String get nav_signOut => 'Sign out';

  @override
  String get nav_transactions => 'Transactions';

  @override
  String get nav_whatsNew => 'What\'s new';

  @override
  String needsYou_badge(String count) {
    return '$count open';
  }

  @override
  String needsYou_checkedOn(String date, String time) {
    return 'Banks checked $date at $time.';
  }

  @override
  String needsYou_checkedToday(String time) {
    return 'Banks checked today at $time.';
  }

  @override
  String needsYou_count(String count) {
    return '$count questions';
  }

  @override
  String get needsYou_countOne => '1 question';

  @override
  String get needsYou_done_hideAll => 'Hide all';

  @override
  String get needsYou_done_lede => 'Matched from your bank. Undo if anything\'s wrong.';

  @override
  String get needsYou_done_title => 'Done for you';

  @override
  String get needsYou_failed => 'Some questions couldn\'t be loaded.';

  @override
  String get needsYou_handled => 'Everything else is handled.';

  @override
  String needsYou_home_checked(String time) {
    return 'Banks checked $time';
  }

  @override
  String needsYou_home_next(String time) {
    return 'Next check around $time';
  }

  @override
  String get needsYou_home_seeAll => 'See all';

  @override
  String needsYou_kept_account(String account) {
    return 'Your bank can\'t see $account.';
  }

  @override
  String needsYou_kept_chip(String bill) {
    return 'Kept by hand · $bill';
  }

  @override
  String needsYou_kept_done(String bill) {
    return '$bill marked paid.';
  }

  @override
  String needsYou_kept_due(String date) {
    return 'Due $date.';
  }

  @override
  String get needsYou_kept_loan => 'Your bank can\'t see this loan.';

  @override
  String get needsYou_kept_notYet => 'Not yet';

  @override
  String get needsYou_kept_paid => 'It\'s paid';

  @override
  String needsYou_kept_title(String amount) {
    return 'Record this month\'s $amount payment?';
  }

  @override
  String needsYou_kept_wasDue(String date) {
    return 'Was due $date.';
  }

  @override
  String get needsYou_lede => 'Only what Nightjar Budget couldn\'t be sure about. One tap each.';

  @override
  String needsYou_nextCheck(String time) {
    return 'Next check around $time.';
  }

  @override
  String get needsYou_note_billChoose =>
      'Marks the bill you choose paid with this charge. No new money is recorded.';

  @override
  String needsYou_note_billMark(String bill) {
    return 'Marks $bill paid with this charge. No new money is recorded.';
  }

  @override
  String get needsYou_note_cardExtra => 'Only the plan changes. No money moves either way.';

  @override
  String get needsYou_note_cardPaymentMany =>
      'Makes this charge a card payment. No new money is recorded.';

  @override
  String needsYou_note_cardPaymentOne(String card) {
    return 'Makes this charge the payment to $card. No new money is recorded.';
  }

  @override
  String needsYou_note_claim(String debt) {
    return '\'Yes\' logs nothing new. \'No\' logs the bank\'s payment on $debt.';
  }

  @override
  String needsYou_note_held(String debt) {
    return 'Logs the bank\'s payment on $debt. No new money is recorded.';
  }

  @override
  String get needsYou_note_keptChoose => 'You\'ll choose the account it came from.';

  @override
  String needsYou_note_keptDebt(String debt) {
    return '\'It\'s paid\' opens Mark paid, so you can say whether it pays down $debt.';
  }

  @override
  String needsYou_note_keptPaid(String amount, String account) {
    return '\'It\'s paid\' takes $amount from $account.';
  }

  @override
  String get needsYou_note_notThisBill => '\'Not this bill\' leaves the charge as it is.';

  @override
  String get needsYou_note_outside => 'Card charges stay unpaid.';

  @override
  String get needsYou_note_pair => 'Pairing makes it one transfer. No money is added.';

  @override
  String get needsYou_note_sameOne =>
      '\'Same one\' keeps your row and adds the bank\'s details. Nothing is counted twice.';

  @override
  String needsYou_note_suggestion(String amount, String cadence) {
    return 'Adding it plans $amount $cadence. No money moves.';
  }

  @override
  String get needsYou_readOnly => 'An owner or member answers these.';

  @override
  String get needsYou_suggest_add => 'Add as a bill';

  @override
  String needsYou_suggest_detail(String amount, String date, String count) {
    return '$amount · next about $date · seen $count times';
  }

  @override
  String needsYou_suggest_dismissed(String payee) {
    return '$payee won\'t be suggested again.';
  }

  @override
  String get needsYou_suggest_have => 'It\'s a bill I have';

  @override
  String get needsYou_suggest_link => 'Link it';

  @override
  String needsYou_suggest_linked(String bill) {
    return 'Linked to $bill.';
  }

  @override
  String get needsYou_suggest_notBill => 'Not a bill';

  @override
  String needsYou_suggest_title(String payee, String cadence) {
    return '$payee looks like a $cadence bill';
  }

  @override
  String get needsYou_suggest_which => 'Which bill is it?';

  @override
  String get needsYou_title => 'Needs you';

  @override
  String get needsYou_uncategorised_sort => 'Sort them';

  @override
  String needsYou_uncategorised_title(String count) {
    return '$count charges need a category';
  }

  @override
  String get needsYou_uncategorised_titleOne => '1 charge needs a category';

  @override
  String get needsYou_undo => 'Undo';

  @override
  String get needsYou_undoChanged => 'That payment changed since, so it was left as it is.';

  @override
  String get needsYou_undone => 'Undone.';

  @override
  String netWorth_downSince(String amount, String month) {
    return 'Down $amount since $month';
  }

  @override
  String get netWorth_hideTable => 'Hide the table';

  @override
  String get netWorth_history_empty => 'The line starts tomorrow.';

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
  String get netWorth_history_range_oneYear => 'Year';

  @override
  String get netWorth_history_range_threeMonths => '3 months';

  @override
  String netWorth_history_said(String from, String fromMonth, String to, String toMonth) {
    return 'Net worth: $from in $fromMonth to $to in $toMonth';
  }

  @override
  String get netWorth_history_value => 'Net worth';

  @override
  String get netWorth_inAccounts => 'In your accounts';

  @override
  String netWorth_kindCount_INVESTMENT_one(String count) {
    return '$count investment';
  }

  @override
  String netWorth_kindCount_INVESTMENT_other(String count) {
    return '$count investments';
  }

  @override
  String netWorth_kindCount_OTHER_one(String count) {
    return '$count other';
  }

  @override
  String netWorth_kindCount_OTHER_other(String count) {
    return '$count others';
  }

  @override
  String netWorth_kindCount_PRECIOUS_METAL_one(String count) {
    return '$count metal';
  }

  @override
  String netWorth_kindCount_PRECIOUS_METAL_other(String count) {
    return '$count metals';
  }

  @override
  String netWorth_kindCount_PROPERTY_one(String count) {
    return '$count home';
  }

  @override
  String netWorth_kindCount_PROPERTY_other(String count) {
    return '$count homes';
  }

  @override
  String netWorth_kindCount_VEHICLE_one(String count) {
    return '$count vehicle';
  }

  @override
  String netWorth_kindCount_VEHICLE_other(String count) {
    return '$count vehicles';
  }

  @override
  String get netWorth_lede => 'What you have, minus what you owe.';

  @override
  String netWorth_list(String list, String last) {
    return '$list and $last';
  }

  @override
  String netWorth_notIn(String name) {
    return '$name isn\'t in this total.';
  }

  @override
  String netWorth_notInWhy(String amount, String currency) {
    return 'It\'s $amount in $currency. Nightjar Budget never mixes currencies.';
  }

  @override
  String get netWorth_showTable => 'Show as a table';

  @override
  String get netWorth_thingsYouOwn => 'Things you own';

  @override
  String get netWorth_title => 'Net worth';

  @override
  String netWorth_today(String currency) {
    return 'Today, in $currency';
  }

  @override
  String netWorth_upSince(String amount, String month) {
    return 'Up $amount since $month';
  }

  @override
  String netWorth_wasOn(String date, String amount) {
    return 'On $date it was $amount.';
  }

  @override
  String get netWorth_whatYouOwe => 'What you owe';

  @override
  String get noHousehold_body =>
      'Not in a household yet. Ask whoever runs this instance for an invitation link.';

  @override
  String get noHousehold_bodyPhone =>
      'Not in a household yet. Ask whoever runs this server for an invitation link.';

  @override
  String get noHousehold_title => 'You are not part of a household yet';

  @override
  String get notifications_alerts => 'Tell me when';

  @override
  String get notifications_bankSync => 'Bank sync needs attention';

  @override
  String get notifications_billsDue => 'A bill is due soon';

  @override
  String get notifications_change => 'Change';

  @override
  String get notifications_debtPaymentsDue => 'A debt payment is due';

  @override
  String get notifications_failure_ADDRESS_REFUSED =>
      'That address isn’t allowed. Ask your administrator to allow this address.';

  @override
  String get notifications_failure_KEY_UNAVAILABLE =>
      'This server lost the key it was saved with. Set it up again.';

  @override
  String notifications_failure_REJECTED(String status) {
    return 'The server said no (HTTP $status).';
  }

  @override
  String get notifications_failure_UNREACHABLE =>
      'Couldn’t reach that server. If it’s on your network, ask your administrator.';

  @override
  String get notifications_heading => 'Notifications';

  @override
  String get notifications_includeDetails => 'Include names and amounts';

  @override
  String get notifications_includeDetailsHint =>
      'Off, a message says only that a bill is due. On, it names it and its amount.';

  @override
  String get notifications_instanceOff => 'Your administrator has not turned notifications on.';

  @override
  String get notifications_keepToken => 'Keep the saved token';

  @override
  String get notifications_kind => 'Send to';

  @override
  String get notifications_kindNtfy => 'An ntfy server';

  @override
  String get notifications_kindWebhook => 'A webhook';

  @override
  String notifications_lanAllowed(String hosts) {
    return 'On your own network, only these can receive notifications: $hosts.';
  }

  @override
  String notifications_lastDelivered(String whenValue) {
    return 'Last delivered $whenValue.';
  }

  @override
  String notifications_lastFailure(String whenValue) {
    return 'Last try $whenValue did not arrive.';
  }

  @override
  String get notifications_leadDays => 'How far ahead';

  @override
  String get notifications_leadOne => '1 day before';

  @override
  String get notifications_leadThree => '3 days before';

  @override
  String get notifications_lede => 'Get a nudge when a bill is due or something needs you.';

  @override
  String get notifications_neverSent => 'Balances and account numbers are never sent.';

  @override
  String notifications_nextTry(String whenValue) {
    return 'Trying again after $whenValue.';
  }

  @override
  String get notifications_noKey =>
      'Notifications need the server\'s key first. Ask your administrator.';

  @override
  String get notifications_remove => 'Remove';

  @override
  String get notifications_removed => 'Removed. Nothing more is sent.';

  @override
  String get notifications_saveAlerts => 'Save alerts';

  @override
  String get notifications_saveDestination => 'Save where to send';

  @override
  String get notifications_savedAlerts => 'Alerts saved.';

  @override
  String get notifications_savedDestination => 'Saved. Send a test to check it works.';

  @override
  String get notifications_sendTest => 'Send a test';

  @override
  String notifications_sendingNtfy(String host) {
    return 'Sending to ntfy at $host.';
  }

  @override
  String notifications_sendingNtfyToken(String host) {
    return 'Sending to ntfy at $host. Token saved.';
  }

  @override
  String notifications_sendingWebhook(String host) {
    return 'Sending to a webhook at $host.';
  }

  @override
  String get notifications_server => 'ntfy server';

  @override
  String get notifications_serverHint => 'Your own ntfy server is best. Starts with https://.';

  @override
  String get notifications_serverWarning => 'The public ntfy.sh can read what is sent to it.';

  @override
  String get notifications_systemHealth => 'A System health job failed';

  @override
  String get notifications_testDelivered => 'Test sent. Check your phone or your webhook.';

  @override
  String get notifications_token => 'Access token (optional)';

  @override
  String get notifications_tokenHint => 'Only if your ntfy server asks for one.';

  @override
  String get notifications_topic => 'Topic';

  @override
  String get notifications_topicHint =>
      'Letters, numbers, - and _. Pick one that is hard to guess.';

  @override
  String get notifications_webhook => 'Webhook URL';

  @override
  String get notifications_webhookHint =>
      'Nightjar Budget posts a small JSON message here. Starts with https://.';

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
      'Changes are off until the server confirms a compatible version. Refresh to check.';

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
  String get pairing_candidatesLabel => 'Other half';

  @override
  String get pairing_confirm => 'Pair these two rows';

  @override
  String get pairing_filter => 'Filter';

  @override
  String get pairing_loading => 'Finding rows…';

  @override
  String get pairing_loss => 'Clears category · not spending';

  @override
  String get pairing_none => 'No rows to pair.';

  @override
  String get pairing_paired => 'Paired into a transfer.';

  @override
  String get pairing_sameAmount => 'Same amount';

  @override
  String get pairing_split => 'Split';

  @override
  String get pairing_splitDone => 'Split into two rows. Both need a category.';

  @override
  String get pairing_splitHeading => 'Split this transfer into two rows?';

  @override
  String get pairing_splitMessage =>
      'Both rows stay but lose category and payee, so they return to Needs a category.';

  @override
  String pairing_thisRow(String amount, String account, String date) {
    return '$amount · $account · $date';
  }

  @override
  String get pairing_title => 'Pair as a transfer';

  @override
  String get password_current => 'Current password';

  @override
  String get password_new => 'New password';

  @override
  String get password_save => 'Change password';

  @override
  String get password_saving => 'Changing password…';

  @override
  String get password_signsOut => 'Changing it signs you out everywhere, here too.';

  @override
  String get place_accounts => 'Accounts';

  @override
  String get place_budget => 'Budget';

  @override
  String get place_checkIn => 'Check-in';

  @override
  String get place_home => 'Home';

  @override
  String get place_needsYou => 'Needs you';

  @override
  String get place_plans => 'Plans';

  @override
  String get place_rules => 'Rules';

  @override
  String get place_settings => 'Settings';

  @override
  String get place_transactions => 'Transactions';

  @override
  String planLink_alreadyLogged(String amount, String date) {
    return '$amount is already logged for this debt on $date.';
  }

  @override
  String get planLink_amountDiffers => 'Amount differs';

  @override
  String planLink_amountNote(String paid, String budgeted) {
    return 'This records $paid paid, not the $budgeted budgeted. The bill stays as it is.';
  }

  @override
  String planLink_billLede(String amount, String payee, String date) {
    return '$amount to $payee, $date. Pick the bill it paid. No second payment is recorded.';
  }

  @override
  String get planLink_billLegend => 'Which bill?';

  @override
  String get planLink_billTitle => 'Is this a bill?';

  @override
  String get planLink_conflict =>
      'That bill or paycheck was already settled. Reload the page and choose again.';

  @override
  String get planLink_doneBill => 'Linked. The bill is marked paid.';

  @override
  String get planLink_doneBillAlreadyLogged =>
      'Linked. The bill is marked paid; the loan already has this payment.';

  @override
  String get planLink_doneBillAsked =>
      'Linked. The bill is marked paid. We\'ll ask you in Needs you about the loan.';

  @override
  String get planLink_doneBillDebt =>
      'Linked. The bill is marked paid and the debt payment is recorded.';

  @override
  String get planLink_doneIncome => 'Linked. The paycheck is marked received.';

  @override
  String get planLink_doneReplaced => 'Linked. The paycheck uses this deposit.';

  @override
  String planLink_dueOn(String date, String amount) {
    return 'due $date, $amount';
  }

  @override
  String get planLink_fewerDates => 'Only the nearest dates';

  @override
  String get planLink_incomeTitle => 'Which paycheck is this?';

  @override
  String planLink_lessThanPlanned(String amount) {
    return '−$amount';
  }

  @override
  String get planLink_linkBill => 'Mark bill paid';

  @override
  String get planLink_linkIncome => 'Mark paycheck received';

  @override
  String planLink_linkedBill(String name, String date) {
    return 'Counted as the $name bill due $date.';
  }

  @override
  String planLink_linkedIncome(String name, String date) {
    return 'Counted as the $name paycheck of $date.';
  }

  @override
  String get planLink_linkedOther => 'Something in your plan already counts this transaction.';

  @override
  String get planLink_linkedTitle => 'Counted in your plan';

  @override
  String planLink_mayBeLogged(String amount, String date) {
    return 'This may already be on the loan: $amount on $date. We\'ll ask you in Needs you.';
  }

  @override
  String planLink_moreThanPlanned(String amount) {
    return '+$amount';
  }

  @override
  String get planLink_none =>
      'There is no unpaid bill or expected paycheck near this date to link it to.';

  @override
  String get planLink_noneIncome => 'No paychecks near this date.';

  @override
  String get planLink_noneWider => 'No open paychecks. Add the income on Budget.';

  @override
  String get planLink_notNow => 'Not now';

  @override
  String get planLink_notReplaceable_EDITED => 'Has your changes, so it stays.';

  @override
  String get planLink_notReplaceable_FROM_BANK => 'From your bank, so it stays.';

  @override
  String get planLink_notReplaceable_RECONCILED => 'Reconciled, so it stays.';

  @override
  String get planLink_notReplaceable_TRANSFER => 'Part of a transfer, so it stays.';

  @override
  String get planLink_open_bill => 'Link to a bill';

  @override
  String get planLink_open_income => 'Link to a paycheck';

  @override
  String get planLink_open_linked => 'See bill link';

  @override
  String get planLink_open_linkedIncome => 'See paycheck link';

  @override
  String planLink_openFor(String action, String payee) {
    return '$action: $payee';
  }

  @override
  String get planLink_otherDates => 'Another date';

  @override
  String get planLink_overdue => 'Overdue';

  @override
  String planLink_paycheckRow(String name, String date) {
    return '$name · $date';
  }

  @override
  String get planLink_phone_suggested => 'Suggested';

  @override
  String planLink_planned(String amount) {
    return '$amount planned';
  }

  @override
  String get planLink_receivedLegend => 'Already received';

  @override
  String get planLink_receivedNoDeposit => 'Received, no deposit';

  @override
  String planLink_receivedRow(String name, String date, String amount) {
    return '$name · $date · $amount';
  }

  @override
  String planLink_recordDebt(String debt) {
    return 'Also record this against $debt';
  }

  @override
  String get planLink_recordedByBill =>
      'A bill payment recorded this. Un-pay the bill on Budget instead.';

  @override
  String get planLink_recordedByIncome =>
      'A paycheck recorded this. Undo the paycheck on Budget instead.';

  @override
  String planLink_remember(String payee) {
    return 'Remember this for $payee';
  }

  @override
  String planLink_rememberAmount(String payee, String amount, String account) {
    return 'Remember: $payee charges of about $amount to $account pay this bill';
  }

  @override
  String planLink_rememberHint(String payee) {
    return 'Another amount from $payee is asked about in Needs you, never marked paid.';
  }

  @override
  String get planLink_showAllPaychecks => 'Show all paychecks';

  @override
  String get planLink_suggestedName => 'Suggested: the name matches';

  @override
  String get planLink_suggestedRule => 'Suggested: you linked this payee before';

  @override
  String get planLink_truncated => 'Showing the 50 nearest. Find the rest on Budget.';

  @override
  String get planLink_unlink => 'Unlink';

  @override
  String get planLink_unlinked => 'Unlinked. The transaction stays and counts as unplanned again.';

  @override
  String get planLink_useBankDeposit => 'Use this deposit instead';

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
  String plannedExtra_dialog_atMost(String amount, String name) {
    return 'At most $amount: that clears $name that month.';
  }

  @override
  String plannedExtra_dialog_atMostPlan(String amount) {
    return 'At most $amount: that clears every debt in the plan that month.';
  }

  @override
  String get plannedExtra_dialog_debt => 'Which debt';

  @override
  String get plannedExtra_dialog_editTitle => 'Change a planned extra payment';

  @override
  String plannedExtra_dialog_figures(String name, String month) {
    return '$name in $month, before this extra';
  }

  @override
  String get plannedExtra_dialog_figuresInterest => 'Interest that month';

  @override
  String get plannedExtra_dialog_figuresLeft => 'Still owed';

  @override
  String get plannedExtra_dialog_figuresOpening => 'Owed at the start of the month';

  @override
  String get plannedExtra_dialog_figuresOtherExtras => 'Your other planned extras';

  @override
  String get plannedExtra_dialog_figuresPlan => 'The plan pays (minimum and plan extra)';

  @override
  String plannedExtra_dialog_forMonth(String month) {
    return 'For $month.';
  }

  @override
  String get plannedExtra_dialog_lede =>
      'Extra money coming this month, for a debt or for the plan to place. This month only.';

  @override
  String plannedExtra_dialog_ledeDebt(String name) {
    return 'Extra money for $name in one month, on top of your minimums and extra.';
  }

  @override
  String get plannedExtra_dialog_month => 'Which month';

  @override
  String get plannedExtra_dialog_note => 'Note';

  @override
  String plannedExtra_dialog_overBalance(String month, String amount) {
    return 'That\'s more than is owed in $month. Plan at most $amount.';
  }

  @override
  String get plannedExtra_dialog_pinned =>
      'Payments count toward this, so its month and debt are fixed.';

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
      'Extra money you know is coming one month, like a bonus. Goes on top of your extra.';

  @override
  String get plannedExtra_letThePlanDecide => 'Let the plan decide';

  @override
  String plannedExtra_letThePlanDecideIn(String name, String month) {
    return 'Let the plan decide ($name in $month)';
  }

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
  String plannedExtra_phone_deleteNamedLabel(String name, String month) {
    return 'Delete the planned extra for $name in $month';
  }

  @override
  String plannedExtra_phone_editNamedLabel(String name, String month) {
    return 'Edit the planned extra for $name in $month';
  }

  @override
  String get plannedExtra_removeBody =>
      'The plan stops counting it. Payments already logged toward it are untouched.';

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
  String planner_all(String month) {
    return 'Every figure for $month';
  }

  @override
  String get planner_apply_already => 'That change was already applied or removed.';

  @override
  String get planner_apply_confirm => 'Apply';

  @override
  String planner_apply_debtStays(String debt) {
    return 'Your real budget still counts $debt\'s minimum. Pay it off or archive it there.';
  }

  @override
  String planner_apply_done(String name) {
    return 'Applied. $name is updated in your budget.';
  }

  @override
  String planner_apply_doneAmount(String name, String amount) {
    return 'Applied. $name is now $amount in your budget.';
  }

  @override
  String planner_apply_doneGoal(String name, String amount, String month) {
    return 'Applied. $name is now $amount a month from $month.';
  }

  @override
  String planner_apply_donePause(String name, String month) {
    return 'Applied. $name is paused from $month.';
  }

  @override
  String get planner_apply_field_amount => 'Amount';

  @override
  String get planner_apply_field_effectiveFrom => 'Amount from';

  @override
  String get planner_apply_field_endDate => 'Last pay date';

  @override
  String get planner_apply_field_endsOn => 'Ends on';

  @override
  String get planner_apply_field_fromPeriod => 'From';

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
  String planner_apply_sum_EDIT_GOAL(String name, String month) {
    return 'Change $name\'s monthly amount from $month in your real budget.';
  }

  @override
  String planner_apply_sum_EDIT_INCOME(String name) {
    return 'Change $name in your real budget.';
  }

  @override
  String planner_apply_sum_PAUSE_GOAL(String name, String month) {
    return 'Pause $name from $month in your real budget.';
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
  String get planner_change_add => 'Add a change';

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
  String planner_change_line_amount(String amount) {
    return '$amount';
  }

  @override
  String planner_change_line_amountFrom(String amount, String whenValue) {
    return '$amount from $whenValue';
  }

  @override
  String planner_change_line_amountIn(String amount, String whenValue) {
    return '$amount once, in $whenValue';
  }

  @override
  String planner_change_line_fromTo(String from, String to) {
    return '$from → $to';
  }

  @override
  String planner_change_line_fromToFrom(String from, String to, String whenValue) {
    return '$from → $to from $whenValue';
  }

  @override
  String planner_change_line_fromToIn(String from, String to, String whenValue) {
    return '$from → $to in $whenValue';
  }

  @override
  String planner_change_line_lastPay(String date) {
    return 'Last pay $date';
  }

  @override
  String get planner_change_line_leftOut => 'Left out of this scenario';

  @override
  String planner_change_line_pause(String whenValue) {
    return 'Nothing set aside from $whenValue';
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
  String planner_dialog_goal(String name) {
    return 'Change $name\'s monthly amount';
  }

  @override
  String get planner_dialog_goalAmount => 'Monthly amount';

  @override
  String get planner_dialog_goalFrom => 'From';

  @override
  String get planner_dialog_goalHint => 'Enter 0 to pause the goal from that month.';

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
  String get planner_empty_body => 'Try a cheaper flat, a new job or an extra debt payment.';

  @override
  String get planner_empty_heading => 'Nothing to compare yet';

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
  String get planner_figures_notInPlan => 'Spent outside your plan';

  @override
  String get planner_figures_overPlan => 'Spent past envelopes';

  @override
  String get planner_figures_real => 'Real';

  @override
  String get planner_figures_scenario => 'Scenario';

  @override
  String get planner_goals_heading => 'Goals';

  @override
  String get planner_goals_hint => 'A plan only. No money moves into or out of a goal.';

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
  String planner_kind_EDIT_GOAL(String name) {
    return 'Change $name\'s monthly amount';
  }

  @override
  String planner_kind_EDIT_INCOME(String name) {
    return 'Change income $name';
  }

  @override
  String planner_kind_PAUSE_GOAL(String name) {
    return 'Pause goal $name';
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
  String get planner_lede => 'Try changes to your plan without touching your real budget.';

  @override
  String planner_limit(String count) {
    return 'You have $count scenarios. Delete one to add more.';
  }

  @override
  String planner_line_changesFrom(String amount, String month) {
    return 'Changes to $amount from $month.';
  }

  @override
  String get planner_line_debtGoesToo => 'Its debt\'s minimum goes too, in this scenario only.';

  @override
  String planner_line_editNamed(String name) {
    return 'Edit $name';
  }

  @override
  String get planner_line_noAmount => 'none';

  @override
  String get planner_line_none => 'Nothing this month.';

  @override
  String planner_line_pausedFrom(String month) {
    return 'Paused from $month.';
  }

  @override
  String planner_line_pausesFrom(String month) {
    return 'Pauses from $month.';
  }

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
  String get planner_listNote => 'Scenarios never change your real budget.';

  @override
  String get planner_mark_ADDED => 'Added';

  @override
  String get planner_mark_EDITED => 'Changed';

  @override
  String get planner_mark_REMOVED => 'Removed';

  @override
  String get planner_mark_STALE => 'Needs a look';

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
  String get planner_note_paid_off_debts_left_out =>
      'A debt your plan pays off before this month is left out, with its bill.';

  @override
  String get planner_phone_parts => 'Show what makes up Committed';

  @override
  String get planner_phone_partsHide => 'Hide the parts';

  @override
  String get planner_rename_done => 'Renamed.';

  @override
  String get planner_rename_title => 'Rename scenario';

  @override
  String planner_row_by(String name, String count) {
    return '$name · $count changes';
  }

  @override
  String planner_row_byOne(String name) {
    return '$name · 1 change';
  }

  @override
  String planner_row_changesMany(String count) {
    return '$count changes';
  }

  @override
  String get planner_row_changesOne => '1 change';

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
  String planner_row_needsLookChip(String count) {
    return '$count need a look';
  }

  @override
  String get planner_row_needsLookChipOne => '1 needs a look';

  @override
  String get planner_row_rename => 'Rename';

  @override
  String planner_row_renameNamed(String name) {
    return 'Rename $name';
  }

  @override
  String get planner_run_caption =>
      'What\'s left each month for the next 12 months, real and scenario';

  @override
  String get planner_run_chart => 'What\'s left each month, real and scenario';

  @override
  String get planner_run_coincident =>
      'Real and scenario are the same every month, so they are one line.';

  @override
  String planner_run_debtFree(String scenario, String real) {
    return 'Debt-free in $scenario. Without these changes, $real.';
  }

  @override
  String get planner_run_heading => 'Next 12 months';

  @override
  String get planner_run_month => 'Month';

  @override
  String planner_run_said_real(String first, String firstMonth, String last, String lastMonth) {
    return 'Real: $first left in $firstMonth, $last in $lastMonth.';
  }

  @override
  String planner_run_said_scenario(String first, String firstMonth, String last, String lastMonth) {
    return 'Scenario: $first left in $firstMonth, $last in $lastMonth.';
  }

  @override
  String get planner_run_showTable => 'Show as a table';

  @override
  String get planner_side_difference => 'Difference';

  @override
  String planner_side_differenceLess(String amount) {
    return '−$amount';
  }

  @override
  String planner_side_differenceMore(String amount) {
    return '+$amount';
  }

  @override
  String planner_side_differenceSame(String amount) {
    return '$amount';
  }

  @override
  String get planner_side_lessFree => 'less still free';

  @override
  String get planner_side_moreFree => 'more still free';

  @override
  String get planner_side_real => 'Real budget';

  @override
  String get planner_side_sameFree => 'No change';

  @override
  String get planner_side_scenario => 'This scenario';

  @override
  String get planner_side_stillFree => 'still free';

  @override
  String planner_status_TARGET_CHANGED(String name) {
    return '$name changed in your real plan. The scenario keeps its value.';
  }

  @override
  String planner_status_TARGET_GONE(String name) {
    return '$name is gone from your real plan.';
  }

  @override
  String get planner_status_UNREADABLE => 'Made by a newer version of Nightjar Budget.';

  @override
  String get planner_title => 'What if…';

  @override
  String get planner_viewer => 'You can look, not change.';

  @override
  String get preferences_about_heading => 'About';

  @override
  String get preferences_back => 'Back to Preferences';

  @override
  String get preferences_calendar => 'Calendar feed';

  @override
  String get preferences_calendarHint => 'Bills and paydays in your own calendar app.';

  @override
  String get preferences_cardReminderNames => 'Name the card in reminders';

  @override
  String get preferences_cardReminderNamesHint =>
      'Shows the card\'s name on your lock screen, never amounts. This phone only.';

  @override
  String get preferences_cardReminders => 'Card reminders';

  @override
  String get preferences_cardRemindersBlocked =>
      'Notifications are off for Nightjar Budget. Turn them on in your phone\'s settings.';

  @override
  String get preferences_cardRemindersHint =>
      'One reminder per card when charges sit unpaid for 5 days. This phone only.';

  @override
  String get preferences_currency => 'Show amounts in';

  @override
  String preferences_currencyHint(String currency) {
    return 'Your household uses $currency.';
  }

  @override
  String get preferences_devices => 'Signed-in devices';

  @override
  String get preferences_devicesOnlyThis => 'Only this browser';

  @override
  String get preferences_devicesReview => 'Review';

  @override
  String preferences_devicesSummary_many(String count) {
    return 'This browser and $count more';
  }

  @override
  String get preferences_devicesSummary_one => 'This browser and 1 more';

  @override
  String preferences_devicesSummaryPhone_many(String count) {
    return 'This phone and $count more';
  }

  @override
  String get preferences_devicesSummaryPhone_none => 'Only this phone';

  @override
  String get preferences_devicesSummaryPhone_one => 'This phone and 1 more';

  @override
  String get preferences_followDevice => 'Follow this device';

  @override
  String preferences_followHousehold(String currency) {
    return 'Follow the household ($currency)';
  }

  @override
  String preferences_lede(String name) {
    return 'Just for you, $name. Others in your household choose their own.';
  }

  @override
  String get preferences_locale => 'Language';

  @override
  String get preferences_localeHint => 'Dates and numbers follow it.';

  @override
  String get preferences_localeHintPhone =>
      'Saved with your membership. This app is English-only for now, whatever you choose.';

  @override
  String get preferences_look_heading => 'Look and language';

  @override
  String get preferences_password => 'Password';

  @override
  String get preferences_passwordChange => 'Change';

  @override
  String get preferences_privacy_heading => 'Privacy and sign-in';

  @override
  String get preferences_reminders_heading => 'Reminders and calendars';

  @override
  String get preferences_saved => 'Preferences saved.';

  @override
  String get preferences_signOut => 'Sign out';

  @override
  String get preferences_signOutHint => 'On this device only.';

  @override
  String get preferences_theme => 'Theme';

  @override
  String get preferences_theme_dark => 'Dark';

  @override
  String get preferences_theme_light => 'Light';

  @override
  String get preferences_theme_system => 'Match device';

  @override
  String get preferences_themeHint => 'Dark is easier at night.';

  @override
  String preferences_version(String version) {
    return 'Nightjar Budget $version';
  }

  @override
  String get preferences_yourData => 'Your data';

  @override
  String get preferences_yourDataHint => 'Stored on your server only.';

  @override
  String get privacy_hidden => 'Nightjar Budget is hidden while the app is in the background.';

  @override
  String reminders_cardBodyHiddenOne(String days) {
    return '1 card charge unpaid for $days days';
  }

  @override
  String reminders_cardBodyHiddenOther(String count, String days) {
    return '$count card charges unpaid for $days days';
  }

  @override
  String reminders_cardBodyNamedOne(String days) {
    return '1 charge unpaid for $days days';
  }

  @override
  String reminders_cardBodyNamedOther(String count, String days) {
    return '$count charges unpaid for $days days';
  }

  @override
  String get reminders_cardChannel => 'Card reminders';

  @override
  String reminders_cardSummaryBody(String count, String days) {
    return '$count cards have charges unpaid for $days days';
  }

  @override
  String get reminders_cardSummaryTitle => 'Time to pay your cards';

  @override
  String get reminders_cardTitleHidden => 'Time to pay a card';

  @override
  String reminders_cardTitleNamed(String card) {
    return 'Time to pay $card';
  }

  @override
  String get role_MEMBER => 'Member';

  @override
  String get role_MEMBER_description => 'can see and change the household\'s money';

  @override
  String get role_MEMBER_fact => 'Add, change and pay.';

  @override
  String get role_OWNER => 'Owner';

  @override
  String get role_OWNER_description => 'everything, including inviting and removing people';

  @override
  String get role_OWNER_fact => 'Everything, plus people.';

  @override
  String get role_VIEWER => 'Viewer';

  @override
  String get role_VIEWER_description => 'can see the household\'s money, but not change it';

  @override
  String get role_VIEWER_fact => 'Sees it all, changes nothing.';

  @override
  String get rules_add => 'Add a rule';

  @override
  String get rules_addTitle => 'Add a rule';

  @override
  String get rules_amountFrom => 'Amount from';

  @override
  String get rules_amountTo => 'Amount to';

  @override
  String get rules_anyAccount => 'Any account';

  @override
  String rules_applied(String count) {
    return 'Past rows filed: $count.';
  }

  @override
  String get rules_apply => 'Apply to past rows';

  @override
  String rules_applyAndMore(String count) {
    return 'And $count more.';
  }

  @override
  String get rules_applyConfirm => 'File them';

  @override
  String get rules_applyHeading => 'Apply to past rows?';

  @override
  String get rules_applyHint => 'Rows you already filed are never changed. You can undo this.';

  @override
  String rules_applyMessage(String count) {
    return 'Rows that still need a category and match this rule: $count.';
  }

  @override
  String rules_applyMore(String limit) {
    return 'Up to $limit are filed at a time. Run it again for the rest.';
  }

  @override
  String get rules_applyNone => 'No past rows that still need a category match this rule.';

  @override
  String rules_atLeast(String amount) {
    return 'Amounts of $amount or more';
  }

  @override
  String rules_atMost(String amount) {
    return 'Amounts up to $amount';
  }

  @override
  String get rules_back => 'Back';

  @override
  String get rules_bank_NONE => 'Never paired with another account, or asked about again.';

  @override
  String get rules_bank_OUTSIDE => 'Paid from an account Nightjar doesn\'t track.';

  @override
  String get rules_bank_askAgain => 'Ask again';

  @override
  String get rules_bank_askAgainHeading => 'Ask about this row again?';

  @override
  String get rules_bank_askAgainMessage =>
      'Nightjar tries to match it again, and asks in Needs you if it can\'t.';

  @override
  String get rules_bank_asked => 'It will be matched, and asked about, again.';

  @override
  String rules_bank_more(String count) {
    return '$count older answers are not shown here.';
  }

  @override
  String get rules_bank_noPayee => 'No payee';

  @override
  String rules_bank_row(String amount, String date, String account) {
    return '$amount · $date · $account';
  }

  @override
  String get rules_bankRowsNote =>
      'What you answered about a row from your bank. Ask again takes it back.';

  @override
  String rules_between(String from, String to) {
    return 'Amounts from $from to $to';
  }

  @override
  String get rules_bill_byCard => 'A card payment marks this bill, not this name.';

  @override
  String rules_bill_editLede(String bill) {
    return 'Rows that match it mark $bill paid, when the amount fits.';
  }

  @override
  String get rules_bill_editTitle => 'How it shows on your statement';

  @override
  String get rules_bill_gone =>
      'That name changed since this page loaded. Here it is as it stands now.';

  @override
  String get rules_bill_inactive => 'The bill isn\'t active, so this marks nothing paid.';

  @override
  String rules_bill_pays(String bill, String amount) {
    return 'Pays $bill: $amount';
  }

  @override
  String rules_bill_paysDown(String debt) {
    return 'Can log the payment on $debt too, paying it down.';
  }

  @override
  String rules_bill_paysRange(String bill, String from, String to) {
    return 'Pays $bill: $from to $to';
  }

  @override
  String get rules_bill_records => 'Records the row as the bill\'s payment.';

  @override
  String get rules_bill_remembered => 'Remembered from a payment.';

  @override
  String get rules_bill_rememberedEdit =>
      'Saving a change makes it a plain name, no longer a remembered payment.';

  @override
  String get rules_bill_removeHeading => 'Delete this name?';

  @override
  String rules_bill_removeMessage(String bill) {
    return 'Bills it already marked stay paid. New rows with this name won\'t mark $bill.';
  }

  @override
  String get rules_bill_removed => 'Name deleted.';

  @override
  String get rules_bill_saved => 'Name saved.';

  @override
  String get rules_billsNote => 'A row that matches marks its bill paid, when the amount fits.';

  @override
  String get rules_categoriesNote =>
      'Rules file and rename new rows from your bank and imported files.';

  @override
  String get rules_categoryArchived =>
      'Its category is archived, so it files nothing until you restore it.';

  @override
  String get rules_created => 'Rule added. It\'s tried first.';

  @override
  String get rules_edit => 'Edit';

  @override
  String get rules_editTitle => 'Edit rule';

  @override
  String get rules_emptyAll =>
      'Rules sort the rows your bank and your files bring in, on their own.';

  @override
  String get rules_emptyHeading => 'No rules yet';

  @override
  String get rules_emptyHow =>
      'Add one here, use Create a rule on a transaction, or remember shops in a check-in.';

  @override
  String get rules_emptyReadOnly => 'Ask an owner or member of your household to add one.';

  @override
  String get rules_fileUnder => 'File under';

  @override
  String rules_filesUnder(String category) {
    return 'Files under $category';
  }

  @override
  String get rules_formLede =>
      'Rules act on new rows from your bank and imported files. New rules are tried first.';

  @override
  String get rules_fromRow => 'Create a rule';

  @override
  String get rules_kind_CONTAINS => 'Payee contains';

  @override
  String get rules_kind_EXACT => 'Payee is exactly';

  @override
  String get rules_kind_STARTS_WITH => 'Payee starts with';

  @override
  String rules_lastRun(String date, String count) {
    return 'Filed past rows on $date: $count';
  }

  @override
  String get rules_lede =>
      'What Nightjar Budget does on its own with rows from your bank and imported files.';

  @override
  String get rules_manage => 'Manage rules';

  @override
  String get rules_matchLegend => 'Which rows';

  @override
  String get rules_matchText => 'Payee text';

  @override
  String get rules_matchTextHint => 'Capital letters don\'t matter.';

  @override
  String get rules_moreActions => 'More actions';

  @override
  String rules_moreActionsFor(String rule) {
    return 'More actions for $rule';
  }

  @override
  String get rules_moveDown => 'Move down';

  @override
  String get rules_moveUp => 'Move up';

  @override
  String get rules_movedGroup => 'Money moved to or from an investment';

  @override
  String rules_movesTo(String name) {
    return 'Files it as money moved with $name';
  }

  @override
  String get rules_noCategory => 'Don\'t change the category';

  @override
  String get rules_nothingToDo => 'Choose a category, a new payee name, or both.';

  @override
  String get rules_onlyIn => 'Only in this account';

  @override
  String rules_onlyInAccount(String account) {
    return 'Only in $account';
  }

  @override
  String get rules_orderNote =>
      'Rules are tried from the top. The first one that matches a row is used.';

  @override
  String get rules_rangeHint =>
      'Optional. The size of the amount, so a charge and its refund both count.';

  @override
  String rules_recent(String count, String days, String payee, String amount, String date) {
    return 'Matched $count rows in $days days. Latest: $payee, $amount, $date';
  }

  @override
  String rules_recentNone(String days) {
    return 'Nothing matched in the last $days days.';
  }

  @override
  String rules_recentOne(String days, String payee, String amount, String date) {
    return 'Matched 1 row in $days days: $payee, $amount, $date';
  }

  @override
  String get rules_remove => 'Delete';

  @override
  String get rules_removeHeading => 'Delete this rule?';

  @override
  String get rules_removeMessage =>
      'Rows it already filed keep their category. New rows won\'t be filed by it.';

  @override
  String get rules_removed => 'Rule deleted.';

  @override
  String get rules_renameHint =>
      'Optional. For example, \"SQ *BLUE BOTTLE 0412\" becomes \"Blue Bottle\".';

  @override
  String get rules_renameTo => 'Rename the payee to';

  @override
  String get rules_renamesTo => 'Renames it to';

  @override
  String get rules_section_bankRows => 'Bank rows';

  @override
  String get rules_section_bills => 'It pays a bill';

  @override
  String get rules_section_categorise => 'Give it a category';

  @override
  String get rules_title => 'Rules';

  @override
  String get rules_undo => 'Undo';

  @override
  String rules_undone(String count) {
    return 'Put back: $count.';
  }

  @override
  String rules_undoneSome(String restored, String left) {
    return 'Put back: $restored. Left as you changed them since: $left.';
  }

  @override
  String get rules_updated => 'Rule saved.';

  @override
  String get settings_title => 'Settings';

  @override
  String get setup_back => 'Back';

  @override
  String get setup_baseCurrency => 'Main currency';

  @override
  String get setup_baseCurrencyHint =>
      'Totals use this. Accounts can still be in other currencies.';

  @override
  String get setup_continue => 'Continue';

  @override
  String get setup_create => 'Create my household';

  @override
  String get setup_creating => 'Creating your household…';

  @override
  String get setup_email => 'Email address';

  @override
  String get setup_householdName => 'Household name';

  @override
  String get setup_name => 'Your name';

  @override
  String get setup_operatorNote =>
      'As operator you can see everything your household records. Invitees are told first.';

  @override
  String get setup_password => 'Password';

  @override
  String setup_passwordHint(String min) {
    return 'At least $min characters. A long phrase is stronger than a clever short one.';
  }

  @override
  String setup_step(String step, String total) {
    return 'Step $step of $total';
  }

  @override
  String get setup_step1 => 'Let\'s get you set up';

  @override
  String get setup_step2 => 'Name your household';

  @override
  String get setup_step2Lede => 'The people you budget with. You can invite them next.';

  @override
  String get setup_step3 => 'Ready when you are';

  @override
  String get setup_youOwn => 'You\'ll be its owner and this server\'s admin.';

  @override
  String get shell_addSpending => 'Add spending';

  @override
  String shell_checkInDue(String day) {
    return 'Due $day';
  }

  @override
  String get shell_close => 'Close menu';

  @override
  String get shell_everyWeek => 'Every week';

  @override
  String get shell_lookDark => 'Dark look';

  @override
  String get shell_lookLight => 'Light look';

  @override
  String shell_memberMenu(String name, String household) {
    return '$name, $household';
  }

  @override
  String shell_needsYouCount(String count) {
    return 'Needs you, $count';
  }

  @override
  String get shell_places => 'Places';

  @override
  String shell_tabs(String place) {
    return '$place pages';
  }

  @override
  String get signIn_footer => 'Your data stays on this server.';

  @override
  String get signIn_welcome => 'Welcome back';

  @override
  String signIn_where(String host) {
    return 'Sign in to Nightjar Budget on $host';
  }

  @override
  String get signOut_incomplete =>
      'This phone couldn\'t finish signing out. Try again, or remove Nightjar from the phone.';

  @override
  String get tab_accounts => 'Accounts';

  @override
  String get tab_admin => 'Admin';

  @override
  String get tab_assets => 'Things you own';

  @override
  String get tab_banks => 'Banks';

  @override
  String get tab_bills => 'Bills & income';

  @override
  String get tab_debtPlan => 'Debt plan';

  @override
  String get tab_goals => 'Goals';

  @override
  String get tab_household => 'Household';

  @override
  String get tab_insights => 'Insights';

  @override
  String get tab_netWorth => 'Net worth';

  @override
  String get tab_planner => 'What if…';

  @override
  String get tab_preferences => 'Preferences';

  @override
  String get tab_thisMonth => 'This month';

  @override
  String tags_count(String count) {
    return '$count transactions';
  }

  @override
  String get tags_countOne => '1 transaction';

  @override
  String get tags_deleteAction => 'Delete tag';

  @override
  String tags_deleteFor(String name) {
    return 'Delete $name';
  }

  @override
  String tags_deleteHeading(String name) {
    return 'Delete the tag $name?';
  }

  @override
  String tags_deleteMessage(String count) {
    return 'It comes off $count transactions. No money moves.';
  }

  @override
  String get tags_deleteMessageOne => 'It comes off 1 transaction. No money moves.';

  @override
  String get tags_deleted => 'Tag deleted. No money moved.';

  @override
  String get tags_empty => 'No tags yet. Add one when you record a transaction.';

  @override
  String get tags_heading => 'Tags';

  @override
  String get tags_lede => 'Labels you add to transactions. Changing them moves no money.';

  @override
  String get tags_merge => 'Merge into…';

  @override
  String get tags_mergeAction => 'Merge';

  @override
  String tags_mergeFor(String name) {
    return 'Merge $name into another tag';
  }

  @override
  String tags_mergeHint(String name) {
    return 'Its transactions move to that tag, and $name goes.';
  }

  @override
  String tags_mergeInstead(String name) {
    return 'Merge into $name instead';
  }

  @override
  String get tags_mergeInto => 'Into';

  @override
  String tags_mergeTitle(String name) {
    return 'Merge $name into…';
  }

  @override
  String get tags_merged => 'Tags merged.';

  @override
  String get tags_name => 'Name';

  @override
  String get tags_noOther => 'There\'s no other tag to merge into.';

  @override
  String tags_phone_mergeConfirm(String from, String into) {
    return 'Merge $from into $into?';
  }

  @override
  String get tags_rename => 'Rename';

  @override
  String tags_renameFor(String name) {
    return 'Rename $name';
  }

  @override
  String tags_renameTitle(String name) {
    return 'Rename $name';
  }

  @override
  String get tags_renamed => 'Tag renamed.';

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
      'The amount reverts to the row before it. Recorded payments are untouched.';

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
      'The terms revert to the row before it. Logged payments are untouched.';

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
  String get title_bills => 'Bills & income';

  @override
  String get title_calendar => 'Calendar feed';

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
  String get title_envelopes => 'Budget';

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
  String get title_logs => 'Logs';

  @override
  String get title_netWorth => 'Net worth';

  @override
  String get title_notifications => 'Notifications';

  @override
  String get title_planner => 'What if…';

  @override
  String get title_preferences => 'Preferences';

  @override
  String get title_rules => 'Rules';

  @override
  String get title_scenario => 'Scenario';

  @override
  String get title_setup => 'Set up';

  @override
  String get title_systemHealth => 'System health';

  @override
  String get title_transactions => 'Transactions';

  @override
  String get title_whatsNew => 'What\'s new';

  @override
  String get transactions_account => 'Account';

  @override
  String get transactions_accountFixedHint =>
      'A transaction stays in its account. To move it, delete and re-record it.';

  @override
  String transactions_actionsFor(String name) {
    return 'Actions for $name';
  }

  @override
  String get transactions_actionsHint => 'Double tap for actions';

  @override
  String get transactions_actionsTapHint => 'open actions';

  @override
  String get transactions_add_change => 'Change';

  @override
  String transactions_add_envelopeLeft(String name, String amount) {
    return '$name · $amount left';
  }

  @override
  String get transactions_add_from => 'From?';

  @override
  String get transactions_add_howMuch => 'How much?';

  @override
  String get transactions_add_into => 'Into';

  @override
  String get transactions_add_lastUsed => 'Last one you used';

  @override
  String get transactions_add_more => 'Category, note, tags or split';

  @override
  String get transactions_add_none => 'None';

  @override
  String get transactions_add_paidWith => 'Paid with';

  @override
  String transactions_add_suggestedBill(String name) {
    return 'Pays the $name bill · Suggested';
  }

  @override
  String transactions_add_suggestedIncome(String name) {
    return '$name paycheck · Suggested';
  }

  @override
  String get transactions_add_when => 'When';

  @override
  String get transactions_add_where => 'Where?';

  @override
  String get transactions_add_whichEnvelope => 'Which envelope?';

  @override
  String get transactions_addSpending => 'Add spending';

  @override
  String get transactions_allAccounts => 'All accounts';

  @override
  String get transactions_allCategories => 'All categories';

  @override
  String get transactions_allTags => 'All tags';

  @override
  String get transactions_amount => 'Amount';

  @override
  String transactions_amountHint(String currency) {
    return 'In $currency, the currency of the account you chose.';
  }

  @override
  String transactions_amountLockedByDebt(String debt) {
    return 'A payment on $debt counts this. Change the amount on $debt.';
  }

  @override
  String get transactions_balanceCorrection => 'Balance correction';

  @override
  String get transactions_balanceCorrectionHint =>
      'Made the balance match the bank. Not income or spending.';

  @override
  String transactions_balanceOf(String account) {
    return '$account balance';
  }

  @override
  String get transactions_betweenAccounts => 'Between your accounts';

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
  String get transactions_chip_alreadyTyped => 'Already typed this?';

  @override
  String transactions_chip_envelope(String name) {
    return '$name envelope';
  }

  @override
  String transactions_chip_isItBill(String name) {
    return 'Is it the $name bill?';
  }

  @override
  String transactions_chip_paidBill(String name) {
    return 'Paid $name bill';
  }

  @override
  String transactions_chip_paidDebt(String name) {
    return 'Paid $name';
  }

  @override
  String transactions_chip_received(String name) {
    return '$name received';
  }

  @override
  String transactions_chip_savedFor(String name) {
    return 'Saved for $name';
  }

  @override
  String transactions_chip_setAside(String name) {
    return 'Set aside for $name';
  }

  @override
  String transactions_chip_split(String names) {
    return 'Split: $names';
  }

  @override
  String transactions_chip_splitMore(String names, String count) {
    return 'Split: $names +$count';
  }

  @override
  String get transactions_chip_whichAccount => 'Which account paid this?';

  @override
  String get transactions_chip_whichBill => 'Which bill is it?';

  @override
  String get transactions_chooseCategory => 'Choose a category';

  @override
  String get transactions_chooseEnvelope => 'Choose an envelope';

  @override
  String get transactions_clearFilters => 'Clear filters';

  @override
  String get transactions_created => 'Transaction recorded.';

  @override
  String get transactions_createdLinked => 'Transaction recorded and linked.';

  @override
  String get transactions_createdLinkedAlreadyLogged =>
      'Transaction recorded and linked. The loan already has this payment.';

  @override
  String get transactions_createdLinkedAsked =>
      'Transaction recorded and linked. We\'ll ask you in Needs you about the loan.';

  @override
  String get transactions_date => 'Date';

  @override
  String transactions_dayHeading(String word, String date) {
    return '$word · $date';
  }

  @override
  String get transactions_dayTotal => 'Total for the day';

  @override
  String transactions_deleteAlsoMove(String amount, String account) {
    return 'This also removes the $amount move from $account.';
  }

  @override
  String get transactions_deleteHeading => 'Delete this transaction?';

  @override
  String get transactions_deleteMessage =>
      'Your account balance goes back to what it was. This can\'t be undone.';

  @override
  String transactions_deleteUnlinksMove(String account) {
    return 'This unlinks the bank\'s transfer from $account.';
  }

  @override
  String get transactions_deleted => 'Transaction deleted.';

  @override
  String get transactions_direction => 'Which way did the money go?';

  @override
  String get transactions_directionIn => 'Money in';

  @override
  String get transactions_directionOut => 'Money out';

  @override
  String get transactions_duplicateLede => 'These look like the same payment.';

  @override
  String transactions_duplicateRow(String date, String payee, String amount) {
    return '$date, $payee, $amount';
  }

  @override
  String get transactions_duplicateSaveAnyway => 'Save anyway';

  @override
  String get transactions_duplicateTitle => 'Already recorded?';

  @override
  String get transactions_edit_changeAnyway => 'Change it anyway';

  @override
  String transactions_edit_locked(String label, String value) {
    return '$label: $value';
  }

  @override
  String get transactions_edit_syncedNote => 'The amount, date and account come from your bank.';

  @override
  String get transactions_editTitle => 'Edit transaction';

  @override
  String get transactions_emptyBody =>
      'Nothing recorded yet. Add what you\'ve spent to make balances meaningful.';

  @override
  String get transactions_emptyLede =>
      'Add what you spend as it happens, or let your bank fill it in.';

  @override
  String get transactions_emptyReadOnly =>
      'Ask an owner or member of your household to record some.';

  @override
  String get transactions_emptyTitle => 'Nothing here yet';

  @override
  String transactions_endSince(String date) {
    return 'That\'s everything since $date.';
  }

  @override
  String get transactions_envelope => 'Envelope';

  @override
  String get transactions_envelopeHint =>
      'Counts this spending against one of that month\'s envelopes.';

  @override
  String get transactions_filter_anyTime => 'Any time';

  @override
  String get transactions_filter_byHand => 'Typed by hand';

  @override
  String get transactions_filter_fromBank => 'From your bank';

  @override
  String get transactions_filter_month => 'Month';

  @override
  String get transactions_filter_more => 'More';

  @override
  String transactions_filter_needsCategory(String count) {
    return 'Needs a category · $count';
  }

  @override
  String get transactions_filter_onePayee => 'One payee';

  @override
  String get transactions_filterButton => 'Filter';

  @override
  String get transactions_filtersLabel => 'Narrow the list';

  @override
  String get transactions_from => 'From';

  @override
  String get transactions_goToAccounts => 'Go to accounts';

  @override
  String get transactions_importFile => 'Import a file';

  @override
  String get transactions_lede => 'Everything that moved in your accounts, newest first.';

  @override
  String get transactions_linkBank => 'Link a bank';

  @override
  String get transactions_loadFailed => 'Couldn\'t load your transactions.';

  @override
  String get transactions_markCleared => 'Mark cleared';

  @override
  String get transactions_markClearedDone => 'Marked as cleared.';

  @override
  String transactions_markClearedFor(String payee) {
    return 'Mark $payee cleared';
  }

  @override
  String get transactions_matchedByOwl => 'Matched by Nightjar Budget';

  @override
  String transactions_minus(String amount) {
    return 'minus $amount';
  }

  @override
  String get transactions_moreActions => 'More actions';

  @override
  String get transactions_moved => 'moved';

  @override
  String transactions_movedFrom(String name) {
    return 'Moved from $name';
  }

  @override
  String transactions_movedTo(String name) {
    return 'Moved to $name';
  }

  @override
  String get transactions_needsCategory => 'Needs a category';

  @override
  String get transactions_needsCategoryFilter => 'Needs a category';

  @override
  String get transactions_newFromBank_chip => 'New';

  @override
  String get transactions_newFromBank_filter => 'New from your bank';

  @override
  String get transactions_newFromBank_said => 'New from your bank';

  @override
  String get transactions_noAccountsBody =>
      'A transaction has to go somewhere, so add an account first.';

  @override
  String get transactions_noEnvelope => 'No envelope';

  @override
  String get transactions_noPayee => 'No payee';

  @override
  String get transactions_note => 'Note';

  @override
  String get transactions_noteHint => 'Optional.';

  @override
  String get transactions_nothingMatches => 'Nothing matches these filters.';

  @override
  String get transactions_owl_body =>
      'Pick one. Nightjar Budget can remember the shop for next time.';

  @override
  String get transactions_owl_show => 'Show them';

  @override
  String transactions_owl_title(String count) {
    return '$count transactions need a category';
  }

  @override
  String get transactions_owl_titleOne => '1 transaction needs a category';

  @override
  String get transactions_pair => 'This is a transfer…';

  @override
  String get transactions_panel_back => 'Back';

  @override
  String get transactions_panel_byHand => 'Typed by hand.';

  @override
  String get transactions_panel_chooseEnvelope => 'Choose an envelope';

  @override
  String get transactions_panel_close => 'Close details';

  @override
  String transactions_panel_envelopeLeft(String name, String amount) {
    return '$name has $amount left';
  }

  @override
  String get transactions_panel_extras => 'Split, tags or a note';

  @override
  String get transactions_panel_label => 'Transaction details';

  @override
  String transactions_panel_looksLike(String name, String date) {
    return 'Looks like $name, due $date';
  }

  @override
  String get transactions_panel_match => 'Match to a bill or debt';

  @override
  String get transactions_panel_matchIncome => 'Match to a paycheck';

  @override
  String transactions_panel_maybePaycheck(String name, String date) {
    return 'Maybe $name, $date';
  }

  @override
  String transactions_panel_maybePaycheckReceived(String name, String date) {
    return 'Maybe $name, $date (received)';
  }

  @override
  String get transactions_panel_more => 'More for this row';

  @override
  String get transactions_panel_nothingDue => 'Nothing due near this date';

  @override
  String get transactions_panel_nothingExpected => 'No paychecks near this date';

  @override
  String get transactions_panel_optional => 'Optional';

  @override
  String get transactions_panel_other => 'Other…';

  @override
  String transactions_panel_parts(String count) {
    return '$count parts';
  }

  @override
  String get transactions_panel_putInEnvelope => 'Put in an envelope';

  @override
  String get transactions_panel_stillPending =>
      'Still pending. The amount may change when it clears.';

  @override
  String transactions_panel_syncedFrom(String bank) {
    return 'Synced from $bank.';
  }

  @override
  String transactions_panel_syncedOn(String bank, String date, String time) {
    return 'Synced from $bank · checked $date at $time.';
  }

  @override
  String transactions_panel_syncedToday(String bank, String time) {
    return 'Synced from $bank · checked today at $time.';
  }

  @override
  String transactions_panel_tags(String count) {
    return '$count tags';
  }

  @override
  String get transactions_panel_tagsOne => '1 tag';

  @override
  String get transactions_panel_transferBox => 'Money moved between your own accounts.';

  @override
  String transactions_panel_waitingAsk(String date) {
    return 'If nothing matches within 5 days, it asks you on $date.';
  }

  @override
  String get transactions_panel_waitingHow =>
      'Nightjar Budget pairs it on its own when the payment leaving your bank account syncs.';

  @override
  String get transactions_panel_whatWasIt => 'What was it?';

  @override
  String get transactions_panel_yourBank => 'your bank';

  @override
  String get transactions_paycheck => 'Paycheck';

  @override
  String get transactions_payee => 'Who it was with';

  @override
  String get transactions_payeeHint =>
      'Optional. Start typing and we\'ll suggest ones you\'ve used before.';

  @override
  String get transactions_paysBill => 'Pays a bill';

  @override
  String transactions_phone_tagChosen(String name) {
    return 'Tag: $name';
  }

  @override
  String get transactions_phone_tagSuggestions => 'Your tags';

  @override
  String get transactions_planBillHint => 'Optional. Marks that bill paid with this payment.';

  @override
  String transactions_planBillOption(String name, String date, String amount) {
    return '$name, due $date, $amount';
  }

  @override
  String get transactions_planIncomeHint => 'Optional. Marks that paycheck received.';

  @override
  String transactions_planIncomeOption(String name, String date, String amount) {
    return '$name, $date, $amount';
  }

  @override
  String transactions_planIncomeOptionReceived(String name, String date, String amount) {
    return '$name, $date, $amount, received, no deposit';
  }

  @override
  String get transactions_planLater => 'You can also link it later from the transaction.';

  @override
  String get transactions_planNone => 'Not linked';

  @override
  String get transactions_planNoneNear => 'No bills due within a week of this date';

  @override
  String get transactions_planNoneNearIncome => 'No paychecks expected within a week of this date';

  @override
  String transactions_plus(String amount) {
    return 'plus $amount';
  }

  @override
  String get transactions_putInEnvelope => 'Put in envelope';

  @override
  String get transactions_putInEnvelopeDone => 'Put in the envelope.';

  @override
  String transactions_putInEnvelopeLede(String amount, String payee) {
    return 'Count $amount at $payee against a month\'s envelope. The account isn\'t touched.';
  }

  @override
  String get transactions_putInEnvelopeNone =>
      'That month has no open envelopes. Add one on Envelopes first.';

  @override
  String get transactions_readOnlyRow =>
      'Your role in this household can read transactions but not change them.';

  @override
  String transactions_rowSaid(String payee, String amount, String chip, String date) {
    return '$payee, $amount, $chip, $date';
  }

  @override
  String transactions_rowSaidPlain(String payee, String amount, String date) {
    return '$payee, $amount, $date';
  }

  @override
  String get transactions_search => 'Search';

  @override
  String get transactions_searchPlaceholder => 'Search payees and notes';

  @override
  String transactions_showMonth(String month) {
    return 'Show $month';
  }

  @override
  String get transactions_showMore => 'Show more';

  @override
  String get transactions_split => 'Split into two rows';

  @override
  String get transactions_splitAddLine => 'Add a line';

  @override
  String get transactions_splitAddsUp => 'Adds up';

  @override
  String transactions_splitAmount(String n) {
    return 'Amount $n';
  }

  @override
  String transactions_splitCategory(String n) {
    return 'Category $n';
  }

  @override
  String get transactions_splitHint => 'Amounts without a sign. They add up to the total.';

  @override
  String get transactions_splitLeft => 'Left to split';

  @override
  String get transactions_splitLegend => 'Split across categories';

  @override
  String transactions_splitMaxLines(String max) {
    return '$max lines is the most.';
  }

  @override
  String get transactions_splitRemove => 'Remove';

  @override
  String transactions_splitRemoveLine(String n) {
    return 'Remove line $n';
  }

  @override
  String get transactions_splitStart => 'Split';

  @override
  String get transactions_splitStop => 'Don\'t split';

  @override
  String get transactions_splitUnknown => 'Left to split: check the amounts.';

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
  String transactions_sync_failing(String banks, String date) {
    return 'Couldn\'t reach $banks since $date.';
  }

  @override
  String transactions_sync_failingNever(String banks) {
    return 'Couldn\'t reach $banks yet.';
  }

  @override
  String transactions_sync_never(String banks) {
    return 'Not synced yet · $banks';
  }

  @override
  String transactions_sync_on(String date, String time, String banks) {
    return 'Synced $date at $time · $banks';
  }

  @override
  String transactions_sync_quiet(String banks, String date) {
    return '$banks hasn\'t sent anything new since $date.';
  }

  @override
  String transactions_sync_quietMany(String banks, String date) {
    return '$banks haven\'t sent anything new since $date.';
  }

  @override
  String get transactions_sync_see => 'See Bank connections';

  @override
  String transactions_sync_today(String time, String banks) {
    return 'Synced today at $time · $banks';
  }

  @override
  String get transactions_tagFilter => 'Tag';

  @override
  String transactions_tagLimit(String max) {
    return 'Up to $max tags on a transaction.';
  }

  @override
  String get transactions_tagMixedCurrencies => 'No tag total — these mix currencies.';

  @override
  String transactions_tagRemove(String name) {
    return 'Remove tag $name';
  }

  @override
  String transactions_tagTooLong(String length) {
    return 'A tag is 1 to $length characters.';
  }

  @override
  String transactions_tagTotal(String name) {
    return 'Tagged $name, all pages:';
  }

  @override
  String get transactions_tags => 'Tags';

  @override
  String get transactions_tagsChosen => 'Tags on this transaction';

  @override
  String transactions_tagsHint(String max) {
    return 'Press Enter or a comma to add one. Up to $max.';
  }

  @override
  String get transactions_title => 'Transactions';

  @override
  String get transactions_to => 'To';

  @override
  String get transactions_today => 'Today';

  @override
  String get transactions_transferIn => 'Transfer in';

  @override
  String get transactions_transferOut => 'Transfer out';

  @override
  String get transactions_transferPairOnly =>
      'Both halves of a transfer change together, so this row can\'t be edited on its own.';

  @override
  String transactions_transferPath(String from, String to) {
    return '$from → $to';
  }

  @override
  String get transactions_updated => 'Transaction saved.';

  @override
  String get transactions_updatedLinked => 'Transaction saved and linked.';

  @override
  String get transactions_updatedLinkedAlreadyLogged =>
      'Transaction saved and linked. The loan already has this payment.';

  @override
  String get transactions_updatedLinkedAsked =>
      'Transaction saved and linked. We\'ll ask you in Needs you about the loan.';

  @override
  String get transactions_yesterday => 'Yesterday';

  @override
  String transfers_accountsFixed(String from, String to) {
    return '$from → $to';
  }

  @override
  String get transfers_accountsFixedHint =>
      'A transfer stays between its two accounts. To change them, delete and re-make it.';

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
    return 'In $currency, the currency of the account it leaves. No minus sign.';
  }

  @override
  String get transfers_amountHintNoAccount =>
      'Choose the account it leaves and we\'ll tell you which currency this is in.';

  @override
  String get transfers_amountReceived => 'Amount that arrived';

  @override
  String transfers_amountReceivedHint(String received) {
    return 'Different currencies, so only your statement knows what arrived. Copy it, in $received.';
  }

  @override
  String get transfers_cardPaymentNote =>
      'A card payment settles purchases already counted as spending, so it has no category.';

  @override
  String get transfers_chooseAccount => 'Choose an account';

  @override
  String get transfers_countsToward => 'Counts toward a goal';

  @override
  String get transfers_countsTowardHint =>
      'What arrives is set aside for that goal too. Only same-currency goals are offered.';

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
      'Changes apply to both halves, so the two accounts stay in step.';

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
      'Amounts divided, for reference only. Not your bank\'s rate, and not used anywhere.';

  @override
  String transfers_legDates(String from, String to) {
    return 'The halves are dated $from and $to. A date saved here moves both.';
  }

  @override
  String get transfers_legNotes =>
      'The halves have different notes. A note saved here replaces both.';

  @override
  String get transfers_move => 'Move money';

  @override
  String get transfers_noCategoryNote =>
      'A transfer between your own accounts isn\'t spending or income, so it has no category.';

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
      'The authority this server was trusted through is no longer on this phone:';

  @override
  String trust_missingHelp(String action) {
    return 'Connections fail until it\'s installed again, or you use “$action” below.';
  }

  @override
  String get trust_through => 'Trusted through a certificate authority installed on this phone:';

  @override
  String get trust_throughUnnamed =>
      'Trusted via an unnamed authority on this phone. Fingerprint begins:';

  @override
  String get validation_amount => 'Enter an amount using digits and a dot, like 1250.00 or -400.';

  @override
  String get validation_currency => 'Enter a three-letter currency code.';

  @override
  String get validation_email => 'Enter a valid email address.';

  @override
  String get validation_issuerUrl =>
      'Enter the provider\'s address, starting https:// (http:// only on this machine).';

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
  String get whatsNew_lede => 'What changed in each version of Nightjar Budget.';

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
