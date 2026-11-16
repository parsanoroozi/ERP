import { useEffect, useState } from 'react'
import { useParams } from 'react-router-dom'
import { Alert, Button, Checkbox, Drawer, Form, Input, InputNumber, Modal, Popconfirm, Radio, Select, Space, Switch, Table, Tag } from 'antd'
import { DeleteOutlined, EyeOutlined, PlusOutlined } from '@ant-design/icons'
import DataTable, { col } from '../components/DataTable.jsx'
import { Attachments, MoneyInput, PrintButton, QtyInput, SelectBox } from '../components/Fields.jsx'
import JDate from '../components/JDate.jsx'
import { NutFields } from './ProductPicker.jsx'
import { api } from '../lib/api.js'
import { useAction, useFetch, useOptions } from '../lib/hooks.js'
import { LABELS, jdate, money, num, todayIso } from '../lib/format.js'
import PrintHeader from '../components/PrintHeader.jsx'

const TITLES = { PURCHASE: 'فاکتور خرید', SALE: 'فاکتور فروش', PROFORMA: 'پیش‌فاکتور', SALE_RETURN: 'مرجوعی فروش' }

function WaybillInvoiceForm({ kind, open, onClose, correcting }) {
  const [form] = Form.useForm()
  const run = useAction()
  const direction = kind === 'PURCHASE' ? 'IN' : 'OUT'
  const { data: waybills } = useFetch(open && !correcting ? `/waybills?direction=${direction}&uninvoiced=true` : null, [open])
  const [waybill, setWaybill] = useState(null)
  const currency = Form.useWatch('currency', form)
  const priceFinal = Form.useWatch('priceFinal', form)
  const parties = useOptions('/parties?role=customer', (r) => `${r.fullName} (${r.serial})`)

  const loadWaybill = async (id) => {
    if (!id) { setWaybill(null); return }
    const w = await api.get(`/waybills/${id}`)
    setWaybill(w)
    const old = correcting?.lines || []
    form.setFieldsValue({ lines: w.lines.map((l) => ({ lineId: l.id, unitPrice: old.find((o) => o.lotId === l.lotId)?.unitPrice })), partyId: w.partyId, shippingCost: Number(w.transportCost) || undefined, shippingPayer: w.transportPayer })
  }
  useEffect(() => {
    if (!open) return
    form.resetFields()
    setWaybill(null)
    form.setFieldsValue({ docDate: correcting?.docDate || todayIso(), official: correcting?.official ?? false, priceFinal: correcting?.priceFinal ?? false, currency: correcting?.currency || 'IRR', exchangeRate: correcting ? Number(correcting.exchangeRate) : undefined, discount: correcting ? Number(correcting.discount) : undefined, waybillId: correcting?.waybillId, paymentMethod: correcting?.paymentMethod })
    if (correcting?.waybillId) loadWaybill(correcting.waybillId)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open, correcting?.id])

  const prices = Form.useWatch('lines', form) || []
  const priceOf = (lineId) => Number(prices.find((p) => p?.lineId === lineId)?.unitPrice) || 0
  const subtotal = (waybill?.lines || []).reduce((s, l) => s + Number(l.netWeight) * priceOf(l.id), 0)
  const options = (waybills || []).map((w) => ({ value: w.id, label: `${w.number} | ${w.partyName || ''} | ${jdate(w.docDate)} | ${num(w.totalWeight)} کیلو` }))
  const isSale = kind === 'SALE'

  return (
    <Drawer open={open} width={920} title={correcting ? `فاکتور اصلاحی برای ${correcting.number}` : `ثبت ${TITLES[kind]}`} onClose={() => onClose(null)} destroyOnClose maskClosable={false}
      extra={<Button type="primary" onClick={async () => {
        const v = await form.validateFields()
        const url = correcting ? `/invoices/${correcting.id}/correct` : `/invoices/${kind === 'PURCHASE' ? 'purchase' : 'sale'}`
        const r = await run(() => api.post(url, v))
        if (r) onClose(r.id)
      }}>ثبت فاکتور</Button>}>
      <Form form={form} layout="vertical">
        <Space wrap align="start">
          <Form.Item name="waybillId" label={isSale ? 'حواله خروج' : 'حواله ورود'} rules={[{ required: true, message: 'الزامی' }]}>
            <SelectBox options={options} style={{ width: 420 }} disabled={!!correcting} onChange={loadWaybill} notFoundContent="حواله‌ی بدون فاکتوری نیست" />
          </Form.Item>
          <Form.Item name="docDate" label="تاریخ فاکتور" rules={[{ required: true, message: 'الزامی' }]}><JDate /></Form.Item>
          <Form.Item name="official" label="نوع فاکتور">
            <Radio.Group options={[{ value: false, label: 'غیررسمی' }, { value: true, label: 'رسمی' }]} />
          </Form.Item>
          <Form.Item name="paymentMethod" label="نحوه تسویه">
            <Select style={{ width: 130 }} allowClear options={Object.entries({ CASH: 'نقدی', CHECK: 'چکی', MIXED: 'نقدی و چکی' }).map(([value, label]) => ({ value, label }))} />
          </Form.Item>
          {isSale && <Form.Item name="partyId" label="مشتری" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={parties} style={{ width: 240 }} /></Form.Item>}
          {!isSale && <Form.Item name="priceFinal" label="قیمت قطعی است" valuePropName="checked"><Switch /></Form.Item>}
          {isSale && (
            <Form.Item name="currency" label="ارز">
              <Select style={{ width: 110 }} options={[{ value: 'IRR', label: 'ریال' }, { value: 'USD', label: 'دلار' }, { value: 'EUR', label: 'یورو' }, { value: 'AED', label: 'درهم' }]} />
            </Form.Item>
          )}
          {isSale && currency && currency !== 'IRR' && <Form.Item name="exchangeRate" label="نرخ تبدیل به ریال" rules={[{ required: true, message: 'الزامی' }]}><QtyInput min={0} style={{ width: 150 }} /></Form.Item>}
        </Space>
        {!isSale && !priceFinal && <Alert type="info" showIcon style={{ marginBottom: 12 }} message="قیمت موقت ثبت می‌شود. در پایان سال مالی با دکمه‌ی «قطعی کردن قیمت»، حساب تأمین‌کننده و قیمت تمام‌شده‌ها اصلاح می‌شوند." />}
        {waybill && (
          <>
            <div className="section-title">ردیف‌ها</div>
            <Form.List name="lines">
              {(fields) => (
                <Table size="small" pagination={false} rowKey="id" dataSource={waybill.lines} scroll={{ x: 'max-content' }} columns={[
                  { title: 'کالا', dataIndex: 'productName' },
                  { title: 'عطف', dataIndex: 'refCode', render: (v) => <span dir="ltr">{v}</span> },
                  { title: 'مقدار', dataIndex: 'netWeight', render: (v) => num(v), align: 'left' },
                  { title: 'قیمت واحد', key: 'p', render: (_, l, i) => (
                    <>
                      <Form.Item name={[fields[i]?.name ?? i, 'lineId']} hidden><Input /></Form.Item>
                      <Form.Item name={[fields[i]?.name ?? i, 'unitPrice']} style={{ margin: 0 }} rules={isSale ? [{ required: true, message: 'الزامی' }] : undefined}>
                        {isSale && currency && currency !== 'IRR' ? <QtyInput min={0} style={{ width: 150 }} /> : <MoneyInput />}
                      </Form.Item>
                    </>
                  ) },
                  { title: 'جمع', key: 'a', render: (_, l) => money(Number(l.netWeight) * priceOf(l.id)), align: 'left' },
                ]} />
              )}
            </Form.List>
            <Space wrap style={{ marginTop: 14 }} align="start">
              <Form.Item name="discount" label="تخفیف"><MoneyInput /></Form.Item>
              {isSale && <Form.Item name="shippingCost" label="هزینه ارسال"><MoneyInput /></Form.Item>}
              {isSale && <Form.Item name="shippingPayer" label="هزینه ارسال با"><Radio.Group options={[{ value: 'US', label: 'ما' }, { value: 'PARTY', label: 'مشتری' }]} /></Form.Item>}
              <Form.Item name="description" label="توضیحات"><Input style={{ width: 260 }} /></Form.Item>
            </Space>
            <div style={{ fontWeight: 700 }}>جمع ردیف‌ها: {money(subtotal)} {currency && currency !== 'IRR' ? currency : 'ریال'}</div>
            {!isSale && Number(waybill.transportCost) > 0 && <div style={{ color: '#4a4a4a', fontSize: 12.5 }}>هزینه‌ی حمل {money(waybill.transportCost)} ریال به نسبت وزن روی بهای کالا می‌نشیند.</div>}
          </>
        )}
      </Form>
    </Drawer>
  )
}

