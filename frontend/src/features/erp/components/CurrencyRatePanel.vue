<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue'

import {
  changeCurrencyRateStatus,
  createCurrencyRate,
  pageCurrencyRates,
  updateCurrencyRate,
  type CompanyOption,
  type CurrencyRateRow,
} from '@/features/erp/api'
import { MASTER_STATUS_LABEL, labelOf, statusTone } from '@/features/erp/format'
import { usePagedList } from '@/shared/composables/usePagedList'
import { useSubmit } from '@/shared/composables/useSubmit'

const props = defineProps<{ companies: CompanyOption[] }>()

const RATE_TYPE_LABEL: Record<string, string> = {
  SPOT: '即期',
  BUDGET: '预算',
  HISTORICAL: '历史',
}

const companyId = ref<number | undefined>(props.companies[0]?.id)
const filters = reactive<{ currency: string; rateType: string; status: string }>({
  currency: '',
  rateType: '',
  status: '',
})

const { rows, total, page, size, loading, error, load } = usePagedList<CurrencyRateRow>(
  (targetPage, pageSize) =>
    pageCurrencyRates({
      page: targetPage,
      size: pageSize,
      companyId: companyId.value ?? 0,
      currency: filters.currency.trim().toUpperCase() || undefined,
      rateType: filters.rateType || undefined,
      status: filters.status || undefined,
    }),
)

const statusOptions = Object.entries(MASTER_STATUS_LABEL)
const typeOptions = Object.entries(RATE_TYPE_LABEL)

function reload(): void {
  if (companyId.value) {
    void load(1)
  }
}

watch(companyId, reload)

onMounted(reload)

const dialogVisible = ref(false)
const editing = ref<CurrencyRateRow | null>(null)
const form = reactive<{
  currency: string
  rateType: string
  rate: number
  validFrom: string
  source: string
}>({ currency: 'USD', rateType: 'SPOT', rate: 1, validFrom: '', source: '' })

const { submitting: saving, errorMessage: saveError, run: runSave, clearError } = useSubmit()

function today(): string {
  return new Date().toISOString().slice(0, 10)
}

function openCreate(): void {
  if (!companyId.value) {
    ElMessage.warning('请先选择公司')
    return
  }
  editing.value = null
  form.currency = 'USD'
  form.rateType = 'SPOT'
  form.rate = 1
  form.validFrom = today()
  form.source = ''
  clearError()
  dialogVisible.value = true
}

function openEdit(row: CurrencyRateRow): void {
  editing.value = row
  form.currency = row.currency
  form.rateType = row.rateType
  form.rate = Number(row.rate)
  form.validFrom = row.validFrom
  form.source = row.source ?? ''
  clearError()
  dialogVisible.value = true
}

async function submit(): Promise<void> {
  if (!companyId.value) {
    ElMessage.warning('请先选择公司')
    return
  }
  const currency = form.currency.trim().toUpperCase()
  if (!/^[A-Z]{3}$/.test(currency)) {
    ElMessage.warning('币种必须为 3 位字母')
    return
  }
  if (!(form.rate > 0)) {
    ElMessage.warning('汇率必须大于 0')
    return
  }
  if (!form.validFrom) {
    ElMessage.warning('请选择生效日期')
    return
  }
  const current = editing.value
  const ok = await runSave(async () => {
    if (current) {
      await updateCurrencyRate(current.id, {
        rate: form.rate,
        validFrom: form.validFrom,
        source: form.source.trim() || undefined,
        version: current.version,
      })
    } else {
      await createCurrencyRate({
        companyId: companyId.value!,
        currency,
        rateType: form.rateType,
        rate: form.rate,
        validFrom: form.validFrom,
        source: form.source.trim() || undefined,
      })
    }
  })
  if (ok) {
    dialogVisible.value = false
    ElMessage.success(current ? '汇率已保存' : '汇率已创建')
    await load(current ? page.value : 1)
  }
}

