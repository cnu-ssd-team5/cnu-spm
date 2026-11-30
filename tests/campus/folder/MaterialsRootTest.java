package campus.folder;

import campus.map.CampusMap;
import campus.model.PlannerModel;
import campus.model.PlannerModel.Category;
import campus.model.PlannerModel.Event;
import campus.model.Semester;
import java.nio.file.*;
import java.time.*;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;

/** materials 전용 경로와 이전 자료를 건드리지 않는 정책을 임시 파일로 검증한다. */
public final class MaterialsRootTest {
    private static final Semester TERM = new Semester("term", "2027년 1학기", LocalDate.of(2027, 3, 1), LocalDate.of(2027, 6, 30));
    private static CampusMap map;
    private static Path output;
    private static int passed, failed;
    private interface Check { void run() throws Exception; }
    private static void test(String name, Check check) throws Exception {
        AtomicReference<Throwable> error = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> { try { check.run(); } catch (Throwable ex) { error.set(ex); } });
        if (error.get() == null) { passed++; System.out.println("PASS " + name); }
        else { failed++; System.out.println("FAIL " + name); error.get().printStackTrace(); }
    }
    private static void ok(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static void write(Path file, String value) throws Exception { Files.createDirectories(file.getParent()); Files.writeString(file, value); }
    private static final class Fixture implements AutoCloseable {
        final Path home = Files.createTempDirectory(output, "materials-root-");
        final Path data = home.resolve("data"), root = data.resolve("materials"), legacy = data.resolve("buildings/Old building/Existing course/notes.txt");
        final PlannerModel model = new PlannerModel();
        final Event event = event("Course");
        FolderModule module;
        Fixture(boolean oldFiles) throws Exception {
            model.putEvent(event);
            if (oldFiles) write(legacy, "legacy original");
            module = new FolderModule(data, map, model);
        }
        Event event(String title) { return new Event("course", title, map.buildings().get(0).id(), LocalTime.of(9, 0), LocalTime.of(10, 0), Category.CLASS, DayOfWeek.MONDAY, null, "", "", "", TERM); }
        Path folder() throws Exception { return module.courseDirectory(event); }
        @Override public void close() throws Exception { module.close(); }
    }
    public static void main(String[] args) throws Exception {
        map = CampusMap.load(Path.of(args[0]));
        output = Path.of(args[1]).toAbsolutePath().getParent(); Files.createDirectories(output);
        test("new-workspace-creates-materials-without-buildings", () -> {
            try (Fixture f = new Fixture(false)) {
                f.module.syncSchedules();
                ok(f.folder().startsWith(f.root) && Files.isDirectory(f.root) && Files.notExists(f.data.resolve("buildings")), "runtime still uses old building root");
            }
        });
        test("legacy-files-are-not-automatically-copied-or-deleted", () -> {
            try (Fixture f = new Fixture(true)) {
                f.module.syncSchedules();
                ok(Files.readString(f.legacy).equals("legacy original") && Files.notExists(f.folder().resolve("notes.txt")), "removed migration still changes files");
            }
        });
        test("existing-material-files-survive-sync-and-restart", () -> {
            try (Fixture f = new Fixture(true)) {
                Path file = f.folder().resolve("notes.txt"); write(file, "current materials");
                f.module.syncSchedules(); f.module.close(); f.module = new FolderModule(f.data, map, f.model); f.module.syncSchedules();
                ok(Files.readString(file).equals("current materials") && f.folder().equals(file.getParent()), "materials not retained after restart");
            }
        });
        test("old-file-never-overwrites-same-named-current-material", () -> {
            try (Fixture f = new Fixture(true)) {
                Path file = f.folder().resolve("notes.txt"); write(file, "new version"); f.module.syncSchedules(); f.module.syncSchedules();
                ok(Files.readString(file).equals("new version") && Files.readString(f.legacy).equals("legacy original"), "legacy source overwrote current file");
            }
        });
        test("separate-legacy-folder-project-remains-untouched", () -> {
            try (Fixture f = new Fixture(true)) {
                Path old = f.home.resolve("Folder/data/buildings/Old/course/extra.txt"); write(old, "separate original");
                f.module.close(); f.module = FolderModule.openProject(f.home, map, f.model); f.module.syncSchedules();
                ok(Files.readString(old).equals("separate original") && Files.notExists(f.folder().resolve("extra.txt")), "old separate project was migrated");
            }
        });
        test("modern-course-rename-still-moves-materials-and-keeps-legacy-original", () -> {
            try (Fixture f = new Fixture(true)) {
                f.module.syncSchedules(); Path original = f.folder().resolve("notes.txt"); write(original, "course material");
                f.model.putEvent(f.event("Renamed course")); f.module.syncSchedules(); Path renamed = f.folder().resolve("notes.txt");
                ok(!original.equals(renamed) && Files.readString(renamed).equals("course material") && Files.readString(f.legacy).equals("legacy original"), "modern synchronization regressed");
            }
        });
        System.out.println("MATERIALS ROOT RESULT: " + passed + " passed, " + failed + " failed");
        System.exit(failed == 0 ? 0 : 1);
    }
}
