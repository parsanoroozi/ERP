import { useLayoutEffect, useMemo, useRef, useState } from 'react'
import { Button, Input, Table, Tag } from 'antd'
import { FileExcelOutlined, ReloadOutlined, SearchOutlined } from '@ant-design/icons'
import { dateTime, enDigits, faDigits, jdate, minutesToHours, money, num, toJ } from '../lib/format.js'

/** Short column definition: col('عنوان', 'field', 'money'). Types: text, date, datetime, money, qty, int, minutes, bool, or a map of value → label. */
export function col(title, dataIndex, type = 'text', extra = {}) {
  return { title, dataIndex, type, ellipsis: false, ...extra }
}

function renderValue(type, v, tagColors) {
  if (v === null || v === undefined || v === '') return ''
  if (typeof type === 'object') {
    const label = type[v] ?? v
    return tagColors?.[v] ? <Tag color={tagColors[v]}>{label}</Tag> : label
  }
  switch (type) {
    case 'date': return jdate(v)
    case 'datetime': return dateTime(v)
    case 'money': return money(v)
    case 'qty': return num(v)
    case 'int': return num(v, 0)
    case 'minutes': return minutesToHours(v)
    case 'bool': return v ? 'بله' : 'خیر'
    default: return typeof v === 'number' ? faDigits(v) : String(v)
  }
}

function excelValue(type, v) {
  if (v === null || v === undefined) return ''
  if (typeof type === 'object') return type[v] ?? v
  switch (type) {
    case 'date': return toJ(v)
    case 'datetime': return `${toJ(v)} ${String(v).slice(11, 16)}`
    case 'money': case 'qty': case 'int': return Number(v)
    case 'minutes': return Number(v) / 60
    case 'bool': return v ? 'بله' : 'خیر'
    default: return v
  }
}

export async function exportExcel(title, columns, rows) {
  const { default: ExcelJS } = await import('exceljs')
  const wb = new ExcelJS.Workbook()
  const ws = wb.addWorksheet(title.slice(0, 30), { views: [{ rightToLeft: true }] })
  const cols = columns.filter((c) => c.dataIndex && !c.noExport)
  ws.addRow(cols.map((c) => c.title)).font = { bold: true, name: 'Tahoma' }
  rows.forEach((r) => ws.addRow(cols.map((c) => excelValue(c.type, r[c.dataIndex]))))
  ws.columns.forEach((c) => { c.width = 18 })
  const buffer = await wb.xlsx.writeBuffer()
  const url = URL.createObjectURL(new Blob([buffer], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' }))
  const a = document.createElement('a')
  a.href = url
  a.download = `${title}.xlsx`
  a.click()
  URL.revokeObjectURL(url)
}

/** List with search over every column, Excel export and refresh. */
// Native RTL scrollLeft is negative going left. A range stays visible even on overlay-scrollbar systems.
function StickyScroll() {
  const slider = useRef(null)
  useLayoutEffect(() => {
    const body = slider.current.closest('.panel').querySelector('.ant-table-content')
    const bar = slider.current
    if (!body) return
    const sync = () => { bar.value = Math.abs(body.scrollLeft) }
    const resize = () => {
      const max = body.scrollWidth - body.clientWidth
      bar.hidden = max <= 0
      bar.max = max
      sync()
    }
    const observer = new ResizeObserver(resize)
    observer.observe(body)
    observer.observe(body.querySelector('table'))
    body.addEventListener('scroll', sync)
    resize()
    return () => {
      observer.disconnect()
      body.removeEventListener('scroll', sync)
    }
  }, [])
  return <input ref={slider} type="range" dir="rtl" min={0} defaultValue={0} aria-label="پیمایش افقی جدول حقوق"
    className="table-scroll-control no-print" onInput={e => {
      slider.current.closest('.panel').querySelector('.ant-table-content').scrollLeft = -e.currentTarget.valueAsNumber
    }} />
}

export default function DataTable({ title, columns, rows, loading, onReload, extra, rowKey = 'id', onRow, pageSize = 50, summary, tagColors, rowClassName, expandable, stickyScroll = false }) {
  const [q, setQ] = useState('')
  const list = rows || []
  const shown = useMemo(() => {
    const term = enDigits(q.trim())
    if (!term) return list
    return list.filter((r) => columns.some((c) => c.dataIndex && enDigits(renderText(c, r)).includes(term)))
  }, [q, list, columns])
  // Action buttons stay visible when a wide table scrolls sideways.
  const antColumns = columns.map((c) => (c.noExport && !c.dataIndex ? { fixed: 'left', ...c } : c)).map((c) => c.render ? c : ({
    ...c,
    render: (v) => renderValue(c.type, v, c.tagColors || tagColors),
    align: ['money', 'qty', 'int'].includes(c.type) ? 'left' : undefined,
  }))
  return (
    <div className="panel">
      <div className="toolbar">
        <Input allowClear prefix={<SearchOutlined />} placeholder="جستجو" value={q} onChange={(e) => setQ(e.target.value)} style={{ width: 220 }} aria-label="جستجو" />
        {extra}
        <span className="grow" />
        {onReload && <Button icon={<ReloadOutlined />} onClick={onReload} aria-label="به‌روزرسانی" />}
        <Button icon={<FileExcelOutlined />} onClick={() => exportExcel(title || 'گزارش', columns, shown)}>اکسل</Button>
      </div>
      <Table size="small" rowKey={rowKey} childrenColumnName="__treeChildren" columns={antColumns} dataSource={shown} loading={loading} onRow={onRow} summary={summary} rowClassName={rowClassName}
        expandable={expandable} scroll={{ x: 'max-content' }} pagination={{ pageSize, showSizeChanger: true, hideOnSinglePage: true, showTotal: (t) => `${faDigits(t)} ردیف` }} />
      {stickyScroll && <StickyScroll />}
    </div>
  )
}

function renderText(c, r) {
  const v = r[c.dataIndex]
  if (v === null || v === undefined) return ''
  if (typeof c.type === 'object') return String(c.type[v] ?? v)
  if (c.type === 'date') return toJ(v)
  return String(v)
}
