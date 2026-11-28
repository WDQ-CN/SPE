<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import 'element-plus/es/components/message-box/style/css'

import {
  activateWorkflowDefinition,
  addWorkflowSignature,
  approveWorkflowSignature,
  approveWorkflowTask,
  createWorkflowDelegation,
  createWorkflowDefinition,
  getWorkflowDefinition,
  getWorkflowInstance,
  listWorkflowDelegations,
  pageWorkflowDefinitions,
  pageWorkflowInstances,
  rejectWorkflowTask,
  revokeWorkflowDelegation,
  startWorkflowInstance,
  transferWorkflowTask,
  type CompanyOption,
  type WorkflowDefinitionDetail,
  type WorkflowDefinitionRow,
  type WorkflowDelegation,
  type WorkflowInstanceDetail,
  type WorkflowInstanceRow,
  type WorkflowTask,
} from '@/features/erp/api'
import { listUserOptions } from '@/features/user/api'
import type { UserOption } from '@/shared/types/dto'
import {
  WORKFLOW_DEFINITION_STATUS_LABEL,
  WORKFLOW_INSTANCE_STATUS_LABEL,
  WORKFLOW_TASK_STATUS_LABEL,
  formatAmount,
  formatDateTime,
  labelOf,
  statusTone,
} from '@/features/erp/format'
import { usePagedList } from '@/shared/composables/usePagedList'
import { useSubmit } from '@/shared/composables/useSubmit'

const props = defineProps<{ companies: CompanyOption[] }>()

const filters = reactive<{ companyId?: number; status: string; docType: string }>({
  status: '',
  docType: '',
})

const definitions = usePagedList<WorkflowDefinitionRow>((page, size) =>
  pageWorkflowDefinitions(page, size),
)

const instances = usePagedList<WorkflowInstanceRow>((page, size) =>
  pageWorkflowInstances({
    page,
    size,
    companyId: filters.companyId,
    status: filters.status || undefined,
    docType: filters.docType.trim() || undefined,
  }),
)

const users = ref<UserOption[]>([])
const delegations = ref<WorkflowDelegation[]>([])
const delegationLoading = ref(false)

async function loadDelegations(): Promise<void> {
  delegationLoading.value = true
  try {
    delegations.value = await listWorkflowDelegations()
  } catch {
    delegations.value = []
  } finally {
    delegationLoading.value = false
  }
}

onMounted(() => {
  filters.companyId = props.companies[0]?.id
  void definitions.load(1)
  void instances.load(1)
  void loadDelegations()
  void listUserOptions()
    .then((options) => (users.value = options))
    .catch(() => (users.value = []))
})

function searchInstances(): void {
  void instances.load(1)
}

// ---- 定义 ----

const definitionDetailVisible = ref(false)
const definitionDetail = ref<WorkflowDefinitionDetail | null>(null)

async function openDefinition(id: number): Promise<void> {
  definitionDetailVisible.value = true
  definitionDetail.value = await getWorkflowDefinition(id).catch(() => null)
}

async function activateDefinition(row: WorkflowDefinitionRow): Promise<void> {
  const confirmed = await ElMessageBox.confirm(
    `确定生效工作流「${row.name}」吗？同单据旧定义会停用。`,
    '生效',
    { type: 'warning' },
  ).catch(() => false)
  if (confirmed === false) {
    return
  }
  try {
    await activateWorkflowDefinition(row.id)
    ElMessage.success('工作流已生效')
    await definitions.load()
  } catch {
    // http 拦截器已提示
  }
}

interface NodeForm {
  name: string
  approverRole: string
  slaMinutes: number | null
  escalationRole: string
}

const createVisible = ref(false)
const form = reactive<{
  code: string
  name: string
  docType: string
  versionNo: string
  conditionMinAmount: number | null
  conditionMaxAmount: number | null
  nodes: NodeForm[]
}>({
  code: '',
  name: '',
  docType: 'PURCHASE_ORDER',
  versionNo: 'V1',
  conditionMinAmount: null,
  conditionMaxAmount: null,
  nodes: [],
})

