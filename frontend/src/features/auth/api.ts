import { http } from '@/app/http'
import type { Department, Role } from '@/shared/types/enums'

/** 登录入参（后端 `LoginRequest`）：账号 ≤50，口令只做非空——长度规则由后端 `PasswordPolicy` 判定 */
export interface LoginPayload {
  username: string
  password: string
}

/**
 * 登录响应（后端 `AuthController.LoginResponse`）。
 *
 * <p>`department` 可能为 null（`sys_user.department` 允许为空），前端据此按「未知部门」展示。
 */
export interface LoginResult {
  token: string | null
  name: string
  roles: Role[]
  department: Department | null
  mfaRequired: boolean
  challengeToken: string | null
  challengeExpiresAt: string | null
}

export function login(payload: LoginPayload): Promise<LoginResult> {
  return http.post<LoginResult>('/auth/login', payload)
}

export function verifyMfa(challengeToken: string, code: string): Promise<LoginResult> {
  return http.post<LoginResult>('/auth/mfa/verify', { challengeToken, code })
}

export interface MfaSetup {
  secret: string
  otpauthUri: string
}

export function getMfaStatus(): Promise<{ enabled: boolean }> {
  return http.get<{ enabled: boolean }>('/auth/mfa/status')
}

export function setupMfa(): Promise<MfaSetup> {
  return http.post<MfaSetup>('/auth/mfa/setup')
}

export function enableMfa(code: string): Promise<void> {
  return http.post<void>('/auth/mfa/enable', { code })
}

export function disableMfa(password: string, code: string): Promise<void> {
  return http.post<void>('/auth/mfa/disable', { password, code })
}
