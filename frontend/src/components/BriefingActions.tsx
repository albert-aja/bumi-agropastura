import { useEffect, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import { Check, MessageSquareShare, Printer } from 'lucide-react'
import { t, type Locale } from '../i18n'
import { loadBriefingExtras, UNLOADED_EXTRAS, type BriefingAccess, type BriefingExtras } from '../lib/briefingData'
import { farmLocalDate } from '../lib/dates'
import { formatMorningBriefing, type MorningBriefingInput } from '../lib/morningBriefing'
import type { DeviceHealth, Farm, ZoneSummary } from '../types/api'
import type { QueueItem } from './ActionQueue'
import MorningBriefingPrint from './MorningBriefingPrint'
import { Button, useToast } from './ui'

async function copyToClipboard(text: string): Promise<boolean> {
  if (typeof navigator !== 'undefined' && navigator.clipboard?.writeText) {
    try {
      await navigator.clipboard.writeText(text)
      return true
    } catch {
      // fall through to textarea fallback
    }
  }
  if (typeof document === 'undefined') return false
  const area = document.createElement('textarea')
  area.value = text
  area.setAttribute('readonly', '')
  area.style.position = 'fixed'
  area.style.opacity = '0'
  document.body.appendChild(area)
  area.select()
  let ok = false
  try {
    ok = document.execCommand('copy')
  } finally {
    document.body.removeChild(area)
  }
  return ok
}

export interface BriefingSource extends BriefingAccess {
  farms: Farm[]
  zones: ZoneSummary[]
  queue: QueueItem[]
  devices: DeviceHealth[] | null
  alertsUnknown?: boolean
  locale: Locale
  /** bump to fetch the sections again, e.g. after a handover is logged on this page */
  revision?: number
}

/** "Copy for WhatsApp" and "Print A4", shared by Today and Morning round. */
export default function BriefingActions({ farms, zones, queue, devices, alertsUnknown = false, locale, modulesByFarm, scopesByFarm, revision = 0 }: BriefingSource) {
  const toastApi = useToast()
  const [copied, setCopied] = useState(false)
  const [printing, setPrinting] = useState(false)
  const [loading, setLoading] = useState(false)
  const [loaded, setLoaded] = useState<{ key: string; revision: number; extras: BriefingExtras } | null>(null)
  const timerRef = useRef<ReturnType<typeof setTimeout> | null>(null)
  const key = farms.map((f) => f.id).join(',')
  // another farm's sections or stale revision are never reused
  const current = loaded?.key === key && loaded?.revision === revision ? loaded.extras : null

  useEffect(() => () => {
    if (timerRef.current) clearTimeout(timerRef.current)
  }, [])

  const ensureExtras = async (): Promise<BriefingExtras> => {
    if (current) return current
    setLoading(true)
    try {
      const extras = await loadBriefingExtras(farms, zones, { modulesByFarm, scopesByFarm })
      setLoaded({ key, revision, extras })
      return extras
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    if (!printing) return
    const done = () => setPrinting(false)
    window.addEventListener('afterprint', done)
    document.body.classList.add('printing-briefing')
    window.print()
    return () => {
      window.removeEventListener('afterprint', done)
      document.body.classList.remove('printing-briefing')
    }
  }, [printing])

  const input = (extras: BriefingExtras = current ?? UNLOADED_EXTRAS): MorningBriefingInput => ({
    farmName: farms.map((f) => f.name).filter(Boolean).join(', '),
    date: farmLocalDate(farms[0]?.timezone || Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC'),
    locale,
    zones,
    queue,
    devices,
    alertsUnknown,
    ...extras,
  })

  const handleCopy = async () => {
    if (loading) return
    const extras = await ensureExtras()
    const ok = await copyToClipboard(formatMorningBriefing(input(extras)))
    if (ok) {
      setCopied(true)
      toastApi.success(t(locale, 'briefing.copied'))
      if (timerRef.current) clearTimeout(timerRef.current)
      timerRef.current = setTimeout(() => setCopied(false), 2500)
    } else {
      toastApi.error(t(locale, 'briefing.copyFailed'))
    }
  }

  const handlePrint = async () => {
    if (loading) return
    await ensureExtras()
    setPrinting(true)
  }

  return (
    <>
      <Button icon={copied ? Check : MessageSquareShare} disabled={loading} onClick={() => void handleCopy()}>
        {t(locale, copied ? 'briefing.copied' : 'briefing.copy')}
      </Button>
      <Button icon={Printer} disabled={loading} onClick={() => void handlePrint()}>
        {t(locale, 'briefing.print')}
      </Button>
      {printing && createPortal(<>
        <style>{'@page { size: A4 portrait; margin: 12mm; }'}</style>
        <MorningBriefingPrint input={input()} />
      </>, document.body)}
    </>
  )
}
