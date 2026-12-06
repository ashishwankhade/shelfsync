import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { BarChart3, Box, ChevronRight, Printer, ReceiptText } from 'lucide-react'
import { api, errorText, methods, money, type Branch, type Report, type Sale, type Staff, type Stock } from '../../shared/api'
import { demoProducts } from '../register/demo'
import { Notice } from '../../shared/components'
import { SaleDetails } from './SaleDetails'

export function Records({ section, branch, demo, currency, sales, balances, user }: {
  section: 'sales' | 'stock' | 'reports'; branch: Branch; demo: boolean; currency: string;
  sales: Sale[]; balances: Record<string, number>; user: Staff
}) {
  const [viewing, setViewing] = useState<string | null>(null)
  const today = new Intl.DateTimeFormat('en-CA', { timeZone: branch.zone, year: 'numeric', month: '2-digit', day: '2-digit' })
    .format(new Date())
  const [state, setState] = useState({ section, offset: 0, low: false, receipt: '', date: today })
  const filters = state.section === section ? state : { section, offset: 0, low: false, receipt: '', date: today }
  const root = '/branches/' + branch.id
  const query = useQuery<Sale[] | Stock[] | Report[]>({
    queryKey: ['records', user.id, branch.id, section, filters],
    queryFn: () => {
      if (section === 'sales') return api<Sale[]>(root + '/sales?' + new URLSearchParams({
        offset: String(filters.offset), ...(filters.receipt && { receipt: filters.receipt }),
      }))
      if (section === 'stock') return api<Stock[]>(root + '/stock?' + new URLSearchParams({ offset: String(filters.offset), low: String(filters.low) }))
      return api<Report[]>('/reports/sales?' + new URLSearchParams({ branch: branch.id, from: filters.date, to: filters.date }))
    },
    enabled: !demo && Boolean(filters.date),
  })
  const rows = demo ? section === 'sales'
    ? sales.filter(sale => !filters.receipt || sale.receipt.toString() === filters.receipt)
    : section === 'stock' ? demoProducts.map(product => ({
      id: product.id, name: product.name, sku: product.sku, quantity: balances[product.id], threshold: 5,
      low_stock: balances[product.id] <= 5,
    })).filter(row => !filters.low || row.low_stock)
    : sales.filter(sale => sale.business_date === filters.date).map(sale => ({
      method: sale.method, business_date: sale.business_date, sales: sale.total, refunds: 0, net_sales: sale.total, sales_count: 1,
    })) : query.data ?? []
  const heading = { sales: ['Sales history', 'Find a completed sale and reprint its receipt.'],
    stock: ['Inventory', 'View stock levels and low-stock items for this branch.'],
    reports: ['Sales reports', 'Review sales and refunds by payment method.'] }[section]
  const Icon = section === 'sales' ? ReceiptText : section === 'stock' ? Box : BarChart3
  const report = section === 'reports' ? rows as Report[] : []

  return <main className="records">
    <div className="page-header"><div><h1>{heading[0]}</h1><p>{heading[1]}</p></div></div>
    <div className="record-filter">
      {section === 'sales' && <label>Receipt number<input type="search" inputMode="numeric" value={filters.receipt}
        placeholder="Search receipt number" onChange={event => setState({ ...filters, offset: 0, receipt: event.target.value.replace(/\D/g, '').slice(0, 16) })} /></label>}
      {section === 'stock' && <label className="check-label"><input type="checkbox" checked={filters.low}
        onChange={event => setState({ ...filters, offset: 0, low: event.target.checked })} /> Low stock only</label>}
      {section === 'reports' && <label>Business date<input type="date" value={filters.date}
        onChange={event => setState({ ...filters, date: event.target.value })} /></label>}
    </div>
    {query.isError && <Notice>{errorText(query.error)}</Notice>}
    {query.isLoading && <p role="status">Loading…</p>}
    {report.length > 0 && <div className="summary-cards">
      {(['sales', 'refunds', 'net_sales'] as const).map((key, index) => <div key={key}><span>{['Sales', 'Refunds', 'Net sales'][index]}</span>
        <strong>{money(report.reduce((total, row) => total + row[key], 0), currency)}</strong></div>)}
    </div>}
    {rows.length > 0 && <div className="table-wrap">
      {section === 'sales' && <table><thead><tr><th>Receipt</th><th>Date</th><th>Payment</th><th>Total</th><th><span className="sr-only">Actions</span></th></tr></thead>
        <tbody>{(rows as Sale[]).map(row => <tr key={row.id}><td><strong>#{row.receipt}</strong></td><td>{row.business_date}</td>
          <td>{methods[row.method]}</td><td>{money(row.total, row.currency)}</td><td>{!demo && <div className="row-actions">
            <button className="secondary" onClick={() => setViewing(row.id)}>View sale</button>
            <a className="secondary" target="_blank" rel="noreferrer" href={'/api/v1' + root + '/sales/' + row.id + '/receipt'}><Printer size={16} /> Receipt</a>
          </div>}</td></tr>)}</tbody></table>}
      {section === 'stock' && <table><thead><tr><th>Product</th><th>SKU</th><th>In stock</th><th>Threshold</th><th>Status</th></tr></thead>
        <tbody>{(rows as Stock[]).map(row => <tr key={row.id}><td><strong>{row.name}</strong></td><td>{row.sku}</td>
          <td>{row.quantity}</td><td>{row.threshold}</td><td><span className={'stock-status' + (row.low_stock ? ' low' : '')}>{row.low_stock ? 'Low stock' : 'In stock'}</span></td></tr>)}</tbody></table>}
      {section === 'reports' && <table><thead><tr><th>Payment</th><th>Transactions</th><th>Sales</th><th>Refunds</th><th>Net sales</th></tr></thead>
        <tbody>{report.map((row, index) => <tr key={row.method + index}><td>{methods[row.method]}</td>
          <td>{row.sales_count}</td><td>{money(row.sales, currency)}</td><td>{money(row.refunds, currency)}</td>
          <td><strong>{money(row.net_sales, currency)}</strong></td></tr>)}</tbody></table>}
    </div>}
    {!query.isLoading && !query.isError && !rows.length && <div className="empty-workspace"><Icon size={30} />
      <h2>{section === 'sales' ? 'No matching sales' : section === 'stock' ? 'No matching stock' : 'No sales for this date'}</h2></div>}
    {!demo && section !== 'reports' && (filters.offset > 0 || rows.length === 100) && <div className="pagination">
      <button className="secondary" disabled={filters.offset === 0}
        onClick={() => setState({ ...filters, offset: filters.offset - 100 })}>Previous</button>
      <span>Page {filters.offset / 100 + 1}</span>
      <button className="secondary" disabled={rows.length < 100}
        onClick={() => setState({ ...filters, offset: filters.offset + 100 })}>Next <ChevronRight size={16} /></button>
    </div>}
    {viewing && <SaleDetails key={viewing} workspace={{ user, branch, branches: [branch] }} branch={branch} id={viewing} close={() => setViewing(null)} />}
  </main>
}
