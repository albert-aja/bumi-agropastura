import 'dart:async';

import 'package:bumi_mobile/core/network/api_client.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/ops/contractor_jobs_screen.dart';
import 'package:bumi_mobile/features/work/field_work_controller.dart';
import 'package:bumi_mobile/features/work/report_screen.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

import 'support/fake_session.dart';
import 'support/ui_harness.dart';

class _Api extends ApiClient {
  _Api() : super(tokenProvider: () async => null);

  @override
  Future<Map<String, Object?>> signOffContractorJob(String farmId, String jobId, Map<String, Object?> body, String key) async => {};
}

class _Session extends FakeSession {
  _Session(super.ref, super.initial);

  @override
  Future<bool> ensureFreshToken() async => true;

  @override
  ApiClient syncClient(String userId) => _Api();
}

class _SlowSync extends FakeWork {
  _SlowSync(super.ref, super.initial);

  @override
  Future<void> sync() => Completer<void>().future;
}

void main() {
  testWidgets('sign-off closes the sheet without waiting for a sync', (tester) async {
    tester.view.physicalSize = const Size(400, 1400);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(ProviderScope(
      overrides: [
        sessionControllerProvider.overrideWith((ref) => _Session(
            ref, SessionState(userId: 'u', farms: [farm()], activeFarmId: 'f'))),
        fieldWorkProvider.overrideWith((ref) => _SlowSync(ref, const FieldWorkState(contractorJobs: [
              {'id': 'j1', 'jobCode': 'BOR-1', 'title': 'Clear', 'status': 'open', 'photoCount': 1, 'latestProgressPct': 70},
            ]))),
      ],
      child: wrapUi(const ContractorJobsScreen()),
    ));
    await tester.pumpAndSettle();
    await tester.tap(find.textContaining('BOR-1'));
    await tester.pumpAndSettle();
    await tester.enterText(find.widgetWithText(TextField, 'Sign-off note'), 'ok');
    await tester.ensureVisible(find.text('Submit decision'));
    await tester.tap(find.text('Submit decision'));
    await tester.pumpAndSettle();
    expect(find.text('Submit decision'), findsNothing);
    expect(find.text('Decision saved.'), findsOneWidget);
  });

  testWidgets('approving a job with no progress says why, without asking the server', (tester) async {
    tester.view.physicalSize = const Size(400, 1400);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(ProviderScope(
      overrides: [
        sessionControllerProvider.overrideWith((ref) => _Session(
            ref, SessionState(userId: 'u', farms: [farm()], activeFarmId: 'f'))),
        fieldWorkProvider.overrideWith((ref) => _SlowSync(ref, const FieldWorkState(contractorJobs: [
              {'id': 'j1', 'jobCode': 'BOR-1', 'title': 'Clear', 'status': 'open', 'photoCount': 0},
            ]))),
      ],
      child: wrapUi(const ContractorJobsScreen()),
    ));
    await tester.pumpAndSettle();
    await tester.tap(find.textContaining('BOR-1'));
    await tester.pumpAndSettle();
    await tester.enterText(find.widgetWithText(TextField, 'Sign-off note'), 'ok');
    await tester.enterText(find.widgetWithText(TextField, 'Reason without photo'), 'dark');
    await tester.ensureVisible(find.text('Submit decision'));
    await tester.tap(find.text('Submit decision'));
    await tester.pumpAndSettle();
    expect(find.text('Save a progress entry before approving.'), findsOneWidget);
    expect(find.text('Submit decision'), findsOneWidget);
  });

  testWidgets('tapping the middle of a photo opens it and does not remove it', (tester) async {
    var removed = false;
    var opened = false;
    await tester.pumpWidget(wrapUi(Center(
      child: RemovablePhoto(
        onRemove: () => removed = true,
        child: GestureDetector(onTap: () => opened = true, child: Container(width: 88, height: 88, color: Colors.grey)),
      ),
    )));
    final photo = find.byType(Container).last;
    await tester.tapAt(tester.getCenter(photo));
    expect(opened, isTrue);
    expect(removed, isFalse);
    await tester.tap(find.byIcon(Icons.close));
    expect(removed, isTrue);
  });
}
