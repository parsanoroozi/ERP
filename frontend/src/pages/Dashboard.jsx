import { useNavigate } from 'react-router-dom'
import { Alert, Button, Card, Space, Table, Tag } from 'antd'
import { useFetch, usePerm } from '../lib/hooks.js'
import { Stat } from '../components/Fields.jsx'
import { LABELS, jdate, money, num } from '../lib/format.js'

export default function Dashboard() {
  const nav = useNavigate()
  const { data: d } = useFetch('/accounting/dashboard')
  const { data: settings } = useFetch('/settings')
  const { data: low } = useFetch('/stock/low')
  const { data: leaves } = useFetch('/hr/leaves?status=PENDING')
  const { data: advances } = useFetch('/hr/advances?status=PENDING')
  const { data: configs } = useFetch('/payroll/config')
  const perm = usePerm()
  const provisional = (settings || []).filter((s) => s.provisional && !s.key.startsWith('acc.'))
  const provisionalPayroll = (configs || []).some((c) => c.provisional)
  if (!d) return null
  return (
    <>
      <h1 className="page-title">داشبورد حسابداری</h1>
      {(provisional.length > 0 || provisionalPayroll) && (
        <Alert type="warning" showIcon style={{ marginBottom: 14 }} className="provisional-note"
          message="بعضی فرمول‌ها هنوز موقت‌اند"
          description={<>تا رسیدن داکومنت فرمول‌های کارفرما، این موارد با مقدار پیش‌فرض کار می‌کنند: {provisional.map((s) => s.label).join('، ')}{provisionalPayroll ? '، اعداد قانونی حقوق' : ''}.</>} />
      )}
      <div className="toolbar">
        <Button type="primary" onClick={() => nav('/invoices/SALE')}>ثبت فاکتور فروش</Button>
        <Button type="primary" onClick={() => nav('/invoices/PURCHASE')}>ثبت فاکتور خرید</Button>
        <Button onClick={() => nav('/checks')}>ثبت چک</Button>
        <Button onClick={() => nav('/vouchers')}>ثبت سند حسابداری</Button>
        <Button onClick={() => nav('/payroll')}>محاسبه حقوق</Button>
      </div>
      <div className="cards">
        <Stat label="موجودی کلی صندوق (نقد + بانک + چک دریافتی)" value={d.totalFunds} onClick={() => nav('/treasury')} />
        <Stat label="موجودی بانکی" value={d.bank} onClick={() => nav('/treasury')} />
        <Stat label="صندوق و تنخواه" value={d.cash} onClick={() => nav('/treasury')} />
        <Stat label="چک‌های دریافتی" value={d.receivedChecks} onClick={() => nav('/checks')} />
        <Stat label="مطالبات از مشتریان" value={d.receivables} color="#3d6a2b" onClick={() => nav('/reports?tab=receivables')} />
        <Stat label="بدهی‌ها" value={d.payables} color="#b4472b" onClick={() => nav('/reports?tab=payables')} />
        <Stat label="مانده چک‌های پرداختی" value={d.issuedChecks} color="#b4472b" onClick={() => nav('/checks')} />
      </div>
      <Space direction="vertical" size={14} style={{ width: '100%' }}>
        <Card size="small" title="چک‌های نزدیک سررسید">
          <Table size="small" rowKey="id" pagination={false} locale={{ emptyText: 'چکی در این بازه نیست' }} dataSource={d.dueChecks} scroll={{ x: 'max-content' }} columns={[
            { title: 'نوع', dataIndex: 'direction', render: (v) => (v === 'RECEIVED' ? <Tag color="green">دریافتی</Tag> : <Tag color="red">پرداختی</Tag>) },
            { title: 'شماره چک', dataIndex: 'checkNumber' },
            { title: 'طرف حساب', dataIndex: 'partyName' },
            { title: 'مبلغ', dataIndex: 'amount', render: money, align: 'left' },
            { title: 'سررسید', dataIndex: 'dueDate', render: jdate },
            { title: 'وضعیت', dataIndex: 'status', render: (v) => LABELS.check[v] },
          ]} />
        </Card>
        {(low || []).length > 0 && (
          <Card size="small" title="کمبود موجودی">
            <Table size="small" rowKey={(r) => `${r.id}-${r.warehouseId}`} pagination={false} dataSource={low} columns={[
              { title: 'کالا', dataIndex: 'name' },
              { title: 'انبار', dataIndex: 'warehouseName' },
              { title: 'موجودی', dataIndex: 'balance', render: (v) => num(v), align: 'left' },
              { title: 'حداقل', dataIndex: 'minStock', render: (v) => num(v), align: 'left' },
            ]} />
          </Card>
        )}
        {perm.admin && ((leaves || []).length > 0 || (advances || []).length > 0) && (
          <Alert type="info" showIcon message={`${(leaves || []).length} مرخصی و ${(advances || []).length} مساعده منتظر تأیید است`}
            action={<Button size="small" onClick={() => nav('/personnel')}>بررسی</Button>} />
        )}
        {Number(d.provisionalPrices) > 0 && (
          <Alert type="info" showIcon message={`${d.provisionalPrices} فاکتور خرید با قیمت موقت داریم که باید در پایان سال مالی قطعی شود`}
            action={<Button size="small" onClick={() => nav('/invoices/PURCHASE')}>مشاهده</Button>} />
        )}
      </Space>
    </>
  )
}
