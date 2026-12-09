package in.rentmove.api.service.esign;

import java.time.Instant;

/**
 * Adapter contract for an Aadhaar eSign / e-stamp provider.
 *
 * <p>The shipped implementation is {@code SandboxEsignProvider}. It demonstrates the product flow
 * but is NOT an Aadhaar eSign service and produces no legally valid signature or e-stamp. A live
 * adapter must be supplied by a licensed eSign ASP (for example Digio, Leegality or NSDL) and must
 * use that provider's hosted signing page, Aadhaar OTP/e-KYC, DSC and e-stamp APIs, and callback
 * signature verification.</p>
 */
public interface EsignProvider {
 String id();
 String label();
 boolean sandbox();
 boolean legallyBinding();

 Challenge begin(EsignContext context);

 Completion verify(EsignContext context, String otp, String expectedOtpHash, Instant expiresAt);

 record EsignContext(Long agreementId, String signerRole, String signerName, String signerEmail,
                     String aadhaarLast4, String consentVersion) {}

 /** Sandbox providers return a local OTP. Live providers should return a hosted signing URL and no OTP. */
 record Challenge(String otp, String otpHash, Instant expiresAt, String signingUrl, String providerRequestId) {}

 record Completion(boolean signed, String certificateSerial, String detail) {}
}
