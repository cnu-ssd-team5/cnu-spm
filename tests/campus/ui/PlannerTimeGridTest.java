package campus.ui;

import campus.calendar.DeadlineDialog;
import campus.map.CampusMap;
import campus.map.RouteService;
import campus.model.PlannerModel;
import campus.model.PlannerModel.*;
import campus.model.PlannerModel.Event;
import campus.model.PlannerStore;
import campus.model.Semester;
import campus.timetable.TimePicker;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.*;
import java.nio.file.*;
import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.*;

/** 실제 입력·모델·XML·화면 배치를 함께 검사한다. 사용자 데이터는 사용하지 않는다. */
public final class PlannerTimeGridTest {
    private static final LocalDate DAY = LocalDate.of(2027, 3, 1);
    private static Path output;
    private static int passed, failed;
    private interface Check { void run() throws Exception; }
    private static void test(String name, Check check) throws Exception {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> { try { check.run(); } catch (Throwable ex) { failure.set(ex); } });
        if (failure.get() == null) { passed++; System.out.println("PASS " + name); }
        else { failed++; System.out.println("FAIL " + name); failure.get().printStackTrace(System.out); }
    }
    private static void ok(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    private static Object field(Object object, String name) throws Exception {
        Field field = object.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(object);
    }
    private static <T> List<T> all(Container root, Class<T> type) {
        List<T> result = new ArrayList<>();
        for (Component child : root.getComponents()) {
            if (type.isInstance(child)) result.add(type.cast(child));
            if (child instanceof Container container) result.addAll(all(container, type));
        }
        return result;
    }
    private static <T extends Component> T named(Container root, String name, Class<T> type) {
        return all(root, type).stream().filter(component -> name.equals(component.getName())).findFirst().orElseThrow();
    }
    private static Deadline task(String id, int start, int end) {
        return new Deadline(id, "자료구조 복습", DAY, "연습문제 3개 풀기", false, null, TaskPriority.HIGH,
                DAY, false, TaskCategory.TODO, "", TaskTime.ofMinutes(start, end));
    }
    private static Event lesson(String id, LocalTime start, LocalTime end, Semester term) {
        return new Event(id, "JAVA <실습>", "w1", start, end, Category.CLASS, DayOfWeek.MONDAY, null, "", "", "", term);
    }
    private static Point center(int cell) {
        return new Point(PlannerTimeGrid.LABEL_WIDTH + cell % 6 * 32 + 16, cell / 6 * PlannerTimeGrid.ROW_HEIGHT + 16);
    }
    private static void mouse(PlannerTimeGrid grid, int type, Point point, int clicks) {
        grid.dispatchEvent(new MouseEvent(grid, type, System.currentTimeMillis(),
                type == MouseEvent.MOUSE_DRAGGED ? InputEvent.BUTTON1_DOWN_MASK : 0, point.x, point.y,
                clicks, false, type == MouseEvent.MOUSE_DRAGGED ? MouseEvent.NOBUTTON : MouseEvent.BUTTON1));
    }
    private static void drag(PlannerTimeGrid grid, int first, int last) {
        int width = grid.getWidth() - PlannerTimeGrid.LABEL_WIDTH;
        Point start = new Point(PlannerTimeGrid.LABEL_WIDTH + (first % 6 * 2 + 1) * width / 12, first / 6 * PlannerTimeGrid.ROW_HEIGHT + 16);
        Point end = new Point(PlannerTimeGrid.LABEL_WIDTH + (last % 6 * 2 + 1) * width / 12, last / 6 * PlannerTimeGrid.ROW_HEIGHT + 16);
        mouse(grid, MouseEvent.MOUSE_PRESSED, start, 1);
        mouse(grid, MouseEvent.MOUSE_DRAGGED, end, 1);
        mouse(grid, MouseEvent.MOUSE_RELEASED, end, 1);
    }
    private static PlannerTimeGrid grid(PlannerModel model, List<TaskTime> ranges, List<Deadline> edited) {
        PlannerTimeGrid grid = new PlannerTimeGrid(ranges::add, edited::add);
        grid.setSize(228, 768); grid.refresh(model, DAY); return grid;
    }
    private static String tip(PlannerTimeGrid grid, int cell) {
        Point p = center(cell);
        return grid.getToolTipText(new MouseEvent(grid, MouseEvent.MOUSE_MOVED, 0, 0, p.x, p.y, 0, false));
    }
    private static BufferedImage paint(Component component) {
        BufferedImage image = new BufferedImage(component.getWidth(), component.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics(); component.printAll(g); g.dispose(); return image;
    }
    private static void capture(Component component, String name) throws Exception { ImageIO.write(paint(component), "png", output.resolve(name).toFile()); }
    private static DeadlineDialog dialog(Deadline original, TaskTime time) throws Exception {
        Constructor<DeadlineDialog> constructor = DeadlineDialog.class.getDeclaredConstructor(JFrame.class,
                PlannerModel.class, LocalDate.class, Deadline.class, boolean.class, TaskTime.class);
        constructor.setAccessible(true); return constructor.newInstance(null, new PlannerModel(), DAY, original, false, time);
    }
    private static Deadline result(DeadlineDialog dialog) throws Exception {
        DeadlineDialog.Result result = (DeadlineDialog.Result) field(dialog, "result"); return result == null ? null : result.deadline();
    }
    private static void rejects(String xml) throws Exception {
        Path file = Files.createTempFile(output, "invalid-", ".xml"); Files.writeString(file, xml);
        try { PlannerStore.load(file); throw new AssertionError("invalid time accepted"); } catch (java.io.IOException expected) { }
    }
    private interface EditAction { void apply(DeadlineDialog dialog) throws Exception; }
    private static void useEditor(Runnable trigger, EditAction action) {
        AtomicReference<Throwable> failure = new AtomicReference<>(); boolean[] opened = {false};
        javax.swing.Timer fill = new javax.swing.Timer(40, event -> {
            for (Window window : Window.getWindows()) if (window instanceof DeadlineDialog dialog && dialog.isShowing()) {
                ((javax.swing.Timer) event.getSource()).stop(); opened[0] = true;
                try { action.apply(dialog); } catch (Throwable ex) { failure.set(ex); dialog.dispose(); }
            }
        });
        javax.swing.Timer timeout = new javax.swing.Timer(4000, event -> {
            for (Window window : Window.getWindows()) if (window instanceof DeadlineDialog dialog && dialog.isShowing()) dialog.dispose();
        }); timeout.setRepeats(false); fill.start(); timeout.start();
        try { trigger.run(); } finally { fill.stop(); timeout.stop(); }
        ok(opened[0], "checklist editor did not open");
        if (failure.get() != null) throw new AssertionError(failure.get());
    }
    private static List<String> checklistIds(Container panel) {
        return all(panel, JCheckBox.class).stream().filter(box -> String.valueOf(box.getName()).startsWith("daily-task:"))
                .map(box -> box.getName().substring("daily-task:".length())).toList();
    }
    private static void showPlanner(MainFrame frame) throws Exception {
        Method method = MainFrame.class.getDeclaredMethod("showView", String.class, LocalDate.class);
        method.setAccessible(true); method.invoke(frame, "플래너", DAY); frame.validate();
    }
    public static void main(String[] args) throws Exception {
        output = Path.of(args[1]).toAbsolutePath().getParent().resolve("planner-time-grid"); Files.createDirectories(output);
        Theme.configureLookAndFeel();
        test("central-checklist-orders-pending-first-time-next-and-keeps-stable-ties", () -> {
            PlannerModel model = new PlannerModel(); model.putDeadline(task("doneLate", 1080, 1140)); model.toggleDeadline("doneLate");
            model.putDeadline(new Deadline("untimed", "시간 없는 목표", DAY, "", false, null, TaskPriority.HIGH, DAY, false));
            model.putDeadline(task("late", 660, 720)); model.putDeadline(task("early", 540, 600)); model.putDeadline(task("same", 540, 550));
            model.putDeadline(task("doneEarly", 480, 500)); model.toggleDeadline("doneEarly"); var stored = model.plannerTasks(DAY);
            DailyPlannerPanel planner = new DailyPlannerPanel(null, model); planner.refresh(DAY);
            ok(checklistIds(planner).equals(List.of("early", "same", "late", "untimed", "doneEarly", "doneLate")), "completion status, time, null-time or stable tie order wrong");
            ok(model.plannerTasks(DAY).equals(stored), "display sorting changed stored data order");
        });
        test("checking-and-unchecking-moves-goal-between-groups-and-survives-reload", () -> {
            Path home = Files.createTempDirectory(output, "completion-order-"); String oldHome = System.getProperty("campus.home"); System.setProperty("campus.home", home.toString()); MainFrame frame = null;
            try {
                PlannerModel model = new PlannerModel(); model.putDeadline(task("early", 540, 600)); model.putDeadline(task("late", 660, 720));
                model.putDeadline(new Deadline("untimed", "시간 없는 목표", DAY, "", false, null, TaskPriority.NORMAL, DAY, false)); Path state = home.resolve("planner.xml");
                CampusMap map = CampusMap.load(Path.of(args[0])); frame = new MainFrame(map, new RouteService(map), model, state); frame.addNotify(); showPlanner(frame);
                DailyPlannerPanel planner = (DailyPlannerPanel) field(frame, "dailyPlanner");
                named(planner, "daily-task:early", JCheckBox.class).doClick();
                ok(checklistIds(planner).equals(List.of("late", "untimed", "early")) && ((JLabel) field(planner, "taskCount")).getText().equals("1 / 3 완료"), "completed early goal did not move below pending untimed goal");
                frame.setCompletedTasksVisible(true);
                JPanel sidebar = named(frame, "summary-goals", JPanel.class);
                ok(all(sidebar, JCheckBox.class).stream().map(JCheckBox::getName).toList().equals(List.of("summary-task:late", "summary-task:untimed", "summary-task:early")), "sidebar and checklist orders differ");
                DailyPlannerPanel restored = new DailyPlannerPanel(null, PlannerStore.load(state)); restored.refresh(DAY);
                ok(checklistIds(restored).equals(List.of("late", "untimed", "early")), "completion order lost after reload");
                named(planner, "daily-task:early", JCheckBox.class).doClick();
                ok(checklistIds(planner).equals(List.of("early", "late", "untimed")) && ((JLabel) field(planner, "taskCount")).getText().equals("0 / 3 완료"), "uncheck did not restore time position");
                ok(!PlannerStore.load(state).plannerTasks(DAY).get(0).completed(), "reopened goal not saved");
            } finally { if (frame != null) { frame.closeMapWorkspace(); frame.dispose(); } if (oldHome == null) System.clearProperty("campus.home"); else System.setProperty("campus.home", oldHome); }
        });
        test("time-edit-reorders-immediately-but-completion-status-stays-first", () -> {
            Path home = Files.createTempDirectory(output, "edit-order-"); String oldHome = System.getProperty("campus.home"); System.setProperty("campus.home", home.toString()); MainFrame frame = null;
            try {
                PlannerModel model = new PlannerModel(); model.putDeadline(task("first", 540, 600)); model.putDeadline(task("second", 660, 720));
                model.putDeadline(new Deadline("untimed", "시간 없는 목표", DAY, "", false, null, TaskPriority.NORMAL, DAY, false)); Path state = home.resolve("planner.xml");
                CampusMap map = CampusMap.load(Path.of(args[0])); frame = new MainFrame(map, new RouteService(map), model, state); frame.addNotify(); showPlanner(frame);
                DailyPlannerPanel planner = (DailyPlannerPanel) field(frame, "dailyPlanner");
                useEditor(() -> named(planner, "daily-edit:first", JButton.class).doClick(), edit -> {
                    named(edit, "checklist-start", TimePicker.class).setTime(LocalTime.of(13, 0)); named(edit, "checklist-end", TimePicker.class).setTime(LocalTime.of(14, 0)); edit.getRootPane().getDefaultButton().doClick();
                });
                ok(checklistIds(planner).equals(List.of("second", "first", "untimed")), "edited time did not reorder checklist");
                named(planner, "daily-task:first", JCheckBox.class).doClick();
                useEditor(() -> named(planner, "daily-edit:first", JButton.class).doClick(), edit -> {
                    named(edit, "checklist-start", TimePicker.class).setTime(LocalTime.MIDNIGHT); named(edit, "checklist-end", TimePicker.class).setTime(LocalTime.of(0, 10)); edit.getRootPane().getDefaultButton().doClick();
                });
                ok(checklistIds(planner).equals(List.of("second", "untimed", "first")), "editing a completed goal moved it above pending goals");
                named(planner, "daily-task:first", JCheckBox.class).doClick();
                ok(checklistIds(planner).equals(List.of("first", "second", "untimed")) && model.plannerTasks(DAY).size() == 3, "unchecking edited goal did not restore order or duplicated data");
                DailyPlannerPanel restored = new DailyPlannerPanel(null, PlannerStore.load(state)); restored.refresh(DAY);
                ok(checklistIds(restored).equals(checklistIds(planner)), "edited sort order differs after reload");
            } finally { if (frame != null) { frame.closeMapWorkspace(); frame.dispose(); } if (oldHome == null) System.clearProperty("campus.home"); else System.setProperty("campus.home", oldHome); }
        });
        test("checklist-time-picker-offers-full-day-ten-minute-choices-and-disables-children", () -> {
            TimePicker start = new TimePicker(false, 0, 10), end = new TimePicker(true, 0, 10), legacy = new TimePicker(false);
            JComboBox<?> hours = (JComboBox<?>) field(start, "hour"), minutes = (JComboBox<?>) field(start, "minute");
            ok(hours.getItemCount() == 24 && hours.getItemAt(0).equals(0) && minutes.getItemCount() == 6 && minutes.getItemAt(5).equals(50), "wrong checklist range");
            ok(((JComboBox<?>) field(legacy, "hour")).getItemAt(0).equals(8) && ((JComboBox<?>) field(legacy, "minute")).getItemCount() == 12, "legacy timetable choices changed");
            end.setTime(LocalTime.MAX); ok(end.time().equals(LocalTime.MAX) && !((JComboBox<?>) field(end, "minute")).isEnabled(), "24:00 allows nonzero minute");
            start.setEnabled(false); ok(!hours.isEnabled() && !minutes.isEnabled(), "disabled picker still editable");
            start.setTime(LocalTime.of(1, 20)); ok(!minutes.isEnabled(), "setTime re-enabled disabled child");
            start.setEnabled(true); ok(hours.isEnabled() && minutes.isEnabled() && start.time().equals(LocalTime.of(1, 20)), "re-enable lost time");
        });
        test("checklist-edit-changes-all-fields-and-preserves-id-date-and-completion", () -> {
            PlannerModel model = new PlannerModel(); model.putDeadline(task("edit", 550, 620)); model.toggleDeadline("edit"); Deadline original = model.plannerTasks(DAY).get(0);
            DeadlineDialog dialog = dialog(original, original.plannedTime());
            try {
                ((JTextField) field(dialog, "title")).setText("수정된 목표"); ((JTextArea) field(dialog, "note")).setText("수정된 내용");
                named(dialog, "checklist-start", TimePicker.class).setTime(LocalTime.of(14, 30)); named(dialog, "checklist-end", TimePicker.class).setTime(LocalTime.of(15, 40));
                ((JComboBox<?>) field(dialog, "priority")).setSelectedItem(TaskPriority.LOW); named(dialog, "task-color:SKY", JToggleButton.class).doClick();
                dialog.getRootPane().getDefaultButton().doClick(); Deadline saved = result(dialog);
                ok(saved.id().equals(original.id()) && saved.plannerDate().equals(DAY) && saved.date().equals(DAY) && saved.completed()
                        && saved.completedOn().equals(original.completedOn()), "editing replaced identity, date or completion");
                ok(saved.title().equals("수정된 목표") && saved.note().equals("수정된 내용") && saved.priority() == TaskPriority.LOW
                        && saved.color() == TaskColor.SKY && saved.plannedTime().equals(TaskTime.ofMinutes(870, 940)), "edited fields lost");
                model.putDeadline(saved); ok(model.plannerTasks(DAY).size() == 1, "editing duplicated goal");
            } finally { dialog.dispose(); }
        });
        test("checklist-time-can-be-added-or-removed-without-changing-other-data", () -> {
            Deadline original = new Deadline("untimed", "시간 없는 목표", DAY, "원래 내용", false, null, TaskPriority.NORMAL, DAY, false);
            DeadlineDialog dialog = dialog(original, null); Deadline timed;
            try {
                JCheckBox enabled = named(dialog, "checklist-time-enabled", JCheckBox.class); ok(!enabled.isSelected(), "untimed goal enabled by default");
                enabled.doClick(); named(dialog, "checklist-start", TimePicker.class).setTime(LocalTime.of(23, 50)); named(dialog, "checklist-end", TimePicker.class).setTime(LocalTime.MAX);
                dialog.getRootPane().getDefaultButton().doClick(); timed = result(dialog); ok(timed.plannedTime().equals(TaskTime.ofMinutes(1430, 1440)), "midnight edit failed");
            } finally { dialog.dispose(); }
            dialog = dialog(timed, timed.plannedTime());
            try { named(dialog, "checklist-time-enabled", JCheckBox.class).doClick(); dialog.getRootPane().getDefaultButton().doClick(); ok(result(dialog).equals(original), "removing time changed goal data"); }
            finally { dialog.dispose(); }
        });
        test("checklist-edit-rejects-empty-reversed-and-off-grid-time-without-saving", () -> {
            Deadline original = task("invalid", 540, 600); DeadlineDialog dialog = dialog(original, original.plannedTime());
            try {
                for (LocalTime end : List.of(LocalTime.of(9, 0), LocalTime.of(8, 50))) {
                    named(dialog, "checklist-end", TimePicker.class).setTime(end); dialog.getRootPane().getDefaultButton().doClick();
                    ok(result(dialog) == null && ((JLabel) field(dialog, "error")).getText().contains("종료"), "invalid end saved");
                }
                named(dialog, "checklist-start", TimePicker.class).setTime(LocalTime.of(9, 5)); named(dialog, "checklist-end", TimePicker.class).setTime(LocalTime.of(10, 0));
                dialog.getRootPane().getDefaultButton().doClick(); ok(result(dialog) == null, "off-grid time saved");
            } finally { dialog.dispose(); }
        });
        test("sidebar-modify-button-cancels-or-updates-existing-goal-and-persists-time", () -> {
            Path home = Files.createTempDirectory(output, "sidebar-edit-"); String oldHome = System.getProperty("campus.home"); System.setProperty("campus.home", home.toString()); MainFrame frame = null;
            try {
                PlannerModel model = new PlannerModel(); Deadline original = task("goal", 540, 600); model.putDeadline(original);
                Path state = home.resolve("planner.xml"); PlannerStore.save(state, model); CampusMap map = CampusMap.load(Path.of(args[0]));
                frame = new MainFrame(map, new RouteService(map), model, state); frame.addNotify(); showPlanner(frame); MainFrame host = frame;
                useEditor(() -> named(host, "summary-edit:goal", JButton.class).doClick(), edit -> {
                    ((JTextField) field(edit, "title")).setText("취소할 수정"); named(edit, "checklist-end", TimePicker.class).setTime(LocalTime.of(11, 0));
                    all(edit, JButton.class).stream().filter(button -> "취소".equals(button.getText())).findFirst().orElseThrow().doClick();
                });
                ok(model.plannerTasks(DAY).equals(List.of(original)) && PlannerStore.load(state).plannerTasks(DAY).equals(List.of(original)), "cancel altered data");
                useEditor(() -> named(host, "summary-edit:goal", JButton.class).doClick(), edit -> {
                    ok(((JTextField) field(edit, "title")).getText().equals(original.title()), "opened wrong goal");
                    ((JTextField) field(edit, "title")).setText("오른쪽에서 수정한 목표");
                    named(edit, "checklist-start", TimePicker.class).setTime(LocalTime.of(13, 0)); named(edit, "checklist-end", TimePicker.class).setTime(LocalTime.of(14, 30));
                    named(edit, "task-color:MINT", JToggleButton.class).doClick();
                    edit.addNotify(); edit.validate(); capture(edit.getContentPane(), "checklist-edit.png"); edit.getRootPane().getDefaultButton().doClick();
                });
                Deadline saved = PlannerStore.load(state).plannerTasks(DAY).get(0);
                ok(model.plannerTasks(DAY).size() == 1 && saved.id().equals(original.id()) && saved.title().equals("오른쪽에서 수정한 목표")
                        && saved.plannedTime().equals(TaskTime.ofMinutes(780, 870)) && saved.color() == TaskColor.MINT, "sidebar edit not persisted");
                ok(named(frame, "summary-time:goal", JLabel.class).getText().equals("13:00–14:30"), "sidebar time not refreshed");
                DailyPlannerPanel planner = (DailyPlannerPanel) field(frame, "dailyPlanner");
                ok(named(planner, "daily-task:goal", JCheckBox.class).getText().equals(saved.title()), "central checklist stale");
                PlannerTimeGrid grid = named(planner, "planner-time-grid", PlannerTimeGrid.class);
                ok(tip(grid, 78).contains(saved.title()) && !tip(grid, 54).contains(saved.title()), "grid did not move edited range");
            } finally { if (frame != null) { frame.closeMapWorkspace(); frame.dispose(); } if (oldHome == null) System.clearProperty("campus.home"); else System.setProperty("campus.home", oldHome); }
        });
        test("central-edit-button-and-grid-double-click-update-the-same-checklist", () -> {
            Path home = Files.createTempDirectory(output, "central-edit-"); String oldHome = System.getProperty("campus.home"); System.setProperty("campus.home", home.toString()); MainFrame frame = null;
            try {
                PlannerModel model = new PlannerModel(); model.putDeadline(task("goal", 540, 600)); Path state = home.resolve("planner.xml");
                CampusMap map = CampusMap.load(Path.of(args[0])); frame = new MainFrame(map, new RouteService(map), model, state); frame.addNotify(); showPlanner(frame);
                DailyPlannerPanel planner = (DailyPlannerPanel) field(frame, "dailyPlanner"); JCheckBox goal = named(planner, "daily-task:goal", JCheckBox.class);
                JButton centralEdit = all((Container) goal.getParent(), JButton.class).stream().filter(button -> "수정".equals(button.getText())).findFirst().orElseThrow();
                useEditor(centralEdit::doClick, edit -> { ((JTextArea) field(edit, "note")).setText("중앙에서 수정"); edit.getRootPane().getDefaultButton().doClick(); });
                ok(PlannerStore.load(state).plannerTasks(DAY).get(0).note().equals("중앙에서 수정"), "central edit not persisted");
                PlannerTimeGrid grid = named(planner, "planner-time-grid", PlannerTimeGrid.class);
                useEditor(() -> mouse(grid, MouseEvent.MOUSE_CLICKED, center(54), 2), edit -> {
                    named(edit, "checklist-start", TimePicker.class).setTime(LocalTime.of(23, 50)); named(edit, "checklist-end", TimePicker.class).setTime(LocalTime.MAX);
                    edit.getRootPane().getDefaultButton().doClick();
                });
                ok(model.plannerTasks(DAY).size() == 1 && PlannerStore.load(state).plannerTasks(DAY).get(0).plannedTime().equals(TaskTime.ofMinutes(1430, 1440)), "double-click edited wrong item or lost midnight time");
            } finally { if (frame != null) { frame.closeMapWorkspace(); frame.dispose(); } if (oldHome == null) System.clearProperty("campus.home"); else System.setProperty("campus.home", oldHome); }
        });
        test("sidebar-separates-daily-goals-and-upcoming-deadlines-with-counts", () -> {
            PlannerModel model = new PlannerModel(); model.putDeadline(task("goal", 540, 600));
            model.putDeadline(new Deadline("due", "제출", DAY.plusDays(2), "", false));
            SchedulePanel sidebar = new SchedulePanel(null, null, model); sidebar.refresh(DAY, List.of(), List.of());
            JPanel goals = named(sidebar.panel, "summary-goals", JPanel.class), deadlines = named(sidebar.panel, "summary-deadlines", JPanel.class);
            ok(named(goals, "summary-task:goal", JCheckBox.class) != null && named(deadlines, "summary-task:due", JCheckBox.class) != null, "task in wrong group");
            ok(all(goals, JCheckBox.class).size() == 1 && all(deadlines, JCheckBox.class).size() == 1
                    && named(goals, "summary-goals-title", JLabel.class).getText().endsWith("1")
                    && named(deadlines, "summary-deadlines-title", JLabel.class).getText().endsWith("1"), "duplicate task or wrong count");
            ok(named(goals, "summary-time:goal", JLabel.class).getText().equals("09:00–10:00"), "goal time missing");
        });
        test("sidebar-goals-sort-by-time-then-untimed-and-deadlines-by-due-date", () -> {
            PlannerModel model = new PlannerModel(); model.putDeadline(task("late", 660, 720));
            model.putDeadline(new Deadline("untimed", "시간 미지정", DAY, "", false, null, TaskPriority.NORMAL, DAY, false)); model.putDeadline(task("early", 540, 600));
            model.putDeadline(new Deadline("far", "다음 마감", DAY.plusDays(3), "", false)); model.putDeadline(new Deadline("near", "가까운 마감", DAY.plusDays(1), "", false));
            SchedulePanel sidebar = new SchedulePanel(null, null, model); sidebar.refresh(DAY, List.of(), List.of());
            ok(all(named(sidebar.panel, "summary-goals", JPanel.class), JCheckBox.class).stream().map(JCheckBox::getName).toList()
                    .equals(List.of("summary-task:early", "summary-task:late", "summary-task:untimed")), "wrong goal order");
            ok(all(named(sidebar.panel, "summary-deadlines", JPanel.class), JCheckBox.class).stream().map(JCheckBox::getName).toList()
                    .equals(List.of("summary-task:near", "summary-task:far")), "wrong due order");
        });
        test("shared-completed-filter-and-date-context-keep-group-membership", () -> {
            PlannerModel model = new PlannerModel(); model.putDeadline(task("goal", 540, 600)); model.toggleDeadline("goal");
            model.putDeadline(new Deadline("due", "마감", DAY.plusDays(2), "", true, DAY));
            SchedulePanel sidebar = new SchedulePanel(null, null, model); sidebar.refresh(DAY, List.of(), List.of());
            ok(all(named(sidebar.panel, "summary-goals", JPanel.class), JCheckBox.class).isEmpty()
                    && all(named(sidebar.panel, "summary-deadlines", JPanel.class), JCheckBox.class).isEmpty(), "completed tasks shown by default");
            sidebar.setCompletedTasksVisible(true);
            ok(named(sidebar.panel, "summary-goals-title", JLabel.class).getText().endsWith("1") && named(sidebar.panel, "summary-deadlines-title", JLabel.class).getText().endsWith("1"), "filter did not restore groups");
            sidebar.refresh(DAY.plusDays(1), List.of(), List.of());
            ok(all(named(sidebar.panel, "summary-goals", JPanel.class), JCheckBox.class).isEmpty()
                    && named(sidebar.panel, "summary-task:due", JCheckBox.class) != null, "daily goal leaked or future deadline lost");
            sidebar.refresh(DAY.plusDays(3), List.of(), List.of());
            ok(all(named(sidebar.panel, "summary-deadlines", JPanel.class), JCheckBox.class).isEmpty(), "expired deadline remains");
            sidebar.setScheduleContext(null, new PlannerModel()); sidebar.refresh(DAY, List.of(), List.of());
            ok(all(sidebar.panel, JCheckBox.class).stream().noneMatch(box -> String.valueOf(box.getName()).startsWith("summary-task:")), "old profile leaked");
        });
        test("priority-badges-match-chosen-pastel-with-legible-outline", () -> {
            for (TaskColor color : TaskColor.values()) {
                PlannerModel model = new PlannerModel(); model.putDeadline(new Deadline("badge", "목표", DAY, "", false, null,
                        TaskPriority.HIGH, DAY, false, TaskCategory.TODO, "", null, color));
                DailyPlannerPanel panel = new DailyPlannerPanel(null, model); panel.refresh(DAY);
                JLabel badge = named(panel, "task-priority:badge", JLabel.class); badge.setSize(badge.getPreferredSize()); BufferedImage image = paint(badge);
                ok(image.getRGB(9, 6) == new Color(color.rgb()).getRGB() && image.getRGB(badge.getWidth() / 2, 3) != new Color(color.rgb()).getRGB(), "badge uses priority color instead of chosen color: " + color);
                ok(badge.getText().contains("높음"), "priority rank disappeared");
            }
        });
        test("same-color-neighboring-goals-have-separate-closed-outlines", () -> {
            PlannerModel model = new PlannerModel(); model.putDeadline(task("first", 540, 560)); model.putDeadline(task("second", 560, 580));
            PlannerTimeGrid grid = grid(model, new ArrayList<>(), new ArrayList<>()); BufferedImage image = paint(grid);
            Color border = Theme.pastelOutline(new Color(TaskColor.PINK.rgb())); int y = 9 * PlannerTimeGrid.ROW_HEIGHT;
            ok(image.getRGB(PlannerTimeGrid.LABEL_WIDTH + 2 * 32 - 1, y + 12) == border.getRGB()
                    && image.getRGB(PlannerTimeGrid.LABEL_WIDTH + 2 * 32 + 1, y + 12) == border.getRGB(), "adjacent goals merge visually");
            ok(image.getRGB(center(54).x, center(54).y) == new Color(TaskColor.PINK.rgb()).getRGB(), "outline replaced pastel fill");
        });
        test("multi-hour-goal-has-one-continuous-outer-outline", () -> {
            PlannerModel model = new PlannerModel();
            Deadline span = new Deadline("span", "하나의 목표", DAY, "", false, null, TaskPriority.NORMAL,
                    DAY, false, TaskCategory.TODO, "", TaskTime.ofMinutes(780, 870), TaskColor.PEACH);
            model.putDeadline(span); PlannerTimeGrid grid = grid(model, new ArrayList<>(), new ArrayList<>());
            BufferedImage image = paint(grid); Color border = Theme.pastelOutline(new Color(span.color().rgb()));
            int seam = 14 * PlannerTimeGrid.ROW_HEIGHT;
            ok(image.getRGB(center(84).x, seam) != border.getRGB(), "same goal still outlined separately at the hour boundary");
            ok(image.getRGB(center(82).x, seam - 1) == border.getRGB(), "outer step of L-shaped goal has no border");
            ok(image.getRGB(PlannerTimeGrid.LABEL_WIDTH + 3 * 32 - 1, seam + 16) == border.getRGB(), "last partial hour not enclosed");
            ok(image.getRGB(center(86).x, center(86).y) == new Color(span.color().rgb()).getRGB()
                    && image.getRGB(center(87).x, center(87).y) == grid.getBackground().getRGB(), "outline includes unselected time");
            JPanel preview = new JPanel(new BorderLayout(0, 8)); preview.setBackground(Theme.BACKGROUND);
            preview.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
            preview.add(Theme.heading("하나의 목표 · 13:00–14:30", 14), BorderLayout.NORTH);
            JScrollPane scroll = grid.scrollPane(); preview.add(scroll, BorderLayout.CENTER);
            preview.setSize(280, 264); preview.addNotify(); preview.validate();
            scroll.getViewport().setViewPosition(new Point(0, 12 * PlannerTimeGrid.ROW_HEIGHT));
            capture(preview, "continuous-outline.png"); preview.removeNotify();
        });
        test("palette-has-eight-distinct-pastels-with-one-selected-button", () -> {
            ok(TaskColor.values().length == 8 && java.util.Arrays.stream(TaskColor.values()).map(TaskColor::rgb).distinct().count() == 8, "palette size or duplicate color");
            TaskColorPicker picker = new TaskColorPicker(TaskColor.SKY);
            for (TaskColor color : TaskColor.values()) {
                JToggleButton button = named(picker, "task-color:" + color.name(), JToggleButton.class); button.doClick();
                ok(picker.selectedColor() == color && all(picker, JToggleButton.class).stream().filter(JToggleButton::isSelected).count() == 1
                        && button.getAccessibleContext().getAccessibleName().contains(color.toString()), "swatch selection or accessible name wrong");
            }
        });
        test("every-color-survives-xml-profile-shared-import-and-completion", () -> {
            PlannerModel model = new PlannerModel(); int index = 0;
            for (TaskColor color : TaskColor.values()) model.putDeadline(new Deadline("color" + index++, color.toString(), DAY, "메모", false, null,
                    TaskPriority.HIGH, DAY, false, TaskCategory.TODO, "", TaskTime.ofMinutes(600, 610), color));
            Path file = output.resolve("colors.xml"), shared = output.resolve("colors-shared.xml"), profile = output.resolve("colors-profile.xml");
            PlannerStore.save(file, model); PlannerStore.saveSharedSchedule(shared, model);
            PlannerStore.saveProfileSchedule(profile, new PlannerStore.NamedSchedule("색상", model));
            for (PlannerModel restored : List.of(PlannerStore.load(file), PlannerStore.load(shared), PlannerStore.loadProfileSchedule(profile).model()))
                ok(restored.plannerTasks(DAY).equals(model.plannerTasks(DAY)), "export or load lost color");
            PlannerModel target = new PlannerModel(); target.putDeadline(task("color0", 600, 620)); target.mergeFrom(model); target.mergeFrom(model);
            ok(target.plannerTasks(DAY).size() == 9 && target.plannerTasks(DAY).stream().anyMatch(item -> item.color() == TaskColor.SAND), "import lost or duplicated color");
            model.toggleDeadline("color4"); ok(model.plannerTasks(DAY).get(4).color() == TaskColor.SKY, "completion reset chosen color");
            model.toggleDeadline("color4"); ok(model.plannerTasks(DAY).get(4).color() == TaskColor.SKY, "reopening reset chosen color");
        });
        test("legacy-v7-defaults-color-and-invalid-color-is-rejected", () -> {
            Path file = output.resolve("v7.xml"); Files.writeString(file, "<campus-planner version='7'><deadlines><deadline id='old' title='목표' date='2027-03-01' priority='LOW' deadlineLinked='false' plannedStart='09:00' plannedEnd='10:00'/></deadlines></campus-planner>");
            Deadline old = PlannerStore.load(file).plannerTasks(DAY).get(0);
            ok(old.color() == TaskColor.MINT && old.plannedTime().equals(TaskTime.ofMinutes(540, 600)), "legacy color or time wrong");
            rejects("<campus-planner version='8'><deadlines><deadline id='bad' title='목표' date='2027-03-01' color='BAD'/></deadlines></campus-planner>");
        });
        test("chosen-grid-color-is-independent-of-priority-and-restores-after-completion", () -> {
            for (TaskColor color : TaskColor.values()) {
                PlannerModel model = new PlannerModel(); Deadline task = new Deadline("color", "목표", DAY, "", false, null,
                        TaskPriority.HIGH, DAY, false, TaskCategory.TODO, "", TaskTime.ofMinutes(540, 550), color);
                model.putDeadline(task); PlannerTimeGrid grid = grid(model, new ArrayList<>(), new ArrayList<>()); Point p = center(54);
                ok(paint(grid).getRGB(p.x, p.y) == new Color(color.rgb()).getRGB(), "grid ignored chosen color " + color);
                model.toggleDeadline("color"); grid.refresh(model, DAY); ok(paint(grid).getRGB(p.x, p.y) == new Color(0xE6E9ED).getRGB(), "completion not muted");
                model.toggleDeadline("color"); grid.refresh(model, DAY); ok(paint(grid).getRGB(p.x, p.y) == new Color(color.rgb()).getRGB(), "reopen did not restore color");
            }
        });
        test("editor-saves-chosen-color-and-retains-it-when-priority-changes", () -> {
            DeadlineDialog dialog = dialog(null, TaskTime.ofMinutes(550, 620));
            try {
                ((JTextField) field(dialog, "title")).setText("알고리즘 복습");
                named(dialog, "task-color:SKY", JToggleButton.class).doClick();
                ((JComboBox<?>) field(dialog, "priority")).setSelectedItem(TaskPriority.LOW);
                dialog.addNotify(); dialog.validate(); capture(dialog.getContentPane(), "color-editor.png");
                dialog.getRootPane().getDefaultButton().doClick(); Deadline saved = result(dialog);
                ok(saved.color() == TaskColor.SKY && saved.priority() == TaskPriority.LOW, "color tied to priority");
                DeadlineDialog edit = dialog(saved, saved.plannedTime());
                try { ok(named(edit, "task-color:SKY", JToggleButton.class).isSelected(), "edit lost selection");
                    edit.getRootPane().getDefaultButton().doClick(); ok(result(edit).equals(saved), "edit reset metadata");
                } finally { edit.dispose(); }
            } finally { dialog.dispose(); }
        });
        test("ten-minute-range-supports-whole-day-and-midnight-end", () -> {
            ok(TaskTime.ofMinutes(0, 1440).endMinute() == 1440 && TaskTime.ofMinutes(1430, 1440).end().equals(LocalTime.MAX), "24:00 lost");
            ok(PlannerTimeGrid.range(61, 55).equals(TaskTime.ofMinutes(550, 620)), "reverse or inclusive last cell wrong");
        });
        test("rejects-invalid-step-empty-reversed-and-linked-time", () -> {
            for (int[] times : new int[][]{{1, 20}, {10, 21}, {10, 10}, {20, 10}, {-10, 10}, {0, 1450}}) {
                try { TaskTime.ofMinutes(times[0], times[1]); throw new AssertionError("invalid range accepted"); } catch (IllegalArgumentException expected) { }
            }
            try { new TaskTime(LocalTime.of(9, 0, 1), LocalTime.of(10, 0)); throw new AssertionError("seconds accepted"); } catch (IllegalArgumentException expected) { }
            try { new Deadline("bad", "목표", DAY, "", false, null, TaskPriority.NORMAL, DAY, true, TaskCategory.TODO, "", TaskTime.ofMinutes(0, 10)); throw new AssertionError("linked time accepted"); }
            catch (IllegalArgumentException expected) { }
        });
        test("completion-and-reopen-preserve-planned-time-and-note", () -> {
            PlannerModel model = new PlannerModel(); Deadline original = task("one", 550, 620); model.putDeadline(original);
            model.toggleDeadline("one"); ok(model.plannerTasks(DAY).get(0).plannedTime().equals(original.plannedTime()), "completion erased time");
            model.toggleDeadline("one"); ok(model.plannerTasks(DAY).equals(List.of(original)), "reopen changed task");
        });
        test("xml-roundtrip-preserves-timed-untimed-order-and-midnight", () -> {
            PlannerModel model = new PlannerModel(); model.putDeadline(task("one", 550, 620)); model.putDeadline(task("night", 1430, 1440));
            model.putDeadline(new Deadline("old", "시간 없는 목표", DAY, "", false, null, TaskPriority.LOW, DAY, false));
            Path file = output.resolve("roundtrip.xml"); PlannerStore.save(file, model);
            ok(PlannerStore.load(file).plannerTasks(DAY).equals(model.plannerTasks(DAY)), "roundtrip changed tasks");
            ok(Files.readString(file).contains("version=\"8\""), "wrong schema version");
        });
        test("shared-and-profile-exports-preserve-time", () -> {
            PlannerModel model = new PlannerModel(); model.putDeadline(task("one", 540, 600));
            Path file = output.resolve("shared.xml"), profile = output.resolve("profile.xml");
            PlannerStore.saveSharedSchedule(file, model); PlannerStore.saveProfileSchedule(profile, new PlannerStore.NamedSchedule("후보", model));
            ok(PlannerStore.load(file).plannerTasks(DAY).equals(model.plannerTasks(DAY))
                    && PlannerStore.loadProfileSchedule(profile).model().plannerTasks(DAY).equals(model.plannerTasks(DAY)), "export erased time");
        });
        test("id-collision-merge-keeps-times-and-reimport-is-idempotent", () -> {
            PlannerModel source = new PlannerModel(), target = new PlannerModel(); source.putDeadline(task("same", 540, 600)); target.putDeadline(task("same", 600, 660));
            target.mergeFrom(source); target.mergeFrom(source);
            ok(target.plannerTasks(DAY).size() == 2 && target.plannerTasks(DAY).stream().anyMatch(item -> item.plannedTime().startMinute() == 540), "merge duplicated or lost time");
        });
        test("old-v6-checklist-still-loads-without-time", () -> {
            Path file = output.resolve("legacy.xml"); Files.writeString(file, "<campus-planner version='6'><deadlines><deadline id='old' title='목표' date='2027-03-01' deadlineLinked='false'/></deadlines></campus-planner>");
            ok(PlannerStore.load(file).plannerTasks(DAY).get(0).plannedTime() == null, "old task acquired time");
        });
        test("invalid-and-partial-time-metadata-rejected-without-overwrite", () -> {
            for (String attrs : List.of("plannedStart='09:00'", "plannedEnd='10:00'", "plannedStart='09:05' plannedEnd='10:00'", "plannedStart='10:00' plannedEnd='09:00'"))
                rejects("<campus-planner version='7'><deadlines><deadline id='bad' title='목표' date='2027-03-01' deadlineLinked='false' " + attrs + "/></deadlines></campus-planner>");
        });
        test("cell-mapping-respects-boundaries-labels-and-outside", () -> {
            PlannerTimeGrid grid = grid(new PlannerModel(), new ArrayList<>(), new ArrayList<>());
            for (int i = 0; i < 144; i++) ok(grid.cellAt(center(i), false) == i, "wrong cell " + i);
            ok(grid.cellAt(new Point(0, 0), false) == -1 && grid.cellAt(new Point(228, 768), false) == -1
                    && grid.cellAt(new Point(-100, -100), true) == 0 && grid.cellAt(new Point(999, 9999), true) == 143, "outside mapping wrong");
        });
        test("drag-across-hour-creates-one-range-without-copying-schedule", () -> {
            PlannerModel model = new PlannerModel(); List<TaskTime> ranges = new ArrayList<>(); PlannerTimeGrid grid = grid(model, ranges, new ArrayList<>());
            drag(grid, 55, 61); ok(ranges.equals(List.of(TaskTime.ofMinutes(550, 620))) && model.events().isEmpty() && model.plannerTasks(DAY).isEmpty(), "drag changed model before save or range wrong");
        });
        test("reverse-drag-and-same-cell-drag-snap-to-ten-minutes", () -> {
            List<TaskTime> ranges = new ArrayList<>(); PlannerTimeGrid grid = grid(new PlannerModel(), ranges, new ArrayList<>());
            drag(grid, 61, 55);
            Point p = center(54); mouse(grid, MouseEvent.MOUSE_PRESSED, p, 1); mouse(grid, MouseEvent.MOUSE_DRAGGED, new Point(p.x + 5, p.y), 1); mouse(grid, MouseEvent.MOUSE_RELEASED, p, 1);
            ok(ranges.equals(List.of(TaskTime.ofMinutes(550, 620), TaskTime.ofMinutes(540, 550))), "snap or reverse failed");
        });
        test("click-alone-and-escape-during-drag-do-not-create-task", () -> {
            List<TaskTime> ranges = new ArrayList<>(); PlannerTimeGrid grid = grid(new PlannerModel(), ranges, new ArrayList<>());
            mouse(grid, MouseEvent.MOUSE_PRESSED, center(54), 1); mouse(grid, MouseEvent.MOUSE_RELEASED, center(54), 1);
            mouse(grid, MouseEvent.MOUSE_PRESSED, center(54), 1); mouse(grid, MouseEvent.MOUSE_DRAGGED, center(60), 1);
            grid.getActionMap().get("cancel-selection").actionPerformed(new ActionEvent(grid, 0, "")); mouse(grid, MouseEvent.MOUSE_RELEASED, center(60), 1);
            ok(ranges.isEmpty(), "click or canceled drag created task");
        });
        test("last-cell-and-clamped-drag-end-at-24-not-next-day", () -> {
            List<TaskTime> ranges = new ArrayList<>(); PlannerTimeGrid grid = grid(new PlannerModel(), ranges, new ArrayList<>());
            mouse(grid, MouseEvent.MOUSE_PRESSED, center(143), 1); mouse(grid, MouseEvent.MOUSE_DRAGGED, new Point(500, 1000), 1); mouse(grid, MouseEvent.MOUSE_RELEASED, new Point(500, 1000), 1);
            ok(ranges.equals(List.of(TaskTime.ofMinutes(1430, 1440))), "last cell rolled day");
        });
        test("schedule-is-faint-and-exact-end-does-not-shade-next-cell", () -> {
            PlannerModel model = new PlannerModel(); model.putEvent(lesson("class", LocalTime.of(9, 0), LocalTime.of(9, 20), null));
            PlannerTimeGrid grid = grid(model, new ArrayList<>(), new ArrayList<>()); BufferedImage image = paint(grid);
            ok(image.getRGB(center(54).x, center(54).y) == new Color(0xE9EFF9).getRGB() && image.getRGB(center(56).x, center(56).y) == grid.getBackground().getRGB(), "busy shading boundary wrong");
            ok(tip(grid, 54).contains("JAVA &lt;실습&gt;") && !tip(grid, 56).contains("JAVA"), "tooltip boundary or HTML escape wrong");
        });
        test("cancellations-semester-boundaries-and-date-changes-refresh-shading", () -> {
            PlannerModel model = new PlannerModel(); Semester term = new Semester("term", "1학기", DAY, DAY.plusDays(6));
            model.putEvent(lesson("class", LocalTime.of(9, 0), LocalTime.of(10, 0), term)); PlannerTimeGrid grid = grid(model, new ArrayList<>(), new ArrayList<>());
            ok(tip(grid, 54).contains("JAVA"), "term start missing"); model.toggleCancellation("class", DAY); grid.refresh(model, DAY); ok(!tip(grid, 54).contains("JAVA"), "canceled class shaded");
            grid.refresh(model, DAY.plusDays(7)); ok(!tip(grid, 54).contains("JAVA"), "expired term shaded");
        });
        test("chosen-task-color-and-completion-refresh-with-date-context", () -> {
            PlannerModel model = new PlannerModel(); model.putDeadline(task("goal", 540, 600)); PlannerTimeGrid grid = grid(model, new ArrayList<>(), new ArrayList<>());
            Point p = center(54); int active = paint(grid).getRGB(p.x, p.y); model.toggleDeadline("goal"); grid.refresh(model, DAY);
            ok(paint(grid).getRGB(p.x, p.y) != active && tip(grid, 54).contains("목표"), "completed task not updated");
            grid.refresh(new PlannerModel(), DAY); ok(!tip(grid, 54).contains("목표"), "old profile leaked");
            grid.refresh(model, DAY.plusDays(1)); ok(!tip(grid, 54).contains("목표"), "task leaked into next day");
        });
        test("double-click-edits-goal-and-empty-cell-adds-ten-minutes", () -> {
            PlannerModel model = new PlannerModel(); Deadline goal = task("goal", 540, 600); model.putDeadline(goal);
            List<TaskTime> ranges = new ArrayList<>(); List<Deadline> edits = new ArrayList<>(); PlannerTimeGrid grid = grid(model, ranges, edits);
            mouse(grid, MouseEvent.MOUSE_CLICKED, center(54), 2); mouse(grid, MouseEvent.MOUSE_CLICKED, center(61), 2);
            ok(edits.equals(List.of(goal)) && ranges.equals(List.of(TaskTime.ofMinutes(610, 620))), "double click wrong target");
        });
        test("goal-can-overlap-class-without-editing-existing-event", () -> {
            PlannerModel model = new PlannerModel(); Event event = lesson("class", LocalTime.of(9, 0), LocalTime.of(10, 0), null); model.putEvent(event); model.putDeadline(task("goal", 540, 600));
            List<TaskTime> ranges = new ArrayList<>(); PlannerTimeGrid grid = grid(model, ranges, new ArrayList<>()); drag(grid, 54, 59);
            ok(ranges.size() == 1 && tip(grid, 54).contains("시간표") && tip(grid, 54).contains("목표") && model.events().equals(List.of(event)), "goal overwrote class");
        });
        test("timed-checklist-dialog-edits-goal-time-priority-color-and-note", () -> {
            DeadlineDialog dialog = dialog(null, TaskTime.ofMinutes(550, 620));
            try {
                ok(all(dialog, DatePicker.class).isEmpty() && all(dialog, JComboBox.class).stream().noneMatch(box -> "task-category".equals(box.getName()) || "task-course".equals(box.getName())), "checklist has extra category/date fields");
                ((JTextField) field(dialog, "title")).setText("알고리즘 복습"); ((JTextArea) field(dialog, "note")).setText("그래프 문제 풀기");
                ((JComboBox<?>) field(dialog, "priority")).setSelectedItem(TaskPriority.LOW); dialog.getRootPane().getDefaultButton().doClick();
                Deadline saved = result(dialog); ok(saved.title().equals("알고리즘 복습") && saved.note().equals("그래프 문제 풀기") && saved.priority() == TaskPriority.LOW
                        && saved.plannedTime().equals(TaskTime.ofMinutes(550, 620)) && saved.taskCategory() == TaskCategory.TODO && !saved.deadlineLinked(), "dialog lost input");
            } finally { dialog.dispose(); }
        });
        test("blank-goal-is-rejected-and-cancel-does-not-create-task", () -> {
            DeadlineDialog dialog = dialog(null, TaskTime.ofMinutes(540, 600));
            try { dialog.getRootPane().getDefaultButton().doClick(); ok(result(dialog) == null && !((JLabel) field(dialog, "error")).getText().isBlank(), "blank goal saved");
                all(dialog, JButton.class).stream().filter(button -> "취소".equals(button.getText())).findFirst().orElseThrow().doClick(); ok(result(dialog) == null, "cancel saved goal");
            } finally { dialog.dispose(); }
        });
        test("editing-existing-timed-and-legacy-checklists-preserves-metadata", () -> {
            List<Deadline> originals = List.of(task("timed", 1430, 1440), new Deadline("legacy", "교재 읽기", DAY, "메모", true, DAY, TaskPriority.HIGH, DAY, false, TaskCategory.ASSIGNMENT, "JAVA"));
            for (Deadline original : originals) {
                DeadlineDialog dialog = dialog(original, original.plannedTime());
                try { dialog.getRootPane().getDefaultButton().doClick(); ok(result(dialog).equals(original), "edit changed old metadata"); } finally { dialog.dispose(); }
            }
        });
        test("main-frame-drag-saves-and-completion-persists-through-reload", () -> {
            Path home = Files.createTempDirectory(output, "live-"); String oldHome = System.getProperty("campus.home"); System.setProperty("campus.home", home.toString());
            MainFrame frame = null;
            try {
                PlannerModel model = new PlannerModel(); Path state = home.resolve("planner.xml"); CampusMap map = CampusMap.load(Path.of(args[0]));
                frame = new MainFrame(map, new RouteService(map), model, state); frame.addNotify(); showPlanner(frame);
                DailyPlannerPanel panel = (DailyPlannerPanel) field(frame, "dailyPlanner"); PlannerTimeGrid grid = named(panel, "planner-time-grid", PlannerTimeGrid.class);
                AtomicReference<Throwable> failure = new AtomicReference<>();
                javax.swing.Timer fill = new javax.swing.Timer(40, event -> {
                    for (Window window : Window.getWindows()) if (window instanceof DeadlineDialog dialog && dialog.isShowing()) {
                        ((javax.swing.Timer) event.getSource()).stop();
                        try { ((JTextField) field(dialog, "title")).setText("드래그 목표");
                            named(dialog, "task-color:SKY", JToggleButton.class).doClick(); dialog.getRootPane().getDefaultButton().doClick(); }
                        catch (Throwable ex) { failure.set(ex); dialog.dispose(); }
                    }
                });
                javax.swing.Timer timeout = new javax.swing.Timer(4000, event -> { for (Window window : Window.getWindows()) if (window instanceof DeadlineDialog dialog) dialog.dispose(); }); timeout.setRepeats(false);
                // Use actual resized cell coordinates in the live layout.
                fill.start(); timeout.start(); try { drag(grid, 55, 61); } finally { fill.stop(); timeout.stop(); }
                if (failure.get() != null) throw new AssertionError(failure.get());
                Deadline saved = PlannerStore.load(state).plannerTasks(DAY).get(0); ok(saved.plannedTime().equals(TaskTime.ofMinutes(550, 620)) && saved.color() == TaskColor.SKY, "live drag time or chosen color not saved");
                named(panel, "daily-task:" + saved.id(), JCheckBox.class).doClick(); ok(PlannerStore.load(state).plannerTasks(DAY).get(0).completed(), "completion not persisted");
                ok(model.events().isEmpty(), "checklist added timetable event");
                javax.swing.Timer confirm = new javax.swing.Timer(40, event -> {
                    for (Window window : Window.getWindows()) if (window.isShowing())
                        for (JOptionPane pane : all(window, JOptionPane.class)) pane.setValue(JOptionPane.YES_OPTION);
                });
                confirm.start(); timeout.restart();
                try {
                    JCheckBox checkbox = named(panel, "daily-task:" + saved.id(), JCheckBox.class);
                    all((Container) checkbox.getParent(), JButton.class).stream().filter(button -> "삭제".equals(button.getText())).findFirst().orElseThrow().doClick();
                } finally { confirm.stop(); timeout.stop(); }
                ok(PlannerStore.load(state).plannerTasks(DAY).isEmpty(), "timed task deletion not saved");
            } finally { if (frame != null) { frame.closeMapWorkspace(); frame.dispose(); } if (oldHome == null) System.clearProperty("campus.home"); else System.setProperty("campus.home", oldHome); }
        });
        test("default-and-small-window-keep-checklist-grid-deadlines-and-memo-visible", () -> {
            Path home = Files.createTempDirectory(output, "layout-"); String oldHome = System.getProperty("campus.home"); System.setProperty("campus.home", home.toString()); MainFrame frame = null;
            try {
                PlannerModel model = new PlannerModel(); model.putEvent(lesson("class", LocalTime.of(9, 0), LocalTime.of(10, 30), null));
                for (int i = 0; i < 8; i++) model.putDeadline(new Deadline("goal" + i, TaskColor.values()[i] + " 목표", DAY, "목표의 내용", false, null,
                        TaskPriority.HIGH, DAY, false, TaskCategory.TODO, "", TaskTime.ofMinutes(600 + i * 40, 630 + i * 40), TaskColor.values()[i]));
                model.putDeadline(new Deadline("goal0", "자료구조 복습", DAY,
                        "긴 목표 내용도 좁은 창의 체크리스트 너비에 맞춰 자연스럽게 줄을 바꿉니다. 그래프 탐색 문제를 풀고 오늘 배운 내용을 정리합니다.",
                        false, null, TaskPriority.HIGH, DAY, false, TaskCategory.TODO, "", TaskTime.ofMinutes(600, 630)));
                model.putDeadline(new Deadline("due", "프로그래밍 과제 제출", DAY.plusDays(2), "", false)); model.setDayNote(DAY, "오늘의 메모\n수업 후 과제를 마무리하기");
                CampusMap map = CampusMap.load(Path.of(args[0])); frame = new MainFrame(map, new RouteService(map), model, home.resolve("planner.xml")); frame.addNotify(); showPlanner(frame);
                for (Dimension size : List.of(new Dimension(1600, 980), new Dimension(1130, 680))) {
                    frame.setSize(size); frame.validate();
                    SecondaryLoop loop = Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
                    javax.swing.Timer settled = new javax.swing.Timer(40, event -> loop.exit()); settled.setRepeats(false); settled.start(); loop.enter();
                    DailyPlannerPanel panel = (DailyPlannerPanel) field(frame, "dailyPlanner");
                    JPanel checklist = named(panel, "planner-checklist", JPanel.class), right = named(panel, "planner-notes-deadlines", JPanel.class);
                    PlannerTimeGrid grid = named(panel, "planner-time-grid", PlannerTimeGrid.class); JScrollPane scroll = named(panel, "planner-time-scroll", JScrollPane.class);
                    ok(checklist.getWidth() > right.getWidth() && right.getWidth() >= 190 && grid.getWidth() >= 180, "columns squeezed at " + size + ": " + checklist.getSize() + " / " + right.getSize() + " / " + grid.getSize());
                    ok(scroll.getViewport().getHeight() >= 180 && scroll.getHorizontalScrollBar().isVisible() == false, "time grid clipped or horizontal scroll");
                    ok(all(panel, JLabel.class).stream().noneMatch(label -> "REVIEW".equalsIgnoreCase(label.getText())), "review unexpectedly added");
                    JCheckBox goal = named(panel, "daily-task:goal0", JCheckBox.class);
                    ok(paint(goal).getRGB(1, goal.getHeight() / 2) == new Color(TaskColor.PINK.rgb()).getRGB(), "goal color marker missing");
                    JPanel row = (JPanel) goal.getParent();
                    JButton edit = all(row, JButton.class).stream().filter(button -> "수정".equals(button.getText())).findFirst().orElseThrow();
                    JLabel badge = all(row, JLabel.class).stream().filter(label -> label.getText().startsWith("우선순위")).findFirst().orElseThrow();
                    Rectangle editBounds = SwingUtilities.convertRectangle(edit.getParent(), edit.getBounds(), row);
                    Rectangle badgeBounds = SwingUtilities.convertRectangle(badge.getParent(), badge.getBounds(), row);
                    ok(!editBounds.intersects(badgeBounds) && editBounds.x >= 0, "priority and edit overlap at " + size);
                    ok(named(panel, "planner-goals-scroll", JScrollPane.class).getViewport().getViewPosition().y == 0, "read-only note scrolled goal heading out of view");
                    JTextArea description = all(row, JTextArea.class).get(0);
                    ok(description.getWidth() <= row.getWidth() && description.getHeight() >= description.getFontMetrics(description.getFont()).getHeight() * 2,
                            "long note clipped instead of wrapping at " + size);
                    capture(frame.getContentPane(), "planner-" + size.width + "x" + size.height + ".png");
                }
            } finally { if (frame != null) { frame.closeMapWorkspace(); frame.dispose(); } if (oldHome == null) System.clearProperty("campus.home"); else System.setProperty("campus.home", oldHome); }
        });
        System.out.println("TOTAL PASS=" + passed + " FAIL=" + failed); System.exit(failed == 0 ? 0 : 1);
    }
}
