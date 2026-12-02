package campus.ui;

import campus.model.PlannerModel;
import campus.model.PlannerModel.Deadline;
import campus.timetable.TimePicker;
import campus.weather.WeatherBadge;
import campus.weather.WeatherForecast;
import java.awt.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import javax.swing.*;

/** The selected day's checklist, deadlines, and memo. */
final class DailyPlannerPanel extends JPanel {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy년 M월 d일 EEEE", Locale.KOREAN);
    private static final DateTimeFormatter DUE_DATE = DateTimeFormatter.ofPattern("yyyy.MM.dd");
    private static final Color ACTIVE_TEXT = new Color(0x17191C);
    private static final Color COMPLETE_TEXT = new Color(0x707B89);
    private final MainFrame frame;
    private PlannerModel model;
    private final JLabel dateLabel = Theme.heading(" ", 16);
    private final JLabel weatherLabel = Theme.label("", 11, Theme.MUTED);
    private final JLabel taskCount = Theme.label(" ", 12, Theme.MUTED);
    private final JLabel deadlineCount = Theme.label(" ", 11, Theme.MUTED);
    private final JCheckBox showCompleted = Theme.checkBox("완료 항목 보기", false);
    private final JPanel deadlineRows = Theme.transparent(new GridLayout(0, 1, 0, 8));
    private final JButton addTask;
    private final PlannerTimeGrid timeGrid;
    private final JButton addDeadline = Theme.button("+ 추가", false, this::addDeadline);

    private final JTextArea memo = new JTextArea();
    private final JPanel tasks = new JPanel(new GridBagLayout()) {
        @Override public Dimension getPreferredSize() {
            return new Dimension(0, super.getPreferredSize().height);
        }
    };
    private LocalDate date;
    private boolean refreshing;

    DailyPlannerPanel(MainFrame frame, PlannerModel model) {
        super(new BorderLayout(0, 16));
        this.frame = frame;
        this.model = model;
        setOpaque(false);

        JPanel header = Theme.transparent(new FlowLayout(FlowLayout.LEFT, 8, 0));
        header.add(dateLabel);
        header.add(weatherLabel);
        weatherLabel.setVisible(false);
        add(header, BorderLayout.NORTH);

        JPanel columns = Theme.transparent(new GridBagLayout());
        JPanel checklist = Theme.card(new BorderLayout(0, 8));
        checklist.setBackground(Theme.BACKGROUND);
        checklist.setName("planner-checklist");
        checklist.setMinimumSize(new Dimension(384, 160));
        checklist.setPreferredSize(new Dimension(440, 0));
        JPanel taskHeader = Theme.transparent(new BorderLayout(4, 0));
        JPanel taskHeading = Theme.transparent(new GridLayout(0, 1, 0, 4));
        taskHeading.add(Theme.heading("체크리스트", 15));
        taskHeading.add(taskCount);
        taskHeader.add(taskHeading, BorderLayout.CENTER);
        addTask = Theme.button("+ 추가", false, () -> frame.editDeadline(null, date, false));
        addTask.getAccessibleContext().setAccessibleName("체크리스트 추가");
        taskHeader.add(addTask, BorderLayout.EAST);
        checklist.add(taskHeader, BorderLayout.NORTH);
        tasks.setOpaque(false);
        JPanel sheet = new JPanel(new BorderLayout(8, 0)) {
            @Override public void doLayout() {
                Component time = ((BorderLayout) getLayout()).getLayoutComponent(BorderLayout.EAST);
                time.setPreferredSize(new Dimension(Math.min(248, Math.max(188, getWidth() - 208)), 0));
                super.doLayout();
            }
        };
        sheet.setOpaque(false);
        JScrollPane taskScroll = Theme.scroll(tasks);
        taskScroll.setName("planner-goals-scroll");
        taskScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        taskScroll.setMinimumSize(new Dimension(136, 96));
        sheet.add(taskScroll, BorderLayout.CENTER);
        timeGrid = new PlannerTimeGrid(time -> frame.editChecklist(date, time),
                task -> frame.editDeadline(task, date, false));
        JPanel timeColumn = Theme.transparent(new BorderLayout(0, 8));
        JLabel timeHeading = Theme.heading("시간 계획 · 10분 단위", 12);
        timeHeading.setToolTipText("빈 시간 칸을 드래그해 목표 추가 · 목표 더블클릭으로 편집");
        timeColumn.add(timeHeading, BorderLayout.NORTH);
        timeColumn.add(timeGrid.scrollPane(), BorderLayout.CENTER);
        timeColumn.add(Theme.label("파랑: 시간표 · 색상: 목표", 11, Theme.MUTED), BorderLayout.SOUTH);
        sheet.add(timeColumn, BorderLayout.EAST);
        checklist.add(sheet, BorderLayout.CENTER);
        GridBagConstraints column = new GridBagConstraints();
        column.gridx = 0; column.gridy = 0; column.weightx = .72; column.weighty = 1;
        column.fill = GridBagConstraints.BOTH;
        columns.add(checklist, column);

        JPanel notebook = Theme.card(new BorderLayout(0, 12));
        notebook.setBackground(Theme.BACKGROUND);
        notebook.add(Theme.heading("메모", 15), BorderLayout.NORTH);
        Theme.field(memo);
        memo.setLineWrap(true);
        memo.setWrapStyleWord(true);
        memo.getAccessibleContext().setAccessibleName("날짜별 메모");
        Theme.onTextChange(memo, this::saveMemo);
        notebook.add(Theme.scroll(memo), BorderLayout.CENTER);
        JPanel right = Theme.transparent(new GridLayout(2, 1, 0, 12));
        right.setName("planner-notes-deadlines");
        right.setMinimumSize(new Dimension(200, 160));
        right.setPreferredSize(new Dimension(224, 0));
        right.add(deadlinePanel());
        right.add(notebook);
        column.gridx = 1; column.weightx = .28; column.insets = new Insets(0, 8, 0, 0);
        columns.add(right, column);
        add(columns, BorderLayout.CENTER);
    }

