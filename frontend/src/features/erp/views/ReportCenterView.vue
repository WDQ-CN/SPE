<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessageBox } from 'element-plus'
import 'element-plus/es/components/message-box/style/css'

import {
  createReportSchedule,
  deleteReportSchedule,
  disableReportSchedule,
  downloadReportRun,
  downloadReportRunExcel,
  enableReportSchedule,
  listCompanies,
  listReportDefinitions,
  listReportRuns,
  listReportSchedules,
  retryReportRun,
  runReport,
  runReportAsync,
  updateReportCaliber,
  type CompanyOption,
  type ReportDefinition,
  type ReportRun,
  type ReportSchedule,
} from '@/features/erp/api'
import { listUserOptions } from '@/features/user/api'
import type { UserOption } from '@/shared/types/dto'
import { REPORT_RUN_STATUS_LABEL, formatDateTime, labelOf, statusTone } from '@/features/erp/format'
import { saveBlob } from '@/shared/download'
import { usePagedList } from '@/shared/composables/usePagedList'
import { useSubmit } from '@/shared/composables/useSubmit'

const definitions = ref<ReportDefinition[]>([])
const companies = ref<CompanyOption[]>([])
const definitionsLoading = ref(false)
const definitionsError = ref('')

const {
  rows: runs,
  total: runsTotal,
  page: runsPage,
  size: runsSize,
  loading: runsLoading,
  error: runsError,
  load: loadRuns,
} = usePagedList<ReportRun>((targetPage, pageSize) =>
  listReportRuns({ page: targetPage, size: pageSize }),
)

const runVisible = ref(false)
const currentDefinition = ref<ReportDefinition | null>(null)
const runForm = reactive<{ companyId: number | undefined; asOf: string }>({
  companyId: undefined,
  asOf: '',
})

const { submitting: running, errorMessage: runError, run: runAction, clearError } = useSubmit()

async function loadDefinitions(): Promise<void> {
  definitionsLoading.value = true
  definitionsError.value = ''
  try {
    definitions.value = await listReportDefinitions()
  } catch (caught) {
    definitions.value = []
    definitionsError.value = caught instanceof Error ? caught.message : '报表目录加载失败'
  } finally {
    definitionsLoading.value = false
  }
}

async function loadCompanies(): Promise<void> {
  try {
    companies.value = await listCompanies()
    runForm.companyId = companies.value[0]?.id
  } catch {
    companies.value = []
  }
}

onMounted(async () => {
  await Promise.all([loadDefinitions(), loadCompanies(), loadOwners()])
  await loadRuns(1)
  await loadSchedules()
})

// ---- 周期调度 ----
const schedules = ref<ReportSchedule[]>([])
const schedulesLoading = ref(false)
const scheduleVisible = ref(false)
const scheduleForm = reactive<{
  companyId: number | undefined
  code: string
  cronExpression: string
  offsetDays: number
}>({ companyId: undefined, code: '', cronExpression: '0 0 3 * * *', offsetDays: 1 })
const {
  submitting: scheduleSaving,
  errorMessage: scheduleError,
  run: runScheduleSave,
  clearError: clearScheduleError,
} = useSubmit()

async function loadSchedules(): Promise<void> {
  schedulesLoading.value = true
  try {
    schedules.value = await listReportSchedules()
  } catch {
    schedules.value = []
  } finally {
    schedulesLoading.value = false
  }
}

function openSchedule(): void {
  scheduleForm.companyId = runForm.companyId ?? companies.value[0]?.id
  scheduleForm.code = definitions.value[0]?.code ?? ''
  scheduleForm.cronExpression = '0 0 3 * * *'
  scheduleForm.offsetDays = 1
  clearScheduleError()
  scheduleVisible.value = true
}

async function submitSchedule(): Promise<void> {
  if (!scheduleForm.companyId || !scheduleForm.code) {
    ElMessage.warning('请选择公司与报表')
    return
  }
  if (!scheduleForm.cronExpression.trim()) {
    ElMessage.warning('请填写 cron 表达式')
    return
  }
  const ok = await runScheduleSave(async () => {
    await createReportSchedule({
      companyId: scheduleForm.companyId as number,
      code: scheduleForm.code,
      cronExpression: scheduleForm.cronExpression.trim(),
      offsetDays: scheduleForm.offsetDays,
    })
  })
  if (ok) {
    scheduleVisible.value = false
    ElMessage.success('周期调度已创建')
    await loadSchedules()
  }
}

