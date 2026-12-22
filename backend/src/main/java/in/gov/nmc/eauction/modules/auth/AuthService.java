package in.gov.nmc.eauction.modules.auth;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.nmc.eauction.common.audit.AuditService;
import in.gov.nmc.eauction.common.crypto.CryptoService;
import in.gov.nmc.eauction.common.notifications.SmsGatewayService;
import in.gov.nmc.eauction.common.security.AuthPrincipal;
import in.gov.nmc.eauction.common.security.JwtService;
import in.gov.nmc.eauction.modules.auth.AuthDtos.CitizenLoginRequest;
import in.gov.nmc.eauction.modules.auth.AuthDtos.CitizenRegisterRequest;
import in.gov.nmc.eauction.modules.auth.AuthDtos.ForgotPasswordRequest;
import in.gov.nmc.eauction.modules.auth.AuthDtos.ResetPasswordRequest;
import in.gov.nmc.eauction.modules.auth.AuthDtos.StaffLoginRequest;
import in.gov.nmc.eauction.modules.auth.AuthDtos.VerifyOtpRequest;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AuthService {
    private final JdbcTemplate jdbc;
    private final CryptoService crypto;
    private final JwtService jwt;
    private final AuditService audit;
    private final SmsGatewayService sms;
    private final ObjectMapper objectMapper;
    private final String appEnv;
    private final SecureRandom secureRandom = new SecureRandom();

    public AuthService(
            JdbcTemplate jdbc,
            CryptoService crypto,
            JwtService jwt,
            AuditService audit,
            SmsGatewayService sms,
            ObjectMapper objectMapper,
            @Value("${app.env:development}") String appEnv) {
        this.jdbc = jdbc;
        this.crypto = crypto;
        this.jwt = jwt;
        this.audit = audit;
        this.sms = sms;
        this.objectMapper = objectMapper;
        this.appEnv = appEnv;
    }

    @Transactional
    public Map<String, Object> staffLogin(StaffLoginRequest dto, String ipAddress) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                """
                SELECT u.user_id, u.user_name, u.password, u.mobile, u.is_active
                FROM ea_users u
                WHERE LOWER(u.email) = LOWER(?) AND u.mobile = ? AND u.deleted_at IS NULL
                """,
                dto.email().trim(), dto.mobile().trim());

        if (rows.isEmpty() || !Boolean.TRUE.equals(rows.get(0).get("is_active"))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials or inactive account");
        }

        Map<String, Object> staff = rows.get(0);
        String userName = (String) staff.get("user_name");
        if (dto.userName() != null && !dto.userName().isBlank() && !userName.equalsIgnoreCase(dto.userName().trim())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials or inactive account");
        }

        Long userId = ((Number) staff.get("user_id")).longValue();
        String hash = (String) staff.get("password");

        if (!crypto.verifyPassword(hash, dto.password())) {
            audit.log("STAFF", userId, "STAFF_LOGIN_FAILED", "ea_users", userId, null, null, ipAddress);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials or inactive account");
        }

        return issueLoginOtp("staff", userId, (String) staff.get("mobile"), "STAFF");
    }

    @Transactional
    public Map<String, Object> citizenRegister(CitizenRegisterRequest dto, String ipAddress) {
        List<Long> existing = jdbc.queryForList(
                """
                SELECT citizen_id FROM ea_citizens
                WHERE deleted_at IS NULL AND (mobile = ? OR LOWER(email) = LOWER(?) OR UPPER(pan_no) = UPPER(?))
                """,
                Long.class,
                dto.mobile().trim(),
                dto.email().trim(),
                dto.panNo().trim());

        if (!existing.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Citizen with this mobile, email, or PAN is already registered");
        }

        String passwordHash = crypto.hashPassword(dto.password());
        String encryptedAccount = (dto.accountNo() != null && !dto.accountNo().isBlank())
                ? crypto.encryptField(dto.accountNo().trim())
                : null;
        String category = (dto.reservationCategory() != null && !dto.reservationCategory().isBlank())
                ? dto.reservationCategory()
                : "OPEN";

        Long citizenId = jdbc.queryForObject(
                """
                INSERT INTO ea_citizens (
                    name, firm_name, mobile, email, password, address, pan_no, aadhaar_masked,
                    gst_no, reservation_category, bank_name, ifsc_code, account_no, ip_address
                ) VALUES (?, ?, ?, LOWER(?), ?, ?, UPPER(?), ?, UPPER(?), ?, ?, UPPER(?), ?, ?::inet)
                RETURNING citizen_id
                """,
                Long.class,
                dto.name().trim(),
                blankToNull(dto.firmName()),
                dto.mobile().trim(),
                dto.email().trim(),
                passwordHash,
                blankToNull(dto.address()),
                dto.panNo().trim(),
                blankToNull(dto.aadhaarMasked()),
                blankToNull(dto.gstNo()),
                category,
                blankToNull(dto.bankName()),
                blankToNull(dto.ifscCode()),
                encryptedAccount,
                ipAddress);

        String otpCode = String.format("%06d", secureRandom.nextInt(1_000_000));
        jdbc.update(
                "INSERT INTO ea_otps (otp, otp_for, login_id, purpose, expires_at) VALUES (?, 'citizen', ?, 'REGISTRATION', CURRENT_TIMESTAMP + INTERVAL '5 minutes')",
                otpCode, citizenId);
        sms.sendOtp(dto.mobile().trim(), otpCode, "REGISTRATION", "CITIZEN");

        audit.log(
                "CITIZEN",
                citizenId,
                "CITIZEN_REGISTERED",
                "ea_citizens",
                citizenId,
                null,
                Map.of("mobile", dto.mobile().trim(), "reservationCategory", category),
                ipAddress);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("citizenId", citizenId);
        out.put("message", "Registration saved. Verify the 6-digit OTP sent to your mobile.");
        if (!"production".equalsIgnoreCase(appEnv)) {
            out.put("devOtp", otpCode);
        }
        return out;
    }

    @Transactional
    public Map<String, Object> verifyOtp(VerifyOtpRequest dto, String ipAddress) {
        List<Long> otpIds = jdbc.queryForList(
                """
                SELECT otp_id FROM ea_otps
                WHERE otp_for = ? AND login_id = ? AND purpose = ?
                  AND otp = ? AND is_used = FALSE AND expires_at > CURRENT_TIMESTAMP
                ORDER BY created_at DESC LIMIT 1
                """,
                Long.class,
                dto.otpFor(),
                dto.loginId(),
                dto.purpose(),
                dto.otp());

        if (otpIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired OTP");
        }

        Long otpId = otpIds.get(0);
        jdbc.update("UPDATE ea_otps SET is_used = TRUE WHERE otp_id = ?", otpId);
        audit.log(
                "staff".equals(dto.otpFor()) ? "STAFF" : "CITIZEN",
                dto.loginId(),
                "OTP_VERIFIED",
                "ea_otps",
                otpId,
                null,
                Map.of("purpose", dto.purpose()),
                ipAddress);

        if ("LOGIN".equals(dto.purpose())) {
            Map<String, Object> session = "staff".equals(dto.otpFor())
                    ? completeStaffLogin(dto.loginId(), ipAddress)
                    : completeCitizenLogin(dto.loginId(), ipAddress);
            Map<String, Object> out = new LinkedHashMap<>(session);
            out.put("verified", true);
            out.put("purpose", dto.purpose());
            return out;
        }

        return Map.of("verified", true, "purpose", dto.purpose());
    }

    @Transactional
    public Map<String, Object> citizenLogin(CitizenLoginRequest dto, String ipAddress) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                """
                SELECT citizen_id, mobile, password
                FROM ea_citizens
                WHERE deleted_at IS NULL AND LOWER(email) = LOWER(?) AND mobile = ?
                """,
                dto.email().trim(), dto.mobile().trim());

        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
        }

        Map<String, Object> citizen = rows.get(0);
        if (!crypto.verifyPassword((String) citizen.get("password"), dto.password())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
        }

        Long citizenId = ((Number) citizen.get("citizen_id")).longValue();
        return issueLoginOtp("citizen", citizenId, (String) citizen.get("mobile"), "CITIZEN");
    }

    @Transactional
    public Map<String, Object> forgotPassword(ForgotPasswordRequest dto, String ipAddress) {
        String email = dto.email().trim();
        String mobile = dto.mobile().trim();
        Long loginId;
        String actorType;

        if ("staff".equals(dto.otpFor())) {
            List<Long> ids = jdbc.queryForList(
                    "SELECT user_id FROM ea_users WHERE deleted_at IS NULL AND is_active = TRUE AND LOWER(email) = LOWER(?) AND mobile = ?",
                    Long.class,
                    email, mobile);
            if (ids.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No active staff account found for this email and mobile");
            }
            loginId = ids.get(0);
            actorType = "STAFF";
        } else {
            List<Long> ids = jdbc.queryForList(
                    "SELECT citizen_id FROM ea_citizens WHERE deleted_at IS NULL AND LOWER(email) = LOWER(?) AND mobile = ?",
                    Long.class,
                    email, mobile);
            if (ids.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No bidder account found for this email and mobile");
            }
            loginId = ids.get(0);
            actorType = "CITIZEN";
        }

        String otpCode = String.format("%06d", secureRandom.nextInt(1_000_000));
        jdbc.update(
                "INSERT INTO ea_otps (otp, otp_for, login_id, purpose, expires_at) VALUES (?, ?, ?, 'PASSWORD_RESET', CURRENT_TIMESTAMP + INTERVAL '5 minutes')",
                otpCode, dto.otpFor(), loginId);
        sms.sendOtp(mobile, otpCode, "PASSWORD_RESET", actorType);

        audit.log(actorType, loginId, "PASSWORD_RESET_OTP_SENT", "ea_otps", loginId, null, Map.of("otpFor", dto.otpFor()), ipAddress);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("otpFor", dto.otpFor());
        out.put("loginId", loginId);
        out.put("maskedMobile", sms.maskMobile(mobile));
        out.put("message", "6-digit password reset OTP sent to your registered mobile number.");
        if (!"production".equalsIgnoreCase(appEnv)) {
            out.put("devOtp", otpCode);
        }
        return out;
    }

    @Transactional
    public Map<String, Object> resetPassword(ResetPasswordRequest dto, String ipAddress) {
        List<Long> otpIds = jdbc.queryForList(
                """
                SELECT otp_id FROM ea_otps
                WHERE otp_for = ? AND login_id = ? AND purpose = 'PASSWORD_RESET'
                  AND otp = ? AND is_used = FALSE AND expires_at > CURRENT_TIMESTAMP
                ORDER BY created_at DESC LIMIT 1
                """,
                Long.class,
                dto.otpFor(),
                dto.loginId(),
                dto.otp().trim());

        if (otpIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired reset OTP");
        }

        jdbc.update("UPDATE ea_otps SET is_used = TRUE WHERE otp_id = ?", otpIds.get(0));
        String newHash = crypto.hashPassword(dto.newPassword());

        if ("staff".equals(dto.otpFor())) {
            int updated = jdbc.update(
                    "UPDATE ea_users SET password = ?, updated_at = CURRENT_TIMESTAMP WHERE user_id = ? AND deleted_at IS NULL",
                    newHash, dto.loginId());
            if (updated == 0) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Staff account not found");
            }
            audit.log("STAFF", dto.loginId(), "PASSWORD_RESET_SUCCESS", "ea_users", dto.loginId(), null, null, ipAddress);
        } else {
            int updated = jdbc.update(
                    "UPDATE ea_citizens SET password = ?, updated_at = CURRENT_TIMESTAMP WHERE citizen_id = ? AND deleted_at IS NULL",
                    newHash, dto.loginId());
            if (updated == 0) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Citizen account not found");
            }
            audit.log("CITIZEN", dto.loginId(), "PASSWORD_RESET_SUCCESS", "ea_citizens", dto.loginId(), null, null, ipAddress);
        }

        return Map.of("reset", true, "message", "Password updated successfully. You can now sign in.");
    }

    private Map<String, Object> issueLoginOtp(String otpFor, Long loginId, String mobile, String actorType) {
        String otpCode = String.format("%06d", secureRandom.nextInt(1_000_000));
        jdbc.update(
                "INSERT INTO ea_otps (otp, otp_for, login_id, purpose, expires_at) VALUES (?, ?, ?, 'LOGIN', CURRENT_TIMESTAMP + INTERVAL '5 minutes')",
                otpCode, otpFor, loginId);
        sms.sendOtp(mobile, otpCode, "LOGIN", actorType);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("otpRequired", true);
        out.put("otpFor", otpFor);
        out.put("loginId", loginId);
        out.put("purpose", "LOGIN");
        out.put("maskedMobile", sms.maskMobile(mobile));
        out.put("message", "6-digit OTP sent to your registered mobile number.");
        if (!"production".equalsIgnoreCase(appEnv)) {
            out.put("devOtp", otpCode);
        }
        return out;
    }

    private Map<String, Object> completeStaffLogin(Long userId, String ipAddress) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                """
                SELECT u.user_id, u.name, u.user_name, u.division_id, u.dsc_serial_no,
                       d.division_name, u.role_id, r.role_name, r.permissions_json::text AS permissions_text,
                       u.is_active
                FROM ea_users u
                JOIN ea_roles r ON r.role_id = u.role_id
                LEFT JOIN ea_divisions d ON d.division_id = u.division_id
                WHERE u.user_id = ? AND u.deleted_at IS NULL
                """,
                userId);
        if (rows.isEmpty() || !Boolean.TRUE.equals(rows.get(0).get("is_active"))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Staff account inactive or not found");
        }

        Map<String, Object> staff = rows.get(0);
        jdbc.update(
                "UPDATE ea_users SET ip_address = ?::inet, last_login_time = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP WHERE user_id = ?",
                ipAddress, userId);

        String userName = (String) staff.get("user_name");
        String roleName = (String) staff.get("role_name");
        audit.log(
                "STAFF",
                userId,
                "STAFF_LOGIN_SUCCESS",
                "ea_users",
                userId,
                null,
                Map.of("userName", userName, "roleName", roleName),
                ipAddress);

        Map<String, List<String>> permissions = parsePermissions((String) staff.get("permissions_text"));
        Number divNum = (Number) staff.get("division_id");
        Long divisionId = divNum != null ? divNum.longValue() : null;
        Long roleId = ((Number) staff.get("role_id")).longValue();
        String name = (String) staff.get("name");

        AuthPrincipal principal = new AuthPrincipal(userId, "STAFF", name, roleId, roleName, divisionId, permissions);
        String token = jwt.generateToken(principal);

        Map<String, Object> userOut = new LinkedHashMap<>();
        userOut.put("userId", userId);
        userOut.put("name", name);
        userOut.put("userName", userName);
        userOut.put("roleName", roleName);
        userOut.put("divisionName", staff.get("division_name"));
        userOut.put("dscSerialNo", staff.get("dsc_serial_no"));
        userOut.put("permissions", permissions);

        return Map.of("accessToken", token, "user", userOut);
    }

    private Map<String, Object> completeCitizenLogin(Long citizenId, String ipAddress) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                """
                SELECT citizen_id, name, firm_name, mobile, email, pan_no, dsc_serial_no,
                       reservation_category, bank_name, ifsc_code, account_no, kyc_status
                FROM ea_citizens
                WHERE citizen_id = ? AND deleted_at IS NULL
                """,
                citizenId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Citizen account not found");
        }

        Map<String, Object> citizen = rows.get(0);
        jdbc.update(
                "UPDATE ea_citizens SET ip_address = ?::inet, last_login_time = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP WHERE citizen_id = ?",
                ipAddress, citizenId);

        audit.log("CITIZEN", citizenId, "CITIZEN_LOGIN_SUCCESS", "ea_citizens", citizenId, null, null, ipAddress);

        String name = (String) citizen.get("name");
        String token = jwt.generateToken(new AuthPrincipal(citizenId, "CITIZEN", name, null, null, null, null));

        return Map.of("accessToken", token, "citizen", buildCitizenView(citizen));
    }

    public Map<String, Object> getProfile(AuthPrincipal auth) {
        if ("STAFF".equals(auth.actorType())) {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    """
                    SELECT u.user_id, u.name, u.user_name, u.division_id, u.dsc_serial_no, d.division_name,
                           u.role_id, r.role_name, r.permissions_json::text AS permissions_text
                    FROM ea_users u
                    JOIN ea_roles r ON r.role_id = u.role_id
                    LEFT JOIN ea_divisions d ON d.division_id = u.division_id
                    WHERE u.user_id = ? AND u.deleted_at IS NULL
                    """,
                    auth.sub());
            if (rows.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Staff account not found");
            }
            Map<String, Object> staff = rows.get(0);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("actorType", "STAFF");
            out.put("userId", ((Number) staff.get("user_id")).longValue());
            out.put("name", staff.get("name"));
            out.put("userName", staff.get("user_name"));
            out.put("roleName", staff.get("role_name"));
            out.put("divisionName", staff.get("division_name"));
            out.put("dscSerialNo", staff.get("dsc_serial_no"));
            out.put("permissions", parsePermissions((String) staff.get("permissions_text")));
            return out;
        }

        List<Map<String, Object>> rows = jdbc.queryForList(
                """
                SELECT citizen_id, name, firm_name, mobile, email, pan_no, dsc_serial_no,
                       reservation_category, bank_name, ifsc_code, account_no, kyc_status
                FROM ea_citizens WHERE citizen_id = ? AND deleted_at IS NULL
                """,
                auth.sub());
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Citizen account not found");
        }
        Map<String, Object> out = buildCitizenView(rows.get(0));
        out.put("actorType", "CITIZEN");
        return out;
    }

    private Map<String, Object> buildCitizenView(Map<String, Object> citizen) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("citizenId", ((Number) citizen.get("citizen_id")).longValue());
        out.put("name", citizen.get("name"));
        out.put("firmName", citizen.get("firm_name"));
        out.put("mobile", citizen.get("mobile"));
        out.put("email", citizen.get("email"));
        out.put("panMasked", maskPan((String) citizen.get("pan_no")));
        out.put("dscSerialNo", citizen.get("dsc_serial_no"));
        out.put("reservationCategory", citizen.get("reservation_category"));
        out.put("bankName", citizen.get("bank_name"));
        out.put("ifscCode", citizen.get("ifsc_code"));
        out.put("accountMasked", maskAccount((String) citizen.get("account_no")));
        out.put("kycStatus", citizen.get("kyc_status"));
        return out;
    }

    private Map<String, List<String>> parsePermissions(String jsonText) {
        try {
            return objectMapper.readValue(jsonText, new TypeReference<>() {});
        } catch (Exception ex) {
            return Map.of();
        }
    }

    private String maskPan(String pan) {
        if (pan == null || pan.length() != 10) return "**********";
        return pan.substring(0, 2) + "****" + pan.substring(6);
    }

    private String maskAccount(String encrypted) {
        if (encrypted == null || encrypted.isBlank()) return null;
        try {
            String plain = crypto.decryptField(encrypted);
            if (plain.length() <= 4) return "****";
            return "*".repeat(plain.length() - 4) + plain.substring(plain.length() - 4);
        } catch (Exception ex) {
            return "****";
        }
    }

    private String blankToNull(String val) {
        return (val == null || val.isBlank()) ? null : val.trim();
    }
}

