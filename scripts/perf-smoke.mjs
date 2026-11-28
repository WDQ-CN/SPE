#!/usr/bin/env node
/**
 * API 性能冒烟（docs/erp/46 §2「性能」层的可重复基线）。
 *
 * 用法（全栈已启动）：
 *   node scripts/perf-smoke.mjs
 *   PERF_ITERATIONS=30 PERF_CONCURRENCY=8 PERF_P95_MS=500 node scripts/perf-smoke.mjs
 *   PERF_COMPANY_ID=1 node scripts/perf-smoke.mjs   # 无公司主数据时仍测财务报表
 *
 * 设计：
 * - 只打只读端点，不写业务数据；默认经 Nginx 18081。
 * - 先串行测 p50/p95/max，再按并发数打一轮同样总量，记录错误数与 p95。
 * - 任一请求非 200 / code != 0，或 p95 超过阈值，进程以 1 退出（可直接进 CI/阶段门）。
 * - 账号口令只从环境变量取，默认用本地演示管理员（e2e/support.ts 同口径），不落盘。
 */
const baseUrl = process.env.PERF_BASE_URL ?? 'http://localhost:18081'
const username = process.env.PERF_USERNAME ?? 'admin'
const password = process.env.PERF_PASSWORD ?? 'Admin@12345'
const iterations = positiveInt(process.env.PERF_ITERATIONS, 20)
const concurrency = positiveInt(process.env.PERF_CONCURRENCY, 8)
const p95Threshold = positiveNumber(process.env.PERF_P95_MS, 500)
const timeoutMs = positiveInt(process.env.PERF_TIMEOUT_MS, 10000)

function positiveInt(raw, fallback) {
  const value = Number(raw)
  return Number.isInteger(value) && value > 0 ? value : fallback
}

function positiveNumber(raw, fallback) {
  const value = Number(raw)
  return Number.isFinite(value) && value > 0 ? value : fallback
}

async function request(path, { token, method = 'GET', body } = {}) {
  const started = performance.now()
  const headers = { Accept: 'application/json' }
  if (token) {
    headers.Authorization = `Bearer ${token}`
  }
  if (body !== undefined) {
    headers['Content-Type'] = 'application/json'
  }
  const response = await fetch(new URL(path, baseUrl), {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
    signal: AbortSignal.timeout(timeoutMs),
  })
  const text = await response.text()
  const elapsed = performance.now() - started
  let json = null
  try {
    json = JSON.parse(text)
  } catch {
    // 非 JSON 由调用方按状态码判定
  }
  return { status: response.status, json, elapsed, text }
}

function percentile(sorted, ratio) {
  if (sorted.length === 0) {
    return 0
  }
  const index = Math.min(sorted.length - 1, Math.ceil(sorted.length * ratio) - 1)
  return sorted[Math.max(0, index)]
}

function summarize(samples) {
  const sorted = [...samples].sort((a, b) => a - b)
  return {
    count: sorted.length,
    p50: percentile(sorted, 0.5),
    p95: percentile(sorted, 0.95),
    max: sorted.at(-1) ?? 0,
  }
}

function formatMs(value) {
  return `${value.toFixed(1)}ms`
}

async function login() {
  const result = await request('/api/auth/login', {
    method: 'POST',
    body: { username, password },
  })
  if (result.status !== 200 || result.json?.code !== 0) {
    throw new Error(`登录失败：HTTP ${result.status} ${result.text.slice(0, 200)}`)
  }
  const payload = result.json.data
  if (payload?.mfaRequired) {
    throw new Error('该账号启用了 MFA，性能冒烟只支持无 MFA 的专用账号')
  }
  if (!payload?.token) {
    throw new Error('登录响应缺少 token')
  }
  return payload.token
}

async function firstCompanyId(token) {
  const result = await request('/api/masterdata/companies?page=1&size=1', { token })
  if (result.status !== 200 || result.json?.code !== 0) {
    return null
  }
  const rows = result.json.data?.list ?? []
  return rows[0]?.id ?? null
}

async function measureSafely(name, path, token) {
  try {
    const result = await request(path, { token })
    const ok = result.status === 200 && result.json?.code === 0
    return { ok, elapsed: result.elapsed, detail: ok ? '' : `HTTP ${result.status}` }
  } catch (error) {
    return { ok: false, elapsed: 0, detail: error.name ?? String(error) }
  }
}

