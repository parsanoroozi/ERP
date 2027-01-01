import { useEffect, useMemo, useState } from 'react'
import { Link, Navigate, Route, Routes, useLocation } from 'react-router-dom'
import { Avatar, Button, Dropdown, Layout, Menu, Result, Spin } from 'antd'
import {
  AccountBookOutlined, BankOutlined, BuildOutlined, DashboardOutlined, ExperimentOutlined, ExportOutlined, FileDoneOutlined, FileTextOutlined, FundOutlined, ImportOutlined, InboxOutlined, LogoutOutlined,
  KeyOutlined, MenuFoldOutlined, MenuUnfoldOutlined, PayCircleOutlined, RollbackOutlined, SettingOutlined, ShoppingCartOutlined, SolutionOutlined, SwapOutlined, TeamOutlined, UserOutlined, WalletOutlined,
} from '@ant-design/icons'
import { api, getToken, setToken, setUnauthorizedHandler } from './lib/api.js'
import { AuthContext } from './lib/hooks.js'
import { LABELS } from './lib/format.js'
import { LIMITED, SITE } from './lib/demo.js'
import { FormModal } from './components/Fields.jsx'
import ErrorBoundary from './components/ErrorBoundary.jsx'
import Login from './pages/Login.jsx'
import Dashboard from './pages/Dashboard.jsx'
import Parties from './pages/Parties.jsx'
import Waybills from './pages/Waybills.jsx'
import Warehouse from './pages/Warehouse.jsx'
import QC from './pages/QC.jsx'
import Production from './pages/Production.jsx'
import Invoices from './pages/Invoices.jsx'
import Checks from './pages/Checks.jsx'
import Treasury from './pages/Treasury.jsx'
import Vouchers from './pages/Vouchers.jsx'
import Reports from './pages/Reports.jsx'
import Personnel from './pages/Personnel.jsx'
import Payroll from './pages/Payroll.jsx'
import Settings from './pages/Settings.jsx'

const { Sider, Header, Content } = Layout

function menuFor(role) {
  const finance = role === 'SUPER_ADMIN' || role === 'ACCOUNTANT'
  const group = (key, label, children) => ({ key, type: 'group', label, children })
  const hr = group('g-hr', 'پرسنل و حقوق', [
    { key: '/personnel', icon: <SolutionOutlined />, label: 'پروفایل پرسنلی' },
    { key: '/payroll', icon: <PayCircleOutlined />, label: 'محاسبه حقوق' },
  ])
  const tools = group('g-tools', 'ابزارها', [
    { key: '/settings', icon: <SettingOutlined />, label: 'اطلاعات پایه و تنظیمات' },
  ])
  const parties = group('g-parties', 'مدیریت تأمین و مشتری', [
    { key: '/parties', icon: <TeamOutlined />, label: 'مشتریان و تأمین‌کنندگان' },
  ])
  if (LIMITED) return finance ? (SITE ? [hr, parties, tools] : [hr, tools]) : []
  const items = [
    finance && group('g-main', 'اصلی', [
      { key: '/', icon: <DashboardOutlined />, label: 'داشبورد حسابداری' },
    ]),
    finance && parties,
    group('g-stock', 'انبار و تولید', [
      { key: '/warehouse', icon: <InboxOutlined />, label: 'موجودی و گردش انبار' },
      { key: '/waybills/IN', icon: <ImportOutlined />, label: 'حواله ورود' },
      { key: '/waybills/OUT', icon: <ExportOutlined />, label: 'حواله خروج' },
      { key: '/waybills/TRANSFER', icon: <SwapOutlined />, label: 'حواله انتقال' },
      { key: '/qc', icon: <ExperimentOutlined />, label: 'کنترل کیفیت' },
      { key: '/production', icon: <BuildOutlined />, label: 'تولید و قیمت تمام‌شده' },
    ]),
    finance && group('g-sales', 'فاکتورها', [
      { key: '/invoices/PURCHASE', icon: <ShoppingCartOutlined />, label: 'فاکتور خرید' },
      { key: '/invoices/SALE', icon: <FileDoneOutlined />, label: 'فاکتور فروش' },
      { key: '/invoices/PROFORMA', icon: <FileTextOutlined />, label: 'پیش‌فاکتور' },
      { key: '/invoices/SALE_RETURN', icon: <RollbackOutlined />, label: 'مرجوعی فروش' },
    ]),
    finance && group('g-finance', 'مالی', [
      { key: '/checks', icon: <WalletOutlined />, label: 'مدیریت چک' },
      { key: '/treasury', icon: <BankOutlined />, label: 'صندوق و بانک' },
      { key: '/vouchers', icon: <AccountBookOutlined />, label: 'اسناد حسابداری' },
      { key: '/reports', icon: <FundOutlined />, label: 'گزارش‌ها' },
    ]),
    finance && hr,
    tools,
  ]
  return items.filter(Boolean)
}

