import { useEffect, useState } from 'react'
import { useParams } from 'react-router-dom'
import { Button, Checkbox, Drawer, Form, Input, Modal, Popconfirm, Radio, Space, Tag } from 'antd'
import { DeleteOutlined, EyeOutlined, PlusOutlined } from '@ant-design/icons'
import DataTable, { col } from '../components/DataTable.jsx'
import { Attachments, MoneyInput, PrintButton, QtyInput, SelectBox } from '../components/Fields.jsx'
import JDate from '../components/JDate.jsx'
import { NutFields } from './ProductPicker.jsx'
import { api } from '../lib/api.js'
import { useAction, useFetch, useOptions, usePerm } from '../lib/hooks.js'
import { dateTime, jdate, money, num, todayIso } from '../lib/format.js'
import PrintHeader from '../components/PrintHeader.jsx'

const TITLES = { IN: 'حواله ورود', OUT: 'حواله خروج', TRANSFER: 'حواله انتقال' }

function ReceiptLines({ lists }) {
  const form = Form.useFormInstance()
  const lines = Form.useWatch('lines', form) || []
  const totalW = lines.reduce((s, l) => s + (Number(l?.grossWeight) || 0), 0)
  const totalB = lines.reduce((s, l) => s + (Number(l?.bags) || 0), 0)
  return (
    <Form.List name="lines">
      {(fields, { add, remove }) => (
        <>
          {fields.map(({ key, name }) => {
            const isSupply = lines[name]?.isSupply
            return (
              <div className="line-row" key={key}>
                <Form.Item name={[name, 'isSupply']} label="ملزومات" valuePropName="checked"><Checkbox /></Form.Item>
                {isSupply
                  ? <Form.Item name={[name, 'productId']} label="کالای ملزومات" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={lists.supplies} style={{ width: 240 }} /></Form.Item>
                  : <NutFields name={name} prefix={['lines']} lists={lists} stage="RAW" />}
                <Form.Item name={[name, 'grossWeight']} label={isSupply ? 'تعداد' : 'وزن ناخالص (کیلو)'} rules={[{ required: true, message: 'الزامی' }]}><QtyInput min={0} /></Form.Item>
                {!isSupply && <Form.Item name={[name, 'wasteWeight']} label="ضایعات (کیسه، خاک، نخ)"><QtyInput min={0} /></Form.Item>}
                {!isSupply && <Form.Item name={[name, 'bags']} label="تعداد کیسه"><QtyInput min={0} precision={0} style={{ width: 90 }} /></Form.Item>}
                <Form.Item label=" "><Button type="text" danger icon={<DeleteOutlined />} aria-label="حذف ردیف" onClick={() => remove(name)} /></Form.Item>
              </div>
            )
          })}
          <Space style={{ marginBottom: 12 }}>
            <Button icon={<PlusOutlined />} onClick={() => add({})}>افزودن ردیف</Button>
            <span>مجموع وزن پارت: <b>{num(totalW)}</b> کیلو</span>
            <span>مجموع کیسه: <b>{num(totalB)}</b></span>
          </Space>
        </>
      )}
    </Form.List>
  )
}

function IssueLines({ warehouseId, lists }) {
  const { data: lots } = useFetch(warehouseId ? `/stock/lots?warehouseId=${warehouseId}` : null, [warehouseId])
  const form = Form.useFormInstance()
  const lines = Form.useWatch('lines', form) || []
  const lotOptions = (lots || []).filter((l) => l.kind === 'NUT').map((l) => ({ value: l.lotId, label: `${l.refCode} | ${l.productName} | موجودی ${num(l.balance)}` }))
  return (
    <Form.List name="lines">
      {(fields, { add, remove }) => (
        <>
          {fields.map(({ key, name }) => {
            const isSupply = lines[name]?.isSupply
            return (
              <div className="line-row" key={key}>
                <Form.Item name={[name, 'isSupply']} label="ملزومات" valuePropName="checked"><Checkbox /></Form.Item>
                {isSupply
                  ? <Form.Item name={[name, 'productId']} label="کالای ملزومات" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={lists.supplies} style={{ width: 280 }} /></Form.Item>
                  : <Form.Item name={[name, 'lotId']} label="عطف" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={lotOptions} style={{ width: 380 }} notFoundContent="اول انبار را انتخاب کنید" /></Form.Item>}
                <Form.Item name={[name, 'quantity']} label={isSupply ? 'تعداد' : 'مقدار (کیلو)'} rules={[{ required: true, message: 'الزامی' }]}><QtyInput min={0} /></Form.Item>
                {!isSupply && <Form.Item name={[name, 'bags']} label="تعداد بسته"><QtyInput min={0} precision={0} style={{ width: 90 }} /></Form.Item>}
                <Form.Item label=" "><Button type="text" danger icon={<DeleteOutlined />} aria-label="حذف ردیف" onClick={() => remove(name)} /></Form.Item>
              </div>
            )
          })}
          <Button icon={<PlusOutlined />} style={{ marginBottom: 12 }} onClick={() => add({})}>افزودن ردیف</Button>
        </>
      )}
    </Form.List>
  )
}

