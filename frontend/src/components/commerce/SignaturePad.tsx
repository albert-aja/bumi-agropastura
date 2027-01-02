import { useRef, type PointerEvent } from 'react'
import { t, type Locale } from '../../i18n'
import { Button } from '../ui'

/** A drawn signature as a PNG file; `null` while the pad is empty. */
export default function SignaturePad({ locale, onChange }: { locale: Locale; onChange: (png: File | null) => void }) {
  const canvas = useRef<HTMLCanvasElement>(null)
  const drawing = useRef(false)

  const point = (e: PointerEvent<HTMLCanvasElement>) => {
    const el = e.currentTarget
    const box = el.getBoundingClientRect()
    return [((e.clientX - box.left) * el.width) / box.width, ((e.clientY - box.top) * el.height) / box.height] as const
  }
  const start = (e: PointerEvent<HTMLCanvasElement>) => {
    const ctx = e.currentTarget.getContext('2d')
    if (!ctx) return
    e.currentTarget.setPointerCapture(e.pointerId)
    drawing.current = true
    ctx.lineWidth = 2
    ctx.lineCap = 'round'
    ctx.beginPath()
    ctx.moveTo(...point(e))
  }
  const move = (e: PointerEvent<HTMLCanvasElement>) => {
    const ctx = drawing.current ? e.currentTarget.getContext('2d') : null
    if (!ctx) return
    ctx.lineTo(...point(e))
    ctx.stroke()
  }
  const end = () => {
    if (!drawing.current) return
    drawing.current = false
    canvas.current?.toBlob((blob) => onChange(blob && new File([blob], 'signature.png', { type: 'image/png' })), 'image/png')
  }
  const clear = () => {
    const el = canvas.current
    el?.getContext('2d')?.clearRect(0, 0, el.width, el.height)
    onChange(null)
  }

  return (
    <div className="signature-pad">
      <canvas ref={canvas} width={480} height={160} aria-label={t(locale, 'dsp.signature')}
        onPointerDown={start} onPointerMove={move} onPointerUp={end} onPointerCancel={end} />
      <Button type="button" variant="secondary" onClick={clear}>{t(locale, 'dsp.clear')}</Button>
    </div>
  )
}