async function toggleSchedule(row: ReportSchedule): Promise<void> {
  try {
    if (row.enabled) {
      await disableReportSchedule(row.id)
    } else {
      await enableReportSchedule(row.id)
    }
    await loadSchedules()
  } catch {
    // http 拦截器已提示
  }
}

async function removeSchedule(row: ReportSchedule): Promise<void> {
  const confirmed = await ElMessageBox.confirm(
    `确定删除 ${row.code} 的周期调度吗？`,
    '删除调度',
    { type: 'warning' },
  ).catch(() => false)
  if (confirmed === false) {
    return
  }
  try {
    await deleteReportSchedule(row.id)
    ElMessage.success('已删除')
    await loadSchedules()
  } catch {
    // http 拦截器已提示
  }
}

function openRun(definition: ReportDefinition): void {
  currentDefinition.value = definition
  runForm.companyId = runForm.companyId ?? companies.value[0]?.id
  runForm.asOf = ''
  clearError()
  runVisible.value = true
}

async function submitRun(): Promise<void> {
  if (!currentDefinition.value) {
    return
  }
  if (!runForm.companyId) {
    ElMessage.warning('请选择公司')
    return
  }
  const definition = currentDefinition.value
  const ok = await runAction(async () => {
    await runReport(definition.code, runForm.companyId as number, runForm.asOf || null)
  })
  if (ok) {
    runVisible.value = false
    ElMessage.success('报表已运行')
    await loadRuns(1)
  }
}

async function submitAsync(): Promise<void> {
  if (!currentDefinition.value) {
    return
  }
  if (!runForm.companyId) {
    ElMessage.warning('请选择公司')
    return
  }
  const definition = currentDefinition.value
  const ok = await runAction(async () => {
    await runReportAsync(definition.code, runForm.companyId as number, runForm.asOf || null)
  })
  if (ok) {
    runVisible.value = false
    ElMessage.success('报表已入队，稍后刷新查看结果')
    await loadRuns(1)
  }
}

async function retry(run: ReportRun): Promise<void> {
  try {
    await retryReportRun(run.id)
    ElMessage.success('已重新入队')
    await loadRuns()
  } catch {
    // http 拦截器已提示
  }
}

async function download(run: ReportRun): Promise<void> {
  try {
    const blob = await downloadReportRun(run.id)
    saveBlob(blob, `${run.code}-run${run.id}.csv`)
  } catch {
    // downloadFile 已提示错误
  }
}

async function downloadExcel(run: ReportRun): Promise<void> {
  try {
    const blob = await downloadReportRunExcel(run.id)
    saveBlob(blob, `${run.code}-run${run.id}.xlsx`)
  } catch {
    // downloadFile 已提示错误
  }
}

// ---- 口径登记（BI-008）----

const caliberVisible = ref(false)
const caliberDefinition = ref<ReportDefinition | null>(null)
const caliberForm = reactive<{
  caliber: string
  dataScopeNote: string
  refreshNote: string
  ownerId: number | undefined
}>({ caliber: '', dataScopeNote: '', refreshNote: '', ownerId: undefined })
const owners = ref<UserOption[]>([])
const {
  submitting: caliberSaving,
  errorMessage: caliberError,
  run: runCaliberSave,
  clearError: clearCaliberError,
} = useSubmit()

async function loadOwners(): Promise<void> {
  try {
    owners.value = await listUserOptions(['ADMIN', 'MANAGER'])
  } catch {
    owners.value = []
  }
}

function ownerName(definition: ReportDefinition): string {
  if (!definition.ownerId) {
    return '—'
  }
  const owner = owners.value.find((user) => user.id === definition.ownerId)
  return owner ? owner.name : `#${definition.ownerId}`
}

function openCaliber(definition: ReportDefinition): void {
  caliberDefinition.value = definition
  caliberForm.caliber = definition.caliber ?? ''
  caliberForm.dataScopeNote = definition.dataScopeNote ?? ''
  caliberForm.refreshNote = definition.refreshNote ?? ''
  caliberForm.ownerId = definition.ownerId ?? owners.value[0]?.id
  clearCaliberError()
  caliberVisible.value = true
}