const { submitting: saving, errorMessage: saveError, run: runSave, clearError } = useSubmit()

function newRuleNode(): NodeForm {
  return { name: '', approverRole: 'MANAGER', slaMinutes: null, escalationRole: '' }
}

function openCreate(): void {
  form.code = ''
  form.name = ''
  form.docType = 'PURCHASE_ORDER'
  form.versionNo = 'V1'
  form.conditionMinAmount = null
  form.conditionMaxAmount = null
  form.nodes = [newRuleNode()]
  clearError()
  createVisible.value = true
}

function addNode(): void {
  form.nodes.push(newRuleNode())
}

function removeNode(index: number): void {
  if (form.nodes.length <= 1) {
    ElMessage.warning('工作流至少保留一个节点')
    return
  }
  form.nodes.splice(index, 1)
}

async function submit(): Promise<void> {
  if (!form.code.trim() || !form.name.trim() || !form.docType.trim()) {
    ElMessage.warning('请填写编码、名称与单据类型')
    return
  }
  if (form.nodes.some((node) => !node.name.trim() || !node.approverRole.trim())) {
    ElMessage.warning('节点名称与审批角色不能为空')
    return
  }
  const ok = await runSave(async () => {
    await createWorkflowDefinition({
      code: form.code.trim(),
      name: form.name.trim(),
      docType: form.docType.trim().toUpperCase(),
      versionNo: form.versionNo.trim() || 'V1',
      conditionMinAmount: form.conditionMinAmount,
      conditionMaxAmount: form.conditionMaxAmount,
      nodes: form.nodes.map((node) => ({
        name: node.name.trim(),
        approverRole: node.approverRole.trim().toUpperCase(),
        slaMinutes: node.slaMinutes,
        escalationRole: node.escalationRole.trim().toUpperCase() || null,
      })),
    })
  })
  if (ok) {
    createVisible.value = false
    ElMessage.success('工作流定义已创建')
    await definitions.load(1)
  }
}

// ---- 实例 ----

const startVisible = ref(false)
const startForm = reactive<{
  companyId: number | undefined
  docType: string
  docId: number
  amount: number
}>({ companyId: undefined, docType: 'PURCHASE_ORDER', docId: 0, amount: 0 })

const { submitting: starting, errorMessage: startError, run: runStart, clearError: clearStartError } =
  useSubmit()

function openStart(): void {
  startForm.companyId = filters.companyId ?? props.companies[0]?.id
  startForm.docType = filters.docType || 'PURCHASE_ORDER'
  startForm.docId = 0
  startForm.amount = 0
  clearStartError()
  startVisible.value = true
}

async function submitStart(): Promise<void> {
  if (!startForm.companyId || !startForm.docType.trim() || startForm.docId <= 0) {
    ElMessage.warning('请填写公司、单据类型与单据 ID')
    return
  }
  const ok = await runStart(async () => {
    await startWorkflowInstance({
      companyId: startForm.companyId as number,
      docType: startForm.docType.trim().toUpperCase(),
      docId: startForm.docId,
      amount: startForm.amount,
    })
  })
  if (ok) {
    startVisible.value = false
    ElMessage.success('审批实例已发起')
    await instances.load(1)
  }
}

const instanceDetailVisible = ref(false)
const instanceDetail = ref<WorkflowInstanceDetail | null>(null)

async function openInstance(id: number): Promise<void> {
  instanceDetailVisible.value = true
  instanceDetail.value = await getWorkflowInstance(id).catch(() => null)
}

async function actTask(id: number, approve: boolean): Promise<void> {
  try {
    const { value } = await ElMessageBox.prompt(
      approve ? '审批意见（可留空）' : '驳回意见（必填）',
      approve ? '通过' : '驳回',
      {
        inputType: 'textarea',
        inputValidator: (input) => (approve || input?.trim() ? true : '驳回意见不能为空'),
      },
    )
    if (approve) {
      await approveWorkflowTask(id, value?.trim() || null)
    } else {
      await rejectWorkflowTask(id, value.trim())
    }
    ElMessage.success(approve ? '已通过' : '已驳回')
    if (instanceDetail.value) {
      instanceDetail.value = await getWorkflowInstance(instanceDetail.value.id)
    }
    await instances.load()
  } catch {
    // 取消或接口错误
  }
}

