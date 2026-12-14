package com.cartati.switching.issuer;

import java.util.UUID;

/** Corps de {@code POST /api/issuer/otp/verify}. {@link #toString()} ne montre jamais l'OTP. */
public record OtpVerifyRequest(UUID transactionId, String otp) {

    @Override
    public String toString() {
        return "OtpVerifyRequest[transactionId=" + transactionId + ", otp=***]";
    }
}
