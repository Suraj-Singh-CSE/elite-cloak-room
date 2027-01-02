package com.elitecloakroom.api.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A person who can log in: a row of {@code users}. Every change takes the current time, which
 * becomes {@code updated_at}; take it from the {@link java.time.Clock} bean.
 *
 * <p>The database checks the format of the phone number, the email address and the password hash,
 * so a mistake in the code cannot store a bad value. Validate input before it gets here, so that
 * the user gets a clear answer.
 */
@Entity
@Table(name = "users")
public class UserAccount {

    @Id private UUID id;

    /** Null until the row is stored, which is how Spring Data tells a new user from an old one. */
    @Version private Long version;

    @Column(nullable = false)
    private String fullName;

    @Column(nullable = false)
    private String phone;

    private Instant phoneVerifiedAt;

    private String email;

    private Instant emailVerifiedAt;

    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private UserRole role;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private UserStatus status;

    @Column(nullable = false)
    private int failedLoginCount;

    private Instant lockedUntil;

    private Instant passwordChangedAt;

    private Instant termsAcceptedAt;

    @Column(nullable = false)
    private boolean whatsappUpdates;

    @Column(nullable = false)
    private boolean emailReceipts = true;

    @Column(nullable = false)
    private boolean smsReminders;

    @Column(nullable = false)
    private boolean offersAndReferrals;

    private Instant preferencesUpdatedAt;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    /** For Hibernate only. */
    protected UserAccount() {}

    /** A new, active student account with an unverified phone number and no password. */
    public UserAccount(String fullName, String phone, Instant now) {
        this.id = UUID.randomUUID();
        this.fullName = Objects.requireNonNull(fullName, "fullName");
        this.phone = Objects.requireNonNull(phone, "phone");
        this.role = UserRole.STUDENT;
        this.status = UserStatus.ACTIVE;
        this.createdAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public String getFullName() {
        return fullName;
    }

    public String getPhone() {
        return phone;
    }

    public Instant getPhoneVerifiedAt() {
        return phoneVerifiedAt;
    }

    public String getEmail() {
        return email;
    }

    public Instant getEmailVerifiedAt() {
        return emailVerifiedAt;
    }

    /** The stored hash. Never send it to a client or write it to the log. */
    public String getPasswordHash() {
        return passwordHash;
    }

    public boolean hasPassword() {
        return passwordHash != null;
    }

    public UserRole getRole() {
        return role;
    }

    public UserStatus getStatus() {
        return status;
    }

    public int getFailedLoginCount() {
        return failedLoginCount;
    }

    public Instant getLockedUntil() {
        return lockedUntil;
    }

    public Instant getPasswordChangedAt() {
        return passwordChangedAt;
    }

    /** When the Terms of Use and the Privacy Policy were accepted, or {@code null}. */
    public Instant getTermsAcceptedAt() {
        return termsAcceptedAt;
    }

    /** Whether the person wants booking updates on WhatsApp. */
    public boolean wantsWhatsappUpdates() {
        return whatsappUpdates;
    }

    /** The four notification toggles of D7. */
    public NotificationPreferences getNotificationPreferences() {
        return new NotificationPreferences(
                whatsappUpdates, emailReceipts, smsReminders, offersAndReferrals);
    }

    /** When a notification toggle was last changed, or {@code null} if never since sign-up. */
    public Instant getPreferencesUpdatedAt() {
        return preferencesUpdatedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void changeFullName(String fullName, Instant now) {
        this.fullName = Objects.requireNonNull(fullName, "fullName");
        touch(now);
    }

    public void markPhoneVerified(Instant now) {
        this.phoneVerifiedAt = Objects.requireNonNull(now, "now");
        touch(now);
    }

    /** A new address is not verified, even if the old one was. {@code null} removes it. */
    public void changeEmail(String email, Instant now) {
        if (!Objects.equals(this.email, email)) {
            this.email = email;
            this.emailVerifiedAt = null;
        }
        touch(now);
    }

    public void markEmailVerified(Instant now) {
        if (email == null) {
            throw new IllegalStateException("There is no email address to verify");
        }
        this.emailVerifiedAt = Objects.requireNonNull(now, "now");
        touch(now);
    }

    /** Takes a hash made by the password encoder, never a password. */
    public void changePasswordHash(String passwordHash, Instant now) {
        this.passwordHash = Objects.requireNonNull(passwordHash, "passwordHash");
        this.passwordChangedAt = Objects.requireNonNull(now, "now");
        touch(now);
    }

    /** Records that the Terms of Use and the Privacy Policy were accepted now. */
    public void acceptTerms(Instant now) {
        this.termsAcceptedAt = Objects.requireNonNull(now, "now");
        touch(now);
    }

    /** At sign-up: the box of step 3. Later changes go through {@link #changePreferences}. */
    public void changeWhatsappUpdates(boolean wanted, Instant now) {
        this.whatsappUpdates = wanted;
        touch(now);
    }

    /**
     * Sets the notification toggles of D7 (all four at once) and records when they changed, also in
     * {@code updated_at}.
     *
     * @return whether anything changed; if not, nothing is touched
     */
    public boolean changePreferences(NotificationPreferences preferences, Instant now) {
        if (preferences.equals(getNotificationPreferences())) {
            return false;
        }
        this.whatsappUpdates = preferences.whatsappUpdates();
        this.emailReceipts = preferences.emailReceipts();
        this.smsReminders = preferences.smsReminders();
        this.offersAndReferrals = preferences.offersAndReferrals();
        this.preferencesUpdatedAt = Objects.requireNonNull(now, "now");
        touch(now);
        return true;
    }

    /**
     * Forgets the wrong passwords typed so far and ends a cool-down ({@code locked_until}). After a
     * new password, the old wrong tries no longer mean anything. It does not change {@code status}:
     * a {@code LOCKED} or {@code DISABLED} account stays so.
     */
    public void clearLoginFailures(Instant now) {
        this.failedLoginCount = 0;
        this.lockedUntil = null;
        touch(now);
    }

    public void changeRole(UserRole role, Instant now) {
        this.role = Objects.requireNonNull(role, "role");
        touch(now);
    }

    public void changeStatus(UserStatus status, Instant now) {
        this.status = Objects.requireNonNull(status, "status");
        touch(now);
    }

    private void touch(Instant now) {
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    /** The same row. The ID is set when the object is made, so it never changes. */
    @Override
    public boolean equals(Object other) {
        return other instanceof UserAccount that && id.equals(that.getId());
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    /** Only the ID: the other values are personal data or secret. */
    @Override
    public String toString() {
        return "UserAccount[id=" + id + "]";
    }
}
