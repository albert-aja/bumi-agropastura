/// Field lists for every Phase 3 action, and how each becomes a queued request.
library;

import '../../core/db/local_database.dart';
import '../../core/widgets/tri_state_number_field.dart';

enum OpsAction {
  reading,
  irrigation,
  irrigationPlan,
  scouting,
  harvest,
  palmHarvest,
  cropTreatment,
  manure,
  digesterFeed,
  gasLog,
  feed,
  weight,
  health,
  output,
  birthDeath,
  headEvent,
  birth,
  movement,
  engineHours,
  fuel,
  maintenance,
  equipmentFault;

  bool get isLivestock => index >= feed.index && index <= movement.index;
  bool get isEquipment => index >= engineHours.index;

  static OpsAction? byName(String name) =>
      values.where((a) => a.name == name).firstOrNull;
}

/// A facility has no hour meter or fuel tank.
List<OpsAction> equipmentActions(String? category) => [
  if (category != 'facility') ...[OpsAction.engineHours, OpsAction.fuel],
  OpsAction.maintenance,
  OpsAction.equipmentFault,
];

/// zone, line, group and pen are picked from cached lists. `animals` is a list of ids. `measure` is a tri-state number.
enum FieldKind { zone, block, line, group, animal, animals, pen, digester, manureLot, equipment, feedItem, sprayItem, date, time, choice, number, whole, measure, text }

/// Sentinel picked when the feed is not in the cached inventory list.
const String unlistedFeed = '__unlisted__';

/// Sentinel picked when the spray product is not in the cached inventory list.
const String unlistedSpray = '__unlisted_spray__';

bool _isUnlistedFeed(Map<String, Object?> v) {
  final picked = v['itemId'];
  return picked == null || picked == '' || picked == unlistedFeed;
}

class OpsField {
  const OpsField(this.key, this.kind, {this.required = false, this.options = const [], this.when});

  final String key;
  final FieldKind kind;
  final bool required;
  final List<String> options;

  /// Show (and require) the field only for some answers.
  final bool Function(Map<String, Object?> values)? when;
}

const _zone = OpsField('zoneId', FieldKind.zone, required: true);
const _group = OpsField('groupId', FieldKind.group, required: true);
const _date = OpsField('date', FieldKind.date, required: true);
const _note = OpsField('note', FieldKind.text);
const _unit = OpsField('equipmentId', FieldKind.equipment, required: true);
const _hours = OpsField('engineHours', FieldKind.number);
const _work = OpsField('description', FieldKind.text, required: true);

bool _isTreatment(Map<String, Object?> v) => v['type'] == 'treatment';
bool isVaccination(Map<String, Object?> v) => v['type'] == 'vaccination';

/// Disease choice for a shot that is neither PMK nor LSD. It is a plain herd event: no dose, heads or due dates.
const otherDisease = 'other_disease';

/// Species that PMK or LSD covers, as on the server.
const _coveredSpecies = {'cattle', 'buffalo', 'goat', 'sheep', 'pig'};
const _lsdSpecies = {'cattle', 'buffalo'};

/// A PMK or LSD shot, also while the disease is not picked yet.
bool isNamedShot(Map<String, Object?> v) => isVaccination(v) && v['disease'] != otherDisease;
bool _isDrug(Map<String, Object?> v) => _isTreatment(v) || isVaccination(v);
bool _isRepair(Map<String, Object?> v) => v['type'] == 'repair';
bool _isLive(Map<String, Object?> v) => v['product'] == 'live_animal';
bool _namesAnimal(Map<String, Object?> v) => isAnswered(v['animalId']);
bool _isDeath(Map<String, Object?> v) => v['type'] == 'mortality';
bool _soldUnnamed(Map<String, Object?> v) => _isLive(v) && !_namesAnimal(v);
bool _headUnnamed(Map<String, Object?> v) => !(_isDeath(v) && _namesAnimal(v));
bool _isSaleOrCull(Map<String, Object?> v) => v['eventType'] == 'sale' || v['eventType'] == 'cull';
bool _hasOffspringTag(Map<String, Object?> v) => isAnswered(v['offspringTag']);
bool _isProduce(Map<String, Object?> v) => v['product'] == 'milk' || v['product'] == 'egg';

