export class ApiError extends Error {
  constructor(readonly status: number, message: string) {
    super(message)
  }
}

const base = '/api/v1'

export async function api<T>(path: string, method = 'GET', body?: unknown, key?: string): Promise<T> {
  const headers = new Headers({ Accept: 'application/json' })
  if (method !== 'GET') {
    const response = await fetch(base + '/auth/csrf', { cache: 'no-store', signal: AbortSignal.timeout(10000) })
    if (!response.ok) throw new ApiError(response.status, 'Could not start a secure request.')
    const csrf: { headerName: string; token: string } = await response.json()
    headers.set(csrf.headerName, csrf.token)
  }
  if (body !== undefined) headers.set('Content-Type', 'application/json')
  if (key) headers.set('Idempotency-Key', key)
  const response = await fetch(base + path, {
    method, headers, cache: 'no-store', signal: AbortSignal.timeout(15000),
    body: body === undefined ? undefined : JSON.stringify(body),
  })
  if (!response.ok) {
    const problem = await response.json().catch(() => null)
    throw new ApiError(response.status, problem?.detail ?? problem?.message ?? (
      response.status === 401 ? 'Please sign in and try again.' :
      response.status === 403 ? 'You do not have permission for this action.' :
      'The request could not be completed.'
    ))
  }
  return response.status === 204 || response.status === 202 ? undefined as T : response.json()
}

export type Role = 'OWNER' | 'MANAGER' | 'CASHIER'
export type Staff = { id: string; name: string; business_name: string; business_id: string; currency: string; role: Role }
export type Branch = { id: string; name: string; code: string; zone: string; active: boolean; address?: string }
export type Category = { id: string; name: string }
export type Product = { id: string; name: string; sku: string; barcode?: string; category_id?: string; price: number; art?: number; unit?: string }
export type Stock = { id: string; name: string; sku: string; quantity: number; threshold: number; low_stock: boolean }
export type Shift = {
  shift: { id: string; opening: number; opened_at: string; closed_at?: string; difference?: number; counted?: number }
  expectedCash: number
  payments: { method: Method; sales: number; refunds: number; net: number }[]
}
export type Method = 'CASH' | 'CARD' | 'UPI' | 'WALLET'
export type Sale = { id: string; receipt: number; total: number; currency: string; method: Method; business_date: string; cash_change?: number }
export type SaleDetail = { sale: Sale; lines: { id: string; name: string; sku: string; price: number; quantity: number; net: number }[] }
export type CartLine = { product: Product; quantity: number }
export type SaleInput = {
  shiftId: string
  lines: { productId: string; quantity: number; expectedPrice: number }[]
  method: Method
  tendered?: number
  customerId?: string
  discount?: { type: 'FIXED' | 'PERCENT'; value: number }
}
export type Report = { branch_id: string; business_date: string; method: Method; sales: number; refunds: number; net_sales: number; sales_count: number }

export const methods: Record<Method, string> = { CASH: 'Cash', CARD: 'Card', UPI: 'UPI', WALLET: 'Wallet' }
export const money = (value: number, currency: string) =>
  new Intl.NumberFormat(undefined, { style: 'currency', currency }).format(value)
export const cents = (value: number) => Math.round(value * 100)
export const errorText = (error: unknown) =>
  error instanceof ApiError ? error.message : 'Connection interrupted. Check that ShelfSync is reachable and try again.'
