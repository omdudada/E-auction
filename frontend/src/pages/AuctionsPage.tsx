import { useEffect, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { ExternalLink, Gavel, LayoutGrid, List, MapPin, Search, ShieldCheck } from 'lucide-react';
import { Division } from '../components/PortalLayout';
import { AuctionItem } from '../components/PublicAuctionsPanel';
import { LiveAuctionRoomModal } from '../components/LiveAuctionRoomModal';
import { useAuth } from '../context/AuthContext';

interface AuctionsPageProps {
  auctions: AuctionItem[];
  divisions: Division[];
  onRefreshAuctions: () => void;
}

const STATUS_TABS = ['ALL', 'LIVE', 'PUBLISHED', 'SCRUTINY', 'CLOSED', 'AWARDED'];

export function AuctionsPage({ auctions, divisions, onRefreshAuctions }: AuctionsPageProps) {
  const { t } = useTranslation();
  const { session } = useAuth();
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();

  const [selectedDiv, setSelectedDiv] = useState<string>(
    searchParams.get('division') ?? 'ALL',
  );
  const [categoryFilter, setCategoryFilter] = useState<string>(
    searchParams.get('category') ?? 'ALL',
  );
  const [statusFilter, setStatusFilter] = useState<string>('ALL');
  const [query, setQuery] = useState<string>(searchParams.get('q') ?? '');
  const [viewMode, setViewMode] = useState<'table' | 'cards'>(() =>
    window.matchMedia('(max-width: 767px)').matches ? 'cards' : 'table',
  );
  const [applyingId, setApplyingId] = useState<number | null>(null);
  const [applyBanner, setApplyBanner] = useState<{ type: 'ok' | 'err'; text: string } | null>(null);
  const [activeRoomId, setActiveRoomId] = useState<number | null>(null);

  useEffect(() => {
    const paramDiv = searchParams.get('division');
    const paramQ = searchParams.get('q');
    const paramCat = searchParams.get('category');
    if (paramDiv) setSelectedDiv(paramDiv);
    if (paramQ !== null) setQuery(paramQ);
    if (paramCat) setCategoryFilter(paramCat);
  }, [searchParams]);

  const handleSelectDivision = (divId: string) => {
    setSelectedDiv(divId);
    if (divId === 'ALL') {
      searchParams.delete('division');
    } else {
      searchParams.set('division', divId);
    }
    setSearchParams(searchParams, { replace: true });
  };

  const filtered = auctions.filter((a) => {
    if (selectedDiv !== 'ALL' && String(a.divisionId) !== selectedDiv) return false;
    if (categoryFilter !== 'ALL' && a.reservedCategory !== categoryFilter) return false;
    if (statusFilter !== 'ALL' && a.auctionStatus !== statusFilter) return false;
    if (query.trim()) {
      const q = query.trim().toLowerCase();
      const hay = `${a.tenderNo} ${a.auctionTitle} ${a.complexName} ${a.shopNo} ${a.divisionName}`.toLowerCase();
      if (!hay.includes(q)) return false;
    }
    return true;
  });

  const formatInr = (val: number) =>
    new Intl.NumberFormat('en-IN', {
      style: 'currency',
      currency: 'INR',
      maximumFractionDigits: 0,
    }).format(val);

  const handleApply = async (auctionId: number) => {
    if (!session) {
      navigate('/login');
      return;
    }
    setApplyingId(auctionId);
    setApplyBanner(null);
    try {
      const res = await fetch('/api/v1/applications', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${session.accessToken}`,
        },
        body: JSON.stringify({ auctionId }),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.applicationFailed'));
      setApplyBanner({ type: 'ok', text: t('catalog.appliedMsg') });
    } catch (err) {
      setApplyBanner({ type: 'err', text: (err as Error).message });
    } finally {
      setApplyingId(null);
    }
  };

  return (
    <div className="mx-auto max-w-7xl space-y-6 px-4 py-8">
      <div className="hc-surface rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div>
            <h1 className="flex items-center gap-2 text-2xl font-bold text-nmc-navy">
              <Gavel className="h-6 w-6 text-amber-600" />
              {t('catalog.title')}
            </h1>
            <p className="mt-1 text-sm text-slate-600">{t('catalog.subtitle')}</p>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <div className="relative w-full sm:w-64">
              <Search className="pointer-events-none absolute left-3 top-2.5 h-4 w-4 text-slate-400" />
              <input
                type="text"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder={t('auctionsPage.searchPlaceholder')}
                className="w-full rounded-xl border border-slate-300 bg-slate-50 py-2 pl-9 pr-3 text-sm text-slate-900 focus:border-nmc-navy focus:bg-white focus:outline-none"
              />
            </div>
            <div className="flex rounded-xl border border-slate-200 bg-slate-100 p-0.5 text-xs font-semibold">
              <button
                type="button"
                onClick={() => setViewMode('table')}
                className={`flex items-center gap-1 rounded-lg px-2.5 py-1.5 ${
                  viewMode === 'table' ? 'bg-white text-nmc-navy shadow-sm' : 'text-slate-600'
                }`}
              >
                <List className="h-3.5 w-3.5" />
                {t('auctionsPage.tableView')}
              </button>
              <button
                type="button"
                onClick={() => setViewMode('cards')}
                className={`flex items-center gap-1 rounded-lg px-2.5 py-1.5 ${
                  viewMode === 'cards' ? 'bg-white text-nmc-navy shadow-sm' : 'text-slate-600'
                }`}
              >
                <LayoutGrid className="h-3.5 w-3.5" />
                {t('auctionsPage.cardView')}
              </button>
            </div>
          </div>
        </div>

        {/* Ward, Category & Status Filters */}
        <div className="mt-5 flex flex-wrap items-center justify-between gap-3 border-t border-slate-200 pt-4">
          <div className="flex flex-wrap gap-1.5">
            <button
              type="button"
              onClick={() => handleSelectDivision('ALL')}
              className={`rounded-lg px-3 py-1.5 text-xs font-semibold transition ${
                selectedDiv === 'ALL'
                  ? 'bg-nmc-navy text-white'
                  : 'border border-slate-200 bg-slate-50 text-slate-700 hover:bg-slate-100'
              }`}
            >
              {t('catalog.allDivisions')}
            </button>
            {divisions.map((div) => (
              <button
                key={div.division_id}
                type="button"
                onClick={() => handleSelectDivision(div.division_id)}
                className={`rounded-lg px-3 py-1.5 text-xs font-semibold transition ${
                  selectedDiv === div.division_id
                    ? 'bg-nmc-navy text-white'
                    : 'border border-slate-200 bg-slate-50 text-slate-700 hover:bg-slate-100'
                }`}
              >
                {t(`divisions.${div.division_code}`, { defaultValue: div.division_name })}
              </button>
            ))}
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <select
              value={categoryFilter}
              onChange={(e) => setCategoryFilter(e.target.value)}
              className="rounded-lg border border-slate-300 bg-slate-50 px-2.5 py-1 text-xs font-semibold text-slate-700"
            >
              <option value="ALL">{t('auctionsPage.allCategories')}</option>
              {['OPEN', 'SC', 'ST', 'OBC', 'PWD', 'WOMEN'].map((c) => (
                <option key={c} value={c}>
                  {t(`categories.${c}`, { defaultValue: c })}
                </option>
              ))}
            </select>
            <div className="flex flex-wrap gap-1">
              {STATUS_TABS.map((st) => (
                <button
                  key={st}
                  type="button"
                  onClick={() => setStatusFilter(st)}
                  className={`rounded-full px-2.5 py-1 text-xs font-semibold transition ${
                    statusFilter === st
                      ? 'bg-amber-600 text-white'
                      : 'border border-slate-200 bg-white text-slate-600 hover:bg-slate-100'
                  }`}
                >
                  {t(`auctionStatuses.${st}`, { defaultValue: st })}
                </button>
              ))}
            </div>
          </div>
        </div>
      </div>

      {applyBanner && (
        <div
          className={`flex flex-wrap items-center justify-between gap-2 rounded-xl border px-4 py-3 text-sm font-medium ${
            applyBanner.type === 'ok'
              ? 'border-emerald-200 bg-emerald-50 text-emerald-900'
              : 'border-rose-200 bg-rose-50 text-rose-900'
          }`}
        >
          <span>{applyBanner.text}</span>
          {applyBanner.type === 'ok' && (
            <button
              type="button"
              onClick={() => navigate('/bidder/dashboard')}
              className="rounded-lg bg-emerald-700 px-3 py-1 text-xs font-bold text-white hover:bg-emerald-600"
            >
              {t('auctionsPage.goWorkspace')} →
            </button>
          )}
        </div>
      )}

      {filtered.length === 0 ? (
        <div className="hc-surface rounded-2xl border border-dashed border-slate-300 bg-white p-10 text-center text-sm text-slate-600">
          {t('catalog.empty')}
        </div>
      ) : viewMode === 'table' ? (
        <div className="hc-surface overflow-x-auto rounded-2xl border border-slate-200 bg-white shadow-sm">
          <table className="w-full text-left text-xs">
            <thead className="border-b border-slate-200 bg-slate-100 text-slate-700">
              <tr>
                <th className="px-4 py-3 font-bold">{t('auctionsPage.tenderAndDsc')}</th>
                <th className="px-4 py-3 font-bold">{t('auctionsPage.shopAndLocation')}</th>
                <th className="px-4 py-3 font-bold">{t('ui.category')}</th>
                <th className="px-4 py-3 font-bold">{t('auctionsPage.reserveAndIncrement')}</th>
                <th className="px-4 py-3 font-bold">{t('auctionsPage.feeAndEmd')}</th>
                <th className="px-4 py-3 font-bold">{t('ui.status')}</th>
                <th className="px-4 py-3 text-right font-bold">{t('ui.action')}</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {filtered.map((item) => (
                <tr key={item.auctionId} className="hover:bg-slate-50">
                  <td className="px-4 py-3">
                    <div className="font-mono font-bold text-nmc-navy">{item.tenderNo}</div>
                    {item.publishedDscHash && (
                      <span className="mt-0.5 inline-flex items-center gap-1 text-[11px] text-emerald-700">
                        <ShieldCheck className="h-3 w-3" /> DSC
                      </span>
                    )}
                  </td>
                  <td className="px-4 py-3">
                    <div className="font-bold text-slate-900">{item.auctionTitle}</div>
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
                  <td className="px-4 py-3">
                    <div className="font-bold text-slate-900">{formatInr(item.baseReservePrice)}</div>
                    <div className="text-slate-500">+{formatInr(item.minBidIncrement)}</div>
                  </td>
                  <td className="px-4 py-3">
                    <div>{t('ui.fee')}: {formatInr(item.tenderFee)}</div>
                    <div className="font-semibold text-slate-800">
                      {t('ui.emd')}: {formatInr(item.emdAmount)}
                    </div>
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
                    <div className="flex justify-end gap-2">
                      {(item.auctionStatus === 'PUBLISHED' || item.auctionStatus === 'SCRUTINY') &&
                        (!session || session.actorType === 'CITIZEN') && (
                          <button
                            type="button"
                            disabled={applyingId === item.auctionId}
                            onClick={() => handleApply(item.auctionId)}
                            className="rounded-lg bg-amber-600 px-3 py-1.5 font-semibold text-white hover:bg-amber-500 disabled:opacity-50"
                          >
                            {session ? t('catalog.applyBtn') : t('auctionsPage.loginToApply')}
                          </button>
                        )}
                      {(item.auctionStatus === 'LIVE' || item.auctionStatus === 'CLOSED') && (
                        <button
                          type="button"
                          onClick={() =>
                            session ? setActiveRoomId(item.auctionId) : navigate('/login')
                          }
                          className="rounded-lg bg-emerald-700 px-3 py-1.5 font-semibold text-white hover:bg-emerald-600"
                        >
                          {t('catalog.enterRoomBtn')}
                        </button>
                      )}
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        <div className="grid gap-5 md:grid-cols-2">
          {filtered.map((item) => (
            <article
              key={item.auctionId}
              className="hc-surface flex flex-col justify-between rounded-2xl border border-slate-200 bg-white p-5 shadow-sm transition hover:border-nmc-navy/40"
            >
              <div>
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span className="rounded-md bg-nmc-navy/10 px-2.5 py-0.5 font-mono text-xs font-bold text-nmc-navy">
                    {item.tenderNo}
                  </span>
                  <div className="flex items-center gap-1.5">
                    <span className="rounded-full bg-amber-100 px-2.5 py-0.5 text-xs font-semibold text-amber-800">
                      {t(`categories.${item.reservedCategory}`, {
                        defaultValue: item.reservedCategory,
                      })}
                    </span>
                    <span
                      className={`rounded-full px-2.5 py-0.5 text-xs font-semibold ${
                        item.auctionStatus === 'LIVE'
                          ? 'bg-emerald-600 text-white'
                          : 'bg-slate-100 text-slate-800'
                      }`}
                    >
                      {t(`auctionStatuses.${item.auctionStatus}`, {
                        defaultValue: item.auctionStatus,
                      })}
                    </span>
                  </div>
                </div>

                <h2 className="mt-3 text-lg font-bold text-slate-900">{item.auctionTitle}</h2>
                <p className="mt-1 flex items-center gap-1.5 text-xs text-slate-600">
                  <MapPin className="h-3.5 w-3.5 text-amber-600" />
                  {t(`divisions.${item.divisionCode}`, { defaultValue: item.divisionName })}{' '}
                  • {item.complexName} • {t('ui.shop')} {item.shopNo} (
                  {item.floorNo === 'Ground' || !item.floorNo
                    ? t('ui.groundFloor')
                    : item.floorNo})
                </p>

                <div className="mt-4 grid grid-cols-2 gap-2.5 text-xs sm:grid-cols-4">
                  <div className="rounded-xl border border-slate-200 bg-slate-50 p-2.5">
                    <div className="text-slate-500">{t('catalog.reservePrice')}</div>
                    <div className="mt-0.5 font-bold text-slate-900">
                      {formatInr(item.baseReservePrice)}
                    </div>
                  </div>
                  <div className="rounded-xl border border-slate-200 bg-slate-50 p-2.5">
                    <div className="text-slate-500">{t('catalog.emd')}</div>
                    <div className="mt-0.5 font-bold text-slate-900">
                      {formatInr(item.emdAmount)}
                    </div>
                  </div>
                  <div className="rounded-xl border border-slate-200 bg-slate-50 p-2.5">
                    <div className="text-slate-500">{t('catalog.increment')}</div>
                    <div className="mt-0.5 font-semibold text-slate-800">
                      +{formatInr(item.minBidIncrement)}
                    </div>
                  </div>
                  <div className="rounded-xl border border-slate-200 bg-slate-50 p-2.5">
                    <div className="text-slate-500">{t('catalog.area')}</div>
                    <div className="mt-0.5 font-semibold text-slate-800">
                      {item.carpetAreaSqft} {t('ui.squareFeet')}
                    </div>
                  </div>
                </div>
              </div>

              <div className="mt-4 flex flex-wrap items-center justify-between gap-2 border-t border-slate-200 pt-3 text-xs">
                <div className="flex flex-wrap items-center gap-3">
                  {item.publishedDscHash && (
                    <span
                      title={item.publishedDscHash}
                      className="flex items-center gap-1 font-medium text-emerald-700"
                    >
                      <ShieldCheck className="h-3.5 w-3.5" />
                      {t('catalog.dscVerified')}
                    </span>
                  )}
                  {item.latitude !== null && item.longitude !== null && (
                    <a
                      href={`https://maps.google.com/?q=${item.latitude},${item.longitude}`}
                      target="_blank"
                      rel="noreferrer"
                      className="flex items-center gap-1 font-semibold text-nmc-navy hover:underline"
                    >
                      {t('catalog.viewMap')}
                      <ExternalLink className="h-3 w-3" />
                    </a>
                  )}
                </div>

                <div className="flex items-center gap-2">
                  {(item.auctionStatus === 'PUBLISHED' || item.auctionStatus === 'SCRUTINY') &&
                    (!session || session.actorType === 'CITIZEN') && (
                      <button
                        type="button"
                        disabled={applyingId === item.auctionId}
                        onClick={() => handleApply(item.auctionId)}
                        className="rounded-lg bg-amber-600 px-3.5 py-1.5 font-semibold text-white hover:bg-amber-500 disabled:opacity-50"
                      >
                        {session ? t('catalog.applyBtn') : t('auctionsPage.loginToApply')}
                      </button>
                    )}

                  {(item.auctionStatus === 'LIVE' || item.auctionStatus === 'CLOSED') && (
                    <button
                      type="button"
                      onClick={() =>
                        session ? setActiveRoomId(item.auctionId) : navigate('/login')
                      }
                      className="rounded-lg bg-emerald-700 px-3.5 py-1.5 font-semibold text-white hover:bg-emerald-600"
                    >
                      {t('catalog.enterRoomBtn')}
                    </button>
                  )}
                </div>
              </div>
            </article>
          ))}
        </div>
      )}

      {session && activeRoomId !== null && (
        <LiveAuctionRoomModal
          auctionId={activeRoomId}
          accessToken={session.accessToken}
          actorType={session.actorType}
          onClose={() => {
            setActiveRoomId(null);
            onRefreshAuctions();
          }}
        />
      )}
    </div>
  );
}
