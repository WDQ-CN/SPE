<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'

import {
  changeGlAccountStatus,
  createGlAccount,
  pageGlAccounts,
  updateGlAccount,
  type CompanyOption,
  type GlAccountRow,
} from '@/features/erp/api'
import {
  ACCOUNT_TYPE_LABEL,
  MASTER_STATUS_LABEL,
  NORMAL_BALANCE_LABEL,
  labelOf,
  statusTone,
} from '@/features/erp/format'
import { usePagedList } from '@/shared/composables/usePagedList'
import { useSubmit } from '@/shared/composables/useSubmit'

const props = defineProps<{ companies: CompanyOption[] }>()

const filters = reactive<{ companyId?: number; keyword: string; status: string }>({
  keyword: '',
  status: '',
})

const { rows, total, page, size, loading, error, load } = usePagedList<GlAccountRow>(
  (targetPage, pageSize) =>
    pageGlAccounts({
      page: targetPage,
      size: pageSize,
      companyId: filters.companyId,
      keyword: filters.keyword.trim() || undefined,
      status: filters.status || undefined,
    }),
)

const statusOptions = Object.entries(MASTER_STATUS_LABEL)
const typeOptions = Object.entries(ACCOUNT_TYPE_LABEL)
const balanceOptions = Object.entries(NORMAL_BALANCE_LABEL)

onMounted(() => {
  filters.companyId = props.companies[0]?.id
  void load(1)
})

function search(): void {
  void load(1)
}

const dialogVisible = ref(false)
const editing = ref<GlAccountRow | null>(null)
const form = reactive<{
  companyId: number | undefined
  code: string
  name: string
  accountType: string
  normalBalance: string
  requiresCostCenter: boolean
}>({
  companyId: undefined,
  code: '',
  name: '',
  accountType: 'ASSET',
  normalBalance: 'DEBIT',
  requiresCostCenter: false,
})

const { submitting: saving, errorMessage: saveError, run: runSave, clearError } = useSubmit()

function openCreate(): void {
  editing.value = null
  form.companyId = filters.companyId ?? props.companies[0]?.id
  form.code = ''
  form.name = ''
  form.accountType = 'ASSET'
  form.normalBalance = 'DEBIT'
  form.requiresCostCenter = false
  clearError()
  dialogVisible.value = true
}

function openEdit(row: GlAccountRow): void {
  editing.value = row
  form.companyId = row.companyId
  form.code = row.code
  form.name = row.name
  form.accountType = row.accountType
  form.normalBalance = row.normalBalance
  form.requiresCostCenter = row.requiresCostCenter
  clearError()
  dialogVisible.value = true
}

async function submit(): Promise<void> {
  if (!form.companyId || !form.code.trim() || !form.name.trim()) {
    ElMessage.warning('请填写公司与科目编码/名称')
    return
  }
  const current = editing.value
  const ok = await runSave(async () => {
    if (current) {
      await updateGlAccount(current.id, {
        code: form.code.trim(),
        name: form.name.trim(),
        accountType: form.accountType,
        normalBalance: form.normalBalance,
        requiresCostCenter: form.requiresCostCenter,
        version: current.version,
      })
    } else {
      await createGlAccount({
        companyId: form.companyId as number,
        code: form.code.trim(),
        name: form.name.trim(),
        accountType: form.accountType,
        normalBalance: form.normalBalance,
        requiresCostCenter: form.requiresCostCenter,
      })
    }
  })
  if (ok) {
    dialogVisible.value = false
    ElMessage.success(current ? '科目已保存' : '科目已创建')
    await load(current ? page.value : 1)
  }
}

async function toggleStatus(row: GlAccountRow): Promise<void> {
  const next = row.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE'
  try {
    await changeGlAccountStatus(row.id, next, row.version)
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
        clearable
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
        v-model="filters.keyword"
        class="list-toolbar__search"
        placeholder="编码或名称"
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
        新建科目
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
        prop="code"
        label="编码"
        min-width="130"
      />
      <el-table-column
        prop="name"
        label="名称"
        min-width="200"
      />
      <el-table-column
        label="类型"
        width="100"
      >
        <template #default="{ row }">
          {{ labelOf(ACCOUNT_TYPE_LABEL, row.accountType) }}
        </template>
      </el-table-column>
      <el-table-column
        label="余额方向"
        width="100"
      >
        <template #default="{ row }">
          {{ labelOf(NORMAL_BALANCE_LABEL, row.normalBalance) }}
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
            @click="openEdit(row as GlAccountRow)"
          >
            编辑
          </el-button>
          <el-button
            link
            @click="toggleStatus(row as GlAccountRow)"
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
    :title="editing ? '编辑会计科目' : '新建会计科目'"
    width="540px"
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
          :disabled="Boolean(editing)"
        >
          <el-option
            v-for="company in props.companies"
            :key="company.id"
            :label="`${company.code} · ${company.name}`"
            :value="company.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="编码">
        <el-input
          v-model="form.code"
          maxlength="32"
        />
      </el-form-item>
      <el-form-item label="名称">
        <el-input
          v-model="form.name"
          maxlength="128"
        />
      </el-form-item>
      <el-form-item label="科目类型">
        <el-select v-model="form.accountType">
          <el-option
            v-for="[value, label] in typeOptions"
            :key="value"
            :label="label"
            :value="value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="余额方向">
        <el-select v-model="form.normalBalance">
          <el-option
            v-for="[value, label] in balanceOptions"
            :key="value"
            :label="label"
            :value="value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="成本中心">
        <el-switch v-model="form.requiresCostCenter" />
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
</style>
