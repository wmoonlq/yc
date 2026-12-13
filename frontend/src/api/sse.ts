import { ApiError } from './http'

export interface StreamEvent {
  type: string
  delta?: string
  answer?: string
  notice?: string
  requestId?: string
}

/**
 * 用 fetch + ReadableStream 消费 SSE：EventSource 不支持 POST，也无法携带 JSON body。
 */
export async function streamSse(
  path: string,
  body: unknown,
  onEvent: (event: StreamEvent) => void,
  signal?: AbortSignal
): Promise<void> {
  const res = await fetch('/api' + path, {
    method: 'POST',
    credentials: 'include',
    headers: { 'Content-Type': 'application/json', Accept: 'text/event-stream' },
    body: JSON.stringify(body),
    signal
  })

  if (!res.ok) {
    let payload: any = null
    try {
      payload = await res.json()
    } catch {
      payload = null
    }
    throw new ApiError(res.status, payload)
  }
  if (!res.body) {
    throw new Error('当前浏览器不支持流式响应')
  }

  const reader = res.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''

  for (;;) {
    const { done, value } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true })
    let index = buffer.indexOf('\n\n')
    while (index >= 0) {
      const chunk = buffer.slice(0, index)
      buffer = buffer.slice(index + 2)
      for (const line of chunk.split('\n')) {
        if (!line.startsWith('data:')) continue
        const payload = line.slice(5).trim()
        if (!payload) continue
        try {
          onEvent(JSON.parse(payload))
        } catch {
          // 忽略无法解析的行
        }
      }
      index = buffer.indexOf('\n\n')
    }
  }
}
