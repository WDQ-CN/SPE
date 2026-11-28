<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'

import {
  createQualityCost,
  pageQualityCosts,
  type CompanyOption,
  type ItemOption,
  type QualityCostRow,
} from '@/features/erp/api'
import { QUALITY_COST_TYPE_LABEL, formatAmount, formatDateTime } from '@/features/erp/format'
import { usePagedList } from '@/shared/composables/usePagedList'
import { useSubmit } from '@/shared/composables/useSubmit'
import type { SupplierSummary } from '@/shared/types/dto'

const props = defineProps<{
  companies: CompanyOption[]
  items: ItemOption[]
  suppliers: SupplierSummary[]
  companyId?: number
}>()

const costType = ref('')
const typeOptions = Object.entries(QUALITY_COST_TYPE_LABEL)
const supplierNames = computed(
  () => new Map(props.suppliers.map((supplier) => [supplier.id, supplier.name])),
)

const { rows, total, page, size, loading, error, load } = usePagedList<QualityCostRow>(
  (targetPage, pageSize) =>
    pageQualityCosts(targetPage, pageSize, props.companyId, costType.value || undefined),
)

watch(
  () => props.companyId,
  () => void load(1),
)

onMounted(() => {
  void load(1)
})

function search(): void {
  void load(1)
}

const createVisible = ref(false)
const form = reactive<{
  companyId: number | undefined
  costType: QualityCostRow['costType']
  amount: number
  currency: string
  costDate: string
  supplierId: number | undefined
  itemId: number | undefined
  lotNo: string
  description: string
}>({
  companyId: undefined,
  costType: 'PREVENTION',
  amount: 0,
  currency: 'CNY',
  costDate: '',
  supplierId: undefined,
  itemId: undefined,
  lotNo: '',
  description: '',
})

const { submitting: saving, errorMessage: saveError, run: runSave, clearError } = useSubmit()

function openCreate(): void {
  form.companyId = props.companyId ?? props.companies[0]?.id
  form.costType = 'PREVENTION'
  form.amount = 0
  form.currency = 'CNY'
  form.costDate = new Date().toISOString().slice(0, 10)
  form.supplierId = undefined
  form.itemId = undefined
  form.lotNo = ''
  form.description = ''
  clearError()
  createVisible.value = true
}

async function submit(): Promise<void> {
  if (!form.companyId) {
    ElMessage.warning('请选择公司')
    return
  }
  if (!form.amount || form.amount <= 0) {
    ElMessage.warning('金额必须大于 0')
    return
  }
  if (!/^[A-Za-z]{3}$/.test(form.currency.trim())) {
    ElMessage.warning('币种必须为 3 位字母')
    return
  }
  const ok = await runSave(async () => {
    await createQualityCost({
      companyId: form.companyId as number,
      costType: form.costType,
      amount: form.amount,
      currency: form.currency.trim().toUpperCase(),
      costDate: form.costDate || new Date().toISOString().slice(0, 10),
      supplierId: form.supplierId ?? null,
      itemId: form.itemId ?? null,
      lotNo: form.lotNo.trim() || null,
      sourceType: null,
      sourceId: null,
      description: form.description.trim() || null,
    })
  })
  if (ok) {
    createVisible.value = false
    ElMessage.success('质量成本已登记并过账')
    await load(1)
  }
}
</script>

<template>
  <div>
    <form
      class="list-toolbar"
      @submit.prevent="search"
    >
      <el-select
        v-model="costType"
        class="list-toolbar__select"
        placeholder="成本分类"
        clearable
        aria-label="成本分类"
        @change="search"
      >
        <el-option
          v-for="[value, label] in typeOptions"
          :key="value"
          :label="label"
          :value="value"
        />
      </el-select>
      <el-button
        type="primary"
        @click="search"
      >
        查询
      </el-button>
      <el-button
        class="toolbar-create"
        type="primary"
        @click="openCreate"
      >
        登记成本
      </el-button>
    </form>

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
      :data="rows"
      class="table-list"
    >
      <el-table-column
        label="成本编号"
        min-width="160"
      >
        <template #default="{ row }">
          <span class="mono">{{ (row as QualityCostRow).costNo }}</span>
        </template>
      </el-table-column>
      <el-table-column
        label="分类"
        width="150"
      >
        <template #default="{ row }">
          {{ QUALITY_COST_TYPE_LABEL[(row as QualityCostRow).costType] }}
        </template>
      </el-table-column>
      <el-table-column
        label="金额"
        align="right"
        width="150"
      >
        <template #default="{ row }">
          {{ formatAmount((row as QualityCostRow).amount, (row as QualityCostRow).currency) }}
        </template>
      </el-table-column>
      <el-table-column
        prop="costDate"
        label="成本日期"
        width="120"
      />
      <el-table-column
        label="供应商"
        min-width="150"
      >
        <template #default="{ row }">
          {{
            (row as QualityCostRow).supplierId
              ? supplierNames.get((row as QualityCostRow).supplierId as number) ??
                `#${(row as QualityCostRow).supplierId}`
              : '—'
          }}
        </template>
      </el-table-column>
      <el-table-column
        prop="description"
        label="说明"
        min-width="200"
        show-overflow-tooltip
      />
      <el-table-column
        label="登记时间"
        min-width="160"
      >
        <template #default="{ row }">
          {{ formatDateTime((row as QualityCostRow).createdAt) }}
        </template>
      </el-table-column>
    </el-table>
    <ListPagination
      v-model:page="page"
      v-model:size="size"
      :total="total"
      class="list-pager"
      @change="(target: number) => void load(target)"
      @size-change="() => void load(1)"
    />
  </div>

  <el-dialog
    v-model="createVisible"
    title="登记质量成本"
    width="620px"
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
      <el-form-item label="公司">
        <el-select
          v-model="form.companyId"
          placeholder="选择公司"
        >
          <el-option
            v-for="company in props.companies"
            :key="company.id"
            :label="`${company.code} · ${company.name}`"
            :value="company.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="成本分类">
        <el-select v-model="form.costType">
          <el-option
            v-for="[value, label] in typeOptions"
            :key="value"
            :label="label"
            :value="value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="金额">
        <el-input-number
          v-model="form.amount"
          :min="0"
          :precision="4"
          :step="100"
          controls-position="right"
        />
      </el-form-item>
      <el-form-item label="币种">
        <el-input
          v-model="form.currency"
          maxlength="3"
        />
      </el-form-item>
      <el-form-item label="成本日期">
        <el-date-picker
          v-model="form.costDate"
          type="date"
          value-format="YYYY-MM-DD"
          class="line-number"
        />
      </el-form-item>
      <el-form-item label="供应商">
        <el-select
          v-model="form.supplierId"
          placeholder="可选"
          clearable
          filterable
        >
          <el-option
            v-for="supplier in props.suppliers"
            :key="supplier.id"
            :label="`${supplier.code} · ${supplier.name}`"
            :value="supplier.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="物料">
        <el-select
          v-model="form.itemId"
          placeholder="可选"
          clearable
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
      <el-form-item label="批次">
        <el-input
          v-model="form.lotNo"
          maxlength="64"
          placeholder="可选"
        />
      </el-form-item>
      <el-form-item label="说明">
        <el-input
          v-model="form.description"
          type="textarea"
          :rows="2"
          maxlength="500"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="createVisible = false">
        取消
      </el-button>
      <el-button
        type="primary"
        :loading="saving"
        @click="submit"
      >
        登记并过账
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.toolbar-create {
  margin-left: auto;
}

.line-number {
  width: 100%;
}
</style>
