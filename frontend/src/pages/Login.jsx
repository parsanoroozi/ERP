import { useState } from 'react'
import { Alert, Button, Card, Form, Input } from 'antd'
import { LockOutlined, UserOutlined } from '@ant-design/icons'
import { api } from '../lib/api.js'

export default function Login({ onLogin }) {
  const [error, setError] = useState(null)
  const [busy, setBusy] = useState(false)
  const submit = async (v) => {
    setBusy(true)
    setError(null)
    try {
      const r = await api.post('/auth/login', v)
      onLogin(r.token, r.user)
    } catch (e) {
      setError(e.message)
    } finally {
      setBusy(false)
    }
  }
  return (
    <div style={{ minHeight: '100vh', display: 'grid', placeItems: 'center', background: '#014023', padding: 16 }}>
      <Card style={{ width: 360, maxWidth: '100%' }}>
        <h1 style={{ fontSize: 20, margin: '0 0 4px' }}>سامانه ERP</h1>
        <p style={{ color: '#4a4a4a', marginTop: 0 }}>برای ادامه وارد شوید</p>
        {error && <Alert type="error" message={error} showIcon style={{ marginBottom: 12 }} />}
        <Form layout="vertical" onFinish={submit} requiredMark={false}>
          <Form.Item name="username" label="نام کاربری" rules={[{ required: true, message: 'نام کاربری را وارد کنید' }]}>
            <Input prefix={<UserOutlined />} dir="ltr" autoFocus autoComplete="username" />
          </Form.Item>
          <Form.Item name="password" label="رمز عبور" rules={[{ required: true, message: 'رمز عبور را وارد کنید' }]}>
            <Input.Password prefix={<LockOutlined />} dir="ltr" autoComplete="current-password" />
          </Form.Item>
          <Button type="primary" htmlType="submit" block loading={busy}>ورود</Button>
        </Form>
      </Card>
    </div>
  )
}
