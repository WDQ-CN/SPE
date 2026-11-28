<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import 'element-plus/es/components/message-box/style/css'

import {
  autoMatchBankStatement,
  closeBankStatement,
  createBankStatement,
  getBankStatement,
  listBankStatements,
  matchBankLine,
  unmatchBankLine,
  type BankStatement,
  type BankStatementLinePayload,
  type CompanyOption,
} from '@/features/erp/api'
import { formatAmount } from '@/features/erp/format'
import { BizError } from '@/shared/error-code'
import { usePagedList } from '@/shared/composables/usePagedList'
import { useSubmit } from '@/shared/composables/useSubmit'

const props = defineProps<{ companies: CompanyOption[] }>()

const filters = reactive<{ companyId?: number; status: string }>({ status: '' })

const { rows, total, page, size, loading, error, load } = usePagedList<BankStatement>(
  (targetPage, pageSize) =>
    listBankStatements({
      page: targetPage,
      size: pageSize,
      companyId: filters.companyId,
      status: filters.status || undefined,
    }),
)

onMounted(() => {
  filters.companyId = props.companies[0]?.id
  void load(1)
})

function search(): void {
  void load(1)
}

function statusLabel(status: string): string {
  return status === 'OPEN' ? '对账中' : '已关闭'
}

const createVisible = ref(false)
const form = reactive<{
  companyId: number | undefined
  accountName: string
  periodStart: string
  periodEnd: string
  openingBalance: number
  closingBalance: number
  lines: BankStatementLinePayload[]
}>({
  companyId: undefined,
  accountName: '',
  periodStart: new Date().toISOString().slice(0, 10),
  periodEnd: new Date().toISOString().slice(0, 10),
  openingBalance: 0,
  closingBalance: 0,
  lines: [],
})

const { submitting: saving, errorMessage: saveError, run: runSave, clearError } = useSubmit()

function today(): string {
  return new Date().toISOString().slice(0, 10)
}

function newLine(): BankStatementLinePayload {
  return { txnDate: today(), direction: 'OUT', amount: 0, reference: '', counterparty: '' }
}

function openCreate(): void {
  form.companyId = filters.companyId ?? props.companies[0]?.id
  form.accountName = ''
  form.periodStart = today()
  form.periodEnd = today()
  form.openingBalance = 0
  form.closingBalance = 0
  form.lines = [newLine()]
  clearError()
  createVisible.value = true
}

function addLine(): void {
  form.lines.push(newLine())
}

function removeLine(index: number): void {
  if (form.lines.length <= 1) {
    ElMessage.warning('至少保留一行流水')
    return
  }
  form.lines.splice(index, 1)
}

async function submit(): Promise<void> {
  if (!form.companyId || !form.accountName.trim()) {
    ElMessage.warning('请选择公司并填写账户名称')
    return
  }
  const ok = await runSave(async () => {
    await createBankStatement({
      companyId: form.companyId as number,
      accountName: form.accountName.trim(),
      currency: props.companies.find((item) => item.id === form.companyId)?.baseCurrency ?? 'CNY',
      periodStart: form.periodStart,
      periodEnd: form.periodEnd,
      openingBalance: form.openingBalance,
      closingBalance: form.closingBalance,
      lines: form.lines.map((line) => ({
        ...line,
        reference: line.reference?.trim() || undefined,
        counterparty: line.counterparty?.trim() || undefined,
      })),
    })
  })
  if (ok) {
    createVisible.value = false
    ElMessage.success('对账单已导入')
    await load(1)
  }
}

const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<BankStatement | null>(null)

async function openDetail(id: number): Promise<void> {
  detailVisible.value = true
  detailLoading.value = true
  try {
    detail.value = await getBankStatement(id)
  } catch {
    detail.value = null
  } finally {
    detailLoading.value = false
  }
}

async function refreshDetail(id: number): Promise<void> {
  detail.value = await getBankStatement(id)
  await load()
}

async function matchLine(lineId: number, direction: string): Promise<void> {
  if (!detail.value) {
    return
  }
  const targetType = direction === 'OUT' ? 'PAYMENT' : 'RECEIPT'
  const label = direction === 'OUT' ? '付款申请 ID' : '客户收款 ID'
  try {
    const { value } = await ElMessageBox.prompt(`请输入${label}`, '匹配业务单据', {
      inputPattern: /^\d+$/,
      inputErrorMessage: '请输入数字 ID',
    })
    detail.value = await matchBankLine(lineId, targetType, Number(value))
    ElMessage.success('已匹配')
    await load()
  } catch (caught) {
    if (caught instanceof BizError) {
      ElMessage.error(caught.message)
    }
  }
}

