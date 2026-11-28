<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'

import { saveBlob } from '@/shared/download'
import {
  downloadBalanceSheet,
  downloadCashFlow,
  downloadIncomeStatement,
  getApReconciliation,
  getArReconciliation,
  getAssetReconciliation,
  getBalanceSheet,
  getCashFlow,
  getIncomeStatement,
  getInventoryReconciliation,
  getTrialBalance,
  type ApReconciliation,
  type ArReconciliation,
  type AssetReconciliation,
  type BalanceSheet,
  type CashFlow,
  type CompanyOption,
  type IncomeStatement,
  type InventoryReconciliation,
  type TrialBalance,
} from '@/features/erp/api'
import { formatAmount, formatQty } from '@/features/erp/format'

const props = defineProps<{ companies: CompanyOption[] }>()

const companyId = ref<number | undefined>(props.companies[0]?.id)
const from = ref('')
const to = ref('')
const asOf = ref('')
const loading = ref(false)
const error = ref('')
/**
 * 各报表独立错误：8 张报表里 4 张对账报表依赖科目映射，公司未配置时只有该块不可用，
 * 不能让整页报表一起空白，也不能让 400 冒成全局控制台错误。
 */
const blockErrors = ref<Record<string, string>>({})
/** 按需加载：强制依赖科目映射的报表不随页面进入就请求，避免未配置公司整页 400。 */
const loadedOnDemand = ref<Record<string, boolean>>({})

const trial = ref<TrialBalance | null>(null)
const balanceSheet = ref<BalanceSheet | null>(null)
const incomeStatement = ref<IncomeStatement | null>(null)
const cashFlow = ref<CashFlow | null>(null)
const ap = ref<ApReconciliation | null>(null)
const ar = ref<ArReconciliation | null>(null)
const asset = ref<AssetReconciliation | null>(null)
const inventory = ref<InventoryReconciliation | null>(null)

const balanceRows = computed(() => {
  const sheet = balanceSheet.value
  if (!sheet) {
    return []
  }
  return [
    ...sheet.assets.map((row) => ({ ...row, category: '资产' })),
    ...sheet.liabilities.map((row) => ({ ...row, category: '负债' })),
    ...sheet.equity.map((row) => ({ ...row, category: '权益' })),
    {
      accountId: 0,
      accountCode: '',
      accountName: '未结转损益（累计）',
      amount: sheet.unclosedProfit,
      category: '权益',
    },
  ]
})

const incomeRows = computed(() => {
  const statement = incomeStatement.value
  if (!statement) {
    return []
  }
  return [
    ...statement.revenue.map((row) => ({ ...row, category: '收入' })),
    ...statement.expenses.map((row) => ({ ...row, category: '费用' })),
  ]
})

async function exportBalanceSheet(): Promise<void> {
  if (!companyId.value) {
    return
  }
  try {
    const blob = await downloadBalanceSheet(companyId.value, asOf.value || undefined)
    saveBlob(blob, `balance-sheet-${asOf.value || 'latest'}.xlsx`)
  } catch {
    // downloadFile 已提示错误
  }
}

async function exportIncomeStatement(): Promise<void> {
  if (!companyId.value) {
    return
  }
  try {
    const blob = await downloadIncomeStatement(
      companyId.value,
      from.value || undefined,
      to.value || undefined,
    )
    saveBlob(blob, `income-statement-${from.value || 'all'}-${to.value || 'all'}.xlsx`)
  } catch {
    // downloadFile 已提示错误
  }
}

async function exportCashFlow(): Promise<void> {
  if (!companyId.value) {
    return
  }
  try {
    const blob = await downloadCashFlow(
      companyId.value,
      from.value || undefined,
      to.value || undefined,
    )
    saveBlob(blob, `cash-flow-${from.value || 'all'}-${to.value || 'all'}.xlsx`)
  } catch {
    // downloadFile 已提示错误
  }
}

