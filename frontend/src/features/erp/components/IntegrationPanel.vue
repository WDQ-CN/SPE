<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessageBox } from 'element-plus'
import 'element-plus/es/components/message-box/style/css'

import {
  changeInboundSourceStatus,
  createInboundSource,
  createSubscription,
  disableSubscription,
  dispatchOutbox,
  enableSubscription,
  getIntegrationReconciliation,
  listDeliveries,
  pageInboundEvents,
  pageInboundSources,
  pageOutbox,
  pageSubscriptions,
  replayOutbox,
  type CompanyOption,
  type DeliveryRow,
  type InboundEventRow,
  type InboundSourceRow,
  type IntegrationReconciliation,
  type OutboxRow,
  type SubscriptionRow,
} from '@/features/erp/api'
import {
  DELIVERY_STATUS_LABEL,
  OUTBOX_STATUS_LABEL,
  SUBSCRIPTION_STATUS_LABEL,
  formatDateTime,
  labelOf,
  statusTone,
} from '@/features/erp/format'
import { usePagedList } from '@/shared/composables/usePagedList'
import { useSubmit } from '@/shared/composables/useSubmit'

const props = defineProps<{ companies: CompanyOption[] }>()

const companyId = ref<number | undefined>(props.companies[0]?.id)
const outboxStatus = ref('')

const subscriptions = usePagedList<SubscriptionRow>((page, size) =>
  companyId.value
    ? pageSubscriptions(page, size, companyId.value)
    : Promise.resolve({ list: [], total: 0, page, size }),
)

const outbox = usePagedList<OutboxRow>((page, size) =>
  pageOutbox({ page, size, status: outboxStatus.value || undefined }),
)

const inboundSources = usePagedList<InboundSourceRow>((page, size) =>
  companyId.value
    ? pageInboundSources(companyId.value, page, size)
    : Promise.resolve({ list: [], total: 0, page, size }),
)

const outboxStatusOptions = Object.entries(OUTBOX_STATUS_LABEL)

onMounted(() => {
  if (companyId.value) {
    void subscriptions.load(1)
    void inboundSources.load(1)
  }
  void outbox.load(1)
  void loadReconciliation()
})

function onCompanyChange(): void {
  if (companyId.value) {
    void subscriptions.load(1)
    void inboundSources.load(1)
  }
}

function searchSubscriptions(): void {
  void subscriptions.load(1)
}

function searchInbound(): void {
  void inboundSources.load(1)
}

async function searchOutbox(): Promise<void> {
  void outbox.load(1)
}

async function replay(row: OutboxRow): Promise<void> {
  const confirmed = await ElMessageBox.confirm(
    `确定要重放 outbox 事件 #${row.id}（${row.eventType}）吗？`,
    '重放确认',
    { type: 'warning' },
  ).catch(() => false)
  if (confirmed === false) {
    return
  }
  try {
    await replayOutbox(row.id)
    ElMessage.success('事件已重置为待发送，将在下次派发时处理')
    await outbox.load()
  } catch {
    // http 拦截器已提示
  }
}

// ---- 入站 Webhook ----

const inboundVisible = ref(false)
const inboundSaving = ref(false)
const inboundError = ref('')
const inboundForm = reactive<{ source: string; secret: string }>({ source: '', secret: '' })

function openInboundCreate(): void {
  inboundForm.source = ''
  inboundForm.secret = ''
  inboundError.value = ''
  inboundVisible.value = true
}

async function submitInbound(): Promise<void> {
  if (!companyId.value) {
    ElMessage.warning('请选择公司')
    return
  }
  if (!/^[a-zA-Z0-9-]{2,32}$/.test(inboundForm.source.trim())) {
    inboundError.value = '来源标识只能包含字母/数字/-，长度 2~32'
    return
  }
  if (inboundForm.secret.trim().length < 16) {
    inboundError.value = '密钥长度至少 16 位'
    return
  }
  inboundSaving.value = true
  inboundError.value = ''
  try {
    await createInboundSource({
      companyId: companyId.value,
      source: inboundForm.source.trim(),
      secret: inboundForm.secret.trim(),
    })
    inboundVisible.value = false
    ElMessage.success('入站来源已创建')
    await inboundSources.load(1)
  } catch (caught) {
    inboundError.value = caught instanceof Error ? caught.message : '入站来源创建失败'
  } finally {
    inboundSaving.value = false
  }
}

