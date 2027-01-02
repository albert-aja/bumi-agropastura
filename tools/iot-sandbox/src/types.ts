export type IngestMode = 'sandbox' | 'raw';

export interface ChannelSchema {
  channel: string;
  unit: string;
  min: number | null;
  max: number | null;
  agg: string[];
  threshold: number | null;
  intervalS: number | null;
}

export interface AttachmentInfo {
  targetType: string;
  targetId: string;
  targetName: string | null;
  meterRole: string | null;
}

export interface SandboxDeviceDto {
  id: string;
  serial: string;
  name: string;
  status: string;
  isSimulated: boolean;
  deviceTypeCode: string;
  deviceTypeName: string;
  typeVersion: number;
  sampleIntervalS: number;
  staleAfterMin: number;
  channels: ChannelSchema[];
  attachment: AttachmentInfo | null;
}

export interface DomainGroup {
  key: string;
  label: string;
  devices: SandboxDeviceDto[];
}

export interface PaddockPolygon {
  blockId: string;
  code: string;
  name: string;
  centroidLat: number;
  centroidLon: number;
  rings: number[][][];
}

export interface ScenarioPreset {
  id: string;
  domain: string;
  name: string;
  description: string;
  targetTypeCode: string;
  channels: Record<string, number | null>;
  positionPreset: string | null;
}

export interface CatalogResponse {
  farmId: string;
  farmName: string;
  timezone: string;
  domains: DomainGroup[];
  paddocks: PaddockPolygon[];
  presets: ScenarioPreset[];
}

export interface IngestRejection {
  index: number;
  reason: string;
}

export interface IngestResult {
  accepted: number;
  duplicates: number;
  rejected: IngestRejection[];
}

export interface AlertSummary {
  id: string;
  zoneId: string | null;
  code: string;
  severity: string;
  status: string;
  message: string;
  createdAt: string | null;
  resolvedAt: string | null;
}

export interface IrrigationPlanSummary {
  id: string;
  zoneId: string;
  irrigationLineId: string | null;
  planDate: string;
  plannedDepthMm: number;
  status: string;
  source: string;
  note: string | null;
}

export interface CalcResultSummary {
  runId: string;
  moduleKey: string;
  subjectType: string;
  subjectId: string;
  acceptanceStatus: string;
  flags: Record<string, unknown>;
  createdAt: string | null;
}

export interface PaddockAlarmState {
  animalId: string;
  animalTag: string;
  blockId: string;
  paddockName: string;
  alertStatus: string | null;
}

export interface ImpactSummary {
  aggregatedFeatures: number;
  jobsProcessed: number;
  remainingPendingJobs: number;
  jobDrainCapped: boolean;
  openAlerts: AlertSummary[];
  recentResolvedAlerts: AlertSummary[];
  suggestedIrrigationPlans: IrrigationPlanSummary[];
  latestCalcResults: CalcResultSummary[];
  paddockAlarms: PaddockAlarmState[];
}

export interface InjectResponse {
  ingestResult: IngestResult;
  samplesSent: number;
  notes: string[];
  impact: ImpactSummary | null;
}

export interface FarmOption {
  id: string;
  name: string;
  code?: string;
}

