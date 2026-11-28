<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'

import {
  addSupplierAuditFinding,
  cancelSupplierAudit,
  closeSupplierAuditFinding,
  completeSupplierAudit,
  createSupplierAudit,
  getSupplierAudit,
  pageSupplierAudits,
  startSupplierAudit,
  type CompanyOption,
  type SupplierAuditDetail,
  type SupplierAuditRow,
} from '@/features/erp/api'
import {
  AUDIT_SEVERITY_LABEL,
  AUDIT_STATUS_LABEL,
  AUDIT_TYPE_LABEL,
  formatDateTime,
  statusTone,
} from '@/features/erp/format'
import { usePagedList } from '@/shared/composables/usePagedList'
import { useSubmit } from '@/shared/composables/useSubmit'
import type { SupplierSummary } from '@/shared/types/dto'

const props = defineProps<{
  companies: CompanyOption[]
  suppliers: SupplierSummary[]
  companyId?: number
}>()

const supplierId = ref<number | undefined>(undefined)
const status = ref('')
const statusOptions = Object.entries(AUDIT_STATUS_LABEL)

const supplierNames = computed(
  () => new Map(props.suppliers.map((supplier) => [supplier.id, supplier.name])),
)

const { rows, total, page, size, loading, error, load } = usePagedList<SupplierAuditRow>(
  (targetPage, pageSize) =>
    pageSupplierAudits(
      targetPage,
      pageSize,
      props.companyId,
      supplierId.value,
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
const form = reactive<{
  companyId: number | undefined
  supplierId: number | undefined
  auditType: 'ON_SITE' | 'DOCUMENT' | 'REMOTE'
  plannedDate: string
  scope: string
}>({
  companyId: undefined,
  supplierId: undefined,
  auditType: 'ON_SITE',
  plannedDate: '',
  scope: '',
})

const { submitting: saving, errorMessage: saveError, run: runSave, clearError } = useSubmit()

function openCreate(): void {
  form.companyId = props.companyId ?? props.companies[0]?.id
  form.supplierId = supplierId.value
  form.auditType = 'ON_SITE'
  form.plannedDate = new Date().toISOString().slice(0, 10)
  form.scope = ''
  clearError()
  createVisible.value = true
}

async function submit(): Promise<void> {
  if (!form.companyId || !form.supplierId) {
    ElMessage.warning('请选择公司与供应商')
    return
  }
  if (!form.plannedDate) {
    ElMessage.warning('请选择计划日期')
    return
  }
  const ok = await runSave(async () => {
    await createSupplierAudit({
      companyId: form.companyId as number,
      supplierId: form.supplierId as number,
      auditType: form.auditType,
      plannedDate: form.plannedDate,
      leadAuditor: null,
      scope: form.scope.trim() || null,
    })
  })
  if (ok) {
    createVisible.value = false
    ElMessage.success('审核计划已创建')
    await load(1)
  }
}

const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<SupplierAuditDetail | null>(null)

async function openDetail(row: SupplierAuditRow): Promise<void> {
  detailVisible.value = true
  detailLoading.value = true
  try {
    detail.value = await getSupplierAudit(row.id)
  } catch {
    detail.value = null
  } finally {
    detailLoading.value = false
  }
}

async function refreshDetail(): Promise<void> {
  if (detail.value) {
    detail.value = await getSupplierAudit(detail.value.id)
  }
  await load()
}

async function start(row: SupplierAuditRow | SupplierAuditDetail): Promise<void> {
  try {
    await startSupplierAudit(row.id)
    ElMessage.success('审核已开始')
    await refreshDetail()
  } catch {
    // http 拦截器已提示
  }
}

async function cancel(row: SupplierAuditRow | SupplierAuditDetail): Promise<void> {
  const confirmed = await ElMessageBox.confirm(`确定取消审核「${row.auditNo}」吗？`, '取消审核', {
    type: 'warning',
  }).catch(() => false)
  if (confirmed === false) {
    return
  }
  try {
    await cancelSupplierAudit(row.id)
    ElMessage.success('审核已取消')
    await refreshDetail()
  } catch {
    // http 拦截器已提示
  }
}

async function complete(row: SupplierAuditRow | SupplierAuditDetail): Promise<void> {
  const result = await ElMessageBox.prompt('审核结论（可留空）', '完成审核', {
    confirmButtonText: '完成',
    cancelButtonText: '取消',
    inputType: 'textarea',
    inputPlaceholder: '整改与复审情况',
  }).catch(() => null)
  if (!result) {
    return
  }
  try {
    await completeSupplierAudit(row.id, result.value.trim() || null)
    ElMessage.success('审核已完成')
    await refreshDetail()
  } catch {
    // http 拦截器已提示
  }
}

const findingVisible = ref(false)
const findingForm = reactive<{
  severity: 'MAJOR' | 'MINOR' | 'OBSERVATION'
  description: string
  correctiveAction: string
  dueDate: string
}>({
  severity: 'MINOR',
  description: '',
  correctiveAction: '',
  dueDate: '',
})
const {
  submitting: findingSaving,
  errorMessage: findingError,
  run: runFinding,
  clearError: clearFindingError,
} = useSubmit()

function openFinding(): void {
  findingForm.severity = 'MINOR'
  findingForm.description = ''
  findingForm.correctiveAction = ''
  findingForm.dueDate = ''
  clearFindingError()
  findingVisible.value = true
}

async function submitFinding(): Promise<void> {
  if (!detail.value) {
    return
  }
  if (!findingForm.description.trim()) {
    ElMessage.warning('请填写发现描述')
    return
  }
  const auditId = detail.value.id
  const ok = await runFinding(async () => {
    await addSupplierAuditFinding(auditId, {
      severity: findingForm.severity,
      description: findingForm.description.trim(),
      correctiveAction: findingForm.correctiveAction.trim() || null,
      dueDate: findingForm.dueDate || null,
    })
  })
  if (ok) {
    findingVisible.value = false
    ElMessage.success('发现项已登记')
    await refreshDetail()
  }
}

async function closeFinding(findingId: number): Promise<void> {
  if (!detail.value) {
    return
  }
  try {
    await closeSupplierAuditFinding(detail.value.id, findingId)
    ElMessage.success('发现项已关闭')
    await refreshDetail()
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
        v-model="supplierId"
        class="list-toolbar__select"
        placeholder="供应商"
        clearable
        filterable
        aria-label="供应商"
        @change="search"
      >
        <el-option
          v-for="supplier in props.suppliers"
          :key="supplier.id"
          :label="`${supplier.code} · ${supplier.name}`"
          :value="supplier.id"
        />
      </el-select>
      <el-select
        v-model="status"
        class="list-toolbar__select"
        placeholder="状态"
        clearable
        aria-label="审核状态"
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
        新建审核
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
        label="审核编号"
        min-width="160"
      >
        <template #default="{ row }">
          <span class="mono">{{ (row as SupplierAuditRow).auditNo }}</span>
        </template>
      </el-table-column>
      <el-table-column
        label="供应商"
        min-width="180"
      >
        <template #default="{ row }">
          {{ supplierNames.get((row as SupplierAuditRow).supplierId) ?? (row as SupplierAuditRow).supplierName }}
        </template>
      </el-table-column>
      <el-table-column
        label="类型"
        width="110"
      >
        <template #default="{ row }">
          {{ AUDIT_TYPE_LABEL[(row as SupplierAuditRow).auditType] }}
        </template>
      </el-table-column>
      <el-table-column
        prop="plannedDate"
        label="计划日期"
        width="120"
      />
      <el-table-column
        label="发现项"
        width="110"
      >
        <template #default="{ row }">
          {{ (row as SupplierAuditRow).openFindingCount }} / {{ (row as SupplierAuditRow).findingCount }} 未关闭
        </template>
      </el-table-column>
      <el-table-column
        label="状态"
        width="110"
      >
        <template #default="{ row }">
          <span
            class="status-mark"
            :class="statusTone((row as SupplierAuditRow).status)"
          >
            {{ AUDIT_STATUS_LABEL[(row as SupplierAuditRow).status] ?? (row as SupplierAuditRow).status }}
          </span>
        </template>
      </el-table-column>
      <el-table-column
        label="操作"
        width="220"
        fixed="right"
      >
        <template #default="{ row }">
          <el-button
            link
            type="primary"
            @click="openDetail(row as SupplierAuditRow)"
          >
            详情
          </el-button>
          <el-button
            v-if="(row as SupplierAuditRow).status === 'PLANNED'"
            link
            type="primary"
            @click="start(row as SupplierAuditRow)"
          >
            开始
          </el-button>
          <el-button
            v-if="(row as SupplierAuditRow).status === 'IN_PROGRESS'"
            link
            type="primary"
            @click="complete(row as SupplierAuditRow)"
          >
            完成
          </el-button>
          <el-button
            v-if="(row as SupplierAuditRow).status === 'PLANNED'"
            link
            type="danger"
            @click="cancel(row as SupplierAuditRow)"
          >
            取消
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
    title="新建供应商审核"
    width="580px"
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
      <el-form-item label="供应商">
        <el-select
          v-model="form.supplierId"
          placeholder="选择供应商"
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
      <el-form-item label="审核类型">
        <el-select v-model="form.auditType">
          <el-option
            v-for="[value, label] in Object.entries(AUDIT_TYPE_LABEL)"
            :key="value"
            :label="label"
            :value="value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="计划日期">
        <el-date-picker
          v-model="form.plannedDate"
          type="date"
          value-format="YYYY-MM-DD"
          class="line-number"
        />
      </el-form-item>
      <el-form-item label="审核范围">
        <el-input
          v-model="form.scope"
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
        保存
      </el-button>
    </template>
  </el-dialog>

  <el-drawer
    v-model="detailVisible"
    title="供应商审核"
    size="760px"
  >
    <div v-loading="detailLoading">
      <template v-if="detail">
        <el-descriptions
          :column="2"
          border
        >
          <el-descriptions-item label="审核编号">
            <span class="mono">{{ detail.auditNo }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="状态">
            {{ AUDIT_STATUS_LABEL[detail.status] ?? detail.status }}
          </el-descriptions-item>
          <el-descriptions-item label="供应商">
            {{ detail.supplierName }}
          </el-descriptions-item>
          <el-descriptions-item label="类型">
            {{ AUDIT_TYPE_LABEL[detail.auditType] }}
          </el-descriptions-item>
          <el-descriptions-item label="计划日期">
            {{ detail.plannedDate }}
          </el-descriptions-item>
          <el-descriptions-item label="完成时间">
            {{ detail.completedAt ? formatDateTime(detail.completedAt) : '—' }}
          </el-descriptions-item>
          <el-descriptions-item
            label="审核范围"
            :span="2"
          >
            {{ detail.scope || '—' }}
          </el-descriptions-item>
          <el-descriptions-item
            label="审核结论"
            :span="2"
          >
            {{ detail.summary || '—' }}
          </el-descriptions-item>
        </el-descriptions>

        <div class="drawer-actions">
          <el-button
            v-if="detail.status === 'PLANNED'"
            type="primary"
            @click="start(detail)"
          >
            开始审核
          </el-button>
          <el-button
            v-if="detail.status === 'PLANNED'"
            type="danger"
            plain
            @click="cancel(detail)"
          >
            取消审核
          </el-button>
          <el-button
            v-if="detail.status === 'IN_PROGRESS'"
            type="primary"
            @click="openFinding"
          >
            登记发现项
          </el-button>
          <el-button
            v-if="detail.status === 'IN_PROGRESS'"
            type="success"
            @click="complete(detail)"
          >
            完成审核
          </el-button>
        </div>

        <el-table
          :data="detail.findings"
          class="detail-lines"
        >
          <el-table-column
            label="编号"
            min-width="150"
          >
            <template #default="{ row }">
              <span class="mono">{{ row.findingNo }}</span>
            </template>
          </el-table-column>
          <el-table-column
            label="严重度"
            width="90"
          >
            <template #default="{ row }">
              {{ AUDIT_SEVERITY_LABEL[row.severity] ?? row.severity }}
            </template>
          </el-table-column>
          <el-table-column
            prop="description"
            label="发现"
            min-width="200"
            show-overflow-tooltip
          />
          <el-table-column
            prop="dueDate"
            label="期限"
            width="110"
          >
            <template #default="{ row }">
              {{ row.dueDate || '—' }}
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
                {{ row.status === 'CLOSED' ? '已关闭' : '待整改' }}
              </span>
            </template>
          </el-table-column>
          <el-table-column
            label="操作"
            width="90"
          >
            <template #default="{ row }">
              <el-button
                v-if="row.status === 'OPEN' && detail?.status === 'IN_PROGRESS'"
                link
                type="primary"
                @click="closeFinding(row.id)"
              >
                关闭
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </template>
    </div>
  </el-drawer>

  <el-dialog
    v-model="findingVisible"
    title="登记审核发现项"
    width="560px"
  >
    <el-alert
      v-if="findingError"
      class="page-alert"
      type="error"
      :title="findingError"
      :closable="false"
      show-icon
    />
    <el-form label-width="92px">
      <el-form-item label="严重度">
        <el-select v-model="findingForm.severity">
          <el-option
            v-for="[value, label] in Object.entries(AUDIT_SEVERITY_LABEL)"
            :key="value"
            :label="label"
            :value="value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="发现描述">
        <el-input
          v-model="findingForm.description"
          type="textarea"
          :rows="3"
          maxlength="1000"
        />
      </el-form-item>
      <el-form-item label="整改要求">
        <el-input
          v-model="findingForm.correctiveAction"
          type="textarea"
          :rows="2"
          maxlength="1000"
        />
      </el-form-item>
      <el-form-item label="整改期限">
        <el-date-picker
          v-model="findingForm.dueDate"
          type="date"
          value-format="YYYY-MM-DD"
          class="line-number"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="findingVisible = false">
        取消
      </el-button>
      <el-button
        type="primary"
        :loading="findingSaving"
        @click="submitFinding"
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

.drawer-actions {
  display: flex;
  gap: 8px;
  margin-top: 16px;
}

.detail-lines {
  margin-top: 16px;
}
</style>
