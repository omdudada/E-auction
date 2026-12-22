import { FormEvent, ReactNode, useEffect, useState } from 'react';
import { useTranslation } from 'react-i18next';
import {
  Building2,
  CheckCircle2,
  Download,
  FileSignature,
  Landmark,
  PlusCircle,
  Usb,
  UserCheck,
  XCircle,
} from 'lucide-react';
import { AuctionItem } from './PublicAuctionsPanel';
import { obtainSignature, SignatureMode } from '../services/dscBridge';

interface StaffApplicationRow {
  applicationId: number;
  applicationNo: string;
  tenderNo: string;
  auctionTitle: string;
  citizenName: string;
  mobile: string;
  panMasked: string;
  citizenCategory: string;
  tenderFeePaid: boolean;
  emdPaid: boolean;
  scrutinyStatus: string;
  shortfallDeadline?: string | null;
  shortfallCount?: number;
  isEligibleToBid: boolean;
  documents: Array<{
    docId: number;
    docType: string;
    fileSha256: string;
    verificationStatus: string;
  }>;
}

interface StaffPaymentRow {
  paymentId: number;
  applicationNo: string;
  tenderNo: string;
  citizenName: string;
  paymentPurpose: string;
  amount: number;
  gatewayName: string;
  gatewayTxnId: string;
  bankUtrNo: string | null;
  paymentStatus: string;
}

interface PaymentSummary {
  nmcRevenueTenderFees: number;
  nmcEscrowEmdHeld: number;
  emdRefundedTotal: number;
}

interface StaffAllotmentRow {
  allotmentId: number;
  auctionId: number;
  tenderNo: string;
  shopNo: string;
  complexName: string;
  winnerName: string;
  winningBidAmount: number;
  balancePayable: number;
  allotmentLetterNo: string;
  hasPdf: boolean;
  allotmentStatus: string;
}

interface ShopRow {
  shopId: number;
  shopNo: string;
  complexName: string;
  divisionName: string;
  floorNo: string;
  carpetAreaSqft: number;
  reservedCategory: string;
  baseReservePrice: number;
  shopStatus: string;
}

interface Division {
  division_id: string;
  division_code: string;
  division_name: string;
}

interface StaffOperationsPanelProps {
  accessToken: string;
  permissions: Record<string, string[]>;
  divisions: Division[];
  onDataChanged: () => void;
  auditContent?: ReactNode;
}

type StaffWorkspaceTab = 'auctions' | 'scrutiny' | 'payments' | 'settlement' | 'audit';

interface StaffWorkspaceTabItem {
  id: StaffWorkspaceTab;
  label: string;
}

