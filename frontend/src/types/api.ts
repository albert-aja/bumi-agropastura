// Mirrors backend ApiDtos. Units: mm (depth), °C, m² (area), L/min (flow). null = unknown, never 0.
export type Json = Record<string, unknown>
export type Source = 'manual' | 'weather_api' | 'simulated' | 'iot_sensor'
export type Quality = 'measured' | 'imported' | 'estimated' | 'carried_forward' | 'missing'
export type WaterStatus = 'OK' | 'STRESS' | 'CRITICAL'
export type Severity = 'INFO' | 'WARNING' | 'CRITICAL'
export type AlertStatus = 'OPEN' | 'ACKNOWLEDGED' | 'RESOLVED'

export type Role = 'owner' | 'manager' | 'supervisor' | 'field_operator' | 'vet' | 'agronomist'

export interface Farm {
  id: string
  organizationId: string
  code: string
  name: string
  timezone: string
  role: Role
  latitude: number | null
  longitude: number | null
  elevationM: number | null
  utmSrid: number | null
  provinceCode: string | null
}

export interface FarmBenchmarkRow {
  farmId: string
  farmCode: string
  farmName: string
  zones: number
  mappedAreaHa: number | null
  activeAlerts: number
  alertsPer100Ha: number | null
  waterStressPct: number | null
  sensorStalenessPct: number | null
  completenessPct: number | null
}

export interface FarmBenchmark {
  asOfDate: string
  farmCount: number
  farms: FarmBenchmarkRow[]
}

export interface FarmTrendBucket {
  farmId: string
  farmCode: string
  farmName: string
  bucketStart: string
  bucketEnd: string
  bucketLabel: string
  alertsPer100Ha: number | null
  waterStressPct: number | null
  sensorStalenessPct: number | null
  completenessPct: number | null
}

export interface FarmBenchmarkTrends {
  granularity: string
  weeks: number
  fromDate: string
  toDate: string
  series: FarmTrendBucket[]
}

export interface ZoneAttribute {
  id: string
  zoneId: string
  effectiveFrom: string
  exposureIndex: number
  fCover: number
  notes: string | null
}

/** A count is null when it is not known: no zone measured, or the caller's scope hides that part. */
export interface FarmOverviewSummary {
  zoneCount: number
  totalAreaM2: number
  stressedZoneCount: number | null
  openAlertCount: number | null
  pendingRecommendationCount: number | null
}

export interface FarmOverview {
  farmId: string
  summary: FarmOverviewSummary
  zones: ZoneSummary[]
  alerts: Alert[] | null
  pendingRecommendations: IrrigationPlan[] | null
}

export interface ZoneSummary {
  id: string
  farmId: string
  farmName: string
  code: string
  name: string
  areaM2: number
  soilCode: string | null
  fieldCapacityMm: number | null
  wiltingPointMm: number | null
  cropCode: string | null
  stage: string | null
  latestSnapshotId: string | null
  latestRunId: string | null
  latestSnapshotDate: string | null
  latestClosingMm: number | null
  latestWaterStatus: WaterStatus | null
  openAlertCount: number
  activePhiUntilDate: string | null
}

export interface TraceEntry {
  seq: number
  step: string
  formula: string
  inputs: Json
  outputs: Json
  note: string
}

export interface TraceValue {
  value: number | null
  unit: string | null
  source: string | null
  quality: string | null
}

export interface TraceStepV2 {
  seq: number
  step: string
  formula: string
  inputs: Record<string, TraceValue>
  flagsApplied: string[]
  outputValue: number | null
  unit: string | null
  note: string | null
}

export interface Snapshot {
  id: string
  runId: string
  zoneId: string
  snapshotDate: string
  acceptanceStatus: 'accepted' | 'incomplete'
  latestAccepted: boolean
  openingMm: number | null
  closingMm: number | null
  waterStatus: WaterStatus | null
  plannedIrrigationMm: number | null
  actualIrrigationMm: number | null
  effectiveIrrigationMm: number | null
  outputs: Json
  completeness: Json
  activeFlags: Json
  trace: (TraceEntry | TraceStepV2)[]
  inputs: Json
  moduleVersion: number
  surfaceDepletionCloseMm: number | null
}

export interface InputRef {
  refType: string
  refId: string | null
  detail: Json | null
}

export interface RunDetail {
  runId: string
  moduleKey: string
  moduleVersion: number
  subjectType: string
  subjectId: string
  calcDate: string
  status: string
  outputs: Json
  activeFlags: Json
  completeness: Json
  traceVersion: number
  traceSteps: (TraceEntry | TraceStepV2)[]
  inputRefs: InputRef[]
  unconfirmedValues: boolean
}

export interface Treatment {
  id: string
  zoneId: string
  productName: string
  appliedAt: string
  appliedDate: string
  phiDays: number
  phiUntilDate: string
  notes: string | null
  invLotId: string | null
  invLotCode: string | null
  invLedgerId: string | null
  quantityUsed: number | null
  uomCode: string | null
  ppeChecklist: Record<string, boolean> | null
  reiHours: number | null
  reentryAllowedAt: string | null
  reiActive: boolean
  productVersionId?: string | null
  modeOfActionGroup?: string | null
  rotationWarning?: RotationWarning | null
}

export interface TreatmentList {
  activePhiUntilDate: string | null
  treatments: Treatment[]
}

export interface AlertTransition {
  id: string
  alertId: string
  fromStatus: AlertStatus | null
  toStatus: AlertStatus
  actorUserId: string | null
  reason: string | null
  createdAt: string
}

export interface Alert {
  id: string
  /** null for a farm-level alert, such as a fertilizer batch near its expiry date */
  zoneId: string | null
  code: string
  severity: Severity
  status: AlertStatus
  message: string
  details: Json
  firstSeenDate: string
  lastSeenDate: string
  occurrenceCount: number
  resolvedAt: string | null
  /** the calculation run that last raised it, null for an alert no run raised */
  lastRunId: string | null
}

export interface Fix {
  ts: string
  lat: number
  lon: number
  accuracyM: number | null
}

/** An animal collar or tractor tracker; latest is null until it has sent a fix. */
export interface Tracker {
  deviceId: string
  kind: 'animal' | 'tractor'
  subjectId: string
  label: string
  latest: Fix | null
  batteryV: number | null
  stale: boolean
  outside: boolean
  immobile?: boolean
  stationaryMinutes?: number | null
  lastKnownFixAt?: string | null
  lastLat?: number | null
  lastLon?: number | null
  accuracyM?: number | null
  source?: string | null
  rainingOutsideCue?: boolean
  rainMmWindow?: number | null
  rainSource?: string | null
  outsideShelter?: boolean | null
}

/** An alert in the cross-farm action queue. The client sets farmId on load: the API lists alerts per farm. */
export interface QueueAlert extends Alert {
  farmId?: string
}

export interface RunResult {
  runId: string
  status: 'completed' | 'incomplete' | 'failed'
  replayed: boolean
  errorDetail: string | null
  supersedesRunId: string | null
  snapshot: Snapshot | null
  openAlerts: Alert[]
}

/** POST irrigation-plans/{planId}/cancel. */
export interface IrrigationPlanCancelRequest {
  reason?: string | null
}

/** POST irrigation-plans/{planId}/reject. */
export interface IrrigationPlanRejectRequest {
  reason: string
}

/** POST irrigation-plans/{planId}/replace. */
export interface IrrigationPlanReplaceRequest {
  irrigationLineId: string | null
  planDate: string
  plannedDepthMm: number
  startTime: string | null
  durationMin: number | null
  note: string | null
  reason: string
}

export interface CandidateLine {
  lineId: string
  code: string
  flowLMin: number | null
  estimatedDurationMin: number | null
}

export interface IrrigationPlan {
  id: string
  zoneId: string
  irrigationLineId: string | null
  planDate: string
  plannedDepthMm: number
  startTime: string | null
  durationMin: number | null
  status: string
  source: string
  sourceSnapshotId: string | null
  note: string | null
  approvedBy: string | null
  approvedAt: string | null
  rejectedBy: string | null
  rejectedAt: string | null
  rejectReason: string | null
  cancelledBy: string | null
  cancelledAt: string | null
  cancelReason: string | null
  supersededByPlanId: string | null
  supersededBy: string | null
  supersededAt: string | null
  replaceReason: string | null
  candidateLines: CandidateLine[]
}

export interface CropStageForecast {
  stage: string
  expectedOn: string
}

export interface CropStageTimeline {
  zoneId: string
  zoneCode: string
  zoneName: string
  cropProfileVersionId: string
  cropCode: string
  currentStage: string
  batchStartDate: string
  stageUpdatedOn: string | null
  lifecycle: string[]
  durationsDays: Record<string, number>
  upcoming: CropStageForecast[]
}

export interface IrrigationEvent {
  id: string
  zoneId: string
  irrigationLineId: string
  planId: string | null
  eventDate: string
  durationMin: number
  volumeL: number | null
  source: string
  quality: string
  voided: boolean
}

export interface CropObservation {
  id: string
  zoneId: string
  ecMsCm: number | null
  ph: number | null
  doMgL: number | null
  waterTempC: number | null
  problem: string | null
  severity: string | null
  note: string | null
  observedAt: string
  correctsId?: string | null
  voided?: boolean | null
}

export interface HarvestReport {
  id: string
  zoneId: string
  quantity: number
  uom: string
  grade: string | null
  note: string | null
  observedAt: string
  correctsId?: string | null
  voided?: boolean | null
}

export interface WeatherForecastDayDto {
  date: string
  rainMm: number | null
  rainProbPct: number | null
  tempMaxC: number | null
  tempMinC: number | null
  rhMeanPct: number | null
  windMaxKmh: number | null
  et0FaoMm: number | null
  weatherCode: number | null
}

export interface WeatherForecastHourDto {
  time: string
  rainMm: number | null
  rainProbPct: number | null
  windKmh: number | null
}

export interface WeatherForecastResponseDto {
  farmId: string
  hasCoordinates: boolean
  provider: string
  fetchedAt: string | null
  lastStatus: 'ok' | 'failed' | 'skipped_no_coords' | null
  lastError: string | null
  days: WeatherForecastDayDto[]
  hours: WeatherForecastHourDto[]
}

export interface ReadingRequest {
  zoneId: string
  readingDate: string
  rainfallMm: number | null
  rainfallSource: Source
  rainfallQuality: Quality
  tempMaxC: number | null
  tempMaxSource: Source
  tempMaxQuality: Quality
  et0Mm: number | null
  et0Source: Source
  et0Quality: Quality
  soilMoistureMm: number | null
  soilMoistureSource: Source | null
  soilMoistureQuality: Quality | null
  tempMinC?: number | null
  tempMinSource?: Source | null
  tempMinQuality?: Quality | null
  rhMeanPct?: number | null
  rhMeanSource?: Source | null
  rhMeanQuality?: Quality | null
  et0ForecastMm?: number | null
  et0ForecastSource?: Source | null
  et0ForecastQuality?: Quality | null
}

export interface Attachment {
  targetType: string
  targetId: string
  targetName: string
  /** null for zone/pump attachments without a meter role */
  meterRole: string | null
  from: string
  installLat?: number | null
  installLon?: number | null
  landmarkNote?: string | null
}

export interface Device {
  id: string
  serial: string
  name: string
  typeCode: string
  status: string
  simulated: boolean
  attachment: Attachment | null
  lastSeenAt: string | null
  lastBatteryV: number | null
}

export interface BatteryHour {
  at: string
  volts: number
}

export interface SensorReading {
  channel: string
  unit: string
  value: number
  ts: string
  stale: boolean
  level: 'ok' | 'warning' | 'critical' | 'none'
  kind: 'value' | 'total' | 'flag'
}

export interface SensorPlace {
  targetType: string
  targetId: string
  name: string
  level: 'ok' | 'warning' | 'critical' | 'none'
  sensors: number
  /** a value with a warning limit that an attached sensor should send is not fresh */
  missing: boolean
  readings: SensorReading[]
}

/** One period of a chart. A gap has every value null. */
export interface SensorPoint {
  start: string
  mean: number | null
  min: number | null
  max: number | null
  total: number | null
  minutesOn: number | null
}

export interface SensorHistory {
  channel: string
  unit: string
  kind: 'value' | 'total' | 'flag'
  period: 'hour' | 'day'
  points: SensorPoint[]
}

export interface DewPointHour {
  hourStart: string | null
  tempC: number | null
  rhPct: number | null
  minTempC: number | null
  dewPointC: number | null
  depressionC: number | null
  risk: boolean | null
  skipped: string | null
}

export interface DewPointDiagnostic {
  calcDate: string | null
  acceptanceStatus: string
  minDepressionC: number | null
  riskHours: number | null
  marginC: number | null
  hours: DewPointHour[]
}

export interface ResidualDay {
  date: string | null
  measuredMm: number | null
  predictedMm: number | null
  residualMm: number | null
}

export interface ResidualDiagnostic {
  calcDate: string | null
  acceptanceStatus: string
  pairedDays: number | null
  windowDays: number | null
  biasMm: number | null
  noiseMm: number | null
  persistenceThresholdMm: number | null
  days: ResidualDay[]
}

export interface ZoneTelemetryDiagnostics {
  dewPoint: DewPointDiagnostic | null
  residual: ResidualDiagnostic | null
}

export interface AttachmentHistory {
  id: string
  targetType: string
  targetId: string
  targetName: string | null
  meterRole: string | null
  attachedFrom: string | null
  attachedTo: string | null
  status: 'active' | 'ended' | 'cancelled'
  installLat?: number | null
  installLon?: number | null
  landmarkNote?: string | null
}

export interface PaddockAlert {
  id: string
  animalId: string | null
  animalTag: string | null
  paddockName: string | null
  severity: string
  status: string
  message: string
  openedAt: string | null
  resolvedAt: string | null
  resolutionReason: string | null
  autoResolved: boolean
}

export interface Tank {
  id: string
  code: string
  name: string
  contents: 'water' | 'fuel'
  capacityL: number | null
}

export interface ColdRoom {
  id: string
  code: string
  name: string
}

export interface Pump {
  id: string
  code: string
  name: string
}

export interface DeviceHealth {
  id: string
  serial: string
  typeCode: string
  attachment: Attachment | null
  lastSeenAt: string | null
  lastBatteryV: number | null
  simulated: boolean
  stale: boolean
  batteryRunwayDays: number | null
  batterySlopeVPerDay: number | null
  evaluatedAt: string | null
  batteryCurrent: boolean
  alertCodes: string[] | null
  batteryServiceDue: boolean
  batterySeries: BatteryHour[]
  batteryVMin: number | null
}

// ------------------------------------------------------------------ GIS Phase 1A

export interface GisSummary {
  farmId: string
  utmSrid: number | null
  enforceNonOverlappingZones: boolean
  bbox: number[] | null
  featureCounts: Record<string, number>
  layerCount: number
}

export interface HierarchyNode {
  id: string
  farmId: string
  parentId: string | null
  nodeType: string
  code: string
  name: string
  linkedTable: string | null
  linkedId: string | null
  metadata: Json
  active: boolean
}

export interface SpatialAsset {
  id: string
  farmId: string
  hierarchyNodeId: string | null
  assetCategory: string
  code: string
  name: string
  linkedTable: string | null
  linkedId: string | null
  attributes: Json
  status: string
  createdAt: string
}

export interface FeatureVersion {
  id: string
  farmId: string
  subjectType: string
  subjectId: string
  version: number
  current: boolean
  validDuring: string
  geometry: Json
  geomType: string
  sourceSrid: number
  calcSrid: number | null
  areaM2: number | null
  perimeterM: number | null
  lengthM: number | null
  centroidLon: number | null
  centroidLat: number | null
  sourceType: string
  importId: string | null
  changeReason: string | null
  createdBy: string | null
  createdAt: string
  areaDiscrepancyPct: number | null
}

export interface ZoneAreaSyncResult {
  zoneId: string
  previousAreaM2: number
  newAreaM2: number
  featureVersionId: string
}

export interface SpatialLayer {
  id: string
  farmId: string
  code: string
  nameKey: string
  layerGroup: string
  sourceKind: string
  styleJson: Json
  zOrder: number
  defaultVisible: boolean
  minZoom: number
  maxZoom: number
}

export interface MeasureResult {
  geomType: string
  calcSrid: number | null
  method: string
  areaM2: number | null
  areaHa: number | null
  perimeterM: number | null
  lengthM: number | null
}

export interface SpatialSearchResult {
  subjectType: string
  subjectId: string
  code: string | null
  name: string | null
  category: string | null
  centroidLon: number | null
  centroidLat: number | null
  areaM2: number | null
}

export interface ImportValidationIssue {
  featureIndex: number
  severity: string
  code: string
  message: string
}

export interface ImportSummary {
  id: string
  farmId: string
  fileName: string
  format: string
  detectedSrid: number | null
  targetType: string
  status: string
  featureCount: number
  validCount: number
  errorCount: number
  validationReport: ImportValidationIssue[]
  uploadedBy: string
  committedAt: string | null
  revertedAt: string | null
  createdAt: string
  previewFeatures: Json[]
}

// ------------------------------------------------------------------ GIS Phase 2 (GeoJSON & Requests)

export interface GeoJsonGeometry {
  type: string
  coordinates: unknown
}

export interface GeoJsonFeature {
  type: 'Feature'
  id?: string
  geometry: GeoJsonGeometry | null
  properties: Json
}

export interface GeoJsonFeatureCollection {
  type: 'FeatureCollection'
  features: GeoJsonFeature[]
}

export interface FeatureVersionCreateRequest {
  geometry: GeoJsonGeometry
  sourceSrid?: number
  sourceType?: string
  changeReason?: string
}

export interface SpatialAssetCreateRequest {
  hierarchyNodeId?: string | null
  assetCategory: string
  code: string
  name: string
  linkedTable?: string | null
  linkedId?: string | null
  attributes?: Json
  status?: string
  geometry?: GeoJsonGeometry | null
  sourceSrid?: number
  sourceType?: string
}

export interface MeasureRequest {
  geometry: GeoJsonGeometry
  sourceSrid?: number
}

export interface ImportCommitRequest {
  codeField?: string
  nameField?: string
  categoryField?: string
  linkExistingByCode: boolean
  updateExistingGeometry: boolean
  defaultCategory?: string
  changeReason?: string
  newZoneSoilProfileVersionId?: string
}

// ------------------------------------------------------------------ GIS Phase 3 (Hydraulics & Flora Spatial)

export interface WaterSource {
  id: string
  farmId: string
  code: string
  name: string
  sourceType: string
  capacityM3: number | null
  reliableFlowLMin: number | null
  status: string
  spatialAssetId: string | null
  metadata: Json
  createdAt: string
}

export interface HydraulicAlert {
  id: string
  code: string
  severity: string
  status: string
  message: string
  lastSeenDate: string
}

export interface HydraulicNode {
  id: string
  farmId: string
  nodeKind: string
  code: string
  name: string
  linkedTable: string | null
  linkedId: string | null
  spatialAssetId: string | null
  elevationM: number | null
  status: string
  geometry: Json | null
  centroidLon: number | null
  centroidLat: number | null
  metadata: Json
  alerts: HydraulicAlert[]
}

export interface HydraulicEdge {
  id: string
  farmId: string
  code: string
  name: string
  edgeKind: string
  fromNodeId: string
  toNodeId: string
  linkedIrrigationLineId: string | null
  spatialAssetId: string | null
  diameterMm: number | null
  ratedFlowLMin: number | null
  allocationFraction: number | null
  status: string
  geometry: Json | null
  metadata: Json
  alerts: HydraulicAlert[]
}

export interface HydraulicNetwork {
  farmId: string
  waterSources: WaterSource[]
  nodes: HydraulicNode[]
  edges: HydraulicEdge[]
  connectedZoneIds: string[]
  unconnectedZoneIds: string[]
}

export interface HydraulicTrace {
  farmId: string
  rootNodeId: string
  direction: string
  upstreamNodeIds: string[]
  downstreamNodeIds: string[]
  traversedEdgeIds: string[]
  reachedZoneIds: string[]
}

export interface FloraZoneSpatial {
  zoneId: string
  code: string
  name: string
  areaM2: number | null
  gisAreaM2: number | null
  hasGeometry: boolean
  featureVersionId: string | null
  centroidLon: number | null
  centroidLat: number | null
  geometry: Json | null
  snapshotId: string | null
  runId: string | null
  snapshotDate: string | null
  waterStatus: string | null
  openingMm: number | null
  closingMm: number | null
  plannedIrrigationMm: number | null
  actualIrrigationMm: number | null
  effectiveIrrigationMm: number | null
  planActualDeltaMm: number | null
  effectiveEfficiencyPct: number | null
  hydraulicallyConnected: boolean
  connectedWaterSourceCount: number
}

