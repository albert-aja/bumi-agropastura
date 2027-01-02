// ignore_for_file: deprecated_member_use

// ignore: unused_import
import 'package:intl/intl.dart' as intl;

import 'app_localizations.dart';

// ignore_for_file: type=lint

/// The translations for English (`en`).
class AppLocalizationsEn extends AppLocalizations {
  AppLocalizationsEn([String locale = 'en']) : super(locale);

  @override
  String get appTitle => 'Bumi Agropastura';

  @override
  String get appSubtitle => 'Field Operations';

  @override
  String get loginTitle => 'Sign In';

  @override
  String get loginEmailLabel => 'Email';

  @override
  String get loginPasswordLabel => 'Password';

  @override
  String get loginButton => 'Sign In';

  @override
  String get loginInvalid =>
      'Invalid email or password. Check credentials and try again.';

  @override
  String get loginMissingConfig =>
      'Supabase URL/Key not configured for this build.';

  @override
  String get loginOfflineHint =>
      'Offline? Unlock your cached shift session with PIN.';

  @override
  String get pinUnlockTitle => 'Unlock Field Shift';

  @override
  String get pinUnlockSubtitle =>
      'Enter your shift PIN to access cached assignments offline.';

  @override
  String get pinSetupTitle => 'Set Offline Shift PIN';

  @override
  String get pinSetupSubtitle =>
      'Create a 6 digit PIN to unlock your session offline during field shifts.';

  @override
  String get pinLabel => 'Shift PIN';

  @override
  String get pinConfirmLabel => 'Confirm PIN';

  @override
  String get pinUnlockButton => 'Unlock';

  @override
  String get pinSaveButton => 'Save PIN';

  @override
  String get pinWrong => 'Incorrect PIN. Try again.';

  @override
  String get pinMismatch => 'PINs do not match.';

  @override
  String get pinInvalidLength => 'PIN must be 4 to 6 digits.';

  @override
  String get pinNewLength => 'PIN must be 6 digits.';

  @override
  String get pinGraceExpired =>
      'Offline shift window expired. Connect online and sign in again.';

  @override
  String get navMyWork => 'My Work';

  @override
  String get navTasks => 'Tasks';

  @override
  String get navFieldOps => 'Field Ops';

  @override
  String get navAlerts => 'Alerts';

  @override
  String get syncOnline => 'Online';

  @override
  String get syncOffline => 'Offline';

  @override
  String syncQueued(int count) {
    return '$count queued';
  }

  @override
  String syncConflict(int count) {
    return '$count conflict';
  }

  @override
  String get syncAuthRequired => 'Sign in to sync';

  @override
  String get syncNowButton => 'Sync Now';

  @override
  String get syncRunning => 'Syncing...';

  @override
  String syncLastSynced(String time) {
    return 'Last synced: $time';
  }

  @override
  String get farmSwitcherTitle => 'Active Farm';

  @override
  String get farmNoAccess => 'No farms assigned to your account.';

  @override
  String get switchPersonTitle => 'Switch person';

  @override
  String get switchPersonAdd => 'Add a person';

  @override
  String get switchPersonHint =>
      'Choose who is taking over, then enter their own Shift PIN. Nobody else can see your unsent records.';

  @override
  String get switchPersonEmpty =>
      'Nobody else is set up on this phone. Add a person: they sign in once with a connection and set a Shift PIN.';

  @override
  String get switchPersonFailed =>
      'Could not switch. Check the PIN; that person may need to sign in online again.';

  @override
  String get roleOwner => 'Owner';

  @override
  String get roleManager => 'Manager';

  @override
  String get roleSupervisor => 'Supervisor';

  @override
  String get roleFieldOperator => 'Field Operator';

  @override
  String get roleVet => 'Veterinarian';

  @override
  String get roleAgronomist => 'Agronomist';

  @override
  String get languageToggleLabel => 'EN / ID';

  @override
  String get logoutMenu => 'Sign Out';

  @override
  String get logoutSafeTitle => 'Sign out?';

  @override
  String get logoutSafeBody =>
      'Local cached records and session tokens will be cleared from this device.';

  @override
  String get logoutUnsyncedTitle => 'Unsynced Records Remaining';

  @override
  String logoutUnsyncedBody(int count) {
    return 'You have $count unsynced record(s) queued on this device. Signing out now will permanently discard them.';
  }

  @override
  String get logoutCancel => 'Cancel';

  @override
  String get logoutConfirm => 'Sign Out';

  @override
  String get logoutForceDiscard => 'Discard & Sign Out';

  @override
  String get homeGreeting => 'Today\'s Overview';

  @override
  String get homePendingQueue => 'Queued';

  @override
  String get homeConflicts => 'Conflicts';

  @override
  String get homeOpenAlerts => 'Open Alerts';

  @override
  String get homeZonesCount => 'Zones';

  @override
  String get homeRecentAlerts => 'Active Alerts';

  @override
  String get homeNoAlerts => 'No active alerts for this farm.';

  @override
  String get homeAuthPauseBanner =>
      'Sync paused: refresh your sign-in before sending queued field records.';

  @override
  String get tasksTitle => 'Assigned Tasks';

  @override
  String get fieldOpsTitle => 'Field Operations';

  @override
  String get fieldOpsSubtitle =>
      'Actions filtered by active farm modules and your role scope.';

  @override
  String get fieldOpsCropSection => 'Crop, Garden & Hydroponics';

  @override
  String get fieldOpsLivestockSection => 'Livestock Operations';

  @override
  String get fieldOpsResourceSection => 'Resources & Inspections';

  @override
  String get actionDailyReading => 'Daily Field Reading';

  @override
  String get actionActualIrrigation => 'Log Actual Irrigation';

  @override
  String get actionScouting => 'Crop Scouting & Growth';

  @override
  String get actionHarvest => 'Harvest Report';

  @override
  String get actionFeedLog => 'Feed Log';

  @override
  String get actionManure => 'Collect Manure';

  @override
  String get actionDigesterFeed => 'Feed Digester';

  @override
  String get actionGasLog => 'Gas & Power Log';

  @override
  String get actionWeight => 'Animal Weighing';

  @override
  String get actionHealth => 'Health & Treatment';

  @override
  String get actionLivestockOutput => 'Milk / Egg / Live Output';

  @override
  String get actionStockLookup => 'Stock Lookup';

  @override
  String get actionConsumption => 'Log Consumption';

  @override
  String get actionInspection => 'Field Inspection';

  @override
  String get actionIssueReport => 'Report Issue';

  @override
  String get actionComingSoon => 'Available in next mobile phase.';

  @override
  String get alertsTitle => 'Alerts & Anomalies';

  @override
  String get alertsEmpty => 'No open or acknowledged alerts.';

  @override
  String get alertsViewOnlyNote =>
      'Field operators can view alerts and report issues. Only supervisors or managers can acknowledge or resolve alerts.';

  @override
  String get alertsAcknowledge => 'Acknowledge';

  @override
  String get alertsResolve => 'Resolve';

  @override
  String get alertsResolveDialogTitle => 'Resolve Alert';

  @override
  String get alertsResolveReasonLabel => 'Resolution Reason (required)';

  @override
  String get alertsResolveReasonRequired =>
      'Please enter a non-empty reason to resolve this alert.';

  @override
  String get alertsAckDialogTitle => 'Acknowledge Alert';

  @override
  String get alertsAckNoteLabel => 'Note (optional)';

  @override
  String get alertsActionSubmit => 'Confirm';

  @override
  String get alertsStatusOpen => 'OPEN';

  @override
  String get alertsStatusAcknowledged => 'ACKNOWLEDGED';

  @override
  String get alertsStatusResolved => 'RESOLVED';

  @override
  String get alertsSeverityCritical => 'CRITICAL';

  @override
  String get alertsSeverityWarning => 'WARNING';

  @override
  String get alertsSeverityInfo => 'INFO';

  @override
  String get triStateMissing => 'Not recorded (missing)';

  @override
  String get triStateMeasured => 'Measured';

  @override
  String get triStateEstimated => 'Estimated';

  @override
  String get triStateMarkMissing => 'Mark missing';

  @override
  String get triStateEnterValue => 'Record value';

  @override
  String get triStateValueHint => 'Enter number (0 is valid)';

  @override
  String get triStateMissingHelper =>
      'Blank means missing data. Never recorded as 0.';

  @override
  String get commonCancel => 'Cancel';

  @override
  String get commonClose => 'Close';

  @override
  String get commonRetry => 'Retry';

  @override
  String get commonOfflineMode => 'Working offline from cached data';

  @override
  String get myWorkTitle => 'My work today';

  @override
  String get myWorkEmpty => 'No open work orders for you.';

  @override
  String get tasksEmpty => 'No work orders yet. Pull down to refresh.';

  @override
  String get workStatusAssigned => 'Not started';

  @override
  String get workStatusInProgress => 'In progress';

  @override
  String get workStatusCompleted => 'Completed';

  @override
  String get workStatusCancelled => 'Cancelled';

  @override
  String get workOverdue => 'Overdue';

  @override
  String get workPriorityHigh => 'High priority';

  @override
  String workDue(String date) {
    return 'Due $date';
  }

  @override
  String get workDetailTitle => 'Work order';

  @override
  String get workNotFound => 'Work order not found.';

  @override
  String get workStart => 'Start work';

  @override
  String get workComplete => 'Complete work';

  @override
  String get workNoteLabel => 'Completion note (optional)';

  @override
  String get workChecklist => 'Checklist';

  @override
  String get workOptional => 'Optional';

  @override
  String get workRequiredOpen => 'Finish all required items first.';

  @override
  String get workNotYours => 'Assigned to someone else.';

  @override
  String workStartedAt(String time) {
    return 'Started $time';
  }

  @override
  String workCompletedAt(String time) {
    return 'Completed $time';
  }

  @override
  String get photoAdd => 'Take photo';

  @override
  String photoQueued(int count) {
    return '$count photo(s) waiting to upload';
  }

  @override
  String get photoFailed => 'Could not take the photo.';

  @override
  String get reportTitle => 'New report';

  @override
  String get reportChoose => 'Choose a form';

  @override
  String get reportNoTemplates =>
      'No forms available. Connect once to download them.';

  @override
  String get reportLocationAdd => 'Add my location';

  @override
  String reportLocation(int accuracy) {
    return 'Location added (±$accuracy m)';
  }

  @override
  String get reportLocationFailed =>
      'Location unavailable. Check GPS and permission.';

  @override
  String get reportSubmit => 'Save report';

  @override
  String get reportSaved => 'Report saved. It will sync.';

  @override
  String get reportRequired => 'This answer is required.';

  @override
  String get reportUnanswered => 'Not answered';

  @override
  String get reportYes => 'Yes';

  @override
  String get reportNo => 'No';

  @override
  String get syncTitle => 'Sync';

  @override
  String get syncNow => 'Sync now';

  @override
  String get syncNoProblems => 'No sync problems.';

  @override
  String get syncDiscard => 'Discard';

  @override
  String get syncItemStart => 'Start work';

  @override
  String get syncItemChecklist => 'Checklist item';

  @override
  String get syncItemComplete => 'Complete work';

  @override
  String get syncItemReport => 'Field report';

  @override
  String get syncItemPhoto => 'Photo';

  @override
  String get actionIrrigationPlan => 'Plan Irrigation';

  @override
  String get actionBirthDeath => 'Birth / Death';

  @override
  String get actionMovement => 'Move Group';

  @override
  String get handoverTitle => 'Handover receipt';

  @override
  String get handoverPickNote => 'Delivery note';

  @override
  String get handoverEmpty => 'No delivery note is waiting for a receipt.';

  @override
  String get handoverNoAccess =>
      'You do not have access to dispatch documents.';

  @override
  String get handoverSent => 'Sent';

  @override
  String get handoverReceiver => 'Receiver name';

  @override
  String get handoverWeight => 'Received weight (kg)';

  @override
  String get handoverSignature => 'Receiver signature';

  @override
  String get handoverClear => 'Clear signature';

  @override
  String get handoverPhoto => 'Delivery photo';

  @override
  String get handoverNoPhotoReason => 'Why there is no photo';

  @override
  String get opsSave => 'Save';

  @override
  String get opsSaved => 'Saved. It will sync.';

  @override
  String opsSavedWithLot(String code) {
    return 'Saved (lot $code). It will sync.';
  }

  @override
  String get opsInvalid => 'Fill this in with a valid value.';

  @override
  String get opsNoChoices => 'nothing cached yet. Connect once.';

  @override
  String get opsHeld =>
      'On quarantine or withdrawal hold. Milk, eggs, animals and moves out may be refused.';

  @override
  String get opsReadingReplaces =>
      'Fill in every reading you have. Blank minimum temperature, mean humidity and forecast ET0 keep any stored values.';

  @override
  String get opsFieldZoneId => 'Zone';

  @override
  String get opsFieldLineId => 'Irrigation line';

  @override
  String get opsFieldGroupId => 'Herd or flock';

  @override
  String get opsFieldAnimalId => 'Tagged animal';

  @override
  String get opsNoTag => 'Not a tagged animal';

  @override
  String get opsFieldToPenId => 'Destination pen';

  @override
  String get opsFieldPenId => 'Pen';

  @override
  String get opsFieldDigesterId => 'Digester';

  @override
  String get opsFieldManureLotId => 'Manure lot';

  @override
  String get opsFieldForm => 'Form';

  @override
  String get opsFieldBasis => 'Amount basis';

  @override
  String get opsFieldGasM3 => 'Gas (m³)';

  @override
  String get opsFieldElectricityKwh => 'Electricity (kWh)';

  @override
  String get opsFieldGasUse => 'Gas use';

  @override
  String get opsManureNoLots =>
      'No synced manure lots available. A lot collected offline cannot be fed until it has synced.';

  @override
  String get opsManureAsOfSync => 'Stock shown as of last sync.';

  @override
  String get opsDigesterRetired => 'retired';

  @override
  String get opsFieldDate => 'Date';

  @override
  String get opsFieldRainfallMm => 'Rainfall (mm)';

  @override
  String get opsFieldTempMaxC => 'Max temperature (°C)';

  @override
  String get opsFieldTempMinC => 'Min temperature (°C)';

  @override
  String get opsFieldRhMeanPct => 'Mean relative humidity (%)';

  @override
  String get opsFieldEt0ForecastMm => 'Next-day forecast ET0 (mm)';

  @override
  String get opsFieldEt0Mm => 'ET0 (mm)';

  @override
  String get opsFieldSoilMoistureMm => 'Soil moisture (mm)';

  @override
  String get opsFieldDurationMin => 'Duration (minutes)';

  @override
  String get opsFieldStartTime => 'Start time (farm local)';

  @override
  String get irrigationUpcoming => 'Upcoming irrigation plans';

  @override
  String get irrigationEmpty => 'No upcoming plans.';

  @override
  String get irrigationCancelPlan => 'Cancel plan';

  @override
  String get irrigationCancelReason => 'Cancellation reason';

  @override
  String get irrigationCancelFailed =>
      'Could not cancel this plan. Refresh the list before trying again.';

  @override
  String get irrigationLoadFailed => 'Could not load irrigation plans.';

  @override
  String get irrigationNeedsOnline =>
      'Connect to view or cancel irrigation plans.';

  @override
  String get irrigationNoAccess =>
      'You don\'t have access to these irrigation plans.';

  @override
  String get irrigationNoLine => 'No line selected';

  @override
  String get irrigationNoTime => 'Not scheduled';

  @override
  String get irrigationClearTime => 'Clear start time and duration';

  @override
  String get irrigationClearActualTime => 'Clear actual start time';

  @override
  String get opsFieldVolumeL => 'Volume (L)';

  @override
  String get opsFieldPlannedDepthMm => 'Planned depth (mm)';

  @override
  String get opsFieldProblem => 'Pest or disease seen';

  @override
  String get opsFieldSeverity => 'Severity';

  @override
  String get opsFieldEcMsCm => 'EC (mS/cm)';

  @override
  String get opsFieldPh => 'pH';

  @override
  String get opsFieldDoMgL => 'Dissolved oxygen (mg/L)';

  @override
  String get opsFieldWaterTempC => 'Water temperature (°C)';

  @override
  String get opsFieldQuantity => 'Quantity';

  @override
  String get opsFieldWeightKg => 'Average weight (kg)';

  @override
  String get opsFieldUom => 'Unit';

  @override
  String get opsFieldGrade => 'Grade';

  @override
  String get opsFieldNote => 'Note';

  @override
  String get opsFieldItem => 'Feed, medicine or vaccine';

  @override
  String get opsFieldType => 'Type';

  @override
  String get opsFieldWithdrawalDays => 'Withdrawal days (0 if none)';

  @override
  String get opsFieldProduct => 'Product';

  @override
  String get opsFieldHead => 'Number of animals';

  @override
  String get opsOptLow => 'Low';

  @override
  String get opsOptMedium => 'Medium';

  @override
  String get opsOptHigh => 'High';

  @override
  String get opsOptHealth => 'Health check';

  @override
  String get opsOptTreatment => 'Treatment';

  @override
  String get opsOptVaccination => 'Vaccination';

  @override
  String get opsOptBirth => 'Birth';

  @override
  String get opsOptMortality => 'Death';

  @override
  String get opsOptMilk => 'Milk';

  @override
  String get opsOptEgg => 'Eggs';

  @override
  String get opsOptLiveAnimal => 'Live animals';

  @override
  String get opsOptBunch => 'Bunches';

  @override
  String get opsOptCrate => 'Crates';

  @override
  String get opsOptPiece => 'Pieces';

  @override
  String get opsOptSolid => 'Solid (kg)';

  @override
  String get opsOptLiquid => 'Liquid (L)';

  @override
  String get opsOptMeasured => 'Measured';

  @override
  String get opsOptEstimated => 'Estimated';

  @override
  String get opsOptGasCooking => 'Cooking';

  @override
  String get opsOptGasGenerator => 'Generator';

  @override
  String get opsOptGasHeating => 'Heating';

  @override
  String get opsOptGasFlared => 'Flared';

  @override
  String get opsOptGasOther => 'Other';

  @override
  String get actionEquipment => 'Equipment & Facilities';

  @override
  String get actionEngineHours => 'Engine Hours';

  @override
  String get actionFuel => 'Fuel';

  @override
  String get actionMaintenance => 'Maintenance';

  @override
  String get actionEquipmentFault => 'Breakdown / Repair';

  @override
  String get equipmentSearch => 'Search code, name or place';

  @override
  String get equipmentEmpty => 'No equipment found. Connect once to download.';

  @override
  String get equipmentOperational => 'Operational';

  @override
  String get equipmentUnderRepair => 'Under repair';

  @override
  String get equipmentRetired => 'Retired';

  @override
  String equipmentHours(String hours) {
    return '$hours h';
  }

  @override
  String get equipmentServiceSettings => 'Service interval';

  @override
  String get equipmentServiceInterval => 'Service cadence';

  @override
  String get equipmentServiceHoursOption => 'Engine hours';

  @override
  String get equipmentServiceDaysOption => 'Days';

  @override
  String get equipmentServiceNoInterval => 'No reminder';

  @override
  String get equipmentServiceSave => 'Save interval';

  @override
  String get equipmentServiceSaved =>
      'Service interval saved; sync will send it when online.';

  @override
  String get equipmentServiceInvalidInterval =>
      'Enter a number greater than zero.';

  @override
  String equipmentServiceConfiguredHours(String hours) {
    return 'Service every $hours engine hours';
  }

  @override
  String equipmentServiceConfiguredDays(String days) {
    return 'Service every $days days';
  }

  @override
  String get equipmentServiceDueTitle => 'Service due';

  @override
  String equipmentServiceDueHours(String current, String due) {
    return 'Meter: $current h · due at $due h';
  }

  @override
  String equipmentServiceDueDate(String date) {
    return 'Due since $date';
  }

  @override
  String get opsFieldEquipmentId => 'Equipment or facility';

  @override
  String get opsFieldEngineHours => 'Hour meter reading';

  @override
  String get opsFieldFuelLitres => 'Fuel added (L)';

  @override
  String get opsFieldDescription => 'What was done or seen';

  @override
  String get opsFieldBackInService => 'Back in service';

  @override
  String get opsOptBreakdown => 'Breakdown';

  @override
  String get opsOptRepair => 'Repair';

  @override
  String get actionFarmMap => 'Farm Map';

  @override
  String get actionScan => 'Scan QR Label';

  @override
  String get mapEmpty => 'No farm map yet. Connect once to download it.';

