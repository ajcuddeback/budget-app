package com.budgetowl.instance.web;

import com.budgetowl.instance.service.ReleaseNotesService;
import com.budgetowl.instance.service.ReleaseNotesService.Release;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * What's new in each release, newest first. Any signed-in member may read it, a viewer included: it
 * is the project's public changelog and holds no household data. It is not a public route.
 */
@RestController
public class ReleaseNotesController {

    private final ReleaseNotesService notes;

    public ReleaseNotesController(ReleaseNotesService notes) {
        this.notes = notes;
    }

    @GetMapping("/api/release-notes")
    ReleaseNotesResponse releaseNotes() {
        return new ReleaseNotesResponse(notes.releases());
    }

    /** An object, so that a field can be added later without breaking a client. */
    public record ReleaseNotesResponse(List<Release> releases) {}
}
