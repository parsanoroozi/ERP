import { useEffect, useState } from 'react'
import { Alert, Button, Form, Input, Modal, Popconfirm, Select, Space, Tabs, Tag } from 'antd'
import { FileExcelOutlined, PrinterOutlined } from '@ant-design/icons'
import DataTable, { col, exportExcel } from '../components/DataTable.jsx'
import { MoneyInput, PrintButton, QtyInput, SelectBox, Stat } from '../components/Fields.jsx'
import JDate from '../components/JDate.jsx'
import { api } from '../lib/api.js'
import { useAction, useFetch, useOptions, usePerm } from '../lib/hooks.js'
import { MONTHS, currentJalali, faDigits, jdate, minutesToHours, money, todayIso } from '../lib/format.js'
import PrintHeader from '../components/PrintHeader.jsx'

function Payslip({ id, onClose }) {
  const { data: i } = useFetch(id ? `/payroll/items/${id}` : null, [id])
  const Row = ({ label, value }) => <tr><td>{label}</td><td style={{ textAlign: 'left' }}>{money(value)}</td></tr>
  return (
    <Modal open={!!id} destroyOnClose onCancel={onClose} width={760} footer={<Space className="no-print"><PrintButton disabled={!i} /><Button onClick={onClose}>بستن</Button></Space>}>
      {i && (
        <div className="print-area doc payslip">
          <PrintHeader />
          <h2>فیش حقوقی {MONTHS[i.jalaliMonth - 1]} {faDigits(i.jalaliYear)}</h2>
          <div className="meta">
            <div>نام: {i.fullName}</div>
            <div>کد پرسنلی: {i.code}</div>
            <div>کد ملی: {i.nationalCode}</div>
            <div>سمت: {i.position}</div>
            <div>شعبه: {i.branchName}</div>
            <div>شماره حساب: {i.accountNumber}</div>
            <div>شماره بیمه: {i.insuranceNumber}</div>
            <div>روزهای حضور: {faDigits(i.presentDays)}</div>
            <div>ساعت موظف: {minutesToHours(i.expectedMinutes)}</div>
            <div>برایند کار: {minutesToHours(i.resultMinutes)}</div>
            <div>اضافه‌کاری: {minutesToHours(i.overtimeMinutes)}</div>
            <div>کسر کار: {minutesToHours(i.shortageMinutes)}</div>
            <div>مرخصی: {minutesToHours(i.leaveMinutes)}</div>
          </div>
          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 12 }}>
            <table>
              <thead><tr><th colSpan={2}>مزایا (ریال)</th></tr></thead>
              <tbody>
                <Row label="حقوق پایه" value={i.baseSalary} />
                <Row label="حق مسکن" value={i.housing} />
                <Row label="بن خواربار" value={i.food} />
                <Row label="حق اولاد" value={i.child} />
                <Row label="حق تأهل" value={i.marriageAllowance} />
                <Row label="سنوات ماهانه" value={i.seniorityAllowance} />
                <Row label="اضافه‌کاری" value={i.overtimeAmount} />
                <Row label="تسویه مرخصی" value={i.leavePayout} />
                {Number(i.bonus) > 0 && <Row label="عیدی و پاداش" value={i.bonus} />}
                {Number(i.severance) > 0 && <Row label="سنوات" value={i.severance} />}
                {Number(i.otherAddition) > 0 && <Row label="سایر مزایا" value={i.otherAddition} />}
                <tr><th>جمع مزایا</th><th style={{ textAlign: 'left' }}>{money(i.gross)}</th></tr>
              </tbody>
            </table>
            <table>
              <thead><tr><th colSpan={2}>کسورات (ریال)</th></tr></thead>
              <tbody>
                <Row label="کسر کار" value={i.shortageAmount} />
                <Row label="بیمه سهم کارمند" value={i.insuranceEmployee} />
                <Row label="مالیات" value={i.tax} />
                <Row label="نهار" value={i.lunch} />
                <Row label="مساعده" value={i.advance} />
                {Number(i.otherDeduction) > 0 && <Row label="سایر کسورات" value={i.otherDeduction} />}
                <tr><th>جمع کسورات</th><th style={{ textAlign: 'left' }}>{money(Number(i.shortageAmount) + Number(i.insuranceEmployee) + Number(i.tax) + Number(i.lunch) + Number(i.advance) + Number(i.otherDeduction))}</th></tr>
              </tbody>
            </table>
          </div>
          <h3 style={{ textAlign: 'center', marginTop: 16 }}>مانده پرداختی: {money(i.net)} ریال</h3>
          <div className="sign"><span>امضای کارمند</span><span>امضای حسابدار</span></div>
        </div>
      )}
    </Modal>
  )
}

