import { useState } from 'react'
import type { ChatResponse } from '../types'
import ConfirmBox from './ConfirmBox'

const STATUS_TEXT: Record<string, { text: string; tone: string }> = {
  OK: { text: '已回答', tone: 'ok' },
  NOT_FOUND: { text: '无可见资料', tone: 'warn' },
  CANNOT_ANSWER: { text: '无权限数据可答', tone: 'warn' },
  REJECTED: { text: '已拦截', tone: 'danger' },
  SQL_ERROR: { text: '执行失败', tone: 'danger' },
  BAD_REQUEST: { text: '请求无效', tone: 'danger' },
  PENDING_CONFIRM: { text: '待人工确认', tone: 'warn' },
  NO_ACTION: { text: '未起草操作', tone: 'warn' },
  AI_UNAVAILABLE: { text: '大模型暂不可用', tone: 'danger' },
}

export default function AnswerCard({ r }: { r: ChatResponse }) {
  const [showSql, setShowSql] = useState(false)
  const status = STATUS_TEXT[r.status] ?? { text: r.status, tone: 'warn' }

  return (
    <div className="answer">
      <div className="badges">
        {r.route && <span className="badge route">{r.route}</span>}
        <span className={`badge ${status.tone}`}>{status.text}</span>
      </div>

      {r.answer && <p className="answer-text">{r.answer}</p>}

      {r.pendingAction && r.user && <ConfirmBox action={r.pendingAction} user={r.user} />}

      {r.rows.length > 0 && <ResultTable rows={r.rows} />}

      {r.citations.length > 0 && (
        <div className="citations">
          <span>引用：</span>
          {r.citations.map((c) => (
            <span key={c.no} className="cite">
              [{c.no}] 《{c.docTitle}》第{c.chunkIndex}段
            </span>
          ))}
        </div>
      )}

      {(r.generatedSql || r.executedSql) && (
        <div className="sql">
          <button className="link" onClick={() => setShowSql((s) => !s)}>
            {showSql ? '收起 SQL' : '查看 SQL：大模型生成的 vs 实际执行的'}
          </button>
          {showSql && (
            <div className="sql-grid">
              <div>
                <h4>大模型生成（无任何权限条件）</h4>
                <pre>{r.generatedSql ?? '—'}</pre>
              </div>
              <div>
                <h4>服务端注入权限后实际执行</h4>
                <pre>{r.executedSql ?? '（未执行）'}</pre>
              </div>
            </div>
          )}
        </div>
      )}
    </div>
  )
}

function ResultTable({ rows }: { rows: Record<string, unknown>[] }) {
  const cols = Object.keys(rows[0])
  const shown = rows.slice(0, 50)
  return (
    <div className="table-wrap">
      <table>
        <thead>
          <tr>
            {cols.map((c) => (
              <th key={c}>{c}</th>
            ))}
          </tr>
        </thead>
        <tbody>
          {shown.map((row, i) => (
            <tr key={i}>
              {cols.map((c) => (
                <td key={c}>{format(row[c])}</td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
      {rows.length > shown.length && <div className="more">仅显示前 50 行，共 {rows.length} 行</div>}
    </div>
  )
}

function format(v: unknown): string {
  if (v === null || v === undefined) return '—'
  if (typeof v === 'number') return v.toLocaleString('zh-CN')
  return String(v)
}
