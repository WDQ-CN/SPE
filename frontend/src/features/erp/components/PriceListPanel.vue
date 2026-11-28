<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'

import {
  addPriceLine,
  changePriceListStatus,
  createPriceList,
  listItems,
  listPriceLines,
  pagePriceLists,
  removePriceLine,
  updatePriceList,
  type ItemOption,
  type PriceLineRow,
  type PriceListRow,
} from '@/features/erp/api'
import {
  MASTER_STATUS_LABEL,
  PRICE_LIST_TYPE_LABEL,
  formatAmount,
  formatQty,
  labelOf,
  statusTone,
} from '@/features/erp/format'
import { usePagedList } from '@/shared/composables/usePagedList'
import { useSubmit } from '@/shared/composables/useSubmit'

const filters = reactive<{ keyword: string; status: string }>({ keyword: '', status: '' })
const items = ref<ItemOption[]>([])
const itemNames = computed(() => new Map(items.value.map((item) => [item.id, item.name])))

function itemName(id: number): string {
  return itemNames.value.get(id) ?? `#${id}`
}

const { rows, total, page, size, loading, error, load } = usePagedList<PriceListRow>(
  (targetPage, pageSize) =>
    pagePriceLists({
      page: targetPage,
      size: pageSize,
      keyword: filters.keyword.trim() || undefined,
      status: filters.status || undefined,
    }),
)

const statusOptions = Object.entries(MASTER_STATUS_LABEL)
const typeOptions = Object.entries(PRICE_LIST_TYPE_LABEL)

onMounted(async () => {
  items.value = await listItems().catch(() => [])
  await load(1)
})

function search(): void {
  void load(1)
}

const dialogVisible = ref(false)
const editing = ref<PriceListRow | null>(null)
const form = reactive<{
  code: string
  listType: string
  currency: string
  validFrom: string
  validTo: string
}>({ code: '', listType: 'PURCHASE', currency: 'CNY', validFrom: '', validTo: '' })

const { submitting: saving, errorMessage: saveError, run: runSave, clearError } = useSubmit()

function openCreate(): void {
  editing.value = null
  form.code = ''
  form.listType = 'PURCHASE'
  form.currency = 'CNY'
  form.validFrom = new Date().toISOString().slice(0, 10)
  form.validTo = ''
  clearError()
  dialogVisible.value = true
}

function openEdit(row: PriceListRow): void {
  editing.value = row
  form.code = row.code
  form.listType = row.listType
  form.currency = row.currency
  form.validFrom = row.validFrom
  form.validTo = row.validTo ?? ''
  clearError()
  dialogVisible.value = true
}

async function submit(): Promise<void> {
  if (!form.code.trim() || !form.validFrom) {
    ElMessage.warning('请填写编码与生效日')
    return
  }
  const current = editing.value
  const ok = await runSave(async () => {
    if (current) {
      await updatePriceList(current.id, {
        code: form.code.trim(),
        currency: form.currency.trim().toUpperCase(),
        validFrom: form.validFrom,
        validTo: form.validTo || null,
        version: current.version,
      })
    } else {
      await createPriceList({
        code: form.code.trim(),
        listType: form.listType,
        currency: form.currency.trim().toUpperCase(),
        validFrom: form.validFrom,
        validTo: form.validTo || null,
      })
    }
  })
  if (ok) {
    dialogVisible.value = false
    ElMessage.success(current ? '价格表已保存' : '价格表已创建')
    await load(current ? page.value : 1)
  }
}

async function toggleStatus(row: PriceListRow): Promise<void> {
  const next = row.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE'
  try {
    await changePriceListStatus(row.id, next, row.version)
    ElMessage.success(next === 'ACTIVE' ? '已启用' : '已停用')
    await load()
  } catch {
    // http 拦截器已提示
  }
}

// ---- 价格行 ----

const linesVisible = ref(false)
const linesLoading = ref(false)
const lines = ref<PriceLineRow[]>([])
const linesList = ref<PriceListRow | null>(null)
const lineForm = reactive<{
  itemId: number | undefined
  uom: string
  minQty: number
  price: number
  taxIncluded: boolean
  validFrom: string
  validTo: string
}>({ itemId: undefined, uom: '', minQty: 0, price: 0, taxIncluded: false, validFrom: '', validTo: '' })
const lineSaving = ref(false)
const lineError = ref('')

async function openLines(row: PriceListRow): Promise<void> {
  linesList.value = row
  linesVisible.value = true
  linesLoading.value = true
  lineForm.itemId = undefined
  lineForm.uom = ''
  lineForm.minQty = 0
  lineForm.price = 0
  lineForm.taxIncluded = false
  lineForm.validFrom = row.validFrom
  lineForm.validTo = row.validTo ?? ''
  lineError.value = ''
  try {
    lines.value = await listPriceLines(row.id)
  } catch {
    lines.value = []
  } finally {
    linesLoading.value = false
  }
}

function onItemChange(): void {
  const item = items.value.find((option) => option.id === lineForm.itemId)
  if (item) {
    lineForm.uom = item.baseUom
  }
}

async function addLine(): Promise<void> {
  if (!linesList.value || !lineForm.itemId || !lineForm.uom.trim() || !lineForm.validFrom) {
    ElMessage.warning('请填写物料、单位与生效日')
    return
  }
  lineSaving.value = true
  lineError.value = ''
  try {
    await addPriceLine(linesList.value.id, {
      itemId: lineForm.itemId,
      uom: lineForm.uom.trim(),
      minQty: lineForm.minQty,
      price: lineForm.price,
      taxIncluded: lineForm.taxIncluded,
      validFrom: lineForm.validFrom,
      validTo: lineForm.validTo || null,
    })
    lines.value = await listPriceLines(linesList.value.id)
    lineForm.itemId = undefined
    lineForm.price = 0
    lineForm.minQty = 0
    ElMessage.success('价格行已新增')
  } catch (caught) {
    lineError.value = caught instanceof Error ? caught.message : '新增失败'
  } finally {
    lineSaving.value = false
  }
}