// ---- 转办 ----

const transferVisible = ref(false)
const transferRow = ref<WorkflowTask | null>(null)
const transferForm = reactive<{ toUserId: number | null; reason: string }>({
  toUserId: null,
  reason: '',
})
const transferCandidates = computed(() =>
  users.value.filter((user) => user.role === transferRow.value?.approverRole),
)
const { submitting: transferring, errorMessage: transferError, run: runTransfer, clearError: clearTransferError } =
  useSubmit()

function openTransfer(row: WorkflowTask): void {
  transferRow.value = row
  transferForm.toUserId = null
  transferForm.reason = ''
  clearTransferError()
  transferVisible.value = true
}

async function submitTransfer(): Promise<void> {
  if (!transferRow.value || !transferForm.toUserId || !transferForm.reason.trim()) {
    ElMessage.warning('请选择被转办人并填写原因')
    return
  }
  const ok = await runTransfer(async () => {
    await transferWorkflowTask(
      transferRow.value!.id,
      transferForm.toUserId as number,
      transferForm.reason.trim(),
    )
  })
  if (ok) {
    transferVisible.value = false
    ElMessage.success('已转办')
    await refreshDetail()
  }
}

// ---- 加签 ----

const signatureVisible = ref(false)
const signatureRow = ref<WorkflowTask | null>(null)
const signatureForm = reactive<{ userId: number | null; reason: string }>({
  userId: null,
  reason: '',
})
const { submitting: signing, errorMessage: signatureError, run: runSignature, clearError: clearSignatureError } =
  useSubmit()

function openSignature(row: WorkflowTask): void {
  signatureRow.value = row
  signatureForm.userId = null
  signatureForm.reason = ''
  clearSignatureError()
  signatureVisible.value = true
}

async function submitSignature(): Promise<void> {
  if (!signatureRow.value || !signatureForm.userId || !signatureForm.reason.trim()) {
    ElMessage.warning('请选择加签人并填写原因')
    return
  }
  const ok = await runSignature(async () => {
    await addWorkflowSignature(
      signatureRow.value!.id,
      signatureForm.userId as number,
      signatureForm.reason.trim(),
    )
  })
  if (ok) {
    signatureVisible.value = false
    ElMessage.success('已加签')
    await refreshDetail()
  }
}

async function signTask(id: number): Promise<void> {
  try {
    const { value } = await ElMessageBox.prompt('签署意见（可留空）', '加签签署', {
      inputType: 'textarea',
    })
    await approveWorkflowSignature(id, value?.trim() || null)
    ElMessage.success('已签署')
    await refreshDetail()
  } catch {
    // 取消或接口错误
  }
}

async function refreshDetail(): Promise<void> {
  if (instanceDetail.value) {
    instanceDetail.value = await getWorkflowInstance(instanceDetail.value.id)
  }
  await instances.load()
}

function signatureProgress(row: WorkflowTask): string {
  if (!row.signatures || row.signatures.length === 0) {
    return ''
  }
  const approved = row.signatures.filter((signature) => signature.status === 'APPROVED').length
  return `加签 ${approved}/${row.signatures.length}`
}

function hasPendingSignature(row: WorkflowTask): boolean {
  return (row.signatures ?? []).some((signature) => signature.status === 'PENDING')
}

// ---- 委托 ----

const delegationVisible = ref(false)
const delegationForm = reactive<{
  companyId: number | null
  toUserId: number | null
  range: [string, string] | null
  reason: string
}>({ companyId: null, toUserId: null, range: null, reason: '' })
const {
  submitting: savingDelegation,
  errorMessage: delegationError,
  run: runDelegation,
  clearError: clearDelegationError,
} = useSubmit()

function openDelegation(): void {
  delegationForm.companyId = filters.companyId ?? props.companies[0]?.id ?? null
  delegationForm.toUserId = null
  delegationForm.range = null
  delegationForm.reason = ''
  clearDelegationError()
  delegationVisible.value = true
}

