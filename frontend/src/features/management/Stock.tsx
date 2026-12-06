import { useState } from 'react'
import { ClipboardCheck, PackagePlus } from 'lucide-react'
import { api, type Product, type Stock as StockRow } from '../../shared/api'
import { Editor, Feedback, Grid, QueryStatus, text, useResource, useSave, type Workspace } from '../../shared/workflow'

type Movement = { id: string; product_id: string; product_name: string; sku: string; delta: number; type: string; reason: string; actor_name: string; created_at: string }
type Count = { id: string; status: string; note: string; submitted_at: string }
type CountDetail = { count: Count; lines: { product_id: string; name: string; sku: string; expected: number; counted: number }[] }

export async function productByCode(code: string) {
  const list = await api<Product[]>('/products?' + new URLSearchParams({ q: code }))
  const product = list.find(item => item.barcode === code) ?? list.find(item => item.sku === code)
  if (!product) throw new Error('No active product matches code ' + code)
  return product
}

export function StockManagement({ workspace }: { workspace: Workspace }) {
  const [tab, setTab] = useState<'balances' | 'movements' | 'counts'>('balances')
  const [offset, setOffset] = useState(0)
  const [low, setLow] = useState(false)
  const [movement, editMovement] = useState(false)
  const [threshold, editThreshold] = useState<StockRow | null>(null)
  const [count, editCount] = useState<StockRow | null>(null)
  const [review, setReview] = useState<string | null>(null)
  const root = '/branches/' + workspace.branch!.id
  const balances = useResource<StockRow[]>(workspace, tab === 'balances' ? root + '/stock?low=' + low + '&offset=' + offset : null)
  const movements = useResource<Movement[]>(workspace, tab === 'movements' ? root + '/stock/movements?offset=' + offset : null)
  const counts = useResource<Count[]>(workspace, tab === 'counts' ? root + '/stock-counts?offset=' + offset : null)
  const detail = useResource<CountDetail>(workspace, review ? root + '/stock-counts/' + review : null)
  const save = useSave()
  const manager = workspace.user.role !== 'CASHIER'
  const page = tab === 'balances' ? balances.data : tab === 'movements' ? movements.data : counts.data

  return <>
    <div className="management-toolbar">
      <div className="section-tabs">{(['balances', 'movements', 'counts'] as const).filter(item => manager || item !== 'movements').map(item =>
        <button key={item} aria-pressed={tab === item} onClick={() => { setTab(item); setOffset(0); setReview(null) }}>
          {{ balances: 'Balances', movements: 'Movements', counts: 'Stock counts' }[item]}</button>)}</div>
      {tab === 'balances' && <label className="check-label"><input type="checkbox" checked={low}
        onChange={event => { setLow(event.target.checked); setOffset(0) }} /> Low stock only</label>}
      {manager && <button className="primary" onClick={() => editMovement(true)}><PackagePlus size={17} /> Record stock movement</button>}
    </div>
    <Feedback save={save} />
    {tab === 'balances' && <><QueryStatus query={balances} />
      {balances.isSuccess && <Grid columns={['Product', 'SKU', 'In stock', 'Threshold', 'Status', '']} rows={balances.data.map(row => ({
        id: row.id, cells: [<strong>{row.name}</strong>, row.sku, row.quantity, row.threshold,
          <span className={'stock-status' + (row.low_stock ? ' low' : '')}>{row.low_stock ? 'Low stock' : 'In stock'}</span>,
          <div className="row-actions">{manager && <button className="secondary" onClick={() => editThreshold(row)}>Threshold</button>}
            <button className="secondary" onClick={() => editCount(row)}><ClipboardCheck size={16} /> Count</button></div>],
      }))} />}</>}
    {tab === 'movements' && <><QueryStatus query={movements} />
      {movements.isSuccess && <Grid columns={['Time', 'Product', 'Type', 'Change', 'Reason', 'Staff']} rows={movements.data.map(row => ({
        id: row.id, cells: [new Date(row.created_at).toLocaleString(), <span title={row.sku}>{row.product_name}</span>,
          row.type, row.delta, row.reason, row.actor_name],
      }))} />}</>}
    {tab === 'counts' && <><QueryStatus query={counts} />
      {counts.isSuccess && <Grid columns={['Submitted', 'Note', 'Status', '']} rows={counts.data.map(row => ({
        id: row.id, cells: [new Date(row.submitted_at).toLocaleString(), row.note, row.status,
          <button className="secondary" onClick={() => setReview(row.id)}>View count</button>],
      }))} />}</>}
    {(offset > 0 || page?.length === 100) && <div className="pagination">
      <button className="secondary" disabled={offset === 0} onClick={() => setOffset(offset - 100)}>Previous</button><span>Page {offset / 100 + 1}</span>
      <button className="secondary" disabled={page?.length !== 100} onClick={() => setOffset(offset + 100)}>Next</button></div>}
    {review && <section className="management-section"><div className="management-toolbar"><h2>Stock count details</h2>
      <button className="secondary" onClick={() => setReview(null)}>Close</button></div>
      <QueryStatus query={detail} />
      {detail.isSuccess && <><p className="management-note">{detail.data.count.note} · {detail.data.count.status}</p>
        <Grid columns={['Product', 'Expected', 'Counted', 'Difference']} rows={detail.data.lines.map(line => ({
          id: line.product_id, cells: [<span title={line.sku}>{line.name}</span>, line.expected, line.counted, line.counted - line.expected],
        }))} />
        {manager && detail.data.count.status === 'PENDING' && <div className="dialog-actions">
          <button className="secondary" disabled={save.busy} onClick={() => void save.run(() => api(root + '/stock-counts/' + review + '/review?decision=REJECTED', 'POST'), 'Count rejected')}>Reject count</button>
          <button className="primary" disabled={save.busy} onClick={() => void save.run(() => api(root + '/stock-counts/' + review + '/review?decision=POSTED', 'POST'), 'Count posted')}>Post count</button>
        </div>}</>}
    </section>}
    {movement && <Editor title="Record stock movement" close={() => editMovement(false)} save={save} submit={async values => {
      const product = await productByCode(text(values, 'code'))
      await api(root + '/stock/movements', 'POST', { productId: product.id, type: text(values, 'type'),
        delta: Number(values.get('quantity')), reason: text(values, 'reason') })
    }}>
      <label>Product SKU or barcode<input name="code" required maxLength={100} /></label>
      <label>Movement type<select name="type"><option value="RECEIVE">Stock received</option><option value="OPENING">Opening stock</option><option value="ADJUST">Adjustment</option></select></label>
      <label>Quantity change<input name="quantity" type="number" required step="1" min="-1000000000" max="1000000000" /></label>
      <label>Reason or reference<input name="reason" required maxLength={500} /></label>
    </Editor>}
    {threshold && <Editor title={'Low-stock threshold · ' + threshold.name} close={() => editThreshold(null)} save={save}
      submit={values => api(root + '/stock/' + threshold.id + '/threshold', 'PUT', { quantity: Number(values.get('quantity')) })}>
      <label>Threshold<input name="quantity" type="number" min="0" step="1" required defaultValue={threshold.threshold} /></label>
    </Editor>}
    {count && <Editor title={'Count · ' + count.name} close={() => editCount(null)} save={save} label="Submit count"
      submit={values => api(root + '/stock-counts', 'POST', {
        note: text(values, 'note'), lines: [{ productId: count.id, expected: count.quantity, counted: Number(values.get('counted')) }],
      })}>
      <p>Current balance is {count.quantity}. A manager reviews the count before it changes inventory.</p>
      <label>Counted quantity<input name="counted" type="number" min="0" max="1000000000" step="1" required /></label>
      <label>Count note<input name="note" required maxLength={500} /></label>
    </Editor>}
  </>
}
