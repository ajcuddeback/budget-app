package com.budgetowl.instance.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.instance.service.ReleaseNotesService.Release;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReleaseNotesServiceTest {

    private static final String SAMPLE =
            """
            # Changelog

            Intro with a [link](https://example.com).

            ## [Unreleased]

            ### What's new

            - Not out yet.

            ## [0.2.0] - 2026-02-03

            ### What's new

            - **Bold start** and _emphasis_ with `code`, see [the guide](userguide/a.md). (#7)
            - A bullet that runs
              onto a second line. snake_case_name stays.

            ### Fixed

            - A repair.

            ### Upgrading

            - Run the server first.

            ## [0.1.0] - 2026-01-02

            ### What's new

            - The first one.
            """;

    @Test
    void listsReleasesNewestFirstAsTheFileDoes() {
        List<Release> releases = ReleaseNotesService.parse(SAMPLE);

        assertThat(releases).extracting(Release::version).containsExactly("0.2.0", "0.1.0");
        assertThat(releases).extracting(Release::date).containsExactly("2026-02-03", "2026-01-02");
    }

    @Test
    void leavesOutUnreleasedAndUpgrading() {
        List<Release> releases = ReleaseNotesService.parse(SAMPLE);

        assertThat(releases).noneMatch(r -> r.version().equals("Unreleased"));
        assertThat(releases.toString())
                .doesNotContain("Not out yet")
                .doesNotContain("Run the server first");
    }

    @Test
    void stripsMarkdownAndJoinsContinuedLines() {
        Release release = ReleaseNotesService.parse(SAMPLE).get(0);

        assertThat(release.whatsNew())
                .containsExactly(
                        "Bold start and emphasis with code, see the guide. (#7)",
                        "A bullet that runs onto a second line. snake_case_name stays.");
        assertThat(release.fixed()).containsExactly("A repair.");
    }

    @Test
    void aReleaseWithNoFixesHasAnEmptyList() {
        assertThat(ReleaseNotesService.parse(SAMPLE).get(1).fixed()).isEmpty();
    }

    @Test
    void emptyTextHasNoReleases() {
        assertThat(ReleaseNotesService.parse("")).isEmpty();
    }

    @Test
    void theRepositorysOwnChangelogParses() throws IOException {
        List<Release> releases =
                ReleaseNotesService.parse(Files.readString(Path.of("..", "CHANGELOG.md")));

        assertThat(releases).isNotEmpty();
        // A patch release can be fixes alone (0.8.3); what it must not be is empty.
        Release latest = releases.get(0);
        assertThat(latest.whatsNew().size() + latest.fixed().size()).isPositive();
        assertThat(releases).anySatisfy(r -> assertThat(r.whatsNew()).isNotEmpty());
        assertThat(releases.toString()).doesNotContain("**").doesNotContain("](");
    }

    @Test
    void readsTheChangelogOnTheClasspath() {
        assertThat(new ReleaseNotesService().releases())
                .extracting(Release::version)
                .containsExactly("0.2.0", "0.1.0");
    }
}
