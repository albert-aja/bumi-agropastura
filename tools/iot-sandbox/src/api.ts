import type {
  CatalogResponse,
  FarmOption,
  ImpactSummary,
  IngestResult,
  InjectResponse,
} from './types';

function apiUrl(baseUrl: string, path: string): string {
  const cleanBase = baseUrl.replace(/\/+$/, '');
  const cleanPath = path.startsWith('/') ? path : `/${path}`;
  return `${cleanBase}${cleanPath}`;
}

async function parseJsonOrThrow<T>(res: Response): Promise<T> {
  const text = await res.text();
  let data: unknown = null;
  try {
    data = text ? JSON.parse(text) : null;
  } catch {
    data = text;
  }
  if (!res.ok) {
    const detail =
      typeof data === 'object' && data !== null && 'detail' in data
        ? String((data as Record<string, unknown>).detail)
        : typeof data === 'object' && data !== null && 'message' in data
          ? String((data as Record<string, unknown>).message)
          : text || res.statusText;
    throw new Error(`HTTP ${res.status}: ${detail}`);
  }
  return data as T;
}

export async function loginWithPassword(
  baseUrl: string,
  email: string,
  password: string,
): Promise<string> {
  const res = await fetch(apiUrl(baseUrl, '/v1/auth/login'), {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ email, password }),
  });
  const data = await parseJsonOrThrow<Record<string, unknown>>(res);
  const token =
    (data.accessToken as string) ||
    (data.access_token as string) ||
    (data.token as string);
  if (!token) {
    throw new Error('Login succeeded but no access token was returned');
  }
  return token;
}

export async function fetchFarms(baseUrl: string, token: string): Promise<FarmOption[]> {
  const res = await fetch(apiUrl(baseUrl, '/v1/farms'), {
    headers: { Authorization: `Bearer ${token}` },
  });
  return parseJsonOrThrow<FarmOption[]>(res);
}

export async function fetchCatalog(
  baseUrl: string,
  token: string,
  farmId: string,
): Promise<CatalogResponse> {
  const res = await fetch(apiUrl(baseUrl, `/v1/farms/${farmId}/sandbox/catalog`), {
    headers: { Authorization: `Bearer ${token}` },
  });
  return parseJsonOrThrow<CatalogResponse>(res);
}

export async function injectTelemetrySandbox(
  baseUrl: string,
  token: string,
  farmId: string,
  payload: {
    deviceId: string;
    timestamp?: string;
    channels: Record<string, number | null>;
    units?: Record<string, string>;
    repeatCount?: number;
    timeStepMinutes?: number;
    seq?: number;
    evaluateNow: boolean;
  },
): Promise<InjectResponse> {
  const res = await fetch(apiUrl(baseUrl, `/v1/farms/${farmId}/sandbox/inject-telemetry`), {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${token}`,
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(payload),
  });
  return parseJsonOrThrow<InjectResponse>(res);
}

export async function injectPositionSandbox(
  baseUrl: string,
  token: string,
  farmId: string,
  payload: {
    deviceId: string;
    timestamp?: string;
    lat?: number;
    lon?: number;
    accuracyM?: number | null;
    preset?: string;
    evaluateNow: boolean;
  },
): Promise<InjectResponse> {
  const res = await fetch(apiUrl(baseUrl, `/v1/farms/${farmId}/sandbox/inject-position`), {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${token}`,
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(payload),
  });
  return parseJsonOrThrow<InjectResponse>(res);
}

export async function evaluateSandbox(
  baseUrl: string,
  token: string,
  farmId: string,
): Promise<ImpactSummary> {
  const res = await fetch(apiUrl(baseUrl, `/v1/farms/${farmId}/sandbox/evaluate`), {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}` },
  });
  return parseJsonOrThrow<ImpactSummary>(res);
}

export interface RawReading {
  deviceSerial: string;
  channel: string;
  ts: string;
  value: number | null;
  unit: string;
  seq?: number;
}

export interface RawPosition {
  deviceSerial: string;
  ts: string;
  lat: number;
  lon: number;
  accuracyM: number | null;
}

export async function injectTelemetryRaw(
  baseUrl: string,
  serial: string,
  deviceKey: string,
  readings: RawReading[],
): Promise<IngestResult> {
  const res = await fetch(apiUrl(baseUrl, '/v1/ingest'), {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'X-Device-Serial': serial,
      'X-Device-Key': deviceKey,
    },
    body: JSON.stringify({ readings }),
  });
  return parseJsonOrThrow<IngestResult>(res);
}

export async function injectPositionRaw(
  baseUrl: string,
  serial: string,
  deviceKey: string,
  positions: RawPosition[],
): Promise<IngestResult> {
  const res = await fetch(apiUrl(baseUrl, '/v1/ingest/positions'), {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'X-Device-Serial': serial,
      'X-Device-Key': deviceKey,
    },
    body: JSON.stringify({ positions }),
  });
  return parseJsonOrThrow<IngestResult>(res);
}

