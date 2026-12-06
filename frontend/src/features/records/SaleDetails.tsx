import { useState, type FormEvent } from 'react'
import { Printer, Undo2 } from 'lucide-react'
import { api, ApiError, errorText, methods, money, type Branch, type SaleDetail } from '../../shared/api'
import { Dialog } from '../../shared/Dialog'
import { Notice } from '../../shared/components'
import { Grid, QueryStatus, text, useResource, type Workspace } from '../../shared/workflow'
import { useQueryClient } from '@tanstack/react-query'

type ReturnHeader = { id: string; total: number; reason: string; method: keyof typeof methods; business_date: string }
type ShiftOption = { id: string; actor_id: string; opened_at: string; closed_at?: string | null }
type SaleRecord = SaleDetail & { returns: ReturnHeader[] }
type ReturnInput = { key: string; body: { reason: string; shiftId: string | null; lines: { lineId: string; quantity: number; restock: boolean }[] } }

export function SaleDetails({ workspace, branch, id, close }: { workspace: Workspace; branch: Branch; id: string; close: () => void }) {
  const root = '/branches/' + branch.id
  const route = root + '/sales/' + id
  const key = 'shelfsync-return:' + workspace.user.id + ':' + id
  const [pending, setPending] = useState<ReturnInput | null>(() => {
    try { return JSON.parse(sessionStorage.getItem(key) ?? 'null') } catch { return null }
  })
  const [returning, setReturning] = useState(Boolean(pending))
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(pending ? 'A return is awaiting confirmation. Retry the original request.' : '')
  const [success, setSuccess] = useState(false)
  const sale = useResource<SaleRecord>(workspace, route)
  const shifts = useResource<ShiftOption[]>(workspace, returning && sale.data?.sale.method === 'CASH' ? root + '/shifts' : null)
  const client = useQueryClient()
  const data = sale.data
  const currency = data?.sale.currency ?? workspace.user.currency

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (busy || !data) return
    const form = new FormData(event.currentTarget)
    const draft = pending ?? {
      key: crypto.randomUUID(), body: { reason: text(form, 'reason'), shiftId: text(form, 'shift') || null,
        lines: data.lines.map(line => ({ lineId: line.id, quantity: Number(form.get(line.id)),
          restock: form.has('restock-' + line.id) })).filter(line => line.quantity > 0) },
    }
    if (!draft.body.lines.length) { setError('Enter a return quantity for at least one item.'); return }
    setBusy(true); setError(''); setSuccess(false)
    sessionStorage.setItem(key, JSON.stringify(draft))
    try {
      await api(route + '/returns', 'POST', draft.body, draft.key)
      sessionStorage.removeItem(key)
      setPending(null); setReturning(false); setSuccess(true)
      void client.invalidateQueries()
    } catch (failure) {
      if (!(failure instanceof ApiError) || failure.status >= 500 || (pending && ![400, 409].includes(failure.status))) {
        setPending(draft)
        setError('Return status is unconfirmed. Retry the original request before recording another return.')
      } else {
        sessionStorage.removeItem(key)
        setPending(null)
        setError(errorText(failure))
      }
    } finally { setBusy(false) }
  }

  return <Dialog title={data ? 'Receipt #' + data.sale.receipt : 'Sale details'} close={close} busy={busy} wide>
    <QueryStatus query={sale} />
    {data && <>
      <div className="management-toolbar"><strong>{money(data.sale.total, currency)} · {methods[data.sale.method]}</strong>
        <a className="secondary" target="_blank" rel="noreferrer" href={'/api/v1' + route + '/receipt'}><Printer size={16} /> Print receipt</a>
        {workspace.user.role !== 'CASHIER' && !returning && <button className="primary" onClick={() => { setReturning(true); setSuccess(false) }}>
          <Undo2 size={16} /> Start return</button>}</div>
      <Grid columns={['Item', 'Quantity', 'Unit price', 'Net']} rows={data.lines.map(line => ({
        id: line.id, cells: [line.name, line.quantity, money(line.price, currency), money(line.net, currency)],
      }))} />
      {!!data.returns.length && <section className="management-section"><h3>Recorded returns</h3>
        <Grid columns={['Date', 'Reason', 'Refund']} rows={data.returns.map(row => ({
          id: row.id, cells: [row.business_date, row.reason, money(row.total, currency)],
        }))} /></section>}
      {success && <div className="success-note" role="status">Return recorded.</div>}
      {returning && <form className="form-stack management-section" onSubmit={event => void submit(event)}>
        {error && <Notice>{error}</Notice>}
        {!pending && <fieldset className="form-fields" disabled={busy}>
          <p>Confirm the refund with the customer using the original payment method before recording it.</p>
          {data.lines.map(line => <div className="return-fields" key={line.id}>
            <label>{line.name} · Return quantity<input name={line.id} type="number" min="0" max={line.quantity} defaultValue="0" step="1" /></label>
            <label className="check-label"><input type="checkbox" name={'restock-' + line.id} defaultChecked /> Restock</label>
          </div>)}
          <label>Return reason<input name="reason" required maxLength={500} /></label>
          {data.sale.method === 'CASH' && <><QueryStatus query={shifts} />
            <label>Cash drawer shift<select name="shift" required defaultValue="">
              <option value="">Select an open shift</option>
              {shifts.data?.filter(shift => !shift.closed_at).map(shift => <option key={shift.id} value={shift.id}>
                {new Date(shift.opened_at).toLocaleString()} · {shift.id.slice(0, 8)}
              </option>)}</select></label></>}
        </fieldset>}
        <button className="primary" disabled={busy}>{busy ? 'Saving…' : pending ? 'Retry return' : 'Record return'}</button>
      </form>}
    </>}
  </Dialog>
}
