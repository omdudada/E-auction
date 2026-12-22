import { FormEvent, useEffect, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { Link, useNavigate } from 'react-router-dom';
import { ArrowLeft, CheckCircle2, KeyRound, Lock, Mail, Phone, Shield, UserPlus } from 'lucide-react';
import { useAuth } from '../context/AuthContext';

const DEV_STAFF = [
  { user: 'admin', email: 'admin@nmc.gov.in', mobile: '9800000001', label: 'Super Admin' },
  { user: 'dmc_nmc', email: 'dmc@nmc.gov.in', mobile: '9800000002', label: 'DMC' },
  { user: 'estate_pnc', email: 'estate.pnc@nmc.gov.in', mobile: '9800000003', label: 'Estate Officer' },
  { user: 'scrutiny_1', email: 'scrutiny@nmc.gov.in', mobile: '9800000004', label: 'Scrutiny' },
  { user: 'accounts_1', email: 'accounts@nmc.gov.in', mobile: '9800000005', label: 'Accounts' },
];

interface PendingOtpState {
  otpFor: 'citizen' | 'staff';
  loginId: number;
  maskedMobile: string;
  devOtp?: string;
}

export function LoginPage() {
  const { t } = useTranslation();
  const { session, setSession } = useAuth();
  const navigate = useNavigate();

  const [tab, setTab] = useState<'citizen' | 'staff'>('citizen');
  const [citizenEmail, setCitizenEmail] = useState('');
  const [citizenMobile, setCitizenMobile] = useState('');
  const [citizenPassword, setCitizenPassword] = useState('');

  const [staffUser, setStaffUser] = useState('admin');
  const [staffEmail, setStaffEmail] = useState('admin@nmc.gov.in');
  const [staffMobile, setStaffMobile] = useState('9800000001');
  const [staffPassword, setStaffPassword] = useState('');

  const [pendingOtp, setPendingOtp] = useState<PendingOtpState | null>(null);
  const [otpInput, setOtpInput] = useState('');
  const [forgotMode, setForgotMode] = useState(false);
  const [forgotEmail, setForgotEmail] = useState('');
  const [forgotMobile, setForgotMobile] = useState('');
  const [resetTarget, setResetTarget] = useState<PendingOtpState | null>(null);
  const [resetOtp, setResetOtp] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [infoMsg, setInfoMsg] = useState<string | null>(null);

  useEffect(() => {
    if (session) {
      navigate(session.actorType === 'STAFF' ? '/staff/dashboard' : '/bidder/dashboard', {
        replace: true,
      });
    }
  }, [session, navigate]);

  const requestCitizenOtp = async () => {
    setLoading(true);
    setError(null);
    setInfoMsg(null);
    try {
      const res = await fetch('/api/v1/auth/citizen/login', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          email: citizenEmail.trim(),
          mobile: citizenMobile.trim(),
          password: citizenPassword,
        }),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.loginFailed'));
      setPendingOtp({
        otpFor: 'citizen',
        loginId: data.loginId,
        maskedMobile: data.maskedMobile,
        devOtp: data.devOtp,
      });
      setOtpInput('');
      setInfoMsg(t('auth.otpSent'));
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setLoading(false);
    }
  };

  const requestStaffOtp = async () => {
    setLoading(true);
    setError(null);
    setInfoMsg(null);
    try {
      const res = await fetch('/api/v1/auth/staff/login', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          email: staffEmail.trim(),
          mobile: staffMobile.trim(),
          password: staffPassword,
          userName: staffUser.trim() || undefined,
        }),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.staffLoginFailed'));
      setPendingOtp({
        otpFor: 'staff',
        loginId: data.loginId,
        maskedMobile: data.maskedMobile,
        devOtp: data.devOtp,
      });
      setOtpInput('');
      setInfoMsg(t('auth.otpSent'));
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setLoading(false);
    }
  };

  const handleCitizenSubmit = async (e: FormEvent) => {
    e.preventDefault();
    await requestCitizenOtp();
  };

  const handleStaffSubmit = async (e: FormEvent) => {
    e.preventDefault();
    await requestStaffOtp();
  };

  const handleVerifyLoginOtp = async (e: FormEvent) => {
    e.preventDefault();
    if (!pendingOtp) return;
    setLoading(true);
    setError(null);
    try {
      const res = await fetch('/api/v1/auth/otp/verify', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          otpFor: pendingOtp.otpFor,
          loginId: pendingOtp.loginId,
          purpose: 'LOGIN',
          otp: otpInput.trim(),
        }),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.invalidExpiredOtp'));

      if (pendingOtp.otpFor === 'staff') {
        setSession({
          accessToken: data.accessToken,
          actorType: 'STAFF',
          profile: data.user,
        });
        navigate('/staff/dashboard');
      } else {
        setSession({
          accessToken: data.accessToken,
          actorType: 'CITIZEN',
          profile: data.citizen,
        });
        navigate('/bidder/dashboard');
      }
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setLoading(false);
    }
  };

  const switchTab = (nextTab: 'citizen' | 'staff') => {
    setTab(nextTab);
    setPendingOtp(null);
    setOtpInput('');
    setForgotMode(false);
    setResetTarget(null);
    setResetOtp('');
    setNewPassword('');
    setConfirmPassword('');
    setError(null);
    setInfoMsg(null);
  };

  const openForgotPassword = () => {
    setForgotMode(true);
    setPendingOtp(null);
    setResetTarget(null);
    setResetOtp('');
    setNewPassword('');
    setConfirmPassword('');
    setForgotEmail(tab === 'citizen' ? citizenEmail : staffEmail);
    setForgotMobile(tab === 'citizen' ? citizenMobile : staffMobile);
    setError(null);
    setInfoMsg(null);
  };

  const handleRequestResetOtp = async (e: FormEvent) => {
    e.preventDefault();
    setLoading(true);
    setError(null);
    setInfoMsg(null);
    try {
      const res = await fetch('/api/v1/auth/password/forgot', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          otpFor: tab,
          email: forgotEmail.trim(),
          mobile: forgotMobile.trim(),
        }),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.resetOtpFailed'));
      setResetTarget({
        otpFor: tab,
        loginId: data.loginId,
        maskedMobile: data.maskedMobile,
        devOtp: data.devOtp,
      });
      setInfoMsg(data.message || 'Password reset OTP sent.');
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setLoading(false);
    }
  };

  const handleResetPassword = async (e: FormEvent) => {
    e.preventDefault();
    if (!resetTarget) return;
    if (newPassword !== confirmPassword) {
      setError('New password and confirm password do not match.');
      return;
    }
    setLoading(true);
    setError(null);
    setInfoMsg(null);
    try {
      const res = await fetch('/api/v1/auth/password/reset', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          otpFor: resetTarget.otpFor,
          loginId: resetTarget.loginId,
          otp: resetOtp.trim(),
          newPassword,
        }),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.passwordResetFailed'));
      if (resetTarget.otpFor === 'citizen') {
        setCitizenEmail(forgotEmail.trim());
        setCitizenMobile(forgotMobile.trim());
        setCitizenPassword('');
      } else {
        setStaffEmail(forgotEmail.trim());
        setStaffMobile(forgotMobile.trim());
        setStaffPassword('');
      }
      setForgotMode(false);
      setResetTarget(null);
      setResetOtp('');
      setNewPassword('');
      setConfirmPassword('');
      setInfoMsg(data.message || 'Password updated successfully. You can now sign in.');
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="mx-auto max-w-5xl px-4 py-10">
      <div className="grid items-start gap-8 lg:grid-cols-12">
        {/* Left Institutional Security Advisory */}
        <div className="space-y-4 lg:col-span-5">
          <div className="hc-surface rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
            <div className="inline-flex items-center gap-1.5 rounded-full bg-nmc-navy/10 px-3 py-1 text-xs font-bold text-nmc-navy">
              <Lock className="h-3.5 w-3.5" />
              {t('loginPage.securityTitle')}
            </div>
            <h1 className="mt-3 text-xl font-extrabold text-nmc-navy">{t('loginPage.title')}</h1>
            <p className="mt-1 text-xs leading-relaxed text-slate-600">{t('loginPage.subtitle')}</p>

            <ul className="mt-4 space-y-2.5 border-t border-slate-200 pt-4 text-xs leading-relaxed text-slate-700">
              <li className="flex items-start gap-2">
                <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0 text-emerald-600" />
                <span>{t('loginPage.securityPoint1')}</span>
              </li>
              <li className="flex items-start gap-2">
                <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0 text-emerald-600" />
                <span>{t('loginPage.securityPoint2')}</span>
              </li>
              <li className="flex items-start gap-2">
                <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0 text-emerald-600" />
                <span>{t('loginPage.securityPoint3')}</span>
              </li>
            </ul>
          </div>
        </div>

        {/* Right Login Card */}
        <div className="hc-surface overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-md lg:col-span-7">
          <div className="grid grid-cols-2 border-b border-slate-200 bg-slate-50">
            <button
              type="button"
              onClick={() => switchTab('citizen')}
              className={`flex items-center justify-center gap-2 py-3.5 text-sm font-semibold transition ${
                tab === 'citizen'
                  ? 'border-b-2 border-nmc-navy bg-white text-nmc-navy'
                  : 'text-slate-600 hover:text-slate-900'
              }`}
            >
              <KeyRound className="h-4 w-4" />
              {t('auth.citizenLoginTab')}
            </button>
            <button
              type="button"
              onClick={() => switchTab('staff')}
              className={`flex items-center justify-center gap-2 py-3.5 text-sm font-semibold transition ${
                tab === 'staff'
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
            {infoMsg && (
              <div className="mb-4 rounded-lg border border-emerald-200 bg-emerald-50 px-4 py-2.5 text-sm text-emerald-800">
                {infoMsg}
              </div>
            )}

            {pendingOtp ? (
              <form onSubmit={handleVerifyLoginOtp} className="space-y-4">
                <div className="rounded-xl border border-slate-200 bg-slate-50 p-4 text-xs text-slate-700">
                  <p className="font-semibold text-nmc-navy">{t('auth.loginOtpPrompt')}</p>
                  <p className="mt-1">
                    Mobile: <span className="font-mono font-bold">{pendingOtp.maskedMobile}</span>
                  </p>
                  {pendingOtp.devOtp && (
                    <p className="mt-2 inline-block rounded bg-amber-100 px-2.5 py-1 font-mono font-bold text-amber-900">
                      Dev OTP: {pendingOtp.devOtp}
                    </p>
                  )}
                </div>

                <div>
                  <label className="mb-1 block text-xs font-semibold uppercase tracking-wide text-slate-600">
                    6-Digit Mobile OTP
                  </label>
                  <input
                    type="text"
                    required
                    maxLength={6}
                    pattern="[0-9]{6}"
                    value={otpInput}
                    onChange={(e) => setOtpInput(e.target.value.replace(/\D/g, '').slice(0, 6))}
                    placeholder={t('auth.otpPlaceholder')}
                    className="w-full rounded-xl border border-slate-300 px-3.5 py-2.5 font-mono text-base tracking-widest text-slate-900 focus:border-nmc-navy focus:outline-none focus:ring-2 focus:ring-nmc-navy/20"
                  />
                </div>

                <button
                  type="submit"
                  disabled={loading || otpInput.length !== 6}
                  className="w-full rounded-xl bg-nmc-navy px-4 py-3 text-sm font-bold text-white transition hover:bg-slate-800 disabled:opacity-50"
                >
                  {t('auth.verifyLoginOtpBtn')}
                </button>

                <div className="flex items-center justify-between border-t border-slate-200 pt-3 text-xs">
                  <button
                    type="button"
                    onClick={() => {
                      setPendingOtp(null);
                      setOtpInput('');
                      setError(null);
                      setInfoMsg(null);
                    }}
                    className="inline-flex items-center gap-1 font-semibold text-slate-600 hover:text-nmc-navy"
                  >
                    <ArrowLeft className="h-3.5 w-3.5" />
                    {t('auth.backToCredentials')}
                  </button>
                  <button
                    type="button"
                    disabled={loading}
                    onClick={pendingOtp.otpFor === 'staff' ? requestStaffOtp : requestCitizenOtp}
                    className="font-semibold text-amber-700 hover:underline disabled:opacity-50"
                  >
                    {t('auth.resendOtp')}
                  </button>
                </div>
              </form>
            ) : forgotMode ? (
              resetTarget ? (
                <form onSubmit={handleResetPassword} className="space-y-4">
                  <div className="rounded-xl border border-slate-200 bg-slate-50 p-4 text-xs text-slate-700">
                    <p className="font-semibold text-nmc-navy">{t('auth.resetPasswordTitle')}</p>
                    <p className="mt-1">
                      Mobile: <span className="font-mono font-bold">{resetTarget.maskedMobile}</span>
                    </p>
                    {resetTarget.devOtp && (
                      <p className="mt-2 inline-block rounded bg-amber-100 px-2.5 py-1 font-mono font-bold text-amber-900">
                        Dev OTP: {resetTarget.devOtp}
                      </p>
                    )}
                  </div>
                  <div>
                    <label className="mb-1 block text-xs font-semibold uppercase tracking-wide text-slate-600">
                      6-Digit Mobile OTP
                    </label>
                    <input
                      type="text"
                      required
                      maxLength={6}
                      pattern="[0-9]{6}"
                      value={resetOtp}
                      onChange={(e) => setResetOtp(e.target.value.replace(/\D/g, '').slice(0, 6))}
                      placeholder={t('auth.otpPlaceholder')}
                      className="w-full rounded-xl border border-slate-300 px-3.5 py-2.5 font-mono text-base tracking-widest text-slate-900 focus:border-nmc-navy focus:outline-none focus:ring-2 focus:ring-nmc-navy/20"
                    />
                  </div>
                  <div>
                    <label className="mb-1 block text-xs font-semibold uppercase tracking-wide text-slate-600">
                      {t('auth.newPassword')}
                    </label>
                    <input
                      type="password"
                      required
                      minLength={8}
                      value={newPassword}
                      onChange={(e) => setNewPassword(e.target.value)}
                      className="w-full rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm text-slate-900 focus:border-nmc-navy focus:outline-none focus:ring-2 focus:ring-nmc-navy/20"
                    />
                  </div>
                  <div>
                    <label className="mb-1 block text-xs font-semibold uppercase tracking-wide text-slate-600">
                      {t('auth.confirmPassword')}
                    </label>
                    <input
                      type="password"
                      required
                      minLength={8}
                      value={confirmPassword}
                      onChange={(e) => setConfirmPassword(e.target.value)}
                      className="w-full rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm text-slate-900 focus:border-nmc-navy focus:outline-none focus:ring-2 focus:ring-nmc-navy/20"
                    />
                  </div>
                  <button
                    type="submit"
                    disabled={loading || resetOtp.length !== 6}
                    className="w-full rounded-xl bg-nmc-navy px-4 py-3 text-sm font-bold text-white transition hover:bg-slate-800 disabled:opacity-50"
                  >
                    {t('auth.resetPasswordBtn')}
                  </button>
                  <button
                    type="button"
                    onClick={() => {
                      setForgotMode(false);
                      setResetTarget(null);
                      setError(null);
                      setInfoMsg(null);
                    }}
                    className="inline-flex items-center gap-1 text-xs font-semibold text-slate-600 hover:text-nmc-navy"
                  >
                    <ArrowLeft className="h-3.5 w-3.5" />
                    {t('auth.backToSignIn')}
                  </button>
                </form>
              ) : (
                <form onSubmit={handleRequestResetOtp} className="space-y-4">
                  <div className="rounded-xl border border-slate-200 bg-slate-50 p-3 text-xs font-semibold text-nmc-navy">
                    {t('auth.resetPasswordTitle')} ({tab === 'citizen' ? t('auth.citizenLoginTab') : t('auth.staffLoginTab')})
                  </div>
                  <div>
                    <label className="mb-1 flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wide text-slate-600">
                      <Mail className="h-3.5 w-3.5" />
                      {t('auth.email')}
                    </label>
                    <input
                      type="email"
                      required
                      value={forgotEmail}
                      onChange={(e) => setForgotEmail(e.target.value)}
                      placeholder={tab === 'citizen' ? 'bidder@example.com' : 'official@nmc.gov.in'}
                      className="w-full rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm text-slate-900 focus:border-nmc-navy focus:outline-none focus:ring-2 focus:ring-nmc-navy/20"
                    />
                  </div>
                  <div>
                    <label className="mb-1 flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wide text-slate-600">
                      <Phone className="h-3.5 w-3.5" />
                      {t('auth.mobile')}
                    </label>
                    <input
                      type="tel"
                      required
                      maxLength={10}
                      pattern="[6-9][0-9]{9}"
                      value={forgotMobile}
                      onChange={(e) => setForgotMobile(e.target.value.replace(/\D/g, '').slice(0, 10))}
                      placeholder="98XXXXXXXX"
                      className="w-full rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm text-slate-900 focus:border-nmc-navy focus:outline-none focus:ring-2 focus:ring-nmc-navy/20"
                    />
                  </div>
                  <button
                    type="submit"
                    disabled={loading}
                    className="w-full rounded-xl bg-nmc-navy px-4 py-3 text-sm font-bold text-white transition hover:bg-slate-800 disabled:opacity-50"
                  >
                    {t('auth.sendResetOtpBtn')}
                  </button>
                  <button
                    type="button"
                    onClick={() => {
                      setForgotMode(false);
                      setError(null);
                      setInfoMsg(null);
                    }}
                    className="inline-flex items-center gap-1 text-xs font-semibold text-slate-600 hover:text-nmc-navy"
                  >
                    <ArrowLeft className="h-3.5 w-3.5" />
                    {t('auth.backToSignIn')}
                  </button>
                </form>
              )
            ) : tab === 'citizen' ? (
              <form onSubmit={handleCitizenSubmit} className="space-y-4">
                <div>
                  <label className="mb-1 flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wide text-slate-600">
                    <Mail className="h-3.5 w-3.5" />
                    {t('auth.email')}
                  </label>
                  <input
                    type="email"
                    required
                    value={citizenEmail}
                    onChange={(e) => setCitizenEmail(e.target.value)}
                    placeholder="bidder@example.com"
                    className="w-full rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm text-slate-900 focus:border-nmc-navy focus:outline-none focus:ring-2 focus:ring-nmc-navy/20"
                  />
                </div>
                <div>
                  <label className="mb-1 flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wide text-slate-600">
                    <Phone className="h-3.5 w-3.5" />
                    {t('auth.mobile')}
                  </label>
                  <input
                    type="tel"
                    required
                    maxLength={10}
                    pattern="[6-9][0-9]{9}"
                    value={citizenMobile}
                    onChange={(e) => setCitizenMobile(e.target.value.replace(/\D/g, '').slice(0, 10))}
                    placeholder="98XXXXXXXX"
                    className="w-full rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm text-slate-900 focus:border-nmc-navy focus:outline-none focus:ring-2 focus:ring-nmc-navy/20"
                  />
                </div>
                <div>
                  <div className="mb-1 flex items-center justify-between">
                    <label className="block text-xs font-semibold uppercase tracking-wide text-slate-600">
                      {t('auth.password')}
                    </label>
                    <button
                      type="button"
                      onClick={openForgotPassword}
                      className="text-xs font-semibold text-amber-700 hover:underline"
                    >
                      {t('auth.forgotPassword')}
                    </button>
                  </div>
                  <input
                    type="password"
                    required
                    value={citizenPassword}
                    onChange={(e) => setCitizenPassword(e.target.value)}
                    className="w-full rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm text-slate-900 focus:border-nmc-navy focus:outline-none focus:ring-2 focus:ring-nmc-navy/20"
                  />
                </div>
                <button
                  type="submit"
                  disabled={loading}
                  className="w-full rounded-xl bg-nmc-navy px-4 py-3 text-sm font-bold text-white transition hover:bg-slate-800 disabled:opacity-50"
                >
                  {t('auth.sendLoginOtpBtn')}
                </button>
                <div className="border-t border-slate-200 pt-4 text-center text-xs text-slate-600">
                  {t('loginPage.newBidderPrompt')}{' '}
                  <Link
                    to="/register"
                    className="inline-flex items-center gap-1 font-bold text-amber-700 hover:underline"
                  >
                    <UserPlus className="h-3.5 w-3.5" />
                    {t('auth.citizenRegisterTab')}
                  </Link>
                </div>
              </form>
            ) : (
              <form onSubmit={handleStaffSubmit} className="space-y-4">
                <div className="rounded-xl border border-slate-200 bg-slate-50 p-3">
                  <p className="mb-2 text-xs font-semibold text-slate-600">{t('auth.quickFill')}</p>
                  <div className="flex flex-wrap gap-1.5">
                    {DEV_STAFF.map((item) => (
                      <button
                        key={item.user}
                        type="button"
                        onClick={() => {
                          setStaffUser(item.user);
                          setStaffEmail(item.email);
                          setStaffMobile(item.mobile);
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
                  <label className="mb-1 flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wide text-slate-600">
                    <Mail className="h-3.5 w-3.5" />
                    {t('auth.email')}
                  </label>
                  <input
                    type="email"
                    required
                    value={staffEmail}
                    onChange={(e) => {
                      setStaffEmail(e.target.value);
                      setStaffUser('');
                    }}
                    placeholder="official@nmc.gov.in"
                    className="w-full rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm text-slate-900 focus:border-nmc-navy focus:outline-none focus:ring-2 focus:ring-nmc-navy/20"
                  />
                </div>
                <div>
                  <label className="mb-1 flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wide text-slate-600">
                    <Phone className="h-3.5 w-3.5" />
                    {t('auth.mobile')}
                  </label>
                  <input
                    type="tel"
                    required
                    maxLength={10}
                    pattern="[6-9][0-9]{9}"
                    value={staffMobile}
                    onChange={(e) => setStaffMobile(e.target.value.replace(/\D/g, '').slice(0, 10))}
                    placeholder="98XXXXXXXX"
                    className="w-full rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm text-slate-900 focus:border-nmc-navy focus:outline-none focus:ring-2 focus:ring-nmc-navy/20"
                  />
                </div>
                <div>
                  <div className="mb-1 flex items-center justify-between">
                    <label className="block text-xs font-semibold uppercase tracking-wide text-slate-600">
                      {t('auth.password')}
                    </label>
                    <button
                      type="button"
                      onClick={openForgotPassword}
                      className="text-xs font-semibold text-amber-700 hover:underline"
                    >
                      {t('auth.forgotPassword')}
                    </button>
                  </div>
                  <input
                    type="password"
                    required
                    value={staffPassword}
                    onChange={(e) => setStaffPassword(e.target.value)}
                    className="w-full rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm text-slate-900 focus:border-nmc-navy focus:outline-none focus:ring-2 focus:ring-nmc-navy/20"
                  />
                </div>
                <button
                  type="submit"
                  disabled={loading}
                  className="w-full rounded-xl bg-nmc-navy px-4 py-3 text-sm font-bold text-white hover:bg-slate-800 disabled:opacity-50"
                >
                  {t('auth.sendLoginOtpBtn')}
                </button>
              </form>
            )}
          </div>
        </div>
      </div>
    </div>
  );
}
