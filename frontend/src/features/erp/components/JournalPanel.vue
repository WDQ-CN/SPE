<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessageBox } from 'element-plus'
import 'element-plus/es/components/message-box/style/css'

import {
  createManualJournal,
  getJournal,
  pageGlAccounts,
  pageJournals,
  reverseJournalEntry,
  type CompanyOption,
  type GlAccountRow,
  type JournalDetail,
  type JournalRow,
} from '@/features/erp/api'
import {
  JOURNAL_STATUS_LABEL,
  formatAmount,
  formatDateTime,
  labelOf,
  statusTone,
} from '@/features/erp/format'
import { usePagedList } from '@/shared/composables/usePagedList'

const props = defineProps<{ companies: CompanyOption[] }>()

const filters = reactive<{
  companyId?: number
  sourceType: string
  keyword: string
  from: string
  to: string
}>({ sourceType: '', keyword: '', from: '', to: '' })

const { rows, total, page, size, loading, error, load } = usePagedList<JournalRow>(
  (targetPage, pageSize) =>
    pageJournals({
      page: targetPage,
      size: pageSize,
      companyId: filters.companyId,
      sourceType: filters.sourceType.trim() || undefined,
      keyword: filters.keyword.trim() || undefined,
      from: filters.from || undefined,
      to: filters.to || undefined,
    }),
)

onMounted(() => {
  filters.companyId = props.companies[0]?.id
  void load(1)
})

function search(): void {
  void load(1)
}

const detailVisible = ref(false)
const detail = ref<JournalDetail | null>(null)

async function openDetail(id: number): Promise<void> {
  detailVisible.value = true
  detail.value = await getJournal(id).catch(() => null)
}

// ---- 手工凭证 ----

interface ManualLineForm {
  accountId: number | undefined
  debit: number
  credit: number
  description: string
}

const accounts = ref<GlAccountRow[]>([])
const manualVisible = ref(false)
const manualSaving = ref(false)
const manualError = ref('')

const manualForm = reactive<{
  companyId: number | undefined
  entryDate: string
  currency: string
  description: string
  reason: string
  lines: ManualLineForm[]
}>({
  companyId: undefined,
  entryDate: today(),
  currency: 'CNY',
  description: '',
  reason: '',
  lines: [],
})

const manualDebit = computed(() =>
  manualForm.lines.reduce((sum, line) => sum + Number(line.debit || 0), 0),
)
const manualCredit = computed(() =>
  manualForm.lines.reduce((sum, line) => sum + Number(line.credit || 0), 0),
)
const manualBalanced = computed(
  () =>
    manualDebit.value > 0 &&
    Math.abs(manualDebit.value - manualCredit.value) < 0.00005,
)

function today(): string {
  return new Date().toISOString().slice(0, 10)
}

function newLine(): ManualLineForm {
  return { accountId: undefined, debit: 0, credit: 0, description: '' }
}

async function loadAccounts(companyId?: number): Promise<void> {
  if (!companyId) {
    accounts.value = []
    return
  }
  try {
    const result = await pageGlAccounts({
      page: 1,
      size: 100,
      companyId,
      status: 'ACTIVE',
    })
    accounts.value = result.list
  } catch {
    accounts.value = []
  }
}

async function openManual(): Promise<void> {
  manualForm.companyId = filters.companyId ?? props.companies[0]?.id
  manualForm.entryDate = today()
  manualForm.currency =
    props.companies.find((company) => company.id === manualForm.companyId)?.baseCurrency ?? 'CNY'
  manualForm.description = ''
  manualForm.reason = ''
  manualForm.lines = [newLine(), newLine()]
  manualError.value = ''
  await loadAccounts(manualForm.companyId)
  manualVisible.value = true
}

async function onManualCompanyChange(): Promise<void> {
  const company = props.companies.find((item) => item.id === manualForm.companyId)
  if (company) {
    manualForm.currency = company.baseCurrency
  }
  await loadAccounts(manualForm.companyId)
}

function onDebitChange(line: ManualLineForm): void {
  if (line.debit > 0) {
    line.credit = 0
  }
}

function onCreditChange(line: ManualLineForm): void {
  if (line.credit > 0) {
    line.debit = 0
  }
}

function addManualLine(): void {
  manualForm.lines.push(newLine())
}

function removeManualLine(index: number): void {
  if (manualForm.lines.length <= 2) {
    ElMessage.warning('手工凭证至少保留两行')
    return
  }
  manualForm.lines.splice(index, 1)
}

function validateManual(): string {
  if (!manualForm.companyId) {
    return '请选择公司'
  }
  if (!manualForm.entryDate) {
    return '请选择记账日期'
  }
  if (manualForm.lines.length < 2) {
    return '手工凭证至少需要两行'
  }
  for (const [index, line] of manualForm.lines.entries()) {
    if (!line.accountId) {
      return `第 ${index + 1} 行请选择科目`
    }
    if (line.debit <= 0 && line.credit <= 0) {
      return `第 ${index + 1} 行请填写借方或贷方金额`
    }
  }
  if (!manualBalanced.value) {
    return '借贷合计必须相等且大于 0'
  }
  return ''
}

