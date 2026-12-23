// ignore: unused_import
import 'package:intl/intl.dart' as intl;
import 'app_localizations.dart';

// ignore_for_file: type=lint

/// The translations for Indonesian (`id`).
class AppLocalizationsId extends AppLocalizations {
  AppLocalizationsId([String locale = 'id']) : super(locale);

  @override
  String get appTitle => 'Bumi Agropastura';

  @override
  String get appSubtitle => 'Operasi Lapangan';

  @override
  String get loginTitle => 'Masuk';

  @override
  String get loginEmailLabel => 'Email';

  @override
  String get loginPasswordLabel => 'Kata Sandi';

  @override
  String get loginButton => 'Masuk';

  @override
  String get loginInvalid =>
      'Email atau kata sandi salah. Periksa kembali lalu coba lagi.';

  @override
  String get loginMissingConfig =>
      'URL/Kunci Supabase belum dikonfigurasi pada build ini.';

  @override
  String get loginOfflineHint =>
      'Offline? Buka sesi shift tersimpan dengan PIN.';

  @override
  String get pinUnlockTitle => 'Buka Sesi Shift';

  @override
  String get pinUnlockSubtitle =>
      'Masukkan PIN 4–6 digit untuk mengakses tugas tersimpan secara offline.';

  @override
  String get pinSetupTitle => 'Atur PIN Shift Offline';

  @override
  String get pinSetupSubtitle =>
      'Buat PIN 4–6 digit untuk membuka sesi offline selama shift lapangan.';

  @override
  String get pinLabel => 'PIN Shift';

  @override
  String get pinConfirmLabel => 'Konfirmasi PIN';

  @override
  String get pinUnlockButton => 'Buka';

  @override
  String get pinSaveButton => 'Simpan PIN';

  @override
  String get pinWrong => 'PIN salah. Coba lagi.';

  @override
  String get pinMismatch => 'PIN tidak cocok.';

  @override
  String get pinInvalidLength => 'PIN harus terdiri dari 4 hingga 6 angka.';

  @override
  String get pinGraceExpired =>
      'Masa shift offline berakhir. Sambungkan internet dan masuk kembali.';

  @override
  String get navMyWork => 'Kerja Saya';

  @override
  String get navTasks => 'Tugas';

  @override
  String get navFieldOps => 'Lapangan';

  @override
  String get navAlerts => 'Peringatan';

  @override
  String get syncOnline => 'Online';

  @override
  String get syncOffline => 'Offline';

  @override
  String syncQueued(int count) {
    return '$count antre';
  }

  @override
  String syncConflict(int count) {
    return '$count konflik';
  }

  @override
  String get syncAuthRequired => 'Masuk untuk sinkron';

  @override
  String get syncNowButton => 'Sinkronkan';

  @override
  String get syncRunning => 'Menyinkronkan...';

  @override
  String syncLastSynced(String time) {
    return 'Sinkron terakhir: $time';
  }

  @override
  String get farmSwitcherTitle => 'Kebun / Unit Aktif';

  @override
  String get farmNoAccess =>
      'Belum ada kebun atau unit yang ditugaskan ke akun Anda.';

  @override
  String get roleOwner => 'Pemilik';

  @override
  String get roleManager => 'Manajer';

  @override
  String get roleSupervisor => 'Supervisor';

  @override
  String get roleFieldOperator => 'Operator Lapangan';

  @override
  String get languageToggleLabel => 'EN / ID';

  @override
  String get logoutMenu => 'Keluar';

  @override
  String get logoutSafeTitle => 'Keluar dari akun?';

  @override
  String get logoutSafeBody =>
      'Data cache lokal dan token sesi akan dihapus dari perangkat ini.';

  @override
  String get logoutUnsyncedTitle => 'Ada Data Belum Tersinkron';

  @override
  String logoutUnsyncedBody(int count) {
    return 'Ada $count catatan belum tersinkron di perangkat ini. Keluar sekarang akan menghapusnya permanen.';
  }

  @override
  String get logoutCancel => 'Batal';

