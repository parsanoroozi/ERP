import { useEffect, useMemo, useState } from 'react'
import { Alert, App, Button, Divider, Form, Input, Modal, Popconfirm, Select, Space, Table, Tag, Upload } from 'antd'
import { DownloadOutlined, EditOutlined, LockOutlined, PlusOutlined, UnlockOutlined, UploadOutlined } from '@ant-design/icons'
import DataTable, { col } from '../components/DataTable.jsx'
import { Attachments, FormModal, QtyInput } from '../components/Fields.jsx'
import JDate from '../components/JDate.jsx'
import { resetCompany } from '../components/PrintHeader.jsx'
import { api } from '../lib/api.js'
import { useAction, useFetch, usePerm } from '../lib/hooks.js'
import { enDigits, fromJ, jdate, money, todayIso } from '../lib/format.js'

const activeTag = (v) => (v ? <Tag color="green">فعال</Tag> : <Tag>غیرفعال</Tag>)
const matches = (input, option) => enDigits(String(option?.label ?? '')).includes(enDigits(input))

/** A list the user can extend on the spot: type a new name at the bottom and it is saved and selected. */
function AddableSelect({ value, onChange, options, onCreate, addLabel, disabled, allowClear = true }) {
  const [name, setName] = useState('')
  const [busy, setBusy] = useState(false)
  const add = async () => {
    const text = name.trim()
    if (!text) return
    setBusy(true)
    const created = await onCreate(text)
    setBusy(false)
    if (created !== undefined) { setName(''); onChange?.(created) }
  }
  return (
    <Select showSearch allowClear={allowClear} disabled={disabled} value={value} onChange={onChange} options={options} optionFilterProp="label" filterOption={matches} style={{ width: '100%' }}
      dropdownRender={(menu) => (
        <>
          {menu}
          <Divider style={{ margin: '6px 0' }} />
          <Space.Compact style={{ width: '100%', padding: '0 6px 6px' }}>
            <Input value={name} placeholder={addLabel} onChange={(e) => setName(e.target.value)} onKeyDown={(e) => { e.stopPropagation(); if (e.key === 'Enter') add() }} />
            <Button icon={<PlusOutlined />} loading={busy} onClick={add}>افزودن</Button>
          </Space.Compact>
        </>
      )} />
  )
}

