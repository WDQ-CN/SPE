<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'

import {
  acknowledgeRecallNotice,
  cancelQualityRecall,
  closeQualityRecall,
  createQualityRecall,
  generateRecallNotices,
  listRecallNotices,
  pageQualityRecalls,
  sendRecallNotice,
  type CompanyOption,
  type ItemOption,
  type QualityRecallNoticeRow,
  type QualityRecallRow,
} from '@/features/erp/api'
import { formatQty, statusTone } from '@/features/erp/format'
import { usePagedList } from '@/shared/composables/usePagedList'
import { useSubmit } from '@/shared/composables/useSubmit'
import type { SupplierSummary } from '@/shared/types/dto'

const props = defineProps<{
  companies: CompanyOption[]
  items: ItemOption[]
  suppliers: SupplierSummary[]
  companyId?: number
}>()

const STATUS_LABEL: Record<string, string> = {
  OPEN: '进行中',
  CLOSED: '已关闭',
  CANCELED: '已取消',
}
const NOTICE_STATUS_LABEL: Record<string, string> = {
  PENDING: '待发送',
  SENT: '已发送',
  ACKNOWLEDGED: '已回执',
}
const statusOptions = Object.entries(STATUS_LABEL)
const status = ref('')
const supplierNames = computed(
  () => new Map(props.suppliers.map((supplier) => [supplier.id, supplier.name])),
)

