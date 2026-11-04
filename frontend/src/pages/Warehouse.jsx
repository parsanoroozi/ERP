import { useEffect, useMemo, useState } from 'react'
import { Button, Form, Input, Modal, Space, Tabs, Tag } from 'antd'
import DataTable, { col } from '../components/DataTable.jsx'
import { MoneyInput, QtyInput, SelectBox, Stat } from '../components/Fields.jsx'
import JDate from '../components/JDate.jsx'
import { NutFields } from './ProductPicker.jsx'
import { api } from '../lib/api.js'
import { useAction, useFetch, useOptions, usePerm } from '../lib/hooks.js'
import { LABELS, dateTime, num, todayIso } from '../lib/format.js'

const MOVE_COLORS = { RECEIPT: 'green', PRODUCTION_IN: 'green', MIX_IN: 'cyan', TRANSFER_IN: 'cyan', CUSTOMER_RETURN: 'cyan', OPENING: 'green', ISSUE: 'red', PRODUCTION_OUT: 'orange', MIX_OUT: 'orange', TRANSFER_OUT: 'orange', RETURN_TO_SUPPLIER: 'red', QC_WASTE: 'gold', VOID: 'default', ADJUSTMENT: 'purple', SUPPLY_USE: 'orange' }

function ToolModal({ title, open, onClose, onSubmit, children, initial }) {
  const [form] = Form.useForm()
  const run = useAction()
  useEffect(() => { if (open) { form.resetFields(); form.setFieldsValue({ docDate: todayIso(), ...initial }) } }, [open, form, initial])
  return (
    <Modal open={open} title={title} width={780} okText="ثبت" cancelText="انصراف" onCancel={() => onClose(false)} destroyOnClose maskClosable={false}
      onOk={async () => { const v = await form.validateFields(); if (await run(() => onSubmit(v))) onClose(true) }}>
      <Form form={form} layout="vertical" style={{ marginTop: 12 }}>{children}</Form>
    </Modal>
  )
}

function lotLabel(l) { return `${l.refCode} | ${l.productName} | موجودی ${num(l.balance)}` }

