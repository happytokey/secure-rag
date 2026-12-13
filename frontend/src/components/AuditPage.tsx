import { Fragment, useCallback, useEffect, useState } from 'react'
import { api } from '../api'
import type { AuditRow } from '../types'

function pretty(json: string): string {
  try {
    return JSON.stringify(JSON.parse(json), null, 2)
  } catch {
    return json
  }
}

export default function AuditPage({ user }: { user: string }) {
  const [rows, setRows] = useState<AuditRow[]>([])
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState(false)
  const [expanded, setExpanded] = useState<number | null>(null)
  const [ingestMsg, setIngestMsg] = useState<string | null>(null)

  const load = useCallback(async () => {
    setLoading(true)
    setError(null)
    try {
      setRows(await api.audit(user, 100))
    } catch (e) {
      setRows([])
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setLoading(false)
    }
  }, [user])

  useEffect(() => {
    load()
  }, [load])

  async function ingest() {
    setIngestMsg('导入中…')
    try {
      const res = await api.ingest(user)
      const failed = res.filter((r) => r.error)
      const chunks = res.reduce((s, r) => s + r.chunks, 0)
      setIngestMsg(
        failed.length
          ? `完成 ${res.length - failed.length}/${res.length} 份，失败：${failed.map((f) => `${f.title}（${f.error}）`).join('；')}`
          : `已导入 ${res.length} 份文档，共 ${chunks} 个片段`,
      )
    } catch (e) {
      setIngestMsg(`导入失败：${e instanceof Error ? e.message : String(e)}`)
    }
  }

  const deniedCount = rows.filter((r) => r.denied).length

  return (
    <div className="audit">
      <div className="audit-toolbar">
        <button onClick={load} disabled={loading}>
          {loading ? '加载中…' : '刷新'}
        </button>
        {user === 'admin' && (
          <button className="secondary" onClick={ingest}>
            导入种子文档
          </button>
        )}
        {rows.length > 0 && (
          <span className="stat">
            最近 {rows.length} 条，其中拦截/拒绝 <b>{deniedCount}</b> 条
          </span>
        )}
      </div>
      {ingestMsg && <div className="notice">{ingestMsg}</div>}

      {error && (
        <div className="error">
          {error}
          {user !== 'admin' && '：审计日志仅管理员可见，请把当前身份切换为「管理员」。'}
        </div>
      )}

      {rows.length > 0 && (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>时间</th>
                <th>账号</th>
                <th>问题</th>
                <th>链路</th>
                <th>结果</th>
                <th>耗时</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((r) => (
                <Fragment key={r.id}>
                  <tr
                    className={`clickable ${r.denied ? 'denied' : ''}`}
                    onClick={() => setExpanded(expanded === r.id ? null : r.id)}
                  >
                    <td>{new Date(r.created_at).toLocaleString('zh-CN')}</td>
                    <td>{r.username}</td>
                    <td className="q">{r.question}</td>
                    <td>{r.route}</td>
                    <td>{r.denied ? `拦截：${r.deny_reason ?? ''}` : r.deny_reason ?? '通过'}</td>
                    <td>{r.latency_ms ?? '—'} ms</td>
                  </tr>
                  {expanded === r.id && (
                    <tr className="detail">
                      <td colSpan={6}>
                        {r.exec_sql && (
                          <>
                            <h4>实际执行 / 被拦截的 SQL</h4>
                            <pre>{r.exec_sql}</pre>
                          </>
                        )}
                        {r.hit_docs && r.hit_docs !== '[]' && (
                          <>
                            <h4>{r.route === 'ACTION' ? '操作详情' : '命中文档片段'}</h4>
                            <pre>{pretty(r.hit_docs)}</pre>
                          </>
                        )}
                        {!r.exec_sql && (!r.hit_docs || r.hit_docs === '[]') && <span>无更多细节</span>}
                      </td>
                    </tr>
                  )}
                </Fragment>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  )
}
