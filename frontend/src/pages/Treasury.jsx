import { useEffect, useState } from 'react'
import { Button, Form, Input, Modal, Popconfirm, Radio, Select, Space, Tabs, Tag } from 'antd'
import DataTable, { col } from '../components/DataTable.jsx'
import { MoneyInput, SelectBox, Stat } from '../components/Fields.jsx'
import JDate from '../components/JDate.jsx'
import { api } from '../lib/api.js'
import { useAction, useFetch, useOptions } from '../lib/hooks.js'
import { LABELS, money, todayIso } from '../lib/format.js'

const encodeSource = (v) => { if (!v) return {}; const [k, id] = v.split(':'); return k === 'box' ? { cashBoxId: Number(id) } : { bankAccountId: Number(id) } }

function useSources() {
  const boxes = useOptions('/master/cash-boxes')
  const banks = useOptions('/master/bank-accounts', (r) => `${r.bankName} ${r.accountNumber || ''}`)
  return [
    ...banks.map((b) => ({ value: `bank:${b.value}`, label: `بانک: ${b.label}` })),
    ...boxes.map((b) => ({ value: `box:${b.value}`, label: b.label })),
  ]
}

function TxForm({ open, onClose }) {
  const [form] = Form.useForm()
  const run = useAction()
  const sources = useSources()
  const accounts = useOptions('/master/accounts', (r) => `${r.code} ${r.name}`, (r) => r.active && r.level !== 'KOL')
  const centers = useOptions('/master/cost-centers')
  const parties = useOptions('/parties', (r) => `${r.fullName} (${r.serial})`)
  const category = Form.useWatch('category', form)
  useEffect(() => { if (open) { form.resetFields(); form.setFieldsValue({ docDate: todayIso(), category: 'EXPENSE', direction: 'IN' }) } }, [open, form])
  return (
    <Modal open={open} title="ثبت دریافت یا پرداخت" width={720} okText="ثبت" cancelText="انصراف" onCancel={() => onClose(false)} destroyOnClose maskClosable={false}
      onOk={async () => { const v = await form.validateFields(); if (await run(() => api.post('/treasury/tx', { ...v, ...encodeSource(v.source) }))) onClose(true) }}>
      <Form form={form} layout="vertical" style={{ marginTop: 12 }}>
        <Form.Item name="category" label="نوع">
          <Radio.Group optionType="button" options={[{ value: 'EXPENSE', label: 'هزینه' }, { value: 'INCOME', label: 'درآمد' }, { value: 'PARTY', label: 'طرف حساب (بدون فاکتور)' }]} />
        </Form.Item>
        <Space wrap align="start">
          <Form.Item name="docDate" label="تاریخ" rules={[{ required: true, message: 'الزامی' }]}><JDate /></Form.Item>
          <Form.Item name="source" label="صندوق یا بانک" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={sources} style={{ width: 240 }} /></Form.Item>
          <Form.Item name="amount" label="مبلغ" rules={[{ required: true, message: 'الزامی' }]}><MoneyInput /></Form.Item>
          {category === 'PARTY' && <Form.Item name="direction" label="جهت"><Radio.Group options={[{ value: 'IN', label: 'دریافت' }, { value: 'OUT', label: 'پرداخت' }]} /></Form.Item>}
          {category === 'PARTY' && <Form.Item name="partyId" label="طرف حساب" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={parties} style={{ width: 240 }} /></Form.Item>}
          {category !== 'PARTY' && <Form.Item name="expenseAccountId" label="حساب" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={accounts} style={{ width: 240 }} /></Form.Item>}
          {category !== 'PARTY' && <Form.Item name="costCenterId" label="مرکز هزینه"><SelectBox options={centers} /></Form.Item>}
          <Form.Item name="description" label="شرح"><Input style={{ width: 320 }} /></Form.Item>
        </Space>
      </Form>
    </Modal>
  )
}

function TransferForm({ open, onClose }) {
  const [form] = Form.useForm()
  const run = useAction()
  const sources = useSources()
  useEffect(() => { if (open) { form.resetFields(); form.setFieldsValue({ docDate: todayIso() }) } }, [open, form])
  return (
    <Modal open={open} title="انتقال وجه" okText="ثبت" cancelText="انصراف" onCancel={() => onClose(false)} destroyOnClose maskClosable={false}
      onOk={async () => {
        const v = await form.validateFields()
        const from = encodeSource(v.from), to = encodeSource(v.to)
        const r = await run(() => api.post('/treasury/transfer', { docDate: v.docDate, amount: v.amount, description: v.description, fromCashBoxId: from.cashBoxId, fromBankAccountId: from.bankAccountId, toCashBoxId: to.cashBoxId, toBankAccountId: to.bankAccountId }))
        if (r) onClose(true)
      }}>
      <Form form={form} layout="vertical" style={{ marginTop: 12 }}>
        <Form.Item name="docDate" label="تاریخ" rules={[{ required: true, message: 'الزامی' }]}><JDate /></Form.Item>
        <Form.Item name="from" label="از" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={sources} style={{ width: '100%' }} /></Form.Item>
        <Form.Item name="to" label="به" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={sources} style={{ width: '100%' }} /></Form.Item>
        <Form.Item name="amount" label="مبلغ" rules={[{ required: true, message: 'الزامی' }]}><MoneyInput /></Form.Item>
        <Form.Item name="description" label="شرح"><Input /></Form.Item>
      </Form>
    </Modal>
  )
}

