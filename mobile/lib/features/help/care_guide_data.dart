/// Bundled offline bilingual care reference (advisory only, non-diagnostic).
class CareGuideItem {
  const CareGuideItem({
    required this.code,
    required this.domain,
    required this.titleEn,
    required this.titleId,
    required this.summaryEn,
    required this.summaryId,
    required this.warningEn,
    required this.warningId,
    this.halalNoteEn,
    this.halalNoteId,
  });

  final String code;
  final String domain;
  final String titleEn;
  final String titleId;
  final String summaryEn;
  final String summaryId;
  final String warningEn;
  final String warningId;
  final String? halalNoteEn;
  final String? halalNoteId;

  String title(bool isId) => isId ? titleId : titleEn;
  String summary(bool isId) => isId ? summaryId : summaryEn;
  String warning(bool isId) => isId ? warningId : warningEn;
  String? halalNote(bool isId) => isId ? halalNoteId : halalNoteEn;
}

const List<CareGuideItem> kCareGuideItems = [
  CareGuideItem(
    code: 'OIL_PALM',
    domain: 'crop',
    titleEn: 'Oil Palm (Kelapa Sawit)',
    titleId: 'Kelapa Sawit',
    summaryEn: 'Perennial tree crop. Keep harvest paths, frond stacking, and drainage clear.',
    summaryId: 'Tanaman tahunan. Jaga jalan panen, susunan pelepah, dan drainase lancar.',
    warningEn: 'Spear leaf yellowing, wilting fronds, or sudden bunch-weight drop.',
    warningId: 'Daun tombak menguning, pelepah layu, atau berat tandan turun mendadak.',
  ),
  CareGuideItem(
    code: 'PADI',
    domain: 'crop',
    titleEn: 'Paddy Rice (Padi)',
    titleId: 'Padi',
    summaryEn: 'Annual grain crop sensitive to water depth during flowering.',
    summaryId: 'Tanaman pangan semusim peka tinggi air saat berbunga.',
    warningEn: 'Leaf rolling, pale nitrogen stress, or sudden hopper presence.',
    warningId: 'Daun menggulung, warna pucat, atau kemunculan wereng.',
  ),
  CareGuideItem(
    code: 'CATTLE_BEEF',
    domain: 'livestock',
    titleEn: 'Beef Cattle (Sapi Potong)',
    titleId: 'Sapi Potong',
    summaryEn: 'Constant clean drinking water, shaded ventilated pens, quarantine new stock.',
    summaryId: 'Air minum bersih selalu tersedia, kandang teduh berventilasi, karantina ternak baru.',
    warningEn: 'Reduced feed intake, rapid panting, nasal discharge, or lameness.',
    warningId: 'Nafsu makan turun, napas terengah, cairan hidung, atau pincang.',
  ),
  CareGuideItem(
    code: 'GOAT',
    domain: 'livestock',
    titleEn: 'Goat (Kambing)',
    titleId: 'Kambing',
    summaryEn: 'Elevated dry slatted pens, clean daily water, diverse forage.',
    summaryId: 'Kandang panggung kering, air minum bersih harian, hijauan beragam.',
    warningEn: 'Dull coat, coughing, soft droppings, or isolating from herd.',
    warningId: 'Bulu kusam, batuk, kotoran lembek, atau menyendiri.',
  ),
  CareGuideItem(
    code: 'SHEEP',
    domain: 'livestock',
    titleEn: 'Sheep (Domba)',
    titleId: 'Domba',
    summaryEn: 'Well-drained dry shelter, regular pasture rotation, hoof trimming.',
    summaryId: 'Kandang berdrainase baik, rotasi gembala rutin, pangkas kuku.',
    warningEn: 'Pale eyelids, slow movement, lameness, or wool loss.',
    warningId: 'Kelopak mata pucat, gerak lambat, pincang, atau bulu rontok.',
  ),
  CareGuideItem(
    code: 'PIG',
    domain: 'livestock',
    titleEn: 'Pig (Babi — non-Halal)',
    titleId: 'Babi (non-Halal)',
    summaryEn: 'Washable dry concrete pens, cooling airflow, strict perimeter hygiene.',
    summaryId: 'Kandang kering mudah dicuci, sirkulasi udara baik, biosekuriti ketat.',
    warningEn: 'Skin blotches, coughing, off-feed, or sudden fever.',
    warningId: 'Bercak kulit, batuk, mogok makan, atau demam mendadak.',
    halalNoteEn: 'Opt-in only — excluded from Halal estates.',
    halalNoteId: 'Hanya opsional — dikecualikan dari usaha Halal.',
  ),
  CareGuideItem(
    code: 'TILAPIA',
    domain: 'aquaculture',
    titleEn: 'Tilapia (Nila)',
    titleId: 'Ikan Nila',
    summaryEn: 'Log DO, pH, and temperature regularly; configure org limits.',
    summaryId: 'Catat DO, pH, dan suhu rutin; atur batas aman di profil org.',
    warningEn: 'Morning piping at surface, lethargy, or cloudy eyes.',
    warningId: 'Mengambil udara di permukaan pagi hari, lesu, atau mata keruh.',
  ),
  CareGuideItem(
    code: 'VANNAMEI',
    domain: 'aquaculture',
    titleEn: 'Whiteleg Shrimp (Vannamei)',
    titleId: 'Udang Vannamei',
    summaryEn: 'Check feed trays regularly and log DO, pH, salinity, and ammonia.',
    summaryId: 'Periksa anco rutin dan catat DO, pH, salinitas, serta amonia.',
    warningEn: 'Pale body, soft shell, empty gut, or leftover tray feed.',
    warningId: 'Tubuh pucat, cangkang lunak, usus kosong, atau sisa pakan di anco.',
  ),
];

List<CareGuideItem> filterCareGuide(String query, String domain) {
  final q = query.trim().toLowerCase();
  return kCareGuideItems.where((item) {
    if (domain != 'all' && item.domain != domain) return false;
    if (q.isEmpty) return true;
    return item.code.toLowerCase().contains(q) ||
        item.titleEn.toLowerCase().contains(q) ||
        item.titleId.toLowerCase().contains(q);
  }).toList();
}
