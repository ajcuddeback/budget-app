package com.budgetowl.tag.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.tag.service.TagService;
import com.budgetowl.tag.service.TagSummary;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The household's tags (#96). A tag is created by naming it on a transaction, so there is no {@code
 * POST} here. The {@code id} in a path is a lookup key: another household's tag is a {@code 404}.
 * Roles are checked in {@link TagService}.
 */
@RestController
@RequestMapping("/api/tags")
public class TagController {

    private final TagService tags;

    public TagController(TagService tags) {
        this.tags = tags;
    }

    /** By name, each with how many transactions carry it. Any member. */
    @GetMapping
    PageResponse<TagResponse> list(
            TransportAuthentication caller,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        Page<TagSummary> found = tags.list(caller.userId(), page, size);
        return new PageResponse<>(
                found.getContent().stream().map(TagResponse::of).toList(),
                found.getNumber(),
                found.getSize(),
                found.getTotalElements(),
                found.getTotalPages());
    }

    @PatchMapping("/{id}")
    TagResponse rename(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody RenameTagRequest body) {
        return TagResponse.of(tags.rename(caller.userId(), id, body.name()));
    }

    /** Moves every transaction onto {@code intoTagId} and deletes this tag. */
    @PostMapping("/{id}/merge")
    TagResponse merge(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody MergeTagRequest body) {
        return TagResponse.of(tags.merge(caller.userId(), id, body.intoTagId()));
    }

    /** Takes it off every transaction. No money moves. */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(TransportAuthentication caller, @PathVariable UUID id) {
        tags.delete(caller.userId(), id);
    }

    /** The length is checked again, after trimming, by the service. */
    record RenameTagRequest(@NotNull @Size(max = 200) String name) {
        @Override
        public String toString() {
            return "RenameTagRequest[]";
        }
    }

    record MergeTagRequest(@NotNull UUID intoTagId) {}

    record TagResponse(UUID id, String name, long transactionCount) {
        static TagResponse of(TagSummary use) {
            return new TagResponse(use.id(), use.name(), use.transactionCount());
        }

        @Override
        public String toString() {
            return "TagResponse[id=" + id + "]";
        }
    }
}