function ProformaForm({ open, onClose }) {
  const [form] = Form.useForm()
  const run = useAction()
  const parties = useOptions('/parties?role=customer', (r) => `${r.fullName} (${r.serial})`)
  const lists = { commodities: useOptions('/master/commodities'), types: useOptions('/master/product-types'), varieties: useOptions('/master/varieties') }
  useEffect(() => { if (open) { form.resetFields(); form.setFieldsValue({ docDate: todayIso(), currency: 'IRR', lines: [{}] }) } }, [open, form])
  return (
    <Drawer open={open} width={900} title="ثبت پیش‌فاکتور" onClose={() => onClose(null)} destroyOnClose maskClosable={false}
      extra={<Button type="primary" onClick={async () => { const v = await form.validateFields(); const r = await run(() => api.post('/invoices/proforma', v)); if (r) onClose(r.id) }}>ثبت</Button>}>
      <Form form={form} layout="vertical">
        <Space wrap align="start">
          <Form.Item name="partyId" label="مشتری" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={parties} style={{ width: 260 }} /></Form.Item>
          <Form.Item name="docDate" label="تاریخ" rules={[{ required: true, message: 'الزامی' }]}><JDate /></Form.Item>
          <Form.Item name="discount" label="تخفیف"><MoneyInput /></Form.Item>
          <Form.Item name="description" label="توضیحات"><Input style={{ width: 240 }} /></Form.Item>
        </Space>
        <Form.List name="lines">
          {(fields, { add, remove }) => (
            <>
              {fields.map(({ key, name }) => (
                <div className="line-row" key={key}>
                  <NutFields name={name} prefix={['lines']} lists={lists} />
                  <Form.Item name={[name, 'quantity']} label="مقدار" rules={[{ required: true, message: 'الزامی' }]}><QtyInput min={0} /></Form.Item>
                  <Form.Item name={[name, 'unitPrice']} label="قیمت واحد" rules={[{ required: true, message: 'الزامی' }]}><MoneyInput /></Form.Item>
                  <Form.Item label=" "><Button type="text" danger icon={<DeleteOutlined />} aria-label="حذف ردیف" onClick={() => remove(name)} /></Form.Item>
                </div>
              ))}
              <Button icon={<PlusOutlined />} onClick={() => add({})}>افزودن ردیف</Button>
            </>
          )}
        </Form.List>
      </Form>
    </Drawer>
  )
}

