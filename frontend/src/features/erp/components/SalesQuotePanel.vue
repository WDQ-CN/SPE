<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessageBox } from 'element-plus'
import 'element-plus/es/components/message-box/style/css'

import {
  acceptSalesQuote,
  createSalesQuote,
  getSalesQuote,
  listSalesQuotes,
  sendSalesQuote,
  type CompanyOption,
  type CustomerOption,
  type ItemOption,
  type SalesQuoteDetail,
  type SalesQuoteRow,
} from '@/features/erp/api'
import {
  SALES_QUOTE_STATUS_LABEL,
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
  customers: CustomerOption[]
  items: ItemOption[]
}>()

interface QuoteLineForm {
  itemId: number | undefined
  qty: number
  uom: string
  unitPrice: number
  discountRate: number
  taxRate: number
}

const filters = reactive<{ companyId?: number; status: string }>({ status: '' })
const statusOptions = Object.entries(SALES_QUOTE_STATUS_LABEL)

const customerNames = computed(
  () => new Map(props.customers.map((customer) => [customer.id, customer.name])),
)

function customerName(id: number): string {
  return customerNames.value.get(id) ?? `#${id}`
}

const { rows, total, page, size, loading, error, load } = usePagedList<SalesQuoteRow>(
  (targetPage, pageSize) =>
    listSalesQuotes({
      page: targetPage,
      size: pageSize,
      companyId: filters.companyId,
      status: filters.status || undefined,
    }),
)

onMounted(async () => {
  filters.companyId = props.companies[0]?.id
  await load(1)
})

function search(): void {
  void load(1)
}

function resetSearch(): void {
  filters.companyId = props.companies[0]?.id
  filters.status = ''
  void load(1)
}

// ---- 新建报价 ----

function defaultValidUntil(): string {
  const date = new Date()
  date.setDate(date.getDate() + 30)
  return date.toISOString().slice(0, 10)
}

const createVisible = ref(false)
const form = reactive<{
  companyId: number | undefined
  customerId: number | undefined
  currency: string
  validUntil: string
  lines: QuoteLineForm[]
}>({
  companyId: undefined,
  customerId: undefined,
  currency: 'CNY',
  validUntil: defaultValidUntil(),
  lines: [],
})

const { submitting: saving, errorMessage: saveError, run: runSave, clearError } = useSubmit()

const formTotal = computed(() =>
  form.lines.reduce((sum, line) => {
    const net = line.qty * line.unitPrice * (1 - line.discountRate)
    return sum + net * (1 + line.taxRate)
  }, 0),
)

function newLine(): QuoteLineForm {
  return { itemId: undefined, qty: 1, uom: '', unitPrice: 0, discountRate: 0, taxRate: 0.13 }
}

function openCreate(): void {
  form.companyId = filters.companyId ?? props.companies[0]?.id
  form.customerId = undefined
  form.currency = 'CNY'
  form.validUntil = defaultValidUntil()
  form.lines = [newLine()]
  clearError()
  createVisible.value = true
}

function onCompanyChange(): void {
  const company = props.companies.find((item) => item.id === form.companyId)
  if (company) {
    form.currency = company.baseCurrency
  }
}

function onCustomerChange(): void {
  const customer = props.customers.find((item) => item.id === form.customerId)
  if (customer && customer.currency) {
    form.currency = customer.currency
  }
}

function onItemChange(line: QuoteLineForm): void {
  const item = props.items.find((option) => option.id === line.itemId)
  if (item) {
    line.uom = item.baseUom
  }
}

function addLine(): void {
  form.lines.push(newLine())
}

function removeLine(index: number): void {
  if (form.lines.length <= 1) {
    ElMessage.warning('报价至少保留一行')
    return
  }
  form.lines.splice(index, 1)
}

function validateForm(): string {
  if (!form.companyId) {
    return '请选择公司'
  }
  if (!form.customerId) {
    return '请选择客户'
  }
  if (!form.validUntil) {
    return '请选择有效期'
  }
  for (const [index, line] of form.lines.entries()) {
    if (!line.itemId) {
      return `第 ${index + 1} 行请选择物料`
    }
    if (line.qty <= 0) {
      return `第 ${index + 1} 行数量必须大于 0`
    }
    if (line.unitPrice < 0) {
      return `第 ${index + 1} 行单价不能为负`
    }
  }
  return ''
}

async function submitCreate(): Promise<void> {
  const validation = validateForm()
  if (validation) {
    ElMessage.warning(validation)
    return
  }
  const ok = await runSave(async () => {
    await createSalesQuote({
      companyId: form.companyId as number,
      customerId: form.customerId as number,
      currency: form.currency.trim().toUpperCase(),
      validUntil: form.validUntil,
      lines: form.lines.map((line) => ({
        itemId: line.itemId as number,
        qty: line.qty,
        uom: line.uom || 'EA',
        unitPrice: line.unitPrice,
        discountRate: line.discountRate,
        taxRate: line.taxRate,
      })),
    })
  })
  if (ok) {
    createVisible.value = false
    ElMessage.success('销售报价已创建')
    await load(1)
  }
}

