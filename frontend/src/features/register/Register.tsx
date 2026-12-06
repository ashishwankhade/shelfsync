import { useEffect, useRef, useState, type FormEvent } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { NavLink, useParams } from 'react-router-dom'
import {
  ArrowRight, Barcode, BarChart3, Box, Check, ChevronRight, CircleHelp, Clock3, CreditCard,
  History, LogOut, Minus, Package, Plus, Printer, ReceiptText, Search, ShoppingBag, Store, Tag, Trash2, X,
} from 'lucide-react'
import { api, ApiError, cents, errorText, methods, money, type Branch, type CartLine, type Category,
  type Method, type Product, type Sale, type SaleDetail, type SaleInput, type Shift, type Staff } from '../../shared/api'
import { demoBalances, demoBranch, demoCart, demoCategories, demoProducts, demoShift } from './demo'
import { Brand, Notice } from '../../shared/components'
import { PaymentDialog, ShiftDialog } from './dialogs'
import { Dialog } from '../../shared/Dialog'
import { Records } from '../records/Records'
import { canAccess, Management, managementRoutes } from '../management/Management'
import { CustomerPicker, type CustomerOption } from './CustomerPicker'

type PendingSale = { key: string; input: SaleInput; cart: CartLine[]; customer?: CustomerOption | null }
type Modal = 'payment' | 'open' | 'close' | 'clear' | 'help' | 'cart' | 'customer' | null

function ProductArt({ product, small = false }: { product: Product; small?: boolean }) {
  return <div aria-hidden="true" className={'product-art' + (small ? ' thumb' : '') + (product.art === undefined ? ' generic-art' : '')}
    style={product.art === undefined ? undefined : { backgroundPosition: `${(product.art % 4) * 100 / 3}% ${Math.floor(product.art / 4) * 50}%` }}>
    {product.art === undefined && <Package size={small ? 19 : 40} strokeWidth={1.45} />}
  </div>
}

function Cart({ lines, update, total, subtotal, discount, setDiscount, discountOn, toggleDiscount, currency,
  locked, checkout, clear, label, customer, pickCustomer, discountType, setDiscountType }: {
  lines: CartLine[]; update: (id: string, delta: number) => void; total: number; subtotal: number;
  discount: string; setDiscount: (value: string) => void; discountOn: boolean; toggleDiscount: () => void;
  discountType: 'FIXED' | 'PERCENT'; setDiscountType: (value: 'FIXED' | 'PERCENT') => void;
  customer?: CustomerOption | null; pickCustomer?: () => void; currency: string; locked: boolean; checkout: () => void; clear: () => void; label: string
}) {
  const quantity = lines.reduce((sum, line) => sum + line.quantity, 0)
  return <section className="cart-panel" aria-label="Current sale">
    <div className="cart-heading"><span className="bag-icon"><ShoppingBag size={21} /></span>
      <div><h2>Current sale</h2><p>{quantity} {quantity === 1 ? 'item' : 'items'} in cart</p></div>
      <button className="icon-button discard" aria-label="Clear cart" title="Clear cart" disabled={locked || !lines.length} onClick={clear}><Trash2 size={18} /></button>
    </div>
    {pickCustomer && <button className="cart-customer" type="button" disabled={locked} onClick={pickCustomer}>
      <span>{customer ? customer.name : 'Guest customer'}</span><span>{customer ? 'Change' : 'Select customer'}</span></button>}
    <div className="cart-lines">
      {lines.length === 0 ? <div className="cart-empty"><ShoppingBag size={30} strokeWidth={1.35} />
        <strong>Your cart is empty</strong><p>Scan a barcode or choose a product to start.</p></div> :
      lines.map(({ product, quantity }) => <article className="cart-line" key={product.id}>
        <ProductArt product={product} small />
        <div className="line-main"><strong>{product.name}</strong><span>{money(product.price, currency)} each</span>
          <div className="stepper"><button aria-label={`Remove one ${product.name}`} disabled={locked} onClick={() => update(product.id, -1)}><Minus size={13} /></button>
            <span aria-live="polite">{quantity}</span><button aria-label={`Add one ${product.name}`} disabled={locked} onClick={() => update(product.id, 1)}><Plus size={13} /></button></div>
        </div><strong className="line-price">{money(cents(product.price) * quantity / 100, currency)}</strong>
      </article>)}
    </div>
    <div className="cart-footer">
      <button className="discount-button" onClick={toggleDiscount} disabled={locked || !lines.length}><Tag size={16} />
        {discountOn ? 'Remove discount' : 'Add discount'}{discountOn ? <X size={15} /> : <Plus size={15} />}</button>
      {discountOn && <div className="discount-fields"><label className="discount-field">Discount type
        <select aria-label="Discount type" value={discountType} disabled={locked}
          onChange={event => setDiscountType(event.target.value === 'FIXED' ? 'FIXED' : 'PERCENT')}>
          <option value="PERCENT">Percent</option><option value="FIXED">Fixed amount</option>
        </select></label>
        <label className="discount-field">{discountType === 'PERCENT' ? 'Percent' : 'Amount'}
          <input type="number" min="0" max={discountType === 'PERCENT' ? 100 : subtotal} step="0.01"
            value={discount} disabled={locked} onChange={event => setDiscount(event.target.value)} /></label></div>}
      <div className="total-row muted-row"><span>Subtotal</span><span>{money(subtotal, currency)}</span></div>
      {discountOn && <div className="total-row muted-row"><span>Discount</span><span>−{money(subtotal - total, currency)}</span></div>}
      <div className="total-row total"><span>Total</span><strong>{money(total, currency)}</strong></div>
      <button className="primary pay-button" onClick={checkout} disabled={label === 'Checking sale…' || (!lines.length && label === 'Take payment')}>
        <CreditCard size={19} />{label}<ArrowRight size={19} className="payment-arrow" />
      </button>
    </div>
  </section>
}

