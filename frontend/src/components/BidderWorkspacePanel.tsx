import { ChangeEvent, useEffect, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { CheckCircle2, CreditCard, FileUp, Landmark, ShieldCheck } from 'lucide-react';

export interface BidderDoc {
  docId: number;
  docType: string;
  filePath: string;
  fileSha256: string;
  verificationStatus: string;
  verifiedAt: string | null;
  createdAt: string;
}

export interface BidderApplication {
  applicationId: number;
  auctionId: number;
  applicationNo: string;
  tenderFeePaid: boolean;
  emdPaid: boolean;
  scrutinyStatus: string;
  scrutinyRemarks: string | null;
  shortfallDeadline?: string | null;
  isEligibleToBid: boolean;
  tenderNo: string;
  auctionTitle: string;
  tenderFee: number;
  emdAmount: number;
  shopNo: string;
  complexName: string;
  documents: BidderDoc[];
}

interface PaymentRecord {
  paymentId: number;
  applicationId: number;
  paymentPurpose: string;
  amount: number;
  gatewayName: string;
  gatewayTxnId: string;
  bankUtrNo: string | null;
  paymentStatus: string;
}

interface AllotmentRecord {
  allotmentId: number;
  auctionId: number;
  allotmentLetterNo: string;
  winningBidAmount: number;
  emdAmount: number;
  balancePayable: number;
  hasPdf: boolean;
  leaseStartDate: string | null;
  leaseEndDate: string | null;
  allotmentStatus: string;
  tenderNo: string;
  shopNo: string;
  complexName: string;
}

interface BidderWorkspacePanelProps {
  accessToken: string;
  refreshSignal: number;
  onProfileUpdated: (profile: Record<string, unknown>) => void;
}

const DOC_TYPES = ['PAN', 'AADHAAR', 'CASTE_CERT', 'DOMICILE', 'SOLVENCY', 'AFFIDAVIT'];
const GATEWAYS = ['SBI_EPAY', 'RAZORPAY', 'PAYU', 'NEFT_CHALLAN'];
const WORKSPACE_SECTIONS = ['auctions', 'receipts', 'allotments'] as const;
type WorkspaceSection = (typeof WORKSPACE_SECTIONS)[number];

function formatStatus(status: string): string {
  return status
    .split('_')
    .map((part) => part.charAt(0) + part.slice(1).toLowerCase())
    .join(' ');
}

export function BidderWorkspacePanel({
  accessToken,
  refreshSignal,
  onProfileUpdated,
}: BidderWorkspacePanelProps) {
  const { t } = useTranslation();
  const translateStatus = (status: string) =>
    t(`workflowStatuses.${status}`, { defaultValue: formatStatus(status) });
  const [activeSection, setActiveSection] = useState<WorkspaceSection>('auctions');
  const [applications, setApplications] = useState<BidderApplication[]>([]);
  const [payments, setPayments] = useState<PaymentRecord[]>([]);
  const [allotments, setAllotments] = useState<AllotmentRecord[]>([]);
  const [docTypeMap, setDocTypeMap] = useState<Record<number, string>>({});
  const [gatewayMap, setGatewayMap] = useState<Record<number, string>>({});
  const [dscSerialNo, setDscSerialNo] = useState<string | null>(null);
  const [feedback, setFeedback] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [pendingSandbox, setPendingSandbox] = useState<{
    paymentId: number;
    amount: number;
    purpose: string;
    gatewayName: string;
    gatewayTxnId: string;
    orderId: string;
    checkoutMode: string;
    splitLedgerTarget: string;
    sandboxVerifyToken?: string;
  } | null>(null);
  const [sandboxMethod, setSandboxMethod] = useState<'UPI' | 'CARD' | 'NETBANKING'>('UPI');
  const [sandboxBusy, setSandboxBusy] = useState(false);

  const loadWorkspace = async () => {
    try {
      const [appsRes, payRes, allotRes, profileRes] = await Promise.all([
        fetch('/api/v1/applications/my', { headers: { Authorization: `Bearer ${accessToken}` } }),
        fetch('/api/v1/payments/my', { headers: { Authorization: `Bearer ${accessToken}` } }),
        fetch('/api/v1/allotments', { headers: { Authorization: `Bearer ${accessToken}` } }),
        fetch('/api/v1/auth/me', { headers: { Authorization: `Bearer ${accessToken}` } }),
      ]);
      const appsJson = await appsRes.json();
      const payJson = await payRes.json();
      const allotJson = allotRes.ok ? await allotRes.json() : { allotments: [] };
      const profile = profileRes.ok ? await profileRes.json() : {};
      setApplications(appsJson.applications ?? []);
      setPayments(payJson.payments ?? []);
      setAllotments(allotJson.allotments ?? []);
      setDscSerialNo(profile.dscSerialNo ?? null);
      if (profileRes.ok) onProfileUpdated(profile);
    } catch {
      // ignore
    }
  };

  useEffect(() => {
    void loadWorkspace();
  }, [accessToken, refreshSignal]);

  const handleUploadDoc = async (applicationId: number, e: ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    setError(null);
    setFeedback(null);
    const docType = docTypeMap[applicationId] ?? 'PAN';
    const formData = new FormData();
    formData.append('docType', docType);
    formData.append('file', file);

    try {
      const res = await fetch(`/api/v1/applications/${applicationId}/documents`, {
        method: 'POST',
        headers: { Authorization: `Bearer ${accessToken}` },
        body: formData,
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.message || t('bidderOps.uploadFailed'));
      setFeedback(
        t('bidderOps.documentUploaded', {
          document: t(`documentTypes.${docType}`, { defaultValue: docType }),
        }),
      );
      await loadWorkspace();
    } catch (err) {
      setError((err as Error).message);
    } finally {
      e.target.value = '';
    }
  };

  const handlePay = async (
    applicationId: number,
    purpose: 'TENDER_FEE' | 'EMD' | 'H1_BALANCE_PAYMENT',
  ) => {
    setError(null);
    setFeedback(null);
    const gatewayName = gatewayMap[applicationId] ?? 'SBI_EPAY';
    try {
      const initRes = await fetch('/api/v1/payments/initiate', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${accessToken}`,
        },
        body: JSON.stringify({ applicationId, paymentPurpose: purpose, gatewayName }),
      });
      const initData = await initRes.json();
      if (!initRes.ok) {
        throw new Error(initData.message || t('bidderOps.paymentInitiationFailed'));
      }

      if (gatewayName === 'NEFT_CHALLAN') {
        setFeedback(
          t('bidderOps.neftChallanGenerated', {
            transaction: initData.gatewayTxnId,
            amount: `₹${initData.amount}`,
          }),
        );
        await loadWorkspace();
        return;
      }

      setPendingSandbox({
        paymentId: initData.paymentId,
        amount: initData.amount,
        purpose,
        gatewayName,
        gatewayTxnId: initData.gatewayTxnId,
        orderId: initData.orderId,
        checkoutMode: initData.checkoutMode ?? 'LOCAL_SANDBOX',
        splitLedgerTarget: initData.splitLedgerTarget,
        sandboxVerifyToken: initData.sandboxVerifyToken,
      });
    } catch (err) {
      setError((err as Error).message);
    }
  };

  const handleConfirmSandbox = async (status: 'SUCCESS' | 'FAILED') => {
    if (!pendingSandbox) return;
    setSandboxBusy(true);
    setError(null);
    setFeedback(null);
    try {
      const confRes = await fetch(`/api/v1/payments/${pendingSandbox.paymentId}/confirm`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${accessToken}`,
        },
        body: JSON.stringify({
          paymentStatus: status,
          bankUtrNo: `UTR-${pendingSandbox.gatewayName}-${sandboxMethod}-${Date.now()}`,
          gatewayOrderId: pendingSandbox.orderId,
          gatewayPaymentId: pendingSandbox.gatewayTxnId,
          gatewaySignature: pendingSandbox.sandboxVerifyToken,
        }),
      });
      const confData = await confRes.json();
      if (!confRes.ok) {
        throw new Error(confData.message || t('bidderOps.paymentConfirmationFailed'));
      }
      if (status === 'SUCCESS') {
        setFeedback(
          t('bidderOps.paymentCompleted', {
            purpose: t(`paymentPurposes.${pendingSandbox.purpose}`, {
              defaultValue: pendingSandbox.purpose,
            }),
            gateway: t(`paymentGateways.${pendingSandbox.gatewayName}`, {
              defaultValue: pendingSandbox.gatewayName,
            }),
            method: t(`paymentGateways.${sandboxMethod}`, { defaultValue: sandboxMethod }),
            utr: confData.bankUtrNo,
          }),
        );
      } else {
        setError(
          t('bidderOps.paymentFailed', {
            purpose: t(`paymentPurposes.${pendingSandbox.purpose}`, {
              defaultValue: pendingSandbox.purpose,
            }),
          }),
        );
      }
      setPendingSandbox(null);
      await loadWorkspace();
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setSandboxBusy(false);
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
        throw new Error(errData.message || t('bidderOps.receiptDownloadFailed'));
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

  return (
    <div className="space-y-4 border-t border-slate-200 pt-4">
      <h4 className="flex items-center gap-2 text-sm font-bold text-nmc-navy">
        <Landmark className="h-4 w-4 text-amber-600" />
        {t('bidderOps.title')}
      </h4>

      <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-slate-200 bg-slate-50 p-3">
        <p className="text-xs text-slate-700">
          {dscSerialNo
            ? t('bidderOps.dscBoundStatus', { serial: dscSerialNo })
            : t('bidderOps.dscNotBound')}
        </p>
        <span className="rounded-lg border border-slate-300 px-3 py-2 text-xs font-semibold text-slate-500">
          {t('bidderOps.dscIntegrationPending')}
        </span>
      </div>

      {error && (
        <div className="fixed bottom-5 right-5 z-50 flex max-w-sm items-center justify-between gap-3 rounded-xl border border-rose-300 bg-rose-50 px-4 py-3 text-xs font-medium text-rose-900 shadow-lg">
          <span>{error}</span>
          <button type="button" onClick={() => setError(null)} className="font-bold text-rose-700 hover:text-rose-950">
            ×
          </button>
        </div>
      )}
      {feedback && (
        <div className="fixed bottom-5 right-5 z-50 flex max-w-sm items-center justify-between gap-3 rounded-xl border border-emerald-300 bg-emerald-50 px-4 py-3 text-xs font-medium text-emerald-900 shadow-lg">
          <span>{feedback}</span>
          <button type="button" onClick={() => setFeedback(null)} className="font-bold text-emerald-700 hover:text-emerald-950">
            ×
          </button>
        </div>
      )}

      <div
        role="tablist"
        aria-label={t('bidderOps.title')}
        className="grid grid-cols-3 gap-2"
      >
        {WORKSPACE_SECTIONS.map((section, index) => {
          const itemCount =
            section === 'auctions'
              ? applications.length
              : section === 'receipts'
                ? payments.length
                : allotments.length;
          const isActive = activeSection === section;

          return (
            <button
              key={section}
              id={`bidder-tab-${section}`}
              type="button"
              role="tab"
              aria-selected={isActive}
              aria-controls="bidder-workspace-panel"
              tabIndex={isActive ? 0 : -1}
              onClick={() => setActiveSection(section)}
              onKeyDown={(event) => {
                if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return;
                event.preventDefault();
                const direction = event.key === 'ArrowRight' ? 1 : -1;
                const nextIndex =
                  (index + direction + WORKSPACE_SECTIONS.length) % WORKSPACE_SECTIONS.length;
                const nextSection = WORKSPACE_SECTIONS[nextIndex] ?? section;
                setActiveSection(nextSection);
                document.getElementById(`bidder-tab-${nextSection}`)?.focus();
              }}
              className={`flex min-h-16 flex-col items-center justify-center gap-1 rounded-xl border-2 px-2 py-3 text-center text-xs font-bold transition sm:text-sm ${
                isActive
                  ? 'border-nmc-navy bg-nmc-navy text-white shadow-sm'
                  : 'border-slate-200 bg-white text-slate-700 hover:border-nmc-navy/40 hover:bg-slate-50'
              }`}
            >
              <span>{t(`bidderOps.${section}Section`)}</span>
              <span
                className={`rounded-full px-2 py-0.5 text-[10px] ${
                  isActive ? 'bg-white/15 text-white' : 'bg-slate-100 text-slate-600'
                }`}
              >
                {itemCount}
              </span>
            </button>
          );
        })}
      </div>

      {activeSection === 'auctions' && (
        <div
          id="bidder-workspace-panel"
          role="tabpanel"
          aria-labelledby="bidder-tab-auctions"
          className="rounded-xl border border-slate-200 bg-white p-3"
        >
          {applications.length === 0 ? (
            <p className="rounded-xl border border-dashed border-slate-300 bg-slate-50 p-4 text-xs text-slate-600">
              {t('bidderOps.empty')}
            </p>
          ) : (
            <div className="space-y-3">
              {applications.map((app) => (
            <div
              key={app.applicationId}
              className="space-y-3 rounded-xl border border-slate-200 bg-slate-50 p-4 text-xs"
            >
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div>
                  <span className="font-mono font-semibold text-nmc-navy">{app.applicationNo}</span>
                  <div className="mt-0.5 text-sm font-bold text-slate-900">
                    {app.tenderNo} — {app.auctionTitle}
                  </div>
                  <div className="text-slate-600">
                    {app.complexName} • Shop {app.shopNo}
                  </div>
                </div>
                <div className="flex flex-wrap gap-1.5">
                  <span
                    className={`rounded-full px-2.5 py-0.5 font-semibold ${
                      app.scrutinyStatus === 'APPROVED'
                        ? 'bg-emerald-100 text-emerald-800'
                        : app.scrutinyStatus === 'REJECTED'
                          ? 'bg-rose-100 text-rose-800'
                          : 'bg-amber-100 text-amber-800'
                    }`}
                  >
                    {t('bidderOps.scrutinyPrefix', {
                      status: translateStatus(app.scrutinyStatus),
                    })}
                  </span>
                  <span
                    className={`flex items-center gap-1 rounded-full px-2.5 py-0.5 font-semibold ${
                      app.isEligibleToBid
                        ? 'bg-emerald-600 text-white'
                        : 'bg-slate-200 text-slate-700'
                    }`}
                  >
                    <ShieldCheck className="h-3.5 w-3.5" />
                    {app.isEligibleToBid ? t('bidderOps.eligible') : t('bidderOps.notEligible')}
                  </span>
                </div>
              </div>

              {/* 5-Step Bidder Progress Stepper */}
              {(() => {
                const steps = [
                  { label: `1. ${t('bidderOps.stepApplied')}`, done: true },
                  { label: `2. ${t('bidderOps.stepKyc')}`, done: app.documents.length > 0 },
                  {
                    label:
                      app.scrutinyStatus === 'SHORTFALL_RAISED'
                        ? `3. ${t('bidderOps.stepShortfall')}`
                        : app.scrutinyStatus === 'REJECTED'
                          ? `3. ${t('bidderOps.stepRejected')}`
                          : `3. ${t('bidderOps.stepScrutiny')}`,
                    done: app.scrutinyStatus === 'APPROVED',
                    warn: app.scrutinyStatus === 'SHORTFALL_RAISED',
                    fail: app.scrutinyStatus === 'REJECTED',
                  },
                  { label: `4. ${t('bidderOps.stepFeeEmd')}`, done: app.tenderFeePaid && app.emdPaid },
                  { label: `5. ${t('bidderOps.stepReadyToBid')}`, done: app.isEligibleToBid },
                ];
                return (
                  <div className="grid grid-cols-5 gap-1.5 rounded-lg border border-slate-200 bg-white p-2">
                    {steps.map((st) => (
                      <div
                        key={st.label}
                        className={`rounded px-2 py-1 text-center text-[11px] font-semibold ${
                          st.done
                            ? 'bg-emerald-100 text-emerald-800'
                            : st.fail
                              ? 'bg-rose-100 text-rose-800'
                              : st.warn
                                ? 'bg-amber-100 text-amber-800'
                                : 'bg-slate-100 text-slate-500'
                        }`}
                      >
                        {st.done ? '✓ ' : ''}
                        {st.label}
                      </div>
                    ))}
                  </div>
                );
              })()}

              {app.scrutinyRemarks && (
                <div className="rounded-lg border border-amber-200 bg-amber-50 px-3 py-1.5 text-amber-900">
                  <div>
                    <strong>
                      {app.scrutinyStatus === 'SHORTFALL_RAISED'
                        ? t('bidderOps.shortfallQuery')
                        : t('bidderOps.remarks')}
                    </strong>{' '}
                    {app.scrutinyRemarks}
                  </div>
                  {app.scrutinyStatus === 'SHORTFALL_RAISED' && app.shortfallDeadline && (
                    <div className="mt-0.5 font-semibold text-rose-700">
                      {t('bidderOps.reuploadBefore')}{' '}
                      {new Date(app.shortfallDeadline).toLocaleString('en-IN', {
                        timeZone: 'Asia/Kolkata',
                      })}{' '}
                      IST
                    </div>
                  )}
                </div>
              )}

              {/* Split-Accounting Payment Controls */}
              <div className="flex flex-wrap items-center gap-2 rounded-lg border border-slate-200 bg-white p-2.5">
                <CreditCard className="h-4 w-4 text-nmc-navy" />
                <select
                  value={gatewayMap[app.applicationId] ?? 'SBI_EPAY'}
                  onChange={(e) =>
                    setGatewayMap((prev) => ({ ...prev, [app.applicationId]: e.target.value }))
                  }
                  className="rounded border border-slate-300 bg-slate-50 px-2 py-1 text-xs text-slate-900"
                >
                  {GATEWAYS.map((gw) => (
                    <option key={gw} value={gw}>
                      {t(`paymentGateways.${gw}`, { defaultValue: gw })}
                    </option>
                  ))}
                </select>
                {app.tenderFeePaid ? (
                  <span className="flex items-center gap-1 rounded bg-emerald-100 px-2 py-1 font-semibold text-emerald-800">
                    <CheckCircle2 className="h-3.5 w-3.5" /> {t('bidderOps.tenderFeePaid')}
                  </span>
                ) : (
                  <button
                    type="button"
                    onClick={() => handlePay(app.applicationId, 'TENDER_FEE')}
                    className="rounded bg-nmc-navy px-2.5 py-1 font-semibold text-white hover:bg-slate-800"
                  >
                    {t('bidderOps.payTenderFee', { amount: `₹${app.tenderFee}` })}
                  </button>
                )}
                {app.emdPaid ? (
                  <span className="flex items-center gap-1 rounded bg-emerald-100 px-2 py-1 font-semibold text-emerald-800">
                    <CheckCircle2 className="h-3.5 w-3.5" /> {t('bidderOps.emdEscrowed')}
                  </span>
                ) : (
                  <button
                    type="button"
                    onClick={() => handlePay(app.applicationId, 'EMD')}
                    className="rounded bg-amber-600 px-2.5 py-1 font-semibold text-white hover:bg-amber-500"
                  >
                    {t('bidderOps.payEmd', { amount: `₹${app.emdAmount}` })}
                  </button>
                )}
              </div>

              {/* Encrypted KYC Document Upload */}
              <div className="space-y-2 rounded-lg border border-slate-200 bg-white p-2.5">
                <div className="flex flex-wrap items-center gap-2">
                  <FileUp className="h-4 w-4 text-nmc-navy" />
                  <select
                    value={docTypeMap[app.applicationId] ?? 'PAN'}
                    onChange={(e) =>
                      setDocTypeMap((prev) => ({ ...prev, [app.applicationId]: e.target.value }))
                    }
                    className="rounded border border-slate-300 bg-slate-50 px-2 py-1 text-xs text-slate-900"
                  >
                    {DOC_TYPES.map((dt) => (
                      <option key={dt} value={dt}>
                        {t(`documentTypes.${dt}`, { defaultValue: dt })}
                      </option>
                    ))}
                  </select>
                  <label className="cursor-pointer rounded bg-slate-800 px-2.5 py-1 font-semibold text-white hover:bg-slate-700">
                    {t('bidderOps.uploadKycBtn')}
                    <input
                      type="file"
                      className="hidden"
                      onChange={(e) => handleUploadDoc(app.applicationId, e)}
                    />
                  </label>
                </div>

                {app.documents.length > 0 && (
                  <div className="flex flex-wrap gap-1.5 pt-1">
                    {app.documents.map((doc) => (
                      <span
                        key={doc.docId}
                        className={`rounded border px-2 py-0.5 font-medium ${
                          doc.verificationStatus === 'VERIFIED'
                            ? 'border-emerald-300 bg-emerald-50 text-emerald-800'
                            : doc.verificationStatus === 'REJECTED'
                              ? 'border-rose-300 bg-rose-50 text-rose-800'
                              : 'border-slate-200 bg-slate-100 text-slate-700'
                        }`}
                      >
                        {t(`documentTypes.${doc.docType}`, { defaultValue: doc.docType })}:{' '}
                        {translateStatus(doc.verificationStatus)}
                      </span>
                    ))}
                  </div>
                )}
              </div>
            </div>
              ))}
            </div>
          )}
        </div>
      )}

      {activeSection === 'receipts' && (
        <div
          id="bidder-workspace-panel"
          role="tabpanel"
          aria-labelledby="bidder-tab-receipts"
          className="space-y-2 rounded-xl border border-slate-200 bg-slate-50 p-3 text-xs"
        >
          <div className="font-bold text-slate-800">{t('bidderOps.ledgerTitle')}</div>
          {payments.length === 0 ? (
            <p className="rounded-lg border border-dashed border-slate-300 bg-slate-50 p-3 text-slate-600">
              {t('bidderOps.noReceipts')}
            </p>
          ) : (
            <div className="space-y-1">
              {payments.map((p) => {
                const isRefund = p.paymentPurpose === 'EMD_REFUND' || p.paymentStatus === 'REFUNDED';
                return (
                  <div
                    key={p.paymentId}
                    className={`flex flex-wrap items-center justify-between gap-2 rounded border px-2.5 py-1.5 ${
                      isRefund ? 'border-emerald-300 bg-emerald-50/70' : 'border-slate-200 bg-white'
                    }`}
                  >
                    <span>
                      <span className="font-semibold">
                        {isRefund
                          ? t('paymentPurposes.EMD_REFUND')
                          : t(`paymentPurposes.${p.paymentPurpose}`, {
                              defaultValue: p.paymentPurpose,
                            })}
                      </span>{' '}
                      •{' '}
                      {t(`paymentGateways.${p.gatewayName}`, { defaultValue: p.gatewayName })} • ₹
                      {p.amount}
                    </span>
                    <div className="flex items-center gap-2">
                      <span
                        className={`font-mono ${
                          isRefund ? 'font-bold text-emerald-800' : 'text-slate-600'
                        }`}
                      >
                        {translateStatus(p.paymentStatus)}{' '}
                        {p.bankUtrNo ? `(${p.bankUtrNo})` : `(${p.gatewayTxnId})`}
                      </span>
                      {(p.paymentStatus === 'SUCCESS' || p.paymentStatus === 'REFUNDED') && (
                        <button
                          type="button"
                          onClick={() => handleDownloadReceipt(p.paymentId)}
                          className={`rounded border px-2 py-0.5 font-semibold text-white ${
                            isRefund
                              ? 'border-emerald-700 bg-emerald-700 hover:bg-emerald-600'
                              : 'border-nmc-navy bg-nmc-navy hover:bg-slate-800'
                          }`}
                        >
                          {isRefund ? t('bidderOps.refundReceiptPdf') : t('bidderOps.receiptPdf')}
                        </button>
                      )}
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </div>
      )}

      {pendingSandbox && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/60 p-4">
          <div className="w-full max-w-md rounded-2xl border border-slate-200 bg-white p-6 shadow-xl">
            <div className="flex items-center justify-between border-b border-slate-200 pb-3">
              <div>
                <span className="rounded bg-amber-100 px-2 py-0.5 text-[10px] font-bold uppercase text-amber-800">
                  {t(`checkoutModes.${pendingSandbox.checkoutMode}`, {
                    defaultValue: pendingSandbox.checkoutMode,
                  })}
                </span>
                <h3 className="mt-1 text-base font-bold text-nmc-navy">
                  {t(`paymentGateways.${pendingSandbox.gatewayName}`, {
                    defaultValue: pendingSandbox.gatewayName,
                  })}{' '}
                  {t('bidderOps.sandboxCheckout')}
                </h3>
              </div>
              <button
                type="button"
                onClick={() => setPendingSandbox(null)}
                className="text-xs font-semibold text-slate-500 hover:text-slate-900"
              >
                {t('ui.close')}
              </button>
            </div>

            <div className="mt-4 space-y-2 rounded-xl bg-slate-50 p-3 text-xs text-slate-700">
              <div className="flex justify-between">
                <span>{t('bidderOps.purpose')}:</span>
                <strong>
                  {t(`paymentPurposes.${pendingSandbox.purpose}`, {
                    defaultValue: pendingSandbox.purpose,
                  })}
                </strong>
              </div>
              <div className="flex justify-between">
                <span>{t('bidderOps.orderId')}:</span>
                <span className="font-mono">{pendingSandbox.orderId}</span>
              </div>
              <div className="flex justify-between">
                <span>{t('bidderOps.targetAccount')}:</span>
                <span className="font-mono">{pendingSandbox.splitLedgerTarget}</span>
              </div>
              <div className="flex justify-between border-t border-slate-200 pt-2 text-sm">
                <span className="font-semibold">{t('bidderOps.payableAmount')}:</span>
                <strong className="text-nmc-navy">₹{pendingSandbox.amount}</strong>
              </div>
            </div>

            <div className="mt-4">
              <p className="mb-1.5 text-xs font-semibold text-slate-600">
                {t('bidderOps.selectSandboxMethod')}
              </p>
              <div className="grid grid-cols-3 gap-2 text-xs">
                {(['UPI', 'CARD', 'NETBANKING'] as const).map((m) => (
                  <button
                    key={m}
                    type="button"
                    onClick={() => setSandboxMethod(m)}
                    className={`rounded-lg border px-2 py-2 font-semibold ${
                      sandboxMethod === m
                        ? 'border-nmc-navy bg-nmc-navy text-white'
                        : 'border-slate-300 bg-white text-slate-700'
                    }`}
                  >
                    {t(`paymentGateways.${m}`, { defaultValue: m })}
                  </button>
                ))}
              </div>
            </div>

            <div className="mt-5 flex flex-col gap-2">
              <button
                type="button"
                disabled={sandboxBusy}
                onClick={() => handleConfirmSandbox('SUCCESS')}
                className="w-full rounded-xl bg-emerald-700 px-4 py-2.5 text-xs font-bold text-white hover:bg-emerald-600 disabled:opacity-50"
              >
                {sandboxBusy
                  ? t('ui.processing')
                  : t('bidderOps.authorizePayment', {
                      amount: `₹${pendingSandbox.amount}`,
                      method: sandboxMethod,
                    })}
              </button>
              <button
                type="button"
                disabled={sandboxBusy}
                onClick={() => handleConfirmSandbox('FAILED')}
                className="w-full rounded-xl border border-rose-300 bg-rose-50 px-4 py-2 text-xs font-semibold text-rose-700 hover:bg-rose-100 disabled:opacity-50"
              >
                {t('bidderOps.simulateFailedPayment')}
              </button>
            </div>
          </div>
        </div>
      )}

      {activeSection === 'allotments' && (
        <div
          id="bidder-workspace-panel"
          role="tabpanel"
          aria-labelledby="bidder-tab-allotments"
          className="space-y-2 rounded-xl border border-emerald-200 bg-emerald-50/70 p-3 text-xs"
        >
          {allotments.length === 0 ? (
            <p className="rounded-lg border border-dashed border-emerald-300 bg-white p-3 text-slate-600">
              {t('bidderOps.noAllotments')}
            </p>
          ) : (
            allotments.map((al) => {
              const matchingApp = applications.find((a) => a.auctionId === al.auctionId);
              return (
                <div
                  key={al.allotmentId}
                  className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-emerald-200 bg-white p-2.5"
                >
                  <div>
                    <div className="font-bold text-slate-900">
                      {al.allotmentLetterNo} • {al.complexName} {t('ui.shop')} {al.shopNo}
                    </div>
                    <div className="text-slate-600">
                      {t('bidderOps.balanceSummary', {
                        bid: `₹${al.winningBidAmount}`,
                        balance: `₹${al.balancePayable}`,
                        status: translateStatus(al.allotmentStatus),
                      })}
                    </div>
                  </div>
                  <div className="flex flex-wrap gap-2">
                    {al.hasPdf && (
                      <button
                        type="button"
                        onClick={async () => {
                          const res = await fetch(`/api/v1/allotments/${al.allotmentId}/pdf`, {
                            headers: { Authorization: `Bearer ${accessToken}` },
                          });
                          if (!res.ok) return;
                          const blob = await res.blob();
                          const url = URL.createObjectURL(blob);
                          const a = document.createElement('a');
                          a.href = url;
                          a.download = `Allotment-${al.allotmentId}.pdf`;
                          a.click();
                          URL.revokeObjectURL(url);
                        }}
                        className="rounded bg-nmc-navy px-2.5 py-1 font-semibold text-white hover:bg-slate-800"
                      >
                        {t('bidderOps.downloadAllotmentPdf')}
                      </button>
                    )}
                    {al.allotmentStatus === 'PAYMENT_PENDING' && matchingApp && (
                      <button
                        type="button"
                        onClick={() => handlePay(matchingApp.applicationId, 'H1_BALANCE_PAYMENT')}
                        className="rounded bg-emerald-700 px-2.5 py-1 font-semibold text-white hover:bg-emerald-600"
                      >
                        {t('bidderOps.payBalance', { amount: `₹${al.balancePayable}` })}
                      </button>
                    )}
                  </div>
                </div>
              );
            })
          )}
        </div>
      )}
    </div>
  );
}