async function submitDelegation(): Promise<void> {
  if (!delegationForm.toUserId || !delegationForm.range || !delegationForm.reason.trim()) {
    ElMessage.warning('请选择代理人、时间窗并填写原因')
    return
  }
  const ok = await runDelegation(async () => {
    await createWorkflowDelegation({
      companyId: delegationForm.companyId,
      toUserId: delegationForm.toUserId as number,
      startAt: delegationForm.range![0],
      endAt: delegationForm.range![1],
      reason: delegationForm.reason.trim(),
    })
  })
  if (ok) {
    delegationVisible.value = false
    ElMessage.success('委托已创建')
    await loadDelegations()
  }
}

async function revokeDelegation(row: WorkflowDelegation): Promise<void> {
  const confirmed = await ElMessageBox.confirm(
    `确定撤销对「${row.toUserName || row.toUserId}」的委托吗？`,
    '撤销委托',
    { type: 'warning' },
  ).catch(() => false)
  if (confirmed === false) {
    return
  }
  try {
    await revokeWorkflowDelegation(row.id)
    ElMessage.success('委托已撤销')
    await loadDelegations()
  } catch {
    // http 拦截器已提示
  }
}

function companyLabel(companyId: number | null): string {
  if (!companyId) {
    return '不限公司'
  }
  const company = props.companies.find((item) => item.id === companyId)
  return company ? `${company.code} · ${company.name}` : `#${companyId}`
}
</script>

