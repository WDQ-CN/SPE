<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import 'element-plus/es/components/message-box/style/css'

import {
  approveExpenseClaim,
  cancelExpenseClaim,
  createExpenseClaim,
  listExpenseClaims,
  pagePlants,
  rejectExpenseClaim,
  submitExpenseClaim,
  type CompanyOption,
  type ExpenseClaimRow,
  type PlantRecord,
} from '@/features/erp/api'
import {
  EXPENSE_CATEGORY_LABEL,
  EXPENSE_CLAIM_STATUS_LABEL,
  formatAmount,
  labelOf,
} from '@/features/erp/format'
import { BizError } from '@/shared/error-code'
import { usePagedList } from '@/shared/composables/usePagedList'
import { useSubmit } from '@/shared/composables/useSubmit'

const props = defineProps<{ companies: CompanyOption[] }>()

const filters = reactive<{ companyId?: number; status: string; keyword: string }>({
  status: '',
  keyword: '',
})

const { rows, total, page, size, loading, error, load } = usePagedList<ExpenseClaimRow>(
  (targetPage, pageSize) =>
    listExpenseClaims({
      page: targetPage,
      size: pageSize,
      companyId: filters.companyId,
      status: filters.status || undefined,
      keyword: filters.keyword.trim() || undefined,
    }),
)

const statusOptions = Object.entries(EXPENSE_CLAIM_STATUS_LABEL)
const categoryOptions = Object.entries(EXPENSE_CATEGORY_LABEL)

onMounted(() => {
  filters.companyId = props.companies[0]?.id
  void load(1)
})

function search(): void {
  void load(1)
}

function statusTagType(status: string): 'success' | 'warning' | 'danger' | 'info' {
  if (status === 'APPROVED') {
    return 'success'
  }
  if (status === 'SUBMITTED') {
    return 'warning'
  }
  if (status === 'REJECTED') {
    return 'danger'
  }
  return 'info'
}

const plants = ref<PlantRecord[]>([])
const dialogVisible = ref(false)
const form = reactive<{
  companyId: number | undefined
  plantId: number | undefined
  category: string
  amount: number
  currency: string
  expenseDate: string
  description: string
}>({
  companyId: undefined,
  plantId: undefined,
  category: 'TRAVEL',
  amount: 0,
  currency: 'CNY',
  expenseDate: new Date().toISOString().slice(0, 10),
  description: '',
})

const company = computed(() =>
  props.companies.find((item) => item.id === form.companyId),
)

const { submitting: saving, errorMessage: saveError, run: runSave, clearError } = useSubmit()

async function loadPlants(companyId: number | undefined): Promise<void> {
  if (!companyId) {
    plants.value = []
    return
  }
  try {
    const result = await pagePlants({ page: 1, size: 100, companyId })
    plants.value = result.list
  } catch {
    plants.value = []
  }
}

function openCreate(): void {
  form.companyId = filters.companyId ?? props.companies[0]?.id
  form.plantId = undefined
  form.category = 'TRAVEL'
  form.amount = 0
  form.currency = company.value?.baseCurrency ?? 'CNY'
  form.expenseDate = new Date().toISOString().slice(0, 10)
  form.description = ''
  void loadPlants(form.companyId)
  clearError()
  dialogVisible.value = true
}

function companyChanged(): void {
  form.plantId = undefined
  form.currency = company.value?.baseCurrency ?? 'CNY'
  void loadPlants(form.companyId)
}

async function submitCreate(): Promise<void> {
  if (!form.companyId || form.amount <= 0) {
    ElMessage.warning('请选择公司并填写大于 0 的金额')
    return
  }
  const ok = await runSave(async () => {
    await createExpenseClaim({
      companyId: form.companyId as number,
      plantId: form.plantId || undefined,
      category: form.category,
      amount: form.amount,
      currency: form.currency,
      expenseDate: form.expenseDate,
      description: form.description.trim() || undefined,
    })
  })
  if (ok) {
    dialogVisible.value = false
    ElMessage.success('报销单已创建')
    await load(1)
  }
}

async function submitRow(row: ExpenseClaimRow): Promise<void> {
  const confirmed = await ElMessageBox.confirm(`确定提交报销单「${row.claimNo}」吗？`, '提交', {
    type: 'warning',
  }).catch(() => false)
  if (confirmed === false) {
    return
  }
  try {
    await submitExpenseClaim(row.id, row.version)
    ElMessage.success('已提交')
    await load()
  } catch (caught) {
    if (caught instanceof BizError) {
      ElMessage.error(caught.message)
    }
  }
}

async function approve(row: ExpenseClaimRow): Promise<void> {
  const confirmed = await ElMessageBox.confirm(
    `确定通过报销单「${row.claimNo}」吗？通过后将立即生成费用凭证。`,
    '审批',
    { type: 'warning' },
  ).catch(() => false)
  if (confirmed === false) {
    return
  }
  try {
    await approveExpenseClaim(row.id, row.version)
    ElMessage.success('已审批通过')
    await load()
  } catch (caught) {
    if (caught instanceof BizError) {
      ElMessage.error(caught.message)
    }
  }
}

