<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'

import {
  cancelQualityDocument,
  createQualityDocument,
  downloadQualityDocument,
  getQualityDocument,
  pageQualityDocuments,
  type CompanyOption,
  type ItemOption,
  type QualityDocumentDetail,
  type QualityDocumentRow,
} from '@/features/erp/api'
import { formatDateTime, statusTone } from '@/features/erp/format'
import { usePagedList } from '@/shared/composables/usePagedList'
import { useSubmit } from '@/shared/composables/useSubmit'
import { saveBlob } from '@/shared/download'
import type { SupplierSummary } from '@/shared/types/dto'

const props = defineProps<{
  companies: CompanyOption[]
  items: ItemOption[]
  suppliers: SupplierSummary[]
  companyId?: number
}>()

const DOC_TYPE_LABEL: Record<string, string> = { COA: '分析证书', COC: '合规证书' }
const DOC_STATUS_LABEL: Record<string, string> = { ISSUED: '已签发', CANCELED: '已作废' }
const docTypeOptions = Object.entries(DOC_TYPE_LABEL)
const docStatusOptions = Object.entries(DOC_STATUS_LABEL)

const type = ref('')
const status = ref('')
const supplierNames = computed(
  () => new Map(props.suppliers.map((supplier) => [supplier.id, supplier.name])),
)

