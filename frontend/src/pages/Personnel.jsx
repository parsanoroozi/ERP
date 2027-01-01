import { useEffect, useMemo, useState } from 'react'
import { Button, Card, Drawer, Form, Input, InputNumber, Modal, Popconfirm, Select, Space, Table, Tabs, Tag } from 'antd'
import { IdcardOutlined, SaveOutlined } from '@ant-design/icons'
import DataTable, { col } from '../components/DataTable.jsx'
import { CrudSection, FieldGrid, MoneyInput, QtyInput, SelectBox, Stat, TimeField, TimeInput } from '../components/Fields.jsx'
import JDate from '../components/JDate.jsx'
import { api } from '../lib/api.js'
import { useAction, useFetch, useOptions, usePerm } from '../lib/hooks.js'
import { LABELS, MONTHS, WEEKDAYS, currentJalali, faDigits, jdate, minutesToHours, money, num, toJ, todayIso } from '../lib/format.js'

const APPROVAL_COLORS = { PENDING: 'gold', APPROVED: 'green', REJECTED: 'red' }

export function employeeFields(branches, shifts) {
  return [
    { name: 'firstName', label: 'نام', required: true },
    { name: 'lastName', label: 'نام خانوادگی', required: true },
    { name: 'fatherName', label: 'نام پدر' },
    { name: 'birthCertNo', label: 'شماره شناسنامه', ltr: true },
    { name: 'nationalCode', label: 'کد ملی', ltr: true },
    { name: 'maritalStatus', label: 'وضعیت تأهل', type: 'select', options: [{ value: 'SINGLE', label: 'مجرد' }, { value: 'MARRIED', label: 'متأهل' }] },
    { name: 'children', label: 'تعداد فرزند', type: 'number', min: 0 },
    { name: 'phone', label: 'شماره تماس', ltr: true },
    { name: 'phone2', label: 'شماره تماس دوم', ltr: true },
    { name: 'position', label: 'سمت' },
    { name: 'branchId', label: 'نام شعبه', type: 'select', options: branches },
    { name: 'shiftId', label: 'شیفت', type: 'select', options: shifts },
    { name: 'birthDate', label: 'تاریخ تولد', type: 'date' },
    { name: 'hireDate', label: 'تاریخ استخدام', type: 'date' },
    { name: 'leftDate', label: 'تاریخ ترک کار', type: 'date' },
    { name: 'accountNumber', label: 'شماره حساب', ltr: true },
    { name: 'sheba', label: 'شماره شبا', ltr: true },
    { name: 'bankName', label: 'نام بانک' },
    { name: 'insuranceNumber', label: 'شماره بیمه', ltr: true },
    { name: 'insured', label: 'بیمه دارد', type: 'switch' },
    { name: 'foreigner', label: 'اتباع', type: 'switch' },
    { name: 'education', label: 'مدرک تحصیلی' },
    { name: 'postalCode', label: 'کد پستی', ltr: true },
    { name: 'baseSalary', label: 'حقوق', type: 'money' },
    { name: 'active', label: 'شاغل', type: 'switch' },
    { name: 'address', label: 'آدرس', type: 'textarea', wide: true },
  ]
}

function Details({ employee, onSaved }) {
  const [form] = Form.useForm()
  const run = useAction()
  const branches = useOptions('/master/branches')
  const shifts = useOptions('/master/shifts')
  useEffect(() => { form.setFieldsValue(employee) }, [employee, form])
  return (
    <Form form={form} layout="vertical">
      <FieldGrid fields={employeeFields(branches, shifts)} />
      <Button type="primary" icon={<SaveOutlined />} onClick={async () => { const v = await form.validateFields(); if (await run(() => api.put(`/hr/employees/${employee.id}`, { ...v, version: employee.version }), 'ذخیره شد')) onSaved() }}>ذخیره مشخصات</Button>
    </Form>
  )
}

