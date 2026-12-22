import React, { useCallback, useEffect, useState } from 'react';
import { api, clearSession, getSession, saveSession } from './api.js';

const formatDate = (iso) => iso
  ? new Date(iso).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' })
  : '';

function localInputValue(date) {
  const pad = (n) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
    + `T${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

function defaultForm() {
  const start = new Date(Date.now() + 60 * 60 * 1000);
  start.setMinutes(0, 0, 0);
  const end = new Date(start.getTime() + 30 * 60 * 1000);
  return { name: '', description: '', startTime: localInputValue(start), endTime: localInputValue(end) };
}

export default function App() {
  const [session, setSession] = useState(getSession());
  const [authMode, setAuthMode] = useState('login');
  const [credentials, setCredentials] = useState({ username: '', password: '' });
  const [activeTab, setActiveTab] = useState('slots');
  const [slots, setSlots] = useState([]);
  const [myBookings, setMyBookings] = useState([]);
  const [form, setForm] = useState(defaultForm);
  const [notice, setNotice] = useState(null);
  const [busy, setBusy] = useState(false);

  const isAdmin = session?.user?.role === 'ADMIN';

  const notify = (type, text) => setNotice({ type, text });

  const loadData = useCallback(async (currentSession) => {
    if (!currentSession) return;
    try {
      const [slotList, bookings] = await Promise.all([
        api('/api/slots', { token: currentSession.token }),
        api('/api/bookings/me', { token: currentSession.token })
      ]);
      setSlots(slotList);
      setMyBookings(bookings);
    } catch (error) {
      notify('error', error.message);
    }
  }, []);

  useEffect(() => {
    loadData(session);
  }, [session, loadData]);

  async function handleAuth(event) {
    event.preventDefault();
    setBusy(true);
    setNotice(null);
    try {
      const response = await api(`/api/auth/${authMode}`, {
        method: 'POST',
        body: credentials
      });
      saveSession(response);
      setSession(getSession());
      setCredentials({ username: '', password: '' });
      notify('success', `Welcome, ${response.username}!`);
    } catch (error) {
      notify('error', error.message);
    } finally {
      setBusy(false);
    }
  }

  function handleLogout() {
    clearSession();
    setSession(null);
    setSlots([]);
    setMyBookings([]);
    setActiveTab('slots');
    setNotice(null);
  }

  async function runAction(fn, successText) {
    setBusy(true);
    setNotice(null);
    try {
      await fn();
      await loadData(session);
      if (successText) notify('success', successText);
    } catch (error) {
      notify('error', error.message);
    } finally {
      setBusy(false);
    }
  }

  const bookSlot = (slotId) => runAction(
    () => api(`/api/slots/${slotId}/book`, { method: 'POST', token: session.token }),
    'Slot booked successfully.'
  );

  const cancelBooking = (bookingId) => runAction(
    () => api(`/api/bookings/${bookingId}`, { method: 'DELETE', token: session.token }),
    'Booking cancelled. The slot is available again.'
  );

  const createSlot = (event) => {
    event.preventDefault();
    const payload = {
      name: form.name,
      description: form.description,
      startTime: new Date(form.startTime).toISOString(),
      endTime: new Date(form.endTime).toISOString()
    };
    return runAction(async () => {
      await api('/api/admin/slots', { method: 'POST', body: payload, token: session.token });
      setForm(defaultForm());
    }, 'Slot created.');
  };

  const patchSlot = (slotId, status) => runAction(
    () => api(`/api/admin/slots/${slotId}`, {
      method: 'PATCH', body: { status }, token: session.token
    }),
    `Slot ${status === 'OPEN' ? 'reopened' : 'closed'}.`
  );

  const deleteSlot = (slotId) => runAction(
    () => api(`/api/admin/slots/${slotId}`, { method: 'DELETE', token: session.token }),
    'Slot deleted.'
  );

  return (
    <div className="page">
      <header className="topbar">
        <div className="brand"><span className="brand-mark">S</span> SlotSure</div>
        {session && (
          <div className="topbar-right">
            <span className="user-badge">{session.user.username} <em>{session.user.role}</em></span>
            <button className="btn btn-ghost" onClick={handleLogout}>Logout</button>
          </div>
        )}
      </header>

      {notice && <div className={`notice notice-${notice.type}`}>{notice.text}</div>}

      {!session ? (
        <main className="auth-wrap">
          <div className="card auth-card">
            <h1>Book your slot with confidence</h1>
            <p className="muted">Sign in or create an account. Every slot can be booked only once.</p>
            <div className="tabs">
              <button className={authMode === 'login' ? 'active' : ''} onClick={() => setAuthMode('login')}>Login</button>
              <button className={authMode === 'signup' ? 'active' : ''} onClick={() => setAuthMode('signup')}>Sign up</button>
            </div>
            <form onSubmit={handleAuth} className="form">
              <label>Username
                <input value={credentials.username} onChange={(e) => setCredentials({ ...credentials, username: e.target.value })}
                  placeholder="e.g. alice" required minLength={3} autoComplete="username" />
              </label>
              <label>Password
                <input type="password" value={credentials.password} onChange={(e) => setCredentials({ ...credentials, password: e.target.value })}
                  placeholder="At least 6 characters" required minLength={6}
                  autoComplete={authMode === 'login' ? 'current-password' : 'new-password'} />
              </label>
              <button className="btn btn-primary" disabled={busy} type="submit">
                {busy ? 'Please wait...' : authMode === 'login' ? 'Login' : 'Create account'}
              </button>
            </form>
            <p className="hint">Demo accounts: <code>alice / alice123</code>, <code>bob / bob123</code>, <code>admin / admin123</code></p>
          </div>
        </main>
      ) : (
        <main className="container">
          <div className="tabs main-tabs">
            <button className={activeTab === 'slots' ? 'active' : ''} onClick={() => setActiveTab('slots')}>Available slots</button>
            <button className={activeTab === 'my' ? 'active' : ''} onClick={() => setActiveTab('my')}>My bookings ({myBookings.length})</button>
            {isAdmin && <button className={activeTab === 'admin' ? 'active' : ''} onClick={() => setActiveTab('admin')}>Admin</button>}
          </div>

          {activeTab === 'slots' && (
            <section>
              <div className="section-head"><h2>Slots</h2><button className="btn btn-ghost" onClick={() => loadData(session)}>Refresh</button></div>
              {slots.length === 0 ? <p className="muted">No slots yet.</p> : (
                <div className="grid">
                  {slots.map((slot) => (
                    <div className="card slot-card" key={slot.id}>
                      <div className="slot-title">
                        <h3>{slot.name}</h3>
                        <span className={`pill ${slot.status === 'OPEN' ? 'pill-open' : 'pill-closed'}`}>{slot.status}</span>
                      </div>
                      {slot.description && <p className="muted">{slot.description}</p>}
                      <p className="time">{formatDate(slot.startTime)} → {formatDate(slot.endTime)}</p>
                      {slot.booked ? (
                        <p className="booked-by">Booked by <strong>{slot.bookedBy}</strong></p>
                      ) : (
                        <p className="available">Available</p>
                      )}
                      <div className="actions">
                        {!slot.booked && slot.status === 'OPEN' && (
                          <button className="btn btn-primary" disabled={busy} onClick={() => bookSlot(slot.id)}>Book slot</button>
                        )}
                        {slot.booked && slot.bookedBy === session.user.username && (
                          <button className="btn btn-danger" disabled={busy}
                            onClick={() => cancelBooking(myBookings.find((b) => b.slotId === slot.id)?.id)}>
                            Cancel my booking
                          </button>
                        )}
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </section>
          )}

          {activeTab === 'my' && (
            <section>
              <div className="section-head"><h2>My bookings</h2></div>
              {myBookings.length === 0 ? <p className="muted">You have no bookings yet.</p> : (
                <div className="list">
                  {myBookings.map((booking) => (
                    <div className="card list-row" key={booking.id}>
                      <div>
                        <h3>{booking.slotName}</h3>
                        <p className="time">{formatDate(booking.startTime)} → {formatDate(booking.endTime)}</p>
                      </div>
                      <button className="btn btn-danger" disabled={busy} onClick={() => cancelBooking(booking.id)}>Cancel</button>
                    </div>
                  ))}
                </div>
              )}
            </section>
          )}

          {isAdmin && activeTab === 'admin' && (
            <section>
              <div className="section-head"><h2>Admin — manage slots</h2></div>
              <div className="card admin-form-card">
                <h3>Create a new slot</h3>
                <form className="form form-grid" onSubmit={createSlot}>
                  <label>Name
                    <input value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} required maxLength={120} placeholder="Consultation slot" />
                  </label>
                  <label>Description
                    <input value={form.description} onChange={(e) => setForm({ ...form, description: e.target.value })} maxLength={1000} placeholder="Optional details" />
                  </label>
                  <label>Start (local time)
                    <input type="datetime-local" value={form.startTime} onChange={(e) => setForm({ ...form, startTime: e.target.value })} required />
                  </label>
                  <label>End (local time)
                    <input type="datetime-local" value={form.endTime} onChange={(e) => setForm({ ...form, endTime: e.target.value })} required />
                  </label>
                  <button className="btn btn-primary" disabled={busy} type="submit">Create slot</button>
                </form>
              </div>
              <div className="list">
                {slots.map((slot) => (
                  <div className="card list-row" key={slot.id}>
                    <div>
                      <h3>{slot.name} <span className={`pill ${slot.status === 'OPEN' ? 'pill-open' : 'pill-closed'}`}>{slot.status}</span></h3>
                      <p className="time">{formatDate(slot.startTime)} → {formatDate(slot.endTime)}</p>
                      {slot.booked && <p className="booked-by">Booked by {slot.bookedBy}</p>}
                    </div>
                    <div className="actions">
                      <button className="btn btn-ghost" disabled={busy}
                        onClick={() => patchSlot(slot.id, slot.status === 'OPEN' ? 'CLOSED' : 'OPEN')}>
                        {slot.status === 'OPEN' ? 'Close' : 'Reopen'}
                      </button>
                      <button className="btn btn-danger" disabled={busy} onClick={() => deleteSlot(slot.id)}>Delete</button>
                    </div>
                  </div>
                ))}
              </div>
            </section>
          )}
        </main>
      )}
    </div>
  );
}