export interface FloraSpatialSummary {
  farmId: string
  asOfDate: string | null
  metricDateMode: string
  totalZones: number
  mappedZones: number
  connectedZones: number
  zonesWithSnapshot: number
  statusCounts: Record<string, number>
  totalPlannedMm: number
  totalActualMm: number
  totalEffectiveMm: number
  deficitZoneIds: string[]
  coverageGapZoneIds: string[]
  zones: FloraZoneSpatial[]
}

export interface WaterSourceCreateRequest {
  code: string
  name: string
  sourceType: string
  capacityM3?: number | null
  reliableFlowLMin?: number | null
  status?: string
  spatialAssetId?: string | null
  metadata?: Json
}

export interface HydraulicNodeCreateRequest {
  nodeKind: string
  code: string
  name: string
  linkedTable?: string | null
  linkedId?: string | null
  spatialAssetId?: string | null
  elevationM?: number | null
  status?: string
  metadata?: Json
}

export interface HydraulicEdgeCreateRequest {
  code: string
  name: string
  edgeKind: string
  fromNodeId: string
  toNodeId: string
  linkedIrrigationLineId?: string | null
  spatialAssetId?: string | null
  diameterMm?: number | null
  ratedFlowLMin?: number | null
  allocationFraction?: number | null
  status?: string
  metadata?: Json
}

// ------------------------------------------------------------------ GIS Phase 4 (Terrain & Environmental Intelligence)

export interface TerrainDataset {
  id: string
  farmId: string
  code: string
  name: string
  datasetKind: string
  sourceProvider: string
  format: string
  sourceSrid: number
  verticalDatum: string
  resolutionM: number | null
  minElevationM: number | null
  maxElevationM: number | null
  sourceUri: string | null
  tileUrlTemplate: string | null
  status: string
  metadata: Json
  createdAt: string
}

export interface SpatialProcessingRun {
  id: string
  farmId: string
  pipelineKey: string
  pipelineVersion: string
  sourceDatasetId: string | null
  status: string
  attemptCount: number
  maxAttempts: number
  configJson: Json
  resultSummary: Json
  errorDetail: string | null
  requestedBy: string | null
  startedAt: string | null
  finishedAt: string | null
  createdAt: string
}

export interface ZoneTerrainStat {
  id: string
  farmId: string
  runId: string
  terrainDatasetId: string
  zoneId: string
  code: string | null
  name: string | null
  spatialFeatureVersionId: string | null
  current: boolean
  centroidLon: number | null
  centroidLat: number | null
  geometry: Json | null
  elevationMinM: number | null
  elevationMaxM: number | null
  elevationMeanM: number | null
  elevationReliefM: number | null
  slopeMeanDeg: number | null
  slopeMaxDeg: number | null
  slopeMeanPct: number | null
  slopeClass: string | null
  aspectMeanDeg: number | null
  aspectCardinal: string | null
  twiMean: number | null
  twiMax: number | null
  flowAccumulationMax: number | null
  drainageClass: string | null
  runoffRiskClass: string | null
  sampleCount: number
  samplingMethod: string
  createdAt: string
}

export interface FarmTerrainSummary {
  farmId: string
  activeDatasetId: string | null
  activeDatasetCode: string | null
  activeTileUrlTemplate: string | null
  activeRunId: string | null
  totalZones: number
  analyzedZones: number
  elevationMinM: number | null
  elevationMaxM: number | null
  elevationMeanM: number | null
  slopeMeanDeg: number | null
  slopeClassCounts: Record<string, number>
  drainageClassCounts: Record<string, number>
  runoffRiskCounts: Record<string, number>
  highRunoffZoneIds: string[]
  waterloggingProneZoneIds: string[]
  zones: ZoneTerrainStat[]
}

export interface TerrainDatasetCreateRequest {
  code: string
  name: string
  datasetKind: string
  sourceProvider: string
  format: string
  sourceSrid?: number
  verticalDatum?: string
  resolutionM?: number | null
  minElevationM?: number | null
  maxElevationM?: number | null
  sourceUri?: string | null
  tileUrlTemplate?: string | null
  status?: string
  metadata?: Json
}

export interface TerrainRunCreateRequest {
  datasetId: string
  configJson?: Json
}

// ------------------------------------------------------------------ GIS Phase 5 (Satellite & Remote Sensing)

export interface SatelliteObservation {
  id: string
  farmId: string
  sceneId: string
  satellite: string
  productLevel: string
  observationDate: string
  acquiredAt: string | null
  cloudCoverPct: number | null
  resolutionM: number
  stacItemUrl: string | null
  sourceUri: string | null
  tileUrlTemplate: string | null
  processingStatus: string
  metadata: Json
  createdAt: string
}

export interface VegetationIndexResult {
  id: string | null
  farmId: string
  observationId: string | null
  runId: string | null
  zoneId: string
  code: string | null
  name: string | null
  spatialFeatureVersionId: string | null
  observationDate: string | null
  latest: boolean
  observationQuality: string
  validPixelRatio: number | null
  cloudMaskedPct: number | null
  ndviMean: number | null
  ndviMin: number | null
  ndviMax: number | null
  ndviStd: number | null
  ndwiMean: number | null
  ndwiMin: number | null
  ndwiMax: number | null
  eviMean: number | null
  eviMin: number | null
  eviMax: number | null
  suggestedFCover: number | null
  advisoryNote: string | null
  sampleCount: number
  centroidLon: number | null
  centroidLat: number | null
  geometry: Json | null
}

export interface FarmSatelliteSummary {
  farmId: string
  observationDate: string | null
  availableDates: string[]
  observationId: string | null
  sceneId: string | null
  satellite: string | null
  cloudCoverPct: number | null
  resolutionM: number | null
  totalZones: number
  validZones: number
  partialCloudZones: number
  unavailableZones: number
  meanNdvi: number | null
  meanNdwi: number | null
  meanEvi: number | null
  zones: VegetationIndexResult[]
}

export interface SatelliteZoneDelta {
  zoneId: string
  code: string | null
  name: string | null
  qualityA: string | null
  qualityB: string | null
  comparable: boolean
  ndviA: number | null
  ndviB: number | null
  ndviDelta: number | null
  ndwiA: number | null
  ndwiB: number | null
  ndwiDelta: number | null
  eviA: number | null
  eviB: number | null
  eviDelta: number | null
  centroidLon: number | null
  centroidLat: number | null
  geometry: Json | null
}

export interface SatelliteComparison {
  farmId: string
  dateA: string
  dateB: string
  totalZones: number
  comparableZones: number
  zones: SatelliteZoneDelta[]
}

export interface SatelliteObservationCreateRequest {
  sceneId: string
  satellite: string
  productLevel?: string
  observationDate: string
  acquiredAt?: string | null
  cloudCoverPct?: number | null
  resolutionM?: number | null
  stacItemUrl?: string | null
  sourceUri?: string | null
  tileUrlTemplate?: string | null
  bandSamplesJson?: Json | null
  metadata?: Json
}

export interface SatelliteRunCreateRequest {
  observationId: string
  configJson?: Json
}

// ------------------------------------------------------------------ GIS Phase 6 (Farm Digital Twin)

export interface DigitalTwinInsight {
  code: string
  severity: string
  zoneId: string
  zoneCode: string | null
  domain: string
  metrics: Json
}

export interface DigitalTwinZone {
  zoneId: string
  code: string
  name: string
  blockCode: string | null
  areaM2: number | null
  gisAreaM2: number | null
  featureVersionId: string | null
  geometryVersion: number | null
  centroidLon: number | null
  centroidLat: number | null
  geometry: Json | null
  cropCode: string | null
  cropStage: string | null
  batchStatus: string | null
  runId: string | null
  snapshotDate: string | null
  waterStatus: string | null
  openingMm: number | null
  closingMm: number | null
  plannedIrrigationMm: number | null
  actualIrrigationMm: number | null
  effectiveIrrigationMm: number | null
  rainfallMm: number | null
  tempMaxC: number | null
  et0Mm: number | null
  activeAlertCount: number
  hydraulicallyConnected: boolean
  connectedWaterSourceCount: number
  elevationMeanM: number | null
  slopeMeanDeg: number | null
  slopeClass: string | null
  drainageClass: string | null
  runoffRiskClass: string | null
  satelliteDate: string | null
  satelliteQuality: string | null
  ndviMean: number | null
  ndwiMean: number | null
  eviMean: number | null
  suggestedFCover: number | null
  attachedDeviceCount: number
  conditionBand: string
}

export interface DigitalTwinState {
  farmId: string
  farmCode: string
  farmName: string
  utmSrid: number | null
  asOfDate: string
  totalZones: number
  mappedZones: number
  activeBatchZones: number
  connectedZones: number
  zonesWithFlora: number
  zonesWithTerrain: number
  zonesWithValidSatellite: number
  totalActiveAlerts: number
  totalAttachedDevices: number
  conditionCounts: Record<string, number>
  insights: DigitalTwinInsight[]
  zones: DigitalTwinZone[]
}

export interface DigitalTwinTimelineEvent {
  eventDate: string
  category: string
  subjectCode: string
  eventCode: string
  detail: string | null
}

export interface DigitalTwinTimeline {
  farmId: string
  availableDates: string[]
  events: DigitalTwinTimelineEvent[]
}

export interface DigitalTwinZoneDelta {
  zoneId: string
  code: string
  name: string
  geometryChanged: boolean
  areaDeltaM2: number | null
  cropStageA: string | null
  cropStageB: string | null
  waterStatusA: string | null
  waterStatusB: string | null
  closingDeltaMm: number | null
  ndviA: number | null
  ndviB: number | null
  ndviDelta: number | null
  alertDelta: number
}

export interface DigitalTwinComparison {
  farmId: string
  dateA: string
  dateB: string
  totalZones: number
  geometryChangedZones: number
  zones: DigitalTwinZoneDelta[]
}

export type DigitalTwinBenchmarkDirection = 'higher' | 'lower' | 'info'

export interface DigitalTwinBenchmarkFarm {
  farmId: string
  farmCode: string
  farmName: string
  reference: boolean
  /** null = unknown (zero denominator or missing inputs), never 0 */
  kpis: Record<string, number | null>
  /** 1 = best; null = unranked (informational KPI or unknown value) */
  ranks: Record<string, number | null>
}

export interface DigitalTwinBenchmark {
  referenceFarmId: string
  asOfDate: string
  kpiOrder: string[]
  kpiDirection: Record<string, DigitalTwinBenchmarkDirection>
  medians: Record<string, number | null>
  farms: DigitalTwinBenchmarkFarm[]
  /** farms eligible for the comparison (reference included), before the server's 25-farm cap */
  totalPeerFarms: number
  truncated: boolean
}

export interface IrrigationLine { id: string; zoneId: string; lineId: string; code: string; name: string }
export interface FertBatch {
  id: string; batchCode: string; form: string; uomCode: string; disposition: string
  onHandBulk: number; reservedInternal: number; reservedCommercial: number; availableBulk: number
  unitCost: number | null; yieldPct: number | null
  estimatedNPct: number | null; estimatedPPct: number | null; estimatedKPct: number | null; expiresOn: string | null
  pkUnit: string | null
}
export interface NutrientCredit {
  id: string
  blockId: string
  /** Null when manure or digestate was spread without a batch; {@link manureLotId} is then set. */
  batchId: string | null
  manureLotId: string | null
  creditDate: string
  estimatedNKg: number | null
  estimatedPKg: number | null
  estimatedKKg: number | null
  basis: string
  pkUnit: string | null
}
export interface SoilTest {
  id: string
  zoneId: string
  sampleDate: string
  ecEDsM: number | null
  availableNKgHa: number | null
  availablePKgHa: number | null
  availableKKgHa: number | null
  organicNKgHa: number | null
  sampleDepthCm: number | null
  bulkDensityGCm3: number | null
  inputUnit: string | null
  pkBasis: string | null
  source: string
  quality: string
  notes: string | null
}
export interface GddSummary {
  runId: string | null
  date: string | null
  skipped: boolean
  incomplete: boolean
  gddDay: number | null
  gddCum: number | null
  targetGdd: number | null
  remainingGdd?: number | null
  estimatedHarvestDate?: string | null
  flags: string[]
  missing: string[]
}

export interface VpdSummary {
  runId: string | null
  date: string | null
  incomplete: boolean
  esKpa: number | null
  eaKpa: number | null
  vpdKpa: number | null
  resultQuality: string | null
  flags: string[]
  missing: string[]
}

export interface DiseaseSummary {
  runId: string | null
  date: string | null
  skipped: boolean
  incomplete: boolean
  profileCode: string | null
  riskIndex: number | null
  wetHours: number | null
  validHours: number | null
  flags: string[]
  missing: string[]
}

export interface YieldSummary {
  runId: string | null
  date: string | null
  incomplete: boolean
  relativeYieldRatio: number | null
  forecastYieldKgHa: number | null
  forecastTotalYieldKg: number | null
  heatPenaltyFraction: number | null
  flags: string[]
  missing: string[]
}

export interface ZoneAgronomy {
  zoneId: string
  batchId: string | null
  placeholder: boolean
  gdd: GddSummary | null
  vpd: VpdSummary | null
  disease: DiseaseSummary | null
  yield: YieldSummary | null
}

export interface ZoneNutrientBalance {
  zoneId: string
  date: string | null
  runId: string | null
  nCloseKgHa: number | null
  pCloseKgHa: number | null
  kCloseKgHa: number | null
  nOrgCloseKgHa: number | null
  actualUptakeNKgHa: number | null
  actualUptakePKgHa: number | null
  actualUptakeKKgHa: number | null
  shortfallNKgHa: number | null
  shortfallPKgHa: number | null
  shortfallKKgHa: number | null
  nLeachedKgHa: number | null
  creditNKgHa: number | null
  creditPKgHa: number | null
  creditKKgHa: number | null
  appliedNKgHa: number | null
  appliedPKgHa: number | null
  appliedKKgHa: number | null
  activeFlags: string[]
}
export interface Npk {
  n: number
  p: number
  k: number
}
export interface BlockBalance {
  blockId: string
  asOf: string
  status: string
  baselineDate: string | null
  baseline: Npk | null
  homemade: Npk
  nitrogenLostKg: number
  purchased: Npk
  removed: Npk
  closing: Npk | null
}
export interface NutrientEntry {
  id: string
  blockId: string
  zoneId?: string | null
  kind: string
  entryDate: string
  nKg: number
  pKg: number
  kKg: number
  note: string | null
  voided: boolean
  pkUnit: string | null
  sourceType?: string | null
  sourceId?: string | null
  isPlaceholder?: boolean
  autoFed?: boolean
}
export interface NpkFeedReconcileResult {
  postedStock: number
  postedHarvest: number
  skippedIncomplete: number
  skippedMissingCoefficient: number
  skippedNonMass: number
  skippedNoBlock: number
  alreadyLinked: number
}
export interface PlanCoverage {
  id: string
  blockId: string
  season: string
  startsOn: string
  endsOn: string
  status: string
  planned: Npk
  supplied: Npk
  held: Npk
  shortfall: Npk
  covered: boolean
}
export interface FertPolicy {
  id: string | null
  version: number | null
  effectiveFrom: string | null
  minDaysSolid: number
  minDaysLiquid: number
  maxTemperatureC: number
  maxMoisturePct: number
  maxCnRatio: number
  nLossPctSolid: number
  nLossPctLiquid: number
  reviewerName: string | null
  reviewedOn: string | null
  note: string | null
  isDefault: boolean
  reviewed: boolean
}
export interface FertPolicyOverview {
  current: FertPolicy
  history: FertPolicy[]
  canEdit: boolean
}
export interface BlockHold {
  id: string
  batchId: string
  batchCode: string
  blockId: string
  outstanding: number
  uomCode: string
  neededBy: string | null
}
export interface FertAvailability {
  batchId: string; batchCode: string; skuId: string | null; skuCode: string | null
  availableBulk: number | null; availablePacks: number | null; uomCode: string; unitCost: number | null
  expiresOn: string | null; labCertificateRef: string | null
  labNPct: number | null; labPPct: number | null; labKPct: number | null
}
export interface InvWarehouse { id: string; code: string; name: string }
export interface InvBin { id: string; warehouseId: string; code: string }
export interface InvItem {
  id: string
  code: string
  name: string
  category: string
  uomCode: string
  reorderThreshold: number | null
  cropProtectionProductId?: string | null
  cropProtectionProductCode?: string | null
  cropProtectionProductName?: string | null
  cropProtectionActiveIngredient?: string | null
  cropProtectionVersionId?: string | null
  defaultPhiDays?: number | null
  defaultReiHours?: number | null
  modeOfActionGroup?: string | null
}
export interface InvStock { itemId: string; code: string; name: string; uomCode: string; onHand: number; expired: number; reserved: number; available: number; reorderThreshold: number | null; lowStock: boolean }
export interface InvLot {
  lotId: string
  lotCode: string
  expiresOn: string | null
  expired: boolean
  onHand: number
  unitCostIdr: number | null
  currency: string | null
  blocked?: boolean
  blockReason?: 'manual' | 'trace_lot' | 'RETRO_PHI_HOLD' | 'PHI_HOLD' | null
}
export interface InvReservation { id: string; itemId: string; quantity: number; fulfilledQuantity: number; referenceType: string; referenceId: string; status: string }
export interface InvMovement {
  id: string
  itemId: string
  itemCode: string
  itemName: string
  lotId: string
  lotCode: string
  binId: string
  binCode: string
  warehouseName: string
  movementType: string
  quantity: number
  uomCode: string
  referenceType: string | null
  referenceId: string | null
  reason: string | null
  createdAt: string
  unitCostIdr: number | null
  totalCostIdr: number | null
  currency: string | null
}
export interface InvAllocation {
  lotId: string
  binId: string
  quantity: number
  unitCostIdr: number | null
  totalCostIdr: number | null
}
export interface InvIssueResult {
  referenceId: string
  allocations: InvAllocation[]
  totalCostIdr: number | null
  costIncomplete: boolean
}
export interface InvItemCost {
  itemId: string
  code: string
  name: string
  category: string
  uomCode: string
  onHand: number
  pricedOnHand: number
  unpricedOnHand: number
  avgUnitCostIdr: number | null
  knownValueIdr: number
  totalValueIdr: number | null
  incomplete: boolean
}
export interface InvConsumerCost {
  referenceType: string | null
  referenceId: string | null
  issueCount: number
  knownCostIdr: number
  unpricedIssueCount: number
  totalCostIdr: number | null
  incomplete: boolean
}
export interface InvCostSummary {
  from: string
  to: string
  currency: string
  knownStockValueIdr: number
  unpricedLotCount: number
  stockIncomplete: boolean
  knownIssuedCostIdr: number
  unpricedIssueCount: number
  issuedIncomplete: boolean
  items: InvItemCost[]
  issuedByConsumer: InvConsumerCost[]
}
export interface MrpDemandLine {
  category: 'fertilizer' | 'feed' | 'vaccine' | 'seedling_stock'
  itemId: string | null
  itemName: string
  unit: string
  projectedDemandQty: number | null
  availableStockQty: number | null
  heldStockQty: number
  shortfallQty: number | null
  daysOfSupply: number | null
  earliestNeedDate: string | null
  estimatedShortfallCost: number | null
  status: 'ok' | 'shortfall' | 'unlinked' | 'insufficient_data'
  isPlaceholder: boolean
  sources: string[]
  nutrientCode?: string | null
  sackWeightKg?: number | null
  projectedSacks?: number | null
  availableSacks?: number | null
  shortfallSacks?: number | null
}
export interface NutrientItemMapping {
  nutrientCode: string
  invItemId: string
  itemCode: string
  itemName: string
  uomCode: string
  nutrientPct: number | null
  pkUnit: string | null
  sackWeightKg: number | null
  updatedAt: string | null
}
export interface EligibleNutrientItem {
  id: string
  code: string
  name: string
  uomCode: string
  nPct: number | null
  pPct: number | null
  kPct: number | null
  pkUnit: string | null
}
export interface NutrientItemMappingsResponse {
  mappings: NutrientItemMapping[]
  eligibleItems: EligibleNutrientItem[]
}
export interface MrpForecast {
  horizonDays: number
  asOfDate: string
  totalItemsEvaluated: number
  shortfallCount: number
  unlinkedCount: number
  estimatedTotalShortfallCost: number | null
  lines: MrpDemandLine[]
  milestones?: MilestoneEstimate[]
}
export interface InvBinStock {
  itemId: string; itemCode: string; itemName: string; binId: string; binCode: string
  warehouseName: string; onHand: number; uomCode: string
}

export interface ChecklistItem {
  id: string
  position: number
  label: string
  required: boolean
  done: boolean
  doneAt: string | null
  watchOut: string | null
}

