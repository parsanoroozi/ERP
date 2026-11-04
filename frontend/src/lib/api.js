const TOKEN_KEY = 'erp_token'

export const getToken = () => localStorage.getItem(TOKEN_KEY)
export const setToken = (t) => (t ? localStorage.setItem(TOKEN_KEY, t) : localStorage.removeItem(TOKEN_KEY))

let onUnauthorized = () => {}
export const setUnauthorizedHandler = (fn) => { onUnauthorized = fn }

export class ApiError extends Error {
  constructor(message, status) { super(message); this.status = status }
}

async function request(method, url, body) {
  const headers = {}
  const token = getToken()
  if (token) headers.Authorization = `Bearer ${token}`
  const isForm = body instanceof FormData
  if (body !== undefined && !isForm) headers['Content-Type'] = 'application/json'
  let res
  try {
    res = await fetch('/api' + url, { method, headers, body: isForm ? body : body === undefined ? undefined : JSON.stringify(body) })
  } catch {
    throw new ApiError('ارتباط با سرور برقرار نشد', 0)
  }
  if (res.status === 401 && !url.startsWith('/auth/login')) {
    onUnauthorized()
    throw new ApiError('نشست شما تمام شده است؛ دوباره وارد شوید', 401)
  }
  const text = await res.text()
  let data = null
  if (text) { try { data = JSON.parse(text) } catch { data = text } }
  if (!res.ok) throw new ApiError(data?.message || 'خطا در انجام عملیات', res.status)
  return data
}

export const api = {
  get: (url) => request('GET', url),
  post: (url, body) => request('POST', url, body ?? {}),
  put: (url, body) => request('PUT', url, body),
  del: (url) => request('DELETE', url),
  upload: (url, file) => { const f = new FormData(); f.append('file', file); return request('POST', url, f) },
}

/** Opens a protected file, which a plain link can't do because the token travels in a header. */
export async function openFile(id) {
  const res = await fetch(`/api/attachments/file/${id}`, { headers: { Authorization: `Bearer ${getToken()}` } })
  if (!res.ok) throw new ApiError('فایل پیدا نشد', res.status)
  window.open(URL.createObjectURL(await res.blob()), '_blank')
}
