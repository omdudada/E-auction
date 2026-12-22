import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { Navigate } from 'react-router-dom';
import { CheckCircle2, ShieldAlert, ShieldCheck } from 'lucide-react';
import { Division } from '../components/PortalLayout';
import { StaffOperationsPanel } from '../components/StaffOperationsPanel';
import { useAuth } from '../context/AuthContext';

interface StaffDashboardPageProps {
  divisions: Division[];
  onDataChanged: () => void;
}

interface AuditVerifyResult {
  valid: boolean;
  totalLogs: number;
  latestHash?: string;
}

interface AuditLogEntry {
  log_id: string;
  actor_type: string;
  action_name: string;
  curr_row_hash: string;
}

export function StaffDashboardPage({ divisions, onDataChanged }: StaffDashboardPageProps) {
  const { t } = useTranslation();
  const { session, ready } = useAuth();
  const [verifyResult, setVerifyResult] = useState<AuditVerifyResult | null>(null);
  const [logs, setLogs] = useState<AuditLogEntry[]>([]);
  const [auditError, setAuditError] = useState<string | null>(null);

  if (!ready) return null;
  if (!session) return <Navigate to="/login" replace />;
  if (session.actorType !== 'STAFF') return <Navigate to="/bidder/dashboard" replace />;

  const permissions = (session.profile.permissions as Record<string, string[]> | undefined) ?? {};
  const getDivisionLabel = (name: string) => {
    const division = divisions.find((item) => item.division_name === name);
    return division ? t(`divisions.${division.division_code}`, { defaultValue: name }) : name;
  };
  const canReadAudit = (permissions.audit_logs ?? []).includes('read');

  const handleVerifyAudit = async () => {
    setAuditError(null);
    try {
      const [verifyRes, logsRes] = await Promise.all([
        fetch('/api/v1/audit/verify', {
          headers: { Authorization: `Bearer ${session.accessToken}` },
        }),
        fetch('/api/v1/audit/logs?limit=8', {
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
  };

  return (
    <div className="mx-auto max-w-6xl space-y-6 px-4 py-8">
      <div className="hc-surface rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
        <div className="flex flex-wrap items-center justify-between gap-4 border-b border-slate-200 pb-4">
          <div>
            <span className="text-xs font-semibold uppercase tracking-wider text-slate-500">
              {t('dashboard.welcome')} ({t('dashboard.staffActor')})
            </span>
            <h1 className="text-2xl font-bold text-nmc-navy">
              {String(session.profile.name ?? '')}
            </h1>
            <p className="text-sm text-slate-600">
              {t(`staffRoles.${String(session.profile.roleName ?? '')}`, {
                defaultValue: String(session.profile.roleName ?? ''),
              })}{' '}
              • {getDivisionLabel(String(session.profile.divisionName ?? t('dashboard.headquarters')))}
            </p>
          </div>
          <div className="rounded-xl border border-nmc-navy/20 bg-nmc-navy/5 px-4 py-2 text-xs font-bold text-nmc-navy">
            {t(`staffRoles.${String(session.profile.roleName ?? '')}`, {
              defaultValue: String(session.profile.roleName ?? ''),
            })}
          </div>
        </div>

        <div className="mt-4">
          <h2 className="mb-2 text-xs font-bold uppercase tracking-wider text-slate-500">
            {t('dashboard.rbacTitle')}
          </h2>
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
      </div>

      <div className="hc-surface rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
        <StaffOperationsPanel
          accessToken={session.accessToken}
          permissions={permissions}
          divisions={divisions}
          onDataChanged={onDataChanged}
        />

        {canReadAudit && (
          <div className="mt-6 rounded-xl border border-slate-200 bg-slate-50 p-4">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <h3 className="flex items-center gap-2 text-sm font-bold text-slate-900">
                <ShieldCheck className="h-4 w-4 text-emerald-600" />
                {t('dashboard.auditTitle')}
              </h3>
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
                  {verifyResult.totalLogs} {t('ui.rows')})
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
        )}
      </div>
    </div>
  );
}
