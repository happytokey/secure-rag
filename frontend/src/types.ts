export interface DemoUser {
  username: string
  label: string
  role: string
  scope: string
}

// 与后端 sys_user 种子数据一致；只是展示用，权限始终由后端从数据库加载
export const DEMO_USERS: DemoUser[] = [
  { username: 'cfo_li', label: '李总', role: '财务总监', scope: '全国数据 · 机密文档' },
  { username: 'sales_wang', label: '王经理', role: '华东销售经理', scope: '仅华东 · 内部文档 · 手机号脱敏' },
  { username: 'intern_chen', label: '陈同学', role: '实习生', scope: '仅华东 · 公开文档 · 无金额' },
  { username: 'admin', label: '管理员', role: '系统管理员', scope: '全部 · 可看审计日志' },
]

export interface Citation {
  no: number
  docTitle: string
  chunkIndex: number
}

export interface PendingAction {
  id: string
  actionType: string
  targetId: number
  preview: string
  status: string
  expiresAt: string
}

export interface ActionOutcome {
  ok: boolean
  status: string
  message: string
}

export interface ChatResponse {
  user: string | null
  route: string | null
  status: string
  answer: string | null
  generatedSql: string | null
  executedSql: string | null
  rows: Record<string, unknown>[]
  citations: Citation[]
  pendingAction: PendingAction | null
}

export interface AuditRow {
  id: number
  created_at: string
  username: string
  question: string
  route: string
  denied: boolean
  deny_reason: string | null
  latency_ms: number | null
  hit_docs: string | null
  exec_sql: string | null
}

export interface ChatMessage {
  id: number
  role: 'user' | 'assistant'
  asUser: string
  text?: string
  response?: ChatResponse
  error?: string
}
