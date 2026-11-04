import { Tooltip } from 'antd'
import { money, num } from '../lib/format.js'

// Checked with the data-viz palette validator against the card surface; values always carry a text label too.
export const SERIES = ['#06622f', '#019a4c', '#57cf8f']

const millions = (v) => num(Number(v) / 1e6, 1)

function niceMax(v) {
  if (v <= 0) return 1e6
  const e = 10 ** Math.floor(Math.log10(v))
  const m = v / e
  return (m <= 1 ? 1 : m <= 2 ? 2 : m <= 5 ? 5 : 10) * e
}

/** Paired columns per month on one axis. months: [{ label, values: [a, b] }], names: the series names. */
export function MonthlyBars({ months, names }) {
  const max = niceMax(Math.max(0, ...months.flatMap((m) => m.values)))
  return (
    <>
      <div className="legend">{names.map((n, i) => <span key={n}><i style={{ background: SERIES[i] }} />{n}</span>)}</div>
      <div className="bar-chart" role="img" aria-label={months.map((m) => `${m.label}: ${names.map((n, i) => `${n} ${money(m.values[i])} ریال`).join('، ')}`).join(' | ')}>
        {[1, 0.75, 0.5, 0.25, 0].map((f) => <div key={f} className="grid-line" style={{ top: `${(1 - f) * 100}%` }}><span>{millions(max * f)}</span></div>)}
        <div className="bar-cols">
          {months.map((m) => (
            <Tooltip key={m.label} title={<>{m.label}{names.map((n, i) => <div key={n}>{n}: {money(m.values[i])} ریال</div>)}</>}>
              <div className="bar-col">
                {m.values.map((v, i) => <div key={names[i]} className="bar" style={{ height: `${(v / max) * 100}%`, background: SERIES[i] }} />)}
              </div>
            </Tooltip>
          ))}
        </div>
      </div>
      <div className="bar-labels">{months.map((m) => <span key={m.label}>{m.label}</span>)}</div>
    </>
  )
}

/** Share of a whole. items: [{ label, value }]; negative values count as zero in the ring but keep their real number in the list. */
export function Donut({ items, centerSub }) {
  const size = 176
  const r = 68
  const c = 2 * Math.PI * r
  const total = items.reduce((s, i) => s + Math.max(0, Number(i.value)), 0)
  let used = 0
  return (
    <>
      <svg className="donut" width={size} height={size} viewBox={`0 0 ${size} ${size}`} role="img" aria-label={items.map((i) => `${i.label} ${money(i.value)} ریال`).join('، ')}>
        <circle cx={size / 2} cy={size / 2} r={r} fill="none" stroke="#dfeae4" strokeWidth="24" />
        {total > 0 && items.map((item, i) => {
          const len = (Math.max(0, Number(item.value)) / total) * c
          const offset = used
          used += len
          if (len === 0) return null
          return (
            <Tooltip key={item.label} title={`${item.label}: ${money(item.value)} ریال`}>
              <circle cx={size / 2} cy={size / 2} r={r} fill="none" stroke={SERIES[i]} strokeWidth="24"
                strokeDasharray={`${Math.max(len - 2, 1)} ${c}`} strokeDashoffset={-offset} transform={`rotate(-90 ${size / 2} ${size / 2})`} />
            </Tooltip>
          )
        })}
        <text x="50%" y="48%" textAnchor="middle" className="donut-center">{millions(total)}</text>
        <text x="50%" y="59%" textAnchor="middle" className="donut-center-sub">{centerSub}</text>
      </svg>
      {items.map((item, i) => (
        <div key={item.label} className="donut-row">
          <span><i style={{ background: SERIES[i] }} />{item.label}</span>
          <b>{total > 0 ? `${num((Math.max(0, Number(item.value)) / total) * 100, 0)}٪` : '—'}</b>
        </div>
      ))}
    </>
  )
}

/** Amounts on one scale, each with its own label and value. items: [{ label, value, color }]. */
export function Meters({ items }) {
  const max = Math.max(1, ...items.map((i) => Number(i.value)))
  return items.map((i) => (
    <div key={i.label} className="meter">
      <div className="meter-head"><span>{i.label}</span><b>{money(i.value)}</b></div>
      <div className="meter-track"><div style={{ width: `${(Math.max(0, Number(i.value)) / max) * 100}%`, background: i.color }} /></div>
    </div>
  ))
}
