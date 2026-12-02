package campus.calendar;
import campus.ui.Theme;
import campus.ui.DatePicker;
import campus.ui.TaskColorPicker;
import campus.timetable.TimePicker;
import campus.model.PlannerModel.TaskTime;
import campus.model.PlannerModel.TaskColor;


import java.awt.*;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import javax.swing.*;
import campus.model.PlannerModel;
import campus.model.PlannerModel.Deadline;
import campus.model.PlannerModel.TaskCategory;
import campus.model.PlannerModel.TaskPriority;
import campus.model.Semester;

public final class DeadlineDialog extends JDialog {
    public record Result(Deadline deadline, boolean deleted) { }
    private final JTextField title = new JTextField();
    private final JComboBox<TaskCategory> category = new JComboBox<>(TaskCategory.values());
    private final JComboBox<String> course = new JComboBox<>();
    private final JPanel courseFields = Theme.transparent(new BorderLayout(0, 4));
    private final DatePicker dueDate;
    private final JTextArea note = new JTextArea(5, 24);
    private final JComboBox<TaskPriority> priority = new JComboBox<>(TaskPriority.values());
    private final JLabel error = Theme.label(" ", 12, Theme.WARNING);
    private final LocalDate plannerDate;
    private final Deadline original;
    private final boolean linked;
    private final JCheckBox timeEnabled = Theme.checkBox("시간 지정 · 10분 단위", false);
    private final TimePicker plannedStart = new TimePicker(false, 0, 10);
    private final TimePicker plannedEnd = new TimePicker(true, 0, 10);
    private final TaskColorPicker colorPicker;
    private Result result;

    public static Result open(JFrame owner, PlannerModel model, LocalDate selectedDate, Deadline original, boolean linked) {
        return open(owner, model, selectedDate, original, linked, original == null ? null : original.plannedTime());
    }

    public static Result open(JFrame owner, PlannerModel model, LocalDate selectedDate, Deadline original, boolean linked, TaskTime time) {
        DeadlineDialog dialog = new DeadlineDialog(owner, model, selectedDate, original, linked, time);
        dialog.setVisible(true);
        return dialog.result;
    }

    private DeadlineDialog(JFrame owner, PlannerModel model, LocalDate selectedDate, Deadline original, boolean linked) {
        this(owner, model, selectedDate, original, linked, original == null ? null : original.plannedTime());
    }

