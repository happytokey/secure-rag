# 写操作人工确认（Human-in-the-loop）

```
用户：把星辰实业020标记为已签约
  │
  ├─ QuestionRouter → ACTION
  ├─ 大模型（Function Calling）
  │    findCustomers("星辰实业020")          ← 只返回当前用户有权限的客户
  │    draftUpdateFollowStatus(20, "SIGNED")  ← 只写 pending_action，不改业务数据
  ├─ 返回 pendingAction（变更预览 + 10 分钟有效期）
  │
用户点击「确认执行」── POST /api/actions/{id}/confirm（不经过大模型）
  ├─ 只能确认自己起草的操作；必须是 PENDING 且未过期
  ├─ 重新判权（起草后权限可能被收回）
  └─ UPDATE ... WHERE id=? AND follow_status=<原状态> AND <区域条件>   ← 乐观锁 + 行级条件
```

| 防线 | 说明 |
|---|---|
| 工具设计 | 大模型可用的工具里没有“直接修改”，最多只能起草 |
| 写权限 | 仅 ADMIN（任意区域）和 SALES_MANAGER（本区域）可起草；FINANCE、INTERN 只读 |
| 不泄露存在性 | 其他区域的客户统一提示“不存在或无权操作” |
| 确认归属 | 别人的 pending_action 一律当作不存在 |
| 有效期 | 10 分钟未确认自动失效 |
| 二次判权 + 乐观锁 | 确认时重新校验，原状态被改过则失败 |
| 审计 | 起草、确认、取消都写入 audit_log（route = ACTION） |

## 演示（前端「对话」页）
| 账号 | 输入 | 预期 |
|---|---|---|
| sales_wang | 把星辰实业有限公司020标记为已签约 | 出现确认卡片；点确认后客户 20 变为 SIGNED |
| sales_wang | 把云帆电子有限公司199标记为已签约 | “不存在或无权操作”（199 属于西部） |
| intern_chen / cfo_li | 同上任意一句 | “只能查询，不能修改” |
| sales_wang | 确认后再问“星辰实业020现在是什么跟进状态” | SQL 链路返回 SIGNED |

验证数据：
```sql
SELECT id, name, follow_status FROM crm_customer WHERE id = 20;
SELECT preview, status, result, decided_at FROM pending_action ORDER BY created_at DESC LIMIT 5;
```
