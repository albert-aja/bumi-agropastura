import { useRef, type PointerEvent } from 'react'
import { t, type Locale } from '../../i18n'
import { Button } from '../ui'

/** A tap or a dot is not a signature: the pointer must have drawn a line of some length. */
export const isSignature = (drawnLength: number) => drawnLength >= 40

/** A drawn signature as a PNG file; `null` while the pad is empty. */
export default function SignaturePad({ locale, onChange }: { locale: Locale; onChange: (png: File | null) => void }) {
  const canvas = useRef<HTMLCanvasElement>(null)
  const drawing = useRef(false)
  const last = useRef<readonly [number, number]>([0, 0])
  const drawn = useRef(0)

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
    last.current = point(e)
    ctx.moveTo(...last.current)
  }
  const move = (e: PointerEvent<HTMLCanvasElement>) => {
    const ctx = drawing.current ? e.currentTarget.getContext('2d') : null
    if (!ctx) return
    const next = point(e)
    drawn.current += Math.hypot(next[0] - last.current[0], next[1] - last.current[1])
    last.current = next
    ctx.lineTo(...next)
    ctx.stroke()
  }
  const end = () => {
    if (!drawing.current) return
    drawing.current = false
    if (!isSignature(drawn.current)) return
    canvas.current?.toBlob((blob) => onChange(blob && new File([blob], 'signature.png', { type: 'image/png' })), 'image/png')
  }
  const clear = () => {
    const el = canvas.current
    el?.getContext('2d')?.clearRect(0, 0, el.width, el.height)
    drawn.current = 0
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
