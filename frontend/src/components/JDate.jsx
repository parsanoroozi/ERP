import { useEffect, useState } from 'react'
import { Button, Input, Popover, Select } from 'antd'
import { CalendarOutlined, LeftOutlined, RightOutlined } from '@ant-design/icons'
import { jalaaliMonthLength, toGregorian, toJalaali } from 'jalaali-js'
import { MONTHS, faDigits, fromJ, toJ, todayIso } from '../lib/format.js'

const DOW = ['ش', 'ی', 'د', 'س', 'چ', 'پ', 'ج']
const pad = (n) => String(n).padStart(2, '0')
const isoOf = (jy, jm, jd) => { const g = toGregorian(jy, jm, jd); return `${g.gy}-${pad(g.gm)}-${pad(g.gd)}` }
const parts = (iso) => { const [y, m, d] = iso.slice(0, 10).split('-').map(Number); return toJalaali(y, m, d) }

function Calendar({ value, onPick }) {
  const start = parts(value || todayIso())
  const [view, setView] = useState({ jy: start.jy, jm: start.jm })
  const today = todayIso()
  const currentYear = parts(today).jy
  const firstYear = Math.min(currentYear - 120, view.jy)
  const lastYear = Math.max(currentYear + 20, view.jy)
  const years = Array.from({ length: lastYear - firstYear + 1 }, (_, i) => {
    const year = lastYear - i
    return { value: year, label: faDigits(year) }
  })
  const len = jalaaliMonthLength(view.jy, view.jm)
  const g = toGregorian(view.jy, view.jm, 1)
  const offset = (new Date(g.gy, g.gm - 1, g.gd).getDay() + 1) % 7
  const shift = (d) => setView(({ jy, jm }) => {
    let m = jm + d, y = jy
    if (m < 1) { m = 12; y-- }
    if (m > 12) { m = 1; y++ }
    return { jy: y, jm: m }
  })
  return (
    <div className="j-cal">
      <div className="head">
        <Button size="small" type="text" icon={<RightOutlined />} aria-label="ماه قبل" onClick={() => shift(-1)} />
        <span>{MONTHS[view.jm - 1]}</span>
        <Select size="small" aria-label="انتخاب سال" value={view.jy} options={years} showSearch
          style={{ width: 90 }} popupMatchSelectWidth={110}
          filterOption={(input, option) => String(option.value).includes(input) || option.label.includes(faDigits(input))}
          onChange={(jy) => setView((previous) => ({ ...previous, jy }))} />
        <Button size="small" type="text" icon={<LeftOutlined />} aria-label="ماه بعد" onClick={() => shift(1)} />
      </div>
      <div className="grid">
        {DOW.map((d) => <div className="dow" key={d}>{d}</div>)}
        {Array.from({ length: offset }, (_, i) => <div key={`e${i}`} />)}
        {Array.from({ length: len }, (_, i) => {
          const iso = isoOf(view.jy, view.jm, i + 1)
          const fri = (offset + i) % 7 === 6
          return (
            <div key={iso} role="button" tabIndex={0} className={`day${iso === value ? ' sel' : ''}${iso === today ? ' today' : ''}${fri ? ' fri' : ''}`}
              onClick={() => onPick(iso)} onKeyDown={(e) => e.key === 'Enter' && onPick(iso)}>
              {faDigits(i + 1)}
            </div>
          )
        })}
      </div>
    </div>
  )
}

/** Jalali date field. The form value stays an ISO date; the user sees and types Jalali. */
export default function JDate({ value, onChange, placeholder = '۱۴۰۵/۰۱/۰۱', style, disabled, id }) {
  const [text, setText] = useState(value ? toJ(value) : '')
  const [open, setOpen] = useState(false)
  const [bad, setBad] = useState(false)
  useEffect(() => { setText(value ? toJ(value) : ''); setBad(false) }, [value])
  const commit = () => {
    if (!text.trim()) { setBad(false); onChange?.(null); return }
    const iso = fromJ(text)
    setBad(!iso)
    if (iso) onChange?.(iso)
  }
  return (
    <Input id={id} style={{ width: 150, ...style }} value={faDigits(text)} disabled={disabled} placeholder={placeholder} status={bad ? 'error' : undefined} dir="ltr"
      onChange={(e) => setText(e.target.value)} onBlur={commit} onPressEnter={commit}
      suffix={
        <Popover trigger="click" open={open} onOpenChange={setOpen} placement="bottomRight"
          content={<Calendar value={value} onPick={(iso) => { onChange?.(iso); setOpen(false) }} />}>
          <CalendarOutlined style={{ color: '#4a4a4a', cursor: 'pointer' }} aria-label="تقویم" />
        </Popover>
      } />
  )
}
