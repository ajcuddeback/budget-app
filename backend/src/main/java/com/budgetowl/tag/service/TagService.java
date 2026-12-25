package com.budgetowl.tag.service;

import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.tag.domain.Tag;
import com.budgetowl.tag.domain.TransactionTag;
import com.budgetowl.tag.persistence.TagRepository;
import com.budgetowl.tag.persistence.TransactionTagName;
import com.budgetowl.tag.persistence.TransactionTagRepository;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.TransactionLocks;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tags (#96): a household's labels for transactions, created on the way past, with rename, merge
 * and delete. None of it moves money.
 *
 * <p>Scoping as everywhere: the household is the caller's verified membership, every lookup is by
 * {@code (id, household_id)}, another household's tag is a {@code 404}, and a {@code VIEWER} reads
 * but never writes. Logs carry ids and counts, never a tag's name: <i>medical</i> or
 * <i>divorce-lawyer</i> says more about a household than an amount does.
 */
@Service
public class TagService {

    /** At most this many tags on one transaction. */
    public static final int PER_TRANSACTION = 10;

    /** At most this many tags in one household, so the list and every picker stay bounded. */
    public static final int PER_HOUSEHOLD = 200;

    private static final Logger log = LoggerFactory.getLogger(TagService.class);

    private final TagRepository tags;
    private final TransactionTagRepository links;
    private final MembershipService memberships;
    private final TransactionRepository transactions;

    public TagService(
            TagRepository tags,
            TransactionTagRepository links,
            MembershipService memberships,
            TransactionRepository transactions) {
        this.tags = tags;
        this.links = links;
        this.memberships = memberships;
        this.transactions = transactions;
    }

    @Transactional(readOnly = true)
    public Page<TagSummary> list(UUID actorId, int page, int size) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        return tags.findUses(householdId, PageResponse.request(page, size))
                .map(use -> new TagSummary(use.id(), use.name(), use.transactionCount()));
    }

    /**
     * Checks a filter's tag is the household's; no tag, no check.
     *
     * @throws NotFoundException if it is not this household's
     */
    @Transactional(readOnly = true)
    public void requireTagIfAny(UUID householdId, UUID tagId) {
        if (tagId != null) {
            require(tagId, householdId);
        }
    }

    /** The tags on each transaction, by name; a transaction with none is absent from the map. */
    @Transactional(readOnly = true)
    public Map<UUID, List<TagView>> tagsOf(UUID householdId, Collection<UUID> transactionIds) {
        Map<UUID, List<TagView>> byTransaction = new HashMap<>();
        if (transactionIds.isEmpty()) {
            return byTransaction;
        }
        for (TransactionTagName named : tags.namesFor(householdId, transactionIds)) {
            byTransaction
                    .computeIfAbsent(named.transactionId(), id -> new ArrayList<>())
                    .add(new TagView(named.tagId(), named.name()));
        }
        return byTransaction;
    }

    /**
     * Makes {@code names} the transaction's tags, creating any the household does not have.
     *
     * <p>The caller has already proved the transaction is {@code householdId}'s and that the actor
     * may write it. Names repeated in any case are one tag.
     *
     * @throws InvalidRequestException {@code validation-failed} naming {@code tags}, for more than
     *     ten or a name that is not a tag's
     * @throws ConflictException {@code tag-limit-reached}, when the new names would take the
     *     household past 200
     */
    @Transactional
    public void tag(UUID householdId, UUID transactionId, List<String> names) {
        Map<String, String> wanted = normalise(names);
        tags.untagAll(householdId, transactionId);
        if (wanted.isEmpty()) {
            return;
        }
        String[] named = wanted.values().toArray(String[]::new);
        List<Tag> found = tags.findByNames(householdId, named);
        if (found.size() < wanted.size()) {
            tags.lockTagList(householdId);
            found = tags.findByNames(householdId, named);
            List<String> missing = new ArrayList<>(wanted.keySet());
            found.forEach(tag -> missing.remove(lower(tag.name())));
            if (tags.countByHouseholdId(householdId) + missing.size() > PER_HOUSEHOLD) {
                throw new ConflictException(
                        ErrorCode.TAG_LIMIT_REACHED,
                        "a household has at most " + PER_HOUSEHOLD + " tags",
                        Map.of("limit", PER_HOUSEHOLD));
            }
            missing.forEach(key -> tags.insertIfAbsent(householdId, wanted.get(key)));
            found = tags.findByNames(householdId, named);
        }
        found.forEach(tag -> links.save(TransactionTag.of(transactionId, tag)));
    }

    /**
     * @throws ConflictException {@code tag-name-taken} when another of the household's tags has the
     *     name in any case; the client offers a merge instead
     */
    @Transactional
    public TagSummary rename(UUID actorId, UUID tagId, String name) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        Tag tag = require(tagId, householdId);
        String normalised = normaliseOne(name, "name");
        Optional<Tag> other =
                tags.findByNames(householdId, new String[] {normalised}).stream()
                        .filter(found -> !found.id().equals(tag.id()))
                        .findFirst();
        if (other.isPresent()) {
            throw new ConflictException(
                    ErrorCode.TAG_NAME_TAKEN,
                    "another tag has that name",
                    Map.of("tagId", other.get().id()));
        }
        tag.rename(normalised);
        tags.saveAndFlush(tag);
        log.info("tag renamed householdId={} tagId={} byUserId={}", householdId, tagId, actorId);
        return use(householdId, tag);
    }

    /**
     * Moves every transaction from one tag to the other and deletes the first.
     *
     * @throws InvalidRequestException {@code tag-merge-self} for the same tag twice
     * @throws NotFoundException if either is not this household's
     */
    @Transactional
    public TagSummary merge(UUID actorId, UUID tagId, UUID intoTagId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        Tag from = require(tagId, householdId);
        Tag into = require(intoTagId, householdId);
        if (from.id().equals(into.id())) {
            throw new InvalidRequestException(
                    ErrorCode.TAG_MERGE_SELF, "a tag cannot be merged into itself", Map.of());
        }
        touchTagged(householdId, from.id());
        tags.copyTransactions(householdId, from.id(), into.id());
        tags.delete(from);
        log.info(
                "tag merged householdId={} tagId={} intoTagId={} byUserId={}",
                householdId,
                tagId,
                intoTagId,
                actorId);
        return use(householdId, into);
    }

    /** Takes the tag off every transaction and deletes it. No money moves. */
    @Transactional
    public void delete(UUID actorId, UUID tagId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        Tag tag = require(tagId, householdId);
        touchTagged(householdId, tag.id());
        tags.delete(tag);
        log.info("tag deleted householdId={} tagId={} byUserId={}", householdId, tagId, actorId);
    }

    /**
     * Locks every transaction carrying the tag, in the app's one order ({@link TransactionLocks},
     * #149), before the link rows change, and moves each one's version. The inserts and deletes
     * that follow take foreign-key locks on those rows; taken first, in UUID order, they cannot
     * deadlock against a rule run or a pairing, and a person editing one of them meanwhile gets
     * {@code stale-version} rather than saving over a tag list that changed under them. No account
     * is locked: no money moves.
     */
    private void touchTagged(UUID householdId, UUID tagId) {
        Set<UUID> held =
                TransactionLocks.lockInOrder(
                        transactions, householdId, tags.transactionIdsWith(householdId, tagId));
        for (UUID id : new TreeSet<>(held)) {
            transactions
                    .findByIdAndHouseholdId(id, householdId)
                    .ifPresent(
                            row -> {
                                row.touch();
                                transactions.saveAndFlush(row);
                            });
        }
    }

    private TagSummary use(UUID householdId, Tag tag) {
        return new TagSummary(tag.id(), tag.name(), tags.countUses(householdId, tag.id()));
    }

    private Tag require(UUID tagId, UUID householdId) {
        return tags.findByIdAndHouseholdId(tagId, householdId)
                .orElseThrow(() -> new NotFoundException("no such tag"));
    }

    /** By lowercase name, keeping the first spelling given, in order. */
    private static Map<String, String> normalise(List<String> names) {
        Map<String, String> byKey = new LinkedHashMap<>();
        for (String name : names) {
            String normalised = normaliseOne(name, "tags");
            byKey.putIfAbsent(lower(normalised), normalised);
        }
        if (byKey.size() > PER_TRANSACTION) {
            throw invalid("tags", "at most " + PER_TRANSACTION + " tags on a transaction");
        }
        return byKey;
    }

    private static String normaliseOne(String name, String field) {
        try {
            return Tag.normalise(name);
        } catch (IllegalArgumentException refused) {
            throw invalid(field, refused.getMessage());
        }
    }

    private static String lower(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    private static InvalidRequestException invalid(String field, String message) {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED, message, Map.of("field", field, "reason", message));
    }
}
