<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessageBox } from 'element-plus'
import 'element-plus/es/components/message-box/style/css'

import {
  capitalizeAsset,
  cancelAssetMaintenance,
  completeAssetMaintenance,
  createAsset,
  createAssetMaintenance,
  depreciateAsset,
  disposeAsset,
  getAsset,
  issueAssetMaintenancePart,
  listAssetMaintenanceIssues,
  listAssets,
  listLocations,
  pageAssetMaintenance,
  pageAssetTransfers,
  startAssetMaintenance,
  transferAsset,
  type AssetDetail,
  type AssetMaintenanceIssueRow,
  type AssetMaintenanceRow,
  type AssetRow,
  type AssetTransferRow,
  type CompanyOption,
  type ItemOption,
  type LocationOption,
  type PlantOption,
  type WarehouseOption,
} from '@/features/erp/api'
import {
  ASSET_MAINTENANCE_STATUS_LABEL,
  ASSET_MAINTENANCE_TYPE_LABEL,
  ASSET_STATUS_LABEL,
  formatAmount,
  formatDateTime,
  formatQty,
  labelOf,
  statusTone,
} from '@/features/erp/format'
import { usePagedList } from '@/shared/composables/usePagedList'
import { useSubmit } from '@/shared/composables/useSubmit'

const props = defineProps<{
  companies: CompanyOption[]
  plants: PlantOption[]
  warehouses: WarehouseOption[]
  items: ItemOption[]
}>()

const filters = reactive<{ companyId?: number; status: string }>({ status: '' })

const { rows, total, page, size, loading, error, load } = usePagedList<AssetRow>(
  (targetPage, pageSize) =>
    listAssets({
      page: targetPage,
      size: pageSize,
      companyId: filters.companyId,
      status: filters.status || undefined,
    }),
)

const statusOptions = Object.entries(ASSET_STATUS_LABEL)

onMounted(() => {
  filters.companyId = props.companies[0]?.id
  void load(1)
})

function search(): void {
  void load(1)
}

const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<AssetDetail | null>(null)

async function openDetail(id: number): Promise<void> {
  detailLoading.value = true
  detailVisible.value = true
  try {
    detail.value = await getAsset(id)
  } catch {
    detail.value = null
  } finally {
    detailLoading.value = false
  }
}

async function refreshDetail(id: number): Promise<void> {
  detail.value = await getAsset(id)
}

async function capitalize(row: AssetRow): Promise<void> {
  const confirmed = await ElMessageBox.confirm(`确定资本化资产「${row.name}」吗？`, '资本化', {
    type: 'warning',
  }).catch(() => false)
  if (confirmed === false) {
    return
  }
  try {
    await capitalizeAsset(row.id)
    ElMessage.success('资产已资本化')
    await load()
    if (detail.value?.id === row.id) {
      await refreshDetail(row.id)
    }
  } catch {
    // http 拦截器已提示
  }
}

async function depreciate(row: AssetRow): Promise<void> {
  try {
    const { value } = await ElMessageBox.prompt('请输入折旧期间（YYYY-MM）', '计提折旧', {
      inputPattern: /^\d{4}-(0[1-9]|1[0-2])$/,
      inputErrorMessage: '期间必须为 YYYY-MM',
    })
    await depreciateAsset(row.id, value)
    ElMessage.success('折旧已计提')
    await load()
    if (detail.value?.id === row.id) {
      await refreshDetail(row.id)
    }
  } catch {
    // 取消或接口错误
  }
}

async function dispose(row: AssetRow): Promise<void> {
  try {
    const { value } = await ElMessageBox.prompt('请输入处置收入', '处置资产', {
      inputPattern: /^\d+(\.\d{1,4})?$/,
      inputErrorMessage: '请输入非负金额',
    })
    await disposeAsset(row.id, Number(value))
    ElMessage.success('资产已处置')
    await load()
    if (detail.value?.id === row.id) {
      await refreshDetail(row.id)
    }
  } catch {
    // 取消或接口错误
  }
}

