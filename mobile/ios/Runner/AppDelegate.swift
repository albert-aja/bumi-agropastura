import Flutter
import UIKit

@main
@objc class AppDelegate: FlutterAppDelegate, FlutterImplicitEngineDelegate {
  private static let backupChannelName = "com.bumi.agropastura/backup_exclusion"

  override func application(
    _ application: UIApplication,
    didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?
  ) -> Bool {
    return super.application(application, didFinishLaunchingWithOptions: launchOptions)
  }

  func didInitializeImplicitFlutterEngine(_ engineBridge: FlutterImplicitEngineBridge) {
    GeneratedPluginRegistrant.register(with: engineBridge.pluginRegistry)

    let registrar = engineBridge.pluginRegistry.registrar(forPlugin: "BackupExclusionChannel")
    if let messenger = registrar?.messenger() {
      let channel = FlutterMethodChannel(
        name: Self.backupChannelName,
        binaryMessenger: messenger
      )
      channel.setMethodCallHandler { call, result in
        guard call.method == "excludeFromBackup" else {
          result(FlutterMethodNotImplemented)
          return
        }
        guard
          let args = call.arguments as? [String: Any],
          let dbPath = args["path"] as? String,
          !dbPath.isEmpty
        else {
          result(FlutterError(
            code: "INVALID_ARGS",
            message: "Expected non-empty 'path' argument",
            details: nil
          ))
          return
        }
        Self.excludeDatabaseFilesFromBackup(basePath: dbPath)
        result(true)
      }
    }
  }

  /// Marks the SQLCipher database file and its WAL/SHM sidecars as excluded from
  /// iCloud and iTunes backups (NSURLIsExcludedFromBackupKey). Missing files are skipped safely.
  private static func excludeDatabaseFilesFromBackup(basePath: String) {
    let fileManager = FileManager.default
    let candidates = [basePath, "\(basePath)-wal", "\(basePath)-shm"]
    for path in candidates {
      guard fileManager.fileExists(atPath: path) else { continue }
      var url = URL(fileURLWithPath: path)
      var resourceValues = URLResourceValues()
      resourceValues.isExcludedFromBackup = true
      try? url.setResourceValues(resourceValues)
    }
  }
}
