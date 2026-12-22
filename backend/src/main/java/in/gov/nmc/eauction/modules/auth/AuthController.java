package in.gov.nmc.eauction.modules.auth;

import in.gov.nmc.eauction.common.security.AuthPrincipal;
import in.gov.nmc.eauction.modules.auth.AuthDtos.CitizenLoginRequest;
import in.gov.nmc.eauction.modules.auth.AuthDtos.CitizenRegisterRequest;
import in.gov.nmc.eauction.modules.auth.AuthDtos.ForgotPasswordRequest;
import in.gov.nmc.eauction.modules.auth.AuthDtos.ResetPasswordRequest;
import in.gov.nmc.eauction.modules.auth.AuthDtos.StaffLoginRequest;
import in.gov.nmc.eauction.modules.auth.AuthDtos.VerifyOtpRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/staff/login")
    public Map<String, Object> staffLogin(
            @Valid @RequestBody StaffLoginRequest dto,
            HttpServletRequest req) {
        return authService.staffLogin(dto, extractIp(req));
    }

    @PostMapping("/citizen/register")
    public Map<String, Object> citizenRegister(
            @Valid @RequestBody CitizenRegisterRequest dto,
            HttpServletRequest req) {
        return authService.citizenRegister(dto, extractIp(req));
    }

    @PostMapping("/citizen/login")
    public Map<String, Object> citizenLogin(
            @Valid @RequestBody CitizenLoginRequest dto,
            HttpServletRequest req) {
        return authService.citizenLogin(dto, extractIp(req));
    }

    @PostMapping("/otp/verify")
    public Map<String, Object> verifyOtp(
            @Valid @RequestBody VerifyOtpRequest dto,
            HttpServletRequest req) {
        return authService.verifyOtp(dto, extractIp(req));
    }

    @PostMapping("/password/forgot")
    public Map<String, Object> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequest dto,
            HttpServletRequest req) {
        return authService.forgotPassword(dto, extractIp(req));
    }

    @PostMapping("/password/reset")
    public Map<String, Object> resetPassword(
            @Valid @RequestBody ResetPasswordRequest dto,
            HttpServletRequest req) {
        return authService.resetPassword(dto, extractIp(req));
    }

    @GetMapping("/me")
    public Map<String, Object> me(@AuthenticationPrincipal AuthPrincipal principal) {
        return authService.getProfile(principal);
    }

    private String extractIp(HttpServletRequest req) {
        String fwd = req.getHeader("X-Forwarded-For");
        if (fwd != null && !fwd.isBlank()) {
            return fwd.split(",")[0].trim();
        }
        return req.getRemoteAddr() != null ? req.getRemoteAddr() : "127.0.0.1";
    }
}

