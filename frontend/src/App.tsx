import seedlings from './assets/corn-seedlings.jpg'
import compost from './assets/compost-hands.jpg'
import fishPonds from './assets/fish-ponds.jpg'
import mangoHarvest from './assets/mango-harvest.jpg'
import tractorRepair from './assets/tractor-repair.jpg'
import sensorMast from './assets/field-sensor.jpg'
import landFire from './assets/land-fire.jpg'
import palmRoad from './assets/oil-palm-road.jpg'
import sacks from './assets/warehouse-sacks.jpg'
import { lazy, Suspense, useCallback, useEffect, useMemo, useRef, useState } from 'react'
import type { AuthSession } from './lib/auth'
import { api } from './api/client'
import { getSession, onAuthStateChange, signOut } from './lib/auth'
import { atLeast } from './lib/roles'
import { canAccessMenuItem, getVisibleMenuGroups, getVisibleMenuItems, type MenuAccessContext } from './lib/menuRegistry'
import type { SetupAction } from './lib/setup'
import { startScreen } from './lib/wizard'
import { mergeFarm, watchDeviceHealth, type FarmDevices } from './lib/deviceHealth'
import { defaultLocaleForRole, loadLocale, loadStoredLocale, saveStoredLocale, t, type Locale } from './i18n'
import { mergePage, PAGE_LIMIT } from './lib/paging'
import { loadOverview } from './lib/overview'
import { useHtmlLang } from './lib/htmlLang'
import { waterStaleFrom } from './lib/staleness'
import ActionQueue, { buildQueue, type QueueItem } from './components/ActionQueue'
import CareCueList from './components/care/CareCueList'
const AlertsPanel = lazy(() => import('./components/AlertsPanel'))
const DevicesPanel = lazy(() => import('./components/DevicesPanel'))
const WatchStationPanel = lazy(() => import('./components/WatchStationPanel'))
const ActuationPanel = lazy(() => import('./components/ActuationPanel'))
const DailyInputForm = lazy(() => import('./components/DailyInputForm'))
import AppShell, { SINGLE_FARM, VIEWS, type View } from './components/shell/AppShell'
import Dashboard from './components/Dashboard'
import { LossPendingCard } from './components/LossPendingCard'
const ZoneHeader = lazy(() => import('./components/ZoneWorkspace').then((m) => ({ default: m.ZoneHeader })))
const Snapshots = lazy(() => import('./components/ZoneWorkspace').then((m) => ({ default: m.Snapshots })))
const ZoneNpkCard = lazy(() => import('./components/ZoneNpkCard'))
const ZoneLayers = lazy(() => import('./components/ZoneLayers'))
const CropCycleSection = lazy(() => import('./components/cycles/CropCycleSection'))
const ZoneDiagnosticsCard = lazy(() => import('./components/ZoneDiagnosticsCard'))
import { Button, EmptyState, ErrorBoundary, KpiCard, Modal, Notice, SectionHeader, SegmentedTabs, SkeletonLoader, ToastProvider } from './components/ui'
import { Cpu, FlaskConical, Wifi, WifiOff } from 'lucide-react'
const DeviceAdmin = lazy(() => import('./components/DeviceAdmin'))
const FinancePanel = lazy(() => import('./components/FinancePanel'))
const CommercePanel = lazy(() => import('./components/CommercePanel'))
const CompanyAnalyticsPanel = lazy(() => import('./components/CompanyAnalyticsPanel'))
const ModulesPanel = lazy(() => import('./components/ModulesPanel'))
const TeamPanel = lazy(() => import('./components/TeamPanel'))
const SettingsPanel = lazy(() => import('./components/SettingsPanel'))
const ProfilesPanel = lazy(() => import('./components/ProfilesPanel'))
const AuditLogPanel = lazy(() => import('./components/AuditLogPanel'))
const CompliancePanel = lazy(() => import('./components/CompliancePanel'))
const GateLogPanel = lazy(() => import('./components/GateLogPanel'))
const FertilizerPanel = lazy(() => import('./components/FertilizerPanel'))
const LivestockPanel = lazy(() => import('./components/LivestockPanel'))
const HarvestPanel = lazy(() => import('./components/HarvestPanel'))
const LotsPanel = lazy(() => import('./components/LotsPanel'))
const ColdSpoilageCard = lazy(() => import('./components/ColdSpoilageCard'))
const LossReviewPanel = lazy(() => import('./components/LossReviewPanel'))
const AquaculturePanel = lazy(() => import('./components/AquaculturePanel'))
const BioconversionPanel = lazy(() => import('./components/BioconversionPanel'))
const PalmHarvestPanel = lazy(() => import('./components/PalmHarvestPanel'))
const PostProductionPanel = lazy(() => import('./components/PostProductionPanel'))
const SetupPanel = lazy(() => import('./components/SetupPanel'))
const TeamScopes = lazy(() => import('./components/TeamScopes'))
const CodeStep = lazy(() => import('./components/setup/CodeStep'))
const SetupWizard = lazy(() => import('./components/setup/SetupWizard'))
import GettingStarted, { type ChecklistTarget } from './components/GettingStarted'
import { LookAhead } from './components/WeatherForecastCard'
const LabelsPanel = lazy(() => import('./components/LabelsPanel'))
const OperationsCalendar = lazy(() => import('./components/OperationsCalendar'))
const WallboardMode = lazy(() => import('./components/WallboardMode'))
const FireWatchPage = lazy(() => import('./components/FireWatchPage'))
const FarmMapView = lazy(() => import('./components/map/FarmMapView'))
import Login from './components/Login'
import ZoneList from './components/ZoneList'
const SensorsPage = lazy(() => import('./components/SensorsPage'))
const InventoryPanelLazy = lazy(() => import('./components/InventoryPanel'))
import QuickSearch, { type QuickActionSpec, type SearchHit } from './components/QuickSearch'
const AlertsPage = lazy(() => import('./components/OperationsPages').then((m) => ({ default: m.AlertsPage })))
const CropsPage = lazy(() => import('./components/OperationsPages').then((m) => ({ default: m.CropsPage })))
const IrrigationPage = lazy(() => import('./components/OperationsPages').then((m) => ({ default: m.IrrigationPage })))
const ReportsPage = lazy(() => import('./components/FieldDataPages').then((m) => ({ default: m.ReportsPage })))
const WorkPage = lazy(() => import('./components/FieldDataPages').then((m) => ({ default: m.WorkPage })))
import IncompleteQueue from './components/IncompleteQueue'
const FieldGuide = lazy(() => import('./components/DailyAndComparison').then((m) => ({ default: m.FieldGuide })))
const MorningRound = lazy(() => import('./components/DailyAndComparison').then((m) => ({ default: m.MorningRound })))
const ZoneComparison = lazy(() => import('./components/DailyAndComparison').then((m) => ({ default: m.ZoneComparison })))
import type { Farm, OrganizationInfo, PassportAssetType, QueueAlert, RunResult, Snapshot, ZoneSummary } from './types/api'
import AssetPassportDrawer from './components/AssetPassportDrawer'
import { PassportAccessContext } from './lib/passportAccess'
import LoadBanner from './components/LoadBanner'
import { createLatest, isNetworkError, loadPerFarm, type FarmFailure } from './lib/loads'

