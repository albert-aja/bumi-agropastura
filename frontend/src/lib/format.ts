import { t } from '../i18n'
import { COMPLIANCE_CODES } from './compliance'
/** Words for backend enums: FLOW_METER -> "Flow Meter". Raw codes stay in API calls and raw trace data. */
const SPECIAL: Record<string, [en: string, id: string]> = {
  DATA_INCOMPLETE: ['Incomplete Data', 'Data Tidak Lengkap'],
  TELEMETRY_STALE: ['Stale Telemetry', 'Telemetri Basi'],
  WATER_STRESS: ['Water Stress', 'Cekaman Air'],
  HEAT_STRESS: ['Heat Stress', 'Cekaman Panas'],
  OPENING_STALE: ['Stale Opening Storage', 'Cadangan Awal Basi'],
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
  'FAUNA_HEAT_MILD', 'FAUNA_HEAT_CRITICAL', 'OVERCROWDING_WARN', 'BATCH_SPLIT_DUE']

export function formatEnumLabel(code: string | null | undefined, locale: 'en' | 'id' = 'en'): string {
  if (!code) return '—'
  if (ALERT_LABELS.includes(code)) return t(locale, `alertCode.${code}`)
  const known = SPECIAL[code] ?? SPECIAL[code.toLowerCase()]
  if (known) return known[locale === 'id' ? 1 : 0]
  return code.replace(/([a-z])([A-Z])/g, '$1 $2').toLowerCase().split(/[_\s]+/).map((w) => w.charAt(0).toUpperCase() + w.slice(1)).join(' ')
}
