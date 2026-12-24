import { useCallback, useEffect, useMemo, useState } from 'react'
import type { Session } from '@supabase/supabase-js'
import { api } from './api/client'
import { supabase } from './lib/supabase'
import { atLeast } from './lib/roles'
import { mergeFarm, watchDeviceHealth, type FarmDevices } from './lib/deviceHealth'
import { defaultLocaleForRole, loadStoredLocale, saveStoredLocale, t, type Locale } from './i18n'
import ActionQueue, { buildQueue, type QueueItem } from './components/ActionQueue'
import AlertsPanel from './components/AlertsPanel'
import DevicesPanel from './components/DevicesPanel'
import DailyInputForm from './components/DailyInputForm'
import InventoryPanel from './components/InventoryPanel'
import logoMark from './assets/logo-mark.png'
import DeviceAdmin from './components/DeviceAdmin'
import FertilizerPanel from './components/FertilizerPanel'
import SetupPanel from './components/SetupPanel'
import LabelsPanel from './components/LabelsPanel'
import FarmMapView from './components/map/FarmMapView'
import Login from './components/Login'
import TraceViewer from './components/TraceViewer'
import ZoneList from './components/ZoneList'
import type { Alert, Farm, RunResult, Snapshot, ZoneSummary } from './types/api'

type Tab = 'Snapshots' | 'Daily input' | 'Alerts'
type View = 'Zones' | 'Devices' | 'Map' | 'Labels' | 'Inventory' | 'Setup' | 'Fertilizer'

const DEVICE_RELOAD_MS = 5 * 60 * 1000

export default function App() {
  const [session, setSession] = useState<Session | null | undefined>(undefined)
  const [loginLocale, setLoginLocale] = useState<Locale>(() => loadStoredLocale() ?? 'en')
  useEffect(() => {
    supabase.auth.getSession().then(({ data }) => setSession(data.session))
    const { data } = supabase.auth.onAuthStateChange((_e, s) => setSession(s))
    return () => data.subscription.unsubscribe()
  }, [])

  if (session === undefined) return null
  if (!session) {
    return (
      <Login
        locale={loginLocale}
        onChangeLocale={(l) => { setLoginLocale(l); saveStoredLocale(l) }}
      />
    )
  }
  return <Workspace email={session.user.email ?? ''} />
}