final Map<OpsAction, List<OpsField>> opsFields = {
  OpsAction.reading: const [
    _zone,
    _date,
    OpsField('rainfallMm', FieldKind.measure),
    OpsField('tempMaxC', FieldKind.measure),
    OpsField('et0Mm', FieldKind.measure),
    OpsField('soilMoistureMm', FieldKind.measure),
    OpsField('tempMinC', FieldKind.measure),
    OpsField('rhMeanPct', FieldKind.measure),
    OpsField('et0ForecastMm', FieldKind.measure),
  ],
  OpsAction.irrigation: const [
    _zone,
    OpsField('lineId', FieldKind.line, required: true),
    _date,
    OpsField('startTime', FieldKind.time),
    OpsField('durationMin', FieldKind.number, required: true),
    OpsField('volumeL', FieldKind.number),
  ],
  OpsAction.irrigationPlan: const [
    _zone,
    OpsField('lineId', FieldKind.line),
    _date,
    OpsField('plannedDepthMm', FieldKind.number, required: true),
    OpsField('startTime', FieldKind.time),
    OpsField('durationMin', FieldKind.number),
    _note,
  ],
  OpsAction.scouting: const [
    _zone,
    OpsField('problem', FieldKind.text),
    OpsField('severity', FieldKind.choice, options: ['low', 'medium', 'high']),
    OpsField('ecMsCm', FieldKind.number),
    OpsField('ph', FieldKind.number),
    OpsField('doMgL', FieldKind.number),
    OpsField('waterTempC', FieldKind.number),
    _note,
  ],
  OpsAction.harvest: const [
    _zone,
    OpsField('quantity', FieldKind.number, required: true),
    OpsField('uom', FieldKind.choice, required: true, options: ['kg', 't', 'bunch', 'crate', 'piece']),
    OpsField('grade', FieldKind.text),
    _note,
  ],
  OpsAction.palmHarvest: const [
    OpsField('blockId', FieldKind.block, required: true),
    OpsField('zoneId', FieldKind.zone),
    _date,
    OpsField('bunchCount', FieldKind.whole, required: true),
    OpsField('totalWeightKg', FieldKind.measure),
    OpsField('unharvestedBunches', FieldKind.whole),
    OpsField('uncollectedBunches', FieldKind.whole),
    OpsField('looseFruitLossKg', FieldKind.measure),
    OpsField('harvesterName', FieldKind.text),
    _note,
  ],
  OpsAction.cropTreatment: const [
    _zone,
    OpsField('inventoryItemId', FieldKind.sprayItem),
    OpsField('productName', FieldKind.text, required: true),
    OpsField('phiDays', FieldKind.whole, required: true),
    OpsField('reiHours', FieldKind.number),
    OpsField('quantityUsed', FieldKind.number),
    OpsField('notes', FieldKind.text),
  ],
  OpsAction.manure: const [
    OpsField('penId', FieldKind.pen, required: true),
    _date,
    OpsField('form', FieldKind.choice, required: true, options: ['solid', 'liquid']),
    OpsField('quantity', FieldKind.number, required: true),
    OpsField('basis', FieldKind.choice, required: true, options: ['measured', 'estimated']),
    _note,
  ],
  OpsAction.digesterFeed: const [
    OpsField('digesterId', FieldKind.digester, required: true),
    OpsField('lotId', FieldKind.manureLot, required: true),
    OpsField('quantity', FieldKind.number, required: true),
    _date,
  ],
  OpsAction.gasLog: const [
    OpsField('digesterId', FieldKind.digester, required: true),
    _date,
    OpsField('gasM3', FieldKind.number),
    OpsField('electricityKwh', FieldKind.number),
    OpsField('gasUse', FieldKind.choice, options: ['cooking', 'generator', 'heating', 'flared', 'other']),
    _note,
  ],
  OpsAction.feed: const [
    _group,
    OpsField('itemId', FieldKind.feedItem),
    OpsField('item', FieldKind.text, required: true, when: _isUnlistedFeed),
    OpsField('quantity', FieldKind.number, required: true),
    OpsField('uom', FieldKind.choice, required: true, options: ['kg', 'l', 'piece'], when: _isUnlistedFeed),
    _note,
  ],
  OpsAction.weight: const [
    _group,
    OpsField('quantity', FieldKind.number, required: true),
    _note,
  ],
  OpsAction.health: const [
    _group,
    OpsField('type', FieldKind.choice, required: true, options: ['health', 'treatment', 'vaccination']),
    OpsField('disease', FieldKind.choice, required: true, options: ['PMK', 'LSD', otherDisease], when: isVaccination),
    OpsField('dose', FieldKind.choice, required: true, options: ['first', 'second', 'repeat'], when: isNamedShot),
    OpsField('item', FieldKind.text, required: true, when: _isDrug),
    OpsField('batchNo', FieldKind.text, when: isNamedShot),
    OpsField('vaccineExpiresOn', FieldKind.date, when: isNamedShot),
    OpsField('givenOn', FieldKind.date, when: isNamedShot),
    OpsField('givenBy', FieldKind.text, when: isNamedShot),
    OpsField('animalIds', FieldKind.animals, when: isNamedShot),
    OpsField('untaggedHeads', FieldKind.whole, when: isNamedShot),
    OpsField('withdrawalDays', FieldKind.whole, required: true, when: _isTreatment),
    OpsField('withdrawalDays', FieldKind.whole, when: isNamedShot),
    _note,
  ],
  OpsAction.output: const [
    _group,
    OpsField('product', FieldKind.choice, required: true, options: ['milk', 'egg']),
    OpsField('quantity', FieldKind.number, required: true, when: _isProduce),
    OpsField('uom', FieldKind.choice, required: true, options: ['l', 'kg', 'piece'], when: _isProduce),
    OpsField('animalId', FieldKind.animal, when: _isLive),
    OpsField('head', FieldKind.whole, required: true, when: _soldUnnamed),
    _note,
  ],
  OpsAction.birthDeath: const [
    _group,
    OpsField('type', FieldKind.choice, required: true, options: ['birth', 'mortality']),
    OpsField('animalId', FieldKind.animal, when: _isDeath),
    OpsField('head', FieldKind.whole, required: true, when: _headUnnamed),
    _note,
  ],
  OpsAction.headEvent: const [
    _group,
    OpsField('eventType', FieldKind.choice, required: true, options: ['purchase', 'sale', 'cull']),
    OpsField('heads', FieldKind.whole, required: true),
    _date,
    OpsField('animalId', FieldKind.animal, when: _isSaleOrCull),
    OpsField('reason', FieldKind.text),
  ],
  OpsAction.birth: const [
    _group,
    OpsField('damId', FieldKind.animal, required: true),
    OpsField('sireId', FieldKind.animal),
    OpsField('bornOn', FieldKind.date, required: true),
    OpsField('liveBorn', FieldKind.whole, required: true),
    OpsField('offspringTag', FieldKind.text),
    OpsField('offspringSex', FieldKind.choice, options: ['unknown', 'female', 'male'], when: _hasOffspringTag),
  ],
  OpsAction.movement: const [
    _group,
    OpsField('toPenId', FieldKind.pen, required: true),
    _note,
  ],
  OpsAction.engineHours: const [
    _unit,
    OpsField('engineHours', FieldKind.number, required: true),
  ],
  OpsAction.fuel: const [
    _unit,
    OpsField('fuelLitres', FieldKind.number, required: true),
    _hours,
  ],
  OpsAction.maintenance: const [_unit, _work, _hours],
  OpsAction.equipmentFault: const [
    _unit,
    OpsField('type', FieldKind.choice, required: true, options: ['breakdown', 'repair']),
    _work,
    OpsField('backInService', FieldKind.choice, required: true, options: ['yes', 'no'], when: _isRepair),
    _hours,
  ],
};

