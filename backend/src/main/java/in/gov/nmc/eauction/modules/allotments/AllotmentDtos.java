package in.gov.nmc.eauction.modules.allotments;

import java.time.LocalDate;

public final class AllotmentDtos {
    private AllotmentDtos() {}

    public record ApproveAllotmentDscRequest(
            LocalDate leaseStartDate,
            LocalDate leaseEndDate,
            String pkcs7SignatureBase64,
            String signatureMode
    ) {}
}
