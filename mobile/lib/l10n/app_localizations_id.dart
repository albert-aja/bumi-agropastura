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

  @override
  String get actionIrrigationPlan => 'Rencanakan irigasi';

  @override
  String get actionBirthDeath => 'Kelahiran / Kematian';

  @override
  String get actionMovement => 'Pindahkan kelompok';

  @override
  String get opsSave => 'Simpan';

  @override
  String get opsSaved => 'Tersimpan. Akan disinkronkan.';

  @override
  String get opsInvalid => 'Isi dengan nilai yang benar.';

  @override
  String get opsNoChoices => 'belum ada data. Sambungkan sekali.';

  @override
  String get opsHeld =>
      'Dalam karantina atau masa henti obat. Susu, telur, ternak, dan pemindahan keluar bisa ditolak.';

  @override
  String get opsReadingReplaces =>
      'Menyimpan akan mengganti catatan zona pada hari itu. Isi semua nilai yang ada.';

  @override
  String get opsFieldZoneId => 'Zona';

  @override
  String get opsFieldLineId => 'Jalur irigasi';

  @override
  String get opsFieldGroupId => 'Kelompok ternak';

  @override
  String get opsFieldAnimalId => 'Hewan bertanda';

  @override
  String get opsNoTag => 'Bukan hewan bertanda';

  @override
  String get opsFieldToPenId => 'Kandang tujuan';

  @override
  String get opsFieldDate => 'Tanggal';

  @override
  String get opsFieldRainfallMm => 'Curah hujan (mm)';

  @override
  String get opsFieldTempMaxC => 'Suhu maksimum (°C)';

  @override
  String get opsFieldEt0Mm => 'ET0 (mm)';

  @override
  String get opsFieldSoilMoistureMm => 'Kelembapan tanah (mm)';

  @override
  String get opsFieldDurationMin => 'Durasi (menit)';

  @override
  String get opsFieldVolumeL => 'Volume (L)';

  @override
  String get opsFieldPlannedDepthMm => 'Kedalaman rencana (mm)';

  @override
  String get opsFieldProblem => 'Hama atau penyakit';

  @override
  String get opsFieldSeverity => 'Tingkat keparahan';

  @override
  String get opsFieldEcMsCm => 'EC (mS/cm)';

  @override
  String get opsFieldPh => 'pH';

  @override
  String get opsFieldDoMgL => 'Oksigen terlarut (mg/L)';

  @override
  String get opsFieldWaterTempC => 'Suhu air (°C)';

  @override
  String get opsFieldQuantity => 'Jumlah';

  @override
  String get opsFieldWeightKg => 'Bobot rata-rata (kg)';

  @override
  String get opsFieldUom => 'Satuan';

  @override
  String get opsFieldGrade => 'Mutu';

  @override
  String get opsFieldNote => 'Catatan';

  @override
  String get opsFieldItem => 'Pakan, obat, atau vaksin';

  @override
  String get opsFieldType => 'Jenis';

  @override
  String get opsFieldWithdrawalDays =>
      'Masa henti obat, hari (0 jika tidak ada)';

  @override
  String get opsFieldProduct => 'Produk';

  @override
  String get opsFieldHead => 'Jumlah ekor';

  @override
  String get opsOptLow => 'Rendah';

  @override
  String get opsOptMedium => 'Sedang';

  @override
  String get opsOptHigh => 'Tinggi';

  @override
  String get opsOptHealth => 'Pemeriksaan';

  @override
  String get opsOptTreatment => 'Pengobatan';

  @override
  String get opsOptVaccination => 'Vaksinasi';

  @override
  String get opsOptBirth => 'Kelahiran';

  @override
  String get opsOptMortality => 'Kematian';

  @override
  String get opsOptMilk => 'Susu';

  @override
  String get opsOptEgg => 'Telur';

  @override
  String get opsOptLiveAnimal => 'Ternak hidup';

  @override
  String get opsOptBunch => 'Tandan';

  @override
  String get opsOptCrate => 'Peti';

  @override
  String get opsOptPiece => 'Butir/buah';

  @override
  String get actionEquipment => 'Alat & Fasilitas';

  @override
  String get actionEngineHours => 'Jam mesin';

  @override
  String get actionFuel => 'Bahan bakar';

  @override
  String get actionMaintenance => 'Perawatan';

  @override
  String get actionEquipmentFault => 'Kerusakan / Perbaikan';

  @override
  String get equipmentSearch => 'Cari kode, nama, atau lokasi';

  @override
  String get equipmentEmpty =>
      'Alat tidak ditemukan. Sambungkan sekali untuk mengunduh.';

  @override
  String get equipmentOperational => 'Siap pakai';

  @override
  String get equipmentUnderRepair => 'Dalam perbaikan';

  @override
  String get equipmentRetired => 'Tidak dipakai';

  @override
  String equipmentHours(String hours) {
    return '$hours jam';
  }

  @override
  String get opsFieldEquipmentId => 'Alat atau fasilitas';

  @override
  String get opsFieldEngineHours => 'Angka hour meter';

  @override
  String get opsFieldFuelLitres => 'Bahan bakar diisi (L)';

  @override
  String get opsFieldDescription => 'Yang dikerjakan atau ditemukan';

  @override
  String get opsFieldBackInService => 'Sudah bisa dipakai';

  @override
  String get opsOptBreakdown => 'Kerusakan';

  @override
  String get opsOptRepair => 'Perbaikan';

  @override
  String get actionFarmMap => 'Peta kebun';

  @override
  String get actionScan => 'Pindai label QR';

  @override
  String get mapEmpty => 'Belum ada peta. Sambungkan sekali untuk mengunduh.';

  @override
  String get mapMyLocation => 'Lokasi saya';

  @override
  String mapArea(String hectares) {
    return '$hectares ha';
  }

  @override
  String get scanNotBumi => 'Bukan label Bumi.';

  @override
  String get scanUnknown =>
      'Tidak ditemukan di kebun ini. Sinkronkan lalu coba lagi.';

  @override
  String get scanNoCamera => 'Kamera tidak tersedia. Izinkan akses kamera.';

  @override
  String get compareSent => 'Yang Anda kirim';

  @override
  String get compareServer => 'Di server sekarang';

  @override
  String get compareNothing => 'Belum ada rincian terbaru.';

  @override
  String get compareHold => 'Penahanan';

  @override
  String get compareQuarantine => 'Karantina';

  @override
  String compareWithdrawal(String date) {
    return 'Masa henti obat sampai $date';
  }

  @override
  String get stockSearch => 'Cari kode atau nama';

  @override
  String get stockEmpty => 'Belum ada data stok.';

  @override
  String stockBalance(String available, String onHand, String uom) {
    return 'Tersedia: $available $uom · Di gudang: $onHand $uom';
  }

  @override
  String stockExpired(String qty, String uom) {
    return 'Kedaluwarsa: $qty $uom';
  }

  @override
  String stockQueued(String qty, String uom) {
    return 'Menunggu dikirim: $qty $uom';
  }

  @override
  String get stockItem => 'Barang';

  @override
  String get stockUsedFor => 'Dipakai untuk';

  @override
  String get stockTarget => 'Yang mana';

  @override
  String get stockWorkOrder => 'Perintah kerja';

  @override
  String get stockOverAvailable =>
      'Melebihi stok tersedia terakhir. Server mungkin menolaknya.';

  @override
  String get stockNoAccess =>
      'Anda tidak punya akses untuk mencatat pemakaian stok.';

  @override
  String get stockUnconfirmed =>
      'Tidak ada jawaban dari server. Periksa saldo stok sebelum memasukkan ulang, lalu buang catatan ini.';

  @override
  String get menuTooltip => 'Menu';

  @override
  String get seeAll => 'Lihat semua';

  @override
  String get loginHeadline =>
      'Tanaman, ternak, dan bukti lapangan — dalam satu tempat.';

  @override
  String get actionCropTreatment => 'Perlakuan Tanaman (Semprot)';

  @override
  String get opsFieldProductName => 'Nama produk';

  @override
  String get opsFieldPhiDays => 'Hari tunggu sebelum panen (PHI)';

  @override
  String get alertPhiHoldActive => 'Masa tunggu panen berlaku';

  @override
  String get alertPhiConflictOnHarvest => 'Panen dalam masa tunggu';

  @override
  String get alertRetroactivePhi => 'Semprot dicatat setelah panen';

  @override
  String get alertRetroactiveWithdrawal =>
      'Hasil ternak keluar saat masa henti obat';

  @override
  String get alertFaunaHeatMild => 'Risiko cekaman panas ringan';

  @override
  String get alertFaunaHeatCritical => 'Risiko cekaman panas kritis';

  @override
  String get alertOvercrowding => 'Kandang mulai terlalu padat';

  @override
  String get alertBatchSplitDue => 'Kelompok ternak perlu dipecah';

  @override
  String opsPhiHold(String date) {
    return 'Masa tunggu panen sampai $date. Panen ini akan ditahan untuk diperiksa.';
  }
}
