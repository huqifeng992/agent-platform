<script setup>
import { computed, ref } from 'vue'

const query = ref('')
const loading = ref(false)
const result = ref(null)
const errorMsg = ref('')

const examples = [
  '近30天浏览过母婴、还没下单的上海女性，排除近7天领过券的',
  '非退订的银卡及以上女性会员，触达上限500',
  '积分超过3万、安装了 App 且未退订营销的用户'
]

const prettyDsl = computed(() => (result.value && result.value.dsl ? JSON.stringify(result.value.dsl, null, 2) : ''))

function genderLabel(g) {
  if (g === 'F') return '女'
  if (g === 'M') return '男'
  return '未知'
}

async function generate() {
  const text = query.value.trim()
  if (!text || loading.value) return
  loading.value = true
  errorMsg.value = ''
  result.value = null
  try {
    const res = await fetch('/api/segment/generate', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ query: text })
    })
    const data = await res.json().catch(() => ({}))
    if (!res.ok) {
      errorMsg.value = data.error || `请求失败（HTTP ${res.status}）`
      return
    }
    result.value = data
  } catch (e) {
    errorMsg.value = '无法连接后端服务，请确认 agent-server 已启动（默认 8080 端口）'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div>
    <section class="card input-card">
      <label for="query-segment">P1 单步生成：自然语言 → DSL → 校验（失败自动修复）→ 试算</label>
      <textarea
        id="query-segment"
        v-model="query"
        rows="3"
        placeholder="例如：近30天浏览过母婴、还没下单的上海女性，排除近7天领过券的"
        @keydown.meta.enter.prevent="generate"
        @keydown.ctrl.enter.prevent="generate"
      ></textarea>
      <div class="examples">
        <span>试试：</span>
        <button v-for="ex in examples" :key="ex" class="chip" @click="query = ex">{{ ex }}</button>
      </div>
      <div class="actions">
        <button class="primary" :disabled="loading || !query.trim()" @click="generate">
          {{ loading ? 'Agent 正在生成并校验…' : '生成并试算' }}
        </button>
        <span class="hint">自然语言 → DSL → 确定性校验 → 失败自动修复 → 试算（⌘/Ctrl + Enter 提交）</span>
      </div>
    </section>

    <div v-if="errorMsg" class="banner error">{{ errorMsg }}</div>

    <template v-if="result">
      <section class="summary-grid">
        <div class="stat" :class="result.success ? 'ok' : 'fail'">
          <span class="stat-label">执行结果</span>
          <strong>{{ result.success ? '校验通过 · 试算完成' : '未通过' }}</strong>
          <small v-if="result.success">经 {{ result.attempts.length }} 次尝试完成</small>
          <small v-else>{{ result.errorMessage }}</small>
        </div>
        <div class="stat" v-if="result.estimate">
          <span class="stat-label">命中人数</span>
          <strong>{{ result.estimate.matchedCount.toLocaleString() }}</strong>
          <small>占全量 {{ (result.estimate.matchedRate * 100).toFixed(2) }}% · 共 {{ result.estimate.totalUsers.toLocaleString() }} 人</small>
        </div>
        <div class="stat" v-if="result.estimate">
          <span class="stat-label">可触达人数</span>
          <strong>{{ result.estimate.reachCount.toLocaleString() }}</strong>
          <small :class="{ warn: result.estimate.capped }">
            {{ result.estimate.capped ? '已触达 maxReach 上限被截断' : '未触发触达上限' }}
          </small>
        </div>
        <div class="stat">
          <span class="stat-label">耗时 / Token</span>
          <strong>{{ result.totalLatencyMs }} ms</strong>
          <small>输入 {{ result.totalInputTokens }} · 输出 {{ result.totalOutputTokens }}</small>
        </div>
      </section>

      <section class="card">
        <h2>执行轨迹 <span class="sub">校验反馈自修复 · 共 {{ result.attempts.length }} 次尝试</span></h2>
        <ol class="attempts">
          <li v-for="a in result.attempts" :key="a.attempt" :class="a.valid ? 'pass' : 'reject'">
            <div class="attempt-head">
              <span class="dot"></span>
              <strong>第 {{ a.attempt }} 次尝试</strong>
              <span class="tag" :class="a.valid ? 'green' : 'red'">
                {{ a.valid ? '通过校验' : (a.parseError ? 'JSON 解析失败' : `${a.validationErrors.length} 个校验错误`) }}
              </span>
              <span class="muted">{{ a.latencyMs }} ms · {{ a.inputTokens }} → {{ a.outputTokens }} tokens</span>
            </div>
            <div v-if="a.parseError" class="attempt-body error-text">{{ a.parseError }}</div>
            <ul v-if="a.validationErrors && a.validationErrors.length" class="error-list">
              <li v-for="(err, i) in a.validationErrors" :key="i">
                <code>{{ err.code }}</code>
                <span class="path">{{ err.path }}</span>
                <span>{{ err.message }}</span>
              </li>
            </ul>
            <details class="raw">
              <summary>查看模型原始输出</summary>
              <pre>{{ a.rawOutput }}</pre>
            </details>
          </li>
        </ol>
      </section>

      <div class="two-col">
        <section class="card">
          <h2>生成的圈选 DSL <span class="sub">确定性执行层唯一契约</span></h2>
          <pre v-if="result.dsl" class="code">{{ prettyDsl }}</pre>
          <div v-else class="empty">本次未生成合法 DSL</div>
        </section>
        <section class="card">
          <h2>命中样本 <span class="sub">合成数据</span></h2>
          <div v-if="result.estimate && result.estimate.sample.length" class="table-wrap">
            <table class="samples">
              <thead>
                <tr><th>ID</th><th>性别</th><th>城市</th><th>年龄</th><th>会员</th><th>近30天浏览</th><th>7天订单</th><th>7天领券</th></tr>
              </thead>
              <tbody>
                <tr v-for="u in result.estimate.sample" :key="u.id">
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
          <div v-else class="empty">暂无样本</div>
        </section>
      </div>
    </template>
  </div>
</template>
