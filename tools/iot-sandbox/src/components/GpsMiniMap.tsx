import React from 'react';
import type { PaddockPolygon } from '../types';

interface GpsMiniMapProps {
  paddocks: PaddockPolygon[];
  lat: number;
  lon: number;
  accuracyM: number | null;
  omitAccuracy: boolean;
  onChangeCoords: (lat: number, lon: number) => void;
  onChangeAccuracy: (acc: number | null, omit: boolean) => void;
  onSendPosition: () => void;
  onRunEscape: () => void;
  busy: boolean;
  isRawMode: boolean;
}

export const GpsMiniMap: React.FC<GpsMiniMapProps> = ({
  paddocks,
  lat,
  lon,
  accuracyM,
  omitAccuracy,
  onChangeCoords,
  onChangeAccuracy,
  onSendPosition,
  onRunEscape,
  busy,
  isRawMode,
}) => {
  const width = 420;
  const height = 240;

  // Compute bounding box from paddocks + current pin
  const allPts: Array<[number, number]> = [[lon, lat]];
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

  const toX = (xLon: number) => ((xLon - minLon) / (maxLon - minLon)) * width;
  const toY = (yLat: number) => height - ((yLat - minLat) / (maxLat - minLat)) * height;

  const handleSvgClick = (e: React.MouseEvent<SVGSVGElement>) => {
    const rect = e.currentTarget.getBoundingClientRect();
    const px = ((e.clientX - rect.left) / rect.width) * width;
    const py = ((e.clientY - rect.top) / rect.height) * height;
    const clickedLon = minLon + (px / width) * (maxLon - minLon);
    const clickedLat = minLat + ((height - py) / height) * (maxLat - minLat);
    onChangeCoords(Number(clickedLat.toFixed(6)), Number(clickedLon.toFixed(6)));
  };

  const pinX = toX(lon);
  const pinY = toY(lat);

  return (
    <div className="gps-panel">
      <div className="gps-header">
        <strong>Interactive Paddock Geofence Mini-Map</strong>
        <span className="muted">Click map to move GPS pin (inside or outside paddock)</span>
      </div>

      <svg
        viewBox={`0 0 ${width} ${height}`}
        className="gps-svg"
        onClick={handleSvgClick}
        role="img"
        aria-label="Paddock geofence mini-map"
      >
        <rect x={0} y={0} width={width} height={height} fill="#0f172a" />
        {/* Subtle grid */}
        {[0.25, 0.5, 0.75].map((f) => (
          <React.Fragment key={f}>
            <line x1={width * f} y1={0} x2={width * f} y2={height} stroke="#1e293b" strokeWidth={1} />
            <line x1={0} y1={height * f} x2={width} y2={height * f} stroke="#1e293b" strokeWidth={1} />
          </React.Fragment>
        ))}

        {/* Paddock polygons */}
        {paddocks.map((p) =>
          p.rings.map((ring, idx) => {
            const points = ring.map((pt) => `${toX(pt[0]).toFixed(1)},${toY(pt[1]).toFixed(1)}`).join(' ');
            return (
              <g key={`${p.blockId}-${idx}`}>
                <polygon
                  points={points}
                  fill="rgba(34, 197, 94, 0.22)"
                  stroke="#22c55e"
                  strokeWidth={2}
                />
                <text
                  x={toX(p.centroidLon)}
                  y={toY(p.centroidLat)}
                  fill="#86efac"
                  fontSize="11"
                  textAnchor="middle"
                >
                  {p.code}
                </text>
              </g>
            );
          }),
        )}

        {/* Current GPS Pin */}
        <circle cx={pinX} cy={pinY} r={10} fill="rgba(245, 158, 11, 0.25)" stroke="#f59e0b" strokeWidth={1.5} />
        <circle cx={pinX} cy={pinY} r={4.5} fill="#f59e0b" />
      </svg>

      <div className="gps-controls">
        <label>
          Lat
          <input
            type="number"
            step="0.0001"
            value={lat}
            onChange={(e) => onChangeCoords(Number(e.target.value), lon)}
          />
        </label>
        <label>
          Lon
          <input
            type="number"
            step="0.0001"
            value={lon}
            onChange={(e) => onChangeCoords(lat, Number(e.target.value))}
          />
        </label>
        <label>
          Accuracy (m)
          <input
            type="number"
            min={0}
            step={1}
            disabled={omitAccuracy}
            value={omitAccuracy ? '' : (accuracyM ?? 4)}
            onChange={(e) => onChangeAccuracy(e.target.value === '' ? null : Number(e.target.value), omitAccuracy)}
          />
        </label>
        <label className="checkbox-inline">
          <input
            type="checkbox"
            checked={omitAccuracy}
            onChange={(e) => onChangeAccuracy(e.target.checked ? null : 4, e.target.checked)}
          />
          Null accuracyM
        </label>
      </div>

      <div className="gps-actions">
        <button type="button" className="btn-primary" disabled={busy} onClick={onSendPosition}>
          Send GPS Fix
        </button>
        <button
          type="button"
          className="btn-warn"
          disabled={busy || isRawMode}
          title={isRawMode ? 'Switch to Sandbox Mode for multi-step escape sequence' : undefined}
          onClick={onRunEscape}
        >
          Run Paddock Escape (Arm → Exit &gt;5m → Return)
        </button>
        {paddocks[0] && (
          <button
            type="button"
            className="btn-secondary"
            onClick={() => onChangeCoords(paddocks[0].centroidLat, paddocks[0].centroidLon)}
          >
            Snap to {paddocks[0].code} Center
          </button>
        )}
      </div>
    </div>
  );
};