function Workspace({ email }: { email: string }) {
  const [farms, setFarms] = useState<Farm[]>([])
  const [zones, setZones] = useState<ZoneSummary[]>([])
  const [alerts, setAlerts] = useState<Alert[]>([])
  const [zoneId, setZoneId] = useState<string | null>(null)
  const [tab, setTab] = useState<Tab>('Snapshots')
  const [history, setHistory] = useState<Snapshot[]>([])
  const [selected, setSelected] = useState<Snapshot | null>(null)
  const [lastRun, setLastRun] = useState<RunResult | null>(null)
  const [alertKey, setAlertKey] = useState(0)
  const [err, setErr] = useState('')
  const [view, setView] = useState<View>('Zones')
  const [locale, setLocale] = useState<Locale>(() => loadStoredLocale() ?? 'en')
  const [localeSeeded, setLocaleSeeded] = useState(() => loadStoredLocale() !== null)
  const [devices, setDevices] = useState<Record<string, FarmDevices>>({})
  const [now, setNow] = useState(() => new Date())
  const [deviceReload, setDeviceReload] = useState(0)

  const changeLocale = (next: Locale) => {
    setLocale(next)
    setLocaleSeeded(true)
    saveStoredLocale(next)
  }

  const roleOf = useCallback((farmId: string) => farms.find((f) => f.id === farmId)?.role, [farms])
  const canAct = useCallback((farmId: string) => atLeast(roleOf(farmId), 'supervisor'), [roleOf])
  const fail = (e: unknown) => setErr(e instanceof Error ? e.message : String(e))

  /** Farms, then zones + open alerts for each farm. The queue is built from this, not from the selected zone. */
  const loadAll = useCallback(async () => {
    try {
      const fs = await api.farms()
      setFarms(fs)
      if (!localeSeeded && fs.length > 0) {
        setLocale(defaultLocaleForRole(fs[0].role))
        setLocaleSeeded(true)
      }
      const perFarm = await Promise.all(fs.map(async (f) => ({
        zones: await api.zones(f.id),
        alerts: (await api.alerts(f.id)).map((a) => ({ ...a, farmId: f.id })),
      })))
      const zs = perFarm.flatMap((p) => p.zones)
      setZones(zs)
      setAlerts(perFarm.flatMap((p) => p.alerts))
      setZoneId((cur) => cur ?? zs[0]?.id ?? null)
    } catch (e) { fail(e) }
  }, [])
  useEffect(() => { void loadAll() }, [loadAll])

  useEffect(() => {
    if (view !== 'Devices' || farms.length === 0) return
    setNow(new Date())
    return watchDeviceHealth(farms.map((f) => f.id), api.deviceHealth, (farmId, state) => {
      setNow(new Date())
      setDevices((cur) => ({ ...cur, [farmId]: mergeFarm(cur[farmId], state) }))
    }, DEVICE_RELOAD_MS)
  }, [view, farms, deviceReload])

  const zone = zones.find((z) => z.id === zoneId) ?? null

  const loadHistory = useCallback((farmId: string, id: string, pick?: string) => {
    api.zoneSnapshots(farmId, id).then((h) => {
      setHistory(h)
      setSelected(h.find((s) => s.id === pick) ?? h.find((s) => s.latestAccepted) ?? h[0] ?? null)
    }).catch(fail)
  }, [])
  useEffect(() => {
    if (zone) { setSelected(null); setLastRun(null); loadHistory(zone.farmId, zone.id) }
  }, [zone?.id, zone?.farmId, loadHistory]) // eslint-disable-line react-hooks/exhaustive-deps

  const queue = useMemo(() => buildQueue(alerts, zones, farms), [alerts, zones, farms])

  const queueAct = async (item: QueueItem, fn: typeof api.acknowledge) => {
    try { await fn(item.farmId, item.alert.id); setAlertKey((k) => k + 1); await loadAll() } catch (e) { fail(e) }
  }

  const afterRun = (r: RunResult) => {
    setLastRun(r)
    setAlertKey((k) => k + 1)
    void loadAll()
    if (zone) loadHistory(zone.farmId, zone.id, r.snapshot?.id)
    setTab('Snapshots')
  }

  return (
    <>
      <header>
        <h1 className="brand">
          <img src={logoMark} alt="" />
          {t(locale, 'nav.title')}
        </h1>
        <span className="tabs" style={{ margin: 0, border: 0 }}>
          {(['Zones', 'Map', 'Devices', 'Inventory', 'Labels', 'Setup', 'Fertilizer'] as View[]).map((v) => {
            const labelKey = v === 'Zones' ? 'nav.zones' : v === 'Map' ? 'nav.map' : v === 'Labels' ? 'nav.labels' : v === 'Inventory' ? 'nav.inventory' : v === 'Setup' ? 'nav.setup' : v === 'Fertilizer' ? 'nav.fertilizer' : 'nav.devices'
            return (
              <button key={v} className={v === view ? 'on' : ''} style={{ color: '#fff' }} onClick={() => setView(v)}>
                {t(locale, labelKey)}
              </button>
            )
          })}
        </span>
        <span className="header-right">
          <span className="lang-toggle" role="group" aria-label={t(locale, 'nav.langToggle')}>
            {(['en', 'id'] as Locale[]).map((l) => (
              <button
                key={l}
                type="button"
                className={locale === l ? 'on' : ''}
                onClick={() => changeLocale(l)}
              >
                {l.toUpperCase()}
              </button>
            ))}
          </span>
          <span>{email} · <a href="#" style={{ color: '#cfe5cf' }} onClick={(e) => { e.preventDefault(); void supabase.auth.signOut() }}>{t(locale, 'nav.signOut')}</a></span>
        </span>
      </header>
      {view === 'Map' ? (
        <FarmMapView
          farms={farms}
          zones={zones}
          locale={locale}
          roleOf={roleOf}
          onOpenZoneFlora={(zId) => { setZoneId(zId); setTab('Snapshots'); setView('Zones') }}
          onZoneAreaSynced={() => void loadAll()}
        />
      ) : view === 'Inventory' ? (
        <InventoryPanel farms={farms} zones={zones} locale={locale} />
      ) : view === 'Fertilizer' ? (
        <FertilizerPanel farms={farms} locale={locale} />
      ) : view === 'Setup' ? (
        <SetupPanel farms={farms} zones={zones} locale={locale} onSaved={() => void loadAll()} />
      ) : view === 'Labels' ? (
        <LabelsPanel farms={farms} zones={zones} locale={locale} />
      ) : view === 'Devices' ? (
        <section className="right">
          {err && <div className="error">{err}</div>}
          {farms.map((f) => (
            <div key={f.id}>
              <h2>{t(locale, 'workspace.devicesHeading', { farm: f.name })}</h2>
              <DevicesPanel {...devices[f.id]} now={now} locale={locale} />
              {atLeast(f.role, 'manager') && (
                <DeviceAdmin
                  farmId={f.id}
                  devices={devices[f.id]?.devices ?? []}
                  zones={zones}
                  locale={locale}
                  onChanged={() => setDeviceReload((n) => n + 1)}
                />
              )}
            </div>
          ))}
        </section>
      ) : (
      <div className="split">
        <aside className="left">
          {/* primary: what needs a human now; secondary: the zone overview below it */}
          <ActionQueue
            items={queue}
            canAct={canAct}
            onOpen={(id) => { setZoneId(id); setTab('Snapshots') }}
            onAck={(i) => void queueAct(i, api.acknowledge)}
            onResolve={(i) => void queueAct(i, api.resolve)}
          />
          <ZoneList zones={zones} selectedId={zoneId} onSelect={setZoneId} locale={locale} />
        </aside>
        <section className="right">
          {err && <div className="error">{err}</div>}
          {!zone ? <p className="muted">{t(locale, 'workspace.selectZone')}</p> : (
            <>
              <h2 style={{ marginTop: 0 }}>{zone.code} — {zone.name}</h2>
              <div className="tabs">
                {(['Snapshots', 'Daily input', 'Alerts'] as Tab[]).map((tb) => {
                  const key = tb === 'Snapshots'
                    ? 'workspace.tabSnapshots'
                    : tb === 'Daily input'
                      ? 'workspace.tabDailyInput'
                      : 'workspace.tabAlerts'
                  return (
                    <button key={tb} className={tb === tab ? 'on' : ''} onClick={() => setTab(tb)}>
                      {t(locale, key)}
                    </button>
                  )
                })}
              </div>

              {tab === 'Daily input' && (
                <DailyInputForm farmId={zone.farmId} zoneId={zone.id} locale={locale}
                                canRun={atLeast(roleOf(zone.farmId), 'supervisor')} onRun={afterRun} />
              )}

              {tab === 'Alerts' && (
                <AlertsPanel farmId={zone.farmId} zoneId={zone.id} canAct={canAct(zone.farmId)}
                             refreshKey={alertKey} onChanged={() => void loadAll()} locale={locale} />
              )}

              {tab === 'Snapshots' && (
                <>
                  {lastRun?.status === 'failed' && (
                    <div className="error">{t(locale, 'workspace.runFailed', { detail: lastRun.errorDetail ?? '' })}</div>
                  )}
                  {lastRun?.replayed && <div className="muted">{t(locale, 'workspace.runReplayed')}</div>}
                  {history.length === 0 ? <p className="muted">{t(locale, 'workspace.noSnapshots')}</p> : (
                    <div style={{ display: 'grid', gridTemplateColumns: '260px 1fr', gap: 14 }}>
                      <table>
                        <thead>
                          <tr>
                            <th>{t(locale, 'workspace.colDate')}</th>
                            <th>{t(locale, 'workspace.colStatus')}</th>
                            <th>{t(locale, 'workspace.colClosing')}</th>
                          </tr>
                        </thead>
                        <tbody>
                          {history.map((s) => (
                            <tr key={s.id} onClick={() => setSelected(s)}
                                style={{ cursor: 'pointer', background: s.id === selected?.id ? '#e4efe0' : undefined }}>
                              <td>{s.snapshotDate}</td>
                              <td><span className={`badge ${s.acceptanceStatus}`}>{s.acceptanceStatus}</span></td>
                              <td>{s.closingMm ?? '—'}</td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                      {selected && <TraceViewer snapshot={selected} locale={locale} />}
                    </div>
                  )}
                </>
              )}
            </>
          )}
        </section>
      </div>
      )}
    </>
  )
}
