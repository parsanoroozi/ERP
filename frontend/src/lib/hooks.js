import { useCallback, useEffect, useState, useContext, createContext } from 'react'
import { App } from 'antd'
import { api } from './api.js'

export const AuthContext = createContext(null)
export const useAuth = () => useContext(AuthContext)

/** What the signed-in user may do. Mirrors the rules enforced on the server. */
export function usePerm() {
  const { user } = useAuth()
  const role = user?.role
  return {
    admin: role === 'SUPER_ADMIN',
    finance: role === 'SUPER_ADMIN' || role === 'ACCOUNTANT',
    stockWrite: role === 'SUPER_ADMIN' || role === 'WAREHOUSE',
    keeper: role === 'WAREHOUSE',
    role,
  }
}

export function useFetch(url, deps = []) {
  const [data, setData] = useState(null)
  const [loading, setLoading] = useState(!!url)
  const { message } = App.useApp()
  const reload = useCallback(async () => {
    if (!url) { setData(null); setLoading(false); return null }
    setLoading(true)
    try {
      const d = await api.get(url)
      setData(d)
      return d
    } catch (e) {
      if (e.status !== 401) message.error(e.message)
      return null
    } finally {
      setLoading(false)
    }
  }, [url, ...deps])
  useEffect(() => { reload() }, [reload])
  return { data, loading, reload, setData }
}

/** Options for a Select, from any list endpoint. */
export function useOptions(url, labelOf = 'name', filter) {
  const { data } = useFetch(url)
  const label = typeof labelOf === 'function' ? labelOf : (r) => r[labelOf]
  const rows = (data || []).filter((r) => (filter ? filter(r) : r.active !== false))
  return rows.map((r) => ({ value: r.id, label: label(r), row: r }))
}

/** Runs a saving call: shows errors, success and any warnings the server returned. Returns the result, or undefined on failure. */
export function useAction() {
  const { message, notification } = App.useApp()
  return useCallback(async (fn, okText = 'ثبت شد') => {
    try {
      const r = await fn()
      if (okText) message.success(okText)
      if (r?.warnings?.length) r.warnings.forEach((w) => notification.warning({ message: 'هشدار', description: w, duration: 8, placement: 'bottomLeft' }))
      return r ?? true
    } catch (e) {
      message.error(e.message)
      return undefined
    }
  }, [message, notification])
}
