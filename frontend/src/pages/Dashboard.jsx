import { useNavigate } from 'react-router-dom'
import { Alert, Button, Card, Space, Table, Tag } from 'antd'
import { BankOutlined, CreditCardOutlined, FallOutlined, RiseOutlined, SafetyCertificateOutlined, WalletOutlined } from '@ant-design/icons'
import { useFetch, usePerm } from '../lib/hooks.js'
import { Stat } from '../components/Fields.jsx'
import { Donut, Meters, MonthlyBars, SERIES } from '../components/Charts.jsx'
import { LABELS, currentJalali, jdate, money, num, toJ } from '../lib/format.js'

const MONTHS = ['فروردین', 'اردیبهشت', 'خرداد', 'تیر', 'مرداد', 'شهریور', 'مهر', 'آبان', 'آذر', 'دی', 'بهمن', 'اسفند']

/** The last six Jalali months, oldest first, with sale and purchase totals. */
function lastMonths(rows) {
  const now = currentJalali()
  const months = []
  for (let back = 5; back >= 0; back--) {
    const index = now.jy * 12 + now.jm - 1 - back
    const jm = (index % 12) + 1
    const key = `${Math.floor(index / 12)}/${String(jm).padStart(2, '0')}`
    const total = (kind) => rows.filter((r) => r.kind === kind && toJ(r.docDate).startsWith(key)).reduce((s, r) => s + Number(r.total), 0)
    months.push({ label: MONTHS[jm - 1], values: [total('SALE'), total('PURCHASE')] })
  }
  return months
}

export default function Dashboard() {
  const nav = useNavigate()
  const { data: d } = useFetch('/accounting/dashboard')
  const { data: low } = useFetch('/stock/low')
  const { data: leaves } = useFetch('/hr/leaves?status=PENDING')
  const { data: advances } = useFetch('/hr/advances?status=PENDING')
  const perm = usePerm()
  if (!d) return null
  return (
    <>
      <div className="toolbar">
        <Button type="primary" onClick={() => nav('/invoices/SALE')}>ثبت فاکتور فروش</Button>
        <Button type="primary" onClick={() => nav('/invoices/PURCHASE')}>ثبت فاکتور خرید</Button>
        <Button onClick={() => nav('/checks')}>ثبت چک</Button>
        <Button onClick={() => nav('/vouchers')}>ثبت سند حسابداری</Button>
        <Button onClick={() => nav('/payroll')}>محاسبه حقوق</Button>
      </div>
      <div className="dash">
        <div className="dash-main">
          <div className="cards">
            <Stat label="موجودی کلی صندوق (نقد + بانک + چک دریافتی)" value={d.totalFunds} icon={<SafetyCertificateOutlined />} onClick={() => nav('/treasury')} />
            <Stat label="موجودی بانکی" value={d.bank} icon={<BankOutlined />} onClick={() => nav('/treasury')} />
            <Stat label="صندوق و تنخواه" value={d.cash} icon={<WalletOutlined />} onClick={() => nav('/treasury')} />
            <Stat label="چک‌های دریافتی" value={d.receivedChecks} icon={<CreditCardOutlined />} onClick={() => nav('/checks')} />
            <Stat label="مطالبات از مشتریان" value={d.receivables} color="#014023" icon={<RiseOutlined />} onClick={() => nav('/reports?tab=receivables')} />
            <Stat label="بدهی‌ها" value={d.payables} color="#d4050d" icon={<FallOutlined />} onClick={() => nav('/reports?tab=payables')} />
          </div>
          <div className="panel">
            <h2 className="panel-title">فروش و خرید ماهانه</h2>
            <p className="panel-sub">جمع فاکتورهای فعال شش ماه اخیر، به میلیون ریال</p>
            <MonthlyBars months={lastMonths(d.invoiceTotals || [])} names={['فروش', 'خرید']} />
          </div>
        </div>
        <div className="dash-side">
          <div className="panel">
            <h2 className="panel-title">ترکیب موجودی</h2>
            <p className="panel-sub">نقد، بانک و چک دریافتی</p>
            <Donut centerSub="میلیون ریال" items={[{ label: 'موجودی بانکی', value: d.bank }, { label: 'صندوق و تنخواه', value: d.cash }, { label: 'چک‌های دریافتی', value: d.receivedChecks }]} />
          </div>
          <div className="panel">
            <h2 className="panel-title">طلب و بدهی</h2>
            <p className="panel-sub">مانده‌ها به ریال</p>
            <Meters items={[{ label: 'مطالبات از مشتریان', value: d.receivables, color: SERIES[0] }, { label: 'بدهی‌ها', value: d.payables, color: '#d4050d' }, { label: 'مانده چک‌های پرداختی', value: d.issuedChecks, color: SERIES[1] }]} />
          </div>
        </div>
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
        {Number(d.runsWithoutCost) > 0 && (
          <Alert type="warning" showIcon message={`${d.runsWithoutCost} نوبت تولید هنوز قیمت تمام‌شده ندارد`}
            action={<Button size="small" onClick={() => nav('/production')}>وارد کردن</Button>} />
        )}
        {perm.admin && Number(d.costApprovals) > 0 && (
          <Alert type="warning" showIcon message={`${d.costApprovals} قیمت تمام‌شده منتظر تأیید شماست`}
            action={<Button size="small" type="primary" onClick={() => nav('/production')}>بررسی</Button>} />
        )}
        {Number(d.mixesWithoutCost) > 0 && (
          <Alert type="warning" showIcon message={`${d.mixesWithoutCost} میکس هنوز قیمت تمام‌شده ندارد`}
            action={<Button size="small" onClick={() => nav('/production')}>وارد کردن</Button>} />
        )}
        {Number(d.provisionalPrices) > 0 && (
          <Alert type="info" showIcon message={`${d.provisionalPrices} فاکتور خرید با قیمت موقت داریم که باید در پایان سال مالی قطعی شود`}
            action={<Button size="small" onClick={() => nav('/invoices/PURCHASE')}>مشاهده</Button>} />
        )}
      </Space>
    </>
  )
}
