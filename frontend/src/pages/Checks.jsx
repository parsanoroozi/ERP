import { useEffect, useState } from 'react'
import { Button, Checkbox, Form, Input, Modal, Radio, Space, Table, Tabs, Tag, Timeline } from 'antd'
import { EyeOutlined, PlusOutlined } from '@ant-design/icons'
import DataTable, { col } from '../components/DataTable.jsx'
import { Attachments, MoneyInput, SelectBox } from '../components/Fields.jsx'
import JDate from '../components/JDate.jsx'
import { api } from '../lib/api.js'
import { useAction, useFetch, useOptions } from '../lib/hooks.js'
import { LABELS, jdate, money, todayIso } from '../lib/format.js'

const COLORS = { RECEIVED: 'blue', IN_BOX: 'blue', IN_COLLECTION: 'gold', SPENT: 'purple', CLEARED: 'green', BOUNCED: 'red', VOID: 'default', ISSUED: 'blue' }
const NEXT = {
  RECEIVED: ['IN_BOX', 'IN_COLLECTION', 'SPENT', 'CLEARED', 'BOUNCED', 'VOID'],
  IN_BOX: ['IN_COLLECTION', 'SPENT', 'CLEARED', 'BOUNCED', 'VOID'],
  IN_COLLECTION: ['IN_BOX', 'CLEARED', 'BOUNCED', 'VOID'],
  SPENT: ['BOUNCED'],
  ISSUED: ['CLEARED', 'BOUNCED', 'VOID'],
}

function CheckForm({ open, onClose }) {
  const [form] = Form.useForm()
  const run = useAction()
  const parties = useOptions('/parties', (r) => `${r.fullName} (${r.serial})`)
  const banks = useOptions('/master/bank-accounts', (r) => `${r.bankName} ${r.accountNumber || ''}`)
  const direction = Form.useWatch('direction', form)
  const partyId = Form.useWatch('partyId', form)
  const { data: invoices } = useFetch(partyId ? `/invoices?partyId=${partyId}&openOnly=true` : null, [partyId])
  useEffect(() => { if (open) { form.resetFields(); form.setFieldsValue({ direction: 'RECEIVED', issueDate: todayIso() }) } }, [open, form])
  return (
    <Modal open={open} title="ثبت چک" width={820} okText="ثبت" cancelText="انصراف" onCancel={() => onClose(false)} destroyOnClose maskClosable={false}
      onOk={async () => { const v = await form.validateFields(); if (await run(() => api.post('/checks', v))) onClose(true) }}>
      <Form form={form} layout="vertical" style={{ marginTop: 12 }}>
        <Form.Item name="direction" label="نوع"><Radio.Group optionType="button" options={[{ value: 'RECEIVED', label: 'دریافتی' }, { value: 'ISSUED', label: 'پرداختی' }]} /></Form.Item>
        <Space wrap align="start">
          <Form.Item name="partyId" label="طرف حساب" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={parties} style={{ width: 260 }} onChange={() => form.setFieldValue('invoiceId', undefined)} /></Form.Item>
          <Form.Item name="invoiceId" label="فاکتور (اختیاری)">
            <SelectBox style={{ width: 300 }} notFoundContent="فاکتور بازی نیست" options={(invoices || []).filter((i) => i.kind === (direction === 'RECEIVED' ? 'SALE' : 'PURCHASE')).map((i) => ({ value: i.id, label: `${LABELS.invoiceKind[i.kind]} ${i.number} | مانده ${money(i.remaining)}` }))} />
          </Form.Item>
          <Form.Item name="checkNumber" label="شماره چک" rules={[{ required: true, message: 'الزامی' }]}><Input dir="ltr" style={{ width: 170 }} /></Form.Item>
          <Form.Item name="amount" label="مبلغ" rules={[{ required: true, message: 'الزامی' }]}><MoneyInput /></Form.Item>
          <Form.Item name="issueDate" label="تاریخ صدور"><JDate /></Form.Item>
          <Form.Item name="dueDate" label="تاریخ سررسید" rules={[{ required: true, message: 'الزامی' }]}><JDate /></Form.Item>
          <Form.Item name="bankName" label="بانک چک"><Input style={{ width: 130 }} /></Form.Item>
          {direction === 'ISSUED' && <Form.Item name="bankAccountId" label="حساب بانکی ما"><SelectBox options={banks} /></Form.Item>}
          <Form.Item name="drawer" label="صادرکننده"><Input style={{ width: 170 }} /></Form.Item>
          <Form.Item name="payee" label="دریافت‌کننده"><Input style={{ width: 170 }} /></Form.Item>
          <Form.Item name="description" label="توضیحات"><Input style={{ width: 280 }} /></Form.Item>
        </Space>
      </Form>
    </Modal>
  )
}