async function removeLine(line: PriceLineRow): Promise<void> {
  if (!linesList.value) {
    return
  }
  try {
    await removePriceLine(linesList.value.id, line.id)
    lines.value = await listPriceLines(linesList.value.id)
    ElMessage.success('价格行已删除')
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
        新建价格表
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
        min-width="160"
      />
      <el-table-column
        label="类型"
        width="120"
      >
        <template #default="{ row }">
          {{ labelOf(PRICE_LIST_TYPE_LABEL, row.listType) }}
        </template>
      </el-table-column>
      <el-table-column
        prop="currency"
        label="币种"
        width="90"
      />
      <el-table-column
        label="有效期"
        min-width="190"
      >
        <template #default="{ row }">
          {{ row.validFrom }} ~ {{ row.validTo || '长期' }}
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
        width="220"
        align="right"
      >
        <template #default="{ row }">
          <el-button
            link
            @click="openLines(row as PriceListRow)"
          >
            价格行
          </el-button>
          <el-button
            link
            @click="openEdit(row as PriceListRow)"
          >
            编辑
          </el-button>
          <el-button
            link
            @click="toggleStatus(row as PriceListRow)"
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
    :title="editing ? '编辑价格表' : '新建价格表'"
    width="520px"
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
          maxlength="50"
        />
      </el-form-item>
      <el-form-item label="类型">
        <el-select
          v-model="form.listType"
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
      <el-form-item label="币种">
        <el-input
          v-model="form.currency"
          maxlength="3"
        />
      </el-form-item>
      <el-form-item label="生效日">
        <el-date-picker
          v-model="form.validFrom"
          type="date"
          value-format="YYYY-MM-DD"
          class="line-number"
        />
      </el-form-item>
      <el-form-item label="失效日">
        <el-date-picker
          v-model="form.validTo"
          type="date"
          value-format="YYYY-MM-DD"
          placeholder="长期"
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

  <el-drawer
    v-model="linesVisible"
    :title="`价格行 · ${linesList?.code ?? ''}`"
    size="760px"
  >
    <div v-loading="linesLoading">
      <el-alert
        v-if="lineError"
        class="page-alert"
        type="error"
        :title="lineError"
        :closable="false"
        show-icon
      />
      <el-form label-width="84px">
        <div class="line-form">
          <el-form-item label="物料">
            <el-select
              v-model="lineForm.itemId"
              placeholder="选择物料"
              filterable
              @change="onItemChange"
            >
              <el-option
                v-for="item in items"
                :key="item.id"
                :label="`${item.code} · ${item.name}`"
                :value="item.id"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="单位">
            <el-input
              v-model="lineForm.uom"
              maxlength="16"
            />
          </el-form-item>
          <el-form-item label="数量阶梯">
            <el-input-number
              v-model="lineForm.minQty"
              :min="0"
              :precision="6"
              :controls="false"
              class="line-number"
            />
          </el-form-item>
          <el-form-item label="单价">
            <el-input-number
              v-model="lineForm.price"
              :min="0"
              :precision="4"
              :controls="false"
              class="line-number"
            />
          </el-form-item>
          <el-form-item label="含税">
            <el-switch v-model="lineForm.taxIncluded" />
          </el-form-item>
          <el-form-item label="生效日">
            <el-date-picker
              v-model="lineForm.validFrom"
              type="date"
              value-format="YYYY-MM-DD"
              class="line-number"
            />
          </el-form-item>
          <el-form-item label="失效日">
            <el-date-picker
              v-model="lineForm.validTo"
              type="date"
              value-format="YYYY-MM-DD"
              placeholder="长期"
              class="line-number"
            />
          </el-form-item>
          <el-form-item label=" ">
            <el-button
              type="primary"
              :loading="lineSaving"
              @click="addLine"
            >
              新增价格行
            </el-button>
          </el-form-item>
        </div>
      </el-form>

      <el-table
        :data="lines"
        class="table-list"
        empty-text="尚无价格行"
      >
        <el-table-column
          label="物料"
          min-width="180"
        >
          <template #default="{ row }">
            {{ itemName(row.itemId) }}
          </template>
        </el-table-column>
        <el-table-column
          prop="uom"
          label="单位"
          width="80"
        />
        <el-table-column
          label="阶梯"
          align="right"
          width="100"
        >
          <template #default="{ row }">
            {{ formatQty(row.minQty) }}
          </template>
        </el-table-column>
        <el-table-column
          label="单价"
          align="right"
          width="120"
        >
          <template #default="{ row }">
            {{ formatAmount(row.price) }}
          </template>
        </el-table-column>
        <el-table-column
          label="含税"
          width="80"
        >
          <template #default="{ row }">
            {{ row.taxIncluded ? '是' : '否' }}
          </template>
        </el-table-column>
        <el-table-column
          label="操作"
          width="80"
          align="right"
        >
          <template #default="{ row }">
            <el-button
              link
              @click="removeLine(row as PriceLineRow)"
            >
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>
  </el-drawer>
</template>

<style scoped>
.toolbar-create {
  margin-left: auto;
}

.line-number {
  width: 100%;
}

.line-form {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 20px;
}
</style>
