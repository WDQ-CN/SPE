<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'

import {
  changeTaxCodeStatus,
  createTaxCode,
  pageTaxCodes,
  updateTaxCode,
  type TaxCodeRow,
} from '@/features/erp/api'
import { MASTER_STATUS_LABEL, TAX_TYPE_LABEL, labelOf, statusTone } from '@/features/erp/format'
import { usePagedList } from '@/shared/composables/usePagedList'
import { useSubmit } from '@/shared/composables/useSubmit'

const filters = reactive<{ keyword: string; status: string }>({ keyword: '', status: '' })

const { rows, total, page, size, loading, error, load } = usePagedList<TaxCodeRow>(
  (targetPage, pageSize) =>
    pageTaxCodes({
      page: targetPage,
      size: pageSize,
      keyword: filters.keyword.trim() || undefined,
      status: filters.status || undefined,
    }),
)

const statusOptions = Object.entries(MASTER_STATUS_LABEL)
const typeOptions = Object.entries(TAX_TYPE_LABEL)

onMounted(() => void load(1))

function search(): void {
  void load(1)
}

const dialogVisible = ref(false)
const editing = ref<TaxCodeRow | null>(null)
const form = reactive<{
  code: string
  country: string
  rate: number
  taxType: string
  effectiveFrom: string
}>({ code: '', country: 'CN', rate: 0.13, taxType: 'OUTPUT', effectiveFrom: '' })

const { submitting: saving, errorMessage: saveError, run: runSave, clearError } = useSubmit()

function openCreate(): void {
  editing.value = null
  form.code = ''
  form.country = 'CN'
  form.rate = 0.13
  form.taxType = 'OUTPUT'
  form.effectiveFrom = new Date().toISOString().slice(0, 10)
  clearError()
  dialogVisible.value = true
}

function openEdit(row: TaxCodeRow): void {
  editing.value = row
  form.code = row.code
  form.country = row.country
  form.rate = Number(row.rate)
  form.taxType = row.taxType
  form.effectiveFrom = row.effectiveFrom
  clearError()
  dialogVisible.value = true
}

async function submit(): Promise<void> {
  if (!form.code.trim() || !form.country.trim() || !form.effectiveFrom) {
    ElMessage.warning('请填写编码、国家与生效日')
    return
  }
  if (form.rate < 0 || form.rate > 1) {
    ElMessage.warning('税率必须在 0~1 之间')
    return
  }
  const current = editing.value
  const ok = await runSave(async () => {
    const payload = {
      code: form.code.trim(),
      country: form.country.trim().toUpperCase(),
      rate: form.rate,
      taxType: form.taxType,
      effectiveFrom: form.effectiveFrom,
    }
    if (current) {
      await updateTaxCode(current.id, { ...payload, version: current.version })
    } else {
      await createTaxCode(payload)
    }
  })
  if (ok) {
    dialogVisible.value = false
    ElMessage.success(current ? '税码已保存' : '税码已创建')
    await load(current ? page.value : 1)
  }
}

async function toggleStatus(row: TaxCodeRow): Promise<void> {
  const next = row.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE'
  try {
    await changeTaxCodeStatus(row.id, next, row.version)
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
      <el-input
        v-model="filters.keyword"
        class="list-toolbar__search"
        placeholder="编码"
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
        新建税码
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
        min-width="140"
      />
      <el-table-column
        prop="country"
        label="国家"
        width="90"
      />
      <el-table-column
        label="税率"
        align="right"
        width="110"
      >
        <template #default="{ row }">
          {{ (Number(row.rate) * 100).toFixed(2) }}%
        </template>
      </el-table-column>
      <el-table-column
        label="方向"
        width="100"
      >
        <template #default="{ row }">
          {{ labelOf(TAX_TYPE_LABEL, row.taxType) }}
        </template>
      </el-table-column>
      <el-table-column
        prop="effectiveFrom"
        label="生效日"
        width="120"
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
            @click="openEdit(row as TaxCodeRow)"
          >
            编辑
          </el-button>
          <el-button
            link
            @click="toggleStatus(row as TaxCodeRow)"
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
    :title="editing ? '编辑税码' : '新建税码'"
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
    <el-form label-width="84px">
      <el-form-item label="编码">
        <el-input
          v-model="form.code"
          maxlength="32"
        />
      </el-form-item>
      <el-form-item label="国家">
        <el-input
          v-model="form.country"
          maxlength="2"
        />
      </el-form-item>
      <el-form-item label="税率">
        <el-input-number
          v-model="form.rate"
          :min="0"
          :max="1"
          :step="0.01"
          :precision="4"
          :controls="false"
          class="line-number"
        />
      </el-form-item>
      <el-form-item label="方向">
        <el-select v-model="form.taxType">
          <el-option
            v-for="[value, label] in typeOptions"
            :key="value"
            :label="label"
            :value="value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="生效日">
        <el-date-picker
          v-model="form.effectiveFrom"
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
