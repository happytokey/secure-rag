import { DEMO_USERS } from '../types'

interface Props {
  value: string
  onChange: (username: string) => void
}

export default function UserSwitcher({ value, onChange }: Props) {
  return (
    <section className="switcher">
      <span className="switcher-label">当前身份</span>
      {DEMO_USERS.map((u) => (
        <button
          key={u.username}
          className={`user-chip ${value === u.username ? 'active' : ''}`}
          onClick={() => onChange(u.username)}
          title={u.scope}
        >
          <strong>{u.label}</strong>
          <span>{u.role}</span>
          <small>{u.scope}</small>
        </button>
      ))}
    </section>
  )
}