  @override
  String get mapMyLocation => 'My location';

  @override
  String mapArea(String hectares) {
    return '$hectares ha';
  }

  @override
  String get scanNotBumi => 'Not a Bumi label.';

  @override
  String get scanUnknown => 'Not found on this farm. Sync and try again.';

  @override
  String get scanNoCamera => 'Camera unavailable. Allow camera access.';

  @override
  String get scanManureLot => 'Manure lot';

  @override
  String get scanLotHeld => 'On hold';

  @override
  String get scanCopyId => 'Copy ID';

  @override
  String get compareSent => 'You sent';

  @override
  String get compareServer => 'On the server now';

  @override
  String get compareNothing => 'No current details available.';

  @override
  String get compareHold => 'Hold';

  @override
  String get compareQuarantine => 'Quarantine';

  @override
  String compareWithdrawal(String date) {
    return 'Withdrawal until $date';
  }

  @override
  String get stockSearch => 'Search code or name';

  @override
  String get stockEmpty => 'No stock downloaded yet.';

  @override
  String stockBalance(String available, String onHand, String uom) {
    return 'Available: $available $uom · On hand: $onHand $uom';
  }

  @override
  String stockExpired(String qty, String uom) {
    return 'Expired: $qty $uom';
  }

  @override
  String stockQueued(String qty, String uom) {
    return 'Waiting to send: $qty $uom';
  }

  @override
  String get stockItem => 'Item';

  @override
  String get stockUsedFor => 'Used for';

  @override
  String get stockTarget => 'Which one';

  @override
  String get stockWorkOrder => 'Work order';

  @override
  String get stockOverAvailable =>
      'More than the last known available stock. The server may refuse it.';

  @override
  String get stockNoAccess => 'You do not have access to record stock usage.';

  @override
  String get stockUnconfirmed =>
      'No answer from the server. Check the stock balance before entering this again, then discard it.';

  @override
  String get menuTooltip => 'Menu';

  @override
  String get seeAll => 'See all';

  @override
  String get loginHeadline =>
      'Plan the estate.\nRecord the field.\nTrace every batch.';

  @override
  String get navMap => 'Map';

  @override
  String get navProfile => 'Profile';

  @override
  String get syncSyncedJustNow => 'Synced just now';

  @override
  String syncSyncedMinutes(int minutes) {
    return 'Synced ${minutes}m ago';
  }

  @override
  String syncSyncedHours(int hours) {
    return 'Synced ${hours}h ago';
  }

  @override
  String syncOfflineQueued(int count) {
    return 'Offline · $count queued';
  }

  @override
  String get syncFailedTapRetry => 'Sync failed · Tap to retry';

  @override
  String get syncNeverSynced => 'Not synced yet';

  @override
  String get syncQueuePendingSection => 'Pending Outbound Records';

  @override
  String get syncQueueConflictsSection => 'Conflicts & Needs Review';

  @override
  String get syncQueuePhotosSection => 'Photo Uploads';

  @override
  String get syncQueueEmpty => 'All records and photos are synced.';

  @override
  String get syncStatusLabel => 'Sync Status';

  @override
  String get syncRetryHint => 'Retries automatically when back online.';

  @override
  String get enumTelemetryStale => 'Stale Telemetry';

  @override
  String get enumDataIncomplete => 'Incomplete Data';

  @override
  String get enumWaterStress => 'Water Stress';

  @override
  String get enumHeatStress => 'Heat Stress';

  @override
  String get enumOpeningStale => 'Stale Opening Storage';

  @override
  String get enumBelowWiltingPoint => 'Below Wilting Point';

  @override
  String get enumWaterloggingRisk => 'Waterlogging Risk';

  @override
  String get enumSensorDrift => 'Sensor Drift';

  @override
  String get enumSensorBiasSuspect => 'Sensor Bias Suspect';

  @override
  String get enumIrrigationAfterCutoff => 'Irrigation After Cutoff';

  @override
  String get enumIrrigationDeviatesFromPlan => 'Irrigation Deviates from Plan';

  @override
  String get enumRecalcWindowExceeded => 'Recalculation Window Exceeded';

  @override
  String get enumFertilizerExpiry => 'Fertilizer Near Expiry';

  @override
  String get enumFertilizerLeachLoss => 'Fertilizer Leaching Loss';

  @override
  String get enumNutrientDeficit => 'Soil Nutrient Deficit';

  @override
  String get enumNutrientPlanShort => 'Fertilizer Plan Short';

  @override
  String get enumUnallocatedFertilizerCredit => 'Unallocated Fertilizer Credit';

  @override
  String get enumWaterLow => 'Low Water';

  @override
  String get enumFlowMeter => 'Flow Meter';

  @override
  String get enumRainGauge => 'Rain Gauge';

  @override
  String get enumSoilProbe => 'Soil Probe';

  @override
  String get enumWeatherStation => 'Weather Station';

  @override
  String get enumOilPalm => 'Oil Palm';

  @override
  String get enumCorn => 'Corn';

  @override
  String get enumNapierGrass => 'Napier Grass';

  @override
  String get enumClay => 'Clay';

  @override
  String get enumLoam => 'Loam';

  @override
  String get enumSandy => 'Sandy';

  @override
  String get enumManual => 'Manual';

  @override
  String get enumWeatherApi => 'Weather API';

  @override
  String get enumSimulated => 'Simulated';

  @override
  String get enumIotSensor => 'IoT Sensor';

  @override
  String get enumImported => 'Imported';

  @override
  String get enumCarriedForward => 'Carried Forward';

  @override
  String get enumOk => 'Healthy';

  @override
  String get enumStress => 'Attention';

  @override
  String get homeQuickCapture => 'Quick Capture';

  @override
  String get homeAllTools => 'All Tools';

  @override
  String get homeFieldConditions => 'Field Conditions';

  @override
  String get homeWeatherNotRecorded => 'No weather reading recorded today';

  @override
  String get homeAssignedZones => 'My Assigned Zones';

  @override
  String get homeMyHerds => 'Herds & Flocks';

  @override
  String get homeZoneHealthy => 'Healthy';

  @override
  String get homeZoneAttention => 'Attention';

  @override
  String get homeZoneCritical => 'Critical';

  @override
  String homeZoneOpenAlerts(int count) {
    return '$count open alert(s)';
  }

  @override
  String get homeZoneActionsTitle => 'Zone Actions';

  @override
  String get homeViewOnMap => 'View on Map';

  @override
  String get homeNoZones => 'No zones cached yet.';

  @override
  String get mapSearchHint => 'Search fields, code, crop';

  @override
  String get mapBasemapTitle => 'Basemap & Layers';

  @override
  String get mapBasemapSatellite => 'Satellite';

  @override
  String get mapBasemapStreet => 'Street';

  @override
  String get mapBasemapTopo => 'Topo';

  @override
  String get mapBasemapOffline => 'Offline';

  @override
  String get mapLayerZones => 'Zones';

  @override
  String get mapLayerBlocks => 'Blocks';

  @override
  String get mapLayerAssets => 'Assets & Sensors';

  @override
  String get mapFitBounds => 'Fit farm bounds';

  @override
  String get mapLayersTooltip => 'Layers & basemap';

  @override
  String mapZonesCount(int count) {
    return '$count feature(s)';
  }

  @override
  String get mapDetailArea => 'Area';

  @override
  String get mapDetailAlerts => 'Open Alerts';

  @override
  String get mapDetailType => 'Type';

  @override
  String get mapViewTasks => 'View Tasks';

  @override
  String get mapBackToList => 'Back to list';

  @override
  String get mapNoMatches => 'No matching zones or assets.';

  @override
  String get mapSubjectZone => 'Zone';

  @override
  String get mapSubjectBlock => 'Block';

  @override
  String get mapSubjectFarm => 'Farm';

  @override
  String get mapSubjectAsset => 'Asset';

  @override
  String get alertsFilterAll => 'All';

  @override
  String get alertsFilterCritical => 'Critical';

  @override
  String get alertsFilterWarning => 'Warning';

  @override
  String get alertsFilterOpen => 'Open';

  @override
  String get alertsFarmWide => 'Farm-wide';

  @override
  String alertsOccurrences(int count) {
    return '×$count';
  }

  @override
  String get alertsReportIssueAction => 'Report Issue';

  @override
  String get alertsOfflineActionHint =>
      'Connect online to acknowledge or resolve alerts.';

  @override
  String alertsLastSeen(String date) {
    return 'Last seen $date';
  }

  @override
  String get irrigationActualBanner =>
      'Actual Execution — logs water physically applied to this zone.';

  @override
  String get irrigationPlanBanner =>
      'Advisory Schedule — planned irrigation target, separate from actual execution.';

  @override
  String get numericStatusRecorded => 'Recorded';

  @override
  String get numericStatusMissing => 'Not recorded';

  @override
  String get numericObservedZeroHint => '0 is recorded as observed zero.';

  @override
  String get numericQualityLabel => 'Quality';

  @override
  String get numericSourceManual => 'Manual';

  @override
  String get stockAppendOnlyNotice =>
      'Consumption is queued as an append-only intent. The warehouse ledger updates on sync.';

  @override
  String get workQuickConsume => 'Log Consumption';

  @override
  String get workRequiredTag => 'Required';

  @override
  String get photoUploadingBadge => 'Queued upload';

  @override
  String get photoRejectedBadge => 'Upload failed';

  @override
  String get lossPhotoHint =>
      'A large loss needs a photo and a supervisor\'s sign-off. Add a photo if you can. You can save without one.';

  @override
  String get lossPhotoNotSaved => 'Saved, but the photo could not be saved.';

  @override
  String get photoRemove => 'Remove photo';

  @override
  String reportGpsCoords(String lat, String lon, int accuracy) {
    return '$lat, $lon (±$accuracy m)';
  }

  @override
  String get reportAttachGpsHint =>
      'Location is only captured when you tap this button.';

  @override
  String get tasksFilterAll => 'All';

  @override
  String get tasksFilterOpen => 'Open';

  @override
  String get tasksFilterOverdue => 'Overdue';

  @override
  String get tasksFilterDone => 'Done';

  @override
  String get scanHint => 'Point camera at a Bumi QR label';

  @override
  String get scanHintWithNfc =>
      'Point camera at a Bumi QR label or tap an NFC tag';

  @override
  String get scanNfcReady => 'NFC ready';

  @override
  String get profileTitle => 'Profile & Sync';

  @override
  String get profileAccountSection => 'Account & Active Farm';

  @override
  String get profileSyncSection => 'Sync Queue';

  @override
  String get profilePreferencesSection => 'Preferences';

  @override
  String get profileOfflineStorageSection => 'Offline Storage';

  @override
  String get profileLanguageLabel => 'Language';

  @override
  String get profileCachedZones => 'Zones';

  @override
  String get profileCachedTasks => 'Tasks';

  @override
  String get profileCachedStock => 'Stock Items';

  @override
  String get profileCachedEquipment => 'Equipment';

  @override
  String get profilePendingPhotos => 'Pending Photos';

  @override
  String get profileOfflinePinReady => 'Offline shift PIN ready';

  @override
  String get profileOfflinePinNotSet => 'Offline shift PIN not set';

  @override
  String get profileShiftOfflineBadge => 'Offline PIN shift';

  @override
  String get profileShiftOnlineBadge => 'Online session';

  @override
  String get profileUserId => 'User ID';

  @override
  String get profilePasswordShow => 'Show password';

  @override
  String get profilePasswordHide => 'Hide password';

  @override
  String fileSizeKb(int kb) {
    return '$kb KB';
  }

  @override
  String get sensorsTitle => 'Sensors';

  @override
  String get actionSensors => 'Sensors';

  @override
  String get sensorsEmpty => 'No sensors or places yet';

  @override
  String get sensorsLoadFailed => 'Could not load sensors.';

  @override
  String get sensorRetry => 'Try again';

  @override
  String get sensorsNothingSaved =>
      'Offline. Nothing saved yet: open this once with a connection.';

  @override
  String get sensorNone => 'No sensor';

  @override
  String get sensorNoData => 'No recent data';

  @override
  String get sensorLevelOk => 'OK';

  @override
  String get sensorLevelWarning => 'Warning';

  @override
  String get sensorLevelCritical => 'Critical';

  @override
  String get sensorGroupTanks => 'Tanks';

  @override
  String get sensorGroupColdRooms => 'Cold rooms';

  @override
  String get sensorGroupPens => 'Animal pens';

  @override
  String get sensorGroupWarehouses => 'Warehouses';

  @override
  String get sensorGroupPumps => 'Pumps';

  @override
  String get sensorGroupFields => 'Fields';

  @override
  String get sensorGroupWaterLines => 'Water lines';

  @override
  String get sensorOpen => 'Open';

  @override
  String get sensorClosed => 'Closed';

  @override
  String get sensorOn => 'On';

  @override
  String get sensorOff => 'Off';

  @override
  String get sensorUnitEggs => 'eggs';

  @override
  String get sensorCo2 => 'CO₂';

  @override
  String get sensorDoor => 'Door';

  @override
  String get sensorEggs => 'Eggs';

  @override
  String get sensorFill => 'Fill level';

  @override
  String get sensorFlow => 'Flow';

  @override
  String get sensorFuelLevel => 'Fuel level';

  @override
  String get sensorRainGauge => 'Rain (gauge)';

  @override
  String get sensorLastWeight => 'Last weight';

  @override
  String get sensorLeafWetness => 'Leaf wetness';

  @override
  String get sensorWaterLevel => 'Water level';

  @override
  String get sensorMotorTemp => 'Motor temperature';

  @override
  String get sensorAmmonia => 'Ammonia';

  @override
  String get sensorPower => 'Power';

  @override
  String get sensorPressure => 'Pressure';

  @override
  String get sensorRain => 'Rain';

  @override
  String get sensorHumidity => 'Humidity';

  @override
  String get sensorPumpRunning => 'Pump';

  @override
  String get sensorSoilEc => 'Soil salinity (EC)';

  @override
  String get sensorSoilMoisture => 'Soil moisture';

  @override
  String get sensorSunlight => 'Sunlight';

  @override
  String get sensorTemperature => 'Temperature';

  @override
  String get sensorVibration => 'Vibration';

  @override
  String get sensorWaterUsed => 'Water used';

  @override
  String get sensorWaterEc => 'Water salinity (EC)';

  @override
  String get sensorWaterPh => 'Water pH';

  @override
  String get sensorWaterTemp => 'Water temperature';

  @override
  String get sensorWindDirection => 'Wind direction';

  @override
  String get sensorWindSpeed => 'Wind speed';

  @override
  String sensorsOfflineSaved(String time) {
    return 'Offline. Saved $time';
  }

  @override
  String sensorToday(String value) {
    return '$value today';
  }

  @override
  String sensorMinutesAgo(int n) {
    return '$n min ago';
  }

  @override
  String sensorHoursAgo(int n) {
    return '$n h ago';
  }

  @override
  String sensorDaysAgo(int n) {
    return '$n d ago';
  }

  @override
  String get sensorRange24h => '24 h';

  @override
  String get sensorRange7d => '7 days';

  @override
  String get sensorRange30d => '30 days';

  @override
  String get sensorNoRange => 'No data for this period';

  @override
  String get sensorMinutesOn => 'minutes on';

  @override
  String get sensorChartOffline => 'Charts need a connection.';

  @override
  String get sensorSignInAgain => 'Your sign-in has expired. Sign in again.';

  @override
  String get weatherTitle => 'Weather forecast';

  @override
  String get weatherBadge => 'Forecast · Open-Meteo';

  @override
  String get weatherNoLocation => 'Location not set';

  @override
  String get weatherShowWeek => 'Show 7 days';

  @override
  String get weatherShowLess => 'Show 3 days';

  @override
  String weatherLastSynced(String time) {
    return 'Last synced $time';
  }

  @override
  String get sprayHeading => 'Spray and fertilizer timing';

  @override
  String get sprayGood => 'Good spray window';

  @override
  String get sprayWind => 'High wind drift risk';

  @override
  String get sprayRain => 'Rain wash-off risk';

  @override
  String get sprayNote =>
      'Advisory, from the daily forecast for today and tomorrow.';

  @override
  String get sprayNoteHourly => 'Advisory, next 6 hours from hourly forecast.';

  @override
  String get themeLabel => 'Theme';

  @override
  String get themeSystem => 'Auto';

  @override
  String get themeLight => 'Light';

  @override
  String get themeDark => 'Dark';

  @override
  String get pinNotSet =>
      'No shift PIN yet. Sign in with email, then set one in Profile.';

  @override
  String get pinLockedOut =>
      'Too many wrong tries. The PIN was removed. Sign in with email.';

  @override
  String get pinUseEmail => 'Sign in with email instead';

  @override
  String get pinSet => 'Set PIN';

  @override
  String get pinChange => 'Change PIN';

  @override
  String get biometricPrompt => 'Unlock your field shift';

  @override
  String get biometricUnlockButton => 'Use fingerprint or face';

  @override
  String get biometricToggleTitle => 'Fingerprint or face unlock';

  @override
  String get biometricToggleSubtitle =>
      'Open the offline shift without typing the PIN. The PIN still works.';

  @override
  String get alertTitleBatteryServiceDue => 'Battery Service Due';

  @override
  String get alertTitleBelowWiltingPoint => 'Below Wilting Point';

  @override
  String get alertTitleCapacityUnchecked => 'Capacity Not Checked';

  @override
  String get alertTitleCloggedLine => 'Clogged Line';

  @override
  String get alertTitleCondensationRisk => 'Condensation Risk';

  @override
  String get alertTitleCriticalDeficit => 'Critical Water Deficit';

  @override
  String get alertTitleDataIncomplete => 'Incomplete Data';

  @override
  String get alertTitleEt0Hargreaves => 'ET0 Estimated';

  @override
  String get alertTitleFertilizerExpiry => 'Fertilizer near Expiry';

  @override
  String get alertTitleFertilizerLeachLoss => 'Fertilizer Leaching Loss';

  @override
  String get alertTitleNutrientDeficit => 'Soil Nutrient Deficit';

  @override
  String get alertTitleNutrientPlanShort => 'Fertilizer Plan Short';

  @override
  String get alertTitleUnallocatedFertilizerCredit =>
      'Unallocated Fertilizer Credit';

  @override
  String get alertTitleHeatStress => 'Heat Stress';

  @override
  String get alertTitleIrrigationAfterCutoff => 'Irrigation after Cut-off';

  @override
  String get alertTitleIrrigationDeviatesFromPlan =>
      'Irrigation Differs from Plan';

  @override
  String get alertTitleKeSingleKcFallback => 'Single Crop Coefficient Used';

  @override
  String get alertTitleLowMoistureWarn => 'Low Soil Moisture';

  @override
  String get alertTitleMoistureDropAnomaly => 'Unusual Moisture Drop';

  @override
  String get alertTitleOpeningStale => 'Stale Opening Storage';

  @override
  String get alertTitlePipeBurstLeak => 'Burst Pipe or Leak';

  @override
  String get alertTitlePowerCapExceeded => 'Power Limit Exceeded';

  @override
  String get alertTitlePumpCapacityExceeded => 'Pump Capacity Exceeded';

  @override
  String get alertTitleRecalcWindowExceeded => 'Recalculation Window Exceeded';

  @override
  String get alertTitleSalinityLeachingRequired => 'Leaching Required';

  @override
  String get alertTitleSaturationRisk => 'Saturation Risk';

  @override
  String get alertTitleSensorBiasSuspect => 'Sensor May be Biased';

  @override
  String get alertTitleSensorDrift => 'Sensor Drift';

  @override
  String get alertTitleSuspectClogOrLeak => 'Possible Clog or Leak';

  @override
  String get alertTitleTelemetryStale => 'Stale Telemetry';

  @override
  String get alertTitleVaccinationDue => 'Vaccination due';

  @override
  String get alertTitleVetFollowUpDue => 'Vet follow-up due';

  @override
  String get alertTitleWaterloggingRisk => 'Waterlogging Risk';

  @override
  String get alertTitleWaterStress => 'Water Stress';

  @override
  String alertMsgBatteryServiceDue(String runwayDays) {
    return 'Battery reaches its minimum voltage in about $runwayDays days; schedule a battery service.';
  }

  @override
  String alertMsgBelowWiltingPoint(String closingMm, String wiltingPointMm) {
    return 'Soil water $closingMm mm is below wilting point $wiltingPointMm mm.';
  }

  @override
  String alertMsgCapacityUnchecked(String reasons) {
    return 'Planned irrigation could not be fully checked: $reasons.';
  }