export default function Warehouse() {
  const perm = usePerm()
  const { data: warehouses } = useFetch('/master/warehouses')
  const { data: me } = useFetch('/auth/me')
  const visible = useMemo(() => (warehouses || []).filter((w) => w.active && (!perm.keeper || (me?.warehouseIds || []).includes(w.id))), [warehouses, me, perm.keeper])
  const [active, setActive] = useState(null)
  useEffect(() => { if (!active && visible.length) setActive(String(visible[0].id)) }, [visible, active])
  const whId = active ? Number(active) : null
  const wh = visible.find((w) => w.id === whId)

  const summary = useFetch(whId ? `/stock/summary?warehouseId=${whId}` : null, [whId])
  const lots = useFetch(whId ? `/stock/lots?warehouseId=${whId}` : null, [whId])
  const moves = useFetch(whId ? `/stock/movements?warehouseId=${whId}` : null, [whId])
  const refresh = () => { summary.reload(); lots.reload(); moves.reload() }
  const [tool, setTool] = useState(null)
  const lists = {
    commodities: useOptions('/master/commodities'),
    types: useOptions('/master/product-types'),
    varieties: useOptions('/master/varieties'),
  }
  const lotOptions = (lots.data || []).map((l) => ({ value: l.lotId, label: lotLabel(l) }))

  const moveColumns = [
    col('ردیف', 'rowNo', 'int'),
    col('کالا', 'commodity'),
    col('نوع کالا', 'productType'),
    col('نژاد کالا', 'variety'),
    { ...col('نام کالا', 'productName'), },
    col('دسته‌بندی', 'packCategory', LABELS.pack),
    col('نام تأمین‌کننده', 'partyName'),
    col('تاریخ ورود', 'docDate', 'date'),
    { title: 'ساعت ثبت', dataIndex: 'at', render: (v) => dateTime(v).split(' ')[1], noExport: true },
    col('تعداد کیسه / کارتن', 'packs', 'int'),
    col('وزن ناخالص', 'grossWeight', 'qty'),
    col('وزن خالص', 'netWeight', 'qty'),
    col('مقدار حرکت', 'quantity', 'qty'),
    col('کیل', 'kil', 'qty'),
    col('شمارش', 'countValue', 'qty'),
    col('واحد', 'unit'),
    { ...col('عطف انبار', 'refCode'), render: (v) => <span dir="ltr">{v}</span> },
    { ...col('نوع عطف', 'type', LABELS.movement), render: (v) => <Tag color={MOVE_COLORS[v]}>{LABELS.movement[v] || v}</Tag> },
    col('توضیح', 'note'),
  ]
  const lotColumns = [
    { ...col('عطف', 'refCode'), render: (v) => <span dir="ltr">{v}</span> },
    col('کالا', 'productName'),
    col('تأمین‌کننده', 'partyName'),
    col('دسته‌بندی', 'packCategory', LABELS.pack),
    col('موجودی', 'balance', 'qty'),
    col('بسته', 'packs', 'int'),
    col('واحد', 'unit'),
    col('کیل', 'kil', 'qty'),
    col('شمارش', 'countValue', 'qty'),
    ...(perm.finance ? [col('بهای واحد', 'unitCost', 'money'), { ...col('وضعیت قیمت', 'priceStatus', LABELS.price), render: (v) => <Tag color={v === 'FINAL' ? 'green' : v === 'PROVISIONAL' ? 'gold' : 'default'}>{LABELS.price[v]}</Tag> }] : []),
  ]

  return (
    <>
      <h1 className="page-title">موجودی و گردش انبار</h1>
      <Tabs activeKey={active} onChange={setActive} items={visible.map((w) => ({ key: String(w.id), label: w.name }))} />
      {wh && (
        <>
          <div className="cards">
            {(summary.data || []).map((s) => <Stat key={s.label} label={`موجودی ${s.label}`} value={s.balance} unit={s.unit} />)}
            {(summary.data || []).length === 0 && <div className="stat"><div className="label">این انبار هنوز موجودی ندارد</div></div>}
          </div>
          <Space wrap style={{ marginBottom: 12 }}>
            {perm.stockWrite && <Button onClick={() => setTool('mix')}>میکس</Button>}
            {perm.admin && <Button onClick={() => setTool('adjust')}>اصلاح موجودی</Button>}
            {perm.admin && <Button onClick={() => setTool('opening')}>موجودی اول دوره</Button>}
          </Space>
          <Tabs items={[
            { key: 'moves', label: 'گردش انبار', children: <DataTable title={`گردش ${wh.name}`} columns={moveColumns} rows={moves.data} loading={moves.loading} onReload={refresh} /> },
            { key: 'lots', label: 'موجودی به تفکیک عطف', children: <DataTable title={`موجودی ${wh.name}`} columns={lotColumns} rows={lots.data} loading={lots.loading} onReload={refresh} rowKey={(r) => `${r.lotId}-${r.warehouseId}`} /> },
          ]} />
        </>
      )}

      <ToolModal title="میکس" open={tool === 'mix'} initial={{ warehouseId: whId, sources: [{}], packCategory: 'BAG' }}
        onClose={(c) => { setTool(null); if (c) refresh() }}
        onSubmit={(v) => api.post('/stock/mix', { ...v, warehouseId: whId })}>
        <Space wrap align="start">
          <Form.Item name="docDate" label="تاریخ" rules={[{ required: true, message: 'الزامی' }]}><JDate /></Form.Item>
          <Form.Item name="packs" label="تعداد بسته‌ی نتیجه"><QtyInput min={0} precision={0} /></Form.Item>
          <Form.Item name="packCategory" label="بسته‌بندی نتیجه"><SelectBox options={Object.entries(LABELS.pack).map(([value, label]) => ({ value, label }))} allowClear={false} style={{ width: 130 }} /></Form.Item>
        </Space>
        <Form.List name="sources">
          {(fields, { add, remove }) => (
            <>
              {fields.map(({ key, name }) => (
                <div className="line-row" key={key}>
                  <Form.Item name={[name, 'lotId']} label="عطف" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={lotOptions} style={{ width: 400 }} /></Form.Item>
                  <Form.Item name={[name, 'quantity']} label="مقدار" rules={[{ required: true, message: 'الزامی' }]}><QtyInput min={0} /></Form.Item>
                  <Form.Item label=" "><Button type="text" danger onClick={() => remove(name)}>حذف</Button></Form.Item>
                </div>
              ))}
              <Button onClick={() => add({})}>افزودن عطف</Button>
            </>
          )}
        </Form.List>
      </ToolModal>

      <ToolModal title="اصلاح موجودی" open={tool === 'adjust'} onClose={(c) => { setTool(null); if (c) refresh() }}
        onSubmit={(v) => api.post('/stock/adjust', { ...v, warehouseId: whId })}>
        <Space wrap align="start">
          <Form.Item name="docDate" label="تاریخ" rules={[{ required: true, message: 'الزامی' }]}><JDate /></Form.Item>
          <Form.Item name="lotId" label="عطف" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={lotOptions} style={{ width: 380 }} /></Form.Item>
          <Form.Item name="quantity" label="مقدار (افزایش مثبت، کاهش منفی)" rules={[{ required: true, message: 'الزامی' }]}><QtyInput /></Form.Item>
          <Form.Item name="note" label="دلیل" rules={[{ required: true, message: 'دلیل الزامی است' }]}><Input style={{ width: 320 }} /></Form.Item>
        </Space>
      </ToolModal>

      <ToolModal title="موجودی اول دوره" open={tool === 'opening'} onClose={(c) => { setTool(null); if (c) refresh() }}
        onSubmit={(v) => api.post('/stock/opening', { ...v, warehouseId: whId })}>
        <Space wrap align="start">
          <Form.Item name="docDate" label="تاریخ" rules={[{ required: true, message: 'الزامی' }]}><JDate /></Form.Item>
          <NutFields lists={lists} />
          <Form.Item name="quantity" label="مقدار (کیلو)" rules={[{ required: true, message: 'الزامی' }]}><QtyInput min={0} /></Form.Item>
          <Form.Item name="packs" label="تعداد بسته"><QtyInput min={0} precision={0} /></Form.Item>
          <Form.Item name="unitPrice" label="قیمت واحد"><MoneyInput /></Form.Item>
        </Space>
      </ToolModal>
    </>
  )
}
