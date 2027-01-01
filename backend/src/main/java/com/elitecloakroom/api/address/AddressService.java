package com.elitecloakroom.api.address;

import com.elitecloakroom.api.audit.AuditEventType;
import com.elitecloakroom.api.audit.AuditLog;
import com.elitecloakroom.api.booking.BookingApiProperties;
import com.elitecloakroom.api.settings.BusinessSettings;
import com.elitecloakroom.api.settings.BusinessSettings.Location;
import com.elitecloakroom.api.settings.BusinessSettings.LocationStatus;
import com.elitecloakroom.api.web.ApiRefusal;
import com.elitecloakroom.api.web.ApiRefusal.FieldProblem;
import com.elitecloakroom.api.web.ErrorReason;
import com.elitecloakroom.api.web.InputText;
import java.net.InetAddress;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Saved addresses (D15) of the caller only: another student's address answers 404 like a missing
 * one. Addresses are never deleted, only archived, because bookings point at them (visits keep a
 * copy of the text anyway).
 *
 * <h2>The default</h2>
 *
 * <ul>
 *   <li>The first address a student saves becomes the default; {@code makeDefault: true} makes
 *       another one the default (the old mark is removed first, in the same transaction).
 *   <li>Removing the default makes the oldest remaining address the default, so the booking flow
 *       always has one to preselect while any address is left.
 * </ul>
 *
 * Every change of a student's addresses first locks that student's row in {@code users}, so two
 * changes at the same moment cannot pass the limit of {@code app.booking.max-addresses} or leave
 * two defaults.
 */
@Service
public class AddressService {

    private static final Logger log = LoggerFactory.getLogger(AddressService.class);

    private static final Pattern PIN_CODE = Pattern.compile("[1-9][0-9]{5}");

    /** The fields of D15. Only those of the chosen kind are kept; the others are ignored. */
    public record AddressRequest(
            String kind,
            String locationId,
            String label,
            String hostel,
            String room,
            String house,
            String street,
            String landmark,
            String city,
            String state,
            String pinCode,
            Boolean makeDefault) {

        /** An address is personal data: never in a log. */
        @Override
        public String toString() {
            return "AddressRequest[hidden]";
        }
    }

    /** A saved address. */
    public record AddressView(
            UUID id,
            AddressKind kind,
            String label,
            String locationId,
            String hostel,
            String room,
            String house,
            String street,
            String landmark,
            String city,
            String state,
            String pinCode,
            boolean isDefault,
            Instant createdAt,
            Instant updatedAt) {

        static AddressView of(Address address) {
            AddressLines lines = address.getLines();
            return new AddressView(
                    address.getId(),
                    address.getKind(),
                    address.getLabel(),
                    address.getLocationId(),
                    lines.getHostel(),
                    lines.getRoom(),
                    lines.getHouse(),
                    lines.getStreet(),
                    lines.getLandmark(),
                    lines.getCity(),
                    lines.getState(),
                    lines.getPinCode(),
                    address.isDefault(),
                    address.getCreatedAt(),
                    address.getUpdatedAt());
        }

        @Override
        public String toString() {
            return "AddressView[id=" + id + "]";
        }
    }

    /** The checked content of a request. */
    private record Checked(AddressKind kind, String locationId, AddressLines lines, String label) {}

    private final AddressRepository addresses;
    private final BusinessSettings settings;
    private final AuditLog audit;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final int maxAddresses;

    AddressService(
            AddressRepository addresses,
            BusinessSettings settings,
            AuditLog audit,
            JdbcClient jdbc,
            Clock clock,
            BookingApiProperties properties) {
        this.addresses = addresses;
        this.settings = settings;
        this.audit = audit;
        this.jdbc = jdbc;
        this.clock = clock;
        this.maxAddresses = properties.maxAddresses();
    }