function MonthPicker({ value, onChange }) {
  const years = Array.from({ length: 5 }, (_, i) => currentJalali().jy - 2 + i)
  return (
    <Space>
      <Select value={value.month} onChange={(m) => onChange({ ...value, month: m })} style={{ width: 120 }} options={MONTHS.map((label, i) => ({ value: i + 1, label }))} aria-label="ماه" />
      <Select value={value.year} onChange={(y) => onChange({ ...value, year: y })} style={{ width: 90 }} options={years.map((y) => ({ value: y, label: faDigits(y) }))} aria-label="سال" />
    </Space>
  )
}

function DayRow({ r, employeeId, onSaved }) {
  const run = useAction()
  const [v, setV] = useState({ in1: r.in1?.slice(0, 5) || '', out1: r.out1?.slice(0, 5) || '', in2: r.in2?.slice(0, 5) || '', out2: r.out2?.slice(0, 5) || '' })
  const dirty = v.in1 !== (r.in1?.slice(0, 5) || '') || v.out1 !== (r.out1?.slice(0, 5) || '') || v.in2 !== (r.in2?.slice(0, 5) || '') || v.out2 !== (r.out2?.slice(0, 5) || '')
  const save = async () => { if (await run(() => api.post('/hr/attendance', { employeeId, day: r.day, ...v }), null)) onSaved() }
  const off = !r.defaultExpected
  return (
    <tr style={{ background: off ? '#ececec' : undefined }}>
      <td>{WEEKDAYS[r.weekday]}</td>
      <td>{r.shiftLabel}</td>
      <td>{minutesToHours(r.defaultExpected)}</td>
      <td>{jdate(r.day)}</td>
      {['in1', 'out1', 'in2', 'out2'].map((k) => <td key={k}><TimeInput size="small" value={v[k]} onChange={(e) => setV({ ...v, [k]: e.target.value })} aria-label={k} /></td>)}
      <td>{minutesToHours(r.overtimeMinutes)}</td>
      <td>{minutesToHours(r.shortageMinutes)}</td>
      <td>{minutesToHours(r.leaveMinutes)}</td>
      <td>{minutesToHours(r.resultMinutes)}</td>
      <td style={{ width: 60 }}>{dirty && <Button size="small" type="primary" onClick={save}>ذخیره</Button>}</td>
    </tr>
  )
}

function Attendance({ employee }) {
  const now = currentJalali()
  const [period, setPeriod] = useState({ year: now.jy, month: now.jm })
  const { data, reload, loading } = useFetch(`/hr/attendance?employeeId=${employee.id}&year=${period.year}&month=${period.month}`, [period.year, period.month, employee.id])
  const run = useAction()
  const rows = data || []
  const sum = (k) => rows.reduce((s, r) => s + (r[k] || 0), 0)
  return (
    <>
      <div className="toolbar">
        <MonthPicker value={period} onChange={setPeriod} />
        <Button loading={loading} disabled={!rows.length} onClick={async () => {
          const r = await run(() => api.post('/hr/attendance/fill', { employeeId: employee.id, from: rows[0].day, to: rows[rows.length - 1].day }), null)
          if (r) reload()
        }}>پر کردن روزهای خالی با شیفت عادی</Button>
      </div>
      <div className="cards">
        <Stat label="مجموع برایند کار" value={sum('resultMinutes') / 60} unit="ساعت" />
        <Stat label="اضافه‌کاری" value={sum('overtimeMinutes') / 60} unit="ساعت" />
        <Stat label="کسر کار" value={sum('shortageMinutes') / 60} unit="ساعت" />
        <Stat label="مرخصی" value={sum('leaveMinutes') / 60} unit="ساعت" />
      </div>
      <div style={{ overflowX: 'auto' }}>
        <table className="ant-table" style={{ borderCollapse: 'collapse', fontSize: 13, minWidth: 1040, width: '100%' }}>
          <thead><tr style={{ background: '#014023', color: '#ffffff' }}>{['روز', 'نام شیفت', 'طول شیفت', 'تاریخ', 'زمان ورود ۱', 'زمان خروج ۱', 'زمان ورود ۲', 'زمان خروج ۲', 'اضافه‌کاری', 'کسر کار', 'مرخصی', 'برایند کار', ''].map((h) => <th key={h} style={{ padding: 6, textAlign: 'right', fontWeight: 600 }}>{h}</th>)}</tr></thead>
          <tbody>{rows.map((r) => <DayRow key={`${r.day}-${r.in1}-${r.out1}-${r.in2}-${r.out2}-${r.leaveMinutes}`} r={r} employeeId={employee.id} onSaved={reload} />)}</tbody>
        </table>
      </div>
    </>
  )
}

