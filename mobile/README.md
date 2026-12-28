# Bumi Agropastura mobile

## Release build

A release build needs your own signing key and a `https` server address.

1. Make the key once, outside this folder:
   `keytool -genkeypair -v -keystore <path>/bumi-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias bumi`
2. Create `android/key.properties` (ignored by git) with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`,
   or set `BUMI_KEYSTORE_FILE`, `BUMI_KEYSTORE_PASSWORD`, `BUMI_KEY_ALIAS` and `BUMI_KEY_PASSWORD`.
3. `flutter build apk --release --dart-define=API_BASE_URL=https://your-server/api/v1`

Keep the key and its password safe. Without it an installed app can never be updated.
