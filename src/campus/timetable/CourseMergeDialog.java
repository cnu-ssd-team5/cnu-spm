package campus.timetable;

import campus.calendar.PlannerTime;
import campus.map.CampusMap;
import campus.model.*;
import campus.model.PlannerModel.Event;
import campus.ui.Theme;
import java.awt.*;
import java.time.format.TextStyle;
import java.util.List;
import java.util.*;
import java.util.function.BooleanSupplier;
import javax.swing.*;

/** 학기별 수업을 체크하여 연결한다. 시간·장소·일정 ID는 유지한다. */
public final class CourseMergeDialog extends JDialog {
    private static final String UNASSIGNED = "학기 미지정";
    private final PlannerModel model;
    private final CampusMap map;
    private final BooleanSupplier persist;
    private final JComboBox<Object> semesters = new JComboBox<>();
    private final List<Course> entries = new ArrayList<>();
    private final Set<String> checked = new LinkedHashSet<>();
    private final Map<String, JCheckBox> checks = new LinkedHashMap<>();
    private final JPanel courses = Theme.transparent(new BorderLayout());
    private final JTextArea details = new JTextArea();
    private final JLabel count = Theme.label(" ", 12, Theme.MUTED);
    private final JLabel period = Theme.label(" ", 12, Theme.MUTED);
    private final JLabel status = Theme.label(" ", 12, Theme.WARNING);
    private final JButton merge = Theme.button("선택한 수업 통합", true, this::merge);
    private final JButton unlink = Theme.button("통합 해제", false, this::unlink);
    private final JButton clear = Theme.button("선택 해제", false, this::clearSelection);
    private boolean pending;
    private String pendingSelection, pendingMessage;