function WaybillForm({ direction, open, onClose }) {
  const [form] = Form.useForm()
  const run = useAction()
  const [saving, setSaving] = useState(false)
  const perm = usePerm()
  const { user } = usePermUser()
  const warehouses = useOptions('/master/warehouses', 'name', (w) => w.active && (!perm.keeper || (user?.warehouseIds || []).includes(w.id)))
  const allWarehouses = useOptions('/master/warehouses')
  const branches = useOptions('/master/branches')
  const transport = useOptions('/master/lookups', 'label', (l) => l.category === 'TRANSPORT' && l.active)
  const parties = useOptions(`/parties${direction === 'IN' ? '?role=supplier' : ''}`, (r) => `${r.fullName} (${r.serial})`)
  const lists = {
    commodities: useOptions('/master/commodities'),
    types: useOptions('/master/product-types'),
    varieties: useOptions('/master/varieties'),
    supplies: useOptions('/products?kind=SUPPLY'),
  }
  const warehouseId = Form.useWatch('warehouseId', form)
  const partyId = Form.useWatch('partyId', form)
  const selectedParty = parties.find((p) => p.value === partyId)?.row
  useEffect(() => { if (open) { form.resetFields(); form.setFieldsValue({ docDate: todayIso(), transportPayer: 'US', lines: [{}] }) } }, [open, form])
  const submit = async () => {
    const v = await form.validateFields()
    setSaving(true)
    const r = await run(() => api.post('/waybills', { ...v, direction }))
    setSaving(false)
    if (r) onClose(r.id)
  }
  return (
    <Drawer open={open} width={980} title={`ثبت ${TITLES[direction]}`} onClose={() => onClose(null)} destroyOnClose maskClosable={false}
      extra={<Button type="primary" loading={saving} onClick={submit}>ثبت حواله</Button>}>
      <Form form={form} layout="vertical">
        <div className="section-title">اطلاعات {direction === 'IN' ? 'تأمین‌کننده' : 'طرف حساب'}</div>
        <Space wrap align="start">
          {direction !== 'TRANSFER' && <Form.Item name="partyId" label={direction === 'IN' ? 'نام تأمین‌کننده' : 'نام مشتری'} rules={direction === 'IN' ? [{ required: true, message: 'الزامی' }] : undefined}><SelectBox options={parties} style={{ width: 260 }} /></Form.Item>}
          {selectedParty && <Form.Item label="کد سریال"><Input disabled value={selectedParty.serial} style={{ width: 100 }} /></Form.Item>}
          {selectedParty && <Form.Item label="شماره تماس"><Input disabled value={selectedParty.phone || ''} style={{ width: 140 }} dir="ltr" /></Form.Item>}
        </Space>
        <div className="section-title">اطلاعات حواله</div>
        <Space wrap align="start">
          <Form.Item name="docDate" label="تاریخ حواله" rules={[{ required: true, message: 'الزامی' }]}><JDate /></Form.Item>
          <Form.Item name="branchId" label="نام شعبه"><SelectBox options={branches} style={{ width: 130 }} placeholder="از روی انبار" /></Form.Item>
          <Form.Item name="warehouseId" label={direction === 'TRANSFER' ? 'انبار مبدأ' : 'انبار'} rules={[{ required: true, message: 'الزامی' }]}>
            <SelectBox options={warehouses} style={{ width: 210 }} onChange={() => { if (direction !== 'IN') form.setFieldValue('lines', [{}]) }} />
          </Form.Item>
          {direction === 'TRANSFER' && <Form.Item name="toWarehouseId" label="انبار مقصد" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={allWarehouses} style={{ width: 210 }} /></Form.Item>}
          <Form.Item name="transportTypeId" label="نوع حمل"><SelectBox options={transport} style={{ width: 120 }} /></Form.Item>
          <Form.Item name="billNumber" label="شماره بارنامه"><Input dir="ltr" style={{ width: 130 }} /></Form.Item>
          <Form.Item name="transportCost" label="هزینه حمل"><MoneyInput /></Form.Item>
          {direction !== 'IN' && (
            <Form.Item name="transportPayer" label="هزینه حمل با">
              <Radio.Group options={[{ value: 'US', label: 'ما' }, { value: 'PARTY', label: 'مشتری' }]} />
            </Form.Item>
          )}
          <Form.Item name="driverName" label="نام راننده"><Input style={{ width: 150 }} /></Form.Item>
          <Form.Item name="vehiclePlate" label="پلاک خودرو"><Input style={{ width: 120 }} /></Form.Item>
          <Form.Item name="driverPhone" label="تلفن راننده"><Input dir="ltr" style={{ width: 130 }} /></Form.Item>
          {direction === 'IN' && <Form.Item name="originNote" label="مبدأ بار (در صورت مستقل بودن)"><Input style={{ width: 210 }} /></Form.Item>}
          <Form.Item name="description" label="توضیحات"><Input style={{ width: 260 }} /></Form.Item>
        </Space>
        <div className="section-title">جزئیات کالا</div>
        {direction === 'IN' ? <ReceiptLines lists={lists} /> : <IssueLines warehouseId={warehouseId} lists={lists} />}
        {direction === 'IN' && <p style={{ color: '#4a4a4a', fontSize: 12.5 }}>عکس بار، بارنامه و خودرو را بعد از ثبت، در صفحه‌ی حواله پیوست کنید.</p>}
      </Form>
    </Drawer>
  )
}