const CASH_FLOW_CATEGORY_LABEL: Record<string, string> = {
  OPERATING: '经营',
  INVESTING: '投资',
  FINANCING: '筹资',
  OTHER: '其他',
}

function cashFlowCategoryLabel(category: string): string {
  return CASH_FLOW_CATEGORY_LABEL[category] ?? category
}

let loadSeq = 0

/** 单张报表失败只标记该块，不中断其它报表。 */
async function fetchBlock<T>(key: string, call: () => Promise<T>, seq: number): Promise<T | null> {
  try {
    return await call()
  } catch (caught) {
    if (seq === loadSeq) {
      blockErrors.value = {
        ...blockErrors.value,
        [key]: caught instanceof Error ? caught.message : '加载失败',
      }
    }
    return null
  }
}

async function load(): Promise<void> {
  if (!companyId.value) {
    error.value = '请选择公司'
    return
  }
  const seq = ++loadSeq
  loading.value = true
  error.value = ''
  blockErrors.value = {}
  const company = companyId.value
  const fromArg = from.value || undefined
  const toArg = to.value || undefined
  const asOfArg = asOf.value || undefined

  // 基础四表：不依赖科目映射，进入页面即加载
  const [trialData, sheetData, incomeData] = await Promise.all([
    fetchBlock('trial', () => getTrialBalance(company, fromArg, toArg), seq),
    fetchBlock('balance', () => getBalanceSheet(company, asOfArg), seq),
    fetchBlock('income', () => getIncomeStatement(company, fromArg, toArg), seq),
  ])
  if (seq !== loadSeq) {
    return
  }
  trial.value = trialData
  balanceSheet.value = sheetData
  incomeStatement.value = incomeData
  // 现金流量表同样依赖收款/付款科目映射：只在用户点开时加载
  if (loadedOnDemand.value.cashFlow) {
    cashFlow.value = await fetchBlock('cashFlow', () => getCashFlow(company, fromArg, toArg), seq)
  }

  // 对账四表：只在用户已展开/点击过时刷新，未配置映射的公司不再一进页面就 400
  if (loadedOnDemand.value.ap) {
    ap.value = await fetchBlock('ap', () => getApReconciliation(company, asOfArg), seq)
  }
  if (loadedOnDemand.value.ar) {
    ar.value = await fetchBlock('ar', () => getArReconciliation(company, asOfArg), seq)
  }
  if (loadedOnDemand.value.asset) {
    asset.value = await fetchBlock('asset', () => getAssetReconciliation(company), seq)
  }
  if (loadedOnDemand.value.inventory) {
    inventory.value = await fetchBlock('inventory', () => getInventoryReconciliation(company, asOfArg), seq)
  }
  if (seq === loadSeq) {
    loading.value = false
  }
}

/** 对账报表的按需加载入口（点击区块标题或“加载”按钮时调用）。 */
async function loadBlock(
  key: 'cashFlow' | 'ap' | 'ar' | 'asset' | 'inventory',
): Promise<void> {
  if (!companyId.value || loadedOnDemand.value[key]) {
    return
  }
  loadedOnDemand.value = { ...loadedOnDemand.value, [key]: true }
  const seq = ++loadSeq
  const company = companyId.value
  const asOfArg = asOf.value || undefined
  loading.value = true
  if (key === 'cashFlow') {
    cashFlow.value = await fetchBlock(
      'cashFlow',
      () => getCashFlow(company, from.value || undefined, to.value || undefined),
      seq,
    )
  } else if (key === 'ap') {
    ap.value = await fetchBlock('ap', () => getApReconciliation(company, asOfArg), seq)
  } else if (key === 'ar') {
    ar.value = await fetchBlock('ar', () => getArReconciliation(company, asOfArg), seq)
  } else if (key === 'asset') {
    asset.value = await fetchBlock('asset', () => getAssetReconciliation(company), seq)
  } else {
    inventory.value = await fetchBlock('inventory', () => getInventoryReconciliation(company, asOfArg), seq)
  }
  if (seq === loadSeq) {
    loading.value = false
  }
}

