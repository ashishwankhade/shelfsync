import { useState } from 'react'
import { Minus, Plus } from 'lucide-react'
import { api } from '../../shared/api'
import { Editor, Feedback, Grid, QueryStatus, text, useResource, useSave, type Workspace } from '../../shared/workflow'
import { productByCode } from './Stock'

type Transfer = { id: string; source_branch: string; destination_branch: string; status: string; created_at: string }
type Supplier = { id: string; name: string; email?: string; active: boolean }
type Purchase = { id: string; supplier_name: string; status: string; created_at: string }
type TransferDetail = { lines: { product_id: string; name: string; sku: string; quantity: number }[] }
type PurchaseDetail = { lines: { product_id: string; name: string; sku: string; ordered: number; received: number }[] }

function ProductLines() {
  const [rows, setRows] = useState([0])
  const [next, setNext] = useState(1)
  return <div className="form-fields">
    {rows.map((id, index) => <div className="quantity-fields" key={id}>
      <label>{'SKU or barcode ' + (index + 1)}<input name="code" required maxLength={100} /></label>
      <label>Quantity<input name="quantity" required type="number" min="1" max="1000000" step="1" /></label>
      <button className="icon-button" type="button" aria-label={'Remove line ' + (index + 1)} disabled={rows.length === 1}
        onClick={() => setRows(rows.filter(row => id !== row))}><Minus size={17} /></button></div>)}
    <button className="secondary" type="button" disabled={rows.length >= 200} onClick={() => { setRows([...rows, next]); setNext(next + 1) }}>
      <Plus size={16} /> Add line</button>
  </div>
}

async function readLines(values: FormData) {
  const quantities = values.getAll('quantity')
  const result: { productId: string; quantity: number }[] = []
  for (const [index, code] of values.getAll('code').entries()) {
    const product = await productByCode(String(code).trim())
    if (result.some(line => line.productId === product.id)) throw new Error('Combine duplicate products in one line.')
    result.push({ productId: product.id, quantity: Number(quantities[index]) })
  }
  return result
}

