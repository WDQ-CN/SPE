<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'

import {
  checkSod,
  createSodRule,
  listSodRules,
  pageSodExceptions,
  requestSodException,
  reviewSodException,
  type SodConflict,
  type SodExceptionRow,
  type SodRuleRow,
} from '@/features/erp/api'
import { listUserOptions } from '@/features/user/api'
import {
  SOD_EXCEPTION_STATUS_LABEL,
  SOD_RULE_STATUS_LABEL,
  labelOf,
  statusTone,
} from '@/features/erp/format'
import { usePagedList } from '@/shared/composables/usePagedList'
import { useSubmit } from '@/shared/composables/useSubmit'
import type { UserOption } from '@/shared/types/dto'

const rules = ref<SodRuleRow[]>([])
const users = ref<UserOption[]>([])
const userNames = ref(new Map<number, string>())

const exceptions = usePagedList<SodExceptionRow>((page, size) =>
  pageSodExceptions(page, size),
)

onMounted(async () => {
  const [ruleList, userList] = await Promise.all([
    listSodRules().catch(() => []),
    listUserOptions().catch(() => []),
  ])
  rules.value = ruleList
  users.value = userList
  userNames.value = new Map(userList.map((user) => [user.id, user.name]))
  await exceptions.load(1)
})

function userName(id: number): string {
  return userNames.value.get(id) ?? `#${id}`
}

function ruleName(id: number): string {
  const rule = rules.value.find((item) => item.id === id)
  return rule ? `${rule.code} · ${rule.description}` : `#${id}`
}

// ---- 规则 ----

const ruleVisible = ref(false)
const ruleForm = reactive({ code: '', roleA: '', roleB: '', description: '' })
const { submitting: ruleSaving, errorMessage: ruleError, run: runRule, clearError: clearRuleError } =
  useSubmit()

function openRule(): void {
  ruleForm.code = ''
  ruleForm.roleA = ''
  ruleForm.roleB = ''
  ruleForm.description = ''
  clearRuleError()
  ruleVisible.value = true
}

async function submitRule(): Promise<void> {
  if (!ruleForm.code.trim() || !ruleForm.roleA.trim() || !ruleForm.roleB.trim()) {
    ElMessage.warning('请填写规则编码与两个角色')
    return
  }
  if (!ruleForm.description.trim()) {
    ElMessage.warning('请填写规则说明')
    return
  }
  const ok = await runRule(async () => {
    await createSodRule({
      code: ruleForm.code.trim(),
      roleA: ruleForm.roleA.trim().toUpperCase(),
      roleB: ruleForm.roleB.trim().toUpperCase(),
      description: ruleForm.description.trim(),
    })
    rules.value = await listSodRules()
  })
  if (ok) {
    ruleVisible.value = false
    ElMessage.success('SoD 规则已创建')
  }
}

// ---- 例外 ----

const exceptionVisible = ref(false)
const exceptionForm = reactive<{
  userId: number | undefined
  ruleId: number | undefined
  reason: string
  validFrom: string
  validTo: string
}>({
  userId: undefined,
  ruleId: undefined,
  reason: '',
  validFrom: new Date().toISOString().slice(0, 10),
  validTo: '',
})

const {
  submitting: exceptionSaving,
  errorMessage: exceptionError,
  run: runException,
  clearError: clearExceptionError,
} = useSubmit()

function openException(): void {
  exceptionForm.userId = undefined
  exceptionForm.ruleId = rules.value[0]?.id
  exceptionForm.reason = ''
  exceptionForm.validFrom = new Date().toISOString().slice(0, 10)
  exceptionForm.validTo = ''
  clearExceptionError()
  exceptionVisible.value = true
}

async function submitException(): Promise<void> {
  if (!exceptionForm.userId || !exceptionForm.ruleId) {
    ElMessage.warning('请选择用户与规则')
    return
  }
  if (!exceptionForm.reason.trim() || !exceptionForm.validFrom || !exceptionForm.validTo) {
    ElMessage.warning('请填写原因与有效期')
    return
  }
  const ok = await runException(async () => {
    await requestSodException({
      userId: exceptionForm.userId as number,
      ruleId: exceptionForm.ruleId as number,
      reason: exceptionForm.reason.trim(),
      validFrom: exceptionForm.validFrom,
      validTo: exceptionForm.validTo,
    })
  })
  if (ok) {
    exceptionVisible.value = false
    ElMessage.success('SoD 例外已提交')
    await exceptions.load(1)
  }
}

