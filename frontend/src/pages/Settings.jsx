import { useMemo, useState } from 'react'
import { Button, Input, Space, Table, Tabs, Tag } from 'antd'
import DataTable, { col } from '../components/DataTable.jsx'
import { CrudSection, FormModal } from '../components/Fields.jsx'
import { api } from '../lib/api.js'
import { useAction, useFetch, useOptions, usePerm } from '../lib/hooks.js'
import { LABELS, WEEKDAYS, optionsOf } from '../lib/format.js'

const activeCol = { title: 'فعال', dataIndex: 'active', noExport: true, render: (v) => (v ? <Tag color="green">فعال</Tag> : <Tag>غیرفعال</Tag>) }
const activeField = { name: 'active', label: 'فعال', type: 'switch' }

function Warehouses({ admin }) {
  const branches = useOptions('/master/branches')
  return <CrudSection title="انبار" url="/master/warehouses" canEdit={admin} canDelete={admin} initial={{ active: true }}
    columns={[col('نام انبار', 'name'), col('شعبه', 'branchName'), col('نوع', 'type', LABELS.warehouseType), activeCol]}
    fields={[{ name: 'name', label: 'نام انبار', required: true }, { name: 'branchId', label: 'شعبه', type: 'select', options: branches, required: true }, { name: 'type', label: 'نوع', type: 'select', options: optionsOf(LABELS.warehouseType), required: true }, activeField]} />
}

function Varieties({ canEdit }) {
  const commodities = useOptions('/master/commodities')
  return <CrudSection title="نژاد کالا" url="/master/varieties" canEdit={canEdit} canDelete={canEdit} initial={{ active: true }}
    columns={[col('کالا', 'commodityName'), col('نژاد', 'name'), activeCol]}
    fields={[{ name: 'commodityId', label: 'کالا', type: 'select', options: commodities, required: true }, { name: 'name', label: 'نژاد', required: true }, activeField]} />
}

function Products({ canEdit }) {
  return <CrudSection title="کالا" url="/products" canEdit={canEdit} initial={{ kind: 'SUPPLY', unit: 'عدد', active: true }}
    columns={[col('کد SKU', 'sku'), col('نام کالا', 'name'), { title: 'گروه', dataIndex: 'kind', noExport: true, render: (v) => (v === 'NUT' ? 'محصول' : 'ملزومات') }, col('کالا', 'commodityName'), col('نوع', 'productTypeName'), col('نژاد', 'varietyName'), col('رنگ', 'color'), col('سایز', 'sizeLabel'), col('واحد', 'unit'), col('وزن هر بسته', 'packWeight', 'qty'), col('حداقل موجودی', 'minStock', 'qty'), activeCol]}
    fields={[{ name: 'name', label: 'نام کالا', required: true }, { name: 'unit', label: 'واحد', required: true }, { name: 'packWeight', label: 'وزن هر بسته (کیلو)', type: 'number', min: 0 }, { name: 'minStock', label: 'حداقل موجودی برای هشدار', type: 'number', min: 0 }, { name: 'color', label: 'رنگ' }, { name: 'sizeLabel', label: 'سایز' }, activeField]} />
}

function Accounts({ canEdit }) {
  const parents = useOptions('/master/accounts', (r) => `${r.code} ${r.name}`)
  return <CrudSection title="حساب" url="/master/accounts" canEdit={canEdit} canDelete={canEdit} initial={{ active: true, level: 'MOEEN', type: 'EXPENSE' }}
    columns={[col('کد', 'code'), col('نام حساب', 'name'), col('سطح', 'level', LABELS.accountLevel), col('گروه', 'type', LABELS.accountType), col('حساب بالادست', 'parentName'), activeCol]}
    fields={[{ name: 'code', label: 'کد', required: true, ltr: true }, { name: 'name', label: 'نام حساب', required: true }, { name: 'level', label: 'سطح', type: 'select', options: optionsOf(LABELS.accountLevel), required: true }, { name: 'type', label: 'گروه', type: 'select', options: optionsOf(LABELS.accountType), required: true }, { name: 'parentId', label: 'حساب بالادست', type: 'select', options: parents }, activeField]} />
}