// ---- 详情与状态动作 ----

const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<SalesQuoteDetail | null>(null)

async function openDetail(id: number): Promise<void> {
  detailLoading.value = true
  detailVisible.value = true
  try {
    detail.value = await getSalesQuote(id)
  } catch {
    detail.value = null
  } finally {
    detailLoading.value = false
  }
}

async function act(row: SalesQuoteRow, action: 'send' | 'accept'): Promise<void> {
  const verb = action === 'send' ? '发送' : '转为销售订单'
  const confirmed = await ElMessageBox.confirm(`确定要${verb}「${row.quoteNo}」吗？`, '提示', {
    type: 'warning',
  }).catch(() => false)
  if (confirmed === false) {
    return
  }
  try {
    if (action === 'send') {
      await sendSalesQuote(row.id)
      ElMessage.success('报价已发送')
    } else {
      const order = await acceptSalesQuote(row.id)
      ElMessage.success(`已转销售订单 ${order.orderNo}`)
    }
    await load()
    if (detail.value?.id === row.id) {
      detail.value = await getSalesQuote(row.id)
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
      clearable
      aria-label="公司"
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
      aria-label="报价状态"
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
    <el-button @click="resetSearch">
      重置
    </el-button>
    <el-button @click="openCreate">
      新建报价
    </el-button>
    <span class="list-toolbar__note">共 {{ total }} 张报价</span>
  </form>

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
      label="报价号"
      min-width="150"
    >
      <template #default="{ row }">
        <span class="mono">{{ (row as SalesQuoteRow).quoteNo }}</span>
      </template>
    </el-table-column>
    <el-table-column
      label="客户"
      min-width="170"
    >
      <template #default="{ row }">
        {{ customerName((row as SalesQuoteRow).customerId) }}
      </template>
    </el-table-column>
    <el-table-column
      label="状态"
      width="110"
    >
      <template #default="{ row }">
        <span
          class="status-mark"
          :class="statusTone((row as SalesQuoteRow).status)"
        >
          {{ labelOf(SALES_QUOTE_STATUS_LABEL, (row as SalesQuoteRow).status) }}
        </span>
      </template>
    </el-table-column>
    <el-table-column
      label="有效期至"
      width="120"
    >
      <template #default="{ row }">
        {{ (row as SalesQuoteRow).validUntil }}
      </template>
    </el-table-column>
    <el-table-column
      label="价税合计"
      align="right"
      min-width="130"
    >
      <template #default="{ row }">
        {{ formatAmount((row as SalesQuoteRow).totalAmount, (row as SalesQuoteRow).currency) }}
      </template>
    </el-table-column>
    <el-table-column
      label="创建时间"
      min-width="160"
    >
      <template #default="{ row }">
        {{ formatDateTime((row as SalesQuoteRow).createdAt) }}
      </template>
    </el-table-column>
    <el-table-column
      label="操作"
      width="190"
      align="right"
    >
      <template #default="{ row }">
        <el-button
          link
          @click="openDetail((row as SalesQuoteRow).id)"
        >
          详情
        </el-button>
        <el-button
          v-if="(row as SalesQuoteRow).status === 'DRAFT'"
          link
          @click="act(row as SalesQuoteRow, 'send')"
        >
          发送
        </el-button>
        <el-button
          v-if="(row as SalesQuoteRow).status === 'SENT'"
          link
          @click="act(row as SalesQuoteRow, 'accept')"
        >
          转订单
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
    title="销售报价详情"
    size="720px"
  >
    <div v-loading="detailLoading">
      <template v-if="detail">
        <el-descriptions
          :column="2"
          border
        >
          <el-descriptions-item label="报价号">
            {{ detail.quoteNo }}
          </el-descriptions-item>
          <el-descriptions-item label="状态">
            {{ labelOf(SALES_QUOTE_STATUS_LABEL, detail.status) }}
          </el-descriptions-item>
          <el-descriptions-item label="客户">
            {{ detail.customerName || `#${detail.customerId}` }}
          </el-descriptions-item>
          <el-descriptions-item label="币种">
            {{ detail.currency }}
          </el-descriptions-item>
          <el-descriptions-item label="有效期至">
            {{ detail.validUntil }}
          </el-descriptions-item>
          <el-descriptions-item label="价税合计">
            {{ formatAmount(detail.totalAmount, detail.currency) }}
          </el-descriptions-item>
          <el-descriptions-item label="发送时间">
            {{ detail.sentAt ? formatDateTime(detail.sentAt) : '—' }}
          </el-descriptions-item>
          <el-descriptions-item label="转单时间">
            {{ detail.acceptedAt ? formatDateTime(detail.acceptedAt) : '—' }}
          </el-descriptions-item>
        </el-descriptions>

        <h3 class="detail-title">
          报价行
        </h3>
        <el-table
          :data="detail.lines"
          class="table-list"
        >
          <el-table-column
            prop="lineNo"
            label="#"
            width="50"
          />
          <el-table-column
            label="物料"
            min-width="180"
          >
            <template #default="{ row }">
              {{ row.itemName || '—' }} <span class="mono">{{ row.itemCode }}</span>
            </template>
          </el-table-column>
          <el-table-column
            label="数量"
            align="right"
            width="110"
          >
            <template #default="{ row }">
              {{ formatQty(row.qty) }} {{ row.uom }}
            </template>
          </el-table-column>
          <el-table-column
            label="单价"
            align="right"
            width="110"
          >
            <template #default="{ row }">
              {{ formatAmount(row.unitPrice) }}
            </template>
          </el-table-column>
          <el-table-column
            label="折扣"
            align="right"
            width="90"
          >
            <template #default="{ row }">
              {{ formatQty(row.discountRate) }}
            </template>
          </el-table-column>
          <el-table-column
            label="税额"
            align="right"
            width="110"
          >
            <template #default="{ row }">
              {{ formatAmount(row.taxAmount) }}
            </template>
          </el-table-column>
        </el-table>
      </template>
      <el-empty
        v-else-if="!detailLoading"
        description="未找到报价"
      />
    </div>
  </el-drawer>

  <el-dialog
    v-model="createVisible"
    title="新建销售报价"
    width="860px"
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
      <div class="form-grid">
        <el-form-item label="公司">
          <el-select
            v-model="form.companyId"
            placeholder="选择公司"
            @change="onCompanyChange"
          >
            <el-option
              v-for="company in props.companies"
              :key="company.id"
              :label="`${company.code} · ${company.name}`"
              :value="company.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="客户">
          <el-select
            v-model="form.customerId"
            placeholder="选择客户"
            filterable
            @change="onCustomerChange"
          >
            <el-option
              v-for="customer in props.customers"
              :key="customer.id"
              :label="`${customer.code} · ${customer.name}`"
              :value="customer.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="币种">
          <el-input
            v-model="form.currency"
            maxlength="3"
          />
        </el-form-item>
        <el-form-item label="有效期">
          <el-date-picker
            v-model="form.validUntil"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="选择有效期"
          />
        </el-form-item>
      </div>

      <div class="line-head">
        <span class="line-head__title">报价行</span>
        <el-button
          link
          @click="addLine"
        >
          添加一行
        </el-button>
      </div>
      <el-table
        :data="form.lines"
        class="table-list"
      >
        <el-table-column
          label="物料"
          min-width="210"
        >
          <template #default="{ row }">
            <el-select
              v-model="row.itemId"
              placeholder="选择物料"
              filterable
              @change="onItemChange(row as QuoteLineForm)"
            >
              <el-option
                v-for="item in props.items"
                :key="item.id"
                :label="`${item.code} · ${item.name}`"
                :value="item.id"
              />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column
          label="数量"
          width="120"
        >
          <template #default="{ row }">
            <el-input-number
              v-model="row.qty"
              :min="0.000001"
              :controls="false"
              class="line-number"
            />
          </template>
        </el-table-column>
        <el-table-column
          label="单位"
          width="90"
        >
          <template #default="{ row }">
            <el-input
              v-model="row.uom"
              maxlength="16"
            />
          </template>
        </el-table-column>
        <el-table-column
          label="单价"
          width="120"
        >
          <template #default="{ row }">
            <el-input-number
              v-model="row.unitPrice"
              :min="0"
              :precision="4"
              :controls="false"
              class="line-number"
            />
          </template>
        </el-table-column>
        <el-table-column
          label="折扣率"
          width="110"
        >
          <template #default="{ row }">
            <el-input-number
              v-model="row.discountRate"
              :min="0"
              :max="1"
              :step="0.01"
              :precision="4"
              :controls="false"
              class="line-number"
            />
          </template>
        </el-table-column>
        <el-table-column
          label="税率"
          width="110"
        >
          <template #default="{ row }">
            <el-input-number
              v-model="row.taxRate"
              :min="0"
              :max="1"
              :step="0.01"
              :precision="4"
              :controls="false"
              class="line-number"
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
              @click="removeLine($index)"
            >
              移除
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <p class="line-total">
        预估价税合计：<strong>{{ formatAmount(formTotal, form.currency) }}</strong>
      </p>
    </el-form>

    <template #footer>
      <el-button @click="createVisible = false">
        取消
      </el-button>
      <el-button
        type="primary"
        :loading="saving"
        @click="submitCreate"
      >
        创建报价
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 20px;
}

.line-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 8px 0;
  padding-bottom: 8px;
  border-bottom: 1px solid var(--rule);
}

.line-head__title {
  color: var(--muted);
  font-size: 12px;
  letter-spacing: 0.08em;
  text-transform: uppercase;
}

.line-number {
  width: 100%;
}

.line-total {
  margin: 16px 0 0;
  text-align: right;
  font-size: 13px;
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