<template>
  <div>
    <div class="workflow-grid">
      <section>
        <div class="list-toolbar">
          <span class="list-toolbar__note">工作流定义</span>
          <el-button
            class="toolbar-create"
            type="primary"
            @click="openCreate"
          >
            新建定义
          </el-button>
        </div>
        <el-alert
          v-if="definitions.error.value"
          class="page-alert"
          type="error"
          :title="definitions.error.value"
          :closable="false"
          show-icon
        />
        <el-table
          v-loading="definitions.loading.value"
          :data="definitions.rows.value"
          class="table-list"
        >
          <el-table-column
            prop="code"
            label="编码"
            min-width="150"
          />
          <el-table-column
            prop="name"
            label="名称"
            min-width="180"
          />
          <el-table-column
            label="状态"
            width="100"
          >
            <template #default="{ row }">
              <span
                class="status-mark"
                :class="statusTone(row.status)"
              >
                {{ labelOf(WORKFLOW_DEFINITION_STATUS_LABEL, row.status) }}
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
                @click="openDefinition(row.id)"
              >
                详情
              </el-button>
              <el-button
                v-if="row.status === 'DRAFT'"
                link
                @click="activateDefinition(row as WorkflowDefinitionRow)"
              >
                生效
              </el-button>
            </template>
          </el-table-column>
        </el-table>
        <ListPagination
          :page="definitions.page.value"
          :size="definitions.size.value"
          :total="definitions.total.value"
          class="list-pager"
          @update:page="(value: number) => (definitions.page.value = value)"
          @update:size="(value: number) => (definitions.size.value = value)"
          @change="(target: number) => void definitions.load(target)"
          @size-change="() => void definitions.load(1)"
        />
      </section>

      <section>
        <form
          class="list-toolbar"
          @submit.prevent="searchInstances"
        >
          <el-select
            v-model="filters.companyId"
            class="list-toolbar__select"
            placeholder="公司"
            clearable
            @change="searchInstances"
          >
            <el-option
              v-for="company in props.companies"
              :key="company.id"
              :label="`${company.code} · ${company.name}`"
              :value="company.id"
            />
          </el-select>
          <el-input
            v-model="filters.docType"
            class="list-toolbar__select"
            placeholder="单据类型"
            clearable
            @keyup.enter="searchInstances"
          />
          <el-button
            type="primary"
            @click="searchInstances"
          >
            查询
          </el-button>
          <el-button
            class="toolbar-create"
            @click="openStart"
          >
            发起实例
          </el-button>
        </form>
        <el-alert
          v-if="instances.error.value"
          class="page-alert"
          type="error"
          :title="instances.error.value"
          :closable="false"
          show-icon
        />
        <el-table
          v-loading="instances.loading.value"
          :data="instances.rows.value"
          class="table-list"
        >
          <el-table-column
            label="实例"
            min-width="150"
          >
            <template #default="{ row }">
              <span class="mono">{{ row.instanceNo }}</span>
            </template>
          </el-table-column>
          <el-table-column
            prop="docType"
            label="单据"
            min-width="140"
          />
          <el-table-column
            label="金额"
            align="right"
            width="130"
          >
            <template #default="{ row }">
              {{ formatAmount(row.amount) }}
            </template>
          </el-table-column>
          <el-table-column
            label="状态"
            width="110"
          >
            <template #default="{ row }">
              <span
                class="status-mark"
                :class="statusTone(row.status)"
              >
                {{ labelOf(WORKFLOW_INSTANCE_STATUS_LABEL, row.status) }}
              </span>
            </template>
          </el-table-column>
          <el-table-column
            label="操作"
            width="90"
            align="right"
          >
            <template #default="{ row }">
              <el-button
                link
                @click="openInstance(row.id)"
              >
                详情
              </el-button>
            </template>
          </el-table-column>
        </el-table>
        <ListPagination
          :page="instances.page.value"
          :size="instances.size.value"
          :total="instances.total.value"
          class="list-pager"
          @update:page="(value: number) => (instances.page.value = value)"
          @update:size="(value: number) => (instances.size.value = value)"
          @change="(target: number) => void instances.load(target)"
          @size-change="() => void instances.load(1)"
        />
      </section>

      <section>
        <div class="list-toolbar">
          <span class="list-toolbar__note">审批委托</span>
          <el-button
            class="toolbar-create"
            @click="openDelegation"
          >
            新建委托
          </el-button>
        </div>
        <el-table
          v-loading="delegationLoading"
          :data="delegations"
          class="table-list"
        >
          <el-table-column
            label="委托人 → 代理人"
            min-width="200"
          >
            <template #default="{ row }">
              {{ row.fromUserName || `#${row.fromUserId}` }}
              →
              {{ row.toUserName || `#${row.toUserId}` }}
            </template>
          </el-table-column>
          <el-table-column
            label="公司"
            min-width="160"
          >
            <template #default="{ row }">
              {{ companyLabel(row.companyId) }}
            </template>
          </el-table-column>
          <el-table-column
            label="有效期"
            min-width="260"
          >
            <template #default="{ row }">
              {{ formatDateTime(row.startAt) }} ~ {{ formatDateTime(row.endAt) }}
            </template>
          </el-table-column>
          <el-table-column
            prop="reason"
            label="原因"
            min-width="160"
          />
          <el-table-column
            label="状态"
            width="100"
          >
            <template #default="{ row }">
              <span
                class="status-mark"
                :class="row.status === 'ACTIVE' ? 'is-success' : 'is-off'"
              >
                {{ row.status === 'ACTIVE' ? '生效中' : '已撤销' }}
              </span>
            </template>
          </el-table-column>
          <el-table-column
            label="操作"
            width="90"
            align="right"
          >
            <template #default="{ row }">
              <el-button
                v-if="row.status === 'ACTIVE'"
                link
                @click="revokeDelegation(row as WorkflowDelegation)"
              >
                撤销
              </el-button>
            </template>
          </el-table-column>
        </el-table>
        <p class="section-note">
          代理人仅能在委托公司与时间窗内处理委托人的角色待办；委托不突破委托人数据范围。
        </p>
      </section>
    </div>
  </div>

  <el-drawer
    v-model="definitionDetailVisible"
    title="工作流定义"
    size="560px"
  >
    <template v-if="definitionDetail">
      <el-descriptions
        :column="2"
        border
      >
        <el-descriptions-item label="编码">
          {{ definitionDetail.code }}
        </el-descriptions-item>
        <el-descriptions-item label="名称">
          {{ definitionDetail.name }}
        </el-descriptions-item>
        <el-descriptions-item label="单据类型">
          {{ definitionDetail.docType }}
        </el-descriptions-item>
        <el-descriptions-item label="状态">
          {{ labelOf(WORKFLOW_DEFINITION_STATUS_LABEL, definitionDetail.status) }}
        </el-descriptions-item>
      </el-descriptions>
      <h3 class="detail-title">
        审批节点
      </h3>
      <el-table
        :data="definitionDetail.nodes"
        class="table-list"
      >
        <el-table-column
          prop="seqNo"
          label="#"
          width="50"
        />
        <el-table-column
          prop="name"
          label="节点"
          min-width="160"
        />
        <el-table-column
          prop="approverRole"
          label="角色"
          width="120"
        />
        <el-table-column
          label="SLA"
          width="110"
        >
          <template #default="{ row }">
            {{ row.slaMinutes ? `${row.slaMinutes} 分钟` : '—' }}
          </template>
        </el-table-column>
        <el-table-column
          prop="escalationRole"
          label="升级角色"
          width="110"
        >
          <template #default="{ row }">
            {{ row.escalationRole || 'ADMIN' }}
          </template>
        </el-table-column>
      </el-table>
    </template>
    <el-empty
      v-else
      description="加载中"
    />
  </el-drawer>

  <el-drawer
    v-model="instanceDetailVisible"
    title="审批实例"
    size="620px"
  >
    <template v-if="instanceDetail">
      <el-descriptions
        :column="2"
        border
      >
        <el-descriptions-item label="实例">
          {{ instanceDetail.instanceNo }}
        </el-descriptions-item>
        <el-descriptions-item label="状态">
          {{ labelOf(WORKFLOW_INSTANCE_STATUS_LABEL, instanceDetail.status) }}
        </el-descriptions-item>
        <el-descriptions-item label="单据">
          {{ instanceDetail.docType }} #{{ instanceDetail.docId }}
        </el-descriptions-item>
        <el-descriptions-item label="金额">
          {{ formatAmount(instanceDetail.amount) }}
        </el-descriptions-item>
      </el-descriptions>
      <h3 class="detail-title">
        审批节点
      </h3>
      <el-table
        :data="instanceDetail.tasks"
        class="table-list"
      >
        <el-table-column
          prop="seqNo"
          label="#"
          width="50"
        />
        <el-table-column
          prop="approverRole"
          label="角色"
          width="110"
        />
        <el-table-column
          label="状态"
          width="100"
        >
          <template #default="{ row }">
            {{ labelOf(WORKFLOW_TASK_STATUS_LABEL, row.status) }}
          </template>
        </el-table-column>
        <el-table-column
          label="到期/升级"
          width="180"
        >
          <template #default="{ row }">
            {{ row.dueAt ? formatDateTime(row.dueAt) : '—' }}
            <span v-if="row.escalatedAt">（已升级）</span>
          </template>
        </el-table-column>
        <el-table-column
          label="处理人/加签"
          width="160"
        >
          <template #default="{ row }">
            <span v-if="row.assignedUserId">转办 #{{ row.assignedUserId }}</span>
            <span v-if="signatureProgress(row as WorkflowTask)">
              {{ row.assignedUserId ? ' · ' : '' }}{{ signatureProgress(row as WorkflowTask) }}
            </span>
            <span v-if="!row.assignedUserId && !signatureProgress(row as WorkflowTask)">—</span>
          </template>
        </el-table-column>
        <el-table-column
          label="意见"
          min-width="140"
        >
          <template #default="{ row }">
            {{ row.opinion || '—' }}
          </template>
        </el-table-column>
        <el-table-column
          label="操作"
          width="250"
          align="right"
        >
          <template #default="{ row }">
            <template v-if="row.status === 'PENDING'">
              <el-button
                link
                @click="actTask(row.id, true)"
              >
                通过
              </el-button>
              <el-button
                link
                @click="actTask(row.id, false)"
              >
                驳回
              </el-button>
              <el-button
                link
                @click="openTransfer(row as WorkflowTask)"
              >
                转办
              </el-button>
              <el-button
                link
                @click="openSignature(row as WorkflowTask)"
              >
                加签
              </el-button>
              <el-button
                v-if="hasPendingSignature(row as WorkflowTask)"
                link
                @click="signTask(row.id)"
              >
                签署
              </el-button>
            </template>
          </template>
        </el-table-column>
      </el-table>
      <p class="section-note">
        发起于 {{ formatDateTime(instanceDetail.startedAt) }}
      </p>
    </template>
    <el-empty
      v-else
      description="加载中"
    />
  </el-drawer>

  <el-dialog
    v-model="createVisible"
    title="新建工作流定义"
    width="720px"
  >
    <el-alert
      v-if="saveError"
      class="page-alert"
      type="error"
      :title="saveError"
      :closable="false"
      show-icon
    />
    <el-form label-width="100px">
      <div class="form-grid">
        <el-form-item label="编码">
          <el-input v-model="form.code" />
        </el-form-item>
        <el-form-item label="名称">
          <el-input v-model="form.name" />
        </el-form-item>
        <el-form-item label="单据类型">
          <el-input v-model="form.docType" />
        </el-form-item>
        <el-form-item label="版本">
          <el-input v-model="form.versionNo" />
        </el-form-item>
        <el-form-item label="金额下限">
          <el-input-number
            v-model="form.conditionMinAmount"
            :min="0"
            :precision="4"
            :controls="false"
            class="line-number"
          />
        </el-form-item>
        <el-form-item label="金额上限">
          <el-input-number
            v-model="form.conditionMaxAmount"
            :min="0"
            :precision="4"
            :controls="false"
            class="line-number"
          />
        </el-form-item>
      </div>
      <div class="line-head">
        <span class="line-head__title">审批节点</span>
        <el-button
          link
          @click="addNode"
        >
          添加节点
        </el-button>
      </div>
      <el-table
        :data="form.nodes"
        class="table-list"
      >
        <el-table-column
          label="节点名称"
          min-width="220"
        >
          <template #default="{ row }">
            <el-input v-model="row.name" />
          </template>
        </el-table-column>
        <el-table-column
          label="审批角色"
          min-width="150"
        >
          <template #default="{ row }">
            <el-input v-model="row.approverRole" />
          </template>
        </el-table-column>
        <el-table-column
          label="SLA 分钟"
          width="140"
        >
          <template #default="{ row }">
            <el-input-number
              v-model="row.slaMinutes"
              :min="1"
              :max="525600"
              :step="60"
              controls-position="right"
            />
          </template>
        </el-table-column>
        <el-table-column
          label="升级角色"
          width="140"
        >
          <template #default="{ row }">
            <el-input
              v-model="row.escalationRole"
              placeholder="默认 ADMIN"
            />
          </template>
        </el-table-column>
        <el-table-column
          label=""
          width="60"
          align="right"
        >
          <template #default="{ $index }">
            <el-button
              link
              @click="removeNode($index)"
            >
              移除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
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
        创建
      </el-button>
    </template>
  </el-dialog>

  <el-dialog
    v-model="startVisible"
    title="发起审批实例"
    width="480px"
  >
    <el-alert
      v-if="startError"
      class="page-alert"
      type="error"
      :title="startError"
      :closable="false"
      show-icon
    />
    <el-form label-width="92px">
      <el-form-item label="公司">
        <el-select
          v-model="startForm.companyId"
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
      <el-form-item label="单据类型">
        <el-input v-model="startForm.docType" />
      </el-form-item>
      <el-form-item label="单据 ID">
        <el-input-number
          v-model="startForm.docId"
          :min="1"
          :controls="false"
          class="line-number"
        />
      </el-form-item>
      <el-form-item label="金额">
        <el-input-number
          v-model="startForm.amount"
          :min="0"
          :precision="4"
          :controls="false"
          class="line-number"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="startVisible = false">
        取消
      </el-button>
      <el-button
        type="primary"
        :loading="starting"
        @click="submitStart"
      >
        发起
      </el-button>
    </template>
  </el-dialog>

  <el-dialog
    v-model="transferVisible"
    title="转办审批任务"
    width="460px"
  >
    <el-alert
      v-if="transferError"
      class="page-alert"
      type="error"
      :title="transferError"
      :closable="false"
      show-icon
    />
    <el-form label-width="92px">
      <el-form-item label="被转办人">
        <el-select
          v-model="transferForm.toUserId"
          placeholder="选择同角色用户"
        >
          <el-option
            v-for="user in transferCandidates"
            :key="user.id"
            :label="`${user.name}（${user.role}）`"
            :value="user.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="原因">
        <el-input
          v-model="transferForm.reason"
          maxlength="200"
          show-word-limit
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="transferVisible = false">
        取消
      </el-button>
      <el-button
        type="primary"
        :loading="transferring"
        @click="submitTransfer"
      >
        转办
      </el-button>
    </template>
  </el-dialog>

  <el-dialog
    v-model="signatureVisible"
    title="审批加签"
    width="460px"
  >
    <el-alert
      v-if="signatureError"
      class="page-alert"
      type="error"
      :title="signatureError"
      :closable="false"
      show-icon
    />
    <el-form label-width="92px">
      <el-form-item label="加签人">
        <el-select
          v-model="signatureForm.userId"
          placeholder="选择加签人"
        >
          <el-option
            v-for="user in users"
            :key="user.id"
            :label="`${user.name}（${user.role}）`"
            :value="user.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="原因">
        <el-input
          v-model="signatureForm.reason"
          maxlength="200"
          show-word-limit
        />
      </el-form-item>
    </el-form>
    <p class="section-note">
      所有加签人签署后主任务才能通过；发起人不能作为加签人。
    </p>
    <template #footer>
      <el-button @click="signatureVisible = false">
        取消
      </el-button>
      <el-button
        type="primary"
        :loading="signing"
        @click="submitSignature"
      >
        加签
      </el-button>
    </template>
  </el-dialog>

  <el-dialog
    v-model="delegationVisible"
    title="新建审批委托"
    width="520px"
  >
    <el-alert
      v-if="delegationError"
      class="page-alert"
      type="error"
      :title="delegationError"
      :closable="false"
      show-icon
    />
    <el-form label-width="92px">
      <el-form-item label="公司">
        <el-select
          v-model="delegationForm.companyId"
          clearable
          placeholder="不限公司"
        >
          <el-option
            v-for="company in props.companies"
            :key="company.id"
            :label="`${company.code} · ${company.name}`"
            :value="company.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="代理人">
        <el-select
          v-model="delegationForm.toUserId"
          placeholder="选择代理人"
        >
          <el-option
            v-for="user in users"
            :key="user.id"
            :label="`${user.name}（${user.role}）`"
            :value="user.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="时间窗">
        <el-date-picker
          v-model="delegationForm.range"
          type="datetimerange"
          value-format="YYYY-MM-DDTHH:mm:ss"
          start-placeholder="开始"
          end-placeholder="结束"
        />
      </el-form-item>
      <el-form-item label="原因">
        <el-input
          v-model="delegationForm.reason"
          maxlength="200"
          show-word-limit
        />
      </el-form-item>
    </el-form>
    <p class="section-note">
      代理人只能处理委托人在该公司与时间窗内的角色待办，不突破委托人数据范围。
    </p>
    <template #footer>
      <el-button @click="delegationVisible = false">
        取消
      </el-button>
      <el-button
        type="primary"
        :loading="savingDelegation"
        @click="submitDelegation"
      >
        创建
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.workflow-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 28px;
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 20px;
}

.line-number {
  width: 100%;
}

.line-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 8px 0;
  padding-bottom: 8px;
  border-bottom: 1px solid var(--rule);
}

.line-head__title,
.detail-title {
  margin: 0 0 8px;
  color: var(--muted);
  font-size: 12px;
  font-weight: 500;
  letter-spacing: 0.08em;
  text-transform: uppercase;
}

.toolbar-create {
  margin-left: auto;
}
</style>
