import { CardTable } from '../ui'
import React, { useState } from 'react'
import { api } from '../../api/client'
import { t as tr, type Locale } from '../../i18n'
import { farmTodayIso } from '../../lib/farmDate'
import { ui } from '../../theme/colors'
import type { PeatWaterTableLog } from '../../types/api'

export interface PeatBlockOption {
  id: string
  code: string
}

export interface PeatWaterTableCardProps {
  farmId: string
  timeZone?: string
  locale?: Locale
  blocks: PeatBlockOption[]
  selectedBlockId: string
  onSelectBlock: (blockId: string) => void
  logs: PeatWaterTableLog[]
  onRecorded?: () => void
}

export function PeatWaterTableCard({
  farmId,
  timeZone,
  locale = 'en',
  blocks,
  selectedBlockId,
  onSelectBlock,
  logs,
  onRecorded,
}: PeatWaterTableCardProps) {
  const t = (key: string) => tr(locale, key)
  const [measuredOn, setMeasuredOn] = useState(() => farmTodayIso(timeZone))
  const [depthCm, setDepthCm] = useState('')
  const [piezometerCode, setPiezometerCode] = useState('')
  const [notes, setNotes] = useState('')
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function submit(e: React.FormEvent) {
    e.preventDefault()
    if (!selectedBlockId || depthCm === '') return
    setSaving(true)
    setError(null)
    try {
      await api.recordPeatWaterTable(farmId, selectedBlockId, {
        measuredOn,
        waterTableDepthCm: Number(depthCm),
        piezometerCode: piezometerCode.trim() || null,
        notes: notes.trim() || null,
      })
      setDepthCm('')
      setPiezometerCode('')
      setNotes('')
      onRecorded?.()
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err))
    } finally {
      setSaving(false)
    }
  }

  return (
    <section
      style={{
        background: ui.card,
        border: `1px solid ${ui.line}`,
        borderRadius: 10,
        padding: 16,
        marginTop: 16,
      }}
    >
      <div style={{ marginBottom: 10 }}>
        <h3 style={{ margin: 0, fontSize: '0.9375rem', color: ui.ink }}>{t('peat.title')}</h3>
        <p style={{ margin: '4px 0 0', fontSize: '0.75rem', color: ui.muted }}>{t('peat.subtitle')}</p>
      </div>

      <form
        onSubmit={submit}
        style={{ display: 'flex', flexWrap: 'wrap', gap: 8, alignItems: 'flex-end', marginBottom: 12 }}
      >
        <label style={{ display: 'grid', gap: 4, fontSize: '0.75rem', color: ui.secondary }}>
          {t('peat.selectBlock')}
          <select
            value={selectedBlockId}
            onChange={e => onSelectBlock(e.target.value)}
            style={{ border: `1px solid ${ui.lineStrong}`, borderRadius: 6, padding: '6px 8px', background: ui.card, color: ui.ink }}
          >
            {blocks.map(b => (
              <option key={b.id} value={b.id}>{b.code}</option>
            ))}
          </select>
        </label>
        <label style={{ display: 'grid', gap: 4, fontSize: '0.75rem', color: ui.secondary }}>
          {t('peat.measuredOn')}
          <input
            required
            type="date"
            value={measuredOn}
            onChange={e => setMeasuredOn(e.target.value)}
            style={{ border: `1px solid ${ui.lineStrong}`, borderRadius: 6, padding: '6px 8px', background: ui.card, color: ui.ink }}
          />
        </label>
        <label style={{ display: 'grid', gap: 4, fontSize: '0.75rem', color: ui.secondary }}>
          {t('peat.depthCm')}
          <input
            required
            type="number"
            min="0"
            max="500"
            step="0.1"
            value={depthCm}
            onChange={e => setDepthCm(e.target.value)}
            style={{ border: `1px solid ${ui.lineStrong}`, borderRadius: 6, padding: '6px 8px', width: 120, background: ui.card, color: ui.ink }}
          />
        </label>
        <label style={{ display: 'grid', gap: 4, fontSize: '0.75rem', color: ui.secondary }}>
          {t('peat.piezometerCode')}
          <input
            value={piezometerCode}
            onChange={e => setPiezometerCode(e.target.value)}
            style={{ border: `1px solid ${ui.lineStrong}`, borderRadius: 6, padding: '6px 8px', width: 130, background: ui.card, color: ui.ink }}
          />
        </label>
        <label style={{ display: 'grid', gap: 4, fontSize: '0.75rem', color: ui.secondary }}>
          {t('peat.notes')}
          <input
            value={notes}
            onChange={e => setNotes(e.target.value)}
            style={{ border: `1px solid ${ui.lineStrong}`, borderRadius: 6, padding: '6px 8px', background: ui.card, color: ui.ink }}
          />
        </label>
        <button
          type="submit"
          disabled={saving || !selectedBlockId}
          style={{
            background: ui.brand,
            color: ui.onBrand,
            border: 'none',
            borderRadius: 6,
            padding: '7px 14px',
            fontSize: '0.75rem',
            fontWeight: 600,
            cursor: saving ? 'default' : 'pointer',
          }}
        >
          {saving ? t('harvestEnh.saving') : t('peat.record')}
        </button>
      </form>

      {error && (
        <div style={{ color: ui.bad, fontSize: '0.75rem', marginBottom: 8 }}>{error}</div>
      )}

      {logs.length === 0 ? (
        <p style={{ margin: 0, fontSize: '0.8125rem', color: ui.muted }}>{t('peat.empty')}</p>
      ) : (
        <div style={{ overflowX: 'auto' }}>
          <CardTable style={{ width: '100%', borderCollapse: 'collapse', fontSize: '0.8125rem' }}>
            <thead>
              <tr style={{ borderBottom: `1px solid ${ui.line}`, color: ui.secondary, textAlign: 'left' }}>
                <th style={{ padding: '6px 8px' }}>{t('peat.measuredOn')}</th>
                <th style={{ padding: '6px 8px' }}>{t('peat.depthCm')}</th>
                <th style={{ padding: '6px 8px' }}>{t('peat.piezometerCode')}</th>
                <th style={{ padding: '6px 8px' }}>{t('peat.thresholdLabel')}</th>
                <th style={{ padding: '6px 8px' }}>{t('harvestEnh.colStatus')}</th>
              </tr>
            </thead>
            <tbody>
              {logs.map(row => (
                <tr key={row.id} style={{ borderBottom: `1px solid ${ui.line}`, color: ui.ink }}>
                  <td style={{ padding: '8px' }}>{row.measuredOn}</td>
                  <td style={{ padding: '8px', fontWeight: 600 }}>{`${row.waterTableDepthCm} cm`}</td>
                  <td style={{ padding: '8px' }}>{row.piezometerCode ?? '—'}</td>
                  <td style={{ padding: '8px' }}>{`${row.advisoryThresholdCm} cm`}</td>
                  <td style={{ padding: '8px' }}>
                    <span
                      style={{
                        display: 'inline-block',
                        padding: '2px 8px',
                        borderRadius: 999,
                        fontSize: '0.75rem',
                        fontWeight: 600,
                        background: row.advisoryExceeded ? ui.warnSoft : ui.okSoft,
                        color: row.advisoryExceeded ? ui.warn : ui.ok,
                      }}
                    >
                      {row.advisoryExceeded ? t('peat.advisoryWarn') : t('peat.advisoryOk')}
                    </span>
                  </td>
                </tr>
              ))}
            </tbody>
          </CardTable>
        </div>
      )}
    </section>
  )
}
