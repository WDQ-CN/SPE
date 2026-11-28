<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'

import {
  changeAccountMappingStatus,
  createAccountMapping,
  pageAccountMappings,
  pageGlAccounts,
  updateAccountMapping,
  type AccountMappingRow,
  type CompanyOption,
  type GlAccountRow,
} from '@/features/erp/api'
import { MASTER_STATUS_LABEL, labelOf, statusTone } from '@/features/erp/format'
import { usePagedList } from '@/shared/composables/usePagedList'
import { useSubmit } from '@/shared/composables/useSubmit'

const props = defineProps<{ companies: CompanyOption[] }>()

const filters = reactive<{ companyId?: number; eventType: string; status: string }>({
  eventType: '',
  status: '',
})
const accounts = ref<GlAccountRow[]>([])
const accountNames = ref(new Map<number, string>())

const { rows, total, page, size, loading, error, load } = usePagedList<AccountMappingRow>(
  (targetPage, pageSize) =>
    pageAccountMappings({
      page: targetPage,
      size: pageSize,
      companyId: filters.companyId,
      eventType: filters.eventType.trim() || undefined,
      status: filters.status || undefined,
    }),
)

const statusOptions = Object.entries(MASTER_STATUS_LABEL)

async function loadAccounts(): Promise<void> {
  if (!filters.companyId) {
    accounts.value = []
    accountNames.value = new Map()
    return
  }
  try {
    const result = await pageGlAccounts({
      page: 1,
      size: 100,
      companyId: filters.companyId,
      status: 'ACTIVE',
    })
    accounts.value = result.list
    accountNames.value = new Map(result.list.map((account) => [account.id, `${account.code} ${account.name}`]))
  } catch {
    accounts.value = []
    accountNames.value = new Map()
  }
}

function accountName(id: number | null): string {
  return id ? accountNames.value.get(id) ?? `#${id}` : '—'
}

onMounted(async () => {
  filters.companyId = props.companies[0]?.id
  await loadAccounts()
  await load(1)
})

async function search(): Promise<void> {
  await loadAccounts()
  await load(1)
}

const dialogVisible = ref(false)
const editing = ref<AccountMappingRow | null>(null)
const form = reactive<{
  eventType: string
  dimension: string
  debitAccountId: number | undefined
  creditAccountId: number | undefined
  taxAccountId: number | undefined
  validFrom: string
}>({
  eventType: '',
  dimension: '',
  debitAccountId: undefined,
  creditAccountId: undefined,
  taxAccountId: undefined,
  validFrom: '',
})

const { submitting: saving, errorMessage: saveError, run: runSave, clearError } = useSubmit()

function openCreate(): void {
  editing.value = null
  form.eventType = ''
  form.dimension = ''
  form.debitAccountId = undefined
  form.creditAccountId = undefined
  form.taxAccountId = undefined
  form.validFrom = new Date().toISOString().slice(0, 10)
  clearError()
  dialogVisible.value = true
}

function openEdit(row: AccountMappingRow): void {
  editing.value = row
  form.eventType = row.eventType
  form.dimension = row.dimension ?? ''
  form.debitAccountId = row.debitAccountId
  form.creditAccountId = row.creditAccountId
  form.taxAccountId = row.taxAccountId ?? undefined
  form.validFrom = row.validFrom
  clearError()
  dialogVisible.value = true
}

async function submit(): Promise<void> {
  if (!filters.companyId) {
    ElMessage.warning('请选择公司')
    return
  }
  if (!form.eventType.trim() || !form.debitAccountId || !form.creditAccountId || !form.validFrom) {
    ElMessage.warning('请填写事件类型、借贷科目与生效日')
    return
  }
  const current = editing.value
  const ok = await runSave(async () => {
    const payload = {
      eventType: form.eventType.trim().toUpperCase(),
      dimension: form.dimension.trim() || null,
      debitAccountId: form.debitAccountId as number,
      creditAccountId: form.creditAccountId as number,
      taxAccountId: form.taxAccountId ?? null,
      validFrom: form.validFrom,
    }
    if (current) {
      await updateAccountMapping(current.id, { ...payload, version: current.version })
    } else {
      await createAccountMapping({ companyId: filters.companyId as number, ...payload })
    }
  })
  if (ok) {
    dialogVisible.value = false
    ElMessage.success(current ? '映射已保存' : '映射已创建')
    await load(current ? page.value : 1)
  }
}

async function toggleStatus(row: AccountMappingRow): Promise<void> {
  const next = row.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE'
  try {
    await changeAccountMappingStatus(row.id, next, row.version)
    ElMessage.success(next === 'ACTIVE' ? '已启用' : '已停用')
    await load()
  } catch {
    // http 拦截器已提示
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
          v-for="company in props.companies"
          :key="company.id"
          :label="`${company.code} · ${company.name}`"
          :value="company.id"
        />
      </el-select>
      <el-input
        v-model="filters.eventType"
        class="list-toolbar__select"
        placeholder="事件类型"
        clearable
        @keyup.enter="search"
      />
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
        新建映射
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
        prop="eventType"
        label="事件类型"
        min-width="180"
      />
      <el-table-column
        prop="dimension"
        label="维度"
        width="120"
      >
        <template #default="{ row }">
          {{ row.dimension || '—' }}
        </template>
      </el-table-column>
      <el-table-column
        label="借方科目"
        min-width="160"
      >
        <template #default="{ row }">
          {{ accountName(row.debitAccountId) }}
        </template>
      </el-table-column>
      <el-table-column
        label="贷方科目"
        min-width="160"
      >
        <template #default="{ row }">
          {{ accountName(row.creditAccountId) }}
        </template>
      </el-table-column>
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
            @click="openEdit(row as AccountMappingRow)"
          >
            编辑
          </el-button>
          <el-button
            link
            @click="toggleStatus(row as AccountMappingRow)"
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
    :title="editing ? '编辑科目映射' : '新建科目映射'"
    width="560px"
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
      <el-form-item label="事件类型">
        <el-input
          v-model="form.eventType"
          placeholder="如 GOODS_RECEIPT / PAYMENT / FX_GAIN_LOSS"
          maxlength="64"
        />
      </el-form-item>
      <el-form-item label="维度">
        <el-input
          v-model="form.dimension"
          maxlength="64"
          placeholder="可留空"
        />
      </el-form-item>
      <el-form-item label="借方科目">
        <el-select
          v-model="form.debitAccountId"
          filterable
          placeholder="选择科目"
        >
          <el-option
            v-for="account in accounts"
            :key="account.id"
            :label="`${account.code} · ${account.name}`"
            :value="account.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="贷方科目">
        <el-select
          v-model="form.creditAccountId"
          filterable
          placeholder="选择科目"
        >
          <el-option
            v-for="account in accounts"
            :key="account.id"
            :label="`${account.code} · ${account.name}`"
            :value="account.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="税科目">
        <el-select
          v-model="form.taxAccountId"
          filterable
          clearable
          placeholder="可留空"
        >
          <el-option
            v-for="account in accounts"
            :key="account.id"
            :label="`${account.code} · ${account.name}`"
            :value="account.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="生效日">
        <el-date-picker
          v-model="form.validFrom"
          type="date"
          value-format="YYYY-MM-DD"
          class="line-number"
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
.toolbar-create {
  margin-left: auto;
}

.line-number {
  width: 100%;
}
</style>
