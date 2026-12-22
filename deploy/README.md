# NMC E-Auction Production Hardening & Deployment Checklist

## 1. Build Artifacts
```bash
cd backend && mvn package -DskipTests
cd ../frontend && npm run build
```

## 2. NPL Atomic Time Sync (Chrony NTP)
Configure `/etc/chrony/chrony.conf` on the MeitY / NIC / NMC host to sync with National Physical Laboratory (NPL) / NIC NTP servers:
```
server samay1.nic.in iburst
server samay2.nic.in iburst
makestep 1.0 3
```
Verify sync: `chronyc tracking`.

## 3. Daily Encrypted PostgreSQL Backups
Schedule via cron (`0 2 * * *`):
```bash
pg_dump -U postgres -Fc nmc_eauction > /var/backups/nmc_eauction_$(date +%F).dump
```

## 4. STQC / CERT-In Pre-Go-Live Checklist
- Set `NODE_ENV=production` so `devOtp` is suppressed from API responses.
- Enable `DSC_REQUIRE_CCA_CHAIN=true` and `DSC_CHECK_REVOCATION=true` with official CCA root certificates mounted.
- Configure `SMS_PROVIDER` (NIC / MSG91 DLT) and live Payment Gateway keys (SBI ePay / Razorpay).
- Mount SSL certificates in `deploy/certs/` (`fullchain.pem`, `privkey.pem`) and enable ModSecurity OWASP CRS in `deploy/nginx/nmc-eauction.conf`.