// ---- 维修 / 转移 ----
const opsVisible = ref(false)
const opsLoading = ref(false)
const opsAsset = ref<AssetRow | null>(null)
const maintenanceRows = ref<AssetMaintenanceRow[]>([])
const transferRows = ref<AssetTransferRow[]>([])

async function openOperations(row: AssetRow): Promise<void> {
  opsAsset.value = row
  opsVisible.value = true
  await loadOperations()
}

async function loadOperations(): Promise<void> {
  if (!opsAsset.value) {
    return
  }
  opsLoading.value = true
  try {
    const [maintenance, transfers] = await Promise.all([
      pageAssetMaintenance(1, 50, opsAsset.value.companyId, opsAsset.value.id),
      pageAssetTransfers(1, 50, opsAsset.value.companyId, opsAsset.value.id),
    ])
    maintenanceRows.value = maintenance.list
    transferRows.value = transfers.list
  } catch {
    maintenanceRows.value = []
    transferRows.value = []
  } finally {
    opsLoading.value = false
  }
}

const maintenanceVisible = ref(false)
const maintenanceForm = reactive<{
  maintenanceType: 'PLANNED' | 'FAULT'
  description: string
  plannedDate: string
}>({ maintenanceType: 'PLANNED', description: '', plannedDate: '' })
const { submitting: maintenanceSaving, errorMessage: maintenanceError, run: runMaintenance, clearError: clearMaintenanceError } = useSubmit()

function openMaintenanceCreate(): void {
  maintenanceForm.maintenanceType = 'PLANNED'
  maintenanceForm.description = ''
  maintenanceForm.plannedDate = new Date().toISOString().slice(0, 10)
  clearMaintenanceError()
  maintenanceVisible.value = true
}

async function submitMaintenance(): Promise<void> {
  if (!opsAsset.value) {
    return
  }
  if (!maintenanceForm.description.trim()) {
    ElMessage.warning('请填写维修内容')
    return
  }
  const assetId = opsAsset.value.id
  const ok = await runMaintenance(async () => {
    await createAssetMaintenance(assetId, {
      maintenanceType: maintenanceForm.maintenanceType,
      description: maintenanceForm.description.trim(),
      plannedDate: maintenanceForm.plannedDate || null,
    })
  })
  if (ok) {
    maintenanceVisible.value = false
    ElMessage.success('维修单已创建')
    await loadOperations()
  }
}

async function startMaintenanceRow(row: AssetMaintenanceRow): Promise<void> {
  try {
    await startAssetMaintenance(row.id)
    ElMessage.success('维修已开始')
    await loadOperations()
  } catch {
    // http 拦截器已提示
  }
}

async function completeMaintenanceRow(row: AssetMaintenanceRow): Promise<void> {
  const result = await ElMessageBox.prompt(
    `请输入其他成本（人工/外委）；备件成本已计入 ${row.partsCost ?? 0}`,
    '完成维修',
    {
      inputPattern: /^\d+(\.\d{1,4})?$/,
      inputErrorMessage: '请输入非负金额',
      inputValue: String(row.otherCost || 0),
    },
  ).catch(() => null)
  if (!result) {
    return
  }
  try {
    await completeAssetMaintenance(row.id, Number(result.value))
    ElMessage.success('维修已完成')
    await loadOperations()
  } catch {
    // http 拦截器已提示
  }
}

// ---- 维修领料（PAH-006）----

const issueVisible = ref(false)
const issueMaintenance = ref<AssetMaintenanceRow | null>(null)
const issueForm = reactive<{
  warehouseId: number | undefined
  locationId: number | undefined
  itemId: number | undefined
  lotNo: string
  qty: number
}>({ warehouseId: undefined, locationId: undefined, itemId: undefined, lotNo: '', qty: 1 })
const issueLocations = ref<LocationOption[]>([])
const issueRows = ref<AssetMaintenanceIssueRow[]>([])
const issueLoading = ref(false)
const {
  submitting: issueSaving,
  errorMessage: issueError,
  run: runIssue,
  clearError: clearIssueError,
} = useSubmit()

const issueWarehouses = computed(() =>
  props.warehouses.filter((warehouse) => {
    if (!opsAsset.value) {
      return false
    }
    const plant = props.plants.find((item) => item.id === warehouse.plantId)
    return plant?.companyId === opsAsset.value.companyId
  }),
)