/** A finished photo; fetch its bytes with api.attachmentContent. */
export interface AttachmentRef {
  id: string
  fileName: string
  contentType: string
  byteSize: number
}

export interface WorkOrder {
  id: string
  zoneId: string | null
  equipmentId: string | null
  groupId: string | null
  targetName: string | null
  title: string
  description: string | null
  status: 'assigned' | 'in_progress' | 'completed' | 'cancelled'
  priority: 'low' | 'normal' | 'high'
  assignedTo: string | null
  dueDate: string | null
  createdAt: string
  startedAt: string | null
  completedAt: string | null
  completionNote: string | null
  updatedAt: string
  checklist: ChecklistItem[]
  attachments: AttachmentRef[]
  delayReason?: 'rain_delayed' | null
  delayRainfallMm?: number | null
  delayedAt?: string | null
  delayedBy?: string | null
}

export interface FieldReport {
  id: string
  templateId: string
  zoneId: string | null
  workOrderId: string | null
  answers: Record<string, unknown>
  latitude: number | null
  longitude: number | null
  accuracyM: number | null
  observedAt: string
  reportedBy: string
  createdAt: string
  attachments: AttachmentRef[]
}

export interface OptionLabel {
  labelEn?: string | null
  labelId?: string | null
}

export interface TemplateField {
  key: string
  type: 'text' | 'number' | 'boolean' | 'choice'
  required: boolean
  labelEn: string
  labelId: string
  options?: string[] | null
  optionLabels?: Record<string, OptionLabel>
}

export interface ReportTemplate {
  id: string
  code: string
  version: number
  kind: 'report' | 'inspection'
  nameEn: string
  nameId: string
  fields: TemplateField[]
  global: boolean
}

export interface Member {
  userId: string
  role: Role
  displayName: string | null
  /** `['all']` for owners, managers and memberships without an explicit list. */
  scopes: string[]
}

export interface Pen {
  id: string
  code: string
  name: string
  quarantine: boolean
  capacity: number | null
  areaM2: number | null
}
export interface FaunaThiSummary {
  runId: string
  date: string
  status: string
  maxThi: number | null
  meanThi: number | null
  hoursMild: number | null
  hoursCritical: number | null
}
export interface FaunaStockingSummary {
  runId: string
  date: string
  status: string
  totalHeads: number | null
  utilizationRatio: number | null
}
export interface PenHeatForecastWarning {
  forecastDate: string
  code: string
  severity: string
  projectedThi: number
  heatIndexC: number | null
  tempMaxC: number
  rhMeanPct: number
  rainMm: number | null
  thresholdThi: number
  isPlaceholder: boolean
  species: string[]
}
export interface PenAnalytics {
  penId: string
  code: string
  name: string
  areaM2: number | null
  thi: FaunaThiSummary | null
  stocking: FaunaStockingSummary | null
  sensorAttached?: boolean | null
  forecastWarning?: PenHeatForecastWarning | null
}

/** Latest fauna.ration figures of a herd (null = not computed) and the codes of its open ration alerts.
 *  Nutrient figures come only from a version 2 run; energy is MJ ME or kg TDN as energyBasis says. */
export interface GroupAnalytics {
  groupId: string
  runId: string | null
  date: string | null
  status: string | null
  expectedFeedKg: number | null
  actualFeedKg: number | null
  fcr: number | null
  runwayDays: number | null
  activeCodes: string[]
  moduleVersion: number | null
  dmiKg: number | null
  targetDmiKg: number | null
  cpKg: number | null
  targetCpKg: number | null
  cpPctDm: number | null
  energyBasis: 'ME' | 'TDN' | null
  energy: number | null
  targetEnergy: number | null
}

export interface AnimalGroup {
  id: string
  code: string
  name: string
  species: string
  penId: string
  headCount: number
  quarantined: boolean
  withdrawalUntil: string | null
  ownershipMode?: OwnershipMode
  partnerId?: string | null
  partnerName?: string | null
  placedOn: string | null
  hatchSetOn?: string | null
  ageDays: number | null
  placedAgeDays: number | null
  closedOn?: string | null
}

export interface LivestockAnimal {
  id: string
  groupId: string
  tag: string
  rfid: string | null
  sex: 'female' | 'male' | 'unknown'
  birthDate: string | null
  damId: string | null
  sireId: string | null
  status: 'active' | 'sold' | 'dead' | 'culled'
  motherState?: MotherState | null
}

/** Mother-care state of a female animal; matedUnchecked is an open mating with no conclusive pregnancy check. */
export interface MotherState {
  pregnant: boolean
  lactating: boolean
  dry: boolean
  matedUnchecked: boolean
  dueOn: string | null
  dryOffOn: string | null
  weanOn: string | null
  nextBreedingOn: string | null
}

export interface Newborn {
  id: string
  tag: string
  bornOn: string
  ageDays: number
}

export type VaccineDisease = 'PMK' | 'LSD'
export type VaccineDose = 'first' | 'second' | 'repeat'

/** draft: starting values only, never saved. Turned off: saved values with active false and draft false. */
export interface VaccineSchedule {
  disease: VaccineDisease
  active: boolean
  species: string[]
  firstAgeDays: number
  firstAgeDamDays: number
  dose2GapDays: number | null
  repeatDays: number
  withdrawalDays: number | null
  vetName: string | null
  confirmedOn: string | null
  validFrom: string | null
  draft: boolean
  id: string | null
  /** The earliest saved version that has not started yet. */
  upcomingFrom: string | null
}

/** Turning off needs no values: the server keeps those of the version in force. */
export type VaccineScheduleRequest = (Omit<VaccineSchedule, 'draft' | 'id' | 'upcomingFrom' | 'active'> & { active: true })
  | { disease: VaccineDisease; active: false }

export type VaccinationDueState = 'OVERDUE' | 'DUE_SOON' | 'PARTLY_DONE' | 'UNKNOWN' | 'POSTPONED' | 'UP_TO_DATE'

/** One tagged animal, or the untagged heads of a herd when animalId is null. */
export interface VaccinationDueRow {
  disease: VaccineDisease
  groupId: string
  groupName: string
  animalId: string | null
  tag: string | null
  dose: VaccineDose | null
  dueOn: string | null
  state: VaccinationDueState
  covered: number | null
  needed: number | null
  missing: 'birthDate' | 'dam' | 'history' | null
  postponedUntil: string | null
}

/** No activeDiseases means no schedule is turned on, not that every animal is up to date. */
export interface VaccinationDue {
  asOf: string
  activeDiseases: VaccineDisease[]
  rows: VaccinationDueRow[]
  /** Meat waiting days per disease, from the schedules in force. */
  withdrawalDays: Record<string, number>
  /** Diseases whose schedule in force has no second dose. */
  singleDose: VaccineDisease[]
}

export interface VaccinationDemandItem {
  disease: VaccineDisease
  invItemId: string | null
  requiredDoses: number
  availableDoses: number | null
  shortfallDoses: number | null
}

export interface VaccinationDemandForecast {
  asOf: string
  horizonDays: number
  items: VaccinationDemandItem[]
}

export interface Vaccination {
  id: string
  eventId: string
  groupId: string
  disease: VaccineDisease
  dose: VaccineDose
  vaccine: string
  batchNo: string | null
  givenOn: string
  elsewhere: boolean
  untaggedHeads: number
  animalIds: string[]
  vaccineExpired: boolean
  voidedAt: string | null
  voidReason: string | null
}

export interface UnnamedShot {
  eventId: string
  groupId: string
  item: string | null
  givenOn: string
  note: string | null
}

export interface VaccinationRequest {
  id: string
  groupId: string
  disease: VaccineDisease
  dose: VaccineDose
  vaccine: string
  batchNo: string | null
  vaccineExpiresOn: string | null
  givenAt: string
  givenBy: string | null
  withdrawalDays: number | null
  elsewhere: boolean
  animalIds: string[]
  untaggedHeads: number
  note: string | null
}

export type NameShotRequest = Pick<VaccinationRequest, 'disease' | 'dose' | 'animalIds' | 'untaggedHeads'>

/** Exactly one of groupId (its untagged heads) and animalId. */
export interface PostponeVaccinationRequest {
  disease: VaccineDisease
  groupId: string | null
  animalId: string | null
  untilOn: string
  reason: string
}

export interface LivestockBlock {
  id: string
  code: string
  name: string
}

export interface BreedingEvent {
  matingId: string
  damId: string
  damTag: string
  species: string
  kind: 'heat_check' | 'due'
  date: string
}

export interface LivestockMating {
  id: string
  damId: string
  sireId: string | null
  bredOn: string
  method: 'natural' | 'ai'
  expectedDueOn: string | null
}

export interface LivestockGrazing {
  id: string
  groupId: string
  blockId: string
  enteredOn: string
  exitedOn: string | null
  restTargetDays?: number | null
  residualForageKgDmHa?: number | null
}

export interface ProductionCurvePoint {
  date: string
  totalQuantity: number | null
  ratePerHead: number | null
  missing: boolean
}

export interface ProductionCurve {
  groupId: string
  groupCode: string
  product: 'milk' | 'egg'
  unit: string
  baselineRate: number | null
  latestRate: number | null
  dropPct: number | null
  alertCode: string
  alertAction: 'OPEN' | 'RESOLVE' | 'NONE'
  alertTriggered: boolean
  dedupKey: string
  points: ProductionCurvePoint[]
}

export interface TargetWeightPlan {
  groupId: string
  groupCode: string
  species: string
  firstWeighedOn: string | null
  lastWeighedOn: string | null
  firstAvgKg: number | null
  lastAvgKg: number | null
  adgKgDay: number | null
  targetWeightKg: number | null
  daysToTarget: number | null
  projectedSaleDate: string | null
  status: 'on_track' | 'ready' | 'no_recent_sample' | 'no_gain' | 'no_target'
}

export interface PaddockRest {
  blockId: string
  blockCode: string
  blockName: string
  lastExitedOn: string | null
  daysRested: number | null
  restTargetDays: number | null
  status: 'READY' | 'RESTING' | 'NO_HISTORY'
  residualForageKgDmHa: number | null
  occupied: boolean
}

export interface ForageBudget {
  blockId: string
  blockCode: string
  measuredOn: string | null
  measurementAgeDays: number | null
  usableKgDm: number | null
  dailyNeedKgDm: number | null
  daysLeft: number | null
  missing: 'NO_MEASUREMENT' | 'NO_MIN_RESIDUAL' | 'NO_AREA' | 'NO_HERD' | 'NO_NEED' | null
  minResidualKgDmHa?: number | null
}

export interface ForageMeasurement {
  id: string
  blockId: string
  blockCode: string | null
  measuredOn: string
  forageKgDmHa: number
  method: 'cut_and_weigh' | 'plate_meter' | 'visual'
  correctsId: string | null
  note: string | null
}

export interface HarvestWriteOff {
  id: string
  zoneId: string
  zoneCode: string
  zoneName: string
  bunches: number
  reason: string
  note: string | null
  alertId: string | null
  recordedBy: string
  recordedByName: string | null
  createdAt: string
  lossStatus: LossStatus | null
  photos: AttachmentRef[]
}

export interface LivestockEvent {
  id: string
  lossStatus?: LossStatus | null
  type: 'feeding' | 'weighing' | 'health' | 'treatment' | 'vaccination' | 'birth' | 'mortality' | 'movement' | 'output'
  head: number | null
  quantity: number | null
  uom: string | null
  item: string | null
  product: string | null
  fromPenId: string | null
  toPenId: string | null
  withdrawalDays: number | null
  note: string | null
  observedAt: string
  recordedBy: string
  animalId: string | null
  invLotId: string | null
  invLedgerId: string | null
}

export interface QurbanCandidate {
  animalId: string
  tag: string
  sex: string
  birthDate: string | null
  ageMonths: number | null
  weighedOn: string | null
  currentWeightKg: number | null
  projectedWeightKg: number | null
  fit: boolean
  reservationId: string | null
  buyerName: string | null
}

export interface QurbanPlan {
  id: string
  name: string
  targetDate: string
  species: string
  minAgeMonths: number
  minWeightKg: number
  adgKgDay: number
  candidates: QurbanCandidate[]
}

export interface QurbanReservation {
  id: string
  planId: string
  animalId: string
  buyerName: string
  buyerContact: string | null
  status: string
}

export interface QuarantineHold {
  id: string
  reason: string
  startsAt: string
  releasedAt: string | null
  createdBy: string
  releasedBy: string | null
}

export interface Ration {
  itemId: string
  itemCode: string
  kgPerHeadDay: number
  validFrom: string
  kgPerDay: number
}

export interface HerdPerformance {
  groupId: string
  firstWeighedOn: string | null
  lastWeighedOn: string | null
  firstAvgKg: number | null
  lastAvgKg: number | null
  adgKg: number | null
  feedKg: number | null
  fcr: number | null
}

export interface Equipment {
  id: string
  code: string
  name: string
  category: 'tractor' | 'vehicle' | 'pump' | 'generator' | 'implement' | 'facility' | 'other'
  location: string | null
  engineHours: number | null
  status: 'operational' | 'under_repair' | 'retired'
  serviceIntervalHours: number | null
  serviceIntervalDays: number | null
  serviceBaselineAt: string | null
  serviceBaselineHours: number | null
}

export interface EquipmentLog {
  id: string
  type: 'hours' | 'fuel' | 'maintenance' | 'breakdown' | 'repair'
  engineHours: number | null
  fuelLitres: number | null
  description: string | null
  backInService: boolean
  observedAt: string
  costIdr: number | null
  unitFuelPriceIdr: number | null
  currency: string | null
  vendorName: string | null
  invLedgerId: string | null
}

export interface EquipmentUnitCost {
  equipmentId: string
  code: string
  name: string
  category: string
  totalFuelLitres: number
  hoursLogged: number | null
  knownFuelCostIdr: number
  knownMaintenanceRepairCostIdr: number
  knownPartsCostIdr: number
  knownTotalCostIdr: number
  totalCostIdr: number | null
  costPerHourIdr: number | null
  unpricedLogCount: number
  unpricedIssueCount: number
  incomplete: boolean
}

export interface EquipmentCostSummary {
  from: string
  to: string
  currency: string
  equipmentCount: number
  incompleteCount: number
  knownFuelCostIdr: number
  knownRepairCostIdr: number
  knownPartsCostIdr: number
  knownTotalCostIdr: number
  units: EquipmentUnitCost[]
}

export type BackupAssetType = 'cold_room' | 'water_unit' | 'pump'
export type BackupRole = 'primary' | 'secondary'
export type DrillOutcome = 'pass' | 'pass_with_issues' | 'fail'
export type FuelSource = 'inventory' | 'fuel_tank' | 'none'
export type FuelStatus = 'ok' | 'below_target' | 'empty' | 'incomplete'
export type DrillStatus = 'ok' | 'due_soon' | 'overdue' | 'issues_last' | 'failed_last' | 'never_drilled'
export type ReadinessStatus = 'ready' | 'warning' | 'critical' | 'retired'

export interface GeneratorSpec {
  id: string
  effectiveFrom: string
  ratedKva: number | null
  ratedKw: number | null
  fuelConsumptionLPerHr: number | null
  dayTankCapacityL: number | null
  fuelItemId: string | null
  fuelItemCode: string | null
  fuelItemName: string | null
  fuelItemUomCode: string | null
  fuelTankId: string | null
  fuelTankCode: string | null
  fuelTankName: string | null
  targetRuntimeHours: number | null
  drillIntervalDays: number | null
  notes: string | null
  createdAt: string
}

export interface GeneratorSpecRequest {
  effectiveFrom: string
  ratedKva?: number | null
  ratedKw?: number | null
  fuelConsumptionLPerHr?: number | null
  dayTankCapacityL?: number | null
  fuelItemId?: string | null
  fuelTankId?: string | null
  targetRuntimeHours?: number | null
  drillIntervalDays?: number | null
  notes?: string | null
}

export interface GeneratorAssetLink {
  id: string
  generatorEquipmentId: string
  assetType: BackupAssetType
  assetId: string
  assetCode: string | null
  assetName: string | null
  assetSubtype: string | null
  backupRole: BackupRole
  estimatedLoadKw: number | null
  referenceLoadKw: number | null
  effectiveLoadKw: number | null
  transferPriority: number | null
  notes: string | null
  linkedAt: string
}

export interface GeneratorAssetLinkRequest {
  generatorEquipmentId: string
  assetType: BackupAssetType
  assetId: string
  backupRole?: BackupRole
  estimatedLoadKw?: number | null
  transferPriority?: number | null
  notes?: string | null
}

export interface TestedAssetRef {
  assetType: BackupAssetType
  assetId: string
  code: string | null
  name: string | null
}

export interface TransferDrill {
  id: string
  generatorEquipmentId: string
  generatorCode: string
  generatorName: string
  drillAt: string
  outcome: DrillOutcome
  transferTimeSec: number | null
  durationMin: number | null
  loadTestedKw: number | null
  fuelLevelBeforeL: number | null
  fuelLevelAfterL: number | null
  testedAssets: TestedAssetRef[]
  issuesFound: string | null
  notes: string | null
  recordedBy: string
  createdAt: string
}

export interface TransferDrillRequest {
  id?: string | null
  generatorEquipmentId: string
  drillAt: string
  outcome: DrillOutcome
  transferTimeSec?: number | null
  durationMin?: number | null
  loadTestedKw?: number | null
  fuelLevelBeforeL?: number | null
  fuelLevelAfterL?: number | null
  testedAssets?: TestedAssetRef[]
  issuesFound?: string | null
  notes?: string | null
}

export interface FuelItemOption {
  id: string
  code: string
  name: string
  uomCode: string
  volumeConvertible: boolean
  availableQuantity: number
  availableLitres: number | null
}

export interface FuelTankOption {
  id: string
  code: string
  name: string
  capacityL: number | null
  latestLevelPct: number | null
  estimatedLitres: number | null
  latestReadingAt: string | null
}

export interface CriticalAssetOption {
  assetType: BackupAssetType
  assetId: string
  code: string
  name: string
  subtype: string
  criticalPriority: boolean
  referenceLoadKw: number | null
  linked: boolean
}

export interface GeneratorReadiness {
  equipmentId: string
  code: string
  name: string
  location: string | null
  equipmentStatus: 'operational' | 'under_repair' | 'retired'
  engineHours: number | null
  currentSpec: GeneratorSpec | null
  fuelSource: FuelSource
  fuelSourceIssue: 'non_volume_uom' | 'no_tank_reading' | 'missing_tank_capacity' | null
  inventoryFuelAvailableL: number | null
  tankFuelEstimatedL: number | null
  tankReadingAt: string | null
  effectiveFuelL: number | null
  standaloneRuntimeHours: number | null
  sharedPoolRuntimeHours: number | null
  sharedFuelGeneratorCount: number
  sharedPoolIncomplete: boolean
  fuelStatus: FuelStatus
  linkedAssets: GeneratorAssetLink[]
  knownConnectedLoadKw: number
  totalConnectedLoadKw: number | null
  loadSumIncomplete: boolean
  loadUtilizationPct: number | null
  overloadWarning: boolean
  lastDrill: TransferDrill | null
  daysSinceLastDrill: number | null
  daysUntilDrillDue: number | null
  drillStatus: DrillStatus
  readinessStatus: ReadinessStatus
}

export interface BackupPowerOverview {
  asOfDate: string
  generatorCount: number
  readyCount: number
  warningCount: number
  criticalCount: number
  retiredCount: number
  unlinkedCriticalAssetCount: number
  unlinkedTotalAssetCount: number
  generators: GeneratorReadiness[]
  linkableAssets: CriticalAssetOption[]
  fuelItems: FuelItemOption[]
  fuelTanks: FuelTankOption[]
  recentDrills: TransferDrill[]
}

export interface InternalTransfer {
  id: string
  transferDate: string
  originDomain: string
  originEntityId: string | null
  destDomain: string
  destEntityId: string | null
  transferKind: string
  itemLabel: string
  quantity: number
  uomCode: string
  unitCost: number | null
  totalCost: number | null
  currency: string | null
  traceLotId: string | null
  traceLotCode: string | null
  sourceTraceLotId: string | null
  sourceTraceLotCode: string | null
  manureLotId: string | null
  stockAction: string | null
  invItemId: string | null
  invBinId: string | null
  invLedgerId: string | null
  notes: string | null
  createdAt: string
}

export interface TransferKindSummary {
  transferKind: string
  transferCount: number
  knownTotalCostIdr: number
  unpricedCount: number
  totalCostIdr: number | null
  incomplete: boolean
}

export interface TransferSummary {
  from: string
  to: string
  currency: string
  transferCount: number
  unpricedCount: number
  incomplete: boolean
  knownTotalCostIdr: number
  totalCostIdr: number | null
  byKind: TransferKindSummary[]
}