const EDIT_ADDITIONS = [['baseSalary', 'حقوق پایه'], ['housing', 'حق مسکن'], ['food', 'بن خواربار'], ['child', 'حق اولاد'], ['marriageAllowance', 'حق تأهل'], ['seniorityAllowance', 'سنوات ماهانه'], ['overtimeAmount', 'مبلغ اضافه‌کاری'], ['leavePayout', 'تسویه مرخصی'],
  ['bonus', 'عیدی و پاداش'], ['severance', 'سنوات'], ['otherAddition', 'سایر مزایا']]
const EDIT_DEDUCTIONS = [['shortageAmount', 'مبلغ کسر کار'], ['insuranceEmployee', 'بیمه سهم کارمند'], ['tax', 'مالیات'], ['lunch', 'نهار'], ['otherDeduction', 'سایر کسورات']]

/** Every amount on a draft row can be typed by hand. The totals shown are only the sum of what is typed. */
function ItemEdit({ item, onClose }) {
  const [form] = Form.useForm()
  const action = useAction()
  useEffect(() => { if (item) { form.resetFields(); form.setFieldsValue(item) } }, [item, form])
  const v = Form.useWatch([], form) || {}
  const sum = (keys) => keys.reduce((s, [k]) => s + (Number(v[k]) || 0), 0)
  const gross = sum(EDIT_ADDITIONS)
  const deductions = sum(EDIT_DEDUCTIONS) + Number(item?.advance || 0)
  const grid = { display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(190px, 1fr))', gap: '0 14px' }
  const field = ([key, label]) => <Form.Item key={key} name={key} label={label} style={{ marginBottom: 10 }}><MoneyInput style={{ width: '100%' }} /></Form.Item>
  return (
    <Modal open={!!item} title={item ? `ویرایش دستی حقوق ${item.fullName}` : ''} width={860} destroyOnClose maskClosable={false} onCancel={() => onClose(false)}
      footer={<Space>
        {item?.manual && <Popconfirm title="مقدارهای دستی پاک و این ردیف دوباره محاسبه شود؟" okText="بله" cancelText="خیر"
          onConfirm={async () => { if (await action(() => api.post(`/payroll/items/${item.id}/reset`), 'دوباره محاسبه شد')) onClose(true) }}><Button danger>برگشت به محاسبه‌ی خودکار</Button></Popconfirm>}
        <Button onClick={() => onClose(false)}>انصراف</Button>
        <Button type="primary" onClick={async () => { const values = await form.validateFields(); if (await action(() => api.put(`/payroll/items/${item.id}`, values), 'ذخیره شد')) onClose(true) }}>ذخیره</Button>
      </Space>}>
      <Form form={form} layout="vertical" style={{ marginTop: 12 }}>
        <div className="section-title">مزایا</div>
        <div style={grid}>{EDIT_ADDITIONS.map(field)}</div>
        <div className="section-title">کسورات</div>
        <div style={grid}>
          {EDIT_DEDUCTIONS.map(field)}
          <Form.Item label="مساعده (از درخواست‌های تأییدشده)" style={{ marginBottom: 10 }}>{money(item?.advance)} ریال</Form.Item>
        </div>
        <div className="section-title">سهم کارفرما</div>
        <div style={grid}>{field(['insuranceEmployer', 'بیمه سهم کارفرما'])}</div>
        <Form.Item name="note" label="توضیح"><Input /></Form.Item>
        <p style={{ fontWeight: 700 }}>جمع مزایا: {money(gross)} | جمع کسورات: {money(deductions)} | مانده پرداختی: {money(gross - deductions)} ریال</p>
        <p style={{ color: '#4a4a4a', fontSize: 12.5 }}>ردیفی که دستی ویرایش شود با «محاسبه حقوق این ماه» عوض نمی‌شود.</p>
      </Form>
    </Modal>
  )
}