const { rows, total, page, size, loading, error, load } = usePagedList<QualityDocumentRow>(
  (targetPage, pageSize) =>
    pageQualityDocuments(
      targetPage,
      pageSize,
      props.companyId,
      type.value || undefined,
      status.value || undefined,
    ),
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
interface LineForm {
  name: string
  spec: string
  result: string
  unit: string
}
const form = reactive<{
  companyId: number | undefined
  docType: 'COA' | 'COC'
  itemId: number | undefined
  lotNo: string
  supplierId: number | undefined
  issuedTo: string
  issueDate: string
  remarks: string
  lines: LineForm[]
}>({
  companyId: undefined,
  docType: 'COA',
  itemId: undefined,
  lotNo: '',
  supplierId: undefined,
  issuedTo: '',
  issueDate: '',
  remarks: '',
  lines: [],
})

const { submitting: saving, errorMessage: saveError, run: runSave, clearError } = useSubmit()

function resetLines(): void {
  form.lines = [{ name: '', spec: '', result: '', unit: '' }]
}

function openCreate(): void {
  form.companyId = props.companyId ?? props.companies[0]?.id
  form.docType = 'COA'
  form.itemId = undefined
  form.lotNo = ''
  form.supplierId = undefined
  form.issuedTo = ''
  form.issueDate = new Date().toISOString().slice(0, 10)
  form.remarks = ''
  resetLines()
  clearError()
  createVisible.value = true
}

function addLine(): void {
  form.lines.push({ name: '', spec: '', result: '', unit: '' })
}

function removeLine(index: number): void {
  if (form.lines.length <= 1) {
    return
  }
  form.lines.splice(index, 1)
}

async function submit(): Promise<void> {
  if (!form.companyId || !form.itemId) {
    ElMessage.warning('请选择公司与物料')
    return
  }
  if (!form.lotNo.trim()) {
    ElMessage.warning('请填写批次号')
    return
  }
  if (form.lines.length === 0) {
    ElMessage.warning('至少需要一个检验项目')
    return
  }
  if (form.lines.some((line) => !line.name.trim() || !line.result.trim())) {
    ElMessage.warning('检验项目与结果不能为空')
    return
  }
  const ok = await runSave(async () => {
    await createQualityDocument({
      companyId: form.companyId as number,
      docType: form.docType,
      itemId: form.itemId as number,
      lotNo: form.lotNo.trim(),
      supplierId: form.supplierId ?? null,
      customerId: null,
      referenceType: null,
      referenceId: null,
      issuedTo: form.issuedTo.trim() || null,
      issueDate: form.issueDate || null,
      remarks: form.remarks.trim() || null,
      lines: form.lines.map((line) => ({
        name: line.name.trim(),
        spec: line.spec.trim() || null,
        result: line.result.trim(),
        unit: line.unit.trim() || null,
      })),
    })
  })
  if (ok) {
    createVisible.value = false
    ElMessage.success('质量文件已签发')
    await load(1)
  }
}

const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<QualityDocumentDetail | null>(null)

async function openDetail(row: QualityDocumentRow): Promise<void> {
  detailVisible.value = true
  detailLoading.value = true
  try {
    detail.value = await getQualityDocument(row.id)
  } catch {
    detail.value = null
  } finally {
    detailLoading.value = false
  }
}

async function download(row: QualityDocumentRow): Promise<void> {
  try {
    const blob = await downloadQualityDocument(row.id)
    saveBlob(blob, `${row.docNo}.html`)
  } catch {
    // downloadFile 已提示错误
  }
}

async function cancel(row: QualityDocumentRow): Promise<void> {
  const confirmed = await ElMessageBox.confirm(
    `确定作废质量文件「${row.docNo}」吗？作废后不可恢复。`,
    '作废',
    { type: 'warning' },
  ).catch(() => false)
  if (confirmed === false) {
    return
  }
  try {
    await cancelQualityDocument(row.id)
    ElMessage.success('质量文件已作废')
    await load()
    if (detail.value?.id === row.id) {
      detail.value = await getQualityDocument(row.id)
    }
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
        v-model="type"
        class="list-toolbar__select"
        placeholder="类型"
        clearable
        aria-label="文件类型"
        @change="search"
      >
        <el-option
          v-for="[value, label] in docTypeOptions"
          :key="value"
          :label="`${value} · ${label}`"
          :value="value"
        />
      </el-select>
      <el-select
        v-model="status"
        class="list-toolbar__select"
        placeholder="状态"
        clearable
        aria-label="文件状态"
        @change="search"
      >
        <el-option
          v-for="[value, label] in docStatusOptions"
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
        签发文件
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
        label="文件编号"
        min-width="160"
      >
        <template #default="{ row }">
          <span class="mono">{{ (row as QualityDocumentRow).docNo }}</span>
        </template>
      </el-table-column>
      <el-table-column
        label="类型"
        width="140"
      >
        <template #default="{ row }">
          {{ DOC_TYPE_LABEL[(row as QualityDocumentRow).docType] ?? (row as QualityDocumentRow).docType }}
        </template>
      </el-table-column>
      <el-table-column
        label="物料"
        min-width="180"
      >
        <template #default="{ row }">
          {{ (row as QualityDocumentRow).itemCode }} · {{ (row as QualityDocumentRow).itemName }}
        </template>
      </el-table-column>
      <el-table-column
        label="批次"
        min-width="130"
      >
        <template #default="{ row }">
          <span class="mono">{{ (row as QualityDocumentRow).lotNo }}</span>
        </template>
      </el-table-column>
      <el-table-column
        prop="issuedTo"
        label="发给"
        min-width="150"
      >
        <template #default="{ row }">
          {{ (row as QualityDocumentRow).issuedTo || '—' }}
        </template>
      </el-table-column>
      <el-table-column
        prop="issueDate"
        label="签发日"
        width="120"
      />
      <el-table-column
        label="状态"
        width="100"
      >
        <template #default="{ row }">
          <span
            class="status-mark"
            :class="statusTone((row as QualityDocumentRow).status)"
          >
            {{ DOC_STATUS_LABEL[(row as QualityDocumentRow).status] ?? (row as QualityDocumentRow).status }}
          </span>
        </template>
      </el-table-column>
      <el-table-column
        label="操作"
        width="210"
        fixed="right"
      >
        <template #default="{ row }">
          <el-button
            link
            type="primary"
            @click="openDetail(row as QualityDocumentRow)"
          >
            查看
          </el-button>
          <el-button
            link
            type="primary"
            @click="download(row as QualityDocumentRow)"
          >
            下载
          </el-button>
          <el-button
            v-if="(row as QualityDocumentRow).status === 'ISSUED'"
            link
            type="danger"
            @click="cancel(row as QualityDocumentRow)"
          >
            作废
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
    v-model="createVisible"
    title="签发质量文件"
    width="760px"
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
      <el-form-item label="文件类型">
        <el-radio-group v-model="form.docType">
          <el-radio value="COA">
            COA · 分析证书
          </el-radio>
          <el-radio value="COC">
            COC · 合规证书
          </el-radio>
        </el-radio-group>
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
      <el-form-item label="批次">
        <el-input
          v-model="form.lotNo"
          maxlength="64"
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
      <el-form-item label="发给">
        <el-input
          v-model="form.issuedTo"
          maxlength="200"
          placeholder="客户或收货方（可选）"
        />
      </el-form-item>
      <el-form-item label="签发日">
        <el-date-picker
          v-model="form.issueDate"
          type="date"
          value-format="YYYY-MM-DD"
          class="line-number"
        />
      </el-form-item>
      <el-form-item label="备注">
        <el-input
          v-model="form.remarks"
          type="textarea"
          :rows="2"
          maxlength="500"
        />
      </el-form-item>
    </el-form>

    <div class="line-editor">
      <div class="line-editor__head">
        <strong>检验项目</strong>
        <el-button
          link
          type="primary"
          @click="addLine"
        >
          添加项目
        </el-button>
      </div>
      <div
        v-for="(line, index) in form.lines"
        :key="index"
        class="line-editor__row"
      >
        <el-input
          v-model="line.name"
          placeholder="项目名称"
          maxlength="100"
        />
        <el-input
          v-model="line.spec"
          placeholder="规格"
          maxlength="200"
        />
        <el-input
          v-model="line.result"
          placeholder="检验结果"
          maxlength="100"
        />
        <el-input
          v-model="line.unit"
          placeholder="单位"
          maxlength="32"
        />
        <el-button
          link
          type="danger"
          :disabled="form.lines.length <= 1"
          @click="removeLine(index)"
        >
          删除
        </el-button>
      </div>
    </div>

    <template #footer>
      <el-button @click="createVisible = false">
        取消
      </el-button>
      <el-button
        type="primary"
        :loading="saving"
        @click="submit"
      >
        签发
      </el-button>
    </template>
  </el-dialog>

  <el-dialog
    v-model="detailVisible"
    title="质量文件"
    width="720px"
  >
    <div v-loading="detailLoading">
      <template v-if="detail">
        <el-descriptions
          :column="2"
          border
        >
          <el-descriptions-item label="文件编号">
            <span class="mono">{{ detail.docNo }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="类型">
            {{ detail.docType }} · {{ DOC_TYPE_LABEL[detail.docType] }}
          </el-descriptions-item>
          <el-descriptions-item label="公司">
            {{ detail.companyName }}
          </el-descriptions-item>
          <el-descriptions-item label="状态">
            {{ DOC_STATUS_LABEL[detail.status] ?? detail.status }}
          </el-descriptions-item>
          <el-descriptions-item label="物料">
            {{ detail.itemCode }} · {{ detail.itemName }}
          </el-descriptions-item>
          <el-descriptions-item label="批次">
            <span class="mono">{{ detail.lotNo }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="供应商">
            {{ detail.supplierId ? supplierNames.get(detail.supplierId) ?? `#${detail.supplierId}` : '—' }}
          </el-descriptions-item>
          <el-descriptions-item label="发给">
            {{ detail.issuedTo || '—' }}
          </el-descriptions-item>
          <el-descriptions-item label="签发日">
            {{ detail.issueDate }}
          </el-descriptions-item>
          <el-descriptions-item label="创建时间">
            {{ formatDateTime(detail.createdAt) }}
          </el-descriptions-item>
          <el-descriptions-item
            label="备注"
            :span="2"
          >
            {{ detail.remarks || '—' }}
          </el-descriptions-item>
        </el-descriptions>

        <el-table
          :data="detail.lines"
          class="detail-lines"
        >
          <el-table-column
            prop="name"
            label="检验项目"
            min-width="160"
          />
          <el-table-column
            prop="spec"
            label="规格"
            min-width="140"
          >
            <template #default="{ row }">
              {{ row.spec || '—' }}
            </template>
          </el-table-column>
          <el-table-column
            prop="result"
            label="结果"
            min-width="120"
          />
          <el-table-column
            prop="unit"
            label="单位"
            width="90"
          >
            <template #default="{ row }">
              {{ row.unit || '—' }}
            </template>
          </el-table-column>
        </el-table>
      </template>
    </div>
    <template #footer>
      <el-button @click="detailVisible = false">
        关闭
      </el-button>
      <el-button
        v-if="detail?.status === 'ISSUED'"
        type="danger"
        plain
        @click="cancel(detail as QualityDocumentRow)"
      >
        作废
      </el-button>
      <el-button
        type="primary"
        :disabled="!detail"
        @click="detail && download(detail)"
      >
        下载 HTML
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

.line-editor {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  padding: 12px;
}

.line-editor__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
}

.line-editor__row {
  display: grid;
  grid-template-columns: 1.4fr 1.2fr 1.2fr 0.7fr auto;
  gap: 8px;
  margin-bottom: 8px;
}

.detail-lines {
  margin-top: 16px;
}
</style>
