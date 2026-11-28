<script setup lang="ts">
import { onMounted, ref } from 'vue'

import { listCompanies, type CompanyOption } from '@/features/erp/api'
import IntegrationPanel from '@/features/erp/components/IntegrationPanel.vue'
import SodPanel from '@/features/erp/components/SodPanel.vue'
import WorkflowPanel from '@/features/erp/components/WorkflowPanel.vue'

const companies = ref<CompanyOption[]>([])
const loading = ref(false)
const ready = ref(false)
const error = ref('')

async function loadOptions(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    companies.value = await listCompanies()
    ready.value = true
  } catch (caught) {
    error.value = caught instanceof Error ? caught.message : '主数据加载失败'
  } finally {
    loading.value = false
  }
}

onMounted(() => void loadOptions())
</script>

<template>
  <PageHeader
    eyebrow="ERP / GOVERNANCE & INTEGRATION"
    title="治理与集成"
    description="通用审批工作流、Webhook 订阅/outbox、SoD 规则与限时例外"
  />

  <el-alert
    v-if="error"
    class="page-alert"
    type="error"
    :title="error"
    :closable="false"
    show-icon
  >
    <el-button
      link
      @click="loadOptions"
    >
      重试
    </el-button>
  </el-alert>

  <div
    v-if="loading"
    v-loading="loading"
    class="options-loading"
  />

  <el-tabs
    v-else-if="ready"
    class="governance-tabs"
  >
    <el-tab-pane
      label="工作流"
      lazy
    >
      <WorkflowPanel :companies="companies" />
    </el-tab-pane>
    <el-tab-pane
      label="集成"
      lazy
    >
      <IntegrationPanel :companies="companies" />
    </el-tab-pane>
    <el-tab-pane
      label="SoD 治理"
      lazy
    >
      <SodPanel />
    </el-tab-pane>
  </el-tabs>
</template>

<style scoped>
.options-loading {
  min-height: 220px;
}

.governance-tabs :deep(.el-tabs__header) {
  margin-bottom: 16px;
}
</style>
