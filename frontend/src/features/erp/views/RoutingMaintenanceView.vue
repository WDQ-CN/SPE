<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessageBox } from 'element-plus'
import 'element-plus/es/components/message-box/style/css'

import {
  activateRouting,
  changeWorkCenterStatus,
  createRouting,
  createWorkCenter,
  getRouting,
  listCompanies,
  listItems,
  listPlants,
  pageRoutings,
  pageWorkCenters,
  updateWorkCenter,
  workCenterLoad,
  type CompanyOption,
  type ItemOption,
  type PlantOption,
  type RoutingDetail,
  type RoutingRow,
  type WorkCenterLoad,
  type WorkCenterRow,
} from '@/features/erp/api'
import {
  ROUTING_STATUS_LABEL,
  WORK_CENTER_STATUS_LABEL,
  formatAmount,
  formatDateTime,
  formatQty,
  labelOf,
  statusTone,
} from '@/features/erp/format'
import { useSubmit } from '@/shared/composables/useSubmit'

const companies = ref<CompanyOption[]>([])
const plants = ref<PlantOption[]>([])
const items = ref<ItemOption[]>([])
const ready = ref(false)
const loadingOptions = ref(false)
const optionsError = ref('')
const activeTab = ref('centers')

const filters = reactive<{ companyId?: number; plantId?: number; itemId?: number }>({})

const plantsOfCompany = computed(() =>
  plants.value.filter((plant) => plant.companyId === filters.companyId),
)

async function loadOptions(): Promise<void> {
  loadingOptions.value = true
  optionsError.value = ''
  try {
    const [companyList, plantList, itemList] = await Promise.all([
      listCompanies(),
      listPlants(),
      listItems(),
    ])
    companies.value = companyList
    plants.value = plantList
    items.value = itemList
    filters.companyId = companyList[0]?.id
    filters.plantId = plantsOfCompany.value[0]?.id
    ready.value = true
    await Promise.all([loadCenters(), loadLoad(), loadRoutings(), loadCenterOptions()])
  } catch (caught) {
    optionsError.value = caught instanceof Error ? caught.message : '主数据加载失败'
  } finally {
    loadingOptions.value = false
  }
}

function onCompanyChange(): void {
  filters.plantId = plantsOfCompany.value[0]?.id
  filters.itemId = undefined
  void Promise.all([loadCenters(), loadLoad(), loadRoutings(), loadCenterOptions()])
}

function onPlantChange(): void {
  void Promise.all([loadCenters(), loadLoad(), loadCenterOptions()])
}

onMounted(() => void loadOptions())

// ---- 工作中心 ----

const centers = ref<WorkCenterRow[]>([])
const centerLoads = ref<WorkCenterLoad[]>([])
const centersLoading = ref(false)
const loadByCenter = computed(
  () => new Map(centerLoads.value.map((load) => [load.workCenterId, load])),
)

async function loadCenters(): Promise<void> {
  if (!filters.companyId) {
    centers.value = []
    return
  }
  centersLoading.value = true
  try {
    const result = await pageWorkCenters({
      page: 1,
      size: 100,
      companyId: filters.companyId,
      plantId: filters.plantId,
    })
    centers.value = result.list
  } catch {
    centers.value = []
  } finally {
    centersLoading.value = false
  }
}

async function loadLoad(): Promise<void> {
  if (!filters.companyId || !filters.plantId) {
    centerLoads.value = []
    return
  }
  try {
    centerLoads.value = await workCenterLoad(filters.companyId, filters.plantId)
  } catch {
    centerLoads.value = []
  }
}

const centerVisible = ref(false)
const editingCenterId = ref<number | null>(null)
const centerForm = reactive<{
  code: string
  name: string
  capacityPerDay: number
  hourlyRate: number
  version: number
}>({ code: '', name: '', capacityPerDay: 480, hourlyRate: 0, version: 0 })
const {
  submitting: centerSaving,
  errorMessage: centerError,
  run: runCenterSave,
  clearError: clearCenterError,
} = useSubmit()

function openCenterCreate(): void {
  editingCenterId.value = null
  centerForm.code = ''
  centerForm.name = ''
  centerForm.capacityPerDay = 480
  centerForm.hourlyRate = 0
  centerForm.version = 0
  clearCenterError()
  centerVisible.value = true
}

function openCenterEdit(center: WorkCenterRow): void {
  editingCenterId.value = center.id
  centerForm.code = center.code
  centerForm.name = center.name
  centerForm.capacityPerDay = Number(center.capacityPerDay)
  centerForm.hourlyRate = Number(center.hourlyRate)
  centerForm.version = center.version
  clearCenterError()
  centerVisible.value = true
}

