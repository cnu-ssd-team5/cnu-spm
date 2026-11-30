package campus.timetable;

import campus.map.CampusMap;
import campus.model.PlannerModel;
import campus.model.PlannerModel.Category;
import campus.model.PlannerModel.Event;
import campus.model.Semester;
import campus.ui.PlacePicker;
import campus.ui.SemesterManagerDialog;
import campus.ui.Theme;
import javax.swing.*;
import java.awt.*;
import java.time.*;
import java.util.*;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** 선택한 주의 일정 보기 및 일회성/여러 요일 반복 일정 편집. */
public final class TimetablePanel extends JPanel {
    private CampusMap map;
    private PlannerModel model;

    private final TimetableService service;
    private final BooleanSupplier save;
    private final WeekGrid grid;
    private final JLabel period = Theme.heading("주간 시간표", 17);
    private final JComboBox<Object> semesterBox = new JComboBox<>();
    private final Predicate<LocalDate> navigate;
    private final campus.places.PlaceSearchService placeSearch;
    private Semester currentSemester;
    private LocalDate selectedDate = campus.calendar.PlannerTime.today();
    private boolean updatingSemesters;

    public TimetablePanel(CampusMap map, PlannerModel model, BooleanSupplier save) {
        this(map, model, save, null);
    }

    public TimetablePanel(CampusMap map, PlannerModel model, BooleanSupplier save, Predicate<LocalDate> navigate) {
        this(map,model,save,navigate,null);
    }

    public TimetablePanel(CampusMap map, PlannerModel model, BooleanSupplier save, Predicate<LocalDate> navigate,
                          Predicate<LocalDate> selectDay) {
        this(map,model,save,navigate,selectDay,new campus.places.PlaceSearchService(map,model));
    }

    public TimetablePanel(CampusMap map, PlannerModel model, BooleanSupplier save, Predicate<LocalDate> navigate,
                          Predicate<LocalDate> selectDay,campus.places.PlaceSearchService placeSearch) {
        super(new BorderLayout());
        setOpaque(false);
        this.map = map;
        this.model = model;
        this.placeSearch=placeSearch;
        this.service = new TimetableService(model);
        this.save = save;
        this.navigate = navigate == null ? date -> { refresh(date); return true; } : navigate;
        grid = new WeekGrid(service, map, this::edit, save,selectDay==null?this.navigate:selectDay);
        JPanel header = Theme.transparent(new BorderLayout(8, 0));
        header.setBorder(BorderFactory.createEmptyBorder(0, 0, 8, 0));
        header.add(period, BorderLayout.CENTER);
        configureSemesterBox(semesterBox, "timetable-semester");
        semesterBox.getAccessibleContext().setAccessibleName("학기로 이동");
        semesterBox.addActionListener(e -> {
            if (!updatingSemesters) chooseSemester(semesterBox.getSelectedItem() instanceof Semester term ? term : null);
        });
        JButton settings=settingsButton("timetable-semester-settings", () -> {
            Semester chosen = SemesterManagerDialog.open(this, this.model, this.save, selectedDate, currentSemester);
            if (chosen != null) chooseSemester(chosen); else refresh(selectedDate);
        });
        JPanel controls=Theme.transparent(new BorderLayout(8,0));
        JButton merge=Theme.quietButton("시간표 통합","주간시간표",()->{
            CourseMergeDialog dialog=new CourseMergeDialog(SwingUtilities.getWindowAncestor(this),this.model,this.map,this.save,currentSemester);
            dialog.setVisible(true);refresh(selectedDate);
        });
        merge.setName("timetable-merge-courses");merge.setToolTipText("같은 과목의 수업 시간을 하나로 연결");
        controls.add(merge,BorderLayout.WEST);
        controls.add(Theme.choiceField(semesterBox,"calendar",settings),BorderLayout.CENTER);
        header.add(controls, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);
        add(grid.scrollPane(), BorderLayout.CENTER);
        refreshSemesters();
    }

    public void setScheduleContext(CampusMap map, PlannerModel model) {
        this.map = map;
        this.model = model;
        placeSearch.setContext(map,model);

        service.setModel(model);
        refreshSemesters();
        grid.setScheduleContext(map);
    }

    public void setEventSelection(java.util.function.Consumer<Event> listener){grid.setEventSelection(listener);}

    public void refresh(LocalDate date) { refresh(date, 8); }