    /** The caller's addresses that are not archived, the oldest first. */
    @Transactional(readOnly = true)
    public List<AddressView> list(UUID userId) {
        return addresses.findByUserIdAndArchivedAtIsNullOrderByCreatedAtAscIdAsc(userId).stream()
                .map(AddressView::of)
                .toList();
    }

    /**
     * Saves a new address. The first one, or one with {@code makeDefault: true}, is the default.
     *
     * @throws ApiRefusal 400 invalid, 409 location-not-available or too-many-addresses
     */
    @Transactional
    public AddressView create(UUID userId, AddressRequest body, InetAddress ip, String userAgent) {
        Checked checked = check(body);
        lockUser(userId);
        List<Address> active =
                addresses.findByUserIdAndArchivedAtIsNullOrderByCreatedAtAscIdAsc(userId);
        if (active.size() >= maxAddresses) {
            throw ApiRefusal.of(
                    HttpStatus.CONFLICT,
                    ErrorReason.TOO_MANY_ADDRESSES,
                    "You have saved the most addresses allowed. Remove one first.");
        }
        Instant now = clock.instant();
        Address address =
                addresses.save(
                        new Address(
                                userId,
                                checked.kind(),
                                checked.locationId(),
                                checked.lines(),
                                checked.label(),
                                now));
        boolean makeDefault = active.isEmpty() || Boolean.TRUE.equals(body.makeDefault());
        if (makeDefault) {
            address = makeDefault(userId, address.getId(), now);
        }
        audit.record(
                AuditEventType.ADDRESS_CREATED,
                userId,
                ip,
                userAgent,
                Map.of("addressId", address.getId(), "isDefault", makeDefault));
        log.info("Address saved. addressId={}", address.getId());
        return AddressView.of(address);
    }

    /**
     * Edits an address. With {@code kind}, every field of D15 is replaced; without it, the request
     * may only make the address the default. {@code makeDefault: false} is ignored: choose another
     * default instead.
     *
     * @throws ApiRefusal 404 for an address that is not the caller's or is archived
     */
    @Transactional
    public AddressView change(
            UUID userId, UUID addressId, AddressRequest body, InetAddress ip, String userAgent) {
        if (body == null) {
            throw ApiRefusal.invalid("kind", "is required");
        }
        Checked checked = body.kind() == null && body.makeDefault() != null ? null : check(body);
        lockUser(userId);
        Address address = active(userId, addressId);
        Instant now = clock.instant();
        if (checked != null) {
            address.change(
                    checked.kind(), checked.locationId(), checked.lines(), checked.label(), now);
            address = addresses.save(address);
        }
        boolean madeDefault = Boolean.TRUE.equals(body.makeDefault()) && !address.isDefault();
        if (madeDefault) {
            address = makeDefault(userId, addressId, now);
        }
        audit.record(
                AuditEventType.ADDRESS_UPDATED,
                userId,
                ip,
                userAgent,
                Map.of(
                        "addressId",
                        addressId,
                        "fieldsChanged",
                        checked != null,
                        "madeDefault",
                        madeDefault));
        return AddressView.of(address);
    }

    /**
     * Archives an address (never deletes it). If it was the default, the oldest remaining address
     * becomes the default.
     *
     * @throws ApiRefusal 404 for an address that is not the caller's or is archived already
     */
    @Transactional
    public void archive(UUID userId, UUID addressId, InetAddress ip, String userAgent) {
        lockUser(userId);
        Address address = active(userId, addressId);
        Instant now = clock.instant();
        boolean wasDefault = address.isDefault();
        address.archive(now);
        addresses.save(address);
        UUID newDefault = null;
        if (wasDefault) {
            List<Address> left =
                    addresses.findByUserIdAndArchivedAtIsNullOrderByCreatedAtAscIdAsc(userId);
            if (!left.isEmpty()) {
                newDefault = makeDefault(userId, left.getFirst().getId(), now).getId();
            }
        }
        audit.record(
                AuditEventType.ADDRESS_ARCHIVED,
                userId,
                ip,
                userAgent,
                newDefault == null
                        ? Map.of("addressId", addressId)
                        : Map.of("addressId", addressId, "newDefaultId", newDefault));
        log.info("Address archived. addressId={}", addressId);
    }

