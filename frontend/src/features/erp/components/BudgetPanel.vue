<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import 'element-plus/es/components/message-box/style/css'

import {
  closeBudget,
  createBudget,
  listBudgets,
  pagePlants,
  updateBudget,
  type BudgetRow,
  type CompanyOption,
  type PlantRecord,
} from '@/features/erp/api'
import { formatAmount } from '@/features/erp/format'
import { usePagedList } from '@/shared/composables/usePagedList'
import { useSubmit } from '@/shared/composables/useSubmit'
import { BizError } from '@/shared/error-code'

const props = defineProps<{ companies: CompanyOption[] }>()

const now = new Date()
const filters = reactive<{
  companyId?: number
  plantId?: number
  year: number
  month: number
}>({
  year: now.getFullYear(),
  month: now.getMonth() + 1,
})

const plants = ref<PlantRecord[]>([])
const dialogPlants = ref<PlantRecord[]>([])
const yearOptions = [filters.year - 1, filters.year, filters.year + 1]
const monthOptions = Array.from({ length: 12 }, (_, index) => index + 1)

const { rows, total, page, size, loading, error, load } = usePagedList<BudgetRow>(
  (targetPage, pageSize) =>
    listBudgets({
      page: targetPage,
      size: pageSize,
      companyId: filters.companyId,
      plantId: filters.plantId,
      year: filters.year,
      month: filters.month,
    }),
)

onMounted(() => {
  filters.companyId = props.companies[0]?.id
  void loadPlants()
  void load(1)
})

async function loadPlants(): Promise<void> {
  if (!filters.companyId) {
    plants.value = []
    return
  }
  try {
    const result = await pagePlants({ page: 1, size: 100, companyId: filters.companyId })
    plants.value = result.list
  } catch {
    plants.value = []
  }
}

function companyChanged(): void {
  filters.plantId = undefined
  void loadPlants()
  void load(1)
}

async function loadDialogPlants(companyId: number | undefined): Promise<void> {
  if (!companyId) {
    dialogPlants.value = []
    return
  }
  try {
    const result = await pagePlants({ page: 1, size: 100, companyId })
    dialogPlants.value = result.list
  } catch {
    dialogPlants.value = []
  }
}

function dialogCompanyChanged(): void {
  form.plantId = undefined
  void loadDialogPlants(form.companyId)
}

function search(): void {
  void load(1)
}

function plantLabel(plantId: number): string {
  if (!plantId) {
    return '公司级'
  }
  const plant = plants.value.find((item) => item.id === plantId)
  return plant ? `${plant.code} · ${plant.name}` : `工厂#${plantId}`
}

function periodLabel(row: { fiscalYear: number; fiscalMonth: number }): string {
  return `${row.fiscalYear}-${String(row.fiscalMonth).padStart(2, '0')}`
}

const dialogVisible = ref(false)
const form = reactive<{
  companyId: number | undefined
  plantId: number | undefined
  year: number
  month: number
  amount: number
}>({
  companyId: undefined,
  plantId: undefined,
  year: filters.year,
  month: filters.month,
  amount: 0,
})

const { submitting: saving, errorMessage: saveError, run: runSave, clearError } = useSubmit()

function openCreate(): void {
  form.companyId = filters.companyId ?? props.companies[0]?.id
  form.plantId = filters.plantId
  form.year = filters.year
  form.month = filters.month
  form.amount = 0
  void loadDialogPlants(form.companyId)
  clearError()
  dialogVisible.value = true
}

async function submit(): Promise<void> {
  if (!form.companyId) {
    ElMessage.warning('请选择公司')
    return
  }
  const ok = await runSave(async () => {
    await createBudget({
      companyId: form.companyId as number,
      plantId: form.plantId || undefined,
      fiscalYear: form.year,
      fiscalMonth: form.month,
      amount: form.amount,
    })
  })
  if (ok) {
    dialogVisible.value = false
    ElMessage.success('预算已创建')
    filters.year = form.year
    filters.month = form.month
    await load(1)
  }
}

async function adjust(row: BudgetRow): Promise<void> {
  try {
    const { value } = await ElMessageBox.prompt(
      `当前预算 ${formatAmount(row.budgetAmount)}，已占用 ${formatAmount(row.committedAmount)}`,
      '调整预算',
      {
        inputValue: String(row.budgetAmount),
        inputPattern: /^\d+(\.\d{1,4})?$/,
        inputErrorMessage: '请输入不小于 0 的金额（最多 4 位小数）',
      },
    )
    await updateBudget(row.id, Number(value), row.version)
    ElMessage.success('预算已调整')
    await load()
  } catch (caught) {
    if (caught instanceof BizError) {
      ElMessage.error(caught.message)
    }
  }
}

