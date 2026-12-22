import { FormEvent, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { Link, useNavigate } from 'react-router-dom';
import {
  ArrowRight,
  BellRing,
  Building2,
  CreditCard,
  FileCheck2,
  Gavel,
  Landmark,
  MapPin,
  Radio,
  Search,
  Shield,
  ShieldCheck,
  UserCheck,
  UserPlus,
} from 'lucide-react';
import { Division } from '../components/PortalLayout';
import { AuctionItem } from '../components/PublicAuctionsPanel';

interface HomePageProps {
  divisions: Division[];
  auctions: AuctionItem[];
}

export function HomePage({ divisions, auctions }: HomePageProps) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const [searchTerm, setSearchTerm] = useState('');

  const liveCount = auctions.filter((a) => a.auctionStatus === 'LIVE').length;
  const openCount = auctions.filter(
    (a) => a.auctionStatus === 'PUBLISHED' || a.auctionStatus === 'SCRUTINY',
  ).length;
  const totalReserve = auctions.reduce((sum, a) => sum + Number(a.baseReservePrice || 0), 0);
  const scheduleRows = auctions.slice(0, 6);

  const steps = [
    { num: '01', title: t('home.step1Title'), desc: t('home.step1Desc'), icon: UserPlus },
    { num: '02', title: t('home.step2Title'), desc: t('home.step2Desc'), icon: CreditCard },
    { num: '03', title: t('home.step3Title'), desc: t('home.step3Desc'), icon: FileCheck2 },
    { num: '04', title: t('home.step4Title'), desc: t('home.step4Desc'), icon: Gavel },
  ];

  const formatInr = (val: number) =>
    new Intl.NumberFormat('en-IN', {
      style: 'currency',
      currency: 'INR',
      maximumFractionDigits: 0,
    }).format(val);

  const handleHeroSearch = (e: FormEvent) => {
    e.preventDefault();
    const q = searchTerm.trim();
    navigate(q ? `/auctions?q=${encodeURIComponent(q)}` : '/auctions');
  };

  return (
    <div>
      {/* Hero Band with Central Search & Official Notice Board (GeM / eAuction / MSTC pattern) */}
      <section className="hc-surface bg-gradient-to-br from-nmc-navy via-slate-900 to-slate-950 text-white">
        <div className="mx-auto max-w-7xl px-4 py-10 sm:py-12">
          <div className="grid items-start gap-8 lg:grid-cols-12">
            {/* Left: Headline + Search Bar */}
            <div className="lg:col-span-7">
              <span className="inline-flex items-center gap-1.5 rounded-full border border-amber-400/40 bg-amber-500/15 px-3 py-1 text-xs font-semibold text-amber-300">
                <ShieldCheck className="h-3.5 w-3.5" />
                {t('heroBadge')}
              </span>
              <h1 className="mt-3 text-2xl font-extrabold tracking-tight sm:text-4xl">
                {t('heroHeadline')}
              </h1>
              <p className="mt-2.5 max-w-2xl text-sm leading-relaxed text-slate-300">
                {t('heroSubtext')}
              </p>

              {/* Central Search Box */}
              <form
                onSubmit={handleHeroSearch}
                className="mt-5 flex flex-col gap-2 rounded-2xl border border-white/20 bg-white p-2 shadow-xl sm:flex-row"
              >
                <div className="relative flex-1">
                  <Search className="pointer-events-none absolute left-3 top-2.5 h-4 w-4 text-slate-400" />
                  <input
                    type="text"
                    value={searchTerm}
                    onChange={(e) => setSearchTerm(e.target.value)}
                    placeholder={t('home.searchPlaceholder')}
                    className="w-full rounded-xl bg-transparent py-2 pl-9 pr-3 text-sm text-slate-900 placeholder:text-slate-400 focus:outline-none"
                  />
                </div>
                <button
                  type="submit"
                  className="inline-flex items-center justify-center gap-1.5 rounded-xl bg-amber-600 px-5 py-2.5 text-sm font-bold text-white transition hover:bg-amber-500"
                >
                  <Search className="h-4 w-4" />
                  {t('home.searchBtn')}
                </button>
              </form>

              {/* Quick Filter Pills */}
              <div className="mt-3 flex flex-wrap items-center gap-2 text-xs">
                <span className="text-slate-400">{t('home.quickFilterLabel')}</span>
                {['OPEN', 'WOMEN', 'SC', 'OBC'].map((cat) => (
                  <Link
                    key={cat}
                    to={`/auctions?category=${cat}`}
                    className="rounded-full border border-white/20 bg-white/10 px-3 py-1 font-medium text-slate-200 hover:bg-white/20"
                  >
                    {t(`categories.${cat}`, { defaultValue: cat })}
                  </Link>
                ))}
              </div>
            </div>

            {/* Right: Official Notice Board / Announcements */}
            <div className="lg:col-span-5">
              <div className="rounded-2xl border border-amber-400/30 bg-slate-900/80 p-5 shadow-lg backdrop-blur">
                <div className="flex items-center justify-between border-b border-white/15 pb-3">
                  <h2 className="flex items-center gap-2 text-sm font-bold text-amber-300">
                    <BellRing className="h-4 w-4" />
                    {t('home.noticeBoardTitle')}
                  </h2>
                  <span className="rounded bg-emerald-500/20 px-2 py-0.5 text-[10px] font-bold uppercase text-emerald-300">
                    {t('home.livePortal')}
                  </span>
                </div>
                <ul className="mt-3 space-y-2.5 text-xs leading-relaxed text-slate-200">
                  <li className="flex gap-2 rounded-lg bg-white/5 p-2.5">
                    <span className="font-mono font-bold text-amber-400">01</span>
                    <span>{t('home.notice1')}</span>
                  </li>
                  <li className="flex gap-2 rounded-lg bg-white/5 p-2.5">
                    <span className="font-mono font-bold text-amber-400">02</span>
                    <span>{t('home.notice2')}</span>
                  </li>
                  <li className="flex gap-2 rounded-lg bg-white/5 p-2.5">
                    <span className="font-mono font-bold text-amber-400">03</span>
                    <span>{t('home.notice3')}</span>
                  </li>
                </ul>
              </div>
            </div>
          </div>

          {/* Real-Time Platform Metrics Strip */}
          <div className="mt-8 grid grid-cols-2 gap-3 border-t border-white/15 pt-6 sm:grid-cols-4">
            <div className="rounded-xl border border-white/15 bg-white/10 px-4 py-3">
              <div className="text-xs text-slate-300">{t('home.statDivisions')}</div>
              <div className="mt-0.5 text-2xl font-extrabold text-amber-300">
                {divisions.length || 6}
              </div>
            </div>
            <div className="rounded-xl border border-white/15 bg-white/10 px-4 py-3">
              <div className="text-xs text-slate-300">{t('home.statOpenTenders')}</div>
              <div className="mt-0.5 text-2xl font-extrabold text-white">{openCount}</div>
            </div>
            <div className="rounded-xl border border-white/15 bg-white/10 px-4 py-3">
              <div className="flex items-center gap-1 text-xs text-emerald-300">
                <Radio className="h-3.5 w-3.5 animate-pulse" />
                {t('home.statLiveNow')}
              </div>
              <div className="mt-0.5 text-2xl font-extrabold text-emerald-300">{liveCount}</div>
            </div>
            <div className="rounded-xl border border-white/15 bg-white/10 px-4 py-3">
              <div className="text-xs text-slate-300">{t('home.statSecurity')}</div>
              <div className="mt-0.5 text-xl font-extrabold text-amber-200">
                {formatInr(totalReserve)}
              </div>
            </div>
          </div>
        </div>
      </section>

      <div className="mx-auto max-w-7xl space-y-10 px-4 py-8">
        {/* Live & Upcoming E-Auction Schedule Board (eAuction / MSTC tabular style) */}
        <section className="hc-surface overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-sm">
          <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-200 bg-slate-50 px-6 py-4">
            <div>
              <h2 className="flex items-center gap-2 text-lg font-bold text-nmc-navy">
                <Gavel className="h-5 w-5 text-amber-600" />
                {t('home.tenderBoardTitle')}
              </h2>
              <p className="text-xs text-slate-600">{t('home.tenderBoardSub')}</p>
            </div>
            <Link
              to="/auctions"
              className="inline-flex items-center gap-1.5 rounded-lg bg-nmc-navy px-3.5 py-2 text-xs font-bold text-white hover:bg-slate-800"
            >
              {t('home.viewAllAuctions')}
              <ArrowRight className="h-3.5 w-3.5" />
            </Link>
          </div>

          {scheduleRows.length === 0 ? (
            <p className="p-8 text-center text-sm text-slate-500">{t('catalog.empty')}</p>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-left text-xs">
                <thead className="bg-slate-100 text-slate-700">
                  <tr>
                    <th className="px-4 py-3 font-bold">{t('ui.tenderNo')}</th>
                    <th className="px-4 py-3 font-bold">{t('ui.divisionProperty')}</th>
                    <th className="px-4 py-3 font-bold">{t('ui.category')}</th>
                    <th className="px-4 py-3 font-bold">{t('ui.reservePrice')}</th>
                    <th className="px-4 py-3 font-bold">{t('ui.emd')}</th>
                    <th className="px-4 py-3 font-bold">{t('ui.status')}</th>
                    <th className="px-4 py-3 text-right font-bold">{t('ui.action')}</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {scheduleRows.map((item) => (
                    <tr key={item.auctionId} className="hover:bg-slate-50/80">
                      <td className="px-4 py-3 font-mono font-bold text-nmc-navy">
                        {item.tenderNo}
                      </td>
                      <td className="px-4 py-3">
                        <div className="font-semibold text-slate-900">{item.auctionTitle}</div>
                        <div className="text-slate-500">
                          {t(`divisions.${item.divisionCode}`, { defaultValue: item.divisionName })}{' '}
                          • {item.complexName} • {t('ui.shop')} {item.shopNo} (
                          {item.carpetAreaSqft} {t('ui.squareFeet')})
                        </div>
                      </td>
                      <td className="px-4 py-3">
                        <span className="rounded bg-amber-100 px-2 py-0.5 font-semibold text-amber-800">
                          {t(`categories.${item.reservedCategory}`, {
                            defaultValue: item.reservedCategory,
                          })}
                        </span>
                      </td>
                      <td className="px-4 py-3 font-bold text-slate-900">
                        {formatInr(item.baseReservePrice)}
                      </td>
                      <td className="px-4 py-3 font-semibold text-slate-700">
                        {formatInr(item.emdAmount)}
                      </td>
                      <td className="px-4 py-3">
                        <span
                          className={`rounded-full px-2.5 py-0.5 font-semibold ${
                            item.auctionStatus === 'LIVE'
                              ? 'bg-emerald-600 text-white'
                              : 'bg-slate-100 text-slate-800'
                          }`}
                        >
                          {t(`auctionStatuses.${item.auctionStatus}`, {
                            defaultValue: item.auctionStatus,
                          })}
                        </span>
                      </td>
                      <td className="px-4 py-3 text-right">
                        <Link
                          to={`/auctions?q=${encodeURIComponent(item.tenderNo)}`}
                          className="inline-flex items-center gap-1 rounded-lg border border-nmc-navy/30 px-2.5 py-1 font-semibold text-nmc-navy hover:bg-nmc-navy hover:text-white"
                        >
                          {t('home.inspectTender')}
                        </Link>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>

        {/* Stakeholder Portals (GeM / UPYOG two-column citizen vs official cards) */}
        <section>
          <h2 className="mb-4 text-lg font-bold text-nmc-navy">{t('home.stakeholderTitle')}</h2>
          <div className="grid gap-5 md:grid-cols-2">
            <div className="hc-surface flex flex-col justify-between rounded-2xl border-l-4 border-l-amber-500 border-y border-r border-slate-200 bg-white p-6 shadow-sm">
              <div>
                <div className="flex items-center gap-2 text-base font-bold text-nmc-navy">
                  <UserCheck className="h-5 w-5 text-amber-600" />
                  {t('home.citizenCardTitle')}
                </div>
                <p className="mt-2 text-xs leading-relaxed text-slate-600">
                  {t('home.citizenCardDesc')}
                </p>
              </div>
              <div className="mt-4 flex flex-wrap gap-2">
                <Link
                  to="/login"
                  className="rounded-lg bg-amber-600 px-4 py-2 text-xs font-bold text-white hover:bg-amber-500"
                >
                  {t('home.citizenCardBtn')}
                </Link>
                <Link
                  to="/register"
                  className="rounded-lg border border-slate-300 px-4 py-2 text-xs font-bold text-slate-700 hover:bg-slate-50"
                >
                  {t('home.registerBidderBtn')}
                </Link>
              </div>
            </div>

            <div className="hc-surface flex flex-col justify-between rounded-2xl border-l-4 border-l-nmc-navy border-y border-r border-slate-200 bg-white p-6 shadow-sm">
              <div>
                <div className="flex items-center gap-2 text-base font-bold text-nmc-navy">
                  <Shield className="h-5 w-5 text-nmc-navy" />
                  {t('home.staffCardTitle')}
                </div>
                <p className="mt-2 text-xs leading-relaxed text-slate-600">
                  {t('home.staffCardDesc')}
                </p>
              </div>
              <div className="mt-4">
                <Link
                  to="/login"
                  className="inline-block rounded-lg bg-nmc-navy px-4 py-2 text-xs font-bold text-white hover:bg-slate-800"
                >
                  {t('home.staffCardBtn')}
                </Link>
              </div>
            </div>
          </div>
        </section>

        {/* 4-Step Lifecycle */}
        <section>
          <div className="mb-4">
            <h2 className="text-lg font-bold text-nmc-navy">{t('home.howItWorksTitle')}</h2>
            <p className="text-xs text-slate-600">{t('home.howItWorksSub')}</p>
          </div>
          <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
            {steps.map(({ num, title, desc, icon: Icon }) => (
              <div
                key={num}
                className="hc-surface rounded-2xl border border-slate-200 bg-white p-5 shadow-sm"
              >
                <div className="flex items-center justify-between">
                  <span className="rounded bg-nmc-navy/10 px-2 py-0.5 font-mono text-xs font-bold text-nmc-navy">
                    {t('ui.step')} {num}
                  </span>
                  <Icon className="h-5 w-5 text-amber-600" />
                </div>
                <h3 className="mt-3 text-sm font-bold text-slate-900">{title}</h3>
                <p className="mt-1.5 text-xs leading-relaxed text-slate-600">{desc}</p>
              </div>
            ))}
          </div>
        </section>

        {/* 6 NMC Administrative Divisions */}
        <section>
          <div className="mb-4 flex items-center justify-between">
            <h2 className="flex items-center gap-2 text-lg font-bold text-nmc-navy">
              <Landmark className="h-5 w-5 text-amber-600" />
              {t('divisionsTitle')}
            </h2>
            <Link to="/auctions" className="text-xs font-semibold text-nmc-navy hover:underline">
              {t('home.viewAllAuctions')} →
            </Link>
          </div>
          <div className="grid gap-3 sm:grid-cols-2 md:grid-cols-3 lg:grid-cols-6">
            {divisions.map((div) => {
              const count = auctions.filter(
                (a) => String(a.divisionId) === div.division_id,
              ).length;
              return (
                <Link
                  key={div.division_id}
                  to={`/auctions?division=${div.division_id}`}
                  className="hc-surface group rounded-xl border border-slate-200 bg-white p-4 shadow-sm transition hover:border-amber-500 hover:shadow"
                >
                  <div className="flex items-center justify-between">
                    <span className="font-mono text-xs font-bold text-amber-700">
                      {div.division_code}
                    </span>
                    <MapPin className="h-4 w-4 text-slate-400 group-hover:text-amber-600" />
                  </div>
                  <div className="mt-2 flex items-center gap-1.5 font-bold text-slate-900">
                    <Building2 className="h-3.5 w-3.5 text-slate-400" />
                    {t(`divisions.${div.division_code}`, { defaultValue: div.division_name })}
                  </div>
                  <div className="mt-1 text-xs text-slate-500">
                    {count} {t('home.tendersCount')}
                  </div>
                </Link>
              );
            })}
          </div>
        </section>
      </div>
    </div>
  );
}