function PayModal({ run: payrollRun, onClose }) {
  const [form] = Form.useForm()
  const action = useAction()
  const boxes = useOptions('/master/cash-boxes')
  const banks = useOptions('/master/bank-accounts', (r) => `${r.bankName} ${r.accountNumber || ''}`)
  const sources = [...banks.map((b) => ({ value: `bank:${b.value}`, label: `بانک: ${b.label}` })), ...boxes.map((b) => ({ value: `box:${b.value}`, label: b.label }))]
  useEffect(() => { if (payrollRun) { form.resetFields(); form.setFieldsValue({ docDate: todayIso() }) } }, [payrollRun, form])
  return (
    <Modal open={!!payrollRun} title="پرداخت حقوق" okText="ثبت پرداخت" cancelText="انصراف" onCancel={() => onClose(false)} destroyOnClose maskClosable={false}
      onOk={async () => {
        const v = await form.validateFields()
        const [k, id] = v.source.split(':')
        if (await action(() => api.post(`/payroll/runs/${payrollRun.id}/pay`, { docDate: v.docDate, cashBoxId: k === 'box' ? Number(id) : undefined, bankAccountId: k === 'bank' ? Number(id) : undefined }))) onClose(true)
      }}>
      <Form form={form} layout="vertical" style={{ marginTop: 12 }}>
        <Form.Item name="source" label="پرداخت از" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={sources} style={{ width: '100%' }} /></Form.Item>
        <Form.Item name="docDate" label="تاریخ" rules={[{ required: true, message: 'الزامی' }]}><JDate /></Form.Item>
      </Form>
    </Modal>
  )
}

