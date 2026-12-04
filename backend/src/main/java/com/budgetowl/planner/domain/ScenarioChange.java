package com.budgetowl.planner.domain;

import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

/**
 * One change to one item of the plan, held by a {@link Scenario}: add it, edit some of its fields,
 * or remove it (ADR-0061).
 *
 * <p>The payload is the planner's own request record as JSON, with money as a string. It is read
 * back through a strict mapper on every use and is never trusted because it was once valid.
 */
@Entity
@Table(name = "scenario_changes")
public class ScenarioChange implements HouseholdOwned {

    public static final int MAXIMUM_PAYLOAD_LENGTH = 8192;

    public static final int NAME_MAX_LENGTH = 120;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "scenario_id", nullable = false, updatable = false)
    private UUID scenarioId;

    @Column(name = "seq", nullable = false, updatable = false)
    private int seq;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, updatable = false)
    private ChangeKind kind;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", nullable = false, updatable = false)
    private TargetType targetType;

    @Column(name = "target_id", updatable = false)
    private UUID targetId;

    @Column(name = "target_version")
    private Long targetVersion;

    @Column(name = "target_name", nullable = false)
    private String targetName;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false)
    private String payload;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** For Hibernate and the factory. Does nothing and cannot throw. */
    protected ScenarioChange() {
        // Hibernate, and of().
    }

    /**
     * @param targetId the id the added item has in the scenario (ADD), or the live item's id; null
     *     only for the debt plan
     * @param targetVersion the live item's version when the change was made; null for ADD and for
     *     the debt plan before it exists
     */
    public static ScenarioChange of(
            UUID householdId,
            UUID scenarioId,
            int seq,
            ChangeKind kind,
            TargetType targetType,
            UUID targetId,
            Long targetVersion,
            String targetName,
            String payload) {
        ScenarioChange change = new ScenarioChange();
        change.householdId = Objects.requireNonNull(householdId, "householdId");
        change.scenarioId = Objects.requireNonNull(scenarioId, "scenarioId");
        change.seq = seq;
        change.kind = Objects.requireNonNull(kind, "kind");
        change.targetType = Objects.requireNonNull(targetType, "targetType");
        change.targetId = targetId;
        change.targetVersion = targetVersion;
        change.targetName = clip(targetName);
        change.replacePayload(payload);
        return change;
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID scenarioId() {
        return scenarioId;
    }

    public int seq() {
        return seq;
    }

    public ChangeKind kind() {
        return kind;
    }

    public TargetType targetType() {
        return targetType;
    }

    public UUID targetId() {
        return targetId;
    }

    public Long targetVersion() {
        return targetVersion;
    }

    public String targetName() {
        return targetName;
    }

    public String payload() {
        return payload;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public void replacePayload(String json) {
        String text = Objects.requireNonNull(json, "payload");
        if (utf8Length(text) > MAXIMUM_PAYLOAD_LENGTH) {
            throw new IllegalArgumentException("a change payload is at most 8192 bytes");
        }
        this.payload = text;
    }

    /** Re-reads the live item's version: the change was just re-made against it. */
    public void retarget(Long version, String name) {
        this.targetVersion = version;
        this.targetName = clip(name);
    }

    /** The size the database's {@code octet_length} measures: UTF-8 bytes, not characters. */
    public static int utf8Length(String text) {
        return text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
    }

    private static String clip(String name) {
        String text = Objects.requireNonNull(name, "targetName");
        return text.length() <= NAME_MAX_LENGTH ? text : text.substring(0, NAME_MAX_LENGTH);
    }

    /** Redacted: the payload is the household's plan and the name is its own words. */
    @Override
    public String toString() {
        return "ScenarioChange[id=" + id + ", kind=" + kind + ", targetType=" + targetType + "]";
    }
}
