import 'package:bumi_mobile/core/network/weather_models.dart';
import 'package:bumi_mobile/features/home/spray_advisory.dart';
import 'package:flutter_test/flutter_test.dart';

const _today = '2026-03-10';
const _tomorrow = '2026-03-11';
final _now = DateTime.utc(2026, 3, 10, 2, 20);

WeatherDay _day({
  String date = _today,
  double? rainMm = 0,
  int? rainProbPct = 10,
  double? windMaxKmh = 8,
}) => WeatherDay(
  date: date,
  rainMm: rainMm,
  rainProbPct: rainProbPct,
  windMaxKmh: windMaxKmh,
  tempMaxC: 31,
  tempMinC: 22,
  weatherCode: 1,
);

WeatherHour _hour(
  int offsetHours, {
  double? rainMm = 0,
  int? rainProbPct = 10,
  double? windKmh = 8,
}) => WeatherHour(
  time: DateTime.utc(2026, 3, 10, 2 + offsetHours),
  rainMm: rainMm,
  rainProbPct: rainProbPct,
  windKmh: windKmh,
);

List<WeatherHour> _sixHours({
  double? rainMm = 0,
  int? rainProbPct = 10,
  double? windKmh = 8,
}) => [
  for (var i = 0; i < 6; i++)
    _hour(i, rainMm: rainMm, rainProbPct: rainProbPct, windKmh: windKmh),
];