bool isVisible(OpsField f, Map<String, Object?> values) => f.when?.call(values) ?? true;

bool isAnswered(Object? v) => switch (v) {
  null => false,
  String s => s.trim().isNotEmpty,
  TriStateReadingValue t => !t.isMissing,
  List<Object?> l => l.isNotEmpty,
  _ => true,
};

/// The answers a choice field offers. [species] is the picked herd's, null when unknown; [singleDose] holds the
/// diseases without a second dose.
List<String> choiceOptions(
  OpsField field,
  Map<String, Object?> values, {
  String? species,
  List<Object?> singleDose = const [],
}) => switch (field.key) {
  'disease' when species != null && !_coveredSpecies.contains(species) => const [otherDisease],
  'disease' when species != null && !_lsdSpecies.contains(species) => const ['PMK', otherDisease],
  'dose' when singleDose.contains(values['disease']) => [
    for (final o in field.options)
      if (o != 'second') o,
  ],
  _ => field.options,
};

/// A PMK or LSD shot must name at least one animal or one untagged head.
bool shotNeedsHeads(Map<String, Object?> values) {
  final untagged = values['untaggedHeads'];
  return isNamedShot(values) &&
      !isAnswered(values['animalIds']) &&
      (!isAnswered(untagged) || num.tryParse('$untagged') == 0);
}