function toLocalDatetimeInput(date: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(
    date.getHours(),
  )}:${pad(date.getMinutes())}`;
}

function formatStatus(status: string): string {
  return status
    .split('_')
    .map((part) => part.charAt(0) + part.slice(1).toLowerCase())
    .join(' ');
}

export function StaffOperationsPanel({
  accessToken,
  permissions,
  divisions,
  onDataChanged,
  auditContent,
}: StaffOperationsPanelProps) {
  const { t } = useTranslation();
  const translateStatus = (status: string) =>
    t(`workflowStatuses.${status}`, { defaultValue: formatStatus(status) });
  const getDivisionLabel = (name: string) => {
    const division = divisions.find((item) => item.division_name === name);
    return division
      ? t(`divisions.${division.division_code}`, { defaultValue: name })
      : name;
  };
  const canCreateShop = (permissions.shops ?? []).includes('create');
  const canCreateAuction = (permissions.auctions ?? []).includes('create');
  const canApproveAuction = (permissions.auctions ?? []).includes('approve');
  const canScrutinize = (permissions.applications ?? []).includes('scrutinize');
  const canReadPayments = (permissions.payments ?? []).includes('read');
  const canReconcilePayments = (permissions.payments ?? []).includes('reconcile');
  const canRefundEmd = (permissions.payments ?? []).includes('refund_emd');
  const canCreateAllotment = (permissions.allotments ?? []).includes('create');
  const canApproveAllotment = (permissions.allotments ?? []).includes('approve');
  const canReadAllotments = (permissions.allotments ?? []).includes('read');
  const canCbsReport = (permissions.reports ?? []).includes('cbs');

  const [shops, setShops] = useState<ShopRow[]>([]);
  const [staffAuctions, setStaffAuctions] = useState<AuctionItem[]>([]);
  const [applications, setApplications] = useState<StaffApplicationRow[]>([]);
  const [payments, setPayments] = useState<StaffPaymentRow[]>([]);
  const [paymentSummary, setPaymentSummary] = useState<PaymentSummary | null>(null);
  const [allotments, setAllotments] = useState<StaffAllotmentRow[]>([]);
  const [remarksMap, setRemarksMap] = useState<Record<number, string>>({});
  const [dscMode, setDscMode] = useState<SignatureMode>('DEV_SIMULATED');
  const [feedback, setFeedback] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [selectedStaffTab, setSelectedStaffTab] = useState<StaffWorkspaceTab>('auctions');
  const [shopSubmissionStatus, setShopSubmissionStatus] = useState<
    'idle' | 'submitting' | 'saved'
  >('idle');
  const [auctionSubmissionStatus, setAuctionSubmissionStatus] = useState<
    'idle' | 'submitting' | 'submitted'
  >('idle');

  const [shopForm, setShopForm] = useState({
    shopNo: '',
    complexName: '',
    divisionId: divisions[0]?.division_id ?? '1',
    floorNo: 'Ground',
    carpetAreaSqft: '250',
    reservedCategory: 'OPEN',
    baseReservePrice: '500000',
    monthlyRent: '5000',
    latitude: '20.0063',
    longitude: '73.7910',
  });

  const now = new Date();
  const docEnd = new Date(now.getTime() + 3 * 24 * 60 * 60 * 1000);
  const aucStart = new Date(now.getTime() + 4 * 24 * 60 * 60 * 1000);
  const aucEnd = new Date(now.getTime() + 5 * 24 * 60 * 60 * 1000);

  const [auctionForm, setAuctionForm] = useState({
    tenderNo: `NMC/EST/${now.getFullYear()}/001`,
    shopId: '',
    auctionTitle: '',
    tenderFee: '1000',
    emdAmount: '50000',
    minBidIncrement: '5000',
    bidTimerSec: '0',
    docSubmissionStart: toLocalDatetimeInput(now),
    docSubmissionEnd: toLocalDatetimeInput(docEnd),
    auctionStartTime: toLocalDatetimeInput(aucStart),
    auctionEndTime: toLocalDatetimeInput(aucEnd),
  });

  const updateShopForm = (field: keyof typeof shopForm, value: string) => {
    setShopForm((prev) => ({ ...prev, [field]: value }));
    setShopSubmissionStatus('idle');
  };

  const updateAuctionForm = (field: keyof typeof auctionForm, value: string) => {
    setAuctionForm((prev) => ({ ...prev, [field]: value }));
    setAuctionSubmissionStatus('idle');
  };

  const loadStaffData = async () => {
    try {
      const [shopsRes, aucRes] = await Promise.all([
        fetch('/api/v1/shops', { headers: { Authorization: `Bearer ${accessToken}` } }),
        fetch('/api/v1/auctions', { headers: { Authorization: `Bearer ${accessToken}` } }),
      ]);
      const shopsJson = await shopsRes.json();
      const aucJson = await aucRes.json();
      const loadedShops: ShopRow[] = shopsJson.shops ?? [];
      setShops(loadedShops);
      setStaffAuctions(aucJson.auctions ?? []);
      const firstAvail = loadedShops.find((s) => s.shopStatus === 'AVAILABLE');
      if (firstAvail && !auctionForm.shopId) {
        setAuctionForm((prev) => ({ ...prev, shopId: String(firstAvail.shopId) }));
      }

      if (canScrutinize) {
        const appRes = await fetch('/api/v1/applications', {
          headers: { Authorization: `Bearer ${accessToken}` },
        });
        if (appRes.ok) {
          const appJson = await appRes.json();
          setApplications(appJson.applications ?? []);
        }
      }

      if (canReadPayments) {
        const [payRes, sumRes] = await Promise.all([
          fetch('/api/v1/payments', { headers: { Authorization: `Bearer ${accessToken}` } }),
          fetch('/api/v1/payments/summary', { headers: { Authorization: `Bearer ${accessToken}` } }),
        ]);
        if (payRes.ok) {
          const payJson = await payRes.json();
          setPayments(payJson.payments ?? []);
        }
        if (sumRes.ok) {
          setPaymentSummary(await sumRes.json());
        }
      }

      if (canReadAllotments) {
        const allotRes = await fetch('/api/v1/allotments', {
          headers: { Authorization: `Bearer ${accessToken}` },
        });
        if (allotRes.ok) {
          const allotJson = await allotRes.json();
          setAllotments(allotJson.allotments ?? []);
        }
      }
    } catch {
      // ignore transient errors
    }
  };

  useEffect(() => {
    void loadStaffData();
  }, [accessToken]);

  const handleCreateShop = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    setFeedback(null);
    setShopSubmissionStatus('submitting');
    try {
      const res = await fetch('/api/v1/shops', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${accessToken}`,
        },
        body: JSON.stringify({
          shopNo: shopForm.shopNo,
          complexName: shopForm.complexName,
          divisionId: Number(shopForm.divisionId),
          floorNo: shopForm.floorNo,
          carpetAreaSqft: Number(shopForm.carpetAreaSqft),
          reservedCategory: shopForm.reservedCategory,
          baseReservePrice: Number(shopForm.baseReservePrice),
          monthlyRent: Number(shopForm.monthlyRent),
          latitude: shopForm.latitude ? Number(shopForm.latitude) : null,
          longitude: shopForm.longitude ? Number(shopForm.longitude) : null,
        }),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.saveShopFailed'));
      setFeedback(t('staffOps.shopCreated', { id: data.shopId }));
      setShopSubmissionStatus('saved');
      setShopForm((prev) => ({ ...prev, shopNo: '', complexName: '' }));
      await loadStaffData();
      onDataChanged();
    } catch (err) {
      setShopSubmissionStatus('idle');
      setError((err as Error).message);
    }
  };

  const handleCreateAuction = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    setFeedback(null);
    setAuctionSubmissionStatus('submitting');
    try {
      const res = await fetch('/api/v1/auctions', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${accessToken}`,
        },
        body: JSON.stringify({
          tenderNo: auctionForm.tenderNo,
          shopId: Number(auctionForm.shopId),
          auctionTitle: auctionForm.auctionTitle,
          tenderFee: Number(auctionForm.tenderFee),
          emdAmount: Number(auctionForm.emdAmount),
          minBidIncrement: Number(auctionForm.minBidIncrement),
          antiSnipingWindowSec: Number(auctionForm.bidTimerSec),
          antiSnipingExtendSec: Number(auctionForm.bidTimerSec),
          maxExtensions: 999,
          docSubmissionStart: new Date(auctionForm.docSubmissionStart).toISOString(),
          docSubmissionEnd: new Date(auctionForm.docSubmissionEnd).toISOString(),
          auctionStartTime: new Date(auctionForm.auctionStartTime).toISOString(),
          auctionEndTime: new Date(auctionForm.auctionEndTime).toISOString(),
        }),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.createDraftFailed'));
      setFeedback(t('staffOps.auctionDraftCreated', { id: data.auctionId }));
      setAuctionSubmissionStatus('submitted');
      await loadStaffData();
      onDataChanged();
    } catch (err) {
      setAuctionSubmissionStatus('idle');
      setError((err as Error).message);
    }
  };

  const handleDmcApprovePublish = async (auctionId: number) => {
    setError(null);
    setFeedback(null);
    try {
      const sig = await obtainSignature(dscMode, `PUBLISH_AUCTION:${auctionId}`);
      const res = await fetch(`/api/v1/auctions/${auctionId}/approve-publish`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${accessToken}`,
        },
        body: JSON.stringify(sig),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.approvalFailed'));
      setFeedback(t('staffOps.auctionPublished', { id: auctionId }));
      await loadStaffData();
      onDataChanged();
    } catch (err) {
      setError((err as Error).message);
    }
  };

  const handleDmcCancel = async (auctionId: number) => {
    setError(null);
    setFeedback(null);
    try {
      const res = await fetch(`/api/v1/auctions/${auctionId}/cancel`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${accessToken}`,
        },
        body: JSON.stringify({ reason: 'Cancelled by DMC during review' }),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.cancelFailed'));
      setFeedback(t('staffOps.auctionCancelled', { id: auctionId }));
      await loadStaffData();
      onDataChanged();
    } catch (err) {
      setError((err as Error).message);
    }
  };

  const handleDownloadDoc = async (docId: number, docType: string) => {
    setError(null);
    try {
      const res = await fetch(`/api/v1/documents/${docId}/download`, {
        headers: { Authorization: `Bearer ${accessToken}` },
      });
      if (!res.ok) throw new Error(t('errors.downloadFailed'));
      const blob = await res.blob();
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `${docType}-${docId}`;
      a.click();
      URL.revokeObjectURL(url);
    } catch (err) {
      setError((err as Error).message);
    }
  };

  const handleVerifyDoc = async (docId: number, verificationStatus: 'VERIFIED' | 'REJECTED') => {
    setError(null);
    setFeedback(null);
    try {
      const res = await fetch(`/api/v1/documents/${docId}/verify`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${accessToken}`,
        },
        body: JSON.stringify({ verificationStatus }),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.documentVerificationFailed'));
      setFeedback(
        t('staffOps.documentMarked', {
          id: docId,
          status: translateStatus(verificationStatus),
        }),
      );
      await loadStaffData();
    } catch (err) {
      setError((err as Error).message);
    }
  };

  const handleDecideScrutiny = async (
    applicationId: number,
    scrutinyStatus: 'APPROVED' | 'REJECTED' | 'SHORTFALL_RAISED',
  ) => {
    setError(null);
    setFeedback(null);
    try {
      const res = await fetch(`/api/v1/applications/${applicationId}/scrutiny`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${accessToken}`,
        },
        body: JSON.stringify({
          scrutinyStatus,
          scrutinyRemarks: remarksMap[applicationId] ?? '',
          shortfallHours: scrutinyStatus === 'SHORTFALL_RAISED' ? 48 : undefined,
        }),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.scrutinyDecisionFailed'));
      setFeedback(
        t('staffOps.applicationUpdated', {
          id: applicationId,
          status: translateStatus(scrutinyStatus),
          eligible: data.isEligibleToBid ? t('ui.yes') : t('ui.no'),
        }),
      );
      await loadStaffData();
    } catch (err) {
      setError((err as Error).message);
    }
  };

  const handleReconcilePayment = async (paymentId: number) => {
    setError(null);
    setFeedback(null);
    try {
      const res = await fetch(`/api/v1/payments/${paymentId}/confirm`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${accessToken}`,
        },
        body: JSON.stringify({ paymentStatus: 'SUCCESS', bankUtrNo: `NMC-UTR-${Date.now()}` }),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.reconciliationFailed'));
      setFeedback(t('staffOps.paymentReconciled', { id: paymentId, utr: data.bankUtrNo }));
      await loadStaffData();
    } catch (err) {
      setError((err as Error).message);
    }
  };

  const handleDownloadReceipt = async (paymentId: number) => {
    setError(null);
    try {
      const res = await fetch(`/api/v1/payments/${paymentId}/receipt`, {
        headers: { Authorization: `Bearer ${accessToken}` },
      });
      if (!res.ok) {
        const errData = await res.json().catch(() => ({}));
        throw new Error(errData.message || t('errors.receiptDownloadFailed'));
      }
      const blob = await res.blob();
      const url = URL.createObjectURL(blob);
      const link = document.createElement('a');
      link.href = url;
      link.download = `NMC-Receipt-${paymentId}.pdf`;
      link.click();
      URL.revokeObjectURL(url);
    } catch (err) {
      setError((err as Error).message);
    }
  };

  const handleStartLive = async (auctionId: number) => {
    setError(null);
    setFeedback(null);
    try {
      const res = await fetch(`/api/v1/auctions/${auctionId}/start-live?durationMinutes=30`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${accessToken}` },
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.startAuctionFailed'));
      setFeedback(t('staffOps.auctionNowLive', { id: auctionId }));
      await loadStaffData();
      onDataChanged();
    } catch (err) {
      setError((err as Error).message);
    }
  };

  const handleCloseAuction = async (auctionId: number) => {
    setError(null);
    setFeedback(null);
    try {
      const res = await fetch(`/api/v1/auctions/${auctionId}/close`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${accessToken}` },
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.closeAuctionFailed'));
      setFeedback(t('staffOps.auctionClosed', { id: auctionId }));
      await loadStaffData();
      onDataChanged();
    } catch (err) {
      setError((err as Error).message);
    }
  };

  const handleDownloadCbs = async (auctionId: number) => {
    setError(null);
    try {
      const res = await fetch(`/api/v1/auctions/${auctionId}/cbs-pdf`, {
        headers: { Authorization: `Bearer ${accessToken}` },
      });
      if (!res.ok) throw new Error(t('errors.cbsPdfFailed'));
      const blob = await res.blob();
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `CBS-Auction-${auctionId}.pdf`;
      a.click();
      URL.revokeObjectURL(url);
    } catch (err) {
      setError((err as Error).message);
    }
  };

  const handleCreateProvisional = async (auctionId: number) => {
    setError(null);
    setFeedback(null);
    try {
      const res = await fetch(`/api/v1/allotments/auctions/${auctionId}/provisional`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${accessToken}` },
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.provisionalAllotmentFailed'));
      setFeedback(
        t('staffOps.provisionalAllotmentCreated', { letterNo: data.allotmentLetterNo }),
      );
      await loadStaffData();
    } catch (err) {
      setError((err as Error).message);
    }
  };

  const handleApproveAllotmentDsc = async (allotmentId: number) => {
    setError(null);
    setFeedback(null);
    try {
      const sig = await obtainSignature(dscMode, `APPROVE_ALLOTMENT:${allotmentId}`);
      const res = await fetch(`/api/v1/allotments/${allotmentId}/approve-dsc`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${accessToken}`,
        },
        body: JSON.stringify(sig),
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.dmcApprovalFailed'));
      setFeedback(t('staffOps.allotmentSigned', { id: allotmentId }));
      await loadStaffData();
      onDataChanged();
    } catch (err) {
      setError((err as Error).message);
    }
  };

  const handleRefundNonWinners = async (auctionId: number) => {
    setError(null);
    setFeedback(null);
    try {
      const res = await fetch(`/api/v1/allotments/auctions/${auctionId}/refund-non-winners`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${accessToken}` },
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('errors.refundFailed'));
      setFeedback(t('staffOps.emdRefundsStarted', { count: data.refundedCount }));
      await loadStaffData();
    } catch (err) {
      setError((err as Error).message);
    }
  };

  const availableShops = shops.filter((s) => s.shopStatus === 'AVAILABLE');
  const draftAuctions = staffAuctions.filter((a) => a.auctionStatus === 'DRAFT');
  const liveReadyAuctions = staffAuctions.filter(
    (a) => a.auctionStatus === 'PUBLISHED' || a.auctionStatus === 'SCRUTINY' || a.auctionStatus === 'LIVE',
  );
  const closedOrAwarded = staffAuctions.filter(
    (a) => a.auctionStatus === 'CLOSED' || a.auctionStatus === 'AWARDED',
  );
  const canUpdateAuction = (permissions.auctions ?? []).includes('update');
  const canManageAuctions =
    canCreateShop ||
    canCreateAuction ||
    canApproveAuction ||
    (canUpdateAuction && liveReadyAuctions.length > 0);
  const canManageSettlements =
    canCbsReport || canCreateAllotment || canApproveAllotment || canReadAllotments || canRefundEmd;
  const staffTabs: StaffWorkspaceTabItem[] = [];

  if (canManageAuctions) {
    staffTabs.push({ id: 'auctions', label: t('staffOps.auctionManagementTab') });
  }
  if (canScrutinize) {
    staffTabs.push({ id: 'scrutiny', label: t('staffOps.scrutinyTab') });
  }
  if (canReadPayments) {
    staffTabs.push({ id: 'payments', label: t('staffOps.paymentsTab') });
  }
  if (canManageSettlements) {
    staffTabs.push({ id: 'settlement', label: t('staffOps.settlementTab') });
  }
  if (auditContent) {
    staffTabs.push({ id: 'audit', label: t('staffOps.auditTab') });
  }

  const activeStaffTab = staffTabs.some((tab) => tab.id === selectedStaffTab)
    ? selectedStaffTab
    : staffTabs[0]?.id ?? null;

  return (
    <div className="space-y-4 border-t border-slate-200 pt-4">
      {error && (
        <div className="rounded-lg border border-rose-200 bg-rose-50 px-3 py-2 text-xs text-rose-800">
          {error}
        </div>
      )}
      {feedback && (
        <div className="rounded-lg border border-emerald-200 bg-emerald-50 px-3 py-2 text-xs text-emerald-800">
          {feedback}
        </div>
      )}

      {staffTabs.length > 0 && (
        <>
          <div
            role="tablist"
            aria-label={t('staffOps.sectionNavigation')}
            className="grid grid-cols-2 gap-2 sm:grid-cols-4"
          >
            {staffTabs.map((tab, index) => {
              const isActive = activeStaffTab === tab.id;
              return (
                <button
                  key={tab.id}
                  id={`staff-tab-${tab.id}`}
                  type="button"
                  role="tab"
                  aria-selected={isActive}
                  aria-controls="staff-workspace-panel"
                  tabIndex={isActive ? 0 : -1}
                  onClick={() => setSelectedStaffTab(tab.id)}
                  onKeyDown={(event) => {
                    if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return;
                    event.preventDefault();
                    const direction = event.key === 'ArrowRight' ? 1 : -1;
                    const nextIndex = (index + direction + staffTabs.length) % staffTabs.length;
                    const nextTab = staffTabs[nextIndex];
                    if (nextTab) {
                      setSelectedStaffTab(nextTab.id);
                      document.getElementById(`staff-tab-${nextTab.id}`)?.focus();
                    }
                  }}
                  className={`min-h-14 rounded-xl border-2 px-3 py-3 text-sm font-bold transition ${
                    isActive
                      ? 'border-nmc-navy bg-nmc-navy text-white shadow-sm'
                      : 'border-slate-200 bg-white text-slate-700 hover:border-nmc-navy/40 hover:bg-slate-50'
                  }`}
                >
                  {tab.label}
                </button>
              );
            })}
          </div>
          <div
            id="staff-workspace-panel"
            role="tabpanel"
            aria-labelledby={`staff-tab-${activeStaffTab}`}
            className="space-y-4"
          >
      {activeStaffTab === 'auctions' && canCreateShop && (
        <form
          onSubmit={handleCreateShop}
          className="space-y-3 rounded-xl border border-slate-200 bg-slate-50 p-4"
        >
          <h4 className="flex items-center gap-1.5 text-sm font-bold text-nmc-navy">
            <Building2 className="h-4 w-4 text-amber-600" />
            {t('staffOps.addShopTitle')}
          </h4>
          <div className="grid gap-2.5 sm:grid-cols-2">
            <input
              type="text"
              required
              placeholder={t('staffOps.shopNoPlaceholder')}
              value={shopForm.shopNo}
              onChange={(e) => updateShopForm('shopNo', e.target.value)}
              className="rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs text-slate-900"
            />
            <input
              type="text"
              required
              placeholder={t('staffOps.complexNamePlaceholder')}
              value={shopForm.complexName}
              onChange={(e) => updateShopForm('complexName', e.target.value)}
              className="rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs text-slate-900"
            />
            <select
              value={shopForm.divisionId}
              onChange={(e) => updateShopForm('divisionId', e.target.value)}
              className="rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs text-slate-900"
            >
              {divisions.map((d) => (
                <option key={d.division_id} value={d.division_id}>
                  {t(`divisions.${d.division_code}`, { defaultValue: d.division_name })}{' '}
                  ({d.division_code})
                </option>
              ))}
            </select>
            <select
              value={shopForm.reservedCategory}
              onChange={(e) => updateShopForm('reservedCategory', e.target.value)}
              className="rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs text-slate-900"
            >
              {['OPEN', 'SC', 'ST', 'OBC', 'PWD', 'WOMEN'].map((cat) => (
                <option key={cat} value={cat}>
                  {t('ui.categoryPrefix')}: {t(`categories.${cat}`, { defaultValue: cat })}
                </option>
              ))}
            </select>
            <input
              type="number"
              required
              placeholder={t('staffOps.areaPlaceholder')}
              value={shopForm.carpetAreaSqft}
              onChange={(e) => updateShopForm('carpetAreaSqft', e.target.value)}
              className="rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs text-slate-900"
            />
            <input
              type="number"
              required
              placeholder={t('staffOps.reservePricePlaceholder')}
              value={shopForm.baseReservePrice}
              onChange={(e) => updateShopForm('baseReservePrice', e.target.value)}
              className="rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs text-slate-900"
            />
          </div>
          <button
            type="submit"
            disabled={shopSubmissionStatus === 'submitting'}
            aria-live="polite"
            className={`flex items-center gap-1.5 rounded-lg px-3 py-1.5 text-xs font-semibold text-white disabled:opacity-50 ${
              shopSubmissionStatus === 'saved'
                ? 'bg-emerald-700 hover:bg-emerald-600'
                : 'bg-nmc-navy hover:bg-slate-800'
            }`}
          >
            <PlusCircle className="h-3.5 w-3.5" />
            {shopSubmissionStatus === 'submitting'
              ? t('staffOps.savingShop')
              : shopSubmissionStatus === 'saved'
                ? t('staffOps.shopSaved')
                : t('staffOps.createShopBtn')}
          </button>
        </form>
      )}

      {activeStaffTab === 'auctions' && canCreateAuction && (
        <form
          onSubmit={handleCreateAuction}
          className="space-y-3 rounded-xl border border-slate-200 bg-slate-50 p-4"
        >
          <h4 className="flex items-center gap-1.5 text-sm font-bold text-nmc-navy">
            <FileSignature className="h-4 w-4 text-amber-600" />
            {t('staffOps.createAuctionTitle')}
          </h4>
          <div className="grid gap-2.5 sm:grid-cols-2">
            <select
              required
              value={auctionForm.shopId}
              onChange={(e) => updateAuctionForm('shopId', e.target.value)}
              className="rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs text-slate-900 sm:col-span-2"
            >
              <option value="">{t('staffOps.availableShopPlaceholder')}</option>
              {availableShops.map((s) => (
                <option key={s.shopId} value={s.shopId}>
                  {getDivisionLabel(s.divisionName)} •{' '}
                  {s.complexName} • {t('ui.shop')} {s.shopNo} (₹{s.baseReservePrice})
                </option>
              ))}
            </select>
            <input
              type="text"
              required
              placeholder={t('staffOps.tenderNoPlaceholder')}
              value={auctionForm.tenderNo}
              onChange={(e) => updateAuctionForm('tenderNo', e.target.value)}
              className="rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs text-slate-900"
            />
            <input
              type="text"
              required
              placeholder={t('staffOps.auctionTitlePlaceholder')}
              value={auctionForm.auctionTitle}
              onChange={(e) => updateAuctionForm('auctionTitle', e.target.value)}
              className="rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs text-slate-900"
            />
            <input
              type="number"
              required
              placeholder={t('staffOps.tenderFeePlaceholder')}
              value={auctionForm.tenderFee}
              onChange={(e) => updateAuctionForm('tenderFee', e.target.value)}
              className="rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs text-slate-900"
            />
            <input
              type="number"
              required
              placeholder={t('staffOps.emdPlaceholder')}
              value={auctionForm.emdAmount}
              onChange={(e) => updateAuctionForm('emdAmount', e.target.value)}
              className="rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs text-slate-900"
            />
            <input
              type="datetime-local"
              required
              value={auctionForm.auctionStartTime}
              onChange={(e) => updateAuctionForm('auctionStartTime', e.target.value)}
              className="rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs text-slate-900"
            />
            <input
              type="datetime-local"
              required
              value={auctionForm.auctionEndTime}
              onChange={(e) => updateAuctionForm('auctionEndTime', e.target.value)}
              className="rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs text-slate-900"
            />
            <div>
              <label className="mb-0.5 block text-[10px] font-semibold text-slate-600">
                {t('staffOps.postBidTimerLabel')}
              </label>
              <input
                type="number"
                min={0}
                required
                value={auctionForm.bidTimerSec}
                onChange={(e) => updateAuctionForm('bidTimerSec', e.target.value)}
                className="w-full rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs text-slate-900"
              />
            </div>
          </div>
          <button
            type="submit"
            disabled={
              !auctionForm.shopId ||
              auctionSubmissionStatus === 'submitting' ||
              auctionSubmissionStatus === 'submitted'
            }
            aria-live="polite"
            className={`flex items-center gap-1.5 rounded-lg px-3 py-1.5 text-xs font-semibold text-white disabled:opacity-50 ${
              auctionSubmissionStatus === 'submitted'
                ? 'bg-emerald-700'
                : 'bg-amber-600 hover:bg-amber-500'
            }`}
          >
            {auctionSubmissionStatus === 'submitting'
              ? t('staffOps.submittingAuction')
              : auctionSubmissionStatus === 'submitted'
                ? t('staffOps.auctionSubmitted')
                : t('staffOps.createAuctionBtn')}
          </button>
        </form>
      )}

      {activeStaffTab === 'auctions' && canUpdateAuction && liveReadyAuctions.length > 0 && (
        <div className="space-y-2 rounded-xl border border-slate-200 bg-slate-50 p-4">
          <h4 className="text-sm font-bold text-nmc-navy">{t('staffOps.liveRoomControl')}</h4>
          {liveReadyAuctions.map((auc) => (
            <div
              key={auc.auctionId}
              className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-slate-200 bg-white p-2.5 text-xs"
            >
              <div>
                <span className="font-bold">{auc.tenderNo}</span> •{' '}
                {t(`auctionStatuses.${auc.auctionStatus}`, {
                  defaultValue: auc.auctionStatus,
                })}
              </div>
              {auc.auctionStatus === 'LIVE' ? (
                <button
                  type="button"
                  onClick={() => handleCloseAuction(auc.auctionId)}
                  className="rounded bg-rose-700 px-2.5 py-1 font-semibold text-white hover:bg-rose-600"
                >
                  {t('staffOps.closeAuction')}
                </button>
              ) : (
                <button
                  type="button"
                  onClick={() => handleStartLive(auc.auctionId)}
                  className="rounded bg-emerald-700 px-2.5 py-1 font-semibold text-white hover:bg-emerald-600"
                >
                  {t('staffOps.startLiveRoom')}
                </button>
              )}
            </div>
          ))}
        </div>
      )}

      {activeStaffTab === 'auctions' && canApproveAuction && (
        <div className="space-y-2.5 rounded-xl border border-amber-200 bg-amber-50/60 p-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h4 className="flex items-center gap-1.5 text-sm font-bold text-nmc-navy">
              <FileSignature className="h-4 w-4 text-amber-700" />
              {t('staffOps.dmcQueueTitle')}
            </h4>
            <div className="flex flex-wrap items-center gap-2 text-xs">
              <select
                value={dscMode}
                onChange={(e) => setDscMode(e.target.value as SignatureMode)}
                className="rounded-lg border border-amber-300 bg-white px-2.5 py-1 font-semibold text-slate-800"
              >
                <option value="DEV_SIMULATED">{t('staffOps.dscModeDev')}</option>
                <option value="LOCAL_BRIDGE" disabled>
                  {t('staffOps.dscModeBridge')}
                </option>
              </select>
              <button
                type="button"
                disabled
                className="flex items-center gap-1 rounded-lg border border-nmc-navy/30 bg-white px-2.5 py-1 font-semibold text-nmc-navy hover:bg-slate-100"
              >
                <Usb className="h-3.5 w-3.5" />
                {t('bidderOps.dscIntegrationPending')}
              </button>
            </div>
          </div>
          {draftAuctions.length === 0 ? (
            <p className="text-xs text-slate-600">{t('staffOps.noDrafts')}</p>
          ) : (
            <div className="space-y-2">
              {draftAuctions.map((auc) => (
                <div
                  key={auc.auctionId}
                  className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-slate-200 bg-white p-3 text-xs"
                >
                  <div>
                    <div className="font-bold text-slate-900">
                      {auc.tenderNo} — {auc.auctionTitle}
                    </div>
                    <div className="text-slate-600">
                      {t(`divisions.${auc.divisionCode}`, { defaultValue: auc.divisionName })} •{' '}
                      {auc.complexName} {t('ui.shop')} {auc.shopNo} • {t('ui.reservePrice')} ₹
                      {auc.baseReservePrice} • EMD ₹{auc.emdAmount}
                    </div>
                  </div>
                  <div className="flex items-center gap-2">
                    <button
                      type="button"
                      onClick={() => handleDmcApprovePublish(auc.auctionId)}
                      className="rounded-lg bg-emerald-700 px-3 py-1.5 font-semibold text-white hover:bg-emerald-600"
                    >
                      {t('staffOps.approvePublishBtn')}
                    </button>
                    <button
                      type="button"
                      onClick={() => handleDmcCancel(auc.auctionId)}
                      className="flex items-center gap-1 rounded-lg border border-rose-300 px-2.5 py-1.5 font-semibold text-rose-700 hover:bg-rose-50"
                    >
                      <XCircle className="h-3.5 w-3.5" />
                      {t('staffOps.cancelBtn')}
                    </button>
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>
      )}

      {activeStaffTab === 'scrutiny' && canScrutinize && (
        <div className="space-y-2.5 rounded-xl border border-slate-200 bg-slate-50 p-4">
          <h4 className="flex items-center gap-1.5 text-sm font-bold text-nmc-navy">
            <UserCheck className="h-4 w-4 text-amber-600" />
            {t('staffOps.scrutinyTitle')}
          </h4>
          {applications.length === 0 ? (
            <p className="text-xs text-slate-600">{t('staffOps.noApplications')}</p>
          ) : (
            <div className="space-y-2.5">
              {applications.map((app) => (
                <div
                  key={app.applicationId}
                  className="space-y-2 rounded-lg border border-slate-200 bg-white p-3 text-xs"
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div>
                      <span className="font-mono font-semibold text-nmc-navy">
                        {app.applicationNo}
                      </span>{' '}
                      • <span className="font-bold">{app.citizenName}</span> ({app.panMasked},{' '}
                      {app.citizenCategory})
                      <div className="text-slate-500">
                        {app.tenderNo} • {t('ui.fee')}:{' '}
                        {t(app.tenderFeePaid ? 'workflowStatuses.PAID' : 'workflowStatuses.UNPAID')} • EMD:{' '}
                        {t(app.emdPaid ? 'workflowStatuses.PAID' : 'workflowStatuses.UNPAID')}
                      </div>
                    </div>
                    <span
                      className={`rounded-full px-2.5 py-0.5 font-semibold ${
                        app.scrutinyStatus === 'APPROVED'
                          ? 'bg-emerald-100 text-emerald-800'
                          : app.scrutinyStatus === 'REJECTED'
                            ? 'bg-rose-100 text-rose-800'
                            : app.scrutinyStatus === 'SHORTFALL_RAISED'
                              ? 'bg-amber-100 text-amber-800'
                              : 'bg-slate-100 text-slate-800'
                      }`}
                    >
                      {app.scrutinyStatus === 'APPROVED' && (
                        <CheckCircle2 className="mr-1 inline h-3.5 w-3.5" />
                      )}
                      {translateStatus(app.scrutinyStatus)}
                      {app.isEligibleToBid ? ` • ${t('staffOps.eligibleToBid')}` : ''}
                    </span>
                  </div>

                  {app.documents.length > 0 && (
                    <div className="space-y-1 border-t border-slate-100 pt-2">
                      {app.documents.map((doc) => (
                        <div
                          key={doc.docId}
                          className="flex flex-wrap items-center justify-between gap-2 rounded bg-slate-50 px-2 py-1"
                        >
                          <span className="flex items-center gap-1">
                            {doc.verificationStatus === 'VERIFIED' && (
                              <CheckCircle2 className="h-3.5 w-3.5 text-emerald-700" />
                            )}
                            <strong>
                              {t(`documentTypes.${doc.docType}`, { defaultValue: doc.docType })}
                            </strong>{' '}
                            •{' '}
                            <span
                              className={
                                doc.verificationStatus === 'VERIFIED'
                                  ? 'font-semibold text-emerald-800'
                                  : doc.verificationStatus === 'REJECTED'
                                    ? 'font-semibold text-rose-700'
                                    : 'text-slate-600'
                              }
                            >
                              {translateStatus(doc.verificationStatus)}
                            </span>
                          </span>
                          <div className="flex items-center gap-1.5">
                            <button
                              type="button"
                              onClick={() => handleDownloadDoc(doc.docId, doc.docType)}
                              className="flex items-center gap-1 rounded border border-slate-300 bg-white px-2 py-0.5 font-medium text-slate-700 hover:bg-slate-100"
                            >
                              <Download className="h-3 w-3" /> {t('staffOps.decryptDocument')}
                            </button>
                            {doc.verificationStatus !== 'VERIFIED' && (
                              <>
                                <button
                                  type="button"
                                  onClick={() => handleVerifyDoc(doc.docId, 'VERIFIED')}
                                  className="rounded bg-emerald-600 px-2 py-0.5 font-semibold text-white hover:bg-emerald-500"
                                >
                                  {t('staffOps.verifyDocument')}
                                </button>
                                <button
                                  type="button"
                                  onClick={() => handleVerifyDoc(doc.docId, 'REJECTED')}
                                  className="rounded bg-rose-600 px-2 py-0.5 font-semibold text-white hover:bg-rose-500"
                                >
                                  {t('staffOps.reject')}
                                </button>
                              </>
                            )}
                          </div>
                        </div>
                      ))}
                    </div>
                  )}

                  {app.scrutinyStatus !== 'APPROVED' && app.scrutinyStatus !== 'REJECTED' && (
                    <div className="flex flex-wrap items-center gap-2 pt-1">
                      <input
                        type="text"
                        placeholder={t('staffOps.scrutinyRemarksPlaceholder')}
                        value={remarksMap[app.applicationId] ?? ''}
                        onChange={(e) =>
                          setRemarksMap((prev) => ({
                            ...prev,
                            [app.applicationId]: e.target.value,
                          }))
                        }
                        className="flex-1 rounded border border-slate-300 px-2 py-1 text-xs text-slate-900"
                      />
                      <button
                        type="button"
                        onClick={() => handleDecideScrutiny(app.applicationId, 'APPROVED')}
                        className="flex items-center gap-1 rounded bg-emerald-700 px-2.5 py-1 font-semibold text-white hover:bg-emerald-600"
                      >
                        <CheckCircle2 className="h-3.5 w-3.5" /> {t('staffOps.approve')}
                      </button>
                      {(app.shortfallCount ?? 0) === 0 && app.scrutinyStatus === 'PENDING' && (
                        <button
                          type="button"
                          onClick={() =>
                            handleDecideScrutiny(app.applicationId, 'SHORTFALL_RAISED')
                          }
                          className="rounded border border-amber-400 bg-amber-50 px-2.5 py-1 font-semibold text-amber-800 hover:bg-amber-100"
                        >
                          {t('staffOps.shortfall48Hours')}
                        </button>
                      )}
                      <button
                        type="button"
                        onClick={() => handleDecideScrutiny(app.applicationId, 'REJECTED')}
                        className="rounded border border-rose-300 px-2.5 py-1 font-semibold text-rose-700 hover:bg-rose-50"
                      >
                        {t('staffOps.reject')}
                      </button>
                    </div>
                  )}
                </div>
              ))}
            </div>
          )}
        </div>
      )}

      {activeStaffTab === 'payments' && canReadPayments && !paymentSummary && (
        <p className="rounded-xl border border-dashed border-slate-300 bg-slate-50 p-4 text-xs text-slate-600">
          {t('staffOps.noPaymentData')}
        </p>
      )}

      {activeStaffTab === 'payments' && canReadPayments && paymentSummary && (
        <div className="space-y-3 rounded-xl border border-slate-200 bg-slate-50 p-4">
          <h4 className="flex items-center gap-1.5 text-sm font-bold text-nmc-navy">
            <Landmark className="h-4 w-4 text-amber-600" />
            {t('staffOps.accountsTitle')}
          </h4>
          <div className="grid gap-2 sm:grid-cols-3 text-xs">
            <div className="rounded-lg border border-slate-200 bg-white p-2.5">
              <div className="text-slate-500">{t('staffOps.revenueLabel')}</div>
              <div className="mt-0.5 font-bold text-emerald-700">
                ₹{paymentSummary.nmcRevenueTenderFees}
              </div>
            </div>
            <div className="rounded-lg border border-slate-200 bg-white p-2.5">
              <div className="text-slate-500">{t('staffOps.escrowLabel')}</div>
              <div className="mt-0.5 font-bold text-nmc-navy">
                ₹{paymentSummary.nmcEscrowEmdHeld}
              </div>
            </div>
            <div className="rounded-lg border border-slate-200 bg-white p-2.5">
              <div className="text-slate-500">{t('staffOps.refundedLabel')}</div>
              <div className="mt-0.5 font-bold text-slate-700">
                ₹{paymentSummary.emdRefundedTotal}
              </div>
            </div>
          </div>

          {payments.length > 0 && (
            <div className="space-y-1.5 text-xs">
              {payments.map((p) => (
                <div
                  key={p.paymentId}
                  className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-slate-200 bg-white p-2.5"
                >
                  <div>
                    <span className="font-semibold">{p.citizenName}</span> •{' '}
                    {t(`paymentPurposes.${p.paymentPurpose}`, { defaultValue: p.paymentPurpose })} •{' '}
                    ₹{p.amount} (
                    {t(`paymentGateways.${p.gatewayName}`, { defaultValue: p.gatewayName })})
                    <div className="font-mono text-slate-500">
                      {p.gatewayTxnId} {p.bankUtrNo ? `• UTR: ${p.bankUtrNo}` : ''}
                    </div>
                  </div>
                  <div className="flex items-center gap-2">
                    <span className="rounded-full bg-slate-100 px-2 py-0.5 font-semibold">
                      {translateStatus(p.paymentStatus)}
                    </span>
                    {canReconcilePayments && p.paymentStatus === 'INITIATED' && (
                      <button
                        type="button"
                        onClick={() => handleReconcilePayment(p.paymentId)}
                        className="rounded bg-emerald-700 px-2.5 py-1 font-semibold text-white hover:bg-emerald-600"
                      >
                        {t('staffOps.confirmUtr')}
                      </button>
                    )}
                    {(p.paymentStatus === 'SUCCESS' || p.paymentStatus === 'REFUNDED') && (
                      <button
                        type="button"
                        onClick={() => handleDownloadReceipt(p.paymentId)}
                        className="rounded border border-nmc-navy bg-nmc-navy px-2.5 py-1 font-semibold text-white hover:bg-slate-800"
                      >
                        {t('staffOps.receiptPdf')}
                      </button>
                    )}
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>
      )}

      {activeStaffTab === 'settlement' && canManageSettlements && (
          <div className="space-y-3 rounded-xl border border-emerald-200 bg-emerald-50/50 p-4 text-xs">
            <h4 className="text-sm font-bold text-nmc-navy">
              {t('staffOps.postAuctionSettlementTitle')}
            </h4>

            {closedOrAwarded.length === 0 && allotments.length === 0 && (
              <p className="rounded-lg border border-dashed border-emerald-300 bg-white p-3 text-slate-600">
                {t('staffOps.noSettlements')}
              </p>
            )}

            {closedOrAwarded.map((auc) => {
              const hasAllotment = allotments.some((al) => al.auctionId === auc.auctionId);
              return (
                <div
                  key={auc.auctionId}
                  className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-slate-200 bg-white p-2.5"
                >
                  <div>
                    <span className="font-bold">{auc.tenderNo}</span> •{' '}
                    {t(`auctionStatuses.${auc.auctionStatus}`, {
                      defaultValue: auc.auctionStatus,
                    })}{' '}
                    • {t('staffOps.h1Label')}: ₹
                    {auc.currentHighestBid ?? 0}
                  </div>
                  <div className="flex flex-wrap gap-1.5">
                    {canCbsReport && (
                      <button
                        type="button"
                        onClick={() => handleDownloadCbs(auc.auctionId)}
                        className="rounded border border-slate-300 bg-slate-50 px-2.5 py-1 font-semibold text-slate-800 hover:bg-slate-100"
                      >
                        {t('staffOps.cbsPdf')}
                      </button>
                    )}
                    {canCreateAllotment && auc.auctionStatus === 'CLOSED' && !hasAllotment && (
                      <button
                        type="button"
                        onClick={() => handleCreateProvisional(auc.auctionId)}
                        className="rounded bg-nmc-navy px-2.5 py-1 font-semibold text-white hover:bg-slate-800"
                      >
                        {t('staffOps.issueProvisionalAllotment')}
                      </button>
                    )}
                    {canRefundEmd && (
                      <button
                        type="button"
                        onClick={() => handleRefundNonWinners(auc.auctionId)}
                        className="rounded bg-amber-600 px-2.5 py-1 font-semibold text-white hover:bg-amber-500"
                      >
                        {t('staffOps.refundNonWinners')}
                      </button>
                    )}
                  </div>
                </div>
              );
            })}

            {allotments.map((al) => (
              <div
                key={al.allotmentId}
                className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-emerald-200 bg-white p-2.5"
              >
                <div>
                  <div className="font-bold text-slate-900">
                    {al.allotmentLetterNo} • {al.winnerName} (₹{al.winningBidAmount})
                  </div>
                  <div className="text-slate-600">
                    {al.complexName} {t('ui.shop')} {al.shopNo} • {t('staffOps.allotmentStatus')}:{' '}
                    <strong>{translateStatus(al.allotmentStatus)}</strong>
                  </div>
                </div>
                {canApproveAllotment && al.allotmentStatus === 'PROVISIONAL' && (
                  <button
                    type="button"
                    onClick={() => handleApproveAllotmentDsc(al.allotmentId)}
                    className="rounded bg-emerald-700 px-3 py-1 font-semibold text-white hover:bg-emerald-600"
                  >
                    {t('staffOps.signAllotment')}
                  </button>
                )}
              </div>
            ))}
          </div>
        )}
            {activeStaffTab === 'audit' && auditContent}
          </div>
        </>
      )}
    </div>
  );
}

