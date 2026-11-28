<script setup lang="ts">
import { onMounted, ref } from 'vue'

import {
  listCompanies,
  listItems,
  listPlants,
  type CompanyOption,
  type ItemOption,
  type PlantOption,
} from '@/features/erp/api'
import MrpPanel from '@/features/erp/components/MrpPanel.vue'
import SopPanel from '@/features/erp/components/SopPanel.vue'

const companies = ref<CompanyOption[]>([])
const plants = ref<PlantOption[]>([])
const items = ref<ItemOption[]>([])
const loading = ref(false)
const ready = ref(false)
const error = ref('')

async function loadOptions(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const [companyList, plantList, itemList] = await Promise.all([
      listCompanies(),
      listPlants(),
      listItems(),
    ])
    companies.value = companyList
    plants.value = plantList
    items.value = itemList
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
    eyebrow="ERP / MANUFACTURING"
    title="MRP 计划"
    description="按销售开放需求，用可用库存、采购在途与在制工单净算，多级展开 BOM 生成计划订单"
  >
    <template #actions>
      <RouterLink
        class="back-link"
        to="/manufacturing/work-orders"
      >
        ← 返回生产工单
      </RouterLink>
    </template>
  </PageHeader>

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

  <MrpPanel
    v-else-if="ready"
    :companies="companies"
    :plants="plants"
  />
  <SopPanel
    v-if="ready"
    :companies="companies"
    :items="items"
  />
</template>

<style scoped>
.back-link {
  color: var(--muted);
  font-size: 12px;
  text-decoration: none;
  border-bottom: 1px solid var(--rule);
}

.back-link:hover {
  color: var(--ink);
  border-color: var(--ink);
}

.options-loading {
  min-height: 220px;
}
</style>