export function Register({ user, demo, logout, logoutError }: { user: Staff; demo: boolean; logout: () => void; logoutError: string }) {
  const { view } = useParams()
  const client = useQueryClient()
  const searchRef = useRef<HTMLInputElement>(null)
  const [chosenBranch, setBranch] = useState('')
  const [customer, selectCustomer] = useState<CustomerOption | null>(null)
  const [cart, setCart] = useState<CartLine[]>(demo ? demoCart : [])
  const [discount, setDiscount] = useState('')
  const [discountType, setDiscountType] = useState<'FIXED' | 'PERCENT'>('PERCENT')
  const [discountOn, setDiscountOn] = useState(false)
  const [category, setCategory] = useState('')
  const [search, setSearch] = useState('')
  const [term, setTerm] = useState('')
  const [page, setPage] = useState(0)
  const [modal, setModal] = useState<Modal>(null)
  const [busy, setBusy] = useState(false)
  const [failure, setFailure] = useState('')
  const [flash, setFlash] = useState('')
  const [receipt, setReceipt] = useState<SaleDetail | null>(null)
  const [closed, setClosed] = useState<Shift | null>(null)
  const [demoTill, setDemoTill] = useState<Shift | null>(demo ? demoShift : null)
  const [demoSales, setDemoSales] = useState<Sale[]>([])
  const [balances, setBalances] = useState<Record<string, number>>(demoBalances)
  const [added, setAdded] = useState('')
  const [pending, setPending] = useState<PendingSale | null>(null)

  const branches = useQuery({ queryKey: ['branches', user.id], queryFn: () => api<Branch[]>('/branches'), enabled: !demo })
  const activeBranches = demo ? [demoBranch] : branches.data?.filter(branch => branch.active) ?? []
  const branch = activeBranches.find(location => location.id === chosenBranch) ?? activeBranches[0]
  const root = '/branches/' + branch?.id
  const pendingKey = `shelfsync-sale:${user.id}:${branch?.id}`
  const currency = user.currency
  const cashier = user.role === 'CASHIER'
  const managerRoute = !demo ? managementRoutes.find(route => route.to === view && canAccess(route, user.role)) : undefined
  const section = managerRoute?.to ?? (view === 'sales' || (view === 'stock' && demo) || (view === 'reports' && !cashier) ? view : 'register')

  useEffect(() => {
    if (demo || !branch?.id) return
    const raw = sessionStorage.getItem(pendingKey)
    if (!raw) return
    try {
      const recovered: PendingSale = JSON.parse(raw)
      setPending(recovered)
      setCart(recovered.cart)
      selectCustomer(recovered.customer ?? null)
      if (recovered.input.discount) {
        setDiscountOn(true)
        setDiscount(String(recovered.input.discount.value))
        setDiscountType(recovered.input.discount.type)
      }
      setFailure('A sale is awaiting confirmation. Retry it before starting another sale.')
    } catch {
      sessionStorage.removeItem(pendingKey)
    }
  }, [demo, branch?.id, pendingKey])

  useEffect(() => {
    const timer = window.setTimeout(() => { setTerm(search.trim()); setPage(0) }, 180)
    return () => window.clearTimeout(timer)
  }, [search])

  useEffect(() => {
    if (!flash) return
    const timer = window.setTimeout(() => setFlash(''), 3500)
    return () => window.clearTimeout(timer)
  }, [flash])

  useEffect(() => {
    if (!added) return
    const timer = window.setTimeout(() => setAdded(''), 380)
    return () => window.clearTimeout(timer)
  }, [added])

  const categories = useQuery({ queryKey: ['categories', user.id], queryFn: () => api<Category[]>('/categories'), enabled: !demo })
  const categoryList = demo ? demoCategories : categories.data ?? []
  const products = useQuery({
    queryKey: ['products', user.id, term, category, page],
    queryFn: () => api<Product[]>('/products?' + new URLSearchParams({ q: term, offset: String(page * 100), ...(category && { categoryId: category }) })),
    enabled: !demo && Boolean(branch) && section === 'register',
  })
  const visible = demo ? demoProducts.filter(product => (!category || product.category_id === category) &&
    [product.name, product.sku, product.barcode].some(value => value?.toLowerCase().includes(term.toLowerCase())))
    : products.data ?? []
  const shiftQuery = useQuery({
    queryKey: ['shift', user.id, branch?.id],
    queryFn: async () => {
      try { return await api<Shift>(root + '/shifts/current') } catch (error) {
        if (error instanceof ApiError && error.status === 404) return null
        throw error
      }
    },
    enabled: !demo && Boolean(branch),
  })
  const shift = demo ? demoTill : shiftQuery.data
  const subtotalCents = cart.reduce((sum, line) => sum + cents(line.product.price) * line.quantity, 0)
  const discountValue = discountOn ? Number(discount) : 0
  const limit = discountType === 'PERCENT' ? 100 : subtotalCents / 100
  const validDiscount = Number.isFinite(discountValue) && discountValue >= 0 && discountValue <= limit
    && /^\d+(\.\d{1,2})?$/.test(discount || '0')
  const discountCents = discountType === 'PERCENT' ? Math.round(subtotalCents * discountValue / 100) : cents(discountValue)
  const total = (subtotalCents - (validDiscount ? discountCents : 0)) / 100
  const locked = busy || Boolean(pending)

  function show(next: Modal) {
    setFailure('')
    setModal(next)
  }

  function focusSearch() {
    searchRef.current?.focus()
    searchRef.current?.select()
  }

  useEffect(() => {
    function shortcut(event: KeyboardEvent) {
      if (modal || receipt || closed || section !== 'register') return
      if (event.key === 'F2' || (event.key === '/' && !['INPUT', 'TEXTAREA', 'SELECT'].includes((event.target as HTMLElement)?.tagName))) {
        event.preventDefault()
        focusSearch()
      }
    }
    window.addEventListener('keydown', shortcut)
    return () => window.removeEventListener('keydown', shortcut)
  }, [modal, receipt, closed, section])

  function addProduct(product: Product) {
    if (locked) return
    if (demo && (cart.find(line => line.product.id === product.id)?.quantity ?? 0) >= balances[product.id]) {
      setFlash('No more stock is available for this product.')
      return
    }
    setCart(current => {
      const found = current.find(line => line.product.id === product.id)
      return found ? current.map(line => line === found ? { ...line, quantity: line.quantity + 1 } : line)
        : [...current, { product, quantity: 1 }]
    })
    setAdded(product.id)
    setFlash(`${product.name} added`)
  }

  function adjust(id: string, delta: number) {
    if (locked) return
    if (delta > 0 && demo && (cart.find(line => line.product.id === id)?.quantity ?? 0) >= balances[id]) {
      setFlash('No more stock is available for this product.')
      return
    }
    setCart(current => current.map(line => line.product.id === id ? { ...line, quantity: line.quantity + delta } : line)
      .filter(line => line.quantity > 0))
  }

  async function scan(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const value = search.trim()
    if (!value || locked) return
    try {
      const results = demo ? demoProducts : await api<Product[]>('/products?' + new URLSearchParams({ q: value }))
      const product = results.find(item => item.barcode === value) ?? results.find(item => item.sku.toLowerCase() === value.toLowerCase())
      if (product) { addProduct(product); setSearch(''); setTerm(''); focusSearch() }
      else if (results.length === 1 && !demo) { addProduct(results[0]); setSearch(''); setTerm(''); focusSearch() }
      else if (demo && visible.length === 1) { addProduct(visible[0]); setSearch(''); setTerm(''); focusSearch() }
      else setFlash('Choose a matching product or scan another barcode.')
    } catch (error) { setFlash(errorText(error)) }
  }

  function checkout() {
    if (busy) return
    if (pending) { void saveSale(pending); return }
    if (!branch || (!demo && shiftQuery.isPending)) return
    if (!shift) { show('open'); return }
    if (!cart.length) return
    if (!validDiscount) {
      setFailure(discountType === 'PERCENT' ? 'Enter a percentage from 0 to 100 with up to two decimals.'
        : 'Enter an amount no greater than the subtotal, with up to two decimals.')
      return
    }
    show('payment')
  }

  function finishSale(result: SaleDetail) {
    setCart([]); selectCustomer(null); setDiscount(''); setDiscountOn(false); setPending(null); setModal(null); setFailure('')
    setReceipt(result)
    void client.invalidateQueries({ queryKey: ['shift'] })
    void client.invalidateQueries({ queryKey: ['records'] })
  }

  async function saveSale(request: PendingSale) {
    if (busy || !branch) return
    setBusy(true)
    setFailure('')
    if (!demo) sessionStorage.setItem(pendingKey, JSON.stringify(request))
    try {
      if (demo) {
        if (!demoTill) throw new ApiError(409, 'Open a shift before checking out.')
        const method = request.input.method
        const sale: Sale = { id: request.key, receipt: 1042 + demoSales.length, total, method, currency,
          business_date: new Date().toISOString().slice(0, 10), cash_change: method === 'CASH' ? (cents(request.input.tendered!) - cents(total)) / 100 : undefined }
        let remainingCents = cents(total)
        const lines = cart.map(({ product, quantity }, index) => {
          const net = index === cart.length - 1 ? remainingCents :
            Math.round(cents(total) * cents(product.price) * quantity / Math.max(1, subtotalCents))
          remainingCents -= net
          return { id: product.id, name: product.name, sku: product.sku, price: product.price, quantity, net: net / 100 }
        })
        setDemoSales(current => [sale, ...current])
        setBalances(current => ({ ...current, ...Object.fromEntries(cart.map(line => [line.product.id, current[line.product.id] - line.quantity])) }))
        setDemoTill({ ...demoTill, expectedCash: (cents(demoTill.expectedCash) + (method === 'CASH' ? cents(total) : 0)) / 100 })
        finishSale({ sale, lines })
      } else {
        const result = await api<SaleDetail>(root + '/sales', 'POST', request.input, request.key)
        sessionStorage.removeItem(pendingKey)
        finishSale(result)
      }
    } catch (error) {
      const rejected = error instanceof ApiError && (error.status === 400 || error.status === 409)
      if (!demo && (!(error instanceof ApiError) || error.status >= 500 || (pending && !rejected))) {
        setPending(request)
        setModal(null)
        setFailure('Sale status is unconfirmed. Retry the same payment to check the result.')
      } else {
        if (!demo) sessionStorage.removeItem(pendingKey)
        setPending(null)
        setFailure(errorText(error))
        if (error instanceof ApiError && error.status === 409) void products.refetch()
      }
    } finally { setBusy(false) }
  }

  function takePayment(method: Method, cash?: number) {
    if (!shift) return
    const input: SaleInput = {
      shiftId: shift.shift.id, method, tendered: cash, customerId: customer?.id,
      lines: cart.map(({ product, quantity }) => ({ productId: product.id, quantity, expectedPrice: product.price })),
      ...(discountValue > 0 && { discount: { type: discountType, value: discountValue } }),
    }
    void saveSale({ key: crypto.randomUUID(), input, cart, customer })
  }

  async function saveShift(amount: number, note: string) {
    if (busy || !branch) return
    setBusy(true)
    setFailure('')
    try {
      if (modal === 'close' && shift) {
        const result = demo ? { ...shift, shift: { ...shift.shift, counted: amount, difference: amount - shift.expectedCash } }
          : await api<Shift>(root + '/shifts/' + shift.shift.id + '/close', 'POST', { counted: amount, note })
        setDemoTill(null)
        setClosed(result)
        client.setQueryData(['shift', user.id, branch.id], null)
      } else {
        const result = demo ? { ...demoShift, shift: { ...demoShift.shift, opening: amount }, expectedCash: amount }
          : await api<Shift>(root + '/shifts', 'POST', { opening: amount })
        if (demo) setDemoTill(result)
        else client.setQueryData(['shift', user.id, branch.id], result)
        setFlash('Shift opened')
      }
      setModal(null)
    } catch (error) { setFailure(errorText(error)) } finally { setBusy(false) }
  }

  function print(detail: SaleDetail) {
    if (!demo) {
      window.open('/api/v1' + root + '/sales/' + detail.sale.id + '/receipt', '_blank', 'noopener,noreferrer')
      return
    }
    window.print()
  }

  const cartProps = {
    lines: cart, update: adjust, total, subtotal: subtotalCents / 100, discount, setDiscount,
    discountOn, discountType, setDiscountType, toggleDiscount: () => { setDiscountOn(!discountOn); setDiscount('') }, currency, locked,
    customer, pickCustomer: demo ? undefined : () => show('customer'),
    checkout, clear: () => show('clear'),
    label: pending ? (busy ? 'Checking sale…' : 'Retry same sale') : !shift ? 'Open shift' : 'Take payment',
  }
  const nav = [
    { to: 'register', label: 'Register', icon: ShoppingBag }, { to: 'sales', label: 'Sales history', icon: History },
    ...(!cashier ? [{ to: 'reports', label: 'Reports', icon: BarChart3 }] : []),
    ...(demo ? [{ to: 'stock', label: 'Inventory', icon: Box }] : managementRoutes.filter(route => canAccess(route, user.role))),
  ]

  return <div className="shell">
    <aside className="sidebar">
      <div className="sidebar-top"><Brand /></div>
      <nav aria-label="Workspace">{nav.map(({ to, label, icon: Icon }) =>
        <NavLink className={() => 'nav-link' + (section === to ? ' active' : '')} aria-label={label} title={label} key={to} to={'/' + to}>
          <Icon size={19} strokeWidth={1.8} /><span>{label}</span>{section === to && <ChevronRight className="nav-chevron" size={15} />}
        </NavLink>)}</nav>
      <div className="sidebar-bottom">
        <button className="nav-link" aria-label="Keyboard shortcuts" title="Keyboard shortcuts" onClick={() => show('help')}><CircleHelp size={19} /><span>Keyboard shortcuts</span></button>
        <div className="profile"><span className="avatar">{user.name.trim().split(/\s+/).slice(0, 2).map(part => part[0]).join('')}</span>
          <div><strong>{user.name}</strong><small>{demo ? 'Demo workspace' : user.role.toLowerCase()}</small></div>
          <button className="icon-button" aria-label={demo ? 'Exit demo' : 'Sign out'} title={demo ? 'Exit demo' : 'Sign out'} disabled={busy}
            onClick={logout}><LogOut size={17} /></button></div>
      </div>
    </aside>
    <div className="frame">
      <header className="topbar">
        <div className="location"><Store size={19} /><div className="branch-picker"><span>{user.business_name}</span>
          <select aria-label="Branch" value={branch?.id ?? ''} disabled={activeBranches.length < 2 || Boolean(cart.length) || locked}
            onChange={event => { setBranch(event.target.value); setFailure('') }}>
            {!branch && <option value="">Select branch</option>}
            {activeBranches.map(location => <option key={location.id} value={location.id}>{location.name}</option>)}
          </select></div></div>
        <div className="top-actions">{demo && <span className="demo-pill">Demo mode</span>}
          <button className={'shift-button ' + (shift ? 'shift-open' : '')} disabled={!branch || locked || (Boolean(shift) && Boolean(cart.length))}
            title={shift && cart.length ? 'Finish or clear the current sale before closing the shift' : undefined}
            onClick={() => { if (!demo) void shiftQuery.refetch(); show(shift ? 'close' : 'open') }}>
            {shift ? <span className="status-dot" /> : <Clock3 size={16} />}{shift ? 'Shift open' : 'Open shift'}
          </button></div>
      </header>
      {logoutError && <div className="workspace-banner"><Notice>{logoutError}</Notice></div>}
      {branches.isError && <div className="workspace-banner"><Notice>{errorText(branches.error)}</Notice></div>}
      {!demo && branches.isSuccess && !branch && !managerRoute && <main className="empty-workspace"><Store size={34} /><h1>No active branch</h1>
        <p>Ask the business owner to create a branch or assign you to one.</p></main>}
      {section === 'register' && (branch || demo) && <main className="register-content">
        <section className="catalog">
          <div className="page-header"><div><h1>Point of sale</h1><p>Scan or select products to start a sale.</p></div>
            <NavLink className="secondary history-link" to="/sales"><ReceiptText size={17} /> Sales history</NavLink></div>
          <form className="product-search" role="search" onSubmit={scan}>
            <Search size={21} aria-hidden="true" /><input ref={searchRef} aria-label="Search products" placeholder="Search name, SKU or barcode"
              value={search} onChange={event => setSearch(event.target.value.slice(0, 200))} />
            {search && <button type="button" className="icon-button" aria-label="Clear search" onClick={() => { setSearch(''); focusSearch() }}><X size={17} /></button>}
            <button type="button" className="scan-button" onClick={focusSearch}><Barcode size={18} /><span>Scan</span><kbd>F2</kbd></button>
          </form>
          <div className="category-list" aria-label="Product categories">
            <button aria-pressed={!category} className={!category ? 'selected' : ''} onClick={() => { setCategory(''); setPage(0) }}>All products</button>
            {categoryList.map(item => <button key={item.id} aria-pressed={category === item.id} className={category === item.id ? 'selected' : ''}
              onClick={() => { setCategory(item.id); setPage(0) }}>{item.name}</button>)}
          </div>
          {failure && modal !== 'payment' && modal !== 'open' && modal !== 'close' && <Notice>{failure}</Notice>}
          {shiftQuery.isError && <Notice>{errorText(shiftQuery.error)}</Notice>}
          <div className="grid-heading"><h2>Products</h2><span>{visible.length} {visible.length === 1 ? 'product' : 'products'}</span></div>
          {products.isLoading && <div className="loading-grid" role="status">Loading products…</div>}
          {products.isError && <Notice>{errorText(products.error)}</Notice>}
          {!products.isLoading && !products.isError && visible.length === 0 && <div className="empty-workspace"><Package size={30} /><h2>No products found</h2>
            <p>{search ? 'Try a different name, SKU or barcode.' : 'Add products to the business catalog to get started.'}</p></div>}
          <div className="products">
            {visible.map(product => <article className={'product-card' + (added === product.id ? ' product-added' : '')} key={product.id}>
              <ProductArt product={product} />
              <div className="product-description">
                <h3>{product.name}</h3><p>{product.unit ?? product.sku}</p>
                <div className="product-bottom"><strong>{money(product.price, currency)}</strong>
                  <button className="add-button" aria-label={'Add ' + product.name} onClick={() => addProduct(product)}
                    disabled={locked || (demo && balances[product.id] <= 0)}>
                    {added === product.id ? <Check size={19} /> : <Plus size={19} />}
                  </button></div>
              </div>
            </article>)}
          </div>
          {!demo && (page > 0 || visible.length === 100) && <div className="pagination">
            <button className="secondary" disabled={page === 0} onClick={() => setPage(page - 1)}>Previous</button>
            <span>Page {page + 1}</span><button className="secondary" disabled={visible.length < 100} onClick={() => setPage(page + 1)}>Next</button></div>}
        </section>
        <aside className="cart-column"><Cart {...cartProps} /></aside>
        <button className="primary mobile-cart" onClick={() => show('cart')}><ShoppingBag size={20} /> View cart
          <strong>{money(total, currency)}</strong><ArrowRight size={19} /></button>
      </main>}
      {managerRoute && <Management view={managerRoute.to} workspace={{ user, branch, branches: branches.data ?? [] }} />}
      {!managerRoute && (section === 'sales' || section === 'stock' || section === 'reports') && branch &&
        <Records section={section} branch={branch} demo={demo} currency={currency} sales={demoSales} balances={balances} user={user} />}
    </div>
    {flash && <div className="toast" role="status"><Check size={17} />{flash}</div>}
    {modal === 'customer' && <CustomerPicker user={user.id} selected={customer} close={() => show(null)} choose={option => {
      selectCustomer(option)
      show(null)
    }} />}
    {modal === 'cart' && <Dialog title="Cart" close={() => setModal(null)}><Cart {...cartProps} /></Dialog>}
    {modal === 'payment' && <PaymentDialog total={total} currency={currency} busy={busy} failure={failure}
      close={() => show(null)} confirm={takePayment} />}
    {(modal === 'open' || modal === 'close') && <ShiftDialog closing={modal === 'close'} shift={shift} currency={currency} busy={busy}
      failure={failure} close={() => show(null)} submit={(amount, note) => void saveShift(amount, note)} />}
    {modal === 'clear' && <Dialog title="Clear this cart?" close={() => show(null)}><p>All items and discounts will be removed from the current sale.</p>
      <div className="dialog-actions"><button className="secondary" onClick={() => show(null)}>Keep cart</button>
        <button className="danger-button" onClick={() => { setCart([]); selectCustomer(null); setDiscountOn(false); setDiscount(''); show(null) }}>Clear cart</button></div></Dialog>}
    {modal === 'help' && <Dialog title="Keyboard shortcuts" close={() => show(null)}>
      <div className="shortcut"><span>Focus product search</span><span><kbd>F2</kbd> <kbd>/</kbd></span></div>
      <div className="shortcut"><span>Add a matching barcode or SKU</span><kbd>Enter</kbd></div>
      <div className="shortcut"><span>Close a dialog</span><kbd>Esc</kbd></div>
    </Dialog>}
    {receipt && <Dialog title="Sale complete" close={() => setReceipt(null)}>
      <div className="receipt-print"><div className="completion-icon"><Check size={27} /></div>
        <div className="payment-total"><span>Receipt #{receipt.sale.receipt}{demo ? ' · Demo' : ''}</span><strong>{money(receipt.sale.total, currency)}</strong></div>
        {receipt.lines.map(line => <div key={line.id} className="total-row receipt-line"><span>{line.quantity} × {line.name}</span><span>{money(line.net, currency)}</span></div>)}
        {receipt.sale.cash_change != null && <div className="total-row muted-row"><span>Change due</span><span>{money(receipt.sale.cash_change, currency)}</span></div>}
        <div className="total-row muted-row"><span>Payment</span><span>{methods[receipt.sale.method]}</span></div></div>
      <div className="dialog-actions"><button className="secondary" onClick={() => print(receipt)}><Printer size={17} /> Print receipt</button>
        <button className="primary" onClick={() => { setReceipt(null); window.setTimeout(focusSearch, 0) }}>New sale <ArrowRight size={17} /></button></div>
    </Dialog>}
    {closed && <Dialog title="Shift closed" close={() => setClosed(null)}>
      <div className="completion-icon"><Check size={27} /></div>
      <div className="total-row receipt-line"><span>Expected cash</span><strong>{money(closed.expectedCash, currency)}</strong></div>
      <div className="total-row receipt-line"><span>Counted cash</span><strong>{money(closed.shift.counted ?? 0, currency)}</strong></div>
      <div className="total-row receipt-line"><span>Difference</span><strong>{money(closed.shift.difference ?? 0, currency)}</strong></div>
      <div className="dialog-actions"><button className="primary" onClick={() => setClosed(null)}>Done</button></div>
    </Dialog>}
  </div>
}