    public void refresh(LocalDate date, int earliestHour) {
        selectedDate = date;
        refreshSemesters();
        service.weekOf(date);
        LocalDate sunday = TimetableService.sunday(date), saturday = sunday.plusDays(6);
        period.setText("주간 시간표 · "
                + sunday.getMonthValue() + "/" + sunday.getDayOfMonth() + "–"
                + saturday.getMonthValue() + "/" + saturday.getDayOfMonth());
        grid.refresh(earliestHour);
    }

    private static void configureSemesterBox(JComboBox<Object> choices, String name) {
        choices.setName(name);
        choices.setFont(Theme.font(12, Font.PLAIN));
        choices.setBackground(Color.WHITE);
        choices.setPreferredSize(new Dimension(176, 28));
        choices.setMaximumRowCount(12);
        choices.getAccessibleContext().setAccessibleName("학기 선택");
    }

    private static JButton settingsButton(String name, Runnable action) {
        JButton button = Theme.quietButton("", "settings", action);
        button.setName(name);
        button.setPreferredSize(new Dimension(28, 28));
        button.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        button.setToolTipText("학기 추가 · 수정 · 삭제");
        button.getAccessibleContext().setAccessibleName("학기 설정");
        return button;
    }

    private void refreshSemesters() {
        currentSemester=model.semesterFor(selectedDate);
        service.semester(currentSemester);
        updatingSemesters = true;
        try {
            semesterBox.removeAllItems(); semesterBox.addItem("학기로 이동");
            model.semesters().forEach(semesterBox::addItem);
            semesterBox.setSelectedItem(currentSemester == null ? "학기로 이동" : currentSemester);
        } finally { updatingSemesters = false; }
        semesterBox.setToolTipText("모든 학기의 일정을 날짜별로 표시합니다. 학기를 고르면 시작일로 이동합니다."
                +(currentSemester==null?"":" · 현재 "+currentSemester.name()));
    }

    private void chooseSemester(Semester semester) {
        if(semester!=null&&!semester.start().equals(selectedDate))navigate.test(semester.start());
        refresh(selectedDate);
    }

    /** 지도·날짜별 일정 목록·주간 시간표가 같은 편집창을 사용한다. */
    public void addEvent(LocalDate date, CampusMap.Building initialPlace) {
        refresh(date);
        edit(null, date.getDayOfWeek(), LocalTime.of(9, 0), LocalTime.of(10, 0), initialPlace);
    }

    public void editEvent(Event event) {
        edit(event, event.recurring() ? event.weekday() : event.date().getDayOfWeek(), event.start(), event.end());
    }

    private void edit(Event event, DayOfWeek day, LocalTime start, LocalTime end) {
        edit(event, day, start, end, null);
    }

    private void edit(Event event, DayOfWeek day, LocalTime start, LocalTime end, CampusMap.Building place) {
        createEditor(event, day, start, end, place).setVisible(true);
    }

    // 폼 생성과 표시를 분리하여 저장 동작을 숨겨진 창에서도 검증한다.
    JDialog createEditor(Event event, DayOfWeek day, LocalTime start, LocalTime end, CampusMap.Building place) {
        return new EventEditor(event, day, start, end, place);
    }

    /** 입력값과 검증은 창 하나가 맡고, 실제 일정 변경은 서비스에 위임한다. */
    private final class EventEditor extends JDialog {
        private final Event original;
        private final JTextField title, date;
        private final TimePicker start = new TimePicker(false), end = new TimePicker(true);
        private final PlacePicker places;
        private final JComboBox<Category> category = new JComboBox<>(Category.values());
        private final JComboBox<Object> semesters = new JComboBox<>();
        private final JPanel semesterFields = Theme.transparent(new BorderLayout(0, 4));
        private final JTextArea note;
        private final JRadioButton once, repeat;
        private final Map<DayOfWeek, JCheckBox> checks = new EnumMap<>(DayOfWeek.class);
        private final JLabel error = Theme.label(" ", 12, Theme.WARNING);