function LeaveForm({ employee, onSaved }) {
  const [form] = Form.useForm()
  const run = useAction()
  const type = Form.useWatch('type', form)
  const { data: balance, reload } = useFetch(`/hr/leaves/balance/${employee.id}`, [employee.id])
  const hourly = type?.endsWith('HOURLY')
  return (
    <>
      <div className="cards">
        <Stat label="مانده مرخصی" value={(balance?.remainingMinutes || 0) / 60} unit="ساعت" />
        <Stat label="استفاده‌شده امسال" value={(balance?.usedMinutes || 0) / 60} unit="ساعت" />
      </div>
      <Form form={form} layout="vertical" initialValues={{ fromDate: todayIso(), type: 'ENTITLED_DAILY' }}>
        <Space wrap align="start">
          <Form.Item name="type" label="نام مرخصی" rules={[{ required: true, message: 'الزامی' }]}><SelectBox allowClear={false} style={{ width: 190 }} options={Object.entries(LABELS.leave).map(([value, label]) => ({ value, label }))} /></Form.Item>
          <Form.Item name="fromDate" label={hourly ? 'تاریخ' : 'از تاریخ'} rules={[{ required: true, message: 'الزامی' }]}><JDate /></Form.Item>
          {!hourly && <Form.Item name="toDate" label="تا تاریخ"><JDate /></Form.Item>}
          {hourly && <Form.Item name="fromTime" label="از ساعت" rules={[{ required: true, message: 'الزامی' }]}><TimeField /></Form.Item>}
          {hourly && <Form.Item name="toTime" label="تا ساعت" rules={[{ required: true, message: 'الزامی' }]}><TimeField /></Form.Item>}
          <Form.Item name="note" label="توضیحات"><Input style={{ width: 240 }} /></Form.Item>
        </Space>
      </Form>
      <Button type="primary" onClick={async () => {
        const v = await form.validateFields()
        if (await run(() => api.post('/hr/leaves', { ...v, employeeId: employee.id }))) { form.resetFields(); reload(); onSaved?.() }
      }}>ثبت مرخصی</Button>
    </>
  )
}

function LeaveList({ employeeId, version }) {
  const perm = usePerm()
  const url = `/hr/leaves${employeeId ? `?employeeId=${employeeId}` : ''}`
  const { data, loading, reload } = useFetch(url, [employeeId, version])
  const run = useAction()
  const columns = [
    col('کد پرسنلی', 'employeeCode'), col('نام و نام خانوادگی', 'employeeName'), col('نام مرخصی', 'type', LABELS.leave),
    col('از تاریخ', 'fromDate', 'date'), col('تا تاریخ', 'toDate', 'date'), col('از ساعت', 'fromTime'), col('تا ساعت', 'toTime'), col('مقدار موثر', 'effectiveMinutes', 'minutes'),
    { title: 'وضعیت', dataIndex: 'status', render: (v, r) => (perm.admin ? (
      <Select size="small" value={v} style={{ width: 120 }} aria-label="وضعیت" onChange={async (s) => { await run(() => api.post(`/hr/leaves/${r.id}/decide`, { status: s })); reload() }}
        options={Object.entries(LABELS.approval).map(([value, label]) => ({ value, label }))} />
    ) : <Tag color={APPROVAL_COLORS[v]}>{LABELS.approval[v]}</Tag>) },
    col('تأییدکننده', 'decidedBy'), col('توضیحات', 'note'),
  ]
  return <DataTable title="مرخصی‌ها" columns={columns} rows={data} loading={loading} onReload={reload} />
}

