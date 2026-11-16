import { useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { Space, Tabs, Tag } from 'antd'
import DataTable, { col } from '../components/DataTable.jsx'
import { SelectBox, Stat } from '../components/Fields.jsx'
import JDate from '../components/JDate.jsx'
import { useFetch, useOptions } from '../lib/hooks.js'
import { LABELS, money } from '../lib/format.js'

function Debts({ url, title }) {
  const { data, loading, reload } = useFetch(url)
  const total = (data || []).reduce((s, r) => s + Number(r.remaining), 0)
  return (
    <>
      <p>مبلغ کل: <b>{money(total)}</b> ریال</p>
      <DataTable title={title} rows={data} loading={loading} onReload={reload} columns={[
        col('کد سریال', 'serial'), col('تاریخ', 'docDate', 'date'), col('نام و نام خانوادگی', 'fullName'), col('شماره تماس', 'phone'),
        col('شماره فاکتور', 'number'), col('بابت', 'productNames'), col('عطف انبار', 'lotRefs'), col('نحوه پرداخت', 'paymentMethod', LABELS.payMethod), col('تعداد چک', 'checkCount', 'int'),
        col('مبلغ کل', 'total', 'money'), col('مبلغ پرداخت‌شده', 'paid', 'money'), col('مبلغ مانده', 'remaining', 'money'),
      ]} />
    </>
  )
}

function PartyBalances() {
  const { data, loading, reload } = useFetch('/parties')
  const rows = (data || []).map((r) => ({ ...r, balance: Number(r.debitTotal) - Number(r.creditTotal) })).filter((r) => r.balance !== 0 || Number(r.debitTotal) !== 0)
  return <DataTable title="طرف حساب" rows={rows} loading={loading} onReload={reload} columns={[
    col('کد سریال', 'serial'), col('نام و نام خانوادگی', 'fullName'), col('گردش بدهکار', 'debitTotal', 'money'), col('گردش بستانکار', 'creditTotal', 'money'),
    col('مانده', 'balance', 'money'),
    { title: 'وضعیت', key: 's', noExport: true, render: (_, r) => (r.balance > 0 ? <Tag color="green">بدهکار به ما</Tag> : r.balance < 0 ? <Tag color="red">طلبکار از ما</Tag> : <Tag>تسویه</Tag>) },
    { ...col('سقف اعتبار', 'creditLimit', 'money') },
  ]} />
}

function TrialBalance() {
  const [from, setFrom] = useState(null)
  const [to, setTo] = useState(null)
  const q = [from && `from=${from}`, to && `to=${to}`].filter(Boolean).join('&')
  const { data, loading, reload } = useFetch(`/accounting/trial-balance${q ? `?${q}` : ''}`, [q])
  const dr = (data || []).reduce((s, r) => s + Number(r.debit), 0)
  const cr = (data || []).reduce((s, r) => s + Number(r.credit), 0)
  return (
    <>
      <Space style={{ marginBottom: 10 }} wrap>
        از تاریخ <JDate value={from} onChange={setFrom} /> تا تاریخ <JDate value={to} onChange={setTo} />
      </Space>
      <DataTable title="تراز آزمایشی" rows={data} loading={loading} onReload={reload} columns={[
        col('کد', 'code'), col('حساب', 'name'), col('گروه', 'type', LABELS.accountType), col('گردش بدهکار', 'debit', 'money'), col('گردش بستانکار', 'credit', 'money'), col('مانده', 'balance', 'money'),
      ]} />
      <p style={{ fontWeight: 700 }}>جمع بدهکار: {money(dr)} | جمع بستانکار: {money(cr)}</p>
    </>
  )
}

function ProfitLoss() {
  const [from, setFrom] = useState(null)
  const [to, setTo] = useState(null)
  const years = useFetch('/fiscal/years')
  const q = [from && `from=${from}`, to && `to=${to}`].filter(Boolean).join('&')
  const { data, loading, reload } = useFetch(`/fiscal/profit-loss${q ? `?${q}` : ''}`, [q])
  const profit = Number(data?.profit || 0)
  return (
    <>
      <Space style={{ marginBottom: 10 }} wrap>
        از تاریخ <JDate value={from} onChange={setFrom} /> تا تاریخ <JDate value={to} onChange={setTo} />
        {(years.data?.years || []).length > 0 && <SelectBox placeholder="سال مالی" style={{ width: 190 }} options={years.data.years.map((y) => ({ value: y.id, label: y.title }))}
          onChange={(id) => { const y = years.data.years.find((r) => r.id === id); setFrom(y ? y.startDate : null); setTo(y ? y.endDate : null) }} />}
      </Space>
      <div className="cards">
        <Stat label="جمع درآمد" value={data?.income || 0} />
        <Stat label="جمع بهای تمام‌شده و هزینه" value={data?.expense || 0} />
        <Stat label={profit >= 0 ? 'سود دوره' : 'زیان دوره'} value={Math.abs(profit)} color={profit >= 0 ? '#014023' : '#d4050d'} />
      </div>
      <DataTable title="سود و زیان" rows={data?.rows} loading={loading} onReload={reload} pageSize={200} columns={[
        col('کد', 'code'), col('حساب', 'name'), col('گروه', 'type', LABELS.accountType), col('مبلغ', 'amount', 'money'),
      ]} />
    </>
  )
}

function Ledger() {
  const accounts = useOptions('/master/accounts', (r) => `${r.code} ${r.name}`, (r) => r.level !== 'KOL')
  const parties = useOptions('/parties', (r) => `${r.fullName} (${r.serial})`)
  const [accountId, setAccountId] = useState(null)
  const [partyId, setPartyId] = useState(null)
  const { data, loading, reload } = useFetch(accountId ? `/accounting/ledger?accountId=${accountId}${partyId ? `&partyId=${partyId}` : ''}` : null, [accountId, partyId])
  return (
    <>
      <Space style={{ marginBottom: 10 }} wrap>
        <SelectBox placeholder="حساب" options={accounts} value={accountId} onChange={setAccountId} style={{ width: 280 }} />
        <SelectBox placeholder="طرف حساب" options={parties} value={partyId} onChange={setPartyId} style={{ width: 240 }} />
      </Space>
      <DataTable title="دفتر حساب" rowKey={(r, i) => `${r.voucherId}-${i}`} rows={data} loading={loading} onReload={reload} columns={[
        col('تاریخ', 'docDate', 'date'), col('سند', 'voucherNumber', 'int'), col('شرح', 'description'), col('طرف حساب', 'partyName'), col('مرکز هزینه', 'costCenterName'),
        col('بدهکار', 'debit', 'money'), col('بستانکار', 'credit', 'money'), col('مانده', 'balance', 'money'),
      ]} />
    </>
  )
}

export default function Reports() {
  const [params, setParams] = useSearchParams()
  const tab = params.get('tab') || 'receivables'
  return (
    <>
      <Tabs activeKey={tab} onChange={(k) => setParams({ tab: k })} destroyInactiveTabPane items={[
        { key: 'receivables', label: 'مطالبات از مشتریان', children: <Debts url="/accounting/receivables" title="مطالبات از مشتریان" /> },
        { key: 'payables', label: 'بدهی‌ها', children: <Debts url="/accounting/payables" title="بدهی‌ها" /> },
        { key: 'parties', label: 'طرف حساب‌ها', children: <PartyBalances /> },
        { key: 'trial', label: 'تراز آزمایشی', children: <TrialBalance /> },
        { key: 'pl', label: 'سود و زیان', children: <ProfitLoss /> },
        { key: 'ledger', label: 'دفتر حساب', children: <Ledger /> },
      ]} />
    </>
  )
}
