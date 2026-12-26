package com.budgetowl.tag.domain;

import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * A household's free-form label for transactions (#96), such as <i>vacation-2027</i>.
 *
 * <p>Created on the way past from a name typed on a transaction, like a payee, and unique per
 * household whatever its case ({@code uq_tags_household_name}). Only a person sets one: no import
 * rule does (docs/features/transactions.md, rule 23).
 */
@Entity
@Table(name = "tags")
public class Tag implements HouseholdOwned {

    /** 1–40 characters after trimming, matching {@code ck_tags_name}. */
    public static final int NAME_MAX_LENGTH = 40;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "name", nullable = false)
    private String name;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected Tag() {
        // Hibernate.
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public String name() {
        return name;
    }

    public void rename(String newName) {
        this.name = normalise(newName);
    }

    /**
     * A tag name as it is stored: trimmed, 1–40 characters, with no comma (the clients separate
     * tags with one) and no control character.
     *
     * @throws IllegalArgumentException otherwise
     */
    public static String normalise(String typed) {
        String trimmed = typed == null ? "" : typed.strip();
        if (trimmed.isEmpty()
                || trimmed.length() > NAME_MAX_LENGTH
                || trimmed.indexOf(',') >= 0
                || trimmed.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(
                    "a tag is 1–" + NAME_MAX_LENGTH + " characters with no comma");
        }
        return trimmed;
    }
}