  @override
  String alertMsgNutrientPlanShort(
    String blockCode,
    String season,
    String amounts,
  ) {
    return 'Block $blockCode, $season: still short $amounts. Hold more fertilizer for this block.';
  }

  @override
  String alertMsgLineFault(String lineCode, String flow, String pressure) {
    return 'Line $lineCode: flow is $flow of expected (pressure against nominal: $pressure).';
  }

  @override
  String alertMsgCondensationRisk(String riskHours, String marginC) {
    return '$riskHours h with air temperature within $marginC °C of the dew point: condensation risk.';
  }

  @override
  String alertMsgCriticalDeficit(
    String closingMm,
    String wiltingPointMm,
    String ks,
  ) {
    return 'Critical water deficit: soil water $closingMm mm, wilting point $wiltingPointMm mm, Ks $ks.';
  }

  @override
  String alertMsgDataIncomplete(String missing) {
    return 'Calculation incomplete, missing: $missing.';
  }

  @override
  String alertMsgEt0Hargreaves(String et0Mm) {
    return 'ET0 was missing; it was estimated from temperature (Hargreaves): $et0Mm mm.';
  }

  @override
  String alertMsgFertilizerSoon(String batchCode, String expiresOn) {
    return 'Fertilizer batch $batchCode reaches the end of its shelf life on $expiresOn; stock is still on hand.';
  }

  @override
  String alertMsgFertilizerPast(String batchCode, String expiresOn) {
    return 'Fertilizer batch $batchCode is past its shelf life ($expiresOn); stock is still on hand.';
  }

  @override
  String alertMsgFertilizerLeachLoss(
    String nLeachedKgHa,
    String leachWarnKgHa,
    String drainageMm,
  ) {
    return 'About $nLeachedKgHa kg/ha of nitrogen leached below the root zone (limit $leachWarnKgHa kg/ha, drainage $drainageMm mm).';
  }

  @override
  String alertMsgNutrientDeficit(
    String nutrients,
    String nCloseKgHa,
    String pCloseKgHa,
    String kCloseKgHa,
  ) {
    return 'Soil nutrient deficit on $nutrients (closing N/P/K: $nCloseKgHa/$pCloseKgHa/$kCloseKgHa kg/ha).';
  }

  @override
  String alertMsgUnallocatedFertilizerCredit(
    String nKg,
    String pKg,
    String kKg,
  ) {
    return 'A nutrient input (N $nKg / P $pKg / K $kKg kg) went to a block with no active zones and is not counted in any soil balance.';
  }

  @override
  String alertMsgHeatStress(String tempMaxC, String thresholdC) {
    return 'Max temperature $tempMaxC °C is above the crop threshold of $thresholdC °C.';
  }

  @override
  String alertMsgIrrigationAfterCutoff(String stage, String ignoredMm) {
    return 'Irrigation recorded at stage \'$stage\' where water is cut off; $ignoredMm mm not counted.';
  }

  @override
  String alertMsgIrrigationDeviatesFromPlan(String actualMm, String plannedMm) {
    return 'Actual irrigation $actualMm mm differs from plan $plannedMm mm.';
  }

  @override
  String alertMsgKeSingleKcFallback(String reason) {
    return 'Soil evaporation taken from the single crop coefficient: $reason.';
  }

  @override
  String alertMsgLowMoisture(String closingMm, String thresholdMm) {
    return 'Soil water $closingMm mm is below the stress threshold $thresholdMm mm.';
  }

  @override
  String alertMsgMoistureDropAnomaly(String excessMm) {
    return 'Soil moisture fell $excessMm mm more than the water balance explains: check for a leak path or a sensor fault.';
  }

  @override
  String alertMsgOpeningStale(String gapDays, String limitDays) {
    return 'Opening storage is $gapDays day(s) old, above the limit of $limitDays.';
  }

  @override
  String alertMsgPowerCapExceeded(
    String need,
    String supply,
    String window,
    String max,
  ) {
    return 'Planned irrigation needs $need W from supply $supply at $window; the limit is $max W.';
  }

  @override
  String alertMsgPumpCapacityExceeded(
    String need,
    String pumps,
    String window,
    String max,
  ) {
    return 'Planned irrigation needs $need L/min from $pumps at $window; the rated flow is $max L/min.';
  }

  @override
  String alertMsgRecalcWindowExceeded(
    String originDate,
    String maxCascadeDays,
    String staleFrom,
  ) {
    return 'Late data from $originDate needs recalculation beyond the $maxCascadeDays-day window; results from $staleFrom onward may be stale.';
  }

  @override
  String alertMsgSalinityLeachingRequired(
    String soilEcDsM,
    String ecThresholdDsM,
  ) {
    return 'Soil salinity $soilEcDsM dS/m is above the crop threshold of $ecThresholdDsM dS/m: leaching is required.';
  }

  @override
  String alertMsgSaturationRisk(String surfaceExcessMm) {
    return 'Soil full: $surfaceExcessMm mm could not drain and stays on or runs off the surface.';
  }

  @override
  String alertMsgSensorBiasSuspect(String biasMm, String pairedDays) {
    return 'Soil-moisture sensor reads $biasMm mm off the water balance on average over $pairedDays days: check the probe calibration or placement.';
  }

  @override
  String alertMsgSensorDrift(String measuredMm, String modelMm) {
    return 'Sensor $measuredMm mm differs from model $modelMm mm.';
  }

  @override
  String alertMsgZoneClog(String flow) {
    return 'Zone meter shows $flow of the expected volume: suspect a clog.';
  }

  @override
  String alertMsgZoneLeak(String flow) {
    return 'Zone meter shows $flow of the expected volume: suspect a leak.';
  }

  @override
  String alertMsgTelemetryStale(
    String minutesSinceLastSeen,
    String staleAfterMin,
  ) {
    return 'No telemetry for $minutesSinceLastSeen min (limit $staleAfterMin min).';
  }

  @override
  String get alertMsgTelemetryNever => 'Device has never sent telemetry.';

  @override
  String alertMsgVaccinationDue(
    String disease,
    String groupName,
    String overdue,
    String dueSoon,
    String partlyDone,
  ) {
    return '$disease vaccination in $groupName: $overdue overdue, $dueSoon due within 14 days, $partlyDone partly done.';
  }

  @override
  String alertMsgVetFollowUpDue(
    String target,
    String followUpDate,
    String reason,
  ) {
    return 'Follow-up for $target was due on $followUpDate: $reason.';
  }

  @override
  String alertMsgVetFollowUpDueNoTarget(String followUpDate, String reason) {
    return 'A vet follow-up was due on $followUpDate: $reason.';
  }

  @override
  String alertMsgWaterloggingRisk(String surplusMm) {
    return 'Soil full: $surplusMm mm could not drain and ran off.';
  }

  @override
  String get alertPhrase0 => 'opening storage';

  @override
  String get alertPhrase1 => 'actual irrigation';

  @override
  String get alertPhrase2 =>
      'single_kc: the crop has no dual-Kc parameters for this stage';

  @override
  String get alertPhrase3 => 'De_open unknown';

  @override
  String sensorsUpdating(String time) {
    return 'Saved $time. Updating…';
  }

  @override
  String get sensorChartFailed => 'Could not load this chart.';

  @override
  String get sensorMinutesOpen => 'minutes open';

  @override
  String get actionCropTreatment => 'Crop Treatment (Spray)';

  @override
  String get opsFieldProductName => 'Product name';

  @override
  String get opsFieldPhiDays => 'Days before harvest is allowed (PHI)';

  @override
  String get alertPhiHoldActive => 'Pre-harvest interval running';

  @override
  String get alertPhiConflictOnHarvest => 'Harvest inside pre-harvest interval';

  @override
  String get alertRetroactivePhi => 'Spray recorded after harvest';

  @override
  String get alertRetroactiveWithdrawal => 'Produce left during withdrawal';

  @override
  String get alertResistanceRotationWarning =>
      'Mode-of-action rotation warning';

  @override
  String get alertFaunaHeatMild => 'Mild heat stress risk';

  @override
  String get alertFaunaHeatCritical => 'Critical heat stress risk';

  @override
  String get alertAppetiteDrop => 'Feed intake dropped';

  @override
  String get alertFeedLow => 'Feed stock running low';

  @override
  String get alertFcrDegraded => 'Feed conversion worsened';

  @override
  String get alertOvercrowding => 'Pen getting crowded';

  @override
  String get alertBatchSplitDue => 'Batch split due';

  @override
  String opsPhiHold(String date) {
    return 'Pre-harvest interval until $date. This harvest will be held for review.';
  }

  @override
  String get alertTitlePaddockExit => 'Left Paddock';

  @override
  String alertMsgPaddockExit(String animalTag, String paddockName) {
    return 'Animal $animalTag has left paddock $paddockName';
  }

  @override
  String get enumPaddockExit => 'Left Paddock';

  @override
  String get mapTrackersLayer => 'Animals & tractors';

  @override
  String get mapTrackerAnimal => 'Animal';

  @override
  String get mapTrackerTractor => 'Tractor';

  @override
  String mapTrackerLastSeen(String time) {
    return 'Last seen $time';
  }

  @override
  String get mapTrackerNever => 'No position yet';

  @override
  String mapTrackerBattery(String volts) {
    return 'Battery $volts V';
  }

  @override
  String get mapTrackerOutside => 'Outside its paddock';

  @override
  String get mapTrackerStale => 'No signal for over 15 minutes';

  @override
  String get mapTrackersOffline => 'Positions need a connection';

  @override
  String get fireTitle => 'Fire watch';

  @override
  String get fireNotSynced => 'Sync once to see fire watch.';

  @override
  String get fireLevelNormal => 'Normal risk';

  @override
  String get fireLevelWatch => 'Watch';

  @override
  String get fireLevelHigh => 'High risk';

  @override
  String get fireLevelUnknown => 'Risk unknown';

  @override
  String get fireDryDaysUnknown => 'Days without rain: unknown';

  @override
  String fireDryDaysAtLeast(int n) {
    return 'At least $n days without rain';
  }

  @override
  String fireDryDays(int n) {
    return '$n days without rain';
  }

  @override
  String get fireNoKey => 'Hot spot feed is not set up yet.';

  @override
  String get fireNoLocation => 'This farm has no location.';

  @override
  String fireHotspotCount(int n) {
    return '$n hot spots nearby in 7 days';
  }

  @override
  String fireFetched(String time) {
    return 'Hot spots updated $time';
  }

  @override
  String get fireDisclaimer =>
      'A hot spot is a satellite heat signal, not a confirmed fire. Risk levels are our own defaults, not an official standard.';

  @override
  String get firePatrol => 'Patrol';

  @override
  String get fireStop => 'Patrol stop';

  @override
  String get fireStartPatrol => 'Start patrol';

  @override
  String firePatrolStarted(String time) {
    return 'Started $time';
  }

  @override
  String fireStopCount(int n) {
    return '$n stops recorded';
  }

  @override
  String get fireAddStop => 'Add stop';

  @override
  String get fireFinishPatrol => 'Finish patrol';

  @override
  String get fireSaveStop => 'Save stop';

  @override
  String get fireAddPhoto => 'Add photo';

  @override
  String get fireNote => 'Note';

  @override
  String get fireYes => 'Yes';

  @override
  String get fireNo => 'No';

  @override
  String get fireLocating => 'Finding your location…';

  @override
  String get fireNoGps => 'No location; the stop is saved without it.';

  @override
  String get fireSmokeNeedsProof => 'Smoke or fire needs a photo or a note.';

  @override
  String get fireQSmoke => 'Smoke or fire seen?';

  @override
  String get fireQDryFuel => 'Dry fuel piled up?';

  @override
  String get fireQFirebreak => 'Is the fire break clear?';

  @override
  String get fireQWater => 'Is the water source usable?';

  @override
  String get fireQBurning => 'People burning nearby?';

  @override
  String get fireHotspotsTitle => 'Hot spots';

  @override
  String get fireDirN => 'north';

  @override
  String get fireDirNE => 'north-east';

  @override
  String get fireDirE => 'east';

  @override
  String get fireDirSE => 'south-east';

  @override
  String get fireDirS => 'south';

  @override
  String get fireDirSW => 'south-west';

  @override
  String get fireDirW => 'west';

  @override
  String get fireDirNW => 'north-west';

  @override
  String get fireNotChecked => 'Hot spots not checked yet';

  @override
  String get fireFailed => 'The last hot spot update failed.';

  @override
  String get fireSaving => 'Saving…';

  @override
  String get enumFireHotspot => 'Hot spot nearby';

  @override
  String get enumFireDrySpell => 'Long dry spell';

  @override
  String get enumFirePatrolSmoke => 'Smoke or fire on patrol';

  @override
  String alertMsgFireDrySpell(String days) {
    return 'No rain for $days days: high fire risk.';
  }

  @override
  String alertMsgFireHotspot(String nearestKm, String bearing) {
    return 'Satellite hot spot $nearestKm km $bearing of the farm (not a confirmed fire).';
  }

  @override
  String get alertMsgFirePatrolSmoke => 'Patrol reports smoke or fire.';

  @override
  String alertMsgFirePatrolSmokeNote(String note) {
    return 'Patrol reports smoke or fire: $note';
  }

  @override
  String alertMsgAquaWaterLimit(String unitCode, String metric, String value) {
    return 'Water unit $unitCode: $metric is $value (outside limit).';
  }

  @override
  String get aquaTitle => 'Aquaculture';

  @override
  String get aquaTabWater => 'Water';

  @override
  String get aquaTabEvents => 'Events';

  @override
  String get aquaTabHeld => 'Held';

  @override
  String get aquaWaterUnit => 'Water unit';

  @override
  String get aquaCohort => 'Cohort';

  @override
  String get aquaNoUnits =>
      'No water units cached yet. Sync while online first.';

  @override
  String get aquaNoCohorts => 'No cohorts cached yet. Sync while online first.';

  @override
  String get aquaNoHeld => 'No refused records.';

  @override
  String get aquaHeldRefused => 'Refused by server. Review before re-entering.';

  @override
  String get aquaTemp => 'Temperature';

  @override
  String get aquaDo => 'Dissolved oxygen';

  @override
  String get aquaPh => 'pH';

  @override
  String get aquaSalinity => 'Salinity';

  @override
  String get aquaNh3 => 'Ammonia NH3';

  @override
  String get aquaNothingMeasuredTitle => 'Nothing measured?';

  @override
  String get aquaNothingMeasuredBody =>
      'All five fields are blank. Save this reading as missing?';

  @override
  String get aquaSavedQueued => 'Saved locally. It will sync when online.';

  @override
  String get aquaEventType => 'Event type';

  @override
  String get aquaEventStocking => 'Stocking';

  @override
  String get aquaEventSampling => 'Sampling';

  @override
  String get aquaEventMortality => 'Mortality';

  @override
  String get aquaEventFeeding => 'Feeding';

  @override
  String get aquaEventTreatment => 'Treatment';

  @override
  String get aquaEventCuttingHarvest => 'Partial harvest';

  @override
  String get aquaEventFullHarvest => 'Full harvest';

  @override
  String get aquaEventDryingYield => 'Drying yield';

  @override
  String get aquaCountQty => 'Count';

  @override
  String get aquaWeightKg => 'Weight (kg)';

  @override
  String get aquaAvgWeightG => 'Average weight (g)';

  @override
  String get aquaMoisturePct => 'Moisture (%)';

  @override
  String get aquaWithdrawalDays => 'Withdrawal days';

  @override
  String get aquaNotes => 'Notes';

  @override
  String aquaWithdrawalUntil(String date) {
    return 'Withdrawal active until $date. Harvest is disabled.';
  }

  @override
  String get aquaGrowthTitle => 'Estimated biomass & feed advice';

  @override
  String get aquaGrowthPlaceholder =>
      'Placeholder rates pending aquaculture technician review.';

  @override
  String get aquaGrowthCheckWater => 'Check the water first before feeding.';

  @override
  String get aquaGrowthNoRecentSample => 'Latest sample is older than 30 days.';

  @override
  String get aquaGrowthNoConfig =>
      'No growth table configured for this species.';

  @override
  String aquaGrowthSampledOn(String date) {
    return 'Based on sample from $date.';
  }

  @override
  String get actionPalmHarvest => 'Oil Palm Harvest';

  @override
  String get opsFieldBlockId => 'Block';

  @override
  String get opsFieldBunchCount => 'Bunch count';

  @override
  String get opsFieldTotalWeightKg => 'Total weight (kg)';

  @override
  String get opsFieldUnharvestedBunches => 'Unharvested bunches';

  @override
  String get opsFieldUncollectedBunches => 'Uncollected bunches';

  @override
  String get opsFieldLooseFruitLossKg => 'Loose fruit loss (kg)';

  @override
  String get opsFieldHarvesterName => 'Harvester name';

  @override
  String get opsPalmHarvestHint =>
      'Blank weight or losses stay missing (never recorded as 0). Observed 0 is saved as 0.';

  @override
  String get harvestTruckLoad => 'Truck load';

  @override
  String get harvestMillTicket => 'Weighbridge ticket';

  @override
  String get harvestPlate => 'Truck plate';

  @override
  String get harvestDriver => 'Driver name';

  @override
  String get harvestBunchesPerZone => 'Bunches per zone';

  @override
  String get harvestMill => 'Mill';

  @override
  String get harvestNoMills =>
      'No mills available yet. A supervisor must add one on the web.';

  @override
  String get harvestTicketNo => 'Ticket number';

  @override
  String get harvestGrossKg => 'Gross weight (kg)';

  @override
  String get harvestTareKg => 'Empty weight / tare (kg)';

  @override
  String get harvestCutKg => 'Cut / deduction (kg, optional)';

  @override
  String get harvestGrossMustExceedTare =>
      'Gross weight must be more than empty weight.';

  @override
  String get harvestCutDetails => 'Cut details (optional)';

  @override
  String get harvestGradeUnripe => 'Unripe';

  @override
  String get harvestGradeRotten => 'Rotten';

  @override
  String get harvestGradeLongStalk => 'Long stalk';

  @override
  String get harvestGradeDirt => 'Dirt';

  @override
  String get harvestGradeWater => 'Water';

  @override
  String get harvestGradeOther => 'Other';

  @override
  String get harvestAddPhoto => 'Add ticket photo';

  @override
  String get harvestPhotoReady => 'Ticket photo attached';

  @override
  String get opsFieldDisease => 'Disease';

  @override
  String get opsFieldDose => 'Dose';

  @override
  String get opsFieldBatchNo => 'Batch number';

  @override
  String get opsFieldVaccineExpiresOn => 'Vaccine expiry date';

  @override
  String get opsFieldAnimalIds => 'Tagged animals';

  @override
  String get opsFieldUntaggedHeads => 'Number of untagged animals';

  @override
  String get opsOptPmk => 'PMK (foot and mouth disease)';

  @override
  String get opsOptLsd => 'LSD (lumpy skin disease)';

  @override
  String get opsOptOtherDisease => 'Other disease';

  @override
  String get opsOptDoseFirst => 'First';

  @override
  String get opsOptDoseSecond => 'Second';

  @override
  String get opsOptDoseRepeat => 'Repeat';

  @override
  String get opsVaccinationNeedsHeads =>
      'Pick at least one tagged animal, or enter how many untagged animals got the shot.';

  @override
  String get opsVaccinationHoldHint =>
      'Withdrawal days put the whole herd on hold, not only the vaccinated animals. If left blank, no hold is set.';

  @override
  String get opsVaccineExpired =>
      'This vaccine was past its expiry date on the day it was given. The shot can still be recorded.';

  @override
  String get opsClearDate => 'Clear date';

  @override
  String vaccinationAsOf(String date) {
    return 'Due list as of $date';
  }

  @override
  String get vaccinationNotDownloaded =>
      'No due list downloaded yet. Connect once to get it.';

  @override
  String get vaccinationNoSchedule =>
      'No vaccine schedule is turned on, so no due dates are worked out. A manager can turn one on in the web app.';

  @override
  String get vaccinationNoAnimals =>
      'The schedules that are turned on cover no animals on this farm.';

  @override
  String get vaccinationUntagged => 'Untagged animals';

  @override
  String get vaccinationDueOn => 'Due';

  @override
  String vaccinationHeads(String covered, String needed) {
    return '$covered of $needed animals on schedule';
  }

  @override
  String get vaccinationQueued => 'Recorded, not sent';

  @override
  String get vaccinationOverdue => 'Overdue';

  @override
  String get vaccinationDueSoon => 'Due soon';

