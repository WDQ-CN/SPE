import { expect, test } from '@playwright/test'

import { loginAsAdmin, menuItem, watchConsole } from './support'

/** ERP 首版入口：菜单、路由与各页首个真实数据请求（docs/erp/51 §3.1）。 */
test('ERP 入口可进入且无控制台错误', async ({ page }) => {
  const consoleIssues = watchConsole(page)
  await loginAsAdmin(page)

  const pages = [
    ['主数据', '主数据'],
    ['寻源', '寻源'],
    ['库存', '库存存量'],
    ['销售订单', '销售订单'],
    ['采购订单', '采购订单'],
    ['生产工单', '生产工单'],
    ['质量管理', '质量管理'],
    ['资产项目', '资产与项目'],
    ['财务', '财务'],
    ['治理与集成', '治理与集成'],
    ['报表中心', '报表中心'],
  ] as const

  for (const [menu, title] of pages) {
    await menuItem(page, menu).click()
    await expect(page.locator('h1', { hasText: title })).toBeVisible()
  }

  // 主数据五个切换项都要真实渲染
  await menuItem(page, '主数据').click()
  await expect(page.getByRole('radio', { name: '公司' })).toBeVisible()
  await expect(page.getByRole('radio', { name: '工厂' })).toBeVisible()
  await expect(page.getByRole('radio', { name: '仓库' })).toBeVisible()
  await expect(page.getByRole('radio', { name: '物料' })).toBeVisible()
  await expect(page.getByRole('radio', { name: '客户' })).toBeVisible()

  // 寻源页必须真实请求 RFQ 列表并渲染新建入口
  await menuItem(page, '寻源').click()
  await expect(page.getByRole('button', { name: '新建 RFQ' })).toBeVisible()
  await page.getByRole('tab', { name: '竞价' }).click()
  await expect(page.getByRole('button', { name: '新建竞价' })).toBeVisible()
  await page.getByRole('tab', { name: '合同 / 框架协议' }).click()
  await expect(page.getByRole('button', { name: '新建合同' })).toBeVisible()
  await page.getByRole('tab', { name: '供应商价格库' }).click()
  await expect(page.getByRole('button', { name: '维护价格' })).toBeVisible()

  // 库存作业是 /inventory 下的隐藏入口：从存量页按钮进入，验证路由与前缀权限继承
  await menuItem(page, '库存').click()
  await page.getByRole('button', { name: '库存作业' }).click()
  await expect(page.locator('h1', { hasText: '库存作业' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '调拨' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '盘点' })).toBeVisible()

  // 采购执行同样挂在采购订单之下：验收收货/发票/付款三个页签
  // 资产与项目三个页签
  await menuItem(page, '资产项目').click()
  await expect(page.getByRole('tab', { name: '固定资产' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '项目', exact: true })).toBeVisible()
  await expect(page.getByRole('tab', { name: '工时' })).toBeVisible()
  await page.getByRole('tab', { name: '固定资产' }).click()
  await expect(page.getByRole('button', { name: '新建资产' })).toBeVisible()
  await page.getByRole('tab', { name: '项目', exact: true }).click()
  await expect(page.getByRole('button', { name: '新建项目' })).toBeVisible()
  await page.getByRole('tab', { name: '工时' }).click()
  await expect(page.getByRole('button', { name: '新建工时单' })).toBeVisible()

  // 财务七个页签
  await menuItem(page, '财务').click()
  await expect(page.getByRole('tab', { name: '会计凭证' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '财务报表' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '预算' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '费用报销' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '银行对账' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '期间关账' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '会计科目' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '科目映射' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '税码' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '价格表' })).toBeVisible()
  await page.getByRole('tab', { name: '会计凭证' }).click()
  await expect(page.getByRole('button', { name: '新建凭证' })).toBeVisible()
  await page.getByRole('tab', { name: '预算' }).click()
  await expect(page.getByRole('button', { name: '新建预算' })).toBeVisible()
  await page.getByRole('tab', { name: '费用报销' }).click()
  await expect(page.getByRole('button', { name: '新建报销' })).toBeVisible()
  await page.getByRole('tab', { name: '银行对账' }).click()
  await expect(page.getByRole('button', { name: '导入对账单' })).toBeVisible()
  await page.getByRole('tab', { name: '财务报表' }).click()
  await expect(page.getByRole('heading', { name: '资产负债表' })).toBeVisible()
  await expect(page.getByRole('heading', { name: '利润表' })).toBeVisible()
  await expect(page.getByRole('button', { name: '导出 Excel' }).first()).toBeVisible()
  await page.getByRole('tab', { name: '期间关账' }).click()
  await expect(page.getByText('关账后该月禁止过账')).toBeVisible()
  await page.getByRole('tab', { name: '会计科目' }).click()
  await expect(page.getByRole('button', { name: '新建科目' })).toBeVisible()
  await page.getByRole('tab', { name: '科目映射' }).click()
  await expect(page.getByRole('button', { name: '新建映射' })).toBeVisible()
  await page.getByRole('tab', { name: '税码' }).click()
  await expect(page.getByRole('button', { name: '新建税码' })).toBeVisible()
  await page.getByRole('tab', { name: '价格表' }).click()
  await expect(page.getByRole('button', { name: '新建价格表' })).toBeVisible()

  // 治理与集成三个页签
  await menuItem(page, '治理与集成').click()
  await expect(page.getByRole('tab', { name: '工作流' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '集成' })).toBeVisible()
  await expect(page.getByRole('tab', { name: 'SoD 治理' })).toBeVisible()
  await page.getByRole('tab', { name: '工作流' }).click()
  await expect(page.getByRole('button', { name: '新建定义' })).toBeVisible()
  await page.getByRole('tab', { name: '集成' }).click()
  await expect(page.getByRole('button', { name: '新建订阅' })).toBeVisible()
  await page.getByRole('tab', { name: 'SoD 治理' }).click()
  await expect(page.getByRole('button', { name: '新建规则' })).toBeVisible()

  // 质量管理新增检验计划、供应商证书与 CoA/CoC 页签
  await menuItem(page, '质量管理').click()
  await expect(page.getByRole('tab', { name: '检验计划' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '供应商证书' })).toBeVisible()
  await expect(page.getByRole('tab', { name: 'CoA/CoC' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '供应商审核' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '质量成本' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '召回' })).toBeVisible()
  await page.getByRole('tab', { name: '检验计划' }).click()
  await expect(page.getByRole('button', { name: '新建检验计划' })).toBeVisible()
  await page.getByRole('tab', { name: '供应商证书' }).click()
  await expect(page.getByRole('button', { name: '登记证书' })).toBeVisible()
  await page.getByRole('tab', { name: 'CoA/CoC' }).click()
  await expect(page.getByRole('button', { name: '签发文件' })).toBeVisible()

  // 生产工单下的隐藏 BOM 维护入口
  await menuItem(page, '生产工单').click()
  await page.getByRole('button', { name: 'BOM 维护' }).click()
  await expect(page.locator('h1', { hasText: 'BOM 维护' })).toBeVisible()
  await expect(page.getByRole('button', { name: '新建 BOM' })).toBeVisible()

  // 生产工单下的隐藏 MRP 计划入口
  await menuItem(page, '生产工单').click()
  await page.getByRole('button', { name: 'MRP 计划' }).click()
  await expect(page.locator('h1', { hasText: 'MRP 计划' })).toBeVisible()
  await expect(page.getByRole('button', { name: '运行 MRP' })).toBeVisible()

  // 生产工单下的隐藏工作中心/工艺路线入口
  await menuItem(page, '生产工单').click()
  await page.getByRole('button', { name: '工艺路线' }).click()
  await expect(page.locator('h1', { hasText: '工作中心与工艺路线' })).toBeVisible()
  await expect(page.getByRole('button', { name: '新建工作中心' })).toBeVisible()
  await page.getByRole('tab', { name: '工艺路线' }).click()
  await expect(page.getByRole('button', { name: '新建工艺路线' })).toBeVisible()

  await menuItem(page, '采购订单').click()
  await page.getByRole('button', { name: '采购执行' }).click()
  await expect(page.locator('h1', { hasText: '采购执行' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '请购' })).toBeVisible()
  await page.getByRole('tab', { name: '请购' }).click()
  await expect(page.getByRole('button', { name: '新建请购' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '收货' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '供应商发票' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '付款' })).toBeVisible()

  // 销售执行挂在销售订单之下：验收报价/发货/发票/收款/退货五个页签
  await menuItem(page, '销售订单').click()
  await page.getByRole('button', { name: '销售执行' }).click()
  await expect(page.locator('h1', { hasText: '销售执行' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '报价', exact: true })).toBeVisible()
  await expect(page.getByRole('tab', { name: '发货' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '销售发票' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '收款' })).toBeVisible()
  await expect(page.getByRole('tab', { name: '退货' })).toBeVisible()

  // 报表目录由种子数据提供：证明页面确实取到了后端数据，而不只是渲染标题
  await menuItem(page, '报表中心').click()
  // 运行历史里也可能出现同码报表（例如手工跑过 INVENTORY_STOCK），这里锁定目录表
  await expect(
    page.locator('.el-table').filter({ hasText: 'INVENTORY_STOCK' }).first(),
  ).toBeVisible()

  expect(consoleIssues.csp, '不允许出现 CSP 违规').toEqual([])
  expect(consoleIssues.all, 'ERP 页面不允许出现控制台错误或非预期 4xx/5xx').toEqual([])
})
