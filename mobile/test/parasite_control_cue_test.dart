import 'package:bumi_mobile/core/theme/app_colors.dart';
import 'package:bumi_mobile/features/livestock/parasite_control_card.dart';
import 'package:bumi_mobile/features/livestock/parasite_control_cue.dart';
import 'package:bumi_mobile/l10n/app_localizations.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

void main() {
  test('buildParasiteCueActionRecord binds userId and idempotencyKey', () {
    final record = buildParasiteCueActionRecord(
      actionId: 'act-1',
      userId: 'user-1',
      tenantId: 'org-1',
      farmId: 'farm-1',
      groupId: 'herd-1',
      cueKey: 'farm-1:PARASITE_CONTROL_DUE:herd-1:move:m1',
      action: 'acknowledge',
      reason: 'Reviewed after paddock move',
      now: DateTime.utc(2027, 1, 1),
    );
    expect(record.userId, 'user-1');
    expect(record.tenantId, 'org-1');
    expect(record.idempotencyKey, 'act-1');
    expect(record.recordType, 'parasite_cue_acknowledge');
    expect(record.syncStatus, 'pending');
  });

  testWidgets('ParasiteControlCard renders V2 paddock-move badge, details, dash, and MoA warning',
      (tester) async {
    const cue = ParasiteCueRow(
      cueKey: 'k1',
      cueType: 'PADDOCK_MOVE',
      triggerSource: 'PADDOCK_MOVE',
      state: 'UNSCHEDULED',
      groupId: 'g1',
      groupCode: 'HERD-B',
      paddockLabel: 'BLK-P1 · North Pasture',
      seasonLabel: 'Wet season',
      rotationHint: ParasiteRotationHint(
        lastModeOfActionGroup: 'ML',
        consecutiveCount: 3,
        warning: true,
        alertCode: 'RESISTANCE_ROTATION_WARNING',
      ),
    );

    await tester.pumpWidget(
      MaterialApp(
        theme: ThemeData(extensions: const [AppColors.light]),
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        locale: const Locale('en'),
        home: const Scaffold(body: ParasiteControlCard(cue: cue)),
      ),
    );

    expect(find.text('HERD-B'), findsOneWidget);
    expect(find.text('Post-paddock move'), findsOneWidget);
    expect(find.text('Paddock: BLK-P1 · North Pasture'), findsOneWidget);
    expect(find.text('Season: Wet season'), findsOneWidget);
    expect(find.text('Unscheduled'), findsOneWidget);
    expect(find.text('Next due: —'), findsOneWidget);
    expect(find.text('ML ×3 (consider rotating MoA)'), findsOneWidget);
  });
}