function Shifts({ canEdit }) {
  const { data: shifts } = useFetch('/master/shifts')
  const { data: days, reload } = useFetch('/master/shift-days')
  const [editing, setEditing] = useState(null)
  const nameOf = (id) => (shifts || []).find((s) => s.id === id)?.name
  return (
    <>
      <Table size="small" rowKey="id" pagination={false} dataSource={days || []} scroll={{ x: 'max-content' }} columns={[
        { title: 'شیفت', dataIndex: 'shiftId', render: nameOf },
        { title: 'روز', dataIndex: 'weekday', render: (v) => WEEKDAYS[v] },
        { title: 'عنوان', dataIndex: 'label' },
        { title: 'شروع', dataIndex: 'startTime' },
        { title: 'پایان', dataIndex: 'endTime' },
        { title: 'شروع نهار', dataIndex: 'breakStart' },
        { title: 'پایان نهار', dataIndex: 'breakEnd' },
        { title: 'موظفی (دقیقه)', dataIndex: 'expectedMinutes' },
        ...(canEdit ? [{ title: '', key: 'e', render: (_, r) => <Button size="small" onClick={() => setEditing(r)}>ویرایش</Button> }] : []),
      ]} />
      <FormModal open={!!editing} title="ویرایش روز شیفت" initial={editing} onClose={(c) => { setEditing(null); if (c) reload() }}
        fields={[{ name: 'label', label: 'عنوان' }, { name: 'startTime', label: 'شروع', type: 'time' }, { name: 'endTime', label: 'پایان', type: 'time' }, { name: 'breakStart', label: 'شروع نهار', type: 'time' }, { name: 'breakEnd', label: 'پایان نهار', type: 'time' }, { name: 'expectedMinutes', label: 'موظفی (دقیقه)', type: 'number', min: 0 }]}
        onSubmit={(v) => api.put(`/master/shift-days/${editing.id}`, v)} />
    </>
  )
}

function Users() {
  const warehouses = useOptions('/master/warehouses')
  return <CrudSection title="کاربر" url="/users" initial={{ role: 'WAREHOUSE', active: true }} toForm={(r) => ({ ...r, password: undefined })}
    columns={[col('نام کاربری', 'username'), col('نام', 'fullName'), col('نقش', 'role', LABELS.role), activeCol]}
    fields={[
      { name: 'username', label: 'نام کاربری', required: true, ltr: true },
      { name: 'fullName', label: 'نام', required: true },
      { name: 'role', label: 'نقش', type: 'select', options: optionsOf(LABELS.role), required: true },
      { name: 'password', label: 'رمز عبور (برای تغییر پر کنید)', type: 'password' },
      { name: 'warehouseIds', label: 'انبارهای انباردار', type: 'select', mode: 'multiple', options: warehouses, wide: true },
      activeField,
    ]} />
}