/// Keys of visible fields that are required but empty, or hold an impossible number.
List<String> invalidFields(OpsAction action, Map<String, Object?> values) => [
  for (final f in opsFields[action]!)
    if (isVisible(f, values))
      if ((f.required && !isAnswered(values[f.key])) || !_numberOk(f, values[f.key])) f.key,
  if (action == OpsAction.irrigationPlan) ...[
    if (isAnswered(values['startTime'])) ...[
      if (!isAnswered(values['lineId'])) 'lineId',
      if (!isAnswered(values['durationMin'])) 'durationMin',
    ] else if (isAnswered(values['durationMin']))
      'startTime',
  ],
  if (action == OpsAction.health && isNamedShot(values)) ...[
    if (shotNeedsHeads(values)) 'untaggedHeads',
    if ((num.tryParse('${values['withdrawalDays']}') ?? 0) > 3650) 'withdrawalDays',
  ],
  if (action == OpsAction.gasLog && !isAnswered(values['gasM3']) && !isAnswered(values['electricityKwh'])) ...[
    'gasM3',
    'electricityKwh',
  ],
];

bool _numberOk(OpsField f, Object? v) {
  if (!isAnswered(v)) return true;
  if (v case TriStateReadingValue(value: final value?)) {
    if (f.key == 'rhMeanPct') return value >= 0 && value <= 100;
    if (f.key == 'et0ForecastMm') return value >= 0;
  }
  if (f.kind == FieldKind.whole) {
    final n = num.tryParse('$v');
    // 0 is valid for withdrawal and waiting days, bunch counts, observed losses and untagged heads beside
    // tagged ones; head count must be >= 1
    final allowZero = const {
      'withdrawalDays',
      'phiDays',
      'bunchCount',
      'unharvestedBunches',
      'uncollectedBunches',
      'untaggedHeads',
    }.contains(f.key);
    return n != null && n == n.roundToDouble() && n >= (allowZero ? 0 : 1) && (f.key != 'phiDays' || n <= 3650);
  }
  if (f.kind == FieldKind.number) {
    final n = num.tryParse('$v');
    if (n == null || !n.isFinite) return false;
    if (f.key == 'durationMin') return n >= (f.required ? 0 : 0.1) && n <= 1440;
    if (f.key == 'plannedDepthMm') return n >= 0;
    if (f.key == 'gasM3' || f.key == 'electricityKwh') return n >= 0;
    if (f.key == 'quantity' && (f.required)) return n > 0;
  }
  return true;
}

