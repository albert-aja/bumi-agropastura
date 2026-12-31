/// Wire models matching backend `/api/v1` DTOs.
class BootstrapFarm {
  const BootstrapFarm({
    required this.id,
    required this.organizationId,
    required this.code,
    required this.name,
    required this.timezone,
    required this.role,
    required this.scopes,
    required this.enabledModules,
    this.latitude,
    this.longitude,
    this.utmSrid,
  });

  final String id;
  final String organizationId;
  final String code;
  final String name;
  final String timezone;
  final String role;
  final List<String> scopes;
  final Map<String, bool> enabledModules;
  final double? latitude;
  final double? longitude;
  final int? utmSrid;

  bool get isSupervisorOrAbove =>
      role == 'supervisor' || role == 'manager' || role == 'owner';

  bool get isManagerOrAbove => role == 'manager' || role == 'owner';

  bool get isVet => role == 'vet';

  bool get isAgronomist => role == 'agronomist';

  bool get isSpecialist => isVet || isAgronomist;

  bool hasScope(String scope) =>
      scopes.contains('all') || scopes.contains(scope);

  bool isModuleEnabled(String moduleKey) => enabledModules[moduleKey] ?? false;

  factory BootstrapFarm.fromJson(Map<String, dynamic> json) => BootstrapFarm(
    id: json['id'] as String,
    organizationId: json['organizationId'] as String,
    code: json['code'] as String,
    name: json['name'] as String,
    timezone: json['timezone'] as String,
    role: json['role'] as String,
    scopes: (json['scopes'] as List<dynamic>? ?? const ['all'])
        .map((e) => e.toString())
        .toList(),
    enabledModules: (json['enabledModules'] as Map<String, dynamic>? ?? const {})
        .map((k, v) => MapEntry(k, v == true)),
    latitude: (json['latitude'] as num?)?.toDouble(),
    longitude: (json['longitude'] as num?)?.toDouble(),
    utmSrid: (json['utmSrid'] as num?)?.toInt(),
  );
}

class BootstrapResponse {
  const BootstrapResponse({
    required this.userId,
    required this.defaultLocale,
    required this.serverTime,
    required this.farms,
    this.displayName,
  });

  final String userId;
  final String defaultLocale;
  final DateTime serverTime;
  final List<BootstrapFarm> farms;
  final String? displayName;

  factory BootstrapResponse.fromJson(Map<String, dynamic> json) =>
      BootstrapResponse(
        userId: json['userId'] as String,
        defaultLocale: json['defaultLocale'] as String? ?? 'id',
        serverTime: DateTime.parse(json['serverTime'] as String),
        displayName: json['displayName'] as String?,
        farms: (json['farms'] as List<dynamic>? ?? const [])
            .map((e) => BootstrapFarm.fromJson(e as Map<String, dynamic>))
            .toList(),
      );
}

class AlertItem {
  const AlertItem({
    required this.id,
    this.zoneId,
    required this.code,
    required this.severity,
    required this.status,
    required this.message,
    this.details = const {},
    this.firstSeenDate,
    this.lastSeenDate,
    this.occurrenceCount = 1,
    this.resolvedAt,
  });

  final String id;
  /// Null for farm-level alerts, such as a fertilizer batch near its expiry date.
  final String? zoneId;
  final String code;
  final String severity;
  final String status;
  final String message;

  /// The values behind the message, used to word it in the reader's language.
  final Map<String, dynamic> details;
  final String? firstSeenDate;
  final String? lastSeenDate;
  final int occurrenceCount;
  final String? resolvedAt;

  factory AlertItem.fromJson(Map<String, dynamic> json) => AlertItem(
    id: json['id'] as String,
    zoneId: json['zoneId'] as String?,
    code: json['code'] as String,
    severity: json['severity'] as String,
    status: json['status'] as String,
    message: json['message'] as String,
    details: (json['details'] as Map?)?.cast<String, dynamic>() ?? const {},
    firstSeenDate: json['firstSeenDate'] as String?,
    lastSeenDate: json['lastSeenDate'] as String?,
    occurrenceCount: (json['occurrenceCount'] as num?)?.toInt() ?? 1,
    resolvedAt: json['resolvedAt'] as String?,
  );

  Map<String, Object?> toJson() => {
    'id': id,
    'zoneId': zoneId,
    'code': code,
    'severity': severity,
    'status': status,
    'message': message,
    'details': details,
    'firstSeenDate': firstSeenDate,
    'lastSeenDate': lastSeenDate,
    'occurrenceCount': occurrenceCount,
    'resolvedAt': resolvedAt,
  };
}

class AlertTransitionItem {
  const AlertTransitionItem({
    required this.id,
    required this.alertId,
    this.fromStatus,
    required this.toStatus,
    this.actorUserId,
    this.reason,
    this.createdAt,
  });

  final String id;
  final String alertId;
  final String? fromStatus;
  final String toStatus;
  final String? actorUserId;
  final String? reason;
  final DateTime? createdAt;

  factory AlertTransitionItem.fromJson(Map<String, dynamic> json) =>
      AlertTransitionItem(
        id: json['id'] as String,
        alertId: json['alertId'] as String,
        fromStatus: json['fromStatus'] as String?,
        toStatus: json['toStatus'] as String,
        actorUserId: json['actorUserId'] as String?,
        reason: json['reason'] as String?,
        createdAt: json['createdAt'] != null
            ? DateTime.tryParse(json['createdAt'].toString())
            : null,
      );
}
