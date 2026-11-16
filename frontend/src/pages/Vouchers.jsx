import { useEffect, useState } from 'react'
import { Alert, Button, Checkbox, Drawer, Form, Input, Modal, Popconfirm, Space, Table, Tag } from 'antd'
import { DeleteOutlined, EyeOutlined, PlusOutlined } from '@ant-design/icons'
import DataTable, { col } from '../components/DataTable.jsx'
import { MoneyInput, PrintButton, SelectBox } from '../components/Fields.jsx'
import JDate from '../components/JDate.jsx'
import { api } from '../lib/api.js'
import { useAction, useFetch, useOptions } from '../lib/hooks.js'
import { LABELS, jdate, money, todayIso } from '../lib/format.js'
import PrintHeader from '../components/PrintHeader.jsx'

function VoucherForm({ open, correcting, onClose }) {
  const [form] = Form.useForm()
  const run = useAction()
  const accounts = useOptions('/master/accounts', (r) => `${r.code} ${r.name}`, (r) => r.active && r.level !== 'KOL')
  const centers = useOptions('/master/cost-centers')
  const parties = useOptions('/parties', (r) => `${r.fullName} (${r.serial})`)
  useEffect(() => {
    if (!open) return
    form.resetFields()
    if (correcting) form.setFieldsValue({ docDate: correcting.docDate, description: correcting.description, lines: correcting.lines.map((l) => ({ accountId: l.accountId, partyId: l.partyId, costCenterId: l.costCenterId, description: l.description, debit: Number(l.debit) || undefined, credit: Number(l.credit) || undefined })) })
    else form.setFieldsValue({ docDate: todayIso(), lines: [{}, {}] })
  }, [open, correcting, form])
  const lines = Form.useWatch('lines', form) || []
  const dr = lines.reduce((s, l) => s + (Number(l?.debit) || 0), 0)
  const cr = lines.reduce((s, l) => s + (Number(l?.credit) || 0), 0)
  return (
    <Drawer open={open} width={1050} title={correcting ? `سند اصلاحی برای سند ${correcting.number}` : 'ثبت سند حسابداری'} onClose={() => onClose(null)} destroyOnClose maskClosable={false}
      extra={<Button type="primary" disabled={dr !== cr || dr === 0} onClick={async () => {
        const v = await form.validateFields()
        const r = await run(() => (correcting ? api.post(`/accounting/vouchers/${correcting.id}/correct`, v) : api.post('/accounting/vouchers', v)))
        if (r) onClose(r.id)
      }}>ثبت سند</Button>}>
      <Form form={form} layout="vertical">
        <Space wrap align="start">
          <Form.Item name="docDate" label="تاریخ" rules={[{ required: true, message: 'الزامی' }]}><JDate /></Form.Item>
          <Form.Item name="description" label="شرح سند"><Input style={{ width: 420 }} /></Form.Item>
        </Space>
        <Form.List name="lines">
          {(fields, { add, remove }) => (
            <>
              {fields.map(({ key, name }) => (
                <div className="line-row" key={key}>
                  <Form.Item name={[name, 'accountId']} label="حساب" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={accounts} style={{ width: 240 }} /></Form.Item>
                  <Form.Item name={[name, 'partyId']} label="تفصیلی (طرف حساب)"><SelectBox options={parties} style={{ width: 180 }} /></Form.Item>
                  <Form.Item name={[name, 'costCenterId']} label="مرکز هزینه"><SelectBox options={centers} style={{ width: 120 }} /></Form.Item>
                  <Form.Item name={[name, 'description']} label="شرح"><Input style={{ width: 140 }} /></Form.Item>
                  <Form.Item name={[name, 'debit']} label="بدهکار"><MoneyInput addonAfter={null} style={{ width: 130 }} /></Form.Item>
                  <Form.Item name={[name, 'credit']} label="بستانکار"><MoneyInput addonAfter={null} style={{ width: 130 }} /></Form.Item>
                  <Form.Item label=" "><Button type="text" danger icon={<DeleteOutlined />} aria-label="حذف ردیف" onClick={() => remove(name)} /></Form.Item>
                </div>
              ))}
              <Button icon={<PlusOutlined />} onClick={() => add({})}>افزودن ردیف</Button>
            </>
          )}
        </Form.List>
      </Form>
      <div style={{ marginTop: 14, fontWeight: 700 }}>
        جمع بدهکار: {money(dr)} | جمع بستانکار: {money(cr)} {dr !== cr && <Tag color="red">سند تراز نیست</Tag>}
      </div>
    </Drawer>
  )
}