class OpsRequest {
  const OpsRequest({
    required this.recordType,
    required this.group,
    required this.path,
    required this.body,
    this.holdOnRefusal = false,
  });

  final String recordType;

  /// Records of one zone or herd are sent in order.
  final String group;
  final String path;
  final Map<String, Object?> body;

  /// True when later records depend on this one: a refused treatment must hold back the
  /// milk recorded after it.
  final bool holdOnRefusal;
}

String isoDay(DateTime d) =>
    '${d.year}-${'${d.month}'.padLeft(2, '0')}-${'${d.day}'.padLeft(2, '0')}';

/// A shot of today is stamped with the moment of saving, one of an earlier day with 21:00 of that
/// day: late, so that a meat hold does not end too early, but still the same farm day when phone and farm are in
/// different time zones of Indonesia (at most two hours apart).
String _givenAt(String? day, DateTime now) {
  final earlier = day != null && day != isoDay(now.toLocal());
  final at = earlier ? DateTime.parse('${day}T21:00:00') : now;
  return at.toUtc().toIso8601String();
}

/// Unanswered fields are left out of the body; a blank number is never sent as 0.
OpsRequest buildRequest(
  OpsAction action,
  Map<String, Object?> values, {
  required String id,
  required DateTime now,
}) {
  final given = <String, Object?>{
    for (final f in opsFields[action]!)
      if (isVisible(f, values) && isAnswered(values[f.key]))
        f.key: switch (f.kind) {
          FieldKind.number => num.parse('${values[f.key]}'),
          FieldKind.whole => num.parse('${values[f.key]}').toInt(),
          FieldKind.text => (values[f.key]! as String).trim(),
          _ => values[f.key],
        },
  };
  final observedAt = now.toUtc().toIso8601String();
  final date = given.remove('date');

  if (action == OpsAction.manure) {
    final penId = given['penId']! as String;
    return OpsRequest(
      recordType: 'manure_lot',
      group: penId,
      path: '/manure/lots',
      body: {'id': id, ...given, 'collectedOn': date},
    );
  }
  if (action == OpsAction.digesterFeed) {
    final digesterId = given.remove('digesterId')! as String;
    return OpsRequest(
      recordType: 'digester_feed',
      group: digesterId,
      path: '/biogas/digesters/$digesterId/feeds',
      body: {'id': id, ...given, 'fedOn': date},
    );
  }
  if (action == OpsAction.gasLog) {
    final digesterId = given.remove('digesterId')! as String;
    return OpsRequest(
      recordType: 'gas_log',
      group: digesterId,
      path: '/biogas/digesters/$digesterId/logs',
      body: {'id': id, ...given, 'loggedOn': date},
    );
  }

  if (action == OpsAction.headEvent) {
    final groupId = given['groupId']! as String;
    return OpsRequest(
      recordType: 'livestock_head_event',
      group: groupId,
      path: '/livestock/head-events',
      body: {
        'groupId': groupId,
        'eventType': given['eventType'],
        'heads': given['heads'],
        'eventDate': date,
        if (given['animalId'] != null) 'animalId': given['animalId'],
        if (given['reason'] != null) 'reason': given['reason'],
      },
      holdOnRefusal: true,
    );
  }

  if (action == OpsAction.birth) {
    final groupId = given['groupId']! as String;
    final offTag = given['offspringTag'] as String?;
    return OpsRequest(
      recordType: 'livestock_birth',
      group: groupId,
      path: '/livestock/births',
      body: {
        'damId': given['damId'],
        if (given['sireId'] != null) 'sireId': given['sireId'],
        'bornOn': given['bornOn'],
        'liveBorn': given['liveBorn'],
        if (offTag != null && offTag.isNotEmpty)
          'offspring': [
            {
              'tag': offTag,
              'sex': given['offspringSex'] ?? 'unknown',
            },
          ],
      },
      holdOnRefusal: true,
    );
  }

  if (action.isLivestock) {
    final groupId = given.remove('groupId')! as String;
    final type = switch (action) {
      OpsAction.feed => 'feeding',
      OpsAction.weight => 'weighing',
      OpsAction.output => 'output',
      OpsAction.movement => 'movement',
      _ => given.remove('type')! as String,
    };
    if (action == OpsAction.feed) {
      final rawItemId = given['itemId'];
      if (rawItemId == null || rawItemId == '' || rawItemId == unlistedFeed) {
        given.remove('itemId');
      } else {
        if (values['uom'] != null) given['uom'] = values['uom'];
        if (values['item'] != null) given['item'] = values['item'];
      }
    }
    final disease = given.remove('disease');
    if (type == 'vaccination' && disease != otherDisease) {
      return OpsRequest(
        recordType: 'livestock_event',
        group: groupId,
        path: '/livestock/vaccinations',
        body: {
          'id': id,
          'groupId': groupId,
          'disease': disease,
          'dose': given['dose'],
          'vaccine': given['item'],
          'batchNo': ?given['batchNo'],
          'vaccineExpiresOn': ?given['vaccineExpiresOn'],
          'givenAt': _givenAt(given['givenOn'] as String?, now),
          'givenBy': ?given['givenBy'],
          'withdrawalDays': ?given['withdrawalDays'],
          'elsewhere': false,
          'animalIds': ?given['animalIds'],
          'untaggedHeads': ?given['untaggedHeads'],
          'note': ?given['note'],
        },
        holdOnRefusal: true,
      );
    }
    return OpsRequest(
      recordType: 'livestock_event',
      group: groupId,
      path: '/animal-groups/$groupId/events',
      body: {
        ...given,
        if (given.containsKey('animalId')) 'head': 1,
        if (action == OpsAction.weight) 'uom': 'kg',
        'id': id,
        'type': type,
        'observedAt': observedAt,
      },
      holdOnRefusal: const {'treatment', 'movement', 'birth', 'mortality'}.contains(type),
    );
  }

  if (action.isEquipment) {
    final unit = given.remove('equipmentId')! as String;
    final back = given.remove('backInService');
    return OpsRequest(
      recordType: 'equipment_log',
      group: unit,
      path: '/equipment/$unit/logs',
      body: {
        ...given,
        'id': id,
        'type': switch (action) {
          OpsAction.engineHours => 'hours',
          OpsAction.fuel => 'fuel',
          OpsAction.maintenance => 'maintenance',
          _ => given['type'],
        },
        'backInService': back == 'yes',
        'observedAt': observedAt,
      },
    );
  }

  if (action == OpsAction.palmHarvest) {
    final blockId = given['blockId']! as String;
    final zoneId = given.remove('zoneId') as String?;
    final weight = given.remove('totalWeightKg') as TriStateReadingValue?;
    final loose = given.remove('looseFruitLossKg') as TriStateReadingValue?;
    return OpsRequest(
      recordType: 'palm_harvest',
      group: blockId,
      path: '/palm-harvest/entries',
      body: {
        ...given,
        'id': id,
        'blockId': blockId,
        if (zoneId != null && zoneId.isNotEmpty) 'zoneId': zoneId,
        'harvestDate': date,
        if (weight != null && !weight.isMissing) 'totalWeightKg': weight.value,
        if (loose != null && !loose.isMissing) 'looseFruitLossKg': loose.value,
        'observedAt': observedAt,
      },
    );
  }

  final zoneId = given['zoneId']! as String;
  OpsRequest request(String recordType, String path, Map<String, Object?> body) =>
      OpsRequest(recordType: recordType, group: zoneId, path: path, body: body);

  switch (action) {
    case OpsAction.reading:
      final body = <String, Object?>{'zoneId': zoneId, 'readingDate': date};
      for (final (key, prefix) in const [
        ('rainfallMm', 'rainfall'),
        ('tempMaxC', 'tempMax'),
        ('et0Mm', 'et0'),
        ('soilMoistureMm', 'soilMoisture'),
        ('tempMinC', 'tempMin'),
        ('rhMeanPct', 'rhMean'),
        ('et0ForecastMm', 'et0Forecast'),
      ]) {
        final v = given[key] as TriStateReadingValue?;
        if (v == null && !const {'rainfallMm', 'tempMaxC', 'et0Mm'}.contains(key)) continue;
        // A blank value is left out: it must never overwrite one already stored.
        if (v?.value != null) body[key] = v!.value;
        body['${prefix}Source'] = 'manual';
        body['${prefix}Quality'] = v?.quality ?? 'missing';
      }
      return request('field_reading', '/readings', body);
    case OpsAction.irrigation:
      given.remove('zoneId');
      return request('irrigation_event', '/irrigation-events', {
        'zoneId': zoneId,
        'irrigationLineId': given.remove('lineId'),
        ...given,
        'eventDate': date,
        'source': 'manual',
        'quality': 'measured',
      });
    case OpsAction.irrigationPlan:
      final lineId = given.remove('lineId');
      return request('irrigation_plan', '/irrigation-plans', {
        ...given,
        'irrigationLineId': ?lineId,
        'planDate': date,
      });
    case OpsAction.cropTreatment:
      given.remove('zoneId');
      final rawItemId = given['inventoryItemId'];
      if (rawItemId == null || rawItemId == '' || rawItemId == unlistedSpray) {
        given.remove('inventoryItemId');
      } else {
        if (values['productVersionId'] != null) {
          given['productVersionId'] = values['productVersionId'];
        }
        if (values['uomCode'] != null) {
          given['uomCode'] = values['uomCode'];
        }
      }
      return request('crop_treatment', '/zones/$zoneId/treatments', {...given, 'appliedAt': observedAt});
    case OpsAction.scouting:
      return request('crop_observation', '/crop-observations',
          {...given, 'id': id, 'observedAt': observedAt});
    default:
      return request('harvest_report', '/harvest-reports',
          {...given, 'id': id, 'observedAt': observedAt});
  }
}