void main() {
  test('daily good window when calm and dry for two days', () {
    final res = evaluateSprayAdvisory(
      days: [_day(), _day(date: _tomorrow)],
      todayDate: _today,
      now: _now,
    );
    expect(res.basis, SprayBasis.daily);
    expect(res.flags, [SprayFlag.good]);
  });

  test('daily flags wind drift at limit and withholds good window', () {
    final res = evaluateSprayAdvisory(
      days: [_day(windMaxKmh: 15), _day(date: _tomorrow)],
      todayDate: _today,
      now: _now,
    );
    expect(res.flags, [SprayFlag.wind]);
  });

  test('daily flags wash-off from today rain or tomorrow rain chance', () {
    expect(
      evaluateSprayAdvisory(
        days: [_day(rainMm: 1), _day(date: _tomorrow)],
        todayDate: _today,
        now: _now,
      ).flags,
      [SprayFlag.rain],
    );
    expect(
      evaluateSprayAdvisory(
        days: [_day(), _day(date: _tomorrow, rainProbPct: 60)],
        todayDate: _today,
        now: _now,
      ).flags,
      [SprayFlag.rain],
    );
  });

  test('daily can show wind and rain together', () {
    expect(
      evaluateSprayAdvisory(
        days: [_day(windMaxKmh: 30, rainMm: 5), _day(date: _tomorrow)],
        todayDate: _today,
        now: _now,
      ).flags,
      [SprayFlag.wind, SprayFlag.rain],
    );
  });

  test('daily never calls a gap calm or dry', () {
    expect(
      evaluateSprayAdvisory(
        days: [_day(windMaxKmh: null), _day(date: _tomorrow)],
        todayDate: _today,
        now: _now,
      ).flags,
      isEmpty,
    );
    expect(
      evaluateSprayAdvisory(
        days: [_day(rainProbPct: null), _day(date: _tomorrow)],
        todayDate: _today,
        now: _now,
      ).flags,
      isEmpty,
    );
    expect(
      evaluateSprayAdvisory(days: [_day()], todayDate: _today, now: _now).flags,
      isEmpty,
    );
    expect(
      evaluateSprayAdvisory(
        days: [_day(rainProbPct: null, rainMm: 3), _day(date: _tomorrow)],
        todayDate: _today,
        now: _now,
      ).flags,
      [SprayFlag.rain],
    );
  });

  test('daily matches days by date, not position', () {
    expect(
      evaluateSprayAdvisory(
        days: [_day(date: '2026-03-08'), _day(date: '2026-03-09')],
        todayDate: _today,
        now: _now,
      ).flags,
      isEmpty,
    );
    expect(
      evaluateSprayAdvisory(
        days: [_day(date: '2026-03-09'), _day()],
        todayDate: _today,
        now: _now,
      ).flags,
      isEmpty,
    );
    expect(
      evaluateSprayAdvisory(
        days: [_day(), _day(date: '2026-03-12')],
        todayDate: _today,
        now: _now,
      ).flags,
      isEmpty,
    );
    expect(
      evaluateSprayAdvisory(
        days: [_day(date: _tomorrow), _day()],
        todayDate: _today,
        now: _now,
      ).flags,
      [SprayFlag.good],
    );
  });

  test('empty forecast yields no flags', () {
    expect(
      evaluateSprayAdvisory(days: const [], todayDate: _today, now: _now).flags,
      isEmpty,
    );
  });

  test('hourly 6h flags cumulative rain, probability, and wind', () {
    final cum = evaluateSprayAdvisory(
      days: [_day(), _day(date: _tomorrow)],
      hours: _sixHours(rainMm: 0.2),
      todayDate: _today,
      now: _now,
    );
    expect(cum.basis, SprayBasis.hourly6h);
    expect(cum.flags, [SprayFlag.rain]);

    final prob = _sixHours()..[3] = _hour(3, rainProbPct: 60);
    expect(
      evaluateSprayAdvisory(
        days: [_day(), _day(date: _tomorrow)],
        hours: prob,
        todayDate: _today,
        now: _now,
      ).flags,
      [SprayFlag.rain],
    );

    final wind = _sixHours()..[5] = _hour(5, windKmh: 15);
    expect(
      evaluateSprayAdvisory(
        days: [_day(), _day(date: _tomorrow)],
        hours: wind,
        todayDate: _today,
        now: _now,
      ).flags,
      [SprayFlag.wind],
    );
  });

  test('hourly 6h dry calm window overrides rainy later-today daily forecast', () {
    final res = evaluateSprayAdvisory(
      days: [_day(rainMm: 12, rainProbPct: 90, windMaxKmh: 22), _day(date: _tomorrow)],
      hours: _sixHours(),
      todayDate: _today,
      now: _now,
    );
    expect(res.basis, SprayBasis.hourly6h);
    expect(res.flags, [SprayFlag.good]);
  });

  test('hourly 6h withholds good on incomplete slots or nulls, keeps warnings', () {
    final short = evaluateSprayAdvisory(
      days: [_day(), _day(date: _tomorrow)],
      hours: _sixHours().take(5).toList(),
      todayDate: _today,
      now: _now,
    );
    expect(short.basis, SprayBasis.hourly6h);
    expect(short.flags, isEmpty);

    final gap = _sixHours()..[2] = _hour(2, windKmh: null);
    expect(
      evaluateSprayAdvisory(
        days: [_day(), _day(date: _tomorrow)],
        hours: gap,
        todayDate: _today,
        now: _now,
      ).flags,
      isEmpty,
    );

    final gapWithRain = _sixHours(windKmh: null)
      ..[1] = _hour(1, windKmh: null, rainMm: 1.5);
    expect(
      evaluateSprayAdvisory(
        days: [_day(), _day(date: _tomorrow)],
        hours: gapWithRain,
        todayDate: _today,
        now: _now,
      ).flags,
      [SprayFlag.rain],
    );
  });

  test('stale hourly slots fall back to daily', () {
    final stale = [for (var i = -10; i < -4; i++) _hour(i)];
    final res = evaluateSprayAdvisory(
      days: [_day(), _day(date: _tomorrow)],
      hours: stale,
      todayDate: _today,
      now: _now,
    );
    expect(res.basis, SprayBasis.daily);
    expect(res.flags, [SprayFlag.good]);
  });
}
