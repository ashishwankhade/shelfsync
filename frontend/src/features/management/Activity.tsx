import { useState } from 'react'
import { api, methods, money, type Shift } from '../../shared/api'
import { Editor, Feedback, Grid, QueryStatus, text, useResource, useSave, type Workspace } from '../../shared/workflow'

type ShiftRow = Shift['shift'] & { actor_id: string }
type AuditRow = { id: string; action: string; actor_name: string; entity_id: string; created_at: string }
type ProductReport = { product_id: string; name: string; units_sold: number; sales_after_discounts: number }

export function Activity({ workspace }: { workspace: Workspace }) {
  const [tab, setTab] = useState<'shifts' | 'top-products' | 'audit'>('shifts')
  const [offset, setOffset] = useState(0)
  const [exceptions, setExceptions] = useState(false)
  const [viewing, setViewing] = useState<string | null>(null)
  const [closing, setClosing] = useState(false)
  const [date, setDate] = useState(() => new Intl.DateTimeFormat('en-CA', { year: 'numeric', month: '2-digit', day: '2-digit',
    timeZone: workspace.branch?.zone ?? 'UTC' }).format(new Date()))
  const branch = workspace.branch!.id
  const root = '/branches/' + branch + '/shifts'
  const shifts = useResource<ShiftRow[]>(workspace, tab === 'shifts' ? root + '?offset=' + offset + '&discrepancies=' + exceptions : null)
  const details = useResource<Shift>(workspace, viewing ? root + '/' + viewing : null)
  const audit = useResource<AuditRow[]>(workspace, tab === 'audit' ? '/audit?branch=' + branch + '&offset=' + offset : null)
  const best = useResource<ProductReport[]>(workspace, tab === 'top-products' && date ? '/reports/top-products?' + new URLSearchParams({ branch, from: date, to: date }) : null)
  const page = tab === 'shifts' ? shifts.data : audit.data
  const save = useSave()
  const format = (value?: number) => value == null ? '—' : money(value, workspace.user.currency)

  return <>
    <div className="management-toolbar"><div className="section-tabs">{(['shifts', 'top-products', 'audit'] as const).map(item =>
      <button key={item} aria-pressed={item === tab} onClick={() => { setTab(item); setOffset(0); setViewing(null) }}>
        {{ shifts: 'Shifts', 'top-products': 'Top products', audit: 'Audit history' }[item]}</button>)}</div>
      {tab === 'shifts' && <label className="check-label"><input type="checkbox" checked={exceptions}
        onChange={event => { setExceptions(event.target.checked); setOffset(0) }} /> Discrepancies only</label>}
      {tab === 'top-products' && <label>Business date <input className="management-input" type="date" value={date} onChange={event => setDate(event.target.value)} /></label>}
    </div>
    <Feedback save={save} />
    {tab === 'shifts' && <><QueryStatus query={shifts} />{shifts.isSuccess && <Grid columns={['Opened', 'Status', 'Opening cash', 'Difference', '']}
      rows={shifts.data.map(shift => ({ id: shift.id, cells: [new Date(shift.opened_at).toLocaleString(),
        shift.closed_at ? 'Closed' : 'Open', format(shift.opening), format(shift.difference),
        <button className="secondary" onClick={() => setViewing(shift.id)}>Review shift</button>] }))} />}</>}
    {tab === 'top-products' && <><QueryStatus query={best} />{best.isSuccess && <Grid columns={['Product', 'Units sold', 'Sales after discounts']}
      rows={best.data.map(item => ({ id: item.product_id, cells: [item.name, item.units_sold, format(item.sales_after_discounts)] }))} />}</>}
    {tab === 'audit' && <><QueryStatus query={audit} />{audit.isSuccess && <Grid columns={['Time', 'Staff', 'Action', 'Record']}
      rows={audit.data.map(event => ({ id: event.id, cells: [new Date(event.created_at).toLocaleString(), event.actor_name, event.action,
        <code title={event.entity_id}>{event.entity_id.slice(0, 8)}</code>] }))} />}</>}
    {tab !== 'top-products' && (offset > 0 || page?.length === 100) && <div className="pagination">
      <button className="secondary" disabled={offset === 0} onClick={() => setOffset(offset - 100)}>Previous</button><span>Page {offset / 100 + 1}</span>
      <button className="secondary" disabled={page?.length !== 100} onClick={() => setOffset(offset + 100)}>Next</button></div>}
    {viewing && <section className="management-section"><div className="management-toolbar"><h2>Shift reconciliation</h2>
      <button className="secondary" onClick={() => setViewing(null)}>Close details</button></div>
      <QueryStatus query={details} />
      {details.isSuccess && <>
        <p className="management-note">Expected {format(details.data.expectedCash)} · Counted {format(details.data.shift.counted)} · Difference {format(details.data.shift.difference)}</p>
        <Grid columns={['Payment', 'Sales', 'Refunds', 'Net']} rows={details.data.payments.map(row => ({
          id: row.method, cells: [methods[row.method], format(row.sales), format(row.refunds), format(row.net)],
        }))} />
        {!details.data.shift.closed_at && <div className="dialog-actions"><button className="primary" onClick={() => setClosing(true)}>Close this shift</button></div>}
      </>}
    </section>}
    {closing && <Editor title="Close this shift" close={() => setClosing(false)} save={save} label="Confirm shift close"
      submit={values => api(root + '/' + viewing + '/close', 'POST', { counted: Number(values.get('counted')), note: text(values, 'note') })}>
      <label>Counted cash<input name="counted" type="number" min="0" step=".01" required /></label>
      <label>Reconciliation note<input name="note" required maxLength={500} /></label>
    </Editor>}
  </>
}