onMounted(() => {
  if (companyId.value) {
    void load()
  }
})
</script>

<template>
  <div>
    <form
      class="list-toolbar"
      @submit.prevent="load"
    >
      <el-select
        v-model="companyId"
        class="list-toolbar__select"
        placeholder="公司"
        @change="load"
      >
        <el-option
          v-for="company in props.companies"
          :key="company.id"
          :label="`${company.code} · ${company.name}`"
          :value="company.id"
        />
      </el-select>
      <el-date-picker
        v-model="from"
        type="date"
        value-format="YYYY-MM-DD"
        placeholder="期间开始"
        class="date-filter"
      />
      <el-date-picker
        v-model="to"
        type="date"
        value-format="YYYY-MM-DD"
        placeholder="期间结束"
        class="date-filter"
      />
      <el-date-picker
        v-model="asOf"
        type="date"
        value-format="YYYY-MM-DD"
        placeholder="截止日"
        class="date-filter"
      />
      <el-button
        type="primary"
        :loading="loading"
        @click="load"
      >
        刷新报表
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

    <section class="report-block">
      <div class="report-head">
        <h3>试算平衡</h3>
        <span
          v-if="trial"
          class="status-mark"
          :class="trial.balanced ? 'is-success' : 'is-warning'"
        >
          {{ trial.balanced ? '借贷平衡' : '借贷不平衡' }}
        </span>
      </div>
      <el-alert
        v-if="blockErrors.trial"
        type="warning"
        :title="`该报表暂不可用：${blockErrors.trial}`"
        :closable="false"
        show-icon
      />
      <el-table
        v-if="trial"
        :data="trial.rows"
        class="table-list"
        max-height="360"
      >
        <el-table-column
          label="科目"
          min-width="220"
        >
          <template #default="{ row }">
            {{ row.accountCode }} · {{ row.accountName }}
          </template>
        </el-table-column>
        <el-table-column
          label="借方发生"
          align="right"
          width="140"
        >
          <template #default="{ row }">
            {{ formatAmount(row.debitTotal) }}
          </template>
        </el-table-column>
        <el-table-column
          label="贷方发生"
          align="right"
          width="140"
        >
          <template #default="{ row }">
            {{ formatAmount(row.creditTotal) }}
          </template>
        </el-table-column>
        <el-table-column
          label="余额"
          align="right"
          width="140"
        >
          <template #default="{ row }">
            {{ formatAmount(row.balance) }}
          </template>
        </el-table-column>
      </el-table>
      <p
        v-if="trial"
        class="report-total"
      >
        借方合计 {{ formatAmount(trial.totalDebit) }} · 贷方合计
        {{ formatAmount(trial.totalCredit) }}
      </p>
    </section>

    <section class="report-block">
      <div class="report-head">
        <h3>资产负债表</h3>
        <div class="report-actions">
          <span
            v-if="balanceSheet"
            class="status-mark"
            :class="balanceSheet.balanced ? 'is-success' : 'is-warning'"
          >
            {{ balanceSheet.balanced ? '资产 = 负债 + 权益' : '报表不平衡' }}
          </span>
          <el-button
            size="small"
            :disabled="!balanceSheet"
            @click="exportBalanceSheet"
          >
            导出 Excel
          </el-button>
        </div>
        <el-alert
          v-if="blockErrors.balance"
          type="warning"
          :title="`该报表暂不可用：${blockErrors.balance}`"
          :closable="false"
          show-icon
        />
      </div>
      <el-table
        v-if="balanceSheet"
        :data="balanceRows"
        class="table-list"
        max-height="360"
      >
        <el-table-column
          prop="category"
          label="类别"
          width="80"
        />
        <el-table-column
          label="科目"
          min-width="220"
        >
          <template #default="{ row }">
            <span v-if="row.accountCode">{{ row.accountCode }} · {{ row.accountName }}</span>
            <span v-else>{{ row.accountName }}</span>
          </template>
        </el-table-column>
        <el-table-column
          label="金额"
          align="right"
          width="140"
        >
          <template #default="{ row }">
            {{ formatAmount(row.amount) }}
          </template>
        </el-table-column>
      </el-table>
      <p
        v-if="balanceSheet"
        class="report-total"
      >
        资产合计 {{ formatAmount(balanceSheet.totalAssets) }} · 负债合计
        {{ formatAmount(balanceSheet.totalLiabilities) }} · 权益合计
        {{ formatAmount(balanceSheet.totalEquity) }}
        （含未结转损益 {{ formatAmount(balanceSheet.unclosedProfit) }}）
      </p>
    </section>

    <section class="report-block">
      <div class="report-head">
        <h3>利润表</h3>
        <div class="report-actions">
          <span
            v-if="incomeStatement"
            class="status-mark"
            :class="incomeStatement.netProfit >= 0 ? 'is-success' : 'is-warning'"
          >
            净利润 {{ formatAmount(incomeStatement.netProfit) }}
          </span>
          <el-button
            size="small"
            :disabled="!incomeStatement"
            @click="exportIncomeStatement"
          >
            导出 Excel
          </el-button>
        </div>
        <el-alert
          v-if="blockErrors.income"
          type="warning"
          :title="`该报表暂不可用：${blockErrors.income}`"
          :closable="false"
          show-icon
        />
      </div>
      <el-table
        v-if="incomeStatement"
        :data="incomeRows"
        class="table-list"
        max-height="360"
      >
        <el-table-column
          prop="category"
          label="类别"
          width="80"
        />
        <el-table-column
          label="科目"
          min-width="220"
        >
          <template #default="{ row }">
            {{ row.accountCode }} · {{ row.accountName }}
          </template>
        </el-table-column>
        <el-table-column
          label="金额"
          align="right"
          width="140"
        >
          <template #default="{ row }">
            {{ formatAmount(row.amount) }}
          </template>
        </el-table-column>
      </el-table>
      <p
        v-if="incomeStatement"
        class="report-total"
      >
        收入合计 {{ formatAmount(incomeStatement.totalRevenue) }} · 费用合计
        {{ formatAmount(incomeStatement.totalExpense) }} · 净利润
        {{ formatAmount(incomeStatement.netProfit) }}
      </p>
    </section>

    <section class="report-block">
      <div class="report-head">
        <h3>现金流量表</h3>
        <div class="report-actions">
          <span
            v-if="cashFlow"
            class="status-mark"
            :class="cashFlow.reconciled ? 'is-success' : 'is-warning'"
          >
            期初 + 净变动 = 期末
          </span>
          <el-button
            size="small"
            :disabled="!cashFlow"
            @click="exportCashFlow"
          >
            导出 Excel
          </el-button>
        </div>
        <el-button
          v-if="!loadedOnDemand.cashFlow && !blockErrors.cashFlow"
          link
          type="primary"
          @click="loadBlock('cashFlow')"
        >
          加载该报表
        </el-button>
        <el-alert
          v-if="blockErrors.cashFlow"
          type="warning"
          :title="`该报表暂不可用：${blockErrors.cashFlow}`"
          :closable="false"
          show-icon
        />
      </div>
      <el-table
        v-if="cashFlow"
        :data="cashFlow.rows"
        class="table-list"
        max-height="320"
      >
        <el-table-column
          label="类别"
          width="90"
        >
          <template #default="{ row }">
            {{ cashFlowCategoryLabel(row.category) }}
          </template>
        </el-table-column>
        <el-table-column
          prop="sourceType"
          label="来源"
          min-width="200"
        />
        <el-table-column
          label="流入"
          align="right"
          width="130"
        >
          <template #default="{ row }">
            {{ formatAmount(row.inflow) }}
          </template>
        </el-table-column>
        <el-table-column
          label="流出"
          align="right"
          width="130"
        >
          <template #default="{ row }">
            {{ formatAmount(row.outflow) }}
          </template>
        </el-table-column>
        <el-table-column
          label="净额"
          align="right"
          width="130"
        >
          <template #default="{ row }">
            {{ formatAmount(row.net) }}
          </template>
        </el-table-column>
      </el-table>
      <p
        v-if="cashFlow"
        class="report-total"
      >
        期初 {{ formatAmount(cashFlow.openingBalance) }} · 经营
        {{ formatAmount(cashFlow.operatingNet) }} · 投资
        {{ formatAmount(cashFlow.investingNet) }} · 筹资
        {{ formatAmount(cashFlow.financingNet) }} · 其他
        {{ formatAmount(cashFlow.otherNet) }} · 期末
        {{ formatAmount(cashFlow.closingBalance) }}
      </p>
    </section>

    <section class="report-block">
      <div class="report-head">
        <h3>AP 子账对账</h3>
        <span
          v-if="ap"
          class="status-mark"
          :class="ap.reconciled ? 'is-success' : 'is-warning'"
        >
          {{ ap.reconciled ? '已对平' : '存在差异' }}
        </span>
      </div>
      <el-button
        v-if="!loadedOnDemand.ap && !blockErrors.ap"
        link
        type="primary"
        @click="loadBlock('ap')"
      >
        加载该报表
      </el-button>
      <el-alert
        v-if="blockErrors.ap"
        type="warning"
        :title="`该报表暂不可用：${blockErrors.ap}`"
        :closable="false"
        show-icon
      />
      <el-descriptions
        v-if="ap"
        :column="3"
        border
      >
        <el-descriptions-item label="发票总额">
          {{ formatAmount(ap.invoicedTotal) }}
        </el-descriptions-item>
        <el-descriptions-item label="已付款">
          {{ formatAmount(ap.paidTotal) }}
        </el-descriptions-item>
        <el-descriptions-item label="退货">
          {{ formatAmount(ap.returnedTotal) }}
        </el-descriptions-item>
        <el-descriptions-item label="子账余额">
          {{ formatAmount(ap.subledgerBalance) }}
        </el-descriptions-item>
        <el-descriptions-item label="GL 余额">
          {{ formatAmount(ap.glBalance) }}
        </el-descriptions-item>
        <el-descriptions-item label="差异">
          {{ formatAmount(ap.difference) }}
        </el-descriptions-item>
      </el-descriptions>
    </section>

    <section class="report-block">
      <div class="report-head">
        <h3>AR 子账对账</h3>
        <span
          v-if="ar"
          class="status-mark"
          :class="ar.reconciled ? 'is-success' : 'is-warning'"
        >
          {{ ar.reconciled ? '已对平' : '存在差异' }}
        </span>
      </div>
      <el-button
        v-if="!loadedOnDemand.ar && !blockErrors.ar"
        link
        type="primary"
        @click="loadBlock('ar')"
      >
        加载该报表
      </el-button>
      <el-alert
        v-if="blockErrors.ar"
        type="warning"
        :title="`该报表暂不可用：${blockErrors.ar}`"
        :closable="false"
        show-icon
      />
      <el-descriptions
        v-if="ar"
        :column="3"
        border
      >
        <el-descriptions-item label="开票总额">
          {{ formatAmount(ar.invoicedTotal) }}
        </el-descriptions-item>
        <el-descriptions-item label="已收款">
          {{ formatAmount(ar.receivedTotal) }}
        </el-descriptions-item>
        <el-descriptions-item label="贷项">
          {{ formatAmount(ar.returnedTotal) }}
        </el-descriptions-item>
        <el-descriptions-item label="子账余额">
          {{ formatAmount(ar.subledgerBalance) }}
        </el-descriptions-item>
        <el-descriptions-item label="GL 余额">
          {{ formatAmount(ar.glBalance) }}
        </el-descriptions-item>
        <el-descriptions-item label="差异">
          {{ formatAmount(ar.difference) }}
        </el-descriptions-item>
      </el-descriptions>
    </section>

    <section class="report-block">
      <div class="report-head">
        <h3>资产子账对账</h3>
        <span
          v-if="asset"
          class="status-mark"
          :class="asset.reconciled ? 'is-success' : 'is-warning'"
        >
          {{ asset.reconciled ? '已对平' : '存在差异' }}
        </span>
      </div>
      <el-button
        v-if="!loadedOnDemand.asset && !blockErrors.asset"
        link
        type="primary"
        @click="loadBlock('asset')"
      >
        加载该报表
      </el-button>
      <el-alert
        v-if="blockErrors.asset"
        type="warning"
        :title="`该报表暂不可用：${blockErrors.asset}`"
        :closable="false"
        show-icon
      />
      <el-descriptions
        v-if="asset"
        :column="3"
        border
      >
        <el-descriptions-item label="资产原值">
          {{ formatAmount(asset.originalCost) }}
        </el-descriptions-item>
        <el-descriptions-item label="累计折旧">
          {{ formatAmount(asset.accumulatedDepreciation) }}
        </el-descriptions-item>
        <el-descriptions-item label="账面净值">
          {{ formatAmount(asset.netBookValue) }}
        </el-descriptions-item>
        <el-descriptions-item label="GL 原值">
          {{ formatAmount(asset.glOriginalCost) }}
        </el-descriptions-item>
        <el-descriptions-item label="GL 累计折旧">
          {{ formatAmount(asset.glAccumulatedDepreciation) }}
        </el-descriptions-item>
        <el-descriptions-item label="差异">
          {{ formatAmount(asset.difference) }}
        </el-descriptions-item>
      </el-descriptions>
    </section>

    <section class="report-block">
      <div class="report-head">
        <h3>库存子账对账</h3>
        <span
          v-if="inventory"
          class="status-mark"
          :class="inventory.balanced ? 'is-success' : 'is-warning'"
        >
          {{ inventory.balanced ? '已对平' : '存在差异' }}
        </span>
      </div>
      <el-button
        v-if="!loadedOnDemand.inventory && !blockErrors.inventory"
        link
        type="primary"
        @click="loadBlock('inventory')"
      >
        加载该报表
      </el-button>
      <el-alert
        v-if="blockErrors.inventory"
        type="warning"
        :title="`该报表暂不可用：${blockErrors.inventory}`"
        :closable="false"
        show-icon
      />
      <template v-if="inventory">
        <p class="report-total">
          子账价值 {{ formatAmount(inventory.subledgerValue) }} · GL 价值
          {{ formatAmount(inventory.glValue) }} · 差异 {{ formatAmount(inventory.difference) }}
        </p>
        <el-table
          :data="inventory.rows"
          class="table-list"
          max-height="320"
        >
          <el-table-column
            prop="warehouseId"
            label="仓库"
            width="90"
          />
          <el-table-column
            prop="itemId"
            label="物料"
            width="90"
          />
          <el-table-column
            prop="lotId"
            label="批次"
            width="90"
          />
          <el-table-column
            prop="valuationMethod"
            label="计价"
            width="110"
          />
          <el-table-column
            label="数量"
            align="right"
            width="110"
          >
            <template #default="{ row }">
              {{ formatQty(row.qty) }}
            </template>
          </el-table-column>
          <el-table-column
            label="价值"
            align="right"
            width="140"
          >
            <template #default="{ row }">
              {{ formatAmount(row.value) }}
            </template>
          </el-table-column>
        </el-table>
      </template>
    </section>
  </div>
</template>

<style scoped>
.date-filter {
  width: 150px;
}

.report-block {
  margin-top: 28px;
  padding-top: 20px;
  border-top: 1px solid var(--rule);
}

.report-block:first-of-type {
  margin-top: 8px;
  border-top: 0;
  padding-top: 0;
}

.report-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}

.report-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.report-head h3 {
  margin: 0;
  color: var(--muted);
  font-size: 12px;
  font-weight: 500;
  letter-spacing: 0.08em;
  text-transform: uppercase;
}

.report-total {
  margin: 10px 0 0;
  color: var(--muted);
  font-size: 12px;
  text-align: right;
}
</style>
