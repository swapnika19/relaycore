
import { useCallback, useEffect, useMemo, useState } from 'react'
import {
  AlertCircle, ArrowDownToLine,
  BookOpen, CheckCircle2, Clock3, Code2, LayoutDashboard,
  Menu, Plus, RadioTower, RefreshCw, Search, Settings,
  ShieldCheck, Webhook, X, Zap, Loader2,
  Eye, ChevronDown
} from 'lucide-react'

type Page =
    | 'Overview'
    | 'Receivers'
    | 'Events'
    | 'Deliveries'
    | 'Failed Deliveries'
    | 'API Documentation'
    | 'Settings'

type Receiver = {
  id: number
  url: string
  event_type: string
  active: boolean
}

type EventRecord = {
  id: number
  type: string
  payload: string
  idempotency_key: string
}

type Delivery = {
  id: number
  event_id: number
  receiver_id: number
  status: string
  attempt_count: number
}

type Attempt = {
  id: number
  delivery_id: number
  response_code: number | null
  error: string | null
  duration_ms: number | null
  created_at: string
}

type DeliveryDetails = {
  delivery: Record<string, unknown>
  attempts: Attempt[]
}

async function api<T>(path: string, options?: RequestInit): Promise<T> {
  const response = await fetch(`/api${path}`, {
    ...options,
    headers: {
      'Content-Type': 'application/json',
      ...options?.headers,
    },
  })

  if (!response.ok) {
    const message = await response.text()
    throw new Error(message || `Request failed: ${response.status}`)
  }

  if (response.status === 204) return undefined as T
  return response.json()
}

const navigation = [
  { label: 'Overview' as Page, icon: LayoutDashboard },
  { label: 'Receivers' as Page, icon: RadioTower },
  { label: 'Events' as Page, icon: Zap },
  { label: 'Deliveries' as Page, icon: ArrowDownToLine },
  { label: 'Failed Deliveries' as Page, icon: AlertCircle },
  { label: 'API Documentation' as Page, icon: BookOpen },
  { label: 'Settings' as Page, icon: Settings },
]

const descriptions: Record<Page, string> = {
  Overview: 'Monitor your webhook infrastructure and delivery activity.',
  Receivers: 'Manage the endpoints that receive your events.',
  Events: 'Inspect events ingested by your platform.',
  Deliveries: 'Track delivery attempts across your receivers.',
  'Failed Deliveries': 'Review dead-letter deliveries and replay them.',
  'API Documentation': 'Integrate your application with RelayCore.',
  Settings: 'Manage your workspace configuration.',
}

