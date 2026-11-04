import { useEffect, useState } from 'react'
import { Alert, Button, Form, Input, Modal, Radio, Space, Tag } from 'antd'
import { PlusOutlined } from '@ant-design/icons'
import DataTable, { col } from '../components/DataTable.jsx'
import { QtyInput, SelectBox } from '../components/Fields.jsx'
import JDate from '../components/JDate.jsx'
import { api } from '../lib/api.js'
import { useAction, useFetch, usePerm } from '../lib/hooks.js'
import { LABELS, num, todayIso } from '../lib/format.js'

function QcForm({ open, onClose }) {
  const [form] = Form.useForm()
  const run = useAction()
  const { data: lots } = useFetch(open ? '/stock/lots' : null, [open])
  const decision = Form.useWatch('decision', form)
  const lotKey = Form.useWatch('lotKey', form)
  useEffect(() => { if (open) { form.resetFields(); form.setFieldsValue({ docDate: todayIso(), decision: 'ACCEPTED', stage: 'INCOMING' }) } }, [open, form])
  const nutLots = (lots || []).filter((l) => l.kind === 'NUT')
  const options = nutLots.map((l) => ({ value: `${l.lotId}:${l.warehouseId}`, label: `${l.refCode} | ${l.productName} | ${l.partyName || ''} | ${l.warehouseName} | موجودی ${num(l.balance)}` }))
  const selected = nutLots.find((l) => `${l.lotId}:${l.warehouseId}` === lotKey)
  return (
    <Modal open={open} title="ثبت کنترل کیفیت" width={820} okText="ثبت" cancelText="انصراف" onCancel={() => onClose(false)} destroyOnClose maskClosable={false}
      onOk={async () => {
        const v = await form.validateFields()
        const [lotId, warehouseId] = v.lotKey.split(':').map(Number)
        if (await run(() => api.post('/qc', { ...v, lotId, warehouseId, lotKey: undefined }))) onClose(true)
      }}>
      <Form form={form} layout="vertical" style={{ marginTop: 12 }}>
        <Space wrap align="start">
          <Form.Item name="docDate" label="تاریخ" rules={[{ required: true, message: 'الزامی' }]}><JDate /></Form.Item>
          <Form.Item name="stage" label="مرحله"><Radio.Group options={[{ value: 'INCOMING', label: 'بار ورودی' }, { value: 'OUTPUT', label: 'خروجی تولید' }]} /></Form.Item>
        </Space>
        <Form.Item name="lotKey" label="عطف" rules={[{ required: true, message: 'الزامی' }]}><SelectBox options={options} style={{ width: '100%' }} /></Form.Item>
        {selected && <Alert type="info" style={{ marginBottom: 12 }} message={`وزن ناخالص ${num(selected.grossWeight)} | ضایعات ثبت‌شده ${num(selected.wasteWeight)} | وزن خالص ${num(selected.netWeight)} کیلو`} />}
        <Space wrap align="start">
          <Form.Item name="kil" label="کیل"><QtyInput min={0} /></Form.Item>
          <Form.Item name="countValue" label="شمارش"><QtyInput min={0} /></Form.Item>
          <Form.Item name="gradeNote" label="درجه‌بندی"><Input style={{ width: 150 }} /></Form.Item>
          <Form.Item name="wasteWeight" label="ضایعات (کیسه، خاک، نخ)" extra="از وزن ناخالص کم می‌شود"><QtyInput min={0} /></Form.Item>
        </Space>
        <Form.Item name="decision" label="نتیجه"><Radio.Group optionType="button" options={Object.entries(LABELS.qc).map(([value, label]) => ({ value, label }))} /></Form.Item>
        {decision !== 'ACCEPTED' && (
          <Space wrap align="start">
            <Form.Item name="rejectedWeight" label="وزن مرجوعی" extra={decision === 'REJECTED' ? 'خالی بماند یعنی همه‌ی موجودی عطف' : undefined} rules={decision === 'PARTIAL' ? [{ required: true, message: 'الزامی' }] : undefined}><QtyInput min={0} /></Form.Item>
            <Form.Item name="rejectedBags" label="کیسه‌ی مرجوعی"><QtyInput min={0} precision={0} /></Form.Item>
          </Space>
        )}
        <Form.Item name="note" label="توضیحات"><Input.TextArea rows={2} /></Form.Item>
      </Form>
    </Modal>
  )
}

export default function QC() {
  const perm = usePerm()
  const { data, loading, reload } = useFetch('/qc')
  const [open, setOpen] = useState(false)
  const columns = [
    col('تاریخ', 'docDate', 'date'),
    { title: 'مرحله', dataIndex: 'stage', render: (v) => (v === 'INCOMING' ? 'بار ورودی' : 'خروجی تولید') },
    { ...col('عطف', 'refCode'), render: (v) => <span dir="ltr">{v}</span> },
    col('کالا', 'productName'),
    col('تأمین‌کننده', 'partyName'),
    col('کیل', 'kil', 'qty'),
    col('شمارش', 'countValue', 'qty'),
    col('درجه‌بندی', 'gradeNote'),
    col('ضایعات', 'wasteWeight', 'qty'),
    { ...col('نتیجه', 'decision', LABELS.qc), render: (v) => <Tag color={v === 'ACCEPTED' ? 'green' : v === 'PARTIAL' ? 'gold' : 'red'}>{LABELS.qc[v]}</Tag> },
    col('وزن مرجوعی', 'rejectedWeight', 'qty'),
    col('ثبت‌کننده', 'createdBy'),
    col('توضیحات', 'note'),
  ]
  return (
    <>
      <h1 className="page-title">کنترل کیفیت</h1>
      <DataTable title="کنترل کیفیت" columns={columns} rows={data} loading={loading} onReload={reload}
        extra={perm.stockWrite && <Button type="primary" icon={<PlusOutlined />} onClick={() => setOpen(true)}>ثبت کنترل کیفیت</Button>} />
      <QcForm open={open} onClose={(c) => { setOpen(false); if (c) reload() }} />
    </>
  )
}
