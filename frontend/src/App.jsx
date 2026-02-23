import { useEffect, useMemo, useRef, useState } from 'react'
import { api } from './api'

const emptyProfile = {
  name: '',
  greeting: '',
  purpose: '',
  tone: 'professional and warm',
  voice: 'default',
  speechRate: 1,
  rules: 'Strictly answer from provided knowledge snippets. If unsure, escalate.',
  hours: '',
  contactEmail: '',
}

function App() {
  const [profile, setProfile] = useState(emptyProfile)
  const [profileStatus, setProfileStatus] = useState('')
  const [kbLabel, setKbLabel] = useState('')
  const [kbText, setKbText] = useState('')
  const [sources, setSources] = useState([])
  const [logs, setLogs] = useState([])
  const [sessionId] = useState(() => `sess-${Math.random().toString(36).slice(2, 8)}`)
  const [manualText, setManualText] = useState('')
  const [transcript, setTranscript] = useState('')
  const [agentReply, setAgentReply] = useState(null)
  const [error, setError] = useState('')
  const [isRecording, setIsRecording] = useState(false)
  const [isLoading, setIsLoading] = useState(false)

  const mediaRecorderRef = useRef(null)
  const chunksRef = useRef([])

  const sourceCount = useMemo(() => sources.length, [sources])

  useEffect(() => {
    Promise.all([api.getProfile(), api.listSources(), api.listLogs()])
      .then(([p, s, l]) => {
        setProfile(p)
        setSources(s)
        setLogs(l)
      })
      .catch((e) => setError(e.message))
  }, [])

  async function refreshLogs() {
    try {
      setLogs(await api.listLogs())
    } catch (e) {
      setError(e.message)
    }
  }

  async function saveProfile(e) {
    e.preventDefault()
    setError('')
    setProfileStatus('Saving...')
    try {
      await api.saveProfile(profile)
      setProfileStatus('Saved')
    } catch (e2) {
      setProfileStatus('')
      setError(e2.message)
    }
  }

  async function addKnowledge(e) {
    e.preventDefault()
    setError('')
    if (!kbLabel || !kbText) {
      setError('KB label and text are required')
      return
    }
    try {
      await api.addKbText({ label: kbLabel, text: kbText })
      setKbLabel('')
      setKbText('')
      setSources(await api.listSources())
    } catch (e2) {
      setError(e2.message)
    }
  }

  async function runTurnFromText(text) {
    setIsLoading(true)
    setError('')
    try {
      const res = await api.runTurn({ sessionId, userText: text })
      setTranscript(res.transcript)
      setAgentReply(res)
      await refreshLogs()
      if (res.escalate && res.handoffSummary) {
        await api.handoffSimulate({
          sessionId,
          reason: 'auto_escalation',
          summary: res.handoffSummary,
        })
      }
    } catch (e) {
      setError(e.message)
    } finally {
      setIsLoading(false)
    }
  }

  async function onSubmitManual(e) {
    e.preventDefault()
    if (!manualText.trim()) return
    const text = manualText.trim()
    setManualText('')
    await runTurnFromText(text)
  }

  async function startRecording() {
    setError('')
    if (!navigator.mediaDevices?.getUserMedia) {
      setError('Your browser does not support microphone capture')
      return
    }
    try {
      const stream = await navigator.mediaDevices.getUserMedia({ audio: true })
      const mediaRecorder = new MediaRecorder(stream)
      chunksRef.current = []
      mediaRecorder.ondataavailable = (e) => {
        if (e.data.size > 0) chunksRef.current.push(e.data)
      }
      mediaRecorder.onstop = async () => {
        const blob = new Blob(chunksRef.current, { type: 'audio/webm' })
        stream.getTracks().forEach((t) => t.stop())
        if (!blob.size) return
        try {
          setIsLoading(true)
          const { transcript: text } = await api.transcribe(blob)
          setTranscript(text)
          await runTurnFromText(text)
        } catch (e2) {
          setError(`Transcription failed: ${e2.message}`)
        } finally {
          setIsLoading(false)
        }
      }

      mediaRecorderRef.current = mediaRecorder
      mediaRecorder.start()
      setIsRecording(true)
    } catch (e) {
      setError(e.message)
    }
  }

  function stopRecording() {
    if (!mediaRecorderRef.current || mediaRecorderRef.current.state === 'inactive') return
    mediaRecorderRef.current.stop()
    setIsRecording(false)
  }

  return (
    <div className="page">
      <header>
        <h1>Callva Voice Agent Prototype</h1>
        <p>Session: <code>{sessionId}</code> • Strict KB-Only Mode • No external comms integration</p>
      </header>

      {error && <div className="error">{error}</div>}

      <main className="grid">
        <section className="card">
          <h2>Business Profile</h2>
          <form onSubmit={saveProfile} className="form">
            <label>Name<input value={profile.name} onChange={(e) => setProfile({ ...profile, name: e.target.value })} /></label>
            <label>Greeting<textarea value={profile.greeting} onChange={(e) => setProfile({ ...profile, greeting: e.target.value })} /></label>
            <label>Purpose<textarea value={profile.purpose} onChange={(e) => setProfile({ ...profile, purpose: e.target.value })} /></label>
            <label>Tone<input value={profile.tone} onChange={(e) => setProfile({ ...profile, tone: e.target.value })} /></label>
            <label>Voice<input value={profile.voice} onChange={(e) => setProfile({ ...profile, voice: e.target.value })} /></label>
            <label>Speech Rate<input type="number" step="0.1" min="0.6" max="1.6" value={profile.speechRate} onChange={(e) => setProfile({ ...profile, speechRate: Number(e.target.value) })} /></label>
            <label>Rules<textarea value={profile.rules} onChange={(e) => setProfile({ ...profile, rules: e.target.value })} /></label>
            <label>Hours<input value={profile.hours} onChange={(e) => setProfile({ ...profile, hours: e.target.value })} /></label>
            <label>Contact Email<input value={profile.contactEmail} onChange={(e) => setProfile({ ...profile, contactEmail: e.target.value })} /></label>
            <button type="submit">Save Profile</button>
            <small>{profileStatus}</small>
          </form>
        </section>

        <section className="card">
          <h2>Knowledge Base</h2>
          <p>{sourceCount} source(s) loaded</p>
          <form onSubmit={addKnowledge} className="form">
            <label>Source Label<input value={kbLabel} onChange={(e) => setKbLabel(e.target.value)} placeholder="Pricing Page" /></label>
            <label>Pasted Text<textarea rows={8} value={kbText} onChange={(e) => setKbText(e.target.value)} placeholder="Paste policies, FAQs, hours, services..." /></label>
            <button type="submit">Add Text Source</button>
          </form>
          <div className="hint">Website/PDF ingestion placeholders can be added next. Current vertical slice validates KB-grounded behavior.</div>
          <ul className="list">
            {sources.slice(0, 6).map((s) => (
              <li key={s.id}><strong>{s.label}</strong> <span>({s.sourceType})</span></li>
            ))}
          </ul>
        </section>

        <section className="card wide">
          <h2>PTT Console</h2>
          <div className="row">
            <button onMouseDown={startRecording} onMouseUp={stopRecording} onTouchStart={startRecording} onTouchEnd={stopRecording} className={isRecording ? 'danger' : ''}>
              {isRecording ? 'Recording... release to send' : 'Hold to Talk'}
            </button>
            <span>{isLoading ? 'Working...' : 'Idle'}</span>
          </div>
          <form onSubmit={onSubmitManual} className="row">
            <input value={manualText} onChange={(e) => setManualText(e.target.value)} placeholder="Manual text fallback" />
            <button type="submit">Send Text</button>
          </form>

          <div className="transcript">
            <h3>Latest Transcript</h3>
            <p>{transcript || 'No transcript yet.'}</p>
          </div>

          {agentReply && (
            <div className="reply">
              <h3>Agent Reply</h3>
              <p>{agentReply.assistantText}</p>
              <p><strong>Confidence:</strong> {agentReply.confidence.toFixed(2)} • <strong>Escalate:</strong> {String(agentReply.escalate)}</p>
              {agentReply.handoffSummary && <p><strong>Handoff Summary:</strong> {agentReply.handoffSummary}</p>}
              <h4>Retrieved Sources</h4>
              <ul className="list">
                {agentReply.sources.map((s, idx) => (
                  <li key={`${s.id}-${idx}`}>{s.label}: {s.excerpt}</li>
                ))}
              </ul>
            </div>
          )}
        </section>

        <section className="card wide">
          <h2>Recent Logs (SQLite)</h2>
          <ul className="list">
            {logs.map((l) => (
              <li key={l.id}>
                <div><strong>{l.sessionId}</strong> • {l.createdAt} • escalate={String(l.escalated)}</div>
                <div>Q: {l.userText}</div>
                <div>A: {l.assistantText}</div>
              </li>
            ))}
          </ul>
        </section>
      </main>
    </div>
  )
}

export default App