async function toggleInbound(source: InboundSourceRow): Promise<void> {
  const next = source.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
  try {
    await changeInboundSourceStatus(source.id, next, source.version)
    ElMessage.success(next === 'ACTIVE' ? '已启用' : '已停用')
    await inboundSources.load()
  } catch {
    // http 拦截器已提示
  }
}

const inboundEventsVisible = ref(false)
const inboundEventsTitle = ref('')
const inboundEvents = ref<InboundEventRow[]>([])
const inboundEventsLoading = ref(false)

async function openInboundEvents(source: InboundSourceRow): Promise<void> {
  inboundEventsVisible.value = true
  inboundEventsTitle.value = `${source.source} · 入站事件`
  inboundEventsLoading.value = true
  try {
    const result = await pageInboundEvents(source.id, 1, 100)
    inboundEvents.value = result.list
  } catch {
    inboundEvents.value = []
  } finally {
    inboundEventsLoading.value = false
  }
}

async function toggleSubscription(row: SubscriptionRow): Promise<void> {
  try {
    if (row.status === 'ACTIVE') {
      await disableSubscription(row.id)
      ElMessage.success('订阅已停用')
    } else {
      await enableSubscription(row.id)
      ElMessage.success('订阅已启用')
    }
    await subscriptions.load()
  } catch {
    // http 拦截器已提示
  }
}

const createVisible = ref(false)
const createdSecret = ref('')
const secretVisible = ref(false)
const form = reactive<{ url: string; eventTypes: string; secret: string }>({
  url: '',
  eventTypes: 'SalesInvoiced,GoodsReceived',
  secret: '',
})

const { submitting: saving, errorMessage: saveError, run: runSave, clearError } = useSubmit()

function openCreate(): void {
  form.url = ''
  form.eventTypes = 'SalesInvoiced,GoodsReceived'
  form.secret = ''
  clearError()
  createVisible.value = true
}

async function submit(): Promise<void> {
  if (!companyId.value) {
    ElMessage.warning('请选择公司')
    return
  }
  if (!form.url.trim()) {
    ElMessage.warning('请填写 Webhook URL')
    return
  }
  const types = form.eventTypes
    .split(',')
    .map((item) => item.trim())
    .filter(Boolean)
  if (types.length === 0) {
    ElMessage.warning('至少订阅一个事件类型')
    return
  }
  const ok = await runSave(async () => {
    const result = await createSubscription({
      companyId: companyId.value as number,
      url: form.url.trim(),
      eventTypes: types,
      secret: form.secret.trim() || null,
    })
    createdSecret.value = result.secret
  })
  if (ok) {
    createVisible.value = false
    secretVisible.value = true
    await subscriptions.load(1)
  }
}

const deliveriesVisible = ref(false)
const deliveries = ref<DeliveryRow[]>([])
const deliveriesLoading = ref(false)
const deliveriesTitle = ref('')

async function openDeliveries(row: OutboxRow): Promise<void> {
  deliveriesVisible.value = true
  deliveriesTitle.value = `${row.eventType} #${row.id}`
  deliveriesLoading.value = true
  try {
    deliveries.value = await listDeliveries(row.id)
  } catch {
    deliveries.value = []
  } finally {
    deliveriesLoading.value = false
  }
}

const dispatching = ref(false)
const lastDispatch = ref<number | null>(null)

// ---- 集成对账（INT-012）----
const reconciliation = ref<IntegrationReconciliation | null>(null)
const reconciliationLoading = ref(false)
const reconciliationError = ref('')

async function loadReconciliation(): Promise<void> {
  reconciliationLoading.value = true
  reconciliationError.value = ''
  try {
    reconciliation.value = await getIntegrationReconciliation()
  } catch (caught) {
    reconciliation.value = null
    reconciliationError.value = caught instanceof Error ? caught.message : '集成对账加载失败'
  } finally {
    reconciliationLoading.value = false
  }
}

async function dispatch(): Promise<void> {
  dispatching.value = true
  try {
    lastDispatch.value = await dispatchOutbox()
    ElMessage.success(`已派发 ${lastDispatch.value} 条事件`)
    await outbox.load()
  } catch {
    // http 拦截器已提示
  } finally {
    dispatching.value = false
  }
}
</script>

