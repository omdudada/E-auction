import { ReactNode, useEffect, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { Link, NavLink, useNavigate } from 'react-router-dom';
import {
  BookOpen,
  Building2,
  Clock,
  Contrast,
  Gavel,
  Home,
  Languages,
  LayoutDashboard,
  LogIn,
  LogOut,
  Menu,
  ShieldCheck,
  UserPlus,
  X,
} from 'lucide-react';
import { useAuth } from '../context/AuthContext';

export interface HealthResponse {
  status: string;
  serverTimeIst: string;
  dependencies: {
    postgres: { ok: boolean };
    redis: { ok: boolean };
    minio: { ok: boolean };
  };
}

export interface Division {
  division_id: string;
  division_code: string;
  division_name: string;
}

interface PortalLayoutProps {
  children: ReactNode;
  health: HealthResponse | null;
}

export function PortalLayout({ children, health }: PortalLayoutProps) {
  const { t, i18n } = useTranslation();
  const { session, logout } = useAuth();
  const navigate = useNavigate();

  const [highContrast, setHighContrast] = useState(false);
  const [fontScale, setFontScale] = useState<'sm' | 'base' | 'lg'>('base');
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);

  const toggleLanguage = () => {
    const nextLang = i18n.language === 'en' ? 'mr' : 'en';
    window.localStorage.setItem('portal-language', nextLang);
    void i18n.changeLanguage(nextLang);
    document.documentElement.lang = nextLang;
  };

  useEffect(() => {
    document.documentElement.lang = i18n.language;
    document.title = t('documentTitle');
  }, [i18n.language, t]);

  const fontSizeClass =
    fontScale === 'sm' ? 'text-sm' : fontScale === 'lg' ? 'text-lg' : 'text-base';

  const dashboardPath =
    session?.actorType === 'STAFF' ? '/staff/dashboard' : '/bidder/dashboard';

  const navLinkClass = ({ isActive }: { isActive: boolean }) =>
    `flex items-center gap-1.5 px-3.5 py-2.5 text-sm font-medium transition border-b-2 ${
      isActive
        ? 'border-amber-400 bg-white/10 text-amber-300'
        : 'border-transparent text-slate-100 hover:bg-white/10 hover:text-white'
    }`;

  return (
    <div
      className={`flex min-h-screen flex-col ${fontSizeClass} ${
        highContrast ? 'high-contrast' : 'bg-slate-100 text-slate-900'
      }`}
    >
      <a
        href="#main-content"
        className="sr-only focus:not-sr-only focus:absolute focus:left-4 focus:top-2 focus:z-50 focus:rounded focus:bg-nmc-navy focus:px-3 focus:py-2 focus:text-white"
      >
        {t('skipToContent')}
      </a>

      {/* Tier 1: GIGW 3.0 Accessibility & Language Utility Strip */}
      <div className="bg-slate-950 text-xs text-slate-200">
        <div className="mx-auto flex max-w-7xl flex-wrap items-center justify-between gap-2 px-4 py-1.5">
          <div className="flex items-center gap-2">
            <span className="inline-block h-2 w-2 rounded-full bg-amber-400" />
            <span className="font-medium text-slate-300">{t('govBanner')}</span>
          </div>
          <div className="flex flex-wrap items-center gap-3">
            <span className="flex items-center gap-1.5 font-mono text-amber-300">
              <Clock className="h-3.5 w-3.5" />
              {t('serverClock')}: {health?.serverTimeIst ?? '—'}
            </span>
            <div className="flex items-center rounded border border-slate-700 bg-slate-900">
              <button
                type="button"
                onClick={() => setFontScale('sm')}
                className="px-1.5 py-0.5 hover:bg-slate-800"
                aria-label={t('ui.decreaseTextSize')}
              >
                A-
              </button>
              <button
                type="button"
                onClick={() => setFontScale('base')}
                className="border-x border-slate-700 px-1.5 py-0.5 hover:bg-slate-800"
                aria-label={t('ui.resetTextSize')}
              >
                A
              </button>
              <button
                type="button"
                onClick={() => setFontScale('lg')}
                className="px-1.5 py-0.5 hover:bg-slate-800"
                aria-label={t('ui.increaseTextSize')}
              >
                A+
              </button>
            </div>
            <button
              type="button"
              onClick={() => setHighContrast((prev) => !prev)}
              className="flex items-center gap-1 rounded border border-slate-700 px-2 py-0.5 hover:bg-slate-800"
            >
              <Contrast className="h-3.5 w-3.5" />
              {t('highContrast')}
            </button>
            <button
              type="button"
              onClick={toggleLanguage}
              className="flex items-center gap-1 rounded bg-amber-600 px-2.5 py-0.5 font-semibold text-white hover:bg-amber-500"
            >
              <Languages className="h-3.5 w-3.5" />
              {t('languageLabel')}
            </button>
          </div>
        </div>
      </div>

      {/* Tier 2: Official Institutional Brand Bar (GeM / NMC / UPYOG style) */}
      <div className="hc-surface border-b border-slate-200 bg-white">
        <div className="mx-auto flex max-w-7xl items-center justify-between gap-3 px-4 py-3.5">
          <Link to="/" className="flex min-w-0 flex-1 items-center gap-2.5 sm:gap-3.5">
            {/* Civic Emblem Mark */}
            <div className="flex h-12 w-12 shrink-0 items-center justify-center rounded-xl border-2 border-amber-500/40 bg-nmc-navy text-amber-300 shadow-sm">
              <svg viewBox="0 0 36 36" className="h-7 w-7 fill-current" aria-hidden="true">
                <path d="M18 3L4 10v3h28v-3L18 3zm-9 13v11H6v3h24v-3h-3V16h-3v11h-4.5V16h-3v11H12V16H9z" />
              </svg>
            </div>
            <div className="min-w-0">
              <div className="text-sm font-extrabold leading-tight tracking-tight text-nmc-navy sm:text-xl">
                {t('portalTitle')}
              </div>
              <div className="text-xs font-semibold text-amber-700">{t('portalSubtitle')}</div>
              <div className="text-[11px] text-slate-500">{t('deptSubtitle')}</div>
            </div>
          </Link>

          <div className="flex shrink-0 items-center gap-2 sm:gap-3">
            <div className="hidden items-center gap-1.5 rounded-full border border-emerald-200 bg-emerald-50 px-3 py-1 text-xs font-semibold text-emerald-800 lg:flex">
              <ShieldCheck className="h-4 w-4 text-emerald-600" />
              {t('heroBadge')}
            </div>

            <div className="hidden items-center gap-2 md:flex">
              {session ? (
                <>
                  <Link
                    to={dashboardPath}
                    className="flex items-center gap-1.5 rounded-lg bg-nmc-navy px-3.5 py-2 text-xs font-bold text-white shadow-sm hover:bg-slate-800"
                  >
                    <LayoutDashboard className="h-4 w-4" />
                    {session.actorType === 'STAFF'
                      ? t('nav.staffWorkspace')
                      : t('nav.bidderWorkspace')}
                  </Link>
                  <button
                    type="button"
                    onClick={() => {
                      logout();
                      navigate('/');
                    }}
                    className="flex items-center gap-1 rounded-lg border border-slate-300 px-3 py-2 text-xs font-semibold text-slate-700 hover:bg-slate-100"
                  >
                    <LogOut className="h-3.5 w-3.5" />
                    {t('auth.logout')}
                  </button>
                </>
              ) : (
                <>
                  <Link
                    to="/register"
                    className="flex items-center gap-1.5 rounded-lg border border-nmc-navy/30 px-3.5 py-2 text-xs font-bold text-nmc-navy hover:bg-slate-50"
                  >
                    <UserPlus className="h-4 w-4" />
                    {t('nav.register')}
                  </Link>
                  <Link
                    to="/login"
                    className="flex items-center gap-1.5 rounded-lg bg-amber-600 px-4 py-2 text-xs font-bold text-white shadow-sm hover:bg-amber-500"
                  >
                    <LogIn className="h-4 w-4" />
                    {t('nav.login')}
                  </Link>
                </>
              )}
            </div>

            <button
              type="button"
              onClick={() => setMobileMenuOpen((prev) => !prev)}
              className="rounded-lg border border-slate-300 p-2 text-slate-700 md:hidden"
              aria-label={t('ui.toggleMenu')}
            >
              {mobileMenuOpen ? <X className="h-5 w-5" /> : <Menu className="h-5 w-5" />}
            </button>
          </div>
        </div>
      </div>

      {/* Tier 3: Primary Navy Navigation Strip */}
      <nav
        className="sticky top-0 z-40 border-b-2 border-amber-500 bg-nmc-navy text-white shadow"
        aria-label={t('ui.primaryNavigation')}
      >
        <div className="mx-auto hidden max-w-7xl items-center justify-between px-4 md:flex">
          <div className="flex items-center">
            <NavLink to="/" end className={navLinkClass}>
              <Home className="h-4 w-4" />
              {t('nav.home')}
            </NavLink>
            <NavLink to="/auctions" className={navLinkClass}>
              <Gavel className="h-4 w-4" />
              {t('nav.auctions')}
            </NavLink>
            <NavLink to="/guidelines" className={navLinkClass}>
              <BookOpen className="h-4 w-4" />
              {t('nav.guidelines')}
            </NavLink>
            {session && (
              <NavLink to={dashboardPath} className={navLinkClass}>
                <LayoutDashboard className="h-4 w-4" />
                {session.actorType === 'STAFF'
                  ? t('nav.staffWorkspace')
                  : t('nav.bidderWorkspace')}
              </NavLink>
            )}
          </div>
          {session && (
            <div className="text-xs text-slate-200">
              {String(session.profile.name ?? '')} (
              <span className="font-semibold text-amber-300">
                {session.actorType === 'STAFF'
                  ? t(`staffRoles.${String(session.profile.roleName ?? 'STAFF')}`, {
                      defaultValue: String(session.profile.roleName ?? 'STAFF'),
                    })
                  : 'BIDDER'}
              </span>
              )
            </div>
          )}
        </div>

        {/* Mobile Drawer */}
        {mobileMenuOpen && (
          <div className="border-t border-white/15 bg-slate-900 px-4 py-3 md:hidden">
            <div className="flex flex-col gap-1">
              <NavLink to="/" end className={navLinkClass} onClick={() => setMobileMenuOpen(false)}>
                <Home className="h-4 w-4" />
                {t('nav.home')}
              </NavLink>
              <NavLink
                to="/auctions"
                className={navLinkClass}
                onClick={() => setMobileMenuOpen(false)}
              >
                <Gavel className="h-4 w-4" />
                {t('nav.auctions')}
              </NavLink>
              <NavLink
                to="/guidelines"
                className={navLinkClass}
                onClick={() => setMobileMenuOpen(false)}
              >
                <BookOpen className="h-4 w-4" />
                {t('nav.guidelines')}
              </NavLink>
              {session ? (
                <>
                  <NavLink
                    to={dashboardPath}
                    className={navLinkClass}
                    onClick={() => setMobileMenuOpen(false)}
                  >
                    <LayoutDashboard className="h-4 w-4" />
                    {session.actorType === 'STAFF'
                      ? t('nav.staffWorkspace')
                      : t('nav.bidderWorkspace')}
                  </NavLink>
                  <button
                    type="button"
                    onClick={() => {
                      logout();
                      setMobileMenuOpen(false);
                      navigate('/');
                    }}
                    className="flex items-center gap-1.5 px-3.5 py-2 text-left text-sm font-medium text-rose-300"
                  >
                    <LogOut className="h-4 w-4" />
                    {t('auth.logout')}
                  </button>
                </>
              ) : (
                <>
                  <NavLink
                    to="/register"
                    className={navLinkClass}
                    onClick={() => setMobileMenuOpen(false)}
                  >
                    <UserPlus className="h-4 w-4" />
                    {t('nav.register')}
                  </NavLink>
                  <NavLink
                    to="/login"
                    className={navLinkClass}
                    onClick={() => setMobileMenuOpen(false)}
                  >
                    <LogIn className="h-4 w-4" />
                    {t('nav.login')}
                  </NavLink>
                </>
              )}
            </div>
          </div>
        )}
      </nav>

      {/* Main Page Content */}
      <main id="main-content" className="flex-1">
        {children}
      </main>

      {/* Standardized Indian Government Footer */}
      <footer className="hc-surface mt-12 border-t-4 border-amber-500 bg-slate-900 text-slate-300">
        <div className="mx-auto grid max-w-7xl gap-6 px-4 py-8 text-xs sm:grid-cols-4">
          <div className="sm:col-span-2">
            <div className="flex items-center gap-2 text-sm font-bold text-white">
              <Building2 className="h-4 w-4 text-amber-400" />
              {t('portalTitle')}
            </div>
            <p className="mt-2 max-w-md leading-relaxed text-slate-400">{t('footer.about')}</p>
            <p className="mt-3 text-slate-500">{t('footer.lastUpdated')}</p>
          </div>
          <div>
            <div className="font-bold text-white">{t('footer.quickLinks')}</div>
            <ul className="mt-2 space-y-1.5">
              <li>
                <Link to="/auctions" className="hover:text-amber-300">
                  {t('nav.auctions')}
                </Link>
              </li>
              <li>
                <Link to="/guidelines" className="hover:text-amber-300">
                  {t('nav.guidelines')}
                </Link>
              </li>
              <li>
                <Link to="/register" className="hover:text-amber-300">
                  {t('nav.register')}
                </Link>
              </li>
              <li>
                <Link to="/login" className="hover:text-amber-300">
                  {t('nav.login')}
                </Link>
              </li>
            </ul>
          </div>
          <div>
            <div className="flex items-center gap-1.5 font-bold text-white">
              <ShieldCheck className="h-4 w-4 text-emerald-400" />
              {t('footer.compliance')}
            </div>
            <p className="mt-2 leading-relaxed text-slate-400">{t('footer.complianceDesc')}</p>
            {health && (
              <div className="mt-2.5 flex flex-wrap gap-1.5">
                {Object.entries(health.dependencies).map(([k, v]) => (
                  <span
                    key={k}
                    className={`rounded px-2 py-0.5 font-mono uppercase ${
                      v.ok ? 'bg-emerald-950 text-emerald-300' : 'bg-rose-950 text-rose-300'
                    }`}
                  >
                    {k}:{v.ok ? 'OK' : 'DOWN'}
                  </span>
                ))}
              </div>
            )}
          </div>
        </div>
        <div className="border-t border-slate-800 bg-slate-950 py-3 text-center text-xs text-slate-500">
          {t('footer.copyright')}
        </div>
      </footer>
    </div>
  );
}