  @override
  String get vaccinationPartlyDone => 'Partly done';

  @override
  String get vaccinationUnknown => 'Unknown';

  @override
  String get vaccinationPostponed => 'Postponed';

  @override
  String vaccinationPostponedUntil(String date) {
    return 'Postponed until $date';
  }

  @override
  String get vaccinationUpToDate => 'Up to date';

  @override
  String get vaccinationNoBirthDate => 'Birth date missing';

  @override
  String get vaccinationNoDam =>
      'Mother unknown, so the later first-dose age was used';

  @override
  String get vaccinationNoHistory => 'Shot history unknown';

  @override
  String get vaccinationSomeUnknown => 'Shot history unknown for some animals';

  @override
  String get vaccinationFactsMissing => 'Some facts are missing';

  @override
  String get opsFieldGivenOn => 'Given on';

  @override
  String get opsFieldGivenBy => 'Given by';

  @override
  String get opsVaccinationNoHold =>
      'Withdrawal days are blank, so no meat hold will be set for this herd.';

  @override
  String get pushFireMessages => 'Fire messages';

  @override
  String get pushFireMessagesHint =>
      'Smoke reports and nearby hot spots for your farms';

  @override
  String get pushUnavailable =>
      'Phone messages are not set up in this app build.';

  @override
  String get pushDenied =>
      'Messages are blocked. Allow notifications for this app in the phone settings.';

  @override
  String get pushAllow => 'Allow';

  @override
  String get pushSaveFailed => 'Could not save. Check the connection.';

  @override
  String get pushOpen => 'Open';

  @override
  String get pushFireBanner => 'New fire watch message';

  @override
  String firePointsNotVisited(int n) {
    return 'Not visited today ($n)';
  }

  @override
  String firePointsVisited(int n) {
    return 'Visited today ($n)';
  }

  @override
  String get firePointProven => 'Place proven';

  @override
  String get firePointNotProven => 'Place not proven';

  @override
  String firePointDistanceM(int m) {
    return '$m m away';
  }

  @override
  String get firePointPicker => 'Patrol point';

  @override
  String get firePointNone => 'No fixed point';

  @override
  String get fireFwiUnknown => 'Fire weather index: –';

  @override
  String fireFwiLine(String value, String date) {
    return 'FWI $value ($date)';
  }

  @override
  String get fireFwiSettling => 'still settling';

  @override
  String get fireFwiOld => 'old data';

  @override
  String get alertsUnconfirmedNote =>
      'Some limits are example values. Check in the field before you act.';

  @override
  String get opsFeedNotInList => 'Not in the list (type name)';

  @override
  String get opsSalesTripNote =>
      'Live animal sales are recorded as a trip by a supervisor on the web.';

  @override
  String get tripsTitle => 'Movement trips';

  @override
  String get tripsEmpty => 'No trips synced yet.';

  @override
  String get tripsWebOnlyNote => 'Create or depart a trip from the web app.';

  @override
  String get tripSyncedAt => 'Synced';

  @override
  String get tripPapers => 'Papers';

  @override
  String get tripAnimals => 'Animals';

  @override
  String get tripUntagged => 'Untagged heads';

  @override
  String get tripNoEndDate => 'No end date given';

  @override
  String get tripPhotoWaiting => 'Waiting to send';

  @override
  String get tripAddPhoto => 'Add photo';

  @override
  String get careGuideTitle => 'Care guide';

  @override
  String get careGuideDisclaimer =>
      'Advisory reference only — not a veterinary or agronomic diagnosis.';

  @override
  String get careGuideSearch => 'Search species or crop…';

  @override
  String get careGuideAll => 'All';

  @override
  String get careGuideCrop => 'Crops';

  @override
  String get careGuideLivestock => 'Livestock';

  @override
  String get careGuideAquaculture => 'Aquaculture';

  @override
  String get careGuideWarning => 'Early warning signs';

  @override
  String get profileCareGuideTitle => 'Care guide (offline)';

  @override
  String get profileCareGuideSubtitle =>
      'Species & crop operational notes — advisory only';

  @override
  String get aquaFeedItem => 'Feed item (kg, from stock)';

  @override
  String get aquaFeedNotInList => 'Not in the list (leave unlinked)';

  @override
  String logoutKeepBody(int count) {
    return '$count records are not sent yet. They stay on this phone until you sign in here again.';
  }

  @override
  String get logoutKeep => 'Sign out and keep';

  @override
  String get logoutDelete => 'Delete and sign out';

  @override
  String logoutDeleteConfirm(int count) {
    return 'Delete $count unsent records? This cannot be undone.';
  }

  @override
  String othersUnsent(int count) {
    return '$count records from another person wait on this phone. That person must sign in here to send them.';
  }

  @override
  String dataAsOf(String time) {
    return 'Data from $time';
  }

  @override
  String get discardTitle => 'Discard this?';

  @override
  String discardBody(String kind, String time) {
    return '$kind from $time will be deleted. This cannot be undone.';
  }

  @override
  String get discardPhoto => 'Photo';

  @override
  String get errServerUnreachable =>
      'Server not reachable. Check the signal and try again.';

  @override
  String get errNoPermission => 'You do not have permission for this.';

  @override
  String get errTooMany => 'Too many tries. Wait a moment.';

  @override
  String get errUnknown => 'This did not work. Try again.';

  @override
  String get configProblem =>
      'This app was built without a secure server address. Ask the person who installed it.';

  @override
  String get hydroFlagEcLow => 'EC below target';

  @override
  String get hydroFlagEcHigh => 'EC above target';

  @override
  String get hydroFlagSourceEcTooHigh =>
      'Source water EC is at or above target EC';

  @override
  String get hydroFlagPhOutOfBand => 'pH out of band';

  @override
  String get hydroFlagSolutionWarm => 'Solution too warm';

  @override
  String get hydroFlagDoLow => 'Dissolved oxygen low';

  @override
  String get hydroFlagFlushDue => 'Reservoir flush due';

  @override
  String get coldFlagCapacityShort => 'Daily refrigeration capacity short';

  @override
  String get coldFlagPulldownShort => 'Peak pull-down capacity short';

  @override
  String get coldFlagTempOutOfBand => 'Cold-room temperature out of band';

  @override
  String get coldFlagDefrostNormal => 'Defrost cycle normal';

  @override
  String get coldFlagHumidityLow => 'Low humidity shrink risk';

  @override
  String get coldFlagDoorOpenSpike => 'Door-open spike';

  @override
  String get coldFlagHoldAgingWarn => 'Holding aging warning';

  @override
  String get coldFlagTelemetryStale => 'Cold-room telemetry stale';

  @override
  String get fcCaraBenarChip => 'How-To (Cara Benar)';

  @override
  String get fcSopWatchOut => 'Watch out for...';

  @override
  String get fcAdvisoryNote =>
      'Operational best-practice guide only — not a veterinary or agronomic diagnosis.';

  @override
  String get fcCareGuideLink => 'Open Care Guide';

  @override
  String get fcSopFeedTitle => 'Livestock Feeding SOP';

  @override
  String get fcSopFeedStep1 =>
      'Clean the feed trough and remove any stale, wet, or moldy leftovers first.';

  @override
  String get fcSopFeedStep2 =>
      'Offer forage before concentrate so digestion and rumen pH stay steady.';

  @override
  String get fcSopFeedStep3 =>
      'Verify clean drinking water is full and flowing before leaving the pen.';

  @override
  String get fcSopFeedStep4 =>
      'If more than 20% of the prior meal remains, note it and check herd appetite.';

  @override
  String get fcSopFeedWatchOut =>
      'Never dump fresh concentrate on top of sour or moldy leftover feed.';

  @override
  String get fcSopFeedNoteRuminant =>
      'Ruminants (cattle/goat/sheep): keep 60–80% forage base and introduce concentrate gradually.';

  @override
  String get fcSopFeedNotePig =>
      'Swine: keep wet/dry feeders clean and ensure constant nipple-drinker flow.';

  @override
  String get fcSopFeedNotePoultry =>
      'Poultry: spread feed evenly across pans/lines so all birds eat without crowding.';

  @override
  String get fcSopSprayTitle => 'Crop Spraying & Treatment SOP';

  @override
  String get fcSopSprayStep1 =>
      'Wear full PPE (gloves, mask/respirator, goggles, boots) before opening containers.';

  @override
  String get fcSopSprayStep2 =>
      'Check wind speed and rain window — avoid spraying in strong wind or before rain.';

  @override
  String get fcSopSprayStep3 =>
      'Check nozzle spray pattern and verify tank volume before mixing.';

  @override
  String get fcSopSprayStep4 =>
      'Record exact PHI days and mark the treated zone boundary clearly.';

  @override
  String get fcSopSprayWatchOut =>
      'Never spray against the wind or skip triple-rinsing the tank and nozzle afterward.';

  @override
  String get fcSopWaterTitle => 'Aquaculture Water Reading SOP';

  @override
  String get fcSopWaterStep1 =>
      'Sample 30–50 cm below the surface, away from aerators and water inlets.';

  @override
  String get fcSopWaterStep2 =>
      'Log DO early morning (daily low) and pH/temperature in the afternoon (daily peak).';

  @override
  String get fcSopWaterStep3 =>
      'Rinse the probe or test vial twice with pond water before taking a reading.';

  @override
  String get fcSopWaterStep4 =>
      'Observe surface gasping, lethargy, and water color while sampling.';

  @override
  String get fcSopWaterWatchOut =>
      'Never enter 0 for an unmeasured parameter — leave it marked Missing.';

  @override
  String get fcSopHarvestTitle => 'Crop Harvest SOP';

  @override
  String get fcSopHarvestStep1 =>
      'Confirm any Pre-Harvest Interval (PHI) hold on this zone has cleared before cutting.';

  @override
  String get fcSopHarvestStep2 =>
      'Harvest at target maturity and place produce in clean crates off bare soil.';

  @override
  String get fcSopHarvestStep3 =>
      'Sort out damaged, pest-bored, or off-grade produce at the field edge.';

  @override
  String get fcSopHarvestStep4 =>
      'Weigh or count crates accurately and log the harvest immediately.';

  @override
  String get fcSopHarvestWatchOut =>
      'Never mix produce from a PHI-held zone with cleared harvest lots.';

  @override
  String get fcSopPalmTitle => 'Oil Palm FFB Harvest SOP';

  @override
  String get fcSopPalmStep1 =>
      'Check ripeness (Fraksi 2–3 optimal: at least 1–2 loose fruits per kg or 10+ on the ground).';

  @override
  String get fcSopPalmStep2 =>
      'Cut ripe bunches with a clean short stalk (under 2.5 cm) and stack pruned fronds neatly.';

  @override
  String get fcSopPalmStep3 =>
      'Collect every loose fruit (brondolan) from the weeded circle and frond piles.';

  @override
  String get fcSopPalmStep4 =>
      'Confirm no active PHI hold on the block or zone before loading.';

  @override
  String get fcSopPalmWatchOut =>
      'Never cut unripe black bunches (Fraksi 00) or leave brondolan uncollected.';

  @override
  String get fcGuideBcsButton => 'BCS 1–5 Guide';

  @override
  String get fcGuideBcsTitle => 'Body Condition Score (BCS 1–5)';

  @override
  String get fcGuideBcsSubtitle =>
      'Visual and tactile check on ribs, spine, and tailhead (advisory)';

  @override
  String get fcBcs1Title => '1 · Emaciated';

  @override
  String get fcBcs1Cue => 'Sharp spine & ribs visible; deep hollow at tailhead';

  @override
  String get fcBcs1Detail =>
      'Individual ribs, transverse processes, and hip bones protrude sharply with no palpable fat cover. Review feed intake, water access, and parasite/health checks.';

  @override
  String get fcBcs2Title => '2 · Thin';

  @override
  String get fcBcs2Cue =>
      'Ribs & hip bones easily felt; light muscle over spine';

  @override
  String get fcBcs2Detail =>
      'Ribs are visible or felt with zero pressure; slight hollow around tailhead. Consider increasing energy/forage density if herd is growing or lactating.';

  @override
  String get fcBcs3Title => '3 · Ideal';

  @override
  String get fcBcs3Cue =>
      'Ribs felt with gentle pressure; smooth spine & tailhead';

  @override
  String get fcBcs3Detail =>
      'Balanced fat cover over ribs and pelvis; smooth topline without deep hollows or patchy fat. Target range for healthy maintenance and breeding.';

  @override
  String get fcBcs4Title => '4 · Fat';

  @override
  String get fcBcs4Cue => 'Ribs hard to feel; thick fat pad around tailhead';

  @override
  String get fcBcs4Detail =>
      'Firm pressure needed to feel ribs; noticeable fat deposits around tailhead and brisket. Watch concentrate share to avoid metabolic strain.';

  @override
  String get fcBcs5Title => '5 · Obese';

  @override
  String get fcBcs5Cue => 'Ribs buried; heavy patchy fat & blocky frame';

  @override
  String get fcBcs5Detail =>
      'Ribs and hip bones cannot be felt; heavy fat rolls at tailhead and brisket. Rebalance ration toward higher forage and lower concentrate.';

  @override
  String get fcGuidePalmButton => 'Fraksi 00–5 Guide';

  @override
  String get fcGuidePalmTitle => 'Oil Palm FFB Ripeness (Fraksi 00–5)';

  @override
  String get fcGuidePalmSubtitle =>
      'Check fruit color and loose-fruit (brondolan) count before cutting';

  @override
  String get fcPalmOptimalBadge => 'Optimal';

  @override
  String get fcPalmF00Title => 'Fraksi 00 · Very Unripe';

  @override
  String get fcPalmF00Cue =>
      'Black/dark purple fruit · 0 loose fruits · Do not cut';

  @override
  String get fcPalmF01Title => 'Fraksi 0 · Unripe';

  @override
  String get fcPalmF01Cue =>
      'Dark orange-black · 1–2 loose fruits · Leave on palm';

  @override
  String get fcPalmF1Title => 'Fraksi 1 · Under-ripe';

  @override
  String get fcPalmF1Cue =>
      'Red-orange outer fruit · <10 loose fruits · Wait if possible';

  @override
  String get fcPalmF2Title => 'Fraksi 2 · Optimal Ripe';

  @override
  String get fcPalmF2Cue =>
      'Bright orange-red · 10–25% outer fruit detached · Cut now';

  @override
  String get fcPalmF3Title => 'Fraksi 3 · Optimal Ripe';

  @override
  String get fcPalmF3Cue =>
      'Deep orange-red · 25–50% outer fruit detached · Cut now';

  @override
  String get fcPalmF4Title => 'Fraksi 4 · Over-ripe';

  @override
  String get fcPalmF4Cue =>
      '50–75% fruit detached · High free fatty acid risk · Collect all brondolan';

  @override
  String get fcPalmF5Title => 'Fraksi 5 · Rotten / Over-aged';

  @override
  String get fcPalmF5Cue =>
      '>75% fruit detached · Inner fruits loose · Segregate & clean circle';

  @override
  String get fcGuidePondButton => 'Water Color Guide';

  @override
  String get fcGuidePondTitle => 'Pond Water Color & Behavior';

  @override
  String get fcGuidePondSubtitle =>
      'Eyes-first check alongside DO, pH, and NH3 readings';

  @override
  String get fcPondGreenTitle => 'Bright Green / Olive Green';

  @override
  String get fcPondGreenCue =>
      'Healthy phytoplankton balance — keep normal aeration & feeding.';

  @override
  String get fcPondBrownTitle => 'Brownish-Green / Tea Brown';

  @override
  String get fcPondBrownCue =>
      'Healthy diatom/mixed bloom — common in well-buffered shrimp & fish ponds.';

  @override
  String get fcPondDarkTitle => 'Very Dark Green / Scum';

  @override
  String get fcPondDarkCue =>
      'Heavy algae bloom — high risk of night DO crash and afternoon pH spike.';

  @override
  String get fcPondClearTitle => 'Clear / Pale Water';

  @override
  String get fcPondClearCue =>
      'Low plankton — sunlight reaches bottom, raising weed/benthic algae & temp swings.';

  @override
  String get fcPondRedTitle => 'Reddish / Rust / Milky';

  @override
  String get fcPondRedCue =>
      'Bloom crash or suspended clay/organic load — check DO & NH3 immediately.';

  @override
  String get fcPondBehaviorTitle => 'Fish & Shrimp Behavior Cues';

  @override
  String get fcPondBehaviorHealthy =>
      'Healthy: active swimming mid-water, steady feed-tray clearing.';

  @override
  String get fcPondBehaviorGasping =>
      'Warning: morning surface piping/gasping — check DO & aerators now.';

  @override
  String get fcPondBehaviorLethargy =>
      'Warning: crowding inlets, slow escape, or uneaten feed on tray.';

  @override
  String get fcHelperButton => 'Helper';

  @override
  String get fcSprayCalcTitle => 'Knapsack Sprayer Dilution';

  @override
  String get fcSprayCalcSubtitle =>
      'Pure offline math — blank inputs stay empty';

  @override
  String get fcSprayTankVol => 'Tank volume (L)';

  @override
  String get fcSprayDosePerL => 'Dose per liter (ml/L)';

  @override
  String get fcSprayTankCount => 'Number of tanks';

  @override
  String get fcSprayMlPerTank => 'Product per tank';

  @override
  String get fcSprayTotalMix => 'Total product / spray mix';

  @override
  String get fcRationCalcTitle => 'Ration Split Helper';

  @override
  String get fcRationCalcSubtitle =>
      'Forage & concentrate split by headcount or total kg';

  @override
  String get fcRationModeHead => 'By headcount';

  @override
  String get fcRationModeTotal => 'By total kg';

  @override
  String get fcRationHeadCount => 'Head count';

  @override
  String get fcRationKgPerHead => 'Feed per head (kg)';

  @override
  String get fcRationTotalInput => 'Total feed (kg)';

  @override
  String get fcRationForagePct => 'Forage share (%)';

  @override
  String get fcRationTotalOut => 'Total ration';

  @override
  String get fcRationForageOut => 'Forage';

  @override
  String get fcRationConcOut => 'Concentrate';

  @override
  String get fcCopyTotalToForm => 'Copy total to form';

  @override
  String get fcCopiedTotal => 'Total copied to quantity field';

  @override
  String get fcWhyButton => 'Why?';

  @override
  String get fcWhyMattersLabel => 'Why this matters';

  @override
  String get fcWhatToCheckLabel => 'What to check next';

  @override
  String get fcWhyPhiHoldWhy =>
      'Crop treatment residues take time to break down before safe harvest.';

  @override
  String get fcWhyPhiHoldCheck =>
      'Check the PHI release date on this zone and delay harvest until cleared.';

  @override
  String get fcWhyPhiConflictWhy =>
      'Harvesting inside an active Pre-Harvest Interval risks unsafe residue in the lot.';

  @override
  String get fcWhyPhiConflictCheck =>
      'Verify the spray date and PHI days, and isolate any prematurely cut produce.';

  @override
  String get fcWhyRetroPhiWhy =>
      'A backdated treatment overlaps a harvest already recorded in that PHI window.';

  @override
  String get fcWhyRetroPhiCheck =>
      'Confirm the exact spray date and alert your supervisor to review the affected lot.';

  @override
  String get fcWhyWithdrawalWhy =>
      'Veterinary medicine or vaccine withdrawal protects food safety and export compliance.';

  @override
  String get fcWhyWithdrawalCheck =>
      'Wait until the withdrawal date passes before sending milk, eggs, or stock.';

  @override
  String get fcWhyRetroWithdrawalWhy =>
      'A backdated treatment overlaps an output or harvest already logged in the hold window.';

  @override
  String get fcWhyRetroWithdrawalCheck =>
      'Verify the treatment date and notify your supervisor to quarantine the lot.';

  @override
  String get fcWhyHeatMildWhy =>
      'Elevated heat-index reduces feed intake and slows weight gain or milk yield.';

  @override
  String get fcWhyHeatMildCheck =>
      'Check shade, airflow, and cool clean drinking water in the pen.';

  @override
  String get fcWhyHeatCritWhy =>
      'Severe heat load can rapidly exhaust livestock and reduce survival.';

  @override
  String get fcWhyHeatCritCheck =>
      'Provide immediate shade, ventilation, and cool water; avoid handling at midday.';

  @override
  String get fcWhyAppetiteWhy =>
      'A sudden drop in feed intake is often an early sign of heat, water, or pen stress.';

  @override
  String get fcWhyAppetiteCheck =>
      'Inspect trough cleanliness, water flow, and individual animals for lethargy.';

