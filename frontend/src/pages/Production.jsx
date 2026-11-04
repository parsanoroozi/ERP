import { useEffect, useMemo, useState } from 'react'
import { Alert, Button, Drawer, Form, Input, Modal, Space, Tag } from 'antd'
import { DeleteOutlined, EyeOutlined, PlusOutlined } from '@ant-design/icons'
import DataTable, { col } from '../components/DataTable.jsx'
import { MoneyInput, PrintButton, QtyInput, SelectBox, Stat, TimeField as TimeInput } from '../components/Fields.jsx'
import JDate from '../components/JDate.jsx'
import { api } from '../lib/api.js'
import { useAction, useFetch, useOptions, usePerm } from '../lib/hooks.js'
import { LABELS, faDigits, jdate, money, num, todayIso } from '../lib/format.js'

function StartForm({ open, onClose }) {
  const [form] = Form.useForm()
  const run = useAction()
  const { data: lots } = useFetch(open ? '/stock/lots' : null, [open])
  const warehouses = useOptions('/master/warehouses', 'name', (w) => w.active && w.type === 'PRODUCTION')
  const operators = useOptions('/master/lookups', 'label', (l) => l.category === 'OPERATOR' && l.active)
  const prodLines = useOptions('/master/lookups', 'label', (l) => l.category === 'LINE' && l.active)
  const inputs = Form.useWatch('inputs', form) || []
  useEffect(() => { if (open) { form.resetFields(); form.setFieldsValue({ docDate: todayIso(), inputs: [{}] }) } }, [open, form])
  const candidates = (lots || []).filter((l) => l.kind === 'NUT')
  const options = candidates.map((l) => ({ value: `${l.lotId}:${l.warehouseId}`, label: `${l.refCode} | ${l.productName} | ${l.partyName || ''} | ${l.warehouseName} | موجودی ${num(l.balance)}`, row: l }))
  return (
    <Modal open={open} title="شروع نوبت تولید (خروج از انبار)" width={860} okText="ثبت خروج تولید" cancelText="انصراف" onCancel={() => onClose(null)} destroyOnClose maskClosable={false}
      onOk={async () => {
        const v = await form.validateFields()
        const body = { ...v, inputs: v.inputs.map((i) => { const [lotId, warehouseId] = i.lotKey.split(':').map(Number); return { lotId, warehouseId, quantity: i.quantity, bags: i.bags } }) }
        const r = await run(() => api.post('/production', body))
        if (r) onClose(r.id)
      }}>
      <Form form={form} layout="vertical" style={{ marginTop: 12 }}>
        <Space wrap align="start">
          <Form.Item name="docDate" label="تاریخ" rules={[{ required: true, message: 'الزامی' }]}><JDate /></Form.Item>
          <Form.Item name="startTime" label="ساعت شروع"><TimeInput /></Form.Item>
          <Form.Item name="operatorId" label="اپراتور تولید"><SelectBox options={operators} /></Form.Item>
          <Form.Item name="lineId" label="خط تولید"><SelectBox options={prodLines} /></Form.Item>
          <Form.Item name="outputWarehouseId" label="انبار تولید" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={warehouses} style={{ width: 180 }} /></Form.Item>
        </Space>
        <div className="section-title">عطف‌های ورودی {inputs.length > 1 && <Tag color="gold">میکس چند بار</Tag>}</div>
        <Form.List name="inputs">
          {(fields, { add, remove }) => (
            <>
              {fields.map(({ key, name }) => (
                <div className="line-row" key={key}>
                  <Form.Item name={[name, 'lotKey']} label="عطف" rules={[{ required: true, message: 'الزامی' }]}>
                    <SelectBox options={options} style={{ width: 420 }} onChange={(val) => {
                      const l = candidates.find((c) => `${c.lotId}:${c.warehouseId}` === val)
                      if (l) form.setFieldValue(['inputs', name, 'quantity'], Number(l.balance))
                    }} />
                  </Form.Item>
                  <Form.Item name={[name, 'quantity']} label="وزن (کیلو)" rules={[{ required: true, message: 'الزامی' }]}><QtyInput min={0} /></Form.Item>
                  <Form.Item name={[name, 'bags']} label="تعداد کیسه"><QtyInput min={0} precision={0} style={{ width: 90 }} /></Form.Item>
                  <Form.Item label=" "><Button type="text" danger icon={<DeleteOutlined />} aria-label="حذف ردیف" onClick={() => remove(name)} /></Form.Item>
                </div>
              ))}
              <Button icon={<PlusOutlined />} onClick={() => add({})}>افزودن عطف</Button>
            </>
          )}
        </Form.List>
      </Form>
    </Modal>
  )
}