function ReturnForm({ open, onClose }) {
  const [form] = Form.useForm()
  const run = useAction()
  const { data: sales } = useFetch(open ? '/invoices?kind=SALE' : null, [open])
  const warehouses = useOptions('/master/warehouses')
  const [sale, setSale] = useState(null)
  useEffect(() => { if (open) { form.resetFields(); setSale(null); form.setFieldsValue({ docDate: todayIso() }) } }, [open, form])
  const options = (sales || []).map((s) => ({ value: s.id, label: `${s.number} | ${s.partyName} | ${jdate(s.docDate)} | ${money(s.totalRial)}` }))
  return (
    <Modal open={open} width={760} title="ثبت مرجوعی فروش" okText="ثبت" cancelText="انصراف" onCancel={() => onClose(null)} destroyOnClose maskClosable={false}
      onOk={async () => {
        const v = await form.validateFields()
        const r = await run(() => api.post('/invoices/sale-return', { ...v, lines: (v.lines || []).filter((l) => Number(l.quantity) > 0) }))
        if (r) onClose(r.id)
      }}>
      <Form form={form} layout="vertical" style={{ marginTop: 12 }}>
        <Space wrap align="start">
          <Form.Item name="saleInvoiceId" label="فاکتور فروش" rules={[{ required: true, message: 'الزامی' }]}>
            <SelectBox options={options} style={{ width: 400 }} onChange={async (id) => {
              if (!id) { setSale(null); return }
              const s = await api.get(`/invoices/${id}`)
              setSale(s)
              form.setFieldsValue({ lines: s.lines.map((l) => ({ lineId: l.id })) })
            }} />
          </Form.Item>
          <Form.Item name="warehouseId" label="انبار برگشت" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={warehouses} /></Form.Item>
          <Form.Item name="docDate" label="تاریخ" rules={[{ required: true, message: 'الزامی' }]}><JDate /></Form.Item>
        </Space>
        {sale && sale.lines.map((l, i) => (
          <div className="line-row" key={l.id}>
            <Form.Item name={['lines', i, 'lineId']} hidden><Input /></Form.Item>
            <Form.Item label="کالا"><Input disabled value={`${l.productName} (${l.refCode})`} style={{ width: 300 }} /></Form.Item>
            <Form.Item label="فروخته‌شده"><Input disabled value={num(l.quantity)} style={{ width: 100 }} /></Form.Item>
            <Form.Item name={['lines', i, 'quantity']} label="مقدار مرجوعی"><QtyInput min={0} /></Form.Item>
            <Form.Item name={['lines', i, 'bags']} label="بسته"><QtyInput min={0} precision={0} style={{ width: 80 }} /></Form.Item>
          </div>
        ))}
        <Form.Item name="description" label="توضیحات"><Input /></Form.Item>
      </Form>
    </Modal>
  )
}