    public CourseMergeDialog(Window owner, PlannerModel model, CampusMap map, BooleanSupplier persist, Semester preferred) {
        super(owner, "시간표 통합", ModalityType.APPLICATION_MODAL);
        this.model = model; this.map = map; this.persist = persist;
        JPanel content = new JPanel(new BorderLayout(0, 16));
        content.setBackground(Color.WHITE);
        content.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        JPanel header = Theme.transparent(new BorderLayout(0, 8));
        header.add(Theme.heading("수업 시간 연결", 20), BorderLayout.NORTH);
        header.add(Theme.label("같은 과목의 수업을 체크하세요. 요일별 시간과 장소는 그대로 유지됩니다.", 12, Theme.MUTED), BorderLayout.CENTER);
        JPanel filter = Theme.transparent(new BorderLayout(12, 0));
        semesters.setName("course-merge-semester");
        semesters.getAccessibleContext().setAccessibleName("통합할 수업의 학기");
        JPanel choice = Theme.choiceField(semesters, "calendar", null);
        choice.setPreferredSize(new Dimension(248, 36));
        filter.add(choice, BorderLayout.WEST); filter.add(period, BorderLayout.CENTER);
        header.add(filter, BorderLayout.SOUTH); content.add(header, BorderLayout.NORTH);
        courses.setName("course-merge-list");
        courses.setLayout(new BoxLayout(courses, BoxLayout.Y_AXIS));
        JPanel list = Theme.transparent(new BorderLayout()); list.add(courses, BorderLayout.NORTH);
        JScrollPane browser = Theme.scroll(list); browser.setBorder(BorderFactory.createLineBorder(Theme.LINE));
        browser.setName("course-merge-browser"); browser.setPreferredSize(new Dimension(0, 320));
        JPanel body = Theme.transparent(new BorderLayout(0, 8));
        JPanel summary = Theme.transparent(new BorderLayout());
        count.setName("course-merge-count"); clear.setName("course-merge-clear");
        summary.add(count, BorderLayout.CENTER); summary.add(clear, BorderLayout.EAST);
        body.add(summary, BorderLayout.NORTH); body.add(browser, BorderLayout.CENTER);
        details.setName("course-merge-details"); details.setEditable(false); details.setFont(Theme.font(12, Font.PLAIN));
        details.setForeground(Theme.MUTED); details.setLineWrap(true); details.setWrapStyleWord(true);
        details.setBackground(Theme.BACKGROUND); details.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        JScrollPane preview = Theme.scroll(details); preview.setPreferredSize(new Dimension(0, 72));
        body.add(preview, BorderLayout.SOUTH); content.add(body, BorderLayout.CENTER);
        JPanel footer = Theme.transparent(new BorderLayout(0, 8));
        status.setName("course-merge-status"); footer.add(status, BorderLayout.NORTH);
        JPanel actions = Theme.transparent(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        merge.setName("course-merge-save"); unlink.setName("course-merge-unlink");
        actions.add(unlink); actions.add(merge); actions.add(Theme.button("닫기", false, this::dispose));
        footer.add(actions, BorderLayout.SOUTH); content.add(footer, BorderLayout.SOUTH);
        setContentPane(content); setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        getRootPane().setDefaultButton(merge);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        var terms = model.semesters(); terms.forEach(semesters::addItem); semesters.addItem(UNASSIGNED);
        Semester initial = preferred == null ? model.semesterFor(PlannerTime.today()) : model.semester(preferred.id());
        semesters.setSelectedItem(initial != null ? initial : terms.isEmpty() ? UNASSIGNED : terms.get(0));
        semesters.addActionListener(e -> { reload(null); status.setText(" "); });
        int height = Math.min(740, Toolkit.getDefaultToolkit().getScreenSize().height - 80);
        setSize(800, height); setMinimumSize(new Dimension(680, Math.min(660, height)));
        setLocationRelativeTo(owner); reload(null);
    }

    private List<Course> selected() { return entries.stream().filter(course -> checked.contains(course.id())).toList(); }
    private boolean compatible(Course course) {
        return selected().stream().findFirst().map(first -> first.title().equals(course.title())
                && Objects.equals(first.semester(), course.semester())).orElse(true);
    }
    private void clearSelection() { checked.clear(); selectionChanged(); }
    private static String timeLabel(Event event) {
        return event.weekday().getDisplayName(TextStyle.SHORT, Locale.KOREAN) + " "
                + TimePicker.display(event.start()) + "–" + TimePicker.display(event.end());
    }
    private String sessionLabel(Event event) {
        var building = map.building(event.buildingId());
        String place = building == null ? event.customPlace() : building.name();
        return timeLabel(event) + (place.isBlank() ? "" : " · " + place);
    }
    private String courseText(Course course, boolean allowed) {
        String color = String.format("#%06x", (allowed ? Theme.INK : Theme.MUTED).getRGB() & 0xffffff);
        String sessions = String.join("<br>", course.sessions().stream().map(event -> Theme.html(sessionLabel(event))).toList());
        return "<html><div style='width:512px'><font color='" + color + "'><b>" + Theme.html(course.title()) + "</b>"
                + (course.linked() ? " · 통합됨" : "") + (allowed ? "" : " · 선택 불가") + "<br>" + sessions + "</font></div></html>";
    }
    private void reload(String selectedId) {
        checked.clear(); entries.clear(); checks.clear(); courses.removeAll();
        Semester term = semesters.getSelectedItem() instanceof Semester value ? value : null;
        model.courses().stream().filter(course -> Objects.equals(term, course.semester())).forEach(entries::add);
        if (selectedId != null) entries.stream().filter(course -> course.id().equals(selectedId)).forEach(course -> checked.add(course.id()));
        for (Course course : entries) {
            JCheckBox check = Theme.checkBox("", checked.contains(course.id()));
            check.putClientProperty("html.disable", false);
            check.setText(courseText(course, true));
            check.setName("course-merge-check:" + course.id()); check.setFont(Theme.font(13, Font.PLAIN));
            check.getAccessibleContext().setAccessibleName(course.title() + " 수업 선택");
            check.setOpaque(true); check.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.LINE), BorderFactory.createEmptyBorder(12, 12, 12, 12)));
            check.addActionListener(e -> {
                if (pending || check.isSelected() && !compatible(course)) { check.setSelected(false); return; }
                if (check.isSelected()) checked.add(course.id()); else checked.remove(course.id());
                status.setText(" "); selectionChanged();
            });
            check.setAlignmentX(Component.LEFT_ALIGNMENT);
            check.setMaximumSize(new Dimension(Integer.MAX_VALUE, check.getPreferredSize().height));
            checks.put(course.id(), check); courses.add(check);
        }
        period.setText(term == null ? "학기가 지정되지 않은 수업" : term.start() + " ~ " + term.end());
        selectionChanged(); courses.revalidate(); courses.repaint();
    }
    private void selectionChanged() {
        var selected = selected();
        merge.setEnabled(pending || selected.size() > 1);
        unlink.setEnabled(!pending && selected.size() == 1 && selected.get(0).linked());
        clear.setEnabled(!pending && !selected.isEmpty()); semesters.setEnabled(!pending);
        for (Course course : entries) {
            JCheckBox check = checks.get(course.id()); boolean allowed = compatible(course);
            check.setText(courseText(course, allowed));
            check.setMaximumSize(new Dimension(Integer.MAX_VALUE, check.getPreferredSize().height));
            check.setSelected(checked.contains(course.id())); check.setEnabled(!pending && allowed);
            check.setForeground(allowed ? Theme.INK : Theme.MUTED);
            check.setBackground(check.isSelected() ? Theme.PALE_BLUE : allowed ? Color.WHITE : Theme.BACKGROUND);
            check.setToolTipText(allowed ? "체크하여 통합할 수업 선택" : "선택한 수업과 과목명·학기가 달라 통합할 수 없습니다.");
        }
        count.setText(entries.isEmpty() ? "이 학기에 등록된 반복 수업이 없습니다."
                : selected.isEmpty() ? entries.size() + "개 수업 · 체크박스로 선택"
                : selected.size() + "개 수업 선택 · " + selected.stream().mapToInt(course -> course.sessions().size()).sum() + "개 시간대");
        details.setText(selected.isEmpty() ? "첫 수업을 선택하면 같은 학기·같은 과목만 추가로 선택할 수 있습니다."
                : String.join("\n", selected.stream().flatMap(course -> course.sessions().stream())
                        .map(event -> event.title() + " · " + sessionLabel(event)).toList()));
        details.setCaretPosition(0);
    }
    private void merge() {
        if (pending) { save(pendingSelection, pendingMessage); return; }
        try {
            var ids = selected().stream().flatMap(course -> course.sessions().stream()).map(Event::id).toList();
            save(model.mergeCourses(ids).id(), "수업을 한 과목으로 통합했습니다.");
        } catch (IllegalArgumentException ex) { status.setForeground(Theme.WARNING); status.setText(ex.getMessage()); }
    }
    private void unlink() {
        var selected = selected(); if (pending || selected.size() != 1 || !selected.get(0).linked()) return;
        model.unlinkCourse(selected.get(0).sessions().get(0).id());
        save(null, "통합을 해제했습니다. 수업 시간과 자료는 유지됩니다.");
    }
    private void save(String selectedId, String success) {
        pendingSelection = selectedId; pendingMessage = success; pending = !persist.getAsBoolean();
        merge.setText(pending ? "저장 다시 시도" : "선택한 수업 통합"); reload(selectedId);
        status.setForeground(pending ? Theme.WARNING : Theme.MUTED);
        status.setText(pending ? "변경 내용이 앱에 남아 있습니다. 저장을 다시 시도해 주세요." : success);
    }
}