    private DeadlineDialog(JFrame owner, PlannerModel model, LocalDate selectedDate, Deadline original, boolean linked, TaskTime time) {
        super(owner, (linked ? "과제·할일 마감" : "체크리스트") + (original == null ? " 추가" : " 편집"), true);
        this.original = original;
        this.linked = linked;
        colorPicker = new TaskColorPicker(original == null ? TaskColor.PEACH : original.color());
        plannerDate = original == null ? selectedDate : original.plannerDate();
        dueDate=new DatePicker(original==null?plannerDate:original.date());dueDate.setName("deadline-date");
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JPanel content = new JPanel(new BorderLayout(0, 16));
        content.setBackground(Color.WHITE);
        content.setBorder(BorderFactory.createEmptyBorder(linked ? 24 : 16, 24, linked ? 20 : 16, 24));
        content.add(Theme.heading(getTitle(), 20), BorderLayout.NORTH);
        Theme.Form fields = new Theme.Form(0, 8, 8);
        category.setName("task-category");
        category.getAccessibleContext().setAccessibleName("과제 또는 할일");
        category.setSelectedItem(original == null ? TaskCategory.TODO : original.taskCategory());
        if (linked) {
            fields.field("분류", Theme.choiceField(category, null, null));
            configureCourses(model);
            fields.row(courseFields);
        } else fields.row(checklistTimeFields(time));
        fields.field("목표", title);
        priority.setSelectedItem(original == null ? TaskPriority.NORMAL : original.priority());
        if (!linked) {
            fields.field("우선순위", Theme.choiceField(priority, null, null));
            fields.field("색상", colorPicker);
        }
        note.setLineWrap(true);
        note.setWrapStyleWord(true);
        JScrollPane memo = new JScrollPane(note);
        memo.setPreferredSize(new Dimension(0, linked ? 112 : 88));
        fields.field("내용", memo);
        if (linked) fields.field("마감 날짜", dueDate);
        content.add(fields, BorderLayout.CENTER);
        Theme.field(title);
        Theme.field(note);
        title.getAccessibleContext().setAccessibleName("목표");
        note.getAccessibleContext().setAccessibleName("내용");
        priority.getAccessibleContext().setAccessibleName("우선순위");
        dueDate.getAccessibleContext().setAccessibleName("마감 날짜");
        if (original != null) {
            title.setText(original.title());
            note.setText(original.note());
        }

        JPanel bottom = Theme.transparent(new BorderLayout(0, 8));
        bottom.add(error, BorderLayout.NORTH);
        JPanel buttons = Theme.transparent(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        if (original != null) buttons.add(Theme.deleteButton("삭제", () -> {
            int answer = JOptionPane.showConfirmDialog(this, "이 항목을 삭제할까요?", "항목 삭제",
                    JOptionPane.YES_NO_OPTION);
            if (answer != JOptionPane.YES_OPTION) return;
            result = new Result(original, true);
            dispose();
        }));
        buttons.add(Theme.button("취소", false, this::dispose));
        JButton save = Theme.button("저장", true, this::save);
        buttons.add(save);
        bottom.add(buttons, BorderLayout.CENTER);
        content.add(bottom, BorderLayout.SOUTH);
        setContentPane(content);
        courseFields.setVisible(category.getSelectedItem() == TaskCategory.ASSIGNMENT);
        category.addActionListener(e -> {
            courseFields.setVisible(category.getSelectedItem() == TaskCategory.ASSIGNMENT);
            error.setText(" ");
            pack();
            setSize(500, Math.max(500, getHeight()));
        });
        getRootPane().setDefaultButton(save);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        pack();
        setSize(500, Math.max(500, getHeight()));
        setMinimumSize(new Dimension(500, 500));
        setLocationRelativeTo(owner);
    }

    private JPanel checklistTimeFields(TaskTime initial) {
        timeEnabled.setName("checklist-time-enabled");
        timeEnabled.setFont(Theme.font(12, Font.PLAIN));
        timeEnabled.setSelected(initial != null);
        plannedStart.setName("checklist-start");
        plannedEnd.setName("checklist-end");
        plannedStart.setTime(initial == null ? LocalTime.of(9, 0) : initial.start());
        plannedEnd.setTime(initial == null ? LocalTime.of(10, 0) : initial.end());
        JPanel times = Theme.transparent(new GridLayout(1, 2, 16, 0));
        for (TimePicker picker : new TimePicker[]{plannedStart, plannedEnd}) {
            String label = picker == plannedStart ? "시작" : "종료";
            picker.getAccessibleContext().setAccessibleName(label + " 시간");
            JPanel field = Theme.transparent(new BorderLayout(0, 4));
            field.add(Theme.label(label, 11, Theme.MUTED), BorderLayout.NORTH);
            field.add(picker, BorderLayout.CENTER);
            times.add(field);
            picker.setEnabled(timeEnabled.isSelected());
        }
        timeEnabled.addActionListener(e -> {
            plannedStart.setEnabled(timeEnabled.isSelected());
            plannedEnd.setEnabled(timeEnabled.isSelected());
        });
        JPanel panel = Theme.transparent(new BorderLayout(0, 8));
        panel.add(timeEnabled, BorderLayout.NORTH);
        panel.add(times, BorderLayout.CENTER);
        return panel;
    }

    private void configureCourses(PlannerModel model) {
        Semester term = model.semesterFor(plannerDate);
        var titles = model.taskCourseTitles(plannerDate);
        course.setName("task-course");
        course.getAccessibleContext().setAccessibleName("현재 학기 과목");
        course.setPrototypeDisplayValue("컴퓨터 네트워크 · 과목 선택");
        course.addItem("과목 선택");
        titles.forEach(course::addItem);
        boolean keepOriginal = original != null && original.taskCategory() == TaskCategory.ASSIGNMENT;
        if (keepOriginal) {
            if (!titles.contains(original.courseTitle())) course.addItem(original.courseTitle());
            course.setSelectedItem(original.courseTitle());
        }
        course.setEnabled(course.getItemCount() > 1);
        courseFields.setName("task-course-fields");
        courseFields.add(Theme.label(term == null ? "과목" : "과목 · " + term.name(), 12, Theme.MUTED), BorderLayout.NORTH);
        courseFields.add(Theme.choiceField(course, null, null), BorderLayout.CENTER);
        if (titles.isEmpty() || keepOriginal && !titles.contains(original.courseTitle())) {
            String hint = keepOriginal ? "이전에 선택한 과목을 유지합니다."
                    : term == null ? "선택한 날짜에 해당하는 학기를 먼저 추가해 주세요." : "현재 학기의 시간표에 수업을 먼저 등록해 주세요.";
            courseFields.add(Theme.label(hint, 12, Theme.MUTED), BorderLayout.SOUTH);
        }
    }

    private void save() {
        try {
            TaskCategory selectedCategory = (TaskCategory) category.getSelectedItem();
            if (linked && selectedCategory == TaskCategory.ASSIGNMENT && course.getSelectedIndex() <= 0) {
                error.setText("현재 학기 과목을 선택해 주세요.");
                return;
            }
            LocalDate chosenDate = linked ? dueDate.date() : plannerDate;
            if (linked && original == null && chosenDate.isBefore(plannerDate)) {
                error.setText("마감 날짜는 플래너 날짜 이후로 지정해 주세요.");
                return;
            }
            TaskTime plannedTime = null;
            if (!linked && timeEnabled.isSelected()) {
                if (!plannedEnd.time().isAfter(plannedStart.time())) {
                    error.setText("종료 시간은 시작 시간보다 늦어야 합니다.");
                    return;
                }
                plannedTime = new TaskTime(plannedStart.time(), plannedEnd.time());
            }
            Deadline deadline = new Deadline(original == null ? UUID.randomUUID().toString() : original.id(),
                    title.getText().strip(), chosenDate, note.getText(),
                    original != null && original.completed(), original == null ? null : original.completedOn(),
                    (TaskPriority) priority.getSelectedItem(), plannerDate, linked,
                    selectedCategory, selectedCategory == TaskCategory.ASSIGNMENT
                            ? linked ? (String) course.getSelectedItem() : original.courseTitle() : "", plannedTime,
                    colorPicker.selectedColor());
            result = new Result(deadline, false);
            dispose();
        } catch (IllegalArgumentException ex) {
            error.setText(linked ? "목표와 날짜를 확인해 주세요." : "목표와 시간을 확인해 주세요.");
        }
    }
}
