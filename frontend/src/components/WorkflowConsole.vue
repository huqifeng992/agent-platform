<script setup>
import { computed, onMounted, ref } from 'vue'

const examples = [
  '近30天浏览过母婴、还没下单的上海女性，排除近7天领过券的',
  '非退订的银卡及以上女性会员，触达上限500',
  '积分超过3万、安装了 App 且未退订营销的用户'
]

const statusText = {
  RUNNING: '运行中',
  WAITING_APPROVAL: '等待人工审批',
  COMPLETED: '已完成',
  REJECTED: '已拒绝',
  FAILED: '失败'
}

const query = ref('')
const starting = ref(false)
const deciding = ref(false)
const errorMsg = ref('')
const run = ref(null)
const runs = ref([])
const ledger = ref(null)
const audit = ref([])
const actor = ref('运营小李')
const comment = ref('')

const context = computed(() => (run.value && run.value.context) || {})
const dsl = computed(() => context.value.dsl || null)
const prettyDsl = computed(() => (dsl.value ? JSON.stringify(dsl.value, null, 2) : ''))
const estimate = computed(() => context.value.estimate || null)
const attempts = computed(() => context.value.attempts || [])
const approvalDecision = computed(() => context.value.approval || null)
const plan = computed(() => context.value.plan || null)
const sample = computed(() => (estimate.value && estimate.value.sample) || [])
const waiting = computed(() => run.value && run.value.status === 'WAITING_APPROVAL' && run.value.pendingApproval)

function genderLabel(g) {
  if (g === 'F') return '女'
  if (g === 'M') return '男'
  return '未知'
}

function formatAttr(val) {
  if (val === null || val === undefined) return 'null'
  if (typeof val === 'object') return JSON.stringify(val)
  return String(val)
}

function formatTime(ms) {
  if (!ms) return '—'
  return new Date(ms).toLocaleTimeString('zh-CN', { hour12: false })
}

async function refreshOverview() {
  try {
    const [runsRes, ledgerRes] = await Promise.all([fetch('/api/runs'), fetch('/api/ledger')])
    if (runsRes.ok) runs.value = await runsRes.json()
    if (ledgerRes.ok) ledger.value = await ledgerRes.json()
  } catch (e) {
    // 后端未启动时忽略
  }
}

async function refreshAudit(runId) {
  try {
    const url = runId ? `/api/audit/tools?runId=${encodeURIComponent(runId)}` : '/api/audit/tools'
    const res = await fetch(url)
    if (res.ok) audit.value = await res.json()
  } catch (e) {
    // ignore
  }
}

async function startWorkflow() {
  const text = query.value.trim()
  if (!text || starting.value) return
  starting.value = true
  errorMsg.value = ''
  run.value = null
  comment.value = ''
  try {
    const res = await fetch('/api/workflows/segment-plan/runs', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ query: text })
    })
    const data = await res.json().catch(() => ({}))
    if (!res.ok) {
      errorMsg.value = data.error || `请求失败（HTTP ${res.status}）`
      return
    }
    run.value = data
    await refreshAudit(data.runId)
    refreshOverview()
  } catch (e) {
    errorMsg.value = '无法连接后端服务，请确认 agent-server 已启动（默认 8080 端口）'
  } finally {
    starting.value = false
  }
}