function PayModal({ invoice, onClose }) {
  const [form] = Form.useForm()
  const run = useAction()
  const boxes = useOptions('/master/cash-boxes')
  const banks = useOptions('/master/bank-accounts', (r) => `${r.bankName} ${r.accountNumber || ''}`)
  const via = Form.useWatch('via', form)
  useEffect(() => { if (invoice) { form.resetFields(); form.setFieldsValue({ docDate: todayIso(), via: 'bank', amount: Number(invoice.remaining) > 0 ? Number(invoice.remaining) : undefined }) } }, [invoice, form])
  return (
    <Modal open={!!invoice} width={520} title={invoice ? `${invoice.kind === 'SALE' ? 'دریافت' : 'پرداخت'} نقدی فاکتور ${invoice.number}` : ''} okText="ثبت" cancelText="انصراف" onCancel={() => onClose(false)} destroyOnClose maskClosable={false}
      onOk={async () => {
        const v = await form.validateFields()
        const r = await run(() => api.post('/treasury/payments', { invoiceId: invoice.id, docDate: v.docDate, amount: v.amount, cashBoxId: v.via === 'cash' ? v.cashBoxId : undefined, bankAccountId: v.via === 'bank' ? v.bankAccountId : undefined }))
        if (r) onClose(true)
      }}>
      <Form form={form} layout="vertical" style={{ marginTop: 12 }}>
        <Form.Item name="docDate" label="تاریخ" rules={[{ required: true, message: 'الزامی' }]}><JDate /></Form.Item>
        <Form.Item name="amount" label="مبلغ (پرداخت بخشی هم مجاز است)" rules={[{ required: true, message: 'الزامی' }]}><MoneyInput style={{ width: 240 }} /></Form.Item>
        <Form.Item name="via" label="از طریق"><Radio.Group options={[{ value: 'bank', label: 'بانک' }, { value: 'cash', label: 'صندوق یا تنخواه' }]} /></Form.Item>
        {via === 'cash'
          ? <Form.Item name="cashBoxId" label="صندوق" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={boxes} /></Form.Item>
          : <Form.Item name="bankAccountId" label="حساب بانکی" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={banks} /></Form.Item>}
      </Form>
      <p style={{ color: '#4a4a4a', fontSize: 12.5 }}>برای تسویه با چک از صفحه‌ی «مدیریت چک» اقدام کنید.</p>
    </Modal>
  )
}