async function submitCenter(): Promise<void> {
  if (!filters.companyId || !filters.plantId) {
    ElMessage.warning('请选择公司与工厂')
    return
  }
  if (!centerForm.code.trim() || !centerForm.name.trim()) {
    ElMessage.warning('编码与名称不能为空')
    return
  }
  const ok = await runCenterSave(async () => {
    if (editingCenterId.value === null) {
      await createWorkCenter({
        companyId: filters.companyId as number,
        plantId: filters.plantId as number,
        code: centerForm.code.trim(),
        name: centerForm.name.trim(),
        capacityPerDay: centerForm.capacityPerDay,
        hourlyRate: centerForm.hourlyRate,
      })
    } else {
      await updateWorkCenter(editingCenterId.value, {
        code: centerForm.code.trim(),
        name: centerForm.name.trim(),
        capacityPerDay: centerForm.capacityPerDay,
        hourlyRate: centerForm.hourlyRate,
        version: centerForm.version,
      })
    }
  })
  if (ok) {
    centerVisible.value = false
    ElMessage.success('工作中心已保存')
    await Promise.all([loadCenters(), loadLoad(), loadCenterOptions()])
  }
}

async function toggleCenter(center: WorkCenterRow): Promise<void> {
  const next = center.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE'
  try {
    await changeWorkCenterStatus(center.id, next, center.version)
    ElMessage.success(next === 'ACTIVE' ? '已启用' : '已停用')
    await Promise.all([loadCenters(), loadLoad(), loadCenterOptions()])
  } catch {
    // http 拦截器已提示
  }
}

// ---- 工艺路线 ----

const routings = ref<RoutingRow[]>([])
const routingsLoading = ref(false)
const centerOptions = ref<WorkCenterRow[]>([])
const itemNames = computed(() => new Map(items.value.map((item) => [item.id, item.name])))

async function loadCenterOptions(): Promise<void> {
  if (!filters.companyId) {
    centerOptions.value = []
    return
  }
  try {
    const result = await pageWorkCenters({
      page: 1,
      size: 100,
      companyId: filters.companyId,
      status: 'ACTIVE',
    })
    centerOptions.value = result.list
  } catch {
    centerOptions.value = []
  }
}

async function loadRoutings(): Promise<void> {
  if (!filters.companyId) {
    routings.value = []
    return
  }
  routingsLoading.value = true
  try {
    const result = await pageRoutings({
      page: 1,
      size: 100,
      companyId: filters.companyId,
      itemId: filters.itemId,
    })
    routings.value = result.list
  } catch {
    routings.value = []
  } finally {
    routingsLoading.value = false
  }
}

function routingItemName(id: number): string {
  return itemNames.value.get(id) ?? `#${id}`
}

interface OperationForm {
  opNo: number
  name: string
  workCenterId: number | undefined
  setupMinutes: number
  runMinutesPerUnit: number
}

const routingVisible = ref(false)
const routingForm = reactive<{
  itemId: number | undefined
  version: string
  operations: OperationForm[]
}>({ itemId: undefined, version: 'V1', operations: [] })
const {
  submitting: routingSaving,
  errorMessage: routingError,
  run: runRoutingSave,
  clearError: clearRoutingError,
} = useSubmit()

function newOperation(): OperationForm {
  return {
    opNo: routingForm.operations.length * 10 + 10,
    name: '',
    workCenterId: undefined,
    setupMinutes: 0,
    runMinutesPerUnit: 0,
  }
}

function openRoutingCreate(): void {
  routingForm.itemId = filters.itemId ?? items.value[0]?.id
  routingForm.version = 'V1'
  routingForm.operations = [newOperation()]
  clearRoutingError()
  routingVisible.value = true
}

function addOperation(): void {
  routingForm.operations.push(newOperation())
}

function removeOperation(index: number): void {
  if (routingForm.operations.length <= 1) {
    ElMessage.warning('工艺路线至少保留一道工序')
    return
  }
  routingForm.operations.splice(index, 1)
}