    private Address active(UUID userId, UUID addressId) {
        return addresses
                .findByIdAndUserId(addressId, userId)
                .filter(found -> !found.isArchived())
                .orElseThrow(ApiRefusal::notFound);
    }

    /**
     * Removes the old default mark in one statement, then sets the new one. The statement clears
     * the persistence context, so the address is read again.
     */
    private Address makeDefault(UUID userId, UUID addressId, Instant now) {
        addresses.clearDefault(userId, now);
        Address address = addresses.findByIdAndUserId(addressId, userId).orElseThrow();
        address.makeDefault(now);
        return addresses.save(address);
    }

    private void lockUser(UUID userId) {
        jdbc.sql("select id from users where id = :id for update")
                .param("id", userId)
                .query(UUID.class)
                .optional();
    }

    /** Every field checked with the rules of the database; a problem names the field only. */
    private Checked check(AddressRequest body) {
        List<FieldProblem> problems = new ArrayList<>();
        if (body == null) {
            throw ApiRefusal.invalid("kind", "is required");
        }
        AddressKind kind = null;
        if (body.kind() == null || body.kind().isEmpty()) {
            problems.add(new FieldProblem("kind", "is required"));
        } else {
            for (AddressKind candidate : AddressKind.values()) {
                if (candidate.name().equals(body.kind())) {
                    kind = candidate;
                }
            }
            if (kind == null) {
                problems.add(new FieldProblem("kind", "must be HOSTEL, HOME or OTHER"));
            }
        }
        String locationId = body.locationId();
        Location location = null;
        if (locationId == null || locationId.isEmpty()) {
            problems.add(new FieldProblem("locationId", "is required"));
        } else {
            location =
                    settings.locations().stream()
                            .filter(candidate -> candidate.id().equals(locationId))
                            .findFirst()
                            .orElse(null);
            if (location == null) {
                problems.add(new FieldProblem("locationId", "is not a known location"));
            }
        }
        String label = InputText.optionalLine("label", body.label(), 40, problems);
        String landmark = InputText.optionalLine("landmark", body.landmark(), 120, problems);
        AddressLines lines = null;
        if (kind == AddressKind.HOSTEL) {
            String hostel = InputText.requiredLine("hostel", body.hostel(), 80, problems);
            String room = InputText.requiredLine("room", body.room(), 20, problems);
            if (hostel != null && room != null) {
                lines = AddressLines.hostel(hostel, room, landmark);
            }
        } else if (kind != null) {
            String house = InputText.requiredLine("house", body.house(), 120, problems);
            String street = InputText.requiredLine("street", body.street(), 160, problems);
            String city = InputText.requiredLine("city", body.city(), 80, problems);
            String state = InputText.requiredLine("state", body.state(), 80, problems);
            String pinCode = InputText.requiredLine("pinCode", body.pinCode(), 6, problems);
            if (pinCode != null && !PIN_CODE.matcher(pinCode).matches()) {
                problems.add(new FieldProblem("pinCode", "must be a 6-digit PIN code"));
                pinCode = null;
            }
            if (house != null
                    && street != null
                    && city != null
                    && state != null
                    && pinCode != null) {
                lines = AddressLines.home(house, street, landmark, city, state, pinCode);
            }
        }
        if (!problems.isEmpty()) {
            throw ApiRefusal.invalid(problems);
        }
        if (location.status() != LocationStatus.LIVE) {
            throw ApiRefusal.of(
                    HttpStatus.CONFLICT,
                    ErrorReason.LOCATION_NOT_AVAILABLE,
                    "We do not serve this place yet.");
        }
        return new Checked(kind, locationId, lines, label);
    }
}