function FinalizeModal({ invoice, onClose }) {
  const [form] = Form.useForm()
  const run = useAction()
  useEffect(() => { if (invoice) { form.resetFields(); form.setFieldsValue({ docDate: todayIso(), lines: invoice.lines.map((l) => ({ id: l.id, lineId: l.id, unitPrice: Number(l.unitPrice) })) }) } }, [invoice, form])
  return (
    <Modal open={!!invoice} width={720} title={invoice ? `قطعی کردن قیمت فاکتور ${invoice.number}` : ''} okText="قطعی شود" cancelText="انصراف" onCancel={() => onClose(false)} destroyOnClose maskClosable={false}
      onOk={async () => { const v = await form.validateFields(); if (await run(() => api.post(`/invoices/${invoice.id}/finalize-price`, v))) onClose(true) }}>
      <Form form={form} layout="vertical" style={{ marginTop: 12 }}>
        <Form.Item name="docDate" label="تاریخ" rules={[{ required: true, message: 'الزامی' }]}><JDate /></Form.Item>
        {invoice?.lines.map((l, i) => (
          <div className="line-row" key={l.id}>
            <Form.Item name={['lines', i, 'id']} hidden><Input /></Form.Item>
            <Form.Item name={['lines', i, 'lineId']} hidden><Input /></Form.Item>
            <Form.Item label="کالا"><Input disabled value={`${l.productName} (${l.refCode})`} style={{ width: 300 }} /></Form.Item>
            <Form.Item label="مقدار"><Input disabled value={num(l.quantity)} style={{ width: 100 }} /></Form.Item>
            <Form.Item name={['lines', i, 'unitPrice']} label="قیمت قطعی" rules={[{ required: true, message: 'الزامی' }]}><MoneyInput /></Form.Item>
          </div>
        ))}
      </Form>
      <p style={{ color: '#4a4a4a', fontSize: 12.5 }}>اختلاف به حساب تأمین‌کننده می‌رود و قیمت تمام‌شده‌ی همه‌ی تولیدهایی که از این بار استفاده کرده‌اند دوباره حساب می‌شود.</p>
    </Modal>
  )
}

