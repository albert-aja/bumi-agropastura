import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_theme.dart';
import '../../l10n/app_localizations.dart';
import '../../widgets/ui/bumi_card.dart';
import '../../widgets/ui/bumi_status_badge.dart';

/// Quick offline-safe commissioning log actions triggered from the sheet.
enum CommissioningAction {
  logReading,
  batterySwap,
  cleaningInspection,
}

/// Evaluates whether a device has received a live (non-simulated) first packet.
/// Simulated traffic is NEVER treated as hardware-verified commissioning.
enum FirstPacketStatus {
  waiting,
  simulatedOnly,
  verifiedLive,
}

FirstPacketStatus evaluateFirstPacket(Map<String, Object?> device) {
  final rawTs = device['lastSeenAt'] as String?;
  final seen = rawTs == null ? null : DateTime.tryParse(rawTs);
  if (seen == null) return FirstPacketStatus.waiting;
  if (device['simulated'] == true) return FirstPacketStatus.simulatedOnly;
  return FirstPacketStatus.verifiedLive;
}

/// Streamlined, advisory-only commissioning card/sheet opened by `bumi://v1/device/{id}`.
/// Shows first-packet status, simulated provenance, install GPS pin, and quick maintenance actions.
/// Never sends downward hardware commands.
class DeviceCommissioningSheet extends StatelessWidget {
  const DeviceCommissioningSheet({
    super.key,
    required this.device,
    this.onAction,
    this.onPinCurrentGps,
  });

  final Map<String, Object?> device;
  final void Function(CommissioningAction action)? onAction;
  final VoidCallback? onPinCurrentGps;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final serial = (device['serial'] as String?) ?? '—';
    final typeCode = (device['typeCode'] as String?) ?? '—';
    final attachment = device['attachment'] as Map?;
    final targetName = (attachment?['targetName'] as String?) ?? '—';
    final lat = (attachment?['installLat'] as num?)?.toDouble();
    final lon = (attachment?['installLon'] as num?)?.toDouble();
    final landmark = attachment?['landmarkNote'] as String?;
    final volts = device['lastBatteryV'] as num?;
    final runway = device['batteryRunwayDays'] as num?;
    final rawSeen = device['lastSeenAt'] as String?;
    final seen = rawSeen == null ? null : DateTime.tryParse(rawSeen);
    final seenLabel = seen == null
        ? '—'
        : DateFormat('dd MMM yyyy, HH:mm').format(seen.toLocal());
    final packetStatus = evaluateFirstPacket(device);
    final hasPin = lat != null &&
        lon != null &&
        lat.isFinite &&
        lon.isFinite &&
        lat >= -90.0 &&
        lat <= 90.0 &&
        lon >= -180.0 &&
        lon <= 180.0;

    return SingleChildScrollView(
      padding: const EdgeInsets.all(AppSpace.screen),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          BumiCard(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  l10n.commTitle,
                  style: Theme.of(context).textTheme.titleMedium,
                ),
                const SizedBox(height: 4),
                Text(
                  '$serial · $typeCode',
                  style: Theme.of(context).textTheme.bodyMedium?.copyWith(
                        fontWeight: FontWeight.w600,
                      ),
                ),
                const SizedBox(height: 8),
                Wrap(
                  spacing: 8,
                  runSpacing: 6,
                  children: [
                    if (device['simulated'] == true)
                      BumiStatusBadge(
                        label: l10n.commSimulatedBadge,
                        tone: Tone.warning,
                      ),
                    if (packetStatus == FirstPacketStatus.verifiedLive)
                      BumiStatusBadge(
                        label: l10n.commPacketVerified,
                        tone: Tone.ok,
                      )
                    else if (packetStatus == FirstPacketStatus.simulatedOnly)
                      BumiStatusBadge(
                        label: l10n.commPacketSimulatedOnly,
                        tone: Tone.warning,
                      )
                    else
                      BumiStatusBadge(
                        label: l10n.commPacketWaiting,
                        tone: Tone.neutral,
                      ),
                  ],
                ),
                if (packetStatus == FirstPacketStatus.simulatedOnly) ...[
                  const SizedBox(height: 8),
                  Text(
                    l10n.commSimulatedWarning,
                    style: Theme.of(context).textTheme.bodySmall?.copyWith(
                          color: context.colors.warningDark,
                        ),
                  ),
                ],
                const SizedBox(height: 12),
                _row(l10n.commTargetLabel, targetName),
                _row(l10n.commFirstPacketLabel, seenLabel),
                _row(
                  l10n.commBatteryLabel,
                  volts == null ? '—' : '${volts.toStringAsFixed(2)} V',
                ),
                _row(
                  l10n.commRunwayLabel,
                  runway == null ? '—' : '${runway.floor()} d',
                ),
                _row(
                  l10n.devicePinTitle,
                  hasPin
                      ? '${lat.toStringAsFixed(5)}, ${lon.toStringAsFixed(5)}'
                      : '—',
                ),
                if (landmark != null && landmark.isNotEmpty)
                  _row(l10n.commLandmarkLabel, landmark),
                const SizedBox(height: 8),
                Text(
                  l10n.commAdvisoryNote,
                  style: Theme.of(context).textTheme.bodySmall?.copyWith(
                        color: context.colors.muted,
                      ),
                ),
              ],
            ),
          ),
          const SizedBox(height: 12),
          if (onPinCurrentGps != null)
            OutlinedButton.icon(
              onPressed: onPinCurrentGps,
              icon: const Icon(Icons.my_location),
              label: Text(l10n.commPinCurrentGps),
            ),
          if (onAction != null) ...[
            const SizedBox(height: 12),
            Wrap(
              spacing: 8,
              runSpacing: 8,
              children: [
                FilledButton.icon(
                  onPressed: () => onAction!(CommissioningAction.logReading),
                  icon: const Icon(Icons.sensors),
                  label: Text(l10n.commActionLogReading),
                ),
                OutlinedButton.icon(
                  onPressed: () => onAction!(CommissioningAction.batterySwap),
                  icon: const Icon(Icons.battery_charging_full),
                  label: Text(l10n.commActionBatterySwap),
                ),
                OutlinedButton.icon(
                  onPressed: () =>
                      onAction!(CommissioningAction.cleaningInspection),
                  icon: const Icon(Icons.cleaning_services),
                  label: Text(l10n.commActionCleaning),
                ),
              ],
            ),
          ],
        ],
      ),
    );
  }

  Widget _row(String label, String value) {
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 2),
      child: Row(
        mainAxisAlignment: MainAxisAlignment.spaceBetween,
        children: [
          Text(label),
          Flexible(
            child: Text(
              value,
              textAlign: TextAlign.end,
              style: const TextStyle(fontWeight: FontWeight.w500),
            ),
          ),
        ],
      ),
    );
  }
}