/** Where the client designs a new product themselves, including any new group, type, variety, colour or size it needs. */
function ProductDesigner({ open, onClose, products }) {
  const [form] = Form.useForm()
  const run = useAction()
  const commodities = useFetch(open ? '/master/commodities' : null, [open])
  const types = useFetch(open ? '/master/product-types' : null, [open])
  const varieties = useFetch(open ? '/master/varieties' : null, [open])
  const lookups = useFetch(open ? '/master/lookups' : null, [open])
  const v = Form.useWatch([], form) || {}
  useEffect(() => { if (open) form.resetFields() }, [open, form])
  const active = (list) => (list || []).filter((r) => r.active !== false)
  const opts = (list) => active(list).map((r) => ({ value: r.id, label: r.name }))
  const lookupOpts = (category) => active(lookups.data).filter((l) => l.category === category).map((l) => ({ value: l.label, label: l.label }))
  const create = (url, body, fetcher, pick = (r) => r.id) => async (name) => {
    const r = await run(() => api.post(url, { ...body, name, label: name, active: true }), 'اضافه شد')
    if (!r) return undefined
    await fetcher.reload()
    return pick({ ...r, name })
  }
  const nameOf = (list, id) => (list || []).find((r) => r.id === id)?.name
  const preview = [nameOf(commodities.data, v.commodityId), nameOf(types.data, v.productTypeId), nameOf(varieties.data, v.varietyId), v.color, v.sizeLabel].filter(Boolean).join(' - ')
  const existing = v.commodityId && v.productTypeId && (products || []).find((p) => p.kind === 'NUT' && p.commodityId === v.commodityId && p.productTypeId === v.productTypeId
    && (p.varietyId || null) === (v.varietyId || null) && (p.color || '') === (v.color || '') && (p.sizeLabel || '') === (v.sizeLabel || ''))
  return (
    <Modal open={open} title="تعریف محصول جدید" width={720} okText="ثبت محصول" cancelText="انصراف" destroyOnClose maskClosable={false} onCancel={() => onClose(false)}
      okButtonProps={{ disabled: !!existing }}
      onOk={async () => {
        const values = await form.validateFields()
        if (await run(() => api.post('/products', { ...values, kind: 'NUT' }))) onClose(true)
      }}>
      <Form form={form} layout="vertical" style={{ marginTop: 12 }}>
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(200px, 1fr))', gap: '0 14px' }}>
          <Form.Item name="commodityId" label="گروه کالا" rules={[{ required: true, message: 'گروه کالا الزامی است' }]}>
            <AddableSelect options={opts(commodities.data)} addLabel="گروه جدید، مثلاً فندق" allowClear={false} onCreate={create('/master/commodities', {}, commodities)}
              onChange={() => form.setFieldValue('varietyId', undefined)} />
          </Form.Item>
          <Form.Item name="productTypeId" label="نوع کالا" rules={[{ required: true, message: 'نوع کالا الزامی است' }]}>
            <AddableSelect options={opts(types.data)} addLabel="نوع جدید، مثلاً خلال" allowClear={false} onCreate={create('/master/product-types', { stage: 'BOTH', bearsCost: true }, types)} />
          </Form.Item>
          <Form.Item name="varietyId" label="نژاد">
            <AddableSelect disabled={!v.commodityId} options={active(varieties.data).filter((r) => r.commodityId === v.commodityId).map((r) => ({ value: r.id, label: r.name }))}
              addLabel="نژاد جدید" onCreate={create('/master/varieties', { commodityId: v.commodityId }, varieties)} />
          </Form.Item>
          <Form.Item name="color" label="رنگ">
            <AddableSelect options={lookupOpts('COLOR')} addLabel="رنگ جدید" onCreate={create('/master/lookups', { category: 'COLOR' }, lookups, (r) => r.name)} />
          </Form.Item>
          <Form.Item name="sizeLabel" label="سایز">
            <AddableSelect options={lookupOpts('SIZE')} addLabel="سایز جدید" onCreate={create('/master/lookups', { category: 'SIZE' }, lookups, (r) => r.name)} />
          </Form.Item>
          <Form.Item name="packWeight" label="وزن هر بسته (کیلو)"><QtyInput min={0} style={{ width: '100%' }} /></Form.Item>
          <Form.Item name="minStock" label="حداقل موجودی برای هشدار"><QtyInput min={0} style={{ width: '100%' }} /></Form.Item>
        </div>
        {preview && !existing && <Alert type="info" showIcon message={<>نام محصول: <b>{preview}</b></>} description="کد SKU خودکار ساخته می‌شود. نوع جدید را بعداً می‌توانید در تب «نوع کالا» کامل کنید (پسوند کد عطف و مرحله)." />}
        {existing && <Alert type="warning" showIcon message={<>این محصول قبلاً با کد <span dir="ltr">{existing.sku}</span> تعریف شده است.</>} />}
      </Form>
    </Modal>
  )
}