function VoucherDoc({ id, onClose, onChanged, onCorrect }) {
  const { data: v } = useFetch(id ? `/accounting/vouchers/${id}` : null, [id])
  const run = useAction()
  const manual = v && v.kind !== 'AUTO' && v.status === 'POSTED'
  return (
    <Modal open={!!id} onCancel={onClose} width={900} footer={v && (
      <Space className="no-print">
        {manual && <Button onClick={() => onCorrect(v)}>سند اصلاحی</Button>}
        {manual && <Popconfirm title="این سند باطل شود؟" okText="بله" cancelText="خیر" onConfirm={async () => { if (await run(() => api.post(`/accounting/vouchers/${id}/void`), 'باطل شد')) { onChanged(); onClose() } }}><Button danger>ابطال</Button></Popconfirm>}
        <PrintButton /><Button onClick={onClose}>بستن</Button>
      </Space>
    )}>
      {v && (
        <div className="print-area doc">
          <PrintHeader />
          <h2>سند حسابداری شماره {v.number} {v.status === 'VOID' && <Tag color="red">باطل شده</Tag>}</h2>
          <div className="meta">
            <div>تاریخ: {jdate(v.docDate)}</div>
            <div>نوع: {LABELS.voucherKind[v.kind]}</div>
            <div>ثبت‌کننده: {v.createdBy}</div>
            <div>شرح: {v.description}</div>
          </div>
          <table>
            <thead><tr><th>کد حساب</th><th>حساب</th><th>تفصیلی</th><th>مرکز هزینه</th><th>شرح</th><th>بدهکار</th><th>بستانکار</th></tr></thead>
            <tbody>
              {v.lines.map((l) => <tr key={l.id}><td>{l.accountCode}</td><td>{l.accountName}</td><td>{l.partyName}</td><td>{l.costCenterName}</td><td>{l.description}</td><td>{money(l.debit)}</td><td>{money(l.credit)}</td></tr>)}
              <tr><th colSpan={5}>جمع</th><th>{money(v.lines.reduce((s, l) => s + Number(l.debit), 0))}</th><th>{money(v.lines.reduce((s, l) => s + Number(l.credit), 0))}</th></tr>
            </tbody>
          </table>
          {v.kind === 'AUTO' && <Alert className="no-print" type="info" showIcon style={{ marginTop: 10 }} message="این سند خودکار است و از طریق سند اصلی (فاکتور، چک یا پرداخت) اصلاح می‌شود." />}
        </div>
      )}
    </Modal>
  )
}

export default function Vouchers() {
  const [includeVoid, setIncludeVoid] = useState(false)
  const [from, setFrom] = useState(null)
  const [to, setTo] = useState(null)
  const range = `${from ? `&from=${from}` : ''}${to ? `&to=${to}` : ''}`
  const { data, loading, reload } = useFetch(`/accounting/vouchers?includeVoid=${includeVoid}${range}`, [includeVoid, range])
  const [formOpen, setFormOpen] = useState(false)
  const [viewId, setViewId] = useState(null)
  const [correcting, setCorrecting] = useState(null)
  const columns = [
    col('شماره', 'number', 'int'),
    col('تاریخ', 'docDate', 'date'),
    { ...col('نوع', 'kind', LABELS.voucherKind), render: (v) => <Tag color={v === 'AUTO' ? 'blue' : v === 'CORRECTION' ? 'gold' : 'default'}>{LABELS.voucherKind[v]}</Tag> },
    col('شرح', 'description'),
    col('حساب‌ها', 'accounts'),
    col('طرف حساب', 'parties'),
    col('مبلغ', 'total', 'money'),
    { title: 'وضعیت', dataIndex: 'status', noExport: true, render: (v) => (v === 'VOID' ? <Tag color="red">باطل</Tag> : <Tag color="green">ثبت شده</Tag>) },
    { title: '', key: 'v', noExport: true, render: (_, r) => <Button size="small" icon={<EyeOutlined />} aria-label="مشاهده" onClick={() => setViewId(r.id)} /> },
  ]
  return (
    <>
      <DataTable title="اسناد حسابداری" columns={columns} rows={data} loading={loading} onReload={reload}
        extra={<>
          <Button type="primary" icon={<PlusOutlined />} onClick={() => setFormOpen(true)}>ثبت سند</Button>
          <Checkbox checked={includeVoid} onChange={(e) => setIncludeVoid(e.target.checked)}>نمایش باطل و اصلاح‌شده‌ها</Checkbox>
          <span>از <JDate value={from} onChange={setFrom} /> تا <JDate value={to} onChange={setTo} /></span>
        </>} />
      {(data || []).length >= 2000 && <Alert type="warning" showIcon style={{ marginTop: 10 }} message="فقط ۲۰۰۰ سند آخر نشان داده شده است. برای دیدن بقیه، بازه‌ی تاریخ را محدود کنید." />}
      <VoucherForm open={formOpen || !!correcting} correcting={correcting} onClose={(id) => { setFormOpen(false); setCorrecting(null); if (id) { reload(); setViewId(id) } }} />
      <VoucherDoc id={viewId} onClose={() => setViewId(null)} onChanged={reload} onCorrect={(v) => { setViewId(null); setCorrecting(v) }} />
    </>
  )
}
