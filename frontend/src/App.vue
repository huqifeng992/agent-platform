<script setup>
import { onMounted, ref } from 'vue'
import SegmentConsole from './components/SegmentConsole.vue'
import WorkflowConsole from './components/WorkflowConsole.vue'
import TagCatalogPanel from './components/TagCatalogPanel.vue'

const activeTab = ref('workflow')
const meta = ref(null)

onMounted(async () => {
  try {
    const res = await fetch('/api/meta')
    if (res.ok) meta.value = await res.json()
  } catch (e) {
    // 后端未启动时保持页面可用
  }
})
</script>

<template>
  <div class="app">
    <header class="topbar">
      <div class="brand">
        <span class="logo">AP</span>
        <div>
          <h1>agent-platform</h1>
          <p>营销智能配置 Agent 平台 · P2 工作流编排 / 工具 / HITL 审批 / Trace / Token 账本</p>
        </div>
      </div>
      <div class="meta" v-if="meta">
        <span class="badge">模型 · {{ meta.modelName }}</span>
        <span class="badge" :class="{ accent: meta.provider === 'fake' }">
          {{ meta.provider === 'fake' ? '离线演示网关' : meta.provider }}
        </span>
        <span class="badge">合成用户 · {{ meta.datasetSize.toLocaleString() }}</span>
        <span class="badge">最大尝试 · {{ meta.maxAttempts }} 次</span>
      </div>
    </header>

    <nav class="tabs">
      <button class="tab" :class="{ active: activeTab === 'workflow' }" @click="activeTab = 'workflow'">
        方案审批工作流 <span class="tab-tag">P2</span>
      </button>
      <button class="tab" :class="{ active: activeTab === 'segment' }" @click="activeTab = 'segment'">
        圈选生成 · 自修复 <span class="tab-tag">P1</span>
      </button>
    </nav>

    <main>
      <WorkflowConsole v-if="activeTab === 'workflow'" />
      <SegmentConsole v-else />
      <TagCatalogPanel />
    </main>

    <footer>agent-platform · P2：工作流运行时 · ToolRegistry（读写分级 + 审计）· HITL 审批 · Trace Span · Token 账本 · MCP Server</footer>
  </div>
</template>
