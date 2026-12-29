<script setup>
import { onMounted, ref } from 'vue'

const tags = ref([])
const showTags = ref(false)

function constraintText(tag) {
  if (tag.type === 'NUMBER') return `[${tag.min}, ${tag.max}]`
  if (tag.type === 'BOOLEAN') return 'true / false'
  return (tag.allowedValues || []).join(' / ')
}

onMounted(async () => {
  try {
    const res = await fetch('/api/tags')
    if (res.ok) tags.value = await res.json()
  } catch (e) {
    // 后端未启动时保持页面可用
  }
})
</script>

<template>
  <section class="card tags-card">
    <div class="tags-head">
      <h2>标签库 <span class="sub">共 {{ tags.length }} 个合成标签 · 敏感标签不可圈选</span></h2>
      <button class="link" @click="showTags = !showTags">{{ showTags ? '收起' : '展开查看' }}</button>
    </div>
    <div v-if="showTags" class="table-wrap">
      <table class="tags">
        <thead>
          <tr><th>标签</th><th>类型</th><th>口径</th><th>允许取值 / 范围</th><th>可圈选</th></tr>
        </thead>
        <tbody>
          <tr v-for="t in tags" :key="t.name" :class="{ disabled: !t.queryable }">
            <td><code>{{ t.name }}</code></td>
            <td><span class="typetag">{{ t.type }}</span></td>
            <td>{{ t.description }}</td>
            <td>{{ constraintText(t) }}</td>
            <td>{{ t.queryable ? '是' : '否（敏感）' }}</td>
          </tr>
        </tbody>
      </table>
    </div>
  </section>
</template>
