import 'dart:convert';

import '../../core/network/api_models.dart';

const gateCategories = ['feed_truck', 'buyer', 'contractor', 'vet', 'visitor', 'other'];
const gateRisks = ['PMK', 'ASF', 'WSSV', 'GENERAL'];

/// A scanned payload longer than this is refused.
const gatePayloadLimit = 1024;

/// The health module is on for the farm and the member works on it.
bool canUseGate(BootstrapFarm? farm) =>
    farm != null &&
    farm.isModuleEnabled('health_biosecurity') &&
    const ['crop', 'livestock', 'aquaculture', 'field_ops'].any(farm.hasScope);

/// What a scanned gate pass says. It only pre-fills the form: it never sends anything, and it never says
/// that the wheels were disinfected.
class GatePass {
  const GatePass({
    this.farmId,
    this.gateCode,
    this.plate,
    this.organizationName,
    this.category,
    this.riskFocus = const [],
    this.reference,
  });

  final String? farmId;
  final String? gateCode;
  final String? plate;
  final String? organizationName;
  final String? category;
  final List<String> riskFocus;

  /// The scanned text, kept with the record. Null when only a plate was read.
  final String? reference;

  bool isForAnotherFarm(String activeFarmId) =>
      farmId != null && farmId!.toLowerCase() != activeFarmId.toLowerCase();

  /// A `bumi://gate/v1` link or the JSON envelope; anything else is null.
  static GatePass? structured(String? raw) {
    final text = _clean(raw);
    if (text == null) return null;
    if (text.startsWith('{')) return _fromJson(text);
    final uri = Uri.tryParse(text);
    if (uri == null || uri.scheme != 'bumi' || uri.host != 'gate') return null;
    if (uri.pathSegments.length != 1 || uri.pathSegments.single != 'v1') return null;
    try {
      final query = uri.queryParameters;
      return GatePass(
        farmId: _field(query['farm'], 64),
        gateCode: _field(query['gate'], 60),
        plate: _plate(query['plate']),
        organizationName: _field(query['org'], 160),
        category: _category(query['cat']),
        riskFocus: _risks(query['risk']?.split(',')),
        reference: text,
      );
    } on ArgumentError {
      return null; // broken percent-encoding
    } on FormatException {
      return null;
    }
  }

  /// [structured], or a bare number plate typed into a QR generator.
  static GatePass? parse(String? raw) {
    final pass = structured(raw);
    if (pass != null) return pass;
    final text = _clean(raw);
    if (text == null) return null;
    final plate = text.replaceAll(RegExp(r'\s+'), ' ').toUpperCase();
    return RegExp(r'^(?=.*\d)[A-Z0-9][A-Z0-9 -]{1,19}$').hasMatch(plate)
        ? GatePass(plate: plate)
        : null;
  }

  static GatePass? _fromJson(String text) {
    Object? data;
    try {
      data = jsonDecode(text);
    } on FormatException {
      return null;
    }
    if (data is! Map || data['kind'] != 'biosecurity_gate' || data['v'] != 1) return null;
    String? string(String key) => data is Map && data[key] is String ? data[key] as String : null;
    final risks = data['riskFocus'];
    return GatePass(
      farmId: _field(string('farmId'), 64),
      gateCode: _field(string('gateCode'), 60),
      plate: _plate(string('vehiclePlate')),
      organizationName: _field(string('organizationName'), 160),
      category: _category(string('visitorCategory')),
      riskFocus: _risks(risks is List ? risks.whereType<String>() : null),
      reference: text,
    );
  }

  static String? _clean(String? raw) {
    final text = raw?.trim() ?? '';
    if (text.isEmpty || text.length > gatePayloadLimit) return null;
    return text.contains(RegExp(r'[\x00-\x08\x0B\x0C\x0E-\x1F\x7F]')) ? null : text;
  }

  static String? _field(String? value, int max) {
    final text = value?.replaceAll(RegExp(r'[\x00-\x1F\x7F]'), ' ').trim() ?? '';
    if (text.isEmpty) return null;
    return text.length > max ? text.substring(0, max) : text;
  }

  static String? _plate(String? value) =>
      _field(value, 20)?.replaceAll(RegExp(r'\s+'), ' ').toUpperCase();

  static String? _category(String? value) {
    final text = _field(value, 40);
    if (text == null) return null;
    return gateCategories.contains(text) ? text : 'other';
  }

  static List<String> _risks(Iterable<String>? values) => {
    for (final v in values ?? const <String>[])
      if (v.trim().isNotEmpty)
        gateRisks.contains(v.trim().toUpperCase()) ? v.trim().toUpperCase() : 'GENERAL',
  }.toList();
}