<template>
  <div>
    <div
      class="reconcile-head"
      aria-live="polite"
    >
      <span class="list-toolbar__note">集成对账（近 7 天）</span>
      <span
        v-if="reconciliation"
        class="status-mark"
        :class="reconciliation.healthy ? 'is-success' : 'is-warning'"
      >
        {{ reconciliation.healthy ? '投递健康' : '存在差异' }}
      </span>
      <span
        v-if="reconciliation"
        class="reconcile-metric"
      >
        成功率 {{ (reconciliation.deliverySuccessRate * 100).toFixed(1) }}% · 已发
        {{ reconciliation.outboxSent }} · 死信 {{ reconciliation.outboxDead }} · 失败投递
        {{ reconciliation.deliveryFailed }} · 超时待发 {{ reconciliation.stalePending }}
      </span>
      <el-button
        size="small"
        :loading="reconciliationLoading"
        @click="loadReconciliation"
      >
        刷新
      </el-button>
    </div>
    <el-alert
      v-if="reconciliationError"
      class="page-alert"
      type="error"
      :title="reconciliationError"
      :closable="false"
      show-icon
    />
    <el-table
      v-if="reconciliation && reconciliation.failedDeliveries.length > 0"
      :data="reconciliation.failedDeliveries"
      class="table-list"
      max-height="220"
    >
      <el-table-column
        label="事件"
        width="170"
      >
        <template #default="{ row }">
          {{ row.eventType || '—' }} #{{ row.outboxId }}
        </template>
      </el-table-column>
      <el-table-column
        prop="url"
        label="订阅"
        min-width="200"
        show-overflow-tooltip
      />
      <el-table-column
        prop="attempts"
        label="尝试"
        width="70"
        align="right"
      />
      <el-table-column
        label="HTTP"
        width="80"
        align="right"
      >
        <template #default="{ row }">
          {{ row.responseStatus ?? '—' }}
        </template>
      </el-table-column>
      <el-table-column
        prop="lastError"
        label="错误"
        min-width="200"
        show-overflow-tooltip
      />
    </el-table>
    <div class="grid-two">
      <section>
        <form
          class="list-toolbar"
          @submit.prevent="searchSubscriptions"
        >
          <el-select
            v-model="companyId"
            class="list-toolbar__select"
            placeholder="公司"
            @change="onCompanyChange"
          >
            <el-option
              v-for="company in props.companies"
              :key="company.id"
              :label="`${company.code} · ${company.name}`"
              :value="company.id"
            />
          </el-select>
          <el-button
            type="primary"
            @click="searchSubscriptions"
          >
            查询
          </el-button>
          <el-button
            class="toolbar-create"
            @click="openCreate"
          >
            新建订阅
          </el-button>
        </form>
        <el-table
          v-loading="subscriptions.loading.value"
          :data="subscriptions.rows.value"
          class="table-list"
        >
          <el-table-column
            prop="url"
            label="URL"
            min-width="260"
            show-overflow-tooltip
          />
          <el-table-column
            prop="eventTypes"
            label="事件"
            min-width="180"
            show-overflow-tooltip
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
                {{ labelOf(SUBSCRIPTION_STATUS_LABEL, row.status) }}
              </span>
            </template>
          </el-table-column>
          <el-table-column
            label="操作"
            width="100"
            align="right"
          >
            <template #default="{ row }">
              <el-button
                link
                @click="toggleSubscription(row as SubscriptionRow)"
              >
                {{ row.status === 'ACTIVE' ? '停用' : '启用' }}
              </el-button>
            </template>
          </el-table-column>
        </el-table>
        <ListPagination
          :page="subscriptions.page.value"
          :size="subscriptions.size.value"
          :total="subscriptions.total.value"
          class="list-pager"
          @update:page="(value: number) => (subscriptions.page.value = value)"
          @update:size="(value: number) => (subscriptions.size.value = value)"
          @change="(target: number) => void subscriptions.load(target)"
          @size-change="() => void subscriptions.load(1)"
        />
      </section>

      <section>
        <div class="list-toolbar">
          <el-select
            v-model="outboxStatus"
            class="list-toolbar__select"
            placeholder="状态"
            clearable
            @change="searchOutbox"
          >
            <el-option
              v-for="[value, label] in outboxStatusOptions"
              :key="value"
              :label="label"
              :value="value"
            />
          </el-select>
          <el-button
            type="primary"
            @click="searchOutbox"
          >
            查询
          </el-button>
          <el-button
            class="toolbar-create"
            :loading="dispatching"
            @click="dispatch"
          >
            手动派发
          </el-button>
        </div>
        <el-table
          v-loading="outbox.loading.value"
          :data="outbox.rows.value"
          class="table-list"
        >
          <el-table-column
            label="事件"
            min-width="160"
          >
            <template #default="{ row }">
              {{ row.eventType }} <span class="mono">#{{ row.id }}</span>
            </template>
          </el-table-column>
          <el-table-column
            label="状态"
            width="100"
          >
            <template #default="{ row }">
              <span
                class="status-mark"
                :class="statusTone(row.status)"
              >
                {{ labelOf(OUTBOX_STATUS_LABEL, row.status) }}
              </span>
            </template>
          </el-table-column>
          <el-table-column
            prop="attempts"
            label="尝试"
            width="70"
            align="right"
          />
          <el-table-column
            label="创建时间"
            min-width="150"
          >
            <template #default="{ row }">
              {{ formatDateTime(row.createdAt) }}
            </template>
          </el-table-column>
          <el-table-column
            label="操作"
            width="170"
            align="right"
          >
            <template #default="{ row }">
              <el-button
                link
                @click="openDeliveries(row as OutboxRow)"
              >
                投递记录
              </el-button>
              <el-button
                v-if="['FAILED', 'DEAD'].includes((row as OutboxRow).status)"
                link
                @click="replay(row as OutboxRow)"
              >
                重放
              </el-button>
            </template>
          </el-table-column>
        </el-table>
        <ListPagination
          :page="outbox.page.value"
          :size="outbox.size.value"
          :total="outbox.total.value"
          class="list-pager"
          @update:page="(value: number) => (outbox.page.value = value)"
          @update:size="(value: number) => (outbox.size.value = value)"
          @change="(target: number) => void outbox.load(target)"
          @size-change="() => void outbox.load(1)"
        />
      </section>
    </div>

    <section class="inbound-section">
      <div class="inbound-head">
        <h3 class="inbound-title">
          入站 Webhook
        </h3>
        <div>
          <el-button
            link
            @click="searchInbound"
          >
            刷新
          </el-button>
          <el-button
            link
            @click="openInboundCreate"
          >
            新建来源
          </el-button>
        </div>
      </div>
      <el-table
        v-loading="inboundSources.loading.value"
        :data="inboundSources.rows.value"
        class="table-list"
        empty-text="暂无入站来源"
      >
        <el-table-column
          label="来源"
          min-width="160"
        >
          <template #default="{ row }">
            <span class="mono">{{ (row as InboundSourceRow).source }}</span>
          </template>
        </el-table-column>
        <el-table-column
          label="状态"
          width="100"
        >
          <template #default="{ row }">
            <span
              class="status-mark"
              :class="statusTone((row as InboundSourceRow).status)"
            >
              {{ (row as InboundSourceRow).status === 'ACTIVE' ? '启用' : '停用' }}
            </span>
          </template>
        </el-table-column>
        <el-table-column
          label="创建时间"
          min-width="160"
        >
          <template #default="{ row }">
            {{ formatDateTime((row as InboundSourceRow).createdAt) }}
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
              @click="openInboundEvents(row as InboundSourceRow)"
            >
              事件
            </el-button>
            <el-button
              link
              @click="toggleInbound(row as InboundSourceRow)"
            >
              {{ (row as InboundSourceRow).status === 'ACTIVE' ? '停用' : '启用' }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
      <ListPagination
        :page="inboundSources.page.value"
        :size="inboundSources.size.value"
        :total="inboundSources.total.value"
        class="list-pager"
        @update:page="(value: number) => (inboundSources.page.value = value)"
        @update:size="(value: number) => (inboundSources.size.value = value)"
        @change="(target: number) => void inboundSources.load(target)"
        @size-change="() => void inboundSources.load(1)"
      />
    </section>
  </div>

  <el-dialog
    v-model="inboundVisible"
    title="新建入站 Webhook 来源"
    width="480px"
  >
    <el-alert
      v-if="inboundError"
      class="page-alert"
      type="error"
      :title="inboundError"
      :closable="false"
      show-icon
    />
    <el-form label-width="84px">
      <el-form-item label="来源标识">
        <el-input
          v-model="inboundForm.source"
          maxlength="32"
          placeholder="如 erp-partner"
        />
      </el-form-item>
      <el-form-item label="HMAC 密钥">
        <el-input
          v-model="inboundForm.secret"
          type="password"
          show-password
          maxlength="128"
          placeholder="16~128 位"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="inboundVisible = false">
        取消
      </el-button>
      <el-button
        type="primary"
        :loading="inboundSaving"
        @click="submitInbound"
      >
        创建
      </el-button>
    </template>
  </el-dialog>

  <el-drawer
    v-model="inboundEventsVisible"
    :title="inboundEventsTitle"
    size="640px"
  >
    <el-table
      v-loading="inboundEventsLoading"
      :data="inboundEvents"
      class="table-list"
      empty-text="暂无入站事件"
    >
      <el-table-column
        label="事件 ID"
        min-width="160"
      >
        <template #default="{ row }">
          <span class="mono">{{ row.eventId }}</span>
        </template>
      </el-table-column>
      <el-table-column
        prop="eventType"
        label="类型"
        min-width="130"
      />
      <el-table-column
        prop="status"
        label="状态"
        width="100"
      />
      <el-table-column
        label="接收时间"
        min-width="160"
      >
        <template #default="{ row }">
          {{ formatDateTime(row.receivedAt) }}
        </template>
      </el-table-column>
    </el-table>
  </el-drawer>

  <el-dialog
    v-model="createVisible"
    title="新建 Webhook 订阅"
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
      <el-form-item label="URL">
        <el-input
          v-model="form.url"
          maxlength="500"
          placeholder="https://..."
        />
      </el-form-item>
      <el-form-item label="事件类型">
        <el-input
          v-model="form.eventTypes"
          placeholder="逗号分隔，如 SalesInvoiced,GoodsReceived"
        />
      </el-form-item>
      <el-form-item label="签名密钥">
        <el-input
          v-model="form.secret"
          maxlength="128"
          placeholder="留空自动生成，仅创建时返回"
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
        创建订阅
      </el-button>
    </template>
  </el-dialog>

  <el-dialog
    v-model="secretVisible"
    title="订阅密钥（仅显示一次）"
    width="480px"
  >
    <p class="section-note">
      请立即保存：关闭后无法再次查看。
    </p>
    <el-input
      :model-value="createdSecret"
      readonly
    />
    <template #footer>
      <el-button
        type="primary"
        @click="secretVisible = false"
      >
        已保存
      </el-button>
    </template>
  </el-dialog>

  <el-drawer
    v-model="deliveriesVisible"
    :title="`投递记录 · ${deliveriesTitle}`"
    size="560px"
  >
    <el-table
      v-loading="deliveriesLoading"
      :data="deliveries"
      class="table-list"
      empty-text="暂无投递记录"
    >
      <el-table-column
        label="状态"
        width="100"
      >
        <template #default="{ row }">
          <span
            class="status-mark"
            :class="statusTone(row.status)"
          >
            {{ labelOf(DELIVERY_STATUS_LABEL, row.status) }}
          </span>
        </template>
      </el-table-column>
      <el-table-column
        prop="attempts"
        label="尝试"
        width="70"
        align="right"
      />
      <el-table-column
        prop="responseStatus"
        label="HTTP"
        width="80"
        align="right"
      />
      <el-table-column
        label="错误"
        min-width="160"
        show-overflow-tooltip
      >
        <template #default="{ row }">
          {{ row.lastError || '—' }}
        </template>
      </el-table-column>
    </el-table>
  </el-drawer>
</template>

<style scoped>
.inbound-section {
  margin-top: 28px;
}

.inbound-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}

.inbound-title {
  margin: 0;
  color: var(--muted);
  font-size: 12px;
  font-weight: 500;
  letter-spacing: 0.08em;
  text-transform: uppercase;
}

.grid-two {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 28px;
}

.reconcile-head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}

.reconcile-head .el-button {
  margin-left: auto;
}

.reconcile-metric {
  color: var(--muted);
  font-size: 12px;
}

.toolbar-create {
  margin-left: auto;
}
</style>
