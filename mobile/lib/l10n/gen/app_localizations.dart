import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter/widgets.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:intl/intl.dart' as intl;

import 'app_localizations_en.dart';

// ignore_for_file: type=lint

/// Callers can lookup localized strings with an instance of AppLocalizations
/// returned by `AppLocalizations.of(context)`.
///
/// Applications need to include `AppLocalizations.delegate()` in their app's
/// `localizationDelegates` list, and the locales they support in the app's
/// `supportedLocales` list. For example:
///
/// ```dart
/// import 'gen/app_localizations.dart';
///
/// return MaterialApp(
///   localizationsDelegates: AppLocalizations.localizationsDelegates,
///   supportedLocales: AppLocalizations.supportedLocales,
///   home: MyApplicationHome(),
/// );
/// ```
///
/// ## Update pubspec.yaml
///
/// Please make sure to update your pubspec.yaml to include the following
/// packages:
///
/// ```yaml
/// dependencies:
///   # Internationalization support.
///   flutter_localizations:
///     sdk: flutter
///   intl: any # Use the pinned version from flutter_localizations
///
///   # Rest of dependencies
/// ```
///
/// ## iOS Applications
///
/// iOS applications define key application metadata, including supported
/// locales, in an Info.plist file that is built into the application bundle.
/// To configure the locales supported by your app, you’ll need to edit this
/// file.
///
/// First, open your project’s ios/Runner.xcworkspace Xcode workspace file.
/// Then, in the Project Navigator, open the Info.plist file under the Runner
/// project’s Runner folder.
///
/// Next, select the Information Property List item, select Add Item from the
/// Editor menu, then select Localizations from the pop-up menu.
///
/// Select and expand the newly-created Localizations item then, for each
/// locale your application supports, add a new item and select the locale
/// you wish to add from the pop-up menu in the Value field. This list should
/// be consistent with the languages listed in the AppLocalizations.supportedLocales
/// property.
abstract class AppLocalizations {
  AppLocalizations(String locale) : localeName = intl.Intl.canonicalizedLocale(locale.toString());

  final String localeName;

  static AppLocalizations of(BuildContext context) {
    return Localizations.of<AppLocalizations>(context, AppLocalizations)!;
  }

  static const LocalizationsDelegate<AppLocalizations> delegate = _AppLocalizationsDelegate();

  /// A list of this localizations delegate along with the default localizations
  /// delegates.
  ///
  /// Returns a list of localizations delegates containing this delegate along with
  /// GlobalMaterialLocalizations.delegate, GlobalCupertinoLocalizations.delegate,
  /// and GlobalWidgetsLocalizations.delegate.
  ///
  /// Additional delegates can be added by appending to this list in
  /// MaterialApp. This list does not have to be used at all if a custom list
  /// of delegates is preferred or required.
  static const List<LocalizationsDelegate<dynamic>> localizationsDelegates =
      <LocalizationsDelegate<dynamic>>[
        delegate,
        GlobalMaterialLocalizations.delegate,
        GlobalCupertinoLocalizations.delegate,
        GlobalWidgetsLocalizations.delegate,
      ];

  /// A list of this localizations delegate's supported locales.
  static const List<Locale> supportedLocales = <Locale>[Locale('en')];

  /// Web en.json "accounts.activeTag".
  ///
  /// In en, this message translates to:
  /// **'In use'**
  String get accounts_activeTag;

  /// Web en.json "accounts.add".
  ///
  /// In en, this message translates to:
  /// **'Add an account'**
  String get accounts_add;

  /// Web en.json "accounts.addTitle".
  ///
  /// In en, this message translates to:
  /// **'Add an account'**
  String get accounts_addTitle;

  /// Web en.json "accounts.added".
  ///
  /// In en, this message translates to:
  /// **'Account added.'**
  String get accounts_added;

  /// Web en.json "accounts.apr".
  ///
  /// In en, this message translates to:
  /// **'APR (%)'**
  String get accounts_apr;

  /// Web en.json "accounts.archive".
  ///
  /// In en, this message translates to:
  /// **'Archive'**
  String get accounts_archive;

  /// Web en.json "accounts.archiveHeading".
  ///
  /// In en, this message translates to:
  /// **'Archive {name}?'**
  String accounts_archiveHeading(String name);

  /// Web en.json "accounts.archiveMessage".
  ///
  /// In en, this message translates to:
  /// **'History is kept, but it leaves lists and the subtotal. You can restore it.'**
  String get accounts_archiveMessage;

  /// Mobile only (l10n/mobile.en.json "accounts.archiveMessagePhone").
  ///
  /// In en, this message translates to:
  /// **'History is kept, but it leaves lists. You can restore it.'**
  String get accounts_archiveMessagePhone;

  /// Web en.json "accounts.archivedHeading".
  ///
  /// In en, this message translates to:
  /// **'Archived'**
  String get accounts_archivedHeading;

  /// Web en.json "accounts.archivedNote".
  ///
  /// In en, this message translates to:
  /// **'These keep their history and take no new transactions.'**
  String get accounts_archivedNote;

  /// Web en.json "accounts.archivedNoteWritable".
  ///
  /// In en, this message translates to:
  /// **'These keep their history and take no new transactions. Bring one back at any time.'**
  String get accounts_archivedNoteWritable;

  /// Web en.json "accounts.archivedNotice".
  ///
  /// In en, this message translates to:
  /// **'That account has been archived.'**
  String get accounts_archivedNotice;

  /// Web en.json "accounts.archivedTag".
  ///
  /// In en, this message translates to:
  /// **'Archived'**
  String get accounts_archivedTag;

  /// Web en.json "accounts.cardTerms".
  ///
  /// In en, this message translates to:
  /// **'Card terms'**
  String get accounts_cardTerms;

  /// Web en.json "accounts.cardTermsHint".
  ///
  /// In en, this message translates to:
  /// **'All optional. With a limit, the card\'s page shows how much of it you\'re using.'**
  String get accounts_cardTermsHint;

  /// Web en.json "accounts.cards.apr".
  ///
  /// In en, this message translates to:
  /// **'{apr}% APR'**
  String accounts_cards_apr(String apr);

  /// Web en.json "accounts.cards.dueOn".
  ///
  /// In en, this message translates to:
  /// **'Due on day {day}'**
  String accounts_cards_dueOn(String day);

  /// Web en.json "accounts.conflictBody".
  ///
  /// In en, this message translates to:
  /// **'Nothing you typed has been saved. This is what the account says now:'**
  String get accounts_conflictBody;

  /// Web en.json "accounts.conflictField".
  ///
  /// In en, this message translates to:
  /// **'{field}: {value}'**
  String accounts_conflictField(String field, String value);

  /// Web en.json "accounts.conflictOverwrite".
  ///
  /// In en, this message translates to:
  /// **'Keep mine and save'**
  String get accounts_conflictOverwrite;

  /// Web en.json "accounts.conflictTitle".
  ///
  /// In en, this message translates to:
  /// **'Somebody else saved first'**
  String get accounts_conflictTitle;

  /// Web en.json "accounts.conflictUseLatest".
  ///
  /// In en, this message translates to:
  /// **'Use theirs'**
  String get accounts_conflictUseLatest;

  /// Web en.json "accounts.correctBalance".
  ///
  /// In en, this message translates to:
  /// **'Correct balance'**
  String get accounts_correctBalance;

  /// Web en.json "accounts.correctBalance.asOf".
  ///
  /// In en, this message translates to:
  /// **'On this date'**
  String get accounts_correctBalance_asOf;

  /// Web en.json "accounts.correctBalance.difference".
  ///
  /// In en, this message translates to:
  /// **'Correction: {amount}'**
  String accounts_correctBalance_difference(String amount);

  /// Web en.json "accounts.correctBalance.have".
  ///
  /// In en, this message translates to:
  /// **'Nightjar Budget has {amount}'**
  String accounts_correctBalance_have(String amount);

  /// Web en.json "accounts.correctBalance.haveInCredit".
  ///
  /// In en, this message translates to:
  /// **'Nightjar Budget has {amount} in credit'**
  String accounts_correctBalance_haveInCredit(String amount);

  /// Web en.json "accounts.correctBalance.haveOwed".
  ///
  /// In en, this message translates to:
  /// **'Nightjar Budget has {amount} owed'**
  String accounts_correctBalance_haveOwed(String amount);

  /// Web en.json "accounts.correctBalance.heading".
  ///
  /// In en, this message translates to:
  /// **'Correct the balance of {name}'**
  String accounts_correctBalance_heading(String name);

  /// Web en.json "accounts.correctBalance.later".
  ///
  /// In en, this message translates to:
  /// **'Entries after {date} still count. Today\'s balance will be {amount}.'**
  String accounts_correctBalance_later(String date, String amount);

  /// Web en.json "accounts.correctBalance.laterInCredit".
  ///
  /// In en, this message translates to:
  /// **'Entries after {date} still count. Today it will be {amount} in credit.'**
  String accounts_correctBalance_laterInCredit(String date, String amount);

  /// Web en.json "accounts.correctBalance.laterOwed".
  ///
  /// In en, this message translates to:
  /// **'Entries after {date} still count. Today it will owe {amount}.'**
  String accounts_correctBalance_laterOwed(String date, String amount);

  /// Web en.json "accounts.correctBalance.lede".
  ///
  /// In en, this message translates to:
  /// **'Type what your bank says. One correction is added so it matches.'**
  String get accounts_correctBalance_lede;

  /// Web en.json "accounts.correctBalance.lessOwed".
  ///
  /// In en, this message translates to:
  /// **'Correction: {amount} less owed'**
  String accounts_correctBalance_lessOwed(String amount);

  /// Web en.json "accounts.correctBalance.matches".
  ///
  /// In en, this message translates to:
  /// **'Already matches. Nothing to correct.'**
  String get accounts_correctBalance_matches;

  /// Web en.json "accounts.correctBalance.moreOwed".
  ///
  /// In en, this message translates to:
  /// **'Correction: {amount} more owed'**
  String accounts_correctBalance_moreOwed(String amount);

  /// Web en.json "accounts.correctBalance.note".
  ///
  /// In en, this message translates to:
  /// **'Note (optional)'**
  String get accounts_correctBalance_note;

  /// Web en.json "accounts.correctBalance.owed".
  ///
  /// In en, this message translates to:
  /// **'Owed at the bank'**
  String get accounts_correctBalance_owed;

  /// Web en.json "accounts.correctBalance.save".
  ///
  /// In en, this message translates to:
  /// **'Correct balance'**
  String get accounts_correctBalance_save;

  /// Web en.json "accounts.correctBalance.saved".
  ///
  /// In en, this message translates to:
  /// **'Balance corrected. Delete the correction in Transactions to undo.'**
  String get accounts_correctBalance_saved;

  /// Web en.json "accounts.correctBalance.stated".
  ///
  /// In en, this message translates to:
  /// **'Balance at the bank'**
  String get accounts_correctBalance_stated;

  /// Web en.json "accounts.creditLimit".
  ///
  /// In en, this message translates to:
  /// **'Credit limit'**
  String get accounts_creditLimit;

  /// Web en.json "accounts.currency".
  ///
  /// In en, this message translates to:
  /// **'Currency'**
  String get accounts_currency;

  /// Web en.json "accounts.currencyCard.across".
  ///
  /// In en, this message translates to:
  /// **'Across {count} accounts.'**
  String accounts_currencyCard_across(String count);

  /// Web en.json "accounts.currencyCard.acrossOne".
  ///
  /// In en, this message translates to:
  /// **'Across 1 account.'**
  String get accounts_currencyCard_acrossOne;

  /// Web en.json "accounts.currencyCard.apartMany".
  ///
  /// In en, this message translates to:
  /// **'{count} accounts in other currencies are kept apart.'**
  String accounts_currencyCard_apartMany(String count);

  /// Web en.json "accounts.currencyCard.apartOne".
  ///
  /// In en, this message translates to:
  /// **'{name} is in another currency, so it\'s kept apart.'**
  String accounts_currencyCard_apartOne(String name);

  /// Web en.json "accounts.currencyCard.heading".
  ///
  /// In en, this message translates to:
  /// **'Accounts in {currency}'**
  String accounts_currencyCard_heading(String currency);

  /// Web en.json "accounts.currencyCard.netWorth".
  ///
  /// In en, this message translates to:
  /// **'Net worth, with what you own and owe'**
  String get accounts_currencyCard_netWorth;

  /// Web en.json "accounts.currencyHint".
  ///
  /// In en, this message translates to:
  /// **'The currency this account is held in. Nothing is ever converted behind your back.'**
  String get accounts_currencyHint;

  /// Web en.json "accounts.currencyLocked".
  ///
  /// In en, this message translates to:
  /// **'Currency can\'t change once there are transactions; amounts would change meaning.'**
  String get accounts_currencyLocked;

  /// Web en.json "accounts.dayHint".
  ///
  /// In en, this message translates to:
  /// **'Days of the month, 1 to 31. A day a month doesn\'t have means its last day.'**
  String get accounts_dayHint;

  /// Web en.json "accounts.delete".
  ///
  /// In en, this message translates to:
  /// **'Delete'**
  String get accounts_delete;

  /// Web en.json "accounts.deleteHeading".
  ///
  /// In en, this message translates to:
  /// **'Delete {name}?'**
  String accounts_deleteHeading(String name);

  /// Web en.json "accounts.deleteMessage".
  ///
  /// In en, this message translates to:
  /// **'Permanently removes the account. To keep its history, archive it instead.'**
  String get accounts_deleteMessage;

  /// Web en.json "accounts.deletedNotice".
  ///
  /// In en, this message translates to:
  /// **'That account has been deleted.'**
  String get accounts_deletedNotice;

  /// Web en.json "accounts.dueDay".
  ///
  /// In en, this message translates to:
  /// **'Payment due day'**
  String get accounts_dueDay;

  /// Web en.json "accounts.edit".
  ///
  /// In en, this message translates to:
  /// **'Edit'**
  String get accounts_edit;

  /// Web en.json "accounts.editTitle".
  ///
  /// In en, this message translates to:
  /// **'Edit account'**
  String get accounts_editTitle;

  /// Web en.json "accounts.empty.body".
  ///
  /// In en, this message translates to:
  /// **'Add one by hand, or link your bank to fill it in.'**
  String get accounts_empty_body;

  /// Web en.json "accounts.empty.linkBank".
  ///
  /// In en, this message translates to:
  /// **'Link a bank'**
  String get accounts_empty_linkBank;

  /// Web en.json "accounts.empty.title".
  ///
  /// In en, this message translates to:
  /// **'No accounts yet'**
  String get accounts_empty_title;

  /// Web en.json "accounts.emptyReadOnly".
  ///
  /// In en, this message translates to:
  /// **'Your role in this household is read-only, so someone else will need to add them.'**
  String get accounts_emptyReadOnly;

  /// Web en.json "accounts.follow.action".
  ///
  /// In en, this message translates to:
  /// **'Follow this card'**
  String get accounts_follow_action;

  /// Web en.json "accounts.follow.note".
  ///
  /// In en, this message translates to:
  /// **'{name} in your debt plan is kept by hand.'**
  String accounts_follow_note(String name);

  /// Web en.json "accounts.group.CASH".
  ///
  /// In en, this message translates to:
  /// **'Cash'**
  String get accounts_group_CASH;

  /// Web en.json "accounts.group.CHECKING".
  ///
  /// In en, this message translates to:
  /// **'Current accounts'**
  String get accounts_group_CHECKING;

  /// Web en.json "accounts.group.CREDIT_CARD".
  ///
  /// In en, this message translates to:
  /// **'Credit cards'**
  String get accounts_group_CREDIT_CARD;

  /// Web en.json "accounts.group.INVESTMENT".
  ///
  /// In en, this message translates to:
  /// **'Investments'**
  String get accounts_group_INVESTMENT;

  /// Web en.json "accounts.group.SAVINGS".
  ///
  /// In en, this message translates to:
  /// **'Savings'**
  String get accounts_group_SAVINGS;

  /// Web en.json "accounts.group.unknown".
  ///
  /// In en, this message translates to:
  /// **'Other'**
  String get accounts_group_unknown;

  /// Web en.json "accounts.groupFailed".
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t load this part. Try again.'**
  String get accounts_groupFailed;

  /// Web en.json "accounts.hand.add".
  ///
  /// In en, this message translates to:
  /// **'Add spending'**
  String get accounts_hand_add;

  /// Web en.json "accounts.hand.cardOwe".
  ///
  /// In en, this message translates to:
  /// **'Credit card · you owe {amount}'**
  String accounts_hand_cardOwe(String amount);

  /// Web en.json "accounts.hand.chip".
  ///
  /// In en, this message translates to:
  /// **'By hand'**
  String get accounts_hand_chip;

  /// Web en.json "accounts.hand.foreign".
  ///
  /// In en, this message translates to:
  /// **'{typeValue} · in {currency}, kept apart from {baseValue} totals'**
  String accounts_hand_foreign(String typeValue, String currency, String baseValue);

  /// Web en.json "accounts.hand.heading".
  ///
  /// In en, this message translates to:
  /// **'Kept by hand'**
  String get accounts_hand_heading;

  /// Web en.json "accounts.hand.import".
  ///
  /// In en, this message translates to:
  /// **'Import a statement'**
  String get accounts_hand_import;

  /// Web en.json "accounts.hand.lede".
  ///
  /// In en, this message translates to:
  /// **'These don\'t link to a bank. Add spending as you go, or import a statement.'**
  String get accounts_hand_lede;

  /// Web en.json "accounts.hand.pay".
  ///
  /// In en, this message translates to:
  /// **'Pay this card'**
  String get accounts_hand_pay;

  /// Web en.json "accounts.hand.update".
  ///
  /// In en, this message translates to:
  /// **'Update the balance'**
  String get accounts_hand_update;

  /// Web en.json "accounts.hideArchived".
  ///
  /// In en, this message translates to:
  /// **'Hide archived'**
  String get accounts_hideArchived;

  /// Web en.json "accounts.import".
  ///
  /// In en, this message translates to:
  /// **'Import'**
  String get accounts_import;

  /// Web en.json "accounts.lastFour".
  ///
  /// In en, this message translates to:
  /// **'Last four digits'**
  String get accounts_lastFour;

  /// Web en.json "accounts.lastFourHint".
  ///
  /// In en, this message translates to:
  /// **'Optional. Shown beside the name to tell similar accounts apart. Clear to remove.'**
  String get accounts_lastFourHint;

  /// Web en.json "accounts.lastFourNone".
  ///
  /// In en, this message translates to:
  /// **'none'**
  String get accounts_lastFourNone;

  /// Web en.json "accounts.lede".
  ///
  /// In en, this message translates to:
  /// **'Where your money sits, and how each one stays up to date.'**
  String get accounts_lede;

  /// Web en.json "accounts.linked.checkNow".
  ///
  /// In en, this message translates to:
  /// **'Check now'**
  String get accounts_linked_checkNow;

  /// Web en.json "accounts.linked.checked".
  ///
  /// In en, this message translates to:
  /// **'Checked with your bank.'**
  String get accounts_linked_checked;

  /// Web en.json "accounts.linked.checking".
  ///
  /// In en, this message translates to:
  /// **'Checking…'**
  String get accounts_linked_checking;

  /// Web en.json "accounts.linked.every".
  ///
  /// In en, this message translates to:
  /// **'Updated about every 6 hours.'**
  String get accounts_linked_every;

  /// Web en.json "accounts.linked.heading".
  ///
  /// In en, this message translates to:
  /// **'Linked to your bank'**
  String get accounts_linked_heading;

  /// Web en.json "accounts.linked.lastOn".
  ///
  /// In en, this message translates to:
  /// **'Last check {date} at {time}.'**
  String accounts_linked_lastOn(String date, String time);

  /// Web en.json "accounts.linked.lastToday".
  ///
  /// In en, this message translates to:
  /// **'Last check today at {time}.'**
  String accounts_linked_lastToday(String time);

  /// Web en.json "accounts.linked.matches".
  ///
  /// In en, this message translates to:
  /// **'Matches your bank'**
  String get accounts_linked_matches;

  /// Web en.json "accounts.linked.meta".
  ///
  /// In en, this message translates to:
  /// **'{typeValue} · {bank}'**
  String accounts_linked_meta(String typeValue, String bank);

  /// Web en.json "accounts.linked.nextOn".
  ///
  /// In en, this message translates to:
  /// **'Next check {date} around {time}.'**
  String accounts_linked_nextOn(String date, String time);

  /// Web en.json "accounts.linked.nextToday".
  ///
  /// In en, this message translates to:
  /// **'Next check around {time}.'**
  String accounts_linked_nextToday(String time);

  /// Web en.json "accounts.moreActions".
  ///
  /// In en, this message translates to:
  /// **'More actions'**
  String get accounts_moreActions;

  /// Web en.json "accounts.name".
  ///
  /// In en, this message translates to:
  /// **'Name'**
  String get accounts_name;

  /// Web en.json "accounts.nameHint".
  ///
  /// In en, this message translates to:
  /// **'Whatever you call it. The last four digits tell same-named accounts apart.'**
  String get accounts_nameHint;

  /// Web en.json "accounts.nameWithDigits".
  ///
  /// In en, this message translates to:
  /// **'{name} •{digits}'**
  String accounts_nameWithDigits(String name, String digits);

  /// Web en.json "accounts.notShown".
  ///
  /// In en, this message translates to:
  /// **'{count} more accounts are not shown here.'**
  String accounts_notShown(String count);

  /// Web en.json "accounts.notShownOne".
  ///
  /// In en, this message translates to:
  /// **'1 more account is not shown here.'**
  String get accounts_notShownOne;

  /// Web en.json "accounts.openingBalance".
  ///
  /// In en, this message translates to:
  /// **'Opening balance'**
  String get accounts_openingBalance;

  /// Web en.json "accounts.openingBalanceHint".
  ///
  /// In en, this message translates to:
  /// **'What it held when you started tracking.'**
  String get accounts_openingBalanceHint;

  /// Web en.json "accounts.openingOwed".
  ///
  /// In en, this message translates to:
  /// **'Owed when you started'**
  String get accounts_openingOwed;

  /// Web en.json "accounts.openingOwedHint".
  ///
  /// In en, this message translates to:
  /// **'What you owed when you started tracking, as your bank shows it.'**
  String get accounts_openingOwedHint;

  /// Web en.json "accounts.owed.apr".
  ///
  /// In en, this message translates to:
  /// **'{apr}%'**
  String accounts_owed_apr(String apr);

  /// Web en.json "accounts.owed.bank".
  ///
  /// In en, this message translates to:
  /// **'Bank'**
  String get accounts_owed_bank;

  /// Web en.json "accounts.owed.byHandOn".
  ///
  /// In en, this message translates to:
  /// **'By hand · {date}'**
  String accounts_owed_byHandOn(String date);

  /// Web en.json "accounts.owed.estimate".
  ///
  /// In en, this message translates to:
  /// **'Estimate'**
  String get accounts_owed_estimate;

  /// Web en.json "accounts.owed.heading".
  ///
  /// In en, this message translates to:
  /// **'What you owe'**
  String get accounts_owed_heading;

  /// Web en.json "accounts.owed.lede".
  ///
  /// In en, this message translates to:
  /// **'Loans and cards you owe on, from your lender\'s statement.'**
  String get accounts_owed_lede;

  /// Web en.json "accounts.owed.minimum".
  ///
  /// In en, this message translates to:
  /// **'{amount} minimum'**
  String accounts_owed_minimum(String amount);

  /// Web en.json "accounts.owed.payment".
  ///
  /// In en, this message translates to:
  /// **'{amount} a month'**
  String accounts_owed_payment(String amount);

  /// Web en.json "accounts.owed.plan".
  ///
  /// In en, this message translates to:
  /// **'Debt plan'**
  String get accounts_owed_plan;

  /// Web en.json "accounts.owl.hand".
  ///
  /// In en, this message translates to:
  /// **'By hand works for anything, like a mortgage your bank can\'t share.'**
  String get accounts_owl_hand;

  /// Web en.json "accounts.owl.linked".
  ///
  /// In en, this message translates to:
  /// **'Linked accounts fill in for you.'**
  String get accounts_owl_linked;

  /// Web en.json "accounts.owl.title".
  ///
  /// In en, this message translates to:
  /// **'Linked or by hand?'**
  String get accounts_owl_title;

  /// Web en.json "accounts.save".
  ///
  /// In en, this message translates to:
  /// **'Save account'**
  String get accounts_save;

  /// Web en.json "accounts.saved".
  ///
  /// In en, this message translates to:
  /// **'Account saved.'**
  String get accounts_saved;

  /// Web en.json "accounts.showArchived".
  ///
  /// In en, this message translates to:
  /// **'Show {count} archived'**
  String accounts_showArchived(String count);

  /// Web en.json "accounts.sign.cardLabel".
  ///
  /// In en, this message translates to:
  /// **'Who owes whom'**
  String get accounts_sign_cardLabel;

  /// Web en.json "accounts.sign.held".
  ///
  /// In en, this message translates to:
  /// **'Money in it'**
  String get accounts_sign_held;

  /// Web en.json "accounts.sign.inCredit".
  ///
  /// In en, this message translates to:
  /// **'Card owes me'**
  String get accounts_sign_inCredit;

  /// Web en.json "accounts.sign.label".
  ///
  /// In en, this message translates to:
  /// **'Money in it or below zero'**
  String get accounts_sign_label;

  /// Web en.json "accounts.sign.overdrawn".
  ///
  /// In en, this message translates to:
  /// **'Below zero (overdrawn)'**
  String get accounts_sign_overdrawn;

  /// Web en.json "accounts.sign.owed".
  ///
  /// In en, this message translates to:
  /// **'I owe this'**
  String get accounts_sign_owed;

  /// Web en.json "accounts.state".
  ///
  /// In en, this message translates to:
  /// **'Status'**
  String get accounts_state;

  /// Web en.json "accounts.statementDay".
  ///
  /// In en, this message translates to:
  /// **'Statement day'**
  String get accounts_statementDay;

  /// Web en.json "accounts.tab.cards".
  ///
  /// In en, this message translates to:
  /// **'Credit cards'**
  String get accounts_tab_cards;

  /// Web en.json "accounts.tab.cardsLede".
  ///
  /// In en, this message translates to:
  /// **'What each card owes, against its limit.'**
  String get accounts_tab_cardsLede;

  /// Web en.json "accounts.tab.cash".
  ///
  /// In en, this message translates to:
  /// **'Cash & savings'**
  String get accounts_tab_cash;

  /// Web en.json "accounts.tab.cashLede".
  ///
  /// In en, this message translates to:
  /// **'Current accounts, savings and cash.'**
  String get accounts_tab_cashLede;

  /// Web en.json "accounts.tab.investments".
  ///
  /// In en, this message translates to:
  /// **'Investments'**
  String get accounts_tab_investments;

  /// Web en.json "accounts.tab.investmentsLede".
  ///
  /// In en, this message translates to:
  /// **'Investment accounts, at the balance each one holds.'**
  String get accounts_tab_investmentsLede;

  /// Web en.json "accounts.tab.label".
  ///
  /// In en, this message translates to:
  /// **'Accounts by type'**
  String get accounts_tab_label;

  /// Web en.json "accounts.tab.loans".
  ///
  /// In en, this message translates to:
  /// **'Loans'**
  String get accounts_tab_loans;

  /// Web en.json "accounts.tab.loansLede".
  ///
  /// In en, this message translates to:
  /// **'What you owe your lenders, and when each is paid off.'**
  String get accounts_tab_loansLede;

  /// Web en.json "accounts.title".
  ///
  /// In en, this message translates to:
  /// **'Accounts'**
  String get accounts_title;

  /// Web en.json "accounts.type".
  ///
  /// In en, this message translates to:
  /// **'Type'**
  String get accounts_type;

  /// Web en.json "accounts.type.CASH".
  ///
  /// In en, this message translates to:
  /// **'Cash'**
  String get accounts_type_CASH;

  /// Web en.json "accounts.type.CHECKING".
  ///
  /// In en, this message translates to:
  /// **'Current account'**
  String get accounts_type_CHECKING;

  /// Web en.json "accounts.type.CREDIT_CARD".
  ///
  /// In en, this message translates to:
  /// **'Credit card'**
  String get accounts_type_CREDIT_CARD;

  /// Web en.json "accounts.type.INVESTMENT".
  ///
  /// In en, this message translates to:
  /// **'Investment'**
  String get accounts_type_INVESTMENT;

  /// Web en.json "accounts.type.SAVINGS".
  ///
  /// In en, this message translates to:
  /// **'Savings'**
  String get accounts_type_SAVINGS;

  /// Web en.json "accounts.type.unknown".
  ///
  /// In en, this message translates to:
  /// **'Other'**
  String get accounts_type_unknown;

  /// Web en.json "accounts.unarchive".
  ///
  /// In en, this message translates to:
  /// **'Bring back'**
  String get accounts_unarchive;

  /// Web en.json "accounts.unarchivedNotice".
  ///
  /// In en, this message translates to:
  /// **'That account is back in your lists.'**
  String get accounts_unarchivedNotice;

  /// Web en.json "admin.accountCountLabel".
  ///
  /// In en, this message translates to:
  /// **'Accounts'**
  String get admin_accountCountLabel;

  /// Web en.json "admin.accountsEmpty".
  ///
  /// In en, this message translates to:
  /// **'Nobody can sign in.'**
  String get admin_accountsEmpty;

  /// Web en.json "admin.accountsFooter".
  ///
  /// In en, this message translates to:
  /// **'Admins manage accounts, never household money.'**
  String get admin_accountsFooter;

  /// Web en.json "admin.accountsHeading".
  ///
  /// In en, this message translates to:
  /// **'People on this server'**
  String get admin_accountsHeading;

  /// Web en.json "admin.administratorLabel".
  ///
  /// In en, this message translates to:
  /// **'Administrator'**
  String get admin_administratorLabel;

  /// Web en.json "admin.administratorTag".
  ///
  /// In en, this message translates to:
  /// **'Instance admin'**
  String get admin_administratorTag;

  /// Web en.json "admin.bankConnections.heading".
  ///
  /// In en, this message translates to:
  /// **'Bank connections'**
  String get admin_bankConnections_heading;

  /// Web en.json "admin.bankConnections.noKey".
  ///
  /// In en, this message translates to:
  /// **'Can’t be turned on: this server couldn’t make its key. The server’s log says why.'**
  String get admin_bankConnections_noKey;

  /// Web en.json "admin.bankConnections.off".
  ///
  /// In en, this message translates to:
  /// **'Off. This server asks no bank for anything.'**
  String get admin_bankConnections_off;

  /// Web en.json "admin.bankConnections.on".
  ///
  /// In en, this message translates to:
  /// **'On. Owners can link their household’s bank accounts.'**
  String get admin_bankConnections_on;

  /// Web en.json "admin.bankConnections.savedOff".
  ///
  /// In en, this message translates to:
  /// **'Bank connections are off. No bank is asked for anything more.'**
  String get admin_bankConnections_savedOff;

  /// Web en.json "admin.bankConnections.savedOn".
  ///
  /// In en, this message translates to:
  /// **'Bank connections are on. Owners link banks on the Banks page.'**
  String get admin_bankConnections_savedOn;

  /// Web en.json "admin.bankConnections.turnOff".
  ///
  /// In en, this message translates to:
  /// **'Turn off bank connections'**
  String get admin_bankConnections_turnOff;

  /// Web en.json "admin.bankConnections.turnOn".
  ///
  /// In en, this message translates to:
  /// **'Turn on bank connections'**
  String get admin_bankConnections_turnOn;

  /// Web en.json "admin.bankConnections.what.asks".
  ///
  /// In en, this message translates to:
  /// **'Your server then asks SimpleFIN for balances and transactions every six hours.'**
  String get admin_bankConnections_what_asks;

  /// Web en.json "admin.bankConnections.what.readOnly".
  ///
  /// In en, this message translates to:
  /// **'Access is read-only. SimpleFIN sees your server’s IP address; your budget stays here.'**
  String get admin_bankConnections_what_readOnly;

  /// Web en.json "admin.bankConnections.what.who".
  ///
  /// In en, this message translates to:
  /// **'When on, each household owner links their own SimpleFIN account on the Banks page.'**
  String get admin_bankConnections_what_who;

  /// Web en.json "admin.bankConnections.whenOff".
  ///
  /// In en, this message translates to:
  /// **'Off, nothing is asked. Connections and synced transactions stay for when it’s back on.'**
  String get admin_bankConnections_whenOff;

  /// Web en.json "admin.calendarFeeds.heading".
  ///
  /// In en, this message translates to:
  /// **'Calendar links'**
  String get admin_calendarFeeds_heading;

  /// Web en.json "admin.calendarFeeds.off".
  ///
  /// In en, this message translates to:
  /// **'Off. No calendar link works.'**
  String get admin_calendarFeeds_off;

  /// Web en.json "admin.calendarFeeds.on".
  ///
  /// In en, this message translates to:
  /// **'On. Members can make a private calendar link.'**
  String get admin_calendarFeeds_on;

  /// Web en.json "admin.calendarFeeds.savedOff".
  ///
  /// In en, this message translates to:
  /// **'Calendar links are off. Every link has stopped working.'**
  String get admin_calendarFeeds_savedOff;

  /// Web en.json "admin.calendarFeeds.savedOn".
  ///
  /// In en, this message translates to:
  /// **'Calendar links are on. Members make theirs in Preferences.'**
  String get admin_calendarFeeds_savedOn;

  /// Web en.json "admin.calendarFeeds.turnOff".
  ///
  /// In en, this message translates to:
  /// **'Turn off calendar links'**
  String get admin_calendarFeeds_turnOff;

  /// Web en.json "admin.calendarFeeds.turnOn".
  ///
  /// In en, this message translates to:
  /// **'Turn on calendar links'**
  String get admin_calendarFeeds_turnOn;

  /// Web en.json "admin.calendarFeeds.what.anyone".
  ///
  /// In en, this message translates to:
  /// **'Anyone who has a link can read it, with no sign-in. Each member makes their own.'**
  String get admin_calendarFeeds_what_anyone;

  /// Web en.json "admin.calendarFeeds.what.content".
  ///
  /// In en, this message translates to:
  /// **'Names and dates only, and amounts if a member asks. Never accounts or balances.'**
  String get admin_calendarFeeds_what_content;

  /// Web en.json "admin.calendarFeeds.what.link".
  ///
  /// In en, this message translates to:
  /// **'A link lets a calendar app read the household’s bills, debt payments and paydays.'**
  String get admin_calendarFeeds_what_link;

  /// Web en.json "admin.calendarFeeds.what.off".
  ///
  /// In en, this message translates to:
  /// **'This server sends nothing. Turning this off ends every link for good.'**
  String get admin_calendarFeeds_what_off;

  /// Web en.json "admin.column.email".
  ///
  /// In en, this message translates to:
  /// **'Email'**
  String get admin_column_email;

  /// Web en.json "admin.column.joined".
  ///
  /// In en, this message translates to:
  /// **'Joined'**
  String get admin_column_joined;

  /// Web en.json "admin.column.name".
  ///
  /// In en, this message translates to:
  /// **'Name'**
  String get admin_column_name;

  /// Web en.json "admin.conflictChanged".
  ///
  /// In en, this message translates to:
  /// **'What changed:'**
  String get admin_conflictChanged;

  /// Web en.json "admin.conflictMessage".
  ///
  /// In en, this message translates to:
  /// **'These settings changed since you opened them. Nothing was saved; your entries remain.'**
  String get admin_conflictMessage;

  /// Web en.json "admin.conflictNothingVisible".
  ///
  /// In en, this message translates to:
  /// **'Nothing visible changed, but someone saved these settings while you edited.'**
  String get admin_conflictNothingVisible;

  /// Web en.json "admin.conflictTitle".
  ///
  /// In en, this message translates to:
  /// **'Somebody else saved first'**
  String get admin_conflictTitle;

  /// Web en.json "admin.features.allOff".
  ///
  /// In en, this message translates to:
  /// **'(all off)'**
  String get admin_features_allOff;

  /// Web en.json "admin.features.heading".
  ///
  /// In en, this message translates to:
  /// **'Optional features'**
  String get admin_features_heading;

  /// Web en.json "admin.features.lede".
  ///
  /// In en, this message translates to:
  /// **'All off by default. Each says what it sends.'**
  String get admin_features_lede;

  /// Web en.json "admin.features.onCount".
  ///
  /// In en, this message translates to:
  /// **'({count} on)'**
  String admin_features_onCount(String count);

  /// Web en.json "admin.field.oidcClientId".
  ///
  /// In en, this message translates to:
  /// **'Client ID'**
  String get admin_field_oidcClientId;

  /// Web en.json "admin.field.oidcClientSecret".
  ///
  /// In en, this message translates to:
  /// **'Client secret'**
  String get admin_field_oidcClientSecret;

  /// Web en.json "admin.field.oidcEnabled".
  ///
  /// In en, this message translates to:
  /// **'Single sign-on'**
  String get admin_field_oidcEnabled;

  /// Web en.json "admin.field.oidcIssuerUri".
  ///
  /// In en, this message translates to:
  /// **'Issuer URL'**
  String get admin_field_oidcIssuerUri;

  /// Web en.json "admin.field.oidcProvisioningEnabled".
  ///
  /// In en, this message translates to:
  /// **'Account creation through the provider'**
  String get admin_field_oidcProvisioningEnabled;

  /// Web en.json "admin.field.passwordLoginEnabled".
  ///
  /// In en, this message translates to:
  /// **'Email and password sign-in'**
  String get admin_field_passwordLoginEnabled;

  /// Web en.json "admin.field.registrationOpen".
  ///
  /// In en, this message translates to:
  /// **'New sign-ups'**
  String get admin_field_registrationOpen;

  /// Web en.json "admin.health.heading".
  ///
  /// In en, this message translates to:
  /// **'System health'**
  String get admin_health_heading;

  /// Web en.json "admin.health.open".
  ///
  /// In en, this message translates to:
  /// **'Open System health'**
  String get admin_health_open;

  /// Web en.json "admin.housePriceIndex.heading".
  ///
  /// In en, this message translates to:
  /// **'House price index'**
  String get admin_housePriceIndex_heading;

  /// Web en.json "admin.housePriceIndex.ip".
  ///
  /// In en, this message translates to:
  /// **'{host} sees your server’s IP address.'**
  String admin_housePriceIndex_ip(String host);

  /// Web en.json "admin.housePriceIndex.loadedAt".
  ///
  /// In en, this message translates to:
  /// **'Last downloaded {date}.'**
  String admin_housePriceIndex_loadedAt(String date);

  /// Web en.json "admin.housePriceIndex.notLoaded".
  ///
  /// In en, this message translates to:
  /// **'Not downloaded yet.'**
  String get admin_housePriceIndex_notLoaded;

  /// Web en.json "admin.housePriceIndex.off".
  ///
  /// In en, this message translates to:
  /// **'Off. This server downloads nothing.'**
  String get admin_housePriceIndex_off;

  /// Web en.json "admin.housePriceIndex.on".
  ///
  /// In en, this message translates to:
  /// **'On. This server downloads the house price index once a month.'**
  String get admin_housePriceIndex_on;

  /// Web en.json "admin.housePriceIndex.public".
  ///
  /// In en, this message translates to:
  /// **'It is a free public file. Nothing about your household or your homes is sent.'**
  String get admin_housePriceIndex_public;

  /// Web en.json "admin.housePriceIndex.savedOff".
  ///
  /// In en, this message translates to:
  /// **'The house price index is off. Nothing more is downloaded.'**
  String get admin_housePriceIndex_savedOff;

  /// Web en.json "admin.housePriceIndex.savedOn".
  ///
  /// In en, this message translates to:
  /// **'The house price index is on. The first download starts within a few minutes.'**
  String get admin_housePriceIndex_savedOn;

  /// Web en.json "admin.housePriceIndex.turnOff".
  ///
  /// In en, this message translates to:
  /// **'Turn off the house price index'**
  String get admin_housePriceIndex_turnOff;

  /// Web en.json "admin.housePriceIndex.turnOn".
  ///
  /// In en, this message translates to:
  /// **'Turn on the house price index'**
  String get admin_housePriceIndex_turnOn;

  /// Web en.json "admin.housePriceIndex.whatIsSent".
  ///
  /// In en, this message translates to:
  /// **'When on, your server downloads FHFA’s House Price Index from {host} once a month.'**
  String admin_housePriceIndex_whatIsSent(String host);

  /// Web en.json "admin.housePriceIndex.whenOff".
  ///
  /// In en, this message translates to:
  /// **'Off, nothing is downloaded. Homes keep their last estimate, with its date.'**
  String get admin_housePriceIndex_whenOff;

  /// Web en.json "admin.instanceHeading".
  ///
  /// In en, this message translates to:
  /// **'This server'**
  String get admin_instanceHeading;

  /// Web en.json "admin.keepMine".
  ///
  /// In en, this message translates to:
  /// **'Save my changes anyway'**
  String get admin_keepMine;

  /// Web en.json "admin.lede".
  ///
  /// In en, this message translates to:
  /// **'This server. Only instance admins see this.'**
  String get admin_lede;

  /// Web en.json "admin.logs.heading".
  ///
  /// In en, this message translates to:
  /// **'Logs'**
  String get admin_logs_heading;

  /// Web en.json "admin.logs.lede".
  ///
  /// In en, this message translates to:
  /// **'What the server did, kept for a set number of days.'**
  String get admin_logs_lede;

  /// Web en.json "admin.logs.open".
  ///
  /// In en, this message translates to:
  /// **'Open Logs'**
  String get admin_logs_open;

  /// Web en.json "admin.metalPrices.heading".
  ///
  /// In en, this message translates to:
  /// **'Live metal prices'**
  String get admin_metalPrices_heading;

  /// Web en.json "admin.metalPrices.off".
  ///
  /// In en, this message translates to:
  /// **'Off. This server looks nothing up.'**
  String get admin_metalPrices_off;

  /// Web en.json "admin.metalPrices.on".
  ///
  /// In en, this message translates to:
  /// **'On. This server looks up metal prices.'**
  String get admin_metalPrices_on;

  /// Web en.json "admin.metalPrices.savedOff".
  ///
  /// In en, this message translates to:
  /// **'Live metal prices are off. Nothing more is sent.'**
  String get admin_metalPrices_savedOff;

  /// Web en.json "admin.metalPrices.savedOn".
  ///
  /// In en, this message translates to:
  /// **'Live metal prices are on. The first prices arrive within a few minutes.'**
  String get admin_metalPrices_savedOn;

  /// Web en.json "admin.metalPrices.turnOff".
  ///
  /// In en, this message translates to:
  /// **'Turn off live metal prices'**
  String get admin_metalPrices_turnOff;

  /// Web en.json "admin.metalPrices.turnOn".
  ///
  /// In en, this message translates to:
  /// **'Turn on live metal prices'**
  String get admin_metalPrices_turnOn;

  /// Web en.json "admin.metalPrices.whatIsSent".
  ///
  /// In en, this message translates to:
  /// **'When on, your server asks {host} for the spot price of gold, silver, platinum and palladium: one request per metal, carrying only its symbol (XAU, XAG, XPT, XPD), at most every 4 hours. Nothing about your holdings, accounts or household is sent. {host} sees your server\'s IP address.'**
  String admin_metalPrices_whatIsSent(String host);

  /// Web en.json "admin.metalPrices.whenOff".
  ///
  /// In en, this message translates to:
  /// **'Off, nothing is sent anywhere. Holdings already following the price keep the last one stored, with its date, and any asset can be valued by hand.'**
  String get admin_metalPrices_whenOff;

  /// Web en.json "admin.nothingChanged".
  ///
  /// In en, this message translates to:
  /// **'Nothing had changed, so nothing was saved.'**
  String get admin_nothingChanged;

  /// Web en.json "admin.notifications.heading".
  ///
  /// In en, this message translates to:
  /// **'Notifications'**
  String get admin_notifications_heading;

  /// Web en.json "admin.notifications.lanAdd".
  ///
  /// In en, this message translates to:
  /// **'Add'**
  String get admin_notifications_lanAdd;

  /// Web en.json "admin.notifications.lanDns".
  ///
  /// In en, this message translates to:
  /// **'A name trusts your DNS. If you don’t control your DNS, use an IP address.'**
  String get admin_notifications_lanDns;

  /// Web en.json "admin.notifications.lanEntry".
  ///
  /// In en, this message translates to:
  /// **'Address on your network'**
  String get admin_notifications_lanEntry;

  /// Web en.json "admin.notifications.lanFormat".
  ///
  /// In en, this message translates to:
  /// **'A name or address, with :port if it isn’t the usual one. Up to 10.'**
  String get admin_notifications_lanFormat;

  /// Web en.json "admin.notifications.lanHeading".
  ///
  /// In en, this message translates to:
  /// **'Servers on your own network'**
  String get admin_notifications_lanHeading;

  /// Web en.json "admin.notifications.lanHelp".
  ///
  /// In en, this message translates to:
  /// **'Only these addresses on your own network can receive notifications.'**
  String get admin_notifications_lanHelp;

  /// Web en.json "admin.notifications.lanNever".
  ///
  /// In en, this message translates to:
  /// **'This server itself and cloud metadata addresses are always refused.'**
  String get admin_notifications_lanNever;

  /// Web en.json "admin.notifications.lanNone".
  ///
  /// In en, this message translates to:
  /// **'None listed.'**
  String get admin_notifications_lanNone;

  /// Web en.json "admin.notifications.lanRemove".
  ///
  /// In en, this message translates to:
  /// **'Remove {host}'**
  String admin_notifications_lanRemove(String host);

  /// Web en.json "admin.notifications.noKey".
  ///
  /// In en, this message translates to:
  /// **'Can’t be turned on: this server couldn’t make its key. The server’s log says why.'**
  String get admin_notifications_noKey;

  /// Web en.json "admin.notifications.off".
  ///
  /// In en, this message translates to:
  /// **'Off. This server sends no notifications.'**
  String get admin_notifications_off;

  /// Web en.json "admin.notifications.on".
  ///
  /// In en, this message translates to:
  /// **'On. Members can send alerts to their own ntfy server or webhook.'**
  String get admin_notifications_on;

  /// Web en.json "admin.notifications.saved".
  ///
  /// In en, this message translates to:
  /// **'Saved.'**
  String get admin_notifications_saved;

  /// Web en.json "admin.notifications.sent.sealed".
  ///
  /// In en, this message translates to:
  /// **'Addresses and tokens are stored encrypted and are never shown again.'**
  String get admin_notifications_sent_sealed;

  /// Web en.json "admin.notifications.sent.what".
  ///
  /// In en, this message translates to:
  /// **'By default a message says only that something is due, never what or how much.'**
  String get admin_notifications_sent_what;

  /// Web en.json "admin.notifications.sent.where".
  ///
  /// In en, this message translates to:
  /// **'Your server sends them to that address: an ntfy topic or a webhook.'**
  String get admin_notifications_sent_where;

  /// Web en.json "admin.notifications.sent.who".
  ///
  /// In en, this message translates to:
  /// **'When on, each member chooses where their own alerts go, in Preferences.'**
  String get admin_notifications_sent_who;

  /// Web en.json "admin.notifications.turnOff".
  ///
  /// In en, this message translates to:
  /// **'Turn off notifications'**
  String get admin_notifications_turnOff;

  /// Web en.json "admin.notifications.turnOn".
  ///
  /// In en, this message translates to:
  /// **'Turn on notifications'**
  String get admin_notifications_turnOn;

  /// Web en.json "admin.oidcClientId".
  ///
  /// In en, this message translates to:
  /// **'Client ID'**
  String get admin_oidcClientId;

  /// Web en.json "admin.oidcClientIdHint".
  ///
  /// In en, this message translates to:
  /// **'The identifier your provider issued for Nightjar Budget.'**
  String get admin_oidcClientIdHint;

  /// Web en.json "admin.oidcIssuer".
  ///
  /// In en, this message translates to:
  /// **'Issuer URL'**
  String get admin_oidcIssuer;

  /// Web en.json "admin.oidcIssuerHint".
  ///
  /// In en, this message translates to:
  /// **'Your provider\'s address, like https://id.example.org. Use https: the secret is sent here.'**
  String get admin_oidcIssuerHint;

  /// Web en.json "admin.oidcLede".
  ///
  /// In en, this message translates to:
  /// **'Optional second way in, if you run an identity provider. Visibility is unchanged.'**
  String get admin_oidcLede;

  /// Web en.json "admin.oidcLegend".
  ///
  /// In en, this message translates to:
  /// **'Single sign-on'**
  String get admin_oidcLegend;

  /// Web en.json "admin.oidcNotProven".
  ///
  /// In en, this message translates to:
  /// **'No owner has signed in via your provider yet, so password sign-in stays on.'**
  String get admin_oidcNotProven;

  /// Web en.json "admin.oidcOffConfirm".
  ///
  /// In en, this message translates to:
  /// **'Turn it off'**
  String get admin_oidcOffConfirm;

  /// Web en.json "admin.oidcOffHeading".
  ///
  /// In en, this message translates to:
  /// **'Turn off single sign-on?'**
  String get admin_oidcOffHeading;

  /// Web en.json "admin.oidcOffMessage".
  ///
  /// In en, this message translates to:
  /// **'Password sign-in turns back on and provider details are cleared. Its users need passwords.'**
  String get admin_oidcOffMessage;

  /// Web en.json "admin.oidcOffWarning".
  ///
  /// In en, this message translates to:
  /// **'Turning this off turns email and password sign-in back on, so nobody is locked out.'**
  String get admin_oidcOffWarning;

  /// Web en.json "admin.oidcProven".
  ///
  /// In en, this message translates to:
  /// **'An owner signed in via your provider on {date}; password sign-in can be turned off.'**
  String admin_oidcProven(String date);

  /// Web en.json "admin.oidcProvisioning".
  ///
  /// In en, this message translates to:
  /// **'Create an account for anybody who signs in through the provider'**
  String get admin_oidcProvisioning;

  /// Web en.json "admin.oidcProvisioningHint".
  ///
  /// In en, this message translates to:
  /// **'An account alone sees nothing; joining still needs an invitation.'**
  String get admin_oidcProvisioningHint;

  /// Web en.json "admin.oidcSecret".
  ///
  /// In en, this message translates to:
  /// **'Client secret'**
  String get admin_oidcSecret;

  /// Web en.json "admin.oidcSecretHint".
  ///
  /// In en, this message translates to:
  /// **'Never shown back. Leave empty to keep the current one, or type a new one to replace it.'**
  String get admin_oidcSecretHint;

  /// Web en.json "admin.oidcSwitch".
  ///
  /// In en, this message translates to:
  /// **'Offer sign-in through my provider'**
  String get admin_oidcSwitch;

  /// Web en.json "admin.passwordHint".
  ///
  /// In en, this message translates to:
  /// **'Always available in Nightjar Budget. You can stop offering it once another way in works.'**
  String get admin_passwordHint;

  /// Web en.json "admin.passwordLegend".
  ///
  /// In en, this message translates to:
  /// **'Email and password'**
  String get admin_passwordLegend;

  /// Web en.json "admin.passwordLockedRule".
  ///
  /// In en, this message translates to:
  /// **'An owner must first sign in through your provider. This stops you locking yourself out.'**
  String get admin_passwordLockedRule;

  /// Web en.json "admin.passwordLockedTitle".
  ///
  /// In en, this message translates to:
  /// **'This cannot be turned off yet'**
  String get admin_passwordLockedTitle;

  /// Web en.json "admin.passwordOffRecovery".
  ///
  /// In en, this message translates to:
  /// **'If your provider stops working, switch this back on from the machine. Run:'**
  String get admin_passwordOffRecovery;

  /// Web en.json "admin.passwordOffRecoveryAfter".
  ///
  /// In en, this message translates to:
  /// **'Nothing in the browser can help once the browser is the thing you cannot get in through.'**
  String get admin_passwordOffRecoveryAfter;

  /// Web en.json "admin.passwordOffRecoveryCommand".
  ///
  /// In en, this message translates to:
  /// **'deploy/restore-password-login.sh'**
  String get admin_passwordOffRecoveryCommand;

  /// Web en.json "admin.passwordOn".
  ///
  /// In en, this message translates to:
  /// **'Email and password sign-in is on.'**
  String get admin_passwordOn;

  /// Web en.json "admin.passwordSwitch".
  ///
  /// In en, this message translates to:
  /// **'Offer sign-in with an email address and a password'**
  String get admin_passwordSwitch;

  /// Web en.json "admin.registrationClosed".
  ///
  /// In en, this message translates to:
  /// **'Invite only'**
  String get admin_registrationClosed;

  /// Web en.json "admin.registrationConsequence".
  ///
  /// In en, this message translates to:
  /// **'Anyone who can reach this server can make an account. Keep it closed and invite.'**
  String get admin_registrationConsequence;

  /// Web en.json "admin.registrationHint".
  ///
  /// In en, this message translates to:
  /// **'Who can create an account here.'**
  String get admin_registrationHint;

  /// Web en.json "admin.registrationLegend".
  ///
  /// In en, this message translates to:
  /// **'New sign-ups'**
  String get admin_registrationLegend;

  /// Web en.json "admin.registrationOpen".
  ///
  /// In en, this message translates to:
  /// **'Anyone'**
  String get admin_registrationOpen;

  /// Web en.json "admin.registrationOpening".
  ///
  /// In en, this message translates to:
  /// **'Saving now will open registration.'**
  String get admin_registrationOpening;

  /// Web en.json "admin.saved".
  ///
  /// In en, this message translates to:
  /// **'Saved.'**
  String get admin_saved;

  /// Web en.json "admin.secretNotSet".
  ///
  /// In en, this message translates to:
  /// **'No secret set.'**
  String get admin_secretNotSet;

  /// Web en.json "admin.secretSet".
  ///
  /// In en, this message translates to:
  /// **'A secret is set.'**
  String get admin_secretSet;

  /// Web en.json "admin.securityPrices.heading".
  ///
  /// In en, this message translates to:
  /// **'Investment prices'**
  String get admin_securityPrices_heading;

  /// Web en.json "admin.securityPrices.noKey".
  ///
  /// In en, this message translates to:
  /// **'Needs your own free Tiingo API key in BUDGETOWL_SECURITY_PRICES_API_KEY.'**
  String get admin_securityPrices_noKey;

  /// Web en.json "admin.securityPrices.off".
  ///
  /// In en, this message translates to:
  /// **'Off. This server looks nothing up.'**
  String get admin_securityPrices_off;

  /// Web en.json "admin.securityPrices.on".
  ///
  /// In en, this message translates to:
  /// **'On. This server looks up closing prices.'**
  String get admin_securityPrices_on;

  /// Web en.json "admin.securityPrices.savedOff".
  ///
  /// In en, this message translates to:
  /// **'Investment prices are off. Nothing more is sent.'**
  String get admin_securityPrices_savedOff;

  /// Web en.json "admin.securityPrices.savedOn".
  ///
  /// In en, this message translates to:
  /// **'Investment prices are on. The first prices arrive within the hour.'**
  String get admin_securityPrices_savedOn;

  /// Web en.json "admin.securityPrices.sent.asks".
  ///
  /// In en, this message translates to:
  /// **'When on, your server asks {host} for each held ticker’s latest closing price.'**
  String admin_securityPrices_sent_asks(String host);

  /// Web en.json "admin.securityPrices.sent.carries".
  ///
  /// In en, this message translates to:
  /// **'At most every 12 hours a ticker. Each request carries the ticker and your API key.'**
  String get admin_securityPrices_sent_carries;

  /// Web en.json "admin.securityPrices.sent.ip".
  ///
  /// In en, this message translates to:
  /// **'{host} sees your server’s IP address. Shares, values and names are never sent.'**
  String admin_securityPrices_sent_ip(String host);

  /// Web en.json "admin.securityPrices.sent.learns".
  ///
  /// In en, this message translates to:
  /// **'Your key ties every ticker to this server, so {host} learns which ones it holds.'**
  String admin_securityPrices_sent_learns(String host);

  /// Web en.json "admin.securityPrices.sent.timing".
  ///
  /// In en, this message translates to:
  /// **'{host} can also see roughly when a ticker starts and stops being held.'**
  String admin_securityPrices_sent_timing(String host);

  /// Web en.json "admin.securityPrices.sent.which".
  ///
  /// In en, this message translates to:
  /// **'Only tickers in US dollar investments valued from their holdings, one request each.'**
  String get admin_securityPrices_sent_which;

  /// Web en.json "admin.securityPrices.turnOff".
  ///
  /// In en, this message translates to:
  /// **'Turn off investment prices'**
  String get admin_securityPrices_turnOff;

  /// Web en.json "admin.securityPrices.turnOn".
  ///
  /// In en, this message translates to:
  /// **'Turn on investment prices'**
  String get admin_securityPrices_turnOn;

  /// Web en.json "admin.securityPrices.whenOff".
  ///
  /// In en, this message translates to:
  /// **'Off, nothing is sent. Prices already stored stay, with their dates.'**
  String get admin_securityPrices_whenOff;

  /// Web en.json "admin.sends.bankConnections".
  ///
  /// In en, this message translates to:
  /// **'SimpleFIN, with each household\'s own account.'**
  String get admin_sends_bankConnections;

  /// Web en.json "admin.sends.calendarFeeds".
  ///
  /// In en, this message translates to:
  /// **'A private link for each member\'s calendar app.'**
  String get admin_sends_calendarFeeds;

  /// Web en.json "admin.sends.housePriceIndex".
  ///
  /// In en, this message translates to:
  /// **'Downloads a public file. Sends nothing about you.'**
  String get admin_sends_housePriceIndex;

  /// Web en.json "admin.sends.metalPrices".
  ///
  /// In en, this message translates to:
  /// **'Sends only the metal names.'**
  String get admin_sends_metalPrices;

  /// Web en.json "admin.sends.notifications".
  ///
  /// In en, this message translates to:
  /// **'Each member chooses where theirs go.'**
  String get admin_sends_notifications;

  /// Web en.json "admin.sends.securityPrices".
  ///
  /// In en, this message translates to:
  /// **'Sends only the ticker symbols.'**
  String get admin_sends_securityPrices;

  /// Web en.json "admin.sends.vinLookup".
  ///
  /// In en, this message translates to:
  /// **'Sends only the VIN, to the US government\'s decoder.'**
  String get admin_sends_vinLookup;

  /// Web en.json "admin.setupLabel".
  ///
  /// In en, this message translates to:
  /// **'Set up'**
  String get admin_setupLabel;

  /// Web en.json "admin.setupUnrecorded".
  ///
  /// In en, this message translates to:
  /// **'Not recorded'**
  String get admin_setupUnrecorded;

  /// Web en.json "admin.signingInHeading".
  ///
  /// In en, this message translates to:
  /// **'Sign-ups and sign-in'**
  String get admin_signingInHeading;

  /// Web en.json "admin.status.ACTIVE".
  ///
  /// In en, this message translates to:
  /// **'Active'**
  String get admin_status_ACTIVE;

  /// Web en.json "admin.status.DISABLED".
  ///
  /// In en, this message translates to:
  /// **'Disabled'**
  String get admin_status_DISABLED;

  /// Web en.json "admin.status.unknown".
  ///
  /// In en, this message translates to:
  /// **'Unknown status'**
  String get admin_status_unknown;

  /// Web en.json "admin.tile.backup".
  ///
  /// In en, this message translates to:
  /// **'Last backup'**
  String get admin_tile_backup;

  /// Web en.json "admin.tile.checking".
  ///
  /// In en, this message translates to:
  /// **'Checking…'**
  String get admin_tile_checking;

  /// Web en.json "admin.tile.health".
  ///
  /// In en, this message translates to:
  /// **'Health'**
  String get admin_tile_health;

  /// Web en.json "admin.tile.healthy".
  ///
  /// In en, this message translates to:
  /// **'Healthy'**
  String get admin_tile_healthy;

  /// Web en.json "admin.tile.lookAt.many".
  ///
  /// In en, this message translates to:
  /// **'{count} things to look at'**
  String admin_tile_lookAt_many(String count);

  /// Web en.json "admin.tile.lookAt.one".
  ///
  /// In en, this message translates to:
  /// **'1 thing to look at'**
  String get admin_tile_lookAt_one;

  /// Web en.json "admin.tile.noBackup".
  ///
  /// In en, this message translates to:
  /// **'No backup yet'**
  String get admin_tile_noBackup;

  /// Web en.json "admin.tile.unknown".
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t check'**
  String get admin_tile_unknown;

  /// Web en.json "admin.tile.version".
  ///
  /// In en, this message translates to:
  /// **'Version {version}'**
  String admin_tile_version(String version);

  /// Mobile only (l10n/mobile.en.json "admin.tiles.today").
  ///
  /// In en, this message translates to:
  /// **'Today, {time}'**
  String admin_tiles_today(String time);

  /// Web en.json "admin.timeZone.choose".
  ///
  /// In en, this message translates to:
  /// **'Choose a time zone'**
  String get admin_timeZone_choose;

  /// Web en.json "admin.timeZone.fromDevice".
  ///
  /// In en, this message translates to:
  /// **'Set from this device\'s time zone. Change it here if it is not right.'**
  String get admin_timeZone_fromDevice;

  /// Web en.json "admin.timeZone.heading".
  ///
  /// In en, this message translates to:
  /// **'Time zone'**
  String get admin_timeZone_heading;

  /// Web en.json "admin.timeZone.label".
  ///
  /// In en, this message translates to:
  /// **'Time zone'**
  String get admin_timeZone_label;

  /// Mobile only (l10n/mobile.en.json "admin.timeZone.noMatch").
  ///
  /// In en, this message translates to:
  /// **'No time zone matches.'**
  String get admin_timeZone_noMatch;

  /// Web en.json "admin.timeZone.note".
  ///
  /// In en, this message translates to:
  /// **'Today and this month follow this zone, for everyone on this server.'**
  String get admin_timeZone_note;

  /// Web en.json "admin.timeZone.save".
  ///
  /// In en, this message translates to:
  /// **'Set time zone'**
  String get admin_timeZone_save;

  /// Web en.json "admin.timeZone.saved".
  ///
  /// In en, this message translates to:
  /// **'Time zone saved: {zone}.'**
  String admin_timeZone_saved(String zone);

  /// Mobile only (l10n/mobile.en.json "admin.timeZone.search").
  ///
  /// In en, this message translates to:
  /// **'Search time zones'**
  String get admin_timeZone_search;

  /// Web en.json "admin.useLatest".
  ///
  /// In en, this message translates to:
  /// **'Take the latest'**
  String get admin_useLatest;

  /// Web en.json "admin.versionLabel".
  ///
  /// In en, this message translates to:
  /// **'Version'**
  String get admin_versionLabel;

  /// Web en.json "admin.vinLookup.heading".
  ///
  /// In en, this message translates to:
  /// **'VIN lookup'**
  String get admin_vinLookup_heading;

  /// Web en.json "admin.vinLookup.off".
  ///
  /// In en, this message translates to:
  /// **'Off. This server sends no VIN anywhere.'**
  String get admin_vinLookup_off;

  /// Web en.json "admin.vinLookup.on".
  ///
  /// In en, this message translates to:
  /// **'On. Members can look up a car’s VIN.'**
  String get admin_vinLookup_on;

  /// Web en.json "admin.vinLookup.savedOff".
  ///
  /// In en, this message translates to:
  /// **'VIN lookup is off. Nothing more is sent.'**
  String get admin_vinLookup_savedOff;

  /// Web en.json "admin.vinLookup.savedOn".
  ///
  /// In en, this message translates to:
  /// **'VIN lookup is on. Members see Fill in from the VIN in a car’s details.'**
  String get admin_vinLookup_savedOn;

  /// Web en.json "admin.vinLookup.sent.ip".
  ///
  /// In en, this message translates to:
  /// **'{host} sees your server’s IP address.'**
  String admin_vinLookup_sent_ip(String host);

  /// Web en.json "admin.vinLookup.sent.only".
  ///
  /// In en, this message translates to:
  /// **'Only the VIN is sent. Nothing about the car’s value or your household.'**
  String get admin_vinLookup_sent_only;

  /// Web en.json "admin.vinLookup.sent.when".
  ///
  /// In en, this message translates to:
  /// **'Only when a member taps Fill in from the VIN, your server sends the VIN to {host}.'**
  String admin_vinLookup_sent_when(String host);

  /// Web en.json "admin.vinLookup.sent.who".
  ///
  /// In en, this message translates to:
  /// **'{host} is NHTSA’s free vehicle decoder, run by the US government.'**
  String admin_vinLookup_sent_who(String host);

  /// Web en.json "admin.vinLookup.turnOff".
  ///
  /// In en, this message translates to:
  /// **'Turn off VIN lookup'**
  String get admin_vinLookup_turnOff;

  /// Web en.json "admin.vinLookup.turnOn".
  ///
  /// In en, this message translates to:
  /// **'Turn on VIN lookup'**
  String get admin_vinLookup_turnOn;

  /// Web en.json "admin.vinLookup.whenOff".
  ///
  /// In en, this message translates to:
  /// **'Off, nothing is sent. Details already saved stay.'**
  String get admin_vinLookup_whenOff;

  /// Web en.json "advice.overBy.bank".
  ///
  /// In en, this message translates to:
  /// **'{amount} more than planned came out of {account}.'**
  String advice_overBy_bank(String amount, String account);

  /// Web en.json "advice.overBy.card".
  ///
  /// In en, this message translates to:
  /// **'{amount} more than planned is on {account}.'**
  String advice_overBy_card(String amount, String account);

  /// Web en.json "advice.overBy.cardDue".
  ///
  /// In en, this message translates to:
  /// **'{amount} more than planned is on {account}, due {date}.'**
  String advice_overBy_cardDue(String amount, String account, String date);

  /// Web en.json "advice.overBy.cardShort".
  ///
  /// In en, this message translates to:
  /// **'Your pay before {date} won\'t cover the {owed} it owes, so interest may start.'**
  String advice_overBy_cardShort(String date, String owed);

  /// Web en.json "advice.overBy.coverFrom".
  ///
  /// In en, this message translates to:
  /// **'You could cover it from {account}, which holds {balance}.'**
  String advice_overBy_coverFrom(String account, String balance);

  /// Web en.json "advice.overBy.heading".
  ///
  /// In en, this message translates to:
  /// **'Where the {amount} over came from'**
  String advice_overBy_heading(String amount);

  /// Web en.json "advice.overBy.help".
  ///
  /// In en, this message translates to:
  /// **'When What\'s left is below zero, this says where that came from. Spending past your plan is shown by the account it was in, starting with the most recent charges: the money spent once the plan had run out. A bank account names a savings account that could cover it. A card shows its due date, and is flagged only when your balance and the pay expected before that date, less the bills due first, won\'t pay what it owes. Anything left over is your plan needing more than your income. These are figures: to move money, make a transfer or pay the card.'**
  String get advice_overBy_help;

  /// Web en.json "advice.overBy.noAccount".
  ///
  /// In en, this message translates to:
  /// **'{amount} was spent from envelopes without an account.'**
  String advice_overBy_noAccount(String amount);

  /// Web en.json "advice.overBy.note".
  ///
  /// In en, this message translates to:
  /// **'Worked out from your plan and your accounts. Nothing here moves money.'**
  String get advice_overBy_note;

  /// Web en.json "advice.overBy.planned".
  ///
  /// In en, this message translates to:
  /// **'{amount} is planned spending your income doesn\'t cover. No money has moved for it.'**
  String advice_overBy_planned(String amount);

  /// Web en.json "advice.tips.cardSpending".
  ///
  /// In en, this message translates to:
  /// **'Your card spending outside your plan ({amount}) is more than what\'s left ({left}).'**
  String advice_tips_cardSpending(String amount, String left);

  /// Web en.json "advice.tips.cardSpendingSee".
  ///
  /// In en, this message translates to:
  /// **'See what\'s outside your plan'**
  String get advice_tips_cardSpendingSee;

  /// Web en.json "advice.tips.cardSpendingShare".
  ///
  /// In en, this message translates to:
  /// **'{card}: {amount} this month'**
  String advice_tips_cardSpendingShare(String card, String amount);

  /// Web en.json "advice.tips.dismiss".
  ///
  /// In en, this message translates to:
  /// **'Dismiss'**
  String get advice_tips_dismiss;

  /// Web en.json "advice.tips.dismissLabel".
  ///
  /// In en, this message translates to:
  /// **'Dismiss this tip for everyone in the household'**
  String get advice_tips_dismissLabel;

  /// Web en.json "advice.tips.dismissed".
  ///
  /// In en, this message translates to:
  /// **'Tip dismissed.'**
  String get advice_tips_dismissed;

  /// Web en.json "advice.tips.heading".
  ///
  /// In en, this message translates to:
  /// **'Tips'**
  String get advice_tips_heading;

  /// Web en.json "advice.tips.help".
  ///
  /// In en, this message translates to:
  /// **'Tips are worked out from your own figures by fixed rules, never by an outside service. A card tip appears when the card has an APR and a due day, and a checking account can pay its whole balance today and still meet every bill due from it before that date. The interest is an estimate: the balance, at the card\'s APR, for as long as its unpaid items have been carried by the due date. A tip you dismiss stays hidden for everyone in your household until the next due date or month.'**
  String get advice_tips_help;

  /// Web en.json "advice.tips.note".
  ///
  /// In en, this message translates to:
  /// **'A tip never moves money. Pay opens Pay a card, where you choose.'**
  String get advice_tips_note;

  /// Web en.json "advice.tips.payButton".
  ///
  /// In en, this message translates to:
  /// **'Pay {card}'**
  String advice_tips_payButton(String card);

  /// Web en.json "advice.tips.payCard".
  ///
  /// In en, this message translates to:
  /// **'Pay {card} {amount} from {account} before {date} to avoid about {interest} of interest.'**
  String advice_tips_payCard(
    String card,
    String amount,
    String account,
    String date,
    String interest,
  );

  /// Web en.json "advice.tips.payCardMath".
  ///
  /// In en, this message translates to:
  /// **'{amount} × {apr}% a year ÷ 365 × {days} days carried: about {interest}.'**
  String advice_tips_payCardMath(String amount, String apr, String days, String interest);

  /// Web en.json "advice.tips.runwayBefore".
  ///
  /// In en, this message translates to:
  /// **'By {date}: {bills} of bills due from it and {income} of pay expected.'**
  String advice_tips_runwayBefore(String date, String bills, String income);

  /// Web en.json "advice.tips.runwayHas".
  ///
  /// In en, this message translates to:
  /// **'{account} has {balance}.'**
  String advice_tips_runwayHas(String account, String balance);

  /// Web en.json "advice.tips.runwayLowest".
  ///
  /// In en, this message translates to:
  /// **'Paid today, it still never drops below {lowest}.'**
  String advice_tips_runwayLowest(String lowest);

  /// Web en.json "app.name".
  ///
  /// In en, this message translates to:
  /// **'Nightjar Budget'**
  String get app_name;

  /// Web en.json "app.skipToContent".
  ///
  /// In en, this message translates to:
  /// **'Skip to main content'**
  String get app_skipToContent;

  /// Web en.json "assets.action.estimate".
  ///
  /// In en, this message translates to:
  /// **'Estimate the value'**
  String get assets_action_estimate;

  /// Web en.json "assets.action.follow".
  ///
  /// In en, this message translates to:
  /// **'Follow house prices'**
  String get assets_action_follow;

  /// Web en.json "assets.action.sold".
  ///
  /// In en, this message translates to:
  /// **'I sold it'**
  String get assets_action_sold;

  /// Web en.json "assets.action.update".
  ///
  /// In en, this message translates to:
  /// **'Update the value'**
  String get assets_action_update;

  /// Web en.json "assets.add".
  ///
  /// In en, this message translates to:
  /// **'Add an asset'**
  String get assets_add;

  /// Web en.json "assets.addSomething".
  ///
  /// In en, this message translates to:
  /// **'Add something'**
  String get assets_addSomething;

  /// Web en.json "assets.buy.action".
  ///
  /// In en, this message translates to:
  /// **'Add more'**
  String get assets_buy_action;

  /// Web en.json "assets.buy.date".
  ///
  /// In en, this message translates to:
  /// **'Date bought'**
  String get assets_buy_date;

  /// Web en.json "assets.buy.done.alone".
  ///
  /// In en, this message translates to:
  /// **'Added {what}. No money moved.'**
  String assets_buy_done_alone(String what);

  /// Web en.json "assets.buy.done.from".
  ///
  /// In en, this message translates to:
  /// **'Added {what}. {amount} paid from {account}.'**
  String assets_buy_done_from(String what, String amount, String account);

  /// Web en.json "assets.buy.from".
  ///
  /// In en, this message translates to:
  /// **'From'**
  String get assets_buy_from;

  /// Web en.json "assets.buy.fromNone".
  ///
  /// In en, this message translates to:
  /// **'No account'**
  String get assets_buy_fromNone;

  /// Web en.json "assets.buy.noMoney".
  ///
  /// In en, this message translates to:
  /// **'No money will move. This records the purchase only.'**
  String get assets_buy_noMoney;

  /// Web en.json "assets.buy.paid".
  ///
  /// In en, this message translates to:
  /// **'What you paid (optional)'**
  String get assets_buy_paid;

  /// Web en.json "assets.buy.paidHint".
  ///
  /// In en, this message translates to:
  /// **'Optional. Leave blank if you\'re not sure.'**
  String get assets_buy_paidHint;

  /// Web en.json "assets.buy.paidIn".
  ///
  /// In en, this message translates to:
  /// **'What you paid, optional ({currency})'**
  String assets_buy_paidIn(String currency);

  /// Web en.json "assets.buy.quantity".
  ///
  /// In en, this message translates to:
  /// **'How much to add'**
  String get assets_buy_quantity;

  /// Web en.json "assets.buy.submit".
  ///
  /// In en, this message translates to:
  /// **'Add'**
  String get assets_buy_submit;

  /// Web en.json "assets.buy.title".
  ///
  /// In en, this message translates to:
  /// **'Add more {name}'**
  String assets_buy_title(String name);

  /// Web en.json "assets.buy.willTake".
  ///
  /// In en, this message translates to:
  /// **'The amount is taken out of this account\'s balance.'**
  String get assets_buy_willTake;

  /// Web en.json "assets.byType.heading".
  ///
  /// In en, this message translates to:
  /// **'By type'**
  String get assets_byType_heading;

  /// Web en.json "assets.chip.estimate".
  ///
  /// In en, this message translates to:
  /// **'Estimate'**
  String get assets_chip_estimate;

  /// Web en.json "assets.created".
  ///
  /// In en, this message translates to:
  /// **'{name} added.'**
  String assets_created(String name);

  /// Web en.json "assets.debt.noValue".
  ///
  /// In en, this message translates to:
  /// **'What\'s yours outright shows once this has a value.'**
  String get assets_debt_noValue;

  /// Web en.json "assets.debt.otherCurrency".
  ///
  /// In en, this message translates to:
  /// **'The loan is in another currency, so what\'s yours isn\'t worked out.'**
  String get assets_debt_otherCurrency;

  /// Web en.json "assets.debt.outright".
  ///
  /// In en, this message translates to:
  /// **'Yours outright'**
  String get assets_debt_outright;

  /// Web en.json "assets.debt.owed".
  ///
  /// In en, this message translates to:
  /// **'{debt} still owed'**
  String assets_debt_owed(String debt);

  /// Web en.json "assets.delete.confirm".
  ///
  /// In en, this message translates to:
  /// **'Delete'**
  String get assets_delete_confirm;

  /// Web en.json "assets.delete.heading".
  ///
  /// In en, this message translates to:
  /// **'Delete this asset?'**
  String get assets_delete_heading;

  /// Web en.json "assets.delete.message".
  ///
  /// In en, this message translates to:
  /// **'{name} and every value you recorded for it will be deleted. A loan it secured stays.'**
  String assets_delete_message(String name);

  /// Web en.json "assets.deleted".
  ///
  /// In en, this message translates to:
  /// **'{name} deleted.'**
  String assets_deleted(String name);

  /// Web en.json "assets.dialog.addTitle".
  ///
  /// In en, this message translates to:
  /// **'Add an asset'**
  String get assets_dialog_addTitle;

  /// Web en.json "assets.dialog.editTitle".
  ///
  /// In en, this message translates to:
  /// **'Edit asset'**
  String get assets_dialog_editTitle;

  /// Web en.json "assets.empty.body".
  ///
  /// In en, this message translates to:
  /// **'A home, a car, gold or anything you\'d sell.'**
  String get assets_empty_body;

  /// Web en.json "assets.empty.heading".
  ///
  /// In en, this message translates to:
  /// **'Nothing here yet'**
  String get assets_empty_heading;

  /// Web en.json "assets.entries.add".
  ///
  /// In en, this message translates to:
  /// **'Add an entry'**
  String get assets_entries_add;

  /// Web en.json "assets.entries.added".
  ///
  /// In en, this message translates to:
  /// **'Added. You now hold {quantity}.'**
  String assets_entries_added(String quantity);

  /// Web en.json "assets.entries.back".
  ///
  /// In en, this message translates to:
  /// **'Assets'**
  String get assets_entries_back;

  /// Web en.json "assets.entries.date".
  ///
  /// In en, this message translates to:
  /// **'Date'**
  String get assets_entries_date;

  /// Web en.json "assets.entries.delete.confirm".
  ///
  /// In en, this message translates to:
  /// **'Delete'**
  String get assets_entries_delete_confirm;

  /// Web en.json "assets.entries.delete.heading".
  ///
  /// In en, this message translates to:
  /// **'Delete this entry?'**
  String get assets_entries_delete_heading;

  /// Web en.json "assets.entries.delete.message".
  ///
  /// In en, this message translates to:
  /// **'{kind} {quantity} on {date} will be deleted.'**
  String assets_entries_delete_message(String kind, String quantity, String date);

  /// Mobile only (l10n/mobile.en.json "assets.entries.deleteFor").
  ///
  /// In en, this message translates to:
  /// **'Delete {kind} {quantity}, {date}'**
  String assets_entries_deleteFor(String kind, String quantity, String date);

  /// Web en.json "assets.entries.empty".
  ///
  /// In en, this message translates to:
  /// **'No entries yet.'**
  String get assets_entries_empty;

  /// Web en.json "assets.entries.holding".
  ///
  /// In en, this message translates to:
  /// **'You hold'**
  String get assets_entries_holding;

  /// Web en.json "assets.entries.kind".
  ///
  /// In en, this message translates to:
  /// **'What happened'**
  String get assets_entries_kind;

  /// Web en.json "assets.entries.kind.BOUGHT".
  ///
  /// In en, this message translates to:
  /// **'Bought'**
  String get assets_entries_kind_BOUGHT;

  /// Web en.json "assets.entries.kind.SOLD".
  ///
  /// In en, this message translates to:
  /// **'Sold'**
  String get assets_entries_kind_SOLD;

  /// Web en.json "assets.entries.limit".
  ///
  /// In en, this message translates to:
  /// **'This holding has 1,000 entries, the most it can have. Delete one first.'**
  String get assets_entries_limit;

  /// Web en.json "assets.entries.list".
  ///
  /// In en, this message translates to:
  /// **'Entries'**
  String get assets_entries_list;

  /// Web en.json "assets.entries.notFound".
  ///
  /// In en, this message translates to:
  /// **'That metal holding isn\'t here. It may have been deleted.'**
  String get assets_entries_notFound;

  /// Web en.json "assets.entries.qtyGrams".
  ///
  /// In en, this message translates to:
  /// **'{quantity} g'**
  String assets_entries_qtyGrams(String quantity);

  /// Web en.json "assets.entries.qtyOunces".
  ///
  /// In en, this message translates to:
  /// **'{quantity} troy oz'**
  String assets_entries_qtyOunces(String quantity);

  /// Web en.json "assets.entries.quantity".
  ///
  /// In en, this message translates to:
  /// **'Weight'**
  String get assets_entries_quantity;

  /// Mobile only (l10n/mobile.en.json "assets.entries.quantityProblem").
  ///
  /// In en, this message translates to:
  /// **'Enter a weight above zero, using digits and a dot, with up to 6 decimals.'**
  String get assets_entries_quantityProblem;

  /// Web en.json "assets.entries.removed".
  ///
  /// In en, this message translates to:
  /// **'Deleted. You now hold {quantity}.'**
  String assets_entries_removed(String quantity);

  /// Web en.json "assets.entries.save".
  ///
  /// In en, this message translates to:
  /// **'Add entry'**
  String get assets_entries_save;

  /// Web en.json "assets.entries.title".
  ///
  /// In en, this message translates to:
  /// **'Bought and sold'**
  String get assets_entries_title;

  /// Web en.json "assets.estimated.purchase".
  ///
  /// In en, this message translates to:
  /// **'Estimated: bought for {price} in {month}, about {rate}% a year'**
  String assets_estimated_purchase(String price, String month, String rate);

  /// Web en.json "assets.estimated.value".
  ///
  /// In en, this message translates to:
  /// **'Estimated from {price} in {month}, about {rate}% a year'**
  String assets_estimated_value(String price, String month, String rate);

  /// Web en.json "assets.field.chooseMetal".
  ///
  /// In en, this message translates to:
  /// **'Choose a metal'**
  String get assets_field_chooseMetal;

  /// Web en.json "assets.field.currency".
  ///
  /// In en, this message translates to:
  /// **'Currency'**
  String get assets_field_currency;

  /// Web en.json "assets.field.currencyDefault".
  ///
  /// In en, this message translates to:
  /// **'Your household\'s currency ({currency})'**
  String assets_field_currencyDefault(String currency);

  /// Web en.json "assets.field.currencyHint".
  ///
  /// In en, this message translates to:
  /// **'The currency this value is in.'**
  String get assets_field_currencyHint;

  /// Web en.json "assets.field.debt".
  ///
  /// In en, this message translates to:
  /// **'Loan it secures'**
  String get assets_field_debt;

  /// Web en.json "assets.field.debtHint".
  ///
  /// In en, this message translates to:
  /// **'A mortgage for a home, a car loan for a car. Your equity is the value less what that loan owes.'**
  String get assets_field_debtHint;

  /// Web en.json "assets.field.kind".
  ///
  /// In en, this message translates to:
  /// **'What it is'**
  String get assets_field_kind;

  /// Web en.json "assets.field.liveHint".
  ///
  /// In en, this message translates to:
  /// **'Your server looks up the spot price every few hours. The value is in US dollars.'**
  String get assets_field_liveHint;

  /// Web en.json "assets.field.liveOff".
  ///
  /// In en, this message translates to:
  /// **'Live spot prices are off on this server. Your administrator can turn them on in Admin.'**
  String get assets_field_liveOff;

  /// Web en.json "assets.field.metal".
  ///
  /// In en, this message translates to:
  /// **'Metal'**
  String get assets_field_metal;

  /// Web en.json "assets.field.name".
  ///
  /// In en, this message translates to:
  /// **'Name'**
  String get assets_field_name;

  /// Web en.json "assets.field.noDebt".
  ///
  /// In en, this message translates to:
  /// **'None'**
  String get assets_field_noDebt;

  /// Web en.json "assets.field.note".
  ///
  /// In en, this message translates to:
  /// **'Note'**
  String get assets_field_note;

  /// Web en.json "assets.field.purity".
  ///
  /// In en, this message translates to:
  /// **'Purity'**
  String get assets_field_purity;

  /// Web en.json "assets.field.purityHint".
  ///
  /// In en, this message translates to:
  /// **'As a fraction: 0.9999 for fine gold, 0.9167 for 22 carat, 0.925 for sterling silver.'**
  String get assets_field_purityHint;

  /// Web en.json "assets.field.quantity".
  ///
  /// In en, this message translates to:
  /// **'Weight'**
  String get assets_field_quantity;

  /// Web en.json "assets.field.unit".
  ///
  /// In en, this message translates to:
  /// **'Unit'**
  String get assets_field_unit;

  /// Web en.json "assets.field.valuation".
  ///
  /// In en, this message translates to:
  /// **'Value it at'**
  String get assets_field_valuation;

  /// Web en.json "assets.field.value".
  ///
  /// In en, this message translates to:
  /// **'Value'**
  String get assets_field_value;

  /// Web en.json "assets.field.valueAsOf".
  ///
  /// In en, this message translates to:
  /// **'Value as of'**
  String get assets_field_valueAsOf;

  /// Web en.json "assets.group.countOne".
  ///
  /// In en, this message translates to:
  /// **'{count} thing'**
  String assets_group_countOne(String count);

  /// Web en.json "assets.group.countOther".
  ///
  /// In en, this message translates to:
  /// **'{count} things'**
  String assets_group_countOther(String count);

  /// Web en.json "assets.group.homeAndVehicles".
  ///
  /// In en, this message translates to:
  /// **'Home and vehicles'**
  String get assets_group_homeAndVehicles;

  /// Web en.json "assets.group.homes".
  ///
  /// In en, this message translates to:
  /// **'Homes'**
  String get assets_group_homes;

  /// Web en.json "assets.group.investments".
  ///
  /// In en, this message translates to:
  /// **'Investments'**
  String get assets_group_investments;

  /// Web en.json "assets.group.metals".
  ///
  /// In en, this message translates to:
  /// **'Precious metals'**
  String get assets_group_metals;

  /// Web en.json "assets.group.other".
  ///
  /// In en, this message translates to:
  /// **'Everything else'**
  String get assets_group_other;

  /// Web en.json "assets.group.vehicles".
  ///
  /// In en, this message translates to:
  /// **'Vehicles'**
  String get assets_group_vehicles;

  /// Web en.json "assets.history.change".
  ///
  /// In en, this message translates to:
  /// **'Over this range'**
  String get assets_history_change;

  /// Web en.json "assets.history.chartLabel".
  ///
  /// In en, this message translates to:
  /// **'{metal} value over time'**
  String assets_history_chartLabel(String metal);

  /// Web en.json "assets.history.currency".
  ///
  /// In en, this message translates to:
  /// **'Values in {currency}'**
  String assets_history_currency(String currency);

  /// Web en.json "assets.history.empty".
  ///
  /// In en, this message translates to:
  /// **'No price history yet. It builds as prices come in.'**
  String get assets_history_empty;

  /// Web en.json "assets.history.heading".
  ///
  /// In en, this message translates to:
  /// **'Metals over time'**
  String get assets_history_heading;

  /// Web en.json "assets.history.liveOff".
  ///
  /// In en, this message translates to:
  /// **'Live prices are off, so this uses the daily prices stored.'**
  String get assets_history_liveOff;

  /// Web en.json "assets.history.noPrice".
  ///
  /// In en, this message translates to:
  /// **'No price yet'**
  String get assets_history_noPrice;

  /// Web en.json "assets.history.now".
  ///
  /// In en, this message translates to:
  /// **'Now'**
  String get assets_history_now;

  /// Web en.json "assets.history.range.1m".
  ///
  /// In en, this message translates to:
  /// **'1 month'**
  String get assets_history_range_1m;

  /// Web en.json "assets.history.range.1w".
  ///
  /// In en, this message translates to:
  /// **'1 week'**
  String get assets_history_range_1w;

  /// Web en.json "assets.history.range.1y".
  ///
  /// In en, this message translates to:
  /// **'1 year'**
  String get assets_history_range_1y;

  /// Web en.json "assets.history.range.3m".
  ///
  /// In en, this message translates to:
  /// **'3 months'**
  String get assets_history_range_3m;

  /// Web en.json "assets.history.range.all".
  ///
  /// In en, this message translates to:
  /// **'All'**
  String get assets_history_range_all;

  /// Web en.json "assets.history.range.label".
  ///
  /// In en, this message translates to:
  /// **'Time range'**
  String get assets_history_range_label;

  /// Web en.json "assets.history.resolution.daily".
  ///
  /// In en, this message translates to:
  /// **'One point a day'**
  String get assets_history_resolution_daily;

  /// Web en.json "assets.history.resolution.four-hourly".
  ///
  /// In en, this message translates to:
  /// **'One point every 4 hours'**
  String get assets_history_resolution_four_hourly;

  /// Web en.json "assets.history.resolution.monthly".
  ///
  /// In en, this message translates to:
  /// **'One point a month'**
  String get assets_history_resolution_monthly;

  /// Web en.json "assets.history.resolution.readings".
  ///
  /// In en, this message translates to:
  /// **'Every price update'**
  String get assets_history_resolution_readings;

  /// Web en.json "assets.history.resolution.weekly".
  ///
  /// In en, this message translates to:
  /// **'One point a week'**
  String get assets_history_resolution_weekly;

  /// Web en.json "assets.history.said".
  ///
  /// In en, this message translates to:
  /// **'{metal}: {from} on {fromDate} to {to} on {toDate}'**
  String assets_history_said(String metal, String from, String fromDate, String to, String toDate);

  /// Web en.json "assets.history.total".
  ///
  /// In en, this message translates to:
  /// **'Total'**
  String get assets_history_total;

  /// Web en.json "assets.history2.accountUnknown".
  ///
  /// In en, this message translates to:
  /// **'an account'**
  String get assets_history2_accountUnknown;

  /// Web en.json "assets.history2.bought".
  ///
  /// In en, this message translates to:
  /// **'Bought {quantity}'**
  String assets_history2_bought(String quantity);

  /// Web en.json "assets.history2.deleteAlone".
  ///
  /// In en, this message translates to:
  /// **'{quantity} bought on {date} is removed. No account changes.'**
  String assets_history2_deleteAlone(String quantity, String date);

  /// Web en.json "assets.history2.deleteFrom".
  ///
  /// In en, this message translates to:
  /// **'{quantity} is removed, and {amount} goes back into {account}.'**
  String assets_history2_deleteFrom(String quantity, String amount, String account);

  /// Web en.json "assets.history2.deleteHeading".
  ///
  /// In en, this message translates to:
  /// **'Delete this purchase?'**
  String get assets_history2_deleteHeading;

  /// Web en.json "assets.history2.empty".
  ///
  /// In en, this message translates to:
  /// **'Nothing recorded yet.'**
  String get assets_history2_empty;

  /// Web en.json "assets.history2.from".
  ///
  /// In en, this message translates to:
  /// **'From {account}'**
  String assets_history2_from(String account);

  /// Web en.json "assets.history2.heading".
  ///
  /// In en, this message translates to:
  /// **'History'**
  String get assets_history2_heading;

  /// Web en.json "assets.history2.into".
  ///
  /// In en, this message translates to:
  /// **'Into {account}'**
  String assets_history2_into(String account);

  /// Web en.json "assets.history2.link".
  ///
  /// In en, this message translates to:
  /// **'Buy and sell'**
  String get assets_history2_link;

  /// Web en.json "assets.history2.noAccount".
  ///
  /// In en, this message translates to:
  /// **'No account changed'**
  String get assets_history2_noAccount;

  /// Web en.json "assets.history2.noPrice".
  ///
  /// In en, this message translates to:
  /// **'No price recorded'**
  String get assets_history2_noPrice;

  /// Web en.json "assets.history2.opening".
  ///
  /// In en, this message translates to:
  /// **'Owned before {date}'**
  String assets_history2_opening(String date);

  /// Web en.json "assets.history2.paid".
  ///
  /// In en, this message translates to:
  /// **'Paid {amount}'**
  String assets_history2_paid(String amount);

  /// Web en.json "assets.history2.paidIn".
  ///
  /// In en, this message translates to:
  /// **'What you paid ({currency})'**
  String assets_history2_paidIn(String currency);

  /// Web en.json "assets.history2.paidNote".
  ///
  /// In en, this message translates to:
  /// **'This records the price only. No money moves.'**
  String get assets_history2_paidNote;

  /// Web en.json "assets.history2.paidSaved".
  ///
  /// In en, this message translates to:
  /// **'Saved. What you paid is recorded.'**
  String get assets_history2_paidSaved;

  /// Web en.json "assets.history2.paidTitle".
  ///
  /// In en, this message translates to:
  /// **'What you paid'**
  String get assets_history2_paidTitle;

  /// Web en.json "assets.history2.received".
  ///
  /// In en, this message translates to:
  /// **'Received {amount}'**
  String assets_history2_received(String amount);

  /// Web en.json "assets.history2.setPaid".
  ///
  /// In en, this message translates to:
  /// **'Set what you paid'**
  String get assets_history2_setPaid;

  /// Web en.json "assets.history2.sold".
  ///
  /// In en, this message translates to:
  /// **'Sold {quantity}'**
  String assets_history2_sold(String quantity);

  /// Web en.json "assets.history2.soldNote".
  ///
  /// In en, this message translates to:
  /// **'You\'ve sold all of this. Add more to hold it again.'**
  String get assets_history2_soldNote;

  /// Web en.json "assets.history2.title".
  ///
  /// In en, this message translates to:
  /// **'Buy and sell'**
  String get assets_history2_title;

  /// Web en.json "assets.history2.undoAlone".
  ///
  /// In en, this message translates to:
  /// **'{quantity} is added back. No account changes.'**
  String assets_history2_undoAlone(String quantity);

  /// Web en.json "assets.history2.undoHeading".
  ///
  /// In en, this message translates to:
  /// **'Undo this sale?'**
  String get assets_history2_undoHeading;

  /// Web en.json "assets.history2.undoInto".
  ///
  /// In en, this message translates to:
  /// **'{quantity} is added back, and {amount} comes out of {account}.'**
  String assets_history2_undoInto(String quantity, String amount, String account);

  /// Web en.json "assets.history2.undoSale".
  ///
  /// In en, this message translates to:
  /// **'Undo sale'**
  String get assets_history2_undoSale;

  /// Web en.json "assets.history2.undone".
  ///
  /// In en, this message translates to:
  /// **'Sale undone. You now hold {quantity}.'**
  String assets_history2_undone(String quantity);

  /// Web en.json "assets.index.area".
  ///
  /// In en, this message translates to:
  /// **'Area'**
  String get assets_index_area;

  /// Web en.json "assets.index.area.METRO".
  ///
  /// In en, this message translates to:
  /// **'Metro area'**
  String get assets_index_area_METRO;

  /// Web en.json "assets.index.area.STATE".
  ///
  /// In en, this message translates to:
  /// **'State'**
  String get assets_index_area_STATE;

  /// Web en.json "assets.index.choosePlace".
  ///
  /// In en, this message translates to:
  /// **'Choose one'**
  String get assets_index_choosePlace;

  /// Web en.json "assets.index.follow".
  ///
  /// In en, this message translates to:
  /// **'Follow house prices in your area'**
  String get assets_index_follow;

  /// Web en.json "assets.index.fromValue".
  ///
  /// In en, this message translates to:
  /// **'It starts from the value and date above, such as what you paid and when.'**
  String get assets_index_fromValue;

  /// Web en.json "assets.index.heldBack".
  ///
  /// In en, this message translates to:
  /// **'The latest figures moved this estimate more than expected, so the last one is kept.'**
  String get assets_index_heldBack;

  /// Web en.json "assets.index.legend".
  ///
  /// In en, this message translates to:
  /// **'House price index'**
  String get assets_index_legend;

  /// Web en.json "assets.index.notYet".
  ///
  /// In en, this message translates to:
  /// **'Your server hasn’t downloaded the index yet. Try again in a few minutes.'**
  String get assets_index_notYet;

  /// Web en.json "assets.index.place".
  ///
  /// In en, this message translates to:
  /// **'Place'**
  String get assets_index_place;

  /// Web en.json "assets.index.sends".
  ///
  /// In en, this message translates to:
  /// **'Downloads a public price index. Sends nothing about your home.'**
  String get assets_index_sends;

  /// Web en.json "assets.index.typedStops".
  ///
  /// In en, this message translates to:
  /// **'Typing a new value later stops this. Tick it again to follow from the new value.'**
  String get assets_index_typedStops;

  /// Web en.json "assets.index.waiting".
  ///
  /// In en, this message translates to:
  /// **'Follows house prices in {place}. No newer figures yet.'**
  String assets_index_waiting(String place);

  /// Web en.json "assets.index.waitingNoPlace".
  ///
  /// In en, this message translates to:
  /// **'Follows the house price index. No newer figures yet.'**
  String get assets_index_waitingNoPlace;

  /// Web en.json "assets.index.what".
  ///
  /// In en, this message translates to:
  /// **'Your home’s value moves with FHFA’s index for your state or metro area.'**
  String get assets_index_what;

  /// Web en.json "assets.invest.add".
  ///
  /// In en, this message translates to:
  /// **'Add holding'**
  String get assets_invest_add;

  /// Web en.json "assets.invest.addEntry".
  ///
  /// In en, this message translates to:
  /// **'Add'**
  String get assets_invest_addEntry;

  /// Web en.json "assets.invest.addHeading".
  ///
  /// In en, this message translates to:
  /// **'Add a holding'**
  String get assets_invest_addHeading;

  /// Web en.json "assets.invest.added".
  ///
  /// In en, this message translates to:
  /// **'{name} added.'**
  String assets_invest_added(String name);

  /// Web en.json "assets.invest.allocation".
  ///
  /// In en, this message translates to:
  /// **'By type'**
  String get assets_invest_allocation;

  /// Web en.json "assets.invest.allocationUnpriced".
  ///
  /// In en, this message translates to:
  /// **'{count} without a price aren’t in this.'**
  String assets_invest_allocationUnpriced(String count);

  /// Web en.json "assets.invest.amount".
  ///
  /// In en, this message translates to:
  /// **'Amount'**
  String get assets_invest_amount;

  /// Web en.json "assets.invest.amountProblem".
  ///
  /// In en, this message translates to:
  /// **'Enter an amount above zero.'**
  String get assets_invest_amountProblem;

  /// Web en.json "assets.invest.bankNote".
  ///
  /// In en, this message translates to:
  /// **'Your bank sets this value on every sync. The holdings show what it’s made of.'**
  String get assets_invest_bankNote;

  /// Web en.json "assets.invest.bankValuedHint".
  ///
  /// In en, this message translates to:
  /// **'Your bank sets this value, so it can’t be worked out from what it holds.'**
  String get assets_invest_bankValuedHint;

  /// Web en.json "assets.invest.cash".
  ///
  /// In en, this message translates to:
  /// **'Cash'**
  String get assets_invest_cash;

  /// Web en.json "assets.invest.changeDown".
  ///
  /// In en, this message translates to:
  /// **'Down {amount}'**
  String assets_invest_changeDown(String amount);

  /// Web en.json "assets.invest.changeNone".
  ///
  /// In en, this message translates to:
  /// **'No change'**
  String get assets_invest_changeNone;

  /// Web en.json "assets.invest.changeOver".
  ///
  /// In en, this message translates to:
  /// **'Change over'**
  String get assets_invest_changeOver;

  /// Web en.json "assets.invest.changeUp".
  ///
  /// In en, this message translates to:
  /// **'Up {amount}'**
  String assets_invest_changeUp(String amount);

  /// Web en.json "assets.invest.currencyHint".
  ///
  /// In en, this message translates to:
  /// **'Prices looked up online are in US dollars, so they only apply in USD.'**
  String get assets_invest_currencyHint;

  /// Web en.json "assets.invest.date".
  ///
  /// In en, this message translates to:
  /// **'Date'**
  String get assets_invest_date;

  /// Web en.json "assets.invest.delete".
  ///
  /// In en, this message translates to:
  /// **'Delete holding'**
  String get assets_invest_delete;

  /// Web en.json "assets.invest.deleteBody".
  ///
  /// In en, this message translates to:
  /// **'{name} and everything recorded for it will be deleted. No money moves.'**
  String assets_invest_deleteBody(String name);

  /// Mobile only (l10n/mobile.en.json "assets.invest.deleteEntryFor").
  ///
  /// In en, this message translates to:
  /// **'Delete {entry}'**
  String assets_invest_deleteEntryFor(String entry);

  /// Web en.json "assets.invest.deleteHeading".
  ///
  /// In en, this message translates to:
  /// **'Delete this holding?'**
  String get assets_invest_deleteHeading;

  /// Web en.json "assets.invest.deleted".
  ///
  /// In en, this message translates to:
  /// **'{name} deleted.'**
  String assets_invest_deleted(String name);

  /// Web en.json "assets.invest.details".
  ///
  /// In en, this message translates to:
  /// **'Details'**
  String get assets_invest_details;

  /// Mobile only (l10n/mobile.en.json "assets.invest.detailsFor").
  ///
  /// In en, this message translates to:
  /// **'{name}, details'**
  String assets_invest_detailsFor(String name);

  /// Web en.json "assets.invest.entries".
  ///
  /// In en, this message translates to:
  /// **'Bought and sold'**
  String get assets_invest_entries;

  /// Web en.json "assets.invest.entry.added".
  ///
  /// In en, this message translates to:
  /// **'Added {quantity}'**
  String assets_invest_entry_added(String quantity);

  /// Web en.json "assets.invest.entry.bought".
  ///
  /// In en, this message translates to:
  /// **'Bought {quantity}'**
  String assets_invest_entry_bought(String quantity);

  /// Web en.json "assets.invest.entry.fromBank".
  ///
  /// In en, this message translates to:
  /// **'{date} · from your bank'**
  String assets_invest_entry_fromBank(String date);

  /// Web en.json "assets.invest.entry.heldFromBank".
  ///
  /// In en, this message translates to:
  /// **'{held} · from your bank'**
  String assets_invest_entry_heldFromBank(String held);

  /// Web en.json "assets.invest.entry.sold".
  ///
  /// In en, this message translates to:
  /// **'Sold {quantity}'**
  String assets_invest_entry_sold(String quantity);

  /// Web en.json "assets.invest.entry.takenOut".
  ///
  /// In en, this message translates to:
  /// **'Took out {quantity}'**
  String assets_invest_entry_takenOut(String quantity);

  /// Web en.json "assets.invest.entryAdded".
  ///
  /// In en, this message translates to:
  /// **'Entry added.'**
  String get assets_invest_entryAdded;

  /// Web en.json "assets.invest.entryDeleted".
  ///
  /// In en, this message translates to:
  /// **'Entry deleted.'**
  String get assets_invest_entryDeleted;

  /// Web en.json "assets.invest.entryKind".
  ///
  /// In en, this message translates to:
  /// **'What happened'**
  String get assets_invest_entryKind;

  /// Web en.json "assets.invest.feedOff".
  ///
  /// In en, this message translates to:
  /// **'Type a price for each holding, or ask your administrator about prices.'**
  String get assets_invest_feedOff;

  /// Web en.json "assets.invest.feedOn".
  ///
  /// In en, this message translates to:
  /// **'Closing prices come from {host}, as your administrator allowed.'**
  String assets_invest_feedOn(String host);

  /// Web en.json "assets.invest.fromHoldings".
  ///
  /// In en, this message translates to:
  /// **'From what it holds'**
  String get assets_invest_fromHoldings;

  /// Web en.json "assets.invest.fromYourBank".
  ///
  /// In en, this message translates to:
  /// **'From your bank'**
  String get assets_invest_fromYourBank;

  /// Web en.json "assets.invest.heldSince".
  ///
  /// In en, this message translates to:
  /// **'Held since'**
  String get assets_invest_heldSince;

  /// Web en.json "assets.invest.holdings".
  ///
  /// In en, this message translates to:
  /// **'What it holds'**
  String get assets_invest_holdings;

  /// Web en.json "assets.invest.kind.added".
  ///
  /// In en, this message translates to:
  /// **'Added'**
  String get assets_invest_kind_added;

  /// Web en.json "assets.invest.kind.bought".
  ///
  /// In en, this message translates to:
  /// **'Bought'**
  String get assets_invest_kind_bought;

  /// Web en.json "assets.invest.kind.sold".
  ///
  /// In en, this message translates to:
  /// **'Sold'**
  String get assets_invest_kind_sold;

  /// Web en.json "assets.invest.kind.takenOut".
  ///
  /// In en, this message translates to:
  /// **'Taken out'**
  String get assets_invest_kind_takenOut;

  /// Web en.json "assets.invest.manualNote".
  ///
  /// In en, this message translates to:
  /// **'You type this value. Add a holding to work it out from what it holds.'**
  String get assets_invest_manualNote;

  /// Web en.json "assets.invest.name".
  ///
  /// In en, this message translates to:
  /// **'Name, optional'**
  String get assets_invest_name;

  /// Web en.json "assets.invest.noMoney".
  ///
  /// In en, this message translates to:
  /// **'This records what it holds. No money moves, so no account changes.'**
  String get assets_invest_noMoney;

  /// Web en.json "assets.invest.noPrice".
  ///
  /// In en, this message translates to:
  /// **'No price yet'**
  String get assets_invest_noPrice;

  /// Web en.json "assets.invest.noValue".
  ///
  /// In en, this message translates to:
  /// **'No price'**
  String get assets_invest_noValue;

  /// Web en.json "assets.invest.none".
  ///
  /// In en, this message translates to:
  /// **'Nothing yet. Add the funds, shares and cash it holds below.'**
  String get assets_invest_none;

  /// Web en.json "assets.invest.noneYet".
  ///
  /// In en, this message translates to:
  /// **'No holdings yet'**
  String get assets_invest_noneYet;

  /// Web en.json "assets.invest.notFound".
  ///
  /// In en, this message translates to:
  /// **'That investment isn’t here.'**
  String get assets_invest_notFound;

  /// Web en.json "assets.invest.price.BANK".
  ///
  /// In en, this message translates to:
  /// **'from your bank'**
  String get assets_invest_price_BANK;

  /// Web en.json "assets.invest.price.FEED".
  ///
  /// In en, this message translates to:
  /// **'closing price'**
  String get assets_invest_price_FEED;

  /// Web en.json "assets.invest.price.MANUAL".
  ///
  /// In en, this message translates to:
  /// **'typed'**
  String get assets_invest_price_MANUAL;

  /// Web en.json "assets.invest.priceHint".
  ///
  /// In en, this message translates to:
  /// **'Leave it blank if prices arrive by themselves.'**
  String get assets_invest_priceHint;

  /// Web en.json "assets.invest.priceLine".
  ///
  /// In en, this message translates to:
  /// **'{price} a share · {source} · {date}'**
  String assets_invest_priceLine(String price, String source, String date);

  /// Web en.json "assets.invest.priceOptional".
  ///
  /// In en, this message translates to:
  /// **'Price per share, optional ({currency})'**
  String assets_invest_priceOptional(String currency);

  /// Web en.json "assets.invest.pricePer".
  ///
  /// In en, this message translates to:
  /// **'Price per share ({currency})'**
  String assets_invest_pricePer(String currency);

  /// Web en.json "assets.invest.priceProblem".
  ///
  /// In en, this message translates to:
  /// **'Enter a price above zero, with up to 4 decimal places.'**
  String get assets_invest_priceProblem;

  /// Web en.json "assets.invest.priceSet".
  ///
  /// In en, this message translates to:
  /// **'Price set for {name}.'**
  String assets_invest_priceSet(String name);

  /// Web en.json "assets.invest.quantity".
  ///
  /// In en, this message translates to:
  /// **'Shares or units'**
  String get assets_invest_quantity;

  /// Web en.json "assets.invest.quantityProblem".
  ///
  /// In en, this message translates to:
  /// **'Enter a number above zero, with up to 8 decimal places.'**
  String get assets_invest_quantityProblem;

  /// Web en.json "assets.invest.saveType".
  ///
  /// In en, this message translates to:
  /// **'Save type'**
  String get assets_invest_saveType;

  /// Web en.json "assets.invest.setPrice".
  ///
  /// In en, this message translates to:
  /// **'Set price'**
  String get assets_invest_setPrice;

  /// Web en.json "assets.invest.shares".
  ///
  /// In en, this message translates to:
  /// **'{quantity} shares'**
  String assets_invest_shares(String quantity);

  /// Web en.json "assets.invest.ticker".
  ///
  /// In en, this message translates to:
  /// **'Ticker or fund code'**
  String get assets_invest_ticker;

  /// Web en.json "assets.invest.tickerHint".
  ///
  /// In en, this message translates to:
  /// **'As your broker shows it: VTI, BRK.B, VFIAX'**
  String get assets_invest_tickerHint;

  /// Web en.json "assets.invest.tickerProblem".
  ///
  /// In en, this message translates to:
  /// **'Enter a ticker of up to 15 letters, numbers, dots or dashes.'**
  String get assets_invest_tickerProblem;

  /// Web en.json "assets.invest.title".
  ///
  /// In en, this message translates to:
  /// **'Holdings'**
  String get assets_invest_title;

  /// Web en.json "assets.invest.type.BOND".
  ///
  /// In en, this message translates to:
  /// **'Bond'**
  String get assets_invest_type_BOND;

  /// Web en.json "assets.invest.type.CASH".
  ///
  /// In en, this message translates to:
  /// **'Cash'**
  String get assets_invest_type_CASH;

  /// Web en.json "assets.invest.type.FUND".
  ///
  /// In en, this message translates to:
  /// **'Fund'**
  String get assets_invest_type_FUND;

  /// Web en.json "assets.invest.type.OTHER".
  ///
  /// In en, this message translates to:
  /// **'Other'**
  String get assets_invest_type_OTHER;

  /// Web en.json "assets.invest.type.STOCK".
  ///
  /// In en, this message translates to:
  /// **'Stock'**
  String get assets_invest_type_STOCK;

  /// Web en.json "assets.invest.typeLabel".
  ///
  /// In en, this message translates to:
  /// **'Type'**
  String get assets_invest_typeLabel;

  /// Web en.json "assets.invest.typeSaved".
  ///
  /// In en, this message translates to:
  /// **'Type saved for {name}.'**
  String assets_invest_typeSaved(String name);

  /// Web en.json "assets.invest.unpriced".
  ///
  /// In en, this message translates to:
  /// **'{count} holdings have no price, so they aren’t counted'**
  String assets_invest_unpriced(String count);

  /// Web en.json "assets.invest.unpricedOne".
  ///
  /// In en, this message translates to:
  /// **'1 holding has no price, so it isn’t counted'**
  String get assets_invest_unpricedOne;

  /// Web en.json "assets.invest.valuationHint".
  ///
  /// In en, this message translates to:
  /// **'From what it holds: add each fund or share, and its value follows the prices.'**
  String get assets_invest_valuationHint;

  /// Web en.json "assets.invest.valueHeading".
  ///
  /// In en, this message translates to:
  /// **'Value'**
  String get assets_invest_valueHeading;

  /// Web en.json "assets.jump.label".
  ///
  /// In en, this message translates to:
  /// **'Go to a group'**
  String get assets_jump_label;

  /// Web en.json "assets.kind.INVESTMENT".
  ///
  /// In en, this message translates to:
  /// **'Investments'**
  String get assets_kind_INVESTMENT;

  /// Web en.json "assets.kind.OTHER".
  ///
  /// In en, this message translates to:
  /// **'Other assets'**
  String get assets_kind_OTHER;

  /// Web en.json "assets.kind.PRECIOUS_METAL".
  ///
  /// In en, this message translates to:
  /// **'Precious metals'**
  String get assets_kind_PRECIOUS_METAL;

  /// Web en.json "assets.kind.PROPERTY".
  ///
  /// In en, this message translates to:
  /// **'Homes and property'**
  String get assets_kind_PROPERTY;

  /// Web en.json "assets.kind.VEHICLE".
  ///
  /// In en, this message translates to:
  /// **'Vehicles'**
  String get assets_kind_VEHICLE;

  /// Web en.json "assets.meta.grams".
  ///
  /// In en, this message translates to:
  /// **'{quantity} g of {metal}'**
  String assets_meta_grams(String quantity, String metal);

  /// Web en.json "assets.meta.ounces".
  ///
  /// In en, this message translates to:
  /// **'{quantity} oz of {metal}'**
  String assets_meta_ounces(String quantity, String metal);

  /// Web en.json "assets.meta.tied".
  ///
  /// In en, this message translates to:
  /// **'{kind} · tied to the {debt}'**
  String assets_meta_tied(String kind, String debt);

  /// Web en.json "assets.metal.GOLD".
  ///
  /// In en, this message translates to:
  /// **'Gold'**
  String get assets_metal_GOLD;

  /// Web en.json "assets.metal.PALLADIUM".
  ///
  /// In en, this message translates to:
  /// **'Palladium'**
  String get assets_metal_PALLADIUM;

  /// Web en.json "assets.metal.PLATINUM".
  ///
  /// In en, this message translates to:
  /// **'Platinum'**
  String get assets_metal_PLATINUM;

  /// Web en.json "assets.metal.SILVER".
  ///
  /// In en, this message translates to:
  /// **'Silver'**
  String get assets_metal_SILVER;

  /// Web en.json "assets.metalName.GOLD".
  ///
  /// In en, this message translates to:
  /// **'gold'**
  String get assets_metalName_GOLD;

  /// Web en.json "assets.metalName.PALLADIUM".
  ///
  /// In en, this message translates to:
  /// **'palladium'**
  String get assets_metalName_PALLADIUM;

  /// Web en.json "assets.metalName.PLATINUM".
  ///
  /// In en, this message translates to:
  /// **'platinum'**
  String get assets_metalName_PLATINUM;

  /// Web en.json "assets.metalName.SILVER".
  ///
  /// In en, this message translates to:
  /// **'silver'**
  String get assets_metalName_SILVER;

  /// Web en.json "assets.noPriceYet".
  ///
  /// In en, this message translates to:
  /// **'No spot price yet. It appears within a few minutes of live prices being turned on.'**
  String get assets_noPriceYet;

  /// Web en.json "assets.noValue".
  ///
  /// In en, this message translates to:
  /// **'No value yet'**
  String get assets_noValue;

  /// Web en.json "assets.noValueShort".
  ///
  /// In en, this message translates to:
  /// **'No value yet'**
  String get assets_noValueShort;

  /// Web en.json "assets.notInTotal".
  ///
  /// In en, this message translates to:
  /// **'In {currency}: shown here, not added to your net worth.'**
  String assets_notInTotal(String currency);

  /// Web en.json "assets.noun.INVESTMENT".
  ///
  /// In en, this message translates to:
  /// **'Investment'**
  String get assets_noun_INVESTMENT;

  /// Web en.json "assets.noun.OTHER".
  ///
  /// In en, this message translates to:
  /// **'Other'**
  String get assets_noun_OTHER;

  /// Web en.json "assets.noun.PROPERTY".
  ///
  /// In en, this message translates to:
  /// **'Home'**
  String get assets_noun_PROPERTY;

  /// Web en.json "assets.noun.VEHICLE".
  ///
  /// In en, this message translates to:
  /// **'Vehicle'**
  String get assets_noun_VEHICLE;

  /// Web en.json "assets.overTime.heading".
  ///
  /// In en, this message translates to:
  /// **'Value over time'**
  String get assets_overTime_heading;

  /// Web en.json "assets.overTime.line".
  ///
  /// In en, this message translates to:
  /// **'Things you own'**
  String get assets_overTime_line;

  /// Web en.json "assets.overTime.note".
  ///
  /// In en, this message translates to:
  /// **'What everything here was worth at each month end.'**
  String get assets_overTime_note;

  /// Web en.json "assets.overTime.said".
  ///
  /// In en, this message translates to:
  /// **'Things you own: {from} in {fromMonth} to {to} in {toMonth}'**
  String assets_overTime_said(String from, String fromMonth, String to, String toMonth);

  /// Mobile only (l10n/mobile.en.json "assets.phone.holdingFor").
  ///
  /// In en, this message translates to:
  /// **'Buy and sell, {name}'**
  String assets_phone_holdingFor(String name);

  /// Mobile only (l10n/mobile.en.json "assets.phone.needsAmount").
  ///
  /// In en, this message translates to:
  /// **'An account needs an amount above zero.'**
  String get assets_phone_needsAmount;

  /// Mobile only (l10n/mobile.en.json "assets.phone.noMatching").
  ///
  /// In en, this message translates to:
  /// **'No open account is in {currency}, so no money can move.'**
  String assets_phone_noMatching(String currency);

  /// Mobile only (l10n/mobile.en.json "assets.phone.setPriceFor").
  ///
  /// In en, this message translates to:
  /// **'Set what you paid, {quantity} owned before {date}'**
  String assets_phone_setPriceFor(String quantity, String date);

  /// Mobile only (l10n/mobile.en.json "assets.phone.undoEntryFor").
  ///
  /// In en, this message translates to:
  /// **'Undo {kind} {quantity}, {date}'**
  String assets_phone_undoEntryFor(String kind, String quantity, String date);

  /// Mobile only (l10n/mobile.en.json "assets.phone.undoSaleFor").
  ///
  /// In en, this message translates to:
  /// **'Undo sale of {name}'**
  String assets_phone_undoSaleFor(String name);

  /// Mobile only (l10n/mobile.en.json "assets.phone.wholeNote").
  ///
  /// In en, this message translates to:
  /// **'The whole asset is sold. It moves to Sold and keeps its history.'**
  String get assets_phone_wholeNote;

  /// Web en.json "assets.saved".
  ///
  /// In en, this message translates to:
  /// **'{name} saved.'**
  String assets_saved(String name);

  /// Web en.json "assets.sell.action".
  ///
  /// In en, this message translates to:
  /// **'Sell'**
  String get assets_sell_action;

  /// Web en.json "assets.sell.amount".
  ///
  /// In en, this message translates to:
  /// **'What you got'**
  String get assets_sell_amount;

  /// Web en.json "assets.sell.amountIn".
  ///
  /// In en, this message translates to:
  /// **'What you got ({currency})'**
  String assets_sell_amountIn(String currency);

  /// Web en.json "assets.sell.date".
  ///
  /// In en, this message translates to:
  /// **'Date sold'**
  String get assets_sell_date;

  /// Web en.json "assets.sell.done.alone".
  ///
  /// In en, this message translates to:
  /// **'Sold {what} for {amount}. No money moved.'**
  String assets_sell_done_alone(String what, String amount);

  /// Web en.json "assets.sell.done.into".
  ///
  /// In en, this message translates to:
  /// **'Sold {what} for {amount} into {account}.'**
  String assets_sell_done_into(String what, String amount, String account);

  /// Web en.json "assets.sell.even".
  ///
  /// In en, this message translates to:
  /// **'No gain or loss.'**
  String get assets_sell_even;

  /// Web en.json "assets.sell.gain".
  ///
  /// In en, this message translates to:
  /// **'Gain {amount}.'**
  String assets_sell_gain(String amount);

  /// Web en.json "assets.sell.into".
  ///
  /// In en, this message translates to:
  /// **'Into'**
  String get assets_sell_into;

  /// Web en.json "assets.sell.intoNone".
  ///
  /// In en, this message translates to:
  /// **'No account'**
  String get assets_sell_intoNone;

  /// Web en.json "assets.sell.listHeading".
  ///
  /// In en, this message translates to:
  /// **'Sold'**
  String get assets_sell_listHeading;

  /// Web en.json "assets.sell.loss".
  ///
  /// In en, this message translates to:
  /// **'Loss {amount}.'**
  String assets_sell_loss(String amount);

  /// Web en.json "assets.sell.noMoney".
  ///
  /// In en, this message translates to:
  /// **'No money will move. This records the sale only.'**
  String get assets_sell_noMoney;

  /// Web en.json "assets.sell.quantity".
  ///
  /// In en, this message translates to:
  /// **'How much to sell'**
  String get assets_sell_quantity;

  /// Web en.json "assets.sell.quantityHint".
  ///
  /// In en, this message translates to:
  /// **'Leave blank to sell all {held}.'**
  String assets_sell_quantityHint(String held);

  /// Web en.json "assets.sell.soldNoDate".
  ///
  /// In en, this message translates to:
  /// **'Sold'**
  String get assets_sell_soldNoDate;

  /// Web en.json "assets.sell.soldNote".
  ///
  /// In en, this message translates to:
  /// **'This is sold. Undo the sale to count it again.'**
  String get assets_sell_soldNote;

  /// Web en.json "assets.sell.soldOn".
  ///
  /// In en, this message translates to:
  /// **'Sold {date} for {amount}'**
  String assets_sell_soldOn(String date, String amount);

  /// Web en.json "assets.sell.soldOnly".
  ///
  /// In en, this message translates to:
  /// **'Sold {date}'**
  String assets_sell_soldOnly(String date);

  /// Web en.json "assets.sell.submit".
  ///
  /// In en, this message translates to:
  /// **'Sell'**
  String get assets_sell_submit;

  /// Web en.json "assets.sell.title".
  ///
  /// In en, this message translates to:
  /// **'Sell {name}'**
  String assets_sell_title(String name);

  /// Web en.json "assets.sell.undo".
  ///
  /// In en, this message translates to:
  /// **'Undo sale'**
  String get assets_sell_undo;

  /// Web en.json "assets.sell.undoAlone".
  ///
  /// In en, this message translates to:
  /// **'{name} is back in your assets. No account changes.'**
  String assets_sell_undoAlone(String name);

  /// Web en.json "assets.sell.undoHeading".
  ///
  /// In en, this message translates to:
  /// **'Undo this sale?'**
  String get assets_sell_undoHeading;

  /// Web en.json "assets.sell.undoInto".
  ///
  /// In en, this message translates to:
  /// **'{name} is back in your assets, and {amount} comes out of {account}.'**
  String assets_sell_undoInto(String name, String amount, String account);

  /// Web en.json "assets.sell.undone".
  ///
  /// In en, this message translates to:
  /// **'Sale undone. {name} is back in your assets.'**
  String assets_sell_undone(String name);

  /// Web en.json "assets.sell.willAdd".
  ///
  /// In en, this message translates to:
  /// **'The amount is added to this account\'s balance.'**
  String get assets_sell_willAdd;

  /// Web en.json "assets.source.bank".
  ///
  /// In en, this message translates to:
  /// **'From your bank · {date}'**
  String assets_source_bank(String date);

  /// Web en.json "assets.source.estimate".
  ///
  /// In en, this message translates to:
  /// **'Estimate · {date}'**
  String assets_source_estimate(String date);

  /// Web en.json "assets.source.live".
  ///
  /// In en, this message translates to:
  /// **'Live price · {whenValue}'**
  String assets_source_live(String whenValue);

  /// Web en.json "assets.source.yours".
  ///
  /// In en, this message translates to:
  /// **'Your value · {date}'**
  String assets_source_yours(String date);

  /// Web en.json "assets.title".
  ///
  /// In en, this message translates to:
  /// **'Things you own'**
  String get assets_title;

  /// Web en.json "assets.unit.GRAM".
  ///
  /// In en, this message translates to:
  /// **'grams'**
  String get assets_unit_GRAM;

  /// Web en.json "assets.unit.TROY_OUNCE".
  ///
  /// In en, this message translates to:
  /// **'troy oz'**
  String get assets_unit_TROY_OUNCE;

  /// Web en.json "assets.updated".
  ///
  /// In en, this message translates to:
  /// **'Updated {month}'**
  String assets_updated(String month);

  /// Web en.json "assets.valuation.HOLDINGS".
  ///
  /// In en, this message translates to:
  /// **'From what it holds'**
  String get assets_valuation_HOLDINGS;

  /// Web en.json "assets.valuation.LIVE_PRICE".
  ///
  /// In en, this message translates to:
  /// **'The live spot price'**
  String get assets_valuation_LIVE_PRICE;

  /// Web en.json "assets.valuation.MANUAL".
  ///
  /// In en, this message translates to:
  /// **'A value I type'**
  String get assets_valuation_MANUAL;

  /// Web en.json "assets.values.add".
  ///
  /// In en, this message translates to:
  /// **'Add a value'**
  String get assets_values_add;

  /// Web en.json "assets.values.added".
  ///
  /// In en, this message translates to:
  /// **'Value added.'**
  String get assets_values_added;

  /// Web en.json "assets.values.back".
  ///
  /// In en, this message translates to:
  /// **'Assets'**
  String get assets_values_back;

  /// Web en.json "assets.values.chartLabel".
  ///
  /// In en, this message translates to:
  /// **'{name} value over time'**
  String assets_values_chartLabel(String name);

  /// Web en.json "assets.values.date".
  ///
  /// In en, this message translates to:
  /// **'Date'**
  String get assets_values_date;

  /// Web en.json "assets.values.dateFuture".
  ///
  /// In en, this message translates to:
  /// **'Choose today or an earlier date.'**
  String get assets_values_dateFuture;

  /// Web en.json "assets.values.delete.confirm".
  ///
  /// In en, this message translates to:
  /// **'Delete'**
  String get assets_values_delete_confirm;

  /// Web en.json "assets.values.delete.heading".
  ///
  /// In en, this message translates to:
  /// **'Delete this value?'**
  String get assets_values_delete_heading;

  /// Web en.json "assets.values.delete.message".
  ///
  /// In en, this message translates to:
  /// **'{value} on {date} will be deleted.'**
  String assets_values_delete_message(String value, String date);

  /// Mobile only (l10n/mobile.en.json "assets.values.deleteFor").
  ///
  /// In en, this message translates to:
  /// **'Delete value {value}, {date}'**
  String assets_values_deleteFor(String value, String date);

  /// Web en.json "assets.values.empty".
  ///
  /// In en, this message translates to:
  /// **'No values in this range yet.'**
  String get assets_values_empty;

  /// Web en.json "assets.values.emptyList".
  ///
  /// In en, this message translates to:
  /// **'No values yet.'**
  String get assets_values_emptyList;

  /// Web en.json "assets.values.heading".
  ///
  /// In en, this message translates to:
  /// **'Value over time'**
  String get assets_values_heading;

  /// Web en.json "assets.values.lastHint".
  ///
  /// In en, this message translates to:
  /// **'An asset keeps at least one value. Delete the asset to remove them all.'**
  String get assets_values_lastHint;

  /// Web en.json "assets.values.link".
  ///
  /// In en, this message translates to:
  /// **'Value history'**
  String get assets_values_link;

  /// Mobile only (l10n/mobile.en.json "assets.values.linkFor").
  ///
  /// In en, this message translates to:
  /// **'Value history, {name}'**
  String assets_values_linkFor(String name);

  /// Web en.json "assets.values.list".
  ///
  /// In en, this message translates to:
  /// **'Values'**
  String get assets_values_list;

  /// Web en.json "assets.values.notFound".
  ///
  /// In en, this message translates to:
  /// **'That asset isn\'t here, or it has no value history.'**
  String get assets_values_notFound;

  /// Web en.json "assets.values.now".
  ///
  /// In en, this message translates to:
  /// **'Value now'**
  String get assets_values_now;

  /// Web en.json "assets.values.onePoint".
  ///
  /// In en, this message translates to:
  /// **'One value so far. Add earlier values to draw a line.'**
  String get assets_values_onePoint;

  /// Web en.json "assets.values.removed".
  ///
  /// In en, this message translates to:
  /// **'Value deleted.'**
  String get assets_values_removed;

  /// Web en.json "assets.values.said".
  ///
  /// In en, this message translates to:
  /// **'{name}: {from} on {fromDate} to {to} on {toDate}'**
  String assets_values_said(String name, String from, String fromDate, String to, String toDate);

  /// Web en.json "assets.values.save".
  ///
  /// In en, this message translates to:
  /// **'Add value'**
  String get assets_values_save;

  /// Web en.json "assets.values.source.ESTIMATE".
  ///
  /// In en, this message translates to:
  /// **'Estimated'**
  String get assets_values_source_ESTIMATE;

  /// Web en.json "assets.values.source.INDEX".
  ///
  /// In en, this message translates to:
  /// **'Estimated from the house price index'**
  String get assets_values_source_INDEX;

  /// Web en.json "assets.values.source.MANUAL".
  ///
  /// In en, this message translates to:
  /// **'Entered by you'**
  String get assets_values_source_MANUAL;

  /// Web en.json "assets.values.source.other".
  ///
  /// In en, this message translates to:
  /// **'From a price source'**
  String get assets_values_source_other;

  /// Web en.json "assets.values.steps".
  ///
  /// In en, this message translates to:
  /// **'A value holds until the next one, so each line moves in steps.'**
  String get assets_values_steps;

  /// Web en.json "assets.values.title".
  ///
  /// In en, this message translates to:
  /// **'Value history'**
  String get assets_values_title;

  /// Web en.json "assets.values.total".
  ///
  /// In en, this message translates to:
  /// **'Total'**
  String get assets_values_total;

  /// Web en.json "assets.values.value".
  ///
  /// In en, this message translates to:
  /// **'Value'**
  String get assets_values_value;

  /// Web en.json "assets.vehicle.bought".
  ///
  /// In en, this message translates to:
  /// **'Bought for {price} on {date}'**
  String assets_vehicle_bought(String price, String date);

  /// Web en.json "assets.vehicle.boughtNew".
  ///
  /// In en, this message translates to:
  /// **'Bought new'**
  String get assets_vehicle_boughtNew;

  /// Web en.json "assets.vehicle.boughtUsed".
  ///
  /// In en, this message translates to:
  /// **'Bought used'**
  String get assets_vehicle_boughtUsed;

  /// Web en.json "assets.vehicle.cancel".
  ///
  /// In en, this message translates to:
  /// **'Cancel'**
  String get assets_vehicle_cancel;

  /// Web en.json "assets.vehicle.condition.new".
  ///
  /// In en, this message translates to:
  /// **'New'**
  String get assets_vehicle_condition_new;

  /// Web en.json "assets.vehicle.condition.unknown".
  ///
  /// In en, this message translates to:
  /// **'Not sure'**
  String get assets_vehicle_condition_unknown;

  /// Web en.json "assets.vehicle.condition.used".
  ///
  /// In en, this message translates to:
  /// **'Used'**
  String get assets_vehicle_condition_used;

  /// Web en.json "assets.vehicle.detailsLink".
  ///
  /// In en, this message translates to:
  /// **'Edit car details: VIN, price paid, estimate'**
  String get assets_vehicle_detailsLink;

  /// Web en.json "assets.vehicle.edit".
  ///
  /// In en, this message translates to:
  /// **'Edit details'**
  String get assets_vehicle_edit;

  /// Web en.json "assets.vehicle.estimate.how".
  ///
  /// In en, this message translates to:
  /// **'Cars lose about 15% a year, and a new one about 20% in its first year.'**
  String get assets_vehicle_estimate_how;

  /// Web en.json "assets.vehicle.estimate.needsPurchase".
  ///
  /// In en, this message translates to:
  /// **'Add the price paid and the date bought to estimate its value.'**
  String get assets_vehicle_estimate_needsPurchase;

  /// Web en.json "assets.vehicle.estimate.note".
  ///
  /// In en, this message translates to:
  /// **'Worked out on your server from what you paid. Nothing is sent anywhere.'**
  String get assets_vehicle_estimate_note;

  /// Web en.json "assets.vehicle.estimate.toggle".
  ///
  /// In en, this message translates to:
  /// **'Estimate its value for me'**
  String get assets_vehicle_estimate_toggle;

  /// Web en.json "assets.vehicle.estimate.typedOff".
  ///
  /// In en, this message translates to:
  /// **'Entering a value yourself turns the estimate off.'**
  String get assets_vehicle_estimate_typedOff;

  /// Web en.json "assets.vehicle.field.condition".
  ///
  /// In en, this message translates to:
  /// **'Bought new or used?'**
  String get assets_vehicle_field_condition;

  /// Web en.json "assets.vehicle.field.make".
  ///
  /// In en, this message translates to:
  /// **'Make'**
  String get assets_vehicle_field_make;

  /// Web en.json "assets.vehicle.field.model".
  ///
  /// In en, this message translates to:
  /// **'Model'**
  String get assets_vehicle_field_model;

  /// Web en.json "assets.vehicle.field.modelYear".
  ///
  /// In en, this message translates to:
  /// **'Model year'**
  String get assets_vehicle_field_modelYear;

  /// Web en.json "assets.vehicle.field.purchaseDate".
  ///
  /// In en, this message translates to:
  /// **'Date bought'**
  String get assets_vehicle_field_purchaseDate;

  /// Web en.json "assets.vehicle.field.purchasePrice".
  ///
  /// In en, this message translates to:
  /// **'Price paid'**
  String get assets_vehicle_field_purchasePrice;

  /// Web en.json "assets.vehicle.field.trim".
  ///
  /// In en, this message translates to:
  /// **'Trim'**
  String get assets_vehicle_field_trim;

  /// Web en.json "assets.vehicle.field.vin".
  ///
  /// In en, this message translates to:
  /// **'VIN'**
  String get assets_vehicle_field_vin;

  /// Web en.json "assets.vehicle.field.vinHint".
  ///
  /// In en, this message translates to:
  /// **'17 letters and digits, on your registration or insurance card.'**
  String get assets_vehicle_field_vinHint;

  /// Web en.json "assets.vehicle.field.vinSaved".
  ///
  /// In en, this message translates to:
  /// **'The saved VIN ends in {ending}. Type a new one to replace it.'**
  String assets_vehicle_field_vinSaved(String ending);

  /// Web en.json "assets.vehicle.field.yearlyRate".
  ///
  /// In en, this message translates to:
  /// **'Yearly drop (%)'**
  String get assets_vehicle_field_yearlyRate;

  /// Web en.json "assets.vehicle.field.yearlyRateHint".
  ///
  /// In en, this message translates to:
  /// **'From 5 to 40.'**
  String get assets_vehicle_field_yearlyRateHint;

  /// Web en.json "assets.vehicle.forgetVin".
  ///
  /// In en, this message translates to:
  /// **'Forget the saved VIN'**
  String get assets_vehicle_forgetVin;

  /// Web en.json "assets.vehicle.invalidRate".
  ///
  /// In en, this message translates to:
  /// **'Enter a number from 5 to 40, with at most one decimal.'**
  String get assets_vehicle_invalidRate;

  /// Web en.json "assets.vehicle.invalidVin".
  ///
  /// In en, this message translates to:
  /// **'A VIN is 17 letters and digits, without I, O or Q.'**
  String get assets_vehicle_invalidVin;

  /// Web en.json "assets.vehicle.invalidYear".
  ///
  /// In en, this message translates to:
  /// **'Enter a year from 1900 to 2100.'**
  String get assets_vehicle_invalidYear;

  /// Web en.json "assets.vehicle.lookedUp".
  ///
  /// In en, this message translates to:
  /// **'Filled in from the VIN. Check it, then save.'**
  String get assets_vehicle_lookedUp;

  /// Web en.json "assets.vehicle.lookup".
  ///
  /// In en, this message translates to:
  /// **'Fill in from the VIN'**
  String get assets_vehicle_lookup;

  /// Web en.json "assets.vehicle.none".
  ///
  /// In en, this message translates to:
  /// **'No details yet.'**
  String get assets_vehicle_none;

  /// Web en.json "assets.vehicle.notEstimated".
  ///
  /// In en, this message translates to:
  /// **'Not estimated. Its value is what you enter.'**
  String get assets_vehicle_notEstimated;

  /// Web en.json "assets.vehicle.save".
  ///
  /// In en, this message translates to:
  /// **'Save details'**
  String get assets_vehicle_save;

  /// Web en.json "assets.vehicle.saved".
  ///
  /// In en, this message translates to:
  /// **'Details saved.'**
  String get assets_vehicle_saved;

  /// Web en.json "assets.vehicle.sends".
  ///
  /// In en, this message translates to:
  /// **'Sends only the VIN, to the US government\'s free decoder.'**
  String get assets_vehicle_sends;

  /// Web en.json "assets.vehicle.showsFrom".
  ///
  /// In en, this message translates to:
  /// **'Showing the value you entered until the estimate takes over on {date}.'**
  String assets_vehicle_showsFrom(String date);

  /// Web en.json "assets.vehicle.startFrom".
  ///
  /// In en, this message translates to:
  /// **'Start from'**
  String get assets_vehicle_startFrom;

  /// Web en.json "assets.vehicle.startFrom.PURCHASE".
  ///
  /// In en, this message translates to:
  /// **'What I paid'**
  String get assets_vehicle_startFrom_PURCHASE;

  /// Web en.json "assets.vehicle.startFrom.VALUE".
  ///
  /// In en, this message translates to:
  /// **'My latest value'**
  String get assets_vehicle_startFrom_VALUE;

  /// Web en.json "assets.vehicle.title".
  ///
  /// In en, this message translates to:
  /// **'About this car'**
  String get assets_vehicle_title;

  /// Web en.json "assets.vehicle.vinEnding".
  ///
  /// In en, this message translates to:
  /// **'VIN ends in {ending}'**
  String assets_vehicle_vinEnding(String ending);

  /// Web en.json "assets.worth".
  ///
  /// In en, this message translates to:
  /// **'Worth {amount} today. It counts toward your net worth.'**
  String assets_worth(String amount);

  /// Web en.json "bank.answer.NEW".
  ///
  /// In en, this message translates to:
  /// **'New one'**
  String get bank_answer_NEW;

  /// Web en.json "bank.answer.SAME".
  ///
  /// In en, this message translates to:
  /// **'Same one'**
  String get bank_answer_SAME;

  /// Web en.json "bank.answer.SKIP".
  ///
  /// In en, this message translates to:
  /// **'Skip for good'**
  String get bank_answer_SKIP;

  /// Web en.json "bank.answer.after.NEW".
  ///
  /// In en, this message translates to:
  /// **'Keep both'**
  String get bank_answer_after_NEW;

  /// Web en.json "bank.answer.after.SAME".
  ///
  /// In en, this message translates to:
  /// **'Keep yours, with the bank\'s details'**
  String get bank_answer_after_SAME;

  /// Web en.json "bank.answer.after.SKIP".
  ///
  /// In en, this message translates to:
  /// **'Remove the bank\'s copy'**
  String get bank_answer_after_SKIP;

  /// Web en.json "bank.answered.NEW".
  ///
  /// In en, this message translates to:
  /// **'Added as a new transaction.'**
  String get bank_answered_NEW;

  /// Web en.json "bank.answered.SAME".
  ///
  /// In en, this message translates to:
  /// **'Matched to your entry.'**
  String get bank_answered_SAME;

  /// Web en.json "bank.answered.SKIP".
  ///
  /// In en, this message translates to:
  /// **'Skipped. It won\'t be asked again.'**
  String get bank_answered_SKIP;

  /// Web en.json "bank.answered.after.NEW".
  ///
  /// In en, this message translates to:
  /// **'Kept both.'**
  String get bank_answered_after_NEW;

  /// Web en.json "bank.answered.after.SAME".
  ///
  /// In en, this message translates to:
  /// **'Kept yours and removed the bank\'s copy.'**
  String get bank_answered_after_SAME;

  /// Web en.json "bank.answered.after.SKIP".
  ///
  /// In en, this message translates to:
  /// **'Removed the bank\'s copy.'**
  String get bank_answered_after_SKIP;

  /// Web en.json "bank.atBank".
  ///
  /// In en, this message translates to:
  /// **'at the bank, {date}'**
  String bank_atBank(String date);

  /// Web en.json "bank.back".
  ///
  /// In en, this message translates to:
  /// **'Back to bank connections'**
  String get bank_back;

  /// Web en.json "bank.byHand.heading".
  ///
  /// In en, this message translates to:
  /// **'Kept by hand'**
  String get bank_byHand_heading;

  /// Web en.json "bank.byHand.import".
  ///
  /// In en, this message translates to:
  /// **'Import'**
  String get bank_byHand_import;

  /// Web en.json "bank.byHand.lede".
  ///
  /// In en, this message translates to:
  /// **'Not every bank can link. Add spending or import a statement for these.'**
  String get bank_byHand_lede;

  /// Web en.json "bank.byHand.update".
  ///
  /// In en, this message translates to:
  /// **'Update the balance'**
  String get bank_byHand_update;

  /// Web en.json "bank.byHand.updated".
  ///
  /// In en, this message translates to:
  /// **'Last updated {date}'**
  String bank_byHand_updated(String date);

  /// Web en.json "bank.check.failing".
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t reach your bank since {date}. See Bank connections.'**
  String bank_check_failing(String date);

  /// Web en.json "bank.check.failingNever".
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t reach your bank yet. See Bank connections.'**
  String get bank_check_failingNever;

  /// Web en.json "bank.check.figure".
  ///
  /// In en, this message translates to:
  /// **'Your bank\'s latest figure is from {date}'**
  String bank_check_figure(String date);

  /// Web en.json "bank.check.never".
  ///
  /// In en, this message translates to:
  /// **'Not checked with your bank yet'**
  String get bank_check_never;

  /// Web en.json "bank.check.on".
  ///
  /// In en, this message translates to:
  /// **'Checked with your bank on {date} at {time}'**
  String bank_check_on(String date, String time);

  /// Web en.json "bank.check.today".
  ///
  /// In en, this message translates to:
  /// **'Checked with your bank today at {time}'**
  String bank_check_today(String time);

  /// Web en.json "bank.checkNow".
  ///
  /// In en, this message translates to:
  /// **'Check now'**
  String get bank_checkNow;

  /// Web en.json "bank.checking".
  ///
  /// In en, this message translates to:
  /// **'Checking…'**
  String get bank_checking;

  /// Web en.json "bank.chip.failing".
  ///
  /// In en, this message translates to:
  /// **'Can\'t reach the bank'**
  String get bank_chip_failing;

  /// Web en.json "bank.chip.paused".
  ///
  /// In en, this message translates to:
  /// **'Paused'**
  String get bank_chip_paused;

  /// Web en.json "bank.chip.working".
  ///
  /// In en, this message translates to:
  /// **'Working'**
  String get bank_chip_working;

  /// Web en.json "bank.connect".
  ///
  /// In en, this message translates to:
  /// **'Connect'**
  String get bank_connect;

  /// Web en.json "bank.connect.noAnswer".
  ///
  /// In en, this message translates to:
  /// **'No answer. Check the list; if it isn\'t there, make a new token.'**
  String get bank_connect_noAnswer;

  /// Web en.json "bank.connect.pasteAgain".
  ///
  /// In en, this message translates to:
  /// **'Paste the token again to retry. It is never kept on this phone.'**
  String get bank_connect_pasteAgain;

  /// Web en.json "bank.connectHeading".
  ///
  /// In en, this message translates to:
  /// **'Connect your bank'**
  String get bank_connectHeading;

  /// Web en.json "bank.connected".
  ///
  /// In en, this message translates to:
  /// **'Connected. Choose what to link.'**
  String get bank_connected;

  /// Web en.json "bank.connecting".
  ///
  /// In en, this message translates to:
  /// **'Connecting…'**
  String get bank_connecting;

  /// Web en.json "bank.detail.KEY_UNAVAILABLE".
  ///
  /// In en, this message translates to:
  /// **'The server is missing the key this was saved with. Restore that key.'**
  String get bank_detail_KEY_UNAVAILABLE;

  /// Web en.json "bank.detail.NEEDS_RECONNECT".
  ///
  /// In en, this message translates to:
  /// **'SimpleFIN refused access. Reconnect with a new setup token.'**
  String get bank_detail_NEEDS_RECONNECT;

  /// Web en.json "bank.detail.OWNER_LOST_ROLE".
  ///
  /// In en, this message translates to:
  /// **'Its owner is no longer an owner. Reconnect it or disconnect it.'**
  String get bank_detail_OWNER_LOST_ROLE;

  /// Web en.json "bank.detail.PARTIAL".
  ///
  /// In en, this message translates to:
  /// **'Some accounts or rows could not be synced. The rest came in.'**
  String get bank_detail_PARTIAL;

  /// Web en.json "bank.detail.PROVIDER_DOWN".
  ///
  /// In en, this message translates to:
  /// **'SimpleFIN could not be reached or read. It will try again.'**
  String get bank_detail_PROVIDER_DOWN;

  /// Web en.json "bank.detail.RATE_LIMITED".
  ///
  /// In en, this message translates to:
  /// **'SimpleFIN asked for fewer requests. Syncing waits a day.'**
  String get bank_detail_RATE_LIMITED;

  /// Web en.json "bank.detail.RESTORED".
  ///
  /// In en, this message translates to:
  /// **'Paused after a restore. An owner confirms it to sync again.'**
  String get bank_detail_RESTORED;

  /// Web en.json "bank.disconnect".
  ///
  /// In en, this message translates to:
  /// **'Disconnect'**
  String get bank_disconnect;

  /// Web en.json "bank.disconnectHeading".
  ///
  /// In en, this message translates to:
  /// **'Disconnect this bank?'**
  String get bank_disconnectHeading;

  /// Web en.json "bank.disconnectMessage".
  ///
  /// In en, this message translates to:
  /// **'Transactions stay. Links and questions go. Also disable the token at SimpleFIN.'**
  String get bank_disconnectMessage;

  /// Web en.json "bank.disconnected".
  ///
  /// In en, this message translates to:
  /// **'Disconnected.'**
  String get bank_disconnected;

  /// Web en.json "bank.error.account-already-linked".
  ///
  /// In en, this message translates to:
  /// **'That account is already linked.'**
  String get bank_error_account_already_linked;

  /// Web en.json "bank.error.account-bank-linked".
  ///
  /// In en, this message translates to:
  /// **'Unlink it from the bank first, in Bank connections.'**
  String get bank_error_account_bank_linked;

  /// Web en.json "bank.error.acknowledgement-required".
  ///
  /// In en, this message translates to:
  /// **'Read and accept the notice first.'**
  String get bank_error_acknowledgement_required;

  /// Web en.json "bank.error.bank-calls-limited".
  ///
  /// In en, this message translates to:
  /// **'Nightjar asks SimpleFIN only so often, to keep your access safe. Try again at {whenValue}.'**
  String bank_error_bank_calls_limited(String whenValue);

  /// Web en.json "bank.error.bank-match-stale".
  ///
  /// In en, this message translates to:
  /// **'The bank rows changed. Check your choice and try again.'**
  String get bank_error_bank_match_stale;

  /// Web en.json "bank.error.bank-pair-changed".
  ///
  /// In en, this message translates to:
  /// **'That was changed since it was matched. Undo the card payment instead.'**
  String get bank_error_bank_pair_changed;

  /// Web en.json "bank.error.bank-pair-stale".
  ///
  /// In en, this message translates to:
  /// **'That changed since you looked. Check the list again.'**
  String get bank_error_bank_pair_stale;

  /// Web en.json "bank.error.bank-row-fixed".
  ///
  /// In en, this message translates to:
  /// **'The bank set this amount and date, so they can\'t change.'**
  String get bank_error_bank_row_fixed;

  /// Web en.json "bank.error.connection-suspended".
  ///
  /// In en, this message translates to:
  /// **'This connection is paused.'**
  String get bank_error_connection_suspended;

  /// Web en.json "bank.error.connections-not-configured".
  ///
  /// In en, this message translates to:
  /// **'Bank connections are not set up on this server.'**
  String get bank_error_connections_not_configured;

  /// Web en.json "bank.error.link-currency-mismatch".
  ///
  /// In en, this message translates to:
  /// **'The two accounts are in different currencies.'**
  String get bank_error_link_currency_mismatch;

  /// Web en.json "bank.error.move-into-bank-opened-account".
  ///
  /// In en, this message translates to:
  /// **'Rows can\'t move into an account opened with the bank\'s balance.'**
  String get bank_error_move_into_bank_opened_account;

  /// Web en.json "bank.error.move-needs-existing-account".
  ///
  /// In en, this message translates to:
  /// **'Rows can only move to an account you already have.'**
  String get bank_error_move_needs_existing_account;

  /// Web en.json "bank.error.provider-error".
  ///
  /// In en, this message translates to:
  /// **'SimpleFIN answered with an error. Try again later.'**
  String get bank_error_provider_error;

  /// Web en.json "bank.error.provider-list-stale".
  ///
  /// In en, this message translates to:
  /// **'The list of bank accounts is out of date.'**
  String get bank_error_provider_list_stale;

  /// Web en.json "bank.error.provider-payment-required".
  ///
  /// In en, this message translates to:
  /// **'SimpleFIN says your subscription needs attention. Check your SimpleFIN account.'**
  String get bank_error_provider_payment_required;

  /// Web en.json "bank.error.provider-rate-limited".
  ///
  /// In en, this message translates to:
  /// **'SimpleFIN asked Nightjar Budget to slow down. Try again at {whenValue}.'**
  String bank_error_provider_rate_limited(String whenValue);

  /// Web en.json "bank.error.provider-redirected".
  ///
  /// In en, this message translates to:
  /// **'SimpleFIN sent Nightjar elsewhere. Get a new setup token at beta-bridge.simplefin.org.'**
  String get bank_error_provider_redirected;

  /// Web en.json "bank.error.provider-refused".
  ///
  /// In en, this message translates to:
  /// **'SimpleFIN refused this connection. Get a new setup token and connect again.'**
  String get bank_error_provider_refused;

  /// Web en.json "bank.error.provider-unavailable".
  ///
  /// In en, this message translates to:
  /// **'SimpleFIN could not be reached. Try again later.'**
  String get bank_error_provider_unavailable;

  /// Web en.json "bank.error.provider-unreadable".
  ///
  /// In en, this message translates to:
  /// **'Nightjar couldn\'t read SimpleFIN\'s answer. Connect a bank there first, or try later.'**
  String get bank_error_provider_unreadable;

  /// Web en.json "bank.error.setup-token-rejected".
  ///
  /// In en, this message translates to:
  /// **'That setup token was not accepted. Make a new one at SimpleFIN.'**
  String get bank_error_setup_token_rejected;

  /// Web en.json "bank.error.sync-from-before-opening".
  ///
  /// In en, this message translates to:
  /// **'Sync from can\'t be before the opening balance date.'**
  String get bank_error_sync_from_before_opening;

  /// Web en.json "bank.error.sync-in-progress".
  ///
  /// In en, this message translates to:
  /// **'This connection is already syncing.'**
  String get bank_error_sync_in_progress;

  /// Web en.json "bank.fact.around".
  ///
  /// In en, this message translates to:
  /// **'Around {time}'**
  String bank_fact_around(String time);

  /// Web en.json "bank.fact.aroundOn".
  ///
  /// In en, this message translates to:
  /// **'{date}, around {time}'**
  String bank_fact_aroundOn(String date, String time);

  /// Web en.json "bank.fact.asOf".
  ///
  /// In en, this message translates to:
  /// **'As of {date}'**
  String bank_fact_asOf(String date);

  /// Web en.json "bank.fact.bankData".
  ///
  /// In en, this message translates to:
  /// **'Your bank\'s own data'**
  String get bank_fact_bankData;

  /// Web en.json "bank.fact.every".
  ///
  /// In en, this message translates to:
  /// **'About every 6 hours'**
  String get bank_fact_every;

  /// Web en.json "bank.fact.lag".
  ///
  /// In en, this message translates to:
  /// **'Banks often lag a day.'**
  String get bank_fact_lag;

  /// Web en.json "bank.fact.lastChecked".
  ///
  /// In en, this message translates to:
  /// **'Last checked'**
  String get bank_fact_lastChecked;

  /// Web en.json "bank.fact.never".
  ///
  /// In en, this message translates to:
  /// **'Not yet'**
  String get bank_fact_never;

  /// Web en.json "bank.fact.nextCheck".
  ///
  /// In en, this message translates to:
  /// **'Next check'**
  String get bank_fact_nextCheck;

  /// Web en.json "bank.fact.on".
  ///
  /// In en, this message translates to:
  /// **'{date}, {time}'**
  String bank_fact_on(String date, String time);

  /// Web en.json "bank.fact.today".
  ///
  /// In en, this message translates to:
  /// **'Today, {time}'**
  String bank_fact_today(String time);

  /// Web en.json "bank.flag.CURRENCY_MISMATCH".
  ///
  /// In en, this message translates to:
  /// **'The currency changed, so nothing from it was added.'**
  String get bank_flag_CURRENCY_MISMATCH;

  /// Web en.json "bank.flag.MISSING".
  ///
  /// In en, this message translates to:
  /// **'SimpleFIN no longer returns this account.'**
  String get bank_flag_MISSING;

  /// Web en.json "bank.flag.TOO_MANY_ROWS".
  ///
  /// In en, this message translates to:
  /// **'Too many rows at once, so none were added.'**
  String get bank_flag_TOO_MANY_ROWS;

  /// Web en.json "bank.fromThisBank".
  ///
  /// In en, this message translates to:
  /// **'Accounts from this bank'**
  String get bank_fromThisBank;

  /// Web en.json "bank.gap.later".
  ///
  /// In en, this message translates to:
  /// **'Entered after {date}'**
  String bank_gap_later(String date);

  /// Web en.json "bank.gap.loadFailed".
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t load the reasons. Try again.'**
  String get bank_gap_loadFailed;

  /// Web en.json "bank.gap.more".
  ///
  /// In en, this message translates to:
  /// **'And {count} more in Transactions.'**
  String bank_gap_more(String count);

  /// Web en.json "bank.gap.notAtBankCount".
  ///
  /// In en, this message translates to:
  /// **'{count} charges you have aren\'t at the bank yet.'**
  String bank_gap_notAtBankCount(String count);

  /// Web en.json "bank.gap.notAtBankOne".
  ///
  /// In en, this message translates to:
  /// **'1 charge you have isn\'t at the bank yet.'**
  String get bank_gap_notAtBankOne;

  /// Web en.json "bank.gap.nothing".
  ///
  /// In en, this message translates to:
  /// **'Nothing you entered explains it.'**
  String get bank_gap_nothing;

  /// Web en.json "bank.gap.pending".
  ///
  /// In en, this message translates to:
  /// **'Pending at the bank'**
  String get bank_gap_pending;

  /// Web en.json "bank.gap.pendingExplain".
  ///
  /// In en, this message translates to:
  /// **'Pending charges explain {amount}.'**
  String bank_gap_pendingExplain(String amount);

  /// Web en.json "bank.gap.rest".
  ///
  /// In en, this message translates to:
  /// **'These don\'t explain {amount} of it.'**
  String bank_gap_rest(String amount);

  /// Web en.json "bank.gap.saysLess".
  ///
  /// In en, this message translates to:
  /// **'Your bank says {bank}, which is {difference} less.'**
  String bank_gap_saysLess(String bank, String difference);

  /// Web en.json "bank.gap.saysMore".
  ///
  /// In en, this message translates to:
  /// **'Your bank says {bank}, which is {difference} more.'**
  String bank_gap_saysMore(String bank, String difference);

  /// Web en.json "bank.gap.stillUnexplained".
  ///
  /// In en, this message translates to:
  /// **'{amount} is still unexplained.'**
  String bank_gap_stillUnexplained(String amount);

  /// Web en.json "bank.gap.together".
  ///
  /// In en, this message translates to:
  /// **'Together, these are the whole difference.'**
  String get bank_gap_together;

  /// Web en.json "bank.gap.warn.arriveMany".
  ///
  /// In en, this message translates to:
  /// **'They\'ll arrive on their own once they post.'**
  String get bank_gap_warn_arriveMany;

  /// Web en.json "bank.gap.warn.arriveOne".
  ///
  /// In en, this message translates to:
  /// **'It\'ll arrive on its own once it posts.'**
  String get bank_gap_warn_arriveOne;

  /// Web en.json "bank.gap.warn.correctAnyway".
  ///
  /// In en, this message translates to:
  /// **'Correct anyway'**
  String get bank_gap_warn_correctAnyway;

  /// Web en.json "bank.gap.warn.countMany".
  ///
  /// In en, this message translates to:
  /// **'{count} charges are still pending at the bank.'**
  String bank_gap_warn_countMany(String count);

  /// Web en.json "bank.gap.warn.countOne".
  ///
  /// In en, this message translates to:
  /// **'1 charge is still pending at the bank.'**
  String get bank_gap_warn_countOne;

  /// Web en.json "bank.gap.warn.twiceMany".
  ///
  /// In en, this message translates to:
  /// **'Correcting now would count them twice.'**
  String get bank_gap_warn_twiceMany;

  /// Web en.json "bank.gap.warn.twiceOne".
  ///
  /// In en, this message translates to:
  /// **'Correcting now would count it twice.'**
  String get bank_gap_warn_twiceOne;

  /// Web en.json "bank.gap.whole".
  ///
  /// In en, this message translates to:
  /// **'That\'s the whole difference.'**
  String get bank_gap_whole;

  /// Web en.json "bank.home.hide".
  ///
  /// In en, this message translates to:
  /// **'Hide'**
  String get bank_home_hide;

  /// Web en.json "bank.home.matched".
  ///
  /// In en, this message translates to:
  /// **'{count} matched from your bank'**
  String bank_home_matched(String count);

  /// Web en.json "bank.home.matchedOne".
  ///
  /// In en, this message translates to:
  /// **'1 matched from your bank'**
  String get bank_home_matchedOne;

  /// Web en.json "bank.home.review".
  ///
  /// In en, this message translates to:
  /// **'Review'**
  String get bank_home_review;

  /// Web en.json "bank.investment.flag.CURRENCY_MISMATCH".
  ///
  /// In en, this message translates to:
  /// **'The bank now reports this account in another currency.'**
  String get bank_investment_flag_CURRENCY_MISMATCH;

  /// Web en.json "bank.investment.flag.MISSING".
  ///
  /// In en, this message translates to:
  /// **'The bank didn’t send this account last time.'**
  String get bank_investment_flag_MISSING;

  /// Web en.json "bank.investment.flag.NEGATIVE_BALANCE".
  ///
  /// In en, this message translates to:
  /// **'The bank reported a balance below zero, so it wasn’t recorded.'**
  String get bank_investment_flag_NEGATIVE_BALANCE;

  /// Web en.json "bank.investment.flag.NOT_RECORDED".
  ///
  /// In en, this message translates to:
  /// **'This sync couldn’t record the value. The next one tries again.'**
  String get bank_investment_flag_NOT_RECORDED;

  /// Web en.json "bank.investment.skipped".
  ///
  /// In en, this message translates to:
  /// **'{count} of the bank’s holdings couldn’t be read.'**
  String bank_investment_skipped(String count);

  /// Web en.json "bank.investment.untrack".
  ///
  /// In en, this message translates to:
  /// **'Stop tracking'**
  String get bank_investment_untrack;

  /// Web en.json "bank.keyWarning.FILE_UNUSED".
  ///
  /// In en, this message translates to:
  /// **'The key in the settings file is used, so the server’s own key file isn’t.'**
  String get bank_keyWarning_FILE_UNUSED;

  /// Web en.json "bank.keyWarning.STORED_UNREADABLE".
  ///
  /// In en, this message translates to:
  /// **'Some saved connections need a key this server doesn’t have. Restore the old key.'**
  String get bank_keyWarning_STORED_UNREADABLE;

  /// Web en.json "bank.lastFailure.PAYMENT_REQUIRED".
  ///
  /// In en, this message translates to:
  /// **'Last attempt failed: SimpleFIN says your subscription needs attention.'**
  String get bank_lastFailure_PAYMENT_REQUIRED;

  /// Web en.json "bank.lastFailure.PROVIDER_ERROR".
  ///
  /// In en, this message translates to:
  /// **'Last attempt failed: SimpleFIN answered with error {status}.'**
  String bank_lastFailure_PROVIDER_ERROR(String status);

  /// Web en.json "bank.lastFailure.RATE_LIMITED".
  ///
  /// In en, this message translates to:
  /// **'Last attempt failed: SimpleFIN asked for fewer requests.'**
  String get bank_lastFailure_RATE_LIMITED;

  /// Web en.json "bank.lastFailure.REDIRECTED".
  ///
  /// In en, this message translates to:
  /// **'Last attempt failed: SimpleFIN sent Nightjar Budget elsewhere.'**
  String get bank_lastFailure_REDIRECTED;

  /// Web en.json "bank.lastFailure.REFUSED".
  ///
  /// In en, this message translates to:
  /// **'Last attempt failed: SimpleFIN refused this connection.'**
  String get bank_lastFailure_REFUSED;

  /// Web en.json "bank.lastFailure.UNREACHABLE".
  ///
  /// In en, this message translates to:
  /// **'Last attempt failed: SimpleFIN could not be reached.'**
  String get bank_lastFailure_UNREACHABLE;

  /// Web en.json "bank.lastFailure.UNREADABLE".
  ///
  /// In en, this message translates to:
  /// **'Last attempt failed: Nightjar Budget couldn\'t read SimpleFIN\'s answer.'**
  String get bank_lastFailure_UNREADABLE;

  /// Web en.json "bank.lastFailure.unknown".
  ///
  /// In en, this message translates to:
  /// **'Last attempt failed.'**
  String get bank_lastFailure_unknown;

  /// Web en.json "bank.lede".
  ///
  /// In en, this message translates to:
  /// **'Bank links are optional. Everything works by hand too.'**
  String get bank_lede;

  /// Web en.json "bank.link.SKIP".
  ///
  /// In en, this message translates to:
  /// **'Don\'t sync'**
  String get bank_link_SKIP;

  /// Web en.json "bank.link.account".
  ///
  /// In en, this message translates to:
  /// **'Account'**
  String get bank_link_account;

  /// Web en.json "bank.link.afterOpening".
  ///
  /// In en, this message translates to:
  /// **'Starts after the opening balance.'**
  String get bank_link_afterOpening;

  /// Web en.json "bank.link.apr".
  ///
  /// In en, this message translates to:
  /// **'Interest rate (APR %)'**
  String get bank_link_apr;

  /// Web en.json "bank.link.debt".
  ///
  /// In en, this message translates to:
  /// **'Debt'**
  String get bank_link_debt;

  /// Web en.json "bank.link.debtName".
  ///
  /// In en, this message translates to:
  /// **'Debt name'**
  String get bank_link_debtName;

  /// Web en.json "bank.link.debtType".
  ///
  /// In en, this message translates to:
  /// **'Type'**
  String get bank_link_debtType;

  /// Web en.json "bank.link.earlier".
  ///
  /// In en, this message translates to:
  /// **'Older rows can come in. The opening balance may need changing.'**
  String get bank_link_earlier;

  /// Web en.json "bank.link.elsewhere".
  ///
  /// In en, this message translates to:
  /// **'Linked through another connection.'**
  String get bank_link_elsewhere;

  /// Web en.json "bank.link.empty".
  ///
  /// In en, this message translates to:
  /// **'No accounts from SimpleFIN yet. Connect a bank there under Financial Institutions.'**
  String get bank_link_empty;

  /// Web en.json "bank.link.endsIn".
  ///
  /// In en, this message translates to:
  /// **'ends in {digits}'**
  String bank_link_endsIn(String digits);

  /// Web en.json "bank.link.incomplete".
  ///
  /// In en, this message translates to:
  /// **'Finish the highlighted fields.'**
  String get bank_link_incomplete;

  /// Web en.json "bank.link.investHint".
  ///
  /// In en, this message translates to:
  /// **'No transactions sync. Each sync records the bank’s balance as its value.'**
  String get bank_link_investHint;

  /// Web en.json "bank.link.investment".
  ///
  /// In en, this message translates to:
  /// **'Investment'**
  String get bank_link_investment;

  /// Web en.json "bank.link.investmentName".
  ///
  /// In en, this message translates to:
  /// **'Investment name'**
  String get bank_link_investmentName;

  /// Web en.json "bank.link.lede".
  ///
  /// In en, this message translates to:
  /// **'Choose what to do with each bank account.'**
  String get bank_link_lede;

  /// Web en.json "bank.link.listedAt".
  ///
  /// In en, this message translates to:
  /// **'From SimpleFIN at {time}'**
  String bank_link_listedAt(String time);

  /// Web en.json "bank.link.loading".
  ///
  /// In en, this message translates to:
  /// **'Asking SimpleFIN for your accounts…'**
  String get bank_link_loading;

  /// Web en.json "bank.link.loanHint".
  ///
  /// In en, this message translates to:
  /// **'No transactions sync. Each sync updates the debt’s balance from the bank.'**
  String get bank_link_loanHint;

  /// Web en.json "bank.link.minimumPayment".
  ///
  /// In en, this message translates to:
  /// **'Monthly payment'**
  String get bank_link_minimumPayment;

  /// Web en.json "bank.link.move".
  ///
  /// In en, this message translates to:
  /// **'Move rows already synced from this bank account into {account}'**
  String bank_link_move(String account);

  /// Web en.json "bank.link.moved".
  ///
  /// In en, this message translates to:
  /// **'Moved {count} synced rows.'**
  String bank_link_moved(String count);

  /// Web en.json "bank.link.newDebt".
  ///
  /// In en, this message translates to:
  /// **'A new debt'**
  String get bank_link_newDebt;

  /// Web en.json "bank.link.newInvestment".
  ///
  /// In en, this message translates to:
  /// **'A new investment'**
  String get bank_link_newInvestment;

  /// Web en.json "bank.link.noAnswer".
  ///
  /// In en, this message translates to:
  /// **'No answer yet. Check the list before saving again.'**
  String get bank_link_noAnswer;

  /// Web en.json "bank.link.noCurrency".
  ///
  /// In en, this message translates to:
  /// **'Nightjar Budget doesn\'t hold this currency.'**
  String get bank_link_noCurrency;

  /// Web en.json "bank.link.noneToLink".
  ///
  /// In en, this message translates to:
  /// **'No free account in this currency.'**
  String get bank_link_noneToLink;

  /// Web en.json "bank.link.openedFrom".
  ///
  /// In en, this message translates to:
  /// **'Opened with the bank\'s balance on {date}, so earlier rows are already counted.'**
  String bank_link_openedFrom(String date);

  /// Web en.json "bank.link.openingHint".
  ///
  /// In en, this message translates to:
  /// **'The bank balance as of {date}.'**
  String bank_link_openingHint(String date);

  /// Web en.json "bank.link.option.CREATE".
  ///
  /// In en, this message translates to:
  /// **'A new account'**
  String get bank_link_option_CREATE;

  /// Web en.json "bank.link.option.INVEST".
  ///
  /// In en, this message translates to:
  /// **'An investment'**
  String get bank_link_option_INVEST;

  /// Web en.json "bank.link.option.LINK".
  ///
  /// In en, this message translates to:
  /// **'An existing account'**
  String get bank_link_option_LINK;

  /// Web en.json "bank.link.option.LOAN".
  ///
  /// In en, this message translates to:
  /// **'A loan'**
  String get bank_link_option_LOAN;

  /// Web en.json "bank.link.ownerOnly".
  ///
  /// In en, this message translates to:
  /// **'Only an owner can link accounts.'**
  String get bank_link_ownerOnly;

  /// Web en.json "bank.link.pick".
  ///
  /// In en, this message translates to:
  /// **'Choose an account'**
  String get bank_link_pick;

  /// Web en.json "bank.link.pickType".
  ///
  /// In en, this message translates to:
  /// **'Choose a type'**
  String get bank_link_pickType;

  /// Web en.json "bank.link.refresh".
  ///
  /// In en, this message translates to:
  /// **'Refresh'**
  String get bank_link_refresh;

  /// Web en.json "bank.link.reload".
  ///
  /// In en, this message translates to:
  /// **'Load the list again'**
  String get bank_link_reload;

  /// Web en.json "bank.link.save".
  ///
  /// In en, this message translates to:
  /// **'Save links'**
  String get bank_link_save;

  /// Web en.json "bank.link.suggestion".
  ///
  /// In en, this message translates to:
  /// **'Looks like {name}.'**
  String bank_link_suggestion(String name);

  /// Web en.json "bank.link.syncFrom".
  ///
  /// In en, this message translates to:
  /// **'Sync from'**
  String get bank_link_syncFrom;

  /// Web en.json "bank.link.syncFromHint".
  ///
  /// In en, this message translates to:
  /// **'Rows dated before this are ignored.'**
  String get bank_link_syncFromHint;

  /// Web en.json "bank.link.tooEarly".
  ///
  /// In en, this message translates to:
  /// **'Choose {date} or later, the date of the opening balance.'**
  String bank_link_tooEarly(String date);

  /// Web en.json "bank.link.unlinkNote".
  ///
  /// In en, this message translates to:
  /// **'Synced transactions stay. Open questions are dropped.'**
  String get bank_link_unlinkNote;

  /// Web en.json "bank.link.unlinkTitle".
  ///
  /// In en, this message translates to:
  /// **'Don\'t sync these accounts?'**
  String get bank_link_unlinkTitle;

  /// Web en.json "bank.link.useAs".
  ///
  /// In en, this message translates to:
  /// **'Use it as'**
  String get bank_link_useAs;

  /// Web en.json "bank.link.vaults".
  ///
  /// In en, this message translates to:
  /// **'Vaults not listed? Link savings once and use Goals for each vault.'**
  String get bank_link_vaults;

  /// Web en.json "bank.linkAccounts".
  ///
  /// In en, this message translates to:
  /// **'Link accounts'**
  String get bank_linkAccounts;

  /// Web en.json "bank.linkAnother".
  ///
  /// In en, this message translates to:
  /// **'Link another bank'**
  String get bank_linkAnother;

  /// Web en.json "bank.linkMore".
  ///
  /// In en, this message translates to:
  /// **'Link more accounts'**
  String get bank_linkMore;

  /// Web en.json "bank.linked.balance".
  ///
  /// In en, this message translates to:
  /// **'Linked · balance only'**
  String get bank_linked_balance;

  /// Web en.json "bank.linked.chip".
  ///
  /// In en, this message translates to:
  /// **'Linked'**
  String get bank_linked_chip;

  /// Web en.json "bank.linked.transactions".
  ///
  /// In en, this message translates to:
  /// **'Linked · new transactions come in'**
  String get bank_linked_transactions;

  /// Web en.json "bank.linked.value".
  ///
  /// In en, this message translates to:
  /// **'Linked · value only'**
  String get bank_linked_value;

  /// Web en.json "bank.loan.flag.CURRENCY_MISMATCH".
  ///
  /// In en, this message translates to:
  /// **'The bank now reports this loan in another currency.'**
  String get bank_loan_flag_CURRENCY_MISMATCH;

  /// Web en.json "bank.loan.flag.MISSING".
  ///
  /// In en, this message translates to:
  /// **'The bank didn’t send this loan’s balance last time.'**
  String get bank_loan_flag_MISSING;

  /// Web en.json "bank.loan.flag.NOT_RECORDED".
  ///
  /// In en, this message translates to:
  /// **'This sync couldn’t update the debt. The next one tries again.'**
  String get bank_loan_flag_NOT_RECORDED;

  /// Web en.json "bank.match.removeBody".
  ///
  /// In en, this message translates to:
  /// **'The bank\'s row is deleted, with any category you gave it.'**
  String get bank_match_removeBody;

  /// Web en.json "bank.match.takesDate".
  ///
  /// In en, this message translates to:
  /// **'Same one takes the bank\'s date.'**
  String get bank_match_takesDate;

  /// Web en.json "bank.match.takesPayee".
  ///
  /// In en, this message translates to:
  /// **'Same one takes the bank\'s payee.'**
  String get bank_match_takesPayee;

  /// Web en.json "bank.messages".
  ///
  /// In en, this message translates to:
  /// **'SimpleFIN says:'**
  String get bank_messages;

  /// Web en.json "bank.messagesCount".
  ///
  /// In en, this message translates to:
  /// **'SimpleFIN says ({count})'**
  String bank_messagesCount(String count);

  /// Web en.json "bank.needsYou".
  ///
  /// In en, this message translates to:
  /// **'{count} bank transactions need an answer'**
  String bank_needsYou(String count);

  /// Web en.json "bank.needsYouOne".
  ///
  /// In en, this message translates to:
  /// **'{count} bank transaction needs an answer'**
  String bank_needsYouOne(String count);

  /// Web en.json "bank.next.on".
  ///
  /// In en, this message translates to:
  /// **'Next check about {date} at {time}'**
  String bank_next_on(String date, String time);

  /// Web en.json "bank.next.today".
  ///
  /// In en, this message translates to:
  /// **'Next check about {time}'**
  String bank_next_today(String time);

  /// Web en.json "bank.noLinks".
  ///
  /// In en, this message translates to:
  /// **'No accounts linked yet.'**
  String get bank_noLinks;

  /// Web en.json "bank.noneForYou".
  ///
  /// In en, this message translates to:
  /// **'No bank is connected. An owner can connect one.'**
  String get bank_noneForYou;

  /// Web en.json "bank.notMoved.ATTACHED".
  ///
  /// In en, this message translates to:
  /// **'Linked to something in your plan'**
  String get bank_notMoved_ATTACHED;

  /// Web en.json "bank.notMoved.CURRENCY".
  ///
  /// In en, this message translates to:
  /// **'In a different currency'**
  String get bank_notMoved_CURRENCY;

  /// Web en.json "bank.notMoved.RECONCILED".
  ///
  /// In en, this message translates to:
  /// **'Already reconciled'**
  String get bank_notMoved_RECONCILED;

  /// Web en.json "bank.notMoved.TRANSFER".
  ///
  /// In en, this message translates to:
  /// **'Part of a transfer'**
  String get bank_notMoved_TRANSFER;

  /// Web en.json "bank.notMoved.heading".
  ///
  /// In en, this message translates to:
  /// **'Some rows stayed where they were'**
  String get bank_notMoved_heading;

  /// Web en.json "bank.notMoved.lede".
  ///
  /// In en, this message translates to:
  /// **'Links saved. Fix these rows by hand.'**
  String get bank_notMoved_lede;

  /// Web en.json "bank.note.answerFirst".
  ///
  /// In en, this message translates to:
  /// **'Answer the bank questions first.'**
  String get bank_note_answerFirst;

  /// Web en.json "bank.note.balance".
  ///
  /// In en, this message translates to:
  /// **'Bank balance {amount} as of {date}'**
  String bank_note_balance(String amount, String date);

  /// Web en.json "bank.note.correct".
  ///
  /// In en, this message translates to:
  /// **'Use the bank\'s balance'**
  String get bank_note_correct;

  /// Web en.json "bank.note.questions".
  ///
  /// In en, this message translates to:
  /// **'Bank transactions need an answer'**
  String get bank_note_questions;

  /// Web en.json "bank.notice.accept".
  ///
  /// In en, this message translates to:
  /// **'I understand'**
  String get bank_notice_accept;

  /// Web en.json "bank.notice.continue".
  ///
  /// In en, this message translates to:
  /// **'Continue'**
  String get bank_notice_continue;

  /// Web en.json "bank.notice.everyone".
  ///
  /// In en, this message translates to:
  /// **'Everyone in your household sees everything that is synced.'**
  String get bank_notice_everyone;

  /// Web en.json "bank.notice.heading".
  ///
  /// In en, this message translates to:
  /// **'Before you connect'**
  String get bank_notice_heading;

  /// Web en.json "bank.notice.makers".
  ///
  /// In en, this message translates to:
  /// **'Nightjar\'s makers never see your data.'**
  String get bank_notice_makers;

  /// Web en.json "bank.notice.own".
  ///
  /// In en, this message translates to:
  /// **'You use your own SimpleFIN account, under SimpleFIN\'s terms.'**
  String get bank_notice_own;

  /// Web en.json "bank.notice.readOnly".
  ///
  /// In en, this message translates to:
  /// **'Access is read-only. Nightjar Budget cannot move money.'**
  String get bank_notice_readOnly;

  /// Web en.json "bank.notice.secure".
  ///
  /// In en, this message translates to:
  /// **'You are responsible for keeping your Nightjar Budget server secure.'**
  String get bank_notice_secure;

  /// Web en.json "bank.off.admin".
  ///
  /// In en, this message translates to:
  /// **'Bank connections are off until you turn them on in Admin.'**
  String get bank_off_admin;

  /// Web en.json "bank.off.ask".
  ///
  /// In en, this message translates to:
  /// **'Bank connections are off until whoever runs your server turns them on.'**
  String get bank_off_ask;

  /// Web en.json "bank.off.noKey".
  ///
  /// In en, this message translates to:
  /// **'Bank connections can’t be used until this server can make its key; its log says why.'**
  String get bank_off_noKey;

  /// Web en.json "bank.oldServer".
  ///
  /// In en, this message translates to:
  /// **'Update your Nightjar Budget server to use bank connections.'**
  String get bank_oldServer;

  /// Web en.json "bank.openPage".
  ///
  /// In en, this message translates to:
  /// **'Open Bank connections'**
  String get bank_openPage;

  /// Web en.json "bank.pairs.answered.NONE".
  ///
  /// In en, this message translates to:
  /// **'Got it. We won\'t ask about that one again.'**
  String get bank_pairs_answered_NONE;

  /// Web en.json "bank.pairs.answered.OUTSIDE".
  ///
  /// In en, this message translates to:
  /// **'Marked as paid from outside. Card charges stay unpaid.'**
  String get bank_pairs_answered_OUTSIDE;

  /// Web en.json "bank.pairs.answered.PAIR".
  ///
  /// In en, this message translates to:
  /// **'Paired. It now counts as money between your accounts.'**
  String get bank_pairs_answered_PAIR;

  /// Web en.json "bank.pairs.ask.no".
  ///
  /// In en, this message translates to:
  /// **'No'**
  String get bank_pairs_ask_no;

  /// Web en.json "bank.pairs.ask.title".
  ///
  /// In en, this message translates to:
  /// **'Paid from an account Nightjar Budget doesn\'t track?'**
  String get bank_pairs_ask_title;

  /// Web en.json "bank.pairs.ask.yes".
  ///
  /// In en, this message translates to:
  /// **'Yes, mark it'**
  String get bank_pairs_ask_yes;

  /// Web en.json "bank.pairs.candidate".
  ///
  /// In en, this message translates to:
  /// **'{account} · {date}'**
  String bank_pairs_candidate(String account, String date);

  /// Web en.json "bank.pairs.choose".
  ///
  /// In en, this message translates to:
  /// **'Choose the account'**
  String get bank_pairs_choose;

  /// Web en.json "bank.pairs.matchedTitle".
  ///
  /// In en, this message translates to:
  /// **'Matched from your bank'**
  String get bank_pairs_matchedTitle;

  /// Web en.json "bank.pairs.none".
  ///
  /// In en, this message translates to:
  /// **'None of these'**
  String get bank_pairs_none;

  /// Web en.json "bank.pairs.paired.card".
  ///
  /// In en, this message translates to:
  /// **'Paired the {amount} card payment from {from} ({fromDate} to {toDate})'**
  String bank_pairs_paired_card(String amount, String from, String fromDate, String toDate);

  /// Web en.json "bank.pairs.paired.transfer".
  ///
  /// In en, this message translates to:
  /// **'Paired the {amount} from {from} to {to} ({fromDate} to {toDate})'**
  String bank_pairs_paired_transfer(
    String amount,
    String from,
    String to,
    String fromDate,
    String toDate,
  );

  /// Web en.json "bank.pairs.question.in".
  ///
  /// In en, this message translates to:
  /// **'Which account paid this?'**
  String get bank_pairs_question_in;

  /// Web en.json "bank.pairs.question.out".
  ///
  /// In en, this message translates to:
  /// **'Which account did this go to?'**
  String get bank_pairs_question_out;

  /// Web en.json "bank.pairs.question.transfer".
  ///
  /// In en, this message translates to:
  /// **'Transfer to {account}?'**
  String bank_pairs_question_transfer(String account);

  /// Web en.json "bank.pairs.rowIn".
  ///
  /// In en, this message translates to:
  /// **'{amount} into {account} · {date}'**
  String bank_pairs_rowIn(String amount, String account, String date);

  /// Web en.json "bank.pairs.rowOut".
  ///
  /// In en, this message translates to:
  /// **'{amount} from {account} · {date}'**
  String bank_pairs_rowOut(String amount, String account, String date);

  /// Web en.json "bank.pairs.transferNo".
  ///
  /// In en, this message translates to:
  /// **'No'**
  String get bank_pairs_transferNo;

  /// Web en.json "bank.pairs.transferYes".
  ///
  /// In en, this message translates to:
  /// **'Yes'**
  String get bank_pairs_transferYes;

  /// Web en.json "bank.pairs.undo".
  ///
  /// In en, this message translates to:
  /// **'Undo'**
  String get bank_pairs_undo;

  /// Web en.json "bank.pairs.undone".
  ///
  /// In en, this message translates to:
  /// **'Undone. Both are back as they were.'**
  String get bank_pairs_undone;

  /// Web en.json "bank.pairs.waiting".
  ///
  /// In en, this message translates to:
  /// **'Card payment · waiting for your bank account'**
  String get bank_pairs_waiting;

  /// Web en.json "bank.pairs.waitingCard".
  ///
  /// In en, this message translates to:
  /// **'Waiting for the card\'s side'**
  String get bank_pairs_waitingCard;

  /// Web en.json "bank.pending.heading".
  ///
  /// In en, this message translates to:
  /// **'Pending at the bank'**
  String get bank_pending_heading;

  /// Web en.json "bank.pending.more".
  ///
  /// In en, this message translates to:
  /// **'And {count} more.'**
  String bank_pending_more(String count);

  /// Web en.json "bank.pending.notCounted".
  ///
  /// In en, this message translates to:
  /// **'Not in your balance until they post.'**
  String get bank_pending_notCounted;

  /// Web en.json "bank.prompt.waiting".
  ///
  /// In en, this message translates to:
  /// **'{count} waiting on you.'**
  String bank_prompt_waiting(String count);

  /// Web en.json "bank.provider".
  ///
  /// In en, this message translates to:
  /// **'SimpleFIN Bridge'**
  String get bank_provider;

  /// Web en.json "bank.providerNote".
  ///
  /// In en, this message translates to:
  /// **'Your own SimpleFIN account · read-only'**
  String get bank_providerNote;

  /// Web en.json "bank.question.afterFromFile".
  ///
  /// In en, this message translates to:
  /// **'Yours came from a bank or file, so it can\'t take these details.'**
  String get bank_question_afterFromFile;

  /// Web en.json "bank.question.afterLede".
  ///
  /// In en, this message translates to:
  /// **'You recorded this after the bank brought it in.'**
  String get bank_question_afterLede;

  /// Web en.json "bank.question.amountChange".
  ///
  /// In en, this message translates to:
  /// **'Your {yours} → bank\'s {bank}'**
  String bank_question_amountChange(String yours, String bank);

  /// Web en.json "bank.question.amountHeld.BILL".
  ///
  /// In en, this message translates to:
  /// **'It paid a bill, so its amount stays. Change it on the bill first.'**
  String get bank_question_amountHeld_BILL;

  /// Web en.json "bank.question.amountHeld.CARD".
  ///
  /// In en, this message translates to:
  /// **'It\'s part of a card payment, so its amount stays.'**
  String get bank_question_amountHeld_CARD;

  /// Web en.json "bank.question.amountHeld.DEBT".
  ///
  /// In en, this message translates to:
  /// **'It\'s a debt payment, so its amount stays. Change it there first.'**
  String get bank_question_amountHeld_DEBT;

  /// Web en.json "bank.question.amountHeld.GOAL".
  ///
  /// In en, this message translates to:
  /// **'It\'s a goal record, so its amount stays. Change it there first.'**
  String get bank_question_amountHeld_GOAL;

  /// Web en.json "bank.question.amountHeld.INVESTMENT".
  ///
  /// In en, this message translates to:
  /// **'It\'s money moved to an investment, so its amount stays.'**
  String get bank_question_amountHeld_INVESTMENT;

  /// Web en.json "bank.question.amountHeld.OTHER".
  ///
  /// In en, this message translates to:
  /// **'Something else uses its amount, so it stays.'**
  String get bank_question_amountHeld_OTHER;

  /// Web en.json "bank.question.amountHeld.PAYCHECK".
  ///
  /// In en, this message translates to:
  /// **'It\'s a paycheck, so its amount stays. Change it there first.'**
  String get bank_question_amountHeld_PAYCHECK;

  /// Web en.json "bank.question.amountHeld.RECONCILED".
  ///
  /// In en, this message translates to:
  /// **'It\'s in a reconciled statement, so its amount stays.'**
  String get bank_question_amountHeld_RECONCILED;

  /// Web en.json "bank.question.amountHeld.SPLIT".
  ///
  /// In en, this message translates to:
  /// **'It\'s split across categories, so its amount stays. Change the lines first.'**
  String get bank_question_amountHeld_SPLIT;

  /// Web en.json "bank.question.amountHeld.TRANSFER".
  ///
  /// In en, this message translates to:
  /// **'It\'s part of a transfer, so its amount stays.'**
  String get bank_question_amountHeld_TRANSFER;

  /// Web en.json "bank.question.fromBank".
  ///
  /// In en, this message translates to:
  /// **'From the bank, in {account}'**
  String bank_question_fromBank(String account);

  /// Web en.json "bank.question.gone".
  ///
  /// In en, this message translates to:
  /// **'The entry it looked like has changed or gone.'**
  String get bank_question_gone;

  /// Web en.json "bank.question.notAdoptable".
  ///
  /// In en, this message translates to:
  /// **'That entry already came from a bank or file.'**
  String get bank_question_notAdoptable;

  /// Web en.json "bank.question.recorded".
  ///
  /// In en, this message translates to:
  /// **'You recorded'**
  String get bank_question_recorded;

  /// Web en.json "bank.question.skipAsk".
  ///
  /// In en, this message translates to:
  /// **'Skip this for good?'**
  String get bank_question_skipAsk;

  /// Web en.json "bank.question.skipConfirm".
  ///
  /// In en, this message translates to:
  /// **'Yes, skip it'**
  String get bank_question_skipConfirm;

  /// Web en.json "bank.question.skipHint".
  ///
  /// In en, this message translates to:
  /// **'Skip keeps the bank row out for good.'**
  String get bank_question_skipHint;

  /// Web en.json "bank.question.yours".
  ///
  /// In en, this message translates to:
  /// **'Already entered'**
  String get bank_question_yours;

  /// Web en.json "bank.questions.lede".
  ///
  /// In en, this message translates to:
  /// **'Things from your bank that need an answer.'**
  String get bank_questions_lede;

  /// Web en.json "bank.questions.more".
  ///
  /// In en, this message translates to:
  /// **'{count} more show after these are answered.'**
  String bank_questions_more(String count);

  /// Web en.json "bank.questions.title".
  ///
  /// In en, this message translates to:
  /// **'Needs you'**
  String get bank_questions_title;

  /// Web en.json "bank.reconnect".
  ///
  /// In en, this message translates to:
  /// **'Reconnect'**
  String get bank_reconnect;

  /// Web en.json "bank.reconnect.lede".
  ///
  /// In en, this message translates to:
  /// **'Paste a new setup token. Links that still match are kept.'**
  String get bank_reconnect_lede;

  /// Web en.json "bank.reconnected".
  ///
  /// In en, this message translates to:
  /// **'Reconnected.'**
  String get bank_reconnected;

  /// Web en.json "bank.removeContribution".
  ///
  /// In en, this message translates to:
  /// **'The goal updates. Recorded rows are deleted; rows from the bank stay.'**
  String get bank_removeContribution;

  /// Web en.json "bank.resume".
  ///
  /// In en, this message translates to:
  /// **'Resume'**
  String get bank_resume;

  /// Web en.json "bank.resumeHeading".
  ///
  /// In en, this message translates to:
  /// **'Resume syncing?'**
  String get bank_resumeHeading;

  /// Web en.json "bank.resumeMessage".
  ///
  /// In en, this message translates to:
  /// **'Deleted or skipped rows, and bank connections removed since that backup, can come back.'**
  String get bank_resumeMessage;

  /// Web en.json "bank.resumed".
  ///
  /// In en, this message translates to:
  /// **'Resumed.'**
  String get bank_resumed;

  /// Web en.json "bank.row.heading".
  ///
  /// In en, this message translates to:
  /// **'Use the bank\'s row'**
  String get bank_row_heading;

  /// Web en.json "bank.row.headingFor".
  ///
  /// In en, this message translates to:
  /// **'Use the bank\'s row: {account}'**
  String bank_row_headingFor(String account);

  /// Web en.json "bank.row.recordNew".
  ///
  /// In en, this message translates to:
  /// **'Record a new one'**
  String get bank_row_recordNew;

  /// Web en.json "bank.row.use".
  ///
  /// In en, this message translates to:
  /// **'{amount} from the bank on {date}'**
  String bank_row_use(String amount, String date);

  /// Web en.json "bank.saved".
  ///
  /// In en, this message translates to:
  /// **'Saved.'**
  String get bank_saved;

  /// Web en.json "bank.status.buriedOne".
  ///
  /// In en, this message translates to:
  /// **'Filed under {date}, the date the bank gave it.'**
  String bank_status_buriedOne(String date);

  /// Web en.json "bank.status.buriedRange".
  ///
  /// In en, this message translates to:
  /// **'Filed under {from} to {to}, the dates the bank gave them.'**
  String bank_status_buriedRange(String from, String to);

  /// Web en.json "bank.status.changeSyncFrom".
  ///
  /// In en, this message translates to:
  /// **'Change Sync from'**
  String get bank_status_changeSyncFrom;

  /// Web en.json "bank.status.leftOutMany".
  ///
  /// In en, this message translates to:
  /// **'{count} bank rows from before {date} were left out because you\'d recorded up to then.'**
  String bank_status_leftOutMany(String count, String date);

  /// Web en.json "bank.status.leftOutOne".
  ///
  /// In en, this message translates to:
  /// **'1 bank row from before {date} was left out because you\'d recorded up to then.'**
  String bank_status_leftOutOne(String date);

  /// Web en.json "bank.status.newMany".
  ///
  /// In en, this message translates to:
  /// **'{count} new transactions from your bank'**
  String bank_status_newMany(String count);

  /// Web en.json "bank.status.newOne".
  ///
  /// In en, this message translates to:
  /// **'1 new transaction from your bank'**
  String get bank_status_newOne;

  /// Web en.json "bank.status.pendingMany".
  ///
  /// In en, this message translates to:
  /// **'{count} charges pending at the bank. They\'ll show up here once they post.'**
  String bank_status_pendingMany(String count);

  /// Web en.json "bank.status.pendingOne".
  ///
  /// In en, this message translates to:
  /// **'1 charge pending at the bank. It\'ll show up here once it posts.'**
  String get bank_status_pendingOne;

  /// Web en.json "bank.status.quiet".
  ///
  /// In en, this message translates to:
  /// **'{bank} hasn\'t sent anything new since {date}.'**
  String bank_status_quiet(String bank, String date);

  /// Web en.json "bank.status.quietSignIn".
  ///
  /// In en, this message translates to:
  /// **'You may need to sign in again at SimpleFIN Bridge.'**
  String get bank_status_quietSignIn;

  /// Web en.json "bank.status.yourBank".
  ///
  /// In en, this message translates to:
  /// **'Your bank'**
  String get bank_status_yourBank;

  /// Web en.json "bank.syncBlocked.inProgress".
  ///
  /// In en, this message translates to:
  /// **'A check is running now.'**
  String get bank_syncBlocked_inProgress;

  /// Web en.json "bank.syncBlocked.key".
  ///
  /// In en, this message translates to:
  /// **'Check now is off until the key is restored.'**
  String get bank_syncBlocked_key;

  /// Web en.json "bank.syncBlocked.limited".
  ///
  /// In en, this message translates to:
  /// **'Check now is off while SimpleFIN is limiting requests.'**
  String get bank_syncBlocked_limited;

  /// Web en.json "bank.syncBlocked.noLinks".
  ///
  /// In en, this message translates to:
  /// **'Link an account to check it.'**
  String get bank_syncBlocked_noLinks;

  /// Web en.json "bank.syncBlocked.off".
  ///
  /// In en, this message translates to:
  /// **'Bank connections are turned off on this server.'**
  String get bank_syncBlocked_off;

  /// Web en.json "bank.syncBlocked.reconnect".
  ///
  /// In en, this message translates to:
  /// **'Check now is off until you reconnect.'**
  String get bank_syncBlocked_reconnect;

  /// Web en.json "bank.syncBlocked.suspended".
  ///
  /// In en, this message translates to:
  /// **'Check now is off while the connection is paused.'**
  String get bank_syncBlocked_suspended;

  /// Web en.json "bank.syncBlocked.until".
  ///
  /// In en, this message translates to:
  /// **'Check now works up to 4 times a day, 15 minutes apart. Next: {whenValue}.'**
  String bank_syncBlocked_until(String whenValue);

  /// Web en.json "bank.synced.done".
  ///
  /// In en, this message translates to:
  /// **'Synced.'**
  String get bank_synced_done;

  /// Web en.json "bank.takeoverHeading".
  ///
  /// In en, this message translates to:
  /// **'Replace their connection?'**
  String get bank_takeoverHeading;

  /// Web en.json "bank.takeoverMessage".
  ///
  /// In en, this message translates to:
  /// **'This replaces their SimpleFIN connection with yours.'**
  String get bank_takeoverMessage;

  /// Web en.json "bank.title".
  ///
  /// In en, this message translates to:
  /// **'Bank connections'**
  String get bank_title;

  /// Web en.json "bank.token.hint".
  ///
  /// In en, this message translates to:
  /// **'Make one at SimpleFIN and paste it here. It works once.'**
  String get bank_token_hint;

  /// Web en.json "bank.token.label".
  ///
  /// In en, this message translates to:
  /// **'SimpleFIN setup token'**
  String get bank_token_label;

  /// Web en.json "bank.undoKeepsBankRows".
  ///
  /// In en, this message translates to:
  /// **'Rows that came from the bank stay, as ordinary rows.'**
  String get bank_undoKeepsBankRows;

  /// Web en.json "bank.unreadable".
  ///
  /// In en, this message translates to:
  /// **'{count} bank rows couldn\'t be read. Type them by hand.'**
  String bank_unreadable(String count);

  /// Web en.json "bank.unreadableOne".
  ///
  /// In en, this message translates to:
  /// **'{count} bank row couldn\'t be read. Type it by hand.'**
  String bank_unreadableOne(String count);

  /// Web en.json "billMatch.account.any".
  ///
  /// In en, this message translates to:
  /// **'Any account'**
  String get billMatch_account_any;

  /// Web en.json "billMatch.account.label".
  ///
  /// In en, this message translates to:
  /// **'Only in this account'**
  String get billMatch_account_label;

  /// Web en.json "billMatch.action.countExtra".
  ///
  /// In en, this message translates to:
  /// **'Yes, count it'**
  String get billMatch_action_countExtra;

  /// Web en.json "billMatch.action.dontCount".
  ///
  /// In en, this message translates to:
  /// **'No, just mark paid'**
  String get billMatch_action_dontCount;

  /// Web en.json "billMatch.action.dontCountCard".
  ///
  /// In en, this message translates to:
  /// **'No'**
  String get billMatch_action_dontCountCard;

  /// Web en.json "billMatch.action.markBill".
  ///
  /// In en, this message translates to:
  /// **'Mark {bill} paid'**
  String billMatch_action_markBill(String bill);

  /// Web en.json "billMatch.action.markPaid".
  ///
  /// In en, this message translates to:
  /// **'Mark paid'**
  String get billMatch_action_markPaid;

  /// Web en.json "billMatch.action.notThisBill".
  ///
  /// In en, this message translates to:
  /// **'Not this bill'**
  String get billMatch_action_notThisBill;

  /// Web en.json "billMatch.add".
  ///
  /// In en, this message translates to:
  /// **'Add another name'**
  String get billMatch_add;

  /// Web en.json "billMatch.answer.undone".
  ///
  /// In en, this message translates to:
  /// **'Undone.'**
  String get billMatch_answer_undone;

  /// Web en.json "billMatch.ask.cardExtra".
  ///
  /// In en, this message translates to:
  /// **'{card}: {amount} from {account} on {date}.'**
  String billMatch_ask_cardExtra(String card, String amount, String account, String date);

  /// Web en.json "billMatch.ask.countExtra".
  ///
  /// In en, this message translates to:
  /// **'Count the extra {amount} toward {month}\'s planned extra?'**
  String billMatch_ask_countExtra(String amount, String month);

  /// Web en.json "billMatch.ask.countExtraFixed".
  ///
  /// In en, this message translates to:
  /// **'{bill}: {amount} on {date}. Usually {usual}.'**
  String billMatch_ask_countExtraFixed(String bill, String amount, String date, String usual);

  /// Web en.json "billMatch.ask.countExtraRange".
  ///
  /// In en, this message translates to:
  /// **'{bill}: {amount} on {date}. Usually {low}–{high}.'**
  String billMatch_ask_countExtraRange(
    String bill,
    String amount,
    String date,
    String low,
    String high,
  );

  /// Web en.json "billMatch.ask.fixed".
  ///
  /// In en, this message translates to:
  /// **'Usually {amount}. Is it this bill?'**
  String billMatch_ask_fixed(String amount);

  /// Web en.json "billMatch.ask.noDate".
  ///
  /// In en, this message translates to:
  /// **'No unpaid {bill} bill near then.'**
  String billMatch_ask_noDate(String bill);

  /// Web en.json "billMatch.ask.otherAnswers".
  ///
  /// In en, this message translates to:
  /// **'Other answers'**
  String get billMatch_ask_otherAnswers;

  /// Web en.json "billMatch.ask.range".
  ///
  /// In en, this message translates to:
  /// **'Usually {low}–{high}. Is it this bill?'**
  String billMatch_ask_range(String low, String high);

  /// Web en.json "billMatch.ask.severalBills".
  ///
  /// In en, this message translates to:
  /// **'It matches {first} and {second}.'**
  String billMatch_ask_severalBills(String first, String second);

  /// Web en.json "billMatch.ask.title".
  ///
  /// In en, this message translates to:
  /// **'{bill}: {amount} on {date}'**
  String billMatch_ask_title(String bill, String amount, String date);

  /// Web en.json "billMatch.ask.titlePayee".
  ///
  /// In en, this message translates to:
  /// **'{amount} to {payee} on {date}'**
  String billMatch_ask_titlePayee(String amount, String payee, String date);

  /// Web en.json "billMatch.ask.twoDates".
  ///
  /// In en, this message translates to:
  /// **'{bill} has 2 unpaid dates near then.'**
  String billMatch_ask_twoDates(String bill);

  /// Web en.json "billMatch.cardPayment.detail".
  ///
  /// In en, this message translates to:
  /// **'{payee}: {amount} from {account} on {date}.'**
  String billMatch_cardPayment_detail(String payee, String amount, String account, String date);

  /// Web en.json "billMatch.cardPayment.done".
  ///
  /// In en, this message translates to:
  /// **'Recorded as a payment to {card}.'**
  String billMatch_cardPayment_done(String card);

  /// Web en.json "billMatch.cardPayment.no".
  ///
  /// In en, this message translates to:
  /// **'No'**
  String get billMatch_cardPayment_no;

  /// Web en.json "billMatch.cardPayment.titleMany".
  ///
  /// In en, this message translates to:
  /// **'Was this a card payment?'**
  String get billMatch_cardPayment_titleMany;

  /// Web en.json "billMatch.cardPayment.titleOne".
  ///
  /// In en, this message translates to:
  /// **'Was this a payment to {card}?'**
  String billMatch_cardPayment_titleOne(String card);

  /// Web en.json "billMatch.cardPayment.which".
  ///
  /// In en, this message translates to:
  /// **'Which card it paid'**
  String get billMatch_cardPayment_which;

  /// Web en.json "billMatch.cardPayment.yesMany".
  ///
  /// In en, this message translates to:
  /// **'Yes, choose the card'**
  String get billMatch_cardPayment_yesMany;

  /// Web en.json "billMatch.cardPayment.yesOne".
  ///
  /// In en, this message translates to:
  /// **'Yes, it paid {card}'**
  String billMatch_cardPayment_yesOne(String card);

  /// Web en.json "billMatch.claim.another".
  ///
  /// In en, this message translates to:
  /// **'No, this is another one'**
  String get billMatch_claim_another;

  /// Web en.json "billMatch.claim.detail".
  ///
  /// In en, this message translates to:
  /// **'{bill}: {amount} from your bank on {date}.'**
  String billMatch_claim_detail(String bill, String amount, String date);

  /// Web en.json "billMatch.claim.done".
  ///
  /// In en, this message translates to:
  /// **'Counted as the {date} payment.'**
  String billMatch_claim_done(String date);

  /// Web en.json "billMatch.claim.same".
  ///
  /// In en, this message translates to:
  /// **'Yes, that was it'**
  String get billMatch_claim_same;

  /// Web en.json "billMatch.claim.title".
  ///
  /// In en, this message translates to:
  /// **'Was your {amount} payment on {date} the {due} payment for {debt}?'**
  String billMatch_claim_title(String amount, String date, String due, String debt);

  /// Web en.json "billMatch.field.hint".
  ///
  /// In en, this message translates to:
  /// **'When a bank row has this name and the amount fits, the bill is marked paid.'**
  String get billMatch_field_hint;

  /// Web en.json "billMatch.field.label".
  ///
  /// In en, this message translates to:
  /// **'How it shows on your statement'**
  String get billMatch_field_label;

  /// Web en.json "billMatch.field.placeholder".
  ///
  /// In en, this message translates to:
  /// **'For example, {name}'**
  String billMatch_field_placeholder(String name);

  /// Web en.json "billMatch.field.saveFailed".
  ///
  /// In en, this message translates to:
  /// **'The bill is saved, but not how it shows on your statement. Try again.'**
  String get billMatch_field_saveFailed;

  /// Web en.json "billMatch.field.text".
  ///
  /// In en, this message translates to:
  /// **'Name on the statement'**
  String get billMatch_field_text;

  /// Mobile only (l10n/mobile.en.json "billMatch.field.unknownKind").
  ///
  /// In en, this message translates to:
  /// **'This bill has a name this app can\'t read. Update the app to change its names.'**
  String get billMatch_field_unknownKind;

  /// Web en.json "billMatch.held.detail".
  ///
  /// In en, this message translates to:
  /// **'Recording it pays {debt} down. Your accounts don\'t change.'**
  String billMatch_held_detail(String debt);

  /// Web en.json "billMatch.held.leave".
  ///
  /// In en, this message translates to:
  /// **'No, leave the debt as is'**
  String get billMatch_held_leave;

  /// Web en.json "billMatch.held.left".
  ///
  /// In en, this message translates to:
  /// **'Left as it is.'**
  String get billMatch_held_left;

  /// Web en.json "billMatch.held.record".
  ///
  /// In en, this message translates to:
  /// **'Yes, record it'**
  String get billMatch_held_record;

  /// Web en.json "billMatch.held.recorded".
  ///
  /// In en, this message translates to:
  /// **'Recorded on {debt}.'**
  String billMatch_held_recorded(String debt);

  /// Web en.json "billMatch.held.title".
  ///
  /// In en, this message translates to:
  /// **'Your bank paid {bill} {amount} on {date}. Record it on {debt}?'**
  String billMatch_held_title(String bill, String amount, String date, String debt);

  /// Web en.json "billMatch.held.undone".
  ///
  /// In en, this message translates to:
  /// **'Undone. Nightjar Budget won\'t ask about this payment again.'**
  String get billMatch_held_undone;

  /// Web en.json "billMatch.kind.CONTAINS".
  ///
  /// In en, this message translates to:
  /// **'Contains this'**
  String get billMatch_kind_CONTAINS;

  /// Web en.json "billMatch.kind.EXACT".
  ///
  /// In en, this message translates to:
  /// **'Is exactly this'**
  String get billMatch_kind_EXACT;

  /// Web en.json "billMatch.kind.STARTS_WITH".
  ///
  /// In en, this message translates to:
  /// **'Starts with this'**
  String get billMatch_kind_STARTS_WITH;

  /// Web en.json "billMatch.kind.label".
  ///
  /// In en, this message translates to:
  /// **'Match when the name'**
  String get billMatch_kind_label;

  /// Web en.json "billMatch.more".
  ///
  /// In en, this message translates to:
  /// **'More options'**
  String get billMatch_more;

  /// Web en.json "billMatch.others".
  ///
  /// In en, this message translates to:
  /// **'Another name'**
  String get billMatch_others;

  /// Web en.json "billMatch.preview.none".
  ///
  /// In en, this message translates to:
  /// **'No recent rows have this name.'**
  String get billMatch_preview_none;

  /// Web en.json "billMatch.preview.one".
  ///
  /// In en, this message translates to:
  /// **'Matches 1 recent row: {payee} · {amount} · {date}'**
  String billMatch_preview_one(String payee, String amount, String date);

  /// Web en.json "billMatch.preview.some".
  ///
  /// In en, this message translates to:
  /// **'Matches {count} recent rows, like {payee} · {amount} · {date}'**
  String billMatch_preview_some(String count, String payee, String amount, String date);

  /// Web en.json "billMatch.remove".
  ///
  /// In en, this message translates to:
  /// **'Remove'**
  String get billMatch_remove;

  /// Web en.json "billMatch.review.item".
  ///
  /// In en, this message translates to:
  /// **'Marked {bill} paid: {amount} from {account} on {date}'**
  String billMatch_review_item(String bill, String amount, String account, String date);

  /// Web en.json "billMatch.review.undo".
  ///
  /// In en, this message translates to:
  /// **'Undo'**
  String get billMatch_review_undo;

  /// Web en.json "billMatch.review.undoFor".
  ///
  /// In en, this message translates to:
  /// **'Undo {bill}'**
  String billMatch_review_undoFor(String bill);

  /// Web en.json "billMatch.row.action".
  ///
  /// In en, this message translates to:
  /// **'Match to a bill or debt'**
  String get billMatch_row_action;

  /// Web en.json "billMatch.row.asked".
  ///
  /// In en, this message translates to:
  /// **'Saved. Check it under Needs you in the check-in.'**
  String get billMatch_row_asked;

  /// Web en.json "billMatch.row.billHint".
  ///
  /// In en, this message translates to:
  /// **'New rows named “{payee}” will match the bill too.'**
  String billMatch_row_billHint(String payee);

  /// Web en.json "billMatch.row.bills".
  ///
  /// In en, this message translates to:
  /// **'Bills'**
  String get billMatch_row_bills;

  /// Web en.json "billMatch.row.cards".
  ///
  /// In en, this message translates to:
  /// **'Paying a card? Use Pay a card on Transactions.'**
  String get billMatch_row_cards;

  /// Web en.json "billMatch.row.debts".
  ///
  /// In en, this message translates to:
  /// **'Debts'**
  String get billMatch_row_debts;

  /// Web en.json "billMatch.row.linkedDebt".
  ///
  /// In en, this message translates to:
  /// **'Paid toward {debt}'**
  String billMatch_row_linkedDebt(String debt);

  /// Web en.json "billMatch.row.marked".
  ///
  /// In en, this message translates to:
  /// **'Saved. {bill} is marked paid with this row.'**
  String billMatch_row_marked(String bill);

  /// Web en.json "billMatch.row.nothing".
  ///
  /// In en, this message translates to:
  /// **'Add a bill on Budget or a debt on Debt plan first.'**
  String get billMatch_row_nothing;

  /// Web en.json "billMatch.row.paidDebt".
  ///
  /// In en, this message translates to:
  /// **'Saved. This row is a payment on {debt}.'**
  String billMatch_row_paidDebt(String debt);

  /// Web en.json "billMatch.row.pick".
  ///
  /// In en, this message translates to:
  /// **'Match this row to'**
  String get billMatch_row_pick;

  /// Web en.json "billMatch.row.remove".
  ///
  /// In en, this message translates to:
  /// **'Remove'**
  String get billMatch_row_remove;

  /// Web en.json "billMatch.row.removed".
  ///
  /// In en, this message translates to:
  /// **'Removed. The row stays in your account.'**
  String get billMatch_row_removed;

  /// Web en.json "billMatch.row.saved".
  ///
  /// In en, this message translates to:
  /// **'Saved. New rows with this name will be matched.'**
  String get billMatch_row_saved;

  /// Web en.json "bills.actualAmount".
  ///
  /// In en, this message translates to:
  /// **'Amount paid'**
  String get bills_actualAmount;

  /// Web en.json "bills.actualAmountHint".
  ///
  /// In en, this message translates to:
  /// **'What really left the account. The budgeted figure is filled in for you.'**
  String get bills_actualAmountHint;

  /// Web en.json "bills.actualAmountHintBlank".
  ///
  /// In en, this message translates to:
  /// **'What really left the account.'**
  String get bills_actualAmountHintBlank;

  /// Web en.json "bills.add".
  ///
  /// In en, this message translates to:
  /// **'Add a bill'**
  String get bills_add;

  /// Web en.json "bills.addAccountToRecord".
  ///
  /// In en, this message translates to:
  /// **'Add an account to record this payment.'**
  String get bills_addAccountToRecord;

  /// Web en.json "bills.addAnAccount".
  ///
  /// In en, this message translates to:
  /// **'Add an account'**
  String get bills_addAnAccount;

  /// Web en.json "bills.addFirst".
  ///
  /// In en, this message translates to:
  /// **'Add your first bill'**
  String get bills_addFirst;

  /// Web en.json "bills.addTitle".
  ///
  /// In en, this message translates to:
  /// **'Add a bill'**
  String get bills_addTitle;

  /// Web en.json "bills.afterEnd".
  ///
  /// In en, this message translates to:
  /// **'Recorded after it ends on {date} · kept'**
  String bills_afterEnd(String date);

  /// Web en.json "bills.amountVaries".
  ///
  /// In en, this message translates to:
  /// **'The amount varies'**
  String get bills_amountVaries;

  /// Web en.json "bills.amountVariesHint".
  ///
  /// In en, this message translates to:
  /// **'For a bill that is never quite the same twice, like electricity.'**
  String get bills_amountVariesHint;

  /// Web en.json "bills.anchorDate".
  ///
  /// In en, this message translates to:
  /// **'Counting from'**
  String get bills_anchorDate;

  /// Web en.json "bills.anchorDateHint".
  ///
  /// In en, this message translates to:
  /// **'A date it was due. “Every other week” needs one.'**
  String get bills_anchorDateHint;

  /// Web en.json "bills.beforeStart".
  ///
  /// In en, this message translates to:
  /// **'From before this bill started on {date} · still counted'**
  String bills_beforeStart(String date);

  /// Web en.json "bills.beforeStartSkipped".
  ///
  /// In en, this message translates to:
  /// **'Before this bill started · not counted'**
  String get bills_beforeStartSkipped;

  /// Web en.json "bills.billPaidFromHint".
  ///
  /// In en, this message translates to:
  /// **'Usually paid from this account or card. Mark paid uses it; change it per payment.'**
  String get bills_billPaidFromHint;

  /// Web en.json "bills.billsCountEitherWay".
  ///
  /// In en, this message translates to:
  /// **'Bills count whether or not they\'re paid; ticking one off doesn\'t change this.'**
  String get bills_billsCountEitherWay;

  /// Web en.json "bills.byAccount.all".
  ///
  /// In en, this message translates to:
  /// **'Every account'**
  String get bills_byAccount_all;

  /// Web en.json "bills.byAccount.label".
  ///
  /// In en, this message translates to:
  /// **'Show bills paid from'**
  String get bills_byAccount_label;

  /// Web en.json "bills.byAccount.summary".
  ///
  /// In en, this message translates to:
  /// **'On {account}: {bills} · {amount} this month'**
  String bills_byAccount_summary(String account, String bills, String amount);

  /// Web en.json "bills.category".
  ///
  /// In en, this message translates to:
  /// **'Category'**
  String get bills_category;

  /// Web en.json "bills.chart.due".
  ///
  /// In en, this message translates to:
  /// **'Still to pay: {amount}'**
  String bills_chart_due(String amount);

  /// Web en.json "bills.chart.heading".
  ///
  /// In en, this message translates to:
  /// **'Paid so far'**
  String get bills_chart_heading;

  /// Web en.json "bills.chart.label".
  ///
  /// In en, this message translates to:
  /// **'{paid} of {count} bills paid in {month}. {amount} still to pay.'**
  String bills_chart_label(String paid, String count, String month, String amount);

  /// Web en.json "bills.chart.overdue".
  ///
  /// In en, this message translates to:
  /// **'Overdue: {amount}'**
  String bills_chart_overdue(String amount);

  /// Web en.json "bills.chart.paid".
  ///
  /// In en, this message translates to:
  /// **'Paid: {paid} of {count}'**
  String bills_chart_paid(String paid, String count);

  /// Web en.json "bills.choose".
  ///
  /// In en, this message translates to:
  /// **'Choose…'**
  String get bills_choose;

  /// Web en.json "bills.committed".
  ///
  /// In en, this message translates to:
  /// **'Committed this month'**
  String get bills_committed;

  /// Web en.json "bills.committed.addEnvelope".
  ///
  /// In en, this message translates to:
  /// **'Add one'**
  String get bills_committed_addEnvelope;

  /// Web en.json "bills.committed.bills".
  ///
  /// In en, this message translates to:
  /// **'Bills'**
  String get bills_committed_bills;

  /// Web en.json "bills.committed.debtPayments".
  ///
  /// In en, this message translates to:
  /// **'Debt payments'**
  String get bills_committed_debtPayments;

  /// Web en.json "bills.committed.envelopes".
  ///
  /// In en, this message translates to:
  /// **'Envelopes'**
  String get bills_committed_envelopes;

  /// Web en.json "bills.committed.envelopesFor".
  ///
  /// In en, this message translates to:
  /// **'Open envelopes for {month}'**
  String bills_committed_envelopesFor(String month);

  /// Web en.json "bills.committed.goals".
  ///
  /// In en, this message translates to:
  /// **'Goals'**
  String get bills_committed_goals;

  /// Web en.json "bills.committed.noEnvelopes".
  ///
  /// In en, this message translates to:
  /// **'No envelopes for {month}.'**
  String bills_committed_noEnvelopes(String month);

  /// Web en.json "bills.committed.none".
  ///
  /// In en, this message translates to:
  /// **'Nothing here this month.'**
  String get bills_committed_none;

  /// Web en.json "bills.committed.notCounted".
  ///
  /// In en, this message translates to:
  /// **'Not counted this month:'**
  String get bills_committed_notCounted;

  /// Web en.json "bills.committed.notInPlan".
  ///
  /// In en, this message translates to:
  /// **'Spent outside your plan'**
  String get bills_committed_notInPlan;

  /// Web en.json "bills.committed.notInPlan.goalWithdrawals".
  ///
  /// In en, this message translates to:
  /// **'Less money taken from goals'**
  String get bills_committed_notInPlan_goalWithdrawals;

  /// Web en.json "bills.committed.notInPlan.more".
  ///
  /// In en, this message translates to:
  /// **'and {count} more'**
  String bills_committed_notInPlan_more(String count);

  /// Web en.json "bills.committed.notInPlan.noPayee".
  ///
  /// In en, this message translates to:
  /// **'No payee'**
  String get bills_committed_notInPlan_noPayee;

  /// Web en.json "bills.committed.overPlan".
  ///
  /// In en, this message translates to:
  /// **'Spent past envelopes'**
  String get bills_committed_overPlan;

  /// Web en.json "bills.committed.overPlan.archived".
  ///
  /// In en, this message translates to:
  /// **'archived'**
  String get bills_committed_overPlan_archived;

  /// Web en.json "bills.committed.overPlan.item".
  ///
  /// In en, this message translates to:
  /// **'spent {spent} of {allocated}'**
  String bills_committed_overPlan_item(String spent, String allocated);

  /// Web en.json "bills.committed.paidBy".
  ///
  /// In en, this message translates to:
  /// **'{debt} · paid by {bill}'**
  String bills_committed_paidBy(String debt, String bill);

  /// Web en.json "bills.committed.planExtra".
  ///
  /// In en, this message translates to:
  /// **'Debt plan extra'**
  String get bills_committed_planExtra;

  /// Web en.json "bills.committed.plannedExtraDelete".
  ///
  /// In en, this message translates to:
  /// **'Delete. {label}'**
  String bills_committed_plannedExtraDelete(String label);

  /// Web en.json "bills.committed.plannedExtraEdit".
  ///
  /// In en, this message translates to:
  /// **'Edit. {label}'**
  String bills_committed_plannedExtraEdit(String label);

  /// Web en.json "bills.committed.plannedExtraFor".
  ///
  /// In en, this message translates to:
  /// **'Planned extra: {name}'**
  String bills_committed_plannedExtraFor(String name);

  /// Web en.json "bills.committed.plannedExtraNotCounted".
  ///
  /// In en, this message translates to:
  /// **'No debt can take it, so it is not counted.'**
  String get bills_committed_plannedExtraNotCounted;

  /// Web en.json "bills.committed.plannedExtraPlan".
  ///
  /// In en, this message translates to:
  /// **'Planned extra: let the plan decide'**
  String get bills_committed_plannedExtraPlan;

  /// Web en.json "bills.committed.plannedExtraPlanNow".
  ///
  /// In en, this message translates to:
  /// **'Planned extra: let the plan decide ({name} now)'**
  String bills_committed_plannedExtraPlanNow(String name);

  /// Web en.json "bills.committed.reason.ARCHIVED".
  ///
  /// In en, this message translates to:
  /// **'archived'**
  String get bills_committed_reason_ARCHIVED;

  /// Web en.json "bills.committed.reason.NOTHING_THIS_MONTH".
  ///
  /// In en, this message translates to:
  /// **'nothing planned for this month'**
  String get bills_committed_reason_NOTHING_THIS_MONTH;

  /// Web en.json "bills.committed.reason.OTHER_CURRENCY".
  ///
  /// In en, this message translates to:
  /// **'in another currency'**
  String get bills_committed_reason_OTHER_CURRENCY;

  /// Web en.json "bills.committed.reason.PAID_OFF_BY_PLAN".
  ///
  /// In en, this message translates to:
  /// **'paid off by then in your debt plan'**
  String get bills_committed_reason_PAID_OFF_BY_PLAN;

  /// Web en.json "bills.committed.repeatsFrom".
  ///
  /// In en, this message translates to:
  /// **'{name} repeats from {month}'**
  String bills_committed_repeatsFrom(String name, String month);

  /// Web en.json "bills.committed.zeroWhy".
  ///
  /// In en, this message translates to:
  /// **'Nothing counts here this month:'**
  String get bills_committed_zeroWhy;

  /// Web en.json "bills.created".
  ///
  /// In en, this message translates to:
  /// **'Bill added.'**
  String get bills_created;

  /// Web en.json "bills.dayOfMonth".
  ///
  /// In en, this message translates to:
  /// **'Day of the month'**
  String get bills_dayOfMonth;

  /// Web en.json "bills.dayOfMonthHint".
  ///
  /// In en, this message translates to:
  /// **'The 29th, 30th and 31st fall on the last day of a shorter month.'**
  String get bills_dayOfMonthHint;

  /// Web en.json "bills.dayOfWeek".
  ///
  /// In en, this message translates to:
  /// **'Day of the week'**
  String get bills_dayOfWeek;

  /// Web en.json "bills.debt.create".
  ///
  /// In en, this message translates to:
  /// **'Create the debt now'**
  String get bills_debt_create;

  /// Web en.json "bills.debt.createHint".
  ///
  /// In en, this message translates to:
  /// **'The minimum uses this bill\'s amount and dates. Add what you owe and the rate.'**
  String get bills_debt_createHint;

  /// Web en.json "bills.debt.link".
  ///
  /// In en, this message translates to:
  /// **'Link a debt you already have'**
  String get bills_debt_link;

  /// Web en.json "bills.debt.linked".
  ///
  /// In en, this message translates to:
  /// **'Pays off {debt}.'**
  String bills_debt_linked(String debt);

  /// Web en.json "bills.debt.noneToLink".
  ///
  /// In en, this message translates to:
  /// **'Every debt is already paid by a bill, or there are none yet.'**
  String get bills_debt_noneToLink;

  /// Web en.json "bills.debt.openDebt".
  ///
  /// In en, this message translates to:
  /// **'Change it on the debt'**
  String get bills_debt_openDebt;

  /// Web en.json "bills.debt.paysOff".
  ///
  /// In en, this message translates to:
  /// **'This bill pays off a debt'**
  String get bills_debt_paysOff;

  /// Web en.json "bills.debt.which".
  ///
  /// In en, this message translates to:
  /// **'Which debt'**
  String get bills_debt_which;

  /// Web en.json "bills.deleteHeading".
  ///
  /// In en, this message translates to:
  /// **'Delete {name}?'**
  String bills_deleteHeading(String name);

  /// Web en.json "bills.deleteMessage".
  ///
  /// In en, this message translates to:
  /// **'Everything recorded about it goes. Transactions stay. This can\'t be undone.'**
  String get bills_deleteMessage;

  /// Web en.json "bills.deleted".
  ///
  /// In en, this message translates to:
  /// **'Bill deleted.'**
  String get bills_deleted;

  /// Web en.json "bills.dueDate".
  ///
  /// In en, this message translates to:
  /// **'Date it was due'**
  String get bills_dueDate;

  /// Web en.json "bills.dueDateHint".
  ///
  /// In en, this message translates to:
  /// **'Irregular bills have no date, so this is the date the payment is recorded.'**
  String get bills_dueDateHint;

  /// Web en.json "bills.editTitle".
  ///
  /// In en, this message translates to:
  /// **'Edit bill'**
  String get bills_editTitle;

  /// Web en.json "bills.emptyBody".
  ///
  /// In en, this message translates to:
  /// **'A bill leaves on a date: rent, a phone contract. Add one to see it before it\'s due.'**
  String get bills_emptyBody;

  /// Web en.json "bills.emptyReadOnly".
  ///
  /// In en, this message translates to:
  /// **'Ask an owner or member of your household to set some up.'**
  String get bills_emptyReadOnly;

  /// Web en.json "bills.endBeforeStart".
  ///
  /// In en, this message translates to:
  /// **'A bill can\'t end before it starts.'**
  String get bills_endBeforeStart;

  /// Web en.json "bills.endedHeading".
  ///
  /// In en, this message translates to:
  /// **'Ended bills'**
  String get bills_endedHeading;

  /// Web en.json "bills.endedLine".
  ///
  /// In en, this message translates to:
  /// **'Ended {date}'**
  String bills_endedLine(String date);

  /// Web en.json "bills.endedNote".
  ///
  /// In en, this message translates to:
  /// **'Nothing is due after the end date; everything recorded is kept.'**
  String get bills_endedNote;

  /// Web en.json "bills.endsOn".
  ///
  /// In en, this message translates to:
  /// **'Ends on (optional)'**
  String get bills_endsOn;

  /// Web en.json "bills.endsOnHint".
  ///
  /// In en, this message translates to:
  /// **'Nothing is due after this date. Leave it empty if the bill goes on.'**
  String get bills_endsOnHint;

  /// Web en.json "bills.endsOnLine".
  ///
  /// In en, this message translates to:
  /// **'Ends {date}'**
  String bills_endsOnLine(String date);

  /// Web en.json "bills.envelopes.allocated".
  ///
  /// In en, this message translates to:
  /// **'Set aside this month'**
  String get bills_envelopes_allocated;

  /// Web en.json "bills.envelopes.body".
  ///
  /// In en, this message translates to:
  /// **'What you\'ve set aside for spending that varies week to week.'**
  String get bills_envelopes_body;

  /// Web en.json "bills.envelopes.heading".
  ///
  /// In en, this message translates to:
  /// **'Envelopes'**
  String get bills_envelopes_heading;

  /// Web en.json "bills.envelopes.open".
  ///
  /// In en, this message translates to:
  /// **'Open envelopes'**
  String get bills_envelopes_open;

  /// Web en.json "bills.everyMonths.after".
  ///
  /// In en, this message translates to:
  /// **'months'**
  String get bills_everyMonths_after;

  /// Web en.json "bills.everyMonths.before".
  ///
  /// In en, this message translates to:
  /// **'Every'**
  String get bills_everyMonths_before;

  /// Web en.json "bills.everyMonths.firstDue".
  ///
  /// In en, this message translates to:
  /// **'First due'**
  String get bills_everyMonths_firstDue;

  /// Web en.json "bills.everyMonths.firstPayday".
  ///
  /// In en, this message translates to:
  /// **'First payday'**
  String get bills_everyMonths_firstPayday;

  /// Web en.json "bills.everyMonths.invalid".
  ///
  /// In en, this message translates to:
  /// **'Enter 2 to 11 months.'**
  String get bills_everyMonths_invalid;

  /// Web en.json "bills.expectedAmount".
  ///
  /// In en, this message translates to:
  /// **'Amount'**
  String get bills_expectedAmount;

  /// Web en.json "bills.expectedAmountHint".
  ///
  /// In en, this message translates to:
  /// **'What you expect it to be, in {currency}.'**
  String bills_expectedAmountHint(String currency);

  /// Web en.json "bills.expectedLabel".
  ///
  /// In en, this message translates to:
  /// **'Budgeted'**
  String get bills_expectedLabel;

  /// Web en.json "bills.firstPayment".
  ///
  /// In en, this message translates to:
  /// **'First payment'**
  String get bills_firstPayment;

  /// Web en.json "bills.firstPaymentHint".
  ///
  /// In en, this message translates to:
  /// **'First due date. It repeats every other week from there.'**
  String get bills_firstPaymentHint;

  /// Web en.json "bills.forget".
  ///
  /// In en, this message translates to:
  /// **'Forget'**
  String get bills_forget;

  /// Web en.json "bills.forgetDebtNote".
  ///
  /// In en, this message translates to:
  /// **'Any debt payment recorded with it on {debt} is removed too.'**
  String bills_forgetDebtNote(String debt);

  /// Web en.json "bills.forgetHeading".
  ///
  /// In en, this message translates to:
  /// **'Forget what was recorded?'**
  String get bills_forgetHeading;

  /// Web en.json "bills.forgetMessage".
  ///
  /// In en, this message translates to:
  /// **'Removes what was recorded for that date, so it reads as planned again.'**
  String get bills_forgetMessage;

  /// Web en.json "bills.forgetRecordedMessage".
  ///
  /// In en, this message translates to:
  /// **'Reads as planned again, and the transaction it recorded in {account} is deleted.'**
  String bills_forgetRecordedMessage(String account);

  /// Web en.json "bills.forgotten".
  ///
  /// In en, this message translates to:
  /// **'Forgotten. That date reads as planned again.'**
  String get bills_forgotten;

  /// Web en.json "bills.goalsNote".
  ///
  /// In en, this message translates to:
  /// **'Goals count the monthly plan, or what you recorded if more. Earlier savings never count.'**
  String get bills_goalsNote;

  /// Web en.json "bills.heading".
  ///
  /// In en, this message translates to:
  /// **'Your bills'**
  String get bills_heading;

  /// Web en.json "bills.howOften".
  ///
  /// In en, this message translates to:
  /// **'How often'**
  String get bills_howOften;

  /// Web en.json "bills.income.account".
  ///
  /// In en, this message translates to:
  /// **'Account it lands in'**
  String get bills_income_account;

  /// Web en.json "bills.income.addFirst".
  ///
  /// In en, this message translates to:
  /// **'Add your first income source'**
  String get bills_income_addFirst;

  /// Web en.json "bills.income.addTitle".
  ///
  /// In en, this message translates to:
  /// **'Add an income source'**
  String get bills_income_addTitle;

  /// Web en.json "bills.income.addToAccount".
  ///
  /// In en, this message translates to:
  /// **'Add to {account}'**
  String bills_income_addToAccount(String account);

  /// Web en.json "bills.income.amount".
  ///
  /// In en, this message translates to:
  /// **'Amount each time'**
  String get bills_income_amount;

  /// Web en.json "bills.income.amountHint".
  ///
  /// In en, this message translates to:
  /// **'What arrives each date, in {currency}. The month\'s total comes from the schedule.'**
  String bills_income_amountHint(String currency);

  /// Web en.json "bills.income.arrivals".
  ///
  /// In en, this message translates to:
  /// **'{count} arrivals this month'**
  String bills_income_arrivals(String count);

  /// Web en.json "bills.income.arrivalsOne".
  ///
  /// In en, this message translates to:
  /// **'1 arrival this month'**
  String get bills_income_arrivalsOne;

  /// Web en.json "bills.income.changePlanned".
  ///
  /// In en, this message translates to:
  /// **'Change the planned amount'**
  String get bills_income_changePlanned;

  /// Web en.json "bills.income.changeReceived".
  ///
  /// In en, this message translates to:
  /// **'Change the amount received'**
  String get bills_income_changeReceived;

  /// Web en.json "bills.income.chooseDeposit".
  ///
  /// In en, this message translates to:
  /// **'Choose a deposit'**
  String get bills_income_chooseDeposit;

  /// Web en.json "bills.income.created".
  ///
  /// In en, this message translates to:
  /// **'Income source added.'**
  String get bills_income_created;

  /// Web en.json "bills.income.deleteHeading".
  ///
  /// In en, this message translates to:
  /// **'Delete {name}?'**
  String bills_income_deleteHeading(String name);

  /// Web en.json "bills.income.deleteMessage".
  ///
  /// In en, this message translates to:
  /// **'This source and its part in any month\'s figures go. Transactions stay. Can\'t be undone.'**
  String get bills_income_deleteMessage;

  /// Web en.json "bills.income.deleted".
  ///
  /// In en, this message translates to:
  /// **'Income source deleted.'**
  String get bills_income_deleted;

  /// Web en.json "bills.income.deposit".
  ///
  /// In en, this message translates to:
  /// **'Deposit'**
  String get bills_income_deposit;

  /// Web en.json "bills.income.eachLabel".
  ///
  /// In en, this message translates to:
  /// **'Each time'**
  String get bills_income_eachLabel;

  /// Web en.json "bills.income.editSchedule".
  ///
  /// In en, this message translates to:
  /// **'Edit the whole schedule'**
  String get bills_income_editSchedule;

  /// Web en.json "bills.income.editTitle".
  ///
  /// In en, this message translates to:
  /// **'Edit income source'**
  String get bills_income_editTitle;

  /// Web en.json "bills.income.emptyBody".
  ///
  /// In en, this message translates to:
  /// **'Money arriving on a schedule: salary, pension. Add one to see what\'s left.'**
  String get bills_income_emptyBody;

  /// Web en.json "bills.income.endDate".
  ///
  /// In en, this message translates to:
  /// **'Last day it counts'**
  String get bills_income_endDate;

  /// Web en.json "bills.income.endDateHint".
  ///
  /// In en, this message translates to:
  /// **'Usually the date of the last paycheck.'**
  String get bills_income_endDateHint;

  /// Web en.json "bills.income.endedOn".
  ///
  /// In en, this message translates to:
  /// **'Counts until {date}'**
  String bills_income_endedOn(String date);

  /// Web en.json "bills.income.fromDate".
  ///
  /// In en, this message translates to:
  /// **'From a date'**
  String get bills_income_fromDate;

  /// Web en.json "bills.income.fromNext".
  ///
  /// In en, this message translates to:
  /// **'From the next paycheck'**
  String get bills_income_fromNext;

  /// Web en.json "bills.income.fromWhen".
  ///
  /// In en, this message translates to:
  /// **'From when?'**
  String get bills_income_fromWhen;

  /// Web en.json "bills.income.fromWhenHint".
  ///
  /// In en, this message translates to:
  /// **'Paychecks before it keep the pay they had.'**
  String get bills_income_fromWhenHint;

  /// Web en.json "bills.income.hourlyRate".
  ///
  /// In en, this message translates to:
  /// **'Take-home per hour'**
  String get bills_income_hourlyRate;

  /// Web en.json "bills.income.hourlyRateHint".
  ///
  /// In en, this message translates to:
  /// **'Take-home pay per hour, after tax and deductions, in {currency}.'**
  String bills_income_hourlyRateHint(String currency);

  /// Web en.json "bills.income.hourlyTerms".
  ///
  /// In en, this message translates to:
  /// **'{rate} an hour · {min}–{max} hours a week'**
  String bills_income_hourlyTerms(String rate, String min, String max);

  /// Web en.json "bills.income.hours".
  ///
  /// In en, this message translates to:
  /// **'Hours per week'**
  String get bills_income_hours;

  /// Web en.json "bills.income.hoursHint".
  ///
  /// In en, this message translates to:
  /// **'The plan counts the fewest hours until a paycheck arrives, then what really arrived.'**
  String get bills_income_hoursHint;

  /// Web en.json "bills.income.howArrived".
  ///
  /// In en, this message translates to:
  /// **'How did it arrive?'**
  String get bills_income_howArrived;

  /// Web en.json "bills.income.inAccount".
  ///
  /// In en, this message translates to:
  /// **'In {account}'**
  String bills_income_inAccount(String account);

  /// Web en.json "bills.income.irregularHint".
  ///
  /// In en, this message translates to:
  /// **'No set date. Mark it received when it comes.'**
  String get bills_income_irregularHint;

  /// Web en.json "bills.income.keepsLinkedNote".
  ///
  /// In en, this message translates to:
  /// **'The linked transaction isn\'t changed. Only this paycheck\'s figure is.'**
  String get bills_income_keepsLinkedNote;

  /// Web en.json "bills.income.keepsRecordedNote".
  ///
  /// In en, this message translates to:
  /// **'The deposit stays in its account. Its amount changes to match.'**
  String get bills_income_keepsRecordedNote;

  /// Web en.json "bills.income.maxHours".
  ///
  /// In en, this message translates to:
  /// **'Most'**
  String get bills_income_maxHours;

  /// Web en.json "bills.income.minHours".
  ///
  /// In en, this message translates to:
  /// **'Fewest'**
  String get bills_income_minHours;

  /// Web en.json "bills.income.name".
  ///
  /// In en, this message translates to:
  /// **'Name'**
  String get bills_income_name;

  /// Web en.json "bills.income.nameHint".
  ///
  /// In en, this message translates to:
  /// **'What you would call it out loud — “Salary”, “Pension”.'**
  String get bills_income_nameHint;

  /// Web en.json "bills.income.noAccount".
  ///
  /// In en, this message translates to:
  /// **'No account'**
  String get bills_income_noAccount;

  /// Web en.json "bills.income.noDepositTag".
  ///
  /// In en, this message translates to:
  /// **'No deposit'**
  String get bills_income_noDepositTag;

  /// Web en.json "bills.income.noDeposits".
  ///
  /// In en, this message translates to:
  /// **'No unlinked deposit near this date.'**
  String get bills_income_noDeposits;

  /// Web en.json "bills.income.oneTimeFixed".
  ///
  /// In en, this message translates to:
  /// **'One-time income is a fixed amount. Hourly pay is not offered.'**
  String get bills_income_oneTimeFixed;

  /// Web en.json "bills.income.openTransactions".
  ///
  /// In en, this message translates to:
  /// **'Open Transactions'**
  String get bills_income_openTransactions;

  /// Web en.json "bills.income.payKind".
  ///
  /// In en, this message translates to:
  /// **'How it is paid'**
  String get bills_income_payKind;

  /// Web en.json "bills.income.payKind.FIXED".
  ///
  /// In en, this message translates to:
  /// **'A fixed amount'**
  String get bills_income_payKind_FIXED;

  /// Web en.json "bills.income.payKind.HOURLY".
  ///
  /// In en, this message translates to:
  /// **'Hourly'**
  String get bills_income_payKind_HOURLY;

  /// Web en.json "bills.income.plannedAmount".
  ///
  /// In en, this message translates to:
  /// **'Planned for this paycheck'**
  String get bills_income_plannedAmount;

  /// Web en.json "bills.income.plannedAmountHint".
  ///
  /// In en, this message translates to:
  /// **'This and later paychecks plan this. Any later pay change is replaced. No money moves.'**
  String get bills_income_plannedAmountHint;

  /// Web en.json "bills.income.plannedChanged".
  ///
  /// In en, this message translates to:
  /// **'Planned amount saved.'**
  String get bills_income_plannedChanged;

  /// Web en.json "bills.income.plannedLabel".
  ///
  /// In en, this message translates to:
  /// **'Planned'**
  String get bills_income_plannedLabel;

  /// Web en.json "bills.income.range".
  ///
  /// In en, this message translates to:
  /// **'{low} to {high}'**
  String bills_income_range(String low, String high);

  /// Web en.json "bills.income.receive".
  ///
  /// In en, this message translates to:
  /// **'Received'**
  String get bills_income_receive;

  /// Web en.json "bills.income.receiveNoAccount".
  ///
  /// In en, this message translates to:
  /// **'This income has no account. Use a deposit already recorded.'**
  String get bills_income_receiveNoAccount;

  /// Web en.json "bills.income.receiveTitle".
  ///
  /// In en, this message translates to:
  /// **'{name} on {date}'**
  String bills_income_receiveTitle(String name, String date);

  /// Web en.json "bills.income.receivedAgainHint".
  ///
  /// In en, this message translates to:
  /// **'Prefilled with what you recorded. Enter what really landed, in {currency}.'**
  String bills_income_receivedAgainHint(String currency);

  /// Web en.json "bills.income.receivedAmount".
  ///
  /// In en, this message translates to:
  /// **'Amount that arrived'**
  String get bills_income_receivedAmount;

  /// Web en.json "bills.income.receivedAmountHint".
  ///
  /// In en, this message translates to:
  /// **'Prefilled from the plan. Enter what really landed, in {currency}.'**
  String bills_income_receivedAmountHint(String currency);

  /// Web en.json "bills.income.receivedDone".
  ///
  /// In en, this message translates to:
  /// **'Paycheck marked received.'**
  String get bills_income_receivedDone;

  /// Web en.json "bills.income.receivedLabel".
  ///
  /// In en, this message translates to:
  /// **'Received'**
  String get bills_income_receivedLabel;

  /// Web en.json "bills.income.recordDepositFirst".
  ///
  /// In en, this message translates to:
  /// **'Record the deposit in Transactions first, then come back and link it.'**
  String get bills_income_recordDepositFirst;

  /// Web en.json "bills.income.restored".
  ///
  /// In en, this message translates to:
  /// **'Income source restored.'**
  String get bills_income_restored;

  /// Web en.json "bills.income.retireHeading".
  ///
  /// In en, this message translates to:
  /// **'Retire {name}?'**
  String bills_income_retireHeading(String name);

  /// Web en.json "bills.income.retireMessage".
  ///
  /// In en, this message translates to:
  /// **'Choose the last day it counts. Earlier paychecks still count; later months count nothing.'**
  String get bills_income_retireMessage;

  /// Web en.json "bills.income.retired".
  ///
  /// In en, this message translates to:
  /// **'Income source retired.'**
  String get bills_income_retired;

  /// Web en.json "bills.income.retiredHeading".
  ///
  /// In en, this message translates to:
  /// **'Retired income sources'**
  String get bills_income_retiredHeading;

  /// Web en.json "bills.income.schedule".
  ///
  /// In en, this message translates to:
  /// **'When it arrives'**
  String get bills_income_schedule;

  /// Web en.json "bills.income.startDate".
  ///
  /// In en, this message translates to:
  /// **'First paid on (optional)'**
  String get bills_income_startDate;

  /// Web en.json "bills.income.startDateHint".
  ///
  /// In en, this message translates to:
  /// **'No paycheck before this date counts. Leave it empty if it has always been paid.'**
  String get bills_income_startDateHint;

  /// Web en.json "bills.income.startsOn".
  ///
  /// In en, this message translates to:
  /// **'Paid from {date}'**
  String bills_income_startsOn(String date);

  /// Web en.json "bills.income.total".
  ///
  /// In en, this message translates to:
  /// **'Expected this month'**
  String get bills_income_total;

  /// Web en.json "bills.income.undo".
  ///
  /// In en, this message translates to:
  /// **'Undo'**
  String get bills_income_undo;

  /// Web en.json "bills.income.undone".
  ///
  /// In en, this message translates to:
  /// **'Paycheck back to the plan.'**
  String get bills_income_undone;

  /// Web en.json "bills.income.updated".
  ///
  /// In en, this message translates to:
  /// **'Income source saved.'**
  String get bills_income_updated;

  /// Web en.json "bills.income.useDeposit".
  ///
  /// In en, this message translates to:
  /// **'Use a deposit already recorded'**
  String get bills_income_useDeposit;

  /// Web en.json "bills.irregularHint".
  ///
  /// In en, this message translates to:
  /// **'No set date. Mark it paid when it comes.'**
  String get bills_irregularHint;

  /// Web en.json "bills.kind.EVERY_N_MONTHS".
  ///
  /// In en, this message translates to:
  /// **'Every few months'**
  String get bills_kind_EVERY_N_MONTHS;

  /// Web en.json "bills.kind.FORTNIGHTLY".
  ///
  /// In en, this message translates to:
  /// **'Every other week'**
  String get bills_kind_FORTNIGHTLY;

  /// Web en.json "bills.kind.IRREGULAR".
  ///
  /// In en, this message translates to:
  /// **'Irregular'**
  String get bills_kind_IRREGULAR;

  /// Web en.json "bills.kind.MONTHLY".
  ///
  /// In en, this message translates to:
  /// **'Every month'**
  String get bills_kind_MONTHLY;

  /// Web en.json "bills.kind.ONE_TIME".
  ///
  /// In en, this message translates to:
  /// **'One time'**
  String get bills_kind_ONE_TIME;

  /// Web en.json "bills.kind.WEEKLY".
  ///
  /// In en, this message translates to:
  /// **'Every week'**
  String get bills_kind_WEEKLY;

  /// Web en.json "bills.kind.YEARLY".
  ///
  /// In en, this message translates to:
  /// **'Every year'**
  String get bills_kind_YEARLY;

  /// Web en.json "bills.kind.unknown".
  ///
  /// In en, this message translates to:
  /// **'On a schedule'**
  String get bills_kind_unknown;

  /// Web en.json "bills.lede".
  ///
  /// In en, this message translates to:
  /// **'What you plan to pay. Mark one paid from an account to record it.'**
  String get bills_lede;

  /// Web en.json "bills.left".
  ///
  /// In en, this message translates to:
  /// **'left to spend'**
  String get bills_left;

  /// Web en.json "bills.leftHeading".
  ///
  /// In en, this message translates to:
  /// **'What\'s left this month'**
  String get bills_leftHeading;

  /// Web en.json "bills.linkATransaction".
  ///
  /// In en, this message translates to:
  /// **'Link a transaction'**
  String get bills_linkATransaction;

  /// Web en.json "bills.linkATransactionFor".
  ///
  /// In en, this message translates to:
  /// **'Link a transaction to {name}, due {date}'**
  String bills_linkATransactionFor(String name, String date);

  /// Web en.json "bills.markDue".
  ///
  /// In en, this message translates to:
  /// **'Mark as due'**
  String get bills_markDue;

  /// Web en.json "bills.markPaid".
  ///
  /// In en, this message translates to:
  /// **'Mark paid'**
  String get bills_markPaid;

  /// Web en.json "bills.markPaid.linkFromSavings".
  ///
  /// In en, this message translates to:
  /// **'Link the bank\'s transfer from {account}'**
  String bills_markPaid_linkFromSavings(String account);

  /// Web en.json "bills.markPaid.moveFromSavings".
  ///
  /// In en, this message translates to:
  /// **'Also move {amount} from {account}'**
  String bills_markPaid_moveFromSavings(String amount, String account);

  /// Web en.json "bills.markPaid.paysCard".
  ///
  /// In en, this message translates to:
  /// **'This bill pays {card}. Use Pay a card, so its purchases are settled.'**
  String bills_markPaid_paysCard(String card);

  /// Web en.json "bills.markPaid.recordDebt".
  ///
  /// In en, this message translates to:
  /// **'Also record this against {debt}'**
  String bills_markPaid_recordDebt(String debt);

  /// Web en.json "bills.markPaid.recordDebtHint".
  ///
  /// In en, this message translates to:
  /// **'Logs the payment on {debt}, so its balance and history move too.'**
  String bills_markPaid_recordDebtHint(String debt);

  /// Web en.json "bills.markPaidLede".
  ///
  /// In en, this message translates to:
  /// **'{amount}, due {date}. Pick where it came from.'**
  String bills_markPaidLede(String amount, String date);

  /// Web en.json "bills.markPaidLedeCard".
  ///
  /// In en, this message translates to:
  /// **'{amount}, due {date}.'**
  String bills_markPaidLedeCard(String amount, String date);

  /// Web en.json "bills.markPaidTitle".
  ///
  /// In en, this message translates to:
  /// **'Mark {name} paid'**
  String bills_markPaidTitle(String name);

  /// Web en.json "bills.markedDue".
  ///
  /// In en, this message translates to:
  /// **'Marked as due.'**
  String get bills_markedDue;

  /// Web en.json "bills.markedPaid".
  ///
  /// In en, this message translates to:
  /// **'Marked paid.'**
  String get bills_markedPaid;

  /// Web en.json "bills.month".
  ///
  /// In en, this message translates to:
  /// **'Month'**
  String get bills_month;

  /// Web en.json "bills.name".
  ///
  /// In en, this message translates to:
  /// **'Name'**
  String get bills_name;

  /// Web en.json "bills.nameHint".
  ///
  /// In en, this message translates to:
  /// **'What you would call it out loud — “Rent”, “Phone”.'**
  String get bills_nameHint;

  /// Web en.json "bills.noCategory".
  ///
  /// In en, this message translates to:
  /// **'No category'**
  String get bills_noCategory;

  /// Web en.json "bills.notCounted".
  ///
  /// In en, this message translates to:
  /// **'not counted this month'**
  String get bills_notCounted;

  /// Web en.json "bills.oneTime.date".
  ///
  /// In en, this message translates to:
  /// **'Date'**
  String get bills_oneTime_date;

  /// Web en.json "bills.oneTime.dateHint".
  ///
  /// In en, this message translates to:
  /// **'The day it is due or arrives. It counts in that month only.'**
  String get bills_oneTime_dateHint;

  /// Web en.json "bills.otherAmount".
  ///
  /// In en, this message translates to:
  /// **'Paid a different amount…'**
  String get bills_otherAmount;

  /// Web en.json "bills.outstandingLabel".
  ///
  /// In en, this message translates to:
  /// **'Still to pay'**
  String get bills_outstandingLabel;

  /// Web en.json "bills.overdue".
  ///
  /// In en, this message translates to:
  /// **'Overdue'**
  String get bills_overdue;

  /// Web en.json "bills.overspentNote".
  ///
  /// In en, this message translates to:
  /// **'You\'ve spent past your plan this month.'**
  String get bills_overspentNote;

  /// Web en.json "bills.owed.asOfToday".
  ///
  /// In en, this message translates to:
  /// **'Totals are as of today, not the month shown.'**
  String get bills_owed_asOfToday;

  /// Web en.json "bills.owed.body".
  ///
  /// In en, this message translates to:
  /// **'A balance, not a monthly cost, so it isn\'t taken off what\'s left.'**
  String get bills_owed_body;

  /// Web en.json "bills.owed.count".
  ///
  /// In en, this message translates to:
  /// **'Across {count} debts'**
  String bills_owed_count(String count);

  /// Web en.json "bills.owed.countOne".
  ///
  /// In en, this message translates to:
  /// **'On one debt'**
  String get bills_owed_countOne;

  /// Web en.json "bills.owed.heading".
  ///
  /// In en, this message translates to:
  /// **'Owed'**
  String get bills_owed_heading;

  /// Web en.json "bills.owed.help".
  ///
  /// In en, this message translates to:
  /// **'What you owe in all is a balance, not a monthly commitment, so it is not taken off what is left; doing so would tell a household owing a year\'s wages that it has nothing to spend this month. The totals and the count are as they stand today, not as they stood in the month shown, because Nightjar Budget keeps no day-by-day ledger. With debts in several currencies, the count covers all of them and the totals cover one, because adding currencies would need a rate this instance may not have.'**
  String get bills_owed_help;

  /// Web en.json "bills.owed.minimums".
  ///
  /// In en, this message translates to:
  /// **'Minimums a month'**
  String get bills_owed_minimums;

  /// Web en.json "bills.owed.mixedCurrency".
  ///
  /// In en, this message translates to:
  /// **'Count covers every currency; totals are {currency} only.'**
  String bills_owed_mixedCurrency(String currency);

  /// Web en.json "bills.owed.none".
  ///
  /// In en, this message translates to:
  /// **'No debts recorded, so nothing here comes off what is left.'**
  String get bills_owed_none;

  /// Web en.json "bills.owed.notInBills".
  ///
  /// In en, this message translates to:
  /// **'{amount} of minimums isn\'t a bill yet; that part is taken off what\'s left.'**
  String bills_owed_notInBills(String amount);

  /// Web en.json "bills.owed.open".
  ///
  /// In en, this message translates to:
  /// **'Open the debt plan'**
  String get bills_owed_open;

  /// Web en.json "bills.owed.total".
  ///
  /// In en, this message translates to:
  /// **'Owed in all'**
  String get bills_owed_total;

  /// Web en.json "bills.paidByCardPayment".
  ///
  /// In en, this message translates to:
  /// **'Paid by a card payment · {date}'**
  String bills_paidByCardPayment(String date);

  /// Web en.json "bills.paidDate".
  ///
  /// In en, this message translates to:
  /// **'Date paid'**
  String get bills_paidDate;

  /// Web en.json "bills.paidFrom".
  ///
  /// In en, this message translates to:
  /// **'Paid from'**
  String get bills_paidFrom;

  /// Web en.json "bills.paidFromArchived".
  ///
  /// In en, this message translates to:
  /// **'{account} (archived)'**
  String bills_paidFromArchived(String account);

  /// Web en.json "bills.paidFromArchivedAsk".
  ///
  /// In en, this message translates to:
  /// **'{account} is archived. Choose the account you paid it from this time.'**
  String bills_paidFromArchivedAsk(String account);

  /// Web en.json "bills.paidFromArchivedLine".
  ///
  /// In en, this message translates to:
  /// **'Paid from {account} · archived'**
  String bills_paidFromArchivedLine(String account);

  /// Web en.json "bills.paidFromChoose".
  ///
  /// In en, this message translates to:
  /// **'Choose an account'**
  String get bills_paidFromChoose;

  /// Web en.json "bills.paidFromFixed".
  ///
  /// In en, this message translates to:
  /// **'Paid from {account}, by the charge it was matched to.'**
  String bills_paidFromFixed(String account);

  /// Web en.json "bills.paidFromHint".
  ///
  /// In en, this message translates to:
  /// **'Records the payment in that account.'**
  String get bills_paidFromHint;

  /// Web en.json "bills.paidFromNone".
  ///
  /// In en, this message translates to:
  /// **'Not set'**
  String get bills_paidFromNone;

  /// Web en.json "bills.paidFromOther".
  ///
  /// In en, this message translates to:
  /// **'Paid from another account…'**
  String get bills_paidFromOther;

  /// Web en.json "bills.paidLabel".
  ///
  /// In en, this message translates to:
  /// **'Paid'**
  String get bills_paidLabel;

  /// Web en.json "bills.paidNoTransaction".
  ///
  /// In en, this message translates to:
  /// **'Paid, no transaction'**
  String get bills_paidNoTransaction;

  /// Web en.json "bills.paidOnLabel".
  ///
  /// In en, this message translates to:
  /// **'Paid on'**
  String get bills_paidOnLabel;

  /// Web en.json "bills.paidTitle".
  ///
  /// In en, this message translates to:
  /// **'What did you pay for {name}?'**
  String bills_paidTitle(String name);

  /// Web en.json "bills.payAt".
  ///
  /// In en, this message translates to:
  /// **'Pay at {host} ↗'**
  String bills_payAt(String host);

  /// Web en.json "bills.payAtNewTab".
  ///
  /// In en, this message translates to:
  /// **'(opens in a new tab)'**
  String get bills_payAtNewTab;

  /// Web en.json "bills.payUrl".
  ///
  /// In en, this message translates to:
  /// **'Where to pay (optional)'**
  String get bills_payUrl;

  /// Web en.json "bills.payUrlHint".
  ///
  /// In en, this message translates to:
  /// **'Where you pay it, starting https://. Nightjar Budget only links to it.'**
  String get bills_payUrlHint;

  /// Web en.json "bills.payUrlInvalid".
  ///
  /// In en, this message translates to:
  /// **'Use an address that starts with https://'**
  String get bills_payUrlInvalid;

  /// Web en.json "bills.periodLabel".
  ///
  /// In en, this message translates to:
  /// **'Choose a month'**
  String get bills_periodLabel;

  /// Mobile only (l10n/mobile.en.json "bills.phone.depositGoesTo").
  ///
  /// In en, this message translates to:
  /// **'The deposit is recorded in {account}.'**
  String bills_phone_depositGoesTo(String account);

  /// Mobile only (l10n/mobile.en.json "bills.phone.markPaidTitle").
  ///
  /// In en, this message translates to:
  /// **'How was {name} paid?'**
  String bills_phone_markPaidTitle(String name);

  /// Mobile only (l10n/mobile.en.json "bills.phone.noDepositAccount").
  ///
  /// In en, this message translates to:
  /// **'This paycheck has no account. Use a deposit you already recorded.'**
  String get bills_phone_noDepositAccount;

  /// Mobile only (l10n/mobile.en.json "bills.phone.notInPlanOpen").
  ///
  /// In en, this message translates to:
  /// **'Open this transaction in the ledger'**
  String get bills_phone_notInPlanOpen;

  /// Mobile only (l10n/mobile.en.json "bills.phone.notInPlanWhere").
  ///
  /// In en, this message translates to:
  /// **'{date} · {account}'**
  String bills_phone_notInPlanWhere(String date, String account);

  /// Mobile only (l10n/mobile.en.json "bills.phone.useDepositLede").
  ///
  /// In en, this message translates to:
  /// **'Pick the money in that was {name}. Nothing new is recorded.'**
  String bills_phone_useDepositLede(String name);

  /// Mobile only (l10n/mobile.en.json "bills.phone.useDepositNone").
  ///
  /// In en, this message translates to:
  /// **'No unlinked deposits near this date.'**
  String get bills_phone_useDepositNone;

  /// Web en.json "bills.recordIt".
  ///
  /// In en, this message translates to:
  /// **'Record it'**
  String get bills_recordIt;

  /// Web en.json "bills.recordPayment".
  ///
  /// In en, this message translates to:
  /// **'Record a payment'**
  String get bills_recordPayment;

  /// Web en.json "bills.recordTitle".
  ///
  /// In en, this message translates to:
  /// **'Record a payment for {name}'**
  String bills_recordTitle(String name);

  /// Web en.json "bills.recorded.use".
  ///
  /// In en, this message translates to:
  /// **'{amount} to {payee} on {date}, already recorded'**
  String bills_recorded_use(String amount, String payee, String date);

  /// Web en.json "bills.recorded.useDeposit".
  ///
  /// In en, this message translates to:
  /// **'{amount} from {payee} on {date}, already recorded'**
  String bills_recorded_useDeposit(String amount, String payee, String date);

  /// Web en.json "bills.restore".
  ///
  /// In en, this message translates to:
  /// **'Restore'**
  String get bills_restore;

  /// Web en.json "bills.restored".
  ///
  /// In en, this message translates to:
  /// **'Bill restored.'**
  String get bills_restored;

  /// Web en.json "bills.retire".
  ///
  /// In en, this message translates to:
  /// **'Retire'**
  String get bills_retire;

  /// Web en.json "bills.retireHeading".
  ///
  /// In en, this message translates to:
  /// **'Retire {name}?'**
  String bills_retireHeading(String name);

  /// Web en.json "bills.retireMessage".
  ///
  /// In en, this message translates to:
  /// **'Stops being listed in new months. Recorded payments are kept. Restorable.'**
  String get bills_retireMessage;

  /// Web en.json "bills.retired".
  ///
  /// In en, this message translates to:
  /// **'Bill retired.'**
  String get bills_retired;

  /// Web en.json "bills.retiredHeading".
  ///
  /// In en, this message translates to:
  /// **'Retired bills'**
  String get bills_retiredHeading;

  /// Web en.json "bills.retiredNote".
  ///
  /// In en, this message translates to:
  /// **'Not listed in new months; everything recorded is kept.'**
  String get bills_retiredNote;

  /// Web en.json "bills.said.EVERY_N_MONTHS".
  ///
  /// In en, this message translates to:
  /// **'Every {months} months · next {date}'**
  String bills_said_EVERY_N_MONTHS(String months, String date);

  /// Web en.json "bills.said.FORTNIGHTLY".
  ///
  /// In en, this message translates to:
  /// **'Every other {weekday}, counting from {from}'**
  String bills_said_FORTNIGHTLY(String weekday, String from);

  /// Web en.json "bills.said.IRREGULAR".
  ///
  /// In en, this message translates to:
  /// **'Irregular — no set date'**
  String get bills_said_IRREGULAR;

  /// Web en.json "bills.said.MONTHLY".
  ///
  /// In en, this message translates to:
  /// **'Every month on day {day}'**
  String bills_said_MONTHLY(String day);

  /// Web en.json "bills.said.ONE_TIME".
  ///
  /// In en, this message translates to:
  /// **'Once, on {date}'**
  String bills_said_ONE_TIME(String date);

  /// Web en.json "bills.said.WEEKLY".
  ///
  /// In en, this message translates to:
  /// **'Every {weekday}'**
  String bills_said_WEEKLY(String weekday);

  /// Web en.json "bills.said.YEARLY".
  ///
  /// In en, this message translates to:
  /// **'Every year on {date}'**
  String bills_said_YEARLY(String date);

  /// Web en.json "bills.saveUp.alreadySaved".
  ///
  /// In en, this message translates to:
  /// **'Already saved'**
  String get bills_saveUp_alreadySaved;

  /// Web en.json "bills.saveUp.behind".
  ///
  /// In en, this message translates to:
  /// **'{amount} behind'**
  String bills_saveUp_behind(String amount);

  /// Web en.json "bills.saveUp.choose".
  ///
  /// In en, this message translates to:
  /// **'Choose a savings account'**
  String get bills_saveUp_choose;

  /// Web en.json "bills.saveUp.due".
  ///
  /// In en, this message translates to:
  /// **'Due {date}'**
  String bills_saveUp_due(String date);

  /// Web en.json "bills.saveUp.heading".
  ///
  /// In en, this message translates to:
  /// **'Saving up'**
  String get bills_saveUp_heading;

  /// Web en.json "bills.saveUp.hint".
  ///
  /// In en, this message translates to:
  /// **'A share counts each month, so the month it\'s due isn\'t hit.'**
  String get bills_saveUp_hint;

  /// Web en.json "bills.saveUp.into".
  ///
  /// In en, this message translates to:
  /// **'Into'**
  String get bills_saveUp_into;

  /// Web en.json "bills.saveUp.linkLater".
  ///
  /// In en, this message translates to:
  /// **'Link the bank\'s transfer'**
  String get bills_saveUp_linkLater;

  /// Web en.json "bills.saveUp.linked".
  ///
  /// In en, this message translates to:
  /// **'Linked the bank\'s transfer from savings.'**
  String get bills_saveUp_linked;

  /// Web en.json "bills.saveUp.moveLater".
  ///
  /// In en, this message translates to:
  /// **'Move {amount} from {account}'**
  String bills_saveUp_moveLater(String amount, String account);

  /// Web en.json "bills.saveUp.moved".
  ///
  /// In en, this message translates to:
  /// **'Moved back from savings.'**
  String get bills_saveUp_moved;

  /// Web en.json "bills.saveUp.offStays".
  ///
  /// In en, this message translates to:
  /// **'{amount} stays in {account}.'**
  String bills_saveUp_offStays(String amount, String account);

  /// Web en.json "bills.saveUp.paid".
  ///
  /// In en, this message translates to:
  /// **'Paid · saving again from {month}'**
  String bills_saveUp_paid(String month);

  /// Web en.json "bills.saveUp.plan".
  ///
  /// In en, this message translates to:
  /// **'{amount} a month until {date}.'**
  String bills_saveUp_plan(String amount, String date);

  /// Web en.json "bills.saveUp.row".
  ///
  /// In en, this message translates to:
  /// **'Saving {monthly}/mo · {saved} of {target}'**
  String bills_saveUp_row(String monthly, String saved, String target);

  /// Web en.json "bills.saveUp.setAside".
  ///
  /// In en, this message translates to:
  /// **'Set aside'**
  String get bills_saveUp_setAside;

  /// Web en.json "bills.saveUp.setAsideDone".
  ///
  /// In en, this message translates to:
  /// **'Set aside'**
  String get bills_saveUp_setAsideDone;

  /// Web en.json "bills.saveUp.switch".
  ///
  /// In en, this message translates to:
  /// **'Save up for it'**
  String get bills_saveUp_switch;

  /// Web en.json "bills.schedule".
  ///
  /// In en, this message translates to:
  /// **'When it is due'**
  String get bills_schedule;

  /// Web en.json "bills.setAside.amount".
  ///
  /// In en, this message translates to:
  /// **'Amount'**
  String get bills_setAside_amount;

  /// Web en.json "bills.setAside.date".
  ///
  /// In en, this message translates to:
  /// **'Date'**
  String get bills_setAside_date;

  /// Web en.json "bills.setAside.done".
  ///
  /// In en, this message translates to:
  /// **'Set aside.'**
  String get bills_setAside_done;

  /// Web en.json "bills.setAside.from".
  ///
  /// In en, this message translates to:
  /// **'From'**
  String get bills_setAside_from;

  /// Web en.json "bills.setAside.link".
  ///
  /// In en, this message translates to:
  /// **'Link it'**
  String get bills_setAside_link;

  /// Web en.json "bills.setAside.linkIt".
  ///
  /// In en, this message translates to:
  /// **'Already moved it? Link it'**
  String get bills_setAside_linkIt;

  /// Web en.json "bills.setAside.noRows".
  ///
  /// In en, this message translates to:
  /// **'Nothing new in {account} to link.'**
  String bills_setAside_noRows(String account);

  /// Web en.json "bills.setAside.recordIt".
  ///
  /// In en, this message translates to:
  /// **'Record a new one'**
  String get bills_setAside_recordIt;

  /// Web en.json "bills.setAside.title".
  ///
  /// In en, this message translates to:
  /// **'Set aside for {name}'**
  String bills_setAside_title(String name);

  /// Web en.json "bills.setAside.which".
  ///
  /// In en, this message translates to:
  /// **'Which one?'**
  String get bills_setAside_which;

  /// Web en.json "bills.short".
  ///
  /// In en, this message translates to:
  /// **'short this month'**
  String get bills_short;

  /// Web en.json "bills.shortNote".
  ///
  /// In en, this message translates to:
  /// **'Income doesn\'t cover your bills and set-asides this month.'**
  String get bills_shortNote;

  /// Web en.json "bills.skip".
  ///
  /// In en, this message translates to:
  /// **'Skip'**
  String get bills_skip;

  /// Web en.json "bills.skipped".
  ///
  /// In en, this message translates to:
  /// **'Skipped for this month.'**
  String get bills_skipped;

  /// Web en.json "bills.source.AUTO_MATCHED".
  ///
  /// In en, this message translates to:
  /// **'Matched automatically'**
  String get bills_source_AUTO_MATCHED;

  /// Web en.json "bills.source.MANUAL".
  ///
  /// In en, this message translates to:
  /// **'You recorded this'**
  String get bills_source_MANUAL;

  /// Web en.json "bills.source.unknown".
  ///
  /// In en, this message translates to:
  /// **'Recorded'**
  String get bills_source_unknown;

  /// Web en.json "bills.startsOn".
  ///
  /// In en, this message translates to:
  /// **'Starts on (optional)'**
  String get bills_startsOn;

  /// Web en.json "bills.startsOnHint".
  ///
  /// In en, this message translates to:
  /// **'Nothing is due before this date. Leave it empty for a bill you already pay.'**
  String get bills_startsOnHint;

  /// Web en.json "bills.startsOnLine".
  ///
  /// In en, this message translates to:
  /// **'Starts {date}'**
  String bills_startsOnLine(String date);

  /// Web en.json "bills.status.DUE".
  ///
  /// In en, this message translates to:
  /// **'Due'**
  String get bills_status_DUE;

  /// Web en.json "bills.status.PAID".
  ///
  /// In en, this message translates to:
  /// **'Paid'**
  String get bills_status_PAID;

  /// Web en.json "bills.status.SKIPPED".
  ///
  /// In en, this message translates to:
  /// **'Skipped'**
  String get bills_status_SKIPPED;

  /// Web en.json "bills.status.unknown".
  ///
  /// In en, this message translates to:
  /// **'Recorded'**
  String get bills_status_unknown;

  /// Web en.json "bills.stillToPayOf".
  ///
  /// In en, this message translates to:
  /// **'{outstanding} of {total} still to pay'**
  String bills_stillToPayOf(String outstanding, String total);

  /// Web en.json "bills.suggest.add".
  ///
  /// In en, this message translates to:
  /// **'Add it'**
  String get bills_suggest_add;

  /// Web en.json "bills.suggest.cadence.FORTNIGHTLY".
  ///
  /// In en, this message translates to:
  /// **'every two weeks'**
  String get bills_suggest_cadence_FORTNIGHTLY;

  /// Web en.json "bills.suggest.cadence.MONTHLY".
  ///
  /// In en, this message translates to:
  /// **'monthly'**
  String get bills_suggest_cadence_MONTHLY;

  /// Web en.json "bills.suggest.cadence.WEEKLY".
  ///
  /// In en, this message translates to:
  /// **'weekly'**
  String get bills_suggest_cadence_WEEKLY;

  /// Web en.json "bills.suggest.cadence.YEARLY".
  ///
  /// In en, this message translates to:
  /// **'yearly'**
  String get bills_suggest_cadence_YEARLY;

  /// Web en.json "bills.suggest.dismissed".
  ///
  /// In en, this message translates to:
  /// **'{payee} won\'t be suggested again.'**
  String bills_suggest_dismissed(String payee);

  /// Web en.json "bills.suggest.have".
  ///
  /// In en, this message translates to:
  /// **'Already have it'**
  String get bills_suggest_have;

  /// Web en.json "bills.suggest.heading".
  ///
  /// In en, this message translates to:
  /// **'Looks like a bill'**
  String get bills_suggest_heading;

  /// Web en.json "bills.suggest.intro".
  ///
  /// In en, this message translates to:
  /// **'These charges come regularly and no bill covers them. Nothing is added unless you add it.'**
  String get bills_suggest_intro;

  /// Web en.json "bills.suggest.link".
  ///
  /// In en, this message translates to:
  /// **'Link it'**
  String get bills_suggest_link;

  /// Web en.json "bills.suggest.linked".
  ///
  /// In en, this message translates to:
  /// **'Linked. Its charges now count toward that bill.'**
  String get bills_suggest_linked;

  /// Web en.json "bills.suggest.notABill".
  ///
  /// In en, this message translates to:
  /// **'Not a bill'**
  String get bills_suggest_notABill;

  /// Web en.json "bills.suggest.note".
  ///
  /// In en, this message translates to:
  /// **'Adding it plans {amount} {cadence}. No money moves.'**
  String bills_suggest_note(String amount, String cadence);

  /// Web en.json "bills.suggest.seen".
  ///
  /// In en, this message translates to:
  /// **'Seen {count} times in {account}'**
  String bills_suggest_seen(String count, String account);

  /// Web en.json "bills.suggest.summary".
  ///
  /// In en, this message translates to:
  /// **'{amount} {cadence}, next about {date}'**
  String bills_suggest_summary(String amount, String cadence, String date);

  /// Web en.json "bills.suggest.undo".
  ///
  /// In en, this message translates to:
  /// **'Undo'**
  String get bills_suggest_undo;

  /// Web en.json "bills.suggest.whichBill".
  ///
  /// In en, this message translates to:
  /// **'Which bill is it?'**
  String get bills_suggest_whichBill;

  /// Web en.json "bills.summary.movedToInvestments".
  ///
  /// In en, this message translates to:
  /// **'Moved to investments'**
  String get bills_summary_movedToInvestments;

  /// Web en.json "bills.surprising".
  ///
  /// In en, this message translates to:
  /// **'Not what was budgeted'**
  String get bills_surprising;

  /// Web en.json "bills.tab.add".
  ///
  /// In en, this message translates to:
  /// **'Add'**
  String get bills_tab_add;

  /// Web en.json "bills.tab.addPaycheck".
  ///
  /// In en, this message translates to:
  /// **'Add a paycheck'**
  String get bills_tab_addPaycheck;

  /// Web en.json "bills.tab.billCount".
  ///
  /// In en, this message translates to:
  /// **'{count} bills'**
  String bills_tab_billCount(String count);

  /// Web en.json "bills.tab.billCountOne".
  ///
  /// In en, this message translates to:
  /// **'1 bill'**
  String get bills_tab_billCountOne;

  /// Web en.json "bills.tab.billsPaid".
  ///
  /// In en, this message translates to:
  /// **'{paid} of {count} paid'**
  String bills_tab_billsPaid(String paid, String count);

  /// Web en.json "bills.tab.comingIn".
  ///
  /// In en, this message translates to:
  /// **'Coming in'**
  String get bills_tab_comingIn;

  /// Web en.json "bills.tab.dayLate".
  ///
  /// In en, this message translates to:
  /// **'1 day late'**
  String get bills_tab_dayLate;

  /// Web en.json "bills.tab.daysLate".
  ///
  /// In en, this message translates to:
  /// **'{count} days late'**
  String bills_tab_daysLate(String count);

  /// Web en.json "bills.tab.dueWhen".
  ///
  /// In en, this message translates to:
  /// **'{schedule} · {whenValue}'**
  String bills_tab_dueWhen(String schedule, String whenValue);

  /// Web en.json "bills.tab.empty".
  ///
  /// In en, this message translates to:
  /// **'Nothing planned for {month} yet.'**
  String bills_tab_empty(String month);

  /// Web en.json "bills.tab.expected".
  ///
  /// In en, this message translates to:
  /// **'Expected {whenValue} · {account}'**
  String bills_tab_expected(String whenValue, String account);

  /// Web en.json "bills.tab.expectedNoAccount".
  ///
  /// In en, this message translates to:
  /// **'Expected {whenValue}'**
  String bills_tab_expectedNoAccount(String whenValue);

  /// Web en.json "bills.tab.matched".
  ///
  /// In en, this message translates to:
  /// **'Matched from your bank · {date} · {account}'**
  String bills_tab_matched(String date, String account);

  /// Web en.json "bills.tab.matchedNoAccount".
  ///
  /// In en, this message translates to:
  /// **'Matched from your bank · {date}'**
  String bills_tab_matchedNoAccount(String date);

  /// Web en.json "bills.tab.more".
  ///
  /// In en, this message translates to:
  /// **'More'**
  String get bills_tab_more;

  /// Web en.json "bills.tab.moreFor".
  ///
  /// In en, this message translates to:
  /// **'More for {name}'**
  String bills_tab_moreFor(String name);

  /// Web en.json "bills.tab.noPaycheckHeading".
  ///
  /// In en, this message translates to:
  /// **'No paycheck this month'**
  String get bills_tab_noPaycheckHeading;

  /// Web en.json "bills.tab.noPaychecks".
  ///
  /// In en, this message translates to:
  /// **'No paychecks in {month}.'**
  String bills_tab_noPaychecks(String month);

  /// Web en.json "bills.tab.noSetDate".
  ///
  /// In en, this message translates to:
  /// **'No set date'**
  String get bills_tab_noSetDate;

  /// Web en.json "bills.tab.notCountedUntilPaid".
  ///
  /// In en, this message translates to:
  /// **'Not counted until paid'**
  String get bills_tab_notCountedUntilPaid;

  /// Web en.json "bills.tab.notDueHeading".
  ///
  /// In en, this message translates to:
  /// **'Not due this month'**
  String get bills_tab_notDueHeading;

  /// Web en.json "bills.tab.nothingPaid".
  ///
  /// In en, this message translates to:
  /// **'Nothing paid yet in {month}.'**
  String bills_tab_nothingPaid(String month);

  /// Web en.json "bills.tab.nothingToPay".
  ///
  /// In en, this message translates to:
  /// **'Nothing left to pay in {month}.'**
  String bills_tab_nothingToPay(String month);

  /// Web en.json "bills.tab.overdueAmount".
  ///
  /// In en, this message translates to:
  /// **'{amount} overdue'**
  String bills_tab_overdueAmount(String amount);

  /// Web en.json "bills.tab.paychecksReceived".
  ///
  /// In en, this message translates to:
  /// **'{received} of {count} paychecks received'**
  String bills_tab_paychecksReceived(String received, String count);

  /// Web en.json "bills.tab.paychecksReceivedOne".
  ///
  /// In en, this message translates to:
  /// **'{received} of 1 paycheck received'**
  String bills_tab_paychecksReceivedOne(String received);

  /// Web en.json "bills.tab.paysDebt".
  ///
  /// In en, this message translates to:
  /// **'Pays the {debt}'**
  String bills_tab_paysDebt(String debt);

  /// Web en.json "bills.tab.paysDebtFrom".
  ///
  /// In en, this message translates to:
  /// **'Pays the {debt} · from {account}'**
  String bills_tab_paysDebtFrom(String debt, String account);

  /// Web en.json "bills.tab.planHeading".
  ///
  /// In en, this message translates to:
  /// **'How the month adds up'**
  String get bills_tab_planHeading;

  /// Web en.json "bills.tab.received".
  ///
  /// In en, this message translates to:
  /// **'Received {date}'**
  String bills_tab_received(String date);

  /// Web en.json "bills.tab.recorded".
  ///
  /// In en, this message translates to:
  /// **'You recorded this · {date}'**
  String bills_tab_recorded(String date);

  /// Web en.json "bills.tab.seeAll".
  ///
  /// In en, this message translates to:
  /// **'See all'**
  String get bills_tab_seeAll;

  /// Web en.json "bills.tab.seeAllLabel".
  ///
  /// In en, this message translates to:
  /// **'See all in Needs you'**
  String get bills_tab_seeAllLabel;

  /// Web en.json "bills.tab.showAll".
  ///
  /// In en, this message translates to:
  /// **'Show all {count}'**
  String bills_tab_showAll(String count);

  /// Web en.json "bills.tab.showFewer".
  ///
  /// In en, this message translates to:
  /// **'Show fewer'**
  String get bills_tab_showFewer;

  /// Web en.json "bills.tab.today".
  ///
  /// In en, this message translates to:
  /// **'today'**
  String get bills_tab_today;

  /// Web en.json "bills.tab.tomorrow".
  ///
  /// In en, this message translates to:
  /// **'tomorrow'**
  String get bills_tab_tomorrow;

  /// Web en.json "bills.termBills".
  ///
  /// In en, this message translates to:
  /// **'Bills this month'**
  String get bills_termBills;

  /// Web en.json "bills.termDebtMinimums".
  ///
  /// In en, this message translates to:
  /// **'Debt minimums'**
  String get bills_termDebtMinimums;

  /// Web en.json "bills.termEnvelopes".
  ///
  /// In en, this message translates to:
  /// **'Set aside in envelopes'**
  String get bills_termEnvelopes;

  /// Web en.json "bills.termGoals".
  ///
  /// In en, this message translates to:
  /// **'Goals'**
  String get bills_termGoals;

  /// Web en.json "bills.termIncome".
  ///
  /// In en, this message translates to:
  /// **'Income expected'**
  String get bills_termIncome;

  /// Web en.json "bills.title".
  ///
  /// In en, this message translates to:
  /// **'Bills & income'**
  String get bills_title;

  /// Web en.json "bills.tolerance".
  ///
  /// In en, this message translates to:
  /// **'Give or take'**
  String get bills_tolerance;

  /// Web en.json "bills.toleranceHint".
  ///
  /// In en, this message translates to:
  /// **'How far from expected is normal, in {currency}. Further out is flagged.'**
  String bills_toleranceHint(String currency);

  /// Web en.json "bills.totalLabel".
  ///
  /// In en, this message translates to:
  /// **'Bills this month'**
  String get bills_totalLabel;

  /// Web en.json "bills.truth.AUTO".
  ///
  /// In en, this message translates to:
  /// **'From your history'**
  String get bills_truth_AUTO;

  /// Web en.json "bills.truth.MANUAL_ESTIMATE".
  ///
  /// In en, this message translates to:
  /// **'Your estimate'**
  String get bills_truth_MANUAL_ESTIMATE;

  /// Web en.json "bills.truth.unknown".
  ///
  /// In en, this message translates to:
  /// **'Estimate'**
  String get bills_truth_unknown;

  /// Web en.json "bills.updated".
  ///
  /// In en, this message translates to:
  /// **'Bill saved.'**
  String get bills_updated;

  /// Web en.json "bills.useTransaction".
  ///
  /// In en, this message translates to:
  /// **'Use a transaction already recorded'**
  String get bills_useTransaction;

  /// Web en.json "bills.useTransactionAccount".
  ///
  /// In en, this message translates to:
  /// **'Account'**
  String get bills_useTransactionAccount;

  /// Web en.json "bills.useTransactionAny".
  ///
  /// In en, this message translates to:
  /// **'All accounts'**
  String get bills_useTransactionAny;

  /// Web en.json "bills.useTransactionDone".
  ///
  /// In en, this message translates to:
  /// **'Linked. The bill is marked paid.'**
  String get bills_useTransactionDone;

  /// Web en.json "bills.useTransactionLede".
  ///
  /// In en, this message translates to:
  /// **'Pick the money out that paid {name}. No second payment is recorded.'**
  String bills_useTransactionLede(String name);

  /// Web en.json "bills.useTransactionNone".
  ///
  /// In en, this message translates to:
  /// **'No unlinked spending near the due date. Use Paid from to record one.'**
  String get bills_useTransactionNone;

  /// Web en.json "bills.useTransactionUse".
  ///
  /// In en, this message translates to:
  /// **'Use this one'**
  String get bills_useTransactionUse;

  /// Web en.json "bills.useTransactionUseFor".
  ///
  /// In en, this message translates to:
  /// **'Use {payee} on {date} for {name}'**
  String bills_useTransactionUseFor(String payee, String date, String name);

  /// Web en.json "bills.variesBy".
  ///
  /// In en, this message translates to:
  /// **'Varies by up to'**
  String get bills_variesBy;

  /// Web en.json "budget.bills.all".
  ///
  /// In en, this message translates to:
  /// **'All bills'**
  String get budget_bills_all;

  /// Web en.json "budget.bills.allPaid".
  ///
  /// In en, this message translates to:
  /// **'Every bill this month is paid.'**
  String get budget_bills_allPaid;

  /// Web en.json "budget.bills.due".
  ///
  /// In en, this message translates to:
  /// **'Due {date}'**
  String budget_bills_due(String date);

  /// Web en.json "budget.bills.heading".
  ///
  /// In en, this message translates to:
  /// **'Bills this month'**
  String get budget_bills_heading;

  /// Web en.json "budget.bills.none".
  ///
  /// In en, this message translates to:
  /// **'No bills this month.'**
  String get budget_bills_none;

  /// Web en.json "budget.bills.stillToPay".
  ///
  /// In en, this message translates to:
  /// **'{outstanding} still to pay of {total}'**
  String budget_bills_stillToPay(String outstanding, String total);

  /// Web en.json "budget.card.addHint".
  ///
  /// In en, this message translates to:
  /// **'Groceries, fuel, a night out…'**
  String get budget_card_addHint;

  /// Web en.json "budget.card.entries".
  ///
  /// In en, this message translates to:
  /// **'{count} entries'**
  String budget_card_entries(String count);

  /// Web en.json "budget.card.entryOne".
  ///
  /// In en, this message translates to:
  /// **'1 entry'**
  String get budget_card_entryOne;

  /// Web en.json "budget.card.everyMonth".
  ///
  /// In en, this message translates to:
  /// **'Every month'**
  String get budget_card_everyMonth;

  /// Web en.json "budget.card.name".
  ///
  /// In en, this message translates to:
  /// **'{name}, {left} left, spent {spent} of {amount}'**
  String budget_card_name(String name, String left, String spent, String amount);

  /// Web en.json "budget.card.nameOver".
  ///
  /// In en, this message translates to:
  /// **'{name}, over by {over}, spent {spent} of {amount}'**
  String budget_card_nameOver(String name, String over, String spent, String amount);

  /// Web en.json "budget.card.noAmount".
  ///
  /// In en, this message translates to:
  /// **'No amount set'**
  String get budget_card_noAmount;

  /// Web en.json "budget.card.nothingSpent".
  ///
  /// In en, this message translates to:
  /// **'Nothing spent yet'**
  String get budget_card_nothingSpent;

  /// Web en.json "budget.card.overBy".
  ///
  /// In en, this message translates to:
  /// **'Over by {amount}'**
  String budget_card_overBy(String amount);

  /// Web en.json "budget.card.spentOf".
  ///
  /// In en, this message translates to:
  /// **'Spent {spent} of {amount}'**
  String budget_card_spentOf(String spent, String amount);

  /// Web en.json "budget.cardError".
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t load this'**
  String get budget_cardError;

  /// Web en.json "budget.envelopes.heading".
  ///
  /// In en, this message translates to:
  /// **'Envelopes'**
  String get budget_envelopes_heading;

  /// Web en.json "budget.envelopes.jarNote".
  ///
  /// In en, this message translates to:
  /// **'A jar shows what\'s left: full means untouched, empty means spent.'**
  String get budget_envelopes_jarNote;

  /// Web en.json "budget.envelopes.lede".
  ///
  /// In en, this message translates to:
  /// **'For spending that changes week to week.'**
  String get budget_envelopes_lede;

  /// Web en.json "budget.envelopes.leftOf".
  ///
  /// In en, this message translates to:
  /// **'{left} left of {amount}'**
  String budget_envelopes_leftOf(String left, String amount);

  /// Web en.json "budget.fix.leave".
  ///
  /// In en, this message translates to:
  /// **'Leave it'**
  String get budget_fix_leave;

  /// Web en.json "budget.fix.noMoneyMoves".
  ///
  /// In en, this message translates to:
  /// **'Raising the plan moves no money. Still free stays the same.'**
  String get budget_fix_noMoneyMoves;

  /// Web en.json "budget.fix.over".
  ///
  /// In en, this message translates to:
  /// **'{name} went {amount} over.'**
  String budget_fix_over(String name, String amount);

  /// Web en.json "budget.fix.raise".
  ///
  /// In en, this message translates to:
  /// **'Raise to {amount}'**
  String budget_fix_raise(String amount);

  /// Web en.json "budget.fix.raised".
  ///
  /// In en, this message translates to:
  /// **'{name}\'s plan is now {amount}.'**
  String budget_fix_raised(String name, String amount);

  /// Web en.json "budget.fix.undo".
  ///
  /// In en, this message translates to:
  /// **'Undo'**
  String get budget_fix_undo;

  /// Web en.json "budget.fix.undone".
  ///
  /// In en, this message translates to:
  /// **'{name}\'s plan is back to {amount}.'**
  String budget_fix_undone(String name, String amount);

  /// Web en.json "budget.free.daysToGo".
  ///
  /// In en, this message translates to:
  /// **'{count} days to go.'**
  String budget_free_daysToGo(String count);

  /// Web en.json "budget.free.how".
  ///
  /// In en, this message translates to:
  /// **'How is this worked out?'**
  String get budget_free_how;

  /// Web en.json "budget.free.label".
  ///
  /// In en, this message translates to:
  /// **'Still free this month'**
  String get budget_free_label;

  /// Web en.json "budget.free.lastDay".
  ///
  /// In en, this message translates to:
  /// **'Last day of the month.'**
  String get budget_free_lastDay;

  /// Web en.json "budget.free.legend".
  ///
  /// In en, this message translates to:
  /// **'What the month\'s income is planned for'**
  String get budget_free_legend;

  /// Web en.json "budget.free.ofIncome".
  ///
  /// In en, this message translates to:
  /// **'Of {income} coming in, {committed} is already planned.'**
  String budget_free_ofIncome(String income, String committed);

  /// Web en.json "budget.free.overLabel".
  ///
  /// In en, this message translates to:
  /// **'Over plan this month'**
  String get budget_free_overLabel;

  /// Web en.json "budget.free.segment".
  ///
  /// In en, this message translates to:
  /// **'Still free'**
  String get budget_free_segment;

  /// Web en.json "budget.fresh.body".
  ///
  /// In en, this message translates to:
  /// **'Envelopes hold money for spending that changes week to week.'**
  String get budget_fresh_body;

  /// Web en.json "budget.fresh.had".
  ///
  /// In en, this message translates to:
  /// **'{month} had {count}.'**
  String budget_fresh_had(String month, String count);

  /// Web en.json "budget.fresh.heading".
  ///
  /// In en, this message translates to:
  /// **'{month} is a fresh page'**
  String budget_fresh_heading(String month);

  /// Web en.json "budget.fresh.repeatAll".
  ///
  /// In en, this message translates to:
  /// **'Repeat {month}\'s {count} envelopes'**
  String budget_fresh_repeatAll(String month, String count);

  /// Web en.json "budget.fresh.repeatOne".
  ///
  /// In en, this message translates to:
  /// **'Repeat {month}\'s envelope'**
  String budget_fresh_repeatOne(String month);

  /// Web en.json "budget.fresh.repeated".
  ///
  /// In en, this message translates to:
  /// **'They repeat every month now.'**
  String get budget_fresh_repeated;

  /// Web en.json "budget.fresh.scratch".
  ///
  /// In en, this message translates to:
  /// **'Start from scratch'**
  String get budget_fresh_scratch;

  /// Web en.json "budget.fresh.stoppedAt".
  ///
  /// In en, this message translates to:
  /// **'Stopped at {name}. Repeated so far: {names}.'**
  String budget_fresh_stoppedAt(String name, String names);

  /// Web en.json "budget.fresh.stoppedFirst".
  ///
  /// In en, this message translates to:
  /// **'{name} wasn\'t repeated, so nothing was.'**
  String budget_fresh_stoppedFirst(String name);

  /// Web en.json "budget.lede".
  ///
  /// In en, this message translates to:
  /// **'Your plan for the month, and how it\'s going.'**
  String get budget_lede;

  /// Web en.json "budget.newEnvelope".
  ///
  /// In en, this message translates to:
  /// **'New envelope'**
  String get budget_newEnvelope;

  /// Web en.json "budget.spending.heading".
  ///
  /// In en, this message translates to:
  /// **'Spending by category'**
  String get budget_spending_heading;

  /// Web en.json "budget.title".
  ///
  /// In en, this message translates to:
  /// **'Budget'**
  String get budget_title;

  /// Web en.json "calendar.amounts".
  ///
  /// In en, this message translates to:
  /// **'Amounts'**
  String get calendar_amounts;

  /// Web en.json "calendar.amountsHidden".
  ///
  /// In en, this message translates to:
  /// **'Left out'**
  String get calendar_amountsHidden;

  /// Web en.json "calendar.amountsShown".
  ///
  /// In en, this message translates to:
  /// **'Shown in titles'**
  String get calendar_amountsShown;

  /// Web en.json "calendar.copied".
  ///
  /// In en, this message translates to:
  /// **'Copied.'**
  String get calendar_copied;

  /// Web en.json "calendar.copy".
  ///
  /// In en, this message translates to:
  /// **'Copy link'**
  String get calendar_copy;

  /// Web en.json "calendar.copyManual".
  ///
  /// In en, this message translates to:
  /// **'Selected. Copy it with your keyboard.'**
  String get calendar_copyManual;

  /// Web en.json "calendar.create".
  ///
  /// In en, this message translates to:
  /// **'Make a calendar link'**
  String get calendar_create;

  /// Web en.json "calendar.endsWhen".
  ///
  /// In en, this message translates to:
  /// **'Changing your password or leaving the household turns your link off.'**
  String get calendar_endsWhen;

  /// Web en.json "calendar.heading".
  ///
  /// In en, this message translates to:
  /// **'Calendar link'**
  String get calendar_heading;

  /// Web en.json "calendar.howApple".
  ///
  /// In en, this message translates to:
  /// **'Apple Calendar: File, then New Calendar Subscription. Paste the link.'**
  String get calendar_howApple;

  /// Web en.json "calendar.howGoogle".
  ///
  /// In en, this message translates to:
  /// **'Google Calendar: Other calendars, then +, then From URL. Paste the link.'**
  String get calendar_howGoogle;

  /// Web en.json "calendar.howHeading".
  ///
  /// In en, this message translates to:
  /// **'Add it to your calendar'**
  String get calendar_howHeading;

  /// Web en.json "calendar.howIphone".
  ///
  /// In en, this message translates to:
  /// **'iPhone: Settings, Calendar, Accounts, Add Account, Other, Add Subscribed Calendar.'**
  String get calendar_howIphone;

  /// Web en.json "calendar.howOutlook".
  ///
  /// In en, this message translates to:
  /// **'Outlook: Add calendar, then Subscribe from web. Paste the link.'**
  String get calendar_howOutlook;

  /// Web en.json "calendar.includeAmounts".
  ///
  /// In en, this message translates to:
  /// **'Include amounts in event titles'**
  String get calendar_includeAmounts;

  /// Web en.json "calendar.includeAmountsHint".
  ///
  /// In en, this message translates to:
  /// **'Off, titles say only what is due, like “Rent due”.'**
  String get calendar_includeAmountsHint;

  /// Web en.json "calendar.lastRead".
  ///
  /// In en, this message translates to:
  /// **'Last read by a calendar'**
  String get calendar_lastRead;

  /// Web en.json "calendar.lede".
  ///
  /// In en, this message translates to:
  /// **'See your household’s bills, debt payments and paydays in your calendar app.'**
  String get calendar_lede;

  /// Web en.json "calendar.linkLabel".
  ///
  /// In en, this message translates to:
  /// **'Your calendar link'**
  String get calendar_linkLabel;

  /// Web en.json "calendar.made".
  ///
  /// In en, this message translates to:
  /// **'Here is your link. It’s shown only now, so copy it before you leave.'**
  String get calendar_made;

  /// Web en.json "calendar.madeOn".
  ///
  /// In en, this message translates to:
  /// **'Made'**
  String get calendar_madeOn;

  /// Web en.json "calendar.neverRead".
  ///
  /// In en, this message translates to:
  /// **'Not yet'**
  String get calendar_neverRead;

  /// Web en.json "calendar.none".
  ///
  /// In en, this message translates to:
  /// **'You don’t have a calendar link.'**
  String get calendar_none;

  /// Web en.json "calendar.off".
  ///
  /// In en, this message translates to:
  /// **'Your server’s administrator hasn’t turned calendar links on.'**
  String get calendar_off;

  /// Web en.json "calendar.plainHttp".
  ///
  /// In en, this message translates to:
  /// **'This server isn’t using https, so your calendar app will fetch this link unencrypted.'**
  String get calendar_plainHttp;

  /// Web en.json "calendar.privacyAnyone".
  ///
  /// In en, this message translates to:
  /// **'Anyone who has the link can see what it shows, with no sign-in. Keep it to yourself.'**
  String get calendar_privacyAnyone;

  /// Web en.json "calendar.privacyContents".
  ///
  /// In en, this message translates to:
  /// **'It shows last month to a year ahead. Never accounts, numbers or balances.'**
  String get calendar_privacyContents;

  /// Web en.json "calendar.privacyProvider".
  ///
  /// In en, this message translates to:
  /// **'Google, Apple or Microsoft keep a copy of what it shows if you add it there.'**
  String get calendar_privacyProvider;

  /// Web en.json "calendar.reachable".
  ///
  /// In en, this message translates to:
  /// **'Google and Outlook read it from the internet, so your server must be reachable.'**
  String get calendar_reachable;

  /// Web en.json "calendar.replace".
  ///
  /// In en, this message translates to:
  /// **'Make a new link'**
  String get calendar_replace;

  /// Web en.json "calendar.replaceHeading".
  ///
  /// In en, this message translates to:
  /// **'Make a new link?'**
  String get calendar_replaceHeading;

  /// Web en.json "calendar.replaceMessage".
  ///
  /// In en, this message translates to:
  /// **'Your current link stops working, and calendars using it stop updating.'**
  String get calendar_replaceMessage;

  /// Web en.json "calendar.turnOff".
  ///
  /// In en, this message translates to:
  /// **'Turn off link'**
  String get calendar_turnOff;

  /// Web en.json "calendar.turnOffHeading".
  ///
  /// In en, this message translates to:
  /// **'Turn off your calendar link?'**
  String get calendar_turnOffHeading;

  /// Web en.json "calendar.turnOffMessage".
  ///
  /// In en, this message translates to:
  /// **'Calendars using it stop updating. You can make a new link at any time.'**
  String get calendar_turnOffMessage;

  /// Web en.json "calendar.turnedOffNotice".
  ///
  /// In en, this message translates to:
  /// **'Your calendar link is off.'**
  String get calendar_turnedOffNotice;

  /// Web en.json "card.addToPlan".
  ///
  /// In en, this message translates to:
  /// **'Add to debt plan'**
  String get card_addToPlan;

  /// Web en.json "card.addToPlanBody".
  ///
  /// In en, this message translates to:
  /// **'The plan will count what this card owes, {owed} today, and follow its spending and payments from here.'**
  String card_addToPlanBody(String owed);

  /// Web en.json "card.addToPlanTitle".
  ///
  /// In en, this message translates to:
  /// **'Add {name} to your debt plan'**
  String card_addToPlanTitle(String name);

  /// Web en.json "card.addedToPlan".
  ///
  /// In en, this message translates to:
  /// **'Added to your debt plan.'**
  String get card_addedToPlan;

  /// Web en.json "card.allTransactions".
  ///
  /// In en, this message translates to:
  /// **'See all this card\'s transactions'**
  String get card_allTransactions;

  /// Web en.json "card.aprValue".
  ///
  /// In en, this message translates to:
  /// **'{apr}%'**
  String card_aprValue(String apr);

  /// Web en.json "card.back".
  ///
  /// In en, this message translates to:
  /// **'Back to accounts'**
  String get card_back;

  /// Web en.json "card.billsHeading".
  ///
  /// In en, this message translates to:
  /// **'Bills paid with this card'**
  String get card_billsHeading;

  /// Web en.json "card.billsLink".
  ///
  /// In en, this message translates to:
  /// **'Open Budget'**
  String get card_billsLink;

  /// Web en.json "card.billsTotal".
  ///
  /// In en, this message translates to:
  /// **'{amount} this month. Each one becomes an unpaid purchase here when you mark it paid.'**
  String card_billsTotal(String amount);

  /// Web en.json "card.cashBack.amount".
  ///
  /// In en, this message translates to:
  /// **'Amount'**
  String get card_cashBack_amount;

  /// Web en.json "card.cashBack.changeRate".
  ///
  /// In en, this message translates to:
  /// **'Change reward rate'**
  String get card_cashBack_changeRate;

  /// Web en.json "card.cashBack.chooseAccount".
  ///
  /// In en, this message translates to:
  /// **'Choose an account'**
  String get card_cashBack_chooseAccount;

  /// Web en.json "card.cashBack.creditLine".
  ///
  /// In en, this message translates to:
  /// **'Statement credit'**
  String get card_cashBack_creditLine;

  /// Web en.json "card.cashBack.date".
  ///
  /// In en, this message translates to:
  /// **'Date it arrived'**
  String get card_cashBack_date;

  /// Web en.json "card.cashBack.deposit".
  ///
  /// In en, this message translates to:
  /// **'Deposit into an account'**
  String get card_cashBack_deposit;

  /// Web en.json "card.cashBack.depositAccount".
  ///
  /// In en, this message translates to:
  /// **'Paid into'**
  String get card_cashBack_depositAccount;

  /// Web en.json "card.cashBack.depositLine".
  ///
  /// In en, this message translates to:
  /// **'Deposit into {account}'**
  String card_cashBack_depositLine(String account);

  /// Web en.json "card.cashBack.earnedIn".
  ///
  /// In en, this message translates to:
  /// **'Earned in {year}'**
  String card_cashBack_earnedIn(String year);

  /// Web en.json "card.cashBack.estimate".
  ///
  /// In en, this message translates to:
  /// **'About {amount} this month'**
  String card_cashBack_estimate(String amount);

  /// Web en.json "card.cashBack.estimateFrom".
  ///
  /// In en, this message translates to:
  /// **'An estimate from {purchases} of purchases this month. It moves no money.'**
  String card_cashBack_estimateFrom(String purchases);

  /// Web en.json "card.cashBack.fromBank".
  ///
  /// In en, this message translates to:
  /// **'From the bank'**
  String get card_cashBack_fromBank;

  /// Web en.json "card.cashBack.heading".
  ///
  /// In en, this message translates to:
  /// **'Cash back'**
  String get card_cashBack_heading;

  /// Web en.json "card.cashBack.lede".
  ///
  /// In en, this message translates to:
  /// **'Cash back is money in: a credit on this card, or a deposit into an account.'**
  String get card_cashBack_lede;

  /// Web en.json "card.cashBack.noRate".
  ///
  /// In en, this message translates to:
  /// **'None set'**
  String get card_cashBack_noRate;

  /// Web en.json "card.cashBack.none".
  ///
  /// In en, this message translates to:
  /// **'No cash back recorded yet.'**
  String get card_cashBack_none;

  /// Web en.json "card.cashBack.rate".
  ///
  /// In en, this message translates to:
  /// **'Reward rate'**
  String get card_cashBack_rate;

  /// Web en.json "card.cashBack.rateHint".
  ///
  /// In en, this message translates to:
  /// **'For example 1.5. Used only for an estimate.'**
  String get card_cashBack_rateHint;

  /// Web en.json "card.cashBack.rateInvalid".
  ///
  /// In en, this message translates to:
  /// **'Enter a rate above 0 and up to 100, like 1.5.'**
  String get card_cashBack_rateInvalid;

  /// Web en.json "card.cashBack.rateLabel".
  ///
  /// In en, this message translates to:
  /// **'Cash back rate (%)'**
  String get card_cashBack_rateLabel;

  /// Web en.json "card.cashBack.rateRemove".
  ///
  /// In en, this message translates to:
  /// **'Remove rate'**
  String get card_cashBack_rateRemove;

  /// Web en.json "card.cashBack.rateRemoved".
  ///
  /// In en, this message translates to:
  /// **'Reward rate removed.'**
  String get card_cashBack_rateRemoved;

  /// Web en.json "card.cashBack.rateSave".
  ///
  /// In en, this message translates to:
  /// **'Save rate'**
  String get card_cashBack_rateSave;

  /// Web en.json "card.cashBack.rateSaved".
  ///
  /// In en, this message translates to:
  /// **'Reward rate saved.'**
  String get card_cashBack_rateSaved;

  /// Web en.json "card.cashBack.rateTitle".
  ///
  /// In en, this message translates to:
  /// **'Reward rate for {name}'**
  String card_cashBack_rateTitle(String name);

  /// Web en.json "card.cashBack.rateValue".
  ///
  /// In en, this message translates to:
  /// **'{rate}%'**
  String card_cashBack_rateValue(String rate);

  /// Web en.json "card.cashBack.recent".
  ///
  /// In en, this message translates to:
  /// **'Recent cash back'**
  String get card_cashBack_recent;

  /// Web en.json "card.cashBack.record".
  ///
  /// In en, this message translates to:
  /// **'Record cash back'**
  String get card_cashBack_record;

  /// Web en.json "card.cashBack.recordTitle".
  ///
  /// In en, this message translates to:
  /// **'Record cash back on {name}'**
  String card_cashBack_recordTitle(String name);

  /// Web en.json "card.cashBack.recorded".
  ///
  /// In en, this message translates to:
  /// **'Cash back of {amount} recorded.'**
  String card_cashBack_recorded(String amount);

  /// Web en.json "card.cashBack.save".
  ///
  /// In en, this message translates to:
  /// **'Record cash back'**
  String get card_cashBack_save;

  /// Web en.json "card.cashBack.setRate".
  ///
  /// In en, this message translates to:
  /// **'Set reward rate'**
  String get card_cashBack_setRate;

  /// Web en.json "card.cashBack.statementCredit".
  ///
  /// In en, this message translates to:
  /// **'Statement credit on this card'**
  String get card_cashBack_statementCredit;

  /// Web en.json "card.cashBack.statementCreditHint".
  ///
  /// In en, this message translates to:
  /// **'Lowers what the card owes.'**
  String get card_cashBack_statementCreditHint;

  /// Web en.json "card.cashBack.undo".
  ///
  /// In en, this message translates to:
  /// **'Undo'**
  String get card_cashBack_undo;

  /// Web en.json "card.cashBack.undoBody".
  ///
  /// In en, this message translates to:
  /// **'The {amount} of cash back on {date} is removed from {account}.'**
  String card_cashBack_undoBody(String amount, String date, String account);

  /// Web en.json "card.cashBack.undoBodyBank".
  ///
  /// In en, this message translates to:
  /// **'The {amount} on {date} is no longer cash back. The row in {account} stays.'**
  String card_cashBack_undoBodyBank(String amount, String date, String account);

  /// Web en.json "card.cashBack.undoConfirm".
  ///
  /// In en, this message translates to:
  /// **'Undo cash back'**
  String get card_cashBack_undoConfirm;

  /// Web en.json "card.cashBack.undoTitle".
  ///
  /// In en, this message translates to:
  /// **'Undo this cash back?'**
  String get card_cashBack_undoTitle;

  /// Web en.json "card.cashBack.undone".
  ///
  /// In en, this message translates to:
  /// **'Cash back of {amount} undone.'**
  String card_cashBack_undone(String amount);

  /// Web en.json "card.cashBack.where".
  ///
  /// In en, this message translates to:
  /// **'Where it went'**
  String get card_cashBack_where;

  /// Web en.json "card.chargeAmount".
  ///
  /// In en, this message translates to:
  /// **'Amount'**
  String get card_chargeAmount;

  /// Web en.json "card.chargeAmountHint".
  ///
  /// In en, this message translates to:
  /// **'As your statement shows it. It\'s recorded as spending on the card, under Interest & fees.'**
  String get card_chargeAmountHint;

  /// Web en.json "card.chargeAnnualFee".
  ///
  /// In en, this message translates to:
  /// **'Annual fee'**
  String get card_chargeAnnualFee;

  /// Web en.json "card.chargeDate".
  ///
  /// In en, this message translates to:
  /// **'Date charged'**
  String get card_chargeDate;

  /// Web en.json "card.chargeInterest".
  ///
  /// In en, this message translates to:
  /// **'Interest'**
  String get card_chargeInterest;

  /// Web en.json "card.chargeSave".
  ///
  /// In en, this message translates to:
  /// **'Log it'**
  String get card_chargeSave;

  /// Web en.json "card.chooseAccount".
  ///
  /// In en, this message translates to:
  /// **'Choose an account'**
  String get card_chooseAccount;

  /// Web en.json "card.countsExtra".
  ///
  /// In en, this message translates to:
  /// **'{partValue} counts toward {month}\'s planned extra'**
  String card_countsExtra(String partValue, String month);

  /// Web en.json "card.countsExtraHint".
  ///
  /// In en, this message translates to:
  /// **'A planning figure: no money moves.'**
  String get card_countsExtraHint;

  /// Web en.json "card.dayOfMonth".
  ///
  /// In en, this message translates to:
  /// **'Day {day} of the month'**
  String card_dayOfMonth(String day);

  /// Web en.json "card.due".
  ///
  /// In en, this message translates to:
  /// **'Payment due'**
  String get card_due;

  /// Web en.json "card.feeLogged".
  ///
  /// In en, this message translates to:
  /// **'Annual fee of {amount} logged.'**
  String card_feeLogged(String amount);

  /// Web en.json "card.feeTitle".
  ///
  /// In en, this message translates to:
  /// **'Log the annual fee on {name}'**
  String card_feeTitle(String name);

  /// Web en.json "card.figures".
  ///
  /// In en, this message translates to:
  /// **'What this card owes'**
  String get card_figures;

  /// Web en.json "card.inPlan".
  ///
  /// In en, this message translates to:
  /// **'In your debt plan'**
  String get card_inPlan;

  /// Web en.json "card.interestLogged".
  ///
  /// In en, this message translates to:
  /// **'Interest of {amount} logged.'**
  String card_interestLogged(String amount);

  /// Web en.json "card.interestTitle".
  ///
  /// In en, this message translates to:
  /// **'Log interest on {name}'**
  String card_interestTitle(String name);

  /// Web en.json "card.itemsHeading".
  ///
  /// In en, this message translates to:
  /// **'Unpaid'**
  String get card_itemsHeading;

  /// Web en.json "card.itemsTruncated".
  ///
  /// In en, this message translates to:
  /// **'Showing the oldest 200 of {count}.'**
  String card_itemsTruncated(String count);

  /// Web en.json "card.lede".
  ///
  /// In en, this message translates to:
  /// **'Spending on a card is unpaid until a payment covers it. Pay from an account to record the payment and tick off what it paid.'**
  String get card_lede;

  /// Web en.json "card.logFee".
  ///
  /// In en, this message translates to:
  /// **'Log annual fee'**
  String get card_logFee;

  /// Web en.json "card.logInterest".
  ///
  /// In en, this message translates to:
  /// **'Log interest'**
  String get card_logInterest;

  /// Web en.json "card.lumpSum".
  ///
  /// In en, this message translates to:
  /// **'Part of a lump sum'**
  String get card_lumpSum;

  /// Web en.json "card.minimum".
  ///
  /// In en, this message translates to:
  /// **'Minimum payment'**
  String get card_minimum;

  /// Web en.json "card.minimumPayment".
  ///
  /// In en, this message translates to:
  /// **'Minimum payment'**
  String get card_minimumPayment;

  /// Web en.json "card.minimumPaymentHint".
  ///
  /// In en, this message translates to:
  /// **'The monthly minimum on your statement.'**
  String get card_minimumPaymentHint;

  /// Web en.json "card.nextDue".
  ///
  /// In en, this message translates to:
  /// **'Next due {date}'**
  String card_nextDue(String date);

  /// Web en.json "card.noLimit".
  ///
  /// In en, this message translates to:
  /// **'Add a credit limit with Edit on the accounts page to see how much of it you\'re using.'**
  String get card_noLimit;

  /// Web en.json "card.noPayee".
  ///
  /// In en, this message translates to:
  /// **'No payee'**
  String get card_noPayee;

  /// Web en.json "card.noPayments".
  ///
  /// In en, this message translates to:
  /// **'No payments into this card yet.'**
  String get card_noPayments;

  /// Web en.json "card.nothingUnpaid".
  ///
  /// In en, this message translates to:
  /// **'Nothing unpaid. Spending you record on this card shows here until a payment covers it.'**
  String get card_nothingUnpaid;

  /// Web en.json "card.ofLimit".
  ///
  /// In en, this message translates to:
  /// **'{percent} of your {limit} limit'**
  String card_ofLimit(String percent, String limit);

  /// Web en.json "card.owes".
  ///
  /// In en, this message translates to:
  /// **'Owes'**
  String get card_owes;

  /// Web en.json "card.paid".
  ///
  /// In en, this message translates to:
  /// **'Paid'**
  String get card_paid;

  /// Web en.json "card.paidItems".
  ///
  /// In en, this message translates to:
  /// **'paid {count} items'**
  String card_paidItems(String count);

  /// Web en.json "card.paidLastMonth".
  ///
  /// In en, this message translates to:
  /// **'Paid last month'**
  String get card_paidLastMonth;

  /// Web en.json "card.paidNotice".
  ///
  /// In en, this message translates to:
  /// **'Payment of {amount} recorded.'**
  String card_paidNotice(String amount);

  /// Web en.json "card.paidOneItem".
  ///
  /// In en, this message translates to:
  /// **'paid 1 item'**
  String get card_paidOneItem;

  /// Web en.json "card.paidThisMonth".
  ///
  /// In en, this message translates to:
  /// **'Paid this month'**
  String get card_paidThisMonth;

  /// Web en.json "card.partPaid".
  ///
  /// In en, this message translates to:
  /// **'of {amount}'**
  String card_partPaid(String amount);

  /// Web en.json "card.payAmount".
  ///
  /// In en, this message translates to:
  /// **'Amount'**
  String get card_payAmount;

  /// Web en.json "card.payAmountHint".
  ///
  /// In en, this message translates to:
  /// **'The card owes {owed}. The oldest items the amount covers are ticked for you.'**
  String card_payAmountHint(String owed);

  /// Web en.json "card.payDate".
  ///
  /// In en, this message translates to:
  /// **'Date'**
  String get card_payDate;

  /// Web en.json "card.payFrom".
  ///
  /// In en, this message translates to:
  /// **'Pay from'**
  String get card_payFrom;

  /// Web en.json "card.payFromAction".
  ///
  /// In en, this message translates to:
  /// **'Pay from…'**
  String get card_payFromAction;

  /// Web en.json "card.payFromHint".
  ///
  /// In en, this message translates to:
  /// **'The money leaves this account and arrives on the card, as one transfer.'**
  String get card_payFromHint;

  /// Web en.json "card.payItems".
  ///
  /// In en, this message translates to:
  /// **'What this pays'**
  String get card_payItems;

  /// Web en.json "card.payOverTicked".
  ///
  /// In en, this message translates to:
  /// **'The ticked items come to more than the amount. Raise the amount or untick one.'**
  String get card_payOverTicked;

  /// Web en.json "card.paySave".
  ///
  /// In en, this message translates to:
  /// **'Record payment'**
  String get card_paySave;

  /// Web en.json "card.payTicked".
  ///
  /// In en, this message translates to:
  /// **'Ticked: {ticked}. Anything left over goes to the oldest unticked item.'**
  String card_payTicked(String ticked);

  /// Web en.json "card.payTitle".
  ///
  /// In en, this message translates to:
  /// **'Pay {name}'**
  String card_payTitle(String name);

  /// Web en.json "card.payWholeBalance".
  ///
  /// In en, this message translates to:
  /// **'Pay the whole balance'**
  String get card_payWholeBalance;

  /// Web en.json "card.paymentFrom".
  ///
  /// In en, this message translates to:
  /// **'From {account}'**
  String card_paymentFrom(String account);

  /// Web en.json "card.paymentsHeading".
  ///
  /// In en, this message translates to:
  /// **'Recent payments'**
  String get card_paymentsHeading;

  /// Web en.json "card.rules.empty".
  ///
  /// In en, this message translates to:
  /// **'No import rules yet. One is saved when you choose this card for a payment in an import.'**
  String get card_rules_empty;

  /// Web en.json "card.rules.heading".
  ///
  /// In en, this message translates to:
  /// **'Import rules'**
  String get card_rules_heading;

  /// Web en.json "card.rules.intro".
  ///
  /// In en, this message translates to:
  /// **'When an import sees this text, it suggests this card. You still confirm each one.'**
  String get card_rules_intro;

  /// Web en.json "card.rules.remove".
  ///
  /// In en, this message translates to:
  /// **'Remove'**
  String get card_rules_remove;

  /// Web en.json "card.rules.removed".
  ///
  /// In en, this message translates to:
  /// **'Rule removed.'**
  String get card_rules_removed;

  /// Web en.json "card.rules.saved".
  ///
  /// In en, this message translates to:
  /// **'Saved {date}'**
  String card_rules_saved(String date);

  /// Web en.json "card.statement".
  ///
  /// In en, this message translates to:
  /// **'Statement'**
  String get card_statement;

  /// Web en.json "card.statementOn".
  ///
  /// In en, this message translates to:
  /// **'Statement on day {day}'**
  String card_statementOn(String day);

  /// Web en.json "card.stopCounting".
  ///
  /// In en, this message translates to:
  /// **'Stop counting this'**
  String get card_stopCounting;

  /// Web en.json "card.stopCountingFor".
  ///
  /// In en, this message translates to:
  /// **'Stop counting the {date} payment toward the planned extra'**
  String card_stopCountingFor(String date);

  /// Web en.json "card.stoppedCounting".
  ///
  /// In en, this message translates to:
  /// **'It no longer counts toward the planned extra. Nothing moved.'**
  String get card_stoppedCounting;

  /// Web en.json "card.undo".
  ///
  /// In en, this message translates to:
  /// **'Undo'**
  String get card_undo;

  /// Web en.json "card.undoBody".
  ///
  /// In en, this message translates to:
  /// **'The {amount} payment on {date} is deleted from both accounts, and the items it paid are unpaid again.'**
  String card_undoBody(String amount, String date);

  /// Web en.json "card.undoConfirm".
  ///
  /// In en, this message translates to:
  /// **'Undo payment'**
  String get card_undoConfirm;

  /// Web en.json "card.undoTitle".
  ///
  /// In en, this message translates to:
  /// **'Undo this payment?'**
  String get card_undoTitle;

  /// Web en.json "card.undone".
  ///
  /// In en, this message translates to:
  /// **'The {amount} payment is undone. Its items are unpaid again.'**
  String card_undone(String amount);

  /// Web en.json "card.unpaid".
  ///
  /// In en, this message translates to:
  /// **'Unpaid items'**
  String get card_unpaid;

  /// Web en.json "card.unpaidDays".
  ///
  /// In en, this message translates to:
  /// **'Unpaid {days} days'**
  String card_unpaidDays(String days);

  /// Web en.json "card.unpaidMany".
  ///
  /// In en, this message translates to:
  /// **'{count} items'**
  String card_unpaidMany(String count);

  /// Web en.json "card.unpaidOne".
  ///
  /// In en, this message translates to:
  /// **'1 item'**
  String get card_unpaidOne;

  /// Web en.json "card.unpaidOneDay".
  ///
  /// In en, this message translates to:
  /// **'Unpaid 1 day'**
  String get card_unpaidOneDay;

  /// Web en.json "card.unpaidToday".
  ///
  /// In en, this message translates to:
  /// **'Unpaid since today'**
  String get card_unpaidToday;

  /// Web en.json "cardPay.action".
  ///
  /// In en, this message translates to:
  /// **'Pay a card'**
  String get cardPay_action;

  /// Web en.json "cardPay.addAnother".
  ///
  /// In en, this message translates to:
  /// **'Add another card'**
  String get cardPay_addAnother;

  /// Web en.json "cardPay.amount".
  ///
  /// In en, this message translates to:
  /// **'Amount'**
  String get cardPay_amount;

  /// Web en.json "cardPay.balance".
  ///
  /// In en, this message translates to:
  /// **'Balance'**
  String get cardPay_balance;

  /// Web en.json "cardPay.billPaid".
  ///
  /// In en, this message translates to:
  /// **'{bill} bill marked paid.'**
  String cardPay_billPaid(String bill);

  /// Web en.json "cardPay.card".
  ///
  /// In en, this message translates to:
  /// **'Card'**
  String get cardPay_card;

  /// Web en.json "cardPay.cardN".
  ///
  /// In en, this message translates to:
  /// **'Card {number}'**
  String cardPay_cardN(String number);

  /// Web en.json "cardPay.counted".
  ///
  /// In en, this message translates to:
  /// **'Counted in your debt plan.'**
  String get cardPay_counted;

  /// Web en.json "cardPay.countedExtra".
  ///
  /// In en, this message translates to:
  /// **'{partValue} counts toward {month}\'s planned extra.'**
  String cardPay_countedExtra(String partValue, String month);

  /// Web en.json "cardPay.debtNotUpdated.conflict".
  ///
  /// In en, this message translates to:
  /// **'Your debt plan wasn\'t updated: that debt has as many payments as it can hold.'**
  String get cardPay_debtNotUpdated_conflict;

  /// Web en.json "cardPay.debtNotUpdated.currency-mismatch".
  ///
  /// In en, this message translates to:
  /// **'Your debt plan wasn\'t updated: the debt is in a different currency from the card.'**
  String get cardPay_debtNotUpdated_currency_mismatch;

  /// Web en.json "cardPay.debtNotUpdated.invalid-date".
  ///
  /// In en, this message translates to:
  /// **'Your debt plan wasn\'t updated: that date isn\'t one it can take.'**
  String get cardPay_debtNotUpdated_invalid_date;

  /// Web en.json "cardPay.debtNotUpdated.unknown".
  ///
  /// In en, this message translates to:
  /// **'Your debt plan wasn\'t updated.'**
  String get cardPay_debtNotUpdated_unknown;

  /// Web en.json "cardPay.forCard".
  ///
  /// In en, this message translates to:
  /// **'{card}: {what}'**
  String cardPay_forCard(String card, String what);

  /// Web en.json "cardPay.from".
  ///
  /// In en, this message translates to:
  /// **'Paid from'**
  String get cardPay_from;

  /// Web en.json "cardPay.fromHint".
  ///
  /// In en, this message translates to:
  /// **'The money leaves this account and reaches each card as one transfer. Not spending.'**
  String get cardPay_fromHint;

  /// Web en.json "cardPay.minimum".
  ///
  /// In en, this message translates to:
  /// **'Minimum'**
  String get cardPay_minimum;

  /// Web en.json "cardPay.other".
  ///
  /// In en, this message translates to:
  /// **'Other amount'**
  String get cardPay_other;

  /// Web en.json "cardPay.otherAmount".
  ///
  /// In en, this message translates to:
  /// **'Amount to pay'**
  String get cardPay_otherAmount;

  /// Web en.json "cardPay.owes".
  ///
  /// In en, this message translates to:
  /// **'Owes {owed}'**
  String cardPay_owes(String owed);

  /// Web en.json "cardPay.owesNothing".
  ///
  /// In en, this message translates to:
  /// **'Nothing owed right now.'**
  String get cardPay_owesNothing;

  /// Web en.json "cardPay.paidMany".
  ///
  /// In en, this message translates to:
  /// **'Paid {count} cards, {total} in all.'**
  String cardPay_paidMany(String count, String total);

  /// Web en.json "cardPay.paidOne".
  ///
  /// In en, this message translates to:
  /// **'Paid {card} {amount}.'**
  String cardPay_paidOne(String card, String amount);

  /// Web en.json "cardPay.remove".
  ///
  /// In en, this message translates to:
  /// **'Remove'**
  String get cardPay_remove;

  /// Web en.json "cardPay.save".
  ///
  /// In en, this message translates to:
  /// **'Record payment'**
  String get cardPay_save;

  /// Web en.json "cardPay.title".
  ///
  /// In en, this message translates to:
  /// **'Pay a card'**
  String get cardPay_title;

  /// Web en.json "cardPay.total".
  ///
  /// In en, this message translates to:
  /// **'Total: {total}'**
  String cardPay_total(String total);

  /// Web en.json "cardPay.totalPending".
  ///
  /// In en, this message translates to:
  /// **'Enter an amount for every card to see the total.'**
  String get cardPay_totalPending;

  /// Web en.json "categories.add".
  ///
  /// In en, this message translates to:
  /// **'Add a category'**
  String get categories_add;

  /// Web en.json "categories.addChild".
  ///
  /// In en, this message translates to:
  /// **'Add a sub-category'**
  String get categories_addChild;

  /// Web en.json "categories.addFirst".
  ///
  /// In en, this message translates to:
  /// **'Add your first category'**
  String get categories_addFirst;

  /// Web en.json "categories.addTitle".
  ///
  /// In en, this message translates to:
  /// **'Add a category'**
  String get categories_addTitle;

  /// Web en.json "categories.archive".
  ///
  /// In en, this message translates to:
  /// **'Archive'**
  String get categories_archive;

  /// Web en.json "categories.archiveHeading".
  ///
  /// In en, this message translates to:
  /// **'Archive {name}?'**
  String categories_archiveHeading(String name);

  /// Web en.json "categories.archiveMessage".
  ///
  /// In en, this message translates to:
  /// **'Hidden when recording new transactions; past ones still show it. Restorable.'**
  String get categories_archiveMessage;

  /// Web en.json "categories.archived".
  ///
  /// In en, this message translates to:
  /// **'Category archived.'**
  String get categories_archived;

  /// Web en.json "categories.archivedHeading".
  ///
  /// In en, this message translates to:
  /// **'Archived categories'**
  String get categories_archivedHeading;

  /// Web en.json "categories.archivedNote".
  ///
  /// In en, this message translates to:
  /// **'Hidden when recording; past transactions still show them.'**
  String get categories_archivedNote;

  /// Web en.json "categories.childLabel".
  ///
  /// In en, this message translates to:
  /// **'{parent} → {name}'**
  String categories_childLabel(String parent, String name);

  /// Web en.json "categories.created".
  ///
  /// In en, this message translates to:
  /// **'Category added.'**
  String get categories_created;

  /// Web en.json "categories.delete".
  ///
  /// In en, this message translates to:
  /// **'Delete'**
  String get categories_delete;

  /// Web en.json "categories.deleteHeading".
  ///
  /// In en, this message translates to:
  /// **'Delete {name}?'**
  String categories_deleteHeading(String name);

  /// Web en.json "categories.deleteMessage".
  ///
  /// In en, this message translates to:
  /// **'Your transactions are kept — they\'ll just need a category again. This can\'t be undone.'**
  String get categories_deleteMessage;

  /// Web en.json "categories.deleteMessageWithChildren".
  ///
  /// In en, this message translates to:
  /// **'Its {count} sub-categories go too. Transactions stay but need a category. Can\'t be undone.'**
  String categories_deleteMessageWithChildren(String count);

  /// Web en.json "categories.deleted".
  ///
  /// In en, this message translates to:
  /// **'Category deleted.'**
  String get categories_deleted;

  /// Web en.json "categories.editTitle".
  ///
  /// In en, this message translates to:
  /// **'Edit category'**
  String get categories_editTitle;

  /// Web en.json "categories.emptyBody".
  ///
  /// In en, this message translates to:
  /// **'Categories show where your money goes. Add the ones you want.'**
  String get categories_emptyBody;

  /// Web en.json "categories.emptyReadOnly".
  ///
  /// In en, this message translates to:
  /// **'Ask an owner or member of your household to add some.'**
  String get categories_emptyReadOnly;

  /// Web en.json "categories.hasChildrenHint".
  ///
  /// In en, this message translates to:
  /// **'This category has sub-categories, so it can\'t sit under another one.'**
  String get categories_hasChildrenHint;

  /// Web en.json "categories.heading".
  ///
  /// In en, this message translates to:
  /// **'Your categories'**
  String get categories_heading;

  /// Web en.json "categories.hideArchived".
  ///
  /// In en, this message translates to:
  /// **'Hide {count} archived'**
  String categories_hideArchived(String count);

  /// Web en.json "categories.kind".
  ///
  /// In en, this message translates to:
  /// **'Kind'**
  String get categories_kind;

  /// Web en.json "categories.kind.EXPENSE".
  ///
  /// In en, this message translates to:
  /// **'Spending'**
  String get categories_kind_EXPENSE;

  /// Web en.json "categories.kind.INCOME".
  ///
  /// In en, this message translates to:
  /// **'Income'**
  String get categories_kind_INCOME;

  /// Web en.json "categories.kind.unknown".
  ///
  /// In en, this message translates to:
  /// **'Other'**
  String get categories_kind_unknown;

  /// Web en.json "categories.kindFixedHint".
  ///
  /// In en, this message translates to:
  /// **'A category\'s kind can\'t change; it would reinterpret what\'s filed under it.'**
  String get categories_kindFixedHint;

  /// Web en.json "categories.kindFromParentHint".
  ///
  /// In en, this message translates to:
  /// **'A sub-category uses the same kind as the category it sits under.'**
  String get categories_kindFromParentHint;

  /// Web en.json "categories.lede".
  ///
  /// In en, this message translates to:
  /// **'Group what your money was for. Edit them to fit how you spend.'**
  String get categories_lede;

  /// Web en.json "categories.name".
  ///
  /// In en, this message translates to:
  /// **'Name'**
  String get categories_name;

  /// Web en.json "categories.noParent".
  ///
  /// In en, this message translates to:
  /// **'Nothing — it\'s a top-level category'**
  String get categories_noParent;

  /// Web en.json "categories.parent".
  ///
  /// In en, this message translates to:
  /// **'Sits under'**
  String get categories_parent;

  /// Web en.json "categories.parentHint".
  ///
  /// In en, this message translates to:
  /// **'Categories can be two levels deep, like Bills then Utilities.'**
  String get categories_parentHint;

  /// Web en.json "categories.showArchived".
  ///
  /// In en, this message translates to:
  /// **'Show {count} archived'**
  String categories_showArchived(String count);

  /// Web en.json "categories.title".
  ///
  /// In en, this message translates to:
  /// **'Categories'**
  String get categories_title;

  /// Web en.json "categories.unarchive".
  ///
  /// In en, this message translates to:
  /// **'Restore'**
  String get categories_unarchive;

  /// Web en.json "categories.unarchived".
  ///
  /// In en, this message translates to:
  /// **'Category restored.'**
  String get categories_unarchived;

  /// Web en.json "categories.updated".
  ///
  /// In en, this message translates to:
  /// **'Category saved.'**
  String get categories_updated;

  /// Web en.json "checkIn.account".
  ///
  /// In en, this message translates to:
  /// **'{name} •{lastFour}'**
  String checkIn_account(String name, String lastFour);

  /// Web en.json "checkIn.accountNoDigits".
  ///
  /// In en, this message translates to:
  /// **'{name}'**
  String checkIn_accountNoDigits(String name);

  /// Web en.json "checkIn.answerConflict".
  ///
  /// In en, this message translates to:
  /// **'Someone else answered this first. Their answer is shown below.'**
  String get checkIn_answerConflict;

  /// Web en.json "checkIn.answeredBy".
  ///
  /// In en, this message translates to:
  /// **'Answered by {name}'**
  String checkIn_answeredBy(String name);

  /// Web en.json "checkIn.back".
  ///
  /// In en, this message translates to:
  /// **'Back'**
  String get checkIn_back;

  /// Mobile only (l10n/mobile.en.json "checkIn.backToCurrent").
  ///
  /// In en, this message translates to:
  /// **'Back to this week'**
  String get checkIn_backToCurrent;

  /// Web en.json "checkIn.bills.cardMinimum".
  ///
  /// In en, this message translates to:
  /// **'The minimum is {minimum}.'**
  String checkIn_bills_cardMinimum(String minimum);

  /// Web en.json "checkIn.bills.cardOwes".
  ///
  /// In en, this message translates to:
  /// **'It owes {owed}, due {date}.'**
  String checkIn_bills_cardOwes(String owed, String date);

  /// Web en.json "checkIn.bills.didYouPay".
  ///
  /// In en, this message translates to:
  /// **'Did you pay {name}?'**
  String checkIn_bills_didYouPay(String name);

  /// Web en.json "checkIn.bills.due".
  ///
  /// In en, this message translates to:
  /// **'Due {date}'**
  String checkIn_bills_due(String date);

  /// Web en.json "checkIn.bills.heading".
  ///
  /// In en, this message translates to:
  /// **'Bills this month'**
  String get checkIn_bills_heading;

  /// Web en.json "checkIn.bills.mapHeading".
  ///
  /// In en, this message translates to:
  /// **'One to map'**
  String get checkIn_bills_mapHeading;

  /// Web en.json "checkIn.bills.matchedHeading".
  ///
  /// In en, this message translates to:
  /// **'Matched for you'**
  String get checkIn_bills_matchedHeading;

  /// Web en.json "checkIn.bills.notYet".
  ///
  /// In en, this message translates to:
  /// **'Not yet'**
  String get checkIn_bills_notYet;

  /// Web en.json "checkIn.bills.overdue".
  ///
  /// In en, this message translates to:
  /// **'Overdue'**
  String get checkIn_bills_overdue;

  /// Web en.json "checkIn.bills.paid".
  ///
  /// In en, this message translates to:
  /// **'Paid'**
  String get checkIn_bills_paid;

  /// Web en.json "checkIn.bills.payItNow".
  ///
  /// In en, this message translates to:
  /// **'Pay it now'**
  String get checkIn_bills_payItNow;

  /// Web en.json "checkIn.bills.skipped".
  ///
  /// In en, this message translates to:
  /// **'Skipped'**
  String get checkIn_bills_skipped;

  /// Web en.json "checkIn.bills.stillToPayLine".
  ///
  /// In en, this message translates to:
  /// **'{amount} still to pay this month.'**
  String checkIn_bills_stillToPayLine(String amount);

  /// Web en.json "checkIn.categorize.category".
  ///
  /// In en, this message translates to:
  /// **'Category'**
  String get checkIn_categorize_category;

  /// Web en.json "checkIn.categorize.categoryPath".
  ///
  /// In en, this message translates to:
  /// **'{parent} → {name}'**
  String checkIn_categorize_categoryPath(String parent, String name);

  /// Web en.json "checkIn.categorize.choose".
  ///
  /// In en, this message translates to:
  /// **'Choose a category'**
  String get checkIn_categorize_choose;

  /// Web en.json "checkIn.categorize.heading".
  ///
  /// In en, this message translates to:
  /// **'{count} charges need a category'**
  String checkIn_categorize_heading(String count);

  /// Web en.json "checkIn.categorize.headingOne".
  ///
  /// In en, this message translates to:
  /// **'1 charge needs a category'**
  String get checkIn_categorize_headingOne;

  /// Web en.json "checkIn.categorize.headingPlaced".
  ///
  /// In en, this message translates to:
  /// **'Placed by your rules'**
  String get checkIn_categorize_headingPlaced;

  /// Web en.json "checkIn.categorize.lede".
  ///
  /// In en, this message translates to:
  /// **'Pick one. Nightjar Budget can remember the shop.'**
  String get checkIn_categorize_lede;

  /// Web en.json "checkIn.categorize.more".
  ///
  /// In en, this message translates to:
  /// **'And {count} more in the ledger.'**
  String checkIn_categorize_more(String count);

  /// Web en.json "checkIn.categorize.moreLink".
  ///
  /// In en, this message translates to:
  /// **'See them all'**
  String get checkIn_categorize_moreLink;

  /// Web en.json "checkIn.categorize.other".
  ///
  /// In en, this message translates to:
  /// **'Other…'**
  String get checkIn_categorize_other;

  /// Web en.json "checkIn.categorize.rememberShops".
  ///
  /// In en, this message translates to:
  /// **'Remember these shops next time'**
  String get checkIn_categorize_rememberShops;

  /// Web en.json "checkIn.categorize.rememberShopsHint".
  ///
  /// In en, this message translates to:
  /// **'Only the shops filed in this check-in. Their next rows are filed the same way.'**
  String get checkIn_categorize_rememberShopsHint;

  /// Web en.json "checkIn.categorize.replacesRule".
  ///
  /// In en, this message translates to:
  /// **'Replaces your rule filing it under {category}.'**
  String checkIn_categorize_replacesRule(String category);

  /// Web en.json "checkIn.charge.attach".
  ///
  /// In en, this message translates to:
  /// **'Attach'**
  String get checkIn_charge_attach;

  /// Web en.json "checkIn.charge.attachChosen".
  ///
  /// In en, this message translates to:
  /// **'Attach to this bill'**
  String get checkIn_charge_attachChosen;

  /// Web en.json "checkIn.charge.attachedTo".
  ///
  /// In en, this message translates to:
  /// **'Attached to {bill}, due {date}'**
  String checkIn_charge_attachedTo(String bill, String date);

  /// Web en.json "checkIn.charge.differentBill".
  ///
  /// In en, this message translates to:
  /// **'Different bill'**
  String get checkIn_charge_differentBill;

  /// Web en.json "checkIn.charge.mapIt".
  ///
  /// In en, this message translates to:
  /// **'Yes, add it'**
  String get checkIn_charge_mapIt;

  /// Web en.json "checkIn.charge.matched".
  ///
  /// In en, this message translates to:
  /// **'Matched to {bill} by your mapping.'**
  String checkIn_charge_matched(String bill);

  /// Web en.json "checkIn.charge.notABill".
  ///
  /// In en, this message translates to:
  /// **'Not a bill'**
  String get checkIn_charge_notABill;

  /// Web en.json "checkIn.charge.notABillChosen".
  ///
  /// In en, this message translates to:
  /// **'Not a bill'**
  String get checkIn_charge_notABillChosen;

  /// Web en.json "checkIn.charge.outside".
  ///
  /// In en, this message translates to:
  /// **'Charged {amount}. Your {bill} bill is {expected}. Attach it?'**
  String checkIn_charge_outside(String amount, String bill, String expected);

  /// Web en.json "checkIn.charge.pickBill".
  ///
  /// In en, this message translates to:
  /// **'Choose a bill'**
  String get checkIn_charge_pickBill;

  /// Web en.json "checkIn.charge.recurring".
  ///
  /// In en, this message translates to:
  /// **'A repeating {amount} has hit {account} three months running. Map it to {bill}?'**
  String checkIn_charge_recurring(String amount, String account, String bill);

  /// Web en.json "checkIn.charge.recurringPick".
  ///
  /// In en, this message translates to:
  /// **'A repeating {amount} has hit {account} three months running. Which bill is it?'**
  String checkIn_charge_recurringPick(String amount, String account);

  /// Web en.json "checkIn.charge.remember".
  ///
  /// In en, this message translates to:
  /// **'Remember: this payee\'s charges of this amount, in this account, pay this bill'**
  String get checkIn_charge_remember;

  /// Web en.json "checkIn.charge.whichBill".
  ///
  /// In en, this message translates to:
  /// **'Which bill'**
  String get checkIn_charge_whichBill;

  /// Web en.json "checkIn.charge.whichDate".
  ///
  /// In en, this message translates to:
  /// **'Which due date'**
  String get checkIn_charge_whichDate;

  /// Web en.json "checkIn.choice.debt".
  ///
  /// In en, this message translates to:
  /// **'Pay down {debt}'**
  String checkIn_choice_debt(String debt);

  /// Web en.json "checkIn.choice.debtCarriesInterest".
  ///
  /// In en, this message translates to:
  /// **'{debt}\'s first payment this month: {interest} interest. Later ones come off the balance.'**
  String checkIn_choice_debtCarriesInterest(String debt, String interest);

  /// Web en.json "checkIn.choice.debtMoves".
  ///
  /// In en, this message translates to:
  /// **'Moves {debt} from {from} to {to}.'**
  String checkIn_choice_debtMoves(String debt, String from, String to);

  /// Web en.json "checkIn.choice.debtNeverMoves".
  ///
  /// In en, this message translates to:
  /// **'Records {amount} paid to {debt} today. Pay at your bank; Nightjar Budget moves no money.'**
  String checkIn_choice_debtNeverMoves(String amount, String debt);

  /// Web en.json "checkIn.choice.debtNoDate".
  ///
  /// In en, this message translates to:
  /// **'{debt} has no payoff month to move yet.'**
  String checkIn_choice_debtNoDate(String debt);

  /// Web en.json "checkIn.choice.debtSameMonth".
  ///
  /// In en, this message translates to:
  /// **'Doesn\'t move {debt}\'s payoff month.'**
  String checkIn_choice_debtSameMonth(String debt);

  /// Web en.json "checkIn.choice.debtTakenFrom".
  ///
  /// In en, this message translates to:
  /// **'Records {amount} paid to {debt} today, taken out of {account}.'**
  String checkIn_choice_debtTakenFrom(String amount, String debt, String account);

  /// Web en.json "checkIn.choice.goal".
  ///
  /// In en, this message translates to:
  /// **'Put it towards {goal}'**
  String checkIn_choice_goal(String goal);

  /// Web en.json "checkIn.choice.goalMoves".
  ///
  /// In en, this message translates to:
  /// **'{goal} · {from} → {to} of {target}'**
  String checkIn_choice_goalMoves(String goal, String from, String to, String target);

  /// Mobile only (l10n/mobile.en.json "checkIn.choice.goalMovesPhone").
  ///
  /// In en, this message translates to:
  /// **'{goal} · {from} › {to} of {target}'**
  String checkIn_choice_goalMovesPhone(String goal, String from, String to, String target);

  /// Web en.json "checkIn.choice.goalNeverMoves".
  ///
  /// In en, this message translates to:
  /// **'Records {amount} set aside for {goal} today. Move the money yourself.'**
  String checkIn_choice_goalNeverMoves(String amount, String goal);

  /// Web en.json "checkIn.choice.goalSetAsideFrom".
  ///
  /// In en, this message translates to:
  /// **'Records {amount} set aside for {goal} today, from {account}.'**
  String checkIn_choice_goalSetAsideFrom(String amount, String goal, String account);

  /// Web en.json "checkIn.choice.noMoneyMoves".
  ///
  /// In en, this message translates to:
  /// **'No money moves.'**
  String get checkIn_choice_noMoneyMoves;

  /// Web en.json "checkIn.choice.rollOver".
  ///
  /// In en, this message translates to:
  /// **'Weekly target becomes {amount}.'**
  String checkIn_choice_rollOver(String amount);

  /// Web en.json "checkIn.choice.rollOverLabel".
  ///
  /// In en, this message translates to:
  /// **'Roll it into next week'**
  String get checkIn_choice_rollOverLabel;

  /// Web en.json "checkIn.choiceName.ATTACH".
  ///
  /// In en, this message translates to:
  /// **'Attach'**
  String get checkIn_choiceName_ATTACH;

  /// Web en.json "checkIn.choiceName.CATEGORY".
  ///
  /// In en, this message translates to:
  /// **'A category'**
  String get checkIn_choiceName_CATEGORY;

  /// Web en.json "checkIn.choiceName.DEBT".
  ///
  /// In en, this message translates to:
  /// **'A debt'**
  String get checkIn_choiceName_DEBT;

  /// Web en.json "checkIn.choiceName.GOAL".
  ///
  /// In en, this message translates to:
  /// **'A goal'**
  String get checkIn_choiceName_GOAL;

  /// Web en.json "checkIn.choiceName.LEAVE".
  ///
  /// In en, this message translates to:
  /// **'Left as it is'**
  String get checkIn_choiceName_LEAVE;

  /// Web en.json "checkIn.choiceName.MARK_PAID".
  ///
  /// In en, this message translates to:
  /// **'Mark paid'**
  String get checkIn_choiceName_MARK_PAID;

  /// Web en.json "checkIn.choiceName.NOT_A_BILL".
  ///
  /// In en, this message translates to:
  /// **'Not a bill'**
  String get checkIn_choiceName_NOT_A_BILL;

  /// Web en.json "checkIn.choiceName.PREPAID".
  ///
  /// In en, this message translates to:
  /// **'Prepaid'**
  String get checkIn_choiceName_PREPAID;

  /// Web en.json "checkIn.choiceName.ROLL_OVER".
  ///
  /// In en, this message translates to:
  /// **'Next week'**
  String get checkIn_choiceName_ROLL_OVER;

  /// Web en.json "checkIn.choiceName.SKIP".
  ///
  /// In en, this message translates to:
  /// **'Skip this month'**
  String get checkIn_choiceName_SKIP;

  /// Web en.json "checkIn.clear".
  ///
  /// In en, this message translates to:
  /// **'Clear answer'**
  String get checkIn_clear;

  /// Web en.json "checkIn.completedBy".
  ///
  /// In en, this message translates to:
  /// **'Finished by {name} on {date}'**
  String checkIn_completedBy(String name, String date);

  /// Web en.json "checkIn.completedLede".
  ///
  /// In en, this message translates to:
  /// **'What it recorded. Each record lives where it always does.'**
  String get checkIn_completedLede;

  /// Web en.json "checkIn.discard".
  ///
  /// In en, this message translates to:
  /// **'Discard this draft'**
  String get checkIn_discard;

  /// Web en.json "checkIn.discardMessage".
  ///
  /// In en, this message translates to:
  /// **'Every answer in it is deleted. Nothing else changes.'**
  String get checkIn_discardMessage;

  /// Web en.json "checkIn.discardTitle".
  ///
  /// In en, this message translates to:
  /// **'Discard this check-in?'**
  String get checkIn_discardTitle;

  /// Web en.json "checkIn.discarded".
  ///
  /// In en, this message translates to:
  /// **'The draft was discarded.'**
  String get checkIn_discarded;

  /// Web en.json "checkIn.doneForWeek".
  ///
  /// In en, this message translates to:
  /// **'Done for week {week}.'**
  String checkIn_doneForWeek(String week);

  /// Web en.json "checkIn.draftOpen".
  ///
  /// In en, this message translates to:
  /// **'A check-in for {week} is unfinished. Finish or discard it first.'**
  String checkIn_draftOpen(String week);

  /// Web en.json "checkIn.draftOpenDiscard".
  ///
  /// In en, this message translates to:
  /// **'Discard it'**
  String get checkIn_draftOpenDiscard;

  /// Web en.json "checkIn.draftOpenOpen".
  ///
  /// In en, this message translates to:
  /// **'Open it'**
  String get checkIn_draftOpenOpen;

  /// Web en.json "checkIn.eyebrow".
  ///
  /// In en, this message translates to:
  /// **'Sunday check-in · week {week} · {range}'**
  String checkIn_eyebrow(String week, String range);

  /// Web en.json "checkIn.finish".
  ///
  /// In en, this message translates to:
  /// **'Finish check-in'**
  String get checkIn_finish;

  /// Web en.json "checkIn.finishing".
  ///
  /// In en, this message translates to:
  /// **'Finishing…'**
  String get checkIn_finishing;

  /// Web en.json "checkIn.income.heading".
  ///
  /// In en, this message translates to:
  /// **'Paycheck received'**
  String get checkIn_income_heading;

  /// Web en.json "checkIn.income.headingNotYet".
  ///
  /// In en, this message translates to:
  /// **'Paycheck not marked received yet'**
  String get checkIn_income_headingNotYet;

  /// Web en.json "checkIn.income.hint".
  ///
  /// In en, this message translates to:
  /// **'A deposit of {amount} on {date} in {account} looks like it.'**
  String checkIn_income_hint(String amount, String date, String account);

  /// Web en.json "checkIn.income.landed".
  ///
  /// In en, this message translates to:
  /// **'{name} · {date} · {amount}'**
  String checkIn_income_landed(String name, String date, String amount);

  /// Web en.json "checkIn.income.markReceived".
  ///
  /// In en, this message translates to:
  /// **'Mark received'**
  String get checkIn_income_markReceived;

  /// Web en.json "checkIn.income.markReceivedNote".
  ///
  /// In en, this message translates to:
  /// **'Marking a paycheck received counts it at once, as on Budget. It isn\'t a check-in answer.'**
  String get checkIn_income_markReceivedNote;

  /// Web en.json "checkIn.income.notYet".
  ///
  /// In en, this message translates to:
  /// **'{name} · due {date} · {amount} planned'**
  String checkIn_income_notYet(String name, String date, String amount);

  /// Web en.json "checkIn.leaveIt".
  ///
  /// In en, this message translates to:
  /// **'Leave it'**
  String get checkIn_leaveIt;

  /// Web en.json "checkIn.mapping.exact".
  ///
  /// In en, this message translates to:
  /// **'exact match'**
  String get checkIn_mapping_exact;

  /// Web en.json "checkIn.mapping.label".
  ///
  /// In en, this message translates to:
  /// **'Mapped'**
  String get checkIn_mapping_label;

  /// Web en.json "checkIn.mapping.removed".
  ///
  /// In en, this message translates to:
  /// **'Mapping removed. The next check-in will ask about that charge again.'**
  String get checkIn_mapping_removed;

  /// Web en.json "checkIn.mapping.unmap".
  ///
  /// In en, this message translates to:
  /// **'Unmap'**
  String get checkIn_mapping_unmap;

  /// Web en.json "checkIn.mapping.varies".
  ///
  /// In en, this message translates to:
  /// **'amount varies ±{amount}'**
  String checkIn_mapping_varies(String amount);

  /// Web en.json "checkIn.next.dueNextWeek".
  ///
  /// In en, this message translates to:
  /// **'{count} bills due next week: {bills}.'**
  String checkIn_next_dueNextWeek(String count, String bills);

  /// Web en.json "checkIn.next.dueNextWeekOne".
  ///
  /// In en, this message translates to:
  /// **'1 bill due next week: {bills}.'**
  String checkIn_next_dueNextWeekOne(String bills);

  /// Web en.json "checkIn.next.headingFirst".
  ///
  /// In en, this message translates to:
  /// **'Your first weekly figure'**
  String get checkIn_next_headingFirst;

  /// Web en.json "checkIn.next.headingOnTarget".
  ///
  /// In en, this message translates to:
  /// **'Right on target'**
  String get checkIn_next_headingOnTarget;

  /// Web en.json "checkIn.next.headingOver".
  ///
  /// In en, this message translates to:
  /// **'You went {amount} over'**
  String checkIn_next_headingOver(String amount);

  /// Web en.json "checkIn.next.headingUnder".
  ///
  /// In en, this message translates to:
  /// **'You came in {amount} under'**
  String checkIn_next_headingUnder(String amount);

  /// Web en.json "checkIn.next.negative".
  ///
  /// In en, this message translates to:
  /// **'Below zero: this month\'s plan has already spent more than it has.'**
  String get checkIn_next_negative;

  /// Web en.json "checkIn.next.perDay".
  ///
  /// In en, this message translates to:
  /// **'About {amount} a day'**
  String checkIn_next_perDay(String amount);

  /// Web en.json "checkIn.next.short".
  ///
  /// In en, this message translates to:
  /// **'The month is already short, so next week is the only place for it.'**
  String get checkIn_next_short;

  /// Web en.json "checkIn.next.streak".
  ///
  /// In en, this message translates to:
  /// **'{count} weeks in a row.'**
  String checkIn_next_streak(String count);

  /// Web en.json "checkIn.next.streakMoved".
  ///
  /// In en, this message translates to:
  /// **'{count} weeks under target in a row moved the debt-free date from {from} to {to}.'**
  String checkIn_next_streakMoved(String count, String from, String to);

  /// Web en.json "checkIn.next.where".
  ///
  /// In en, this message translates to:
  /// **'Where should it go?'**
  String get checkIn_next_where;

  /// Web en.json "checkIn.next.youCanSpend".
  ///
  /// In en, this message translates to:
  /// **'Next week you can spend'**
  String get checkIn_next_youCanSpend;

  /// Web en.json "checkIn.nextStep.BILLS".
  ///
  /// In en, this message translates to:
  /// **'Next: bills'**
  String get checkIn_nextStep_BILLS;

  /// Web en.json "checkIn.nextStep.CATEGORIZE".
  ///
  /// In en, this message translates to:
  /// **'Next: categorize'**
  String get checkIn_nextStep_CATEGORIZE;

  /// Web en.json "checkIn.nextStep.NEXT_WEEK".
  ///
  /// In en, this message translates to:
  /// **'Next: next week'**
  String get checkIn_nextStep_NEXT_WEEK;

  /// Web en.json "checkIn.nextStep.WHATS_NEW".
  ///
  /// In en, this message translates to:
  /// **'Next: what\'s new'**
  String get checkIn_nextStep_WHATS_NEW;

  /// Web en.json "checkIn.notStarted".
  ///
  /// In en, this message translates to:
  /// **'Not started yet'**
  String get checkIn_notStarted;

  /// Web en.json "checkIn.notStartedBody".
  ///
  /// In en, this message translates to:
  /// **'How the week looks so far. Start the check-in to answer it.'**
  String get checkIn_notStartedBody;

  /// Web en.json "checkIn.notStartedReadOnly".
  ///
  /// In en, this message translates to:
  /// **'No check-in started yet. Only an owner or member can answer it.'**
  String get checkIn_notStartedReadOnly;

  /// Web en.json "checkIn.note.attach".
  ///
  /// In en, this message translates to:
  /// **'Marks {bill} paid with this charge. No new money is recorded.'**
  String checkIn_note_attach(String bill);

  /// Web en.json "checkIn.note.markPaid".
  ///
  /// In en, this message translates to:
  /// **'You\'ll choose the account it came from.'**
  String get checkIn_note_markPaid;

  /// Web en.json "checkIn.nothingNew".
  ///
  /// In en, this message translates to:
  /// **'Nothing new this week.'**
  String get checkIn_nothingNew;

  /// Web en.json "checkIn.odd.heading".
  ///
  /// In en, this message translates to:
  /// **'Bigger than usual'**
  String get checkIn_odd_heading;

  /// Web en.json "checkIn.odd.noOffer".
  ///
  /// In en, this message translates to:
  /// **'Nightjar Budget can\'t tell which bill this is, so there\'s nothing to record.'**
  String get checkIn_odd_noOffer;

  /// Web en.json "checkIn.odd.prepaid".
  ///
  /// In en, this message translates to:
  /// **'{multiple} times the {bill} bill at once? Treat it as prepaid and skip the next {skips}.'**
  String checkIn_odd_prepaid(String multiple, String bill, String skips);

  /// Web en.json "checkIn.odd.prepaidOne".
  ///
  /// In en, this message translates to:
  /// **'{multiple} times the {bill} bill at once? Treat it as prepaid and skip the next one.'**
  String checkIn_odd_prepaidOne(String multiple, String bill);

  /// Web en.json "checkIn.odd.usually".
  ///
  /// In en, this message translates to:
  /// **'Usually {usual}'**
  String checkIn_odd_usually(String usual);

  /// Web en.json "checkIn.odd.usuallyBill".
  ///
  /// In en, this message translates to:
  /// **'Your {bill} bill is usually {usual}'**
  String checkIn_odd_usuallyBill(String bill, String usual);

  /// Web en.json "checkIn.odd.yesPrepaid".
  ///
  /// In en, this message translates to:
  /// **'Yes, prepaid'**
  String get checkIn_odd_yesPrepaid;

  /// Web en.json "checkIn.otherCurrencies".
  ///
  /// In en, this message translates to:
  /// **'{count} transactions are in other currencies. A check-in covers your base currency only.'**
  String checkIn_otherCurrencies(String count);

  /// Web en.json "checkIn.overdue.heading".
  ///
  /// In en, this message translates to:
  /// **'Not marked paid'**
  String get checkIn_overdue_heading;

  /// Web en.json "checkIn.overdue.markPaid".
  ///
  /// In en, this message translates to:
  /// **'Mark paid'**
  String get checkIn_overdue_markPaid;

  /// Web en.json "checkIn.overdue.paidFrom".
  ///
  /// In en, this message translates to:
  /// **'Paid from {account}.'**
  String checkIn_overdue_paidFrom(String account);

  /// Web en.json "checkIn.overdue.reason".
  ///
  /// In en, this message translates to:
  /// **'{bill} was due {date} ({amount}) and hasn\'t been marked paid.'**
  String checkIn_overdue_reason(String bill, String date, String amount);

  /// Web en.json "checkIn.overdue.skip".
  ///
  /// In en, this message translates to:
  /// **'Skip this month'**
  String get checkIn_overdue_skip;

  /// Web en.json "checkIn.overdue.usesTransaction".
  ///
  /// In en, this message translates to:
  /// **'Uses a transaction already recorded.'**
  String get checkIn_overdue_usesTransaction;

  /// Mobile only (l10n/mobile.en.json "checkIn.phone.listAnd").
  ///
  /// In en, this message translates to:
  /// **'{rest} and {last}'**
  String checkIn_phone_listAnd(String rest, String last);

  /// Mobile only (l10n/mobile.en.json "checkIn.phone.paidFrom").
  ///
  /// In en, this message translates to:
  /// **'Finish records it from {account}.'**
  String checkIn_phone_paidFrom(String account);

  /// Mobile only (l10n/mobile.en.json "checkIn.phone.paidFromHint").
  ///
  /// In en, this message translates to:
  /// **'Finish records the payment from this account.'**
  String get checkIn_phone_paidFromHint;

  /// Mobile only (l10n/mobile.en.json "checkIn.phone.usingTransaction").
  ///
  /// In en, this message translates to:
  /// **'Finish uses the transaction you picked.'**
  String get checkIn_phone_usingTransaction;

  /// Web en.json "checkIn.progress".
  ///
  /// In en, this message translates to:
  /// **'{answered} of {shown} answered'**
  String checkIn_progress(String answered, String shown);

  /// Web en.json "checkIn.prompt.continue".
  ///
  /// In en, this message translates to:
  /// **'Continue'**
  String get checkIn_prompt_continue;

  /// Web en.json "checkIn.prompt.label".
  ///
  /// In en, this message translates to:
  /// **'Weekly check-in'**
  String get checkIn_prompt_label;

  /// Web en.json "checkIn.prompt.open".
  ///
  /// In en, this message translates to:
  /// **'Open'**
  String get checkIn_prompt_open;

  /// Web en.json "checkIn.prompt.quiet".
  ///
  /// In en, this message translates to:
  /// **'A few minutes to see where the week went.'**
  String get checkIn_prompt_quiet;

  /// Web en.json "checkIn.prompt.start".
  ///
  /// In en, this message translates to:
  /// **'Start now'**
  String get checkIn_prompt_start;

  /// Web en.json "checkIn.prompt.waiting".
  ///
  /// In en, this message translates to:
  /// **'{count} charges waiting on a category.'**
  String checkIn_prompt_waiting(String count);

  /// Web en.json "checkIn.prompt.waitingOne".
  ///
  /// In en, this message translates to:
  /// **'1 charge waiting on a category.'**
  String get checkIn_prompt_waitingOne;

  /// Web en.json "checkIn.range".
  ///
  /// In en, this message translates to:
  /// **'{from} – {to}'**
  String checkIn_range(String from, String to);

  /// Web en.json "checkIn.readOnly".
  ///
  /// In en, this message translates to:
  /// **'You can read this check-in. Only an owner or a member can answer it.'**
  String get checkIn_readOnly;

  /// Web en.json "checkIn.recordAgainst".
  ///
  /// In en, this message translates to:
  /// **'Also record this against {debt}'**
  String checkIn_recordAgainst(String debt);

  /// Web en.json "checkIn.rules.archived".
  ///
  /// In en, this message translates to:
  /// **'Archived: suggests nothing until you restore the category.'**
  String get checkIn_rules_archived;

  /// Web en.json "checkIn.rules.files".
  ///
  /// In en, this message translates to:
  /// **'files under {category}'**
  String checkIn_rules_files(String category);

  /// Web en.json "checkIn.rules.hide".
  ///
  /// In en, this message translates to:
  /// **'Hide payee rules'**
  String get checkIn_rules_hide;

  /// Web en.json "checkIn.rules.more".
  ///
  /// In en, this message translates to:
  /// **'{count} more rules are not shown here.'**
  String checkIn_rules_more(String count);

  /// Web en.json "checkIn.rules.payeeBody".
  ///
  /// In en, this message translates to:
  /// **'Turn on \"Remember these shops next time\" to remember it; the next check-in pre-answers it.'**
  String get checkIn_rules_payeeBody;

  /// Web en.json "checkIn.rules.payeeEmpty".
  ///
  /// In en, this message translates to:
  /// **'No payee rules yet.'**
  String get checkIn_rules_payeeEmpty;

  /// Web en.json "checkIn.rules.payeeHeading".
  ///
  /// In en, this message translates to:
  /// **'Payee rules'**
  String get checkIn_rules_payeeHeading;

  /// Web en.json "checkIn.rules.remove".
  ///
  /// In en, this message translates to:
  /// **'Remove'**
  String get checkIn_rules_remove;

  /// Web en.json "checkIn.rules.removed".
  ///
  /// In en, this message translates to:
  /// **'The rule was removed.'**
  String get checkIn_rules_removed;

  /// Web en.json "checkIn.rules.show".
  ///
  /// In en, this message translates to:
  /// **'Show payee rules ({count})'**
  String checkIn_rules_show(String count);

  /// Web en.json "checkIn.savedAsYouGo".
  ///
  /// In en, this message translates to:
  /// **'Saved as you go. Stop any time.'**
  String get checkIn_savedAsYouGo;

  /// Web en.json "checkIn.saving".
  ///
  /// In en, this message translates to:
  /// **'Saving…'**
  String get checkIn_saving;

  /// Web en.json "checkIn.spent".
  ///
  /// In en, this message translates to:
  /// **'You spent {amount} this week.'**
  String checkIn_spent(String amount);

  /// Web en.json "checkIn.spentSoFar".
  ///
  /// In en, this message translates to:
  /// **'You spent {amount} so far this week.'**
  String checkIn_spentSoFar(String amount);

  /// Web en.json "checkIn.stale.already-recorded".
  ///
  /// In en, this message translates to:
  /// **'This was recorded on Budget in the meantime.'**
  String get checkIn_stale_already_recorded;

  /// Web en.json "checkIn.stale.basis-changed".
  ///
  /// In en, this message translates to:
  /// **'The week changed: new rows, a rule, a bill or a goal. Look it over and finish again.'**
  String get checkIn_stale_basis_changed;

  /// Web en.json "checkIn.stale.bill-inactive".
  ///
  /// In en, this message translates to:
  /// **'That bill has been retired.'**
  String get checkIn_stale_bill_inactive;

  /// Web en.json "checkIn.stale.debt-paid-off".
  ///
  /// In en, this message translates to:
  /// **'That debt is paid off.'**
  String get checkIn_stale_debt_paid_off;

  /// Web en.json "checkIn.stale.goal-archived".
  ///
  /// In en, this message translates to:
  /// **'That goal has been archived.'**
  String get checkIn_stale_goal_archived;

  /// Web en.json "checkIn.stale.limit-reached".
  ///
  /// In en, this message translates to:
  /// **'That goal or debt has as many records as it can hold.'**
  String get checkIn_stale_limit_reached;

  /// Web en.json "checkIn.stale.pay-the-card".
  ///
  /// In en, this message translates to:
  /// **'A bill can\'t be paid from the card it pays. Choose another account.'**
  String get checkIn_stale_pay_the_card;

  /// Web en.json "checkIn.stale.subject-changed".
  ///
  /// In en, this message translates to:
  /// **'This changed in the ledger after you answered. Check it again.'**
  String get checkIn_stale_subject_changed;

  /// Web en.json "checkIn.stale.subject-gone".
  ///
  /// In en, this message translates to:
  /// **'This is no longer part of the week.'**
  String get checkIn_stale_subject_gone;

  /// Web en.json "checkIn.stale.surplus-changed".
  ///
  /// In en, this message translates to:
  /// **'This week\'s surplus changed. Choose again.'**
  String get checkIn_stale_surplus_changed;

  /// Web en.json "checkIn.stale.target-archived".
  ///
  /// In en, this message translates to:
  /// **'The category you chose has been archived. Choose another.'**
  String get checkIn_stale_target_archived;

  /// Web en.json "checkIn.stale.transaction-attached-elsewhere".
  ///
  /// In en, this message translates to:
  /// **'This charge is now attached to something else.'**
  String get checkIn_stale_transaction_attached_elsewhere;

  /// Web en.json "checkIn.stale.unknown".
  ///
  /// In en, this message translates to:
  /// **'This needs another look.'**
  String get checkIn_stale_unknown;

  /// Web en.json "checkIn.staleIntro".
  ///
  /// In en, this message translates to:
  /// **'Something changed, so nothing was recorded. Re-check the marked items.'**
  String get checkIn_staleIntro;

  /// Web en.json "checkIn.start".
  ///
  /// In en, this message translates to:
  /// **'Start check-in'**
  String get checkIn_start;

  /// Web en.json "checkIn.startedBy".
  ///
  /// In en, this message translates to:
  /// **'Started by {name}'**
  String checkIn_startedBy(String name);

  /// Web en.json "checkIn.status.allHandled".
  ///
  /// In en, this message translates to:
  /// **'All handled'**
  String get checkIn_status_allHandled;

  /// Web en.json "checkIn.status.bothHandled".
  ///
  /// In en, this message translates to:
  /// **'Both handled'**
  String get checkIn_status_bothHandled;

  /// Web en.json "checkIn.status.nothingToAnswer".
  ///
  /// In en, this message translates to:
  /// **'Nothing to answer'**
  String get checkIn_status_nothingToAnswer;

  /// Web en.json "checkIn.status.waiting".
  ///
  /// In en, this message translates to:
  /// **'{count} waiting on you'**
  String checkIn_status_waiting(String count);

  /// Web en.json "checkIn.status.waitingOne".
  ///
  /// In en, this message translates to:
  /// **'1 waiting on you'**
  String get checkIn_status_waitingOne;

  /// Web en.json "checkIn.step.BILLS".
  ///
  /// In en, this message translates to:
  /// **'Bills'**
  String get checkIn_step_BILLS;

  /// Web en.json "checkIn.step.CATEGORIZE".
  ///
  /// In en, this message translates to:
  /// **'Categorize'**
  String get checkIn_step_CATEGORIZE;

  /// Web en.json "checkIn.step.NEXT_WEEK".
  ///
  /// In en, this message translates to:
  /// **'Next week'**
  String get checkIn_step_NEXT_WEEK;

  /// Web en.json "checkIn.step.WHATS_NEW".
  ///
  /// In en, this message translates to:
  /// **'What\'s new'**
  String get checkIn_step_WHATS_NEW;

  /// Web en.json "checkIn.stepDone".
  ///
  /// In en, this message translates to:
  /// **'done'**
  String get checkIn_stepDone;

  /// Web en.json "checkIn.stepper".
  ///
  /// In en, this message translates to:
  /// **'Step {current} of {total} · {name} · {done} done'**
  String checkIn_stepper(String current, String total, String name, String done);

  /// Web en.json "checkIn.stepsLabel".
  ///
  /// In en, this message translates to:
  /// **'Steps'**
  String get checkIn_stepsLabel;

  /// Web en.json "checkIn.summary.attached".
  ///
  /// In en, this message translates to:
  /// **'Marked {bill} paid with its charge.'**
  String checkIn_summary_attached(String bill);

  /// Web en.json "checkIn.summary.attachedRemembered".
  ///
  /// In en, this message translates to:
  /// **'Marked {bill} paid and remembered the mapping.'**
  String checkIn_summary_attachedRemembered(String bill);

  /// Web en.json "checkIn.summary.byRule".
  ///
  /// In en, this message translates to:
  /// **'{count} of them by your rules.'**
  String checkIn_summary_byRule(String count);

  /// Web en.json "checkIn.summary.debt".
  ///
  /// In en, this message translates to:
  /// **'Recorded a {amount} payment to {debt}.'**
  String checkIn_summary_debt(String amount, String debt);

  /// Web en.json "checkIn.summary.filed".
  ///
  /// In en, this message translates to:
  /// **'Filed {count} charges.'**
  String checkIn_summary_filed(String count);

  /// Web en.json "checkIn.summary.filedOne".
  ///
  /// In en, this message translates to:
  /// **'Filed 1 charge.'**
  String get checkIn_summary_filedOne;

  /// Web en.json "checkIn.summary.goal".
  ///
  /// In en, this message translates to:
  /// **'Recorded {amount} to {goal}.'**
  String checkIn_summary_goal(String amount, String goal);

  /// Web en.json "checkIn.summary.markedPaid".
  ///
  /// In en, this message translates to:
  /// **'Marked {bill} paid.'**
  String checkIn_summary_markedPaid(String bill);

  /// Web en.json "checkIn.summary.nextWeek".
  ///
  /// In en, this message translates to:
  /// **'Next week: {amount}.'**
  String checkIn_summary_nextWeek(String amount);

  /// Web en.json "checkIn.summary.prepaid".
  ///
  /// In en, this message translates to:
  /// **'Marked {bill} prepaid.'**
  String checkIn_summary_prepaid(String bill);

  /// Web en.json "checkIn.summary.remembered".
  ///
  /// In en, this message translates to:
  /// **'Remembered {count} payees.'**
  String checkIn_summary_remembered(String count);

  /// Web en.json "checkIn.summary.rememberedOne".
  ///
  /// In en, this message translates to:
  /// **'Remembered 1 payee.'**
  String get checkIn_summary_rememberedOne;

  /// Web en.json "checkIn.summary.rolledOver".
  ///
  /// In en, this message translates to:
  /// **'Rolled {amount} into next week.'**
  String checkIn_summary_rolledOver(String amount);

  /// Web en.json "checkIn.summary.skipped".
  ///
  /// In en, this message translates to:
  /// **'Skipped {bill} this month.'**
  String checkIn_summary_skipped(String bill);

  /// Web en.json "checkIn.surplus.from".
  ///
  /// In en, this message translates to:
  /// **'From'**
  String get checkIn_surplus_from;

  /// Web en.json "checkIn.surplus.fromNone".
  ///
  /// In en, this message translates to:
  /// **'Choose an account'**
  String get checkIn_surplus_fromNone;

  /// Web en.json "checkIn.surplus.onTarget".
  ///
  /// In en, this message translates to:
  /// **'Right on your weekly figure.'**
  String get checkIn_surplus_onTarget;

  /// Web en.json "checkIn.surplus.over".
  ///
  /// In en, this message translates to:
  /// **'{amount} over your weekly figure.'**
  String checkIn_surplus_over(String amount);

  /// Web en.json "checkIn.surplus.under".
  ///
  /// In en, this message translates to:
  /// **'{amount} under your weekly figure.'**
  String checkIn_surplus_under(String amount);

  /// Web en.json "checkIn.title".
  ///
  /// In en, this message translates to:
  /// **'Four small steps, then you\'re done'**
  String get checkIn_title;

  /// Web en.json "checkIn.whatsNew.forYourInfo".
  ///
  /// In en, this message translates to:
  /// **'For your information'**
  String get checkIn_whatsNew_forYourInfo;

  /// Web en.json "checkIn.whatsNew.heading".
  ///
  /// In en, this message translates to:
  /// **'{count} things to look at'**
  String checkIn_whatsNew_heading(String count);

  /// Web en.json "checkIn.whatsNew.headingOne".
  ///
  /// In en, this message translates to:
  /// **'One thing to look at'**
  String get checkIn_whatsNew_headingOne;

  /// Web en.json "checkIn.whatsNew.headingQuiet".
  ///
  /// In en, this message translates to:
  /// **'Nothing odd this week'**
  String get checkIn_whatsNew_headingQuiet;

  /// Web en.json "checkIn.whatsNew.justSoYouKnow".
  ///
  /// In en, this message translates to:
  /// **'Just so you know. Nothing to answer.'**
  String get checkIn_whatsNew_justSoYouKnow;

  /// Web en.json "checkIn.whatsNew.needsYou".
  ///
  /// In en, this message translates to:
  /// **'Needs you'**
  String get checkIn_whatsNew_needsYou;

  /// Web en.json "checkIn.whatsNew.quiet".
  ///
  /// In en, this message translates to:
  /// **'Quiet week otherwise. Nothing else looks out of the ordinary.'**
  String get checkIn_whatsNew_quiet;

  /// Web en.json "checkIn.youSaid".
  ///
  /// In en, this message translates to:
  /// **'You said: {choice}'**
  String checkIn_youSaid(String choice);

  /// Web en.json "checkIn.yourRule".
  ///
  /// In en, this message translates to:
  /// **'Your rule'**
  String get checkIn_yourRule;

  /// Web en.json "common.cancel".
  ///
  /// In en, this message translates to:
  /// **'Cancel'**
  String get common_cancel;

  /// Web en.json "common.close".
  ///
  /// In en, this message translates to:
  /// **'Close'**
  String get common_close;

  /// Web en.json "common.delete".
  ///
  /// In en, this message translates to:
  /// **'Delete'**
  String get common_delete;

  /// Web en.json "common.dismiss".
  ///
  /// In en, this message translates to:
  /// **'Dismiss'**
  String get common_dismiss;

  /// Web en.json "common.done".
  ///
  /// In en, this message translates to:
  /// **'Done'**
  String get common_done;

  /// Web en.json "common.edit".
  ///
  /// In en, this message translates to:
  /// **'Edit'**
  String get common_edit;

  /// Web en.json "common.followDefault".
  ///
  /// In en, this message translates to:
  /// **'Follow the default'**
  String get common_followDefault;

  /// Web en.json "common.helpToggle".
  ///
  /// In en, this message translates to:
  /// **'How is this worked out?'**
  String get common_helpToggle;

  /// Web en.json "common.loading".
  ///
  /// In en, this message translates to:
  /// **'Loading…'**
  String get common_loading;

  /// Web en.json "common.next".
  ///
  /// In en, this message translates to:
  /// **'Next'**
  String get common_next;

  /// Web en.json "common.nextMonth".
  ///
  /// In en, this message translates to:
  /// **'Next month'**
  String get common_nextMonth;

  /// Web en.json "common.previous".
  ///
  /// In en, this message translates to:
  /// **'Previous'**
  String get common_previous;

  /// Web en.json "common.previousMonth".
  ///
  /// In en, this message translates to:
  /// **'Previous month'**
  String get common_previousMonth;

  /// Web en.json "common.retry".
  ///
  /// In en, this message translates to:
  /// **'Try again'**
  String get common_retry;

  /// Web en.json "common.save".
  ///
  /// In en, this message translates to:
  /// **'Save'**
  String get common_save;

  /// Web en.json "common.saving".
  ///
  /// In en, this message translates to:
  /// **'Saving…'**
  String get common_saving;

  /// Mobile only (l10n/mobile.en.json "connect.address").
  ///
  /// In en, this message translates to:
  /// **'Server address'**
  String get connect_address;

  /// Mobile only (l10n/mobile.en.json "connect.addressHint").
  ///
  /// In en, this message translates to:
  /// **'It starts with https:// — ask whoever set the server up if you are not sure.'**
  String get connect_addressHint;

  /// Mobile only (l10n/mobile.en.json "connect.changeServer").
  ///
  /// In en, this message translates to:
  /// **'Use a different server'**
  String get connect_changeServer;

  /// Mobile only (l10n/mobile.en.json "connect.checking").
  ///
  /// In en, this message translates to:
  /// **'Checking the server…'**
  String get connect_checking;

  /// Mobile only (l10n/mobile.en.json "connect.connectedLede").
  ///
  /// In en, this message translates to:
  /// **'This is a Nightjar Budget server. What would you like to do?'**
  String get connect_connectedLede;

  /// Mobile only (l10n/mobile.en.json "connect.connectedTo").
  ///
  /// In en, this message translates to:
  /// **'Connected to {host}'**
  String connect_connectedTo(String host);

  /// Mobile only (l10n/mobile.en.json "connect.continue").
  ///
  /// In en, this message translates to:
  /// **'Connect'**
  String get connect_continue;

  /// Mobile only (l10n/mobile.en.json "connect.error.busy").
  ///
  /// In en, this message translates to:
  /// **'The server is busy. Try again in a minute.'**
  String get connect_error_busy;

  /// Mobile only (l10n/mobile.en.json "connect.error.certificateUntrusted").
  ///
  /// In en, this message translates to:
  /// **'The server\'s certificate isn\'t trusted. Install its authority on this phone and retry.'**
  String get connect_error_certificateUntrusted;

  /// Mobile only (l10n/mobile.en.json "connect.error.certificateWrongName").
  ///
  /// In en, this message translates to:
  /// **'The certificate is for a different name. Use that name, or fix the certificate.'**
  String get connect_error_certificateWrongName;

  /// Mobile only (l10n/mobile.en.json "connect.error.hostNotFound").
  ///
  /// In en, this message translates to:
  /// **'No server answers to that name. Check the spelling and this phone\'s network.'**
  String get connect_error_hostNotFound;

  /// Mobile only (l10n/mobile.en.json "connect.error.notBudgetOwl").
  ///
  /// In en, this message translates to:
  /// **'Something answered at that address, but it isn\'t a Nightjar Budget server.'**
  String get connect_error_notBudgetOwl;

  /// Mobile only (l10n/mobile.en.json "connect.error.phoneNotCleared").
  ///
  /// In en, this message translates to:
  /// **'This phone couldn\'t clear the previous server\'s data, so nothing connected. Try again.'**
  String get connect_error_phoneNotCleared;

  /// Mobile only (l10n/mobile.en.json "connect.error.transport").
  ///
  /// In en, this message translates to:
  /// **'The connection to the server failed part-way. Try again.'**
  String get connect_error_transport;

  /// Mobile only (l10n/mobile.en.json "connect.error.unreachable").
  ///
  /// In en, this message translates to:
  /// **'The server didn\'t answer. It may be off, or unreachable from this phone\'s network.'**
  String get connect_error_unreachable;

  /// Mobile only (l10n/mobile.en.json "connect.error.versionMismatch").
  ///
  /// In en, this message translates to:
  /// **'Server API is version {server}; this app needs {app}. Update the older one.'**
  String connect_error_versionMismatch(String server, String app);

  /// Mobile only (l10n/mobile.en.json "connect.join").
  ///
  /// In en, this message translates to:
  /// **'I have an invitation link'**
  String get connect_join;

  /// Mobile only (l10n/mobile.en.json "connect.lede").
  ///
  /// In en, this message translates to:
  /// **'Nightjar Budget runs on your household\'s server. Enter the address you use in a browser.'**
  String get connect_lede;

  /// Mobile only (l10n/mobile.en.json "connect.problem.cleartext").
  ///
  /// In en, this message translates to:
  /// **'That address starts with http://. Nightjar Budget only connects over HTTPS.'**
  String get connect_problem_cleartext;

  /// Mobile only (l10n/mobile.en.json "connect.problem.cleartextHelp").
  ///
  /// In en, this message translates to:
  /// **'The user guide\'s page “Give your server an HTTPS address” shows three ways to do it.'**
  String get connect_problem_cleartextHelp;

  /// Mobile only (l10n/mobile.en.json "connect.problem.credentials").
  ///
  /// In en, this message translates to:
  /// **'Take the user name and password out of the address. You sign in on the next screen.'**
  String get connect_problem_credentials;

  /// Mobile only (l10n/mobile.en.json "connect.problem.empty").
  ///
  /// In en, this message translates to:
  /// **'Enter your server\'s address.'**
  String get connect_problem_empty;

  /// Mobile only (l10n/mobile.en.json "connect.problem.invalid").
  ///
  /// In en, this message translates to:
  /// **'That doesn\'t look like a server address.'**
  String get connect_problem_invalid;

  /// Mobile only (l10n/mobile.en.json "connect.problem.path").
  ///
  /// In en, this message translates to:
  /// **'Enter just the server\'s address, with nothing after its name — no /api and no other path.'**
  String get connect_problem_path;

  /// Mobile only (l10n/mobile.en.json "connect.problem.query").
  ///
  /// In en, this message translates to:
  /// **'Enter just the server\'s address, without a ? or # part.'**
  String get connect_problem_query;

  /// Mobile only (l10n/mobile.en.json "connect.setUp").
  ///
  /// In en, this message translates to:
  /// **'Set up a new server'**
  String get connect_setUp;

  /// Mobile only (l10n/mobile.en.json "connect.setUpHint").
  ///
  /// In en, this message translates to:
  /// **'Nobody has an account on this server yet. The first account you create becomes its owner.'**
  String get connect_setUpHint;

  /// Mobile only (l10n/mobile.en.json "connect.signIn").
  ///
  /// In en, this message translates to:
  /// **'Sign in with my account'**
  String get connect_signIn;

  /// Mobile only (l10n/mobile.en.json "connect.title").
  ///
  /// In en, this message translates to:
  /// **'Connect to your server'**
  String get connect_title;

  /// Web en.json "creditUsage.available".
  ///
  /// In en, this message translates to:
  /// **'{amount} available'**
  String creditUsage_available(String amount);

  /// Web en.json "creditUsage.debtLimitHint".
  ///
  /// In en, this message translates to:
  /// **'Optional. With a limit, the plan shows how much of it you\'re using.'**
  String get creditUsage_debtLimitHint;

  /// Web en.json "creditUsage.high".
  ///
  /// In en, this message translates to:
  /// **'Over {percent} used. This is close to the limit.'**
  String creditUsage_high(String percent);

  /// Web en.json "creditUsage.highPercent".
  ///
  /// In en, this message translates to:
  /// **'Strong warning above (%)'**
  String get creditUsage_highPercent;

  /// Web en.json "creditUsage.levels".
  ///
  /// In en, this message translates to:
  /// **'Usage notes'**
  String get creditUsage_levels;

  /// Web en.json "creditUsage.levelsHint".
  ///
  /// In en, this message translates to:
  /// **'Whole numbers from 1 to 100, each higher than the one before.'**
  String get creditUsage_levelsHint;

  /// Web en.json "creditUsage.levelsLede".
  ///
  /// In en, this message translates to:
  /// **'These apply to every card and line of credit in the household.'**
  String get creditUsage_levelsLede;

  /// Web en.json "creditUsage.levelsOffSummary".
  ///
  /// In en, this message translates to:
  /// **'Usage notes are off.'**
  String get creditUsage_levelsOffSummary;

  /// Web en.json "creditUsage.levelsOn".
  ///
  /// In en, this message translates to:
  /// **'Show a note as a card fills up'**
  String get creditUsage_levelsOn;

  /// Web en.json "creditUsage.levelsSaved".
  ///
  /// In en, this message translates to:
  /// **'Usage notes saved.'**
  String get creditUsage_levelsSaved;

  /// Web en.json "creditUsage.levelsSummary".
  ///
  /// In en, this message translates to:
  /// **'Notes above {note}, {warning} and {high} of a limit.'**
  String creditUsage_levelsSummary(String note, String warning, String high);

  /// Web en.json "creditUsage.levelsTitle".
  ///
  /// In en, this message translates to:
  /// **'When to note card usage'**
  String get creditUsage_levelsTitle;

  /// Web en.json "creditUsage.limitOnCard".
  ///
  /// In en, this message translates to:
  /// **'The limit is the card\'s. Change it on the accounts page.'**
  String get creditUsage_limitOnCard;

  /// Web en.json "creditUsage.meterLabel".
  ///
  /// In en, this message translates to:
  /// **'Credit used'**
  String get creditUsage_meterLabel;

  /// Web en.json "creditUsage.meterLabelNamed".
  ///
  /// In en, this message translates to:
  /// **'{name}: credit used'**
  String creditUsage_meterLabelNamed(String name);

  /// Web en.json "creditUsage.meterText".
  ///
  /// In en, this message translates to:
  /// **'{percent} of the limit used'**
  String creditUsage_meterText(String percent);

  /// Web en.json "creditUsage.note".
  ///
  /// In en, this message translates to:
  /// **'Over {percent} used. Keeping it lower can help your credit score.'**
  String creditUsage_note(String percent);

  /// Web en.json "creditUsage.notePercent".
  ///
  /// In en, this message translates to:
  /// **'Gentle note above (%)'**
  String get creditUsage_notePercent;

  /// Web en.json "creditUsage.overBy".
  ///
  /// In en, this message translates to:
  /// **'Over the limit by {amount}'**
  String creditUsage_overBy(String amount);

  /// Web en.json "creditUsage.overLimit".
  ///
  /// In en, this message translates to:
  /// **'Over the limit. New spending may be declined.'**
  String get creditUsage_overLimit;

  /// Web en.json "creditUsage.total".
  ///
  /// In en, this message translates to:
  /// **'Cards with a limit: {percent} used of {limit}, {available} available'**
  String creditUsage_total(String percent, String limit, String available);

  /// Web en.json "creditUsage.used".
  ///
  /// In en, this message translates to:
  /// **'{percent} used'**
  String creditUsage_used(String percent);

  /// Web en.json "creditUsage.warning".
  ///
  /// In en, this message translates to:
  /// **'Over {percent} used. Paying some of it off soon would help.'**
  String creditUsage_warning(String percent);

  /// Web en.json "creditUsage.warningPercent".
  ///
  /// In en, this message translates to:
  /// **'Warning above (%)'**
  String get creditUsage_warningPercent;

  /// Web en.json "debt.add".
  ///
  /// In en, this message translates to:
  /// **'Add a debt'**
  String get debt_add;

  /// Web en.json "debt.addTitle".
  ///
  /// In en, this message translates to:
  /// **'Add a debt'**
  String get debt_addTitle;

  /// Web en.json "debt.archive.confirmBody".
  ///
  /// In en, this message translates to:
  /// **'It leaves the plan and net worth. Its history is kept, and you can put it back.'**
  String get debt_archive_confirmBody;

  /// Web en.json "debt.archive.confirmTitle".
  ///
  /// In en, this message translates to:
  /// **'Remove {name} from the plan?'**
  String debt_archive_confirmTitle(String name);

  /// Web en.json "debt.archive.heading".
  ///
  /// In en, this message translates to:
  /// **'Archived'**
  String get debt_archive_heading;

  /// Web en.json "debt.archive.here".
  ///
  /// In en, this message translates to:
  /// **'Out of the plan and net worth. Its history is kept.'**
  String get debt_archive_here;

  /// Web en.json "debt.archive.hide".
  ///
  /// In en, this message translates to:
  /// **'Hide archived'**
  String get debt_archive_hide;

  /// Web en.json "debt.archive.note".
  ///
  /// In en, this message translates to:
  /// **'Out of the plan and net worth. Put one back to count it again.'**
  String get debt_archive_note;

  /// Web en.json "debt.archive.putBack".
  ///
  /// In en, this message translates to:
  /// **'Put back'**
  String get debt_archive_putBack;

  /// Web en.json "debt.archive.putBackDone".
  ///
  /// In en, this message translates to:
  /// **'Back in the plan.'**
  String get debt_archive_putBackDone;

  /// Web en.json "debt.archive.remove".
  ///
  /// In en, this message translates to:
  /// **'Remove from plan'**
  String get debt_archive_remove;

  /// Web en.json "debt.archive.removed".
  ///
  /// In en, this message translates to:
  /// **'Removed from the plan. Its history is kept.'**
  String get debt_archive_removed;

  /// Web en.json "debt.archive.show".
  ///
  /// In en, this message translates to:
  /// **'Show {count} archived'**
  String debt_archive_show(String count);

  /// Web en.json "debt.arrangeHint".
  ///
  /// In en, this message translates to:
  /// **'Move a debt up or down to set the order. Dates update each time.'**
  String get debt_arrangeHint;

  /// Web en.json "debt.balance.confirmedLine".
  ///
  /// In en, this message translates to:
  /// **'{source}. You last confirmed {amount} on {date}.'**
  String debt_balance_confirmedLine(String source, String amount, String date);

  /// Web en.json "debt.balance.estimated".
  ///
  /// In en, this message translates to:
  /// **'An estimate — {months} months assumed since you last confirmed it'**
  String debt_balance_estimated(String months);

  /// Web en.json "debt.balance.estimatedLabel".
  ///
  /// In en, this message translates to:
  /// **'estimated — not confirmed'**
  String get debt_balance_estimatedLabel;

  /// Web en.json "debt.balance.estimatedLine".
  ///
  /// In en, this message translates to:
  /// **'Estimate: {months} months on from the {amount} confirmed {date}.'**
  String debt_balance_estimatedLine(String months, String amount, String date);

  /// Web en.json "debt.balance.help".
  ///
  /// In en, this message translates to:
  /// **'An estimate rolls the balance you last confirmed forward, assuming the minimum was paid and the interest in between was added. After a year without a confirmation, the confirmed figure is shown instead of a year of guesses. A statement figure puts it right.'**
  String get debt_balance_help;

  /// Web en.json "debt.balance.owedNow".
  ///
  /// In en, this message translates to:
  /// **'owed now'**
  String get debt_balance_owedNow;

  /// Web en.json "debt.balance.stale".
  ///
  /// In en, this message translates to:
  /// **'Estimated for over a year. Check a statement — last confirmed {date}.'**
  String debt_balance_stale(String date);

  /// Web en.json "debt.balance.staleLabel".
  ///
  /// In en, this message translates to:
  /// **'last confirmed over a year ago'**
  String get debt_balance_staleLabel;

  /// Web en.json "debt.balance.staleLine".
  ///
  /// In en, this message translates to:
  /// **'Estimated too long: showing the {amount} confirmed on {date}.'**
  String debt_balance_staleLine(String amount, String date);

  /// Web en.json "debt.balanceConfirmed".
  ///
  /// In en, this message translates to:
  /// **'Balance confirmed. Any difference is recorded as a correction.'**
  String get debt_balanceConfirmed;

  /// Web en.json "debt.balanceSource.CONFIRMED".
  ///
  /// In en, this message translates to:
  /// **'Confirmed {date}'**
  String debt_balanceSource_CONFIRMED(String date);

  /// Web en.json "debt.balanceSource.ESTIMATED".
  ///
  /// In en, this message translates to:
  /// **'An estimate, from {date}'**
  String debt_balanceSource_ESTIMATED(String date);

  /// Web en.json "debt.balanceSource.LINKED_STATEMENT".
  ///
  /// In en, this message translates to:
  /// **'Updated from your bank on {date}'**
  String debt_balanceSource_LINKED_STATEMENT(String date);

  /// Web en.json "debt.balanceSource.unknown".
  ///
  /// In en, this message translates to:
  /// **'Balance as at {date}'**
  String debt_balanceSource_unknown(String date);

  /// Web en.json "debt.balances.PAST_STATEMENT".
  ///
  /// In en, this message translates to:
  /// **'Old statement'**
  String get debt_balances_PAST_STATEMENT;

  /// Web en.json "debt.balances.add".
  ///
  /// In en, this message translates to:
  /// **'Add an old statement'**
  String get debt_balances_add;

  /// Web en.json "debt.balances.added".
  ///
  /// In en, this message translates to:
  /// **'Old statement added. Your history now reaches back to {date}.'**
  String debt_balances_added(String date);

  /// Web en.json "debt.balances.balance".
  ///
  /// In en, this message translates to:
  /// **'Balance'**
  String get debt_balances_balance;

  /// Web en.json "debt.balances.caption".
  ///
  /// In en, this message translates to:
  /// **'Every balance kept for {name}, newest first.'**
  String debt_balances_caption(String name);

  /// Web en.json "debt.balances.date".
  ///
  /// In en, this message translates to:
  /// **'Date'**
  String get debt_balances_date;

  /// Web en.json "debt.balances.empty".
  ///
  /// In en, this message translates to:
  /// **'No balances are kept for this debt yet.'**
  String get debt_balances_empty;

  /// Web en.json "debt.balances.heading".
  ///
  /// In en, this message translates to:
  /// **'Kept balances'**
  String get debt_balances_heading;

  /// Web en.json "debt.balances.kind".
  ///
  /// In en, this message translates to:
  /// **'Kind'**
  String get debt_balances_kind;

  /// Web en.json "debt.balances.lede".
  ///
  /// In en, this message translates to:
  /// **'The balances this debt\'s history is built from. An old statement extends it back.'**
  String get debt_balances_lede;

  /// Web en.json "debt.balances.loadFailed".
  ///
  /// In en, this message translates to:
  /// **'The kept balances could not be loaded.'**
  String get debt_balances_loadFailed;

  /// Web en.json "debt.balances.more".
  ///
  /// In en, this message translates to:
  /// **'Showing the newest {count}. The rest are a page away.'**
  String debt_balances_more(String count);

  /// Web en.json "debt.balances.other".
  ///
  /// In en, this message translates to:
  /// **'Confirmed balance'**
  String get debt_balances_other;

  /// Web en.json "debt.balances.remove".
  ///
  /// In en, this message translates to:
  /// **'Remove'**
  String get debt_balances_remove;

  /// Web en.json "debt.balances.removeBody".
  ///
  /// In en, this message translates to:
  /// **'The balance of {amount} on {date} leaves this history. Today\'s balance is unchanged.'**
  String debt_balances_removeBody(String amount, String date);

  /// Web en.json "debt.balances.removeLabel".
  ///
  /// In en, this message translates to:
  /// **'Remove the old statement from {date}'**
  String debt_balances_removeLabel(String date);

  /// Web en.json "debt.balances.removeLabelOther".
  ///
  /// In en, this message translates to:
  /// **'Remove the balance from {date}'**
  String debt_balances_removeLabelOther(String date);

  /// Web en.json "debt.balances.removeTitle".
  ///
  /// In en, this message translates to:
  /// **'Remove this old statement?'**
  String get debt_balances_removeTitle;

  /// Web en.json "debt.balances.removeTitleOther".
  ///
  /// In en, this message translates to:
  /// **'Remove this balance?'**
  String get debt_balances_removeTitleOther;

  /// Web en.json "debt.balances.removed".
  ///
  /// In en, this message translates to:
  /// **'Old statement removed.'**
  String get debt_balances_removed;

  /// Web en.json "debt.balances.removedOther".
  ///
  /// In en, this message translates to:
  /// **'Balance removed. Your history no longer reads it.'**
  String get debt_balances_removedOther;

  /// Web en.json "debt.bothDates".
  ///
  /// In en, this message translates to:
  /// **'Gone by {own} on its own payment · {plan} in your plan'**
  String debt_bothDates(String own, String plan);

  /// Web en.json "debt.bothDatesRollOver".
  ///
  /// In en, this message translates to:
  /// **'Gone by {own} on its own payment · {plan} in your plan (roll-over from {from})'**
  String debt_bothDatesRollOver(String own, String plan, String from);

  /// Web en.json "debt.byHand".
  ///
  /// In en, this message translates to:
  /// **'Kept by you, not your bank. Log each payment, or mark its bill paid.'**
  String get debt_byHand;

  /// Web en.json "debt.byHand.estimate".
  ///
  /// In en, this message translates to:
  /// **'An estimate, kept by you. Confirm it from a statement to keep it current.'**
  String get debt_byHand_estimate;

  /// Web en.json "debt.card.debtFree".
  ///
  /// In en, this message translates to:
  /// **'Debt-free {month}'**
  String debt_card_debtFree(String month);

  /// Web en.json "debt.card.firstWin".
  ///
  /// In en, this message translates to:
  /// **'First one gone {month}'**
  String debt_card_firstWin(String month);

  /// Web en.json "debt.card.noDate".
  ///
  /// In en, this message translates to:
  /// **'No debt-free date, because {reason}'**
  String debt_card_noDate(String reason);

  /// Web en.json "debt.card.noInterest".
  ///
  /// In en, this message translates to:
  /// **'No interest total, because this order has no end date yet.'**
  String get debt_card_noInterest;

  /// Web en.json "debt.card.totalInterest".
  ///
  /// In en, this message translates to:
  /// **'{amount} of interest along the way'**
  String debt_card_totalInterest(String amount);

  /// Web en.json "debt.changeExtraAmount".
  ///
  /// In en, this message translates to:
  /// **'Change the extra'**
  String get debt_changeExtraAmount;

  /// Web en.json "debt.chart.assumes".
  ///
  /// In en, this message translates to:
  /// **'Every line assumes {amount} a month.'**
  String debt_chart_assumes(String amount);

  /// Web en.json "debt.chart.assumesWithExtra".
  ///
  /// In en, this message translates to:
  /// **'With your extra: {amount} a month to debt ({minimums} minimums + {extra} extra).'**
  String debt_chart_assumesWithExtra(String amount, String minimums, String extra);

  /// Web en.json "debt.chart.atMinimum".
  ///
  /// In en, this message translates to:
  /// **'At the minimum — the comparison'**
  String get debt_chart_atMinimum;

  /// Web en.json "debt.chart.atMinimumNote".
  ///
  /// In en, this message translates to:
  /// **'Assumes your minimum never changes.'**
  String get debt_chart_atMinimumNote;

  /// Web en.json "debt.chart.buying".
  ///
  /// In en, this message translates to:
  /// **'{extra} extra buys {months} months: gone by {soon} instead of {lateValue}.'**
  String debt_chart_buying(String extra, String months, String soon, String lateValue);

  /// Web en.json "debt.chart.clearsMarker".
  ///
  /// In en, this message translates to:
  /// **'Gone by {month}'**
  String debt_chart_clearsMarker(String month);

  /// Web en.json "debt.chart.colMonth".
  ///
  /// In en, this message translates to:
  /// **'Month'**
  String get debt_chart_colMonth;

  /// Web en.json "debt.chart.detailAssumes".
  ///
  /// In en, this message translates to:
  /// **'The first line assumes {amount} a month.'**
  String debt_chart_detailAssumes(String amount);

  /// Web en.json "debt.chart.help".
  ///
  /// In en, this message translates to:
  /// **'The comparison line assumes the minimum never changes. A card\'s real minimum falls as the balance falls, which stretches it out further, so the comparison is kinder to the minimum than reality is.'**
  String get debt_chart_help;

  /// Web en.json "debt.chart.hideTable".
  ///
  /// In en, this message translates to:
  /// **'Hide the table'**
  String get debt_chart_hideTable;

  /// Web en.json "debt.chart.inYourPlan".
  ///
  /// In en, this message translates to:
  /// **'In your plan, with planned extras'**
  String get debt_chart_inYourPlan;

  /// Web en.json "debt.chart.inYourPlanNote".
  ///
  /// In en, this message translates to:
  /// **'Gone by uses your regular {amount} a month. In your plan adds your planned extras.'**
  String debt_chart_inYourPlanNote(String amount);

  /// Web en.json "debt.chart.legend.minimums".
  ///
  /// In en, this message translates to:
  /// **'Minimums only'**
  String get debt_chart_legend_minimums;

  /// Web en.json "debt.chart.legend.plan".
  ///
  /// In en, this message translates to:
  /// **'Your plan'**
  String get debt_chart_legend_plan;

  /// Web en.json "debt.chart.marker".
  ///
  /// In en, this message translates to:
  /// **'Debt-free {month}'**
  String debt_chart_marker(String month);

  /// Web en.json "debt.chart.noLine".
  ///
  /// In en, this message translates to:
  /// **'There is no line to draw, because {reason}.'**
  String debt_chart_noLine(String reason);

  /// Web en.json "debt.chart.pace".
  ///
  /// In en, this message translates to:
  /// **'What you are paying'**
  String get debt_chart_pace;

  /// Web en.json "debt.chart.payoffMarker".
  ///
  /// In en, this message translates to:
  /// **'{name} · {month}'**
  String debt_chart_payoffMarker(String name, String month);

  /// Web en.json "debt.chart.payoffMarkers".
  ///
  /// In en, this message translates to:
  /// **'When each debt clears'**
  String get debt_chart_payoffMarkers;

  /// Web en.json "debt.chart.said".
  ///
  /// In en, this message translates to:
  /// **'{name}: {from} in {fromMonth}, down to {to} in {toMonth}.'**
  String debt_chart_said(String name, String from, String fromMonth, String to, String toMonth);

  /// Web en.json "debt.chart.saidNothing".
  ///
  /// In en, this message translates to:
  /// **'{name}: no line, because {reason}.'**
  String debt_chart_saidNothing(String name, String reason);

  /// Web en.json "debt.chart.showTable".
  ///
  /// In en, this message translates to:
  /// **'Show as a table'**
  String get debt_chart_showTable;

  /// Web en.json "debt.chart.snowballSame".
  ///
  /// In en, this message translates to:
  /// **'Smallest first gives the same date.'**
  String get debt_chart_snowballSame;

  /// Web en.json "debt.chart.stride".
  ///
  /// In en, this message translates to:
  /// **'Each point stands for {months} months.'**
  String debt_chart_stride(String months);

  /// Web en.json "debt.chart.tableCaption".
  ///
  /// In en, this message translates to:
  /// **'What is still owed at the start of each month'**
  String get debt_chart_tableCaption;

  /// Web en.json "debt.chartHeading".
  ///
  /// In en, this message translates to:
  /// **'Balance to zero'**
  String get debt_chartHeading;

  /// Web en.json "debt.chip.bank".
  ///
  /// In en, this message translates to:
  /// **'Bank'**
  String get debt_chip_bank;

  /// Web en.json "debt.chip.byHand".
  ///
  /// In en, this message translates to:
  /// **'By hand · {date}'**
  String debt_chip_byHand(String date);

  /// Web en.json "debt.chip.estimate".
  ///
  /// In en, this message translates to:
  /// **'Estimate'**
  String get debt_chip_estimate;

  /// Web en.json "debt.clears.atPayment".
  ///
  /// In en, this message translates to:
  /// **'{month} at {amount} a month'**
  String debt_clears_atPayment(String month, String amount);

  /// Web en.json "debt.clears.basisMinimums".
  ///
  /// In en, this message translates to:
  /// **'on minimums'**
  String get debt_clears_basisMinimums;

  /// Web en.json "debt.clears.basisPayment".
  ///
  /// In en, this message translates to:
  /// **'at {amount} a month'**
  String debt_clears_basisPayment(String amount);

  /// Web en.json "debt.clears.never".
  ///
  /// In en, this message translates to:
  /// **'Does not clear — the payment is under the interest'**
  String get debt_clears_never;

  /// Web en.json "debt.clears.on".
  ///
  /// In en, this message translates to:
  /// **'Gone {month}'**
  String debt_clears_on(String month);

  /// Web en.json "debt.clears.onMinimums".
  ///
  /// In en, this message translates to:
  /// **'{month} on minimums'**
  String debt_clears_onMinimums(String month);

  /// Web en.json "debt.clears.unknown".
  ///
  /// In en, this message translates to:
  /// **'No date yet'**
  String get debt_clears_unknown;

  /// Web en.json "debt.col.rung".
  ///
  /// In en, this message translates to:
  /// **'Rung'**
  String get debt_col_rung;

  /// Web en.json "debt.compareHeading".
  ///
  /// In en, this message translates to:
  /// **'Highest rate first or smallest first'**
  String get debt_compareHeading;

  /// Web en.json "debt.comparison.both".
  ///
  /// In en, this message translates to:
  /// **'{cheaper} costs less interest. {sooner} clears the first debt {months} months sooner.'**
  String debt_comparison_both(String cheaper, String sooner, String months);

  /// Web en.json "debt.comparison.cheaperOnly".
  ///
  /// In en, this message translates to:
  /// **'{cheaper} costs less interest; both clear the first debt the same month.'**
  String debt_comparison_cheaperOnly(String cheaper);

  /// Web en.json "debt.comparison.same".
  ///
  /// In en, this message translates to:
  /// **'Both orders cost the same and finish together. Pick whichever you\'ll stick to.'**
  String get debt_comparison_same;

  /// Web en.json "debt.created".
  ///
  /// In en, this message translates to:
  /// **'Debt added.'**
  String get debt_created;

  /// Web en.json "debt.creditLimit".
  ///
  /// In en, this message translates to:
  /// **'Credit limit'**
  String get debt_creditLimit;

  /// Web en.json "debt.detail.back".
  ///
  /// In en, this message translates to:
  /// **'Back to the debt plan'**
  String get debt_detail_back;

  /// Web en.json "debt.detail.balanceHeading".
  ///
  /// In en, this message translates to:
  /// **'Balance now'**
  String get debt_detail_balanceHeading;

  /// Web en.json "debt.detail.confirmBalance".
  ///
  /// In en, this message translates to:
  /// **'Confirm the balance'**
  String get debt_detail_confirmBalance;

  /// Web en.json "debt.detail.equity".
  ///
  /// In en, this message translates to:
  /// **'{name} equity {equity} · value {value}, owed {owed}, updated {month}'**
  String debt_detail_equity(String name, String equity, String value, String owed, String month);

  /// Web en.json "debt.detail.equityLive".
  ///
  /// In en, this message translates to:
  /// **'{name} equity {equity} · value {value} at today\'s spot price, owed {owed}'**
  String debt_detail_equityLive(String name, String equity, String value, String owed);

  /// Web en.json "debt.detail.fromCard".
  ///
  /// In en, this message translates to:
  /// **'This card\'s balance comes from its transactions, so it\'s paid from the card\'s page.'**
  String get debt_detail_fromCard;

  /// Web en.json "debt.detail.logPayment".
  ///
  /// In en, this message translates to:
  /// **'Log a payment'**
  String get debt_detail_logPayment;

  /// Web en.json "debt.detail.next".
  ///
  /// In en, this message translates to:
  /// **'Next: {name}'**
  String debt_detail_next(String name);

  /// Web en.json "debt.detail.openCard".
  ///
  /// In en, this message translates to:
  /// **'Open the card'**
  String get debt_detail_openCard;

  /// Web en.json "debt.detail.overTime".
  ///
  /// In en, this message translates to:
  /// **'Balance over time'**
  String get debt_detail_overTime;

  /// Web en.json "debt.detail.previous".
  ///
  /// In en, this message translates to:
  /// **'Previous: {name}'**
  String debt_detail_previous(String name);

  /// Web en.json "debt.detail.summary".
  ///
  /// In en, this message translates to:
  /// **'{amount} owed · Gone by {month}'**
  String debt_detail_summary(String amount, String month);

  /// Web en.json "debt.detail.summaryNever".
  ///
  /// In en, this message translates to:
  /// **'{amount} owed · {reason}'**
  String debt_detail_summaryNever(String amount, String reason);

  /// Web en.json "debt.detail.summaryOwed".
  ///
  /// In en, this message translates to:
  /// **'{amount} owed'**
  String debt_detail_summaryOwed(String amount);

  /// Web en.json "debt.detail.switcher".
  ///
  /// In en, this message translates to:
  /// **'Your debts'**
  String get debt_detail_switcher;

  /// Web en.json "debt.detail.tabs.label".
  ///
  /// In en, this message translates to:
  /// **'Sections of this debt'**
  String get debt_detail_tabs_label;

  /// Web en.json "debt.detail.tabs.overview".
  ///
  /// In en, this message translates to:
  /// **'Overview'**
  String get debt_detail_tabs_overview;

  /// Web en.json "debt.detail.tabs.payments".
  ///
  /// In en, this message translates to:
  /// **'Payments'**
  String get debt_detail_tabs_payments;

  /// Web en.json "debt.detail.tabs.schedule".
  ///
  /// In en, this message translates to:
  /// **'Schedule'**
  String get debt_detail_tabs_schedule;

  /// Web en.json "debt.detail.tabs.terms".
  ///
  /// In en, this message translates to:
  /// **'Terms'**
  String get debt_detail_tabs_terms;

  /// Web en.json "debt.editTerms".
  ///
  /// In en, this message translates to:
  /// **'Edit terms'**
  String get debt_editTerms;

  /// Web en.json "debt.editTitle".
  ///
  /// In en, this message translates to:
  /// **'Edit terms'**
  String get debt_editTitle;

  /// Web en.json "debt.empty.body".
  ///
  /// In en, this message translates to:
  /// **'A debt is a balance you\'re paying down. Add one to rank it and see when each is gone.'**
  String get debt_empty_body;

  /// Web en.json "debt.empty.counted".
  ///
  /// In en, this message translates to:
  /// **'If a minimum is already a bill, pick the bill so it\'s counted once.'**
  String get debt_empty_counted;

  /// Web en.json "debt.empty.heading".
  ///
  /// In en, this message translates to:
  /// **'No debts. Nothing to plan.'**
  String get debt_empty_heading;

  /// Web en.json "debt.emptyReadOnly".
  ///
  /// In en, this message translates to:
  /// **'You can see the plan, and only an owner or a member can add a debt.'**
  String get debt_emptyReadOnly;

  /// Web en.json "debt.estimate.assumed".
  ///
  /// In en, this message translates to:
  /// **'Estimate: {months} months of {minimum} payments assumed since you last confirmed.'**
  String debt_estimate_assumed(String months, String minimum);

  /// Web en.json "debt.estimate.balance".
  ///
  /// In en, this message translates to:
  /// **'What the statement says'**
  String get debt_estimate_balance;

  /// Web en.json "debt.estimate.balanceDate".
  ///
  /// In en, this message translates to:
  /// **'The date it was true'**
  String get debt_estimate_balanceDate;

  /// Web en.json "debt.estimate.balanceHint".
  ///
  /// In en, this message translates to:
  /// **'Digits and a dot, like 8900.00.'**
  String get debt_estimate_balanceHint;

  /// Web en.json "debt.estimate.confirmAmount".
  ///
  /// In en, this message translates to:
  /// **'Confirm {amount}'**
  String debt_estimate_confirmAmount(String amount);

  /// Web en.json "debt.estimate.correct".
  ///
  /// In en, this message translates to:
  /// **'Correct it'**
  String get debt_estimate_correct;

  /// Web en.json "debt.estimate.correctionNote".
  ///
  /// In en, this message translates to:
  /// **'A different figure is recorded as a correction; nothing recorded changes.'**
  String get debt_estimate_correctionNote;

  /// Web en.json "debt.estimate.figureEstimate".
  ///
  /// In en, this message translates to:
  /// **'estimated balance now'**
  String get debt_estimate_figureEstimate;

  /// Web en.json "debt.estimate.figureStale".
  ///
  /// In en, this message translates to:
  /// **'the last figure you confirmed'**
  String get debt_estimate_figureStale;

  /// Web en.json "debt.estimate.help".
  ///
  /// In en, this message translates to:
  /// **'The balance is rolled forward from the last figure you confirmed, assuming each minimum was paid and the interest added. If your figure disagrees, the difference is recorded as a correction in the history. Nothing already recorded is quietly changed. After a year unconfirmed, the last confirmed figure is shown instead.'**
  String get debt_estimate_help;

  /// Web en.json "debt.estimate.lastConfirmed".
  ///
  /// In en, this message translates to:
  /// **'Last confirmed: {amount} on {date}.'**
  String debt_estimate_lastConfirmed(String amount, String date);

  /// Web en.json "debt.estimate.logInstead".
  ///
  /// In en, this message translates to:
  /// **'Log a payment instead'**
  String get debt_estimate_logInstead;

  /// Web en.json "debt.estimate.save".
  ///
  /// In en, this message translates to:
  /// **'Save the balance'**
  String get debt_estimate_save;

  /// Web en.json "debt.estimate.staleBody".
  ///
  /// In en, this message translates to:
  /// **'{months} months unconfirmed, so this shows the {amount} you last gave.'**
  String debt_estimate_staleBody(String months, String amount);

  /// Web en.json "debt.estimate.staleTitle".
  ///
  /// In en, this message translates to:
  /// **'Time for a statement'**
  String get debt_estimate_staleTitle;

  /// Web en.json "debt.estimate.stopEstimating".
  ///
  /// In en, this message translates to:
  /// **'Stop estimating; use the last confirmed figure'**
  String get debt_estimate_stopEstimating;

  /// Web en.json "debt.estimate.title".
  ///
  /// In en, this message translates to:
  /// **'Is this still right?'**
  String get debt_estimate_title;

  /// Web en.json "debt.extraAmount".
  ///
  /// In en, this message translates to:
  /// **'Extra towards debt each month'**
  String get debt_extraAmount;

  /// Web en.json "debt.extraAmountHint".
  ///
  /// In en, this message translates to:
  /// **'On top of your minimums. Minimums are always paid.'**
  String get debt_extraAmountHint;

  /// Web en.json "debt.extraAmountSaved".
  ///
  /// In en, this message translates to:
  /// **'Extra saved.'**
  String get debt_extraAmountSaved;

  /// Web en.json "debt.extraSaves.months".
  ///
  /// In en, this message translates to:
  /// **'{months} months sooner and {interest} less interest than with no extra.'**
  String debt_extraSaves_months(String months, String interest);

  /// Web en.json "debt.extraSaves.oneMonth".
  ///
  /// In en, this message translates to:
  /// **'A month sooner and {interest} less interest than with no extra.'**
  String debt_extraSaves_oneMonth(String interest);

  /// Web en.json "debt.extraSaves.sameMonth".
  ///
  /// In en, this message translates to:
  /// **'{interest} less interest than with no extra; debt-free the same month.'**
  String debt_extraSaves_sameMonth(String interest);

  /// Web en.json "debt.extras.change".
  ///
  /// In en, this message translates to:
  /// **'Change'**
  String get debt_extras_change;

  /// Web en.json "debt.extras.changeNamed".
  ///
  /// In en, this message translates to:
  /// **'Change the planned extra for {month}'**
  String debt_extras_changeNamed(String month);

  /// Web en.json "debt.extras.heading".
  ///
  /// In en, this message translates to:
  /// **'Planned extras'**
  String get debt_extras_heading;

  /// Web en.json "debt.extras.monthly".
  ///
  /// In en, this message translates to:
  /// **'{amount} every month'**
  String debt_extras_monthly(String amount);

  /// Web en.json "debt.extras.monthlyNote".
  ///
  /// In en, this message translates to:
  /// **'Goes to the debt at the top of the order.'**
  String get debt_extras_monthlyNote;

  /// Web en.json "debt.extras.noMonthly".
  ///
  /// In en, this message translates to:
  /// **'No extra every month yet'**
  String get debt_extras_noMonthly;

  /// Web en.json "debt.extras.note".
  ///
  /// In en, this message translates to:
  /// **'When a {amount} payment reaches {name}, Nightjar Budget asks if it\'s this one.'**
  String debt_extras_note(String amount, String name);

  /// Web en.json "debt.extras.paid".
  ///
  /// In en, this message translates to:
  /// **'Planned for {month} · paid'**
  String debt_extras_paid(String month);

  /// Web en.json "debt.extras.paidIt".
  ///
  /// In en, this message translates to:
  /// **'I\'ve paid it'**
  String get debt_extras_paidIt;

  /// Web en.json "debt.extras.paidItNamed".
  ///
  /// In en, this message translates to:
  /// **'I\'ve paid it: {amount} to {name}'**
  String debt_extras_paidItNamed(String amount, String name);

  /// Web en.json "debt.extras.partly".
  ///
  /// In en, this message translates to:
  /// **'Planned for {month} · {paid} of {amount} paid'**
  String debt_extras_partly(String month, String paid, String amount);

  /// Web en.json "debt.extras.planOne".
  ///
  /// In en, this message translates to:
  /// **'Plan one'**
  String get debt_extras_planOne;

  /// Web en.json "debt.extras.planOneLabel".
  ///
  /// In en, this message translates to:
  /// **'Plan one extra payment'**
  String get debt_extras_planOneLabel;

  /// Web en.json "debt.extras.to".
  ///
  /// In en, this message translates to:
  /// **'{amount} to {name}'**
  String debt_extras_to(String amount, String name);

  /// Web en.json "debt.extras.waiting".
  ///
  /// In en, this message translates to:
  /// **'Planned for {month} · waiting for the payment'**
  String debt_extras_waiting(String month);

  /// Web en.json "debt.field.account".
  ///
  /// In en, this message translates to:
  /// **'Held at'**
  String get debt_field_account;

  /// Web en.json "debt.field.accountHint".
  ///
  /// In en, this message translates to:
  /// **'Only for a debt on a credit card. Leave a loan or mortgage empty.'**
  String get debt_field_accountHint;

  /// Web en.json "debt.field.apr".
  ///
  /// In en, this message translates to:
  /// **'Annual rate'**
  String get debt_field_apr;

  /// Web en.json "debt.field.aprAlreadySolved".
  ///
  /// In en, this message translates to:
  /// **'This rate is estimated from your other figures. Untick to enter your own.'**
  String get debt_field_aprAlreadySolved;

  /// Web en.json "debt.field.aprHint".
  ///
  /// In en, this message translates to:
  /// **'As printed on the statement, like 22.9. Zero is a valid promotional rate.'**
  String get debt_field_aprHint;

  /// Web en.json "debt.field.aprSolved".
  ///
  /// In en, this message translates to:
  /// **'Estimate the rate'**
  String get debt_field_aprSolved;

  /// Web en.json "debt.field.aprSolvedHint".
  ///
  /// In en, this message translates to:
  /// **'Let Nightjar Budget estimate the rate from your other figures. Your own figure is removed.'**
  String get debt_field_aprSolvedHint;

  /// Web en.json "debt.field.balance".
  ///
  /// In en, this message translates to:
  /// **'Balance now'**
  String get debt_field_balance;

  /// Web en.json "debt.field.balanceDate".
  ///
  /// In en, this message translates to:
  /// **'The date that balance was true'**
  String get debt_field_balanceDate;

  /// Web en.json "debt.field.balanceDateHint".
  ///
  /// In en, this message translates to:
  /// **'From the statement. The balance and its date go together.'**
  String get debt_field_balanceDateHint;

  /// Web en.json "debt.field.balanceHint".
  ///
  /// In en, this message translates to:
  /// **'In {currency}, digits and a dot — like 6180.00.'**
  String debt_field_balanceHint(String currency);

  /// Web en.json "debt.field.bill".
  ///
  /// In en, this message translates to:
  /// **'The bill that pays its minimum'**
  String get debt_field_bill;

  /// Web en.json "debt.field.billHint".
  ///
  /// In en, this message translates to:
  /// **'Pick the bill so the minimum is counted once. Never guessed from a name or amount.'**
  String get debt_field_billHint;

  /// Web en.json "debt.field.currency".
  ///
  /// In en, this message translates to:
  /// **'Currency'**
  String get debt_field_currency;

  /// Web en.json "debt.field.currencyDefault".
  ///
  /// In en, this message translates to:
  /// **'Your household\'s ({currency})'**
  String debt_field_currencyDefault(String currency);

  /// Web en.json "debt.field.currencyHint".
  ///
  /// In en, this message translates to:
  /// **'Totals are worked out per currency, never converted.'**
  String get debt_field_currencyHint;

  /// Web en.json "debt.field.escrow".
  ///
  /// In en, this message translates to:
  /// **'Escrow, each payment'**
  String get debt_field_escrow;

  /// Web en.json "debt.field.extraFromBill".
  ///
  /// In en, this message translates to:
  /// **'Extra from your bill'**
  String get debt_field_extraFromBill;

  /// Web en.json "debt.field.extraFromBillHint".
  ///
  /// In en, this message translates to:
  /// **'Worked out from your {bill} bill, less the minimum and escrow.'**
  String debt_field_extraFromBillHint(String bill);

  /// Web en.json "debt.field.extraFromBillValue".
  ///
  /// In en, this message translates to:
  /// **'{amount} a month'**
  String debt_field_extraFromBillValue(String amount);

  /// Web en.json "debt.field.extraOnTopOfBill".
  ///
  /// In en, this message translates to:
  /// **'Extra you pay on top of the bill'**
  String get debt_field_extraOnTopOfBill;

  /// Web en.json "debt.field.extraOnTopOfBillHint".
  ///
  /// In en, this message translates to:
  /// **'Only add money you pay separately.'**
  String get debt_field_extraOnTopOfBillHint;

  /// Web en.json "debt.field.extraPerMonth".
  ///
  /// In en, this message translates to:
  /// **'Your own extra each month'**
  String get debt_field_extraPerMonth;

  /// Web en.json "debt.field.extraPerMonthHint".
  ///
  /// In en, this message translates to:
  /// **'Paid on top of the minimum each month, outside the plan\'s extra. Empty for none.'**
  String get debt_field_extraPerMonthHint;

  /// Web en.json "debt.field.fees".
  ///
  /// In en, this message translates to:
  /// **'Fees, each payment'**
  String get debt_field_fees;

  /// Web en.json "debt.field.insurance".
  ///
  /// In en, this message translates to:
  /// **'Mortgage insurance, each payment'**
  String get debt_field_insurance;

  /// Web en.json "debt.field.minimum".
  ///
  /// In en, this message translates to:
  /// **'Minimum payment'**
  String get debt_field_minimum;

  /// Web en.json "debt.field.minimumHint".
  ///
  /// In en, this message translates to:
  /// **'What the lender asks each month. The plan treats it as a floor.'**
  String get debt_field_minimumHint;

  /// Web en.json "debt.field.name".
  ///
  /// In en, this message translates to:
  /// **'What you call it'**
  String get debt_field_name;

  /// Web en.json "debt.field.nameHint".
  ///
  /// In en, this message translates to:
  /// **'Whatever you would say out loud — “Visa”, “Car loan”.'**
  String get debt_field_nameHint;

  /// Web en.json "debt.field.noAccount".
  ///
  /// In en, this message translates to:
  /// **'Not tracked here'**
  String get debt_field_noAccount;

  /// Web en.json "debt.field.noBill".
  ///
  /// In en, this message translates to:
  /// **'No bill covers it'**
  String get debt_field_noBill;

  /// Web en.json "debt.field.noRollOver".
  ///
  /// In en, this message translates to:
  /// **'Don\'t roll money onto this debt'**
  String get debt_field_noRollOver;

  /// Web en.json "debt.field.noRollOverHint".
  ///
  /// In en, this message translates to:
  /// **'It pays its own amount; freed money and your extra go to the next debt.'**
  String get debt_field_noRollOverHint;

  /// Web en.json "debt.field.originalBalance".
  ///
  /// In en, this message translates to:
  /// **'What it started at'**
  String get debt_field_originalBalance;

  /// Web en.json "debt.field.originalBalanceHint".
  ///
  /// In en, this message translates to:
  /// **'Optional; only used to show progress. Blank shows no progress figure.'**
  String get debt_field_originalBalanceHint;

  /// Web en.json "debt.field.originalTerm".
  ///
  /// In en, this message translates to:
  /// **'Original term, in months'**
  String get debt_field_originalTerm;

  /// Web en.json "debt.field.originalTermHint".
  ///
  /// In en, this message translates to:
  /// **'From the loan papers: 360 for 30 years. Only used to check the minimum.'**
  String get debt_field_originalTermHint;

  /// Web en.json "debt.field.servicer".
  ///
  /// In en, this message translates to:
  /// **'Who you owe it to'**
  String get debt_field_servicer;

  /// Web en.json "debt.field.servicerHint".
  ///
  /// In en, this message translates to:
  /// **'Optional. The lender or servicer on the statement.'**
  String get debt_field_servicerHint;

  /// Web en.json "debt.field.splitHint".
  ///
  /// In en, this message translates to:
  /// **'Part of the bill that does not reduce the loan. Leave empty for none.'**
  String get debt_field_splitHint;

  /// Web en.json "debt.field.type".
  ///
  /// In en, this message translates to:
  /// **'Type'**
  String get debt_field_type;

  /// Web en.json "debt.field.typeHint".
  ///
  /// In en, this message translates to:
  /// **'Cards and credit lines can grow again. Every other type is a loan you pay down.'**
  String get debt_field_typeHint;

  /// Web en.json "debt.follow.action".
  ///
  /// In en, this message translates to:
  /// **'Follow the linked card'**
  String get debt_follow_action;

  /// Web en.json "debt.follow.archives".
  ///
  /// In en, this message translates to:
  /// **'This debt is archived with its history, so the card counts once.'**
  String get debt_follow_archives;

  /// Web en.json "debt.follow.card".
  ///
  /// In en, this message translates to:
  /// **'Card'**
  String get debt_follow_card;

  /// Web en.json "debt.follow.confirm".
  ///
  /// In en, this message translates to:
  /// **'Follow this card'**
  String get debt_follow_confirm;

  /// Web en.json "debt.follow.differenceBank".
  ///
  /// In en, this message translates to:
  /// **'The plan will use the bank\'s {card} instead of {debt}.'**
  String debt_follow_differenceBank(String card, String debt);

  /// Web en.json "debt.follow.differenceHand".
  ///
  /// In en, this message translates to:
  /// **'The plan will use the card\'s {card} instead of {debt}.'**
  String debt_follow_differenceHand(String card, String debt);

  /// Web en.json "debt.follow.done".
  ///
  /// In en, this message translates to:
  /// **'The plan now follows the card. The old debt is archived with its history.'**
  String get debt_follow_done;

  /// Web en.json "debt.follow.keeps".
  ///
  /// In en, this message translates to:
  /// **'Its name, rate and minimum stay. Payments into the card count from now on.'**
  String get debt_follow_keeps;

  /// Web en.json "debt.follow.notCarried".
  ///
  /// In en, this message translates to:
  /// **'Not carried over:'**
  String get debt_follow_notCarried;

  /// Web en.json "debt.follow.notCarriedExtra".
  ///
  /// In en, this message translates to:
  /// **'The unpaid rest of a planned extra you\'ve paid part of'**
  String get debt_follow_notCarriedExtra;

  /// Web en.json "debt.follow.notCarriedSplit".
  ///
  /// In en, this message translates to:
  /// **'Your bill\'s split, if it has one. You\'ll confirm it again.'**
  String get debt_follow_notCarriedSplit;

  /// Web en.json "debt.follow.notCarriedTerms".
  ///
  /// In en, this message translates to:
  /// **'Changes of terms you set for later months'**
  String get debt_follow_notCarriedTerms;

  /// Web en.json "debt.follow.offerBank".
  ///
  /// In en, this message translates to:
  /// **'{card} is linked to your bank. The plan can use its balance.'**
  String debt_follow_offerBank(String card);

  /// Web en.json "debt.follow.offerHand".
  ///
  /// In en, this message translates to:
  /// **'{card} is in your accounts. The plan can use its balance.'**
  String debt_follow_offerHand(String card);

  /// Web en.json "debt.follow.open".
  ///
  /// In en, this message translates to:
  /// **'Open it'**
  String get debt_follow_open;

  /// Web en.json "debt.follow.replacedBy".
  ///
  /// In en, this message translates to:
  /// **'The card\'s own debt took this one over.'**
  String get debt_follow_replacedBy;

  /// Web en.json "debt.follow.replaces".
  ///
  /// In en, this message translates to:
  /// **'This took over from a debt kept by hand, archived with its history.'**
  String get debt_follow_replaces;

  /// Web en.json "debt.follow.title".
  ///
  /// In en, this message translates to:
  /// **'Follow {card}?'**
  String debt_follow_title(String card);

  /// Web en.json "debt.footer".
  ///
  /// In en, this message translates to:
  /// **'Minimums, each counted once in Budget: {minimums}'**
  String debt_footer(String minimums);

  /// Web en.json "debt.freed.many".
  ///
  /// In en, this message translates to:
  /// **'Extra {extra} · plus {freed} freed from {count} paid-off debts'**
  String debt_freed_many(String extra, String freed, String count);

  /// Web en.json "debt.freed.one".
  ///
  /// In en, this message translates to:
  /// **'Extra {extra} · plus {freed} freed from {name}'**
  String debt_freed_one(String extra, String freed, String name);

  /// Web en.json "debt.groups.debtFree".
  ///
  /// In en, this message translates to:
  /// **'Debt-free {month}'**
  String debt_groups_debtFree(String month);

  /// Web en.json "debt.groups.heading".
  ///
  /// In en, this message translates to:
  /// **'By type'**
  String get debt_groups_heading;

  /// Web en.json "debt.groups.named".
  ///
  /// In en, this message translates to:
  /// **'{typeValue} debts'**
  String debt_groups_named(String typeValue);

  /// Web en.json "debt.groups.never".
  ///
  /// In en, this message translates to:
  /// **'Not cleared on this plan'**
  String get debt_groups_never;

  /// Web en.json "debt.groups.note".
  ///
  /// In en, this message translates to:
  /// **'When each kind of debt is gone, soonest first. Grouping changes no payment.'**
  String get debt_groups_note;

  /// Web en.json "debt.groups.owedMany".
  ///
  /// In en, this message translates to:
  /// **'{owed} across {count} debts'**
  String debt_groups_owedMany(String owed, String count);

  /// Web en.json "debt.groups.owedOne".
  ///
  /// In en, this message translates to:
  /// **'{owed} on 1 debt'**
  String debt_groups_owedOne(String owed);

  /// Web en.json "debt.groups.paidOff".
  ///
  /// In en, this message translates to:
  /// **'Paid off {month}'**
  String debt_groups_paidOff(String month);

  /// Web en.json "debt.header".
  ///
  /// In en, this message translates to:
  /// **'{committed} a month committed · {strategic} of it strategic'**
  String debt_header(String committed, String strategic);

  /// Web en.json "debt.headline".
  ///
  /// In en, this message translates to:
  /// **'{owed} to clear · debt-free {month} on this plan'**
  String debt_headline(String owed, String month);

  /// Web en.json "debt.headline.noDate".
  ///
  /// In en, this message translates to:
  /// **'{owed} to clear · no debt-free date yet, because {reason}'**
  String debt_headline_noDate(String owed, String reason);

  /// Web en.json "debt.history.actual".
  ///
  /// In en, this message translates to:
  /// **'Actual'**
  String get debt_history_actual;

  /// Web en.json "debt.history.actualSaid".
  ///
  /// In en, this message translates to:
  /// **'Actual: {from} on {fromDate}, {to} on {toDate}.'**
  String debt_history_actualSaid(String from, String fromDate, String to, String toDate);

  /// Web en.json "debt.history.add".
  ///
  /// In en, this message translates to:
  /// **'Add a past payment'**
  String get debt_history_add;

  /// Web en.json "debt.history.after".
  ///
  /// In en, this message translates to:
  /// **'Balance after {amount}'**
  String debt_history_after(String amount);

  /// Web en.json "debt.history.balanceAfter".
  ///
  /// In en, this message translates to:
  /// **'Balance after'**
  String get debt_history_balanceAfter;

  /// Web en.json "debt.history.caption".
  ///
  /// In en, this message translates to:
  /// **'Every payment recorded against {name}, with how each row got here.'**
  String debt_history_caption(String name);

  /// Web en.json "debt.history.changedOn".
  ///
  /// In en, this message translates to:
  /// **'{change} · {date}'**
  String debt_history_changedOn(String change, String date);

  /// Web en.json "debt.history.compounding".
  ///
  /// In en, this message translates to:
  /// **'Interest: balance × annual rate ÷ 12, until a statement says otherwise.'**
  String get debt_history_compounding;

  /// Web en.json "debt.history.counts".
  ///
  /// In en, this message translates to:
  /// **'{logged} you logged · {corrections} from a statement'**
  String debt_history_counts(String logged, String corrections);

  /// Web en.json "debt.history.date".
  ///
  /// In en, this message translates to:
  /// **'Date'**
  String get debt_history_date;

  /// Web en.json "debt.history.empty".
  ///
  /// In en, this message translates to:
  /// **'Nothing recorded yet. The balance is the figure you confirmed, carried forward.'**
  String get debt_history_empty;

  /// Web en.json "debt.history.fromCard".
  ///
  /// In en, this message translates to:
  /// **'From a card payment · {account}'**
  String debt_history_fromCard(String account);

  /// Web en.json "debt.history.fromCardLink".
  ///
  /// In en, this message translates to:
  /// **'Open the card'**
  String get debt_history_fromCardLink;

  /// Web en.json "debt.history.fromCardUndo".
  ///
  /// In en, this message translates to:
  /// **'It belongs to that payment. To undo it, undo the payment on the card\'s page.'**
  String get debt_history_fromCardUndo;

  /// Web en.json "debt.history.heading".
  ///
  /// In en, this message translates to:
  /// **'Payment history'**
  String get debt_history_heading;

  /// Web en.json "debt.history.help".
  ///
  /// In en, this message translates to:
  /// **'Interest is the balance times the annual rate, divided by twelve, until a statement says otherwise. Then the statement wins and the gap is recorded as a correction. It is a simplification you can check with a calculator, not what your lender will charge to the penny.'**
  String get debt_history_help;

  /// Web en.json "debt.history.howItGotHere".
  ///
  /// In en, this message translates to:
  /// **'How it got here'**
  String get debt_history_howItGotHere;

  /// Web en.json "debt.history.interest".
  ///
  /// In en, this message translates to:
  /// **'Interest'**
  String get debt_history_interest;

  /// Web en.json "debt.history.markers".
  ///
  /// In en, this message translates to:
  /// **'Today, milestones and payoffs'**
  String get debt_history_markers;

  /// Web en.json "debt.history.monthly".
  ///
  /// In en, this message translates to:
  /// **'Monthly total {from} → {to}'**
  String debt_history_monthly(String from, String to);

  /// Web en.json "debt.history.noHistory".
  ///
  /// In en, this message translates to:
  /// **'The progress line appears once the plan has history.'**
  String get debt_history_noHistory;

  /// Web en.json "debt.history.orderChanged".
  ///
  /// In en, this message translates to:
  /// **'Your own order changed'**
  String get debt_history_orderChanged;

  /// Web en.json "debt.history.paid".
  ///
  /// In en, this message translates to:
  /// **'Paid'**
  String get debt_history_paid;

  /// Web en.json "debt.history.paidAmount".
  ///
  /// In en, this message translates to:
  /// **'Paid'**
  String get debt_history_paidAmount;

  /// Web en.json "debt.history.paidCaption".
  ///
  /// In en, this message translates to:
  /// **'What was paid towards the plan\'s debts in each month that has passed, most recent first.'**
  String get debt_history_paidCaption;

  /// Web en.json "debt.history.paidFrom".
  ///
  /// In en, this message translates to:
  /// **'Paid from {account}'**
  String debt_history_paidFrom(String account);

  /// Web en.json "debt.history.paidHeading".
  ///
  /// In en, this message translates to:
  /// **'Paid each month'**
  String get debt_history_paidHeading;

  /// Web en.json "debt.history.paidMonth".
  ///
  /// In en, this message translates to:
  /// **'Month'**
  String get debt_history_paidMonth;

  /// Web en.json "debt.history.paidOffOn".
  ///
  /// In en, this message translates to:
  /// **'{name} paid off · {date}'**
  String debt_history_paidOffOn(String name, String date);

  /// Web en.json "debt.history.paidPlannedExtra".
  ///
  /// In en, this message translates to:
  /// **'of which planned extra {amount}'**
  String debt_history_paidPlannedExtra(String amount);

  /// Web en.json "debt.history.paidShowAll".
  ///
  /// In en, this message translates to:
  /// **'Show all {count} months'**
  String debt_history_paidShowAll(String count);

  /// Web en.json "debt.history.paidShowLess".
  ///
  /// In en, this message translates to:
  /// **'Show the last 12 months'**
  String get debt_history_paidShowLess;

  /// Web en.json "debt.history.planChanged".
  ///
  /// In en, this message translates to:
  /// **'Plan changed'**
  String get debt_history_planChanged;

  /// Web en.json "debt.history.plannedExtra".
  ///
  /// In en, this message translates to:
  /// **'Counts {partValue} toward {month}\'s planned extra'**
  String debt_history_plannedExtra(String partValue, String month);

  /// Web en.json "debt.history.principal".
  ///
  /// In en, this message translates to:
  /// **'Principal'**
  String get debt_history_principal;

  /// Web en.json "debt.history.range.all".
  ///
  /// In en, this message translates to:
  /// **'All'**
  String get debt_history_range_all;

  /// Web en.json "debt.history.range.label".
  ///
  /// In en, this message translates to:
  /// **'Time range'**
  String get debt_history_range_label;

  /// Web en.json "debt.history.range.oneYear".
  ///
  /// In en, this message translates to:
  /// **'1 year'**
  String get debt_history_range_oneYear;

  /// Web en.json "debt.history.showAll".
  ///
  /// In en, this message translates to:
  /// **'Showing the most recent {count}. The rest are a page away.'**
  String debt_history_showAll(String count);

  /// Web en.json "debt.history.split".
  ///
  /// In en, this message translates to:
  /// **'{interest} interest · {principal} principal'**
  String debt_history_split(String interest, String principal);

  /// Web en.json "debt.history.startsDebt".
  ///
  /// In en, this message translates to:
  /// **'Actual progress starts {date}, when {name}\'s balance was first recorded.'**
  String debt_history_startsDebt(String date, String name);

  /// Web en.json "debt.history.startsPlan".
  ///
  /// In en, this message translates to:
  /// **'Actual progress starts {date}, when you first saved this plan.'**
  String debt_history_startsPlan(String date);

  /// Web en.json "debt.history.switched.AVALANCHE".
  ///
  /// In en, this message translates to:
  /// **'Switched to avalanche'**
  String get debt_history_switched_AVALANCHE;

  /// Web en.json "debt.history.switched.CUSTOM".
  ///
  /// In en, this message translates to:
  /// **'Switched to your own order'**
  String get debt_history_switched_CUSTOM;

  /// Web en.json "debt.history.switched.SNOWBALL".
  ///
  /// In en, this message translates to:
  /// **'Switched to snowball'**
  String get debt_history_switched_SNOWBALL;

  /// Web en.json "debt.history.today".
  ///
  /// In en, this message translates to:
  /// **'Today'**
  String get debt_history_today;

  /// Web en.json "debt.inCurrency".
  ///
  /// In en, this message translates to:
  /// **'In {currency}.'**
  String debt_inCurrency(String currency);

  /// Web en.json "debt.interest.baseline".
  ///
  /// In en, this message translates to:
  /// **'Minimums only'**
  String get debt_interest_baseline;

  /// Web en.json "debt.interest.heading".
  ///
  /// In en, this message translates to:
  /// **'Interest'**
  String get debt_interest_heading;

  /// Web en.json "debt.interest.plan".
  ///
  /// In en, this message translates to:
  /// **'Your plan'**
  String get debt_interest_plan;

  /// Web en.json "debt.interest.saved".
  ///
  /// In en, this message translates to:
  /// **'You save'**
  String get debt_interest_saved;

  /// Web en.json "debt.lede".
  ///
  /// In en, this message translates to:
  /// **'Every debt, the order to clear them, and when you\'ll be free.'**
  String get debt_lede;

  /// Web en.json "debt.mixedCurrency".
  ///
  /// In en, this message translates to:
  /// **'Debts in several currencies are worked out per currency, never converted.'**
  String get debt_mixedCurrency;

  /// Web en.json "debt.more".
  ///
  /// In en, this message translates to:
  /// **'More'**
  String get debt_more;

  /// Web en.json "debt.more.heading".
  ///
  /// In en, this message translates to:
  /// **'More about this plan'**
  String get debt_more_heading;

  /// Web en.json "debt.moveDown".
  ///
  /// In en, this message translates to:
  /// **'Move down'**
  String get debt_moveDown;

  /// Web en.json "debt.moveDownNamed".
  ///
  /// In en, this message translates to:
  /// **'Move down: {name}'**
  String debt_moveDownNamed(String name);

  /// Web en.json "debt.moveUp".
  ///
  /// In en, this message translates to:
  /// **'Move up'**
  String get debt_moveUp;

  /// Web en.json "debt.moveUpNamed".
  ///
  /// In en, this message translates to:
  /// **'Move up: {name}'**
  String debt_moveUpNamed(String name);

  /// Web en.json "debt.movedTo".
  ///
  /// In en, this message translates to:
  /// **'{name} is now rung {rung} of {ofValue}.'**
  String debt_movedTo(String name, String rung, String ofValue);

  /// Web en.json "debt.naming".
  ///
  /// In en, this message translates to:
  /// **'{typeValue} · {servicer}'**
  String debt_naming(String typeValue, String servicer);

  /// Web en.json "debt.noProgress".
  ///
  /// In en, this message translates to:
  /// **'No starting balance recorded'**
  String get debt_noProgress;

  /// Web en.json "debt.oldStatement.balance".
  ///
  /// In en, this message translates to:
  /// **'Balance on that date'**
  String get debt_oldStatement_balance;

  /// Web en.json "debt.oldStatement.balanceHint".
  ///
  /// In en, this message translates to:
  /// **'What was owed, as a number such as 1200.50. Not negative.'**
  String get debt_oldStatement_balanceHint;

  /// Web en.json "debt.oldStatement.date".
  ///
  /// In en, this message translates to:
  /// **'Statement date'**
  String get debt_oldStatement_date;

  /// Web en.json "debt.oldStatement.dateHint".
  ///
  /// In en, this message translates to:
  /// **'Before {date}, when the current balance was recorded.'**
  String debt_oldStatement_dateHint(String date);

  /// Web en.json "debt.oldStatement.error.dateFuture".
  ///
  /// In en, this message translates to:
  /// **'The date can\'t be in the future.'**
  String get debt_oldStatement_error_dateFuture;

  /// Web en.json "debt.oldStatement.error.dateRequired".
  ///
  /// In en, this message translates to:
  /// **'Choose the statement\'s date.'**
  String get debt_oldStatement_error_dateRequired;

  /// Web en.json "debt.oldStatement.error.dateTooEarly".
  ///
  /// In en, this message translates to:
  /// **'The date can\'t be before 1900.'**
  String get debt_oldStatement_error_dateTooEarly;

  /// Web en.json "debt.oldStatement.error.dateTooLate".
  ///
  /// In en, this message translates to:
  /// **'The date must be before the current balance\'s date.'**
  String get debt_oldStatement_error_dateTooLate;

  /// Web en.json "debt.oldStatement.lede".
  ///
  /// In en, this message translates to:
  /// **'What {name} owed on an earlier date. It extends the history, not today\'s balance.'**
  String debt_oldStatement_lede(String name);

  /// Web en.json "debt.oldStatement.save".
  ///
  /// In en, this message translates to:
  /// **'Add statement'**
  String get debt_oldStatement_save;

  /// Web en.json "debt.oldStatement.title".
  ///
  /// In en, this message translates to:
  /// **'Add an old statement for {name}'**
  String debt_oldStatement_title(String name);

  /// Web en.json "debt.open".
  ///
  /// In en, this message translates to:
  /// **'Open'**
  String get debt_open;

  /// Web en.json "debt.order".
  ///
  /// In en, this message translates to:
  /// **'{strategy} order.'**
  String debt_order(String strategy);

  /// Web en.json "debt.order.heading".
  ///
  /// In en, this message translates to:
  /// **'Your debts, in order'**
  String get debt_order_heading;

  /// Web en.json "debt.orderCustom".
  ///
  /// In en, this message translates to:
  /// **'In the order you chose.'**
  String get debt_orderCustom;

  /// Web en.json "debt.origination.agrees".
  ///
  /// In en, this message translates to:
  /// **'Your minimum matches the formula for {original} over {term} months at {rate}%.'**
  String debt_origination_agrees(String original, String term, String rate);

  /// Web en.json "debt.origination.differs".
  ///
  /// In en, this message translates to:
  /// **'Formula: {formula} for {original}, {term} months at {rate}%. Plan uses your {minimum}.'**
  String debt_origination_differs(
    String formula,
    String original,
    String term,
    String rate,
    String minimum,
  );

  /// Web en.json "debt.ownDatesNoteNothingPaid".
  ///
  /// In en, this message translates to:
  /// **'Nothing goes towards these debts, so dates use each one\'s own payment. Add an extra.'**
  String get debt_ownDatesNoteNothingPaid;

  /// Web en.json "debt.ownDatesNoteNothingPaidReadOnly".
  ///
  /// In en, this message translates to:
  /// **'Nothing goes towards these debts, so dates use each one\'s own payment.'**
  String get debt_ownDatesNoteNothingPaidReadOnly;

  /// Web en.json "debt.payExtra.action".
  ///
  /// In en, this message translates to:
  /// **'Pay extra'**
  String get debt_payExtra_action;

  /// Web en.json "debt.payExtra.lede".
  ///
  /// In en, this message translates to:
  /// **'Money on top of what your plan already pays towards this one. Enter what you paid.'**
  String get debt_payExtra_lede;

  /// Web en.json "debt.payExtra.named".
  ///
  /// In en, this message translates to:
  /// **'Pay extra on {name}'**
  String debt_payExtra_named(String name);

  /// Web en.json "debt.payExtra.title".
  ///
  /// In en, this message translates to:
  /// **'Pay extra on {name}'**
  String debt_payExtra_title(String name);

  /// Web en.json "debt.paying.clearsIt".
  ///
  /// In en, this message translates to:
  /// **'{amount}, all that\'s left to clear it'**
  String debt_paying_clearsIt(String amount);

  /// Web en.json "debt.paying.minimumOnly".
  ///
  /// In en, this message translates to:
  /// **'{amount} a month'**
  String debt_paying_minimumOnly(String amount);

  /// Web en.json "debt.paying.minimumPlusExtra".
  ///
  /// In en, this message translates to:
  /// **'{minimum} + {extra} extra a month'**
  String debt_paying_minimumPlusExtra(String minimum, String extra);

  /// Web en.json "debt.paying.minimumUntil".
  ///
  /// In en, this message translates to:
  /// **'{amount} a month until the one above is gone'**
  String debt_paying_minimumUntil(String amount);

  /// Web en.json "debt.paying.none".
  ///
  /// In en, this message translates to:
  /// **'{amount} a month'**
  String debt_paying_none(String amount);

  /// Web en.json "debt.payment.amount".
  ///
  /// In en, this message translates to:
  /// **'Amount paid'**
  String get debt_payment_amount;

  /// Web en.json "debt.payment.amountHint".
  ///
  /// In en, this message translates to:
  /// **'Digits and a dot, like 445.00.'**
  String get debt_payment_amountHint;

  /// Web en.json "debt.payment.anotherPayment".
  ///
  /// In en, this message translates to:
  /// **'This is another payment'**
  String get debt_payment_anotherPayment;

  /// Web en.json "debt.payment.anotherPaymentRequired".
  ///
  /// In en, this message translates to:
  /// **'Tick this to record a second payment this month.'**
  String get debt_payment_anotherPaymentRequired;

  /// Web en.json "debt.payment.billAnswered".
  ///
  /// In en, this message translates to:
  /// **'This also marks its bill paid for {date}.'**
  String debt_payment_billAnswered(String date);

  /// Web en.json "debt.payment.billDate".
  ///
  /// In en, this message translates to:
  /// **'Which bill date did this pay?'**
  String get debt_payment_billDate;

  /// Web en.json "debt.payment.billDateNone".
  ///
  /// In en, this message translates to:
  /// **'None of them'**
  String get debt_payment_billDateNone;

  /// Web en.json "debt.payment.carriesMonthInterest".
  ///
  /// In en, this message translates to:
  /// **'Includes {month}\'s interest of {interest}, charged on the month\'s first payment.'**
  String debt_payment_carriesMonthInterest(String month, String interest);

  /// Web en.json "debt.payment.countsToward".
  ///
  /// In en, this message translates to:
  /// **'Counts toward {month}\'s planned extra'**
  String debt_payment_countsToward(String month);

  /// Web en.json "debt.payment.countsTowardHint".
  ///
  /// In en, this message translates to:
  /// **'{remaining} of the {amount} planned is unpaid. Counting this keeps it from counting twice.'**
  String debt_payment_countsTowardHint(String remaining, String amount);

  /// Web en.json "debt.payment.extraPart".
  ///
  /// In en, this message translates to:
  /// **'How much of this payment counts toward it'**
  String get debt_payment_extraPart;

  /// Web en.json "debt.payment.extraPartHint".
  ///
  /// In en, this message translates to:
  /// **'Prefilled with what\'s left of the planned extra. Lower it if only part is planned money.'**
  String get debt_payment_extraPartHint;

  /// Web en.json "debt.payment.isThatPayment".
  ///
  /// In en, this message translates to:
  /// **'Is this the {date} payment?'**
  String debt_payment_isThatPayment(String date);

  /// Web en.json "debt.payment.isThatPaymentNo".
  ///
  /// In en, this message translates to:
  /// **'No, it\'s extra'**
  String get debt_payment_isThatPaymentNo;

  /// Web en.json "debt.payment.isThatPaymentYes".
  ///
  /// In en, this message translates to:
  /// **'Yes'**
  String get debt_payment_isThatPaymentYes;

  /// Web en.json "debt.payment.lede".
  ///
  /// In en, this message translates to:
  /// **'Prefilled with what your plan puts here. Change it if you paid something else.'**
  String get debt_payment_lede;

  /// Web en.json "debt.payment.monthInterestAlreadyCharged".
  ///
  /// In en, this message translates to:
  /// **'No interest: {month}\'s was charged on an earlier payment.'**
  String debt_payment_monthInterestAlreadyCharged(String month);

  /// Web en.json "debt.payment.noAccount".
  ///
  /// In en, this message translates to:
  /// **'Not tracked here'**
  String get debt_payment_noAccount;

  /// Web en.json "debt.payment.note".
  ///
  /// In en, this message translates to:
  /// **'Note'**
  String get debt_payment_note;

  /// Web en.json "debt.payment.paidByItsBill".
  ///
  /// In en, this message translates to:
  /// **'This debt\'s bill already recorded {amount} when it was paid on {date}.'**
  String debt_payment_paidByItsBill(String amount, String date);

  /// Web en.json "debt.payment.paidByItsBillFor".
  ///
  /// In en, this message translates to:
  /// **'This debt\'s bill already recorded {amount} for the {due} payment, paid on {date}.'**
  String debt_payment_paidByItsBillFor(String amount, String due, String date);

  /// Web en.json "debt.payment.paidByItsBillOnlyIf".
  ///
  /// In en, this message translates to:
  /// **'Tick “This is another payment” only if you really made a second payment.'**
  String get debt_payment_paidByItsBillOnlyIf;

  /// Web en.json "debt.payment.paidDate".
  ///
  /// In en, this message translates to:
  /// **'Date paid'**
  String get debt_payment_paidDate;

  /// Web en.json "debt.payment.paidFrom".
  ///
  /// In en, this message translates to:
  /// **'Paid from'**
  String get debt_payment_paidFrom;

  /// Web en.json "debt.payment.paidFromHint".
  ///
  /// In en, this message translates to:
  /// **'Only notes where the money left. Nothing new is recorded in that account.'**
  String get debt_payment_paidFromHint;

  /// Web en.json "debt.payment.preview".
  ///
  /// In en, this message translates to:
  /// **'{interest} interest · {principal} principal · balance after {balance}'**
  String debt_payment_preview(String interest, String principal, String balance);

  /// Web en.json "debt.payment.previewUnavailable".
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t work out the split. You can still record the payment.'**
  String get debt_payment_previewUnavailable;

  /// Web en.json "debt.payment.record".
  ///
  /// In en, this message translates to:
  /// **'Record it'**
  String get debt_payment_record;

  /// Web en.json "debt.payment.recorded".
  ///
  /// In en, this message translates to:
  /// **'Payment recorded: {interest} interest · {principal} principal. Balance now {balance}.'**
  String debt_payment_recorded(String interest, String principal, String balance);

  /// Web en.json "debt.payment.splitNote".
  ///
  /// In en, this message translates to:
  /// **'Interest and principal are worked out using the rate in force that day.'**
  String get debt_payment_splitNote;

  /// Web en.json "debt.payment.takeFrom".
  ///
  /// In en, this message translates to:
  /// **'Take it out of {account}'**
  String debt_payment_takeFrom(String account);

  /// Web en.json "debt.payment.takeFromHint".
  ///
  /// In en, this message translates to:
  /// **'Records this payment leaving {account}. Untick it if your bank already shows it.'**
  String debt_payment_takeFromHint(String account);

  /// Web en.json "debt.payment.takenFrom".
  ///
  /// In en, this message translates to:
  /// **'Taken out of {account}'**
  String debt_payment_takenFrom(String account);

  /// Web en.json "debt.payment.title".
  ///
  /// In en, this message translates to:
  /// **'Log a payment to {name}'**
  String debt_payment_title(String name);

  /// Web en.json "debt.payment.useMore".
  ///
  /// In en, this message translates to:
  /// **'{amount}'**
  String debt_payment_useMore(String amount);

  /// Web en.json "debt.payment.useScheduled".
  ///
  /// In en, this message translates to:
  /// **'{amount} — what is scheduled'**
  String debt_payment_useScheduled(String amount);

  /// Web en.json "debt.payment.whichBillDate".
  ///
  /// In en, this message translates to:
  /// **'Which bill date is this for?'**
  String get debt_payment_whichBillDate;

  /// Web en.json "debt.plan.belowMinimums".
  ///
  /// In en, this message translates to:
  /// **'Below the minimums. This plan doesn\'t clear your debts.'**
  String get debt_plan_belowMinimums;

  /// Web en.json "debt.plan.changePlan".
  ///
  /// In en, this message translates to:
  /// **'Change the plan'**
  String get debt_plan_changePlan;

  /// Web en.json "debt.plan.debtFree".
  ///
  /// In en, this message translates to:
  /// **'Debt-free by {month}.'**
  String debt_plan_debtFree(String month);

  /// Web en.json "debt.plan.eachMonth".
  ///
  /// In en, this message translates to:
  /// **'Each month'**
  String get debt_plan_eachMonth;

  /// Web en.json "debt.plan.help".
  ///
  /// In en, this message translates to:
  /// **'Interest saved compares your plan with paying each debt only its own minimum. It is an estimate, not your lender\'s figure: interest is worked out as balance × rate ÷ 12, charged monthly, and a lender may round or charge differently.'**
  String get debt_plan_help;

  /// Web en.json "debt.plan.interestSaved".
  ///
  /// In en, this message translates to:
  /// **'Interest saved'**
  String get debt_plan_interestSaved;

  /// Web en.json "debt.plan.minimums".
  ///
  /// In en, this message translates to:
  /// **'Minimums'**
  String get debt_plan_minimums;

  /// Web en.json "debt.plan.onThisPlan".
  ///
  /// In en, this message translates to:
  /// **'On this plan'**
  String get debt_plan_onThisPlan;

  /// Web en.json "debt.plan.otherCurrencyMany".
  ///
  /// In en, this message translates to:
  /// **'And debts in {count} other currencies, planned on their own.'**
  String debt_plan_otherCurrencyMany(String count);

  /// Web en.json "debt.plan.otherCurrencyOne".
  ///
  /// In en, this message translates to:
  /// **'And debts in 1 other currency, planned on their own.'**
  String get debt_plan_otherCurrencyOne;

  /// Web en.json "debt.plan.soonerMany".
  ///
  /// In en, this message translates to:
  /// **'That\'s {count} months sooner than minimums only.'**
  String debt_plan_soonerMany(String count);

  /// Web en.json "debt.plan.soonerOne".
  ///
  /// In en, this message translates to:
  /// **'That\'s 1 month sooner than minimums only.'**
  String get debt_plan_soonerOne;

  /// Web en.json "debt.plan.toGoMany".
  ///
  /// In en, this message translates to:
  /// **'{owed} to go across {count} debts.'**
  String debt_plan_toGoMany(String owed, String count);

  /// Web en.json "debt.plan.toGoOne".
  ///
  /// In en, this message translates to:
  /// **'{owed} to go on 1 debt.'**
  String debt_plan_toGoOne(String owed);

  /// Web en.json "debt.plan.yourExtra".
  ///
  /// In en, this message translates to:
  /// **'Your extra'**
  String get debt_plan_yourExtra;

  /// Web en.json "debt.progress".
  ///
  /// In en, this message translates to:
  /// **'{paid} paid off · {percent}% of {original}'**
  String debt_progress(String paid, String percent, String original);

  /// Web en.json "debt.progressShort".
  ///
  /// In en, this message translates to:
  /// **'{percent}% paid'**
  String debt_progressShort(String percent);

  /// Web en.json "debt.provenance.AUTO_MATCHED".
  ///
  /// In en, this message translates to:
  /// **'Matched automatically'**
  String get debt_provenance_AUTO_MATCHED;

  /// Web en.json "debt.provenance.STATEMENT_CORRECTION".
  ///
  /// In en, this message translates to:
  /// **'Statement correction'**
  String get debt_provenance_STATEMENT_CORRECTION;

  /// Web en.json "debt.provenance.USER_LOGGED".
  ///
  /// In en, this message translates to:
  /// **'You logged it'**
  String get debt_provenance_USER_LOGGED;

  /// Web en.json "debt.provenance.unknown".
  ///
  /// In en, this message translates to:
  /// **'Recorded'**
  String get debt_provenance_unknown;

  /// Web en.json "debt.rate.notEntered".
  ///
  /// In en, this message translates to:
  /// **'Rate not entered'**
  String get debt_rate_notEntered;

  /// Web en.json "debt.rate.unavailable".
  ///
  /// In en, this message translates to:
  /// **'Rate not available'**
  String get debt_rate_unavailable;

  /// Web en.json "debt.rate.value".
  ///
  /// In en, this message translates to:
  /// **'{rate}%'**
  String debt_rate_value(String rate);

  /// Web en.json "debt.rateReleased".
  ///
  /// In en, this message translates to:
  /// **'Terms saved. The rate is now estimated from your other figures.'**
  String get debt_rateReleased;

  /// Web en.json "debt.rationale.AVALANCHE".
  ///
  /// In en, this message translates to:
  /// **'Highest rate first, so the money goes where it is costing you most.'**
  String get debt_rationale_AVALANCHE;

  /// Web en.json "debt.rationale.SNOWBALL".
  ///
  /// In en, this message translates to:
  /// **'Smallest balance first: the first debt clears soonest, which helps motivation.'**
  String get debt_rationale_SNOWBALL;

  /// Web en.json "debt.reason.neverClears".
  ///
  /// In en, this message translates to:
  /// **'the payment is below the interest, so the balance grows'**
  String get debt_reason_neverClears;

  /// Web en.json "debt.reason.unknown".
  ///
  /// In en, this message translates to:
  /// **'there is no projection for it'**
  String get debt_reason_unknown;

  /// Web en.json "debt.returned".
  ///
  /// In en, this message translates to:
  /// **'From {month}, {amount} a month is no longer needed and stays in What\'s left.'**
  String debt_returned(String month, String amount);

  /// Web en.json "debt.rollOver.once".
  ///
  /// In en, this message translates to:
  /// **'{amount} once {after} is gone'**
  String debt_rollOver_once(String amount, String after);

  /// Web en.json "debt.rollOver.skips".
  ///
  /// In en, this message translates to:
  /// **'Nothing rolls onto this debt: freed money and your extra go to the next one.'**
  String get debt_rollOver_skips;

  /// Web en.json "debt.rung".
  ///
  /// In en, this message translates to:
  /// **'Rung {rung}'**
  String debt_rung(String rung);

  /// Web en.json "debt.rung.line".
  ///
  /// In en, this message translates to:
  /// **'{progress} · {clears}'**
  String debt_rung_line(String progress, String clears);

  /// Web en.json "debt.rung.meta".
  ///
  /// In en, this message translates to:
  /// **'{rate} · {paying}'**
  String debt_rung_meta(String rate, String paying);

  /// Web en.json "debt.rungNamed".
  ///
  /// In en, this message translates to:
  /// **'{rung} {name}'**
  String debt_rungNamed(String rung, String name);

  /// Web en.json "debt.saved.balanceChart".
  ///
  /// In en, this message translates to:
  /// **'Still owed'**
  String get debt_saved_balanceChart;

  /// Web en.json "debt.saved.baseline".
  ///
  /// In en, this message translates to:
  /// **'Minimums only, nothing rolling over: {interest} interest, gone by {month}.'**
  String debt_saved_baseline(String interest, String month);

  /// Web en.json "debt.saved.estimate".
  ///
  /// In en, this message translates to:
  /// **'Estimate: interest is balance × rate ÷ 12, charged monthly.'**
  String get debt_saved_estimate;

  /// Web en.json "debt.saved.excludesMany".
  ///
  /// In en, this message translates to:
  /// **'This excludes {count} debts with no rate.'**
  String debt_saved_excludesMany(String count);

  /// Web en.json "debt.saved.excludesOne".
  ///
  /// In en, this message translates to:
  /// **'This excludes 1 debt with no rate.'**
  String get debt_saved_excludesOne;

  /// Web en.json "debt.saved.groupLine".
  ///
  /// In en, this message translates to:
  /// **'Saves {saved} against each at its own minimum.'**
  String debt_saved_groupLine(String saved);

  /// Web en.json "debt.saved.groupLineExcludesMany".
  ///
  /// In en, this message translates to:
  /// **'Saves {saved} vs each at its own minimum ({count} debts with no rate excluded).'**
  String debt_saved_groupLineExcludesMany(String saved, String count);

  /// Web en.json "debt.saved.groupLineExcludesOne".
  ///
  /// In en, this message translates to:
  /// **'Saves {saved} vs each at its own minimum (1 debt with no rate excluded).'**
  String debt_saved_groupLineExcludesOne(String saved);

  /// Web en.json "debt.saved.heading".
  ///
  /// In en, this message translates to:
  /// **'Interest: before and after'**
  String get debt_saved_heading;

  /// Web en.json "debt.saved.interestChart".
  ///
  /// In en, this message translates to:
  /// **'Interest paid so far'**
  String get debt_saved_interestChart;

  /// Web en.json "debt.saved.lineBaseline".
  ///
  /// In en, this message translates to:
  /// **'Each debt at its own minimum'**
  String get debt_saved_lineBaseline;

  /// Web en.json "debt.saved.linePlan".
  ///
  /// In en, this message translates to:
  /// **'Your plan'**
  String get debt_saved_linePlan;

  /// Web en.json "debt.saved.months".
  ///
  /// In en, this message translates to:
  /// **'You save {baseline} − {plan} = {saved}, and finish {months} months sooner.'**
  String debt_saved_months(String baseline, String plan, String saved, String months);

  /// Web en.json "debt.saved.oneMonth".
  ///
  /// In en, this message translates to:
  /// **'You save {baseline} − {plan} = {saved}, and finish a month sooner.'**
  String debt_saved_oneMonth(String baseline, String plan, String saved);

  /// Web en.json "debt.saved.plan".
  ///
  /// In en, this message translates to:
  /// **'Your plan: {interest} of interest, gone by {month}.'**
  String debt_saved_plan(String interest, String month);

  /// Web en.json "debt.saved.reason.baseline-never-clears".
  ///
  /// In en, this message translates to:
  /// **'No saving to show: at its own minimum, a debt never clears.'**
  String get debt_saved_reason_baseline_never_clears;

  /// Web en.json "debt.saved.reason.never-clears".
  ///
  /// In en, this message translates to:
  /// **'No saving to show: this plan doesn\'t clear every debt.'**
  String get debt_saved_reason_never_clears;

  /// Web en.json "debt.saved.reason.rate-unknown".
  ///
  /// In en, this message translates to:
  /// **'Add the interest rate to see interest saved.'**
  String get debt_saved_reason_rate_unknown;

  /// Web en.json "debt.saved.sameMonth".
  ///
  /// In en, this message translates to:
  /// **'You save {baseline} − {plan} = {saved}, finishing the same month.'**
  String debt_saved_sameMonth(String baseline, String plan, String saved);

  /// Web en.json "debt.schedule.col.interest".
  ///
  /// In en, this message translates to:
  /// **'Interest'**
  String get debt_schedule_col_interest;

  /// Web en.json "debt.schedule.col.month".
  ///
  /// In en, this message translates to:
  /// **'Month'**
  String get debt_schedule_col_month;

  /// Web en.json "debt.schedule.col.owed".
  ///
  /// In en, this message translates to:
  /// **'Owed after'**
  String get debt_schedule_col_owed;

  /// Web en.json "debt.schedule.col.paid".
  ///
  /// In en, this message translates to:
  /// **'Paid'**
  String get debt_schedule_col_paid;

  /// Web en.json "debt.schedule.col.plannedExtra".
  ///
  /// In en, this message translates to:
  /// **'Planned extra'**
  String get debt_schedule_col_plannedExtra;

  /// Web en.json "debt.schedule.col.principal".
  ///
  /// In en, this message translates to:
  /// **'Principal'**
  String get debt_schedule_col_principal;

  /// Web en.json "debt.schedule.heading".
  ///
  /// In en, this message translates to:
  /// **'Schedule'**
  String get debt_schedule_heading;

  /// Web en.json "debt.schedule.none".
  ///
  /// In en, this message translates to:
  /// **'No schedule: {reason}.'**
  String debt_schedule_none(String reason);

  /// Web en.json "debt.schedule.noteOwn".
  ///
  /// In en, this message translates to:
  /// **'By year, at what this debt pays on its own. An estimate.'**
  String get debt_schedule_noteOwn;

  /// Web en.json "debt.schedule.notePlan".
  ///
  /// In en, this message translates to:
  /// **'Month by month in your plan, by year. An estimate.'**
  String get debt_schedule_notePlan;

  /// Mobile only (l10n/mobile.en.json "debt.schedule.plannedExtraLine").
  ///
  /// In en, this message translates to:
  /// **'Planned extra: {amount}'**
  String debt_schedule_plannedExtraLine(String amount);

  /// Mobile only (l10n/mobile.en.json "debt.schedule.show").
  ///
  /// In en, this message translates to:
  /// **'Show the schedule'**
  String get debt_schedule_show;

  /// Web en.json "debt.schedule.total".
  ///
  /// In en, this message translates to:
  /// **'{interest} of interest in all, gone by {month}.'**
  String debt_schedule_total(String interest, String month);

  /// Web en.json "debt.schedule.year".
  ///
  /// In en, this message translates to:
  /// **'{year}: paid {paid}, of which {interest} interest — {closing} owed at the end'**
  String debt_schedule_year(String year, String paid, String interest, String closing);

  /// Web en.json "debt.selected".
  ///
  /// In en, this message translates to:
  /// **'In use'**
  String get debt_selected;

  /// Web en.json "debt.settledHeading".
  ///
  /// In en, this message translates to:
  /// **'Not in the ladder'**
  String get debt_settledHeading;

  /// Web en.json "debt.source.ENTERED".
  ///
  /// In en, this message translates to:
  /// **'You entered this'**
  String get debt_source_ENTERED;

  /// Web en.json "debt.source.FROM_PLAN".
  ///
  /// In en, this message translates to:
  /// **'From your plan'**
  String get debt_source_FROM_PLAN;

  /// Web en.json "debt.source.SOLVED".
  ///
  /// In en, this message translates to:
  /// **'Estimated'**
  String get debt_source_SOLVED;

  /// Web en.json "debt.source.unknown".
  ///
  /// In en, this message translates to:
  /// **'Source not known'**
  String get debt_source_unknown;

  /// Web en.json "debt.split.ask".
  ///
  /// In en, this message translates to:
  /// **'Your {bill} bill is {unexplained} more than the {minimum} minimum. What is the rest?'**
  String debt_split_ask(String bill, String unexplained, String minimum);

  /// Web en.json "debt.split.askNote".
  ///
  /// In en, this message translates to:
  /// **'Until you say, only the minimum counts toward the loan; the rest is extra.'**
  String get debt_split_askNote;

  /// Web en.json "debt.split.cadence.FORTNIGHTLY".
  ///
  /// In en, this message translates to:
  /// **'Paid every two weeks: 26 payments a year, so two months a year have three.'**
  String get debt_split_cadence_FORTNIGHTLY;

  /// Web en.json "debt.split.cadence.MONTHLY".
  ///
  /// In en, this message translates to:
  /// **'Paid once a month, on the bill\'s date.'**
  String get debt_split_cadence_MONTHLY;

  /// Web en.json "debt.split.cadence.WEEKLY".
  ///
  /// In en, this message translates to:
  /// **'Paid every week: 52 payments a year.'**
  String get debt_split_cadence_WEEKLY;

  /// Web en.json "debt.split.escrow".
  ///
  /// In en, this message translates to:
  /// **'{amount} escrow'**
  String debt_split_escrow(String amount);

  /// Web en.json "debt.split.exceeds".
  ///
  /// In en, this message translates to:
  /// **'Escrow, insurance and fees exceed the {bill} bill, so none counts toward the loan.'**
  String debt_split_exceeds(String bill);

  /// Web en.json "debt.split.extraLine".
  ///
  /// In en, this message translates to:
  /// **'Extra each month: {fromBill} from the bill + {own} on your own.'**
  String debt_split_extraLine(String fromBill, String own);

  /// Web en.json "debt.split.fees".
  ///
  /// In en, this message translates to:
  /// **'{amount} fees'**
  String debt_split_fees(String amount);

  /// Web en.json "debt.split.heading".
  ///
  /// In en, this message translates to:
  /// **'What the bill pays'**
  String get debt_split_heading;

  /// Web en.json "debt.split.insurance".
  ///
  /// In en, this message translates to:
  /// **'{amount} mortgage insurance'**
  String debt_split_insurance(String amount);

  /// Web en.json "debt.split.line".
  ///
  /// In en, this message translates to:
  /// **'{bill} payment: {toward} to the loan ({extra} extra).'**
  String debt_split_line(String bill, String toward, String extra);

  /// Web en.json "debt.split.parts".
  ///
  /// In en, this message translates to:
  /// **'The rest of each payment: {parts}.'**
  String debt_split_parts(String parts);

  /// Web en.json "debt.split.save".
  ///
  /// In en, this message translates to:
  /// **'Save what the bill pays'**
  String get debt_split_save;

  /// Web en.json "debt.strategy.AVALANCHE".
  ///
  /// In en, this message translates to:
  /// **'Highest rate first'**
  String get debt_strategy_AVALANCHE;

  /// Web en.json "debt.strategy.CUSTOM".
  ///
  /// In en, this message translates to:
  /// **'My order'**
  String get debt_strategy_CUSTOM;

  /// Web en.json "debt.strategy.SNOWBALL".
  ///
  /// In en, this message translates to:
  /// **'Smallest first'**
  String get debt_strategy_SNOWBALL;

  /// Web en.json "debt.strategy.unknown".
  ///
  /// In en, this message translates to:
  /// **'Your plan'**
  String get debt_strategy_unknown;

  /// Web en.json "debt.strategyHeading".
  ///
  /// In en, this message translates to:
  /// **'Order of attack'**
  String get debt_strategyHeading;

  /// Web en.json "debt.strategyIs".
  ///
  /// In en, this message translates to:
  /// **'Your plan uses {name}.'**
  String debt_strategyIs(String name);

  /// Web en.json "debt.strategySaved".
  ///
  /// In en, this message translates to:
  /// **'Order of attack saved.'**
  String get debt_strategySaved;

  /// Web en.json "debt.tableCaption".
  ///
  /// In en, this message translates to:
  /// **'Your debts in {strategy} order, with what each pays and when it clears.'**
  String debt_tableCaption(String strategy);

  /// Web en.json "debt.tableCaptionCustom".
  ///
  /// In en, this message translates to:
  /// **'Your debts in your own order, with what each pays and when it clears.'**
  String get debt_tableCaptionCustom;

  /// Web en.json "debt.term.apr".
  ///
  /// In en, this message translates to:
  /// **'Annual rate'**
  String get debt_term_apr;

  /// Web en.json "debt.term.balance".
  ///
  /// In en, this message translates to:
  /// **'Balance now'**
  String get debt_term_balance;

  /// Web en.json "debt.term.minimum".
  ///
  /// In en, this message translates to:
  /// **'Minimum payment'**
  String get debt_term_minimum;

  /// Web en.json "debt.term.monthsLeft".
  ///
  /// In en, this message translates to:
  /// **'Months left'**
  String get debt_term_monthsLeft;

  /// Web en.json "debt.term.neverClears".
  ///
  /// In en, this message translates to:
  /// **'Never, at this payment'**
  String get debt_term_neverClears;

  /// Web en.json "debt.term.noInterestTotal".
  ///
  /// In en, this message translates to:
  /// **'No total — it never clears'**
  String get debt_term_noInterestTotal;

  /// Web en.json "debt.term.noOriginal".
  ///
  /// In en, this message translates to:
  /// **'Not recorded'**
  String get debt_term_noOriginal;

  /// Web en.json "debt.term.noPayment".
  ///
  /// In en, this message translates to:
  /// **'Not set'**
  String get debt_term_noPayment;

  /// Web en.json "debt.term.noValue".
  ///
  /// In en, this message translates to:
  /// **'No answer yet'**
  String get debt_term_noValue;

  /// Web en.json "debt.term.originalBalance".
  ///
  /// In en, this message translates to:
  /// **'What it started at'**
  String get debt_term_originalBalance;

  /// Web en.json "debt.term.payment".
  ///
  /// In en, this message translates to:
  /// **'What you are paying'**
  String get debt_term_payment;

  /// Web en.json "debt.term.totalInterest".
  ///
  /// In en, this message translates to:
  /// **'Interest still to come'**
  String get debt_term_totalInterest;

  /// Web en.json "debt.terms.balanceNeverSolved".
  ///
  /// In en, this message translates to:
  /// **'The balance only changes when you confirm it.'**
  String get debt_terms_balanceNeverSolved;

  /// Web en.json "debt.terms.count".
  ///
  /// In en, this message translates to:
  /// **'{entered} entered · {solved} estimated.'**
  String debt_terms_count(String entered, String solved);

  /// Web en.json "debt.terms.heading".
  ///
  /// In en, this message translates to:
  /// **'Loan terms'**
  String get debt_terms_heading;

  /// Web en.json "debt.terms.help".
  ///
  /// In en, this message translates to:
  /// **'Nightjar Budget works out the fourth of rate, payment and horizon from the other three. Anything marked Estimated is that arithmetic, not a figure you entered. The balance is never worked out this way: it is the one number you read off a statement.'**
  String get debt_terms_help;

  /// Web en.json "debt.terms.promise".
  ///
  /// In en, this message translates to:
  /// **'Enter any three of rate, payment and horizon; the fourth is estimated.'**
  String get debt_terms_promise;

  /// Web en.json "debt.title".
  ///
  /// In en, this message translates to:
  /// **'Debt plan'**
  String get debt_title;

  /// Web en.json "debt.type.CAR_LOAN".
  ///
  /// In en, this message translates to:
  /// **'Car loan'**
  String get debt_type_CAR_LOAN;

  /// Web en.json "debt.type.CREDIT_CARD".
  ///
  /// In en, this message translates to:
  /// **'Credit card'**
  String get debt_type_CREDIT_CARD;

  /// Web en.json "debt.type.LINE_OF_CREDIT".
  ///
  /// In en, this message translates to:
  /// **'Line of credit / overdraft'**
  String get debt_type_LINE_OF_CREDIT;

  /// Web en.json "debt.type.MEDICAL".
  ///
  /// In en, this message translates to:
  /// **'Medical'**
  String get debt_type_MEDICAL;

  /// Web en.json "debt.type.MORTGAGE".
  ///
  /// In en, this message translates to:
  /// **'Mortgage'**
  String get debt_type_MORTGAGE;

  /// Web en.json "debt.type.OTHER".
  ///
  /// In en, this message translates to:
  /// **'Other loan'**
  String get debt_type_OTHER;

  /// Web en.json "debt.type.PERSONAL_LOAN".
  ///
  /// In en, this message translates to:
  /// **'Personal loan'**
  String get debt_type_PERSONAL_LOAN;

  /// Web en.json "debt.type.STUDENT_LOAN".
  ///
  /// In en, this message translates to:
  /// **'Student loan'**
  String get debt_type_STUDENT_LOAN;

  /// Web en.json "debt.type.unknown".
  ///
  /// In en, this message translates to:
  /// **'Debt'**
  String get debt_type_unknown;

  /// Web en.json "debt.updated".
  ///
  /// In en, this message translates to:
  /// **'Terms saved.'**
  String get debt_updated;

  /// Web en.json "debt.useAvalanche".
  ///
  /// In en, this message translates to:
  /// **'Use highest rate first'**
  String get debt_useAvalanche;

  /// Web en.json "debt.whatIf.months".
  ///
  /// In en, this message translates to:
  /// **'An extra {step} a month: debt-free {month}, {months} months sooner.'**
  String debt_whatIf_months(String step, String month, String months);

  /// Web en.json "debt.whatIf.noChange".
  ///
  /// In en, this message translates to:
  /// **'An extra {step} a month doesn\'t move {month}.'**
  String debt_whatIf_noChange(String step, String month);

  /// Web en.json "debt.whatIf.oneMonth".
  ///
  /// In en, this message translates to:
  /// **'An extra {step} a month: debt-free {month}, a month sooner.'**
  String debt_whatIf_oneMonth(String step, String month);

  /// Web en.json "debt.yourOrder".
  ///
  /// In en, this message translates to:
  /// **'My order: debt-free {month}, with {amount} of interest along the way.'**
  String debt_yourOrder(String month, String amount);

  /// Web en.json "debt.yourOrder.noDate".
  ///
  /// In en, this message translates to:
  /// **'My order has no debt-free date, because {reason}.'**
  String debt_yourOrder_noDate(String reason);

  /// Mobile only (l10n/mobile.en.json "deviceLabel.android").
  ///
  /// In en, this message translates to:
  /// **'Phone · Android'**
  String get deviceLabel_android;

  /// Mobile only (l10n/mobile.en.json "deviceLabel.ios").
  ///
  /// In en, this message translates to:
  /// **'iPhone · iOS'**
  String get deviceLabel_ios;

  /// Web en.json "devices.browserOn".
  ///
  /// In en, this message translates to:
  /// **'{browser} on {system}'**
  String devices_browserOn(String browser, String system);

  /// Web en.json "devices.confirmHeading".
  ///
  /// In en, this message translates to:
  /// **'Sign out of this browser?'**
  String get devices_confirmHeading;

  /// Mobile only (l10n/mobile.en.json "devices.confirmHeadingPhone").
  ///
  /// In en, this message translates to:
  /// **'Sign out of this phone?'**
  String get devices_confirmHeadingPhone;

  /// Web en.json "devices.confirmMessage".
  ///
  /// In en, this message translates to:
  /// **'This is the browser you\'re using. You\'ll be signed out.'**
  String get devices_confirmMessage;

  /// Mobile only (l10n/mobile.en.json "devices.confirmMessagePhone").
  ///
  /// In en, this message translates to:
  /// **'This is this phone. You\'ll be signed out and its Nightjar Budget data erased.'**
  String get devices_confirmMessagePhone;

  /// Web en.json "devices.empty".
  ///
  /// In en, this message translates to:
  /// **'Nothing is signed in.'**
  String get devices_empty;

  /// Web en.json "devices.heading".
  ///
  /// In en, this message translates to:
  /// **'Where you are signed in'**
  String get devices_heading;

  /// Web en.json "devices.householdEmpty".
  ///
  /// In en, this message translates to:
  /// **'Nobody else is in the household yet.'**
  String get devices_householdEmpty;

  /// Web en.json "devices.householdHeading".
  ///
  /// In en, this message translates to:
  /// **'Household devices'**
  String get devices_householdHeading;

  /// Web en.json "devices.householdLede".
  ///
  /// In en, this message translates to:
  /// **'Where everyone else is signed in. Signing one out ends it; they can sign in again.'**
  String get devices_householdLede;

  /// Web en.json "devices.kindApp".
  ///
  /// In en, this message translates to:
  /// **'Mobile app'**
  String get devices_kindApp;

  /// Web en.json "devices.kindSession".
  ///
  /// In en, this message translates to:
  /// **'Web browser'**
  String get devices_kindSession;

  /// Web en.json "devices.lastUsed".
  ///
  /// In en, this message translates to:
  /// **'Last used {date}'**
  String devices_lastUsed(String date);

  /// Web en.json "devices.lede".
  ///
  /// In en, this message translates to:
  /// **'Browsers and phones where you\'re signed in. Signing one out ends it at once.'**
  String get devices_lede;

  /// Web en.json "devices.revoked".
  ///
  /// In en, this message translates to:
  /// **'That device has been signed out.'**
  String get devices_revoked;

  /// Web en.json "devices.signOut".
  ///
  /// In en, this message translates to:
  /// **'Sign out'**
  String get devices_signOut;

  /// Web en.json "devices.signOutHere".
  ///
  /// In en, this message translates to:
  /// **'Sign out here'**
  String get devices_signOutHere;

  /// Web en.json "devices.signedInAt".
  ///
  /// In en, this message translates to:
  /// **'Signed in {date}'**
  String devices_signedInAt(String date);

  /// Web en.json "devices.thisDevice".
  ///
  /// In en, this message translates to:
  /// **'This device'**
  String get devices_thisDevice;

  /// Mobile only (l10n/mobile.en.json "devices.thisPhone").
  ///
  /// In en, this message translates to:
  /// **'This phone'**
  String get devices_thisPhone;

  /// Web en.json "devices.title".
  ///
  /// In en, this message translates to:
  /// **'Devices'**
  String get devices_title;

  /// Web en.json "duration.hour".
  ///
  /// In en, this message translates to:
  /// **'1 hour'**
  String get duration_hour;

  /// Web en.json "duration.hours".
  ///
  /// In en, this message translates to:
  /// **'{count} hours'**
  String duration_hours(String count);

  /// Web en.json "duration.minute".
  ///
  /// In en, this message translates to:
  /// **'1 minute'**
  String get duration_minute;

  /// Web en.json "duration.minutes".
  ///
  /// In en, this message translates to:
  /// **'{count} minutes'**
  String duration_minutes(String count);

  /// Web en.json "duration.seconds".
  ///
  /// In en, this message translates to:
  /// **'{count} seconds'**
  String duration_seconds(String count);

  /// Web en.json "envelopes.add".
  ///
  /// In en, this message translates to:
  /// **'Add an envelope'**
  String get envelopes_add;

  /// Web en.json "envelopes.addTitle".
  ///
  /// In en, this message translates to:
  /// **'Add an envelope'**
  String get envelopes_addTitle;

  /// Web en.json "envelopes.amount".
  ///
  /// In en, this message translates to:
  /// **'Amount'**
  String get envelopes_amount;

  /// Web en.json "envelopes.amountHint".
  ///
  /// In en, this message translates to:
  /// **'In {currency}.'**
  String envelopes_amountHint(String currency);

  /// Web en.json "envelopes.applyTo".
  ///
  /// In en, this message translates to:
  /// **'Change which months?'**
  String get envelopes_applyTo;

  /// Web en.json "envelopes.applyTo.THIS_AND_LATER".
  ///
  /// In en, this message translates to:
  /// **'This month and later'**
  String get envelopes_applyTo_THIS_AND_LATER;

  /// Web en.json "envelopes.applyTo.THIS_MONTH".
  ///
  /// In en, this message translates to:
  /// **'This month only'**
  String get envelopes_applyTo_THIS_MONTH;

  /// Web en.json "envelopes.archive".
  ///
  /// In en, this message translates to:
  /// **'Archive'**
  String get envelopes_archive;

  /// Web en.json "envelopes.archiveHeading".
  ///
  /// In en, this message translates to:
  /// **'Archive {name}?'**
  String envelopes_archiveHeading(String name);

  /// Web en.json "envelopes.archiveMessage".
  ///
  /// In en, this message translates to:
  /// **'Takes no new entries and leaves this month\'s list. Entries are kept. Restorable.'**
  String get envelopes_archiveMessage;

  /// Web en.json "envelopes.archived".
  ///
  /// In en, this message translates to:
  /// **'Envelope archived.'**
  String get envelopes_archived;

  /// Web en.json "envelopes.archivedHeading".
  ///
  /// In en, this message translates to:
  /// **'Archived envelopes'**
  String get envelopes_archivedHeading;

  /// Web en.json "envelopes.archivedNote".
  ///
  /// In en, this message translates to:
  /// **'No new entries; what you logged is kept.'**
  String get envelopes_archivedNote;

  /// Web en.json "envelopes.category".
  ///
  /// In en, this message translates to:
  /// **'Category'**
  String get envelopes_category;

  /// Web en.json "envelopes.created".
  ///
  /// In en, this message translates to:
  /// **'Envelope added.'**
  String get envelopes_created;

  /// Web en.json "envelopes.date".
  ///
  /// In en, this message translates to:
  /// **'Date'**
  String get envelopes_date;

  /// Web en.json "envelopes.deleteEntryHeading".
  ///
  /// In en, this message translates to:
  /// **'Remove this entry?'**
  String get envelopes_deleteEntryHeading;

  /// Web en.json "envelopes.deleteEntryMessage".
  ///
  /// In en, this message translates to:
  /// **'The amount goes back to {name}. A transaction it came from stays.'**
  String envelopes_deleteEntryMessage(String name);

  /// Web en.json "envelopes.deleteHeading".
  ///
  /// In en, this message translates to:
  /// **'Delete {name}?'**
  String envelopes_deleteHeading(String name);

  /// Web en.json "envelopes.deleteMessage".
  ///
  /// In en, this message translates to:
  /// **'Its {count} entries go too. Transactions stay. This can\'t be undone.'**
  String envelopes_deleteMessage(String count);

  /// Web en.json "envelopes.deleteRecordedEntryMessage".
  ///
  /// In en, this message translates to:
  /// **'The amount goes back to {name}; the transaction it recorded in {account} is deleted.'**
  String envelopes_deleteRecordedEntryMessage(String name, String account);

  /// Web en.json "envelopes.deleted".
  ///
  /// In en, this message translates to:
  /// **'Envelope deleted.'**
  String get envelopes_deleted;

  /// Web en.json "envelopes.editEntryTitle".
  ///
  /// In en, this message translates to:
  /// **'Edit this entry'**
  String get envelopes_editEntryTitle;

  /// Web en.json "envelopes.editTitle".
  ///
  /// In en, this message translates to:
  /// **'Edit envelope'**
  String get envelopes_editTitle;

  /// Web en.json "envelopes.entryDeleted".
  ///
  /// In en, this message translates to:
  /// **'Entry removed.'**
  String get envelopes_entryDeleted;

  /// Web en.json "envelopes.entryUpdated".
  ///
  /// In en, this message translates to:
  /// **'Entry saved.'**
  String get envelopes_entryUpdated;

  /// Web en.json "envelopes.hideArchived".
  ///
  /// In en, this message translates to:
  /// **'Hide {count} archived'**
  String envelopes_hideArchived(String count);

  /// Web en.json "envelopes.left".
  ///
  /// In en, this message translates to:
  /// **'left'**
  String get envelopes_left;

  /// Web en.json "envelopes.logEmpty".
  ///
  /// In en, this message translates to:
  /// **'Nothing logged against this envelope yet.'**
  String get envelopes_logEmpty;

  /// Web en.json "envelopes.logIt".
  ///
  /// In en, this message translates to:
  /// **'Log it'**
  String get envelopes_logIt;

  /// Web en.json "envelopes.logSpend".
  ///
  /// In en, this message translates to:
  /// **'Log spend'**
  String get envelopes_logSpend;

  /// Web en.json "envelopes.logTitle".
  ///
  /// In en, this message translates to:
  /// **'Log spend in {envelope}'**
  String envelopes_logTitle(String envelope);

  /// Web en.json "envelopes.logged".
  ///
  /// In en, this message translates to:
  /// **'Logged.'**
  String get envelopes_logged;

  /// Web en.json "envelopes.month".
  ///
  /// In en, this message translates to:
  /// **'Month'**
  String get envelopes_month;

  /// Web en.json "envelopes.monthFixedHint".
  ///
  /// In en, this message translates to:
  /// **'An envelope stays in its month. Make a new one for another month.'**
  String get envelopes_monthFixedHint;

  /// Web en.json "envelopes.name".
  ///
  /// In en, this message translates to:
  /// **'Name'**
  String get envelopes_name;

  /// Web en.json "envelopes.nameHint".
  ///
  /// In en, this message translates to:
  /// **'Keep them narrow: “Groceries” and “Eating out” are two envelopes.'**
  String get envelopes_nameHint;

  /// Web en.json "envelopes.nextMonth".
  ///
  /// In en, this message translates to:
  /// **'Next month'**
  String get envelopes_nextMonth;

  /// Web en.json "envelopes.noCategory".
  ///
  /// In en, this message translates to:
  /// **'No category'**
  String get envelopes_noCategory;

  /// Web en.json "envelopes.note".
  ///
  /// In en, this message translates to:
  /// **'Note'**
  String get envelopes_note;

  /// Web en.json "envelopes.offerAction".
  ///
  /// In en, this message translates to:
  /// **'Repeat {name} every month'**
  String envelopes_offerAction(String name);

  /// Web en.json "envelopes.offerBody".
  ///
  /// In en, this message translates to:
  /// **'Last month had these envelopes, and {month} has none like them yet.'**
  String envelopes_offerBody(String month);

  /// Web en.json "envelopes.offerHeading".
  ///
  /// In en, this message translates to:
  /// **'Repeat this every month?'**
  String get envelopes_offerHeading;

  /// Web en.json "envelopes.optional".
  ///
  /// In en, this message translates to:
  /// **'Optional.'**
  String get envelopes_optional;

  /// Web en.json "envelopes.paidFromFixed".
  ///
  /// In en, this message translates to:
  /// **'Paid from {account}. To change that, delete this entry and log it again.'**
  String envelopes_paidFromFixed(String account);

  /// Web en.json "envelopes.paidWith".
  ///
  /// In en, this message translates to:
  /// **'Paid with'**
  String get envelopes_paidWith;

  /// Web en.json "envelopes.paidWithHint".
  ///
  /// In en, this message translates to:
  /// **'Records the spending in that account too. Choose Not from an account for cash.'**
  String get envelopes_paidWithHint;

  /// Web en.json "envelopes.payee".
  ///
  /// In en, this message translates to:
  /// **'Who it was with'**
  String get envelopes_payee;

  /// Web en.json "envelopes.previousMonth".
  ///
  /// In en, this message translates to:
  /// **'Previous month'**
  String get envelopes_previousMonth;

  /// Web en.json "envelopes.repeated".
  ///
  /// In en, this message translates to:
  /// **'It repeats every month now.'**
  String get envelopes_repeated;

  /// Web en.json "envelopes.repeats".
  ///
  /// In en, this message translates to:
  /// **'Repeats every month'**
  String get envelopes_repeats;

  /// Web en.json "envelopes.repeatsHint".
  ///
  /// In en, this message translates to:
  /// **'Each month gets a copy with the same name, category and amount.'**
  String get envelopes_repeatsHint;

  /// Web en.json "envelopes.repeatsUntil".
  ///
  /// In en, this message translates to:
  /// **'Repeats until {month}'**
  String envelopes_repeatsUntil(String month);

  /// Web en.json "envelopes.showArchived".
  ///
  /// In en, this message translates to:
  /// **'Show {count} archived'**
  String envelopes_showArchived(String count);

  /// Web en.json "envelopes.source.MANUAL".
  ///
  /// In en, this message translates to:
  /// **'Typed'**
  String get envelopes_source_MANUAL;

  /// Web en.json "envelopes.source.SYNCED".
  ///
  /// In en, this message translates to:
  /// **'From a transaction'**
  String get envelopes_source_SYNCED;

  /// Web en.json "envelopes.source.unknown".
  ///
  /// In en, this message translates to:
  /// **'Other'**
  String get envelopes_source_unknown;

  /// Web en.json "envelopes.stopFrom".
  ///
  /// In en, this message translates to:
  /// **'First month without it'**
  String get envelopes_stopFrom;

  /// Web en.json "envelopes.stopHint".
  ///
  /// In en, this message translates to:
  /// **'Earlier months keep it. Later copies are removed unless they have spending.'**
  String get envelopes_stopHint;

  /// Web en.json "envelopes.stopRepeating".
  ///
  /// In en, this message translates to:
  /// **'Stop repeating'**
  String get envelopes_stopRepeating;

  /// Web en.json "envelopes.stopTitle".
  ///
  /// In en, this message translates to:
  /// **'Stop repeating {name}?'**
  String envelopes_stopTitle(String name);

  /// Web en.json "envelopes.stopped".
  ///
  /// In en, this message translates to:
  /// **'It no longer repeats.'**
  String get envelopes_stopped;

  /// Web en.json "envelopes.thisMonth".
  ///
  /// In en, this message translates to:
  /// **'This month'**
  String get envelopes_thisMonth;

  /// Web en.json "envelopes.unarchive".
  ///
  /// In en, this message translates to:
  /// **'Restore'**
  String get envelopes_unarchive;

  /// Web en.json "envelopes.unarchived".
  ///
  /// In en, this message translates to:
  /// **'Envelope restored.'**
  String get envelopes_unarchived;

  /// Web en.json "envelopes.updated".
  ///
  /// In en, this message translates to:
  /// **'Envelope saved.'**
  String get envelopes_updated;

  /// Web en.json "error.account-archived".
  ///
  /// In en, this message translates to:
  /// **'That account is archived. Restore it to record anything new.'**
  String get error_account_archived;

  /// Web en.json "error.account-currency-immutable".
  ///
  /// In en, this message translates to:
  /// **'Currency can\'t change once an account has transactions.'**
  String get error_account_currency_immutable;

  /// Web en.json "error.account-has-cash-back".
  ///
  /// In en, this message translates to:
  /// **'This card has cash back recorded, so it stays a card. Undo its cash back first.'**
  String get error_account_has_cash_back;

  /// Web en.json "error.account-not-empty".
  ///
  /// In en, this message translates to:
  /// **'This account has transactions, so it can\'t be deleted. Archive it instead.'**
  String get error_account_not_empty;

  /// Web en.json "error.account-saves-for-a-bill".
  ///
  /// In en, this message translates to:
  /// **'A bill saves up in this account. Switch that off first.'**
  String get error_account_saves_for_a_bill;

  /// Web en.json "error.asset-already-sold".
  ///
  /// In en, this message translates to:
  /// **'This is already sold. Undo the sale first.'**
  String get error_asset_already_sold;

  /// Web en.json "error.asset-debt-taken".
  ///
  /// In en, this message translates to:
  /// **'That debt already secures another asset. A debt can secure one asset.'**
  String get error_asset_debt_taken;

  /// Web en.json "error.asset-limit-reached".
  ///
  /// In en, this message translates to:
  /// **'This household has as many assets, or this asset as many values, as one household can hold. Delete one first.'**
  String get error_asset_limit_reached;

  /// Web en.json "error.asset-not-sold".
  ///
  /// In en, this message translates to:
  /// **'This isn\'t sold, so there\'s no sale to undo.'**
  String get error_asset_not_sold;

  /// Web en.json "error.asset-purchase-settled".
  ///
  /// In en, this message translates to:
  /// **'The payment is matched to your bank, so it can\'t be undone here.'**
  String get error_asset_purchase_settled;

  /// Web en.json "error.asset-sale-settled".
  ///
  /// In en, this message translates to:
  /// **'The deposit is matched to your bank, so it can\'t be undone here.'**
  String get error_asset_sale_settled;

  /// Web en.json "error.asset-value-entries-not-for-metals".
  ///
  /// In en, this message translates to:
  /// **'Metals have no typed values. Open the holding to sell it or add more.'**
  String get error_asset_value_entries_not_for_metals;

  /// Web en.json "error.asset-value-estimated".
  ///
  /// In en, this message translates to:
  /// **'This is an estimate from the house price index. Stop following the index first.'**
  String get error_asset_value_estimated;

  /// Web en.json "error.asset-value-last".
  ///
  /// In en, this message translates to:
  /// **'An asset keeps at least one value, so this one can\'t be deleted.'**
  String get error_asset_value_last;

  /// Web en.json "error.authentication-failed".
  ///
  /// In en, this message translates to:
  /// **'The email address or password is not right.'**
  String get error_authentication_failed;

  /// Web en.json "error.balance-already-matches".
  ///
  /// In en, this message translates to:
  /// **'The balance already matches. Nothing was changed.'**
  String get error_balance_already_matches;

  /// Web en.json "error.balance-correction-fixed".
  ///
  /// In en, this message translates to:
  /// **'A balance correction can\'t be changed. Delete it and correct again.'**
  String get error_balance_correction_fixed;

  /// Web en.json "error.balance-out-of-range".
  ///
  /// In en, this message translates to:
  /// **'That balance is too large to record.'**
  String get error_balance_out_of_range;

  /// Web en.json "error.bank-connections-no-key".
  ///
  /// In en, this message translates to:
  /// **'Bank connections need the server’s key first. The server’s log says why it has none.'**
  String get error_bank_connections_no_key;

  /// Web en.json "error.bank-connections-off".
  ///
  /// In en, this message translates to:
  /// **'Bank connections are turned off on this server.'**
  String get error_bank_connections_off;

  /// Web en.json "error.bill-fund-moved".
  ///
  /// In en, this message translates to:
  /// **'Undo the move from savings first.'**
  String get error_bill_fund_moved;

  /// Web en.json "error.bill-inactive".
  ///
  /// In en, this message translates to:
  /// **'This bill is retired. Restore it to record anything new; what\'s recorded is kept.'**
  String get error_bill_inactive;

  /// Web en.json "error.bill-name-taken".
  ///
  /// In en, this message translates to:
  /// **'You already have a bill with that name.'**
  String get error_bill_name_taken;

  /// Web en.json "error.bill-not-saving-up".
  ///
  /// In en, this message translates to:
  /// **'This bill isn\'t saving up.'**
  String get error_bill_not_saving_up;

  /// Web en.json "error.bill-paid-from-savings".
  ///
  /// In en, this message translates to:
  /// **'It was paid from savings, so nothing needs moving.'**
  String get error_bill_paid_from_savings;

  /// Web en.json "error.bill-paid-needs-transaction".
  ///
  /// In en, this message translates to:
  /// **'Marking a bill paid needs a payment. Pick an account or a transaction.'**
  String get error_bill_paid_needs_transaction;

  /// Web en.json "error.bill-payment-linked".
  ///
  /// In en, this message translates to:
  /// **'Linked to a transaction that isn\'t only this bill\'s. Mark the bill due, then record again.'**
  String get error_bill_payment_linked;

  /// Web en.json "error.bill-payment-transaction-linked".
  ///
  /// In en, this message translates to:
  /// **'This payment is matched to your bank, so it can\'t be undone here.'**
  String get error_bill_payment_transaction_linked;

  /// Web en.json "error.calendar-feeds-off".
  ///
  /// In en, this message translates to:
  /// **'Calendar links aren’t turned on for this server.'**
  String get error_calendar_feeds_off;

  /// Web en.json "error.card-has-debt".
  ///
  /// In en, this message translates to:
  /// **'A debt in your plan already tracks this card. Remove it first to avoid double counting.'**
  String get error_card_has_debt;

  /// Web en.json "error.card-in-debt-plan".
  ///
  /// In en, this message translates to:
  /// **'This card is already in your debt plan.'**
  String get error_card_in_debt_plan;

  /// Web en.json "error.card-item-paid".
  ///
  /// In en, this message translates to:
  /// **'A payment has already paid this. Undo the payment on the card\'s page first.'**
  String get error_card_item_paid;

  /// Web en.json "error.card-payment-allocated".
  ///
  /// In en, this message translates to:
  /// **'This payment has paid items on a card. Undo it on the card\'s page instead.'**
  String get error_card_payment_allocated;

  /// Web en.json "error.card-payment-allocated.paid-since".
  ///
  /// In en, this message translates to:
  /// **'Undo the later card payment first, then split this one.'**
  String get error_card_payment_allocated_paid_since;

  /// Web en.json "error.card-payment-has-effects".
  ///
  /// In en, this message translates to:
  /// **'This card payment already updated your plan or a bill. Undo it on the card\'s page first.'**
  String get error_card_payment_has_effects;

  /// Web en.json "error.cash-back-transaction-linked".
  ///
  /// In en, this message translates to:
  /// **'This cash back is matched to your bank, so it can\'t be undone here.'**
  String get error_cash_back_transaction_linked;

  /// Web en.json "error.charge-rule-limit-reached".
  ///
  /// In en, this message translates to:
  /// **'This household has as many bill mappings as it can hold. Unmap one on Budget first.'**
  String get error_charge_rule_limit_reached;

  /// Web en.json "error.check-in-completed".
  ///
  /// In en, this message translates to:
  /// **'This check-in is already done. A finished check-in can\'t be changed.'**
  String get error_check_in_completed;

  /// Web en.json "error.check-in-draft-open".
  ///
  /// In en, this message translates to:
  /// **'There\'s already an unfinished check-in for another week. Finish or discard it first.'**
  String get error_check_in_draft_open;

  /// Web en.json "error.check-in-incomplete".
  ///
  /// In en, this message translates to:
  /// **'Choose where this week\'s surplus goes before you finish.'**
  String get error_check_in_incomplete;

  /// Web en.json "error.check-in-stale".
  ///
  /// In en, this message translates to:
  /// **'Something changed, so nothing was recorded. Review the week and finish again.'**
  String get error_check_in_stale;

  /// Web en.json "error.check-in-week-out-of-range".
  ///
  /// In en, this message translates to:
  /// **'That week is too far back or too far ahead for a check-in.'**
  String get error_check_in_week_out_of_range;

  /// Web en.json "error.conflict".
  ///
  /// In en, this message translates to:
  /// **'That conflicts with a change made elsewhere. Reload the page and try again.'**
  String get error_conflict;

  /// Web en.json "error.csrf-token-required".
  ///
  /// In en, this message translates to:
  /// **'Your session could not be verified. Reload the page and try again.'**
  String get error_csrf_token_required;

  /// Web en.json "error.current-password-incorrect".
  ///
  /// In en, this message translates to:
  /// **'The current password is not right.'**
  String get error_current_password_incorrect;

  /// Web en.json "error.debt-already-paid-this-month".
  ///
  /// In en, this message translates to:
  /// **'This debt\'s bill already recorded the payment for that date.'**
  String get error_debt_already_paid_this_month;

  /// Web en.json "error.debt-archived".
  ///
  /// In en, this message translates to:
  /// **'This debt is archived. Put it back first.'**
  String get error_debt_archived;

  /// Web en.json "error.debt-balance-from-account".
  ///
  /// In en, this message translates to:
  /// **'A card\'s balance comes from its transactions. Pay or log interest on the card\'s page.'**
  String get error_debt_balance_from_account;

  /// Web en.json "error.debt-follows-card".
  ///
  /// In en, this message translates to:
  /// **'This debt and the card debt that took it over can\'t both be in the plan.'**
  String get error_debt_follows_card;

  /// Web en.json "error.debt-paid-off".
  ///
  /// In en, this message translates to:
  /// **'This debt is paid off, so its terms can\'t be changed.'**
  String get error_debt_paid_off;

  /// Web en.json "error.debt-payment-from-card".
  ///
  /// In en, this message translates to:
  /// **'A card payment logged this. Undo the card payment on the card\'s page.'**
  String get error_debt_payment_from_card;

  /// Web en.json "error.debt-payment-transaction-linked".
  ///
  /// In en, this message translates to:
  /// **'This payment\'s transaction is matched to your bank, so it can\'t change here.'**
  String get error_debt_payment_transaction_linked;

  /// Web en.json "error.deposit-not-replaceable".
  ///
  /// In en, this message translates to:
  /// **'That deposit can\'t be replaced. Delete it in Transactions first.'**
  String get error_deposit_not_replaceable;

  /// Web en.json "error.envelope-entry-transaction-linked".
  ///
  /// In en, this message translates to:
  /// **'This entry is matched to your bank, so it can\'t be removed here.'**
  String get error_envelope_entry_transaction_linked;

  /// Web en.json "error.envelope-limit-reached".
  ///
  /// In en, this message translates to:
  /// **'As many envelopes repeat every month as a household can hold. Stop one repeating first.'**
  String get error_envelope_limit_reached;

  /// Web en.json "error.envelope-missing-in-month".
  ///
  /// In en, this message translates to:
  /// **'{envelope} has no envelope in {month}. Take this out of it first, or add one.'**
  String error_envelope_missing_in_month(String envelope, String month);

  /// Web en.json "error.envelope-period-past".
  ///
  /// In en, this message translates to:
  /// **'A repeat can only stop from this month on. Earlier months keep their envelope.'**
  String get error_envelope_period_past;

  /// Web en.json "error.forbidden".
  ///
  /// In en, this message translates to:
  /// **'You do not have permission to do that.'**
  String get error_forbidden;

  /// Web en.json "error.generic".
  ///
  /// In en, this message translates to:
  /// **'Something went wrong on our side. Try again in a moment.'**
  String get error_generic;

  /// Web en.json "error.goal-archived".
  ///
  /// In en, this message translates to:
  /// **'This goal is archived. Restore it to set money aside or change its plan.'**
  String get error_goal_archived;

  /// Web en.json "error.goal-contribution-transaction-linked".
  ///
  /// In en, this message translates to:
  /// **'This withdrawal\'s transaction is matched to your bank, so it can\'t be removed here.'**
  String get error_goal_contribution_transaction_linked;

  /// Web en.json "error.goal-currency-mismatch".
  ///
  /// In en, this message translates to:
  /// **'That account is in a different currency from this goal, so it cannot hold it.'**
  String get error_goal_currency_mismatch;

  /// Web en.json "error.goal-limit-reached".
  ///
  /// In en, this message translates to:
  /// **'This household has reached its limit of goals or goal records. Archive or delete one.'**
  String get error_goal_limit_reached;

  /// Web en.json "error.goal-name-taken".
  ///
  /// In en, this message translates to:
  /// **'You already have a goal with this name. Choose a different one.'**
  String get error_goal_name_taken;

  /// Web en.json "error.goal-plan-period-past".
  ///
  /// In en, this message translates to:
  /// **'Plans change from this month on. To fix a past month, edit what was set aside then.'**
  String get error_goal_plan_period_past;

  /// Web en.json "error.goal-plan-period-too-far".
  ///
  /// In en, this message translates to:
  /// **'The plan can only change up to two years ahead. Choose an earlier month.'**
  String get error_goal_plan_period_too_far;

  /// Web en.json "error.house-price-index-no-data".
  ///
  /// In en, this message translates to:
  /// **'The index has no figures for this area that far back. Try the state, or a later value.'**
  String get error_house_price_index_no_data;

  /// Web en.json "error.house-price-index-not-newest".
  ///
  /// In en, this message translates to:
  /// **'A newer value is already recorded. Start from that one, or delete it first.'**
  String get error_house_price_index_not_newest;

  /// Web en.json "error.house-price-index-off".
  ///
  /// In en, this message translates to:
  /// **'The house price index is switched off on this server. Ask your administrator.'**
  String get error_house_price_index_off;

  /// Web en.json "error.idempotency-body-too-large".
  ///
  /// In en, this message translates to:
  /// **'That is too large to send safely. Nothing has been saved.'**
  String get error_idempotency_body_too_large;

  /// Web en.json "error.idempotency-key-invalid".
  ///
  /// In en, this message translates to:
  /// **'This could not be sent safely. Reload the page and try again.'**
  String get error_idempotency_key_invalid;

  /// Web en.json "error.idempotency-key-reused".
  ///
  /// In en, this message translates to:
  /// **'That was already sent with different details. Nothing has been changed — start again.'**
  String get error_idempotency_key_reused;

  /// Web en.json "error.import-content-encoding-refused".
  ///
  /// In en, this message translates to:
  /// **'That upload was compressed on the way, which Nightjar Budget doesn\'t accept. Reload the page and try again.'**
  String get error_import_content_encoding_refused;

  /// Web en.json "error.import-currency-mismatch".
  ///
  /// In en, this message translates to:
  /// **'That statement is in a different currency from the account you chose.'**
  String get error_import_currency_mismatch;

  /// Web en.json "error.import-encoding-unsupported".
  ///
  /// In en, this message translates to:
  /// **'Nightjar Budget can\'t read that character set. Choose another one.'**
  String get error_import_encoding_unsupported;

  /// Web en.json "error.import-file-empty".
  ///
  /// In en, this message translates to:
  /// **'That file is empty.'**
  String get error_import_file_empty;

  /// Web en.json "error.import-file-malformed".
  ///
  /// In en, this message translates to:
  /// **'That file can\'t be read as a bank statement.'**
  String get error_import_file_malformed;

  /// Web en.json "error.import-file-malformed.binary".
  ///
  /// In en, this message translates to:
  /// **'That file isn\'t text. Check you chose the statement your bank exported, not a spreadsheet or a PDF.'**
  String get error_import_file_malformed_binary;

  /// Web en.json "error.import-file-malformed.compressed".
  ///
  /// In en, this message translates to:
  /// **'That file is compressed. Unzip it and choose the statement inside.'**
  String get error_import_file_malformed_compressed;

  /// Web en.json "error.import-file-malformed.dtd".
  ///
  /// In en, this message translates to:
  /// **'That file contains a document type declaration. Bank statements don\'t need one, and Nightjar Budget doesn\'t read them.'**
  String get error_import_file_malformed_dtd;

  /// Web en.json "error.import-file-malformed.element-too-long".
  ///
  /// In en, this message translates to:
  /// **'One value in that file is far longer than a statement\'s.'**
  String get error_import_file_malformed_element_too_long;

  /// Web en.json "error.import-file-malformed.encrypted".
  ///
  /// In en, this message translates to:
  /// **'That file is password-protected. Export it again without a password.'**
  String get error_import_file_malformed_encrypted;

  /// Web en.json "error.import-file-malformed.header".
  ///
  /// In en, this message translates to:
  /// **'The start of that file isn\'t a valid OFX header.'**
  String get error_import_file_malformed_header;

  /// Web en.json "error.import-file-malformed.line-too-long".
  ///
  /// In en, this message translates to:
  /// **'One line in that file is far longer than a statement\'s.'**
  String get error_import_file_malformed_line_too_long;

  /// Web en.json "error.import-file-malformed.not-a-statement".
  ///
  /// In en, this message translates to:
  /// **'That file doesn\'t contain a statement Nightjar Budget can read.'**
  String get error_import_file_malformed_not_a_statement;

  /// Web en.json "error.import-file-malformed.too-deep".
  ///
  /// In en, this message translates to:
  /// **'That file is nested more deeply than any bank statement.'**
  String get error_import_file_malformed_too_deep;

  /// Web en.json "error.import-file-malformed.too-many-columns".
  ///
  /// In en, this message translates to:
  /// **'That file has more columns than any statement Nightjar Budget reads.'**
  String get error_import_file_malformed_too_many_columns;

  /// Web en.json "error.import-file-malformed.too-many-elements".
  ///
  /// In en, this message translates to:
  /// **'That file has more parts than any statement Nightjar Budget reads.'**
  String get error_import_file_malformed_too_many_elements;

  /// Web en.json "error.import-file-malformed.unclosed-quote".
  ///
  /// In en, this message translates to:
  /// **'That file has a quote that\'s never closed, so its columns can\'t be read.'**
  String get error_import_file_malformed_unclosed_quote;

  /// Web en.json "error.import-file-too-complex".
  ///
  /// In en, this message translates to:
  /// **'That file took too long to read. Export a shorter date range and try again.'**
  String get error_import_file_too_complex;

  /// Web en.json "error.import-file-too-large".
  ///
  /// In en, this message translates to:
  /// **'That file is larger than Nightjar Budget reads at once (5 MB). Export a shorter date range and import it in parts. If the file is smaller than that, the server in front of Nightjar Budget has a lower limit; ask whoever runs it.'**
  String get error_import_file_too_large;

  /// Web en.json "error.import-format-mismatch".
  ///
  /// In en, this message translates to:
  /// **'That file isn\'t in the format you chose. Check the Format setting.'**
  String get error_import_format_mismatch;

  /// Web en.json "error.import-multiple-accounts".
  ///
  /// In en, this message translates to:
  /// **'That file holds statements for more than one account. Export one account at a time.'**
  String get error_import_multiple_accounts;

  /// Web en.json "error.import-preview-stale".
  ///
  /// In en, this message translates to:
  /// **'Your ledger changed since the preview, so nothing was imported. Preview the file again.'**
  String get error_import_preview_stale;

  /// Web en.json "error.import-too-many-rows".
  ///
  /// In en, this message translates to:
  /// **'That file has more than 10,000 transactions, the most Nightjar Budget reads at once. Export a shorter date range and import it in parts.'**
  String get error_import_too_many_rows;

  /// Web en.json "error.income-deposit-linked".
  ///
  /// In en, this message translates to:
  /// **'This deposit is matched to your bank or linked elsewhere, so it can\'t change here.'**
  String get error_income_deposit_linked;

  /// Web en.json "error.income-name-taken".
  ///
  /// In en, this message translates to:
  /// **'You already have an income source with that name.'**
  String get error_income_name_taken;

  /// Web en.json "error.income-pay-kind-required".
  ///
  /// In en, this message translates to:
  /// **'That pay is hourly, so a single amount can\'t replace it. Nothing was saved.'**
  String get error_income_pay_kind_required;

  /// Web en.json "error.income-receipt-outside-dates".
  ///
  /// In en, this message translates to:
  /// **'A received paycheck falls outside those dates. Undo it first.'**
  String get error_income_receipt_outside_dates;

  /// Web en.json "error.internal-error".
  ///
  /// In en, this message translates to:
  /// **'Something went wrong on our side. Try again in a moment.'**
  String get error_internal_error;

  /// Web en.json "error.investment-bank-valued".
  ///
  /// In en, this message translates to:
  /// **'Your bank sets this investment’s value while it’s linked.'**
  String get error_investment_bank_valued;

  /// Web en.json "error.investment-move-already-filed".
  ///
  /// In en, this message translates to:
  /// **'Your bank\'s row from {date} is already filed here.'**
  String error_investment_move_already_filed(String date);

  /// Web en.json "error.investment-move-settled".
  ///
  /// In en, this message translates to:
  /// **'This is matched to your bank, so undo isn\'t possible here. Delete it in Transactions.'**
  String get error_investment_move_settled;

  /// Web en.json "error.investment-position-exists".
  ///
  /// In en, this message translates to:
  /// **'This investment already holds that.'**
  String get error_investment_position_exists;

  /// Web en.json "error.investment-quantity-negative".
  ///
  /// In en, this message translates to:
  /// **'You’d hold less than zero on {date}. Check the dates and amounts.'**
  String error_investment_quantity_negative(String date);

  /// Web en.json "error.investment-quantity-negative.short".
  ///
  /// In en, this message translates to:
  /// **'You’d be {short} short on {date}. Check the dates and amounts.'**
  String error_investment_quantity_negative_short(String short, String date);

  /// Web en.json "error.investment-value-too-large".
  ///
  /// In en, this message translates to:
  /// **'That would make this investment worth more than a trillion.'**
  String get error_investment_value_too_large;

  /// Web en.json "error.invitation-refused".
  ///
  /// In en, this message translates to:
  /// **'An invitation could not be created for that email address.'**
  String get error_invitation_refused;

  /// Web en.json "error.invitation-requires-sign-out".
  ///
  /// In en, this message translates to:
  /// **'You are signed in. Sign out before accepting an invitation.'**
  String get error_invitation_requires_sign_out;

  /// Web en.json "error.invitation-unusable".
  ///
  /// In en, this message translates to:
  /// **'This invitation can\'t be used: expired, used, or cancelled. Ask for a new one.'**
  String get error_invitation_unusable;

  /// Web en.json "error.last-owner".
  ///
  /// In en, this message translates to:
  /// **'A household must keep at least one owner. Make someone else an owner first.'**
  String get error_last_owner;

  /// Web en.json "error.malformed-request".
  ///
  /// In en, this message translates to:
  /// **'That request could not be understood. Reload the page and try again.'**
  String get error_malformed_request;

  /// Web en.json "error.metal-prices-off".
  ///
  /// In en, this message translates to:
  /// **'Live metal prices are switched off on this server. Type a value instead, or ask your administrator to turn them on.'**
  String get error_metal_prices_off;

  /// Web en.json "error.metal-quantity-negative".
  ///
  /// In en, this message translates to:
  /// **'You\'d hold less than zero on {date}. Check the dates and weights.'**
  String error_metal_quantity_negative(String date);

  /// Web en.json "error.metal-quantity-negative.short".
  ///
  /// In en, this message translates to:
  /// **'You\'d be {short} short on {date}. Check the dates and weights.'**
  String error_metal_quantity_negative_short(String short, String date);

  /// Web en.json "error.network".
  ///
  /// In en, this message translates to:
  /// **'Nightjar Budget couldn\'t be reached. Check the server and your connection, then retry.'**
  String get error_network;

  /// Web en.json "error.not-a-member".
  ///
  /// In en, this message translates to:
  /// **'You are not a member of this household.'**
  String get error_not_a_member;

  /// Web en.json "error.not-authenticated".
  ///
  /// In en, this message translates to:
  /// **'You are not signed in. Sign in and try again.'**
  String get error_not_authenticated;

  /// Web en.json "error.not-found".
  ///
  /// In en, this message translates to:
  /// **'That could not be found. It may have been removed.'**
  String get error_not_found;

  /// Web en.json "error.not-instance-admin".
  ///
  /// In en, this message translates to:
  /// **'Only the instance administrator can do that.'**
  String get error_not_instance_admin;

  /// Web en.json "error.notification-destination-invalid".
  ///
  /// In en, this message translates to:
  /// **'That address isn’t accepted. Check it, or ask your administrator to allow it.'**
  String get error_notification_destination_invalid;

  /// Web en.json "error.notification-destination-missing".
  ///
  /// In en, this message translates to:
  /// **'Save where to send notifications first.'**
  String get error_notification_destination_missing;

  /// Web en.json "error.notification-token-host-changed".
  ///
  /// In en, this message translates to:
  /// **'A saved token is kept only for the same server. Type it again.'**
  String get error_notification_token_host_changed;

  /// Web en.json "error.notifications-no-key".
  ///
  /// In en, this message translates to:
  /// **'Notifications need the server\'s key first.'**
  String get error_notifications_no_key;

  /// Web en.json "error.notifications-off".
  ///
  /// In en, this message translates to:
  /// **'Notifications are turned off on this server.'**
  String get error_notifications_off;

  /// Web en.json "error.one-time-already-settled".
  ///
  /// In en, this message translates to:
  /// **'This one-time item is already received or paid. Undo that first.'**
  String get error_one_time_already_settled;

  /// Web en.json "error.own-role-unchangeable".
  ///
  /// In en, this message translates to:
  /// **'Nobody can change their own role. Ask another owner.'**
  String get error_own_role_unchangeable;

  /// Web en.json "error.owner-only".
  ///
  /// In en, this message translates to:
  /// **'Only an owner of the household can do that.'**
  String get error_owner_only;

  /// Web en.json "error.password-login-locked".
  ///
  /// In en, this message translates to:
  /// **'Can\'t turn off password sign-in until an owner signs in through your provider.'**
  String get error_password_login_locked;

  /// Web en.json "error.password-unacceptable".
  ///
  /// In en, this message translates to:
  /// **'That password cannot be used. Choose a different one.'**
  String get error_password_unacceptable;

  /// Web en.json "error.password-unacceptable.breached".
  ///
  /// In en, this message translates to:
  /// **'That password appears on a list of commonly used passwords. Choose a different one.'**
  String get error_password_unacceptable_breached;

  /// Web en.json "error.password-unacceptable.too-long".
  ///
  /// In en, this message translates to:
  /// **'That password is too long. Use at most {maximumBytes} bytes.'**
  String error_password_unacceptable_too_long(String maximumBytes);

  /// Web en.json "error.password-unacceptable.too-short".
  ///
  /// In en, this message translates to:
  /// **'That password is too short. Use at least {minimumLength} characters.'**
  String error_password_unacceptable_too_short(String minimumLength);

  /// Web en.json "error.past-balance-limit-reached".
  ///
  /// In en, this message translates to:
  /// **'This debt already has the most old statements it can keep. Remove one to add another.'**
  String get error_past_balance_limit_reached;

  /// Web en.json "error.paycheck-needs-deposit".
  ///
  /// In en, this message translates to:
  /// **'Marking a paycheck received needs a deposit. Pick an account or a deposit.'**
  String get error_paycheck_needs_deposit;

  /// Web en.json "error.payee-rule-limit-reached".
  ///
  /// In en, this message translates to:
  /// **'This household has reached its payee rule limit. Remove one on Categories first.'**
  String get error_payee_rule_limit_reached;

  /// Web en.json "error.plan-link-not-applicable".
  ///
  /// In en, this message translates to:
  /// **'This transaction can\'t be linked to that.'**
  String get error_plan_link_not_applicable;

  /// Web en.json "error.plan-link-not-applicable.FOREIGN_CURRENCY".
  ///
  /// In en, this message translates to:
  /// **'This transaction is in a different currency from your household\'s, so it can\'t be linked.'**
  String get error_plan_link_not_applicable_FOREIGN_CURRENCY;

  /// Web en.json "error.plan-link-not-applicable.TRANSFER".
  ///
  /// In en, this message translates to:
  /// **'A transfer between your own accounts isn\'t a bill or a paycheck.'**
  String get error_plan_link_not_applicable_TRANSFER;

  /// Web en.json "error.plan-link-not-applicable.WRONG_DIRECTION".
  ///
  /// In en, this message translates to:
  /// **'Money out pays a bill and money in is a paycheck. This one goes the other way.'**
  String get error_plan_link_not_applicable_WRONG_DIRECTION;

  /// Web en.json "error.planned-extra-amount-required".
  ///
  /// In en, this message translates to:
  /// **'Enter an amount: the debt you chose is in a different currency.'**
  String get error_planned_extra_amount_required;

  /// Web en.json "error.planned-extra-has-payments".
  ///
  /// In en, this message translates to:
  /// **'Payments are counted toward this planned extra, so it can\'t be changed that way.'**
  String get error_planned_extra_has_payments;

  /// Web en.json "error.planned-extra-has-payments.below-paid".
  ///
  /// In en, this message translates to:
  /// **'Payments are counted toward this planned extra, so it can\'t be less than what is paid.'**
  String get error_planned_extra_has_payments_below_paid;

  /// Web en.json "error.planned-extra-has-payments.has-payments".
  ///
  /// In en, this message translates to:
  /// **'Payments count toward this planned extra, so it can\'t move month or debt.'**
  String get error_planned_extra_has_payments_has_payments;

  /// Web en.json "error.planned-extra-limit-reached".
  ///
  /// In en, this message translates to:
  /// **'You have the most planned extras Nightjar Budget keeps (600). Delete old ones to add more.'**
  String get error_planned_extra_limit_reached;

  /// Web en.json "error.planned-extra-link-invalid".
  ///
  /// In en, this message translates to:
  /// **'That payment can\'t count toward that planned extra.'**
  String get error_planned_extra_link_invalid;

  /// Web en.json "error.planned-extra-link-invalid.currency-differs".
  ///
  /// In en, this message translates to:
  /// **'That planned extra is in a different currency from this debt.'**
  String get error_planned_extra_link_invalid_currency_differs;

  /// Web en.json "error.planned-extra-link-invalid.exceeds-planned-extra".
  ///
  /// In en, this message translates to:
  /// **'That is more than is left of the planned extra.'**
  String get error_planned_extra_link_invalid_exceeds_planned_extra;

  /// Web en.json "error.planned-extra-link-invalid.month-differs".
  ///
  /// In en, this message translates to:
  /// **'A payment can only count toward a planned extra for the month it is dated in.'**
  String get error_planned_extra_link_invalid_month_differs;

  /// Web en.json "error.planned-extra-link-invalid.other-debt".
  ///
  /// In en, this message translates to:
  /// **'That planned extra is for a different debt.'**
  String get error_planned_extra_link_invalid_other_debt;

  /// Web en.json "error.planned-extra-link-invalid.part-exceeds-payment".
  ///
  /// In en, this message translates to:
  /// **'The part that counts toward the planned extra can\'t be more than the payment.'**
  String get error_planned_extra_link_invalid_part_exceeds_payment;

  /// Web en.json "error.planned-extra-month-past".
  ///
  /// In en, this message translates to:
  /// **'A planned extra has to be for this month or a later one.'**
  String get error_planned_extra_month_past;

  /// Web en.json "error.rate-limited".
  ///
  /// In en, this message translates to:
  /// **'Too many attempts. Wait {minutes} and try again.'**
  String error_rate_limited(String minutes);

  /// Web en.json "error.read-only-role".
  ///
  /// In en, this message translates to:
  /// **'Your role in this household is read-only.'**
  String get error_read_only_role;

  /// Web en.json "error.record-busy".
  ///
  /// In en, this message translates to:
  /// **'Someone else is changing this right now. Nothing has been saved — try again in a moment.'**
  String get error_record_busy;

  /// Web en.json "error.reference".
  ///
  /// In en, this message translates to:
  /// **'Reference: {id}'**
  String error_reference(String id);

  /// Web en.json "error.report-range-invalid".
  ///
  /// In en, this message translates to:
  /// **'That range of months doesn\'t work. Choose a start month on or before the end month.'**
  String get error_report_range_invalid;

  /// Web en.json "error.report-range-too-long".
  ///
  /// In en, this message translates to:
  /// **'Insights can show at most {maximumMonths} months at a time.'**
  String error_report_range_too_long(String maximumMonths);

  /// Web en.json "error.rule-limit-reached".
  ///
  /// In en, this message translates to:
  /// **'This household has as many rules as it can hold. Delete one first.'**
  String get error_rule_limit_reached;

  /// Web en.json "error.save-up-limit".
  ///
  /// In en, this message translates to:
  /// **'No more bills can save up.'**
  String get error_save_up_limit;

  /// Web en.json "error.save-up-pays-a-debt".
  ///
  /// In en, this message translates to:
  /// **'A bill that saves up can\'t pay off a debt.'**
  String get error_save_up_pays_a_debt;

  /// Web en.json "error.save-up-schedule".
  ///
  /// In en, this message translates to:
  /// **'This bill saves up. Switch that off to change how often it\'s due.'**
  String get error_save_up_schedule;

  /// Web en.json "error.scenario-change-exists".
  ///
  /// In en, this message translates to:
  /// **'This item already has a change. Edit that one.'**
  String get error_scenario_change_exists;

  /// Web en.json "error.scenario-change-limit-reached".
  ///
  /// In en, this message translates to:
  /// **'This scenario has 100 changes, the most it keeps.'**
  String get error_scenario_change_limit_reached;

  /// Web en.json "error.scenario-change-not-applicable".
  ///
  /// In en, this message translates to:
  /// **'This change can\'t be applied. Its item is gone or unreadable.'**
  String get error_scenario_change_not_applicable;

  /// Web en.json "error.scenario-limit-reached".
  ///
  /// In en, this message translates to:
  /// **'You have 10 scenarios, the most Nightjar Budget keeps. Delete one first.'**
  String get error_scenario_limit_reached;

  /// Web en.json "error.scenario-name-taken".
  ///
  /// In en, this message translates to:
  /// **'You already have a scenario with that name.'**
  String get error_scenario_name_taken;

  /// Web en.json "error.security-prices-no-key".
  ///
  /// In en, this message translates to:
  /// **'Investment prices need an API key on the server first.'**
  String get error_security_prices_no_key;

  /// Web en.json "error.setup-already-complete".
  ///
  /// In en, this message translates to:
  /// **'This instance has already been set up. Sign in instead.'**
  String get error_setup_already_complete;

  /// Web en.json "error.split-sum-mismatch".
  ///
  /// In en, this message translates to:
  /// **'The lines don\'t add up to the amount. Check Left to split.'**
  String get error_split_sum_mismatch;

  /// Web en.json "error.stale-version".
  ///
  /// In en, this message translates to:
  /// **'Somebody else changed this while you were editing it. Nothing has been saved.'**
  String get error_stale_version;

  /// Web en.json "error.statement-name-limit-reached".
  ///
  /// In en, this message translates to:
  /// **'This household has as many statement names as it can hold.'**
  String get error_statement_name_limit_reached;

  /// Web en.json "error.tag-limit-reached".
  ///
  /// In en, this message translates to:
  /// **'That\'s too many tags: 10 on a transaction, 200 in a household.'**
  String get error_tag_limit_reached;

  /// Web en.json "error.tag-merge-self".
  ///
  /// In en, this message translates to:
  /// **'A tag can\'t be merged into itself.'**
  String get error_tag_merge_self;

  /// Web en.json "error.tag-name-taken".
  ///
  /// In en, this message translates to:
  /// **'Another tag already has that name.'**
  String get error_tag_name_taken;

  /// Web en.json "error.terms-first-row-required".
  ///
  /// In en, this message translates to:
  /// **'The first terms have always applied, so they stay. Remove a later change instead.'**
  String get error_terms_first_row_required;

  /// Web en.json "error.transaction-already-planned".
  ///
  /// In en, this message translates to:
  /// **'Something in your plan already counts this transaction. Unlink it first.'**
  String get error_transaction_already_planned;

  /// Web en.json "error.transaction-already-planned.check-in".
  ///
  /// In en, this message translates to:
  /// **'Another answer this week already uses that transaction.'**
  String get error_transaction_already_planned_check_in;

  /// Web en.json "error.transaction-counts-toward-a-planned-extra".
  ///
  /// In en, this message translates to:
  /// **'This counts toward a planned extra, so it stays in its month. Change its date on the debt.'**
  String get error_transaction_counts_toward_a_planned_extra;

  /// Web en.json "error.transaction-pays-a-debt".
  ///
  /// In en, this message translates to:
  /// **'This paid toward a debt. Remove that payment first to change the amount or month.'**
  String get error_transaction_pays_a_debt;

  /// Web en.json "error.transaction-recorded-by-bill".
  ///
  /// In en, this message translates to:
  /// **'A bill payment recorded this, so it can\'t also go in an envelope.'**
  String get error_transaction_recorded_by_bill;

  /// Web en.json "error.transaction-recorded-by-bill.bill-fund-move".
  ///
  /// In en, this message translates to:
  /// **'This moved a bill\'s savings back. Undo the bill\'s payment instead.'**
  String get error_transaction_recorded_by_bill_bill_fund_move;

  /// Web en.json "error.transaction-recorded-by-debt-payment".
  ///
  /// In en, this message translates to:
  /// **'A debt payment recorded this transaction, so it can\'t be linked to anything else.'**
  String get error_transaction_recorded_by_debt_payment;

  /// Web en.json "error.transaction-recorded-by-goal".
  ///
  /// In en, this message translates to:
  /// **'A goal recorded this transaction, so it can\'t be linked to anything else.'**
  String get error_transaction_recorded_by_goal;

  /// Web en.json "error.transaction-recorded-by-income".
  ///
  /// In en, this message translates to:
  /// **'A paycheck recorded this deposit, so it can\'t be linked to anything else.'**
  String get error_transaction_recorded_by_income;

  /// Web en.json "error.transaction-split".
  ///
  /// In en, this message translates to:
  /// **'This transaction is split. Change its lines from Edit, or undo the split.'**
  String get error_transaction_split;

  /// Web en.json "error.transaction-split.cash-back".
  ///
  /// In en, this message translates to:
  /// **'Cash back can\'t be split.'**
  String get error_transaction_split_cash_back;

  /// Web en.json "error.transaction-split.envelope".
  ///
  /// In en, this message translates to:
  /// **'A transaction in an envelope can\'t be split. Take it out first.'**
  String get error_transaction_split_envelope;

  /// Web en.json "error.transfer-leg-in-envelope".
  ///
  /// In en, this message translates to:
  /// **'One row is in an envelope. A transfer isn\'t spending; take it out first.'**
  String get error_transfer_leg_in_envelope;

  /// Web en.json "error.transfer-leg-not-separate".
  ///
  /// In en, this message translates to:
  /// **'This is half of a transfer; the halves change together. Edit the transfer itself.'**
  String get error_transfer_leg_not_separate;

  /// Web en.json "error.transfer-leg-pays-bill".
  ///
  /// In en, this message translates to:
  /// **'One row pays a bill. A transfer isn\'t a bill payment, so a row can\'t be both.'**
  String get error_transfer_leg_pays_bill;

  /// Web en.json "error.transfer-pair-mismatch".
  ///
  /// In en, this message translates to:
  /// **'Those two rows can\'t be one transfer.'**
  String get error_transfer_pair_mismatch;

  /// Web en.json "error.transfer-pair-mismatch.amounts-differ".
  ///
  /// In en, this message translates to:
  /// **'The amounts differ. In one currency, what left must equal what arrived.'**
  String get error_transfer_pair_mismatch_amounts_differ;

  /// Web en.json "error.transfer-pair-mismatch.same-account".
  ///
  /// In en, this message translates to:
  /// **'Both rows are in the same account. A transfer moves money between two different accounts.'**
  String get error_transfer_pair_mismatch_same_account;

  /// Web en.json "error.transfer-pair-mismatch.same-sign".
  ///
  /// In en, this message translates to:
  /// **'Both rows went the same way. A transfer needs one out and one in.'**
  String get error_transfer_pair_mismatch_same_sign;

  /// Web en.json "error.validation-failed".
  ///
  /// In en, this message translates to:
  /// **'Some of what you entered is not valid. Check the highlighted fields.'**
  String get error_validation_failed;

  /// Web en.json "error.validation-failed.card-count".
  ///
  /// In en, this message translates to:
  /// **'A card payment covers one to five cards.'**
  String get error_validation_failed_card_count;

  /// Web en.json "error.validation-failed.currency-mismatch".
  ///
  /// In en, this message translates to:
  /// **'The currencies don\'t match, so nothing was saved. No exchange rate is guessed.'**
  String get error_validation_failed_currency_mismatch;

  /// Web en.json "error.validation-failed.duplicate-card".
  ///
  /// In en, this message translates to:
  /// **'Each card can only be in a payment once. Remove the repeat, or add its amounts together.'**
  String get error_validation_failed_duplicate_card;

  /// Web en.json "error.validation-failed.goal-not-kept-in-an-account".
  ///
  /// In en, this message translates to:
  /// **'This goal isn\'t kept in an account. Choose one on the goal first.'**
  String get error_validation_failed_goal_not_kept_in_an_account;

  /// Web en.json "error.validation-failed.items-exceed-amount".
  ///
  /// In en, this message translates to:
  /// **'The ticked items come to more than the amount.'**
  String get error_validation_failed_items_exceed_amount;

  /// Web en.json "error.validation-failed.limit-on-card".
  ///
  /// In en, this message translates to:
  /// **'This debt is a card\'s. Set its limit on the card.'**
  String get error_validation_failed_limit_on_card;

  /// Web en.json "error.validation-failed.link-amount".
  ///
  /// In en, this message translates to:
  /// **'Link a row of exactly that amount.'**
  String get error_validation_failed_link_amount;

  /// Web en.json "error.validation-failed.link-is-spending".
  ///
  /// In en, this message translates to:
  /// **'That\'s spending, not money saved. Pick a transfer into savings.'**
  String get error_validation_failed_link_is_spending;

  /// Web en.json "error.validation-failed.more-than-unclaimed".
  ///
  /// In en, this message translates to:
  /// **'That\'s more than the account has free.'**
  String get error_validation_failed_more_than_unclaimed;

  /// Web en.json "error.validation-failed.needs-paid-from".
  ///
  /// In en, this message translates to:
  /// **'Choose the account it was paid from first.'**
  String get error_validation_failed_needs_paid_from;

  /// Web en.json "error.validation-failed.no-account".
  ///
  /// In en, this message translates to:
  /// **'This income has no account to add the deposit to. Untick the box, or set an account first.'**
  String get error_validation_failed_no_account;

  /// Web en.json "error.validation-failed.not-a-card".
  ///
  /// In en, this message translates to:
  /// **'That account isn\'t a credit card. Only cards can be paid this way.'**
  String get error_validation_failed_not_a_card;

  /// Web en.json "error.validation-failed.not-a-card-item".
  ///
  /// In en, this message translates to:
  /// **'That isn\'t spending on this card.'**
  String get error_validation_failed_not_a_card_item;

  /// Web en.json "error.validation-failed.not-a-withdrawal".
  ///
  /// In en, this message translates to:
  /// **'Into an account is only for money taken out of a goal.'**
  String get error_validation_failed_not_a_withdrawal;

  /// Web en.json "error.validation-failed.not-revolving".
  ///
  /// In en, this message translates to:
  /// **'Only a card or a line of credit has a credit limit.'**
  String get error_validation_failed_not_revolving;

  /// Web en.json "error.validation-failed.not-the-move".
  ///
  /// In en, this message translates to:
  /// **'Pick the bank\'s transfer of that amount from savings.'**
  String get error_validation_failed_not_the_move;

  /// Web en.json "error.validation-failed.one-or-the-other".
  ///
  /// In en, this message translates to:
  /// **'Add the deposit or link a transaction, not both.'**
  String get error_validation_failed_one_or_the_other;

  /// Web en.json "error.validation-failed.only-a-card-holds-a-debt".
  ///
  /// In en, this message translates to:
  /// **'Only a credit card can hold a debt. Leave a loan or mortgage empty.'**
  String get error_validation_failed_only_a_card_holds_a_debt;

  /// Web en.json "error.validation-failed.paid-from-the-card".
  ///
  /// In en, this message translates to:
  /// **'A bill can\'t be paid from the card it pays. Choose another account.'**
  String get error_validation_failed_paid_from_the_card;

  /// Web en.json "error.validation-failed.pay-the-card".
  ///
  /// In en, this message translates to:
  /// **'This bill pays a credit card. Use Pay a card on the Transactions page.'**
  String get error_validation_failed_pay_the_card;

  /// Web en.json "error.validation-failed.plan-row-direction".
  ///
  /// In en, this message translates to:
  /// **'This pays a bill, a debt or a paycheck, so it stays money out or in. Undo it there first.'**
  String get error_validation_failed_plan_row_direction;

  /// Web en.json "error.validation-failed.same-account".
  ///
  /// In en, this message translates to:
  /// **'A card can\'t be paid from itself.'**
  String get error_validation_failed_same_account;

  /// Web en.json "error.validation-failed.save-up-account".
  ///
  /// In en, this message translates to:
  /// **'Pick an open account in your currency, not a card.'**
  String get error_validation_failed_save_up_account;

  /// Web en.json "error.validation-failed.save-up-schedule".
  ///
  /// In en, this message translates to:
  /// **'Only bills due every 2 months or more can save up.'**
  String get error_validation_failed_save_up_schedule;

  /// Web en.json "error.validation-failed.save-up-unavailable".
  ///
  /// In en, this message translates to:
  /// **'This server can\'t save up for bills yet.'**
  String get error_validation_failed_save_up_unavailable;

  /// Web en.json "error.validation-failed.set-aside-month".
  ///
  /// In en, this message translates to:
  /// **'Pick a date this month.'**
  String get error_validation_failed_set_aside_month;

  /// Web en.json "error.validation-failed.source-is-card".
  ///
  /// In en, this message translates to:
  /// **'A card can\'t be paid from a card. Choose a bank or cash account.'**
  String get error_validation_failed_source_is_card;

  /// Web en.json "error.validation-failed.split".
  ///
  /// In en, this message translates to:
  /// **'A split transaction has no category of its own. Choose one or the other.'**
  String get error_validation_failed_split;

  /// Web en.json "error.validation-failed.thresholds-out-of-order".
  ///
  /// In en, this message translates to:
  /// **'Each level must be higher than the one before it.'**
  String get error_validation_failed_thresholds_out_of_order;

  /// Web en.json "error.validation-failed.withdrawal".
  ///
  /// In en, this message translates to:
  /// **'Money taken out of a goal isn\'t recorded from an account.'**
  String get error_validation_failed_withdrawal;

  /// Web en.json "error.vin-lookup-off".
  ///
  /// In en, this message translates to:
  /// **'VIN lookup is off on this server.'**
  String get error_vin_lookup_off;

  /// Web en.json "error.vin-lookup-unavailable".
  ///
  /// In en, this message translates to:
  /// **'The VIN lookup didn’t answer. Try again, or fill in the details yourself.'**
  String get error_vin_lookup_unavailable;

  /// Web en.json "error.vin-not-decoded".
  ///
  /// In en, this message translates to:
  /// **'Nothing is known about that VIN. Check it, or fill in the details yourself.'**
  String get error_vin_not_decoded;

  /// Web en.json "goals.add".
  ///
  /// In en, this message translates to:
  /// **'Add a goal'**
  String get goals_add;

  /// Web en.json "goals.archive.action".
  ///
  /// In en, this message translates to:
  /// **'Archive'**
  String get goals_archive_action;

  /// Web en.json "goals.archive.body".
  ///
  /// In en, this message translates to:
  /// **'History stays; it leaves this month\'s plan, so what\'s left to spend goes up.'**
  String get goals_archive_body;

  /// Web en.json "goals.archive.confirm".
  ///
  /// In en, this message translates to:
  /// **'Archive'**
  String get goals_archive_confirm;

  /// Web en.json "goals.archive.done".
  ///
  /// In en, this message translates to:
  /// **'The goal is archived.'**
  String get goals_archive_done;

  /// Web en.json "goals.archive.heading".
  ///
  /// In en, this message translates to:
  /// **'Archive {name}?'**
  String goals_archive_heading(String name);

  /// Web en.json "goals.archived.body".
  ///
  /// In en, this message translates to:
  /// **'Archived goals keep their history but no longer come off what\'s left to spend.'**
  String get goals_archived_body;

  /// Web en.json "goals.archived.heading".
  ///
  /// In en, this message translates to:
  /// **'Finished goals'**
  String get goals_archived_heading;

  /// Web en.json "goals.archived.hide".
  ///
  /// In en, this message translates to:
  /// **'Hide finished goals'**
  String get goals_archived_hide;

  /// Web en.json "goals.archived.show".
  ///
  /// In en, this message translates to:
  /// **'Show {count} finished goals'**
  String goals_archived_show(String count);

  /// Web en.json "goals.archived.showOne".
  ///
  /// In en, this message translates to:
  /// **'Show 1 finished goal'**
  String get goals_archived_showOne;

  /// Web en.json "goals.archivedTag".
  ///
  /// In en, this message translates to:
  /// **'Archived'**
  String get goals_archivedTag;

  /// Web en.json "goals.back".
  ///
  /// In en, this message translates to:
  /// **'← All goals'**
  String get goals_back;

  /// Mobile only (l10n/mobile.en.json "goals.backToAll").
  ///
  /// In en, this message translates to:
  /// **'Back to all goals'**
  String get goals_backToAll;

  /// Web en.json "goals.card.about".
  ///
  /// In en, this message translates to:
  /// **'At {amount} a month, about {month}.'**
  String goals_card_about(String amount, String month);

  /// Web en.json "goals.card.madeIt".
  ///
  /// In en, this message translates to:
  /// **'You made it.'**
  String get goals_card_madeIt;

  /// Web en.json "goals.card.metaKept".
  ///
  /// In en, this message translates to:
  /// **'Target {month} · kept in {account}'**
  String goals_card_metaKept(String month, String account);

  /// Web en.json "goals.card.metaNoDate".
  ///
  /// In en, this message translates to:
  /// **'No date'**
  String get goals_card_metaNoDate;

  /// Web en.json "goals.card.metaNoDateKept".
  ///
  /// In en, this message translates to:
  /// **'No date · kept in {account}'**
  String goals_card_metaNoDateKept(String account);

  /// Web en.json "goals.card.metaNoDateNotKept".
  ///
  /// In en, this message translates to:
  /// **'No date · not kept in an account'**
  String get goals_card_metaNoDateNotKept;

  /// Web en.json "goals.card.metaNotKept".
  ///
  /// In en, this message translates to:
  /// **'Target {month} · not kept in an account'**
  String goals_card_metaNotKept(String month);

  /// Web en.json "goals.card.metaTarget".
  ///
  /// In en, this message translates to:
  /// **'Target {month}'**
  String goals_card_metaTarget(String month);

  /// Web en.json "goals.card.of".
  ///
  /// In en, this message translates to:
  /// **'of {amount}'**
  String goals_card_of(String amount);

  /// Web en.json "goals.card.required".
  ///
  /// In en, this message translates to:
  /// **'{amount} a month gets you there.'**
  String goals_card_required(String amount);

  /// Web en.json "goals.card.settingAside".
  ///
  /// In en, this message translates to:
  /// **'You\'re setting aside {amount}.'**
  String goals_card_settingAside(String amount);

  /// Web en.json "goals.chip.behind".
  ///
  /// In en, this message translates to:
  /// **'Behind by {count} months'**
  String goals_chip_behind(String count);

  /// Web en.json "goals.chip.behindOne".
  ///
  /// In en, this message translates to:
  /// **'Behind by 1 month'**
  String get goals_chip_behindOne;

  /// Web en.json "goals.chip.onTrack".
  ///
  /// In en, this message translates to:
  /// **'On track'**
  String get goals_chip_onTrack;

  /// Web en.json "goals.contribute.amount".
  ///
  /// In en, this message translates to:
  /// **'Amount'**
  String get goals_contribute_amount;

  /// Web en.json "goals.contribute.date".
  ///
  /// In en, this message translates to:
  /// **'Date'**
  String get goals_contribute_date;

  /// Web en.json "goals.contribute.earmark".
  ///
  /// In en, this message translates to:
  /// **'The money is already in {account}, so nothing moves.'**
  String goals_contribute_earmark(String account);

  /// Web en.json "goals.contribute.from".
  ///
  /// In en, this message translates to:
  /// **'From'**
  String get goals_contribute_from;

  /// Web en.json "goals.contribute.fromHint".
  ///
  /// In en, this message translates to:
  /// **'Also records the transfer into {account}. Choose {account} itself if the money is there.'**
  String goals_contribute_fromHint(String account);

  /// Web en.json "goals.contribute.inSave".
  ///
  /// In en, this message translates to:
  /// **'Set aside'**
  String get goals_contribute_inSave;

  /// Web en.json "goals.contribute.inTitle".
  ///
  /// In en, this message translates to:
  /// **'Set money aside for {name}'**
  String goals_contribute_inTitle(String name);

  /// Web en.json "goals.contribute.noLedger".
  ///
  /// In en, this message translates to:
  /// **'Recorded against the goal only. No account changes; move the money at your bank.'**
  String get goals_contribute_noLedger;

  /// Web en.json "goals.contribute.note".
  ///
  /// In en, this message translates to:
  /// **'Note (optional)'**
  String get goals_contribute_note;

  /// Web en.json "goals.contribute.outSave".
  ///
  /// In en, this message translates to:
  /// **'Take out'**
  String get goals_contribute_outSave;

  /// Web en.json "goals.contribute.outTitle".
  ///
  /// In en, this message translates to:
  /// **'Take money out of {name}'**
  String goals_contribute_outTitle(String name);

  /// Web en.json "goals.contribute.prefilled".
  ///
  /// In en, this message translates to:
  /// **'Filled in with what\'s still to come for {month}: {amount}. Change it for a top-up.'**
  String goals_contribute_prefilled(String month, String amount);

  /// Web en.json "goals.contribute.recordedIn".
  ///
  /// In en, this message translates to:
  /// **'Money set aside.'**
  String get goals_contribute_recordedIn;

  /// Web en.json "goals.contribute.recordedOut".
  ///
  /// In en, this message translates to:
  /// **'Money taken out.'**
  String get goals_contribute_recordedOut;

  /// Web en.json "goals.contribution.into".
  ///
  /// In en, this message translates to:
  /// **'Into {account}'**
  String goals_contribution_into(String account);

  /// Web en.json "goals.countsTowardsLeft".
  ///
  /// In en, this message translates to:
  /// **'Each goal\'s monthly amount comes off what\'s left to spend, set aside yet or not.'**
  String get goals_countsTowardsLeft;

  /// Web en.json "goals.created".
  ///
  /// In en, this message translates to:
  /// **'{name} is added.'**
  String goals_created(String name);

  /// Web en.json "goals.currencyGroup".
  ///
  /// In en, this message translates to:
  /// **'Goals in {currency}'**
  String goals_currencyGroup(String currency);

  /// Web en.json "goals.delete.action".
  ///
  /// In en, this message translates to:
  /// **'Delete'**
  String get goals_delete_action;

  /// Web en.json "goals.delete.body".
  ///
  /// In en, this message translates to:
  /// **'Deletes the goal, its plan and its records for good. No transaction is touched.'**
  String get goals_delete_body;

  /// Web en.json "goals.delete.confirm".
  ///
  /// In en, this message translates to:
  /// **'Delete permanently'**
  String get goals_delete_confirm;

  /// Web en.json "goals.delete.heading".
  ///
  /// In en, this message translates to:
  /// **'Delete {name} permanently?'**
  String goals_delete_heading(String name);

  /// Web en.json "goals.detail.accountBalance".
  ///
  /// In en, this message translates to:
  /// **'{account} has {amount}. That is the account\'s balance, not this goal\'s.'**
  String goals_detail_accountBalance(String account, String amount);

  /// Web en.json "goals.detail.actions".
  ///
  /// In en, this message translates to:
  /// **'Actions'**
  String get goals_detail_actions;

  /// Web en.json "goals.detail.alreadySaved".
  ///
  /// In en, this message translates to:
  /// **'Already saved when you started tracking it: {amount}'**
  String goals_detail_alreadySaved(String amount);

  /// Web en.json "goals.detail.amount".
  ///
  /// In en, this message translates to:
  /// **'Amount'**
  String get goals_detail_amount;

  /// Web en.json "goals.detail.by".
  ///
  /// In en, this message translates to:
  /// **'By {month}'**
  String goals_detail_by(String month);

  /// Web en.json "goals.detail.date".
  ///
  /// In en, this message translates to:
  /// **'Date'**
  String get goals_detail_date;

  /// Web en.json "goals.detail.exactly".
  ///
  /// In en, this message translates to:
  /// **'Reached, exactly.'**
  String get goals_detail_exactly;

  /// Web en.json "goals.detail.history".
  ///
  /// In en, this message translates to:
  /// **'History'**
  String get goals_detail_history;

  /// Web en.json "goals.detail.historyCaption".
  ///
  /// In en, this message translates to:
  /// **'Money set aside for this goal and taken out of it, newest first.'**
  String get goals_detail_historyCaption;

  /// Web en.json "goals.detail.keptIn".
  ///
  /// In en, this message translates to:
  /// **'Kept in {account}'**
  String goals_detail_keptIn(String account);

  /// Web en.json "goals.detail.monthly".
  ///
  /// In en, this message translates to:
  /// **'{amount} a month in {month}.'**
  String goals_detail_monthly(String amount, String month);

  /// Web en.json "goals.detail.noHistory".
  ///
  /// In en, this message translates to:
  /// **'Nothing recorded yet.'**
  String get goals_detail_noHistory;

  /// Web en.json "goals.detail.noMonth".
  ///
  /// In en, this message translates to:
  /// **'No target month'**
  String get goals_detail_noMonth;

  /// Web en.json "goals.detail.note".
  ///
  /// In en, this message translates to:
  /// **'Note'**
  String get goals_detail_note;

  /// Web en.json "goals.detail.over".
  ///
  /// In en, this message translates to:
  /// **'Reached, with {amount} more than the target.'**
  String goals_detail_over(String amount);

  /// Web en.json "goals.detail.plan".
  ///
  /// In en, this message translates to:
  /// **'The plan'**
  String get goals_detail_plan;

  /// Web en.json "goals.detail.progress".
  ///
  /// In en, this message translates to:
  /// **'How far along'**
  String get goals_detail_progress;

  /// Web en.json "goals.detail.remove".
  ///
  /// In en, this message translates to:
  /// **'Remove'**
  String get goals_detail_remove;

  /// Web en.json "goals.detail.showMore".
  ///
  /// In en, this message translates to:
  /// **'Show more'**
  String get goals_detail_showMore;

  /// Web en.json "goals.detail.step".
  ///
  /// In en, this message translates to:
  /// **'{amount} a month from {month}.'**
  String goals_detail_step(String amount, String month);

  /// Web en.json "goals.detail.thisMonth".
  ///
  /// In en, this message translates to:
  /// **'For {month}: {planned} planned, {recorded} recorded so far.'**
  String goals_detail_thisMonth(String month, String planned, String recorded);

  /// Web en.json "goals.detail.toGo".
  ///
  /// In en, this message translates to:
  /// **'{amount} to go.'**
  String goals_detail_toGo(String amount);

  /// Web en.json "goals.detail.withdrawal".
  ///
  /// In en, this message translates to:
  /// **'Withdrawal'**
  String get goals_detail_withdrawal;

  /// Web en.json "goals.dialog.addTitle".
  ///
  /// In en, this message translates to:
  /// **'Add a goal'**
  String get goals_dialog_addTitle;

  /// Web en.json "goals.dialog.editTitle".
  ///
  /// In en, this message translates to:
  /// **'Edit goal'**
  String get goals_dialog_editTitle;

  /// Web en.json "goals.done.action".
  ///
  /// In en, this message translates to:
  /// **'Mark as done'**
  String get goals_done_action;

  /// Web en.json "goals.done.done".
  ///
  /// In en, this message translates to:
  /// **'Marked as done. It\'s with your finished goals.'**
  String get goals_done_done;

  /// Web en.json "goals.done.heading".
  ///
  /// In en, this message translates to:
  /// **'Mark {name} as done?'**
  String goals_done_heading(String name);

  /// Web en.json "goals.empty.body".
  ///
  /// In en, this message translates to:
  /// **'A trip, a laptop, a rainy-day fund.'**
  String get goals_empty_body;

  /// Web en.json "goals.empty.heading".
  ///
  /// In en, this message translates to:
  /// **'Nothing saved up for yet'**
  String get goals_empty_heading;

  /// Web en.json "goals.emptyReadOnly".
  ///
  /// In en, this message translates to:
  /// **'Your role is read-only, so goals are added by an owner or a member.'**
  String get goals_emptyReadOnly;

  /// Web en.json "goals.field.account".
  ///
  /// In en, this message translates to:
  /// **'Where it is kept (optional)'**
  String get goals_field_account;

  /// Web en.json "goals.field.accountHint".
  ///
  /// In en, this message translates to:
  /// **'For reference only. The goal\'s figure comes from what you record here.'**
  String get goals_field_accountHint;

  /// Web en.json "goals.field.alreadySaved".
  ///
  /// In en, this message translates to:
  /// **'Already saved (optional)'**
  String get goals_field_alreadySaved;

  /// Web en.json "goals.field.alreadySavedHint".
  ///
  /// In en, this message translates to:
  /// **'Saved before you started tracking. Counts toward the goal, not any month\'s left-over.'**
  String get goals_field_alreadySavedHint;

  /// Web en.json "goals.field.currency".
  ///
  /// In en, this message translates to:
  /// **'Currency'**
  String get goals_field_currency;

  /// Web en.json "goals.field.currencyDefault".
  ///
  /// In en, this message translates to:
  /// **'Your household\'s currency ({currency})'**
  String goals_field_currencyDefault(String currency);

  /// Web en.json "goals.field.currencyHint".
  ///
  /// In en, this message translates to:
  /// **'Fixed once added. A goal kept in an account uses that account\'s currency.'**
  String get goals_field_currencyHint;

  /// Web en.json "goals.field.month".
  ///
  /// In en, this message translates to:
  /// **'Month you want it by (optional)'**
  String get goals_field_month;

  /// Web en.json "goals.field.monthHint".
  ///
  /// In en, this message translates to:
  /// **'Leave it empty for a goal with no date, like an emergency fund.'**
  String get goals_field_monthHint;

  /// Web en.json "goals.field.monthly".
  ///
  /// In en, this message translates to:
  /// **'Monthly amount (optional)'**
  String get goals_field_monthly;

  /// Web en.json "goals.field.monthlyHint".
  ///
  /// In en, this message translates to:
  /// **'Planned each month. It comes off what\'s left to spend. No money moves.'**
  String get goals_field_monthlyHint;

  /// Web en.json "goals.field.monthlyLater".
  ///
  /// In en, this message translates to:
  /// **'{amount} from {month} is planned. A new amount here replaces it.'**
  String goals_field_monthlyLater(String amount, String month);

  /// Web en.json "goals.field.name".
  ///
  /// In en, this message translates to:
  /// **'What it is for'**
  String get goals_field_name;

  /// Web en.json "goals.field.noAccount".
  ///
  /// In en, this message translates to:
  /// **'Nowhere in particular'**
  String get goals_field_noAccount;

  /// Web en.json "goals.field.target".
  ///
  /// In en, this message translates to:
  /// **'How much it needs'**
  String get goals_field_target;

  /// Web en.json "goals.lede".
  ///
  /// In en, this message translates to:
  /// **'Things you\'re saving up for, together.'**
  String get goals_lede;

  /// Web en.json "goals.listLabel".
  ///
  /// In en, this message translates to:
  /// **'Your goals'**
  String get goals_listLabel;

  /// Web en.json "goals.moves.body".
  ///
  /// In en, this message translates to:
  /// **'It records a transfer into the goal\'s account. Undo removes only that.'**
  String get goals_moves_body;

  /// Web en.json "goals.moves.heading".
  ///
  /// In en, this message translates to:
  /// **'Setting money aside moves it.'**
  String get goals_moves_heading;

  /// Web en.json "goals.new".
  ///
  /// In en, this message translates to:
  /// **'New goal'**
  String get goals_new;

  /// Web en.json "goals.noInterest".
  ///
  /// In en, this message translates to:
  /// **'This assumes no interest or growth: a goal is what you put in.'**
  String get goals_noInterest;

  /// Mobile only (l10n/mobile.en.json "goals.openNamed").
  ///
  /// In en, this message translates to:
  /// **'Open {name}'**
  String goals_openNamed(String name);

  /// Mobile only (l10n/mobile.en.json "goals.openTrail").
  ///
  /// In en, this message translates to:
  /// **'Open ›'**
  String get goals_openTrail;

  /// Web en.json "goals.overdueTag".
  ///
  /// In en, this message translates to:
  /// **'Overdue'**
  String get goals_overdueTag;

  /// Web en.json "goals.plan.change".
  ///
  /// In en, this message translates to:
  /// **'Change'**
  String get goals_plan_change;

  /// Web en.json "goals.previewUnavailable".
  ///
  /// In en, this message translates to:
  /// **'The figures could not be worked out just now. You can still save.'**
  String get goals_previewUnavailable;

  /// Web en.json "goals.projection.late".
  ///
  /// In en, this message translates to:
  /// **'At {monthly} a month you reach it in {month} — {count} months after {target}.'**
  String goals_projection_late(String monthly, String month, String count, String target);

  /// Web en.json "goals.projection.lateOne".
  ///
  /// In en, this message translates to:
  /// **'At {monthly} a month you reach it in {month} — 1 month after {target}.'**
  String goals_projection_lateOne(String monthly, String month, String target);

  /// Web en.json "goals.projection.onTime".
  ///
  /// In en, this message translates to:
  /// **'At {monthly} a month you reach it in {month}, in time for {target}.'**
  String goals_projection_onTime(String monthly, String month, String target);

  /// Web en.json "goals.projection.overdue".
  ///
  /// In en, this message translates to:
  /// **'Overdue since {target}.'**
  String goals_projection_overdue(String target);

  /// Web en.json "goals.projection.overdueReaches".
  ///
  /// In en, this message translates to:
  /// **'Overdue since {target} — at {monthly} a month you reach it in {month}.'**
  String goals_projection_overdueReaches(String target, String monthly, String month);

  /// Web en.json "goals.projection.planLate".
  ///
  /// In en, this message translates to:
  /// **'Keeping to its plan, you reach it in {month} — {count} months after {target}.'**
  String goals_projection_planLate(String month, String count, String target);

  /// Web en.json "goals.projection.planLateOne".
  ///
  /// In en, this message translates to:
  /// **'Keeping to its plan, you reach it in {month} — 1 month after {target}.'**
  String goals_projection_planLateOne(String month, String target);

  /// Web en.json "goals.projection.planOnTime".
  ///
  /// In en, this message translates to:
  /// **'Keeping to its plan, you reach it in {month}, in time for {target}.'**
  String goals_projection_planOnTime(String month, String target);

  /// Web en.json "goals.projection.planOverdueReaches".
  ///
  /// In en, this message translates to:
  /// **'Overdue since {target} — keeping to its plan, you reach it in {month}.'**
  String goals_projection_planOverdueReaches(String target, String month);

  /// Web en.json "goals.projection.planReaches".
  ///
  /// In en, this message translates to:
  /// **'Keeping to its plan, you reach it in {month}.'**
  String goals_projection_planReaches(String month);

  /// Web en.json "goals.projection.reaches".
  ///
  /// In en, this message translates to:
  /// **'At {monthly} a month you reach it in {month}.'**
  String goals_projection_reaches(String monthly, String month);

  /// Web en.json "goals.projection.required".
  ///
  /// In en, this message translates to:
  /// **'{amount} a month gets you there by {target}.'**
  String goals_projection_required(String amount, String target);

  /// Web en.json "goals.reachedTag".
  ///
  /// In en, this message translates to:
  /// **'Reached'**
  String get goals_reachedTag;

  /// Web en.json "goals.reason.beyondHorizon".
  ///
  /// In en, this message translates to:
  /// **'At {monthly} a month it is more than fifty years away.'**
  String goals_reason_beyondHorizon(String monthly);

  /// Web en.json "goals.reason.noContribution".
  ///
  /// In en, this message translates to:
  /// **'No monthly amount set.'**
  String get goals_reason_noContribution;

  /// Web en.json "goals.reason.noTargetMonth".
  ///
  /// In en, this message translates to:
  /// **'There is no target month.'**
  String get goals_reason_noTargetMonth;

  /// Web en.json "goals.reason.notReachable".
  ///
  /// In en, this message translates to:
  /// **'Already reached this month, so the plan doesn\'t count. Record the rest to make {target}.'**
  String goals_reason_notReachable(String target);

  /// Web en.json "goals.reason.reached".
  ///
  /// In en, this message translates to:
  /// **'Reached.'**
  String get goals_reason_reached;

  /// Web en.json "goals.reason.targetMonthPassed".
  ///
  /// In en, this message translates to:
  /// **'The month you picked has passed.'**
  String get goals_reason_targetMonthPassed;

  /// Web en.json "goals.removeContribution.body".
  ///
  /// In en, this message translates to:
  /// **'The goal\'s figure changes to match. Nothing in any account is touched.'**
  String get goals_removeContribution_body;

  /// Web en.json "goals.removeContribution.confirm".
  ///
  /// In en, this message translates to:
  /// **'Remove'**
  String get goals_removeContribution_confirm;

  /// Web en.json "goals.removeContribution.done".
  ///
  /// In en, this message translates to:
  /// **'Removed.'**
  String get goals_removeContribution_done;

  /// Web en.json "goals.removeContribution.heading".
  ///
  /// In en, this message translates to:
  /// **'Remove this from {name}?'**
  String goals_removeContribution_heading(String name);

  /// Web en.json "goals.removeContribution.recordedBody".
  ///
  /// In en, this message translates to:
  /// **'The goal\'s figure updates and the transfer recorded with it is deleted too.'**
  String get goals_removeContribution_recordedBody;

  /// Web en.json "goals.required.beyondHorizon".
  ///
  /// In en, this message translates to:
  /// **'The month you picked is over fifty years away, so there\'s no monthly figure.'**
  String get goals_required_beyondHorizon;

  /// Web en.json "goals.required.noContribution".
  ///
  /// In en, this message translates to:
  /// **'Set a monthly amount to see when you get there.'**
  String get goals_required_noContribution;

  /// Web en.json "goals.required.noTargetMonth".
  ///
  /// In en, this message translates to:
  /// **'No target month, so no monthly figure to aim for.'**
  String get goals_required_noTargetMonth;

  /// Web en.json "goals.required.targetMonthPassed".
  ///
  /// In en, this message translates to:
  /// **'The month you picked has passed, so there\'s no monthly figure.'**
  String get goals_required_targetMonthPassed;

  /// Web en.json "goals.row.nameAndMonth".
  ///
  /// In en, this message translates to:
  /// **'{name}, {month}'**
  String goals_row_nameAndMonth(String name, String month);

  /// Web en.json "goals.row.savedOf".
  ///
  /// In en, this message translates to:
  /// **'{saved} of {target}'**
  String goals_row_savedOf(String saved, String target);

  /// Web en.json "goals.setAside".
  ///
  /// In en, this message translates to:
  /// **'Set money aside'**
  String get goals_setAside;

  /// Web en.json "goals.takeOut".
  ///
  /// In en, this message translates to:
  /// **'Take some out'**
  String get goals_takeOut;

  /// Web en.json "goals.title".
  ///
  /// In en, this message translates to:
  /// **'Goals'**
  String get goals_title;

  /// Web en.json "goals.unarchive".
  ///
  /// In en, this message translates to:
  /// **'Restore'**
  String get goals_unarchive;

  /// Web en.json "goals.unarchived".
  ///
  /// In en, this message translates to:
  /// **'The goal is restored, and is part of the month\'s plan again.'**
  String get goals_unarchived;

  /// Web en.json "goals.updated".
  ///
  /// In en, this message translates to:
  /// **'The goal is updated.'**
  String get goals_updated;

  /// Web en.json "goals.withdraw.into".
  ///
  /// In en, this message translates to:
  /// **'Into'**
  String get goals_withdraw_into;

  /// Web en.json "goals.withdraw.intoDepositHint".
  ///
  /// In en, this message translates to:
  /// **'Also records the money arriving in {account}, so its balance moves.'**
  String goals_withdraw_intoDepositHint(String account);

  /// Web en.json "goals.withdraw.intoHint".
  ///
  /// In en, this message translates to:
  /// **'Also records the transfer from {from} into {account}, so both balances move.'**
  String goals_withdraw_intoHint(String from, String account);

  /// Web en.json "goals.withdraw.intoNone".
  ///
  /// In en, this message translates to:
  /// **'Not into an account'**
  String get goals_withdraw_intoNone;

  /// Web en.json "health.allWell".
  ///
  /// In en, this message translates to:
  /// **'Nothing needs a look right now.'**
  String get health_allWell;

  /// Web en.json "health.back".
  ///
  /// In en, this message translates to:
  /// **'Back to Admin'**
  String get health_back;

  /// Web en.json "health.backupDisk".
  ///
  /// In en, this message translates to:
  /// **'Backup folder\'s disk'**
  String get health_backupDisk;

  /// Web en.json "health.backupEncrypted".
  ///
  /// In en, this message translates to:
  /// **'Encrypted'**
  String get health_backupEncrypted;

  /// Web en.json "health.backupFinished".
  ///
  /// In en, this message translates to:
  /// **'Last backup'**
  String get health_backupFinished;

  /// Web en.json "health.backupHeading".
  ///
  /// In en, this message translates to:
  /// **'Backups'**
  String get health_backupHeading;

  /// Web en.json "health.backupLabel".
  ///
  /// In en, this message translates to:
  /// **'Label'**
  String get health_backupLabel;

  /// Web en.json "health.backupSize".
  ///
  /// In en, this message translates to:
  /// **'Size'**
  String get health_backupSize;

  /// Web en.json "health.backupUnreadable".
  ///
  /// In en, this message translates to:
  /// **'There is a backup record, but it could not be read.'**
  String get health_backupUnreadable;

  /// Mobile only (l10n/mobile.en.json "health.bytes").
  ///
  /// In en, this message translates to:
  /// **'{count} bytes'**
  String health_bytes(String count);

  /// Web en.json "health.checkedAt".
  ///
  /// In en, this message translates to:
  /// **'Checked {time}'**
  String health_checkedAt(String time);

  /// Web en.json "health.connectionsKey".
  ///
  /// In en, this message translates to:
  /// **'Connections key'**
  String get health_connectionsKey;

  /// Web en.json "health.connectionsKey.ENVIRONMENT".
  ///
  /// In en, this message translates to:
  /// **'From the server’s settings file'**
  String get health_connectionsKey_ENVIRONMENT;

  /// Web en.json "health.connectionsKey.MANAGED".
  ///
  /// In en, this message translates to:
  /// **'Kept by this server'**
  String get health_connectionsKey_MANAGED;

  /// Web en.json "health.connectionsKey.UNAVAILABLE".
  ///
  /// In en, this message translates to:
  /// **'Unavailable. The server’s log says why'**
  String get health_connectionsKey_UNAVAILABLE;

  /// Web en.json "health.cuesTitle".
  ///
  /// In en, this message translates to:
  /// **'Worth a look'**
  String get health_cuesTitle;

  /// Web en.json "health.databaseDisk".
  ///
  /// In en, this message translates to:
  /// **'Database disk'**
  String get health_databaseDisk;

  /// Web en.json "health.databaseHeading".
  ///
  /// In en, this message translates to:
  /// **'Database'**
  String get health_databaseHeading;

  /// Web en.json "health.databaseSize".
  ///
  /// In en, this message translates to:
  /// **'Size'**
  String get health_databaseSize;

  /// Web en.json "health.diskFree".
  ///
  /// In en, this message translates to:
  /// **'{free} free of {total}'**
  String health_diskFree(String free, String total);

  /// Web en.json "health.diskHeading".
  ///
  /// In en, this message translates to:
  /// **'Disk space'**
  String get health_diskHeading;

  /// Web en.json "health.diskNotVisible".
  ///
  /// In en, this message translates to:
  /// **'The app can\'t see the database\'s disk, so disk space shows after a backup.'**
  String get health_diskNotVisible;

  /// Web en.json "health.diskNote".
  ///
  /// In en, this message translates to:
  /// **'As the last backup saw it. The app can\'t see the database\'s disk itself.'**
  String get health_diskNote;

  /// Web en.json "health.diskPercent".
  ///
  /// In en, this message translates to:
  /// **'{percent}% free'**
  String health_diskPercent(String percent);

  /// Web en.json "health.diskUnknown".
  ///
  /// In en, this message translates to:
  /// **'Not recorded'**
  String get health_diskUnknown;

  /// Web en.json "health.every".
  ///
  /// In en, this message translates to:
  /// **'Every {span}'**
  String health_every(String span);

  /// Web en.json "health.failure.check".
  ///
  /// In en, this message translates to:
  /// **'The copy could not be read back.'**
  String get health_failure_check;

  /// Web en.json "health.failure.database".
  ///
  /// In en, this message translates to:
  /// **'Docker or the database wasn\'t running.'**
  String get health_failure_database;

  /// Web en.json "health.failure.dump".
  ///
  /// In en, this message translates to:
  /// **'The database could not be copied.'**
  String get health_failure_dump;

  /// Web en.json "health.failure.rotation".
  ///
  /// In en, this message translates to:
  /// **'The backup was made, but old backups could not be removed.'**
  String get health_failure_rotation;

  /// Web en.json "health.failure.settings".
  ///
  /// In en, this message translates to:
  /// **'A setting or the backup folder was refused before it started.'**
  String get health_failure_settings;

  /// Web en.json "health.failure.sign".
  ///
  /// In en, this message translates to:
  /// **'The copy could not be signed.'**
  String get health_failure_sign;

  /// Web en.json "health.failure.unknown".
  ///
  /// In en, this message translates to:
  /// **'It stopped before it finished.'**
  String get health_failure_unknown;

  /// Mobile only (l10n/mobile.en.json "health.gigabytes").
  ///
  /// In en, this message translates to:
  /// **'{count} GB'**
  String health_gigabytes(String count);

  /// Web en.json "health.job.BANK_SYNC".
  ///
  /// In en, this message translates to:
  /// **'Bank sync'**
  String get health_job_BANK_SYNC;

  /// Web en.json "health.job.HOUSE_PRICE_INDEX".
  ///
  /// In en, this message translates to:
  /// **'House price index'**
  String get health_job_HOUSE_PRICE_INDEX;

  /// Web en.json "health.job.IDEMPOTENCY_PURGE".
  ///
  /// In en, this message translates to:
  /// **'Retry record clean-up'**
  String get health_job_IDEMPOTENCY_PURGE;

  /// Web en.json "health.job.INVESTMENT_PRICES".
  ///
  /// In en, this message translates to:
  /// **'Investment prices'**
  String get health_job_INVESTMENT_PRICES;

  /// Web en.json "health.job.LOG_PURGE".
  ///
  /// In en, this message translates to:
  /// **'Log clean-up'**
  String get health_job_LOG_PURGE;

  /// Web en.json "health.job.METAL_PRICES".
  ///
  /// In en, this message translates to:
  /// **'Live metal prices'**
  String get health_job_METAL_PRICES;

  /// Web en.json "health.job.METAL_PRICE_COMPRESSION".
  ///
  /// In en, this message translates to:
  /// **'Metal price tidy-up'**
  String get health_job_METAL_PRICE_COMPRESSION;

  /// Web en.json "health.job.NET_WORTH_HISTORY".
  ///
  /// In en, this message translates to:
  /// **'Net worth history'**
  String get health_job_NET_WORTH_HISTORY;

  /// Web en.json "health.job.NOTIFICATIONS".
  ///
  /// In en, this message translates to:
  /// **'Notifications'**
  String get health_job_NOTIFICATIONS;

  /// Web en.json "health.job.VEHICLE_ESTIMATES".
  ///
  /// In en, this message translates to:
  /// **'Car value estimates'**
  String get health_job_VEHICLE_ESTIMATES;

  /// Web en.json "health.job.unknown".
  ///
  /// In en, this message translates to:
  /// **'A background job'**
  String get health_job_unknown;

  /// Web en.json "health.jobsHeading".
  ///
  /// In en, this message translates to:
  /// **'Background jobs'**
  String get health_jobsHeading;

  /// Web en.json "health.jobsNote".
  ///
  /// In en, this message translates to:
  /// **'Since the server last started. A restart clears this list\'s history.'**
  String get health_jobsNote;

  /// Mobile only (l10n/mobile.en.json "health.kilobytes").
  ///
  /// In en, this message translates to:
  /// **'{count} kB'**
  String health_kilobytes(String count);

  /// Web en.json "health.largestTables".
  ///
  /// In en, this message translates to:
  /// **'Largest tables'**
  String get health_largestTables;

  /// Web en.json "health.lastAttempt".
  ///
  /// In en, this message translates to:
  /// **'Last attempt'**
  String get health_lastAttempt;

  /// Web en.json "health.lastAttemptFailed".
  ///
  /// In en, this message translates to:
  /// **'Failed {time}'**
  String health_lastAttemptFailed(String time);

  /// Web en.json "health.lastRun".
  ///
  /// In en, this message translates to:
  /// **'Last run {time}'**
  String health_lastRun(String time);

  /// Web en.json "health.lede".
  ///
  /// In en, this message translates to:
  /// **'How this server is doing. Nothing on this page changes anything.'**
  String get health_lede;

  /// Mobile only (l10n/mobile.en.json "health.megabytes").
  ///
  /// In en, this message translates to:
  /// **'{count} MB'**
  String health_megabytes(String count);

  /// Web en.json "health.no".
  ///
  /// In en, this message translates to:
  /// **'No'**
  String get health_no;

  /// Web en.json "health.noBackupHint".
  ///
  /// In en, this message translates to:
  /// **'Backups made with deploy/backup.sh show up here once one has run.'**
  String get health_noBackupHint;

  /// Web en.json "health.noBackupRecord".
  ///
  /// In en, this message translates to:
  /// **'No backup record'**
  String get health_noBackupRecord;

  /// Web en.json "health.notRecorded".
  ///
  /// In en, this message translates to:
  /// **'Not recorded'**
  String get health_notRecorded;

  /// Mobile only (l10n/mobile.en.json "health.open").
  ///
  /// In en, this message translates to:
  /// **'Storage, backups and background jobs'**
  String get health_open;

  /// Web en.json "health.postgres".
  ///
  /// In en, this message translates to:
  /// **'PostgreSQL'**
  String get health_postgres;

  /// Web en.json "health.refresh".
  ///
  /// In en, this message translates to:
  /// **'Refresh'**
  String get health_refresh;

  /// Web en.json "health.refreshing".
  ///
  /// In en, this message translates to:
  /// **'Refreshing…'**
  String get health_refreshing;

  /// Web en.json "health.result.FAILED".
  ///
  /// In en, this message translates to:
  /// **'Failed'**
  String get health_result_FAILED;

  /// Web en.json "health.result.PARTLY_FAILED".
  ///
  /// In en, this message translates to:
  /// **'Partly failed'**
  String get health_result_PARTLY_FAILED;

  /// Web en.json "health.result.SKIPPED".
  ///
  /// In en, this message translates to:
  /// **'Off'**
  String get health_result_SKIPPED;

  /// Web en.json "health.result.SUCCEEDED".
  ///
  /// In en, this message translates to:
  /// **'Worked'**
  String get health_result_SUCCEEDED;

  /// Web en.json "health.result.notYet".
  ///
  /// In en, this message translates to:
  /// **'Not run yet'**
  String get health_result_notYet;

  /// Web en.json "health.result.running".
  ///
  /// In en, this message translates to:
  /// **'Running'**
  String get health_result_running;

  /// Web en.json "health.result.unknown".
  ///
  /// In en, this message translates to:
  /// **'Ran'**
  String get health_result_unknown;

  /// Web en.json "health.rows.DEBT_PAYMENTS".
  ///
  /// In en, this message translates to:
  /// **'Debt payments'**
  String get health_rows_DEBT_PAYMENTS;

  /// Web en.json "health.rows.METAL_PRICE_READINGS".
  ///
  /// In en, this message translates to:
  /// **'Metal price readings'**
  String get health_rows_METAL_PRICE_READINGS;

  /// Web en.json "health.rows.NET_WORTH_POINTS".
  ///
  /// In en, this message translates to:
  /// **'Net worth history points'**
  String get health_rows_NET_WORTH_POINTS;

  /// Web en.json "health.rows.PHONE_SIGN_INS".
  ///
  /// In en, this message translates to:
  /// **'Phone sign-ins'**
  String get health_rows_PHONE_SIGN_INS;

  /// Web en.json "health.rows.TRANSACTIONS".
  ///
  /// In en, this message translates to:
  /// **'Transactions'**
  String get health_rows_TRANSACTIONS;

  /// Web en.json "health.rows.WEB_SESSIONS".
  ///
  /// In en, this message translates to:
  /// **'Browser sign-ins'**
  String get health_rows_WEB_SESSIONS;

  /// Web en.json "health.rows.unknown".
  ///
  /// In en, this message translates to:
  /// **'Other rows'**
  String get health_rows_unknown;

  /// Web en.json "health.rowsHeading".
  ///
  /// In en, this message translates to:
  /// **'Rows'**
  String get health_rowsHeading;

  /// Web en.json "health.schema".
  ///
  /// In en, this message translates to:
  /// **'Database schema'**
  String get health_schema;

  /// Web en.json "health.schemaApplied".
  ///
  /// In en, this message translates to:
  /// **'Applied {time}'**
  String health_schemaApplied(String time);

  /// Web en.json "health.schemaVersion".
  ///
  /// In en, this message translates to:
  /// **'Version {version}'**
  String health_schemaVersion(String version);

  /// Web en.json "health.serverHeading".
  ///
  /// In en, this message translates to:
  /// **'Server'**
  String get health_serverHeading;

  /// Web en.json "health.since".
  ///
  /// In en, this message translates to:
  /// **'Since {time}'**
  String health_since(String time);

  /// Mobile only (l10n/mobile.en.json "health.spanDay").
  ///
  /// In en, this message translates to:
  /// **'1 day'**
  String get health_spanDay;

  /// Mobile only (l10n/mobile.en.json "health.spanDays").
  ///
  /// In en, this message translates to:
  /// **'{count} days'**
  String health_spanDays(String count);

  /// Mobile only (l10n/mobile.en.json "health.spanHour").
  ///
  /// In en, this message translates to:
  /// **'1 hour'**
  String get health_spanHour;

  /// Mobile only (l10n/mobile.en.json "health.spanHours").
  ///
  /// In en, this message translates to:
  /// **'{count} hours'**
  String health_spanHours(String count);

  /// Mobile only (l10n/mobile.en.json "health.spanMinute").
  ///
  /// In en, this message translates to:
  /// **'1 minute'**
  String get health_spanMinute;

  /// Mobile only (l10n/mobile.en.json "health.spanMinutes").
  ///
  /// In en, this message translates to:
  /// **'{count} minutes'**
  String health_spanMinutes(String count);

  /// Mobile only (l10n/mobile.en.json "health.spanSeconds").
  ///
  /// In en, this message translates to:
  /// **'{count} seconds'**
  String health_spanSeconds(String count);

  /// Mobile only (l10n/mobile.en.json "health.terabytes").
  ///
  /// In en, this message translates to:
  /// **'{count} TB'**
  String health_terabytes(String count);

  /// Web en.json "health.timeZone".
  ///
  /// In en, this message translates to:
  /// **'Time zone'**
  String get health_timeZone;

  /// Web en.json "health.timeZoneNotChosen".
  ///
  /// In en, this message translates to:
  /// **'Not chosen yet'**
  String get health_timeZoneNotChosen;

  /// Web en.json "health.title".
  ///
  /// In en, this message translates to:
  /// **'System health'**
  String get health_title;

  /// Web en.json "health.upFor".
  ///
  /// In en, this message translates to:
  /// **'Running for'**
  String get health_upFor;

  /// Web en.json "health.version".
  ///
  /// In en, this message translates to:
  /// **'Version'**
  String get health_version;

  /// Web en.json "health.warning.BACKUP_DISK_LOW".
  ///
  /// In en, this message translates to:
  /// **'The backup folder\'s disk had less than {percent}% free at the last backup.'**
  String health_warning_BACKUP_DISK_LOW(String percent);

  /// Web en.json "health.warning.BACKUP_FAILED".
  ///
  /// In en, this message translates to:
  /// **'The last backup failed at {time}. Run deploy/backup.sh to see why.'**
  String health_warning_BACKUP_FAILED(String time);

  /// Web en.json "health.warning.BACKUP_OLD".
  ///
  /// In en, this message translates to:
  /// **'The last backup is more than {age} old.'**
  String health_warning_BACKUP_OLD(String age);

  /// Web en.json "health.warning.BACKUP_UNREADABLE".
  ///
  /// In en, this message translates to:
  /// **'The backup record could not be read. The next backup replaces it.'**
  String get health_warning_BACKUP_UNREADABLE;

  /// Web en.json "health.warning.DATABASE_DISK_LOW".
  ///
  /// In en, this message translates to:
  /// **'The database\'s disk had less than {percent}% free at the last backup.'**
  String health_warning_DATABASE_DISK_LOW(String percent);

  /// Web en.json "health.warning.JOB_FAILED".
  ///
  /// In en, this message translates to:
  /// **'{job} did not finish its last run cleanly. The server\'s log says why.'**
  String health_warning_JOB_FAILED(String job);

  /// Web en.json "health.warning.JOB_OVERDUE".
  ///
  /// In en, this message translates to:
  /// **'{job} has not run when it should have. The server\'s log may say why.'**
  String health_warning_JOB_OVERDUE(String job);

  /// Web en.json "health.warning.NO_BACKUP_RECORD".
  ///
  /// In en, this message translates to:
  /// **'No backup has been recorded here yet.'**
  String get health_warning_NO_BACKUP_RECORD;

  /// Web en.json "health.warning.unknown".
  ///
  /// In en, this message translates to:
  /// **'Something on this server is worth a look.'**
  String get health_warning_unknown;

  /// Web en.json "health.yes".
  ///
  /// In en, this message translates to:
  /// **'Yes'**
  String get health_yes;

  /// Web en.json "home.accounts.bank".
  ///
  /// In en, this message translates to:
  /// **'Bank'**
  String get home_accounts_bank;

  /// Web en.json "home.accounts.bankAt".
  ///
  /// In en, this message translates to:
  /// **'Bank · {time}'**
  String home_accounts_bankAt(String time);

  /// Web en.json "home.accounts.byHand".
  ///
  /// In en, this message translates to:
  /// **'By hand'**
  String get home_accounts_byHand;

  /// Web en.json "home.accounts.empty".
  ///
  /// In en, this message translates to:
  /// **'No accounts yet'**
  String get home_accounts_empty;

  /// Web en.json "home.accounts.heading".
  ///
  /// In en, this message translates to:
  /// **'Accounts'**
  String get home_accounts_heading;

  /// Web en.json "home.accounts.limit".
  ///
  /// In en, this message translates to:
  /// **'of {limit} limit'**
  String home_accounts_limit(String limit);

  /// Web en.json "home.accounts.overLimit".
  ///
  /// In en, this message translates to:
  /// **'Over the {limit} limit'**
  String home_accounts_overLimit(String limit);

  /// Web en.json "home.allCount".
  ///
  /// In en, this message translates to:
  /// **'All {count}'**
  String home_allCount(String count);

  /// Web en.json "home.bar.bills".
  ///
  /// In en, this message translates to:
  /// **'Bills'**
  String get home_bar_bills;

  /// Web en.json "home.bar.caption".
  ///
  /// In en, this message translates to:
  /// **'{month}: what comes in and where it is planned'**
  String home_bar_caption(String month);

  /// Web en.json "home.bar.comingIn".
  ///
  /// In en, this message translates to:
  /// **'Coming in {amount}'**
  String home_bar_comingIn(String amount);

  /// Web en.json "home.bar.debtPayments".
  ///
  /// In en, this message translates to:
  /// **'Debt payments'**
  String get home_bar_debtPayments;

  /// Web en.json "home.bar.empty".
  ///
  /// In en, this message translates to:
  /// **'Your paychecks and bills fill this bar'**
  String get home_bar_empty;

  /// Web en.json "home.bar.envelopes".
  ///
  /// In en, this message translates to:
  /// **'Envelopes'**
  String get home_bar_envelopes;

  /// Web en.json "home.bar.goals".
  ///
  /// In en, this message translates to:
  /// **'Goals'**
  String get home_bar_goals;

  /// Web en.json "home.bar.investments".
  ///
  /// In en, this message translates to:
  /// **'Moved to investments'**
  String get home_bar_investments;

  /// Web en.json "home.bar.left".
  ///
  /// In en, this message translates to:
  /// **'Left {amount}'**
  String home_bar_left(String amount);

  /// Web en.json "home.bar.leftHeading".
  ///
  /// In en, this message translates to:
  /// **'Left'**
  String get home_bar_leftHeading;

  /// Web en.json "home.bar.notInPlan".
  ///
  /// In en, this message translates to:
  /// **'Not in plan'**
  String get home_bar_notInPlan;

  /// Web en.json "home.bar.overspent".
  ///
  /// In en, this message translates to:
  /// **'Overspent'**
  String get home_bar_overspent;

  /// Web en.json "home.checkIn.title".
  ///
  /// In en, this message translates to:
  /// **'Weekly check-in · due Sunday'**
  String get home_checkIn_title;

  /// Web en.json "home.checkIn.titleDone".
  ///
  /// In en, this message translates to:
  /// **'Weekly check-in'**
  String get home_checkIn_titleDone;

  /// Mobile only (l10n/mobile.en.json "home.comingUp.dueToday").
  ///
  /// In en, this message translates to:
  /// **'Due today'**
  String get home_comingUp_dueToday;

  /// Mobile only (l10n/mobile.en.json "home.comingUp.dueTomorrow").
  ///
  /// In en, this message translates to:
  /// **'Due tomorrow'**
  String get home_comingUp_dueTomorrow;

  /// Web en.json "home.comingUp.empty".
  ///
  /// In en, this message translates to:
  /// **'Nothing due in the next two weeks'**
  String get home_comingUp_empty;

  /// Web en.json "home.comingUp.heading".
  ///
  /// In en, this message translates to:
  /// **'Coming up'**
  String get home_comingUp_heading;

  /// Web en.json "home.comingUp.list".
  ///
  /// In en, this message translates to:
  /// **'Coming up in the next two weeks'**
  String get home_comingUp_list;

  /// Web en.json "home.comingUp.moneyIn".
  ///
  /// In en, this message translates to:
  /// **'Money in'**
  String get home_comingUp_moneyIn;

  /// Web en.json "home.comingUp.moneyOut".
  ///
  /// In en, this message translates to:
  /// **'Money out'**
  String get home_comingUp_moneyOut;

  /// Web en.json "home.comingUp.more".
  ///
  /// In en, this message translates to:
  /// **'+{count} more'**
  String home_comingUp_more(String count);

  /// Web en.json "home.comingUp.overdue".
  ///
  /// In en, this message translates to:
  /// **'Overdue'**
  String get home_comingUp_overdue;

  /// Web en.json "home.comingUp.today".
  ///
  /// In en, this message translates to:
  /// **'Today'**
  String get home_comingUp_today;

  /// Web en.json "home.comingUp.window".
  ///
  /// In en, this message translates to:
  /// **'Next 2 weeks'**
  String get home_comingUp_window;

  /// Web en.json "home.debt.otherCurrencies".
  ///
  /// In en, this message translates to:
  /// **'and debts in {count} other currencies'**
  String home_debt_otherCurrencies(String count);

  /// Web en.json "home.debt.otherCurrencyOne".
  ///
  /// In en, this message translates to:
  /// **'and debts in 1 other currency'**
  String get home_debt_otherCurrencyOne;

  /// Mobile only (l10n/mobile.en.json "home.debt.owedAmount").
  ///
  /// In en, this message translates to:
  /// **'{owed} owed'**
  String home_debt_owedAmount(String owed);

  /// Web en.json "home.debt.seePlan".
  ///
  /// In en, this message translates to:
  /// **'See the plan'**
  String get home_debt_seePlan;

  /// Web en.json "home.envelopes.empty".
  ///
  /// In en, this message translates to:
  /// **'No envelopes for {month}'**
  String home_envelopes_empty(String month);

  /// Web en.json "home.envelopes.foot".
  ///
  /// In en, this message translates to:
  /// **'Bars show what\'s left in each envelope.'**
  String get home_envelopes_foot;

  /// Web en.json "home.envelopes.heading".
  ///
  /// In en, this message translates to:
  /// **'Envelopes'**
  String get home_envelopes_heading;

  /// Web en.json "home.envelopes.leftOf".
  ///
  /// In en, this message translates to:
  /// **'{amount} left of {total}'**
  String home_envelopes_leftOf(String amount, String total);

  /// Web en.json "home.envelopes.overBy".
  ///
  /// In en, this message translates to:
  /// **'Over by {amount}'**
  String home_envelopes_overBy(String amount);

  /// Web en.json "home.failed".
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t load this.'**
  String get home_failed;

  /// Mobile only (l10n/mobile.en.json "home.goals.all").
  ///
  /// In en, this message translates to:
  /// **'All goals ({count})'**
  String home_goals_all(String count);

  /// Web en.json "home.goals.empty".
  ///
  /// In en, this message translates to:
  /// **'No goals yet'**
  String get home_goals_empty;

  /// Web en.json "home.goalsDebt.chart".
  ///
  /// In en, this message translates to:
  /// **'What\'s owed on the plan: {owed} now, nothing by {month}'**
  String home_goalsDebt_chart(String owed, String month);

  /// Web en.json "home.goalsDebt.debtFree".
  ///
  /// In en, this message translates to:
  /// **'Debt-free {month}'**
  String home_goalsDebt_debtFree(String month);

  /// Web en.json "home.goalsDebt.goal".
  ///
  /// In en, this message translates to:
  /// **'{saved} of {target}'**
  String home_goalsDebt_goal(String saved, String target);

  /// Web en.json "home.goalsDebt.goalBy".
  ///
  /// In en, this message translates to:
  /// **'{saved} of {target} · by {month}'**
  String home_goalsDebt_goalBy(String saved, String target, String month);

  /// Web en.json "home.goalsDebt.heading".
  ///
  /// In en, this message translates to:
  /// **'Goals and debt'**
  String get home_goalsDebt_heading;

  /// Web en.json "home.goalsDebt.now".
  ///
  /// In en, this message translates to:
  /// **'Now'**
  String get home_goalsDebt_now;

  /// Web en.json "home.goalsDebt.owed".
  ///
  /// In en, this message translates to:
  /// **'{owed} owed across {count} debts'**
  String home_goalsDebt_owed(String owed, String count);

  /// Web en.json "home.goalsDebt.owedOne".
  ///
  /// In en, this message translates to:
  /// **'{owed} owed on 1 debt'**
  String home_goalsDebt_owedOne(String owed);

  /// Web en.json "home.goalsDebt.reached".
  ///
  /// In en, this message translates to:
  /// **'Reached'**
  String get home_goalsDebt_reached;

  /// Web en.json "home.hero.addPaycheck".
  ///
  /// In en, this message translates to:
  /// **'Add a paycheck'**
  String get home_hero_addPaycheck;

  /// Web en.json "home.hero.billsToPay".
  ///
  /// In en, this message translates to:
  /// **'Bills to pay'**
  String get home_hero_billsToPay;

  /// Web en.json "home.hero.comingIn".
  ///
  /// In en, this message translates to:
  /// **'Coming in'**
  String get home_hero_comingIn;

  /// Web en.json "home.hero.daysLeft".
  ///
  /// In en, this message translates to:
  /// **'{count} days to go'**
  String home_hero_daysLeft(String count);

  /// Web en.json "home.hero.daysLeftOne".
  ///
  /// In en, this message translates to:
  /// **'1 day to go'**
  String get home_hero_daysLeftOne;

  /// Web en.json "home.hero.empty".
  ///
  /// In en, this message translates to:
  /// **'Nothing planned for {month} yet.'**
  String home_hero_empty(String month);

  /// Web en.json "home.hero.failed".
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t load {month}.'**
  String home_hero_failed(String month);

  /// Web en.json "home.hero.help".
  ///
  /// In en, this message translates to:
  /// **'What\'s left is what comes in this month, less everything already planned: bills, envelopes, debt payments and goals. The bar shows each part, and the empty end is what\'s left.'**
  String get home_hero_help;

  /// Web en.json "home.hero.lastDay".
  ///
  /// In en, this message translates to:
  /// **'Last day of {month}'**
  String home_hero_lastDay(String month);

  /// Web en.json "home.hero.left".
  ///
  /// In en, this message translates to:
  /// **'{amount} left for {month}'**
  String home_hero_left(String amount, String month);

  /// Web en.json "home.hero.overPlan".
  ///
  /// In en, this message translates to:
  /// **'{amount} over plan'**
  String home_hero_overPlan(String amount);

  /// Web en.json "home.hero.plannedOut".
  ///
  /// In en, this message translates to:
  /// **'Planned out'**
  String get home_hero_plannedOut;

  /// Web en.json "home.hero.when".
  ///
  /// In en, this message translates to:
  /// **'{date} · {days}'**
  String home_hero_when(String date, String days);

  /// Web en.json "home.matched.namesMore".
  ///
  /// In en, this message translates to:
  /// **'{first}, {second} and {count} more are marked paid.'**
  String home_matched_namesMore(String first, String second, String count);

  /// Web en.json "home.matched.namesOne".
  ///
  /// In en, this message translates to:
  /// **'{name} is marked paid.'**
  String home_matched_namesOne(String name);

  /// Web en.json "home.matched.namesTwo".
  ///
  /// In en, this message translates to:
  /// **'{first} and {second} are marked paid.'**
  String home_matched_namesTwo(String first, String second);

  /// Web en.json "home.netWorth.chart".
  ///
  /// In en, this message translates to:
  /// **'Net worth: {from} on {day}, {to} today'**
  String home_netWorth_chart(String from, String day, String to);

  /// Web en.json "home.netWorth.heading".
  ///
  /// In en, this message translates to:
  /// **'Net worth'**
  String get home_netWorth_heading;

  /// Web en.json "home.netWorth.today".
  ///
  /// In en, this message translates to:
  /// **'Today'**
  String get home_netWorth_today;

  /// Mobile only (l10n/mobile.en.json "home.openCard").
  ///
  /// In en, this message translates to:
  /// **'Open {name}'**
  String home_openCard(String name);

  /// Web en.json "home.setup.continue".
  ///
  /// In en, this message translates to:
  /// **'Continue'**
  String get home_setup_continue;

  /// Web en.json "home.setup.line".
  ///
  /// In en, this message translates to:
  /// **'Set-up: {done} of 3 done'**
  String home_setup_line(String done);

  /// Web en.json "home.spending.all".
  ///
  /// In en, this message translates to:
  /// **'All categories ({count})'**
  String home_spending_all(String count);

  /// Web en.json "home.spending.empty".
  ///
  /// In en, this message translates to:
  /// **'No spending yet in {month}'**
  String home_spending_empty(String month);

  /// Web en.json "home.spending.heading".
  ///
  /// In en, this message translates to:
  /// **'Spending by category'**
  String get home_spending_heading;

  /// Web en.json "home.spending.lastMonth".
  ///
  /// In en, this message translates to:
  /// **'{month}: {amount} in all'**
  String home_spending_lastMonth(String month, String amount);

  /// Web en.json "home.spending.list".
  ///
  /// In en, this message translates to:
  /// **'Spending by category in {month}, largest first'**
  String home_spending_list(String month);

  /// Web en.json "home.spending.needsCategory".
  ///
  /// In en, this message translates to:
  /// **'{amount} needs a category ({count})'**
  String home_spending_needsCategory(String amount, String count);

  /// Web en.json "home.spending.otherCurrencies".
  ///
  /// In en, this message translates to:
  /// **'and spending in {count} other currencies'**
  String home_spending_otherCurrencies(String count);

  /// Web en.json "home.spending.otherCurrencyOne".
  ///
  /// In en, this message translates to:
  /// **'and spending in 1 other currency'**
  String get home_spending_otherCurrencyOne;

  /// Web en.json "home.spending.soFar".
  ///
  /// In en, this message translates to:
  /// **'{amount} spent so far in {month}'**
  String home_spending_soFar(String amount, String month);

  /// Web en.json "home.welcome.accountsDetail".
  ///
  /// In en, this message translates to:
  /// **'A checking account, a card, savings.'**
  String get home_welcome_accountsDetail;

  /// Web en.json "home.welcome.accountsNote".
  ///
  /// In en, this message translates to:
  /// **'Some accounts, like many mortgages, can\'t link. They work by hand.'**
  String get home_welcome_accountsNote;

  /// Web en.json "home.welcome.accountsTitle".
  ///
  /// In en, this message translates to:
  /// **'Add where your money lives'**
  String get home_welcome_accountsTitle;

  /// Web en.json "home.welcome.addAccount".
  ///
  /// In en, this message translates to:
  /// **'Add an account by hand'**
  String get home_welcome_addAccount;

  /// Web en.json "home.welcome.addBill".
  ///
  /// In en, this message translates to:
  /// **'Add a bill'**
  String get home_welcome_addBill;

  /// Web en.json "home.welcome.addEnvelope".
  ///
  /// In en, this message translates to:
  /// **'Add an envelope'**
  String get home_welcome_addEnvelope;

  /// Web en.json "home.welcome.addPaycheck".
  ///
  /// In en, this message translates to:
  /// **'Add a paycheck'**
  String get home_welcome_addPaycheck;

  /// Web en.json "home.welcome.envelopeDetail".
  ///
  /// In en, this message translates to:
  /// **'Money for things that change week to week.'**
  String get home_welcome_envelopeDetail;

  /// Web en.json "home.welcome.envelopeTitle".
  ///
  /// In en, this message translates to:
  /// **'Fill your first envelope'**
  String get home_welcome_envelopeTitle;

  /// Web en.json "home.welcome.hint".
  ///
  /// In en, this message translates to:
  /// **'Three steps. Stop any time and pick up later.'**
  String get home_welcome_hint;

  /// Web en.json "home.welcome.lede".
  ///
  /// In en, this message translates to:
  /// **'Let\'s set up your household.'**
  String get home_welcome_lede;

  /// Web en.json "home.welcome.linkBank".
  ///
  /// In en, this message translates to:
  /// **'Link a bank'**
  String get home_welcome_linkBank;

  /// Web en.json "home.welcome.planDetail".
  ///
  /// In en, this message translates to:
  /// **'Your paycheck and regular bills.'**
  String get home_welcome_planDetail;

  /// Web en.json "home.welcome.planTitle".
  ///
  /// In en, this message translates to:
  /// **'Tell it what comes in and goes out'**
  String get home_welcome_planTitle;

  /// Web en.json "home.welcome.private".
  ///
  /// In en, this message translates to:
  /// **'Your numbers stay on your server.'**
  String get home_welcome_private;

  /// Web en.json "home.welcome.privateDetail".
  ///
  /// In en, this message translates to:
  /// **'Nothing is sent anywhere unless you switch it on.'**
  String get home_welcome_privateDetail;

  /// Web en.json "home.welcome.step".
  ///
  /// In en, this message translates to:
  /// **'Step {number}'**
  String home_welcome_step(String number);

  /// Web en.json "home.welcome.stepDone".
  ///
  /// In en, this message translates to:
  /// **'Done'**
  String get home_welcome_stepDone;

  /// Web en.json "home.welcome.title".
  ///
  /// In en, this message translates to:
  /// **'Welcome, {name}'**
  String home_welcome_title(String name);

  /// Web en.json "home.welcome.viewer".
  ///
  /// In en, this message translates to:
  /// **'Your household is still being set up.'**
  String get home_welcome_viewer;

  /// Web en.json "household.baseCurrency".
  ///
  /// In en, this message translates to:
  /// **'Main currency'**
  String get household_baseCurrency;

  /// Web en.json "household.baseCurrencyFieldHint".
  ///
  /// In en, this message translates to:
  /// **'Totals use it. Accounts can still be in other currencies.'**
  String get household_baseCurrencyFieldHint;

  /// Web en.json "household.baseCurrencyHint".
  ///
  /// In en, this message translates to:
  /// **'{currency}. Totals use it.'**
  String household_baseCurrencyHint(String currency);

  /// Web en.json "household.change".
  ///
  /// In en, this message translates to:
  /// **'Change'**
  String get household_change;

  /// Web en.json "household.detailsHeading".
  ///
  /// In en, this message translates to:
  /// **'Household'**
  String get household_detailsHeading;

  /// Web en.json "household.name".
  ///
  /// In en, this message translates to:
  /// **'Name'**
  String get household_name;

  /// Web en.json "household.ownerOnlyEdit".
  ///
  /// In en, this message translates to:
  /// **'Only an owner can change these.'**
  String get household_ownerOnlyEdit;

  /// Web en.json "household.rename".
  ///
  /// In en, this message translates to:
  /// **'Rename'**
  String get household_rename;

  /// Web en.json "household.roles.heading".
  ///
  /// In en, this message translates to:
  /// **'Who can do what'**
  String get household_roles_heading;

  /// Web en.json "household.rulesLink".
  ///
  /// In en, this message translates to:
  /// **'Rules for new rows'**
  String get household_rulesLink;

  /// Web en.json "household.saved".
  ///
  /// In en, this message translates to:
  /// **'Household saved.'**
  String get household_saved;

  /// Web en.json "import.account".
  ///
  /// In en, this message translates to:
  /// **'Account'**
  String get import_account;

  /// Web en.json "import.accountDiffers".
  ///
  /// In en, this message translates to:
  /// **'This file looks like it belongs to a different account from {account}. Check you chose the right one before importing.'**
  String import_accountDiffers(String account);

  /// Web en.json "import.another".
  ///
  /// In en, this message translates to:
  /// **'Import another file'**
  String get import_another;

  /// Web en.json "import.attention".
  ///
  /// In en, this message translates to:
  /// **'Needs a look'**
  String get import_attention;

  /// Web en.json "import.attentionTruncated".
  ///
  /// In en, this message translates to:
  /// **'There are more than are shown here. The counts above include all of them.'**
  String get import_attentionTruncated;

  /// Web en.json "import.balanceAfter".
  ///
  /// In en, this message translates to:
  /// **'After this import'**
  String get import_balanceAfter;

  /// Web en.json "import.balanceAfterWithSuspected".
  ///
  /// In en, this message translates to:
  /// **'If you include every one that looks typed'**
  String get import_balanceAfterWithSuspected;

  /// Web en.json "import.balanceDiffers".
  ///
  /// In en, this message translates to:
  /// **'Those two differ. That\'s usual when your opening balance or older transactions in Nightjar Budget don\'t match the bank\'s. Worth checking before you rely on either.'**
  String get import_balanceDiffers;

  /// Web en.json "import.balanceMatches".
  ///
  /// In en, this message translates to:
  /// **'They match.'**
  String get import_balanceMatches;

  /// Web en.json "import.balanceNow".
  ///
  /// In en, this message translates to:
  /// **'Balance in Nightjar Budget now'**
  String get import_balanceNow;

  /// Web en.json "import.bankSays".
  ///
  /// In en, this message translates to:
  /// **'Your bank says the balance is {bank}. After this import, Nightjar Budget will say {after}.'**
  String import_bankSays(String bank, String after);

  /// Web en.json "import.card.addPart".
  ///
  /// In en, this message translates to:
  /// **'Add a card'**
  String get import_card_addPart;

  /// Web en.json "import.card.addsUp".
  ///
  /// In en, this message translates to:
  /// **'The parts add up.'**
  String get import_card_addsUp;

  /// Web en.json "import.card.legend".
  ///
  /// In en, this message translates to:
  /// **'Card payment, {amount} on {date}: which card?'**
  String import_card_legend(String amount, String date);

  /// Web en.json "import.card.notCard".
  ///
  /// In en, this message translates to:
  /// **'Not a card payment'**
  String get import_card_notCard;

  /// Web en.json "import.card.pairLegend".
  ///
  /// In en, this message translates to:
  /// **'Payment from {account} on {date}: same payment?'**
  String import_card_pairLegend(String account, String date);

  /// Web en.json "import.card.pairNo".
  ///
  /// In en, this message translates to:
  /// **'Not the same'**
  String get import_card_pairNo;

  /// Web en.json "import.card.pairWith".
  ///
  /// In en, this message translates to:
  /// **'Same payment as the one on {card} on {date}'**
  String import_card_pairWith(String card, String date);

  /// Web en.json "import.card.pairYes".
  ///
  /// In en, this message translates to:
  /// **'Same payment'**
  String get import_card_pairYes;

  /// Web en.json "import.card.partAmount".
  ///
  /// In en, this message translates to:
  /// **'Amount for part {n}'**
  String import_card_partAmount(String n);

  /// Web en.json "import.card.partCard".
  ///
  /// In en, this message translates to:
  /// **'Card for part {n}'**
  String import_card_partCard(String n);

  /// Web en.json "import.card.remaining".
  ///
  /// In en, this message translates to:
  /// **'Left to assign: {amount}'**
  String import_card_remaining(String amount);

  /// Web en.json "import.card.removePart".
  ///
  /// In en, this message translates to:
  /// **'Remove part'**
  String get import_card_removePart;

  /// Web en.json "import.card.split".
  ///
  /// In en, this message translates to:
  /// **'Split across cards'**
  String get import_card_split;

  /// Web en.json "import.card.suggested".
  ///
  /// In en, this message translates to:
  /// **'suggested'**
  String get import_card_suggested;

  /// Web en.json "import.cards.heading".
  ///
  /// In en, this message translates to:
  /// **'Card payments'**
  String get import_cards_heading;

  /// Web en.json "import.cards.intro".
  ///
  /// In en, this message translates to:
  /// **'These look like payments to a card. Choose where each one goes.'**
  String get import_cards_intro;

  /// Web en.json "import.cards.truncated".
  ///
  /// In en, this message translates to:
  /// **'Only the first 500 card payments are asked about. The rest import as ordinary rows.'**
  String get import_cards_truncated;

  /// Web en.json "import.cards.unresolved".
  ///
  /// In en, this message translates to:
  /// **'Answer {count} more to import.'**
  String import_cards_unresolved(String count);

  /// Web en.json "import.cellSays".
  ///
  /// In en, this message translates to:
  /// **'It says:'**
  String get import_cellSays;

  /// Web en.json "import.charset".
  ///
  /// In en, this message translates to:
  /// **'Character set'**
  String get import_charset;

  /// Web en.json "import.charsetAuto".
  ///
  /// In en, this message translates to:
  /// **'Work it out from the file'**
  String get import_charsetAuto;

  /// Web en.json "import.charsetHint".
  ///
  /// In en, this message translates to:
  /// **'The file doesn\'t say which character set it uses. Choose the one where names and accents read correctly.'**
  String get import_charsetHint;

  /// Web en.json "import.charsetQuestion".
  ///
  /// In en, this message translates to:
  /// **'Does this text look right?'**
  String get import_charsetQuestion;

  /// Web en.json "import.charsetSamples".
  ///
  /// In en, this message translates to:
  /// **'Read as {charset}'**
  String import_charsetSamples(String charset);

  /// Web en.json "import.chooseAccount".
  ///
  /// In en, this message translates to:
  /// **'Choose an account'**
  String get import_chooseAccount;

  /// Mobile only (l10n/mobile.en.json "import.chooseFile").
  ///
  /// In en, this message translates to:
  /// **'Choose a file'**
  String get import_chooseFile;

  /// Web en.json "import.chooseFormat".
  ///
  /// In en, this message translates to:
  /// **'Choose a format'**
  String get import_chooseFormat;

  /// Web en.json "import.chosenFile".
  ///
  /// In en, this message translates to:
  /// **'Selected: {size}.'**
  String import_chosenFile(String size);

  /// Web en.json "import.column".
  ///
  /// In en, this message translates to:
  /// **'Column {number}'**
  String import_column(String number);

  /// Web en.json "import.columnLabelled".
  ///
  /// In en, this message translates to:
  /// **'Column {number} · {label}'**
  String import_columnLabelled(String number, String label);

  /// Web en.json "import.columnRole".
  ///
  /// In en, this message translates to:
  /// **'What column {number} holds'**
  String import_columnRole(String number);

  /// Web en.json "import.columns".
  ///
  /// In en, this message translates to:
  /// **'Columns'**
  String get import_columns;

  /// Web en.json "import.columnsCaption".
  ///
  /// In en, this message translates to:
  /// **'The first rows of your file, with what each column holds'**
  String get import_columnsCaption;

  /// Web en.json "import.committing".
  ///
  /// In en, this message translates to:
  /// **'Importing…'**
  String get import_committing;

  /// Web en.json "import.confirm".
  ///
  /// In en, this message translates to:
  /// **'Import {count} transactions into {account}'**
  String import_confirm(String count, String account);

  /// Web en.json "import.count.duplicate".
  ///
  /// In en, this message translates to:
  /// **'Already in your ledger'**
  String get import_count_duplicate;

  /// Web en.json "import.count.new".
  ///
  /// In en, this message translates to:
  /// **'New'**
  String get import_count_new;

  /// Web en.json "import.count.suspected".
  ///
  /// In en, this message translates to:
  /// **'Look like ones you typed'**
  String get import_count_suspected;

  /// Web en.json "import.count.unreadable".
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t be read'**
  String get import_count_unreadable;

  /// Web en.json "import.count.zero".
  ///
  /// In en, this message translates to:
  /// **'For zero, skipped'**
  String get import_count_zero;

  /// Web en.json "import.dateFormat".
  ///
  /// In en, this message translates to:
  /// **'Date format'**
  String get import_dateFormat;

  /// Web en.json "import.dateFormat.compact".
  ///
  /// In en, this message translates to:
  /// **'Year, month and day together (20260803)'**
  String get import_dateFormat_compact;

  /// Web en.json "import.dateFormat.dmy".
  ///
  /// In en, this message translates to:
  /// **'Day/month/year (3/8/2026)'**
  String get import_dateFormat_dmy;

  /// Web en.json "import.dateFormat.dmyDashes".
  ///
  /// In en, this message translates to:
  /// **'Day-month-year (03-08-2026)'**
  String get import_dateFormat_dmyDashes;

  /// Web en.json "import.dateFormat.dmyDots".
  ///
  /// In en, this message translates to:
  /// **'Day.month.year (03.08.2026)'**
  String get import_dateFormat_dmyDots;

  /// Web en.json "import.dateFormat.dmyPadded".
  ///
  /// In en, this message translates to:
  /// **'Day/month/year (03/08/2026)'**
  String get import_dateFormat_dmyPadded;

  /// Web en.json "import.dateFormat.dmyShort".
  ///
  /// In en, this message translates to:
  /// **'Day/month/two-digit year (3/8/26)'**
  String get import_dateFormat_dmyShort;

  /// Web en.json "import.dateFormat.mdy".
  ///
  /// In en, this message translates to:
  /// **'Month/day/year (8/3/2026)'**
  String get import_dateFormat_mdy;

  /// Web en.json "import.dateFormat.mdyPadded".
  ///
  /// In en, this message translates to:
  /// **'Month/day/year (08/03/2026)'**
  String get import_dateFormat_mdyPadded;

  /// Web en.json "import.dateFormat.mdyQuicken".
  ///
  /// In en, this message translates to:
  /// **'Quicken style (8/3\'26)'**
  String get import_dateFormat_mdyQuicken;

  /// Web en.json "import.dateFormat.mdyShort".
  ///
  /// In en, this message translates to:
  /// **'Month/day/two-digit year (8/3/26)'**
  String get import_dateFormat_mdyShort;

  /// Web en.json "import.dateFormat.ymd".
  ///
  /// In en, this message translates to:
  /// **'Year-month-day (2026-08-03)'**
  String get import_dateFormat_ymd;

  /// Web en.json "import.dateFormatAmbiguous".
  ///
  /// In en, this message translates to:
  /// **'The dates in this file can be read more than one way. Choose how your bank writes them.'**
  String get import_dateFormatAmbiguous;

  /// Web en.json "import.dateFormatChoose".
  ///
  /// In en, this message translates to:
  /// **'Choose a date format'**
  String get import_dateFormatChoose;

  /// Web en.json "import.dateFormatHint".
  ///
  /// In en, this message translates to:
  /// **'Choose how your bank writes dates.'**
  String get import_dateFormatHint;

  /// Web en.json "import.dateRange".
  ///
  /// In en, this message translates to:
  /// **'{from} to {to}'**
  String import_dateRange(String from, String to);

  /// Web en.json "import.dates".
  ///
  /// In en, this message translates to:
  /// **'Statement dates'**
  String get import_dates;

  /// Web en.json "import.decimal.comma".
  ///
  /// In en, this message translates to:
  /// **'A comma (1,50)'**
  String get import_decimal_comma;

  /// Web en.json "import.decimal.dot".
  ///
  /// In en, this message translates to:
  /// **'A dot (1.50)'**
  String get import_decimal_dot;

  /// Web en.json "import.decimalSeparator".
  ///
  /// In en, this message translates to:
  /// **'Decimal separator'**
  String get import_decimalSeparator;

  /// Web en.json "import.delimiter".
  ///
  /// In en, this message translates to:
  /// **'Columns are separated by'**
  String get import_delimiter;

  /// Web en.json "import.delimiter.comma".
  ///
  /// In en, this message translates to:
  /// **'Commas'**
  String get import_delimiter_comma;

  /// Web en.json "import.delimiter.pipe".
  ///
  /// In en, this message translates to:
  /// **'Vertical bars'**
  String get import_delimiter_pipe;

  /// Web en.json "import.delimiter.semicolon".
  ///
  /// In en, this message translates to:
  /// **'Semicolons'**
  String get import_delimiter_semicolon;

  /// Web en.json "import.delimiter.tab".
  ///
  /// In en, this message translates to:
  /// **'Tabs'**
  String get import_delimiter_tab;

  /// Web en.json "import.directionIn".
  ///
  /// In en, this message translates to:
  /// **'Text that means money in'**
  String get import_directionIn;

  /// Web en.json "import.directionOut".
  ///
  /// In en, this message translates to:
  /// **'Text that means money out'**
  String get import_directionOut;

  /// Web en.json "import.done".
  ///
  /// In en, this message translates to:
  /// **'Imported {count} transactions into {account}.'**
  String import_done(String count, String account);

  /// Web en.json "import.doneAdopted".
  ///
  /// In en, this message translates to:
  /// **'Matched to rows you\'d recorded: {count}.'**
  String import_doneAdopted(String count);

  /// Web en.json "import.doneCardPayments".
  ///
  /// In en, this message translates to:
  /// **'Card payments recorded: {count}.'**
  String import_doneCardPayments(String count);

  /// Web en.json "import.doneDetail".
  ///
  /// In en, this message translates to:
  /// **'They\'re in Needs a category, ready for you to sort.'**
  String get import_doneDetail;

  /// Web en.json "import.dropHint".
  ///
  /// In en, this message translates to:
  /// **'Or drop the file onto this box.'**
  String get import_dropHint;

  /// Web en.json "import.duplicatesIntro".
  ///
  /// In en, this message translates to:
  /// **'Already in your ledger from an earlier import, so they\'re skipped.'**
  String get import_duplicatesIntro;

  /// Web en.json "import.excludeAll".
  ///
  /// In en, this message translates to:
  /// **'Leave all out'**
  String get import_excludeAll;

  /// Web en.json "import.file".
  ///
  /// In en, this message translates to:
  /// **'Statement file'**
  String get import_file;

  /// Web en.json "import.fileHint".
  ///
  /// In en, this message translates to:
  /// **'OFX, QFX, QIF or CSV, up to 5 MB. It is read by your own Nightjar Budget server and isn\'t kept after the import.'**
  String get import_fileHint;

  /// Web en.json "import.format".
  ///
  /// In en, this message translates to:
  /// **'Format'**
  String get import_format;

  /// Web en.json "import.format.CSV".
  ///
  /// In en, this message translates to:
  /// **'CSV (a spreadsheet export)'**
  String get import_format_CSV;

  /// Web en.json "import.format.OFX".
  ///
  /// In en, this message translates to:
  /// **'OFX or QFX'**
  String get import_format_OFX;

  /// Web en.json "import.format.QIF".
  ///
  /// In en, this message translates to:
  /// **'QIF'**
  String get import_format_QIF;

  /// Web en.json "import.formatHint".
  ///
  /// In en, this message translates to:
  /// **'Picked from the file\'s name. Change it if that\'s wrong; the file is checked either way.'**
  String get import_formatHint;

  /// Web en.json "import.goToAccounts".
  ///
  /// In en, this message translates to:
  /// **'Go to accounts'**
  String get import_goToAccounts;

  /// Web en.json "import.grouping.apostrophe".
  ///
  /// In en, this message translates to:
  /// **'An apostrophe (1\'000)'**
  String get import_grouping_apostrophe;

  /// Web en.json "import.grouping.comma".
  ///
  /// In en, this message translates to:
  /// **'A comma (1,000)'**
  String get import_grouping_comma;

  /// Web en.json "import.grouping.dot".
  ///
  /// In en, this message translates to:
  /// **'A dot (1.000)'**
  String get import_grouping_dot;

  /// Web en.json "import.grouping.narrow".
  ///
  /// In en, this message translates to:
  /// **'A narrow space'**
  String get import_grouping_narrow;

  /// Web en.json "import.grouping.nbsp".
  ///
  /// In en, this message translates to:
  /// **'A non-breaking space'**
  String get import_grouping_nbsp;

  /// Web en.json "import.grouping.none".
  ///
  /// In en, this message translates to:
  /// **'None'**
  String get import_grouping_none;

  /// Web en.json "import.grouping.space".
  ///
  /// In en, this message translates to:
  /// **'A space (1 000)'**
  String get import_grouping_space;

  /// Web en.json "import.groupingSeparator".
  ///
  /// In en, this message translates to:
  /// **'Thousands separator'**
  String get import_groupingSeparator;

  /// Web en.json "import.headerRow".
  ///
  /// In en, this message translates to:
  /// **'Header row'**
  String get import_headerRow;

  /// Web en.json "import.headerRowHint".
  ///
  /// In en, this message translates to:
  /// **'Which line holds the column names. 0 if the file has none.'**
  String get import_headerRowHint;

  /// Web en.json "import.history".
  ///
  /// In en, this message translates to:
  /// **'Recent imports'**
  String get import_history;

  /// Web en.json "import.historyCounts".
  ///
  /// In en, this message translates to:
  /// **'{imported} added · {duplicate} already there · {excluded} left out · {unreadable} unreadable'**
  String import_historyCounts(
    String imported,
    String duplicate,
    String excluded,
    String unreadable,
  );

  /// Web en.json "import.historyEmpty".
  ///
  /// In en, this message translates to:
  /// **'Nothing imported yet.'**
  String get import_historyEmpty;

  /// Web en.json "import.historyNothingLeft".
  ///
  /// In en, this message translates to:
  /// **'Nothing left to undo'**
  String get import_historyNothingLeft;

  /// Web en.json "import.historyRow".
  ///
  /// In en, this message translates to:
  /// **'{account} · {format} · {date}'**
  String import_historyRow(String account, String format, String date);

  /// Web en.json "import.historyUndo".
  ///
  /// In en, this message translates to:
  /// **'Undo'**
  String get import_historyUndo;

  /// Web en.json "import.identical".
  ///
  /// In en, this message translates to:
  /// **'Identical rows'**
  String get import_identical;

  /// Web en.json "import.identicalCount".
  ///
  /// In en, this message translates to:
  /// **'× {count}'**
  String import_identicalCount(String count);

  /// Web en.json "import.identicalIntro".
  ///
  /// In en, this message translates to:
  /// **'These rows are exactly alike, which is normal (two coffees on one day). Each one is imported.'**
  String get import_identicalIntro;

  /// Web en.json "import.include".
  ///
  /// In en, this message translates to:
  /// **'Include'**
  String get import_include;

  /// Web en.json "import.includeAll".
  ///
  /// In en, this message translates to:
  /// **'Include all'**
  String get import_includeAll;

  /// Mobile only (l10n/mobile.en.json "import.kilobytes").
  ///
  /// In en, this message translates to:
  /// **'{count} kB'**
  String import_kilobytes(String count);

  /// Web en.json "import.lede".
  ///
  /// In en, this message translates to:
  /// **'Bring in transactions from a file your bank exported. You\'ll see exactly what will be added before anything is.'**
  String get import_lede;

  /// Web en.json "import.line".
  ///
  /// In en, this message translates to:
  /// **'Line {row}'**
  String import_line(String row);

  /// Web en.json "import.lineColumn".
  ///
  /// In en, this message translates to:
  /// **'Line {row}, column {column}'**
  String import_lineColumn(String row, String column);

  /// Web en.json "import.mappingChanged".
  ///
  /// In en, this message translates to:
  /// **'This file\'s columns aren\'t the same as the last file you imported into this account. Check the settings before you update the preview.'**
  String get import_mappingChanged;

  /// Web en.json "import.mappingSaved".
  ///
  /// In en, this message translates to:
  /// **'These are the settings you saved for this account.'**
  String get import_mappingSaved;

  /// Web en.json "import.mappingSuggested".
  ///
  /// In en, this message translates to:
  /// **'Nightjar Budget guessed these settings from the file. Check them, then update the preview.'**
  String get import_mappingSuggested;

  /// Web en.json "import.moneyIn".
  ///
  /// In en, this message translates to:
  /// **'Money in'**
  String get import_moneyIn;

  /// Web en.json "import.moneyOut.columns".
  ///
  /// In en, this message translates to:
  /// **'A separate column'**
  String get import_moneyOut_columns;

  /// Web en.json "import.moneyOut.negative".
  ///
  /// In en, this message translates to:
  /// **'A negative amount'**
  String get import_moneyOut_negative;

  /// Web en.json "import.moneyOut.positive".
  ///
  /// In en, this message translates to:
  /// **'A positive amount (flip the signs)'**
  String get import_moneyOut_positive;

  /// Web en.json "import.moneyOutAs".
  ///
  /// In en, this message translates to:
  /// **'Money out appears as'**
  String get import_moneyOutAs;

  /// Web en.json "import.moneyOutColumnsHint".
  ///
  /// In en, this message translates to:
  /// **'Mark the columns below as Money out and Money in, or as In or out.'**
  String get import_moneyOutColumnsHint;

  /// Web en.json "import.moneyOutTotal".
  ///
  /// In en, this message translates to:
  /// **'Money out'**
  String get import_moneyOutTotal;

  /// Web en.json "import.noAccountsBody".
  ///
  /// In en, this message translates to:
  /// **'An import needs an account to put the transactions in. Add one first.'**
  String get import_noAccountsBody;

  /// Web en.json "import.nothingNew".
  ///
  /// In en, this message translates to:
  /// **'There\'s nothing new to add from this file.'**
  String get import_nothingNew;

  /// Web en.json "import.nothingWritten".
  ///
  /// In en, this message translates to:
  /// **'Nothing is added until you confirm.'**
  String get import_nothingWritten;

  /// Web en.json "import.outOfDate".
  ///
  /// In en, this message translates to:
  /// **'You have changed how the file is read. Update the preview to see what that does before you import.'**
  String get import_outOfDate;

  /// Mobile only (l10n/mobile.en.json "import.phone.sharedNote").
  ///
  /// In en, this message translates to:
  /// **'Received from another app. Choose the account, then preview before anything is imported.'**
  String get import_phone_sharedNote;

  /// Mobile only (l10n/mobile.en.json "import.phone.sharedUnsupported").
  ///
  /// In en, this message translates to:
  /// **'Nightjar Budget couldn\'t use what was shared. Share a CSV, OFX, QFX or QIF statement file.'**
  String get import_phone_sharedUnsupported;

  /// Web en.json "import.preview".
  ///
  /// In en, this message translates to:
  /// **'Preview the import'**
  String get import_preview;

  /// Web en.json "import.readFailed".
  ///
  /// In en, this message translates to:
  /// **'Your browser couldn\'t open that file. Try choosing it again.'**
  String get import_readFailed;

  /// Mobile only (l10n/mobile.en.json "import.readFailedPhone").
  ///
  /// In en, this message translates to:
  /// **'This phone couldn\'t open that file. Try choosing it again.'**
  String get import_readFailedPhone;

  /// Web en.json "import.ready".
  ///
  /// In en, this message translates to:
  /// **'Preview ready.'**
  String get import_ready;

  /// Web en.json "import.resembles".
  ///
  /// In en, this message translates to:
  /// **'Looks like the one already in your ledger on {date}.'**
  String import_resembles(String date);

  /// Web en.json "import.reusedIdentifier".
  ///
  /// In en, this message translates to:
  /// **'Your bank\'s file used the same reference for more than one transaction, so Nightjar Budget told them apart by date, amount and payee instead.'**
  String get import_reusedIdentifier;

  /// Web en.json "import.role.AMOUNT".
  ///
  /// In en, this message translates to:
  /// **'Amount'**
  String get import_role_AMOUNT;

  /// Web en.json "import.role.CREDIT".
  ///
  /// In en, this message translates to:
  /// **'Money in'**
  String get import_role_CREDIT;

  /// Web en.json "import.role.CURRENCY".
  ///
  /// In en, this message translates to:
  /// **'Currency'**
  String get import_role_CURRENCY;

  /// Web en.json "import.role.DATE".
  ///
  /// In en, this message translates to:
  /// **'Date'**
  String get import_role_DATE;

  /// Web en.json "import.role.DEBIT".
  ///
  /// In en, this message translates to:
  /// **'Money out'**
  String get import_role_DEBIT;

  /// Web en.json "import.role.DIRECTION".
  ///
  /// In en, this message translates to:
  /// **'In or out'**
  String get import_role_DIRECTION;

  /// Web en.json "import.role.NOTE".
  ///
  /// In en, this message translates to:
  /// **'Note'**
  String get import_role_NOTE;

  /// Web en.json "import.role.PAYEE".
  ///
  /// In en, this message translates to:
  /// **'Payee'**
  String get import_role_PAYEE;

  /// Web en.json "import.role.REFERENCE".
  ///
  /// In en, this message translates to:
  /// **'Reference'**
  String get import_role_REFERENCE;

  /// Web en.json "import.role.none".
  ///
  /// In en, this message translates to:
  /// **'Not used'**
  String get import_role_none;

  /// Web en.json "import.row.row-amount-too-large".
  ///
  /// In en, this message translates to:
  /// **'The amount is larger than Nightjar Budget records.'**
  String get import_row_row_amount_too_large;

  /// Web en.json "import.row.row-amount-too-precise".
  ///
  /// In en, this message translates to:
  /// **'The amount has more than four decimal places.'**
  String get import_row_row_amount_too_precise;

  /// Web en.json "import.row.row-amount-unreadable".
  ///
  /// In en, this message translates to:
  /// **'The amount can\'t be read.'**
  String get import_row_row_amount_unreadable;

  /// Web en.json "import.row.row-columns-short".
  ///
  /// In en, this message translates to:
  /// **'It has fewer columns than the rows around it.'**
  String get import_row_row_columns_short;

  /// Web en.json "import.row.row-currency-mismatch".
  ///
  /// In en, this message translates to:
  /// **'It\'s in a different currency from the account.'**
  String get import_row_row_currency_mismatch;

  /// Web en.json "import.row.row-date-ambiguous".
  ///
  /// In en, this message translates to:
  /// **'The date can be read more than one way.'**
  String get import_row_row_date_ambiguous;

  /// Web en.json "import.row.row-date-out-of-range".
  ///
  /// In en, this message translates to:
  /// **'The date is too far in the past or the future.'**
  String get import_row_row_date_out_of_range;

  /// Web en.json "import.row.row-date-unreadable".
  ///
  /// In en, this message translates to:
  /// **'The date can\'t be read.'**
  String get import_row_row_date_unreadable;

  /// Web en.json "import.row.row-entity-unknown".
  ///
  /// In en, this message translates to:
  /// **'It contains a character code Nightjar Budget doesn\'t recognise.'**
  String get import_row_row_entity_unknown;

  /// Web en.json "import.row.row-missing-field".
  ///
  /// In en, this message translates to:
  /// **'It\'s missing a date or an amount.'**
  String get import_row_row_missing_field;

  /// Web en.json "import.row.unknown".
  ///
  /// In en, this message translates to:
  /// **'It can\'t be read.'**
  String get import_row_unknown;

  /// Web en.json "import.rules.files".
  ///
  /// In en, this message translates to:
  /// **'→ {category}'**
  String import_rules_files(String category);

  /// Web en.json "import.rules.filesAndRenames".
  ///
  /// In en, this message translates to:
  /// **'→ {category}, renamed {name}'**
  String import_rules_filesAndRenames(String category, String name);

  /// Web en.json "import.rules.heading".
  ///
  /// In en, this message translates to:
  /// **'Filed by your rules'**
  String get import_rules_heading;

  /// Web en.json "import.rules.intro".
  ///
  /// In en, this message translates to:
  /// **'Your rules will file or rename these rows. Untick a row to save it as the file has it.'**
  String get import_rules_intro;

  /// Web en.json "import.rules.renames".
  ///
  /// In en, this message translates to:
  /// **'→ renamed {name}'**
  String import_rules_renames(String name);

  /// Web en.json "import.rules.truncated".
  ///
  /// In en, this message translates to:
  /// **'More rows are filed by your rules than are listed here.'**
  String get import_rules_truncated;

  /// Web en.json "import.same.NEW".
  ///
  /// In en, this message translates to:
  /// **'New one'**
  String get import_same_NEW;

  /// Web en.json "import.same.SAME".
  ///
  /// In en, this message translates to:
  /// **'Same one'**
  String get import_same_SAME;

  /// Web en.json "import.same.SKIP".
  ///
  /// In en, this message translates to:
  /// **'Skip'**
  String get import_same_SKIP;

  /// Web en.json "import.same.bank".
  ///
  /// In en, this message translates to:
  /// **'On the statement'**
  String get import_same_bank;

  /// Web en.json "import.same.heading".
  ///
  /// In en, this message translates to:
  /// **'Same one?'**
  String get import_same_heading;

  /// Web en.json "import.same.intro".
  ///
  /// In en, this message translates to:
  /// **'These look like rows you already recorded. Anything you leave on Skip isn\'t imported.'**
  String get import_same_intro;

  /// Web en.json "import.same.keepsDate".
  ///
  /// In en, this message translates to:
  /// **'Your row keeps its category, note and date.'**
  String get import_same_keepsDate;

  /// Web en.json "import.same.legend".
  ///
  /// In en, this message translates to:
  /// **'Is this the one you recorded?'**
  String get import_same_legend;

  /// Web en.json "import.same.notOffered".
  ///
  /// In en, this message translates to:
  /// **'The recorded row came from a statement, so it can\'t be matched again.'**
  String get import_same_notOffered;

  /// Web en.json "import.same.recorded".
  ///
  /// In en, this message translates to:
  /// **'You recorded'**
  String get import_same_recorded;

  /// Web en.json "import.same.takesDate".
  ///
  /// In en, this message translates to:
  /// **'Your row keeps its category and note, and takes the statement\'s date.'**
  String get import_same_takesDate;

  /// Web en.json "import.sample".
  ///
  /// In en, this message translates to:
  /// **'The first rows to be added'**
  String get import_sample;

  /// Web en.json "import.saveMapping".
  ///
  /// In en, this message translates to:
  /// **'Remember these settings for this account'**
  String get import_saveMapping;

  /// Web en.json "import.saveMappingHint".
  ///
  /// In en, this message translates to:
  /// **'Saved when you import, so the next file from this bank needs no setting up.'**
  String get import_saveMappingHint;

  /// Web en.json "import.stale".
  ///
  /// In en, this message translates to:
  /// **'Your ledger changed since this preview, so nothing was imported. This is the preview again, with what\'s there now.'**
  String get import_stale;

  /// Web en.json "import.staleDuplicates".
  ///
  /// In en, this message translates to:
  /// **'{count} of these were added by somebody else a moment ago.'**
  String import_staleDuplicates(String count);

  /// Web en.json "import.startOver".
  ///
  /// In en, this message translates to:
  /// **'Start over'**
  String get import_startOver;

  /// Web en.json "import.stepFile".
  ///
  /// In en, this message translates to:
  /// **'The file, and where it goes'**
  String get import_stepFile;

  /// Web en.json "import.stepMapping".
  ///
  /// In en, this message translates to:
  /// **'How to read it'**
  String get import_stepMapping;

  /// Web en.json "import.stepPreview".
  ///
  /// In en, this message translates to:
  /// **'What will be added'**
  String get import_stepPreview;

  /// Web en.json "import.summary".
  ///
  /// In en, this message translates to:
  /// **'Summary'**
  String get import_summary;

  /// Web en.json "import.suspectedIntro".
  ///
  /// In en, this message translates to:
  /// **'These look like transactions somebody already typed in, so they\'re left out unless you tick them.'**
  String get import_suspectedIntro;

  /// Web en.json "import.textCut".
  ///
  /// In en, this message translates to:
  /// **'Some payees or notes were longer than Nightjar Budget keeps, so they\'ve been shortened.'**
  String get import_textCut;

  /// Web en.json "import.title".
  ///
  /// In en, this message translates to:
  /// **'Import a statement'**
  String get import_title;

  /// Web en.json "import.tooLarge".
  ///
  /// In en, this message translates to:
  /// **'That file is larger than 5 MB, the most Nightjar Budget reads at once. Export a shorter date range from your bank and import it in parts.'**
  String get import_tooLarge;

  /// Web en.json "import.undo".
  ///
  /// In en, this message translates to:
  /// **'Undo this import'**
  String get import_undo;

  /// Web en.json "import.undoBlocked".
  ///
  /// In en, this message translates to:
  /// **'Can\'t undo this import. A card payment it wrote has since been used to pay other items. Undo that first, then try again.'**
  String get import_undoBlocked;

  /// Web en.json "import.undoHeading".
  ///
  /// In en, this message translates to:
  /// **'Undo this import?'**
  String get import_undoHeading;

  /// Web en.json "import.undoMessage".
  ///
  /// In en, this message translates to:
  /// **'This removes the {count} transactions this import added to {account}. Any of them since linked to a bill, a debt payment or an envelope lose that link. Rows you have paired into a transfer stay.'**
  String import_undoMessage(String count, String account);

  /// Web en.json "import.undone".
  ///
  /// In en, this message translates to:
  /// **'Import undone. {count} transactions removed.'**
  String import_undone(String count);

  /// Web en.json "import.unreadableIntro".
  ///
  /// In en, this message translates to:
  /// **'These lines couldn\'t be read and won\'t be imported. Fix them in the file and import it again if you need them.'**
  String get import_unreadableIntro;

  /// Web en.json "import.updatePreview".
  ///
  /// In en, this message translates to:
  /// **'Update preview'**
  String get import_updatePreview;

  /// Web en.json "import.viewLedger".
  ///
  /// In en, this message translates to:
  /// **'See them in the ledger'**
  String get import_viewLedger;

  /// Web en.json "import.viewerBody".
  ///
  /// In en, this message translates to:
  /// **'Your role in this household is read-only. An owner or a member can import a statement for you.'**
  String get import_viewerBody;

  /// Web en.json "import.viewerHeading".
  ///
  /// In en, this message translates to:
  /// **'Viewers can\'t import statements'**
  String get import_viewerHeading;

  /// Web en.json "import.working".
  ///
  /// In en, this message translates to:
  /// **'Reading the file…'**
  String get import_working;

  /// Web en.json "insights.cashBack.cards".
  ///
  /// In en, this message translates to:
  /// **'Cash back by card'**
  String get insights_cashBack_cards;

  /// Web en.json "insights.cashBack.earnedIn".
  ///
  /// In en, this message translates to:
  /// **'Earned in {year}'**
  String insights_cashBack_earnedIn(String year);

  /// Web en.json "insights.cashBack.heading".
  ///
  /// In en, this message translates to:
  /// **'Cash back'**
  String get insights_cashBack_heading;

  /// Web en.json "insights.cashBack.lastYearOf".
  ///
  /// In en, this message translates to:
  /// **'{amount} in {year}'**
  String insights_cashBack_lastYearOf(String amount, String year);

  /// Web en.json "insights.cashBack.lede".
  ///
  /// In en, this message translates to:
  /// **'Cash back recorded on your cards. It counts as money in, not as less spending.'**
  String get insights_cashBack_lede;

  /// Web en.json "insights.chart.heading".
  ///
  /// In en, this message translates to:
  /// **'Coming in and going out'**
  String get insights_chart_heading;

  /// Web en.json "insights.chart.negative".
  ///
  /// In en, this message translates to:
  /// **'Months where refunds beat spending are drawn at zero. The table has the real figure.'**
  String get insights_chart_negative;

  /// Web en.json "insights.chart.unfinished".
  ///
  /// In en, this message translates to:
  /// **'{month} isn\'t finished yet.'**
  String insights_chart_unfinished(String month);

  /// Web en.json "insights.compared.heading".
  ///
  /// In en, this message translates to:
  /// **'Compared with {month}'**
  String insights_compared_heading(String month);

  /// Web en.json "insights.compared.less".
  ///
  /// In en, this message translates to:
  /// **'{amount} less than {month}'**
  String insights_compared_less(String amount, String month);

  /// Web en.json "insights.compared.more".
  ///
  /// In en, this message translates to:
  /// **'{amount} more than {month}'**
  String insights_compared_more(String amount, String month);

  /// Web en.json "insights.compared.same".
  ///
  /// In en, this message translates to:
  /// **'Same as {month}'**
  String insights_compared_same(String month);

  /// Web en.json "insights.currency.label".
  ///
  /// In en, this message translates to:
  /// **'Currency'**
  String get insights_currency_label;

  /// Web en.json "insights.currency.note".
  ///
  /// In en, this message translates to:
  /// **'Each currency is reported separately; adding them would need an exchange rate.'**
  String get insights_currency_note;

  /// Web en.json "insights.download".
  ///
  /// In en, this message translates to:
  /// **'Download CSV'**
  String get insights_download;

  /// Web en.json "insights.downloadIncome".
  ///
  /// In en, this message translates to:
  /// **'of income and spending by month'**
  String get insights_downloadIncome;

  /// Web en.json "insights.downloadWhere".
  ///
  /// In en, this message translates to:
  /// **'of where {month} went'**
  String insights_downloadWhere(String month);

  /// Web en.json "insights.downloading".
  ///
  /// In en, this message translates to:
  /// **'Preparing the file…'**
  String get insights_downloading;

  /// Web en.json "insights.empty".
  ///
  /// In en, this message translates to:
  /// **'Nothing to show yet. Insights fill in after a month.'**
  String get insights_empty;

  /// Web en.json "insights.figures.caption".
  ///
  /// In en, this message translates to:
  /// **'Income and spending by month, {range}, in {currency}.'**
  String insights_figures_caption(String range, String currency);

  /// Web en.json "insights.figures.income".
  ///
  /// In en, this message translates to:
  /// **'Income'**
  String get insights_figures_income;

  /// Web en.json "insights.figures.kept".
  ///
  /// In en, this message translates to:
  /// **'Kept'**
  String get insights_figures_kept;

  /// Web en.json "insights.figures.month".
  ///
  /// In en, this message translates to:
  /// **'Month'**
  String get insights_figures_month;

  /// Web en.json "insights.figures.show".
  ///
  /// In en, this message translates to:
  /// **'Show as a table'**
  String get insights_figures_show;

  /// Web en.json "insights.figures.spending".
  ///
  /// In en, this message translates to:
  /// **'Spending'**
  String get insights_figures_spending;

  /// Web en.json "insights.figures.uncategorisedIn".
  ///
  /// In en, this message translates to:
  /// **'Needs a category, in'**
  String get insights_figures_uncategorisedIn;

  /// Web en.json "insights.figures.uncategorisedOut".
  ///
  /// In en, this message translates to:
  /// **'Needs a category, out'**
  String get insights_figures_uncategorisedOut;

  /// Web en.json "insights.lede".
  ///
  /// In en, this message translates to:
  /// **'How your money moved over time.'**
  String get insights_lede;

  /// Web en.json "insights.legend.income".
  ///
  /// In en, this message translates to:
  /// **'Coming in'**
  String get insights_legend_income;

  /// Web en.json "insights.legend.spending".
  ///
  /// In en, this message translates to:
  /// **'Going out'**
  String get insights_legend_spending;

  /// Mobile only (l10n/mobile.en.json "insights.monthRange").
  ///
  /// In en, this message translates to:
  /// **'{from} – {to}'**
  String insights_monthRange(String from, String to);

  /// Web en.json "insights.range.12".
  ///
  /// In en, this message translates to:
  /// **'12 months'**
  String get insights_range_12;

  /// Web en.json "insights.range.6".
  ///
  /// In en, this message translates to:
  /// **'6 months'**
  String get insights_range_6;

  /// Web en.json "insights.range.label".
  ///
  /// In en, this message translates to:
  /// **'Range'**
  String get insights_range_label;

  /// Mobile only (l10n/mobile.en.json "insights.shareFailed").
  ///
  /// In en, this message translates to:
  /// **'The share sheet could not open, so nothing was shared. Try again.'**
  String get insights_shareFailed;

  /// Web en.json "insights.soFar".
  ///
  /// In en, this message translates to:
  /// **'{month} (so far)'**
  String insights_soFar(String month);

  /// Web en.json "insights.status.allTags".
  ///
  /// In en, this message translates to:
  /// **'Showing all transactions.'**
  String get insights_status_allTags;

  /// Web en.json "insights.status.range".
  ///
  /// In en, this message translates to:
  /// **'Showing {range}.'**
  String insights_status_range(String range);

  /// Web en.json "insights.status.tag".
  ///
  /// In en, this message translates to:
  /// **'Showing transactions tagged {name}.'**
  String insights_status_tag(String name);

  /// Web en.json "insights.tag.all".
  ///
  /// In en, this message translates to:
  /// **'All transactions'**
  String get insights_tag_all;

  /// Web en.json "insights.tag.label".
  ///
  /// In en, this message translates to:
  /// **'Tag'**
  String get insights_tag_label;

  /// Web en.json "insights.tag.note".
  ///
  /// In en, this message translates to:
  /// **'Only transactions tagged {name}.'**
  String insights_tag_note(String name);

  /// Web en.json "insights.tile.income".
  ///
  /// In en, this message translates to:
  /// **'Average coming in'**
  String get insights_tile_income;

  /// Web en.json "insights.tile.kept".
  ///
  /// In en, this message translates to:
  /// **'Kept a month, on average'**
  String get insights_tile_kept;

  /// Web en.json "insights.tile.over".
  ///
  /// In en, this message translates to:
  /// **'Over {count} full months'**
  String insights_tile_over(String count);

  /// Web en.json "insights.tile.overOne".
  ///
  /// In en, this message translates to:
  /// **'Over 1 full month'**
  String get insights_tile_overOne;

  /// Web en.json "insights.tile.soFar".
  ///
  /// In en, this message translates to:
  /// **'{month} so far'**
  String insights_tile_soFar(String month);

  /// Web en.json "insights.tile.soFarBefore".
  ///
  /// In en, this message translates to:
  /// **'{month}: {amount} in all'**
  String insights_tile_soFarBefore(String month, String amount);

  /// Web en.json "insights.tile.spent".
  ///
  /// In en, this message translates to:
  /// **'Average spent a month'**
  String get insights_tile_spent;

  /// Web en.json "insights.tiles".
  ///
  /// In en, this message translates to:
  /// **'Figures for this range'**
  String get insights_tiles;

  /// Web en.json "insights.title".
  ///
  /// In en, this message translates to:
  /// **'Insights'**
  String get insights_title;

  /// Web en.json "insights.where.archived".
  ///
  /// In en, this message translates to:
  /// **'Archived'**
  String get insights_where_archived;

  /// Web en.json "insights.where.heading".
  ///
  /// In en, this message translates to:
  /// **'Where {month} went'**
  String insights_where_heading(String month);

  /// Web en.json "insights.where.hideChildren".
  ///
  /// In en, this message translates to:
  /// **'Hide what\'s in {name}'**
  String insights_where_hideChildren(String name);

  /// Web en.json "insights.where.nothing".
  ///
  /// In en, this message translates to:
  /// **'Nothing was spent in {month}.'**
  String insights_where_nothing(String month);

  /// Web en.json "insights.where.showAll".
  ///
  /// In en, this message translates to:
  /// **'Show all {count} categories'**
  String insights_where_showAll(String count);

  /// Web en.json "insights.where.showChildren".
  ///
  /// In en, this message translates to:
  /// **'Show what\'s in {name}'**
  String insights_where_showChildren(String name);

  /// Web en.json "insights.where.showFewer".
  ///
  /// In en, this message translates to:
  /// **'Show fewer categories'**
  String get insights_where_showFewer;

  /// Web en.json "insights.where.uncategorised".
  ///
  /// In en, this message translates to:
  /// **'{amount} needs a category'**
  String insights_where_uncategorised(String amount);

  /// Web en.json "invite.another".
  ///
  /// In en, this message translates to:
  /// **'Invite another person'**
  String get invite_another;

  /// Web en.json "invite.copied".
  ///
  /// In en, this message translates to:
  /// **'Link copied.'**
  String get invite_copied;

  /// Web en.json "invite.copy".
  ///
  /// In en, this message translates to:
  /// **'Copy link'**
  String get invite_copy;

  /// Web en.json "invite.copyManual".
  ///
  /// In en, this message translates to:
  /// **'The link is selected. Copy it with your keyboard.'**
  String get invite_copyManual;

  /// Web en.json "invite.create".
  ///
  /// In en, this message translates to:
  /// **'Create link'**
  String get invite_create;

  /// Web en.json "invite.creating".
  ///
  /// In en, this message translates to:
  /// **'Creating link…'**
  String get invite_creating;

  /// Web en.json "invite.credentialWarning".
  ///
  /// In en, this message translates to:
  /// **'Like a password: anyone with it joins as {role}. One use; expires {expires}.'**
  String invite_credentialWarning(String role, String expires);

  /// Web en.json "invite.email".
  ///
  /// In en, this message translates to:
  /// **'Their email address'**
  String get invite_email;

  /// Web en.json "invite.emailHint".
  ///
  /// In en, this message translates to:
  /// **'New to this instance? This becomes their sign-in address, so check it.'**
  String get invite_emailHint;

  /// Web en.json "invite.intro".
  ///
  /// In en, this message translates to:
  /// **'Create a link and send it however you like. There is no email.'**
  String get invite_intro;

  /// Web en.json "invite.linkLabel".
  ///
  /// In en, this message translates to:
  /// **'Invitation link'**
  String get invite_linkLabel;

  /// Web en.json "invite.linkUnavailable".
  ///
  /// In en, this message translates to:
  /// **'The link could not be built. Cancel this invitation and create a new one.'**
  String get invite_linkUnavailable;

  /// Web en.json "invite.revoke".
  ///
  /// In en, this message translates to:
  /// **'Revoke link'**
  String get invite_revoke;

  /// Web en.json "invite.revoked".
  ///
  /// In en, this message translates to:
  /// **'This link has been revoked and can no longer be used.'**
  String get invite_revoked;

  /// Web en.json "invite.role".
  ///
  /// In en, this message translates to:
  /// **'Their role'**
  String get invite_role;

  /// Web en.json "invite.shareIntro".
  ///
  /// In en, this message translates to:
  /// **'Share this link with {email}. This is the only time it is shown.'**
  String invite_shareIntro(String email);

  /// Web en.json "invite.title".
  ///
  /// In en, this message translates to:
  /// **'Invite someone'**
  String get invite_title;

  /// Web en.json "join.accept".
  ///
  /// In en, this message translates to:
  /// **'Accept and join'**
  String get join_accept;

  /// Web en.json "join.accountNote".
  ///
  /// In en, this message translates to:
  /// **'New? Enter a name and password. Have an account here? Leave both empty.'**
  String get join_accountNote;

  /// Web en.json "join.disclosure.heading".
  ///
  /// In en, this message translates to:
  /// **'Before you join: who can see your finances'**
  String get join_disclosure_heading;

  /// Web en.json "join.disclosure.nothingHidden".
  ///
  /// In en, this message translates to:
  /// **'Nightjar Budget doesn\'t hide it from them, and the rest of the household sees it too.'**
  String get join_disclosure_nothingHidden;

  /// Web en.json "join.disclosure.operator".
  ///
  /// In en, this message translates to:
  /// **'Whoever runs this instance can see everything: every transaction, balance and note.'**
  String get join_disclosure_operator;

  /// Web en.json "join.disclosure.trust".
  ///
  /// In en, this message translates to:
  /// **'Only join if you\'re comfortable sharing your finances with them.'**
  String get join_disclosure_trust;

  /// Mobile only (l10n/mobile.en.json "join.existingAccount").
  ///
  /// In en, this message translates to:
  /// **'I already have an account on this server'**
  String get join_existingAccount;

  /// Web en.json "join.formHeading".
  ///
  /// In en, this message translates to:
  /// **'Accept the invitation'**
  String get join_formHeading;

  /// Web en.json "join.joinedAccountCreated".
  ///
  /// In en, this message translates to:
  /// **'Your account has been created. Sign in with {email}.'**
  String join_joinedAccountCreated(String email);

  /// Web en.json "join.joinedHeading".
  ///
  /// In en, this message translates to:
  /// **'Welcome to {household}'**
  String join_joinedHeading(String household);

  /// Web en.json "join.joinedRole".
  ///
  /// In en, this message translates to:
  /// **'You joined as {role}.'**
  String join_joinedRole(String role);

  /// Web en.json "join.joinedTitle".
  ///
  /// In en, this message translates to:
  /// **'You have joined'**
  String get join_joinedTitle;

  /// Web en.json "join.joining".
  ///
  /// In en, this message translates to:
  /// **'Joining…'**
  String get join_joining;

  /// Web en.json "join.lede".
  ///
  /// In en, this message translates to:
  /// **'Someone has invited you to share a household\'s budget on this Nightjar Budget instance.'**
  String get join_lede;

  /// Web en.json "join.name".
  ///
  /// In en, this message translates to:
  /// **'Your name'**
  String get join_name;

  /// Web en.json "join.password".
  ///
  /// In en, this message translates to:
  /// **'Choose a password'**
  String get join_password;

  /// Mobile only (l10n/mobile.en.json "join.pasteHeading").
  ///
  /// In en, this message translates to:
  /// **'Paste your invitation link'**
  String get join_pasteHeading;

  /// Mobile only (l10n/mobile.en.json "join.pasteHint").
  ///
  /// In en, this message translates to:
  /// **'The link you were sent. It starts with this server\'s address and has /join/ in it.'**
  String get join_pasteHint;

  /// Mobile only (l10n/mobile.en.json "join.pasteLabel").
  ///
  /// In en, this message translates to:
  /// **'Invitation link'**
  String get join_pasteLabel;

  /// Mobile only (l10n/mobile.en.json "join.problem.notALink").
  ///
  /// In en, this message translates to:
  /// **'That isn\'t an invitation link. It\'s the server\'s address plus /join/ and a code.'**
  String get join_problem_notALink;

  /// Mobile only (l10n/mobile.en.json "join.problem.otherHost").
  ///
  /// In en, this message translates to:
  /// **'That invitation is for {host}, not your server. Change the server first if needed.'**
  String join_problem_otherHost(String host);

  /// Web en.json "join.signInNow".
  ///
  /// In en, this message translates to:
  /// **'Sign in'**
  String get join_signInNow;

  /// Web en.json "join.signedInBody".
  ///
  /// In en, this message translates to:
  /// **'Invitations can only be accepted while signed out. Sign out to accept this one.'**
  String get join_signedInBody;

  /// Web en.json "join.signedInHeading".
  ///
  /// In en, this message translates to:
  /// **'You are already signed in'**
  String get join_signedInHeading;

  /// Web en.json "join.title".
  ///
  /// In en, this message translates to:
  /// **'Join a household'**
  String get join_title;

  /// Web en.json "join.toSignIn".
  ///
  /// In en, this message translates to:
  /// **'Go to sign in'**
  String get join_toSignIn;

  /// Web en.json "join.unusableTitle".
  ///
  /// In en, this message translates to:
  /// **'This invitation cannot be used'**
  String get join_unusableTitle;

  /// Web en.json "jump.actions".
  ///
  /// In en, this message translates to:
  /// **'Do'**
  String get jump_actions;

  /// Web en.json "jump.bill".
  ///
  /// In en, this message translates to:
  /// **'Add a bill'**
  String get jump_bill;

  /// Web en.json "jump.checkIn".
  ///
  /// In en, this message translates to:
  /// **'Start check-in'**
  String get jump_checkIn;

  /// Web en.json "jump.envelope".
  ///
  /// In en, this message translates to:
  /// **'New envelope'**
  String get jump_envelope;

  /// Web en.json "jump.label".
  ///
  /// In en, this message translates to:
  /// **'Search or jump to'**
  String get jump_label;

  /// Web en.json "jump.move".
  ///
  /// In en, this message translates to:
  /// **'Move money'**
  String get jump_move;

  /// Web en.json "jump.none".
  ///
  /// In en, this message translates to:
  /// **'Nothing matches.'**
  String get jump_none;

  /// Web en.json "jump.open".
  ///
  /// In en, this message translates to:
  /// **'Search or jump to…'**
  String get jump_open;

  /// Web en.json "jump.payCard".
  ///
  /// In en, this message translates to:
  /// **'Pay a card'**
  String get jump_payCard;

  /// Web en.json "jump.payeeHint".
  ///
  /// In en, this message translates to:
  /// **'Transactions from {payee}'**
  String jump_payeeHint(String payee);

  /// Web en.json "jump.payees".
  ///
  /// In en, this message translates to:
  /// **'Payees'**
  String get jump_payees;

  /// Web en.json "jump.places".
  ///
  /// In en, this message translates to:
  /// **'Jump to'**
  String get jump_places;

  /// Mobile only (l10n/mobile.en.json "login.deviceLabel").
  ///
  /// In en, this message translates to:
  /// **'Name for this phone'**
  String get login_deviceLabel;

  /// Mobile only (l10n/mobile.en.json "login.deviceLabelHint").
  ///
  /// In en, this message translates to:
  /// **'Shown on your devices list, so you can tell which phone to sign out.'**
  String get login_deviceLabelHint;

  /// Web en.json "login.email".
  ///
  /// In en, this message translates to:
  /// **'Email address'**
  String get login_email;

  /// Web en.json "login.notice.created".
  ///
  /// In en, this message translates to:
  /// **'Your account is ready. Sign in to continue.'**
  String get login_notice_created;

  /// Web en.json "login.notice.expired".
  ///
  /// In en, this message translates to:
  /// **'Your session ended. Sign in again to continue.'**
  String get login_notice_expired;

  /// Web en.json "login.notice.joined".
  ///
  /// In en, this message translates to:
  /// **'You have joined the household. Sign in to continue.'**
  String get login_notice_joined;

  /// Web en.json "login.notice.password".
  ///
  /// In en, this message translates to:
  /// **'Password changed. Sign in again with the new one.'**
  String get login_notice_password;

  /// Web en.json "login.password".
  ///
  /// In en, this message translates to:
  /// **'Password'**
  String get login_password;

  /// Mobile only (l10n/mobile.en.json "login.passwordLoginDisabled").
  ///
  /// In en, this message translates to:
  /// **'This server has turned off password sign-in, the only way this app signs in. Use the web.'**
  String get login_passwordLoginDisabled;

  /// Mobile only (l10n/mobile.en.json "login.server").
  ///
  /// In en, this message translates to:
  /// **'Signing in to {host}'**
  String login_server(String host);

  /// Web en.json "login.signIn".
  ///
  /// In en, this message translates to:
  /// **'Sign in'**
  String get login_signIn;

  /// Web en.json "login.signingIn".
  ///
  /// In en, this message translates to:
  /// **'Signing in…'**
  String get login_signingIn;

  /// Web en.json "logs.area.APP".
  ///
  /// In en, this message translates to:
  /// **'The whole app'**
  String get logs_area_APP;

  /// Web en.json "logs.area.AUTH".
  ///
  /// In en, this message translates to:
  /// **'Sign-in and accounts'**
  String get logs_area_AUTH;

  /// Web en.json "logs.area.BANK_SYNC".
  ///
  /// In en, this message translates to:
  /// **'Bank sync'**
  String get logs_area_BANK_SYNC;

  /// Web en.json "logs.area.DEBT".
  ///
  /// In en, this message translates to:
  /// **'Debt'**
  String get logs_area_DEBT;

  /// Web en.json "logs.area.FRAMEWORK".
  ///
  /// In en, this message translates to:
  /// **'Server software'**
  String get logs_area_FRAMEWORK;

  /// Web en.json "logs.area.IMPORTS".
  ///
  /// In en, this message translates to:
  /// **'Imports'**
  String get logs_area_IMPORTS;

  /// Web en.json "logs.area.OTHER".
  ///
  /// In en, this message translates to:
  /// **'Other Nightjar Budget'**
  String get logs_area_OTHER;

  /// Web en.json "logs.area.PLANNER".
  ///
  /// In en, this message translates to:
  /// **'Planner'**
  String get logs_area_PLANNER;

  /// Web en.json "logs.area.WEB_REQUESTS".
  ///
  /// In en, this message translates to:
  /// **'Web requests'**
  String get logs_area_WEB_REQUESTS;

  /// Web en.json "logs.back".
  ///
  /// In en, this message translates to:
  /// **'Back to Admin'**
  String get logs_back;

  /// Web en.json "logs.changes.by".
  ///
  /// In en, this message translates to:
  /// **'{who} · {time}'**
  String logs_changes_by(String who, String time);

  /// Web en.json "logs.changes.downloadJson".
  ///
  /// In en, this message translates to:
  /// **'Downloaded as a JSON file'**
  String get logs_changes_downloadJson;

  /// Web en.json "logs.changes.downloadText".
  ///
  /// In en, this message translates to:
  /// **'Downloaded as a text file'**
  String get logs_changes_downloadText;

  /// Web en.json "logs.changes.empty".
  ///
  /// In en, this message translates to:
  /// **'No changes yet.'**
  String get logs_changes_empty;

  /// Web en.json "logs.changes.gone".
  ///
  /// In en, this message translates to:
  /// **'A removed account'**
  String get logs_changes_gone;

  /// Web en.json "logs.changes.heading".
  ///
  /// In en, this message translates to:
  /// **'Changes to logging'**
  String get logs_changes_heading;

  /// Web en.json "logs.changes.lede".
  ///
  /// In en, this message translates to:
  /// **'Who changed these settings or downloaded the logs. Kept for a year, whatever is set above.'**
  String get logs_changes_lede;

  /// Web en.json "logs.changes.level".
  ///
  /// In en, this message translates to:
  /// **'{area} set to {level}'**
  String logs_changes_level(String area, String level);

  /// Web en.json "logs.changes.levelNormal".
  ///
  /// In en, this message translates to:
  /// **'{area} back to normal'**
  String logs_changes_levelNormal(String area);

  /// Web en.json "logs.changes.other".
  ///
  /// In en, this message translates to:
  /// **'A change to logging'**
  String get logs_changes_other;

  /// Web en.json "logs.changes.retention".
  ///
  /// In en, this message translates to:
  /// **'Logs kept for {days} days'**
  String logs_changes_retention(String days);

  /// Web en.json "logs.changes.you".
  ///
  /// In en, this message translates to:
  /// **'You'**
  String get logs_changes_you;

  /// Web en.json "logs.download.busy".
  ///
  /// In en, this message translates to:
  /// **'Another download is still running. Try again in a moment.'**
  String get logs_download_busy;

  /// Web en.json "logs.download.failed".
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t download the logs. Try again.'**
  String get logs_download_failed;

  /// Web en.json "logs.download.heading".
  ///
  /// In en, this message translates to:
  /// **'Download'**
  String get logs_download_heading;

  /// Web en.json "logs.download.hint".
  ///
  /// In en, this message translates to:
  /// **'Downloads what the filters show, up to 5,000 entries.'**
  String get logs_download_hint;

  /// Web en.json "logs.download.json".
  ///
  /// In en, this message translates to:
  /// **'JSON file'**
  String get logs_download_json;

  /// Web en.json "logs.download.privacy".
  ///
  /// In en, this message translates to:
  /// **'No names, emails or amounts. Look it over before you share it.'**
  String get logs_download_privacy;

  /// Web en.json "logs.download.text".
  ///
  /// In en, this message translates to:
  /// **'Text file'**
  String get logs_download_text;

  /// Web en.json "logs.download.truncated".
  ///
  /// In en, this message translates to:
  /// **'Only the newest 5,000 entries were included.'**
  String get logs_download_truncated;

  /// Web en.json "logs.entry.area".
  ///
  /// In en, this message translates to:
  /// **'Area'**
  String get logs_entry_area;

  /// Web en.json "logs.entry.close".
  ///
  /// In en, this message translates to:
  /// **'Close'**
  String get logs_entry_close;

  /// Web en.json "logs.entry.correlationId".
  ///
  /// In en, this message translates to:
  /// **'Request id'**
  String get logs_entry_correlationId;

  /// Web en.json "logs.entry.exception".
  ///
  /// In en, this message translates to:
  /// **'Error details'**
  String get logs_entry_exception;

  /// Web en.json "logs.entry.heading".
  ///
  /// In en, this message translates to:
  /// **'Log entry'**
  String get logs_entry_heading;

  /// Web en.json "logs.entry.level".
  ///
  /// In en, this message translates to:
  /// **'Level'**
  String get logs_entry_level;

  /// Web en.json "logs.entry.logger".
  ///
  /// In en, this message translates to:
  /// **'Logger'**
  String get logs_entry_logger;

  /// Web en.json "logs.entry.message".
  ///
  /// In en, this message translates to:
  /// **'Message'**
  String get logs_entry_message;

  /// Web en.json "logs.entry.noCorrelationId".
  ///
  /// In en, this message translates to:
  /// **'None'**
  String get logs_entry_noCorrelationId;

  /// Web en.json "logs.entry.showRequest".
  ///
  /// In en, this message translates to:
  /// **'Show everything from this request'**
  String get logs_entry_showRequest;

  /// Web en.json "logs.entry.thread".
  ///
  /// In en, this message translates to:
  /// **'Thread'**
  String get logs_entry_thread;

  /// Web en.json "logs.entry.time".
  ///
  /// In en, this message translates to:
  /// **'Time'**
  String get logs_entry_time;

  /// Web en.json "logs.filters.area".
  ///
  /// In en, this message translates to:
  /// **'Area'**
  String get logs_filters_area;

  /// Web en.json "logs.filters.area.ALL".
  ///
  /// In en, this message translates to:
  /// **'All areas'**
  String get logs_filters_area_ALL;

  /// Web en.json "logs.filters.clear".
  ///
  /// In en, this message translates to:
  /// **'Clear'**
  String get logs_filters_clear;

  /// Web en.json "logs.filters.heading".
  ///
  /// In en, this message translates to:
  /// **'Filters'**
  String get logs_filters_heading;

  /// Web en.json "logs.filters.level".
  ///
  /// In en, this message translates to:
  /// **'Level'**
  String get logs_filters_level;

  /// Web en.json "logs.filters.level.ALL".
  ///
  /// In en, this message translates to:
  /// **'Everything'**
  String get logs_filters_level_ALL;

  /// Web en.json "logs.filters.level.DEBUG".
  ///
  /// In en, this message translates to:
  /// **'Debug and above'**
  String get logs_filters_level_DEBUG;

  /// Web en.json "logs.filters.level.ERROR".
  ///
  /// In en, this message translates to:
  /// **'Errors only'**
  String get logs_filters_level_ERROR;

  /// Web en.json "logs.filters.level.INFO".
  ///
  /// In en, this message translates to:
  /// **'Info and above'**
  String get logs_filters_level_INFO;

  /// Web en.json "logs.filters.level.WARN".
  ///
  /// In en, this message translates to:
  /// **'Warnings and errors'**
  String get logs_filters_level_WARN;

  /// Web en.json "logs.filters.oneRequest".
  ///
  /// In en, this message translates to:
  /// **'Showing one request'**
  String get logs_filters_oneRequest;

  /// Web en.json "logs.filters.search".
  ///
  /// In en, this message translates to:
  /// **'Search'**
  String get logs_filters_search;

  /// Web en.json "logs.filters.searchHint".
  ///
  /// In en, this message translates to:
  /// **'A word from the message'**
  String get logs_filters_searchHint;

  /// Web en.json "logs.filters.time".
  ///
  /// In en, this message translates to:
  /// **'Time'**
  String get logs_filters_time;

  /// Web en.json "logs.filters.time.DAY".
  ///
  /// In en, this message translates to:
  /// **'Last 24 hours'**
  String get logs_filters_time_DAY;

  /// Web en.json "logs.filters.time.FORTNIGHT".
  ///
  /// In en, this message translates to:
  /// **'Last 14 days'**
  String get logs_filters_time_FORTNIGHT;

  /// Web en.json "logs.filters.time.HOUR".
  ///
  /// In en, this message translates to:
  /// **'Last hour'**
  String get logs_filters_time_HOUR;

  /// Web en.json "logs.filters.time.MONTH".
  ///
  /// In en, this message translates to:
  /// **'Last 30 days'**
  String get logs_filters_time_MONTH;

  /// Web en.json "logs.filters.time.QUARTER".
  ///
  /// In en, this message translates to:
  /// **'Last 90 days'**
  String get logs_filters_time_QUARTER;

  /// Web en.json "logs.lede".
  ///
  /// In en, this message translates to:
  /// **'What the server did. Only the administrator can see this.'**
  String get logs_lede;

  /// Web en.json "logs.level.DEBUG".
  ///
  /// In en, this message translates to:
  /// **'Debug'**
  String get logs_level_DEBUG;

  /// Web en.json "logs.level.ERROR".
  ///
  /// In en, this message translates to:
  /// **'Error'**
  String get logs_level_ERROR;

  /// Web en.json "logs.level.INFO".
  ///
  /// In en, this message translates to:
  /// **'Info'**
  String get logs_level_INFO;

  /// Web en.json "logs.level.TRACE".
  ///
  /// In en, this message translates to:
  /// **'Trace'**
  String get logs_level_TRACE;

  /// Web en.json "logs.level.WARN".
  ///
  /// In en, this message translates to:
  /// **'Warning'**
  String get logs_level_WARN;

  /// Web en.json "logs.list.count".
  ///
  /// In en, this message translates to:
  /// **'Entries: {count}'**
  String logs_list_count(String count);

  /// Web en.json "logs.list.empty".
  ///
  /// In en, this message translates to:
  /// **'Nothing logged in this time.'**
  String get logs_list_empty;

  /// Web en.json "logs.list.heading".
  ///
  /// In en, this message translates to:
  /// **'Entries'**
  String get logs_list_heading;

  /// Web en.json "logs.list.loadFailed".
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t load the logs. Try again.'**
  String get logs_list_loadFailed;

  /// Web en.json "logs.list.newer".
  ///
  /// In en, this message translates to:
  /// **'Newer'**
  String get logs_list_newer;

  /// Web en.json "logs.list.older".
  ///
  /// In en, this message translates to:
  /// **'Older'**
  String get logs_list_older;

  /// Web en.json "logs.list.retry".
  ///
  /// In en, this message translates to:
  /// **'Try again'**
  String get logs_list_retry;

  /// Mobile only (l10n/mobile.en.json "logs.phone.back").
  ///
  /// In en, this message translates to:
  /// **'Back to Logs'**
  String get logs_phone_back;

  /// Mobile only (l10n/mobile.en.json "logs.phone.entryGone").
  ///
  /// In en, this message translates to:
  /// **'This entry is no longer kept. It may have been cleaned up.'**
  String get logs_phone_entryGone;

  /// Mobile only (l10n/mobile.en.json "logs.phone.notOnServer").
  ///
  /// In en, this message translates to:
  /// **'This server doesn\'t have Logs yet. Update it to the latest release.'**
  String get logs_phone_notOnServer;

  /// Mobile only (l10n/mobile.en.json "logs.phone.pageOf").
  ///
  /// In en, this message translates to:
  /// **'Page {page} of {pages}'**
  String logs_phone_pageOf(String page, String pages);

  /// Web en.json "logs.settings.detail.apply".
  ///
  /// In en, this message translates to:
  /// **'Apply'**
  String get logs_settings_detail_apply;

  /// Web en.json "logs.settings.detail.duration".
  ///
  /// In en, this message translates to:
  /// **'For how long'**
  String get logs_settings_detail_duration;

  /// Web en.json "logs.settings.detail.heading".
  ///
  /// In en, this message translates to:
  /// **'Detail'**
  String get logs_settings_detail_heading;

  /// Web en.json "logs.settings.detail.lede".
  ///
  /// In en, this message translates to:
  /// **'More detail helps find a problem. Debug and Trace switch off by themselves.'**
  String get logs_settings_detail_lede;

  /// Web en.json "logs.settings.detail.levelFor".
  ///
  /// In en, this message translates to:
  /// **'Level: {area}'**
  String logs_settings_detail_levelFor(String area);

  /// Web en.json "logs.settings.detail.normal".
  ///
  /// In en, this message translates to:
  /// **'Back to normal'**
  String get logs_settings_detail_normal;

  /// Web en.json "logs.settings.detail.saved".
  ///
  /// In en, this message translates to:
  /// **'Saved.'**
  String get logs_settings_detail_saved;

  /// Web en.json "logs.settings.detail.until".
  ///
  /// In en, this message translates to:
  /// **'{level} until {time}, then back to normal'**
  String logs_settings_detail_until(String level, String time);

  /// Web en.json "logs.settings.heading".
  ///
  /// In en, this message translates to:
  /// **'Log settings'**
  String get logs_settings_heading;

  /// Web en.json "logs.settings.retention.heading".
  ///
  /// In en, this message translates to:
  /// **'Keep logs for'**
  String get logs_settings_retention_heading;

  /// Web en.json "logs.settings.retention.hint".
  ///
  /// In en, this message translates to:
  /// **'From {min} to {max} days. Older entries are deleted.'**
  String logs_settings_retention_hint(String min, String max);

  /// Web en.json "logs.settings.retention.invalid".
  ///
  /// In en, this message translates to:
  /// **'Enter a number of days from {min} to {max}.'**
  String logs_settings_retention_invalid(String min, String max);

  /// Web en.json "logs.settings.retention.label".
  ///
  /// In en, this message translates to:
  /// **'Days'**
  String get logs_settings_retention_label;

  /// Web en.json "logs.settings.retention.save".
  ///
  /// In en, this message translates to:
  /// **'Save'**
  String get logs_settings_retention_save;

  /// Web en.json "logs.settings.retention.saved".
  ///
  /// In en, this message translates to:
  /// **'Saved. Logs are kept for {days} days.'**
  String logs_settings_retention_saved(String days);

  /// Web en.json "logs.settings.retention.stale".
  ///
  /// In en, this message translates to:
  /// **'Someone else changed this. The latest is shown.'**
  String get logs_settings_retention_stale;

  /// Web en.json "logs.settings.saveFailed".
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t save. Try again.'**
  String get logs_settings_saveFailed;

  /// Web en.json "logs.settings.storage.bytes".
  ///
  /// In en, this message translates to:
  /// **'Space used'**
  String get logs_settings_storage_bytes;

  /// Web en.json "logs.settings.storage.dropped".
  ///
  /// In en, this message translates to:
  /// **'Entries skipped while busy'**
  String get logs_settings_storage_dropped;

  /// Web en.json "logs.settings.storage.heading".
  ///
  /// In en, this message translates to:
  /// **'Storage'**
  String get logs_settings_storage_heading;

  /// Web en.json "logs.settings.storage.maxRows".
  ///
  /// In en, this message translates to:
  /// **'Most entries kept'**
  String get logs_settings_storage_maxRows;

  /// Web en.json "logs.settings.storage.none".
  ///
  /// In en, this message translates to:
  /// **'None yet'**
  String get logs_settings_storage_none;

  /// Web en.json "logs.settings.storage.oldest".
  ///
  /// In en, this message translates to:
  /// **'Oldest entry'**
  String get logs_settings_storage_oldest;

  /// Web en.json "logs.settings.storage.rows".
  ///
  /// In en, this message translates to:
  /// **'Entries stored'**
  String get logs_settings_storage_rows;

  /// Web en.json "logs.title".
  ///
  /// In en, this message translates to:
  /// **'Logs'**
  String get logs_title;

  /// Web en.json "members.count.many".
  ///
  /// In en, this message translates to:
  /// **'{count} people'**
  String members_count_many(String count);

  /// Web en.json "members.count.one".
  ///
  /// In en, this message translates to:
  /// **'1 person'**
  String get members_count_one;

  /// Web en.json "members.heading".
  ///
  /// In en, this message translates to:
  /// **'People'**
  String get members_heading;

  /// Web en.json "members.invite".
  ///
  /// In en, this message translates to:
  /// **'Invite someone'**
  String get members_invite;

  /// Web en.json "members.joined".
  ///
  /// In en, this message translates to:
  /// **'joined {date}'**
  String members_joined(String date);

  /// Web en.json "members.leave".
  ///
  /// In en, this message translates to:
  /// **'Leave'**
  String get members_leave;

  /// Web en.json "members.leaveHeading".
  ///
  /// In en, this message translates to:
  /// **'Leave this household?'**
  String get members_leaveHeading;

  /// Web en.json "members.leaveMessage".
  ///
  /// In en, this message translates to:
  /// **'You\'ll lose access straight away. Your records stay; you\'d need a new invitation.'**
  String get members_leaveMessage;

  /// Web en.json "members.remove".
  ///
  /// In en, this message translates to:
  /// **'Remove'**
  String get members_remove;

  /// Web en.json "members.removeHeading".
  ///
  /// In en, this message translates to:
  /// **'Remove {name}?'**
  String members_removeHeading(String name);

  /// Web en.json "members.removeMessage".
  ///
  /// In en, this message translates to:
  /// **'{name} loses access straight away and is signed out everywhere. Their records stay.'**
  String members_removeMessage(String name);

  /// Web en.json "members.roleConfirm.MEMBER".
  ///
  /// In en, this message translates to:
  /// **'Make member'**
  String get members_roleConfirm_MEMBER;

  /// Web en.json "members.roleConfirm.OWNER".
  ///
  /// In en, this message translates to:
  /// **'Make owner'**
  String get members_roleConfirm_OWNER;

  /// Web en.json "members.roleConfirm.VIEWER".
  ///
  /// In en, this message translates to:
  /// **'Make viewer'**
  String get members_roleConfirm_VIEWER;

  /// Web en.json "members.roleFor".
  ///
  /// In en, this message translates to:
  /// **'Role for {name}'**
  String members_roleFor(String name);

  /// Web en.json "members.roleHeading.MEMBER".
  ///
  /// In en, this message translates to:
  /// **'Make {name} a member?'**
  String members_roleHeading_MEMBER(String name);

  /// Web en.json "members.roleHeading.OWNER".
  ///
  /// In en, this message translates to:
  /// **'Make {name} an owner?'**
  String members_roleHeading_OWNER(String name);

  /// Web en.json "members.roleHeading.VIEWER".
  ///
  /// In en, this message translates to:
  /// **'Make {name} a viewer?'**
  String members_roleHeading_VIEWER(String name);

  /// Web en.json "members.roleMessage.MEMBER".
  ///
  /// In en, this message translates to:
  /// **'Members can see and change the household\'s money.'**
  String get members_roleMessage_MEMBER;

  /// Web en.json "members.roleMessage.OWNER".
  ///
  /// In en, this message translates to:
  /// **'Owners can do everything, including inviting and removing people.'**
  String get members_roleMessage_OWNER;

  /// Web en.json "members.roleMessage.VIEWER".
  ///
  /// In en, this message translates to:
  /// **'Viewers can see everything but can\'t change anything.'**
  String get members_roleMessage_VIEWER;

  /// Web en.json "members.seesBoth".
  ///
  /// In en, this message translates to:
  /// **'Sees {currency}, in {language}'**
  String members_seesBoth(String currency, String language);

  /// Web en.json "members.seesCurrency".
  ///
  /// In en, this message translates to:
  /// **'Sees {currency}'**
  String members_seesCurrency(String currency);

  /// Web en.json "members.seesLanguage".
  ///
  /// In en, this message translates to:
  /// **'Sees it in {language}'**
  String members_seesLanguage(String language);

  /// Web en.json "members.soleOwner".
  ///
  /// In en, this message translates to:
  /// **'You are the only owner. Make someone else an owner before you can leave.'**
  String get members_soleOwner;

  /// Web en.json "members.you".
  ///
  /// In en, this message translates to:
  /// **'(you)'**
  String get members_you;

  /// Web en.json "moneyFlow.from".
  ///
  /// In en, this message translates to:
  /// **'From {account}'**
  String moneyFlow_from(String account);

  /// Web en.json "moneyFlow.notFromAnAccount".
  ///
  /// In en, this message translates to:
  /// **'Not from an account'**
  String get moneyFlow_notFromAnAccount;

  /// Web en.json "moneyFlow.paidFrom".
  ///
  /// In en, this message translates to:
  /// **'Paid from {account}'**
  String moneyFlow_paidFrom(String account);

  /// Mobile only (l10n/mobile.en.json "more.about").
  ///
  /// In en, this message translates to:
  /// **'About'**
  String get more_about;

  /// Mobile only (l10n/mobile.en.json "more.appVersion").
  ///
  /// In en, this message translates to:
  /// **'This app'**
  String get more_appVersion;

  /// Mobile only (l10n/mobile.en.json "more.changeServer").
  ///
  /// In en, this message translates to:
  /// **'Change server'**
  String get more_changeServer;

  /// Mobile only (l10n/mobile.en.json "more.changeServerHeading").
  ///
  /// In en, this message translates to:
  /// **'Change server?'**
  String get more_changeServerHeading;

  /// Mobile only (l10n/mobile.en.json "more.changeServerMessage").
  ///
  /// In en, this message translates to:
  /// **'You\'ll be signed out of {host} and local data erased. Household data stays on the server.'**
  String more_changeServerMessage(String host);

  /// Mobile only (l10n/mobile.en.json "more.questionOne").
  ///
  /// In en, this message translates to:
  /// **'1 question'**
  String get more_questionOne;

  /// Mobile only (l10n/mobile.en.json "more.questions").
  ///
  /// In en, this message translates to:
  /// **'{count} questions'**
  String more_questions(String count);

  /// Mobile only (l10n/mobile.en.json "more.ruleOne").
  ///
  /// In en, this message translates to:
  /// **'1 rule'**
  String get more_ruleOne;

  /// Mobile only (l10n/mobile.en.json "more.rules").
  ///
  /// In en, this message translates to:
  /// **'{count} rules'**
  String more_rules(String count);

  /// Mobile only (l10n/mobile.en.json "more.server").
  ///
  /// In en, this message translates to:
  /// **'Server'**
  String get more_server;

  /// Mobile only (l10n/mobile.en.json "more.serverVersion").
  ///
  /// In en, this message translates to:
  /// **'Your server'**
  String get more_serverVersion;

  /// Mobile only (l10n/mobile.en.json "more.signOutHeading").
  ///
  /// In en, this message translates to:
  /// **'Sign out?'**
  String get more_signOutHeading;

  /// Mobile only (l10n/mobile.en.json "more.signOutMessage").
  ///
  /// In en, this message translates to:
  /// **'This phone\'s Nightjar Budget data is erased. Household data stays on the server.'**
  String get more_signOutMessage;

  /// Mobile only (l10n/mobile.en.json "more.thisServer").
  ///
  /// In en, this message translates to:
  /// **'This server'**
  String get more_thisServer;

  /// Mobile only (l10n/mobile.en.json "more.title").
  ///
  /// In en, this message translates to:
  /// **'More'**
  String get more_title;

  /// Mobile only (l10n/mobile.en.json "more.yourMoney").
  ///
  /// In en, this message translates to:
  /// **'Your money'**
  String get more_yourMoney;

  /// Web en.json "moves.added".
  ///
  /// In en, this message translates to:
  /// **'Added from {account}'**
  String moves_added(String account);

  /// Web en.json "moves.addedNotice".
  ///
  /// In en, this message translates to:
  /// **'Added {amount} from {account}.'**
  String moves_addedNotice(String amount, String account);

  /// Web en.json "moves.field.cameFrom".
  ///
  /// In en, this message translates to:
  /// **'Came from an investment'**
  String get moves_field_cameFrom;

  /// Web en.json "moves.field.movedTo".
  ///
  /// In en, this message translates to:
  /// **'Moved to an investment'**
  String get moves_field_movedTo;

  /// Web en.json "moves.field.recorded".
  ///
  /// In en, this message translates to:
  /// **'Added from the investment. Undo it there.'**
  String get moves_field_recorded;

  /// Web en.json "moves.filed".
  ///
  /// In en, this message translates to:
  /// **'Saved. It\'s money moved, not spending or income.'**
  String get moves_filed;

  /// Web en.json "moves.growth".
  ///
  /// In en, this message translates to:
  /// **'Since {date} you put in {putIn}, took out {takenOut}, and it grew {growth} (worked out).'**
  String moves_growth(String date, String putIn, String takenOut, String growth);

  /// Web en.json "moves.growthDown".
  ///
  /// In en, this message translates to:
  /// **'Since {date} you put in {putIn}, took out {takenOut}, and it fell {growth} (worked out).'**
  String moves_growthDown(String date, String putIn, String takenOut, String growth);

  /// Web en.json "moves.growthNone".
  ///
  /// In en, this message translates to:
  /// **'Since {date} you put in {putIn} and took out {takenOut}.'**
  String moves_growthNone(String date, String putIn, String takenOut);

  /// Web en.json "moves.notAMove".
  ///
  /// In en, this message translates to:
  /// **'Not an investment move'**
  String get moves_notAMove;

  /// Web en.json "moves.open".
  ///
  /// In en, this message translates to:
  /// **'Add or take out money'**
  String get moves_open;

  /// Web en.json "moves.row.cameFrom".
  ///
  /// In en, this message translates to:
  /// **'Came from {name}'**
  String moves_row_cameFrom(String name);

  /// Web en.json "moves.row.movedTo".
  ///
  /// In en, this message translates to:
  /// **'Moved to {name}'**
  String moves_row_movedTo(String name);

  /// Web en.json "moves.rule.CASH_LINE".
  ///
  /// In en, this message translates to:
  /// **'Its cash goes up or down by this.'**
  String get moves_rule_CASH_LINE;

  /// Web en.json "moves.rule.FROM_BANK".
  ///
  /// In en, this message translates to:
  /// **'Value comes from your bank. This only files the money.'**
  String get moves_rule_FROM_BANK;

  /// Web en.json "moves.rule.VALUE_ENTRY".
  ///
  /// In en, this message translates to:
  /// **'Value updated by this.'**
  String get moves_rule_VALUE_ENTRY;

  /// Web en.json "moves.ruleOption".
  ///
  /// In en, this message translates to:
  /// **'Money moved: {name}'**
  String moves_ruleOption(String name);

  /// Web en.json "moves.sheet.add".
  ///
  /// In en, this message translates to:
  /// **'Add money'**
  String get moves_sheet_add;

  /// Web en.json "moves.sheet.amount".
  ///
  /// In en, this message translates to:
  /// **'Amount ({currency})'**
  String moves_sheet_amount(String currency);

  /// Web en.json "moves.sheet.chooseAccount".
  ///
  /// In en, this message translates to:
  /// **'Choose an account'**
  String get moves_sheet_chooseAccount;

  /// Web en.json "moves.sheet.chooseInvestment".
  ///
  /// In en, this message translates to:
  /// **'Choose an investment'**
  String get moves_sheet_chooseInvestment;

  /// Web en.json "moves.sheet.date".
  ///
  /// In en, this message translates to:
  /// **'Date'**
  String get moves_sheet_date;

  /// Web en.json "moves.sheet.direction".
  ///
  /// In en, this message translates to:
  /// **'Which way'**
  String get moves_sheet_direction;

  /// Web en.json "moves.sheet.from".
  ///
  /// In en, this message translates to:
  /// **'From'**
  String get moves_sheet_from;

  /// Web en.json "moves.sheet.into".
  ///
  /// In en, this message translates to:
  /// **'Into'**
  String get moves_sheet_into;

  /// Web en.json "moves.sheet.investment".
  ///
  /// In en, this message translates to:
  /// **'Investment'**
  String get moves_sheet_investment;

  /// Web en.json "moves.sheet.noAccounts".
  ///
  /// In en, this message translates to:
  /// **'No open account in {currency}.'**
  String moves_sheet_noAccounts(String currency);

  /// Web en.json "moves.sheet.none".
  ///
  /// In en, this message translates to:
  /// **'No investment in {currency} yet. Add one in Assets.'**
  String moves_sheet_none(String currency);

  /// Web en.json "moves.sheet.rowLede".
  ///
  /// In en, this message translates to:
  /// **'{amount} at {payee}. It won\'t count as spending or income.'**
  String moves_sheet_rowLede(String amount, String payee);

  /// Web en.json "moves.sheet.saveAdd".
  ///
  /// In en, this message translates to:
  /// **'Add money'**
  String get moves_sheet_saveAdd;

  /// Web en.json "moves.sheet.saveTakeOut".
  ///
  /// In en, this message translates to:
  /// **'Take money out'**
  String get moves_sheet_saveTakeOut;

  /// Web en.json "moves.sheet.takeOut".
  ///
  /// In en, this message translates to:
  /// **'Take money out'**
  String get moves_sheet_takeOut;

  /// Web en.json "moves.sheet.title".
  ///
  /// In en, this message translates to:
  /// **'Move money: {name}'**
  String moves_sheet_title(String name);

  /// Web en.json "moves.takenOut".
  ///
  /// In en, this message translates to:
  /// **'Taken out to {account}'**
  String moves_takenOut(String account);

  /// Web en.json "moves.takenOutNotice".
  ///
  /// In en, this message translates to:
  /// **'Took {amount} out to {account}.'**
  String moves_takenOutNotice(String amount, String account);

  /// Web en.json "moves.undo".
  ///
  /// In en, this message translates to:
  /// **'Undo'**
  String get moves_undo;

  /// Web en.json "moves.undoFor".
  ///
  /// In en, this message translates to:
  /// **'Undo {what}'**
  String moves_undoFor(String what);

  /// Web en.json "moves.undone".
  ///
  /// In en, this message translates to:
  /// **'Undone.'**
  String get moves_undone;

  /// Web en.json "moves.unfiled".
  ///
  /// In en, this message translates to:
  /// **'It needs a category again.'**
  String get moves_unfiled;

  /// Web en.json "nav.admin".
  ///
  /// In en, this message translates to:
  /// **'Admin'**
  String get nav_admin;

  /// Web en.json "nav.categories".
  ///
  /// In en, this message translates to:
  /// **'Categories'**
  String get nav_categories;

  /// Web en.json "nav.debtPlan".
  ///
  /// In en, this message translates to:
  /// **'Debt plan'**
  String get nav_debtPlan;

  /// Web en.json "nav.devices".
  ///
  /// In en, this message translates to:
  /// **'Devices'**
  String get nav_devices;

  /// Web en.json "nav.home".
  ///
  /// In en, this message translates to:
  /// **'Home'**
  String get nav_home;

  /// Web en.json "nav.household".
  ///
  /// In en, this message translates to:
  /// **'Household'**
  String get nav_household;

  /// Mobile only (l10n/mobile.en.json "nav.import").
  ///
  /// In en, this message translates to:
  /// **'Import'**
  String get nav_import;

  /// Web en.json "nav.insights".
  ///
  /// In en, this message translates to:
  /// **'Insights'**
  String get nav_insights;

  /// Web en.json "nav.label".
  ///
  /// In en, this message translates to:
  /// **'Main'**
  String get nav_label;

  /// Web en.json "nav.more".
  ///
  /// In en, this message translates to:
  /// **'More'**
  String get nav_more;

  /// Web en.json "nav.preferences".
  ///
  /// In en, this message translates to:
  /// **'Preferences'**
  String get nav_preferences;

  /// Web en.json "nav.signOut".
  ///
  /// In en, this message translates to:
  /// **'Sign out'**
  String get nav_signOut;

  /// Web en.json "nav.transactions".
  ///
  /// In en, this message translates to:
  /// **'Transactions'**
  String get nav_transactions;

  /// Web en.json "nav.whatsNew".
  ///
  /// In en, this message translates to:
  /// **'What\'s new'**
  String get nav_whatsNew;

  /// Web en.json "needsYou.badge".
  ///
  /// In en, this message translates to:
  /// **'{count} open'**
  String needsYou_badge(String count);

  /// Web en.json "needsYou.checkedOn".
  ///
  /// In en, this message translates to:
  /// **'Banks checked {date} at {time}.'**
  String needsYou_checkedOn(String date, String time);

  /// Web en.json "needsYou.checkedToday".
  ///
  /// In en, this message translates to:
  /// **'Banks checked today at {time}.'**
  String needsYou_checkedToday(String time);

  /// Web en.json "needsYou.count".
  ///
  /// In en, this message translates to:
  /// **'{count} questions'**
  String needsYou_count(String count);

  /// Web en.json "needsYou.countOne".
  ///
  /// In en, this message translates to:
  /// **'1 question'**
  String get needsYou_countOne;

  /// Web en.json "needsYou.done.hideAll".
  ///
  /// In en, this message translates to:
  /// **'Hide all'**
  String get needsYou_done_hideAll;

  /// Web en.json "needsYou.done.lede".
  ///
  /// In en, this message translates to:
  /// **'Matched from your bank. Undo if anything\'s wrong.'**
  String get needsYou_done_lede;

  /// Web en.json "needsYou.done.title".
  ///
  /// In en, this message translates to:
  /// **'Done for you'**
  String get needsYou_done_title;

  /// Web en.json "needsYou.failed".
  ///
  /// In en, this message translates to:
  /// **'Some questions couldn\'t be loaded.'**
  String get needsYou_failed;

  /// Web en.json "needsYou.handled".
  ///
  /// In en, this message translates to:
  /// **'Everything else is handled.'**
  String get needsYou_handled;

  /// Web en.json "needsYou.home.checked".
  ///
  /// In en, this message translates to:
  /// **'Banks checked {time}'**
  String needsYou_home_checked(String time);

  /// Web en.json "needsYou.home.next".
  ///
  /// In en, this message translates to:
  /// **'Next check around {time}'**
  String needsYou_home_next(String time);

  /// Web en.json "needsYou.home.seeAll".
  ///
  /// In en, this message translates to:
  /// **'See all'**
  String get needsYou_home_seeAll;

  /// Web en.json "needsYou.kept.account".
  ///
  /// In en, this message translates to:
  /// **'Your bank can\'t see {account}.'**
  String needsYou_kept_account(String account);

  /// Web en.json "needsYou.kept.chip".
  ///
  /// In en, this message translates to:
  /// **'Kept by hand · {bill}'**
  String needsYou_kept_chip(String bill);

  /// Web en.json "needsYou.kept.done".
  ///
  /// In en, this message translates to:
  /// **'{bill} marked paid.'**
  String needsYou_kept_done(String bill);

  /// Web en.json "needsYou.kept.due".
  ///
  /// In en, this message translates to:
  /// **'Due {date}.'**
  String needsYou_kept_due(String date);

  /// Web en.json "needsYou.kept.loan".
  ///
  /// In en, this message translates to:
  /// **'Your bank can\'t see this loan.'**
  String get needsYou_kept_loan;

  /// Web en.json "needsYou.kept.notYet".
  ///
  /// In en, this message translates to:
  /// **'Not yet'**
  String get needsYou_kept_notYet;

  /// Web en.json "needsYou.kept.paid".
  ///
  /// In en, this message translates to:
  /// **'It\'s paid'**
  String get needsYou_kept_paid;

  /// Web en.json "needsYou.kept.title".
  ///
  /// In en, this message translates to:
  /// **'Record this month\'s {amount} payment?'**
  String needsYou_kept_title(String amount);

  /// Web en.json "needsYou.kept.wasDue".
  ///
  /// In en, this message translates to:
  /// **'Was due {date}.'**
  String needsYou_kept_wasDue(String date);

  /// Web en.json "needsYou.lede".
  ///
  /// In en, this message translates to:
  /// **'Only what Nightjar Budget couldn\'t be sure about. One tap each.'**
  String get needsYou_lede;

  /// Web en.json "needsYou.nextCheck".
  ///
  /// In en, this message translates to:
  /// **'Next check around {time}.'**
  String needsYou_nextCheck(String time);

  /// Web en.json "needsYou.note.billChoose".
  ///
  /// In en, this message translates to:
  /// **'Marks the bill you choose paid with this charge. No new money is recorded.'**
  String get needsYou_note_billChoose;

  /// Web en.json "needsYou.note.billMark".
  ///
  /// In en, this message translates to:
  /// **'Marks {bill} paid with this charge. No new money is recorded.'**
  String needsYou_note_billMark(String bill);

  /// Web en.json "needsYou.note.cardExtra".
  ///
  /// In en, this message translates to:
  /// **'Only the plan changes. No money moves either way.'**
  String get needsYou_note_cardExtra;

  /// Web en.json "needsYou.note.cardPaymentMany".
  ///
  /// In en, this message translates to:
  /// **'Makes this charge a card payment. No new money is recorded.'**
  String get needsYou_note_cardPaymentMany;

  /// Web en.json "needsYou.note.cardPaymentOne".
  ///
  /// In en, this message translates to:
  /// **'Makes this charge the payment to {card}. No new money is recorded.'**
  String needsYou_note_cardPaymentOne(String card);

  /// Web en.json "needsYou.note.claim".
  ///
  /// In en, this message translates to:
  /// **'\'Yes\' logs nothing new. \'No\' logs the bank\'s payment on {debt}.'**
  String needsYou_note_claim(String debt);

  /// Web en.json "needsYou.note.held".
  ///
  /// In en, this message translates to:
  /// **'Logs the bank\'s payment on {debt}. No new money is recorded.'**
  String needsYou_note_held(String debt);

  /// Web en.json "needsYou.note.keptChoose".
  ///
  /// In en, this message translates to:
  /// **'You\'ll choose the account it came from.'**
  String get needsYou_note_keptChoose;

  /// Web en.json "needsYou.note.keptDebt".
  ///
  /// In en, this message translates to:
  /// **'\'It\'s paid\' opens Mark paid, so you can say whether it pays down {debt}.'**
  String needsYou_note_keptDebt(String debt);

  /// Web en.json "needsYou.note.keptPaid".
  ///
  /// In en, this message translates to:
  /// **'\'It\'s paid\' takes {amount} from {account}.'**
  String needsYou_note_keptPaid(String amount, String account);

  /// Web en.json "needsYou.note.notThisBill".
  ///
  /// In en, this message translates to:
  /// **'\'Not this bill\' leaves the charge as it is.'**
  String get needsYou_note_notThisBill;

  /// Web en.json "needsYou.note.outside".
  ///
  /// In en, this message translates to:
  /// **'Card charges stay unpaid.'**
  String get needsYou_note_outside;

  /// Web en.json "needsYou.note.pair".
  ///
  /// In en, this message translates to:
  /// **'Pairing makes it one transfer. No money is added.'**
  String get needsYou_note_pair;

  /// Web en.json "needsYou.note.sameOne".
  ///
  /// In en, this message translates to:
  /// **'\'Same one\' keeps your row and adds the bank\'s details. Nothing is counted twice.'**
  String get needsYou_note_sameOne;

  /// Web en.json "needsYou.note.suggestion".
  ///
  /// In en, this message translates to:
  /// **'Adding it plans {amount} {cadence}. No money moves.'**
  String needsYou_note_suggestion(String amount, String cadence);

  /// Web en.json "needsYou.readOnly".
  ///
  /// In en, this message translates to:
  /// **'An owner or member answers these.'**
  String get needsYou_readOnly;

  /// Web en.json "needsYou.suggest.add".
  ///
  /// In en, this message translates to:
  /// **'Add as a bill'**
  String get needsYou_suggest_add;

  /// Web en.json "needsYou.suggest.detail".
  ///
  /// In en, this message translates to:
  /// **'{amount} · next about {date} · seen {count} times'**
  String needsYou_suggest_detail(String amount, String date, String count);

  /// Web en.json "needsYou.suggest.dismissed".
  ///
  /// In en, this message translates to:
  /// **'{payee} won\'t be suggested again.'**
  String needsYou_suggest_dismissed(String payee);

  /// Web en.json "needsYou.suggest.have".
  ///
  /// In en, this message translates to:
  /// **'It\'s a bill I have'**
  String get needsYou_suggest_have;

  /// Web en.json "needsYou.suggest.link".
  ///
  /// In en, this message translates to:
  /// **'Link it'**
  String get needsYou_suggest_link;

  /// Web en.json "needsYou.suggest.linked".
  ///
  /// In en, this message translates to:
  /// **'Linked to {bill}.'**
  String needsYou_suggest_linked(String bill);

  /// Web en.json "needsYou.suggest.notBill".
  ///
  /// In en, this message translates to:
  /// **'Not a bill'**
  String get needsYou_suggest_notBill;

  /// Web en.json "needsYou.suggest.title".
  ///
  /// In en, this message translates to:
  /// **'{payee} looks like a {cadence} bill'**
  String needsYou_suggest_title(String payee, String cadence);

  /// Web en.json "needsYou.suggest.which".
  ///
  /// In en, this message translates to:
  /// **'Which bill is it?'**
  String get needsYou_suggest_which;

  /// Web en.json "needsYou.title".
  ///
  /// In en, this message translates to:
  /// **'Needs you'**
  String get needsYou_title;

  /// Web en.json "needsYou.uncategorised.sort".
  ///
  /// In en, this message translates to:
  /// **'Sort them'**
  String get needsYou_uncategorised_sort;

  /// Web en.json "needsYou.uncategorised.title".
  ///
  /// In en, this message translates to:
  /// **'{count} charges need a category'**
  String needsYou_uncategorised_title(String count);

  /// Web en.json "needsYou.uncategorised.titleOne".
  ///
  /// In en, this message translates to:
  /// **'1 charge needs a category'**
  String get needsYou_uncategorised_titleOne;

  /// Web en.json "needsYou.undo".
  ///
  /// In en, this message translates to:
  /// **'Undo'**
  String get needsYou_undo;

  /// Web en.json "needsYou.undoChanged".
  ///
  /// In en, this message translates to:
  /// **'That payment changed since, so it was left as it is.'**
  String get needsYou_undoChanged;

  /// Web en.json "needsYou.undone".
  ///
  /// In en, this message translates to:
  /// **'Undone.'**
  String get needsYou_undone;

  /// Web en.json "netWorth.downSince".
  ///
  /// In en, this message translates to:
  /// **'Down {amount} since {month}'**
  String netWorth_downSince(String amount, String month);

  /// Web en.json "netWorth.hideTable".
  ///
  /// In en, this message translates to:
  /// **'Hide the table'**
  String get netWorth_hideTable;

  /// Web en.json "netWorth.history.empty".
  ///
  /// In en, this message translates to:
  /// **'The line starts tomorrow.'**
  String get netWorth_history_empty;

  /// Web en.json "netWorth.history.heading".
  ///
  /// In en, this message translates to:
  /// **'Net worth over time'**
  String get netWorth_history_heading;

  /// Web en.json "netWorth.history.line".
  ///
  /// In en, this message translates to:
  /// **'Net worth'**
  String get netWorth_history_line;

  /// Web en.json "netWorth.history.month".
  ///
  /// In en, this message translates to:
  /// **'Month'**
  String get netWorth_history_month;

  /// Web en.json "netWorth.history.range.all".
  ///
  /// In en, this message translates to:
  /// **'All'**
  String get netWorth_history_range_all;

  /// Web en.json "netWorth.history.range.label".
  ///
  /// In en, this message translates to:
  /// **'Time range'**
  String get netWorth_history_range_label;

  /// Web en.json "netWorth.history.range.oneYear".
  ///
  /// In en, this message translates to:
  /// **'Year'**
  String get netWorth_history_range_oneYear;

  /// Web en.json "netWorth.history.range.threeMonths".
  ///
  /// In en, this message translates to:
  /// **'3 months'**
  String get netWorth_history_range_threeMonths;

  /// Web en.json "netWorth.history.said".
  ///
  /// In en, this message translates to:
  /// **'Net worth: {from} in {fromMonth} to {to} in {toMonth}'**
  String netWorth_history_said(String from, String fromMonth, String to, String toMonth);

  /// Web en.json "netWorth.history.value".
  ///
  /// In en, this message translates to:
  /// **'Net worth'**
  String get netWorth_history_value;

  /// Web en.json "netWorth.inAccounts".
  ///
  /// In en, this message translates to:
  /// **'In your accounts'**
  String get netWorth_inAccounts;

  /// Web en.json "netWorth.kindCount.INVESTMENT.one".
  ///
  /// In en, this message translates to:
  /// **'{count} investment'**
  String netWorth_kindCount_INVESTMENT_one(String count);

  /// Web en.json "netWorth.kindCount.INVESTMENT.other".
  ///
  /// In en, this message translates to:
  /// **'{count} investments'**
  String netWorth_kindCount_INVESTMENT_other(String count);

  /// Web en.json "netWorth.kindCount.OTHER.one".
  ///
  /// In en, this message translates to:
  /// **'{count} other'**
  String netWorth_kindCount_OTHER_one(String count);

  /// Web en.json "netWorth.kindCount.OTHER.other".
  ///
  /// In en, this message translates to:
  /// **'{count} others'**
  String netWorth_kindCount_OTHER_other(String count);

  /// Web en.json "netWorth.kindCount.PRECIOUS_METAL.one".
  ///
  /// In en, this message translates to:
  /// **'{count} metal'**
  String netWorth_kindCount_PRECIOUS_METAL_one(String count);

  /// Web en.json "netWorth.kindCount.PRECIOUS_METAL.other".
  ///
  /// In en, this message translates to:
  /// **'{count} metals'**
  String netWorth_kindCount_PRECIOUS_METAL_other(String count);

  /// Web en.json "netWorth.kindCount.PROPERTY.one".
  ///
  /// In en, this message translates to:
  /// **'{count} home'**
  String netWorth_kindCount_PROPERTY_one(String count);

  /// Web en.json "netWorth.kindCount.PROPERTY.other".
  ///
  /// In en, this message translates to:
  /// **'{count} homes'**
  String netWorth_kindCount_PROPERTY_other(String count);

  /// Web en.json "netWorth.kindCount.VEHICLE.one".
  ///
  /// In en, this message translates to:
  /// **'{count} vehicle'**
  String netWorth_kindCount_VEHICLE_one(String count);

  /// Web en.json "netWorth.kindCount.VEHICLE.other".
  ///
  /// In en, this message translates to:
  /// **'{count} vehicles'**
  String netWorth_kindCount_VEHICLE_other(String count);

  /// Web en.json "netWorth.lede".
  ///
  /// In en, this message translates to:
  /// **'What you have, minus what you owe.'**
  String get netWorth_lede;

  /// Web en.json "netWorth.list".
  ///
  /// In en, this message translates to:
  /// **'{list} and {last}'**
  String netWorth_list(String list, String last);

  /// Web en.json "netWorth.notIn".
  ///
  /// In en, this message translates to:
  /// **'{name} isn\'t in this total.'**
  String netWorth_notIn(String name);

  /// Web en.json "netWorth.notInWhy".
  ///
  /// In en, this message translates to:
  /// **'It\'s {amount} in {currency}. Nightjar Budget never mixes currencies.'**
  String netWorth_notInWhy(String amount, String currency);

  /// Web en.json "netWorth.showTable".
  ///
  /// In en, this message translates to:
  /// **'Show as a table'**
  String get netWorth_showTable;

  /// Web en.json "netWorth.thingsYouOwn".
  ///
  /// In en, this message translates to:
  /// **'Things you own'**
  String get netWorth_thingsYouOwn;

  /// Web en.json "netWorth.title".
  ///
  /// In en, this message translates to:
  /// **'Net worth'**
  String get netWorth_title;

  /// Web en.json "netWorth.today".
  ///
  /// In en, this message translates to:
  /// **'Today, in {currency}'**
  String netWorth_today(String currency);

  /// Web en.json "netWorth.upSince".
  ///
  /// In en, this message translates to:
  /// **'Up {amount} since {month}'**
  String netWorth_upSince(String amount, String month);

  /// Web en.json "netWorth.wasOn".
  ///
  /// In en, this message translates to:
  /// **'On {date} it was {amount}.'**
  String netWorth_wasOn(String date, String amount);

  /// Web en.json "netWorth.whatYouOwe".
  ///
  /// In en, this message translates to:
  /// **'What you owe'**
  String get netWorth_whatYouOwe;

  /// Web en.json "noHousehold.body".
  ///
  /// In en, this message translates to:
  /// **'Not in a household yet. Ask whoever runs this instance for an invitation link.'**
  String get noHousehold_body;

  /// Mobile only (l10n/mobile.en.json "noHousehold.bodyPhone").
  ///
  /// In en, this message translates to:
  /// **'Not in a household yet. Ask whoever runs this server for an invitation link.'**
  String get noHousehold_bodyPhone;

  /// Web en.json "noHousehold.title".
  ///
  /// In en, this message translates to:
  /// **'You are not part of a household yet'**
  String get noHousehold_title;

  /// Web en.json "notifications.alerts".
  ///
  /// In en, this message translates to:
  /// **'Tell me when'**
  String get notifications_alerts;

  /// Web en.json "notifications.bankSync".
  ///
  /// In en, this message translates to:
  /// **'Bank sync needs attention'**
  String get notifications_bankSync;

  /// Web en.json "notifications.billsDue".
  ///
  /// In en, this message translates to:
  /// **'A bill is due soon'**
  String get notifications_billsDue;

  /// Web en.json "notifications.change".
  ///
  /// In en, this message translates to:
  /// **'Change'**
  String get notifications_change;

  /// Web en.json "notifications.debtPaymentsDue".
  ///
  /// In en, this message translates to:
  /// **'A debt payment is due'**
  String get notifications_debtPaymentsDue;

  /// Web en.json "notifications.failure.ADDRESS_REFUSED".
  ///
  /// In en, this message translates to:
  /// **'That address isn’t allowed. Ask your administrator to allow this address.'**
  String get notifications_failure_ADDRESS_REFUSED;

  /// Web en.json "notifications.failure.KEY_UNAVAILABLE".
  ///
  /// In en, this message translates to:
  /// **'This server lost the key it was saved with. Set it up again.'**
  String get notifications_failure_KEY_UNAVAILABLE;

  /// Web en.json "notifications.failure.REJECTED".
  ///
  /// In en, this message translates to:
  /// **'The server said no (HTTP {status}).'**
  String notifications_failure_REJECTED(String status);

  /// Web en.json "notifications.failure.UNREACHABLE".
  ///
  /// In en, this message translates to:
  /// **'Couldn’t reach that server. If it’s on your network, ask your administrator.'**
  String get notifications_failure_UNREACHABLE;

  /// Web en.json "notifications.heading".
  ///
  /// In en, this message translates to:
  /// **'Notifications'**
  String get notifications_heading;

  /// Web en.json "notifications.includeDetails".
  ///
  /// In en, this message translates to:
  /// **'Include names and amounts'**
  String get notifications_includeDetails;

  /// Web en.json "notifications.includeDetailsHint".
  ///
  /// In en, this message translates to:
  /// **'Off, a message says only that a bill is due. On, it names it and its amount.'**
  String get notifications_includeDetailsHint;

  /// Web en.json "notifications.instanceOff".
  ///
  /// In en, this message translates to:
  /// **'Your administrator has not turned notifications on.'**
  String get notifications_instanceOff;

  /// Web en.json "notifications.keepToken".
  ///
  /// In en, this message translates to:
  /// **'Keep the saved token'**
  String get notifications_keepToken;

  /// Web en.json "notifications.kind".
  ///
  /// In en, this message translates to:
  /// **'Send to'**
  String get notifications_kind;

  /// Web en.json "notifications.kindNtfy".
  ///
  /// In en, this message translates to:
  /// **'An ntfy server'**
  String get notifications_kindNtfy;

  /// Web en.json "notifications.kindWebhook".
  ///
  /// In en, this message translates to:
  /// **'A webhook'**
  String get notifications_kindWebhook;

  /// Web en.json "notifications.lanAllowed".
  ///
  /// In en, this message translates to:
  /// **'On your own network, only these can receive notifications: {hosts}.'**
  String notifications_lanAllowed(String hosts);

  /// Web en.json "notifications.lastDelivered".
  ///
  /// In en, this message translates to:
  /// **'Last delivered {whenValue}.'**
  String notifications_lastDelivered(String whenValue);

  /// Web en.json "notifications.lastFailure".
  ///
  /// In en, this message translates to:
  /// **'Last try {whenValue} did not arrive.'**
  String notifications_lastFailure(String whenValue);

  /// Web en.json "notifications.leadDays".
  ///
  /// In en, this message translates to:
  /// **'How far ahead'**
  String get notifications_leadDays;

  /// Web en.json "notifications.leadOne".
  ///
  /// In en, this message translates to:
  /// **'1 day before'**
  String get notifications_leadOne;

  /// Web en.json "notifications.leadThree".
  ///
  /// In en, this message translates to:
  /// **'3 days before'**
  String get notifications_leadThree;

  /// Web en.json "notifications.lede".
  ///
  /// In en, this message translates to:
  /// **'Get a nudge when a bill is due or something needs you.'**
  String get notifications_lede;

  /// Web en.json "notifications.neverSent".
  ///
  /// In en, this message translates to:
  /// **'Balances and account numbers are never sent.'**
  String get notifications_neverSent;

  /// Web en.json "notifications.nextTry".
  ///
  /// In en, this message translates to:
  /// **'Trying again after {whenValue}.'**
  String notifications_nextTry(String whenValue);

  /// Web en.json "notifications.noKey".
  ///
  /// In en, this message translates to:
  /// **'Notifications need the server\'s key first. Ask your administrator.'**
  String get notifications_noKey;

  /// Web en.json "notifications.remove".
  ///
  /// In en, this message translates to:
  /// **'Remove'**
  String get notifications_remove;

  /// Web en.json "notifications.removed".
  ///
  /// In en, this message translates to:
  /// **'Removed. Nothing more is sent.'**
  String get notifications_removed;

  /// Web en.json "notifications.saveAlerts".
  ///
  /// In en, this message translates to:
  /// **'Save alerts'**
  String get notifications_saveAlerts;

  /// Web en.json "notifications.saveDestination".
  ///
  /// In en, this message translates to:
  /// **'Save where to send'**
  String get notifications_saveDestination;

  /// Web en.json "notifications.savedAlerts".
  ///
  /// In en, this message translates to:
  /// **'Alerts saved.'**
  String get notifications_savedAlerts;

  /// Web en.json "notifications.savedDestination".
  ///
  /// In en, this message translates to:
  /// **'Saved. Send a test to check it works.'**
  String get notifications_savedDestination;

  /// Web en.json "notifications.sendTest".
  ///
  /// In en, this message translates to:
  /// **'Send a test'**
  String get notifications_sendTest;

  /// Web en.json "notifications.sendingNtfy".
  ///
  /// In en, this message translates to:
  /// **'Sending to ntfy at {host}.'**
  String notifications_sendingNtfy(String host);

  /// Web en.json "notifications.sendingNtfyToken".
  ///
  /// In en, this message translates to:
  /// **'Sending to ntfy at {host}. Token saved.'**
  String notifications_sendingNtfyToken(String host);

  /// Web en.json "notifications.sendingWebhook".
  ///
  /// In en, this message translates to:
  /// **'Sending to a webhook at {host}.'**
  String notifications_sendingWebhook(String host);

  /// Web en.json "notifications.server".
  ///
  /// In en, this message translates to:
  /// **'ntfy server'**
  String get notifications_server;

  /// Web en.json "notifications.serverHint".
  ///
  /// In en, this message translates to:
  /// **'Your own ntfy server is best. Starts with https://.'**
  String get notifications_serverHint;

  /// Web en.json "notifications.serverWarning".
  ///
  /// In en, this message translates to:
  /// **'The public ntfy.sh can read what is sent to it.'**
  String get notifications_serverWarning;

  /// Web en.json "notifications.systemHealth".
  ///
  /// In en, this message translates to:
  /// **'A System health job failed'**
  String get notifications_systemHealth;

  /// Web en.json "notifications.testDelivered".
  ///
  /// In en, this message translates to:
  /// **'Test sent. Check your phone or your webhook.'**
  String get notifications_testDelivered;

  /// Web en.json "notifications.token".
  ///
  /// In en, this message translates to:
  /// **'Access token (optional)'**
  String get notifications_token;

  /// Web en.json "notifications.tokenHint".
  ///
  /// In en, this message translates to:
  /// **'Only if your ntfy server asks for one.'**
  String get notifications_tokenHint;

  /// Web en.json "notifications.topic".
  ///
  /// In en, this message translates to:
  /// **'Topic'**
  String get notifications_topic;

  /// Web en.json "notifications.topicHint".
  ///
  /// In en, this message translates to:
  /// **'Letters, numbers, - and _. Pick one that is hard to guess.'**
  String get notifications_topicHint;

  /// Web en.json "notifications.webhook".
  ///
  /// In en, this message translates to:
  /// **'Webhook URL'**
  String get notifications_webhook;

  /// Web en.json "notifications.webhookHint".
  ///
  /// In en, this message translates to:
  /// **'Nightjar Budget posts a small JSON message here. Starts with https://.'**
  String get notifications_webhookHint;

  /// Mobile only (l10n/mobile.en.json "offline.dayAgo").
  ///
  /// In en, this message translates to:
  /// **'1 day ago'**
  String get offline_dayAgo;

  /// Mobile only (l10n/mobile.en.json "offline.daysAgo").
  ///
  /// In en, this message translates to:
  /// **'{count} days ago'**
  String offline_daysAgo(String count);

  /// Mobile only (l10n/mobile.en.json "offline.hourAgo").
  ///
  /// In en, this message translates to:
  /// **'1 hour ago'**
  String get offline_hourAgo;

  /// Mobile only (l10n/mobile.en.json "offline.hoursAgo").
  ///
  /// In en, this message translates to:
  /// **'{count} hours ago'**
  String offline_hoursAgo(String count);

  /// Mobile only (l10n/mobile.en.json "offline.justNow").
  ///
  /// In en, this message translates to:
  /// **'just now'**
  String get offline_justNow;

  /// Mobile only (l10n/mobile.en.json "offline.minuteAgo").
  ///
  /// In en, this message translates to:
  /// **'1 minute ago'**
  String get offline_minuteAgo;

  /// Mobile only (l10n/mobile.en.json "offline.minutesAgo").
  ///
  /// In en, this message translates to:
  /// **'{count} minutes ago'**
  String offline_minutesAgo(String count);

  /// Mobile only (l10n/mobile.en.json "offline.noCopy").
  ///
  /// In en, this message translates to:
  /// **'You\'re offline, and this phone has no saved copy of this yet.'**
  String get offline_noCopy;

  /// Mobile only (l10n/mobile.en.json "offline.staleNoAnswer").
  ///
  /// In en, this message translates to:
  /// **'Last updated {ago} — the server didn\'t answer'**
  String offline_staleNoAnswer(String ago);

  /// Mobile only (l10n/mobile.en.json "offline.staleOffline").
  ///
  /// In en, this message translates to:
  /// **'Last updated {ago} — you\'re offline'**
  String offline_staleOffline(String ago);

  /// Mobile only (l10n/mobile.en.json "offline.versionUnconfirmed").
  ///
  /// In en, this message translates to:
  /// **'Changes are off until the server confirms a compatible version. Refresh to check.'**
  String get offline_versionUnconfirmed;

  /// Mobile only (l10n/mobile.en.json "offline.write").
  ///
  /// In en, this message translates to:
  /// **'You\'re offline — this needs a connection'**
  String get offline_write;

  /// Web en.json "pairing.account".
  ///
  /// In en, this message translates to:
  /// **'Other account'**
  String get pairing_account;

  /// Web en.json "pairing.allAccounts".
  ///
  /// In en, this message translates to:
  /// **'All other accounts'**
  String get pairing_allAccounts;

  /// Web en.json "pairing.candidate".
  ///
  /// In en, this message translates to:
  /// **'{date} · {account} · {amount}'**
  String pairing_candidate(String date, String account, String amount);

  /// Web en.json "pairing.candidatesLabel".
  ///
  /// In en, this message translates to:
  /// **'Other half'**
  String get pairing_candidatesLabel;

  /// Web en.json "pairing.confirm".
  ///
  /// In en, this message translates to:
  /// **'Pair these two rows'**
  String get pairing_confirm;

  /// Web en.json "pairing.filter".
  ///
  /// In en, this message translates to:
  /// **'Filter'**
  String get pairing_filter;

  /// Web en.json "pairing.loading".
  ///
  /// In en, this message translates to:
  /// **'Finding rows…'**
  String get pairing_loading;

  /// Web en.json "pairing.loss".
  ///
  /// In en, this message translates to:
  /// **'Clears category · not spending'**
  String get pairing_loss;

  /// Web en.json "pairing.none".
  ///
  /// In en, this message translates to:
  /// **'No rows to pair.'**
  String get pairing_none;

  /// Web en.json "pairing.paired".
  ///
  /// In en, this message translates to:
  /// **'Paired into a transfer.'**
  String get pairing_paired;

  /// Web en.json "pairing.sameAmount".
  ///
  /// In en, this message translates to:
  /// **'Same amount'**
  String get pairing_sameAmount;

  /// Web en.json "pairing.split".
  ///
  /// In en, this message translates to:
  /// **'Split'**
  String get pairing_split;

  /// Web en.json "pairing.splitDone".
  ///
  /// In en, this message translates to:
  /// **'Split into two rows. Both need a category.'**
  String get pairing_splitDone;

  /// Web en.json "pairing.splitHeading".
  ///
  /// In en, this message translates to:
  /// **'Split this transfer into two rows?'**
  String get pairing_splitHeading;

  /// Web en.json "pairing.splitMessage".
  ///
  /// In en, this message translates to:
  /// **'Both rows stay but lose category and payee, so they return to Needs a category.'**
  String get pairing_splitMessage;

  /// Web en.json "pairing.thisRow".
  ///
  /// In en, this message translates to:
  /// **'{amount} · {account} · {date}'**
  String pairing_thisRow(String amount, String account, String date);

  /// Web en.json "pairing.title".
  ///
  /// In en, this message translates to:
  /// **'Pair as a transfer'**
  String get pairing_title;

  /// Web en.json "password.current".
  ///
  /// In en, this message translates to:
  /// **'Current password'**
  String get password_current;

  /// Web en.json "password.new".
  ///
  /// In en, this message translates to:
  /// **'New password'**
  String get password_new;

  /// Web en.json "password.save".
  ///
  /// In en, this message translates to:
  /// **'Change password'**
  String get password_save;

  /// Web en.json "password.saving".
  ///
  /// In en, this message translates to:
  /// **'Changing password…'**
  String get password_saving;

  /// Web en.json "password.signsOut".
  ///
  /// In en, this message translates to:
  /// **'Changing it signs you out everywhere, here too.'**
  String get password_signsOut;

  /// Web en.json "place.accounts".
  ///
  /// In en, this message translates to:
  /// **'Accounts'**
  String get place_accounts;

  /// Web en.json "place.budget".
  ///
  /// In en, this message translates to:
  /// **'Budget'**
  String get place_budget;

  /// Web en.json "place.checkIn".
  ///
  /// In en, this message translates to:
  /// **'Check-in'**
  String get place_checkIn;

  /// Web en.json "place.home".
  ///
  /// In en, this message translates to:
  /// **'Home'**
  String get place_home;

  /// Web en.json "place.needsYou".
  ///
  /// In en, this message translates to:
  /// **'Needs you'**
  String get place_needsYou;

  /// Web en.json "place.plans".
  ///
  /// In en, this message translates to:
  /// **'Plans'**
  String get place_plans;

  /// Web en.json "place.rules".
  ///
  /// In en, this message translates to:
  /// **'Rules'**
  String get place_rules;

  /// Web en.json "place.settings".
  ///
  /// In en, this message translates to:
  /// **'Settings'**
  String get place_settings;

  /// Web en.json "place.transactions".
  ///
  /// In en, this message translates to:
  /// **'Transactions'**
  String get place_transactions;

  /// Web en.json "planLink.alreadyLogged".
  ///
  /// In en, this message translates to:
  /// **'{amount} is already logged for this debt on {date}.'**
  String planLink_alreadyLogged(String amount, String date);

  /// Web en.json "planLink.amountDiffers".
  ///
  /// In en, this message translates to:
  /// **'Amount differs'**
  String get planLink_amountDiffers;

  /// Web en.json "planLink.amountNote".
  ///
  /// In en, this message translates to:
  /// **'This records {paid} paid, not the {budgeted} budgeted. The bill stays as it is.'**
  String planLink_amountNote(String paid, String budgeted);

  /// Web en.json "planLink.billLede".
  ///
  /// In en, this message translates to:
  /// **'{amount} to {payee}, {date}. Pick the bill it paid. No second payment is recorded.'**
  String planLink_billLede(String amount, String payee, String date);

  /// Web en.json "planLink.billLegend".
  ///
  /// In en, this message translates to:
  /// **'Which bill?'**
  String get planLink_billLegend;

  /// Web en.json "planLink.billTitle".
  ///
  /// In en, this message translates to:
  /// **'Is this a bill?'**
  String get planLink_billTitle;

  /// Web en.json "planLink.conflict".
  ///
  /// In en, this message translates to:
  /// **'That bill or paycheck was already settled. Reload the page and choose again.'**
  String get planLink_conflict;

  /// Web en.json "planLink.doneBill".
  ///
  /// In en, this message translates to:
  /// **'Linked. The bill is marked paid.'**
  String get planLink_doneBill;

  /// Web en.json "planLink.doneBillAlreadyLogged".
  ///
  /// In en, this message translates to:
  /// **'Linked. The bill is marked paid; the loan already has this payment.'**
  String get planLink_doneBillAlreadyLogged;

  /// Web en.json "planLink.doneBillAsked".
  ///
  /// In en, this message translates to:
  /// **'Linked. The bill is marked paid. We\'ll ask you in Needs you about the loan.'**
  String get planLink_doneBillAsked;

  /// Web en.json "planLink.doneBillDebt".
  ///
  /// In en, this message translates to:
  /// **'Linked. The bill is marked paid and the debt payment is recorded.'**
  String get planLink_doneBillDebt;

  /// Web en.json "planLink.doneIncome".
  ///
  /// In en, this message translates to:
  /// **'Linked. The paycheck is marked received.'**
  String get planLink_doneIncome;

  /// Web en.json "planLink.doneReplaced".
  ///
  /// In en, this message translates to:
  /// **'Linked. The paycheck uses this deposit.'**
  String get planLink_doneReplaced;

  /// Web en.json "planLink.dueOn".
  ///
  /// In en, this message translates to:
  /// **'due {date}, {amount}'**
  String planLink_dueOn(String date, String amount);

  /// Web en.json "planLink.fewerDates".
  ///
  /// In en, this message translates to:
  /// **'Only the nearest dates'**
  String get planLink_fewerDates;

  /// Web en.json "planLink.incomeTitle".
  ///
  /// In en, this message translates to:
  /// **'Which paycheck is this?'**
  String get planLink_incomeTitle;

  /// Web en.json "planLink.lessThanPlanned".
  ///
  /// In en, this message translates to:
  /// **'−{amount}'**
  String planLink_lessThanPlanned(String amount);

  /// Web en.json "planLink.linkBill".
  ///
  /// In en, this message translates to:
  /// **'Mark bill paid'**
  String get planLink_linkBill;

  /// Web en.json "planLink.linkIncome".
  ///
  /// In en, this message translates to:
  /// **'Mark paycheck received'**
  String get planLink_linkIncome;

  /// Web en.json "planLink.linkedBill".
  ///
  /// In en, this message translates to:
  /// **'Counted as the {name} bill due {date}.'**
  String planLink_linkedBill(String name, String date);

  /// Web en.json "planLink.linkedIncome".
  ///
  /// In en, this message translates to:
  /// **'Counted as the {name} paycheck of {date}.'**
  String planLink_linkedIncome(String name, String date);

  /// Web en.json "planLink.linkedOther".
  ///
  /// In en, this message translates to:
  /// **'Something in your plan already counts this transaction.'**
  String get planLink_linkedOther;

  /// Web en.json "planLink.linkedTitle".
  ///
  /// In en, this message translates to:
  /// **'Counted in your plan'**
  String get planLink_linkedTitle;

  /// Web en.json "planLink.mayBeLogged".
  ///
  /// In en, this message translates to:
  /// **'This may already be on the loan: {amount} on {date}. We\'ll ask you in Needs you.'**
  String planLink_mayBeLogged(String amount, String date);

  /// Web en.json "planLink.moreThanPlanned".
  ///
  /// In en, this message translates to:
  /// **'+{amount}'**
  String planLink_moreThanPlanned(String amount);

  /// Web en.json "planLink.none".
  ///
  /// In en, this message translates to:
  /// **'There is no unpaid bill or expected paycheck near this date to link it to.'**
  String get planLink_none;

  /// Web en.json "planLink.noneIncome".
  ///
  /// In en, this message translates to:
  /// **'No paychecks near this date.'**
  String get planLink_noneIncome;

  /// Web en.json "planLink.noneWider".
  ///
  /// In en, this message translates to:
  /// **'No open paychecks. Add the income on Budget.'**
  String get planLink_noneWider;

  /// Web en.json "planLink.notNow".
  ///
  /// In en, this message translates to:
  /// **'Not now'**
  String get planLink_notNow;

  /// Web en.json "planLink.notReplaceable.EDITED".
  ///
  /// In en, this message translates to:
  /// **'Has your changes, so it stays.'**
  String get planLink_notReplaceable_EDITED;

  /// Web en.json "planLink.notReplaceable.FROM_BANK".
  ///
  /// In en, this message translates to:
  /// **'From your bank, so it stays.'**
  String get planLink_notReplaceable_FROM_BANK;

  /// Web en.json "planLink.notReplaceable.RECONCILED".
  ///
  /// In en, this message translates to:
  /// **'Reconciled, so it stays.'**
  String get planLink_notReplaceable_RECONCILED;

  /// Web en.json "planLink.notReplaceable.TRANSFER".
  ///
  /// In en, this message translates to:
  /// **'Part of a transfer, so it stays.'**
  String get planLink_notReplaceable_TRANSFER;

  /// Web en.json "planLink.open.bill".
  ///
  /// In en, this message translates to:
  /// **'Link to a bill'**
  String get planLink_open_bill;

  /// Web en.json "planLink.open.income".
  ///
  /// In en, this message translates to:
  /// **'Link to a paycheck'**
  String get planLink_open_income;

  /// Web en.json "planLink.open.linked".
  ///
  /// In en, this message translates to:
  /// **'See bill link'**
  String get planLink_open_linked;

  /// Web en.json "planLink.open.linkedIncome".
  ///
  /// In en, this message translates to:
  /// **'See paycheck link'**
  String get planLink_open_linkedIncome;

  /// Web en.json "planLink.openFor".
  ///
  /// In en, this message translates to:
  /// **'{action}: {payee}'**
  String planLink_openFor(String action, String payee);

  /// Web en.json "planLink.otherDates".
  ///
  /// In en, this message translates to:
  /// **'Another date'**
  String get planLink_otherDates;

  /// Web en.json "planLink.overdue".
  ///
  /// In en, this message translates to:
  /// **'Overdue'**
  String get planLink_overdue;

  /// Web en.json "planLink.paycheckRow".
  ///
  /// In en, this message translates to:
  /// **'{name} · {date}'**
  String planLink_paycheckRow(String name, String date);

  /// Mobile only (l10n/mobile.en.json "planLink.phone.suggested").
  ///
  /// In en, this message translates to:
  /// **'Suggested'**
  String get planLink_phone_suggested;

  /// Web en.json "planLink.planned".
  ///
  /// In en, this message translates to:
  /// **'{amount} planned'**
  String planLink_planned(String amount);

  /// Web en.json "planLink.receivedLegend".
  ///
  /// In en, this message translates to:
  /// **'Already received'**
  String get planLink_receivedLegend;

  /// Web en.json "planLink.receivedNoDeposit".
  ///
  /// In en, this message translates to:
  /// **'Received, no deposit'**
  String get planLink_receivedNoDeposit;

  /// Web en.json "planLink.receivedRow".
  ///
  /// In en, this message translates to:
  /// **'{name} · {date} · {amount}'**
  String planLink_receivedRow(String name, String date, String amount);

  /// Web en.json "planLink.recordDebt".
  ///
  /// In en, this message translates to:
  /// **'Also record this against {debt}'**
  String planLink_recordDebt(String debt);

  /// Web en.json "planLink.recordedByBill".
  ///
  /// In en, this message translates to:
  /// **'A bill payment recorded this. Un-pay the bill on Budget instead.'**
  String get planLink_recordedByBill;

  /// Web en.json "planLink.recordedByIncome".
  ///
  /// In en, this message translates to:
  /// **'A paycheck recorded this. Undo the paycheck on Budget instead.'**
  String get planLink_recordedByIncome;

  /// Web en.json "planLink.remember".
  ///
  /// In en, this message translates to:
  /// **'Remember this for {payee}'**
  String planLink_remember(String payee);

  /// Web en.json "planLink.rememberAmount".
  ///
  /// In en, this message translates to:
  /// **'Remember: {payee} charges of about {amount} to {account} pay this bill'**
  String planLink_rememberAmount(String payee, String amount, String account);

  /// Web en.json "planLink.rememberHint".
  ///
  /// In en, this message translates to:
  /// **'Another amount from {payee} is asked about in Needs you, never marked paid.'**
  String planLink_rememberHint(String payee);

  /// Web en.json "planLink.showAllPaychecks".
  ///
  /// In en, this message translates to:
  /// **'Show all paychecks'**
  String get planLink_showAllPaychecks;

  /// Web en.json "planLink.suggestedName".
  ///
  /// In en, this message translates to:
  /// **'Suggested: the name matches'**
  String get planLink_suggestedName;

  /// Web en.json "planLink.suggestedRule".
  ///
  /// In en, this message translates to:
  /// **'Suggested: you linked this payee before'**
  String get planLink_suggestedRule;

  /// Web en.json "planLink.truncated".
  ///
  /// In en, this message translates to:
  /// **'Showing the 50 nearest. Find the rest on Budget.'**
  String get planLink_truncated;

  /// Web en.json "planLink.unlink".
  ///
  /// In en, this message translates to:
  /// **'Unlink'**
  String get planLink_unlink;

  /// Web en.json "planLink.unlinked".
  ///
  /// In en, this message translates to:
  /// **'Unlinked. The transaction stays and counts as unplanned again.'**
  String get planLink_unlinked;

  /// Web en.json "planLink.useBankDeposit".
  ///
  /// In en, this message translates to:
  /// **'Use this deposit instead'**
  String get planLink_useBankDeposit;

  /// Web en.json "plannedExtra.add".
  ///
  /// In en, this message translates to:
  /// **'Add a planned extra'**
  String get plannedExtra_add;

  /// Web en.json "plannedExtra.added".
  ///
  /// In en, this message translates to:
  /// **'Planned extra added. The plan now counts it for that month.'**
  String get plannedExtra_added;

  /// Web en.json "plannedExtra.budget.add".
  ///
  /// In en, this message translates to:
  /// **'Add a planned extra debt payment'**
  String get plannedExtra_budget_add;

  /// Web en.json "plannedExtra.caption".
  ///
  /// In en, this message translates to:
  /// **'Planned extra payments for {name}, one row for each month.'**
  String plannedExtra_caption(String name);

  /// Web en.json "plannedExtra.deleteLabel".
  ///
  /// In en, this message translates to:
  /// **'Delete the planned extra for {month}'**
  String plannedExtra_deleteLabel(String month);

  /// Web en.json "plannedExtra.dialog.addTitle".
  ///
  /// In en, this message translates to:
  /// **'Add a planned extra payment'**
  String get plannedExtra_dialog_addTitle;

  /// Web en.json "plannedExtra.dialog.amount".
  ///
  /// In en, this message translates to:
  /// **'Amount'**
  String get plannedExtra_dialog_amount;

  /// Web en.json "plannedExtra.dialog.amountHint".
  ///
  /// In en, this message translates to:
  /// **'Digits and a dot, like 2000.00.'**
  String get plannedExtra_dialog_amountHint;

  /// Web en.json "plannedExtra.dialog.amountHintPaid".
  ///
  /// In en, this message translates to:
  /// **'Digits and a dot. {paid} is already paid toward this, so it cannot be less.'**
  String plannedExtra_dialog_amountHintPaid(String paid);

  /// Web en.json "plannedExtra.dialog.atMost".
  ///
  /// In en, this message translates to:
  /// **'At most {amount}: that clears {name} that month.'**
  String plannedExtra_dialog_atMost(String amount, String name);

  /// Web en.json "plannedExtra.dialog.atMostPlan".
  ///
  /// In en, this message translates to:
  /// **'At most {amount}: that clears every debt in the plan that month.'**
  String plannedExtra_dialog_atMostPlan(String amount);

  /// Web en.json "plannedExtra.dialog.debt".
  ///
  /// In en, this message translates to:
  /// **'Which debt'**
  String get plannedExtra_dialog_debt;

  /// Web en.json "plannedExtra.dialog.editTitle".
  ///
  /// In en, this message translates to:
  /// **'Change a planned extra payment'**
  String get plannedExtra_dialog_editTitle;

  /// Web en.json "plannedExtra.dialog.figures".
  ///
  /// In en, this message translates to:
  /// **'{name} in {month}, before this extra'**
  String plannedExtra_dialog_figures(String name, String month);

  /// Web en.json "plannedExtra.dialog.figuresInterest".
  ///
  /// In en, this message translates to:
  /// **'Interest that month'**
  String get plannedExtra_dialog_figuresInterest;

  /// Web en.json "plannedExtra.dialog.figuresLeft".
  ///
  /// In en, this message translates to:
  /// **'Still owed'**
  String get plannedExtra_dialog_figuresLeft;

  /// Web en.json "plannedExtra.dialog.figuresOpening".
  ///
  /// In en, this message translates to:
  /// **'Owed at the start of the month'**
  String get plannedExtra_dialog_figuresOpening;

  /// Web en.json "plannedExtra.dialog.figuresOtherExtras".
  ///
  /// In en, this message translates to:
  /// **'Your other planned extras'**
  String get plannedExtra_dialog_figuresOtherExtras;

  /// Web en.json "plannedExtra.dialog.figuresPlan".
  ///
  /// In en, this message translates to:
  /// **'The plan pays (minimum and plan extra)'**
  String get plannedExtra_dialog_figuresPlan;

  /// Web en.json "plannedExtra.dialog.forMonth".
  ///
  /// In en, this message translates to:
  /// **'For {month}.'**
  String plannedExtra_dialog_forMonth(String month);

  /// Web en.json "plannedExtra.dialog.lede".
  ///
  /// In en, this message translates to:
  /// **'Extra money coming this month, for a debt or for the plan to place. This month only.'**
  String get plannedExtra_dialog_lede;

  /// Web en.json "plannedExtra.dialog.ledeDebt".
  ///
  /// In en, this message translates to:
  /// **'Extra money for {name} in one month, on top of your minimums and extra.'**
  String plannedExtra_dialog_ledeDebt(String name);

  /// Web en.json "plannedExtra.dialog.month".
  ///
  /// In en, this message translates to:
  /// **'Which month'**
  String get plannedExtra_dialog_month;

  /// Web en.json "plannedExtra.dialog.note".
  ///
  /// In en, this message translates to:
  /// **'Note'**
  String get plannedExtra_dialog_note;

  /// Web en.json "plannedExtra.dialog.overBalance".
  ///
  /// In en, this message translates to:
  /// **'That\'s more than is owed in {month}. Plan at most {amount}.'**
  String plannedExtra_dialog_overBalance(String month, String amount);

  /// Web en.json "plannedExtra.dialog.pinned".
  ///
  /// In en, this message translates to:
  /// **'Payments count toward this, so its month and debt are fixed.'**
  String get plannedExtra_dialog_pinned;

  /// Web en.json "plannedExtra.dialog.save".
  ///
  /// In en, this message translates to:
  /// **'Save'**
  String get plannedExtra_dialog_save;

  /// Web en.json "plannedExtra.editLabel".
  ///
  /// In en, this message translates to:
  /// **'Edit the planned extra for {month}'**
  String plannedExtra_editLabel(String month);

  /// Web en.json "plannedExtra.empty".
  ///
  /// In en, this message translates to:
  /// **'None planned. Add one when you know extra money is coming for a month.'**
  String get plannedExtra_empty;

  /// Web en.json "plannedExtra.forDebt".
  ///
  /// In en, this message translates to:
  /// **'{name}'**
  String plannedExtra_forDebt(String name);

  /// Web en.json "plannedExtra.heading".
  ///
  /// In en, this message translates to:
  /// **'Planned extra payments'**
  String get plannedExtra_heading;

  /// Web en.json "plannedExtra.history".
  ///
  /// In en, this message translates to:
  /// **'A month that has passed'**
  String get plannedExtra_history;

  /// Web en.json "plannedExtra.lede".
  ///
  /// In en, this message translates to:
  /// **'Extra money you know is coming one month, like a bonus. Goes on top of your extra.'**
  String get plannedExtra_lede;

  /// Web en.json "plannedExtra.letThePlanDecide".
  ///
  /// In en, this message translates to:
  /// **'Let the plan decide'**
  String get plannedExtra_letThePlanDecide;

  /// Web en.json "plannedExtra.letThePlanDecideIn".
  ///
  /// In en, this message translates to:
  /// **'Let the plan decide ({name} in {month})'**
  String plannedExtra_letThePlanDecideIn(String name, String month);

  /// Web en.json "plannedExtra.letThePlanDecideNow".
  ///
  /// In en, this message translates to:
  /// **'Let the plan decide ({name} now)'**
  String plannedExtra_letThePlanDecideNow(String name);

  /// Web en.json "plannedExtra.none".
  ///
  /// In en, this message translates to:
  /// **'No planned extra'**
  String get plannedExtra_none;

  /// Web en.json "plannedExtra.notNeeded".
  ///
  /// In en, this message translates to:
  /// **'Not needed'**
  String get plannedExtra_notNeeded;

  /// Web en.json "plannedExtra.notNeededNote".
  ///
  /// In en, this message translates to:
  /// **'No debt is left to take it, so the plan does not count it.'**
  String get plannedExtra_notNeededNote;

  /// Web en.json "plannedExtra.paid".
  ///
  /// In en, this message translates to:
  /// **'Paid'**
  String get plannedExtra_paid;

  /// Web en.json "plannedExtra.partlyPaid".
  ///
  /// In en, this message translates to:
  /// **'Paid {paid} of {amount}'**
  String plannedExtra_partlyPaid(String paid, String amount);

  /// Mobile only (l10n/mobile.en.json "plannedExtra.phone.deleteNamedLabel").
  ///
  /// In en, this message translates to:
  /// **'Delete the planned extra for {name} in {month}'**
  String plannedExtra_phone_deleteNamedLabel(String name, String month);

  /// Mobile only (l10n/mobile.en.json "plannedExtra.phone.editNamedLabel").
  ///
  /// In en, this message translates to:
  /// **'Edit the planned extra for {name} in {month}'**
  String plannedExtra_phone_editNamedLabel(String name, String month);

  /// Web en.json "plannedExtra.removeBody".
  ///
  /// In en, this message translates to:
  /// **'The plan stops counting it. Payments already logged toward it are untouched.'**
  String get plannedExtra_removeBody;

  /// Web en.json "plannedExtra.removeTitle".
  ///
  /// In en, this message translates to:
  /// **'Delete this planned extra?'**
  String get plannedExtra_removeTitle;

  /// Web en.json "plannedExtra.removed".
  ///
  /// In en, this message translates to:
  /// **'Planned extra deleted. Payments counted toward it stay, unlinked.'**
  String get plannedExtra_removed;

  /// Web en.json "plannedExtra.rollsOn".
  ///
  /// In en, this message translates to:
  /// **'{name} is paid off by then, so this goes to {target}.'**
  String plannedExtra_rollsOn(String name, String target);

  /// Web en.json "plannedExtra.saved".
  ///
  /// In en, this message translates to:
  /// **'Planned extra saved.'**
  String get plannedExtra_saved;

  /// Web en.json "plannedExtra.unpaid".
  ///
  /// In en, this message translates to:
  /// **'Not paid yet'**
  String get plannedExtra_unpaid;

  /// Web en.json "planner.all".
  ///
  /// In en, this message translates to:
  /// **'Every figure for {month}'**
  String planner_all(String month);

  /// Web en.json "planner.apply.already".
  ///
  /// In en, this message translates to:
  /// **'That change was already applied or removed.'**
  String get planner_apply_already;

  /// Web en.json "planner.apply.confirm".
  ///
  /// In en, this message translates to:
  /// **'Apply'**
  String get planner_apply_confirm;

  /// Web en.json "planner.apply.debtStays".
  ///
  /// In en, this message translates to:
  /// **'Your real budget still counts {debt}\'s minimum. Pay it off or archive it there.'**
  String planner_apply_debtStays(String debt);

  /// Web en.json "planner.apply.done".
  ///
  /// In en, this message translates to:
  /// **'Applied. {name} is updated in your budget.'**
  String planner_apply_done(String name);

  /// Web en.json "planner.apply.doneAmount".
  ///
  /// In en, this message translates to:
  /// **'Applied. {name} is now {amount} in your budget.'**
  String planner_apply_doneAmount(String name, String amount);

  /// Web en.json "planner.apply.doneGoal".
  ///
  /// In en, this message translates to:
  /// **'Applied. {name} is now {amount} a month from {month}.'**
  String planner_apply_doneGoal(String name, String amount, String month);

  /// Web en.json "planner.apply.donePause".
  ///
  /// In en, this message translates to:
  /// **'Applied. {name} is paused from {month}.'**
  String planner_apply_donePause(String name, String month);

  /// Web en.json "planner.apply.field.amount".
  ///
  /// In en, this message translates to:
  /// **'Amount'**
  String get planner_apply_field_amount;

  /// Web en.json "planner.apply.field.effectiveFrom".
  ///
  /// In en, this message translates to:
  /// **'Amount from'**
  String get planner_apply_field_effectiveFrom;

  /// Web en.json "planner.apply.field.endDate".
  ///
  /// In en, this message translates to:
  /// **'Last pay date'**
  String get planner_apply_field_endDate;

  /// Web en.json "planner.apply.field.endsOn".
  ///
  /// In en, this message translates to:
  /// **'Ends on'**
  String get planner_apply_field_endsOn;

  /// Web en.json "planner.apply.field.fromPeriod".
  ///
  /// In en, this message translates to:
  /// **'From'**
  String get planner_apply_field_fromPeriod;

  /// Web en.json "planner.apply.field.month".
  ///
  /// In en, this message translates to:
  /// **'Month'**
  String get planner_apply_field_month;

  /// Web en.json "planner.apply.field.name".
  ///
  /// In en, this message translates to:
  /// **'Name'**
  String get planner_apply_field_name;

  /// Web en.json "planner.apply.field.schedule".
  ///
  /// In en, this message translates to:
  /// **'Schedule'**
  String get planner_apply_field_schedule;

  /// Web en.json "planner.apply.field.startDate".
  ///
  /// In en, this message translates to:
  /// **'Starts on'**
  String get planner_apply_field_startDate;

  /// Web en.json "planner.apply.gone".
  ///
  /// In en, this message translates to:
  /// **'This is gone from your real budget. Remove the change.'**
  String get planner_apply_gone;

  /// Web en.json "planner.apply.heading".
  ///
  /// In en, this message translates to:
  /// **'Apply to my budget?'**
  String get planner_apply_heading;

  /// Web en.json "planner.apply.stale".
  ///
  /// In en, this message translates to:
  /// **'Your real budget changed. Check the new values.'**
  String get planner_apply_stale;

  /// Web en.json "planner.apply.sum.ADD.BILL".
  ///
  /// In en, this message translates to:
  /// **'Add {name} to your real budget.'**
  String planner_apply_sum_ADD_BILL(String name);

  /// Web en.json "planner.apply.sum.ADD.ENVELOPE".
  ///
  /// In en, this message translates to:
  /// **'Add {name} for {month} to your real budget.'**
  String planner_apply_sum_ADD_ENVELOPE(String name, String month);

  /// Web en.json "planner.apply.sum.ADD.INCOME".
  ///
  /// In en, this message translates to:
  /// **'Add {name} to your real budget.'**
  String planner_apply_sum_ADD_INCOME(String name);

  /// Web en.json "planner.apply.sum.EDIT.BILL".
  ///
  /// In en, this message translates to:
  /// **'Change {name} in your real budget.'**
  String planner_apply_sum_EDIT_BILL(String name);

  /// Web en.json "planner.apply.sum.EDIT.DEBT_PLAN".
  ///
  /// In en, this message translates to:
  /// **'Change the debt plan\'s extra in your real budget.'**
  String get planner_apply_sum_EDIT_DEBT_PLAN;

  /// Web en.json "planner.apply.sum.EDIT.ENVELOPE".
  ///
  /// In en, this message translates to:
  /// **'Change {name} for {month} in your real budget.'**
  String planner_apply_sum_EDIT_ENVELOPE(String name, String month);

  /// Web en.json "planner.apply.sum.EDIT.GOAL".
  ///
  /// In en, this message translates to:
  /// **'Change {name}\'s monthly amount from {month} in your real budget.'**
  String planner_apply_sum_EDIT_GOAL(String name, String month);

  /// Web en.json "planner.apply.sum.EDIT.INCOME".
  ///
  /// In en, this message translates to:
  /// **'Change {name} in your real budget.'**
  String planner_apply_sum_EDIT_INCOME(String name);

  /// Web en.json "planner.apply.sum.PAUSE.GOAL".
  ///
  /// In en, this message translates to:
  /// **'Pause {name} from {month} in your real budget.'**
  String planner_apply_sum_PAUSE_GOAL(String name, String month);

  /// Web en.json "planner.apply.sum.REMOVE.BILL".
  ///
  /// In en, this message translates to:
  /// **'Retire {name} in your real budget. Its paid months are kept.'**
  String planner_apply_sum_REMOVE_BILL(String name);

  /// Web en.json "planner.apply.sum.REMOVE.ENVELOPE".
  ///
  /// In en, this message translates to:
  /// **'Delete {name} for {month} from your real budget.'**
  String planner_apply_sum_REMOVE_ENVELOPE(String name, String month);

  /// Web en.json "planner.apply.sum.REMOVE.INCOME".
  ///
  /// In en, this message translates to:
  /// **'Retire {name} in your real budget. Its paid months are kept.'**
  String planner_apply_sum_REMOVE_INCOME(String name);

  /// Web en.json "planner.apply.to".
  ///
  /// In en, this message translates to:
  /// **'becomes'**
  String get planner_apply_to;

  /// Web en.json "planner.back".
  ///
  /// In en, this message translates to:
  /// **'All scenarios'**
  String get planner_back;

  /// Web en.json "planner.banner".
  ///
  /// In en, this message translates to:
  /// **'Scenario: your real budget won\'t change.'**
  String get planner_banner;

  /// Web en.json "planner.bills.add".
  ///
  /// In en, this message translates to:
  /// **'Add a bill'**
  String get planner_bills_add;

  /// Web en.json "planner.bills.heading".
  ///
  /// In en, this message translates to:
  /// **'Bills'**
  String get planner_bills_heading;

  /// Web en.json "planner.change.add".
  ///
  /// In en, this message translates to:
  /// **'Add a change'**
  String get planner_change_add;

  /// Web en.json "planner.change.apply".
  ///
  /// In en, this message translates to:
  /// **'Apply to my budget…'**
  String get planner_change_apply;

  /// Web en.json "planner.change.applyNamed".
  ///
  /// In en, this message translates to:
  /// **'Apply {name} to my budget'**
  String planner_change_applyNamed(String name);

  /// Web en.json "planner.change.editNamed".
  ///
  /// In en, this message translates to:
  /// **'Edit change to {name}'**
  String planner_change_editNamed(String name);

  /// Web en.json "planner.change.line.amount".
  ///
  /// In en, this message translates to:
  /// **'{amount}'**
  String planner_change_line_amount(String amount);

  /// Web en.json "planner.change.line.amountFrom".
  ///
  /// In en, this message translates to:
  /// **'{amount} from {whenValue}'**
  String planner_change_line_amountFrom(String amount, String whenValue);

  /// Web en.json "planner.change.line.amountIn".
  ///
  /// In en, this message translates to:
  /// **'{amount} once, in {whenValue}'**
  String planner_change_line_amountIn(String amount, String whenValue);

  /// Web en.json "planner.change.line.fromTo".
  ///
  /// In en, this message translates to:
  /// **'{from} → {to}'**
  String planner_change_line_fromTo(String from, String to);

  /// Web en.json "planner.change.line.fromToFrom".
  ///
  /// In en, this message translates to:
  /// **'{from} → {to} from {whenValue}'**
  String planner_change_line_fromToFrom(String from, String to, String whenValue);

  /// Web en.json "planner.change.line.fromToIn".
  ///
  /// In en, this message translates to:
  /// **'{from} → {to} in {whenValue}'**
  String planner_change_line_fromToIn(String from, String to, String whenValue);

  /// Web en.json "planner.change.line.lastPay".
  ///
  /// In en, this message translates to:
  /// **'Last pay {date}'**
  String planner_change_line_lastPay(String date);

  /// Web en.json "planner.change.line.leftOut".
  ///
  /// In en, this message translates to:
  /// **'Left out of this scenario'**
  String get planner_change_line_leftOut;

  /// Web en.json "planner.change.line.pause".
  ///
  /// In en, this message translates to:
  /// **'Nothing set aside from {whenValue}'**
  String planner_change_line_pause(String whenValue);

  /// Web en.json "planner.change.none".
  ///
  /// In en, this message translates to:
  /// **'No changes yet. This matches your real plan.'**
  String get planner_change_none;

  /// Web en.json "planner.change.remove".
  ///
  /// In en, this message translates to:
  /// **'Remove'**
  String get planner_change_remove;

  /// Web en.json "planner.change.undo".
  ///
  /// In en, this message translates to:
  /// **'Undo change'**
  String get planner_change_undo;

  /// Web en.json "planner.change.undoNamed".
  ///
  /// In en, this message translates to:
  /// **'Undo change to {name}'**
  String planner_change_undoNamed(String name);

  /// Web en.json "planner.change.useReal".
  ///
  /// In en, this message translates to:
  /// **'Use real value'**
  String get planner_change_useReal;

  /// Web en.json "planner.changes.full".
  ///
  /// In en, this message translates to:
  /// **'This scenario has {count} changes, the most it keeps.'**
  String planner_changes_full(String count);

  /// Web en.json "planner.changes.heading".
  ///
  /// In en, this message translates to:
  /// **'Changes'**
  String get planner_changes_heading;

  /// Web en.json "planner.debt.heading".
  ///
  /// In en, this message translates to:
  /// **'Debt plan'**
  String get planner_debt_heading;

  /// Web en.json "planner.debtExtra".
  ///
  /// In en, this message translates to:
  /// **'Extra each month'**
  String get planner_debtExtra;

  /// Web en.json "planner.delete.done".
  ///
  /// In en, this message translates to:
  /// **'Deleted.'**
  String get planner_delete_done;

  /// Web en.json "planner.delete.heading".
  ///
  /// In en, this message translates to:
  /// **'Delete {name}?'**
  String planner_delete_heading(String name);

  /// Web en.json "planner.delete.message".
  ///
  /// In en, this message translates to:
  /// **'Your real budget isn\'t affected.'**
  String get planner_delete_message;

  /// Web en.json "planner.dialog.addBill".
  ///
  /// In en, this message translates to:
  /// **'Add a bill'**
  String get planner_dialog_addBill;

  /// Web en.json "planner.dialog.addEnvelope".
  ///
  /// In en, this message translates to:
  /// **'Add an envelope'**
  String get planner_dialog_addEnvelope;

  /// Web en.json "planner.dialog.addIncome".
  ///
  /// In en, this message translates to:
  /// **'Add income'**
  String get planner_dialog_addIncome;

  /// Web en.json "planner.dialog.amount".
  ///
  /// In en, this message translates to:
  /// **'Amount'**
  String get planner_dialog_amount;

  /// Web en.json "planner.dialog.debtPlan".
  ///
  /// In en, this message translates to:
  /// **'Change the debt plan\'s extra'**
  String get planner_dialog_debtPlan;

  /// Web en.json "planner.dialog.editBill".
  ///
  /// In en, this message translates to:
  /// **'Change a bill'**
  String get planner_dialog_editBill;

  /// Web en.json "planner.dialog.editEnvelope".
  ///
  /// In en, this message translates to:
  /// **'Change an envelope'**
  String get planner_dialog_editEnvelope;

  /// Web en.json "planner.dialog.editIncome".
  ///
  /// In en, this message translates to:
  /// **'Change income'**
  String get planner_dialog_editIncome;

  /// Web en.json "planner.dialog.extra".
  ///
  /// In en, this message translates to:
  /// **'Extra each month'**
  String get planner_dialog_extra;

  /// Web en.json "planner.dialog.forMonth".
  ///
  /// In en, this message translates to:
  /// **'For {month}.'**
  String planner_dialog_forMonth(String month);

  /// Web en.json "planner.dialog.from".
  ///
  /// In en, this message translates to:
  /// **'Amount applies from'**
  String get planner_dialog_from;

  /// Web en.json "planner.dialog.fromHint".
  ///
  /// In en, this message translates to:
  /// **'Only used when the amount changes.'**
  String get planner_dialog_fromHint;

  /// Web en.json "planner.dialog.goal".
  ///
  /// In en, this message translates to:
  /// **'Change {name}\'s monthly amount'**
  String planner_dialog_goal(String name);

  /// Web en.json "planner.dialog.goalAmount".
  ///
  /// In en, this message translates to:
  /// **'Monthly amount'**
  String get planner_dialog_goalAmount;

  /// Web en.json "planner.dialog.goalFrom".
  ///
  /// In en, this message translates to:
  /// **'From'**
  String get planner_dialog_goalFrom;

  /// Web en.json "planner.dialog.goalHint".
  ///
  /// In en, this message translates to:
  /// **'Enter 0 to pause the goal from that month.'**
  String get planner_dialog_goalHint;

  /// Web en.json "planner.dialog.lastPay".
  ///
  /// In en, this message translates to:
  /// **'Last pay date'**
  String get planner_dialog_lastPay;

  /// Web en.json "planner.dialog.lastPayHint".
  ///
  /// In en, this message translates to:
  /// **'Paychecks up to this day still count.'**
  String get planner_dialog_lastPayHint;

  /// Web en.json "planner.dialog.name".
  ///
  /// In en, this message translates to:
  /// **'Name'**
  String get planner_dialog_name;

  /// Web en.json "planner.dialog.nothingChanged".
  ///
  /// In en, this message translates to:
  /// **'Change something first.'**
  String get planner_dialog_nothingChanged;

  /// Web en.json "planner.dialog.retireIncome".
  ///
  /// In en, this message translates to:
  /// **'Retire income'**
  String get planner_dialog_retireIncome;

  /// Web en.json "planner.dialog.start".
  ///
  /// In en, this message translates to:
  /// **'Starts on (optional)'**
  String get planner_dialog_start;

  /// Web en.json "planner.diff.less".
  ///
  /// In en, this message translates to:
  /// **'-{amount} less'**
  String planner_diff_less(String amount);

  /// Web en.json "planner.diff.lessLeft".
  ///
  /// In en, this message translates to:
  /// **'-{amount} less left'**
  String planner_diff_lessLeft(String amount);

  /// Web en.json "planner.diff.more".
  ///
  /// In en, this message translates to:
  /// **'+{amount} more'**
  String planner_diff_more(String amount);

  /// Web en.json "planner.diff.moreLeft".
  ///
  /// In en, this message translates to:
  /// **'+{amount} more left'**
  String planner_diff_moreLeft(String amount);

  /// Web en.json "planner.diff.same".
  ///
  /// In en, this message translates to:
  /// **'No change'**
  String get planner_diff_same;

  /// Web en.json "planner.duplicate.done".
  ///
  /// In en, this message translates to:
  /// **'Duplicated.'**
  String get planner_duplicate_done;

  /// Web en.json "planner.duplicate.name".
  ///
  /// In en, this message translates to:
  /// **'{name} copy'**
  String planner_duplicate_name(String name);

  /// Web en.json "planner.duplicate.title".
  ///
  /// In en, this message translates to:
  /// **'Duplicate scenario'**
  String get planner_duplicate_title;

  /// Web en.json "planner.empty.body".
  ///
  /// In en, this message translates to:
  /// **'Try a cheaper flat, a new job or an extra debt payment.'**
  String get planner_empty_body;

  /// Web en.json "planner.empty.heading".
  ///
  /// In en, this message translates to:
  /// **'Nothing to compare yet'**
  String get planner_empty_heading;

  /// Web en.json "planner.envelopes.add".
  ///
  /// In en, this message translates to:
  /// **'Add an envelope'**
  String get planner_envelopes_add;

  /// Web en.json "planner.envelopes.heading".
  ///
  /// In en, this message translates to:
  /// **'Envelopes in {month}'**
  String planner_envelopes_heading(String month);

  /// Web en.json "planner.figures.bills".
  ///
  /// In en, this message translates to:
  /// **'Bills'**
  String get planner_figures_bills;

  /// Web en.json "planner.figures.caption".
  ///
  /// In en, this message translates to:
  /// **'Real and scenario figures for {month}'**
  String planner_figures_caption(String month);

  /// Web en.json "planner.figures.committed".
  ///
  /// In en, this message translates to:
  /// **'Committed'**
  String get planner_figures_committed;

  /// Web en.json "planner.figures.debt".
  ///
  /// In en, this message translates to:
  /// **'Debt payments'**
  String get planner_figures_debt;

  /// Web en.json "planner.figures.difference".
  ///
  /// In en, this message translates to:
  /// **'Difference'**
  String get planner_figures_difference;

  /// Web en.json "planner.figures.envelopes".
  ///
  /// In en, this message translates to:
  /// **'Envelopes'**
  String get planner_figures_envelopes;

  /// Web en.json "planner.figures.goals".
  ///
  /// In en, this message translates to:
  /// **'Goals'**
  String get planner_figures_goals;

  /// Web en.json "planner.figures.income".
  ///
  /// In en, this message translates to:
  /// **'Income'**
  String get planner_figures_income;

  /// Web en.json "planner.figures.item".
  ///
  /// In en, this message translates to:
  /// **'Figure'**
  String get planner_figures_item;

  /// Web en.json "planner.figures.left".
  ///
  /// In en, this message translates to:
  /// **'What\'s left'**
  String get planner_figures_left;

  /// Web en.json "planner.figures.notInPlan".
  ///
  /// In en, this message translates to:
  /// **'Spent outside your plan'**
  String get planner_figures_notInPlan;

  /// Web en.json "planner.figures.overPlan".
  ///
  /// In en, this message translates to:
  /// **'Spent past envelopes'**
  String get planner_figures_overPlan;

  /// Web en.json "planner.figures.real".
  ///
  /// In en, this message translates to:
  /// **'Real'**
  String get planner_figures_real;

  /// Web en.json "planner.figures.scenario".
  ///
  /// In en, this message translates to:
  /// **'Scenario'**
  String get planner_figures_scenario;

  /// Web en.json "planner.goals.heading".
  ///
  /// In en, this message translates to:
  /// **'Goals'**
  String get planner_goals_heading;

  /// Web en.json "planner.goals.hint".
  ///
  /// In en, this message translates to:
  /// **'A plan only. No money moves into or out of a goal.'**
  String get planner_goals_hint;

  /// Web en.json "planner.heading".
  ///
  /// In en, this message translates to:
  /// **'Scenarios'**
  String get planner_heading;

  /// Web en.json "planner.income.add".
  ///
  /// In en, this message translates to:
  /// **'Add income'**
  String get planner_income_add;

  /// Web en.json "planner.income.heading".
  ///
  /// In en, this message translates to:
  /// **'Income'**
  String get planner_income_heading;

  /// Web en.json "planner.kind.ADD.BILL".
  ///
  /// In en, this message translates to:
  /// **'Add bill {name}'**
  String planner_kind_ADD_BILL(String name);

  /// Web en.json "planner.kind.ADD.ENVELOPE".
  ///
  /// In en, this message translates to:
  /// **'Add envelope {name}'**
  String planner_kind_ADD_ENVELOPE(String name);

  /// Web en.json "planner.kind.ADD.INCOME".
  ///
  /// In en, this message translates to:
  /// **'Add income {name}'**
  String planner_kind_ADD_INCOME(String name);

  /// Web en.json "planner.kind.EDIT.BILL".
  ///
  /// In en, this message translates to:
  /// **'Change bill {name}'**
  String planner_kind_EDIT_BILL(String name);

  /// Web en.json "planner.kind.EDIT.DEBT_PLAN".
  ///
  /// In en, this message translates to:
  /// **'Change the debt plan\'s extra'**
  String get planner_kind_EDIT_DEBT_PLAN;

  /// Web en.json "planner.kind.EDIT.ENVELOPE".
  ///
  /// In en, this message translates to:
  /// **'Change envelope {name}'**
  String planner_kind_EDIT_ENVELOPE(String name);

  /// Web en.json "planner.kind.EDIT.GOAL".
  ///
  /// In en, this message translates to:
  /// **'Change {name}\'s monthly amount'**
  String planner_kind_EDIT_GOAL(String name);

  /// Web en.json "planner.kind.EDIT.INCOME".
  ///
  /// In en, this message translates to:
  /// **'Change income {name}'**
  String planner_kind_EDIT_INCOME(String name);

  /// Web en.json "planner.kind.PAUSE.GOAL".
  ///
  /// In en, this message translates to:
  /// **'Pause goal {name}'**
  String planner_kind_PAUSE_GOAL(String name);

  /// Web en.json "planner.kind.REMOVE.BILL".
  ///
  /// In en, this message translates to:
  /// **'Remove bill {name}'**
  String planner_kind_REMOVE_BILL(String name);

  /// Web en.json "planner.kind.REMOVE.ENVELOPE".
  ///
  /// In en, this message translates to:
  /// **'Remove envelope {name}'**
  String planner_kind_REMOVE_ENVELOPE(String name);

  /// Web en.json "planner.kind.REMOVE.INCOME".
  ///
  /// In en, this message translates to:
  /// **'Retire income {name}'**
  String planner_kind_REMOVE_INCOME(String name);

  /// Web en.json "planner.kind.debtPlan".
  ///
  /// In en, this message translates to:
  /// **'debt plan'**
  String get planner_kind_debtPlan;

  /// Web en.json "planner.lede".
  ///
  /// In en, this message translates to:
  /// **'Try changes to your plan without touching your real budget.'**
  String get planner_lede;

  /// Web en.json "planner.limit".
  ///
  /// In en, this message translates to:
  /// **'You have {count} scenarios. Delete one to add more.'**
  String planner_limit(String count);

  /// Web en.json "planner.line.changesFrom".
  ///
  /// In en, this message translates to:
  /// **'Changes to {amount} from {month}.'**
  String planner_line_changesFrom(String amount, String month);

  /// Web en.json "planner.line.debtGoesToo".
  ///
  /// In en, this message translates to:
  /// **'Its debt\'s minimum goes too, in this scenario only.'**
  String get planner_line_debtGoesToo;

  /// Web en.json "planner.line.editNamed".
  ///
  /// In en, this message translates to:
  /// **'Edit {name}'**
  String planner_line_editNamed(String name);

  /// Web en.json "planner.line.noAmount".
  ///
  /// In en, this message translates to:
  /// **'none'**
  String get planner_line_noAmount;

  /// Web en.json "planner.line.none".
  ///
  /// In en, this message translates to:
  /// **'Nothing this month.'**
  String get planner_line_none;

  /// Web en.json "planner.line.pausedFrom".
  ///
  /// In en, this message translates to:
  /// **'Paused from {month}.'**
  String planner_line_pausedFrom(String month);

  /// Web en.json "planner.line.pausesFrom".
  ///
  /// In en, this message translates to:
  /// **'Pauses from {month}.'**
  String planner_line_pausesFrom(String month);

  /// Web en.json "planner.line.putBack".
  ///
  /// In en, this message translates to:
  /// **'Put back'**
  String get planner_line_putBack;

  /// Web en.json "planner.line.putBackNamed".
  ///
  /// In en, this message translates to:
  /// **'Put back {name}'**
  String planner_line_putBackNamed(String name);

  /// Web en.json "planner.line.real".
  ///
  /// In en, this message translates to:
  /// **'Real'**
  String get planner_line_real;

  /// Web en.json "planner.line.remove".
  ///
  /// In en, this message translates to:
  /// **'Remove'**
  String get planner_line_remove;

  /// Web en.json "planner.line.removeNamed".
  ///
  /// In en, this message translates to:
  /// **'Remove {name} from this scenario'**
  String planner_line_removeNamed(String name);

  /// Web en.json "planner.line.scenario".
  ///
  /// In en, this message translates to:
  /// **'Scenario'**
  String get planner_line_scenario;

  /// Web en.json "planner.line.undo".
  ///
  /// In en, this message translates to:
  /// **'Undo'**
  String get planner_line_undo;

  /// Web en.json "planner.line.undoNamed".
  ///
  /// In en, this message translates to:
  /// **'Undo change to {name}'**
  String planner_line_undoNamed(String name);

  /// Web en.json "planner.listNote".
  ///
  /// In en, this message translates to:
  /// **'Scenarios never change your real budget.'**
  String get planner_listNote;

  /// Web en.json "planner.mark.ADDED".
  ///
  /// In en, this message translates to:
  /// **'Added'**
  String get planner_mark_ADDED;

  /// Web en.json "planner.mark.EDITED".
  ///
  /// In en, this message translates to:
  /// **'Changed'**
  String get planner_mark_EDITED;

  /// Web en.json "planner.mark.REMOVED".
  ///
  /// In en, this message translates to:
  /// **'Removed'**
  String get planner_mark_REMOVED;

  /// Web en.json "planner.mark.STALE".
  ///
  /// In en, this message translates to:
  /// **'Needs a look'**
  String get planner_mark_STALE;

  /// Web en.json "planner.month.hint".
  ///
  /// In en, this message translates to:
  /// **'This month to 24 months ahead.'**
  String get planner_month_hint;

  /// Web en.json "planner.month.label".
  ///
  /// In en, this message translates to:
  /// **'Month'**
  String get planner_month_label;

  /// Web en.json "planner.name".
  ///
  /// In en, this message translates to:
  /// **'Name'**
  String get planner_name;

  /// Web en.json "planner.new".
  ///
  /// In en, this message translates to:
  /// **'New scenario'**
  String get planner_new;

  /// Web en.json "planner.new.title".
  ///
  /// In en, this message translates to:
  /// **'New scenario'**
  String get planner_new_title;

  /// Web en.json "planner.notFound".
  ///
  /// In en, this message translates to:
  /// **'That scenario could not be found.'**
  String get planner_notFound;

  /// Web en.json "planner.note.paid-off-debts-left-out".
  ///
  /// In en, this message translates to:
  /// **'A debt your plan pays off before this month is left out, with its bill.'**
  String get planner_note_paid_off_debts_left_out;

  /// Mobile only (l10n/mobile.en.json "planner.phone.parts").
  ///
  /// In en, this message translates to:
  /// **'Show what makes up Committed'**
  String get planner_phone_parts;

  /// Mobile only (l10n/mobile.en.json "planner.phone.partsHide").
  ///
  /// In en, this message translates to:
  /// **'Hide the parts'**
  String get planner_phone_partsHide;

  /// Web en.json "planner.rename.done".
  ///
  /// In en, this message translates to:
  /// **'Renamed.'**
  String get planner_rename_done;

  /// Web en.json "planner.rename.title".
  ///
  /// In en, this message translates to:
  /// **'Rename scenario'**
  String get planner_rename_title;

  /// Web en.json "planner.row.by".
  ///
  /// In en, this message translates to:
  /// **'{name} · {count} changes'**
  String planner_row_by(String name, String count);

  /// Web en.json "planner.row.byOne".
  ///
  /// In en, this message translates to:
  /// **'{name} · 1 change'**
  String planner_row_byOne(String name);

  /// Web en.json "planner.row.changesMany".
  ///
  /// In en, this message translates to:
  /// **'{count} changes'**
  String planner_row_changesMany(String count);

  /// Web en.json "planner.row.changesOne".
  ///
  /// In en, this message translates to:
  /// **'1 change'**
  String get planner_row_changesOne;

  /// Web en.json "planner.row.deleteNamed".
  ///
  /// In en, this message translates to:
  /// **'Delete {name}'**
  String planner_row_deleteNamed(String name);

  /// Web en.json "planner.row.duplicate".
  ///
  /// In en, this message translates to:
  /// **'Duplicate'**
  String get planner_row_duplicate;

  /// Web en.json "planner.row.duplicateNamed".
  ///
  /// In en, this message translates to:
  /// **'Duplicate {name}'**
  String planner_row_duplicateNamed(String name);

  /// Web en.json "planner.row.needsLookChip".
  ///
  /// In en, this message translates to:
  /// **'{count} need a look'**
  String planner_row_needsLookChip(String count);

  /// Web en.json "planner.row.needsLookChipOne".
  ///
  /// In en, this message translates to:
  /// **'1 needs a look'**
  String get planner_row_needsLookChipOne;

  /// Web en.json "planner.row.rename".
  ///
  /// In en, this message translates to:
  /// **'Rename'**
  String get planner_row_rename;

  /// Web en.json "planner.row.renameNamed".
  ///
  /// In en, this message translates to:
  /// **'Rename {name}'**
  String planner_row_renameNamed(String name);

  /// Web en.json "planner.run.caption".
  ///
  /// In en, this message translates to:
  /// **'What\'s left each month for the next 12 months, real and scenario'**
  String get planner_run_caption;

  /// Web en.json "planner.run.chart".
  ///
  /// In en, this message translates to:
  /// **'What\'s left each month, real and scenario'**
  String get planner_run_chart;

  /// Web en.json "planner.run.coincident".
  ///
  /// In en, this message translates to:
  /// **'Real and scenario are the same every month, so they are one line.'**
  String get planner_run_coincident;

  /// Web en.json "planner.run.debtFree".
  ///
  /// In en, this message translates to:
  /// **'Debt-free in {scenario}. Without these changes, {real}.'**
  String planner_run_debtFree(String scenario, String real);

  /// Web en.json "planner.run.heading".
  ///
  /// In en, this message translates to:
  /// **'Next 12 months'**
  String get planner_run_heading;

  /// Web en.json "planner.run.month".
  ///
  /// In en, this message translates to:
  /// **'Month'**
  String get planner_run_month;

  /// Web en.json "planner.run.said.real".
  ///
  /// In en, this message translates to:
  /// **'Real: {first} left in {firstMonth}, {last} in {lastMonth}.'**
  String planner_run_said_real(String first, String firstMonth, String last, String lastMonth);

  /// Web en.json "planner.run.said.scenario".
  ///
  /// In en, this message translates to:
  /// **'Scenario: {first} left in {firstMonth}, {last} in {lastMonth}.'**
  String planner_run_said_scenario(String first, String firstMonth, String last, String lastMonth);

  /// Web en.json "planner.run.showTable".
  ///
  /// In en, this message translates to:
  /// **'Show as a table'**
  String get planner_run_showTable;

  /// Web en.json "planner.side.difference".
  ///
  /// In en, this message translates to:
  /// **'Difference'**
  String get planner_side_difference;

  /// Web en.json "planner.side.differenceLess".
  ///
  /// In en, this message translates to:
  /// **'−{amount}'**
  String planner_side_differenceLess(String amount);

  /// Web en.json "planner.side.differenceMore".
  ///
  /// In en, this message translates to:
  /// **'+{amount}'**
  String planner_side_differenceMore(String amount);

  /// Web en.json "planner.side.differenceSame".
  ///
  /// In en, this message translates to:
  /// **'{amount}'**
  String planner_side_differenceSame(String amount);

  /// Web en.json "planner.side.lessFree".
  ///
  /// In en, this message translates to:
  /// **'less still free'**
  String get planner_side_lessFree;

  /// Web en.json "planner.side.moreFree".
  ///
  /// In en, this message translates to:
  /// **'more still free'**
  String get planner_side_moreFree;

  /// Web en.json "planner.side.real".
  ///
  /// In en, this message translates to:
  /// **'Real budget'**
  String get planner_side_real;

  /// Web en.json "planner.side.sameFree".
  ///
  /// In en, this message translates to:
  /// **'No change'**
  String get planner_side_sameFree;

  /// Web en.json "planner.side.scenario".
  ///
  /// In en, this message translates to:
  /// **'This scenario'**
  String get planner_side_scenario;

  /// Web en.json "planner.side.stillFree".
  ///
  /// In en, this message translates to:
  /// **'still free'**
  String get planner_side_stillFree;

  /// Web en.json "planner.status.TARGET_CHANGED".
  ///
  /// In en, this message translates to:
  /// **'{name} changed in your real plan. The scenario keeps its value.'**
  String planner_status_TARGET_CHANGED(String name);

  /// Web en.json "planner.status.TARGET_GONE".
  ///
  /// In en, this message translates to:
  /// **'{name} is gone from your real plan.'**
  String planner_status_TARGET_GONE(String name);

  /// Web en.json "planner.status.UNREADABLE".
  ///
  /// In en, this message translates to:
  /// **'Made by a newer version of Nightjar Budget.'**
  String get planner_status_UNREADABLE;

  /// Web en.json "planner.title".
  ///
  /// In en, this message translates to:
  /// **'What if…'**
  String get planner_title;

  /// Web en.json "planner.viewer".
  ///
  /// In en, this message translates to:
  /// **'You can look, not change.'**
  String get planner_viewer;

  /// Web en.json "preferences.about.heading".
  ///
  /// In en, this message translates to:
  /// **'About'**
  String get preferences_about_heading;

  /// Web en.json "preferences.back".
  ///
  /// In en, this message translates to:
  /// **'Back to Preferences'**
  String get preferences_back;

  /// Web en.json "preferences.calendar".
  ///
  /// In en, this message translates to:
  /// **'Calendar feed'**
  String get preferences_calendar;

  /// Web en.json "preferences.calendarHint".
  ///
  /// In en, this message translates to:
  /// **'Bills and paydays in your own calendar app.'**
  String get preferences_calendarHint;

  /// Mobile only (l10n/mobile.en.json "preferences.cardReminderNames").
  ///
  /// In en, this message translates to:
  /// **'Name the card in reminders'**
  String get preferences_cardReminderNames;

  /// Mobile only (l10n/mobile.en.json "preferences.cardReminderNamesHint").
  ///
  /// In en, this message translates to:
  /// **'Shows the card\'s name on your lock screen, never amounts. This phone only.'**
  String get preferences_cardReminderNamesHint;

  /// Mobile only (l10n/mobile.en.json "preferences.cardReminders").
  ///
  /// In en, this message translates to:
  /// **'Card reminders'**
  String get preferences_cardReminders;

  /// Mobile only (l10n/mobile.en.json "preferences.cardRemindersBlocked").
  ///
  /// In en, this message translates to:
  /// **'Notifications are off for Nightjar Budget. Turn them on in your phone\'s settings.'**
  String get preferences_cardRemindersBlocked;

  /// Mobile only (l10n/mobile.en.json "preferences.cardRemindersHint").
  ///
  /// In en, this message translates to:
  /// **'One reminder per card when charges sit unpaid for 5 days. This phone only.'**
  String get preferences_cardRemindersHint;

  /// Web en.json "preferences.currency".
  ///
  /// In en, this message translates to:
  /// **'Show amounts in'**
  String get preferences_currency;

  /// Web en.json "preferences.currencyHint".
  ///
  /// In en, this message translates to:
  /// **'Your household uses {currency}.'**
  String preferences_currencyHint(String currency);

  /// Web en.json "preferences.devices".
  ///
  /// In en, this message translates to:
  /// **'Signed-in devices'**
  String get preferences_devices;

  /// Web en.json "preferences.devicesOnlyThis".
  ///
  /// In en, this message translates to:
  /// **'Only this browser'**
  String get preferences_devicesOnlyThis;

  /// Web en.json "preferences.devicesReview".
  ///
  /// In en, this message translates to:
  /// **'Review'**
  String get preferences_devicesReview;

  /// Web en.json "preferences.devicesSummary.many".
  ///
  /// In en, this message translates to:
  /// **'This browser and {count} more'**
  String preferences_devicesSummary_many(String count);

  /// Web en.json "preferences.devicesSummary.one".
  ///
  /// In en, this message translates to:
  /// **'This browser and 1 more'**
  String get preferences_devicesSummary_one;

  /// Mobile only (l10n/mobile.en.json "preferences.devicesSummaryPhone.many").
  ///
  /// In en, this message translates to:
  /// **'This phone and {count} more'**
  String preferences_devicesSummaryPhone_many(String count);

  /// Mobile only (l10n/mobile.en.json "preferences.devicesSummaryPhone.none").
  ///
  /// In en, this message translates to:
  /// **'Only this phone'**
  String get preferences_devicesSummaryPhone_none;

  /// Mobile only (l10n/mobile.en.json "preferences.devicesSummaryPhone.one").
  ///
  /// In en, this message translates to:
  /// **'This phone and 1 more'**
  String get preferences_devicesSummaryPhone_one;

  /// Web en.json "preferences.followDevice".
  ///
  /// In en, this message translates to:
  /// **'Follow this device'**
  String get preferences_followDevice;

  /// Web en.json "preferences.followHousehold".
  ///
  /// In en, this message translates to:
  /// **'Follow the household ({currency})'**
  String preferences_followHousehold(String currency);

  /// Web en.json "preferences.lede".
  ///
  /// In en, this message translates to:
  /// **'Just for you, {name}. Others in your household choose their own.'**
  String preferences_lede(String name);

  /// Web en.json "preferences.locale".
  ///
  /// In en, this message translates to:
  /// **'Language'**
  String get preferences_locale;

  /// Web en.json "preferences.localeHint".
  ///
  /// In en, this message translates to:
  /// **'Dates and numbers follow it.'**
  String get preferences_localeHint;

  /// Mobile only (l10n/mobile.en.json "preferences.localeHintPhone").
  ///
  /// In en, this message translates to:
  /// **'Saved with your membership. This app is English-only for now, whatever you choose.'**
  String get preferences_localeHintPhone;

  /// Web en.json "preferences.look.heading".
  ///
  /// In en, this message translates to:
  /// **'Look and language'**
  String get preferences_look_heading;

  /// Web en.json "preferences.password".
  ///
  /// In en, this message translates to:
  /// **'Password'**
  String get preferences_password;

  /// Web en.json "preferences.passwordChange".
  ///
  /// In en, this message translates to:
  /// **'Change'**
  String get preferences_passwordChange;

  /// Web en.json "preferences.privacy.heading".
  ///
  /// In en, this message translates to:
  /// **'Privacy and sign-in'**
  String get preferences_privacy_heading;

  /// Web en.json "preferences.reminders.heading".
  ///
  /// In en, this message translates to:
  /// **'Reminders and calendars'**
  String get preferences_reminders_heading;

  /// Web en.json "preferences.saved".
  ///
  /// In en, this message translates to:
  /// **'Preferences saved.'**
  String get preferences_saved;

  /// Web en.json "preferences.signOut".
  ///
  /// In en, this message translates to:
  /// **'Sign out'**
  String get preferences_signOut;

  /// Web en.json "preferences.signOutHint".
  ///
  /// In en, this message translates to:
  /// **'On this device only.'**
  String get preferences_signOutHint;

  /// Web en.json "preferences.theme".
  ///
  /// In en, this message translates to:
  /// **'Theme'**
  String get preferences_theme;

  /// Web en.json "preferences.theme.dark".
  ///
  /// In en, this message translates to:
  /// **'Dark'**
  String get preferences_theme_dark;

  /// Web en.json "preferences.theme.light".
  ///
  /// In en, this message translates to:
  /// **'Light'**
  String get preferences_theme_light;

  /// Web en.json "preferences.theme.system".
  ///
  /// In en, this message translates to:
  /// **'Match device'**
  String get preferences_theme_system;

  /// Web en.json "preferences.themeHint".
  ///
  /// In en, this message translates to:
  /// **'Dark is easier at night.'**
  String get preferences_themeHint;

  /// Web en.json "preferences.version".
  ///
  /// In en, this message translates to:
  /// **'Nightjar Budget {version}'**
  String preferences_version(String version);

  /// Web en.json "preferences.yourData".
  ///
  /// In en, this message translates to:
  /// **'Your data'**
  String get preferences_yourData;

  /// Web en.json "preferences.yourDataHint".
  ///
  /// In en, this message translates to:
  /// **'Stored on your server only.'**
  String get preferences_yourDataHint;

  /// Mobile only (l10n/mobile.en.json "privacy.hidden").
  ///
  /// In en, this message translates to:
  /// **'Nightjar Budget is hidden while the app is in the background.'**
  String get privacy_hidden;

  /// Mobile only (l10n/mobile.en.json "reminders.cardBodyHiddenOne").
  ///
  /// In en, this message translates to:
  /// **'1 card charge unpaid for {days} days'**
  String reminders_cardBodyHiddenOne(String days);

  /// Mobile only (l10n/mobile.en.json "reminders.cardBodyHiddenOther").
  ///
  /// In en, this message translates to:
  /// **'{count} card charges unpaid for {days} days'**
  String reminders_cardBodyHiddenOther(String count, String days);

  /// Mobile only (l10n/mobile.en.json "reminders.cardBodyNamedOne").
  ///
  /// In en, this message translates to:
  /// **'1 charge unpaid for {days} days'**
  String reminders_cardBodyNamedOne(String days);

  /// Mobile only (l10n/mobile.en.json "reminders.cardBodyNamedOther").
  ///
  /// In en, this message translates to:
  /// **'{count} charges unpaid for {days} days'**
  String reminders_cardBodyNamedOther(String count, String days);

  /// Mobile only (l10n/mobile.en.json "reminders.cardChannel").
  ///
  /// In en, this message translates to:
  /// **'Card reminders'**
  String get reminders_cardChannel;

  /// Mobile only (l10n/mobile.en.json "reminders.cardSummaryBody").
  ///
  /// In en, this message translates to:
  /// **'{count} cards have charges unpaid for {days} days'**
  String reminders_cardSummaryBody(String count, String days);

  /// Mobile only (l10n/mobile.en.json "reminders.cardSummaryTitle").
  ///
  /// In en, this message translates to:
  /// **'Time to pay your cards'**
  String get reminders_cardSummaryTitle;

  /// Mobile only (l10n/mobile.en.json "reminders.cardTitleHidden").
  ///
  /// In en, this message translates to:
  /// **'Time to pay a card'**
  String get reminders_cardTitleHidden;

  /// Mobile only (l10n/mobile.en.json "reminders.cardTitleNamed").
  ///
  /// In en, this message translates to:
  /// **'Time to pay {card}'**
  String reminders_cardTitleNamed(String card);

  /// Web en.json "role.MEMBER".
  ///
  /// In en, this message translates to:
  /// **'Member'**
  String get role_MEMBER;

  /// Web en.json "role.MEMBER.description".
  ///
  /// In en, this message translates to:
  /// **'can see and change the household\'s money'**
  String get role_MEMBER_description;

  /// Web en.json "role.MEMBER.fact".
  ///
  /// In en, this message translates to:
  /// **'Add, change and pay.'**
  String get role_MEMBER_fact;

  /// Web en.json "role.OWNER".
  ///
  /// In en, this message translates to:
  /// **'Owner'**
  String get role_OWNER;

  /// Web en.json "role.OWNER.description".
  ///
  /// In en, this message translates to:
  /// **'everything, including inviting and removing people'**
  String get role_OWNER_description;

  /// Web en.json "role.OWNER.fact".
  ///
  /// In en, this message translates to:
  /// **'Everything, plus people.'**
  String get role_OWNER_fact;

  /// Web en.json "role.VIEWER".
  ///
  /// In en, this message translates to:
  /// **'Viewer'**
  String get role_VIEWER;

  /// Web en.json "role.VIEWER.description".
  ///
  /// In en, this message translates to:
  /// **'can see the household\'s money, but not change it'**
  String get role_VIEWER_description;

  /// Web en.json "role.VIEWER.fact".
  ///
  /// In en, this message translates to:
  /// **'Sees it all, changes nothing.'**
  String get role_VIEWER_fact;

  /// Web en.json "rules.add".
  ///
  /// In en, this message translates to:
  /// **'Add a rule'**
  String get rules_add;

  /// Web en.json "rules.addTitle".
  ///
  /// In en, this message translates to:
  /// **'Add a rule'**
  String get rules_addTitle;

  /// Web en.json "rules.amountFrom".
  ///
  /// In en, this message translates to:
  /// **'Amount from'**
  String get rules_amountFrom;

  /// Web en.json "rules.amountTo".
  ///
  /// In en, this message translates to:
  /// **'Amount to'**
  String get rules_amountTo;

  /// Web en.json "rules.anyAccount".
  ///
  /// In en, this message translates to:
  /// **'Any account'**
  String get rules_anyAccount;

  /// Web en.json "rules.applied".
  ///
  /// In en, this message translates to:
  /// **'Past rows filed: {count}.'**
  String rules_applied(String count);

  /// Web en.json "rules.apply".
  ///
  /// In en, this message translates to:
  /// **'Apply to past rows'**
  String get rules_apply;

  /// Web en.json "rules.applyAndMore".
  ///
  /// In en, this message translates to:
  /// **'And {count} more.'**
  String rules_applyAndMore(String count);

  /// Web en.json "rules.applyConfirm".
  ///
  /// In en, this message translates to:
  /// **'File them'**
  String get rules_applyConfirm;

  /// Web en.json "rules.applyHeading".
  ///
  /// In en, this message translates to:
  /// **'Apply to past rows?'**
  String get rules_applyHeading;

  /// Web en.json "rules.applyHint".
  ///
  /// In en, this message translates to:
  /// **'Rows you already filed are never changed. You can undo this.'**
  String get rules_applyHint;

  /// Web en.json "rules.applyMessage".
  ///
  /// In en, this message translates to:
  /// **'Rows that still need a category and match this rule: {count}.'**
  String rules_applyMessage(String count);

  /// Web en.json "rules.applyMore".
  ///
  /// In en, this message translates to:
  /// **'Up to {limit} are filed at a time. Run it again for the rest.'**
  String rules_applyMore(String limit);

  /// Web en.json "rules.applyNone".
  ///
  /// In en, this message translates to:
  /// **'No past rows that still need a category match this rule.'**
  String get rules_applyNone;

  /// Web en.json "rules.atLeast".
  ///
  /// In en, this message translates to:
  /// **'Amounts of {amount} or more'**
  String rules_atLeast(String amount);

  /// Web en.json "rules.atMost".
  ///
  /// In en, this message translates to:
  /// **'Amounts up to {amount}'**
  String rules_atMost(String amount);

  /// Web en.json "rules.back".
  ///
  /// In en, this message translates to:
  /// **'Back'**
  String get rules_back;

  /// Web en.json "rules.bank.NONE".
  ///
  /// In en, this message translates to:
  /// **'Never paired with another account, or asked about again.'**
  String get rules_bank_NONE;

  /// Web en.json "rules.bank.OUTSIDE".
  ///
  /// In en, this message translates to:
  /// **'Paid from an account Nightjar doesn\'t track.'**
  String get rules_bank_OUTSIDE;

  /// Web en.json "rules.bank.askAgain".
  ///
  /// In en, this message translates to:
  /// **'Ask again'**
  String get rules_bank_askAgain;

  /// Web en.json "rules.bank.askAgainHeading".
  ///
  /// In en, this message translates to:
  /// **'Ask about this row again?'**
  String get rules_bank_askAgainHeading;

  /// Web en.json "rules.bank.askAgainMessage".
  ///
  /// In en, this message translates to:
  /// **'Nightjar tries to match it again, and asks in Needs you if it can\'t.'**
  String get rules_bank_askAgainMessage;

  /// Web en.json "rules.bank.asked".
  ///
  /// In en, this message translates to:
  /// **'It will be matched, and asked about, again.'**
  String get rules_bank_asked;

  /// Web en.json "rules.bank.more".
  ///
  /// In en, this message translates to:
  /// **'{count} older answers are not shown here.'**
  String rules_bank_more(String count);

  /// Web en.json "rules.bank.noPayee".
  ///
  /// In en, this message translates to:
  /// **'No payee'**
  String get rules_bank_noPayee;

  /// Web en.json "rules.bank.row".
  ///
  /// In en, this message translates to:
  /// **'{amount} · {date} · {account}'**
  String rules_bank_row(String amount, String date, String account);

  /// Web en.json "rules.bankRowsNote".
  ///
  /// In en, this message translates to:
  /// **'What you answered about a row from your bank. Ask again takes it back.'**
  String get rules_bankRowsNote;

  /// Web en.json "rules.between".
  ///
  /// In en, this message translates to:
  /// **'Amounts from {from} to {to}'**
  String rules_between(String from, String to);

  /// Web en.json "rules.bill.byCard".
  ///
  /// In en, this message translates to:
  /// **'A card payment marks this bill, not this name.'**
  String get rules_bill_byCard;

  /// Web en.json "rules.bill.editLede".
  ///
  /// In en, this message translates to:
  /// **'Rows that match it mark {bill} paid, when the amount fits.'**
  String rules_bill_editLede(String bill);

  /// Web en.json "rules.bill.editTitle".
  ///
  /// In en, this message translates to:
  /// **'How it shows on your statement'**
  String get rules_bill_editTitle;

  /// Web en.json "rules.bill.gone".
  ///
  /// In en, this message translates to:
  /// **'That name changed since this page loaded. Here it is as it stands now.'**
  String get rules_bill_gone;

  /// Web en.json "rules.bill.inactive".
  ///
  /// In en, this message translates to:
  /// **'The bill isn\'t active, so this marks nothing paid.'**
  String get rules_bill_inactive;

  /// Web en.json "rules.bill.pays".
  ///
  /// In en, this message translates to:
  /// **'Pays {bill}: {amount}'**
  String rules_bill_pays(String bill, String amount);

  /// Web en.json "rules.bill.paysDown".
  ///
  /// In en, this message translates to:
  /// **'Can log the payment on {debt} too, paying it down.'**
  String rules_bill_paysDown(String debt);

  /// Web en.json "rules.bill.paysRange".
  ///
  /// In en, this message translates to:
  /// **'Pays {bill}: {from} to {to}'**
  String rules_bill_paysRange(String bill, String from, String to);

  /// Web en.json "rules.bill.records".
  ///
  /// In en, this message translates to:
  /// **'Records the row as the bill\'s payment.'**
  String get rules_bill_records;

  /// Web en.json "rules.bill.remembered".
  ///
  /// In en, this message translates to:
  /// **'Remembered from a payment.'**
  String get rules_bill_remembered;

  /// Web en.json "rules.bill.rememberedEdit".
  ///
  /// In en, this message translates to:
  /// **'Saving a change makes it a plain name, no longer a remembered payment.'**
  String get rules_bill_rememberedEdit;

  /// Web en.json "rules.bill.removeHeading".
  ///
  /// In en, this message translates to:
  /// **'Delete this name?'**
  String get rules_bill_removeHeading;

  /// Web en.json "rules.bill.removeMessage".
  ///
  /// In en, this message translates to:
  /// **'Bills it already marked stay paid. New rows with this name won\'t mark {bill}.'**
  String rules_bill_removeMessage(String bill);

  /// Web en.json "rules.bill.removed".
  ///
  /// In en, this message translates to:
  /// **'Name deleted.'**
  String get rules_bill_removed;

  /// Web en.json "rules.bill.saved".
  ///
  /// In en, this message translates to:
  /// **'Name saved.'**
  String get rules_bill_saved;

  /// Web en.json "rules.billsNote".
  ///
  /// In en, this message translates to:
  /// **'A row that matches marks its bill paid, when the amount fits.'**
  String get rules_billsNote;

  /// Web en.json "rules.categoriesNote".
  ///
  /// In en, this message translates to:
  /// **'Rules file and rename new rows from your bank and imported files.'**
  String get rules_categoriesNote;

  /// Web en.json "rules.categoryArchived".
  ///
  /// In en, this message translates to:
  /// **'Its category is archived, so it files nothing until you restore it.'**
  String get rules_categoryArchived;

  /// Web en.json "rules.created".
  ///
  /// In en, this message translates to:
  /// **'Rule added. It\'s tried first.'**
  String get rules_created;

  /// Web en.json "rules.edit".
  ///
  /// In en, this message translates to:
  /// **'Edit'**
  String get rules_edit;

  /// Web en.json "rules.editTitle".
  ///
  /// In en, this message translates to:
  /// **'Edit rule'**
  String get rules_editTitle;

  /// Web en.json "rules.emptyAll".
  ///
  /// In en, this message translates to:
  /// **'Rules sort the rows your bank and your files bring in, on their own.'**
  String get rules_emptyAll;

  /// Web en.json "rules.emptyHeading".
  ///
  /// In en, this message translates to:
  /// **'No rules yet'**
  String get rules_emptyHeading;

  /// Web en.json "rules.emptyHow".
  ///
  /// In en, this message translates to:
  /// **'Add one here, use Create a rule on a transaction, or remember shops in a check-in.'**
  String get rules_emptyHow;

  /// Web en.json "rules.emptyReadOnly".
  ///
  /// In en, this message translates to:
  /// **'Ask an owner or member of your household to add one.'**
  String get rules_emptyReadOnly;

  /// Web en.json "rules.fileUnder".
  ///
  /// In en, this message translates to:
  /// **'File under'**
  String get rules_fileUnder;

  /// Web en.json "rules.filesUnder".
  ///
  /// In en, this message translates to:
  /// **'Files under {category}'**
  String rules_filesUnder(String category);

  /// Web en.json "rules.formLede".
  ///
  /// In en, this message translates to:
  /// **'Rules act on new rows from your bank and imported files. New rules are tried first.'**
  String get rules_formLede;

  /// Web en.json "rules.fromRow".
  ///
  /// In en, this message translates to:
  /// **'Create a rule'**
  String get rules_fromRow;

  /// Web en.json "rules.kind.CONTAINS".
  ///
  /// In en, this message translates to:
  /// **'Payee contains'**
  String get rules_kind_CONTAINS;

  /// Web en.json "rules.kind.EXACT".
  ///
  /// In en, this message translates to:
  /// **'Payee is exactly'**
  String get rules_kind_EXACT;

  /// Web en.json "rules.kind.STARTS_WITH".
  ///
  /// In en, this message translates to:
  /// **'Payee starts with'**
  String get rules_kind_STARTS_WITH;

  /// Web en.json "rules.lastRun".
  ///
  /// In en, this message translates to:
  /// **'Filed past rows on {date}: {count}'**
  String rules_lastRun(String date, String count);

  /// Web en.json "rules.lede".
  ///
  /// In en, this message translates to:
  /// **'What Nightjar Budget does on its own with rows from your bank and imported files.'**
  String get rules_lede;

  /// Web en.json "rules.manage".
  ///
  /// In en, this message translates to:
  /// **'Manage rules'**
  String get rules_manage;

  /// Web en.json "rules.matchLegend".
  ///
  /// In en, this message translates to:
  /// **'Which rows'**
  String get rules_matchLegend;

  /// Web en.json "rules.matchText".
  ///
  /// In en, this message translates to:
  /// **'Payee text'**
  String get rules_matchText;

  /// Web en.json "rules.matchTextHint".
  ///
  /// In en, this message translates to:
  /// **'Capital letters don\'t matter.'**
  String get rules_matchTextHint;

  /// Web en.json "rules.moreActions".
  ///
  /// In en, this message translates to:
  /// **'More actions'**
  String get rules_moreActions;

  /// Web en.json "rules.moreActionsFor".
  ///
  /// In en, this message translates to:
  /// **'More actions for {rule}'**
  String rules_moreActionsFor(String rule);

  /// Web en.json "rules.moveDown".
  ///
  /// In en, this message translates to:
  /// **'Move down'**
  String get rules_moveDown;

  /// Web en.json "rules.moveUp".
  ///
  /// In en, this message translates to:
  /// **'Move up'**
  String get rules_moveUp;

  /// Web en.json "rules.movedGroup".
  ///
  /// In en, this message translates to:
  /// **'Money moved to or from an investment'**
  String get rules_movedGroup;

  /// Web en.json "rules.movesTo".
  ///
  /// In en, this message translates to:
  /// **'Files it as money moved with {name}'**
  String rules_movesTo(String name);

  /// Web en.json "rules.noCategory".
  ///
  /// In en, this message translates to:
  /// **'Don\'t change the category'**
  String get rules_noCategory;

  /// Web en.json "rules.nothingToDo".
  ///
  /// In en, this message translates to:
  /// **'Choose a category, a new payee name, or both.'**
  String get rules_nothingToDo;

  /// Web en.json "rules.onlyIn".
  ///
  /// In en, this message translates to:
  /// **'Only in this account'**
  String get rules_onlyIn;

  /// Web en.json "rules.onlyInAccount".
  ///
  /// In en, this message translates to:
  /// **'Only in {account}'**
  String rules_onlyInAccount(String account);

  /// Web en.json "rules.orderNote".
  ///
  /// In en, this message translates to:
  /// **'Rules are tried from the top. The first one that matches a row is used.'**
  String get rules_orderNote;

  /// Web en.json "rules.rangeHint".
  ///
  /// In en, this message translates to:
  /// **'Optional. The size of the amount, so a charge and its refund both count.'**
  String get rules_rangeHint;

  /// Web en.json "rules.recent".
  ///
  /// In en, this message translates to:
  /// **'Matched {count} rows in {days} days. Latest: {payee}, {amount}, {date}'**
  String rules_recent(String count, String days, String payee, String amount, String date);

  /// Web en.json "rules.recentNone".
  ///
  /// In en, this message translates to:
  /// **'Nothing matched in the last {days} days.'**
  String rules_recentNone(String days);

  /// Web en.json "rules.recentOne".
  ///
  /// In en, this message translates to:
  /// **'Matched 1 row in {days} days: {payee}, {amount}, {date}'**
  String rules_recentOne(String days, String payee, String amount, String date);

  /// Web en.json "rules.remove".
  ///
  /// In en, this message translates to:
  /// **'Delete'**
  String get rules_remove;

  /// Web en.json "rules.removeHeading".
  ///
  /// In en, this message translates to:
  /// **'Delete this rule?'**
  String get rules_removeHeading;

  /// Web en.json "rules.removeMessage".
  ///
  /// In en, this message translates to:
  /// **'Rows it already filed keep their category. New rows won\'t be filed by it.'**
  String get rules_removeMessage;

  /// Web en.json "rules.removed".
  ///
  /// In en, this message translates to:
  /// **'Rule deleted.'**
  String get rules_removed;

  /// Web en.json "rules.renameHint".
  ///
  /// In en, this message translates to:
  /// **'Optional. For example, \"SQ *BLUE BOTTLE 0412\" becomes \"Blue Bottle\".'**
  String get rules_renameHint;

  /// Web en.json "rules.renameTo".
  ///
  /// In en, this message translates to:
  /// **'Rename the payee to'**
  String get rules_renameTo;

  /// Web en.json "rules.renamesTo".
  ///
  /// In en, this message translates to:
  /// **'Renames it to'**
  String get rules_renamesTo;

  /// Web en.json "rules.section.bankRows".
  ///
  /// In en, this message translates to:
  /// **'Bank rows'**
  String get rules_section_bankRows;

  /// Web en.json "rules.section.bills".
  ///
  /// In en, this message translates to:
  /// **'It pays a bill'**
  String get rules_section_bills;

  /// Web en.json "rules.section.categorise".
  ///
  /// In en, this message translates to:
  /// **'Give it a category'**
  String get rules_section_categorise;

  /// Web en.json "rules.title".
  ///
  /// In en, this message translates to:
  /// **'Rules'**
  String get rules_title;

  /// Web en.json "rules.undo".
  ///
  /// In en, this message translates to:
  /// **'Undo'**
  String get rules_undo;

  /// Web en.json "rules.undone".
  ///
  /// In en, this message translates to:
  /// **'Put back: {count}.'**
  String rules_undone(String count);

  /// Web en.json "rules.undoneSome".
  ///
  /// In en, this message translates to:
  /// **'Put back: {restored}. Left as you changed them since: {left}.'**
  String rules_undoneSome(String restored, String left);

  /// Web en.json "rules.updated".
  ///
  /// In en, this message translates to:
  /// **'Rule saved.'**
  String get rules_updated;

  /// Web en.json "settings.title".
  ///
  /// In en, this message translates to:
  /// **'Settings'**
  String get settings_title;

  /// Web en.json "setup.back".
  ///
  /// In en, this message translates to:
  /// **'Back'**
  String get setup_back;

  /// Web en.json "setup.baseCurrency".
  ///
  /// In en, this message translates to:
  /// **'Main currency'**
  String get setup_baseCurrency;

  /// Web en.json "setup.baseCurrencyHint".
  ///
  /// In en, this message translates to:
  /// **'Totals use this. Accounts can still be in other currencies.'**
  String get setup_baseCurrencyHint;

  /// Web en.json "setup.continue".
  ///
  /// In en, this message translates to:
  /// **'Continue'**
  String get setup_continue;

  /// Web en.json "setup.create".
  ///
  /// In en, this message translates to:
  /// **'Create my household'**
  String get setup_create;

  /// Web en.json "setup.creating".
  ///
  /// In en, this message translates to:
  /// **'Creating your household…'**
  String get setup_creating;

  /// Web en.json "setup.email".
  ///
  /// In en, this message translates to:
  /// **'Email address'**
  String get setup_email;

  /// Web en.json "setup.householdName".
  ///
  /// In en, this message translates to:
  /// **'Household name'**
  String get setup_householdName;

  /// Web en.json "setup.name".
  ///
  /// In en, this message translates to:
  /// **'Your name'**
  String get setup_name;

  /// Web en.json "setup.operatorNote".
  ///
  /// In en, this message translates to:
  /// **'As operator you can see everything your household records. Invitees are told first.'**
  String get setup_operatorNote;

  /// Web en.json "setup.password".
  ///
  /// In en, this message translates to:
  /// **'Password'**
  String get setup_password;

  /// Web en.json "setup.passwordHint".
  ///
  /// In en, this message translates to:
  /// **'At least {min} characters. A long phrase is stronger than a clever short one.'**
  String setup_passwordHint(String min);

  /// Web en.json "setup.step".
  ///
  /// In en, this message translates to:
  /// **'Step {step} of {total}'**
  String setup_step(String step, String total);

  /// Web en.json "setup.step1".
  ///
  /// In en, this message translates to:
  /// **'Let\'s get you set up'**
  String get setup_step1;

  /// Web en.json "setup.step2".
  ///
  /// In en, this message translates to:
  /// **'Name your household'**
  String get setup_step2;

  /// Web en.json "setup.step2Lede".
  ///
  /// In en, this message translates to:
  /// **'The people you budget with. You can invite them next.'**
  String get setup_step2Lede;

  /// Web en.json "setup.step3".
  ///
  /// In en, this message translates to:
  /// **'Ready when you are'**
  String get setup_step3;

  /// Web en.json "setup.youOwn".
  ///
  /// In en, this message translates to:
  /// **'You\'ll be its owner and this server\'s admin.'**
  String get setup_youOwn;

  /// Web en.json "shell.addSpending".
  ///
  /// In en, this message translates to:
  /// **'Add spending'**
  String get shell_addSpending;

  /// Web en.json "shell.checkInDue".
  ///
  /// In en, this message translates to:
  /// **'Due {day}'**
  String shell_checkInDue(String day);

  /// Web en.json "shell.close".
  ///
  /// In en, this message translates to:
  /// **'Close menu'**
  String get shell_close;

  /// Web en.json "shell.everyWeek".
  ///
  /// In en, this message translates to:
  /// **'Every week'**
  String get shell_everyWeek;

  /// Web en.json "shell.lookDark".
  ///
  /// In en, this message translates to:
  /// **'Dark look'**
  String get shell_lookDark;

  /// Web en.json "shell.lookLight".
  ///
  /// In en, this message translates to:
  /// **'Light look'**
  String get shell_lookLight;

  /// Web en.json "shell.memberMenu".
  ///
  /// In en, this message translates to:
  /// **'{name}, {household}'**
  String shell_memberMenu(String name, String household);

  /// Web en.json "shell.needsYouCount".
  ///
  /// In en, this message translates to:
  /// **'Needs you, {count}'**
  String shell_needsYouCount(String count);

  /// Web en.json "shell.places".
  ///
  /// In en, this message translates to:
  /// **'Places'**
  String get shell_places;

  /// Web en.json "shell.tabs".
  ///
  /// In en, this message translates to:
  /// **'{place} pages'**
  String shell_tabs(String place);

  /// Web en.json "signIn.footer".
  ///
  /// In en, this message translates to:
  /// **'Your data stays on this server.'**
  String get signIn_footer;

  /// Web en.json "signIn.welcome".
  ///
  /// In en, this message translates to:
  /// **'Welcome back'**
  String get signIn_welcome;

  /// Web en.json "signIn.where".
  ///
  /// In en, this message translates to:
  /// **'Sign in to Nightjar Budget on {host}'**
  String signIn_where(String host);

  /// Mobile only (l10n/mobile.en.json "signOut.incomplete").
  ///
  /// In en, this message translates to:
  /// **'This phone couldn\'t finish signing out. Try again, or remove Nightjar from the phone.'**
  String get signOut_incomplete;

  /// Web en.json "tab.accounts".
  ///
  /// In en, this message translates to:
  /// **'Accounts'**
  String get tab_accounts;

  /// Web en.json "tab.admin".
  ///
  /// In en, this message translates to:
  /// **'Admin'**
  String get tab_admin;

  /// Web en.json "tab.assets".
  ///
  /// In en, this message translates to:
  /// **'Things you own'**
  String get tab_assets;

  /// Web en.json "tab.banks".
  ///
  /// In en, this message translates to:
  /// **'Banks'**
  String get tab_banks;

  /// Web en.json "tab.bills".
  ///
  /// In en, this message translates to:
  /// **'Bills & income'**
  String get tab_bills;

  /// Web en.json "tab.debtPlan".
  ///
  /// In en, this message translates to:
  /// **'Debt plan'**
  String get tab_debtPlan;

  /// Web en.json "tab.goals".
  ///
  /// In en, this message translates to:
  /// **'Goals'**
  String get tab_goals;

  /// Web en.json "tab.household".
  ///
  /// In en, this message translates to:
  /// **'Household'**
  String get tab_household;

  /// Web en.json "tab.insights".
  ///
  /// In en, this message translates to:
  /// **'Insights'**
  String get tab_insights;

  /// Web en.json "tab.netWorth".
  ///
  /// In en, this message translates to:
  /// **'Net worth'**
  String get tab_netWorth;

  /// Web en.json "tab.planner".
  ///
  /// In en, this message translates to:
  /// **'What if…'**
  String get tab_planner;

  /// Web en.json "tab.preferences".
  ///
  /// In en, this message translates to:
  /// **'Preferences'**
  String get tab_preferences;

  /// Web en.json "tab.thisMonth".
  ///
  /// In en, this message translates to:
  /// **'This month'**
  String get tab_thisMonth;

  /// Web en.json "tags.count".
  ///
  /// In en, this message translates to:
  /// **'{count} transactions'**
  String tags_count(String count);

  /// Web en.json "tags.countOne".
  ///
  /// In en, this message translates to:
  /// **'1 transaction'**
  String get tags_countOne;

  /// Web en.json "tags.deleteAction".
  ///
  /// In en, this message translates to:
  /// **'Delete tag'**
  String get tags_deleteAction;

  /// Web en.json "tags.deleteFor".
  ///
  /// In en, this message translates to:
  /// **'Delete {name}'**
  String tags_deleteFor(String name);

  /// Web en.json "tags.deleteHeading".
  ///
  /// In en, this message translates to:
  /// **'Delete the tag {name}?'**
  String tags_deleteHeading(String name);

  /// Web en.json "tags.deleteMessage".
  ///
  /// In en, this message translates to:
  /// **'It comes off {count} transactions. No money moves.'**
  String tags_deleteMessage(String count);

  /// Web en.json "tags.deleteMessageOne".
  ///
  /// In en, this message translates to:
  /// **'It comes off 1 transaction. No money moves.'**
  String get tags_deleteMessageOne;

  /// Web en.json "tags.deleted".
  ///
  /// In en, this message translates to:
  /// **'Tag deleted. No money moved.'**
  String get tags_deleted;

  /// Web en.json "tags.empty".
  ///
  /// In en, this message translates to:
  /// **'No tags yet. Add one when you record a transaction.'**
  String get tags_empty;

  /// Web en.json "tags.heading".
  ///
  /// In en, this message translates to:
  /// **'Tags'**
  String get tags_heading;

  /// Web en.json "tags.lede".
  ///
  /// In en, this message translates to:
  /// **'Labels you add to transactions. Changing them moves no money.'**
  String get tags_lede;

  /// Web en.json "tags.merge".
  ///
  /// In en, this message translates to:
  /// **'Merge into…'**
  String get tags_merge;

  /// Web en.json "tags.mergeAction".
  ///
  /// In en, this message translates to:
  /// **'Merge'**
  String get tags_mergeAction;

  /// Web en.json "tags.mergeFor".
  ///
  /// In en, this message translates to:
  /// **'Merge {name} into another tag'**
  String tags_mergeFor(String name);

  /// Web en.json "tags.mergeHint".
  ///
  /// In en, this message translates to:
  /// **'Its transactions move to that tag, and {name} goes.'**
  String tags_mergeHint(String name);

  /// Web en.json "tags.mergeInstead".
  ///
  /// In en, this message translates to:
  /// **'Merge into {name} instead'**
  String tags_mergeInstead(String name);

  /// Web en.json "tags.mergeInto".
  ///
  /// In en, this message translates to:
  /// **'Into'**
  String get tags_mergeInto;

  /// Web en.json "tags.mergeTitle".
  ///
  /// In en, this message translates to:
  /// **'Merge {name} into…'**
  String tags_mergeTitle(String name);

  /// Web en.json "tags.merged".
  ///
  /// In en, this message translates to:
  /// **'Tags merged.'**
  String get tags_merged;

  /// Web en.json "tags.name".
  ///
  /// In en, this message translates to:
  /// **'Name'**
  String get tags_name;

  /// Web en.json "tags.noOther".
  ///
  /// In en, this message translates to:
  /// **'There\'s no other tag to merge into.'**
  String get tags_noOther;

  /// Mobile only (l10n/mobile.en.json "tags.phone.mergeConfirm").
  ///
  /// In en, this message translates to:
  /// **'Merge {from} into {into}?'**
  String tags_phone_mergeConfirm(String from, String into);

  /// Web en.json "tags.rename".
  ///
  /// In en, this message translates to:
  /// **'Rename'**
  String get tags_rename;

  /// Web en.json "tags.renameFor".
  ///
  /// In en, this message translates to:
  /// **'Rename {name}'**
  String tags_renameFor(String name);

  /// Web en.json "tags.renameTitle".
  ///
  /// In en, this message translates to:
  /// **'Rename {name}'**
  String tags_renameTitle(String name);

  /// Web en.json "tags.renamed".
  ///
  /// In en, this message translates to:
  /// **'Tag renamed.'**
  String get tags_renamed;

  /// Web en.json "terms.bill.changesFrom".
  ///
  /// In en, this message translates to:
  /// **'Changes from {date}'**
  String terms_bill_changesFrom(String date);

  /// Web en.json "terms.bill.fixed".
  ///
  /// In en, this message translates to:
  /// **'no longer varies'**
  String get terms_bill_fixed;

  /// Web en.json "terms.bill.fromInvalid".
  ///
  /// In en, this message translates to:
  /// **'Choose a date from 1900 on.'**
  String get terms_bill_fromInvalid;

  /// Web en.json "terms.bill.fromWhen".
  ///
  /// In en, this message translates to:
  /// **'From when?'**
  String get terms_bill_fromWhen;

  /// Web en.json "terms.bill.fromWhenHint".
  ///
  /// In en, this message translates to:
  /// **'Due dates before this keep the amount they had. An earlier date is fine.'**
  String get terms_bill_fromWhenHint;

  /// Web en.json "terms.bill.heading".
  ///
  /// In en, this message translates to:
  /// **'Amount history'**
  String get terms_bill_heading;

  /// Web en.json "terms.bill.lede".
  ///
  /// In en, this message translates to:
  /// **'Each change applies from its date. Due dates before it keep the amount they had.'**
  String get terms_bill_lede;

  /// Web en.json "terms.bill.open".
  ///
  /// In en, this message translates to:
  /// **'Amount history'**
  String get terms_bill_open;

  /// Web en.json "terms.bill.removeBody".
  ///
  /// In en, this message translates to:
  /// **'The amount reverts to the row before it. Recorded payments are untouched.'**
  String get terms_bill_removeBody;

  /// Web en.json "terms.bill.removeTitle".
  ///
  /// In en, this message translates to:
  /// **'Remove this change?'**
  String get terms_bill_removeTitle;

  /// Web en.json "terms.bill.toleranceChange".
  ///
  /// In en, this message translates to:
  /// **'varies by {from} → {to}'**
  String terms_bill_toleranceChange(String from, String to);

  /// Web en.json "terms.bill.varies".
  ///
  /// In en, this message translates to:
  /// **'varies by {tolerance}'**
  String terms_bill_varies(String tolerance);

  /// Web en.json "terms.change".
  ///
  /// In en, this message translates to:
  /// **'{from} → {to}'**
  String terms_change(String from, String to);

  /// Web en.json "terms.debt.changesFrom".
  ///
  /// In en, this message translates to:
  /// **'Changes from {month}'**
  String terms_debt_changesFrom(String month);

  /// Web en.json "terms.debt.fromInvalid".
  ///
  /// In en, this message translates to:
  /// **'Choose a month from 1900 on.'**
  String get terms_debt_fromInvalid;

  /// Web en.json "terms.debt.fromWhich".
  ///
  /// In en, this message translates to:
  /// **'From which month?'**
  String get terms_debt_fromWhich;

  /// Web en.json "terms.debt.fromWhichHint".
  ///
  /// In en, this message translates to:
  /// **'Months before this keep the terms they had. An earlier month is fine.'**
  String get terms_debt_fromWhichHint;

  /// Web en.json "terms.debt.heading".
  ///
  /// In en, this message translates to:
  /// **'Changes over time'**
  String get terms_debt_heading;

  /// Web en.json "terms.debt.lede".
  ///
  /// In en, this message translates to:
  /// **'Each change applies from its month. Earlier months keep the terms they had.'**
  String get terms_debt_lede;

  /// Web en.json "terms.debt.paidOff".
  ///
  /// In en, this message translates to:
  /// **'This debt is paid off, so its history is kept as it is.'**
  String get terms_debt_paidOff;

  /// Web en.json "terms.debt.removeBody".
  ///
  /// In en, this message translates to:
  /// **'The terms revert to the row before it. Logged payments are untouched.'**
  String get terms_debt_removeBody;

  /// Web en.json "terms.debt.removeTitle".
  ///
  /// In en, this message translates to:
  /// **'Remove this change?'**
  String get terms_debt_removeTitle;

  /// Web en.json "terms.field.apr".
  ///
  /// In en, this message translates to:
  /// **'rate'**
  String get terms_field_apr;

  /// Web en.json "terms.field.escrow".
  ///
  /// In en, this message translates to:
  /// **'escrow'**
  String get terms_field_escrow;

  /// Web en.json "terms.field.extra".
  ///
  /// In en, this message translates to:
  /// **'extra a month'**
  String get terms_field_extra;

  /// Web en.json "terms.field.fees".
  ///
  /// In en, this message translates to:
  /// **'fees'**
  String get terms_field_fees;

  /// Web en.json "terms.field.insurance".
  ///
  /// In en, this message translates to:
  /// **'insurance'**
  String get terms_field_insurance;

  /// Web en.json "terms.field.minimum".
  ///
  /// In en, this message translates to:
  /// **'minimum'**
  String get terms_field_minimum;

  /// Web en.json "terms.field.monthsLeft".
  ///
  /// In en, this message translates to:
  /// **'months left'**
  String get terms_field_monthsLeft;

  /// Web en.json "terms.field.originalTerm".
  ///
  /// In en, this message translates to:
  /// **'original term'**
  String get terms_field_originalTerm;

  /// Web en.json "terms.field.payment".
  ///
  /// In en, this message translates to:
  /// **'payment'**
  String get terms_field_payment;

  /// Web en.json "terms.field.payoffMonth".
  ///
  /// In en, this message translates to:
  /// **'payoff month'**
  String get terms_field_payoffMonth;

  /// Web en.json "terms.fromDate".
  ///
  /// In en, this message translates to:
  /// **'From {date}'**
  String terms_fromDate(String date);

  /// Web en.json "terms.fromStart".
  ///
  /// In en, this message translates to:
  /// **'From the start'**
  String get terms_fromStart;

  /// Mobile only (l10n/mobile.en.json "terms.historyOpen").
  ///
  /// In en, this message translates to:
  /// **'Amount history for {name}'**
  String terms_historyOpen(String name);

  /// Web en.json "terms.none".
  ///
  /// In en, this message translates to:
  /// **'none'**
  String get terms_none;

  /// Web en.json "terms.none.yet".
  ///
  /// In en, this message translates to:
  /// **'Nothing has changed yet.'**
  String get terms_none_yet;

  /// Web en.json "terms.remove".
  ///
  /// In en, this message translates to:
  /// **'Remove'**
  String get terms_remove;

  /// Web en.json "terms.removeLabel".
  ///
  /// In en, this message translates to:
  /// **'Remove the change — {from}'**
  String terms_removeLabel(String from);

  /// Web en.json "terms.removed".
  ///
  /// In en, this message translates to:
  /// **'Change removed.'**
  String get terms_removed;

  /// Web en.json "terms.solved".
  ///
  /// In en, this message translates to:
  /// **'worked out'**
  String get terms_solved;

  /// Web en.json "terms.unavailable".
  ///
  /// In en, this message translates to:
  /// **'This server does not keep a history of changes.'**
  String get terms_unavailable;

  /// Web en.json "terms.value.months".
  ///
  /// In en, this message translates to:
  /// **'{count} months'**
  String terms_value_months(String count);

  /// Web en.json "terms.value.rate".
  ///
  /// In en, this message translates to:
  /// **'{rate}%'**
  String terms_value_rate(String rate);

  /// Mobile only (l10n/mobile.en.json "terms.year").
  ///
  /// In en, this message translates to:
  /// **'Year'**
  String get terms_year;

  /// Web en.json "theme.toDark".
  ///
  /// In en, this message translates to:
  /// **'Switch to dark theme'**
  String get theme_toDark;

  /// Web en.json "theme.toLight".
  ///
  /// In en, this message translates to:
  /// **'Switch to light theme'**
  String get theme_toLight;

  /// Web en.json "title.accounts".
  ///
  /// In en, this message translates to:
  /// **'Accounts'**
  String get title_accounts;

  /// Web en.json "title.admin".
  ///
  /// In en, this message translates to:
  /// **'Admin'**
  String get title_admin;

  /// Web en.json "title.assets".
  ///
  /// In en, this message translates to:
  /// **'Assets'**
  String get title_assets;

  /// Web en.json "title.bills".
  ///
  /// In en, this message translates to:
  /// **'Bills & income'**
  String get title_bills;

  /// Web en.json "title.calendar".
  ///
  /// In en, this message translates to:
  /// **'Calendar feed'**
  String get title_calendar;

  /// Web en.json "title.card".
  ///
  /// In en, this message translates to:
  /// **'Card'**
  String get title_card;

  /// Web en.json "title.categories".
  ///
  /// In en, this message translates to:
  /// **'Categories'**
  String get title_categories;

  /// Web en.json "title.checkIn".
  ///
  /// In en, this message translates to:
  /// **'Weekly check-in'**
  String get title_checkIn;

  /// Web en.json "title.debtDetail".
  ///
  /// In en, this message translates to:
  /// **'Debt'**
  String get title_debtDetail;

  /// Web en.json "title.debtPlan".
  ///
  /// In en, this message translates to:
  /// **'Debt plan'**
  String get title_debtPlan;

  /// Web en.json "title.devices".
  ///
  /// In en, this message translates to:
  /// **'Devices'**
  String get title_devices;

  /// Web en.json "title.envelopes".
  ///
  /// In en, this message translates to:
  /// **'Budget'**
  String get title_envelopes;

  /// Web en.json "title.goalDetail".
  ///
  /// In en, this message translates to:
  /// **'Goal'**
  String get title_goalDetail;

  /// Web en.json "title.goals".
  ///
  /// In en, this message translates to:
  /// **'Goals'**
  String get title_goals;

  /// Web en.json "title.home".
  ///
  /// In en, this message translates to:
  /// **'Home'**
  String get title_home;

  /// Web en.json "title.household".
  ///
  /// In en, this message translates to:
  /// **'Household'**
  String get title_household;

  /// Web en.json "title.import".
  ///
  /// In en, this message translates to:
  /// **'Import a statement'**
  String get title_import;

  /// Web en.json "title.insights".
  ///
  /// In en, this message translates to:
  /// **'Insights'**
  String get title_insights;

  /// Web en.json "title.join".
  ///
  /// In en, this message translates to:
  /// **'Join a household'**
  String get title_join;

  /// Web en.json "title.login".
  ///
  /// In en, this message translates to:
  /// **'Sign in'**
  String get title_login;

  /// Web en.json "title.logs".
  ///
  /// In en, this message translates to:
  /// **'Logs'**
  String get title_logs;

  /// Web en.json "title.netWorth".
  ///
  /// In en, this message translates to:
  /// **'Net worth'**
  String get title_netWorth;

  /// Web en.json "title.notifications".
  ///
  /// In en, this message translates to:
  /// **'Notifications'**
  String get title_notifications;

  /// Web en.json "title.planner".
  ///
  /// In en, this message translates to:
  /// **'What if…'**
  String get title_planner;

  /// Web en.json "title.preferences".
  ///
  /// In en, this message translates to:
  /// **'Preferences'**
  String get title_preferences;

  /// Web en.json "title.rules".
  ///
  /// In en, this message translates to:
  /// **'Rules'**
  String get title_rules;

  /// Web en.json "title.scenario".
  ///
  /// In en, this message translates to:
  /// **'Scenario'**
  String get title_scenario;

  /// Web en.json "title.setup".
  ///
  /// In en, this message translates to:
  /// **'Set up'**
  String get title_setup;

  /// Web en.json "title.systemHealth".
  ///
  /// In en, this message translates to:
  /// **'System health'**
  String get title_systemHealth;

  /// Web en.json "title.transactions".
  ///
  /// In en, this message translates to:
  /// **'Transactions'**
  String get title_transactions;

  /// Web en.json "title.whatsNew".
  ///
  /// In en, this message translates to:
  /// **'What\'s new'**
  String get title_whatsNew;

  /// Web en.json "transactions.account".
  ///
  /// In en, this message translates to:
  /// **'Account'**
  String get transactions_account;

  /// Web en.json "transactions.accountFixedHint".
  ///
  /// In en, this message translates to:
  /// **'A transaction stays in its account. To move it, delete and re-record it.'**
  String get transactions_accountFixedHint;

  /// Mobile only (l10n/mobile.en.json "transactions.actionsFor").
  ///
  /// In en, this message translates to:
  /// **'Actions for {name}'**
  String transactions_actionsFor(String name);

  /// Mobile only (l10n/mobile.en.json "transactions.actionsHint").
  ///
  /// In en, this message translates to:
  /// **'Double tap for actions'**
  String get transactions_actionsHint;

  /// Mobile only (l10n/mobile.en.json "transactions.actionsTapHint").
  ///
  /// In en, this message translates to:
  /// **'open actions'**
  String get transactions_actionsTapHint;

  /// Web en.json "transactions.add.change".
  ///
  /// In en, this message translates to:
  /// **'Change'**
  String get transactions_add_change;

  /// Web en.json "transactions.add.envelopeLeft".
  ///
  /// In en, this message translates to:
  /// **'{name} · {amount} left'**
  String transactions_add_envelopeLeft(String name, String amount);

  /// Web en.json "transactions.add.from".
  ///
  /// In en, this message translates to:
  /// **'From?'**
  String get transactions_add_from;

  /// Web en.json "transactions.add.howMuch".
  ///
  /// In en, this message translates to:
  /// **'How much?'**
  String get transactions_add_howMuch;

  /// Web en.json "transactions.add.into".
  ///
  /// In en, this message translates to:
  /// **'Into'**
  String get transactions_add_into;

  /// Web en.json "transactions.add.lastUsed".
  ///
  /// In en, this message translates to:
  /// **'Last one you used'**
  String get transactions_add_lastUsed;

  /// Web en.json "transactions.add.more".
  ///
  /// In en, this message translates to:
  /// **'Category, note, tags or split'**
  String get transactions_add_more;

  /// Web en.json "transactions.add.none".
  ///
  /// In en, this message translates to:
  /// **'None'**
  String get transactions_add_none;

  /// Web en.json "transactions.add.paidWith".
  ///
  /// In en, this message translates to:
  /// **'Paid with'**
  String get transactions_add_paidWith;

  /// Web en.json "transactions.add.suggestedBill".
  ///
  /// In en, this message translates to:
  /// **'Pays the {name} bill · Suggested'**
  String transactions_add_suggestedBill(String name);

  /// Web en.json "transactions.add.suggestedIncome".
  ///
  /// In en, this message translates to:
  /// **'{name} paycheck · Suggested'**
  String transactions_add_suggestedIncome(String name);

  /// Web en.json "transactions.add.when".
  ///
  /// In en, this message translates to:
  /// **'When'**
  String get transactions_add_when;

  /// Web en.json "transactions.add.where".
  ///
  /// In en, this message translates to:
  /// **'Where?'**
  String get transactions_add_where;

  /// Web en.json "transactions.add.whichEnvelope".
  ///
  /// In en, this message translates to:
  /// **'Which envelope?'**
  String get transactions_add_whichEnvelope;

  /// Web en.json "transactions.addSpending".
  ///
  /// In en, this message translates to:
  /// **'Add spending'**
  String get transactions_addSpending;

  /// Web en.json "transactions.allAccounts".
  ///
  /// In en, this message translates to:
  /// **'All accounts'**
  String get transactions_allAccounts;

  /// Web en.json "transactions.allCategories".
  ///
  /// In en, this message translates to:
  /// **'All categories'**
  String get transactions_allCategories;

  /// Web en.json "transactions.allTags".
  ///
  /// In en, this message translates to:
  /// **'All tags'**
  String get transactions_allTags;

  /// Web en.json "transactions.amount".
  ///
  /// In en, this message translates to:
  /// **'Amount'**
  String get transactions_amount;

  /// Web en.json "transactions.amountHint".
  ///
  /// In en, this message translates to:
  /// **'In {currency}, the currency of the account you chose.'**
  String transactions_amountHint(String currency);

  /// Web en.json "transactions.amountLockedByDebt".
  ///
  /// In en, this message translates to:
  /// **'A payment on {debt} counts this. Change the amount on {debt}.'**
  String transactions_amountLockedByDebt(String debt);

  /// Web en.json "transactions.balanceCorrection".
  ///
  /// In en, this message translates to:
  /// **'Balance correction'**
  String get transactions_balanceCorrection;

  /// Web en.json "transactions.balanceCorrectionHint".
  ///
  /// In en, this message translates to:
  /// **'Made the balance match the bank. Not income or spending.'**
  String get transactions_balanceCorrectionHint;

  /// Mobile only (l10n/mobile.en.json "transactions.balanceOf").
  ///
  /// In en, this message translates to:
  /// **'{account} balance'**
  String transactions_balanceOf(String account);

  /// Web en.json "transactions.betweenAccounts".
  ///
  /// In en, this message translates to:
  /// **'Between your accounts'**
  String get transactions_betweenAccounts;

  /// Web en.json "transactions.category".
  ///
  /// In en, this message translates to:
  /// **'Category'**
  String get transactions_category;

  /// Web en.json "transactions.categoryPath".
  ///
  /// In en, this message translates to:
  /// **'{parent} → {name}'**
  String transactions_categoryPath(String parent, String name);

  /// Mobile only (l10n/mobile.en.json "transactions.categoryTrail").
  ///
  /// In en, this message translates to:
  /// **'{parent} › {name}'**
  String transactions_categoryTrail(String parent, String name);

  /// Web en.json "transactions.chip.alreadyTyped".
  ///
  /// In en, this message translates to:
  /// **'Already typed this?'**
  String get transactions_chip_alreadyTyped;

  /// Web en.json "transactions.chip.envelope".
  ///
  /// In en, this message translates to:
  /// **'{name} envelope'**
  String transactions_chip_envelope(String name);

  /// Web en.json "transactions.chip.isItBill".
  ///
  /// In en, this message translates to:
  /// **'Is it the {name} bill?'**
  String transactions_chip_isItBill(String name);

  /// Web en.json "transactions.chip.paidBill".
  ///
  /// In en, this message translates to:
  /// **'Paid {name} bill'**
  String transactions_chip_paidBill(String name);

  /// Web en.json "transactions.chip.paidDebt".
  ///
  /// In en, this message translates to:
  /// **'Paid {name}'**
  String transactions_chip_paidDebt(String name);

  /// Web en.json "transactions.chip.received".
  ///
  /// In en, this message translates to:
  /// **'{name} received'**
  String transactions_chip_received(String name);

  /// Web en.json "transactions.chip.savedFor".
  ///
  /// In en, this message translates to:
  /// **'Saved for {name}'**
  String transactions_chip_savedFor(String name);

  /// Web en.json "transactions.chip.setAside".
  ///
  /// In en, this message translates to:
  /// **'Set aside for {name}'**
  String transactions_chip_setAside(String name);

  /// Web en.json "transactions.chip.split".
  ///
  /// In en, this message translates to:
  /// **'Split: {names}'**
  String transactions_chip_split(String names);

  /// Web en.json "transactions.chip.splitMore".
  ///
  /// In en, this message translates to:
  /// **'Split: {names} +{count}'**
  String transactions_chip_splitMore(String names, String count);

  /// Web en.json "transactions.chip.whichAccount".
  ///
  /// In en, this message translates to:
  /// **'Which account paid this?'**
  String get transactions_chip_whichAccount;

  /// Web en.json "transactions.chip.whichBill".
  ///
  /// In en, this message translates to:
  /// **'Which bill is it?'**
  String get transactions_chip_whichBill;

  /// Mobile only (l10n/mobile.en.json "transactions.chooseCategory").
  ///
  /// In en, this message translates to:
  /// **'Choose a category'**
  String get transactions_chooseCategory;

  /// Web en.json "transactions.chooseEnvelope".
  ///
  /// In en, this message translates to:
  /// **'Choose an envelope'**
  String get transactions_chooseEnvelope;

  /// Web en.json "transactions.clearFilters".
  ///
  /// In en, this message translates to:
  /// **'Clear filters'**
  String get transactions_clearFilters;

  /// Web en.json "transactions.created".
  ///
  /// In en, this message translates to:
  /// **'Transaction recorded.'**
  String get transactions_created;

  /// Web en.json "transactions.createdLinked".
  ///
  /// In en, this message translates to:
  /// **'Transaction recorded and linked.'**
  String get transactions_createdLinked;

  /// Web en.json "transactions.createdLinkedAlreadyLogged".
  ///
  /// In en, this message translates to:
  /// **'Transaction recorded and linked. The loan already has this payment.'**
  String get transactions_createdLinkedAlreadyLogged;

  /// Web en.json "transactions.createdLinkedAsked".
  ///
  /// In en, this message translates to:
  /// **'Transaction recorded and linked. We\'ll ask you in Needs you about the loan.'**
  String get transactions_createdLinkedAsked;

  /// Web en.json "transactions.date".
  ///
  /// In en, this message translates to:
  /// **'Date'**
  String get transactions_date;

  /// Web en.json "transactions.dayHeading".
  ///
  /// In en, this message translates to:
  /// **'{word} · {date}'**
  String transactions_dayHeading(String word, String date);

  /// Web en.json "transactions.dayTotal".
  ///
  /// In en, this message translates to:
  /// **'Total for the day'**
  String get transactions_dayTotal;

  /// Web en.json "transactions.deleteAlsoMove".
  ///
  /// In en, this message translates to:
  /// **'This also removes the {amount} move from {account}.'**
  String transactions_deleteAlsoMove(String amount, String account);

  /// Web en.json "transactions.deleteHeading".
  ///
  /// In en, this message translates to:
  /// **'Delete this transaction?'**
  String get transactions_deleteHeading;

  /// Web en.json "transactions.deleteMessage".
  ///
  /// In en, this message translates to:
  /// **'Your account balance goes back to what it was. This can\'t be undone.'**
  String get transactions_deleteMessage;

  /// Web en.json "transactions.deleteUnlinksMove".
  ///
  /// In en, this message translates to:
  /// **'This unlinks the bank\'s transfer from {account}.'**
  String transactions_deleteUnlinksMove(String account);

  /// Web en.json "transactions.deleted".
  ///
  /// In en, this message translates to:
  /// **'Transaction deleted.'**
  String get transactions_deleted;

  /// Web en.json "transactions.direction".
  ///
  /// In en, this message translates to:
  /// **'Which way did the money go?'**
  String get transactions_direction;

  /// Web en.json "transactions.directionIn".
  ///
  /// In en, this message translates to:
  /// **'Money in'**
  String get transactions_directionIn;

  /// Web en.json "transactions.directionOut".
  ///
  /// In en, this message translates to:
  /// **'Money out'**
  String get transactions_directionOut;

  /// Web en.json "transactions.duplicateLede".
  ///
  /// In en, this message translates to:
  /// **'These look like the same payment.'**
  String get transactions_duplicateLede;

  /// Web en.json "transactions.duplicateRow".
  ///
  /// In en, this message translates to:
  /// **'{date}, {payee}, {amount}'**
  String transactions_duplicateRow(String date, String payee, String amount);

  /// Web en.json "transactions.duplicateSaveAnyway".
  ///
  /// In en, this message translates to:
  /// **'Save anyway'**
  String get transactions_duplicateSaveAnyway;

  /// Web en.json "transactions.duplicateTitle".
  ///
  /// In en, this message translates to:
  /// **'Already recorded?'**
  String get transactions_duplicateTitle;

  /// Web en.json "transactions.edit.changeAnyway".
  ///
  /// In en, this message translates to:
  /// **'Change it anyway'**
  String get transactions_edit_changeAnyway;

  /// Web en.json "transactions.edit.locked".
  ///
  /// In en, this message translates to:
  /// **'{label}: {value}'**
  String transactions_edit_locked(String label, String value);

  /// Web en.json "transactions.edit.syncedNote".
  ///
  /// In en, this message translates to:
  /// **'The amount, date and account come from your bank.'**
  String get transactions_edit_syncedNote;

  /// Web en.json "transactions.editTitle".
  ///
  /// In en, this message translates to:
  /// **'Edit transaction'**
  String get transactions_editTitle;

  /// Web en.json "transactions.emptyBody".
  ///
  /// In en, this message translates to:
  /// **'Nothing recorded yet. Add what you\'ve spent to make balances meaningful.'**
  String get transactions_emptyBody;

  /// Web en.json "transactions.emptyLede".
  ///
  /// In en, this message translates to:
  /// **'Add what you spend as it happens, or let your bank fill it in.'**
  String get transactions_emptyLede;

  /// Web en.json "transactions.emptyReadOnly".
  ///
  /// In en, this message translates to:
  /// **'Ask an owner or member of your household to record some.'**
  String get transactions_emptyReadOnly;

  /// Web en.json "transactions.emptyTitle".
  ///
  /// In en, this message translates to:
  /// **'Nothing here yet'**
  String get transactions_emptyTitle;

  /// Web en.json "transactions.endSince".
  ///
  /// In en, this message translates to:
  /// **'That\'s everything since {date}.'**
  String transactions_endSince(String date);

  /// Web en.json "transactions.envelope".
  ///
  /// In en, this message translates to:
  /// **'Envelope'**
  String get transactions_envelope;

  /// Web en.json "transactions.envelopeHint".
  ///
  /// In en, this message translates to:
  /// **'Counts this spending against one of that month\'s envelopes.'**
  String get transactions_envelopeHint;

  /// Web en.json "transactions.filter.anyTime".
  ///
  /// In en, this message translates to:
  /// **'Any time'**
  String get transactions_filter_anyTime;

  /// Web en.json "transactions.filter.byHand".
  ///
  /// In en, this message translates to:
  /// **'Typed by hand'**
  String get transactions_filter_byHand;

  /// Web en.json "transactions.filter.fromBank".
  ///
  /// In en, this message translates to:
  /// **'From your bank'**
  String get transactions_filter_fromBank;

  /// Web en.json "transactions.filter.month".
  ///
  /// In en, this message translates to:
  /// **'Month'**
  String get transactions_filter_month;

  /// Web en.json "transactions.filter.more".
  ///
  /// In en, this message translates to:
  /// **'More'**
  String get transactions_filter_more;

  /// Web en.json "transactions.filter.needsCategory".
  ///
  /// In en, this message translates to:
  /// **'Needs a category · {count}'**
  String transactions_filter_needsCategory(String count);

  /// Web en.json "transactions.filter.onePayee".
  ///
  /// In en, this message translates to:
  /// **'One payee'**
  String get transactions_filter_onePayee;

  /// Mobile only (l10n/mobile.en.json "transactions.filterButton").
  ///
  /// In en, this message translates to:
  /// **'Filter'**
  String get transactions_filterButton;

  /// Web en.json "transactions.filtersLabel".
  ///
  /// In en, this message translates to:
  /// **'Narrow the list'**
  String get transactions_filtersLabel;

  /// Web en.json "transactions.from".
  ///
  /// In en, this message translates to:
  /// **'From'**
  String get transactions_from;

  /// Web en.json "transactions.goToAccounts".
  ///
  /// In en, this message translates to:
  /// **'Go to accounts'**
  String get transactions_goToAccounts;

  /// Web en.json "transactions.importFile".
  ///
  /// In en, this message translates to:
  /// **'Import a file'**
  String get transactions_importFile;

  /// Web en.json "transactions.lede".
  ///
  /// In en, this message translates to:
  /// **'Everything that moved in your accounts, newest first.'**
  String get transactions_lede;

  /// Web en.json "transactions.linkBank".
  ///
  /// In en, this message translates to:
  /// **'Link a bank'**
  String get transactions_linkBank;

  /// Web en.json "transactions.loadFailed".
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t load your transactions.'**
  String get transactions_loadFailed;

  /// Web en.json "transactions.markCleared".
  ///
  /// In en, this message translates to:
  /// **'Mark cleared'**
  String get transactions_markCleared;

  /// Web en.json "transactions.markClearedDone".
  ///
  /// In en, this message translates to:
  /// **'Marked as cleared.'**
  String get transactions_markClearedDone;

  /// Web en.json "transactions.markClearedFor".
  ///
  /// In en, this message translates to:
  /// **'Mark {payee} cleared'**
  String transactions_markClearedFor(String payee);

  /// Web en.json "transactions.matchedByOwl".
  ///
  /// In en, this message translates to:
  /// **'Matched by Nightjar Budget'**
  String get transactions_matchedByOwl;

  /// Web en.json "transactions.minus".
  ///
  /// In en, this message translates to:
  /// **'minus {amount}'**
  String transactions_minus(String amount);

  /// Web en.json "transactions.moreActions".
  ///
  /// In en, this message translates to:
  /// **'More actions'**
  String get transactions_moreActions;

  /// Web en.json "transactions.moved".
  ///
  /// In en, this message translates to:
  /// **'moved'**
  String get transactions_moved;

  /// Web en.json "transactions.movedFrom".
  ///
  /// In en, this message translates to:
  /// **'Moved from {name}'**
  String transactions_movedFrom(String name);

  /// Web en.json "transactions.movedTo".
  ///
  /// In en, this message translates to:
  /// **'Moved to {name}'**
  String transactions_movedTo(String name);

  /// Web en.json "transactions.needsCategory".
  ///
  /// In en, this message translates to:
  /// **'Needs a category'**
  String get transactions_needsCategory;

  /// Web en.json "transactions.needsCategoryFilter".
  ///
  /// In en, this message translates to:
  /// **'Needs a category'**
  String get transactions_needsCategoryFilter;

  /// Web en.json "transactions.newFromBank.chip".
  ///
  /// In en, this message translates to:
  /// **'New'**
  String get transactions_newFromBank_chip;

  /// Web en.json "transactions.newFromBank.filter".
  ///
  /// In en, this message translates to:
  /// **'New from your bank'**
  String get transactions_newFromBank_filter;

  /// Web en.json "transactions.newFromBank.said".
  ///
  /// In en, this message translates to:
  /// **'New from your bank'**
  String get transactions_newFromBank_said;

  /// Web en.json "transactions.noAccountsBody".
  ///
  /// In en, this message translates to:
  /// **'A transaction has to go somewhere, so add an account first.'**
  String get transactions_noAccountsBody;

  /// Web en.json "transactions.noEnvelope".
  ///
  /// In en, this message translates to:
  /// **'No envelope'**
  String get transactions_noEnvelope;

  /// Web en.json "transactions.noPayee".
  ///
  /// In en, this message translates to:
  /// **'No payee'**
  String get transactions_noPayee;

  /// Web en.json "transactions.note".
  ///
  /// In en, this message translates to:
  /// **'Note'**
  String get transactions_note;

  /// Mobile only (l10n/mobile.en.json "transactions.noteHint").
  ///
  /// In en, this message translates to:
  /// **'Optional.'**
  String get transactions_noteHint;

  /// Web en.json "transactions.nothingMatches".
  ///
  /// In en, this message translates to:
  /// **'Nothing matches these filters.'**
  String get transactions_nothingMatches;

  /// Web en.json "transactions.owl.body".
  ///
  /// In en, this message translates to:
  /// **'Pick one. Nightjar Budget can remember the shop for next time.'**
  String get transactions_owl_body;

  /// Web en.json "transactions.owl.show".
  ///
  /// In en, this message translates to:
  /// **'Show them'**
  String get transactions_owl_show;

  /// Web en.json "transactions.owl.title".
  ///
  /// In en, this message translates to:
  /// **'{count} transactions need a category'**
  String transactions_owl_title(String count);

  /// Web en.json "transactions.owl.titleOne".
  ///
  /// In en, this message translates to:
  /// **'1 transaction needs a category'**
  String get transactions_owl_titleOne;

  /// Web en.json "transactions.pair".
  ///
  /// In en, this message translates to:
  /// **'This is a transfer…'**
  String get transactions_pair;

  /// Web en.json "transactions.panel.back".
  ///
  /// In en, this message translates to:
  /// **'Back'**
  String get transactions_panel_back;

  /// Web en.json "transactions.panel.byHand".
  ///
  /// In en, this message translates to:
  /// **'Typed by hand.'**
  String get transactions_panel_byHand;

  /// Web en.json "transactions.panel.chooseEnvelope".
  ///
  /// In en, this message translates to:
  /// **'Choose an envelope'**
  String get transactions_panel_chooseEnvelope;

  /// Web en.json "transactions.panel.close".
  ///
  /// In en, this message translates to:
  /// **'Close details'**
  String get transactions_panel_close;

  /// Web en.json "transactions.panel.envelopeLeft".
  ///
  /// In en, this message translates to:
  /// **'{name} has {amount} left'**
  String transactions_panel_envelopeLeft(String name, String amount);

  /// Web en.json "transactions.panel.extras".
  ///
  /// In en, this message translates to:
  /// **'Split, tags or a note'**
  String get transactions_panel_extras;

  /// Web en.json "transactions.panel.label".
  ///
  /// In en, this message translates to:
  /// **'Transaction details'**
  String get transactions_panel_label;

  /// Web en.json "transactions.panel.looksLike".
  ///
  /// In en, this message translates to:
  /// **'Looks like {name}, due {date}'**
  String transactions_panel_looksLike(String name, String date);

  /// Web en.json "transactions.panel.match".
  ///
  /// In en, this message translates to:
  /// **'Match to a bill or debt'**
  String get transactions_panel_match;

  /// Web en.json "transactions.panel.matchIncome".
  ///
  /// In en, this message translates to:
  /// **'Match to a paycheck'**
  String get transactions_panel_matchIncome;

  /// Web en.json "transactions.panel.maybePaycheck".
  ///
  /// In en, this message translates to:
  /// **'Maybe {name}, {date}'**
  String transactions_panel_maybePaycheck(String name, String date);

  /// Web en.json "transactions.panel.maybePaycheckReceived".
  ///
  /// In en, this message translates to:
  /// **'Maybe {name}, {date} (received)'**
  String transactions_panel_maybePaycheckReceived(String name, String date);

  /// Web en.json "transactions.panel.more".
  ///
  /// In en, this message translates to:
  /// **'More for this row'**
  String get transactions_panel_more;

  /// Web en.json "transactions.panel.nothingDue".
  ///
  /// In en, this message translates to:
  /// **'Nothing due near this date'**
  String get transactions_panel_nothingDue;

  /// Web en.json "transactions.panel.nothingExpected".
  ///
  /// In en, this message translates to:
  /// **'No paychecks near this date'**
  String get transactions_panel_nothingExpected;

  /// Web en.json "transactions.panel.optional".
  ///
  /// In en, this message translates to:
  /// **'Optional'**
  String get transactions_panel_optional;

  /// Web en.json "transactions.panel.other".
  ///
  /// In en, this message translates to:
  /// **'Other…'**
  String get transactions_panel_other;

  /// Web en.json "transactions.panel.parts".
  ///
  /// In en, this message translates to:
  /// **'{count} parts'**
  String transactions_panel_parts(String count);

  /// Web en.json "transactions.panel.putInEnvelope".
  ///
  /// In en, this message translates to:
  /// **'Put in an envelope'**
  String get transactions_panel_putInEnvelope;

  /// Web en.json "transactions.panel.stillPending".
  ///
  /// In en, this message translates to:
  /// **'Still pending. The amount may change when it clears.'**
  String get transactions_panel_stillPending;

  /// Web en.json "transactions.panel.syncedFrom".
  ///
  /// In en, this message translates to:
  /// **'Synced from {bank}.'**
  String transactions_panel_syncedFrom(String bank);

  /// Web en.json "transactions.panel.syncedOn".
  ///
  /// In en, this message translates to:
  /// **'Synced from {bank} · checked {date} at {time}.'**
  String transactions_panel_syncedOn(String bank, String date, String time);

  /// Web en.json "transactions.panel.syncedToday".
  ///
  /// In en, this message translates to:
  /// **'Synced from {bank} · checked today at {time}.'**
  String transactions_panel_syncedToday(String bank, String time);

  /// Web en.json "transactions.panel.tags".
  ///
  /// In en, this message translates to:
  /// **'{count} tags'**
  String transactions_panel_tags(String count);

  /// Web en.json "transactions.panel.tagsOne".
  ///
  /// In en, this message translates to:
  /// **'1 tag'**
  String get transactions_panel_tagsOne;

  /// Web en.json "transactions.panel.transferBox".
  ///
  /// In en, this message translates to:
  /// **'Money moved between your own accounts.'**
  String get transactions_panel_transferBox;

  /// Web en.json "transactions.panel.waitingAsk".
  ///
  /// In en, this message translates to:
  /// **'If nothing matches within 5 days, it asks you on {date}.'**
  String transactions_panel_waitingAsk(String date);

  /// Web en.json "transactions.panel.waitingHow".
  ///
  /// In en, this message translates to:
  /// **'Nightjar Budget pairs it on its own when the payment leaving your bank account syncs.'**
  String get transactions_panel_waitingHow;

  /// Web en.json "transactions.panel.whatWasIt".
  ///
  /// In en, this message translates to:
  /// **'What was it?'**
  String get transactions_panel_whatWasIt;

  /// Web en.json "transactions.panel.yourBank".
  ///
  /// In en, this message translates to:
  /// **'your bank'**
  String get transactions_panel_yourBank;

  /// Web en.json "transactions.paycheck".
  ///
  /// In en, this message translates to:
  /// **'Paycheck'**
  String get transactions_paycheck;

  /// Web en.json "transactions.payee".
  ///
  /// In en, this message translates to:
  /// **'Who it was with'**
  String get transactions_payee;

  /// Web en.json "transactions.payeeHint".
  ///
  /// In en, this message translates to:
  /// **'Optional. Start typing and we\'ll suggest ones you\'ve used before.'**
  String get transactions_payeeHint;

  /// Web en.json "transactions.paysBill".
  ///
  /// In en, this message translates to:
  /// **'Pays a bill'**
  String get transactions_paysBill;

  /// Mobile only (l10n/mobile.en.json "transactions.phone.tagChosen").
  ///
  /// In en, this message translates to:
  /// **'Tag: {name}'**
  String transactions_phone_tagChosen(String name);

  /// Mobile only (l10n/mobile.en.json "transactions.phone.tagSuggestions").
  ///
  /// In en, this message translates to:
  /// **'Your tags'**
  String get transactions_phone_tagSuggestions;

  /// Web en.json "transactions.planBillHint".
  ///
  /// In en, this message translates to:
  /// **'Optional. Marks that bill paid with this payment.'**
  String get transactions_planBillHint;

  /// Web en.json "transactions.planBillOption".
  ///
  /// In en, this message translates to:
  /// **'{name}, due {date}, {amount}'**
  String transactions_planBillOption(String name, String date, String amount);

  /// Web en.json "transactions.planIncomeHint".
  ///
  /// In en, this message translates to:
  /// **'Optional. Marks that paycheck received.'**
  String get transactions_planIncomeHint;

  /// Web en.json "transactions.planIncomeOption".
  ///
  /// In en, this message translates to:
  /// **'{name}, {date}, {amount}'**
  String transactions_planIncomeOption(String name, String date, String amount);

  /// Web en.json "transactions.planIncomeOptionReceived".
  ///
  /// In en, this message translates to:
  /// **'{name}, {date}, {amount}, received, no deposit'**
  String transactions_planIncomeOptionReceived(String name, String date, String amount);

  /// Web en.json "transactions.planLater".
  ///
  /// In en, this message translates to:
  /// **'You can also link it later from the transaction.'**
  String get transactions_planLater;

  /// Web en.json "transactions.planNone".
  ///
  /// In en, this message translates to:
  /// **'Not linked'**
  String get transactions_planNone;

  /// Web en.json "transactions.planNoneNear".
  ///
  /// In en, this message translates to:
  /// **'No bills due within a week of this date'**
  String get transactions_planNoneNear;

  /// Web en.json "transactions.planNoneNearIncome".
  ///
  /// In en, this message translates to:
  /// **'No paychecks expected within a week of this date'**
  String get transactions_planNoneNearIncome;

  /// Web en.json "transactions.plus".
  ///
  /// In en, this message translates to:
  /// **'plus {amount}'**
  String transactions_plus(String amount);

  /// Web en.json "transactions.putInEnvelope".
  ///
  /// In en, this message translates to:
  /// **'Put in envelope'**
  String get transactions_putInEnvelope;

  /// Web en.json "transactions.putInEnvelopeDone".
  ///
  /// In en, this message translates to:
  /// **'Put in the envelope.'**
  String get transactions_putInEnvelopeDone;

  /// Web en.json "transactions.putInEnvelopeLede".
  ///
  /// In en, this message translates to:
  /// **'Count {amount} at {payee} against a month\'s envelope. The account isn\'t touched.'**
  String transactions_putInEnvelopeLede(String amount, String payee);

  /// Web en.json "transactions.putInEnvelopeNone".
  ///
  /// In en, this message translates to:
  /// **'That month has no open envelopes. Add one on Envelopes first.'**
  String get transactions_putInEnvelopeNone;

  /// Mobile only (l10n/mobile.en.json "transactions.readOnlyRow").
  ///
  /// In en, this message translates to:
  /// **'Your role in this household can read transactions but not change them.'**
  String get transactions_readOnlyRow;

  /// Web en.json "transactions.rowSaid".
  ///
  /// In en, this message translates to:
  /// **'{payee}, {amount}, {chip}, {date}'**
  String transactions_rowSaid(String payee, String amount, String chip, String date);

  /// Web en.json "transactions.rowSaidPlain".
  ///
  /// In en, this message translates to:
  /// **'{payee}, {amount}, {date}'**
  String transactions_rowSaidPlain(String payee, String amount, String date);

  /// Web en.json "transactions.search".
  ///
  /// In en, this message translates to:
  /// **'Search'**
  String get transactions_search;

  /// Web en.json "transactions.searchPlaceholder".
  ///
  /// In en, this message translates to:
  /// **'Search payees and notes'**
  String get transactions_searchPlaceholder;

  /// Web en.json "transactions.showMonth".
  ///
  /// In en, this message translates to:
  /// **'Show {month}'**
  String transactions_showMonth(String month);

  /// Web en.json "transactions.showMore".
  ///
  /// In en, this message translates to:
  /// **'Show more'**
  String get transactions_showMore;

  /// Web en.json "transactions.split".
  ///
  /// In en, this message translates to:
  /// **'Split into two rows'**
  String get transactions_split;

  /// Web en.json "transactions.splitAddLine".
  ///
  /// In en, this message translates to:
  /// **'Add a line'**
  String get transactions_splitAddLine;

  /// Web en.json "transactions.splitAddsUp".
  ///
  /// In en, this message translates to:
  /// **'Adds up'**
  String get transactions_splitAddsUp;

  /// Web en.json "transactions.splitAmount".
  ///
  /// In en, this message translates to:
  /// **'Amount {n}'**
  String transactions_splitAmount(String n);

  /// Web en.json "transactions.splitCategory".
  ///
  /// In en, this message translates to:
  /// **'Category {n}'**
  String transactions_splitCategory(String n);

  /// Web en.json "transactions.splitHint".
  ///
  /// In en, this message translates to:
  /// **'Amounts without a sign. They add up to the total.'**
  String get transactions_splitHint;

  /// Web en.json "transactions.splitLeft".
  ///
  /// In en, this message translates to:
  /// **'Left to split'**
  String get transactions_splitLeft;

  /// Web en.json "transactions.splitLegend".
  ///
  /// In en, this message translates to:
  /// **'Split across categories'**
  String get transactions_splitLegend;

  /// Web en.json "transactions.splitMaxLines".
  ///
  /// In en, this message translates to:
  /// **'{max} lines is the most.'**
  String transactions_splitMaxLines(String max);

  /// Web en.json "transactions.splitRemove".
  ///
  /// In en, this message translates to:
  /// **'Remove'**
  String get transactions_splitRemove;

  /// Web en.json "transactions.splitRemoveLine".
  ///
  /// In en, this message translates to:
  /// **'Remove line {n}'**
  String transactions_splitRemoveLine(String n);

  /// Web en.json "transactions.splitStart".
  ///
  /// In en, this message translates to:
  /// **'Split'**
  String get transactions_splitStart;

  /// Web en.json "transactions.splitStop".
  ///
  /// In en, this message translates to:
  /// **'Don\'t split'**
  String get transactions_splitStop;

  /// Web en.json "transactions.splitUnknown".
  ///
  /// In en, this message translates to:
  /// **'Left to split: check the amounts.'**
  String get transactions_splitUnknown;

  /// Web en.json "transactions.status.CLEARED".
  ///
  /// In en, this message translates to:
  /// **'Cleared'**
  String get transactions_status_CLEARED;

  /// Web en.json "transactions.status.PENDING".
  ///
  /// In en, this message translates to:
  /// **'Pending'**
  String get transactions_status_PENDING;

  /// Web en.json "transactions.status.RECONCILED".
  ///
  /// In en, this message translates to:
  /// **'Reconciled'**
  String get transactions_status_RECONCILED;

  /// Web en.json "transactions.status.unknown".
  ///
  /// In en, this message translates to:
  /// **'Other'**
  String get transactions_status_unknown;

  /// Web en.json "transactions.statusHint".
  ///
  /// In en, this message translates to:
  /// **'Leave this as Cleared unless you\'re recording something you expect to settle later.'**
  String get transactions_statusHint;

  /// Web en.json "transactions.statusLabel".
  ///
  /// In en, this message translates to:
  /// **'Status'**
  String get transactions_statusLabel;

  /// Web en.json "transactions.sync.failing".
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t reach {banks} since {date}.'**
  String transactions_sync_failing(String banks, String date);

  /// Web en.json "transactions.sync.failingNever".
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t reach {banks} yet.'**
  String transactions_sync_failingNever(String banks);

  /// Web en.json "transactions.sync.never".
  ///
  /// In en, this message translates to:
  /// **'Not synced yet · {banks}'**
  String transactions_sync_never(String banks);

  /// Web en.json "transactions.sync.on".
  ///
  /// In en, this message translates to:
  /// **'Synced {date} at {time} · {banks}'**
  String transactions_sync_on(String date, String time, String banks);

  /// Web en.json "transactions.sync.quiet".
  ///
  /// In en, this message translates to:
  /// **'{banks} hasn\'t sent anything new since {date}.'**
  String transactions_sync_quiet(String banks, String date);

  /// Web en.json "transactions.sync.quietMany".
  ///
  /// In en, this message translates to:
  /// **'{banks} haven\'t sent anything new since {date}.'**
  String transactions_sync_quietMany(String banks, String date);

  /// Web en.json "transactions.sync.see".
  ///
  /// In en, this message translates to:
  /// **'See Bank connections'**
  String get transactions_sync_see;

  /// Web en.json "transactions.sync.today".
  ///
  /// In en, this message translates to:
  /// **'Synced today at {time} · {banks}'**
  String transactions_sync_today(String time, String banks);

  /// Web en.json "transactions.tagFilter".
  ///
  /// In en, this message translates to:
  /// **'Tag'**
  String get transactions_tagFilter;

  /// Web en.json "transactions.tagLimit".
  ///
  /// In en, this message translates to:
  /// **'Up to {max} tags on a transaction.'**
  String transactions_tagLimit(String max);

  /// Web en.json "transactions.tagMixedCurrencies".
  ///
  /// In en, this message translates to:
  /// **'No tag total — these mix currencies.'**
  String get transactions_tagMixedCurrencies;

  /// Web en.json "transactions.tagRemove".
  ///
  /// In en, this message translates to:
  /// **'Remove tag {name}'**
  String transactions_tagRemove(String name);

  /// Web en.json "transactions.tagTooLong".
  ///
  /// In en, this message translates to:
  /// **'A tag is 1 to {length} characters.'**
  String transactions_tagTooLong(String length);

  /// Web en.json "transactions.tagTotal".
  ///
  /// In en, this message translates to:
  /// **'Tagged {name}, all pages:'**
  String transactions_tagTotal(String name);

  /// Web en.json "transactions.tags".
  ///
  /// In en, this message translates to:
  /// **'Tags'**
  String get transactions_tags;

  /// Web en.json "transactions.tagsChosen".
  ///
  /// In en, this message translates to:
  /// **'Tags on this transaction'**
  String get transactions_tagsChosen;

  /// Web en.json "transactions.tagsHint".
  ///
  /// In en, this message translates to:
  /// **'Press Enter or a comma to add one. Up to {max}.'**
  String transactions_tagsHint(String max);

  /// Web en.json "transactions.title".
  ///
  /// In en, this message translates to:
  /// **'Transactions'**
  String get transactions_title;

  /// Web en.json "transactions.to".
  ///
  /// In en, this message translates to:
  /// **'To'**
  String get transactions_to;

  /// Web en.json "transactions.today".
  ///
  /// In en, this message translates to:
  /// **'Today'**
  String get transactions_today;

  /// Web en.json "transactions.transferIn".
  ///
  /// In en, this message translates to:
  /// **'Transfer in'**
  String get transactions_transferIn;

  /// Web en.json "transactions.transferOut".
  ///
  /// In en, this message translates to:
  /// **'Transfer out'**
  String get transactions_transferOut;

  /// Web en.json "transactions.transferPairOnly".
  ///
  /// In en, this message translates to:
  /// **'Both halves of a transfer change together, so this row can\'t be edited on its own.'**
  String get transactions_transferPairOnly;

  /// Web en.json "transactions.transferPath".
  ///
  /// In en, this message translates to:
  /// **'{from} → {to}'**
  String transactions_transferPath(String from, String to);

  /// Web en.json "transactions.updated".
  ///
  /// In en, this message translates to:
  /// **'Transaction saved.'**
  String get transactions_updated;

  /// Web en.json "transactions.updatedLinked".
  ///
  /// In en, this message translates to:
  /// **'Transaction saved and linked.'**
  String get transactions_updatedLinked;

  /// Web en.json "transactions.updatedLinkedAlreadyLogged".
  ///
  /// In en, this message translates to:
  /// **'Transaction saved and linked. The loan already has this payment.'**
  String get transactions_updatedLinkedAlreadyLogged;

  /// Web en.json "transactions.updatedLinkedAsked".
  ///
  /// In en, this message translates to:
  /// **'Transaction saved and linked. We\'ll ask you in Needs you about the loan.'**
  String get transactions_updatedLinkedAsked;

  /// Web en.json "transactions.yesterday".
  ///
  /// In en, this message translates to:
  /// **'Yesterday'**
  String get transactions_yesterday;

  /// Web en.json "transfers.accountsFixed".
  ///
  /// In en, this message translates to:
  /// **'{from} → {to}'**
  String transfers_accountsFixed(String from, String to);

  /// Web en.json "transfers.accountsFixedHint".
  ///
  /// In en, this message translates to:
  /// **'A transfer stays between its two accounts. To change them, delete and re-make it.'**
  String get transfers_accountsFixedHint;

  /// Web en.json "transfers.accountsLabel".
  ///
  /// In en, this message translates to:
  /// **'Accounts'**
  String get transfers_accountsLabel;

  /// Mobile only (l10n/mobile.en.json "transfers.accountsTrail").
  ///
  /// In en, this message translates to:
  /// **'{from} › {to}'**
  String transfers_accountsTrail(String from, String to);

  /// Web en.json "transfers.addTitle".
  ///
  /// In en, this message translates to:
  /// **'Move money between your accounts'**
  String get transfers_addTitle;

  /// Web en.json "transfers.amount".
  ///
  /// In en, this message translates to:
  /// **'Amount that left'**
  String get transfers_amount;

  /// Web en.json "transfers.amountHint".
  ///
  /// In en, this message translates to:
  /// **'In {currency}, the currency of the account it leaves. No minus sign.'**
  String transfers_amountHint(String currency);

  /// Web en.json "transfers.amountHintNoAccount".
  ///
  /// In en, this message translates to:
  /// **'Choose the account it leaves and we\'ll tell you which currency this is in.'**
  String get transfers_amountHintNoAccount;

  /// Web en.json "transfers.amountReceived".
  ///
  /// In en, this message translates to:
  /// **'Amount that arrived'**
  String get transfers_amountReceived;

  /// Web en.json "transfers.amountReceivedHint".
  ///
  /// In en, this message translates to:
  /// **'Different currencies, so only your statement knows what arrived. Copy it, in {received}.'**
  String transfers_amountReceivedHint(String received);

  /// Web en.json "transfers.cardPaymentNote".
  ///
  /// In en, this message translates to:
  /// **'A card payment settles purchases already counted as spending, so it has no category.'**
  String get transfers_cardPaymentNote;

  /// Web en.json "transfers.chooseAccount".
  ///
  /// In en, this message translates to:
  /// **'Choose an account'**
  String get transfers_chooseAccount;

  /// Web en.json "transfers.countsToward".
  ///
  /// In en, this message translates to:
  /// **'Counts toward a goal'**
  String get transfers_countsToward;

  /// Web en.json "transfers.countsTowardHint".
  ///
  /// In en, this message translates to:
  /// **'What arrives is set aside for that goal too. Only same-currency goals are offered.'**
  String get transfers_countsTowardHint;

  /// Web en.json "transfers.created".
  ///
  /// In en, this message translates to:
  /// **'Money moved.'**
  String get transfers_created;

  /// Web en.json "transfers.date".
  ///
  /// In en, this message translates to:
  /// **'Date'**
  String get transfers_date;

  /// Web en.json "transfers.deleteHeading".
  ///
  /// In en, this message translates to:
  /// **'Delete this transfer?'**
  String get transfers_deleteHeading;

  /// Web en.json "transfers.deleteMessage".
  ///
  /// In en, this message translates to:
  /// **'Both halves go, and both account balances go back to what they were. This can\'t be undone.'**
  String get transfers_deleteMessage;

  /// Web en.json "transfers.deleted".
  ///
  /// In en, this message translates to:
  /// **'Transfer deleted.'**
  String get transfers_deleted;

  /// Web en.json "transfers.editBothHalves".
  ///
  /// In en, this message translates to:
  /// **'Changes apply to both halves, so the two accounts stay in step.'**
  String get transfers_editBothHalves;

  /// Web en.json "transfers.editTitle".
  ///
  /// In en, this message translates to:
  /// **'Edit this transfer'**
  String get transfers_editTitle;

  /// Web en.json "transfers.from".
  ///
  /// In en, this message translates to:
  /// **'Out of'**
  String get transfers_from;

  /// Web en.json "transfers.impliedRate".
  ///
  /// In en, this message translates to:
  /// **'That works out at 1 {sent} = {rate} {received}.'**
  String transfers_impliedRate(String sent, String rate, String received);

  /// Web en.json "transfers.impliedRateNote".
  ///
  /// In en, this message translates to:
  /// **'Amounts divided, for reference only. Not your bank\'s rate, and not used anywhere.'**
  String get transfers_impliedRateNote;

  /// Web en.json "transfers.legDates".
  ///
  /// In en, this message translates to:
  /// **'The halves are dated {from} and {to}. A date saved here moves both.'**
  String transfers_legDates(String from, String to);

  /// Web en.json "transfers.legNotes".
  ///
  /// In en, this message translates to:
  /// **'The halves have different notes. A note saved here replaces both.'**
  String get transfers_legNotes;

  /// Web en.json "transfers.move".
  ///
  /// In en, this message translates to:
  /// **'Move money'**
  String get transfers_move;

  /// Web en.json "transfers.noCategoryNote".
  ///
  /// In en, this message translates to:
  /// **'A transfer between your own accounts isn\'t spending or income, so it has no category.'**
  String get transfers_noCategoryNote;

  /// Web en.json "transfers.noGoal".
  ///
  /// In en, this message translates to:
  /// **'No goal'**
  String get transfers_noGoal;

  /// Web en.json "transfers.note".
  ///
  /// In en, this message translates to:
  /// **'Note'**
  String get transfers_note;

  /// Web en.json "transfers.noteHint".
  ///
  /// In en, this message translates to:
  /// **'Optional. Both halves of the transfer get it.'**
  String get transfers_noteHint;

  /// Web en.json "transfers.to".
  ///
  /// In en, this message translates to:
  /// **'Into'**
  String get transfers_to;

  /// Web en.json "transfers.updated".
  ///
  /// In en, this message translates to:
  /// **'Transfer saved.'**
  String get transfers_updated;

  /// Mobile only (l10n/mobile.en.json "trust.missing").
  ///
  /// In en, this message translates to:
  /// **'The authority this server was trusted through is no longer on this phone:'**
  String get trust_missing;

  /// Mobile only (l10n/mobile.en.json "trust.missingHelp").
  ///
  /// In en, this message translates to:
  /// **'Connections fail until it\'s installed again, or you use “{action}” below.'**
  String trust_missingHelp(String action);

  /// Mobile only (l10n/mobile.en.json "trust.through").
  ///
  /// In en, this message translates to:
  /// **'Trusted through a certificate authority installed on this phone:'**
  String get trust_through;

  /// Mobile only (l10n/mobile.en.json "trust.throughUnnamed").
  ///
  /// In en, this message translates to:
  /// **'Trusted via an unnamed authority on this phone. Fingerprint begins:'**
  String get trust_throughUnnamed;

  /// Web en.json "validation.amount".
  ///
  /// In en, this message translates to:
  /// **'Enter an amount using digits and a dot, like 1250.00 or -400.'**
  String get validation_amount;

  /// Web en.json "validation.currency".
  ///
  /// In en, this message translates to:
  /// **'Enter a three-letter currency code.'**
  String get validation_currency;

  /// Web en.json "validation.email".
  ///
  /// In en, this message translates to:
  /// **'Enter a valid email address.'**
  String get validation_email;

  /// Web en.json "validation.issuerUrl".
  ///
  /// In en, this message translates to:
  /// **'Enter the provider\'s address, starting https:// (http:// only on this machine).'**
  String get validation_issuerUrl;

  /// Web en.json "validation.lastFour".
  ///
  /// In en, this message translates to:
  /// **'Enter exactly four digits, or leave this empty.'**
  String get validation_lastFour;

  /// Web en.json "validation.maxBytes".
  ///
  /// In en, this message translates to:
  /// **'That is too long. Use at most {max} bytes.'**
  String validation_maxBytes(String max);

  /// Web en.json "validation.maxLength".
  ///
  /// In en, this message translates to:
  /// **'Use at most {max} characters.'**
  String validation_maxLength(String max);

  /// Web en.json "validation.minLength".
  ///
  /// In en, this message translates to:
  /// **'Use at least {min} characters.'**
  String validation_minLength(String min);

  /// Web en.json "validation.positiveAmount".
  ///
  /// In en, this message translates to:
  /// **'Enter an amount using digits and a dot, like 200 or 49.99. No minus sign.'**
  String get validation_positiveAmount;

  /// Web en.json "validation.required".
  ///
  /// In en, this message translates to:
  /// **'This field is required.'**
  String get validation_required;

  /// Web en.json "validation.sameAccount".
  ///
  /// In en, this message translates to:
  /// **'Choose a different account. Money can\'t move from an account to itself.'**
  String get validation_sameAccount;

  /// Web en.json "validation.server".
  ///
  /// In en, this message translates to:
  /// **'This value was not accepted. Check it and try again.'**
  String get validation_server;

  /// Web en.json "whatsNew.empty".
  ///
  /// In en, this message translates to:
  /// **'This server has no release notes.'**
  String get whatsNew_empty;

  /// Web en.json "whatsNew.fixed".
  ///
  /// In en, this message translates to:
  /// **'Fixed'**
  String get whatsNew_fixed;

  /// Web en.json "whatsNew.lede".
  ///
  /// In en, this message translates to:
  /// **'What changed in each version of Nightjar Budget.'**
  String get whatsNew_lede;

  /// Web en.json "whatsNew.new".
  ///
  /// In en, this message translates to:
  /// **'New'**
  String get whatsNew_new;

  /// Web en.json "whatsNew.notice".
  ///
  /// In en, this message translates to:
  /// **'Updated to {version}'**
  String whatsNew_notice(String version);

  /// Web en.json "whatsNew.seeIt".
  ///
  /// In en, this message translates to:
  /// **'See what\'s new'**
  String get whatsNew_seeIt;

  /// Web en.json "whatsNew.title".
  ///
  /// In en, this message translates to:
  /// **'What\'s new'**
  String get whatsNew_title;
}

class _AppLocalizationsDelegate extends LocalizationsDelegate<AppLocalizations> {
  const _AppLocalizationsDelegate();

  @override
  Future<AppLocalizations> load(Locale locale) {
    return SynchronousFuture<AppLocalizations>(lookupAppLocalizations(locale));
  }

  @override
  bool isSupported(Locale locale) => <String>['en'].contains(locale.languageCode);

  @override
  bool shouldReload(_AppLocalizationsDelegate old) => false;
}

AppLocalizations lookupAppLocalizations(Locale locale) {
  // Lookup logic when only language code is specified.
  switch (locale.languageCode) {
    case 'en':
      return AppLocalizationsEn();
  }

  throw FlutterError(
    'AppLocalizations.delegate failed to load unsupported locale "$locale". This is likely '
    'an issue with the localizations generation tool. Please file an issue '
    'on GitHub with a reproducible sample app and the gen-l10n configuration '
    'that was used.',
  );
}
