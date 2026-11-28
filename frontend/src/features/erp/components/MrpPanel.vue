<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessageBox } from 'element-plus'
import 'element-plus/es/components/message-box/style/css'

import {
  cancelPlannedOrder,
  convertPlannedOrder,
  getMrpRun,
  listMrpRuns,
  runMrp,
  type CompanyOption,
  type MrpPlannedOrder,
  type MrpRunDetail,
  type MrpRunRow,
  type PlantOption,
} from '@/features/erp/api'
import {
  MRP_RUN_STATUS_LABEL,
  PLANNED_ORDER_STATUS_LABEL,
  PLANNED_ORDER_TYPE_LABEL,
  formatDateTime,
  formatQty,
  labelOf,
  statusTone,
} from '@/features/erp/format'
import { usePagedList } from '@/shared/composables/usePagedList'

const props = defineProps<{
  companies: CompanyOption[]
  plants: PlantOption[]
}>()

const filters = reactive<{ companyId?: number; plantId?: number }>({})

const plantOptions = computed(() =>
  props.plants.filter((plant) => plant.companyId === filters.companyId),
)

const { rows, total, page, size, loading, error, load } = usePagedList<MrpRunRow>(
  (targetPage, pageSize) =>
    listMrpRuns({
      page: targetPage,
      size: pageSize,
      companyId: filters.companyId,
    }),
)

onMounted(async () => {
  filters.companyId = props.companies[0]?.id
  filters.plantId = plantOptions.value[0]?.id
  await load(1)
})

function onCompanyChange(): void {
  filters.plantId = plantOptions.value[0]?.id
  void load(1)
}

function search(): void {
  void load(1)
}

// ---- 运行 ----

const running = ref(false)
const runError = ref('')

async function executeRun(): Promise<void> {
  if (!filters.companyId || !filters.plantId) {
    ElMessage.warning('请选择公司与工厂')
    return
  }
  running.value = true
  runError.value = ''
  try {
    const created = await runMrp(filters.companyId, filters.plantId)
    if (created.status === 'COMPLETED') {
      ElMessage.success(`MRP 完成，生成 ${created.plannedOrderCount} 条计划订单`)
    } else {
      ElMessage.warning('MRP 运行失败，请查看运行详情')
    }
    await load(1)
    await openDetail(created.id)
  } catch (caught) {
    runError.value = caught instanceof Error ? caught.message : 'MRP 运行失败'
  } finally {
    running.value = false
  }
}

// ---- 详情 ----

const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<MrpRunDetail | null>(null)

async function openDetail(id: number): Promise<void> {
  detailVisible.value = true
  detailLoading.value = true
  try {
    detail.value = await getMrpRun(id)
  } catch {
    detail.value = null
  } finally {
    detailLoading.value = false
  }
}

async function act(order: MrpPlannedOrder, action: 'convert' | 'cancel'): Promise<void> {
  const verb = action === 'convert' ? '转为生产工单' : '取消'
  const confirmed = await ElMessageBox.confirm(
    `确定要${verb}「${order.itemName || order.itemCode || `#${order.itemId}`}」的计划订单吗？`,
    '提示',
    { type: 'warning' },
  ).catch(() => false)
  if (confirmed === false) {
    return
  }
  try {
    if (action === 'convert') {
      const converted = await convertPlannedOrder(order.id)
      ElMessage.success(`已生成生产工单 #${converted.workOrderId}`)
    } else {
      await cancelPlannedOrder(order.id)
      ElMessage.success('计划订单已取消')
    }
    await load()
    if (detail.value) {
      detail.value = await getMrpRun(detail.value.id)
    }
  } catch {
    // http 拦截器已提示
  }
}
</script>