async function reject(row: ExpenseClaimRow): Promise<void> {
  try {
    const { value } = await ElMessageBox.prompt('请输入驳回原因', '驳回报销单', {
      inputType: 'textarea',
      inputValidator: (input) => (input?.trim() ? true : '驳回原因不能为空'),
    })
    await rejectExpenseClaim(row.id, value.trim(), row.version)
    ElMessage.success('已驳回')
    await load()
  } catch (caught) {
    if (caught instanceof BizError) {
      ElMessage.error(caught.message)
    }
  }
}

async function cancel(row: ExpenseClaimRow): Promise<void> {
  const confirmed = await ElMessageBox.confirm(`确定取消报销单「${row.claimNo}」吗？`, '取消', {
    type: 'warning',
  }).catch(() => false)
  if (confirmed === false) {
    return
  }
  try {
    await cancelExpenseClaim(row.id, row.version)
    ElMessage.success('已取消')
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
        @change="search"
      >
        <el-option
          v-for="item in props.companies"
          :key="item.id"
          :label="`${item.code} · ${item.name}`"
          :value="item.id"
        />
      </el-select>
      <el-select
        v-model="filters.status"
        class="list-toolbar__select"
        placeholder="状态"
        clearable
        @change="search"
      >
        <el-option
          v-for="[value, label] in statusOptions"
          :key="value"
          :label="label"
          :value="value"
        />
      </el-select>
      <el-input
        v-model="filters.keyword"
        class="list-toolbar__search"
        placeholder="单号或说明"
        clearable
        @keyup.enter="search"
      />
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
        新建报销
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
        label="单号"
        min-width="180"
      >
        <template #default="{ row }">
          <span class="mono">{{ (row as ExpenseClaimRow).claimNo }}</span>
        </template>
      </el-table-column>
      <el-table-column
        label="报销人"
        width="120"
      >
        <template #default="{ row }">
          {{ (row as ExpenseClaimRow).claimantName || (row as ExpenseClaimRow).claimantId }}
        </template>
      </el-table-column>
      <el-table-column
        label="类别"
        width="100"
      >
        <template #default="{ row }">
          {{ labelOf(EXPENSE_CATEGORY_LABEL, (row as ExpenseClaimRow).category) }}
        </template>
      </el-table-column>
      <el-table-column
        label="发生日"
        width="120"
      >
        <template #default="{ row }">
          {{ (row as ExpenseClaimRow).expenseDate }}
        </template>
      </el-table-column>
      <el-table-column
        label="金额"
        align="right"
        width="130"
      >
        <template #default="{ row }">
          {{ formatAmount((row as ExpenseClaimRow).amount) }}
          {{ (row as ExpenseClaimRow).currency }}
        </template>
      </el-table-column>
      <el-table-column
        label="状态"
        width="100"
      >
        <template #default="{ row }">
          <el-tag :type="statusTagType((row as ExpenseClaimRow).status)">
            {{ labelOf(EXPENSE_CLAIM_STATUS_LABEL, (row as ExpenseClaimRow).status) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column
        label="操作"
        width="220"
        align="right"
      >
        <template #default="{ row }">
          <el-button
            v-if="(row as ExpenseClaimRow).status === 'DRAFT'"
            link
            type="primary"
            @click="submitRow(row as ExpenseClaimRow)"
          >
            提交
          </el-button>
          <el-button
            v-if="(row as ExpenseClaimRow).status === 'SUBMITTED'"
            link
            type="primary"
            @click="approve(row as ExpenseClaimRow)"
          >
            审批
          </el-button>
          <el-button
            v-if="(row as ExpenseClaimRow).status === 'SUBMITTED'"
            link
            type="danger"
            @click="reject(row as ExpenseClaimRow)"
          >
            驳回
          </el-button>
          <el-button
            v-if="
              (row as ExpenseClaimRow).status === 'DRAFT' ||
                (row as ExpenseClaimRow).status === 'SUBMITTED'
            "
            link
            @click="cancel(row as ExpenseClaimRow)"
          >
            取消
          </el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination
      v-model:current-page="page"
      v-model:page-size="size"
      :total="total"
      layout="total, prev, pager, next"
      class="pager"
      @current-change="load"
    />

    <el-dialog
      v-model="dialogVisible"
      title="新建费用报销"
      width="480px"
    >
      <el-form label-width="90px">
        <el-form-item label="公司">
          <el-select
            v-model="form.companyId"
            class="list-toolbar__select"
            placeholder="公司"
            @change="companyChanged"
          >
            <el-option
              v-for="item in props.companies"
              :key="item.id"
              :label="`${item.code} · ${item.name}`"
              :value="item.id"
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
              v-for="plant in plants"
              :key="plant.id"
              :label="`${plant.code} · ${plant.name}`"
              :value="plant.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="类别">
          <el-select
            v-model="form.category"
            class="list-toolbar__select"
          >
            <el-option
              v-for="[value, label] in categoryOptions"
              :key="value"
              :label="label"
              :value="value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="金额">
          <el-input-number
            v-model="form.amount"
            :min="0.01"
            :precision="2"
            :step="100"
          />
          <span class="muted">{{ form.currency }}</span>
        </el-form-item>
        <el-form-item label="发生日">
          <el-date-picker
            v-model="form.expenseDate"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="费用发生日"
          />
        </el-form-item>
        <el-form-item label="说明">
          <el-input
            v-model="form.description"
            type="textarea"
            maxlength="255"
            show-word-limit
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
          @click="submitCreate"
        >
          保存
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>