export interface PestScoutingRecord {
  id: string
  blockId: string | null
  blockCode: string | null
  zoneId: string | null
  zoneCode: string | null
  scoutedDate: string
  scoutedAt: string
  category: string
  agentName: string
  severity: string
  affectedPct: number | null
  sampleCount: number | null
  observedSigns: string | null
  advisoryAction: string | null
  correctsId: string | null
  createdAt: string
}

export interface VetVisit {
  id: string
  groupId: string | null
  groupCode: string | null
  animalId: string | null
  visitDate: string
  observedAt: string
  vetName: string
  vetLicense: string | null
  reason: string
  observedSigns: string | null
  advisoryNote: string | null
  followUpDate: string | null
  visitCostIdr: number | null
  currency: string | null
  invLotId: string | null
  invLotCode: string | null
  invLedgerId: string | null
  withdrawalDays: number | null
  correctsId: string | null
  createdAt: string
}

export interface VetFollowUp {
  visitId: string
  groupId: string | null
  groupCode: string | null
  animalId: string | null
  animalTag: string | null
  visitDate: string
  followUpDate: string
  /** Negative before the due date. */
  daysOverdue: number
  vetName: string
  reason: string
  advisoryNote: string | null
}

export interface AuditTreatmentItem {
  id: string
  domain: string
  appliedDate: string
  targetCode: string
  productName: string
  invLotCode: string | null
  invLedgerId: string | null
  quantityUsed: number | null
  uomCode: string | null
  intervalDays: number | null
  safeAfterDate: string | null
  notes: string | null
}

export interface AuditConflictItem {
  id: string
  zoneId: string
  zoneCode: string
  harvestReportId: string
  treatmentId: string
  productName: string
  detectedOn: string
  createdAt: string
}

export interface AuditQuarantineItem {
  id: string
  kind: string
  targetCode: string
  reason: string
  startedAt: string
  releasedAt: string | null
  releaseReason: string | null
}

export interface AuditEvidencePack {
  from: string
  to: string
  advisoryDisclaimer: string
  currency: string
  scoutingCount: number
  cropTreatmentCount: number
  livestockTreatmentCount: number
  phiConflictCount: number
  vetVisitCount: number
  quarantineCount: number
  knownVetCostIdr: number
  unpricedVetVisitCount: number
  vetCostIncomplete: boolean
  scoutingRecords: PestScoutingRecord[]
  treatments: AuditTreatmentItem[]
  complianceConflicts: AuditConflictItem[]
  vetVisits: VetVisit[]
  quarantineItems: AuditQuarantineItem[]
}

export interface PlantationStand {
  id: string
  blockId: string
  blockCode: string
  blockName: string
  standCode: string
  plantingYear: number
  ageYears: number
  ageGroup: string
  cropVariety: string | null
  areaHa: number | null
  initialPalmCount: number
  currentPalmCount: number
  densityPerHa: number | null
  status: string
  notes: string | null
}

export interface NurseryBatch {
  id: string
  batchCode: string
  variety: string
  seedSource: string | null
  stage: string
  sownOn: string
  expectedReadyOn: string | null
  initialSeedlings: number
  liveSeedlings: number
  culledCount: number
  transplantedCount: number
  survivalPct: number | null
  unitCostIdr: number | null
  currency: string | null
  notes: string | null
}

export interface ReplantingPlan {
  id: string
  blockId: string
  blockCode: string
  standId: string | null
  standCode: string | null
  planCode: string
  plannedYear: number
  areaHa: number | null
  targetSeedlings: number
  nurseryBatchId: string | null
  nurseryBatchCode: string | null
  nurseryLiveSeedlings: number | null
  seedlingShortfall: number | null
  status: string
  estimatedCostIdr: number | null
  currency: string | null
  notes: string | null
}

export interface AgeGroupBucket {
  ageGroup: string
  standCount: number
  totalAreaHa: number
  totalPalms: number
}

export interface PlantationSummary {
  standCount: number
  totalAreaHa: number
  totalPalms: number
  activeNurseryBatches: number
  liveSeedlings: number
  replantingPlanCount: number
  totalTargetSeedlings: number
  knownEstimatedCostIdr: number | null
  unpricedPlanCount: number
  costIncomplete: boolean
  currency: string | null
  ageGroups: AgeGroupBucket[]
}

export interface BootstrapFarm {
  id: string
  organizationId: string
  code: string
  name: string
  timezone: string
  role: Role
  scopes: string[]
  enabledModules: Record<string, boolean>
  latitude: number | null
  longitude: number | null
  utmSrid: number | null
  provinceCode: string | null
}

export interface OrganizationInfo {
  id: string
  name: string
  role: Role
}

export interface OrgModuleConfig {
  moduleKey: string
  enabled: boolean
  defaultEnabled: boolean
  updatedAt: string | null
  updatedBy: string | null
}

export interface OrgFarmRef {
  farmId: string
  name: string
  code: string
}

export interface MemberFarmAssignment {
  farmId: string
  farmName: string
  role: string
  scopes: string[]
  active: boolean
  expiresAt?: string | null
}

export interface OrgMember {
  userId: string
  email: string | null
  displayName: string | null
  orgRole: string
  active: boolean
  revokedAt: string | null
  farmAssignments: MemberFarmAssignment[]
}

export interface PendingInvite {
  id: string
  email: string
  orgRole: string
  farmId: string | null
  farmName: string | null
  farmRole: string | null
  scopes: string[]
  invitedBy: string
  createdAt: string
}

export interface OrgTeam {
  organizationId: string
  organizationName: string
  farms: OrgFarmRef[]
  members: OrgMember[]
  pendingInvites: PendingInvite[]
}

export interface InviteOutcome {
  outcome: string
  userId: string | null
  inviteId: string | null
}

export interface UomDefinition {
  code: string
  name: string
  dimension: string
  baseUnitCode: string
  toBaseFactor: number
}

export interface DeviceTypeRef {
  code: string
  name: string
  isTracker: boolean
}

export interface ReferenceLists {
  uoms: UomDefinition[]
  deviceTypes: DeviceTypeRef[]
  stockCategories: string[]
  roles: string[]
  scopes: string[]
}

export interface CalcConfigSummary {
  module: string
  version: number
  revision?: number
  supersedesId?: string | null
  effectiveFrom: string
  isPlaceholder: boolean
  orgOverride: boolean
  config: Record<string, unknown>
  notes: string | null
  createdAt: string
}

export interface OrgSettings {
  organizationId: string
  defaultHandoffBuyerName: string | null
  updatedAt: string | null
  updatedBy: string | null
}

export type OrgProfileDomain = 'crop' | 'soil' | 'species'

export interface OrgProfileSummary {
  profileId: string
  domain: string
  code: string
  name: string
  source: string
  speciesKey: string | null
  purpose: string | null
  latestVersionId: string
  latestVersionNo: number
  notes: string | null
  createdAt: string
  params: Record<string, unknown>
  hasOrgCopy: boolean
}

export interface OrgProfileVersion {
  versionId: string
  profileId: string
  versionNo: number
  notes: string | null
  createdAt: string
  params: Record<string, unknown>
}

export interface ShiftHandover {
  id: string
  farmId: string
  shiftLabel: string
  domain: string
  note: string
  recordedBy: string
  recordedByName: string | null
  createdAt: string
  openCriticalAlerts: number | null
  unsettledFeedings: number | null
  pendingIrrigationPlans: number | null
}

export interface Bootstrap {
  userId: string
  defaultLocale: string
  serverTime: string
  farms: BootstrapFarm[]
  organizations: OrganizationInfo[]
  /** null until the server has a name for this person */
  displayName: string | null
}

export interface Profile {
  userId: string
  displayName: string
}

export interface UpdateProfileRequest {
  displayName: string
}

export interface AuthSessionResponse {
  accessToken: string
  refreshToken: string
  expiresIn: number
  userId: string
}

export interface OtpRequest {
  phone: string
}

export interface OtpVerifyRequest {
  phone: string
  token: string
}

export interface OtpAccepted {
  status: string
}

export interface Hotspot {
  id: string; source: string; acquiredAt: string; lat: number; lon: number
  confidence: 'low' | 'nominal' | 'high'; frp: number | null; distanceKm: number; bearing: string
}
export interface FireWeatherPoint { date: string; fwi: number }
export interface FireWeather {
  date: string; fwi: number; ffmc: number; dmc: number; dc: number; isi: number; bui: number
  tempC: number; rhPct: number; windKmh: number; rain24Mm: number; settling: boolean
  history: FireWeatherPoint[]
}
export interface FireSummary {
  dryDays: number; atLeast: boolean; level: 'normal' | 'watch' | 'high' | 'unknown'; asOf: string
  hasCoordinates: boolean; hotspotsConfigured: boolean; lat: number | null; lon: number | null
  lastFetchedAt: string | null; lastStatus: string | null; hotspots: Hotspot[]
  /** Organization fire settings in force; older servers omit them. */
  radiusKm?: number; watchDays?: number; highDays?: number
  /** Canadian FWI fire weather index; omitted by older servers or before weather sync. */
  fireWeather?: FireWeather | null
}
export interface FireSettings {
  radiusKm: number; watchDays: number; highDays: number
  isDefault: boolean; canEdit: boolean; updatedAt: string | null
}
export interface PatrolPoint {
  id: string; name: string; lat: number; lon: number; radiusM: number
  note: string | null; createdAt: string; retiredAt: string | null
}
export interface PatrolPointRequest {
  name: string; lat: number; lon: number; radiusM: number; note: string | null
}
export interface PatrolPointVisit {
  pointId: string; name: string; lat: number; lon: number; radiusM: number
  visitedAt: string | null; proven: boolean; lastVisitedAt: string | null
}
export interface FirePatrol {
  id: string; startedBy: string; startedByName: string | null; startedAt: string; finishedAt: string | null
  stopCount: number; smokeSeen: boolean
}
export interface FireStop {
  id: string; at: string; lat: number | null; lon: number | null; accuracyM: number | null
  answers: Record<string, boolean>; note: string | null; photos: { id: string; fileName: string }[]
  pointId?: string | null; pointName?: string | null; pointDistanceM?: number | null; pointProven?: boolean | null
}
export interface FirePatrolDetail { patrol: FirePatrol; stops: FireStop[] }

// ------------------------------------------------------------------ Oil Palm Harvest (Panen)

export interface PalmBlock {
  id: string
  farmId: string
  code: string
  name: string
  areaM2: number | null
  areaHa: number | null
  plantingYear: number | null
  targetRotationDays: number | null
  palmCount: number | null
  zones?: PalmBlockZone[]
}

export interface PalmBlockZone {
  id: string
  code: string
  name: string
}

export interface PalmHarvestEntry {
  id: string
  blockId: string
  blockCode: string
  blockName: string
  zoneId: string | null
  harvestDate: string
  bunchCount: number
  totalWeightKg: number | null
  avgBunchWeightKg: number | null
  unharvestedBunches: number | null
  uncollectedBunches: number | null
  looseFruitLossKg: number | null
  harvesterName: string | null
  note: string | null
  observedAt: string
  recordedBy: string
  delayReason?: 'rain_delayed' | null
  delayRainfallMm?: number | null
  delayedAt?: string | null
  delayedBy?: string | null
}

export interface PalmBlockSummary {
  blockId: string
  blockCode: string
  blockName: string
  plantingYear: number | null
  targetRotationDays: number | null
  areaM2: number | null
  areaHa: number | null
  entryCount: number
  bunchCount: number
  weighedBunchCount: number
  totalWeightKg: number | null
  avgBunchWeightKg: number | null
  yieldTonPerHa: number | null
  palmCount: number | null
  palmsPerHa: number | null
  kgPerPalm: number | null
  unharvestedBunches: number | null
  uncollectedBunches: number | null
  totalBunchLosses: number | null
  looseFruitLossKg: number | null
  lossRatePct: number | null
  lastHarvestDate: string | null
  latestRotationDays: number | null
  avgRotationDays: number | null
  daysSinceLastHarvest: number | null
  rotationOverdue: boolean
  zones?: PalmBlockZone[]
}

export interface PalmPlantingYearSummary {
  plantingYear: number | null
  blockCount: number
  areaHa: number | null
  bunchCount: number
  weighedBunchCount: number
  totalWeightKg: number | null
  avgBunchWeightKg: number | null
  yieldTonPerHa: number | null
  totalBunchLosses: number | null
  looseFruitLossKg: number | null
  lossRatePct: number | null
}

export interface PalmHarvestSummary {
  from: string
  to: string
  asOf: string
  entryCount: number
  totalBunches: number
  weighedBunches: number
  totalWeightKg: number | null
  avgBunchWeightKg: number | null
  totalAreaHa: number | null
  yieldTonPerHa: number | null
  totalBunchLosses: number | null
  looseFruitLossKg: number | null
  lossRatePct: number | null
  blocks: PalmBlockSummary[]
  byPlantingYear: PalmPlantingYearSummary[]
}

export type HarvestPlanStatus = 'OVERDUE' | 'DUE_SOON' | 'ON_TRACK' | 'NO_HISTORY'

export interface HarvestPlanTotals {
  overdueCount: number
  dueSoonCount: number
  onTrackCount: number
  noHistoryCount: number
  totalEstimatedFfbKg: number | null
  totalSuggestedCrewCount: number | null
  totalSuggestedTruckTrips: number | null
}

export interface HarvestPlanBlock {
  blockId: string
  blockCode: string
  blockName: string
  lastHarvestDate: string | null
  nextHarvestDate?: string | null
  daysSinceLastHarvest: number | null
  targetRotationDays: number
  overdueDays: number | null
  status: HarvestPlanStatus
  yieldBasis: 'yield_per_ha' | 'yield_per_palm' | null
  estimatedFfbKg: number | null
  suggestedCrewCount: number | null
  suggestedTruckTrips: number | null
}

export interface HarvestPlan {
  asOf: string
  configSource: string
  isPlaceholder: boolean
  defaultTargetRotationDays: number
  kgPerHarvesterDay: number
  truckCapacityKg: number
  totals: HarvestPlanTotals
  blocks: HarvestPlanBlock[]
}

export interface PalmHarvestRequest {
  id: string
  blockId: string
  zoneId?: string | null
  harvestDate: string
  bunchCount: number
  totalWeightKg?: number | null
  unharvestedBunches?: number | null
  uncollectedBunches?: number | null
  looseFruitLossKg?: number | null
  harvesterName?: string | null
  note?: string | null
  observedAt: string
  correctsId?: string | null
  voided?: boolean | null
}

export interface PalmBlockProfileRequest {
  plantingYear?: number | null
  targetRotationDays?: number | null
  areaM2?: number | null
  /** Blank leaves the stored count as it is. */
  palmCount?: number | null
}

export interface ManureLot {
  id: string
  traceLotId: string
  lotCode: string
  kind: 'manure' | 'digestate'
  penId: string | null
  digesterId: string | null
  collectedOn: string
  form: 'solid' | 'liquid'
  uomCode: string
  quantity: number
  onHand: number
  basis: 'measured' | 'estimated'
  nPct: number | null
  pPct: number | null
  kPct: number | null
  held: boolean
  voided: boolean
  note: string | null
  qrPayload: string
}

export interface OutputDrop {
  status: string
  recentAvgM3: number
  baselineAvgM3: number
  dropPct: number
}

export interface ManureSpread {
  id: string
  creditId: string
  onHand: number
  estimatedNKg: number
  estimatedPKg: number
  estimatedKKg: number
}

export interface BiogasRate {
  id: string
  organizationWide: boolean
  effectiveFrom: string
  idrPerM3: number
  kwhPerM3: number
  idrPerKwh: number
  notes: string | null
  placeholder: boolean
}

export interface BiogasValuationDay {
  date: string
  gasM3: number | null
  energyKwh: number | null
  valueIdr: number | null
  source: 'log' | 'meter' | 'mixed'
  rateId: string | null
}

export interface BiogasValuation {
  from: string
  to: string
  days: BiogasValuationDay[]
  gasM3: number | null
  energyKwh: number | null
  totalValueIdr: number | null
  knownValueIdr: number | null
  unpricedDays: number
  placeholder: boolean
}

export interface Digester {
  id: string
  code: string
  name: string
  volumeM3: number | null
  retentionDays: number
  retiredOn: string | null
  outputDrop: OutputDrop | null
}

export interface GasLog {
  id: string
  loggedOn: string
  gasM3: number | null
  electricityKwh: number | null
  gasUse: string | null
  note: string | null
  voided: boolean
}

export interface BiogasSummary {
  gasM3: number | null
  electricityKwh: number | null
  fedKg: number | null
  fedL: number | null
  digestateKg: number | null
  digestateL: number | null
  gasPerFedKg: number | null
  daysLogged: number
}

// ---------------------------------------------------------------- harvest reconciliation & delivery

export type GradingReason = 'unripe' | 'rotten' | 'long_stalk' | 'dirt' | 'water' | 'other'

export interface GradingLine {
  reason: GradingReason
  kg: number
  percent?: number | null
}

export interface HarvestMill {
  id: string
  name: string
}

export interface BunchWeight {
  id: string
  zoneId: string
  avgKg: number
  sampleBunches: number
  effectiveFrom: string
}

export interface HarvestSettings {
  startDate: string | null
}

export interface LoadLine {
  zoneId: string
  bunches: number
}

export interface TruckLoad {
  id: string
  rootId: string
  plate: string
  driverName: string
  loadedAt: string
  lines: LoadLine[]
  hasTicket: boolean
}

export interface MillTicket {
  id: string
  millId: string
  millName: string
  ticketNo: string
  grossKg: number
  tareKg: number
  netKg: number
  deductionKg: number | null
  weighedAt: string
  photos: AttachmentRef[]
  grading: GradingLine[]
}

export interface HarvestTrip {
  rootId: string
  load: TruckLoad
  ticket: MillTicket | null
  comparison: string
  expectedKg: number | null
  gapPct: number | null
  beyondLimit: boolean
  calculating: boolean
  weighedBeforeLoaded: boolean
  alerts: Alert[]
}

export interface HarvestBlock {
  zoneId: string
  zoneCode: string
  harvested: number
  loaded: number
  writtenOff: number
  waiting: number
  oldestWaitingDate: string | null
  notComparedDays: string[]
  calculating: boolean
  alerts: Alert[]
}

export interface HarvestReportRow {
  id: string
  zoneId: string
  quantity: number
  uom: string
  grade: string | null
  note: string | null
  observedAt: string
}

export interface HarvestReconciliation {
  startDate: string | null
  trips: HarvestTrip[]
  blocks: HarvestBlock[]
  reports: HarvestReportRow[]
}

export interface HarvestChange {
  id: string
  at: string
  byName: string | null
  voided: boolean
  values: Record<string, unknown>
}

export interface TripHistory {
  loads: HarvestChange[]
  tickets: HarvestChange[]
  trace: Record<string, unknown>[]
}

export type PayStatus = 'no_ticket' | 'no_deduction' | 'no_price' | 'priced'

export interface TicketPrice {
  id: string
  pricePerKg: number
  currency: string
  pricedOn: string
  note: string | null
  freightDeductionIdr?: number | null
  withholdingTaxPct?: number | null
  withholdingTaxIdr?: number | null
  computedTaxIdr?: number | null
  expectedNetIdr?: number | null
}

export interface FruitDelivery {
  loadRootId: string
  loadedAt: string
  plate: string
  driverName: string
  bunches: number
  ticket: MillTicket | null
  price: TicketPrice | null
  status: PayStatus
  payableKg: number | null
  amount: number | null
  changedSincePriced: boolean
  splitSequence?: number | null
}

export interface GradingTotal {
  reason: GradingReason
  kg: number
}

export interface DeliveryTotals {
  trips: number
  pricedTrips: number
  netKg: number | null
  deductionKg: number | null
  deductionPct: number | null
  payableKg: number | null
  amount: number | null
  avgPricePerKg: number | null
  grading: GradingTotal[]
}

export interface FruitDeliveries {
  trips: FruitDelivery[]
  totals: DeliveryTotals
}

// ------------------------------------------------------------------ Start Without SQL (Slice A)

export interface SetupProgress {
  location: boolean
  blocks: number
  zones: number
  crops: number
  waterLines: number
  baseline: boolean
  device: boolean
  reading: boolean
}

export interface SetupBlock {
  id: string
  code: string
  name: string
  ownershipMode?: OwnershipMode
  partnerId?: string | null
  partnerName?: string | null
}

export interface SoilOption {
  versionId: string
  code: string
  name: string
}

export interface CropOption {
  versionId: string
  code: string
  name: string
  stages: string[]
}

export interface SetupOptions {
  blocks: SetupBlock[]
  soils: SoilOption[]
  crops: CropOption[]
}

export interface Manifold {
  id: string
  code: string
  name: string
}

