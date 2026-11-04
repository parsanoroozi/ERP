import { Component } from 'react'
import { Alert, Button } from 'antd'

/** Keeps a failure on one page from blanking the whole app. */
export default class ErrorBoundary extends Component {
  state = { failed: false }

  static getDerivedStateFromError() { return { failed: true } }

  componentDidUpdate(prev) {
    if (prev.resetKey !== this.props.resetKey && this.state.failed) this.setState({ failed: false })
  }

  render() {
    if (!this.state.failed) return this.props.children
    return (
      <Alert type="error" showIcon message="این صفحه با خطا روبه‌رو شد"
        description="صفحه را دوباره بارگذاری کنید. اگر خطا تکرار شد، به پشتیبانی اطلاع دهید."
        action={<Button onClick={() => window.location.reload()}>بارگذاری دوباره</Button>} />
    )
  }
}