async function close(row: BudgetRow): Promise<void> {
  const confirmed = await ElMessageBox.confirm(
    `确定关闭 ${periodLabel(row)} · ${plantLabel(row.plantId)} 的预算吗？关闭后新订单不再占用。`,
    '关闭预算',
    { type: 'warning' },
  ).catch(() => false)
  if (confirmed === false) {
    return
  }
  try {
    await closeBudget(row.id, row.version)
    ElMessage.success('预算已关闭')
    await load()
  } catch (caught) {
    if (caught instanceof BizError) {
      ElMessage.error(caught.message)
    }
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
        v-model="filters.companyId"
        class="list-toolbar__select"
        placeholder="公司"
        @change="companyChanged"
      >
        <el-option
          v-for="company in props.companies"
          :key="company.id"
          :label="`${company.code} · ${company.name}`"
          :value="company.id"
        />
      </el-select>
      <el-select
        v-model="filters.plantId"
        class="list-toolbar__select"
        placeholder="全部工厂"
        clearable
        @change="search"
      >
        <el-option
          v-for="plant in plants"
          :key="plant.id"
          :label="`${plant.code} · ${plant.name}`"
          :value="plant.id"
        />
      </el-select>
      <el-select
        v-model="filters.year"
        class="list-toolbar__select"
        @change="search"
      >
        <el-option
          v-for="year in yearOptions"
          :key="year"
          :label="`${year} 年`"
          :value="year"
        />
      </el-select>
      <el-select
        v-model="filters.month"
        class="list-toolbar__select"
        @change="search"
      >
        <el-option
          v-for="month in monthOptions"
          :key="month"
          :label="`${month} 月`"
          :value="month"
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
        :disabled="!filters.companyId"
        @click="openCreate"
      >
        新建预算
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
        label="期间"
        width="100"
      >
        <template #default="{ row }">
          {{ periodLabel(row as BudgetRow) }}
        </template>
      </el-table-column>
      <el-table-column
        label="工厂"
        min-width="160"
      >
        <template #default="{ row }">
          {{ plantLabel(row.plantId) }}
        </template>
      </el-table-column>
      <el-table-column
        label="预算"
        align="right"
        width="130"
      >
        <template #default="{ row }">
          {{ formatAmount(row.budgetAmount) }}
        </template>
      </el-table-column>
      <el-table-column
        label="占用"
        align="right"
        width="130"
      >
        <template #default="{ row }">
          {{ formatAmount(row.committedAmount) }}
        </template>
      </el-table-column>
      <el-table-column
        label="可用"
        align="right"
        width="130"
      >
        <template #default="{ row }">
          {{ formatAmount(row.availableAmount) }}
        </template>
      </el-table-column>
      <el-table-column
        label="状态"
        width="100"
      >
        <template #default="{ row }">
          <el-tag :type="row.status === 'ACTIVE' ? 'success' : 'info'">
            {{ row.status === 'ACTIVE' ? '启用' : '已关闭' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column
        label="操作"
        width="160"
        fixed="right"
      >
        <template #default="{ row }">
          <el-button
            v-if="row.status === 'ACTIVE'"
            link
            type="primary"
            @click="adjust(row as BudgetRow)"
          >
            调整
          </el-button>
          <el-button
            v-if="row.status === 'ACTIVE'"
            link
            type="danger"
            @click="close(row as BudgetRow)"
          >
            关闭
          </el-button>
        </template>
      </el-table-column>
    </el-table>
    <p
      v-if="!loading && total === 0 && !error"
      class="report-total"
    >
      当前期间暂无预算；创建后 PR 提交会校验公司级可用额，PO 审批会占用公司/工厂预算。
    </p>

    <el-dialog
      v-model="dialogVisible"
      title="新建预算"
      width="460px"
    >
      <el-form label-width="90px">
        <el-form-item label="公司">
          <el-select
            v-model="form.companyId"
            class="list-toolbar__select"
            placeholder="公司"
            @change="dialogCompanyChanged"
          >
            <el-option
              v-for="company in props.companies"
              :key="company.id"
              :label="`${company.code} · ${company.name}`"
              :value="company.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="工厂">
          <el-select
            v-model="form.plantId"
            class="list-toolbar__select"
            placeholder="公司级（留空）"
            clearable
          >
            <el-option
              v-for="plant in dialogPlants"
              :key="plant.id"
              :label="`${plant.code} · ${plant.name}`"
              :value="plant.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="期间">
          <el-select
            v-model="form.year"
            class="list-toolbar__select"
          >
            <el-option
              v-for="year in yearOptions"
              :key="year"
              :label="`${year} 年`"
              :value="year"
            />
          </el-select>
          <el-select
            v-model="form.month"
            class="list-toolbar__select"
          >
            <el-option
              v-for="month in monthOptions"
              :key="month"
              :label="`${month} 月`"
              :value="month"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="金额">
          <el-input-number
            v-model="form.amount"
            :min="0"
            :precision="2"
            :step="1000"
          />
        </el-form-item>
      </el-form>
      <el-alert
        v-if="saveError"
        type="error"
        :title="saveError"
        :closable="false"
        show-icon
      />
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

    <el-pagination
      v-model:current-page="page"
      v-model:page-size="size"
      :total="total"
      layout="total, prev, pager, next"
      class="pager"
      @current-change="load"
    />
  </div>
</template>