/// Computes the re-entry allowed timestamp when `reiHours` > 0 is present.
DateTime? computeReentryAllowedAt(DateTime appliedAt, Object? rawReiHours) {
  if (rawReiHours == null) return null;
  final hours = num.tryParse('$rawReiHours');
  if (hours == null || !hours.isFinite || hours <= 0) return null;
  final seconds = (hours * 3600).ceil();
  return appliedAt.add(Duration(seconds: seconds));
}

/// Deterministic lot code matching backend `ProductionLotService.lotCode`.
/// Returns null for non-harvest actions.
String? deterministicLotCode(OpsAction action, Map<String, Object?> body) {
  final id = body['id'] as String?;
  if (id == null || id.length < 8) return null;
  final shortId = id.substring(0, 8).toUpperCase();
  if (action == OpsAction.palmHarvest) {
    final day = (body['harvestDate'] as String?)?.replaceAll('-', '');
    if (day == null || day.length != 8) return null;
    return 'PALM-$day-$shortId';
  }
  if (action == OpsAction.harvest) {
    final raw = body['observedAt'] as String?;
    if (raw == null) return null;
    final dt = DateTime.tryParse(raw);
    if (dt == null) return null;
    final y = dt.year.toString().padLeft(4, '0');
    final m = dt.month.toString().padLeft(2, '0');
    final d = dt.day.toString().padLeft(2, '0');
    return 'HARV-$y$m$d-$shortId';
  }
  return null;
}

