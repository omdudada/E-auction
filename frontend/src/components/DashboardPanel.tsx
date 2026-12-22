import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { CheckCircle2, LogOut, ShieldAlert, ShieldCheck } from 'lucide-react';
import { AuthSession } from './AuthPanel';
import { BidderWorkspacePanel } from './BidderWorkspacePanel';
import { StaffOperationsPanel } from './StaffOperationsPanel';
import { useAuth } from '../context/AuthContext';

interface Division {
  division_id: string;
  division_code: string;
  division_name: string;
}

interface DashboardPanelProps {
  session: AuthSession;
  divisions: Division[];
  refreshSignal: number;
  onDataChanged: () => void;
  onLogout: () => void;
}

interface AuditVerifyResult {
  valid: boolean;
  totalLogs: number;
  latestHash?: string;
  brokenAtLogId?: number;
  reason?: string;
}

interface AuditLogEntry {
  log_id: string;
  actor_type: string;
  action_name: string;
  entity_name: string;
  curr_row_hash: string;
  created_at: string;
}

export function DashboardPanel({
  session,
  divisions,
  refreshSignal,
  onDataChanged,
  onLogout,
}: DashboardPanelProps) {
  const { t } = useTranslation();
  const { setSession } = useAuth();
  const [verifyResult, setVerifyResult] = useState<AuditVerifyResult | null>(null);
  const [logs, setLogs] = useState<AuditLogEntry[]>([]);
  const [auditError, setAuditError] = useState<string | null>(null);

  const permissions = (session.profile.permissions as Record<string, string[]> | undefined) ?? {};
  const citizenKycVerified = session.profile.kycStatus === 'VERIFIED';
  const getDivisionLabel = (name: string) => {
    const division = divisions.find((item) => item.division_name === name);
    return division ? t(`divisions.${division.division_code}`, { defaultValue: name }) : name;
  };
  const canReadAudit =
    session.actorType === 'STAFF' && (permissions.audit_logs ?? []).includes('read');

  const auditPanel = canReadAudit ? (
    <div className="rounded-xl border border-slate-200 bg-slate-50 p-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h4 className="flex items-center gap-2 text-sm font-semibold text-slate-900">
          <ShieldCheck className="h-4 w-4 text-emerald-600" />
          {t('dashboard.auditTitle')}
        </h4>
        <button
          type="button"
          onClick={handleVerifyAudit}
          className="rounded-lg bg-emerald-700 px-3 py-1.5 text-xs font-semibold text-white hover:bg-emerald-600"
        >
          {t('dashboard.verifyChainBtn')}
        </button>
      </div>
      {auditError && <p className="mt-2 text-xs text-rose-700">{auditError}</p>}
      {verifyResult && (
        <div className="mt-3 space-y-2">
          <div
            className={`flex items-center gap-2 rounded-lg px-3 py-2 text-xs font-semibold ${
              verifyResult.valid
                ? 'bg-emerald-100 text-emerald-800'
                : 'bg-rose-100 text-rose-800'
            }`}
          >
            {verifyResult.valid ? (
              <CheckCircle2 className="h-4 w-4" />
            ) : (
              <ShieldAlert className="h-4 w-4" />
            )}
            {verifyResult.valid ? t('dashboard.chainValid') : t('dashboard.chainBroken')} (
            {verifyResult.totalLogs} rows)
          </div>
          {logs.length > 0 && (
            <div className="overflow-x-auto rounded-lg border border-slate-200 bg-white">
              <table className="w-full text-left text-xs">
                <thead className="bg-slate-100 text-slate-600">
                  <tr>
                    <th className="px-2.5 py-1.5">{t('dashboard.auditId')}</th>
                    <th className="px-2.5 py-1.5">{t('dashboard.auditActor')}</th>
                    <th className="px-2.5 py-1.5">{t('dashboard.auditAction')}</th>
                    <th className="px-2.5 py-1.5">{t('ui.hash')}</th>
                  </tr>
                </thead>
                <tbody>
                  {logs.map((row) => (
                    <tr key={row.log_id} className="border-t border-slate-100">
                      <td className="px-2.5 py-1.5 font-mono">{row.log_id}</td>
                      <td className="px-2.5 py-1.5">{row.actor_type}</td>
                      <td className="px-2.5 py-1.5 font-medium">{row.action_name}</td>
                      <td className="px-2.5 py-1.5 font-mono text-slate-500">
                        {row.curr_row_hash.slice(0, 16)}...
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      )}
    </div>
  ) : null;

  async function handleVerifyAudit() {
    setAuditError(null);
    try {
      const [verifyRes, logsRes] = await Promise.all([
        fetch('/api/v1/audit/verify', {
          headers: { Authorization: `Bearer ${session.accessToken}` },
        }),
        fetch('/api/v1/audit/logs?limit=6', {
          headers: { Authorization: `Bearer ${session.accessToken}` },
        }),
      ]);
      const vData = await verifyRes.json();
      const lData = await logsRes.json();
      if (!verifyRes.ok) throw new Error(vData.message || t('errors.verificationDenied'));
      setVerifyResult(vData);
      setLogs(lData.logs ?? []);
    } catch (err) {
      setAuditError((err as Error).message);
    }
  }

  return (
    <div className="hc-surface space-y-5 rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
      <div className="flex flex-wrap items-center justify-between gap-4 border-b border-slate-200 pb-4">
        <div>
          <span className="text-xs font-semibold uppercase tracking-wider text-slate-500">
            {t('dashboard.welcome')} (
            {session.actorType === 'STAFF' ? t('dashboard.staffActor') : t('dashboard.citizenActor')})
          </span>
          <h3 className="text-xl font-bold text-nmc-navy">
            {String(session.profile.name ?? '')}
          </h3>
          <p className="text-sm text-slate-600">
            {session.actorType === 'STAFF'
              ? `${t(`staffRoles.${String(session.profile.roleName ?? '')}`, {
                  defaultValue: String(session.profile.roleName ?? ''),
                })} • ${getDivisionLabel(
                  String(session.profile.divisionName ?? t('dashboard.headquarters')),
                )}`
              : `${String(session.profile.email ?? '')} • ${String(session.profile.mobile ?? '')}`}
          </p>
        </div>
        <button
          type="button"
          onClick={onLogout}
          className="flex items-center gap-1.5 rounded-lg border border-slate-300 px-3 py-2 text-xs font-semibold text-slate-700 hover:bg-slate-100"
        >
          <LogOut className="h-4 w-4" />
          {t('auth.logout')}
        </button>
      </div>

      {session.actorType === 'CITIZEN' ? (
        <div className="space-y-4">
          <div className="grid gap-3 sm:grid-cols-3">
            <div className="rounded-xl border border-slate-200 bg-slate-50 p-3.5">
              <div className="text-xs text-slate-500">{t('dashboard.kycStatus')}</div>
              <div
                className={`mt-1 flex items-center gap-1.5 font-semibold ${
                  citizenKycVerified ? 'text-emerald-700' : 'text-amber-700'
                }`}
              >
                {citizenKycVerified ? (
                  <CheckCircle2 className="h-4 w-4" />
                ) : (
                  <ShieldCheck className="h-4 w-4" />
                )}
                {citizenKycVerified ? t('dashboard.kycVerified') : t('dashboard.kycPending')}
              </div>
            </div>
            <div className="rounded-xl border border-slate-200 bg-slate-50 p-3.5">
              <div className="text-xs text-slate-500">{t('dashboard.panLabel')}</div>
              <div className="mt-1 font-mono font-semibold text-slate-900">
                {String(session.profile.panMasked ?? '—')}
              </div>
            </div>
            <div className="rounded-xl border border-slate-200 bg-slate-50 p-3.5">
              <div className="text-xs text-slate-500">{t('dashboard.bankLabel')}</div>
              <div className="mt-1 font-mono font-semibold text-slate-900">
                {String(session.profile.accountMasked ?? t('ui.notAdded'))}
              </div>
            </div>
          </div>
          <BidderWorkspacePanel
            accessToken={session.accessToken}
            refreshSignal={refreshSignal}
            onProfileUpdated={(profile) =>
              setSession({
                accessToken: session.accessToken,
                actorType: 'CITIZEN',
                profile,
              })
            }
          />
        </div>
      ) : (
        <div className="space-y-4">
          <div>
            <h4 className="mb-2 text-sm font-semibold text-slate-800">{t('dashboard.rbacTitle')}</h4>
            <div className="flex flex-wrap gap-2">
              {Object.entries(permissions).map(([resource, actions]) => (
                <div
                  key={resource}
                  className="rounded-lg border border-slate-200 bg-slate-50 px-3 py-1.5 text-xs"
                >
                  <span className="font-semibold text-nmc-navy">
                    {t(`permissions.resources.${resource}`, { defaultValue: resource })}:
                  </span>{' '}
                  <span className="text-slate-600">
                    {actions
                      .map((action) =>
                        t(`permissions.actions.${action}`, { defaultValue: action }),
                      )
                      .join(', ')}
                  </span>
                </div>
              ))}
            </div>
          </div>

          <StaffOperationsPanel
            accessToken={session.accessToken}
            permissions={permissions}
            divisions={divisions}
            onDataChanged={onDataChanged}
            auditContent={auditPanel}
          />
        </div>
      )}
    </div>
  );
}

