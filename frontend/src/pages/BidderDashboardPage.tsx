import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { Link, Navigate } from 'react-router-dom';
import { CheckCircle2, Gavel, ShieldCheck } from 'lucide-react';
import { BidderWorkspacePanel } from '../components/BidderWorkspacePanel';
import { LiveAuctionRoomModal } from '../components/LiveAuctionRoomModal';
import { AuctionItem } from '../components/PublicAuctionsPanel';
import { useAuth } from '../context/AuthContext';

interface BidderDashboardPageProps {
  auctions: AuctionItem[];
  onRefreshAuctions: () => void;
}

export function BidderDashboardPage({ auctions, onRefreshAuctions }: BidderDashboardPageProps) {
  const { t } = useTranslation();
  const { session, ready, setSession } = useAuth();
  const [activeRoomId, setActiveRoomId] = useState<number | null>(null);

  if (!ready) return null;
  if (!session) return <Navigate to="/login" replace />;
  if (session.actorType !== 'CITIZEN') return <Navigate to="/staff/dashboard" replace />;

  const liveAuctions = auctions.filter((a) => a.auctionStatus === 'LIVE');
  const kycVerified = session.profile.kycStatus === 'VERIFIED';

  return (
    <div className="mx-auto max-w-6xl space-y-6 px-4 py-8">
      <div className="hc-surface flex flex-wrap items-center justify-between gap-4 rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
        <div>
          <span className="text-xs font-semibold uppercase tracking-wider text-slate-500">
            {t('dashboard.welcome')} ({t('dashboard.citizenActor')})
          </span>
          <h1 className="text-2xl font-bold text-nmc-navy">
            {String(session.profile.name ?? '')}
          </h1>
          <p className="text-sm text-slate-600">
            {String(session.profile.email ?? '')} • {String(session.profile.mobile ?? '')}
          </p>
        </div>
        <Link
          to="/auctions"
          className="inline-flex items-center gap-2 rounded-xl bg-amber-600 px-4 py-2.5 text-xs font-bold text-white hover:bg-amber-500"
        >
          <Gavel className="h-4 w-4" />
          {t('home.browseTendersBtn')}
        </Link>
      </div>

      {/* Profile KPIs */}
      <div className="grid gap-4 sm:grid-cols-3">
        <div className="hc-surface rounded-2xl border border-slate-200 bg-white p-4 shadow-sm">
          <div className="text-xs text-slate-500">{t('dashboard.kycStatus')}</div>
          <div
            className={`mt-1 flex items-center gap-1.5 font-bold ${
              kycVerified ? 'text-emerald-700' : 'text-amber-700'
            }`}
          >
            {kycVerified ? (
              <CheckCircle2 className="h-4 w-4" />
            ) : (
              <ShieldCheck className="h-4 w-4" />
            )}
            {kycVerified ? t('dashboard.kycVerified') : t('dashboard.kycPending')}
          </div>
        </div>
        <div className="hc-surface rounded-2xl border border-slate-200 bg-white p-4 shadow-sm">
          <div className="text-xs text-slate-500">{t('dashboard.panLabel')}</div>
          <div className="mt-1 font-mono font-bold text-slate-900">
            {String(session.profile.panMasked ?? '—')}
          </div>
        </div>
        <div className="hc-surface rounded-2xl border border-slate-200 bg-white p-4 shadow-sm">
          <div className="text-xs text-slate-500">{t('dashboard.bankLabel')}</div>
          <div className="mt-1 font-mono font-bold text-slate-900">
            {String(session.profile.accountMasked ?? t('ui.notAdded'))}
          </div>
        </div>
      </div>

      {liveAuctions.length > 0 && (
        <div className="hc-surface rounded-2xl border border-emerald-200 bg-emerald-50/70 p-5">
          <h2 className="text-sm font-bold text-emerald-950">{t('home.statLiveNow')}</h2>
          <div className="mt-3 flex flex-wrap gap-3">
            {liveAuctions.map((auc) => (
              <button
                key={auc.auctionId}
                type="button"
                onClick={() => setActiveRoomId(auc.auctionId)}
                className="flex items-center gap-2 rounded-xl bg-emerald-700 px-4 py-2 text-xs font-bold text-white shadow hover:bg-emerald-600"
              >
                <Gavel className="h-4 w-4" />
                {auc.tenderNo} — {t('catalog.enterRoomBtn')}
              </button>
            ))}
          </div>
        </div>
      )}

      <div className="hc-surface rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
        <BidderWorkspacePanel
          accessToken={session.accessToken}
          refreshSignal={0}
          onProfileUpdated={(profile) =>
            setSession({
              accessToken: session.accessToken,
              actorType: 'CITIZEN',
              profile,
            })
          }
        />
      </div>

      {activeRoomId !== null && (
        <LiveAuctionRoomModal
          auctionId={activeRoomId}
          accessToken={session.accessToken}
          actorType="CITIZEN"
          onClose={() => {
            setActiveRoomId(null);
            onRefreshAuctions();
          }}
        />
      )}
    </div>
  );
}