  @override
  String get logoutConfirm => 'Keluar';

  @override
  String get logoutForceDiscard => 'Hapus & Keluar';

  @override
  String get homeGreeting => 'Ringkasan Hari Ini';

  @override
  String get homePendingQueue => 'Antrean';

  @override
  String get homeConflicts => 'Konflik';

  @override
  String get homeOpenAlerts => 'Peringatan Aktif';

  @override
  String get homeZonesCount => 'Zona';

  @override
  String get homeQuickActions => 'Aksi Cepat Lapangan';

  @override
  String get homeRecentAlerts => 'Peringatan Aktif';

  @override
  String get homeNoAlerts => 'Tidak ada peringatan aktif untuk unit ini.';

  @override
  String get homeAuthPauseBanner =>
      'Sinkronisasi dijeda: perbarui login Anda sebelum mengirim catatan lapangan.';

  @override
  String get tasksTitle => 'Tugas Ditugaskan';

  @override
  String get fieldOpsTitle => 'Operasi Lapangan';

  @override
  String get fieldOpsSubtitle =>
      'Aksi disaring sesuai modul aktif unit dan cakupan peran Anda.';

  @override
  String get fieldOpsCropSection => 'Tanaman, Kebun & Hidroponik';

  @override
  String get fieldOpsLivestockSection => 'Operasi Peternakan';

  @override
  String get fieldOpsResourceSection => 'Sumber Daya & Inspeksi';

  @override
  String get actionDailyReading => 'Pengukuran Harian';

  @override
  String get actionActualIrrigation => 'Catat Irigasi Aktual';

  @override
  String get actionScouting => 'Pengamatan Tanaman';

  @override
  String get actionHarvest => 'Laporan Panen';

  @override
  String get actionFeedLog => 'Catatan Pakan';

  @override
  String get actionWeight => 'Timbang Ternak';

  @override
  String get actionHealth => 'Kesehatan & Perawatan';

  @override
  String get actionLivestockOutput => 'Produksi Susu / Telur / Daging';

  @override
  String get actionStockLookup => 'Cek Stok';

  @override
  String get actionConsumption => 'Catat Pemakaian';

  @override
  String get actionInspection => 'Inspeksi Lapangan';

  @override
  String get actionIssueReport => 'Laporkan Masalah';

  @override
  String get actionComingSoon => 'Tersedia pada fase mobile berikutnya.';

  @override
  String get alertsTitle => 'Peringatan & Anomali';

  @override
  String get alertsEmpty => 'Tidak ada peringatan terbuka atau diakui.';

  @override
  String get alertsViewOnlyNote =>
      'Operator lapangan dapat melihat peringatan dan melapor masalah. Hanya supervisor atau manajer yang dapat mengakui atau menyelesaikan peringatan.';

  @override
  String get alertsAcknowledge => 'Akui';

  @override
  String get alertsResolve => 'Selesaikan';

  @override
  String get alertsResolveDialogTitle => 'Selesaikan Peringatan';

  @override
  String get alertsResolveReasonLabel => 'Alasan Penyelesaian (wajib)';

  @override
  String get alertsResolveReasonRequired =>
      'Masukkan alasan yang tidak kosong untuk menyelesaikan peringatan ini.';

  @override
  String get alertsAckDialogTitle => 'Akui Peringatan';

  @override
  String get alertsAckNoteLabel => 'Catatan (opsional)';

  @override
  String get alertsActionSubmit => 'Konfirmasi';

  @override
  String get alertsStatusOpen => 'TERBUKA';

  @override
  String get alertsStatusAcknowledged => 'DIAKUI';

  @override
  String get alertsStatusResolved => 'SELESAI';

  @override
  String get alertsSeverityCritical => 'KRITIS';

  @override
  String get alertsSeverityWarning => 'PERINGATAN';

  @override
  String get alertsSeverityInfo => 'INFO';

  @override
  String get triStateMissing => 'Belum dicatat (missing)';

  @override
  String get triStateMeasured => 'Terukur';

