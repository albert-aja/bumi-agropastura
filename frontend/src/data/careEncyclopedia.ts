import type { Locale } from '../i18n'

export type CareDomain = 'crop' | 'livestock' | 'aquaculture'

export interface CareEntry {
  code: string
  domain: CareDomain
  title: Record<Locale, string>
  traits: Record<Locale, string>
  feedingWater: Record<Locale, string>
  housingField: Record<Locale, string>
  biosecurity: Record<Locale, string>
  warningSigns: Record<Locale, string>
  halalNote?: Record<Locale, string>
}

/**
 * Advisory-only bilingual care encyclopedia keyed by profile code.
 * Not a veterinary or agronomic diagnosis. Zero actuator controls.
 */
export const CARE_ENCYCLOPEDIA: readonly CareEntry[] = [
  {
    code: 'OIL_PALM',
    domain: 'crop',
    title: { en: 'Oil Palm (Kelapa Sawit)', id: 'Kelapa Sawit' },
    traits: { en: 'Perennial tree crop; productive age peaks around prime band.', id: 'Tanaman tahunan; puncak produksi berada pada usia produktif.' },
    feedingWater: { en: 'Steady canopy water demand; balance NPK by block age and leaf/soil checks.', id: 'Kebutuhan air tajuk stabil; seimbangkan NPK sesuai umur blok dan uji tanah.' },
    housingField: { en: 'Maintain harvesting paths, frond stacking, and clear drainage channels.', id: 'Jaga jalan panen, susunan pelepah, dan saluran drainase.' },
    biosecurity: { en: 'Inspect trunk base for decay and clear fallen rotten bunches.', id: 'Periksa pangkal batang dan bersihkan tandan busuk yang jatuh.' },
    warningSigns: { en: 'Spear leaf yellowing, wilting fronds, or sudden bunch-weight drop.', id: 'Daun tombak menguning, pelepah layu, atau berat tandan turun mendadak.' },
  },
  {
    code: 'PADI',
    domain: 'crop',
    title: { en: 'Paddy Rice (Padi)', id: 'Padi' },
    traits: { en: 'Annual grain crop sensitive to water depth during flowering.', id: 'Tanaman pangan semusim yang peka terhadap tinggi air saat berbunga.' },
    feedingWater: { en: 'Maintain moist soil or shallow bund water per stage; drain before harvest.', id: 'Jaga kelembapan sawah sesuai fase; keringkan menjelang panen.' },
    housingField: { en: 'Level bunds evenly and control weeds early in tillering stage.', id: 'Ratakan pematang dan kendalikan gulma sejak fase anakan.' },
    biosecurity: { en: 'Rotate crops and sanitize harvest tools between blocks.', id: 'Lakukan rotasi tanam dan bersihkan alat panen antarblok.' },
    warningSigns: { en: 'Leaf rolling, pale nitrogen stress, or sudden hopper presence.', id: 'Daun menggulung, warna pucat, atau kemunculan hama wereng.' },
  },
  {
    code: 'RUBBER',
    domain: 'crop',
    title: { en: 'Rubber (Karet)', id: 'Karet' },
    traits: { en: 'Perennial latex tree; avoid over-tapping during dry wintering.', id: 'Tanaman getah tahunan; kurangi penyadapan saat musim gugur daun.' },
    feedingWater: { en: 'Keep mulch around roots and avoid standing water in trenches.', id: 'Pertahankan mulsa di sekitar akar dan hindari genangan.' },
    housingField: { en: 'Maintain clean tapping panels and shaded cover crops.', id: 'Jaga kebersihan bidang sadap dan tanaman penutup tanah.' },
    biosecurity: { en: 'Disinfect tapping knives between trees to limit panel rot.', id: 'Sterilkan pisau sadap antar pohon untuk cegah busuk bidang sadap.' },
    warningSigns: { en: 'Dry tapping cut, bark cracking, or sudden latex flow decline.', id: 'Alur sadap kering, kulit retak, atau aliran lateks turun drastis.' },
  },
  {
    code: 'COFFEE',
    domain: 'crop',
    title: { en: 'Coffee (Kopi)', id: 'Kopi' },
    traits: { en: 'Perennial shrub preferring partial shade and well-drained soil.', id: 'Tanaman semak tahunan yang menyukai naungan ringan dan drainase baik.' },
    feedingWater: { en: 'Avoid drought stress during flowering; prune after harvest.', id: 'Hindari cekaman kering saat berbunga; pangkas setelah panen.' },
    housingField: { en: 'Maintain shade canopy and contour terraces on slopes.', id: 'Rawat pohon penaung dan terasering pada lahan miring.' },
    biosecurity: { en: 'Pick fallen cherries promptly to break pest cycles.', id: 'Kumpulkan buah jatuh untuk memutus siklus hama penggerek.' },
    warningSigns: { en: 'Orange leaf rust spots, berry drop, or branch dieback.', id: 'Bercak karat daun, buah rontok, atau ujung cabang mengering.' },
  },
  {
    code: 'COCOA',
    domain: 'crop',
    title: { en: 'Cocoa (Kakao)', id: 'Kakao' },
    traits: { en: 'Understory perennial; sensitive to high humidity without airflow.', id: 'Tanaman tahunan di bawah naungan; peka kelembapan tinggi tanpa sirkulasi udara.' },
    feedingWater: { en: 'Keep consistent soil moisture and mulch leaf litter.', id: 'Jaga kelembapan tanah merata dan biarkan serasah daun sebagai mulsa.' },
    housingField: { en: 'Prune regularly for airflow and harvest ripe pods weekly.', id: 'Pangkas rutin untuk sirkulasi udara dan panen buah matang mingguan.' },
    biosecurity: { en: 'Bury or compost diseased pods away from healthy trees.', id: 'Pendam atau komposkan buah sakit jauh dari pohon sehat.' },
    warningSigns: { en: 'Blackened pods, stem lesions, or heavy premature pod drop.', id: 'Buah menghitam, luka batang, atau buah muda gugur.' },
  },
  {
    code: 'CHILI',
    domain: 'crop',
    title: { en: 'Chili (Cabai)', id: 'Cabai' },
    traits: { en: 'High-value annual crop sensitive to waterlogging and heat swings.', id: 'Tanaman semusim bernilai tinggi yang peka genangan dan fluktuasi panas.' },
    feedingWater: { en: 'Frequent light watering with good drainage; split fertilizer doses.', id: 'Penyiraman ringan teratur dengan drainase baik; pemupukan bertahap.' },
    housingField: { en: 'Raised beds with mulch and staking for mature plants.', id: 'Bedengan tinggi bermulsa dan ajir untuk tanaman dewasa.' },
    biosecurity: { en: 'Inspect undersides of leaves weekly; remove severely curled plants.', id: 'Periksa bawah daun tiap minggu; singkirkan tanaman keriting berat.' },
    warningSigns: { en: 'Upward leaf curl, blossom-end rot, or sudden wilt after rain.', id: 'Daun keriting ke atas, busuk ujung buah, atau layu mendadak pascahujan.' },
  },
  {
    code: 'CORN',
    domain: 'crop',
    title: { en: 'Corn (Jagung)', id: 'Jagung' },
    traits: { en: 'Annual row crop; peak water sensitivity at tasseling and silking.', id: 'Tanaman semusim; paling peka air saat keluar bunga jantan dan rambut.' },
    feedingWater: { en: 'Consistent moisture through grain fill; cut irrigation near harvest.', id: 'Jaga kelembapan hingga pengisian biji; hentikan irigasi menjelang panen.' },
    housingField: { en: 'Keep rows weed-free and ensure firm drainage after storms.', id: 'Bebaskan barisan dari gulma dan pastikan drainase lancar.' },
    biosecurity: { en: 'Rotate with legumes and inspect whorls for caterpillars.', id: 'Rotasi dengan kacang-kacangan dan periksa pucuk dari ulat.' },
    warningSigns: { en: 'Yellow V-shaped leaf tips, lodged stalks, or ragged whorls.', id: 'Ujung daun menguning berbentuk V, batang rebah, atau pucuk berlubang.' },
  },
  {
    code: 'NAPIER_GRASS',
    domain: 'crop',
    title: { en: 'Napier Grass (Rumput Gajah)', id: 'Rumput Gajah' },
    traits: { en: 'Fast-growing perennial forage grass for ruminant rations.', id: 'Rumput pakan tahunan cepat tumbuh untuk ransum ruminansia.' },
    feedingWater: { en: 'Cut on regular interval before stems turn overly woody; apply manure carefully.', id: 'Panen berkala sebelum batang terlalu keras; gunakan kompos kandang terukur.' },
    housingField: { en: 'Maintain clean regrowth rows and avoid soil compaction.', id: 'Jaga barisan tunas bersih dan hindari pemadatan tanah.' },
    biosecurity: { en: 'Respect withdrawal windows after applying raw manure or treatments.', id: 'Patuhi masa tunggu setelah aplikasi pupuk kandang mentah atau perlakuan.' },
    warningSigns: { en: 'Stunted regrowth, yellowing clumps, or patchy stand gaps.', id: 'Pertumbuhan kerdil, rumpun menguning, atau banyak area kosong.' },
  },
  {
    code: 'CATTLE_BEEF',
    domain: 'livestock',
    title: { en: 'Beef Cattle (Sapi Potong)', id: 'Sapi Potong' },
    traits: { en: 'Ruminant tracked individually; check herd profile for active gestation/cycle.', id: 'Ruminansia tercatat per ekor; cek profil kawanan untuk masa kebuntingan/siklus.' },
    feedingWater: { en: 'Constant clean drinking water; consistent forage + concentrate ration.', id: 'Air minum bersih selalu tersedia; ransum hijauan dan konsentrat teratur.' },
    housingField: { en: 'Dry, well-ventilated pens with shade during peak midday heat.', id: 'Kandang kering berventilasi baik dengan naungan saat siang terik.' },
    biosecurity: { en: 'Quarantine new arrivals and log all vaccination/treatment withdrawal dates.', id: 'Karantina ternak baru dan catat seluruh tanggal vaksinasi serta masa tunggu.' },
    warningSigns: { en: 'Reduced feed intake, rapid panting, nasal discharge, or lameness.', id: 'Nafsu makan turun, napas terengah, keluar cairan hidung, atau pincang.' },
  },
  {
    code: 'CATTLE_DAIRY',
    domain: 'livestock',
    title: { en: 'Dairy Cattle (Sapi Perah)', id: 'Sapi Perah' },
    traits: { en: 'High heat-sensitivity ruminant with recurring milk output.', id: 'Ruminansia peka panas dengan produksi susu berulang.' },
    feedingWater: { en: 'High clean water demand every milking; balanced fibre and energy.', id: 'Kebutuhan air bersih tinggi tiap pemerahan; seimbangkan serat dan energi.' },
    housingField: { en: 'Clean dry bedding and cool shaded resting areas.', id: 'Alas tidur kering bersih dan area istirahat teduh.' },
    biosecurity: { en: 'Sanitize milking equipment and enforce strict mastitis hygiene.', id: 'Sterilkan alat perah dan terapkan kebersihan ambing secara ketat.' },
    warningSigns: { en: 'Sudden milk drop, swollen udder, or heat-stress breathing.', id: 'Produksi susu turun mendadak, ambing bengkak, atau stres panas.' },
  },
  {
    code: 'GOAT',
    domain: 'livestock',
    title: { en: 'Goat (Kambing)', id: 'Kambing' },
    traits: { en: 'Agile browser preferring elevated dry slatted housing.', id: 'Ternak lincah yang menyukai kandang panggung kering.' },
    feedingWater: { en: 'Clean water daily; diverse forage with mineral access.', id: 'Air minum bersih harian; hijauan beragam dan akses mineral.' },
    housingField: { en: 'Elevated slatted floor to stay dry and reduce hoof moisture.', id: 'Lantai panggung agar tetap kering dan menjaga kesehatan kuku.' },
    biosecurity: { en: 'Isolate sick animals and clean feeders before refilling.', id: 'Isolasi ternak sakit dan bersihkan tempat pakan sebelum diisi ulang.' },
    warningSigns: { en: 'Dull coat, coughing, soft droppings, or separating from group.', id: 'Bulu kusam, batuk, kotoran lembek, atau menyendiri dari kawanan.' },
  },
  {
    code: 'SHEEP',
    domain: 'livestock',
    title: { en: 'Sheep (Domba)', id: 'Domba' },
    traits: { en: 'Social grazing ruminant; sensitive to prolonged wet bedding.', id: 'Ruminansia sosial; peka terhadap alas kandang yang lembap lama.' },
    feedingWater: { en: 'Fresh water always; monitor body condition across grazing rotation.', id: 'Air segar selalu tersedia; pantau kondisi tubuh saat rotasi gembala.' },
    housingField: { en: 'Well-drained pens and dry shelter against heavy rain.', id: 'Kandang berdrainase baik dan naungan kering dari hujan deras.' },
    biosecurity: { en: 'Rotate pastures regularly and trim hooves when overgrown.', id: 'Rotasi padang gembala rutin dan pangkas kuku bila memanjang.' },
    warningSigns: { en: 'Pale eyelids, slow movement, lameness, or wool loss.', id: 'Kelopak mata pucat, gerak lambat, pincang, atau bulu rontok.' },
  },
  {
    code: 'BUFFALO',
    domain: 'livestock',
    title: { en: 'Buffalo (Kerbau)', id: 'Kerbau' },
    traits: { en: 'Large ruminant with high need for shade and wallowing/cooling.', id: 'Ruminansia besar yang membutuhkan naungan dan area pendinginan.' },
    feedingWater: { en: 'Abundant clean water and coarse fibrous forage daily.', id: 'Air bersih melimpah dan hijauan berserat harian.' },
    housingField: { en: 'Provide shade trees or cool shelter with clean water access.', id: 'Sediakan pohon peneduh atau kandang sejuk dengan akses air.' },
    biosecurity: { en: 'Keep wallows hygienic and quarantine newly purchased stock.', id: 'Jaga kebersihan kubangan dan karantina ternak baru.' },
    warningSigns: { en: 'Refusal to eat, excessive salivation, or feverish posture.', id: 'Menolak makan, air liur berlebih, atau tampak lesu demam.' },
  },
  {
    code: 'POULTRY_BROILER',
    domain: 'livestock',
    title: { en: 'Broiler Poultry (Ayam Pedaging)', id: 'Ayam Pedaging' },
    traits: { en: 'Fast-growing batch flock; track daily intake and mortality.', id: 'Kawanan tumbuh cepat berbasis batch; pantau pakan dan mortalitas harian.' },
    feedingWater: { en: 'Uninterrupted cool clean water; keep feeders evenly filled.', id: 'Air dingin bersih tanpa putus; pastikan tempat pakan terisi merata.' },
    housingField: { en: 'Dry litter, steady airflow, and avoid crowding stress.', id: 'Alas kering, ventilasi merata, dan hindari kepadatan berlebih.' },
    biosecurity: { en: 'Strict footbath at entry and all-in/all-out house sanitation.', id: 'Bak disinfeksi di pintu masuk dan sanitasi kandang menyeluruh.' },
    warningSigns: { en: 'Huddling, gasping, wet litter, or sudden spike in daily mortality.', id: 'Bergerombol, megap-megap, alas basah, atau lonjakan mortalitas.' },
  },
  {
    code: 'POULTRY_LAYER',
    domain: 'livestock',
    title: { en: 'Layer Poultry (Ayam Petelur)', id: 'Ayam Petelur' },
    traits: { en: 'Batch flock with recurring daily egg output.', id: 'Kawanan batch dengan produksi telur harian berulang.' },
    feedingWater: { en: 'Calcium-balanced ration and cool clean drinking water.', id: 'Ransum seimbang kalsium dan air minum bersih sejuk.' },
    housingField: { en: 'Consistent lighting rhythm and clean dry nest boxes.', id: 'Pola pencahayaan stabil dan kotak sarang kering bersih.' },
    biosecurity: { en: 'Restrict visitor entry and sanitize egg trays between runs.', id: 'Batasi akses pengunjung dan bersihkan baki telur.' },
    warningSigns: { en: 'Soft shells, drop in laying rate, or feather pecking.', id: 'Kerabang lunak, penurunan produksi telur, atau patuk bulu.' },
  },
  {
    code: 'PIG',
    domain: 'livestock',
    title: { en: 'Pig (Babi — non-Halal)', id: 'Babi (non-Halal)' },
    traits: { en: 'Monogastric stock tracked per head/batch; opt-in only.', id: 'Ternak monogastrik; hanya opsional non-Halal.' },
    feedingWater: { en: 'Clean drinking nipples and balanced grower/finisher feed.', id: 'Air minum bersih dan pakan seimbang sesuai fase.' },
    housingField: { en: 'Washable dry concrete pens with good cooling airflow.', id: 'Kandang kering mudah dibersihkan dengan sirkulasi udara baik.' },
    biosecurity: { en: 'Strict perimeter biosecurity and vehicle disinfection.', id: 'Biosekuriti ketat di batas lokasi dan disinfeksi kendaraan.' },
    warningSigns: { en: 'Skin blotches, coughing, off-feed, or sudden fever.', id: 'Bercak kulit, batuk, mogok makan, atau demam mendadak.' },
    halalNote: { en: 'Opt-in only — excluded from Halal estates.', id: 'Hanya opsional — dikecualikan dari usaha Halal.' },
  },
  {
    code: 'CATFISH',
    domain: 'aquaculture',
    title: { en: 'Catfish (Lele)', id: 'Ikan Lele' },
    traits: { en: 'Hardy freshwater finfish; monitor pond hygiene and grading.', id: 'Ikan air tawar tangguh; pantau kebersihan kolam dan sortir ukuran.' },
    feedingWater: { en: 'Avoid overfeeding to protect water quality; log readings regularly.', id: 'Hindari pakan berlebih untuk menjaga air; catat kualitas air rutin.' },
    housingField: { en: 'Secure pond bunds and grade sizes to reduce cannibalism.', id: 'Pastikan tanggul aman dan sortir ukuran secara berkala.' },
    biosecurity: { en: 'Disinfect nets between ponds and quarantine new fingerlings.', id: 'Sterilkan jaring antar kolam dan karantina benih baru.' },
    warningSigns: { en: 'Surface gasping, uneven sizes, or floating feed leftovers.', id: 'Mengapung di permukaan, ukuran tidak merata, atau sisa pakan mengambang.' },
  },
  {
    code: 'TILAPIA',
    domain: 'aquaculture',
    title: { en: 'Tilapia (Nila)', id: 'Ikan Nila' },
    traits: { en: 'Fresh/brackish finfish; sensitive to low dissolved oxygen.', id: 'Ikan air tawar/payau; peka terhadap oksigen terlarut rendah.' },
    feedingWater: { en: 'Record DO, pH, and temperature regularly; configure org limits.', id: 'Catat DO, pH, dan suhu rutin; atur batas aman di profil org.' },
    housingField: { en: 'Clean pond/cage nets to preserve water exchange.', id: 'Bersihkan jaring kolam/keramba agar pertukaran air lancar.' },
    biosecurity: { en: 'Separate sick cohorts and keep feed stored dry.', id: 'Pisahkan kohort sakit dan simpan pakan di tempat kering.' },
    warningSigns: { en: 'Morning piping at surface, lethargy, or cloudy eyes.', id: 'Mengambil udara di permukaan pagi hari, lesu, atau mata keruh.' },
  },
  {
    code: 'BANDENG',
    domain: 'aquaculture',
    title: { en: 'Milkfish (Bandeng)', id: 'Ikan Bandeng' },
    traits: { en: 'Brackish-water finfish suited to tidal tambak ponds.', id: 'Ikan air payau yang cocok untuk tambak pasang surut.' },
    feedingWater: { en: 'Monitor salinity swings after heavy rain; track feeding carefully.', id: 'Pantau perubahan salinitas pascahujan deras; catat pakan dengan rapi.' },
    housingField: { en: 'Maintain sluice screens and healthy bund slopes.', id: 'Rawat saringan pintu air dan kemiringan tanggul.' },
    biosecurity: { en: 'Screen incoming water against predators and debris.', id: 'Saring air masuk dari predator dan kotoran.' },
    warningSigns: { en: 'Schooling stress at corners or sudden off-feed after rain.', id: 'Ikan berkumpul di sudut atau berhenti makan pascahujan.' },
  },
  {
    code: 'VANNAMEI',
    domain: 'aquaculture',
    title: { en: 'Whiteleg Shrimp (Vannamei)', id: 'Udang Vannamei' },
    traits: { en: 'Brackish/marine crustacean highly sensitive to water quality shifts.', id: 'Krustasea payau/laut yang sangat peka terhadap perubahan kualitas air.' },
    feedingWater: { en: 'Check feed trays regularly and log DO, pH, salinity, and ammonia.', id: 'Periksa anco rutin dan catat DO, pH, salinitas, serta amonia.' },
    housingField: { en: 'Manage pond bottom sludge and maintain clean embankments.', id: 'Kelola endapan dasar tambak dan kebersihan tanggul.' },
    biosecurity: { en: 'Use bird/crab fences and certified healthy post-larvae.', id: 'Gunakan pagar pengaman dan benur sehat bersertifikat.' },
    warningSigns: { en: 'Pale body, soft shell, empty gut, or leftover tray feed.', id: 'Tubuh pucat, cangkang lunak, usus kosong, atau sisa pakan di anco.' },
  },
]

export function filterCareEntries(entries: readonly CareEntry[], query: string, domain: CareDomain | 'all'): CareEntry[] {
  const q = query.trim().toLowerCase()
  return entries.filter((e) => {
    if (domain !== 'all' && e.domain !== domain) return false
    if (!q) return true
    return e.code.toLowerCase().includes(q)
      || e.title.en.toLowerCase().includes(q)
      || e.title.id.toLowerCase().includes(q)
  })
}