export function Products({ canEdit }) {
  const { data, loading, reload } = useFetch('/products')
  const [designing, setDesigning] = useState(false)
  const [editing, setEditing] = useState(null)
  const columns = [
    col('کد SKU', 'sku'), col('نام کالا', 'name'),
    { title: 'گروه', dataIndex: 'kind', noExport: true, render: (k) => (k === 'NUT' ? 'محصول' : 'ملزومات') },
    col('کالا', 'commodityName'), col('نوع', 'productTypeName'), col('نژاد', 'varietyName'), col('رنگ', 'color'), col('سایز', 'sizeLabel'), col('واحد', 'unit'),
    col('وزن هر بسته', 'packWeight', 'qty'), col('حداقل موجودی', 'minStock', 'qty'),
    { title: 'فعال', dataIndex: 'active', noExport: true, render: activeTag },
    ...(canEdit ? [{ title: '', key: 'ops', noExport: true, render: (_, r) => <Button size="small" type="text" icon={<EditOutlined />} aria-label="ویرایش" onClick={() => setEditing(r)} /> }] : []),
  ]
  const supplyFields = [{ name: 'name', label: 'نام کالا', required: true }, { name: 'unit', label: 'واحد', required: true }, { name: 'packWeight', label: 'وزن هر بسته (کیلو)', type: 'number', min: 0 },
    { name: 'minStock', label: 'حداقل موجودی برای هشدار', type: 'number', min: 0 }, { name: 'active', label: 'فعال', type: 'switch' }]
  return (
    <>
      <DataTable title="کالا" columns={columns} rows={data} loading={loading} onReload={reload}
        extra={canEdit && <>
          <Button type="primary" icon={<PlusOutlined />} onClick={() => setDesigning(true)}>تعریف محصول جدید</Button>
          <Button icon={<PlusOutlined />} onClick={() => setEditing({ kind: 'SUPPLY', unit: 'عدد', active: true })}>ملزومات جدید</Button>
        </>} />
      <ProductDesigner open={designing} products={data} onClose={(changed) => { setDesigning(false); if (changed) reload() }} />
      <FormModal open={!!editing} title={editing?.id ? 'ویرایش کالا' : 'ملزومات جدید'} fields={supplyFields} initial={editing}
        onClose={(changed) => { setEditing(null); if (changed) reload() }}
        onSubmit={(values) => (editing?.id ? api.put(`/products/${editing.id}`, { ...values, version: editing.version }) : api.post('/products', { ...values, kind: 'SUPPLY' }))} />
    </>
  )
}

// ----- Company profile -----
const COMPANY_FIELDS = [['name', 'نام شرکت'], ['economic_code', 'کد اقتصادی'], ['national_id', 'شناسه ملی'], ['phone', 'تلفن'], ['postal_code', 'کد پستی'], ['address', 'نشانی']]

export function CompanyProfile() {
  const { data, reload } = useFetch('/settings')
  const [form] = Form.useForm()
  const run = useAction()
  const perm = usePerm()
  const current = useMemo(() => Object.fromEntries((data || []).filter((s) => s.key.startsWith('company.')).map((s) => [s.key.slice(8), s.value])), [data])
  useEffect(() => { form.setFieldsValue(current) }, [current, form])
  const save = async () => {
    const values = form.getFieldsValue()
    const changed = COMPANY_FIELDS.filter(([key]) => (values[key] || '') !== (current[key] || ''))
    if (changed.length === 0) return
    const ok = await run(async () => { for (const [key] of changed) await api.put(`/settings/company.${key}`, { value: values[key] || '' }) }, 'ذخیره شد')
    if (ok) { resetCompany(); reload() }
  }
  return (
    <div className="panel">
      <p style={{ color: '#4a4a4a', fontSize: 13 }}>این مشخصات و لوگو بالای همه‌ی برگه‌های چاپی (فاکتور، حواله، گزارش تولید، سند و فیش حقوقی) می‌آید.</p>
      <Form form={form} layout="vertical" disabled={!perm.admin} style={{ maxWidth: 760 }}>
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(220px, 1fr))', gap: '0 14px' }}>
          {COMPANY_FIELDS.map(([key, label]) => (
            <Form.Item key={key} name={key} label={label} style={key === 'address' ? { gridColumn: '1 / -1' } : undefined}><Input /></Form.Item>
          ))}
        </div>
        {perm.admin && <Button type="primary" onClick={save}>ذخیره مشخصات</Button>}
      </Form>
      <div onClickCapture={resetCompany} style={{ marginTop: 16 }}>
        <Attachments ownerType="company" ownerId={0} canUpload={perm.admin} canDelete={perm.admin} />
        <p style={{ color: '#4a4a4a', fontSize: 12.5, marginTop: 8 }}>لوگو را به‌صورت عکس (PNG یا JPG) بارگذاری کنید. آخرین عکس به‌عنوان لوگو استفاده می‌شود.</p>
      </div>
    </div>
  )
}

