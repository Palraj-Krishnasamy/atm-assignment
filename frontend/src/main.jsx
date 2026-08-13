import React, { useState } from 'react';
import { createRoot } from 'react-dom/client';
import './styles.css';

const api = async (url, options = {}) => {
  const response = await fetch(url, {
    ...options,
    headers: {
      'Accept': 'application/json',
      ...(options.body ? { 'Content-Type': 'application/json' } : {}),
      ...(options.headers || {}),
    },
  });
  const data = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(data.error || data.message || 'Unable to complete the request.');
  return data;
};

const money = value => Number(value) > 0;
const fmt = value => Number(value || 0).toFixed(2);

function App() {
  const [screen, setScreen] = useState('login');
  const [customer, setCustomer] = useState(null);
  const [token, setToken] = useState('');
  const [customerId, setCustomerId] = useState('');
  const [loginName, setLoginName] = useState('');
  const [loginPin, setLoginPin] = useState('');
  const [name, setName] = useState('');
  const [pin, setPin] = useState('');
  const [confirmPin, setConfirmPin] = useState('');
  const [registrationResult, setRegistrationResult] = useState(null);
  const [deposit, setDeposit] = useState('');
  const [withdraw, setWithdraw] = useState('');
  const [transfer, setTransfer] = useState('');
  const [target, setTarget] = useState('');
  const [transactions, setTransactions] = useState([]);
  const [loading, setLoading] = useState('');
  const [message, setMessage] = useState('');

  const busy = Boolean(loading);
  const headers = token ? { 'X-ATM-Session': token } : {};

  const refresh = async () => {
    const [state, history] = await Promise.all([
      api('/api/state', { headers }),
      api('/api/transactions', { headers }),
    ]);
    setCustomer(state);
    setTransactions(history);
  };

  const run = async (operation, fn, success) => {
    if (busy) return;
    try {
      setLoading(operation);
      setMessage('');
      const data = await fn();
      await success?.(data);
    } catch (e) {
      setMessage(e.message);
    } finally {
      setLoading('');
    }
  };

  const doLogin = () => run('login', () => api('/api/login', {
    method: 'POST', body: JSON.stringify({ name: loginName.trim(), customerId: customerId.trim(), pin: loginPin })
  }), async data => {
    setToken(data.sessionToken);
    setCustomer(data.state);
    setLoginName('');
    setLoginPin('');
    setMessage('Welcome back, ' + (data.name || data.state.name) + '.');
    const history = await api('/api/transactions', { headers: { 'X-ATM-Session': data.sessionToken } });
    setTransactions(history);
  });

  const register = () => run('register', async () => {
    if (pin !== confirmPin) throw new Error('PIN and confirmation PIN do not match.');
    return api('/api/register', { method: 'POST', body: JSON.stringify({ name: name.trim(), pin }) });
  }, data => {
    setRegistrationResult(data);
    setName(''); setPin(''); setConfirmPin('');
    setMessage('Customer registration completed.');
  });


  const logout = () => run('logout', () => api('/api/logout', { method: 'POST', headers }), () => {
    setCustomer(null); setToken(''); setTransactions([]); setMessage(''); setScreen('login');
  });

  const doDeposit = () => run('deposit', () => api('/api/deposit', {
    method: 'POST', headers, body: JSON.stringify({ amount: Number(deposit) })
  }), async data => {
    setDeposit('');
    setCustomer(data);
    setMessage('Deposit completed successfully.');
    try {
      const history = await api('/api/transactions', { headers });
      setTransactions(history);
    } catch (e) {
      console.error('Transaction history refresh failed:', e);
    }
  });

  const doWithdraw = () => run('withdraw', () => api('/api/withdraw', {
    method: 'POST', headers, body: JSON.stringify({ amount: Number(withdraw) })
  }), async data => {
    setWithdraw('');
    setCustomer(data);
    setMessage('Withdrawal completed successfully.');
    try {
      const history = await api('/api/transactions', { headers });
      setTransactions(history);
    } catch (e) {
      console.error('Transaction history refresh failed:', e);
    }
  });


  const exportTransactions = () => {
    if (!transactions.length) return;

    const escapeCsv = value => {
      const text = value == null ? '' : String(value);
      return `"${text.replace(/"/g, '""')}"`;
    };

    const rows = [
      ['Date & Time', 'Type', 'Customer', 'Target', 'Amount', 'Actual Amount', 'Debt / IOU'],
      ...transactions.map(x => [
        new Date(x.createdAt).toLocaleString(),
        x.type,
        x.customer,
        x.target || '',
        fmt(x.amount),
        fmt(x.actualAmount),
        fmt(x.debtAmount)
      ])
    ];

    const csv = rows.map(row => row.map(escapeCsv).join(',')).join('\r\n');
    const blob = new Blob([csv], { type: 'text/csv;charset=utf-8;' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `atm-transaction-history-${customer.customerId}.csv`;
    document.body.appendChild(link);
    link.click();
    link.remove();
    URL.revokeObjectURL(url);
  };

  const doTransfer = () => run('transfer', () => api('/api/transfer', {
    method: 'POST', headers, body: JSON.stringify({ targetCustomerId: target.trim(), amount: Number(transfer) })
  }), async data => {
    setTransfer('');
    setTarget('');
    setCustomer(data);
    setMessage('Transfer completed successfully.');
    try {
      const history = await api('/api/transactions', { headers });
      setTransactions(history);
    } catch (e) {
      console.error('Transaction history refresh failed:', e);
    }
  });

  return <div className="app">
    <header>
      <div><span className="eyebrow">RETAIL BANKING</span><h1>ATM</h1></div>
      {customer && <div className="header-account"><span>Customer ID: <b>{customer.customerId}</b></span><button className="secondary" disabled={busy} onClick={logout}>{loading === 'logout' ? 'Logging out...' : 'Logout'}</button></div>}
    </header>

    {!customer ? <>
      <div className="tabs">
        <button className={screen === 'login' ? 'tab active' : 'tab'} onClick={() => {setScreen('login'); setMessage(''); setRegistrationResult(null);}}>Existing Customer</button>
        <button className={screen === 'register' ? 'tab active' : 'tab'} onClick={() => {setScreen('register'); setMessage(''); setRegistrationResult(null);}}>New Customer</button>
      </div>

      {screen === 'login' ? <section className="card auth-card">
        <div className="auth-icon">🔐</div>
        <h2>ATM Login</h2>
        <p>Enter your name, 6-digit Customer ID and 4-digit PIN.</p>
        <label>Customer name</label>
        <input maxLength="100" value={loginName} onChange={e => setLoginName(e.target.value)} placeholder="Enter your name" disabled={busy}/>
        <label>Customer ID</label>
        <input inputMode="numeric" maxLength="6" value={customerId} onChange={e => setCustomerId(e.target.value.replace(/\D/g, ''))} placeholder="e.g. 100001" disabled={busy}/>
        <label>PIN</label>
        <input type="password" inputMode="numeric" maxLength="4" value={loginPin} onChange={e => setLoginPin(e.target.value.replace(/\D/g, ''))} placeholder="4-digit PIN" disabled={busy}/>
        <button className="primary full" disabled={!loginName.trim() || customerId.length !== 6 || loginPin.length !== 4 || busy} onClick={doLogin}>{loading === 'login' ? 'Authenticating...' : 'Login securely'}</button>
        <p className="security-note">Your PIN is never stored in plain text.</p>
      </section> : <section className="card auth-card">
        <div className="auth-icon">🏦</div>
        <h2>Create customer</h2>
        <p>Register a new bank customer and create a secure 4-digit PIN.</p>
        <label>Customer name</label>
        <input maxLength="100" value={name} onChange={e => setName(e.target.value)} placeholder="Enter full name" disabled={busy}/>
        <label>Create PIN</label>
        <input type="password" inputMode="numeric" maxLength="4" value={pin} onChange={e => setPin(e.target.value.replace(/\D/g, ''))} placeholder="4 digits" disabled={busy}/>
        <label>Confirm PIN</label>
        <input type="password" inputMode="numeric" maxLength="4" value={confirmPin} onChange={e => setConfirmPin(e.target.value.replace(/\D/g, ''))} placeholder="Repeat PIN" disabled={busy}/>
        {confirmPin && pin !== confirmPin && <div className="field-error">PINs do not match.</div>}
        <button className="primary full" disabled={!name.trim() || pin.length !== 4 || confirmPin !== pin || busy} onClick={register}>{loading === 'register' ? 'Creating customer...' : 'Create customer'}</button>
        <p className="security-note">The PIN is encrypted before it is stored in H2.</p>
        {registrationResult && <div className="success-box"><b>Customer created successfully!</b><div>Customer ID: <strong>{registrationResult.customerId}</strong></div><div>Name: {registrationResult.name}</div><small>Keep your Customer ID and PIN safe.</small><button className="secondary full" onClick={() => {setCustomerId(registrationResult.customerId); setScreen('login'); setRegistrationResult(null); setMessage('Enter your PIN to login.');}}>Continue to login</button></div>}
      </section>}
    </> : <>
      <section className="hero card">
        <div><span className="eyebrow">CURRENT CUSTOMER</span><h2>Hello, {customer.name}!</h2><p>Customer ID: {customer.customerId}</p></div>
        <div className="balance"><span>Available balance</span><strong>${fmt(customer.balance)}</strong></div>
      </section>

      <div className="grid">
        <section className="card action-card"><h3>Deposit</h3><p>Outstanding IOUs are repaid first.</p><input type="number" min="0.01" step="0.01" value={deposit} onChange={e => setDeposit(e.target.value)} placeholder="Deposit amount" disabled={busy}/><button className="primary" disabled={!money(deposit) || busy} onClick={doDeposit}>{loading === 'deposit' ? 'Processing...' : 'Deposit'}</button></section>
        <section className="card action-card"><h3>Withdraw</h3><p>Withdrawal cannot exceed your available balance.</p><input type="number" min="0.01" step="0.01" value={withdraw} onChange={e => setWithdraw(e.target.value)} placeholder="Withdrawal amount" disabled={busy}/>{money(withdraw) && Number(withdraw) > Number(customer.balance) && <div className="field-error">Insufficient balance. Available: ${fmt(customer.balance)}</div>}<button className="primary" disabled={!money(withdraw) || Number(withdraw) > Number(customer.balance) || busy} onClick={doWithdraw}>{loading === 'withdraw' ? 'Processing...' : 'Withdraw'}</button></section>
        <section className="card action-card"><h3>Transfer</h3><p>Transfer by the recipient's 6-digit Customer ID.</p><input inputMode="numeric" maxLength="6" value={target} onChange={e => setTarget(e.target.value.replace(/\D/g, ''))} placeholder="Target Customer ID" disabled={busy}/><input type="number" min="0.01" step="0.01" value={transfer} onChange={e => setTransfer(e.target.value)} placeholder="Transfer amount" disabled={busy}/><button className="primary" disabled={target.length !== 6 || target === customer.customerId || !money(transfer) || busy} onClick={doTransfer}>{loading === 'transfer' ? 'Processing...' : 'Transfer'}</button></section>
        <section className="card">
          <h3>Outstanding debts</h3>
          {Object.keys(customer.debts || {}).length > 0 || Object.keys(customer.owedFrom || {}).length > 0 ? <>
            {Object.entries(customer.debts || {}).map(([n, v]) =>
              <div className="debt" key={'to-' + n}><span>You owe {n}</span><strong>${fmt(v)}</strong></div>
            )}
            {Object.entries(customer.owedFrom || {}).map(([n, v]) =>
              <div className="debt" key={'from-' + n}><span>{n} owes you</span><strong>${fmt(v)}</strong></div>
            )}
          </> : <p className="muted">No outstanding debts.</p>}
        </section>
      </div>

      <section className="card transactions">
        <div className="section-heading">
          <div><h3>Transaction history</h3><p>Latest account activity, newest first.</p></div>
          <div className="history-actions">
            <span className="history-count">{transactions.length} recent</span>
            <button className="secondary" disabled={!transactions.length || busy} onClick={exportTransactions}>Export CSV</button>
          </div>
        </div>
        {transactions.length ? <div className="transaction-table-wrap">
          <table className="transaction-table">
            <thead>
              <tr><th>Date &amp; Time</th><th>Type</th><th>Customer</th><th>Target</th><th>Amount</th><th>Actual</th><th>Debt / IOU</th><th>Status</th></tr>
            </thead>
            <tbody>
              {transactions.map(x => <tr key={x.id}>
                <td>{new Date(x.createdAt).toLocaleString()}</td>
                <td><b>{x.type}</b></td>
                <td>{x.customer}</td>
                <td>{x.target || '—'}</td>
                <td>${fmt(x.amount)}</td>
                <td>${fmt(x.actualAmount)}</td>
                <td>{Number(x.debtAmount) > 0 ? `$${fmt(x.debtAmount)}` : '—'}</td>
                <td>{x.type === 'TRANSFER' && Number(x.debtAmount) > 0 ? 'IOU created' : 'Completed'}</td>
              </tr>)}
            </tbody>
          </table>
        </div> : <p className="muted">No transactions yet.</p>}
      </section>
    </>}
    {message && <div className="message">{message}</div>}
  </div>;
}

createRoot(document.getElementById('root')).render(<App />);