function usePermUser() {
  const { data } = useFetch('/auth/me')
  return { user: data }
}

export function WaybillDoc({ id, onClose, onVoided }) {
  const { data: w } = useFetch(id ? `/waybills/${id}` : null, [id])
  const perm = usePerm()
  const run = useAction()
  return (
    <Modal open={!!id} onCancel={onClose} width={860} footer={
      <Space className="no-print">
        {w && perm.stockWrite && w.status === 'ACTIVE' && (
          <Popconfirm title="این حواله باطل شود؟" okText="بله" cancelText="خیر" onConfirm={async () => { if (await run(() => api.post(`/waybills/${id}/void`), 'باطل شد')) { onVoided?.(); onClose() } }}>
            <Button danger>ابطال حواله</Button>
          </Popconfirm>
        )}
        <PrintButton />
        <Button onClick={onClose}>بستن</Button>
      </Space>
    }>
      {w && (
        <div className="print-area doc">
          <PrintHeader />
          <h2>{TITLES[w.direction]} {w.status === 'VOID' && <Tag color="red">باطل شده</Tag>}</h2>
          <div className="meta">
            <div>شماره حواله: <b>{w.number}</b></div>
            <div>تاریخ حواله: {jdate(w.docDate)}</div>
            <div>تاریخ ثبت: {dateTime(w.createdAt)}</div>
            <div>شعبه: {w.branchName}</div>
            <div>انبار: {w.warehouseName}{w.toWarehouseName ? ` ← ${w.toWarehouseName}` : ''}</div>
            {w.partyName && <div>طرف حساب: {w.partyName} ({w.partySerial})</div>}
            {w.partyPhone && <div>تلفن: {w.partyPhone}</div>}
            {w.transportType && <div>نوع حمل: {w.transportType}</div>}
            {w.billNumber && <div>شماره بارنامه: {w.billNumber}</div>}
            <div>هزینه حمل: {money(w.transportCost)} ریال</div>
            {w.driverName && <div>راننده: {w.driverName}</div>}
            {w.vehiclePlate && <div>پلاک: {w.vehiclePlate}</div>}
            {w.driverPhone && <div>تلفن راننده: {w.driverPhone}</div>}
            {w.originNote && <div>مبدأ بار: {w.originNote}</div>}
            {w.description && <div>توضیحات: {w.description}</div>}
          </div>
          <table>
            <thead><tr><th>ردیف</th><th>کالا</th><th>عطف</th><th>واحد</th><th>وزن ناخالص</th><th>وزن خالص</th><th>تعداد</th></tr></thead>
            <tbody>
              {w.lines.map((l) => (
                <tr key={l.id}><td>{num(l.rowNo)}</td><td>{l.productName}</td><td dir="ltr" style={{ textAlign: 'right' }}>{l.refCode}</td><td>{l.productUnit}</td><td>{num(l.grossWeight)}</td><td>{num(l.netWeight)}</td><td>{num(l.bags)}</td></tr>
              ))}
              <tr><th colSpan={4}>مجموع</th><th>{num(w.lines.reduce((s, l) => s + Number(l.grossWeight), 0))}</th><th>{num(w.lines.reduce((s, l) => s + Number(l.netWeight), 0))}</th><th>{num(w.totalBags)}</th></tr>
            </tbody>
          </table>
          <div className="sign"><span>امضای انباردار</span><span>امضای راننده</span><span>امضای تحویل‌گیرنده</span></div>
        </div>
      )}
      {w && <Attachments ownerType="waybill" ownerId={w.id} canUpload={perm.stockWrite} canDelete={perm.admin} />}
    </Modal>
  )
}