export interface WaterNetworkNode {
  id: string
  farmId: string
  nodeKind: string
  code: string
  name: string
  linkedTable: string | null
  linkedId: string | null
  spatialAssetId: string | null
  elevationM: number | null
  status: string
  operationalStatus: string | null
  ratedFlowLMin: number | null
  ratedPowerW: number | null
  powerSupplyId: string | null
  geometry: Record<string, unknown> | null
  centroidLon: number | null
  centroidLat: number | null
  metadata: Record<string, unknown>
}

export interface WaterNetworkEdge {
  id: string
  farmId: string
  code: string
  name: string
  edgeKind: string
  fromNodeId: string
  toNodeId: string
  linkedIrrigationLineId: string | null
  linkedLineCode: string | null
  linkedLineName: string | null
  lineFlowRateLMin: number | null
  nominalPressureKpa: number | null
  spatialAssetId: string | null
  diameterMm: number | null
  ratedFlowLMin: number | null
  allocationFraction: number | null
  status: string
  operationalStatus: string | null
  geometry: Record<string, unknown> | null
  lengthM: number | null
  metadata: Record<string, unknown>
}

export interface WaterNetworkZoneLink {
  id: string
  farmId: string
  zoneId: string
  zoneCode: string
  zoneName: string
  irrigationLineId: string
  lineCode: string
  lineName: string
  allocationFraction: number
}

export interface WaterNetworkValidationIssue {
  code: string
  severity: string
  entityType: string
  entityId: string
  message: string
}

export interface WaterNetworkValidation {
  farmId: string
  waterSourceCount: number
  nodeCount: number
  edgeCount: number
  zoneLinkCount: number
  cycleCount: number
  orphanNodeCount: number
  orphanLineCount: number
  disconnectedZoneCount: number
  unplacedAssetCount: number
  driftCount: number
  issues: WaterNetworkValidationIssue[]
}

export interface WaterSourceWriteRequest {
  code: string
  name: string
  sourceType: string
  capacityM3?: number | null
  reliableFlowLMin?: number | null
  status?: string | null
  geometry?: Record<string, unknown> | null
  sourceSrid?: number | null
  changeReason?: string | null
  metadata?: Record<string, unknown> | null
}

export interface WaterNodeWriteRequest {
  nodeKind: string
  code: string
  name: string
  linkedTable?: string | null
  linkedId?: string | null
  elevationM?: number | null
  ratedFlowLMin?: number | null
  status?: string | null
  geometry?: Record<string, unknown> | null
  sourceSrid?: number | null
  changeReason?: string | null
  metadata?: Record<string, unknown> | null
}

export interface WaterEdgeWriteRequest {
  code: string
  name: string
  edgeKind: string
  fromNodeId: string
  toNodeId: string
  linkedIrrigationLineId?: string | null
  createIrrigationLine?: boolean | null
  diameterMm?: number | null
  ratedFlowLMin?: number | null
  allocationFraction?: number | null
  status?: string | null
  geometry?: Record<string, unknown> | null
  sourceSrid?: number | null
  changeReason?: string | null
  metadata?: Record<string, unknown> | null
}

export interface WaterZoneLinkWriteRequest {
  zoneId: string
  irrigationLineId: string
  allocationFraction: number
}

export interface WaterDeleteResult {
  id: string
  action: string
  status: string
}

export interface WaterNetwork {
  pumps: Pump[]
  manifolds: Manifold[]
  waterSources: WaterSource[]
  nodes: WaterNetworkNode[]
  edges: WaterNetworkEdge[]
  zoneLinks: WaterNetworkZoneLink[]
}

export interface FarmCreateRequest {
  code: string
  name: string
  timezone: string
  latitude?: number
  longitude?: number
  elevationM?: number
}

export interface BlockCreateRequest {
  code: string
  name: string
  areaM2?: number
  ownershipMode?: OwnershipMode
  partnerId?: string | null
}

export interface ZoneCreateRequest {
  code: string
  name: string
  blockId?: string
  soilProfileVersionId: string
  areaM2?: number
  boundary?: GeoJsonGeometry
}

export interface CropBatchRequest {
  zoneId: string
  cropProfileVersionId: string
  stage: string
  startDate: string
}

export interface ZoneShare {
  zoneId: string
  share: number
}

export interface WaterLineRequest {
  pumpId?: string
  pumpCode?: string
  pumpName?: string
  manifoldId?: string
  manifoldCode?: string
  manifoldName?: string
  code: string
  name: string
  flowRateLMin: number
  zones: ZoneShare[]
}

// ------------------------------------------------------------------ H2 Slice 1: Production Lots (D4)

export type LotStatus = 'active' | 'quarantined' | 'consumed' | 'dispatched' | 'voided'
export type LotKind = 'crop_harvest' | 'livestock_output' | 'bulk_processed' | 'input_batch' | 'internal_transfer'

export interface HarvestWriteResult {
  id: string
  lotId: string | null
  lotCode: string | null
  lotStatus: string | null
}

export interface ProductionLot {
  id: string
  lotCode: string
  lotKind: LotKind | string
  originDomain: string
  originEntityId: string | null
  productCode: string | null
  quantity: number
  uomCode: string
  rejectedQuantity: number
  weightKg: number | null
  grade: string | null
  status: LotStatus | string
  quarantineReason: string | null
  quarantineReleasedAt: string | null
  quarantineReleaseReason: string | null
  harvestedOn: string | null
  sourceBlockId: string | null
  sourceBlockCode: string | null
  sourceZoneId: string | null
  sourceZoneCode: string | null
  sourceBatchId: string | null
  sourceGroupId: string | null
  sourceGroupCode: string | null
  correctsLotId: string | null
  voidedAt: string | null
  createdAt: string
  invHeld: boolean
}

export interface LotEdge {
  id: string
  parentLotId: string | null
  parentLotCode: string | null
  childLotId: string
  childLotCode: string
  relationType: string
  sourceDomain: string
  sourceEventId: string | null
  quantity: number | null
  uomCode: string | null
  createdAt: string
}

export interface LotDetail {
  lot: ProductionLot
  upstream: LotEdge[]
  downstream: LotEdge[]
}

export interface LotBackfillResult {
  created: number
  skipped: number
  quarantined: number
}

// ------------------------------------------------------------------ H2 Slice 2: Crews & Attendance (D5)

export interface Crew {
  id: string
  code: string
  name: string
  foremanName: string | null
  active: boolean
}

export interface CrewWorker {
  id: string
  crewId: string | null
  crewCode: string | null
  code: string
  name: string
  workerKind: 'employee' | 'contractor' | string
  contractorCompany: string | null
  userId: string | null
  payBasis: 'daily' | 'piece' | 'mixed' | string
  dailyRateIdr: number | null
  currency: string
  active: boolean
}

export interface PieceRate {
  id: string
  crewId: string | null
  crewCode: string | null
  taskCode: string
  uomCode: string
  ratePerUnit: number
  currency: string
  effectiveFrom: string
  note: string | null
}

export interface CrewAttendance {
  id: string
  workerId: string
  workerCode: string
  workerName: string
  crewId: string | null
  crewCode: string | null
  workDate: string
  status: 'present' | 'half_day' | 'absent' | 'leave' | string
  hoursWorked: number | null
  blockId: string | null
  zoneId: string | null
  note: string | null
  correctsId: string | null
  createdAt: string
}

export interface CrewPieceEntry {
  id: string
  workerId: string
  workerCode: string
  workerName: string
  crewId: string | null
  crewCode: string | null
  workDate: string
  taskCode: string
  quantity: number
  uomCode: string
  blockId: string | null
  zoneId: string | null
  workOrderId: string | null
  note: string | null
  correctsId: string | null
  createdAt: string
}

export interface WorkerEarnings {
  workerId: string
  workerCode: string
  workerName: string
  workerKind: string
  contractorCompany: string | null
  crewCode: string | null
  payBasis: string
  daysPresent: number
  halfDays: number
  daysAbsent: number
  daysLeave: number
  totalHours: number
  dailyPayIdr: number | null
  pieceEntryCount: number
  piecePayIdr: number | null
  totalPayIdr: number | null
  incomplete: boolean
  missingReasons: string[]
}

export interface EarningsSummary {
  from: string
  to: string
  currency: string
  workerCount: number
  incompleteCount: number
  knownTotalPayIdr: number
  workers: WorkerEarnings[]
}

export interface GrowingMedium {
  profileId: string
  versionId: string
  organizationId: string | null
  code: string
  name: string
  mediumKind: string
  version: number
  targetEcMin: number | null
  targetEcMax: number | null
  targetPhMin: number | null
  targetPhMax: number | null
  targetTempMinC: number | null
  targetTempMaxC: number | null
  notes: string | null
}

export interface HortCycle {
  id: string
  farmId: string
  zoneId: string
  zoneCode: string
  zoneName: string
  cycleCode: string
  cropName: string
  variety: string | null
  systemKind: string
  growingMediumVersionId: string | null
  mediumName: string | null
  mediumLabel: string | null
  sownOn: string
  transplantedOn: string | null
  expectedHarvestOn: string | null
  harvestedOn: string | null
  plantCount: number | null
  targetEcMin: number | null
  targetEcMax: number | null
  targetPhMin: number | null
  targetPhMax: number | null
  status: string
  yieldKg: number | null
  notes: string | null
  cycleDays: number | null
  latestEcMsCm: number | null
  latestPh: number | null
  latestReadingAt: string | null
  outOfRange: boolean
}

export interface NutrientReading {
  id: string
  farmId: string
  zoneId: string
  zoneCode: string
  cycleId: string | null
  cycleCode: string | null
  observedAt: string
  ecMsCm: number | null
  ph: number | null
  waterTempC: number | null
  doMgL: number | null
  reservoirAction: string
  solutionVolumeL: number | null
  note: string | null
  correctsId: string | null
  voided: boolean
  ecOutOfRange: boolean
  phOutOfRange: boolean
}

export interface HortSummary {
  activeCycles: number
  completedCycles: number
  activePlants: number
  readingsLast30d: number
  outOfRangeLast30d: number
  totalYieldKg: number
}

export interface HydroSolutionAdvice {
  cycleId: string
  runId: string | null
  ec25MsCm: number | null
  targetEcMid: number | null
  stockAMl: number | null
  stockBMl: number | null
  drainReplaceL: number | null
  dilutionMethod: string
  phDirection: string | null
  daysSinceFlush: number | null
  flushIntervalDays: number | null
  flags: string[]
  incomplete: boolean
  missing: string[]
  placeholder: boolean
}

export interface ColdProductProfile {
  profileId: string
  versionId: string
  code: string
  name: string
  category: string | null
  version: number
  effectiveFrom: string
  placeholder: boolean
  params: Record<string, unknown>
  notes: string | null
}

export interface ColdChainLot {
  id: string
  traceLotId: string
  lotCode: string
  productProfileVersionId: string
  productCode: string
  productName: string
  sourceGroupId: string | null
  sourceAnimalId: string | null
  slaughteredOrPackedOn: string
  headCount: number | null
  liveWeightKg: number | null
  entryTempC: number | null
  currentBalanceKg: number
  notes: string | null
}

export interface ColdLotMovement {
  id: string
  lotId: string
  coldRoomId: string | null
  movementType: string
  movedAt: string
  calcDate: string | null
  quantityKg: number
  cutBreakdown: Record<string, unknown> | null
  entryTempC: number | null
  reversesMovementId: string | null
  sourceRunId: string | null
  reason: string | null
}

export interface CarcassAnalysis {
  lotId: string
  runId: string | null
  shrunkLwKg: number | null
  predictedHcwKg: number | null
  predictedCcwKg: number | null
  predictedSaleableKg: number | null
  predictedBoneKg: number | null
  predictedTrimKg: number | null
  predictedOffalKg: number | null
  massBalanceDeltaKg: number | null
  actualHcwKg: number | null
  actualCcwKg: number | null
  acceptedBuyerKg: number | null
  costPerKgHcw: number | null
  costPerKgCcw: number | null
  flags: string[]
  incomplete: boolean
  missing: string[]
  placeholder: boolean
}

export interface ColdRoomSummary {
  id: string
  code: string
  name: string
  activeLotCount: number
  totalBalanceKg: number
  hasSpec: boolean
  hasPlaceholderSpec: boolean
}

export interface ColdRoomSurfaceSpec {
  surface: string
  uWM2K: number
  areaM2: number
}

export interface ColdRoomDefrostWindow {
  startTime: string
  durationMin: number
}

export interface ColdRoomSpec {
  id: string
  coldRoomId: string
  version: number
  effectiveFrom: string
  volumeM3: number
  surfaces: ColdRoomSurfaceSpec[]
  designTempC: number
  designRhPct: number | null
  installedCapacityW: number | null
  compressorRunTimeH: number
  achPerDay: number
  equipLoadW: number
  pulldownHours: number
  defrostWindows: ColdRoomDefrostWindow[]
  defrostHeatKwhDay: number
  placeholder: boolean
  notes: string | null
}

export interface ColdRoomRate {
  id: string
  coldRoomId: string
  version: number
  effectiveFrom: string
  tariffPerKwh: number | null
  maintenancePerDay: number
  laborPerDay: number
  currency: string
  placeholder: boolean
  notes: string | null
}

export interface ColdRoomEnergyLog {
  id: string
  coldRoomId: string
  logDate: string
  kwh: number
  source: string
  notes: string | null
}

export interface ColdHeatLoadAnalysis {
  coldRoomId: string
  calcDate: string
  runId: string | null
  qTransW: number | null
  qInfW: number | null
  qEquipW: number | null
  qProductDayKwh: number | null
  qProductPeakW: number | null
  qDefrostKwh: number | null
  qDailyKwh: number | null
  requiredCapacityW: number | null
  peakPulldownW: number | null
  installedCapacityW: number | null
  dailyUtilizationPct: number | null
  peakUtilizationPct: number | null
  ambientEnthalpyKjKg: number | null
  roomEnthalpyKjKg: number | null
  flags: string[]
  incomplete: boolean
  missing: string[]
  placeholder: boolean
}

export interface ColdLotShrinkPosting {
  lotId: string
  shrinkKg: number
  holdDays: number
  agingWarn: boolean
}

export interface ColdStorageAnalysis {
  coldRoomId: string
  calcDate: string
  runId: string | null
  mktC: number | null
  tempMinObservedC: number | null
  tempMaxObservedC: number | null
  rhMeanPct: number | null
  doorOpenTotalMin: number | null
  defrostExcursionHours: number
  nonDefrostExcursionHours: number
  totalShrinkKg: number
  shrinkPostings: ColdLotShrinkPosting[]
  flags: string[]
  incomplete: boolean
  missing: string[]
}

export interface ColdLotCostAllocation {
  lotId: string
  openingMassKg: number
  massSharePct: number
  allocatedCost: number
  costPerKgDay: number
}

export interface ColdUnitCostAnalysis {
  coldRoomId: string
  calcDate: string
  runId: string | null
  energyCost: number | null
  maintenanceCost: number | null
  laborCost: number | null
  totalDailyCost: number | null
  totalMassKg: number | null
  avgCostPerKgDay: number | null
  currency: string
  lotAllocations: ColdLotCostAllocation[]
  flags: string[]
  incomplete: boolean
  missing: string[]
}

export interface CircularCompostAnalysis {
  batchId: string
  runId: string | null
  totalMassKg: number | null
  inputNKg: number | null
  inputPKg: number | null
  inputKKg: number | null
  curedNKg: number | null
  curedPKg: number | null
  curedKKg: number | null
  estNPct: number | null
  estPPct: number | null
  estKPct: number | null
  nOrgAfterFieldLossKg: number | null
  blendedCnRatio: number | null
  meanMoisturePct: number | null
  thermophilicDays: number
  thermophilicOk: boolean
  estimated: boolean
  flags: string[]
  incomplete: boolean
  missing: string[]
  placeholder: boolean
}

export interface CostingBatchAnalysis {
  subjectType: string
  subjectId: string
  from: string
  to: string
  runId: string | null
  stockCost: number | null
  laborCost: number | null
  equipmentCost: number | null
  internalTransfersCost: number | null
  coldStorageCost: number | null
  directExpensesCost: number | null
  overheadCost: number | null
  totalCost: number | null
  outputKg: number | null
  unitCostPerKg: number | null
  breakevenPricePerKg: number | null
  primaryRevenue: number | null
  byProductRevenue: number | null
  marginAmount: number | null
  marginPct: number | null
  currency: string
  flags: string[]
  incomplete: boolean
  missing: string[]
  placeholder: boolean
  allocationBasis?: string | null
  isEstimated?: boolean | null
  sharedSpaceSplits?: SharedSpaceSplit[]
}

export interface SharedSpaceLayer {
  id: string
  layerLabel: string
  subjectType: 'batch' | 'herd' | 'aqua_cohort'
  subjectId: string
  subjectLabel: string
  weightPct: number | null
  basisValue: number | null
  basisUnit: string | null
  sharePct: number | null
  allocatedCostIdr: number | null
  missingBasis: boolean
}

export interface SharedSpaceRule {
  id: string
  farmId: string
  spaceType: 'silvopasture' | 'mina_padi' | 'polyculture_pond' | 'other'
  spaceRefType: 'block' | 'zone' | 'water_unit' | 'hierarchy_node'
  spaceRefId: string
  name: string
  allocationBasis: 'area_share' | 'biomass_share' | 'head_share' | 'weight_pct'
  effectiveFrom: string
  effectiveTo: string | null
  notes: string | null
  active: boolean
  layers: SharedSpaceLayer[]
}

export interface SharedSpaceSplit {
  ruleId: string
  ruleName: string
  spaceType: string
  spaceRefType: string
  spaceRefId: string
  allocationBasis: string
  from: string
  to: string
  currency: string
  poolCostIdr: number | null
  allocatedTotalIdr: number | null
  isEstimated: boolean
  incomplete: boolean
  missing: string[]
  layers: SharedSpaceLayer[]
  runId: string | null
}

export interface AllocationPolicy {
  organizationId: string
  cropBasis: string
  livestockBasis: string
  overheadSplit: string
  currency: string
}

export interface ParamDiffItem {
  param: string
  current: unknown
  proposed: unknown
  delta: number | null
  deltaPct: number | null
  unit: string | null
}

export interface CalibrationProposal {
  id: string
  organizationId: string
  farmId: string | null
  domain: 'crop' | 'soil' | 'species' | 'aqua'
  profileId: string
  profileCode: string
  profileName: string
  baseVersionId: string
  baseVersionNo: number
  moduleKey: string
  sourceRunId: string | null
  sampleCount: number
  minSampleThreshold: number
  meanError: number | null
  meanErrorPct: number | null
  divergenceThresholdPct: number
  currentParams: Record<string, unknown>
  proposedParams: Record<string, unknown>
  diffSummary: ParamDiffItem[]
  confidenceNote: string
  isPlaceholder: boolean
  status: 'pending' | 'approved' | 'dismissed'
  mintedVersionId: string | null
  mintedVersionNo: number | null
  decisionNote: string | null
  decidedBy: string | null
  decidedAt: string | null
  createdAt: string
}

export type AttachmentSubjectType =
  | 'loading_sheet'
  | 'handover_receipt'
  | 'work_order'
  | 'field_report'
  | 'fire_stop'
  | 'mill_ticket'
  | 'trip_paper'
  | 'contractor_progress'
  | LossPhotoSubject

export interface AttachmentInitResult {
  id: string
  receivedBytes: number
  byteSize: number
  status: string
  chunkSize: number
}

export type ContractorWorkType = 'clearing' | 'pruning' | 'weeding' | 'dredging' | 'other'
export type ContractorTargetType = 'farm' | 'block' | 'zone' | 'water_unit'
export type ContractorJobStatus = 'open' | 'in_progress' | 'signed_off' | 'cancelled'
export type ContractorSignOffDecision = 'approved' | 'rejected'

export interface ContractorJobSignOff {
  id: string
  jobId: string
  decision: ContractorSignOffDecision
  note: string
  noPhotoReason: string | null
  photoCount: number
  selfSigned: boolean
  decidedBy: string
  decidedAt: string
}

export interface ContractorJobProgress {
  id: string
  jobId: string
  progressDate: string
  progressPct: number
  completedQuantity: number | null
  note: string
  recordedBy: string
  createdAt: string
  attachments: AttachmentRef[]
}

export interface ContractorJob {
  id: string
  jobCode: string
  contractorWorkerId: string
  contractorCode: string
  contractorName: string
  contractorCompany: string | null
  workType: ContractorWorkType
  title: string
  description: string | null
  targetType: ContractorTargetType
  blockId: string | null
  zoneId: string | null
  waterUnitId: string | null
  targetLabel: string
  plannedQuantity: number | null
  uomCode: string | null
  agreedAmountIdr: number | null
  currency: string
  startDate: string
  dueDate: string | null
  status: ContractorJobStatus
  workOrderId: string | null
  latestProgressPct: number | null
  latestCompletedQuantity: number | null
  progressCount: number
  photoCount: number
  latestSignOff: ContractorJobSignOff | null
  expenseId: string | null
  expenseAmountIdr: number | null
  expenseReceiptRef: string | null
  createdAt: string
}

