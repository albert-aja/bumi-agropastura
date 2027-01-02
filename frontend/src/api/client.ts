import { loadStoredLocale, t } from '../i18n'
import { sendHeld } from '../lib/idempotency'
import { toPage } from '../lib/paging'
import { getSession } from '../lib/auth'
import type { Action } from '../lib/inventory'
import type { SetupAction } from '../lib/setup'
import type { Body } from '../lib/forms'
import type {
  BreedingEvent, AquaCohort, AquaProfile, AquaSettleResult, AquaUnsettledFeedingsResponse, CalcConfigSummary, CohortEvent, PondPrepLog, PondPrepLogRequest, AquaHealthVisit, AquaHealthVisitRequest, WaterReading, WaterUnit, AllocationPolicy, AnimalGroup, Bootstrap, BudgetVariance, BulkHandoff, CoaRecord, CommerceSummary, Contract, Counterparty, Equipment, EquipmentCostSummary, EquipmentLog, BackupPowerOverview, GeneratorSpec, GeneratorSpecRequest, GeneratorAssetLinkRequest, TransferDrill, TransferDrillRequest, ExportBatch, ExportBatchItem, FarmBudget, FarmExpense, FarmIncome, FeedingResult, FieldReport, FinanceMarginSummary, ForecastRiskSummary, GradingRun, GroupAnalytics, GrowingMedium, HerdPerformance, HortCycle, HortSummary, CarcassAnalysis, CircularCompostAnalysis, CostingBatchAnalysis, ColdRoomSummary, ColdRoomSpec, ColdRoomEnergyLog, ColdHeatLoadAnalysis, ColdStorageAnalysis, ColdUnitCostAnalysis, ColdChainLot, ColdLotMovement, ColdProductProfile, HydroSolutionAdvice, InviteOutcome, Invoice, LivestockAnimal, LivestockBlock, LivestockEvent, LivestockGrazing, LivestockMating, LotDispatch, MachineRiskReport, ManagerDashboard, Member, NutrientReading, Order, OrgModuleConfig, OrgProfileDomain, OrgProfileSummary, OrgProfileVersion, CalibrationProposal, SharedSpaceRule, SharedSpaceSplit, OrgSettings, OrgTeam, OwnerDashboard, Pen, PenAnalytics, PostProdSummary, ProcessingRun, QuarantineHold, Quote, Ration, RecallTrace, ReferenceLists, ReportTemplate, SeasonComparison, ShiftHandover, StorageSensorPoint, StorageUnit, SupervisorDashboard, SustainabilityReport, UnsettledFeedingsResponse, SpeciesProfileOption, HerdProfileAssignment, WeighbridgeTicket, WhatIfResult, WorkOrder,
  FirePatrol, FirePatrolDetail, FireSettings, FireSummary, PatrolPoint, PatrolPointRequest, PatrolPointVisit, QurbanPlan, QurbanReservation,
  NameShotRequest, PostponeVaccinationRequest, UnnamedShot, Vaccination, VaccinationDemandForecast, VaccinationDue, VaccinationRequest,
  VaccineSchedule, VaccineScheduleRequest, ZoneLayer,
} from '../types/api'
import type { BiogasRate, BiogasValuation, ManureSpread, BiogasSummary, Digester, GasLog, ManureLot, CropObservation, CropStageTimeline, FertAvailability, FertBatch, HarvestReport, IrrigationEvent, IrrigationLine, IrrigationPlan, IrrigationPlanCancelRequest, IrrigationPlanRejectRequest, IrrigationPlanReplaceRequest, NutrientCredit, ZoneAttribute, BlockBalance, BlockHold, FertPolicyOverview, NutrientEntry, PlanCoverage } from '../types/api'
import type {
  CommodityBenchmarks,
  InvBin, InvBinStock, InvCostSummary, InvItem, InvLot, InvMovement, InvReservation, InvStock, InvWarehouse, InternalTransfer, MrpForecast, NutrientItemMappingsResponse, TransferSummary, AuditEvidencePack, PestScoutingRecord, VetFollowUp, VetVisit, NurseryBatch, PlantationStand, PlantationSummary, ReplantingPlan, HarvestPlan, ProductionCurve, TargetWeightPlan, PaddockRest,
  Alert,
  AuditLogPage,
  ComplianceConflictsResponse,
  OutboxEvent,
  OutboxPage,
  PageResponse,
  FertDispatch,
  ZoneDiagnostics,
  AlertTransition,
  DeviceHealth,
  ColdRoom,
  Pump,
  Tank,
  SensorHistory,
  Fix, Tracker, SensorPlace,
  DigitalTwinBenchmark,
  DigitalTwinComparison,
  DigitalTwinState,
  DigitalTwinTimeline,
  Farm,
  FarmSatelliteSummary,
  FarmTerrainSummary,
  FeatureVersion,
  FeatureVersionCreateRequest,
  FloraSpatialSummary,
  GeoJsonFeatureCollection,
  GisSummary,
  HierarchyNode,
  HydraulicEdge,
  HydraulicEdgeCreateRequest,
  HydraulicNetwork,
  HydraulicNode,
  HydraulicNodeCreateRequest,
  HydraulicTrace,
  ImportCommitRequest,
  ImportSummary,
  MeasureRequest,
  MeasureResult,
  BunchWeight,
  FruitDeliveries,
  HarvestMill,
  HarvestReconciliation,
  HarvestReportRow,
  HarvestSettings,
  BlockCreateRequest,
  AttachmentInitResult,
  ContractorJob,
  ContractorJobDetail,
  ContractorJobSignOff,
  Crew,
  CrewAttendance,
  CrewPieceEntry,
  CrewWorker,
  CropBatchRequest,
  EarningsSummary,
  FarmCreateRequest,
  LotBackfillResult,
  LotDetail,
  MemberReadiness,
  PieceRate,
  ProductionLot,
  SetupOptions,
  SetupProgress,
  WaterLineRequest,
  WaterNetwork,
  WaterNetworkEdge,
  WaterNetworkNode,
  WaterNetworkValidation,
  WaterNetworkZoneLink,
  WaterDeleteResult,
  WaterEdgeWriteRequest,
  WaterNodeWriteRequest,
  WaterSourceWriteRequest,
  WaterZoneLinkWriteRequest,
  ZoneCreateRequest,
  TripHistory,
  TruckLoad,
  PalmBlock,
  PalmBlockProfileRequest,
  PalmHarvestEntry,
  PalmHarvestRequest,
  PalmHarvestSummary,
  ReadingRequest,
  RunResult,
  SatelliteComparison,
  SatelliteObservation,
  SatelliteObservationCreateRequest,
  SatelliteRunCreateRequest,
  RunDetail,
  Snapshot,
  SpatialAsset,
  SpatialAssetCreateRequest,
  SpatialLayer,
  SpatialProcessingRun,
  SpatialSearchResult,
  TerrainDataset,
  TerrainDatasetCreateRequest,
  TerrainRunCreateRequest,
  VegetationIndexResult,
  WaterSource,
  WeatherForecastResponseDto,
  WaterSourceCreateRequest,
  ZoneAreaSyncResult,
  FarmOverview,
  ZoneSummary,
  SoilTest,
  ZoneAgronomy,
  ZoneNutrientBalance,
  ZoneTerrainStat,
  Profile,
  UpdateProfileRequest,
  AttachmentSubjectType,
  LossReview,
  LossRule,
} from '../types/api'

// Must point at the backend's /api/v1 (dev: proxied via Vite /api, no CORS preflight).
const BASE = import.meta.env.VITE_API_BASE_URL ?? (import.meta.env.DEV ? '/api/v1' : 'http://localhost:8080/api/v1')
export const API_BASE = BASE

export class ApiError extends Error {
  constructor(public status: number, message: string, public code?: string, public requestId?: string) {
    super(message)
  }
}

export async function getAccessToken(): Promise<string | null> {
  const session = await getSession()
  return session?.accessToken ?? null
}

export async function getUserId(): Promise<string | null> {
  const session = await getSession()
  return session?.userId ?? null
}

export async function toApiError(res: Response): Promise<ApiError> {
  const statusText = (res.statusText ?? '').trim()
  let serverDetail = ''
  let code: string | undefined
  let requestId: string | undefined
  try {
    const body = await res.json()
    requestId = typeof body?.requestId === 'string' && body.requestId ? body.requestId : undefined
    const rawDetail = typeof body?.detail === 'string' ? body.detail.trim() : ''
    const rawMessage = typeof body?.message === 'string' ? body.message.trim() : ''
    serverDetail = rawDetail || rawMessage
    code = typeof body?.code === 'string' && body.code.trim() ? body.code.trim() : undefined
  } catch { /* keep fallback */ }

  const locale = loadStoredLocale() ?? 'en'
  let translated: string | undefined
  if (code && code !== 'IDEMPOTENCY_KEY_REUSED') {
    const key = `apiError.${code}`
    const candidate = t(locale, key as Parameters<typeof t>[1])
    if (candidate !== key) translated = candidate
  }

  let msg: string
  if (translated) {
    const same = serverDetail.length === 0 || serverDetail.toLowerCase() === translated.toLowerCase()
    msg = same ? translated : `${translated} (${serverDetail})`
  } else if (serverDetail) {
    msg = serverDetail
  } else if (statusText) {
    msg = statusText
  } else if (res.status >= 500) {
    msg = t(locale, 'apiError.status.5xx' as Parameters<typeof t>[1])
  } else if (res.status >= 400) {
    msg = t(locale, 'apiError.status.4xx' as Parameters<typeof t>[1])
  } else {
    msg = t(locale, 'apiError.unknown' as Parameters<typeof t>[1])
  }
  // only a server fault needs a reference; a 4xx message already says what to fix
  if (res.status >= 500 && requestId) {
    msg = `${msg} ${t(locale, 'apiError.reference', { id: requestId })}`
  }
  return new ApiError(res.status, msg, code, requestId)
}

async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const key = (init.headers as Record<string, string> | undefined)?.['Idempotency-Key']
  if (!key) return exchange<T>(path, init)
  return sendHeld(path, typeof init.body === 'string' ? init.body : '', key, (used) =>
    exchange<T>(path, { ...init, headers: { ...init.headers, 'Idempotency-Key': used } }))
    .catch((e) => {
      if (!(e instanceof ApiError) || e.code !== 'IDEMPOTENCY_KEY_REUSED') throw e
      // every form shows the thrown message, so say it here in the user's language
      throw new ApiError(e.status, t(loadStoredLocale() ?? 'en', 'ui.alreadyRecorded'), e.code)
    })
}

const META_TTL_MS = 2500
const META_PATHS = new Set(['/me/bootstrap', '/farms'])
const inflight = new Map<string, Promise<string>>()
const metaCache = new Map<string, { at: number; text: string }>()

/** Test hook: forget every in-flight and cached read. */
export function resetRequestCache(): void {
  inflight.clear()
  metaCache.clear()
}

const REQUEST_TIMEOUT_MS = 30_000

async function exchangeText(path: string, init: RequestInit, token: string | null): Promise<string> {
  const controller = new AbortController()
  const timer = globalThis.setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS)
  try {
    const res = await fetch(`${BASE}${path}`, {
      ...init,
      signal: init.signal ?? controller.signal,
      headers: {
        'Content-Type': 'application/json',
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...(init.headers ?? {}),
      },
    })
    if (!res.ok) throw await toApiError(res)
    return await res.text()
  } catch (e) {
    // our own limit aborts (AbortError); a caller's AbortSignal.timeout says TimeoutError; any other abort is the caller's
    if (e instanceof Error && (e.name === 'TimeoutError' || (e.name === 'AbortError' && !init.signal))) {
      const err = new Error(t(loadStoredLocale() ?? 'en', 'ui.timeout'))
      err.name = 'TimeoutError'
      throw err
    }
    throw e
  } finally {
    globalThis.clearTimeout(timer)
  }
}

async function exchange<T>(path: string, init: RequestInit): Promise<T> {
  const token = await getAccessToken()
  const method = (init.method ?? 'GET').toUpperCase()
  const parse = (text: string) => (text ? JSON.parse(text) : undefined) as T
  if (method !== 'GET') {
    // any write may change bootstrap/farms: drop cached reads, and let later reads refetch
    metaCache.clear()
    inflight.clear()
    return parse(await exchangeText(path, init, token))
  }
  const key = `${token ?? ''}|${JSON.stringify(init.headers ?? {})}|${path}`
  const cacheable = META_PATHS.has(path.split('?')[0])
  const hit = cacheable ? metaCache.get(key) : undefined
  if (hit && Date.now() - hit.at < META_TTL_MS) return parse(hit.text)
  let p = inflight.get(key)
  if (!p) {
    p = exchangeText(path, init, token).then((text) => {
      if (cacheable && inflight.get(key) === p) metaCache.set(key, { at: Date.now(), text })
      return text
    })
    inflight.set(key, p)
    const clear = () => { if (inflight.get(key) === p) inflight.delete(key) }
    p.then(clear, clear)
  }
  return parse(await p) // each caller parses its own copy
}

const post = <T,>(path: string, body?: unknown, headers?: Record<string, string>) =>
  request<T>(path, { method: 'POST', body: body === undefined ? undefined : JSON.stringify(body), headers })

const patch = (path: string, body: unknown) => request<void>(path, { method: 'PATCH', body: JSON.stringify(body) })

async function postMultipart<T>(path: string, formData: FormData): Promise<T> {
  const token = await getAccessToken()
  const res = await fetch(`${BASE}${path}`, {
    method: 'POST',
    headers: token ? { Authorization: `Bearer ${token}` } : undefined,
    body: formData,
  })
  if (!res.ok) throw await toApiError(res)
  return res.json() as Promise<T>
}

async function downloadBlob(path: string): Promise<{ blob: Blob; fileName: string | null }> {
  const token = await getAccessToken()
  const res = await fetch(`${BASE}${path}`, {
    method: 'GET',
    headers: token ? { Authorization: `Bearer ${token}` } : undefined,
  })
  if (!res.ok) throw await toApiError(res)
  const disp = res.headers.get('Content-Disposition') ?? ''
  const match = disp.match(/filename="([^"]+)"/)
  return { blob: await res.blob(), fileName: match?.[1] ?? null }
}

/** Every farm-scoped call carries the farm in the URL; the backend re-checks role and ownership of each id. */
type LabelRow = { id: string; code?: string; name?: string; title?: string; status?: string }

import type { MovementQuery } from '../lib/inventory'

export type { MovementQuery }

export interface AlertQuery {
  zoneId?: string
  includeResolved?: boolean
  status?: string
  severity?: string
  q?: string
  from?: string
  to?: string
  limit?: number
  offset?: number
  paged?: boolean
}

export function buildAlertParams(query: AlertQuery = {}): URLSearchParams {
  const q = new URLSearchParams()
  if (query.includeResolved !== undefined) q.set('includeResolved', String(query.includeResolved))
  if (query.zoneId) q.set('zoneId', query.zoneId)
  if (query.status) q.set('status', query.status)
  if (query.severity) q.set('severity', query.severity)
  if (query.q?.trim()) q.set('q', query.q.trim())
  if (query.from) q.set('from', query.from)
  if (query.to) q.set('to', query.to)
  if (query.limit !== undefined) q.set('limit', String(query.limit))
  if (query.offset !== undefined) q.set('offset', String(query.offset))
  if (query.paged) q.set('paged', 'true')
  return q
}

export function buildMovementParams(query: MovementQuery = {}, offset = 0, limit = 200): URLSearchParams {
  const q = new URLSearchParams({ limit: String(limit), offset: String(offset) })
  if (query.q?.trim()) q.set('q', query.q.trim())
  if (query.category) q.set('category', query.category)
  if (query.type) q.set('type', query.type)
  if (query.from) q.set('from', query.from)
  if (query.to) q.set('to', query.to)
  return q
}