type Tab = 'Snapshots' | 'Daily input' | 'Alerts'
const FARM_KEY = 'bumi.farm'
/** The view lives in the URL hash, so back and refresh work. */
const PASSPORT_TYPES = new Set<PassportAssetType>(['block', 'zone', 'animal', 'herd', 'water_unit'])
function routeFromHash() {
  const [path = '', query = ''] = window.location.hash.replace(/^#\/?/, '').split('?', 2)
  const parts = path.split('/').filter(Boolean)
  const params = new URLSearchParams(query)
  const lonValue = params.get('lon')
  const latValue = params.get('lat')
  const lon = lonValue == null ? Number.NaN : Number(lonValue)
  const lat = latValue == null ? Number.NaN : Number(latValue)
  const passport =
    parts[0] === 'passport' && parts.length >= 3 && PASSPORT_TYPES.has(parts[1] as PassportAssetType)
      ? { type: parts[1] as PassportAssetType, id: parts[2] }
      : undefined
  return {
    view: VIEWS.find((view) => view.toLowerCase() === parts[0]) ?? 'Dashboard',
    farmId: params.get('farm') ?? undefined,
    zoneId: params.get('zone') ?? undefined,
    deviceId: params.get('device') ?? undefined,
    itemId: params.get('item') ?? undefined,
    center: Number.isFinite(lon) && Number.isFinite(lat) ? [lon, lat] as [number, number] : undefined,
    passport,
  }
}
const viewFromHash = (): View => routeFromHash().view

const DEVICE_RELOAD_MS = 5 * 60 * 1000

// Decorative strip above a page. Zones has its own in the side column; Livestock picks one per tab.
const PAGE_PHOTOS: Record<string, string> = {
  Palm: palmRoad, Fire: landFire,
  Inventory: sacks, Fertilizer: compost, Sensors: sensorMast,
  Aquaculture: fishPonds, Harvest: mangoHarvest, Work: tractorRepair,
}

export default function App({ startLocale = loadStoredLocale() ?? 'en' }: { startLocale?: Locale }) {
  const [session, setSession] = useState<AuthSession | null | undefined>(undefined)
  const [loginLocale, setLoginLocale] = useState<Locale>(startLocale)
  const [loginLocaleRequest] = useState(createLatest)
  // the language is stored and shown only once its file is here; offline, the page keeps the one it has
  const changeLoginLocale = (next: Locale) => {
    const isLatest = loginLocaleRequest.next()
    void loadLocale(next).then(() => {
      if (!isLatest()) return
      setLoginLocale(next)
      saveStoredLocale(next)
    }, () => {})
  }
  useEffect(() => {
    void getSession().then(setSession)
    return onAuthStateChange(setSession)
  }, [])

  if (session === undefined) {
    return (
      <div className="page">
        <SkeletonLoader rows={5} label={t(loginLocale, 'ui.loading')} />
      </div>
    )
  }
  if (!session) {
    return (
      <ToastProvider locale={loginLocale}>
        <Login
          locale={loginLocale}
          onChangeLocale={changeLoginLocale}
        />
      </ToastProvider>
    )
  }
  // the choice is kept here too: signing out unmounts the workspace, and it starts again from this
  return <Workspace email={session.email} startLocale={loginLocale} onLocaleChosen={setLoginLocale} />
}

function Workspace({ email, startLocale, onLocaleChosen }: { email: string; startLocale: Locale; onLocaleChosen: (locale: Locale) => void }) {
  const [farms, setFarms] = useState<Farm[]>([])
  const [organizations, setOrganizations] = useState<OrganizationInfo[]>([])
  const [bootstrapLoaded, setBootstrapLoaded] = useState(false)
  const [bootstrapOk, setBootstrapOk] = useState(false)
  const [displayName, setDisplayName] = useState<string | null>(null)
  const [farmsOk, setFarmsOk] = useState(false)
  const [wizardState, setWizardState] = useState<{ open: boolean; farmId: string | null; orgId?: string }>({ open: false, farmId: null })
  const [checklistRev, setChecklistRev] = useState(0)
  const [modulesByFarm, setModulesByFarm] = useState<Record<string, Record<string, boolean>>>({})
  const [scopesByFarm, setScopesByFarm] = useState<Record<string, string[]>>({})
  const [zones, setZones] = useState<ZoneSummary[]>([])
  const [alerts, setAlerts] = useState<QueueAlert[]>([])
  const [hiddenAlertFarms, setHiddenAlertFarms] = useState<string[]>([])
  const [zoneId, setZoneId] = useState<string | null>(() => routeFromHash().zoneId ?? null)
  const [passportRoute, setPassportRoute] = useState<{ type: PassportAssetType; id: string } | null>(() => routeFromHash().passport ?? null)
  const [tab, setTab] = useState<Tab>('Snapshots')
  const [history, setHistory] = useState<Snapshot[]>([])
  const [historyOffset, setHistoryOffset] = useState(0)
  const [historyHasOlder, setHistoryHasOlder] = useState(false)
  const [selected, setSelected] = useState<Snapshot | null>(null)
  const [lastRun, setLastRun] = useState<RunResult | null>(null)
  const [alertKey, setAlertKey] = useState(0)
  const [err, setErr] = useState<unknown>(null)
  const [failedFarms, setFailedFarms] = useState<FarmFailure<Farm>[]>([])
  const [loadRequest] = useState(createLatest)
  const [historyRequest] = useState(createLatest)
  const [view, setViewState] = useState<View>(viewFromHash)
  const [wallboardOpen, setWallboardOpen] = useState(false)
  const [setupStart, setSetupStart] = useState<{ farmId: string; action: SetupAction }>()
  const [farmChoice, setFarmChoice] = useState(() => {
    const linkedFarm = routeFromHash().farmId
    if (linkedFarm) return linkedFarm
    try { return localStorage.getItem(FARM_KEY) ?? '' } catch { return '' }
  })
  const [loaded, setLoaded] = useState(false)
  const [locale, setLocale] = useState<Locale>(startLocale)
  const [localeRequest] = useState(createLatest)
  // a ref, not state: loadAll keeps the values of the first render
  const localeSeeded = useRef(loadStoredLocale() !== null)
  const [devices, setDevices] = useState<Record<string, FarmDevices>>({})
  const [now, setNow] = useState(() => new Date())
  const [deviceReload, setDeviceReload] = useState(0)
  const [searchOpen, setSearchOpen] = useState(false)
  const [focusDeviceId, setFocusDeviceId] = useState<string | null>(() => routeFromHash().deviceId ?? null)
  const [focusDiagnostic, setFocusDiagnostic] = useState<'dewpoint' | 'residual' | null>(null)
  const [attachRequest, setAttachRequest] = useState<{ farmId: string; deviceId: string; nonce: number } | null>(null)
  const [inventoryItemId, setInventoryItemId] = useState<string | undefined>(() => routeFromHash().itemId)
  const [mapCenter, setMapCenter] = useState<[number, number] | null>(() => routeFromHash().center ?? null)

  const clearTarget = () => { setFocusDeviceId(null); setInventoryItemId(undefined); setMapCenter(null) }
  const setView = (next: View) => {
    clearTarget()
    window.location.hash = `/${next.toLowerCase()}`
    setViewState(next)
  }
  const setDeepView = (next: View, params: Record<string, string>) => {
    const query = new URLSearchParams(params)
    window.location.hash = `/${next.toLowerCase()}?${query}`
    setViewState(next)
  }
  useEffect(() => {
    const sync = () => {
      const route = routeFromHash()
      setViewState(route.view)
      setZoneId(route.zoneId ?? null)
      setFocusDeviceId(route.deviceId ?? null)
      setInventoryItemId(route.itemId)
      setMapCenter(route.center ?? null)
      setPassportRoute(route.passport ?? null)
      if (route.farmId) {
        setFarmChoice(route.farmId)
        try { localStorage.setItem(FARM_KEY, route.farmId) } catch { /* private mode: route still applies */ }
      }
    }
    window.addEventListener('hashchange', sync)
    return () => window.removeEventListener('hashchange', sync)
  }, [])
  const chooseFarm = (id: string) => {
    setFarmChoice(id)
    try { localStorage.setItem(FARM_KEY, id) } catch { /* private mode: the choice lasts for this visit */ }
  }
  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
        event.preventDefault()
        setSearchOpen(true)
      }
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [])

  useHtmlLang(locale)

  /** Shows a language once its file is here, unless a newer choice was made meanwhile. */
  const showLocale = (next: Locale, then?: () => void) => {
    const isLatest = localeRequest.next()
    void loadLocale(next).then(() => {
      if (!isLatest()) return
      setLocale(next)
      then?.()
    }, () => {})
  }
  const changeLocale = (next: Locale) => {
    localeSeeded.current = true
    showLocale(next, () => { saveStoredLocale(next); onLocaleChosen(next) })
  }

  const roleOf = useCallback((farmId: string) => farms.find((f) => f.id === farmId)?.role, [farms])
  const canAct = useCallback((farmId: string) => atLeast(roleOf(farmId), 'supervisor'), [roleOf])
  const canTrace = useCallback((farmId: string) => {
    const own = scopesByFarm[farmId]
    return !own || own.includes('all') || own.includes('water')
  }, [scopesByFarm])
  // kept as thrown, so the banner can tell no connection from a server error, in the current language
  const fail = (e: unknown) => setErr(() => e || new Error())

  const refreshBootstrap = useCallback(async () => {
    try {
      const b = await api.bootstrap()
      setModulesByFarm(Object.fromEntries(b.farms.map((f) => [f.id, f.enabledModules])))
      setScopesByFarm(Object.fromEntries(b.farms.map((f) => [f.id, f.scopes ?? []])))
      setOrganizations(b.organizations ?? [])
      setDisplayName(b.displayName ?? null)
      setBootstrapOk(true)
    } catch {
      // Keep last known state if refresh fails transiently; user sees inline notice on panel if needed.
    }
  }, [])

  /** Farms, bootstrap, then one overview (zones + open alerts) for each farm. The queue is built from this, not from the selected zone. */
  const loadAll = useCallback(async () => {
    const isLatest = loadRequest.next()
    const bootPromise = api.bootstrap()
      .then((b) => {
        setModulesByFarm(Object.fromEntries(b.farms.map((f) => [f.id, f.enabledModules])))
        setScopesByFarm(Object.fromEntries(b.farms.map((f) => [f.id, f.scopes ?? []])))
        setOrganizations(b.organizations ?? [])
        setDisplayName(b.displayName ?? null)
        setBootstrapOk(true)
      })
      .catch(() => {
        setModulesByFarm({})
        setScopesByFarm({})
        setBootstrapOk(false)
      })
      .finally(() => setBootstrapLoaded(true))
    try {
      const [fs] = await Promise.all([api.farms(), bootPromise])
      setFarms(fs)
      setFarmsOk(true)
      if (!localeSeeded.current && fs.length > 0) {
        localeSeeded.current = true
        showLocale(defaultLocaleForRole(fs[0].role))
      }
      const { loaded: perFarm, failed } = await loadPerFarm(fs, (f) => loadOverview(f.id, api.farmOverview))
      if (!isLatest()) return
      setFailedFarms(failed)
      const zs = perFarm.flatMap((p) => p.zones)
      setZones(zs)
      setAlerts(perFarm.flatMap((p) => p.alerts))
      setHiddenAlertFarms(perFarm.flatMap((p) => p.hiddenAlertsFarm ?? []))
      setZoneId((cur) => cur ?? zs[0]?.id ?? null)
      setChecklistRev((n) => n + 1)
      setErr(null)
    } catch (e) { if (isLatest()) { setFarmsOk(false); fail(e) } } finally { setLoaded(true) }
  }, [])
  useEffect(() => { void loadAll() }, [loadAll])

  // keyed by farm ids + water_iot flag, not the farms array: each loadAll() builds a new array and would restart polling (duplicate health calls)
  const waterIotFarmIdsKey = useMemo(
    () => farms.filter((f) => modulesByFarm[f.id]?.water_iot === true).map((f) => f.id).join(','),
    [farms, modulesByFarm],
  )
  useEffect(() => {
    if ((view !== 'Devices' && view !== 'Dashboard' && view !== 'WatchStation') || !waterIotFarmIdsKey) return
    setNow(new Date())
    return watchDeviceHealth(waterIotFarmIdsKey.split(','), api.deviceHealth, (farmId, state) => {
      setNow(new Date())
      setDevices((cur) => ({ ...cur, [farmId]: mergeFarm(cur[farmId], state) }))
    }, DEVICE_RELOAD_MS)
  }, [view, waterIotFarmIdsKey, deviceReload])

  // '' means all farms; screens that work on one farm fall back to the first
  const chosen = farms.find((f) => f.id === farmChoice)
  const active = chosen ?? (SINGLE_FARM.includes(view) ? farms[0] : undefined)
  const shownFarms = useMemo(() => (active ? [active] : farms), [active, farms])
  const shownZones = useMemo(() => (active ? zones.filter((z) => z.farmId === active.id) : zones), [active, zones])
  const zone = shownZones.find((z) => z.id === zoneId) ?? shownZones[0] ?? null
  const zoneIdRef = useRef<string | null>(null)
  zoneIdRef.current = zone?.id ?? null
  const staleByZone = useMemo(() => {
    const map: Record<string, string> = {}
    for (const z of shownZones) {
      const from = waterStaleFrom(alerts, z.id)
      if (from) map[z.id] = from
    }
    return map
  }, [alerts, shownZones])
  const staleFrom = zone ? staleByZone[zone.id] ?? null : null

  const loadHistory = useCallback((farmId: string, id: string, pick?: string) => {
    if (zoneIdRef.current !== id) return
    const isLatest = historyRequest.next()
    api.zoneSnapshots(farmId, id, PAGE_LIMIT, 0).then((h) => {
      if (!isLatest()) return
      setHistory(h)
      setHistoryOffset(h.length)
      setHistoryHasOlder(h.length === PAGE_LIMIT)
      setSelected(h.find((s) => s.id === pick) ?? h.find((s) => s.latestAccepted) ?? h[0] ?? null)
    }).catch((e) => { if (isLatest()) fail(e) })
  }, [])
  const loadOlderSnapshots = useCallback(() => {
    if (!zone) return
    const isLatest = historyRequest.current()
    api.zoneSnapshots(zone.farmId, zone.id, PAGE_LIMIT, historyOffset).then((older) => {
      if (!isLatest()) return
      setHistory((cur) => mergePage(cur, older))
      setHistoryOffset((cur) => cur + older.length)
      setHistoryHasOlder(older.length === PAGE_LIMIT)
    }).catch((e) => { if (isLatest()) fail(e) })
  }, [zone, historyOffset])
  useEffect(() => {
    if (view !== 'Zones') return
    if (zone) { setSelected(null); setLastRun(null); setHistory([]); setHistoryOffset(0); setHistoryHasOlder(false); loadHistory(zone.farmId, zone.id) }
  }, [view, zone?.id, zone?.farmId, loadHistory]) // eslint-disable-line react-hooks/exhaustive-deps

  const queue = useMemo(() => buildQueue(alerts, shownZones, shownFarms, canTrace), [alerts, shownZones, shownFarms, canTrace])

  const queueAct = async (verb: 'ack' | 'resolve', item: QueueItem, reason?: string) => {
    const fn = verb === 'ack' ? api.acknowledge : api.resolve
    try { await fn(item.farmId, item.alert.id, reason); setAlertKey((k) => k + 1); await loadAll() } catch (e) { fail(e) }
  }

  const afterRun = (r: RunResult) => {
    setAlertKey((k) => k + 1)
    void loadAll()
    // a run that finishes after the user moved to another zone must not show there
    if (zoneIdRef.current !== (zone?.id ?? null)) return
    setLastRun(r)
    if (zone) loadHistory(zone.farmId, zone.id, r.snapshot?.id)
    setTab('Snapshots')
  }

  const openLocation = (farmId: string) => { setSetupStart({ farmId, action: 'location' }); setView('Setup') }
  const handleChecklistGo = (farmId: string, to: ChecklistTarget) => {
    chooseFarm(farmId)
    if (to === 'wizard') {
      const f = farms.find((item) => item.id === farmId)
      setWizardState({ open: true, farmId, orgId: f?.organizationId })
      return
    }
    if (to === 'location' || to === 'baseline') {
      setSetupStart({ farmId, action: to })
      setView('Setup')
      return
    }
    if (to === 'device') {
      setView('Devices')
      return
    }
    const targetZone = zones.find((z) => z.farmId === farmId)
    if (targetZone) setZoneId(targetZone.id)
    setTab('Daily input')
    setView('Zones')
  }
  const openZone = (id: string) => {
    if (!id) return
    const target = zones.find((item) => item.id === id)
    if (target) chooseFarm(target.farmId)
    setZoneId(id); setTab('Snapshots')
    setDeepView('Zones', { ...(target ? { farm: target.farmId } : {}), zone: id })
    if (typeof window !== 'undefined' && window.matchMedia?.('(max-width: 900px)').matches) {
      window.setTimeout(() => document.querySelector('.right')?.scrollIntoView({ behavior: 'smooth', block: 'start' }), 0)
    }
  }
  const pickSearchHit = (hit: SearchHit) => {
    setSearchOpen(false)
    if (hit.kind === 'action') {
      if (hit.id === 'open:calendar' && canAccessMenuItem('Calendar', accessCtx)) { setView('Calendar'); return }
      if (hit.id === 'open:wallboard') { setWallboardOpen(true); return }
      if (hit.id === 'open:labels' && canAccessMenuItem('Labels', accessCtx)) { setView('Labels'); return }
      if (hit.id === 'setup:event' && active) { setSetupStart({ farmId: active.id, action: 'event' }); setView('Setup'); return }
      if (hit.id === 'setup:plan' && active) { setSetupStart({ farmId: active.id, action: 'plan' }); setView('Setup'); return }
      return
    }
    if (hit.kind === 'view') {
      if (canAccessMenuItem(hit.id as View, accessCtx)) setView(hit.id as View)
      return
    }
    chooseFarm(hit.farmId)
    if (hit.kind === 'farm') { setView('Dashboard'); return }
    if (hit.kind === 'zone') { openZone(hit.id); return }
    if (hit.kind === 'device') { setFocusDeviceId(hit.id); setDeepView('Devices', { farm: hit.farmId, device: hit.id }); return }
    if (hit.kind === 'item') { setInventoryItemId(hit.id); setDeepView('Inventory', { farm: hit.farmId, item: hit.id }); return }
    setMapCenter(hit.center ?? null)
    setDeepView('Map', { farm: hit.farmId, lon: String(hit.center?.[0]), lat: String(hit.center?.[1]) })
  }
  const shownDevices = shownFarms.every((f) => devices[f.id]?.devices)
    ? shownFarms.flatMap((f) => devices[f.id]?.devices ?? []) : null

  const activeRole = (active ?? farms[0])?.role
  const activeFarmId = (active ?? farms[0])?.id ?? ''
  const accessCtx = useMemo<MenuAccessContext>(() => ({
    role: activeRole,
    scopes: scopesByFarm[activeFarmId] ?? [],
    modules: modulesByFarm[activeFarmId],
    activeFarmId: activeFarmId || null,
  }), [activeRole, scopesByFarm, activeFarmId, modulesByFarm])
  const passportAccess = useCallback((farmId: string): MenuAccessContext => ({
    role: farms.find((f) => f.id === farmId)?.role,
    scopes: scopesByFarm[farmId] ?? [],
    modules: modulesByFarm[farmId],
    activeFarmId: farmId,
  }), [farms, scopesByFarm, modulesByFarm])
  const visibleMenuGroups = useMemo(() => getVisibleMenuGroups(accessCtx), [accessCtx])
  const visibleMenuItems = useMemo(() => getVisibleMenuItems(accessCtx), [accessCtx])
  const quickActions = useMemo<QuickActionSpec[]>(() => {
    const list: QuickActionSpec[] = []
    if (active && canAccessMenuItem('Calendar', accessCtx)) {
      list.push({ id: 'open:calendar', label: t(locale, 'quickAction.openCalendar'), detail: t(locale, 'calendar.help') })
    }
    if (farms.length > 0) {
      list.push({ id: 'open:wallboard', label: t(locale, 'quickAction.openWallboard'), detail: t(locale, 'wallboard.help') })
    }
    if (canAccessMenuItem('Labels', accessCtx)) {
      list.push({ id: 'open:labels', label: t(locale, 'quickAction.printLabels'), detail: t(locale, 'labels.help') })
    }
    if (active && canAccessMenuItem('Setup', accessCtx) && atLeast(active.role, 'supervisor')) {
      list.push({ id: 'setup:event', label: t(locale, 'quickAction.logEvent'), detail: t(locale, 'setup.heading') })
      list.push({ id: 'setup:plan', label: t(locale, 'quickAction.planIrrigation'), detail: t(locale, 'setup.heading') })
    }
    return list
  }, [accessCtx, active, farms.length, locale])
  const canViewCurrent = canAccessMenuItem(view, accessCtx)
  useEffect(() => {
    if (!loaded || !bootstrapLoaded) return
    if (!canAccessMenuItem(view, accessCtx)) {
      const fallback = visibleMenuItems[0]?.id ?? 'Dashboard'
      if (fallback !== view) setView(fallback)
    }
  }, [view, loaded, bootstrapLoaded, accessCtx, visibleMenuItems])

  const ownerOrg = organizations.find((o) => o.role === 'owner')
  const activeOrg = organizations.find((o) => o.id === (active ?? farms[0])?.organizationId) ?? ownerOrg ?? organizations[0]
  const gate = loaded && bootstrapLoaded && farmsOk && bootstrapOk
    ? startScreen(farms.length, organizations)
    : 'app'
  // these two screens replace the page, so they sit outside its Suspense boundary
  const pageFallback = <div className="page"><SkeletonLoader rows={5} label={t(locale, 'ui.loading')} /></div>
  if (gate === 'code') {
    return (
      <ErrorBoundary locale={locale}>
        <Suspense fallback={pageFallback}>
          <CodeStep
            locale={locale}
            onDone={() => void loadAll()}
            onSignOut={() => void signOut()}
          />
        </Suspense>
      </ErrorBoundary>
    )
  }
  if (gate === 'askOwner') {
    return (
      <main className="mx-auto flex min-h-screen max-w-lg items-center px-6 py-10">
        <Notice tone="warn">{t(locale, 'wizard.askOwner')}</Notice>
      </main>
    )
  }
  const activeWizardFarm = wizardState.farmId ? farms.find((f) => f.id === wizardState.farmId) ?? null : null
  const wizardOrgId = wizardState.orgId ?? activeWizardFarm?.organizationId ?? ownerOrg?.id ?? ''
  if (gate === 'farm' || wizardState.open) {
    return (
      <ErrorBoundary locale={locale}>
      <Suspense fallback={pageFallback}>
      <SetupWizard
        organizationId={wizardOrgId}
        orgRole={organizations.find((o) => o.id === wizardOrgId)?.role}
        onModulesChanged={() => void refreshBootstrap()}
        farm={gate === 'farm' ? null : activeWizardFarm}
        locale={locale}
        onChanged={(newFarmId) => {
          if (newFarmId) {
            chooseFarm(newFarmId)
            setWizardState((cur) => ({ ...cur, open: true, farmId: newFarmId }))
          }
          void loadAll()
        }}
        onFinish={() => {
          setWizardState({ open: false, farmId: null })
          setView('Dashboard')
        }}
      />
      </Suspense>
      </ErrorBoundary>
    )
  }

  return (
    <PassportAccessContext.Provider value={passportAccess}>
    <ToastProvider locale={locale}>
    <AppShell view={view} onView={(v) => { setSetupStart(undefined); setView(v) }} onSearch={() => setSearchOpen(true)} farms={farms} farmId={active?.id ?? ''} onFarm={chooseFarm}
      locale={locale} onLocale={changeLocale} email={email} displayName={displayName} onRenamed={setDisplayName} role={activeRole}
      onSignOut={() => void signOut()} alertCount={queue.length} connected={![err, ...failedFarms.map((f) => f.error)].some(isNetworkError)} incomplete={!!err || failedFarms.length > 0}
      menuGroups={visibleMenuGroups}>
      {(!!err || failedFarms.length > 0) && <div className="px-6 pt-3"><LoadBanner error={err} failed={failedFarms} onRetry={() => void loadAll()} locale={locale} /></div>}
      {loaded && PAGE_PHOTOS[view] && (
        <div className="px-6 pt-4"><img className="page-photo" src={PAGE_PHOTOS[view]} alt="" /></div>
      )}
      <ErrorBoundary
        locale={locale}
        resetKey={`${view}:${active?.id ?? ''}`}
        onBackToToday={view !== 'Dashboard' ? () => setView('Dashboard') : undefined}
      >
      <Suspense fallback={<div className="page"><SkeletonLoader rows={5} label={t(locale, 'ui.loading')} /></div>}>
      {!loaded || (!canViewCurrent && !bootstrapLoaded) ? (
        <div className="page"><SkeletonLoader rows={5} label={t(locale, 'ui.loading')} /></div>
      ) : err && farms.length === 0 ? null : !canViewCurrent ? null : view === 'Dashboard' ? (
        <>
          <GettingStarted farms={shownFarms} locale={locale} revision={checklistRev} onGo={handleChecklistGo} />
          <LossPendingCard farmIds={shownFarms.filter((f) => atLeast(f.role, 'supervisor')).map((f) => f.id)} locale={locale}
            onOpen={(farmId) => { chooseFarm(farmId); setView('Losses') }} />
          <Dashboard farms={shownFarms} zones={shownZones} queue={queue} devices={shownDevices} locale={locale}
            onOpenZone={openZone} onSetLocation={openLocation} onOpenAlerts={() => setView('Alerts')}
            alertsUnknown={shownFarms.some((f) => hiddenAlertFarms.includes(f.id))}
            modulesByFarm={modulesByFarm} scopesByFarm={scopesByFarm} />
          <CareCueList farms={shownFarms} locale={locale} />
          <section className="page"><IncompleteQueue farms={shownFarms} zones={shownZones} locale={locale} onOpenZone={openZone}
            onNavigate={(next, farmId) => { chooseFarm(farmId); setView(next) }} /></section>
        </>
      ) : view === 'Losses' ? (
        active ? <LossReviewPanel key={active.id} farmId={active.id} locale={locale} /> : <EmptyState>{t(locale, 'ui.noFarm')}</EmptyState>
      ) : view === 'Alerts' ? (
        <AlertsPage farms={farms} zones={zones} locale={locale} onOpenZone={openZone} onChanged={() => void loadAll()} />
      ) : view === 'Irrigation' ? (
        active ? <IrrigationPage key={active.id} farm={active} zones={shownZones} locale={locale} onChanged={() => void loadAll()} /> : <EmptyState>{t(locale, 'ui.noFarm')}</EmptyState>
      ) : view === 'Crops' ? (
        active ? <CropsPage key={active.id} farm={active} zones={shownZones} locale={locale} healthBiosecurityEnabled={modulesByFarm[active.id]?.health_biosecurity === true} onChanged={() => void loadAll()} /> : <EmptyState>{t(locale, 'ui.noFarm')}</EmptyState>
      ) : view === 'Work' ? (
        active ? <WorkPage key={active.id} farm={active} zones={shownZones} locale={locale} /> : <EmptyState>{t(locale, 'ui.noFarm')}</EmptyState>
      ) : view === 'Reports' ? (
        active ? <ReportsPage key={active.id} farm={active} zones={shownZones} locale={locale} /> : <EmptyState>{t(locale, 'ui.noFarm')}</EmptyState>
      ) : view === 'Morning' ? (
        active ? <MorningRound key={active.id} farm={active} zones={shownZones} locale={locale} canRun={atLeast(active.role, 'supervisor')} onChanged={() => void loadAll()}
          briefing={{ queue, devices: shownDevices, alertsUnknown: hiddenAlertFarms.includes(active.id), modulesByFarm, scopesByFarm }} /> : <EmptyState>{t(locale, 'ui.noFarm')}</EmptyState>
      ) : view === 'Calendar' ? (
        active ? <OperationsCalendar key={active.id} farm={active} zones={shownZones} modules={modulesByFarm[active.id]} locale={locale} /> : <EmptyState>{t(locale, 'ui.noFarm')}</EmptyState>
      ) : view === 'Compare' ? (
        active ? <ZoneComparison key={active.id} farm={active} zones={shownZones} locale={locale} /> : <EmptyState>{t(locale, 'ui.noFarm')}</EmptyState>
      ) : view === 'Help' ? (
        <FieldGuide locale={locale} />
      ) : view === 'Map' ? (
        <FarmMapView
          key={active?.id}
          farms={shownFarms}
          zones={shownZones}
          locale={locale}
          roleOf={roleOf}
          onOpenZoneFlora={openZone}
          onZoneAreaSynced={() => void loadAll()}
          initialCenter={mapCenter}
        />
      ) : view === 'Inventory' ? (
        <>
          <InventoryPanelLazy key={active?.id} farms={shownFarms} zones={zones} locale={locale} selectedItemId={inventoryItemId} />
          {active && <ColdSpoilageCard key={`cold-${active.id}`} farmId={active.id} locale={locale} />}
        </>
      ) : view === 'Finance' ? (
        active && canAccessMenuItem('Finance', accessCtx)
          ? <FinancePanel key={active.id} farm={active} zones={shownZones} locale={locale} />
          : <EmptyState>{t(locale, 'ui.noFarm')}</EmptyState>
      ) : view === 'Commerce' ? (
        active && canAccessMenuItem('Commerce', accessCtx)
          ? <CommercePanel key={active.id} farm={active} locale={locale} />
          : <EmptyState>{t(locale, 'ui.noFarm')}</EmptyState>
      ) : view === 'Company' ? (
        active && canAccessMenuItem('Company', accessCtx)
          ? <CompanyAnalyticsPanel key={active.id} farm={active} locale={locale} />
          : <EmptyState>{t(locale, 'ui.noFarm')}</EmptyState>
      ) : view === 'Team' ? (
        activeOrg && canAccessMenuItem('Team', accessCtx)
          ? <TeamPanel key={activeOrg.id} organizationId={activeOrg.id} locale={locale} />
          : <EmptyState>{t(locale, 'ui.noFarm')}</EmptyState>
      ) : view === 'Profiles' ? (
        activeOrg && canAccessMenuItem('Profiles', accessCtx)
          ? <ProfilesPanel key={activeOrg.id} organizationId={activeOrg.id} organizationName={activeOrg.name} locale={locale}
              farms={farms.filter((f) => f.organizationId === activeOrg.id)} modulesByFarm={modulesByFarm} />
          : <EmptyState>{t(locale, 'ui.noFarm')}</EmptyState>
      ) : view === 'AuditLog' ? (
        active && canAccessMenuItem('AuditLog', accessCtx)
          ? <AuditLogPanel key={active.id} farm={active} locale={locale} />
          : <EmptyState>{t(locale, 'ui.noFarm')}</EmptyState>
      ) : view === 'GateLog' ? (
        active && canAccessMenuItem('GateLog', accessCtx)
          ? <GateLogPanel key={active.id} farm={active} locale={locale} />
          : <EmptyState>{t(locale, 'ui.noFarm')}</EmptyState>
      ) : view === 'Compliance' ? (
        active && canAccessMenuItem('Compliance', accessCtx)
          ? <CompliancePanel key={active.id} farm={active} locale={locale} />
          : <EmptyState>{t(locale, 'ui.noFarm')}</EmptyState>
      ) : view === 'Settings' ? (
        activeOrg && canAccessMenuItem('Settings', accessCtx)
          ? <SettingsPanel key={activeOrg.id} organizationId={activeOrg.id} organizationName={activeOrg.name} locale={locale} />
          : <EmptyState>{t(locale, 'ui.noFarm')}</EmptyState>
      ) : view === 'Modules' ? (
        activeOrg && canAccessMenuItem('Modules', accessCtx)
          ? <ModulesPanel key={activeOrg.id} organizationId={activeOrg.id} organizationName={activeOrg.name} locale={locale} onModulesChanged={() => void refreshBootstrap()} />
          : <EmptyState>{t(locale, 'ui.noFarm')}</EmptyState>
      ) : view === 'Fertilizer' ? (
        <FertilizerPanel key={active?.id} farms={shownFarms} locale={locale} />
      ) : view === 'Palm' ? (
        active ? <PalmHarvestPanel key={active.id} farm={active} locale={locale} /> : <EmptyState>{t(locale, 'palm.noFarm')}</EmptyState>
      ) : view === 'Harvest' ? (
        active && canAccessMenuItem('Harvest', accessCtx)
          ? <HarvestPanel key={active.id} farm={active} zones={shownZones} scopes={scopesByFarm[active.id] ?? []} locale={locale} />
          : <EmptyState>{t(locale, 'ui.noFarm')}</EmptyState>
      ) : view === 'Lots' ? (
        active ? <LotsPanel key={active.id} farm={active} locale={locale} /> : <EmptyState>{t(locale, 'ui.noFarm')}</EmptyState>
      ) : view === 'PostProd' ? (
        active && canAccessMenuItem('PostProd', accessCtx)
          ? <PostProductionPanel key={active.id} farm={active} locale={locale} />
          : <EmptyState>{t(locale, 'ui.noFarm')}</EmptyState>
      ) : view === 'Livestock' ? (
        active ? <LivestockPanel key={active.id} farm={active} locale={locale} healthBiosecurityEnabled={modulesByFarm[active.id]?.health_biosecurity === true} costEnabled={modulesByFarm[active.id]?.ag_business === true} /> : <EmptyState>{t(locale, 'qurban.noFarm')}</EmptyState>
      ) : view === 'Aquaculture' ? (
        active && canAccessMenuItem('Aquaculture', accessCtx)
          ? <AquaculturePanel key={active.id} farm={active} locale={locale} costEnabled={modulesByFarm[active.id]?.ag_business === true} />
          : <EmptyState>{t(locale, 'ui.noFarm')}</EmptyState>
      ) : view === 'Bioconversion' ? (
        active && canAccessMenuItem('Bioconversion', accessCtx)
          ? <BioconversionPanel key={active.id} farm={active} locale={locale} />
          : <EmptyState>{t(locale, 'ui.noFarm')}</EmptyState>
      ) : view === 'Fire' ? (
        active && <FireWatchPage key={active.id} farmId={active.id} locale={locale} timeZone={active.timezone} canManage={atLeast(active.role, 'supervisor')} />
      ) : view === 'Setup' ? (
        <>
        <SetupPanel
          key={active?.id}
          farms={shownFarms}
          zones={zones}
          locale={locale}
          onSaved={() => void loadAll()}
          start={setupStart}
          onOpenWizard={(f) => setWizardState({ open: true, farmId: f.id, orgId: f.organizationId })}
          onAddFarm={() => setWizardState({ open: true, farmId: null, orgId: active?.organizationId ?? ownerOrg?.id })}
        />
        {active && atLeast(active.role, 'owner') && (
          <section className="page"><TeamScopes key={active.id} farmId={active.id} locale={locale} /></section>
        )}
        </>
      ) : view === 'Sensors' ? (
        <>
          <SensorsPage key={active?.id} farms={shownFarms.filter((f) => modulesByFarm[f.id]?.water_iot === true)} locale={locale} />
          {active && <ColdSpoilageCard key={`cold-${active.id}`} farmId={active.id} locale={locale} />}
        </>
      ) : view === 'WatchStation' ? (
        active && modulesByFarm[active.id]?.water_iot === true ? (
          <WatchStationPanel
            key={active.id}
            farm={active}
            devices={devices[active.id]?.devices}
            devicesError={devices[active.id]?.error}
            zones={shownZones}
            queue={queue}
            scopes={scopesByFarm[active.id] ?? []}
            modules={modulesByFarm[active.id]}
            now={now}
            locale={locale}
            onRefreshDevices={() => setDeviceReload((n) => n + 1)}
            onOpenMap={canAccessMenuItem('Map', accessCtx) ? () => setView('Map') : undefined}
            onDispatched={() => { void loadAll() }}
          />
        ) : (
          <section className="page">
            <EmptyState>{t(locale, 'watch.moduleDisabled')}</EmptyState>
          </section>
        )
      ) : view === 'Actuation' ? (
        active && canAccessMenuItem('Actuation', accessCtx) ? (
          <ActuationPanel key={active.id} farm={active} zones={shownZones} locale={locale} />
        ) : (
          <section className="page">
            <EmptyState>{t(locale, 'actuation.moduleDisabled')}</EmptyState>
          </section>
        )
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
          {shownFarms.filter((f) => modulesByFarm[f.id]?.water_iot === true).map((f) => (
            <div key={f.id} className="mb-6">
              <SectionHeader title={t(locale, 'workspace.devicesHeading', { farm: f.name })} />
              <DevicesPanel
                farmId={f.id}
                {...devices[f.id]}
                now={now}
                locale={locale}
                focusDeviceId={focusDeviceId ?? undefined}
                timeZone={f.timezone}
                onAttachDevice={atLeast(f.role, 'manager') ? (deviceId) => setAttachRequest({ farmId: f.id, deviceId, nonce: Date.now() }) : undefined}
              />
              {atLeast(f.role, 'manager') && (
                <DeviceAdmin
                  farmId={f.id}
                  devices={devices[f.id]?.devices ?? []}
                  zones={zones}
                  locale={locale}
                  onChanged={() => setDeviceReload((n) => n + 1)}
                  attachRequest={attachRequest?.farmId === f.id ? attachRequest : null}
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
          <ZoneList zones={shownZones} selectedId={zone?.id ?? null} onSelect={openZone} locale={locale} staleByZone={staleByZone} />
        </aside>
        <section className="right">
          {!zone ? <EmptyState>{t(locale, 'workspace.selectZone')}</EmptyState> : (
            // its own boundary: loading a tab must not blank the zone list beside it
            <Suspense fallback={<SkeletonLoader rows={5} label={t(locale, 'ui.loading')} />}>
              <ZoneHeader zone={zone} history={history} locale={locale} staleFrom={staleFrom} />
              <div className="mb-4">
                <SegmentedTabs<Tab> label={zone.code} value={tab} onChange={setTab} tabs={[
                  { id: 'Snapshots', label: t(locale, 'workspace.tabSnapshots') },
                  { id: 'Daily input', label: t(locale, 'workspace.tabDailyInput') },
                  { id: 'Alerts', label: t(locale, 'workspace.tabAlerts') },
                ]} />
              </div>

              {tab === 'Daily input' && (
                <DailyInputForm key={zone.id} farmId={zone.farmId} zoneId={zone.id} locale={locale} timeZone={farms.find((f) => f.id === zone.farmId)?.timezone}
                                canRun={atLeast(roleOf(zone.farmId), 'supervisor')} onRun={afterRun} />
              )}

              {tab === 'Alerts' && (
                <AlertsPanel farmId={zone.farmId} zoneId={zone.id} canTrace={canTrace(zone.farmId)} canAct={canAct(zone.farmId)}
                             refreshKey={alertKey} onChanged={() => void loadAll()}
                             onOpenDiagnostic={(kind) => { setFocusDiagnostic(kind); setTab('Snapshots') }}
                             locale={locale} />
              )}

              {tab === 'Snapshots' && <LookAhead farmId={zone.farmId} locale={locale} />}
              {tab === 'Snapshots' && <ZoneNpkCard zone={zone} locale={locale} />}
              {tab === 'Snapshots' && (
                <ZoneLayers zone={zone} orgId={farms.find((f) => f.id === zone.farmId)?.organizationId ?? null}
                  role={roleOf(zone.farmId) ?? 'field_operator'} locale={locale} />
              )}
              {tab === 'Snapshots' && modulesByFarm[zone.farmId]?.crop_plantation === true && (
                <CropCycleSection key={zone.id} farmId={zone.farmId} zoneId={zone.id} role={roleOf(zone.farmId) ?? 'field_operator'}
                  timeZone={farms.find((f) => f.id === zone.farmId)?.timezone ?? 'Asia/Jakarta'} locale={locale}
                  costEnabled={modulesByFarm[zone.farmId]?.ag_business === true} />
              )}
              {tab === 'Snapshots' && <ZoneDiagnosticsCard zone={zone} locale={locale} focusDiagnostic={focusDiagnostic} />}

              {tab === 'Snapshots' && (
                <Snapshots zone={zone} history={history} selected={selected} onSelect={setSelected} lastRun={lastRun} locale={locale}
                  staleFrom={staleFrom} hasOlder={historyHasOlder} onLoadOlder={loadOlderSnapshots} />
              )}
            </Suspense>
          )}
        </section>
      </div>
      )}
      </Suspense>
      </ErrorBoundary>
      <QuickSearch open={searchOpen} farms={farms} zones={zones} modulesByFarm={modulesByFarm} navItems={visibleMenuItems} actions={quickActions} locale={locale} onClose={() => setSearchOpen(false)} onPick={pickSearchHit} />
      {wallboardOpen && (
        <Suspense fallback={null}>
          <WallboardMode
            farmName={active?.name ?? (farms.length === 1 ? farms[0].name : t(locale, 'wallboard.allFarms'))}
            zones={shownZones}
            queue={queue}
            devices={shownDevices}
            alertsUnknown={shownFarms.some((f) => hiddenAlertFarms.includes(f.id))}
            locale={locale}
            onRefresh={() => void loadAll()}
            onClose={() => setWallboardOpen(false)}
          />
        </Suspense>
      )}
      {passportRoute && active && (
        <AssetPassportDrawer
          farmId={active.id}
          assetType={passportRoute.type}
          assetId={passportRoute.id}
          locale={locale}
          onClose={() => {
            setPassportRoute(null)
            if (window.location.hash.startsWith('#/passport/')) {
              window.location.hash = `/${view.toLowerCase()}`
            }
          }}
        />
      )}
      {passportRoute && !active && (
        <Modal
          title={t(locale, 'passport.pickFarmTitle')}
          closeLabel={t(locale, 'ui.close')}
          onClose={() => {
            setPassportRoute(null)
            if (window.location.hash.startsWith('#/passport/')) {
              window.location.hash = `/${view.toLowerCase()}`
            }
          }}
        >
          <p className="muted">{t(locale, 'passport.pickFarmHint')}</p>
          <div className="mt-3 flex flex-wrap gap-2">
            {farms.map((f) => (
              <Button key={f.id} variant="secondary" onClick={() => {
                setFarmChoice(f.id)
                try { localStorage.setItem(FARM_KEY, f.id) } catch { /* ignore */ }
              }}>
                {f.name}
              </Button>
            ))}
          </div>
        </Modal>
      )}
    </AppShell>
    </ToastProvider>
    </PassportAccessContext.Provider>
  )
}