<template>
  <form
    class="list-toolbar"
    @submit.prevent="search"
  >
    <el-select
      v-model="filters.companyId"
      class="list-toolbar__select"
      placeholder="公司"
      aria-label="公司"
      @change="onCompanyChange"
    >
      <el-option
        v-for="company in props.companies"
        :key="company.id"
        :label="`${company.code} · ${company.name}`"
        :value="company.id"
      />
    </el-select>
    <el-select
      v-model="filters.plantId"
      class="list-toolbar__select"
      placeholder="工厂"
      aria-label="工厂"
      @change="search"
    >
      <el-option
        v-for="plant in plantOptions"
        :key="plant.id"
        :label="`${plant.code} · ${plant.name}`"
        :value="plant.id"
      />
    </el-select>
    <el-button
      v-loading="running"
      type="primary"
      native-type="button"
      @click="executeRun"
    >
      运行 MRP
    </el-button>
    <el-button
      native-type="button"
      @click="search"
    >
      刷新
    </el-button>
    <span class="list-toolbar__note">共 {{ total }} 次运行</span>
  </form>

  <el-alert
    v-if="runError"
    class="page-alert"
    type="error"
    :title="runError"
    :closable="false"
    show-icon
  />
  <el-alert
    v-if="error"
    class="page-alert"
    type="error"
    :title="error"
    :closable="false"
    show-icon
  >
    <el-button
      link
      @click="load()"
    >
      重试
    </el-button>
  </el-alert>

  <el-table
    v-loading="loading"
    :data="rows"
    :border="false"
    class="table-list"
  >
    <el-table-column
      label="运行号"
      min-width="185"
    >
      <template #default="{ row }">
        <span class="mono">{{ (row as MrpRunRow).runNo }}</span>
      </template>
    </el-table-column>
    <el-table-column
      label="状态"
      width="110"
    >
      <template #default="{ row }">
        <span
          class="status-mark"
          :class="statusTone((row as MrpRunRow).status)"
        >
          {{ labelOf(MRP_RUN_STATUS_LABEL, (row as MrpRunRow).status) }}
        </span>
      </template>
    </el-table-column>
    <el-table-column
      label="需求物料"
      align="right"
      width="110"
    >
      <template #default="{ row }">
        {{ (row as MrpRunRow).demandItemCount }}
      </template>
    </el-table-column>
    <el-table-column
      label="计划订单"
      align="right"
      width="110"
    >
      <template #default="{ row }">
        {{ (row as MrpRunRow).plannedOrderCount }}
      </template>
    </el-table-column>
    <el-table-column
      label="失败原因"
      min-width="180"
    >
      <template #default="{ row }">
        {{ (row as MrpRunRow).errorMessage || '—' }}
      </template>
    </el-table-column>
    <el-table-column
      label="运行时间"
      min-width="160"
    >
      <template #default="{ row }">
        {{ formatDateTime((row as MrpRunRow).completedAt || (row as MrpRunRow).createdAt) }}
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
          @click="openDetail((row as MrpRunRow).id)"
        >
          详情
        </el-button>
      </template>
    </el-table-column>
  </el-table>

  <ListPagination
    v-model:page="page"
    v-model:size="size"
    :total="total"
    :page-sizes="[10, 20, 50, 100]"
    class="list-pager"
    @change="(target: number) => void load(target)"
    @size-change="() => void load(1)"
  />

  <el-drawer
    v-model="detailVisible"
    title="MRP 运行详情"
    size="860px"
  >
    <div v-loading="detailLoading">
      <template v-if="detail">
        <el-alert
          v-if="detail.status === 'FAILED'"
          class="page-alert"
          type="error"
          :title="detail.errorMessage || 'MRP 运行失败'"
          :closable="false"
          show-icon
        />
        <el-descriptions
          :column="2"
          border
        >
          <el-descriptions-item label="运行号">
            {{ detail.runNo }}
          </el-descriptions-item>
          <el-descriptions-item label="状态">
            {{ labelOf(MRP_RUN_STATUS_LABEL, detail.status) }}
          </el-descriptions-item>
          <el-descriptions-item label="需求物料">
            {{ detail.demandItemCount }}
          </el-descriptions-item>
          <el-descriptions-item label="计划订单">
            {{ detail.plannedOrderCount }}
          </el-descriptions-item>
          <el-descriptions-item label="开始时间">
            {{ formatDateTime(detail.createdAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="完成时间">
            {{ formatDateTime(detail.completedAt) }}
          </el-descriptions-item>
        </el-descriptions>

        <h3 class="detail-title">
          计划订单（按 BOM 层级）
        </h3>
        <el-table
          :data="detail.plannedOrders"
          class="table-list"
          empty-text="没有净需求"
        >
          <el-table-column
            prop="levelNo"
            label="层级"
            width="70"
          />
          <el-table-column
            label="物料"
            min-width="190"
          >
            <template #default="{ row }">
              {{ row.itemName || '—' }}
              <span class="mono">{{ row.itemCode || `#${row.itemId}` }}</span>
            </template>
          </el-table-column>
          <el-table-column
            label="建议"
            width="110"
          >
            <template #default="{ row }">
              <span
                class="status-mark"
                :class="row.orderType === 'PRODUCTION' ? 'is-warning' : 'is-off'"
              >
                {{ labelOf(PLANNED_ORDER_TYPE_LABEL, row.orderType) }}
              </span>
            </template>
          </el-table-column>
          <el-table-column
            label="净需求"
            align="right"
            width="120"
          >
            <template #default="{ row }">
              {{ formatQty(row.qty) }} {{ row.uom }}
            </template>
          </el-table-column>
          <el-table-column
            label="毛需求"
            align="right"
            width="110"
          >
            <template #default="{ row }">
              {{ formatQty(row.grossQty) }}
            </template>
          </el-table-column>
          <el-table-column
            label="可用库存"
            align="right"
            width="110"
          >
            <template #default="{ row }">
              {{ formatQty(row.onHandQty) }}
            </template>
          </el-table-column>
          <el-table-column
            label="在途/在制"
            align="right"
            width="110"
          >
            <template #default="{ row }">
              {{ formatQty(row.scheduledQty) }}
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
                {{ labelOf(PLANNED_ORDER_STATUS_LABEL, row.status) }}
              </span>
            </template>
          </el-table-column>
          <el-table-column
            label="执行"
            width="150"
            align="right"
          >
            <template #default="{ row }">
              <template v-if="row.status === 'PLANNED'">
                <el-button
                  v-if="row.orderType === 'PRODUCTION'"
                  link
                  @click="act(row as MrpPlannedOrder, 'convert')"
                >
                  转工单
                </el-button>
                <el-button
                  link
                  @click="act(row as MrpPlannedOrder, 'cancel')"
                >
                  取消
                </el-button>
              </template>
              <span
                v-else-if="row.workOrderId"
                class="mono"
              >
                WO#{{ row.workOrderId }}
              </span>
              <span v-else>—</span>
            </template>
          </el-table-column>
        </el-table>
      </template>
      <el-empty
        v-else-if="!detailLoading"
        description="未找到运行记录"
      />
    </div>
  </el-drawer>
</template>

<style scoped>
.detail-title {
  margin: 24px 0 8px;
  color: var(--muted);
  font-size: 12px;
  font-weight: 500;
  letter-spacing: 0.08em;
  text-transform: uppercase;
}
</style>
