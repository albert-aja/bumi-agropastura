import { describe, expect, it } from 'vitest';
import {
  buildDrainBatteryPoints,
  buildPositionPayload,
  buildPresetChannels,
  computeGeoBounds,
  createGeoProjector,
  serializeChannels,
} from './sandboxHelpers';
import type { ChannelSchema, PaddockPolygon } from '../types';

function ch(channel: string, unit: string, min: number, max: number): ChannelSchema {
  return { channel, unit, min, max, agg: ['mean'], threshold: null, intervalS: null };
}

describe('serializeChannels (zero-vs-missing integrity)', () => {
  const schema = [
    ch('temp_c', '°C', -20, 60),
    ch('rain_mm', 'mm', 0, 200),
    ch('rh_pct', '%', 0, 100),
    ch('battery_v', 'V', 0, 15),
  ];

  it('preserves explicit zero as 0 and blank/whitespace/checked-null as null', () => {
    const res = serializeChannels(
      schema,
      { temp_c: '0', rain_mm: '', rh_pct: '   ', battery_v: '3.95' },
      { temp_c: false, rain_mm: false, rh_pct: false, battery_v: true },
    );

    expect(res.temp_c).toBe(0);
    expect(res.rain_mm).toBeNull();
    expect(res.rh_pct).toBeNull();
    expect(res.battery_v).toBeNull();
  });

  it('serializes invalid numeric strings as null instead of NaN or 0', () => {
    const res = serializeChannels(
      [ch('temp_c', '°C', -20, 60)],
      { temp_c: 'abc' },
      { temp_c: false },
    );
    expect(res.temp_c).toBeNull();
  });
});

describe('preset payload builders', () => {
  it('builds WATER_QUALITY v2 preset with exact v2 channels and no TAN/NH3 channel', () => {
    const wqV2Device = {
      channels: [
        ch('temp_c', '°C', -5, 60),
        ch('do_mg_l', 'mg/L', 0, 50),
        ch('ph', 'pH', 0, 14),
        ch('salinity_psu', 'psu', 0, 100),
        ch('battery_v', 'V', 0, 15),
      ],
    };
    const preset = {
      channels: {
        temp_c: 34.5,
        do_mg_l: 2.1,
        ph: 9.4,
        salinity_psu: 18.0,
        battery_v: 3.88,
        tan_mg_l: 5.0, // extra non-schema field must be ignored
      },
    };

    const built = buildPresetChannels(wqV2Device, preset);
    expect(Object.keys(built.payload)).toEqual([
      'temp_c',
      'do_mg_l',
      'ph',
      'salinity_psu',
      'battery_v',
    ]);
    expect(built.payload).not.toHaveProperty('tan_mg_l');
    expect(built.payload).not.toHaveProperty('nh3_mg_l');
    expect(built.payload.do_mg_l).toBe(2.1);
    expect(built.payload.ph).toBe(9.4);
  });

  it('preserves nullable accuracyM on GPS position payload', () => {
    const omitted = buildPositionPayload('dev-1', -6.2, 106.8, 4.0, true, true);
    expect(omitted.accuracyM).toBeNull();

    const present = buildPositionPayload('dev-1', -6.2, 106.8, 4.5, false, false);
    expect(present.accuracyM).toBe(4.5);

    const zeroAcc = buildPositionPayload('dev-1', -6.2, 106.8, 0, false, false);
    expect(zeroAcc.accuracyM).toBe(0);
  });

  it('builds 24 hourly declining battery points', () => {
    const now = Date.parse('2027-01-02T00:00:00Z');
    const pts = buildDrainBatteryPoints(now, 24, 60, 4.15, 0.04);
    expect(pts).toHaveLength(24);
    expect(pts[0].voltage).toBe(4.15);
    expect(pts[23].voltage).toBeCloseTo(3.23, 2);
    expect(pts[23].timestamp).toBe('2027-01-02T00:00:00.000Z');
  });
});

describe('SVG paddock polygon coordinate projection helper', () => {
  const paddock: PaddockPolygon = {
    blockId: 'b1',
    code: 'PADDOCK-1',
    name: 'Pasture paddock',
    centroidLat: -6.915,
    centroidLon: 107.610,
    rings: [
      [
        [107.609, -6.916],
        [107.611, -6.916],
        [107.611, -6.914],
        [107.609, -6.914],
        [107.609, -6.916],
      ],
    ],
  };

  it('projects centroid inside viewport and round-trips SVG clicks back to lat/lon', () => {
    const bounds = computeGeoBounds([paddock], paddock.centroidLat, paddock.centroidLon);
    const projector = createGeoProjector(bounds, 420, 240);

    const x = projector.toX(paddock.centroidLon);
    const y = projector.toY(paddock.centroidLat);
    expect(x).toBeGreaterThan(0);
    expect(x).toBeLessThan(420);
    expect(y).toBeGreaterThan(0);
    expect(y).toBeLessThan(240);

    const back = projector.fromSvg(x, y);
    expect(back.lat).toBeCloseTo(paddock.centroidLat, 5);
    expect(back.lon).toBeCloseTo(paddock.centroidLon, 5);
  });

  it('places higher latitude higher on SVG (smaller y)', () => {
    const bounds = computeGeoBounds([paddock], paddock.centroidLat, paddock.centroidLon);
    const projector = createGeoProjector(bounds, 420, 240);
    expect(projector.toY(-6.914)).toBeLessThan(projector.toY(-6.916));
  });
});
