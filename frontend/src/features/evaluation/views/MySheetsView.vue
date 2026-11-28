<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'

import { useAuthStore } from '@/features/auth/store'
import { listMySheets } from '@/features/evaluation/api'
import { mySheetsEmptyHint } from '@/features/evaluation/sheet-status'
import { useAsyncData } from '@/shared/composables/useAsyncData'
import { SHEET_STATUS_LABEL } from '@/shared/labels'
import type { MySheetView } from '@/shared/types/dto'

/**
 * 我的待办（01 E1 / 13 §E13）。
 *
 * <p>列表由后端按 `assignee_id = 我` 过滤（前端不做也不该做可见性判断）——前端只负责展示与跳转。
 *
 * <p>后端一次返回全部待办（按截止日期升序）；长期使用后单人的待办可达上千张，直接整表渲染既慢、
 * 又让新任务沉在列表末尾（03 §38 的“不假设全库状态”同族问题）。这里做客户端关键字过滤 + 分页：
 * 关键字命中任务名/供应商/维度，分页只渲染当前页，既保留“全部可查”也不牺牲首屏。
 */
const auth = useAuthStore()
const router = useRouter()
const keyword = ref('')
const currentPage = ref(1)
const pageSize = 20

const emptyHint = computed(() => mySheetsEmptyHint(auth.roles))
const {
  data: rows,
  loading,
  error,
  run: load,
} = useAsyncData(listMySheets, [] as MySheetView[])

const filteredRows = computed(() => {
  const needle = keyword.value.trim().toLowerCase()
  if (!needle) {
    return rows.value
  }
  return rows.value.filter((row) =>
    [row.taskName, row.supplierName, row.supplierCode, row.dimensionName]
      .filter(Boolean)
      .some((text) => String(text).toLowerCase().includes(needle)),
  )
})

const pageRows = computed(() => {
  const start = (currentPage.value - 1) * pageSize
  return filteredRows.value.slice(start, start + pageSize)
})

// 数据刷新或关键字变化后，旧页码可能已越界；回到第一页比显示空白更符合预期
watch([keyword, rows], () => {
  currentPage.value = 1
})

onMounted(load)
</script>

<template>
  <PageHeader
    eyebrow="MY TODO / SHEETS"
    title="我的待办"
    :description="`指派给我的评分单 · 共 ${rows.length} 张`"
  >
    <template #actions>
      <el-button
        link
        @click="load"
      >
        刷新
      </el-button>
    </template>
  </PageHeader>

  <SectionCard title="待办清单">
    <el-alert
      v-if="error"
      type="error"
      :title="error"
      :closable="false"
      show-icon
    />
    <el-empty
      v-else-if="!loading && rows.length === 0"
      :description="emptyHint"
    />
    <template v-else>
      <div class="todo-toolbar">
        <el-input
          v-model="keyword"
          placeholder="搜索任务、供应商或维度"
          clearable
          class="todo-search"
        />
        <span class="todo-count">显示 {{ pageRows.length }} / {{ filteredRows.length }} 张</span>
      </div>
      <el-empty
        v-if="!loading && filteredRows.length === 0"
        description="没有匹配的评分单，换个关键字试试"
      />
      <el-table
        v-else
        v-loading="loading"
        :data="pageRows"
        class="table-list"
      >
        <el-table-column
          prop="taskName"
          label="评估任务"
          min-width="200"
        >
          <template #default="{ row }">
            <span class="sheet-task">{{ row.taskName }}</span>
          </template>
        </el-table-column>
        <el-table-column
          label="供应商"
          min-width="170"
        >
          <template #default="{ row }">
            <span>{{ row.supplierName }}</span>
            <span class="mono sheet-supplier-code">{{ row.supplierCode }}</span>
          </template>
        </el-table-column>
        <el-table-column
          prop="dimensionName"
          label="评估维度"
          width="120"
        />
        <el-table-column
          label="截止日期"
          width="130"
        >
          <template #default="{ row }">
            <span class="mono">{{ row.deadline }}</span>
          </template>
        </el-table-column>
        <el-table-column
          label="状态"
          width="100"
        >
          <template #default="{ row }">
            <span
              class="status-mark"
              :class="row.status === 'SUBMITTED' ? 'is-success' : 'is-warning'"
            >
              {{ SHEET_STATUS_LABEL[row.status as keyof typeof SHEET_STATUS_LABEL] }}
            </span>
          </template>
        </el-table-column>
        <el-table-column
          label="操作"
          width="160"
          align="right"
        >
          <template #default="{ row }">
            <el-button
              link
              @click="router.push({ name: 'sheet-scoring', params: { id: row.sheetId } })"
            >
              去打分
            </el-button>
            <el-button
              link
              @click="router.push({ name: 'report', params: { id: row.taskSupplierId } })"
            >
              报告
            </el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination
        v-if="filteredRows.length > pageSize"
        v-model:current-page="currentPage"
        :page-size="pageSize"
        :total="filteredRows.length"
        layout="prev, pager, next, total"
        class="todo-pagination"
      />
    </template>
  </SectionCard>
</template>

<style scoped>
.todo-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}
.todo-search {
  max-width: 320px;
}
.todo-count {
  color: var(--muted);
  font-size: 12px;
}
.todo-pagination {
  justify-content: flex-end;
  margin-top: 12px;
}
.sheet-task {
  color: var(--ink);
  font-weight: 500;
}
.sheet-supplier-code {
  display: block;
  margin-top: 1px;
  font-size: 11px;
  line-height: 13px;
}
</style>
