import request from './request'

import type { AuthResponse } from '@/types/api'

export interface Credentials {
  username: string
  password: string
}

/** POST /api/v1/auth/login — returns token + basic user info. */
export async function login(body: Credentials): Promise<AuthResponse> {
  const response = await request.post<AuthResponse>('/api/v1/auth/login', body)
  return response.data
}

/** POST /api/v1/auth/register — creates a USER and returns a token (register-as-login). */
export async function register(body: Credentials): Promise<AuthResponse> {
  const response = await request.post<AuthResponse>('/api/v1/auth/register', body)
  return response.data
}
