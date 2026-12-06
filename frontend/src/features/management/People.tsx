import { useState } from 'react'
import { ArrowRight, Plus } from 'lucide-react'
import { api, money, type Branch, type Sale } from '../../shared/api'
import { Editor, Feedback, Grid, QueryStatus, text, useResource, useSave, type Workspace } from '../../shared/workflow'

type StaffRow = { id: string; name: string; email: string; role: 'OWNER' | 'MANAGER' | 'CASHIER'; active: boolean; invited: boolean; branch_ids: string }
type Customer = { id: string; name: string; email?: string; phone?: string; active: boolean }

export function Organization({ workspace }: { workspace: Workspace }) {
  const [tab, setTab] = useState<'branches' | 'staff'>('branches')
  const [branch, editBranch] = useState<Branch & { address: string } | 'new' | null>(null)
  const [staff, editStaff] = useState<StaffRow | 'invite' | null>(null)
  const [business, editBusiness] = useState(false)
  const members = useResource<StaffRow[]>(workspace, tab === 'staff' ? '/staff' : null)
  const save = useSave()
  const location = branch === 'new' ? null : branch
  const member = staff === 'invite' ? null : staff

  return <>
    <div className="management-toolbar">
      <div className="section-tabs"><button aria-pressed={tab === 'branches'} onClick={() => setTab('branches')}>Branches</button>
        <button aria-pressed={tab === 'staff'} onClick={() => setTab('staff')}>Staff</button></div>
      <button className="secondary" onClick={() => editBusiness(true)}>Business name</button>
      <button className="primary" onClick={() => tab === 'branches' ? editBranch('new') : editStaff('invite')}><Plus size={17} />
        {tab === 'branches' ? 'Add branch' : 'Invite staff'}</button>
    </div>
    <Feedback save={save} />
    {tab === 'branches' ? <Grid columns={['Branch', 'Code', 'Time zone', 'Status', '']} rows={workspace.branches.map(item => ({
      id: item.id, cells: [<strong>{item.name}</strong>, item.code, item.zone, item.active ? 'Active' : 'Inactive',
        <button className="secondary" onClick={() => editBranch({ ...item, address: item.address ?? '' })}>Edit</button>],
    }))} /> : <>
      <QueryStatus query={members} />
      {members.isSuccess && <Grid columns={['Name', 'Email', 'Role', 'Status', '']} rows={members.data.map(item => ({
        id: item.id, cells: [<strong>{item.name}</strong>, item.email, item.role, !item.active ? 'Inactive' : item.invited ? 'Invited' : 'Active',
          item.role !== 'OWNER' && <div className="row-actions"><button className="secondary" onClick={() => editStaff(item)}>Edit</button>
            {item.invited && item.active && <button className="secondary" disabled={save.busy}
              onClick={() => void save.run(() => api('/staff/' + item.id + '/resend', 'POST'), 'Invitation resent')}>Resend</button>}</div>],
      }))} />}
    </>}
    {business && <Editor title="Edit business name" close={() => editBusiness(false)} save={save}
      submit={values => api('/business', 'PATCH', { name: text(values, 'name') })}>
      <label>Business name<input name="name" required maxLength={160} defaultValue={workspace.user.business_name} /></label>
    </Editor>}
    {branch && <Editor title={location ? 'Edit branch' : 'Add branch'} close={() => editBranch(null)} save={save}
      submit={values => api('/branches' + (location ? '/' + location.id : ''), location ? 'PUT' : 'POST', {
        code: text(values, 'code'), name: text(values, 'name'), zone: text(values, 'zone'), address: text(values, 'address'), active: values.has('active'),
      })}>
      <label>Branch name<input name="name" required maxLength={160} defaultValue={location?.name} /></label>
      <label>Branch code<input name="code" required maxLength={32} defaultValue={location?.code} /></label>
      <label>Time zone<input name="zone" required maxLength={80} defaultValue={location?.zone ?? Intl.DateTimeFormat().resolvedOptions().timeZone} /></label>
      <label>Address<input name="address" maxLength={500} defaultValue={location?.address} /></label>
      <label className="check-label"><input name="active" type="checkbox" defaultChecked={location?.active ?? true} /> Active</label>
    </Editor>}
    {staff && <Editor title={member ? 'Edit staff access' : 'Invite staff'} close={() => editStaff(null)} save={save} label={member ? 'Save access' : 'Send invitation'}
      submit={values => api(member ? '/staff/' + member.id : '/staff/invite', member ? 'PUT' : 'POST', {
        role: text(values, 'role'), branches: values.getAll('branch'),
        ...(member ? { active: values.has('active') } : { email: text(values, 'email'), name: text(values, 'name') }),
      })}>
      {!member && <><label>Name<input name="name" required maxLength={160} /></label>
        <label>Email<input name="email" required type="email" maxLength={254} /></label></>}
      <label>Role<select name="role" defaultValue={member?.role ?? 'CASHIER'}><option value="CASHIER">Cashier</option><option value="MANAGER">Manager</option></select></label>
      <div className="form-fields"><strong>Branch access</strong><p>Choose exactly one branch for a cashier.</p>
        {workspace.branches.filter(item => item.active).map(item => <label className="check-label" key={item.id}>
          <input type="checkbox" name="branch" value={item.id} defaultChecked={member?.branch_ids.split(',').includes(item.id)} />{item.name}</label>)}</div>
      {member && <label className="check-label"><input name="active" type="checkbox" defaultChecked={member.active} /> Active</label>}
    </Editor>}
  </>
}

