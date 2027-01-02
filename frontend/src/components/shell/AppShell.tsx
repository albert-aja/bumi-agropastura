import { useEffect, useRef, useState, type ReactNode } from 'react'
import DisplayNameDialog from './DisplayNameDialog'
import { Boxes, Building2, ChevronDown, ChevronRight, Coins, Cpu, Droplets, Factory, Fish, Flame, FlaskConical, Activity, History, Layers, LayoutDashboard, LogOut, Map, Menu, PackageCheck, Pencil, PanelLeftClose, PanelLeftOpen, Radar, Recycle, Scale, Settings2, ShieldAlert, ShoppingBag, SlidersHorizontal, Sprout, Tag, Beef, BellRing, CalendarDays, ClipboardCheck, ClipboardList, GitCompareArrows, BookOpen, Search, ToggleLeft, Users, BadgeCheck, DoorOpen, Zap } from 'lucide-react'
import logoMark from '../../assets/logo-mark.png'
import { t, type Locale } from '../../i18n'
import {
  MENU_GROUP_ORDER,
  MENU_REGISTRY,
  SINGLE_FARM_VIEWS,
  VIEWS,
  type MenuGroupId,
  type MenuGroupView,
  type ViewId,
} from '../../lib/menuRegistry'
import type { Farm, Role } from '../../types/api'
import { cn } from '../ui'
import LangToggle from './LangToggle'
import ThemeToggle from './ThemeToggle'

export { VIEWS }
export type View = ViewId
/** These work on one farm at a time, so they offer no "All farms". */
export const SINGLE_FARM: View[] = [...SINGLE_FARM_VIEWS]

const ICONS = { Dashboard: LayoutDashboard, Alerts: BellRing, Irrigation: Droplets, Crops: Sprout, Work: ClipboardList, Reports: ClipboardCheck, Morning: CalendarDays, Calendar: CalendarDays, Compare: GitCompareArrows, Help: BookOpen, Zones: Droplets, Map, Sensors: Activity, WatchStation: Radar, Actuation: Zap, Devices: Cpu, Inventory: Boxes, Finance: Coins, Commerce: ShoppingBag, Company: Building2, Team: Users, Modules: ToggleLeft, Settings: Settings2, Profiles: Layers, AuditLog: History, Compliance: ShieldAlert, Palm: Sprout, Harvest: Scale, Lots: PackageCheck, PostProd: Factory, Livestock: Beef, Labels: Tag, Setup: SlidersHorizontal, Fertilizer: FlaskConical, Fire: Flame, Aquaculture: Fish, Bioconversion: Recycle, Losses: BadgeCheck, GateLog: DoorOpen }

function fallbackGroups(hidden: View[]): MenuGroupView[] {
  const hiddenSet = new Set(hidden)
  return MENU_GROUP_ORDER
    .map((id) => ({
      id,
      labelKey: `nav.group.${id}`,
      items: MENU_REGISTRY.filter((item) => item.group === id && !hiddenSet.has(item.id)),
    }))
    .filter((group) => group.items.length > 0)
}