function Statement({ query, title, onChanged }) {
  const { data, loading, reload } = useFetch(`/treasury/statement?${query}`, [query])
  const run = useAction()
  const columns = [
    col('تاریخ', 'docDate', 'date'),
    col('شرح', 'description'),
    col('نوع', 'category', LABELS.treasury),
    col('برداشت', 'withdrawal', 'money'),
    col('واریز', 'deposit', 'money'),
    { title: 'بانک / صندوق', dataIndex: 'bankName', render: (v, r) => v || r.cashBoxName },
    col('طرف حساب', 'partyName'),
    col('حساب', 'accountName'),
    col('مرکز هزینه', 'costCenterName'),
    col('سند', 'voucherNumber'),
    ...(query ? [col('موجودی', 'balance', 'money')] : []),
    { title: '', key: 'x', noExport: true, render: (_, r) => (!r.checkId && r.category !== 'ADVANCE' && r.category !== 'PAYROLL' ? (
      <Popconfirm title="این تراکنش باطل شود؟" okText="بله" cancelText="خیر" onConfirm={async () => { if (await run(() => api.post(`/treasury/tx/${r.id}/void`), 'باطل شد')) { reload(); onChanged?.() } }}>
        <Button size="small" type="text" danger>ابطال</Button>
      </Popconfirm>
    ) : null) },
  ]
  return <DataTable title={title} columns={columns} rows={data} loading={loading} onReload={reload} />
}

export default function Treasury() {
  const { data, reload } = useFetch('/treasury/balances')
  const [active, setActive] = useState('all')
  const [txOpen, setTxOpen] = useState(false)
  const [transferOpen, setTransferOpen] = useState(false)
  const [version, setVersion] = useState(0)
  const changed = () => { reload(); setVersion((v) => v + 1) }
  const items = [
    { key: 'all', label: 'همه', query: '' },
    ...(data?.banks || []).map((b) => ({ key: `bank-${b.id}`, label: `${b.bankName} ${b.accountNumber || ''}`, query: `bankAccountId=${b.id}` })),
    ...(data?.boxes || []).map((b) => ({ key: `box-${b.id}`, label: b.name, query: `cashBoxId=${b.id}` })),
  ]
  const current = items.find((i) => i.key === active) || items[0]
  const total = (data?.banks || []).reduce((s, b) => s + Number(b.balance), 0)
  return (
    <>
      <h1 className="page-title">صندوق و بانک</h1>
      <div className="cards">
        <Stat label="موجودی همه‌ی بانک‌ها" value={total} />
        {(data?.banks || []).map((b) => <Stat key={b.id} label={`${b.bankName} ${b.accountNumber || ''}`} value={b.balance} onClick={() => setActive(`bank-${b.id}`)} />)}
        {(data?.boxes || []).map((b) => <Stat key={b.id} label={b.name} value={b.balance} onClick={() => setActive(`box-${b.id}`)} />)}
      </div>
      <Space style={{ marginBottom: 12 }}>
        <Button type="primary" onClick={() => setTxOpen(true)}>ثبت دریافت یا پرداخت</Button>
        <Button onClick={() => setTransferOpen(true)}>انتقال وجه</Button>
      </Space>
      {(data?.banks || []).length === 0 && <p style={{ color: '#5f6d65' }}>هنوز حساب بانکی تعریف نشده است. از «اطلاعات پایه» اضافه کنید.</p>}
      <Tabs activeKey={current?.key} onChange={setActive} items={items.map((i) => ({ key: i.key, label: i.label }))} />
      {current && <Statement key={`${current.key}-${version}`} query={current.query} title={`گردش ${current.label}`} onChanged={changed} />}
      <TxForm open={txOpen} onClose={(c) => { setTxOpen(false); if (c) changed() }} />
      <TransferForm open={transferOpen} onClose={(c) => { setTransferOpen(false); if (c) changed() }} />
    </>
  )
}