async function sequentialMeasure(name, path, token) {
  const samples = []
  let errors = 0
  const warmup = Math.min(3, iterations)
  for (let i = 0; i < warmup; i++) {
    await measureSafely(name, path, token)
  }
  for (let i = 0; i < iterations; i++) {
    const sample = await measureSafely(name, path, token)
    if (!sample.ok) {
      errors += 1
    } else {
      samples.push(sample.elapsed)
    }
  }
  return { ...summarize(samples), errors }
}

async function concurrentMeasure(name, path, token) {
  const samples = []
  let errors = 0
  let cursor = 0
  const total = iterations
  const workers = Math.min(concurrency, total)
  async function worker() {
    while (cursor < total) {
      cursor += 1
      const sample = await measureSafely(name, path, token)
      if (!sample.ok) {
        errors += 1
      } else {
        samples.push(sample.elapsed)
      }
    }
  }
  await Promise.all(Array.from({ length: workers }, () => worker()))
  return { ...summarize(samples), errors, concurrency }
}

function row(name, result, mode) {
  return [
    name.padEnd(34),
    String(result.count).padStart(4),
    formatMs(result.p50).padStart(9),
    formatMs(result.p95).padStart(9),
    formatMs(result.max).padStart(9),
    String(result.errors).padStart(6),
    mode.padStart(6),
  ].join(' ')
}

async function main() {
  const token = await login()
  const requestedCompanyId = positiveInt(process.env.PERF_COMPANY_ID, null)
  const companyId = requestedCompanyId ?? (await firstCompanyId(token))
  const endpoints = [
    ['inventory-stock', '/api/inventory/stock?page=1&size=20'],
    ['inventory-movements', '/api/inventory/movements?page=1&size=20'],
    ['inventory-lots', '/api/inventory/lots?page=1&size=20'],
    ['procurement-orders', '/api/procurement/purchase-orders?page=1&size=20'],
    ['sales-orders', '/api/sales/orders?page=1&size=20'],
    ['finance-journals', '/api/finance/journal-entries?page=1&size=20'],
    ['report-definitions', '/api/reports'],
    ['audit-logs', '/api/audit-logs?page=1&size=20'],
    ['users', '/api/users?page=1&size=20'],
  ]
  if (companyId) {
    endpoints.push(
      ['finance-trial-balance', `/api/finance/reports/trial-balance?companyId=${companyId}`],
      ['finance-balance-sheet', `/api/finance/reports/balance-sheet?companyId=${companyId}`],
      ['finance-income-statement', `/api/finance/reports/income-statement?companyId=${companyId}`],
    )
  }

  const header = [
    'endpoint'.padEnd(34),
    '   n',
    '      p50',
    '      p95',
    '      max',
    '  errs',
    '  mode',
  ].join(' ')
  console.log(`PERF ${baseUrl} iterations=${iterations} concurrency=${concurrency} p95<=${p95Threshold}ms`)
  console.log(header)
  console.log('-'.repeat(header.length))

  const failures = []
  for (const [name, path] of endpoints) {
    const sequential = await sequentialMeasure(name, path, token)
    console.log(row(name, sequential, 'seq'))
    if (sequential.errors > 0) {
      failures.push(`${name}: ${sequential.errors}/${iterations} 请求失败`)
    }
    if (sequential.p95 > p95Threshold) {
      failures.push(`${name}: 串行 p95 ${formatMs(sequential.p95)} > ${p95Threshold}ms`)
    }

    const concurrent = await concurrentMeasure(name, path, token)
    console.log(row(name, concurrent, 'conc'))
    if (concurrent.errors > 0) {
      failures.push(`${name}: 并发 ${concurrent.errors}/${iterations} 请求失败`)
    }
    if (concurrent.p95 > p95Threshold) {
      failures.push(`${name}: 并发 p95 ${formatMs(concurrent.p95)} > ${p95Threshold}ms`)
    }
  }

  if (failures.length > 0) {
    console.error('\nPERF FAIL')
    for (const failure of failures) {
      console.error(`- ${failure}`)
    }
    process.exitCode = 1
    return
  }
  console.log('\nPERF PASS')
}

main().catch((error) => {
  console.error(`PERF ERROR ${error.stack ?? error}`)
  process.exitCode = 1
})