function AdvanceForm({ employee, onSaved }) {
  const [form] = Form.useForm()
  const run = useAction()
  return (
    <>
      <Form form={form} layout="vertical" initialValues={{ requestDate: todayIso() }}>
        <Space wrap align="start">
          <Form.Item name="requestDate" label="تاریخ درخواست" rules={[{ required: true, message: 'الزامی' }]}><JDate /></Form.Item>
          <Form.Item name="requestedAmount" label="مبلغ" rules={[{ required: true, message: 'الزامی' }]}><MoneyInput /></Form.Item>
          <Form.Item name="description" label="توضیحات"><Input style={{ width: 300 }} /></Form.Item>
        </Space>
      </Form>
      <Button type="primary" onClick={async () => {
        const v = await form.validateFields()
        if (await run(() => api.post('/hr/advances', { ...v, employeeId: employee.id }))) { form.resetFields(); onSaved?.() }
      }}>ثبت مساعده</Button>
    </>
  )
}

function AdvanceDecision({ advance, onClose }) {
  const [form] = Form.useForm()
  const run = useAction()
  const boxes = useOptions('/master/cash-boxes')
  const banks = useOptions('/master/bank-accounts', (r) => `${r.bankName} ${r.accountNumber || ''}`)
  const sources = [...banks.map((b) => ({ value: `bank:${b.value}`, label: `بانک: ${b.label}` })), ...boxes.map((b) => ({ value: `box:${b.value}`, label: b.label }))]
  useEffect(() => { if (advance) { form.resetFields(); form.setFieldsValue({ approvedAmount: Number(advance.requestedAmount), docDate: todayIso() }) } }, [advance, form])
  return (
    <Modal open={!!advance} title="تأیید مساعده" okText="تأیید و پرداخت" cancelText="انصراف" onCancel={() => onClose(false)} destroyOnClose maskClosable={false}
      onOk={async () => {
        const v = await form.validateFields()
        const [k, id] = v.source.split(':')
        const r = await run(() => api.post(`/hr/advances/${advance.id}/decide`, { status: 'APPROVED', approvedAmount: v.approvedAmount, docDate: v.docDate, cashBoxId: k === 'box' ? Number(id) : undefined, bankAccountId: k === 'bank' ? Number(id) : undefined }))
        if (r) onClose(true)
      }}>
      <Form form={form} layout="vertical" style={{ marginTop: 12 }}>
        <p>مبلغ درخواستی: {money(advance?.requestedAmount)} ریال</p>
        <Form.Item name="approvedAmount" label="مبلغ تأییدشده" rules={[{ required: true, message: 'الزامی' }]}><MoneyInput style={{ width: 240 }} /></Form.Item>
        <Form.Item name="source" label="پرداخت از" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={sources} style={{ width: '100%' }} /></Form.Item>
        <Form.Item name="docDate" label="تاریخ پرداخت" rules={[{ required: true, message: 'الزامی' }]}><JDate /></Form.Item>
      </Form>
      <p style={{ color: '#4a4a4a', fontSize: 12.5 }}>این مبلغ یک‌بار از اولین فیش قطعی‌نشده از ماه پرداخت به بعد کسر می‌شود.</p>
    </Modal>
  )
}

