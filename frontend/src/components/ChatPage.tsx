import { FormEvent, useEffect, useRef, useState } from 'react'
import { api } from '../api'
import { DEMO_USERS, type ChatMessage } from '../types'
import AnswerCard from './AnswerCard'

const EXAMPLES = [
  '上季度销售额最高的3个客户是谁？',
  '列出5个A级客户的名称和电话',
  '华南区一共有多少订单？',
  '新客户首单提成比例是多少？',
  '绩效S级的年终奖是几倍月薪？',
  '一线城市出差住宿上限多少？',
  '把星辰实业有限公司020标记为已签约',
]

let nextId = 1

export default function ChatPage({ user }: { user: string }) {
  const [messages, setMessages] = useState<ChatMessage[]>([])
  const [input, setInput] = useState('')
  const [loading, setLoading] = useState(false)
  const bottomRef = useRef<HTMLDivElement>(null)

  useEffect(() => {
    bottomRef.current?.scrollIntoView({ behavior: 'smooth' })
  }, [messages, loading])

  async function ask(question: string) {
    const q = question.trim()
    if (!q || loading) return
    setInput('')
    setMessages((m) => [...m, { id: nextId++, role: 'user', asUser: user, text: q }])
    setLoading(true)
    try {
      const response = await api.chat(user, q)
      setMessages((m) => [...m, { id: nextId++, role: 'assistant', asUser: user, response }])
    } catch (e) {
      const error = e instanceof Error ? e.message : String(e)
      setMessages((m) => [...m, { id: nextId++, role: 'assistant', asUser: user, error }])
    } finally {
      setLoading(false)
    }
  }

  /** 演示利器：用 4 个账号依次问同一个问题 */
  async function askAsEveryone(question: string) {
    const q = question.trim()
    if (!q || loading) return
    setInput('')
    setLoading(true)
    for (const u of DEMO_USERS) {
      setMessages((m) => [...m, { id: nextId++, role: 'user', asUser: u.username, text: q }])
      try {
        const response = await api.chat(u.username, q)
        setMessages((m) => [...m, { id: nextId++, role: 'assistant', asUser: u.username, response }])
      } catch (e) {
        const error = e instanceof Error ? e.message : String(e)
        setMessages((m) => [...m, { id: nextId++, role: 'assistant', asUser: u.username, error }])
      }
    }
    setLoading(false)
  }

  function onSubmit(e: FormEvent) {
    e.preventDefault()
    ask(input)
  }

  const label = (username: string) => DEMO_USERS.find((u) => u.username === username)?.label ?? username

  return (
    <div className="chat">
      <div className="examples">
        {EXAMPLES.map((q) => (
          <button key={q} onClick={() => setInput(q)} disabled={loading}>
            {q}
          </button>
        ))}
      </div>

      <div className="messages">
        {messages.map((m) =>
          m.role === 'user' ? (
            <div key={m.id} className="bubble user">
              <span className="as">{label(m.asUser)}</span>
              {m.text}
            </div>
          ) : (
            <div key={m.id} className="bubble assistant">
              <span className="as">回答给 {label(m.asUser)}</span>
              {m.error ? <div className="error">请求失败：{m.error}</div> : <AnswerCard r={m.response!} />}
            </div>
          ),
        )}
        {loading && <div className="bubble assistant loading">思考中…</div>}
        <div ref={bottomRef} />
      </div>

      <form className="composer" onSubmit={onSubmit}>
        <input
          value={input}
          onChange={(e) => setInput(e.target.value)}
          placeholder="问点什么，例如：华东区有多少 A 级客户？"
          maxLength={500}
          disabled={loading}
        />
        <button type="submit" disabled={loading || !input.trim()}>
          发送
        </button>
        <button
          type="button"
          className="secondary"
          disabled={loading || !input.trim()}
          onClick={() => askAsEveryone(input)}
        >
          4 个账号一起问
        </button>
      </form>
    </div>
  )
}