async function unmatch(lineId: number): Promise<void> {
  if (!detail.value) {
    return
  }
  try {
    detail.value = await unmatchBankLine(lineId)
    ElMessage.success('已取消匹配')
    await load()
  } catch (caught) {
    if (caught instanceof BizError) {
      ElMessage.error(caught.message)
    }
  }
}

async function autoMatch(row: BankStatement): Promise<void> {
  const confirmed = await ElMessageBox.confirm(
    `按金额自动匹配「${row.statementNo}」未达项？`,
    '自动匹配',
    { type: 'warning' },
  ).catch(() => false)
  if (confirmed === false) {
    return
  }
  try {
    detail.value = await autoMatchBankStatement(row.id)
    ElMessage.success('自动匹配完成')
    await load()
    if (detailVisible.value) {
      await refreshDetail(row.id)
    }
  } catch (caught) {
    if (caught instanceof BizError) {
      ElMessage.error(caught.message)
    }
  }
}

async function close(row: BankStatement): Promise<void> {
  const confirmed = await ElMessageBox.confirm(
    `确定关闭「${row.statementNo}」吗？关闭后不可再匹配，未达项保留。`,
    '关闭对账单',
    { type: 'warning' },
  ).catch(() => false)
  if (confirmed === false) {
    return
  }
  try {
    detail.value = await closeBankStatement(row.id, row.version)
    ElMessage.success('对账单已关闭')
    await load()
    if (detailVisible.value) {
      await refreshDetail(row.id)
    }
  } catch (caught) {
    if (caught instanceof BizError) {
      ElMessage.error(caught.message)
    }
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
        @change="search"
      >
        <el-option
          v-for="item in props.companies"
          :key="item.id"
          :label="`${item.code} · ${item.name}`"
          :value="item.id"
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
          label="对账中"
          value="OPEN"
        />
        <el-option
          label="已关闭"
          value="CLOSED"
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
        :disabled="!filters.companyId"
        @click="openCreate"
      >
        导入对账单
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
        label="对账单"
        min-width="180"
      >
        <template #default="{ row }">
          <span class="mono">{{ (row as BankStatement).statementNo }}</span>
        </template>
      </el-table-column>
      <el-table-column
        prop="accountName"
        label="账户"
        min-width="150"
      />
      <el-table-column
        label="期间"
        width="200"
      >
        <template #default="{ row }">
          {{ (row as BankStatement).periodStart }} ~ {{ (row as BankStatement).periodEnd }}
        </template>
      </el-table-column>
      <el-table-column
        label="期末余额"
        align="right"
        width="130"
      >
        <template #default="{ row }">
          {{ formatAmount((row as BankStatement).closingBalance) }}
        </template>
      </el-table-column>
      <el-table-column
        label="未达（收/付）"
        width="150"
      >
        <template #default="{ row }">
          {{ formatAmount((row as BankStatement).unmatchedIn) }} /
          {{ formatAmount((row as BankStatement).unmatchedOut) }}
        </template>
      </el-table-column>
      <el-table-column
        label="状态"
        width="100"
      >
        <template #default="{ row }">
          <el-tag :type="(row as BankStatement).status === 'OPEN' ? 'warning' : 'info'">
            {{ statusLabel((row as BankStatement).status) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column
        label="操作"
        width="240"
        align="right"
      >
        <template #default="{ row }">
          <el-button
            link
            @click="openDetail((row as BankStatement).id)"
          >
            查看
          </el-button>
          <el-button
            v-if="(row as BankStatement).status === 'OPEN'"
            link
            type="primary"
            @click="autoMatch(row as BankStatement)"
          >
            自动匹配
          </el-button>
          <el-button
            v-if="(row as BankStatement).status === 'OPEN'"
            link
            type="danger"
            @click="close(row as BankStatement)"
          >
            关闭
          </el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination
      v-model:current-page="page"
      v-model:page-size="size"
      :total="total"
      layout="total, prev, pager, next"
      class="pager"
      @current-change="load"
    />

    <el-dialog
      v-model="createVisible"
      title="导入银行对账单"
      width="820px"
    >
      <el-form label-width="90px">
        <el-form-item label="公司">
          <el-select
            v-model="form.companyId"
            class="list-toolbar__select"
          >
            <el-option
              v-for="item in props.companies"
              :key="item.id"
              :label="`${item.code} · ${item.name}`"
              :value="item.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="账户名称">
          <el-input
            v-model="form.accountName"
            maxlength="128"
          />
        </el-form-item>
        <el-form-item label="期间">
          <el-date-picker
            v-model="form.periodStart"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="开始"
          />
          <el-date-picker
            v-model="form.periodEnd"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="结束"
          />
        </el-form-item>
        <el-form-item label="期初/期末">
          <el-input-number
            v-model="form.openingBalance"
            :precision="2"
            :step="1000"
          />
          <span class="muted">→</span>
          <el-input-number
            v-model="form.closingBalance"
            :precision="2"
            :step="1000"
          />
        </el-form-item>
        <div class="line-head">
          <span class="line-head__title">银行流水</span>
          <el-button
            link
            @click="addLine"
          >
            添加行
          </el-button>
        </div>
        <el-table
          :data="form.lines"
          class="table-list"
        >
          <el-table-column
            label="日期"
            width="140"
          >
            <template #default="{ row }">
              <el-date-picker
                v-model="row.txnDate"
                type="date"
                value-format="YYYY-MM-DD"
              />
            </template>
          </el-table-column>
          <el-table-column
            label="方向"
            width="100"
          >
            <template #default="{ row }">
              <el-select v-model="row.direction">
                <el-option
                  label="收入"
                  value="IN"
                />
                <el-option
                  label="支出"
                  value="OUT"
                />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column
            label="金额"
            width="150"
          >
            <template #default="{ row }">
              <el-input-number
                v-model="row.amount"
                :min="0.01"
                :precision="2"
              />
            </template>
          </el-table-column>
          <el-table-column
            label="流水号/摘要"
            min-width="150"
          >
            <template #default="{ row }">
              <el-input
                v-model="row.reference"
                maxlength="128"
              />
            </template>
          </el-table-column>
          <el-table-column
            label="对方户名"
            min-width="140"
          >
            <template #default="{ row }">
              <el-input
                v-model="row.counterparty"
                maxlength="128"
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
      </el-form>
      <el-alert
        v-if="saveError"
        type="error"
        :title="saveError"
        :closable="false"
        show-icon
      />
      <template #footer>
        <el-button @click="createVisible = false">
          取消
        </el-button>
        <el-button
          type="primary"
          :loading="saving"
          @click="submit"
        >
          保存
        </el-button>
      </template>
    </el-dialog>

    <el-drawer
      v-model="detailVisible"
      title="银行对账详情"
      size="860px"
    >
      <div v-loading="detailLoading">
        <template v-if="detail">
          <el-descriptions
            :column="3"
            border
          >
            <el-descriptions-item label="对账单">
              {{ detail.statementNo }}
            </el-descriptions-item>
            <el-descriptions-item label="账户">
              {{ detail.accountName }}
            </el-descriptions-item>
            <el-descriptions-item label="状态">
              {{ statusLabel(detail.status) }}
            </el-descriptions-item>
            <el-descriptions-item label="期间">
              {{ detail.periodStart }} ~ {{ detail.periodEnd }}
            </el-descriptions-item>
            <el-descriptions-item label="期初/期末">
              {{ formatAmount(detail.openingBalance) }} / {{ formatAmount(detail.closingBalance) }}
            </el-descriptions-item>
            <el-descriptions-item label="余额差">
              {{ formatAmount(detail.balanceDifference) }}
            </el-descriptions-item>
            <el-descriptions-item label="已匹配（收/付）">
              {{ formatAmount(detail.matchedIn) }} / {{ formatAmount(detail.matchedOut) }}
            </el-descriptions-item>
            <el-descriptions-item label="未达（收/付）">
              {{ formatAmount(detail.unmatchedIn) }} / {{ formatAmount(detail.unmatchedOut) }}
            </el-descriptions-item>
          </el-descriptions>
          <h3 class="detail-title">
            银行流水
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
              prop="txnDate"
              label="日期"
              width="110"
            />
            <el-table-column
              label="方向"
              width="70"
            >
              <template #default="{ row }">
                {{ row.direction === 'IN' ? '收入' : '支出' }}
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
              prop="reference"
              label="流水号/摘要"
              min-width="140"
            />
            <el-table-column
              prop="counterparty"
              label="对方户名"
              min-width="120"
            />
            <el-table-column
              label="匹配"
              width="160"
            >
              <template #default="{ row }">
                <span v-if="row.matchedType">{{ row.matchedType }} #{{ row.matchedId }}</span>
                <span v-else>未匹配</span>
              </template>
            </el-table-column>
            <el-table-column
              label="操作"
              width="150"
              align="right"
            >
              <template #default="{ row }">
                <el-button
                  v-if="row.status === 'UNMATCHED' && detail.status === 'OPEN'"
                  link
                  type="primary"
                  @click="matchLine(row.id, row.direction)"
                >
                  匹配
                </el-button>
                <el-button
                  v-if="row.status === 'MATCHED' && detail.status === 'OPEN'"
                  link
                  @click="unmatch(row.id)"
                >
                  取消匹配
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </template>
      </div>
    </el-drawer>
  </div>
</template>
