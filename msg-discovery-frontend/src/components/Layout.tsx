import { Outlet } from 'react-router-dom'
import Header from './Header'
import Sidebar from './Sidebar'
import CypherBar from './CypherBar'

/**
 * App shell: header, nav rail, content, and the always-available Cypher bar at the foot.
 *
 * The Cypher bar lives in the shell rather than on the query page so a question that
 * occurs to you while reading the dashboard can be answered without navigating away and
 * losing your place.
 */
export default function Layout() {
  return (
    <div className="min-h-screen flex flex-col bg-deep-void grid-backdrop print:block print:bg-white">
      <div className="print:hidden">
        <Header />
      </div>
      <div className="flex flex-1 min-h-0 print:block">
        <div className="print:hidden">
          <Sidebar />
        </div>
        <main className="flex-1 min-w-0 overflow-y-auto px-6 py-6 print:overflow-visible print:p-0">
          <Outlet />
        </main>
      </div>
      <div className="print:hidden">
        <CypherBar />
      </div>
    </div>
  )
}
