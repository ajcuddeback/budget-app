package com.budgetowl.instance.service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

/**
 * What changed in each release, for the people using the app, read from the {@code CHANGELOG.md}
 * the build copies into the jar. It is parsed once at startup. A jar without the file, or one that
 * cannot be read, has no notes: an empty list, never an error.
 *
 * <p>Only <em>What's new</em> and <em>Fixed</em> are kept. <em>Upgrading</em> is for the person
 * running the server, and <em>Unreleased</em> is not a release yet.
 */
@Service
public class ReleaseNotesService {

    private static final Logger LOG = LoggerFactory.getLogger(ReleaseNotesService.class);

    private static final Pattern RELEASE =
            Pattern.compile(
                    "^## \\[(\\d+\\.\\d+\\.\\d+[0-9A-Za-z.+-]*)] - (\\d{4}-\\d{2}-\\d{2})\\s*$");
    private static final Pattern BULLET = Pattern.compile("^- (.*)$");
    private static final Pattern LINK = Pattern.compile("\\[([^\\]]*)]\\([^)]*\\)");
    private static final Pattern BOLD = Pattern.compile("\\*\\*(.+?)\\*\\*");
    private static final Pattern ITALIC = Pattern.compile("(?<![\\w])_(.+?)_(?![\\w])");

    private final List<Release> releases;

    public ReleaseNotesService() {
        this.releases = load();
    }

    /** Newest first. */
    public List<Release> releases() {
        return releases;
    }

    private static List<Release> load() {
        ClassPathResource file = new ClassPathResource("CHANGELOG.md");
        if (!file.exists()) {
            return List.of();
        }
        try (InputStream in = file.getInputStream()) {
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            LOG.warn("The changelog could not be read; release notes are empty", e);
            return List.of();
        }
    }

    /** Parses a Keep a Changelog file, in the order it lists the releases. */
    static List<Release> parse(String changelog) {
        List<Release> out = new ArrayList<>();
        String version = null;
        String date = null;
        List<String> whatsNew = new ArrayList<>();
        List<String> fixed = new ArrayList<>();
        List<String> target = null;
        StringBuilder bullet = null;

        for (String line : (changelog + "\n## [end]").split("\\R")) {
            if (line.startsWith("## ")) {
                flush(target, bullet);
                bullet = null;
                if (version != null) {
                    out.add(new Release(version, date, List.copyOf(whatsNew), List.copyOf(fixed)));
                }
                Matcher release = RELEASE.matcher(line);
                version = release.matches() ? release.group(1) : null;
                date = version == null ? null : validDate(release.group(2));
                if (date == null) {
                    version = null;
                }
                whatsNew = new ArrayList<>();
                fixed = new ArrayList<>();
                target = null;
            } else if (line.startsWith("### ")) {
                flush(target, bullet);
                bullet = null;
                String heading = line.substring(4).trim();
                if ("What's new".equals(heading)) {
                    target = whatsNew;
                } else if ("Fixed".equals(heading)) {
                    target = fixed;
                } else {
                    target = null;
                }
            } else if (target != null) {
                Matcher item = BULLET.matcher(line);
                if (item.matches()) {
                    flush(target, bullet);
                    bullet = new StringBuilder(item.group(1).strip());
                } else if (bullet != null && !line.isBlank()) {
                    bullet.append(' ').append(line.strip());
                }
            }
        }
        return List.copyOf(out);
    }

    private static String validDate(String text) {
        try {
            return LocalDate.parse(text).toString();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static void flush(List<String> target, StringBuilder bullet) {
        if (target != null && bullet != null) {
            target.add(plain(bullet.toString()));
        }
    }

    /**
     * Markdown to the text a person reads: links keep their words, emphasis and code lose marks.
     */
    static String plain(String markdown) {
        String text = LINK.matcher(markdown).replaceAll("$1");
        text = BOLD.matcher(text).replaceAll("$1");
        text = ITALIC.matcher(text).replaceAll("$1");
        return text.replace("`", "");
    }

    /** One released version. {@code date} is {@code yyyy-MM-dd}. */
    public record Release(String version, String date, List<String> whatsNew, List<String> fixed) {}
}