export function Customers({ workspace }: { workspace: Workspace }) {
  const [search, setSearch] = useState('')
  const [offset, setOffset] = useState(0)
  const [editing, edit] = useState<Customer | 'new' | null>(null)
  const [selected, select] = useState<Customer | null>(null)
  const customers = useResource<Customer[]>(workspace, '/customers?' + new URLSearchParams({ q: search, offset: String(offset) }))
  const history = useResource<Sale[]>(workspace, selected ? '/customers/' + selected.id + '/sales' : null)
  const save = useSave()
  const item = editing === 'new' ? null : editing

  return <>
    <div className="management-toolbar">
      <input type="search" className="management-input" aria-label="Search customers" placeholder="Search customers" value={search}
        onChange={event => { setSearch(event.target.value.slice(0, 160)); setOffset(0) }} />
      <button className="primary" onClick={() => edit('new')}><Plus size={17} /> Add customer</button>
    </div>
    <Feedback save={save} /><QueryStatus query={customers} />
    {customers.isSuccess && <Grid columns={['Customer', 'Email', 'Phone', 'Status', '']} rows={customers.data.map(customer => ({
      id: customer.id, cells: [<strong>{customer.name}</strong>, customer.email ?? '—', customer.phone ?? '—', customer.active ? 'Active' : 'Archived',
        <div className="row-actions"><button className="secondary" onClick={() => edit(customer)}>Edit</button>
          <button className="secondary" onClick={() => select(customer)}>Purchase history <ArrowRight size={14} /></button></div>],
    }))} />}
    {(offset > 0 || customers.data?.length === 100) && <div className="pagination">
      <button className="secondary" disabled={offset === 0} onClick={() => setOffset(offset - 100)}>Previous</button><span>Page {offset / 100 + 1}</span>
      <button className="secondary" disabled={customers.data?.length !== 100} onClick={() => setOffset(offset + 100)}>Next</button></div>}
    {selected && <section className="management-section"><div className="management-toolbar">
      <h2>{selected.name} · Purchase history</h2><button className="secondary" onClick={() => select(null)}>Close</button></div>
      <QueryStatus query={history} />
      {history.isSuccess && <Grid columns={['Receipt', 'Date', 'Total']} rows={history.data.map(sale => ({
        id: sale.id, cells: ['#' + sale.receipt, sale.business_date, money(sale.total, sale.currency)],
      }))} />}
    </section>}
    {editing && <Editor title={item ? 'Edit customer' : 'Add customer'} save={save} close={() => edit(null)}
      submit={values => api('/customers' + (item ? '/' + item.id : ''), item ? 'PUT' : 'POST', {
        name: text(values, 'name'), email: text(values, 'email') || null, phone: text(values, 'phone') || null, active: values.has('active'),
      })}>
      <label>Name<input name="name" required maxLength={160} defaultValue={item?.name} /></label>
      <label>Email<input name="email" type="email" maxLength={254} defaultValue={item?.email} /></label>
      <label>Phone<input name="phone" type="tel" maxLength={40} defaultValue={item?.phone} /></label>
      <label className="check-label"><input name="active" type="checkbox" defaultChecked={item?.active ?? true} /> Active</label>
    </Editor>}
  </>
}