export function Operations({ workspace }: { workspace: Workspace }) {
  const [tab, setTab] = useState<'transfers' | 'purchases' | 'suppliers'>('transfers')
  const [offset, setOffset] = useState(0)
  const [editor, setEditor] = useState<'transfer' | 'purchase' | 'supplier' | 'delivery' | null>(null)
  const [supplier, setSupplier] = useState<Supplier | null>(null)
  const [selected, select] = useState<string | null>(null)
  const root = '/branches/' + workspace.branch!.id
  const transfers = useResource<Transfer[]>(workspace, tab === 'transfers' ? '/transfers?offset=' + offset : null)
  const destinations = useResource<{id: string; name: string}[]>(workspace, tab === 'transfers' ? '/transfers/destinations' : null)
  const purchases = useResource<Purchase[]>(workspace, tab === 'purchases' ? root + '/purchases?offset=' + offset : null)
  const suppliers = useResource<Supplier[]>(workspace, tab !== 'transfers' ? '/suppliers' : null)
  const transfer = useResource<TransferDetail>(workspace, tab === 'transfers' && selected ? '/transfers/' + selected : null)
  const purchase = useResource<PurchaseDetail>(workspace, tab === 'purchases' && selected ? root + '/purchases/' + selected : null)
  const save = useSave()
  const owner = workspace.user.role === 'OWNER'
  const branchName = (id: string) => workspace.branches.find(item => item.id === id)?.name ?? destinations.data?.find(item => item.id === id)?.name ?? id
  const page = tab === 'transfers' ? transfers.data : purchases.data

  return <>
    <div className="management-toolbar">
      <div className="section-tabs">{(['transfers', 'purchases', 'suppliers'] as const).map(item =>
        <button key={item} aria-pressed={tab === item} onClick={() => { setTab(item); setOffset(0); select(null) }}>
          {{ transfers: 'Transfers', purchases: 'Purchasing', suppliers: 'Suppliers' }[item]}</button>)}</div>
      {(tab !== 'suppliers' || owner) && <button className="primary" onClick={() => {
        setSupplier(null); setEditor(tab === 'transfers' ? 'transfer' : tab === 'purchases' ? 'purchase' : 'supplier')
      }}><Plus size={17} />{{ transfers: 'Request transfer', purchases: 'New purchase order', suppliers: 'Add supplier' }[tab]}</button>}
    </div>
    <Feedback save={save} />
    {tab === 'transfers' && <><QueryStatus query={transfers} />
      {transfers.isSuccess && <Grid columns={['Source', 'Destination', 'Status', '']} rows={transfers.data.map(row => ({
        id: row.id, cells: [branchName(row.source_branch), branchName(row.destination_branch), row.status,
          <div className="row-actions"><button className="secondary" onClick={() => select(row.id)}>Details</button>
            {row.status === 'REQUESTED' && workspace.branches.some(item => item.id === row.source_branch && item.active)
              && <button className="secondary" disabled={save.busy} onClick={() => void save.run(() => api('/transfers/' + row.id + '/dispatch', 'POST'), 'Transfer dispatched')}>Dispatch</button>}
            {row.status === 'IN_TRANSIT' && workspace.branches.some(item => item.id === row.destination_branch && item.active)
              && <button className="secondary" disabled={save.busy} onClick={() => void save.run(() => api('/transfers/' + row.id + '/receive', 'POST'), 'Transfer received')}>Receive</button>}</div>],
      }))} />}</>}
    {tab === 'purchases' && <><QueryStatus query={purchases} />
      {purchases.isSuccess && <Grid columns={['Supplier', 'Created', 'Status', '']} rows={purchases.data.map(row => ({
        id: row.id, cells: [row.supplier_name, new Date(row.created_at).toLocaleDateString(), row.status,
          <div className="row-actions"><button className="secondary" onClick={() => select(row.id)}>Details</button>
            {row.status !== 'RECEIVED' && <button className="secondary" onClick={() => { select(row.id); setEditor('delivery') }}>Receive delivery</button>}</div>],
      }))} />}</>}
    {tab === 'suppliers' && <><QueryStatus query={suppliers} />
      {suppliers.isSuccess && <Grid columns={['Supplier', 'Email', 'Status', '']} rows={suppliers.data.map(row => ({
        id: row.id, cells: [row.name, row.email ?? '—', row.active ? 'Active' : 'Inactive',
          owner && <button className="secondary" onClick={() => { setSupplier(row); setEditor('supplier') }}>Edit</button>],
      }))} />}</>}
    {tab !== 'suppliers' && (offset > 0 || page?.length === 100) && <div className="pagination">
      <button className="secondary" disabled={offset === 0} onClick={() => setOffset(offset - 100)}>Previous</button><span>Page {offset / 100 + 1}</span>
      <button className="secondary" disabled={page?.length !== 100} onClick={() => setOffset(offset + 100)}>Next</button></div>}
    {selected && <section className="management-section"><div className="management-toolbar"><h2>{tab === 'transfers' ? 'Transfer lines' : 'Purchase lines'}</h2>
      <button className="secondary" onClick={() => select(null)}>Close</button></div>
      {tab === 'transfers' ? <><QueryStatus query={transfer} />{transfer.isSuccess && <Grid columns={['Product', 'SKU', 'Quantity']}
        rows={transfer.data.lines.map(line => ({ id: line.product_id, cells: [line.name, line.sku, line.quantity] }))} />}</> :
        <><QueryStatus query={purchase} />{purchase.isSuccess && <Grid columns={['Product', 'SKU', 'Ordered', 'Received']}
          rows={purchase.data.lines.map(line => ({ id: line.product_id, cells: [line.name, line.sku, line.ordered, line.received] }))} />}</>}
    </section>}
    {editor === 'transfer' && <Editor title="Request a transfer" save={save} close={() => setEditor(null)}
      submit={async values => api('/transfers', 'POST', { source: workspace.branch!.id, destination: text(values, 'destination'), lines: await readLines(values) })}>
      <QueryStatus query={destinations} />
      <p>Source · {workspace.branch!.name}</p>
      <label>Destination branch<select name="destination" required><option value="">Choose branch</option>
        {destinations.data?.filter(item => item.id !== workspace.branch!.id).map(branch =>
          <option value={branch.id} key={branch.id}>{branch.name}</option>)}</select></label>
      <ProductLines />
    </Editor>}
    {editor === 'purchase' && <Editor title="New purchase order" save={save} close={() => setEditor(null)}
      submit={async values => api(root + '/purchases', 'POST', { supplier: text(values, 'supplier'), lines: await readLines(values) })}>
      <label>Supplier<select name="supplier" required><option value="">Choose supplier</option>
        {suppliers.data?.filter(row => row.active).map(row => <option value={row.id} key={row.id}>{row.name}</option>)}</select></label>
      <ProductLines />
    </Editor>}
    {editor === 'supplier' && <Editor title={supplier ? 'Edit supplier' : 'Add supplier'} save={save} close={() => setEditor(null)}
      submit={values => api('/suppliers' + (supplier ? '/' + supplier.id : ''), supplier ? 'PUT' : 'POST', {
        name: text(values, 'name'), email: text(values, 'email') || null, active: values.has('active'),
      })}>
      <label>Supplier name<input name="name" required maxLength={160} defaultValue={supplier?.name} /></label>
      <label>Email<input name="email" type="email" maxLength={254} defaultValue={supplier?.email} /></label>
      <label className="check-label"><input name="active" type="checkbox" defaultChecked={supplier?.active ?? true} /> Active</label>
    </Editor>}
    {editor === 'delivery' && <Editor title="Receive a delivery" save={save} close={() => setEditor(null)} label="Record delivery"
      submit={async values => api(root + '/purchases/' + selected + '/receive', 'POST', {
        reference: text(values, 'reference'), lines: await readLines(values),
      })}>
      <label>Delivery reference<input name="reference" required maxLength={160} /></label>
      <ProductLines />
    </Editor>}
  </>
}
