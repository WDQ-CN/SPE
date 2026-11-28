<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'

import {
  getForecastAccuracy,
  getSopSummary,
  listDemandForecasts,
  upsertDemandForecast,
  type CompanyOption,
  type DemandForecastRow,
  type ForecastAccuracy,
  type ItemOption,
  type SopSummary,
} from '@/features/erp/api'
import { formatQty } from '@/features/erp/format'
import { useSubmit } from '@/shared/composables/useSubmit'

const props = defineProps<{ companies: CompanyOption[]; items: ItemOption[] }>()

const companyId = ref<number | undefined>(undefined)
const period = ref(new Date().toISOString().slice(0, 7))
const forecasts = ref<DemandForecastRow[]>([])
const summary = ref<SopSummary | null>(null)
const accuracy = ref<ForecastAccuracy | null>(null)
const loading = ref(false)
const error = ref('')

const itemNames = computed(() => new Map(props.items.map((item) => [item.id, item.name])))

/** period 回退 months 个月，保持 YYYY-MM。 */
function shiftPeriod(value: string, months: number): string {
  const year = Number(value.slice(0, 4))
  const monthIndex = Number(value.slice(5, 7)) - 1 + months
  const date = new Date(Date.UTC(year, monthIndex, 1))
  return date.toISOString().slice(0, 7)
}

function percent(value: number | null): string {
  return value === null ? '—' : `${(value * 100).toFixed(1)}%`
}

async function load(): Promise<void> {
  if (!companyId.value || !period.value) {
    return
  }
  loading.value = true
  error.value = ''
  try {
    const fromPeriod = shiftPeriod(period.value, -2)
    const [forecastRows, summaryData, accuracyData] = await Promise.all([
      listDemandForecasts(companyId.value, period.value),
      getSopSummary(companyId.value, period.value),
      getForecastAccuracy(companyId.value, fromPeriod, period.value),
    ])
    forecasts.value = forecastRows
    summary.value = summaryData
    accuracy.value = accuracyData
  } catch (caught) {
    forecasts.value = []
    summary.value = null
    accuracy.value = null
    error.value = caught instanceof Error ? caught.message : 'S&OP 数据加载失败'
  } finally {
    loading.value = false
  }
}

watch([companyId, period], () => void load())

onMounted(() => {
  companyId.value = props.companies[0]?.id
})

const dialogVisible = ref(false)
const form = reactive<{ itemId: number | undefined; qty: number }>({
  itemId: undefined,
  qty: 0,
})
const { submitting: saving, errorMessage: saveError, run: runSave, clearError } = useSubmit()

function openEdit(row?: DemandForecastRow): void {
  form.itemId = row?.itemId
  form.qty = row?.qty ?? 0
  clearError()
  dialogVisible.value = true
}

async function submit(): Promise<void> {
  if (!companyId.value || !form.itemId) {
    ElMessage.warning('请选择物料')
    return
  }
  const ok = await runSave(async () => {
    await upsertDemandForecast({
      companyId: companyId.value as number,
      itemId: form.itemId as number,
      period: period.value,
      qty: form.qty,
    })
  })
  if (ok) {
    dialogVisible.value = false
    ElMessage.success('预测已保存')
    await load()
  }
}
</script>