function CompleteForm({ run: production, onClose }) {
  const [form] = Form.useForm()
  const run = useAction()
  const types = useOptions('/master/product-types', 'name', (t) => t.active && t.stage !== 'RAW')
  const supplies = useOptions('/products?kind=SUPPLY')
  const packOptions = Object.entries(LABELS.pack).map(([value, label]) => ({ value, label }))
  useEffect(() => {
    if (!production) return
    form.resetFields()
    const def = (name, packCategory) => ({ productTypeId: types.find((t) => t.label === name)?.value, packCategory })
    form.setFieldsValue({ outputs: [def('پوست', 'BAG'), def('مغز درجه 1', 'CARTON'), def('مغز درجه 2', 'BAG'), def('لپه', 'BAG'), def('ضایعات', 'DESTROY')] })
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [production?.id, types.length])
  const outputs = Form.useWatch('outputs', form) || []
  const total = outputs.reduce((s, o) => s + (Number(o?.quantity) || 0), 0)
  const input = Number(production?.inputWeight || 0)
  const diff = input - total
  const applyPack = (name, supplyId, qty) => {
    const sup = supplies.find((s) => s.value === supplyId)?.row
    if (sup?.packWeight && qty) form.setFieldValue(['outputs', name, 'packs'], Math.floor(Number(qty) / Number(sup.packWeight)))
  }
  return (
    <Drawer open={!!production} width={1240} title={production ? `تکمیل تولید ${production.number}` : ''} onClose={() => onClose(false)} destroyOnClose maskClosable={false}
      extra={<Button type="primary" onClick={async () => {
        const v = await form.validateFields()
        const r = await run(() => api.post(`/production/${production.id}/complete`, { ...v, outputs: v.outputs.filter((o) => Number(o.quantity) > 0) }))
        if (r) onClose(true)
      }}>ثبت و تکمیل</Button>}>
      <div className="cards">
        <Stat label="وزن ورودی" value={input} unit="کیلو" />
        <Stat label="جمع خروجی" value={total} unit="کیلو" />
        <Stat label="اختلاف" value={diff} unit="کیلو" color={Math.abs(diff) > 1 ? '#b4472b' : '#3d6a2b'} />
      </div>
      {Math.abs(diff) > 1 && <Alert type="warning" showIcon style={{ marginBottom: 12 }} message="اختلاف وزن بیشتر از ۱ کیلو است. ثبت انجام می‌شود ولی هشدار می‌ماند." />}
      <Form form={form} layout="vertical">
        <Space wrap align="start">
          <Form.Item name="endTime" label="ساعت پایان"><TimeInput /></Form.Item>
          <Form.Item name="sideCosts" label="هزینه‌های جانبی"><MoneyInput /></Form.Item>
        </Space>
        <div className="section-title">خروجی‌ها</div>
        <Form.List name="outputs">
          {(fields, { add, remove }) => (
            <>
              {fields.map(({ key, name }) => (
                <div className="line-row" key={key}>
                  <Form.Item name={[name, 'productTypeId']} label="نوع کالا" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={types} style={{ width: 130 }} /></Form.Item>
                  <Form.Item name={[name, 'quantity']} label="وزن (کیلو)"><QtyInput min={0} onChange={(q) => applyPack(name, outputs[name]?.packSupplyId, q)} /></Form.Item>
                  <Form.Item name={[name, 'packCategory']} label="بسته‌بندی"><SelectBox options={packOptions} allowClear={false} style={{ width: 110 }} /></Form.Item>
                  <Form.Item name={[name, 'packSupplyId']} label="کارتن / کیسه‌ی مصرفی"><SelectBox options={supplies} style={{ width: 190 }} onChange={(s) => applyPack(name, s, outputs[name]?.quantity)} /></Form.Item>
                  <Form.Item name={[name, 'packs']} label="تعداد بسته"><QtyInput min={0} precision={0} style={{ width: 80 }} /></Form.Item>
                  <Form.Item name={[name, 'kil']} label="کیل"><QtyInput min={0} style={{ width: 70 }} /></Form.Item>
                  <Form.Item name={[name, 'countValue']} label="شمارش"><QtyInput min={0} style={{ width: 70 }} /></Form.Item>
                  <Form.Item name={[name, 'color']} label="رنگ"><Input style={{ width: 70 }} /></Form.Item>
                  <Form.Item name={[name, 'sizeLabel']} label="سایز"><Input style={{ width: 70 }} /></Form.Item>
                  <Form.Item label=" "><Button type="text" danger icon={<DeleteOutlined />} aria-label="حذف ردیف" onClick={() => remove(name)} /></Form.Item>
                </div>
              ))}
              <Button icon={<PlusOutlined />} onClick={() => add({ packCategory: 'BAG' })}>افزودن خروجی</Button>
            </>
          )}
        </Form.List>
        <p style={{ color: '#5f6d65', fontSize: 12.5, marginTop: 12 }}>باقی‌مانده‌ی بسته‌نشده را در یک ردیف جدا با بسته‌بندی «کیسه‌نشده» ثبت کنید تا با پارت بعد میکس شود. کد عطف هر خروجی خودکار ساخته می‌شود.</p>
      </Form>
    </Drawer>
  )
}

function RunDoc({ id, onClose }) {
  const { data: r } = useFetch(id ? `/production/${id}` : null, [id])
  const perm = usePerm()
  const finance = perm.finance
  const kernel = useMemo(() => (r?.outputs || []).filter((o) => o.productType !== 'پوست' && o.productType !== 'ضایعات').reduce((s, o) => s + Number(o.quantity), 0), [r])
  return (
    <Modal open={!!id} onCancel={onClose} width={960} footer={<Space className="no-print"><PrintButton /><Button onClick={onClose}>بستن</Button></Space>}>
      {r && (
        <div className="print-area doc">
          <h2>گزارش تولید {r.number}</h2>
          <div className="meta">
            <div>اپراتور تولید: {r.operatorName}</div>
            <div>خط تولید: {r.lineName}</div>
            <div>تاریخ: {jdate(r.docDate)}</div>
            <div>ساعت شروع: {faDigits(r.startTime || '')}</div>
            <div>ساعت پایان: {faDigits(r.endTime || '')}</div>
            <div>عطف تولید: <span dir="ltr">{r.prodRef}</span></div>
            <div>تأمین‌کننده: {r.partyNames}</div>
            <div>وضعیت: {r.status === 'COMPLETED' ? 'تکمیل شده' : 'در حال انجام'}</div>
          </div>
          <table>
            <thead><tr><th>وزن ورودی</th><th>وزن کلی خروجی (بدون پوست و ضایعات)</th><th>جمع خروجی‌ها</th><th>اختلاف</th></tr></thead>
            <tbody><tr><td>{num(r.inputWeight)}</td><td>{num(kernel)}</td><td>{num(r.outputWeight)}</td><td>{num(r.imbalance)}</td></tr></tbody>
          </table>
          <table>
            <thead><tr><th>عطف ورودی</th><th>کالا</th><th>تأمین‌کننده</th><th>انبار</th><th>وزن</th><th>کیسه</th>{finance && <th>بهای واحد</th>}</tr></thead>
            <tbody>{r.inputs.map((i) => <tr key={i.id}><td dir="ltr" style={{ textAlign: 'right' }}>{i.refCode}</td><td>{i.productName}</td><td>{i.partyName}</td><td>{i.warehouseName}</td><td>{num(i.quantity)}</td><td>{num(i.bags)}</td>{finance && <td>{money(i.unitCost)}</td>}</tr>)}</tbody>
          </table>
          <table>
            <thead><tr><th>سریال تولید</th><th>نوع</th><th>بسته‌بندی</th><th>تعداد بسته</th><th>وزن</th><th>کیل</th><th>شمارش</th>{finance && <th>قیمت تمام‌شده هر کیلو</th>}{finance && <th>جمع</th>}</tr></thead>
            <tbody>{r.outputs.map((o) => <tr key={o.id}><td dir="ltr" style={{ textAlign: 'right' }}>{o.refCode}</td><td>{o.productType}</td><td>{LABELS.pack[o.packCategory]}</td><td>{num(o.packs)}</td><td>{num(o.quantity)}</td><td>{num(o.kil)}</td><td>{num(o.countValue)}</td>{finance && <td>{money(o.unitCost)}</td>}{finance && <td>{money(o.totalCost)}</td>}</tr>)}</tbody>
          </table>
          {finance && (
            <div className="meta" style={{ marginTop: 12 }}>
              <div>بهای ورودی‌ها: {money(r.inputCost)} ریال</div>
              <div>سهم هزینه حمل (داخل بها): {money(r.transportCost)} ریال</div>
              <div>هزینه‌های جانبی: {money(r.sideCosts)} ریال</div>
            </div>
          )}
          {finance && r.outputs.some((o) => o.priceStatus && o.priceStatus !== 'FINAL') && <Alert className="no-print" type="warning" showIcon style={{ marginTop: 10 }} message="قیمت خرید هنوز قطعی نیست؛ این قیمت تمام‌شده موقت است و با قطعی شدن قیمت خودکار اصلاح می‌شود." />}
        </div>
      )}
    </Modal>
  )
}

export default function Production() {
  const perm = usePerm()
  const { data, loading, reload } = useFetch('/production')
  const [startOpen, setStartOpen] = useState(false)
  const [completing, setCompleting] = useState(null)
  const [viewId, setViewId] = useState(null)
  const columns = [
    col('شماره', 'number'),
    col('تاریخ', 'docDate', 'date'),
    { ...col('عطف تولید', 'prodRef'), render: (v) => <span dir="ltr">{v}</span> },
    col('عطف ورودی', 'inputRefs'),
    col('تأمین‌کننده', 'partyNames'),
    col('اپراتور', 'operatorName'),
    col('خط', 'lineName'),
    col('وزن ورودی', 'inputWeight', 'qty'),
    col('وزن خروجی', 'outputWeight', 'qty'),
    col('اختلاف', 'imbalance', 'qty'),
    { title: 'وضعیت', dataIndex: 'status', noExport: true, render: (v) => (v === 'COMPLETED' ? <Tag color="green">تکمیل شده</Tag> : <Tag color="gold">در حال انجام</Tag>) },
    { title: '', key: 'ops', noExport: true, render: (_, r) => (
      <Space size={4}>
        {r.status === 'IN_PROGRESS' && perm.stockWrite && <Button size="small" type="primary" onClick={() => setCompleting(r)}>تکمیل</Button>}
        <Button size="small" icon={<EyeOutlined />} aria-label="مشاهده" onClick={() => setViewId(r.id)} />
      </Space>
    ) },
  ]
  return (
    <>
      <h1 className="page-title">تولید و قیمت تمام‌شده</h1>
      <DataTable title="تولید" columns={columns} rows={data} loading={loading} onReload={reload}
        extra={perm.stockWrite && <Button type="primary" icon={<PlusOutlined />} onClick={() => setStartOpen(true)}>نوبت تولید جدید</Button>} />
      <StartForm open={startOpen} onClose={(id) => { setStartOpen(false); if (id) reload() }} />
      <CompleteForm run={completing} onClose={(c) => { const id = completing?.id; setCompleting(null); if (c) { reload(); setViewId(id) } }} />
      <RunDoc id={viewId} onClose={() => setViewId(null)} />
    </>
  )
}