function Runs() {
  const now = currentJalali()
  const perm = usePerm()
  const [period, setPeriod] = useState({ year: now.jy, month: now.jm })
  const { data: runs, loading, reload } = useFetch('/payroll/runs')
  const [activeId, setActiveId] = useState(null)
  const { data: run, reload: reloadRun } = useFetch(activeId ? `/payroll/runs/${activeId}` : null, [activeId])
  const [slip, setSlip] = useState(null)
  const [editing, setEditing] = useState(null)
  const [paying, setPaying] = useState(null)
  const action = useAction()
  useEffect(() => { if (!activeId && runs?.length) setActiveId(runs[0].id) }, [runs, activeId])
  const years = Array.from({ length: 5 }, (_, i) => now.jy - 2 + i)
  const itemColumns = [
    col('کد پرسنلی', 'code'), col('نام و نام خانوادگی', 'fullName'), col('کد ملی', 'nationalCode'), col('شماره حساب', 'accountNumber'), col('نام شعبه', 'branchName'),
    col('مجموع ساعت کاری', 'expectedMinutes', 'minutes'), col('برایند کار', 'resultMinutes', 'minutes'), col('اضافه‌کاری', 'overtimeMinutes', 'minutes'), col('کسر کار', 'shortageMinutes', 'minutes'), col('مرخصی', 'leaveMinutes', 'minutes'),
    col('حقوق پایه', 'baseSalary', 'money'), col('مسکن', 'housing', 'money'), col('بن', 'food', 'money'), col('حق اولاد', 'child', 'money'), col('حق تأهل', 'marriageAllowance', 'money'), col('سنوات ماهانه', 'seniorityAllowance', 'money'), col('مبلغ اضافه‌کاری', 'overtimeAmount', 'money'), col('عیدی و پاداش', 'bonus', 'money'), col('سنوات', 'severance', 'money'), col('سایر مزایا', 'otherAddition', 'money'), col('تسویه مرخصی', 'leavePayout', 'money'), col('جمع مزایا', 'gross', 'money'),
    col('مبلغ کسر کار', 'shortageAmount', 'money'), col('کسورات بیمه', 'insuranceEmployee', 'money'), col('مالیات', 'tax', 'money'), col('کسورات نهار', 'lunch', 'money'), col('مساعده', 'advance', 'money'), col('سایر کسورات', 'otherDeduction', 'money'), col('مانده پرداختی', 'net', 'money'),
    { title: 'دستی', dataIndex: 'manual', noExport: true, render: (m) => (m ? <Tag color="gold">دستی</Tag> : '') },
    { title: 'فیش', key: 's', noExport: true, render: (_, r) => (
      <Space size={4}>
        {run?.status === 'DRAFT' && <Button size="small" onClick={() => setEditing(r)}>ویرایش دستی</Button>}
        <Button size="small" icon={<PrinterOutlined />} aria-label="فیش حقوقی" onClick={() => setSlip(r.id)} />
      </Space>
    ) },
  ]
  const items = run?.items || []
  const exportBank = () => exportExcel(`پرداخت گروهی ${run.jalaliMonth}-${run.jalaliYear}`, [col('نام و نام خانوادگی', 'fullName'), col('کد ملی', 'nationalCode'), col('نام بانک', 'bankName'), col('شماره حساب', 'accountNumber'), col('شماره شبا', 'sheba'), col('مبلغ', 'net', 'money')], items)
  const exportInsurance = () => exportExcel(`لیست بیمه ${run.jalaliMonth}-${run.jalaliYear}`, [col('شماره بیمه', 'insuranceNumber'), col('نام و نام خانوادگی', 'fullName'), col('نام پدر', 'fatherName'), col('کد ملی', 'nationalCode'), col('سمت', 'position'), col('تاریخ استخدام', 'hireDate', 'date'), col('روزهای حضور', 'presentDays', 'int'), col('حقوق پایه', 'baseSalary', 'money'), col('مسکن', 'housing', 'money'), col('بن', 'food', 'money'), col('اضافه‌کاری', 'overtimeAmount', 'money'), col('بیمه سهم کارمند', 'insuranceEmployee', 'money'), col('بیمه سهم کارفرما', 'insuranceEmployer', 'money')], items)
  return (
    <>
      <div className="toolbar">
        <Select value={period.month} onChange={(m) => setPeriod({ ...period, month: m })} style={{ width: 120 }} options={MONTHS.map((label, i) => ({ value: i + 1, label }))} aria-label="ماه" />
        <Select value={period.year} onChange={(y) => setPeriod({ ...period, year: y })} style={{ width: 90 }} options={years.map((y) => ({ value: y, label: faDigits(y) }))} aria-label="سال" />
        <Button type="primary" onClick={async () => { const r = await action(() => api.post('/payroll/runs', period), 'محاسبه شد'); if (r) { await reload(); setActiveId(r.id); reloadRun() } }}>محاسبه حقوق این ماه</Button>
        {(runs || []).length > 0 && <SelectBox placeholder="محاسبه‌های قبلی" value={activeId} onChange={setActiveId} allowClear={false} style={{ width: 200 }} options={(runs || []).map((r) => ({ value: r.id, label: `${MONTHS[r.jalaliMonth - 1]} ${faDigits(r.jalaliYear)} ${r.status === 'FINAL' ? '(قطعی)' : '(پیش‌نویس)'}` }))} />}
      </div>
      {run && (
        <>
          <div className="cards">
            <Stat label="جمع مزایا" value={items.reduce((s, i) => s + Number(i.gross), 0)} />
            <Stat label="جمع کسورات بیمه و مالیات" value={items.reduce((s, i) => s + Number(i.insuranceEmployee) + Number(i.tax), 0)} />
            <Stat label="جمع مانده پرداختی" value={items.reduce((s, i) => s + Number(i.net), 0)} color="#014023" />
          </div>
          <Space wrap style={{ marginBottom: 12 }}>
            {run.status === 'FINAL' ? <Tag color="green">قطعی شده</Tag> : <Tag color="gold">پیش‌نویس</Tag>}
            {run.status === 'DRAFT' && (
              <Popconfirm title="بعد از قطعی شدن، سند حسابداری ثبت می‌شود و محاسبه‌ی دوباره ممکن نیست. ادامه می‌دهید؟" okText="بله" cancelText="خیر"
                onConfirm={async () => { if (await action(() => api.post(`/payroll/runs/${run.id}/finalize`), 'قطعی شد')) { reload(); reloadRun() } }}>
                <Button type="primary">قطعی کردن و ثبت سند</Button>
              </Popconfirm>
            )}
            {run.status === 'FINAL' && <Button onClick={() => setPaying(run)}>پرداخت حقوق</Button>}
            <Button icon={<FileExcelOutlined />} onClick={exportBank}>فایل پرداخت گروهی بانک</Button>
            <Button icon={<FileExcelOutlined />} onClick={exportInsurance}>لیست بیمه</Button>
          </Space>
          <DataTable stickyScroll title={`حقوق ${MONTHS[run.jalaliMonth - 1]} ${run.jalaliYear}`} columns={itemColumns} rows={items} loading={loading} onReload={reloadRun} />
        </>
      )}
      <ItemEdit item={editing} onClose={(c) => { setEditing(null); if (c) { reload(); reloadRun() } }} />
      {slip && <Payslip key={slip} id={slip} onClose={() => setSlip(null)} />}
      <PayModal run={paying} onClose={(c) => { setPaying(null); if (c) reload() }} />
    </>
  )
}