export interface ContractorJobDetail {
  job: ContractorJob
  progress: ContractorJobProgress[]
  signOffs: ContractorJobSignOff[]
}

export interface FarmExpense {
  id: string
  farmId: string
  expenseDate: string
  category: string
  targetType: string
  blockId: string | null
  zoneId: string | null
  batchId: string | null
  groupId: string | null
  targetLabel: string
  description: string
  vendorName: string | null
  amountIdr: number
  currency: string
  receiptRef: string | null
  note: string | null
  correctsId: string | null
  voided: boolean
  contractorJobId: string | null
  contractorJobCode: string | null
}

export interface FarmIncome {
  id: string
  farmId: string
  incomeDate: string
  sourceType: string
  targetType: string
  blockId: string | null
  zoneId: string | null
  batchId: string | null
  groupId: string | null
  traceLotId: string | null
  targetLabel: string
  buyerName: string | null
  productLabel: string
  quantity: number | null
  uomCode: string | null
  unitPriceIdr: number | null
  amountIdr: number
  currency: string
  note: string | null
  correctsId: string | null
  voided: boolean
}

export interface FarmBudget {
  id: string
  farmId: string
  budgetCode: string
  name: string
  periodStart: string
  periodEnd: string
  category: string
  targetType: string
  blockId: string | null
  zoneId: string | null
  batchId: string | null
  groupId: string | null
  targetLabel: string
  plannedAmountIdr: number
  currency: string
  status: string
  notes: string | null
}

export interface BudgetVariance {
  budgetId: string
  budgetCode: string
  name: string
  periodStart: string
  periodEnd: string
  category: string
  targetType: string
  targetLabel: string
  plannedAmountIdr: number
  knownActualAmountIdr: number
  actualAmountIdr: number | null
  varianceIdr: number | null
  utilizationPct: number | null
  overBudget: boolean
  incomplete: boolean
  missingReasons: string[]
}

export interface UnitMargin {
  unitType: string
  unitId: string
  label: string
  basisValue: number
  basisUnit: string
  outputKg: number
  incomeIdr: number
  directCostIdr: number
  transferCostIdr: number
  allocatedOverheadIdr: number
  knownTotalCostIdr: number
  totalCostIdr: number | null
  marginIdr: number | null
  marginPct: number | null
  costPerUnitIdr: number | null
  incomplete: boolean
  missingReasons: string[]
}

export interface FinanceMarginSummary {
  from: string
  to: string
  currency: string
  policy: AllocationPolicy
  totalIncomeIdr: number
  expenseCostIdr: number
  stockIssueCostIdr: number
  labourCostIdr: number
  equipmentCostIdr: number
  knownTotalCostIdr: number
  totalCostIdr: number | null
  marginIdr: number | null
  marginPct: number | null
  incomplete: boolean
  missingReasons: string[]
  batches: UnitMargin[]
  herds: UnitMargin[]
  aquaCohorts: UnitMargin[]
}

export interface PenHeatCard {
  penId: string
  penCode: string
  penName: string
  calcDate: string | null
  thiStatus: string | null
  maxThi: number | null
  meanThi: number | null
  hoursMild: number | null
  hoursCritical: number | null
  totalHeads: number | null
  stockingUtilization: number | null
  heatAlertActive: boolean
}

export interface WorkOrderBrief {
  id: string
  title: string
  priority: string
  status: string
  dueDate: string | null
  zoneCode: string | null
}

export interface SupervisorDashboard {
  farmId: string
  date: string
  activeWorkers: number
  presentToday: number
  halfDayToday: number
  absentToday: number
  leaveToday: number
  openWorkOrders: number
  overdueWorkOrders: number
  highPriorityWorkOrders: number
  upcomingWorkOrders: WorkOrderBrief[]
  lotsLast7d: number
  quarantinedLots: number
  downEquipmentCount: number
  activeReservationsCount: number
  openQuarantineHolds: number
  criticalAlerts: number
  warningAlerts: number
  infoAlerts: number
  penHeat: PenHeatCard[]
  machineMaintenancePrompts: MachineMaintenancePrompt[]
  lowStockItems: LowStockItem[]
}

export interface MachineMaintenancePrompt {
  equipmentId: string
  code: string
  name: string
  riskScore: number
  riskLevel: string
  reasons: string[]
  daysSinceLastMaintenance: number | null
  latestHours: number | null
  currentlyDown: boolean
}

export interface LowStockItem {
  itemId: string
  code: string
  name: string
  uomCode: string
  available: number
  reorderThreshold: number
}

export interface WhatIfParams {
  waterCostDeltaPct: number
  feedCostDeltaPct: number
  priceDeltaPct: number
  yieldDeltaPct: number
  includeOrgFarms: boolean
}

export interface WhatIfPreset {
  id: string
  organizationId: string
  name: string
  params: WhatIfParams
  notes: string | null
  createdBy: string
  createdAt: string
}

export interface DigestSchedule {
  id: string
  organizationId: string
  farmId: string | null
  farmName: string | null
  name: string
  format: string
  cadence: string
  sendHourLocal: number
  dayOfWeek: number | null
  recipientEmails: string[]
  enabled: boolean
  lastSentAt: string | null
  createdBy: string
  createdAt: string
  lastDeliveryStatus: string | null
}

export interface DigestDelivery {
  id: string
  scheduleId: string
  sentAt: string
  status: string
  errorMessage: string | null
}

export interface ManagerFinanceBlock {
  enabled: boolean
  currency: string
  totalIncomeIdr: number | null
  knownTotalCostIdr: number | null
  totalCostIdr: number | null
  marginIdr: number | null
  marginPct: number | null
  incomplete: boolean
  missingReasons: string[]
  activeBudgets: number
  overBudgetCount: number
  incompleteBudgets: number
}

export interface ManagerDashboard {
  farmId: string
  from: string
  to: string
  finance: ManagerFinanceBlock
  lotsInPeriod: number
  lotsWeightKg: number
  quarantinedLots: number
  activeWorkers: number
  attendanceEntries: number
  incompleteWorkerRates: number
  equipmentUnits: number
  breakdownsInPeriod: number
  unpricedEquipmentLogs: number
  openWorkOrders: number
  overdueWorkOrders: number
  openQuarantineHolds: number
  criticalAlerts: number
  warningAlerts: number
  penHeat: PenHeatCard[]
}

export interface OwnerFarmRow {
  farmId: string
  farmCode: string
  farmName: string
  lotsInPeriod: number
  lotsWeightKg: number
  quarantinedLots: number
  totalIncomeIdr: number | null
  knownTotalCostIdr: number | null
  totalCostIdr: number | null
  marginIdr: number | null
  incomplete: boolean
  missingReasons: string[]
  overBudgetCount: number
  criticalAlerts: number
  heatStressPens: number
}

export interface OwnerDashboard {
  organizationId: string
  from: string
  to: string
  currency: string
  farmCount: number
  totalLotsInPeriod: number
  totalWeightKg: number
  totalQuarantinedLots: number
  totalIncomeIdr: number | null
  knownTotalCostIdr: number | null
  totalCostIdr: number | null
  marginIdr: number | null
  incomplete: boolean
  totalOverBudgetCount: number
  totalCriticalAlerts: number
  totalHeatStressPens: number
  farms: OwnerFarmRow[]
}

export interface StreamForecast {
  stream: string
  unit: string
  lookbackDays: number
  horizonDays: number
  sampleCount: number
  spanDays: number
  sufficientData: boolean
  reason: string | null
  lowEstimate: number | null
  midEstimate: number | null
  highEstimate: number | null
  recentWeeklyAvg: number | null
  trendPct: number | null
}

export interface UnusualValueFlag {
  flagId: string
  category: string
  code: string
  severity: string
  observedOn: string
  entityLabel: string
  observedValue: number | null
  expectedRange: string
  unit: string
}

export interface ForecastRiskSummary {
  farmId: string
  asOf: string
  lookbackDays: number
  horizonDays: number
  forecasts: StreamForecast[]
  criticalFlagCount: number
  warningFlagCount: number
  flags: UnusualValueFlag[]
}

export interface StorageUnit {
  id: string
  farmId: string
  code: string
  name: string
  unitKind: string
  capacityKg: number | null
  coldRoomId: string | null
  tankId: string | null
  tempMinC: number | null
  tempMaxC: number | null
  rhMaxPct: number | null
  onHandKg: number
  activeLotCount: number
  latestTempC: number | null
  latestRhPct: number | null
  latestSensorAt: string | null
  sensorOutOfRange: boolean
  active: boolean
}

export interface StorageSensorPoint {
  periodStart: string
  channel: string
  meanValue: number | null
  minValue: number | null
  maxValue: number | null
}

export interface GradingRun {
  id: string
  farmId: string
  runCode: string
  sourceLotId: string
  sourceLotCode: string
  storageUnitId: string | null
  gradedOn: string
  inputKg: number
  outputKg: number
  rejectedKg: number
  outputCount: number
  notes: string | null
}

export interface ProcessingRun {
  id: string
  farmId: string
  runCode: string
  processType: string
  processedOn: string
  totalInputKg: number
  totalOutputKg: number
  lossKg: number
  yieldPct: number
  processingCostIdr: number | null
  currency: string
  inputCount: number
  outputCount: number
  notes: string | null
}

export interface CoaRecord {
  id: string
  farmId: string
  coaNumber: string
  traceLotId: string
  lotCode: string
  labName: string
  testedOn: string
  status: string
  moisturePct: number | null
  impuritiesPct: number | null
  ffaPct: number | null
  aflatoxinPpb: number | null
  notes: string | null
  correctsId: string | null
  voided: boolean
}

export interface RecallLotNode {
  lotId: string
  lotCode: string
  lotKind: string
  status: string
  direction: string
  depth: number
  quantity: number
  uomCode: string
  harvestedOn: string | null
}

export interface RecallTrace {
  rootLotId: string
  rootLotCode: string
  upstream: RecallLotNode[]
  downstream: RecallLotNode[]
  affectedStorageCodes: string[]
  affectedHandoffCodes: string[]
  coaCount: number
}

export interface BulkHandoff {
  id: string
  farmId: string
  handoffCode: string
  recipientName: string
  dispatchedOn: string
  vehiclePlate: string | null
  sealNumber: string | null
  deliveryDocRef: string | null
  totalWeightKg: number
  coaId: string | null
  coaNumber: string | null
  totalValueIdr: number | null
  currency: string
  status: string
  lotCount: number
  notes: string | null
}

export interface PostProdSummary {
  storageUnits: number
  totalStoredKg: number
  sensorAlertUnits: number
  gradingRuns: number
  processingRuns: number
  coaPassCount: number
  coaFailCount: number
  handoffsDispatched: number
}

export interface CommerceSummary {
  counterpartyCount: number
  activeContractCount: number
  pendingOrderCount: number
  weighbridgeTicketCount: number
  dispatchCount: number
  issuedInvoiceCount: number
  unexportedInvoiceCount: number
  invoicedTotalIdr: number | null
  exportedTotalIdr: number | null
  pricesMasked: boolean
}

export type OwnershipMode = 'own' | 'inti_plasma' | 'gaduhan'

export interface Counterparty {
  id: string
  farmId: string
  code: string
  name: string
  partyKind: 'customer' | 'supplier' | 'both' | 'partner' | string
  taxId: string | null
  contactName: string | null
  phone: string | null
  email: string | null
  address: string | null
  paymentTermsDays: number | null
  active: boolean
  notes: string | null
  createdAt: string
}

export interface PartnershipSummary {
  activeAgreementCount: number
  partnerOperatedBlockCount: number
  partnerOperatedHerdCount: number
  partnerOperatedPondCount: number
  settlementCount: number
  totalAdvancesIdr: number | null
  totalGrossReturnsIdr: number | null
  netPartnerEntitlementIdr: number | null
  pricesMasked: boolean
}

export interface PartnerAssetOption {
  assetType: 'block' | 'herd' | 'pond'
  assetId: string
  code: string
  name: string
  ownershipMode: OwnershipMode
  partnerId: string | null
  partnerName: string | null
}

export interface Partnership {
  id: string
  farmId: string
  agreementCode: string
  scheme: 'inti_plasma' | 'gaduhan'
  partnerId: string
  partnerCode: string
  partnerName: string
  assetType: 'block' | 'herd' | 'pond'
  assetId: string
  assetCode: string | null
  assetName: string | null
  commodityCode: string
  startDate: string
  endDate: string | null
  buybackUnitPriceIdr: number | null
  buybackUomCode: string | null
  partnerProfitSharePct: number | null
  partnerOffspringSharePct: number | null
  offspringSplitRule: 'maro_50_50' | 'mertelu_1_3' | 'custom_pct' | 'alternate_head' | null
  status: 'draft' | 'active' | 'settled' | 'terminated'
  notes: string | null
  createdAt: string
}

export interface PartnershipAdvance {
  id: string
  farmId: string
  partnershipId: string
  advanceCode: string
  category: 'saprodi' | 'doc_seedling' | 'feed' | 'vet_supply' | 'other'
  itemName: string
  quantity: number
  uomCode: string
  unitValueIdr: number | null
  totalValueIdr: number | null
  issuedOn: string
  voidsAdvanceId: string | null
  voided: boolean
  notes: string | null
  createdAt: string
}

export interface PartnershipReturn {
  id: string
  farmId: string
  partnershipId: string
  returnCode: string
  returnKind: 'harvest_buyback' | 'offspring_split' | 'profit_split'
  recordedOn: string
  productCode: string | null
  quantity: number | null
  uomCode: string | null
  unitPriceIdr: number | null
  grossValueIdr: number | null
  offspringTotalHead: number | null
  offspringPartnerHead: number | null
  offspringOwnerHead: number | null
  voidsReturnId: string | null
  voided: boolean
  notes: string | null
  createdAt: string
}

export interface PartnershipSettlement {
  id: string
  farmId: string
  partnershipId: string
  settlementCode: string
  periodStart: string
  periodEnd: string
  scheme: 'inti_plasma' | 'gaduhan'
  advanceCount: number
  returnCount: number
  unpricedItemCount: number
  totalAdvancesIdr: number | null
  totalGrossReturnsIdr: number | null
  netProfitIdr: number | null
  partnerProfitSharePct: number | null
  partnerShareIdr: number | null
  ownerShareIdr: number | null
  netPartnerEntitlementIdr: number | null
  offspringTotalHead: number
  offspringPartnerHead: number
  offspringOwnerHead: number
  supersedesSettlementId: string | null
  notes: string | null
  createdAt: string
}

export interface Contract {
  id: string
  farmId: string
  contractCode: string
  direction: string
  counterpartyId: string
  counterpartyName: string
  productCode: string
  uomCode: string
  unitPriceIdr: number | null
  minQty: number | null
  maxQty: number | null
  validFrom: string
  validTo: string | null
  status: string
  notes: string | null
  createdAt: string
}

export interface Quote {
  id: string
  farmId: string
  quoteCode: string
  direction: string
  counterpartyId: string
  counterpartyName: string
  contractId: string | null
  productCode: string
  quantity: number
  uomCode: string
  unitPriceIdr: number | null
  totalAmountIdr: number | null
  validUntil: string | null
  status: string
  notes: string | null
  createdAt: string
  warning?: string | null
  breakevenPricePerKg?: number | null
}

export interface OrderLine {
  id: string
  lineNo: number
  productCode: string
  grade: string | null
  quantity: number
  uomCode: string
  unitPriceIdr: number | null
  lineTotalIdr: number | null
}

export interface Order {
  id: string
  farmId: string
  orderCode: string
  direction: string
  counterpartyId: string
  counterpartyName: string
  contractId: string | null
  quoteId: string | null
  orderDate: string
  expectedDate: string | null
  status: string
  notes: string | null
  lines: OrderLine[]
  createdAt: string
}

export interface WeighbridgeTicket {
  id: string
  farmId: string
  ticketNo: string
  orderId: string | null
  orderCode: string | null
  truckLoadId: string | null
  millTicketId: string | null
  vehiclePlate: string
  driverName: string | null
  grossKg: number
  tareKg: number
  netKg: number
  deductionKg: number
  payableKg: number
  weighedAt: string
  correctsId: string | null
  voided: boolean
  notes: string | null
  createdAt: string
}

export interface LotDispatch {
  id: string
  farmId: string
  dispatchCode: string
  orderId: string
  orderCode: string
  traceLotId: string
  lotCode: string
  weighbridgeTicketId: string | null
  ticketNo: string | null
  quantity: number
  uomCode: string
  weightKg: number | null
  dispatchedOn: string
  notes: string | null
  createdAt: string
}

export interface Invoice {
  id: string
  farmId: string
  invoiceNo: string
  direction: string
  counterpartyId: string
  counterpartyName: string
  orderId: string | null
  orderCode: string | null
  issuedOn: string
  dueOn: string | null
  subtotalIdr: number
  taxIdr: number
  totalIdr: number
  currency: string
  status: string
  exported: boolean
  notes: string | null
  createdAt: string
}

export interface ExportBatchItem {
  id: string
  batchId: string
  invoiceId: string
  invoiceNo: string
  direction: string
  counterpartyCode: string
  counterpartyName: string
  issuedOn: string
  dueOn: string | null
  subtotalIdr: number
  taxIdr: number
  totalIdr: number
  currency: string
}

export interface ExportBatch {
  id: string
  farmId: string
  batchCode: string
  targetSystem: string
  fromDate: string | null
  toDate: string | null
  invoiceCount: number
  totalAmountIdr: number | null
  exportedAt: string
  items: ExportBatchItem[]
  laborFrom: string | null
  laborTo: string | null
  laborWorkerCount: number
  laborUnpricedCount: number
  laborPricedIdr: number | null
  laborTotalIdr: number | null
  approvedBy: string | null
  approvedAt: string | null
  laborItems: LaborItem[]
}

export interface LaborItem {
  id: string
  batchId: string
  workerId: string
  workerCode: string
  workerName: string
  workerKind: string
  contractorCompany: string | null
  crewCode: string | null
  sourceType: 'crew_attendance' | 'crew_piece_entries'
  entryCount: number
  daysPresent: number | null
  halfDays: number | null
  totalHours: number | null
  amountIdr: number | null
  missingReasons: string[]
}

export interface DispatchableLot {
  id: string
  lotCode: string
  quantity: number
  uomCode: string
  grade: string | null
  weightKg: number | null
  originLabel: string | null
  heldReason: string | null
}

export interface TripHeads {
  groupId: string
  groupCode: string
  heads: number
}

export interface DispatchableTrip {
  id: string
  code: string
  purpose: string
  status: string
  vehiclePlate: string | null
  driver: string | null
  heads: TripHeads[]
}

export interface LoadingSheetLine {
  id: string
  lineNo: number
  traceLotId: string | null
  lotCode: string | null
  groupId: string | null
  groupCode: string | null
  grade: string | null
  quantity: number
  uomCode: string
  packageCount: number | null
  headCount: number | null
  weightKg: number | null
  originLabel: string | null
}

export interface LoadingSheet {
  id: string
  farmId: string
  sheetNo: string
  orderId: string
  orderCode: string
  buyerName: string
  tripId: string | null
  tripCode: string | null
  vehiclePlate: string | null
  driverName: string | null
  sealNumber: string | null
  status: 'draft' | 'checked' | 'issued' | 'cancelled'
  checkedBy: string | null
  checkedAt: string | null
  notes: string | null
  deliveryNoteId: string | null
  receiptId: string | null
  lines: LoadingSheetLine[]
  photos: AttachmentRef[]
  createdAt: string
}

export interface DeliveryNote {
  id: string
  farmId: string
  noteNo: string
  sheetId: string
  sheetNo: string
  orderId: string
  orderCode: string
  buyerName: string
  buyerAddress: string | null
  dispatchedAt: string
  vehiclePlate: string
  driverName: string
  sealNumber: string | null
  weighbridgeTicketId: string | null
  ticketNo: string | null
  grossKg: number | null
  tareKg: number | null
  netKg: number | null
  correctsId: string | null
  notes: string | null
  handedOver: boolean
  lines: LoadingSheetLine[]
  photos: AttachmentRef[]
  createdAt: string
}

export interface HandoverLine {
  sheetLineId: string
  lineNo: number
  lotCode: string | null
  groupCode: string | null
  uomCode: string
  sentQty: number
  acceptedQty: number
  rejectedQty: number | null
  rejectReason: string | null
  differenceQty: number | null
}