const todayText = () => new Intl.DateTimeFormat('fa-IR-u-ca-persian', { dateStyle: 'full' }).format(new Date())

function Shell({ user, logout }) {
  const location = useLocation()
  const [collapsed, setCollapsed] = useState(false)
  const [pwOpen, setPwOpen] = useState(false)
  const items = useMemo(() => menuFor(user.role), [user.role])
  const selected = '/' + location.pathname.split('/').filter(Boolean).slice(0, 2).join('/')
  const withLinks = (list) => list.map((i) => i.children ? { ...i, children: withLinks(i.children) } : { ...i, label: <Link to={i.key}>{i.label}</Link> })
  const home = LIMITED ? '/personnel' : user.role === 'WAREHOUSE' ? '/warehouse' : '/'
  const title = items.flatMap((g) => g.children).find((i) => i.key === selected)?.label
  return (
    <Layout style={{ minHeight: '100vh' }}>
      <Sider className="side" theme="light" width={250} collapsible collapsed={collapsed} trigger={null} breakpoint="lg" onBreakpoint={setCollapsed} collapsedWidth={0}>
        <div className="logo"><span className="logo-mark">E</span><span>سامانه ERP<small>{SITE ? 'پرسنل، تأمین و مشتری' : LIMITED ? 'پرسنل و حقوق' : 'مدیریت یکپارچه'}</small></span></div>
        <Menu mode="inline" selectedKeys={[selected]} items={withLinks(items)} />
      </Sider>
      <Layout>
        <Header className="top">
          <div className="top-title">
            <Button type="text" icon={collapsed ? <MenuUnfoldOutlined /> : <MenuFoldOutlined />} onClick={() => setCollapsed(!collapsed)} aria-label="منو" />
            <div>
              <h1 className="page-title">{title}</h1>
              <div className="page-date">{todayText()}</div>
            </div>
          </div>
          <Dropdown menu={{ items: [
            { key: 'pw', icon: <KeyOutlined />, label: 'تغییر رمز عبور', onClick: () => setPwOpen(true) },
            { key: 'out', icon: <LogoutOutlined />, label: 'خروج', onClick: logout },
          ] }}>
            <span className="user-chip">
              <Avatar size={36} icon={<UserOutlined />} style={{ background: '#014023' }} />
              <span>{user.fullName}<small>{LABELS.role[user.role]}</small></span>
            </span>
          </Dropdown>
        </Header>
        <Content className="main">
          <ErrorBoundary resetKey={location.pathname}>
          {items.length === 0 ? <Result status="403" title="این بخش برای نقش شما فعال نیست" /> : (
          <Routes>
            {!LIMITED && (
              <>
                <Route path="/" element={user.role === 'WAREHOUSE' ? <Navigate to={home} replace /> : <Dashboard />} />
                <Route path="/warehouse" element={<Warehouse />} />
                <Route path="/waybills/:direction" element={<Waybills />} />
                <Route path="/qc" element={<QC />} />
                <Route path="/production" element={<Production />} />
                <Route path="/invoices/:kind" element={<Invoices />} />
                <Route path="/checks" element={<Checks />} />
                <Route path="/treasury" element={<Treasury />} />
                <Route path="/vouchers" element={<Vouchers />} />
                <Route path="/reports" element={<Reports />} />
              </>
            )}
            {items.some(g => g.key === 'g-parties') && <Route path="/parties" element={<Parties />} />}
            <Route path="/personnel" element={<Personnel />} />
            <Route path="/payroll" element={<Payroll />} />
            <Route path="/settings" element={<Settings />} />
            <Route path="*" element={<Navigate to={home} replace />} />
          </Routes>
          )}
          </ErrorBoundary>
        </Content>
      </Layout>
      <FormModal open={pwOpen} title="تغییر رمز عبور" width={420} onClose={() => setPwOpen(false)}
        fields={[{ name: 'current', label: 'رمز فعلی', type: 'password', required: true }, { name: 'next', label: 'رمز جدید (حداقل ۸ کاراکتر)', type: 'password', required: true }]}
        onSubmit={(v) => api.post('/auth/password', v)} />
    </Layout>
  )
}

export default function App() {
  const [user, setUser] = useState(null)
  const [ready, setReady] = useState(false)
  const logout = () => { setToken(null); setUser(null) }
  useEffect(() => {
    setUnauthorizedHandler(logout)
    if (!getToken()) { setReady(true); return }
    // Only a real 401 ends the session; a server that is restarting must not log people out.
    api.get('/auth/me').then(setUser).catch((e) => { if (e.status === 401) setToken(null) }).finally(() => setReady(true))
  }, [])
  if (!ready) return <div style={{ display: 'grid', placeItems: 'center', height: '100%' }}><Spin size="large" /></div>
  if (!user) return <Login onLogin={(token, u) => { setToken(token); setUser(u) }} />
  return (
    <AuthContext.Provider value={{ user, logout }}>
      <Shell user={user} logout={logout} />
    </AuthContext.Provider>
  )
}
