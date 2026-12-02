package campus.ui;

import campus.calendar.CalendarPanel;
import campus.calendar.PlannerTime;
import campus.calendar.DeadlineDialog;
import campus.map.CampusMap;
import campus.map.RouteService;
import campus.model.PlannerModel;
import campus.model.PlannerModel.*;
import campus.model.PlannerModel.Event;
import campus.model.PlannerStore;
import campus.model.Semester;
import campus.profiles.ScheduleProfiles;
import campus.profiles.ScheduleProfiles.Profile;
import campus.service.DeadlineReminderService;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.*;
import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.*;

/** 과제 분류·현재 학기 과목·화면 간 표시·이전 XML 호환성을 실제 저장/편집 경로에서 검사한다. */
public final class TaskCategoryTest {
    private static final LocalDate DAY = LocalDate.of(2027, 3, 1);
    private static final Semester FIRST = new Semester("first", "2027년 1학기", DAY, DAY.plusMonths(4));
    private static final Semester SECOND = new Semester("second", "2027년 2학기", DAY.plusMonths(6), DAY.plusMonths(10));
    private static Path output;
    private static CampusMap map;
    private static int passed, failed;
    private interface Check { void run() throws Exception; }
    private static void test(String name, Check action) throws Exception {
        AtomicReference<Throwable> error = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> { try { action.run(); } catch (Throwable ex) { error.set(ex); } });
        if (error.get() == null) { passed++; System.out.println("PASS " + name); }
        else { failed++; System.out.println("FAIL " + name); error.get().printStackTrace(); }
    }
    private static void ok(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static Event lesson(String id, String title, DayOfWeek day, Semester term) {
        return new Event(id, title, "w1", LocalTime.of(9, 0), LocalTime.of(10, 0), Category.CLASS, day, null, "", "", "", term);
    }
    private static PlannerModel model() {
        PlannerModel model = new PlannerModel();
        model.putEvent(lesson("mon", "기초통계학", DayOfWeek.MONDAY, FIRST));
        model.putEvent(lesson("wed", "기초통계학", DayOfWeek.WEDNESDAY, FIRST));
        model.putEvent(lesson("java", "JAVA", DayOfWeek.FRIDAY, FIRST));
        model.putEvent(lesson("fall", "운영체제", DayOfWeek.MONDAY, SECOND));
        model.putEvent(lesson("none", "미지정 과목", DayOfWeek.TUESDAY, null));
        return model;
    }
    private static Deadline assignment(String id, boolean linked) {
        return new Deadline(id, "연습문제 제출", DAY.plusDays(3), "기존 메모", false, null,
                TaskPriority.HIGH, DAY, linked, TaskCategory.ASSIGNMENT, "기초통계학");
    }
    private static Object field(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(target);
    }
    private static <T> List<T> all(Container parent, Class<T> type) {
        List<T> result = new ArrayList<>();
        for (Component child : parent.getComponents()) {
            if (type.isInstance(child)) result.add(type.cast(child));
            if (child instanceof Container container) result.addAll(all(container, type));
        }
        return result;
    }
    private static <T extends Component> T named(Container parent, String name, Class<T> type) {
        return all(parent, type).stream().filter(item -> name.equals(item.getName())).findFirst().orElseThrow();
    }
    private static DeadlineDialog dialog(PlannerModel model, Deadline original, boolean linked, LocalDate date) throws Exception {
        Constructor<DeadlineDialog> constructor = DeadlineDialog.class.getDeclaredConstructor(
                JFrame.class, PlannerModel.class, LocalDate.class, Deadline.class, boolean.class);
        constructor.setAccessible(true); return constructor.newInstance(null, model, date, original, linked);
    }
    private static void chooseAssignment(DeadlineDialog dialog) {
        named(dialog, "task-category", JComboBox.class).setSelectedItem(TaskCategory.ASSIGNMENT);
        named(dialog, "task-course", JComboBox.class).setSelectedItem("기초통계학");
    }
    private static Deadline result(DeadlineDialog dialog) throws Exception {
        DeadlineDialog.Result result = (DeadlineDialog.Result) field(dialog, "result");
        return result == null ? null : result.deadline();
    }
    private static void capture(Container content, String name) throws Exception {
        BufferedImage image = new BufferedImage(content.getWidth(), content.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics(); content.printAll(graphics); graphics.dispose();
        ImageIO.write(image, "png", output.resolve(name).toFile());
    }
    private static void capture(DeadlineDialog dialog, String name) throws Exception {
        dialog.addNotify(); dialog.validate(); capture(dialog.getContentPane(), name);
    }
    private static void rejectsXml(String xml) throws Exception {
        Path file = Files.createTempFile(output, "invalid-", ".xml"); Files.writeString(file, xml);
        try { PlannerStore.load(file); throw new AssertionError("invalid metadata accepted"); }
        catch (IOException expected) { }
    }
    public static void main(String[] args) throws Exception {
        output = Path.of(args[1]).toAbsolutePath().getParent().resolve("task-categories"); Files.createDirectories(output);
        map = CampusMap.load(Path.of(args[0])); Theme.configureLookAndFeel();
        test("legacy-task-constructor-keeps-title-and-defaults-to-todo", () -> {
            Deadline task = new Deadline("old", "예전 할일", DAY, "", false);
            ok(task.taskCategory() == TaskCategory.TODO && task.courseTitle().isEmpty() && task.displayTitle().equals(task.title()), "legacy title changed");
        });
        test("assignment-requires-course-and-todo-clears-stale-course", () -> {
            try { new Deadline("a", "목표", DAY, "", false, null, TaskPriority.NORMAL, DAY, true, TaskCategory.ASSIGNMENT, " "); throw new AssertionError("empty subject accepted"); }
            catch (IllegalArgumentException expected) { }
            Deadline task = new Deadline("t", "목표", DAY, "", false, null, TaskPriority.NORMAL, DAY, true, TaskCategory.TODO, "과목");
            ok(task.courseTitle().isEmpty() && task.displayTitle().equals("목표"), "todo leaked old subject");
        });
        test("current-semester-subjects-deduplicate-sessions-and-exclude-other-terms", () -> {
            PlannerModel model = model();
            model.putEvent(new Event("club", "동아리", "w1", LocalTime.NOON, LocalTime.of(13, 0), Category.CLUB, DayOfWeek.MONDAY, null, ""));
            model.putEvent(new Event("once", "특별 수업", "w1", LocalTime.NOON, LocalTime.of(13, 0), Category.CLASS, null, DAY, "", "", "", FIRST));
            ok(model.taskCourseTitles(DAY).equals(List.of("JAVA", "기초통계학", "특별 수업")), "wrong current semester or duplicate names");
            ok(model.taskCourseTitles(SECOND.start()).equals(List.of("운영체제")), "semester navigation did not switch subjects");
        });
        test("subject-list-respects-inclusive-term-boundaries", () -> {
            PlannerModel model = model();
            ok(model.taskCourseTitles(FIRST.start()).size() == 2 && model.taskCourseTitles(FIRST.end()).size() == 2
                    && model.taskCourseTitles(FIRST.end().plusDays(1)).isEmpty() && model.taskCourseTitles(DAY.minusDays(1)).isEmpty(), "term boundary wrong");
        });
        test("completion-toggle-preserves-category-subject-and-raw-title", () -> {
            PlannerModel model = model(); Deadline original = assignment("task", true); model.putDeadline(original);
            model.toggleDeadline(original.id()); Deadline completed = model.deadlines().get(0);
            ok(completed.completed() && completed.completedOn() != null && completed.courseTitle().equals(original.courseTitle())
                    && completed.taskCategory() == TaskCategory.ASSIGNMENT && completed.title().equals(original.title()), "toggle lost metadata");
            model.toggleDeadline(original.id()); ok(model.deadlines().get(0).equals(original), "reopen changed original task");
        });
        test("xml-roundtrip-keeps-categories-course-priority-and-date-link", () -> {
            PlannerModel model = model(); model.putDeadline(assignment("due", true)); model.putDeadline(assignment("daily", false));
            model.putDeadline(new Deadline("todo", "일반 할일", DAY, "memo", true, DAY));
            Path file = output.resolve("roundtrip.xml"); PlannerStore.save(file, model); PlannerModel restored = PlannerStore.load(file);
            ok(restored.deadlines().equals(model.deadlines()) && restored.plannerTasks(DAY).equals(model.plannerTasks(DAY)), "roundtrip changed tasks");
            String xml = Files.readString(file); ok(xml.contains("version=\"8\"") && xml.contains("taskCategory=\"ASSIGNMENT\"") && !xml.contains("[기초통계학]"), "prefix stored in raw title");
        });
        test("profile-and-shared-export-keep-assignment-metadata", () -> {
            PlannerModel model = model(); model.putDeadline(assignment("task", true));
            Path profile = output.resolve("profile.xml"), shared = output.resolve("shared.xml");
            PlannerStore.saveProfileSchedule(profile, new PlannerStore.NamedSchedule("내 시간표", model));
            PlannerStore.saveSharedSchedule(shared, model);
            ok(PlannerStore.loadProfileSchedule(profile).model().deadlines().equals(model.deadlines())
                    && PlannerStore.load(shared).deadlines().equals(model.deadlines()), "export dropped category");
        });
        test("merge-keeps-category-on-id-collision-and-deduplicates-repeat-import", () -> {
            PlannerModel source = model(), target = model(); source.putDeadline(assignment("same", true));
            target.putDeadline(new Deadline("same", "다른 할일", DAY, "", false));
            target.mergeFrom(source); target.mergeFrom(source);
            ok(target.deadlines().size() == 2 && target.deadlines().stream().anyMatch(task -> task.displayTitle().equals("[기초통계학] 연습문제 제출")), "merge lost or duplicated assignment");
        });
        test("xml-versions-one-through-five-keep-legacy-tasks", () -> {
            for (int version = 1; version <= 5; version++) {
                Path file = output.resolve("old-" + version + ".xml");
                Files.writeString(file, "<campus-planner version='" + version + "'><deadlines><deadline id='old' title='이전 제목' date='2027-03-01'/></deadlines></campus-planner>");
                Deadline old = PlannerStore.load(file).deadlines().get(0);
                ok(old.taskCategory() == TaskCategory.TODO && old.displayTitle().equals("이전 제목"), "legacy version " + version + " changed");
            }
        });
        test("invalid-category-missing-course-and-unknown-semester-are-rejected", () -> {
            for (String attrs : List.of("taskCategory='UNKNOWN'", "taskCategory='ASSIGNMENT'"))
                rejectsXml("<campus-planner version='6'><deadlines><deadline id='bad' title='목표' date='2027-03-01' " + attrs + "/></deadlines></campus-planner>");
            rejectsXml("<campus-planner version='6'><events><event id='bad' title='수업' buildingId='w1' start='09:00' end='10:00' category='CLASS' weekday='MONDAY' semester='missing'/></events></campus-planner>");
        });
        test("course-or-semester-deletion-does-not-remove-task-subject", () -> {
            PlannerModel model = model(); model.putDeadline(assignment("task", true)); model.removeEvent("mon"); model.removeEvent("wed"); model.removeSemester(FIRST.id());
            ok(model.deadlines().get(0).displayTitle().equals("[기초통계학] 연습문제 제출"), "deleted class erased assignment context");
        });
        test("dialog-switches-category-and-shows-only-current-semester-subjects", () -> {
            DeadlineDialog dialog = dialog(model(), null, true, DAY);
            try {
                ok(!named(dialog, "task-course-fields", JPanel.class).isVisible(), "todo shows course selector");
                chooseAssignment(dialog); JComboBox<?> courses = named(dialog, "task-course", JComboBox.class);
                ok(courses.getItemCount() == 3 && named(dialog, "task-course-fields", JPanel.class).isVisible(), "course selection missing or duplicate");
                capture(dialog, "assignment-editor.png");
                named(dialog, "task-category", JComboBox.class).setSelectedItem(TaskCategory.TODO);
                ok(!named(dialog, "task-course-fields", JPanel.class).isVisible(), "todo did not hide course selector"); capture(dialog, "todo-editor.png");
            } finally { dialog.dispose(); }
        });
        test("assignment-save-keeps-raw-title-and-uses-planner-term-not-due-term", () -> {
            DeadlineDialog dialog = dialog(model(), null, true, DAY);
            try {
                chooseAssignment(dialog); all(dialog, JTextField.class).get(0).setText("연습문제 제출");
                named(dialog, "deadline-date", DatePicker.class).setDate(SECOND.start());
                dialog.getRootPane().getDefaultButton().doClick(); Deadline saved = result(dialog);
                ok(saved.title().equals("연습문제 제출") && saved.displayTitle().equals("[기초통계학] 연습문제 제출")
                        && saved.date().equals(SECOND.start()) && saved.plannerDate().equals(DAY), "saved wrong subject or dates");
            } finally { dialog.dispose(); }
        });
        test("assignment-must-explicitly-select-a-subject", () -> {
            DeadlineDialog dialog = dialog(model(), null, true, DAY);
            try {
                named(dialog, "task-category", JComboBox.class).setSelectedItem(TaskCategory.ASSIGNMENT);
                all(dialog, JTextField.class).get(0).setText("과제"); dialog.getRootPane().getDefaultButton().doClick();
                ok(result(dialog) == null && ((JLabel) field(dialog, "error")).getText().contains("과목"), "placeholder saved as a real subject");
            } finally { dialog.dispose(); }
        });
        test("changing-assignment-to-todo-removes-subject-prefix", () -> {
            DeadlineDialog dialog = dialog(model(), assignment("edit", true), true, DAY);
            try {
                named(dialog, "task-category", JComboBox.class).setSelectedItem(TaskCategory.TODO);
                dialog.getRootPane().getDefaultButton().doClick(); Deadline saved = result(dialog);
                ok(saved.taskCategory() == TaskCategory.TODO && saved.courseTitle().isEmpty() && saved.displayTitle().equals("연습문제 제출"), "todo retained subject");
            } finally { dialog.dispose(); }
        });
        test("empty-current-semester-shows-guidance-and-todo-still-saves", () -> {
            PlannerModel empty = new PlannerModel(); empty.putSemester(FIRST); DeadlineDialog dialog = dialog(empty, null, true, DAY);
            try {
                chooseAssignment(dialog); all(dialog, JTextField.class).get(0).setText("목표"); dialog.getRootPane().getDefaultButton().doClick();
                ok(result(dialog) == null && !named(dialog, "task-course", JComboBox.class).isEnabled()
                        && all(dialog, JLabel.class).stream().anyMatch(label -> label.getText().contains("수업을 먼저 등록")), "empty course list not explained");
                named(dialog, "task-category", JComboBox.class).setSelectedItem(TaskCategory.TODO); dialog.getRootPane().getDefaultButton().doClick();
                ok(result(dialog).taskCategory() == TaskCategory.TODO, "empty semester blocked a regular todo");
            } finally { dialog.dispose(); }
        });
        test("date-without-semester-does-not-offer-other-term-courses", () -> {
            DeadlineDialog dialog = dialog(model(), null, true, FIRST.end().plusDays(1));
            try {
                chooseAssignment(dialog); ok(named(dialog, "task-course", JComboBox.class).getItemCount() == 1
                        && all(dialog, JLabel.class).stream().anyMatch(label -> label.getText().contains("학기를 먼저 추가")), "other term courses leaked into vacation");
            } finally { dialog.dispose(); }
        });
        test("editing-completed-assignment-does-not-duplicate-prefix-or-lose-data", () -> {
            Deadline original = new Deadline("edit", "보고서", DAY.plusDays(3), "메모", true, DAY, TaskPriority.HIGH, DAY, true, TaskCategory.ASSIGNMENT, "기초통계학");
            DeadlineDialog dialog = dialog(model(), original, true, SECOND.start());
            try {
                ok(all(dialog, JTextField.class).get(0).getText().equals("보고서"), "editing input contains prefix");
                dialog.getRootPane().getDefaultButton().doClick(); ok(result(dialog).equals(original), "edit lost assignment or completion data");
            } finally { dialog.dispose(); }
        });
        test("editing-deleted-course-keeps-stored-subject", () -> {
            Deadline original = assignment("removed", true); DeadlineDialog dialog = dialog(new PlannerModel(), original, true, DAY);
            try { dialog.getRootPane().getDefaultButton().doClick(); ok(result(dialog).equals(original), "missing course blocked existing assignment edit"); }
            finally { dialog.dispose(); }
        });
        test("checklist-hides-category-and-keeps-goal-priority-note", () -> {
            DeadlineDialog dialog = dialog(model(), null, false, DAY);
            try {
                ok(all(dialog, JComboBox.class).stream().noneMatch(box -> "task-category".equals(box.getName()) || "task-course".equals(box.getName())), "checklist still has category or course controls");
                all(dialog, JTextField.class).get(0).setText("교재 읽기"); dialog.getRootPane().getDefaultButton().doClick();
                Deadline saved = result(dialog); ok(!saved.deadlineLinked() && saved.date().equals(DAY) && saved.displayTitle().equals("교재 읽기") && saved.taskCategory() == TaskCategory.TODO, "category changed checklist workflow");
            } finally { dialog.dispose(); }
        });
        test("month-planner-and-sidebar-use-same-formatted-title", () -> {
            PlannerModel model = model(); Deadline due = assignment("due", true), daily = assignment("daily", false); model.putDeadline(due); model.putDeadline(daily);
            CalendarPanel calendar = new CalendarPanel(model, date -> { }, date -> { }); calendar.refresh(due.date());
            ok(all(calendar, JLabel.class).stream().anyMatch(label -> due.displayTitle().equals(label.getText())), "month title missing prefix");
            DailyPlannerPanel planner = new DailyPlannerPanel(null, model); planner.refresh(DAY);
            ok(named(planner, "daily-task:daily", JCheckBox.class).getText().equals(daily.displayTitle())
                    && named(planner, "deadline:due", JButton.class).getText().contains(due.displayTitle()), "planner title missing prefix");
            SchedulePanel sidebar = new SchedulePanel(null, map, model); sidebar.refresh(DAY, List.of(), List.of());
            ok(named(sidebar.panel, "summary-task:due", JCheckBox.class).getText().equals(due.displayTitle()), "sidebar title missing prefix");
        });
        test("deadline-reminder-includes-course-prefix", () -> {
            PlannerModel model = model(); Deadline task = assignment("reminder", true); model.putDeadline(task);
            List<String> messages = new ArrayList<>(); new DeadlineReminderService(output.resolve("reminders.properties")).check(model, task.date(), notice -> messages.add(notice.message()));
            ok(messages.size() == 1 && messages.get(0).startsWith(task.displayTitle()), "reminder omitted subject");
        });
        test("main-frame-opens-editor-with-active-model-and-persists-category", () -> {
            Path home = Files.createTempDirectory(output, "main-frame-"); String oldHome = System.getProperty("campus.home"); System.setProperty("campus.home", home.toString());
            PlannerModel model = model(); MainFrame frame = null; AtomicReference<Throwable> failure = new AtomicReference<>();
            try {
                Path state = home.resolve("state.xml"); frame = new MainFrame(map, new RouteService(map), model, state); frame.addNotify(); frame.validate();
                javax.swing.Timer fill = new javax.swing.Timer(40, event -> {
                    for (Window window : Window.getWindows()) if (window instanceof DeadlineDialog dialog && dialog.isShowing()) {
                        ((javax.swing.Timer) event.getSource()).stop();
                        try { chooseAssignment(dialog); all(dialog, JTextField.class).get(0).setText("최종 과제 제출"); capture(dialog, "live-assignment-editor.png"); dialog.getRootPane().getDefaultButton().doClick(); ok(result(dialog) != null, "runtime editor rejected assignment"); }
                        catch (Throwable ex) { failure.set(ex); dialog.dispose(); }
                    }
                });
                fill.start(); try { frame.editDeadline(null, DAY, true); } finally { fill.stop(); }
                if (failure.get() != null) throw new AssertionError(failure.get());
                ok(model.deadlines().size() == 1 && PlannerStore.load(state).deadlines().get(0).displayTitle().equals("[기초통계학] 최종 과제 제출"), "runtime did not save subject from current model");
            } finally {
                if (frame != null) { frame.closeMapWorkspace(); frame.dispose(); }
                if (oldHome == null) System.clearProperty("campus.home"); else System.setProperty("campus.home", oldHome);
            }
        });
        test("deadline-reminders-follow-base-schedule-only", () -> {
            Path home = Files.createTempDirectory(output, "reminder-base-"); String oldHome = System.getProperty("campus.home"); System.setProperty("campus.home", home.toString());
            LocalDate tomorrow = PlannerTime.today().plusDays(1);
            PlannerModel friend = new PlannerModel(); friend.putDeadline(new Deadline("theirs", "친구과제", tomorrow, "", false));
            Profile profile = new ScheduleProfiles(home.resolve("friends")).importSchedule("테스트친구", friend);
            PlannerModel mine = new PlannerModel(); MainFrame frame = null;
            try {
                frame = new MainFrame(map, new RouteService(map), mine, home.resolve("state.xml")); frame.addNotify(); frame.validate();
                Field tray = NotificationCenter.class.getDeclaredField("tray"); tray.setAccessible(true); tray.set(field(frame, "notifications"), null); // 테스트 중 윈도우 토스트를 띄우지 않습니다.
                JLabel clock = (JLabel) field(field(frame, "timeTools"), "clock");
                Method apply = MainFrame.class.getDeclaredMethod("applyProfile", Profile.class); apply.setAccessible(true);
                apply.invoke(frame, profile);
                ok(!String.valueOf(clock.getToolTipText()).contains("친구과제"), "friend schedule deadline was notified");
                mine.putDeadline(new Deadline("mine", "내과제", tomorrow, "", false));
                Method check = MainFrame.class.getDeclaredMethod("checkReminders"); check.setAccessible(true);
                check.invoke(frame);
                ok(String.valueOf(clock.getToolTipText()).contains("내과제"), "base deadline not notified while another schedule is shown");
                ok(Files.notExists(home.resolve("friends").resolve(profile.id() + ".xml.reminders.properties")), "friend reminder ledger created");
            } finally {
                if (frame != null) { frame.closeMapWorkspace(); frame.dispose(); }
                if (oldHome == null) System.clearProperty("campus.home"); else System.setProperty("campus.home", oldHome);
            }
        });
        test("schedule-names-resembling-base-schedule-are-rejected", () -> {
            for (String name : List.of("기본 시간표", "기본시간표", " 기본 시간 표 ", "기본\t시간표"))
                ok(ScheduleProfiles.isReservedName(name), "reserved name accepted: " + name);
            for (String name : List.of("friend", "기본 시간표 2", "내 기본 시간표"))
                ok(!ScheduleProfiles.isReservedName(name), "normal name rejected: " + name);
            ScheduleProfiles profiles = new ScheduleProfiles(Files.createTempDirectory(output, "profile-names-"));
            try { profiles.importSchedule("기본시간표", new PlannerModel()); throw new AssertionError("spaced variant imported"); }
            catch (IllegalArgumentException expected) { }
            ok(profiles.all().isEmpty() && profiles.importSchedule("friend", new PlannerModel()).name().equals("friend"), "normal import failed");
        });
        test("schedule-profiles-rename-and-delete", () -> {
            Path dir = Files.createTempDirectory(output, "profile-manage-");
            ScheduleProfiles profiles = new ScheduleProfiles(dir);
            Profile a = profiles.importSchedule("후보 A", new PlannerModel()), b = profiles.importSchedule("후보 B", new PlannerModel());
            Profile renamed = profiles.rename(a, "  최종안 ");
            ok(renamed.id().equals(a.id()) && renamed.name().equals("최종안") && profiles.file(renamed).equals(profiles.file(a)), "rename moved file");
            ok(new ScheduleProfiles(dir).find("최종안") != null && new ScheduleProfiles(dir).find("후보 A") == null, "rename not saved");
            for (String bad : List.of("후보 b", "기본시간표", " ")) {
                try { profiles.rename(renamed, bad); throw new AssertionError("bad name accepted: " + bad); } catch (IllegalArgumentException expected) { }
            }
            ok(profiles.rename(renamed, "최종안").name().equals("최종안"), "same name rejected");
            Path ledger = dir.resolve(b.id() + ".xml.reminders.properties"); Files.writeString(ledger, "x=2026-01-01");
            profiles.delete(b);
            ok(Files.notExists(profiles.file(b)) && Files.notExists(ledger) && profiles.find("후보 B") == null, "delete left files");
            ok(new ScheduleProfiles(dir).all().stream().map(Profile::name).toList().equals(List.of("최종안")), "deleted schedule reloaded");
            try { profiles.rename(b, "다시"); throw new AssertionError("deleted schedule renamed"); } catch (IllegalArgumentException expected) { }
        });
        test("schedule-list-manage-menu-calls-rename-and-delete", () -> {
            ScheduleProfiles profiles = new ScheduleProfiles(Files.createTempDirectory(output, "profile-menu-"));
            Profile one = profiles.importSchedule("friend", new PlannerModel()), two = profiles.importSchedule("후보", new PlannerModel());
            List<String> calls = new ArrayList<>();
            campus.profiles.ScheduleListDialog list = new campus.profiles.ScheduleListDialog(null, p -> { }, () -> { }, () -> { },
                    p -> calls.add("rename:" + p.name()), p -> calls.add("delete:" + p.name()));
            try {
                list.refresh(profiles, null);
                List<JButton> manage = all(list.getContentPane(), JButton.class).stream().filter(button -> String.valueOf(button.getName()).startsWith("schedule-manage:")).toList();
                ok(manage.size() == 2, "manage buttons should exist only for named schedules");
                JPopupMenu menu = named(list.getContentPane(), "schedule-manage:" + two.id(), JButton.class).getComponentPopupMenu();
                ok(menu != null && all(list.getContentPane(), JButton.class).stream().anyMatch(button -> "후보".equals(button.getText()) && button.getComponentPopupMenu() == menu), "right-click menu missing");
                for (Component item : menu.getComponents()) if (item instanceof JMenuItem menuItem) menuItem.doClick();
                ok(calls.equals(List.of("rename:후보", "delete:후보")), "menu actions: " + calls);
            } finally { list.dispose(); }
        });
        test("main-frame-renames-and-deletes-shown-schedule", () -> {
            Path home = Files.createTempDirectory(output, "profile-frame-"); String oldHome = System.getProperty("campus.home"); System.setProperty("campus.home", home.toString());
            Profile created = new ScheduleProfiles(home.resolve("friends")).importSchedule("후보", new PlannerModel());
            MainFrame frame = null;
            try {
                frame = new MainFrame(map, new RouteService(map), new PlannerModel(), home.resolve("state.xml")); frame.addNotify(); frame.validate();
                ScheduleProfiles profiles = (ScheduleProfiles) field(frame, "profiles"); Profile profile = profiles.find("후보");
                Method apply = MainFrame.class.getDeclaredMethod("applyProfile", Profile.class); apply.setAccessible(true); apply.invoke(frame, profile);
                Method rename = MainFrame.class.getDeclaredMethod("renameSchedule", Profile.class, String.class); rename.setAccessible(true);
                rename.invoke(frame, profile, "최종안");
                ok(((JLabel) field(frame, "profileStatus")).getText().equals("현재 시간표 · 최종안"), "banner kept old name");
                Field unsaved = MainFrame.class.getDeclaredField("unsaved"); unsaved.setAccessible(true); unsaved.setBoolean(frame, true);
                Method persist = MainFrame.class.getDeclaredMethod("persist"); persist.setAccessible(true);
                ok((Boolean) persist.invoke(frame) && new ScheduleProfiles(home.resolve("friends")).find("최종안") != null, "later save restored old name");
                Method delete = MainFrame.class.getDeclaredMethod("deleteSchedule", Profile.class); delete.setAccessible(true);
                delete.invoke(frame, field(frame, "activeProfile"));
                ok(field(frame, "activeProfile") == null && !((JPanel) field(frame, "profileBanner")).isVisible(), "did not return to base schedule");
                ok(Files.notExists(profiles.file(created)) && profiles.all().isEmpty(), "schedule file not deleted");
            } finally {
                if (frame != null) { frame.closeMapWorkspace(); frame.dispose(); }
                if (oldHome == null) System.clearProperty("campus.home"); else System.setProperty("campus.home", oldHome);
            }
        });
        System.out.println("TOTAL PASS=" + passed + " FAIL=" + failed); System.exit(failed == 0 ? 0 : 1);
    }
}
