import React, { useEffect, useMemo, useState } from 'react';
import {
  evaluateSandbox,
  fetchCatalog,
  fetchFarms,
  injectPositionRaw,
  injectPositionSandbox,
  injectTelemetryRaw,
  injectTelemetrySandbox,
  loginWithPassword,
} from './api';
import { GpsMiniMap } from './components/GpsMiniMap';
import { ImpactFeed } from './components/ImpactFeed';
import type {
  CatalogResponse,
  FarmOption,
  ImpactSummary,
  IngestMode,
  IngestResult,
  SandboxDeviceDto,
  ScenarioPreset,
} from './types';

function defaultValueForChannel(ch: { min: number | null; max: number | null; channel: string }): number {
  if (ch.channel === 'battery_v') return 3.95;
  if (ch.channel === 'running' || ch.channel === 'door_open') return 0;
  if (ch.min != null && ch.max != null) {
    return Number(((ch.min + ch.max) / 2).toFixed(2));
  }
  return 0;
}

export const App: React.FC = () => {
  const [baseUrl, setBaseUrl] = useState('/api');
  const [email, setEmail] = useState('manager@bumi.test');
  const [password, setPassword] = useState('');
  const [token, setToken] = useState('');
  const [farms, setFarms] = useState<FarmOption[]>([]);
  const [farmId, setFarmId] = useState('');
  const [catalog, setCatalog] = useState<CatalogResponse | null>(null);

  const [mode, setMode] = useState<IngestMode>('sandbox');
  const [deviceKey, setDeviceKey] = useState('');

  const [activeDomain, setActiveDomain] = useState('weather');
  const [selectedDeviceId, setSelectedDeviceId] = useState('');
  const [channelValues, setChannelValues] = useState<Record<string, string>>({});
  const [nullChannels, setNullChannels] = useState<Record<string, boolean>>({});
  const [repeatCount, setRepeatCount] = useState(1);
  const [timeStepMinutes, setTimeStepMinutes] = useState(60);
  const [timestampOverride, setTimestampOverride] = useState('');
  const [evaluateNow, setEvaluateNow] = useState(true);
  const [clogSimulate, setClogSimulate] = useState(false);

  // GPS state
  const [gpsLat, setGpsLat] = useState(-6.9147);
  const [gpsLon, setGpsLon] = useState(107.6098);
  const [gpsAccuracy, setGpsAccuracy] = useState<number | null>(4);
  const [omitAccuracy, setOmitAccuracy] = useState(false);

  // Result state
  const [busy, setBusy] = useState(false);
  const [lastIngest, setLastIngest] = useState<IngestResult | null>(null);
  const [lastNotes, setLastNotes] = useState<string[]>([]);
  const [impact, setImpact] = useState<ImpactSummary | null>(null);
  const [rawError, setRawError] = useState<string | null>(null);
  const [rawPayloadDebug, setRawPayloadDebug] = useState<unknown>(null);

  const currentDomain = useMemo(
    () => catalog?.domains.find((d) => d.key === activeDomain) ?? catalog?.domains[0] ?? null,
    [catalog, activeDomain],
  );

  const selectedDevice: SandboxDeviceDto | null = useMemo(() => {
    if (!currentDomain) return null;
    return currentDomain.devices.find((d) => d.id === selectedDeviceId) ?? currentDomain.devices[0] ?? null;
  }, [currentDomain, selectedDeviceId]);

  const domainPresets = useMemo(
    () => (catalog?.presets ?? []).filter((p) => p.domain === activeDomain),
    [catalog, activeDomain],
  );

  // Initialize channel form whenever selected device changes
  useEffect(() => {
    if (!selectedDevice) return;
    const vals: Record<string, string> = {};
    const nulls: Record<string, boolean> = {};
    for (const ch of selectedDevice.channels) {
      vals[ch.channel] = String(defaultValueForChannel(ch));
      nulls[ch.channel] = false;
    }
    setChannelValues(vals);
    setNullChannels(nulls);
  }, [selectedDevice?.id]);

  // Initialize GPS center from first paddock
  useEffect(() => {
    if (catalog?.paddocks[0]) {
      setGpsLat(catalog.paddocks[0].centroidLat);
      setGpsLon(catalog.paddocks[0].centroidLon);
    }
  }, [catalog?.farmId]);

  const loadFarmsAndCatalog = async (tok: string, selectedFarm?: string) => {
    const farmList = await fetchFarms(baseUrl, tok);
    setFarms(farmList);
    const targetFarmId = selectedFarm || farmList[0]?.id || '';
    setFarmId(targetFarmId);
    if (targetFarmId) {
      const cat = await fetchCatalog(baseUrl, tok, targetFarmId);
      setCatalog(cat);
    }
  };

  const handleSignIn = async (e: React.FormEvent) => {
    e.preventDefault();
    setBusy(true);
    setRawError(null);
    try {
      const tok = await loginWithPassword(baseUrl, email, password);
      setToken(tok);
      await loadFarmsAndCatalog(tok);
    } catch (err) {
      setRawError(err instanceof Error ? err.message : String(err));
    } finally {
      setBusy(false);
    }
  };

  const handleTokenConnect = async () => {
    if (!token.trim()) return;
    setBusy(true);
    setRawError(null);
    try {
      await loadFarmsAndCatalog(token.trim(), farmId || undefined);
    } catch (err) {
      setRawError(err instanceof Error ? err.message : String(err));
    } finally {
      setBusy(false);
    }
  };

  const handleFarmChange = async (newFarmId: string) => {
    setFarmId(newFarmId);
    if (!token || !newFarmId) return;
    setBusy(true);
    setRawError(null);
    try {
      const cat = await fetchCatalog(baseUrl, token, newFarmId);
      setCatalog(cat);
    } catch (err) {
      setRawError(err instanceof Error ? err.message : String(err));
    } finally {
      setBusy(false);
    }
  };

  const handleEvaluateNow = async () => {
    if (!token || !farmId) return;
    setBusy(true);
    setRawError(null);
    try {
      const res = await evaluateSandbox(baseUrl, token, farmId);
      setImpact(res);
      setRawPayloadDebug(res);
    } catch (err) {
      setRawError(err instanceof Error ? err.message : String(err));
    } finally {
      setBusy(false);
    }
  };

  const buildChannelsPayload = (device: SandboxDeviceDto): Record<string, number | null> => {
    const out: Record<string, number | null> = {};
    for (const ch of device.channels) {
      if (nullChannels[ch.channel]) {
        out[ch.channel] = null;
      } else {
        const raw = channelValues[ch.channel];
        out[ch.channel] = raw === '' || raw === undefined ? null : Number(raw);
      }
    }
    return out;
  };

  const sendTelemetry = async (
    device: SandboxDeviceDto,
    channels: Record<string, number | null>,
    opts?: { repeatCount?: number; timeStepMinutes?: number; timestamp?: string; seq?: number; notes?: string[] },
  ) => {
    setBusy(true);
    setRawError(null);
    try {
      if (mode === 'sandbox') {
        const res = await injectTelemetrySandbox(baseUrl, token, farmId, {
          deviceId: device.id,
          timestamp: opts?.timestamp || (timestampOverride ? new Date(timestampOverride).toISOString() : undefined),
          channels,
          repeatCount: opts?.repeatCount ?? repeatCount,
          timeStepMinutes: opts?.timeStepMinutes ?? timeStepMinutes,
          seq: opts?.seq,
          evaluateNow,
        });
        setLastIngest(res.ingestResult);
        setLastNotes([...(opts?.notes ?? []), ...res.notes]);
        if (res.impact) setImpact(res.impact);
        setRawPayloadDebug(res);
      } else {
        const ts = opts?.timestamp || (timestampOverride ? new Date(timestampOverride).toISOString() : new Date().toISOString());
        const unitMap = Object.fromEntries(device.channels.map((c) => [c.channel, c.unit]));
        const count = opts?.repeatCount ?? repeatCount;
        const step = opts?.timeStepMinutes ?? timeStepMinutes;
        const readings = [];
        for (let i = 0; i < count; i++) {
          const pointTs = step === 0 ? ts : new Date(new Date(ts).getTime() - (count - 1 - i) * step * 60000).toISOString();
          for (const [ch, val] of Object.entries(channels)) {
            readings.push({
              deviceSerial: device.serial,
              channel: ch,
              ts: pointTs,
              value: val,
              unit: unitMap[ch] ?? '',
              seq: opts?.seq,
            });
          }
        }
        const res = await injectTelemetryRaw(baseUrl, device.serial, deviceKey, readings);
        setLastIngest(res);
        setLastNotes(opts?.notes ?? ['Sent via Raw Device-Key Mode (/api/v1/ingest)']);
        setRawPayloadDebug(res);
        if (evaluateNow && token && farmId) {
          const imp = await evaluateSandbox(baseUrl, token, farmId);
          setImpact(imp);
        }
      }
    } catch (err) {
      setRawError(err instanceof Error ? err.message : String(err));
    } finally {
      setBusy(false);
    }
  };

  const applyPreset = (preset: ScenarioPreset) => {
    if (!currentDomain) return;
    const match = currentDomain.devices.find((d) => d.deviceTypeCode === preset.targetTypeCode) ?? selectedDevice;
    if (!match) return;
    setSelectedDeviceId(match.id);
    if (preset.positionPreset === 'paddock_escape') {
      void runPaddockEscape(match);
      return;
    }
    const nextVals: Record<string, string> = {};
    const nextNulls: Record<string, boolean> = {};
    for (const ch of match.channels) {
      const pVal = preset.channels[ch.channel];
      if (pVal === null) {
        nextVals[ch.channel] = '';
        nextNulls[ch.channel] = true;
      } else if (pVal !== undefined) {
        nextVals[ch.channel] = String(pVal);
        nextNulls[ch.channel] = false;
      } else {
        nextVals[ch.channel] = String(defaultValueForChannel(ch));
        nextNulls[ch.channel] = false;
      }
    }
    setChannelValues(nextVals);
    setNullChannels(nextNulls);
  };

  const simulateFieldResponse = async () => {
    if (!currentDomain) return;
    const flowDev = currentDomain.devices.find((d) => d.deviceTypeCode === 'FLOW_METER');
    const soilDev = currentDomain.devices.find((d) => d.deviceTypeCode === 'SOIL_PROBE');
    if (!flowDev && !soilDev) return;
    setBusy(true);
    setRawError(null);
    try {
      const notes: string[] = [];
      if (flowDev) {
        const flowPayload = clogSimulate
          ? { flow_l_min: 1.0, volume_l: 10.0, pressure_kpa: 430.0, battery_v: 3.85 }
          : { flow_l_min: 48.0, volume_l: 1440.0, pressure_kpa: 180.0, battery_v: 3.90 };
        const rFlow = await injectTelemetrySandbox(baseUrl, token, farmId, {
          deviceId: flowDev.id,
          channels: flowPayload,
          evaluateNow: !soilDev && evaluateNow,
        });
        setLastIngest(rFlow.ingestResult);
        notes.push(clogSimulate ? 'Flow meter simulated clogged line (zero-rise)' : 'Flow meter simulated irrigation delivery (48 L/min)');
        if (rFlow.impact) setImpact(rFlow.impact);
      }
      if (soilDev) {
        const soilPayload = clogSimulate
          ? { soil_moisture_mm: 12.0, soil_ec_ds_m: 1.2, battery_v: 3.85 }
          : { soil_moisture_mm: 44.0, soil_ec_ds_m: 1.3, battery_v: 3.90 };
        const rSoil = await injectTelemetrySandbox(baseUrl, token, farmId, {
          deviceId: soilDev.id,
          channels: soilPayload,
          evaluateNow,
        });
        setLastIngest(rSoil.ingestResult);
        notes.push(clogSimulate ? 'Soil probe remained dry (12 mm)' : 'Soil probe moisture rose to 44 mm');
        if (rSoil.impact) setImpact(rSoil.impact);
      }
      setLastNotes(notes);
    } catch (err) {
      setRawError(err instanceof Error ? err.message : String(err));
    } finally {
      setBusy(false);
    }
  };

  const sendPosition = async (device: SandboxDeviceDto) => {
    setBusy(true);
    setRawError(null);
    try {
      const acc = omitAccuracy ? null : gpsAccuracy;
      if (mode === 'sandbox') {
        const res = await injectPositionSandbox(baseUrl, token, farmId, {
          deviceId: device.id,
          lat: gpsLat,
          lon: gpsLon,
          accuracyM: acc,
          evaluateNow,
        });
        setLastIngest(res.ingestResult);
        setLastNotes(res.notes);
        if (res.impact) setImpact(res.impact);
        setRawPayloadDebug(res);
      } else {
        const res = await injectPositionRaw(baseUrl, device.serial, deviceKey, [
          {
            deviceSerial: device.serial,
            ts: new Date().toISOString(),
            lat: gpsLat,
            lon: gpsLon,
            accuracyM: acc,
          },
        ]);
        setLastIngest(res);
        setLastNotes(['Sent GPS fix via Raw Device-Key Mode (/api/v1/ingest/positions)']);
        setRawPayloadDebug(res);
      }
    } catch (err) {
      setRawError(err instanceof Error ? err.message : String(err));
    } finally {
      setBusy(false);
    }
  };

  const runPaddockEscape = async (device: SandboxDeviceDto) => {
    setBusy(true);
    setRawError(null);
    try {
      const res = await injectPositionSandbox(baseUrl, token, farmId, {
        deviceId: device.id,
        preset: 'paddock_escape',
        evaluateNow: true,
      });
      setLastIngest(res.ingestResult);
      setLastNotes(res.notes);
      if (res.impact) setImpact(res.impact);
      setRawPayloadDebug(res);
    } catch (err) {
      setRawError(err instanceof Error ? err.message : String(err));
    } finally {
      setBusy(false);
    }
  };

  // Global Fault Injection handlers
  const faultDrainBattery = async () => {
    if (!selectedDevice) return;
    setBusy(true);
    setRawError(null);
    try {
      const notes: string[] = [];
      let lastRes: IngestResult | null = null;
      const nowMs = Date.now();
      for (let i = 0; i < 24; i++) {
        const ts = new Date(nowMs - (23 - i) * 3600 * 1000).toISOString();
        const voltage = Number((4.15 - i * 0.04).toFixed(2));
        const res = await injectTelemetrySandbox(baseUrl, token, farmId, {
          deviceId: selectedDevice.id,
          timestamp: ts,
          channels: { battery_v: voltage },
          evaluateNow: i === 23 && evaluateNow,
        });
        lastRes = res.ingestResult;
        if (res.impact) setImpact(res.impact);
      }
      notes.push('Injected 24 hourly battery_v slope points (4.15 V → 3.23 V)');
      setLastIngest(lastRes);
      setLastNotes(notes);
    } catch (err) {
      setRawError(err instanceof Error ? err.message : String(err));
    } finally {
      setBusy(false);
    }
  };

  const faultGoSilent = async () => {
    if (!selectedDevice) return;
    const staleTs = new Date(Date.now() - 120 * 60 * 1000).toISOString();
    await sendTelemetry(selectedDevice, { battery_v: 3.9 }, {
      repeatCount: 1,
      timestamp: staleTs,
      notes: ['Sent stale reading 120 min in past (simulating silent device)'],
    });
  };

  const faultImpossibleValue = async () => {
    if (!selectedDevice) return;
    const primary = selectedDevice.channels[0];
    if (!primary) return;
    const impossible = (primary.max ?? 100) + 999;
    await sendTelemetry(selectedDevice, { [primary.channel]: impossible }, {
      repeatCount: 1,
      notes: [`Sent impossible value ${impossible} on ${primary.channel} → stored as quality='missing'`],
    });
  };

  const faultDuplicatePacket = async () => {
    if (!selectedDevice) return;
    const primary = selectedDevice.channels[0];
    if (!primary) return;
    const fixedTs = new Date().toISOString();
    const val = defaultValueForChannel(primary);
    await injectTelemetrySandbox(baseUrl, token, farmId, {
      deviceId: selectedDevice.id,
      timestamp: fixedTs,
      channels: { [primary.channel]: val },
      seq: 77,
      evaluateNow: false,
    });
    const second = await injectTelemetrySandbox(baseUrl, token, farmId, {
      deviceId: selectedDevice.id,
      timestamp: fixedTs,
      channels: { [primary.channel]: val },
      seq: 77,
      evaluateNow,
    });
    setLastIngest(second.ingestResult);
    setLastNotes(['Sent duplicate packet (same ts + seq=77) → expect duplicates=1']);
    if (second.impact) setImpact(second.impact);
    setRawPayloadDebug(second);
  };

  const faultWrongDeviceKey = async () => {
    if (!selectedDevice) return;
    setBusy(true);
    setRawError(null);
    try {
      const isGps = selectedDevice.deviceTypeCode === 'ANIMAL_COLLAR' || selectedDevice.deviceTypeCode === 'TRACTOR_TRACKER';
      if (isGps) {
        await injectPositionRaw(baseUrl, selectedDevice.serial, 'wrong_dev_key_401_test', [
          { deviceSerial: selectedDevice.serial, ts: new Date().toISOString(), lat: gpsLat, lon: gpsLon, accuracyM: 4 },
        ]);
      } else {
        const ch = selectedDevice.channels[0];
        await injectTelemetryRaw(baseUrl, selectedDevice.serial, 'wrong_dev_key_401_test', [
          { deviceSerial: selectedDevice.serial, channel: ch.channel, ts: new Date().toISOString(), value: 1, unit: ch.unit },
        ]);
      }
    } catch (err) {
      setRawError(err instanceof Error ? err.message : String(err));
    } finally {
      setBusy(false);
    }
  };

  const isGpsDevice =
    selectedDevice?.deviceTypeCode === 'ANIMAL_COLLAR' || selectedDevice?.deviceTypeCode === 'TRACTOR_TRACKER';

  return (
    <div className="app-shell">
      <header className="topbar">
        <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
          <span className="badge-sim">LOCAL IOT SANDBOX · SIMULATED</span>
          <strong>Bumi Agropastura Dev Telemetry Console</strong>
        </div>

        <form className="auth-controls" onSubmit={handleSignIn}>
          <input
            aria-label="Backend URL"
            value={baseUrl}
            onChange={(e) => setBaseUrl(e.target.value)}
            style={{ width: 90 }}
            title="Backend base URL (default /api proxy)"
          />
          <input
            aria-label="Email"
            placeholder="email"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            style={{ width: 150 }}
          />
          <input
            aria-label="Password"
            type="password"
            placeholder="password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            style={{ width: 120 }}
          />
          <button type="submit" className="btn-secondary" disabled={busy}>
            Sign In
          </button>
          <input
            aria-label="Bearer Token"
            placeholder="or paste JWT token"
            value={token}
            onChange={(e) => setToken(e.target.value)}
            style={{ width: 160 }}
          />
          <button type="button" className="btn-secondary" disabled={busy || !token} onClick={handleTokenConnect}>
            Connect
          </button>
          <select
            aria-label="Farm Selector"
            value={farmId}
            onChange={(e) => void handleFarmChange(e.target.value)}
            disabled={farms.length === 0}
          >
            {farms.length === 0 && <option value="">No farm loaded</option>}
            {farms.map((f) => (
              <option key={f.id} value={f.id}>
                {f.name}
              </option>
            ))}
          </select>
          <button type="button" className="btn-primary" disabled={busy || !farmId} onClick={handleEvaluateNow}>
            Evaluate Now
          </button>
        </form>
      </header>

      <div className="mode-bar">
        <strong>Ingest Mode:</strong>
        <label className="checkbox-inline">
          <input type="radio" checked={mode === 'sandbox'} onChange={() => setMode('sandbox')} />
          Sandbox Mode (fast, no device key)
        </label>
        <label className="checkbox-inline">
          <input type="radio" checked={mode === 'raw'} onChange={() => setMode('raw')} />
          Raw Device-Key Mode (<code>/api/v1/ingest</code>)
        </label>
        {mode === 'raw' && (
          <input
            aria-label="X-Device-Key"
            placeholder="X-Device-Key (e.g. bk_dev_sim_ws_01)"
            value={deviceKey}
            onChange={(e) => setDeviceKey(e.target.value)}
            style={{ width: 240 }}
          />
        )}
        <label className="checkbox-inline" style={{ marginLeft: 'auto' }}>
          <input type="checkbox" checked={evaluateNow} onChange={(e) => setEvaluateNow(e.target.checked)} />
          Evaluate synchronously after inject
        </label>
      </div>

      <main className="main-grid">
        <section>
          {!catalog ? (
            <div className="card">
              <h3>Connect to a running backend with <code>bumi.sandbox.enabled=true</code></h3>
              <p className="muted">
                Sign in or paste a manager JWT above to load the farm&apos;s 19 device types, attachments, paddock polygons, and scenario presets.
              </p>
            </div>
          ) : (
            <>
              <div className="domain-tabs" role="tablist">
                {catalog.domains.map((d) => (
                  <button
                    key={d.key}
                    type="button"
                    role="tab"
                    aria-selected={d.key === activeDomain}
                    className={`tab-btn ${d.key === activeDomain ? 'active' : ''}`}
                    onClick={() => {
                      setActiveDomain(d.key);
                      setSelectedDeviceId(d.devices[0]?.id ?? '');
                    }}
                  >
                    {d.label} ({d.devices.length})
                  </button>
                ))}
              </div>

              {activeDomain === 'aquaculture' && (
                <div className="notice-box">
                  <strong>Aquaculture Provenance Notice:</strong> Sandbox injections are tagged{' '}
                  <code>source = &apos;simulated&apos;</code>. Live aquaculture alerts distinguish{' '}
                  <code>iot_sensor</code> hardware probes from <code>simulated</code> readings; no NH3/TAN channel exists on{' '}
                  <code>WATER_QUALITY</code> v2.
                </div>
              )}

              {domainPresets.length > 0 && (
                <div className="card">
                  <h3>Scenario Presets</h3>
                  <div className="preset-row">
                    {domainPresets.map((p) => (
                      <button
                        key={p.id}
                        type="button"
                        className="btn-secondary"
                        title={p.description}
                        onClick={() => applyPreset(p)}
                      >
                        {p.name}
                      </button>
                    ))}
                    {activeDomain === 'soil_hydraulics' && (
                      <>
                        <button
                          type="button"
                          className="btn-primary"
                          disabled={busy || mode === 'raw'}
                          onClick={simulateFieldResponse}
                        >
                          Simulate Field Response
                        </button>
                        <label className="checkbox-inline">
                          <input
                            type="checkbox"
                            checked={clogSimulate}
                            onChange={(e) => setClogSimulate(e.target.checked)}
                          />
                          Zero-rise clog
                        </label>
                      </>
                    )}
                  </div>
                </div>
              )}

              <div className="card">
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 10 }}>
                  <h3>Device &amp; Channels</h3>
                  <select
                    aria-label="Device Selector"
                    value={selectedDevice?.id ?? ''}
                    onChange={(e) => setSelectedDeviceId(e.target.value)}
                  >
                    {(currentDomain?.devices ?? []).map((d) => (
                      <option key={d.id} value={d.id}>
                        {d.serial} · {d.deviceTypeCode} v{d.typeVersion}
                        {d.attachment ? ` → ${d.attachment.targetName ?? d.attachment.targetType}` : ''}
                      </option>
                    ))}
                  </select>
                </div>

                {selectedDevice ? (
                  <>
                    <p className="muted" style={{ margin: '6px 0 10px' }}>
                      {selectedDevice.name} · interval {selectedDevice.sampleIntervalS}s · stale after{' '}
                      {selectedDevice.staleAfterMin}m
                      {selectedDevice.attachment && (
                        <> · attached to <strong>{selectedDevice.attachment.targetType}</strong> ({selectedDevice.attachment.targetName ?? selectedDevice.attachment.targetId})</>
                      )}
                    </p>

                    {isGpsDevice && (
                      <GpsMiniMap
                        paddocks={catalog.paddocks}
                        lat={gpsLat}
                        lon={gpsLon}
                        accuracyM={gpsAccuracy}
                        omitAccuracy={omitAccuracy}
                        onChangeCoords={(la, lo) => {
                          setGpsLat(la);
                          setGpsLon(lo);
                        }}
                        onChangeAccuracy={(acc, omit) => {
                          setGpsAccuracy(acc);
                          setOmitAccuracy(omit);
                        }}
                        onSendPosition={() => void sendPosition(selectedDevice)}
                        onRunEscape={() => void runPaddockEscape(selectedDevice)}
                        busy={busy}
                        isRawMode={mode === 'raw'}
                      />
                    )}

                    <table className="channel-table">
                      <thead>
                        <tr>
                          <th>Channel</th>
                          <th>Range / Unit</th>
                          <th>Value</th>
                          <th>Null</th>
                        </tr>
                      </thead>
                      <tbody>
                        {selectedDevice.channels.map((ch) => {
                          const isNull = !!nullChannels[ch.channel];
                          return (
                            <tr key={ch.channel}>
                              <td><code>{ch.channel}</code></td>
                              <td className="muted">
                                {ch.min ?? '—'}..{ch.max ?? '—'} {ch.unit}
                              </td>
                              <td>
                                {activeDomain === 'aquaculture' && ch.min != null && ch.max != null && !isNull ? (
                                  <div style={{ display: 'flex', gap: 6, alignItems: 'center' }}>
                                    <input
                                      type="range"
                                      min={ch.min}
                                      max={ch.max}
                                      step={0.1}
                                      value={Number(channelValues[ch.channel] ?? ch.min)}
                                      onChange={(e) =>
                                        setChannelValues((prev) => ({ ...prev, [ch.channel]: e.target.value }))
                                      }
                                    />
                                    <input
                                      type="number"
                                      step="any"
                                      style={{ width: 75 }}
                                      value={channelValues[ch.channel] ?? ''}
                                      onChange={(e) =>
                                        setChannelValues((prev) => ({ ...prev, [ch.channel]: e.target.value }))
                                      }
                                    />
                                  </div>
                                ) : (
                                  <input
                                    type="number"
                                    step="any"
                                    disabled={isNull}
                                    value={isNull ? '' : (channelValues[ch.channel] ?? '')}
                                    onChange={(e) =>
                                      setChannelValues((prev) => ({ ...prev, [ch.channel]: e.target.value }))
                                    }
                                  />
                                )}
                              </td>
                              <td>
                                <input
                                  type="checkbox"
                                  checked={isNull}
                                  onChange={(e) =>
                                    setNullChannels((prev) => ({ ...prev, [ch.channel]: e.target.checked }))
                                  }
                                />
                              </td>
                            </tr>
                          );
                        })}
                      </tbody>
                    </table>

                    <div className="gps-controls" style={{ marginTop: 10 }}>
                      <label>
                        Repeat Count
                        <input
                          type="number"
                          min={1}
                          max={500}
                          value={repeatCount}
                          onChange={(e) => setRepeatCount(Number(e.target.value))}
                          style={{ width: 70 }}
                        />
                      </label>
                      <label>
                        Step (min)
                        <input
                          type="number"
                          min={0}
                          value={timeStepMinutes}
                          onChange={(e) => setTimeStepMinutes(Number(e.target.value))}
                          style={{ width: 70 }}
                        />
                      </label>
                      <label>
                        Timestamp Override (optional ISO)
                        <input
                          type="text"
                          placeholder="default: now"
                          value={timestampOverride}
                          onChange={(e) => setTimestampOverride(e.target.value)}
                          style={{ width: 190 }}
                        />
                      </label>
                      <button
                        type="button"
                        className="btn-primary"
                        style={{ marginTop: 14 }}
                        disabled={busy}
                        onClick={() => void sendTelemetry(selectedDevice, buildChannelsPayload(selectedDevice))}
                      >
                        Inject Telemetry
                      </button>
                    </div>
                  </>
                ) : (
                  <p className="muted">No devices in this domain for the selected farm.</p>
                )}
              </div>

              <div className="card">
                <h3>Global Fault Injection Bar</h3>
                <div className="fault-bar">
                  <button type="button" className="btn-warn" disabled={busy || !selectedDevice} onClick={() => void faultDrainBattery()}>
                    Drain Battery Slope (24h)
                  </button>
                  <button type="button" className="btn-warn" disabled={busy || !selectedDevice} onClick={() => void faultGoSilent()}>
                    Go Silent / Stale
                  </button>
                  <button type="button" className="btn-warn" disabled={busy || !selectedDevice} onClick={() => void faultImpossibleValue()}>
                    Send Impossible Value
                  </button>
                  <button type="button" className="btn-secondary" disabled={busy || !selectedDevice} onClick={() => void faultDuplicatePacket()}>
                    Send Duplicate Packet
                  </button>
                  <button type="button" className="btn-danger" disabled={busy || !selectedDevice} onClick={() => void faultWrongDeviceKey()}>
                    Send Wrong Device Key (401)
                  </button>
                </div>
              </div>
            </>
          )}
        </section>

        <ImpactFeed
          lastIngest={lastIngest}
          lastNotes={lastNotes}
          impact={impact}
          rawError={rawError}
          rawPayloadDebug={rawPayloadDebug}
        />
      </main>
    </div>
  );
};