async function submitRouting(): Promise<void> {
  if (!filters.companyId || !routingForm.itemId) {
    ElMessage.warning('请选择公司与物料')
    return
  }
  const opNos = new Set<number>()
  for (const [index, operation] of routingForm.operations.entries()) {
    if (!operation.name.trim() || !operation.workCenterId) {
      ElMessage.warning(`第 ${index + 1} 道工序请填写名称并选择工作中心`)
      return
    }
    if (opNos.has(operation.opNo)) {
      ElMessage.warning('工序号不可重复')
      return
    }
    opNos.add(operation.opNo)
  }
  const ok = await runRoutingSave(async () => {
    await createRouting({
      companyId: filters.companyId as number,
      itemId: routingForm.itemId as number,
      version: routingForm.version.trim() || 'V1',
      operations: routingForm.operations.map((operation) => ({
        opNo: operation.opNo,
        name: operation.name.trim(),
        workCenterId: operation.workCenterId as number,
        setupMinutes: operation.setupMinutes,
        runMinutesPerUnit: operation.runMinutesPerUnit,
      })),
    })
  })
  if (ok) {
    routingVisible.value = false
    ElMessage.success('工艺路线已创建')
    await loadRoutings()
  }
}

const routingDetailVisible = ref(false)
const routingDetail = ref<RoutingDetail | null>(null)

async function openRoutingDetail(id: number): Promise<void> {
  routingDetailVisible.value = true
  routingDetail.value = await getRouting(id).catch(() => null)
}

async function activate(row: RoutingRow): Promise<void> {
  const confirmed = await ElMessageBox.confirm(
    `确定要生效工艺路线「${row.routingNo}」吗？同物料的旧版本将被停用。`,
    '提示',
    { type: 'warning' },
  ).catch(() => false)
  if (confirmed === false) {
    return
  }
  try {
    routingDetail.value = await activateRouting(row.id)
    ElMessage.success('工艺路线已生效')
    await loadRoutings()
  } catch {
    // http 拦截器已提示
  }
}
</script>

