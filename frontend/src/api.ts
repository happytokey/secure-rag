import type { ActionOutcome, AuditRow, ChatResponse } from './types'

async function request<T>(path: string, user: string, init?: RequestInit): Promise<T> {
  const res = await fetch(path, {
    ...init,
    headers: {
      'Content-Type': 'application/json',
      'X-Demo-User': user,
      ...(init?.headers ?? {}),
    },
  })
  if (!res.ok) {
    let msg = `HTTP ${res.status}`
    try {
      const body = await res.json()
      msg = body.message ?? body.error ?? msg
    } catch {
      /* 非 JSON 响应 */
    }
    throw new Error(msg)
  }
  return res.json() as Promise<T>
}

export const api = {
  chat: (user: string, question: string) =>
    request<ChatResponse>('/api/chat', user, { method: 'POST', body: JSON.stringify({ question }) }),

  audit: (user: string, limit = 50) =>
    request<AuditRow[]>(`/api/audit?limit=${limit}`, user),

  confirmAction: (user: string, id: string) =>
    request<ActionOutcome>(`/api/actions/${id}/confirm`, user, { method: 'POST' }),

  cancelAction: (user: string, id: string) =>
    request<ActionOutcome>(`/api/actions/${id}/cancel`, user, { method: 'POST' }),

  ingest: (user: string) =>
    request<{ title: string; chunks: number; error: string | null }[]>('/api/admin/ingest', user, {
      method: 'POST',
    }),
}
