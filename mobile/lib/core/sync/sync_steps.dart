import 'package:dio/dio.dart';

/// One download of a sync. A step that fails does not stop the others.
class SyncStep {
  const SyncStep(this.name, this.run);

  final String name;
  final Future<void> Function() run;
}

/// Why the remaining steps were not tried.
enum SyncStop { serverUnreachable, signInNeeded, cancelled }

class SyncReport {
  const SyncReport({this.failed = const {}, this.stop});

  final Set<String> failed;
  final SyncStop? stop;

  bool get complete => stop == null && failed.isEmpty;
}

/// Runs the steps in order. No connection or a refused sign-in ends the run, since
/// every later step would fail the same way.
Future<SyncReport> runSteps(List<SyncStep> steps, {bool Function()? stillCurrent}) async {
  final failed = <String>{};
  for (final step in steps) {
    if (stillCurrent?.call() == false) {
      return SyncReport(failed: failed, stop: SyncStop.cancelled);
    }
    try {
      await step.run();
    } on DioException catch (e) {
      failed.add(step.name);
      // a late reply still means the server is there
      if (e.response == null && e.type != DioExceptionType.receiveTimeout) {
        return SyncReport(failed: failed, stop: SyncStop.serverUnreachable);
      }
      if (e.response?.statusCode == 401) return SyncReport(failed: failed, stop: SyncStop.signInNeeded);
    } catch (_) {
      failed.add(step.name);
    }
  }
  return SyncReport(failed: failed);
}
