import type {
  ChannelSchema,
  PaddockPolygon,
  SandboxDeviceDto,
  ScenarioPreset,
} from '../types';

export function defaultValueForChannel(ch: Pick<ChannelSchema, 'min' | 'max' | 'channel'>): number {
  if (ch.channel === 'battery_v') return 3.95;
  if (ch.channel === 'running' || ch.channel === 'door_open') return 0;
  if (ch.min != null && ch.max != null) {
    return Number(((ch.min + ch.max) / 2).toFixed(2));
  }
  return 0;
}

/**
 * Serializes form channel strings + null checkboxes into a telemetry payload map.
 * Blank/whitespace/invalid values and checked nulls serialize strictly to null (never 0).
 * Explicit "0" or "0.0" preserves numeric 0.
 */
export function serializeChannels(
  channels: Pick<ChannelSchema, 'channel'>[],
  channelValues: Record<string, string>,
  nullChannels: Record<string, boolean>,
): Record<string, number | null> {
  const out: Record<string, number | null> = {};
  for (const ch of channels) {
    if (nullChannels[ch.channel]) {
      out[ch.channel] = null;
      continue;
    }
    const raw = channelValues[ch.channel];
    if (raw === undefined || raw === null || raw.trim() === '') {
      out[ch.channel] = null;
      continue;
    }
    const parsed = Number(raw);
    out[ch.channel] = Number.isFinite(parsed) ? parsed : null;
  }
  return out;
}

/**
 * Builds form state for a scenario preset matched strictly to the device's real schema channels.
 * Extra keys in a preset (e.g. non-existent channels) are ignored.
 */
export function buildPresetChannels(
  device: Pick<SandboxDeviceDto, 'channels'>,
  preset: Pick<ScenarioPreset, 'channels'>,
): { values: Record<string, string>; nulls: Record<string, boolean>; payload: Record<string, number | null> } {
  const values: Record<string, string> = {};
  const nulls: Record<string, boolean> = {};
  for (const ch of device.channels) {
    const pVal = preset.channels[ch.channel];
    if (pVal === null) {
      values[ch.channel] = '';
      nulls[ch.channel] = true;
    } else if (pVal !== undefined) {
      values[ch.channel] = String(pVal);
      nulls[ch.channel] = false;
    } else {
      values[ch.channel] = String(defaultValueForChannel(ch));
      nulls[ch.channel] = false;
    }
  }
  return {
    values,
    nulls,
    payload: serializeChannels(device.channels, values, nulls),
  };
}

/** Builds a position injection payload preserving null accuracyM when omitted. */
export function buildPositionPayload(
  deviceId: string,
  lat: number,
  lon: number,
  accuracyM: number | null,
  omitAccuracy: boolean,
  evaluateNow: boolean,
): {
  deviceId: string;
  lat: number;
  lon: number;
  accuracyM: number | null;
  evaluateNow: boolean;
} {
  return {
    deviceId,
    lat,
    lon,
    accuracyM: omitAccuracy ? null : (accuracyM !== null && Number.isFinite(accuracyM) ? accuracyM : null),
    evaluateNow,
  };
}

/** Generates declining battery_v points toward vMin (default 24 hourly samples). */
export function buildDrainBatteryPoints(
  nowMs: number,
  count = 24,
  stepMinutes = 60,
  startV = 4.15,
  slopePerStep = 0.04,
): Array<{ timestamp: string; voltage: number }> {
  const points: Array<{ timestamp: string; voltage: number }> = [];
  for (let i = 0; i < count; i++) {
    const ts = new Date(nowMs - (count - 1 - i) * stepMinutes * 60 * 1000).toISOString();
    const voltage = Number((startV - i * slopePerStep).toFixed(2));
    points.push({ timestamp: ts, voltage });
  }
  return points;
}

export interface GeoBounds {
  minLon: number;
  maxLon: number;
  minLat: number;
  maxLat: number;
}

export function computeGeoBounds(
  paddocks: Pick<PaddockPolygon, 'centroidLat' | 'centroidLon' | 'rings'>[],
  pinLat: number,
  pinLon: number,
): GeoBounds {
  const allPts: Array<[number, number]> = [[pinLon, pinLat]];
  for (const p of paddocks) {
    allPts.push([p.centroidLon, p.centroidLat]);
    for (const ring of p.rings) {
      for (const pt of ring) {
        if (pt.length >= 2) allPts.push([pt[0], pt[1]]);
      }
    }
  }

  let minLon = Math.min(...allPts.map((p) => p[0]));
  let maxLon = Math.max(...allPts.map((p) => p[0]));
  let minLat = Math.min(...allPts.map((p) => p[1]));
  let maxLat = Math.max(...allPts.map((p) => p[1]));

  const spanLon = Math.max(maxLon - minLon, 0.002);
  const spanLat = Math.max(maxLat - minLat, 0.002);
  minLon -= spanLon * 0.35;
  maxLon += spanLon * 0.35;
  minLat -= spanLat * 0.35;
  maxLat += spanLat * 0.35;

  return { minLon, maxLon, minLat, maxLat };
}

export function createGeoProjector(bounds: GeoBounds, width: number, height: number) {
  const lonSpan = bounds.maxLon - bounds.minLon;
  const latSpan = bounds.maxLat - bounds.minLat;
  return {
    toX: (lon: number) => ((lon - bounds.minLon) / lonSpan) * width,
    toY: (lat: number) => height - ((lat - bounds.minLat) / latSpan) * height,
    fromSvg: (px: number, py: number) => ({
      lat: Number((bounds.minLat + ((height - py) / height) * latSpan).toFixed(6)),
      lon: Number((bounds.minLon + (px / width) * lonSpan).toFixed(6)),
    }),
  };
}