async function toggleStatus(row: CurrencyRateRow): Promise<void> {
  const next = row.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE'
  try {
    await changeCurrencyRateStatus(row.id, next, row.version)
    ElMessage.success(next === 'ACTIVE' ? '已启用' : '已停用')
    await load()
  } catch {
    // http 拦截器已提示
  }
}

function formatRate(value: number): string {
  return Number(value)
    .toFixed(10)
    .replace(/\.?0+$/, '')
}
</script>

<template>
  <div>
    <form
      class="list-toolbar"
      @submit.prevent="reload"
    >
      <el-select
        v-model="companyId"
        class="list-toolbar__select"
        placeholder="公司"
      >
        <el-option
          v-for="company in companies"
          :key="company.id"
          :label="company.code + ' · ' + company.name"
          :value="company.id"
        />
      </el-select>
      <el-input
        v-model="filters.currency"
        class="list-toolbar__search"
        placeholder="币种，如 USD"
        maxlength="3"
        clearable
        @keyup.enter="reload"
      />
      <el-select
        v-model="filters.rateType"
        class="list-toolbar__select"
        placeholder="类型"
        clearable
        @change="reload"
      >
        <el-option
          v-for="[value, label] in typeOptions"
          :key="value"
          :label="label"
          :value="value"
        />
      </el-select>
      <el-select
        v-model="filters.status"
        class="list-toolbar__select"
        placeholder="状态"
        clearable
        @change="reload"
      >
        <el-option
          v-for="[value, label] in statusOptions"
          :key="value"
          :label="label"
          :value="value"
        />
      </el-select>
      <el-button
        type="primary"
        @click="reload"
      >
        查询
      </el-button>
      <el-button
        class="toolbar-create"
        type="primary"
        @click="openCreate"
      >
        新建汇率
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
        prop="currency"
        label="币种"
        width="90"
      />
      <el-table-column
        label="类型"
        width="90"
      >
        <template #default="{ row }">
          {{ labelOf(RATE_TYPE_LABEL, row.rateType) }}
        </template>
      </el-table-column>
      <el-table-column
        label="汇率（1 外币 = ? 本位币）"
        align="right"
        min-width="190"
      >
        <template #default="{ row }">
          {{ formatRate(Number(row.rate)) }}
        </template>
      </el-table-column>
      <el-table-column
        prop="validFrom"
        label="生效日"
        width="120"
      />
      <el-table-column
        prop="source"
        label="来源"
        min-width="140"
      />
      <el-table-column
        label="状态"
        width="90"
      >
        <template #default="{ row }">
          <span
            class="status-mark"
            :class="statusTone(row.status)"
          >
            {{ labelOf(MASTER_STATUS_LABEL, row.status) }}
          </span>
        </template>
      </el-table-column>
      <el-table-column
        label="操作"
        width="140"
        align="right"
      >
        <template #default="{ row }">
          <el-button
            link
            @click="openEdit(row as CurrencyRateRow)"
          >
            编辑
          </el-button>
          <el-button
            link
            @click="toggleStatus(row as CurrencyRateRow)"
          >
            {{ row.status === 'ACTIVE' ? '停用' : '启用' }}
          </el-button>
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
    v-model="dialogVisible"
    :title="editing ? '编辑汇率' : '新建汇率'"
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
    <el-form label-width="96px">
      <el-form-item label="币种">
        <el-input
          v-model="form.currency"
          maxlength="3"
          :disabled="Boolean(editing)"
        />
      </el-form-item>
      <el-form-item label="类型">
        <el-select
          v-model="form.rateType"
          :disabled="Boolean(editing)"
        >
          <el-option
            v-for="[value, label] in typeOptions"
            :key="value"
            :label="label"
            :value="value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="汇率">
        <el-input-number
          v-model="form.rate"
          :min="0.0000000001"
          :precision="10"
          :controls="false"
          class="line-number"
        />
      </el-form-item>
      <el-form-item label="生效日">
        <el-date-picker
          v-model="form.validFrom"
          type="date"
          value-format="YYYY-MM-DD"
        />
      </el-form-item>
      <el-form-item label="来源">
        <el-input
          v-model="form.source"
          maxlength="64"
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
