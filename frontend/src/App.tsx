import seedlings from './assets/corn-seedlings.jpg'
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
import AppShell, { SINGLE_FARM, VIEWS, type View } from './components/shell/AppShell'
import Dashboard from './components/Dashboard'
import { ZoneHeader, Snapshots } from './components/ZoneWorkspace'
import { EmptyState, KpiCard, Notice, SectionHeader, SegmentedTabs, SkeletonLoader } from './components/ui'
import { Cpu, FlaskConical, Wifi, WifiOff } from 'lucide-react'
import DeviceAdmin from './components/DeviceAdmin'
import FertilizerPanel from './components/FertilizerPanel'
import LivestockPanel from './components/LivestockPanel'
import PalmHarvestPanel from './components/PalmHarvestPanel'
import SetupPanel from './components/SetupPanel'
import { LookAhead } from './components/WeatherForecastCard'
import LabelsPanel from './components/LabelsPanel'
import FireWatchPage from './components/FireWatchPage'
import FarmMapView from './components/map/FarmMapView'
import Login from './components/Login'
import ZoneList from './components/ZoneList'
import SensorsPage from './components/SensorsPage'
import type { Farm, QueueAlert, RunResult, Snapshot, ZoneSummary } from './types/api'

type Tab = 'Snapshots' | 'Daily input' | 'Alerts'
const FARM_KEY = 'bumi.farm'
/** The view lives in the URL hash, so back and refresh work. */
const viewFromHash = (): View => VIEWS.find((v) => `#/${v.toLowerCase()}` === window.location.hash) ?? 'Dashboard'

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
  const [alerts, setAlerts] = useState<QueueAlert[]>([])
  const [zoneId, setZoneId] = useState<string | null>(null)
  const [tab, setTab] = useState<Tab>('Snapshots')
  const [history, setHistory] = useState<Snapshot[]>([])
  const [selected, setSelected] = useState<Snapshot | null>(null)
  const [lastRun, setLastRun] = useState<RunResult | null>(null)
  const [alertKey, setAlertKey] = useState(0)
  const [err, setErr] = useState('')
  const [view, setViewState] = useState<View>(viewFromHash)
  const [setupStart, setSetupStart] = useState<{ farmId: string; action: 'location' }>()
  const [farmChoice, setFarmChoice] = useState(() => { try { return localStorage.getItem(FARM_KEY) ?? '' } catch { return '' } })
  const [loaded, setLoaded] = useState(false)
  const [locale, setLocale] = useState<Locale>(() => loadStoredLocale() ?? 'en')
  const [localeSeeded, setLocaleSeeded] = useState(() => loadStoredLocale() !== null)
  const [devices, setDevices] = useState<Record<string, FarmDevices>>({})
  const [now, setNow] = useState(() => new Date())
  const [deviceReload, setDeviceReload] = useState(0)

  const setView = (next: View) => { window.location.hash = `/${next.toLowerCase()}`; setViewState(next) }
  useEffect(() => {
    const sync = () => setViewState(viewFromHash())
    window.addEventListener('hashchange', sync)
    return () => window.removeEventListener('hashchange', sync)
  }, [])
  const chooseFarm = (id: string) => {
    setFarmChoice(id)
    try { localStorage.setItem(FARM_KEY, id) } catch { /* private mode: the choice lasts for this visit */ }
  }

  const changeLocale = (next: Locale) => {
    setLocale(next)
    setLocaleSeeded(true)
    saveStoredLocale(next)
  }

  const roleOf = useCallback((farmId: string) => farms.find((f) => f.id === farmId)?.role, [farms])
  const canAct = useCallback((farmId: string) => atLeast(roleOf(farmId), 'supervisor'), [roleOf])
  // a server error can arrive with no message; it must still show
  const fail = (e: unknown) => setErr((e instanceof Error ? e.message : String(e)) || t(locale, 'ui.offline'))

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
      setErr('')
    } catch (e) { fail(e) } finally { setLoaded(true) }
  }, [])
  useEffect(() => { void loadAll() }, [loadAll])

  useEffect(() => {
    if ((view !== 'Devices' && view !== 'Dashboard') || farms.length === 0) return
    setNow(new Date())
    return watchDeviceHealth(farms.map((f) => f.id), api.deviceHealth, (farmId, state) => {
      setNow(new Date())
      setDevices((cur) => ({ ...cur, [farmId]: mergeFarm(cur[farmId], state) }))
    }, DEVICE_RELOAD_MS)
  }, [view, farms, deviceReload])

  // '' means all farms; screens that work on one farm fall back to the first
  const chosen = farms.find((f) => f.id === farmChoice)
  const active = chosen ?? (SINGLE_FARM.includes(view) ? farms[0] : undefined)
  const shownFarms = useMemo(() => (active ? [active] : farms), [active, farms])
  const shownZones = useMemo(() => (active ? zones.filter((z) => z.farmId === active.id) : zones), [active, zones])
  const zone = shownZones.find((z) => z.id === zoneId) ?? shownZones[0] ?? null

  const loadHistory = useCallback((farmId: string, id: string, pick?: string) => {
    api.zoneSnapshots(farmId, id).then((h) => {
      setHistory(h)
      setSelected(h.find((s) => s.id === pick) ?? h.find((s) => s.latestAccepted) ?? h[0] ?? null)
    }).catch(fail)
  }, [])
  useEffect(() => {
    if (zone) { setSelected(null); setLastRun(null); loadHistory(zone.farmId, zone.id) }
  }, [zone?.id, zone?.farmId, loadHistory]) // eslint-disable-line react-hooks/exhaustive-deps

  const queue = useMemo(() => buildQueue(alerts, shownZones, shownFarms), [alerts, shownZones, shownFarms])

  const queueAct = async (verb: 'ack' | 'resolve', item: QueueItem, reason?: string) => {
    const fn = verb === 'ack' ? api.acknowledge : api.resolve
    try { await fn(item.farmId, item.alert.id, reason); setAlertKey((k) => k + 1); await loadAll() } catch (e) { fail(e) }
  }

  const afterRun = (r: RunResult) => {
    setLastRun(r)
    setAlertKey((k) => k + 1)
    void loadAll()
    if (zone) loadHistory(zone.farmId, zone.id, r.snapshot?.id)
    setTab('Snapshots')
  }

  const openLocation = (farmId: string) => { setSetupStart({ farmId, action: 'location' }); setView('Setup') }
  const openZone = (id: string) => { if (id) setZoneId(id); setTab('Snapshots'); setView('Zones') }
  const shownDevices = shownFarms.every((f) => devices[f.id]?.devices)
    ? shownFarms.flatMap((f) => devices[f.id]?.devices ?? []) : null

  return (
    <AppShell view={view} onView={(v) => { setSetupStart(undefined); setView(v) }} farms={farms} farmId={active?.id ?? ''} onFarm={chooseFarm}
      locale={locale} onLocale={changeLocale} email={email} role={(active ?? farms[0])?.role}
      onSignOut={() => void supabase.auth.signOut()} alertCount={queue.length} connected={!err}>
      {err && <div className="px-6 pt-3"><Notice tone="error">{err}</Notice></div>}
      {!loaded ? (
        <div className="page"><SkeletonLoader rows={5} label={t(locale, 'ui.loading')} /></div>
      ) : err && farms.length === 0 ? null : view === 'Dashboard' ? (
        <Dashboard farms={shownFarms} zones={shownZones} queue={queue} devices={shownDevices} locale={locale}
          onOpenZone={openZone} onSetLocation={openLocation} />
      ) : view === 'Map' ? (
        <FarmMapView
          key={active?.id}
          farms={shownFarms}
          zones={shownZones}
          locale={locale}
          roleOf={roleOf}
          onOpenZoneFlora={openZone}
          onZoneAreaSynced={() => void loadAll()}
        />
      ) : view === 'Inventory' ? (
        <InventoryPanel key={active?.id} farms={shownFarms} zones={zones} locale={locale} />
      ) : view === 'Fertilizer' ? (
        <FertilizerPanel key={active?.id} farms={shownFarms} locale={locale} />
      ) : view === 'Palm' ? (
        active ? <PalmHarvestPanel key={active.id} farm={active} locale={locale} /> : <EmptyState>{t(locale, 'palm.noFarm')}</EmptyState>
      ) : view === 'Livestock' ? (
        active ? <LivestockPanel key={active.id} farm={active} locale={locale} /> : <EmptyState>{t(locale, 'qurban.noFarm')}</EmptyState>
      ) : view === 'Fire' ? (
        active && <FireWatchPage key={active.id} farmId={active.id} locale={locale} />
      ) : view === 'Setup' ? (
        <SetupPanel key={active?.id} farms={shownFarms} zones={zones} locale={locale} onSaved={() => void loadAll()} start={setupStart} />
      ) : view === 'Sensors' ? (
        <SensorsPage key={active?.id} farms={shownFarms} locale={locale} />
      ) : view === 'Labels' ? (
        <LabelsPanel key={active?.id} farms={shownFarms} zones={zones} locale={locale} />
      ) : view === 'Devices' ? (
        <section className="page">
          {shownDevices && (
            <div className="kpi-grid">
              <KpiCard icon={Cpu} label={t(locale, 'devices.total')} value={shownDevices.length} />
              <KpiCard icon={Wifi} tone="ok" label={t(locale, 'devices.online')} value={shownDevices.filter((d) => !d.stale).length} />
              <KpiCard icon={WifiOff} tone="warn" label={t(locale, 'devices.staleKpi')} value={shownDevices.filter((d) => d.stale).length} />
              <KpiCard icon={FlaskConical} label={t(locale, 'devices.simulatedKpi')} value={shownDevices.filter((d) => d.simulated).length} />
            </div>
          )}
          {shownFarms.map((f) => (
            <div key={f.id} className="mb-6">
              <SectionHeader title={t(locale, 'workspace.devicesHeading', { farm: f.name })} />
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
          <img className="page-photo" src={seedlings} alt="" />
          {/* primary: what needs a human now; secondary: the zone overview below it */}
          <ActionQueue items={queue} canAct={canAct} locale={locale}
            onOpen={(id) => { setZoneId(id); setTab('Snapshots') }}
            onAct={(verb, item, reason) => void queueAct(verb, item, reason)} />
          <ZoneList zones={shownZones} selectedId={zone?.id ?? null} onSelect={setZoneId} locale={locale} />
        </aside>
        <section className="right">
          {!zone ? <EmptyState>{t(locale, 'workspace.selectZone')}</EmptyState> : (
            <>
              <ZoneHeader zone={zone} history={history} locale={locale} />
              <div className="mb-4">
                <SegmentedTabs<Tab> label={zone.code} value={tab} onChange={setTab} tabs={[
                  { id: 'Snapshots', label: t(locale, 'workspace.tabSnapshots') },
                  { id: 'Daily input', label: t(locale, 'workspace.tabDailyInput') },
                  { id: 'Alerts', label: t(locale, 'workspace.tabAlerts') },
                ]} />
              </div>

              {tab === 'Daily input' && (
                <DailyInputForm key={zone.id} farmId={zone.farmId} zoneId={zone.id} locale={locale}
                                canRun={atLeast(roleOf(zone.farmId), 'supervisor')} onRun={afterRun} />
              )}

              {tab === 'Alerts' && (
                <AlertsPanel farmId={zone.farmId} zoneId={zone.id} canAct={canAct(zone.farmId)}
                             refreshKey={alertKey} onChanged={() => void loadAll()} locale={locale} />
              )}

              {tab === 'Snapshots' && <LookAhead farmId={zone.farmId} locale={locale} />}

              {tab === 'Snapshots' && (
                <Snapshots zone={zone} history={history} selected={selected} onSelect={setSelected} lastRun={lastRun} locale={locale} />
              )}
            </>
          )}
        </section>
      </div>
      )}
    </AppShell>
  )
}