    private void addDeadline() { frame.editDeadline(null, date, true); }

    void setScheduleContext(PlannerModel model) {
        this.model = model;
    }

    void refresh(LocalDate selectedDate) {
        refresh(selectedDate, null);
    }

    void refresh(LocalDate selectedDate, WeatherForecast.Day forecast) {
        date = selectedDate;
        dateLabel.setText(date.format(DATE));
        showWeather(forecast);
        String saved = model.dayNote(date);
        if (!memo.getText().equals(saved)) {
            refreshing = true;
            try { memo.setText(saved); }
            finally { refreshing = false; }
        }

        var checklist = model.plannerTasks(date).stream().filter(task -> !task.deadlineLinked())
                .sorted(java.util.Comparator.comparing(Deadline::completed)
                        .thenComparingInt(task -> task.plannedTime() == null ? 1440 : task.plannedTime().startMinute())).toList();
        long completed = checklist.stream().filter(Deadline::completed).count();
        taskCount.setText(completed + " / " + checklist.size() + " 완료");
        tasks.removeAll();
        GridBagConstraints row = new GridBagConstraints();
        row.gridx = 0;
        row.gridy = 0;
        row.weightx = 1;
        row.fill = GridBagConstraints.HORIZONTAL;
        row.insets = new Insets(0, 0, 8, 0);
        if (checklist.isEmpty()) {
            tasks.add(Theme.label("등록된 항목이 없습니다.", 12, Theme.MUTED), row);
            row.gridy++;
        }
        for (Deadline task : checklist) {
            tasks.add(taskRow(task), row);
            row.gridy++;
        }
        row.weighty = 1;
        tasks.add(Theme.transparent(new BorderLayout()), row);
        tasks.revalidate();
        tasks.repaint();
        timeGrid.refresh(model, date);
        refreshDeadlines();
    }

