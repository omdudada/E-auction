package in.gov.nmc.eauction.modules.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class AuthDtos {
    private AuthDtos() {}

    public record StaffLoginRequest(
            @NotBlank @Size(max = 100) @Pattern(regexp = "^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$", message = "Invalid email address") String email,
            @NotBlank @Pattern(regexp = "^[6-9]\\d{9}$", message = "Mobile must be a valid 10-digit Indian number") String mobile,
            @NotBlank @Size(min = 6, max = 100) String password,
            @Size(max = 30) String userName
    ) {}

    public record CitizenRegisterRequest(
            @NotBlank @Size(min = 2, max = 100) String name,
            @Size(max = 150) String firmName,
            @NotBlank @Pattern(regexp = "^[6-9]\\d{9}$", message = "Mobile must be a valid 10-digit Indian number") String mobile,
            @NotBlank @Size(max = 100) @Pattern(regexp = "^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$", message = "Invalid email address") String email,
            @NotBlank @Size(min = 8, max = 100) String password,
            @Size(max = 500) String address,
            @NotBlank @Pattern(regexp = "^[A-Za-z]{5}[0-9]{4}[A-Za-z]$", message = "PAN must match format ABCDE1234F") String panNo,
            @Size(max = 16) String aadhaarMasked,
            @Size(max = 20) String gstNo,
            @Pattern(regexp = "^(OPEN|SC|ST|OBC|VJNT|EWS|PWD|WOMEN)$") String reservationCategory,
            @Size(max = 100) String bankName,
            @Pattern(regexp = "^$|^[A-Za-z]{4}0[A-Za-z0-9]{6}$", message = "Invalid IFSC code format") String ifscCode,
            @Size(max = 30) String accountNo
    ) {}

    public record CitizenLoginRequest(
            @NotBlank @Size(max = 100) @Pattern(regexp = "^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$", message = "Invalid email address") String email,
            @NotBlank @Pattern(regexp = "^[6-9]\\d{9}$", message = "Mobile must be a valid 10-digit Indian number") String mobile,
            @NotBlank @Size(min = 6, max = 100) String password
    ) {}

    public record VerifyOtpRequest(
            @NotBlank @Pattern(regexp = "^(staff|citizen)$") String otpFor,
            @NotNull Long loginId,
            @NotBlank @Pattern(regexp = "^(LOGIN|REGISTRATION|BID_CONFIRM|PASSWORD_RESET)$") String purpose,
            @NotBlank @Size(min = 6, max = 6) String otp
    ) {}

    public record ForgotPasswordRequest(
            @NotBlank @Pattern(regexp = "^(staff|citizen)$") String otpFor,
            @NotBlank @Size(max = 100) @Pattern(regexp = "^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$", message = "Invalid email address") String email,
            @NotBlank @Pattern(regexp = "^[6-9]\\d{9}$", message = "Mobile must be a valid 10-digit Indian number") String mobile
    ) {}

    public record ResetPasswordRequest(
            @NotBlank @Pattern(regexp = "^(staff|citizen)$") String otpFor,
            @NotNull Long loginId,
            @NotBlank @Size(min = 6, max = 6) String otp,
            @NotBlank @Size(min = 8, max = 100, message = "New password must be at least 8 characters") String newPassword
    ) {}
}