/// Zones cached for one block (empty when unknown).
List<Map<String, Object?>> zonesOfBlock(List<Map<String, Object?>> blocks, String? blockId) {
  if (blockId == null) return const [];
  final block = blocks.where((b) => b['id'] == blockId).firstOrNull;
  final raw = block?['zones'];
  if (raw is! List) return const [];
  return [
    for (final item in raw)
      if (item is Map) Map<String, Object?>.from(item),
  ];
}

/// Resolves the palm harvest zoneId: single-zone blocks auto-fill; multi-zone blocks require picking one.
bool palmZoneMissing(List<Map<String, Object?>> blocks, Map<String, Object?> values) {
  final zones = zonesOfBlock(blocks, values['blockId'] as String?);
  if (zones.length <= 1) return false;
  final picked = values['zoneId'] as String?;
  return picked == null || picked.isEmpty || !zones.any((z) => z['id'] == picked);
}

/// Whether a shot for this row of the due list is still waiting to be sent from this device.
/// A refused shot is not waiting; it is in the conflict list.
bool shotWaiting(List<SyncRecord> records, Map<String, Object?> row) => records.any((r) {
  if (r.recordType != 'livestock_event' || r.syncStatus == 'synced' || r.syncStatus == 'conflict') return false;
  final body = r.payload['body'] as Map? ?? const {};
  if (body['disease'] == null || body['disease'] != row['disease']) return false;
  if (row['animalId'] case final animalId?) return (body['animalIds'] as List?)?.contains(animalId) ?? false;
  return body['groupId'] == row['groupId'] && ((body['untaggedHeads'] as num?) ?? 0) > 0;
});

