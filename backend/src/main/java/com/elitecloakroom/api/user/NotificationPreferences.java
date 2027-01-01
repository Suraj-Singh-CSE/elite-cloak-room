package com.elitecloakroom.api.user;

/**
 * The notification toggles of D7, stored in {@code users}. Only what the person wants; whether a
 * message can be sent (a verified email, a provider) is decided when it is sent (Phase 5).
 *
 * @param whatsappUpdates pick-up, drop-off and reminders on WhatsApp (chosen at sign-up, V2)
 * @param emailReceipts receipts and booking copies by email; on by default
 * @param smsReminders SMS as a backup if WhatsApp fails; off by default
 * @param offersAndReferrals discounts and news; marketing, off unless turned on
 */
public record NotificationPreferences(
        boolean whatsappUpdates,
        boolean emailReceipts,
        boolean smsReminders,
        boolean offersAndReferrals) {}
