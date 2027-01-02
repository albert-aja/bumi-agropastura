// ignore_for_file: deprecated_member_use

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
      'Masukkan PIN shift untuk mengakses tugas tersimpan secara offline.';

  @override
  String get pinSetupTitle => 'Atur PIN Shift Offline';

  @override
  String get pinSetupSubtitle =>
      'Buat PIN 6 digit untuk membuka sesi offline selama shift lapangan.';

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
  String get pinNewLength => 'PIN harus 6 digit.';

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
  String get switchPersonTitle => 'Ganti orang';

  @override
  String get switchPersonAdd => 'Tambah orang';

  @override
  String get switchPersonHint =>
      'Pilih siapa yang mengambil alih, lalu masukkan PIN Shift mereka sendiri. Catatan Anda yang belum terkirim tidak terlihat orang lain.';

  @override
  String get switchPersonEmpty =>
      'Belum ada orang lain di ponsel ini. Tambah orang: mereka masuk sekali dengan koneksi lalu membuat PIN Shift.';

  @override
  String get switchPersonFailed =>
      'Tidak bisa berganti. Periksa PIN; orang itu mungkin harus masuk secara online lagi.';

  @override
  String get roleOwner => 'Pemilik';

  @override
  String get roleManager => 'Manajer';

  @override
  String get roleSupervisor => 'Supervisor';

  @override
  String get roleFieldOperator => 'Operator Lapangan';

  @override
  String get roleVet => 'Dokter Hewan';

  @override
  String get roleAgronomist => 'Agronomis';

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
  String get actionManure => 'Kumpulkan Kotoran';

  @override
  String get actionDigesterFeed => 'Isi Digester';

  @override
  String get actionGasLog => 'Catat Gas & Listrik';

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
  String get handoverTitle => 'Serah terima';

  @override
  String get handoverPickNote => 'Surat jalan';

  @override
  String get handoverEmpty =>
      'Tidak ada surat jalan yang menunggu serah terima.';

  @override
  String get handoverNoAccess =>
      'Anda tidak punya akses ke dokumen pengiriman.';

  @override
  String get handoverSent => 'Dikirim';

  @override
  String get handoverReceiver => 'Nama penerima';

  @override
  String get handoverWeight => 'Berat diterima (kg)';

  @override
  String get handoverSignature => 'Tanda tangan penerima';

  @override
  String get handoverClear => 'Hapus tanda tangan';

  @override
  String get handoverPhoto => 'Foto pengiriman';

  @override
  String get handoverNoPhotoReason => 'Alasan tanpa foto';

  @override
  String get opsSave => 'Simpan';

  @override
  String get opsSaved => 'Tersimpan. Akan disinkronkan.';

  @override
  String opsSavedWithLot(String code) {
    return 'Tersimpan (lot $code). Akan disinkronkan.';
  }

  @override
  String get opsInvalid => 'Isi dengan nilai yang benar.';

  @override
  String get opsNoChoices => 'belum ada data. Sambungkan sekali.';

  @override
  String get opsHeld =>
      'Dalam karantina atau masa henti obat. Susu, telur, ternak, dan pemindahan keluar bisa ditolak.';

  @override
  String get opsReadingReplaces =>
      'Isi semua bacaan yang ada. Suhu minimum, kelembapan rata-rata, dan prakiraan ET0 yang kosong tidak mengubah nilai tersimpan.';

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
  String get opsFieldPenId => 'Kandang';

  @override
  String get opsFieldDigesterId => 'Digester biogas';

  @override
  String get opsFieldManureLotId => 'Lot kotoran ternak';

  @override
  String get opsFieldForm => 'Bentuk';

  @override
  String get opsFieldBasis => 'Dasar jumlah';

  @override
  String get opsFieldGasM3 => 'Gas (m³)';

  @override
  String get opsFieldElectricityKwh => 'Listrik (kWh)';

  @override
  String get opsFieldGasUse => 'Penggunaan gas';

  @override
  String get opsManureNoLots =>
      'Belum ada lot kotoran tersinkron. Lot yang dikumpulkan offline baru bisa dimasukkan setelah sinkronisasi.';

  @override
  String get opsManureAsOfSync => 'Stok sesuai sinkronisasi terakhir.';

  @override
  String get opsDigesterRetired => 'dipensiunkan';

  @override
  String get opsFieldDate => 'Tanggal';

  @override
  String get opsFieldRainfallMm => 'Curah hujan (mm)';

  @override
  String get opsFieldTempMaxC => 'Suhu maksimum (°C)';

  @override
  String get opsFieldTempMinC => 'Suhu minimum (°C)';

  @override
  String get opsFieldRhMeanPct => 'Kelembapan relatif rata-rata (%)';

  @override
  String get opsFieldEt0ForecastMm => 'Prakiraan ET0 hari berikutnya (mm)';

  @override
  String get opsFieldEt0Mm => 'ET0 (mm)';

  @override
  String get opsFieldSoilMoistureMm => 'Kelembapan tanah (mm)';

  @override
  String get opsFieldDurationMin => 'Durasi (menit)';

  @override
  String get opsFieldStartTime => 'Jam mulai (waktu kebun)';

  @override
  String get irrigationUpcoming => 'Rencana irigasi mendatang';

  @override
  String get irrigationEmpty => 'Tidak ada rencana mendatang.';

  @override
  String get irrigationCancelPlan => 'Batalkan rencana';

  @override
  String get irrigationCancelReason => 'Alasan pembatalan';

  @override
  String get irrigationCancelFailed =>
      'Rencana tidak dapat dibatalkan. Muat ulang daftar sebelum mencoba lagi.';

  @override
  String get irrigationLoadFailed => 'Rencana irigasi tidak dapat dimuat.';

  @override
  String get irrigationNeedsOnline =>
      'Sambungkan ke internet untuk melihat atau membatalkan rencana irigasi.';

  @override
  String get irrigationNoAccess =>
      'Anda tidak memiliki akses ke rencana irigasi ini.';

  @override
  String get irrigationNoLine => 'Tidak ada jalur yang dipilih';

  @override
  String get irrigationNoTime => 'Belum dijadwalkan';

  @override
  String get irrigationClearTime => 'Hapus jam mulai dan durasi';

  @override
  String get irrigationClearActualTime => 'Hapus jam mulai irigasi aktual';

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
  String get opsOptSolid => 'Padat (kg)';

  @override
  String get opsOptLiquid => 'Cair (L)';

  @override
  String get opsOptMeasured => 'Diukur';

  @override
  String get opsOptEstimated => 'Diperkirakan';

  @override
  String get opsOptGasCooking => 'Memasak';

  @override
  String get opsOptGasGenerator => 'Generator';

  @override
  String get opsOptGasHeating => 'Pemanas';

  @override
  String get opsOptGasFlared => 'Dibakar';

  @override
  String get opsOptGasOther => 'Lainnya';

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
  String get equipmentServiceSettings => 'Interval servis';

  @override
  String get equipmentServiceInterval => 'Jadwal servis';

  @override
  String get equipmentServiceHoursOption => 'Jam mesin';

  @override
  String get equipmentServiceDaysOption => 'Hari';

  @override
  String get equipmentServiceNoInterval => 'Tanpa pengingat';

  @override
  String get equipmentServiceSave => 'Simpan interval';

  @override
  String get equipmentServiceSaved =>
      'Interval servis disimpan; akan disinkronkan saat online.';

  @override
  String get equipmentServiceInvalidInterval =>
      'Masukkan angka lebih dari nol.';

  @override
  String equipmentServiceConfiguredHours(String hours) {
    return 'Servis setiap $hours jam mesin';
  }

  @override
  String equipmentServiceConfiguredDays(String days) {
    return 'Servis setiap $days hari';
  }

  @override
  String get equipmentServiceDueTitle => 'Servis jatuh tempo';

  @override
  String equipmentServiceDueHours(String current, String due) {
    return 'Meter: $current jam · jatuh tempo pada $due jam';
  }

  @override
  String equipmentServiceDueDate(String date) {
    return 'Jatuh tempo sejak $date';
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
  String get scanManureLot => 'Lot pupuk kandang';

  @override
  String get scanLotHeld => 'Ditahan';

  @override
  String get scanCopyId => 'Salin ID';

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
      'Rencanakan kebun.\nCatat di lapangan.\nLacak setiap batch.';

  @override
  String get navMap => 'Peta';

  @override
  String get navProfile => 'Profil';

  @override
  String get syncSyncedJustNow => 'Tersinkron baru saja';

  @override
  String syncSyncedMinutes(int minutes) {
    return 'Sinkron ${minutes}m lalu';
  }

  @override
  String syncSyncedHours(int hours) {
    return 'Sinkron ${hours}j lalu';
  }

  @override
  String syncOfflineQueued(int count) {
    return 'Offline · $count antre';
  }

  @override
  String get syncFailedTapRetry => 'Sinkron gagal · Ketuk ulangi';

  @override
  String get syncNeverSynced => 'Belum pernah sinkron';

  @override
  String get syncQueuePendingSection => 'Catatan Menunggu Dikirim';

  @override
  String get syncQueueConflictsSection => 'Konflik & Perlu Ditinjau';

  @override
  String get syncQueuePhotosSection => 'Unggahan Foto';

  @override
  String get syncQueueEmpty => 'Semua catatan dan foto sudah tersinkron.';

  @override
  String get syncStatusLabel => 'Status Sinkronisasi';

  @override
  String get syncRetryHint => 'Akan dicoba otomatis saat kembali online.';

  @override
  String get enumTelemetryStale => 'Telemetri Basi';

  @override
  String get enumDataIncomplete => 'Data Tidak Lengkap';

  @override
  String get enumWaterStress => 'Cekaman Air';

  @override
  String get enumHeatStress => 'Cekaman Panas';

  @override
  String get enumOpeningStale => 'Cadangan Awal Basi';

  @override
  String get enumBelowWiltingPoint => 'Di Bawah Titik Layu';

  @override
  String get enumWaterloggingRisk => 'Risiko Genangan';

  @override
  String get enumSensorDrift => 'Pergeseran Sensor';

  @override
  String get enumSensorBiasSuspect => 'Dugaan Bias Sensor';

  @override
  String get enumIrrigationAfterCutoff => 'Irigasi Setelah Batas Henti';

  @override
  String get enumIrrigationDeviatesFromPlan =>
      'Irigasi Menyimpang dari Rencana';

  @override
  String get enumRecalcWindowExceeded => 'Batas Hitung Ulang Terlewati';

  @override
  String get enumFertilizerExpiry => 'Pupuk Mendekati Kedaluwarsa';

  @override
  String get enumFertilizerLeachLoss => 'Kehilangan Pupuk Tercuci';

  @override
  String get enumNutrientDeficit => 'Defisit Hara Tanah';

  @override
  String get enumNutrientPlanShort => 'Rencana Pupuk Kurang';

  @override
  String get enumUnallocatedFertilizerCredit =>
      'Kredit Pupuk Belum Dialokasikan';

  @override
  String get enumWaterLow => 'Air Rendah';

  @override
  String get enumFlowMeter => 'Meter Aliran';

  @override
  String get enumRainGauge => 'Penakar Hujan';

  @override
  String get enumSoilProbe => 'Sensor Tanah';

  @override
  String get enumWeatherStation => 'Stasiun Cuaca';

  @override
  String get enumOilPalm => 'Kelapa Sawit';

  @override
  String get enumCorn => 'Jagung';

  @override
  String get enumNapierGrass => 'Rumput Gajah';

  @override
  String get enumClay => 'Liat';

  @override
  String get enumLoam => 'Lempung';

  @override
  String get enumSandy => 'Pasir';

  @override
  String get enumManual => 'Manual';

  @override
  String get enumWeatherApi => 'API Cuaca';

  @override
  String get enumSimulated => 'Simulasi';

  @override
  String get enumIotSensor => 'Sensor IoT';

  @override
  String get enumImported => 'Impor';

  @override
  String get enumCarriedForward => 'Diteruskan';

  @override
  String get enumOk => 'Sehat';

  @override
  String get enumStress => 'Perlu Perhatian';

  @override
  String get homeQuickCapture => 'Catat Cepat';

  @override
  String get homeAllTools => 'Semua Alat';

  @override
  String get homeFieldConditions => 'Kondisi Lapangan';

  @override
  String get homeWeatherNotRecorded => 'Belum ada data cuaca tercatat hari ini';

  @override
  String get homeAssignedZones => 'Zona Tugas Saya';

  @override
  String get homeMyHerds => 'Kelompok Ternak';

  @override
  String get homeZoneHealthy => 'Sehat';

  @override
  String get homeZoneAttention => 'Perhatian';

  @override
  String get homeZoneCritical => 'Kritis';

  @override
  String homeZoneOpenAlerts(int count) {
    return '$count peringatan aktif';
  }

  @override
  String get homeZoneActionsTitle => 'Aksi Zona';

  @override
  String get homeViewOnMap => 'Lihat di Peta';

  @override
  String get homeNoZones => 'Belum ada zona tersimpan.';

  @override
  String get mapSearchHint => 'Cari lahan, kode, tanaman';

  @override
  String get mapBasemapTitle => 'Peta Dasar & Lapisan';

  @override
  String get mapBasemapSatellite => 'Satelit';

  @override
  String get mapBasemapStreet => 'Jalan';

  @override
  String get mapBasemapTopo => 'Topo';

  @override
  String get mapBasemapOffline => 'Offline';

  @override
  String get mapLayerZones => 'Zona';

  @override
  String get mapLayerBlocks => 'Blok';

  @override
  String get mapLayerAssets => 'Aset & Sensor';

  @override
  String get mapFitBounds => 'Pas ke batas kebun';

  @override
  String get mapLayersTooltip => 'Lapisan & peta dasar';

  @override
  String mapZonesCount(int count) {
    return '$count fitur';
  }

  @override
  String get mapDetailArea => 'Luas';

  @override
  String get mapDetailAlerts => 'Peringatan Aktif';

  @override
  String get mapDetailType => 'Jenis';

  @override
  String get mapViewTasks => 'Lihat Tugas';

  @override
  String get mapBackToList => 'Kembali ke daftar';

  @override
  String get mapNoMatches => 'Tidak ada zona atau aset cocok.';

  @override
  String get mapSubjectZone => 'Zona';

  @override
  String get mapSubjectBlock => 'Blok';

  @override
  String get mapSubjectFarm => 'Kebun';

  @override
  String get mapSubjectAsset => 'Aset';

  @override
  String get alertsFilterAll => 'Semua';

  @override
  String get alertsFilterCritical => 'Kritis';

  @override
  String get alertsFilterWarning => 'Peringatan';

  @override
  String get alertsFilterOpen => 'Terbuka';

  @override
  String get alertsFarmWide => 'Seluruh kebun';

  @override
  String alertsOccurrences(int count) {
    return '×$count';
  }

  @override
  String get alertsReportIssueAction => 'Laporkan Masalah';

  @override
  String get alertsOfflineActionHint =>
      'Sambungkan internet untuk mengakui atau menyelesaikan peringatan.';

  @override
  String alertsLastSeen(String date) {
    return 'Terakhir $date';
  }

  @override
  String get irrigationActualBanner =>
      'Pelaksanaan Aktual — mencatat air yang benar-benar diberikan ke zona ini.';

  @override
  String get irrigationPlanBanner =>
      'Jadwal Anjuran — target irigasi terencana, terpisah dari pelaksanaan aktual.';

  @override
  String get numericStatusRecorded => 'Tercatat';

  @override
  String get numericStatusMissing => 'Belum dicatat';

  @override
  String get numericObservedZeroHint => '0 dicatat sebagai nol terukur.';

  @override
  String get numericQualityLabel => 'Kualitas';

  @override
  String get numericSourceManual => 'Manual';

  @override
  String get stockAppendOnlyNotice =>
      'Pemakaian diantrekan sebagai catatan tambah-saja. Saldo gudang diperbarui saat sinkron.';

  @override
  String get workQuickConsume => 'Catat Pemakaian';

  @override
  String get workRequiredTag => 'Wajib';

  @override
  String get photoUploadingBadge => 'Antre unggah';

  @override
  String get photoRejectedBadge => 'Gagal unggah';

  @override
  String get lossPhotoHint =>
      'Kehilangan besar perlu foto dan persetujuan pengawas. Tambahkan foto jika bisa. Data tetap bisa disimpan tanpa foto.';

  @override
  String get lossPhotoNotSaved => 'Data tersimpan, tetapi foto gagal disimpan.';

  @override
  String get photoRemove => 'Hapus foto';

  @override
  String reportGpsCoords(String lat, String lon, int accuracy) {
    return '$lat, $lon (±$accuracy m)';
  }

  @override
  String get reportAttachGpsHint =>
      'Lokasi hanya diambil saat tombol ini ditekan.';

  @override
  String get tasksFilterAll => 'Semua';

  @override
  String get tasksFilterOpen => 'Terbuka';

  @override
  String get tasksFilterOverdue => 'Terlambat';

  @override
  String get tasksFilterDone => 'Selesai';

  @override
  String get scanHint => 'Arahkan kamera ke label QR Bumi';

  @override
  String get scanHintWithNfc =>
      'Arahkan kamera ke label QR Bumi atau tempelkan tag NFC';

  @override
  String get scanNfcReady => 'NFC siap';

  @override
  String get profileTitle => 'Profil & Sinkron';

  @override
  String get profileAccountSection => 'Akun & Unit Aktif';

  @override
  String get profileSyncSection => 'Antrean Sinkron';

  @override
  String get profilePreferencesSection => 'Preferensi';

  @override
  String get profileOfflineStorageSection => 'Penyimpanan Offline';

  @override
  String get profileLanguageLabel => 'Bahasa';

  @override
  String get profileCachedZones => 'Zona';

  @override
  String get profileCachedTasks => 'Tugas';

  @override
  String get profileCachedStock => 'Barang Stok';

  @override
  String get profileCachedEquipment => 'Alat';

  @override
  String get profilePendingPhotos => 'Foto Antre';

  @override
  String get profileOfflinePinReady => 'PIN shift offline aktif';

  @override
  String get profileOfflinePinNotSet => 'PIN shift offline belum diatur';

  @override
  String get profileShiftOfflineBadge => 'Shift PIN offline';

  @override
  String get profileShiftOnlineBadge => 'Sesi online';

  @override
  String get profileUserId => 'ID Pengguna';

  @override
  String get profilePasswordShow => 'Tampilkan sandi';

  @override
  String get profilePasswordHide => 'Sembunyikan sandi';

  @override
  String fileSizeKb(int kb) {
    return '$kb KB';
  }

  @override
  String get sensorsTitle => 'Sensor';

  @override
  String get actionSensors => 'Sensor';

  @override
  String get sensorsEmpty => 'Belum ada sensor atau lokasi';

  @override
  String get sensorsLoadFailed => 'Gagal memuat sensor.';

  @override
  String get sensorRetry => 'Coba lagi';

  @override
  String get sensorsNothingSaved =>
      'Offline. Belum ada data tersimpan: buka sekali saat ada koneksi.';

  @override
  String get sensorNone => 'Belum ada sensor';

  @override
  String get sensorNoData => 'Tidak ada data terbaru';

  @override
  String get sensorLevelOk => 'Aman';

  @override
  String get sensorLevelWarning => 'Peringatan';

  @override
  String get sensorLevelCritical => 'Kritis';

  @override
  String get sensorGroupTanks => 'Tangki';

  @override
  String get sensorGroupColdRooms => 'Ruang pendingin';

  @override
  String get sensorGroupPens => 'Kandang';

  @override
  String get sensorGroupWarehouses => 'Gudang';

  @override
  String get sensorGroupPumps => 'Pompa';

  @override
  String get sensorGroupFields => 'Lahan';

  @override
  String get sensorGroupWaterLines => 'Jalur air';

  @override
  String get sensorOpen => 'Terbuka';

  @override
  String get sensorClosed => 'Tertutup';

  @override
  String get sensorOn => 'Menyala';

  @override
  String get sensorOff => 'Mati';

  @override
  String get sensorUnitEggs => 'telur';

  @override
  String get sensorCo2 => 'CO₂';

  @override
  String get sensorDoor => 'Pintu';

  @override
  String get sensorEggs => 'Telur';

  @override
  String get sensorFill => 'Isi';

  @override
  String get sensorFlow => 'Debit';

  @override
  String get sensorFuelLevel => 'Level bahan bakar';

  @override
  String get sensorRainGauge => 'Hujan (penakar)';

  @override
  String get sensorLastWeight => 'Berat terakhir';

  @override
  String get sensorLeafWetness => 'Kebasahan daun';

  @override
  String get sensorWaterLevel => 'Level air';

  @override
  String get sensorMotorTemp => 'Suhu motor';

  @override
  String get sensorAmmonia => 'Amonia';

  @override
  String get sensorPower => 'Daya';

  @override
  String get sensorPressure => 'Tekanan';

  @override
  String get sensorRain => 'Curah hujan';

  @override
  String get sensorHumidity => 'Kelembapan';

  @override
  String get sensorPumpRunning => 'Pompa';

  @override
  String get sensorSoilEc => 'Salinitas tanah (EC)';

  @override
  String get sensorSoilMoisture => 'Kelembapan tanah';

  @override
  String get sensorSunlight => 'Sinar matahari';

  @override
  String get sensorTemperature => 'Suhu';

  @override
  String get sensorVibration => 'Getaran';

  @override
  String get sensorWaterUsed => 'Air terpakai';

  @override
  String get sensorWaterEc => 'Salinitas air (EC)';

  @override
  String get sensorWaterPh => 'pH air';

  @override
  String get sensorWaterTemp => 'Suhu air';

  @override
  String get sensorWindDirection => 'Arah angin';

  @override
  String get sensorWindSpeed => 'Kecepatan angin';

  @override
  String sensorsOfflineSaved(String time) {
    return 'Offline. Disimpan $time';
  }

  @override
  String sensorToday(String value) {
    return '$value hari ini';
  }

  @override
  String sensorMinutesAgo(int n) {
    return '$n mnt lalu';
  }

  @override
  String sensorHoursAgo(int n) {
    return '$n jam lalu';
  }

  @override
  String sensorDaysAgo(int n) {
    return '$n hr lalu';
  }

  @override
  String get sensorRange24h => '24 jam';

  @override
  String get sensorRange7d => '7 hari';

  @override
  String get sensorRange30d => '30 hari';

  @override
  String get sensorNoRange => 'Tidak ada data untuk periode ini';

  @override
  String get sensorMinutesOn => 'menit aktif';

  @override
  String get sensorChartOffline => 'Grafik memerlukan koneksi.';

  @override
  String get sensorSignInAgain =>
      'Sesi masuk sudah berakhir. Silakan masuk lagi.';

  @override
  String get weatherTitle => 'Prakiraan cuaca';

  @override
  String get weatherBadge => 'Prakiraan · Open-Meteo';

  @override
  String get weatherNoLocation => 'Lokasi belum diatur';

  @override
  String get weatherShowWeek => 'Tampilkan 7 hari';

  @override
  String get weatherShowLess => 'Tampilkan 3 hari';

  @override
  String weatherLastSynced(String time) {
    return 'Terakhir sinkron $time';
  }

  @override
  String get sprayHeading => 'Waktu penyemprotan dan pemupukan';

  @override
  String get sprayGood => 'Waktu semprot baik';

  @override
  String get sprayWind => 'Risiko semprotan terbawa angin tinggi';

  @override
  String get sprayRain => 'Risiko tercuci hujan';

  @override
  String get sprayNote => 'Saran dari prakiraan harian hari ini dan besok.';

  @override
  String get sprayNoteHourly => 'Saran 6 jam ke depan dari prakiraan per jam.';

  @override
  String get themeLabel => 'Tema';

  @override
  String get themeSystem => 'Otomatis';

  @override
  String get themeLight => 'Terang';

  @override
  String get themeDark => 'Gelap';

  @override
  String get pinNotSet =>
      'Belum ada PIN shift. Masuk dengan email, lalu buat di Profil.';

  @override
  String get pinLockedOut =>
      'Terlalu banyak salah. PIN dihapus. Masuk dengan email.';

  @override
  String get pinUseEmail => 'Masuk dengan email saja';

  @override
  String get pinSet => 'Buat PIN';

  @override
  String get pinChange => 'Ganti PIN';

  @override
  String get biometricPrompt => 'Buka shift lapangan Anda';

  @override
  String get biometricUnlockButton => 'Pakai sidik jari atau wajah';

  @override
  String get biometricToggleTitle => 'Buka dengan sidik jari atau wajah';

  @override
  String get biometricToggleSubtitle =>
      'Buka shift offline tanpa mengetik PIN. PIN tetap bisa dipakai.';

  @override
  String get alertTitleBatteryServiceDue => 'Baterai Perlu Diservis';

  @override
  String get alertTitleBelowWiltingPoint => 'Di Bawah Titik Layu';

  @override
  String get alertTitleCapacityUnchecked => 'Kapasitas Belum Diperiksa';

  @override
  String get alertTitleCloggedLine => 'Saluran Tersumbat';

  @override
  String get alertTitleCondensationRisk => 'Risiko Pengembunan';

  @override
  String get alertTitleCriticalDeficit => 'Kekurangan Air Kritis';

  @override
  String get alertTitleDataIncomplete => 'Data Tidak Lengkap';

  @override
  String get alertTitleEt0Hargreaves => 'ET0 Diperkirakan';

  @override
  String get alertTitleFertilizerExpiry => 'Pupuk Mendekati Kedaluwarsa';

  @override
  String get alertTitleFertilizerLeachLoss => 'Kehilangan Pupuk Tercuci';

  @override
  String get alertTitleNutrientDeficit => 'Defisit Hara Tanah';

  @override
  String get alertTitleNutrientPlanShort => 'Rencana Pupuk Kurang';

  @override
  String get alertTitleUnallocatedFertilizerCredit =>
      'Kredit Pupuk Belum Dialokasikan';

  @override
  String get alertTitleHeatStress => 'Cekaman Panas';

  @override
  String get alertTitleIrrigationAfterCutoff =>
      'Irigasi setelah Penghentian Air';

  @override
  String get alertTitleIrrigationDeviatesFromPlan =>
      'Irigasi Berbeda dari Rencana';

  @override
  String get alertTitleKeSingleKcFallback =>
      'Memakai Koefisien Tanaman Tunggal';

  @override
  String get alertTitleLowMoistureWarn => 'Kelembapan Tanah Rendah';

  @override
  String get alertTitleMoistureDropAnomaly =>
      'Penurunan Kelembapan Tidak Wajar';

  @override
  String get alertTitleOpeningStale => 'Cadangan Awal Basi';

  @override
  String get alertTitlePipeBurstLeak => 'Pipa Pecah atau Bocor';

  @override
  String get alertTitlePowerCapExceeded => 'Batas Daya Terlampaui';

  @override
  String get alertTitlePumpCapacityExceeded => 'Kapasitas Pompa Terlampaui';

  @override
  String get alertTitleRecalcWindowExceeded =>
      'Jendela Hitung Ulang Terlampaui';

  @override
  String get alertTitleSalinityLeachingRequired => 'Perlu Pencucian Garam';

  @override
  String get alertTitleSaturationRisk => 'Risiko Tanah Jenuh';

  @override
  String get alertTitleSensorBiasSuspect => 'Sensor Mungkin Bias';

  @override
  String get alertTitleSensorDrift => 'Penyimpangan Sensor';

  @override
  String get alertTitleSuspectClogOrLeak =>
      'Kemungkinan Sumbatan atau Kebocoran';

  @override
  String get alertTitleTelemetryStale => 'Telemetri Basi';

  @override
  String get alertTitleVaccinationDue => 'Vaksinasi jatuh tempo';

  @override
  String get alertTitleVetFollowUpDue =>
      'Tindak lanjut dokter hewan jatuh tempo';

  @override
  String get alertTitleWaterloggingRisk => 'Risiko Genangan';

  @override
  String get alertTitleWaterStress => 'Cekaman Air';

  @override
  String alertMsgBatteryServiceDue(String runwayDays) {
    return 'Baterai mencapai tegangan minimum sekitar $runwayDays hari lagi; jadwalkan servis baterai.';
  }

  @override
  String alertMsgBelowWiltingPoint(String closingMm, String wiltingPointMm) {
    return 'Air tanah $closingMm mm di bawah titik layu $wiltingPointMm mm.';
  }

  @override
  String alertMsgCapacityUnchecked(String reasons) {
    return 'Rencana irigasi tidak dapat diperiksa sepenuhnya: $reasons.';
  }

  @override
  String alertMsgNutrientPlanShort(
    String blockCode,
    String season,
    String amounts,
  ) {
    return 'Blok $blockCode, $season: masih kurang $amounts. Sisihkan lebih banyak pupuk untuk blok ini.';
  }

  @override
  String alertMsgLineFault(String lineCode, String flow, String pressure) {
    return 'Saluran $lineCode: aliran $flow dari perkiraan (tekanan terhadap nominal: $pressure).';
  }

  @override
  String alertMsgCondensationRisk(String riskHours, String marginC) {
    return '$riskHours jam suhu udara berjarak $marginC °C dari titik embun: risiko pengembunan.';
  }

  @override
  String alertMsgCriticalDeficit(
    String closingMm,
    String wiltingPointMm,
    String ks,
  ) {
    return 'Kekurangan air kritis: air tanah $closingMm mm, titik layu $wiltingPointMm mm, Ks $ks.';
  }

  @override
  String alertMsgDataIncomplete(String missing) {
    return 'Perhitungan belum lengkap, data kurang: $missing.';
  }

  @override
  String alertMsgEt0Hargreaves(String et0Mm) {
    return 'ET0 tidak ada; diperkirakan dari suhu (Hargreaves): $et0Mm mm.';
  }

  @override
  String alertMsgFertilizerSoon(String batchCode, String expiresOn) {
    return 'Masa simpan batch pupuk $batchCode berakhir pada $expiresOn; stok masih ada.';
  }

  @override
  String alertMsgFertilizerPast(String batchCode, String expiresOn) {
    return 'Batch pupuk $batchCode sudah lewat masa simpan ($expiresOn); stok masih ada.';
  }

  @override
  String alertMsgFertilizerLeachLoss(
    String nLeachedKgHa,
    String leachWarnKgHa,
    String drainageMm,
  ) {
    return 'Sekitar $nLeachedKgHa kg/ha nitrogen tercuci ke bawah zona akar (batas $leachWarnKgHa kg/ha, drainase $drainageMm mm).';
  }

  @override
  String alertMsgNutrientDeficit(
    String nutrients,
    String nCloseKgHa,
    String pCloseKgHa,
    String kCloseKgHa,
  ) {
    return 'Defisit hara tanah pada $nutrients (akhir N/P/K: $nCloseKgHa/$pCloseKgHa/$kCloseKgHa kg/ha).';
  }

  @override
  String alertMsgUnallocatedFertilizerCredit(
    String nKg,
    String pKg,
    String kKg,
  ) {
    return 'Input hara (N $nKg / P $pKg / K $kKg kg) masuk ke blok tanpa zona aktif dan belum dihitung di neraca tanah mana pun.';
  }

  @override
  String alertMsgHeatStress(String tempMaxC, String thresholdC) {
    return 'Suhu maksimum $tempMaxC °C melebihi ambang tanaman $thresholdC °C.';
  }

  @override
  String alertMsgIrrigationAfterCutoff(String stage, String ignoredMm) {
    return 'Irigasi dicatat pada fase \'$stage\' saat air dihentikan; $ignoredMm mm tidak dihitung.';
  }

  @override
  String alertMsgIrrigationDeviatesFromPlan(String actualMm, String plannedMm) {
    return 'Irigasi aktual $actualMm mm berbeda dari rencana $plannedMm mm.';
  }

  @override
  String alertMsgKeSingleKcFallback(String reason) {
    return 'Evaporasi tanah diambil dari koefisien tanaman tunggal: $reason.';
  }

  @override
  String alertMsgLowMoisture(String closingMm, String thresholdMm) {
    return 'Air tanah $closingMm mm di bawah ambang cekaman $thresholdMm mm.';
  }

  @override
  String alertMsgMoistureDropAnomaly(String excessMm) {
    return 'Kelembapan tanah turun $excessMm mm lebih banyak dari neraca air: periksa jalur bocor atau sensor rusak.';
  }

  @override
  String alertMsgOpeningStale(String gapDays, String limitDays) {
    return 'Cadangan awal berumur $gapDays hari, melebihi batas $limitDays hari.';
  }

  @override
  String alertMsgPowerCapExceeded(
    String need,
    String supply,
    String window,
    String max,
  ) {
    return 'Rencana irigasi butuh $need W dari sumber daya $supply pada $window; batasnya $max W.';
  }

  @override
  String alertMsgPumpCapacityExceeded(
    String need,
    String pumps,
    String window,
    String max,
  ) {
    return 'Rencana irigasi butuh $need L/menit dari $pumps pada $window; debit maksimum $max L/menit.';
  }

  @override
  String alertMsgRecalcWindowExceeded(
    String originDate,
    String maxCascadeDays,
    String staleFrom,
  ) {
    return 'Data terlambat tanggal $originDate perlu hitung ulang melebihi jendela $maxCascadeDays hari; hasil sejak $staleFrom mungkin basi.';
  }

  @override
  String alertMsgSalinityLeachingRequired(
    String soilEcDsM,
    String ecThresholdDsM,
  ) {
    return 'Salinitas tanah $soilEcDsM dS/m melebihi ambang tanaman $ecThresholdDsM dS/m: perlu pencucian garam.';
  }

  @override
  String alertMsgSaturationRisk(String surfaceExcessMm) {
    return 'Tanah penuh: $surfaceExcessMm mm tidak dapat meresap, tergenang atau mengalir di permukaan.';
  }

  @override
  String alertMsgSensorBiasSuspect(String biasMm, String pairedDays) {
    return 'Sensor kelembapan tanah rata-rata meleset $biasMm mm dari neraca air selama $pairedDays hari: periksa kalibrasi atau posisi sensor.';
  }

  @override
  String alertMsgSensorDrift(String measuredMm, String modelMm) {
    return 'Sensor $measuredMm mm berbeda dari model $modelMm mm.';
  }

  @override
  String alertMsgZoneClog(String flow) {
    return 'Meter zona menunjukkan $flow dari volume perkiraan: diduga tersumbat.';
  }

  @override
  String alertMsgZoneLeak(String flow) {
    return 'Meter zona menunjukkan $flow dari volume perkiraan: diduga bocor.';
  }

  @override
  String alertMsgTelemetryStale(
    String minutesSinceLastSeen,
    String staleAfterMin,
  ) {
    return 'Tidak ada telemetri selama $minutesSinceLastSeen menit (batas $staleAfterMin menit).';
  }

  @override
  String get alertMsgTelemetryNever =>
      'Perangkat belum pernah mengirim telemetri.';

  @override
  String alertMsgVaccinationDue(
    String disease,
    String groupName,
    String overdue,
    String dueSoon,
    String partlyDone,
  ) {
    return 'Vaksinasi $disease di $groupName: $overdue terlambat, $dueSoon jatuh tempo dalam 14 hari, $partlyDone belum selesai.';
  }

  @override
  String alertMsgVetFollowUpDue(
    String target,
    String followUpDate,
    String reason,
  ) {
    return 'Tindak lanjut untuk $target jatuh tempo pada $followUpDate: $reason.';
  }

  @override
  String alertMsgVetFollowUpDueNoTarget(String followUpDate, String reason) {
    return 'Tindak lanjut dokter hewan jatuh tempo pada $followUpDate: $reason.';
  }

  @override
  String alertMsgWaterloggingRisk(String surplusMm) {
    return 'Tanah penuh: $surplusMm mm tidak dapat meresap dan mengalir keluar.';
  }

  @override
  String get alertPhrase0 => 'cadangan awal';

  @override
  String get alertPhrase1 => 'irigasi aktual';

  @override
  String get alertPhrase2 =>
      'tanaman tidak punya parameter Kc ganda untuk fase ini';

  @override
  String get alertPhrase3 => 'deplesi permukaan awal tidak diketahui';

  @override
  String sensorsUpdating(String time) {
    return 'Disimpan $time. Memperbarui…';
  }

  @override
  String get sensorChartFailed => 'Grafik ini gagal dimuat.';

  @override
  String get sensorMinutesOpen => 'menit terbuka';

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
  String get alertResistanceRotationWarning =>
      'Peringatan rotasi mekanisme kerja';

  @override
  String get alertFaunaHeatMild => 'Risiko cekaman panas ringan';

  @override
  String get alertFaunaHeatCritical => 'Risiko cekaman panas kritis';

  @override
  String get alertAppetiteDrop => 'Nafsu makan turun';

  @override
  String get alertFeedLow => 'Stok pakan menipis';

  @override
  String get alertFcrDegraded => 'Konversi pakan memburuk';

  @override
  String get alertOvercrowding => 'Kandang mulai terlalu padat';

  @override
  String get alertBatchSplitDue => 'Kelompok ternak perlu dipecah';

  @override
  String opsPhiHold(String date) {
    return 'Masa tunggu panen sampai $date. Panen ini akan ditahan untuk diperiksa.';
  }

  @override
  String get alertTitlePaddockExit => 'Keluar Padang';

  @override
  String alertMsgPaddockExit(String animalTag, String paddockName) {
    return 'Hewan $animalTag keluar dari padang $paddockName';
  }

  @override
  String get enumPaddockExit => 'Keluar Padang';

  @override
  String get mapTrackersLayer => 'Hewan & traktor';

  @override
  String get mapTrackerAnimal => 'Hewan';

  @override
  String get mapTrackerTractor => 'Traktor';

  @override
  String mapTrackerLastSeen(String time) {
    return 'Terakhir terlihat $time';
  }

  @override
  String get mapTrackerNever => 'Belum ada posisi';

  @override
  String mapTrackerBattery(String volts) {
    return 'Baterai $volts V';
  }

  @override
  String get mapTrackerOutside => 'Di luar padang';

  @override
  String get mapTrackerStale => 'Tanpa sinyal lebih dari 15 menit';

  @override
  String get mapTrackersOffline => 'Posisi memerlukan koneksi';

  @override
  String get fireTitle => 'Siaga api';

  @override
  String get fireNotSynced => 'Sinkronkan sekali untuk melihat siaga api.';

  @override
  String get fireLevelNormal => 'Risiko normal';

  @override
  String get fireLevelWatch => 'Waspada';

  @override
  String get fireLevelHigh => 'Risiko tinggi';

  @override
  String get fireLevelUnknown => 'Risiko tidak diketahui';

  @override
  String get fireDryDaysUnknown => 'Hari tanpa hujan: tidak diketahui';

  @override
  String fireDryDaysAtLeast(int n) {
    return 'Minimal $n hari tanpa hujan';
  }

  @override
  String fireDryDays(int n) {
    return '$n hari tanpa hujan';
  }

  @override
  String get fireNoKey => 'Sumber titik panas belum diatur.';

  @override
  String get fireNoLocation => 'Kebun ini belum punya lokasi.';

  @override
  String fireHotspotCount(int n) {
    return '$n titik panas di sekitar dalam 7 hari';
  }

  @override
  String fireFetched(String time) {
    return 'Titik panas diperbarui $time';
  }

  @override
  String get fireDisclaimer =>
      'Titik panas adalah sinyal panas satelit, bukan kebakaran yang sudah dipastikan. Tingkat risiko adalah batas bawaan kami, bukan standar resmi.';

  @override
  String get firePatrol => 'Patroli';

  @override
  String get fireStop => 'Titik henti patroli';

  @override
  String get fireStartPatrol => 'Mulai patroli';

  @override
  String firePatrolStarted(String time) {
    return 'Dimulai $time';
  }

  @override
  String fireStopCount(int n) {
    return '$n titik henti dicatat';
  }

  @override
  String get fireAddStop => 'Tambah titik henti';

  @override
  String get fireFinishPatrol => 'Selesaikan patroli';

  @override
  String get fireSaveStop => 'Simpan titik henti';

  @override
  String get fireAddPhoto => 'Tambah foto';

  @override
  String get fireNote => 'Catatan';

  @override
  String get fireYes => 'Ya';

  @override
  String get fireNo => 'Tidak';

  @override
  String get fireLocating => 'Mencari lokasi…';

  @override
  String get fireNoGps => 'Tanpa lokasi; titik henti disimpan tanpa lokasi.';

  @override
  String get fireSmokeNeedsProof => 'Asap atau api perlu foto atau catatan.';

  @override
  String get fireQSmoke => 'Terlihat asap atau api?';

  @override
  String get fireQDryFuel => 'Bahan kering menumpuk?';

  @override
  String get fireQFirebreak => 'Sekat bakar bersih?';

  @override
  String get fireQWater => 'Sumber air bisa dipakai?';

  @override
  String get fireQBurning => 'Ada orang membakar di sekitar?';

  @override
  String get fireHotspotsTitle => 'Titik panas';

  @override
  String get fireDirN => 'utara';

  @override
  String get fireDirNE => 'timur laut';

  @override
  String get fireDirE => 'timur';

  @override
  String get fireDirSE => 'tenggara';

  @override
  String get fireDirS => 'selatan';

  @override
  String get fireDirSW => 'barat daya';

  @override
  String get fireDirW => 'barat';

  @override
  String get fireDirNW => 'barat laut';

  @override
  String get fireNotChecked => 'Titik panas belum diperiksa';

  @override
  String get fireFailed => 'Pembaruan titik panas terakhir gagal.';

  @override
  String get fireSaving => 'Menyimpan…';

  @override
  String get enumFireHotspot => 'Titik panas di dekat kebun';

  @override
  String get enumFireDrySpell => 'Kemarau panjang';

  @override
  String get enumFirePatrolSmoke => 'Asap atau api saat patroli';

  @override
  String alertMsgFireDrySpell(String days) {
    return 'Tidak ada hujan selama $days hari: risiko kebakaran tinggi.';
  }

  @override
  String alertMsgFireHotspot(String nearestKm, String bearing) {
    return 'Titik panas satelit $nearestKm km arah $bearing dari kebun (belum dipastikan kebakaran).';
  }

  @override
  String get alertMsgFirePatrolSmoke => 'Patroli melaporkan asap atau api.';

  @override
  String alertMsgFirePatrolSmokeNote(String note) {
    return 'Patroli melaporkan asap atau api: $note';
  }

  @override
  String alertMsgAquaWaterLimit(String unitCode, String metric, String value) {
    return 'Unit air $unitCode: $metric sebesar $value (di luar batas).';
  }

  @override
  String get aquaTitle => 'Akuakultur';

  @override
  String get aquaTabWater => 'Air';

  @override
  String get aquaTabEvents => 'Kejadian';

  @override
  String get aquaTabHeld => 'Tertahan';

  @override
  String get aquaWaterUnit => 'Unit air';

  @override
  String get aquaCohort => 'Kohort';

  @override
  String get aquaNoUnits =>
      'Belum ada unit air tersimpan. Sinkronkan saat online dulu.';

  @override
  String get aquaNoCohorts =>
      'Belum ada kohort tersimpan. Sinkronkan saat online dulu.';

  @override
  String get aquaNoHeld => 'Tidak ada catatan yang ditolak.';

  @override
  String get aquaHeldRefused => 'Ditolak server. Periksa sebelum input ulang.';

  @override
  String get aquaTemp => 'Suhu';

  @override
  String get aquaDo => 'Oksigen terlarut';

  @override
  String get aquaPh => 'pH';

  @override
  String get aquaSalinity => 'Salinitas';

  @override
  String get aquaNh3 => 'Amonia NH3';

  @override
  String get aquaNothingMeasuredTitle => 'Tidak ada yang diukur?';

  @override
  String get aquaNothingMeasuredBody =>
      'Kelima kolom kosong. Simpan pembacaan ini sebagai tidak ada data?';

  @override
  String get aquaSavedQueued =>
      'Tersimpan lokal. Akan disinkronkan saat online.';

  @override
  String get aquaEventType => 'Jenis kejadian';

  @override
  String get aquaEventStocking => 'Tebar';

  @override
  String get aquaEventSampling => 'Sampling';

  @override
  String get aquaEventMortality => 'Kematian';

  @override
  String get aquaEventFeeding => 'Pemberian pakan';

  @override
  String get aquaEventTreatment => 'Pengobatan';

  @override
  String get aquaEventCuttingHarvest => 'Panen sebagian';

  @override
  String get aquaEventFullHarvest => 'Panen total';

  @override
  String get aquaEventDryingYield => 'Hasil pengeringan';

  @override
  String get aquaCountQty => 'Jumlah';

  @override
  String get aquaWeightKg => 'Berat (kg)';

  @override
  String get aquaAvgWeightG => 'Berat rata-rata (g)';

  @override
  String get aquaMoisturePct => 'Kadar air (%)';

  @override
  String get aquaWithdrawalDays => 'Hari tunggu panen';

  @override
  String get aquaNotes => 'Catatan';

  @override
  String aquaWithdrawalUntil(String date) {
    return 'Masa tunggu aktif hingga $date. Panen dinonaktifkan.';
  }

  @override
  String get aquaGrowthTitle => 'Perkiraan biomassa & saran pakan';

  @override
  String get aquaGrowthPlaceholder =>
      'Angka placeholder menunggu tinjauan teknisi akuakultur.';

  @override
  String get aquaGrowthCheckWater =>
      'Periksa air terlebih dahulu sebelum memberi pakan.';

  @override
  String get aquaGrowthNoRecentSample =>
      'Sampling terakhir lebih dari 30 hari lalu.';

  @override
  String get aquaGrowthNoConfig =>
      'Belum ada tabel pertumbuhan untuk spesies ini.';

  @override
  String aquaGrowthSampledOn(String date) {
    return 'Berdasarkan sampling tanggal $date.';
  }

  @override
  String get actionPalmHarvest => 'Panen Kelapa Sawit';

  @override
  String get opsFieldBlockId => 'Blok';

  @override
  String get opsFieldBunchCount => 'Jumlah tandan';

  @override
  String get opsFieldTotalWeightKg => 'Total berat (kg)';

  @override
  String get opsFieldUnharvestedBunches => 'Tandan tidak terpanen';

  @override
  String get opsFieldUncollectedBunches => 'Tandan tertinggal';

  @override
  String get opsFieldLooseFruitLossKg => 'Susut brondolan (kg)';

  @override
  String get opsFieldHarvesterName => 'Nama pemanen';

  @override
  String get opsPalmHarvestHint =>
      'Berat atau susut yang kosong tetap dianggap hilang (tidak pernah dicatat sebagai 0). Angka 0 disimpan sebagai 0.';

  @override
  String get harvestTruckLoad => 'Muatan truk';

  @override
  String get harvestMillTicket => 'Tiket timbang pabrik';

  @override
  String get harvestPlate => 'Nomor polisi truk';

  @override
  String get harvestDriver => 'Nama sopir';

  @override
  String get harvestBunchesPerZone => 'Tandan per zona';

  @override
  String get harvestMill => 'Pabrik (PKS)';

  @override
  String get harvestNoMills =>
      'Belum ada pabrik terdaftar. Pengawas harus menambahkannya di web.';

  @override
  String get harvestTicketNo => 'Nomor tiket';

  @override
  String get harvestGrossKg => 'Berat bruto (kg)';

  @override
  String get harvestTareKg => 'Berat tarra / kosong (kg)';

  @override
  String get harvestCutKg => 'Potongan sortir (kg, opsional)';

  @override
  String get harvestGrossMustExceedTare =>
      'Berat bruto harus lebih besar dari berat tarra.';

  @override
  String get harvestCutDetails => 'Rincian potongan (opsional)';

  @override
  String get harvestGradeUnripe => 'Mentah';

  @override
  String get harvestGradeRotten => 'Busuk';

  @override
  String get harvestGradeLongStalk => 'Tangkai panjang';

  @override
  String get harvestGradeDirt => 'Kotoran';

  @override
  String get harvestGradeWater => 'Air';

  @override
  String get harvestGradeOther => 'Lainnya';

  @override
  String get harvestAddPhoto => 'Tambah foto tiket';

  @override
  String get harvestPhotoReady => 'Foto tiket terlampir';

  @override
  String get opsFieldDisease => 'Penyakit';

  @override
  String get opsFieldDose => 'Dosis';

  @override
  String get opsFieldBatchNo => 'Nomor batch';

  @override
  String get opsFieldVaccineExpiresOn => 'Tanggal kedaluwarsa vaksin';

  @override
  String get opsFieldAnimalIds => 'Hewan bertanda';

  @override
  String get opsFieldUntaggedHeads => 'Jumlah ekor tanpa tanda';

  @override
  String get opsOptPmk => 'PMK (penyakit mulut dan kuku)';

  @override
  String get opsOptLsd => 'LSD (penyakit kulit berbenjol)';

  @override
  String get opsOptOtherDisease => 'Penyakit lain';

  @override
  String get opsOptDoseFirst => 'Pertama';

  @override
  String get opsOptDoseSecond => 'Kedua';

  @override
  String get opsOptDoseRepeat => 'Ulangan';

  @override
  String get opsVaccinationNeedsHeads =>
      'Pilih minimal satu hewan bertanda, atau isi jumlah ekor tanpa tanda yang divaksin.';

  @override
  String get opsVaccinationHoldHint =>
      'Masa henti obat berlaku untuk seluruh kelompok, bukan hanya hewan yang divaksin. Jika dikosongkan, tidak ada masa henti.';

  @override
  String get opsVaccineExpired =>
      'Vaksin ini sudah kedaluwarsa pada tanggal disuntikkan. Vaksinasinya tetap bisa dicatat.';

  @override
  String get opsClearDate => 'Hapus tanggal';

  @override
  String vaccinationAsOf(String date) {
    return 'Daftar jatuh tempo per $date';
  }

  @override
  String get vaccinationNotDownloaded =>
      'Daftar jatuh tempo belum diunduh. Sambungkan sekali untuk mengambilnya.';

  @override
  String get vaccinationNoSchedule =>
      'Belum ada jadwal vaksin yang aktif, jadi tanggal jatuh tempo tidak dihitung. Manajer bisa mengaktifkannya di aplikasi web.';

  @override
  String get vaccinationNoAnimals =>
      'Tidak ada ternak di kebun ini yang dicakup jadwal yang aktif.';

  @override
  String get vaccinationUntagged => 'Hewan tanpa tanda';

  @override
  String get vaccinationDueOn => 'Jatuh tempo';

  @override
  String vaccinationHeads(String covered, String needed) {
    return '$covered dari $needed ekor sesuai jadwal';
  }

  @override
  String get vaccinationQueued => 'Sudah dicatat, belum terkirim';

  @override
  String get vaccinationOverdue => 'Terlambat';

  @override
  String get vaccinationDueSoon => 'Segera jatuh tempo';

  @override
  String get vaccinationPartlyDone => 'Sebagian selesai';

  @override
  String get vaccinationUnknown => 'Belum diketahui';

  @override
  String get vaccinationPostponed => 'Ditunda';

  @override
  String vaccinationPostponedUntil(String date) {
    return 'Ditunda sampai $date';
  }

  @override
  String get vaccinationUpToDate => 'Sesuai jadwal';

  @override
  String get vaccinationNoBirthDate => 'Tanggal lahir belum diisi';

  @override
  String get vaccinationNoDam =>
      'Induk tidak diketahui, jadi dipakai umur dosis pertama yang lebih tua';

  @override
  String get vaccinationNoHistory => 'Riwayat vaksinasi tidak diketahui';

  @override
  String get vaccinationSomeUnknown =>
      'Riwayat vaksinasi sebagian ternak tidak diketahui';

  @override
  String get vaccinationFactsMissing => 'Ada data yang belum lengkap';

  @override
  String get opsFieldGivenOn => 'Tanggal disuntik';

  @override
  String get opsFieldGivenBy => 'Disuntik oleh';

  @override
  String get opsVaccinationNoHold =>
      'Masa henti obat kosong, jadi kelompok ini tidak akan ditahan dari penjualan daging.';

  @override
  String get pushFireMessages => 'Pesan kebakaran';

  @override
  String get pushFireMessagesHint =>
      'Laporan asap dan titik panas di dekat kebun Anda';

  @override
  String get pushUnavailable =>
      'Pesan ke ponsel belum disiapkan di versi aplikasi ini.';

  @override
  String get pushDenied =>
      'Pesan diblokir. Izinkan notifikasi untuk aplikasi ini di pengaturan ponsel.';

  @override
  String get pushAllow => 'Izinkan';

  @override
  String get pushSaveFailed => 'Gagal menyimpan. Periksa koneksi.';

  @override
  String get pushOpen => 'Buka';

  @override
  String get pushFireBanner => 'Pesan baru pantauan kebakaran';

  @override
  String firePointsNotVisited(int n) {
    return 'Belum dikunjungi hari ini ($n)';
  }

  @override
  String firePointsVisited(int n) {
    return 'Sudah dikunjungi hari ini ($n)';
  }

  @override
  String get firePointProven => 'Lokasi terverifikasi';

  @override
  String get firePointNotProven => 'Lokasi belum terverifikasi';

  @override
  String firePointDistanceM(int m) {
    return '$m m lagi';
  }

  @override
  String get firePointPicker => 'Titik patroli';

  @override
  String get firePointNone => 'Bukan titik tetap';

  @override
  String get fireFwiUnknown => 'Indeks cuaca api: –';

  @override
  String fireFwiLine(String value, String date) {
    return 'FWI $value ($date)';
  }

  @override
  String get fireFwiSettling => 'masih stabilisasi';

  @override
  String get fireFwiOld => 'data lama';

  @override
  String get alertsUnconfirmedNote =>
      'Sebagian batas adalah nilai contoh. Periksa di lapangan sebelum bertindak.';

  @override
  String get opsFeedNotInList => 'Tidak ada di daftar (ketik nama)';

  @override
  String get opsSalesTripNote =>
      'Penjualan ternak hidup dicatat sebagai perjalanan oleh supervisor di web.';

  @override
  String get tripsTitle => 'Perjalanan ternak';

  @override
  String get tripsEmpty => 'Belum ada perjalanan tersinkron.';

  @override
  String get tripsWebOnlyNote =>
      'Buat atau berangkatkan perjalanan dari aplikasi web.';

  @override
  String get tripSyncedAt => 'Tersinkron';

  @override
  String get tripPapers => 'Dokumen';

  @override
  String get tripAnimals => 'Hewan';

  @override
  String get tripUntagged => 'Ekor tanpa tag';

  @override
  String get tripNoEndDate => 'Tanpa tanggal berakhir';

  @override
  String get tripPhotoWaiting => 'Menunggu dikirim';

  @override
  String get tripAddPhoto => 'Tambah foto';

  @override
  String get careGuideTitle => 'Panduan perawatan';

  @override
  String get careGuideDisclaimer =>
      'Hanya referensi saran — bukan diagnosis dokter hewan atau agronom.';

  @override
  String get careGuideSearch => 'Cari spesies atau tanaman…';

  @override
  String get careGuideAll => 'Semua';

  @override
  String get careGuideCrop => 'Tanaman';

  @override
  String get careGuideLivestock => 'Ternak';

  @override
  String get careGuideAquaculture => 'Akuakultur';

  @override
  String get careGuideWarning => 'Tanda peringatan dini';

  @override
  String get profileCareGuideTitle => 'Panduan perawatan (luring)';

  @override
  String get profileCareGuideSubtitle =>
      'Catatan operasional spesies & tanaman — hanya saran';

  @override
  String get aquaFeedItem => 'Item pakan (kg, dari stok)';

  @override
  String get aquaFeedNotInList => 'Tidak ada di daftar (biarkan tidak tertaut)';

  @override
  String logoutKeepBody(int count) {
    return '$count catatan belum terkirim. Catatan tetap tersimpan di ponsel ini sampai Anda masuk lagi di sini.';
  }

  @override
  String get logoutKeep => 'Keluar dan simpan';

  @override
  String get logoutDelete => 'Hapus dan keluar';

  @override
  String logoutDeleteConfirm(int count) {
    return 'Hapus $count catatan yang belum terkirim? Tindakan ini tidak dapat dibatalkan.';
  }

  @override
  String othersUnsent(int count) {
    return '$count catatan milik orang lain menunggu di ponsel ini. Orang tersebut harus masuk di sini untuk mengirimnya.';
  }

  @override
  String dataAsOf(String time) {
    return 'Data per $time';
  }

  @override
  String get discardTitle => 'Buang data ini?';

  @override
  String discardBody(String kind, String time) {
    return '$kind dari $time akan dihapus. Tindakan ini tidak dapat dibatalkan.';
  }

  @override
  String get discardPhoto => 'Foto';

  @override
  String get errServerUnreachable =>
      'Server tidak dapat dihubungi. Periksa sinyal lalu coba lagi.';

  @override
  String get errNoPermission => 'Anda tidak memiliki izin untuk ini.';

  @override
  String get errTooMany => 'Terlalu banyak percobaan. Tunggu sebentar.';

  @override
  String get errUnknown => 'Tidak berhasil. Coba lagi.';

  @override
  String get configProblem =>
      'Aplikasi ini dibuat tanpa alamat server yang aman. Hubungi orang yang memasangnya.';

  @override
  String get hydroFlagEcLow => 'EC di bawah target';

  @override
  String get hydroFlagEcHigh => 'EC di atas target';

  @override
  String get hydroFlagSourceEcTooHigh =>
      'EC air baku sama atau di atas EC target';

  @override
  String get hydroFlagPhOutOfBand => 'pH di luar batas';

  @override
  String get hydroFlagSolutionWarm => 'Larutan terlalu hangat';

  @override
  String get hydroFlagDoLow => 'Oksigen terlarut rendah';

  @override
  String get hydroFlagFlushDue => 'Waktunya kuras reservoir';

  @override
  String get coldFlagCapacityShort => 'Kapasitas refrigerasi harian kurang';

  @override
  String get coldFlagPulldownShort => 'Kapasitas puncak pendinginan kurang';

  @override
  String get coldFlagTempOutOfBand => 'Suhu ruang dingin di luar batas';

  @override
  String get coldFlagDefrostNormal => 'Siklus defrost normal';

  @override
  String get coldFlagHumidityLow => 'Risiko susut kelembapan rendah';

  @override
  String get coldFlagDoorOpenSpike => 'Lonjakan pintu terbuka';

  @override
  String get coldFlagHoldAgingWarn => 'Peringatan lama simpan';

  @override
  String get coldFlagTelemetryStale => 'Telemetri ruang dingin kedaluwarsa';

  @override
  String get fcCaraBenarChip => 'Cara Benar (SOP)';

  @override
  String get fcSopWatchOut => 'Hindari kesalahan ini';

  @override
  String get fcAdvisoryNote =>
      'Panduan praktik operasional saja — bukan diagnosis medis hewan atau agronomi.';

  @override
  String get fcCareGuideLink => 'Buka Panduan Rawat';

  @override
  String get fcSopFeedTitle => 'SOP Pemberian Pakan Ternak';

  @override
  String get fcSopFeedStep1 =>
      'Bersihkan palung pakan dan buang sisa pakan yang basi, basah, atau berjamur.';

  @override
  String get fcSopFeedStep2 =>
      'Berikan hijauan sebelum konsentrat agar pencernaan dan pH rumen tetap stabil.';

  @override
  String get fcSopFeedStep3 =>
      'Pastikan air minum bersih terisi penuh dan mengalir lancar sebelum meninggalkan kandang.';

  @override
  String get fcSopFeedStep4 =>
      'Jika sisa pakan sebelumnya lebih dari 20%, catat dan cek nafsu makan ternak.';

  @override
  String get fcSopFeedWatchOut =>
      'Jangan menumpuk konsentrat baru di atas sisa pakan yang asam atau berjamur.';

  @override
  String get fcSopFeedNoteRuminant =>
      'Ruminansia (sapi/kambing/domba): jaga porsi hijauan 60–80% dan tambah konsentrat bertahap.';

  @override
  String get fcSopFeedNotePig =>
      'Babi: jaga kebersihan tempat pakan dan pastikan aliran nipple air minum lancar.';

  @override
  String get fcSopFeedNotePoultry =>
      'Unggas: ratakan pakan di seluruh wadah agar semua ternak makan tanpa berdesakan.';

  @override
  String get fcSopSprayTitle => 'SOP Penyemprotan & Perlakuan Tanaman';

  @override
  String get fcSopSprayStep1 =>
      'Pakai APD lengkap (sarung tangan, masker/respirator, kacamata, sepatu bot) sebelum membuka kemasan.';

  @override
  String get fcSopSprayStep2 =>
      'Cek arah angin dan jendela hujan — hindari menyemprot saat angin kencang atau menjelang hujan.';

  @override
  String get fcSopSprayStep3 =>
      'Cek pola semprot nozel dan ukur volume tangki sebelum mencampur bahan.';

  @override
  String get fcSopSprayStep4 =>
      'Catat hari PHI secara tepat dan beri tanda batas zona yang sudah disemprot.';

  @override
  String get fcSopSprayWatchOut =>
      'Jangan menyemprot melawan arah angin atau melewatkan bilas tangki dan nozel setelah selesai.';

  @override
  String get fcSopWaterTitle => 'SOP Pengukuran Air Akuakultur';

  @override
  String get fcSopWaterStep1 =>
      'Ambil sampel pada kedalaman 30–50 cm di bawah permukaan, jauh dari kincir dan pintu masuk air.';

  @override
  String get fcSopWaterStep2 =>
      'Catat DO pagi hari (titik terendah) dan pH/suhu siang-sore hari (titik puncak).';

  @override
  String get fcSopWaterStep3 =>
      'Bilas probe atau botol uji dua kali dengan air kolam sebelum membaca hasil.';

  @override
  String get fcSopWaterStep4 =>
      'Amati perilaku ikan/udang (mengapung di permukaan, lesu) serta warna air saat mengukur.';

  @override
  String get fcSopWaterWatchOut =>
      'Jangan mengisi 0 untuk parameter yang tidak diukur — biarkan berstatus Kosong/Missing.';

  @override
  String get fcSopHarvestTitle => 'SOP Panen Tanaman';

  @override
  String get fcSopHarvestStep1 =>
      'Pastikan masa tunggu panen (PHI) di zona ini sudah selesai sebelum memetik.';

  @override
  String get fcSopHarvestStep2 =>
      'Panen sesuai tingkat kematangan target dan taruh hasil di wadah bersih, bukan di tanah.';

  @override
  String get fcSopHarvestStep3 =>
      'Pisahkan hasil yang rusak, terserang hama, atau tidak masuk mutu di pinggir lahan.';

  @override
  String get fcSopHarvestStep4 =>
      'Timbang atau hitung peti dengan teliti dan catat data panen segera.';

  @override
  String get fcSopHarvestWatchOut =>
      'Jangan mencampur hasil dari zona yang masih dalam masa PHI dengan lot yang sudah aman.';

  @override
  String get fcSopPalmTitle => 'SOP Panen TBS Kelapa Sawit';

  @override
  String get fcSopPalmStep1 =>
      'Cek kematangan (Fraksi 2–3 optimal: minimal 1–2 brondolan per kg atau 10+ brondolan di piringan).';

  @override
  String get fcSopPalmStep2 =>
      'Potong tandan matang dengan gagang pendek rapi (di bawah 2,5 cm) dan susun pelepah di gawangan.';

  @override
  String get fcSopPalmStep3 =>
      'Kutip seluruh brondolan dari piringan dan tumpukan pelepah.';

  @override
  String get fcSopPalmStep4 =>
      'Pastikan blok atau zona tidak sedang dalam masa tunggu PHI sebelum muat.';

  @override
  String get fcSopPalmWatchOut =>
      'Jangan memotong buah mentah hitam (Fraksi 00) atau meninggalkan brondolan tidak terkutip.';

  @override
  String get fcGuideBcsButton => 'Panduan BCS 1–5';

  @override
  String get fcGuideBcsTitle => 'Skor Kondisi Tubuh (BCS 1–5)';

  @override
  String get fcGuideBcsSubtitle =>
      'Cek visual dan raba pada rusuk, punggung, dan pangkal ekor (panduan)';

  @override
  String get fcBcs1Title => '1 · Sangat Kurus';

  @override
  String get fcBcs1Cue =>
      'Tulang punggung & rusuk menonjol tajam; pangkal ekor cekung dalam';

  @override
  String get fcBcs1Detail =>
      'Tulang rusuk, sayap tulang belakang, dan tulang pinggul menonjol tajam tanpa lapisan lemak. Evaluasi asupan pakan, air minum, dan cek parasit/kesehatan.';

  @override
  String get fcBcs2Title => '2 · Kurus';

  @override
  String get fcBcs2Cue => 'Rusuk & pinggul mudah diraba; otot punggung tipis';

  @override
  String get fcBcs2Detail =>
      'Rusuk terlihat atau teraba tanpa tekanan; sedikit cekung di pangkal ekor. Pertimbangkan menambah kepadatan energi/hijauan bila ternak sedang tumbuh atau menyusui.';

  @override
  String get fcBcs3Title => '3 · Ideal';

  @override
  String get fcBcs3Cue =>
      'Rusuk teraba dengan tekanan ringan; punggung & pangkal ekor rata';

  @override
  String get fcBcs3Detail =>
      'Lapisan lemak seimbang di rusuk dan pinggul; garis punggung halus tanpa cekungan dalam atau gumpalan lemak. Target ideal untuk pemeliharaan dan indukan.';

  @override
  String get fcBcs4Title => '4 · Gemuk';

  @override
  String get fcBcs4Cue =>
      'Rusuk sulit diraba; bantalan lemak tebal di pangkal ekor';

  @override
  String get fcBcs4Detail =>
      'Perlu tekanan kuat untuk meraba rusuk; terlihat timbunan lemak di pangkal ekor dan gelambir. Pantau porsi konsentrat agar tidak membebani metabolisme.';

  @override
  String get fcBcs5Title => '5 · Obesitas';

  @override
  String get fcBcs5Cue =>
      'Rusuk tertutup lemak; lipatan lemak tebal & tubuh mengotak';

  @override
  String get fcBcs5Detail =>
      'Rusuk dan tulang pinggul tidak teraba; lipatan lemak berat di pangkal ekor dan dada. Seimbangkan ulang ransum dengan lebih banyak hijauan dan kurangi konsentrat.';

  @override
  String get fcGuidePalmButton => 'Panduan Fraksi 00–5';

  @override
  String get fcGuidePalmTitle => 'Fraksi Kematangan TBS Sawit (00–5)';

  @override
  String get fcGuidePalmSubtitle =>
      'Cek warna buah dan jumlah brondolan sebelum memotong';

  @override
  String get fcPalmOptimalBadge => 'Optimal';

  @override
  String get fcPalmF00Title => 'Fraksi 00 · Sangat Mentah';

  @override
  String get fcPalmF00Cue =>
      'Buah hitam/ungu gelap · 0 brondolan · Jangan dipotong';

  @override
  String get fcPalmF01Title => 'Fraksi 0 · Mentah';

  @override
  String get fcPalmF01Cue =>
      'Oranye-hitam gelap · 1–2 brondolan · Biarkan di pohon';

  @override
  String get fcPalmF1Title => 'Fraksi 1 · Kurang Matang';

  @override
  String get fcPalmF1Cue =>
      'Merah-oranye di luar · <10 brondolan · Tunggu bila memungkinkan';

  @override
  String get fcPalmF2Title => 'Fraksi 2 · Matang Optimal';

  @override
  String get fcPalmF2Cue =>
      'Oranye-merah cerah · 10–25% buah luar membrondol · Siap panen';

  @override
  String get fcPalmF3Title => 'Fraksi 3 · Matang Optimal';

  @override
  String get fcPalmF3Cue =>
      'Oranye-merah tua · 25–50% buah luar membrondol · Siap panen';

  @override
  String get fcPalmF4Title => 'Fraksi 4 · Lewat Matang';

  @override
  String get fcPalmF4Cue =>
      '50–75% buah membrondol · Risiko ALB tinggi · Kutip semua brondolan';

  @override
  String get fcPalmF5Title => 'Fraksi 5 · Busuk / Terlalu Tua';

  @override
  String get fcPalmF5Cue =>
      '>75% buah membrondol · Buah dalam lepas · Pisahkan & bersihkan piringan';

  @override
  String get fcGuidePondButton => 'Panduan Warna Air';

  @override
  String get fcGuidePondTitle => 'Warna Air Kolam & Perilaku';

  @override
  String get fcGuidePondSubtitle =>
      'Cek visual lapangan bersama pengukuran DO, pH, dan NH3';

  @override
  String get fcPondGreenTitle => 'Hijau Cerah / Hijau Zaitun';

  @override
  String get fcPondGreenCue =>
      'Keseimbangan fitoplankton sehat — lanjutkan aerasi dan pakan normal.';

  @override
  String get fcPondBrownTitle => 'Hijau Kecokelatan / Cokelat Teh';

  @override
  String get fcPondBrownCue =>
      'Plankton/diatom sehat — umum pada kolam udang dan ikan yang stabil.';

  @override
  String get fcPondDarkTitle => 'Hijau Sangat Pekat / Lapisan Busa';

  @override
  String get fcPondDarkCue =>
      'Ledakan alga — berisiko DO anjlok malam hari dan pH naik tajam siang hari.';

  @override
  String get fcPondClearTitle => 'Air Jernih / Pucat';

  @override
  String get fcPondClearCue =>
      'Plankton rendah — cahaya tembus dasar, memicu lumut dasar dan fluktuasi suhu.';

  @override
  String get fcPondRedTitle => 'Kemerahan / Karat / Keruh Susu';

  @override
  String get fcPondRedCue =>
      'Plankton kolaps atau beban lumpur/organik tinggi — cek DO & NH3 segera.';

  @override
  String get fcPondBehaviorTitle => 'Tanda Perilaku Ikan & Udang';

  @override
  String get fcPondBehaviorHealthy =>
      'Sehat: berenang aktif di tengah air, pakan di anco habis stabil.';

  @override
  String get fcPondBehaviorGasping =>
      'Waspada: mengapung/mengambil udara di permukaan pagi — cek DO & kincir segera.';

  @override
  String get fcPondBehaviorLethargy =>
      'Waspada: berkumpul di pintu air, gerak lambat, atau sisa pakan menumpuk di anco.';

  @override
  String get fcHelperButton => 'Kalkulator';

  @override
  String get fcSprayCalcTitle => 'Kalkulator Encerkan Semprotan';

  @override
  String get fcSprayCalcSubtitle =>
      'Hitungan offline murni — input kosong tidak diisi 0';

  @override
  String get fcSprayTankVol => 'Volume tangki (L)';

  @override
  String get fcSprayDosePerL => 'Dosis per liter (ml/L)';

  @override
  String get fcSprayTankCount => 'Jumlah tangki';

  @override
  String get fcSprayMlPerTank => 'Produk per tangki';

  @override
  String get fcSprayTotalMix => 'Total produk / campuran';

  @override
  String get fcRationCalcTitle => 'Kalkulator Bagi Ransum';

  @override
  String get fcRationCalcSubtitle =>
      'Pembagian hijauan & konsentrat per ekor atau total kg';

  @override
  String get fcRationModeHead => 'Per ekor';

  @override
  String get fcRationModeTotal => 'Dari total kg';

  @override
  String get fcRationHeadCount => 'Jumlah ekor';

  @override
  String get fcRationKgPerHead => 'Pakan per ekor (kg)';

  @override
  String get fcRationTotalInput => 'Total pakan (kg)';

  @override
  String get fcRationForagePct => 'Porsi hijauan (%)';

  @override
  String get fcRationTotalOut => 'Total ransum';

  @override
  String get fcRationForageOut => 'Hijauan';

  @override
  String get fcRationConcOut => 'Konsentrat';

  @override
  String get fcCopyTotalToForm => 'Salin total ke formulir';

  @override
  String get fcCopiedTotal => 'Total disalin ke kolom jumlah';

  @override
  String get fcWhyButton => 'Kenapa?';

  @override
  String get fcWhyMattersLabel => 'Kenapa ini penting';

  @override
  String get fcWhatToCheckLabel => 'Apa yang perlu dicek';

  @override
  String get fcWhyPhiHoldWhy =>
      'Residu perlakuan tanaman butuh waktu urai agar hasil panen aman dikonsumsi.';

  @override
  String get fcWhyPhiHoldCheck =>
      'Cek tanggal selesai PHI di zona ini dan tunda panen hingga masa tunggu lewat.';

  @override
  String get fcWhyPhiConflictWhy =>
      'Memanen di dalam masa tunggu PHI berisiko meninggalkan residu berlebih pada hasil.';

  @override
  String get fcWhyPhiConflictCheck =>
      'Periksa tanggal semprot dan hari PHI, lalu pisahkan hasil yang terlanjur dipanen.';

  @override
  String get fcWhyRetroPhiWhy =>
      'Pencatatan semprot mundur tumpang tindih dengan panen yang sudah tercatat di masa PHI.';

  @override
  String get fcWhyRetroPhiCheck =>
      'Pastikan tanggal semprot yang benar dan lapor ke pengawas untuk cek lot terkait.';

  @override
  String get fcWhyWithdrawalWhy =>
      'Masa henti obat atau vaksin melindungi keamanan pangan dan kepatuhan mutu.';

  @override
  String get fcWhyWithdrawalCheck =>
      'Tunggu hingga tanggal selesai masa henti sebelum mengirim susu, telur, atau ternak.';

  @override
  String get fcWhyRetroWithdrawalWhy =>
      'Pencatatan obat mundur tumpang tindih dengan hasil atau panen yang sudah tercatat.';

  @override
  String get fcWhyRetroWithdrawalCheck =>
      'Periksa tanggal perlakuan dan lapor ke pengawas untuk karantina lot terkait.';

  @override
  String get fcWhyHeatMildWhy =>
      'Indeks panas tinggi menurunkan nafsu makan dan memperlambat pertambahan bobot atau susu.';

  @override
  String get fcWhyHeatMildCheck =>
      'Cek naungan, sirkulasi udara, dan ketersediaan air minum bersih yang sejuk.';

  @override
  String get fcWhyHeatCritWhy =>
      'Beban panas ekstrem dapat membuat ternak cepat lelah dan menurunkan keselamatan.';

  @override
  String get fcWhyHeatCritCheck =>
      'Segera beri naungan, ventilasi, dan air sejuk; hindari pemindahan saat tengah hari.';

  @override
  String get fcWhyAppetiteWhy =>
      'Penurunan makan mendadak sering menjadi tanda awal stres panas, air, atau kandang.';

  @override
  String get fcWhyAppetiteCheck =>
      'Periksa kebersihan palung, aliran air minum, dan amati ternak yang tampak lesu.';

  @override
  String get fcWhyOvercrowdWhy =>
      'Kepadatan kandang terlalu tinggi meningkatkan persaingan, panas, dan risiko penyakit.';

  @override
  String get fcWhyOvercrowdCheck =>
      'Bandingkan jumlah ekor dengan kapasitas kandang dan rencanakan pemecahan kelompok.';

  @override
  String get fcWhyAmmoniaWhy =>
      'Amonia tak terionisasi (NH3) naik saat pH dan suhu tinggi serta cepat merusak insang.';

  @override
  String get fcWhyAmmoniaCheck =>
      'Kurangi atau hentikan pakan sementara, cek aerasi, dan evaluasi pergantian air.';

  @override
  String get fcWhyDoWhy =>
      'Oksigen terlarut (DO) rendah membuat ikan/udang kekurangan oksigen dan naik ke permukaan.';

  @override
  String get fcWhyDoCheck =>
      'Pastikan kincir/aerator menyala penuh, kurangi pakan, dan ukur ulang DO saat subuh.';

  @override
  String get fcWhyPhWhy =>
      'Perubahan pH yang tajam membuat insang stres dan menaikkan racun amonia.';

  @override
  String get fcWhyPhCheck =>
      'Bandingkan pH pagi dan sore, lalu cek kepadatan plankton serta alkalinitas air.';

  @override
  String get fcWhyMoistureDropWhy =>
      'Penurunan kelembapan tanah mendadak berarti air hilang dari zona akar lebih cepat dari normal.';

  @override
  String get fcWhyMoistureDropCheck =>
      'Periksa jalur irigasi dari kebocoran, jadwal terlewat, atau posisi sensor tanah.';

  @override
  String get fcWhyClogLeakWhy =>
      'Aliran atau tekanan di luar batas wajar menandakan emiter tersumbat atau pipa bocor.';

  @override
  String get fcWhyClogLeakCheck =>
      'Telusuri jalur pipa untuk memeriksa katup, filter, emiter, dan alat ukur tekanan.';

  @override
  String get fcWhyNutrientDefWhy =>
      'Pemberian hara lebih rendah dari kebutuhan tanaman pada fase tumbuh saat ini.';

  @override
  String get fcWhyNutrientDefCheck =>
      'Tinjau catatan pemupukan terakhir dan pastikan jadwal pemupukan berikutnya.';

  @override
  String get fcWhyDataIncWhy =>
      'Data yang kosong menghambat perhitungan harian air, iklim, atau hasil panen yang akurat.';

  @override
  String get fcWhyDataIncCheck =>
      'Lengkapi bacaan lapangan yang kosong atau cek apakah sensor stasiun sedang offline.';

  @override
  String get fdHubTitle => 'Latihan Lapangan 60 Detik';

  @override
  String get fdHubSubtitle =>
      'Penyegar singkat SOP & keselamatan offline — hanya panduan';

  @override
  String fdBadgesEarnedCount(int earned, int total) {
    return '$earned / $total Lencana Diraih';
  }

  @override
  String get fdProfileTileTitle => 'Latihan Lapangan';

  @override
  String get fdProfileTileSubtitle =>
      'Penyegar 60 detik offline & lencana keahlian';

  @override
  String fdProfileBadgeCount(int earned, int total) {
    return '$earned / $total lencana';
  }

  @override
  String get fdCareGuideCta => 'Coba Latihan 60 Detik';

  @override
  String get fdDurationTag => '~60 dtk';

  @override
  String get fdBadgeEarned => 'Lencana Diraih';

  @override
  String get fdNotStarted => 'Belum mulai';

  @override
  String fdBestScore(int score, int total) {
    return 'Terbaik: $score/$total';
  }

  @override
  String get fdStartButton => 'Mulai';

  @override
  String get fdPracticeAgainButton => 'Latih Lagi';

  @override
  String fdQuestionProgress(int current, int total) {
    return '$current / $total';
  }

  @override
  String get fdFeedbackCorrect => 'Tepat sekali!';

  @override
  String get fdFeedbackReview => 'Cek bagus — ini alasannya:';

  @override
  String get fdNextButton => 'Lanjut';

  @override
  String get fdFinishButton => 'Lihat Hasil';

  @override
  String get fdResultTitlePassed => 'Lencana Keahlian Diraih!';

  @override
  String get fdResultTitleRetry => 'Usaha Bagus — Terus Berlatih';

  @override
  String fdResultScore(int score, int total) {
    return 'Skor: $score / $total';
  }

  @override
  String get fdResultPassedBody =>
      'Anda meraih skor 3/3 dan mendapatkan lencana keahlian lokal ini.';

  @override
  String get fdResultRetryBody =>
      'Raih skor 3/3 untuk mendapatkan lencana. Tinjau langkahnya dan coba lagi kapan saja.';

  @override
  String get fdTryAgainButton => 'Coba Lagi';

  @override
  String get fdDoneButton => 'Selesai';

  @override
  String get fdOpenCareGuideButton => 'Buka Panduan Rawat';

  @override
  String get fdDomainCrop => 'Tanaman';

  @override
  String get fdDomainLivestock => 'Ternak';

  @override
  String get fdDomainAqua => 'Akuakultur';

  @override
  String get fdDomainRecords => 'Catatan Lapangan';

  @override
  String get fdD1Title => 'Penyemprotan Aman & Masa Tunggu Panen';

  @override
  String get fdD1Badge => 'Penyemprot Aman';

  @override
  String get fdD1Q1 =>
      'Sebelum membuka kemasan semprotan tanaman, apa cek keselamatan pertama?';

  @override
  String get fdD1Q1A =>
      'Pakai APD lengkap: sarung tangan, masker/respirator, kacamata, dan sepatu bot.';

  @override
  String get fdD1Q1B =>
      'Aduk pekatan langsung dengan tangan kosong untuk cek kekentalan.';

  @override
  String get fdD1Q1C => 'Baru pakai masker setelah selesai menyemprot.';

  @override
  String get fdD1Q1Why =>
      'Bahan semprot pekat paling cepat menyerap lewat kulit dan mata saat mencampur.';

  @override
  String get fdD1Q2 => 'Kapan Anda harus menunda penyemprotan di zona tanaman?';

  @override
  String get fdD1Q2A => 'Pagi hari saat daun kering dan angin tenang.';

  @override
  String get fdD1Q2B => 'Saat angin kencang atau menjelang hujan deras.';

  @override
  String get fdD1Q2C => 'Saat tangki punggung terisi setengah.';

  @override
  String get fdD1Q2Why =>
      'Angin membawa semprotan ke blok lain, dan hujan membilas bahan sebelum bekerja.';

  @override
  String get fdD1Q3 =>
      'Apa arti status masa tunggu panen (PHI) yang masih aktif?';

  @override
  String get fdD1Q3A => 'Semprot ulang blok satu kali lagi sebelum dipetik.';

  @override
  String get fdD1Q3B =>
      'Tunggu hingga tanggal selesai PHI lewat sebelum memanen.';

  @override
  String get fdD1Q3C =>
      'Campur peti panen dari zona PHI dengan zona yang sudah aman.';

  @override
  String get fdD1Q3Why =>
      'PHI memberi waktu residu perlakuan terurai agar hasil panen tetap aman.';

  @override
  String get fdD2Title => 'Pemberian Pakan Ternak yang Benar';

  @override
  String get fdD2Badge => 'Pemberi Pakan Cermat';

  @override
  String get fdD2Q1 =>
      'Bagaimana urutan yang benar saat memberi hijauan dan konsentrat pada ruminansia?';

  @override
  String get fdD2Q1A => 'Berikan hijauan sebelum konsentrat.';

  @override
  String get fdD2Q1B => 'Tuang konsentrat di atas sisa pakan yang basah.';

  @override
  String get fdD2Q1C =>
      'Lewati hijauan sama sekali saat ternak terlihat lapar.';

  @override
  String get fdD2Q1Why =>
      'Hijauan lebih dulu menjaga pH rumen stabil dan mencegah gangguan cerna akibat konsentrat.';

  @override
  String get fdD2Q2 =>
      'Sebelum menuang pakan baru ke palung, apa yang wajib diperiksa?';

  @override
  String get fdD2Q2A =>
      'Sisa pakan basi atau berjamur dibuang bersih dan air minum terisi penuh.';

  @override
  String get fdD2Q2B => 'Pastikan tidak ada air minum di dekat palung.';

  @override
  String get fdD2Q2C => 'Pastikan kandang lain belum diberi makan.';

  @override
  String get fdD2Q2Why =>
      'Sisa pakan berjamur merusak pakan baru, dan kurang air langsung menurunkan nafsu makan.';

  @override
  String get fdD2Q3 =>
      'Lebih dari 20% pakan sebelumnya masih tersisa di palung. Apa tindakan Anda?';

  @override
  String get fdD2Q3A => 'Tumpuk porsi ganda di atas sisa pakan.';

  @override
  String get fdD2Q3B =>
      'Catat sisa pakan dan cek air minum, panas kandang, serta nafsu makan ternak.';

  @override
  String get fdD2Q3C => 'Catat 0 kg pakan tanpa memeriksa kandang.';

  @override
  String get fdD2Q3Why =>
      'Sisa pakan >20% mendadak sering menjadi tanda awal stres panas, masalah air, atau gangguan kesehatan.';

  @override
  String get fdD3Title => 'Stres Panas & Masa Henti Obat';

  @override
  String get fdD3Badge => 'Pelindung Ternak';

  @override
  String get fdD3Q1 => 'Mana tanda awal stres panas pada sapi atau kambing?';

  @override
  String get fdD3Q1A => 'Mengunyah tenang sambil beristirahat di tempat teduh.';

  @override
  String get fdD3Q1B =>
      'Napas terengah-engah cepat dan berkumpul di dekat tempat minum.';

  @override
  String get fdD3Q1C => 'Pertambahan bobot stabil setelah pakan pagi.';

  @override
  String get fdD3Q1Why =>
      'Napas terengah dan berkerumun di tempat minum menandakan beban panas sebelum kelelahan berat.';

  @override
  String get fdD3Q2 =>
      'Nafsu makan ternak turun mendadak di siang panas. Apa yang pertama dicek?';

  @override
  String get fdD3Q2A =>
      'Pindahkan seluruh kelompok melintasi kebun saat tengah hari.';

  @override
  String get fdD3Q2B =>
      'Cek naungan, aliran udara, dan akses air minum bersih yang sejuk.';

  @override
  String get fdD3Q2C => 'Cabut air minum sampai sore hari.';

  @override
  String get fdD3Q2Why =>
      'Naungan, ventilasi, dan air sejuk segera meredakan beban panas tanpa stres pemindahan.';

  @override
  String get fdD3Q3 =>
      'Mengapa susu, telur, atau penjualan ternak diblokir saat masa henti obat aktif?';

  @override
  String get fdD3Q3A =>
      'Residu obat butuh waktu keluar agar produk pangan tetap aman.';

  @override
  String get fdD3Q3B => 'Untuk menghemat bahan bakar angkut minggu ini.';

  @override
  String get fdD3Q3C =>
      'Karena timbangan tidak bisa menimbang ternak yang diobati.';

  @override
  String get fdD3Q3Why =>
      'Masa henti melindungi konsumen dan menjaga kepatuhan mutu lot kebun.';

  @override
  String get fdD4Title => 'Kematangan TBS & Brondolan';

  @override
  String get fdD4Badge => 'Penilai TBS Sawit';

  @override
  String get fdD4Q1 => 'Fraksi TBS mana yang optimal untuk panen kelapa sawit?';

  @override
  String get fdD4Q1A => 'Fraksi 00 (hitam pekat, nol brondolan).';

  @override
  String get fdD4Q1B =>
      'Fraksi 2–3 (oranye-merah cerah dengan 10–50% buah luar membrondol).';

  @override
  String get fdD4Q1C => 'Fraksi 5 (busuk, >75% membrondol).';

  @override
  String get fdD4Q1Why =>
      'Fraksi 2–3 menghasilkan rendemen minyak puncak tanpa asam lemak bebas tinggi.';

  @override
  String get fdD4Q2 =>
      'Setelah memotong tandan matang, apa yang harus dilakukan pada brondolan?';

  @override
  String get fdD4Q2A => 'Biarkan di tumpukan pelepah agar terurai.';

  @override
  String get fdD4Q2B =>
      'Kutip seluruh brondolan dari piringan dan tumpukan pelepah.';

  @override
  String get fdD4Q2C => 'Hanya kutip brondolan setiap hari Jumat.';

  @override
  String get fdD4Q2Why =>
      'Brondolan memiliki kandungan minyak tertinggi; membiarkannya adalah kehilangan hasil langsung.';

  @override
  String get fdD4Q3 =>
      'Sebelum memuat tandan dari blok sawit, apa yang harus dipastikan?';

  @override
  String get fdD4Q3A =>
      'Tidak ada masa tunggu PHI aktif di blok atau zona tersebut.';

  @override
  String get fdD4Q3B => 'Gagang tandan dibiarkan minimal 15 cm.';

  @override
  String get fdD4Q3C =>
      'Buah mentah Fraksi 00 ikut dimuat untuk memenuhi truk.';

  @override
  String get fdD4Q3Why =>
      'Kepastian bebas PHI mencegah hasil dari blok berperlakuan tercampur ke pengiriman pabrik.';

  @override
  String get fdD5Title => 'Air Tambak & Stres Ikan/Udang';

  @override
  String get fdD5Badge => 'Penjaga Kolam';

  @override
  String get fdD5Q1 =>
      'Kapan waktu terbaik mengukur Oksigen Terlarut (DO) kolam untuk cek titik terendah harian?';

  @override
  String get fdD5Q1A => 'Pagi hari sebelum matahari terbit atau saat fajar.';

  @override
  String get fdD5Q1B => 'Siang hari di bawah terik matahari.';

  @override
  String get fdD5Q1C => 'Hanya setelah pemberian pakan siang.';

  @override
  String get fdD5Q1Why =>
      'Alga dan biota kolam memakai oksigen semalaman, sehingga DO subuh adalah cek keselamatan terpenting.';

  @override
  String get fdD5Q2 =>
      'Ikan mengapung mengambil udara di permukaan saat fajar. Apa yang pertama dilakukan?';

  @override
  String get fdD5Q2A =>
      'Tabur pakan dua kali lipat untuk mengalihkan perhatian.';

  @override
  String get fdD5Q2B =>
      'Pastikan kincir/aerator menyala, hentikan pakan sementara, dan ukur DO.';

  @override
  String get fdD5Q2C => 'Isi 0 untuk DO karena tidak membawa alat ukur.';

  @override
  String get fdD5Q2Why =>
      'Ikan di permukaan menandakan DO rendah; menyalakan aerator dan menahan pakan mencegah oksigen makin turun.';

  @override
  String get fdD5Q3 =>
      'Air kolam berubah hijau sangat pekat berbusa atau mendadak kemerahan-karat. Apa peringatannya?';

  @override
  String get fdD5Q3A => 'Plankton sangat seimbang untuk tambah tebar.';

  @override
  String get fdD5Q3B =>
      'Ledakan atau kolaps plankton yang berisiko menurunkan DO malam dan menaikkan NH3.';

  @override
  String get fdD5Q3C => 'Suhu air membeku.';

  @override
  String get fdD5Q3Why =>
      'Plankton terlalu pekat atau mati massal membuat DO dan amonia cepat tidak stabil.';

  @override
  String get fdD6Title => 'Catatan Lapangan Akurat: Nol vs. Kosong';

  @override
  String get fdD6Badge => 'Penjaga Data';

  @override
  String get fdD6Q1 =>
      'Anda tidak mengukur amonia (NH3) kolam hari ini karena reagen habis. Apa yang harus dicatat?';

  @override
  String get fdD6Q1A =>
      'Biarkan berstatus Kosong/Missing, jangan pernah isi 0.';

  @override
  String get fdD6Q1B => 'Ketik 0 agar formulir terlihat lengkap.';

  @override
  String get fdD6Q1C => 'Salin angka kemarin tanpa mengukur.';

  @override
  String get fdD6Q1Why =>
      '0 berarti terukur nol amonia; Kosong/Missing memberi tahu sistem bahwa pengukuran tidak dilakukan.';

  @override
  String get fdD6Q2 =>
      'Mengapa tanggal penyemprotan dan pengobatan harus dicatat sesuai hari kejadian?';

  @override
  String get fdD6Q2A =>
      'Agar masa PHI dan masa henti terhitung akurat tanpa konflik mundur.';

  @override
  String get fdD6Q2B => 'Karena ponsel offline tidak bisa menyimpan tanggal.';

  @override
  String get fdD6Q2C => 'Agar grafik terlihat lebih rapi.';

  @override
  String get fdD6Q2Why =>
      'Tanggal akurat mencegah panen tidak sengaja di dalam masa tunggu keselamatan.';

  @override
  String get fdD6Q3 =>
      'Anda menyimpan catatan lapangan saat offline tanpa sinyal. Apa yang harus dilakukan?';

  @override
  String get fdD6Q3A => 'Hapus lalu ketik ulang tiga kali saat sinyal kembali.';

  @override
  String get fdD6Q3B =>
      'Biarkan di antrean offline — data akan tersinkron aman sekali dengan kunci idempotensi.';

  @override
  String get fdD6Q3C => 'Segera matikan ponsel.';

  @override
  String get fdD6Q3Why =>
      'Catatan di antrean membawa kunci unik sehingga sinkronisasi ulang tidak pernah menggandakan data.';

  @override
  String get draftRestored => 'Draf dipulihkan';

  @override
  String get draftClear => 'Hapus';

  @override
  String get waterAdviceTitle => 'Saran air';

  @override
  String get waterAdviceMoisture => 'Kelembapan tanah';

  @override
  String get waterAdviceRecommended => 'Saran irigasi';

  @override
  String get waterAdviceRunTime => 'Perkiraan lama menyala';

  @override
  String waterAdviceMinutes(String minutes) {
    return '$minutes mnt';
  }

  @override
  String waterAdviceMoistureDate(String date) {
    return 'Kelembapan tanggal $date';
  }

  @override
  String waterAdviceCalculated(String date) {
    return 'Dihitung untuk $date';
  }

  @override
  String get waterAdviceNotCalculated => 'Belum dihitung';

  @override
  String get waterSourceMeasured => 'Diukur';

  @override
  String get waterSourceImported => 'Diimpor';

  @override
  String get waterSourceEstimated => 'Perkiraan';

  @override
  String get waterSourceCarried => 'Dari hari sebelumnya';

  @override
  String get waterSourceMissing => 'Belum dicatat';

  @override
  String stillMissingAllZones(int count) {
    return 'Tampilkan semua $count zona';
  }

  @override
  String stillMissingAllHerds(int count) {
    return 'Tampilkan semua $count kawanan';
  }

  @override
  String get stillMissingTitle => 'Belum diisi hari ini';

  @override
  String get stillMissingNone => 'Tidak ada yang kurang hari ini.';

  @override
  String get stillMissingReading => 'Belum ada pembacaan hari ini';

  @override
  String get stillMissingFeeding => 'Belum ada pemberian pakan hari ini';

  @override
  String get sentTodayTitle => 'Terkirim hari ini';

  @override
  String get sentTodayEmpty => 'Belum ada yang dikonfirmasi server hari ini.';

  @override
  String get sentSynced => 'Tersinkron';

  @override
  String get syncItemAquaReading => 'Pembacaan kualitas air';

  @override
  String get syncItemAquaPrepLog => 'Log persiapan kolam';

  @override
  String get syncItemAquaEvent => 'Kegiatan budidaya perairan';

  @override
  String get aquaTabPrep => 'Persiapan';

  @override
  String get aquaTabHealth => 'Kesehatan';

  @override
  String get aquaHealthHint =>
      'Catatan observasional non-diagnostik disimpan offline hingga tersinkron. Hari henti obat positif mengunci panen kohort.';

  @override
  String get aquaHealthCohort => 'Kohort (opsional)';

  @override
  String get aquaHealthNone => 'Tidak ada';

  @override
  String get aquaHealthVisitor => 'Nama pemeriksa';

  @override
  String get aquaHealthVisitType => 'Jenis kunjungan';

  @override
  String get aquaHealthWithdrawalDays => 'Hari henti obat (opsional)';

  @override
  String get aquaHealthObservations => 'Observasi';

  @override
  String get aquaHealthNotes => 'Catatan non-diagnostik';

  @override
  String get aquaHealthActions => 'Tindakan disarankan';

  @override
  String get aquaHealthSave => 'Simpan kunjungan';

  @override
  String get aquaHealthSaved => 'Kunjungan kesehatan masuk antrean.';

  @override
  String get aquaHealthRoutineCheck => 'Pemeriksaan rutin';

  @override
  String get aquaHealthMortality => 'Investigasi mortalitas';

  @override
  String get aquaHealthWaterIncident => 'Insiden air';

  @override
  String get aquaHealthTreatmentFollowup => 'Tindak lanjut perawatan';

  @override
  String get aquaHealthBiosecurity => 'Biosekuriti';

  @override
  String get aquaHealthOther => 'Lainnya';

  @override
  String get aquaPrepHint =>
      'Disimpan offline hingga tersinkron. Jumlah kosong tetap tidak tercatat (bukan nol).';

  @override
  String get aquaPrepActivity => 'Aktivitas';

  @override
  String get aquaPrepPreviousCohort => 'Kohort sebelumnya (opsional)';

  @override
  String get aquaPrepNextCohort => 'Kohort berikutnya (opsional)';

  @override
  String get aquaPrepNoneCohort => 'Tidak ada';

  @override
  String get aquaPrepQuantity => 'Jumlah';

  @override
  String get aquaPrepUom => 'Satuan (mis. kg, L)';

  @override
  String get aquaPrepExchangePct => 'Pergantian air (%)';

  @override
  String get aquaPrepExchangePctInvalid =>
      'Pergantian air harus antara 0 dan 100%.';

  @override
  String get aquaPrepDrying => 'Pengeringan';

  @override
  String get aquaPrepLiming => 'Pengapuran';

  @override
  String get aquaPrepWaterExchange => 'Pergantian air';

  @override
  String get aquaPrepFertilizing => 'Pemupukan';

  @override
  String get aquaPrepDisinfection => 'Disinfeksi';

  @override
  String get aquaPrepOther => 'Lainnya';

  @override
  String get vaccinationSelectAll => 'Pilih semua';

  @override
  String get vaccinationClearSelection => 'Hapus pilihan';

  @override
  String vaccinationSelectedCount(int count) {
    return '$count dipilih';
  }

  @override
  String vaccinationShortfallBadge(String count) {
    return 'Kekurangan stok: $count dosis';
  }

  @override
  String vaccinationDemandBadge(String count) {
    return '30 hari ke depan: butuh $count dosis';
  }

  @override
  String get uiLoading => 'Memuat...';

  @override
  String get alertDetailTitle => 'Detail Peringatan';

  @override
  String alertDetailFirstSeen(String date) {
    return 'Pertama terlihat: $date';
  }

  @override
  String get alertDetailHistoryTitle => 'Riwayat Status';

  @override
  String get alertDetailHistoryEmpty =>
      'Belum ada perubahan status yang tercatat.';

  @override
  String get alertDetailHistoryOffline =>
      'Riwayat status memerlukan koneksi langsung.';

  @override
  String get alertDetailHistoryError => 'Gagal memuat riwayat status saat ini.';

  @override
  String get alertDetailHistoryInitial => 'Dibuka';

  @override
  String get alertDetailMapTapHint => 'Ketuk untuk membuka peta kebun';

  @override
  String get alertDetailMapFallback =>
      'Pratinjau peta tidak tersedia offline — ketuk untuk membuka peta.';

  @override
  String get alertDetailCreateWorkOrder => 'Buat perintah kerja';

  @override
  String get alertDetailViewDetails => 'Lihat detail';

  @override
  String get supervisorToolsTitle => 'Alat Supervisor';

  @override
  String get supervisorToolsCreateWorkOrder => 'Perintah kerja baru';

  @override
  String get supervisorToolsSoilTest => 'Uji tanah';

  @override
  String get supervisorToolsLineAttributes => 'Atribut jalur';

  @override
  String get supervisorToolsPowerLimits => 'Batas daya';

  @override
  String get supervisorToolsMaterialRequest => 'Minta material';

  @override
  String get supervisorToolsInternalTransfer => 'Transfer internal';

  @override
  String get supervisorToolsRoleRequired =>
      'Peran supervisor atau lebih tinggi diperlukan.';

  @override
  String get managerToolsRoleRequired =>
      'Peran manajer atau lebih tinggi diperlukan.';

  @override
  String get versionedEffectiveNote =>
      'Catatan berversi sesuai tanggal efektif — tidak mengubah perhitungan sebelumnya.';

  @override
  String get woCreateTitle => 'Buat Perintah Kerja';

  @override
  String get woCreateTitleLabel => 'Judul';

  @override
  String get woCreateTitleRequired => 'Masukkan judul perintah kerja.';

  @override
  String get woCreateDescriptionLabel => 'Deskripsi (opsional)';

  @override
  String get woCreatePriorityLabel => 'Prioritas';

  @override
  String get woCreatePriorityLow => 'Rendah';

  @override
  String get woCreatePriorityNormal => 'Normal';

  @override
  String get woCreatePriorityHigh => 'Tinggi';

  @override
  String get woCreateDueDateLabel => 'Batas waktu (opsional)';

  @override
  String get woCreateAssigneeLabel => 'Penanggung jawab (opsional)';

  @override
  String get woCreateAssigneeUnassigned => 'Belum ditugaskan';

  @override
  String get woCreateTargetTypeLabel => 'Jenis target (opsional)';

  @override
  String get woCreateTargetNone => 'Tanpa target';

  @override
  String get woCreateTargetZone => 'Zona';

  @override
  String get woCreateTargetEquipment => 'Alat / Mesin';

  @override
  String get woCreateTargetGroup => 'Kelompok ternak';

  @override
  String get woCreateTargetLabel => 'Target';

  @override
  String get woCreateChecklistTitle => 'Daftar periksa';

  @override
  String get woCreateChecklistAdd => 'Tambah item';

  @override
  String get woCreateChecklistHint => 'Langkah daftar periksa';

  @override
  String workWatchOut(String hint) {
    return 'Hindari: $hint';
  }

  @override
  String get woCreateChecklistWatchOut =>
      'Kesalahan yang perlu dihindari (opsional)';

  @override
  String get woCreateChecklistRequired => 'Wajib';

  @override
  String get woCreateSubmit => 'Simpan perintah kerja';

  @override
  String get woCreateDraftRestored => 'Draf yang belum disimpan dipulihkan.';

  @override
  String get soilTestTitle => 'Uji Tanah';

  @override
  String get soilTestZoneLabel => 'Zona';

  @override
  String get soilTestDateLabel => 'Tanggal sampel';

  @override
  String get soilTestDepthLabel => 'Kedalaman sampel';

  @override
  String get soilTestBulkDensityLabel => 'Berat isi (bulk density)';

  @override
  String get soilTestEcLabel => 'EC_e tanah';

  @override
  String get soilTestUnitLabel => 'Satuan input hara';

  @override
  String get soilTestUnitKgHa => 'kg/ha';

  @override
  String get soilTestUnitMgKg => 'mg/kg';

  @override
  String get soilTestBasisLabel => 'Basis P / K';

  @override
  String get soilTestBasisElemental => 'Elemental (P, K)';

  @override
  String get soilTestBasisOxide => 'Oksida (P2O5, K2O)';

  @override
  String get soilTestNLabel => 'N tersedia';

  @override
  String get soilTestPLabel => 'P tersedia';

  @override
  String get soilTestKLabel => 'K tersedia';

  @override
  String get soilTestOrganicNLabel => 'N organik';

  @override
  String get soilTestSourceLabel => 'Sumber';

  @override
  String get soilTestQualityLabel => 'Kualitas';

  @override
  String get soilTestNotesLabel => 'Catatan lab (opsional)';

  @override
  String get soilTestBlankError =>
      'Masukkan setidaknya satu hasil ukur (EC_e, N, P, atau K).';

  @override
  String get soilTestMgKgMetaRequired =>
      'Kedalaman dan berat isi wajib diisi untuk mg/kg.';

  @override
  String get soilTestSubmit => 'Simpan uji tanah';

  @override
  String get soilTestSaved => 'Uji tanah masuk antrean sinkronisasi.';

  @override
  String get lineAttrTitle => 'Atribut Jalur Irigasi';

  @override
  String get lineAttrLineLabel => 'Jalur irigasi';

  @override
  String get lineAttrEffectiveDateLabel => 'Berlaku mulai';

  @override
  String get lineAttrMethodLabel => 'Metode irigasi';

  @override
  String get lineAttrMethodDrip => 'Tetes (drip)';

  @override
  String get lineAttrMethodMicroSprinkler => 'Mikro-sprinkler';

  @override
  String get lineAttrMethodSprinkler => 'Sprinkler';

  @override
  String get lineAttrMethodFurrow => 'Alur (furrow)';

  @override
  String get lineAttrMethodFlood => 'Genang (flood)';

  @override
  String get lineAttrWettedFractionLabel => 'Fraksi basah (0.001–1)';

  @override
  String get lineAttrWaterEcLabel => 'EC_w air';

  @override
  String get lineAttrPressureLabel => 'Tekanan nominal';

  @override
  String get lineAttrNotesLabel => 'Catatan (opsional)';

  @override
  String get lineAttrWettedInvalid => 'Fraksi basah harus antara 0.001 dan 1.';

  @override
  String get lineAttrSubmit => 'Simpan atribut jalur';

  @override
  String get lineAttrNoLines => 'Belum ada data jalur irigasi.';

  @override
  String get powerLimitTitle => 'Batas Daya';

  @override
  String get powerLimitModeSupply => 'Batas sumber daya';

  @override
  String get powerLimitModePump => 'Beban pompa';

  @override
  String get powerLimitSupplyLabel => 'Sumber daya listrik';

  @override
  String get powerLimitPumpLabel => 'Pompa';

  @override
  String get powerLimitEffectiveDateLabel => 'Berlaku mulai';

  @override
  String get powerLimitMaxKwLabel => 'Batas daya maks';

  @override
  String get powerLimitRatedKwLabel => 'Daya terpasang pompa';

  @override
  String get powerLimitKwRequired => 'Masukkan nilai kW lebih dari 0.';

  @override
  String get powerLimitSubmit => 'Simpan catatan daya';

  @override
  String get powerLimitNoSupplies => 'Belum ada data sumber daya.';

  @override
  String get powerLimitNoPumps => 'Belum ada data pompa.';

  @override
  String get powerLimitOfflineHint =>
      'Hubungkan sekali untuk memuat sumber daya dan pompa.';

  @override
  String get matReqTitle => 'Minta Material';

  @override
  String get matReqItemLabel => 'Item gudang';

  @override
  String get matReqQuantityLabel => 'Jumlah diminta';

  @override
  String get matReqQuantityRequired => 'Masukkan jumlah lebih dari 0.';

  @override
  String get matReqRefTypeLabel => 'Untuk';

  @override
  String get matReqRefIdLabel => 'Target';

  @override
  String get matReqNeededByLabel => 'Dibutuhkan pada (opsional)';

  @override
  String get matReqSubmit => 'Kirim reservasi';

  @override
  String get matReqSaved => 'Reservasi material masuk antrean sinkronisasi.';

  @override
  String get transferTitle => 'Transfer Internal';

  @override
  String get transferDateLabel => 'Tanggal transfer';

  @override
  String get transferOriginLabel => 'Dari unit usaha';

  @override
  String get transferDestLabel => 'Ke unit usaha';

  @override
  String get transferKindLabel => 'Jenis transfer';

  @override
  String get transferKindResidueToFeed => 'Residu ke pakan';

  @override
  String get transferKindManureToSoil => 'Pupuk kandang ke lahan';

  @override
  String get transferKindByproductToFeed => 'Produk samping ke pakan';

  @override
  String get transferKindSharedResource => 'Sumber daya bersama';

  @override
  String get transferKindOther => 'Lainnya';

  @override
  String get transferDomainCrop => 'Tanaman';

  @override
  String get transferDomainHorticulture => 'Hortikultura';

  @override
  String get transferDomainLivestock => 'Ternak';

  @override
  String get transferDomainPostProduction => 'Pascapanen';

  @override
  String get transferDomainInventory => 'Inventori';

  @override
  String get transferItemLabel => 'Nama item';

  @override
  String get transferItemRequired => 'Masukkan nama item.';

  @override
  String get transferQuantityLabel => 'Jumlah';

  @override
  String get transferQuantityRequired => 'Masukkan jumlah lebih dari 0.';

  @override
  String get transferUomLabel => 'Satuan (mis. kg, L, karung)';

  @override
  String get transferUomRequired => 'Masukkan satuan.';

  @override
  String get transferUnitCostLabel => 'Biaya per unit (opsional)';

  @override
  String get transferNotesLabel => 'Catatan (opsional)';

  @override
  String get transferSubmit => 'Simpan transfer';

  @override
  String get transferSaved => 'Transfer internal masuk antrean sinkronisasi.';

  @override
  String get syncItemWorkOrderCreate => 'Perintah kerja baru';

  @override
  String get syncItemSoilTest => 'Uji tanah';

  @override
  String get syncItemLineAttribute => 'Atribut jalur';

  @override
  String get syncItemPowerLimit => 'Batas daya sumber';

  @override
  String get syncItemPowerLoad => 'Beban daya pompa';

  @override
  String get syncItemReservation => 'Reservasi material';

  @override
  String get syncItemInternalTransfer => 'Transfer internal';

  @override
  String get fieldMissingDash => '—';

  @override
  String get fieldPickDate => 'Pilih tanggal';

  @override
  String get fieldClear => 'Hapus';

  @override
  String get passportTitle => 'Paspor Aset';

  @override
  String get passportViewAction => 'Lihat Paspor Aset';

  @override
  String get passportClear => 'Aman';

  @override
  String passportHoldsActive(int count) {
    return '$count penahanan aktif';
  }

  @override
  String get passportHoldsTitle => 'Penahanan Aktif & Kepatuhan';

  @override
  String get passportHoldsNone =>
      'Tidak ada penahanan aktif atau konflik kepatuhan.';

  @override
  String get passportHoldPhi => 'Masa tunggu panen (PHI)';

  @override
  String get passportHoldPhiConflict => 'Konflik panen PHI';

  @override
  String get passportHoldRetroPhi => 'Penahanan PHI retroaktif';

  @override
  String get passportHoldWithdrawal => 'Masa tunggu obat aktif';

  @override
  String get passportHoldQuarantine => 'Penahanan karantina';

  @override
  String get passportHoldQa => 'Penahanan uji mutu';

  @override
  String get passportCurveTitle => 'Kurva Hasil & Pertumbuhan';

  @override
  String get passportCurveEmpty => 'Titik data belum mencukupi (—).';

  @override
  String get passportCostTitle => 'Akumulasi Biaya Produksi';

  @override
  String get passportUnitCost => 'Biaya satuan';

  @override
  String get passportTotalCost => 'Total akumulasi biaya';

  @override
  String get passportBreakeven => 'Harga impas';

  @override
  String get passportLotsTitle => 'Lot Ketertelusuran Terkait';

  @override
  String get passportLotsEmpty => 'Belum ada lot ketertelusuran terkait.';

  @override
  String get passportLineageTitle => 'Silsilah & Hierarki';

  @override
  String get passportEventsTitle => 'Riwayat Peristiwa Terkini';

  @override
  String get motherPregnant => 'Bunting';

  @override
  String get motherLactating => 'Menyusui';

  @override
  String get motherDry => 'Kering kandang';

  @override
  String get motherMatedUnchecked => 'Sudah dikawinkan, belum diperiksa';

  @override
  String get passportNewbornsTitle => 'Anak baru lahir';

  @override
  String passportNewbornAge(String days, String date) {
    return 'Umur $days hari, lahir $date';
  }

  @override
  String careCueHeatCheck(String tag, String date) {
    return '$tag: periksa birahi pada $date. Amati tanda-tanda birahi.';
  }

  @override
  String careCueBirthDue(String tag, String date) {
    return '$tag: perkiraan lahir $date. Sering periksa induknya.';
  }

  @override
  String careCueDryOff(String tag, String date) {
    return '$tag: jadwal kering kandang $date.';
  }

  @override
  String careCueWeaning(String tag, String date) {
    return '$tag: jadwal sapih $date.';
  }

  @override
  String careCueRebreed(String tag, String date) {
    return '$tag: bisa dikawinkan lagi mulai $date. Tanyakan pengawas Anda.';
  }

  @override
  String get passportOfflineNotice =>
      'Mode luring: hanya menampilkan data lokal tersimpan.';

  @override
  String get passportUnavailable => 'Paspor aset tidak tersedia saat luring.';

  @override
  String get passportTypeBlock => 'Blok';

  @override
  String get passportTypeZone => 'Zona';

  @override
  String get passportTypeAnimal => 'Ternak';

  @override
  String get passportTypeHerd => 'Kelompok';

  @override
  String get passportTypeWaterUnit => 'Unit Air';

  @override
  String get briefingCopy => 'Salin Ringkasan';

  @override
  String get briefingCopied => 'Ringkasan disalin.';

  @override
  String get briefingCopyFailed => 'Gagal menyalin ringkasan';

  @override
  String get briefingTitle => 'Ringkasan Pagi';

  @override
  String briefingZones(String count) {
    return 'Zona: $count';
  }

  @override
  String briefingWater(String count) {
    return 'Zona perlu air/perhatian: $count';
  }

  @override
  String briefingOpenAlerts(String count) {
    return 'Peringatan terbuka: $count';
  }

  @override
  String get briefingAlertsHeading => 'Peringatan Terbuka';

  @override
  String get briefingAlertsUnavailable => 'Daftar peringatan tidak tersedia.';

  @override
  String get briefingNoAlerts => 'Aman — tidak ada peringatan terbuka.';

  @override
  String get briefingAllClear =>
      'Aman — tidak ada peringatan terbuka atau zona cekaman.';

  @override
  String get briefingZonesHeading => 'Zona Perlu Perhatian / Irigasi';

  @override
  String briefingZoneLine(String zone, String recommended, String moisture) {
    return '$zone: rekomendasi $recommended, kelembapan $moisture';
  }

  @override
  String get briefingPlansHeading => 'Persetujuan Irigasi Tertunda';

  @override
  String get briefingOverdueHeading => 'Perintah Kerja Terlambat';

  @override
  String briefingOverdueLine(String title, String date, String priority) {
    String _temp0 = intl.Intl.selectLogic(priority, {
      'high': 'Tinggi',
      'low': 'Rendah',
      'other': 'Normal',
    });
    return '$title: jatuh tempo $date, prioritas $_temp0';
  }

  @override
  String get briefingFeedHeading => 'Kekurangan Pakan Belum Diselesaikan';

  @override
  String get briefingHandoverHeading => 'Serah Terima Shift Terakhir';

  @override
  String get briefingUnavailable => 'Tidak tersedia';

  @override
  String get briefingMissingHeading => 'Data Belum Lengkap';

  @override
  String briefingMissingMoisture(String count, String zones) {
    return 'Zona tanpa data air tanah ($count): $zones';
  }

  @override
  String briefingMissingReading(String count, String zones) {
    return 'Belum ada pembacaan hari ini ($count): $zones';
  }

  @override
  String briefingMissingFeeding(String count, String herds) {
    return 'Belum ada catatan pakan hari ini ($count): $herds';
  }

  @override
  String get briefingFooter =>
      'Ringkasan saran dari Bumi Agropastura — periksa lapangan sebelum bertindak.';

  @override
  String get briefingSeverityCritical => 'Kritis';

  @override
  String get briefingSeverityWarning => 'Peringatan';

  @override
  String get briefingSeverityInfo => 'Info';

  @override
  String briefingPlanLine(
    String zone,
    String date,
    String depth,
    String status,
  ) {
    return '$zone: $date, $depth, $status';
  }

  @override
  String get briefingPlanStatusSuggested => 'Disarankan';

  @override
  String get briefingPlanStatusPending => 'Menunggu persetujuan';

  @override
  String briefingFeedLine(String name, String requested, String issued) {
    return '$name: diminta $requested, dikeluarkan $issued';
  }

  @override
  String get briefingShiftMorning => 'Pagi';

  @override
  String get briefingShiftAfternoon => 'Sore';

  @override
  String get briefingShiftNight => 'Malam';

  @override
  String get briefingShiftDaily => 'Harian';

  @override
  String get briefingDomainAll => 'Semua bidang';

  @override
  String get briefingDomainCrop => 'Tanaman';

  @override
  String get briefingDomainLivestock => 'Peternakan';

  @override
  String get briefingDomainAquaculture => 'Akuakultur';

  @override
  String get briefingDomainWater => 'Air';

  @override
  String get briefingDomainInventory => 'Inventaris';

  @override
  String get briefingDomainEquipment => 'Peralatan';

  @override
  String get briefingDomainFieldOps => 'Operasi lapangan';

  @override
  String get briefingUnnamed => 'Tanpa nama';

  @override
  String get loginMethodEmail => 'Email';

  @override
  String get loginMethodPhone => 'Telepon (SMS)';

  @override
  String get loginPhoneLabel => 'Nomor telepon';

  @override
  String get loginPhoneHint => 'Awali dengan kode negara, misalnya +62812…';

  @override
  String get loginSendCode => 'Kirim kode';

  @override
  String get loginCodeLabel => 'Kode 6 digit';

  @override
  String get loginCodeSent =>
      'Jika nomor ini memiliki akun, kode sedang dikirim lewat SMS.';

  @override
  String get loginVerifyCode => 'Verifikasi dan masuk';

  @override
  String get loginResend => 'Kirim ulang';

  @override
  String loginResendIn(int seconds) {
    return 'Kirim ulang dalam $seconds dtk';
  }

  @override
  String get loginChangeNumber => 'Ganti nomor';

  @override
  String get loginPhoneInvalid => 'Periksa nomor telepon.';

  @override
  String get loginCodeInvalid => 'Kode salah atau sudah kedaluwarsa.';

  @override
  String get loginCodeTooMany =>
      'Terlalu banyak percobaan. Tunggu 15 menit, lalu coba lagi.';

  @override
  String get loginSmsUnavailable =>
      'Masuk lewat SMS belum diatur di server ini.';

  @override
  String get profileDisplayName => 'Nama tampilan';

  @override
  String get profileNameEdit => 'Ubah nama tampilan';

  @override
  String get profileNameOffline => 'Sambungkan internet untuk mengubah nama.';

  @override
  String get profileNameEmpty => 'Belum diisi';

  @override
  String get profileNameInvalid => 'Isi 1 sampai 80 karakter.';

  @override
  String get profileNameSaved => 'Nama tampilan disimpan.';

  @override
  String get fcPostHarvestSectionTitle => 'Panduan pascapanen';

  @override
  String get fcPostHarvestSopsLabel => 'Langkah kerja';

  @override
  String get fcPostHarvestVisualLabel => 'Yang perlu dilihat';

  @override
  String get fcSopCocoaTitle => 'Fermentasi kakao';

  @override
  String get fcSopCocoaStep1 =>
      'Gunakan buah matang dan sehat, lalu buang plasenta dan biji rusak.';

  @override
  String get fcSopCocoaStep2 =>
      'Isi kotak bersih berlubang drainase lalu tutup.';

  @override
  String get fcSopCocoaStep3 =>
      'Balik seluruh tumpukan sesuai jadwal kebun, pindahkan biji luar ke tengah.';

  @override
  String get fcSopCocoaStep4 =>
      'Periksa dengan membelah biji contoh, lalu segera jemur.';

  @override
  String get fcSopCocoaWatchOut =>
      'Jangan mencampur biji dari hari yang berbeda dalam satu kotak.';

  @override
  String get fcSopCoffeeTitle => 'Fermentasi kopi';

  @override
  String get fcSopCoffeeStep1 => 'Pisahkan ceri mentah dan yang mengapung.';

  @override
  String get fcSopCoffeeStep2 => 'Kupas kulit buah pada hari pemetikan.';

  @override
  String get fcSopCoffeeStep3 =>
      'Fermentasi dalam air bersih atau bak bersih sampai lapisan licin hilang saat digosok.';

  @override
  String get fcSopCoffeeStep4 => 'Cuci bersih lalu jemur dalam lapisan tipis.';

  @override
  String get fcSopCoffeeWatchOut =>
      'Jangan dibiarkan semalaman tanpa diperiksa; terlalu lama membuat rasa asam.';

  @override
  String get fcSopPaddyTitle => 'Penjemuran padi';

  @override
  String get fcSopPaddyStep1 => 'Rontokkan segera setelah dipotong.';

  @override
  String get fcSopPaddyStep2 =>
      'Hampar merata di terpal atau lantai jemur yang bersih.';

  @override
  String get fcSopPaddyStep3 => 'Aduk sering dan tutup sebelum hujan.';

  @override
  String get fcSopPaddyStep4 =>
      'Ukur beberapa contoh dengan alat ukur kadar air sebelum disimpan.';

  @override
  String get fcSopPaddyWatchOut =>
      'Jangan menilai kekeringan hanya dengan perasaan tangan atau menyimpan gabah hangat.';

  @override
  String get fcSopCarcassTitle => 'Pendinginan karkas';

  @override
  String get fcSopCarcassStep1 =>
      'Cuci tangan dan alat, dan jauhkan karkas dari lantai.';

  @override
  String get fcSopCarcassStep2 => 'Pindahkan ke ruang pendingin tanpa menunda.';

  @override
  String get fcSopCarcassStep3 => 'Gantung dengan jarak antar karkas.';

  @override
  String get fcSopCarcassStep4 =>
      'Catat waktu dan suhu dibandingkan batas kebun.';

  @override
  String get fcSopCarcassWatchOut =>
      'Jangan meletakkan karkas hangat menempel pada yang dingin.';

  @override
  String get fcSopCompostTitle => 'Pembalikan kompos';

  @override
  String get fcSopCompostStep1 =>
      'Ukur suhu jauh di dalam tumpukan pada beberapa titik.';

  @override
  String get fcSopCompostStep2 =>
      'Lakukan uji peras untuk memeriksa kelembapan.';

  @override
  String get fcSopCompostStep3 => 'Balik agar bagian luar pindah ke tengah.';

  @override
  String get fcSopCompostStep4 => 'Catat tanggal, suhu, dan bau.';

  @override
  String get fcSopCompostWatchOut =>
      'Jangan mengukur permukaan saja, atau menganggap siap hanya karena tampak gelap.';

  @override
  String get fcGuideCocoaTitle => 'Uji belah kakao';

  @override
  String get fcGuideCocoaSubtitle =>
      'Pemeriksaan visual setelah fermentasi. Tidak menggantikan pengujian mutu.';

  @override
  String get fcGuideCocoaR1See => 'Abu-abu gelap dan padat';

  @override
  String get fcGuideCocoaR1Do => 'Kurang terfermentasi, beri tahu pengawas.';

  @override
  String get fcGuideCocoaR2See => 'Sebagian besar ungu';

  @override
  String get fcGuideCocoaR2Do => 'Terfermentasi sebagian, terus periksa.';

  @override
  String get fcGuideCocoaR3See => 'Cokelat dengan retakan terbuka';

  @override
  String get fcGuideCocoaR3Do => 'Terfermentasi baik, lanjut penjemuran.';

  @override
  String get fcGuideCocoaR4See => 'Sangat gelap dengan bau tidak sedap';

  @override
  String get fcGuideCocoaR4Do => 'Terfermentasi berlebih, pisahkan.';

  @override
  String get fcGuidePaddyTitle => 'Pemeriksaan kering padi';

  @override
  String get fcGuidePaddySubtitle =>
      'Pemeriksaan visual sebelum simpan. Pastikan dengan alat ukur kadar air.';

  @override
  String get fcGuidePaddyR1See => 'Hijau dan berkapur';

  @override
  String get fcGuidePaddyR1Do => 'Belum tua, pisahkan.';

  @override
  String get fcGuidePaddyR2See => 'Melengkung atau penyok saat digigit';

  @override
  String get fcGuidePaddyR2Do => 'Masih basah, lanjut jemur.';

  @override
  String get fcGuidePaddyR3See => 'Patah bersih';

  @override
  String get fcGuidePaddyR3Do => 'Mungkin siap, pastikan dengan alat ukur.';

  @override
  String get fcGuidePaddyR4See => 'Apek atau berubah warna';

  @override
  String get fcGuidePaddyR4Do => 'Pisahkan, beri tahu pengawas.';

  @override
  String get fcGuideCarcassTitle => 'Pemeriksaan permukaan karkas';

  @override
  String get fcGuideCarcassSubtitle =>
      'Pemeriksaan visual saja. Tidak menggantikan pemeriksaan daging.';

  @override
  String get fcGuideCarcassR1See => 'Permukaan kering, bau normal';

  @override
  String get fcGuideCarcassR1Do => 'Lanjutkan dan catat.';

  @override
  String get fcGuideCarcassR2See => 'Permukaan basah atau menetes';

  @override
  String get fcGuideCarcassR2Do => 'Periksa jarak dan aliran udara.';

  @override
  String get fcGuideCarcassR3See => 'Terlihat kotoran atau bulu';

  @override
  String get fcGuideCarcassR3Do => 'Tahan, beri tahu pengawas.';

  @override
  String get fcGuideCarcassR4See =>
      'Permukaan lengket, warna kehijauan, atau bau busuk';

  @override
  String get fcGuideCarcassR4Do =>
      'Tahan, jangan dijual, panggil petugas pemeriksa berwenang.';

  @override
  String get fcGuideCompostTitle => 'Uji peras kompos';

  @override
  String get fcGuideCompostSubtitle =>
      'Pemeriksaan cepat kelembapan saat membalik tumpukan.';

  @override
  String get fcGuideCompostR1See => 'Hancur, tidak ada air';

  @override
  String get fcGuideCompostR1Do => 'Terlalu kering.';

  @override
  String get fcGuideCompostR2See => 'Menjaga bentuk dengan beberapa tetes';

  @override
  String get fcGuideCompostR2Do => 'Sesuai.';

  @override
  String get fcGuideCompostR3See => 'Air mengalir keluar';

  @override
  String get fcGuideCompostR3Do =>
      'Terlalu basah, tambah bahan kering dan balik.';

  @override
  String get fcGuideCompostR4See => 'Bau busuk atau amonia';

  @override
  String get fcGuideCompostR4Do => 'Balik dan beri tahu pengawas.';

  @override
  String get fdPostHarvestSection => 'Pascapanen';

  @override
  String get fdD7Title => 'Fermentasi Kakao & Kopi';

  @override
  String get fdD7Badge => 'Ahli Fermentasi';

  @override
  String get fdD7Q1 => 'Mengapa kotak kakao perlu dibalik?';

  @override
  String get fdD7Q1A => 'Agar biji cepat kering di dalam';

  @override
  String get fdD7Q1B => 'Agar semua biji terfermentasi merata.';

  @override
  String get fdD7Q1C => 'Agar langsung menjadi dingin';

  @override
  String get fdD7Q1Why =>
      'Pembalikan memindahkan biji luar ke tengah supaya seluruh tumpukan terfermentasi merata.';

  @override
  String get fdD7Q2 => 'Ada biji baru datang besok?';

  @override
  String get fdD7Q2A => 'Gunakan kotak terpisah.';

  @override
  String get fdD7Q2B => 'Tuang di atas tumpukan sekarang';

  @override
  String get fdD7Q2C => 'Campurkan saat membalik';

  @override
  String get fdD7Q2Why =>
      'Mencampur biji dari hari berbeda membuat fermentasi tidak merata.';

  @override
  String get fdD7Q3 => 'Kapan kopi siap dicuci?';

  @override
  String get fdD7Q3A => 'Segera setelah kulit buah dikupas';

  @override
  String get fdD7Q3B => 'Saat bak mulai berbau asam';

  @override
  String get fdD7Q3C => 'Saat lapisan licin hilang saat digosok.';

  @override
  String get fdD7Q3Why =>
      'Cuci bersih begitu lapisan licin mudah lepas; menunggu terlalu lama menimbulkan rasa asam.';

  @override
  String get fdD8Title => 'Penjemuran Padi';

  @override
  String get fdD8Badge => 'Ahli Jemur Padi';

  @override
  String get fdD8Q1 => 'Hujan mulai mendekat?';

  @override
  String get fdD8Q1A => 'Tutup gabah sekarang.';

  @override
  String get fdD8Q1B => 'Tunggu sampai hujan turun';

  @override
  String get fdD8Q1C => 'Hampar gabah lebih tipis';

  @override
  String get fdD8Q1Why =>
      'Tutup lebih awal agar gabah tidak basah, rusak, atau butuh jemur ulang.';

  @override
  String get fdD8Q2 => 'Bagaimana memastikan gabah sudah kering?';

  @override
  String get fdD8Q2A => 'Menilai dengan perasaan tangan saja';

  @override
  String get fdD8Q2B => 'Memeriksa pinggir yang paling panas saja';

  @override
  String get fdD8Q2C => 'Pembacaan alat ukur dari beberapa contoh.';

  @override
  String get fdD8Q2Why =>
      'Beberapa pembacaan alat ukur memberi gambaran lebih tepat sebelum simpan.';

  @override
  String get fdD8Q3 => 'Alat ukur tidak tersedia?';

  @override
  String get fdD8Q3A => 'Isi nol supaya catatan bisa disimpan';

  @override
  String get fdD8Q3B => 'Catat belum diukur; jangan menebak.';

  @override
  String get fdD8Q3C => 'Perkirakan angkanya dari sentuhan';

  @override
  String get fdD8Q3Why =>
      'Biarkan data yang belum diukur tetap kosong agar tebakan tidak dianggap angka asli.';

  @override
  String get fdD9Title => 'Pendinginan Karkas';

  @override
  String get fdD9Badge => 'Peduli Rantai Dingin';

  @override
  String get fdD9Q1 => 'Di mana karkas hangat diletakkan?';

  @override
  String get fdD9Q1A => 'Dirapatkan menempel karkas dingin';

  @override
  String get fdD9Q1B => 'Di lantai dulu supaya mendingin';

  @override
  String get fdD9Q1C => 'Di ruang pendingin dengan jarak di sekitarnya.';

  @override
  String get fdD9Q1Why =>
      'Menggantung dengan jarak menjaga aliran udara dan tidak memanaskan karkas dingin.';

  @override
  String get fdD9Q2 => 'Suhu melebihi batas kebun?';

  @override
  String get fdD9Q2A => 'Catat dan segera beri tahu pengawas.';

  @override
  String get fdD9Q2B => 'Tunggu pergantian shift berikutnya';

  @override
  String get fdD9Q2C => 'Abaikan selama pintu terasa sejuk';

  @override
  String get fdD9Q2Why =>
      'Laporkan suhu tinggi segera supaya pengawas dapat memeriksa ruang pendingin sesuai aturan kebun.';

  @override
  String get fdD9Q3 => 'Ada karkas berbau busuk?';

  @override
  String get fdD9Q3A => 'Bilas lalu lanjutkan untuk dijual';

  @override
  String get fdD9Q3B => 'Tahan dan panggil petugas pemeriksa berwenang.';

  @override
  String get fdD9Q3C => 'Pindahkan ke bagian belakang pendingin';

  @override
  String get fdD9Q3Why =>
      'Hanya petugas pemeriksa berwenang yang boleh menilai karkas dengan bau tidak normal.';

  @override
  String get fdD10Title => 'Pembalikan Kompos';

  @override
  String get fdD10Badge => 'Peduli Kompos';

  @override
  String get fdD10Q1 => 'Di mana suhu kompos diukur?';

  @override
  String get fdD10Q1A => 'Di permukaan atas saja';

  @override
  String get fdD10Q1B => 'Jauh di dalam, pada beberapa titik.';

  @override
  String get fdD10Q1C => 'Di samping dasar tumpukan';

  @override
  String get fdD10Q1Why =>
      'Permukaan paling cepat dingin; titik dalam menunjukkan proses tumpukan sebenarnya.';

  @override
  String get fdD10Q2 => 'Air mengalir keluar saat diperas?';

  @override
  String get fdD10Q2A => 'Tambah bahan kering dan balik.';

  @override
  String get fdD10Q2B => 'Siram air tambahan di atasnya';

  @override
  String get fdD10Q2C => 'Tutup rapat dan biarkan saja';

  @override
  String get fdD10Q2Why =>
      'Air berlebih menutup jalan udara dan memicu bau busuk; bahan kering menyeimbangkan kembali.';

  @override
  String get fdD10Q3 => 'Tumpukan sudah tampak gelap?';

  @override
  String get fdD10Q3A => 'Langsung kemas sebagai kompos jadi';

  @override
  String get fdD10Q3B => 'Lewati pencatatan suhu dan bau';

  @override
  String get fdD10Q3C => 'Tetap tunggu pemeriksaan mutu.';

  @override
  String get fdD10Q3Why =>
      'Warna gelap saja belum tentu menandakan siap; tunggu pemeriksaan mutu kebun.';

  @override
  String get fdShareTitle => 'Bagikan lencana saya ke supervisor';

  @override
  String get fdShareBody =>
      'Awalnya nonaktif. Hanya lencana yang diraih dan tanggal latihan terakhir yang dibagikan untuk kebun ini, bukan nilai. Matikan untuk menghapusnya.';

  @override
  String get syncItemDrillSharing => 'Pengaturan berbagi lencana';

  @override
  String get syncItemDrillBadges => 'Lencana Latihan Lapangan';

  @override
  String get photoConnectOnce => 'Sambungkan sekali untuk melihat foto ini.';

  @override
  String photoOpen(int number) {
    return 'Buka foto $number';
  }

  @override
  String get photoSent => 'Foto';

  @override
  String get photoUnavailable => 'Foto ini tidak dapat dimuat.';

  @override
  String get reportsTitle => 'Laporan sebelumnya';

  @override
  String get reportsEmpty => 'Belum ada laporan.';

  @override
  String get reportsNothingSaved => 'Sambungkan sekali untuk memuat laporan.';

  @override
  String get reportsLoadFailed => 'Tidak dapat memuat laporan.';

  @override
  String get reportWaiting => 'Menunggu dikirim';

  @override
  String get reportByYou => 'Anda';

  @override
  String get reportByOther => 'Anggota lain';

  @override
  String get reportUnknownForm => 'Formulir tidak dikenal';

  @override
  String get mapPinsLayer => 'Tugas & peringatan';

  @override
  String mapPinsWithoutPlace(int count) {
    return '$count item tidak punya lokasi di peta';
  }

  @override
  String get mapPinEmpty => 'Tidak ada yang terbuka di lahan ini sekarang.';

  @override
  String get deviceHealthTitle => 'Kondisi perangkat';

  @override
  String get deviceHealthEmpty => 'Belum ada perangkat di kebun ini.';

  @override
  String get deviceServiceDue => 'Baterai perlu diservis';

  @override
  String get deviceSilent => 'Tidak mengirim data';

  @override
  String get deviceReporting => 'Mengirim data';

  @override
  String get deviceNeverSeen => 'Belum pernah terhubung';

  @override
  String get deviceSimulated => 'Simulasi';

  @override
  String deviceBatteryDays(int days) {
    return 'Sisa sekitar $days hari';
  }

  @override
  String get compareFarmsTitle => 'Bandingkan kebun';

  @override
  String get compareAlertsPer100Ha => 'Peringatan per 100 ha';

  @override
  String get compareWaterStress => 'Zona kekurangan air';

  @override
  String get compareSilentSensors => 'Sensor tidak mengirim data';

  @override
  String get compareCompleteness => 'Kelengkapan data air';

  @override
  String get compareLoadFailed => 'Perbandingan tidak bisa dimuat.';

  @override
  String get mapPackTitle => 'Peta offline';

  @override
  String mapPackDownload(String size) {
    return 'Unduh ($size MB)';
  }

  @override
  String mapPackUpdate(String size) {
    return 'Perbarui ($size MB)';
  }

  @override
  String get mapPackDelete => 'Hapus peta offline';

  @override
  String mapPackSaved(String date) {
    return 'Disimpan $date';
  }

  @override
  String mapPackMobileData(String size) {
    return 'Anda memakai data seluler. Unduh $size MB?';
  }

  @override
  String get mapPackFailed => 'Unduhan gagal. Peta sebelumnya tidak berubah.';

  @override
  String get mapPackNotSetUp => 'Peta offline belum disiapkan di server ini.';

  @override
  String get mapPackNoShapes => 'Gambar kebun di peta web terlebih dahulu.';

  @override
  String get mapPackTooLarge => 'Peta kebun ini terlalu besar untuk diunduh.';

  @override
  String get mapPackUse => 'Pakai peta offline';

  @override
  String get needsCareTodayTitle => 'Perlu Perawatan Hari Ini';

  @override
  String get needsCareTodayPlanLabel =>
      'Rencana Perawatan Dokter Hewan / Supervisor';

  @override
  String get needsCareIsolation => 'Perlu isolasi';

  @override
  String needsCareWithdrawalUntil(String date) {
    return 'Masa henti s/d $date';
  }

  @override
  String get needsCareSeverityMild => 'Ringan';

  @override
  String get needsCareSeverityModerate => 'Sedang';

  @override
  String get needsCareSeverityCritical => 'Kritis';

  @override
  String get needsCareStatusActive => 'Aktif';

  @override
  String get needsCareStatusRecovering => 'Pemulihan';

  @override
  String get passportCareBanner => 'Dalam Perawatan / Sakit';

  @override
  String get passportCareLabel => 'Rencana Perawatan Dokter Hewan / Supervisor';

  @override
  String get passportCareOpenWorkOrder => 'Buka Perintah Kerja Perawatan';

  @override
  String get passportCareGuideCta => 'Panduan Perawatan Umum';

  @override
  String passportCareOpenedOn(String date) {
    return 'Dibuka $date';
  }

  @override
  String get numericInvalidError =>
      'Masukkan angka yang valid (contoh: 12,5 atau 12.5).';

  @override
  String get localSaveFailed =>
      'Gagal menyimpan di perangkat. Isian tetap di layar — silakan coba lagi.';

  @override
  String get syncErrOffline =>
      'Tidak ada koneksi ke server. Disimpan di perangkat untuk dicoba ulang nanti.';

  @override
  String get syncErrTimeout =>
      'Server terlalu lama merespons. Disimpan di perangkat untuk dicoba ulang nanti.';

  @override
  String get syncErrSessionExpired =>
      'Sesi berakhir. Masuk kembali untuk melanjutkan sinkronisasi.';

  @override
  String get apiErrValidation => 'Beberapa isian ditolak validasi.';

  @override
  String get apiErrConflict =>
      'Tindakan ini bertentangan dengan status data saat ini.';

  @override
  String get apiErrDuplicateCode => 'Data dengan kode ini sudah ada.';

  @override
  String get apiErrInsufficientStock => 'Stok tidak mencukupi.';

  @override
  String get apiErrLotHeld => 'Lot ini sedang ditahan atau dikarantina.';

  @override
  String get apiErrPhiHold => 'Masa tunggu pra-panen (PHI) sedang aktif.';

  @override
  String get apiErrWithdrawalHold => 'Masa henti obat sedang aktif.';

  @override
  String get apiErrInvalidTransition =>
      'Perubahan status ini tidak diizinkan sekarang.';

  @override
  String get apiErrEquipmentRetired => 'Peralatan ini sudah dipensiunkan.';

  @override
  String get apiErrInternal =>
      'Terjadi gangguan server. Disimpan di perangkat untuk dicoba ulang nanti.';

  @override
  String get unsavedTitle => 'Buang perubahan yang belum disimpan?';

  @override
  String get unsavedBody => 'Isian Anda belum disimpan.';

  @override
  String get unsavedStay => 'Lanjut mengisi';

  @override
  String get unsavedDiscard => 'Buang';

  @override
  String get opsPickZoneFirst => 'Pilih zona terlebih dahulu.';

  @override
  String get dbRecoveryTitle => 'Basis data lokal dipulihkan';

  @override
  String get dbRecoveryBody =>
      'Salinan cadangan file lokal yang tidak terbaca telah disimpan di perangkat. Silakan masuk atau sinkronkan dan periksa data yang belum terkirim.';

  @override
  String get dbRecoveryDismiss => 'Tutup';

  @override
  String get syncEditResend => 'Ubah & kirim ulang';

  @override
  String get syncEditUnsupported =>
      'Jenis entri ini tidak dapat diubah lewat formulir. Bandingkan atau buang.';

  @override
  String syncCacheFreshness(String when) {
    return 'Cache tugas, stok, peralatan & peringatan: $when';
  }

  @override
  String get actionHeadEvent => 'Perubahan jumlah ternak';

  @override
  String get actionRecordBirth => 'Catat kelahiran';

  @override
  String get syncItemHeadEvent => 'Perubahan jumlah ternak';

  @override
  String get syncItemBirth => 'Catatan kelahiran';

  @override
  String get opsFieldEventType => 'Jenis kejadian';

  @override
  String get opsFieldHeads => 'Jumlah ekor';

  @override
  String get opsFieldDamId => 'Induk betina';

  @override
  String get opsFieldSireId => 'Pejantan (opsional)';

  @override
  String get opsFieldBornOn => 'Tanggal lahir';

  @override
  String get opsFieldLiveBorn => 'Anak lahir hidup';

  @override
  String get opsFieldOffspringTag => 'Eartag anak (opsional)';

  @override
  String get opsFieldOffspringSex => 'Jenis kelamin anak';

  @override
  String get opsFieldReason => 'Alasan / catatan';

  @override
  String get opsFieldSprayItem => 'Stok bahan semprot';

  @override
  String get opsFieldReiHours => 'Jam REI (opsional)';

  @override
  String get opsFieldQuantityUsed => 'Jumlah terpakai (opsional)';

  @override
  String get opsSprayNotInList => 'Tidak ada di daftar / isi manual';

  @override
  String get opsOptPurchase => 'Pembelian';

  @override
  String get opsOptSale => 'Penjualan';

  @override
  String get opsOptCull => 'Afkir';

  @override
  String get opsOptSexUnknown => 'Belum diketahui';

  @override
  String get opsOptSexFemale => 'Betina';

  @override
  String get opsOptSexMale => 'Jantan';

  @override
  String get opsReiWarningTitle => 'Peringatan masuk kembali (REI)';

  @override
  String opsReiWarningBody(String when) {
    return 'Tunda masuk area hingga $when';
  }

  @override
  String get careCueTodayTitle => 'Pengingat perawatan';

  @override
  String get careCueShowAll => 'Tampilkan semua';

  @override
  String careCueAsOf(String time) {
    return 'Per $time';
  }

  @override
  String get careCuePlaceholder => 'Belum dikonfirmasi oleh ahli';

  @override
  String harvestAgeOldest(String age) {
    return 'Panen tertua yang belum dimuat: $age';
  }

  @override
  String harvestAgeHours(int count) {
    return '$count jam';
  }

  @override
  String harvestAgeDays(int count) {
    return '$count hari';
  }

  @override
  String harvestAgeTarget(int hours) {
    return 'Target: dalam $hours jam';
  }

  @override
  String harvestAgeOverTarget(int hours) {
    return 'Melewati target $hours jam';
  }

  @override
  String careCueReentry(String time, String product) {
    return 'Jangan masuk sampai $time. $product telah disemprotkan.';
  }

  @override
  String get careCueRecentSpray =>
      'Baru disemprot, waktu boleh masuk kembali tidak dicatat. Tanyakan pengawas Anda.';

  @override
  String careCueStaleNotice(String time) {
    return 'Informasi penyemprotan terakhir diperbarui $time. Tanyakan pengawas Anda sebelum masuk.';
  }

  @override
  String get careCueSprayUnavailable =>
      'Informasi penyemprotan tidak tersedia. Tanyakan pengawas Anda.';

  @override
  String get careCueSprayHidden =>
      'Informasi penyemprotan tidak ditampilkan untuk Anda. Tanyakan pengawas Anda.';

  @override
  String careCueHeads(String heads) {
    return 'Jumlah ekor diangkut: $heads.';
  }

  @override
  String careCuePondWater(String reasons, String time) {
    return 'Periksa air kolam sebelum memberi pakan: $reasons. Pembacaan diambil $time.';
  }

  @override
  String careCueHoldFeedTransport(String date) {
    return 'Tahan pakan, air minum tetap tersedia. Pengangkutan direncanakan $date.';
  }

  @override
  String careCueHoldFeedSlaughter(String date) {
    return 'Tahan pakan, air minum tetap tersedia. Pemotongan direncanakan $date.';
  }

  @override
  String careCueHoldFeedHarvest(String date) {
    return 'Tahan pakan sebelum panen. Panen direncanakan $date.';
  }

  @override
  String careCueOnlyAnimals(String tags) {
    return 'Hanya hewan ini: $tags.';
  }

  @override
  String careCueGradeSizes(String days) {
    return 'Hari ke-$days sejak tebar: periksa ukuran ikan dan lakukan sortir.';
  }

  @override
  String get careCueFeedTray =>
      'Periksa anco. Saat ganti kulit atau nafsu makan turun, pakan bisa tersisa.';

  @override
  String get careCueBrooding =>
      'Masa brooding: periksa kehangatan, air minum, dan perilaku anak ayam.';

  @override
  String careCueFeedStage(String days) {
    return 'Hari ke-$days: periksa apakah kawanan ini sudah waktunya ganti ke pakan grower.';
  }

  @override
  String careCueLateHeat(String days) {
    return 'Pertumbuhan akhir, mulai hari ke-$days: waspadai stres panas dan pastikan air minum tersedia.';
  }

  @override
  String get careCueReasonDoLow => 'oksigen terlarut rendah';

  @override
  String get careCueReasonTemp => 'suhu air di luar batas';

  @override
  String get careCueReasonPh => 'pH di luar batas';

  @override
  String get careCueReasonSalinity => 'salinitas di luar batas';

  @override
  String get careCueNewerReading =>
      'Pembacaan yang lebih baru menunggu dikirim';

  @override
  String get careCueRecordWater => 'Catat pembacaan air';

  @override
  String careCueNewArrival(String heads, String date) {
    return '$heads ekor tiba pada $date. Periksa makan, minum, dan perilaku setiap hari, dan laporkan hal yang tidak biasa kepada pengawas.';
  }

  @override
  String careCuePostWeaning(String tag, String date) {
    return '$tag mencapai umur sapih pada $date. Naikkan pakan konsentrat secara bertahap dan pantau minumnya.';
  }

  @override
  String careCuePostWeaningHerd(String count) {
    return '$count anak ternak baru melewati umur sapih. Naikkan pakan konsentrat secara bertahap dan pantau minumnya.';
  }

  @override
  String careCuePalmImmature(String age) {
    return 'Sawit TBM, umur $age tahun: kastrasi, bersihkan piringan, dan rawat tanaman penutup tanah.';
  }

  @override
  String careCuePalmMature(String age) {
    return 'Sawit TM, umur $age tahun: pruning, bersihkan piringan dan pasar pikul, kutip brondolan.';
  }

  @override
  String careCueTreeImmature(String age) {
    return 'Tanaman belum menghasilkan, umur $age tahun: bersihkan piringan dan rawat tanaman penutup tanah.';
  }

  @override
  String careCueTreeMature(String age) {
    return 'Tanaman menghasilkan, umur $age tahun: pangkas dan jaga jalan kerja tetap bersih.';
  }

  @override
  String careCueStageNow(String crop, String kind) {
    String _temp0 = intl.Intl.selectLogic(kind, {
      'transplanting': '$crop sedang pindah tanam.',
      'silking': '$crop sedang keluar rambut tongkol.',
      'flowering': '$crop sedang berbunga.',
      'fruit_set': '$crop sedang pembentukan buah.',
      'other': '$crop sedang dalam fase kritis.',
    });
    return '$_temp0 Tanyakan pengawas sebelum menyemprot.';
  }

  @override
  String careCueStageExpected(String crop, String kind, String date) {
    String _temp0 = intl.Intl.selectLogic(kind, {
      'transplanting': '$crop: pindah tanam diperkirakan $date.',
      'silking': '$crop: keluar rambut tongkol diperkirakan $date.',
      'flowering': '$crop: pembungaan diperkirakan $date.',
      'fruit_set': '$crop: pembentukan buah diperkirakan $date.',
      'other': '$crop: fase kritis diperkirakan $date.',
    });
    return '$_temp0 Tanyakan pengawas sebelum menyemprot.';
  }

  @override
  String get passportMilestonesTitle => 'Perkiraan Panen & Tonggak';

  @override
  String get milestonePlaceholder => 'Parameter sementara';

  @override
  String get milestoneCodeCropHarvest => 'Panen tanaman';

  @override
  String get milestoneCodeOilPalmNextRound => 'Rotasi panen sawit berikutnya';

  @override
  String get milestoneCodePoultryPointOfLay => 'Awal bertelur';

  @override
  String get milestoneCodePoultryPeakLay => 'Puncak bertelur';

  @override
  String get milestoneCodePoultryCulling => 'Tanggal afkir';

  @override
  String get milestoneCodePoultryHatch => 'Perkiraan tetas';

  @override
  String get milestoneCodePondTargetSize => 'Ukuran panen target';

  @override
  String get milestoneStatusOverdue => 'Terlambat';

  @override
  String get milestoneStatusDueSoon => 'Segera';

  @override
  String get milestoneStatusUpcoming => 'Mendatang';

  @override
  String get milestoneStatusReady => 'Siap';

  @override
  String get milestoneStatusMissingData => 'Data kurang';

  @override
  String milestoneDaysOverdue(int days) {
    return 'Terlambat ${days}h';
  }

  @override
  String get milestoneDaysReady => 'Jatuh tempo hari ini / siap';

  @override
  String milestoneDaysIn(int days) {
    return 'Dalam ${days}h';
  }

  @override
  String get milestoneMissingNoHarvestGddTrait =>
      'Target GDD panen belum diatur';

  @override
  String get milestoneMissingNoRecentGdd => 'Perlu pembacaan GDD terbaru';

  @override
  String get milestoneMissingZeroGddRate => 'Laju GDD terbaru nol';

  @override
  String get milestoneMissingNoHarvestHistory => 'Belum ada riwayat panen';

  @override
  String get milestoneMissingNoRotationTrait => 'Interval rotasi belum diatur';

  @override
  String get milestoneMissingPlacedOn => 'Tanggal chick-in belum dicatat';

  @override
  String get milestoneMissingHatchSetOn => 'Tanggal masuk tetas belum dicatat';

  @override
  String get milestoneMissingNoPoultryTrait =>
      'Tetapkan profil unggas dengan hari tonggak';

  @override
  String get milestoneMissingNoRecentSample => 'Perlu sampel berat terbaru';

  @override
  String get milestoneMissingNoTargetSizeTrait =>
      'Berat panen target belum diatur';

  @override
  String get milestoneMissingNoGrowthConfig =>
      'Pita pertumbuhan belum dikonfigurasi';

  @override
  String get milestoneMissingHorizonExceeded =>
      'Melebihi jendela proyeksi 2 tahun';

  @override
  String get backupPowerTitle => 'Daya cadangan';

  @override
  String get backupPowerAdvisory =>
      'Tampilan kesiapan saja. Aplikasi ini tidak pernah memindahkan sakelar, menyalakan genset, atau mengontrol pompa.';

  @override
  String get backupPowerEmpty =>
      'Belum ada genset tersimpan. Tambahkan genset di Peralatan lalu sinkronkan.';

  @override
  String get backupPowerUnlinkedTitle => 'Aset kritis belum tertaut';

  @override
  String backupPowerUnlinkedCount(int count) {
    return '$count aset kritis belum tertaut';
  }

  @override
  String get backupPowerStatusReady => 'Siap';

  @override
  String get backupPowerStatusWarning => 'Peringatan';

  @override
  String get backupPowerStatusCritical => 'Kritis';

  @override
  String get backupPowerStatusRetired => 'Pensiun';

  @override
  String get backupPowerEqOperational => 'Beroperasi';

  @override
  String get backupPowerEqUnderRepair => 'Dalam perbaikan';

  @override
  String get backupPowerEqRetired => 'Pensiun';

  @override
  String get backupPowerFuelLabel => 'BBM';

  @override
  String get backupPowerRuntimeLabel => 'Est. durasi';

  @override
  String get backupPowerSharedRuntimeLabel => 'Durasi bersama';

  @override
  String get backupPowerSharedIncomplete =>
      'Durasi bersama belum lengkap (konsumsi genset lain kosong)';

  @override
  String backupPowerLinkedAssets(int count) {
    return 'Aset tertaut ($count)';
  }

  @override
  String get backupPowerNoLinkedAssets => 'Belum ada aset tertaut.';

  @override
  String get backupPowerLastDrill => 'Latihan terakhir';

  @override
  String get backupPowerNeverDrilled => 'Belum pernah latihan';

  @override
  String get backupPowerDrillOk => 'Sesuai jadwal';

  @override
  String get backupPowerDrillDueSoon => 'Segera jatuh tempo';

  @override
  String get backupPowerDrillOverdue => 'Terlambat';

  @override
  String get backupPowerDrillIssues => 'Ada kendala';

  @override
  String get backupPowerDrillFailed => 'Gagal';

  @override
  String get backupPowerOutcomePass => 'Lulus';

  @override
  String get backupPowerOutcomeIssues => 'Lulus dengan kendala';

  @override
  String get backupPowerOutcomeFail => 'Gagal';

  @override
  String get backupPowerLogDrill => 'Catat latihan transfer beban';

  @override
  String get backupPowerDrillQueued =>
      'Latihan transfer beban masuk antrean sinkronisasi.';

  @override
  String get backupPowerPendingDrill => 'Menunggu sinkron';

  @override
  String get backupPowerTransferSec => 'Waktu transfer (detik)';

  @override
  String get backupPowerDurationMin => 'Durasi (menit)';

  @override
  String get backupPowerLoadKw => 'Beban diuji (kW)';

  @override
  String get backupPowerFuelBefore => 'BBM sebelum (L)';

  @override
  String get backupPowerFuelAfter => 'BBM sesudah (L)';

  @override
  String get backupPowerTestedAssets => 'Aset diverifikasi';

  @override
  String get backupPowerIssuesFound => 'Kendala yang ditemukan';

  @override
  String get backupPowerIssuesRequired =>
      'Jelaskan kendala jika hasil bukan Lulus.';

  @override
  String get backupPowerFuelOrderError =>
      'BBM sesudah tidak boleh melebihi BBM sebelum.';

  @override
  String get backupPowerNotes => 'Catatan';

  @override
  String get backupPowerSaveDrill => 'Simpan latihan';

  @override
  String get backupPowerAssetColdRoom => 'Ruang dingin';

  @override
  String get backupPowerAssetWaterUnit => 'Kolam / tangki';

  @override
  String get backupPowerAssetPump => 'Pompa';

  @override
  String backupPowerHoursValue(String hours) {
    return '$hours j';
  }

  @override
  String backupPowerLitresValue(String litres) {
    return '$litres L';
  }

  @override
  String get backupPowerOverload =>
      'Beban terhubung melebihi kapasitas kW terukur.';

  @override
  String get contractorJobsTitle => 'Pekerjaan borongan';

  @override
  String get contractorJobsDisclaimer =>
      'Catatan progres dan persetujuan saja tanpa pembayaran atau perbankan.';

  @override
  String get contractorJobsEmpty => 'Belum ada pekerjaan borongan tersimpan.';

  @override
  String get contractorWorkClearing => 'Buka lahan';

  @override
  String get contractorWorkPruning => 'Pemangkasan';

  @override
  String get contractorWorkWeeding => 'Penyiangan';

  @override
  String get contractorWorkDredging => 'Pengerukan';

  @override
  String get contractorWorkOther => 'Lainnya';

  @override
  String get contractorStatusOpen => 'Terbuka';

  @override
  String get contractorStatusInProgress => 'Berjalan';

  @override
  String get contractorStatusSignedOff => 'Disetujui';

  @override
  String get contractorStatusCancelled => 'Dibatalkan';

  @override
  String contractorPhotoCount(int count) {
    return '$count foto';
  }

  @override
  String get contractorProgressPctLabel => 'Progres (%)';

  @override
  String get contractorCompletedQtyLabel => 'Kuantitas selesai (opsional)';

  @override
  String get contractorProgressNoteLabel => 'Catatan progres';

  @override
  String get contractorAddPhoto => 'Tambah foto';

  @override
  String get contractorSaveProgress => 'Simpan progres offline';

  @override
  String get contractorProgressInvalid =>
      'Isi progres 0 sampai 100 dan catatan.';

  @override
  String get contractorSignOffTitle => 'Persetujuan pengawas (online)';

  @override
  String get contractorApprove => 'Setujui';

  @override
  String get contractorReject => 'Perbaikan';

  @override
  String get contractorNoPhotoReasonLabel => 'Alasan tanpa foto';

  @override
  String get contractorSignOffNoteLabel => 'Catatan persetujuan';

  @override
  String get contractorSubmitSignOff => 'Kirim keputusan';

  @override
  String get contractorSignOffSaved => 'Keputusan disimpan.';

  @override
  String get contractorSignOffNeedsProgress =>
      'Simpan catatan kemajuan sebelum menyetujui.';

  @override
  String get contractorSignOffInvalid =>
      'Isi catatan dan alasan bila menyetujui tanpa foto.';

  @override
  String get contractorProgressRecord => 'Progres borongan';

  @override
  String get receiptTitle => 'Terima barang';

  @override
  String get receiptOrder => 'Pesanan pembelian';

  @override
  String get receiptDate => 'Tanggal terima';

  @override
  String get receiptNoteNo => 'Nomor surat jalan';

  @override
  String receiptOutstanding(String qty) {
    return '$qty belum diterima';
  }

  @override
  String get receiptAccepted => 'Jumlah diterima baik';

  @override
  String get receiptRejected => 'Jumlah ditolak';

  @override
  String get receiptReason => 'Alasan penolakan';

  @override
  String get receiptReasonDamaged => 'Rusak';

  @override
  String get receiptReasonExpired => 'Kedaluwarsa';

  @override
  String get receiptReasonWrongItem => 'Barang salah';

  @override
  String get receiptReasonPoorQuality => 'Mutu buruk';

  @override
  String get receiptReasonOther => 'Lainnya';

  @override
  String get receiptLot => 'Kode lot';

  @override
  String get receiptExpires => 'Tanggal kedaluwarsa';

  @override
  String get receiptBin => 'Rak';

  @override
  String get receiptAddLot => 'Tambah lot lain';

  @override
  String get receiptNotes => 'Catatan';

  @override
  String get receiptAddPhoto => 'Tambah foto';

  @override
  String get receiptNoPhotoHint =>
      'Belum ada foto. Anda tetap bisa menyimpan, tetapi pemeriksa harus memberi alasan.';

  @override
  String get countTitle => 'Hitung stok';

  @override
  String get countCounted => 'Jumlah dihitung';

  @override
  String get countAddFound => 'Tambah lot yang tidak terdaftar';

  @override
  String get countNotCounted => 'Belum dihitung:';

  @override
  String get countSendUseFirst =>
      'Kirim dulu catatan pemakaian stok yang tersimpan, lalu hitung.';

  @override
  String get alertParasiteControlDue => 'Jadwal tinjauan antiparasit';

  @override
  String get parasiteHeading => 'Pengingat Kontrol Parasit';

  @override
  String get parasiteAdvisory =>
      'Pengingat jadwal bersifat saran saja. Tidak ada pengobatan otomatis atau diagnosis.';

  @override
  String get parasiteStateOverdue => 'Terlambat';

  @override
  String get parasiteStateDueSoon => 'Segera jatuh tempo';

  @override
  String get parasiteStateFollowUpDue => 'Tindak lanjut jatuh tempo';

  @override
  String get parasiteStateOnTrack => 'Sesuai jadwal';

  @override
  String get parasiteStateUnscheduled => 'Belum dijadwalkan';

  @override
  String get parasiteStateDeferred => 'Ditunda';

  @override
  String parasiteRotationWarning(String group, int count) {
    return '$group ×$count (pertimbangkan rotasi MoA)';
  }

  @override
  String parasiteRotationOk(String group, int count) {
    return '$group ×$count';
  }

  @override
  String parasiteNextDue(String date) {
    return 'Jadwal berikutnya: $date';
  }

  @override
  String get syncItemParasiteAck => 'Pengingat parasit diketahui';

  @override
  String get parasiteAckReason => 'Alasan';

  @override
  String get parasiteAcknowledge => 'Konfirmasi';

  @override
  String get parasiteQueuedOffline =>
      'Disimpan offline untuk dikirim saat online.';

  @override
  String get parasiteTriggerInterval => 'Interval';

  @override
  String get parasiteTriggerFollowUp => 'Tindak lanjut vet';

  @override
  String get parasiteTriggerPaddockMove => 'Pascapindah padang';

  @override
  String get parasiteTriggerSeasonal => 'Jendela musiman';

  @override
  String parasitePaddockDetail(String label) {
    return 'Padang: $label';
  }

  @override
  String parasiteSeasonDetail(String label) {
    return 'Musim: $label';
  }

  @override
  String get nfcWriteAction => 'Tulis tag NFC';

  @override
  String nfcWritePrompt(String label) {
    return 'Tempelkan tag NFC kosong ke ponsel untuk $label.';
  }

  @override
  String nfcWriteSuccess(String label) {
    return 'Tag NFC berhasil ditulis untuk $label.';
  }

  @override
  String get nfcWriteReadOnly => 'Tag NFC ini hanya dapat dibaca.';

  @override
  String get nfcWriteTooSmall => 'Kapasitas tag NFC ini tidak mencukupi.';

  @override
  String get nfcWriteUnavailable => 'NFC tidak tersedia di ponsel ini.';

  @override
  String get nfcWriteCancelled => 'Penulisan NFC habis waktu atau dibatalkan.';

  @override
  String get nfcWriteFailed => 'Gagal menulis ke tag NFC ini.';

  @override
  String get repeatLastEntry => 'Ulangi isian terakhir';

  @override
  String get gloveModeTitle => 'Mode sarung tangan kontras tinggi';

  @override
  String get gloveModeSubtitle =>
      'Tombol lebih besar dan warna kontras tinggi untuk kerja di luar ruangan.';

  @override
  String get gateTitle => 'Catat tamu gerbang';

  @override
  String get gateAdvisory =>
      'Hanya catatan. Tidak mengendalikan gerbang dan tidak mendiagnosis penyakit apa pun.';

  @override
  String get gateScanPass => 'Pindai pas atau plat';

  @override
  String get gatePlate => 'Nomor polisi';

  @override
  String get gateVisitorName => 'Nama tamu';

  @override
  String get gateCategory => 'Jenis tamu';

  @override
  String get gateCategoryFeedTruck => 'Truk pakan';

  @override
  String get gateCategoryBuyer => 'Pembeli';

  @override
  String get gateCategoryContractor => 'Kontraktor';

  @override
  String get gateCategoryVet => 'Dokter hewan';

  @override
  String get gateCategoryVisitor => 'Tamu';

  @override
  String get gateCategoryOther => 'Lainnya';

  @override
  String get gateOrganization => 'Perusahaan';

  @override
  String get gateWheelDip => 'Celup roda / disinfeksi sudah diperiksa';

  @override
  String get gateDisinfection => 'Cara disinfeksi';

  @override
  String get gatePriorFarm => 'Peternakan/kebun yang dikunjungi sebelumnya';

  @override
  String get gateRisk => 'Fokus risiko';

  @override
  String get gateRiskPmk => 'PMK (penyakit mulut dan kuku)';

  @override
  String get gateRiskAsf => 'ASF (demam babi Afrika)';

  @override
  String get gateRiskWssv => 'WSSV (bintik putih udang)';

  @override
  String get gateRiskGeneral => 'Umum';

  @override
  String get gateCode => 'Kode gerbang';

  @override
  String get gateName => 'Nama gerbang';

  @override
  String get gateNotes => 'Catatan';

  @override
  String get gateCheckIn => 'Catat masuk';

  @override
  String get gateScanUnreadable =>
      'Kode ini bukan pas gerbang. Ketik nomor polisinya.';

  @override
  String get gateWrongFarmTitle => 'Pas untuk kebun lain';

  @override
  String get gateWrongFarmBody =>
      'Tidak ada yang diisi. Pindah ke kebun yang tertera di pas, atau ketik data tamu sendiri setelah memeriksanya.';

  @override
  String get gateAssetTitle => 'Ini label aset kebun';

  @override
  String get gateAssetBody =>
      'Label ini bisa disimpan sebagai referensi untuk kedatangan ini.';

  @override
  String get gateAttachReference => 'Simpan sebagai referensi';

  @override
  String get gateReferenceAttached =>
      'Kode hasil pindai disimpan di catatan ini.';

  @override
  String get gateUnavailable =>
      'Buku tamu gerbang belum diaktifkan untuk kebun ini.';

  @override
  String get syncItemGateCheckIn => 'Kedatangan di gerbang';

  @override
  String get voiceNoteHeading => 'Catatan suara luring';

  @override
  String get voiceNoteRecord => 'Rekam catatan';

  @override
  String get voiceNoteReplace => 'Ganti catatan';

  @override
  String get voiceNoteDelete => 'Hapus catatan suara';

  @override
  String get voiceNoteUnavailable =>
      'Plugin mikrofon bawaan belum diaktifkan pada build ini.';

  @override
  String get earTagLookup => 'Cari tag telinga / RFID';

  @override
  String get earTagHint => 'Masukkan tag telinga atau UID RFID';

  @override
  String get earTagEmpty => 'Ternak atau kelompok yang cocok tidak ditemukan.';

  @override
  String get crewSwitchTitle => 'Ganti anggota kru';

  @override
  String get photoErrAccessDenied =>
      'Tidak lagi memiliki akses untuk mengunggah ke catatan ini.';

  @override
  String get photoErrFileMissing => 'File foto sudah tidak ada di ponsel ini.';

  @override
  String get gloveModeActive => 'Mode sarung tangan aktif';

  @override
  String get gloveModeTurnOff => 'Matikan';

  @override
  String repeatCopied(String fields) {
    return 'Disalin dari entri terakhir: $fields';
  }

  @override
  String get devicePinTitle => 'Pin GPS pemasangan';

  @override
  String get devicePinMissing => 'Belum ada pin pemasangan (—)';

  @override
  String get deviceOpenInMaps => 'Buka di Peta';

  @override
  String deviceBearingAway(Object direction, Object distance) {
    return '$distance $direction';
  }

  @override
  String get pushAlertToxicAmmonia => 'Risiko amonia toksik';

  @override
  String get pushAlertAeratorRequired => 'Periksa aerator';

  @override
  String get pushAlertNegativeMargin => 'Peringatan margin negatif';

  @override
  String get pushAlertPhiHold => 'Masa tunggu panen aktif';

  @override
  String get pushAlertDeviceStale => 'Data sensor terhenti';

  @override
  String get pushAlertCritical => 'Peringatan kritis';

  @override
  String get loginBusy => 'Sedang masuk…';

  @override
  String get loginSendingCode => 'Mengirim kode…';

  @override
  String get scanTorchOn => 'Nyalakan senter';

  @override
  String get scanTorchOff => 'Matikan senter';

  @override
  String get pinNudgeTitle => 'Buka lebih cepat dengan PIN shift';

  @override
  String get pinNudgeBody =>
      'Buat PIN shift 6 digit agar tidak perlu masuk dengan email dan kata sandi setiap membuka aplikasi, juga saat offline. Setelah itu Anda bisa menambah buka kunci sidik jari atau wajah di Profil.';

  @override
  String get pinNudgeDismiss => 'Nanti saja';

  @override
  String get permCameraTitle => 'Kamera';

  @override
  String get permCameraBody =>
      'Pindai label QR dan ambil foto bukti untuk laporan lapangan, perintah kerja, dan perawatan hewan sakit.';

  @override
  String get permPhotosTitle => 'Galeri foto';

  @override
  String get permPhotosBody =>
      'Lampirkan foto yang sudah ada di ponsel ke laporan dan daftar periksa, juga saat offline. Pemilih foto ponsel hanya membagikan yang Anda pilih.';

  @override
  String get permLocationTitle => 'Lokasi (GPS)';

  @override
  String get permLocationBody =>
      'Tandai pencatatan lapangan, titik patroli, dan posisi zona di peta kebun, hanya saat aplikasi dipakai.';

  @override
  String get permNotificationsTitle => 'Notifikasi';

  @override
  String get permNotificationsBody =>
      'Terima peringatan kritis, pengingat perawatan, serta kabar irigasi dan masa henti obat.';

  @override
  String get permAllow => 'Izinkan';

  @override
  String get permAllowed => 'Diizinkan';

  @override
  String get permNext => 'Lanjut';

  @override
  String get permGetStarted => 'Mulai';

  @override
  String get permSkipAll => 'Lewati';

  @override
  String permStep(int current, int total) {
    return 'Langkah $current dari $total';
  }

  @override
  String get permSkip => 'Nanti saja';

  @override
  String get permOpenSettings => 'Buka Pengaturan';

  @override
  String get commTitle => 'Komisioning Perangkat';

  @override
  String get commSimulatedBadge => 'Simulasi';

  @override
  String get commPacketVerified => 'Paket pertama terverifikasi';

  @override
  String get commPacketSimulatedOnly => 'Hanya paket simulasi';

  @override
  String get commPacketWaiting => 'Menunggu paket pertama';

  @override
  String get commSimulatedWarning =>
      'Telemetri simulasi hanya untuk pratinjau dan tidak dihitung sebagai komisioning perangkat keras.';

  @override
  String get commTargetLabel => 'Terpasang pada';

  @override
  String get commFirstPacketLabel => 'Paket terakhir';

  @override
  String get commBatteryLabel => 'Baterai';

  @override
  String get commRunwayLabel => 'Sisa baterai';

  @override
  String get commLandmarkLabel => 'Patokan';

  @override
  String get commAdvisoryNote =>
      'Komisioning hanya mengonfirmasi pemasangan dan catatan lapangan — tidak mengirim perintah aktuasi.';

  @override
  String get commPinCurrentGps => 'Sematkan GPS saat ini';

  @override
  String get commActionLogReading => 'Catat Pembacaan';

  @override
  String get commActionBatterySwap => 'Ganti Baterai';

  @override
  String get commActionCleaning => 'Catat Pembersihan';
}