    private JPanel deadlinePanel() {
        JPanel panel = Theme.card(new BorderLayout(0, 8));
        panel.setBackground(Theme.BACKGROUND);
        JPanel heading = Theme.transparent(new BorderLayout(4, 0));
        heading.add(Theme.heading("과제·할일 마감", 15), BorderLayout.CENTER);
        JPanel tools = Theme.transparent(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        addDeadline.getAccessibleContext().setAccessibleName("과제·할일 마감 추가");
        tools.add(addDeadline);
        heading.add(tools, BorderLayout.EAST);
        showCompleted.setName("show-completed-deadlines");
        showCompleted.setFont(Theme.font(11, Font.PLAIN));
        showCompleted.setForeground(Theme.MUTED);
        showCompleted.addActionListener(e -> {
            if (frame == null) setCompletedTasksVisible(showCompleted.isSelected());
            else frame.setCompletedTasksVisible(showCompleted.isSelected());
        });
        JPanel filter = Theme.transparent(new BorderLayout(8, 0));
        filter.add(deadlineCount, BorderLayout.WEST);
        filter.add(showCompleted, BorderLayout.EAST);
        JPanel header = Theme.transparent(new BorderLayout(0, 4));
        header.add(heading, BorderLayout.NORTH);
        header.add(filter, BorderLayout.SOUTH);
        panel.add(header, BorderLayout.NORTH);
        JPanel rows = new JPanel(new BorderLayout()) {
            @Override public Dimension getPreferredSize() {
                return new Dimension(0, super.getPreferredSize().height);
            }
        };
        rows.setOpaque(false);
        rows.add(deadlineRows, BorderLayout.NORTH);
        panel.add(Theme.scroll(rows), BorderLayout.CENTER);
        return panel;
    }

    void setCompletedTasksVisible(boolean visible) {
        showCompleted.setSelected(visible);
        if (date != null) refreshDeadlines();
    }

    private void refreshDeadlines() {
        var visible = model.deadlines().stream()
                .filter(deadline -> !date.isAfter(deadline.date()))
                .toList();
        deadlineRows.removeAll();
        long pendingCount = visible.stream().filter(deadline -> !deadline.completed()).count();
        deadlineCount.setText("미완료 " + pendingCount + "개");
        visible.stream().filter(deadline -> showCompleted.isSelected() || !deadline.completed())
                .sorted(java.util.Comparator.comparing(Deadline::completed))
                .forEach(deadline -> deadlineRows.add(deadlineCard(deadline)));
        if (deadlineRows.getComponentCount() == 0) {
            deadlineRows.add(Theme.label(visible.isEmpty() ? "표시할 마감이 없습니다." : "모든 과제·할일을 완료했습니다.", 12, Theme.MUTED));
        }
        deadlineRows.revalidate();
        deadlineRows.repaint();
    }

    private JPanel deadlineCard(Deadline deadline) {
        long days = ChronoUnit.DAYS.between(date, deadline.date());
        String status = deadline.completed() ? "완료" : days == 0 ? "D-day · 마감일" : "D-" + days + " · " + days + "일 남음";
        String due = deadline.date().format(DUE_DATE);
        String title = Theme.html(deadline.displayTitle());
        JButton item = Theme.button("<html>" + title + "<br><small>" + deadline.taskCategory() + " · " + due + " · " + status + "</small></html>",
                false, () -> frame.editDeadline(deadline, deadline.plannerDate(), true));
        item.setName("deadline:" + deadline.id());
        item.setPreferredSize(new Dimension(0, 80));
        item.setHorizontalAlignment(SwingConstants.LEFT);
        item.setToolTipText("<html>" + title + " · " + due + " · " + status + "</html>");
        item.setForeground(deadline.completed() ? Theme.MUTED : days == 0 ? Theme.TODAY_TEXT : Theme.INK);
        JCheckBox complete = Theme.checkBox("",deadline.completed());
        complete.setToolTipText("완료 상태 변경");
        complete.getAccessibleContext().setAccessibleName(deadline.displayTitle() + " 완료");
        complete.addActionListener(e -> frame.toggleDailyTask(deadline));
        JPanel row = Theme.transparent(new BorderLayout(4, 0));
        row.add(complete, BorderLayout.WEST);
        row.add(item, BorderLayout.CENTER);
        return row;
    }

    void showWeather(WeatherForecast.Day forecast) {
        weatherLabel.setIcon(forecast == null ? null : new WeatherBadge(forecast, weatherLabel.getFontMetrics(weatherLabel.getFont())));
        String description = forecast == null ? null : forecast.description();
        weatherLabel.setToolTipText(description);
        weatherLabel.getAccessibleContext().setAccessibleName(description);
        weatherLabel.setVisible(forecast != null);
    }

    void focusAddTask() {
        addTask.requestFocusInWindow();
    }

    private JPanel taskRow(Deadline task) {
        JPanel row = Theme.transparent(new BorderLayout(4, 4));
        row.setOpaque(false);
        row.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.LINE),
                BorderFactory.createEmptyBorder(4, 0, 8, 0)));
        JCheckBox checkbox = Theme.checkBox(task.displayTitle(), task.completed());
        checkbox.setName("daily-task:" + task.id());
        checkbox.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 4, 0, 0,
                task.completed() ? Theme.LINE : new Color(task.color().rgb())), BorderFactory.createEmptyBorder(0, 4, 0, 0)));
        checkbox.setBorderPainted(true);
        checkbox.setToolTipText("<html>" + Theme.html(task.displayTitle()) + "</html>");
        checkbox.setFont(Theme.font(13, Font.BOLD));
        checkbox.setForeground(task.completed() ? COMPLETE_TEXT : ACTIVE_TEXT);
        checkbox.addActionListener(e -> frame.toggleDailyTask(task));
        row.add(checkbox, BorderLayout.NORTH);
        JPanel actions = Theme.transparent(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        JButton edit = Theme.button("수정", false, () -> frame.editDeadline(task, task.plannerDate(), false));
        edit.setName("daily-edit:" + task.id());
        edit.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        edit.getAccessibleContext().setAccessibleName(task.displayTitle() + " 수정");
        edit.setToolTipText("목표·시간·우선순위·색상·내용 수정");
        JButton delete = Theme.deleteButton("삭제", () -> frame.deleteDailyTask(task));
        delete.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        delete.getAccessibleContext().setAccessibleName(task.displayTitle() + " 삭제");
        actions.add(edit);
        actions.add(delete);
        JPanel details = Theme.transparent(new BorderLayout(0, 4));
        JPanel meta = Theme.transparent(new BorderLayout(4, 0));
        meta.add(priorityBadge(task), BorderLayout.WEST);
        meta.add(actions, BorderLayout.EAST);
        details.add(meta, BorderLayout.NORTH);
        JPanel body = Theme.transparent(new BorderLayout(0, 4));
        if (task.plannedTime() != null) {
            var time = task.plannedTime();
            body.add(Theme.label(TimePicker.display(time.start()) + "–" + TimePicker.display(time.end()), 11, Theme.MUTED), BorderLayout.NORTH);
        }
        if (!task.note().isBlank()) {
            JTextArea description = new JTextArea(task.note().strip()) {
                @Override public Dimension getPreferredSize() {
                    int width = Math.max(96, tasks.getWidth() - 4);
                    var view = getUI().getRootView(this);
                    view.setSize(width, Integer.MAX_VALUE);
                    return new Dimension(width, (int) Math.ceil(view.getPreferredSpan(javax.swing.text.View.Y_AXIS)));
                }
            };
            description.setLineWrap(true);
            description.setWrapStyleWord(true);
            description.setEditable(false);
            description.setFocusable(false);
            description.setCaret(new javax.swing.text.DefaultCaret() {
                @Override protected void adjustVisibility(Rectangle rectangle) { /* 읽기 전용 내용은 목록을 스크롤하지 않는다. */ }
            });
            description.setOpaque(false);
            description.setFont(Theme.font(12, Font.PLAIN));
            description.setForeground(task.completed() ? COMPLETE_TEXT : ACTIVE_TEXT);
            description.getAccessibleContext().setAccessibleName(task.displayTitle() + " 내용");
            description.setToolTipText("<html>" + Theme.html(task.note()).replaceAll("\\R", "<br>") + "</html>");
            body.add(description, BorderLayout.CENTER);
        }
        details.add(body, BorderLayout.CENTER);
        row.add(details, BorderLayout.CENTER);
        return row;
    }

    private static JLabel priorityBadge(Deadline task) {
        Color marker = task.completed() ? new Color(0xEDF0F3) : new Color(task.color().rgb());
        JLabel badge = new JLabel("우선순위 " + task.priority()) {
            @Override protected void paintComponent(Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(marker);
                g.fillRoundRect(0, 3, getWidth(), getHeight() - 5, 7, 7);
                g.setColor(Theme.pastelOutline(marker));
                g.drawRoundRect(0, 3, getWidth() - 1, getHeight() - 6, 7, 7);
                g.dispose();
                super.paintComponent(graphics);
            }
        };
        badge.setFont(Theme.font(11, Font.BOLD));
        badge.setName("task-priority:" + task.id());
        badge.setForeground(task.completed() ? COMPLETE_TEXT : ACTIVE_TEXT);
        badge.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        return badge;
    }

    private void saveMemo() {
        if (refreshing || date == null) return;
        model.setDayNote(date, memo.getText());
        frame.noteChanged();
    }
}
