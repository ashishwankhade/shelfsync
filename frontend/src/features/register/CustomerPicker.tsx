import { useState, type FormEvent } from 'react'
import { useQuery } from '@tanstack/react-query'
import { api } from '../../shared/api'
import { Dialog } from '../../shared/Dialog'
import { Editor, QueryStatus, text, useSave } from '../../shared/workflow'

export type CustomerOption = { id: string; name: string; email?: string; phone?: string; active: boolean }

export function CustomerPicker({ user, selected, close, choose }: {
  user: string; selected: CustomerOption | null; close: () => void; choose: (customer: CustomerOption | null) => void
}) {
  const [value, setValue] = useState('')
  const [search, setSearch] = useState('')
  const [creating, setCreating] = useState(false)
  const save = useSave()
  const results = useQuery({
    queryKey: ['checkout-customers', user, search],
    queryFn: () => api<CustomerOption[]>('/customers?' + new URLSearchParams({ q: search })),
  })
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setSearch(value.trim())
  }

  if (creating) return <Editor title="Add a customer" close={() => setCreating(false)} save={save} submit={async form => {
    const customer = await api<CustomerOption>('/customers', 'POST', {
      name: text(form, 'name'), email: text(form, 'email') || null, phone: text(form, 'phone') || null, active: true,
    })
    choose(customer)
  }}>
    <label>Name<input name="name" required maxLength={160} /></label>
    <label>Email<input name="email" type="email" maxLength={254} /></label>
    <label>Phone<input name="phone" type="tel" maxLength={40} /></label>
  </Editor>

  return <Dialog title="Select customer" close={close}>
    <form className="management-toolbar" onSubmit={submit}>
      <input aria-label="Search by customer name, email or phone" type="search" className="management-input"
        maxLength={160} value={value} onChange={event => setValue(event.target.value)} placeholder="Name, email or phone" />
      <button className="secondary">Search</button>
    </form>
    <QueryStatus query={results} />
    <div className="customer-list">
      {results.data?.filter(customer => customer.active).map(customer => <button className="secondary" key={customer.id}
        onClick={() => choose(customer)}><strong>{customer.name}</strong><span>{customer.email ?? customer.phone}</span></button>)}
      {results.isSuccess && !results.data.some(customer => customer.active) && <p>No matching customers.</p>}
    </div>
    <div className="dialog-actions">
      {selected && <button className="secondary" onClick={() => choose(null)}>Use guest checkout</button>}
      <button className="primary" onClick={() => setCreating(true)}>Add customer</button>
    </div>
  </Dialog>
}
