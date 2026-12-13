import { useState } from 'react'
import { api } from '../api'
import type { ActionOutcome, PendingAction } from '../types'

/** 写操作确认卡片：确认请求直接发给后端，不经过大模型。 */
export default function ConfirmBox({ action, user }: { action: PendingAction; user: string }) {
  const [busy, setBusy] = useState(false)
  const [outcome, setOutcome] = useState<ActionOutcome | null>(null)

  async function decide(kind: 'confirm' | 'cancel') {
    setBusy(true)
    try {
      const r = kind === 'confirm' ? await api.confirmAction(user, action.id) : await api.cancelAction(user, action.id)
      setOutcome(r)
    } catch (e) {
      setOutcome({ ok: false, status: 'ERROR', message: e instanceof Error ? e.message : String(e) })
    } finally {
      setBusy(false)
    }
  }

  const expires = new Date(action.expiresAt).toLocaleTimeString('zh-CN')

  return (
    <div className={`confirm-box ${outcome ? (outcome.ok ? 'done' : 'failed') : ''}`}>
      <div className="confirm-title">⚠️ 待确认的写操作</div>
      <div className="confirm-preview">{action.preview}</div>
      {outcome ? (
        <div className="confirm-result">{outcome.message}</div>
      ) : (
        <>
          <div className="confirm-actions">
            <button disabled={busy} onClick={() => decide('confirm')}>
              确认执行
            </button>
            <button className="secondary" disabled={busy} onClick={() => decide('cancel')}>
              取消
            </button>
          </div>
          <small>由 AI 起草，点击确认前不会修改任何数据；{expires} 后失效。</small>
        </>
      )}
    </div>
  )
}
