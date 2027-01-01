package com.elitecloakroom.api.otp;

/**
 * What a code is for. A code is bound to its purpose: one sent for sign-up does not work for login.
 * The name is part of the stored hash, so never rename a constant.
 */
public enum OtpPurpose {
    SIGN_UP,
    LOGIN,
    RESET_PASSWORD,
    CHANGE_PHONE
}