  @override
  String get fcWhyOvercrowdWhy =>
      'High stocking density increases competition, heat buildup, and disease pressure.';

  @override
  String get fcWhyOvercrowdCheck =>
      'Check pen headcount against capacity and plan a split or movement.';

  @override
  String get fcWhyAmmoniaWhy =>
      'Un-ionized ammonia (NH3) rises with pH and temperature and stresses gills fast.';

  @override
  String get fcWhyAmmoniaCheck =>
      'Pause or reduce feeding, check aeration, and review water exchange.';

  @override
  String get fcWhyDoWhy =>
      'Low dissolved oxygen starves fish/shrimp and triggers surface gasping.';

  @override
  String get fcWhyDoCheck =>
      'Verify aerators are running, reduce feed, and re-check DO at dawn.';

  @override
  String get fcWhyPhWhy =>
      'Sharp pH swings stress gill function and increase ammonia toxicity.';

  @override
  String get fcWhyPhCheck =>
      'Compare morning vs. afternoon pH and check plankton density or alkalinity.';

  @override
  String get fcWhyMoistureDropWhy =>
      'A sudden soil moisture drop means water is leaving the root zone faster than expected.';

  @override
  String get fcWhyMoistureDropCheck =>
      'Inspect irrigation lines for leaks, missed schedules, or sensor seating.';

  @override
  String get fcWhyClogLeakWhy =>
      'Flow or pressure outside normal range points to a clogged emitter or burst line.';

  @override
  String get fcWhyClogLeakCheck =>
      'Walk the line to inspect valves, filters, emitters, and pressure gauges.';

  @override
  String get fcWhyNutrientDefWhy =>
      'Applied nutrients are below crop demand for the current growth stage.';

  @override
  String get fcWhyNutrientDefCheck =>
      'Review recent fertilizer logs and confirm the next planned application.';

  @override
  String get fcWhyDataIncWhy =>
      'Missing readings prevent reliable daily water, climate, or yield calculations.';

  @override
  String get fcWhyDataIncCheck =>
      'Log the missing field readings or check whether the station sensor is offline.';

  @override
  String get fdHubTitle => '60-Second Field Drills';

  @override
  String get fdHubSubtitle =>
      'Short offline safety & SOP refreshers — advisory only';

  @override
  String fdBadgesEarnedCount(int earned, int total) {
    return '$earned / $total Badges Earned';
  }

  @override
  String get fdProfileTileTitle => 'Field Drills';

  @override
  String get fdProfileTileSubtitle =>
      '60-second offline refreshers & skill badges';

  @override
  String fdProfileBadgeCount(int earned, int total) {
    return '$earned / $total badges';
  }

  @override
  String get fdCareGuideCta => 'Try a 60s Field Drill';

  @override
  String get fdDurationTag => '~60s';

  @override
  String get fdBadgeEarned => 'Badge Earned';

  @override
  String get fdNotStarted => 'Not started';

  @override
  String fdBestScore(int score, int total) {
    return 'Best: $score/$total';
  }

  @override
  String get fdStartButton => 'Start';

  @override
  String get fdPracticeAgainButton => 'Practice Again';

  @override
  String fdQuestionProgress(int current, int total) {
    return '$current / $total';
  }

  @override
  String get fdFeedbackCorrect => 'Right on!';

  @override
  String get fdFeedbackReview => 'Good check — here is why:';

  @override
  String get fdNextButton => 'Next';

  @override
  String get fdFinishButton => 'See Result';

  @override
  String get fdResultTitlePassed => 'Skill Badge Earned!';

  @override
  String get fdResultTitleRetry => 'Good Effort — Keep Practicing';

  @override
  String fdResultScore(int score, int total) {
    return 'Score: $score / $total';
  }

  @override
  String get fdResultPassedBody =>
      'You scored 3/3 and earned this local skill badge.';

  @override
  String get fdResultRetryBody =>
      'Score 3/3 to earn the badge. Review the steps and try again anytime.';

  @override
  String get fdTryAgainButton => 'Try Again';

  @override
  String get fdDoneButton => 'Done';

  @override
  String get fdOpenCareGuideButton => 'Open Care Guide';

  @override
  String get fdDomainCrop => 'Crops';

  @override
  String get fdDomainLivestock => 'Livestock';

  @override
  String get fdDomainAqua => 'Aquaculture';

  @override
  String get fdDomainRecords => 'Field Records';

  @override
  String get fdD1Title => 'Safe Spraying & PHI';

  @override
  String get fdD1Badge => 'Safe Sprayer';

  @override
  String get fdD1Q1 =>
      'Before opening a crop spray bottle, what is the first safety check?';

  @override
  String get fdD1Q1A =>
      'Put on full PPE: gloves, mask/respirator, goggles, and boots.';

  @override
  String get fdD1Q1B =>
      'Mix the concentrate directly with bare hands to feel thickness.';

  @override
  String get fdD1Q1C => 'Wait until after spraying to put on a mask.';

  @override
  String get fdD1Q1Why =>
      'Concentrated spray products absorb fastest through skin and eyes during mixing.';

  @override
  String get fdD1Q2 => 'When should you hold off on spraying a crop zone?';

  @override
  String get fdD1Q2A => 'Early morning when leaves are dry and wind is calm.';

  @override
  String get fdD1Q2B => 'During strong wind or right before heavy rain.';

  @override
  String get fdD1Q2C => 'When the knapsack tank is half full.';

  @override
  String get fdD1Q2Why =>
      'Wind carries drift onto neighboring blocks, and rain washes product off before it works.';

  @override
  String get fdD1Q3 =>
      'What does an active PHI (Pre-Harvest Interval) hold mean?';

  @override
  String get fdD1Q3A => 'Spray the block one more time before picking.';

  @override
  String get fdD1Q3B =>
      'Wait until the PHI release date passes before harvesting.';

  @override
  String get fdD1Q3C =>
      'Mix harvested crates from held and cleared zones together.';

  @override
  String get fdD1Q3Why =>
      'PHI gives treatment residues time to break down so harvested produce stays safe.';

  @override
  String get fdD2Title => 'Smart Livestock Feeding';

  @override
  String get fdD2Badge => 'Smart Feeder';

  @override
  String get fdD2Q1 =>
      'In what order should ruminants receive forage and concentrate?';

  @override
  String get fdD2Q1A => 'Offer forage before concentrate.';

  @override
  String get fdD2Q1B => 'Dump concentrate on top of wet leftover feed.';

  @override
  String get fdD2Q1C => 'Skip forage completely when animals look hungry.';

  @override
  String get fdD2Q1Why =>
      'Forage first buffers rumen pH and prevents digestive upset from sudden concentrate.';

  @override
  String get fdD2Q2 =>
      'Before pouring fresh feed into a trough, what must you check?';

  @override
  String get fdD2Q2A =>
      'That yesterday\'s sour or moldy leftovers are cleared and clean water is full.';

  @override
  String get fdD2Q2B =>
      'That the trough is completely dry of drinking water nearby.';

  @override
  String get fdD2Q2C => 'That no other pen has been fed yet.';

  @override
  String get fdD2Q2Why =>
      'Moldy leftovers spoil fresh feed and low water immediately cuts feed intake.';

  @override
  String get fdD2Q3 =>
      'More than 20% of the prior meal is still in the trough. What should you do?';

  @override
  String get fdD2Q3A => 'Pile double the usual ration on top.';

  @override
  String get fdD2Q3B =>
      'Note the leftover feed and check water, heat, and herd appetite.';

  @override
  String get fdD2Q3C => 'Log 0 kg fed without checking the pen.';

  @override
  String get fdD2Q3Why =>
      'Sudden >20% refusals are an early signal of heat stress, water trouble, or health stress.';

  @override
  String get fdD3Title => 'Heat Stress & Withdrawal Safety';

  @override
  String get fdD3Badge => 'Herd Protector';

  @override
  String get fdD3Q1 =>
      'Which sign is an early cue of heat stress in cattle or goats?';

  @override
  String get fdD3Q1A => 'Calm chewing while resting in shade.';

  @override
  String get fdD3Q1B => 'Rapid open-mouth panting and crowding near water.';

  @override
  String get fdD3Q1C => 'Steady weight gain after morning feeding.';

  @override
  String get fdD3Q1Why =>
      'Rapid panting and bunching near drinkers show heat load before severe exhaustion sets in.';

  @override
  String get fdD3Q2 =>
      'A herd\'s appetite drops suddenly on a hot afternoon. What is the first check?';

  @override
  String get fdD3Q2A => 'Move the whole herd across the farm at midday.';

  @override
  String get fdD3Q2B =>
      'Check shade, airflow, and cool clean drinking water access.';

  @override
  String get fdD3Q2C => 'Remove drinking water until evening.';

  @override
  String get fdD3Q2Why =>
      'Immediate shade, ventilation, and cool water relieve heat load without extra handling stress.';

  @override
  String get fdD3Q3 =>
      'Why are milk, eggs, or live sales blocked during an active withdrawal period?';

  @override
  String get fdD3Q3A =>
      'Medicine residues need time to clear so food products remain safe.';

  @override
  String get fdD3Q3B => 'To save transport fuel for the week.';

  @override
  String get fdD3Q3C => 'Because the scale cannot weigh treated animals.';

  @override
  String get fdD3Q3Why =>
      'Withdrawal windows protect consumers and keep farm lots compliant.';

  @override
  String get fdD4Title => 'Oil Palm Ripeness & Loose Fruit';

  @override
  String get fdD4Badge => 'Palm Grader';

  @override
  String get fdD4Q1 => 'Which FFB fraction is optimal for oil palm harvesting?';

  @override
  String get fdD4Q1A => 'Fraksi 00 (all black, zero loose fruits).';

  @override
  String get fdD4Q1B =>
      'Fraksi 2–3 (bright orange-red with 10–50% outer fruit detached).';

  @override
  String get fdD4Q1C => 'Fraksi 5 (rotten, >75% detached).';

  @override
  String get fdD4Q1Why =>
      'Fraksi 2–3 gives peak oil extraction without high free fatty acids.';

  @override
  String get fdD4Q2 =>
      'After cutting a ripe bunch, what must happen to the loose fruits (brondolan)?';

  @override
  String get fdD4Q2A => 'Leave them in the frond stack so they decompose.';

  @override
  String get fdD4Q2B =>
      'Collect every brondolan from the circle and frond piles.';

  @override
  String get fdD4Q2C => 'Only collect brondolan on Fridays.';

  @override
  String get fdD4Q2Why =>
      'Brondolan carries the highest oil content; leaving it behind is direct yield loss.';

  @override
  String get fdD4Q3 =>
      'Before loading harvested bunches from a palm block, what should you confirm?';

  @override
  String get fdD4Q3A => 'That no active PHI hold applies to the block or zone.';

  @override
  String get fdD4Q3B => 'That the stalk is left at least 15 cm long.';

  @override
  String get fdD4Q3C =>
      'That unripe Fraksi 00 bunches are added to fill the truck.';

  @override
  String get fdD4Q3Why =>
      'PHI clearance ensures treated blocks are never mixed into mill deliveries.';

  @override
  String get fdD5Title => 'Pond Water & Fish/Shrimp Stress';

  @override
  String get fdD5Badge => 'Pond Steward';

  @override
  String get fdD5Q1 =>
      'When is the best time to sample pond Dissolved Oxygen (DO) for daily low?';

  @override
  String get fdD5Q1A => 'Early morning before sunrise or just at dawn.';

  @override
  String get fdD5Q1B => 'Mid-afternoon in bright sunlight.';

  @override
  String get fdD5Q1C => 'Only after heavy feeding at noon.';

  @override
  String get fdD5Q1Why =>
      'Algae and pond life consume oxygen all night, making dawn DO the critical safety check.';

  @override
  String get fdD5Q2 =>
      'Fish are gasping at the surface at dawn. What should you check first?';

  @override
  String get fdD5Q2A => 'Pour double feed to distract them.';

  @override
  String get fdD5Q2B =>
      'Verify aerators are running, pause feed, and measure DO.';

  @override
  String get fdD5Q2C => 'Enter 0 for DO because you did not bring the meter.';

  @override
  String get fdD5Q2Why =>
      'Surface piping signals low DO; running aerators and pausing feed prevents further oxygen drop.';

  @override
  String get fdD5Q3 =>
      'Pond water turns very dark green with surface scum or suddenly reddish-rust. What does this warn?';

  @override
  String get fdD5Q3A => 'Plankton is perfectly balanced for extra stocking.';

  @override
  String get fdD5Q3B =>
      'Heavy bloom or bloom crash risking night DO drop and NH3 stress.';

  @override
  String get fdD5Q3C => 'Water temperature is frozen.';

  @override
  String get fdD5Q3Why =>
      'Over-dense or crashing blooms destabilize DO and ammonia quickly.';

  @override
  String get fdD6Title => 'Honest Field Records (Zero vs. Missing)';

  @override
  String get fdD6Badge => 'Data Steward';

  @override
  String get fdD6Q1 =>
      'You did not measure pond ammonia (NH3) today because the kit ran out. What should you record?';

  @override
  String get fdD6Q1A => 'Leave it marked Missing (blank), never type 0.';

  @override
  String get fdD6Q1B => 'Type 0 so the form looks complete.';

  @override
  String get fdD6Q1C => 'Copy yesterday\'s number without measuring.';

  @override
  String get fdD6Q1Why =>
      '0 means measured zero ammonia; Missing tells the farm system no test was done.';

  @override
  String get fdD6Q2 =>
      'Why must treatment and spray dates be logged on the actual day they happened?';

  @override
  String get fdD6Q2A =>
      'So PHI and withdrawal holds calculate accurately without retroactive conflicts.';

  @override
  String get fdD6Q2B => 'Because offline phones cannot save dates.';

  @override
  String get fdD6Q2C => 'To make the chart look prettier.';

  @override
  String get fdD6Q2Why =>
      'Accurate dates prevent accidental harvests inside an active safety hold.';

  @override
  String get fdD6Q3 =>
      'You save a field log while offline with zero signal. What should you do?';

  @override
  String get fdD6Q3A =>
      'Delete it and re-enter it three times when signal returns.';

  @override
  String get fdD6Q3B =>
      'Leave it in the offline queue — it syncs safely once with its idempotency key.';

  @override
  String get fdD6Q3C => 'Turn off the phone immediately.';

  @override
  String get fdD6Q3Why =>
      'Queued records carry a unique key so syncing later never creates duplicates.';

  @override
  String get draftRestored => 'Draft restored';

  @override
  String get draftClear => 'Clear';

  @override
  String get waterAdviceTitle => 'Water advice';

  @override
  String get waterAdviceMoisture => 'Soil moisture';

  @override
  String get waterAdviceRecommended => 'Recommended irrigation';

  @override
  String get waterAdviceRunTime => 'Estimated run time';

  @override
  String waterAdviceMinutes(String minutes) {
    return '$minutes min';
  }

  @override
  String waterAdviceMoistureDate(String date) {
    return 'Moisture from $date';
  }

  @override
  String waterAdviceCalculated(String date) {
    return 'Calculated for $date';
  }

  @override
  String get waterAdviceNotCalculated => 'Not calculated yet';

  @override
  String get waterSourceMeasured => 'Measured';

  @override
  String get waterSourceImported => 'Imported';

  @override
  String get waterSourceEstimated => 'Estimated';

  @override
  String get waterSourceCarried => 'Carried forward';

  @override
  String get waterSourceMissing => 'Not recorded';

  @override
  String stillMissingAllZones(int count) {
    return 'Show all $count zones';
  }

  @override
  String stillMissingAllHerds(int count) {
    return 'Show all $count herds';
  }

  @override
  String get stillMissingTitle => 'Still missing today';

  @override
  String get stillMissingNone => 'Nothing is missing today.';

  @override
  String get stillMissingReading => 'No reading yet today';

  @override
  String get stillMissingFeeding => 'No feeding recorded today';

  @override
  String get sentTodayTitle => 'Sent today';

  @override
  String get sentTodayEmpty =>
      'Nothing has been confirmed by the server today.';

  @override
  String get sentSynced => 'Synced';

  @override
  String get syncItemAquaReading => 'Water quality reading';

  @override
  String get syncItemAquaPrepLog => 'Pond preparation log';

  @override
  String get syncItemAquaEvent => 'Aquaculture event';

  @override
  String get aquaTabPrep => 'Prep';

  @override
  String get aquaTabHealth => 'Health';

  @override
  String get aquaHealthHint =>
      'Observational, non-diagnostic records saved offline until synced. Positive withdrawal days hold cohort harvests.';

  @override
  String get aquaHealthCohort => 'Cohort (optional)';

  @override
  String get aquaHealthNone => 'None';

  @override
  String get aquaHealthVisitor => 'Visitor name';

  @override
  String get aquaHealthVisitType => 'Visit type';

  @override
  String get aquaHealthWithdrawalDays => 'Withdrawal days (optional)';

  @override
  String get aquaHealthObservations => 'Observations';

  @override
  String get aquaHealthNotes => 'Non-diagnostic notes';

  @override
  String get aquaHealthActions => 'Recommended actions';

  @override
  String get aquaHealthSave => 'Save health visit';

  @override
  String get aquaHealthSaved => 'Health visit queued.';

  @override
  String get aquaHealthRoutineCheck => 'Routine check';

  @override
  String get aquaHealthMortality => 'Mortality investigation';

  @override
  String get aquaHealthWaterIncident => 'Water incident';

  @override
  String get aquaHealthTreatmentFollowup => 'Treatment follow-up';

  @override
  String get aquaHealthBiosecurity => 'Biosecurity';

  @override
  String get aquaHealthOther => 'Other';

  @override
  String get aquaPrepHint =>
      'Saved offline until synced. Blank quantities stay missing (never zero).';

  @override
  String get aquaPrepActivity => 'Activity';

  @override
  String get aquaPrepPreviousCohort => 'Previous cohort (optional)';

  @override
  String get aquaPrepNextCohort => 'Next cohort (optional)';

  @override
  String get aquaPrepNoneCohort => 'None';

  @override
  String get aquaPrepQuantity => 'Quantity';

  @override
  String get aquaPrepUom => 'Unit (e.g. kg, L)';

  @override
  String get aquaPrepExchangePct => 'Water exchange (%)';

  @override
  String get aquaPrepExchangePctInvalid =>
      'Water exchange must be between 0 and 100%.';

  @override
  String get aquaPrepDrying => 'Drying';

  @override
  String get aquaPrepLiming => 'Liming';

  @override
  String get aquaPrepWaterExchange => 'Water exchange';

  @override
  String get aquaPrepFertilizing => 'Fertilizing';

  @override
  String get aquaPrepDisinfection => 'Disinfection';

  @override
  String get aquaPrepOther => 'Other';

  @override
  String get vaccinationSelectAll => 'Select all';

  @override
  String get vaccinationClearSelection => 'Clear selection';

  @override
  String vaccinationSelectedCount(int count) {
    return '$count selected';
  }

  @override
  String vaccinationShortfallBadge(String count) {
    return 'Stock shortfall: $count doses';
  }

  @override
  String vaccinationDemandBadge(String count) {
    return 'Next 30 days: $count doses needed';
  }

  @override
  String get uiLoading => 'Loading...';

  @override
  String get alertDetailTitle => 'Alert Detail';

  @override
  String alertDetailFirstSeen(String date) {
    return 'First seen: $date';
  }

  @override
  String get alertDetailHistoryTitle => 'Status History';

  @override
  String get alertDetailHistoryEmpty => 'No status transitions recorded yet.';

  @override
  String get alertDetailHistoryOffline =>
      'Status history requires a live connection.';

  @override
  String get alertDetailHistoryError =>
      'Could not load status history right now.';

  @override
  String get alertDetailHistoryInitial => 'Opened';

  @override
  String get alertDetailMapTapHint => 'Tap to open farm map';

  @override
  String get alertDetailMapFallback =>
      'Map preview unavailable offline — tap to open map.';

  @override
  String get alertDetailCreateWorkOrder => 'Create work order';

  @override
  String get alertDetailViewDetails => 'View details';

  @override
  String get supervisorToolsTitle => 'Supervisor Tools';

  @override
  String get supervisorToolsCreateWorkOrder => 'New work order';

  @override
  String get supervisorToolsSoilTest => 'Soil test';

  @override
  String get supervisorToolsLineAttributes => 'Line attributes';

  @override
  String get supervisorToolsPowerLimits => 'Power limits';

  @override
  String get supervisorToolsMaterialRequest => 'Request material';

