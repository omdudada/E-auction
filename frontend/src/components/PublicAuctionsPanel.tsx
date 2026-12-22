import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { ExternalLink, Gavel, MapPin, ShieldCheck } from 'lucide-react';

export interface AuctionItem {
  auctionId: number;
  tenderNo: string;
  shopId: number;
  auctionTitle: string;
  tenderFee: number;
  emdAmount: number;
  minBidIncrement: number;
  docSubmissionStart: string;
  docSubmissionEnd: string;
  auctionStartTime: string;
  auctionEndTime: string;
  currentHighestBid: number | null;
  auctionStatus: string;
  publishedDscHash: string | null;
  shopNo: string;
  complexName: string;
  floorNo: string | null;
  carpetAreaSqft: number;
  reservedCategory: string;
  baseReservePrice: number;
  monthlyRent: number;
  latitude: number | null;
  longitude: number | null;
  divisionId: number;
  divisionName: string;
  divisionCode: string;
}

interface Division {
  division_id: string;
  division_code: string;
  division_name: string;
}

interface PublicAuctionsPanelProps {
  auctions: AuctionItem[];
  divisions: Division[];
  canApply?: boolean;
  isAuthenticated?: boolean;
  onApply?: (auctionId: number) => Promise<void>;
  onEnterRoom?: (auctionId: number) => void;
}