<template>
  <SectionCard title="需求预测与 S&amp;OP">
    <template #actions>
      <el-select
        v-model="companyId"
        class="sop-company"
        placeholder="公司"
        aria-label="SOP 公司"
      >
        <el-option
          v-for="company in props.companies"
          :key="company.id"
          :label="`${company.code} · ${company.name}`"
          :value="company.id"
        />
      </el-select>
      <el-date-picker
        v-model="period"
        type="month"
        value-format="YYYY-MM"
        class="sop-period"
        aria-label="预测期间"
      />
      <el-button
        type="primary"
        size="small"
        @click="openEdit()"
      >
        编辑预测
      </el-button>
    </template>

    <el-alert
      v-if="error"
      class="page-alert"
      type="error"
      :title="error"
      :closable="false"
      show-icon
    />

    <el-table
      v-loading="loading"
      :data="summary?.items ?? []"
      class="table-list"
      empty-text="该期间暂无预测或开放需求"
    >
      <el-table-column
        label="物料"
        min-width="190"
      >
        <template #default="{ row }">
          {{ row.itemCode || `#${row.itemId}` }} · {{ row.itemName || itemNames.get(row.itemId) || '—' }}
        </template>
      </el-table-column>
      <el-table-column
        label="预测"
        align="right"
        width="110"
      >
        <template #default="{ row }">
          {{ formatQty(row.forecastQty) }}
        </template>
      </el-table-column>
      <el-table-column
        label="销售开放需求"
        align="right"
        width="130"
      >
        <template #default="{ row }">
          {{ formatQty(row.openSalesDemand) }}
        </template>
      </el-table-column>
      <el-table-column
        label="可用库存"
        align="right"
        width="110"
      >
        <template #default="{ row }">
          {{ formatQty(row.availableQty) }}
        </template>
      </el-table-column>
      <el-table-column
        label="采购在途"
        align="right"
        width="110"
      >
        <template #default="{ row }">
          {{ formatQty(row.openPurchaseQty) }}
        </template>
      </el-table-column>
      <el-table-column
        label="在制"
        align="right"
        width="100"
      >
        <template #default="{ row }">
          {{ formatQty(row.openWorkOrderQty) }}
        </template>
      </el-table-column>
      <el-table-column
        label="缺口"
        align="right"
        width="110"
      >
        <template #default="{ row }">
          {{ formatQty(row.gapQty) }}
        </template>
      </el-table-column>
      <el-table-column
        label="状态"
        width="100"
      >
        <template #default="{ row }">
          <span
            class="status-mark"
            :class="row.status === 'SHORTAGE' ? 'is-warning' : 'is-success'"
          >
            {{ row.status === 'SHORTAGE' ? '缺口' : '平衡' }}
          </span>
        </template>
      </el-table-column>
      <el-table-column
        label="操作"
        width="90"
      >
        <template #default="{ row }">
          <el-button
            link
            type="primary"
            @click="openEdit(forecasts.find((item) => item.itemId === row.itemId))"
          >
            编辑
          </el-button>
        </template>
      </el-table-column>
    </el-table>
    <p
      v-if="summary"
      class="sop-total"
    >
      合计预测 {{ formatQty(summary.totalForecast) }} · 供给 {{ formatQty(summary.totalSupply) }} ·
      缺口 {{ formatQty(summary.totalGap) }}
    </p>
  </SectionCard>

  <SectionCard
    title="预测准确率（近 3 期）"
    delay="0.05s"
  >
    <template #actions>
      <span
        v-if="accuracy"
        class="status-mark"
        :class="accuracy.mape <= 0.2 ? 'is-success' : 'is-warning'"
      >
        MAPE {{ percent(accuracy.mape) }} · 偏差 {{ percent(accuracy.bias) }}
      </span>
    </template>
    <el-table
      v-loading="loading"
      :data="accuracy?.rows ?? []"
      class="table-list"
      empty-text="所选期间暂无可比预测/发货"
    >
      <el-table-column
        prop="period"
        label="期间"
        width="100"
      />
      <el-table-column
        label="物料"
        min-width="190"
      >
        <template #default="{ row }">
          {{ row.itemCode || `#${row.itemId}` }} ·
          {{ row.itemName || itemNames.get(row.itemId) || '—' }}
        </template>
      </el-table-column>
      <el-table-column
        label="预测"
        align="right"
        width="110"
      >
        <template #default="{ row }">
          {{ formatQty(row.forecastQty) }}
        </template>
      </el-table-column>
      <el-table-column
        label="实际发货"
        align="right"
        width="110"
      >
        <template #default="{ row }">
          {{ formatQty(row.actualQty) }}
        </template>
      </el-table-column>
      <el-table-column
        label="误差"
        align="right"
        width="110"
      >
        <template #default="{ row }">
          {{ formatQty(row.errorQty) }}
        </template>
      </el-table-column>
      <el-table-column
        label="APE"
        align="right"
        width="90"
      >
        <template #default="{ row }">
          {{ percent(row.ape) }}
        </template>
      </el-table-column>
      <el-table-column
        label="状态"
        width="100"
      >
        <template #default="{ row }">
          <span
            class="status-mark"
            :class="row.status === 'MATCHED' ? 'is-success' : 'is-warning'"
          >
            {{ row.status === 'MISS' ? '漏预测' : row.status === 'EXCESS' ? '无发货' : '可比' }}
          </span>
        </template>
      </el-table-column>
    </el-table>
    <p
      v-if="accuracy"
      class="sop-total"
    >
      可比 {{ accuracy.comparableRows }} 行 · {{ accuracy.fromPeriod }} ~ {{ accuracy.toPeriod }} ·
      MAPE 只统计实际 &gt; 0 的行，MISS 按 100% 计入
    </p>
  </SectionCard>

  <el-dialog
    v-model="dialogVisible"
    title="编辑需求预测"
    width="480px"
  >
    <el-alert
      v-if="saveError"
      class="page-alert"
      type="error"
      :title="saveError"
      :closable="false"
      show-icon
    />
    <el-form label-width="92px">
      <el-form-item label="期间">
        <el-input
          :model-value="period"
          disabled
        />
      </el-form-item>
      <el-form-item label="物料">
        <el-select
          v-model="form.itemId"
          placeholder="选择物料"
          filterable
        >
          <el-option
            v-for="item in props.items"
            :key="item.id"
            :label="`${item.code} · ${item.name}`"
            :value="item.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="预测数量">
        <el-input-number
          v-model="form.qty"
          :min="0"
          :precision="6"
          :controls="false"
          class="sop-period"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="dialogVisible = false">
        取消
      </el-button>
      <el-button
        type="primary"
        :loading="saving"
        @click="submit"
      >
        保存
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.sop-company {
  width: 220px;
}

.sop-period {
  width: 140px;
}

.sop-total {
  margin-top: 12px;
  color: var(--muted);
  font-size: 12px;
}
</style>