  @override
  String get supervisorToolsInternalTransfer => 'Internal transfer';

  @override
  String get supervisorToolsRoleRequired =>
      'Supervisor role or higher is required.';

  @override
  String get managerToolsRoleRequired => 'Manager role or higher is required.';

  @override
  String get versionedEffectiveNote =>
      'Versioned effective-dated record — does not alter past runs.';

  @override
  String get woCreateTitle => 'Create Work Order';

  @override
  String get woCreateTitleLabel => 'Title';

  @override
  String get woCreateTitleRequired => 'Enter a work order title.';

  @override
  String get woCreateDescriptionLabel => 'Description (optional)';

  @override
  String get woCreatePriorityLabel => 'Priority';

  @override
  String get woCreatePriorityLow => 'Low';

  @override
  String get woCreatePriorityNormal => 'Normal';

  @override
  String get woCreatePriorityHigh => 'High';

  @override
  String get woCreateDueDateLabel => 'Due date (optional)';

  @override
  String get woCreateAssigneeLabel => 'Assignee (optional)';

  @override
  String get woCreateAssigneeUnassigned => 'Unassigned';

  @override
  String get woCreateTargetTypeLabel => 'Target type (optional)';

  @override
  String get woCreateTargetNone => 'No target';

  @override
  String get woCreateTargetZone => 'Zone';

  @override
  String get woCreateTargetEquipment => 'Equipment';

  @override
  String get woCreateTargetGroup => 'Livestock group';

  @override
  String get woCreateTargetLabel => 'Target';

  @override
  String get woCreateChecklistTitle => 'Checklist';

  @override
  String get woCreateChecklistAdd => 'Add item';

  @override
  String get woCreateChecklistHint => 'Checklist step';

  @override
  String workWatchOut(String hint) {
    return 'Watch out: $hint';
  }

  @override
  String get woCreateChecklistWatchOut => 'Common mistake to avoid (optional)';

  @override
  String get woCreateChecklistRequired => 'Required';

  @override
  String get woCreateSubmit => 'Save work order';

  @override
  String get woCreateDraftRestored => 'Unsaved draft restored.';

  @override
  String get soilTestTitle => 'Soil Test';

  @override
  String get soilTestZoneLabel => 'Zone';

  @override
  String get soilTestDateLabel => 'Sample date';

  @override
  String get soilTestDepthLabel => 'Sample depth';

  @override
  String get soilTestBulkDensityLabel => 'Bulk density';

  @override
  String get soilTestEcLabel => 'Soil EC_e';

  @override
  String get soilTestUnitLabel => 'Nutrient input unit';

  @override
  String get soilTestUnitKgHa => 'kg/ha';

  @override
  String get soilTestUnitMgKg => 'mg/kg';

  @override
  String get soilTestBasisLabel => 'P / K basis';

  @override
  String get soilTestBasisElemental => 'Elemental (P, K)';

  @override
  String get soilTestBasisOxide => 'Oxide (P2O5, K2O)';

  @override
  String get soilTestNLabel => 'Available N';

  @override
  String get soilTestPLabel => 'Available P';

  @override
  String get soilTestKLabel => 'Available K';

  @override
  String get soilTestOrganicNLabel => 'Organic N';

  @override
  String get soilTestSourceLabel => 'Source';

  @override
  String get soilTestQualityLabel => 'Quality';

  @override
  String get soilTestNotesLabel => 'Lab notes (optional)';

  @override
  String get soilTestBlankError =>
      'Enter at least one measurement (EC_e, N, P, or K).';

  @override
  String get soilTestMgKgMetaRequired =>
      'Depth and bulk density are required for mg/kg.';

  @override
  String get soilTestSubmit => 'Save soil test';

  @override
  String get soilTestSaved => 'Soil test queued for sync.';

  @override
  String get lineAttrTitle => 'Irrigation Line Attributes';

  @override
  String get lineAttrLineLabel => 'Irrigation line';

  @override
  String get lineAttrEffectiveDateLabel => 'Effective from';

  @override
  String get lineAttrMethodLabel => 'Irrigation method';

  @override
  String get lineAttrMethodDrip => 'Drip';

  @override
  String get lineAttrMethodMicroSprinkler => 'Micro-sprinkler';

  @override
  String get lineAttrMethodSprinkler => 'Sprinkler';

  @override
  String get lineAttrMethodFurrow => 'Furrow';

  @override
  String get lineAttrMethodFlood => 'Flood';

  @override
  String get lineAttrWettedFractionLabel => 'Wetted fraction (0.001–1)';

  @override
  String get lineAttrWaterEcLabel => 'Water EC_w';

  @override
  String get lineAttrPressureLabel => 'Nominal pressure';

  @override
  String get lineAttrNotesLabel => 'Notes (optional)';

  @override
  String get lineAttrWettedInvalid =>
      'Wetted fraction must be between 0.001 and 1.';

  @override
  String get lineAttrSubmit => 'Save line attributes';

  @override
  String get lineAttrNoLines => 'No irrigation lines loaded.';

  @override
  String get powerLimitTitle => 'Power Limits';

  @override
  String get powerLimitModeSupply => 'Supply limit';

  @override
  String get powerLimitModePump => 'Pump load';

  @override
  String get powerLimitSupplyLabel => 'Power supply';

  @override
  String get powerLimitPumpLabel => 'Pump';

  @override
  String get powerLimitEffectiveDateLabel => 'Effective from';

  @override
  String get powerLimitMaxKwLabel => 'Max power limit';

  @override
  String get powerLimitRatedKwLabel => 'Rated pump power';

  @override
  String get powerLimitKwRequired => 'Enter a positive kW value.';

  @override
  String get powerLimitSubmit => 'Save power record';

  @override
  String get powerLimitNoSupplies => 'No power supplies loaded.';

  @override
  String get powerLimitNoPumps => 'No pumps loaded.';

  @override
  String get powerLimitOfflineHint =>
      'Connect once to load power supplies and pumps.';

  @override
  String get matReqTitle => 'Request Material';

  @override
  String get matReqItemLabel => 'Warehouse item';

  @override
  String get matReqQuantityLabel => 'Requested quantity';

  @override
  String get matReqQuantityRequired => 'Enter a quantity greater than 0.';

  @override
  String get matReqRefTypeLabel => 'For';

  @override
  String get matReqRefIdLabel => 'Target';

  @override
  String get matReqNeededByLabel => 'Needed by (optional)';

  @override
  String get matReqSubmit => 'Submit reservation';

  @override
  String get matReqSaved => 'Material reservation queued for sync.';

  @override
  String get transferTitle => 'Internal Transfer';

  @override
  String get transferDateLabel => 'Transfer date';

  @override
  String get transferOriginLabel => 'From enterprise';

  @override
  String get transferDestLabel => 'To enterprise';

  @override
  String get transferKindLabel => 'Transfer kind';

  @override
  String get transferKindResidueToFeed => 'Residue to feed';

  @override
  String get transferKindManureToSoil => 'Manure to soil';

  @override
  String get transferKindByproductToFeed => 'Byproduct to feed';

  @override
  String get transferKindSharedResource => 'Shared resource';

  @override
  String get transferKindOther => 'Other';

  @override
  String get transferDomainCrop => 'Crop';

  @override
  String get transferDomainHorticulture => 'Horticulture';

  @override
  String get transferDomainLivestock => 'Livestock';

  @override
  String get transferDomainPostProduction => 'Post-production';

  @override
  String get transferDomainInventory => 'Inventory';

  @override
  String get transferItemLabel => 'Item label';

  @override
  String get transferItemRequired => 'Enter an item label.';

  @override
  String get transferQuantityLabel => 'Quantity';

  @override
  String get transferQuantityRequired => 'Enter a quantity greater than 0.';

  @override
  String get transferUomLabel => 'Unit (e.g. kg, L, bag)';

  @override
  String get transferUomRequired => 'Enter a unit.';

  @override
  String get transferUnitCostLabel => 'Unit cost (optional)';

  @override
  String get transferNotesLabel => 'Notes (optional)';

  @override
  String get transferSubmit => 'Save transfer';

  @override
  String get transferSaved => 'Internal transfer queued for sync.';

  @override
  String get syncItemWorkOrderCreate => 'New work order';

  @override
  String get syncItemSoilTest => 'Soil test';

  @override
  String get syncItemLineAttribute => 'Line attributes';

  @override
  String get syncItemPowerLimit => 'Power supply limit';

  @override
  String get syncItemPowerLoad => 'Pump power load';

  @override
  String get syncItemReservation => 'Material reservation';

  @override
  String get syncItemInternalTransfer => 'Internal transfer';

  @override
  String get fieldMissingDash => '—';

  @override
  String get fieldPickDate => 'Select date';

  @override
  String get fieldClear => 'Clear';

  @override
  String get passportTitle => 'Asset Passport';

  @override
  String get passportViewAction => 'View Asset Passport';

  @override
  String get passportClear => 'Clear';

  @override
  String passportHoldsActive(int count) {
    return '$count active hold(s)';
  }

  @override
  String get passportHoldsTitle => 'Active Holds & Compliance';

  @override
  String get passportHoldsNone => 'No active holds or compliance conflicts.';

  @override
  String get passportHoldPhi => 'Pre-harvest interval (PHI)';

  @override
  String get passportHoldPhiConflict => 'PHI harvest conflict';

  @override
  String get passportHoldRetroPhi => 'Retroactive PHI hold';

  @override
  String get passportHoldWithdrawal => 'Withdrawal hold active';

  @override
  String get passportHoldQuarantine => 'Quarantine hold';

  @override
  String get passportHoldQa => 'Quality assurance hold';

  @override
  String get passportCurveTitle => 'Yield & Growth Curve';

  @override
  String get passportCurveEmpty => 'Not enough data points yet (—).';

  @override
  String get passportCostTitle => 'Accumulated Cost Rollup';

  @override
  String get passportUnitCost => 'Unit cost';

  @override
  String get passportTotalCost => 'Total accumulated cost';

  @override
  String get passportBreakeven => 'Break-even price';

  @override
  String get passportLotsTitle => 'Linked Traceability Lots';

  @override
  String get passportLotsEmpty => 'No linked traceability lots.';

  @override
  String get passportLineageTitle => 'Lineage & Hierarchy';

  @override
  String get passportEventsTitle => 'Recent Lifecycle Events';

  @override
  String get motherPregnant => 'Pregnant';

  @override
  String get motherLactating => 'Lactating';

  @override
  String get motherDry => 'Dry';

  @override
  String get motherMatedUnchecked => 'Mated, not checked';

  @override
  String get passportNewbornsTitle => 'Newborns';

  @override
  String passportNewbornAge(String days, String date) {
    return '$days days old, born $date';
  }

  @override
  String careCueHeatCheck(String tag, String date) {
    return '$tag: heat check due $date. Watch for signs of heat.';
  }

  @override
  String careCueBirthDue(String tag, String date) {
    return '$tag: birth expected $date. Check on the dam often.';
  }

  @override
  String careCueDryOff(String tag, String date) {
    return '$tag: dry-off due $date.';
  }

  @override
  String careCueWeaning(String tag, String date) {
    return '$tag: weaning due $date.';
  }

  @override
  String careCueRebreed(String tag, String date) {
    return '$tag: can be bred again from $date. Check with your supervisor.';
  }

  @override
  String get passportOfflineNotice =>
      'Offline mode: showing cached local details only.';

  @override
  String get passportUnavailable => 'Asset passport unavailable offline.';

  @override
  String get passportTypeBlock => 'Block';

  @override
  String get passportTypeZone => 'Zone';

  @override
  String get passportTypeAnimal => 'Animal';

  @override
  String get passportTypeHerd => 'Herd';

  @override
  String get passportTypeWaterUnit => 'Water Unit';

  @override
  String get briefingCopy => 'Copy Briefing';

  @override
  String get briefingCopied => 'Briefing copied.';

  @override
  String get briefingCopyFailed => 'Could not copy briefing';

  @override
  String get briefingTitle => 'Morning Briefing';

  @override
  String briefingZones(String count) {
    return 'Zones: $count';
  }

  @override
  String briefingWater(String count) {
    return 'Zones needing water/attention: $count';
  }

  @override
  String briefingOpenAlerts(String count) {
    return 'Open alerts: $count';
  }

  @override
  String get briefingAlertsHeading => 'Open Alerts';

  @override
  String get briefingAlertsUnavailable => 'Alert list unavailable.';

  @override
  String get briefingNoAlerts => 'All clear — no open alerts.';

  @override
  String get briefingAllClear =>
      'All clear — no open alerts or stressed zones.';

  @override
  String get briefingZonesHeading => 'Zones Needing Attention / Irrigation';

  @override
  String briefingZoneLine(String zone, String recommended, String moisture) {
    return '$zone: recommended $recommended, moisture $moisture';
  }

  @override
  String get briefingPlansHeading => 'Pending Irrigation Approvals';

  @override
  String get briefingOverdueHeading => 'Overdue Work Orders';

  @override
  String briefingOverdueLine(String title, String date, String priority) {
    String _temp0 = intl.Intl.selectLogic(priority, {
      'high': 'High',
      'low': 'Low',
      'other': 'Normal',
    });
    return '$title: due $date, priority $_temp0';
  }

  @override
  String get briefingFeedHeading => 'Unsettled Feed Shortfalls';

  @override
  String get briefingHandoverHeading => 'Latest Shift Handover';

  @override
  String get briefingUnavailable => 'Unavailable';

  @override
  String get briefingMissingHeading => 'Missing Data';

  @override
  String briefingMissingMoisture(String count, String zones) {
    return 'Zones missing soil-water reading ($count): $zones';
  }

  @override
  String briefingMissingReading(String count, String zones) {
    return 'No reading yet today ($count): $zones';
  }

  @override
  String briefingMissingFeeding(String count, String herds) {
    return 'No feeding recorded today ($count): $herds';
  }

  @override
  String get briefingFooter =>
      'Advisory summary from Bumi Agropastura — verify in field before acting.';

  @override
  String get briefingSeverityCritical => 'Critical';

  @override
  String get briefingSeverityWarning => 'Warning';

  @override
  String get briefingSeverityInfo => 'Info';

  @override
  String briefingPlanLine(
    String zone,
    String date,
    String depth,
    String status,
  ) {
    return '$zone: $date, $depth, $status';
  }

  @override
  String get briefingPlanStatusSuggested => 'Suggested';

  @override
  String get briefingPlanStatusPending => 'Pending approval';

  @override
  String briefingFeedLine(String name, String requested, String issued) {
    return '$name: requested $requested, issued $issued';
  }

  @override
  String get briefingShiftMorning => 'Morning';

  @override
  String get briefingShiftAfternoon => 'Afternoon';

  @override
  String get briefingShiftNight => 'Night';

  @override
  String get briefingShiftDaily => 'Daily';

  @override
  String get briefingDomainAll => 'All areas';

  @override
  String get briefingDomainCrop => 'Crops';

  @override
  String get briefingDomainLivestock => 'Livestock';

  @override
  String get briefingDomainAquaculture => 'Aquaculture';

  @override
  String get briefingDomainWater => 'Water';

  @override
  String get briefingDomainInventory => 'Inventory';

  @override
  String get briefingDomainEquipment => 'Equipment';

  @override
  String get briefingDomainFieldOps => 'Field operations';

  @override
  String get briefingUnnamed => 'Unnamed';

  @override
  String get loginMethodEmail => 'Email';

  @override
  String get loginMethodPhone => 'Phone (SMS)';

  @override
  String get loginPhoneLabel => 'Phone number';

  @override
  String get loginPhoneHint =>
      'Start with the country code, for example +62812…';

  @override
  String get loginSendCode => 'Send code';

  @override
  String get loginCodeLabel => '6-digit code';

  @override
  String get loginCodeSent =>
      'If this number has an account, a code is on its way by SMS.';

  @override
  String get loginVerifyCode => 'Verify and sign in';

  @override
  String get loginResend => 'Send again';

  @override
  String loginResendIn(int seconds) {
    return 'Send again in $seconds s';
  }

  @override
  String get loginChangeNumber => 'Change number';

  @override
  String get loginPhoneInvalid => 'Check the phone number.';

  @override
  String get loginCodeInvalid => 'That code is wrong or has expired.';

  @override
  String get loginCodeTooMany =>
      'Too many tries. Wait 15 minutes, then try again.';

  @override
  String get loginSmsUnavailable => 'SMS sign-in is not set up on this server.';

  @override
  String get profileDisplayName => 'Display name';

  @override
  String get profileNameEdit => 'Edit display name';

  @override
  String get profileNameOffline =>
      'Connect to the internet to change your name.';

  @override
  String get profileNameEmpty => 'Not set';

  @override
  String get profileNameInvalid => 'Enter 1 to 80 characters.';

  @override
  String get profileNameSaved => 'Display name saved.';

  @override
  String get fcPostHarvestSectionTitle => 'Post-harvest guides';

  @override
  String get fcPostHarvestSopsLabel => 'How-to steps';

  @override
  String get fcPostHarvestVisualLabel => 'What to look for';

  @override
  String get fcSopCocoaTitle => 'Cocoa fermentation';

  @override
  String get fcSopCocoaStep1 =>
      'Use ripe, healthy pods and remove placenta and spoiled beans.';

  @override
  String get fcSopCocoaStep2 =>
      'Fill a clean box with drain holes and cover it.';

  @override
  String get fcSopCocoaStep3 =>
      'Turn the whole mass on the farm\'s schedule, moving outside beans to the middle.';

  @override
  String get fcSopCocoaStep4 =>
      'Check by cutting sample beans, then dry at once.';

  @override
  String get fcSopCocoaWatchOut =>
      'Do not mix beans from different days in one box.';

  @override
  String get fcSopCoffeeTitle => 'Coffee fermentation';

  @override
  String get fcSopCoffeeStep1 => 'Sort out unripe and floating cherries.';

  @override
  String get fcSopCoffeeStep2 => 'Pulp on the day of picking.';

  @override
  String get fcSopCoffeeStep3 =>
      'Ferment in clean water or a clean tank until the slippery layer rubs off.';

  @override
  String get fcSopCoffeeStep4 => 'Wash well and dry in a thin layer.';

  @override
  String get fcSopCoffeeWatchOut =>
      'Do not leave it overnight unchecked; too long gives a sour taste.';

  @override
  String get fcSopPaddyTitle => 'Paddy drying';

  @override
  String get fcSopPaddyStep1 => 'Thresh soon after cutting.';

  @override
  String get fcSopPaddyStep2 => 'Spread evenly on a clean mat or floor.';

  @override
  String get fcSopPaddyStep3 => 'Stir often and cover before rain.';

  @override
  String get fcSopPaddyStep4 =>
      'Measure several samples with a meter before storing.';

  @override
  String get fcSopPaddyWatchOut =>
      'Do not judge dryness by hand feel alone or store warm grain.';

  @override
  String get fcSopCarcassTitle => 'Carcass chilling';

  @override
  String get fcSopCarcassStep1 =>
      'Wash hands and tools and keep the carcass off the floor.';

  @override
  String get fcSopCarcassStep2 => 'Move it to the chiller without delay.';

  @override
  String get fcSopCarcassStep3 => 'Hang with space between carcasses.';

  @override
  String get fcSopCarcassStep4 =>
      'Record the time and temperature against the farm\'s limit.';

  @override
  String get fcSopCarcassWatchOut =>
      'Do not load warm carcasses against cold ones.';

  @override
  String get fcSopCompostTitle => 'Compost turning';

  @override
  String get fcSopCompostStep1 => 'Measure temperature deep in several places.';

  @override
  String get fcSopCompostStep2 => 'Do the squeeze test for moisture.';

  @override
  String get fcSopCompostStep3 => 'Turn so the outside goes to the middle.';

  @override
  String get fcSopCompostStep4 => 'Record the date, temperature and smell.';

  @override
  String get fcSopCompostWatchOut =>
      'Do not measure only the surface, or call it ready because it looks dark.';

  @override
  String get fcGuideCocoaTitle => 'Cocoa cut test';

  @override
  String get fcGuideCocoaSubtitle =>
      'Visual check after fermentation. Does not replace grading.';

  @override
  String get fcGuideCocoaR1See => 'Slate grey and solid';

  @override
  String get fcGuideCocoaR1Do => 'Under-fermented, tell the supervisor.';

  @override
  String get fcGuideCocoaR2See => 'Mostly violet';

  @override
  String get fcGuideCocoaR2Do => 'Partly fermented, keep checking.';