function AdvanceList({ employeeId, version }) {
  const perm = usePerm()
  const url = `/hr/advances${employeeId ? `?employeeId=${employeeId}` : ''}`
  const { data, loading, reload } = useFetch(url, [employeeId, version])
  const run = useAction()
  const [deciding, setDeciding] = useState(null)
  const columns = [
    col('کد پرسنلی', 'employeeCode'), col('درخواست‌دهنده', 'employeeName'), col('تاریخ درخواست', 'requestDate', 'date'), col('مبلغ درخواستی', 'requestedAmount', 'money'), col('مبلغ تأییدشده', 'approvedAmount', 'money'), col('توضیحات', 'description'),
    { ...col('وضعیت', 'status', LABELS.approval), render: (v) => <Tag color={APPROVAL_COLORS[v]}>{LABELS.approval[v]}</Tag> },
    { title: 'کسر از حقوق', dataIndex: 'payrollItemId', noExport: true, render: (v, r) => (r.status === 'APPROVED' ? (v ? <Tag color="green">کسر شد</Tag> : <Tag>در انتظار حقوق</Tag>) : '') },
    { title: '', key: 'ops', noExport: true, render: (_, r) => (perm.admin && r.status === 'PENDING' ? (
      <Space size={4}>
        <Button size="small" type="primary" onClick={() => setDeciding(r)}>تأیید</Button>
        <Popconfirm title="این مساعده رد شود؟" okText="بله" cancelText="خیر" onConfirm={async () => { await run(() => api.post(`/hr/advances/${r.id}/decide`, { status: 'REJECTED' })); reload() }}><Button size="small" danger>عدم تأیید</Button></Popconfirm>
      </Space>
    ) : null) },
  ]
  return (
    <>
      <DataTable title="مساعده‌ها" columns={columns} rows={data} loading={loading} onReload={reload} />
      <AdvanceDecision advance={deciding} onClose={(c) => { setDeciding(null); if (c) reload() }} />
    </>
  )
}

function Profile({ id, onClose, onSaved }) {
  const { data: employee, reload } = useFetch(id ? `/hr/employees/${id}` : null, [id])
  const [version, setVersion] = useState(0)
  const bump = () => setVersion((v) => v + 1)
  return (
    <Drawer open={!!id} width={1120} title={employee ? `${employee.fullName} (کد ${employee.code})` : ''} onClose={onClose} destroyOnClose>
      {employee && (
        <Tabs destroyInactiveTabPane items={[
          { key: 'details', label: 'مشخصات', children: <Details employee={employee} onSaved={() => { reload(); onSaved() }} /> },
          { key: 'attendance', label: 'ساعت ورود و خروج', children: <Attendance employee={employee} /> },
          { key: 'leave', label: 'ثبت مرخصی', children: <LeaveForm employee={employee} onSaved={bump} /> },
          { key: 'leaves', label: 'مشاهده مرخصی', children: <LeaveList employeeId={employee.id} version={version} /> },
          { key: 'advance', label: 'ثبت مساعده', children: <AdvanceForm employee={employee} onSaved={bump} /> },
          { key: 'advances', label: 'مشاهده مساعده', children: <AdvanceList employeeId={employee.id} version={version} /> },
        ]} />
      )}
    </Drawer>
  )
}

export default function Personnel() {
  const branches = useOptions('/master/branches')
  const shifts = useOptions('/master/shifts')
  const [profileId, setProfileId] = useState(null)
  const [version, setVersion] = useState(0)
  const columns = [
    col('کد پرسنلی', 'code'), col('نام و نام خانوادگی', 'fullName'), col('کد ملی', 'nationalCode'), col('سمت', 'position'), col('شعبه', 'branchName'), col('شیفت', 'shiftName'),
    col('تلفن', 'phone'), col('شماره حساب', 'accountNumber'), col('شماره بیمه', 'insuranceNumber'), col('تاریخ استخدام', 'hireDate', 'date'), col('حقوق', 'baseSalary', 'money'),
    { title: 'پروفایل', key: 'p', noExport: true, render: (_, r) => <Button size="small" icon={<IdcardOutlined />} onClick={() => setProfileId(r.id)}>پروفایل</Button> },
  ]
  return (
    <>
      <Tabs destroyInactiveTabPane items={[
        { key: 'list', label: 'پرسنل', children: <CrudSection key={version} title="پرسنل" url="/hr/employees" columns={columns} fields={employeeFields(branches, shifts)} initial={{ active: true, insured: true, foreigner: false, children: 0, hireDate: todayIso() }} /> },
        { key: 'leaves', label: 'همه‌ی مرخصی‌ها', children: <LeaveList /> },
        { key: 'advances', label: 'همه‌ی مساعده‌ها', children: <AdvanceList /> },
      ]} />
      <Profile id={profileId} onClose={() => setProfileId(null)} onSaved={() => setVersion((v) => v + 1)} />
    </>
  )
}
