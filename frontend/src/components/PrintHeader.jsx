import { useEffect, useState } from 'react'
import { api, getToken } from '../lib/api.js'
import { faDigits } from '../lib/format.js'

let cache = null

/** Company details and logo, loaded once per session. Call resetCompany() after the profile is edited. */
async function loadCompany() {
  const settings = await api.get('/settings')
  const company = {}
  settings.filter((s) => s.key.startsWith('company.')).forEach((s) => { company[s.key.slice(8)] = s.value })
  const files = await api.get('/attachments/company/0')
  const logo = [...files].reverse().find((f) => (f.contentType || '').startsWith('image/'))
  if (logo) {
    const res = await fetch(`/api/attachments/file/${logo.id}`, { headers: { Authorization: `Bearer ${getToken()}` } })
    if (res.ok) company.logoUrl = URL.createObjectURL(await res.blob())
  }
  return company
}

export const resetCompany = () => { cache = null }

export function useCompany() {
  const [company, setCompany] = useState(null)
  useEffect(() => {
    let alive = true
    if (!cache) cache = loadCompany().catch(() => ({}))
    cache.then((c) => { if (alive) setCompany(c) })
    return () => { alive = false }
  }, [])
  return company
}

/** Letterhead on printed documents. Shows nothing until the company profile is filled in. */
export default function PrintHeader() {
  const c = useCompany()
  if (!c || (!c.name && !c.logoUrl)) return null
  const ids = [c.economic_code && `کد اقتصادی: ${faDigits(c.economic_code)}`, c.national_id && `شناسه ملی: ${faDigits(c.national_id)}`].filter(Boolean).join(' | ')
  const contact = [c.address, c.postal_code && `کد پستی: ${faDigits(c.postal_code)}`, c.phone && `تلفن: ${faDigits(c.phone)}`].filter(Boolean).join(' | ')
  return (
    <div className="letterhead">
      {c.logoUrl && <img src={c.logoUrl} alt="" />}
      <div>
        <div className="letterhead-name">{c.name}</div>
        {ids && <div>{ids}</div>}
        {contact && <div>{contact}</div>}
      </div>
    </div>
  )
}