  @override
  String get triStateEstimated => 'Estimasi';

  @override
  String get triStateMarkMissing => 'Tandai missing';

  @override
  String get triStateEnterValue => 'Catat nilai';

  @override
  String get triStateValueHint => 'Masukkan angka (0 valid)';

  @override
  String get triStateMissingHelper =>
      'Kosong berarti data hilang. Tidak pernah dicatat sebagai 0.';

  @override
  String get commonCancel => 'Batal';

  @override
  String get commonClose => 'Tutup';

  @override
  String get commonRetry => 'Coba Lagi';

  @override
  String get commonOfflineMode => 'Bekerja offline dari data tersimpan';

  @override
  String get myWorkTitle => 'Pekerjaan saya hari ini';

  @override
  String get myWorkEmpty => 'Tidak ada perintah kerja terbuka untuk Anda.';

  @override
  String get tasksEmpty =>
      'Belum ada perintah kerja. Tarik ke bawah untuk memuat.';

  @override
  String get workStatusAssigned => 'Belum mulai';

  @override
  String get workStatusInProgress => 'Sedang dikerjakan';

  @override
  String get workStatusCompleted => 'Selesai';

  @override
  String get workStatusCancelled => 'Dibatalkan';

  @override
  String get workOverdue => 'Terlambat';

  @override
  String get workPriorityHigh => 'Prioritas tinggi';

  @override
  String workDue(String date) {
    return 'Tenggat $date';
  }

  @override
  String get workDetailTitle => 'Perintah kerja';

  @override
  String get workNotFound => 'Perintah kerja tidak ditemukan.';

  @override
  String get workStart => 'Mulai kerja';

  @override
  String get workComplete => 'Selesaikan kerja';

  @override
  String get workNoteLabel => 'Catatan penyelesaian (opsional)';

  @override
  String get workChecklist => 'Daftar periksa';

  @override
  String get workOptional => 'Opsional';

  @override
  String get workRequiredOpen => 'Selesaikan semua butir wajib dulu.';

  @override
  String get workNotYours => 'Ditugaskan ke orang lain.';

  @override
  String workStartedAt(String time) {
    return 'Mulai $time';
  }

  @override
  String workCompletedAt(String time) {
    return 'Selesai $time';
  }

  @override
  String get photoAdd => 'Ambil foto';

  @override
  String photoQueued(int count) {
    return '$count foto menunggu diunggah';
  }

  @override
  String get photoFailed => 'Foto gagal diambil.';

  @override
  String get reportTitle => 'Laporan baru';

  @override
  String get reportChoose => 'Pilih formulir';

  @override
  String get reportNoTemplates =>
      'Belum ada formulir. Sambungkan sekali untuk mengunduh.';

  @override
  String get reportLocationAdd => 'Tambahkan lokasi saya';

  @override
  String reportLocation(int accuracy) {
    return 'Lokasi ditambahkan (±$accuracy m)';
  }

  @override
  String get reportLocationFailed =>
      'Lokasi tidak tersedia. Periksa GPS dan izin.';

  @override
  String get reportSubmit => 'Simpan laporan';

  @override
  String get reportSaved => 'Laporan tersimpan. Akan disinkronkan.';

  @override
  String get reportRequired => 'Jawaban ini wajib diisi.';

  @override
  String get reportUnanswered => 'Belum dijawab';

  @override
  String get reportYes => 'Ya';

  @override
  String get reportNo => 'Tidak';

  @override
  String get syncTitle => 'Sinkronisasi';

  @override
  String get syncNow => 'Sinkronkan sekarang';

  @override
  String get syncNoProblems => 'Tidak ada masalah sinkronisasi.';

  @override
  String get syncDiscard => 'Buang';

  @override
  String get syncItemStart => 'Mulai kerja';

  @override
  String get syncItemChecklist => 'Butir periksa';

  @override
  String get syncItemComplete => 'Selesaikan kerja';

  @override
  String get syncItemReport => 'Laporan lapangan';

  @override
  String get syncItemPhoto => 'Foto';
}