export default function AppShell({ view, onView, onSearch, farms, farmId, onFarm, locale, onLocale, email, displayName, onRenamed, role, onSignOut, alertCount, connected, incomplete = false, hidden = [], menuGroups, children }: {
  view: View
  onView: (v: View) => void
  onSearch: () => void
  farms: Farm[]
  /** '' = all farms */
  farmId: string
  onFarm: (id: string) => void
  locale: Locale
  onLocale: (l: Locale) => void
  email: string
  /** shown instead of the email once the server has one */
  displayName?: string | null
  onRenamed?: (name: string) => void
  role: Role | undefined
  onSignOut: () => void
  alertCount: number
  connected: boolean
  /** the server answered, but not everything loaded */
  incomplete?: boolean
  /** views hidden when menuGroups is not provided */
  hidden?: View[]
  /** pre-filtered visible groups from getVisibleMenuGroups(...) */
  menuGroups?: MenuGroupView[]
  children: ReactNode
}) {
  const [collapsed, setCollapsed] = useState(false)
  const [navOpen, setNavOpen] = useState(false)
  const [closedGroups, setClosedGroups] = useState<Partial<Record<MenuGroupId, boolean>>>({})
  const menuBtnRef = useRef<HTMLButtonElement>(null)
  const sidebarRef = useRef<HTMLElement>(null)
  const wasOpenRef = useRef(false)
  const [editingName, setEditingName] = useState(false)
  const who = displayName || email
  const label = (v: View) => t(locale, `nav.${v.toLowerCase()}`)
  const groups = menuGroups ?? fallbackGroups(hidden)

  const toggleGroup = (id: MenuGroupId) => {
    setClosedGroups((cur) => ({ ...cur, [id]: !cur[id] }))
  }

  useEffect(() => {
    if (navOpen) {
      wasOpenRef.current = true
      sidebarRef.current?.querySelector<HTMLButtonElement>('nav button')?.focus()
      const onKey = (e: KeyboardEvent) => {
        if (e.key === 'Escape') setNavOpen(false)
      }
      window.addEventListener('keydown', onKey)
      return () => window.removeEventListener('keydown', onKey)
    } else if (wasOpenRef.current) {
      wasOpenRef.current = false
      menuBtnRef.current?.focus()
    }
  }, [navOpen])

  return (
    <div className={cn('shell', collapsed && 'collapsed', navOpen && 'nav-open')}>
      <div className="nav-backdrop no-print" aria-hidden onClick={() => setNavOpen(false)} />
      <aside id="main-nav" ref={sidebarRef} className="sidebar no-print">
        <div className="sidebar-brand">
          <img src={logoMark} alt="" />
          <div className="sidebar-text">
            <strong>Bumi Agropastura</strong>
            <span>{t(locale, 'ui.subtitle')}</span>
          </div>
        </div>
        <nav>
          {groups.map((group) => {
            const isClosed = !collapsed && Boolean(closedGroups[group.id])
            return (
              <div key={group.id} className="nav-group">
                <button
                  type="button"
                  className="nav-group-toggle sidebar-text"
                  aria-expanded={!isClosed}
                  onClick={() => toggleGroup(group.id)}
                >
                  <span>{t(locale, group.labelKey)}</span>
                  {isClosed ? <ChevronRight size={14} aria-hidden /> : <ChevronDown size={14} aria-hidden />}
                </button>
                {!isClosed && group.items.map((item) => {
                  const Icon = ICONS[item.id]
                  return (
                    <button key={item.id} type="button" className={item.id === view ? 'on' : ''} aria-current={item.id === view ? 'page' : undefined}
                      title={t(locale, item.labelKey)} onClick={() => { setNavOpen(false); onView(item.id) }}>
                      <Icon size={18} aria-hidden />
                      <span className="sidebar-text">{t(locale, item.labelKey)}</span>
                      {item.id === 'Zones' && alertCount > 0 && <span className="nav-count">{alertCount}</span>}
                    </button>
                  )
                })}
              </div>
            )
          })}
        </nav>
        <div className="sidebar-foot">
          <div className="avatar" aria-hidden>{who.charAt(0).toUpperCase()}</div>
          <div className="sidebar-text min-w-0">
            <div className="truncate" title={email}>{who}</div>
            {role && <span className="role-chip">{t(locale, `role.${role}`)}</span>}
          </div>
          {onRenamed && (
            <button type="button" title={t(locale, 'profile.editName')} aria-label={t(locale, 'profile.editName')} onClick={() => setEditingName(true)}>
              <Pencil size={16} aria-hidden />
            </button>
          )}
          <button type="button" title={t(locale, 'nav.signOut')} aria-label={t(locale, 'nav.signOut')} onClick={onSignOut}>
            <LogOut size={16} aria-hidden />
          </button>
        </div>
      </aside>
      <div className="shell-body">
        <header className="topbar no-print">
          <button ref={menuBtnRef} type="button" className="icon-btn menu-btn" aria-expanded={navOpen} aria-controls="main-nav"
            aria-label={t(locale, 'ui.menu')} onClick={() => setNavOpen((o) => !o)}>
            <Menu size={18} aria-hidden />
          </button>
          <button type="button" className="icon-btn collapse-btn" aria-label={t(locale, collapsed ? 'ui.expand' : 'ui.collapse')}
            onClick={() => setCollapsed((c) => !c)}>
            {collapsed ? <PanelLeftOpen size={18} aria-hidden /> : <PanelLeftClose size={18} aria-hidden />}
          </button>
          <h1>{label(view)}</h1>
          <button type="button" className="icon-btn quick-search-trigger" onClick={onSearch} aria-label={t(locale, 'quickSearch.heading')}
            title={t(locale, 'quickSearch.hint')}><Search size={18} aria-hidden /></button>
          {farms.length > 1 && view !== 'Alerts' && (
            <select aria-label={t(locale, 'gis.farm')} value={farmId} onChange={(e) => onFarm(e.target.value)}>
              {!SINGLE_FARM.includes(view) && <option value="">{t(locale, 'ui.allFarms')}</option>}
              {farms.map((f) => <option key={f.id} value={f.id}>{f.name}</option>)}
            </select>
          )}
          <span className="flex-1" />
          <span className={cn('status-dot', (!connected || incomplete) && 'bad')}><span className="status-text">{t(locale, !connected ? 'ui.offline' : incomplete ? 'ui.dataIncomplete' : 'ui.online')}</span></span>
          <ThemeToggle locale={locale} />
          <LangToggle locale={locale} onChange={onLocale} />
        </header>
        <main className="content">{children}</main>
      </div>
      {editingName && onRenamed && (
        <DisplayNameDialog locale={locale} initial={displayName ?? ''} onSaved={onRenamed} onClose={() => setEditingName(false)} />
      )}
    </div>
  )
}