function StatusModal({ check, onClose }) {
  const [form] = Form.useForm()
  const run = useAction()
  const banks = useOptions('/master/bank-accounts', (r) => `${r.bankName} ${r.accountNumber || ''}`)
  const parties = useOptions('/parties?role=supplier', (r) => `${r.fullName} (${r.serial})`)
  const status = Form.useWatch('status', form)
  const endorsedPartyId = Form.useWatch('endorsedPartyId', form)
  const { data: invoices } = useFetch(endorsedPartyId ? `/invoices?partyId=${endorsedPartyId}&kind=PURCHASE&openOnly=true` : null, [endorsedPartyId])
  useEffect(() => { if (check) { form.resetFields(); form.setFieldsValue({ docDate: todayIso(), bankAccountId: check.bankAccountId }) } }, [check, form])
  return (
    <Modal open={!!check} title={check ? `تغییر وضعیت چک ${check.checkNumber}` : ''} okText="ثبت" cancelText="انصراف" onCancel={() => onClose(false)} destroyOnClose maskClosable={false}
      onOk={async () => { const v = await form.validateFields(); if (await run(() => api.post(`/checks/${check.id}/status`, v))) onClose(true) }}>
      <Form form={form} layout="vertical" style={{ marginTop: 12 }}>
        <Form.Item name="status" label="وضعیت جدید" rules={[{ required: true, message: 'الزامی' }]}>
          <SelectBox allowClear={false} options={(NEXT[check?.status] || []).map((s) => ({ value: s, label: LABELS.check[s] }))} style={{ width: '100%' }} />
        </Form.Item>
        <Form.Item name="docDate" label="تاریخ" rules={[{ required: true, message: 'الزامی' }]}><JDate /></Form.Item>
        {(status === 'CLEARED' || status === 'IN_COLLECTION') && (
          <Form.Item name="bankAccountId" label={check?.direction === 'RECEIVED' ? 'حسابی که چک در آن خوابانده شده' : 'حساب پرداخت‌کننده'} rules={status === 'CLEARED' ? [{ required: true, message: 'الزامی' }] : undefined}>
            <SelectBox options={banks} style={{ width: '100%' }} />
          </Form.Item>
        )}
        {status === 'SPENT' && (
          <>
            <Form.Item name="endorsedPartyId" label="تأمین‌کننده‌ی دریافت‌کننده" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={parties} style={{ width: '100%' }} /></Form.Item>
            <Form.Item name="endorsedInvoiceId" label="بابت فاکتور خرید (اختیاری)">
              <SelectBox style={{ width: '100%' }} options={(invoices || []).map((i) => ({ value: i.id, label: `${i.number} | مانده ${money(i.remaining)}` }))} />
            </Form.Item>
          </>
        )}
        {status === 'BOUNCED' && <p style={{ color: '#b4472b', fontSize: 12.5 }}>مبلغ دوباره به بدهی طرف حساب اضافه و پرداخت فاکتور مرتبط باطل می‌شود.</p>}
        <Form.Item name="note" label="توضیحات"><Input /></Form.Item>
      </Form>
    </Modal>
  )
}

