import { FormEvent, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { KeyRound, Shield, UserPlus } from 'lucide-react';

export interface AuthSession {
  accessToken: string;
  actorType: 'STAFF' | 'CITIZEN';
  profile: Record<string, unknown>;
}

interface AuthPanelProps {
  onAuthenticated: (session: AuthSession) => void;
}

const DEV_STAFF = [
  { user: 'admin', label: 'Super Admin' },
  { user: 'dmc_nmc', label: 'DMC' },
  { user: 'estate_pnc', label: 'Estate Officer' },
  { user: 'scrutiny_1', label: 'Scrutiny' },
  { user: 'accounts_1', label: 'Accounts' },
];

export function AuthPanel({ onAuthenticated }: AuthPanelProps) {
  const { t } = useTranslation();
  const [tab, setTab] = useState<'citizen-login' | 'citizen-register' | 'staff-login'>('citizen-login');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [info, setInfo] = useState<string | null>(null);

  // Citizen login state
  const [identifier, setIdentifier] = useState('');
  const [citizenPassword, setCitizenPassword] = useState('');

  // Staff login state
  const [staffUser, setStaffUser] = useState('admin');
  const [staffPassword, setStaffPassword] = useState('');

  // Citizen register + OTP state
  const [regForm, setRegForm] = useState({
    name: '',
    firmName: '',
    mobile: '',
    email: '',
    password: '',
    panNo: '',
    reservationCategory: 'OPEN',
    bankName: '',
    ifscCode: '',
    accountNo: '',
  });
  const [pendingCitizenId, setPendingCitizenId] = useState<number | null>(null);
  const [otpInput, setOtpInput] = useState('');

  const handleCitizenLogin = async (e: FormEvent) => {
    e.preventDefault();
    setLoading(true);
    setError(null);
    try {
      const res = await fetch('/api/v1/auth/citizen/login', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ identifier, password: citizenPassword }),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.loginFailed'));
      onAuthenticated({
        accessToken: data.accessToken,
        actorType: 'CITIZEN',
        profile: data.citizen,
      });
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setLoading(false);
    }
  };

  const handleStaffLogin = async (e: FormEvent) => {
    e.preventDefault();
    setLoading(true);
    setError(null);
    try {
      const res = await fetch('/api/v1/auth/staff/login', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ userName: staffUser, password: staffPassword }),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.staffLoginFailed'));
      onAuthenticated({
        accessToken: data.accessToken,
        actorType: 'STAFF',
        profile: data.user,
      });
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setLoading(false);
    }
  };

  const handleCitizenRegister = async (e: FormEvent) => {
    e.preventDefault();
    setLoading(true);
    setError(null);
    setInfo(null);
    try {
      const res = await fetch('/api/v1/auth/citizen/register', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(regForm),
      });
      const data = await res.json();
      if (!res.ok) {
        const msg = Array.isArray(data.message) ? data.message.join(', ') : data.message;
        throw new Error(msg || t('errors.registrationFailed'));
      }
      setPendingCitizenId(data.citizenId);
      setInfo(data.devOtp ? `${data.message} (Dev OTP: ${data.devOtp})` : data.message);
      if (data.devOtp) setOtpInput(data.devOtp);
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setLoading(false);
    }
  };

  const handleVerifyOtp = async (e: FormEvent) => {
    e.preventDefault();
    if (!pendingCitizenId) return;
    setLoading(true);
    setError(null);
    try {
      const res = await fetch('/api/v1/auth/otp/verify', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          otpFor: 'citizen',
          loginId: pendingCitizenId,
          purpose: 'REGISTRATION',
          otp: otpInput,
        }),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.otpVerificationFailed'));
      setPendingCitizenId(null);
      setIdentifier(regForm.mobile);
      setCitizenPassword(regForm.password);
      setTab('citizen-login');
      setInfo('OTP verified! You can now sign in with your mobile and password.');
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="hc-surface rounded-2xl border border-slate-200 bg-white shadow-sm">
      <div className="flex flex-wrap border-b border-slate-200 bg-slate-50/80 px-2 pt-2">
        <button
          type="button"
          onClick={() => { setTab('citizen-login'); setError(null); }}
          className={`flex items-center gap-1.5 rounded-t-lg px-4 py-2.5 text-sm font-medium transition ${
            tab === 'citizen-login'
              ? 'border-b-2 border-nmc-navy bg-white text-nmc-navy'
              : 'text-slate-600 hover:text-slate-900'
          }`}
        >
          <KeyRound className="h-4 w-4" />
          {t('auth.citizenLoginTab')}
        </button>
        <button
          type="button"
          onClick={() => { setTab('citizen-register'); setError(null); }}
          className={`flex items-center gap-1.5 rounded-t-lg px-4 py-2.5 text-sm font-medium transition ${
            tab === 'citizen-register'
              ? 'border-b-2 border-nmc-navy bg-white text-nmc-navy'
              : 'text-slate-600 hover:text-slate-900'
          }`}
        >
          <UserPlus className="h-4 w-4" />
          {t('auth.citizenRegisterTab')}
        </button>
        <button
          type="button"
          onClick={() => { setTab('staff-login'); setError(null); }}
          className={`flex items-center gap-1.5 rounded-t-lg px-4 py-2.5 text-sm font-medium transition ${
            tab === 'staff-login'
              ? 'border-b-2 border-nmc-navy bg-white text-nmc-navy'
              : 'text-slate-600 hover:text-slate-900'
          }`}
        >
          <Shield className="h-4 w-4" />
          {t('auth.staffLoginTab')}
        </button>
      </div>

      <div className="p-6">
        {error && (
          <div className="mb-4 rounded-lg border border-rose-200 bg-rose-50 px-4 py-2.5 text-sm text-rose-800">
            {error}
          </div>
        )}
        {info && (
          <div className="mb-4 rounded-lg border border-emerald-200 bg-emerald-50 px-4 py-2.5 text-sm text-emerald-800">
            {info}
          </div>
        )}

        {tab === 'citizen-login' && (
          <form onSubmit={handleCitizenLogin} className="space-y-4">
            <div>
              <label className="mb-1 block text-xs font-semibold uppercase tracking-wide text-slate-600">
                {t('auth.identifier')}
              </label>
              <input
                type="text"
                required
                value={identifier}
                onChange={(e) => setIdentifier(e.target.value)}
                placeholder="98XXXXXXXX / bidder@example.com"
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900 focus:border-nmc-navy focus:outline-none focus:ring-2 focus:ring-nmc-navy/20"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-semibold uppercase tracking-wide text-slate-600">
                {t('auth.password')}
              </label>
              <input
                type="password"
                required
                value={citizenPassword}
                onChange={(e) => setCitizenPassword(e.target.value)}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900 focus:border-nmc-navy focus:outline-none focus:ring-2 focus:ring-nmc-navy/20"
              />
            </div>
            <button
              type="submit"
              disabled={loading}
              className="w-full rounded-lg bg-nmc-navy px-4 py-2.5 text-sm font-semibold text-white transition hover:bg-slate-800 disabled:opacity-50"
            >
              {t('auth.signIn')}
            </button>
          </form>
        )}

        {tab === 'citizen-register' && !pendingCitizenId && (
          <form onSubmit={handleCitizenRegister} className="grid gap-3.5 sm:grid-cols-2">
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">{t('auth.fullName')} *</label>
              <input
                type="text"
                required
                value={regForm.name}
                onChange={(e) => setRegForm({ ...regForm, name: e.target.value })}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">{t('auth.firmName')}</label>
              <input
                type="text"
                value={regForm.firmName}
                onChange={(e) => setRegForm({ ...regForm, firmName: e.target.value })}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">{t('auth.mobile')} *</label>
              <input
                type="text"
                required
                maxLength={10}
                value={regForm.mobile}
                onChange={(e) => setRegForm({ ...regForm, mobile: e.target.value })}
                placeholder="9823012345"
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">{t('auth.email')} *</label>
              <input
                type="email"
                required
                value={regForm.email}
                onChange={(e) => setRegForm({ ...regForm, email: e.target.value })}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">{t('auth.password')} *</label>
              <input
                type="password"
                required
                minLength={8}
                value={regForm.password}
                onChange={(e) => setRegForm({ ...regForm, password: e.target.value })}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">{t('auth.panNo')} *</label>
              <input
                type="text"
                required
                maxLength={10}
                value={regForm.panNo}
                onChange={(e) => setRegForm({ ...regForm, panNo: e.target.value.toUpperCase() })}
                placeholder="ABCDE1234F"
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm uppercase text-slate-900"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">{t('auth.category')}</label>
              <select
                value={regForm.reservationCategory}
                onChange={(e) => setRegForm({ ...regForm, reservationCategory: e.target.value })}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900"
              >
                {['OPEN', 'SC', 'ST', 'OBC', 'VJNT', 'EWS', 'PWD', 'WOMEN'].map((cat) => (
                  <option key={cat} value={cat}>
                    {t(`categories.${cat}`, { defaultValue: cat })}
                  </option>
                ))}
              </select>
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">{t('auth.bankName')}</label>
              <input
                type="text"
                value={regForm.bankName}
                onChange={(e) => setRegForm({ ...regForm, bankName: e.target.value })}
                placeholder="State Bank of India"
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">{t('auth.ifscCode')}</label>
              <input
                type="text"
                maxLength={11}
                value={regForm.ifscCode}
                onChange={(e) => setRegForm({ ...regForm, ifscCode: e.target.value.toUpperCase() })}
                placeholder="SBIN0001234"
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm uppercase text-slate-900"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">{t('auth.accountNo')}</label>
              <input
                type="text"
                value={regForm.accountNo}
                onChange={(e) => setRegForm({ ...regForm, accountNo: e.target.value })}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900"
              />
            </div>
            <div className="sm:col-span-2">
              <button
                type="submit"
                disabled={loading}
                className="w-full rounded-lg bg-amber-600 px-4 py-2.5 text-sm font-semibold text-white transition hover:bg-amber-500 disabled:opacity-50"
              >
                {t('auth.registerBtn')}
              </button>
            </div>
          </form>
        )}

        {tab === 'citizen-register' && pendingCitizenId && (
          <form onSubmit={handleVerifyOtp} className="space-y-4">
            <p className="text-sm text-slate-700">{t('auth.otpPrompt')}</p>
            <input
              type="text"
              required
              maxLength={6}
              value={otpInput}
              onChange={(e) => setOtpInput(e.target.value)}
              placeholder={t('auth.otpPlaceholder')}
              className="w-full rounded-lg border border-slate-300 px-3 py-2 text-center text-lg font-mono tracking-widest text-slate-900"
            />
            <button
              type="submit"
              disabled={loading}
              className="w-full rounded-lg bg-emerald-600 px-4 py-2.5 text-sm font-semibold text-white hover:bg-emerald-500"
            >
              {t('auth.verifyOtpBtn')}
            </button>
          </form>
        )}

        {tab === 'staff-login' && (
          <form onSubmit={handleStaffLogin} className="space-y-4">
            <div className="rounded-lg border border-slate-200 bg-slate-50 p-3">
              <p className="mb-2 text-xs font-semibold text-slate-600">{t('auth.quickFill')}</p>
              <div className="flex flex-wrap gap-1.5">
                {DEV_STAFF.map((item) => (
                  <button
                    key={item.user}
                    type="button"
                    onClick={() => {
                      setStaffUser(item.user);
                      setStaffPassword('Nmc@2026!');
                    }}
                    className="rounded-md border border-slate-300 bg-white px-2.5 py-1 text-xs font-medium text-slate-700 hover:border-nmc-navy hover:text-nmc-navy"
                  >
                    {item.label} ({item.user})
                  </button>
                ))}
              </div>
            </div>
            <div>
              <label className="mb-1 block text-xs font-semibold uppercase tracking-wide text-slate-600">
                {t('auth.staffUser')}
              </label>
              <input
                type="text"
                required
                value={staffUser}
                onChange={(e) => setStaffUser(e.target.value)}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-semibold uppercase tracking-wide text-slate-600">
                {t('auth.password')}
              </label>
              <input
                type="password"
                required
                value={staffPassword}
                onChange={(e) => setStaffPassword(e.target.value)}
                className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900"
              />
            </div>
            <button
              type="submit"
              disabled={loading}
              className="w-full rounded-lg bg-nmc-navy px-4 py-2.5 text-sm font-semibold text-white hover:bg-slate-800 disabled:opacity-50"
            >
              {t('auth.signIn')}
            </button>
          </form>
        )}
      </div>
    </div>
  );
}