  @override
  String get fcGuideCocoaR3See => 'Brown with open cracks';

  @override
  String get fcGuideCocoaR3Do => 'Well fermented, go to drying.';

  @override
  String get fcGuideCocoaR4See => 'Very dark with a bad smell';

  @override
  String get fcGuideCocoaR4Do => 'Over-fermented, keep separate.';

  @override
  String get fcGuidePaddyTitle => 'Paddy dryness check';

  @override
  String get fcGuidePaddySubtitle =>
      'Visual check before storage. Confirm with a moisture meter.';

  @override
  String get fcGuidePaddyR1See => 'Green, chalky grain';

  @override
  String get fcGuidePaddyR1Do => 'Not mature, keep separate.';

  @override
  String get fcGuidePaddyR2See => 'Bends or dents when bitten';

  @override
  String get fcGuidePaddyR2Do => 'Still wet, keep drying.';

  @override
  String get fcGuidePaddyR3See => 'Breaks cleanly';

  @override
  String get fcGuidePaddyR3Do => 'May be ready, confirm with a meter.';

  @override
  String get fcGuidePaddyR4See => 'Musty or discoloured';

  @override
  String get fcGuidePaddyR4Do => 'Keep separate, tell the supervisor.';

  @override
  String get fcGuideCarcassTitle => 'Carcass surface check';

  @override
  String get fcGuideCarcassSubtitle =>
      'Visual check only. Does not replace meat inspection.';

  @override
  String get fcGuideCarcassR1See => 'Dry surface, normal smell';

  @override
  String get fcGuideCarcassR1Do => 'Continue and record.';

  @override
  String get fcGuideCarcassR2See => 'Wet or dripping surface';

  @override
  String get fcGuideCarcassR2Do => 'Check spacing and airflow.';

  @override
  String get fcGuideCarcassR3See => 'Dirt or hair visible';

  @override
  String get fcGuideCarcassR3Do => 'Hold, tell the supervisor.';

  @override
  String get fcGuideCarcassR4See => 'Sticky surface, green colour or bad smell';

  @override
  String get fcGuideCarcassR4Do =>
      'Hold, do not sell, call the authorised inspector.';

  @override
  String get fcGuideCompostTitle => 'Compost squeeze test';

  @override
  String get fcGuideCompostSubtitle =>
      'Quick moisture check when turning a pile.';

  @override
  String get fcGuideCompostR1See => 'Crumbles, no moisture';

  @override
  String get fcGuideCompostR1Do => 'Too dry.';

  @override
  String get fcGuideCompostR2See => 'Holds shape with a few drops';

  @override
  String get fcGuideCompostR2Do => 'Suitable.';

  @override
  String get fcGuideCompostR3See => 'Water runs out';

  @override
  String get fcGuideCompostR3Do => 'Too wet, add dry material and turn.';

  @override
  String get fcGuideCompostR4See => 'Rotten or ammonia smell';

  @override
  String get fcGuideCompostR4Do => 'Turn and tell the supervisor.';

  @override
  String get fdPostHarvestSection => 'Post-harvest';

  @override
  String get fdD7Title => 'Cocoa & Coffee Fermentation';

  @override
  String get fdD7Badge => 'Fermentation Pro';

  @override
  String get fdD7Q1 => 'Why turn the cocoa box?';

  @override
  String get fdD7Q1A => 'To dry the beans inside';

  @override
  String get fdD7Q1B => 'So all beans ferment evenly.';

  @override
  String get fdD7Q1C => 'To cool them right away';

  @override
  String get fdD7Q1Why =>
      'Turning moves outer beans to the middle so the whole batch ferments evenly.';

  @override
  String get fdD7Q2 => 'New beans arrive tomorrow?';

  @override
  String get fdD7Q2A => 'Use a separate box.';

  @override
  String get fdD7Q2B => 'Pour them on top of the current batch';

  @override
  String get fdD7Q2C => 'Mix them in while turning';

  @override
  String get fdD7Q2Why =>
      'Mixing beans from different days gives uneven fermentation.';

  @override
  String get fdD7Q3 => 'When is coffee ready to wash?';

  @override
  String get fdD7Q3A => 'As soon as the cherries are pulped';

  @override
  String get fdD7Q3B => 'When the tank smells sour';

  @override
  String get fdD7Q3C => 'When the slippery layer rubs off.';

  @override
  String get fdD7Q3Why =>
      'Wash well once the slippery layer comes off cleanly; waiting too long gives a sour taste.';

  @override
  String get fdD8Title => 'Paddy Drying';

  @override
  String get fdD8Badge => 'Dry Grain Pro';

  @override
  String get fdD8Q1 => 'Rain is coming?';

  @override
  String get fdD8Q1A => 'Cover the grain now.';

  @override
  String get fdD8Q1B => 'Wait until the rain starts';

  @override
  String get fdD8Q1C => 'Spread the grain thinner';

  @override
  String get fdD8Q1Why =>
      'Cover early so wet grain does not spoil or need extra drying.';

  @override
  String get fdD8Q2 => 'How do you confirm dryness?';

  @override
  String get fdD8Q2A => 'Judge by hand feel alone';

  @override
  String get fdD8Q2B => 'Check only the sunny edge';

  @override
  String get fdD8Q2C => 'Meter readings from several samples.';

  @override
  String get fdD8Q2Why =>
      'Several meter readings give a reliable picture before storage.';

  @override
  String get fdD8Q3 => 'Meter not available?';

  @override
  String get fdD8Q3A => 'Enter zero so the form saves';

  @override
  String get fdD8Q3B => 'Record it as not measured; do not guess.';

  @override
  String get fdD8Q3C => 'Estimate the value from feel';

  @override
  String get fdD8Q3Why =>
      'Leave missing measurements blank so nobody mistakes a guess for a real reading.';

  @override
  String get fdD9Title => 'Carcass Chilling';

  @override
  String get fdD9Badge => 'Cold Chain Care';

  @override
  String get fdD9Q1 => 'Where does a warm carcass go?';

  @override
  String get fdD9Q1A => 'Stacked tightly against a cold carcass';

  @override
  String get fdD9Q1B => 'On the floor to cool down first';

  @override
  String get fdD9Q1C => 'In the chiller with space around it.';

  @override
  String get fdD9Q1Why =>
      'Hanging with space around each carcass keeps airflow moving and avoids warming cold meat.';

  @override
  String get fdD9Q2 => 'The temperature is above the farm\'s limit?';

  @override
  String get fdD9Q2A => 'Record it and tell the supervisor now.';

  @override
  String get fdD9Q2B => 'Wait until the next shift to mention it';

  @override
  String get fdD9Q2C => 'Ignore it if the door feels cool';

  @override
  String get fdD9Q2Why =>
      'Report high temperatures promptly so the supervisor can check the chiller against farm rules.';

  @override
  String get fdD9Q3 => 'A carcass smells bad?';

  @override
  String get fdD9Q3A => 'Rinse it and send it for sale';

  @override
  String get fdD9Q3B => 'Hold it and call the authorised inspector.';

  @override
  String get fdD9Q3C => 'Move it to the back of the chiller';

  @override
  String get fdD9Q3Why =>
      'Only an authorised inspector may clear a carcass with an abnormal smell.';

  @override
  String get fdD10Title => 'Compost Turning';

  @override
  String get fdD10Badge => 'Compost Care';

  @override
  String get fdD10Q1 => 'Where do you measure temperature?';

  @override
  String get fdD10Q1A => 'On the top surface only';

  @override
  String get fdD10Q1B => 'Deep, in several places.';

  @override
  String get fdD10Q1C => 'Beside the base of the pile';

  @override
  String get fdD10Q1Why =>
      'The surface cools fastest; deep spots show how the pile is really working.';

  @override
  String get fdD10Q2 => 'Water runs out when squeezed?';

  @override
  String get fdD10Q2A => 'Add dry material and turn.';

  @override
  String get fdD10Q2B => 'Sprinkle more water on top';

  @override
  String get fdD10Q2C => 'Cover tightly and leave alone';

  @override
  String get fdD10Q2Why =>
      'Too much water blocks air and causes bad smells; dry material restores balance.';

  @override
  String get fdD10Q3 => 'The pile looks dark?';

  @override
  String get fdD10Q3A => 'Bag it immediately as finished';

  @override
  String get fdD10Q3B => 'Skip recording temperature and smell';

  @override
  String get fdD10Q3C => 'Still wait for the quality check.';

  @override
  String get fdD10Q3Why =>
      'Dark colour alone does not confirm compost is ready; wait for the farm\'s quality check.';

  @override
  String get fdShareTitle => 'Share my badges with my supervisor';

  @override
  String get fdShareBody =>
      'Off by default. Only earned badges and the last practice date are shared for this farm, never scores. Turn it off to delete them.';

  @override
  String get syncItemDrillSharing => 'Badge sharing setting';

  @override
  String get syncItemDrillBadges => 'Field Drill badges';

  @override
  String get photoConnectOnce => 'Connect once to see this photo.';

  @override
  String photoOpen(int number) {
    return 'Open photo $number';
  }

  @override
  String get photoSent => 'Photos';

  @override
  String get photoUnavailable => 'This photo could not be loaded.';

  @override
  String get reportsTitle => 'Past reports';

  @override
  String get reportsEmpty => 'No reports yet.';

  @override
  String get reportsNothingSaved => 'Connect once to load reports.';

  @override
  String get reportsLoadFailed => 'Could not load reports.';

  @override
  String get reportWaiting => 'Waiting to send';

  @override
  String get reportByYou => 'You';

  @override
  String get reportByOther => 'Another member';

  @override
  String get reportUnknownForm => 'Unknown form';

  @override
  String get mapPinsLayer => 'Tasks & alerts';

  @override
  String mapPinsWithoutPlace(int count) {
    return '$count item(s) have no place on the map';
  }

  @override
  String get mapPinEmpty => 'Nothing is open on this field now.';

  @override
  String get deviceHealthTitle => 'Device health';

  @override
  String get deviceHealthEmpty => 'No devices on this farm.';

  @override
  String get deviceServiceDue => 'Battery service due';

  @override
  String get deviceSilent => 'Not reporting';

  @override
  String get deviceReporting => 'Reporting';

  @override
  String get deviceNeverSeen => 'Never seen';

  @override
  String get deviceSimulated => 'Simulated';

  @override
  String deviceBatteryDays(int days) {
    return 'About $days days left';
  }

  @override
  String get compareFarmsTitle => 'Compare farms';

  @override
  String get compareAlertsPer100Ha => 'Alerts per 100 ha';

  @override
  String get compareWaterStress => 'Zones short of water';

  @override
  String get compareSilentSensors => 'Sensors not reporting';

  @override
  String get compareCompleteness => 'Water data complete';

  @override
  String get compareLoadFailed => 'Could not load the comparison.';

  @override
  String get mapPackTitle => 'Offline map';

  @override
  String mapPackDownload(String size) {
    return 'Download ($size MB)';
  }

  @override
  String mapPackUpdate(String size) {
    return 'Update ($size MB)';
  }

  @override
  String get mapPackDelete => 'Delete offline map';

  @override
  String mapPackSaved(String date) {
    return 'Saved $date';
  }

  @override
  String mapPackMobileData(String size) {
    return 'You are on mobile data. Download $size MB?';
  }

  @override
  String get mapPackFailed => 'Download failed. Your earlier map is unchanged.';

  @override
  String get mapPackNotSetUp => 'Offline maps are not set up for this server.';

  @override
  String get mapPackNoShapes => 'Draw the farm on the web map first.';

  @override
  String get mapPackTooLarge => 'This farm\'s map is too large to download.';

  @override
  String get mapPackUse => 'Use offline map';

  @override
  String get needsCareTodayTitle => 'Needs Care Today';

  @override
  String get needsCareTodayPlanLabel => 'Vet / Supervisor Care Plan';

  @override
  String get needsCareIsolation => 'Isolation required';

  @override
  String needsCareWithdrawalUntil(String date) {
    return 'Withdrawal hold until $date';
  }

  @override
  String get needsCareSeverityMild => 'Mild';

  @override
  String get needsCareSeverityModerate => 'Moderate';

  @override
  String get needsCareSeverityCritical => 'Critical';

  @override
  String get needsCareStatusActive => 'Active';

  @override
  String get needsCareStatusRecovering => 'Recovering';

  @override
  String get passportCareBanner => 'Under Care / Sick';

  @override
  String get passportCareLabel => 'Vet / Supervisor Care Plan';

  @override
  String get passportCareOpenWorkOrder => 'Open Care Work Order';

  @override
  String get passportCareGuideCta => 'General Care Guide';

  @override
  String passportCareOpenedOn(String date) {
    return 'Opened $date';
  }

  @override
  String get numericInvalidError =>
      'Enter a valid number (for example 12.5 or 12,5).';

  @override
  String get localSaveFailed =>
      'Could not save on this device. Your entry was kept on screen — please try again.';

  @override
  String get syncErrOffline =>
      'No connection to the server. Kept on device to retry later.';

  @override
  String get syncErrTimeout =>
      'Server took too long to respond. Kept on device to retry later.';

  @override
  String get syncErrSessionExpired =>
      'Session expired. Sign in again to continue syncing.';

  @override
  String get apiErrValidation => 'Some fields were rejected by validation.';

  @override
  String get apiErrConflict =>
      'This action conflicts with the current record state.';

  @override
  String get apiErrDuplicateCode => 'A record with this code already exists.';

  @override
  String get apiErrInsufficientStock => 'Not enough stock available.';

  @override
  String get apiErrLotHeld => 'This lot is currently held or quarantined.';

  @override
  String get apiErrPhiHold => 'Pre-harvest interval (PHI) hold is active.';

  @override
  String get apiErrWithdrawalHold => 'Withdrawal period is active.';

  @override
  String get apiErrInvalidTransition =>
      'This status change is not allowed now.';

  @override
  String get apiErrEquipmentRetired => 'This equipment is retired.';

  @override
  String get apiErrInternal =>
      'Server error occurred. Kept on device to retry later.';

  @override
  String get unsavedTitle => 'Discard unsaved changes?';

  @override
  String get unsavedBody => 'Your half-typed entry has not been saved yet.';

  @override
  String get unsavedStay => 'Keep editing';

  @override
  String get unsavedDiscard => 'Discard';

  @override
  String get opsPickZoneFirst => 'Choose a zone first.';

  @override
  String get dbRecoveryTitle => 'Local database recovered';

  @override
  String get dbRecoveryBody =>
      'A backup copy of the unreadable local file was kept on this device. Please sign in or sync and check any recent unsent work.';

  @override
  String get dbRecoveryDismiss => 'Dismiss';

  @override
  String get syncEditResend => 'Edit & resend';

  @override
  String get syncEditUnsupported =>
      'This entry type cannot be edited in a form. Compare or discard it.';

  @override
  String syncCacheFreshness(String when) {
    return 'Cached tasks, stock, equipment & alerts: $when';
  }

  @override
  String get actionHeadEvent => 'Head event';

  @override
  String get actionRecordBirth => 'Record birth';

  @override
  String get syncItemHeadEvent => 'Head event';

  @override
  String get syncItemBirth => 'Birth record';

  @override
  String get opsFieldEventType => 'Event type';

  @override
  String get opsFieldHeads => 'Head count';

  @override
  String get opsFieldDamId => 'Dam (mother)';

  @override
  String get opsFieldSireId => 'Sire (father, optional)';

  @override
  String get opsFieldBornOn => 'Birth date';

  @override
  String get opsFieldLiveBorn => 'Live born';

  @override
  String get opsFieldOffspringTag => 'Offspring tag (optional)';

  @override
  String get opsFieldOffspringSex => 'Offspring sex';

  @override
  String get opsFieldReason => 'Reason / notes';

  @override
  String get opsFieldSprayItem => 'Spray stock item';

  @override
  String get opsFieldReiHours => 'REI hours (optional)';

  @override
  String get opsFieldQuantityUsed => 'Quantity used (optional)';

  @override
  String get opsSprayNotInList => 'Not in list / manual entry';

  @override
  String get opsOptPurchase => 'Purchase';

  @override
  String get opsOptSale => 'Sale';

  @override
  String get opsOptCull => 'Cull';

  @override
  String get opsOptSexUnknown => 'Unknown';

  @override
  String get opsOptSexFemale => 'Female';

  @override
  String get opsOptSexMale => 'Male';

  @override
  String get opsReiWarningTitle => 'Re-entry warning (REI)';

  @override
  String opsReiWarningBody(String when) {
    return 'Keep workers out until $when';
  }

  @override
  String get careCueTodayTitle => 'Care reminders';

  @override
  String get careCueShowAll => 'Show all';

  @override
  String careCueAsOf(String time) {
    return 'As of $time';
  }

  @override
  String get careCuePlaceholder => 'Not yet confirmed by an expert';

  @override
  String harvestAgeOldest(String age) {
    return 'Oldest harvest not yet loaded: $age';
  }

