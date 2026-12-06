import { Link } from 'react-router-dom'
import { ArrowRight, Barcode, Boxes, ChartNoAxesCombined, ShoppingBag } from 'lucide-react'
import { Brand } from '../../shared/components'

const features = [
  { icon: Barcode, title: 'Fast checkout', body: 'Scan products, take payment, and print a receipt from one register.' },
  { icon: Boxes, title: 'Track every shelf', body: 'See stock by branch and trace changes from receiving through a sale or return.' },
  { icon: ChartNoAxesCombined, title: 'Close with clarity', body: 'Review sales and reconcile expected cash against the amount in the drawer.' },
]

export function Home({ signedIn }: { signedIn: boolean }) {
  return <div className="home">
    <header className="home-header"><Link to="/" aria-label="ShelfSync home"><Brand /></Link>
      <div className="home-actions"><Link className="secondary" to={signedIn ? '/register' : '/sign-in'}>{signedIn ? 'Open register' : 'Sign in'}</Link>
        <Link className="primary" to="/demo" reloadDocument>Try demo <ArrowRight size={16} /></Link></div></header>
    <main>
      <section className="home-hero">
        <div><h1>Run your shop.<br /><span>Know your stock.</span></h1>
          <p>ShelfSync brings checkout, branch inventory, and shift reconciliation into one workspace for independent retailers.</p>
          <div className="home-actions"><Link className="primary" to="/demo" reloadDocument>Try the register <ArrowRight size={18} /></Link>
            <a className="back-link" href="#workflows">Explore workflows</a></div></div>
        <div className="home-visual" aria-hidden="true">
          <div className="home-photos">{[0, 2, 4, 6].map(index => <div key={index} className="product-art"
            style={{ backgroundPosition: `${index % 4 * 100 / 3}% ${Math.floor(index / 4) * 50}%` }} />)}</div>
          <div className="home-visual-label"><span className="bag-icon"><ShoppingBag size={19} /></span><strong>ShelfSync register</strong></div>
        </div>
      </section>
      <section id="workflows" className="home-features" aria-label="What ShelfSync does">
        {features.map(({ icon: Icon, title, body }) => <article key={title}><Icon size={23} /><h2>{title}</h2><p>{body}</p></article>)}
      </section>
    </main>
    <footer className="home-footer"><Brand /><Link to={signedIn ? '/register' : '/sign-in'}>{signedIn ? 'Open workspace' : 'Sign in to your workspace'}</Link></footer>
  </div>
}
