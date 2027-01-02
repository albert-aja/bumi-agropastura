export interface ActuationRule {
  id: string
  farmId: string
  zoneId: string | null
  name: string
  sourceDeviceId: string | null
  channel: string
  operator: 'gt' | 'gte' | 'lt' | 'lte'
  thresholdValue: number
  targetDeviceId: string | null
  actionType: string
  debounceSec: number
  cooldownSec: number
  maxRuntimeSec: number
  staleAfterSec: number
  requireFeedbackCheck: boolean
  feedbackDeviceId: string | null
  enabled: boolean
  createdBy: string
  createdAt: string
  updatedAt: string
}

export interface ActuationCommand {
  id: string
  farmId: string
  zoneId: string | null
  targetDeviceId: string | null
  ruleId: string | null
  actionType: string
  triggerSource: 'manual' | 'rule' | 'watchdog' | 'emergency_stop'
  maxRuntimeSec: number | null
  statusAtIssue: 'issued' | 'blocked' | 'cancelled'
  blockReason: string | null
  note: string | null
  requestedBy: string
  expiresAt: string | null
  createdAt: string
}

export interface ActuationCommandEvent {
  id: string
  commandId: string
  eventType: string
  telemetryValue: number | null
  detail: Record<string, unknown> | null
  recordedBy: string | null
  createdAt: string
}

export interface ActuationRuleEvaluation {
  id: string
  ruleId: string
  sourceReadingTs: string | null
  observedValue: number | null
  dataQuality: 'measured' | 'missing' | 'stale' | 'simulated'
  decision: string
  reason: string | null
  commandId: string | null
  evaluatedAt: string
}

export interface ActuationStatus {
  moduleEnabled: boolean
  emergencyStopActive: boolean
  activeRuleCount: number
  totalCommandCount: number
  blockedCommandCount: number
  feedbackAnomalyCount: number
  publisherMode: string
  lastEmergencyStopAt: string | null
}

export interface ActuationOverview {
  status: ActuationStatus
  rules: ActuationRule[]
  commands: ActuationCommand[]
  events: ActuationCommandEvent[]
  evaluations: ActuationRuleEvaluation[]
}
