# Mobile Release & Hardening Runbook (Android & iOS)

This runbook covers production release signing, backup exclusion, and SQLCipher verification for the Bumi Agropastura mobile app (`mobile/`).

> **Security rule:** Never commit `*.jks`, `*.keystore`, `mobile/android/key.properties`, or real Firebase service-account keys to git. Both the root `.gitignore` and `mobile/android/.gitignore` block these files.

---

## 1. Android Upload Keystore Generation

Generate the production upload keystore once in a secure vault-backed workstation:

```bash
keytool -genkey -v \
  -keystore bumi-upload.jks \
  -storetype JKS \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000 \
  -alias bumi-upload
```

Store `bumi-upload.jks`, the store password, key alias, and key password in the team password manager / secret vault (and back up an offline copy).

---

## 2. Wiring Android Release Signing

### Local release build

Copy the non-secret template and fill in real values:

```bash
cp mobile/android/key.properties.example mobile/android/key.properties
```

`mobile/android/app/build.gradle.kts` enforces **fail-closed signing**: `assembleRelease` and `bundleRelease` fail immediately if signing values are missing, so a release artifact is never signed with the debug key.

### CI/CD release build

Omit `key.properties` and inject these secrets as environment variables:

- `BUMI_KEYSTORE_FILE` (absolute path to decoded keystore in the runner temp directory)
- `BUMI_KEYSTORE_PASSWORD`
- `BUMI_KEY_ALIAS`
- `BUMI_KEY_PASSWORD`

### Build and verify signed `.aab`

```bash
cd mobile
flutter build appbundle --release
keytool -printcert -jarfile build/app/outputs/bundle/release/app-release.aab
```

Confirm the printed certificate fingerprint matches the production upload key (never `CN=Android Debug`).

---

## 3. Android Backup Exclusion Verification

`mobile/android/app/src/main/AndroidManifest.xml` sets:

- `android:allowBackup="false"`
- `android:fullBackupContent="false"`
- `android:dataExtractionRules="@xml/data_extraction_rules"`

`mobile/android/app/src/main/res/xml/data_extraction_rules.xml` excludes `root`, `file`, `database`, `sharedpref`, and `external` from both `cloud-backup` and `device-transfer`. This keeps `bumi_agropastura.db` (plus `-wal` / `-shm`), session state, and PIN material off cloud backups and device transfers.

---

## 4. iOS SQLCipher & Backup Exclusion Verification (macOS)

The mobile app uses `sqflite_sqlcipher` to encrypt `bumi_agropastura.db`. After opening the database, `LocalDatabase.open` invokes the native MethodChannel `com.bumi.agropastura/backup_exclusion` in `mobile/ios/Runner/AppDelegate.swift`, which sets `URLResourceValues.isExcludedFromBackup = true` (`NSURLIsExcludedFromBackupKey`) on:

- `bumi_agropastura.db`
- `bumi_agropastura.db-wal` (if present)
- `bumi_agropastura.db-shm` (if present)

`mobile/ios/Podfile` enforces:

- Consistent `IPHONEOS_DEPLOYMENT_TARGET = 13.0` across pods.
- `SQLITE_HAS_CODEC=1` preprocessor definition for `sqflite_sqlcipher` / `SQLCipher`.
- Stripping bare `-lsqlite3` / `-lsqlite3.0` linker flags when `SQLCipher` is linked so system SQLite cannot collide with SQLCipher.

Run on macOS to verify before cutting an iOS release:

```bash
cd mobile
flutter pub get
cd ios && pod install && cd ..
flutter build ios --no-codesign
```

To confirm `NSURLIsExcludedFromBackupKey` on a simulator/device build, inspect the database file attributes after first login/open using Xcode Container Download or `xattr -l` on the simulator container's `bumi_agropastura.db`.
