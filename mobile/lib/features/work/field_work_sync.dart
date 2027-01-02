import 'package:dio/dio.dart';
import 'package:flutter/foundation.dart' show protected;
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/db/local_database.dart';
import '../../core/sync/attachment_uploader.dart';
import '../../core/sync/sync_engine.dart';
import '../../core/sync/sync_steps.dart';
import '../care/care_cue.dart';
import '../livestock/parasite_control_cue.dart';
import '../farm_context/farm_context_provider.dart';
import '../../core/network/fire_models.dart';
import 'field_work_state.dart';
import 'phone_cache.dart';
import 'work_models.dart';

/// One pass of the field work sync.
mixin FieldWorkSync on StateNotifier<FieldWorkState> {
  @protected
  SessionController get session;
  @protected
  SessionState get sessionState;
  @protected
  Future<LocalDatabase> get database;
  @protected
  String nowIso();
  Future<void> load();

  Future<void> syncOnce({bool forceImmediate = false}) async {
    final farm = sessionState.activeFarm;
    final userId = sessionState.userId;
    if (farm == null || userId == null) return;
    final session = this.session;
    final db = await database;
    bool current() => mounted && session.isSyncCurrent(userId);
    if (!await session.ensureFreshToken() || !current()) {
      await session.refreshCounts();
      if (mounted) await load();
      return;
    }
    final api = session.syncClient(userId);
    final farms = sessionState.farms;

    Future<void> send() async {
      final queued = await db.unsyncedRecords(userId: userId);
      await SyncEngine(
        db: db,
        tokenRefresher: _Ready(),
        transport: api,
        userId: userId,
        stillCurrent: current,
      ).flushQueue(forceImmediate: forceImmediate);
      await keepSent(db, queued);
      await AttachmentUploader(db: db, transport: api, userId: userId, stillCurrent: current).flush();
    }

    final steps = <SyncStep>[
      SyncStep('send', send),
      for (final f in farms)
        SyncStep('alerts:${f.id}', () async {
          final alerts = await api.openAlerts(f.id);
          if (current()) {
            await db.replaceAlerts(f.id, [for (final a in alerts) a.toJson()], DateTime.now());
          }
        }),
      SyncStep('field_ops', () async {
        if (farm.isModuleEnabled('field_ops')) {
          await db.cacheDocs(
            farm.id,
            'work_order',
            await api.workOrders(farm.id),
          );
          await db.cacheDocs(
            farm.id,
            'report_template',
            await api.reportTemplates(farm.id),
          );
          if (farm.hasScope('field_ops')) {
            try {
              await db.cacheDocs(
                farm.id,
                'contractor_job',
                await api.listContractorJobs(farm.id),
              );
            } catch (_) {
              // an older server has no contractor-jobs endpoint yet
            }
          }
        }
      }),
      SyncStep('crop', () async {
        if (farm.hasScope('crop') &&
            (farm.isModuleEnabled('crop_plantation') ||
                farm.isModuleEnabled('horticulture_hydroponics'))) {
          await db.cacheDocs(
            farm.id,
            'irrigation_line',
            await api.irrigationLines(farm.id),
          );
          // zones carry the pre-harvest hold date, which a just-sent treatment changes
          await db.cacheZones(farm.id, await api.zones(farm.id), DateTime.now());
        }
      }),
      SyncStep('phone_cache', () async {
        final water = farm.hasScope('crop') &&
            farm.hasScope('water') &&
            (farm.isModuleEnabled('crop_plantation') ||
                farm.isModuleEnabled('horticulture_hydroponics'));
        final livestock = farm.hasScope('livestock') && farm.isModuleEnabled('livestock');
        if (water || livestock) {
          await pullPhoneCache(api: api, db: db, farmId: farm.id, syncedAt: nowIso());
        }
      }),
      SyncStep('parasite_cues', () async {
        if (farm.hasScope('livestock') && farm.isModuleEnabled('livestock')) {
          await pullParasiteCues(api: api, db: db, farmId: farm.id);
        }
      }),
      // every module's reminders, already limited by the server to this person's scope
      SyncStep('care_cues', () => pullCareCues(api: api, db: db, farmId: farm.id)),
      SyncStep('loss_rules', () async {
        if (!farm.isModuleEnabled('livestock') && !farm.isModuleEnabled('aquaculture')) return;
        try {
          await db.cacheDocs(farm.id, 'loss_rule', [
            for (final rule in await api.lossRules(farm.id)) {...rule, 'id': rule['lossType']},
          ]);
        } on DioException catch (e) {
          // an older server has no loss rules
          if (e.response?.statusCode != 404) rethrow;
        }
      }),
      SyncStep('palm', () async {
        if (farm.hasScope('crop') && farm.isModuleEnabled('crop_plantation')) {
          await db.cacheDocs(
            farm.id,
            'palm_block',
            await api.palmBlocks(farm.id),
          );
          try {
            await db.cacheDocs(
              farm.id,
              'open_load',
              await api.truckLoads(farm.id, open: true),
            );
            await db.cacheDocs(
              farm.id,
              'mill',
              await api.mills(farm.id),
            );
          } catch (_) {
            // an older server has no harvest reconciliation endpoints yet
          }
        }
      }),
      SyncStep('livestock', () async {
        if (farm.hasScope('livestock') && farm.isModuleEnabled('livestock')) {
          await db.cacheDocs(farm.id, 'pen', await api.pens(farm.id));
          await db.cacheDocs(
            farm.id,
            'animal_group',
            await api.animalGroups(farm.id),
          );
          await db.cacheDocs(farm.id, 'animal', await api.animals(farm.id));
          try {
            await db.cacheDocs(
              farm.id,
              'care_case',
              await api.fetchCareCases(farm.id),
            );
          } catch (_) {
            // an older server has no care-cases endpoint: keep cached list
          }
          try {
            final dueList = await api.vaccinationDue(farm.id);
            num? requiredDoses;
            num? shortfallDoses;
            try {
              final forecast = await api.vaccinationDemandForecast(farm.id);
              // Missing stock links stay null, never 0.
              for (final item in (forecast['items'] as List? ?? const [])) {
                if (item is! Map) continue;
                requiredDoses =
                    (requiredDoses ?? 0) + ((item['requiredDoses'] as num?) ?? 0);
                if (item['shortfallDoses'] case final num short) {
                  shortfallDoses = (shortfallDoses ?? 0) + short;
                }
              }
            } catch (_) {
              // an older server has no forecast: the due list still caches
            }
            await db.cacheDocs(farm.id, 'vaccination_due', [
              {
                ...dueList,
                'requiredDoses': requiredDoses,
                'shortfallDoses': shortfallDoses,
                'id': 'due',
                'syncedAt': nowIso(),
              },
            ]);
          } catch (_) {
            // an older server has no due list: that must not fail the sync
          }
          try {
            await db.cacheDocs(farm.id, 'digester', await api.digesters(farm.id));
            final lots = await api.manureLots(farm.id, available: true);
            final syncedAt = nowIso();
            await db.cacheDocs(farm.id, 'manure_lot', [
              for (final l in lots) {...l, 'syncedAt': syncedAt},
            ]);
          } catch (_) {
            // an older server has no manure/biogas endpoints yet
          }
        }
      }),
      SyncStep('equipment', () async {
        if (farm.hasScope('equipment') && farm.isModuleEnabled('field_ops')) {
          await db.cacheDocs(
            farm.id,
            'equipment',
            await api.equipment(farm.id),
          );
          try {
            final overview = await api.backupPowerOverview(farm.id);
            await db.cacheDocs(
              farm.id,
              'backup_power_overview',
              [{...overview, 'id': 'overview'}],
            );
          } catch (_) {
            // an older server has no backup-power endpoint yet
          }
        }
      }),
      SyncStep('aquaculture', () async {
        if (farm.isModuleEnabled('aquaculture') &&
            farm.hasScope('aquaculture')) {
          try {
            await db.cacheDocs(
              farm.id,
              'water_unit',
              await api.waterUnits(farm.id),
            );
            await db.cacheDocs(
              farm.id,
              'aqua_cohort',
              await api.aquaCohorts(farm.id),
            );
          } catch (_) {
            // an older server has no aquaculture routes: must not fail the sync
          }
        }
      }),
      SyncStep('inventory', () async {
        if (farm.isModuleEnabled('inventory')) {
          await db.cacheDocs(farm.id, 'stock', await api.stock(farm.id));
          try {
            final items = await api.invItems(farm.id);
            await db.cacheDocs(
              farm.id,
              'feed_item',
              items.where((i) => i['category'] == 'feed').toList(),
            );
            await db.cacheDocs(
              farm.id,
              'spray_item',
              items
                  .where((i) =>
                      i['cropProtectionProductId'] != null ||
                      i['category'] == 'crop_protection')
                  .toList(),
            );
          } catch (_) {
            // older server or failure: feeding form falls back to typed name
          }
          try {
            await db.cacheDocs(farm.id, 'stock_order', await api.stockOrders(farm.id));
            await db.cacheDocs(farm.id, 'inv_bin', await api.invBins(farm.id));
          } catch (_) {
            // older server: receiving stays hidden
          }
          try {
            await db.cacheDocs(farm.id, 'count_sheet', await api.countSheet(farm.id));
          } catch (_) {
            // older server: counting stays hidden
          }
        }
      }),
      SyncStep('dispatch', () async {
        if (!farm.isModuleEnabled('commerce_b2b') || !farm.hasScope('commerce')) return;
        try {
          final notes = await api.deliveryNotes(farm.id);
          await db.cacheDocs(farm.id, 'delivery_note', notes.where((n) => n['handedOver'] != true).toList());
        } catch (_) {
          // older server: handover stays empty
        }
      }),
      SyncStep('briefing', () async {
        final existing = await db.readDocs(farm.id, 'briefing_cache');
        final markers = <String, Map<String, Object?>>{
          for (final d in existing)
            if (d['id'] is String) d['id'] as String: Map<String, Object?>.from(d),
        };
        final crop = farm.isModuleEnabled('crop_plantation') || farm.isModuleEnabled('horticulture_hydroponics');
        if (crop && farm.hasScope('water')) {
          try {
            final plans = await api.irrigationPlans(farm.id, upcoming: false);
            await db.cacheDocs(
              farm.id,
              'briefing_plan',
              plans
                  .where((p) => p['status'] == 'suggested' || p['status'] == 'pending_approval')
                  .toList(),
            );
            markers['plans'] = {'id': 'plans', 'ok': true};
          } catch (_) {
            // keep prior marker or Unavailable on failure
          }
        } else {
          markers.remove('plans');
        }
        final needLivestock = farm.isModuleEnabled('livestock');
        final needAqua = farm.isModuleEnabled('aquaculture');
        if (needLivestock || needAqua) {
          final allowed = farm.isSupervisorOrAbove &&
              (!needLivestock || farm.hasScope('livestock')) &&
              (!needAqua || farm.hasScope('aquaculture'));
          if (!allowed) {
            markers.remove('feed_shortfalls');
          } else {
            try {
              final shortfalls = <Map<String, Object?>>[];
              if (needLivestock) {
                final res = await api.livestockUnsettledFeedings(farm.id);
                final list = (res['feedings'] as List?) ?? const [];
                for (var i = 0; i < list.length; i++) {
                  final item = list[i];
                  if (item is Map) {
                    shortfalls.add({
                      'id': 'lvs:${item['eventId'] ?? i}',
                      'name': item['groupName'],
                      'code': item['groupCode'],
                      'requestedKg': item['requestedKg'],
                      'issuedKg': item['issuedKg'],
                    });
                  }
                }
              }
              if (needAqua) {
                final res = await api.aquaUnsettledFeedings(farm.id);
                final list = (res['feedings'] as List?) ?? const [];
                for (var i = 0; i < list.length; i++) {
                  final item = list[i];
                  if (item is Map) {
                    shortfalls.add({
                      'id': 'aqua:${item['eventId'] ?? i}',
                      'name': item['cohortCode'],
                      'code': item['cohortCode'],
                      'requestedKg': item['requestedKg'],
                      'issuedKg': item['issuedKg'],
                    });
                  }
                }
              }
              await db.cacheDocs(farm.id, 'briefing_feed_shortfall', shortfalls);
              markers['feed_shortfalls'] = {'id': 'feed_shortfalls', 'ok': true};
            } catch (_) {
              // never cache a partial shortfall list when any enabled domain fails
            }
          }
        } else {
          markers.remove('feed_shortfalls');
        }
        try {
          final list = await api.shiftHandovers(farm.id, limit: 1);
          await db.cacheDocs(
            farm.id,
            'briefing_handover',
            list.take(1).toList(),
          );
          markers['handovers'] = {'id': 'handovers', 'ok': true};
        } catch (_) {
          // keep prior marker or Unavailable on failure
        }
        await db.cacheDocs(farm.id, 'briefing_cache', markers.values.toList());
      }),
      SyncStep('map', () async {
        await db.cacheDocs(farm.id, 'map', [
          {...await api.mapFeatures(farm.id), 'id': 'features'},
        ]);
      }),
      SyncStep('fire', () async {
        if (farm.isModuleEnabled('field_ops')) {
          try {
            await db.cacheDocs(farm.id, 'fire_summary', [
              {...await api.fireSummary(farm.id), 'id': 'summary'},
            ]);
          } catch (_) {
            // fire watch is extra: an older server or a failure must not fail the sync
          }
          try {
            final visits = await api.firePointVisits(farm.id);
            await db.cacheDocs(farm.id, 'fire_points', [
              {
                'id': 'points',
                'date': farmLocalDate(DateTime.now(), farm.timezone),
                'visits': visits,
              },
            ]);
          } catch (_) {
            // older server without patrol points
          }
        }
      }),
    ];

    try {
      final report = await runSteps(steps, stillCurrent: current);
      if (!current()) return;
      final reached = report.stop == null;
      if (reached) await session.recordServerContact();
      if (report.complete) {
        final now = DateTime.now().toUtc().toIso8601String();
        await db.setSetting('synced:${farm.id}', now);
      }
      // One refused download is not "offline": only a missing reply is.
      if (report.stop == SyncStop.serverUnreachable) session.setOnline(false);
      session.recordSyncResult(success: reached);
      if (reached) {
        await session.refreshWeather(farm.id);
        await session.refreshUnconfirmedModules(farm.id);
      }
    } finally {
      session.releaseSyncClient(api);
      api.close();
    }
    if (!current()) return;
    await session.reloadFarmData();
    await load();
  }
}

/// Writes accepted actions into the cached orders, so they stay visible even when
/// the refresh after sending fails on a weak connection.
Future<void> keepSent(LocalDatabase db, List<SyncRecord> queued) async {
  final waiting = {for (final r in await db.unsyncedRecords()) r.localId};
  final sent = queued.where((r) => !waiting.contains(r.localId)).toList();
  for (final farmId in {for (final r in sent) r.farmId}) {
    final orders = (await db.readDocs(
      farmId,
      'work_order',
    )).map(WorkOrder.fromJson).toList();
    final updated = applyPending(
      orders,
      sent.where((r) => r.farmId == farmId).toList(),
    );
    await db.cacheDocs(farmId, 'work_order', [
      for (final o in updated) o.toJson(),
    ]);
  }
}

/// The token was already refreshed by the caller.
class _Ready implements TokenRefresher {
  @override
  Future<bool> ensureFreshToken() async => true;
}