async function submitManual(): Promise<void> {
  const validation = validateManual()
  if (validation) {
    manualError.value = validation
    return
  }
  manualSaving.value = true
  manualError.value = ''
  try {
    const created = await createManualJournal({
      companyId: manualForm.companyId as number,
      entryDate: manualForm.entryDate,
      currency: manualForm.currency.trim().toUpperCase(),
      description: manualForm.description.trim() || null,
      reason: manualForm.reason.trim() || null,
      lines: manualForm.lines.map((line) => ({
        accountId: line.accountId as number,
        debit: line.debit,
        credit: line.credit,
        description: line.description.trim() || null,
      })),
    })
    manualVisible.value = false
    ElMessage.success(`凭证 ${created.docNo} 已过账`)
    await load(1)
    await openDetail(created.id)
  } catch (caught) {
    manualError.value = caught instanceof Error ? caught.message : '手工凭证过账失败'
  } finally {
    manualSaving.value = false
  }
}

// ---- 红冲 ----

async function reverse(entry: JournalDetail): Promise<void> {
  const prompted = await ElMessageBox.prompt('请输入红冲原因', '红冲凭证', {
    inputPlaceholder: '例如：金额录入错误',
    inputValidator: (value) => Boolean(value && value.trim()) || '红冲原因不能为空',
    type: 'warning',
  }).catch(() => null)
  if (!prompted) {
    return
  }
  try {
    const reversal = await reverseJournalEntry(entry.id, prompted.value.trim())
    ElMessage.success(`已生成红冲凭证 ${reversal.docNo}`)
    await load()
    await openDetail(entry.id)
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
      <el-input
        v-model="filters.sourceType"
        class="list-toolbar__select"
        placeholder="来源类型"
        clearable
        @keyup.enter="search"
      />
      <el-input
        v-model="filters.keyword"
        class="list-toolbar__search"
        placeholder="凭证号或摘要"
        clearable
        @keyup.enter="search"
      />
      <el-date-picker
        v-model="filters.from"
        type="date"
        value-format="YYYY-MM-DD"
        placeholder="开始日"
        class="date-filter"
        @change="search"
      />
      <el-date-picker
        v-model="filters.to"
        type="date"
        value-format="YYYY-MM-DD"
        placeholder="结束日"
        class="date-filter"
        @change="search"
      />
      <el-button
        type="primary"
        @click="search"
      >
        查询
      </el-button>
      <el-button @click="openManual">
        新建凭证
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
        label="凭证号"
        min-width="160"
      >
        <template #default="{ row }">
          <span class="mono">{{ (row as JournalRow).docNo }}</span>
        </template>
      </el-table-column>
      <el-table-column
        label="日期"
        width="120"
      >
        <template #default="{ row }">
          {{ (row as JournalRow).entryDate }}
        </template>
      </el-table-column>
      <el-table-column
        prop="sourceType"
        label="来源"
        width="140"
      />
      <el-table-column
        prop="description"
        label="摘要"
        min-width="200"
        show-overflow-tooltip
      />
      <el-table-column
        label="金额"
        align="right"
        width="140"
      >
        <template #default="{ row }">
          {{ formatAmount((row as JournalRow).totalAmount, (row as JournalRow).currency) }}
        </template>
      </el-table-column>
      <el-table-column
        label="状态"
        width="100"
      >
        <template #default="{ row }">
          <span
            class="status-mark"
            :class="(row as JournalRow).reversedById ? 'is-off' : statusTone((row as JournalRow).status)"
          >
            {{
              (row as JournalRow).reversedById
                ? '已红冲'
                : labelOf(JOURNAL_STATUS_LABEL, (row as JournalRow).status)
            }}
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
            @click="openDetail((row as JournalRow).id)"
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
      class="list-pager"
      @change="(target: number) => void load(target)"
      @size-change="() => void load(1)"
    />
  </div>

  <el-drawer
    v-model="detailVisible"
    title="会计凭证"
    size="720px"
  >
    <template v-if="detail">
      <div class="drawer-actions">
        <el-button
          v-if="detail.status === 'POSTED' && !detail.reversedById"
          type="danger"
          plain
          @click="reverse(detail)"
        >
          红冲
        </el-button>
      </div>
      <el-descriptions
        :column="2"
        border
      >
        <el-descriptions-item label="凭证号">
          {{ detail.docNo }}
        </el-descriptions-item>
        <el-descriptions-item label="日期">
          {{ detail.entryDate }}
        </el-descriptions-item>
        <el-descriptions-item label="来源">
          {{ detail.sourceType }} #{{ detail.sourceId }}
        </el-descriptions-item>
        <el-descriptions-item label="状态">
          {{ labelOf(JOURNAL_STATUS_LABEL, detail.status) }}
        </el-descriptions-item>
        <el-descriptions-item label="金额">
          {{ formatAmount(detail.totalAmount, detail.currency) }}
        </el-descriptions-item>
        <el-descriptions-item label="过账时间">
          {{ formatDateTime(detail.postedAt) }}
        </el-descriptions-item>
        <el-descriptions-item
          v-if="detail.reversedById"
          label="红冲凭证"
        >
          #{{ detail.reversedById }}
        </el-descriptions-item>
      </el-descriptions>
      <el-table
        :data="detail.lines"
        class="table-list detail-table"
      >
        <el-table-column
          prop="lineNo"
          label="#"
          width="50"
        />
        <el-table-column
          label="科目"
          min-width="200"
        >
          <template #default="{ row }">
            {{ row.accountCode }} · {{ row.accountName }}
          </template>
        </el-table-column>
        <el-table-column
          label="借方"
          align="right"
          width="130"
        >
          <template #default="{ row }">
            {{ formatAmount(row.debit) }}
          </template>
        </el-table-column>
        <el-table-column
          label="贷方"
          align="right"
          width="130"
        >
          <template #default="{ row }">
            {{ formatAmount(row.credit) }}
          </template>
        </el-table-column>
        <el-table-column
          prop="description"
          label="摘要"
          min-width="140"
        />
      </el-table>
    </template>
    <el-empty
      v-else
      description="加载中"
    />
  </el-drawer>

  <el-dialog
    v-model="manualVisible"
    title="新建手工凭证"
    width="920px"
  >
    <el-alert
      v-if="manualError"
      class="page-alert"
      type="error"
      :title="manualError"
      :closable="false"
      show-icon
    />
    <el-form label-width="84px">
      <div class="form-grid">
        <el-form-item label="公司">
          <el-select
            v-model="manualForm.companyId"
            placeholder="选择公司"
            @change="onManualCompanyChange"
          >
            <el-option
              v-for="company in props.companies"
              :key="company.id"
              :label="`${company.code} · ${company.name}`"
              :value="company.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="记账日期">
          <el-date-picker
            v-model="manualForm.entryDate"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="选择日期"
          />
        </el-form-item>
        <el-form-item label="币种">
          <el-input
            v-model="manualForm.currency"
            maxlength="3"
          />
        </el-form-item>
        <el-form-item label="摘要">
          <el-input
            v-model="manualForm.description"
            maxlength="200"
            placeholder="可选"
          />
        </el-form-item>
        <el-form-item label="原因">
          <el-input
            v-model="manualForm.reason"
            maxlength="200"
            placeholder="可选，如月末调整"
          />
        </el-form-item>
      </div>

      <div class="line-head">
        <span class="line-head__title">分录行</span>
        <el-button
          link
          @click="addManualLine"
        >
          添加一行
        </el-button>
      </div>
      <el-table
        :data="manualForm.lines"
        class="table-list"
      >
        <el-table-column
          label="科目"
          min-width="210"
        >
          <template #default="{ row }">
            <el-select
              v-model="row.accountId"
              placeholder="选择科目"
              filterable
            >
              <el-option
                v-for="account in accounts"
                :key="account.id"
                :label="`${account.code} · ${account.name}`"
                :value="account.id"
              />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column
          label="借方"
          width="140"
        >
          <template #default="{ row }">
            <el-input-number
              v-model="row.debit"
              :min="0"
              :precision="4"
              :controls="false"
              class="line-number"
              @change="onDebitChange(row as ManualLineForm)"
            />
          </template>
        </el-table-column>
        <el-table-column
          label="贷方"
          width="140"
        >
          <template #default="{ row }">
            <el-input-number
              v-model="row.credit"
              :min="0"
              :precision="4"
              :controls="false"
              class="line-number"
              @change="onCreditChange(row as ManualLineForm)"
            />
          </template>
        </el-table-column>
        <el-table-column
          label="行摘要"
          min-width="160"
        >
          <template #default="{ row }">
            <el-input
              v-model="row.description"
              maxlength="200"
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
              @click="removeManualLine($index)"
            >
              移除
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <p
        class="line-total"
        :class="{ 'is-unbalanced': !manualBalanced }"
      >
        借方 {{ formatAmount(manualDebit) }} · 贷方 {{ formatAmount(manualCredit) }} ·
        差额 {{ formatAmount(manualDebit - manualCredit) }}
      </p>
    </el-form>

    <template #footer>
      <el-button @click="manualVisible = false">
        取消
      </el-button>
      <el-button
        type="primary"
        :loading="manualSaving"
        :disabled="!manualBalanced"
        @click="submitManual"
      >
        过账
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.date-filter {
  width: 150px;
}

.detail-table {
  margin-top: 20px;
}

.drawer-actions {
  display: flex;
  justify-content: flex-end;
  margin-bottom: 12px;
}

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

.line-total.is-unbalanced {
  color: var(--danger, #b3261e);
}
</style>
