import { useState } from 'react'
import { Download, Plus, Upload } from 'lucide-react'
import { api, money, type Category, type Product } from '../../shared/api'
import { Dialog } from '../../shared/Dialog'
import { Editor, Feedback, Grid, QueryStatus, text, useResource, useSave, type Workspace } from '../../shared/workflow'

type EditableProduct = Product & { active: boolean }
type EditableCategory = Category & { active: boolean }
type Preview = { digest: string; rowCount: number; productsToCreate: number; openingBalancesToCreate: number; errors: { row: number; message: string }[] }

export function Catalog({ workspace }: { workspace: Workspace }) {
  const [tab, setTab] = useState<'products' | 'categories'>('products')
  const [search, setSearch] = useState('')
  const [offset, setOffset] = useState(0)
  const [archived, setArchived] = useState(false)
  const [editingProduct, setProduct] = useState<EditableProduct | 'new' | null>(null)
  const [editingCategory, setCategory] = useState<EditableCategory | 'new' | null>(null)
  const [importing, setImporting] = useState(false)
  const products = useResource<EditableProduct[]>(workspace, '/products?' + new URLSearchParams({ q: search, archived: String(archived), offset: String(offset) }))
  const categories = useResource<EditableCategory[]>(workspace, '/categories?archived=' + archived)
  const save = useSave()
  const product = editingProduct === 'new' ? null : editingProduct
  const category = editingCategory === 'new' ? null : editingCategory

  return <>
    <div className="management-toolbar">
      <div className="section-tabs"><button aria-pressed={tab === 'products'} onClick={() => setTab('products')}>Products</button>
        <button aria-pressed={tab === 'categories'} onClick={() => setTab('categories')}>Categories</button></div>
      <label className="check-label"><input type="checkbox" checked={archived} onChange={event => { setArchived(event.target.checked); setOffset(0) }} /> Include archived</label>
      {tab === 'products' && <><label className="sr-only" htmlFor="catalog-search">Search catalog</label>
        <input id="catalog-search" className="management-input" type="search" placeholder="Search catalog" value={search}
          onChange={event => { setSearch(event.target.value.slice(0, 200)); setOffset(0) }} />
        <button className="secondary" onClick={() => setImporting(true)} disabled={!workspace.branch}><Upload size={16} /> Import CSV</button></>}
      <button className="primary" onClick={() => tab === 'products' ? setProduct('new') : setCategory('new')}>
        <Plus size={17} />{tab === 'products' ? 'Add product' : 'Add category'}</button>
    </div>
    <Feedback save={save} />
    {tab === 'products' ? <>
      <QueryStatus query={products} />
      {products.isSuccess && <Grid columns={['Product', 'SKU', 'Barcode', 'Price', 'Status', '']} rows={products.data.map(item => ({
        id: item.id, cells: [<strong>{item.name}</strong>, item.sku, item.barcode ?? '—', money(item.price, workspace.user.currency),
          item.active ? 'Active' : 'Archived', <button className="secondary" onClick={() => setProduct(item)}>Edit</button>],
      }))} />}
      {(offset > 0 || products.data?.length === 100) && <div className="pagination">
        <button className="secondary" disabled={offset === 0} onClick={() => setOffset(offset - 100)}>Previous</button>
        <span>Page {offset / 100 + 1}</span>
        <button className="secondary" disabled={products.data?.length !== 100} onClick={() => setOffset(offset + 100)}>Next</button></div>}
    </> : <>
      <QueryStatus query={categories} />
      {categories.isSuccess && <Grid columns={['Category', 'Status', '']} rows={categories.data.map(item => ({
        id: item.id, cells: [<strong>{item.name}</strong>, item.active ? 'Active' : 'Archived',
          <button className="secondary" onClick={() => setCategory(item)}>Edit</button>],
      }))} />}
    </>}
    {editingProduct && <Editor title={product ? 'Edit product' : 'Add product'} close={() => setProduct(null)} save={save}
      submit={values => api('/products' + (product ? '/' + product.id : ''), product ? 'PUT' : 'POST', {
        name: text(values, 'name'), sku: text(values, 'sku'), barcode: text(values, 'barcode') || null,
        categoryId: text(values, 'category') || null, price: Number(values.get('price')), active: values.has('active'),
      })}>
      <label>Product name<input name="name" defaultValue={product?.name} required maxLength={200} /></label>
      <label>SKU<input name="sku" defaultValue={product?.sku} required maxLength={80} /></label>
      <label>Barcode<input name="barcode" defaultValue={product?.barcode ?? ''} maxLength={100} /></label>
      <label>Category<select name="category" defaultValue={product?.category_id ?? ''}>
        <option value="">Uncategorized</option>{categories.data?.filter(item => item.active || item.id === product?.category_id)
          .map(item => <option key={item.id} value={item.id}>{item.name}</option>)}</select></label>
      <label>Price<input name="price" defaultValue={product?.price} type="number" inputMode="decimal" min="0" step=".01" required /></label>
      <label className="check-label"><input name="active" type="checkbox" defaultChecked={product?.active ?? true} /> Active</label>
    </Editor>}
    {editingCategory && <Editor title={category ? 'Edit category' : 'Add category'} close={() => setCategory(null)} save={save}
      submit={values => api('/categories' + (category ? '/' + category.id : ''), category ? 'PUT' : 'POST', {
        name: text(values, 'name'), active: values.has('active'),
      })}>
      <label>Category name<input name="name" defaultValue={category?.name} required maxLength={100} /></label>
      <label className="check-label"><input name="active" type="checkbox" defaultChecked={category?.active ?? true} /> Active</label>
    </Editor>}
    {importing && workspace.branch && <ImportCatalog workspace={workspace} close={() => setImporting(false)} />}
  </>
}