async function submitCaliber(): Promise<void> {
  if (!caliberDefinition.value) {
    return
  }
  if (
    !caliberForm.caliber.trim() ||
    !caliberForm.dataScopeNote.trim() ||
    !caliberForm.refreshNote.trim() ||
    !caliberForm.ownerId
  ) {
    ElMessage.warning('指标定义、数据范围、刷新频率与负责人需全部填写')
    return
  }
  const ok = await runCaliberSave(async () => {
    await updateReportCaliber(caliberDefinition.value!.id, {
      caliber: caliberForm.caliber.trim(),
      dataScopeNote: caliberForm.dataScopeNote.trim(),
      refreshNote: caliberForm.refreshNote.trim(),
      ownerId: caliberForm.ownerId as number,
    })
  })
  if (ok) {
    caliberVisible.value = false
    ElMessage.success('口径已登记')
    await loadDefinitions()
  }
}
</script>

<template>
  <PageHeader
    eyebrow="ERP / REPORTING"
    title="报表中心"
    :description="`${definitions.length} 张固定报表 · 运行结果保存快照，可重复导出 CSV / Excel`"
  >
    <template #actions>
      <el-button
        :loading="definitionsLoading"
        @click="loadDefinitions"
      >
        刷新目录
      </el-button>
    </template>
  </PageHeader>

  <el-alert
    v-if="definitionsError"
    class="page-alert"
    type="error"
    :title="definitionsError"
    :closable="false"
    show-icon
  >
    <el-button
      link
      @click="loadDefinitions"
    >
      重试
    </el-button>
  </el-alert>

  <SectionCard
    title="报表目录"
    delay="0s"
  >
    <el-table
      v-loading="definitionsLoading"
      :data="definitions"
      :border="false"
      class="table-list"
    >
      <el-table-column
        label="代码"
        min-width="160"
      >
        <template #default="{ row }">
          <span class="mono">{{ (row as ReportDefinition).code }}</span>
        </template>
      </el-table-column>
      <el-table-column
        prop="name"
        label="报表"
        min-width="180"
      />
      <el-table-column
        label="说明"
        min-width="300"
      >
        <template #default="{ row }">
          {{ (row as ReportDefinition).description || '—' }}
        </template>
      </el-table-column>
      <el-table-column
        label="状态"
        width="100"
      >
        <template #default="{ row }">
          <span
            class="status-mark"
            :class="(row as ReportDefinition).status === 'ACTIVE' ? 'is-success' : 'is-off'"
          >
            {{ (row as ReportDefinition).status === 'ACTIVE' ? '可运行' : '停用' }}
          </span>
        </template>
      </el-table-column>
      <el-table-column
        label="口径"
        min-width="220"
      >
        <template #default="{ row }">
          <span v-if="(row as ReportDefinition).caliber">
            {{ (row as ReportDefinition).caliber }}
          </span>
          <el-button
            v-else
            link
            @click="openCaliber(row as ReportDefinition)"
          >
            待登记
          </el-button>
        </template>
      </el-table-column>
      <el-table-column
        label="负责人"
        width="110"
      >
        <template #default="{ row }">
          {{ ownerName(row as ReportDefinition) }}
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
            :disabled="(row as ReportDefinition).status !== 'ACTIVE'"
            @click="openRun(row as ReportDefinition)"
          >
            运行
          </el-button>
          <el-button
            link
            @click="openCaliber(row as ReportDefinition)"
          >
            口径
          </el-button>
        </template>
      </el-table-column>
    </el-table>
  </SectionCard>

  <SectionCard
    title="周期调度"
    delay="0.05s"
  >
    <template #actions>
      <el-button
        type="primary"
        size="small"
        @click="openSchedule"
      >
        新建调度
      </el-button>
    </template>
    <el-table
      v-loading="schedulesLoading"
      :data="schedules"
      :border="false"
      class="table-list"
      empty-text="尚未配置周期调度"
    >
      <el-table-column
        label="报表"
        min-width="190"
      >
        <template #default="{ row }">
          {{ (row as ReportSchedule).reportName }}
          <span class="mono">{{ (row as ReportSchedule).code }}</span>
        </template>
      </el-table-column>
      <el-table-column
        label="公司"
        width="90"
      >
        <template #default="{ row }">
          {{ (row as ReportSchedule).companyId }}
        </template>
      </el-table-column>
      <el-table-column
        label="cron（UTC）"
        min-width="150"
      >
        <template #default="{ row }">
          <span class="mono">{{ (row as ReportSchedule).cronExpression }}</span>
        </template>
      </el-table-column>
      <el-table-column
        label="截止日偏移"
        width="110"
      >
        <template #default="{ row }">
          {{ (row as ReportSchedule).asOfOffsetDays }} 天
        </template>
      </el-table-column>
      <el-table-column
        label="下次运行"
        min-width="170"
      >
        <template #default="{ row }">
          {{ formatDateTime((row as ReportSchedule).nextRunAt) }}
        </template>
      </el-table-column>
      <el-table-column
        label="状态"
        width="100"
      >
        <template #default="{ row }">
          <span
            class="status-mark"
            :class="(row as ReportSchedule).enabled ? 'is-success' : 'is-off'"
          >
            {{ (row as ReportSchedule).enabled ? '启用' : '停用' }}
          </span>
        </template>
      </el-table-column>
      <el-table-column
        label="操作"
        width="150"
        align="right"
      >
        <template #default="{ row }">
          <el-button
            link
            @click="toggleSchedule(row as ReportSchedule)"
          >
            {{ (row as ReportSchedule).enabled ? '停用' : '启用' }}
          </el-button>
          <el-button
            link
            type="danger"
            @click="removeSchedule(row as ReportSchedule)"
          >
            删除
          </el-button>
        </template>
      </el-table-column>
    </el-table>
  </SectionCard>

  <SectionCard
    title="运行记录"
    delay="0.1s"
  >
    <el-alert
      v-if="runsError"
      class="page-alert"
      type="error"
      :title="runsError"
      :closable="false"
      show-icon
    >
      <el-button
        link
        @click="loadRuns()"
      >
        重试
      </el-button>
    </el-alert>
    <el-table
      v-loading="runsLoading"
      :data="runs"
      :border="false"
      class="table-list"
      empty-text="尚未运行报表"
    >
      <el-table-column
        label="报表"
        min-width="190"
      >
        <template #default="{ row }">
          {{ (row as ReportRun).name }} <span class="mono">{{ (row as ReportRun).code }}</span>
        </template>
      </el-table-column>
      <el-table-column
        label="公司"
        width="100"
      >
        <template #default="{ row }">
          {{ (row as ReportRun).companyId }}
        </template>
      </el-table-column>
      <el-table-column
        label="截止日"
        width="120"
      >
        <template #default="{ row }">
          {{ (row as ReportRun).asOf || '—' }}
        </template>
      </el-table-column>
      <el-table-column
        label="状态"
        width="110"
      >
        <template #default="{ row }">
          <span
            class="status-mark"
            :class="statusTone((row as ReportRun).status)"
          >
            {{ labelOf(REPORT_RUN_STATUS_LABEL, (row as ReportRun).status) }}
          </span>
        </template>
      </el-table-column>
      <el-table-column
        label="行数"
        align="right"
        width="90"
      >
        <template #default="{ row }">
          {{ (row as ReportRun).rowCount }}
        </template>
      </el-table-column>
      <el-table-column
        label="尝试"
        align="right"
        width="70"
      >
        <template #default="{ row }">
          {{ (row as ReportRun).attempts }}
        </template>
      </el-table-column>
      <el-table-column
        label="耗时"
        align="right"
        width="100"
      >
        <template #default="{ row }">
          {{ (row as ReportRun).durationMs ?? '—' }} ms
        </template>
      </el-table-column>
      <el-table-column
        label="运行时间"
        min-width="160"
      >
        <template #default="{ row }">
          {{ formatDateTime((row as ReportRun).createdAt) }}
        </template>
      </el-table-column>
      <el-table-column
        label="操作"
        width="210"
        align="right"
      >
        <template #default="{ row }">
          <el-button
            v-if="(row as ReportRun).status === 'SUCCESS'"
            link
            @click="download(row as ReportRun)"
          >
            导出 CSV
          </el-button>
          <el-button
            v-if="(row as ReportRun).status === 'SUCCESS'"
            link
            @click="downloadExcel(row as ReportRun)"
          >
            导出 Excel
          </el-button>
          <el-button
            v-if="(row as ReportRun).status === 'FAILED'"
            link
            @click="retry(row as ReportRun)"
          >
            重试
          </el-button>
        </template>
      </el-table-column>
    </el-table>
    <ListPagination
      v-model:page="runsPage"
      v-model:size="runsSize"
      :total="runsTotal"
      class="list-pager"
      @change="(target: number) => void loadRuns(target)"
      @size-change="() => void loadRuns(1)"
    />
  </SectionCard>

  <el-dialog
    v-model="runVisible"
    :title="`运行报表 · ${currentDefinition?.name ?? ''}`"
    width="440px"
  >
    <el-alert
      v-if="runError"
      class="page-alert"
      type="error"
      :title="runError"
      :closable="false"
      show-icon
    />
    <el-form label-width="84px">
      <el-form-item label="公司">
        <el-select
          v-model="runForm.companyId"
          placeholder="选择公司"
        >
          <el-option
            v-for="company in companies"
            :key="company.id"
            :label="`${company.code} · ${company.name}`"
            :value="company.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="截止日">
        <el-date-picker
          v-model="runForm.asOf"
          type="date"
          value-format="YYYY-MM-DD"
          placeholder="默认今天"
          class="date-picker"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="runVisible = false">
        取消
      </el-button>
      <el-button
        :loading="running"
        @click="submitAsync"
      >
        异步运行
      </el-button>
      <el-button
        type="primary"
        :loading="running"
        @click="submitRun"
      >
        同步运行
      </el-button>
    </template>
  </el-dialog>

  <el-dialog
    v-model="scheduleVisible"
    title="新建周期调度"
    width="520px"
  >
    <el-alert
      v-if="scheduleError"
      class="page-alert"
      type="error"
      :title="scheduleError"
      :closable="false"
      show-icon
    />
    <el-form label-width="110px">
      <el-form-item label="公司">
        <el-select
          v-model="scheduleForm.companyId"
          placeholder="选择公司"
        >
          <el-option
            v-for="company in companies"
            :key="company.id"
            :label="`${company.code} · ${company.name}`"
            :value="company.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="报表">
        <el-select
          v-model="scheduleForm.code"
          filterable
        >
          <el-option
            v-for="definition in definitions"
            :key="definition.code"
            :label="`${definition.code} · ${definition.name}`"
            :value="definition.code"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="cron（UTC）">
        <el-input
          v-model="scheduleForm.cronExpression"
          placeholder="如 0 0 3 * * *"
        />
      </el-form-item>
      <el-form-item label="截止日偏移">
        <el-input-number
          v-model="scheduleForm.offsetDays"
          :min="0"
          :max="30"
          :controls="false"
          class="date-picker"
        />
        <span class="schedule-hint">0=今天，1=昨天</span>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="scheduleVisible = false">
        取消
      </el-button>
      <el-button
        type="primary"
        :loading="scheduleSaving"
        @click="submitSchedule"
      >
        保存
      </el-button>
    </template>
  </el-dialog>

  <el-dialog
    v-model="caliberVisible"
    :title="`口径登记 · ${caliberDefinition?.name ?? ''}`"
    width="560px"
  >
    <el-alert
      v-if="caliberError"
      class="page-alert"
      type="error"
      :title="caliberError"
      :closable="false"
      show-icon
    />
    <el-form label-width="110px">
      <el-form-item label="指标定义/公式">
        <el-input
          v-model="caliberForm.caliber"
          type="textarea"
          :rows="2"
          maxlength="500"
          show-word-limit
          placeholder="如 按仓库/物料汇总在库数量×移动平均单价之和"
        />
      </el-form-item>
      <el-form-item label="数据范围">
        <el-input
          v-model="caliberForm.dataScopeNote"
          maxlength="200"
          placeholder="如 按公司过滤；PLANT/WAREHOUSE 待细分"
        />
      </el-form-item>
      <el-form-item label="刷新频率">
        <el-input
          v-model="caliberForm.refreshNote"
          maxlength="200"
          placeholder="如 手动实时；周期调度每日 03:00 UTC"
        />
      </el-form-item>
      <el-form-item label="负责人">
        <el-select
          v-model="caliberForm.ownerId"
          placeholder="选择 ADMIN/MANAGER"
        >
          <el-option
            v-for="owner in owners"
            :key="owner.id"
            :label="`${owner.name}（${owner.role}）`"
            :value="owner.id"
          />
        </el-select>
      </el-form-item>
    </el-form>
    <p
      v-if="caliberDefinition?.caliberUpdatedAt"
      class="section-note"
    >
      上次变更 {{ formatDateTime(caliberDefinition.caliberUpdatedAt) }}（操作人
      #{{ caliberDefinition.caliberUpdatedBy }}）
    </p>
    <template #footer>
      <el-button @click="caliberVisible = false">
        取消
      </el-button>
      <el-button
        type="primary"
        :loading="caliberSaving"
        @click="submitCaliber"
      >
        保存口径
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.date-picker {
  width: 100%;
}

.schedule-hint {
  margin-left: 8px;
  color: var(--muted);
  font-size: 12px;
}
</style>
