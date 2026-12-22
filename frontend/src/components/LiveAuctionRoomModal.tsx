import { FormEvent, useEffect, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import {
  Bot,
  Clock,
  Gavel,
  Radio,
  ShieldCheck,
  Trophy,
  X,
} from 'lucide-react';
import { obtainSignature, SignatureMode } from '../services/dscBridge';

interface BidRow {
  bidId: number;
  rank: number;
  maskedBidderCode: string;
  isSelf: boolean;
  bidAmount: number;
  bidTimestamp: string;
  triggeredExtension: boolean;
  isAutoBid: boolean;
  dscHashShort: string | null;
}

interface RoomState {
  auctionId: number;
  tenderNo: string;
  auctionTitle: string;
  divisionName: string;
  complexName: string;
  shopNo: string;
  reservedCategory: string;
  auctionStatus: string;
  baseReservePrice: number;
  minBidIncrement: number;
  currentHighestBid: number | null;
  h1MaskedCode: string | null;
  minNextBid: number;
  effectiveEndTime: string;
  serverTimeUtc: string;
  remainingMs: number;
  extensionCount: number;
  maxExtensions: number;
  antiSnipingWindowSec: number;
  antiSnipingExtendSec: number;
  recentBids: BidRow[];
  myMaskedCode: string | null;
  isEligibleToBid: boolean;
  myRank: number | null;
  myAutoBidCeiling: number | null;
}

interface LiveAuctionRoomModalProps {
  auctionId: number;
  accessToken: string;
  actorType: 'STAFF' | 'CITIZEN';
  onClose: () => void;
}

function formatCountdown(ms: number): string {
  if (ms <= 0) return '00:00:00';
  const totalSec = Math.floor(ms / 1000);
  const h = Math.floor(totalSec / 3600);
  const m = Math.floor((totalSec % 3600) / 60);
  const s = totalSec % 60;
  return [h, m, s].map((v) => String(v).padStart(2, '0')).join(':');
}

export function LiveAuctionRoomModal({
  auctionId,
  accessToken,
  actorType,
  onClose,
}: LiveAuctionRoomModalProps) {
  const { t, i18n } = useTranslation();
  const [room, setRoom] = useState<RoomState | null>(null);
  const [bidAmount, setBidAmount] = useState('');
  const [autoCeiling, setAutoCeiling] = useState('');
  const [sigMode, setSigMode] = useState<SignatureMode>('DEV_SIMULATED');
  const [remainingMs, setRemainingMs] = useState(0);
  const [wsConnected, setWsConnected] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [feedback, setFeedback] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const alertAudio = useRef<HTMLAudioElement>(null);
  const voiceAlerts = useRef<{
    endTime: string | null;
    announced: boolean;
  }>({ endTime: null, announced: false });

  const loadRoom = async () => {
    try {
      const res = await fetch(`/api/v1/auctions/${auctionId}/room`, {
        headers: { Authorization: `Bearer ${accessToken}` },
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.liveRoomLoadFailed'));
      setRoom(data);
      setRemainingMs(data.remainingMs ?? 0);
      setBidAmount((prev) => (prev ? prev : String(data.minNextBid ?? '')));
    } catch (err) {
      setError((err as Error).message);
    }
  };

  useEffect(() => {
    void loadRoom();
    const proto = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
    const ws = new WebSocket(`${proto}//${window.location.host}/ws/auctions/${auctionId}`);
    ws.onopen = () => setWsConnected(true);
    ws.onclose = () => setWsConnected(false);
    ws.onmessage = () => {
      // Refresh caller-personalized room view on every live bid broadcast
      void loadRoom();
    };
    return () => ws.close();
  }, [auctionId, accessToken]);

  // Authoritative server-synced countdown tick
  useEffect(() => {
    const timer = setInterval(() => {
      setRemainingMs((prev) => Math.max(0, prev - 1000));
    }, 1000);
    return () => clearInterval(timer);
  }, []);

  useEffect(() => {
    if (!room || room.auctionStatus !== 'LIVE') return;

    if (voiceAlerts.current.endTime !== room.effectiveEndTime) {
      const audio = alertAudio.current;
      if (voiceAlerts.current.endTime !== null && audio && !audio.paused) {
        audio.pause();
        audio.currentTime = 0;
      }
      voiceAlerts.current = {
        endTime: room.effectiveEndTime,
        announced: false,
      };
    }

    if (remainingMs > 0 && remainingMs <= 30_000 && !voiceAlerts.current.announced) {
      voiceAlerts.current.announced = true;
      const audio = alertAudio.current;
      if (audio) {
        audio.currentTime = 0;
        void audio.play().catch(() => {
          setError(t('liveRoom.alertPlaybackFailed'));
        });
      }
    }
  }, [remainingMs, room, t]);

  // Refresh room state once countdown hits zero so CLOSED status appears immediately
  useEffect(() => {
    if (remainingMs !== 0 || !room || room.auctionStatus !== 'LIVE') return;
    const poller = setInterval(() => {
      void loadRoom();
    }, 2000);
    void loadRoom();
    return () => clearInterval(poller);
  }, [remainingMs, room?.auctionStatus]);

  const formatInr = (val: number | null | undefined) =>
    val === null || val === undefined
      ? '—'
      : new Intl.NumberFormat('en-IN', {
          style: 'currency',
          currency: 'INR',
          maximumFractionDigits: 0,
        }).format(val);
  const isLive = room?.auctionStatus === 'LIVE';
  const countdownColor = !isLive
    ? 'text-slate-500'
    : remainingMs > 60_000
      ? 'text-emerald-700'
      : remainingMs > 15_000
        ? 'text-lime-600'
        : 'text-rose-700';
  const timerSurface = !isLive
    ? 'border-slate-200 bg-slate-50'
    : remainingMs > 60_000
      ? 'border-emerald-200 bg-emerald-50'
      : remainingMs > 15_000
        ? 'border-lime-200 bg-lime-50'
        : 'border-rose-200 bg-rose-50';

  const handlePlaceBid = async (e: FormEvent) => {
    e.preventDefault();
    setSubmitting(true);
    setError(null);
    setFeedback(null);
    try {
      const canonicalBid = JSON.stringify({
        auctionId,
        bidAmount: Number(bidAmount),
      });
      const sig = await obtainSignature(sigMode, canonicalBid);
      const res = await fetch(`/api/v1/auctions/${auctionId}/bids`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${accessToken}`,
        },
        body: JSON.stringify({
          bidAmount: Number(bidAmount),
          ...sig,
        }),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.bidRejected'));
      setFeedback(
        data.triggeredExtension
          ? `${t('liveRoom.bidAccepted')} — ${t('liveRoom.extendedNotice')}`
          : t('liveRoom.bidAccepted'),
      );
      await loadRoom();
      setBidAmount('');
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setSubmitting(false);
    }
  };

  const handleSetAutoBid = async (e: FormEvent) => {
    e.preventDefault();
    setSubmitting(true);
    setError(null);
    setFeedback(null);
    try {
      const res = await fetch(`/api/v1/auctions/${auctionId}/auto-bid`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${accessToken}`,
        },
        body: JSON.stringify({ maxCeilingAmount: Number(autoCeiling) }),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.autoBidFailed'));
      setFeedback(`${t('liveRoom.autoBidSaved')}: ${formatInr(data.maxCeilingAmount)}`);
      await loadRoom();
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/70 p-4 backdrop-blur-sm">
      <audio ref={alertAudio} src="/auction-alert.wav" preload="auto" className="hidden" />
      <div className="hc-surface max-h-[92vh] w-full max-w-4xl overflow-y-auto rounded-2xl border border-slate-200 bg-white shadow-2xl">
        {/* Top Modal Header */}
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-200 bg-nmc-navy px-6 py-4 text-white">
          <div>
            <div className="flex items-center gap-2 text-xs">
              <span className="flex items-center gap-1 rounded-full bg-emerald-500/20 px-2.5 py-0.5 font-semibold text-emerald-200">
                <Radio className="h-3 w-3 animate-pulse" />
                {wsConnected ? t('liveRoom.wsLive') : t('liveRoom.syncing')}
              </span>
              <span className="font-mono text-amber-300">{room?.tenderNo ?? `#${auctionId}`}</span>
              {room?.myMaskedCode && (
                <span className="rounded bg-white/15 px-2 py-0.5 font-mono">
                  {t('liveRoom.yourAlias')}: {room.myMaskedCode}
                </span>
              )}
            </div>
            <h3 className="mt-1 text-lg font-bold">
              {room?.auctionTitle ?? t('liveRoom.roomTitle')}
            </h3>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="rounded-lg border border-white/20 p-1.5 hover:bg-white/10"
            aria-label={t('liveRoom.closeRoom')}
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        <div className="space-y-5 p-6">
          {error && (
            <div className="rounded-lg border border-rose-200 bg-rose-50 px-4 py-2.5 text-xs font-medium text-rose-800">
              {error}
            </div>
          )}
          {feedback && (
            <div className="rounded-lg border border-emerald-200 bg-emerald-50 px-4 py-2.5 text-xs font-medium text-emerald-800">
              {feedback}
            </div>
          )}

          {room && (
            <>
              {(room.auctionStatus === 'CLOSED' || room.auctionStatus === 'AWARDED') && (
                <div
                  role="status"
                  aria-live="polite"
                  className="overflow-hidden rounded-2xl border-2 border-amber-300 bg-gradient-to-br from-amber-50 via-white to-emerald-50 p-6 text-emerald-950 shadow-lg sm:p-8"
                >
                  {room.h1MaskedCode && room.currentHighestBid !== null ? (
                    <div className="flex flex-col items-center gap-5 text-center sm:flex-row sm:justify-between sm:text-left">
                      <div className="flex flex-col items-center gap-3 sm:flex-row">
                        <div className="rounded-full bg-amber-100 p-4">
                          <Trophy className="h-10 w-10 text-amber-600" />
                        </div>
                        <div>
                          <div className="text-sm font-bold uppercase tracking-[0.18em] text-emerald-800">
                            {t('liveRoom.auctionWinner')}
                          </div>
                          <div className="mt-1 break-all text-3xl font-black text-nmc-navy sm:text-4xl">
                            {room.h1MaskedCode}
                          </div>
                          {room.myRank === 1 && (
                            <span className="mt-2 inline-flex rounded-full bg-emerald-700 px-3 py-1 text-xs font-bold uppercase tracking-wide text-white">
                              {t('liveRoom.youWon')}
                            </span>
                          )}
                        </div>
                      </div>
                      <div className="rounded-xl border border-emerald-200 bg-white/80 px-5 py-3 text-center shadow-sm">
                        <div className="text-xs font-semibold uppercase tracking-wide text-slate-500">
                          {t('liveRoom.winningBid')}
                        </div>
                        <div className="mt-1 text-2xl font-extrabold text-emerald-800">
                          {formatInr(room.currentHighestBid)}
                        </div>
                      </div>
                    </div>
                  ) : (
                    <div className="text-center text-lg font-bold text-slate-700">
                      {t('liveRoom.closedNoBids')}
                    </div>
                  )}
                </div>
              )}

              {/* Live KPI Bar */}
              <div className="grid gap-3 sm:grid-cols-4">
                <div className="rounded-xl border border-amber-200 bg-amber-50 p-3.5">
                  <div className="flex items-center gap-1 text-xs font-semibold text-amber-800">
                    <Trophy className="h-3.5 w-3.5" /> {t('liveRoom.currentH1')}
                  </div>
                  <div
                    className={`mt-1 text-lg font-bold transition-colors ${
                      isLive ? countdownColor : 'text-slate-900'
                    }`}
                  >
                    {room.currentHighestBid
                      ? formatInr(room.currentHighestBid)
                      : formatInr(room.baseReservePrice)}
                  </div>
                  <div className="text-xs font-mono text-slate-600">
                    {room.h1MaskedCode ?? t('liveRoom.noBidsYet')}
                  </div>
                </div>

                <div className="rounded-xl border border-slate-200 bg-slate-50 p-3.5">
                  <div className="text-xs text-slate-500">{t('liveRoom.minNextBid')}</div>
                  <div className="mt-1 text-lg font-bold text-nmc-navy">
                    {formatInr(room.minNextBid)}
                  </div>
                  <div className="text-xs text-slate-600">
                    +{formatInr(room.minBidIncrement)} {t('liveRoom.incrementStep')}
                  </div>
                </div>

                <div className={`rounded-xl border p-3.5 transition-colors ${timerSurface}`}>
                  <div className="flex items-center gap-1 text-xs text-slate-500">
                    <Clock className={`h-3.5 w-3.5 ${countdownColor}`} /> {t('liveRoom.timeLeft')}
                  </div>
                  <div
                    className={`mt-1 font-mono text-lg font-bold transition-colors ${countdownColor}`}
                  >
                    {formatCountdown(remainingMs)}
                  </div>
                  <div className="mt-1 flex flex-wrap items-center justify-between gap-2">
                    <div className="text-xs text-slate-500">
                      {room.antiSnipingExtendSec > 0
                        ? t('liveRoom.postBidTimer', { seconds: room.antiSnipingExtendSec })
                        : t('liveRoom.scheduledTimer')}
                    </div>
                  </div>
                </div>

                <div className="rounded-xl border border-slate-200 bg-slate-50 p-3.5">
                  <div className="text-xs text-slate-500">{t('liveRoom.yourRank')}</div>
                  <div className="mt-1 flex items-center gap-2 text-lg font-bold text-emerald-700">
                    <span>{room.myRank ? `H${room.myRank}` : '—'}</span>
                    {room.myRank === 1 && (
                      <span className="rounded-full bg-emerald-100 px-2 py-0.5 text-[10px] font-bold text-emerald-800">
                        {t('liveRoom.leadingH1')}
                      </span>
                    )}
                    {room.myRank !== null && room.myRank > 1 && (
                      <span className="rounded-full bg-rose-100 px-2 py-0.5 text-[10px] font-bold text-rose-800">
                        {t('liveRoom.outbid')}
                      </span>
                    )}
                  </div>
                  <div className="text-xs text-slate-600">
                    {actorType === 'STAFF'
                      ? t('liveRoom.observerStaff')
                      : room.isEligibleToBid
                        ? t('bidderOps.eligible')
                        : t('bidderOps.notEligible')}
                  </div>
                </div>
              </div>

              {/* Citizen Bid & Proxy Controls */}
              {actorType === 'CITIZEN' && room.auctionStatus === 'LIVE' && room.isEligibleToBid && (
                <div className="grid gap-4 md:grid-cols-2">
                  <form
                    onSubmit={handlePlaceBid}
                    className="space-y-3 rounded-xl border border-slate-200 bg-slate-50 p-4"
                  >
                    <h4 className="flex items-center gap-1.5 text-sm font-bold text-nmc-navy">
                      <Gavel className="h-4 w-4 text-amber-600" />
                      {t('liveRoom.placeBidTitle')}
                    </h4>
                    <div className="flex gap-2">
                      <input
                        type="number"
                        required
                        min={room.minNextBid}
                        step="1"
                        value={bidAmount}
                        onChange={(e) => setBidAmount(e.target.value)}
                        placeholder={String(room.minNextBid)}
                        className="flex-1 rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm font-bold text-slate-900"
                      />
                      <button
                        type="button"
                        onClick={() => setBidAmount(String(room.minNextBid))}
                        className="rounded-lg border border-slate-300 bg-white px-3 py-2 text-xs font-semibold text-slate-700 hover:bg-slate-100"
                      >
                        {t('liveRoom.minimumButton')} ({formatInr(room.minNextBid)})
                      </button>
                    </div>
                    <div className="flex flex-wrap gap-1.5">
                      {[1, 2, 5].map((mult) => {
                        const base = room.currentHighestBid ?? room.baseReservePrice;
                        const quickVal = base + room.minBidIncrement * mult;
                        return (
                          <button
                            key={mult}
                            type="button"
                            onClick={() => setBidAmount(String(quickVal))}
                            className="rounded-md border border-slate-300 bg-white px-2.5 py-1 text-[11px] font-semibold text-nmc-navy hover:border-nmc-navy hover:bg-slate-100"
                          >
                            +{mult}x ({formatInr(quickVal)})
                          </button>
                        );
                      })}
                    </div>
                    <select
                      value={sigMode}
                      onChange={(e) => setSigMode(e.target.value as SignatureMode)}
                      className="w-full rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs font-medium text-slate-800"
                    >
                      <option value="DEV_SIMULATED">{t('liveRoom.signatureDev')}</option>
                      <option value="LOCAL_BRIDGE">
                        {t('liveRoom.signatureToken')}
                      </option>
                      <option value="AADHAAR_ESIGN" disabled>
                        {t('liveRoom.signatureAadhaar')}
                      </option>
                    </select>
                    <button
                      type="submit"
                      disabled={submitting}
                      className="flex w-full items-center justify-center gap-1.5 rounded-lg bg-emerald-700 px-4 py-2.5 text-xs font-bold text-white hover:bg-emerald-600 disabled:opacity-50"
                    >
                      <ShieldCheck className="h-4 w-4" />
                      {t('liveRoom.submitDscBid')}
                    </button>
                  </form>

                  <form
                    onSubmit={handleSetAutoBid}
                    className="space-y-3 rounded-xl border border-slate-200 bg-slate-50 p-4"
                  >
                    <h4 className="flex items-center gap-1.5 text-sm font-bold text-nmc-navy">
                      <Bot className="h-4 w-4 text-amber-600" />
                      {t('liveRoom.autoBidTitle')}
                    </h4>
                    <input
                      type="number"
                      required
                      min={room.minNextBid}
                      step="1"
                      value={autoCeiling}
                      onChange={(e) => setAutoCeiling(e.target.value)}
                      placeholder={
                        room.myAutoBidCeiling
                          ? t('liveRoom.activeCeilingPlaceholder', {
                              amount: room.myAutoBidCeiling,
                            })
                          : t('liveRoom.maxCeilingPlaceholder', { amount: room.minNextBid })
                      }
                      className="w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900"
                    />
                    <button
                      type="submit"
                      disabled={submitting}
                      className="w-full rounded-lg bg-nmc-navy px-4 py-2.5 text-xs font-bold text-white hover:bg-slate-800 disabled:opacity-50"
                    >
                      {t('liveRoom.saveAutoBid')}
                    </button>
                  </form>
                </div>
              )}

              {/* Masked Bid Ledger */}
              <div className="rounded-xl border border-slate-200 bg-white">
                <div className="border-b border-slate-200 bg-slate-50 px-4 py-2.5 text-xs font-bold text-slate-700">
                  {t('liveRoom.ledgerTitle')}
                </div>
                {room.recentBids.length === 0 ? (
                  <p className="p-4 text-center text-xs text-slate-500">
                    {t('liveRoom.noBidsYet')}
                  </p>
                ) : (
                  <div className="overflow-x-auto">
                    <table className="w-full text-left text-xs">
                      <thead className="bg-slate-100 text-slate-600">
                        <tr>
                          <th className="px-3 py-2">{t('liveRoom.rank')}</th>
                          <th className="px-3 py-2">{t('liveRoom.maskedBidder')}</th>
                          <th className="px-3 py-2">{t('liveRoom.bidAmount')}</th>
                          <th className="px-3 py-2">{t('liveRoom.mode')}</th>
                          <th className="px-3 py-2">{t('liveRoom.serverTimestamp')}</th>
                        </tr>
                      </thead>
                      <tbody>
                        {room.recentBids.map((b) => (
                          <tr
                            key={b.bidId}
                            className={`border-t border-slate-100 ${
                              b.isSelf ? 'bg-amber-50/70 font-semibold' : ''
                            }`}
                          >
                            <td className="px-3 py-2 font-bold text-nmc-navy">H{b.rank}</td>
                            <td className="px-3 py-2 font-mono">
                              {b.maskedBidderCode} {b.isSelf ? `(${t('ui.you')})` : ''}
                            </td>
                            <td className="px-3 py-2 font-bold text-slate-900">
                              {formatInr(b.bidAmount)}
                            </td>
                            <td className="px-3 py-2">
                              {b.isAutoBid ? t('liveRoom.proxyAutoBid') : t('liveRoom.dscBid')}
                              {b.triggeredExtension ? ` • ${t('liveRoom.extensionShort')}` : ''}
                            </td>
                            <td className="px-3 py-2 font-mono text-slate-500">
                              {new Date(b.bidTimestamp).toLocaleTimeString('en-IN', {
                                timeZone: 'Asia/Kolkata',
                              })}
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </div>
            </>
          )}
        </div>
      </div>
    </div>
  );
}
