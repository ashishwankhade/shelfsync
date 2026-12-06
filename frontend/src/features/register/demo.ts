import type { Branch, CartLine, Category, Product, Shift, Staff } from '../../shared/api'

export const demoStaff: Staff = { id: 'demo', business_id: 'demo', currency: 'USD', name: 'Alex Morgan', business_name: 'Greenfield Market', role: 'OWNER' }
export const demoBranch: Branch = { id: 'demo', name: 'Downtown store', code: 'DT', zone: 'UTC', active: true }
export const demoCategories: Category[] = ['Produce', 'Bakery', 'Dairy & Eggs', 'Drinks', 'Pantry', 'Household']
  .map((name, i) => ({ id: String(i), name }))
const items = [
  ['Oat Milk', '1 L carton', 4.50, 2, 24],
  ['Organic Bananas', '1 bunch', 2.80, 0, 38],
  ['Sourdough Bread', '1 loaf', 6.50, 1, 12],
  ['Free Range Eggs', '6 pack', 5.20, 2, 19],
  ['Hass Avocados', '2 pack', 4.20, 0, 25],
  ['Flat White', 'Regular', 3.80, 3, 42],
  ['Strawberry Yogurt', '150 g cup', 2.40, 2, 26],
  ['Extra Virgin Olive Oil', '500 mL bottle', 12.90, 4, 12],
  ['Organic Carrots', '500 g bunch', 3.10, 0, 8],
  ['Dark Chocolate', '100 g bar', 4.60, 4, 16],
  ['Sparkling Water', '750 mL bottle', 2.50, 3, 3],
  ['Soft Toilet Tissue', '4 rolls', 6.80, 5, 10],
] as const

export const demoProducts: Product[] = items.map(([name, unit, price, category], index) => ({
  id: String(index), name, unit, price, category_id: String(category), art: index,
  sku: `GF-${String(index + 1).padStart(3, '0')}`, barcode: `0090000000${String(index).padStart(3, '0')}`,
}))
export const demoBalances = Object.fromEntries(items.map((item, index) => [String(index), item[4]]))
export const demoCart: CartLine[] = [{ product: demoProducts[0], quantity: 1 }, { product: demoProducts[2], quantity: 1 }]
export const demoShift: Shift = {
  shift: { id: 'demo-shift', opening: 100, opened_at: new Date().toISOString() },
  expectedCash: 100, payments: [],
}
