import { Box, Building2, CircleUserRound, ClipboardList, PackageOpen, ScrollText, UsersRound } from 'lucide-react'
import { Account } from '../auth/Account'
import { Activity } from './Activity'
import { Catalog } from './Catalog'
import { Operations } from './Operations'
import { Customers, Organization } from './People'
import { StockManagement } from './Stock'
import type { Workspace } from '../../shared/workflow'

export const managementRoutes = [
  { to: 'catalog', label: 'Catalog', icon: PackageOpen, role: 'OWNER', needsBranch: false },
  { to: 'stock', label: 'Inventory', icon: Box, role: 'CASHIER', needsBranch: true },
  { to: 'operations', label: 'Stock operations', icon: ClipboardList, role: 'MANAGER', needsBranch: true },
  { to: 'activity', label: 'Store activity', icon: ScrollText, role: 'MANAGER', needsBranch: true },
  { to: 'customers', label: 'Customers', icon: UsersRound, role: 'MANAGER', needsBranch: false },
  { to: 'organization', label: 'Business & staff', icon: Building2, role: 'OWNER', needsBranch: false },
  { to: 'account', label: 'Account', icon: CircleUserRound, role: 'CASHIER', needsBranch: false },
] as const
export type ManagementRoute = (typeof managementRoutes)[number]['to']
const headings: Record<ManagementRoute, string> = {
  catalog: 'Manage products, categories, and CSV imports.',
  stock: 'Review balances, record movements, and count stock.',
  operations: 'Move inventory between branches and receive supplier orders.',
  activity: 'Review shifts, best sellers, and the branch audit trail.',
  customers: 'Maintain customer profiles and review purchase history.',
  organization: 'Manage branches, staff invitations, and access.',
  account: 'Manage your ShelfSync sign-in options.',
}
export function canAccess(route: (typeof managementRoutes)[number], role: Workspace['user']['role']) {
  return route.role === 'CASHIER' || role === 'OWNER' || (route.role === 'MANAGER' && role === 'MANAGER')
}

export function Management({ view, workspace }: { view: ManagementRoute; workspace: Workspace }) {
  const route = managementRoutes.find(item => item.to === view)!
  const Screen = { account: Account, activity: Activity, catalog: Catalog, customers: Customers,
    operations: Operations, organization: Organization, stock: StockManagement }[view]

  return <main className="records management">
    <div className="page-header"><div><h1>{route.label}</h1><p>{headings[view]}</p></div></div>
    {route.needsBranch && !workspace.branch ? <div className="management-empty">Select an active branch to continue.</div>
      : <Screen key={workspace.branch?.id ?? 'business'} workspace={workspace} />}
  </main>
}
