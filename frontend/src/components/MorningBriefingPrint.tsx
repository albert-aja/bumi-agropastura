import { t, type Locale } from '../i18n'
import { buildBriefing, type MorningBriefingInput } from '../lib/morningBriefing'
import './briefingPrint.css'

function Items({ lines, none }: { lines: string[]; none: string }) {
  return lines.length === 0 ? <p>{none}</p> : <ul>{lines.map((line, i) => <li key={i}>{line}</li>)}</ul>
}

/** The A4 sheet. Hidden on screen; `briefingPrint.css` shows it, alone, on paper. */
export default function MorningBriefingPrint({ input }: { input: MorningBriefingInput }) {
  const locale: Locale = input.locale
  const model = buildBriefing(input)
  const none = t(locale, 'briefing.none')
  return (
    <div className="briefing-print tabular-nums">
      <div className="briefing-print-head">
        <h1>{t(locale, 'briefing.title')}</h1>
        <p><strong>{model.farmLabel}</strong> · {model.date}</p>
        <p>{model.summary.join(' · ')}</p>
      </div>
      <section>
        <h2>{model.alerts.heading}</h2>
        {model.alerts.note && <p>{model.alerts.note}</p>}
        {model.alerts.groups.map((group) => (
          <div key={group.severity} className="briefing-print-group">
            <h3>{group.label} ({group.count})</h3>
            <Items lines={group.lines} none={none} />
          </div>
        ))}
      </section>
      {model.sections.map((section) => (
        <section key={section.id}>
          <h2>{section.heading}</h2>
          <Items lines={section.lines} none={none} />
        </section>
      ))}
      <footer>{t(locale, 'briefing.footer')}</footer>
    </div>
  )
}