export const api = {
  lossRules: (organizationId: string) => request<LossRule[]>(`/organizations/${organizationId}/loss-rules`),
  saveLossRule: (organizationId: string, rule: LossRule) =>
    request<LossRule>(`/organizations/${organizationId}/loss-rules`, { method: 'PUT', body: JSON.stringify(rule) }),
  lossReviews: (farmId: string, status?: string) =>
    request<LossReview[]>(`/farms/${farmId}/loss-reviews?${new URLSearchParams(status ? { status } : {})}`),
  referencePriceBenchmarks: (farmId: string, params: { commodityCode?: string; priceTier?: string; asOf?: string } = {}) =>
    request<CommodityBenchmarks>(`/farms/${farmId}/reference-prices/benchmarks?${new URLSearchParams(params)}`),
  updateFarmSettings: (farmId: string, body: { provinceCode: string | null }) =>
    request<Farm>(`/farms/${farmId}/settings`, { method: 'PUT', body: JSON.stringify(body) }),
  decideLoss: (farmId: string, id: string, body: {
    decision: string; note: string | null; noPhotoReason: string | null
    confirmManualAdjustment?: boolean | null; replacementTag?: string | null; replacementRfid?: string | null
  }, key: string) =>
    post<LossReview>(`/farms/${farmId}/loss-reviews/${id}/decision`, body, { 'Idempotency-Key': key }),
  addColdLotMovement: (farmId: string, lotId: string, body: unknown, key: string) =>
    post<ColdLotMovement>(`/farms/${farmId}/cold-chain/lots/${lotId}/movements`, body, { 'Idempotency-Key': key }),
  fireSummary: (farmId: string) => request<FireSummary>(`/farms/${farmId}/fire/summary`),
  fireSettings: (farmId: string) => request<FireSettings>(`/farms/${farmId}/fire/settings`),
  saveFireSettings: (farmId: string, body: Pick<FireSettings, 'radiusKm' | 'watchDays' | 'highDays'>) =>
    request<FireSettings>(`/farms/${farmId}/fire/settings`, { method: 'PUT', body: JSON.stringify(body) }),
  careCues: (farmId: string) => request<import('../types/api').CareCueList>(`/farms/${farmId}/care-cues`),
  firePatrols: (farmId: string) => request<FirePatrol[]>(`/farms/${farmId}/fire/patrols`),
  firePatrol: (farmId: string, id: string) => request<FirePatrolDetail>(`/farms/${farmId}/fire/patrols/${id}`),
  firePoints: (farmId: string) => request<PatrolPoint[]>(`/farms/${farmId}/fire/points`),
  firePointVisits: (farmId: string, date?: string) => {
    const suffix = date ? `?date=${encodeURIComponent(date)}` : ''
    return request<PatrolPointVisit[]>(`/farms/${farmId}/fire/points/visits${suffix}`)
  },
  createFirePoint: (farmId: string, body: PatrolPointRequest) =>
    request<PatrolPoint>(`/farms/${farmId}/fire/points`, { method: 'POST', body: JSON.stringify(body) }),
  updateFirePoint: (farmId: string, id: string, body: PatrolPointRequest) =>
    request<PatrolPoint>(`/farms/${farmId}/fire/points/${id}`, { method: 'PUT', body: JSON.stringify(body) }),
  retireFirePoint: (farmId: string, id: string) =>
    request<void>(`/farms/${farmId}/fire/points/${id}/retire`, { method: 'POST' }),
  farms: () => request<Farm[]>('/farms'),
  farmsBenchmark: (asOf?: string) => {
    const q = new URLSearchParams()
    if (asOf) q.set('asOf', asOf)
    const qs = q.toString()
    return request<import('../types/api').FarmBenchmark>(qs ? `/farms/benchmark?${qs}` : '/farms/benchmark')
  },
  farmsBenchmarkTrends: (granularity: 'weekly' | 'seasonal', weeks = 12, to?: string) => {
    const q = new URLSearchParams({ granularity, weeks: String(weeks) })
    if (to) q.set('to', to)
    return request<import('../types/api').FarmBenchmarkTrends>(`/farms/benchmark/trends?${q}`)
  },
  zones: (farmId: string) => request<ZoneSummary[]>(`/farms/${farmId}/zones`),
  farmOverview: (farmId: string) => request<FarmOverview>(`/farms/${farmId}/overview`),
  penAnalytics: (farmId: string) => request<PenAnalytics[]>(`/farms/${farmId}/pens/analytics`),
  irrigationLines: (farmId: string) => request<IrrigationLine[]>(`/farms/${farmId}/irrigation-lines`),
  irrigationPlans: (farmId: string, upcoming = false, status?: string) => {
    const params = new URLSearchParams({ upcoming: String(upcoming) })
    if (status) params.set('status', status)
    return request<IrrigationPlan[]>(`/farms/${farmId}/irrigation-plans?${params.toString()}`)
  },
  irrigationPlansPage: async (farmId: string, upcoming = false, status?: string, limit = 25, offset = 0) => {
    const params = new URLSearchParams({ upcoming: String(upcoming), paged: 'true', limit: String(limit), offset: String(offset) })
    if (status) params.set('status', status)
    const data = await request<PageResponse<IrrigationPlan> | IrrigationPlan[]>(`/farms/${farmId}/irrigation-plans?${params.toString()}`)
    return toPage(data, limit, offset)
  },
  irrigationEvents: (farmId: string) => request<IrrigationEvent[]>(`/farms/${farmId}/irrigation-events`),
  cropObservations: (farmId: string) => request<CropObservation[]>(`/farms/${farmId}/crop-observations`),
  harvestReports: (farmId: string) => request<HarvestReport[]>(`/farms/${farmId}/harvest-reports`),
  harvestReportsPage: async (farmId: string, limit = 25, offset = 0) => {
    const params = new URLSearchParams({ paged: 'true', limit: String(limit), offset: String(offset) })
    const data = await request<PageResponse<HarvestReport> | HarvestReport[]>(`/farms/${farmId}/harvest-reports?${params.toString()}`)
    return toPage(data, limit, offset)
  },
  createCropObservation: (farmId: string, body: unknown) => post<{ id: string }>(`/farms/${farmId}/crop-observations`, body),
  createHarvestReport: (farmId: string, body: unknown) => post<{ id: string }>(`/farms/${farmId}/harvest-reports`, body),
  cropStageTimeline: (farmId: string) => request<CropStageTimeline[]>(`/farms/${farmId}/crop-stage-timeline`),
  setCropStageDuration: (farmId: string, body: unknown) =>
    request<void>(`/farms/${farmId}/crop-stage-durations`, { method: 'PUT', body: JSON.stringify(body) }),
  createIrrigationPlan: (farmId: string, body: unknown, key: string) =>
    post<{ id: string }>(`/farms/${farmId}/irrigation-plans`, body, { 'Idempotency-Key': key }),
  approveIrrigationPlan: (farmId: string, planId: string) =>
    post<{ id: string }>(`/farms/${farmId}/irrigation-plans/${planId}/approve`),
  zoneAttributes: (farmId: string, zoneId: string) => request<ZoneAttribute[]>(`/farms/${farmId}/zones/${zoneId}/attributes`),
  powerSupplies: (farmId: string) => request<{ id: string; code: string; name: string }[]>(`/farms/${farmId}/power-supplies`),
  setup: (farmId: string, action: SetupAction, body: Body, key: string) => {
    if (action === 'powerLimit' || action === 'powerLoad') {
      const { supplyId, ...payload } = body
      if (typeof supplyId !== 'string' || !supplyId) throw new Error('Missing power supply ID')
      return action === 'powerLimit'
        ? post<unknown>(`/farms/${farmId}/power-supplies/${encodeURIComponent(supplyId)}/limits`, payload)
        : post<unknown>(`/farms/${farmId}/power-supplies/${encodeURIComponent(supplyId)}/loads`, payload)
    }
    return ({
      event: () => post<unknown>(`/farms/${farmId}/irrigation-events`, body, { 'Idempotency-Key': key }),
      plan: () => post<unknown>(`/farms/${farmId}/irrigation-plans`, body, { 'Idempotency-Key': key }),
      baseline: () => post<unknown>(`/farms/${farmId}/storage-baselines`, body, { 'Idempotency-Key': key }),
      attributes: () => post<unknown>(`/farms/${farmId}/zone-attributes`, body),
      location: () => post<unknown>(`/farms/${farmId}/location`, body),
      soilTest: () => post<unknown>(`/farms/${farmId}/soil-tests`, body),
      lineAttributes: () => post<unknown>(`/farms/${farmId}/irrigation-line-attributes`, body),
      powerSupply: () => post<unknown>(`/farms/${farmId}/power-supplies`, body),
      treatment: () => {
        const { zoneId, ...treatment } = body
        if (typeof zoneId !== 'string' || !zoneId) throw new Error('Missing zone ID')
        return post<unknown>(`/farms/${farmId}/zones/${encodeURIComponent(zoneId)}/treatments`, treatment, { 'Idempotency-Key': key })
      },
    })[action]()
  },
  cancelIrrigationPlan: (farmId: string, planId: string, body: IrrigationPlanCancelRequest = {}) =>
    post<{ id: string }>(`/farms/${farmId}/irrigation-plans/${planId}/cancel`, body),
  rejectIrrigationPlan: (farmId: string, planId: string, body: IrrigationPlanRejectRequest) =>
    post<{ id: string }>(`/farms/${farmId}/irrigation-plans/${planId}/reject`, body),
  replaceIrrigationPlan: (farmId: string, planId: string, body: IrrigationPlanReplaceRequest) =>
    post<{ id: string }>(`/farms/${farmId}/irrigation-plans/${planId}/replace`, body),
  registerDevice: (farmId: string, body: unknown) =>
    post<{ device: { serial: string }; apiKey: string }>(`/farms/${farmId}/devices`, body),
  rotateKey: (farmId: string, id: string) => post<{ apiKey: string }>(`/farms/${farmId}/devices/${id}/rotate-key`),
  attachDevice: (farmId: string, id: string, body: unknown) => post<unknown>(`/farms/${farmId}/devices/${id}/attachments`, body),
  deviceAttachments: (farmId: string, id: string) =>
    request<import('../types/api').AttachmentHistory[]>(`/farms/${farmId}/devices/${id}/attachments`),
  updateDevicePin: (farmId: string, id: string, body: { installLat: number | null; installLon: number | null; landmarkNote: string | null }) =>
    request<import('../types/api').Attachment>(`/farms/${farmId}/devices/${id}/pin`, {
      method: 'PATCH',
      body: JSON.stringify(body),
    }),
  paddockAlerts: (farmId: string, deviceId: string) =>
    request<import('../types/api').PaddockAlert[]>(`/farms/${farmId}/positions/${deviceId}/paddock-alerts`),
  zoneTelemetryDiagnostics: (farmId: string, zoneId: string) =>
    request<import('../types/api').ZoneTelemetryDiagnostics>(`/farms/${farmId}/zones/${zoneId}/telemetry-diagnostics`),
  retireDevice: (farmId: string, id: string) => post<unknown>(`/farms/${farmId}/devices/${id}/retire`),
  fertBatches: (farmId: string) => request<FertBatch[]>(`/farms/${farmId}/fertilizer/batches`),
  fertCompostAnalysis: (farmId: string, batchId: string) =>
    request<CircularCompostAnalysis>(`/farms/${farmId}/fertilizer/batches/${batchId}/compost-analysis`),
  nutrientCredits: (farmId: string) => request<NutrientCredit[]>(`/farms/${farmId}/fertilizer/nutrient-credits`),
  fertHolds: (farmId: string) => request<BlockHold[]>(`/farms/${farmId}/fertilizer/reservations`),
  nutrientBalances: (farmId: string) => request<BlockBalance[]>(`/farms/${farmId}/fertilizer/nutrient-balances`),
  nutrientEntries: (farmId: string) => request<NutrientEntry[]>(`/farms/${farmId}/fertilizer/nutrient-entries`),
  nutrientAddEntry: (farmId: string, body: unknown, key: string) =>
    post<{ id: string }>(`/farms/${farmId}/fertilizer/nutrient-entries`, body, { 'Idempotency-Key': key }),
  nutrientReconcileFeeds: (farmId: string) =>
    post<import('../types/api').NpkFeedReconcileResult>(`/farms/${farmId}/fertilizer/nutrient-entries/reconcile`),
  nutrientVoid: (farmId: string, id: string) => post<{ id: string }>(`/farms/${farmId}/fertilizer/nutrient-entries/${id}/void`),
  nutrientConfirmEntryPkUnit: (farmId: string, id: string, pkUnit: 'element' | 'oxide') =>
    post<{ id: string }>(`/farms/${farmId}/fertilizer/nutrient-entries/${id}/confirm-pk-unit`, { pkUnit }),
  nutrientConfirmCreditPkUnit: (farmId: string, id: string, pkUnit: 'element' | 'oxide') =>
    post<{ id: string }>(`/farms/${farmId}/fertilizer/nutrient-credits/${id}/confirm-pk-unit`, { pkUnit }),
  soilTests: (farmId: string, zoneId: string) =>
    request<SoilTest[]>(`/farms/${farmId}/zones/${zoneId}/soil-tests`),
  zoneNutrientBalance: (farmId: string, zoneId: string) =>
    request<ZoneNutrientBalance>(`/farms/${farmId}/zones/${zoneId}/nutrient-balance`),
  zoneAgronomy: (farmId: string, zoneId: string) =>
    request<ZoneAgronomy>(`/farms/${farmId}/zones/${zoneId}/agronomy`),
  nutrientPlans: (farmId: string) => request<PlanCoverage[]>(`/farms/${farmId}/fertilizer/nutrient-plans`),
  nutrientCreatePlan: (farmId: string, body: unknown) => post<{ id: string }>(`/farms/${farmId}/fertilizer/nutrient-plans`, body),
  nutrientCancelPlan: (farmId: string, id: string) => post<{ id: string }>(`/farms/${farmId}/fertilizer/nutrient-plans/${id}/cancel`),
  fertPolicy: (farmId: string) => request<FertPolicyOverview>(`/farms/${farmId}/fertilizer/policy`),
  fertSetPolicy: (farmId: string, body: unknown) => post<{ id: string }>(`/farms/${farmId}/fertilizer/policy`, body),
  fertAvailability: (farmId: string) => request<FertAvailability[]>(`/farms/${farmId}/fertilizer/commercial/availability`),
  fertCreateBatch: (farmId: string, body: unknown) => post<{ id: string }>(`/farms/${farmId}/fertilizer/batches`, body),
  fertQaLog: (farmId: string, id: string, body: unknown) => post<unknown>(`/farms/${farmId}/fertilizer/batches/${id}/qa-logs`, body),
  fertDisposition: (farmId: string, id: string, body: unknown) =>
    post<unknown>(`/farms/${farmId}/fertilizer/batches/${id}/disposition`, body),
  fertTransfer: (farmId: string, body: unknown, key: string) =>
    post<{ totalCost: number; estimatedNKg: number; estimatedPKg: number; estimatedKKg: number }>(
      `/farms/${farmId}/fertilizer/internal-transfers`, body, { 'Idempotency-Key': key }),
  fertCreateSku: (farmId: string, body: unknown) => post<{ id: string }>(`/farms/${farmId}/fertilizer/skus`, body),
  fertPack: (farmId: string, body: unknown) =>
    post<{ bulkConsumed: number; lossQuantity: number; unitCostPerPack: number }>(`/farms/${farmId}/fertilizer/packing-runs`, body),
  fertReserve: (farmId: string, body: unknown) =>
    post<{ id: string; landedUnitCost: number | null }>(`/farms/${farmId}/fertilizer/reservations`, body),
  fertRelease: (farmId: string, id: string) => post<unknown>(`/farms/${farmId}/fertilizer/reservations/${id}/release`),
  fertDispatch: (farmId: string, reservationId: string, body: unknown, key: string) =>
    post<FertDispatch>(`/farms/${farmId}/fertilizer/reservations/${reservationId}/dispatch`, body, { 'Idempotency-Key': key }),
  fertDispatches: (farmId: string) =>
    request<FertDispatch[]>(`/farms/${farmId}/fertilizer/dispatches`),
  auditLog: (farmId: string, params: { from?: string; to?: string; actorId?: string; entityType?: string; action?: string; limit?: number; offset?: number } = {}) => {
    const q = new URLSearchParams()
    if (params.from) q.set('from', params.from)
    if (params.to) q.set('to', params.to)
    if (params.actorId) q.set('actorId', params.actorId)
    if (params.entityType) q.set('entityType', params.entityType)
    if (params.action) q.set('action', params.action)
    if (params.limit != null) q.set('limit', String(params.limit))
    if (params.offset != null) q.set('offset', String(params.offset))
    const qs = q.toString()
    return request<AuditLogPage>(`/farms/${farmId}/audit-log` + (qs ? `?${qs}` : ''))
  },
  complianceConflicts: (farmId: string, params: { type?: string; status?: string; from?: string; to?: string; limit?: number; offset?: number } = {}) => {
    const q = new URLSearchParams()
    if (params.type) q.set('type', params.type)
    if (params.status) q.set('status', params.status)
    if (params.from) q.set('from', params.from)
    if (params.to) q.set('to', params.to)
    if (params.limit != null) q.set('limit', String(params.limit))
    if (params.offset != null) q.set('offset', String(params.offset))
    const qs = q.toString()
    return request<ComplianceConflictsResponse>(`/farms/${farmId}/compliance/conflicts` + (qs ? `?${qs}` : ''))
  },
  outboxEvents: (farmId: string, params: { status?: string; eventType?: string; limit?: number; offset?: number } = {}) => {
    const q = new URLSearchParams()
    if (params.status) q.set('status', params.status)
    if (params.eventType) q.set('eventType', params.eventType)
    if (params.limit != null) q.set('limit', String(params.limit))
    if (params.offset != null) q.set('offset', String(params.offset))
    const qs = q.toString()
    return request<OutboxPage>(`/farms/${farmId}/admin/outbox` + (qs ? `?${qs}` : ''))
  },
  retryOutboxEvent: (farmId: string, eventId: string, idempotencyKey?: string) =>
    post<OutboxEvent>(
      `/farms/${farmId}/admin/outbox/${eventId}/retry`,
      {},
      { 'Idempotency-Key': idempotencyKey ?? crypto.randomUUID() },
    ),
  zoneDiagnostics: (farmId: string, zoneId: string) =>
    request<ZoneDiagnostics>(`/farms/${farmId}/zones/${zoneId}/diagnostics`),
  manureLots: (farmId: string, available: boolean) =>
    request<ManureLot[]>(`/farms/${farmId}/manure/lots?available=${available}`),
  manureCollect: (farmId: string, body: unknown) => post<{ id: string }>(`/farms/${farmId}/manure/lots`, body),
  manureRelease: (farmId: string, id: string, body: unknown) => post<unknown>(`/farms/${farmId}/manure/lots/${id}/release`, body),
  manureVoid: (farmId: string, id: string, body: unknown) => post<unknown>(`/farms/${farmId}/manure/lots/${id}/void`, body),
  manureDiscard: (farmId: string, id: string, body: unknown) =>
    post<{ onHand: number }>(`/farms/${farmId}/manure/lots/${id}/discard`, body),
  spreadManure: (farmId: string, id: string, body: unknown) =>
    post<ManureSpread>(`/farms/${farmId}/manure/lots/${id}/spread`, body),
  biogasRates: (farmId: string) => request<BiogasRate[]>(`/farms/${farmId}/biogas/rates`),
  addBiogasRate: (farmId: string, body: unknown) => post<{ id: string }>(`/farms/${farmId}/biogas/rates`, body),
  biogasValuation: (farmId: string, from: string, to: string) =>
    request<BiogasValuation>(`/farms/${farmId}/biogas/valuation?from=${from}&to=${to}`),
  digesters: (farmId: string) => request<Digester[]>(`/farms/${farmId}/biogas/digesters`),
  createDigester: (farmId: string, body: unknown) => post<{ id: string }>(`/farms/${farmId}/biogas/digesters`, body),
  retireDigester: (farmId: string, id: string, body: unknown) => post<unknown>(`/farms/${farmId}/biogas/digesters/${id}/retire`, body),
  feedDigester: (farmId: string, id: string, body: unknown) =>
    post<{ onHand: number }>(`/farms/${farmId}/biogas/digesters/${id}/feeds`, body),
  takeDigestate: (farmId: string, id: string, body: unknown) =>
    post<{ id: string }>(`/farms/${farmId}/biogas/digesters/${id}/digestate`, body),
  logGas: (farmId: string, id: string, body: unknown) => post<{ id: string }>(`/farms/${farmId}/biogas/digesters/${id}/logs`, body),
  gasLogs: (farmId: string, id: string, from: string, to: string) =>
    request<GasLog[]>(`/farms/${farmId}/biogas/digesters/${id}/logs?from=${from}&to=${to}`),
  voidGasLog: (farmId: string, id: string, body: unknown) => post<unknown>(`/farms/${farmId}/biogas/logs/${id}/void`, body),
  biogasSummary: (farmId: string, id: string, from: string, to: string) =>
    request<BiogasSummary>(`/farms/${farmId}/biogas/digesters/${id}/summary?from=${from}&to=${to}`),
  invStock: (farmId: string) => request<InvStock[]>(`/farms/${farmId}/inventory/stock`),
  invLowStock: (farmId: string) => request<InvStock[]>(`/farms/${farmId}/inventory/low-stock`),
  invItems: (farmId: string) => request<InvItem[]>(`/farms/${farmId}/inventory/items`),
  invUpdateItemThreshold: (farmId: string, itemId: string, reorderThreshold: number | null) =>
    request<InvItem>(`/farms/${farmId}/inventory/items/${itemId}`, {
      method: 'PATCH',
      body: JSON.stringify({
        reorderThreshold,
        clearReorderThreshold: reorderThreshold === null,
      }),
    }),
  invWarehouses: (farmId: string) => request<InvWarehouse[]>(`/farms/${farmId}/inventory/warehouses`),
  invBins: (farmId: string) => request<InvBin[]>(`/farms/${farmId}/inventory/bins`),
  invLots: (farmId: string, itemId: string) => request<InvLot[]>(`/farms/${farmId}/inventory/items/${itemId}/lots`),
  invHoldLot: (farmId: string, lotId: string, reason: string) =>
    post<InvLot>(`/farms/${farmId}/inventory/lots/${lotId}/hold`, { reason }),
  invReleaseLot: (farmId: string, lotId: string, reason: string) =>
    post<InvLot>(`/farms/${farmId}/inventory/lots/${lotId}/release`, { reason }),
  invReservations: (farmId: string) => request<InvReservation[]>(`/farms/${farmId}/inventory/reservations`),
  invMovements: (farmId: string, query: MovementQuery = {}, offset = 0, limit = 200) =>
    request<InvMovement[]>(`/farms/${farmId}/inventory/movements?${buildMovementParams(query, offset, limit)}`),
  invBinStock: (farmId: string) => request<InvBinStock[]>(`/farms/${farmId}/inventory/bin-stock`),
  invCostSummary: (farmId: string, from: string, to: string) =>
    request<InvCostSummary>(`/farms/${farmId}/inventory/cost-summary?from=${from}&to=${to}`),
  invMrpForecast: (farmId: string, horizonDays = 90) =>
    request<MrpForecast>(`/farms/${farmId}/inventory/mrp-forecast?horizonDays=${horizonDays}`),
  invNutrientItemMappings: (farmId: string) =>
    request<NutrientItemMappingsResponse>(`/farms/${farmId}/inventory/nutrient-item-mappings`),
  invSetNutrientItemMapping: (
    farmId: string,
    nutrientCode: 'N' | 'P' | 'K',
    body: { invItemId: string; sackWeightKg: number | null },
    idempotencyKey?: string,
  ) =>
    request<NutrientItemMappingsResponse>(
      `/farms/${farmId}/inventory/nutrient-item-mappings/${nutrientCode}`,
      {
        method: 'PUT',
        body: JSON.stringify(body),
        headers: idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined,
      },
    ),
  invDeleteNutrientItemMapping: (
    farmId: string,
    nutrientCode: 'N' | 'P' | 'K',
    idempotencyKey?: string,
  ) =>
    request<NutrientItemMappingsResponse>(
      `/farms/${farmId}/inventory/nutrient-item-mappings/${nutrientCode}`,
      {
        method: 'DELETE',
        headers: idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined,
      },
    ),
  aquaProfiles: (farmId: string) => request<AquaProfile[]>(`/farms/${farmId}/aquaculture/aqua-profiles`),
  aquaProfileVersions: (farmId: string, profileId: string) =>
    request<AquaProfile[]>(`/farms/${farmId}/aquaculture/aqua-profiles/${profileId}/versions`),
  copyAquaProfile: (farmId: string, profileId: string) =>
    post<AquaProfile>(`/farms/${farmId}/aquaculture/aqua-profiles/${profileId}/copy`, {}),
  addAquaProfileVersion: (farmId: string, profileId: string, body: unknown) =>
    post<AquaProfile>(`/farms/${farmId}/aquaculture/aqua-profiles/${profileId}/versions`, body),
  moveAquaCohortProfile: (farmId: string, cohortId: string, profileVersionId: string, reason: string) =>
    request<AquaCohort>(`/farms/${farmId}/aquaculture/cohorts/${cohortId}/profile-version`, {
      method: 'PATCH',
      body: JSON.stringify({ profileVersionId, reason }),
    }),
  waterUnits: (farmId: string) => request<WaterUnit[]>(`/farms/${farmId}/aquaculture/water-units`),
  createWaterUnit: (farmId: string, body: unknown) => post<WaterUnit>(`/farms/${farmId}/aquaculture/water-units`, body),
  setAquaPlannedHarvest: (farmId: string, cohortId: string, plannedHarvestOn: string | null) =>
    request<AquaCohort>(`/farms/${farmId}/aquaculture/cohorts/${cohortId}/planned-harvest`, { method: 'PATCH', body: JSON.stringify({ plannedHarvestOn }) }),
  zoneLayers: (farmId: string, zoneId: string) =>
    request<ZoneLayer[]>(`/farms/${farmId}/zones/${zoneId}/layers`),
  plantZoneLayer: (
    farmId: string,
    zoneId: string,
    body: { stratum: string; cropProfileVersionId: string; startDate: string; stage?: string },
    key: string,
  ) => post<ZoneLayer>(`/farms/${farmId}/zones/${zoneId}/layers`, body, { 'Idempotency-Key': key }),
  aquaCohorts: (farmId: string) => request<AquaCohort[]>(`/farms/${farmId}/aquaculture/cohorts`),
  createAquaCohort: (farmId: string, body: unknown) => post<AquaCohort>(`/farms/${farmId}/aquaculture/cohorts`, body),
  setAquaCohortStatus: (farmId: string, cohortId: string, status: string) =>
    request<AquaCohort>(`/farms/${farmId}/aquaculture/cohorts/${cohortId}/status`, { method: 'PATCH', body: JSON.stringify({ status }) }),
  waterReadings: (farmId: string, unitId: string) =>
    request<WaterReading[]>(`/farms/${farmId}/aquaculture/water-units/${unitId}/water-quality`),
  addWaterReading: (farmId: string, unitId: string, body: unknown, key: string) =>
    post<WaterReading>(`/farms/${farmId}/aquaculture/water-units/${unitId}/water-quality`, body, { 'Idempotency-Key': key }),
  pondPrepLogs: (farmId: string, unitId: string) =>
    request<PondPrepLog[]>(`/farms/${farmId}/aquaculture/water-units/${unitId}/prep-logs`),
  addPondPrepLog: (farmId: string, unitId: string, body: PondPrepLogRequest, key: string) =>
    post<PondPrepLog>(`/farms/${farmId}/aquaculture/water-units/${unitId}/prep-logs`, body, { 'Idempotency-Key': key }),
  aquaHealthVisits: (farmId: string, unitId: string) =>
    request<AquaHealthVisit[]>(`/farms/${farmId}/aquaculture/water-units/${unitId}/health-visits`),
  addAquaHealthVisit: (farmId: string, unitId: string, body: AquaHealthVisitRequest, key: string) =>
    post<AquaHealthVisit>(`/farms/${farmId}/aquaculture/water-units/${unitId}/health-visits`, body, { 'Idempotency-Key': key }),
  cohortEvents: (farmId: string, cohortId: string) =>
    request<CohortEvent[]>(`/farms/${farmId}/aquaculture/cohorts/${cohortId}/events`),
  aquaCohortPerformance: (farmId: string, cohortId: string) =>
    request<import('../types/api').CohortPerformance>(`/farms/${farmId}/aquaculture/cohorts/${cohortId}/performance`),
  cycleHistory: (farmId: string, profileKind: 'crop' | 'species' | 'aqua', profileId: string) =>
    request<import('../types/api').CycleHistoryRow[]>(
      `/farms/${farmId}/cycle-history?profileKind=${profileKind}&profileId=${profileId}`),
  cropBatches: (farmId: string, zoneId: string) =>
    request<import('../types/api').CropBatchRow[]>(`/farms/${farmId}/crop-batches?zoneId=${zoneId}`),
  closeCropBatch: (farmId: string, batchId: string, lastDay: string, key: string) =>
    post<{ batchId: string; lastDay: string }>(`/farms/${farmId}/crop-batches/${batchId}/close`, { lastDay },
      { 'Idempotency-Key': key }),
  closeAnimalGroup: (farmId: string, groupId: string,
    body: { closedOn: string; placedOn: string | null; soldWeightKg: number | null }, key: string) =>
    post<{ groupId: string; closedOn: string }>(`/farms/${farmId}/animal-groups/${groupId}/close`, body,
      { 'Idempotency-Key': key }),
  cycleTargets: (farmId: string, type: import('../types/api').CycleType, subjectId: string) =>
    request<import('../types/api').CycleTargetsState>(`/farms/${farmId}/cycles/${type}/${subjectId}/targets`),
  saveCycleTargets: (farmId: string, type: import('../types/api').CycleType, subjectId: string,
    body: import('../types/api').CycleTargets) =>
    request<import('../types/api').CycleTargetsState>(`/farms/${farmId}/cycles/${type}/${subjectId}/targets`,
      { method: 'PUT', body: JSON.stringify(body) }),
  cycleScorecards: (farmId: string, type: import('../types/api').CycleType, subjectId: string) =>
    request<import('../types/api').CycleScorecard[]>(`/farms/${farmId}/cycles/${type}/${subjectId}/scorecards`),
  reviseCycleScorecard: (farmId: string, type: import('../types/api').CycleType, subjectId: string,
    reason: string | null, key: string) =>
    post<import('../types/api').CycleScorecard>(`/farms/${farmId}/cycles/${type}/${subjectId}/scorecards`,
      { reason }, { 'Idempotency-Key': key }),
  aquaCohortGrowth: (farmId: string, cohortId: string) =>
    request<import('../types/api').AquaGrowth>(`/farms/${farmId}/aquaculture/cohorts/${cohortId}/growth`),
  addCohortEvent: (farmId: string, cohortId: string, body: unknown, key: string) =>
    post<CohortEvent>(`/farms/${farmId}/aquaculture/cohorts/${cohortId}/events`, body, { 'Idempotency-Key': key }),
  aquaUnsettledFeedings: (farmId: string) =>
    request<AquaUnsettledFeedingsResponse>(`/farms/${farmId}/aquaculture/feedings/unsettled`),
  settleAquaFeeding: (farmId: string, eventId: string, body: unknown, key: string) =>
    post<AquaSettleResult>(`/farms/${farmId}/aquaculture/feedings/${eventId}/settle`, body, { 'Idempotency-Key': key }),
  transfers: (farmId: string, params: { from?: string; to?: string; kind?: string } = {}) => {
    const q = new URLSearchParams()
    if (params.from) q.set('from', params.from)
    if (params.to) q.set('to', params.to)
    if (params.kind) q.set('kind', params.kind)
    const suffix = q.toString() ? `?${q}` : ''
    return request<InternalTransfer[]>(`/farms/${farmId}/transfers${suffix}`)
  },
  createTransfer: (farmId: string, body: unknown, key: string) =>
    post<InternalTransfer>(`/farms/${farmId}/transfers`, body, { 'Idempotency-Key': key }),
  transferSummary: (farmId: string, from: string, to: string) =>
    request<TransferSummary>(`/farms/${farmId}/transfers/summary?from=${from}&to=${to}`),
  pestScouting: (farmId: string, params: { from?: string; to?: string; zoneId?: string; category?: string; severity?: string } = {}) => {
    const q = new URLSearchParams()
    if (params.from) q.set('from', params.from)
    if (params.to) q.set('to', params.to)
    if (params.zoneId) q.set('zoneId', params.zoneId)
    if (params.category) q.set('category', params.category)
    if (params.severity) q.set('severity', params.severity)
    const suffix = q.toString() ? `?${q}` : ''
    return request<PestScoutingRecord[]>(`/farms/${farmId}/health/scouting${suffix}`)
  },
  recordPestScouting: (farmId: string, body: unknown, key: string) =>
    post<PestScoutingRecord>(`/farms/${farmId}/health/scouting`, body, { 'Idempotency-Key': key }),
  vetVisits: (farmId: string, params: { from?: string; to?: string; groupId?: string } = {}) => {
    const q = new URLSearchParams()
    if (params.from) q.set('from', params.from)
    if (params.to) q.set('to', params.to)
    if (params.groupId) q.set('groupId', params.groupId)
    const suffix = q.toString() ? `?${q}` : ''
    return request<VetVisit[]>(`/farms/${farmId}/health/vet-visits${suffix}`)
  },
  vetFollowUps: (farmId: string) => request<VetFollowUp[]>(`/farms/${farmId}/health/vet-follow-ups`),
  closeVetFollowUp: (farmId: string, visitId: string, body: unknown, key: string) =>
    post<unknown>(`/farms/${farmId}/health/vet-follow-ups/${visitId}/complete`, body, { 'Idempotency-Key': key }),
  recordVetVisit: (farmId: string, body: unknown, key: string) =>
    post<VetVisit>(`/farms/${farmId}/health/vet-visits`, body, { 'Idempotency-Key': key }),
  gateLogs: (farmId: string, params: {
    category?: string; vehiclePlate?: string; from?: string; to?: string; limit?: number; offset?: number
  } = {}) => {
    const q = new URLSearchParams()
    if (params.category) q.set('category', params.category)
    if (params.vehiclePlate) q.set('vehiclePlate', params.vehiclePlate)
    if (params.from) q.set('from', params.from)
    if (params.to) q.set('to', params.to)
    if (params.limit) q.set('limit', String(params.limit))
    if (params.offset) q.set('offset', String(params.offset))
    const suffix = q.toString() ? `?${q}` : ''
    return request<import('../types/api').PageResponse<import('../types/api').GateLog>>(`/farms/${farmId}/health/gate-logs${suffix}`)
  },
  gateCheckIn: (farmId: string, body: unknown, key: string) =>
    post<import('../types/api').GateLog>(`/farms/${farmId}/health/gate-logs`, body, { 'Idempotency-Key': key }),
  gateCheckOut: (farmId: string, logId: string, body: unknown, key: string) =>
    post<import('../types/api').GateLog>(`/farms/${farmId}/health/gate-logs/${logId}/check-out`, body, { 'Idempotency-Key': key }),
  healthAuditPack: (farmId: string, from: string, to: string) =>
    request<AuditEvidencePack>(`/farms/${farmId}/health/audit-pack?from=${from}&to=${to}`),
  careCases: (farmId: string, params: { status?: string; animalId?: string; groupId?: string } = {}) => {
    const q = new URLSearchParams()
    if (params.status) q.set('status', params.status)
    if (params.animalId) q.set('animalId', params.animalId)
    if (params.groupId) q.set('groupId', params.groupId)
    const suffix = q.toString() ? `?${q}` : ''
    return request<import('../types/api').CareCase[]>(`/farms/${farmId}/health/care-cases${suffix}`)
  },
  createCareCase: (farmId: string, body: unknown, key: string) =>
    post<import('../types/api').CareCase>(`/farms/${farmId}/health/care-cases`, body, { 'Idempotency-Key': key }),
  appendCareCaseEvent: (farmId: string, caseId: string, body: unknown, key: string) =>
    post<import('../types/api').CareCase>(`/farms/${farmId}/health/care-cases/${caseId}/events`, body, { 'Idempotency-Key': key }),
  plantationStands: (farmId: string) => request<PlantationStand[]>(`/farms/${farmId}/plantation/stands`),
  createPlantationStand: (farmId: string, body: unknown, key: string) =>
    post<PlantationStand>(`/farms/${farmId}/plantation/stands`, body, { 'Idempotency-Key': key }),
  recordPalmCount: (farmId: string, standId: string, body: unknown, key: string) =>
    post<PlantationStand>(`/farms/${farmId}/plantation/stands/${standId}/counts`, body, { 'Idempotency-Key': key }),
  nurseryBatches: (farmId: string) => request<NurseryBatch[]>(`/farms/${farmId}/plantation/nursery/batches`),
  createNurseryBatch: (farmId: string, body: unknown, key: string) =>
    post<NurseryBatch>(`/farms/${farmId}/plantation/nursery/batches`, body, { 'Idempotency-Key': key }),
  recordNurseryMovement: (farmId: string, batchId: string, body: unknown, key: string) =>
    post<NurseryBatch>(`/farms/${farmId}/plantation/nursery/batches/${batchId}/movements`, body, { 'Idempotency-Key': key }),
  replantingPlans: (farmId: string) => request<ReplantingPlan[]>(`/farms/${farmId}/plantation/replanting-plans`),
  createReplantingPlan: (farmId: string, body: unknown, key: string) =>
    post<ReplantingPlan>(`/farms/${farmId}/plantation/replanting-plans`, body, { 'Idempotency-Key': key }),
  updateReplantingPlan: (farmId: string, planId: string, body: unknown) =>
    request<ReplantingPlan>(`/farms/${farmId}/plantation/replanting-plans/${planId}`, { method: 'PATCH', body: JSON.stringify(body) }),
  plantationSummary: (farmId: string) => request<PlantationSummary>(`/farms/${farmId}/plantation/summary`),
  harvestPlan: (farmId: string, asOf?: string) => {
    const q = asOf ? `?asOf=${encodeURIComponent(asOf)}` : ''
    return request<HarvestPlan>(`/farms/${farmId}/plantation/harvest-plan${q}`)
  },
  // one literal path per write, so ContractTest can match each against the backend
  invPost: (farmId: string, action: Action, body: unknown, key: string) => ({
    receipts: () => post<unknown>(`/farms/${farmId}/inventory/receipts`, body, { 'Idempotency-Key': key }),
    issues: () => post<unknown>(`/farms/${farmId}/inventory/issues`, body, { 'Idempotency-Key': key }),
    reservations: () => post<unknown>(`/farms/${farmId}/inventory/reservations`, body, { 'Idempotency-Key': key }),
    transfers: () => post<unknown>(`/farms/${farmId}/inventory/transfers`, body, { 'Idempotency-Key': key }),
    adjustments: () => post<unknown>(`/farms/${farmId}/inventory/adjustments`, body, { 'Idempotency-Key': key }),
    items: () => post<unknown>(`/farms/${farmId}/inventory/items`, body),
    warehouses: () => post<unknown>(`/farms/${farmId}/inventory/warehouses`, body),
    bins: () => post<unknown>(`/farms/${farmId}/inventory/bins`, body),
  })[action](),
  invRelease: (farmId: string, id: string) => post<unknown>(`/farms/${farmId}/inventory/reservations/${id}/release`),
  /** Rows that can get a QR label; zones come from the workspace list. */
  labelRows: (farmId: string, type: 'group' | 'pen' | 'equipment' | 'work_order') => ({
    group: () => request<LabelRow[]>(`/farms/${farmId}/animal-groups`),
    pen: () => request<LabelRow[]>(`/farms/${farmId}/pens`),
    equipment: () => request<LabelRow[]>(`/farms/${farmId}/equipment`),
    work_order: (): Promise<LabelRow[]> => api.workOrders(farmId),
  })[type](),
  tanks: (farmId: string) => request<Tank[]>(`/farms/${farmId}/tanks`),
  coldRooms: (farmId: string) => request<ColdRoom[]>(`/farms/${farmId}/cold-rooms`),
  pumps: (farmId: string) => request<Pump[]>(`/farms/${farmId}/pumps`),
  pens: (farmId: string) => request<Pen[]>(`/farms/${farmId}/pens`),
  createPen: (farmId: string, body: unknown) => post<{ id: string }>(`/farms/${farmId}/pens`, body),
  animalGroups: (farmId: string) => request<AnimalGroup[]>(`/farms/${farmId}/animal-groups`),
  setGroupPlacement: (farmId: string, groupId: string, body: { placedOn: string | null; placedAgeDays: number | null }) =>
    request<AnimalGroup>(`/farms/${farmId}/livestock/groups/${groupId}/placement`, { method: 'PATCH', body: JSON.stringify(body) }),
  createGroup: (farmId: string, body: unknown) => post<{ id: string }>(`/farms/${farmId}/animal-groups`, body),
  updateGroupDates: (farmId: string, groupId: string, body: { placedOn: string | null; hatchSetOn: string | null }) =>
    patch(`/farms/${farmId}/animal-groups/${groupId}/dates`, body),
  groupAnalytics: (farmId: string) => request<GroupAnalytics[]>(`/farms/${farmId}/animal-groups/analytics`),
  feedNutrients: (farmId: string) =>
    request<import('../types/api').FeedNutrientSpec[]>(`/farms/${farmId}/inventory/feed-nutrients`),
  addFeedNutrient: (farmId: string, body: import('../types/api').FeedNutrientSpecRequest, key: string) =>
    post<import('../types/api').FeedNutrientSpec>(`/farms/${farmId}/inventory/feed-nutrients`, body, { 'Idempotency-Key': key }),
  feedMillRuns: (farmId: string) =>
    request<import('../types/api').FeedMillRun[]>(`/farms/${farmId}/livestock/feed-mill/runs`),
  mixFeed: (farmId: string, body: import('../types/api').FeedMillMixRequest, key: string) =>
    post<import('../types/api').FeedMillRun>(`/farms/${farmId}/livestock/feed-mill/mix`, body, { 'Idempotency-Key': key }),
  setPenArea: (farmId: string, penId: string, body: { areaM2: number }) => patch(`/farms/${farmId}/pens/${penId}`, body),
  livestockAnimals: async (farmId: string) => {
    const page = 200
    const byId = new Map<string, LivestockAnimal>()
    for (let offset = 0; offset < 50 * page; offset += page) {
      const data = await request<PageResponse<LivestockAnimal> | LivestockAnimal[]>(
        `/farms/${farmId}/livestock/animals?paged=true&limit=${page}&offset=${offset}`,
      )
      const parsed = toPage(data, page, offset)
      const before = byId.size
      for (const row of parsed.items) byId.set(row.id, row)
      if (!parsed.hasMore || parsed.items.length < page || byId.size === before) return [...byId.values()]
    }
    return [...byId.values()]
  },
  livestockAnimalsPage: async (farmId: string, groupId?: string, limit = 25, offset = 0) => {
    const params = new URLSearchParams({ paged: 'true', limit: String(limit), offset: String(offset) })
    if (groupId) params.set('groupId', groupId)
    const data = await request<PageResponse<LivestockAnimal> | LivestockAnimal[]>(`/farms/${farmId}/livestock/animals?${params.toString()}`)
    return toPage(data, limit, offset)
  },
  registerLivestockAnimal: (farmId: string, body: unknown) =>
    post<{ id: string }>(`/farms/${farmId}/livestock/animals`, body),
  recordLivestockHeadEvent: (farmId: string, body: unknown, key?: string) =>
    post<{ id: string }>(`/farms/${farmId}/livestock/head-events`, body, key ? { 'Idempotency-Key': key } : undefined),
  recordLivestockBirth: (farmId: string, body: unknown, key?: string) =>
    post<{ id: string }>(`/farms/${farmId}/livestock/births`, body, key ? { 'Idempotency-Key': key } : undefined),
  vaccinationDue: (farmId: string) => request<VaccinationDue>(`/farms/${farmId}/livestock/vaccinations/due`),
  vaccinationDemandForecast: (farmId: string, days = 30) =>
    request<VaccinationDemandForecast>(`/farms/${farmId}/livestock/vaccinations/demand-forecast?days=${days}`),
  vaccinations: (farmId: string, groupId: string) =>
    request<Vaccination[]>(`/farms/${farmId}/livestock/vaccinations?groupId=${encodeURIComponent(groupId)}`),
  unnamedShots: (farmId: string) => request<UnnamedShot[]>(`/farms/${farmId}/livestock/vaccinations/unnamed`),
  recordVaccination: (farmId: string, body: VaccinationRequest) =>
    post<Vaccination>(`/farms/${farmId}/livestock/vaccinations`, body),
  nameOldShot: (farmId: string, eventId: string, body: NameShotRequest) =>
    post<Vaccination>(`/farms/${farmId}/livestock/vaccinations/unnamed/${eventId}`, body),
  voidVaccination: (farmId: string, id: string, reason: string) =>
    post<Vaccination>(`/farms/${farmId}/livestock/vaccinations/${id}/void`, { reason }),
  postponeVaccination: (farmId: string, body: PostponeVaccinationRequest) =>
    post<{ id: string }>(`/farms/${farmId}/livestock/vaccinations/postpone`, body),
  vaccineSchedules: (farmId: string) => request<VaccineSchedule[]>(`/farms/${farmId}/livestock/vaccine-schedules`),
  saveVaccineSchedule: (farmId: string, body: VaccineScheduleRequest) =>
    post<VaccineSchedule>(`/farms/${farmId}/livestock/vaccine-schedules`, body),
  trips: (farmId: string, all = false) =>
    request<import('../types/api').TripSummary[]>(`/farms/${farmId}/livestock/trips${all ? '?all=true' : ''}`),
  trip: (farmId: string, id: string, on?: string) =>
    request<import('../types/api').Trip>(
      `/farms/${farmId}/livestock/trips/${id}` + (on ? `?on=${encodeURIComponent(on)}` : ''),
    ),
  tripDestinations: (farmId: string) =>
    request<import('../types/api').TripDestinationFarm[]>(`/farms/${farmId}/livestock/trips/destinations`),
  arrivingTrips: (farmId: string) =>
    request<import('../types/api').Trip[]>(`/farms/${farmId}/livestock/trips/arriving`),
  createTrip: (farmId: string, body: import('../types/api').TripRequest) =>
    post<import('../types/api').Trip>(`/farms/${farmId}/livestock/trips`, body),
  updateTrip: (farmId: string, id: string, body: import('../types/api').TripRequest) =>
    request<import('../types/api').Trip>(`/farms/${farmId}/livestock/trips/${id}`, { method: 'PUT', body: JSON.stringify(body) }),
  cancelTrip: (farmId: string, id: string) =>
    post<import('../types/api').Trip>(`/farms/${farmId}/livestock/trips/${id}/cancel`, {}),
  addTripPaper: (farmId: string, id: string, body: import('../types/api').TripPaperRequest) =>
    post<import('../types/api').TripPaper>(`/farms/${farmId}/livestock/trips/${id}/papers`, body),
  deleteTripPaper: (farmId: string, id: string, paperId: string) =>
    request<void>(`/farms/${farmId}/livestock/trips/${id}/papers/${paperId}`, { method: 'DELETE' }),
  leaveTrip: (farmId: string, id: string, body: import('../types/api').TripLeaveRequest, key: string) =>
    post<import('../types/api').Trip>(`/farms/${farmId}/livestock/trips/${id}/leave`, body, { 'Idempotency-Key': key }),
  closeTrip: (farmId: string, id: string, on: string, key: string) =>
    post<import('../types/api').Trip>(`/farms/${farmId}/livestock/trips/${id}/close`, { on }, { 'Idempotency-Key': key }),
  tripCameBack: (farmId: string, id: string, body: import('../types/api').TripCameBackRequest, key: string) =>
    post<import('../types/api').Trip>(`/farms/${farmId}/livestock/trips/${id}/came-back`, body, { 'Idempotency-Key': key }),
  arriveTrip: (farmId: string, id: string, body: import('../types/api').TripArriveRequest, key: string) =>
    post<import('../types/api').Trip>(`/farms/${farmId}/livestock/trips/${id}/arrive`, body, { 'Idempotency-Key': key }),
  livestockBlocks: (farmId: string) => request<LivestockBlock[]>(`/farms/${farmId}/livestock/blocks`),
  breedingCalendar: (farmId: string) => request<BreedingEvent[]>(`/farms/${farmId}/livestock/breeding-calendar`),
  livestockMatings: (farmId: string) => request<LivestockMating[]>(`/farms/${farmId}/livestock/matings`),
  linkMatingBirth: (farmId: string, matingId: string, birthEventId: string) =>
    post<{ id: string }>(`/farms/${farmId}/livestock/matings/${matingId}/link-birth`, { birthEventId }),
  recordLivestockMating: (farmId: string, body: unknown) =>
    post<{ id: string }>(`/farms/${farmId}/livestock/matings`, body),
  recordPregnancyCheck: (farmId: string, body: unknown, key?: string) =>
    post<{ id: string }>(`/farms/${farmId}/livestock/pregnancy-checks`, body, key ? { 'Idempotency-Key': key } : undefined),
  recordLivestockWeighing: (farmId: string, body: unknown) =>
    post<{ id: string }>(`/farms/${farmId}/livestock/weighings`, body),
  planLivestockRation: (farmId: string, body: unknown) =>
    post<{ id: string }>(`/farms/${farmId}/livestock/rations`, body),
  livestockProfiles: (farmId: string) =>
    request<SpeciesProfileOption[]>(`/farms/${farmId}/livestock/profiles`),
  herdProfileHistory: (farmId: string, groupId: string) =>
    request<HerdProfileAssignment[]>(`/farms/${farmId}/livestock/groups/${groupId}/profile`),
  assignHerdProfile: (farmId: string, groupId: string, body: { speciesProfileVersionId: string; effectiveFrom: string }) =>
    post<HerdProfileAssignment>(`/farms/${farmId}/livestock/groups/${groupId}/profile`, body),
  recordLivestockFeeding: (farmId: string, body: unknown, key?: string) =>
    post<FeedingResult>(`/farms/${farmId}/livestock/feedings`, body, key ? { 'Idempotency-Key': key } : undefined),
  unsettledFeedings: (farmId: string) =>
    request<UnsettledFeedingsResponse>(`/farms/${farmId}/livestock/feedings/unsettled`),
  settleFeeding: (farmId: string, eventId: string, body: unknown, key: string) =>
    post<FeedingResult>(`/farms/${farmId}/livestock/feedings/${eventId}/settle`, body, { 'Idempotency-Key': key }),
  livestockGrazing: (farmId: string) => request<LivestockGrazing[]>(`/farms/${farmId}/livestock/grazing`),
  enterLivestockGrazing: (farmId: string, body: unknown) =>
    post<{ id: string }>(`/farms/${farmId}/livestock/grazing`, body),
  exitLivestockGrazing: (farmId: string, id: string, exitedOn: string, residualForageKgDmHa?: number | null) =>
    post<LivestockGrazing>(`/farms/${farmId}/livestock/grazing/${id}/exit`, { exitedOn, residualForageKgDmHa: residualForageKgDmHa ?? null }),
  productionCurve: (farmId: string, groupId: string, product: 'milk' | 'egg' = 'milk', days = 14) =>
    request<ProductionCurve>(`/farms/${farmId}/livestock/groups/${groupId}/production-curve?product=${product}&days=${days}`),
  salePlan: (farmId: string, groupId: string, targetWeightKg: number) =>
    request<TargetWeightPlan>(`/farms/${farmId}/livestock/groups/${groupId}/sale-plan?targetWeightKg=${encodeURIComponent(String(targetWeightKg))}`),
  paddockRest: (farmId: string) => request<PaddockRest[]>(`/farms/${farmId}/livestock/paddock-rest`),
  forageBudget: (farmId: string) => request<import('../types/api').ForageBudget[]>(`/farms/${farmId}/forage/budget`),
  forageMeasurements: (farmId: string, blockId?: string) => {
    const qs = blockId ? `?blockId=${encodeURIComponent(blockId)}` : ''
    return request<import('../types/api').ForageMeasurement[]>(`/farms/${farmId}/forage/measurements` + qs)
  },
  harvestWriteOffs: (farmId: string) =>
    request<import('../types/api').HarvestWriteOff[]>(`/farms/${farmId}/harvest/write-offs`),
  recordForage: (farmId: string, body: unknown, key: string) =>
    post<unknown>(`/farms/${farmId}/forage/measurements`, body, { 'Idempotency-Key': key }),
  setForageNeed: (farmId: string, body: unknown, key: string) =>
    post<unknown>(`/farms/${farmId}/forage/needs`, body, { 'Idempotency-Key': key }),
  setMinResidual: (farmId: string, blockId: string, body: unknown, key: string) =>
    request<unknown>(`/farms/${farmId}/forage/paddocks/${blockId}/min-residual`,
      { method: 'PUT', body: JSON.stringify(body), headers: { 'Idempotency-Key': key } }),
  qurbanPlans: (farmId: string) => request<QurbanPlan[]>(`/farms/${farmId}/livestock/qurban/plans`),
  createQurbanPlan: (farmId: string, body: unknown) => post<QurbanPlan>(`/farms/${farmId}/livestock/qurban/plans`, body),
  reserveQurban: (farmId: string, body: unknown) => post<QurbanReservation>(`/farms/${farmId}/livestock/qurban/reservations`, body),
  cancelQurban: (farmId: string, id: string) =>
    post<QurbanReservation>(`/farms/${farmId}/livestock/qurban/reservations/${id}/cancel`, {}),
  groupEvents: (farmId: string, id: string) => request<LivestockEvent[]>(`/farms/${farmId}/animal-groups/${id}/events`),
  recordGroupEvent: (farmId: string, id: string, body: unknown) =>
    post<{ id: string }>(`/farms/${farmId}/animal-groups/${id}/events`, body),
  groupHolds: (farmId: string, id: string) => request<QuarantineHold[]>(`/farms/${farmId}/animal-groups/${id}/quarantine`),
  quarantine: (farmId: string, id: string, body: unknown) => post<void>(`/farms/${farmId}/animal-groups/${id}/quarantine`, body),
  releaseQuarantine: (farmId: string, id: string, body: unknown) =>
    post<void>(`/farms/${farmId}/animal-groups/${id}/quarantine/release`, body),
  groupRation: (farmId: string, id: string) => request<Ration[]>(`/farms/${farmId}/livestock/groups/${id}/ration`),
  groupPerformance: (farmId: string, id: string) =>
    request<HerdPerformance>(`/farms/${farmId}/livestock/groups/${id}/performance`),
  /** Every work order. The server sends at most 200 a call, completed ones included. */
  workOrders: async (farmId: string) => {
    const page = 200
    const byId = new Map<string, WorkOrder>()
    for (let offset = 0; ; offset += page) {
      const rows = await request<WorkOrder[]>(`/farms/${farmId}/work-orders?limit=${page}&offset=${offset}`)
      const before = byId.size
      // keyed by id: a row can move to the next page when one is added between reads
      for (const row of rows) byId.set(row.id, row)
      if (rows.length < page || byId.size === before) return [...byId.values()]
    }
  },
  workOrdersPage: async (farmId: string, limit = 25, offset = 0) => {
    const params = new URLSearchParams({ paged: 'true', limit: String(limit), offset: String(offset) })
    const data = await request<PageResponse<WorkOrder> | WorkOrder[]>(`/farms/${farmId}/work-orders?${params.toString()}`)
    return toPage(data, limit, offset)
  },
  createWorkOrder: (farmId: string, body: unknown, idempotencyKey?: string) =>
    post<{ id: string }>(
      `/farms/${farmId}/work-orders`,
      body,
      idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined,
    ),
  beginWorkOrder: (farmId: string, id: string, at: string) =>
    post<WorkOrder>(`/farms/${farmId}/work-orders/${id}/begin`, { at }),
  completeWorkOrder: (farmId: string, id: string, at: string, note?: string) =>
    post<WorkOrder>(`/farms/${farmId}/work-orders/${id}/complete`, { at, note }),
  cancelWorkOrder: (farmId: string, id: string) => post<WorkOrder>(`/farms/${farmId}/work-orders/${id}/cancel`),
  markWorkOrderRainDelayed: (farmId: string, id: string, at?: string) =>
    post<WorkOrder>(`/farms/${farmId}/work-orders/${id}/rain-delay`, at ? { at } : {}, {
      'Idempotency-Key': crypto.randomUUID(),
    }),
  members: (farmId: string) => request<Member[]>(`/farms/${farmId}/members`),
  setMemberScopes: (farmId: string, userId: string, scopes: string[]) =>
    request<Member>(`/farms/${farmId}/members/${userId}/scopes`, { method: 'PUT', body: JSON.stringify({ scopes }) }),
  fieldReports: (farmId: string) => request<FieldReport[]>(`/farms/${farmId}/field-reports`),
  fieldReportsPage: async (farmId: string, limit = 25, offset = 0) => {
    const params = new URLSearchParams({ paged: 'true', limit: String(limit), offset: String(offset) })
    const data = await request<PageResponse<FieldReport> | FieldReport[]>(`/farms/${farmId}/field-reports?${params.toString()}`)
    return toPage(data, limit, offset)
  },
  reportTemplates: (farmId: string, all = false) => request<ReportTemplate[]>(`/farms/${farmId}/report-templates?all=${all}`),
  publishTemplate: (farmId: string, body: unknown) => post<{ id: string }>(`/farms/${farmId}/report-templates`, body),
  /** Photos need the bearer token, so they cannot be a plain image source. */
  prcSuppliers: (farmId: string) => request<import('../types/api').Supplier[]>(`/farms/${farmId}/procurement/suppliers`),
  prcCreateSupplier: (farmId: string, body: unknown) => post<import('../types/api').Supplier>(`/farms/${farmId}/procurement/suppliers`, body),
  prcOrders: (farmId: string) => request<import('../types/api').StockOrder[]>(`/farms/${farmId}/procurement/orders`),
  prcCreateOrder: (farmId: string, body: unknown, key: string) =>
    post<import('../types/api').StockOrder>(`/farms/${farmId}/procurement/orders`, body, { 'Idempotency-Key': key }),
  prcOrderAction: (farmId: string, orderId: string, action: 'confirm' | 'cancel' | 'settle-short', body?: unknown) =>
    action === 'confirm' ? post<import('../types/api').StockOrder>(`/farms/${farmId}/procurement/orders/${orderId}/confirm`, body)
    : action === 'cancel' ? post<import('../types/api').StockOrder>(`/farms/${farmId}/procurement/orders/${orderId}/cancel`, body)
    : post<import('../types/api').StockOrder>(`/farms/${farmId}/procurement/orders/${orderId}/settle-short`, body),
  prcReceipts: (farmId: string) => request<import('../types/api').GoodsReceipt[]>(`/farms/${farmId}/procurement/receipts`),
  prcSubmitReceipt: (farmId: string, body: unknown) =>
    post<import('../types/api').GoodsReceipt>(`/farms/${farmId}/procurement/receipts`, body),
  prcDecideReceipt: (farmId: string, receiptId: string, decision: 'confirm' | 'reject', body: unknown) =>
    decision === 'confirm' ? post<import('../types/api').GoodsReceipt>(`/farms/${farmId}/procurement/receipts/${receiptId}/confirm`, body) : post<import('../types/api').GoodsReceipt>(`/farms/${farmId}/procurement/receipts/${receiptId}/reject`, body),
  prcSuggestions: (farmId: string) => request<import('../types/api').PurchaseSuggestions>(`/farms/${farmId}/procurement/suggestions`),
  prcRequests: (farmId: string) => request<import('../types/api').PurchaseRequest[]>(`/farms/${farmId}/procurement/requests`),
  prcCreateRequest: (farmId: string, body: unknown, key: string) =>
    post<import('../types/api').PurchaseRequest>(`/farms/${farmId}/procurement/requests`, body, { 'Idempotency-Key': key }),
  prcUpdateRequest: (farmId: string, requestId: string, body: unknown) =>
    request<import('../types/api').PurchaseRequest>(`/farms/${farmId}/procurement/requests/${requestId}`,
      { method: 'PUT', body: JSON.stringify(body) }),
  prcRequestAction: (farmId: string, requestId: string, action: 'submit' | 'approve' | 'reject' | 'cancel', body?: unknown) =>
    action === 'submit' ? post<import('../types/api').PurchaseRequest>(`/farms/${farmId}/procurement/requests/${requestId}/submit`, body)
    : action === 'approve' ? post<import('../types/api').PurchaseRequest>(`/farms/${farmId}/procurement/requests/${requestId}/approve`, body)
    : action === 'reject' ? post<import('../types/api').PurchaseRequest>(`/farms/${farmId}/procurement/requests/${requestId}/reject`, body)
    : post<import('../types/api').PurchaseRequest>(`/farms/${farmId}/procurement/requests/${requestId}/cancel`, body),
  invCounts: (farmId: string) => request<import('../types/api').StockCount[]>(`/farms/${farmId}/inventory/counts`),
  invPostCount: (farmId: string, countId: string, body: unknown) =>
    post<import('../types/api').StockCount>(`/farms/${farmId}/inventory/counts/${countId}/post`, body),
  invRejectCount: (farmId: string, countId: string, body: unknown) =>
    post<import('../types/api').StockCount>(`/farms/${farmId}/inventory/counts/${countId}/reject`, body),
  prcScorecards: (farmId: string) => request<import('../types/api').Scorecard[]>(`/farms/${farmId}/procurement/suppliers/scorecards`),
  attachmentContent: async (farmId: string, id: string) =>
    (await downloadBlob(`/farms/${farmId}/attachments/${id}/content`)).blob,
  initAttachment: (farmId: string, body: {
    clientId: string
    subjectType: AttachmentSubjectType
    subjectId: string
    fileName: string
    contentType: 'image/jpeg' | 'image/png'
    byteSize: number
    sha256: string
  }) => post<AttachmentInitResult>(`/farms/${farmId}/attachments/init`, body),
  uploadAttachmentChunk: (farmId: string, id: string, offset: number, chunk: ArrayBuffer) =>
    request<AttachmentInitResult>(`/farms/${farmId}/attachments/${id}/chunks?offset=${offset}`, {
      method: 'PUT', body: chunk, headers: { 'Content-Type': 'application/octet-stream' },
    }),
  completeAttachment: (farmId: string, id: string) =>
    post<AttachmentInitResult>(`/farms/${farmId}/attachments/${id}/complete`),
  equipment: (farmId: string) => request<Equipment[]>(`/farms/${farmId}/equipment`),
  createEquipment: (farmId: string, body: unknown) => post<{ id: string }>(`/farms/${farmId}/equipment`, body),
  retireEquipment: (farmId: string, id: string) => post<void>(`/farms/${farmId}/equipment/${id}/retire`),
  equipmentLogs: (farmId: string, id: string) => request<EquipmentLog[]>(`/farms/${farmId}/equipment/${id}/logs`),
  addEquipmentLog: (farmId: string, id: string, body: unknown) =>
    post<{ id: string }>(`/farms/${farmId}/equipment/${id}/logs`, body),
  equipmentCostSummary: (farmId: string, from: string, to: string) =>
    request<EquipmentCostSummary>(`/farms/${farmId}/equipment/cost-summary?from=${from}&to=${to}`),
  backupPowerOverview: (farmId: string) =>
    request<BackupPowerOverview>(`/farms/${farmId}/backup-power/overview`),
  generatorSpecVersions: (farmId: string, equipmentId: string) =>
    request<GeneratorSpec[]>(`/farms/${farmId}/backup-power/generators/${equipmentId}/spec-versions`),
  addGeneratorSpecVersion: (farmId: string, equipmentId: string, body: GeneratorSpecRequest, idempotencyKey: string) =>
    post<{ id: string }>(`/farms/${farmId}/backup-power/generators/${equipmentId}/spec-versions`, body, { 'Idempotency-Key': idempotencyKey }),
  linkGeneratorAsset: (farmId: string, body: GeneratorAssetLinkRequest, idempotencyKey: string) =>
    post<{ id: string }>(`/farms/${farmId}/backup-power/links`, body, { 'Idempotency-Key': idempotencyKey }),
  unlinkGeneratorAsset: (farmId: string, linkId: string, idempotencyKey: string) =>
    post<void>(`/farms/${farmId}/backup-power/links/${linkId}/unlink`, undefined, { 'Idempotency-Key': idempotencyKey }),
  backupPowerDrills: (farmId: string, generatorId?: string) => {
    const suffix = generatorId ? `?generatorId=${encodeURIComponent(generatorId)}` : ''
    return request<TransferDrill[]>(`/farms/${farmId}/backup-power/drills${suffix}`)
  },
  logTransferDrill: (farmId: string, body: TransferDrillRequest, idempotencyKey: string) =>
    post<{ id: string }>(`/farms/${farmId}/backup-power/drills`, body, { 'Idempotency-Key': idempotencyKey }),
  bootstrap: () => request<Bootstrap>('/me/bootstrap'),
  updateProfile: (body: UpdateProfileRequest) =>
    request<Profile>('/me/profile', { method: 'PATCH', body: JSON.stringify(body) }),
  createTank: (farmId: string, body: unknown) => post<{ id: string }>(`/farms/${farmId}/tanks`, body),
  createColdRoom: (farmId: string, body: unknown) => post<{ id: string }>(`/farms/${farmId}/cold-rooms`, body),
  updateTank: (farmId: string, id: string, body: unknown) => patch(`/farms/${farmId}/tanks/${id}`, body),
  updateColdRoom: (farmId: string, id: string, body: unknown) => patch(`/farms/${farmId}/cold-rooms/${id}`, body),
  // a request that hangs would leave old values on screen without any notice
  sensors: (farmId: string) => request<SensorPlace[]>(`/farms/${farmId}/sensors`, { signal: AbortSignal.timeout(30_000) }),
  sensorHistory: (farmId: string, targetType: string, targetId: string, channel: string, range: string) =>
    request<SensorHistory>(`/farms/${farmId}/sensors/${targetType}/${targetId}/history?channel=${channel}&range=${range}`),
  positions: (farmId: string) => request<Tracker[]>(`/farms/${farmId}/positions`, { signal: AbortSignal.timeout(30_000) }),
  track: (farmId: string, deviceId: string) =>
    request<Fix[]>(`/farms/${farmId}/positions/${deviceId}/track`, { signal: AbortSignal.timeout(30_000) }),
  deviceHealth: (farmId: string) => request<DeviceHealth[]>(`/farms/${farmId}/devices/health`),
  zoneSnapshots: (farmId: string, zoneId: string, limit = 30, offset = 0) =>
    request<Snapshot[]>(`/farms/${farmId}/zones/${zoneId}/snapshots?limit=${limit}&offset=${offset}`),
  /** The newest `limit` snapshots of every zone of the farm, grouped by zone id. One request instead of one per zone. */
  farmSnapshots: async (farmId: string, limit = 30) => {
    const rows = await request<Snapshot[]>(`/farms/${farmId}/snapshots?limit=${limit}`)
    const byZone: Record<string, Snapshot[]> = {}
    for (const row of rows) (byZone[row.zoneId] ??= []).push(row)
    return byZone
  },
  alerts: (farmId: string, query: AlertQuery = {}) =>
    request<Alert[]>(`/farms/${farmId}/alerts?${buildAlertParams({ ...query, paged: false })}`),
  alertsPage: async (farmId: string, query: AlertQuery = {}) => {
    const params = buildAlertParams({ ...query, paged: true })
    const data = await request<PageResponse<Alert> | Alert[]>(`/farms/${farmId}/alerts?${params}`)
    return toPage(data, query.limit ?? 25, query.offset ?? 0)
  },
  saveReading: (farmId: string, r: ReadingRequest) => post<{ id: string }>(`/farms/${farmId}/readings`, r),
  /** Nothing comes back (204) when the day has no reading yet. */
  currentReading: (farmId: string, zoneId: string, date: string) =>
    request<ReadingRequest | undefined>(`/farms/${farmId}/zones/${zoneId}/readings/${date}`),
  /** {@link currentReading} for every zone of the farm, keyed by zone id; zones without a reading are absent. */
  currentReadings: async (farmId: string, date: string) => {
    const rows = await request<ReadingRequest[]>(`/farms/${farmId}/readings/${date}`)
    return Object.fromEntries(rows.map((row) => [row.zoneId, row])) as Record<string, ReadingRequest | undefined>
  },
  getWeatherForecast: (farmId: string) => request<WeatherForecastResponseDto>(`/farms/${farmId}/weather/forecast`),
  syncWeather: (farmId: string) => post<WeatherForecastResponseDto>(`/farms/${farmId}/weather/sync`),
  /** Reuse the same key when retrying the same click so a retry cannot create a second run. */
  run: (farmId: string, zoneId: string, date: string, idempotencyKey: string) =>
    post<RunResult>(`/farms/${farmId}/runs`, { zoneId, date }, { 'Idempotency-Key': idempotencyKey }),
  alertTransitions: (farmId: string, id: string) => request<AlertTransition[]>(`/farms/${farmId}/alerts/${id}/transitions`),
  acknowledge: (farmId: string, id: string, reason?: string) =>
    post<Alert>(`/farms/${farmId}/alerts/${id}/acknowledge`, reason ? { reason } : undefined),
  resolve: (farmId: string, id: string, reason?: string) =>
    post<Alert>(`/farms/${farmId}/alerts/${id}/resolve`, reason ? { reason } : undefined),

  // GIS Phase 1 & 2
  gisSummary: (farmId: string) => request<GisSummary>(`/farms/${farmId}/gis/summary`),
  gisLayers: (farmId: string) => request<SpatialLayer[]>(`/farms/${farmId}/gis/layers`),
  gisHierarchy: (farmId: string) => request<HierarchyNode[]>(`/farms/${farmId}/gis/hierarchy`),
  gisAssets: (farmId: string, category?: string, status?: string) => {
    const q = new URLSearchParams()
    if (category) q.set('category', category)
    if (status) q.set('status', status)
    return request<SpatialAsset[]>(`/farms/${farmId}/gis/assets?${q}`)
  },
  gisCreateAsset: (farmId: string, body: SpatialAssetCreateRequest) =>
    post<SpatialAsset>(`/farms/${farmId}/gis/assets`, body),
  gisFeatures: (farmId: string, opts: { subjectType?: string; bbox?: string; asOf?: string; simplifyTolerance?: number } = {}) => {
    const q = new URLSearchParams()
    if (opts.subjectType) q.set('subjectType', opts.subjectType)
    if (opts.bbox) q.set('bbox', opts.bbox)
    if (opts.asOf) q.set('asOf', opts.asOf)
    if (opts.simplifyTolerance !== undefined) q.set('simplifyTolerance', String(opts.simplifyTolerance))
    return request<GeoJsonFeatureCollection>(`/farms/${farmId}/gis/features?${q}`)
  },
  gisFeatureHistory: (farmId: string, subjectType: string, subjectId: string) =>
    request<FeatureVersion[]>(`/farms/${farmId}/gis/features/${subjectType}/${subjectId}/history`),
  gisAddFeatureVersion: (farmId: string, subjectType: string, subjectId: string, body: FeatureVersionCreateRequest) =>
    post<FeatureVersion>(`/farms/${farmId}/gis/features/${subjectType}/${subjectId}/versions`, body),
  gisSyncZoneArea: (farmId: string, zoneId: string) =>
    post<ZoneAreaSyncResult>(`/farms/${farmId}/gis/zones/${zoneId}/sync-area`),
  gisMeasure: (farmId: string, body: MeasureRequest) =>
    post<MeasureResult>(`/farms/${farmId}/gis/measure`, body),
  gisSearch: (farmId: string, opts: { q?: string; lat?: number; lon?: number; limit?: number }) => {
    const q = new URLSearchParams()
    if (opts.q) q.set('q', opts.q)
    if (opts.lat !== undefined) q.set('lat', String(opts.lat))
    if (opts.lon !== undefined) q.set('lon', String(opts.lon))
    if (opts.limit !== undefined) q.set('limit', String(opts.limit))
    return request<SpatialSearchResult[]>(`/farms/${farmId}/gis/search?${q}`)
  },
  gisImports: (farmId: string) => request<ImportSummary[]>(`/farms/${farmId}/gis/imports`),
  gisUploadImport: (farmId: string, file: File, targetType: string, sourceSrid?: number) => {
    const q = new URLSearchParams({ targetType })
    if (sourceSrid !== undefined) q.set('sourceSrid', String(sourceSrid))
    const form = new FormData()
    form.append('file', file)
    return postMultipart<ImportSummary>(`/farms/${farmId}/gis/imports?${q}`, form)
  },
  gisCommitImport: (farmId: string, importId: string, idempotencyKey: string, body: ImportCommitRequest) =>
    post<ImportSummary>(`/farms/${farmId}/gis/imports/${importId}/commit`, body, { 'Idempotency-Key': idempotencyKey }),
  gisRevertImport: (farmId: string, importId: string) =>
    post<ImportSummary>(`/farms/${farmId}/gis/imports/${importId}/revert`),
  gisExport: (farmId: string, format: 'geojson' | 'csv' | 'gpkg' | 'kml', subjectType?: string, asOf?: string) => {
    const q = new URLSearchParams({ format })
    if (subjectType) q.set('subjectType', subjectType)
    if (asOf) q.set('asOf', asOf)
    return downloadBlob(`/farms/${farmId}/gis/export?${q}`)
  },
  gisTileUrl: (farmId: string, layerCode: string, rev: number) =>
    `${BASE}/farms/${farmId}/gis/tiles/${layerCode}/{z}/{x}/{y}.mvt?v=${rev}`,

  // GIS Phase 3 — Hydraulics & Flora spatial
  gisWaterSources: (farmId: string) => request<WaterSource[]>(`/farms/${farmId}/gis/water-sources`),
  gisCreateWaterSource: (farmId: string, body: WaterSourceCreateRequest) =>
    post<WaterSource>(`/farms/${farmId}/gis/water-sources`, body),
  runDetail: (farmId: string, runId: string) => request<RunDetail>(`/farms/${farmId}/calculations/runs/${runId}`),
  gisHydraulicNetwork: (farmId: string) => request<HydraulicNetwork>(`/farms/${farmId}/gis/hydraulics/network`),
  gisCreateHydraulicNode: (farmId: string, body: HydraulicNodeCreateRequest) =>
    post<HydraulicNode>(`/farms/${farmId}/gis/hydraulics/nodes`, body),
  gisCreateHydraulicEdge: (farmId: string, body: HydraulicEdgeCreateRequest) =>
    post<HydraulicEdge>(`/farms/${farmId}/gis/hydraulics/edges`, body),
  gisHydraulicTrace: (farmId: string, nodeId: string, direction: 'downstream' | 'upstream' | 'both' = 'both') => {
    const q = new URLSearchParams({ direction })
    return request<HydraulicTrace>(`/farms/${farmId}/gis/hydraulics/trace/${nodeId}?${q}`)
  },
  gisFloraWaterBalance: (farmId: string, date?: string) => {
    const q = new URLSearchParams()
    if (date) q.set('date', date)
    return request<FloraSpatialSummary>(`/farms/${farmId}/gis/flora-water-balance?${q}`)
  },

  // GIS Phase 4 — Terrain & Environmental Intelligence
  gisTerrainDatasets: (farmId: string) => request<TerrainDataset[]>(`/farms/${farmId}/gis/terrain/datasets`),
  gisCreateTerrainDataset: (farmId: string, body: TerrainDatasetCreateRequest) =>
    post<TerrainDataset>(`/farms/${farmId}/gis/terrain/datasets`, body),
  gisUploadTerrainDem: (
    farmId: string,
    file: File,
    code: string,
    name: string,
    sourceProvider?: string,
    sourceSrid?: number,
  ) => {
    const q = new URLSearchParams({ code, name })
    if (sourceProvider) q.set('sourceProvider', sourceProvider)
    if (sourceSrid !== undefined) q.set('sourceSrid', String(sourceSrid))
    const form = new FormData()
    form.append('file', file)
    return postMultipart<TerrainDataset>(`/farms/${farmId}/gis/terrain/datasets/upload?${q}`, form)
  },
  gisTerrainRuns: (farmId: string) => request<SpatialProcessingRun[]>(`/farms/${farmId}/gis/terrain/runs`),
  gisQueueTerrainRun: (farmId: string, idempotencyKey: string, body: TerrainRunCreateRequest) =>
    post<SpatialProcessingRun>(`/farms/${farmId}/gis/terrain/runs`, body, { 'Idempotency-Key': idempotencyKey }),
  gisRetryTerrainRun: (farmId: string, runId: string) =>
    post<SpatialProcessingRun>(`/farms/${farmId}/gis/terrain/runs/${runId}/retry`),
  gisTerrainZones: (farmId: string, runId?: string) => {
    const q = new URLSearchParams()
    if (runId) q.set('runId', runId)
    return request<FarmTerrainSummary>(`/farms/${farmId}/gis/terrain/zones?${q}`)
  },
  gisZoneTerrainHistory: (farmId: string, zoneId: string) =>
    request<ZoneTerrainStat[]>(`/farms/${farmId}/gis/terrain/zones/${zoneId}/history`),

  // GIS Phase 5 — Satellite & Remote Sensing Intelligence
  gisSatelliteObservations: (farmId: string) =>
    request<SatelliteObservation[]>(`/farms/${farmId}/gis/satellite/observations`),
  gisCreateSatelliteObservation: (farmId: string, body: SatelliteObservationCreateRequest) =>
    post<SatelliteObservation>(`/farms/${farmId}/gis/satellite/observations`, body),
  gisUploadSatelliteBands: (
    farmId: string,
    file: File,
    sceneId: string,
    observationDate: string,
    satelliteName?: string,
    cloudCoverPct?: number,
  ) => {
    const q = new URLSearchParams({ sceneId, observationDate })
    if (satelliteName) q.set('satelliteName', satelliteName)
    if (cloudCoverPct !== undefined) q.set('cloudCoverPct', String(cloudCoverPct))
    const form = new FormData()
    form.append('file', file)
    return postMultipart<SatelliteObservation>(`/farms/${farmId}/gis/satellite/observations/upload?${q}`, form)
  },
  gisSatelliteRuns: (farmId: string) => request<SpatialProcessingRun[]>(`/farms/${farmId}/gis/satellite/runs`),
  gisQueueSatelliteRun: (farmId: string, idempotencyKey: string, body: SatelliteRunCreateRequest) =>
    post<SpatialProcessingRun>(`/farms/${farmId}/gis/satellite/runs`, body, { 'Idempotency-Key': idempotencyKey }),
  gisRetrySatelliteRun: (farmId: string, runId: string) =>
    post<SpatialProcessingRun>(`/farms/${farmId}/gis/satellite/runs/${runId}/retry`),
  gisSatelliteIndices: (farmId: string, date?: string) => {
    const q = new URLSearchParams()
    if (date) q.set('date', date)
    return request<FarmSatelliteSummary>(`/farms/${farmId}/gis/satellite/indices?${q}`)
  },
  gisSatelliteCompare: (farmId: string, dateA: string, dateB: string) => {
    const q = new URLSearchParams({ dateA, dateB })
    return request<SatelliteComparison>(`/farms/${farmId}/gis/satellite/compare?${q}`)
  },
  gisZoneSatelliteHistory: (farmId: string, zoneId: string) =>
    request<VegetationIndexResult[]>(`/farms/${farmId}/gis/satellite/zones/${zoneId}/history`),

  // GIS Phase 6 — Farm Digital Twin
  gisDigitalTwinState: (farmId: string, asOf?: string) => {
    const q = new URLSearchParams()
    if (asOf) q.set('asOf', asOf)
    return request<DigitalTwinState>(`/farms/${farmId}/gis/digital-twin/state?${q}`)
  },
  gisDigitalTwinTimeline: (farmId: string) =>
    request<DigitalTwinTimeline>(`/farms/${farmId}/gis/digital-twin/timeline`),
  gisDigitalTwinCompare: (farmId: string, dateA: string, dateB: string) => {
    const q = new URLSearchParams({ dateA, dateB })
    return request<DigitalTwinComparison>(`/farms/${farmId}/gis/digital-twin/compare?${q}`)
  },
  gisDigitalTwinBenchmark: (farmId: string, asOf?: string) => {
    const q = new URLSearchParams()
    if (asOf) q.set('asOf', asOf)
    return request<DigitalTwinBenchmark>(`/farms/${farmId}/gis/digital-twin/benchmark?${q}`)
  },

  // Oil palm harvest (panen)
  palmBlocks: (farmId: string) => request<PalmBlock[]>(`/farms/${farmId}/palm-harvest/blocks`),
  updatePalmBlockProfile: (farmId: string, blockId: string, body: PalmBlockProfileRequest) =>
    post<PalmBlock>(`/farms/${farmId}/palm-harvest/blocks/${blockId}/profile`, body),
  palmHarvestEntries: (farmId: string, from?: string, to?: string, blockId?: string) => {
    const q = new URLSearchParams()
    if (from) q.set('from', from)
    if (to) q.set('to', to)
    if (blockId) q.set('blockId', blockId)
    const suffix = q.toString() ? `?${q}` : ''
    return request<PalmHarvestEntry[]>(`/farms/${farmId}/palm-harvest/entries${suffix}`)
  },
  palmHarvestEntriesPage: async (farmId: string, from?: string, to?: string, blockId?: string, limit = 25, offset = 0) => {
    const q = new URLSearchParams({ paged: 'true', limit: String(limit), offset: String(offset) })
    if (from) q.set('from', from)
    if (to) q.set('to', to)
    if (blockId) q.set('blockId', blockId)
    const data = await request<PageResponse<PalmHarvestEntry> | PalmHarvestEntry[]>(`/farms/${farmId}/palm-harvest/entries?${q}`)
    return toPage(data, limit, offset)
  },
  createPalmHarvestEntry: (farmId: string, body: PalmHarvestRequest, idempotencyKey?: string) =>
    post<{ id: string }>(
      `/farms/${farmId}/palm-harvest/entries`,
      body,
      idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined,
    ),
  markPalmHarvestRainDelayed: (farmId: string, entryId: string, at?: string) =>
    post<PalmHarvestEntry>(`/farms/${farmId}/palm-harvest/entries/${entryId}/rain-delay`, at ? { at } : {}, {
      'Idempotency-Key': crypto.randomUUID(),
    }),
  palmHarvestSummary: (farmId: string, from?: string, to?: string) => {
    const q = new URLSearchParams()
    if (from) q.set('from', from)
    if (to) q.set('to', to)
    const suffix = q.toString() ? `?${q}` : ''
    return request<PalmHarvestSummary>(`/farms/${farmId}/palm-harvest/summary${suffix}`)
  },

  // Harvest reconciliation & fruit bunch delivery
  harvestMills: (farmId: string) => request<HarvestMill[]>(`/farms/${farmId}/mills`),
  addHarvestMill: (farmId: string, name: string) => post<{ id: string }>(`/farms/${farmId}/mills`, { name }),
  addHarvestReport: (farmId: string, body: unknown) => post<{ id: string }>(`/farms/${farmId}/harvest-reports`, body),
  harvestBunchWeights: (farmId: string) => request<BunchWeight[]>(`/farms/${farmId}/bunch-weights`),
  addHarvestBunchWeight: (farmId: string, body: unknown) =>
    post<{ id: string }>(`/farms/${farmId}/bunch-weights`, body),
  harvestSettings: (farmId: string) => request<HarvestSettings>(`/farms/${farmId}/harvest-settings`),
  setHarvestStartDate: (farmId: string, startDate: string) =>
    request<HarvestSettings>(`/farms/${farmId}/harvest-settings`, {
      method: 'PUT',
      body: JSON.stringify({ startDate }),
    }),
  truckLoads: (farmId: string, open = false) =>
    request<TruckLoad[]>(`/farms/${farmId}/truck-loads${open ? '?open=true' : ''}`),
  truckLoadsPage: async (farmId: string, open = false, limit = 25, offset = 0) => {
    const q = new URLSearchParams({ open: String(open), paged: 'true', limit: String(limit), offset: String(offset) })
    const data = await request<PageResponse<TruckLoad> | TruckLoad[]>(`/farms/${farmId}/truck-loads?${q}`)
    return toPage(data, limit, offset)
  },
  addTruckLoad: (farmId: string, body: unknown) => post<{ id: string }>(`/farms/${farmId}/truck-loads`, body),
  addMillTicket: (farmId: string, body: unknown) => post<{ id: string }>(`/farms/${farmId}/mill-tickets`, body),
  harvestReconciliation: (farmId: string, from: string, to: string) =>
    request<HarvestReconciliation>(`/farms/${farmId}/harvest-reconciliation?from=${from}&to=${to}`),
  tripHistory: (farmId: string, rootId: string) =>
    request<TripHistory>(`/farms/${farmId}/truck-loads/${rootId}/history`),
  fruitDeliveries: (farmId: string, from: string, to: string) =>
    request<FruitDeliveries>(`/farms/${farmId}/fruit-deliveries?from=${from}&to=${to}`),
  addTicketPrice: (farmId: string, body: unknown) => post<{ id: string }>(`/farms/${farmId}/ticket-prices`, body),
  unconfirmedModules: (farmId: string) => request<string[]>(`/farms/${farmId}/unconfirmed-modules`),

  // Start Without SQL (Slice A)
  redeemCode: (body: { code: string; companyName: string }) => post<{ id: string }>('/setup-codes/redeem', body),
  createFarm: (orgId: string, body: FarmCreateRequest) => post<{ id: string }>(`/organizations/${orgId}/farms`, body),
  listOrgModules: (orgId: string) => request<OrgModuleConfig[]>(`/organizations/${orgId}/modules`),
  setOrgModule: (orgId: string, moduleKey: string, enabled: boolean, idempotencyKey?: string) =>
    request<OrgModuleConfig>(`/organizations/${orgId}/modules/${moduleKey}`, {
      method: 'PUT',
      headers: idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined,
      body: JSON.stringify({ enabled }),
    }),
  getOrgTeam: (orgId: string) => request<OrgTeam>(`/organizations/${orgId}/team`),
  getReferenceLists: (farmId: string) => request<ReferenceLists>(`/farms/${farmId}/reference-lists`),
  listCalcConfigs: (orgId: string) => request<CalcConfigSummary[]>(`/organizations/${orgId}/calc-configs`),
  publishCalcConfig: (orgId: string, moduleKey: string, body: { effectiveFrom: string; config: Record<string, unknown>; notes?: string }) =>
    post<CalcConfigSummary>(`/organizations/${orgId}/calc-configs/${moduleKey}`, body),
  getOrgSettings: (orgId: string) => request<OrgSettings>(`/organizations/${orgId}/settings`),
  updateOrgSettings: (orgId: string, body: { defaultHandoffBuyerName: string | null }) =>
    request<OrgSettings>(`/organizations/${orgId}/settings`, {
      method: 'PUT',
      body: JSON.stringify(body),
    }),
  listOrgProfiles: (orgId: string, domain: OrgProfileDomain) =>
    request<OrgProfileSummary[]>(`/organizations/${orgId}/profiles/${domain}`),
  listOrgProfileVersions: (orgId: string, domain: OrgProfileDomain, profileId: string) =>
    request<OrgProfileVersion[]>(`/organizations/${orgId}/profiles/${domain}/${profileId}/versions`),
  copyOrgProfile: (orgId: string, domain: OrgProfileDomain, profileId: string, body?: { name?: string; notes?: string }) =>
    post<OrgProfileSummary>(`/organizations/${orgId}/profiles/${domain}/${profileId}/copy`, body ?? {}),
  publishOrgProfileVersion: (
    orgId: string,
    domain: OrgProfileDomain,
    profileId: string,
    body: { params: Record<string, unknown>; notes?: string },
  ) =>
    post<OrgProfileVersion>(`/organizations/${orgId}/profiles/${domain}/${profileId}/versions`, body),
  listCalibrationProposals: (orgId: string, domain?: string, status?: string) => {
    const q = new URLSearchParams()
    if (domain) q.set('domain', domain)
    if (status) q.set('status', status)
    const qs = q.toString()
    const base = `/organizations/${orgId}/profiles/calibration-proposals`
    return request<CalibrationProposal[]>(qs ? `${base}?${qs}` : base)
  },
  scanCalibrationProposals: (orgId: string, body?: { farmId?: string; domain?: string; minSamples?: number; thresholdPct?: number }) =>
    post<CalibrationProposal[]>(`/organizations/${orgId}/profiles/calibration-proposals/scan`, body ?? {}),
  approveCalibrationProposal: (orgId: string, proposalId: string, note?: string) =>
    post<CalibrationProposal>(`/organizations/${orgId}/profiles/calibration-proposals/${proposalId}/approve`, note ? { note } : {}),
  dismissCalibrationProposal: (orgId: string, proposalId: string, note?: string) =>
    post<CalibrationProposal>(`/organizations/${orgId}/profiles/calibration-proposals/${proposalId}/dismiss`, note ? { note } : {}),
  listShiftHandovers: (farmId: string, limit = 20) =>
    request<ShiftHandover[]>(`/farms/${farmId}/shift-handovers?limit=${limit}`),
  createShiftHandover: (farmId: string, body: { shiftLabel: string; domain: string; note: string }, key?: string) =>
    post<ShiftHandover>(`/farms/${farmId}/shift-handovers`, body, key ? { 'Idempotency-Key': key } : undefined),
  inviteOrgMember: (
    orgId: string,
    body: { email: string; orgRole: string; farmId?: string | null; farmRole?: string | null; scopes?: string[]; expiresAt?: string | null },
    key?: string,
  ) =>
    post<InviteOutcome>(`/organizations/${orgId}/team/invites`, body, key ? { 'Idempotency-Key': key } : undefined),
  revokeOrgInvite: (orgId: string, inviteId: string) =>
    post<void>(`/organizations/${orgId}/team/invites/${inviteId}/revoke`, {}),
  updateOrgMember: (orgId: string, userId: string, body: { orgRole?: string; active?: boolean }) =>
    request<void>(`/organizations/${orgId}/team/members/${userId}`, {
      method: 'PATCH',
      body: JSON.stringify(body),
    }),
  upsertMemberFarmAssignment: (
    orgId: string,
    userId: string,
    farmId: string,
    body: { role: string; scopes: string[]; active: boolean; expiresAt?: string | null },
  ) =>
    request<void>(`/organizations/${orgId}/team/members/${userId}/farms/${farmId}`, {
      method: 'PUT',
      body: JSON.stringify(body),
    }),
  setupProgress: (farmId: string) => request<SetupProgress>(`/farms/${farmId}/setup-progress`),
  setupOptions: (farmId: string) => request<SetupOptions>(`/farms/${farmId}/setup-options`),
  createBlock: (farmId: string, body: BlockCreateRequest, key: string) =>
    post<{ id: string }>(`/farms/${farmId}/blocks`, body, { 'Idempotency-Key': key }),
  createZone: (farmId: string, body: ZoneCreateRequest, key: string) =>
    post<{ id: string }>(`/farms/${farmId}/zones`, body, { 'Idempotency-Key': key }),
  createCropBatch: (farmId: string, body: CropBatchRequest, key: string) =>
    post<{ id: string }>(`/farms/${farmId}/crop-batches`, body, { 'Idempotency-Key': key }),
  waterNetwork: (farmId: string) => request<WaterNetwork>(`/farms/${farmId}/water-network`),
  validateWaterNetwork: (farmId: string) =>
    request<WaterNetworkValidation>(`/farms/${farmId}/water-network/validate`),
  createWaterNetworkSource: (farmId: string, body: WaterSourceWriteRequest, key?: string) =>
    post<WaterSource>(`/farms/${farmId}/water-network/sources`, body, key ? { 'Idempotency-Key': key } : undefined),
  updateWaterNetworkSource: (farmId: string, sourceId: string, body: WaterSourceWriteRequest, key?: string) =>
    request<WaterSource>(`/farms/${farmId}/water-network/sources/${sourceId}`, {
      method: 'PUT', body: JSON.stringify(body), headers: key ? { 'Idempotency-Key': key } : undefined,
    }),
  deleteWaterNetworkSource: (farmId: string, sourceId: string, retire = false) =>
    request<WaterDeleteResult>(`/farms/${farmId}/water-network/sources/${sourceId}?retire=${retire}`, { method: 'DELETE' }),
  createWaterNetworkNode: (farmId: string, body: WaterNodeWriteRequest, key?: string) =>
    post<WaterNetworkNode>(`/farms/${farmId}/water-network/nodes`, body, key ? { 'Idempotency-Key': key } : undefined),
  updateWaterNetworkNode: (farmId: string, nodeId: string, body: WaterNodeWriteRequest, key?: string) =>
    request<WaterNetworkNode>(`/farms/${farmId}/water-network/nodes/${nodeId}`, {
      method: 'PUT', body: JSON.stringify(body), headers: key ? { 'Idempotency-Key': key } : undefined,
    }),
  deleteWaterNetworkNode: (farmId: string, nodeId: string, retire = false) =>
    request<WaterDeleteResult>(`/farms/${farmId}/water-network/nodes/${nodeId}?retire=${retire}`, { method: 'DELETE' }),
  createWaterNetworkEdge: (farmId: string, body: WaterEdgeWriteRequest, key?: string) =>
    post<WaterNetworkEdge>(`/farms/${farmId}/water-network/edges`, body, key ? { 'Idempotency-Key': key } : undefined),
  updateWaterNetworkEdge: (farmId: string, edgeId: string, body: WaterEdgeWriteRequest, key?: string) =>
    request<WaterNetworkEdge>(`/farms/${farmId}/water-network/edges/${edgeId}`, {
      method: 'PUT', body: JSON.stringify(body), headers: key ? { 'Idempotency-Key': key } : undefined,
    }),
  deleteWaterNetworkEdge: (farmId: string, edgeId: string, retire = false) =>
    request<WaterDeleteResult>(`/farms/${farmId}/water-network/edges/${edgeId}?retire=${retire}`, { method: 'DELETE' }),
  upsertWaterNetworkZoneLink: (farmId: string, body: WaterZoneLinkWriteRequest, key?: string) =>
    post<WaterNetworkZoneLink>(`/farms/${farmId}/water-network/zone-links`, body, key ? { 'Idempotency-Key': key } : undefined),
  deleteWaterNetworkZoneLink: (farmId: string, linkId: string) =>
    request<WaterDeleteResult>(`/farms/${farmId}/water-network/zone-links/${linkId}`, { method: 'DELETE' }),
  createWaterLine: (farmId: string, body: WaterLineRequest, key: string) =>
    post<{ id: string }>(`/farms/${farmId}/water-lines`, body, { 'Idempotency-Key': key }),

  // H2 Slice 1: Production Lots
  lots: (farmId: string, params: { status?: string; lotKind?: string; from?: string; to?: string; limit?: number; offset?: number } = {}) => {
    const q = new URLSearchParams()
    if (params.status) q.set('status', params.status)
    if (params.lotKind) q.set('lotKind', params.lotKind)
    if (params.from) q.set('from', params.from)
    if (params.to) q.set('to', params.to)
    if (params.limit !== undefined) q.set('limit', String(params.limit))
    if (params.offset !== undefined) q.set('offset', String(params.offset))
    const suffix = q.toString() ? `?${q}` : ''
    return request<ProductionLot[]>(`/farms/${farmId}/lots${suffix}`)
  },
  lotDetail: (farmId: string, lotId: string) => request<LotDetail>(`/farms/${farmId}/lots/${lotId}`),
  releaseLot: (farmId: string, lotId: string, reason: string, key: string) =>
    post<ProductionLot>(`/farms/${farmId}/lots/${lotId}/release`, { reason }, { 'Idempotency-Key': key }),
  backfillLots: (farmId: string, from: string, to: string, key: string) =>
    post<LotBackfillResult>(`/farms/${farmId}/lots/backfill`, { from, to }, { 'Idempotency-Key': key }),

  // H2 Slice 2: Crews & Attendance
  crews: (farmId: string) => request<Crew[]>(`/farms/${farmId}/crews`),
  drillReadiness: (farmId: string) => request<MemberReadiness[]>(`/farms/${farmId}/field-drills/readiness`),
  createCrew: (farmId: string, body: { code: string; name: string; foremanName?: string }, key: string) =>
    post<{ id: string }>(`/farms/${farmId}/crews`, body, { 'Idempotency-Key': key }),
  crewWorkers: (farmId: string) => request<CrewWorker[]>(`/farms/${farmId}/crews/workers`),
  createCrewWorker: (farmId: string, body: unknown, key: string) =>
    post<{ id: string }>(`/farms/${farmId}/crews/workers`, body, { 'Idempotency-Key': key }),
  updateCrewWorker: (farmId: string, workerId: string, body: unknown) =>
    request<CrewWorker>(`/farms/${farmId}/crews/workers/${workerId}`, { method: 'PATCH', body: JSON.stringify(body) }),
  crewPieceRates: (farmId: string) => request<PieceRate[]>(`/farms/${farmId}/crews/piece-rates`),
  createCrewPieceRate: (farmId: string, body: unknown, key: string) =>
    post<{ id: string }>(`/farms/${farmId}/crews/piece-rates`, body, { 'Idempotency-Key': key }),
  crewAttendance: (farmId: string, from?: string, to?: string) => {
    const q = new URLSearchParams()
    if (from) q.set('from', from)
    if (to) q.set('to', to)
    const suffix = q.toString() ? `?${q}` : ''
    return request<CrewAttendance[]>(`/farms/${farmId}/crews/attendance${suffix}`)
  },
  recordCrewAttendance: (farmId: string, body: unknown, key: string) =>
    post<{ id: string }>(`/farms/${farmId}/crews/attendance`, body, { 'Idempotency-Key': key }),
  crewPieceEntries: (farmId: string, from?: string, to?: string) => {
    const q = new URLSearchParams()
    if (from) q.set('from', from)
    if (to) q.set('to', to)
    const suffix = q.toString() ? `?${q}` : ''
    return request<CrewPieceEntry[]>(`/farms/${farmId}/crews/piece-entries${suffix}`)
  },
  recordCrewPieceEntry: (farmId: string, body: unknown, key: string) =>
    post<{ id: string }>(`/farms/${farmId}/crews/piece-entries`, body, { 'Idempotency-Key': key }),
  crewEarnings: (farmId: string, from: string, to: string) =>
    request<EarningsSummary>(`/farms/${farmId}/crews/earnings?from=${from}&to=${to}`),
  contractorJobs: (farmId: string, filters?: { status?: string; workType?: string; contractorWorkerId?: string; unbookedOnly?: boolean }) => {
    const q = new URLSearchParams()
    if (filters?.status) q.set('status', filters.status)
    if (filters?.workType) q.set('workType', filters.workType)
    if (filters?.contractorWorkerId) q.set('contractorWorkerId', filters.contractorWorkerId)
    if (filters?.unbookedOnly) q.set('unbookedOnly', 'true')
    const suffix = q.toString() ? `?${q}` : ''
    return request<ContractorJob[]>(`/farms/${farmId}/crews/contractor-jobs${suffix}`)
  },
  contractorJob: (farmId: string, jobId: string) =>
    request<ContractorJobDetail>(`/farms/${farmId}/crews/contractor-jobs/${jobId}`),
  createContractorJob: (farmId: string, body: unknown, key: string) =>
    post<{ id: string }>(`/farms/${farmId}/crews/contractor-jobs`, body, { 'Idempotency-Key': key }),
  updateContractorJob: (farmId: string, jobId: string, body: unknown) =>
    request<ContractorJob>(`/farms/${farmId}/crews/contractor-jobs/${jobId}`, { method: 'PATCH', body: JSON.stringify(body) }),
  recordContractorProgress: (farmId: string, jobId: string, body: unknown, key: string) =>
    post<{ id: string }>(`/farms/${farmId}/crews/contractor-jobs/${jobId}/progress`, body, { 'Idempotency-Key': key }),
  signOffContractorJob: (farmId: string, jobId: string, body: unknown, key: string) =>
    post<ContractorJobSignOff>(`/farms/${farmId}/crews/contractor-jobs/${jobId}/sign-off`, body, { 'Idempotency-Key': key }),

  // H2 Slice 7: Garden & Hydroponics
  hortMedia: (farmId: string) => request<GrowingMedium[]>(`/farms/${farmId}/horticulture/media`),
  createHortMedium: (farmId: string, body: unknown, key: string) =>
    post<GrowingMedium>(`/farms/${farmId}/horticulture/media`, body, { 'Idempotency-Key': key }),
  hortCycles: (farmId: string, zoneId?: string, status?: string) => {
    const q = new URLSearchParams()
    if (zoneId) q.set('zoneId', zoneId)
    if (status) q.set('status', status)
    const suffix = q.toString() ? `?${q}` : ''
    return request<HortCycle[]>(`/farms/${farmId}/horticulture/cycles${suffix}`)
  },
  createHortCycle: (farmId: string, body: unknown, key: string) =>
    post<HortCycle>(`/farms/${farmId}/horticulture/cycles`, body, { 'Idempotency-Key': key }),
  updateHortCycle: (farmId: string, cycleId: string, body: unknown) =>
    request<HortCycle>(`/farms/${farmId}/horticulture/cycles/${cycleId}`, { method: 'PATCH', body: JSON.stringify(body) }),
  hortReadings: (farmId: string, zoneId?: string, cycleId?: string) => {
    const q = new URLSearchParams()
    if (zoneId) q.set('zoneId', zoneId)
    if (cycleId) q.set('cycleId', cycleId)
    const suffix = q.toString() ? `?${q}` : ''
    return request<NutrientReading[]>(`/farms/${farmId}/horticulture/readings${suffix}`)
  },
  createHortReading: (farmId: string, body: unknown, key: string) =>
    post<NutrientReading>(`/farms/${farmId}/horticulture/readings`, body, { 'Idempotency-Key': key }),
  hortSummary: (farmId: string) => request<HortSummary>(`/farms/${farmId}/horticulture/summary`),
  hydroSolutionAdvice: (farmId: string, cycleId: string) =>
    request<HydroSolutionAdvice>(`/farms/${farmId}/horticulture/cycles/${cycleId}/solution-advice`),
  coldProductProfiles: (farmId: string) =>
    request<ColdProductProfile[]>(`/farms/${farmId}/cold-chain/product-profiles`),
  coldLots: (farmId: string) =>
    request<ColdChainLot[]>(`/farms/${farmId}/cold-chain/lots`),
  coldLotMovements: (farmId: string, lotId: string) =>
    request<ColdLotMovement[]>(`/farms/${farmId}/cold-chain/lots/${lotId}/movements`),
  coldCarcassAnalysis: (farmId: string, lotId: string) =>
    request<CarcassAnalysis>(`/farms/${farmId}/cold-chain/lots/${lotId}/carcass`),
  coldChainRooms: (farmId: string) =>
    request<ColdRoomSummary[]>(`/farms/${farmId}/cold-chain/rooms`),
  coldRoomSpecs: (farmId: string, roomId: string) =>
    request<ColdRoomSpec[]>(`/farms/${farmId}/cold-chain/rooms/${roomId}/specs`),
  coldRoomEnergyLogs: (farmId: string, roomId: string) =>
    request<ColdRoomEnergyLog[]>(`/farms/${farmId}/cold-chain/rooms/${roomId}/energy-logs`),
  coldHeatLoad: (farmId: string, roomId: string, date?: string) => {
    const q = date ? `?date=${encodeURIComponent(date)}` : ''
    return request<ColdHeatLoadAnalysis>(`/farms/${farmId}/cold-chain/rooms/${roomId}/heat-load${q}`)
  },
  coldStorage: (farmId: string, roomId: string, date?: string) => {
    const q = date ? `?date=${encodeURIComponent(date)}` : ''
    return request<ColdStorageAnalysis>(`/farms/${farmId}/cold-chain/rooms/${roomId}/storage${q}`)
  },
  coldUnitCost: (farmId: string, roomId: string, date?: string) => {
    const q = date ? `?date=${encodeURIComponent(date)}` : ''
    return request<ColdUnitCostAnalysis>(`/farms/${farmId}/cold-chain/rooms/${roomId}/unit-cost${q}`)
  },
  // H2 Slice 8: Budgets & Margin
  allocationPolicy: (farmId: string) => request<AllocationPolicy>(`/farms/${farmId}/finance/allocation-policy`),
  updateAllocationPolicy: (farmId: string, body: { cropBasis: string; livestockBasis: string; overheadSplit: string }) =>
    request<AllocationPolicy>(`/farms/${farmId}/finance/allocation-policy`, { method: 'PUT', body: JSON.stringify(body) }),
  expenses: (farmId: string, from?: string, to?: string, category?: string) => {
    const q = new URLSearchParams()
    if (from) q.set('from', from)
    if (to) q.set('to', to)
    if (category) q.set('category', category)
    const suffix = q.toString() ? `?${q}` : ''
    return request<FarmExpense[]>(`/farms/${farmId}/finance/expenses${suffix}`)
  },
  createExpense: (farmId: string, body: unknown, key: string) =>
    post<FarmExpense>(`/farms/${farmId}/finance/expenses`, body, { 'Idempotency-Key': key }),
  incomes: (farmId: string, from?: string, to?: string, sourceType?: string) => {
    const q = new URLSearchParams()
    if (from) q.set('from', from)
    if (to) q.set('to', to)
    if (sourceType) q.set('sourceType', sourceType)
    const suffix = q.toString() ? `?${q}` : ''
    return request<FarmIncome[]>(`/farms/${farmId}/finance/income${suffix}`)
  },
  createIncome: (farmId: string, body: unknown, key: string) =>
    post<FarmIncome>(`/farms/${farmId}/finance/income`, body, { 'Idempotency-Key': key }),
  budgets: (farmId: string, status?: string) => {
    const suffix = status ? `?status=${encodeURIComponent(status)}` : ''
    return request<FarmBudget[]>(`/farms/${farmId}/finance/budgets${suffix}`)
  },
  createBudget: (farmId: string, body: unknown, key: string) =>
    post<FarmBudget>(`/farms/${farmId}/finance/budgets`, body, { 'Idempotency-Key': key }),
  updateBudget: (farmId: string, budgetId: string, body: unknown) =>
    request<FarmBudget>(`/farms/${farmId}/finance/budgets/${budgetId}`, { method: 'PATCH', body: JSON.stringify(body) }),
  budgetVariance: (farmId: string, from: string, to: string) =>
    request<BudgetVariance[]>(`/farms/${farmId}/finance/budgets/variance?from=${from}&to=${to}`),
  financeMargin: (farmId: string, from: string, to: string) =>
    request<FinanceMarginSummary>(`/farms/${farmId}/finance/margin?from=${from}&to=${to}`),
  costingBatchAnalysis: (farmId: string, subjectType: string, subjectId: string, from?: string, to?: string) => {
    const q = new URLSearchParams()
    if (from) q.set('from', from)
    if (to) q.set('to', to)
    const base = `/farms/${farmId}/finance/costing/${subjectType}/${subjectId}`
    const path = q.toString() ? `${base}?${q}` : base
    return request<CostingBatchAnalysis>(path)
  },
  listSharedSpaceRules: (farmId: string) =>
    request<SharedSpaceRule[]>(`/farms/${farmId}/finance/shared-spaces`),
  sharedSpaceSplit: (farmId: string, ruleId: string, from?: string, to?: string) => {
    const q = new URLSearchParams()
    if (from) q.set('from', from)
    if (to) q.set('to', to)
    const qs = q.toString()
    const base = `/farms/${farmId}/finance/shared-spaces/${ruleId}/split`
    return request<SharedSpaceSplit>(qs ? `${base}?${qs}` : base)
  },

  // H3 Slice 9: Role dashboards
  supervisorDashboard: (farmId: string, date?: string) => {
    const suffix = date ? `?date=${date}` : ''
    return request<SupervisorDashboard>(`/farms/${farmId}/dashboards/supervisor${suffix}`)
  },
  managerDashboard: (farmId: string, from: string, to: string) =>
    request<ManagerDashboard>(`/farms/${farmId}/dashboards/manager?from=${from}&to=${to}`),
  ownerDashboard: (farmId: string, from: string, to: string) =>
    request<OwnerDashboard>(`/farms/${farmId}/dashboards/owner?from=${from}&to=${to}`),

  // H3 Slice 10: Forecasts & Risk
  forecastSummary: (farmId: string, lookbackDays = 180, horizonDays = 30) =>
    request<ForecastRiskSummary>(`/farms/${farmId}/forecasts/summary?lookbackDays=${lookbackDays}&horizonDays=${horizonDays}`),

  // H4 Slices 11-13: Post-production (gated by post_production module)
  ppSummary: (farmId: string) => request<PostProdSummary>(`/farms/${farmId}/post-production/summary`),
  ppStorageUnits: (farmId: string) => request<StorageUnit[]>(`/farms/${farmId}/post-production/storage-units`),
  createPpStorageUnit: (farmId: string, body: unknown, key: string) =>
    post<StorageUnit>(`/farms/${farmId}/post-production/storage-units`, body, { 'Idempotency-Key': key }),
  recordPpStorageMovement: (farmId: string, unitId: string, body: unknown, key: string) =>
    post<StorageUnit>(`/farms/${farmId}/post-production/storage-units/${unitId}/movements`, body, { 'Idempotency-Key': key }),
  ppStorageSensors: (farmId: string, unitId: string, days = 7) =>
    request<StorageSensorPoint[]>(`/farms/${farmId}/post-production/storage-units/${unitId}/sensors?days=${days}`),
  ppGradingRuns: (farmId: string) => request<GradingRun[]>(`/farms/${farmId}/post-production/grading-runs`),
  createPpGradingRun: (farmId: string, body: unknown, key: string) =>
    post<GradingRun>(`/farms/${farmId}/post-production/grading-runs`, body, { 'Idempotency-Key': key }),
  ppProcessingRuns: (farmId: string) => request<ProcessingRun[]>(`/farms/${farmId}/post-production/processing-runs`),
  createPpProcessingRun: (farmId: string, body: unknown, key: string) =>
    post<ProcessingRun>(`/farms/${farmId}/post-production/processing-runs`, body, { 'Idempotency-Key': key }),
  ppCoas: (farmId: string, lotId?: string) => {
    const suffix = lotId ? `?lotId=${lotId}` : ''
    return request<CoaRecord[]>(`/farms/${farmId}/post-production/coas${suffix}`)
  },
  recordPpCoa: (farmId: string, body: unknown, key: string) =>
    post<CoaRecord>(`/farms/${farmId}/post-production/coas`, body, { 'Idempotency-Key': key }),
  ppRecallTrace: (farmId: string, lotId: string) =>
    request<RecallTrace>(`/farms/${farmId}/post-production/recall/${lotId}`),
  quarantinePpRecall: (farmId: string, lotId: string, reason: string, key: string) =>
    post<RecallTrace>(`/farms/${farmId}/post-production/recall/${lotId}/quarantine`, { reason }, { 'Idempotency-Key': key }),
  ppHandoffs: (farmId: string) => request<BulkHandoff[]>(`/farms/${farmId}/post-production/handoffs`),
  createPpHandoff: (farmId: string, body: unknown, key: string) =>
    post<BulkHandoff>(`/farms/${farmId}/post-production/handoffs`, body, { 'Idempotency-Key': key }),
  // H5 Slices 14-16: Selling (gated by commerce_b2b module, OFF by default)
  commerceSummary: (farmId: string) =>
    request<CommerceSummary>(`/farms/${farmId}/commerce/summary`),
  commerceCounterparties: (farmId: string) =>
    request<Counterparty[]>(`/farms/${farmId}/commerce/counterparties`),
  createCommerceCounterparty: (farmId: string, body: unknown, key: string) =>
    post<Counterparty>(`/farms/${farmId}/commerce/counterparties`, body, { 'Idempotency-Key': key }),
  updateCommerceCounterparty: (farmId: string, counterpartyId: string, body: unknown) =>
    request<Counterparty>(`/farms/${farmId}/commerce/counterparties/${counterpartyId}`, { method: 'PATCH', body: JSON.stringify(body) }),
  commerceContracts: (farmId: string) =>
    request<Contract[]>(`/farms/${farmId}/commerce/contracts`),
  createCommerceContract: (farmId: string, body: unknown, key: string) =>
    post<Contract>(`/farms/${farmId}/commerce/contracts`, body, { 'Idempotency-Key': key }),
  updateCommerceContractStatus: (farmId: string, contractId: string, status: string) =>
    request<Contract>(`/farms/${farmId}/commerce/contracts/${contractId}/status`, { method: 'PATCH', body: JSON.stringify({ status }) }),
  commerceQuotes: (farmId: string) =>
    request<Quote[]>(`/farms/${farmId}/commerce/quotes`),
  createCommerceQuote: (farmId: string, body: unknown, key: string) =>
    post<Quote>(`/farms/${farmId}/commerce/quotes`, body, { 'Idempotency-Key': key }),
  updateCommerceQuoteStatus: (farmId: string, quoteId: string, status: string) =>
    request<Quote>(`/farms/${farmId}/commerce/quotes/${quoteId}/status`, { method: 'PATCH', body: JSON.stringify({ status }) }),
  commerceOrders: (farmId: string) =>
    request<Order[]>(`/farms/${farmId}/commerce/orders`),
  createCommerceOrder: (farmId: string, body: unknown, key: string) =>
    post<Order>(`/farms/${farmId}/commerce/orders`, body, { 'Idempotency-Key': key }),
  updateCommerceOrderStatus: (farmId: string, orderId: string, status: string) =>
    request<Order>(`/farms/${farmId}/commerce/orders/${orderId}/status`, { method: 'PATCH', body: JSON.stringify({ status }) }),
  commerceWeighbridgeTickets: (farmId: string) =>
    request<WeighbridgeTicket[]>(`/farms/${farmId}/commerce/weighbridge-tickets`),
  createCommerceWeighbridgeTicket: (farmId: string, body: unknown, key: string) =>
    post<WeighbridgeTicket>(`/farms/${farmId}/commerce/weighbridge-tickets`, body, { 'Idempotency-Key': key }),
  commerceDispatches: (farmId: string) =>
    request<LotDispatch[]>(`/farms/${farmId}/commerce/dispatches`),
  createCommerceDispatch: (farmId: string, body: unknown, key: string) =>
    post<LotDispatch>(`/farms/${farmId}/commerce/dispatches`, body, { 'Idempotency-Key': key }),
  dispatchableLots: (farmId: string) =>
    request<import('../types/api').DispatchableLot[]>(`/farms/${farmId}/commerce/dispatchable-lots`),
  dispatchableTrips: (farmId: string) =>
    request<import('../types/api').DispatchableTrip[]>(`/farms/${farmId}/commerce/dispatchable-trips`),
  loadingSheets: (farmId: string) =>
    request<import('../types/api').LoadingSheet[]>(`/farms/${farmId}/commerce/loading-sheets`),
  createLoadingSheet: (farmId: string, body: unknown, key: string) =>
    post<import('../types/api').LoadingSheet>(`/farms/${farmId}/commerce/loading-sheets`, body, { 'Idempotency-Key': key }),
  updateLoadingSheet: (farmId: string, sheetId: string, body: unknown) =>
    request<import('../types/api').LoadingSheet>(`/farms/${farmId}/commerce/loading-sheets/${sheetId}`, { method: 'PUT', body: JSON.stringify(body) }),
  checkLoadingSheet: (farmId: string, sheetId: string) =>
    post<import('../types/api').LoadingSheet>(`/farms/${farmId}/commerce/loading-sheets/${sheetId}/check`),
  cancelLoadingSheet: (farmId: string, sheetId: string) =>
    post<import('../types/api').LoadingSheet>(`/farms/${farmId}/commerce/loading-sheets/${sheetId}/cancel`),
  deliveryNotes: (farmId: string) =>
    request<import('../types/api').DeliveryNote[]>(`/farms/${farmId}/commerce/delivery-notes`),
  issueDeliveryNote: (farmId: string, sheetId: string, body: unknown, key: string) =>
    post<import('../types/api').DeliveryNote>(`/farms/${farmId}/commerce/loading-sheets/${sheetId}/delivery-note`, body, { 'Idempotency-Key': key }),
  correctDeliveryNote: (farmId: string, noteId: string, body: unknown, key: string) =>
    post<import('../types/api').DeliveryNote>(`/farms/${farmId}/commerce/delivery-notes/${noteId}/correct`, body, { 'Idempotency-Key': key }),
  handoverReceipts: (farmId: string) =>
    request<import('../types/api').HandoverReceipt[]>(`/farms/${farmId}/commerce/handover-receipts`),
  createHandoverReceipt: (farmId: string, body: unknown, key: string) =>
    post<import('../types/api').HandoverReceipt>(`/farms/${farmId}/commerce/handover-receipts`, body, { 'Idempotency-Key': key }),
  waiveHandoverPhoto: (farmId: string, receiptId: string, reason: string, key: string) =>
    post<import('../types/api').HandoverReceipt>(`/farms/${farmId}/commerce/handover-receipts/${receiptId}/no-photo`, { reason }, { 'Idempotency-Key': key }),
  commerceInvoices: (farmId: string) =>
    request<Invoice[]>(`/farms/${farmId}/commerce/invoices`),
  createCommerceInvoice: (farmId: string, body: unknown, key: string) =>
    post<Invoice>(`/farms/${farmId}/commerce/invoices`, body, { 'Idempotency-Key': key }),
  updateCommerceInvoiceStatus: (farmId: string, invoiceId: string, status: string) =>
    request<Invoice>(`/farms/${farmId}/commerce/invoices/${invoiceId}/status`, { method: 'PATCH', body: JSON.stringify({ status }) }),
  commerceExportBatches: (farmId: string) =>
    request<ExportBatch[]>(`/farms/${farmId}/commerce/export-batches`),
  commerceExportBatchRows: (farmId: string, batchId: string) =>
    request<ExportBatchItem[]>(`/farms/${farmId}/commerce/export-batches/${batchId}/rows`),
  createCommerceExportBatch: (farmId: string, body: unknown, key: string) =>
    post<ExportBatch>(`/farms/${farmId}/commerce/export-batches`, body, { 'Idempotency-Key': key }),

  // Kemitraan (inti-plasma & titip ternak / gaduhan) — management records only, zero payment execution
  commercePartnershipSummary: (farmId: string) =>
    request<import('../types/api').PartnershipSummary>(`/farms/${farmId}/commerce/partnerships/summary`),
  commercePartnershipAssets: (farmId: string) =>
    request<import('../types/api').PartnerAssetOption[]>(`/farms/${farmId}/commerce/partnerships/assets`),
  updateCommerceAssetOwnership: (
    farmId: string,
    assetType: 'block' | 'herd' | 'pond',
    assetId: string,
    body: { ownershipMode: import('../types/api').OwnershipMode; partnerId: string | null },
  ) =>
    request<import('../types/api').PartnerAssetOption>(
      `/farms/${farmId}/commerce/partnerships/assets/${assetType}/${assetId}/ownership`,
      { method: 'PATCH', body: JSON.stringify(body) },
    ),
  commercePartnerships: (farmId: string) =>
    request<import('../types/api').Partnership[]>(`/farms/${farmId}/commerce/partnerships`),
  createCommercePartnership: (farmId: string, body: unknown, key: string) =>
    post<import('../types/api').Partnership>(`/farms/${farmId}/commerce/partnerships`, body, { 'Idempotency-Key': key }),
  updateCommercePartnershipStatus: (farmId: string, partnershipId: string, status: string) =>
    request<import('../types/api').Partnership>(
      `/farms/${farmId}/commerce/partnerships/${partnershipId}/status`,
      { method: 'PATCH', body: JSON.stringify({ status }) },
    ),
  commercePartnershipAdvances: (farmId: string, partnershipId: string) =>
    request<import('../types/api').PartnershipAdvance[]>(`/farms/${farmId}/commerce/partnerships/${partnershipId}/advances`),
  recordCommercePartnershipAdvance: (farmId: string, partnershipId: string, body: unknown, key: string) =>
    post<import('../types/api').PartnershipAdvance>(
      `/farms/${farmId}/commerce/partnerships/${partnershipId}/advances`,
      body,
      { 'Idempotency-Key': key },
    ),
  commercePartnershipReturns: (farmId: string, partnershipId: string) =>
    request<import('../types/api').PartnershipReturn[]>(`/farms/${farmId}/commerce/partnerships/${partnershipId}/returns`),
  recordCommercePartnershipReturn: (farmId: string, partnershipId: string, body: unknown, key: string) =>
    post<import('../types/api').PartnershipReturn>(
      `/farms/${farmId}/commerce/partnerships/${partnershipId}/returns`,
      body,
      { 'Idempotency-Key': key },
    ),
  commercePartnershipSettlements: (farmId: string, partnershipId: string) =>
    request<import('../types/api').PartnershipSettlement[]>(`/farms/${farmId}/commerce/partnerships/${partnershipId}/settlements`),
  createCommercePartnershipSettlement: (farmId: string, partnershipId: string, body: unknown, key: string) =>
    post<import('../types/api').PartnershipSettlement>(
      `/farms/${farmId}/commerce/partnerships/${partnershipId}/settlements`,
      body,
      { 'Idempotency-Key': key },
    ),

  // H6 Slices 17-20: Whole company analytics (read-only & stateless what-if)
  companySeasonComparison: (farmId: string, aFrom: string, aTo: string, bFrom: string, bTo: string) =>
    request<SeasonComparison>(`/farms/${farmId}/company/season-comparison?aFrom=${aFrom}&aTo=${aTo}&bFrom=${bFrom}&bTo=${bTo}`),
  companyWhatIf: (farmId: string, body: unknown) =>
    post<WhatIfResult>(`/farms/${farmId}/company/what-if`, body),
  companyMachineRisk: (farmId: string, asOf?: string, lookbackDays = 365) => {
    const q = new URLSearchParams({ lookbackDays: String(lookbackDays) })
    if (asOf) q.set('asOf', asOf)
    return request<MachineRiskReport>(`/farms/${farmId}/company/machine-risk?${q}`)
  },
  companySustainability: (farmId: string, from: string, to: string) =>
    request<SustainabilityReport>(`/farms/${farmId}/company/sustainability?from=${from}&to=${to}`),
  whatIfPresets: (orgId: string) =>
    request<import('../types/api').WhatIfPreset[]>(`/organizations/${orgId}/analytics/whatif-presets`),
  createWhatIfPreset: (orgId: string, body: { name: string; params: import('../types/api').WhatIfParams; notes?: string | null }) =>
    post<import('../types/api').WhatIfPreset>(`/organizations/${orgId}/analytics/whatif-presets`, body),
  deleteWhatIfPreset: (orgId: string, presetId: string) =>
    request<void>(`/organizations/${orgId}/analytics/whatif-presets/${presetId}`, { method: 'DELETE' }),
  digestSchedules: (orgId: string) =>
    request<import('../types/api').DigestSchedule[]>(`/organizations/${orgId}/digest-schedules`),
  createDigestSchedule: (orgId: string, body: {
    farmId?: string | null
    name: string
    format: 'csv' | 'pdf'
    cadence: 'daily' | 'weekly'
    sendHourLocal: number
    dayOfWeek?: number | null
    recipientEmails: string[]
    enabled?: boolean
  }) => post<import('../types/api').DigestSchedule>(`/organizations/${orgId}/digest-schedules`, body),
  updateDigestSchedule: (orgId: string, scheduleId: string, body: Partial<{
    name: string
    format: 'csv' | 'pdf'
    cadence: 'daily' | 'weekly'
    sendHourLocal: number
    dayOfWeek: number | null
    recipientEmails: string[]
    enabled: boolean
  }>) => request<import('../types/api').DigestSchedule>(`/organizations/${orgId}/digest-schedules/${scheduleId}`, {
    method: 'PATCH',
    body: JSON.stringify(body),
  }),
  deleteDigestSchedule: (orgId: string, scheduleId: string) =>
    request<void>(`/organizations/${orgId}/digest-schedules/${scheduleId}`, { method: 'DELETE' }),
  digestDeliveries: (orgId: string, scheduleId: string) =>
    request<import('../types/api').DigestDelivery[]>(`/organizations/${orgId}/digest-schedules/${scheduleId}/deliveries`),
  runDigestNow: (orgId: string, scheduleId: string) =>
    post<import('../types/api').DigestDelivery>(`/organizations/${orgId}/digest-schedules/${scheduleId}/run-now`, {}),

  // Oil palm harvest & mill delivery enhancements
  harvestMillComparison: (farmId: string, from: string, to: string) =>
    request<import('../types/api').MillComparison[]>(`/farms/${farmId}/harvest/mills/comparison?from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}`),
  harvestSettlements: (farmId: string) =>
    request<import('../types/api').SettlementMatch[]>(`/farms/${farmId}/harvest/settlements`),
  recordHarvestSettlement: (
    farmId: string,
    body: { millTicketId: string; bankReference: string; settledOn: string; receivedIdr: number; notes?: string | null },
    idempotencyKey?: string,
  ) =>
    post<import('../types/api').SettlementMatch>(
      `/farms/${farmId}/harvest/settlements`,
      body,
      idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined,
    ),
  harvestDeliveriesCsvUrl: (farmId: string, from: string, to: string, millName?: string, blockId?: string) => {
    const q = new URLSearchParams({ from, to })
    if (millName && millName.trim()) q.set('millName', millName.trim())
    if (blockId && blockId.trim()) q.set('blockId', blockId.trim())
    return `${BASE}/farms/${farmId}/harvest/deliveries/export.csv?${q.toString()}`
  },
  harvestAdvisories: (farmId: string) =>
    request<import('../types/api').HarvestAdvisories>(`/farms/${farmId}/harvest/advisories`),
  peatWaterTableLogs: (farmId: string, blockId: string) =>
    request<import('../types/api').PeatWaterTableLog[]>(`/farms/${farmId}/blocks/${blockId}/peat-water-table`),
  recordPeatWaterTable: (
    farmId: string,
    blockId: string,
    body: { measuredOn: string; waterTableDepthCm: number; piezometerCode?: string | null; notes?: string | null },
    idempotencyKey?: string,
  ) =>
    post<import('../types/api').PeatWaterTableLog>(
      `/farms/${farmId}/blocks/${blockId}/peat-water-table`,
      body,
      idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined,
    ),
  listCropProtectionProducts: (
    organizationId: string,
    params?: { q?: string; cropCode?: string; asOf?: string },
  ) => {
    const q = new URLSearchParams()
    if (params?.q && params.q.trim()) q.set('q', params.q.trim())
    if (params?.cropCode && params.cropCode.trim()) q.set('cropCode', params.cropCode.trim())
    if (params?.asOf && params.asOf.trim()) q.set('asOf', params.asOf.trim())
    const suffix = q.toString() ? `?${q.toString()}` : ''
    return request<import('../types/api').CropProtectionProduct[]>(
      `/organizations/${organizationId}/crop-protection-products${suffix}`,
    )
  },
  createCropProtectionProduct: (
    organizationId: string,
    body: import('../types/api').CreateCropProtectionProductRequest,
    idempotencyKey?: string,
  ) =>
    post<import('../types/api').CropProtectionProduct>(
      `/organizations/${organizationId}/crop-protection-products`,
      body,
      idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined,
    ),
  checkZoneRotation: (farmId: string, zoneId: string, modeOfActionGroup?: string | null) => {
    const q = modeOfActionGroup ? `?modeOfActionGroup=${encodeURIComponent(modeOfActionGroup)}` : ''
    return request<import('../types/api').RotationCheck>(`/farms/${farmId}/zones/${zoneId}/treatments/rotation-check${q}`)
  },
  checkHerdRotation: (farmId: string, groupId: string, modeOfActionGroup?: string | null) => {
    const q = modeOfActionGroup ? `?modeOfActionGroup=${encodeURIComponent(modeOfActionGroup)}` : ''
    return request<import('../types/api').RotationCheck>(`/farms/${farmId}/animal-groups/${groupId}/treatments/rotation-check${q}`)
  },
  bioconversionProfiles: (farmId: string) =>
    request<import('../types/api').SubstrateProfile[]>(`/farms/${farmId}/bioconversion/profiles`),
  bioconversionUnits: (farmId: string) =>
    request<import('../types/api').SubstrateUnit[]>(`/farms/${farmId}/bioconversion/units`),
  createBioconversionUnit: (
    farmId: string,
    body: { code: string; name: string; unitType: string; capacityUnits?: number | null },
  ) =>
    post<import('../types/api').SubstrateUnit>(`/farms/${farmId}/bioconversion/units`, body),
  bioconversionBatches: (farmId: string, status?: string) => {
    const suffix = status ? `?status=${encodeURIComponent(status)}` : ''
    return request<import('../types/api').BioconversionBatch[]>(
      `/farms/${farmId}/bioconversion/batches${suffix}`,
    )
  },
  createBioconversionBatch: (
    farmId: string,
    body: {
      substrateUnitId: string
      profileVersionId: string
      batchCode: string
      startedOn: string
      substrateInputKg?: number | null
      substrateSourceNotes?: string | null
      unitCount?: number | null
      notes?: string | null
    },
    idempotencyKey?: string,
  ) =>
    post<import('../types/api').BioconversionBatch>(
      `/farms/${farmId}/bioconversion/batches`,
      body,
      idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined,
    ),
  bioconversionEvents: (farmId: string, batchId: string) =>
    request<import('../types/api').BioconversionEvent[]>(`/farms/${farmId}/bioconversion/batches/${batchId}/events`),
  recordBioconversionEvent: (
    farmId: string,
    batchId: string,
    body: {
      eventType: string
      occurredOn: string
      quantityKg?: number | null
      outputType?: string | null
      invItemId?: string | null
      invBinId?: string | null
      expiresOn?: string | null
      notes?: string | null
    },
    idempotencyKey?: string,
  ) =>
    post<import('../types/api').BioconversionEvent>(
      `/farms/${farmId}/bioconversion/batches/${batchId}/events`,
      body,
      idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined,
    ),
  bioconversionClimate: (farmId: string, unitId: string) =>
    request<import('../types/api').SubstrateClimateReading[]>(
      `/farms/${farmId}/bioconversion/units/${unitId}/climate`,
    ),
  recordBioconversionClimate: (
    farmId: string,
    unitId: string,
    body: {
      measuredAt: string
      tempC?: number | null
      rhPct?: number | null
      co2Ppm?: number | null
      substrateMoisturePct?: number | null
    },
    idempotencyKey?: string,
  ) =>
    post<import('../types/api').SubstrateClimateReading>(
      `/farms/${farmId}/bioconversion/units/${unitId}/climate`,
      body,
      idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined,
    ),
  colonies: (farmId: string) => request<import('../types/api').ColonyList>(`/farms/${farmId}/colonies`),
  splitColony: (farmId: string, colonyId: string, body: unknown, key: string) =>
    post<{ id: string }>(`/farms/${farmId}/colonies/${colonyId}/split`, body, { 'Idempotency-Key': key }),
  inspectColony: (farmId: string, colonyId: string, body: unknown, key: string) =>
    post<{ id: string }>(`/farms/${farmId}/colonies/${colonyId}/inspections`, body, { 'Idempotency-Key': key }),

  cohortLineage: (farmId: string, type: import('../types/api').CohortType, id: string) =>
    request<import('../types/api').CohortLineage>(`/farms/${farmId}/lineage/${type}/${id}`),

  assetPassport: (farmId: string, assetType: import('../types/api').PassportAssetType, assetId: string) =>
    request<import('../types/api').AssetPassport>(
      `/farms/${farmId}/passport/${assetType}/${assetId}`,
    ),
  parasiteControlCues: (farmId: string) =>
    request<import('../types/api').ParasiteCueList>(
      `/farms/${farmId}/livestock/parasite-control/cues`,
    ),
  parasiteControlSchedules: (farmId: string) =>
    request<import('../types/api').ParasiteSchedule[]>(
      `/farms/${farmId}/livestock/parasite-control/schedules`,
    ),
  saveParasiteSchedule: (
    farmId: string,
    body: {
      id: string
      groupId: string
      enabled: boolean
      intervalDays: number | null
      dueSoonDays?: number
      targetNote?: string | null
      paddockMoveEnabled?: boolean
      paddockMoveOffsetDays?: number | null
      seasonEnabled?: boolean
      seasonStartMonth?: number | null
      seasonStartDay?: number | null
      seasonEndMonth?: number | null
      seasonEndDay?: number | null
      seasonLabel?: string | null
    },
    idempotencyKey?: string,
  ) =>
    post<import('../types/api').ParasiteSchedule>(
      `/farms/${farmId}/livestock/parasite-control/schedules`,
      body,
      idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined,
    ),
  parasiteControlEvents: (farmId: string, groupId?: string) => {
    const q = groupId ? `?groupId=${encodeURIComponent(groupId)}` : ''
    return request<import('../types/api').ParasiteCueEvent[]>(
      `/farms/${farmId}/livestock/parasite-control/events${q}`,
    )
  },
  acknowledgeParasiteCue: (
    farmId: string,
    body: { id: string; groupId: string; cueKey: string; reason: string },
    idempotencyKey?: string,
  ) =>
    post<import('../types/api').ParasiteCueEvent>(
      `/farms/${farmId}/livestock/parasite-control/cues/acknowledge`,
      body,
      idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined,
    ),
  deferParasiteCue: (
    farmId: string,
    body: { id: string; groupId: string; cueKey: string; deferUntil: string; reason: string },
    idempotencyKey?: string,
  ) =>
    post<import('../types/api').ParasiteCueEvent>(
      `/farms/${farmId}/livestock/parasite-control/cues/defer`,
      body,
      idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined,
    ),
  lifecycleBlocks: (farmId: string) =>
    request<import('../types/api').AssetLifecycleDto[]>(`/farms/${farmId}/lifecycle/blocks`),
  updateBlock: (farmId: string, blockId: string, body: import('../types/api').AssetUpdateRequest) =>
    request<import('../types/api').AssetLifecycleDto>(`/farms/${farmId}/blocks/${blockId}`, { method: 'PATCH', body: JSON.stringify(body) }),
  lifecycleZones: (farmId: string) =>
    request<import('../types/api').AssetLifecycleDto[]>(`/farms/${farmId}/lifecycle/zones`),
  updateZone: (farmId: string, zoneId: string, body: import('../types/api').AssetUpdateRequest) =>
    request<import('../types/api').AssetLifecycleDto>(`/farms/${farmId}/zones/${zoneId}`, { method: 'PATCH', body: JSON.stringify(body) }),
  lifecycleWaterLines: (farmId: string) =>
    request<import('../types/api').AssetLifecycleDto[]>(`/farms/${farmId}/lifecycle/water-lines`),
  updateWaterLine: (farmId: string, lineId: string, body: import('../types/api').AssetUpdateRequest) =>
    request<import('../types/api').AssetLifecycleDto>(`/farms/${farmId}/water-lines/${lineId}`, { method: 'PATCH', body: JSON.stringify(body) }),
  activateDueBatches: (farmId: string) =>
    post<import('../types/api').BatchActivationResultDto>(`/farms/${farmId}/batches/activate-due`, {}),
  provisionDemoFarm: (organizationId: string) =>
    post<import('../types/api').DemoFarmResultDto>(`/organizations/${organizationId}/demo-farm`, {}),
  actuationOverview: (farmId: string) =>
    request<import('../types/actuation').ActuationOverview>(`/farms/${farmId}/actuation/overview`),
  toggleActuationRule: (farmId: string, ruleId: string, enabled: boolean) =>
    request<import('../types/actuation').ActuationRule>(`/farms/${farmId}/actuation/rules/${ruleId}/toggle`, {
      method: 'PATCH',
      body: JSON.stringify({ enabled }),
    }),
  dispatchActuationCommand: (farmId: string, body: unknown, idempotencyKey: string) =>
    post<import('../types/actuation').ActuationCommand>(`/farms/${farmId}/actuation/commands`, body, {
      'Idempotency-Key': idempotencyKey,
    }),
  actuationEmergencyStop: (farmId: string, body: unknown, idempotencyKey: string) =>
    post<import('../types/actuation').ActuationCommand>(`/farms/${farmId}/actuation/emergency-stop`, body, {
      'Idempotency-Key': idempotencyKey,
    }),
}