const { rows, total, page, size, loading, error, load } = usePagedList<QualityRecallRow>(
  (targetPage, pageSize) =>
    pageQualityRecalls(
      targetPage,
      pageSize,
      props.companyId,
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
  itemId: number | undefined
  lotNo: string
  supplierId: number | undefined
  reason: string
}>({ companyId: undefined, itemId: undefined, lotNo: '', supplierId: undefined, reason: '' })
const { submitting: saving, errorMessage: saveError, run: runSave, clearError } = useSubmit()

function openCreate(): void {
  form.companyId = props.companyId ?? props.companies[0]?.id
  form.itemId = undefined
  form.lotNo = ''
  form.supplierId = undefined
  form.reason = ''
  clearError()
  createVisible.value = true
}

async function submit(): Promise<void> {
  if (!form.companyId || !form.itemId) {
    ElMessage.warning('请选择公司与物料')
    return
  }
  if (!form.lotNo.trim() || !form.reason.trim()) {
    ElMessage.warning('批次与召回原因不能为空')
    return
  }
  const ok = await runSave(async () => {
    await createQualityRecall({
      companyId: form.companyId as number,
      itemId: form.itemId as number,
      lotNo: form.lotNo.trim(),
      supplierId: form.supplierId ?? null,
      reason: form.reason.trim(),
    })
  })
  if (ok) {
    createVisible.value = false
    ElMessage.success('召回已创建并冻结批次库存')
    await load(1)
  }
}

async function close(row: QualityRecallRow): Promise<void> {
  const result = await ElMessageBox.prompt('请输入召回处置结论', '关闭召回', {
    inputValidator: (value) => Boolean(value && value.trim()) || '处置结论不能为空',
    type: 'warning',
  }).catch(() => null)
  if (!result) {
    return
  }
  try {
    await closeQualityRecall(row.id, result.value.trim())
    ElMessage.success('召回已关闭')
    await load()
  } catch {
    // http 拦截器已提示
  }
}

async function cancel(row: QualityRecallRow): Promise<void> {
  const result = await ElMessageBox.prompt('取消原因（可空）', '取消召回', {
    inputPlaceholder: '误判/重复创建',
  }).catch(() => null)
  if (!result) {
    return
  }
  try {
    await cancelQualityRecall(row.id, result.value.trim() || null)
    ElMessage.success('召回已取消，库存冻结已释放')
    await load()
  } catch {
    // http 拦截器已提示
  }
}

const noticeVisible = ref(false)
const noticeRecall = ref<QualityRecallRow | null>(null)
const notices = ref<QualityRecallNoticeRow[]>([])
const noticeLoading = ref(false)
const noticeBusy = ref(false)

async function openNotices(row: QualityRecallRow): Promise<void> {
  noticeRecall.value = row
  noticeVisible.value = true
  await reloadNotices()
}

async function reloadNotices(): Promise<void> {
  const recall = noticeRecall.value
  if (!recall) {
    return
  }
  noticeLoading.value = true
  try {
    notices.value = await listRecallNotices(recall.id)
  } catch {
    // http 拦截器已提示
  } finally {
    noticeLoading.value = false
  }
}

async function generateNotices(): Promise<void> {
  const recall = noticeRecall.value
  if (!recall) {
    return
  }
  noticeBusy.value = true
  try {
    notices.value = await generateRecallNotices(recall.id)
    ElMessage.success(
      notices.value.length > 0
        ? `已生成/刷新 ${notices.value.length} 个客户通知`
        : '该批次没有已发货客户，未生成通知',
    )
  } catch {
    // http 拦截器已提示
  } finally {
    noticeBusy.value = false
  }
}

async function sendNotice(row: QualityRecallNoticeRow): Promise<void> {
  const recall = noticeRecall.value
  if (!recall) {
    return
  }
  noticeBusy.value = true
  try {
    await sendRecallNotice(recall.id, row.id)
    ElMessage.success('已标记为已发送')
    await reloadNotices()
  } catch {
    // http 拦截器已提示
  } finally {
    noticeBusy.value = false
  }
}

async function acknowledgeNotice(row: QualityRecallNoticeRow): Promise<void> {
  const recall = noticeRecall.value
  if (!recall) {
    return
  }
  noticeBusy.value = true
  try {
    await acknowledgeRecallNotice(recall.id, row.id)
    ElMessage.success('已登记客户回执')
    await reloadNotices()
  } catch {
    // http 拦截器已提示
  } finally {
    noticeBusy.value = false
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
        v-model="status"
        class="list-toolbar__select"
        placeholder="状态"
        clearable
        aria-label="召回状态"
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
        新建召回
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
        label="召回编号"
        min-width="160"
      >
        <template #default="{ row }">
          <span class="mono">{{ (row as QualityRecallRow).recallNo }}</span>
        </template>
      </el-table-column>
      <el-table-column
        label="物料"
        min-width="180"
      >
        <template #default="{ row }">
          {{ (row as QualityRecallRow).itemCode }} · {{ (row as QualityRecallRow).itemName }}
        </template>
      </el-table-column>
      <el-table-column
        label="批次"
        min-width="130"
      >
        <template #default="{ row }">
          <span class="mono">{{ (row as QualityRecallRow).lotNo }}</span>
        </template>
      </el-table-column>
      <el-table-column
        label="供应商"
        min-width="140"
      >
        <template #default="{ row }">
          {{
            (row as QualityRecallRow).supplierId
              ? supplierNames.get((row as QualityRecallRow).supplierId as number) ??
                `#${(row as QualityRecallRow).supplierId}`
              : '—'
          }}
        </template>
      </el-table-column>
      <el-table-column
        label="冻结数量"
        align="right"
        width="110"
      >
        <template #default="{ row }">
          {{ formatQty((row as QualityRecallRow).heldQty) }}
        </template>
      </el-table-column>
      <el-table-column
        label="状态"
        width="100"
      >
        <template #default="{ row }">
          <span
            class="status-mark"
            :class="statusTone((row as QualityRecallRow).status)"
          >
            {{ STATUS_LABEL[(row as QualityRecallRow).status] ?? (row as QualityRecallRow).status }}
          </span>
        </template>
      </el-table-column>
      <el-table-column
        prop="reason"
        label="原因"
        min-width="180"
        show-overflow-tooltip
      />
      <el-table-column
        label="操作"
        width="230"
      >
        <template #default="{ row }">
          <el-button
            link
            @click="openNotices(row as QualityRecallRow)"
          >
            客户通知
          </el-button>
          <el-button
            v-if="(row as QualityRecallRow).status === 'OPEN'"
            link
            type="success"
            @click="close(row as QualityRecallRow)"
          >
            关闭
          </el-button>
          <el-button
            v-if="(row as QualityRecallRow).status === 'OPEN'"
            link
            type="danger"
            @click="cancel(row as QualityRecallRow)"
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
    title="新建质量召回"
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
      <el-form-item label="召回原因">
        <el-input
          v-model="form.reason"
          type="textarea"
          :rows="3"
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
        创建并冻结库存
      </el-button>
    </template>
  </el-dialog>

  <el-dialog
    v-model="noticeVisible"
    :title="`召回客户通知 · ${noticeRecall?.recallNo ?? ''}`"
    width="920px"
  >
    <div class="notice-toolbar">
      <span>
        批次 <span class="mono">{{ noticeRecall?.lotNo }}</span> ·
        按已发货客户汇总，重复生成只刷新影响面、不重置通知状态
      </span>
      <el-button
        v-if="noticeRecall?.status === 'OPEN'"
        type="primary"
        :loading="noticeBusy"
        @click="generateNotices"
      >
        生成 / 刷新客户影响
      </el-button>
    </div>
    <el-alert
      v-if="noticeRecall?.status !== 'OPEN'"
      class="page-alert"
      type="info"
      title="召回已结束，仅可查看历史通知"
      :closable="false"
      show-icon
    />
    <el-table
      v-loading="noticeLoading"
      :data="notices"
      class="table-list"
    >
      <el-table-column
        label="客户"
        min-width="170"
      >
        <template #default="{ row }">
          {{ (row as QualityRecallNoticeRow).customerCode }} ·
          {{ (row as QualityRecallNoticeRow).customerName }}
        </template>
      </el-table-column>
      <el-table-column
        label="发货单"
        align="right"
        width="90"
      >
        <template #default="{ row }">
          {{ (row as QualityRecallNoticeRow).shipmentCount }}
        </template>
      </el-table-column>
      <el-table-column
        label="涉及数量"
        align="right"
        width="110"
      >
        <template #default="{ row }">
          {{ formatQty((row as QualityRecallNoticeRow).shippedQty) }}
        </template>
      </el-table-column>
      <el-table-column
        prop="channel"
        label="渠道"
        width="90"
      />
      <el-table-column
        label="状态"
        width="100"
      >
        <template #default="{ row }">
          <span
            class="status-mark"
            :class="statusTone((row as QualityRecallNoticeRow).status)"
          >
            {{
              NOTICE_STATUS_LABEL[(row as QualityRecallNoticeRow).status] ??
                (row as QualityRecallNoticeRow).status
            }}
          </span>
        </template>
      </el-table-column>
      <el-table-column
        prop="message"
        label="通知内容"
        min-width="260"
        show-overflow-tooltip
      />
      <el-table-column
        label="操作"
        width="110"
        align="right"
      >
        <template #default="{ row }">
          <el-button
            v-if="(row as QualityRecallNoticeRow).status === 'PENDING'"
            link
            :disabled="noticeBusy"
            @click="sendNotice(row as QualityRecallNoticeRow)"
          >
            标记已发送
          </el-button>
          <el-button
            v-if="(row as QualityRecallNoticeRow).status === 'SENT'"
            link
            :disabled="noticeBusy"
            @click="acknowledgeNotice(row as QualityRecallNoticeRow)"
          >
            登记回执
          </el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-empty
      v-if="!noticeLoading && notices.length === 0"
      description="尚无客户通知：批次未发货，或尚未生成"
    />
  </el-dialog>
</template>

<style scoped>
.toolbar-create {
  margin-left: auto;
}

.notice-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 12px;
}
</style>
