<script setup lang="ts">
import { onMounted, ref } from 'vue'

import { listCompanies, type CompanyOption } from '@/features/erp/api'
import AccountMappingPanel from '@/features/erp/components/AccountMappingPanel.vue'
import BankReconciliationPanel from '@/features/erp/components/BankReconciliationPanel.vue'
import BudgetPanel from '@/features/erp/components/BudgetPanel.vue'
import ExpenseClaimPanel from '@/features/erp/components/ExpenseClaimPanel.vue'
import FinanceReportPanel from '@/features/erp/components/FinanceReportPanel.vue'
import FinancePeriodPanel from '@/features/erp/components/FinancePeriodPanel.vue'
import GlAccountPanel from '@/features/erp/components/GlAccountPanel.vue'
import JournalPanel from '@/features/erp/components/JournalPanel.vue'
import PriceListPanel from '@/features/erp/components/PriceListPanel.vue'
import TaxCodePanel from '@/features/erp/components/TaxCodePanel.vue'
import CurrencyRatePanel from '@/features/erp/components/CurrencyRatePanel.vue'

const companies = ref<CompanyOption[]>([])
const loading = ref(false)
const ready = ref(false)
const error = ref('')

async function loadOptions(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    companies.value = await listCompanies()
    ready.value = true
  } catch (caught) {
    error.value = caught instanceof Error ? caught.message : '主数据加载失败'
  } finally {
    loading.value = false
  }
}

onMounted(() => void loadOptions())
</script>

<template>
  <PageHeader
    eyebrow="ERP / FINANCE"
    title="财务"
    description="会计凭证与手工凭证、试算平衡、AP/AR/资产/库存/银行对账、预算与费用报销、期间关账、会计科目、税码、汇率"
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
      @click="loadOptions"
    >
      重试
    </el-button>
  </el-alert>

  <div
    v-if="loading"
    v-loading="loading"
    class="options-loading"
  />

  <el-tabs
    v-else-if="ready"
    class="finance-tabs"
  >
    <el-tab-pane
      label="会计凭证"
      lazy
    >
      <JournalPanel :companies="companies" />
    </el-tab-pane>
    <el-tab-pane
      label="财务报表"
      lazy
    >
      <FinanceReportPanel :companies="companies" />
    </el-tab-pane>
    <el-tab-pane
      label="预算"
      lazy
    >
      <BudgetPanel :companies="companies" />
    </el-tab-pane>
    <el-tab-pane
      label="费用报销"
      lazy
    >
      <ExpenseClaimPanel :companies="companies" />
    </el-tab-pane>
    <el-tab-pane
      label="银行对账"
      lazy
    >
      <BankReconciliationPanel :companies="companies" />
    </el-tab-pane>
    <el-tab-pane
      label="期间关账"
      lazy
    >
      <FinancePeriodPanel :companies="companies" />
    </el-tab-pane>
    <el-tab-pane
      label="会计科目"
      lazy
    >
      <GlAccountPanel :companies="companies" />
    </el-tab-pane>
    <el-tab-pane
      label="科目映射"
      lazy
    >
      <AccountMappingPanel :companies="companies" />
    </el-tab-pane>
    <el-tab-pane
      label="税码"
      lazy
    >
      <TaxCodePanel />
    </el-tab-pane>
    <el-tab-pane
      label="汇率"
      lazy
    >
      <CurrencyRatePanel :companies="companies" />
    </el-tab-pane>
    <el-tab-pane
      label="价格表"
      lazy
    >
      <PriceListPanel />
    </el-tab-pane>
  </el-tabs>
</template>

<style scoped>
.options-loading {
  min-height: 220px;
}

.finance-tabs :deep(.el-tabs__header) {
  margin-bottom: 16px;
}
</style>