export default function Waybills() {
  const { direction } = useParams()
  const perm = usePerm()
  const [includeVoid, setIncludeVoid] = useState(false)
  const { data, loading, reload } = useFetch(`/waybills?direction=${direction}&includeVoid=${includeVoid}`, [direction, includeVoid])
  const [formOpen, setFormOpen] = useState(false)
  const [viewId, setViewId] = useState(null)
  const columns = [
    col('شماره', 'number'),
    col('تاریخ', 'docDate', 'date'),
    col('شعبه', 'branchName'),
    col(direction === 'TRANSFER' ? 'مبدأ' : 'انبار', 'warehouseName'),
    ...(direction === 'TRANSFER' ? [col('مقصد', 'toWarehouseName')] : [col('طرف حساب', 'partyName')]),
    col('نوع حمل', 'transportType'),
    col('بارنامه', 'billNumber'),
    col('هزینه حمل', 'transportCost', 'money'),
    col('وزن کل', 'totalWeight', 'qty'),
    col('تعداد کیسه', 'totalBags', 'int'),
    ...(direction !== 'TRANSFER' ? [{ title: 'فاکتور', dataIndex: 'invoiceCount', noExport: true, render: (v) => (Number(v) > 0 ? <Tag color="green">دارد</Tag> : <Tag>ندارد</Tag>) }] : []),
    { title: 'وضعیت', dataIndex: 'status', noExport: true, render: (v) => (v === 'VOID' ? <Tag color="red">باطل</Tag> : <Tag color="green">فعال</Tag>) },
    { title: '', key: 'v', noExport: true, render: (_, r) => <Button size="small" icon={<EyeOutlined />} aria-label="مشاهده" onClick={() => setViewId(r.id)} /> },
  ]
  return (
    <>
      <DataTable title={TITLES[direction]} columns={columns} rows={data} loading={loading} onReload={reload}
        extra={<>
          {perm.stockWrite && <Button type="primary" icon={<PlusOutlined />} onClick={() => setFormOpen(true)}>ثبت حواله</Button>}
          <Checkbox checked={includeVoid} onChange={(e) => setIncludeVoid(e.target.checked)}>نمایش باطل‌شده‌ها</Checkbox>
        </>} />
      <WaybillForm key={direction} direction={direction} open={formOpen} onClose={(id) => { setFormOpen(false); if (id) { reload(); setViewId(id) } }} />
      <WaybillDoc id={viewId} onClose={() => setViewId(null)} onVoided={reload} />
    </>
  )
}
