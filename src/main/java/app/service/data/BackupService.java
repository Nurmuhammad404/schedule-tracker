package app.service.data;

import app.infra.db.DatabaseMaintenance;
import app.service.EventBus;
import app.service.undo.UndoManager;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Rolling database backups in the app's backups folder, named {@code schedule-<UTC time>-<kind>.db}.
 * <ul>
 *   <li>Automatic: when the newest automatic backup is older than {@link #AUTO_INTERVAL}; the newest
 *       {@link #KEEP_AUTO} are kept.</li>
 *   <li>Safety backups before an import or restore: the newest {@link #KEEP_SAFETY} of each kind are kept.</li>
 *   <li>Manual: never pruned.</li>
 * </ul>
 * Restoring verifies the file, backs up the current data, swaps the content in place and migrates it
 * to the current schema, so backups from older versions restore correctly.
 */
public final class BackupService {

    public enum Kind {
        AUTO("auto"), MANUAL("manual"), PRE_IMPORT("pre-import"), PRE_RESTORE("pre-restore");

        private final String suffix;

        Kind(String suffix) {
            this.suffix = suffix;
        }

        static Optional<Kind> of(String suffix) {
            return Stream.of(values()).filter(k -> k.suffix.equals(suffix)).findFirst();
        }
    }

    public record Backup(Path file, Instant createdAt, Kind kind, long sizeBytes) {
    }

    static final Duration AUTO_INTERVAL = Duration.ofHours(24);
    static final int KEEP_AUTO = 14;
    static final int KEEP_SAFETY = 5;

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    private static final Pattern NAME = Pattern.compile("schedule-(\\d{8}T\\d{6}Z)-([a-z-]+)\\.db");

    private final DatabaseMaintenance database;
    private final Path directory;
    private final UndoManager undo;
    private final EventBus bus;
    private final Clock clock;

    public BackupService(DatabaseMaintenance database, Path directory, UndoManager undo, EventBus bus, Clock clock) {
        this.database = Objects.requireNonNull(database, "database");
        this.directory = Objects.requireNonNull(directory, "directory");
        this.undo = Objects.requireNonNull(undo, "undo");
        this.bus = Objects.requireNonNull(bus, "bus");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public synchronized Backup create(Kind kind) {
        try {
            Files.createDirectories(directory);
            Instant now = clock.instant();
            Path target = directory.resolve("schedule-" + STAMP.format(now) + "-" + kind.suffix + ".db");
            for (int n = 2; Files.exists(target); n++) {
                target = directory.resolve("schedule-" + STAMP.format(now.plusSeconds(n - 1L)) + "-" + kind.suffix + ".db");
            }
            Path partial = target.resolveSibling(target.getFileName() + ".partial");
            Files.deleteIfExists(partial);
            database.backupTo(partial);
            Files.move(partial, target, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            prune();
            return new Backup(target, parse(target).orElseThrow().createdAt(), kind, Files.size(target));
        } catch (IOException e) {
            throw new UncheckedIOException("Backup failed: " + e.getMessage(), e);
        }
    }

    /** Creates an automatic backup if the newest one is older than the interval. */
    public synchronized Optional<Backup> runIfDue() {
        Optional<Backup> latest = list().stream().filter(b -> b.kind() == Kind.AUTO).findFirst();
        if (latest.isPresent() && Duration.between(latest.get().createdAt(), clock.instant()).compareTo(AUTO_INTERVAL) < 0) {
            return Optional.empty();
        }
        return Optional.of(create(Kind.AUTO));
    }

    /** Newest first. Files that do not follow the naming scheme are ignored. */
    public List<Backup> list() {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files.map(BackupService::parse).flatMap(Optional::stream)
                    .sorted(Comparator.comparing(Backup::createdAt).reversed())
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Replaces all data with the backup's. @throws IllegalArgumentException when the file is damaged,
     * not a Schedule Tracker database, or from a newer version
     */
    public synchronized void restore(Path file) {
        DatabaseMaintenance.FileInfo info = DatabaseMaintenance.inspect(file);
        if (!info.integrityOk()) {
            throw new IllegalArgumentException(file.getFileName() + " is damaged or is not a database.");
        }
        int version = info.schemaVersion()
                .orElseThrow(() -> new IllegalArgumentException(file.getFileName() + " is not a Schedule Tracker backup."));
        int latest = Integer.parseInt(database.latestSchemaVersion());
        if (version > latest) {
            throw new IllegalArgumentException(file.getFileName() + " was made by a newer version of Schedule Tracker.");
        }
        create(Kind.PRE_RESTORE);
        database.restoreFrom(file);
        DataImportService.announceReplacement(undo, bus);
    }

    synchronized void prune() throws IOException {
        List<Backup> all = list();
        for (Kind kind : Kind.values()) {
            int keep = switch (kind) {
                case AUTO -> KEEP_AUTO;
                case PRE_IMPORT, PRE_RESTORE -> KEEP_SAFETY;
                case MANUAL -> Integer.MAX_VALUE;
            };
            List<Backup> ofKind = new ArrayList<>(all.stream().filter(b -> b.kind() == kind).toList());
            for (int i = keep; i < ofKind.size(); i++) {
                Files.deleteIfExists(ofKind.get(i).file());
            }
        }
    }

    static Optional<Backup> parse(Path file) {
        Matcher m = NAME.matcher(file.getFileName().toString());
        if (!m.matches()) {
            return Optional.empty();
        }
        Optional<Kind> kind = Kind.of(m.group(2));
        if (kind.isEmpty()) {
            return Optional.empty();
        }
        try {
            Instant created = Instant.from(STAMP.parse(m.group(1)));
            return Optional.of(new Backup(file, created, kind.get(), Files.size(file)));
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }
}
