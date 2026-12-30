import 'package:bumi_mobile/core/network/api_models.dart';
import 'package:bumi_mobile/features/auth/login_screen.dart';
import 'package:bumi_mobile/features/auth/sms_sign_in_form.dart';
import 'package:bumi_mobile/features/farm_context/farm_context_provider.dart';
import 'package:bumi_mobile/features/profile/display_name_card.dart';
import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

import 'support/app_harness.dart';
import 'support/fake_session.dart';
import 'support/ui_harness.dart';

DioException _status(int code) => DioException(
  requestOptions: RequestOptions(),
  response: Response(requestOptions: RequestOptions(), statusCode: code),
);

class _Session extends FakeSession {
  _Session(super.ref, super.initial);

  final calls = <String>[];
  Object? fail;

  @override
  Future<void> requestSmsCode(String phone) async {
    calls.add('request $phone');
    if (fail != null) throw fail!;
  }

  @override
  Future<void> signInWithSmsCode({
    required String phone,
    required String code,
  }) async {
    calls.add('verify $phone $code');
    if (fail != null) throw fail!;
  }

  @override
  Future<void> updateDisplayName(String name) async {
    calls.add('name $name');
    state = state.copyWith(displayName: name);
  }
}

void main() {
  late _Session controller;

  Future<void> open(WidgetTester tester, List<RouteBase> routes) async {
    phoneScreen(tester);
    await tester.pumpWidget(
      wrapRoutes(
        routes,
        state: session(noFarm: true),
        initial: '/x',
        overrides: [
          sessionControllerProvider.overrideWith(
            (ref) => controller = _Session(ref, session(noFarm: true)),
          ),
        ],
      ),
    );
    await tester.pumpAndSettle();
  }

  Future<void> tapText(WidgetTester tester, String text) async {
    await tester.ensureVisible(find.text(text));
    await tester.tap(find.text(text));
    await tester.pump();
    await tester.pump();
  }

  test('phone numbers are normalized and bootstrap carries the name', () {
    expect(normalizePhone('0812-3456-789'), '+628123456789');
    expect(normalizePhone('hello'), isNull);
    final boot = BootstrapResponse.fromJson({
      'userId': 'u',
      'serverTime': '2026-01-01T00:00:00Z',
      'displayName': 'Sari',
    });
    expect(boot.displayName, 'Sari');
  });

  testWidgets('SMS sign-in: request, resend cooldown, wrong code, verify', (
    tester,
  ) async {
    await open(tester, [
      GoRoute(path: '/x', builder: (_, _) => const LoginScreen()),
      stub('/home'),
    ]);
    await tapText(tester, 'Phone (SMS)');
    await tester.enterText(find.byType(TextField), '12');
    await tapText(tester, 'Send code');
    expect(find.text('Check the phone number.'), findsOneWidget);
    expect(controller.calls, isEmpty);

    await tester.enterText(find.byType(TextField), '08123456789');
    await tapText(tester, 'Send code');
    expect(controller.calls, ['request +628123456789']);
    expect(find.textContaining('Send again in'), findsOneWidget);
    expect(
      tester.widget<TextField>(find.byType(TextField)).keyboardType,
      TextInputType.number,
    );
    await tester.pump(const Duration(seconds: 61));
    expect(find.text('Send again'), findsOneWidget);

    controller.fail = _status(401);
    await tester.enterText(find.byType(TextField), '000000');
    await tapText(tester, 'Verify and sign in');
    expect(find.text('That code is wrong or has expired.'), findsOneWidget);

    controller.fail = null;
    await tester.enterText(find.byType(TextField), '123456');
    await tapText(tester, 'Verify and sign in');
    await tester.pumpAndSettle();
    expect(controller.calls.last, 'verify +628123456789 123456');
    expect(find.text('at /home'), findsOneWidget);
  });

  testWidgets('display name can be edited online', (tester) async {
    await open(tester, [
      GoRoute(
        path: '/x',
        builder: (_, _) => const Scaffold(
          body: DisplayNameCard(name: 'Budi', online: true),
        ),
      ),
    ]);
    await tester.tap(find.byTooltip('Edit display name'));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextField), '   ');
    await tester.tap(find.text('Save'));
    await tester.pump();
    expect(find.text('Enter 1 to 80 characters.'), findsOneWidget);
    await tester.enterText(find.byType(TextField), '  Sari  ');
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();
    expect(controller.calls, ['name Sari']);
    expect(find.byType(TextField), findsNothing);
  });

  testWidgets('display name cannot be edited offline', (tester) async {
    await open(tester, [
      GoRoute(
        path: '/x',
        builder: (_, _) => const Scaffold(
          body: DisplayNameCard(name: 'Budi', online: false),
        ),
      ),
    ]);
    expect(
      find.text('Connect to the internet to change your name.'),
      findsOneWidget,
    );
    expect(
      tester.widget<IconButton>(find.byType(IconButton)).onPressed,
      isNull,
    );
  });
}