async function loadIssueLocations(): Promise<void> {
  if (!issueForm.warehouseId) {
    issueLocations.value = []
    return
  }
  issueLocations.value = await listLocations(issueForm.warehouseId).catch(() => [])
}

async function openIssue(row: AssetMaintenanceRow): Promise<void> {
  issueMaintenance.value = row
  issueForm.warehouseId = issueWarehouses.value[0]?.id
  issueForm.locationId = undefined
  issueForm.itemId = undefined
  issueForm.lotNo = ''
  issueForm.qty = 1
  clearIssueError()
  await Promise.all([loadIssueLocations(), loadIssueRows(row.id)])
  issueVisible.value = true
}

async function loadIssueRows(id: number): Promise<void> {
  issueLoading.value = true
  try {
    issueRows.value = await listAssetMaintenanceIssues(id)
  } catch {
    issueRows.value = []
  } finally {
    issueLoading.value = false
  }
}

async function submitIssue(): Promise<void> {
  if (!issueMaintenance.value) {
    return
  }
  if (!issueForm.warehouseId || !issueForm.itemId || issueForm.qty <= 0) {
    ElMessage.warning('请选择仓库、物料并填写领用数量')
    return
  }
  const maintenanceId = issueMaintenance.value.id
  const ok = await runIssue(async () => {
    await issueAssetMaintenancePart(maintenanceId, {
      warehouseId: issueForm.warehouseId as number,
      locationId: issueForm.locationId ?? null,
      itemId: issueForm.itemId as number,
      lotNo: issueForm.lotNo.trim() || null,
      qty: issueForm.qty,
    })
  })
  if (ok) {
    ElMessage.success('备件已领用')
    issueForm.itemId = undefined
    issueForm.lotNo = ''
    issueForm.qty = 1
    await Promise.all([loadIssueRows(maintenanceId), loadOperations()])
  }
}

async function cancelMaintenanceRow(row: AssetMaintenanceRow): Promise<void> {
  const confirmed = await ElMessageBox.confirm(`确定取消维修「${row.orderNo}」吗？`, '取消维修', {
    type: 'warning',
  }).catch(() => false)
  if (confirmed === false) {
    return
  }
  try {
    await cancelAssetMaintenance(row.id)
    ElMessage.success('维修已取消')
    await loadOperations()
  } catch {
    // http 拦截器已提示
  }
}

const transferVisible = ref(false)
const transferForm = reactive<{ toPlantId: number | undefined; transferDate: string; reason: string }>({
  toPlantId: undefined,
  transferDate: '',
  reason: '',
})
const { submitting: transferring, errorMessage: transferError, run: runTransfer, clearError: clearTransferError } = useSubmit()

function openTransfer(): void {
  transferForm.toPlantId = undefined
  transferForm.transferDate = new Date().toISOString().slice(0, 10)
  transferForm.reason = ''
  clearTransferError()
  transferVisible.value = true
}

const targetPlants = computed(() =>
  props.plants.filter((plant) => plant.companyId === opsAsset.value?.companyId),
)

async function submitTransfer(): Promise<void> {
  if (!opsAsset.value || !transferForm.toPlantId) {
    ElMessage.warning('请选择目标工厂')
    return
  }
  const assetId = opsAsset.value.id
  const ok = await runTransfer(async () => {
    await transferAsset(assetId, {
      toPlantId: transferForm.toPlantId as number,
      transferDate: transferForm.transferDate || null,
      reason: transferForm.reason.trim() || null,
    })
  })
  if (ok) {
    transferVisible.value = false
    ElMessage.success('资产已转移')
    await load()
    await loadOperations()
  }
}

const createVisible = ref(false)
const form = reactive<{
  companyId: number | undefined
  plantId: number | undefined
  category: string
  name: string
  cost: number
  salvageValue: number
  usefulLifeMonths: number
  depreciationMethod: string
}>({  companyId: undefined,
  plantId: undefined,
  category: '',
  name: '',
  cost: 0,
  salvageValue: 0,
  usefulLifeMonths: 60,
  depreciationMethod: 'STRAIGHT_LINE',
})

