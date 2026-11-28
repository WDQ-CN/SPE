<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessageBox } from 'element-plus'
import 'element-plus/es/components/message-box/style/css'

import {
  closeFiscalPeriod,
  listFiscalPeriods,
  reopenFiscalPeriod,
  type CompanyOption,
  type FiscalPeriod,
} from '@/features/erp/api'
import {
  FISCAL_PERIOD_STATUS_LABEL,
  formatDateTime,
  labelOf,
  statusTone,
} from '@/features/erp/format'
import { useAuthStore } from '@/features/auth/store'

const props = defineProps<{ companies: CompanyOption[] }>()
const authStore = useAuthStore()

const now = new Date()
const filters = reactive<{ companyId?: number; year: number }>({ year: now.getFullYear() })
const periods = ref<FiscalPeriod[]>([])
const loading = ref(false)
const error = ref('')
const acting = ref<number | null>(null)

const yearOptions = computed(() => {
  const current = now.getFullYear()
  return [current - 2, current - 1, current, current + 1]
})

async function loadPeriods(): Promise<void> {
  if (!filters.companyId) {
    periods.value = []
    return
  }
  loading.value = true
  error.value = ''
  try {
    periods.value = await listFiscalPeriods(filters.companyId, filters.year)
  } catch (caught) {
    error.value = caught instanceof Error ? caught.message : '会计期间加载失败'
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  filters.companyId = props.companies[0]?.id
  void loadPeriods()
})

function onCompanyChange(): void {
  void loadPeriods()
}

function onYearChange(): void {
  void loadPeriods()
}

async function closePeriod(period: FiscalPeriod): Promise<void> {
  const confirmed = await ElMessageBox.confirm(
    `确定要关闭 ${period.fiscalYear}-${String(period.period).padStart(2, '0')} 期间吗？关闭后该期间禁止过账。`,
    '关账确认',
    { type: 'warning' },
  ).catch(() => false)
  if (confirmed === false) {
    return
  }
  acting.value = period.period
  try {
    await closeFiscalPeriod(filters.companyId as number, filters.year, period.period)
    ElMessage.success('期间已关闭')
    await loadPeriods()
  } catch {
    // http 拦截器已提示
  } finally {
    acting.value = null
  }
}

async function reopenPeriod(period: FiscalPeriod): Promise<void> {
  const prompted = await ElMessageBox.prompt(
    `请输入重开 ${period.fiscalYear}-${String(period.period).padStart(2, '0')} 的原因`,
    '重开期间',
    {
      inputPlaceholder: '例如：调整期补录',
      inputValidator: (value) => Boolean(value && value.trim()) || '重开原因不能为空',
      type: 'warning',
    },
  ).catch(() => null)
  if (!prompted) {
    return
  }
  acting.value = period.period
  try {
    await reopenFiscalPeriod(
      filters.companyId as number,
      filters.year,
      period.period,
      prompted.value.trim(),
    )
    ElMessage.success('期间已重开')
    await loadPeriods()
  } catch {
    // http 拦截器已提示
  } finally {
    acting.value = null
  }
}
</script>

<template>
  <div>
    <div class="list-toolbar">
      <el-select
        v-model="filters.companyId"
        class="list-toolbar__select"
        placeholder="公司"
        @change="onCompanyChange"
      >
        <el-option
          v-for="company in props.companies"
          :key="company.id"
          :label="`${company.code} · ${company.name}`"
          :value="company.id"
        />
      </el-select>
      <el-select
        v-model="filters.year"
        class="list-toolbar__select"
        placeholder="年度"
        @change="onYearChange"
      >
        <el-option
          v-for="year in yearOptions"
          :key="year"
          :label="String(year)"
          :value="year"
        />
      </el-select>
      <span class="list-toolbar__note">关账后该月禁止过账；重开需 ADMIN 并留原因</span>
    </div>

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
        @click="loadPeriods"
      >
        重试
      </el-button>
    </el-alert>

    <el-table
      v-loading="loading"
      :data="periods"
      :border="false"
      class="table-list"
    >
      <el-table-column
        label="会计期间"
        min-width="160"
      >
        <template #default="{ row }">
          <span class="mono">
            {{ (row as FiscalPeriod).fiscalYear }}-{{
              String((row as FiscalPeriod).period).padStart(2, '0')
            }}
          </span>
        </template>
      </el-table-column>
      <el-table-column
        label="状态"
        width="120"
      >
        <template #default="{ row }">
          <span
            class="status-mark"
            :class="statusTone((row as FiscalPeriod).status)"
          >
            {{ labelOf(FISCAL_PERIOD_STATUS_LABEL, (row as FiscalPeriod).status) }}
          </span>
        </template>
      </el-table-column>
      <el-table-column
        label="关账时间"
        min-width="170"
      >
        <template #default="{ row }">
          {{ formatDateTime((row as FiscalPeriod).closedAt) }}
        </template>
      </el-table-column>
      <el-table-column
        label="最近重开"
        min-width="170"
      >
        <template #default="{ row }">
          {{ formatDateTime((row as FiscalPeriod).reopenedAt) }}
        </template>
      </el-table-column>
      <el-table-column
        label="操作"
        width="140"
        align="right"
      >
        <template #default="{ row }">
          <el-button
            v-if="(row as FiscalPeriod).status === 'OPEN'"
            link
            :loading="acting === (row as FiscalPeriod).period"
            @click="closePeriod(row as FiscalPeriod)"
          >
            关账
          </el-button>
          <el-button
            v-else-if="(row as FiscalPeriod).status === 'CLOSED' && authStore.isAdmin"
            link
            :loading="acting === (row as FiscalPeriod).period"
            @click="reopenPeriod(row as FiscalPeriod)"
          >
            重开
          </el-button>
          <span
            v-else-if="(row as FiscalPeriod).status === 'CLOSED'"
            class="section-note"
          >
            需 ADMIN 重开
          </span>
          <span
            v-else
            class="section-note"
          >
            已锁定
          </span>
        </template>
      </el-table-column>
    </el-table>
  </div>
</template>
