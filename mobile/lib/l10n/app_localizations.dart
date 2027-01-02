// ignore_for_file: deprecated_member_use
import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter/widgets.dart';
import 'package:material_ui/material_ui.dart' show GlobalMaterialLocalizations;
import 'package:intl/intl.dart' as intl;

import 'app_localizations_en.dart';
import 'app_localizations_id.dart';

// ignore_for_file: type=lint

/// Callers can lookup localized strings with an instance of AppLocalizations
/// returned by `AppLocalizations.of(context)`.
///
/// Applications need to include `AppLocalizations.delegate()` in their app's
/// `localizationDelegates` list, and the locales they support in the app's
/// `supportedLocales` list. For example:
///
/// ```dart
/// import 'l10n/app_localizations.dart';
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
  AppLocalizations(String locale)
    : localeName = intl.Intl.canonicalizedLocale(locale.toString());

  final String localeName;

  static AppLocalizations? of(BuildContext context) {
    return Localizations.of<AppLocalizations>(context, AppLocalizations);
  }

  static const LocalizationsDelegate<AppLocalizations> delegate =
      _AppLocalizationsDelegate();

  /// A list of this localizations delegate along with the default localizations
  /// delegates.
  ///
  /// Returns a list of localizations delegates containing this delegate along with
  /// GlobalMaterialLocalizations.delegates.
  ///
  /// Additional delegates can be added by appending to this list in
  /// MaterialApp. This list does not have to be used at all if a custom list
  /// of delegates is preferred or required.
  static const List<LocalizationsDelegate<dynamic>> localizationsDelegates =
      <LocalizationsDelegate<dynamic>>[
        delegate,
        ...GlobalMaterialLocalizations.delegates,
      ];

  /// A list of this localizations delegate's supported locales.
  static const List<Locale> supportedLocales = <Locale>[
    Locale('en'),
    Locale('id'),
  ];

  /// No description provided for @appTitle.
  ///
  /// In en, this message translates to:
  /// **'Bumi Agropastura'**
  String get appTitle;

  /// No description provided for @appSubtitle.
  ///
  /// In en, this message translates to:
  /// **'Field Operations'**
  String get appSubtitle;

  /// No description provided for @loginTitle.
  ///
  /// In en, this message translates to:
  /// **'Sign In'**
  String get loginTitle;

  /// No description provided for @loginEmailLabel.
  ///
  /// In en, this message translates to:
  /// **'Email'**
  String get loginEmailLabel;

  /// No description provided for @loginPasswordLabel.
  ///
  /// In en, this message translates to:
  /// **'Password'**
  String get loginPasswordLabel;

  /// No description provided for @loginButton.
  ///
  /// In en, this message translates to:
  /// **'Sign In'**
  String get loginButton;

  /// No description provided for @loginInvalid.
  ///
  /// In en, this message translates to:
  /// **'Invalid email or password. Check credentials and try again.'**
  String get loginInvalid;

  /// No description provided for @loginMissingConfig.
  ///
  /// In en, this message translates to:
  /// **'Supabase URL/Key not configured for this build.'**
  String get loginMissingConfig;

  /// No description provided for @loginOfflineHint.
  ///
  /// In en, this message translates to:
  /// **'Offline? Unlock your cached shift session with PIN.'**
  String get loginOfflineHint;

  /// No description provided for @pinUnlockTitle.
  ///
  /// In en, this message translates to:
  /// **'Unlock Field Shift'**
  String get pinUnlockTitle;

  /// No description provided for @pinUnlockSubtitle.
  ///
  /// In en, this message translates to:
  /// **'Enter your shift PIN to access cached assignments offline.'**
  String get pinUnlockSubtitle;

  /// No description provided for @pinSetupTitle.
  ///
  /// In en, this message translates to:
  /// **'Set Offline Shift PIN'**
  String get pinSetupTitle;

  /// No description provided for @pinSetupSubtitle.
  ///
  /// In en, this message translates to:
  /// **'Create a 6 digit PIN to unlock your session offline during field shifts.'**
  String get pinSetupSubtitle;

  /// No description provided for @pinLabel.
  ///
  /// In en, this message translates to:
  /// **'Shift PIN'**
  String get pinLabel;

  /// No description provided for @pinConfirmLabel.
  ///
  /// In en, this message translates to:
  /// **'Confirm PIN'**
  String get pinConfirmLabel;

  /// No description provided for @pinUnlockButton.
  ///
  /// In en, this message translates to:
  /// **'Unlock'**
  String get pinUnlockButton;

  /// No description provided for @pinSaveButton.
  ///
  /// In en, this message translates to:
  /// **'Save PIN'**
  String get pinSaveButton;

  /// No description provided for @pinWrong.
  ///
  /// In en, this message translates to:
  /// **'Incorrect PIN. Try again.'**
  String get pinWrong;

  /// No description provided for @pinMismatch.
  ///
  /// In en, this message translates to:
  /// **'PINs do not match.'**
  String get pinMismatch;

  /// No description provided for @pinInvalidLength.
  ///
  /// In en, this message translates to:
  /// **'PIN must be 4 to 6 digits.'**
  String get pinInvalidLength;

  /// No description provided for @pinNewLength.
  ///
  /// In en, this message translates to:
  /// **'PIN must be 6 digits.'**
  String get pinNewLength;

  /// No description provided for @pinGraceExpired.
  ///
  /// In en, this message translates to:
  /// **'Offline shift window expired. Connect online and sign in again.'**
  String get pinGraceExpired;

  /// No description provided for @navMyWork.
  ///
  /// In en, this message translates to:
  /// **'My Work'**
  String get navMyWork;

  /// No description provided for @navTasks.
  ///
  /// In en, this message translates to:
  /// **'Tasks'**
  String get navTasks;

  /// No description provided for @navFieldOps.
  ///
  /// In en, this message translates to:
  /// **'Field Ops'**
  String get navFieldOps;

  /// No description provided for @navAlerts.
  ///
  /// In en, this message translates to:
  /// **'Alerts'**
  String get navAlerts;

  /// No description provided for @syncOnline.
  ///
  /// In en, this message translates to:
  /// **'Online'**
  String get syncOnline;

  /// No description provided for @syncOffline.
  ///
  /// In en, this message translates to:
  /// **'Offline'**
  String get syncOffline;

  /// No description provided for @syncQueued.
  ///
  /// In en, this message translates to:
  /// **'{count} queued'**
  String syncQueued(int count);

  /// No description provided for @syncConflict.
  ///
  /// In en, this message translates to:
  /// **'{count} conflict'**
  String syncConflict(int count);

  /// No description provided for @syncAuthRequired.
  ///
  /// In en, this message translates to:
  /// **'Sign in to sync'**
  String get syncAuthRequired;

  /// No description provided for @syncNowButton.
  ///
  /// In en, this message translates to:
  /// **'Sync Now'**
  String get syncNowButton;

  /// No description provided for @syncRunning.
  ///
  /// In en, this message translates to:
  /// **'Syncing...'**
  String get syncRunning;

  /// No description provided for @syncLastSynced.
  ///
  /// In en, this message translates to:
  /// **'Last synced: {time}'**
  String syncLastSynced(String time);

  /// No description provided for @farmSwitcherTitle.
  ///
  /// In en, this message translates to:
  /// **'Active Farm'**
  String get farmSwitcherTitle;

  /// No description provided for @farmNoAccess.
  ///
  /// In en, this message translates to:
  /// **'No farms assigned to your account.'**
  String get farmNoAccess;

  /// No description provided for @switchPersonTitle.
  ///
  /// In en, this message translates to:
  /// **'Switch person'**
  String get switchPersonTitle;

  /// No description provided for @switchPersonAdd.
  ///
  /// In en, this message translates to:
  /// **'Add a person'**
  String get switchPersonAdd;

  /// No description provided for @switchPersonHint.
  ///
  /// In en, this message translates to:
  /// **'Choose who is taking over, then enter their own Shift PIN. Nobody else can see your unsent records.'**
  String get switchPersonHint;

  /// No description provided for @switchPersonEmpty.
  ///
  /// In en, this message translates to:
  /// **'Nobody else is set up on this phone. Add a person: they sign in once with a connection and set a Shift PIN.'**
  String get switchPersonEmpty;

  /// No description provided for @switchPersonFailed.
  ///
  /// In en, this message translates to:
  /// **'Could not switch. Check the PIN; that person may need to sign in online again.'**
  String get switchPersonFailed;

  /// No description provided for @roleOwner.
  ///
  /// In en, this message translates to:
  /// **'Owner'**
  String get roleOwner;

  /// No description provided for @roleManager.
  ///
  /// In en, this message translates to:
  /// **'Manager'**
  String get roleManager;

  /// No description provided for @roleSupervisor.
  ///
  /// In en, this message translates to:
  /// **'Supervisor'**
  String get roleSupervisor;

  /// No description provided for @roleFieldOperator.
  ///
  /// In en, this message translates to:
  /// **'Field Operator'**
  String get roleFieldOperator;

  /// No description provided for @roleVet.
  ///
  /// In en, this message translates to:
  /// **'Veterinarian'**
  String get roleVet;

  /// No description provided for @roleAgronomist.
  ///
  /// In en, this message translates to:
  /// **'Agronomist'**
  String get roleAgronomist;

  /// No description provided for @languageToggleLabel.
  ///
  /// In en, this message translates to:
  /// **'EN / ID'**
  String get languageToggleLabel;

  /// No description provided for @logoutMenu.
  ///
  /// In en, this message translates to:
  /// **'Sign Out'**
  String get logoutMenu;

  /// No description provided for @logoutSafeTitle.
  ///
  /// In en, this message translates to:
  /// **'Sign out?'**
  String get logoutSafeTitle;

  /// No description provided for @logoutSafeBody.
  ///
  /// In en, this message translates to:
  /// **'Local cached records and session tokens will be cleared from this device.'**
  String get logoutSafeBody;

  /// No description provided for @logoutUnsyncedTitle.
  ///
  /// In en, this message translates to:
  /// **'Unsynced Records Remaining'**
  String get logoutUnsyncedTitle;

  /// No description provided for @logoutUnsyncedBody.
  ///
  /// In en, this message translates to:
  /// **'You have {count} unsynced record(s) queued on this device. Signing out now will permanently discard them.'**
  String logoutUnsyncedBody(int count);

  /// No description provided for @logoutCancel.
  ///
  /// In en, this message translates to:
  /// **'Cancel'**
  String get logoutCancel;

  /// No description provided for @logoutConfirm.
  ///
  /// In en, this message translates to:
  /// **'Sign Out'**
  String get logoutConfirm;

  /// No description provided for @logoutForceDiscard.
  ///
  /// In en, this message translates to:
  /// **'Discard & Sign Out'**
  String get logoutForceDiscard;

  /// No description provided for @homeGreeting.
  ///
  /// In en, this message translates to:
  /// **'Today\'s Overview'**
  String get homeGreeting;

  /// No description provided for @homePendingQueue.
  ///
  /// In en, this message translates to:
  /// **'Queued'**
  String get homePendingQueue;

  /// No description provided for @homeConflicts.
  ///
  /// In en, this message translates to:
  /// **'Conflicts'**
  String get homeConflicts;

  /// No description provided for @homeOpenAlerts.
  ///
  /// In en, this message translates to:
  /// **'Open Alerts'**
  String get homeOpenAlerts;

  /// No description provided for @homeZonesCount.
  ///
  /// In en, this message translates to:
  /// **'Zones'**
  String get homeZonesCount;

  /// No description provided for @homeRecentAlerts.
  ///
  /// In en, this message translates to:
  /// **'Active Alerts'**
  String get homeRecentAlerts;

  /// No description provided for @homeNoAlerts.
  ///
  /// In en, this message translates to:
  /// **'No active alerts for this farm.'**
  String get homeNoAlerts;

  /// No description provided for @homeAuthPauseBanner.
  ///
  /// In en, this message translates to:
  /// **'Sync paused: refresh your sign-in before sending queued field records.'**
  String get homeAuthPauseBanner;

  /// No description provided for @tasksTitle.
  ///
  /// In en, this message translates to:
  /// **'Assigned Tasks'**
  String get tasksTitle;

  /// No description provided for @fieldOpsTitle.
  ///
  /// In en, this message translates to:
  /// **'Field Operations'**
  String get fieldOpsTitle;

  /// No description provided for @fieldOpsSubtitle.
  ///
  /// In en, this message translates to:
  /// **'Actions filtered by active farm modules and your role scope.'**
  String get fieldOpsSubtitle;

  /// No description provided for @fieldOpsCropSection.
  ///
  /// In en, this message translates to:
  /// **'Crop, Garden & Hydroponics'**
  String get fieldOpsCropSection;

  /// No description provided for @fieldOpsLivestockSection.
  ///
  /// In en, this message translates to:
  /// **'Livestock Operations'**
  String get fieldOpsLivestockSection;

  /// No description provided for @fieldOpsResourceSection.
  ///
  /// In en, this message translates to:
  /// **'Resources & Inspections'**
  String get fieldOpsResourceSection;

  /// No description provided for @actionDailyReading.
  ///
  /// In en, this message translates to:
  /// **'Daily Field Reading'**
  String get actionDailyReading;

  /// No description provided for @actionActualIrrigation.
  ///
  /// In en, this message translates to:
  /// **'Log Actual Irrigation'**
  String get actionActualIrrigation;

  /// No description provided for @actionScouting.
  ///
  /// In en, this message translates to:
  /// **'Crop Scouting & Growth'**
  String get actionScouting;

  /// No description provided for @actionHarvest.
  ///
  /// In en, this message translates to:
  /// **'Harvest Report'**
  String get actionHarvest;

  /// No description provided for @actionFeedLog.
  ///
  /// In en, this message translates to:
  /// **'Feed Log'**
  String get actionFeedLog;

  /// No description provided for @actionManure.
  ///
  /// In en, this message translates to:
  /// **'Collect Manure'**
  String get actionManure;

  /// No description provided for @actionDigesterFeed.
  ///
  /// In en, this message translates to:
  /// **'Feed Digester'**
  String get actionDigesterFeed;

  /// No description provided for @actionGasLog.
  ///
  /// In en, this message translates to:
  /// **'Gas & Power Log'**
  String get actionGasLog;

  /// No description provided for @actionWeight.
  ///
  /// In en, this message translates to:
  /// **'Animal Weighing'**
  String get actionWeight;

  /// No description provided for @actionHealth.
  ///
  /// In en, this message translates to:
  /// **'Health & Treatment'**
  String get actionHealth;

  /// No description provided for @actionLivestockOutput.
  ///
  /// In en, this message translates to:
  /// **'Milk / Egg / Live Output'**
  String get actionLivestockOutput;

  /// No description provided for @actionStockLookup.
  ///
  /// In en, this message translates to:
  /// **'Stock Lookup'**
  String get actionStockLookup;

  /// No description provided for @actionConsumption.
  ///
  /// In en, this message translates to:
  /// **'Log Consumption'**
  String get actionConsumption;

  /// No description provided for @actionInspection.
  ///
  /// In en, this message translates to:
  /// **'Field Inspection'**
  String get actionInspection;

  /// No description provided for @actionIssueReport.
  ///
  /// In en, this message translates to:
  /// **'Report Issue'**
  String get actionIssueReport;

  /// No description provided for @actionComingSoon.
  ///
  /// In en, this message translates to:
  /// **'Available in next mobile phase.'**
  String get actionComingSoon;

  /// No description provided for @alertsTitle.
  ///
  /// In en, this message translates to:
  /// **'Alerts & Anomalies'**
  String get alertsTitle;

  /// No description provided for @alertsEmpty.
  ///
  /// In en, this message translates to:
  /// **'No open or acknowledged alerts.'**
  String get alertsEmpty;

  /// No description provided for @alertsViewOnlyNote.
  ///
  /// In en, this message translates to:
  /// **'Field operators can view alerts and report issues. Only supervisors or managers can acknowledge or resolve alerts.'**
  String get alertsViewOnlyNote;

  /// No description provided for @alertsAcknowledge.
  ///
  /// In en, this message translates to:
  /// **'Acknowledge'**
  String get alertsAcknowledge;

  /// No description provided for @alertsResolve.
  ///
  /// In en, this message translates to:
  /// **'Resolve'**
  String get alertsResolve;

  /// No description provided for @alertsResolveDialogTitle.
  ///
  /// In en, this message translates to:
  /// **'Resolve Alert'**
  String get alertsResolveDialogTitle;

  /// No description provided for @alertsResolveReasonLabel.
  ///
  /// In en, this message translates to:
  /// **'Resolution Reason (required)'**
  String get alertsResolveReasonLabel;

  /// No description provided for @alertsResolveReasonRequired.
  ///
  /// In en, this message translates to:
  /// **'Please enter a non-empty reason to resolve this alert.'**
  String get alertsResolveReasonRequired;

  /// No description provided for @alertsAckDialogTitle.
  ///
  /// In en, this message translates to:
  /// **'Acknowledge Alert'**
  String get alertsAckDialogTitle;

  /// No description provided for @alertsAckNoteLabel.
  ///
  /// In en, this message translates to:
  /// **'Note (optional)'**
  String get alertsAckNoteLabel;

  /// No description provided for @alertsActionSubmit.
  ///
  /// In en, this message translates to:
  /// **'Confirm'**
  String get alertsActionSubmit;

  /// No description provided for @alertsStatusOpen.
  ///
  /// In en, this message translates to:
  /// **'OPEN'**
  String get alertsStatusOpen;

  /// No description provided for @alertsStatusAcknowledged.
  ///
  /// In en, this message translates to:
  /// **'ACKNOWLEDGED'**
  String get alertsStatusAcknowledged;

  /// No description provided for @alertsStatusResolved.
  ///
  /// In en, this message translates to:
  /// **'RESOLVED'**
  String get alertsStatusResolved;

  /// No description provided for @alertsSeverityCritical.
  ///
  /// In en, this message translates to:
  /// **'CRITICAL'**
  String get alertsSeverityCritical;

  /// No description provided for @alertsSeverityWarning.
  ///
  /// In en, this message translates to:
  /// **'WARNING'**
  String get alertsSeverityWarning;

  /// No description provided for @alertsSeverityInfo.
  ///
  /// In en, this message translates to:
  /// **'INFO'**
  String get alertsSeverityInfo;

  /// No description provided for @triStateMissing.
  ///
  /// In en, this message translates to:
  /// **'Not recorded (missing)'**
  String get triStateMissing;

  /// No description provided for @triStateMeasured.
  ///
  /// In en, this message translates to:
  /// **'Measured'**
  String get triStateMeasured;

  /// No description provided for @triStateEstimated.
  ///
  /// In en, this message translates to:
  /// **'Estimated'**
  String get triStateEstimated;

  /// No description provided for @triStateMarkMissing.
  ///
  /// In en, this message translates to:
  /// **'Mark missing'**
  String get triStateMarkMissing;

  /// No description provided for @triStateEnterValue.
  ///
  /// In en, this message translates to:
  /// **'Record value'**
  String get triStateEnterValue;

  /// No description provided for @triStateValueHint.
  ///
  /// In en, this message translates to:
  /// **'Enter number (0 is valid)'**
  String get triStateValueHint;

  /// No description provided for @triStateMissingHelper.
  ///
  /// In en, this message translates to:
  /// **'Blank means missing data. Never recorded as 0.'**
  String get triStateMissingHelper;

  /// No description provided for @commonCancel.
  ///
  /// In en, this message translates to:
  /// **'Cancel'**
  String get commonCancel;

  /// No description provided for @commonClose.
  ///
  /// In en, this message translates to:
  /// **'Close'**
  String get commonClose;

  /// No description provided for @commonRetry.
  ///
  /// In en, this message translates to:
  /// **'Retry'**
  String get commonRetry;

  /// No description provided for @commonOfflineMode.
  ///
  /// In en, this message translates to:
  /// **'Working offline from cached data'**
  String get commonOfflineMode;

  /// No description provided for @myWorkTitle.
  ///
  /// In en, this message translates to:
  /// **'My work today'**
  String get myWorkTitle;

  /// No description provided for @myWorkEmpty.
  ///
  /// In en, this message translates to:
  /// **'No open work orders for you.'**
  String get myWorkEmpty;

  /// No description provided for @tasksEmpty.
  ///
  /// In en, this message translates to:
  /// **'No work orders yet. Pull down to refresh.'**
  String get tasksEmpty;

  /// No description provided for @workStatusAssigned.
  ///
  /// In en, this message translates to:
  /// **'Not started'**
  String get workStatusAssigned;

  /// No description provided for @workStatusInProgress.
  ///
  /// In en, this message translates to:
  /// **'In progress'**
  String get workStatusInProgress;

  /// No description provided for @workStatusCompleted.
  ///
  /// In en, this message translates to:
  /// **'Completed'**
  String get workStatusCompleted;

  /// No description provided for @workStatusCancelled.
  ///
  /// In en, this message translates to:
  /// **'Cancelled'**
  String get workStatusCancelled;

  /// No description provided for @workOverdue.
  ///
  /// In en, this message translates to:
  /// **'Overdue'**
  String get workOverdue;

  /// No description provided for @workPriorityHigh.
  ///
  /// In en, this message translates to:
  /// **'High priority'**
  String get workPriorityHigh;

  /// No description provided for @workDue.
  ///
  /// In en, this message translates to:
  /// **'Due {date}'**
  String workDue(String date);

  /// No description provided for @workDetailTitle.
  ///
  /// In en, this message translates to:
  /// **'Work order'**
  String get workDetailTitle;

  /// No description provided for @workNotFound.
  ///
  /// In en, this message translates to:
  /// **'Work order not found.'**
  String get workNotFound;

  /// No description provided for @workStart.
  ///
  /// In en, this message translates to:
  /// **'Start work'**
  String get workStart;

  /// No description provided for @workComplete.
  ///
  /// In en, this message translates to:
  /// **'Complete work'**
  String get workComplete;

  /// No description provided for @workNoteLabel.
  ///
  /// In en, this message translates to:
  /// **'Completion note (optional)'**
  String get workNoteLabel;

  /// No description provided for @workChecklist.
  ///
  /// In en, this message translates to:
  /// **'Checklist'**
  String get workChecklist;

  /// No description provided for @workOptional.
  ///
  /// In en, this message translates to:
  /// **'Optional'**
  String get workOptional;

  /// No description provided for @workRequiredOpen.
  ///
  /// In en, this message translates to:
  /// **'Finish all required items first.'**
  String get workRequiredOpen;

  /// No description provided for @workNotYours.
  ///
  /// In en, this message translates to:
  /// **'Assigned to someone else.'**
  String get workNotYours;

  /// No description provided for @workStartedAt.
  ///
  /// In en, this message translates to:
  /// **'Started {time}'**
  String workStartedAt(String time);

  /// No description provided for @workCompletedAt.
  ///
  /// In en, this message translates to:
  /// **'Completed {time}'**
  String workCompletedAt(String time);

  /// No description provided for @photoAdd.
  ///
  /// In en, this message translates to:
  /// **'Take photo'**
  String get photoAdd;

  /// No description provided for @photoQueued.
  ///
  /// In en, this message translates to:
  /// **'{count} photo(s) waiting to upload'**
  String photoQueued(int count);

  /// No description provided for @photoFailed.
  ///
  /// In en, this message translates to:
  /// **'Could not take the photo.'**
  String get photoFailed;

  /// No description provided for @reportTitle.
  ///
  /// In en, this message translates to:
  /// **'New report'**
  String get reportTitle;

  /// No description provided for @reportChoose.
  ///
  /// In en, this message translates to:
  /// **'Choose a form'**
  String get reportChoose;

  /// No description provided for @reportNoTemplates.
  ///
  /// In en, this message translates to:
  /// **'No forms available. Connect once to download them.'**
  String get reportNoTemplates;

  /// No description provided for @reportLocationAdd.
  ///
  /// In en, this message translates to:
  /// **'Add my location'**
  String get reportLocationAdd;

  /// No description provided for @reportLocation.
  ///
  /// In en, this message translates to:
  /// **'Location added (±{accuracy} m)'**
  String reportLocation(int accuracy);

  /// No description provided for @reportLocationFailed.
  ///
  /// In en, this message translates to:
  /// **'Location unavailable. Check GPS and permission.'**
  String get reportLocationFailed;

  /// No description provided for @reportSubmit.
  ///
  /// In en, this message translates to:
  /// **'Save report'**
  String get reportSubmit;

  /// No description provided for @reportSaved.
  ///
  /// In en, this message translates to:
  /// **'Report saved. It will sync.'**
  String get reportSaved;

  /// No description provided for @reportRequired.
  ///
  /// In en, this message translates to:
  /// **'This answer is required.'**
  String get reportRequired;

  /// No description provided for @reportUnanswered.
  ///
  /// In en, this message translates to:
  /// **'Not answered'**
  String get reportUnanswered;

  /// No description provided for @reportYes.
  ///
  /// In en, this message translates to:
  /// **'Yes'**
  String get reportYes;

  /// No description provided for @reportNo.
  ///
  /// In en, this message translates to:
  /// **'No'**
  String get reportNo;

  /// No description provided for @syncTitle.
  ///
  /// In en, this message translates to:
  /// **'Sync'**
  String get syncTitle;

  /// No description provided for @syncNow.
  ///
  /// In en, this message translates to:
  /// **'Sync now'**
  String get syncNow;

  /// No description provided for @syncNoProblems.
  ///
  /// In en, this message translates to:
  /// **'No sync problems.'**
  String get syncNoProblems;

  /// No description provided for @syncDiscard.
  ///
  /// In en, this message translates to:
  /// **'Discard'**
  String get syncDiscard;

  /// No description provided for @syncItemStart.
  ///
  /// In en, this message translates to:
  /// **'Start work'**
  String get syncItemStart;

  /// No description provided for @syncItemChecklist.
  ///
  /// In en, this message translates to:
  /// **'Checklist item'**
  String get syncItemChecklist;

  /// No description provided for @syncItemComplete.
  ///
  /// In en, this message translates to:
  /// **'Complete work'**
  String get syncItemComplete;

  /// No description provided for @syncItemReport.
  ///
  /// In en, this message translates to:
  /// **'Field report'**
  String get syncItemReport;

  /// No description provided for @syncItemPhoto.
  ///
  /// In en, this message translates to:
  /// **'Photo'**
  String get syncItemPhoto;

  /// No description provided for @actionIrrigationPlan.
  ///
  /// In en, this message translates to:
  /// **'Plan Irrigation'**
  String get actionIrrigationPlan;

  /// No description provided for @actionBirthDeath.
  ///
  /// In en, this message translates to:
  /// **'Birth / Death'**
  String get actionBirthDeath;

  /// No description provided for @actionMovement.
  ///
  /// In en, this message translates to:
  /// **'Move Group'**
  String get actionMovement;

  /// No description provided for @handoverTitle.
  ///
  /// In en, this message translates to:
  /// **'Handover receipt'**
  String get handoverTitle;

  /// No description provided for @handoverPickNote.
  ///
  /// In en, this message translates to:
  /// **'Delivery note'**
  String get handoverPickNote;

  /// No description provided for @handoverEmpty.
  ///
  /// In en, this message translates to:
  /// **'No delivery note is waiting for a receipt.'**
  String get handoverEmpty;

  /// No description provided for @handoverNoAccess.
  ///
  /// In en, this message translates to:
  /// **'You do not have access to dispatch documents.'**
  String get handoverNoAccess;

  /// No description provided for @handoverSent.
  ///
  /// In en, this message translates to:
  /// **'Sent'**
  String get handoverSent;

  /// No description provided for @handoverReceiver.
  ///
  /// In en, this message translates to:
  /// **'Receiver name'**
  String get handoverReceiver;

  /// No description provided for @handoverWeight.
  ///
  /// In en, this message translates to:
  /// **'Received weight (kg)'**
  String get handoverWeight;

  /// No description provided for @handoverSignature.
  ///
  /// In en, this message translates to:
  /// **'Receiver signature'**
  String get handoverSignature;

  /// No description provided for @handoverClear.
  ///
  /// In en, this message translates to:
  /// **'Clear signature'**
  String get handoverClear;

  /// No description provided for @handoverPhoto.
  ///
  /// In en, this message translates to:
  /// **'Delivery photo'**
  String get handoverPhoto;

  /// No description provided for @handoverNoPhotoReason.
  ///
  /// In en, this message translates to:
  /// **'Why there is no photo'**
  String get handoverNoPhotoReason;

  /// No description provided for @opsSave.
  ///
  /// In en, this message translates to:
  /// **'Save'**
  String get opsSave;

  /// No description provided for @opsSaved.
  ///
  /// In en, this message translates to:
  /// **'Saved. It will sync.'**
  String get opsSaved;

  /// No description provided for @opsSavedWithLot.
  ///
  /// In en, this message translates to:
  /// **'Saved (lot {code}). It will sync.'**
  String opsSavedWithLot(String code);

  /// No description provided for @opsInvalid.
  ///
  /// In en, this message translates to:
  /// **'Fill this in with a valid value.'**
  String get opsInvalid;

  /// No description provided for @opsNoChoices.
  ///
  /// In en, this message translates to:
  /// **'nothing cached yet. Connect once.'**
  String get opsNoChoices;

  /// No description provided for @opsHeld.
  ///
  /// In en, this message translates to:
  /// **'On quarantine or withdrawal hold. Milk, eggs, animals and moves out may be refused.'**
  String get opsHeld;

  /// No description provided for @opsReadingReplaces.
  ///
  /// In en, this message translates to:
  /// **'Fill in every reading you have. Blank minimum temperature, mean humidity and forecast ET0 keep any stored values.'**
  String get opsReadingReplaces;

  /// No description provided for @opsFieldZoneId.
  ///
  /// In en, this message translates to:
  /// **'Zone'**
  String get opsFieldZoneId;

  /// No description provided for @opsFieldLineId.
  ///
  /// In en, this message translates to:
  /// **'Irrigation line'**
  String get opsFieldLineId;

  /// No description provided for @opsFieldGroupId.
  ///
  /// In en, this message translates to:
  /// **'Herd or flock'**
  String get opsFieldGroupId;

  /// No description provided for @opsFieldAnimalId.
  ///
  /// In en, this message translates to:
  /// **'Tagged animal'**
  String get opsFieldAnimalId;

  /// No description provided for @opsNoTag.
  ///
  /// In en, this message translates to:
  /// **'Not a tagged animal'**
  String get opsNoTag;

  /// No description provided for @opsFieldToPenId.
  ///
  /// In en, this message translates to:
  /// **'Destination pen'**
  String get opsFieldToPenId;

  /// No description provided for @opsFieldPenId.
  ///
  /// In en, this message translates to:
  /// **'Pen'**
  String get opsFieldPenId;

  /// No description provided for @opsFieldDigesterId.
  ///
  /// In en, this message translates to:
  /// **'Digester'**
  String get opsFieldDigesterId;

  /// No description provided for @opsFieldManureLotId.
  ///
  /// In en, this message translates to:
  /// **'Manure lot'**
  String get opsFieldManureLotId;

  /// No description provided for @opsFieldForm.
  ///
  /// In en, this message translates to:
  /// **'Form'**
  String get opsFieldForm;

  /// No description provided for @opsFieldBasis.
  ///
  /// In en, this message translates to:
  /// **'Amount basis'**
  String get opsFieldBasis;

  /// No description provided for @opsFieldGasM3.
  ///
  /// In en, this message translates to:
  /// **'Gas (m³)'**
  String get opsFieldGasM3;

  /// No description provided for @opsFieldElectricityKwh.
  ///
  /// In en, this message translates to:
  /// **'Electricity (kWh)'**
  String get opsFieldElectricityKwh;

  /// No description provided for @opsFieldGasUse.
  ///
  /// In en, this message translates to:
  /// **'Gas use'**
  String get opsFieldGasUse;

  /// No description provided for @opsManureNoLots.
  ///
  /// In en, this message translates to:
  /// **'No synced manure lots available. A lot collected offline cannot be fed until it has synced.'**
  String get opsManureNoLots;

  /// No description provided for @opsManureAsOfSync.
  ///
  /// In en, this message translates to:
  /// **'Stock shown as of last sync.'**
  String get opsManureAsOfSync;

  /// No description provided for @opsDigesterRetired.
  ///
  /// In en, this message translates to:
  /// **'retired'**
  String get opsDigesterRetired;

  /// No description provided for @opsFieldDate.
  ///
  /// In en, this message translates to:
  /// **'Date'**
  String get opsFieldDate;

  /// No description provided for @opsFieldRainfallMm.
  ///
  /// In en, this message translates to:
  /// **'Rainfall (mm)'**
  String get opsFieldRainfallMm;

  /// No description provided for @opsFieldTempMaxC.
  ///
  /// In en, this message translates to:
  /// **'Max temperature (°C)'**
  String get opsFieldTempMaxC;

  /// No description provided for @opsFieldTempMinC.
  ///
  /// In en, this message translates to:
  /// **'Min temperature (°C)'**
  String get opsFieldTempMinC;

  /// No description provided for @opsFieldRhMeanPct.
  ///
  /// In en, this message translates to:
  /// **'Mean relative humidity (%)'**
  String get opsFieldRhMeanPct;

  /// No description provided for @opsFieldEt0ForecastMm.
  ///
  /// In en, this message translates to:
  /// **'Next-day forecast ET0 (mm)'**
  String get opsFieldEt0ForecastMm;

  /// No description provided for @opsFieldEt0Mm.
  ///
  /// In en, this message translates to:
  /// **'ET0 (mm)'**
  String get opsFieldEt0Mm;

  /// No description provided for @opsFieldSoilMoistureMm.
  ///
  /// In en, this message translates to:
  /// **'Soil moisture (mm)'**
  String get opsFieldSoilMoistureMm;

  /// No description provided for @opsFieldDurationMin.
  ///
  /// In en, this message translates to:
  /// **'Duration (minutes)'**
  String get opsFieldDurationMin;

  /// No description provided for @opsFieldStartTime.
  ///
  /// In en, this message translates to:
  /// **'Start time (farm local)'**
  String get opsFieldStartTime;

  /// No description provided for @irrigationUpcoming.
  ///
  /// In en, this message translates to:
  /// **'Upcoming irrigation plans'**
  String get irrigationUpcoming;

  /// No description provided for @irrigationEmpty.
  ///
  /// In en, this message translates to:
  /// **'No upcoming plans.'**
  String get irrigationEmpty;

  /// No description provided for @irrigationCancelPlan.
  ///
  /// In en, this message translates to:
  /// **'Cancel plan'**
  String get irrigationCancelPlan;

  /// No description provided for @irrigationCancelReason.
  ///
  /// In en, this message translates to:
  /// **'Cancellation reason'**
  String get irrigationCancelReason;

  /// No description provided for @irrigationCancelFailed.
  ///
  /// In en, this message translates to:
  /// **'Could not cancel this plan. Refresh the list before trying again.'**
  String get irrigationCancelFailed;

  /// No description provided for @irrigationLoadFailed.
  ///
  /// In en, this message translates to:
  /// **'Could not load irrigation plans.'**
  String get irrigationLoadFailed;

  /// No description provided for @irrigationNeedsOnline.
  ///
  /// In en, this message translates to:
  /// **'Connect to view or cancel irrigation plans.'**
  String get irrigationNeedsOnline;

  /// No description provided for @irrigationNoAccess.
  ///
  /// In en, this message translates to:
  /// **'You don\'t have access to these irrigation plans.'**
  String get irrigationNoAccess;

  /// No description provided for @irrigationNoLine.
  ///
  /// In en, this message translates to:
  /// **'No line selected'**
  String get irrigationNoLine;

  /// No description provided for @irrigationNoTime.
  ///
  /// In en, this message translates to:
  /// **'Not scheduled'**
  String get irrigationNoTime;

  /// No description provided for @irrigationClearTime.
  ///
  /// In en, this message translates to:
  /// **'Clear start time and duration'**
  String get irrigationClearTime;

  /// No description provided for @irrigationClearActualTime.
  ///
  /// In en, this message translates to:
  /// **'Clear actual start time'**
  String get irrigationClearActualTime;

  /// No description provided for @opsFieldVolumeL.
  ///
  /// In en, this message translates to:
  /// **'Volume (L)'**
  String get opsFieldVolumeL;

  /// No description provided for @opsFieldPlannedDepthMm.
  ///
  /// In en, this message translates to:
  /// **'Planned depth (mm)'**
  String get opsFieldPlannedDepthMm;

  /// No description provided for @opsFieldProblem.
  ///
  /// In en, this message translates to:
  /// **'Pest or disease seen'**
  String get opsFieldProblem;

  /// No description provided for @opsFieldSeverity.
  ///
  /// In en, this message translates to:
  /// **'Severity'**
  String get opsFieldSeverity;

  /// No description provided for @opsFieldEcMsCm.
  ///
  /// In en, this message translates to:
  /// **'EC (mS/cm)'**
  String get opsFieldEcMsCm;

  /// No description provided for @opsFieldPh.
  ///
  /// In en, this message translates to:
  /// **'pH'**
  String get opsFieldPh;

  /// No description provided for @opsFieldDoMgL.
  ///
  /// In en, this message translates to:
  /// **'Dissolved oxygen (mg/L)'**
  String get opsFieldDoMgL;

  /// No description provided for @opsFieldWaterTempC.
  ///
  /// In en, this message translates to:
  /// **'Water temperature (°C)'**
  String get opsFieldWaterTempC;

  /// No description provided for @opsFieldQuantity.
  ///
  /// In en, this message translates to:
  /// **'Quantity'**
  String get opsFieldQuantity;

  /// No description provided for @opsFieldWeightKg.
  ///
  /// In en, this message translates to:
  /// **'Average weight (kg)'**
  String get opsFieldWeightKg;

  /// No description provided for @opsFieldUom.
  ///
  /// In en, this message translates to:
  /// **'Unit'**
  String get opsFieldUom;

  /// No description provided for @opsFieldGrade.
  ///
  /// In en, this message translates to:
  /// **'Grade'**
  String get opsFieldGrade;

  /// No description provided for @opsFieldNote.
  ///
  /// In en, this message translates to:
  /// **'Note'**
  String get opsFieldNote;

  /// No description provided for @opsFieldItem.
  ///
  /// In en, this message translates to:
  /// **'Feed, medicine or vaccine'**
  String get opsFieldItem;

  /// No description provided for @opsFieldType.
  ///
  /// In en, this message translates to:
  /// **'Type'**
  String get opsFieldType;

  /// No description provided for @opsFieldWithdrawalDays.
  ///
  /// In en, this message translates to:
  /// **'Withdrawal days (0 if none)'**
  String get opsFieldWithdrawalDays;

  /// No description provided for @opsFieldProduct.
  ///
  /// In en, this message translates to:
  /// **'Product'**
  String get opsFieldProduct;

  /// No description provided for @opsFieldHead.
  ///
  /// In en, this message translates to:
  /// **'Number of animals'**
  String get opsFieldHead;

  /// No description provided for @opsOptLow.
  ///
  /// In en, this message translates to:
  /// **'Low'**
  String get opsOptLow;

  /// No description provided for @opsOptMedium.
  ///
  /// In en, this message translates to:
  /// **'Medium'**
  String get opsOptMedium;

  /// No description provided for @opsOptHigh.
  ///
  /// In en, this message translates to:
  /// **'High'**
  String get opsOptHigh;

  /// No description provided for @opsOptHealth.
  ///
  /// In en, this message translates to:
  /// **'Health check'**
  String get opsOptHealth;

  /// No description provided for @opsOptTreatment.
  ///
  /// In en, this message translates to:
  /// **'Treatment'**
  String get opsOptTreatment;

  /// No description provided for @opsOptVaccination.
  ///
  /// In en, this message translates to:
  /// **'Vaccination'**
  String get opsOptVaccination;

  /// No description provided for @opsOptBirth.
  ///
  /// In en, this message translates to:
  /// **'Birth'**
  String get opsOptBirth;

  /// No description provided for @opsOptMortality.
  ///
  /// In en, this message translates to:
  /// **'Death'**
  String get opsOptMortality;

  /// No description provided for @opsOptMilk.
  ///
  /// In en, this message translates to:
  /// **'Milk'**
  String get opsOptMilk;

  /// No description provided for @opsOptEgg.
  ///
  /// In en, this message translates to:
  /// **'Eggs'**
  String get opsOptEgg;

  /// No description provided for @opsOptLiveAnimal.
  ///
  /// In en, this message translates to:
  /// **'Live animals'**
  String get opsOptLiveAnimal;

  /// No description provided for @opsOptBunch.
  ///
  /// In en, this message translates to:
  /// **'Bunches'**
  String get opsOptBunch;

  /// No description provided for @opsOptCrate.
  ///
  /// In en, this message translates to:
  /// **'Crates'**
  String get opsOptCrate;

  /// No description provided for @opsOptPiece.
  ///
  /// In en, this message translates to:
  /// **'Pieces'**
  String get opsOptPiece;

  /// No description provided for @opsOptSolid.
  ///
  /// In en, this message translates to:
  /// **'Solid (kg)'**
  String get opsOptSolid;

  /// No description provided for @opsOptLiquid.
  ///
  /// In en, this message translates to:
  /// **'Liquid (L)'**
  String get opsOptLiquid;

  /// No description provided for @opsOptMeasured.
  ///
  /// In en, this message translates to:
  /// **'Measured'**
  String get opsOptMeasured;

  /// No description provided for @opsOptEstimated.
  ///
  /// In en, this message translates to:
  /// **'Estimated'**
  String get opsOptEstimated;

  /// No description provided for @opsOptGasCooking.
  ///
  /// In en, this message translates to:
  /// **'Cooking'**
  String get opsOptGasCooking;

  /// No description provided for @opsOptGasGenerator.
  ///
  /// In en, this message translates to:
  /// **'Generator'**
  String get opsOptGasGenerator;

  /// No description provided for @opsOptGasHeating.
  ///
  /// In en, this message translates to:
  /// **'Heating'**
  String get opsOptGasHeating;

  /// No description provided for @opsOptGasFlared.
  ///
  /// In en, this message translates to:
  /// **'Flared'**
  String get opsOptGasFlared;

  /// No description provided for @opsOptGasOther.
  ///
  /// In en, this message translates to:
  /// **'Other'**
  String get opsOptGasOther;

  /// No description provided for @actionEquipment.
  ///
  /// In en, this message translates to:
  /// **'Equipment & Facilities'**
  String get actionEquipment;

  /// No description provided for @actionEngineHours.
  ///
  /// In en, this message translates to:
  /// **'Engine Hours'**
  String get actionEngineHours;

  /// No description provided for @actionFuel.
  ///
  /// In en, this message translates to:
  /// **'Fuel'**
  String get actionFuel;

  /// No description provided for @actionMaintenance.
  ///
  /// In en, this message translates to:
  /// **'Maintenance'**
  String get actionMaintenance;

  /// No description provided for @actionEquipmentFault.
  ///
  /// In en, this message translates to:
  /// **'Breakdown / Repair'**
  String get actionEquipmentFault;

  /// No description provided for @equipmentSearch.
  ///
  /// In en, this message translates to:
  /// **'Search code, name or place'**
  String get equipmentSearch;

  /// No description provided for @equipmentEmpty.
  ///
  /// In en, this message translates to:
  /// **'No equipment found. Connect once to download.'**
  String get equipmentEmpty;

  /// No description provided for @equipmentOperational.
  ///
  /// In en, this message translates to:
  /// **'Operational'**
  String get equipmentOperational;

  /// No description provided for @equipmentUnderRepair.
  ///
  /// In en, this message translates to:
  /// **'Under repair'**
  String get equipmentUnderRepair;

  /// No description provided for @equipmentRetired.
  ///
  /// In en, this message translates to:
  /// **'Retired'**
  String get equipmentRetired;

  /// No description provided for @equipmentHours.
  ///
  /// In en, this message translates to:
  /// **'{hours} h'**
  String equipmentHours(String hours);

  /// No description provided for @equipmentServiceSettings.
  ///
  /// In en, this message translates to:
  /// **'Service interval'**
  String get equipmentServiceSettings;

  /// No description provided for @equipmentServiceInterval.
  ///
  /// In en, this message translates to:
  /// **'Service cadence'**
  String get equipmentServiceInterval;

  /// No description provided for @equipmentServiceHoursOption.
  ///
  /// In en, this message translates to:
  /// **'Engine hours'**
  String get equipmentServiceHoursOption;

  /// No description provided for @equipmentServiceDaysOption.
  ///
  /// In en, this message translates to:
  /// **'Days'**
  String get equipmentServiceDaysOption;

  /// No description provided for @equipmentServiceNoInterval.
  ///
  /// In en, this message translates to:
  /// **'No reminder'**
  String get equipmentServiceNoInterval;

  /// No description provided for @equipmentServiceSave.
  ///
  /// In en, this message translates to:
  /// **'Save interval'**
  String get equipmentServiceSave;

  /// No description provided for @equipmentServiceSaved.
  ///
  /// In en, this message translates to:
  /// **'Service interval saved; sync will send it when online.'**
  String get equipmentServiceSaved;

  /// No description provided for @equipmentServiceInvalidInterval.
  ///
  /// In en, this message translates to:
  /// **'Enter a number greater than zero.'**
  String get equipmentServiceInvalidInterval;

  /// No description provided for @equipmentServiceConfiguredHours.
  ///
  /// In en, this message translates to:
  /// **'Service every {hours} engine hours'**
  String equipmentServiceConfiguredHours(String hours);

  /// No description provided for @equipmentServiceConfiguredDays.
  ///
  /// In en, this message translates to:
  /// **'Service every {days} days'**
  String equipmentServiceConfiguredDays(String days);

  /// No description provided for @equipmentServiceDueTitle.
  ///
  /// In en, this message translates to:
  /// **'Service due'**
  String get equipmentServiceDueTitle;

  /// No description provided for @equipmentServiceDueHours.
  ///
  /// In en, this message translates to:
  /// **'Meter: {current} h · due at {due} h'**
  String equipmentServiceDueHours(String current, String due);

  /// No description provided for @equipmentServiceDueDate.
  ///
  /// In en, this message translates to:
  /// **'Due since {date}'**
  String equipmentServiceDueDate(String date);

  /// No description provided for @opsFieldEquipmentId.
  ///
  /// In en, this message translates to:
  /// **'Equipment or facility'**
  String get opsFieldEquipmentId;

  /// No description provided for @opsFieldEngineHours.
  ///
  /// In en, this message translates to:
  /// **'Hour meter reading'**
  String get opsFieldEngineHours;

  /// No description provided for @opsFieldFuelLitres.
  ///
  /// In en, this message translates to:
  /// **'Fuel added (L)'**
  String get opsFieldFuelLitres;

  /// No description provided for @opsFieldDescription.
  ///
  /// In en, this message translates to:
  /// **'What was done or seen'**
  String get opsFieldDescription;

  /// No description provided for @opsFieldBackInService.
  ///
  /// In en, this message translates to:
  /// **'Back in service'**
  String get opsFieldBackInService;

  /// No description provided for @opsOptBreakdown.
  ///
  /// In en, this message translates to:
  /// **'Breakdown'**
  String get opsOptBreakdown;

  /// No description provided for @opsOptRepair.
  ///
  /// In en, this message translates to:
  /// **'Repair'**
  String get opsOptRepair;

  /// No description provided for @actionFarmMap.
  ///
  /// In en, this message translates to:
  /// **'Farm Map'**
  String get actionFarmMap;

  /// No description provided for @actionScan.
  ///
  /// In en, this message translates to:
  /// **'Scan QR Label'**
  String get actionScan;

  /// No description provided for @mapEmpty.
  ///
  /// In en, this message translates to:
  /// **'No farm map yet. Connect once to download it.'**
  String get mapEmpty;

  /// No description provided for @mapMyLocation.
  ///
  /// In en, this message translates to:
  /// **'My location'**
  String get mapMyLocation;

  /// No description provided for @mapArea.
  ///
  /// In en, this message translates to:
  /// **'{hectares} ha'**
  String mapArea(String hectares);

  /// No description provided for @scanNotBumi.
  ///
  /// In en, this message translates to:
  /// **'Not a Bumi label.'**
  String get scanNotBumi;

  /// No description provided for @scanUnknown.
  ///
  /// In en, this message translates to:
  /// **'Not found on this farm. Sync and try again.'**
  String get scanUnknown;

  /// No description provided for @scanNoCamera.
  ///
  /// In en, this message translates to:
  /// **'Camera unavailable. Allow camera access.'**
  String get scanNoCamera;

  /// No description provided for @scanManureLot.
  ///
  /// In en, this message translates to:
  /// **'Manure lot'**
  String get scanManureLot;

  /// No description provided for @scanLotHeld.
  ///
  /// In en, this message translates to:
  /// **'On hold'**
  String get scanLotHeld;

  /// No description provided for @scanCopyId.
  ///
  /// In en, this message translates to:
  /// **'Copy ID'**
  String get scanCopyId;

  /// No description provided for @compareSent.
  ///
  /// In en, this message translates to:
  /// **'You sent'**
  String get compareSent;

  /// No description provided for @compareServer.
  ///
  /// In en, this message translates to:
  /// **'On the server now'**
  String get compareServer;

  /// No description provided for @compareNothing.
  ///
  /// In en, this message translates to:
  /// **'No current details available.'**
  String get compareNothing;

  /// No description provided for @compareHold.
  ///
  /// In en, this message translates to:
  /// **'Hold'**
  String get compareHold;

  /// No description provided for @compareQuarantine.
  ///
  /// In en, this message translates to:
  /// **'Quarantine'**
  String get compareQuarantine;

  /// No description provided for @compareWithdrawal.
  ///
  /// In en, this message translates to:
  /// **'Withdrawal until {date}'**
  String compareWithdrawal(String date);

  /// No description provided for @stockSearch.
  ///
  /// In en, this message translates to:
  /// **'Search code or name'**
  String get stockSearch;

  /// No description provided for @stockEmpty.
  ///
  /// In en, this message translates to:
  /// **'No stock downloaded yet.'**
  String get stockEmpty;

  /// No description provided for @stockBalance.
  ///
  /// In en, this message translates to:
  /// **'Available: {available} {uom} · On hand: {onHand} {uom}'**
  String stockBalance(String available, String onHand, String uom);

  /// No description provided for @stockExpired.
  ///
  /// In en, this message translates to:
  /// **'Expired: {qty} {uom}'**
  String stockExpired(String qty, String uom);

  /// No description provided for @stockQueued.
  ///
  /// In en, this message translates to:
  /// **'Waiting to send: {qty} {uom}'**
  String stockQueued(String qty, String uom);

  /// No description provided for @stockItem.
  ///
  /// In en, this message translates to:
  /// **'Item'**
  String get stockItem;

  /// No description provided for @stockUsedFor.
  ///
  /// In en, this message translates to:
  /// **'Used for'**
  String get stockUsedFor;

  /// No description provided for @stockTarget.
  ///
  /// In en, this message translates to:
  /// **'Which one'**
  String get stockTarget;

  /// No description provided for @stockWorkOrder.
  ///
  /// In en, this message translates to:
  /// **'Work order'**
  String get stockWorkOrder;

  /// No description provided for @stockOverAvailable.
  ///
  /// In en, this message translates to:
  /// **'More than the last known available stock. The server may refuse it.'**
  String get stockOverAvailable;

  /// No description provided for @stockNoAccess.
  ///
  /// In en, this message translates to:
  /// **'You do not have access to record stock usage.'**
  String get stockNoAccess;

  /// No description provided for @stockUnconfirmed.
  ///
  /// In en, this message translates to:
  /// **'No answer from the server. Check the stock balance before entering this again, then discard it.'**
  String get stockUnconfirmed;

  /// No description provided for @menuTooltip.
  ///
  /// In en, this message translates to:
  /// **'Menu'**
  String get menuTooltip;

  /// No description provided for @seeAll.
  ///
  /// In en, this message translates to:
  /// **'See all'**
  String get seeAll;

  /// No description provided for @loginHeadline.
  ///
  /// In en, this message translates to:
  /// **'Plan the estate.\nRecord the field.\nTrace every batch.'**
  String get loginHeadline;

  /// No description provided for @navMap.
  ///
  /// In en, this message translates to:
  /// **'Map'**
  String get navMap;

  /// No description provided for @navProfile.
  ///
  /// In en, this message translates to:
  /// **'Profile'**
  String get navProfile;

  /// No description provided for @syncSyncedJustNow.
  ///
  /// In en, this message translates to:
  /// **'Synced just now'**
  String get syncSyncedJustNow;

  /// No description provided for @syncSyncedMinutes.
  ///
  /// In en, this message translates to:
  /// **'Synced {minutes}m ago'**
  String syncSyncedMinutes(int minutes);

  /// No description provided for @syncSyncedHours.
  ///
  /// In en, this message translates to:
  /// **'Synced {hours}h ago'**
  String syncSyncedHours(int hours);

  /// No description provided for @syncOfflineQueued.
  ///
  /// In en, this message translates to:
  /// **'Offline · {count} queued'**
  String syncOfflineQueued(int count);

  /// No description provided for @syncFailedTapRetry.
  ///
  /// In en, this message translates to:
  /// **'Sync failed · Tap to retry'**
  String get syncFailedTapRetry;

  /// No description provided for @syncNeverSynced.
  ///
  /// In en, this message translates to:
  /// **'Not synced yet'**
  String get syncNeverSynced;

  /// No description provided for @syncQueuePendingSection.
  ///
  /// In en, this message translates to:
  /// **'Pending Outbound Records'**
  String get syncQueuePendingSection;

  /// No description provided for @syncQueueConflictsSection.
  ///
  /// In en, this message translates to:
  /// **'Conflicts & Needs Review'**
  String get syncQueueConflictsSection;

  /// No description provided for @syncQueuePhotosSection.
  ///
  /// In en, this message translates to:
  /// **'Photo Uploads'**
  String get syncQueuePhotosSection;

  /// No description provided for @syncQueueEmpty.
  ///
  /// In en, this message translates to:
  /// **'All records and photos are synced.'**
  String get syncQueueEmpty;

  /// No description provided for @syncStatusLabel.
  ///
  /// In en, this message translates to:
  /// **'Sync Status'**
  String get syncStatusLabel;

  /// No description provided for @syncRetryHint.
  ///
  /// In en, this message translates to:
  /// **'Retries automatically when back online.'**
  String get syncRetryHint;

  /// No description provided for @enumTelemetryStale.
  ///
  /// In en, this message translates to:
  /// **'Stale Telemetry'**
  String get enumTelemetryStale;

  /// No description provided for @enumDataIncomplete.
  ///
  /// In en, this message translates to:
  /// **'Incomplete Data'**
  String get enumDataIncomplete;

  /// No description provided for @enumWaterStress.
  ///
  /// In en, this message translates to:
  /// **'Water Stress'**
  String get enumWaterStress;

  /// No description provided for @enumHeatStress.
  ///
  /// In en, this message translates to:
  /// **'Heat Stress'**
  String get enumHeatStress;

  /// No description provided for @enumOpeningStale.
  ///
  /// In en, this message translates to:
  /// **'Stale Opening Storage'**
  String get enumOpeningStale;

  /// No description provided for @enumBelowWiltingPoint.
  ///
  /// In en, this message translates to:
  /// **'Below Wilting Point'**
  String get enumBelowWiltingPoint;

  /// No description provided for @enumWaterloggingRisk.
  ///
  /// In en, this message translates to:
  /// **'Waterlogging Risk'**
  String get enumWaterloggingRisk;

  /// No description provided for @enumSensorDrift.
  ///
  /// In en, this message translates to:
  /// **'Sensor Drift'**
  String get enumSensorDrift;

  /// No description provided for @enumSensorBiasSuspect.
  ///
  /// In en, this message translates to:
  /// **'Sensor Bias Suspect'**
  String get enumSensorBiasSuspect;

  /// No description provided for @enumIrrigationAfterCutoff.
  ///
  /// In en, this message translates to:
  /// **'Irrigation After Cutoff'**
  String get enumIrrigationAfterCutoff;

  /// No description provided for @enumIrrigationDeviatesFromPlan.
  ///
  /// In en, this message translates to:
  /// **'Irrigation Deviates from Plan'**
  String get enumIrrigationDeviatesFromPlan;

  /// No description provided for @enumRecalcWindowExceeded.
  ///
  /// In en, this message translates to:
  /// **'Recalculation Window Exceeded'**
  String get enumRecalcWindowExceeded;

  /// No description provided for @enumFertilizerExpiry.
  ///
  /// In en, this message translates to:
  /// **'Fertilizer Near Expiry'**
  String get enumFertilizerExpiry;

  /// No description provided for @enumFertilizerLeachLoss.
  ///
  /// In en, this message translates to:
  /// **'Fertilizer Leaching Loss'**
  String get enumFertilizerLeachLoss;

  /// No description provided for @enumNutrientDeficit.
  ///
  /// In en, this message translates to:
  /// **'Soil Nutrient Deficit'**
  String get enumNutrientDeficit;

  /// No description provided for @enumNutrientPlanShort.
  ///
  /// In en, this message translates to:
  /// **'Fertilizer Plan Short'**
  String get enumNutrientPlanShort;

  /// No description provided for @enumUnallocatedFertilizerCredit.
  ///
  /// In en, this message translates to:
  /// **'Unallocated Fertilizer Credit'**
  String get enumUnallocatedFertilizerCredit;

  /// No description provided for @enumWaterLow.
  ///
  /// In en, this message translates to:
  /// **'Low Water'**
  String get enumWaterLow;

  /// No description provided for @enumFlowMeter.
  ///
  /// In en, this message translates to:
  /// **'Flow Meter'**
  String get enumFlowMeter;

  /// No description provided for @enumRainGauge.
  ///
  /// In en, this message translates to:
  /// **'Rain Gauge'**
  String get enumRainGauge;

  /// No description provided for @enumSoilProbe.
  ///
  /// In en, this message translates to:
  /// **'Soil Probe'**
  String get enumSoilProbe;

  /// No description provided for @enumWeatherStation.
  ///
  /// In en, this message translates to:
  /// **'Weather Station'**
  String get enumWeatherStation;

  /// No description provided for @enumOilPalm.
  ///
  /// In en, this message translates to:
  /// **'Oil Palm'**
  String get enumOilPalm;

  /// No description provided for @enumCorn.
  ///
  /// In en, this message translates to:
  /// **'Corn'**
  String get enumCorn;

  /// No description provided for @enumNapierGrass.
  ///
  /// In en, this message translates to:
  /// **'Napier Grass'**
  String get enumNapierGrass;

  /// No description provided for @enumClay.
  ///
  /// In en, this message translates to:
  /// **'Clay'**
  String get enumClay;

  /// No description provided for @enumLoam.
  ///
  /// In en, this message translates to:
  /// **'Loam'**
  String get enumLoam;

  /// No description provided for @enumSandy.
  ///
  /// In en, this message translates to:
  /// **'Sandy'**
  String get enumSandy;

  /// No description provided for @enumManual.
  ///
  /// In en, this message translates to:
  /// **'Manual'**
  String get enumManual;

  /// No description provided for @enumWeatherApi.
  ///
  /// In en, this message translates to:
  /// **'Weather API'**
  String get enumWeatherApi;

  /// No description provided for @enumSimulated.
  ///
  /// In en, this message translates to:
  /// **'Simulated'**
  String get enumSimulated;

  /// No description provided for @enumIotSensor.
  ///
  /// In en, this message translates to:
  /// **'IoT Sensor'**
  String get enumIotSensor;

  /// No description provided for @enumImported.
  ///
  /// In en, this message translates to:
  /// **'Imported'**
  String get enumImported;

  /// No description provided for @enumCarriedForward.
  ///
  /// In en, this message translates to:
  /// **'Carried Forward'**
  String get enumCarriedForward;

  /// No description provided for @enumOk.
  ///
  /// In en, this message translates to:
  /// **'Healthy'**
  String get enumOk;

  /// No description provided for @enumStress.
  ///
  /// In en, this message translates to:
  /// **'Attention'**
  String get enumStress;

  /// No description provided for @homeQuickCapture.
  ///
  /// In en, this message translates to:
  /// **'Quick Capture'**
  String get homeQuickCapture;

  /// No description provided for @homeAllTools.
  ///
  /// In en, this message translates to:
  /// **'All Tools'**
  String get homeAllTools;

  /// No description provided for @homeFieldConditions.
  ///
  /// In en, this message translates to:
  /// **'Field Conditions'**
  String get homeFieldConditions;

  /// No description provided for @homeWeatherNotRecorded.
  ///
  /// In en, this message translates to:
  /// **'No weather reading recorded today'**
  String get homeWeatherNotRecorded;

  /// No description provided for @homeAssignedZones.
  ///
  /// In en, this message translates to:
  /// **'My Assigned Zones'**
  String get homeAssignedZones;

  /// No description provided for @homeMyHerds.
  ///
  /// In en, this message translates to:
  /// **'Herds & Flocks'**
  String get homeMyHerds;

  /// No description provided for @homeZoneHealthy.
  ///
  /// In en, this message translates to:
  /// **'Healthy'**
  String get homeZoneHealthy;

  /// No description provided for @homeZoneAttention.
  ///
  /// In en, this message translates to:
  /// **'Attention'**
  String get homeZoneAttention;

  /// No description provided for @homeZoneCritical.
  ///
  /// In en, this message translates to:
  /// **'Critical'**
  String get homeZoneCritical;

  /// No description provided for @homeZoneOpenAlerts.
  ///
  /// In en, this message translates to:
  /// **'{count} open alert(s)'**
  String homeZoneOpenAlerts(int count);

  /// No description provided for @homeZoneActionsTitle.
  ///
  /// In en, this message translates to:
  /// **'Zone Actions'**
  String get homeZoneActionsTitle;

  /// No description provided for @homeViewOnMap.
  ///
  /// In en, this message translates to:
  /// **'View on Map'**
  String get homeViewOnMap;

  /// No description provided for @homeNoZones.
  ///
  /// In en, this message translates to:
  /// **'No zones cached yet.'**
  String get homeNoZones;

  /// No description provided for @mapSearchHint.
  ///
  /// In en, this message translates to:
  /// **'Search fields, code, crop'**
  String get mapSearchHint;

  /// No description provided for @mapBasemapTitle.
  ///
  /// In en, this message translates to:
  /// **'Basemap & Layers'**
  String get mapBasemapTitle;

  /// No description provided for @mapBasemapSatellite.
  ///
  /// In en, this message translates to:
  /// **'Satellite'**
  String get mapBasemapSatellite;

  /// No description provided for @mapBasemapStreet.
  ///
  /// In en, this message translates to:
  /// **'Street'**
  String get mapBasemapStreet;

  /// No description provided for @mapBasemapTopo.
  ///
  /// In en, this message translates to:
  /// **'Topo'**
  String get mapBasemapTopo;

  /// No description provided for @mapBasemapOffline.
  ///
  /// In en, this message translates to:
  /// **'Offline'**
  String get mapBasemapOffline;

  /// No description provided for @mapLayerZones.
  ///
  /// In en, this message translates to:
  /// **'Zones'**
  String get mapLayerZones;

  /// No description provided for @mapLayerBlocks.
  ///
  /// In en, this message translates to:
  /// **'Blocks'**
  String get mapLayerBlocks;

  /// No description provided for @mapLayerAssets.
  ///
  /// In en, this message translates to:
  /// **'Assets & Sensors'**
  String get mapLayerAssets;

  /// No description provided for @mapFitBounds.
  ///
  /// In en, this message translates to:
  /// **'Fit farm bounds'**
  String get mapFitBounds;

  /// No description provided for @mapLayersTooltip.
  ///
  /// In en, this message translates to:
  /// **'Layers & basemap'**
  String get mapLayersTooltip;

  /// No description provided for @mapZonesCount.
  ///
  /// In en, this message translates to:
  /// **'{count} feature(s)'**
  String mapZonesCount(int count);

  /// No description provided for @mapDetailArea.
  ///
  /// In en, this message translates to:
  /// **'Area'**
  String get mapDetailArea;

  /// No description provided for @mapDetailAlerts.
  ///
  /// In en, this message translates to:
  /// **'Open Alerts'**
  String get mapDetailAlerts;

  /// No description provided for @mapDetailType.
  ///
  /// In en, this message translates to:
  /// **'Type'**
  String get mapDetailType;

  /// No description provided for @mapViewTasks.
  ///
  /// In en, this message translates to:
  /// **'View Tasks'**
  String get mapViewTasks;

  /// No description provided for @mapBackToList.
  ///
  /// In en, this message translates to:
  /// **'Back to list'**
  String get mapBackToList;

  /// No description provided for @mapNoMatches.
  ///
  /// In en, this message translates to:
  /// **'No matching zones or assets.'**
  String get mapNoMatches;

  /// No description provided for @mapSubjectZone.
  ///
  /// In en, this message translates to:
  /// **'Zone'**
  String get mapSubjectZone;

  /// No description provided for @mapSubjectBlock.
  ///
  /// In en, this message translates to:
  /// **'Block'**
  String get mapSubjectBlock;

  /// No description provided for @mapSubjectFarm.
  ///
  /// In en, this message translates to:
  /// **'Farm'**
  String get mapSubjectFarm;

  /// No description provided for @mapSubjectAsset.
  ///
  /// In en, this message translates to:
  /// **'Asset'**
  String get mapSubjectAsset;

  /// No description provided for @alertsFilterAll.
  ///
  /// In en, this message translates to:
  /// **'All'**
  String get alertsFilterAll;

  /// No description provided for @alertsFilterCritical.
  ///
  /// In en, this message translates to:
  /// **'Critical'**
  String get alertsFilterCritical;

  /// No description provided for @alertsFilterWarning.
  ///
  /// In en, this message translates to:
  /// **'Warning'**
  String get alertsFilterWarning;

  /// No description provided for @alertsFilterOpen.
  ///
  /// In en, this message translates to:
  /// **'Open'**
  String get alertsFilterOpen;

  /// No description provided for @alertsFarmWide.
  ///
  /// In en, this message translates to:
  /// **'Farm-wide'**
  String get alertsFarmWide;

  /// No description provided for @alertsOccurrences.
  ///
  /// In en, this message translates to:
  /// **'×{count}'**
  String alertsOccurrences(int count);

  /// No description provided for @alertsReportIssueAction.
  ///
  /// In en, this message translates to:
  /// **'Report Issue'**
  String get alertsReportIssueAction;

  /// No description provided for @alertsOfflineActionHint.
  ///
  /// In en, this message translates to:
  /// **'Connect online to acknowledge or resolve alerts.'**
  String get alertsOfflineActionHint;

  /// No description provided for @alertsLastSeen.
  ///
  /// In en, this message translates to:
  /// **'Last seen {date}'**
  String alertsLastSeen(String date);

  /// No description provided for @irrigationActualBanner.
  ///
  /// In en, this message translates to:
  /// **'Actual Execution — logs water physically applied to this zone.'**
  String get irrigationActualBanner;

  /// No description provided for @irrigationPlanBanner.
  ///
  /// In en, this message translates to:
  /// **'Advisory Schedule — planned irrigation target, separate from actual execution.'**
  String get irrigationPlanBanner;

  /// No description provided for @numericStatusRecorded.
  ///
  /// In en, this message translates to:
  /// **'Recorded'**
  String get numericStatusRecorded;

  /// No description provided for @numericStatusMissing.
  ///
  /// In en, this message translates to:
  /// **'Not recorded'**
  String get numericStatusMissing;

  /// No description provided for @numericObservedZeroHint.
  ///
  /// In en, this message translates to:
  /// **'0 is recorded as observed zero.'**
  String get numericObservedZeroHint;

  /// No description provided for @numericQualityLabel.
  ///
  /// In en, this message translates to:
  /// **'Quality'**
  String get numericQualityLabel;

  /// No description provided for @numericSourceManual.
  ///
  /// In en, this message translates to:
  /// **'Manual'**
  String get numericSourceManual;

  /// No description provided for @stockAppendOnlyNotice.
  ///
  /// In en, this message translates to:
  /// **'Consumption is queued as an append-only intent. The warehouse ledger updates on sync.'**
  String get stockAppendOnlyNotice;

  /// No description provided for @workQuickConsume.
  ///
  /// In en, this message translates to:
  /// **'Log Consumption'**
  String get workQuickConsume;

  /// No description provided for @workRequiredTag.
  ///
  /// In en, this message translates to:
  /// **'Required'**
  String get workRequiredTag;

  /// No description provided for @photoUploadingBadge.
  ///
  /// In en, this message translates to:
  /// **'Queued upload'**
  String get photoUploadingBadge;

  /// No description provided for @photoRejectedBadge.
  ///
  /// In en, this message translates to:
  /// **'Upload failed'**
  String get photoRejectedBadge;

  /// No description provided for @lossPhotoHint.
  ///
  /// In en, this message translates to:
  /// **'A large loss needs a photo and a supervisor\'s sign-off. Add a photo if you can. You can save without one.'**
  String get lossPhotoHint;

  /// No description provided for @lossPhotoNotSaved.
  ///
  /// In en, this message translates to:
  /// **'Saved, but the photo could not be saved.'**
  String get lossPhotoNotSaved;

  /// No description provided for @photoRemove.
  ///
  /// In en, this message translates to:
  /// **'Remove photo'**
  String get photoRemove;

  /// No description provided for @reportGpsCoords.
  ///
  /// In en, this message translates to:
  /// **'{lat}, {lon} (±{accuracy} m)'**
  String reportGpsCoords(String lat, String lon, int accuracy);

  /// No description provided for @reportAttachGpsHint.
  ///
  /// In en, this message translates to:
  /// **'Location is only captured when you tap this button.'**
  String get reportAttachGpsHint;

  /// No description provided for @tasksFilterAll.
  ///
  /// In en, this message translates to:
  /// **'All'**
  String get tasksFilterAll;

  /// No description provided for @tasksFilterOpen.
  ///
  /// In en, this message translates to:
  /// **'Open'**
  String get tasksFilterOpen;

  /// No description provided for @tasksFilterOverdue.
  ///
  /// In en, this message translates to:
  /// **'Overdue'**
  String get tasksFilterOverdue;

  /// No description provided for @tasksFilterDone.
  ///
  /// In en, this message translates to:
  /// **'Done'**
  String get tasksFilterDone;

  /// No description provided for @scanHint.
  ///
  /// In en, this message translates to:
  /// **'Point camera at a Bumi QR label'**
  String get scanHint;

  /// No description provided for @scanHintWithNfc.
  ///
  /// In en, this message translates to:
  /// **'Point camera at a Bumi QR label or tap an NFC tag'**
  String get scanHintWithNfc;

  /// No description provided for @scanNfcReady.
  ///
  /// In en, this message translates to:
  /// **'NFC ready'**
  String get scanNfcReady;

  /// No description provided for @profileTitle.
  ///
  /// In en, this message translates to:
  /// **'Profile & Sync'**
  String get profileTitle;

  /// No description provided for @profileAccountSection.
  ///
  /// In en, this message translates to:
  /// **'Account & Active Farm'**
  String get profileAccountSection;

  /// No description provided for @profileSyncSection.
  ///
  /// In en, this message translates to:
  /// **'Sync Queue'**
  String get profileSyncSection;

  /// No description provided for @profilePreferencesSection.
  ///
  /// In en, this message translates to:
  /// **'Preferences'**
  String get profilePreferencesSection;

  /// No description provided for @profileOfflineStorageSection.
  ///
  /// In en, this message translates to:
  /// **'Offline Storage'**
  String get profileOfflineStorageSection;

  /// No description provided for @profileLanguageLabel.
  ///
  /// In en, this message translates to:
  /// **'Language'**
  String get profileLanguageLabel;

  /// No description provided for @profileCachedZones.
  ///
  /// In en, this message translates to:
  /// **'Zones'**
  String get profileCachedZones;

  /// No description provided for @profileCachedTasks.
  ///
  /// In en, this message translates to:
  /// **'Tasks'**
  String get profileCachedTasks;

  /// No description provided for @profileCachedStock.
  ///
  /// In en, this message translates to:
  /// **'Stock Items'**
  String get profileCachedStock;

  /// No description provided for @profileCachedEquipment.
  ///
  /// In en, this message translates to:
  /// **'Equipment'**
  String get profileCachedEquipment;

  /// No description provided for @profilePendingPhotos.
  ///
  /// In en, this message translates to:
  /// **'Pending Photos'**
  String get profilePendingPhotos;

  /// No description provided for @profileOfflinePinReady.
  ///
  /// In en, this message translates to:
  /// **'Offline shift PIN ready'**
  String get profileOfflinePinReady;

  /// No description provided for @profileOfflinePinNotSet.
  ///
  /// In en, this message translates to:
  /// **'Offline shift PIN not set'**
  String get profileOfflinePinNotSet;

  /// No description provided for @profileShiftOfflineBadge.
  ///
  /// In en, this message translates to:
  /// **'Offline PIN shift'**
  String get profileShiftOfflineBadge;

  /// No description provided for @profileShiftOnlineBadge.
  ///
  /// In en, this message translates to:
  /// **'Online session'**
  String get profileShiftOnlineBadge;

  /// No description provided for @profileUserId.
  ///
  /// In en, this message translates to:
  /// **'User ID'**
  String get profileUserId;

  /// No description provided for @profilePasswordShow.
  ///
  /// In en, this message translates to:
  /// **'Show password'**
  String get profilePasswordShow;

  /// No description provided for @profilePasswordHide.
  ///
  /// In en, this message translates to:
  /// **'Hide password'**
  String get profilePasswordHide;

  /// No description provided for @fileSizeKb.
  ///
  /// In en, this message translates to:
  /// **'{kb} KB'**
  String fileSizeKb(int kb);

  /// No description provided for @sensorsTitle.
  ///
  /// In en, this message translates to:
  /// **'Sensors'**
  String get sensorsTitle;

  /// No description provided for @actionSensors.
  ///
  /// In en, this message translates to:
  /// **'Sensors'**
  String get actionSensors;

  /// No description provided for @sensorsEmpty.
  ///
  /// In en, this message translates to:
  /// **'No sensors or places yet'**
  String get sensorsEmpty;

  /// No description provided for @sensorsLoadFailed.
  ///
  /// In en, this message translates to:
  /// **'Could not load sensors.'**
  String get sensorsLoadFailed;

  /// No description provided for @sensorRetry.
  ///
  /// In en, this message translates to:
  /// **'Try again'**
  String get sensorRetry;

  /// No description provided for @sensorsNothingSaved.
  ///
  /// In en, this message translates to:
  /// **'Offline. Nothing saved yet: open this once with a connection.'**
  String get sensorsNothingSaved;

  /// No description provided for @sensorNone.
  ///
  /// In en, this message translates to:
  /// **'No sensor'**
  String get sensorNone;

  /// No description provided for @sensorNoData.
  ///
  /// In en, this message translates to:
  /// **'No recent data'**
  String get sensorNoData;

  /// No description provided for @sensorLevelOk.
  ///
  /// In en, this message translates to:
  /// **'OK'**
  String get sensorLevelOk;

  /// No description provided for @sensorLevelWarning.
  ///
  /// In en, this message translates to:
  /// **'Warning'**
  String get sensorLevelWarning;

  /// No description provided for @sensorLevelCritical.
  ///
  /// In en, this message translates to:
  /// **'Critical'**
  String get sensorLevelCritical;

  /// No description provided for @sensorGroupTanks.
  ///
  /// In en, this message translates to:
  /// **'Tanks'**
  String get sensorGroupTanks;

  /// No description provided for @sensorGroupColdRooms.
  ///
  /// In en, this message translates to:
  /// **'Cold rooms'**
  String get sensorGroupColdRooms;

  /// No description provided for @sensorGroupPens.
  ///
  /// In en, this message translates to:
  /// **'Animal pens'**
  String get sensorGroupPens;

  /// No description provided for @sensorGroupWarehouses.
  ///
  /// In en, this message translates to:
  /// **'Warehouses'**
  String get sensorGroupWarehouses;

  /// No description provided for @sensorGroupPumps.
  ///
  /// In en, this message translates to:
  /// **'Pumps'**
  String get sensorGroupPumps;

  /// No description provided for @sensorGroupFields.
  ///
  /// In en, this message translates to:
  /// **'Fields'**
  String get sensorGroupFields;

  /// No description provided for @sensorGroupWaterLines.
  ///
  /// In en, this message translates to:
  /// **'Water lines'**
  String get sensorGroupWaterLines;

  /// No description provided for @sensorOpen.
  ///
  /// In en, this message translates to:
  /// **'Open'**
  String get sensorOpen;

  /// No description provided for @sensorClosed.
  ///
  /// In en, this message translates to:
  /// **'Closed'**
  String get sensorClosed;

  /// No description provided for @sensorOn.
  ///
  /// In en, this message translates to:
  /// **'On'**
  String get sensorOn;

  /// No description provided for @sensorOff.
  ///
  /// In en, this message translates to:
  /// **'Off'**
  String get sensorOff;

  /// No description provided for @sensorUnitEggs.
  ///
  /// In en, this message translates to:
  /// **'eggs'**
  String get sensorUnitEggs;

  /// No description provided for @sensorCo2.
  ///
  /// In en, this message translates to:
  /// **'CO₂'**
  String get sensorCo2;

  /// No description provided for @sensorDoor.
  ///
  /// In en, this message translates to:
  /// **'Door'**
  String get sensorDoor;

  /// No description provided for @sensorEggs.
  ///
  /// In en, this message translates to:
  /// **'Eggs'**
  String get sensorEggs;

  /// No description provided for @sensorFill.
  ///
  /// In en, this message translates to:
  /// **'Fill level'**
  String get sensorFill;

  /// No description provided for @sensorFlow.
  ///
  /// In en, this message translates to:
  /// **'Flow'**
  String get sensorFlow;

  /// No description provided for @sensorFuelLevel.
  ///
  /// In en, this message translates to:
  /// **'Fuel level'**
  String get sensorFuelLevel;

  /// No description provided for @sensorRainGauge.
  ///
  /// In en, this message translates to:
  /// **'Rain (gauge)'**
  String get sensorRainGauge;

  /// No description provided for @sensorLastWeight.
  ///
  /// In en, this message translates to:
  /// **'Last weight'**
  String get sensorLastWeight;

  /// No description provided for @sensorLeafWetness.
  ///
  /// In en, this message translates to:
  /// **'Leaf wetness'**
  String get sensorLeafWetness;

  /// No description provided for @sensorWaterLevel.
  ///
  /// In en, this message translates to:
  /// **'Water level'**
  String get sensorWaterLevel;

  /// No description provided for @sensorMotorTemp.
  ///
  /// In en, this message translates to:
  /// **'Motor temperature'**
  String get sensorMotorTemp;

  /// No description provided for @sensorAmmonia.
  ///
  /// In en, this message translates to:
  /// **'Ammonia'**
  String get sensorAmmonia;

  /// No description provided for @sensorPower.
  ///
  /// In en, this message translates to:
  /// **'Power'**
  String get sensorPower;

  /// No description provided for @sensorPressure.
  ///
  /// In en, this message translates to:
  /// **'Pressure'**
  String get sensorPressure;

  /// No description provided for @sensorRain.
  ///
  /// In en, this message translates to:
  /// **'Rain'**
  String get sensorRain;

  /// No description provided for @sensorHumidity.
  ///
  /// In en, this message translates to:
  /// **'Humidity'**
  String get sensorHumidity;

  /// No description provided for @sensorPumpRunning.
  ///
  /// In en, this message translates to:
  /// **'Pump'**
  String get sensorPumpRunning;

  /// No description provided for @sensorSoilEc.
  ///
  /// In en, this message translates to:
  /// **'Soil salinity (EC)'**
  String get sensorSoilEc;

  /// No description provided for @sensorSoilMoisture.
  ///
  /// In en, this message translates to:
  /// **'Soil moisture'**
  String get sensorSoilMoisture;

  /// No description provided for @sensorSunlight.
  ///
  /// In en, this message translates to:
  /// **'Sunlight'**
  String get sensorSunlight;

  /// No description provided for @sensorTemperature.
  ///
  /// In en, this message translates to:
  /// **'Temperature'**
  String get sensorTemperature;

  /// No description provided for @sensorVibration.
  ///
  /// In en, this message translates to:
  /// **'Vibration'**
  String get sensorVibration;

  /// No description provided for @sensorWaterUsed.
  ///
  /// In en, this message translates to:
  /// **'Water used'**
  String get sensorWaterUsed;

  /// No description provided for @sensorWaterEc.
  ///
  /// In en, this message translates to:
  /// **'Water salinity (EC)'**
  String get sensorWaterEc;

  /// No description provided for @sensorWaterPh.
  ///
  /// In en, this message translates to:
  /// **'Water pH'**
  String get sensorWaterPh;

  /// No description provided for @sensorWaterTemp.
  ///
  /// In en, this message translates to:
  /// **'Water temperature'**
  String get sensorWaterTemp;

  /// No description provided for @sensorWindDirection.
  ///
  /// In en, this message translates to:
  /// **'Wind direction'**
  String get sensorWindDirection;

  /// No description provided for @sensorWindSpeed.
  ///
  /// In en, this message translates to:
  /// **'Wind speed'**
  String get sensorWindSpeed;

  /// No description provided for @sensorsOfflineSaved.
  ///
  /// In en, this message translates to:
  /// **'Offline. Saved {time}'**
  String sensorsOfflineSaved(String time);

  /// No description provided for @sensorToday.
  ///
  /// In en, this message translates to:
  /// **'{value} today'**
  String sensorToday(String value);

  /// No description provided for @sensorMinutesAgo.
  ///
  /// In en, this message translates to:
  /// **'{n} min ago'**
  String sensorMinutesAgo(int n);

  /// No description provided for @sensorHoursAgo.
  ///
  /// In en, this message translates to:
  /// **'{n} h ago'**
  String sensorHoursAgo(int n);

  /// No description provided for @sensorDaysAgo.
  ///
  /// In en, this message translates to:
  /// **'{n} d ago'**
  String sensorDaysAgo(int n);

  /// No description provided for @sensorRange24h.
  ///
  /// In en, this message translates to:
  /// **'24 h'**
  String get sensorRange24h;

  /// No description provided for @sensorRange7d.
  ///
  /// In en, this message translates to:
  /// **'7 days'**
  String get sensorRange7d;

  /// No description provided for @sensorRange30d.
  ///
  /// In en, this message translates to:
  /// **'30 days'**
  String get sensorRange30d;

  /// No description provided for @sensorNoRange.
  ///
  /// In en, this message translates to:
  /// **'No data for this period'**
  String get sensorNoRange;

  /// No description provided for @sensorMinutesOn.
  ///
  /// In en, this message translates to:
  /// **'minutes on'**
  String get sensorMinutesOn;

  /// No description provided for @sensorChartOffline.
  ///
  /// In en, this message translates to:
  /// **'Charts need a connection.'**
  String get sensorChartOffline;

  /// No description provided for @sensorSignInAgain.
  ///
  /// In en, this message translates to:
  /// **'Your sign-in has expired. Sign in again.'**
  String get sensorSignInAgain;

  /// No description provided for @weatherTitle.
  ///
  /// In en, this message translates to:
  /// **'Weather forecast'**
  String get weatherTitle;

  /// No description provided for @weatherBadge.
  ///
  /// In en, this message translates to:
  /// **'Forecast · Open-Meteo'**
  String get weatherBadge;

  /// No description provided for @weatherNoLocation.
  ///
  /// In en, this message translates to:
  /// **'Location not set'**
  String get weatherNoLocation;

  /// No description provided for @weatherShowWeek.
  ///
  /// In en, this message translates to:
  /// **'Show 7 days'**
  String get weatherShowWeek;

  /// No description provided for @weatherShowLess.
  ///
  /// In en, this message translates to:
  /// **'Show 3 days'**
  String get weatherShowLess;

  /// No description provided for @weatherLastSynced.
  ///
  /// In en, this message translates to:
  /// **'Last synced {time}'**
  String weatherLastSynced(String time);

  /// No description provided for @sprayHeading.
  ///
  /// In en, this message translates to:
  /// **'Spray and fertilizer timing'**
  String get sprayHeading;

  /// No description provided for @sprayGood.
  ///
  /// In en, this message translates to:
  /// **'Good spray window'**
  String get sprayGood;

  /// No description provided for @sprayWind.
  ///
  /// In en, this message translates to:
  /// **'High wind drift risk'**
  String get sprayWind;

  /// No description provided for @sprayRain.
  ///
  /// In en, this message translates to:
  /// **'Rain wash-off risk'**
  String get sprayRain;

  /// No description provided for @sprayNote.
  ///
  /// In en, this message translates to:
  /// **'Advisory, from the daily forecast for today and tomorrow.'**
  String get sprayNote;

  /// No description provided for @sprayNoteHourly.
  ///
  /// In en, this message translates to:
  /// **'Advisory, next 6 hours from hourly forecast.'**
  String get sprayNoteHourly;

  /// No description provided for @themeLabel.
  ///
  /// In en, this message translates to:
  /// **'Theme'**
  String get themeLabel;

  /// No description provided for @themeSystem.
  ///
  /// In en, this message translates to:
  /// **'Auto'**
  String get themeSystem;

  /// No description provided for @themeLight.
  ///
  /// In en, this message translates to:
  /// **'Light'**
  String get themeLight;

  /// No description provided for @themeDark.
  ///
  /// In en, this message translates to:
  /// **'Dark'**
  String get themeDark;

  /// No description provided for @pinNotSet.
  ///
  /// In en, this message translates to:
  /// **'No shift PIN yet. Sign in with email, then set one in Profile.'**
  String get pinNotSet;

  /// No description provided for @pinLockedOut.
  ///
  /// In en, this message translates to:
  /// **'Too many wrong tries. The PIN was removed. Sign in with email.'**
  String get pinLockedOut;

  /// No description provided for @pinUseEmail.
  ///
  /// In en, this message translates to:
  /// **'Sign in with email instead'**
  String get pinUseEmail;

  /// No description provided for @pinSet.
  ///
  /// In en, this message translates to:
  /// **'Set PIN'**
  String get pinSet;

  /// No description provided for @pinChange.
  ///
  /// In en, this message translates to:
  /// **'Change PIN'**
  String get pinChange;

  /// No description provided for @biometricPrompt.
  ///
  /// In en, this message translates to:
  /// **'Unlock your field shift'**
  String get biometricPrompt;

  /// No description provided for @biometricUnlockButton.
  ///
  /// In en, this message translates to:
  /// **'Use fingerprint or face'**
  String get biometricUnlockButton;

  /// No description provided for @biometricToggleTitle.
  ///
  /// In en, this message translates to:
  /// **'Fingerprint or face unlock'**
  String get biometricToggleTitle;

  /// No description provided for @biometricToggleSubtitle.
  ///
  /// In en, this message translates to:
  /// **'Open the offline shift without typing the PIN. The PIN still works.'**
  String get biometricToggleSubtitle;

  /// No description provided for @alertTitleBatteryServiceDue.
  ///
  /// In en, this message translates to:
  /// **'Battery Service Due'**
  String get alertTitleBatteryServiceDue;

  /// No description provided for @alertTitleBelowWiltingPoint.
  ///
  /// In en, this message translates to:
  /// **'Below Wilting Point'**
  String get alertTitleBelowWiltingPoint;

  /// No description provided for @alertTitleCapacityUnchecked.
  ///
  /// In en, this message translates to:
  /// **'Capacity Not Checked'**
  String get alertTitleCapacityUnchecked;

  /// No description provided for @alertTitleCloggedLine.
  ///
  /// In en, this message translates to:
  /// **'Clogged Line'**
  String get alertTitleCloggedLine;

  /// No description provided for @alertTitleCondensationRisk.
  ///
  /// In en, this message translates to:
  /// **'Condensation Risk'**
  String get alertTitleCondensationRisk;

  /// No description provided for @alertTitleCriticalDeficit.
  ///
  /// In en, this message translates to:
  /// **'Critical Water Deficit'**
  String get alertTitleCriticalDeficit;

  /// No description provided for @alertTitleDataIncomplete.
  ///
  /// In en, this message translates to:
  /// **'Incomplete Data'**
  String get alertTitleDataIncomplete;

  /// No description provided for @alertTitleEt0Hargreaves.
  ///
  /// In en, this message translates to:
  /// **'ET0 Estimated'**
  String get alertTitleEt0Hargreaves;

  /// No description provided for @alertTitleFertilizerExpiry.
  ///
  /// In en, this message translates to:
  /// **'Fertilizer near Expiry'**
  String get alertTitleFertilizerExpiry;

  /// No description provided for @alertTitleFertilizerLeachLoss.
  ///
  /// In en, this message translates to:
  /// **'Fertilizer Leaching Loss'**
  String get alertTitleFertilizerLeachLoss;

  /// No description provided for @alertTitleNutrientDeficit.
  ///
  /// In en, this message translates to:
  /// **'Soil Nutrient Deficit'**
  String get alertTitleNutrientDeficit;

  /// No description provided for @alertTitleNutrientPlanShort.
  ///
  /// In en, this message translates to:
  /// **'Fertilizer Plan Short'**
  String get alertTitleNutrientPlanShort;

  /// No description provided for @alertTitleUnallocatedFertilizerCredit.
  ///
  /// In en, this message translates to:
  /// **'Unallocated Fertilizer Credit'**
  String get alertTitleUnallocatedFertilizerCredit;

  /// No description provided for @alertTitleHeatStress.
  ///
  /// In en, this message translates to:
  /// **'Heat Stress'**
  String get alertTitleHeatStress;

  /// No description provided for @alertTitleIrrigationAfterCutoff.
  ///
  /// In en, this message translates to:
  /// **'Irrigation after Cut-off'**
  String get alertTitleIrrigationAfterCutoff;

  /// No description provided for @alertTitleIrrigationDeviatesFromPlan.
  ///
  /// In en, this message translates to:
  /// **'Irrigation Differs from Plan'**
  String get alertTitleIrrigationDeviatesFromPlan;

  /// No description provided for @alertTitleKeSingleKcFallback.
  ///
  /// In en, this message translates to:
  /// **'Single Crop Coefficient Used'**
  String get alertTitleKeSingleKcFallback;

  /// No description provided for @alertTitleLowMoistureWarn.
  ///
  /// In en, this message translates to:
  /// **'Low Soil Moisture'**
  String get alertTitleLowMoistureWarn;

  /// No description provided for @alertTitleMoistureDropAnomaly.
  ///
  /// In en, this message translates to:
  /// **'Unusual Moisture Drop'**
  String get alertTitleMoistureDropAnomaly;

  /// No description provided for @alertTitleOpeningStale.
  ///
  /// In en, this message translates to:
  /// **'Stale Opening Storage'**
  String get alertTitleOpeningStale;

  /// No description provided for @alertTitlePipeBurstLeak.
  ///
  /// In en, this message translates to:
  /// **'Burst Pipe or Leak'**
  String get alertTitlePipeBurstLeak;

  /// No description provided for @alertTitlePowerCapExceeded.
  ///
  /// In en, this message translates to:
  /// **'Power Limit Exceeded'**
  String get alertTitlePowerCapExceeded;

  /// No description provided for @alertTitlePumpCapacityExceeded.
  ///
  /// In en, this message translates to:
  /// **'Pump Capacity Exceeded'**
  String get alertTitlePumpCapacityExceeded;

  /// No description provided for @alertTitleRecalcWindowExceeded.
  ///
  /// In en, this message translates to:
  /// **'Recalculation Window Exceeded'**
  String get alertTitleRecalcWindowExceeded;

  /// No description provided for @alertTitleSalinityLeachingRequired.
  ///
  /// In en, this message translates to:
  /// **'Leaching Required'**
  String get alertTitleSalinityLeachingRequired;

  /// No description provided for @alertTitleSaturationRisk.
  ///
  /// In en, this message translates to:
  /// **'Saturation Risk'**
  String get alertTitleSaturationRisk;

  /// No description provided for @alertTitleSensorBiasSuspect.
  ///
  /// In en, this message translates to:
  /// **'Sensor May be Biased'**
  String get alertTitleSensorBiasSuspect;

  /// No description provided for @alertTitleSensorDrift.
  ///
  /// In en, this message translates to:
  /// **'Sensor Drift'**
  String get alertTitleSensorDrift;

  /// No description provided for @alertTitleSuspectClogOrLeak.
  ///
  /// In en, this message translates to:
  /// **'Possible Clog or Leak'**
  String get alertTitleSuspectClogOrLeak;

  /// No description provided for @alertTitleTelemetryStale.
  ///
  /// In en, this message translates to:
  /// **'Stale Telemetry'**
  String get alertTitleTelemetryStale;

  /// No description provided for @alertTitleVaccinationDue.
  ///
  /// In en, this message translates to:
  /// **'Vaccination due'**
  String get alertTitleVaccinationDue;

  /// No description provided for @alertTitleVetFollowUpDue.
  ///
  /// In en, this message translates to:
  /// **'Vet follow-up due'**
  String get alertTitleVetFollowUpDue;

  /// No description provided for @alertTitleWaterloggingRisk.
  ///
  /// In en, this message translates to:
  /// **'Waterlogging Risk'**
  String get alertTitleWaterloggingRisk;

  /// No description provided for @alertTitleWaterStress.
  ///
  /// In en, this message translates to:
  /// **'Water Stress'**
  String get alertTitleWaterStress;

  /// No description provided for @alertMsgBatteryServiceDue.
  ///
  /// In en, this message translates to:
  /// **'Battery reaches its minimum voltage in about {runwayDays} days; schedule a battery service.'**
  String alertMsgBatteryServiceDue(String runwayDays);

  /// No description provided for @alertMsgBelowWiltingPoint.
  ///
  /// In en, this message translates to:
  /// **'Soil water {closingMm} mm is below wilting point {wiltingPointMm} mm.'**
  String alertMsgBelowWiltingPoint(String closingMm, String wiltingPointMm);

  /// No description provided for @alertMsgCapacityUnchecked.
  ///
  /// In en, this message translates to:
  /// **'Planned irrigation could not be fully checked: {reasons}.'**
  String alertMsgCapacityUnchecked(String reasons);

  /// No description provided for @alertMsgNutrientPlanShort.
  ///
  /// In en, this message translates to:
  /// **'Block {blockCode}, {season}: still short {amounts}. Hold more fertilizer for this block.'**
  String alertMsgNutrientPlanShort(
    String blockCode,
    String season,
    String amounts,
  );

  /// No description provided for @alertMsgLineFault.
  ///
  /// In en, this message translates to:
  /// **'Line {lineCode}: flow is {flow} of expected (pressure against nominal: {pressure}).'**
  String alertMsgLineFault(String lineCode, String flow, String pressure);

  /// No description provided for @alertMsgCondensationRisk.
  ///
  /// In en, this message translates to:
  /// **'{riskHours} h with air temperature within {marginC} °C of the dew point: condensation risk.'**
  String alertMsgCondensationRisk(String riskHours, String marginC);

  /// No description provided for @alertMsgCriticalDeficit.
  ///
  /// In en, this message translates to:
  /// **'Critical water deficit: soil water {closingMm} mm, wilting point {wiltingPointMm} mm, Ks {ks}.'**
  String alertMsgCriticalDeficit(
    String closingMm,
    String wiltingPointMm,
    String ks,
  );

  /// No description provided for @alertMsgDataIncomplete.
  ///
  /// In en, this message translates to:
  /// **'Calculation incomplete, missing: {missing}.'**
  String alertMsgDataIncomplete(String missing);

  /// No description provided for @alertMsgEt0Hargreaves.
  ///
  /// In en, this message translates to:
  /// **'ET0 was missing; it was estimated from temperature (Hargreaves): {et0Mm} mm.'**
  String alertMsgEt0Hargreaves(String et0Mm);

  /// No description provided for @alertMsgFertilizerSoon.
  ///
  /// In en, this message translates to:
  /// **'Fertilizer batch {batchCode} reaches the end of its shelf life on {expiresOn}; stock is still on hand.'**
  String alertMsgFertilizerSoon(String batchCode, String expiresOn);

  /// No description provided for @alertMsgFertilizerPast.
  ///
  /// In en, this message translates to:
  /// **'Fertilizer batch {batchCode} is past its shelf life ({expiresOn}); stock is still on hand.'**
  String alertMsgFertilizerPast(String batchCode, String expiresOn);

  /// No description provided for @alertMsgFertilizerLeachLoss.
  ///
  /// In en, this message translates to:
  /// **'About {nLeachedKgHa} kg/ha of nitrogen leached below the root zone (limit {leachWarnKgHa} kg/ha, drainage {drainageMm} mm).'**
  String alertMsgFertilizerLeachLoss(
    String nLeachedKgHa,
    String leachWarnKgHa,
    String drainageMm,
  );

  /// No description provided for @alertMsgNutrientDeficit.
  ///
  /// In en, this message translates to:
  /// **'Soil nutrient deficit on {nutrients} (closing N/P/K: {nCloseKgHa}/{pCloseKgHa}/{kCloseKgHa} kg/ha).'**
  String alertMsgNutrientDeficit(
    String nutrients,
    String nCloseKgHa,
    String pCloseKgHa,
    String kCloseKgHa,
  );

  /// No description provided for @alertMsgUnallocatedFertilizerCredit.
  ///
  /// In en, this message translates to:
  /// **'A nutrient input (N {nKg} / P {pKg} / K {kKg} kg) went to a block with no active zones and is not counted in any soil balance.'**
  String alertMsgUnallocatedFertilizerCredit(
    String nKg,
    String pKg,
    String kKg,
  );

  /// No description provided for @alertMsgHeatStress.
  ///
  /// In en, this message translates to:
  /// **'Max temperature {tempMaxC} °C is above the crop threshold of {thresholdC} °C.'**
  String alertMsgHeatStress(String tempMaxC, String thresholdC);

  /// No description provided for @alertMsgIrrigationAfterCutoff.
  ///
  /// In en, this message translates to:
  /// **'Irrigation recorded at stage \'{stage}\' where water is cut off; {ignoredMm} mm not counted.'**
  String alertMsgIrrigationAfterCutoff(String stage, String ignoredMm);

  /// No description provided for @alertMsgIrrigationDeviatesFromPlan.
  ///
  /// In en, this message translates to:
  /// **'Actual irrigation {actualMm} mm differs from plan {plannedMm} mm.'**
  String alertMsgIrrigationDeviatesFromPlan(String actualMm, String plannedMm);

  /// No description provided for @alertMsgKeSingleKcFallback.
  ///
  /// In en, this message translates to:
  /// **'Soil evaporation taken from the single crop coefficient: {reason}.'**
  String alertMsgKeSingleKcFallback(String reason);

  /// No description provided for @alertMsgLowMoisture.
  ///
  /// In en, this message translates to:
  /// **'Soil water {closingMm} mm is below the stress threshold {thresholdMm} mm.'**
  String alertMsgLowMoisture(String closingMm, String thresholdMm);

  /// No description provided for @alertMsgMoistureDropAnomaly.
  ///
  /// In en, this message translates to:
  /// **'Soil moisture fell {excessMm} mm more than the water balance explains: check for a leak path or a sensor fault.'**
  String alertMsgMoistureDropAnomaly(String excessMm);

  /// No description provided for @alertMsgOpeningStale.
  ///
  /// In en, this message translates to:
  /// **'Opening storage is {gapDays} day(s) old, above the limit of {limitDays}.'**
  String alertMsgOpeningStale(String gapDays, String limitDays);

  /// No description provided for @alertMsgPowerCapExceeded.
  ///
  /// In en, this message translates to:
  /// **'Planned irrigation needs {need} W from supply {supply} at {window}; the limit is {max} W.'**
  String alertMsgPowerCapExceeded(
    String need,
    String supply,
    String window,
    String max,
  );

  /// No description provided for @alertMsgPumpCapacityExceeded.
  ///
  /// In en, this message translates to:
  /// **'Planned irrigation needs {need} L/min from {pumps} at {window}; the rated flow is {max} L/min.'**
  String alertMsgPumpCapacityExceeded(
    String need,
    String pumps,
    String window,
    String max,
  );

  /// No description provided for @alertMsgRecalcWindowExceeded.
  ///
  /// In en, this message translates to:
  /// **'Late data from {originDate} needs recalculation beyond the {maxCascadeDays}-day window; results from {staleFrom} onward may be stale.'**
  String alertMsgRecalcWindowExceeded(
    String originDate,
    String maxCascadeDays,
    String staleFrom,
  );

  /// No description provided for @alertMsgSalinityLeachingRequired.
  ///
  /// In en, this message translates to:
  /// **'Soil salinity {soilEcDsM} dS/m is above the crop threshold of {ecThresholdDsM} dS/m: leaching is required.'**
  String alertMsgSalinityLeachingRequired(
    String soilEcDsM,
    String ecThresholdDsM,
  );

  /// No description provided for @alertMsgSaturationRisk.
  ///
  /// In en, this message translates to:
  /// **'Soil full: {surfaceExcessMm} mm could not drain and stays on or runs off the surface.'**
  String alertMsgSaturationRisk(String surfaceExcessMm);

  /// No description provided for @alertMsgSensorBiasSuspect.
  ///
  /// In en, this message translates to:
  /// **'Soil-moisture sensor reads {biasMm} mm off the water balance on average over {pairedDays} days: check the probe calibration or placement.'**
  String alertMsgSensorBiasSuspect(String biasMm, String pairedDays);

  /// No description provided for @alertMsgSensorDrift.
  ///
  /// In en, this message translates to:
  /// **'Sensor {measuredMm} mm differs from model {modelMm} mm.'**
  String alertMsgSensorDrift(String measuredMm, String modelMm);

  /// No description provided for @alertMsgZoneClog.
  ///
  /// In en, this message translates to:
  /// **'Zone meter shows {flow} of the expected volume: suspect a clog.'**
  String alertMsgZoneClog(String flow);

  /// No description provided for @alertMsgZoneLeak.
  ///
  /// In en, this message translates to:
  /// **'Zone meter shows {flow} of the expected volume: suspect a leak.'**
  String alertMsgZoneLeak(String flow);

  /// No description provided for @alertMsgTelemetryStale.
  ///
  /// In en, this message translates to:
  /// **'No telemetry for {minutesSinceLastSeen} min (limit {staleAfterMin} min).'**
  String alertMsgTelemetryStale(
    String minutesSinceLastSeen,
    String staleAfterMin,
  );

  /// No description provided for @alertMsgTelemetryNever.
  ///
  /// In en, this message translates to:
  /// **'Device has never sent telemetry.'**
  String get alertMsgTelemetryNever;

  /// No description provided for @alertMsgVaccinationDue.
  ///
  /// In en, this message translates to:
  /// **'{disease} vaccination in {groupName}: {overdue} overdue, {dueSoon} due within 14 days, {partlyDone} partly done.'**
  String alertMsgVaccinationDue(
    String disease,
    String groupName,
    String overdue,
    String dueSoon,
    String partlyDone,
  );

  /// No description provided for @alertMsgVetFollowUpDue.
  ///
  /// In en, this message translates to:
  /// **'Follow-up for {target} was due on {followUpDate}: {reason}.'**
  String alertMsgVetFollowUpDue(
    String target,
    String followUpDate,
    String reason,
  );

  /// No description provided for @alertMsgVetFollowUpDueNoTarget.
  ///
  /// In en, this message translates to:
  /// **'A vet follow-up was due on {followUpDate}: {reason}.'**
  String alertMsgVetFollowUpDueNoTarget(String followUpDate, String reason);

  /// No description provided for @alertMsgWaterloggingRisk.
  ///
  /// In en, this message translates to:
  /// **'Soil full: {surplusMm} mm could not drain and ran off.'**
  String alertMsgWaterloggingRisk(String surplusMm);

  /// No description provided for @alertPhrase0.
  ///
  /// In en, this message translates to:
  /// **'opening storage'**
  String get alertPhrase0;

  /// No description provided for @alertPhrase1.
  ///
  /// In en, this message translates to:
  /// **'actual irrigation'**
  String get alertPhrase1;

  /// No description provided for @alertPhrase2.
  ///
  /// In en, this message translates to:
  /// **'single_kc: the crop has no dual-Kc parameters for this stage'**
  String get alertPhrase2;

  /// No description provided for @alertPhrase3.
  ///
  /// In en, this message translates to:
  /// **'De_open unknown'**
  String get alertPhrase3;

  /// No description provided for @sensorsUpdating.
  ///
  /// In en, this message translates to:
  /// **'Saved {time}. Updating…'**
  String sensorsUpdating(String time);

  /// No description provided for @sensorChartFailed.
  ///
  /// In en, this message translates to:
  /// **'Could not load this chart.'**
  String get sensorChartFailed;

  /// No description provided for @sensorMinutesOpen.
  ///
  /// In en, this message translates to:
  /// **'minutes open'**
  String get sensorMinutesOpen;

  /// No description provided for @actionCropTreatment.
  ///
  /// In en, this message translates to:
  /// **'Crop Treatment (Spray)'**
  String get actionCropTreatment;

  /// No description provided for @opsFieldProductName.
  ///
  /// In en, this message translates to:
  /// **'Product name'**
  String get opsFieldProductName;

  /// No description provided for @opsFieldPhiDays.
  ///
  /// In en, this message translates to:
  /// **'Days before harvest is allowed (PHI)'**
  String get opsFieldPhiDays;

  /// No description provided for @alertPhiHoldActive.
  ///
  /// In en, this message translates to:
  /// **'Pre-harvest interval running'**
  String get alertPhiHoldActive;

  /// No description provided for @alertPhiConflictOnHarvest.
  ///
  /// In en, this message translates to:
  /// **'Harvest inside pre-harvest interval'**
  String get alertPhiConflictOnHarvest;

  /// No description provided for @alertRetroactivePhi.
  ///
  /// In en, this message translates to:
  /// **'Spray recorded after harvest'**
  String get alertRetroactivePhi;

  /// No description provided for @alertRetroactiveWithdrawal.
  ///
  /// In en, this message translates to:
  /// **'Produce left during withdrawal'**
  String get alertRetroactiveWithdrawal;

  /// No description provided for @alertResistanceRotationWarning.
  ///
  /// In en, this message translates to:
  /// **'Mode-of-action rotation warning'**
  String get alertResistanceRotationWarning;

  /// No description provided for @alertFaunaHeatMild.
  ///
  /// In en, this message translates to:
  /// **'Mild heat stress risk'**
  String get alertFaunaHeatMild;

  /// No description provided for @alertFaunaHeatCritical.
  ///
  /// In en, this message translates to:
  /// **'Critical heat stress risk'**
  String get alertFaunaHeatCritical;

  /// No description provided for @alertAppetiteDrop.
  ///
  /// In en, this message translates to:
  /// **'Feed intake dropped'**
  String get alertAppetiteDrop;

  /// No description provided for @alertFeedLow.
  ///
  /// In en, this message translates to:
  /// **'Feed stock running low'**
  String get alertFeedLow;

  /// No description provided for @alertFcrDegraded.
  ///
  /// In en, this message translates to:
  /// **'Feed conversion worsened'**
  String get alertFcrDegraded;

  /// No description provided for @alertOvercrowding.
  ///
  /// In en, this message translates to:
  /// **'Pen getting crowded'**
  String get alertOvercrowding;

  /// No description provided for @alertBatchSplitDue.
  ///
  /// In en, this message translates to:
  /// **'Batch split due'**
  String get alertBatchSplitDue;

  /// No description provided for @opsPhiHold.
  ///
  /// In en, this message translates to:
  /// **'Pre-harvest interval until {date}. This harvest will be held for review.'**
  String opsPhiHold(String date);

  /// No description provided for @alertTitlePaddockExit.
  ///
  /// In en, this message translates to:
  /// **'Left Paddock'**
  String get alertTitlePaddockExit;

  /// No description provided for @alertMsgPaddockExit.
  ///
  /// In en, this message translates to:
  /// **'Animal {animalTag} has left paddock {paddockName}'**
  String alertMsgPaddockExit(String animalTag, String paddockName);

  /// No description provided for @enumPaddockExit.
  ///
  /// In en, this message translates to:
  /// **'Left Paddock'**
  String get enumPaddockExit;

  /// No description provided for @mapTrackersLayer.
  ///
  /// In en, this message translates to:
  /// **'Animals & tractors'**
  String get mapTrackersLayer;

  /// No description provided for @mapTrackerAnimal.
  ///
  /// In en, this message translates to:
  /// **'Animal'**
  String get mapTrackerAnimal;

  /// No description provided for @mapTrackerTractor.
  ///
  /// In en, this message translates to:
  /// **'Tractor'**
  String get mapTrackerTractor;

  /// No description provided for @mapTrackerLastSeen.
  ///
  /// In en, this message translates to:
  /// **'Last seen {time}'**
  String mapTrackerLastSeen(String time);

  /// No description provided for @mapTrackerNever.
  ///
  /// In en, this message translates to:
  /// **'No position yet'**
  String get mapTrackerNever;

  /// No description provided for @mapTrackerBattery.
  ///
  /// In en, this message translates to:
  /// **'Battery {volts} V'**
  String mapTrackerBattery(String volts);

  /// No description provided for @mapTrackerOutside.
  ///
  /// In en, this message translates to:
  /// **'Outside its paddock'**
  String get mapTrackerOutside;

  /// No description provided for @mapTrackerStale.
  ///
  /// In en, this message translates to:
  /// **'No signal for over 15 minutes'**
  String get mapTrackerStale;

  /// No description provided for @mapTrackersOffline.
  ///
  /// In en, this message translates to:
  /// **'Positions need a connection'**
  String get mapTrackersOffline;

  /// No description provided for @fireTitle.
  ///
  /// In en, this message translates to:
  /// **'Fire watch'**
  String get fireTitle;

  /// No description provided for @fireNotSynced.
  ///
  /// In en, this message translates to:
  /// **'Sync once to see fire watch.'**
  String get fireNotSynced;

  /// No description provided for @fireLevelNormal.
  ///
  /// In en, this message translates to:
  /// **'Normal risk'**
  String get fireLevelNormal;

  /// No description provided for @fireLevelWatch.
  ///
  /// In en, this message translates to:
  /// **'Watch'**
  String get fireLevelWatch;

  /// No description provided for @fireLevelHigh.
  ///
  /// In en, this message translates to:
  /// **'High risk'**
  String get fireLevelHigh;

  /// No description provided for @fireLevelUnknown.
  ///
  /// In en, this message translates to:
  /// **'Risk unknown'**
  String get fireLevelUnknown;

  /// No description provided for @fireDryDaysUnknown.
  ///
  /// In en, this message translates to:
  /// **'Days without rain: unknown'**
  String get fireDryDaysUnknown;

  /// No description provided for @fireDryDaysAtLeast.
  ///
  /// In en, this message translates to:
  /// **'At least {n} days without rain'**
  String fireDryDaysAtLeast(int n);

  /// No description provided for @fireDryDays.
  ///
  /// In en, this message translates to:
  /// **'{n} days without rain'**
  String fireDryDays(int n);

  /// No description provided for @fireNoKey.
  ///
  /// In en, this message translates to:
  /// **'Hot spot feed is not set up yet.'**
  String get fireNoKey;

  /// No description provided for @fireNoLocation.
  ///
  /// In en, this message translates to:
  /// **'This farm has no location.'**
  String get fireNoLocation;

  /// No description provided for @fireHotspotCount.
  ///
  /// In en, this message translates to:
  /// **'{n} hot spots nearby in 7 days'**
  String fireHotspotCount(int n);

  /// No description provided for @fireFetched.
  ///
  /// In en, this message translates to:
  /// **'Hot spots updated {time}'**
  String fireFetched(String time);

  /// No description provided for @fireDisclaimer.
  ///
  /// In en, this message translates to:
  /// **'A hot spot is a satellite heat signal, not a confirmed fire. Risk levels are our own defaults, not an official standard.'**
  String get fireDisclaimer;

  /// No description provided for @firePatrol.
  ///
  /// In en, this message translates to:
  /// **'Patrol'**
  String get firePatrol;

  /// No description provided for @fireStop.
  ///
  /// In en, this message translates to:
  /// **'Patrol stop'**
  String get fireStop;

  /// No description provided for @fireStartPatrol.
  ///
  /// In en, this message translates to:
  /// **'Start patrol'**
  String get fireStartPatrol;

  /// No description provided for @firePatrolStarted.
  ///
  /// In en, this message translates to:
  /// **'Started {time}'**
  String firePatrolStarted(String time);

  /// No description provided for @fireStopCount.
  ///
  /// In en, this message translates to:
  /// **'{n} stops recorded'**
  String fireStopCount(int n);

  /// No description provided for @fireAddStop.
  ///
  /// In en, this message translates to:
  /// **'Add stop'**
  String get fireAddStop;

  /// No description provided for @fireFinishPatrol.
  ///
  /// In en, this message translates to:
  /// **'Finish patrol'**
  String get fireFinishPatrol;

  /// No description provided for @fireSaveStop.
  ///
  /// In en, this message translates to:
  /// **'Save stop'**
  String get fireSaveStop;

  /// No description provided for @fireAddPhoto.
  ///
  /// In en, this message translates to:
  /// **'Add photo'**
  String get fireAddPhoto;

  /// No description provided for @fireNote.
  ///
  /// In en, this message translates to:
  /// **'Note'**
  String get fireNote;

  /// No description provided for @fireYes.
  ///
  /// In en, this message translates to:
  /// **'Yes'**
  String get fireYes;

  /// No description provided for @fireNo.
  ///
  /// In en, this message translates to:
  /// **'No'**
  String get fireNo;

  /// No description provided for @fireLocating.
  ///
  /// In en, this message translates to:
  /// **'Finding your location…'**
  String get fireLocating;

  /// No description provided for @fireNoGps.
  ///
  /// In en, this message translates to:
  /// **'No location; the stop is saved without it.'**
  String get fireNoGps;

  /// No description provided for @fireSmokeNeedsProof.
  ///
  /// In en, this message translates to:
  /// **'Smoke or fire needs a photo or a note.'**
  String get fireSmokeNeedsProof;

  /// No description provided for @fireQSmoke.
  ///
  /// In en, this message translates to:
  /// **'Smoke or fire seen?'**
  String get fireQSmoke;

  /// No description provided for @fireQDryFuel.
  ///
  /// In en, this message translates to:
  /// **'Dry fuel piled up?'**
  String get fireQDryFuel;

  /// No description provided for @fireQFirebreak.
  ///
  /// In en, this message translates to:
  /// **'Is the fire break clear?'**
  String get fireQFirebreak;

  /// No description provided for @fireQWater.
  ///
  /// In en, this message translates to:
  /// **'Is the water source usable?'**
  String get fireQWater;

  /// No description provided for @fireQBurning.
  ///
  /// In en, this message translates to:
  /// **'People burning nearby?'**
  String get fireQBurning;

  /// No description provided for @fireHotspotsTitle.
  ///
  /// In en, this message translates to:
  /// **'Hot spots'**
  String get fireHotspotsTitle;

  /// No description provided for @fireDirN.
  ///
  /// In en, this message translates to:
  /// **'north'**
  String get fireDirN;

  /// No description provided for @fireDirNE.
  ///
  /// In en, this message translates to:
  /// **'north-east'**
  String get fireDirNE;

  /// No description provided for @fireDirE.
  ///
  /// In en, this message translates to:
  /// **'east'**
  String get fireDirE;

  /// No description provided for @fireDirSE.
  ///
  /// In en, this message translates to:
  /// **'south-east'**
  String get fireDirSE;

  /// No description provided for @fireDirS.
  ///
  /// In en, this message translates to:
  /// **'south'**
  String get fireDirS;

  /// No description provided for @fireDirSW.
  ///
  /// In en, this message translates to:
  /// **'south-west'**
  String get fireDirSW;

  /// No description provided for @fireDirW.
  ///
  /// In en, this message translates to:
  /// **'west'**
  String get fireDirW;

  /// No description provided for @fireDirNW.
  ///
  /// In en, this message translates to:
  /// **'north-west'**
  String get fireDirNW;

  /// No description provided for @fireNotChecked.
  ///
  /// In en, this message translates to:
  /// **'Hot spots not checked yet'**
  String get fireNotChecked;

  /// No description provided for @fireFailed.
  ///
  /// In en, this message translates to:
  /// **'The last hot spot update failed.'**
  String get fireFailed;

  /// No description provided for @fireSaving.
  ///
  /// In en, this message translates to:
  /// **'Saving…'**
  String get fireSaving;

  /// No description provided for @enumFireHotspot.
  ///
  /// In en, this message translates to:
  /// **'Hot spot nearby'**
  String get enumFireHotspot;

  /// No description provided for @enumFireDrySpell.
  ///
  /// In en, this message translates to:
  /// **'Long dry spell'**
  String get enumFireDrySpell;

  /// No description provided for @enumFirePatrolSmoke.
  ///
  /// In en, this message translates to:
  /// **'Smoke or fire on patrol'**
  String get enumFirePatrolSmoke;

  /// No description provided for @alertMsgFireDrySpell.
  ///
  /// In en, this message translates to:
  /// **'No rain for {days} days: high fire risk.'**
  String alertMsgFireDrySpell(String days);

  /// No description provided for @alertMsgFireHotspot.
  ///
  /// In en, this message translates to:
  /// **'Satellite hot spot {nearestKm} km {bearing} of the farm (not a confirmed fire).'**
  String alertMsgFireHotspot(String nearestKm, String bearing);

  /// No description provided for @alertMsgFirePatrolSmoke.
  ///
  /// In en, this message translates to:
  /// **'Patrol reports smoke or fire.'**
  String get alertMsgFirePatrolSmoke;

  /// No description provided for @alertMsgFirePatrolSmokeNote.
  ///
  /// In en, this message translates to:
  /// **'Patrol reports smoke or fire: {note}'**
  String alertMsgFirePatrolSmokeNote(String note);

  /// No description provided for @alertMsgAquaWaterLimit.
  ///
  /// In en, this message translates to:
  /// **'Water unit {unitCode}: {metric} is {value} (outside limit).'**
  String alertMsgAquaWaterLimit(String unitCode, String metric, String value);

  /// No description provided for @aquaTitle.
  ///
  /// In en, this message translates to:
  /// **'Aquaculture'**
  String get aquaTitle;

  /// No description provided for @aquaTabWater.
  ///
  /// In en, this message translates to:
  /// **'Water'**
  String get aquaTabWater;

  /// No description provided for @aquaTabEvents.
  ///
  /// In en, this message translates to:
  /// **'Events'**
  String get aquaTabEvents;

  /// No description provided for @aquaTabHeld.
  ///
  /// In en, this message translates to:
  /// **'Held'**
  String get aquaTabHeld;

  /// No description provided for @aquaWaterUnit.
  ///
  /// In en, this message translates to:
  /// **'Water unit'**
  String get aquaWaterUnit;

  /// No description provided for @aquaCohort.
  ///
  /// In en, this message translates to:
  /// **'Cohort'**
  String get aquaCohort;

  /// No description provided for @aquaNoUnits.
  ///
  /// In en, this message translates to:
  /// **'No water units cached yet. Sync while online first.'**
  String get aquaNoUnits;

  /// No description provided for @aquaNoCohorts.
  ///
  /// In en, this message translates to:
  /// **'No cohorts cached yet. Sync while online first.'**
  String get aquaNoCohorts;

  /// No description provided for @aquaNoHeld.
  ///
  /// In en, this message translates to:
  /// **'No refused records.'**
  String get aquaNoHeld;

  /// No description provided for @aquaHeldRefused.
  ///
  /// In en, this message translates to:
  /// **'Refused by server. Review before re-entering.'**
  String get aquaHeldRefused;

  /// No description provided for @aquaTemp.
  ///
  /// In en, this message translates to:
  /// **'Temperature'**
  String get aquaTemp;

  /// No description provided for @aquaDo.
  ///
  /// In en, this message translates to:
  /// **'Dissolved oxygen'**
  String get aquaDo;

  /// No description provided for @aquaPh.
  ///
  /// In en, this message translates to:
  /// **'pH'**
  String get aquaPh;

  /// No description provided for @aquaSalinity.
  ///
  /// In en, this message translates to:
  /// **'Salinity'**
  String get aquaSalinity;

  /// No description provided for @aquaNh3.
  ///
  /// In en, this message translates to:
  /// **'Ammonia NH3'**
  String get aquaNh3;

  /// No description provided for @aquaNothingMeasuredTitle.
  ///
  /// In en, this message translates to:
  /// **'Nothing measured?'**
  String get aquaNothingMeasuredTitle;

  /// No description provided for @aquaNothingMeasuredBody.
  ///
  /// In en, this message translates to:
  /// **'All five fields are blank. Save this reading as missing?'**
  String get aquaNothingMeasuredBody;

  /// No description provided for @aquaSavedQueued.
  ///
  /// In en, this message translates to:
  /// **'Saved locally. It will sync when online.'**
  String get aquaSavedQueued;

  /// No description provided for @aquaEventType.
  ///
  /// In en, this message translates to:
  /// **'Event type'**
  String get aquaEventType;

  /// No description provided for @aquaEventStocking.
  ///
  /// In en, this message translates to:
  /// **'Stocking'**
  String get aquaEventStocking;

  /// No description provided for @aquaEventSampling.
  ///
  /// In en, this message translates to:
  /// **'Sampling'**
  String get aquaEventSampling;

  /// No description provided for @aquaEventMortality.
  ///
  /// In en, this message translates to:
  /// **'Mortality'**
  String get aquaEventMortality;

  /// No description provided for @aquaEventFeeding.
  ///
  /// In en, this message translates to:
  /// **'Feeding'**
  String get aquaEventFeeding;

  /// No description provided for @aquaEventTreatment.
  ///
  /// In en, this message translates to:
  /// **'Treatment'**
  String get aquaEventTreatment;

  /// No description provided for @aquaEventCuttingHarvest.
  ///
  /// In en, this message translates to:
  /// **'Partial harvest'**
  String get aquaEventCuttingHarvest;

  /// No description provided for @aquaEventFullHarvest.
  ///
  /// In en, this message translates to:
  /// **'Full harvest'**
  String get aquaEventFullHarvest;

  /// No description provided for @aquaEventDryingYield.
  ///
  /// In en, this message translates to:
  /// **'Drying yield'**
  String get aquaEventDryingYield;

  /// No description provided for @aquaCountQty.
  ///
  /// In en, this message translates to:
  /// **'Count'**
  String get aquaCountQty;

  /// No description provided for @aquaWeightKg.
  ///
  /// In en, this message translates to:
  /// **'Weight (kg)'**
  String get aquaWeightKg;

  /// No description provided for @aquaAvgWeightG.
  ///
  /// In en, this message translates to:
  /// **'Average weight (g)'**
  String get aquaAvgWeightG;

  /// No description provided for @aquaMoisturePct.
  ///
  /// In en, this message translates to:
  /// **'Moisture (%)'**
  String get aquaMoisturePct;

  /// No description provided for @aquaWithdrawalDays.
  ///
  /// In en, this message translates to:
  /// **'Withdrawal days'**
  String get aquaWithdrawalDays;

  /// No description provided for @aquaNotes.
  ///
  /// In en, this message translates to:
  /// **'Notes'**
  String get aquaNotes;

  /// No description provided for @aquaWithdrawalUntil.
  ///
  /// In en, this message translates to:
  /// **'Withdrawal active until {date}. Harvest is disabled.'**
  String aquaWithdrawalUntil(String date);

  /// No description provided for @aquaGrowthTitle.
  ///
  /// In en, this message translates to:
  /// **'Estimated biomass & feed advice'**
  String get aquaGrowthTitle;

  /// No description provided for @aquaGrowthPlaceholder.
  ///
  /// In en, this message translates to:
  /// **'Placeholder rates pending aquaculture technician review.'**
  String get aquaGrowthPlaceholder;

  /// No description provided for @aquaGrowthCheckWater.
  ///
  /// In en, this message translates to:
  /// **'Check the water first before feeding.'**
  String get aquaGrowthCheckWater;

  /// No description provided for @aquaGrowthNoRecentSample.
  ///
  /// In en, this message translates to:
  /// **'Latest sample is older than 30 days.'**
  String get aquaGrowthNoRecentSample;

  /// No description provided for @aquaGrowthNoConfig.
  ///
  /// In en, this message translates to:
  /// **'No growth table configured for this species.'**
  String get aquaGrowthNoConfig;

  /// No description provided for @aquaGrowthSampledOn.
  ///
  /// In en, this message translates to:
  /// **'Based on sample from {date}.'**
  String aquaGrowthSampledOn(String date);

  /// No description provided for @actionPalmHarvest.
  ///
  /// In en, this message translates to:
  /// **'Oil Palm Harvest'**
  String get actionPalmHarvest;

  /// No description provided for @opsFieldBlockId.
  ///
  /// In en, this message translates to:
  /// **'Block'**
  String get opsFieldBlockId;

  /// No description provided for @opsFieldBunchCount.
  ///
  /// In en, this message translates to:
  /// **'Bunch count'**
  String get opsFieldBunchCount;

  /// No description provided for @opsFieldTotalWeightKg.
  ///
  /// In en, this message translates to:
  /// **'Total weight (kg)'**
  String get opsFieldTotalWeightKg;

  /// No description provided for @opsFieldUnharvestedBunches.
  ///
  /// In en, this message translates to:
  /// **'Unharvested bunches'**
  String get opsFieldUnharvestedBunches;

  /// No description provided for @opsFieldUncollectedBunches.
  ///
  /// In en, this message translates to:
  /// **'Uncollected bunches'**
  String get opsFieldUncollectedBunches;

  /// No description provided for @opsFieldLooseFruitLossKg.
  ///
  /// In en, this message translates to:
  /// **'Loose fruit loss (kg)'**
  String get opsFieldLooseFruitLossKg;

  /// No description provided for @opsFieldHarvesterName.
  ///
  /// In en, this message translates to:
  /// **'Harvester name'**
  String get opsFieldHarvesterName;

  /// No description provided for @opsPalmHarvestHint.
  ///
  /// In en, this message translates to:
  /// **'Blank weight or losses stay missing (never recorded as 0). Observed 0 is saved as 0.'**
  String get opsPalmHarvestHint;

  /// No description provided for @harvestTruckLoad.
  ///
  /// In en, this message translates to:
  /// **'Truck load'**
  String get harvestTruckLoad;

  /// No description provided for @harvestMillTicket.
  ///
  /// In en, this message translates to:
  /// **'Weighbridge ticket'**
  String get harvestMillTicket;

  /// No description provided for @harvestPlate.
  ///
  /// In en, this message translates to:
  /// **'Truck plate'**
  String get harvestPlate;

  /// No description provided for @harvestDriver.
  ///
  /// In en, this message translates to:
  /// **'Driver name'**
  String get harvestDriver;

  /// No description provided for @harvestBunchesPerZone.
  ///
  /// In en, this message translates to:
  /// **'Bunches per zone'**
  String get harvestBunchesPerZone;

  /// No description provided for @harvestMill.
  ///
  /// In en, this message translates to:
  /// **'Mill'**
  String get harvestMill;

  /// No description provided for @harvestNoMills.
  ///
  /// In en, this message translates to:
  /// **'No mills available yet. A supervisor must add one on the web.'**
  String get harvestNoMills;

  /// No description provided for @harvestTicketNo.
  ///
  /// In en, this message translates to:
  /// **'Ticket number'**
  String get harvestTicketNo;

  /// No description provided for @harvestGrossKg.
  ///
  /// In en, this message translates to:
  /// **'Gross weight (kg)'**
  String get harvestGrossKg;

  /// No description provided for @harvestTareKg.
  ///
  /// In en, this message translates to:
  /// **'Empty weight / tare (kg)'**
  String get harvestTareKg;

  /// No description provided for @harvestCutKg.
  ///
  /// In en, this message translates to:
  /// **'Cut / deduction (kg, optional)'**
  String get harvestCutKg;

  /// No description provided for @harvestGrossMustExceedTare.
  ///
  /// In en, this message translates to:
  /// **'Gross weight must be more than empty weight.'**
  String get harvestGrossMustExceedTare;

  /// No description provided for @harvestCutDetails.
  ///
  /// In en, this message translates to:
  /// **'Cut details (optional)'**
  String get harvestCutDetails;

  /// No description provided for @harvestGradeUnripe.
  ///
  /// In en, this message translates to:
  /// **'Unripe'**
  String get harvestGradeUnripe;

  /// No description provided for @harvestGradeRotten.
  ///
  /// In en, this message translates to:
  /// **'Rotten'**
  String get harvestGradeRotten;

  /// No description provided for @harvestGradeLongStalk.
  ///
  /// In en, this message translates to:
  /// **'Long stalk'**
  String get harvestGradeLongStalk;

  /// No description provided for @harvestGradeDirt.
  ///
  /// In en, this message translates to:
  /// **'Dirt'**
  String get harvestGradeDirt;

  /// No description provided for @harvestGradeWater.
  ///
  /// In en, this message translates to:
  /// **'Water'**
  String get harvestGradeWater;

  /// No description provided for @harvestGradeOther.
  ///
  /// In en, this message translates to:
  /// **'Other'**
  String get harvestGradeOther;

  /// No description provided for @harvestAddPhoto.
  ///
  /// In en, this message translates to:
  /// **'Add ticket photo'**
  String get harvestAddPhoto;

  /// No description provided for @harvestPhotoReady.
  ///
  /// In en, this message translates to:
  /// **'Ticket photo attached'**
  String get harvestPhotoReady;

  /// No description provided for @opsFieldDisease.
  ///
  /// In en, this message translates to:
  /// **'Disease'**
  String get opsFieldDisease;

  /// No description provided for @opsFieldDose.
  ///
  /// In en, this message translates to:
  /// **'Dose'**
  String get opsFieldDose;

  /// No description provided for @opsFieldBatchNo.
  ///
  /// In en, this message translates to:
  /// **'Batch number'**
  String get opsFieldBatchNo;

  /// No description provided for @opsFieldVaccineExpiresOn.
  ///
  /// In en, this message translates to:
  /// **'Vaccine expiry date'**
  String get opsFieldVaccineExpiresOn;

  /// No description provided for @opsFieldAnimalIds.
  ///
  /// In en, this message translates to:
  /// **'Tagged animals'**
  String get opsFieldAnimalIds;

  /// No description provided for @opsFieldUntaggedHeads.
  ///
  /// In en, this message translates to:
  /// **'Number of untagged animals'**
  String get opsFieldUntaggedHeads;

  /// No description provided for @opsOptPmk.
  ///
  /// In en, this message translates to:
  /// **'PMK (foot and mouth disease)'**
  String get opsOptPmk;

  /// No description provided for @opsOptLsd.
  ///
  /// In en, this message translates to:
  /// **'LSD (lumpy skin disease)'**
  String get opsOptLsd;

  /// No description provided for @opsOptOtherDisease.
  ///
  /// In en, this message translates to:
  /// **'Other disease'**
  String get opsOptOtherDisease;

  /// No description provided for @opsOptDoseFirst.
  ///
  /// In en, this message translates to:
  /// **'First'**
  String get opsOptDoseFirst;

  /// No description provided for @opsOptDoseSecond.
  ///
  /// In en, this message translates to:
  /// **'Second'**
  String get opsOptDoseSecond;

  /// No description provided for @opsOptDoseRepeat.
  ///
  /// In en, this message translates to:
  /// **'Repeat'**
  String get opsOptDoseRepeat;

  /// No description provided for @opsVaccinationNeedsHeads.
  ///
  /// In en, this message translates to:
  /// **'Pick at least one tagged animal, or enter how many untagged animals got the shot.'**
  String get opsVaccinationNeedsHeads;

  /// No description provided for @opsVaccinationHoldHint.
  ///
  /// In en, this message translates to:
  /// **'Withdrawal days put the whole herd on hold, not only the vaccinated animals. If left blank, no hold is set.'**
  String get opsVaccinationHoldHint;

  /// No description provided for @opsVaccineExpired.
  ///
  /// In en, this message translates to:
  /// **'This vaccine was past its expiry date on the day it was given. The shot can still be recorded.'**
  String get opsVaccineExpired;

  /// No description provided for @opsClearDate.
  ///
  /// In en, this message translates to:
  /// **'Clear date'**
  String get opsClearDate;

  /// No description provided for @vaccinationAsOf.
  ///
  /// In en, this message translates to:
  /// **'Due list as of {date}'**
  String vaccinationAsOf(String date);

  /// No description provided for @vaccinationNotDownloaded.
  ///
  /// In en, this message translates to:
  /// **'No due list downloaded yet. Connect once to get it.'**
  String get vaccinationNotDownloaded;

  /// No description provided for @vaccinationNoSchedule.
  ///
  /// In en, this message translates to:
  /// **'No vaccine schedule is turned on, so no due dates are worked out. A manager can turn one on in the web app.'**
  String get vaccinationNoSchedule;

  /// No description provided for @vaccinationNoAnimals.
  ///
  /// In en, this message translates to:
  /// **'The schedules that are turned on cover no animals on this farm.'**
  String get vaccinationNoAnimals;

  /// No description provided for @vaccinationUntagged.
  ///
  /// In en, this message translates to:
  /// **'Untagged animals'**
  String get vaccinationUntagged;

  /// No description provided for @vaccinationDueOn.
  ///
  /// In en, this message translates to:
  /// **'Due'**
  String get vaccinationDueOn;

  /// No description provided for @vaccinationHeads.
  ///
  /// In en, this message translates to:
  /// **'{covered} of {needed} animals on schedule'**
  String vaccinationHeads(String covered, String needed);

  /// No description provided for @vaccinationQueued.
  ///
  /// In en, this message translates to:
  /// **'Recorded, not sent'**
  String get vaccinationQueued;

  /// No description provided for @vaccinationOverdue.
  ///
  /// In en, this message translates to:
  /// **'Overdue'**
  String get vaccinationOverdue;

  /// No description provided for @vaccinationDueSoon.
  ///
  /// In en, this message translates to:
  /// **'Due soon'**
  String get vaccinationDueSoon;

  /// No description provided for @vaccinationPartlyDone.
  ///
  /// In en, this message translates to:
  /// **'Partly done'**
  String get vaccinationPartlyDone;

  /// No description provided for @vaccinationUnknown.
  ///
  /// In en, this message translates to:
  /// **'Unknown'**
  String get vaccinationUnknown;

  /// No description provided for @vaccinationPostponed.
  ///
  /// In en, this message translates to:
  /// **'Postponed'**
  String get vaccinationPostponed;

  /// No description provided for @vaccinationPostponedUntil.
  ///
  /// In en, this message translates to:
  /// **'Postponed until {date}'**
  String vaccinationPostponedUntil(String date);

  /// No description provided for @vaccinationUpToDate.
  ///
  /// In en, this message translates to:
  /// **'Up to date'**
  String get vaccinationUpToDate;

  /// No description provided for @vaccinationNoBirthDate.
  ///
  /// In en, this message translates to:
  /// **'Birth date missing'**
  String get vaccinationNoBirthDate;

  /// No description provided for @vaccinationNoDam.
  ///
  /// In en, this message translates to:
  /// **'Mother unknown, so the later first-dose age was used'**
  String get vaccinationNoDam;

  /// No description provided for @vaccinationNoHistory.
  ///
  /// In en, this message translates to:
  /// **'Shot history unknown'**
  String get vaccinationNoHistory;

  /// No description provided for @vaccinationSomeUnknown.
  ///
  /// In en, this message translates to:
  /// **'Shot history unknown for some animals'**
  String get vaccinationSomeUnknown;

  /// No description provided for @vaccinationFactsMissing.
  ///
  /// In en, this message translates to:
  /// **'Some facts are missing'**
  String get vaccinationFactsMissing;

  /// No description provided for @opsFieldGivenOn.
  ///
  /// In en, this message translates to:
  /// **'Given on'**
  String get opsFieldGivenOn;

  /// No description provided for @opsFieldGivenBy.
  ///
  /// In en, this message translates to:
  /// **'Given by'**
  String get opsFieldGivenBy;

  /// No description provided for @opsVaccinationNoHold.
  ///
  /// In en, this message translates to:
  /// **'Withdrawal days are blank, so no meat hold will be set for this herd.'**
  String get opsVaccinationNoHold;

  /// No description provided for @pushFireMessages.
  ///
  /// In en, this message translates to:
  /// **'Fire messages'**
  String get pushFireMessages;

  /// No description provided for @pushFireMessagesHint.
  ///
  /// In en, this message translates to:
  /// **'Smoke reports and nearby hot spots for your farms'**
  String get pushFireMessagesHint;

  /// No description provided for @pushUnavailable.
  ///
  /// In en, this message translates to:
  /// **'Phone messages are not set up in this app build.'**
  String get pushUnavailable;

  /// No description provided for @pushDenied.
  ///
  /// In en, this message translates to:
  /// **'Messages are blocked. Allow notifications for this app in the phone settings.'**
  String get pushDenied;

  /// No description provided for @pushAllow.
  ///
  /// In en, this message translates to:
  /// **'Allow'**
  String get pushAllow;

  /// No description provided for @pushSaveFailed.
  ///
  /// In en, this message translates to:
  /// **'Could not save. Check the connection.'**
  String get pushSaveFailed;

  /// No description provided for @pushOpen.
  ///
  /// In en, this message translates to:
  /// **'Open'**
  String get pushOpen;

  /// No description provided for @pushFireBanner.
  ///
  /// In en, this message translates to:
  /// **'New fire watch message'**
  String get pushFireBanner;

  /// No description provided for @firePointsNotVisited.
  ///
  /// In en, this message translates to:
  /// **'Not visited today ({n})'**
  String firePointsNotVisited(int n);

  /// No description provided for @firePointsVisited.
  ///
  /// In en, this message translates to:
  /// **'Visited today ({n})'**
  String firePointsVisited(int n);

  /// No description provided for @firePointProven.
  ///
  /// In en, this message translates to:
  /// **'Place proven'**
  String get firePointProven;

  /// No description provided for @firePointNotProven.
  ///
  /// In en, this message translates to:
  /// **'Place not proven'**
  String get firePointNotProven;

  /// No description provided for @firePointDistanceM.
  ///
  /// In en, this message translates to:
  /// **'{m} m away'**
  String firePointDistanceM(int m);

  /// No description provided for @firePointPicker.
  ///
  /// In en, this message translates to:
  /// **'Patrol point'**
  String get firePointPicker;

  /// No description provided for @firePointNone.
  ///
  /// In en, this message translates to:
  /// **'No fixed point'**
  String get firePointNone;

  /// No description provided for @fireFwiUnknown.
  ///
  /// In en, this message translates to:
  /// **'Fire weather index: –'**
  String get fireFwiUnknown;

  /// No description provided for @fireFwiLine.
  ///
  /// In en, this message translates to:
  /// **'FWI {value} ({date})'**
  String fireFwiLine(String value, String date);

  /// No description provided for @fireFwiSettling.
  ///
  /// In en, this message translates to:
  /// **'still settling'**
  String get fireFwiSettling;

  /// No description provided for @fireFwiOld.
  ///
  /// In en, this message translates to:
  /// **'old data'**
  String get fireFwiOld;

  /// No description provided for @alertsUnconfirmedNote.
  ///
  /// In en, this message translates to:
  /// **'Some limits are example values. Check in the field before you act.'**
  String get alertsUnconfirmedNote;

  /// No description provided for @opsFeedNotInList.
  ///
  /// In en, this message translates to:
  /// **'Not in the list (type name)'**
  String get opsFeedNotInList;

  /// No description provided for @opsSalesTripNote.
  ///
  /// In en, this message translates to:
  /// **'Live animal sales are recorded as a trip by a supervisor on the web.'**
  String get opsSalesTripNote;

  /// No description provided for @tripsTitle.
  ///
  /// In en, this message translates to:
  /// **'Movement trips'**
  String get tripsTitle;

  /// No description provided for @tripsEmpty.
  ///
  /// In en, this message translates to:
  /// **'No trips synced yet.'**
  String get tripsEmpty;

  /// No description provided for @tripsWebOnlyNote.
  ///
  /// In en, this message translates to:
  /// **'Create or depart a trip from the web app.'**
  String get tripsWebOnlyNote;

  /// No description provided for @tripSyncedAt.
  ///
  /// In en, this message translates to:
  /// **'Synced'**
  String get tripSyncedAt;

  /// No description provided for @tripPapers.
  ///
  /// In en, this message translates to:
  /// **'Papers'**
  String get tripPapers;

  /// No description provided for @tripAnimals.
  ///
  /// In en, this message translates to:
  /// **'Animals'**
  String get tripAnimals;

  /// No description provided for @tripUntagged.
  ///
  /// In en, this message translates to:
  /// **'Untagged heads'**
  String get tripUntagged;

  /// No description provided for @tripNoEndDate.
  ///
  /// In en, this message translates to:
  /// **'No end date given'**
  String get tripNoEndDate;

  /// No description provided for @tripPhotoWaiting.
  ///
  /// In en, this message translates to:
  /// **'Waiting to send'**
  String get tripPhotoWaiting;

  /// No description provided for @tripAddPhoto.
  ///
  /// In en, this message translates to:
  /// **'Add photo'**
  String get tripAddPhoto;

  /// No description provided for @careGuideTitle.
  ///
  /// In en, this message translates to:
  /// **'Care guide'**
  String get careGuideTitle;

  /// No description provided for @careGuideDisclaimer.
  ///
  /// In en, this message translates to:
  /// **'Advisory reference only — not a veterinary or agronomic diagnosis.'**
  String get careGuideDisclaimer;

  /// No description provided for @careGuideSearch.
  ///
  /// In en, this message translates to:
  /// **'Search species or crop…'**
  String get careGuideSearch;

  /// No description provided for @careGuideAll.
  ///
  /// In en, this message translates to:
  /// **'All'**
  String get careGuideAll;

  /// No description provided for @careGuideCrop.
  ///
  /// In en, this message translates to:
  /// **'Crops'**
  String get careGuideCrop;

  /// No description provided for @careGuideLivestock.
  ///
  /// In en, this message translates to:
  /// **'Livestock'**
  String get careGuideLivestock;

  /// No description provided for @careGuideAquaculture.
  ///
  /// In en, this message translates to:
  /// **'Aquaculture'**
  String get careGuideAquaculture;

  /// No description provided for @careGuideWarning.
  ///
  /// In en, this message translates to:
  /// **'Early warning signs'**
  String get careGuideWarning;

  /// No description provided for @profileCareGuideTitle.
  ///
  /// In en, this message translates to:
  /// **'Care guide (offline)'**
  String get profileCareGuideTitle;

  /// No description provided for @profileCareGuideSubtitle.
  ///
  /// In en, this message translates to:
  /// **'Species & crop operational notes — advisory only'**
  String get profileCareGuideSubtitle;

  /// No description provided for @aquaFeedItem.
  ///
  /// In en, this message translates to:
  /// **'Feed item (kg, from stock)'**
  String get aquaFeedItem;

  /// No description provided for @aquaFeedNotInList.
  ///
  /// In en, this message translates to:
  /// **'Not in the list (leave unlinked)'**
  String get aquaFeedNotInList;

  /// No description provided for @logoutKeepBody.
  ///
  /// In en, this message translates to:
  /// **'{count} records are not sent yet. They stay on this phone until you sign in here again.'**
  String logoutKeepBody(int count);

  /// No description provided for @logoutKeep.
  ///
  /// In en, this message translates to:
  /// **'Sign out and keep'**
  String get logoutKeep;

  /// No description provided for @logoutDelete.
  ///
  /// In en, this message translates to:
  /// **'Delete and sign out'**
  String get logoutDelete;

  /// No description provided for @logoutDeleteConfirm.
  ///
  /// In en, this message translates to:
  /// **'Delete {count} unsent records? This cannot be undone.'**
  String logoutDeleteConfirm(int count);

  /// No description provided for @othersUnsent.
  ///
  /// In en, this message translates to:
  /// **'{count} records from another person wait on this phone. That person must sign in here to send them.'**
  String othersUnsent(int count);

  /// No description provided for @dataAsOf.
  ///
  /// In en, this message translates to:
  /// **'Data from {time}'**
  String dataAsOf(String time);

  /// No description provided for @discardTitle.
  ///
  /// In en, this message translates to:
  /// **'Discard this?'**
  String get discardTitle;

  /// No description provided for @discardBody.
  ///
  /// In en, this message translates to:
  /// **'{kind} from {time} will be deleted. This cannot be undone.'**
  String discardBody(String kind, String time);

  /// No description provided for @discardPhoto.
  ///
  /// In en, this message translates to:
  /// **'Photo'**
  String get discardPhoto;

  /// No description provided for @errServerUnreachable.
  ///
  /// In en, this message translates to:
  /// **'Server not reachable. Check the signal and try again.'**
  String get errServerUnreachable;

  /// No description provided for @errNoPermission.
  ///
  /// In en, this message translates to:
  /// **'You do not have permission for this.'**
  String get errNoPermission;

  /// No description provided for @errTooMany.
  ///
  /// In en, this message translates to:
  /// **'Too many tries. Wait a moment.'**
  String get errTooMany;

  /// No description provided for @errUnknown.
  ///
  /// In en, this message translates to:
  /// **'This did not work. Try again.'**
  String get errUnknown;

  /// No description provided for @configProblem.
  ///
  /// In en, this message translates to:
  /// **'This app was built without a secure server address. Ask the person who installed it.'**
  String get configProblem;

  /// No description provided for @hydroFlagEcLow.
  ///
  /// In en, this message translates to:
  /// **'EC below target'**
  String get hydroFlagEcLow;

  /// No description provided for @hydroFlagEcHigh.
  ///
  /// In en, this message translates to:
  /// **'EC above target'**
  String get hydroFlagEcHigh;

  /// No description provided for @hydroFlagSourceEcTooHigh.
  ///
  /// In en, this message translates to:
  /// **'Source water EC is at or above target EC'**
  String get hydroFlagSourceEcTooHigh;

  /// No description provided for @hydroFlagPhOutOfBand.
  ///
  /// In en, this message translates to:
  /// **'pH out of band'**
  String get hydroFlagPhOutOfBand;

  /// No description provided for @hydroFlagSolutionWarm.
  ///
  /// In en, this message translates to:
  /// **'Solution too warm'**
  String get hydroFlagSolutionWarm;

  /// No description provided for @hydroFlagDoLow.
  ///
  /// In en, this message translates to:
  /// **'Dissolved oxygen low'**
  String get hydroFlagDoLow;

  /// No description provided for @hydroFlagFlushDue.
  ///
  /// In en, this message translates to:
  /// **'Reservoir flush due'**
  String get hydroFlagFlushDue;

  /// No description provided for @coldFlagCapacityShort.
  ///
  /// In en, this message translates to:
  /// **'Daily refrigeration capacity short'**
  String get coldFlagCapacityShort;

  /// No description provided for @coldFlagPulldownShort.
  ///
  /// In en, this message translates to:
  /// **'Peak pull-down capacity short'**
  String get coldFlagPulldownShort;

  /// No description provided for @coldFlagTempOutOfBand.
  ///
  /// In en, this message translates to:
  /// **'Cold-room temperature out of band'**
  String get coldFlagTempOutOfBand;

  /// No description provided for @coldFlagDefrostNormal.
  ///
  /// In en, this message translates to:
  /// **'Defrost cycle normal'**
  String get coldFlagDefrostNormal;

  /// No description provided for @coldFlagHumidityLow.
  ///
  /// In en, this message translates to:
  /// **'Low humidity shrink risk'**
  String get coldFlagHumidityLow;

  /// No description provided for @coldFlagDoorOpenSpike.
  ///
  /// In en, this message translates to:
  /// **'Door-open spike'**
  String get coldFlagDoorOpenSpike;

  /// No description provided for @coldFlagHoldAgingWarn.
  ///
  /// In en, this message translates to:
  /// **'Holding aging warning'**
  String get coldFlagHoldAgingWarn;

  /// No description provided for @coldFlagTelemetryStale.
  ///
  /// In en, this message translates to:
  /// **'Cold-room telemetry stale'**
  String get coldFlagTelemetryStale;

  /// No description provided for @fcCaraBenarChip.
  ///
  /// In en, this message translates to:
  /// **'How-To (Cara Benar)'**
  String get fcCaraBenarChip;

  /// No description provided for @fcSopWatchOut.
  ///
  /// In en, this message translates to:
  /// **'Watch out for...'**
  String get fcSopWatchOut;

  /// No description provided for @fcAdvisoryNote.
  ///
  /// In en, this message translates to:
  /// **'Operational best-practice guide only — not a veterinary or agronomic diagnosis.'**
  String get fcAdvisoryNote;

  /// No description provided for @fcCareGuideLink.
  ///
  /// In en, this message translates to:
  /// **'Open Care Guide'**
  String get fcCareGuideLink;

  /// No description provided for @fcSopFeedTitle.
  ///
  /// In en, this message translates to:
  /// **'Livestock Feeding SOP'**
  String get fcSopFeedTitle;

  /// No description provided for @fcSopFeedStep1.
  ///
  /// In en, this message translates to:
  /// **'Clean the feed trough and remove any stale, wet, or moldy leftovers first.'**
  String get fcSopFeedStep1;

  /// No description provided for @fcSopFeedStep2.
  ///
  /// In en, this message translates to:
  /// **'Offer forage before concentrate so digestion and rumen pH stay steady.'**
  String get fcSopFeedStep2;

  /// No description provided for @fcSopFeedStep3.
  ///
  /// In en, this message translates to:
  /// **'Verify clean drinking water is full and flowing before leaving the pen.'**
  String get fcSopFeedStep3;

  /// No description provided for @fcSopFeedStep4.
  ///
  /// In en, this message translates to:
  /// **'If more than 20% of the prior meal remains, note it and check herd appetite.'**
  String get fcSopFeedStep4;

  /// No description provided for @fcSopFeedWatchOut.
  ///
  /// In en, this message translates to:
  /// **'Never dump fresh concentrate on top of sour or moldy leftover feed.'**
  String get fcSopFeedWatchOut;

  /// No description provided for @fcSopFeedNoteRuminant.
  ///
  /// In en, this message translates to:
  /// **'Ruminants (cattle/goat/sheep): keep 60–80% forage base and introduce concentrate gradually.'**
  String get fcSopFeedNoteRuminant;

  /// No description provided for @fcSopFeedNotePig.
  ///
  /// In en, this message translates to:
  /// **'Swine: keep wet/dry feeders clean and ensure constant nipple-drinker flow.'**
  String get fcSopFeedNotePig;

  /// No description provided for @fcSopFeedNotePoultry.
  ///
  /// In en, this message translates to:
  /// **'Poultry: spread feed evenly across pans/lines so all birds eat without crowding.'**
  String get fcSopFeedNotePoultry;

  /// No description provided for @fcSopSprayTitle.
  ///
  /// In en, this message translates to:
  /// **'Crop Spraying & Treatment SOP'**
  String get fcSopSprayTitle;

  /// No description provided for @fcSopSprayStep1.
  ///
  /// In en, this message translates to:
  /// **'Wear full PPE (gloves, mask/respirator, goggles, boots) before opening containers.'**
  String get fcSopSprayStep1;

  /// No description provided for @fcSopSprayStep2.
  ///
  /// In en, this message translates to:
  /// **'Check wind speed and rain window — avoid spraying in strong wind or before rain.'**
  String get fcSopSprayStep2;

  /// No description provided for @fcSopSprayStep3.
  ///
  /// In en, this message translates to:
  /// **'Check nozzle spray pattern and verify tank volume before mixing.'**
  String get fcSopSprayStep3;

  /// No description provided for @fcSopSprayStep4.
  ///
  /// In en, this message translates to:
  /// **'Record exact PHI days and mark the treated zone boundary clearly.'**
  String get fcSopSprayStep4;

  /// No description provided for @fcSopSprayWatchOut.
  ///
  /// In en, this message translates to:
  /// **'Never spray against the wind or skip triple-rinsing the tank and nozzle afterward.'**
  String get fcSopSprayWatchOut;

  /// No description provided for @fcSopWaterTitle.
  ///
  /// In en, this message translates to:
  /// **'Aquaculture Water Reading SOP'**
  String get fcSopWaterTitle;

  /// No description provided for @fcSopWaterStep1.
  ///
  /// In en, this message translates to:
  /// **'Sample 30–50 cm below the surface, away from aerators and water inlets.'**
  String get fcSopWaterStep1;

  /// No description provided for @fcSopWaterStep2.
  ///
  /// In en, this message translates to:
  /// **'Log DO early morning (daily low) and pH/temperature in the afternoon (daily peak).'**
  String get fcSopWaterStep2;

  /// No description provided for @fcSopWaterStep3.
  ///
  /// In en, this message translates to:
  /// **'Rinse the probe or test vial twice with pond water before taking a reading.'**
  String get fcSopWaterStep3;

  /// No description provided for @fcSopWaterStep4.
  ///
  /// In en, this message translates to:
  /// **'Observe surface gasping, lethargy, and water color while sampling.'**
  String get fcSopWaterStep4;

  /// No description provided for @fcSopWaterWatchOut.
  ///
  /// In en, this message translates to:
  /// **'Never enter 0 for an unmeasured parameter — leave it marked Missing.'**
  String get fcSopWaterWatchOut;

  /// No description provided for @fcSopHarvestTitle.
  ///
  /// In en, this message translates to:
  /// **'Crop Harvest SOP'**
  String get fcSopHarvestTitle;

  /// No description provided for @fcSopHarvestStep1.
  ///
  /// In en, this message translates to:
  /// **'Confirm any Pre-Harvest Interval (PHI) hold on this zone has cleared before cutting.'**
  String get fcSopHarvestStep1;

  /// No description provided for @fcSopHarvestStep2.
  ///
  /// In en, this message translates to:
  /// **'Harvest at target maturity and place produce in clean crates off bare soil.'**
  String get fcSopHarvestStep2;

  /// No description provided for @fcSopHarvestStep3.
  ///
  /// In en, this message translates to:
  /// **'Sort out damaged, pest-bored, or off-grade produce at the field edge.'**
  String get fcSopHarvestStep3;

  /// No description provided for @fcSopHarvestStep4.
  ///
  /// In en, this message translates to:
  /// **'Weigh or count crates accurately and log the harvest immediately.'**
  String get fcSopHarvestStep4;

  /// No description provided for @fcSopHarvestWatchOut.
  ///
  /// In en, this message translates to:
  /// **'Never mix produce from a PHI-held zone with cleared harvest lots.'**
  String get fcSopHarvestWatchOut;

  /// No description provided for @fcSopPalmTitle.
  ///
  /// In en, this message translates to:
  /// **'Oil Palm FFB Harvest SOP'**
  String get fcSopPalmTitle;

  /// No description provided for @fcSopPalmStep1.
  ///
  /// In en, this message translates to:
  /// **'Check ripeness (Fraksi 2–3 optimal: at least 1–2 loose fruits per kg or 10+ on the ground).'**
  String get fcSopPalmStep1;

  /// No description provided for @fcSopPalmStep2.
  ///
  /// In en, this message translates to:
  /// **'Cut ripe bunches with a clean short stalk (under 2.5 cm) and stack pruned fronds neatly.'**
  String get fcSopPalmStep2;

  /// No description provided for @fcSopPalmStep3.
  ///
  /// In en, this message translates to:
  /// **'Collect every loose fruit (brondolan) from the weeded circle and frond piles.'**
  String get fcSopPalmStep3;

  /// No description provided for @fcSopPalmStep4.
  ///
  /// In en, this message translates to:
  /// **'Confirm no active PHI hold on the block or zone before loading.'**
  String get fcSopPalmStep4;

  /// No description provided for @fcSopPalmWatchOut.
  ///
  /// In en, this message translates to:
  /// **'Never cut unripe black bunches (Fraksi 00) or leave brondolan uncollected.'**
  String get fcSopPalmWatchOut;

  /// No description provided for @fcGuideBcsButton.
  ///
  /// In en, this message translates to:
  /// **'BCS 1–5 Guide'**
  String get fcGuideBcsButton;

  /// No description provided for @fcGuideBcsTitle.
  ///
  /// In en, this message translates to:
  /// **'Body Condition Score (BCS 1–5)'**
  String get fcGuideBcsTitle;

  /// No description provided for @fcGuideBcsSubtitle.
  ///
  /// In en, this message translates to:
  /// **'Visual and tactile check on ribs, spine, and tailhead (advisory)'**
  String get fcGuideBcsSubtitle;

  /// No description provided for @fcBcs1Title.
  ///
  /// In en, this message translates to:
  /// **'1 · Emaciated'**
  String get fcBcs1Title;

  /// No description provided for @fcBcs1Cue.
  ///
  /// In en, this message translates to:
  /// **'Sharp spine & ribs visible; deep hollow at tailhead'**
  String get fcBcs1Cue;

  /// No description provided for @fcBcs1Detail.
  ///
  /// In en, this message translates to:
  /// **'Individual ribs, transverse processes, and hip bones protrude sharply with no palpable fat cover. Review feed intake, water access, and parasite/health checks.'**
  String get fcBcs1Detail;

  /// No description provided for @fcBcs2Title.
  ///
  /// In en, this message translates to:
  /// **'2 · Thin'**
  String get fcBcs2Title;

  /// No description provided for @fcBcs2Cue.
  ///
  /// In en, this message translates to:
  /// **'Ribs & hip bones easily felt; light muscle over spine'**
  String get fcBcs2Cue;

  /// No description provided for @fcBcs2Detail.
  ///
  /// In en, this message translates to:
  /// **'Ribs are visible or felt with zero pressure; slight hollow around tailhead. Consider increasing energy/forage density if herd is growing or lactating.'**
  String get fcBcs2Detail;

  /// No description provided for @fcBcs3Title.
  ///
  /// In en, this message translates to:
  /// **'3 · Ideal'**
  String get fcBcs3Title;

  /// No description provided for @fcBcs3Cue.
  ///
  /// In en, this message translates to:
  /// **'Ribs felt with gentle pressure; smooth spine & tailhead'**
  String get fcBcs3Cue;

  /// No description provided for @fcBcs3Detail.
  ///
  /// In en, this message translates to:
  /// **'Balanced fat cover over ribs and pelvis; smooth topline without deep hollows or patchy fat. Target range for healthy maintenance and breeding.'**
  String get fcBcs3Detail;

  /// No description provided for @fcBcs4Title.
  ///
  /// In en, this message translates to:
  /// **'4 · Fat'**
  String get fcBcs4Title;

  /// No description provided for @fcBcs4Cue.
  ///
  /// In en, this message translates to:
  /// **'Ribs hard to feel; thick fat pad around tailhead'**
  String get fcBcs4Cue;

  /// No description provided for @fcBcs4Detail.
  ///
  /// In en, this message translates to:
  /// **'Firm pressure needed to feel ribs; noticeable fat deposits around tailhead and brisket. Watch concentrate share to avoid metabolic strain.'**
  String get fcBcs4Detail;

  /// No description provided for @fcBcs5Title.
  ///
  /// In en, this message translates to:
  /// **'5 · Obese'**
  String get fcBcs5Title;

  /// No description provided for @fcBcs5Cue.
  ///
  /// In en, this message translates to:
  /// **'Ribs buried; heavy patchy fat & blocky frame'**
  String get fcBcs5Cue;

  /// No description provided for @fcBcs5Detail.
  ///
  /// In en, this message translates to:
  /// **'Ribs and hip bones cannot be felt; heavy fat rolls at tailhead and brisket. Rebalance ration toward higher forage and lower concentrate.'**
  String get fcBcs5Detail;

  /// No description provided for @fcGuidePalmButton.
  ///
  /// In en, this message translates to:
  /// **'Fraksi 00–5 Guide'**
  String get fcGuidePalmButton;

  /// No description provided for @fcGuidePalmTitle.
  ///
  /// In en, this message translates to:
  /// **'Oil Palm FFB Ripeness (Fraksi 00–5)'**
  String get fcGuidePalmTitle;

  /// No description provided for @fcGuidePalmSubtitle.
  ///
  /// In en, this message translates to:
  /// **'Check fruit color and loose-fruit (brondolan) count before cutting'**
  String get fcGuidePalmSubtitle;

  /// No description provided for @fcPalmOptimalBadge.
  ///
  /// In en, this message translates to:
  /// **'Optimal'**
  String get fcPalmOptimalBadge;

  /// No description provided for @fcPalmF00Title.
  ///
  /// In en, this message translates to:
  /// **'Fraksi 00 · Very Unripe'**
  String get fcPalmF00Title;

  /// No description provided for @fcPalmF00Cue.
  ///
  /// In en, this message translates to:
  /// **'Black/dark purple fruit · 0 loose fruits · Do not cut'**
  String get fcPalmF00Cue;

  /// No description provided for @fcPalmF01Title.
  ///
  /// In en, this message translates to:
  /// **'Fraksi 0 · Unripe'**
  String get fcPalmF01Title;

  /// No description provided for @fcPalmF01Cue.
  ///
  /// In en, this message translates to:
  /// **'Dark orange-black · 1–2 loose fruits · Leave on palm'**
  String get fcPalmF01Cue;

  /// No description provided for @fcPalmF1Title.
  ///
  /// In en, this message translates to:
  /// **'Fraksi 1 · Under-ripe'**
  String get fcPalmF1Title;

  /// No description provided for @fcPalmF1Cue.
  ///
  /// In en, this message translates to:
  /// **'Red-orange outer fruit · <10 loose fruits · Wait if possible'**
  String get fcPalmF1Cue;

  /// No description provided for @fcPalmF2Title.
  ///
  /// In en, this message translates to:
  /// **'Fraksi 2 · Optimal Ripe'**
  String get fcPalmF2Title;

  /// No description provided for @fcPalmF2Cue.
  ///
  /// In en, this message translates to:
  /// **'Bright orange-red · 10–25% outer fruit detached · Cut now'**
  String get fcPalmF2Cue;

  /// No description provided for @fcPalmF3Title.
  ///
  /// In en, this message translates to:
  /// **'Fraksi 3 · Optimal Ripe'**
  String get fcPalmF3Title;

  /// No description provided for @fcPalmF3Cue.
  ///
  /// In en, this message translates to:
  /// **'Deep orange-red · 25–50% outer fruit detached · Cut now'**
  String get fcPalmF3Cue;

  /// No description provided for @fcPalmF4Title.
  ///
  /// In en, this message translates to:
  /// **'Fraksi 4 · Over-ripe'**
  String get fcPalmF4Title;

  /// No description provided for @fcPalmF4Cue.
  ///
  /// In en, this message translates to:
  /// **'50–75% fruit detached · High free fatty acid risk · Collect all brondolan'**
  String get fcPalmF4Cue;

  /// No description provided for @fcPalmF5Title.
  ///
  /// In en, this message translates to:
  /// **'Fraksi 5 · Rotten / Over-aged'**
  String get fcPalmF5Title;

  /// No description provided for @fcPalmF5Cue.
  ///
  /// In en, this message translates to:
  /// **'>75% fruit detached · Inner fruits loose · Segregate & clean circle'**
  String get fcPalmF5Cue;

  /// No description provided for @fcGuidePondButton.
  ///
  /// In en, this message translates to:
  /// **'Water Color Guide'**
  String get fcGuidePondButton;

  /// No description provided for @fcGuidePondTitle.
  ///
  /// In en, this message translates to:
  /// **'Pond Water Color & Behavior'**
  String get fcGuidePondTitle;

  /// No description provided for @fcGuidePondSubtitle.
  ///
  /// In en, this message translates to:
  /// **'Eyes-first check alongside DO, pH, and NH3 readings'**
  String get fcGuidePondSubtitle;

  /// No description provided for @fcPondGreenTitle.
  ///
  /// In en, this message translates to:
  /// **'Bright Green / Olive Green'**
  String get fcPondGreenTitle;

  /// No description provided for @fcPondGreenCue.
  ///
  /// In en, this message translates to:
  /// **'Healthy phytoplankton balance — keep normal aeration & feeding.'**
  String get fcPondGreenCue;

  /// No description provided for @fcPondBrownTitle.
  ///
  /// In en, this message translates to:
  /// **'Brownish-Green / Tea Brown'**
  String get fcPondBrownTitle;

  /// No description provided for @fcPondBrownCue.
  ///
  /// In en, this message translates to:
  /// **'Healthy diatom/mixed bloom — common in well-buffered shrimp & fish ponds.'**
  String get fcPondBrownCue;

  /// No description provided for @fcPondDarkTitle.
  ///
  /// In en, this message translates to:
  /// **'Very Dark Green / Scum'**
  String get fcPondDarkTitle;

  /// No description provided for @fcPondDarkCue.
  ///
  /// In en, this message translates to:
  /// **'Heavy algae bloom — high risk of night DO crash and afternoon pH spike.'**
  String get fcPondDarkCue;

  /// No description provided for @fcPondClearTitle.
  ///
  /// In en, this message translates to:
  /// **'Clear / Pale Water'**
  String get fcPondClearTitle;

  /// No description provided for @fcPondClearCue.
  ///
  /// In en, this message translates to:
  /// **'Low plankton — sunlight reaches bottom, raising weed/benthic algae & temp swings.'**
  String get fcPondClearCue;

  /// No description provided for @fcPondRedTitle.
  ///
  /// In en, this message translates to:
  /// **'Reddish / Rust / Milky'**
  String get fcPondRedTitle;

  /// No description provided for @fcPondRedCue.
  ///
  /// In en, this message translates to:
  /// **'Bloom crash or suspended clay/organic load — check DO & NH3 immediately.'**
  String get fcPondRedCue;

  /// No description provided for @fcPondBehaviorTitle.
  ///
  /// In en, this message translates to:
  /// **'Fish & Shrimp Behavior Cues'**
  String get fcPondBehaviorTitle;

  /// No description provided for @fcPondBehaviorHealthy.
  ///
  /// In en, this message translates to:
  /// **'Healthy: active swimming mid-water, steady feed-tray clearing.'**
  String get fcPondBehaviorHealthy;

  /// No description provided for @fcPondBehaviorGasping.
  ///
  /// In en, this message translates to:
  /// **'Warning: morning surface piping/gasping — check DO & aerators now.'**
  String get fcPondBehaviorGasping;

  /// No description provided for @fcPondBehaviorLethargy.
  ///
  /// In en, this message translates to:
  /// **'Warning: crowding inlets, slow escape, or uneaten feed on tray.'**
  String get fcPondBehaviorLethargy;

  /// No description provided for @fcHelperButton.
  ///
  /// In en, this message translates to:
  /// **'Helper'**
  String get fcHelperButton;

  /// No description provided for @fcSprayCalcTitle.
  ///
  /// In en, this message translates to:
  /// **'Knapsack Sprayer Dilution'**
  String get fcSprayCalcTitle;

  /// No description provided for @fcSprayCalcSubtitle.
  ///
  /// In en, this message translates to:
  /// **'Pure offline math — blank inputs stay empty'**
  String get fcSprayCalcSubtitle;

  /// No description provided for @fcSprayTankVol.
  ///
  /// In en, this message translates to:
  /// **'Tank volume (L)'**
  String get fcSprayTankVol;

  /// No description provided for @fcSprayDosePerL.
  ///
  /// In en, this message translates to:
  /// **'Dose per liter (ml/L)'**
  String get fcSprayDosePerL;

  /// No description provided for @fcSprayTankCount.
  ///
  /// In en, this message translates to:
  /// **'Number of tanks'**
  String get fcSprayTankCount;

  /// No description provided for @fcSprayMlPerTank.
  ///
  /// In en, this message translates to:
  /// **'Product per tank'**
  String get fcSprayMlPerTank;

  /// No description provided for @fcSprayTotalMix.
  ///
  /// In en, this message translates to:
  /// **'Total product / spray mix'**
  String get fcSprayTotalMix;

  /// No description provided for @fcRationCalcTitle.
  ///
  /// In en, this message translates to:
  /// **'Ration Split Helper'**
  String get fcRationCalcTitle;

  /// No description provided for @fcRationCalcSubtitle.
  ///
  /// In en, this message translates to:
  /// **'Forage & concentrate split by headcount or total kg'**
  String get fcRationCalcSubtitle;

  /// No description provided for @fcRationModeHead.
  ///
  /// In en, this message translates to:
  /// **'By headcount'**
  String get fcRationModeHead;

  /// No description provided for @fcRationModeTotal.
  ///
  /// In en, this message translates to:
  /// **'By total kg'**
  String get fcRationModeTotal;

  /// No description provided for @fcRationHeadCount.
  ///
  /// In en, this message translates to:
  /// **'Head count'**
  String get fcRationHeadCount;

  /// No description provided for @fcRationKgPerHead.
  ///
  /// In en, this message translates to:
  /// **'Feed per head (kg)'**
  String get fcRationKgPerHead;

  /// No description provided for @fcRationTotalInput.
  ///
  /// In en, this message translates to:
  /// **'Total feed (kg)'**
  String get fcRationTotalInput;

  /// No description provided for @fcRationForagePct.
  ///
  /// In en, this message translates to:
  /// **'Forage share (%)'**
  String get fcRationForagePct;

  /// No description provided for @fcRationTotalOut.
  ///
  /// In en, this message translates to:
  /// **'Total ration'**
  String get fcRationTotalOut;

  /// No description provided for @fcRationForageOut.
  ///
  /// In en, this message translates to:
  /// **'Forage'**
  String get fcRationForageOut;

  /// No description provided for @fcRationConcOut.
  ///
  /// In en, this message translates to:
  /// **'Concentrate'**
  String get fcRationConcOut;

  /// No description provided for @fcCopyTotalToForm.
  ///
  /// In en, this message translates to:
  /// **'Copy total to form'**
  String get fcCopyTotalToForm;

  /// No description provided for @fcCopiedTotal.
  ///
  /// In en, this message translates to:
  /// **'Total copied to quantity field'**
  String get fcCopiedTotal;

  /// No description provided for @fcWhyButton.
  ///
  /// In en, this message translates to:
  /// **'Why?'**
  String get fcWhyButton;

  /// No description provided for @fcWhyMattersLabel.
  ///
  /// In en, this message translates to:
  /// **'Why this matters'**
  String get fcWhyMattersLabel;

  /// No description provided for @fcWhatToCheckLabel.
  ///
  /// In en, this message translates to:
  /// **'What to check next'**
  String get fcWhatToCheckLabel;

  /// No description provided for @fcWhyPhiHoldWhy.
  ///
  /// In en, this message translates to:
  /// **'Crop treatment residues take time to break down before safe harvest.'**
  String get fcWhyPhiHoldWhy;

  /// No description provided for @fcWhyPhiHoldCheck.
  ///
  /// In en, this message translates to:
  /// **'Check the PHI release date on this zone and delay harvest until cleared.'**
  String get fcWhyPhiHoldCheck;

  /// No description provided for @fcWhyPhiConflictWhy.
  ///
  /// In en, this message translates to:
  /// **'Harvesting inside an active Pre-Harvest Interval risks unsafe residue in the lot.'**
  String get fcWhyPhiConflictWhy;

  /// No description provided for @fcWhyPhiConflictCheck.
  ///
  /// In en, this message translates to:
  /// **'Verify the spray date and PHI days, and isolate any prematurely cut produce.'**
  String get fcWhyPhiConflictCheck;

  /// No description provided for @fcWhyRetroPhiWhy.
  ///
  /// In en, this message translates to:
  /// **'A backdated treatment overlaps a harvest already recorded in that PHI window.'**
  String get fcWhyRetroPhiWhy;

  /// No description provided for @fcWhyRetroPhiCheck.
  ///
  /// In en, this message translates to:
  /// **'Confirm the exact spray date and alert your supervisor to review the affected lot.'**
  String get fcWhyRetroPhiCheck;

  /// No description provided for @fcWhyWithdrawalWhy.
  ///
  /// In en, this message translates to:
  /// **'Veterinary medicine or vaccine withdrawal protects food safety and export compliance.'**
  String get fcWhyWithdrawalWhy;

  /// No description provided for @fcWhyWithdrawalCheck.
  ///
  /// In en, this message translates to:
  /// **'Wait until the withdrawal date passes before sending milk, eggs, or stock.'**
  String get fcWhyWithdrawalCheck;

  /// No description provided for @fcWhyRetroWithdrawalWhy.
  ///
  /// In en, this message translates to:
  /// **'A backdated treatment overlaps an output or harvest already logged in the hold window.'**
  String get fcWhyRetroWithdrawalWhy;

  /// No description provided for @fcWhyRetroWithdrawalCheck.
  ///
  /// In en, this message translates to:
  /// **'Verify the treatment date and notify your supervisor to quarantine the lot.'**
  String get fcWhyRetroWithdrawalCheck;

  /// No description provided for @fcWhyHeatMildWhy.
  ///
  /// In en, this message translates to:
  /// **'Elevated heat-index reduces feed intake and slows weight gain or milk yield.'**
  String get fcWhyHeatMildWhy;

  /// No description provided for @fcWhyHeatMildCheck.
  ///
  /// In en, this message translates to:
  /// **'Check shade, airflow, and cool clean drinking water in the pen.'**
  String get fcWhyHeatMildCheck;

  /// No description provided for @fcWhyHeatCritWhy.
  ///
  /// In en, this message translates to:
  /// **'Severe heat load can rapidly exhaust livestock and reduce survival.'**
  String get fcWhyHeatCritWhy;

  /// No description provided for @fcWhyHeatCritCheck.
  ///
  /// In en, this message translates to:
  /// **'Provide immediate shade, ventilation, and cool water; avoid handling at midday.'**
  String get fcWhyHeatCritCheck;

  /// No description provided for @fcWhyAppetiteWhy.
  ///
  /// In en, this message translates to:
  /// **'A sudden drop in feed intake is often an early sign of heat, water, or pen stress.'**
  String get fcWhyAppetiteWhy;

  /// No description provided for @fcWhyAppetiteCheck.
  ///
  /// In en, this message translates to:
  /// **'Inspect trough cleanliness, water flow, and individual animals for lethargy.'**
  String get fcWhyAppetiteCheck;

  /// No description provided for @fcWhyOvercrowdWhy.
  ///
  /// In en, this message translates to:
  /// **'High stocking density increases competition, heat buildup, and disease pressure.'**
  String get fcWhyOvercrowdWhy;

  /// No description provided for @fcWhyOvercrowdCheck.
  ///
  /// In en, this message translates to:
  /// **'Check pen headcount against capacity and plan a split or movement.'**
  String get fcWhyOvercrowdCheck;

  /// No description provided for @fcWhyAmmoniaWhy.
  ///
  /// In en, this message translates to:
  /// **'Un-ionized ammonia (NH3) rises with pH and temperature and stresses gills fast.'**
  String get fcWhyAmmoniaWhy;

  /// No description provided for @fcWhyAmmoniaCheck.
  ///
  /// In en, this message translates to:
  /// **'Pause or reduce feeding, check aeration, and review water exchange.'**
  String get fcWhyAmmoniaCheck;

  /// No description provided for @fcWhyDoWhy.
  ///
  /// In en, this message translates to:
  /// **'Low dissolved oxygen starves fish/shrimp and triggers surface gasping.'**
  String get fcWhyDoWhy;

  /// No description provided for @fcWhyDoCheck.
  ///
  /// In en, this message translates to:
  /// **'Verify aerators are running, reduce feed, and re-check DO at dawn.'**
  String get fcWhyDoCheck;

  /// No description provided for @fcWhyPhWhy.
  ///
  /// In en, this message translates to:
  /// **'Sharp pH swings stress gill function and increase ammonia toxicity.'**
  String get fcWhyPhWhy;

  /// No description provided for @fcWhyPhCheck.
  ///
  /// In en, this message translates to:
  /// **'Compare morning vs. afternoon pH and check plankton density or alkalinity.'**
  String get fcWhyPhCheck;

  /// No description provided for @fcWhyMoistureDropWhy.
  ///
  /// In en, this message translates to:
  /// **'A sudden soil moisture drop means water is leaving the root zone faster than expected.'**
  String get fcWhyMoistureDropWhy;

  /// No description provided for @fcWhyMoistureDropCheck.
  ///
  /// In en, this message translates to:
  /// **'Inspect irrigation lines for leaks, missed schedules, or sensor seating.'**
  String get fcWhyMoistureDropCheck;

  /// No description provided for @fcWhyClogLeakWhy.
  ///
  /// In en, this message translates to:
  /// **'Flow or pressure outside normal range points to a clogged emitter or burst line.'**
  String get fcWhyClogLeakWhy;

  /// No description provided for @fcWhyClogLeakCheck.
  ///
  /// In en, this message translates to:
  /// **'Walk the line to inspect valves, filters, emitters, and pressure gauges.'**
  String get fcWhyClogLeakCheck;

  /// No description provided for @fcWhyNutrientDefWhy.
  ///
  /// In en, this message translates to:
  /// **'Applied nutrients are below crop demand for the current growth stage.'**
  String get fcWhyNutrientDefWhy;

  /// No description provided for @fcWhyNutrientDefCheck.
  ///
  /// In en, this message translates to:
  /// **'Review recent fertilizer logs and confirm the next planned application.'**
  String get fcWhyNutrientDefCheck;

  /// No description provided for @fcWhyDataIncWhy.
  ///
  /// In en, this message translates to:
  /// **'Missing readings prevent reliable daily water, climate, or yield calculations.'**
  String get fcWhyDataIncWhy;

  /// No description provided for @fcWhyDataIncCheck.
  ///
  /// In en, this message translates to:
  /// **'Log the missing field readings or check whether the station sensor is offline.'**
  String get fcWhyDataIncCheck;

  /// No description provided for @fdHubTitle.
  ///
  /// In en, this message translates to:
  /// **'60-Second Field Drills'**
  String get fdHubTitle;

  /// No description provided for @fdHubSubtitle.
  ///
  /// In en, this message translates to:
  /// **'Short offline safety & SOP refreshers — advisory only'**
  String get fdHubSubtitle;

  /// No description provided for @fdBadgesEarnedCount.
  ///
  /// In en, this message translates to:
  /// **'{earned} / {total} Badges Earned'**
  String fdBadgesEarnedCount(int earned, int total);

  /// No description provided for @fdProfileTileTitle.
  ///
  /// In en, this message translates to:
  /// **'Field Drills'**
  String get fdProfileTileTitle;

  /// No description provided for @fdProfileTileSubtitle.
  ///
  /// In en, this message translates to:
  /// **'60-second offline refreshers & skill badges'**
  String get fdProfileTileSubtitle;

  /// No description provided for @fdProfileBadgeCount.
  ///
  /// In en, this message translates to:
  /// **'{earned} / {total} badges'**
  String fdProfileBadgeCount(int earned, int total);

  /// No description provided for @fdCareGuideCta.
  ///
  /// In en, this message translates to:
  /// **'Try a 60s Field Drill'**
  String get fdCareGuideCta;

  /// No description provided for @fdDurationTag.
  ///
  /// In en, this message translates to:
  /// **'~60s'**
  String get fdDurationTag;

  /// No description provided for @fdBadgeEarned.
  ///
  /// In en, this message translates to:
  /// **'Badge Earned'**
  String get fdBadgeEarned;

  /// No description provided for @fdNotStarted.
  ///
  /// In en, this message translates to:
  /// **'Not started'**
  String get fdNotStarted;

  /// No description provided for @fdBestScore.
  ///
  /// In en, this message translates to:
  /// **'Best: {score}/{total}'**
  String fdBestScore(int score, int total);

  /// No description provided for @fdStartButton.
  ///
  /// In en, this message translates to:
  /// **'Start'**
  String get fdStartButton;

  /// No description provided for @fdPracticeAgainButton.
  ///
  /// In en, this message translates to:
  /// **'Practice Again'**
  String get fdPracticeAgainButton;

  /// No description provided for @fdQuestionProgress.
  ///
  /// In en, this message translates to:
  /// **'{current} / {total}'**
  String fdQuestionProgress(int current, int total);

  /// No description provided for @fdFeedbackCorrect.
  ///
  /// In en, this message translates to:
  /// **'Right on!'**
  String get fdFeedbackCorrect;

  /// No description provided for @fdFeedbackReview.
  ///
  /// In en, this message translates to:
  /// **'Good check — here is why:'**
  String get fdFeedbackReview;

  /// No description provided for @fdNextButton.
  ///
  /// In en, this message translates to:
  /// **'Next'**
  String get fdNextButton;

  /// No description provided for @fdFinishButton.
  ///
  /// In en, this message translates to:
  /// **'See Result'**
  String get fdFinishButton;

  /// No description provided for @fdResultTitlePassed.
  ///
  /// In en, this message translates to:
  /// **'Skill Badge Earned!'**
  String get fdResultTitlePassed;

  /// No description provided for @fdResultTitleRetry.
  ///
  /// In en, this message translates to:
  /// **'Good Effort — Keep Practicing'**
  String get fdResultTitleRetry;

  /// No description provided for @fdResultScore.
  ///
  /// In en, this message translates to:
  /// **'Score: {score} / {total}'**
  String fdResultScore(int score, int total);

  /// No description provided for @fdResultPassedBody.
  ///
  /// In en, this message translates to:
  /// **'You scored 3/3 and earned this local skill badge.'**
  String get fdResultPassedBody;

  /// No description provided for @fdResultRetryBody.
  ///
  /// In en, this message translates to:
  /// **'Score 3/3 to earn the badge. Review the steps and try again anytime.'**
  String get fdResultRetryBody;

  /// No description provided for @fdTryAgainButton.
  ///
  /// In en, this message translates to:
  /// **'Try Again'**
  String get fdTryAgainButton;

  /// No description provided for @fdDoneButton.
  ///
  /// In en, this message translates to:
  /// **'Done'**
  String get fdDoneButton;

  /// No description provided for @fdOpenCareGuideButton.
  ///
  /// In en, this message translates to:
  /// **'Open Care Guide'**
  String get fdOpenCareGuideButton;

  /// No description provided for @fdDomainCrop.
  ///
  /// In en, this message translates to:
  /// **'Crops'**
  String get fdDomainCrop;

  /// No description provided for @fdDomainLivestock.
  ///
  /// In en, this message translates to:
  /// **'Livestock'**
  String get fdDomainLivestock;

  /// No description provided for @fdDomainAqua.
  ///
  /// In en, this message translates to:
  /// **'Aquaculture'**
  String get fdDomainAqua;

  /// No description provided for @fdDomainRecords.
  ///
  /// In en, this message translates to:
  /// **'Field Records'**
  String get fdDomainRecords;

  /// No description provided for @fdD1Title.
  ///
  /// In en, this message translates to:
  /// **'Safe Spraying & PHI'**
  String get fdD1Title;

  /// No description provided for @fdD1Badge.
  ///
  /// In en, this message translates to:
  /// **'Safe Sprayer'**
  String get fdD1Badge;

  /// No description provided for @fdD1Q1.
  ///
  /// In en, this message translates to:
  /// **'Before opening a crop spray bottle, what is the first safety check?'**
  String get fdD1Q1;

  /// No description provided for @fdD1Q1A.
  ///
  /// In en, this message translates to:
  /// **'Put on full PPE: gloves, mask/respirator, goggles, and boots.'**
  String get fdD1Q1A;

  /// No description provided for @fdD1Q1B.
  ///
  /// In en, this message translates to:
  /// **'Mix the concentrate directly with bare hands to feel thickness.'**
  String get fdD1Q1B;

  /// No description provided for @fdD1Q1C.
  ///
  /// In en, this message translates to:
  /// **'Wait until after spraying to put on a mask.'**
  String get fdD1Q1C;

  /// No description provided for @fdD1Q1Why.
  ///
  /// In en, this message translates to:
  /// **'Concentrated spray products absorb fastest through skin and eyes during mixing.'**
  String get fdD1Q1Why;

  /// No description provided for @fdD1Q2.
  ///
  /// In en, this message translates to:
  /// **'When should you hold off on spraying a crop zone?'**
  String get fdD1Q2;

  /// No description provided for @fdD1Q2A.
  ///
  /// In en, this message translates to:
  /// **'Early morning when leaves are dry and wind is calm.'**
  String get fdD1Q2A;

  /// No description provided for @fdD1Q2B.
  ///
  /// In en, this message translates to:
  /// **'During strong wind or right before heavy rain.'**
  String get fdD1Q2B;

  /// No description provided for @fdD1Q2C.
  ///
  /// In en, this message translates to:
  /// **'When the knapsack tank is half full.'**
  String get fdD1Q2C;

  /// No description provided for @fdD1Q2Why.
  ///
  /// In en, this message translates to:
  /// **'Wind carries drift onto neighboring blocks, and rain washes product off before it works.'**
  String get fdD1Q2Why;

  /// No description provided for @fdD1Q3.
  ///
  /// In en, this message translates to:
  /// **'What does an active PHI (Pre-Harvest Interval) hold mean?'**
  String get fdD1Q3;

  /// No description provided for @fdD1Q3A.
  ///
  /// In en, this message translates to:
  /// **'Spray the block one more time before picking.'**
  String get fdD1Q3A;

  /// No description provided for @fdD1Q3B.
  ///
  /// In en, this message translates to:
  /// **'Wait until the PHI release date passes before harvesting.'**
  String get fdD1Q3B;

  /// No description provided for @fdD1Q3C.
  ///
  /// In en, this message translates to:
  /// **'Mix harvested crates from held and cleared zones together.'**
  String get fdD1Q3C;

  /// No description provided for @fdD1Q3Why.
  ///
  /// In en, this message translates to:
  /// **'PHI gives treatment residues time to break down so harvested produce stays safe.'**
  String get fdD1Q3Why;

  /// No description provided for @fdD2Title.
  ///
  /// In en, this message translates to:
  /// **'Smart Livestock Feeding'**
  String get fdD2Title;

  /// No description provided for @fdD2Badge.
  ///
  /// In en, this message translates to:
  /// **'Smart Feeder'**
  String get fdD2Badge;

  /// No description provided for @fdD2Q1.
  ///
  /// In en, this message translates to:
  /// **'In what order should ruminants receive forage and concentrate?'**
  String get fdD2Q1;

  /// No description provided for @fdD2Q1A.
  ///
  /// In en, this message translates to:
  /// **'Offer forage before concentrate.'**
  String get fdD2Q1A;

  /// No description provided for @fdD2Q1B.
  ///
  /// In en, this message translates to:
  /// **'Dump concentrate on top of wet leftover feed.'**
  String get fdD2Q1B;

  /// No description provided for @fdD2Q1C.
  ///
  /// In en, this message translates to:
  /// **'Skip forage completely when animals look hungry.'**
  String get fdD2Q1C;

  /// No description provided for @fdD2Q1Why.
  ///
  /// In en, this message translates to:
  /// **'Forage first buffers rumen pH and prevents digestive upset from sudden concentrate.'**
  String get fdD2Q1Why;

  /// No description provided for @fdD2Q2.
  ///
  /// In en, this message translates to:
  /// **'Before pouring fresh feed into a trough, what must you check?'**
  String get fdD2Q2;

  /// No description provided for @fdD2Q2A.
  ///
  /// In en, this message translates to:
  /// **'That yesterday\'s sour or moldy leftovers are cleared and clean water is full.'**
  String get fdD2Q2A;

  /// No description provided for @fdD2Q2B.
  ///
  /// In en, this message translates to:
  /// **'That the trough is completely dry of drinking water nearby.'**
  String get fdD2Q2B;

  /// No description provided for @fdD2Q2C.
  ///
  /// In en, this message translates to:
  /// **'That no other pen has been fed yet.'**
  String get fdD2Q2C;

  /// No description provided for @fdD2Q2Why.
  ///
  /// In en, this message translates to:
  /// **'Moldy leftovers spoil fresh feed and low water immediately cuts feed intake.'**
  String get fdD2Q2Why;

  /// No description provided for @fdD2Q3.
  ///
  /// In en, this message translates to:
  /// **'More than 20% of the prior meal is still in the trough. What should you do?'**
  String get fdD2Q3;

  /// No description provided for @fdD2Q3A.
  ///
  /// In en, this message translates to:
  /// **'Pile double the usual ration on top.'**
  String get fdD2Q3A;

  /// No description provided for @fdD2Q3B.
  ///
  /// In en, this message translates to:
  /// **'Note the leftover feed and check water, heat, and herd appetite.'**
  String get fdD2Q3B;

  /// No description provided for @fdD2Q3C.
  ///
  /// In en, this message translates to:
  /// **'Log 0 kg fed without checking the pen.'**
  String get fdD2Q3C;

  /// No description provided for @fdD2Q3Why.
  ///
  /// In en, this message translates to:
  /// **'Sudden >20% refusals are an early signal of heat stress, water trouble, or health stress.'**
  String get fdD2Q3Why;

  /// No description provided for @fdD3Title.
  ///
  /// In en, this message translates to:
  /// **'Heat Stress & Withdrawal Safety'**
  String get fdD3Title;

  /// No description provided for @fdD3Badge.
  ///
  /// In en, this message translates to:
  /// **'Herd Protector'**
  String get fdD3Badge;

  /// No description provided for @fdD3Q1.
  ///
  /// In en, this message translates to:
  /// **'Which sign is an early cue of heat stress in cattle or goats?'**
  String get fdD3Q1;

  /// No description provided for @fdD3Q1A.
  ///
  /// In en, this message translates to:
  /// **'Calm chewing while resting in shade.'**
  String get fdD3Q1A;

  /// No description provided for @fdD3Q1B.
  ///
  /// In en, this message translates to:
  /// **'Rapid open-mouth panting and crowding near water.'**
  String get fdD3Q1B;

  /// No description provided for @fdD3Q1C.
  ///
  /// In en, this message translates to:
  /// **'Steady weight gain after morning feeding.'**
  String get fdD3Q1C;

  /// No description provided for @fdD3Q1Why.
  ///
  /// In en, this message translates to:
  /// **'Rapid panting and bunching near drinkers show heat load before severe exhaustion sets in.'**
  String get fdD3Q1Why;

  /// No description provided for @fdD3Q2.
  ///
  /// In en, this message translates to:
  /// **'A herd\'s appetite drops suddenly on a hot afternoon. What is the first check?'**
  String get fdD3Q2;

  /// No description provided for @fdD3Q2A.
  ///
  /// In en, this message translates to:
  /// **'Move the whole herd across the farm at midday.'**
  String get fdD3Q2A;

  /// No description provided for @fdD3Q2B.
  ///
  /// In en, this message translates to:
  /// **'Check shade, airflow, and cool clean drinking water access.'**
  String get fdD3Q2B;

  /// No description provided for @fdD3Q2C.
  ///
  /// In en, this message translates to:
  /// **'Remove drinking water until evening.'**
  String get fdD3Q2C;

  /// No description provided for @fdD3Q2Why.
  ///
  /// In en, this message translates to:
  /// **'Immediate shade, ventilation, and cool water relieve heat load without extra handling stress.'**
  String get fdD3Q2Why;

  /// No description provided for @fdD3Q3.
  ///
  /// In en, this message translates to:
  /// **'Why are milk, eggs, or live sales blocked during an active withdrawal period?'**
  String get fdD3Q3;

  /// No description provided for @fdD3Q3A.
  ///
  /// In en, this message translates to:
  /// **'Medicine residues need time to clear so food products remain safe.'**
  String get fdD3Q3A;

  /// No description provided for @fdD3Q3B.
  ///
  /// In en, this message translates to:
  /// **'To save transport fuel for the week.'**
  String get fdD3Q3B;

  /// No description provided for @fdD3Q3C.
  ///
  /// In en, this message translates to:
  /// **'Because the scale cannot weigh treated animals.'**
  String get fdD3Q3C;

  /// No description provided for @fdD3Q3Why.
  ///
  /// In en, this message translates to:
  /// **'Withdrawal windows protect consumers and keep farm lots compliant.'**
  String get fdD3Q3Why;

  /// No description provided for @fdD4Title.
  ///
  /// In en, this message translates to:
  /// **'Oil Palm Ripeness & Loose Fruit'**
  String get fdD4Title;

  /// No description provided for @fdD4Badge.
  ///
  /// In en, this message translates to:
  /// **'Palm Grader'**
  String get fdD4Badge;

  /// No description provided for @fdD4Q1.
  ///
  /// In en, this message translates to:
  /// **'Which FFB fraction is optimal for oil palm harvesting?'**
  String get fdD4Q1;

  /// No description provided for @fdD4Q1A.
  ///
  /// In en, this message translates to:
  /// **'Fraksi 00 (all black, zero loose fruits).'**
  String get fdD4Q1A;

  /// No description provided for @fdD4Q1B.
  ///
  /// In en, this message translates to:
  /// **'Fraksi 2–3 (bright orange-red with 10–50% outer fruit detached).'**
  String get fdD4Q1B;

  /// No description provided for @fdD4Q1C.
  ///
  /// In en, this message translates to:
  /// **'Fraksi 5 (rotten, >75% detached).'**
  String get fdD4Q1C;

  /// No description provided for @fdD4Q1Why.
  ///
  /// In en, this message translates to:
  /// **'Fraksi 2–3 gives peak oil extraction without high free fatty acids.'**
  String get fdD4Q1Why;

  /// No description provided for @fdD4Q2.
  ///
  /// In en, this message translates to:
  /// **'After cutting a ripe bunch, what must happen to the loose fruits (brondolan)?'**
  String get fdD4Q2;

  /// No description provided for @fdD4Q2A.
  ///
  /// In en, this message translates to:
  /// **'Leave them in the frond stack so they decompose.'**
  String get fdD4Q2A;

  /// No description provided for @fdD4Q2B.
  ///
  /// In en, this message translates to:
  /// **'Collect every brondolan from the circle and frond piles.'**
  String get fdD4Q2B;

  /// No description provided for @fdD4Q2C.
  ///
  /// In en, this message translates to:
  /// **'Only collect brondolan on Fridays.'**
  String get fdD4Q2C;

  /// No description provided for @fdD4Q2Why.
  ///
  /// In en, this message translates to:
  /// **'Brondolan carries the highest oil content; leaving it behind is direct yield loss.'**
  String get fdD4Q2Why;

  /// No description provided for @fdD4Q3.
  ///
  /// In en, this message translates to:
  /// **'Before loading harvested bunches from a palm block, what should you confirm?'**
  String get fdD4Q3;

  /// No description provided for @fdD4Q3A.
  ///
  /// In en, this message translates to:
  /// **'That no active PHI hold applies to the block or zone.'**
  String get fdD4Q3A;

  /// No description provided for @fdD4Q3B.
  ///
  /// In en, this message translates to:
  /// **'That the stalk is left at least 15 cm long.'**
  String get fdD4Q3B;

  /// No description provided for @fdD4Q3C.
  ///
  /// In en, this message translates to:
  /// **'That unripe Fraksi 00 bunches are added to fill the truck.'**
  String get fdD4Q3C;

  /// No description provided for @fdD4Q3Why.
  ///
  /// In en, this message translates to:
  /// **'PHI clearance ensures treated blocks are never mixed into mill deliveries.'**
  String get fdD4Q3Why;

  /// No description provided for @fdD5Title.
  ///
  /// In en, this message translates to:
  /// **'Pond Water & Fish/Shrimp Stress'**
  String get fdD5Title;

  /// No description provided for @fdD5Badge.
  ///
  /// In en, this message translates to:
  /// **'Pond Steward'**
  String get fdD5Badge;

  /// No description provided for @fdD5Q1.
  ///
  /// In en, this message translates to:
  /// **'When is the best time to sample pond Dissolved Oxygen (DO) for daily low?'**
  String get fdD5Q1;

  /// No description provided for @fdD5Q1A.
  ///
  /// In en, this message translates to:
  /// **'Early morning before sunrise or just at dawn.'**
  String get fdD5Q1A;

  /// No description provided for @fdD5Q1B.
  ///
  /// In en, this message translates to:
  /// **'Mid-afternoon in bright sunlight.'**
  String get fdD5Q1B;

  /// No description provided for @fdD5Q1C.
  ///
  /// In en, this message translates to:
  /// **'Only after heavy feeding at noon.'**
  String get fdD5Q1C;

  /// No description provided for @fdD5Q1Why.
  ///
  /// In en, this message translates to:
  /// **'Algae and pond life consume oxygen all night, making dawn DO the critical safety check.'**
  String get fdD5Q1Why;

  /// No description provided for @fdD5Q2.
  ///
  /// In en, this message translates to:
  /// **'Fish are gasping at the surface at dawn. What should you check first?'**
  String get fdD5Q2;

  /// No description provided for @fdD5Q2A.
  ///
  /// In en, this message translates to:
  /// **'Pour double feed to distract them.'**
  String get fdD5Q2A;

  /// No description provided for @fdD5Q2B.
  ///
  /// In en, this message translates to:
  /// **'Verify aerators are running, pause feed, and measure DO.'**
  String get fdD5Q2B;

  /// No description provided for @fdD5Q2C.
  ///
  /// In en, this message translates to:
  /// **'Enter 0 for DO because you did not bring the meter.'**
  String get fdD5Q2C;

  /// No description provided for @fdD5Q2Why.
  ///
  /// In en, this message translates to:
  /// **'Surface piping signals low DO; running aerators and pausing feed prevents further oxygen drop.'**
  String get fdD5Q2Why;

  /// No description provided for @fdD5Q3.
  ///
  /// In en, this message translates to:
  /// **'Pond water turns very dark green with surface scum or suddenly reddish-rust. What does this warn?'**
  String get fdD5Q3;

  /// No description provided for @fdD5Q3A.
  ///
  /// In en, this message translates to:
  /// **'Plankton is perfectly balanced for extra stocking.'**
  String get fdD5Q3A;

  /// No description provided for @fdD5Q3B.
  ///
  /// In en, this message translates to:
  /// **'Heavy bloom or bloom crash risking night DO drop and NH3 stress.'**
  String get fdD5Q3B;

  /// No description provided for @fdD5Q3C.
  ///
  /// In en, this message translates to:
  /// **'Water temperature is frozen.'**
  String get fdD5Q3C;

  /// No description provided for @fdD5Q3Why.
  ///
  /// In en, this message translates to:
  /// **'Over-dense or crashing blooms destabilize DO and ammonia quickly.'**
  String get fdD5Q3Why;

  /// No description provided for @fdD6Title.
  ///
  /// In en, this message translates to:
  /// **'Honest Field Records (Zero vs. Missing)'**
  String get fdD6Title;

  /// No description provided for @fdD6Badge.
  ///
  /// In en, this message translates to:
  /// **'Data Steward'**
  String get fdD6Badge;

  /// No description provided for @fdD6Q1.
  ///
  /// In en, this message translates to:
  /// **'You did not measure pond ammonia (NH3) today because the kit ran out. What should you record?'**
  String get fdD6Q1;

  /// No description provided for @fdD6Q1A.
  ///
  /// In en, this message translates to:
  /// **'Leave it marked Missing (blank), never type 0.'**
  String get fdD6Q1A;

  /// No description provided for @fdD6Q1B.
  ///
  /// In en, this message translates to:
  /// **'Type 0 so the form looks complete.'**
  String get fdD6Q1B;

  /// No description provided for @fdD6Q1C.
  ///
  /// In en, this message translates to:
  /// **'Copy yesterday\'s number without measuring.'**
  String get fdD6Q1C;

  /// No description provided for @fdD6Q1Why.
  ///
  /// In en, this message translates to:
  /// **'0 means measured zero ammonia; Missing tells the farm system no test was done.'**
  String get fdD6Q1Why;

  /// No description provided for @fdD6Q2.
  ///
  /// In en, this message translates to:
  /// **'Why must treatment and spray dates be logged on the actual day they happened?'**
  String get fdD6Q2;

  /// No description provided for @fdD6Q2A.
  ///
  /// In en, this message translates to:
  /// **'So PHI and withdrawal holds calculate accurately without retroactive conflicts.'**
  String get fdD6Q2A;

  /// No description provided for @fdD6Q2B.
  ///
  /// In en, this message translates to:
  /// **'Because offline phones cannot save dates.'**
  String get fdD6Q2B;

  /// No description provided for @fdD6Q2C.
  ///
  /// In en, this message translates to:
  /// **'To make the chart look prettier.'**
  String get fdD6Q2C;

  /// No description provided for @fdD6Q2Why.
  ///
  /// In en, this message translates to:
  /// **'Accurate dates prevent accidental harvests inside an active safety hold.'**
  String get fdD6Q2Why;

  /// No description provided for @fdD6Q3.
  ///
  /// In en, this message translates to:
  /// **'You save a field log while offline with zero signal. What should you do?'**
  String get fdD6Q3;

  /// No description provided for @fdD6Q3A.
  ///
  /// In en, this message translates to:
  /// **'Delete it and re-enter it three times when signal returns.'**
  String get fdD6Q3A;

  /// No description provided for @fdD6Q3B.
  ///
  /// In en, this message translates to:
  /// **'Leave it in the offline queue — it syncs safely once with its idempotency key.'**
  String get fdD6Q3B;

  /// No description provided for @fdD6Q3C.
  ///
  /// In en, this message translates to:
  /// **'Turn off the phone immediately.'**
  String get fdD6Q3C;

  /// No description provided for @fdD6Q3Why.
  ///
  /// In en, this message translates to:
  /// **'Queued records carry a unique key so syncing later never creates duplicates.'**
  String get fdD6Q3Why;

  /// No description provided for @draftRestored.
  ///
  /// In en, this message translates to:
  /// **'Draft restored'**
  String get draftRestored;

  /// No description provided for @draftClear.
  ///
  /// In en, this message translates to:
  /// **'Clear'**
  String get draftClear;

  /// No description provided for @waterAdviceTitle.
  ///
  /// In en, this message translates to:
  /// **'Water advice'**
  String get waterAdviceTitle;

  /// No description provided for @waterAdviceMoisture.
  ///
  /// In en, this message translates to:
  /// **'Soil moisture'**
  String get waterAdviceMoisture;

  /// No description provided for @waterAdviceRecommended.
  ///
  /// In en, this message translates to:
  /// **'Recommended irrigation'**
  String get waterAdviceRecommended;

  /// No description provided for @waterAdviceRunTime.
  ///
  /// In en, this message translates to:
  /// **'Estimated run time'**
  String get waterAdviceRunTime;

  /// No description provided for @waterAdviceMinutes.
  ///
  /// In en, this message translates to:
  /// **'{minutes} min'**
  String waterAdviceMinutes(String minutes);

  /// No description provided for @waterAdviceMoistureDate.
  ///
  /// In en, this message translates to:
  /// **'Moisture from {date}'**
  String waterAdviceMoistureDate(String date);

  /// No description provided for @waterAdviceCalculated.
  ///
  /// In en, this message translates to:
  /// **'Calculated for {date}'**
  String waterAdviceCalculated(String date);

  /// No description provided for @waterAdviceNotCalculated.
  ///
  /// In en, this message translates to:
  /// **'Not calculated yet'**
  String get waterAdviceNotCalculated;

  /// No description provided for @waterSourceMeasured.
  ///
  /// In en, this message translates to:
  /// **'Measured'**
  String get waterSourceMeasured;

  /// No description provided for @waterSourceImported.
  ///
  /// In en, this message translates to:
  /// **'Imported'**
  String get waterSourceImported;

  /// No description provided for @waterSourceEstimated.
  ///
  /// In en, this message translates to:
  /// **'Estimated'**
  String get waterSourceEstimated;

  /// No description provided for @waterSourceCarried.
  ///
  /// In en, this message translates to:
  /// **'Carried forward'**
  String get waterSourceCarried;

  /// No description provided for @waterSourceMissing.
  ///
  /// In en, this message translates to:
  /// **'Not recorded'**
  String get waterSourceMissing;

  /// No description provided for @stillMissingAllZones.
  ///
  /// In en, this message translates to:
  /// **'Show all {count} zones'**
  String stillMissingAllZones(int count);

  /// No description provided for @stillMissingAllHerds.
  ///
  /// In en, this message translates to:
  /// **'Show all {count} herds'**
  String stillMissingAllHerds(int count);

  /// No description provided for @stillMissingTitle.
  ///
  /// In en, this message translates to:
  /// **'Still missing today'**
  String get stillMissingTitle;

  /// No description provided for @stillMissingNone.
  ///
  /// In en, this message translates to:
  /// **'Nothing is missing today.'**
  String get stillMissingNone;

  /// No description provided for @stillMissingReading.
  ///
  /// In en, this message translates to:
  /// **'No reading yet today'**
  String get stillMissingReading;

  /// No description provided for @stillMissingFeeding.
  ///
  /// In en, this message translates to:
  /// **'No feeding recorded today'**
  String get stillMissingFeeding;

  /// No description provided for @sentTodayTitle.
  ///
  /// In en, this message translates to:
  /// **'Sent today'**
  String get sentTodayTitle;

  /// No description provided for @sentTodayEmpty.
  ///
  /// In en, this message translates to:
  /// **'Nothing has been confirmed by the server today.'**
  String get sentTodayEmpty;

  /// No description provided for @sentSynced.
  ///
  /// In en, this message translates to:
  /// **'Synced'**
  String get sentSynced;

  /// No description provided for @syncItemAquaReading.
  ///
  /// In en, this message translates to:
  /// **'Water quality reading'**
  String get syncItemAquaReading;

  /// No description provided for @syncItemAquaPrepLog.
  ///
  /// In en, this message translates to:
  /// **'Pond preparation log'**
  String get syncItemAquaPrepLog;

  /// No description provided for @syncItemAquaEvent.
  ///
  /// In en, this message translates to:
  /// **'Aquaculture event'**
  String get syncItemAquaEvent;

  /// No description provided for @aquaTabPrep.
  ///
  /// In en, this message translates to:
  /// **'Prep'**
  String get aquaTabPrep;

  /// No description provided for @aquaTabHealth.
  ///
  /// In en, this message translates to:
  /// **'Health'**
  String get aquaTabHealth;

  /// No description provided for @aquaHealthHint.
  ///
  /// In en, this message translates to:
  /// **'Observational, non-diagnostic records saved offline until synced. Positive withdrawal days hold cohort harvests.'**
  String get aquaHealthHint;

  /// No description provided for @aquaHealthCohort.
  ///
  /// In en, this message translates to:
  /// **'Cohort (optional)'**
  String get aquaHealthCohort;

  /// No description provided for @aquaHealthNone.
  ///
  /// In en, this message translates to:
  /// **'None'**
  String get aquaHealthNone;

  /// No description provided for @aquaHealthVisitor.
  ///
  /// In en, this message translates to:
  /// **'Visitor name'**
  String get aquaHealthVisitor;

  /// No description provided for @aquaHealthVisitType.
  ///
  /// In en, this message translates to:
  /// **'Visit type'**
  String get aquaHealthVisitType;

  /// No description provided for @aquaHealthWithdrawalDays.
  ///
  /// In en, this message translates to:
  /// **'Withdrawal days (optional)'**
  String get aquaHealthWithdrawalDays;

  /// No description provided for @aquaHealthObservations.
  ///
  /// In en, this message translates to:
  /// **'Observations'**
  String get aquaHealthObservations;

  /// No description provided for @aquaHealthNotes.
  ///
  /// In en, this message translates to:
  /// **'Non-diagnostic notes'**
  String get aquaHealthNotes;

  /// No description provided for @aquaHealthActions.
  ///
  /// In en, this message translates to:
  /// **'Recommended actions'**
  String get aquaHealthActions;

  /// No description provided for @aquaHealthSave.
  ///
  /// In en, this message translates to:
  /// **'Save health visit'**
  String get aquaHealthSave;

  /// No description provided for @aquaHealthSaved.
  ///
  /// In en, this message translates to:
  /// **'Health visit queued.'**
  String get aquaHealthSaved;

  /// No description provided for @aquaHealthRoutineCheck.
  ///
  /// In en, this message translates to:
  /// **'Routine check'**
  String get aquaHealthRoutineCheck;

  /// No description provided for @aquaHealthMortality.
  ///
  /// In en, this message translates to:
  /// **'Mortality investigation'**
  String get aquaHealthMortality;

  /// No description provided for @aquaHealthWaterIncident.
  ///
  /// In en, this message translates to:
  /// **'Water incident'**
  String get aquaHealthWaterIncident;

  /// No description provided for @aquaHealthTreatmentFollowup.
  ///
  /// In en, this message translates to:
  /// **'Treatment follow-up'**
  String get aquaHealthTreatmentFollowup;

  /// No description provided for @aquaHealthBiosecurity.
  ///
  /// In en, this message translates to:
  /// **'Biosecurity'**
  String get aquaHealthBiosecurity;

  /// No description provided for @aquaHealthOther.
  ///
  /// In en, this message translates to:
  /// **'Other'**
  String get aquaHealthOther;

  /// No description provided for @aquaPrepHint.
  ///
  /// In en, this message translates to:
  /// **'Saved offline until synced. Blank quantities stay missing (never zero).'**
  String get aquaPrepHint;

  /// No description provided for @aquaPrepActivity.
  ///
  /// In en, this message translates to:
  /// **'Activity'**
  String get aquaPrepActivity;

  /// No description provided for @aquaPrepPreviousCohort.
  ///
  /// In en, this message translates to:
  /// **'Previous cohort (optional)'**
  String get aquaPrepPreviousCohort;

  /// No description provided for @aquaPrepNextCohort.
  ///
  /// In en, this message translates to:
  /// **'Next cohort (optional)'**
  String get aquaPrepNextCohort;

  /// No description provided for @aquaPrepNoneCohort.
  ///
  /// In en, this message translates to:
  /// **'None'**
  String get aquaPrepNoneCohort;

  /// No description provided for @aquaPrepQuantity.
  ///
  /// In en, this message translates to:
  /// **'Quantity'**
  String get aquaPrepQuantity;

  /// No description provided for @aquaPrepUom.
  ///
  /// In en, this message translates to:
  /// **'Unit (e.g. kg, L)'**
  String get aquaPrepUom;

  /// No description provided for @aquaPrepExchangePct.
  ///
  /// In en, this message translates to:
  /// **'Water exchange (%)'**
  String get aquaPrepExchangePct;

  /// No description provided for @aquaPrepExchangePctInvalid.
  ///
  /// In en, this message translates to:
  /// **'Water exchange must be between 0 and 100%.'**
  String get aquaPrepExchangePctInvalid;

  /// No description provided for @aquaPrepDrying.
  ///
  /// In en, this message translates to:
  /// **'Drying'**
  String get aquaPrepDrying;

  /// No description provided for @aquaPrepLiming.
  ///
  /// In en, this message translates to:
  /// **'Liming'**
  String get aquaPrepLiming;

  /// No description provided for @aquaPrepWaterExchange.
  ///
  /// In en, this message translates to:
  /// **'Water exchange'**
  String get aquaPrepWaterExchange;

  /// No description provided for @aquaPrepFertilizing.
  ///
  /// In en, this message translates to:
  /// **'Fertilizing'**
  String get aquaPrepFertilizing;

  /// No description provided for @aquaPrepDisinfection.
  ///
  /// In en, this message translates to:
  /// **'Disinfection'**
  String get aquaPrepDisinfection;

  /// No description provided for @aquaPrepOther.
  ///
  /// In en, this message translates to:
  /// **'Other'**
  String get aquaPrepOther;

  /// No description provided for @vaccinationSelectAll.
  ///
  /// In en, this message translates to:
  /// **'Select all'**
  String get vaccinationSelectAll;

  /// No description provided for @vaccinationClearSelection.
  ///
  /// In en, this message translates to:
  /// **'Clear selection'**
  String get vaccinationClearSelection;

  /// No description provided for @vaccinationSelectedCount.
  ///
  /// In en, this message translates to:
  /// **'{count} selected'**
  String vaccinationSelectedCount(int count);

  /// No description provided for @vaccinationShortfallBadge.
  ///
  /// In en, this message translates to:
  /// **'Stock shortfall: {count} doses'**
  String vaccinationShortfallBadge(String count);

  /// No description provided for @vaccinationDemandBadge.
  ///
  /// In en, this message translates to:
  /// **'Next 30 days: {count} doses needed'**
  String vaccinationDemandBadge(String count);

  /// No description provided for @uiLoading.
  ///
  /// In en, this message translates to:
  /// **'Loading...'**
  String get uiLoading;

  /// No description provided for @alertDetailTitle.
  ///
  /// In en, this message translates to:
  /// **'Alert Detail'**
  String get alertDetailTitle;

  /// No description provided for @alertDetailFirstSeen.
  ///
  /// In en, this message translates to:
  /// **'First seen: {date}'**
  String alertDetailFirstSeen(String date);

  /// No description provided for @alertDetailHistoryTitle.
  ///
  /// In en, this message translates to:
  /// **'Status History'**
  String get alertDetailHistoryTitle;

  /// No description provided for @alertDetailHistoryEmpty.
  ///
  /// In en, this message translates to:
  /// **'No status transitions recorded yet.'**
  String get alertDetailHistoryEmpty;

  /// No description provided for @alertDetailHistoryOffline.
  ///
  /// In en, this message translates to:
  /// **'Status history requires a live connection.'**
  String get alertDetailHistoryOffline;

  /// No description provided for @alertDetailHistoryError.
  ///
  /// In en, this message translates to:
  /// **'Could not load status history right now.'**
  String get alertDetailHistoryError;

  /// No description provided for @alertDetailHistoryInitial.
  ///
  /// In en, this message translates to:
  /// **'Opened'**
  String get alertDetailHistoryInitial;

  /// No description provided for @alertDetailMapTapHint.
  ///
  /// In en, this message translates to:
  /// **'Tap to open farm map'**
  String get alertDetailMapTapHint;

  /// No description provided for @alertDetailMapFallback.
  ///
  /// In en, this message translates to:
  /// **'Map preview unavailable offline — tap to open map.'**
  String get alertDetailMapFallback;

  /// No description provided for @alertDetailCreateWorkOrder.
  ///
  /// In en, this message translates to:
  /// **'Create work order'**
  String get alertDetailCreateWorkOrder;

  /// No description provided for @alertDetailViewDetails.
  ///
  /// In en, this message translates to:
  /// **'View details'**
  String get alertDetailViewDetails;

  /// No description provided for @supervisorToolsTitle.
  ///
  /// In en, this message translates to:
  /// **'Supervisor Tools'**
  String get supervisorToolsTitle;

  /// No description provided for @supervisorToolsCreateWorkOrder.
  ///
  /// In en, this message translates to:
  /// **'New work order'**
  String get supervisorToolsCreateWorkOrder;

  /// No description provided for @supervisorToolsSoilTest.
  ///
  /// In en, this message translates to:
  /// **'Soil test'**
  String get supervisorToolsSoilTest;

  /// No description provided for @supervisorToolsLineAttributes.
  ///
  /// In en, this message translates to:
  /// **'Line attributes'**
  String get supervisorToolsLineAttributes;

  /// No description provided for @supervisorToolsPowerLimits.
  ///
  /// In en, this message translates to:
  /// **'Power limits'**
  String get supervisorToolsPowerLimits;

  /// No description provided for @supervisorToolsMaterialRequest.
  ///
  /// In en, this message translates to:
  /// **'Request material'**
  String get supervisorToolsMaterialRequest;

  /// No description provided for @supervisorToolsInternalTransfer.
  ///
  /// In en, this message translates to:
  /// **'Internal transfer'**
  String get supervisorToolsInternalTransfer;

  /// No description provided for @supervisorToolsRoleRequired.
  ///
  /// In en, this message translates to:
  /// **'Supervisor role or higher is required.'**
  String get supervisorToolsRoleRequired;

  /// No description provided for @managerToolsRoleRequired.
  ///
  /// In en, this message translates to:
  /// **'Manager role or higher is required.'**
  String get managerToolsRoleRequired;

  /// No description provided for @versionedEffectiveNote.
  ///
  /// In en, this message translates to:
  /// **'Versioned effective-dated record — does not alter past runs.'**
  String get versionedEffectiveNote;

  /// No description provided for @woCreateTitle.
  ///
  /// In en, this message translates to:
  /// **'Create Work Order'**
  String get woCreateTitle;

  /// No description provided for @woCreateTitleLabel.
  ///
  /// In en, this message translates to:
  /// **'Title'**
  String get woCreateTitleLabel;

  /// No description provided for @woCreateTitleRequired.
  ///
  /// In en, this message translates to:
  /// **'Enter a work order title.'**
  String get woCreateTitleRequired;

  /// No description provided for @woCreateDescriptionLabel.
  ///
  /// In en, this message translates to:
  /// **'Description (optional)'**
  String get woCreateDescriptionLabel;

  /// No description provided for @woCreatePriorityLabel.
  ///
  /// In en, this message translates to:
  /// **'Priority'**
  String get woCreatePriorityLabel;

  /// No description provided for @woCreatePriorityLow.
  ///
  /// In en, this message translates to:
  /// **'Low'**
  String get woCreatePriorityLow;

  /// No description provided for @woCreatePriorityNormal.
  ///
  /// In en, this message translates to:
  /// **'Normal'**
  String get woCreatePriorityNormal;

  /// No description provided for @woCreatePriorityHigh.
  ///
  /// In en, this message translates to:
  /// **'High'**
  String get woCreatePriorityHigh;

  /// No description provided for @woCreateDueDateLabel.
  ///
  /// In en, this message translates to:
  /// **'Due date (optional)'**
  String get woCreateDueDateLabel;

  /// No description provided for @woCreateAssigneeLabel.
  ///
  /// In en, this message translates to:
  /// **'Assignee (optional)'**
  String get woCreateAssigneeLabel;

  /// No description provided for @woCreateAssigneeUnassigned.
  ///
  /// In en, this message translates to:
  /// **'Unassigned'**
  String get woCreateAssigneeUnassigned;

  /// No description provided for @woCreateTargetTypeLabel.
  ///
  /// In en, this message translates to:
  /// **'Target type (optional)'**
  String get woCreateTargetTypeLabel;

  /// No description provided for @woCreateTargetNone.
  ///
  /// In en, this message translates to:
  /// **'No target'**
  String get woCreateTargetNone;

  /// No description provided for @woCreateTargetZone.
  ///
  /// In en, this message translates to:
  /// **'Zone'**
  String get woCreateTargetZone;

  /// No description provided for @woCreateTargetEquipment.
  ///
  /// In en, this message translates to:
  /// **'Equipment'**
  String get woCreateTargetEquipment;

  /// No description provided for @woCreateTargetGroup.
  ///
  /// In en, this message translates to:
  /// **'Livestock group'**
  String get woCreateTargetGroup;

  /// No description provided for @woCreateTargetLabel.
  ///
  /// In en, this message translates to:
  /// **'Target'**
  String get woCreateTargetLabel;

  /// No description provided for @woCreateChecklistTitle.
  ///
  /// In en, this message translates to:
  /// **'Checklist'**
  String get woCreateChecklistTitle;

  /// No description provided for @woCreateChecklistAdd.
  ///
  /// In en, this message translates to:
  /// **'Add item'**
  String get woCreateChecklistAdd;

  /// No description provided for @woCreateChecklistHint.
  ///
  /// In en, this message translates to:
  /// **'Checklist step'**
  String get woCreateChecklistHint;

  /// No description provided for @workWatchOut.
  ///
  /// In en, this message translates to:
  /// **'Watch out: {hint}'**
  String workWatchOut(String hint);

  /// No description provided for @woCreateChecklistWatchOut.
  ///
  /// In en, this message translates to:
  /// **'Common mistake to avoid (optional)'**
  String get woCreateChecklistWatchOut;

  /// No description provided for @woCreateChecklistRequired.
  ///
  /// In en, this message translates to:
  /// **'Required'**
  String get woCreateChecklistRequired;

  /// No description provided for @woCreateSubmit.
  ///
  /// In en, this message translates to:
  /// **'Save work order'**
  String get woCreateSubmit;

  /// No description provided for @woCreateDraftRestored.
  ///
  /// In en, this message translates to:
  /// **'Unsaved draft restored.'**
  String get woCreateDraftRestored;

  /// No description provided for @soilTestTitle.
  ///
  /// In en, this message translates to:
  /// **'Soil Test'**
  String get soilTestTitle;

  /// No description provided for @soilTestZoneLabel.
  ///
  /// In en, this message translates to:
  /// **'Zone'**
  String get soilTestZoneLabel;

  /// No description provided for @soilTestDateLabel.
  ///
  /// In en, this message translates to:
  /// **'Sample date'**
  String get soilTestDateLabel;

  /// No description provided for @soilTestDepthLabel.
  ///
  /// In en, this message translates to:
  /// **'Sample depth'**
  String get soilTestDepthLabel;

  /// No description provided for @soilTestBulkDensityLabel.
  ///
  /// In en, this message translates to:
  /// **'Bulk density'**
  String get soilTestBulkDensityLabel;

  /// No description provided for @soilTestEcLabel.
  ///
  /// In en, this message translates to:
  /// **'Soil EC_e'**
  String get soilTestEcLabel;

  /// No description provided for @soilTestUnitLabel.
  ///
  /// In en, this message translates to:
  /// **'Nutrient input unit'**
  String get soilTestUnitLabel;

  /// No description provided for @soilTestUnitKgHa.
  ///
  /// In en, this message translates to:
  /// **'kg/ha'**
  String get soilTestUnitKgHa;

  /// No description provided for @soilTestUnitMgKg.
  ///
  /// In en, this message translates to:
  /// **'mg/kg'**
  String get soilTestUnitMgKg;

  /// No description provided for @soilTestBasisLabel.
  ///
  /// In en, this message translates to:
  /// **'P / K basis'**
  String get soilTestBasisLabel;

  /// No description provided for @soilTestBasisElemental.
  ///
  /// In en, this message translates to:
  /// **'Elemental (P, K)'**
  String get soilTestBasisElemental;

  /// No description provided for @soilTestBasisOxide.
  ///
  /// In en, this message translates to:
  /// **'Oxide (P2O5, K2O)'**
  String get soilTestBasisOxide;

  /// No description provided for @soilTestNLabel.
  ///
  /// In en, this message translates to:
  /// **'Available N'**
  String get soilTestNLabel;

  /// No description provided for @soilTestPLabel.
  ///
  /// In en, this message translates to:
  /// **'Available P'**
  String get soilTestPLabel;

  /// No description provided for @soilTestKLabel.
  ///
  /// In en, this message translates to:
  /// **'Available K'**
  String get soilTestKLabel;

  /// No description provided for @soilTestOrganicNLabel.
  ///
  /// In en, this message translates to:
  /// **'Organic N'**
  String get soilTestOrganicNLabel;

  /// No description provided for @soilTestSourceLabel.
  ///
  /// In en, this message translates to:
  /// **'Source'**
  String get soilTestSourceLabel;

  /// No description provided for @soilTestQualityLabel.
  ///
  /// In en, this message translates to:
  /// **'Quality'**
  String get soilTestQualityLabel;

  /// No description provided for @soilTestNotesLabel.
  ///
  /// In en, this message translates to:
  /// **'Lab notes (optional)'**
  String get soilTestNotesLabel;

  /// No description provided for @soilTestBlankError.
  ///
  /// In en, this message translates to:
  /// **'Enter at least one measurement (EC_e, N, P, or K).'**
  String get soilTestBlankError;

  /// No description provided for @soilTestMgKgMetaRequired.
  ///
  /// In en, this message translates to:
  /// **'Depth and bulk density are required for mg/kg.'**
  String get soilTestMgKgMetaRequired;

  /// No description provided for @soilTestSubmit.
  ///
  /// In en, this message translates to:
  /// **'Save soil test'**
  String get soilTestSubmit;

  /// No description provided for @soilTestSaved.
  ///
  /// In en, this message translates to:
  /// **'Soil test queued for sync.'**
  String get soilTestSaved;

  /// No description provided for @lineAttrTitle.
  ///
  /// In en, this message translates to:
  /// **'Irrigation Line Attributes'**
  String get lineAttrTitle;

  /// No description provided for @lineAttrLineLabel.
  ///
  /// In en, this message translates to:
  /// **'Irrigation line'**
  String get lineAttrLineLabel;

  /// No description provided for @lineAttrEffectiveDateLabel.
  ///
  /// In en, this message translates to:
  /// **'Effective from'**
  String get lineAttrEffectiveDateLabel;

  /// No description provided for @lineAttrMethodLabel.
  ///
  /// In en, this message translates to:
  /// **'Irrigation method'**
  String get lineAttrMethodLabel;

  /// No description provided for @lineAttrMethodDrip.
  ///
  /// In en, this message translates to:
  /// **'Drip'**
  String get lineAttrMethodDrip;

  /// No description provided for @lineAttrMethodMicroSprinkler.
  ///
  /// In en, this message translates to:
  /// **'Micro-sprinkler'**
  String get lineAttrMethodMicroSprinkler;

  /// No description provided for @lineAttrMethodSprinkler.
  ///
  /// In en, this message translates to:
  /// **'Sprinkler'**
  String get lineAttrMethodSprinkler;

  /// No description provided for @lineAttrMethodFurrow.
  ///
  /// In en, this message translates to:
  /// **'Furrow'**
  String get lineAttrMethodFurrow;

  /// No description provided for @lineAttrMethodFlood.
  ///
  /// In en, this message translates to:
  /// **'Flood'**
  String get lineAttrMethodFlood;

  /// No description provided for @lineAttrWettedFractionLabel.
  ///
  /// In en, this message translates to:
  /// **'Wetted fraction (0.001–1)'**
  String get lineAttrWettedFractionLabel;

  /// No description provided for @lineAttrWaterEcLabel.
  ///
  /// In en, this message translates to:
  /// **'Water EC_w'**
  String get lineAttrWaterEcLabel;

  /// No description provided for @lineAttrPressureLabel.
  ///
  /// In en, this message translates to:
  /// **'Nominal pressure'**
  String get lineAttrPressureLabel;

  /// No description provided for @lineAttrNotesLabel.
  ///
  /// In en, this message translates to:
  /// **'Notes (optional)'**
  String get lineAttrNotesLabel;

  /// No description provided for @lineAttrWettedInvalid.
  ///
  /// In en, this message translates to:
  /// **'Wetted fraction must be between 0.001 and 1.'**
  String get lineAttrWettedInvalid;

  /// No description provided for @lineAttrSubmit.
  ///
  /// In en, this message translates to:
  /// **'Save line attributes'**
  String get lineAttrSubmit;

  /// No description provided for @lineAttrNoLines.
  ///
  /// In en, this message translates to:
  /// **'No irrigation lines loaded.'**
  String get lineAttrNoLines;

  /// No description provided for @powerLimitTitle.
  ///
  /// In en, this message translates to:
  /// **'Power Limits'**
  String get powerLimitTitle;

  /// No description provided for @powerLimitModeSupply.
  ///
  /// In en, this message translates to:
  /// **'Supply limit'**
  String get powerLimitModeSupply;

  /// No description provided for @powerLimitModePump.
  ///
  /// In en, this message translates to:
  /// **'Pump load'**
  String get powerLimitModePump;

  /// No description provided for @powerLimitSupplyLabel.
  ///
  /// In en, this message translates to:
  /// **'Power supply'**
  String get powerLimitSupplyLabel;

  /// No description provided for @powerLimitPumpLabel.
  ///
  /// In en, this message translates to:
  /// **'Pump'**
  String get powerLimitPumpLabel;

  /// No description provided for @powerLimitEffectiveDateLabel.
  ///
  /// In en, this message translates to:
  /// **'Effective from'**
  String get powerLimitEffectiveDateLabel;

  /// No description provided for @powerLimitMaxKwLabel.
  ///
  /// In en, this message translates to:
  /// **'Max power limit'**
  String get powerLimitMaxKwLabel;

  /// No description provided for @powerLimitRatedKwLabel.
  ///
  /// In en, this message translates to:
  /// **'Rated pump power'**
  String get powerLimitRatedKwLabel;

  /// No description provided for @powerLimitKwRequired.
  ///
  /// In en, this message translates to:
  /// **'Enter a positive kW value.'**
  String get powerLimitKwRequired;

  /// No description provided for @powerLimitSubmit.
  ///
  /// In en, this message translates to:
  /// **'Save power record'**
  String get powerLimitSubmit;

  /// No description provided for @powerLimitNoSupplies.
  ///
  /// In en, this message translates to:
  /// **'No power supplies loaded.'**
  String get powerLimitNoSupplies;

  /// No description provided for @powerLimitNoPumps.
  ///
  /// In en, this message translates to:
  /// **'No pumps loaded.'**
  String get powerLimitNoPumps;

  /// No description provided for @powerLimitOfflineHint.
  ///
  /// In en, this message translates to:
  /// **'Connect once to load power supplies and pumps.'**
  String get powerLimitOfflineHint;

  /// No description provided for @matReqTitle.
  ///
  /// In en, this message translates to:
  /// **'Request Material'**
  String get matReqTitle;

  /// No description provided for @matReqItemLabel.
  ///
  /// In en, this message translates to:
  /// **'Warehouse item'**
  String get matReqItemLabel;

  /// No description provided for @matReqQuantityLabel.
  ///
  /// In en, this message translates to:
  /// **'Requested quantity'**
  String get matReqQuantityLabel;

  /// No description provided for @matReqQuantityRequired.
  ///
  /// In en, this message translates to:
  /// **'Enter a quantity greater than 0.'**
  String get matReqQuantityRequired;

  /// No description provided for @matReqRefTypeLabel.
  ///
  /// In en, this message translates to:
  /// **'For'**
  String get matReqRefTypeLabel;

  /// No description provided for @matReqRefIdLabel.
  ///
  /// In en, this message translates to:
  /// **'Target'**
  String get matReqRefIdLabel;

  /// No description provided for @matReqNeededByLabel.
  ///
  /// In en, this message translates to:
  /// **'Needed by (optional)'**
  String get matReqNeededByLabel;

  /// No description provided for @matReqSubmit.
  ///
  /// In en, this message translates to:
  /// **'Submit reservation'**
  String get matReqSubmit;

  /// No description provided for @matReqSaved.
  ///
  /// In en, this message translates to:
  /// **'Material reservation queued for sync.'**
  String get matReqSaved;

  /// No description provided for @transferTitle.
  ///
  /// In en, this message translates to:
  /// **'Internal Transfer'**
  String get transferTitle;

  /// No description provided for @transferDateLabel.
  ///
  /// In en, this message translates to:
  /// **'Transfer date'**
  String get transferDateLabel;

  /// No description provided for @transferOriginLabel.
  ///
  /// In en, this message translates to:
  /// **'From enterprise'**
  String get transferOriginLabel;

  /// No description provided for @transferDestLabel.
  ///
  /// In en, this message translates to:
  /// **'To enterprise'**
  String get transferDestLabel;

  /// No description provided for @transferKindLabel.
  ///
  /// In en, this message translates to:
  /// **'Transfer kind'**
  String get transferKindLabel;

  /// No description provided for @transferKindResidueToFeed.
  ///
  /// In en, this message translates to:
  /// **'Residue to feed'**
  String get transferKindResidueToFeed;

  /// No description provided for @transferKindManureToSoil.
  ///
  /// In en, this message translates to:
  /// **'Manure to soil'**
  String get transferKindManureToSoil;

  /// No description provided for @transferKindByproductToFeed.
  ///
  /// In en, this message translates to:
  /// **'Byproduct to feed'**
  String get transferKindByproductToFeed;

  /// No description provided for @transferKindSharedResource.
  ///
  /// In en, this message translates to:
  /// **'Shared resource'**
  String get transferKindSharedResource;

  /// No description provided for @transferKindOther.
  ///
  /// In en, this message translates to:
  /// **'Other'**
  String get transferKindOther;

  /// No description provided for @transferDomainCrop.
  ///
  /// In en, this message translates to:
  /// **'Crop'**
  String get transferDomainCrop;

  /// No description provided for @transferDomainHorticulture.
  ///
  /// In en, this message translates to:
  /// **'Horticulture'**
  String get transferDomainHorticulture;

  /// No description provided for @transferDomainLivestock.
  ///
  /// In en, this message translates to:
  /// **'Livestock'**
  String get transferDomainLivestock;

  /// No description provided for @transferDomainPostProduction.
  ///
  /// In en, this message translates to:
  /// **'Post-production'**
  String get transferDomainPostProduction;

  /// No description provided for @transferDomainInventory.
  ///
  /// In en, this message translates to:
  /// **'Inventory'**
  String get transferDomainInventory;

  /// No description provided for @transferItemLabel.
  ///
  /// In en, this message translates to:
  /// **'Item label'**
  String get transferItemLabel;

  /// No description provided for @transferItemRequired.
  ///
  /// In en, this message translates to:
  /// **'Enter an item label.'**
  String get transferItemRequired;

  /// No description provided for @transferQuantityLabel.
  ///
  /// In en, this message translates to:
  /// **'Quantity'**
  String get transferQuantityLabel;

  /// No description provided for @transferQuantityRequired.
  ///
  /// In en, this message translates to:
  /// **'Enter a quantity greater than 0.'**
  String get transferQuantityRequired;

  /// No description provided for @transferUomLabel.
  ///
  /// In en, this message translates to:
  /// **'Unit (e.g. kg, L, bag)'**
  String get transferUomLabel;

  /// No description provided for @transferUomRequired.
  ///
  /// In en, this message translates to:
  /// **'Enter a unit.'**
  String get transferUomRequired;

  /// No description provided for @transferUnitCostLabel.
  ///
  /// In en, this message translates to:
  /// **'Unit cost (optional)'**
  String get transferUnitCostLabel;

  /// No description provided for @transferNotesLabel.
  ///
  /// In en, this message translates to:
  /// **'Notes (optional)'**
  String get transferNotesLabel;

  /// No description provided for @transferSubmit.
  ///
  /// In en, this message translates to:
  /// **'Save transfer'**
  String get transferSubmit;

  /// No description provided for @transferSaved.
  ///
  /// In en, this message translates to:
  /// **'Internal transfer queued for sync.'**
  String get transferSaved;

  /// No description provided for @syncItemWorkOrderCreate.
  ///
  /// In en, this message translates to:
  /// **'New work order'**
  String get syncItemWorkOrderCreate;

  /// No description provided for @syncItemSoilTest.
  ///
  /// In en, this message translates to:
  /// **'Soil test'**
  String get syncItemSoilTest;

  /// No description provided for @syncItemLineAttribute.
  ///
  /// In en, this message translates to:
  /// **'Line attributes'**
  String get syncItemLineAttribute;

  /// No description provided for @syncItemPowerLimit.
  ///
  /// In en, this message translates to:
  /// **'Power supply limit'**
  String get syncItemPowerLimit;

  /// No description provided for @syncItemPowerLoad.
  ///
  /// In en, this message translates to:
  /// **'Pump power load'**
  String get syncItemPowerLoad;

  /// No description provided for @syncItemReservation.
  ///
  /// In en, this message translates to:
  /// **'Material reservation'**
  String get syncItemReservation;

  /// No description provided for @syncItemInternalTransfer.
  ///
  /// In en, this message translates to:
  /// **'Internal transfer'**
  String get syncItemInternalTransfer;

  /// No description provided for @fieldMissingDash.
  ///
  /// In en, this message translates to:
  /// **'—'**
  String get fieldMissingDash;

  /// No description provided for @fieldPickDate.
  ///
  /// In en, this message translates to:
  /// **'Select date'**
  String get fieldPickDate;

  /// No description provided for @fieldClear.
  ///
  /// In en, this message translates to:
  /// **'Clear'**
  String get fieldClear;

  /// No description provided for @passportTitle.
  ///
  /// In en, this message translates to:
  /// **'Asset Passport'**
  String get passportTitle;

  /// No description provided for @passportViewAction.
  ///
  /// In en, this message translates to:
  /// **'View Asset Passport'**
  String get passportViewAction;

  /// No description provided for @passportClear.
  ///
  /// In en, this message translates to:
  /// **'Clear'**
  String get passportClear;

  /// No description provided for @passportHoldsActive.
  ///
  /// In en, this message translates to:
  /// **'{count} active hold(s)'**
  String passportHoldsActive(int count);

  /// No description provided for @passportHoldsTitle.
  ///
  /// In en, this message translates to:
  /// **'Active Holds & Compliance'**
  String get passportHoldsTitle;

  /// No description provided for @passportHoldsNone.
  ///
  /// In en, this message translates to:
  /// **'No active holds or compliance conflicts.'**
  String get passportHoldsNone;

  /// No description provided for @passportHoldPhi.
  ///
  /// In en, this message translates to:
  /// **'Pre-harvest interval (PHI)'**
  String get passportHoldPhi;

  /// No description provided for @passportHoldPhiConflict.
  ///
  /// In en, this message translates to:
  /// **'PHI harvest conflict'**
  String get passportHoldPhiConflict;

  /// No description provided for @passportHoldRetroPhi.
  ///
  /// In en, this message translates to:
  /// **'Retroactive PHI hold'**
  String get passportHoldRetroPhi;

  /// No description provided for @passportHoldWithdrawal.
  ///
  /// In en, this message translates to:
  /// **'Withdrawal hold active'**
  String get passportHoldWithdrawal;

  /// No description provided for @passportHoldQuarantine.
  ///
  /// In en, this message translates to:
  /// **'Quarantine hold'**
  String get passportHoldQuarantine;

  /// No description provided for @passportHoldQa.
  ///
  /// In en, this message translates to:
  /// **'Quality assurance hold'**
  String get passportHoldQa;

  /// No description provided for @passportCurveTitle.
  ///
  /// In en, this message translates to:
  /// **'Yield & Growth Curve'**
  String get passportCurveTitle;

  /// No description provided for @passportCurveEmpty.
  ///
  /// In en, this message translates to:
  /// **'Not enough data points yet (—).'**
  String get passportCurveEmpty;

  /// No description provided for @passportCostTitle.
  ///
  /// In en, this message translates to:
  /// **'Accumulated Cost Rollup'**
  String get passportCostTitle;

  /// No description provided for @passportUnitCost.
  ///
  /// In en, this message translates to:
  /// **'Unit cost'**
  String get passportUnitCost;

  /// No description provided for @passportTotalCost.
  ///
  /// In en, this message translates to:
  /// **'Total accumulated cost'**
  String get passportTotalCost;

  /// No description provided for @passportBreakeven.
  ///
  /// In en, this message translates to:
  /// **'Break-even price'**
  String get passportBreakeven;

  /// No description provided for @passportLotsTitle.
  ///
  /// In en, this message translates to:
  /// **'Linked Traceability Lots'**
  String get passportLotsTitle;

  /// No description provided for @passportLotsEmpty.
  ///
  /// In en, this message translates to:
  /// **'No linked traceability lots.'**
  String get passportLotsEmpty;

  /// No description provided for @passportLineageTitle.
  ///
  /// In en, this message translates to:
  /// **'Lineage & Hierarchy'**
  String get passportLineageTitle;

  /// No description provided for @passportEventsTitle.
  ///
  /// In en, this message translates to:
  /// **'Recent Lifecycle Events'**
  String get passportEventsTitle;

  /// No description provided for @motherPregnant.
  ///
  /// In en, this message translates to:
  /// **'Pregnant'**
  String get motherPregnant;

  /// No description provided for @motherLactating.
  ///
  /// In en, this message translates to:
  /// **'Lactating'**
  String get motherLactating;

  /// No description provided for @motherDry.
  ///
  /// In en, this message translates to:
  /// **'Dry'**
  String get motherDry;

  /// No description provided for @motherMatedUnchecked.
  ///
  /// In en, this message translates to:
  /// **'Mated, not checked'**
  String get motherMatedUnchecked;

  /// No description provided for @passportNewbornsTitle.
  ///
  /// In en, this message translates to:
  /// **'Newborns'**
  String get passportNewbornsTitle;

  /// No description provided for @passportNewbornAge.
  ///
  /// In en, this message translates to:
  /// **'{days} days old, born {date}'**
  String passportNewbornAge(String days, String date);

  /// No description provided for @careCueHeatCheck.
  ///
  /// In en, this message translates to:
  /// **'{tag}: heat check due {date}. Watch for signs of heat.'**
  String careCueHeatCheck(String tag, String date);

  /// No description provided for @careCueBirthDue.
  ///
  /// In en, this message translates to:
  /// **'{tag}: birth expected {date}. Check on the dam often.'**
  String careCueBirthDue(String tag, String date);

  /// No description provided for @careCueDryOff.
  ///
  /// In en, this message translates to:
  /// **'{tag}: dry-off due {date}.'**
  String careCueDryOff(String tag, String date);

  /// No description provided for @careCueWeaning.
  ///
  /// In en, this message translates to:
  /// **'{tag}: weaning due {date}.'**
  String careCueWeaning(String tag, String date);

  /// No description provided for @careCueRebreed.
  ///
  /// In en, this message translates to:
  /// **'{tag}: can be bred again from {date}. Check with your supervisor.'**
  String careCueRebreed(String tag, String date);

  /// No description provided for @passportOfflineNotice.
  ///
  /// In en, this message translates to:
  /// **'Offline mode: showing cached local details only.'**
  String get passportOfflineNotice;

  /// No description provided for @passportUnavailable.
  ///
  /// In en, this message translates to:
  /// **'Asset passport unavailable offline.'**
  String get passportUnavailable;

  /// No description provided for @passportTypeBlock.
  ///
  /// In en, this message translates to:
  /// **'Block'**
  String get passportTypeBlock;

  /// No description provided for @passportTypeZone.
  ///
  /// In en, this message translates to:
  /// **'Zone'**
  String get passportTypeZone;

  /// No description provided for @passportTypeAnimal.
  ///
  /// In en, this message translates to:
  /// **'Animal'**
  String get passportTypeAnimal;

  /// No description provided for @passportTypeHerd.
  ///
  /// In en, this message translates to:
  /// **'Herd'**
  String get passportTypeHerd;

  /// No description provided for @passportTypeWaterUnit.
  ///
  /// In en, this message translates to:
  /// **'Water Unit'**
  String get passportTypeWaterUnit;

  /// No description provided for @briefingCopy.
  ///
  /// In en, this message translates to:
  /// **'Copy Briefing'**
  String get briefingCopy;

  /// No description provided for @briefingCopied.
  ///
  /// In en, this message translates to:
  /// **'Briefing copied.'**
  String get briefingCopied;

  /// No description provided for @briefingCopyFailed.
  ///
  /// In en, this message translates to:
  /// **'Could not copy briefing'**
  String get briefingCopyFailed;

  /// No description provided for @briefingTitle.
  ///
  /// In en, this message translates to:
  /// **'Morning Briefing'**
  String get briefingTitle;

  /// No description provided for @briefingZones.
  ///
  /// In en, this message translates to:
  /// **'Zones: {count}'**
  String briefingZones(String count);

  /// No description provided for @briefingWater.
  ///
  /// In en, this message translates to:
  /// **'Zones needing water/attention: {count}'**
  String briefingWater(String count);

  /// No description provided for @briefingOpenAlerts.
  ///
  /// In en, this message translates to:
  /// **'Open alerts: {count}'**
  String briefingOpenAlerts(String count);

  /// No description provided for @briefingAlertsHeading.
  ///
  /// In en, this message translates to:
  /// **'Open Alerts'**
  String get briefingAlertsHeading;

  /// No description provided for @briefingAlertsUnavailable.
  ///
  /// In en, this message translates to:
  /// **'Alert list unavailable.'**
  String get briefingAlertsUnavailable;

  /// No description provided for @briefingNoAlerts.
  ///
  /// In en, this message translates to:
  /// **'All clear — no open alerts.'**
  String get briefingNoAlerts;

  /// No description provided for @briefingAllClear.
  ///
  /// In en, this message translates to:
  /// **'All clear — no open alerts or stressed zones.'**
  String get briefingAllClear;

  /// No description provided for @briefingZonesHeading.
  ///
  /// In en, this message translates to:
  /// **'Zones Needing Attention / Irrigation'**
  String get briefingZonesHeading;

  /// No description provided for @briefingZoneLine.
  ///
  /// In en, this message translates to:
  /// **'{zone}: recommended {recommended}, moisture {moisture}'**
  String briefingZoneLine(String zone, String recommended, String moisture);

  /// No description provided for @briefingPlansHeading.
  ///
  /// In en, this message translates to:
  /// **'Pending Irrigation Approvals'**
  String get briefingPlansHeading;

  /// No description provided for @briefingOverdueHeading.
  ///
  /// In en, this message translates to:
  /// **'Overdue Work Orders'**
  String get briefingOverdueHeading;

  /// No description provided for @briefingOverdueLine.
  ///
  /// In en, this message translates to:
  /// **'{title}: due {date}, priority {priority, select, high{High} low{Low} other{Normal}}'**
  String briefingOverdueLine(String title, String date, String priority);

  /// No description provided for @briefingFeedHeading.
  ///
  /// In en, this message translates to:
  /// **'Unsettled Feed Shortfalls'**
  String get briefingFeedHeading;

  /// No description provided for @briefingHandoverHeading.
  ///
  /// In en, this message translates to:
  /// **'Latest Shift Handover'**
  String get briefingHandoverHeading;

  /// No description provided for @briefingUnavailable.
  ///
  /// In en, this message translates to:
  /// **'Unavailable'**
  String get briefingUnavailable;

  /// No description provided for @briefingMissingHeading.
  ///
  /// In en, this message translates to:
  /// **'Missing Data'**
  String get briefingMissingHeading;

  /// No description provided for @briefingMissingMoisture.
  ///
  /// In en, this message translates to:
  /// **'Zones missing soil-water reading ({count}): {zones}'**
  String briefingMissingMoisture(String count, String zones);

  /// No description provided for @briefingMissingReading.
  ///
  /// In en, this message translates to:
  /// **'No reading yet today ({count}): {zones}'**
  String briefingMissingReading(String count, String zones);

  /// No description provided for @briefingMissingFeeding.
  ///
  /// In en, this message translates to:
  /// **'No feeding recorded today ({count}): {herds}'**
  String briefingMissingFeeding(String count, String herds);

  /// No description provided for @briefingFooter.
  ///
  /// In en, this message translates to:
  /// **'Advisory summary from Bumi Agropastura — verify in field before acting.'**
  String get briefingFooter;

  /// No description provided for @briefingSeverityCritical.
  ///
  /// In en, this message translates to:
  /// **'Critical'**
  String get briefingSeverityCritical;

  /// No description provided for @briefingSeverityWarning.
  ///
  /// In en, this message translates to:
  /// **'Warning'**
  String get briefingSeverityWarning;

  /// No description provided for @briefingSeverityInfo.
  ///
  /// In en, this message translates to:
  /// **'Info'**
  String get briefingSeverityInfo;

  /// No description provided for @briefingPlanLine.
  ///
  /// In en, this message translates to:
  /// **'{zone}: {date}, {depth}, {status}'**
  String briefingPlanLine(
    String zone,
    String date,
    String depth,
    String status,
  );

  /// No description provided for @briefingPlanStatusSuggested.
  ///
  /// In en, this message translates to:
  /// **'Suggested'**
  String get briefingPlanStatusSuggested;

  /// No description provided for @briefingPlanStatusPending.
  ///
  /// In en, this message translates to:
  /// **'Pending approval'**
  String get briefingPlanStatusPending;

  /// No description provided for @briefingFeedLine.
  ///
  /// In en, this message translates to:
  /// **'{name}: requested {requested}, issued {issued}'**
  String briefingFeedLine(String name, String requested, String issued);

  /// No description provided for @briefingShiftMorning.
  ///
  /// In en, this message translates to:
  /// **'Morning'**
  String get briefingShiftMorning;

  /// No description provided for @briefingShiftAfternoon.
  ///
  /// In en, this message translates to:
  /// **'Afternoon'**
  String get briefingShiftAfternoon;

  /// No description provided for @briefingShiftNight.
  ///
  /// In en, this message translates to:
  /// **'Night'**
  String get briefingShiftNight;

  /// No description provided for @briefingShiftDaily.
  ///
  /// In en, this message translates to:
  /// **'Daily'**
  String get briefingShiftDaily;

  /// No description provided for @briefingDomainAll.
  ///
  /// In en, this message translates to:
  /// **'All areas'**
  String get briefingDomainAll;

  /// No description provided for @briefingDomainCrop.
  ///
  /// In en, this message translates to:
  /// **'Crops'**
  String get briefingDomainCrop;

  /// No description provided for @briefingDomainLivestock.
  ///
  /// In en, this message translates to:
  /// **'Livestock'**
  String get briefingDomainLivestock;

  /// No description provided for @briefingDomainAquaculture.
  ///
  /// In en, this message translates to:
  /// **'Aquaculture'**
  String get briefingDomainAquaculture;

  /// No description provided for @briefingDomainWater.
  ///
  /// In en, this message translates to:
  /// **'Water'**
  String get briefingDomainWater;

  /// No description provided for @briefingDomainInventory.
  ///
  /// In en, this message translates to:
  /// **'Inventory'**
  String get briefingDomainInventory;

  /// No description provided for @briefingDomainEquipment.
  ///
  /// In en, this message translates to:
  /// **'Equipment'**
  String get briefingDomainEquipment;

  /// No description provided for @briefingDomainFieldOps.
  ///
  /// In en, this message translates to:
  /// **'Field operations'**
  String get briefingDomainFieldOps;

  /// No description provided for @briefingUnnamed.
  ///
  /// In en, this message translates to:
  /// **'Unnamed'**
  String get briefingUnnamed;

  /// No description provided for @loginMethodEmail.
  ///
  /// In en, this message translates to:
  /// **'Email'**
  String get loginMethodEmail;

  /// No description provided for @loginMethodPhone.
  ///
  /// In en, this message translates to:
  /// **'Phone (SMS)'**
  String get loginMethodPhone;

  /// No description provided for @loginPhoneLabel.
  ///
  /// In en, this message translates to:
  /// **'Phone number'**
  String get loginPhoneLabel;

  /// No description provided for @loginPhoneHint.
  ///
  /// In en, this message translates to:
  /// **'Start with the country code, for example +62812…'**
  String get loginPhoneHint;

  /// No description provided for @loginSendCode.
  ///
  /// In en, this message translates to:
  /// **'Send code'**
  String get loginSendCode;

  /// No description provided for @loginCodeLabel.
  ///
  /// In en, this message translates to:
  /// **'6-digit code'**
  String get loginCodeLabel;

  /// No description provided for @loginCodeSent.
  ///
  /// In en, this message translates to:
  /// **'If this number has an account, a code is on its way by SMS.'**
  String get loginCodeSent;

  /// No description provided for @loginVerifyCode.
  ///
  /// In en, this message translates to:
  /// **'Verify and sign in'**
  String get loginVerifyCode;

  /// No description provided for @loginResend.
  ///
  /// In en, this message translates to:
  /// **'Send again'**
  String get loginResend;

  /// No description provided for @loginResendIn.
  ///
  /// In en, this message translates to:
  /// **'Send again in {seconds} s'**
  String loginResendIn(int seconds);

  /// No description provided for @loginChangeNumber.
  ///
  /// In en, this message translates to:
  /// **'Change number'**
  String get loginChangeNumber;

  /// No description provided for @loginPhoneInvalid.
  ///
  /// In en, this message translates to:
  /// **'Check the phone number.'**
  String get loginPhoneInvalid;

  /// No description provided for @loginCodeInvalid.
  ///
  /// In en, this message translates to:
  /// **'That code is wrong or has expired.'**
  String get loginCodeInvalid;

  /// No description provided for @loginCodeTooMany.
  ///
  /// In en, this message translates to:
  /// **'Too many tries. Wait 15 minutes, then try again.'**
  String get loginCodeTooMany;

  /// No description provided for @loginSmsUnavailable.
  ///
  /// In en, this message translates to:
  /// **'SMS sign-in is not set up on this server.'**
  String get loginSmsUnavailable;

  /// No description provided for @profileDisplayName.
  ///
  /// In en, this message translates to:
  /// **'Display name'**
  String get profileDisplayName;

  /// No description provided for @profileNameEdit.
  ///
  /// In en, this message translates to:
  /// **'Edit display name'**
  String get profileNameEdit;

  /// No description provided for @profileNameOffline.
  ///
  /// In en, this message translates to:
  /// **'Connect to the internet to change your name.'**
  String get profileNameOffline;

  /// No description provided for @profileNameEmpty.
  ///
  /// In en, this message translates to:
  /// **'Not set'**
  String get profileNameEmpty;

  /// No description provided for @profileNameInvalid.
  ///
  /// In en, this message translates to:
  /// **'Enter 1 to 80 characters.'**
  String get profileNameInvalid;

  /// No description provided for @profileNameSaved.
  ///
  /// In en, this message translates to:
  /// **'Display name saved.'**
  String get profileNameSaved;

  /// No description provided for @fcPostHarvestSectionTitle.
  ///
  /// In en, this message translates to:
  /// **'Post-harvest guides'**
  String get fcPostHarvestSectionTitle;

  /// No description provided for @fcPostHarvestSopsLabel.
  ///
  /// In en, this message translates to:
  /// **'How-to steps'**
  String get fcPostHarvestSopsLabel;

  /// No description provided for @fcPostHarvestVisualLabel.
  ///
  /// In en, this message translates to:
  /// **'What to look for'**
  String get fcPostHarvestVisualLabel;

  /// No description provided for @fcSopCocoaTitle.
  ///
  /// In en, this message translates to:
  /// **'Cocoa fermentation'**
  String get fcSopCocoaTitle;

  /// No description provided for @fcSopCocoaStep1.
  ///
  /// In en, this message translates to:
  /// **'Use ripe, healthy pods and remove placenta and spoiled beans.'**
  String get fcSopCocoaStep1;

  /// No description provided for @fcSopCocoaStep2.
  ///
  /// In en, this message translates to:
  /// **'Fill a clean box with drain holes and cover it.'**
  String get fcSopCocoaStep2;

  /// No description provided for @fcSopCocoaStep3.
  ///
  /// In en, this message translates to:
  /// **'Turn the whole mass on the farm\'s schedule, moving outside beans to the middle.'**
  String get fcSopCocoaStep3;

  /// No description provided for @fcSopCocoaStep4.
  ///
  /// In en, this message translates to:
  /// **'Check by cutting sample beans, then dry at once.'**
  String get fcSopCocoaStep4;

  /// No description provided for @fcSopCocoaWatchOut.
  ///
  /// In en, this message translates to:
  /// **'Do not mix beans from different days in one box.'**
  String get fcSopCocoaWatchOut;

  /// No description provided for @fcSopCoffeeTitle.
  ///
  /// In en, this message translates to:
  /// **'Coffee fermentation'**
  String get fcSopCoffeeTitle;

  /// No description provided for @fcSopCoffeeStep1.
  ///
  /// In en, this message translates to:
  /// **'Sort out unripe and floating cherries.'**
  String get fcSopCoffeeStep1;

  /// No description provided for @fcSopCoffeeStep2.
  ///
  /// In en, this message translates to:
  /// **'Pulp on the day of picking.'**
  String get fcSopCoffeeStep2;

  /// No description provided for @fcSopCoffeeStep3.
  ///
  /// In en, this message translates to:
  /// **'Ferment in clean water or a clean tank until the slippery layer rubs off.'**
  String get fcSopCoffeeStep3;

  /// No description provided for @fcSopCoffeeStep4.
  ///
  /// In en, this message translates to:
  /// **'Wash well and dry in a thin layer.'**
  String get fcSopCoffeeStep4;

  /// No description provided for @fcSopCoffeeWatchOut.
  ///
  /// In en, this message translates to:
  /// **'Do not leave it overnight unchecked; too long gives a sour taste.'**
  String get fcSopCoffeeWatchOut;

  /// No description provided for @fcSopPaddyTitle.
  ///
  /// In en, this message translates to:
  /// **'Paddy drying'**
  String get fcSopPaddyTitle;

  /// No description provided for @fcSopPaddyStep1.
  ///
  /// In en, this message translates to:
  /// **'Thresh soon after cutting.'**
  String get fcSopPaddyStep1;

  /// No description provided for @fcSopPaddyStep2.
  ///
  /// In en, this message translates to:
  /// **'Spread evenly on a clean mat or floor.'**
  String get fcSopPaddyStep2;

  /// No description provided for @fcSopPaddyStep3.
  ///
  /// In en, this message translates to:
  /// **'Stir often and cover before rain.'**
  String get fcSopPaddyStep3;

  /// No description provided for @fcSopPaddyStep4.
  ///
  /// In en, this message translates to:
  /// **'Measure several samples with a meter before storing.'**
  String get fcSopPaddyStep4;

  /// No description provided for @fcSopPaddyWatchOut.
  ///
  /// In en, this message translates to:
  /// **'Do not judge dryness by hand feel alone or store warm grain.'**
  String get fcSopPaddyWatchOut;

  /// No description provided for @fcSopCarcassTitle.
  ///
  /// In en, this message translates to:
  /// **'Carcass chilling'**
  String get fcSopCarcassTitle;

  /// No description provided for @fcSopCarcassStep1.
  ///
  /// In en, this message translates to:
  /// **'Wash hands and tools and keep the carcass off the floor.'**
  String get fcSopCarcassStep1;

  /// No description provided for @fcSopCarcassStep2.
  ///
  /// In en, this message translates to:
  /// **'Move it to the chiller without delay.'**
  String get fcSopCarcassStep2;

  /// No description provided for @fcSopCarcassStep3.
  ///
  /// In en, this message translates to:
  /// **'Hang with space between carcasses.'**
  String get fcSopCarcassStep3;

  /// No description provided for @fcSopCarcassStep4.
  ///
  /// In en, this message translates to:
  /// **'Record the time and temperature against the farm\'s limit.'**
  String get fcSopCarcassStep4;

  /// No description provided for @fcSopCarcassWatchOut.
  ///
  /// In en, this message translates to:
  /// **'Do not load warm carcasses against cold ones.'**
  String get fcSopCarcassWatchOut;

  /// No description provided for @fcSopCompostTitle.
  ///
  /// In en, this message translates to:
  /// **'Compost turning'**
  String get fcSopCompostTitle;

  /// No description provided for @fcSopCompostStep1.
  ///
  /// In en, this message translates to:
  /// **'Measure temperature deep in several places.'**
  String get fcSopCompostStep1;

  /// No description provided for @fcSopCompostStep2.
  ///
  /// In en, this message translates to:
  /// **'Do the squeeze test for moisture.'**
  String get fcSopCompostStep2;

  /// No description provided for @fcSopCompostStep3.
  ///
  /// In en, this message translates to:
  /// **'Turn so the outside goes to the middle.'**
  String get fcSopCompostStep3;

  /// No description provided for @fcSopCompostStep4.
  ///
  /// In en, this message translates to:
  /// **'Record the date, temperature and smell.'**
  String get fcSopCompostStep4;

  /// No description provided for @fcSopCompostWatchOut.
  ///
  /// In en, this message translates to:
  /// **'Do not measure only the surface, or call it ready because it looks dark.'**
  String get fcSopCompostWatchOut;

  /// No description provided for @fcGuideCocoaTitle.
  ///
  /// In en, this message translates to:
  /// **'Cocoa cut test'**
  String get fcGuideCocoaTitle;

  /// No description provided for @fcGuideCocoaSubtitle.
  ///
  /// In en, this message translates to:
  /// **'Visual check after fermentation. Does not replace grading.'**
  String get fcGuideCocoaSubtitle;

  /// No description provided for @fcGuideCocoaR1See.
  ///
  /// In en, this message translates to:
  /// **'Slate grey and solid'**
  String get fcGuideCocoaR1See;

  /// No description provided for @fcGuideCocoaR1Do.
  ///
  /// In en, this message translates to:
  /// **'Under-fermented, tell the supervisor.'**
  String get fcGuideCocoaR1Do;

  /// No description provided for @fcGuideCocoaR2See.
  ///
  /// In en, this message translates to:
  /// **'Mostly violet'**
  String get fcGuideCocoaR2See;

  /// No description provided for @fcGuideCocoaR2Do.
  ///
  /// In en, this message translates to:
  /// **'Partly fermented, keep checking.'**
  String get fcGuideCocoaR2Do;

  /// No description provided for @fcGuideCocoaR3See.
  ///
  /// In en, this message translates to:
  /// **'Brown with open cracks'**
  String get fcGuideCocoaR3See;

  /// No description provided for @fcGuideCocoaR3Do.
  ///
  /// In en, this message translates to:
  /// **'Well fermented, go to drying.'**
  String get fcGuideCocoaR3Do;

  /// No description provided for @fcGuideCocoaR4See.
  ///
  /// In en, this message translates to:
  /// **'Very dark with a bad smell'**
  String get fcGuideCocoaR4See;

  /// No description provided for @fcGuideCocoaR4Do.
  ///
  /// In en, this message translates to:
  /// **'Over-fermented, keep separate.'**
  String get fcGuideCocoaR4Do;

  /// No description provided for @fcGuidePaddyTitle.
  ///
  /// In en, this message translates to:
  /// **'Paddy dryness check'**
  String get fcGuidePaddyTitle;

  /// No description provided for @fcGuidePaddySubtitle.
  ///
  /// In en, this message translates to:
  /// **'Visual check before storage. Confirm with a moisture meter.'**
  String get fcGuidePaddySubtitle;

  /// No description provided for @fcGuidePaddyR1See.
  ///
  /// In en, this message translates to:
  /// **'Green, chalky grain'**
  String get fcGuidePaddyR1See;

  /// No description provided for @fcGuidePaddyR1Do.
  ///
  /// In en, this message translates to:
  /// **'Not mature, keep separate.'**
  String get fcGuidePaddyR1Do;

  /// No description provided for @fcGuidePaddyR2See.
  ///
  /// In en, this message translates to:
  /// **'Bends or dents when bitten'**
  String get fcGuidePaddyR2See;

  /// No description provided for @fcGuidePaddyR2Do.
  ///
  /// In en, this message translates to:
  /// **'Still wet, keep drying.'**
  String get fcGuidePaddyR2Do;

  /// No description provided for @fcGuidePaddyR3See.
  ///
  /// In en, this message translates to:
  /// **'Breaks cleanly'**
  String get fcGuidePaddyR3See;

  /// No description provided for @fcGuidePaddyR3Do.
  ///
  /// In en, this message translates to:
  /// **'May be ready, confirm with a meter.'**
  String get fcGuidePaddyR3Do;

  /// No description provided for @fcGuidePaddyR4See.
  ///
  /// In en, this message translates to:
  /// **'Musty or discoloured'**
  String get fcGuidePaddyR4See;

  /// No description provided for @fcGuidePaddyR4Do.
  ///
  /// In en, this message translates to:
  /// **'Keep separate, tell the supervisor.'**
  String get fcGuidePaddyR4Do;

  /// No description provided for @fcGuideCarcassTitle.
  ///
  /// In en, this message translates to:
  /// **'Carcass surface check'**
  String get fcGuideCarcassTitle;

  /// No description provided for @fcGuideCarcassSubtitle.
  ///
  /// In en, this message translates to:
  /// **'Visual check only. Does not replace meat inspection.'**
  String get fcGuideCarcassSubtitle;

  /// No description provided for @fcGuideCarcassR1See.
  ///
  /// In en, this message translates to:
  /// **'Dry surface, normal smell'**
  String get fcGuideCarcassR1See;

  /// No description provided for @fcGuideCarcassR1Do.
  ///
  /// In en, this message translates to:
  /// **'Continue and record.'**
  String get fcGuideCarcassR1Do;

  /// No description provided for @fcGuideCarcassR2See.
  ///
  /// In en, this message translates to:
  /// **'Wet or dripping surface'**
  String get fcGuideCarcassR2See;

  /// No description provided for @fcGuideCarcassR2Do.
  ///
  /// In en, this message translates to:
  /// **'Check spacing and airflow.'**
  String get fcGuideCarcassR2Do;

  /// No description provided for @fcGuideCarcassR3See.
  ///
  /// In en, this message translates to:
  /// **'Dirt or hair visible'**
  String get fcGuideCarcassR3See;

  /// No description provided for @fcGuideCarcassR3Do.
  ///
  /// In en, this message translates to:
  /// **'Hold, tell the supervisor.'**
  String get fcGuideCarcassR3Do;

  /// No description provided for @fcGuideCarcassR4See.
  ///
  /// In en, this message translates to:
  /// **'Sticky surface, green colour or bad smell'**
  String get fcGuideCarcassR4See;

  /// No description provided for @fcGuideCarcassR4Do.
  ///
  /// In en, this message translates to:
  /// **'Hold, do not sell, call the authorised inspector.'**
  String get fcGuideCarcassR4Do;

  /// No description provided for @fcGuideCompostTitle.
  ///
  /// In en, this message translates to:
  /// **'Compost squeeze test'**
  String get fcGuideCompostTitle;

  /// No description provided for @fcGuideCompostSubtitle.
  ///
  /// In en, this message translates to:
  /// **'Quick moisture check when turning a pile.'**
  String get fcGuideCompostSubtitle;

  /// No description provided for @fcGuideCompostR1See.
  ///
  /// In en, this message translates to:
  /// **'Crumbles, no moisture'**
  String get fcGuideCompostR1See;

  /// No description provided for @fcGuideCompostR1Do.
  ///
  /// In en, this message translates to:
  /// **'Too dry.'**
  String get fcGuideCompostR1Do;

  /// No description provided for @fcGuideCompostR2See.
  ///
  /// In en, this message translates to:
  /// **'Holds shape with a few drops'**
  String get fcGuideCompostR2See;

  /// No description provided for @fcGuideCompostR2Do.
  ///
  /// In en, this message translates to:
  /// **'Suitable.'**
  String get fcGuideCompostR2Do;

  /// No description provided for @fcGuideCompostR3See.
  ///
  /// In en, this message translates to:
  /// **'Water runs out'**
  String get fcGuideCompostR3See;

  /// No description provided for @fcGuideCompostR3Do.
  ///
  /// In en, this message translates to:
  /// **'Too wet, add dry material and turn.'**
  String get fcGuideCompostR3Do;

  /// No description provided for @fcGuideCompostR4See.
  ///
  /// In en, this message translates to:
  /// **'Rotten or ammonia smell'**
  String get fcGuideCompostR4See;

  /// No description provided for @fcGuideCompostR4Do.
  ///
  /// In en, this message translates to:
  /// **'Turn and tell the supervisor.'**
  String get fcGuideCompostR4Do;

  /// No description provided for @fdPostHarvestSection.
  ///
  /// In en, this message translates to:
  /// **'Post-harvest'**
  String get fdPostHarvestSection;

  /// No description provided for @fdD7Title.
  ///
  /// In en, this message translates to:
  /// **'Cocoa & Coffee Fermentation'**
  String get fdD7Title;

  /// No description provided for @fdD7Badge.
  ///
  /// In en, this message translates to:
  /// **'Fermentation Pro'**
  String get fdD7Badge;

  /// No description provided for @fdD7Q1.
  ///
  /// In en, this message translates to:
  /// **'Why turn the cocoa box?'**
  String get fdD7Q1;

  /// No description provided for @fdD7Q1A.
  ///
  /// In en, this message translates to:
  /// **'To dry the beans inside'**
  String get fdD7Q1A;

  /// No description provided for @fdD7Q1B.
  ///
  /// In en, this message translates to:
  /// **'So all beans ferment evenly.'**
  String get fdD7Q1B;

  /// No description provided for @fdD7Q1C.
  ///
  /// In en, this message translates to:
  /// **'To cool them right away'**
  String get fdD7Q1C;

  /// No description provided for @fdD7Q1Why.
  ///
  /// In en, this message translates to:
  /// **'Turning moves outer beans to the middle so the whole batch ferments evenly.'**
  String get fdD7Q1Why;

  /// No description provided for @fdD7Q2.
  ///
  /// In en, this message translates to:
  /// **'New beans arrive tomorrow?'**
  String get fdD7Q2;

  /// No description provided for @fdD7Q2A.
  ///
  /// In en, this message translates to:
  /// **'Use a separate box.'**
  String get fdD7Q2A;

  /// No description provided for @fdD7Q2B.
  ///
  /// In en, this message translates to:
  /// **'Pour them on top of the current batch'**
  String get fdD7Q2B;

  /// No description provided for @fdD7Q2C.
  ///
  /// In en, this message translates to:
  /// **'Mix them in while turning'**
  String get fdD7Q2C;

  /// No description provided for @fdD7Q2Why.
  ///
  /// In en, this message translates to:
  /// **'Mixing beans from different days gives uneven fermentation.'**
  String get fdD7Q2Why;

  /// No description provided for @fdD7Q3.
  ///
  /// In en, this message translates to:
  /// **'When is coffee ready to wash?'**
  String get fdD7Q3;

  /// No description provided for @fdD7Q3A.
  ///
  /// In en, this message translates to:
  /// **'As soon as the cherries are pulped'**
  String get fdD7Q3A;

  /// No description provided for @fdD7Q3B.
  ///
  /// In en, this message translates to:
  /// **'When the tank smells sour'**
  String get fdD7Q3B;

  /// No description provided for @fdD7Q3C.
  ///
  /// In en, this message translates to:
  /// **'When the slippery layer rubs off.'**
  String get fdD7Q3C;

  /// No description provided for @fdD7Q3Why.
  ///
  /// In en, this message translates to:
  /// **'Wash well once the slippery layer comes off cleanly; waiting too long gives a sour taste.'**
  String get fdD7Q3Why;

  /// No description provided for @fdD8Title.
  ///
  /// In en, this message translates to:
  /// **'Paddy Drying'**
  String get fdD8Title;

  /// No description provided for @fdD8Badge.
  ///
  /// In en, this message translates to:
  /// **'Dry Grain Pro'**
  String get fdD8Badge;

  /// No description provided for @fdD8Q1.
  ///
  /// In en, this message translates to:
  /// **'Rain is coming?'**
  String get fdD8Q1;

  /// No description provided for @fdD8Q1A.
  ///
  /// In en, this message translates to:
  /// **'Cover the grain now.'**
  String get fdD8Q1A;

  /// No description provided for @fdD8Q1B.
  ///
  /// In en, this message translates to:
  /// **'Wait until the rain starts'**
  String get fdD8Q1B;

  /// No description provided for @fdD8Q1C.
  ///
  /// In en, this message translates to:
  /// **'Spread the grain thinner'**
  String get fdD8Q1C;

  /// No description provided for @fdD8Q1Why.
  ///
  /// In en, this message translates to:
  /// **'Cover early so wet grain does not spoil or need extra drying.'**
  String get fdD8Q1Why;

  /// No description provided for @fdD8Q2.
  ///
  /// In en, this message translates to:
  /// **'How do you confirm dryness?'**
  String get fdD8Q2;

  /// No description provided for @fdD8Q2A.
  ///
  /// In en, this message translates to:
  /// **'Judge by hand feel alone'**
  String get fdD8Q2A;

  /// No description provided for @fdD8Q2B.
  ///
  /// In en, this message translates to:
  /// **'Check only the sunny edge'**
  String get fdD8Q2B;

  /// No description provided for @fdD8Q2C.
  ///
  /// In en, this message translates to:
  /// **'Meter readings from several samples.'**
  String get fdD8Q2C;

  /// No description provided for @fdD8Q2Why.
  ///
  /// In en, this message translates to:
  /// **'Several meter readings give a reliable picture before storage.'**
  String get fdD8Q2Why;

  /// No description provided for @fdD8Q3.
  ///
  /// In en, this message translates to:
  /// **'Meter not available?'**
  String get fdD8Q3;

  /// No description provided for @fdD8Q3A.
  ///
  /// In en, this message translates to:
  /// **'Enter zero so the form saves'**
  String get fdD8Q3A;

  /// No description provided for @fdD8Q3B.
  ///
  /// In en, this message translates to:
  /// **'Record it as not measured; do not guess.'**
  String get fdD8Q3B;

  /// No description provided for @fdD8Q3C.
  ///
  /// In en, this message translates to:
  /// **'Estimate the value from feel'**
  String get fdD8Q3C;

  /// No description provided for @fdD8Q3Why.
  ///
  /// In en, this message translates to:
  /// **'Leave missing measurements blank so nobody mistakes a guess for a real reading.'**
  String get fdD8Q3Why;

  /// No description provided for @fdD9Title.
  ///
  /// In en, this message translates to:
  /// **'Carcass Chilling'**
  String get fdD9Title;

  /// No description provided for @fdD9Badge.
  ///
  /// In en, this message translates to:
  /// **'Cold Chain Care'**
  String get fdD9Badge;

  /// No description provided for @fdD9Q1.
  ///
  /// In en, this message translates to:
  /// **'Where does a warm carcass go?'**
  String get fdD9Q1;

  /// No description provided for @fdD9Q1A.
  ///
  /// In en, this message translates to:
  /// **'Stacked tightly against a cold carcass'**
  String get fdD9Q1A;

  /// No description provided for @fdD9Q1B.
  ///
  /// In en, this message translates to:
  /// **'On the floor to cool down first'**
  String get fdD9Q1B;

  /// No description provided for @fdD9Q1C.
  ///
  /// In en, this message translates to:
  /// **'In the chiller with space around it.'**
  String get fdD9Q1C;

  /// No description provided for @fdD9Q1Why.
  ///
  /// In en, this message translates to:
  /// **'Hanging with space around each carcass keeps airflow moving and avoids warming cold meat.'**
  String get fdD9Q1Why;

  /// No description provided for @fdD9Q2.
  ///
  /// In en, this message translates to:
  /// **'The temperature is above the farm\'s limit?'**
  String get fdD9Q2;

  /// No description provided for @fdD9Q2A.
  ///
  /// In en, this message translates to:
  /// **'Record it and tell the supervisor now.'**
  String get fdD9Q2A;

  /// No description provided for @fdD9Q2B.
  ///
  /// In en, this message translates to:
  /// **'Wait until the next shift to mention it'**
  String get fdD9Q2B;

  /// No description provided for @fdD9Q2C.
  ///
  /// In en, this message translates to:
  /// **'Ignore it if the door feels cool'**
  String get fdD9Q2C;

  /// No description provided for @fdD9Q2Why.
  ///
  /// In en, this message translates to:
  /// **'Report high temperatures promptly so the supervisor can check the chiller against farm rules.'**
  String get fdD9Q2Why;

  /// No description provided for @fdD9Q3.
  ///
  /// In en, this message translates to:
  /// **'A carcass smells bad?'**
  String get fdD9Q3;

  /// No description provided for @fdD9Q3A.
  ///
  /// In en, this message translates to:
  /// **'Rinse it and send it for sale'**
  String get fdD9Q3A;

  /// No description provided for @fdD9Q3B.
  ///
  /// In en, this message translates to:
  /// **'Hold it and call the authorised inspector.'**
  String get fdD9Q3B;

  /// No description provided for @fdD9Q3C.
  ///
  /// In en, this message translates to:
  /// **'Move it to the back of the chiller'**
  String get fdD9Q3C;

  /// No description provided for @fdD9Q3Why.
  ///
  /// In en, this message translates to:
  /// **'Only an authorised inspector may clear a carcass with an abnormal smell.'**
  String get fdD9Q3Why;

  /// No description provided for @fdD10Title.
  ///
  /// In en, this message translates to:
  /// **'Compost Turning'**
  String get fdD10Title;

  /// No description provided for @fdD10Badge.
  ///
  /// In en, this message translates to:
  /// **'Compost Care'**
  String get fdD10Badge;

  /// No description provided for @fdD10Q1.
  ///
  /// In en, this message translates to:
  /// **'Where do you measure temperature?'**
  String get fdD10Q1;

  /// No description provided for @fdD10Q1A.
  ///
  /// In en, this message translates to:
  /// **'On the top surface only'**
  String get fdD10Q1A;

  /// No description provided for @fdD10Q1B.
  ///
  /// In en, this message translates to:
  /// **'Deep, in several places.'**
  String get fdD10Q1B;

  /// No description provided for @fdD10Q1C.
  ///
  /// In en, this message translates to:
  /// **'Beside the base of the pile'**
  String get fdD10Q1C;

  /// No description provided for @fdD10Q1Why.
  ///
  /// In en, this message translates to:
  /// **'The surface cools fastest; deep spots show how the pile is really working.'**
  String get fdD10Q1Why;

  /// No description provided for @fdD10Q2.
  ///
  /// In en, this message translates to:
  /// **'Water runs out when squeezed?'**
  String get fdD10Q2;

  /// No description provided for @fdD10Q2A.
  ///
  /// In en, this message translates to:
  /// **'Add dry material and turn.'**
  String get fdD10Q2A;

  /// No description provided for @fdD10Q2B.
  ///
  /// In en, this message translates to:
  /// **'Sprinkle more water on top'**
  String get fdD10Q2B;

  /// No description provided for @fdD10Q2C.
  ///
  /// In en, this message translates to:
  /// **'Cover tightly and leave alone'**
  String get fdD10Q2C;

  /// No description provided for @fdD10Q2Why.
  ///
  /// In en, this message translates to:
  /// **'Too much water blocks air and causes bad smells; dry material restores balance.'**
  String get fdD10Q2Why;

  /// No description provided for @fdD10Q3.
  ///
  /// In en, this message translates to:
  /// **'The pile looks dark?'**
  String get fdD10Q3;

  /// No description provided for @fdD10Q3A.
  ///
  /// In en, this message translates to:
  /// **'Bag it immediately as finished'**
  String get fdD10Q3A;

  /// No description provided for @fdD10Q3B.
  ///
  /// In en, this message translates to:
  /// **'Skip recording temperature and smell'**
  String get fdD10Q3B;

  /// No description provided for @fdD10Q3C.
  ///
  /// In en, this message translates to:
  /// **'Still wait for the quality check.'**
  String get fdD10Q3C;

  /// No description provided for @fdD10Q3Why.
  ///
  /// In en, this message translates to:
  /// **'Dark colour alone does not confirm compost is ready; wait for the farm\'s quality check.'**
  String get fdD10Q3Why;

  /// No description provided for @fdShareTitle.
  ///
  /// In en, this message translates to:
  /// **'Share my badges with my supervisor'**
  String get fdShareTitle;

  /// No description provided for @fdShareBody.
  ///
  /// In en, this message translates to:
  /// **'Off by default. Only earned badges and the last practice date are shared for this farm, never scores. Turn it off to delete them.'**
  String get fdShareBody;

  /// No description provided for @syncItemDrillSharing.
  ///
  /// In en, this message translates to:
  /// **'Badge sharing setting'**
  String get syncItemDrillSharing;

  /// No description provided for @syncItemDrillBadges.
  ///
  /// In en, this message translates to:
  /// **'Field Drill badges'**
  String get syncItemDrillBadges;

  /// No description provided for @photoConnectOnce.
  ///
  /// In en, this message translates to:
  /// **'Connect once to see this photo.'**
  String get photoConnectOnce;

  /// No description provided for @photoOpen.
  ///
  /// In en, this message translates to:
  /// **'Open photo {number}'**
  String photoOpen(int number);

  /// No description provided for @photoSent.
  ///
  /// In en, this message translates to:
  /// **'Photos'**
  String get photoSent;

  /// No description provided for @photoUnavailable.
  ///
  /// In en, this message translates to:
  /// **'This photo could not be loaded.'**
  String get photoUnavailable;

  /// No description provided for @reportsTitle.
  ///
  /// In en, this message translates to:
  /// **'Past reports'**
  String get reportsTitle;

  /// No description provided for @reportsEmpty.
  ///
  /// In en, this message translates to:
  /// **'No reports yet.'**
  String get reportsEmpty;

  /// No description provided for @reportsNothingSaved.
  ///
  /// In en, this message translates to:
  /// **'Connect once to load reports.'**
  String get reportsNothingSaved;

  /// No description provided for @reportsLoadFailed.
  ///
  /// In en, this message translates to:
  /// **'Could not load reports.'**
  String get reportsLoadFailed;

  /// No description provided for @reportWaiting.
  ///
  /// In en, this message translates to:
  /// **'Waiting to send'**
  String get reportWaiting;

  /// No description provided for @reportByYou.
  ///
  /// In en, this message translates to:
  /// **'You'**
  String get reportByYou;

  /// No description provided for @reportByOther.
  ///
  /// In en, this message translates to:
  /// **'Another member'**
  String get reportByOther;

  /// No description provided for @reportUnknownForm.
  ///
  /// In en, this message translates to:
  /// **'Unknown form'**
  String get reportUnknownForm;

  /// No description provided for @mapPinsLayer.
  ///
  /// In en, this message translates to:
  /// **'Tasks & alerts'**
  String get mapPinsLayer;

  /// No description provided for @mapPinsWithoutPlace.
  ///
  /// In en, this message translates to:
  /// **'{count} item(s) have no place on the map'**
  String mapPinsWithoutPlace(int count);

  /// No description provided for @mapPinEmpty.
  ///
  /// In en, this message translates to:
  /// **'Nothing is open on this field now.'**
  String get mapPinEmpty;

  /// No description provided for @deviceHealthTitle.
  ///
  /// In en, this message translates to:
  /// **'Device health'**
  String get deviceHealthTitle;

  /// No description provided for @deviceHealthEmpty.
  ///
  /// In en, this message translates to:
  /// **'No devices on this farm.'**
  String get deviceHealthEmpty;

  /// No description provided for @deviceServiceDue.
  ///
  /// In en, this message translates to:
  /// **'Battery service due'**
  String get deviceServiceDue;

  /// No description provided for @deviceSilent.
  ///
  /// In en, this message translates to:
  /// **'Not reporting'**
  String get deviceSilent;

  /// No description provided for @deviceReporting.
  ///
  /// In en, this message translates to:
  /// **'Reporting'**
  String get deviceReporting;

  /// No description provided for @deviceNeverSeen.
  ///
  /// In en, this message translates to:
  /// **'Never seen'**
  String get deviceNeverSeen;

  /// No description provided for @deviceSimulated.
  ///
  /// In en, this message translates to:
  /// **'Simulated'**
  String get deviceSimulated;

  /// No description provided for @deviceBatteryDays.
  ///
  /// In en, this message translates to:
  /// **'About {days} days left'**
  String deviceBatteryDays(int days);

  /// No description provided for @compareFarmsTitle.
  ///
  /// In en, this message translates to:
  /// **'Compare farms'**
  String get compareFarmsTitle;

  /// No description provided for @compareAlertsPer100Ha.
  ///
  /// In en, this message translates to:
  /// **'Alerts per 100 ha'**
  String get compareAlertsPer100Ha;

  /// No description provided for @compareWaterStress.
  ///
  /// In en, this message translates to:
  /// **'Zones short of water'**
  String get compareWaterStress;

  /// No description provided for @compareSilentSensors.
  ///
  /// In en, this message translates to:
  /// **'Sensors not reporting'**
  String get compareSilentSensors;

  /// No description provided for @compareCompleteness.
  ///
  /// In en, this message translates to:
  /// **'Water data complete'**
  String get compareCompleteness;

  /// No description provided for @compareLoadFailed.
  ///
  /// In en, this message translates to:
  /// **'Could not load the comparison.'**
  String get compareLoadFailed;

  /// No description provided for @mapPackTitle.
  ///
  /// In en, this message translates to:
  /// **'Offline map'**
  String get mapPackTitle;

  /// No description provided for @mapPackDownload.
  ///
  /// In en, this message translates to:
  /// **'Download ({size} MB)'**
  String mapPackDownload(String size);

  /// No description provided for @mapPackUpdate.
  ///
  /// In en, this message translates to:
  /// **'Update ({size} MB)'**
  String mapPackUpdate(String size);

  /// No description provided for @mapPackDelete.
  ///
  /// In en, this message translates to:
  /// **'Delete offline map'**
  String get mapPackDelete;

  /// No description provided for @mapPackSaved.
  ///
  /// In en, this message translates to:
  /// **'Saved {date}'**
  String mapPackSaved(String date);

  /// No description provided for @mapPackMobileData.
  ///
  /// In en, this message translates to:
  /// **'You are on mobile data. Download {size} MB?'**
  String mapPackMobileData(String size);

  /// No description provided for @mapPackFailed.
  ///
  /// In en, this message translates to:
  /// **'Download failed. Your earlier map is unchanged.'**
  String get mapPackFailed;

  /// No description provided for @mapPackNotSetUp.
  ///
  /// In en, this message translates to:
  /// **'Offline maps are not set up for this server.'**
  String get mapPackNotSetUp;

  /// No description provided for @mapPackNoShapes.
  ///
  /// In en, this message translates to:
  /// **'Draw the farm on the web map first.'**
  String get mapPackNoShapes;

  /// No description provided for @mapPackTooLarge.
  ///
  /// In en, this message translates to:
  /// **'This farm\'s map is too large to download.'**
  String get mapPackTooLarge;

  /// No description provided for @mapPackUse.
  ///
  /// In en, this message translates to:
  /// **'Use offline map'**
  String get mapPackUse;

  /// No description provided for @needsCareTodayTitle.
  ///
  /// In en, this message translates to:
  /// **'Needs Care Today'**
  String get needsCareTodayTitle;

  /// No description provided for @needsCareTodayPlanLabel.
  ///
  /// In en, this message translates to:
  /// **'Vet / Supervisor Care Plan'**
  String get needsCareTodayPlanLabel;

  /// No description provided for @needsCareIsolation.
  ///
  /// In en, this message translates to:
  /// **'Isolation required'**
  String get needsCareIsolation;

  /// No description provided for @needsCareWithdrawalUntil.
  ///
  /// In en, this message translates to:
  /// **'Withdrawal hold until {date}'**
  String needsCareWithdrawalUntil(String date);

  /// No description provided for @needsCareSeverityMild.
  ///
  /// In en, this message translates to:
  /// **'Mild'**
  String get needsCareSeverityMild;

  /// No description provided for @needsCareSeverityModerate.
  ///
  /// In en, this message translates to:
  /// **'Moderate'**
  String get needsCareSeverityModerate;

  /// No description provided for @needsCareSeverityCritical.
  ///
  /// In en, this message translates to:
  /// **'Critical'**
  String get needsCareSeverityCritical;

  /// No description provided for @needsCareStatusActive.
  ///
  /// In en, this message translates to:
  /// **'Active'**
  String get needsCareStatusActive;

  /// No description provided for @needsCareStatusRecovering.
  ///
  /// In en, this message translates to:
  /// **'Recovering'**
  String get needsCareStatusRecovering;

  /// No description provided for @passportCareBanner.
  ///
  /// In en, this message translates to:
  /// **'Under Care / Sick'**
  String get passportCareBanner;

  /// No description provided for @passportCareLabel.
  ///
  /// In en, this message translates to:
  /// **'Vet / Supervisor Care Plan'**
  String get passportCareLabel;

  /// No description provided for @passportCareOpenWorkOrder.
  ///
  /// In en, this message translates to:
  /// **'Open Care Work Order'**
  String get passportCareOpenWorkOrder;

  /// No description provided for @passportCareGuideCta.
  ///
  /// In en, this message translates to:
  /// **'General Care Guide'**
  String get passportCareGuideCta;

  /// No description provided for @passportCareOpenedOn.
  ///
  /// In en, this message translates to:
  /// **'Opened {date}'**
  String passportCareOpenedOn(String date);

  /// No description provided for @numericInvalidError.
  ///
  /// In en, this message translates to:
  /// **'Enter a valid number (for example 12.5 or 12,5).'**
  String get numericInvalidError;

  /// No description provided for @localSaveFailed.
  ///
  /// In en, this message translates to:
  /// **'Could not save on this device. Your entry was kept on screen — please try again.'**
  String get localSaveFailed;

  /// No description provided for @syncErrOffline.
  ///
  /// In en, this message translates to:
  /// **'No connection to the server. Kept on device to retry later.'**
  String get syncErrOffline;

  /// No description provided for @syncErrTimeout.
  ///
  /// In en, this message translates to:
  /// **'Server took too long to respond. Kept on device to retry later.'**
  String get syncErrTimeout;

  /// No description provided for @syncErrSessionExpired.
  ///
  /// In en, this message translates to:
  /// **'Session expired. Sign in again to continue syncing.'**
  String get syncErrSessionExpired;

  /// No description provided for @apiErrValidation.
  ///
  /// In en, this message translates to:
  /// **'Some fields were rejected by validation.'**
  String get apiErrValidation;

  /// No description provided for @apiErrConflict.
  ///
  /// In en, this message translates to:
  /// **'This action conflicts with the current record state.'**
  String get apiErrConflict;

  /// No description provided for @apiErrDuplicateCode.
  ///
  /// In en, this message translates to:
  /// **'A record with this code already exists.'**
  String get apiErrDuplicateCode;

  /// No description provided for @apiErrInsufficientStock.
  ///
  /// In en, this message translates to:
  /// **'Not enough stock available.'**
  String get apiErrInsufficientStock;

  /// No description provided for @apiErrLotHeld.
  ///
  /// In en, this message translates to:
  /// **'This lot is currently held or quarantined.'**
  String get apiErrLotHeld;

  /// No description provided for @apiErrPhiHold.
  ///
  /// In en, this message translates to:
  /// **'Pre-harvest interval (PHI) hold is active.'**
  String get apiErrPhiHold;

  /// No description provided for @apiErrWithdrawalHold.
  ///
  /// In en, this message translates to:
  /// **'Withdrawal period is active.'**
  String get apiErrWithdrawalHold;

  /// No description provided for @apiErrInvalidTransition.
  ///
  /// In en, this message translates to:
  /// **'This status change is not allowed now.'**
  String get apiErrInvalidTransition;

  /// No description provided for @apiErrEquipmentRetired.
  ///
  /// In en, this message translates to:
  /// **'This equipment is retired.'**
  String get apiErrEquipmentRetired;

  /// No description provided for @apiErrInternal.
  ///
  /// In en, this message translates to:
  /// **'Server error occurred. Kept on device to retry later.'**
  String get apiErrInternal;

  /// No description provided for @unsavedTitle.
  ///
  /// In en, this message translates to:
  /// **'Discard unsaved changes?'**
  String get unsavedTitle;

  /// No description provided for @unsavedBody.
  ///
  /// In en, this message translates to:
  /// **'Your half-typed entry has not been saved yet.'**
  String get unsavedBody;

  /// No description provided for @unsavedStay.
  ///
  /// In en, this message translates to:
  /// **'Keep editing'**
  String get unsavedStay;

  /// No description provided for @unsavedDiscard.
  ///
  /// In en, this message translates to:
  /// **'Discard'**
  String get unsavedDiscard;

  /// No description provided for @opsPickZoneFirst.
  ///
  /// In en, this message translates to:
  /// **'Choose a zone first.'**
  String get opsPickZoneFirst;

  /// No description provided for @dbRecoveryTitle.
  ///
  /// In en, this message translates to:
  /// **'Local database recovered'**
  String get dbRecoveryTitle;

  /// No description provided for @dbRecoveryBody.
  ///
  /// In en, this message translates to:
  /// **'A backup copy of the unreadable local file was kept on this device. Please sign in or sync and check any recent unsent work.'**
  String get dbRecoveryBody;

  /// No description provided for @dbRecoveryDismiss.
  ///
  /// In en, this message translates to:
  /// **'Dismiss'**
  String get dbRecoveryDismiss;

  /// No description provided for @syncEditResend.
  ///
  /// In en, this message translates to:
  /// **'Edit & resend'**
  String get syncEditResend;

  /// No description provided for @syncEditUnsupported.
  ///
  /// In en, this message translates to:
  /// **'This entry type cannot be edited in a form. Compare or discard it.'**
  String get syncEditUnsupported;

  /// No description provided for @syncCacheFreshness.
  ///
  /// In en, this message translates to:
  /// **'Cached tasks, stock, equipment & alerts: {when}'**
  String syncCacheFreshness(String when);

  /// No description provided for @actionHeadEvent.
  ///
  /// In en, this message translates to:
  /// **'Head event'**
  String get actionHeadEvent;

  /// No description provided for @actionRecordBirth.
  ///
  /// In en, this message translates to:
  /// **'Record birth'**
  String get actionRecordBirth;

  /// No description provided for @syncItemHeadEvent.
  ///
  /// In en, this message translates to:
  /// **'Head event'**
  String get syncItemHeadEvent;

  /// No description provided for @syncItemBirth.
  ///
  /// In en, this message translates to:
  /// **'Birth record'**
  String get syncItemBirth;

  /// No description provided for @opsFieldEventType.
  ///
  /// In en, this message translates to:
  /// **'Event type'**
  String get opsFieldEventType;

  /// No description provided for @opsFieldHeads.
  ///
  /// In en, this message translates to:
  /// **'Head count'**
  String get opsFieldHeads;

  /// No description provided for @opsFieldDamId.
  ///
  /// In en, this message translates to:
  /// **'Dam (mother)'**
  String get opsFieldDamId;

  /// No description provided for @opsFieldSireId.
  ///
  /// In en, this message translates to:
  /// **'Sire (father, optional)'**
  String get opsFieldSireId;

  /// No description provided for @opsFieldBornOn.
  ///
  /// In en, this message translates to:
  /// **'Birth date'**
  String get opsFieldBornOn;

  /// No description provided for @opsFieldLiveBorn.
  ///
  /// In en, this message translates to:
  /// **'Live born'**
  String get opsFieldLiveBorn;

  /// No description provided for @opsFieldOffspringTag.
  ///
  /// In en, this message translates to:
  /// **'Offspring tag (optional)'**
  String get opsFieldOffspringTag;

  /// No description provided for @opsFieldOffspringSex.
  ///
  /// In en, this message translates to:
  /// **'Offspring sex'**
  String get opsFieldOffspringSex;

  /// No description provided for @opsFieldReason.
  ///
  /// In en, this message translates to:
  /// **'Reason / notes'**
  String get opsFieldReason;

  /// No description provided for @opsFieldSprayItem.
  ///
  /// In en, this message translates to:
  /// **'Spray stock item'**
  String get opsFieldSprayItem;

  /// No description provided for @opsFieldReiHours.
  ///
  /// In en, this message translates to:
  /// **'REI hours (optional)'**
  String get opsFieldReiHours;

  /// No description provided for @opsFieldQuantityUsed.
  ///
  /// In en, this message translates to:
  /// **'Quantity used (optional)'**
  String get opsFieldQuantityUsed;

  /// No description provided for @opsSprayNotInList.
  ///
  /// In en, this message translates to:
  /// **'Not in list / manual entry'**
  String get opsSprayNotInList;

  /// No description provided for @opsOptPurchase.
  ///
  /// In en, this message translates to:
  /// **'Purchase'**
  String get opsOptPurchase;

  /// No description provided for @opsOptSale.
  ///
  /// In en, this message translates to:
  /// **'Sale'**
  String get opsOptSale;

  /// No description provided for @opsOptCull.
  ///
  /// In en, this message translates to:
  /// **'Cull'**
  String get opsOptCull;

  /// No description provided for @opsOptSexUnknown.
  ///
  /// In en, this message translates to:
  /// **'Unknown'**
  String get opsOptSexUnknown;

  /// No description provided for @opsOptSexFemale.
  ///
  /// In en, this message translates to:
  /// **'Female'**
  String get opsOptSexFemale;

  /// No description provided for @opsOptSexMale.
  ///
  /// In en, this message translates to:
  /// **'Male'**
  String get opsOptSexMale;

  /// No description provided for @opsReiWarningTitle.
  ///
  /// In en, this message translates to:
  /// **'Re-entry warning (REI)'**
  String get opsReiWarningTitle;

  /// No description provided for @opsReiWarningBody.
  ///
  /// In en, this message translates to:
  /// **'Keep workers out until {when}'**
  String opsReiWarningBody(String when);

  /// No description provided for @careCueTodayTitle.
  ///
  /// In en, this message translates to:
  /// **'Care reminders'**
  String get careCueTodayTitle;

  /// No description provided for @careCueShowAll.
  ///
  /// In en, this message translates to:
  /// **'Show all'**
  String get careCueShowAll;

  /// No description provided for @careCueAsOf.
  ///
  /// In en, this message translates to:
  /// **'As of {time}'**
  String careCueAsOf(String time);

  /// No description provided for @careCuePlaceholder.
  ///
  /// In en, this message translates to:
  /// **'Not yet confirmed by an expert'**
  String get careCuePlaceholder;

  /// No description provided for @harvestAgeOldest.
  ///
  /// In en, this message translates to:
  /// **'Oldest harvest not yet loaded: {age}'**
  String harvestAgeOldest(String age);

  /// No description provided for @harvestAgeHours.
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 hour} other{{count} hours}}'**
  String harvestAgeHours(int count);

  /// No description provided for @harvestAgeDays.
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 day} other{{count} days}}'**
  String harvestAgeDays(int count);

  /// No description provided for @harvestAgeTarget.
  ///
  /// In en, this message translates to:
  /// **'Target: within {hours} hours'**
  String harvestAgeTarget(int hours);

  /// No description provided for @harvestAgeOverTarget.
  ///
  /// In en, this message translates to:
  /// **'Past the {hours}-hour target'**
  String harvestAgeOverTarget(int hours);

  /// No description provided for @careCueReentry.
  ///
  /// In en, this message translates to:
  /// **'Do not enter until {time}. {product} was sprayed.'**
  String careCueReentry(String time, String product);

  /// No description provided for @careCueRecentSpray.
  ///
  /// In en, this message translates to:
  /// **'Recently sprayed, re-entry time not recorded. Ask your supervisor.'**
  String get careCueRecentSpray;

  /// No description provided for @careCueStaleNotice.
  ///
  /// In en, this message translates to:
  /// **'Spray information last updated {time}. Check with your supervisor before entering.'**
  String careCueStaleNotice(String time);

  /// No description provided for @careCueSprayUnavailable.
  ///
  /// In en, this message translates to:
  /// **'Spray information unavailable. Ask your supervisor.'**
  String get careCueSprayUnavailable;

  /// No description provided for @careCueSprayHidden.
  ///
  /// In en, this message translates to:
  /// **'Spray information is not visible to you. Ask your supervisor.'**
  String get careCueSprayHidden;

  /// No description provided for @careCueHeads.
  ///
  /// In en, this message translates to:
  /// **'Heads travelling: {heads}.'**
  String careCueHeads(String heads);

  /// No description provided for @careCuePondWater.
  ///
  /// In en, this message translates to:
  /// **'Check the pond water before feeding: {reasons}. Reading taken {time}.'**
  String careCuePondWater(String reasons, String time);

  /// No description provided for @careCueHoldFeedTransport.
  ///
  /// In en, this message translates to:
  /// **'Hold feed, keep water available. Transport planned {date}.'**
  String careCueHoldFeedTransport(String date);

  /// No description provided for @careCueHoldFeedSlaughter.
  ///
  /// In en, this message translates to:
  /// **'Hold feed, keep water available. Slaughter planned {date}.'**
  String careCueHoldFeedSlaughter(String date);

  /// No description provided for @careCueHoldFeedHarvest.
  ///
  /// In en, this message translates to:
  /// **'Hold feed before harvest. Harvest planned {date}.'**
  String careCueHoldFeedHarvest(String date);

  /// No description provided for @careCueOnlyAnimals.
  ///
  /// In en, this message translates to:
  /// **'Only these animals: {tags}.'**
  String careCueOnlyAnimals(String tags);

  /// No description provided for @careCueGradeSizes.
  ///
  /// In en, this message translates to:
  /// **'Day {days} since stocking: check fish sizes and grade them.'**
  String careCueGradeSizes(String days);

  /// No description provided for @careCueFeedTray.
  ///
  /// In en, this message translates to:
  /// **'Check the feed tray. Molting or low appetite can leave feed uneaten.'**
  String get careCueFeedTray;

  /// No description provided for @careCueBrooding.
  ///
  /// In en, this message translates to:
  /// **'Brooding period: check chick warmth, drinking water and behaviour.'**
  String get careCueBrooding;

  /// No description provided for @careCueFeedStage.
  ///
  /// In en, this message translates to:
  /// **'Day {days}: check whether this flock is due to change to grower feed.'**
  String careCueFeedStage(String days);

  /// No description provided for @careCueLateHeat.
  ///
  /// In en, this message translates to:
  /// **'Late growth, from day {days}: watch for heat stress and keep water available.'**
  String careCueLateHeat(String days);

  /// No description provided for @careCueReasonDoLow.
  ///
  /// In en, this message translates to:
  /// **'low dissolved oxygen'**
  String get careCueReasonDoLow;

  /// No description provided for @careCueReasonTemp.
  ///
  /// In en, this message translates to:
  /// **'water temperature out of range'**
  String get careCueReasonTemp;

  /// No description provided for @careCueReasonPh.
  ///
  /// In en, this message translates to:
  /// **'pH out of range'**
  String get careCueReasonPh;

  /// No description provided for @careCueReasonSalinity.
  ///
  /// In en, this message translates to:
  /// **'salinity out of range'**
  String get careCueReasonSalinity;

  /// No description provided for @careCueNewerReading.
  ///
  /// In en, this message translates to:
  /// **'A newer reading is waiting to be sent'**
  String get careCueNewerReading;

  /// No description provided for @careCueRecordWater.
  ///
  /// In en, this message translates to:
  /// **'Record a water reading'**
  String get careCueRecordWater;

  /// No description provided for @careCueNewArrival.
  ///
  /// In en, this message translates to:
  /// **'{heads} head arrived on {date}. Check eating, drinking and behaviour every day, and tell your supervisor about anything unusual.'**
  String careCueNewArrival(String heads, String date);

  /// No description provided for @careCuePostWeaning.
  ///
  /// In en, this message translates to:
  /// **'{tag} reached weaning age on {date}. Raise concentrate feed slowly and watch water intake.'**
  String careCuePostWeaning(String tag, String date);

  /// No description provided for @careCuePostWeaningHerd.
  ///
  /// In en, this message translates to:
  /// **'{count} young animals are just past weaning age. Raise concentrate feed slowly and watch water intake.'**
  String careCuePostWeaningHerd(String count);

  /// No description provided for @careCuePalmImmature.
  ///
  /// In en, this message translates to:
  /// **'Young oil palm, {age} years: castration (kastrasi), circle weeding and cover crop care.'**
  String careCuePalmImmature(String age);

  /// No description provided for @careCuePalmMature.
  ///
  /// In en, this message translates to:
  /// **'Mature oil palm, {age} years: pruning, keep circles and paths clear, pick up loose fruit.'**
  String careCuePalmMature(String age);

  /// No description provided for @careCueTreeImmature.
  ///
  /// In en, this message translates to:
  /// **'Young trees, {age} years: keep the circle around each tree weeded and look after the cover crop.'**
  String careCueTreeImmature(String age);

  /// No description provided for @careCueTreeMature.
  ///
  /// In en, this message translates to:
  /// **'Mature trees, {age} years: prune and keep the access paths clear.'**
  String careCueTreeMature(String age);

  /// No description provided for @careCueStageNow.
  ///
  /// In en, this message translates to:
  /// **'{kind, select, transplanting{{crop} is being transplanted.} silking{{crop} is silking.} flowering{{crop} is flowering.} fruit_set{{crop} is setting fruit.} other{{crop} is at a critical stage.}} Check with your supervisor before spraying.'**
  String careCueStageNow(String crop, String kind);

  /// No description provided for @careCueStageExpected.
  ///
  /// In en, this message translates to:
  /// **'{kind, select, transplanting{{crop}: transplanting expected {date}.} silking{{crop}: silking expected {date}.} flowering{{crop}: flowering expected {date}.} fruit_set{{crop}: fruit set expected {date}.} other{{crop}: critical stage expected {date}.}} Check with your supervisor before spraying.'**
  String careCueStageExpected(String crop, String kind, String date);

  /// No description provided for @passportMilestonesTitle.
  ///
  /// In en, this message translates to:
  /// **'Harvest & Milestone Estimates'**
  String get passportMilestonesTitle;

  /// No description provided for @milestonePlaceholder.
  ///
  /// In en, this message translates to:
  /// **'Placeholder trait'**
  String get milestonePlaceholder;

  /// No description provided for @milestoneCodeCropHarvest.
  ///
  /// In en, this message translates to:
  /// **'Crop harvest'**
  String get milestoneCodeCropHarvest;

  /// No description provided for @milestoneCodeOilPalmNextRound.
  ///
  /// In en, this message translates to:
  /// **'Next oil palm round'**
  String get milestoneCodeOilPalmNextRound;

  /// No description provided for @milestoneCodePoultryPointOfLay.
  ///
  /// In en, this message translates to:
  /// **'Point of lay'**
  String get milestoneCodePoultryPointOfLay;

  /// No description provided for @milestoneCodePoultryPeakLay.
  ///
  /// In en, this message translates to:
  /// **'Peak lay'**
  String get milestoneCodePoultryPeakLay;

  /// No description provided for @milestoneCodePoultryCulling.
  ///
  /// In en, this message translates to:
  /// **'Culling date'**
  String get milestoneCodePoultryCulling;

  /// No description provided for @milestoneCodePoultryHatch.
  ///
  /// In en, this message translates to:
  /// **'Expected hatch'**
  String get milestoneCodePoultryHatch;

  /// No description provided for @milestoneCodePondTargetSize.
  ///
  /// In en, this message translates to:
  /// **'Target harvest size'**
  String get milestoneCodePondTargetSize;

  /// No description provided for @milestoneStatusOverdue.
  ///
  /// In en, this message translates to:
  /// **'Overdue'**
  String get milestoneStatusOverdue;

  /// No description provided for @milestoneStatusDueSoon.
  ///
  /// In en, this message translates to:
  /// **'Due soon'**
  String get milestoneStatusDueSoon;

  /// No description provided for @milestoneStatusUpcoming.
  ///
  /// In en, this message translates to:
  /// **'Upcoming'**
  String get milestoneStatusUpcoming;

  /// No description provided for @milestoneStatusReady.
  ///
  /// In en, this message translates to:
  /// **'Ready'**
  String get milestoneStatusReady;

  /// No description provided for @milestoneStatusMissingData.
  ///
  /// In en, this message translates to:
  /// **'Missing data'**
  String get milestoneStatusMissingData;

  /// No description provided for @milestoneDaysOverdue.
  ///
  /// In en, this message translates to:
  /// **'{days}d overdue'**
  String milestoneDaysOverdue(int days);

  /// No description provided for @milestoneDaysReady.
  ///
  /// In en, this message translates to:
  /// **'Due today / ready'**
  String get milestoneDaysReady;

  /// No description provided for @milestoneDaysIn.
  ///
  /// In en, this message translates to:
  /// **'In {days}d'**
  String milestoneDaysIn(int days);

  /// No description provided for @milestoneMissingNoHarvestGddTrait.
  ///
  /// In en, this message translates to:
  /// **'Harvest GDD target not set'**
  String get milestoneMissingNoHarvestGddTrait;

  /// No description provided for @milestoneMissingNoRecentGdd.
  ///
  /// In en, this message translates to:
  /// **'Needs recent GDD readings'**
  String get milestoneMissingNoRecentGdd;

  /// No description provided for @milestoneMissingZeroGddRate.
  ///
  /// In en, this message translates to:
  /// **'Recent GDD gain is zero'**
  String get milestoneMissingZeroGddRate;

  /// No description provided for @milestoneMissingNoHarvestHistory.
  ///
  /// In en, this message translates to:
  /// **'No harvest history'**
  String get milestoneMissingNoHarvestHistory;

  /// No description provided for @milestoneMissingNoRotationTrait.
  ///
  /// In en, this message translates to:
  /// **'Rotation interval not set'**
  String get milestoneMissingNoRotationTrait;

  /// No description provided for @milestoneMissingPlacedOn.
  ///
  /// In en, this message translates to:
  /// **'Placement date not recorded'**
  String get milestoneMissingPlacedOn;

  /// No description provided for @milestoneMissingHatchSetOn.
  ///
  /// In en, this message translates to:
  /// **'Incubation set date not recorded'**
  String get milestoneMissingHatchSetOn;

  /// No description provided for @milestoneMissingNoPoultryTrait.
  ///
  /// In en, this message translates to:
  /// **'Assign a poultry profile with milestone days'**
  String get milestoneMissingNoPoultryTrait;

  /// No description provided for @milestoneMissingNoRecentSample.
  ///
  /// In en, this message translates to:
  /// **'Needs a recent weight sample'**
  String get milestoneMissingNoRecentSample;

  /// No description provided for @milestoneMissingNoTargetSizeTrait.
  ///
  /// In en, this message translates to:
  /// **'Target harvest weight not set'**
  String get milestoneMissingNoTargetSizeTrait;

  /// No description provided for @milestoneMissingNoGrowthConfig.
  ///
  /// In en, this message translates to:
  /// **'Growth bands not configured'**
  String get milestoneMissingNoGrowthConfig;

  /// No description provided for @milestoneMissingHorizonExceeded.
  ///
  /// In en, this message translates to:
  /// **'Beyond 2-year projection window'**
  String get milestoneMissingHorizonExceeded;

  /// No description provided for @backupPowerTitle.
  ///
  /// In en, this message translates to:
  /// **'Backup power'**
  String get backupPowerTitle;

  /// No description provided for @backupPowerAdvisory.
  ///
  /// In en, this message translates to:
  /// **'Record-only readiness view. This app never switches breakers, starts generators, or controls pumps.'**
  String get backupPowerAdvisory;

  /// No description provided for @backupPowerEmpty.
  ///
  /// In en, this message translates to:
  /// **'No generators cached yet. Add a generator in Equipment and sync.'**
  String get backupPowerEmpty;

  /// No description provided for @backupPowerUnlinkedTitle.
  ///
  /// In en, this message translates to:
  /// **'Unlinked critical assets'**
  String get backupPowerUnlinkedTitle;

  /// No description provided for @backupPowerUnlinkedCount.
  ///
  /// In en, this message translates to:
  /// **'{count} unlinked critical assets'**
  String backupPowerUnlinkedCount(int count);

  /// No description provided for @backupPowerStatusReady.
  ///
  /// In en, this message translates to:
  /// **'Ready'**
  String get backupPowerStatusReady;

  /// No description provided for @backupPowerStatusWarning.
  ///
  /// In en, this message translates to:
  /// **'Warning'**
  String get backupPowerStatusWarning;

  /// No description provided for @backupPowerStatusCritical.
  ///
  /// In en, this message translates to:
  /// **'Critical'**
  String get backupPowerStatusCritical;

  /// No description provided for @backupPowerStatusRetired.
  ///
  /// In en, this message translates to:
  /// **'Retired'**
  String get backupPowerStatusRetired;

  /// No description provided for @backupPowerEqOperational.
  ///
  /// In en, this message translates to:
  /// **'Operational'**
  String get backupPowerEqOperational;

  /// No description provided for @backupPowerEqUnderRepair.
  ///
  /// In en, this message translates to:
  /// **'Under repair'**
  String get backupPowerEqUnderRepair;

  /// No description provided for @backupPowerEqRetired.
  ///
  /// In en, this message translates to:
  /// **'Retired'**
  String get backupPowerEqRetired;

  /// No description provided for @backupPowerFuelLabel.
  ///
  /// In en, this message translates to:
  /// **'Fuel'**
  String get backupPowerFuelLabel;

  /// No description provided for @backupPowerRuntimeLabel.
  ///
  /// In en, this message translates to:
  /// **'Est. runtime'**
  String get backupPowerRuntimeLabel;

  /// No description provided for @backupPowerSharedRuntimeLabel.
  ///
  /// In en, this message translates to:
  /// **'Shared pool runtime'**
  String get backupPowerSharedRuntimeLabel;

  /// No description provided for @backupPowerSharedIncomplete.
  ///
  /// In en, this message translates to:
  /// **'Shared pool runtime incomplete (missing peer burn rate)'**
  String get backupPowerSharedIncomplete;

  /// No description provided for @backupPowerLinkedAssets.
  ///
  /// In en, this message translates to:
  /// **'Linked assets ({count})'**
  String backupPowerLinkedAssets(int count);

  /// No description provided for @backupPowerNoLinkedAssets.
  ///
  /// In en, this message translates to:
  /// **'No assets linked yet.'**
  String get backupPowerNoLinkedAssets;

  /// No description provided for @backupPowerLastDrill.
  ///
  /// In en, this message translates to:
  /// **'Last drill'**
  String get backupPowerLastDrill;

  /// No description provided for @backupPowerNeverDrilled.
  ///
  /// In en, this message translates to:
  /// **'Never drilled'**
  String get backupPowerNeverDrilled;

  /// No description provided for @backupPowerDrillOk.
  ///
  /// In en, this message translates to:
  /// **'Drill OK'**
  String get backupPowerDrillOk;

  /// No description provided for @backupPowerDrillDueSoon.
  ///
  /// In en, this message translates to:
  /// **'Due soon'**
  String get backupPowerDrillDueSoon;

  /// No description provided for @backupPowerDrillOverdue.
  ///
  /// In en, this message translates to:
  /// **'Overdue'**
  String get backupPowerDrillOverdue;

  /// No description provided for @backupPowerDrillIssues.
  ///
  /// In en, this message translates to:
  /// **'Issues found'**
  String get backupPowerDrillIssues;

  /// No description provided for @backupPowerDrillFailed.
  ///
  /// In en, this message translates to:
  /// **'Failed'**
  String get backupPowerDrillFailed;

  /// No description provided for @backupPowerOutcomePass.
  ///
  /// In en, this message translates to:
  /// **'Pass'**
  String get backupPowerOutcomePass;

  /// No description provided for @backupPowerOutcomeIssues.
  ///
  /// In en, this message translates to:
  /// **'Pass with issues'**
  String get backupPowerOutcomeIssues;

  /// No description provided for @backupPowerOutcomeFail.
  ///
  /// In en, this message translates to:
  /// **'Fail'**
  String get backupPowerOutcomeFail;

  /// No description provided for @backupPowerLogDrill.
  ///
  /// In en, this message translates to:
  /// **'Log load-transfer drill'**
  String get backupPowerLogDrill;

  /// No description provided for @backupPowerDrillQueued.
  ///
  /// In en, this message translates to:
  /// **'Load-transfer drill queued for sync.'**
  String get backupPowerDrillQueued;

  /// No description provided for @backupPowerPendingDrill.
  ///
  /// In en, this message translates to:
  /// **'Pending sync'**
  String get backupPowerPendingDrill;

  /// No description provided for @backupPowerTransferSec.
  ///
  /// In en, this message translates to:
  /// **'Transfer time (seconds)'**
  String get backupPowerTransferSec;

  /// No description provided for @backupPowerDurationMin.
  ///
  /// In en, this message translates to:
  /// **'Duration (minutes)'**
  String get backupPowerDurationMin;

  /// No description provided for @backupPowerLoadKw.
  ///
  /// In en, this message translates to:
  /// **'Load tested (kW)'**
  String get backupPowerLoadKw;

  /// No description provided for @backupPowerFuelBefore.
  ///
  /// In en, this message translates to:
  /// **'Fuel before (L)'**
  String get backupPowerFuelBefore;

  /// No description provided for @backupPowerFuelAfter.
  ///
  /// In en, this message translates to:
  /// **'Fuel after (L)'**
  String get backupPowerFuelAfter;

  /// No description provided for @backupPowerTestedAssets.
  ///
  /// In en, this message translates to:
  /// **'Assets verified'**
  String get backupPowerTestedAssets;

  /// No description provided for @backupPowerIssuesFound.
  ///
  /// In en, this message translates to:
  /// **'Issues found'**
  String get backupPowerIssuesFound;

  /// No description provided for @backupPowerIssuesRequired.
  ///
  /// In en, this message translates to:
  /// **'Describe issues when outcome is not Pass.'**
  String get backupPowerIssuesRequired;

  /// No description provided for @backupPowerFuelOrderError.
  ///
  /// In en, this message translates to:
  /// **'Fuel after cannot exceed fuel before.'**
  String get backupPowerFuelOrderError;

  /// No description provided for @backupPowerNotes.
  ///
  /// In en, this message translates to:
  /// **'Notes'**
  String get backupPowerNotes;

  /// No description provided for @backupPowerSaveDrill.
  ///
  /// In en, this message translates to:
  /// **'Save drill'**
  String get backupPowerSaveDrill;

  /// No description provided for @backupPowerAssetColdRoom.
  ///
  /// In en, this message translates to:
  /// **'Cold room'**
  String get backupPowerAssetColdRoom;

  /// No description provided for @backupPowerAssetWaterUnit.
  ///
  /// In en, this message translates to:
  /// **'Water unit'**
  String get backupPowerAssetWaterUnit;

  /// No description provided for @backupPowerAssetPump.
  ///
  /// In en, this message translates to:
  /// **'Pump'**
  String get backupPowerAssetPump;

  /// No description provided for @backupPowerHoursValue.
  ///
  /// In en, this message translates to:
  /// **'{hours} h'**
  String backupPowerHoursValue(String hours);

  /// No description provided for @backupPowerLitresValue.
  ///
  /// In en, this message translates to:
  /// **'{litres} L'**
  String backupPowerLitresValue(String litres);

  /// No description provided for @backupPowerOverload.
  ///
  /// In en, this message translates to:
  /// **'Connected load exceeds rated kW capacity.'**
  String get backupPowerOverload;

  /// No description provided for @contractorJobsTitle.
  ///
  /// In en, this message translates to:
  /// **'Contractor jobs'**
  String get contractorJobsTitle;

  /// No description provided for @contractorJobsDisclaimer.
  ///
  /// In en, this message translates to:
  /// **'Record-only progress and sign-off log with no payments or banking transactions.'**
  String get contractorJobsDisclaimer;

  /// No description provided for @contractorJobsEmpty.
  ///
  /// In en, this message translates to:
  /// **'No contractor jobs cached yet.'**
  String get contractorJobsEmpty;

  /// No description provided for @contractorWorkClearing.
  ///
  /// In en, this message translates to:
  /// **'Clearing'**
  String get contractorWorkClearing;

  /// No description provided for @contractorWorkPruning.
  ///
  /// In en, this message translates to:
  /// **'Pruning'**
  String get contractorWorkPruning;

  /// No description provided for @contractorWorkWeeding.
  ///
  /// In en, this message translates to:
  /// **'Weeding'**
  String get contractorWorkWeeding;

  /// No description provided for @contractorWorkDredging.
  ///
  /// In en, this message translates to:
  /// **'Dredging'**
  String get contractorWorkDredging;

  /// No description provided for @contractorWorkOther.
  ///
  /// In en, this message translates to:
  /// **'Other'**
  String get contractorWorkOther;

  /// No description provided for @contractorStatusOpen.
  ///
  /// In en, this message translates to:
  /// **'Open'**
  String get contractorStatusOpen;

  /// No description provided for @contractorStatusInProgress.
  ///
  /// In en, this message translates to:
  /// **'In progress'**
  String get contractorStatusInProgress;

  /// No description provided for @contractorStatusSignedOff.
  ///
  /// In en, this message translates to:
  /// **'Signed off'**
  String get contractorStatusSignedOff;

  /// No description provided for @contractorStatusCancelled.
  ///
  /// In en, this message translates to:
  /// **'Cancelled'**
  String get contractorStatusCancelled;

  /// No description provided for @contractorPhotoCount.
  ///
  /// In en, this message translates to:
  /// **'{count} photo(s)'**
  String contractorPhotoCount(int count);

  /// No description provided for @contractorProgressPctLabel.
  ///
  /// In en, this message translates to:
  /// **'Progress (%)'**
  String get contractorProgressPctLabel;

  /// No description provided for @contractorCompletedQtyLabel.
  ///
  /// In en, this message translates to:
  /// **'Completed qty (optional)'**
  String get contractorCompletedQtyLabel;

  /// No description provided for @contractorProgressNoteLabel.
  ///
  /// In en, this message translates to:
  /// **'Progress notes'**
  String get contractorProgressNoteLabel;

  /// No description provided for @contractorAddPhoto.
  ///
  /// In en, this message translates to:
  /// **'Add photo'**
  String get contractorAddPhoto;

  /// No description provided for @contractorSaveProgress.
  ///
  /// In en, this message translates to:
  /// **'Save progress offline'**
  String get contractorSaveProgress;

  /// No description provided for @contractorProgressInvalid.
  ///
  /// In en, this message translates to:
  /// **'Enter progress between 0 and 100 and a note.'**
  String get contractorProgressInvalid;

  /// No description provided for @contractorSignOffTitle.
  ///
  /// In en, this message translates to:
  /// **'Supervisor sign-off (online)'**
  String get contractorSignOffTitle;

  /// No description provided for @contractorApprove.
  ///
  /// In en, this message translates to:
  /// **'Approve'**
  String get contractorApprove;

  /// No description provided for @contractorReject.
  ///
  /// In en, this message translates to:
  /// **'Rework'**
  String get contractorReject;

  /// No description provided for @contractorNoPhotoReasonLabel.
  ///
  /// In en, this message translates to:
  /// **'Reason without photo'**
  String get contractorNoPhotoReasonLabel;

  /// No description provided for @contractorSignOffNoteLabel.
  ///
  /// In en, this message translates to:
  /// **'Sign-off note'**
  String get contractorSignOffNoteLabel;

  /// No description provided for @contractorSubmitSignOff.
  ///
  /// In en, this message translates to:
  /// **'Submit decision'**
  String get contractorSubmitSignOff;

  /// No description provided for @contractorSignOffSaved.
  ///
  /// In en, this message translates to:
  /// **'Decision saved.'**
  String get contractorSignOffSaved;

  /// No description provided for @contractorSignOffNeedsProgress.
  ///
  /// In en, this message translates to:
  /// **'Save a progress entry before approving.'**
  String get contractorSignOffNeedsProgress;

  /// No description provided for @contractorSignOffInvalid.
  ///
  /// In en, this message translates to:
  /// **'Add a note and, if approving without photos, a reason.'**
  String get contractorSignOffInvalid;

  /// No description provided for @contractorProgressRecord.
  ///
  /// In en, this message translates to:
  /// **'Contractor progress'**
  String get contractorProgressRecord;

  /// No description provided for @receiptTitle.
  ///
  /// In en, this message translates to:
  /// **'Receive delivery'**
  String get receiptTitle;

  /// No description provided for @receiptOrder.
  ///
  /// In en, this message translates to:
  /// **'Purchase order'**
  String get receiptOrder;

  /// No description provided for @receiptDate.
  ///
  /// In en, this message translates to:
  /// **'Delivery date'**
  String get receiptDate;

  /// No description provided for @receiptNoteNo.
  ///
  /// In en, this message translates to:
  /// **'Delivery note number'**
  String get receiptNoteNo;

  /// No description provided for @receiptOutstanding.
  ///
  /// In en, this message translates to:
  /// **'{qty} still to come'**
  String receiptOutstanding(String qty);

  /// No description provided for @receiptAccepted.
  ///
  /// In en, this message translates to:
  /// **'Accepted quantity'**
  String get receiptAccepted;

  /// No description provided for @receiptRejected.
  ///
  /// In en, this message translates to:
  /// **'Rejected quantity'**
  String get receiptRejected;

  /// No description provided for @receiptReason.
  ///
  /// In en, this message translates to:
  /// **'Reason for rejection'**
  String get receiptReason;

  /// No description provided for @receiptReasonDamaged.
  ///
  /// In en, this message translates to:
  /// **'Damaged'**
  String get receiptReasonDamaged;

  /// No description provided for @receiptReasonExpired.
  ///
  /// In en, this message translates to:
  /// **'Expired'**
  String get receiptReasonExpired;

  /// No description provided for @receiptReasonWrongItem.
  ///
  /// In en, this message translates to:
  /// **'Wrong item'**
  String get receiptReasonWrongItem;

  /// No description provided for @receiptReasonPoorQuality.
  ///
  /// In en, this message translates to:
  /// **'Poor quality'**
  String get receiptReasonPoorQuality;

  /// No description provided for @receiptReasonOther.
  ///
  /// In en, this message translates to:
  /// **'Other'**
  String get receiptReasonOther;

  /// No description provided for @receiptLot.
  ///
  /// In en, this message translates to:
  /// **'Lot code'**
  String get receiptLot;

  /// No description provided for @receiptExpires.
  ///
  /// In en, this message translates to:
  /// **'Expiry date'**
  String get receiptExpires;

  /// No description provided for @receiptBin.
  ///
  /// In en, this message translates to:
  /// **'Bin'**
  String get receiptBin;

  /// No description provided for @receiptAddLot.
  ///
  /// In en, this message translates to:
  /// **'Add another lot'**
  String get receiptAddLot;

  /// No description provided for @receiptNotes.
  ///
  /// In en, this message translates to:
  /// **'Notes'**
  String get receiptNotes;

  /// No description provided for @receiptAddPhoto.
  ///
  /// In en, this message translates to:
  /// **'Add photo'**
  String get receiptAddPhoto;

  /// No description provided for @receiptNoPhotoHint.
  ///
  /// In en, this message translates to:
  /// **'No photo yet. You can still save, but the reviewer must give a reason.'**
  String get receiptNoPhotoHint;

  /// No description provided for @countTitle.
  ///
  /// In en, this message translates to:
  /// **'Count stock'**
  String get countTitle;

  /// No description provided for @countCounted.
  ///
  /// In en, this message translates to:
  /// **'Counted quantity'**
  String get countCounted;

  /// No description provided for @countAddFound.
  ///
  /// In en, this message translates to:
  /// **'Add a lot that is not listed'**
  String get countAddFound;

  /// No description provided for @countNotCounted.
  ///
  /// In en, this message translates to:
  /// **'Not counted yet:'**
  String get countNotCounted;

  /// No description provided for @countSendUseFirst.
  ///
  /// In en, this message translates to:
  /// **'Send your saved stock use first, then count.'**
  String get countSendUseFirst;

  /// No description provided for @alertParasiteControlDue.
  ///
  /// In en, this message translates to:
  /// **'Antiparasitic review due'**
  String get alertParasiteControlDue;

  /// No description provided for @parasiteHeading.
  ///
  /// In en, this message translates to:
  /// **'Parasite Control Cues'**
  String get parasiteHeading;

  /// No description provided for @parasiteAdvisory.
  ///
  /// In en, this message translates to:
  /// **'Advisory schedule cues only. No automatic treatments or diagnoses.'**
  String get parasiteAdvisory;

  /// No description provided for @parasiteStateOverdue.
  ///
  /// In en, this message translates to:
  /// **'Overdue'**
  String get parasiteStateOverdue;

  /// No description provided for @parasiteStateDueSoon.
  ///
  /// In en, this message translates to:
  /// **'Due soon'**
  String get parasiteStateDueSoon;

  /// No description provided for @parasiteStateFollowUpDue.
  ///
  /// In en, this message translates to:
  /// **'Follow-up due'**
  String get parasiteStateFollowUpDue;

  /// No description provided for @parasiteStateOnTrack.
  ///
  /// In en, this message translates to:
  /// **'On track'**
  String get parasiteStateOnTrack;

  /// No description provided for @parasiteStateUnscheduled.
  ///
  /// In en, this message translates to:
  /// **'Unscheduled'**
  String get parasiteStateUnscheduled;

  /// No description provided for @parasiteStateDeferred.
  ///
  /// In en, this message translates to:
  /// **'Deferred'**
  String get parasiteStateDeferred;

  /// No description provided for @parasiteRotationWarning.
  ///
  /// In en, this message translates to:
  /// **'{group} ×{count} (consider rotating MoA)'**
  String parasiteRotationWarning(String group, int count);

  /// No description provided for @parasiteRotationOk.
  ///
  /// In en, this message translates to:
  /// **'{group} ×{count}'**
  String parasiteRotationOk(String group, int count);

  /// No description provided for @parasiteNextDue.
  ///
  /// In en, this message translates to:
  /// **'Next due: {date}'**
  String parasiteNextDue(String date);

  /// No description provided for @syncItemParasiteAck.
  ///
  /// In en, this message translates to:
  /// **'Parasite cue acknowledged'**
  String get syncItemParasiteAck;

  /// No description provided for @parasiteAckReason.
  ///
  /// In en, this message translates to:
  /// **'Reason'**
  String get parasiteAckReason;

  /// No description provided for @parasiteAcknowledge.
  ///
  /// In en, this message translates to:
  /// **'Acknowledge'**
  String get parasiteAcknowledge;

  /// No description provided for @parasiteQueuedOffline.
  ///
  /// In en, this message translates to:
  /// **'Saved offline to send when online.'**
  String get parasiteQueuedOffline;

  /// No description provided for @parasiteTriggerInterval.
  ///
  /// In en, this message translates to:
  /// **'Interval'**
  String get parasiteTriggerInterval;

  /// No description provided for @parasiteTriggerFollowUp.
  ///
  /// In en, this message translates to:
  /// **'Vet follow-up'**
  String get parasiteTriggerFollowUp;

  /// No description provided for @parasiteTriggerPaddockMove.
  ///
  /// In en, this message translates to:
  /// **'Post-paddock move'**
  String get parasiteTriggerPaddockMove;

  /// No description provided for @parasiteTriggerSeasonal.
  ///
  /// In en, this message translates to:
  /// **'Seasonal window'**
  String get parasiteTriggerSeasonal;

  /// No description provided for @parasitePaddockDetail.
  ///
  /// In en, this message translates to:
  /// **'Paddock: {label}'**
  String parasitePaddockDetail(String label);

  /// No description provided for @parasiteSeasonDetail.
  ///
  /// In en, this message translates to:
  /// **'Season: {label}'**
  String parasiteSeasonDetail(String label);

  /// No description provided for @nfcWriteAction.
  ///
  /// In en, this message translates to:
  /// **'Write NFC tag'**
  String get nfcWriteAction;

  /// No description provided for @nfcWritePrompt.
  ///
  /// In en, this message translates to:
  /// **'Hold a blank NFC tag near the phone for {label}.'**
  String nfcWritePrompt(String label);

  /// No description provided for @nfcWriteSuccess.
  ///
  /// In en, this message translates to:
  /// **'NFC tag written for {label}.'**
  String nfcWriteSuccess(String label);

  /// No description provided for @nfcWriteReadOnly.
  ///
  /// In en, this message translates to:
  /// **'This NFC tag is read-only.'**
  String get nfcWriteReadOnly;

  /// No description provided for @nfcWriteTooSmall.
  ///
  /// In en, this message translates to:
  /// **'This NFC tag does not have enough space.'**
  String get nfcWriteTooSmall;

  /// No description provided for @nfcWriteUnavailable.
  ///
  /// In en, this message translates to:
  /// **'NFC is not available on this phone.'**
  String get nfcWriteUnavailable;

  /// No description provided for @nfcWriteCancelled.
  ///
  /// In en, this message translates to:
  /// **'NFC write timed out or was cancelled.'**
  String get nfcWriteCancelled;

  /// No description provided for @nfcWriteFailed.
  ///
  /// In en, this message translates to:
  /// **'Could not write to this NFC tag.'**
  String get nfcWriteFailed;

  /// No description provided for @repeatLastEntry.
  ///
  /// In en, this message translates to:
  /// **'Repeat last entry'**
  String get repeatLastEntry;

  /// No description provided for @gloveModeTitle.
  ///
  /// In en, this message translates to:
  /// **'High-contrast glove mode'**
  String get gloveModeTitle;

  /// No description provided for @gloveModeSubtitle.
  ///
  /// In en, this message translates to:
  /// **'Larger buttons and high-contrast colors for bright outdoor work.'**
  String get gloveModeSubtitle;

  /// No description provided for @gateTitle.
  ///
  /// In en, this message translates to:
  /// **'Gate check-in'**
  String get gateTitle;

  /// No description provided for @gateAdvisory.
  ///
  /// In en, this message translates to:
  /// **'A record only. It does not control a gate and does not diagnose any disease.'**
  String get gateAdvisory;

  /// No description provided for @gateScanPass.
  ///
  /// In en, this message translates to:
  /// **'Scan pass or plate'**
  String get gateScanPass;

  /// No description provided for @gatePlate.
  ///
  /// In en, this message translates to:
  /// **'Vehicle plate'**
  String get gatePlate;

  /// No description provided for @gateVisitorName.
  ///
  /// In en, this message translates to:
  /// **'Visitor name'**
  String get gateVisitorName;

  /// No description provided for @gateCategory.
  ///
  /// In en, this message translates to:
  /// **'Visitor type'**
  String get gateCategory;

  /// No description provided for @gateCategoryFeedTruck.
  ///
  /// In en, this message translates to:
  /// **'Feed truck'**
  String get gateCategoryFeedTruck;

  /// No description provided for @gateCategoryBuyer.
  ///
  /// In en, this message translates to:
  /// **'Buyer'**
  String get gateCategoryBuyer;

  /// No description provided for @gateCategoryContractor.
  ///
  /// In en, this message translates to:
  /// **'Contractor'**
  String get gateCategoryContractor;

  /// No description provided for @gateCategoryVet.
  ///
  /// In en, this message translates to:
  /// **'Vet'**
  String get gateCategoryVet;

  /// No description provided for @gateCategoryVisitor.
  ///
  /// In en, this message translates to:
  /// **'Visitor'**
  String get gateCategoryVisitor;

  /// No description provided for @gateCategoryOther.
  ///
  /// In en, this message translates to:
  /// **'Other'**
  String get gateCategoryOther;

  /// No description provided for @gateOrganization.
  ///
  /// In en, this message translates to:
  /// **'Company'**
  String get gateOrganization;

  /// No description provided for @gateWheelDip.
  ///
  /// In en, this message translates to:
  /// **'Wheel dip / disinfection checked'**
  String get gateWheelDip;

  /// No description provided for @gateDisinfection.
  ///
  /// In en, this message translates to:
  /// **'Disinfection method'**
  String get gateDisinfection;

  /// No description provided for @gatePriorFarm.
  ///
  /// In en, this message translates to:
  /// **'Farm visited before this one'**
  String get gatePriorFarm;

  /// No description provided for @gateRisk.
  ///
  /// In en, this message translates to:
  /// **'Risk focus'**
  String get gateRisk;

  /// No description provided for @gateRiskPmk.
  ///
  /// In en, this message translates to:
  /// **'PMK (foot-and-mouth)'**
  String get gateRiskPmk;

  /// No description provided for @gateRiskAsf.
  ///
  /// In en, this message translates to:
  /// **'ASF (African swine fever)'**
  String get gateRiskAsf;

  /// No description provided for @gateRiskWssv.
  ///
  /// In en, this message translates to:
  /// **'WSSV (white spot)'**
  String get gateRiskWssv;

  /// No description provided for @gateRiskGeneral.
  ///
  /// In en, this message translates to:
  /// **'General'**
  String get gateRiskGeneral;

  /// No description provided for @gateCode.
  ///
  /// In en, this message translates to:
  /// **'Gate code'**
  String get gateCode;

  /// No description provided for @gateName.
  ///
  /// In en, this message translates to:
  /// **'Gate name'**
  String get gateName;

  /// No description provided for @gateNotes.
  ///
  /// In en, this message translates to:
  /// **'Notes'**
  String get gateNotes;

  /// No description provided for @gateCheckIn.
  ///
  /// In en, this message translates to:
  /// **'Check in'**
  String get gateCheckIn;

  /// No description provided for @gateScanUnreadable.
  ///
  /// In en, this message translates to:
  /// **'This code is not a gate pass. Type the plate instead.'**
  String get gateScanUnreadable;

  /// No description provided for @gateWrongFarmTitle.
  ///
  /// In en, this message translates to:
  /// **'Pass for another farm'**
  String get gateWrongFarmTitle;

  /// No description provided for @gateWrongFarmBody.
  ///
  /// In en, this message translates to:
  /// **'Nothing was filled in. Switch to the farm named on the pass, or type the visitor by hand after checking them.'**
  String get gateWrongFarmBody;

  /// No description provided for @gateAssetTitle.
  ///
  /// In en, this message translates to:
  /// **'This is a farm asset label'**
  String get gateAssetTitle;

  /// No description provided for @gateAssetBody.
  ///
  /// In en, this message translates to:
  /// **'You can keep it with this arrival as a reference.'**
  String get gateAssetBody;

  /// No description provided for @gateAttachReference.
  ///
  /// In en, this message translates to:
  /// **'Attach as reference'**
  String get gateAttachReference;

  /// No description provided for @gateReferenceAttached.
  ///
  /// In en, this message translates to:
  /// **'A scanned code is attached to this record.'**
  String get gateReferenceAttached;

  /// No description provided for @gateUnavailable.
  ///
  /// In en, this message translates to:
  /// **'The gate log is not switched on for this farm.'**
  String get gateUnavailable;

  /// No description provided for @syncItemGateCheckIn.
  ///
  /// In en, this message translates to:
  /// **'Gate check-in'**
  String get syncItemGateCheckIn;

  /// No description provided for @voiceNoteHeading.
  ///
  /// In en, this message translates to:
  /// **'Offline voice note'**
  String get voiceNoteHeading;

  /// No description provided for @voiceNoteRecord.
  ///
  /// In en, this message translates to:
  /// **'Record note'**
  String get voiceNoteRecord;

  /// No description provided for @voiceNoteReplace.
  ///
  /// In en, this message translates to:
  /// **'Replace note'**
  String get voiceNoteReplace;

  /// No description provided for @voiceNoteDelete.
  ///
  /// In en, this message translates to:
  /// **'Delete voice note'**
  String get voiceNoteDelete;

  /// No description provided for @voiceNoteUnavailable.
  ///
  /// In en, this message translates to:
  /// **'Native microphone plugin not enabled in this build.'**
  String get voiceNoteUnavailable;

  /// No description provided for @earTagLookup.
  ///
  /// In en, this message translates to:
  /// **'Ear tag / RFID lookup'**
  String get earTagLookup;

  /// No description provided for @earTagHint.
  ///
  /// In en, this message translates to:
  /// **'Enter ear tag or RFID UID'**
  String get earTagHint;

  /// No description provided for @earTagEmpty.
  ///
  /// In en, this message translates to:
  /// **'No matching animal or group found.'**
  String get earTagEmpty;

  /// No description provided for @crewSwitchTitle.
  ///
  /// In en, this message translates to:
  /// **'Switch crew member'**
  String get crewSwitchTitle;

  /// No description provided for @photoErrAccessDenied.
  ///
  /// In en, this message translates to:
  /// **'No longer allowed to upload to this record.'**
  String get photoErrAccessDenied;

  /// No description provided for @photoErrFileMissing.
  ///
  /// In en, this message translates to:
  /// **'Photo file is no longer on this phone.'**
  String get photoErrFileMissing;

  /// No description provided for @gloveModeActive.
  ///
  /// In en, this message translates to:
  /// **'Glove mode is on'**
  String get gloveModeActive;

  /// No description provided for @gloveModeTurnOff.
  ///
  /// In en, this message translates to:
  /// **'Turn off'**
  String get gloveModeTurnOff;

  /// No description provided for @repeatCopied.
  ///
  /// In en, this message translates to:
  /// **'Copied from last entry: {fields}'**
  String repeatCopied(String fields);

  /// No description provided for @devicePinTitle.
  ///
  /// In en, this message translates to:
  /// **'Install GPS pin'**
  String get devicePinTitle;

  /// No description provided for @devicePinMissing.
  ///
  /// In en, this message translates to:
  /// **'No install pin recorded (—)'**
  String get devicePinMissing;

  /// No description provided for @deviceOpenInMaps.
  ///
  /// In en, this message translates to:
  /// **'Open in Maps'**
  String get deviceOpenInMaps;

  /// No description provided for @deviceBearingAway.
  ///
  /// In en, this message translates to:
  /// **'{distance} {direction}'**
  String deviceBearingAway(Object direction, Object distance);

  /// No description provided for @pushAlertToxicAmmonia.
  ///
  /// In en, this message translates to:
  /// **'Toxic ammonia risk'**
  String get pushAlertToxicAmmonia;

  /// No description provided for @pushAlertAeratorRequired.
  ///
  /// In en, this message translates to:
  /// **'Aerator check needed'**
  String get pushAlertAeratorRequired;

  /// No description provided for @pushAlertNegativeMargin.
  ///
  /// In en, this message translates to:
  /// **'Negative margin warning'**
  String get pushAlertNegativeMargin;

  /// No description provided for @pushAlertPhiHold.
  ///
  /// In en, this message translates to:
  /// **'Harvest hold active'**
  String get pushAlertPhiHold;

  /// No description provided for @pushAlertDeviceStale.
  ///
  /// In en, this message translates to:
  /// **'Sensor data stale'**
  String get pushAlertDeviceStale;

  /// No description provided for @pushAlertCritical.
  ///
  /// In en, this message translates to:
  /// **'Critical alert'**
  String get pushAlertCritical;

  /// No description provided for @loginBusy.
  ///
  /// In en, this message translates to:
  /// **'Signing in…'**
  String get loginBusy;

  /// No description provided for @loginSendingCode.
  ///
  /// In en, this message translates to:
  /// **'Sending code…'**
  String get loginSendingCode;

  /// No description provided for @scanTorchOn.
  ///
  /// In en, this message translates to:
  /// **'Turn flashlight on'**
  String get scanTorchOn;

  /// No description provided for @scanTorchOff.
  ///
  /// In en, this message translates to:
  /// **'Turn flashlight off'**
  String get scanTorchOff;

  /// No description provided for @pinNudgeTitle.
  ///
  /// In en, this message translates to:
  /// **'Open faster with a Shift PIN'**
  String get pinNudgeTitle;

  /// No description provided for @pinNudgeBody.
  ///
  /// In en, this message translates to:
  /// **'Set a 6-digit Shift PIN to skip the email and password sign-in each time you open the app, even offline. You can then add fingerprint or face unlock in Profile.'**
  String get pinNudgeBody;

  /// No description provided for @pinNudgeDismiss.
  ///
  /// In en, this message translates to:
  /// **'Not now'**
  String get pinNudgeDismiss;

  /// No description provided for @permCameraTitle.
  ///
  /// In en, this message translates to:
  /// **'Camera'**
  String get permCameraTitle;

  /// No description provided for @permCameraBody.
  ///
  /// In en, this message translates to:
  /// **'Scan QR labels and take proof photos for field reports, work orders, and sick-animal care.'**
  String get permCameraBody;

  /// No description provided for @permPhotosTitle.
  ///
  /// In en, this message translates to:
  /// **'Photos'**
  String get permPhotosTitle;

  /// No description provided for @permPhotosBody.
  ///
  /// In en, this message translates to:
  /// **'Attach photos already on this phone to reports and checklists, even offline. Your phone\'s photo picker shares only what you choose.'**
  String get permPhotosBody;

  /// No description provided for @permLocationTitle.
  ///
  /// In en, this message translates to:
  /// **'Location (GPS)'**
  String get permLocationTitle;

  /// No description provided for @permLocationBody.
  ///
  /// In en, this message translates to:
  /// **'Tag field readings, patrol checkpoints, and zone positions on the farm map, only while you use the app.'**
  String get permLocationBody;

  /// No description provided for @permNotificationsTitle.
  ///
  /// In en, this message translates to:
  /// **'Notifications'**
  String get permNotificationsTitle;

  /// No description provided for @permNotificationsBody.
  ///
  /// In en, this message translates to:
  /// **'Get critical alerts, care reminders, and irrigation or withdrawal-period updates.'**
  String get permNotificationsBody;

  /// No description provided for @permAllow.
  ///
  /// In en, this message translates to:
  /// **'Allow'**
  String get permAllow;

  /// No description provided for @permAllowed.
  ///
  /// In en, this message translates to:
  /// **'Allowed'**
  String get permAllowed;

  /// No description provided for @permNext.
  ///
  /// In en, this message translates to:
  /// **'Next'**
  String get permNext;

  /// No description provided for @permGetStarted.
  ///
  /// In en, this message translates to:
  /// **'Get Started'**
  String get permGetStarted;

  /// No description provided for @permSkipAll.
  ///
  /// In en, this message translates to:
  /// **'Skip'**
  String get permSkipAll;

  /// No description provided for @permStep.
  ///
  /// In en, this message translates to:
  /// **'Step {current} of {total}'**
  String permStep(int current, int total);

  /// No description provided for @permSkip.
  ///
  /// In en, this message translates to:
  /// **'Maybe later'**
  String get permSkip;

  /// No description provided for @permOpenSettings.
  ///
  /// In en, this message translates to:
  /// **'Open Settings'**
  String get permOpenSettings;

  /// No description provided for @commTitle.
  ///
  /// In en, this message translates to:
  /// **'Device Commissioning'**
  String get commTitle;

  /// No description provided for @commSimulatedBadge.
  ///
  /// In en, this message translates to:
  /// **'Simulated'**
  String get commSimulatedBadge;

  /// No description provided for @commPacketVerified.
  ///
  /// In en, this message translates to:
  /// **'First packet verified'**
  String get commPacketVerified;

  /// No description provided for @commPacketSimulatedOnly.
  ///
  /// In en, this message translates to:
  /// **'Simulated packet only'**
  String get commPacketSimulatedOnly;

  /// No description provided for @commPacketWaiting.
  ///
  /// In en, this message translates to:
  /// **'Waiting for first packet'**
  String get commPacketWaiting;

  /// No description provided for @commSimulatedWarning.
  ///
  /// In en, this message translates to:
  /// **'Simulated telemetry is shown for preview only and never counts as hardware-verified commissioning.'**
  String get commSimulatedWarning;

  /// No description provided for @commTargetLabel.
  ///
  /// In en, this message translates to:
  /// **'Attached to'**
  String get commTargetLabel;

  /// No description provided for @commFirstPacketLabel.
  ///
  /// In en, this message translates to:
  /// **'Last packet'**
  String get commFirstPacketLabel;

  /// No description provided for @commBatteryLabel.
  ///
  /// In en, this message translates to:
  /// **'Battery'**
  String get commBatteryLabel;

  /// No description provided for @commRunwayLabel.
  ///
  /// In en, this message translates to:
  /// **'Battery runway'**
  String get commRunwayLabel;

  /// No description provided for @commLandmarkLabel.
  ///
  /// In en, this message translates to:
  /// **'Landmark'**
  String get commLandmarkLabel;

  /// No description provided for @commAdvisoryNote.
  ///
  /// In en, this message translates to:
  /// **'Commissioning confirms installation and field logs only — no hardware actuation commands are sent.'**
  String get commAdvisoryNote;

  /// No description provided for @commPinCurrentGps.
  ///
  /// In en, this message translates to:
  /// **'Pin current GPS'**
  String get commPinCurrentGps;

  /// No description provided for @commActionLogReading.
  ///
  /// In en, this message translates to:
  /// **'Log Reading'**
  String get commActionLogReading;

  /// No description provided for @commActionBatterySwap.
  ///
  /// In en, this message translates to:
  /// **'Log Battery Swap'**
  String get commActionBatterySwap;

  /// No description provided for @commActionCleaning.
  ///
  /// In en, this message translates to:
  /// **'Log Cleaning'**
  String get commActionCleaning;
}

class _AppLocalizationsDelegate
    extends LocalizationsDelegate<AppLocalizations> {
  const _AppLocalizationsDelegate();

  @override
  Future<AppLocalizations> load(Locale locale) {
    return SynchronousFuture<AppLocalizations>(lookupAppLocalizations(locale));
  }

  @override
  bool isSupported(Locale locale) =>
      <String>['en', 'id'].contains(locale.languageCode);

  @override
  bool shouldReload(_AppLocalizationsDelegate old) => false;
}

AppLocalizations lookupAppLocalizations(Locale locale) {
  // Lookup logic when only language code is specified.
  switch (locale.languageCode) {
    case 'en':
      return AppLocalizationsEn();
    case 'id':
      return AppLocalizationsId();
  }

  throw FlutterError(
    'AppLocalizations.delegate failed to load unsupported locale "$locale". This is likely '
    'an issue with the localizations generation tool. Please file an issue '
    'on GitHub with a reproducible sample app and the gen-l10n configuration '
    'that was used.',
  );
}