export interface HandoverReceipt {
  id: string
  farmId: string
  receiptNo: string
  sheetId: string
  sheetNo: string
  deliveryNoteId: string
  noteNo: string
  orderCode: string
  buyerName: string
  receivedAt: string
  receiverName: string
  receivedWeightKg: number | null
  noPhotoReason: string | null
  notes: string | null
  proofStatus: 'complete' | 'waiting_upload'
  signatureClientId: string
  photoClientId: string | null
  signature: AttachmentRef | null
  photo: AttachmentRef | null
  lines: HandoverLine[]
  createdAt: string
}

export interface AquaProfile {
  id: string
  organizationId: string | null
  code: string
  name: string
  commodityGroup: string
  usesFeed: boolean
  versionId: string
  versionNo: number
  effectiveFrom: string
  tempMinC: number | null
  tempMaxC: number | null
  doMinMgL: number | null
  phMin: number | null
  phMax: number | null
  salinityMinPsu: number | null
  salinityMaxPsu: number | null
  nh3MaxMgL: number | null
  stockingUnit: string | null
  maxStockingDensity: number | null
  targetFcr: number | null
  expectedMoistureLossPct: number | null
  targetHarvestWeightG?: number | null
}

export interface WaterUnit {
  id: string
  code: string
  name: string
  unitType: string
  waterType: string
  volumeM3: number | null
  areaM2: number | null
  depthM: number | null
  lineLengthM: number | null
  active: boolean
  ownershipMode?: OwnershipMode
  partnerId?: string | null
  partnerName?: string | null
}

export interface AquaCohort {
  id: string
  code: string
  waterUnitId: string
  waterUnitCode: string
  unitType: string
  profileCode: string
  profileVersionId: string
  profileVersionNo: number
  commodityGroup: string
  usesFeed: boolean
  status: string
  cultureMode: string
  subSlotKey: string
  startDate: string
  endDate: string | null
  initialCount: number | null
  initialBiomassKg: number | null
  originLotId: string | null
  withdrawalUntilDate: string | null
  withdrawalActive: boolean
  densityStatus: string
  stockingDensity: number | null
  maxStockingDensity: number | null
  stockingUnit: string | null
  plannedHarvestOn: string | null
  waterLayer?: 'surface' | 'midwater' | 'bottom' | null
}

export interface ZoneLayer {
  batchId: string
  stratum: 'canopy' | 'middle' | 'ground' | null
  mainCrop: boolean
  cropCode: string
  startDate: string
  status: string
}

export interface WaterReading {
  id: string
  waterUnitId: string
  readingAt: string
  tempC: number | null
  doMgL: number | null
  ph: number | null
  salinityPsu: number | null
  nh3MgL: number | null
  tanMgL: number | null
  computedNh3NMgL: number | null
  nh3Unit: string | null
  tanUnit: string | null
  source: string
  quality: string
  revision: number
}

export type PondPrepActivityType =
  | 'drying'
  | 'liming'
  | 'water_exchange'
  | 'fertilizing'
  | 'disinfection'
  | 'other'

export interface PondPrepLog {
  id: string
  waterUnitId: string
  previousCohortId: string | null
  nextCohortId: string | null
  activityType: PondPrepActivityType
  performedAt: string
  quantity: number | null
  uom: string | null
  waterExchangePct: number | null
  notes: string | null
  recordedBy: string
  createdAt: string
}

export interface PondPrepLogRequest {
  activityType: PondPrepActivityType
  performedAt: string
  previousCohortId?: string
  nextCohortId?: string
  quantity?: number
  uom?: string
  waterExchangePct?: number
  notes?: string
}

export type AquaHealthVisitType =
  | 'routine_check'
  | 'mortality_investigation'
  | 'water_incident'
  | 'treatment_followup'
  | 'biosecurity'
  | 'other'

export interface AquaHealthVisit {
  id: string
  waterUnitId: string
  cohortId: string | null
  visitedAt: string
  visitorName: string
  visitType: AquaHealthVisitType
  observations: string | null
  nonDiagnosticNotes: string | null
  recommendedActions: string | null
  treatmentWithdrawalDays: number | null
  recordedBy: string
  createdAt: string
}

export interface AquaHealthVisitRequest {
  cohortId?: string
  visitedAt: string
  visitorName: string
  visitType: AquaHealthVisitType
  observations?: string
  nonDiagnosticNotes?: string
  recommendedActions?: string
  treatmentWithdrawalDays?: number
}

export interface WaterQualityAnalysis {
  waterUnitId: string
  evaluatedAt: string
  freshWindowHours: number
  tanMgL: number | null
  tanUnit: string
  nh3NMgL: number | null
  nh3Unit: string
  emersonPKa: number | null
  emersonFraction: number | null
  nh3Source: string | null
  standingDensity: number | null
  maxStockingDensity: number | null
  stockingUnit: string | null
  flags: string[]
  incomplete: boolean
  missing: string[]
  placeholder: boolean
  trace: unknown[]
}

export interface HarvestGrade {
  sizeClass: string
  weightKg: number
  countQty: number | null
}

export interface CohortEvent {
  id: string
  lossStatus?: LossStatus | null
  cohortId: string
  eventAt: string
  eventType: string
  countQty: number | null
  weightKg: number | null
  avgWeightG: number | null
  moisturePct: number | null
  withdrawalDays: number | null
  referenceId: string | null
  notes: string | null
  correctsEventId: string | null
  recordedBy: string
  superseded: boolean
  stockStatus: string | null
  requestedKg: number | null
  issuedKg: number | null
  lotId: string | null
  lotCode: string | null
  lotStatus: string | null
  grades: HarvestGrade[]
}

export interface CohortPerformance {
  cohortId: string
  stockedKg: number | null
  feedKg: number | null
  harvestedKg: number | null
  aliveCount: number | null
  survivalPct: number | null
  standingKg: number | null
  sampledOn: string | null
  fcr: number | null
  targetFcr: number | null
  missing: string[]
}

export interface AquaGrowth {
  cohortId: string
  asOfDate: string
  sampledOn: string | null
  estimatedAvgWeightG: number | null
  estimatedBiomassKg: number | null
  feedAdviceKg: number | null
  feedStockDays: number | null
  estimate: boolean
  placeholderConfig: boolean
  configNotes: string | null
  missing: string[]
}

export interface AquaLedgerLine {
  ledgerId: string
  itemId: string
  itemCode: string
  itemName: string
  quantity: number
  uomCode: string
  cohortId: string
  cohortCode: string
  linkedEventId: string | null
  createdAt: string
}

export interface AquaUnsettledFeeding {
  eventId: string
  cohortId: string
  cohortCode: string
  weightKg: number | null
  requestedKg: number | null
  issuedKg: number
  stockStatus: string
  heldStockPresent: boolean
  correctsEventId: string | null
  itemId: string | null
  eventAt: string
  priorLedgerLines: AquaLedgerLine[]
}

export interface AquaUnsettledFeedingsResponse {
  feedings: AquaUnsettledFeeding[]
  unlinkedIssues: AquaLedgerLine[]
}

export interface AquaSettleResult {
  eventId: string
  stockStatus: string
  requestedKg: number | null
  issuedKg: number
  heldStockPresent: boolean
}

export interface FeedingResult {
  id: string
  stockStatus: string
  requestedKg: number | null
  issuedKg: number
  heldStockPresent?: boolean
}

export interface UnsettledFeeding {
  eventId: string
  groupId: string
  groupCode: string
  groupName: string
  itemText: string | null
  itemId: string | null
  quantity: number
  uom: string
  requestedKg: number | null
  issuedKg: number
  stockStatus: string
  heldStockPresent?: boolean
  observedAt: string
}

export interface UnlinkedHerdIssue {
  ledgerId: string
  itemId: string
  itemCode: string
  itemName: string
  quantity: number
  uomCode: string
  groupId: string
  groupCode: string
  createdAt: string
}

export interface UnsettledFeedingsResponse {
  feedings: UnsettledFeeding[]
  unlinkedIssues: UnlinkedHerdIssue[]
}

export interface SpeciesProfileOption {
  versionId: string
  code: string
  name: string
  speciesKey: string
  purpose: string | null
  version: number
  harvestMode: string | null
  gestationDays: number | null
  oestrousCycleDays: number | null
  pointOfLayDays?: number | null
  peakLayDays?: number | null
  cullingDays?: number | null
  incubationDays?: number | null
  weaningAgeDays?: number | null
}

export interface ColonyInspection {
  id: string
  inspectedOn: string
  queenSeen: boolean | null
  brood: 'none' | 'low' | 'normal' | 'high' | null
  stores: 'none' | 'low' | 'normal' | 'high' | null
  temperament: 'calm' | 'nervous' | 'aggressive' | null
  pestNote: string | null
  note: string | null
}

export interface Colony {
  id: string
  groupId: string
  tag: string
  status: 'active' | 'sold' | 'dead' | 'culled' | 'moved'
  parentColonyId: string | null
  parentTag: string | null
  startedOn: string | null
  /** null: nothing recorded in the period, or part of it was not weighed in kilograms */
  honeyKg: number | null
  lastHarvestOn: string | null
  lastInspection: ColonyInspection | null
}

export interface ColonyList {
  from: string
  to: string
  herds: { id: string; code: string; name: string; colonyCount: number }[]
  colonies: Colony[]
}

export interface HerdProfileAssignment {
  id: string
  groupId: string
  speciesProfileVersionId: string
  code: string
  effectiveFrom: string
  createdAt: string
}

export interface SeasonMetrics {
  from: string
  to: string
  lotCount: number
  yieldKg: number
  incomeIdr: number | null
  knownCostIdr: number | null
  totalCostIdr: number | null
  marginIdr: number | null
  costPerKgIdr: number | null
  marginPerKgIdr: number | null
  incomplete: boolean
}

export interface FarmSeasonComparison {
  farmId: string
  farmCode: string
  farmName: string
  seasonA: SeasonMetrics
  seasonB: SeasonMetrics
  yieldDeltaPct: number | null
  costDeltaPct: number | null
  marginDeltaIdr: number | null
}

export interface SeasonComparison {
  organizationId: string
  currency: string
  orgSeasonA: SeasonMetrics
  orgSeasonB: SeasonMetrics
  orgYieldDeltaPct: number | null
  orgCostDeltaPct: number | null
  orgMarginDeltaIdr: number | null
  farms: FarmSeasonComparison[]
}

export interface WhatIfResult {
  from: string
  to: string
  currency: string
  farmCount: number
  incomplete: boolean
  missingReasons: string[]
  baselineIncomeIdr: number
  baselineWaterCostIdr: number
  baselineFeedCostIdr: number
  baselineOtherCostIdr: number
  baselineKnownCostIdr: number
  baselineTotalCostIdr: number | null
  baselineMarginIdr: number | null
  projectedIncomeIdr: number
  projectedWaterCostIdr: number
  projectedFeedCostIdr: number
  projectedOtherCostIdr: number
  projectedKnownCostIdr: number
  projectedTotalCostIdr: number | null
  projectedMarginIdr: number | null
  incomeDeltaIdr: number
  knownCostDeltaIdr: number
  marginDeltaIdr: number | null
}

export interface MachineRiskItem {
  equipmentId: string
  code: string
  name: string
  category: string
  location: string | null
  logCount: number
  spanDays: number
  sufficientHistory: boolean
  latestHours: number
  hoursInWindow: number
  breakdownCount: number
  repairCount: number
  maintenanceCount: number
  currentlyDown: boolean
  estimatedDowntimeHours: number
  daysSinceLastMaintenance: number | null
  riskScore: number
  riskLevel: string
  reasonCodes: string[]
}

export interface MachineRiskReport {
  farmId: string
  asOf: string
  lookbackDays: number
  totalMachines: number
  highRiskCount: number
  mediumRiskCount: number
  currentlyDownCount: number
  insufficientHistoryCount: number
  machines: MachineRiskItem[]
}

export interface FarmSustainability {
  farmId: string
  farmCode: string
  farmName: string
  outputTonnes: number
  waterAppliedM3: number
  purchasedNutrientKg: number
  reusedNutrientKg: number
  circularReuseKg: number
  circularTransferCount: number
  waterM3PerTonne: number | null
  purchasedNutrientKgPerTonne: number | null
  reusedNutrientKgPerTonne: number | null
  circularReuseKgPerTonne: number | null
  nutrientReuseSharePct: number | null
  incomplete: boolean
  missingNotes: string[]
}

export interface SustainabilityReport {
  organizationId: string
  from: string
  to: string
  farmCount: number
  totalOutputTonnes: number
  totalWaterAppliedM3: number
  totalPurchasedNutrientKg: number
  totalReusedNutrientKg: number
  totalCircularReuseKg: number
  totalCircularTransfers: number
  orgWaterM3PerTonne: number | null
  orgPurchasedNutrientKgPerTonne: number | null
  orgReusedNutrientKgPerTonne: number | null
  orgCircularReuseKgPerTonne: number | null
  orgNutrientReuseSharePct: number | null
  incomplete: boolean
  farms: FarmSustainability[]
}

export type TripPurpose = 'sale' | 'slaughter' | 'own_farm' | 'there_and_back'
export type TripRoute = 'within_regency' | 'between_regencies' | 'between_provinces' | 'between_islands'
export type TripStatus = 'draft' | 'left' | 'closed' | 'cancelled'
export type TripPaperType = 'vet_certificate' | 'entry_letter' | 'exit_letter' | 'quarantine' | 'health_letter' | 'other'
export type TripAnimalOutcome = 'came_back' | 'arrived' | 'died' | 'missing'

export interface TripHeadsRequest {
  groupId: string
  heads: number
}

export interface TripRequest {
  id: string
  purpose: TripPurpose
  route: TripRoute
  destFarmId?: string | null
  destName?: string | null
  destAddress?: string | null
  destRegency?: string | null
  destProvince?: string | null
  vehicleType?: string | null
  vehiclePlate?: string | null
  driver?: string | null
  plannedOn?: string | null
  note?: string | null
  animalIds: string[]
  untagged: TripHeadsRequest[]
}

export interface TripPaperRequest {
  id: string
  type: TripPaperType
  name?: string | null
  number?: string | null
  issuer?: string | null
  issuedOn?: string | null
  validUntil?: string | null
}

export interface TripFinding {
  code: string
  groupId: string | null
  animalId: string | null
  paperType: string | null
  detail: string | null
}

export interface TripPaperState {
  type: TripPaperType
  needed: boolean
  state: 'missing' | 'valid' | 'expired'
}

export interface TripChecks {
  on: string
  blocks: TripFinding[]
  warnings: TripFinding[]
  papers: TripPaperState[]
}

export interface TripLastShot {
  disease: string
  dose: string
  givenOn: string
}

export interface TripAnimal {
  animalId: string
  groupId: string
  groupName: string
  tag: string
  species: string
  sex: string
  birthDate: string | null
  open: boolean
  outcome: TripAnimalOutcome | null
  outcomeReason: string | null
  newAnimalId: string | null
  lastShots: TripLastShot[]
}

export interface TripHeads {
  groupId: string
  groupName: string
  heads: number
  cameBack: number
  arrived: number
  lost: number
  lostReason: string | null
}

export interface TripPaper {
  id: string
  type: TripPaperType
  name: string | null
  number: string | null
  issuer: string | null
  issuedOn: string | null
  validUntil: string | null
  createdAt: string | null
  photos: { id: string; fileName: string; contentType: string; byteSize: number }[]
}

export interface Trip {
  id: string
  farmId: string
  code: string
  purpose: TripPurpose
  route: TripRoute
  species: string
  destFarmId: string | null
  destName: string | null
  destAddress: string | null
  destRegency: string | null
  destProvince: string | null
  vehicleType: string | null
  vehiclePlate: string | null
  driver: string | null
  plannedOn: string | null
  note: string | null
  status: TripStatus
  leftOn: string | null
  closedOn: string | null
  createdAt: string | null
  animals: TripAnimal[]
  untagged: TripHeads[]
  papers: TripPaper[]
  checks: TripChecks | null
  leftWarnings: TripFinding[]
}

export interface TripSummary {
  id: string
  farmId: string
  code: string
  purpose: TripPurpose
  route: TripRoute
  species: string
  destFarmId: string | null
  destName: string | null
  plannedOn: string | null
  leftOn: string | null
  closedOn: string | null
  status: TripStatus
  totalHeads: number
  paperState: 'missing' | 'valid' | 'expired'
}

export interface TripDestinationFarm {
  id: string
  name: string
}

export interface TripLeaveRequest {
  on: string
  animalIds: string[]
  untagged: TripHeadsRequest[]
  confirmedWarnings: string[]
}

export interface TripCameBackRequest {
  animals: { animalId: string; newTag?: string | null }[]
  untagged: TripHeadsRequest[]
  reason: string
}

export interface TripArriveRequest {
  on: string
  toGroupId: string
  animals: { animalId: string; outcome: 'arrived' | 'died' | 'missing'; newTag?: string | null; reason?: string | null }[]
  untagged: { fromGroupId: string; arrived: number; reason?: string | null }[]
}

export interface AuditLogEntry {
  id: string
  entityType: string
  entityId: string
  action: string
  fromValue: string | null
  toValue: string | null
  actorUserId: string | null
  actorEmail: string | null
  actorType: string
  reason: string | null
  detail: string | null
  occurredAt: string
}

export interface AuditLogPage {
  items: AuditLogEntry[]
  total: number
  limit: number
  offset: number
}

export interface ComplianceConflictItem {
  id: string
  conflictType: string
  sourceTable: string
  domain: string
  status: 'active' | 'resolved'
  targetType: string
  targetId: string
  targetCode: string
  reasonCode: string
  reasonDetail: string | null
  detectedOn: string | null
  holdUntilDate: string | null
  resolvedAt: string | null
  linkedTraceLotCode: string | null
  linkedInvLotCode: string | null
  recordedAt: string
}

export interface ComplianceConflictsResponse {
  items: ComplianceConflictItem[]
  total: number
  limit: number
  offset: number
}

export interface OutboxEvent {
  id: string
  eventType: string
  aggregateType: string
  aggregateId: string
  status: 'pending' | 'published' | 'failed'
  attemptCount: number
  lastError: string | null
  nextAttemptAt: string
  createdAt: string
  publishedAt: string | null
}

export interface OutboxPage {
  items: OutboxEvent[]
  total: number
  limit: number
  offset: number
}

export interface PageResponse<T = unknown> {
  items: T[]
  limit: number
  offset: number
  totalCount: number
  hasMore: boolean
}

export interface DiagnosticRun {
  runId: string
  moduleKey: string
  subjectType: string
  subjectId: string
  subjectLabel: string | null
  calcDate: string
  acceptanceStatus: 'accepted' | 'incomplete'
  hasPlaceholders: boolean
  outputsJson: string
  flagsJson: string
  completenessJson: string
}

export interface ZoneDiagnostics {
  salinity: DiagnosticRun | null
  lines: DiagnosticRun[]
  capacity: DiagnosticRun | null
}

export interface FertDispatch {
  id: string
  reservationId: string
  batchId: string
  skuId: string | null
  packs: number | null
  quantity: number
  unitPrice: number
  revenue: number
  costOfGoods: number
  freightCost: number
  currency: string
  dispatchDate: string
  documentRef: string | null
}

export interface MillComparison {
  millId: string
  millName: string
  ticketCount: number
  totalNetKg: number
  totalDeductionKg: number | null
  avgGradingCutPct: number | null
  totalFreightIdr: number | null
  totalTaxIdr: number | null
  totalGrossAmountIdr: number | null
  totalExpectedNetIdr: number | null
  netEffectivePricePerKg: number | null
}

export interface SettlementMatch {
  id: string
  farmId: string
  millTicketId: string
  ticketNo: string
  millName: string
  bankReference: string
  settledOn: string
  expectedNetIdr: number
  receivedIdr: number
  varianceIdr: number
  status: 'matched' | 'short' | 'over' | string
  notes: string | null
  recordedBy: string
  createdAt: string
}

export interface PeatWaterTableLog {
  id: string
  farmId: string
  blockId: string
  blockCode: string
  measuredOn: string
  waterTableDepthCm: number
  piezometerCode: string | null
  notes: string | null
  advisoryExceeded: boolean
  advisoryThresholdCm: number
  recordedBy: string
  createdAt: string
}

export interface StaleBunchWeightAlert {
  zoneId: string
  zoneCode: string
  blockId: string
  blockCode: string
  lastEffectiveFrom: string | null
  daysSinceSample: number | null
  thresholdDays: number
}

export interface OverdueHarvestRoundAlert {
  blockId: string
  blockCode: string
  plantingYear: number | null
  lastHarvestDate: string | null
  daysSinceHarvest: number | null
  thresholdDays: number
}