async function decide(approved) {
  if (!run.value || deciding.value) return
  deciding.value = true
  errorMsg.value = ''
  try {
    const action = approved ? 'approve' : 'reject'
    const res = await fetch(`/api/runs/${encodeURIComponent(run.value.runId)}/${action}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ actor: actor.value.trim() || 'web-user', comment: comment.value.trim() })
    })
    const data = await res.json().catch(() => ({}))
    if (!res.ok) {
      errorMsg.value = data.error || `请求失败（HTTP ${res.status}）`
      return
    }
    run.value = data
    comment.value = ''
    await refreshAudit(data.runId)
    refreshOverview()
  } catch (e) {
    errorMsg.value = '网络异常，无法提交审批结果'
  } finally {
    deciding.value = false
  }
}

async function loadRun(runId) {
  errorMsg.value = ''
  try {
    const res = await fetch(`/api/runs/${encodeURIComponent(runId)}`)
    const data = await res.json().catch(() => ({}))
    if (!res.ok) {
      errorMsg.value = data.error || '加载运行失败'
      return
    }
    run.value = data
    comment.value = ''
    await refreshAudit(runId)
  } catch (e) {
    errorMsg.value = '网络异常，无法加载运行记录'
  }
}

onMounted(() => {
  refreshOverview()
  refreshAudit(null)
})
</script>

<template>
  <div>
    <section class="card input-card">
      <label for="query-workflow">P2 工作流：自然语言 → LLM 生成 DSL → 工具试算 → 合规护栏 → 人工审批 → 提交方案</label>
      <textarea
        id="query-workflow"
        v-model="query"
        rows="3"
        placeholder="例如：近30天浏览过母婴、还没下单的上海女性，排除近7天领过券的"
        @keydown.meta.enter.prevent="startWorkflow"
        @keydown.ctrl.enter.prevent="startWorkflow"
      ></textarea>
      <div class="examples">
        <span>试试：</span>
        <button v-for="ex in examples" :key="ex" class="chip" @click="query = ex">{{ ex }}</button>
      </div>
      <div class="actions">
        <button class="primary" :disabled="starting || !query.trim()" @click="startWorkflow">
          {{ starting ? '工作流执行中…' : '启动工作流' }}
        </button>
        <span class="hint">generate_dsl(LLM) → estimate_segment(TOOL/DRY_RUN) → guard_check → request_approval(HITL) → submit_plan(TOOL/WRITE)</span>
      </div>
    </section>

    <div v-if="errorMsg" class="banner error">{{ errorMsg }}</div>

    <template v-if="run">
      <section class="card run-head">
        <div class="run-title-row">
          <div>
            <span class="run-id">{{ run.runId }}</span>
            <span class="sub">工作流 · {{ run.workflowName }}</span>
          </div>
          <span class="status-pill" :class="'status-' + run.status.toLowerCase()">{{ statusText[run.status] || run.status }}</span>
        </div>
        <p class="run-query">{{ run.query }}</p>
        <div class="run-meta">
          <span>Token：输入 {{ run.totalInputTokens }} / 输出 {{ run.totalOutputTokens }}</span>
          <span>Span：{{ run.spans.length }} 个节点</span>
          <span>创建：{{ formatTime(run.createdAt) }}</span>
        </div>
      </section>

      <section class="summary-grid" v-if="estimate">
        <div class="stat">
          <span class="stat-label">命中人数</span>
          <strong>{{ estimate.matchedCount.toLocaleString() }}</strong>
          <small>占全量 {{ ((estimate.matchedRate || 0) * 100).toFixed(2) }}% · 共 {{ estimate.totalUsers.toLocaleString() }} 人</small>
        </div>
        <div class="stat">
          <span class="stat-label">可触达人数</span>
          <strong>{{ estimate.reachCount.toLocaleString() }}</strong>
          <small :class="{ warn: estimate.capped }">{{ estimate.capped ? '已触达 maxReach 上限被截断' : '未触发触达上限' }}</small>
        </div>
        <div class="stat">
          <span class="stat-label">预估权益成本</span>
          <strong>¥{{ Number(context.estimatedCost || 0).toFixed(2) }}</strong>
          <small v-if="context.guardPolicy">预算上限 ¥{{ context.guardPolicy.budgetCapYuan.toLocaleString() }} · 护栏通过</small>
          <small v-else>尚未通过护栏检查</small>
        </div>
        <div class="stat">
          <span class="stat-label">DSL 生成尝试</span>
          <strong>{{ attempts.length }} 次</strong>
          <small>{{ attempts.length > 1 ? '已通过校验反馈自动修复' : '一次通过校验' }}</small>
        </div>
      </section>

      <section v-if="waiting" class="card approval-card">
        <h2>待人工审批 <span class="sub">HITL · 工作流已暂停，等待确认</span></h2>
        <p class="approval-summary">{{ run.pendingApproval.summary }}</p>
        <div class="approval-grid">
          <div><span class="k">审批节点</span><span class="v">{{ run.pendingApproval.nodeId }}</span></div>
          <div><span class="k">预估成本</span><span class="v">¥{{ run.pendingApproval.details.estimatedCost }}</span></div>
          <div><span class="k">命中 / 可触达</span><span class="v">{{ run.pendingApproval.details.matchedCount }} / {{ run.pendingApproval.details.reachCount }}</span></div>
          <div><span class="k">触发时间</span><span class="v">{{ formatTime(run.pendingApproval.requestedAt) }}</span></div>
        </div>
        <div class="approval-form">
          <label>审批人<input v-model="actor" type="text" placeholder="审批人姓名" /></label>
          <label class="grow">审批意见<input v-model="comment" type="text" placeholder="例如：同意投放 / 预算需要再评估" /></label>
        </div>
        <div class="actions">
          <button class="primary approve-btn" :disabled="deciding" @click="decide(true)">批准并提交方案</button>
          <button class="danger" :disabled="deciding" @click="decide(false)">拒绝</button>
          <span class="hint">批准后执行 WRITE 工具 submit_segment_plan；拒绝则不产生任何写入</span>
        </div>
      </section>

      <div v-if="approvalDecision" class="banner" :class="approvalDecision.approved ? 'success' : 'reject'">
        人工审批结果：{{ approvalDecision.approved ? '已批准' : '已拒绝' }} · 审批人 {{ approvalDecision.actor }}
        <span v-if="approvalDecision.comment"> · “{{ approvalDecision.comment }}”</span>
      </div>
      <div v-if="plan" class="banner success">
        方案已提交：<strong>{{ plan.planId }}</strong>（状态 {{ plan.status }}）
      </div>
      <div v-if="run.errorMessage" class="banner error">{{ run.errorMessage }}</div>

      <section class="card">
        <h2>执行轨迹 Trace <span class="sub">Span 时间线 · {{ run.spans.length }} 个</span></h2>
        <ol class="spans">
          <li v-for="(span, i) in run.spans" :key="span.spanId" :class="span.status.toLowerCase()">
            <div class="span-head">
              <span class="span-index">{{ i + 1 }}</span>
              <span class="typetag">{{ span.nodeType }}</span>
              <strong>{{ span.nodeId }}</strong>
              <span class="tag" :class="span.status === 'OK' ? 'green' : (span.status === 'WAITING' ? 'amber' : 'red')">{{ span.status }}</span>
              <span class="muted">{{ span.latencyMs }} ms · {{ formatTime(span.startedAt) }}</span>
            </div>
            <div v-if="span.attributes && Object.keys(span.attributes).length" class="span-attrs">
              <span v-for="(val, key) in span.attributes" :key="key" class="attr"><em>{{ key }}</em>{{ formatAttr(val) }}</span>
            </div>
            <div v-if="span.error" class="error-text">{{ span.error }}</div>
          </li>
        </ol>
      </section>

      <div class="two-col" v-if="dsl || sample.length">
        <section class="card" v-if="dsl">
          <h2>圈选 DSL <span class="sub">经确定性校验与试算</span></h2>
          <pre class="code">{{ prettyDsl }}</pre>
        </section>
        <section class="card" v-if="sample.length">
          <h2>命中样本 <span class="sub">合成数据</span></h2>
          <div class="table-wrap">
            <table class="samples">
              <thead>
                <tr><th>ID</th><th>性别</th><th>城市</th><th>年龄</th><th>会员</th><th>近30天浏览</th><th>7天订单</th><th>7天领券</th></tr>
              </thead>
              <tbody>
                <tr v-for="u in sample" :key="u.id">
                  <td>#{{ u.id }}</td>
                  <td>{{ genderLabel(u.gender) }}</td>
                  <td>{{ u.city }}</td>
                  <td>{{ u.age }}</td>
                  <td>{{ u.memberLevel }}</td>
                  <td>{{ u.browseCategories30d.join('、') || '—' }}</td>
                  <td>{{ u.paidOrderCount7d }}</td>
                  <td>{{ u.claimedCoupon7d }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>
      </div>
    </template>

    <div class="panel-grid">
      <section class="card">
        <h2>运行记录 <span class="sub">点击查看详情</span></h2>
        <div v-if="runs.length" class="table-wrap">
          <table class="run-table">
            <thead><tr><th>Run</th><th>状态</th><th>需求</th><th>时间</th></tr></thead>
            <tbody>
              <tr v-for="r in runs.slice(0, 8)" :key="r.runId" :class="{ selected: run && run.runId === r.runId }" @click="loadRun(r.runId)">
                <td><code>{{ r.runId }}</code></td>
                <td><span class="status-dot" :class="'dot-' + r.status.toLowerCase()"></span>{{ statusText[r.status] || r.status }}</td>
                <td class="ellipsis">{{ r.query }}</td>
                <td>{{ formatTime(r.createdAt) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <div v-else class="empty">暂无运行记录</div>
      </section>

      <section class="card">
        <h2>Token 账本 <span class="sub" v-if="ledger">累计 {{ ledger.summary.totalCalls }} 次模型调用</span></h2>
        <template v-if="ledger && ledger.summary.totalCalls > 0">
          <div class="ledger-totals">
            <div><span class="k">总 Token</span><span class="v">{{ ledger.summary.totalTokens.toLocaleString() }}</span></div>
            <div><span class="k">输入</span><span class="v">{{ ledger.summary.totalInputTokens.toLocaleString() }}</span></div>
            <div><span class="k">输出</span><span class="v">{{ ledger.summary.totalOutputTokens.toLocaleString() }}</span></div>
          </div>
          <div class="table-wrap">
            <table>
              <thead><tr><th>模型</th><th>调用</th><th>输入</th><th>输出</th></tr></thead>
              <tbody>
                <tr v-for="(s, model) in ledger.byModel" :key="model">
                  <td><code>{{ model }}</code></td><td>{{ s.totalCalls }}</td><td>{{ s.totalInputTokens }}</td><td>{{ s.totalOutputTokens }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </template>
        <div v-else class="empty">暂无模型调用记录</div>
      </section>

      <section class="card">
        <h2>工具审计 <span class="sub">{{ run ? '当前运行' : '全部' }} · {{ audit.length }} 条</span></h2>
        <div v-if="audit.length" class="table-wrap">
          <table>
            <thead><tr><th>#</th><th>工具</th><th>级别</th><th>主体</th><th>结果</th><th>耗时</th></tr></thead>
            <tbody>
              <tr v-for="entry in audit.slice(-8).reverse()" :key="entry.seq">
                <td>{{ entry.seq }}</td>
                <td><code>{{ entry.toolName }}</code></td>
                <td><span class="typetag" :class="{ write: entry.access === 'WRITE' }">{{ entry.access }}</span></td>
                <td>{{ entry.actor }}</td>
                <td><span class="tag" :class="entry.success ? 'green' : 'red'">{{ entry.success ? '成功' : '失败' }}</span></td>
                <td>{{ entry.latencyMs }} ms</td>
              </tr>
            </tbody>
          </table>
        </div>
        <div v-else class="empty">暂无工具调用</div>
      </section>
    </div>
  </div>
</template>
