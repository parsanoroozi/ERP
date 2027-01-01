import { useEffect, useState } from 'react'
import { Button, Form, Input, InputNumber, Modal, Popconfirm, Select, Space, Switch, Tag, Upload } from 'antd'
import { ClockCircleOutlined, DeleteOutlined, EditOutlined, InboxOutlined, PaperClipOutlined, PlusOutlined, PrinterOutlined, UploadOutlined, WalletOutlined } from '@ant-design/icons'
import JDate from './JDate.jsx'
import DataTable from './DataTable.jsx'
import { api, openFile } from '../lib/api.js'
import { useAction, useFetch } from '../lib/hooks.js'
import { enDigits, faDigits, num } from '../lib/format.js'
import { printDocument } from '../lib/print.js'

const filterOption = (input, option) => String(option?.label ?? '').includes(input)

export const SelectBox = (props) => <Select showSearch allowClear filterOption={filterOption} optionFilterProp="label" style={{ minWidth: 160 }} {...props} />

export const MoneyInput = (props) => (
  <InputNumber style={{ width: 170 }} min={0} controls={false} dir="ltr" addonAfter="ریال" {...props}
    formatter={(v) => (v === undefined || v === null || v === '' ? '' : `${v}`.replace(/\B(?=(\d{3})+(?!\d))/g, ','))}
    parser={(v) => enDigits(v || '').replace(/,/g, '')} />
)

export const QtyInput = (props) => (
  <InputNumber style={{ width: 120 }} controls={false} dir="ltr" {...props} parser={(v) => enDigits(v || '').replace(/,/g, '')} />
)

/** 24-hour HH:mm text field. A native time input shows AM/PM on some machines and breaks in RTL. Persian digits are accepted. */
export function TimeInput({ value, onChange, style, ...rest }) {
  const emit = (v) => onChange?.({ target: { value: v } })
  const normalize = (raw) => {
    const d = enDigits(raw || '').replace(/[^\d:]/g, '').slice(0, 5)
    return d.length === 2 && !d.includes(':') && (value || '').length < 2 ? `${d}:` : d
  }
  const finish = () => {
    if (!value) return
    const m = /^(\d{1,2})(?::(\d{0,2}))?$/.exec(value)
    if (!m || Number(m[1]) > 23 || Number(m[2] || 0) > 59) { emit(''); return }
    emit(`${m[1].padStart(2, '0')}:${(m[2] || '0').padStart(2, '0')}`)
  }
  return <Input placeholder="08:00" maxLength={5} dir="ltr" style={{ width: 90, ...style }} value={value ?? ''} onChange={(e) => emit(normalize(e.target.value))} onBlur={finish} {...rest} />
}

/** TimeInput for Form.Item, which passes plain values instead of events. */
export const TimeField = ({ value, onChange, ...rest }) => <TimeInput value={value?.slice(0, 5)} onChange={(e) => onChange?.(e.target.value)} {...rest} />

/** One form field from a short spec, so that simple screens stay short. */
function LinkedSelect({ field, ...props }) {
  const form = Form.useFormInstance()
  const parent = Form.useWatch(field.dependsOn, form)
  const options = field.options.filter(({ row }) => row[field.dependsOn] === parent)
  return <SelectBox {...props} options={options} disabled={!parent} />
}

export function Field({ f }) {
  const rules = f.required ? [{ required: true, message: `${f.label} الزامی است` }] : undefined
  let input
  switch (f.type) {
    case 'date': input = <JDate />; break
    case 'money': input = <MoneyInput />; break
    case 'number': input = <QtyInput min={f.min} />; break
    case 'time': input = <TimeField />; break
    case 'switch': input = <Switch />; break
    case 'textarea': input = <Input.TextArea rows={2} />; break
    case 'select':
      input = f.dependsOn ? <LinkedSelect field={f} /> : <SelectBox options={f.options} mode={f.mode} disabled={f.disabled} />
      break
    case 'password': input = <Input.Password autoComplete="new-password" />; break
    default: input = <Input dir={f.ltr ? 'ltr' : undefined} />
  }
  return (
    <Form.Item name={f.name} label={f.label} rules={rules} valuePropName={f.type === 'switch' ? 'checked' : 'value'} style={{ marginBottom: 12, width: f.width, gridColumn: f.wide ? '1 / -1' : undefined }} extra={f.help}>
      {input}
    </Form.Item>
  )
}

export function FieldGrid({ fields }) {
  return (
    <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(190px, 1fr))', gap: '0 14px' }}>
      {fields.map((f) => <Field key={f.name} f={f} />)}
    </div>
  )
}