function SystemSettings() {
  const { data, reload } = useFetch('/settings')
  const [editing, setEditing] = useState(null)
  const perm = usePerm()
  const rows = (data || []).filter((s) => !s.key.startsWith('acc.'))
  const accs = (data || []).filter((s) => s.key.startsWith('acc.'))
  const columns = [
    { title: 'عنوان', dataIndex: 'label' },
    { title: 'مقدار', dataIndex: 'value', render: (v) => <span dir="ltr">{v}</span> },
    { title: 'وضعیت', dataIndex: 'provisional', render: (v) => (v ? <Tag color="gold">موقت، منتظر داکومنت فرمول‌ها</Tag> : <Tag color="green">نهایی</Tag>) },
    ...(perm.admin ? [{ title: '', key: 'e', render: (_, r) => <Button size="small" onClick={() => setEditing(r)}>ویرایش</Button> }] : []),
  ]
  return (
    <>
      <Table size="small" rowKey="key" pagination={false} dataSource={rows} columns={columns} scroll={{ x: 'max-content' }} />
      <div className="section-title">حساب‌های پیش‌فرض سندهای خودکار (کد حساب)</div>
      <Table size="small" rowKey="key" pagination={false} dataSource={accs} columns={columns.filter((c) => c.dataIndex !== 'provisional')} scroll={{ x: 'max-content' }} />
      <FormModal open={!!editing} title={editing?.label} width={480} initial={{ value: editing?.value }} fields={[{ name: 'value', label: 'مقدار', required: true, ltr: true }]}
        onClose={(c) => { setEditing(null); if (c) reload() }} onSubmit={(v) => api.put(`/settings/${editing.key}`, v)} />
    </>
  )
}

function AuditLog() {
  const { data, loading, reload } = useFetch('/audit?limit=1000')
  return <DataTable title="لاگ سیستم" rows={data} loading={loading} onReload={reload} columns={[
    col('زمان', 'at', 'datetime'), col('کاربر', 'username'), col('عملیات', 'action', { CREATE: 'ثبت', UPDATE: 'ویرایش', DELETE: 'حذف' }), col('بخش', 'entity'), col('شناسه', 'entityId'),
    { title: 'جزئیات', dataIndex: 'details', render: (v) => <code style={{ fontSize: 11.5, direction: 'ltr', display: 'block', maxWidth: 520, whiteSpace: 'normal', wordBreak: 'break-all' }}>{v}</code> },
  ]} />
}

