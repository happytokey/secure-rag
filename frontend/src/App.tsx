import { useState } from 'react'
import ChatPage from './components/ChatPage'
import AuditPage from './components/AuditPage'
import UserSwitcher from './components/UserSwitcher'
import { DEMO_USERS } from './types'

type Tab = 'chat' | 'audit'

export default function App() {
  const [user, setUser] = useState(DEMO_USERS[1].username)
  const [tab, setTab] = useState<Tab>('chat')

  return (
    <div className="app">
      <header className="topbar">
        <div className="brand">
          <span className="logo">🔐</span>
          <div>
            <h1>SecureRAG</h1>
            <p>权限感知的企业 AI 助手 · 同一个问题，不同权限，不同答案</p>
          </div>
        </div>
        <nav className="tabs">
          <button className={tab === 'chat' ? 'active' : ''} onClick={() => setTab('chat')}>
            对话
          </button>
          <button className={tab === 'audit' ? 'active' : ''} onClick={() => setTab('audit')}>
            审计日志
          </button>
        </nav>
      </header>

      <UserSwitcher value={user} onChange={setUser} />

      <main>{tab === 'chat' ? <ChatPage user={user} /> : <AuditPage user={user} />}</main>

      <footer className="footer">
        演示环境：账号通过请求头 X-Demo-User 切换，所有权限由服务端从数据库加载并判定，前端不参与授权。
      </footer>
    </div>
  )
}