        EventEditor(Event original, DayOfWeek day, LocalTime from, LocalTime until, CampusMap.Building initialPlace) {
            super(SwingUtilities.getWindowAncestor(TimetablePanel.this),
                    original == null ? "일정 추가" : "일정 편집", Dialog.ModalityType.APPLICATION_MODAL);
            this.original = original;
            title = new JTextField(original == null ? "" : original.title());
            start.setTime(original == null ? from : original.start());
            end.setTime(original == null ? until : original.end());
            JTextField query = new JTextField();
            query.setName("event-place-search");
            places = new PlacePicker(map, model, query, original == null ? initialPlace : map.building(original.buildingId()),
                    original == null ? "" : original.customPlace(),placeSearch);
            category.setEditable(true);
            category.getAccessibleContext().setAccessibleName("일정 종류");
            if (original != null)
                category.setSelectedItem(original.customCategory().isEmpty() ? original.category() : original.customCategory());
            configureSemesterBox(semesters, "event-semester");
            Semester suggested = currentSemester != null && currentSemester.contains(service.dateFor(day))
                    ? currentSemester : model.semesterFor(service.dateFor(day));
            reloadSemesters(original != null && original.category() == Category.CLASS ? original.semester() : suggested);
            note = new JTextArea(original == null ? "" : original.note(), 3, 25);
            note.setLineWrap(true);
            note.setWrapStyleWord(true);
            once = new JRadioButton("선택한 날짜만", original != null && !original.recurring());
            repeat = new JRadioButton("매주 반복", !once.isSelected());
            date = new JTextField((once.isSelected() ? original.date() : service.dateFor(day)).toString());
            JPanel content = new JPanel(new BorderLayout(0, 16));
            content.setBackground(Color.WHITE);
            content.setBorder(BorderFactory.createEmptyBorder(24, 28, 24, 28));
            content.add(Theme.heading(original == null ? "어떤 일정을 추가할까요?" : "일정 편집", 21), BorderLayout.NORTH);
            content.add(Theme.scroll(fields(day, query)), BorderLayout.CENTER);
            content.add(actions(), BorderLayout.SOUTH);
            setContentPane(content);
            getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
            setDefaultCloseOperation(DISPOSE_ON_CLOSE);
            setMinimumSize(new Dimension(500, 620));
            setSize(560, Math.min(900, Toolkit.getDefaultToolkit().getScreenSize().height - 65));
            setLocationRelativeTo(TimetablePanel.this);
        }

        private JPanel fields(DayOfWeek day, JTextField query) {
            ButtonGroup modes = new ButtonGroup();
            JPanel mode = Theme.transparent(new FlowLayout(FlowLayout.LEFT, 8, 0));
            for (JRadioButton button : List.of(once, repeat)) {
                button.setOpaque(false);
                modes.add(button);
                mode.add(button);
                button.addActionListener(e -> updateMode());
            }
            JPanel days = weekdays(day);
            updateMode();
            for (JComponent field : List.of(title, date, query, note)) Theme.field(field);
            category.setFont(Theme.font(13, Font.PLAIN));
            category.setBackground(Color.WHITE);
            JPanel categoryField=Theme.choiceField(category,null,null);
            JButton settings=settingsButton("event-semester-settings", () -> {
                Semester previous = semesters.getSelectedItem() instanceof Semester term ? term : null;
                Semester chosen = SemesterManagerDialog.open(this, model, save, service.dateFor(day), previous);
                reloadSemesters(chosen == null ? previous : chosen);
            });
            JPanel semesterControls=Theme.choiceField(semesters,"calendar",settings);
            semesterFields.setName("event-semester-fields");
            semesterFields.add(Theme.label("학기", 12, Theme.MUTED), BorderLayout.NORTH);
            semesters.setToolTipText("반복 수업은 학기 기간에만 표시됩니다. 일회성 수업은 지정 날짜와 학기별 자료 분류를 사용합니다.");
            semesterFields.add(semesterControls, BorderLayout.CENTER);
            category.addActionListener(e -> updateSemesterVisibility());
            Theme.onTextChange((JTextField) category.getEditor().getEditorComponent(), this::updateSemesterVisibility);
            updateSemesterVisibility();
            JPanel times = Theme.transparent(new GridLayout(1, 2, 12, 0));
            times.add(start);
            times.add(end);
            JScrollPane memo = new JScrollPane(note);
            memo.setPreferredSize(new Dimension(0, 80));
            memo.setMinimumSize(new Dimension(0, 65));
            Theme.Form fields = new Theme.Form(8, 4, 4);
            fields.field("일정 이름", title);
            campus.model.Course course=original==null?null:model.course(original.id());
            if(course!=null&&course.linked()){
                JLabel linked=Theme.label("<html>통합 수업 · "+course.sessions().size()+"개 시간대<br>시간·장소는 선택한 시간대에, 과목명·학기·메모는 전체에 적용합니다.</html>",12,Theme.MUTED);
                linked.setName("event-course-summary");fields.row(linked, 4, 4);
            }
            fields.field("반복", mode);
            fields.field("날짜 (YYYY-MM-DD)", date);
            fields.field("반복 요일 · 여러 요일 선택", days);
            fields.field("시작 / 종료", times);
            fields.field("일정 종류 · 선택 또는 직접 입력", categoryField);
            fields.row(semesterFields);
            fields.field("건물 검색", query);
            fields.field("장소 · 선택 또는 직접 입력", places);
            fields.field("메모 · 강의실, 준비물, 모임 안내", memo);
            return fields;
        }