  @override
  String harvestAgeHours(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count hours',
      one: '1 hour',
    );
    return '$_temp0';
  }

  @override
  String harvestAgeDays(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count days',
      one: '1 day',
    );
    return '$_temp0';
  }

  @override
  String harvestAgeTarget(int hours) {
    return 'Target: within $hours hours';
  }

  @override
  String harvestAgeOverTarget(int hours) {
    return 'Past the $hours-hour target';
  }

  @override
  String careCueReentry(String time, String product) {
    return 'Do not enter until $time. $product was sprayed.';
  }

  @override
  String get careCueRecentSpray =>
      'Recently sprayed, re-entry time not recorded. Ask your supervisor.';

  @override
  String careCueStaleNotice(String time) {
    return 'Spray information last updated $time. Check with your supervisor before entering.';
  }

  @override
  String get careCueSprayUnavailable =>
      'Spray information unavailable. Ask your supervisor.';

  @override
  String get careCueSprayHidden =>
      'Spray information is not visible to you. Ask your supervisor.';

  @override
  String careCueHeads(String heads) {
    return 'Heads travelling: $heads.';
  }

  @override
  String careCuePondWater(String reasons, String time) {
    return 'Check the pond water before feeding: $reasons. Reading taken $time.';
  }

  @override
  String careCueHoldFeedTransport(String date) {
    return 'Hold feed, keep water available. Transport planned $date.';
  }

  @override
  String careCueHoldFeedSlaughter(String date) {
    return 'Hold feed, keep water available. Slaughter planned $date.';
  }

  @override
  String careCueHoldFeedHarvest(String date) {
    return 'Hold feed before harvest. Harvest planned $date.';
  }

  @override
  String careCueOnlyAnimals(String tags) {
    return 'Only these animals: $tags.';
  }

  @override
  String careCueGradeSizes(String days) {
    return 'Day $days since stocking: check fish sizes and grade them.';
  }

  @override
  String get careCueFeedTray =>
      'Check the feed tray. Molting or low appetite can leave feed uneaten.';

  @override
  String get careCueBrooding =>
      'Brooding period: check chick warmth, drinking water and behaviour.';

  @override
  String careCueFeedStage(String days) {
    return 'Day $days: check whether this flock is due to change to grower feed.';
  }

  @override
  String careCueLateHeat(String days) {
    return 'Late growth, from day $days: watch for heat stress and keep water available.';
  }

  @override
  String get careCueReasonDoLow => 'low dissolved oxygen';

  @override
  String get careCueReasonTemp => 'water temperature out of range';

  @override
  String get careCueReasonPh => 'pH out of range';

  @override
  String get careCueReasonSalinity => 'salinity out of range';

  @override
  String get careCueNewerReading => 'A newer reading is waiting to be sent';

  @override
  String get careCueRecordWater => 'Record a water reading';

  @override
  String careCueNewArrival(String heads, String date) {
    return '$heads head arrived on $date. Check eating, drinking and behaviour every day, and tell your supervisor about anything unusual.';
  }

  @override
  String careCuePostWeaning(String tag, String date) {
    return '$tag reached weaning age on $date. Raise concentrate feed slowly and watch water intake.';
  }

  @override
  String careCuePostWeaningHerd(String count) {
    return '$count young animals are just past weaning age. Raise concentrate feed slowly and watch water intake.';
  }

  @override
  String careCuePalmImmature(String age) {
    return 'Young oil palm, $age years: castration (kastrasi), circle weeding and cover crop care.';
  }

  @override
  String careCuePalmMature(String age) {
    return 'Mature oil palm, $age years: pruning, keep circles and paths clear, pick up loose fruit.';
  }

  @override
  String careCueTreeImmature(String age) {
    return 'Young trees, $age years: keep the circle around each tree weeded and look after the cover crop.';
  }

  @override
  String careCueTreeMature(String age) {
    return 'Mature trees, $age years: prune and keep the access paths clear.';
  }

  @override
  String careCueStageNow(String crop, String kind) {
    String _temp0 = intl.Intl.selectLogic(kind, {
      'transplanting': '$crop is being transplanted.',
      'silking': '$crop is silking.',
      'flowering': '$crop is flowering.',
      'fruit_set': '$crop is setting fruit.',
      'other': '$crop is at a critical stage.',
    });
    return '$_temp0 Check with your supervisor before spraying.';
  }

  @override
  String careCueStageExpected(String crop, String kind, String date) {
    String _temp0 = intl.Intl.selectLogic(kind, {
      'transplanting': '$crop: transplanting expected $date.',
      'silking': '$crop: silking expected $date.',
      'flowering': '$crop: flowering expected $date.',
      'fruit_set': '$crop: fruit set expected $date.',
      'other': '$crop: critical stage expected $date.',
    });
    return '$_temp0 Check with your supervisor before spraying.';
  }

  @override
  String get passportMilestonesTitle => 'Harvest & Milestone Estimates';

  @override
  String get milestonePlaceholder => 'Placeholder trait';

  @override
  String get milestoneCodeCropHarvest => 'Crop harvest';

  @override
  String get milestoneCodeOilPalmNextRound => 'Next oil palm round';

  @override
  String get milestoneCodePoultryPointOfLay => 'Point of lay';

  @override
  String get milestoneCodePoultryPeakLay => 'Peak lay';

  @override
  String get milestoneCodePoultryCulling => 'Culling date';

  @override
  String get milestoneCodePoultryHatch => 'Expected hatch';

  @override
  String get milestoneCodePondTargetSize => 'Target harvest size';

  @override
  String get milestoneStatusOverdue => 'Overdue';

  @override
  String get milestoneStatusDueSoon => 'Due soon';

  @override
  String get milestoneStatusUpcoming => 'Upcoming';

  @override
  String get milestoneStatusReady => 'Ready';

  @override
  String get milestoneStatusMissingData => 'Missing data';

  @override
  String milestoneDaysOverdue(int days) {
    return '${days}d overdue';
  }

  @override
  String get milestoneDaysReady => 'Due today / ready';

  @override
  String milestoneDaysIn(int days) {
    return 'In ${days}d';
  }

  @override
  String get milestoneMissingNoHarvestGddTrait => 'Harvest GDD target not set';

  @override
  String get milestoneMissingNoRecentGdd => 'Needs recent GDD readings';

  @override
  String get milestoneMissingZeroGddRate => 'Recent GDD gain is zero';

  @override
  String get milestoneMissingNoHarvestHistory => 'No harvest history';

  @override
  String get milestoneMissingNoRotationTrait => 'Rotation interval not set';

  @override
  String get milestoneMissingPlacedOn => 'Placement date not recorded';

  @override
  String get milestoneMissingHatchSetOn => 'Incubation set date not recorded';

  @override
  String get milestoneMissingNoPoultryTrait =>
      'Assign a poultry profile with milestone days';

  @override
  String get milestoneMissingNoRecentSample => 'Needs a recent weight sample';

  @override
  String get milestoneMissingNoTargetSizeTrait =>
      'Target harvest weight not set';

  @override
  String get milestoneMissingNoGrowthConfig => 'Growth bands not configured';

  @override
  String get milestoneMissingHorizonExceeded =>
      'Beyond 2-year projection window';

  @override
  String get backupPowerTitle => 'Backup power';

  @override
  String get backupPowerAdvisory =>
      'Record-only readiness view. This app never switches breakers, starts generators, or controls pumps.';

  @override
  String get backupPowerEmpty =>
      'No generators cached yet. Add a generator in Equipment and sync.';

  @override
  String get backupPowerUnlinkedTitle => 'Unlinked critical assets';

  @override
  String backupPowerUnlinkedCount(int count) {
    return '$count unlinked critical assets';
  }

  @override
  String get backupPowerStatusReady => 'Ready';

  @override
  String get backupPowerStatusWarning => 'Warning';

  @override
  String get backupPowerStatusCritical => 'Critical';

  @override
  String get backupPowerStatusRetired => 'Retired';

  @override
  String get backupPowerEqOperational => 'Operational';

  @override
  String get backupPowerEqUnderRepair => 'Under repair';

  @override
  String get backupPowerEqRetired => 'Retired';

  @override
  String get backupPowerFuelLabel => 'Fuel';

  @override
  String get backupPowerRuntimeLabel => 'Est. runtime';

  @override
  String get backupPowerSharedRuntimeLabel => 'Shared pool runtime';

  @override
  String get backupPowerSharedIncomplete =>
      'Shared pool runtime incomplete (missing peer burn rate)';

  @override
  String backupPowerLinkedAssets(int count) {
    return 'Linked assets ($count)';
  }

  @override
  String get backupPowerNoLinkedAssets => 'No assets linked yet.';

  @override
  String get backupPowerLastDrill => 'Last drill';

  @override
  String get backupPowerNeverDrilled => 'Never drilled';

  @override
  String get backupPowerDrillOk => 'Drill OK';

  @override
  String get backupPowerDrillDueSoon => 'Due soon';

  @override
  String get backupPowerDrillOverdue => 'Overdue';

  @override
  String get backupPowerDrillIssues => 'Issues found';

  @override
  String get backupPowerDrillFailed => 'Failed';

  @override
  String get backupPowerOutcomePass => 'Pass';

  @override
  String get backupPowerOutcomeIssues => 'Pass with issues';

  @override
  String get backupPowerOutcomeFail => 'Fail';

  @override
  String get backupPowerLogDrill => 'Log load-transfer drill';

  @override
  String get backupPowerDrillQueued => 'Load-transfer drill queued for sync.';

  @override
  String get backupPowerPendingDrill => 'Pending sync';

  @override
  String get backupPowerTransferSec => 'Transfer time (seconds)';

  @override
  String get backupPowerDurationMin => 'Duration (minutes)';

  @override
  String get backupPowerLoadKw => 'Load tested (kW)';

  @override
  String get backupPowerFuelBefore => 'Fuel before (L)';

  @override
  String get backupPowerFuelAfter => 'Fuel after (L)';

  @override
  String get backupPowerTestedAssets => 'Assets verified';

  @override
  String get backupPowerIssuesFound => 'Issues found';

  @override
  String get backupPowerIssuesRequired =>
      'Describe issues when outcome is not Pass.';

  @override
  String get backupPowerFuelOrderError =>
      'Fuel after cannot exceed fuel before.';

  @override
  String get backupPowerNotes => 'Notes';

  @override
  String get backupPowerSaveDrill => 'Save drill';

  @override
  String get backupPowerAssetColdRoom => 'Cold room';

  @override
  String get backupPowerAssetWaterUnit => 'Water unit';

  @override
  String get backupPowerAssetPump => 'Pump';

  @override
  String backupPowerHoursValue(String hours) {
    return '$hours h';
  }

  @override
  String backupPowerLitresValue(String litres) {
    return '$litres L';
  }

  @override
  String get backupPowerOverload => 'Connected load exceeds rated kW capacity.';

  @override
  String get contractorJobsTitle => 'Contractor jobs';

  @override
  String get contractorJobsDisclaimer =>
      'Record-only progress and sign-off log with no payments or banking transactions.';

  @override
  String get contractorJobsEmpty => 'No contractor jobs cached yet.';

  @override
  String get contractorWorkClearing => 'Clearing';

  @override
  String get contractorWorkPruning => 'Pruning';

  @override
  String get contractorWorkWeeding => 'Weeding';

  @override
  String get contractorWorkDredging => 'Dredging';

  @override
  String get contractorWorkOther => 'Other';

  @override
  String get contractorStatusOpen => 'Open';

  @override
  String get contractorStatusInProgress => 'In progress';

  @override
  String get contractorStatusSignedOff => 'Signed off';

  @override
  String get contractorStatusCancelled => 'Cancelled';

  @override
  String contractorPhotoCount(int count) {
    return '$count photo(s)';
  }

  @override
  String get contractorProgressPctLabel => 'Progress (%)';

  @override
  String get contractorCompletedQtyLabel => 'Completed qty (optional)';

  @override
  String get contractorProgressNoteLabel => 'Progress notes';

  @override
  String get contractorAddPhoto => 'Add photo';

  @override
  String get contractorSaveProgress => 'Save progress offline';

  @override
  String get contractorProgressInvalid =>
      'Enter progress between 0 and 100 and a note.';

  @override
  String get contractorSignOffTitle => 'Supervisor sign-off (online)';

  @override
  String get contractorApprove => 'Approve';

  @override
  String get contractorReject => 'Rework';

  @override
  String get contractorNoPhotoReasonLabel => 'Reason without photo';

  @override
  String get contractorSignOffNoteLabel => 'Sign-off note';

  @override
  String get contractorSubmitSignOff => 'Submit decision';

  @override
  String get contractorSignOffSaved => 'Decision saved.';

  @override
  String get contractorSignOffNeedsProgress =>
      'Save a progress entry before approving.';

  @override
  String get contractorSignOffInvalid =>
      'Add a note and, if approving without photos, a reason.';

  @override
  String get contractorProgressRecord => 'Contractor progress';

  @override
  String get receiptTitle => 'Receive delivery';

  @override
  String get receiptOrder => 'Purchase order';

  @override
  String get receiptDate => 'Delivery date';

  @override
  String get receiptNoteNo => 'Delivery note number';

  @override
  String receiptOutstanding(String qty) {
    return '$qty still to come';
  }

  @override
  String get receiptAccepted => 'Accepted quantity';

  @override
  String get receiptRejected => 'Rejected quantity';

  @override
  String get receiptReason => 'Reason for rejection';

  @override
  String get receiptReasonDamaged => 'Damaged';

  @override
  String get receiptReasonExpired => 'Expired';

  @override
  String get receiptReasonWrongItem => 'Wrong item';

  @override
  String get receiptReasonPoorQuality => 'Poor quality';

  @override
  String get receiptReasonOther => 'Other';

  @override
  String get receiptLot => 'Lot code';

  @override
  String get receiptExpires => 'Expiry date';

  @override
  String get receiptBin => 'Bin';

  @override
  String get receiptAddLot => 'Add another lot';

  @override
  String get receiptNotes => 'Notes';

  @override
  String get receiptAddPhoto => 'Add photo';

  @override
  String get receiptNoPhotoHint =>
      'No photo yet. You can still save, but the reviewer must give a reason.';

  @override
  String get countTitle => 'Count stock';

  @override
  String get countCounted => 'Counted quantity';

  @override
  String get countAddFound => 'Add a lot that is not listed';

  @override
  String get countNotCounted => 'Not counted yet:';

  @override
  String get countSendUseFirst =>
      'Send your saved stock use first, then count.';

  @override
  String get alertParasiteControlDue => 'Antiparasitic review due';

  @override
  String get parasiteHeading => 'Parasite Control Cues';

  @override
  String get parasiteAdvisory =>
      'Advisory schedule cues only. No automatic treatments or diagnoses.';

  @override
  String get parasiteStateOverdue => 'Overdue';

  @override
  String get parasiteStateDueSoon => 'Due soon';

  @override
  String get parasiteStateFollowUpDue => 'Follow-up due';

  @override
  String get parasiteStateOnTrack => 'On track';

  @override
  String get parasiteStateUnscheduled => 'Unscheduled';

  @override
  String get parasiteStateDeferred => 'Deferred';

  @override
  String parasiteRotationWarning(String group, int count) {
    return '$group ×$count (consider rotating MoA)';
  }

  @override
  String parasiteRotationOk(String group, int count) {
    return '$group ×$count';
  }

  @override
  String parasiteNextDue(String date) {
    return 'Next due: $date';
  }

  @override
  String get syncItemParasiteAck => 'Parasite cue acknowledged';

  @override
  String get parasiteAckReason => 'Reason';

  @override
  String get parasiteAcknowledge => 'Acknowledge';

  @override
  String get parasiteQueuedOffline => 'Saved offline to send when online.';

  @override
  String get parasiteTriggerInterval => 'Interval';

  @override
  String get parasiteTriggerFollowUp => 'Vet follow-up';

  @override
  String get parasiteTriggerPaddockMove => 'Post-paddock move';

  @override
  String get parasiteTriggerSeasonal => 'Seasonal window';

  @override
  String parasitePaddockDetail(String label) {
    return 'Paddock: $label';
  }

  @override
  String parasiteSeasonDetail(String label) {
    return 'Season: $label';
  }

  @override
  String get nfcWriteAction => 'Write NFC tag';

  @override
  String nfcWritePrompt(String label) {
    return 'Hold a blank NFC tag near the phone for $label.';
  }

  @override
  String nfcWriteSuccess(String label) {
    return 'NFC tag written for $label.';
  }

  @override
  String get nfcWriteReadOnly => 'This NFC tag is read-only.';

  @override
  String get nfcWriteTooSmall => 'This NFC tag does not have enough space.';

  @override
  String get nfcWriteUnavailable => 'NFC is not available on this phone.';

  @override
  String get nfcWriteCancelled => 'NFC write timed out or was cancelled.';

  @override
  String get nfcWriteFailed => 'Could not write to this NFC tag.';

  @override
  String get repeatLastEntry => 'Repeat last entry';

  @override
  String get gloveModeTitle => 'High-contrast glove mode';

  @override
  String get gloveModeSubtitle =>
      'Larger buttons and high-contrast colors for bright outdoor work.';

  @override
  String get gateTitle => 'Gate check-in';

  @override
  String get gateAdvisory =>
      'A record only. It does not control a gate and does not diagnose any disease.';

  @override
  String get gateScanPass => 'Scan pass or plate';

  @override
  String get gatePlate => 'Vehicle plate';

  @override
  String get gateVisitorName => 'Visitor name';

  @override
  String get gateCategory => 'Visitor type';

  @override
  String get gateCategoryFeedTruck => 'Feed truck';

  @override
  String get gateCategoryBuyer => 'Buyer';

  @override
  String get gateCategoryContractor => 'Contractor';

  @override
  String get gateCategoryVet => 'Vet';

  @override
  String get gateCategoryVisitor => 'Visitor';

  @override
  String get gateCategoryOther => 'Other';

  @override
  String get gateOrganization => 'Company';

  @override
  String get gateWheelDip => 'Wheel dip / disinfection checked';

  @override
  String get gateDisinfection => 'Disinfection method';

  @override
  String get gatePriorFarm => 'Farm visited before this one';

  @override
  String get gateRisk => 'Risk focus';

  @override
  String get gateRiskPmk => 'PMK (foot-and-mouth)';

  @override
  String get gateRiskAsf => 'ASF (African swine fever)';

  @override
  String get gateRiskWssv => 'WSSV (white spot)';

  @override
  String get gateRiskGeneral => 'General';

  @override
  String get gateCode => 'Gate code';

  @override
  String get gateName => 'Gate name';

  @override
  String get gateNotes => 'Notes';

  @override
  String get gateCheckIn => 'Check in';

  @override
  String get gateScanUnreadable =>
      'This code is not a gate pass. Type the plate instead.';

  @override
  String get gateWrongFarmTitle => 'Pass for another farm';

  @override
  String get gateWrongFarmBody =>
      'Nothing was filled in. Switch to the farm named on the pass, or type the visitor by hand after checking them.';

  @override
  String get gateAssetTitle => 'This is a farm asset label';

  @override
  String get gateAssetBody =>
      'You can keep it with this arrival as a reference.';

  @override
  String get gateAttachReference => 'Attach as reference';

  @override
  String get gateReferenceAttached =>
      'A scanned code is attached to this record.';

  @override
  String get gateUnavailable =>
      'The gate log is not switched on for this farm.';

  @override
  String get syncItemGateCheckIn => 'Gate check-in';

  @override
  String get voiceNoteHeading => 'Offline voice note';

  @override
  String get voiceNoteRecord => 'Record note';

  @override
  String get voiceNoteReplace => 'Replace note';

  @override
  String get voiceNoteDelete => 'Delete voice note';

  @override
  String get voiceNoteUnavailable =>
      'Native microphone plugin not enabled in this build.';

  @override
  String get earTagLookup => 'Ear tag / RFID lookup';

  @override
  String get earTagHint => 'Enter ear tag or RFID UID';

  @override
  String get earTagEmpty => 'No matching animal or group found.';

  @override
  String get crewSwitchTitle => 'Switch crew member';

  @override
  String get photoErrAccessDenied =>
      'No longer allowed to upload to this record.';

  @override
  String get photoErrFileMissing => 'Photo file is no longer on this phone.';

  @override
  String get gloveModeActive => 'Glove mode is on';

  @override
  String get gloveModeTurnOff => 'Turn off';

  @override
  String repeatCopied(String fields) {
    return 'Copied from last entry: $fields';
  }

  @override
  String get devicePinTitle => 'Install GPS pin';

  @override
  String get devicePinMissing => 'No install pin recorded (—)';

  @override
  String get deviceOpenInMaps => 'Open in Maps';

  @override
  String deviceBearingAway(Object direction, Object distance) {
    return '$distance $direction';
  }

  @override
  String get pushAlertToxicAmmonia => 'Toxic ammonia risk';

  @override
  String get pushAlertAeratorRequired => 'Aerator check needed';

  @override
  String get pushAlertNegativeMargin => 'Negative margin warning';

  @override
  String get pushAlertPhiHold => 'Harvest hold active';

  @override
  String get pushAlertDeviceStale => 'Sensor data stale';

  @override
  String get pushAlertCritical => 'Critical alert';

  @override
  String get loginBusy => 'Signing in…';

  @override
  String get loginSendingCode => 'Sending code…';

  @override
  String get scanTorchOn => 'Turn flashlight on';

  @override
  String get scanTorchOff => 'Turn flashlight off';

  @override
  String get pinNudgeTitle => 'Open faster with a Shift PIN';

  @override
  String get pinNudgeBody =>
      'Set a 6-digit Shift PIN to skip the email and password sign-in each time you open the app, even offline. You can then add fingerprint or face unlock in Profile.';

  @override
  String get pinNudgeDismiss => 'Not now';

  @override
  String get permCameraTitle => 'Camera';

  @override
  String get permCameraBody =>
      'Scan QR labels and take proof photos for field reports, work orders, and sick-animal care.';

  @override
  String get permPhotosTitle => 'Photos';

  @override
  String get permPhotosBody =>
      'Attach photos already on this phone to reports and checklists, even offline. Your phone\'s photo picker shares only what you choose.';

  @override
  String get permLocationTitle => 'Location (GPS)';

  @override
  String get permLocationBody =>
      'Tag field readings, patrol checkpoints, and zone positions on the farm map, only while you use the app.';

  @override
  String get permNotificationsTitle => 'Notifications';

  @override
  String get permNotificationsBody =>
      'Get critical alerts, care reminders, and irrigation or withdrawal-period updates.';

  @override
  String get permAllow => 'Allow';

  @override
  String get permAllowed => 'Allowed';

  @override
  String get permNext => 'Next';

  @override
  String get permGetStarted => 'Get Started';

  @override
  String get permSkipAll => 'Skip';

  @override
  String permStep(int current, int total) {
    return 'Step $current of $total';
  }

  @override
  String get permSkip => 'Maybe later';

  @override
  String get permOpenSettings => 'Open Settings';

  @override
  String get commTitle => 'Device Commissioning';

  @override
  String get commSimulatedBadge => 'Simulated';

  @override
  String get commPacketVerified => 'First packet verified';

  @override
  String get commPacketSimulatedOnly => 'Simulated packet only';

  @override
  String get commPacketWaiting => 'Waiting for first packet';

  @override
  String get commSimulatedWarning =>
      'Simulated telemetry is shown for preview only and never counts as hardware-verified commissioning.';

  @override
  String get commTargetLabel => 'Attached to';

  @override
  String get commFirstPacketLabel => 'Last packet';

  @override
  String get commBatteryLabel => 'Battery';

  @override
  String get commRunwayLabel => 'Battery runway';

  @override
  String get commLandmarkLabel => 'Landmark';

  @override
  String get commAdvisoryNote =>
      'Commissioning confirms installation and field logs only — no hardware actuation commands are sent.';

  @override
  String get commPinCurrentGps => 'Pin current GPS';

  @override
  String get commActionLogReading => 'Log Reading';

  @override
  String get commActionBatterySwap => 'Log Battery Swap';

  @override
  String get commActionCleaning => 'Log Cleaning';
}