<template>
  <PageHeader
    eyebrow="ERP / MANUFACTURING"
    title="工作中心与工艺路线"
    description="维护工作中心日产能、工艺路线与工序工时；工单下达时冻结生效工艺"
  >
    <template #actions>
      <RouterLink
        class="back-link"
        to="/manufacturing/work-orders"
      >
        ← 返回生产工单
      </RouterLink>
    </template>
  </PageHeader>

  <el-alert
    v-if="optionsError"
    class="page-alert"
    type="error"
    :title="optionsError"
    :closable="false"
    show-icon
  >
    <el-button
      link
      @click="loadOptions"
    >
      重试
    </el-button>
  </el-alert>

  <div
    v-if="loadingOptions"
    v-loading="loadingOptions"
    class="options-loading"
  />

  <template v-else-if="ready">
    <div class="list-toolbar">
      <el-select
        v-model="filters.companyId"
        class="list-toolbar__select"
        placeholder="公司"
        @change="onCompanyChange"
      >
        <el-option
          v-for="company in companies"
          :key="company.id"
          :label="`${company.code} · ${company.name}`"
          :value="company.id"
        />
      </el-select>
      <el-select
        v-model="filters.plantId"
        class="list-toolbar__select"
        placeholder="工厂"
        @change="onPlantChange"
      >
        <el-option
          v-for="plant in plantsOfCompany"
          :key="plant.id"
          :label="`${plant.code} · ${plant.name}`"
          :value="plant.id"
        />
      </el-select>
      <el-select
        v-model="filters.itemId"
        class="list-toolbar__select"
        placeholder="物料（工艺路线）"
        clearable
        filterable
        @change="loadRoutings"
      >
        <el-option
          v-for="item in items"
          :key="item.id"
          :label="`${item.code} · ${item.name}`"
          :value="item.id"
        />
      </el-select>
    </div>

    <el-tabs v-model="activeTab">
      <el-tab-pane
        label="工作中心"
        name="centers"
      >
        <div class="tab-actions">
          <el-button
            type="primary"
            @click="openCenterCreate"
          >
            新建工作中心
          </el-button>
        </div>
        <el-table
          v-loading="centersLoading"
          :data="centers"
          class="table-list"
          empty-text="暂无工作中心"
        >
          <el-table-column
            prop="code"
            label="编码"
            min-width="130"
          />
          <el-table-column
            prop="name"
            label="名称"
            min-width="160"
          />
          <el-table-column
            label="日产能（分钟）"
            align="right"
            width="140"
          >
            <template #default="{ row }">
              {{ formatQty(row.capacityPerDay) }}
            </template>
          </el-table-column>
          <el-table-column
            label="小时费率"
            align="right"
            width="120"
          >
            <template #default="{ row }">
              {{ formatAmount(row.hourlyRate) }}
            </template>
          </el-table-column>
          <el-table-column
            label="未完工工序"
            align="right"
            width="110"
          >
            <template #default="{ row }">
              {{ loadByCenter.get((row as WorkCenterRow).id)?.openOperations ?? 0 }}
            </template>
          </el-table-column>
          <el-table-column
            label="剩余工时"
            align="right"
            width="110"
          >
            <template #default="{ row }">
              {{ formatQty(loadByCenter.get((row as WorkCenterRow).id)?.remainingMinutes ?? 0) }}
            </template>
          </el-table-column>
          <el-table-column
            label="负荷天数"
            align="right"
            width="110"
          >
            <template #default="{ row }">
              {{ formatQty(loadByCenter.get((row as WorkCenterRow).id)?.loadDays ?? 0) }}
            </template>
          </el-table-column>
          <el-table-column
            label="状态"
            width="100"
          >
            <template #default="{ row }">
              <span
                class="status-mark"
                :class="statusTone((row as WorkCenterRow).status)"
              >
                {{ labelOf(WORK_CENTER_STATUS_LABEL, (row as WorkCenterRow).status) }}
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
                @click="openCenterEdit(row as WorkCenterRow)"
              >
                编辑
              </el-button>
              <el-button
                link
                @click="toggleCenter(row as WorkCenterRow)"
              >
                {{ (row as WorkCenterRow).status === 'ACTIVE' ? '停用' : '启用' }}
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane
        label="工艺路线"
        name="routings"
      >
        <div class="tab-actions">
          <el-button
            type="primary"
            @click="openRoutingCreate"
          >
            新建工艺路线
          </el-button>
        </div>
        <el-table
          v-loading="routingsLoading"
          :data="routings"
          class="table-list"
          empty-text="暂无工艺路线"
        >
          <el-table-column
            label="路线号"
            min-width="180"
          >
            <template #default="{ row }">
              <span class="mono">{{ (row as RoutingRow).routingNo }}</span>
            </template>
          </el-table-column>
          <el-table-column
            label="物料"
            min-width="180"
          >
            <template #default="{ row }">
              {{ routingItemName((row as RoutingRow).itemId) }}
            </template>
          </el-table-column>
          <el-table-column
            prop="version"
            label="版本"
            width="90"
          />
          <el-table-column
            label="状态"
            width="100"
          >
            <template #default="{ row }">
              <span
                class="status-mark"
                :class="statusTone((row as RoutingRow).status)"
              >
                {{ labelOf(ROUTING_STATUS_LABEL, (row as RoutingRow).status) }}
              </span>
            </template>
          </el-table-column>
          <el-table-column
            label="创建时间"
            min-width="160"
          >
            <template #default="{ row }">
              {{ formatDateTime((row as RoutingRow).createdAt) }}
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
                @click="openRoutingDetail((row as RoutingRow).id)"
              >
                详情
              </el-button>
              <el-button
                v-if="(row as RoutingRow).status === 'DRAFT'"
                link
                @click="activate(row as RoutingRow)"
              >
                生效
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>
  </template>

  <el-dialog
    v-model="centerVisible"
    :title="editingCenterId === null ? '新建工作中心' : '编辑工作中心'"
    width="480px"
  >
    <el-alert
      v-if="centerError"
      class="page-alert"
      type="error"
      :title="centerError"
      :closable="false"
      show-icon
    />
    <el-form label-width="100px">
      <el-form-item label="编码">
        <el-input
          v-model="centerForm.code"
          maxlength="32"
        />
      </el-form-item>
      <el-form-item label="名称">
        <el-input
          v-model="centerForm.name"
          maxlength="100"
        />
      </el-form-item>
      <el-form-item label="日产能">
        <el-input-number
          v-model="centerForm.capacityPerDay"
          :min="0"
          :controls="false"
          class="full-width"
        />
      </el-form-item>
      <el-form-item label="小时费率">
        <el-input-number
          v-model="centerForm.hourlyRate"
          :min="0"
          :precision="4"
          :controls="false"
          class="full-width"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="centerVisible = false">
        取消
      </el-button>
      <el-button
        type="primary"
        :loading="centerSaving"
        @click="submitCenter"
      >
        保存
      </el-button>
    </template>
  </el-dialog>

  <el-dialog
    v-model="routingVisible"
    title="新建工艺路线"
    width="820px"
  >
    <el-alert
      v-if="routingError"
      class="page-alert"
      type="error"
      :title="routingError"
      :closable="false"
      show-icon
    />
    <el-form label-width="84px">
      <div class="form-grid">
        <el-form-item label="物料">
          <el-select
            v-model="routingForm.itemId"
            filterable
            placeholder="选择物料"
          >
            <el-option
              v-for="item in items"
              :key="item.id"
              :label="`${item.code} · ${item.name}`"
              :value="item.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="版本">
          <el-input
            v-model="routingForm.version"
            maxlength="16"
          />
        </el-form-item>
      </div>
      <div class="tab-actions">
        <span class="section-note">工序</span>
        <el-button
          link
          @click="addOperation"
        >
          添加工序
        </el-button>
      </div>
      <el-table
        :data="routingForm.operations"
        class="table-list"
      >
        <el-table-column
          label="工序号"
          width="100"
        >
          <template #default="{ row }">
            <el-input-number
              v-model="row.opNo"
              :min="1"
              :controls="false"
              class="full-width"
            />
          </template>
        </el-table-column>
        <el-table-column
          label="工序名称"
          min-width="150"
        >
          <template #default="{ row }">
            <el-input
              v-model="row.name"
              maxlength="100"
            />
          </template>
        </el-table-column>
        <el-table-column
          label="工作中心"
          min-width="170"
        >
          <template #default="{ row }">
            <el-select
              v-model="row.workCenterId"
              filterable
              placeholder="选择"
            >
              <el-option
                v-for="center in centerOptions"
                :key="center.id"
                :label="`${center.code} · ${center.name}`"
                :value="center.id"
              />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column
          label="准备工时"
          width="110"
        >
          <template #default="{ row }">
            <el-input-number
              v-model="row.setupMinutes"
              :min="0"
              :controls="false"
              class="full-width"
            />
          </template>
        </el-table-column>
        <el-table-column
          label="单件工时"
          width="110"
        >
          <template #default="{ row }">
            <el-input-number
              v-model="row.runMinutesPerUnit"
              :min="0"
              :controls="false"
              class="full-width"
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
              @click="removeOperation($index)"
            >
              移除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-form>
    <template #footer>
      <el-button @click="routingVisible = false">
        取消
      </el-button>
      <el-button
        type="primary"
        :loading="routingSaving"
        @click="submitRouting"
      >
        创建
      </el-button>
    </template>
  </el-dialog>

  <el-drawer
    v-model="routingDetailVisible"
    title="工艺路线详情"
    size="700px"
  >
    <template v-if="routingDetail">
      <el-descriptions
        :column="2"
        border
      >
        <el-descriptions-item label="路线号">
          {{ routingDetail.routingNo }}
        </el-descriptions-item>
        <el-descriptions-item label="状态">
          {{ labelOf(ROUTING_STATUS_LABEL, routingDetail.status) }}
        </el-descriptions-item>
        <el-descriptions-item label="物料">
          {{ routingDetail.itemName || routingItemName(routingDetail.itemId) }}
        </el-descriptions-item>
        <el-descriptions-item label="版本">
          {{ routingDetail.version }}
        </el-descriptions-item>
        <el-descriptions-item label="创建时间">
          {{ formatDateTime(routingDetail.createdAt) }}
        </el-descriptions-item>
        <el-descriptions-item label="生效时间">
          {{ formatDateTime(routingDetail.activatedAt) }}
        </el-descriptions-item>
      </el-descriptions>
      <h3 class="detail-title">
        工序
      </h3>
      <el-table
        :data="routingDetail.operations"
        class="table-list"
      >
        <el-table-column
          prop="opNo"
          label="#"
          width="60"
        />
        <el-table-column
          prop="name"
          label="工序"
          min-width="140"
        />
        <el-table-column
          label="工作中心"
          min-width="150"
        >
          <template #default="{ row }">
            {{ row.workCenterName }}
            <span class="mono">{{ row.workCenterCode }}</span>
          </template>
        </el-table-column>
        <el-table-column
          label="准备 / 单件工时"
          align="right"
          width="150"
        >
          <template #default="{ row }">
            {{ formatQty(row.setupMinutes) }} / {{ formatQty(row.runMinutesPerUnit) }}
          </template>
        </el-table-column>
      </el-table>
    </template>
  </el-drawer>
</template>

<style scoped>
.back-link {
  color: var(--muted);
  font-size: 12px;
  text-decoration: none;
  border-bottom: 1px solid var(--rule);
}

.back-link:hover {
  color: var(--ink);
  border-color: var(--ink);
}

.options-loading {
  min-height: 220px;
}

.tab-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 20px;
}

.full-width {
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
</style>