// ----- Fiscal years -----
export function FiscalYears() {
  const { data, reload } = useFetch('/fiscal/years')
  const perm = usePerm()
  const run = useAction()
  const { modal } = App.useApp()
  const [adding, setAdding] = useState(false)
  const [lockDate, setLockDate] = useState(null)
  const close = async (year) => {
    const checks = await api.get(`/fiscal/years/${year.id}/checks`).catch(() => [])
    modal.confirm({
      title: `بستن ${year.title}`, okText: 'بستن سال مالی', cancelText: 'انصراف', width: 520,
      content: (
        <>
          <p>حساب‌های درآمد و هزینه صفر می‌شوند، سود یا زیان به «سود و زیان انباشته» می‌رود و ثبت یا ابطال سند تا پایان این سال قفل می‌شود.</p>
          {checks.length > 0 && <Alert type="warning" showIcon message="قبل از بستن، این موارد را ببینید" description={<ul style={{ margin: 0, paddingInlineStart: 18 }}>{checks.map((c) => <li key={c}>{c}</li>)}</ul>} />}
        </>
      ),
      onOk: async () => {
        const r = await run(() => api.post(`/fiscal/years/${year.id}/close`), null)
        if (r) { modal.success({ title: 'سال مالی بسته شد', content: `${Number(r.data.profit) >= 0 ? 'سود' : 'زیان'} دوره: ${money(Math.abs(Number(r.data.profit)))} ریال` }); reload() }
      },
    })
  }
  const columns = [
    { title: 'عنوان', dataIndex: 'title' },
    { title: 'شروع', dataIndex: 'startDate', render: jdate },
    { title: 'پایان', dataIndex: 'endDate', render: jdate },
    { title: 'وضعیت', dataIndex: 'status', render: (s) => (s === 'CLOSED' ? <Tag color="red">بسته</Tag> : <Tag color="green">باز</Tag>) },
    { title: 'سند اختتامیه', dataIndex: 'closingVoucherNumber' },
    ...(perm.admin ? [{ title: '', key: 'ops', render: (_, y) => (y.status === 'OPEN'
      ? <Button size="small" type="primary" icon={<LockOutlined />} onClick={() => close(y)}>بستن سال</Button>
      : <Popconfirm title="سند اختتامیه باطل و سال دوباره باز می‌شود. ادامه می‌دهید؟" okText="بله" cancelText="خیر" onConfirm={async () => { if (await run(() => api.post(`/fiscal/years/${y.id}/reopen`), 'باز شد')) reload() }}>
          <Button size="small" icon={<UnlockOutlined />}>باز کردن</Button>
        </Popconfirm>) }] : []),
  ]
  return (
    <div className="panel">
      <Space wrap style={{ marginBottom: 12 }}>
        {perm.admin && <Button type="primary" icon={<PlusOutlined />} onClick={() => setAdding(true)}>سال مالی جدید</Button>}
        <span>دفاتر {data?.lockedUntil ? <>تا <b>{jdate(data.lockedUntil)}</b> بسته است</> : <b>باز است</b>}</span>
      </Space>
      <Table size="small" rowKey="id" pagination={false} dataSource={data?.years || []} columns={columns} scroll={{ x: 'max-content' }} locale={{ emptyText: 'هنوز سال مالی تعریف نشده است' }} />
      {perm.admin && (
        <>
          <div className="section-title">قفل دستی دفاتر (مثلاً پایان هر ماه)</div>
          <Space wrap>
            <JDate value={lockDate} onChange={setLockDate} />
            <Button icon={<LockOutlined />} disabled={!lockDate} onClick={async () => { if (await run(() => api.put('/fiscal/lock', { until: lockDate }), 'قفل شد')) { setLockDate(null); reload() } }}>قفل تا این تاریخ</Button>
            <Button icon={<UnlockOutlined />} disabled={!data?.lockedUntil} onClick={async () => { if (await run(() => api.put('/fiscal/lock', { until: '' }), 'قفل برداشته شد')) reload() }}>برداشتن قفل</Button>
          </Space>
          <p style={{ color: '#4a4a4a', fontSize: 12.5, marginTop: 8 }}>تا تاریخ قفل، هیچ سندی ثبت، اصلاح یا باطل نمی‌شود. قفلِ سال مالیِ بسته‌شده فقط با باز کردن همان سال برداشته می‌شود.</p>
        </>
      )}
      <FormModal open={adding} title="سال مالی جدید" width={520} initial={{}} onClose={(c) => { setAdding(false); if (c) reload() }}
        fields={[{ name: 'title', label: 'عنوان، مثلاً سال مالی ۱۴۰۵', required: true, wide: true }, { name: 'startDate', label: 'شروع', type: 'date', required: true }, { name: 'endDate', label: 'پایان', type: 'date', required: true }]}
        onSubmit={(v) => api.post('/fiscal/years', v)} />
    </div>
  )
}

