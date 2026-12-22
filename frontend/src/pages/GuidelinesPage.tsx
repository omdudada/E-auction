import { useTranslation } from 'react-i18next';
import { FileCheck2, Gavel, PhoneCall, ShieldCheck } from 'lucide-react';

export function GuidelinesPage() {
  const { t } = useTranslation();

  return (
    <div className="mx-auto max-w-5xl space-y-6 px-4 py-8">
      <div className="hc-surface rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
        <h1 className="text-2xl font-bold text-nmc-navy">{t('guidelinesPage.title')}</h1>
        <p className="mt-1 text-sm text-slate-600">{t('guidelinesPage.subtitle')}</p>
      </div>

      <div className="grid gap-5 md:grid-cols-2">
        <section className="hc-surface rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
          <h2 className="flex items-center gap-2 text-base font-bold text-nmc-navy">
            <FileCheck2 className="h-5 w-5 text-amber-600" />
            {t('guidelinesPage.kycTitle')}
          </h2>
          <ul className="mt-3 list-disc space-y-2 pl-5 text-xs leading-relaxed text-slate-700">
            <li>{t('guidelinesPage.kycPan')}</li>
            <li>{t('guidelinesPage.kycAadhaar')}</li>
            <li>{t('guidelinesPage.kycGstin')}</li>
            <li>{t('guidelinesPage.kycReservation')}</li>
            <li>{t('guidelinesPage.kycBank')}</li>
            <li>{t('guidelinesPage.kycSolvency')}</li>
          </ul>
        </section>

        <section className="hc-surface rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
          <h2 className="flex items-center gap-2 text-base font-bold text-nmc-navy">
            <ShieldCheck className="h-5 w-5 text-emerald-600" />
            {t('guidelinesPage.dscTitle')}
          </h2>
          <ul className="mt-3 list-disc space-y-2 pl-5 text-xs leading-relaxed text-slate-700">
            <li>{t('guidelinesPage.dscToken')}</li>
            <li>{t('guidelinesPage.dscBridge')}</li>
            <li>{t('guidelinesPage.dscHash')}</li>
            <li>{t('guidelinesPage.dscAudit')}</li>
          </ul>
        </section>

        <section className="hc-surface rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
          <h2 className="flex items-center gap-2 text-base font-bold text-nmc-navy">
            <Gavel className="h-5 w-5 text-amber-600" />
            {t('guidelinesPage.biddingRulesTitle')}
          </h2>
          <ul className="mt-3 list-disc space-y-2 pl-5 text-xs leading-relaxed text-slate-700">
            <li>{t('guidelinesPage.biddingEligibility')}</li>
            <li>{t('guidelinesPage.biddingMasking')}</li>
            <li>{t('guidelinesPage.biddingExtension')}</li>
            <li>{t('guidelinesPage.biddingRefund')}</li>
          </ul>
        </section>

        <section className="hc-surface rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
          <h2 className="flex items-center gap-2 text-base font-bold text-nmc-navy">
            <PhoneCall className="h-5 w-5 text-nmc-navy" />
            {t('guidelinesPage.helpdeskTitle')}
          </h2>
          <div className="mt-3 space-y-2 text-xs leading-relaxed text-slate-700">
            <p>
              <strong>{t('guidelinesPage.departmentLabel')}</strong>{' '}
              {t('guidelinesPage.departmentAddress')}
            </p>
            <p>
              <strong>{t('guidelinesPage.supportHoursLabel')}</strong>{' '}
              {t('guidelinesPage.supportHours')}
            </p>
            <p>
              <strong>{t('guidelinesPage.emailLabel')}</strong> estate.eauction@nmc.gov.in
            </p>
          </div>
        </section>
      </div>
    </div>
  );
}