export function PublicAuctionsPanel({
  auctions,
  divisions,
  canApply = false,
  isAuthenticated = false,
  onApply,
  onEnterRoom,
}: PublicAuctionsPanelProps) {
  const { t } = useTranslation();
  const [selectedDiv, setSelectedDiv] = useState<string>('ALL');
  const [applyingId, setApplyingId] = useState<number | null>(null);
  const [applyStatus, setApplyStatus] = useState<{ type: 'ok' | 'err'; text: string } | null>(null);

  const filtered =
    selectedDiv === 'ALL'
      ? auctions
      : auctions.filter((a) => String(a.divisionId) === selectedDiv);

  const formatInr = (val: number) =>
    new Intl.NumberFormat('en-IN', {
      style: 'currency',
      currency: 'INR',
      maximumFractionDigits: 0,
    }).format(val);

  return (
    <section className="hc-surface rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
      <div className="flex flex-wrap items-center justify-between gap-4 border-b border-slate-200 pb-4">
        <div>
          <h2 className="flex items-center gap-2 text-lg font-bold text-nmc-navy">
            <Gavel className="h-5 w-5 text-amber-600" />
            {t('catalog.title')}
          </h2>
          <p className="mt-0.5 text-xs text-slate-600">{t('catalog.subtitle')}</p>
        </div>
        <div className="flex flex-wrap gap-1.5">
          <button
            type="button"
            onClick={() => setSelectedDiv('ALL')}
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
              onClick={() => setSelectedDiv(div.division_id)}
              className={`rounded-lg px-3 py-1.5 text-xs font-semibold transition ${
                selectedDiv === div.division_id
                  ? 'bg-nmc-navy text-white'
                  : 'border border-slate-200 bg-slate-50 text-slate-700 hover:bg-slate-100'
              }`}
            >
              {div.division_name}
            </button>
          ))}
        </div>
      </div>

      {applyStatus && (
        <div
          className={`mt-4 rounded-xl border px-4 py-2.5 text-xs font-medium ${
            applyStatus.type === 'ok'
              ? 'border-emerald-200 bg-emerald-50 text-emerald-800'
              : 'border-rose-200 bg-rose-50 text-rose-800'
          }`}
        >
          {applyStatus.text}
        </div>
      )}

      {filtered.length === 0 ? (
        <div className="mt-5 rounded-xl border border-dashed border-slate-300 bg-slate-50 p-6 text-center text-sm text-slate-600">
          {t('catalog.empty')}
        </div>
      ) : (
        <div className="mt-5 grid gap-4 md:grid-cols-2">
          {filtered.map((item) => (
            <article
              key={item.auctionId}
              className="hc-surface flex flex-col justify-between rounded-xl border border-slate-200 bg-slate-50/60 p-4 transition hover:border-nmc-navy/40"
            >
              <div>
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span className="rounded bg-nmc-navy/10 px-2 py-0.5 font-mono text-xs font-semibold text-nmc-navy">
                    {item.tenderNo}
                  </span>
                  <div className="flex items-center gap-1.5">
                    <span className="rounded-full bg-amber-100 px-2.5 py-0.5 text-xs font-semibold text-amber-800">
                      {t(`categories.${item.reservedCategory}`, {
                        defaultValue: item.reservedCategory,
                      })}
                    </span>
                    <span className="rounded-full bg-emerald-100 px-2.5 py-0.5 text-xs font-semibold text-emerald-800">
                      {t(`auctionStatuses.${item.auctionStatus}`, {
                        defaultValue: item.auctionStatus,
                      })}
                    </span>
                  </div>
                </div>

                <h3 className="mt-2.5 text-base font-bold text-slate-900">{item.auctionTitle}</h3>
                <p className="mt-0.5 flex items-center gap-1.5 text-xs text-slate-600">
                  <MapPin className="h-3.5 w-3.5 text-amber-600" />
                  {t(`divisions.${item.divisionCode}`, { defaultValue: item.divisionName })}{' '}
                  • {item.complexName} • {t('ui.shop')} {item.shopNo} (
                  {item.floorNo === 'Ground' || !item.floorNo
                    ? t('ui.groundFloor')
                    : item.floorNo})
                </p>

                <div className="mt-3 grid grid-cols-2 gap-2 text-xs">
                  <div className="rounded-lg border border-slate-200 bg-white p-2.5">
                    <div className="text-slate-500">{t('catalog.reservePrice')}</div>
                    <div className="mt-0.5 font-bold text-slate-900">
                      {formatInr(item.baseReservePrice)}
                    </div>
                  </div>
                  <div className="rounded-lg border border-slate-200 bg-white p-2.5">
                    <div className="text-slate-500">{t('catalog.emd')}</div>
                    <div className="mt-0.5 font-bold text-slate-900">
                      {formatInr(item.emdAmount)}
                    </div>
                  </div>
                  <div className="rounded-lg border border-slate-200 bg-white p-2.5">
                    <div className="text-slate-500">{t('catalog.increment')}</div>
                    <div className="mt-0.5 font-semibold text-slate-800">
                      +{formatInr(item.minBidIncrement)}
                    </div>
                  </div>
                  <div className="rounded-lg border border-slate-200 bg-white p-2.5">
                    <div className="text-slate-500">{t('catalog.area')}</div>
                    <div className="mt-0.5 font-semibold text-slate-800">
                      {item.carpetAreaSqft} {t('ui.squareFeet')}
                    </div>
                  </div>
                </div>
              </div>

              <div className="mt-3 flex flex-wrap items-center justify-between gap-2 border-t border-slate-200 pt-3 text-xs">
                {item.publishedDscHash ? (
                  <span
                    title={item.publishedDscHash}
                    className="flex items-center gap-1 font-medium text-emerald-700"
                  >
                    <ShieldCheck className="h-3.5 w-3.5" />
                    {t('catalog.dscVerified')} ({item.publishedDscHash.slice(0, 10)}...)
                  </span>
                ) : (
                  <span className="text-slate-500">{t('auctionStatuses.DRAFT')}</span>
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

                {canApply && onApply && (item.auctionStatus === 'PUBLISHED' || item.auctionStatus === 'SCRUTINY') && (
                  <button
                    type="button"
                    disabled={applyingId === item.auctionId}
                    onClick={async () => {
                      setApplyingId(item.auctionId);
                      setApplyStatus(null);
                      try {
                        await onApply(item.auctionId);
                        setApplyStatus({ type: 'ok', text: t('catalog.appliedMsg') });
                      } catch (err) {
                        setApplyStatus({ type: 'err', text: (err as Error).message });
                      } finally {
                        setApplyingId(null);
                      }
                    }}
                    className="rounded-lg bg-amber-600 px-3 py-1 font-semibold text-white hover:bg-amber-500 disabled:opacity-50"
                  >
                    {t('catalog.applyBtn')}
                  </button>
                )}

                {isAuthenticated &&
                  onEnterRoom &&
                  (item.auctionStatus === 'LIVE' ||
                    item.auctionStatus === 'CLOSED' ||
                    item.auctionStatus === 'AWARDED') && (
                  <button
                    type="button"
                    onClick={() => onEnterRoom(item.auctionId)}
                    className={`rounded-lg px-3 py-1 font-semibold text-white ${
                      item.auctionStatus === 'LIVE'
                        ? 'bg-emerald-700 hover:bg-emerald-600'
                        : 'bg-nmc-navy hover:bg-slate-800'
                    }`}
                  >
                    {item.auctionStatus === 'LIVE'
                      ? t('catalog.enterRoomBtn')
                      : t('catalog.reviewAuctionBtn')}
                  </button>
                )}
              </div>
            </article>
          ))}
        </div>
      )}
    </section>
  );
}