function InvoiceDoc({ id, onClose, onChanged, onCorrect }) {
  const { data: i, reload } = useFetch(id ? `/invoices/${id}` : null, [id])
  const run = useAction()
  const [pay, setPay] = useState(null)
  const [finalizing, setFinalizing] = useState(null)
  const active = i?.status === 'ACTIVE'
  const money2 = i?.currency === 'IRR' ? money : (v) => num(v, 2)
  const refresh = () => { reload(); onChanged?.() }
  return (
    <Modal open={!!id} onCancel={onClose} width={900} footer={
      i && (
        <Space className="no-print" wrap>
          {active && ['SALE', 'PURCHASE'].includes(i.kind) && <Button type="primary" onClick={() => setPay(i)}>{i.kind === 'SALE' ? 'دریافت نقدی' : 'پرداخت نقدی'}</Button>}
          {active && i.kind === 'PURCHASE' && !i.priceFinal && <Button onClick={() => setFinalizing(i)}>قطعی کردن قیمت</Button>}
          {active && ['SALE', 'PURCHASE'].includes(i.kind) && <Button onClick={() => onCorrect(i)}>فاکتور اصلاحی</Button>}
          {active && (
            <Popconfirm title="این فاکتور باطل شود؟" okText="بله" cancelText="خیر" onConfirm={async () => { if (await run(() => api.post(`/invoices/${id}/void`), 'باطل شد')) refresh() }}>
              <Button danger>ابطال</Button>
            </Popconfirm>
          )}
          <PrintButton />
          <Button onClick={onClose}>بستن</Button>
        </Space>
      )
    }>
      {i && (
        <div className="print-area doc">
          <PrintHeader />
          <h2>{TITLES[i.kind]} {['SALE', 'PURCHASE'].includes(i.kind) && (i.official ? 'رسمی' : 'غیررسمی')} {i.status === 'VOID' && <Tag color="red">باطل شده</Tag>} {i.kind === 'PURCHASE' && !i.priceFinal && <Tag color="gold">قیمت موقت</Tag>}</h2>
          <div className="meta">
            <div>شماره: <b>{i.number}</b></div>
            <div>تاریخ: {jdate(i.docDate)}</div>
            <div>طرف حساب: {i.partyName} ({i.partySerial})</div>
            {i.partyPhone && <div>تلفن: {i.partyPhone}</div>}
            {i.waybillNumber && <div>حواله: {i.waybillNumber}</div>}
            {i.voucherNumber && <div className="no-print">سند حسابداری: {i.voucherNumber}</div>}
            {i.paymentMethod && <div>نحوه تسویه: {LABELS.payMethod[i.paymentMethod]}</div>}
            {i.currency !== 'IRR' && <div>ارز: {i.currency} با نرخ {num(i.exchangeRate)}</div>}
            {i.description && <div>توضیحات: {i.description}</div>}
          </div>
          <table>
            <thead><tr><th>کالا</th><th>عطف</th><th>واحد</th><th>مقدار</th><th>قیمت واحد</th><th>مبلغ</th></tr></thead>
            <tbody>
              {i.lines.map((l) => <tr key={l.id}><td>{l.productName}</td><td dir="ltr" style={{ textAlign: 'right' }}>{l.refCode}</td><td>{l.unit}</td><td>{num(l.quantity)}</td><td>{money2(l.unitPrice)}</td><td>{money2(l.amount)}</td></tr>)}
              <tr><th colSpan={5}>جمع</th><th>{money2(i.subtotal)}</th></tr>
              {Number(i.discount) > 0 && <tr><th colSpan={5}>تخفیف</th><th>{money2(i.discount)}</th></tr>}
              {Number(i.shippingCost) > 0 && <tr><th colSpan={5}>هزینه حمل ({i.shippingPayer === 'PARTY' ? 'با مشتری' : 'با ما'})</th><th>{money2(i.shippingCost)}</th></tr>}
              <tr><th colSpan={5}>مبلغ نهایی</th><th>{money2(i.total)}</th></tr>
              {i.currency !== 'IRR' && <tr><th colSpan={5}>معادل ریالی</th><th>{money(i.totalRial)}</th></tr>}
            </tbody>
          </table>
          {['SALE', 'PURCHASE'].includes(i.kind) && (
            <div className="meta" style={{ marginTop: 10 }}>
              <div>پرداخت‌شده: {money(i.paid)} ریال</div>
              {Number(i.returned) > 0 && <div>مرجوعی: {money(i.returned)} ریال</div>}
              <div>مانده: <b>{money(i.remaining)}</b> ریال</div>
            </div>
          )}
          <div className="sign"><span>امضای فروشنده</span><span>امضای خریدار</span></div>
        </div>
      )}
      {i && i.payments?.length > 0 && (
        <div className="no-print" style={{ marginTop: 12 }}>
          <div className="section-title">پرداخت‌ها</div>
          <Table size="small" pagination={false} rowKey="id" dataSource={i.payments} columns={[
            { title: 'تاریخ', dataIndex: 'docDate', render: jdate },
            { title: 'روش', dataIndex: 'method', render: (v) => LABELS.payMethod[v] },
            { title: 'مبلغ', dataIndex: 'amount', render: money, align: 'left' },
            { title: 'شماره چک', dataIndex: 'checkNumber' },
            { title: 'وضعیت', dataIndex: 'status', render: (v) => (v === 'VOID' ? <Tag color="red">باطل</Tag> : <Tag color="green">فعال</Tag>) },
          ]} />
        </div>
      )}
      {i && <Attachments ownerType="invoice" ownerId={i.id} />}
      <PayModal invoice={pay} onClose={(c) => { setPay(null); if (c) refresh() }} />
      <FinalizeModal invoice={finalizing} onClose={(c) => { setFinalizing(null); if (c) refresh() }} />
    </Modal>
  )
}