/** Add and edit dialog driven by a list of fields. */
export function FormModal({ open, title, fields, initial, onClose, onSubmit, width = 720 }) {
  const [form] = Form.useForm()
  const run = useAction()
  const [saving, setSaving] = useState(false)
  useEffect(() => { if (open) { form.resetFields(); form.setFieldsValue(initial || {}) } }, [open, initial, form])
  const submit = async () => {
    const values = await form.validateFields()
    setSaving(true)
    const ok = await run(() => onSubmit(values))
    setSaving(false)
    if (ok) onClose(true)
  }
  return (
    <Modal open={open} title={title} width={width} onCancel={() => onClose(false)} onOk={submit} confirmLoading={saving} okText="ذخیره" cancelText="انصراف" destroyOnClose maskClosable={false}>
      <Form form={form} layout="vertical" style={{ marginTop: 12 }} onValuesChange={(changed) => {
        for (const f of fields) {
          if (f.dependsOn && f.dependsOn in changed) form.setFieldValue(f.name, null)
        }
      }}>
        <FieldGrid fields={fields} />
      </Form>
    </Modal>
  )
}

/** A whole list + add + edit screen for simple data. */
export function CrudSection({ title, url, baseUrl, columns, fields, canEdit = true, canDelete = false, initial, toForm, toPayload, rowKey, extra }) {
  const { data, loading, reload } = useFetch(url)
  const [editing, setEditing] = useState(null)
  const run = useAction()
  const base = baseUrl || url
  const cols = canEdit ? [...columns, {
    title: '', key: 'ops', noExport: true, width: 90, fixed: 'left',
    render: (_, r) => (
      <Space size={2}>
        <Button size="small" type="text" icon={<EditOutlined />} aria-label="ویرایش" onClick={() => setEditing(toForm ? toForm(r) : r)} />
        {canDelete && (
          <Popconfirm title={r.active === undefined ? 'حذف شود؟' : 'غیرفعال شود؟'} okText="بله" cancelText="خیر" onConfirm={async () => { await run(() => api.del(`${base}/${r.id}`), 'انجام شد'); reload() }}>
            <Button size="small" type="text" danger icon={<DeleteOutlined />} aria-label="حذف" />
          </Popconfirm>
        )}
      </Space>
    ),
  }] : columns
  return (
    <>
      <DataTable title={title} columns={cols} rows={data} loading={loading} onReload={reload} rowKey={rowKey}
        extra={<>{canEdit && <Button type="primary" icon={<PlusOutlined />} onClick={() => setEditing(initial || {})}>افزودن</Button>}{extra}</>} />
      <FormModal open={!!editing} title={editing?.id ? `ویرایش ${title}` : `افزودن ${title}`} fields={fields} initial={editing}
        onClose={(changed) => { setEditing(null); if (changed) reload() }}
        onSubmit={(values) => {
          const v = toPayload ? toPayload(values) : values
          return editing?.id ? api.put(`${base}/${editing.id}`, { ...v, version: editing.version }) : api.post(base, v)
        }} />
    </>
  )
}

/** Files on a document; photos of the load, the waybill, the truck. */
export function Attachments({ ownerType, ownerId, canUpload = true, canDelete = false }) {
  const { data, reload } = useFetch(`/attachments/${ownerType}/${ownerId}`)
  const run = useAction()
  const [busy, setBusy] = useState(false)
  return (
    <div className="no-print">
      <div className="section-title">پیوست‌ها</div>
      <Space wrap>
        {(data || []).map((a) => (
          <Tag key={a.id} icon={<PaperClipOutlined />} style={{ cursor: 'pointer', padding: '3px 8px' }} onClick={() => run(() => openFile(a.id), null)}
            closable={canDelete} onClose={async (e) => { e.preventDefault(); await run(() => api.del(`/attachments/${a.id}`), 'حذف شد'); reload() }}>
            {a.filename}
          </Tag>
        ))}
        {canUpload && (
          <Upload showUploadList={false} accept="image/jpeg,image/png,image/webp,application/pdf" multiple
            customRequest={async ({ file, onSuccess }) => {
              setBusy(true)
              await run(() => api.upload(`/attachments/${ownerType}/${ownerId}`, file), 'بارگذاری شد')
              setBusy(false)
              onSuccess?.()
              reload()
            }}>
            <Button size="small" loading={busy} icon={<UploadOutlined />}>افزودن فایل</Button>
          </Upload>
        )}
      </Space>
    </div>
  )
}

const statIcon = (unit) => (unit === 'ریال' ? <WalletOutlined /> : unit === 'ساعت' ? <ClockCircleOutlined /> : <InboxOutlined />)

export function Stat({ label, value, unit = 'ریال', onClick, color, icon }) {
  return (
    <div className={`stat${onClick ? ' link' : ''}`} onClick={onClick} role={onClick ? 'button' : undefined}>
      <div className="stat-icon">{icon || statIcon(unit)}</div>
      <div className="label">{label}</div>
      <div className="value" style={color ? { color } : undefined}>{num(value, 3)}<span className="unit">{unit}</span></div>
    </div>
  )
}

export const PrintButton = ({ disabled = false }) => <Button disabled={disabled} icon={<PrinterOutlined />} onClick={(event) => printDocument(event.currentTarget)} className="no-print">چاپ</Button>

export const StatusTag = ({ value, map, colors }) => <Tag color={colors?.[value]}>{map[value] ?? value}</Tag>

export const faText = faDigits
