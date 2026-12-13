export interface ApiFailure {
  code: string
  category: string
  message: string
  field?: string
  traceId?: string
  detail?: any
}

export class ApiError extends Error {
  code: string
  category: string
  status: number
  detail: any

  constructor(status: number, body: ApiFailure | null) {
    super(body?.message || `请求失败(${status})`)
    this.status = status
    this.code = body?.code || 'UNKNOWN'
    this.category = body?.category || 'INTERNAL'
    this.detail = body?.detail
  }
}

async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const res = await fetch('/api' + path, {
    credentials: 'include',
    ...init,
    headers: {
      'Content-Type': 'application/json',
      ...(init.headers || {})
    }
  })
  if (res.status === 204) {
    return undefined as unknown as T
  }
  const text = await res.text()
  let body: any = null
  try {
    body = text ? JSON.parse(text) : null
  } catch {
    body = null
  }
  if (!res.ok) {
    throw new ApiError(res.status, body)
  }
  return body as T
}

const json = (value: any) => JSON.stringify(value ?? {})

export const api = {
  get: <T>(path: string) => request<T>(path),
  post: <T>(path: string, body?: any) =>
    request<T>(path, { method: 'POST', body: body === undefined ? undefined : json(body) }),
  put: <T>(path: string, body?: any) =>
    request<T>(path, { method: 'PUT', body: json(body) }),
  patch: <T>(path: string, body?: any) =>
    request<T>(path, { method: 'PATCH', body: json(body) }),
  del: <T>(path: string) => request<T>(path, { method: 'DELETE' }),
  upload: async <T>(path: string, file: File, fields?: Record<string, string>): Promise<T> => {
    const form = new FormData()
    form.append('file', file)
    if (fields) {
      for (const [key, value] of Object.entries(fields)) {
        form.append(key, value)
      }
    }
    const res = await fetch('/api' + path, {
      method: 'POST',
      credentials: 'include',
      body: form
    })
    const text = await res.text()
    let body: any = null
    try {
      body = text ? JSON.parse(text) : null
    } catch {
      body = null
    }
    if (!res.ok) {
      throw new ApiError(res.status, body)
    }
    return body as T
  }
}