        private JPanel weekdays(DayOfWeek day) {
            Set<DayOfWeek> selected = EnumSet.noneOf(DayOfWeek.class);
            if (original == null || !original.recurring()) selected.add(day);
            else service.group(original).forEach(event -> selected.add(event.weekday()));
            JPanel days = Theme.transparent(new FlowLayout(FlowLayout.LEFT, 4, 0));
            String[] labels = {"일", "월", "화", "수", "목", "금", "토"};
            for (int i = 0; i < labels.length; i++) {
                DayOfWeek weekday = DayOfWeek.SUNDAY.plus(i);
                JCheckBox check = new JCheckBox(labels[i], selected.contains(weekday));
                check.setOpaque(false);
                check.setFont(Theme.font(13, Font.PLAIN));
                checks.put(weekday, check);
                days.add(check);
            }
            return days;
        }

        private void updateMode() {
            date.setEnabled(once.isSelected());
            checks.values().forEach(check -> check.setEnabled(repeat.isSelected()));
            updateSemesterVisibility();
        }

        private void reloadSemesters(Semester selected) {
            semesters.removeAllItems(); semesters.addItem("학기 미지정");
            model.semesters().forEach(semesters::addItem);
            Semester current = selected == null ? null : model.semester(selected.id());
            semesters.setSelectedItem(current == null ? "학기 미지정" : current);
        }

        private void updateSemesterVisibility() {
            String text = ((JTextField)category.getEditor().getEditorComponent()).getText().strip();
            boolean course = text.equals(Category.CLASS.toString());
            semesterFields.setVisible(course);
            semesters.setEnabled(course);
            semesterFields.revalidate();
        }

        private JPanel actions() {
            JPanel buttons = Theme.transparent(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            if (original != null)
                buttons.add(Theme.deleteButton(original.recurring() ? "반복 일정 전체 삭제" : "일정 삭제", () -> {
                    if (grid.confirmDelete(this, original)) dispose();
                }));
            buttons.add(Theme.button("취소", false, this::dispose));
            JButton commit = Theme.button("일정 저장", true, this::commit);
            buttons.add(commit);
            getRootPane().setDefaultButton(commit);
            JPanel south = Theme.transparent(new BorderLayout(0, 8));
            south.add(error, BorderLayout.NORTH);
            south.add(buttons, BorderLayout.CENTER);
            return south;
        }

        private void commit() {
            try {
                PlacePicker.Selection place = places.selection();
                String text = ((JTextField) category.getEditor().getEditorComponent()).getText().strip();
                if (text.isEmpty()) throw new IllegalArgumentException("일정 종류를 선택하거나 직접 입력해 주세요.");
                Category kind = Category.fromLabel(text);
                String custom = kind.toString().equals(text) ? "" : text;
                Set<DayOfWeek> chosen = EnumSet.noneOf(DayOfWeek.class);
                checks.forEach((day, check) -> { if (check.isSelected()) chosen.add(day); });
                List<Event> proposed = repeat.isSelected()
                        ? service.prepare(original, title.getText(), place.buildingId(), start.time(), end.time(),
                                kind, chosen, note.getText(), custom, place.customPlace(),
                                kind == Category.CLASS && semesters.getSelectedItem() instanceof Semester term ? term : null)
                        : List.of(service.prepareOnce(original, title.getText(), place.buildingId(), start.time(), end.time(),
                                kind, LocalDate.parse(date.getText().strip()), note.getText(), custom, place.customPlace(),
                                kind == Category.CLASS && semesters.getSelectedItem() instanceof Semester term ? term : null));
                if (original != null && original.recurring() && once.isSelected()
                        && !confirm("기존 반복 일정의 모든 요일을 삭제하고 선택한 날짜의 일정 하나로 바꿀까요?", "반복 변경")) return;
                if (service.overlaps(original, proposed) && !confirm("다른 일정과 시간이 겹칩니다. 저장할까요?", "시간 겹침")) return;
                service.apply(original, proposed);
                save.getAsBoolean();
                grid.refresh();
                dispose();
            } catch (java.time.format.DateTimeParseException ex) {
                error.setText("날짜는 2026-11-17 형식으로 입력하세요.");
            } catch (IllegalArgumentException ex) {
                error.setText(ex.getMessage());
            }
        }

        private boolean confirm(String message, String title) {
            return JOptionPane.showConfirmDialog(this, message, title, JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION;
        }
    }

}