function CheckDetail({ id, onClose }) {
  const { data: c } = useFetch(id ? `/checks/${id}` : null, [id])
  return (
    <Modal open={!!id} footer={null} onCancel={onClose} width={640} title={c ? `چک ${c.checkNumber}` : ''}>
      {c && (
        <div className="doc">
          <div className="meta">
            <div>کد سریال: {c.serial}</div>
            <div>نوع: {c.direction === 'RECEIVED' ? 'دریافتی' : 'پرداختی'}</div>
            <div>طرف حساب: {c.partyName}</div>
            <div>مبلغ: {money(c.amount)} ریال</div>
            <div>تاریخ صدور: {jdate(c.issueDate)}</div>
            <div>سررسید: {jdate(c.dueDate)}</div>
            <div>بانک: {c.bankName}</div>
            <div>صادرکننده: {c.drawer}</div>
            <div>دریافت‌کننده: {c.payee}</div>
            <div>فاکتور: {c.invoiceNumber}</div>
            <div>عطف انبار: {c.lotRefs}</div>
            <div>کد سند حسابداری: {c.voucherNumber}</div>
            {c.depositBank && <div>حساب بانکی: {c.depositBank}</div>}
            {c.endorsedPartyName && <div>خرج شده به: {c.endorsedPartyName}</div>}
          </div>
          <div className="section-title">تاریخچه</div>
          <Timeline items={c.history.map((h) => ({ color: COLORS[h.toStatus], children: <>{jdate(h.docDate)} | {LABELS.check[h.toStatus]} | {h.createdBy}{h.voucherNumber ? ` | سند ${h.voucherNumber}` : ''}{h.note ? ` | ${h.note}` : ''}</> }))} />
          <Attachments ownerType="check" ownerId={c.id} />
        </div>
      )}
    </Modal>
  )
}

function ByParty({ direction }) {
  const { data, loading, reload } = useFetch(`/checks/by-party?direction=${direction}`, [direction])
  return <DataTable title="مانده چک به تفکیک شخص" rowKey="partyId" rows={data} loading={loading} onReload={reload} columns={[
    col('کد سریال', 'serial'), col('نام و نام خانوادگی', 'fullName'), col('شماره تماس', 'phone'), col('تعداد چک', 'checkCount', 'int'),
    col('چک‌های پاس شده', 'clearedNumbers'), col('چک‌های برگشتی', 'bouncedNumbers'), col('مبلغ مانده', 'remaining', 'money'),
  ]} />
}

export default function Checks() {
  const [direction, setDirection] = useState('RECEIVED')
  const [openOnly, setOpenOnly] = useState(false)
  const { data, loading, reload } = useFetch(`/checks?direction=${direction}&openOnly=${openOnly}`, [direction, openOnly])
  const [formOpen, setFormOpen] = useState(false)
  const [changing, setChanging] = useState(null)
  const [viewId, setViewId] = useState(null)
  const columns = [
    col('کد سریال', 'serial'),
    col('عطف انبار', 'lotRefs'),
    col('کد سند', 'voucherNumber'),
    col('تاریخ صدور', 'issueDate', 'date'),
    col('تاریخ سررسید', 'dueDate', 'date'),
    col('صادرکننده', 'drawer'),
    col('دریافت‌کننده', 'payee'),
    col('نام و نام خانوادگی', 'partyName'),
    col('بانک', 'bankName'),
    col('شماره چک', 'checkNumber'),
    col('مبلغ', 'amount', 'money'),
    { ...col('وضعیت', 'status', LABELS.check), render: (v) => <Tag color={COLORS[v]}>{LABELS.check[v]}</Tag> },
    col('فاکتور', 'invoiceNumber'),
    { title: '', key: 'ops', noExport: true, render: (_, r) => (
      <Space size={4}>
        {NEXT[r.status] && <Button size="small" onClick={() => setChanging(r)}>تغییر وضعیت</Button>}
        <Button size="small" icon={<EyeOutlined />} aria-label="مشاهده" onClick={() => setViewId(r.id)} />
      </Space>
    ) },
  ]
  return (
    <>
      <h1 className="page-title">مدیریت چک</h1>
      <Tabs activeKey={direction} onChange={setDirection} items={[{ key: 'RECEIVED', label: 'چک‌های دریافتی' }, { key: 'ISSUED', label: 'چک‌های پرداختی' }]} />
      <DataTable title="چک‌ها" columns={columns} rows={data} loading={loading} onReload={reload}
        extra={<>
          <Button type="primary" icon={<PlusOutlined />} onClick={() => setFormOpen(true)}>ثبت چک</Button>
          <Checkbox checked={openOnly} onChange={(e) => setOpenOnly(e.target.checked)}>فقط چک‌های باز</Checkbox>
        </>} />
      <div className="section-title">مانده به تفکیک شخص (پاس‌شده‌ها نمایش داده نمی‌شوند)</div>
      <ByParty direction={direction} key={`${direction}-${data?.length}`} />
      <CheckForm open={formOpen} onClose={(c) => { setFormOpen(false); if (c) reload() }} />
      <StatusModal check={changing} onClose={(c) => { setChanging(null); if (c) reload() }} />
      <CheckDetail id={viewId} onClose={() => setViewId(null)} />
    </>
  )
}