// ----- Excel import -----
const yesNo = 'بله یا خیر'
const IMPORTS = {
  parties: { label: 'مشتری و تأمین‌کننده (با مانده اول دوره)', dated: true, columns: [
    ['fullName', 'نام و نام خانوادگی', 'شرکت نمونه'], ['isCustomer', `مشتری (${yesNo})`, 'بله'], ['isSupplier', `تأمین‌کننده (${yesNo})`, 'خیر'], ['phone', 'تلفن', '09120000000'],
    ['nationalCode', 'کد ملی / شناسه ملی', ''], ['economicCode', 'کد اقتصادی', ''], ['address', 'نشانی', ''], ['openingBalance', 'مانده اول دوره (مثبت: بدهکار به ما، منفی: بستانکار)', 0]] },
  'opening-stock': { label: 'موجودی اول دوره انبار', dated: true, columns: [
    ['warehouseName', 'انبار', 'قرچک - مواد اولیه'], ['commodityName', 'گروه کالا', 'بادام'], ['productTypeName', 'نوع کالا', 'با پوست'], ['varietyName', 'نژاد', 'شاهرودی'], ['color', 'رنگ', ''], ['sizeLabel', 'سایز', ''],
    ['supplyName', 'نام ملزومات (به‌جای گروه و نوع)', ''], ['quantity', 'مقدار', 1000], ['packs', 'تعداد بسته', 20], ['unitPrice', 'بهای واحد (ریال)', 0], ['partyName', 'تأمین‌کننده', ''], ['kil', 'کیل', ''], ['countValue', 'شمارش', '']] },
  supplies: { label: 'ملزومات (کارتن، کیسه و ...)', columns: [['name', 'نام کالا', 'کارتن 5 کیلویی'], ['unit', 'واحد', 'عدد'], ['packWeight', 'وزن هر بسته (کیلو)', 5], ['minStock', 'حداقل موجودی', 100]] },
  accounts: { label: 'سرفصل حساب‌ها (از هلو)', columns: [['code', 'کد', '5211'], ['name', 'نام حساب', 'هزینه نمونه'], ['level', 'سطح (کل، معین، تفصیلی)', 'معین'], ['type', 'گروه (دارایی، بدهی، سرمایه، درآمد، هزینه)', 'هزینه'], ['parentCode', 'کد حساب بالادست', '52']] },
  employees: { label: 'پرسنل', columns: [['firstName', 'نام', 'علی'], ['lastName', 'نام خانوادگی', 'نمونه'], ['fatherName', 'نام پدر', ''], ['nationalCode', 'کد ملی', ''], ['phone', 'تلفن', ''], ['position', 'سمت', ''],
    ['branchName', 'شعبه', 'قرچک'], ['hireDate', 'تاریخ استخدام (مثل 1405/01/15)', '1405/01/15'], ['baseSalary', 'حقوق پایه ماهانه (ریال)', 0], ['accountNumber', 'شماره حساب', ''], ['sheba', 'شبا', ''], ['bankName', 'نام بانک', ''], ['insuranceNumber', 'شماره بیمه', '']] },
}
const DATE_KEYS = new Set(['hireDate'])
const NUMBER_KEYS = new Set(['openingBalance', 'quantity', 'packs', 'unitPrice', 'kil', 'countValue', 'packWeight', 'minStock', 'baseSalary'])

