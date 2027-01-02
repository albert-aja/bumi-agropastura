import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { formatEnumLabel } from '../lib/format'
import { fmtNum } from '../lib/locale'
import type { AttachmentHistory, DeviceHealth, PaddockAlert } from '../types/api'
import { BatteryDischargeChart } from './diagnostics/DiagnosticCharts'
import { Badge, EmptyState, Notice, SkeletonLoader, SlideOverDrawer, TableCard } from './ui'

function formatDateTime(iso: string | null, locale: Locale): string {
  if (!iso) return '—'
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return '—'
  return d.toLocaleString(locale === 'id' ? 'id-ID' : 'en-GB', {
    dateStyle: 'medium',
    timeStyle: 'short',
  })
}

export default function DeviceDetailDrawer({
  farmId,
  device,
  locale,
  onClose,
}: {
  farmId: string
  device: DeviceHealth
  locale: Locale
  onClose: () => void
}) {
  const [attachments, setAttachments] = useState<AttachmentHistory[] | null>(null)
  const [attErr, setAttErr] = useState('')
  const [paddockAlerts, setPaddockAlerts] = useState<PaddockAlert[] | null>(null)
  const [padErr, setPadErr] = useState('')
  const isCollar = device.typeCode === 'ANIMAL_COLLAR'

  useEffect(() => {
    let active = true
    setAttachments(null)
    setAttErr('')
    api.deviceAttachments(farmId, device.id)
      .then((rows) => { if (active) setAttachments(rows) })
      .catch((e: unknown) => { if (active) setAttErr(e instanceof Error ? e.message : String(e)) })
    return () => { active = false }
  }, [farmId, device.id])

  useEffect(() => {
    if (!isCollar) return
    let active = true
    setPaddockAlerts(null)
    setPadErr('')
    api.paddockAlerts(farmId, device.id)
      .then((rows) => { if (active) setPaddockAlerts(rows) })
      .catch((e: unknown) => { if (active) setPadErr(e instanceof Error ? e.message : String(e)) })
    return () => { active = false }
  }, [farmId, device.id, isCollar])

  return (
    <SlideOverDrawer
      title={`${device.serial} · ${formatEnumLabel(device.typeCode, locale)}`}
      closeLabel={t(locale, 'ui.cancel')}
      onClose={onClose}
    >
      <div className="space-y-5">
        <div className="flex flex-wrap items-center gap-2 text-xs">
          {device.batteryServiceDue && <Badge tone="CRITICAL">{t(locale, 'devices.serviceDue')}</Badge>}
          {device.stale && <Badge tone="WARNING">{t(locale, 'devices.stale')}</Badge>}
          {device.simulated && <Badge>{t(locale, 'devices.simulated')}</Badge>}
          <span className="muted tabular-nums">
            {t(locale, 'devices.colLastSeen')}: {formatDateTime(device.lastSeenAt, locale)}
          </span>
          <span className="muted tabular-nums">
            {t(locale, 'devices.colBattery')}:{' '}
            {device.lastBatteryV != null && Number.isFinite(device.lastBatteryV)
              ? `${fmtNum(device.lastBatteryV, locale)} V`
              : '—'}
          </span>
        </div>

        <section className="rounded border p-3 text-xs space-y-1" style={{ borderColor: 'var(--c-line)' }}>
          <div className="font-semibold">{t(locale, 'devices.pinHeading')}</div>
          {device.attachment?.installLat != null && device.attachment?.installLon != null ? (
            <>
              <div className="tabular-nums">
                {device.attachment.installLat.toFixed(6)}, {device.attachment.installLon.toFixed(6)}
                {' · '}
                <a
                  href={`https://www.google.com/maps?q=${device.attachment.installLat},${device.attachment.installLon}`}
                  target="_blank"
                  rel="noreferrer"
                  className="underline"
                >
                  {t(locale, 'devices.openInMaps')}
                </a>
              </div>
              <div className="muted">{device.attachment.landmarkNote ?? '—'}</div>
            </>
          ) : (
            <div className="muted">{t(locale, 'devices.pinMissing')}</div>
          )}
        </section>

        <details open className="rounded border border-[var(--c-line)] p-3">
          <summary className="cursor-pointer font-semibold text-sm">
            {t(locale, 'diagChart.batteryTitle')}
          </summary>
          <div className="mt-3">
            <BatteryDischargeChart
              series={device.batterySeries}
              vMin={device.batteryVMin}
              runwayDays={device.batteryRunwayDays}
              slopeVPerDay={device.batterySlopeVPerDay}
              batteryCurrent={device.batteryCurrent}
              locale={locale}
            />
          </div>
        </details>

        <section className="space-y-2">
          <h4 className="m-0 text-sm font-semibold">{t(locale, 'devices.attachmentHistory')}</h4>
          {attErr && <Notice tone="error">{attErr}</Notice>}
          {attachments === null && !attErr ? (
            <SkeletonLoader rows={2} label={t(locale, 'ui.loading')} />
          ) : attachments && attachments.length === 0 ? (
            <EmptyState>{t(locale, 'devices.attachmentHistoryEmpty')}</EmptyState>
          ) : attachments && (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'devices.colTarget')}</th>
                  <th>{t(locale, 'devices.colMeterRole')}</th>
                  <th>{t(locale, 'devices.colFrom')}</th>
                  <th>{t(locale, 'devices.colTo')}</th>
                  <th>{t(locale, 'devices.colPin')}</th>
                  <th>{t(locale, 'devices.colStatus')}</th>
                </tr>
              </thead>
              <tbody>
                {attachments.map((row) => (
                  <tr key={row.id}>
                    <td>
                      <div className="font-medium">{row.targetName ?? '—'}</div>
                      <div className="muted text-xs">{formatEnumLabel(row.targetType, locale)}</div>
                    </td>
                    <td>{row.meterRole ? row.meterRole.replace(/_/g, ' ') : '—'}</td>
                    <td className="tabular-nums">{formatDateTime(row.attachedFrom, locale)}</td>
                    <td className="tabular-nums">
                      {row.status === 'active' ? t(locale, 'devices.attStatus.active') : formatDateTime(row.attachedTo, locale)}
                    </td>
                    <td className="tabular-nums text-xs">
                      {row.installLat != null && row.installLon != null ? (
                        <div>
                          <div>{row.installLat.toFixed(5)}, {row.installLon.toFixed(5)}</div>
                          {row.landmarkNote && <div className="muted">{row.landmarkNote}</div>}
                        </div>
                      ) : '—'}
                    </td>
                    <td>
                      <Badge tone={row.status === 'active' ? 'OK' : row.status === 'cancelled' ? 'WARNING' : 'nodata'}>
                        {t(locale, `devices.attStatus.${row.status}`)}
                      </Badge>
                    </td>
                  </tr>
                ))}
              </tbody>
            </TableCard>
          )}
        </section>

        {isCollar && (
          <section className="space-y-2">
            <h4 className="m-0 text-sm font-semibold">{t(locale, 'devices.paddockExitHistory')}</h4>
            {padErr && <Notice tone="error">{padErr}</Notice>}
            {paddockAlerts === null && !padErr ? (
              <SkeletonLoader rows={2} label={t(locale, 'ui.loading')} />
            ) : paddockAlerts && paddockAlerts.length === 0 ? (
              <EmptyState>{t(locale, 'devices.paddockExitEmpty')}</EmptyState>
            ) : paddockAlerts && (
              <TableCard>
                <thead>
                  <tr>
                    <th>{t(locale, 'devices.colTarget')}</th>
                    <th>{t(locale, 'devices.colOpenedAt')}</th>
                    <th>{t(locale, 'devices.colResolvedAt')}</th>
                    <th>{t(locale, 'devices.colResolution')}</th>
                  </tr>
                </thead>
                <tbody>
                  {paddockAlerts.map((a) => (
                    <tr key={a.id}>
                      <td>
                        <div className="font-medium">{a.animalTag ?? '—'}</div>
                        <div className="muted text-xs">{a.paddockName ?? '—'}</div>
                      </td>
                      <td className="tabular-nums">{formatDateTime(a.openedAt, locale)}</td>
                      <td className="tabular-nums">{a.status === 'RESOLVED' ? formatDateTime(a.resolvedAt, locale) : '—'}</td>
                      <td>
                        {a.status !== 'RESOLVED' ? (
                          <Badge tone="WARNING">{formatEnumLabel(a.status, locale)}</Badge>
                        ) : (
                          <div className="space-y-1">
                            <Badge tone="OK">
                              {t(locale, a.autoResolved ? 'devices.resolutionAuto' : 'devices.resolutionManual')}
                            </Badge>
                            {a.resolutionReason && <div className="muted text-xs">{a.resolutionReason}</div>}
                          </div>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </TableCard>
            )}
          </section>
        )}
      </div>
    </SlideOverDrawer>
  )
}