export interface HarvestAdvisories {
  staleBunchWeights: StaleBunchWeightAlert[]
  overdueHarvestRounds: OverdueHarvestRoundAlert[]
  bunchWeightStaleDays: number
  harvestRoundOverdueDays: number
}

export interface RotationWarning {
  modeOfActionGroup: string
  consecutiveCount: number
  scopeType: string
  scopeId: string
  scopeLabel: string
}

export interface RotationCheck {
  modeOfActionGroup: string | null
  consecutiveCount: number
  warned: boolean
  scopeType: string
  scopeId: string
  scopeLabel: string
}

export interface CropProtectionProduct {
  productId: string
  versionId: string
  code: string
  name: string
  activeIngredient: string
  category: string
  source: string
  overridesGlobal: boolean
  versionNo: number
  effectiveFrom: string
  defaultPhiDays: number
  defaultReiHours: number | null
  phiDays: number
  reiHours: number | null
  matchedCropOverride: boolean
  cropPhiOverrides: Record<string, number>
  isPlaceholder: boolean
  notes: string | null
  createdAt: string
  modeOfActionGroup?: string | null
}

export interface CreateCropProtectionProductRequest {
  code: string
  name: string
  activeIngredient: string
  category: 'insecticide' | 'fungicide' | 'herbicide' | 'bactericide' | 'biological' | 'other'
  effectiveFrom?: string
  defaultPhiDays: number
  defaultReiHours?: number | null
  cropPhiOverrides?: Record<string, number>
  notes?: string | null
  modeOfActionGroup?: string | null
}

export type FeedNutrientSource = 'manual' | 'lab_assay' | 'supplier_coa' | 'reference'

/** null = not measured. Crude protein, ME and TDN are on a dry-matter basis. */
export interface FeedNutrientSpec {
  id: string
  itemId: string
  itemCode: string
  itemName: string
  effectiveFrom: string
  dryMatterPct: number | null
  moisturePct: number | null
  crudeProteinPct: number | null
  meMjKg: number | null
  tdnPct: number | null
  source: FeedNutrientSource
  notes: string | null
  createdAt: string
}

export interface FeedNutrientSpecRequest {
  itemId: string
  effectiveFrom: string
  dryMatterPct: number | null
  moisturePct: number | null
  crudeProteinPct: number | null
  meMjKg: number | null
  tdnPct: number | null
  source: FeedNutrientSource
  notes: string | null
}

export interface FeedMillInputLine {
  lotId: string
  quantityKg: number
}

export interface FeedMillMixRequest {
  mixedOn: string
  outputItemId: string
  outputBinId: string
  expiresOn: string
  inputs: FeedMillInputLine[]
  recordSpec: boolean
  notes: string | null
}

export interface FeedMillInput {
  itemId: string
  itemCode: string
  lotId: string
  lotCode: string
  quantityKg: number
}

export interface FeedMillRun {
  id: string
  runCode: string
  mixedOn: string
  outputItemId: string
  outputItemCode: string
  outputLotId: string
  outputLotCode: string
  totalKg: number
  dryMatterPct: number | null
  crudeProteinPct: number | null
  meMjKg: number | null
  unitCostIdrPerKg: number | null
  expiresOn: string
  specRecorded: boolean
  inputs: FeedMillInput[]
}

export interface SubstrateProfile {
  id: string
  organizationId: string | null
  source: string
  code: string
  name: string
  category: string
  latestVersionId: string | null
  versionNo: number | null
  trackingUnit: string | null
  harvestMode: string | null
  primaryOutputType: string | null
  byproductOutputTypes: string[]
  cycleDaysEst: number | null
  targetTempMinC: number | null
  targetTempMaxC: number | null
  targetRhMinPct: number | null
  targetRhMaxPct: number | null
  targetCo2MaxPpm: number | null
  targetSubstrateMoistureMinPct: number | null
  targetSubstrateMoistureMaxPct: number | null
  notes: string | null
  isPlaceholder: boolean
  createdAt: string
}

export interface SubstrateUnit {
  id: string
  farmId: string
  code: string
  name: string
  unitType: string
  capacityUnits: number | null
  active: boolean
  createdAt: string
}

export interface BioconversionBatch {
  id: string
  farmId: string
  substrateUnitId: string
  unitCode: string
  unitName: string
  profileVersionId: string
  profileCode: string
  profileName: string
  category: string
  trackingUnit: string
  harvestMode: string
  primaryOutputType: string
  byproductOutputTypes: string[]
  batchCode: string
  startedOn: string
  status: string
  substrateInputKg: number | null
  totalSubstrateInputKg: number | null
  primaryHarvestKg: number
  byproductHarvestKg: number
  conversionRatio: number | null
  substrateSourceNotes: string | null
  unitCount: number | null
  notes: string | null
  createdAt: string
}

export interface BioconversionEvent {
  id: string
  farmId: string
  batchId: string
  eventType: string
  occurredOn: string
  quantityKg: number | null
  outputType: string | null
  traceLotId: string | null
  traceLotCode: string | null
  invItemId: string | null
  invLotId: string | null
  qaHoldApplied: boolean
  notes: string | null
  recordedBy: string
  createdAt: string
  stockStatus: string | null
  requestedKg: number | null
  issuedKg: number | null
  heldStockPresent: boolean | null
}

export interface SubstrateClimateReading {
  id: string
  farmId: string
  substrateUnitId: string
  measuredAt: string
  tempC: number | null
  rhPct: number | null
  co2Ppm: number | null
  substrateMoisturePct: number | null
  advisoryFlags: string[]
  recordedBy: string
  createdAt: string
}

export type PassportAssetType = 'block' | 'zone' | 'animal' | 'herd' | 'water_unit'

export interface PassportLineageNode {
  nodeType: string
  id: string
  code: string | null
  name: string | null
  relation: string
}

export interface PassportEvent {
  eventType: string
  occurredAt: string | null
  summary: string | null
  valueLabel: string | null
}

export interface PassportCurvePoint {
  date: string
  value: number
  unit: string | null
  metricLabel: string
}

export interface PassportHold {
  reasonCode: string
  labelKey: string
  source: string
  holdUntil: string | null
  detail: string | null
}

export interface PassportCostRollup {
  runId: string | null
  unitCostPerKg: number | null
  totalCost: number | null
  breakevenPricePerKg: number | null
  currency: string
  periodEnd: string | null
}

export interface PassportLot {
  id: string
  lotCode: string
  lotKind: string
  status: string
  quantity: number | null
  uomCode: string | null
  createdAt: string | null
}

export interface PassportCareCaseSummary {
  caseId: string
  conditionName: string
  severity: 'mild' | 'moderate' | 'critical' | string
  status: 'active' | 'recovering' | 'cleared' | 'deceased' | string
  isolationRequired: boolean
  careInstructions: string
  openedOn: string
  withdrawalUntilDate: string | null
  workOrderId: string | null
  workOrderStatus: string | null
}

export type CareCaseSeverity = 'mild' | 'moderate' | 'critical'
export type CareCaseStatus = 'active' | 'recovering' | 'cleared' | 'deceased'

export interface CareCase {
  id: string
  farmId: string
  animalId: string | null
  animalTag: string | null
  groupId: string | null
  groupCode: string | null
  groupName: string | null
  penName: string | null
  conditionName: string
  severity: CareCaseSeverity
  status: CareCaseStatus
  careInstructions: string
  isolationRequired: boolean
  quarantineActive: boolean
  withdrawalUntilDate: string | null
  vetVisitId: string | null
  quarantineHoldId: string | null
  workOrderId: string | null
  workOrderStatus: string | null
  openedOn: string
  openedBy: string
  latestNote: string | null
  lastRecordedAt: string
  createdAt: string
}

export interface CareChecklistStepInput {
  label: string
  required?: boolean
  watchOut?: string
}

export interface MilestoneEstimate {
  domain: 'crop' | 'oil_palm' | 'poultry' | 'aquaculture'
  milestoneCode:
    | 'crop_harvest'
    | 'oil_palm_next_round'
    | 'poultry_point_of_lay'
    | 'poultry_peak_lay'
    | 'poultry_culling'
    | 'poultry_hatch'
    | 'pond_target_size'
  subjectType: 'zone' | 'block' | 'herd' | 'water_unit'
  subjectId: string
  subjectCode: string | null
  subjectName: string | null
  detailLabel: string | null
  estimatedDate: string | null
  daysRemaining: number | null
  status: 'overdue' | 'due_soon' | 'upcoming' | 'ready' | 'missing_data'
  missingReason: string | null
  isPlaceholder: boolean
  basisSummary: string | null
}

export interface AssetPassport {
  assetType: PassportAssetType
  assetId: string
  farmId: string
  code: string | null
  name: string | null
  status: string
  activeProfileName: string | null
  isPlaceholder: boolean
  farmLocalTime: string
  lineage: PassportLineageNode[]
  recentEvents: PassportEvent[]
  growthCurve: PassportCurvePoint[]
  activeHolds: PassportHold[]
  costRollup: PassportCostRollup | null
  linkedLots: PassportLot[]
  activeCareCases?: PassportCareCaseSummary[]
  motherState?: MotherState | null
  newborns?: Newborn[]
  milestones?: MilestoneEstimate[]
}

export interface DrillBadge {
  drillId: string
  lastPractisedAt: string
}

export interface MemberReadiness {
  userId: string
  displayName: string | null
  sharing: boolean
  badges: DrillBadge[]
}

export type LossStatus = 'pending' | 'approved' | 'rejected'
export type LossType = 'cattle_death' | 'pond_mortality' | 'harvest_writeoff' | 'cold_spoilage'
export type LossPhotoSubject = 'livestock_event' | 'aqua_event' | 'harvest_write_off' | 'cold_movement'

export interface LossRule {
  lossType: LossType
  enabled: boolean
  minQuantity: number | null
  minKg: number | null
}

export interface LossDecision {
  decision: 'approved' | 'rejected'
  note: string | null
  noPhotoReason: string | null
  reversalId: string | null
  decidedBy: string
  decidedByName: string | null
  decidedAt: string
}

export interface LossReview {
  id: string
  lossType: LossType
  recordId: string
  subjectId: string
  subjectLabel: string | null
  day: string
  quantity: number | null
  kg: number | null
  recordedBy: string
  recordedByName: string | null
  createdAt: string
  photos: AttachmentRef[]
  status: LossStatus
  decision: LossDecision | null
  selfSigned: boolean
  /** death, cull or trip for a cattle loss; null for the other types */
  eventKind: 'death' | 'cull' | 'trip' | null
  /** heads added by manual adjustment since a pending cattle loss */
  manualHeadsAdded: number
  /** the removed animal's tag or RFID is on another active animal */
  tagInUse: boolean
}

export interface CareCue {
  id: string
  code: string
  subjectType: 'zone' | 'block' | 'herd' | 'animal' | 'water_unit' | 'aqua_cohort'
  subjectId: string
  subjectLabel: string
  showFrom: string
  showUntil: string
  params: Record<string, unknown>
  placeholder: boolean
}

export interface CareCueList {
  generatedAt: string
  cues: CareCue[]
  recentSprayHours: number | null
  /** Rule families the server could not compute; their missing cues mean nothing. */
  failedFamilies: string[]
  sprayVisible: boolean
}

export interface StockOrderLine {
  id: string
  itemId: string
  itemName: string
  uomCode: string
  orderedQty: number
  acceptedQty: number
  outstandingQty: number
  unitPriceIdr: number | null
}

export interface StockOrder {
  id: string
  orderCode: string
  supplierId: string
  supplierName: string
  orderDate: string
  expectedDate: string | null
  status: 'draft' | 'confirmed' | 'partial' | 'fulfilled' | 'cancelled'
  closedShortReason: string | null
  notes: string | null
  lines: StockOrderLine[]
}

export interface GoodsReceiptLine {
  orderLineId: string
  itemId: string
  itemName: string
  uomCode: string
  orderedQty: number
  previouslyAcceptedQty: number
  acceptedQty: number
  rejectedQty: number
  rejectReason: string | null
  lotCode: string | null
  expiresOn: string | null
  binId: string | null
}

export interface GoodsReceipt {
  id: string
  orderId: string
  orderCode: string
  supplierName: string
  deliveredOn: string
  deliveryNoteNo: string | null
  notes: string | null
  status: 'submitted' | 'confirmed' | 'rejected'
  recordedBy: string
  decidedBy: string | null
  decidedAt: string | null
  decisionNote: string | null
  noPhotoReason: string | null
  lines: GoodsReceiptLine[]
  flags: string[]
  photoCount: number
  photoIds: string[]
  samePerson: boolean
}

export interface Supplier {
  id: string
  farmId: string
  code: string
  name: string
  partyKind: string
  taxId: string | null
  contactName: string | null
  phone: string | null
  email: string | null
  address: string | null
  paymentTermsDays: number | null
  active: boolean
  notes: string | null
  createdAt: string
}

export interface PurchaseSuggestion {
  itemId: string
  itemName: string
  uomCode: string
  suggestedQty: number
  lowStockGap: number | null
  forecastGap: number | null
  incomingQty: number
  neededBy: string | null
  orderBy: string | null
  reasons: string[]
  placeholder: boolean
}

export interface PurchaseSuggestions {
  suggestions: PurchaseSuggestion[]
  unlinkedForecastLines: number
}

export interface PurchaseRequestLine {
  id: string
  itemId: string
  itemName: string
  uomCode: string
  quantity: number
  neededBy: string | null
  source: string
  orderCode: string | null
}

export interface PurchaseRequest {
  id: string
  status: 'draft' | 'submitted' | 'approved' | 'rejected' | 'cancelled'
  note: string | null
  createdBy: string
  createdAt: string
  decidedBy: string | null
  decidedAt: string | null
  decisionNote: string | null
  samePerson: boolean
  lines: PurchaseRequestLine[]
}

export interface StockCountLine {
  id: string | null
  itemId: string
  itemName: string
  uomCode: string
  lotId: string | null
  lotCode: string
  countedQty: number | null
  bookAtCount: number | null
  bookNow: number | null
  correctionQty: number | null
  unitCostIdr: number | null
  flags: string[]
}

export interface StockCount {
  id: string
  binId: string
  binCode: string
  countedAt: string
  notes: string | null
  status: 'submitted' | 'posted' | 'rejected'
  recordedBy: string
  decidedBy: string | null
  decisionNote: string | null
  samePerson: boolean
  lines: StockCountLine[]
}

export interface Scorecard {
  supplierId: string
  supplierName: string
  finishedOrders: number
  medianLeadDays: number | null
  onTimePct: number | null
  onTimeSample: number
  fillPct: number | null
  rejectedLinePct: number | null
  overdueOpenOrders: number
  enoughData: boolean
}

export interface CommodityBenchmark {
  commodityCode: string
  priceIdr: number | null
  unit: 'kg' | 'liter' | 'head' | null
  priceTier: string | null
  provinceCode: string | null
  regionLabel: string | null
  isNationalFallback: boolean | null
  sourceAgency: string | null
  effectiveDate: string | null
  isStale: boolean | null
}

export interface CommoditySyncHealth {
  sourceAgency: string
  status: 'success' | 'partial' | 'failed'
  finishedAt: string
  rowsInserted: number
}

export interface CommodityBenchmarks {
  asOf: string
  farmProvinceCode: string | null
  benchmarks: CommodityBenchmark[]
  syncHealth: CommoditySyncHealth[]
}

export type CycleType = 'aqua_cohort' | 'batch' | 'herd' | 'hort_cycle' | 'bioconversion_batch' | 'palm_block'

export interface CycleHistoryRow {
  subjectId: string
  subjectType: CycleType
  label: string
  profileVersionId: string | null
  profileVersion: number | null
  startedOn: string
  endedOn: string
  metrics: CycleMetric[]
  notes: string[]
}

export interface CropBatchRow {
  id: string
  cropCode: string
  startedOn: string
  lastDay: string | null
  status: string
}

/** Null means no target. The cost target is left out for users without finance access. */
export interface CycleTargets {
  endOn: string | null
  yieldKg: number | null
  survivalPct: number | null
  fcr: number | null
  unitCostIdr?: number | null
}

export interface CycleTargetsState {
  current: CycleTargets
  suggested: CycleTargets
  locked: boolean
}

export interface CycleMetric {
  key: 'duration_days' | 'yield_kg' | 'survival_pct' | 'fcr' | 'unit_cost_idr'
  planned: number | null
  actual: number | null
  diff: number | null
  verdict: 'better' | 'worse' | 'on_target' | null
  missing: string[]
}

export interface CycleAlert {
  code: string
  severity: string
  occurrences: number
  firstSeen: string
  lastSeen: string
}

export interface CycleScorecard {
  id: string
  subjectType: CycleType
  subjectId: string
  label: string
  revision: number
  reason: string | null
  startedOn: string
  endedOn: string
  metrics: CycleMetric[]
  alerts: CycleAlert[]
  notes: string[]
  automatic: boolean
  createdAt: string
}

export type ParasiteCueState =
  | 'OVERDUE'
  | 'DUE_SOON'
  | 'FOLLOW_UP_DUE'
  | 'ON_TRACK'
  | 'UNSCHEDULED'
  | 'DEFERRED'

export interface ParasiteRotationHint {
  lastModeOfActionGroup: string | null
  consecutiveCount: number
  warning: boolean
  alertCode: string | null
}

export interface ParasiteCueRow {
  cueKey: string
  cueType: 'INTERVAL' | 'FOLLOW_UP' | 'PADDOCK_MOVE' | 'SEASONAL'
  triggerSource: 'INTERVAL' | 'FOLLOW_UP' | 'PADDOCK_MOVE' | 'SEASONAL'
  state: ParasiteCueState
  groupId: string
  groupCode: string | null
  groupName: string | null
  visitId: string | null
  intervalDays: number | null
  dueSoonDays: number | null
  lastTreatmentDate: string | null
  triggerDate: string | null
  nextDueDate: string | null
  daysUntilDue: number | null
  paddockLabel: string | null
  seasonLabel: string | null
  seasonStartDate: string | null
  seasonEndDate: string | null
  deferred: boolean
  deferredUntil: string | null
  acknowledged: boolean
  latestAction: string | null
  latestReason: string | null
  rotationHint: ParasiteRotationHint | null
  targetNote: string | null
}

export interface ParasiteCueList {
  asOf: string
  timezone: string
  cues: ParasiteCueRow[]
}

export interface ParasiteSchedule {
  id: string
  groupId: string
  groupCode: string | null
  groupName: string | null
  enabled: boolean
  intervalDays: number | null
  dueSoonDays: number
  targetNote: string | null
  paddockMoveEnabled: boolean
  paddockMoveOffsetDays: number | null
  seasonEnabled: boolean
  seasonStartMonth: number | null
  seasonStartDay: number | null
  seasonEndMonth: number | null
  seasonEndDay: number | null
  seasonLabel: string | null
  createdBy: string
  createdAt: string
}

export interface ParasiteCueEvent {
  id: string
  groupId: string
  cueKey: string
  action: 'acknowledge' | 'defer'
  deferUntil: string | null
  reason: string
  actedBy: string
  createdAt: string
}

export type GateVisitorCategory = 'feed_truck' | 'buyer' | 'contractor' | 'vet' | 'visitor' | 'other'
export type GateRisk = 'PMK' | 'ASF' | 'WSSV' | 'GENERAL'

export interface GateLog {
  id: string
  gateCode: string | null
  gateName: string | null
  visitorCategory: GateVisitorCategory
  visitorName: string | null
  organizationName: string | null
  vehiclePlate: string | null
  wheelDipVerified: boolean
  disinfectionMethod: string | null
  notes: string | null
  priorFarmVisited: string | null
  riskFocus: GateRisk[] | null
  qrPayloadRef: string | null
  checkedInAt: string
  checkedOutAt: string | null
  checkOutNotes: string | null
  recordedBy: string
  sourceClient: 'web' | 'mobile'
}

export interface AssetLifecycleDto {
  id: string
  code: string
  name: string
  isActive: boolean
  retiredAt: string | null
}

export interface AssetUpdateRequest {
  name?: string
  retired?: boolean
}

export interface BatchActivationResultDto {
  farmDate: string
  activatedCount: number
  skippedConflictCount: number
  activatedBatchIds: string[]
  skippedBatchIds: string[]
}

export interface DemoFarmResultDto {
  farmId: string
  code: string
  name: string
  zonesCreated: number
  batchesCreated: number
}

export type CohortType = 'animal_group' | 'aqua_cohort' | 'crop_batch' | 'nursery_batch' | 'bioconversion_batch'

export interface LineageNode {
  type: CohortType
  id: string
  code: string
  profileVersionId: string | null
  startedOn: string | null
  traceLotCodes: string[] | null
  note: string | null
}

export interface CohortLineage {
  type: CohortType
  id: string
  code: string
  profileVersionId: string | null
  parents: LineageNode[]
  children: LineageNode[]
}
