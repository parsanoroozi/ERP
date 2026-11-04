import { useEffect, useMemo, useState } from 'react'
import { Link, Navigate, Route, Routes, useLocation } from 'react-router-dom'
import { Avatar, Button, Dropdown, Layout, Menu, Spin } from 'antd'
import {
  AccountBookOutlined, AuditOutlined, BankOutlined, DashboardOutlined, ExperimentOutlined, FileTextOutlined, FundOutlined, InboxOutlined, LogoutOutlined,
  KeyOutlined, MenuFoldOutlined, MenuUnfoldOutlined, SettingOutlined, SolutionOutlined, SwapOutlined, TeamOutlined, UserOutlined, WalletOutlined,
} from '@ant-design/icons'
import { api, getToken, setToken, setUnauthorizedHandler } from './lib/api.js'
import { AuthContext } from './lib/hooks.js'
import { LABELS } from './lib/format.js'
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
  const finance = role !== 'WAREHOUSE'
  const items = [
    finance && { key: '/', icon: <DashboardOutlined />, label: 'داشبورد حسابداری' },
    { key: 'g-stock', icon: <InboxOutlined />, label: 'انبار و تولید', children: [
      { key: '/warehouse', label: 'موجودی و گردش انبار' },
      { key: '/waybills/IN', label: 'حواله ورود' },
      { key: '/waybills/OUT', label: 'حواله خروج' },
      { key: '/waybills/TRANSFER', label: 'حواله انتقال' },
      { key: '/qc', label: 'کنترل کیفیت' },
      { key: '/production', label: 'تولید و قیمت تمام‌شده' },
    ] },
    finance && { key: 'g-sales', icon: <FileTextOutlined />, label: 'فاکتورها', children: [
      { key: '/invoices/PURCHASE', label: 'فاکتور خرید' },
      { key: '/invoices/SALE', label: 'فاکتور فروش' },
      { key: '/invoices/PROFORMA', label: 'پیش‌فاکتور' },
      { key: '/invoices/SALE_RETURN', label: 'مرجوعی فروش' },
    ] },
    finance && { key: '/parties', icon: <TeamOutlined />, label: 'مشتری و تأمین‌کننده' },
    finance && { key: '/checks', icon: <WalletOutlined />, label: 'مدیریت چک' },
    finance && { key: '/treasury', icon: <BankOutlined />, label: 'صندوق و بانک' },
    finance && { key: '/vouchers', icon: <AccountBookOutlined />, label: 'اسناد حسابداری' },
    finance && { key: '/reports', icon: <FundOutlined />, label: 'گزارش‌ها' },
    finance && { key: 'g-hr', icon: <SolutionOutlined />, label: 'پرسنل و حقوق', children: [
      { key: '/personnel', label: 'پروفایل پرسنلی' },
      { key: '/payroll', label: 'محاسبه حقوق' },
    ] },
    { key: '/settings', icon: <SettingOutlined />, label: 'اطلاعات پایه و تنظیمات' },
  ]
  return items.filter(Boolean)
}

function Shell({ user, logout }) {
  const location = useLocation()
  const [collapsed, setCollapsed] = useState(false)
  const [pwOpen, setPwOpen] = useState(false)
  const items = useMemo(() => menuFor(user.role), [user.role])
  const selected = '/' + location.pathname.split('/').filter(Boolean).slice(0, 2).join('/')
  const withLinks = (list) => list.map((i) => i.children ? { ...i, children: withLinks(i.children) } : { ...i, label: <Link to={i.key}>{i.label}</Link> })
  const home = user.role === 'WAREHOUSE' ? '/warehouse' : '/'
  return (
    <Layout style={{ minHeight: '100vh' }}>
      <Sider width={230} collapsible collapsed={collapsed} trigger={null} breakpoint="lg" onBreakpoint={setCollapsed} collapsedWidth={0}>
        <div className="logo">سامانه ERP<small>مدیریت یکپارچه</small></div>
        <Menu theme="dark" mode="inline" selectedKeys={[selected]} defaultOpenKeys={['g-stock', 'g-sales', 'g-hr']} items={withLinks(items)} />
      </Sider>
      <Layout>
        <Header style={{ padding: '0 16px', display: 'flex', alignItems: 'center', justifyContent: 'space-between', borderBottom: '1px solid #e3e8e1', height: 52, lineHeight: '52px' }}>
          <Button type="text" icon={collapsed ? <MenuUnfoldOutlined /> : <MenuFoldOutlined />} onClick={() => setCollapsed(!collapsed)} aria-label="منو" />
          <Dropdown menu={{ items: [
            { key: 'pw', icon: <KeyOutlined />, label: 'تغییر رمز عبور', onClick: () => setPwOpen(true) },
            { key: 'out', icon: <LogoutOutlined />, label: 'خروج', onClick: logout },
          ] }}>
            <span style={{ cursor: 'pointer' }}>
              <Avatar size="small" icon={<UserOutlined />} style={{ marginLeft: 8, background: '#3d6a2b' }} />
              {user.fullName} <small style={{ color: '#8a968e' }}>({LABELS.role[user.role]})</small>
            </span>
          </Dropdown>
        </Header>
        <Content style={{ padding: 16 }}>
          <ErrorBoundary resetKey={location.pathname}>
          <Routes>
            <Route path="/" element={user.role === 'WAREHOUSE' ? <Navigate to={home} replace /> : <Dashboard />} />
            <Route path="/warehouse" element={<Warehouse />} />
            <Route path="/waybills/:direction" element={<Waybills />} />
            <Route path="/qc" element={<QC />} />
            <Route path="/production" element={<Production />} />
            <Route path="/invoices/:kind" element={<Invoices />} />
            <Route path="/parties" element={<Parties />} />
            <Route path="/checks" element={<Checks />} />
            <Route path="/treasury" element={<Treasury />} />
            <Route path="/vouchers" element={<Vouchers />} />
            <Route path="/reports" element={<Reports />} />
            <Route path="/personnel" element={<Personnel />} />
            <Route path="/payroll" element={<Payroll />} />
            <Route path="/settings" element={<Settings />} />
            <Route path="*" element={<Navigate to={home} replace />} />
          </Routes>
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
