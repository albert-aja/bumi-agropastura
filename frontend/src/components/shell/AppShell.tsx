import { useEffect, useRef, useState, type ReactNode } from 'react'
import { Boxes, Building2, Coins, Cpu, Droplets, Factory, Fish, Flame, FlaskConical, Activity, LayoutDashboard, LogOut, Map, Menu, PackageCheck, PanelLeftClose, PanelLeftOpen, Scale, ShoppingBag, SlidersHorizontal, Sprout, Tag, Beef, BellRing, CalendarDays, ClipboardCheck, ClipboardList, GitCompareArrows, BookOpen, Search } from 'lucide-react'
import logoMark from '../../assets/logo-mark.png'
import { t, type Locale } from '../../i18n'
import type { Farm, Role } from '../../types/api'
import { cn } from '../ui'
import LangToggle from './LangToggle'
import ThemeToggle from './ThemeToggle'

export const VIEWS = ['Dashboard', 'Alerts', 'Irrigation', 'Crops', 'Work', 'Reports', 'Morning', 'Compare', 'Help', 'Zones', 'Map', 'Sensors', 'Devices', 'Inventory', 'Finance', 'Commerce', 'Company', 'Palm', 'Harvest', 'Lots', 'PostProd', 'Livestock', 'Labels', 'Setup', 'Fertilizer', 'Fire', 'Aquaculture'] as const
export type View = (typeof VIEWS)[number]
/** These work on one farm at a time, so they offer no "All farms". */
export const SINGLE_FARM: View[] = ['Irrigation', 'Crops', 'Work', 'Reports', 'Morning', 'Compare', 'Map', 'Inventory', 'Finance', 'Commerce', 'Company', 'Palm', 'Harvest', 'Lots', 'PostProd', 'Livestock', 'Labels', 'Setup', 'Fertilizer', 'Fire', 'Aquaculture']

const ICONS = { Dashboard: LayoutDashboard, Alerts: BellRing, Irrigation: Droplets, Crops: Sprout, Work: ClipboardList, Reports: ClipboardCheck, Morning: CalendarDays, Compare: GitCompareArrows, Help: BookOpen, Zones: Droplets, Map, Sensors: Activity, Devices: Cpu, Inventory: Boxes, Finance: Coins, Commerce: ShoppingBag, Company: Building2, Palm: Sprout, Harvest: Scale, Lots: PackageCheck, PostProd: Factory, Livestock: Beef, Labels: Tag, Setup: SlidersHorizontal, Fertilizer: FlaskConical, Fire: Flame, Aquaculture: Fish }

export default function AppShell({ view, onView, onSearch, farms, farmId, onFarm, locale, onLocale, email, role, onSignOut, alertCount, connected, hidden = [], children }: {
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
  role: Role | undefined
  onSignOut: () => void
  alertCount: number
  connected: boolean
  /** views whose module the farm's organization has switched off */
  hidden?: View[]
  children: ReactNode
}) {
  const [collapsed, setCollapsed] = useState(false)
  const [navOpen, setNavOpen] = useState(false)
  const menuBtnRef = useRef<HTMLButtonElement>(null)
  const sidebarRef = useRef<HTMLElement>(null)
  const wasOpenRef = useRef(false)
  const label = (v: View) => t(locale, `nav.${v.toLowerCase()}`)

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
          {VIEWS.filter((v) => !hidden.includes(v)).map((v) => {
            const Icon = ICONS[v]
            return (
              <button key={v} type="button" className={v === view ? 'on' : ''} aria-current={v === view ? 'page' : undefined}
                title={label(v)} onClick={() => { setNavOpen(false); onView(v) }}>
                <Icon size={18} aria-hidden />
                <span className="sidebar-text">{label(v)}</span>
                {v === 'Zones' && alertCount > 0 && <span className="nav-count">{alertCount}</span>}
              </button>
            )
          })}
        </nav>
        <div className="sidebar-foot">
          <div className="avatar" aria-hidden>{email.charAt(0).toUpperCase()}</div>
          <div className="sidebar-text min-w-0">
            <div className="truncate" title={email}>{email}</div>
            {role && <span className="role-chip">{t(locale, `role.${role}`)}</span>}
          </div>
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
          <span className={cn('status-dot', !connected && 'bad')}><span className="status-text">{t(locale, connected ? 'ui.online' : 'ui.offline')}</span></span>
          <ThemeToggle locale={locale} />
          <LangToggle locale={locale} onChange={onLocale} />
        </header>
        <main className="content">{children}</main>
      </div>
    </div>
  )
}
