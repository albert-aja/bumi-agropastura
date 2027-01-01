import { t } from '../i18n'
import { COMPLIANCE_CODES } from './compliance'
/** Words for backend enums: FLOW_METER -> "Flow Meter". Raw codes stay in API calls and raw trace data. */
const SPECIAL: Record<string, [en: string, id: string]> = {
  BATTERY_SERVICE_DUE: ["Battery Service Due", "Baterai Perlu Diservis"],
  BELOW_WILTING_POINT: ["Below Wilting Point", "Di Bawah Titik Layu"],
  CAPACITY_UNCHECKED: ["Capacity Not Checked", "Kapasitas Belum Diperiksa"],
  CLOGGED_LINE: ["Clogged Line", "Saluran Tersumbat"],
  CONDENSATION_RISK: ["Condensation Risk", "Risiko Pengembunan"],
  CRITICAL_DEFICIT: ["Critical Water Deficit", "Kekurangan Air Kritis"],
  DATA_INCOMPLETE: ["Incomplete Data", "Data Tidak Lengkap"],
  ET0_HARGREAVES: ["ET0 Estimated", "ET0 Diperkirakan"],
  FERTILIZER_EXPIRY: ["Fertilizer near Expiry", "Pupuk Mendekati Kedaluwarsa"],
  NUTRIENT_PLAN_SHORT: ["Fertilizer Plan Short", "Rencana Pupuk Kurang"],
  FIRE_DRY_SPELL: ["Long Dry Spell", "Kemarau Panjang"],
  FIRE_HOTSPOT: ["Hot Spot Nearby", "Titik Panas di Dekat Kebun"],
  FIRE_PATROL_SMOKE: ["Smoke or Fire on Patrol", "Asap atau Api saat Patroli"],
  HEAT_STRESS: ["Heat Stress", "Cekaman Panas"],
  IRRIGATION_AFTER_CUTOFF: ["Irrigation after Cut-off", "Irigasi setelah Penghentian Air"],
  IRRIGATION_DEVIATES_FROM_PLAN: ["Irrigation Differs from Plan", "Irigasi Berbeda dari Rencana"],
  KE_SINGLE_KC_FALLBACK: ["Single Crop Coefficient Used", "Memakai Koefisien Tanaman Tunggal"],
  LOW_MOISTURE_WARN: ["Low Soil Moisture", "Kelembapan Tanah Rendah"],
  MOISTURE_DROP_ANOMALY: ["Unusual Moisture Drop", "Penurunan Kelembapan Tidak Wajar"],
  PADDOCK_EXIT: ['Left Paddock', 'Keluar Padang'],
  OPENING_STALE: ["Stale Opening Storage", "Cadangan Awal Basi"],
  PIPE_BURST_LEAK: ["Burst Pipe or Leak", "Pipa Pecah atau Bocor"],
  POWER_CAP_EXCEEDED: ["Power Limit Exceeded", "Batas Daya Terlampaui"],
  PUMP_CAPACITY_EXCEEDED: ["Pump Capacity Exceeded", "Kapasitas Pompa Terlampaui"],
  RECALC_WINDOW_EXCEEDED: ["Recalculation Window Exceeded", "Jendela Hitung Ulang Terlampaui"],
  SALINITY_LEACHING_REQUIRED: ["Leaching Required", "Perlu Pencucian Garam"],
  SATURATION_RISK: ["Saturation Risk", "Risiko Tanah Jenuh"],
  SENSOR_BIAS_SUSPECT: ["Sensor May be Biased", "Sensor Mungkin Bias"],
  SENSOR_DRIFT: ["Sensor Drift", "Penyimpangan Sensor"],
  SUSPECT_CLOG_OR_LEAK: ["Possible Clog or Leak", "Kemungkinan Sumbatan atau Kebocoran"],
  TELEMETRY_STALE: ["Stale Telemetry", "Telemetri Basi"],
  WATERLOGGING_RISK: ["Waterlogging Risk", "Risiko Genangan"],
  WATER_STRESS: ["Water Stress", "Cekaman Air"],
  HARVEST_WEIGHT_GAP: ["Weight Gap", "Selisih Berat"],
  HARVEST_TICKET_MISSING: ["Ticket Missing", "Tiket Timbang Belum Ada"],
  HARVEST_NOT_INDEPENDENT: ["Same Recorder", "Pencatat Sama"],
  HARVEST_NOT_COLLECTED: ["Uncollected Fruit", "Buah Belum Diangkut"],
  HARVEST_OVERLOADED: ["Loaded Above Harvest", "Muat Melebihi Panen"],
  
  
  
  
  
  OK: ['Healthy', 'Sehat'], STRESS: ['Stress', 'Cekaman'], CRITICAL: ['Critical', 'Kritis'],
  WARNING: ['Warning', 'Peringatan'], INFO: ['Info', 'Info'], OPEN: ['Open', 'Terbuka'],
  ACKNOWLEDGED: ['Acknowledged', 'Diterima'], RESOLVED: ['Resolved', 'Selesai'],
  accepted: ['Accepted', 'Diterima'], incomplete: ['Incomplete', 'Tidak Lengkap'], completed: ['Completed', 'Selesai'], failed: ['Failed', 'Gagal'],
  manual: ['Manual', 'Manual'],
  weather_api: ['Weather API', 'API Cuaca'],
  simulated: ['Simulated', 'Simulasi'],
  iot_sensor: ['IoT Sensor', 'Sensor IoT'],
  measured: ['Measured', 'Terukur'],
  imported: ['Imported', 'Impor'],
  estimated: ['Estimated', 'Perkiraan'],
  carried_forward: ['Carried Forward', 'Diteruskan'],
  missing: ['Missing', 'Hilang'],
  river_intake: ['River Intake', 'Pengambilan Sungai'],
  reservoir: ['Reservoir', 'Waduk'],
  borehole: ['Borehole', 'Sumur Bor'],
  well: ['Well', 'Sumur'],
  pond: ['Pond', 'Kolam'],
  canal_intake: ['Canal Intake', 'Pengambilan Kanal'],
  rainwater_tank: ['Rainwater Tank', 'Tangki Air Hujan'],
  municipal: ['Municipal', 'PDAM'],
  other: ['Other', 'Lainnya'],
  active: ['Active', 'Aktif'],
  inactive: ['Inactive', 'Nonaktif'],
  planned: ['Planned', 'Direncanakan'],
  rain_gauge: ['Rain Gauge', 'Penakar Hujan'],
  flow_meter: ['Flow Meter', 'Meter Aliran'],
  soil_probe: ['Soil Probe', 'Sensor Tanah'],
  weather_station: ['Weather Station', 'Stasiun Cuaca'],
  corn: ['Corn', 'Jagung'],
  napier_grass: ['Napier Grass', 'Rumput Gajah'],
  oil_palm: ['Oil Palm', 'Kelapa Sawit'],
  loam: ['Loam', 'Lempung'],
  clay: ['Clay', 'Liat'],
  sandy: ['Sandy', 'Pasir'],
  growing: ['Growing', 'Pertumbuhan'],
  harvest_ready: ['Harvest Ready', 'Siap Panen'],
}

const ALERT_LABELS = ['PHI_HOLD_ACTIVE', ...COMPLIANCE_CODES,
  'FAUNA_HEAT_MILD', 'FAUNA_HEAT_CRITICAL', 'OVERCROWDING_WARN', 'BATCH_SPLIT_DUE', 'VACCINATION_DUE',
  'VET_FOLLOW_UP_DUE', 'AQUA_WATER_LIMIT']

export function formatEnumLabel(code: string | null | undefined, locale: 'en' | 'id' = 'en'): string {
  if (!code) return '—'
  if (ALERT_LABELS.includes(code)) return t(locale, `alertCode.${code}`)
  const known = SPECIAL[code] ?? SPECIAL[code.toLowerCase()]
  if (known) return known[locale === 'id' ? 1 : 0]
  const alert = t(locale, `alertCode.${code}`)
  if (alert !== `alertCode.${code}`) return alert
  return code.replace(/([a-z])([A-Z])/g, '$1 $2').toLowerCase().split(/[_\s]+/).map((w) => w.charAt(0).toUpperCase() + w.slice(1)).join(' ')
}