function StatusBadge({ status }: { status: string }) {
  const normalized = status.toUpperCase()
  const styles: Record<string, string> = {
    SUCCEEDED: 'bg-emerald-400/10 text-emerald-400 border-emerald-400/20',
    SUCCESS: 'bg-emerald-400/10 text-emerald-400 border-emerald-400/20',
    PENDING: 'bg-amber-400/10 text-amber-400 border-amber-400/20',
    PROCESSING: 'bg-blue-400/10 text-blue-400 border-blue-400/20',
    FAILED: 'bg-rose-400/10 text-rose-400 border-rose-400/20',
    DEAD: 'bg-slate-400/10 text-slate-400 border-slate-400/20',
  }

  return (
      <span className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-1 text-xs ${styles[normalized] || 'border-slate-700 text-slate-300'}`}>
      <span className="h-1.5 w-1.5 rounded-full bg-current" />
        {normalized}
    </span>
  )
}

function App() {
  const [activePage, setActivePage] = useState<Page>('Overview')
  const [receivers, setReceivers] = useState<Receiver[]>([])
  const [events, setEvents] = useState<EventRecord[]>([])
  const [deliveries, setDeliveries] = useState<Delivery[]>([])
  const [loading, setLoading] = useState(true)
  const [refreshing, setRefreshing] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [search, setSearch] = useState('')
  const [statusFilter, setStatusFilter] = useState('All statuses')
  const [sidebarOpen, setSidebarOpen] = useState(false)

  const [showReceiverForm, setShowReceiverForm] = useState(false)
  const [receiverUrl, setReceiverUrl] = useState('')
  const [receiverSecret, setReceiverSecret] = useState('')
  const [receiverEventType, setReceiverEventType] = useState('')
  const [savingReceiver, setSavingReceiver] = useState(false)

  const [replaying, setReplaying] = useState<number | null>(null)
  const [selectedDelivery, setSelectedDelivery] = useState<number | null>(null)
  const [details, setDetails] = useState<DeliveryDetails | null>(null)
  const [detailsLoading, setDetailsLoading] = useState(false)

  const loadData = useCallback(async (quiet = false) => {
    if (quiet) setRefreshing(true)
    else setLoading(true)

    setError('')

    try {
      const [r, e, d] = await Promise.all([
        api<Receiver[]>('/receivers'),
        api<EventRecord[]>('/events'),
        api<Delivery[]>('/deliveries'),
      ])

      setReceivers(r)
      setEvents(e)
      setDeliveries(d)
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to load backend data.')
    } finally {
      setLoading(false)
      setRefreshing(false)
    }
  }, [])

  useEffect(() => {
    void loadData()
  }, [loadData])

  const receiverMap = useMemo(
      () => new Map(receivers.map(r => [r.id, r])),
      [receivers]
  )

  const eventMap = useMemo(
      () => new Map(events.map(e => [e.id, e])),
      [events]
  )

  const succeeded = deliveries.filter(d => d.status.toUpperCase() === 'SUCCEEDED').length
  const pending = deliveries.filter(d => d.status.toUpperCase() === 'PENDING').length
  const dead = deliveries.filter(d => d.status.toUpperCase() === 'DEAD').length
  const failed = deliveries.filter(d => ['FAILED', 'DEAD'].includes(d.status.toUpperCase())).length
  const successRate = deliveries.length ? Math.round(succeeded / deliveries.length * 100) : 0

  const filteredDeliveries = useMemo(() => deliveries.filter(d => {
    const event = eventMap.get(d.event_id)
    const receiver = receiverMap.get(d.receiver_id)
    const text = `${d.id} ${d.event_id} ${d.receiver_id} ${event?.type || ''} ${receiver?.url || ''}`.toLowerCase()

    const matchesSearch = text.includes(search.toLowerCase())
    const matchesStatus = statusFilter === 'All statuses' ||
        d.status.toUpperCase() === statusFilter.toUpperCase()
    const matchesPage = activePage !== 'Failed Deliveries' ||
        ['FAILED', 'DEAD'].includes(d.status.toUpperCase())

    return matchesSearch && matchesStatus && matchesPage
  }), [deliveries, eventMap, receiverMap, search, statusFilter, activePage])

  const filteredReceivers = receivers.filter(r =>
      `${r.id} ${r.url} ${r.event_type}`.toLowerCase().includes(search.toLowerCase())
  )

  const filteredEvents = events.filter(e =>
      `${e.id} ${e.type} ${e.payload} ${e.idempotency_key}`.toLowerCase().includes(search.toLowerCase())
  )

  async function openDetails(id: number) {
    setSelectedDelivery(id)
    setDetails(null)
    setDetailsLoading(true)
    setError('')

    try {
      const result = await api<DeliveryDetails>(`/deliveries/${id}/details`)
      setDetails(result)
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not load delivery details.')
      setSelectedDelivery(null)
    } finally {
      setDetailsLoading(false)
    }
  }

  async function addReceiver(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setSavingReceiver(true)
    setError('')
    setNotice('')

    try {
      await api('/receivers', {
        method: 'POST',
        body: JSON.stringify({
          url: receiverUrl,
          secret: receiverSecret,
          eventType: receiverEventType,
        }),
      })

      setReceiverUrl('')
      setReceiverSecret('')
      setReceiverEventType('')
      setShowReceiverForm(false)
      setNotice('Receiver registered successfully.')
      await loadData(true)
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not register receiver.')
    } finally {
      setSavingReceiver(false)
    }
  }

  async function replayDelivery(id: number) {
    setReplaying(id)
    setError('')
    setNotice('')

    try {
      await api(`/deliveries/${id}/replay`, { method: 'POST' })
      setNotice(`Delivery #${id} queued for replay.`)
      await loadData(true)
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Replay failed.')
    } finally {
      setReplaying(null)
    }
  }

  function SearchBox() {
    return (
        <div className="relative w-full sm:w-64">
          <Search size={15} className="absolute left-3 top-1/2 -translate-y-1/2 text-slate-500" />
          <input
              value={search}
              onChange={e => setSearch(e.target.value)}
              placeholder="Search records..."
              className="w-full rounded-lg border border-slate-700 bg-[#0b1220] py-2 pl-9 pr-3 text-sm text-white outline-none placeholder:text-slate-500 focus:border-blue-500"
          />
        </div>
    )
  }

  function DeliveryTable() {
    return (
        <div className="overflow-hidden rounded-xl border border-slate-800 bg-[#101827]">
          <div className="flex flex-col gap-3 border-b border-slate-800 p-4 sm:flex-row sm:items-center sm:justify-between">
            <div>
              <h2 className="font-semibold text-white">Delivery records</h2>
              <p className="mt-1 text-xs text-slate-500">Live records from RelayCore backend</p>
            </div>
            <div className="flex flex-wrap gap-2">
              <SearchBox />
              <select
                  value={statusFilter}
                  onChange={e => setStatusFilter(e.target.value)}
                  className="rounded-lg border border-slate-700 bg-[#0b1220] px-3 py-2 text-sm text-slate-300"
              >
                <option>All statuses</option>
                <option value="SUCCEEDED">Succeeded</option>
                <option value="PENDING">Pending</option>
                <option value="FAILED">Failed</option>
                <option value="DEAD">Dead</option>
              </select>
            </div>
          </div>

          <div className="overflow-x-auto">
            <table className="w-full min-w-[850px] text-left text-sm">
              <thead className="bg-[#0d1523] text-xs uppercase tracking-wider text-slate-500">
              <tr>
                <th className="px-5 py-3">Delivery</th>
                <th className="px-5 py-3">Event</th>
                <th className="px-5 py-3">Receiver</th>
                <th className="px-5 py-3">Status</th>
                <th className="px-5 py-3">Attempts</th>
                <th className="px-5 py-3">Actions</th>
              </tr>
              </thead>
              <tbody className="divide-y divide-slate-800">
              {filteredDeliveries.map(d => {
                const event = eventMap.get(d.event_id)
                const receiver = receiverMap.get(d.receiver_id)
                const isDead = d.status.toUpperCase() === 'DEAD'

                return (
                    <tr key={d.id} className="hover:bg-white/[0.025]">
                      <td className="px-5 py-4 font-mono text-xs text-blue-400">#{d.id}</td>
                      <td className="px-5 py-4 text-slate-200">{event?.type || `Event #${d.event_id}`}</td>
                      <td className="max-w-xs truncate px-5 py-4 text-slate-400">{receiver?.url || `Receiver #${d.receiver_id}`}</td>
                      <td className="px-5 py-4"><StatusBadge status={d.status} /></td>
                      <td className="px-5 py-4 text-slate-300">{d.attempt_count}</td>
                      <td className="px-5 py-4">
                        <div className="flex items-center gap-2">
                          <button
                              onClick={() => void openDetails(d.id)}
                              className="inline-flex items-center gap-1.5 rounded-lg border border-slate-700 px-3 py-1.5 text-xs text-slate-300 hover:border-blue-500 hover:text-blue-400"
                          >
                            <Eye size={13} /> Details
                          </button>
                          {isDead && (
                              <button
                                  onClick={() => void replayDelivery(d.id)}
                                  disabled={replaying === d.id}
                                  className="rounded-lg border border-blue-500/30 px-3 py-1.5 text-xs text-blue-400 hover:bg-blue-500/10 disabled:opacity-50"
                              >
                                {replaying === d.id ? 'Replaying...' : 'Replay'}
                              </button>
                          )}
                        </div>
                      </td>
                    </tr>
                )
              })}
              {filteredDeliveries.length === 0 && (
                  <tr><td colSpan={6} className="px-5 py-12 text-center text-slate-500">No matching deliveries.</td></tr>
              )}
              </tbody>
            </table>
          </div>
          <div className="border-t border-slate-800 px-5 py-3 text-xs text-slate-500">
            Showing {filteredDeliveries.length} of {deliveries.length} backend records
          </div>
        </div>
    )
  }

  function Overview() {
    const metrics = [
      { label: 'Total events', value: events.length, icon: Zap, color: 'text-blue-400' },
      { label: 'Successful deliveries', value: succeeded, icon: CheckCircle2, color: 'text-emerald-400' },
      { label: 'Pending deliveries', value: pending, icon: Clock3, color: 'text-amber-400' },
      { label: 'Failed / dead', value: failed, icon: AlertCircle, color: 'text-rose-400' },
    ]

    return (
        <div className="space-y-6">
          <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
            {metrics.map(m => {
              const Icon = m.icon
              return (
                  <div key={m.label} className="rounded-xl border border-slate-800 bg-[#101827] p-5">
                    <div className="flex items-center justify-between">
                      <span className="text-sm text-slate-400">{m.label}</span>
                      <Icon size={19} className={m.color} />
                    </div>
                    <div className="mt-4 text-3xl font-semibold text-white">{m.value.toLocaleString()}</div>
                    <p className="mt-1 text-xs text-slate-500">From current backend records</p>
                  </div>
              )
            })}
          </div>

          <div className="grid gap-4 xl:grid-cols-3">
            <div className="rounded-xl border border-slate-800 bg-[#101827] p-5 xl:col-span-2">
              <h2 className="font-semibold text-white">Infrastructure overview</h2>
              <p className="mt-1 text-xs text-slate-500">Current backend resource counts</p>
              <div className="mt-5 grid grid-cols-2 gap-4">
                {[
                  ['Registered receivers', receivers.length],
                  ['Active receivers', receivers.filter(r => r.active).length],
                  ['Events returned by API', events.length],
                  ['Delivery records returned', deliveries.length],
                ].map(([label, value]) => (
                    <div key={String(label)} className="rounded-lg border border-slate-800 bg-[#0b1220] p-4">
                      <p className="text-2xl font-semibold text-white">{value}</p>
                      <p className="mt-1 text-xs text-slate-500">{label}</p>
                    </div>
                ))}
              </div>
            </div>

            <div className="rounded-xl border border-slate-800 bg-[#101827] p-5">
              <h2 className="font-semibold text-white">Delivery health</h2>
              <div className="flex items-center justify-center py-6">
                <div className="flex h-36 w-36 items-center justify-center rounded-full"
                     style={{ background: `conic-gradient(#34d399 0% ${successRate}%, #263449 ${successRate}% 100%)` }}>
                  <div className="flex h-24 w-24 flex-col items-center justify-center rounded-full bg-[#101827]">
                    <span className="text-2xl font-semibold text-white">{successRate}%</span>
                    <span className="text-[10px] text-slate-500">Success rate</span>
                  </div>
                </div>
              </div>
              <div className="space-y-3 text-xs text-slate-400">
                <p className="flex justify-between">Succeeded <span>{succeeded}</span></p>
                <p className="flex justify-between">Pending <span>{pending}</span></p>
                <p className="flex justify-between">Dead <span>{dead}</span></p>
              </div>
            </div>
          </div>

          <DeliveryTable />

          <div className="rounded-xl border border-blue-500/20 bg-blue-500/[0.06] p-4">
            <div className="flex gap-3">
              <ShieldCheck size={20} className="text-blue-400" />
              <div>
                <h3 className="text-sm font-medium text-blue-300">RelayCore delivery infrastructure</h3>
                <p className="mt-1 text-sm text-slate-400">
                  Asynchronous webhook delivery, HMAC-SHA256 signing, retry handling,
                  dead-letter processing and manual replay.
                </p>
              </div>
            </div>
          </div>
        </div>
    )
  }

  function ReceiversPage() {
    return (
        <div className="space-y-4">
          {showReceiverForm && (
              <form onSubmit={addReceiver} className="rounded-xl border border-slate-800 bg-[#101827] p-5">
                <div className="mb-4 flex justify-between">
                  <h2 className="font-semibold text-white">Register receiver</h2>
                  <button type="button" onClick={() => setShowReceiverForm(false)}><X size={18} /></button>
                </div>
                <div className="grid gap-4 md:grid-cols-2">
                  <label className="text-xs text-slate-400">Receiver URL
                    <input required type="url" value={receiverUrl} onChange={e => setReceiverUrl(e.target.value)} placeholder="https://example.com/webhook" className="mt-2 w-full rounded-lg border border-slate-700 bg-[#0b1220] p-3 text-sm text-white" />
                  </label>
                  <label className="text-xs text-slate-400">Event type
                    <input required value={receiverEventType} onChange={e => setReceiverEventType(e.target.value)} placeholder="order.created" className="mt-2 w-full rounded-lg border border-slate-700 bg-[#0b1220] p-3 text-sm text-white" />
                  </label>
                  <label className="text-xs text-slate-400 md:col-span-2">Signing secret (minimum 16 characters)
                    <input required minLength={16} type="password" value={receiverSecret} onChange={e => setReceiverSecret(e.target.value)} placeholder="Enter a secure signing secret" className="mt-2 w-full rounded-lg border border-slate-700 bg-[#0b1220] p-3 text-sm text-white" />
                  </label>
                </div>
                <div className="mt-4 flex justify-end">
                  <button disabled={savingReceiver} className="rounded-lg bg-blue-500 px-4 py-2.5 text-sm text-white disabled:opacity-50">
                    {savingReceiver ? 'Registering...' : 'Register receiver'}
                  </button>
                </div>
              </form>
          )}

          <div className="overflow-hidden rounded-xl border border-slate-800 bg-[#101827]">
            <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-800 p-4">
              <div>
                <h2 className="font-semibold text-white">Registered receivers</h2>
                <p className="mt-1 text-xs text-slate-500">{receivers.length} backend records</p>
              </div>
              <SearchBox />
            </div>
            <div className="overflow-x-auto">
              <table className="w-full min-w-[650px] text-left text-sm">
                <thead className="bg-[#0d1523] text-xs uppercase text-slate-500">
                <tr><th className="px-5 py-3">ID</th><th className="px-5 py-3">Endpoint</th><th className="px-5 py-3">Event type</th><th className="px-5 py-3">Status</th></tr>
                </thead>
                <tbody className="divide-y divide-slate-800">
                {filteredReceivers.map(r => (
                    <tr key={r.id}>
                      <td className="px-5 py-4 font-mono text-blue-400">#{r.id}</td>
                      <td className="max-w-sm truncate px-5 py-4 text-slate-300">{r.url}</td>
                      <td className="px-5 py-4 text-slate-400">{r.event_type}</td>
                      <td className="px-5 py-4"><StatusBadge status={r.active ? 'ACTIVE' : 'INACTIVE'} /></td>
                    </tr>
                ))}
                </tbody>
              </table>
            </div>
          </div>
        </div>
    )
  }

  function EventsPage() {
    return (
        <div className="overflow-hidden rounded-xl border border-slate-800 bg-[#101827]">
          <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-800 p-4">
            <div><h2 className="font-semibold text-white">Ingested events</h2><p className="mt-1 text-xs text-slate-500">{events.length} backend records</p></div>
            <SearchBox />
          </div>
          <div className="overflow-x-auto">
            <table className="w-full min-w-[750px] text-left text-sm">
              <thead className="bg-[#0d1523] text-xs uppercase text-slate-500">
              <tr><th className="px-5 py-3">ID</th><th className="px-5 py-3">Type</th><th className="px-5 py-3">Payload</th><th className="px-5 py-3">Idempotency key</th></tr>
              </thead>
              <tbody className="divide-y divide-slate-800">
              {filteredEvents.map(e => (
                  <tr key={e.id}>
                    <td className="px-5 py-4 font-mono text-blue-400">#{e.id}</td>
                    <td className="px-5 py-4 text-slate-200">{e.type}</td>
                    <td className="max-w-sm truncate px-5 py-4 font-mono text-xs text-slate-400">{e.payload}</td>
                    <td className="max-w-xs truncate px-5 py-4 font-mono text-xs text-slate-500">{e.idempotency_key}</td>
                  </tr>
              ))}
              </tbody>
            </table>
          </div>
        </div>
    )
  }

  function DocumentationPage() {
    const endpoints = [
      ['GET', '/receivers', 'List registered receivers'],
      ['POST', '/receivers', 'Register a webhook receiver'],
      ['GET', '/events', 'List ingested events'],
      ['POST', '/events', 'Ingest a new event'],
      ['GET', '/deliveries', 'List delivery records'],
      ['GET', '/deliveries/{id}/details', 'Inspect delivery and attempt history'],
      ['POST', '/deliveries/{id}/replay', 'Replay a dead delivery'],
    ]

    return (
        <div className="rounded-xl border border-slate-800 bg-[#101827] p-5">
          <div className="flex items-center gap-2"><Code2 className="text-blue-400" /><h2 className="font-semibold text-white">API reference</h2></div>
          {endpoints.map(([method, path, description]) => (
              <div key={path} className="mt-3 flex flex-col gap-2 rounded-lg border border-slate-800 bg-[#0b1220] p-3 sm:flex-row sm:items-center">
                <span className={`w-16 rounded px-2 py-1 text-center font-mono text-xs ${method === 'GET' ? 'bg-emerald-400/10 text-emerald-400' : 'bg-blue-400/10 text-blue-400'}`}>{method}</span>
                <code className="text-sm text-slate-200">{path}</code>
                <span className="text-xs text-slate-500 sm:ml-auto">{description}</span>
              </div>
          ))}
          <p className="mt-5 text-sm text-slate-400">Protected endpoints require the X-API-Key header. Event ingestion also requires X-Event-Type and Idempotency-Key headers.</p>
        </div>
    )
  }

  function SettingsPage() {
    return (
        <div className="rounded-xl border border-slate-800 bg-[#101827] p-5">
          <h2 className="font-semibold text-white">Local workspace</h2>
          <div className="mt-5 space-y-3">
            {[
              ['Backend API', 'http://localhost:8080'],
              ['Frontend', 'http://localhost:5173'],
              ['Database', 'PostgreSQL'],
              ['Authentication', 'X-API-Key'],
              ['Delivery workers', 'Configured by backend'],
            ].map(([label, value]) => (
                <div key={label} className="flex justify-between gap-3 rounded-lg border border-slate-800 p-4 text-sm">
                  <span className="text-slate-400">{label}</span><span className="text-slate-200">{value}</span>
                </div>
            ))}
          </div>
        </div>
    )
  }

  function DeliveryDetailsModal() {
    if (selectedDelivery === null) return null

    const d = details?.delivery || {}

    return (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 p-4" onClick={() => setSelectedDelivery(null)}>
          <div className="max-h-[90vh] w-full max-w-3xl overflow-y-auto rounded-2xl border border-slate-700 bg-[#101827] p-6 shadow-2xl" onClick={e => e.stopPropagation()}>
            <div className="flex items-start justify-between gap-3">
              <div>
                <h2 className="text-lg font-semibold text-white">Delivery #{selectedDelivery}</h2>
                <p className="mt-1 text-sm text-slate-400">Delivery details and attempt history</p>
              </div>
              <button onClick={() => setSelectedDelivery(null)} className="rounded-lg p-2 text-slate-400 hover:bg-white/10"><X size={19} /></button>
            </div>

            {detailsLoading && (
                <div className="flex justify-center gap-2 py-12 text-sm text-slate-400">
                  <Loader2 className="animate-spin" /> Loading delivery details...
                </div>
            )}

            {details && (
                <div className="mt-6 space-y-5">
                  <div className="grid gap-3 sm:grid-cols-2">
                    {[
                      ['Status', String(d.status ?? '—')],
                      ['Attempt count', String(d.attempt_count ?? '—')],
                      ['Event ID', String(d.event_id ?? '—')],
                      ['Receiver ID', String(d.receiver_id ?? '—')],
                      ['Event type', String(d.event_type ?? '—')],
                      ['Receiver URL', String(d.receiver_url ?? '—')],
                    ].map(([label, value]) => (
                        <div key={label} className="min-w-0 rounded-lg border border-slate-800 bg-[#0b1220] p-3">
                          <p className="text-xs text-slate-500">{label}</p>
                          <p className="mt-1 break-all text-sm text-slate-200">{value}</p>
                        </div>
                    ))}
                  </div>

                  <div>
                    <h3 className="mb-2 font-semibold text-white">Event payload</h3>
                    <pre className="max-h-48 overflow-auto rounded-lg border border-slate-800 bg-[#0b1220] p-4 text-xs text-blue-200">
                  {(() => {
                    const payload = String(d.event_payload ?? '')
                    try { return JSON.stringify(JSON.parse(payload), null, 2) }
                    catch { return payload || 'No payload available' }
                  })()}
                </pre>
                  </div>

                  <div>
                    <div className="mb-3 flex items-center justify-between">
                      <h3 className="font-semibold text-white">Attempt history</h3>
                      <span className="text-xs text-slate-500">{details.attempts.length} recorded attempts</span>
                    </div>

                    {details.attempts.length === 0 ? (
                        <p className="rounded-lg border border-slate-800 p-5 text-center text-sm text-slate-500">No attempts recorded yet.</p>
                    ) : (
                        <div className="space-y-3">
                          {details.attempts.map((a, index) => (
                              <div key={a.id} className="rounded-lg border border-slate-800 bg-[#0b1220] p-4">
                                <div className="flex flex-wrap items-center justify-between gap-2">
                                  <h4 className="text-sm font-medium text-white">Attempt {index + 1}</h4>
                                  <span className={`rounded-full px-2.5 py-1 text-xs ${a.response_code && a.response_code >= 200 && a.response_code < 300 ? 'bg-emerald-400/10 text-emerald-400' : 'bg-rose-400/10 text-rose-400'}`}>
                            HTTP {a.response_code ?? 'No response'}
                          </span>
                                </div>
                                <div className="mt-3 grid gap-3 sm:grid-cols-2">
                                  <div><p className="text-xs text-slate-500">Duration</p><p className="mt-1 text-sm text-slate-200">{a.duration_ms != null ? `${a.duration_ms} ms` : '—'}</p></div>
                                  <div><p className="text-xs text-slate-500">Timestamp</p><p className="mt-1 text-sm text-slate-200">{a.created_at ? new Date(a.created_at).toLocaleString() : '—'}</p></div>
                                </div>
                                {a.error && (
                                    <div className="mt-3 rounded-lg border border-rose-500/20 bg-rose-500/[0.06] p-3">
                                      <p className="text-xs font-medium text-rose-400">Error</p>
                                      <p className="mt-1 break-words text-xs text-rose-200">{a.error}</p>
                                    </div>
                                )}
                              </div>
                          ))}
                        </div>
                    )}
                  </div>
                </div>
            )}
          </div>
        </div>
    )
  }

  function renderPage() {
    if (loading) {
      return <div className="flex min-h-64 items-center justify-center gap-3 text-sm text-slate-400"><Loader2 className="animate-spin text-blue-400" /> Loading RelayCore data...</div>
    }

    if (activePage === 'Overview') return <Overview />
    if (activePage === 'Receivers') return <ReceiversPage />
    if (activePage === 'Events') return <EventsPage />
    if (activePage === 'Deliveries' || activePage === 'Failed Deliveries') return <DeliveryTable />
    if (activePage === 'API Documentation') return <DocumentationPage />
    return <SettingsPage />
  }

  return (
      <div className="min-h-screen bg-[#0b1220] text-slate-200">
        {sidebarOpen && <button aria-label="Close navigation" className="fixed inset-0 z-30 bg-black/60 lg:hidden" onClick={() => setSidebarOpen(false)} />}

        <aside className={`fixed inset-y-0 left-0 z-40 flex w-64 flex-col border-r border-slate-800 bg-[#0d1523] transition-transform lg:translate-x-0 ${sidebarOpen ? 'translate-x-0' : '-translate-x-full'}`}>
          <div className="flex h-16 items-center gap-3 border-b border-slate-800 px-5">
            <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-blue-500 text-white"><Webhook size={21} /></div>
            <div><div className="font-semibold text-white">RelayCore</div><div className="text-[10px] tracking-widest text-slate-500">WEBHOOK PLATFORM</div></div>
            <button className="ml-auto text-slate-500 lg:hidden" onClick={() => setSidebarOpen(false)}><X size={18} /></button>
          </div>

          <div className="px-3 pt-6">
            <p className="px-3 pb-3 text-[10px] font-semibold uppercase tracking-widest text-slate-600">Workspace</p>
            <div className="mb-5 flex items-center gap-3 rounded-lg border border-slate-800 bg-[#111c2c] px-3 py-3">
              <div className="flex h-8 w-8 items-center justify-center rounded-md bg-indigo-500/20 text-xs text-indigo-300">RC</div>
              <div><p className="text-xs text-slate-200">My workspace</p><p className="text-[10px] text-slate-500">Local environment</p></div>
              <ChevronDown size={14} className="ml-auto text-slate-500" />
            </div>
            <p className="px-3 pb-2 text-[10px] font-semibold uppercase tracking-widest text-slate-600">Platform</p>
            <nav className="space-y-1">
              {navigation.map(item => {
                const Icon = item.icon
                const active = activePage === item.label
                return (
                    <button key={item.label} onClick={() => {
                      setActivePage(item.label)
                      setSearch('')
                      setStatusFilter('All statuses')
                      setSidebarOpen(false)
                      setNotice('')
                    }} className={`flex w-full items-center gap-3 rounded-lg px-3 py-2.5 text-left text-sm transition ${active ? 'bg-blue-500/10 font-medium text-blue-400' : 'text-slate-400 hover:bg-white/[0.04] hover:text-slate-200'}`}>
                      <Icon size={17} />{item.label}
                      {item.label === 'Failed Deliveries' && failed > 0 && <span className="ml-auto rounded-full bg-rose-500/10 px-2 py-0.5 text-[10px] text-rose-400">{failed}</span>}
                    </button>
                )
              })}
            </nav>
          </div>

          <div className="mt-auto border-t border-slate-800 p-4">
            <div className="flex items-center gap-3 p-2">
              <div className="flex h-8 w-8 items-center justify-center rounded-full bg-slate-700 text-xs text-white">D</div>
              <div><p className="text-xs text-slate-200">Developer</p><p className="text-[10px] text-slate-500">Local environment</p></div>
            </div>
          </div>
        </aside>

        <div className="min-h-screen lg:pl-64">
          <header className="sticky top-0 z-20 flex h-16 items-center justify-between border-b border-slate-800 bg-[#0b1220]/90 px-5 backdrop-blur-xl sm:px-8">
            <div className="flex items-center gap-3">
              <button className="text-slate-400 lg:hidden" onClick={() => setSidebarOpen(true)}><Menu size={21} /></button>
              <span className="text-xs text-slate-500">RelayCore / <span className="text-slate-300">{activePage}</span></span>
            </div>
            <div className="flex items-center gap-3">
              <div className="hidden items-center gap-2 rounded-full border border-emerald-500/20 bg-emerald-500/[0.06] px-3 py-1.5 sm:flex">
                <span className="h-1.5 w-1.5 rounded-full bg-emerald-400" />
                <span className="text-xs text-emerald-400">Backend connected</span>
              </div>
              <button aria-label="Refresh data" onClick={() => void loadData(true)} className="rounded-lg p-2 text-slate-400 hover:bg-white/[0.05]"><RefreshCw size={17} className={refreshing ? 'animate-spin' : ''} /></button>
            </div>
          </header>

          <main className="mx-auto max-w-[1500px] space-y-6 p-5 sm:p-8">
            <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
              <div>
                <h1 className="text-xl font-semibold text-white">{activePage}</h1>
                <p className="mt-1 text-sm text-slate-400">{descriptions[activePage]}</p>
              </div>
              <div className="flex gap-2">
                {activePage === 'Receivers' && (
                    <button onClick={() => setShowReceiverForm(v => !v)} className="inline-flex items-center gap-2 rounded-lg bg-blue-500 px-4 py-2.5 text-sm text-white hover:bg-blue-400"><Plus size={16} /> Add receiver</button>
                )}
                <button onClick={() => void loadData(true)} disabled={refreshing} className="inline-flex items-center gap-2 rounded-lg border border-slate-700 bg-[#101827] px-3 py-2.5 text-xs text-slate-300"><RefreshCw size={14} className={refreshing ? 'animate-spin' : ''} /> Refresh</button>
              </div>
            </div>

            {error && <div className="rounded-xl border border-rose-500/20 bg-rose-500/[0.06] p-4 text-sm text-rose-300"><div className="flex items-center gap-2 font-medium"><AlertCircle size={17} /> Request failed</div><p className="mt-2 break-words text-xs">{error}</p><button onClick={() => void loadData()} className="mt-2 text-xs underline">Try again</button></div>}
            {notice && <div className="rounded-lg border border-emerald-500/20 bg-emerald-500/[0.06] px-4 py-3 text-sm text-emerald-300">{notice}</div>}

            {renderPage()}

            <footer className="flex flex-col gap-2 border-t border-slate-800 pt-5 text-xs text-slate-600 sm:flex-row sm:justify-between">
              <span>RelayCore · Webhook delivery infrastructure</span>
              <span>Live backend records · Refresh to update</span>
            </footer>
          </main>
        </div>

        <DeliveryDetailsModal />
      </div>
  )
}

export default App
