const API_BASE = import.meta.env.VITE_API_BASE || 'http://localhost:8080'

async function jsonFetch(path, opts = {}) {
  const res = await fetch(`${API_BASE}${path}`, {
    headers: { 'Content-Type': 'application/json', ...(opts.headers || {}) },
    ...opts,
  })
  if (!res.ok) {
    const msg = await res.text()
    throw new Error(msg || `HTTP ${res.status}`)
  }
  const ct = res.headers.get('content-type') || ''
  if (ct.includes('application/json')) return res.json()
  return null
}

export const api = {
  getProfile: () => jsonFetch('/api/profile'),
  saveProfile: (profile) => jsonFetch('/api/profile', { method: 'PUT', body: JSON.stringify({ profile }) }),
  addKbText: (payload) => jsonFetch('/api/kb/text', { method: 'POST', body: JSON.stringify(payload) }),
  listSources: () => jsonFetch('/api/kb/sources'),
  runTurn: (payload) => jsonFetch('/api/agent/turn', { method: 'POST', body: JSON.stringify(payload) }),
  listLogs: () => jsonFetch('/api/logs?limit=20'),
  handoffSimulate: (payload) => jsonFetch('/api/handoff/simulate', { method: 'POST', body: JSON.stringify(payload) }),
  speak: async (payload) => {
    const res = await fetch(`${API_BASE}/api/agent/speak`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload),
    })
    if (!res.ok) throw new Error(await res.text())
    return res.blob()
  },
  transcribe: async (blob) => {
    const fd = new FormData()
    fd.append('audio', blob, 'audio.webm')
    const res = await fetch(`${API_BASE}/api/agent/transcribe`, { method: 'POST', body: fd })
    if (!res.ok) throw new Error(await res.text())
    return res.json()
  },
}