/// The next dose the server gives for the heads of this shot, from the downloaded due list. Null unless every
/// picked animal, and the untagged heads if any are entered, has a row with the same dose. A row with a shot
/// still waiting to be sent is out of date, so it gives none.
String? suggestedDose(
  Map<String, Object?>? dueList,
  List<SyncRecord> records,
  Map<String, Object?> values,
) {
  final animals = values['animalIds'] as List<String>? ?? const [];
  final targets = <String?>[
    ...animals,
    if ((num.tryParse('${values['untaggedHeads']}') ?? 0) > 0) null,
  ];
  final byTarget = {
    for (final row in (dueList?['rows'] as List? ?? const []).cast<Map<String, Object?>>())
      if (row['disease'] == values['disease'] && row['groupId'] == values['groupId'])
        row['animalId'] as String?: row,
  };
  final doses = <Object?>{
    for (final target in targets)
      if (byTarget[target] case final row? when !shotWaiting(records, row)) row['dose'] else null,
  };
  return doses.length == 1 ? doses.single as String? : null;
}

/// Last day of a zone's pre-harvest interval, or null when harvest is allowed: the date the server last
/// sent, or a treatment still waiting to be sent from this device.
String? phiHoldUntil({
  required List<Map<String, Object?>> zones,
  required List<SyncRecord> records,
  required String zoneId,
  required DateTime now,
}) {
  String day(DateTime d) => d.toIso8601String().substring(0, 10);
  final until = <String>[
    for (final z in zones)
      if (z['id'] == zoneId && z['activePhiUntilDate'] != null) z['activePhiUntilDate']! as String,
  ];
  for (final r in records) {
    if (r.recordType != 'crop_treatment' || r.syncStatus == 'synced' || r.payload['group'] != zoneId) continue;
    final body = r.payload['body']! as Map;
    final applied = DateTime.parse(body['appliedAt']! as String).toLocal();
    until.add(day(DateTime.utc(applied.year, applied.month, applied.day + (body['phiDays']! as int))));
  }
  until.sort();
  return until.isEmpty || until.last.compareTo(day(now)) < 0 ? null : until.last;
}

/// What "Repeat last entry" may copy. Only picks and planned amounts: never dates,
/// times, notes or measured values, so a reading is never carried to another day.
const _repeatKeys = <OpsAction, List<String>>{
  OpsAction.feed: ['groupId', 'itemId', 'item', 'quantity', 'uom'],
  OpsAction.irrigation: ['zoneId', 'lineId', 'durationMin'],
};

/// The part of [values] worth remembering; a blank stays out, it is never 0.
Map<String, Object?> lastEntryDefaults(OpsAction action, Map<String, Object?> values) => {
  for (final key in _repeatKeys[action] ?? const <String>[])
    if (values[key] != null && values[key] != '') key: values[key],
};
