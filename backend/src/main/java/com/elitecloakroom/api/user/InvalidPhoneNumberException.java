package com.elitecloakroom.api.user;

/** The text is not an Indian mobile number. The message never repeats the text. */
public class InvalidPhoneNumberException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    InvalidPhoneNumberException() {
        super("Not an Indian mobile number");
    }
}