const { submitting: saving, errorMessage: saveError, run: runSave, clearError } = useSubmit()

function openCreate(): void {
  form.companyId = filters.companyId ?? props.companies[0]?.id
  form.plantId = undefined
  form.category = ''
  form.name = ''
  form.cost = 0
  form.salvageValue = 0
  form.usefulLifeMonths = 60
  form.depreciationMethod = 'STRAIGHT_LINE'
  clearError()
  createVisible.value = true
}

async function submit(): Promise<void> {
  if (!form.companyId || !form.category.trim() || !form.name.trim()) {
    ElMessage.warning('请填写公司与资产类别/名称')
    return
  }
  if (form.cost <= 0 || form.usefulLifeMonths <= 0) {
    ElMessage.warning('原值与使用寿命必须大于 0')
    return
  }
  const ok = await runSave(async () => {
    await createAsset({
      companyId: form.companyId as number,
      plantId: form.plantId ?? null,
      category: form.category.trim(),
      name: form.name.trim(),
      sourceType: 'MANUAL',
      sourceId: null,
      cost: form.cost,
      salvageValue: form.salvageValue,
      usefulLifeMonths: form.usefulLifeMonths,
      depreciationMethod: form.depreciationMethod.trim() || 'STRAIGHT_LINE',
    })
  })
  if (ok) {
    createVisible.value = false
    ElMessage.success('资产卡片已创建')
    await load(1)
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
        新建资产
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
        label="资产号"
        min-width="140"
      >
        <template #default="{ row }">
          <span class="mono">{{ (row as AssetRow).assetNo }}</span>
        </template>
      </el-table-column>
      <el-table-column
        prop="name"
        label="名称"
        min-width="180"
      />
      <el-table-column
        prop="category"
        label="类别"
        width="110"
      />
      <el-table-column
        label="原值"
        align="right"
        width="130"
      >
        <template #default="{ row }">
          {{ formatAmount((row as AssetRow).cost) }}
        </template>
      </el-table-column>
      <el-table-column
        label="累计折旧"
        align="right"
        width="130"
      >
        <template #default="{ row }">
          {{ formatAmount((row as AssetRow).accumulatedDepreciation) }}
        </template>
      </el-table-column>
      <el-table-column
        label="状态"
        width="110"
      >
        <template #default="{ row }">
          <span
            class="status-mark"
            :class="statusTone((row as AssetRow).status)"
          >
            {{ labelOf(ASSET_STATUS_LABEL, (row as AssetRow).status) }}
          </span>
        </template>
      </el-table-column>
      <el-table-column
        label="操作"
        width="340"
        align="right"
      >
        <template #default="{ row }">
          <el-button
            link
            @click="openDetail((row as AssetRow).id)"
          >
            详情
          </el-button>
          <el-button
            v-if="(row as AssetRow).status === 'PLANNED'"
            link
            @click="capitalize(row as AssetRow)"
          >
            资本化
          </el-button>
          <el-button
            v-if="(row as AssetRow).status === 'ACTIVE'"
            link
            @click="depreciate(row as AssetRow)"
          >
            折旧
          </el-button>
          <el-button
            v-if="(row as AssetRow).status === 'ACTIVE'"
            link
            @click="openOperations(row as AssetRow)"
          >
            维修
          </el-button>
          <el-button
            v-if="(row as AssetRow).status === 'ACTIVE'"
            link
            @click="opsAsset = row as AssetRow; openTransfer()"
          >
            转移
          </el-button>
          <el-button
            v-if="(row as AssetRow).status === 'ACTIVE'"
            link
            @click="dispose(row as AssetRow)"
          >
            处置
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

  <el-drawer
    v-model="detailVisible"
    title="资产详情"
    size="640px"
  >
    <div v-loading="detailLoading">
      <template v-if="detail">
        <el-descriptions
          :column="2"
          border
        >
          <el-descriptions-item label="资产号">
            {{ detail.assetNo }}
          </el-descriptions-item>
          <el-descriptions-item label="状态">
            {{ labelOf(ASSET_STATUS_LABEL, detail.status) }}
          </el-descriptions-item>
          <el-descriptions-item label="名称">
            {{ detail.name }}
          </el-descriptions-item>
          <el-descriptions-item label="类别">
            {{ detail.category }}
          </el-descriptions-item>
          <el-descriptions-item label="原值">
            {{ formatAmount(detail.cost) }}
          </el-descriptions-item>
          <el-descriptions-item label="净值">
            {{ formatAmount(detail.netBookValue) }}
          </el-descriptions-item>
          <el-descriptions-item label="累计折旧">
            {{ formatAmount(detail.accumulatedDepreciation) }}
          </el-descriptions-item>
          <el-descriptions-item label="最后折旧期间">
            {{ detail.lastDepreciationPeriod || '—' }}
          </el-descriptions-item>
          <el-descriptions-item
            v-if="detail.disposedAt"
            label="处置"
            :span="2"
          >
            收入 {{ formatAmount(detail.disposalProceeds) }} · 损益
            {{ formatAmount(detail.disposalGainLoss) }}
          </el-descriptions-item>
        </el-descriptions>

        <h3 class="detail-title">
          折旧记录
        </h3>
        <el-table
          :data="detail.depreciations"
          class="table-list"
          empty-text="尚未计提"
        >
          <el-table-column
            prop="period"
            label="期间"
            width="110"
          />
          <el-table-column
            label="金额"
            align="right"
            width="120"
          >
            <template #default="{ row }">
              {{ formatAmount(row.amount) }}
            </template>
          </el-table-column>
          <el-table-column
            label="累计后"
            align="right"
            width="130"
          >
            <template #default="{ row }">
              {{ formatAmount(row.accumulatedAfter) }}
            </template>
          </el-table-column>
          <el-table-column
            label="过账时间"
            min-width="160"
          >
            <template #default="{ row }">
              {{ formatDateTime(row.postedAt) }}
            </template>
          </el-table-column>
        </el-table>
      </template>
      <el-empty
        v-else-if="!detailLoading"
        description="未找到资产"
      />
    </div>
  </el-drawer>

  <el-dialog
    v-model="createVisible"
    title="新建固定资产"
    width="620px"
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
        <el-form-item label="工厂">
          <el-select
            v-model="form.plantId"
            placeholder="可空"
            clearable
          >
            <el-option
              v-for="plant in props.plants.filter((item) => item.companyId === form.companyId)"
              :key="plant.id"
              :label="`${plant.code} · ${plant.name}`"
              :value="plant.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="资产类别">
          <el-input
            v-model="form.category"
            maxlength="50"
          />
        </el-form-item>
        <el-form-item label="资产名称">
          <el-input
            v-model="form.name"
            maxlength="200"
          />
        </el-form-item>
        <el-form-item label="原值">
          <el-input-number
            v-model="form.cost"
            :min="0.0001"
            :precision="4"
            :controls="false"
            class="line-number"
          />
        </el-form-item>
        <el-form-item label="残值">
          <el-input-number
            v-model="form.salvageValue"
            :min="0"
            :precision="4"
            :controls="false"
            class="line-number"
          />
        </el-form-item>
        <el-form-item label="使用寿命">
          <el-input-number
            v-model="form.usefulLifeMonths"
            :min="1"
            :controls="false"
            class="line-number"
          />
        </el-form-item>
        <el-form-item label="折旧方法">
          <el-input
            v-model="form.depreciationMethod"
            maxlength="16"
          />
        </el-form-item>
      </div>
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
        创建资产
      </el-button>
    </template>
  </el-dialog>

  <el-drawer
    v-model="opsVisible"
    title="资产维修 / 转移记录"
    size="760px"
  >
    <div v-loading="opsLoading">
      <div class="ops-toolbar">
        <strong>{{ opsAsset?.assetNo }} · {{ opsAsset?.name }}</strong>
        <span>
          <el-button
            type="primary"
            size="small"
            @click="openMaintenanceCreate"
          >
            新建维修
          </el-button>
          <el-button
            size="small"
            @click="openTransfer"
          >
            转移资产
          </el-button>
        </span>
      </div>

      <div class="detail-title">
        维修工单
      </div>
      <el-table :data="maintenanceRows">
        <el-table-column
          label="单号"
          min-width="150"
        >
          <template #default="{ row }">
            <span class="mono">{{ row.orderNo }}</span>
          </template>
        </el-table-column>
        <el-table-column
          label="类型"
          width="100"
        >
          <template #default="{ row }">
            {{ ASSET_MAINTENANCE_TYPE_LABEL[row.maintenanceType] ?? row.maintenanceType }}
          </template>
        </el-table-column>
        <el-table-column
          prop="plannedDate"
          label="计划日期"
          width="110"
        />
        <el-table-column
          label="成本"
          align="right"
          width="130"
        >
          <template #default="{ row }">
            {{ formatAmount(row.cost, row.currency) }}
            <div class="cost-note">
              备件 {{ formatAmount(row.partsCost, row.currency) }} · 其他
              {{ formatAmount(row.otherCost, row.currency) }}
            </div>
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
              {{ labelOf(ASSET_MAINTENANCE_STATUS_LABEL, row.status) }}
            </span>
          </template>
        </el-table-column>
        <el-table-column
          label="操作"
          width="220"
        >
          <template #default="{ row }">
            <el-button
              v-if="row.status === 'PLANNED' || row.status === 'IN_PROGRESS'"
              link
              type="primary"
              @click="openIssue(row as AssetMaintenanceRow)"
            >
              领料
            </el-button>
            <el-button
              v-if="row.status === 'PLANNED'"
              link
              type="primary"
              @click="startMaintenanceRow(row as AssetMaintenanceRow)"
            >
              开始
            </el-button>
            <el-button
              v-if="row.status === 'IN_PROGRESS'"
              link
              type="success"
              @click="completeMaintenanceRow(row as AssetMaintenanceRow)"
            >
              完成
            </el-button>
            <el-button
              v-if="row.status === 'PLANNED'"
              link
              type="danger"
              @click="cancelMaintenanceRow(row as AssetMaintenanceRow)"
            >
              取消
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="detail-title">
        转移记录
      </div>
      <el-table :data="transferRows">
        <el-table-column
          label="单号"
          min-width="150"
        >
          <template #default="{ row }">
            <span class="mono">{{ row.transferNo }}</span>
          </template>
        </el-table-column>
        <el-table-column
          label="从"
          min-width="140"
        >
          <template #default="{ row }">
            {{ row.fromPlantName || '—' }}
          </template>
        </el-table-column>
        <el-table-column
          label="到"
          min-width="140"
        >
          <template #default="{ row }">
            {{ row.toPlantName }}
          </template>
        </el-table-column>
        <el-table-column
          prop="transferDate"
          label="日期"
          width="110"
        />
        <el-table-column
          prop="reason"
          label="原因"
          min-width="150"
          show-overflow-tooltip
        />
      </el-table>
    </div>
  </el-drawer>

  <el-dialog
    v-model="maintenanceVisible"
    title="新建维修工单"
    width="520px"
  >
    <el-alert
      v-if="maintenanceError"
      class="page-alert"
      type="error"
      :title="maintenanceError"
      :closable="false"
      show-icon
    />
    <el-form label-width="92px">
      <el-form-item label="维修类型">
        <el-select v-model="maintenanceForm.maintenanceType">
          <el-option
            label="计划保养"
            value="PLANNED"
          />
          <el-option
            label="故障维修"
            value="FAULT"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="维修内容">
        <el-input
          v-model="maintenanceForm.description"
          type="textarea"
          :rows="3"
          maxlength="500"
        />
      </el-form-item>
      <el-form-item label="计划日期">
        <el-date-picker
          v-model="maintenanceForm.plannedDate"
          type="date"
          value-format="YYYY-MM-DD"
          class="line-number"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="maintenanceVisible = false">
        取消
      </el-button>
      <el-button
        type="primary"
        :loading="maintenanceSaving"
        @click="submitMaintenance"
      >
        保存
      </el-button>
    </template>
  </el-dialog>

  <el-dialog
    v-model="issueVisible"
    :title="`维修领料 · ${issueMaintenance?.orderNo ?? ''}`"
    width="580px"
  >
    <el-alert
      v-if="issueError"
      class="page-alert"
      type="error"
      :title="issueError"
      :closable="false"
      show-icon
    />
    <el-form label-width="92px">
      <el-form-item label="仓库">
        <el-select
          v-model="issueForm.warehouseId"
          placeholder="选择仓库"
          @change="loadIssueLocations"
        >
          <el-option
            v-for="warehouse in issueWarehouses"
            :key="warehouse.id"
            :label="`${warehouse.code} · ${warehouse.name}`"
            :value="warehouse.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="库位">
        <el-select
          v-model="issueForm.locationId"
          placeholder="可不选"
          clearable
        >
          <el-option
            v-for="location in issueLocations"
            :key="location.id"
            :label="`${location.code} · ${location.name}`"
            :value="location.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="物料">
        <el-select
          v-model="issueForm.itemId"
          placeholder="选择备件"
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
      <el-form-item label="批次号">
        <el-input
          v-model="issueForm.lotNo"
          placeholder="非批次物料可留空"
          maxlength="64"
        />
      </el-form-item>
      <el-form-item label="数量">
        <el-input-number
          v-model="issueForm.qty"
          :min="0.000001"
          :precision="6"
          :controls="false"
          class="line-number"
        />
      </el-form-item>
    </el-form>
    <div class="detail-title">
      已领明细
    </div>
    <el-table
      v-loading="issueLoading"
      :data="issueRows"
      :border="false"
      class="table-list"
      empty-text="尚未领用备件"
    >
      <el-table-column
        label="物料"
        width="90"
      >
        <template #default="{ row }">
          #{{ row.itemId }}
        </template>
      </el-table-column>
      <el-table-column
        prop="lotNo"
        label="批次"
        width="110"
      >
        <template #default="{ row }">
          {{ row.lotNo || '—' }}
        </template>
      </el-table-column>
      <el-table-column
        label="数量"
        align="right"
        width="100"
      >
        <template #default="{ row }">
          {{ formatQty(row.qty) }}
        </template>
      </el-table-column>
      <el-table-column
        label="金额"
        align="right"
        width="120"
      >
        <template #default="{ row }">
          {{ formatAmount(row.amount) }}
        </template>
      </el-table-column>
      <el-table-column
        prop="createdAt"
        label="时间"
        min-width="150"
      >
        <template #default="{ row }">
          {{ formatDateTime(row.createdAt) }}
        </template>
      </el-table-column>
    </el-table>
    <template #footer>
      <el-button @click="issueVisible = false">
        关闭
      </el-button>
      <el-button
        type="primary"
        :loading="issueSaving"
        @click="submitIssue"
      >
        领用
      </el-button>
    </template>
  </el-dialog>

  <el-dialog
    v-model="transferVisible"
    title="转移资产"
    width="520px"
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
      <el-form-item label="目标工厂">
        <el-select
          v-model="transferForm.toPlantId"
          placeholder="选择工厂"
          filterable
        >
          <el-option
            v-for="plant in targetPlants"
            :key="plant.id"
            :label="`${plant.code} · ${plant.name}`"
            :value="plant.id"
            :disabled="plant.id === opsAsset?.plantId"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="转移日期">
        <el-date-picker
          v-model="transferForm.transferDate"
          type="date"
          value-format="YYYY-MM-DD"
          class="line-number"
        />
      </el-form-item>
      <el-form-item label="原因">
        <el-input
          v-model="transferForm.reason"
          maxlength="255"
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
        确认转移
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.toolbar-create {
  margin-left: auto;
}

.cost-note {
  color: var(--muted);
  font-size: 11px;
  line-height: 1.4;
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 20px;
}

.line-number {
  width: 100%;
}

.detail-title {
  margin: 24px 0 8px;
  color: var(--muted);
  font-size: 12px;
  font-weight: 500;
  letter-spacing: 0.08em;
  text-transform: uppercase;
}

.ops-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
</style>