function Config() {
  const perm = usePerm()
  const { data, reload } = useFetch('/payroll/config')
  const [form] = Form.useForm()
  const action = useAction()
  const [year, setYear] = useState(currentJalali().jy)
  const row = (data || []).find((c) => c.jalaliYear === year)
  useEffect(() => {
    form.resetFields()
    if (row) form.setFieldsValue({ ...row, taxBrackets: typeof row.taxBrackets === 'string' ? row.taxBrackets : JSON.stringify(row.taxBrackets) })
  }, [row, form])
  return (
    <>
      {row?.provisional && <Alert type="warning" showIcon style={{ marginBottom: 12 }} message="این اعداد پیش‌فرض‌اند" description="نرخ‌ها و مبالغ قانونی این سال را وارد و ذخیره کنید. هر ردیف حقوق را هم می‌توانید بعد از محاسبه دستی ویرایش کنید." />}
      <Space style={{ marginBottom: 12 }}>
        سال: <Select value={year} onChange={setYear} style={{ width: 100 }} aria-label="سال" options={[year - 1, year, year + 1].map((y) => ({ value: y, label: faDigits(y) }))} />
        {!row && <span style={{ color: '#4a4a4a' }}>برای این سال هنوز چیزی ثبت نشده است</span>}
      </Space>
      <Form form={form} layout="vertical" disabled={!perm.admin}>
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(210px, 1fr))', gap: '0 14px' }}>
          <Form.Item name="monthlyHours" label="ساعت پایه‌ی ماهانه برای محاسبه ساعتی"><QtyInput min={0} /></Form.Item>
          <Form.Item name="overtimeFactor" label="ضریب اضافه‌کاری"><QtyInput min={0} /></Form.Item>
          <Form.Item name="housingAllowance" label="حق مسکن ماهانه"><MoneyInput /></Form.Item>
          <Form.Item name="foodAllowance" label="بن خواربار ماهانه"><MoneyInput /></Form.Item>
          <Form.Item name="childAllowance" label="حق اولاد برای هر فرزند"><MoneyInput /></Form.Item>
          <Form.Item name="marriageAllowance" label="حق تأهل ماهانه (کارمند متأهل)"><MoneyInput /></Form.Item>
          <Form.Item name="seniorityAllowance" label="سنوات ماهانه (همه کارکنان)"><MoneyInput /></Form.Item>
          <Form.Item name="insuranceEmployeeRate" label="نرخ بیمه سهم کارمند" extra="مثلاً 0.07"><QtyInput min={0} /></Form.Item>
          <Form.Item name="insuranceEmployerRate" label="نرخ بیمه سهم کارفرما" extra="مثلاً 0.23"><QtyInput min={0} /></Form.Item>
          <Form.Item name="insuranceCeiling" label="سقف مبنای بیمه"><MoneyInput /></Form.Item>
          <Form.Item name="lunchPerDay" label="کسر نهار هر روز حضور"><MoneyInput /></Form.Item>
          <Form.Item name="taxExemptMonthly" label="معافیت مالیاتی ماهانه"><MoneyInput /></Form.Item>
        </div>
        <Form.Item name="taxBrackets" label="جدول مالیات ماهانه" extra='مثال: [{"upTo": 1000000000, "rate": 0.1}, {"upTo": null, "rate": 0.15}]'><Input.TextArea dir="ltr" rows={3} /></Form.Item>
        {perm.admin && <Button type="primary" onClick={async () => {
          const v = await form.validateFields()
          if (await action(() => api.put(`/payroll/config/${year}`, v), 'ذخیره شد')) reload()
        }}>ذخیره تنظیمات حقوق</Button>}
      </Form>
    </>
  )
}

export default function Payroll() {
  return (
    <>
      <Tabs destroyInactiveTabPane items={[
        { key: 'runs', label: 'حقوق ماهانه', children: <Runs /> },
        { key: 'config', label: 'تنظیمات حقوق سال', children: <Config /> },
      ]} />
    </>
  )
}