function ImportCatalog({ workspace, close }: { workspace: Workspace; close: () => void }) {
  const [csv, setCsv] = useState('')
  const [preview, setPreview] = useState<Preview | null>(null)
  const [filename, setFilename] = useState('')
  const [complete, setComplete] = useState(false)
  const save = useSave()
  const root = '/branches/' + workspace.branch!.id + '/catalog-imports'

  return <Dialog title="Import catalog CSV" close={close} busy={save.busy}>
    <div className="form-stack">
      <p>Preview products and opening stock for {workspace.branch!.name} before applying changes.</p>
      <a className="secondary" href="/catalog-import.csv" download><Download size={16} /> Download CSV template</a>
      <label>CSV file<input type="file" accept=".csv,text/csv" disabled={save.busy} onChange={async event => {
        const file = event.target.files?.[0]
        setCsv(''); setPreview(null); setComplete(false); setFilename(file?.name ?? '')
        if (file) await save.run(async () => {
          if (file.size > 1000000) throw new Error('Choose a CSV file under 1 MB.')
          const contents = await file.text()
          if (contents.length > 250000) throw new Error('This CSV exceeds the character limit.')
          setCsv(contents)
        }, 'File ready to preview')
      }} /></label>
      <Feedback save={save} />
      {preview && <div className="management-note" aria-live="polite">
        <strong>{preview.rowCount} rows · {preview.productsToCreate} new products · {preview.openingBalancesToCreate} opening balances</strong>
        {!!preview.errors.length && <ul>{preview.errors.map(error => <li key={error.row}>Row {error.row} · {error.message}</li>)}</ul>}
      </div>}
      <div className="dialog-actions">
        <button className="secondary" disabled={!csv || save.busy || complete} onClick={() => void save.run(async () => {
          setPreview(await api<Preview>(root + '/preview', 'POST', { csv }))
        }, `Previewed ${filename}`)}>Preview</button>
        <button className="primary" disabled={!preview || !!preview.errors.length || save.busy || complete}
          onClick={() => void save.run(async () => {
            await api(root, 'POST', { csv, digest: preview!.digest })
            setComplete(true)
          }, 'Catalog import applied')}>Apply import</button>
      </div>
    </div>
  </Dialog>
}
