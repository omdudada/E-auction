import { FormEvent, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { Link, useNavigate } from 'react-router-dom';
import { CheckCircle2, UserPlus } from 'lucide-react';

export function RegisterPage() {
  const { t } = useTranslation();
  const navigate = useNavigate();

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
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [info, setInfo] = useState<string | null>(null);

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
      navigate('/login');
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="mx-auto max-w-2xl px-4 py-10">
      <div className="mb-6 text-center">
        <span className="inline-flex items-center gap-1.5 rounded-full bg-amber-100 px-3 py-1 text-xs font-semibold text-amber-800">
          <UserPlus className="h-3.5 w-3.5" />
          {t('auth.citizenRegisterTab')}
        </span>
        <h1 className="mt-2 text-2xl font-bold text-nmc-navy">{t('registerPage.title')}</h1>
        <p className="mt-1 text-sm text-slate-600">{t('registerPage.subtitle')}</p>
      </div>

      <div className="hc-surface rounded-2xl border border-slate-200 bg-white p-6 shadow-md">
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

        {!pendingCitizenId ? (
          <form onSubmit={handleCitizenRegister} className="grid gap-4 sm:grid-cols-2">
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">
                {t('auth.fullName')} *
              </label>
              <input
                type="text"
                required
                value={regForm.name}
                onChange={(e) => setRegForm({ ...regForm, name: e.target.value })}
                className="w-full rounded-xl border border-slate-300 px-3 py-2 text-sm text-slate-900"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">
                {t('auth.firmName')}
              </label>
              <input
                type="text"
                value={regForm.firmName}
                onChange={(e) => setRegForm({ ...regForm, firmName: e.target.value })}
                className="w-full rounded-xl border border-slate-300 px-3 py-2 text-sm text-slate-900"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">
                {t('auth.mobile')} *
              </label>
              <input
                type="text"
                required
                maxLength={10}
                value={regForm.mobile}
                onChange={(e) => setRegForm({ ...regForm, mobile: e.target.value })}
                placeholder="9823012345"
                className="w-full rounded-xl border border-slate-300 px-3 py-2 text-sm text-slate-900"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">
                {t('auth.email')} *
              </label>
              <input
                type="email"
                required
                value={regForm.email}
                onChange={(e) => setRegForm({ ...regForm, email: e.target.value })}
                className="w-full rounded-xl border border-slate-300 px-3 py-2 text-sm text-slate-900"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">
                {t('auth.password')} *
              </label>
              <input
                type="password"
                required
                minLength={8}
                value={regForm.password}
                onChange={(e) => setRegForm({ ...regForm, password: e.target.value })}
                className="w-full rounded-xl border border-slate-300 px-3 py-2 text-sm text-slate-900"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">
                {t('auth.panNo')} *
              </label>
              <input
                type="text"
                required
                maxLength={10}
                value={regForm.panNo}
                onChange={(e) => setRegForm({ ...regForm, panNo: e.target.value.toUpperCase() })}
                placeholder="ABCDE1234F"
                className="w-full rounded-xl border border-slate-300 px-3 py-2 text-sm uppercase text-slate-900"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">
                {t('auth.category')}
              </label>
              <select
                value={regForm.reservationCategory}
                onChange={(e) => setRegForm({ ...regForm, reservationCategory: e.target.value })}
                className="w-full rounded-xl border border-slate-300 px-3 py-2 text-sm text-slate-900"
              >
                {['OPEN', 'SC', 'ST', 'OBC', 'VJNT', 'EWS', 'PWD', 'WOMEN'].map((cat) => (
                  <option key={cat} value={cat}>
                    {t(`categories.${cat}`, { defaultValue: cat })}
                  </option>
                ))}
              </select>
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">
                {t('auth.bankName')}
              </label>
              <input
                type="text"
                value={regForm.bankName}
                onChange={(e) => setRegForm({ ...regForm, bankName: e.target.value })}
                placeholder="State Bank of India"
                className="w-full rounded-xl border border-slate-300 px-3 py-2 text-sm text-slate-900"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">
                {t('auth.ifscCode')}
              </label>
              <input
                type="text"
                maxLength={11}
                value={regForm.ifscCode}
                onChange={(e) => setRegForm({ ...regForm, ifscCode: e.target.value.toUpperCase() })}
                placeholder="SBIN0001234"
                className="w-full rounded-xl border border-slate-300 px-3 py-2 text-sm uppercase text-slate-900"
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">
                {t('auth.accountNo')}
              </label>
              <input
                type="text"
                value={regForm.accountNo}
                onChange={(e) => setRegForm({ ...regForm, accountNo: e.target.value })}
                className="w-full rounded-xl border border-slate-300 px-3 py-2 text-sm text-slate-900"
              />
            </div>
            <div className="sm:col-span-2">
              <button
                type="submit"
                disabled={loading}
                className="w-full rounded-xl bg-amber-600 px-4 py-3 text-sm font-bold text-white transition hover:bg-amber-500 disabled:opacity-50"
              >
                {t('auth.registerBtn')}
              </button>
            </div>
          </form>
        ) : (
          <form onSubmit={handleVerifyOtp} className="space-y-4">
            <p className="text-sm text-slate-700">{t('auth.otpPrompt')}</p>
            <input
              type="text"
              required
              maxLength={6}
              value={otpInput}
              onChange={(e) => setOtpInput(e.target.value)}
              placeholder={t('auth.otpPlaceholder')}
              className="w-full rounded-xl border border-slate-300 px-3 py-3 text-center font-mono text-xl tracking-widest text-slate-900"
            />
            <button
              type="submit"
              disabled={loading}
              className="flex w-full items-center justify-center gap-2 rounded-xl bg-emerald-700 px-4 py-3 text-sm font-bold text-white hover:bg-emerald-600"
            >
              <CheckCircle2 className="h-4 w-4" />
              {t('auth.verifyOtpBtn')}
            </button>
          </form>
        )}

        <div className="mt-5 border-t border-slate-200 pt-4 text-center text-xs text-slate-600">
          {t('registerPage.alreadyRegistered')}{' '}
          <Link to="/login" className="font-bold text-nmc-navy hover:underline">
            {t('auth.signIn')} →
          </Link>
        </div>
      </div>
    </div>
  );
}