export default function Settings() {
  const perm = usePerm()
  const stockEdit = perm.role !== undefined
  const items = useMemo(() => {
    const list = [
      { key: 'products', label: 'کالا و ملزومات', children: <Products canEdit={stockEdit} /> },
      { key: 'commodities', label: 'گروه کالا', children: <CrudSection title="گروه کالا" url="/master/commodities" canDelete initial={{ active: true }} columns={[col('نام', 'name'), activeCol]} fields={[{ name: 'name', label: 'نام', required: true }, activeField]} /> },
      { key: 'varieties', label: 'نژاد کالا', children: <Varieties canEdit={stockEdit} /> },
      { key: 'types', label: 'نوع کالا', children: <CrudSection title="نوع کالا" url="/master/product-types" canDelete initial={{ stage: 'BOTH', bearsCost: true, costWeight: 1, active: true }}
        columns={[col('نام', 'name'), col('مرحله', 'stage', { RAW: 'مواد اولیه', OUTPUT: 'خروجی تولید', BOTH: 'هر دو' }), col('پسوند کد عطف', 'refSuffix'), col('قیمت تمام‌شده می‌گیرد', 'bearsCost', 'bool'), col('ضریب هزینه', 'costWeight', 'qty'), activeCol]}
        fields={[{ name: 'name', label: 'نام', required: true }, { name: 'stage', label: 'مرحله', type: 'select', options: [{ value: 'RAW', label: 'مواد اولیه' }, { value: 'OUTPUT', label: 'خروجی تولید' }, { value: 'BOTH', label: 'هر دو' }], required: true }, { name: 'refSuffix', label: 'پسوند کد عطف', ltr: true }, { name: 'bearsCost', label: 'قیمت تمام‌شده می‌گیرد', type: 'switch' }, { name: 'costWeight', label: 'ضریب هزینه', type: 'number', min: 0 }, activeField]} /> },
      { key: 'lookups', label: 'لیست‌ها (حمل، اپراتور، خط)', children: <CrudSection title="مورد" url="/master/lookups" canDelete initial={{ category: 'OPERATOR', active: true }}
        columns={[col('دسته', 'category', { TRANSPORT: 'نوع حمل', OPERATOR: 'اپراتور تولید', LINE: 'خط تولید' }), col('عنوان', 'label'), activeCol]}
        fields={[{ name: 'category', label: 'دسته', type: 'select', options: [{ value: 'TRANSPORT', label: 'نوع حمل' }, { value: 'OPERATOR', label: 'اپراتور تولید' }, { value: 'LINE', label: 'خط تولید' }], required: true }, { name: 'label', label: 'عنوان', required: true }, activeField]} /> },
    ]
    if (perm.finance) list.push(
      { key: 'accounts', label: 'سرفصل حساب‌ها', children: <Accounts canEdit /> },
      { key: 'centers', label: 'مراکز هزینه', children: <CrudSection title="مرکز هزینه" url="/master/cost-centers" canDelete initial={{ active: true }} columns={[col('نام', 'name'), activeCol]} fields={[{ name: 'name', label: 'نام', required: true }, activeField]} /> },
      { key: 'boxes', label: 'صندوق و تنخواه', children: <CrudSection title="صندوق" url="/master/cash-boxes" canDelete initial={{ kind: 'CASH', active: true }} columns={[col('نام', 'name'), col('نوع', 'kind', { CASH: 'صندوق نقدی', PETTY: 'تنخواه' }), col('موجودی اولیه', 'openingBalance', 'money'), activeCol]} fields={[{ name: 'name', label: 'نام', required: true }, { name: 'kind', label: 'نوع', type: 'select', options: [{ value: 'CASH', label: 'صندوق نقدی' }, { value: 'PETTY', label: 'تنخواه' }], required: true }, { name: 'openingBalance', label: 'موجودی اولیه', type: 'money' }, activeField]} /> },
      { key: 'banks', label: 'حساب‌های بانکی', children: <CrudSection title="حساب بانکی" url="/master/bank-accounts" canDelete initial={{ active: true }} columns={[col('کد بانک', 'code'), col('بانک', 'bankName'), col('شماره حساب', 'accountNumber'), col('شماره شبا', 'sheba'), col('موجودی اولیه', 'openingBalance', 'money'), col('توضیحات', 'description'), activeCol]} fields={[{ name: 'code', label: 'کد بانک', required: true, ltr: true }, { name: 'bankName', label: 'بانک', required: true }, { name: 'accountNumber', label: 'شماره حساب', ltr: true }, { name: 'sheba', label: 'شماره شبا', ltr: true }, { name: 'openingBalance', label: 'موجودی اولیه', type: 'money' }, { name: 'description', label: 'توضیحات' }, activeField]} /> },
      { key: 'shifts', label: 'شیفت‌ها', children: <Shifts canEdit /> },
      { key: 'holidays', label: 'تعطیلات', children: <CrudSection title="تعطیلی" url="/master/holidays" canDelete columns={[col('تاریخ', 'day', 'date'), col('عنوان', 'title')]} fields={[{ name: 'day', label: 'تاریخ', type: 'date', required: true }, { name: 'title', label: 'عنوان' }]} /> },
      { key: 'audit', label: 'لاگ سیستم', children: <AuditLog /> },
    )
    if (perm.admin) list.push(
      { key: 'warehouses', label: 'انبارها', children: <Warehouses admin /> },
      { key: 'branches', label: 'شعبه‌ها', children: <CrudSection title="شعبه" url="/master/branches" canDelete initial={{ active: true }} columns={[col('نام', 'name'), activeCol]} fields={[{ name: 'name', label: 'نام', required: true }, activeField]} /> },
      { key: 'users', label: 'کاربران', children: <Users /> },
    )
    if (perm.finance) list.push({ key: 'settings', label: 'تنظیمات', children: <SystemSettings /> })
    return list
  }, [perm.finance, perm.admin, stockEdit])
  return (
    <>
      <h1 className="page-title">اطلاعات پایه و تنظیمات</h1>
      <Tabs destroyInactiveTabPane tabPosition="top" items={items} />
    </>
  )
}