async function review(row: SodExceptionRow, approve: boolean): Promise<void> {
  try {
    await reviewSodException(row.id, approve)
    ElMessage.success(approve ? '例外已批准' : '例外已驳回')
    await exceptions.load()
  } catch {
    // http 拦截器已提示
  }
}

// ---- 冲突检查 ----

const checkVisible = ref(false)
const checkRoles = ref('')
const checkUserId = ref<number | undefined>(undefined)
const checkDate = ref('')
const checkLoading = ref(false)
const conflicts = ref<SodConflict[]>([])

function openCheck(): void {
  checkRoles.value = ''
  checkUserId.value = undefined
  checkDate.value = ''
  conflicts.value = []
  checkVisible.value = true
}

async function runCheck(): Promise<void> {
  const roles = checkRoles.value
    .split(',')
    .map((item) => item.trim().toUpperCase())
    .filter(Boolean)
  if (roles.length === 0) {
    ElMessage.warning('请输入至少一个角色')
    return
  }
  checkLoading.value = true
  try {
    conflicts.value = await checkSod({
      roles,
      userId: checkUserId.value ?? null,
      date: checkDate.value || null,
    })
  } catch {
    conflicts.value = []
  } finally {
    checkLoading.value = false
  }
}
</script>

<template>
  <div>
    <div class="grid-two">
      <section>
        <div class="list-toolbar">
          <span class="list-toolbar__note">SoD 冲突规则</span>
          <el-button
            class="toolbar-create"
            @click="openCheck"
          >
            角色冲突检查
          </el-button>
          <el-button
            type="primary"
            @click="openRule"
          >
            新建规则
          </el-button>
        </div>
        <el-table
          :data="rules"
          class="table-list"
        >
          <el-table-column
            prop="code"
            label="编码"
            min-width="150"
          />
          <el-table-column
            prop="roleA"
            label="角色 A"
            width="110"
          />
          <el-table-column
            prop="roleB"
            label="角色 B"
            width="110"
          />
          <el-table-column
            prop="description"
            label="说明"
            min-width="200"
          />
          <el-table-column
            label="状态"
            width="90"
          >
            <template #default="{ row }">
              {{ labelOf(SOD_RULE_STATUS_LABEL, row.status) }}
            </template>
          </el-table-column>
        </el-table>
      </section>

      <section>
        <div class="list-toolbar">
          <span class="list-toolbar__note">限时例外</span>
          <el-button
            class="toolbar-create"
            type="primary"
            @click="openException"
          >
            申请例外
          </el-button>
        </div>
        <el-table
          v-loading="exceptions.loading.value"
          :data="exceptions.rows.value"
          class="table-list"
        >
          <el-table-column
            label="用户"
            min-width="120"
          >
            <template #default="{ row }">
              {{ userName(row.userId) }}
            </template>
          </el-table-column>
          <el-table-column
            label="规则"
            min-width="200"
          >
            <template #default="{ row }">
              {{ ruleName(row.ruleId) }}
            </template>
          </el-table-column>
          <el-table-column
            label="有效期"
            min-width="190"
          >
            <template #default="{ row }">
              {{ row.validFrom }} ~ {{ row.validTo }}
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
                {{ labelOf(SOD_EXCEPTION_STATUS_LABEL, row.status) }}
              </span>
            </template>
          </el-table-column>
          <el-table-column
            label="操作"
            width="130"
            align="right"
          >
            <template #default="{ row }">
              <template v-if="row.status === 'PENDING'">
                <el-button
                  link
                  @click="review(row as SodExceptionRow, true)"
                >
                  批准
                </el-button>
                <el-button
                  link
                  @click="review(row as SodExceptionRow, false)"
                >
                  驳回
                </el-button>
              </template>
            </template>
          </el-table-column>
        </el-table>
        <ListPagination
          :page="exceptions.page.value"
          :size="exceptions.size.value"
          :total="exceptions.total.value"
          class="list-pager"
          @update:page="(value: number) => (exceptions.page.value = value)"
          @update:size="(value: number) => (exceptions.size.value = value)"
          @change="(target: number) => void exceptions.load(target)"
          @size-change="() => void exceptions.load(1)"
        />
      </section>
    </div>
  </div>

  <el-dialog
    v-model="ruleVisible"
    title="新建 SoD 规则"
    width="500px"
  >
    <el-alert
      v-if="ruleError"
      class="page-alert"
      type="error"
      :title="ruleError"
      :closable="false"
      show-icon
    />
    <el-form label-width="84px">
      <el-form-item label="编码">
        <el-input v-model="ruleForm.code" />
      </el-form-item>
      <el-form-item label="角色 A">
        <el-input v-model="ruleForm.roleA" />
      </el-form-item>
      <el-form-item label="角色 B">
        <el-input v-model="ruleForm.roleB" />
      </el-form-item>
      <el-form-item label="说明">
        <el-input
          v-model="ruleForm.description"
          type="textarea"
          :rows="2"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="ruleVisible = false">
        取消
      </el-button>
      <el-button
        type="primary"
        :loading="ruleSaving"
        @click="submitRule"
      >
        创建
      </el-button>
    </template>
  </el-dialog>

  <el-dialog
    v-model="exceptionVisible"
    title="申请 SoD 例外"
    width="520px"
  >
    <el-alert
      v-if="exceptionError"
      class="page-alert"
      type="error"
      :title="exceptionError"
      :closable="false"
      show-icon
    />
    <el-form label-width="84px">
      <el-form-item label="用户">
        <el-select
          v-model="exceptionForm.userId"
          placeholder="选择用户"
          filterable
        >
          <el-option
            v-for="user in users"
            :key="user.id"
            :label="`${user.name} · ${user.role}`"
            :value="user.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="规则">
        <el-select
          v-model="exceptionForm.ruleId"
          placeholder="选择规则"
        >
          <el-option
            v-for="rule in rules"
            :key="rule.id"
            :label="`${rule.code} · ${rule.description}`"
            :value="rule.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="原因">
        <el-input
          v-model="exceptionForm.reason"
          type="textarea"
          :rows="2"
          maxlength="500"
        />
      </el-form-item>
      <el-form-item label="生效日">
        <el-date-picker
          v-model="exceptionForm.validFrom"
          type="date"
          value-format="YYYY-MM-DD"
          class="line-number"
        />
      </el-form-item>
      <el-form-item label="失效日">
        <el-date-picker
          v-model="exceptionForm.validTo"
          type="date"
          value-format="YYYY-MM-DD"
          class="line-number"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="exceptionVisible = false">
        取消
      </el-button>
      <el-button
        type="primary"
        :loading="exceptionSaving"
        @click="submitException"
      >
        提交
      </el-button>
    </template>
  </el-dialog>

  <el-dialog
    v-model="checkVisible"
    title="SoD 角色冲突检查"
    width="520px"
  >
    <el-form label-width="84px">
      <el-form-item label="角色">
        <el-input
          v-model="checkRoles"
          placeholder="逗号分隔，如 ADMIN,MANAGER"
        />
      </el-form-item>
      <el-form-item label="用户">
        <el-select
          v-model="checkUserId"
          placeholder="可空"
          clearable
          filterable
        >
          <el-option
            v-for="user in users"
            :key="user.id"
            :label="user.name"
            :value="user.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="日期">
        <el-date-picker
          v-model="checkDate"
          type="date"
          value-format="YYYY-MM-DD"
          placeholder="可空"
          class="line-number"
        />
      </el-form-item>
    </el-form>
    <el-button
      type="primary"
      :loading="checkLoading"
      @click="runCheck"
    >
      检查
    </el-button>
    <el-table
      :data="conflicts"
      class="table-list check-table"
      empty-text="无冲突"
    >
      <el-table-column
        prop="code"
        label="规则"
        width="140"
      />
      <el-table-column
        prop="description"
        label="说明"
        min-width="200"
      />
      <el-table-column
        label="已豁免"
        width="90"
      >
        <template #default="{ row }">
          {{ row.excepted ? '是' : '否' }}
        </template>
      </el-table-column>
    </el-table>
  </el-dialog>
</template>

<style scoped>
.grid-two {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 28px;
}

.line-number {
  width: 100%;
}

.toolbar-create {
  margin-left: auto;
}

.check-table {
  margin-top: 16px;
}
</style>