export default function Invoices() {
  const { kind } = useParams()
  const [includeVoid, setIncludeVoid] = useState(false)
  const { data, loading, reload } = useFetch(`/invoices?kind=${kind}&includeVoid=${includeVoid}`, [kind, includeVoid])
  const [formOpen, setFormOpen] = useState(false)
  const [viewId, setViewId] = useState(null)
  const [correcting, setCorrecting] = useState(null)
  const money2 = (r) => (r.currency === 'IRR' ? money(r.total) : `${num(r.total, 2)} ${r.currency}`)
  const columns = [
    col('شماره فاکتور', 'number'),
    ...(['PURCHASE', 'SALE'].includes(kind) ? [{ title: 'نوع', dataIndex: 'official', noExport: true, render: (v) => (v ? <Tag color="blue">رسمی</Tag> : <Tag>غیررسمی</Tag>) }] : []),
    col('تاریخ', 'docDate', 'date'),
    col('کد سریال', 'partySerial'),
    col('نام و نام خانوادگی', 'partyName'),
    col('کالا', 'productNames'),
    col('مقدار', 'totalQuantity', 'qty'),
    col('عطف انبار', 'lotRefs'),
    { title: 'مبلغ', dataIndex: 'total', noExport: true, align: 'left', render: (_, r) => money2(r) },
    col('مبلغ ریالی', 'totalRial', 'money'),
    ...(['PURCHASE', 'SALE'].includes(kind) ? [col('پرداخت‌شده', 'paid', 'money'), col('مانده', 'remaining', 'money')] : []),
    ...(kind === 'PURCHASE' ? [{ title: 'قیمت', dataIndex: 'priceFinal', noExport: true, render: (v) => (v ? <Tag color="green">قطعی</Tag> : <Tag color="gold">موقت</Tag>) }] : []),
    { title: 'وضعیت', dataIndex: 'status', noExport: true, render: (v) => (v === 'VOID' ? <Tag color="red">باطل</Tag> : <Tag color="green">فعال</Tag>) },
    { title: '', key: 'v', noExport: true, render: (_, r) => <Button size="small" icon={<EyeOutlined />} aria-label="مشاهده" onClick={() => setViewId(r.id)} /> },
  ]
  const closeForm = (id) => { setFormOpen(false); setCorrecting(null); if (id) { reload(); setViewId(id) } }
  return (
    <>
      <DataTable title={TITLES[kind]} columns={columns} rows={data} loading={loading} onReload={reload}
        extra={<>
          <Button type="primary" icon={<PlusOutlined />} onClick={() => setFormOpen(true)}>ثبت {TITLES[kind]}</Button>
          <Checkbox checked={includeVoid} onChange={(e) => setIncludeVoid(e.target.checked)}>نمایش باطل و اصلاح‌شده‌ها</Checkbox>
        </>} />
      {['PURCHASE', 'SALE'].includes(kind) && <WaybillInvoiceForm kind={correcting?.kind || kind} open={formOpen || !!correcting} correcting={correcting} onClose={closeForm} />}
      {kind === 'PROFORMA' && <ProformaForm open={formOpen} onClose={closeForm} />}
      {kind === 'SALE_RETURN' && <ReturnForm open={formOpen} onClose={closeForm} />}
      <InvoiceDoc id={viewId} onClose={() => setViewId(null)} onChanged={reload} onCorrect={(i) => { setViewId(null); setCorrecting(i) }} />
    </>
  )
}
