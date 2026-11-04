import { useState } from 'react'
import { Button, Modal, Table, Tag } from 'antd'
import { FileSearchOutlined } from '@ant-design/icons'
import { CrudSection } from '../components/Fields.jsx'
import { col } from '../components/DataTable.jsx'
import { useFetch, useOptions, usePerm } from '../lib/hooks.js'
import { jdate, money } from '../lib/format.js'

function Statement({ id, onClose }) {
  const { data } = useFetch(id ? `/parties/${id}/statement` : null, [id])
  return (
    <Modal open={!!id} onCancel={onClose} footer={null} width={860} title={data ? `گردش حساب ${data.party.fullName}` : 'گردش حساب'}>
      <Table size="small" rowKey={(r, i) => i} dataSource={data?.rows} pagination={{ pageSize: 15, hideOnSinglePage: true }} scroll={{ x: 'max-content' }} columns={[
        { title: 'تاریخ', dataIndex: 'docDate', render: jdate },
        { title: 'سند', dataIndex: 'voucherNumber' },
        { title: 'شرح', dataIndex: 'description' },
        { title: 'بدهکار', dataIndex: 'debit', render: money, align: 'left' },
        { title: 'بستانکار', dataIndex: 'credit', render: money, align: 'left' },
        { title: 'مانده', dataIndex: 'balance', render: money, align: 'left' },
      ]} />
    </Modal>
  )
}

export default function Parties() {
  const perm = usePerm()
  const [statementId, setStatementId] = useState(null)
  const users = useOptions('/users/names', 'fullName')
  const commodities = useOptions('/master/commodities')
  const types = useOptions('/master/product-types')
  const varieties = useOptions('/master/varieties', (r) => `${r.commodityName} - ${r.name}`)
  const fields = [
    { name: 'fullName', label: 'نام و نام خانوادگی', required: true },
    { name: 'isCustomer', label: 'مشتری', type: 'switch' },
    { name: 'isSupplier', label: 'تأمین‌کننده', type: 'switch' },
    { name: 'personType', label: 'نوع شخص', type: 'select', options: [{ value: 'REAL', label: 'حقیقی' }, { value: 'LEGAL', label: 'حقوقی' }] },
    { name: 'nationalCode', label: 'کد ملی', ltr: true },
    { name: 'economicCode', label: 'کد اقتصادی (حقوقی)', ltr: true },
    { name: 'phone', label: 'شماره تماس', ltr: true },
    { name: 'accountNumber', label: 'شماره حساب', ltr: true },
    { name: 'province', label: 'استان' },
    { name: 'city', label: 'شهر' },
    { name: 'ownerUserId', label: 'مسئول', type: 'select', options: users },
    { name: 'commodityId', label: 'کالا', type: 'select', options: commodities },
    { name: 'productTypeId', label: 'نوع کالا', type: 'select', options: types },
    { name: 'varietyId', label: 'نژاد کالا', type: 'select', options: varieties },
    { name: 'creditLimit', label: 'سقف اعتبار', type: 'money', help: 'اگر بدهی از این مبلغ بگذرد هشدار داده می‌شود' },
    { name: 'active', label: 'فعال', type: 'switch' },
    { name: 'notes', label: 'توضیحات', type: 'textarea', wide: true },
  ]
  const columns = [
    col('کد سریال', 'serial'),
    { title: 'نوع', dataIndex: 'isCustomer', render: (_, r) => <>{r.isCustomer && <Tag color="green">مشتری</Tag>}{r.isSupplier && <Tag color="blue">تأمین‌کننده</Tag>}</>, noExport: true },
    col('نام و نام خانوادگی', 'fullName'),
    col('کد ملی', 'nationalCode'),
    col('شماره تماس', 'phone'),
    col('شماره حساب', 'accountNumber'),
    col('شهر', 'city'),
    col('مسئول', 'ownerName'),
    col('کالا', 'commodityName'),
    col('نوع کالا', 'productTypeName'),
    col('نژاد', 'varietyName'),
    col('سقف اعتبار', 'creditLimit', 'money'),
    col('گردش بدهکار', 'debitTotal', 'money'),
    col('گردش بستانکار', 'creditTotal', 'money'),
    { title: 'گردش حساب', key: 'st', noExport: true, render: (_, r) => <Button size="small" icon={<FileSearchOutlined />} onClick={() => setStatementId(r.id)} aria-label="گردش حساب" /> },
  ]
  return (
    <>
      <h1 className="page-title">مشتری و تأمین‌کننده</h1>
      <CrudSection title="طرف حساب" url="/parties" columns={columns} fields={fields} canEdit={perm.finance} initial={{ personType: 'REAL', active: true, isSupplier: true }} />
      <Statement id={statementId} onClose={() => setStatementId(null)} />
    </>
  )
}
