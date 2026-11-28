import { flushPromises, mount } from '@vue/test-utils'
import ElementPlus from 'element-plus'
import { createPinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'

/**
 * 我的待办的规模保护（03 §38 的“不假设全库状态”）。
 *
 * <p>后端一次返回全部待办，长期运行后可达上千张；页面若整表渲染，首屏又慢、新任务又沉在末尾。
 * 这两个用例钉住：默认按 20 张分页、关键字能收敛到目标任务、无匹配时给出空态。
 */
const mocks = vi.hoisted(() => ({
  listMySheets: vi.fn(),
  push: vi.fn(),
  roles: ['MANAGER'] as string[],
}))

vi.mock('@/features/evaluation/api', () => ({ listMySheets: mocks.listMySheets }))
vi.mock('vue-router', () => ({ useRouter: () => ({ push: mocks.push }) }))
vi.mock('@/features/auth/store', () => ({ useAuthStore: () => ({ roles: mocks.roles }) }))

import MySheetsView from './MySheetsView.vue'

const rows = Array.from({ length: 25 }, (_, index) => ({
  sheetId: index + 1,
  taskId: index + 1,
  taskName: `任务 ${String(index + 1).padStart(2, '0')}`,
  deadline: '2026-12-31',
  taskSupplierId: index + 1,
  supplierId: index + 1,
  supplierCode: `SUP-${index + 1}`,
  supplierName: `供应商 ${index + 1}`,
  dimensionId: index + 1,
  dimensionName: '质量',
  status: 'SCORING' as const,
  version: 0,
}))

async function mountView() {
  const wrapper = mount(MySheetsView, {
    global: { plugins: [ElementPlus, createPinia()] },
  })
  await flushPromises()
  return wrapper
}

beforeEach(() => {
  mocks.listMySheets.mockResolvedValue(rows)
})

describe('MySheetsView（待办规模保护）', () => {
  it('25 张待办只渲染第一页 20 张，并给出分页', async () => {
    const wrapper = await mountView()
    expect(wrapper.findAll('.el-table__row')).toHaveLength(20)
    expect(wrapper.text()).toContain('显示 20 / 25 张')
    expect(wrapper.find('.todo-pagination').exists()).toBe(true)
  })

  it('关键字收敛到目标任务；无匹配时显示空态', async () => {
    const wrapper = await mountView()
    await wrapper.find('.todo-search input').setValue('任务 25')
    expect(wrapper.findAll('.el-table__row')).toHaveLength(1)
    expect(wrapper.findAll('.el-table__row')[0].text()).toContain('任务 25')
    expect(wrapper.text()).toContain('显示 1 / 1 张')
    expect(wrapper.find('.todo-pagination').exists()).toBe(false)

    await wrapper.find('.todo-search input').setValue('不存在的任务')
    expect(wrapper.findAll('.el-table__row')).toHaveLength(0)
    expect(wrapper.text()).toContain('没有匹配的评分单')
  })
})