function cellText(value) {
  if (value === null || value === undefined) return ''
  if (value instanceof Date) return value.toISOString().slice(0, 10)
  if (typeof value === 'object') return String(value.result ?? value.text ?? (value.richText || []).map((t) => t.text).join('') ?? '')
  return String(value)
}

async function downloadTemplate(kind) {
  const { default: ExcelJS } = await import('exceljs')
  const spec = IMPORTS[kind]
  const wb = new ExcelJS.Workbook()
  const ws = wb.addWorksheet('ورود اطلاعات', { views: [{ rightToLeft: true }] })
  ws.addRow(spec.columns.map((c) => c[1])).font = { bold: true, name: 'Tahoma' }
  ws.addRow(spec.columns.map((c) => c[2]))
  ws.columns.forEach((c) => { c.width = 26 })
  const url = URL.createObjectURL(new Blob([await wb.xlsx.writeBuffer()], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' }))
  const a = document.createElement('a')
  a.href = url
  a.download = `نمونه ${spec.label}.xlsx`
  a.click()
  URL.revokeObjectURL(url)
}

/** Reads the first sheet. Columns are matched by their header text, so their order in the file doesn't matter. */
async function readSheet(file, kind) {
  const { default: ExcelJS } = await import('exceljs')
  const wb = new ExcelJS.Workbook()
  await wb.xlsx.load(await file.arrayBuffer())
  const ws = wb.worksheets[0]
  if (!ws) throw new Error('فایل برگه‌ای ندارد')
  const spec = IMPORTS[kind]
  const keyByColumn = {}
  ws.getRow(1).eachCell((cell, n) => {
    const header = cellText(cell.value).trim()
    const match = spec.columns.find((c) => c[1] === header || c[1].split(' (')[0] === header.split(' (')[0])
    if (match) keyByColumn[n] = match[0]
  })
  if (Object.keys(keyByColumn).length === 0) throw new Error('سرستون‌های فایل با فایل نمونه یکی نیست')
  const rows = []
  const problems = []
  ws.eachRow((row, n) => {
    if (n === 1) return
    const record = {}
    let filled = false
    Object.entries(keyByColumn).forEach(([column, key]) => {
      const text = enDigits(cellText(row.getCell(Number(column)).value)).trim()
      if (text === '') return
      filled = true
      if (NUMBER_KEYS.has(key)) {
        const number = Number(text.replace(/[,٬]/g, ''))
        if (Number.isNaN(number)) problems.push(`ردیف ${n}: مقدار «${text}» عدد نیست`)
        record[key] = number
      } else if (DATE_KEYS.has(key)) {
        const iso = /^\d{4}-\d{2}-\d{2}$/.test(text) && Number(text.slice(0, 4)) > 1700 ? text : fromJ(text)
        if (!iso) problems.push(`ردیف ${n}: تاریخ «${text}» معتبر نیست`)
        record[key] = iso
      } else record[key] = text
    })
    // Blank rows are kept as empty records so that row numbers in error messages match the sheet.
    rows.push(filled ? record : null)
  })
  while (rows.length && rows[rows.length - 1] === null) rows.pop()
  return { rows: rows.map((r) => r || {}), problems }
}

export function ExcelImport({ kinds = Object.keys(IMPORTS) }) {
  const [kind, setKind] = useState(kinds[0])
  const [sheet, setSheet] = useState(null)
  const [docDate, setDocDate] = useState(todayIso())
  const { data: settings } = useFetch('/settings')
  const start = (settings || []).find((x) => x.key === 'system.start_date')?.value
  useEffect(() => { if (start) setDocDate(start) }, [start])
  const [errors, setErrors] = useState([])
  const run = useAction()
  const { message } = App.useApp()
  const spec = IMPORTS[kind]
  const reset = (next) => { setKind(next); setSheet(null); setErrors([]) }
  const submit = async () => {
    const r = await run(() => api.post(`/import/${kind}`, { rows: sheet.rows, docDate }), null)
    if (!r) return
    setErrors(r.errors)
    if (r.errors.length === 0) { message.success(`${r.saved} ردیف ثبت شد`); setSheet(null) }
  }
  return (
    <div className="panel">
      <p style={{ color: '#4a4a4a', fontSize: 13 }}>برای روز اول کار با سامانه: فایل نمونه را دانلود و پر کنید، بعد همان را بارگذاری کنید. اگر حتی یک ردیف ایراد داشته باشد هیچ ردیفی ثبت نمی‌شود و ایرادها با شماره‌ی ردیف نشان داده می‌شوند.</p>
      <Space wrap align="start" style={{ marginBottom: 12 }}>
        <Select value={kind} onChange={reset} style={{ width: 320 }} options={kinds.map((value) => ({ value, label: IMPORTS[value].label }))} aria-label="نوع اطلاعات" />
        <Button icon={<DownloadOutlined />} onClick={() => downloadTemplate(kind)}>دانلود فایل نمونه</Button>
        <Upload showUploadList={false} accept=".xlsx" beforeUpload={async (file) => {
          setErrors([])
          try { setSheet(await readSheet(file, kind)) } catch (e) { setSheet(null); message.error(e.message || 'فایل خوانده نشد') }
          return false
        }}>
          <Button icon={<UploadOutlined />}>انتخاب فایل اکسل</Button>
        </Upload>
      </Space>
      {sheet && (
        <>
          {sheet.problems.length > 0 && <Alert type="error" showIcon style={{ marginBottom: 12 }} message="فایل ایراد دارد" description={<ul style={{ margin: 0, paddingInlineStart: 18 }}>{sheet.problems.slice(0, 20).map((p) => <li key={p}>{p}</li>)}</ul>} />}
          <Space wrap style={{ marginBottom: 12 }}>
            <b>{sheet.rows.length} ردیف خوانده شد</b>
            {spec.dated && <>تاریخ ثبت: <JDate value={docDate} onChange={setDocDate} /></>}
            <Button type="primary" disabled={sheet.rows.length === 0 || sheet.problems.length > 0 || (spec.dated && !docDate)} onClick={submit}>ثبت همه‌ی ردیف‌ها</Button>
          </Space>
          <Table size="small" rowKey={(_, i) => i} pagination={false} scroll={{ x: 'max-content' }} dataSource={sheet.rows.slice(0, 20)}
            columns={spec.columns.map(([key, title]) => ({ title: title.split(' (')[0], dataIndex: key }))} />
          {sheet.rows.length > 20 && <p style={{ color: '#4a4a4a', fontSize: 12.5 }}>فقط ۲۰ ردیف اول نشان داده شده است.</p>}
        </>
      )}
      {errors.length > 0 && <Alert type="error" showIcon style={{ marginTop: 12 }} message="هیچ ردیفی ثبت نشد" description={<ul style={{ margin: 0, paddingInlineStart: 18 }}>{errors.map((e) => <li key={e}>{e}</li>)}</ul>} />}
    </div>
  )
}
