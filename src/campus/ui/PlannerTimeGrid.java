package campus.ui;

import campus.model.PlannerModel;
import campus.model.PlannerModel.Deadline;
import campus.model.PlannerModel.Occurrence;
import campus.model.PlannerModel.TaskTime;
import campus.timetable.TimePicker;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Area;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import javax.swing.*;

/** 하루를 144개의 10분 칸으로 표현한다. 수업은 참고 배경이며 목표와 별도로 유지한다. */
final class PlannerTimeGrid extends JPanel implements Scrollable {
    static final int HOURS = 24, COLUMNS = 6, ROW_HEIGHT = 32, LABEL_WIDTH = 36;
    private static final Color AXIS_BACKGROUND = new Color(0xF0F4FA);
    private static final Color BUSY = new Color(0xE9EFF9), SELECTED = new Color(0xABC9FF);
    private final Consumer<TaskTime> add;
    private final Consumer<Deadline> edit;
    private List<Occurrence> schedule = List.of();
    private List<Deadline> tasks = List.of();
    private PlannerModel model;
    private LocalDate date;
    private int anchor = -1, lead = -1;
    private Point pressed;
    private boolean dragging;

    PlannerTimeGrid(Consumer<TaskTime> add, Consumer<Deadline> edit) {
        this.add = add;
        this.edit = edit;
        setName("planner-time-grid");
        setBackground(Theme.BACKGROUND);
        setFont(Theme.font(12, Font.PLAIN));
        setForeground(Theme.MUTED);
        setFocusable(true);
        setToolTipText("");
        getAccessibleContext().setAccessibleName("하루 10분 시간 격자");
        getAccessibleContext().setAccessibleDescription("드래그하여 목표 시간 선택. 옅은 파랑은 시간표 일정. 목표 더블클릭으로 편집.");
        MouseAdapter mouse = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                requestFocusInWindow();
                anchor = cellAt(e.getPoint(), false);
                lead = anchor;
                pressed = e.getPoint();
                dragging = false;
            }
            @Override public void mouseDragged(MouseEvent e) {
                if (anchor < 0 || pressed == null) return;
                dragging |= pressed.distance(e.getPoint()) >= 4;
                lead = cellAt(e.getPoint(), true);
                scrollRectToVisible(new Rectangle(0, lead / COLUMNS * ROW_HEIGHT, getWidth(), ROW_HEIGHT));
                repaint();
            }
            @Override public void mouseReleased(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e) || anchor < 0) return;
                TaskTime range = dragging ? range(anchor, cellAt(e.getPoint(), true)) : null;
                clearSelection();
                if (range != null) add.accept(range);
            }
            @Override public void mouseClicked(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e) || e.getClickCount() != 2) return;
                int cell = cellAt(e.getPoint(), false);
                if (cell < 0) return;
                Deadline task = tasks.stream().filter(item -> overlaps(item.plannedTime(), cell)).findFirst().orElse(null);
                if (task == null) add.accept(range(cell, cell));
                else edit.accept(task);
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("ESCAPE"), "cancel-selection");
        getActionMap().put("cancel-selection", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { clearSelection(); }
        });
    }

    void refresh(PlannerModel current, LocalDate selected) {
        boolean changed = model != current || !selected.equals(date);
        model = current;
        date = selected;
        schedule = model.occurrences(date).stream().filter(item -> !item.canceled()).toList();
        tasks = model.plannerTasks(date).stream().filter(item -> !item.deadlineLinked() && item.plannedTime() != null).toList();
        clearSelection();
        if (changed) {
            int firstMinute = Math.min(480, tasks.stream().mapToInt(item -> item.plannedTime().startMinute()).min().orElse(480));
            SwingUtilities.invokeLater(() -> {
                if (model == current && selected.equals(date) && getParent() instanceof JViewport viewport)
                    viewport.setViewPosition(new Point(0, Math.min(firstMinute / 60 * ROW_HEIGHT,
                            Math.max(0, (getHeight() - viewport.getHeight()) / ROW_HEIGHT * ROW_HEIGHT))));
            });
        }
        repaint();
    }

    JScrollPane scrollPane() {
        JScrollPane scroll = Theme.scroll(this);
        scroll.setName("planner-time-scroll");
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setPreferredSize(new Dimension(248, 0));
        scroll.setMinimumSize(new Dimension(188, 96));
        scroll.getVerticalScrollBar().setUnitIncrement(ROW_HEIGHT);
        JPanel header = new JPanel(new GridLayout(1, 1)) {
            @Override protected void paintComponent(Graphics graphics) {
                super.paintComponent(graphics);
                Graphics2D g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g.setFont(PlannerTimeGrid.this.getFont());
                g.setColor(Theme.MUTED);
                FontMetrics metrics = g.getFontMetrics();
                int baseline = (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent();
                g.drawString("시", (LABEL_WIDTH - metrics.stringWidth("시")) / 2, baseline);
                for (int col = 0; col < COLUMNS; col++) {
                    String text = Integer.toString((col + 1) * 10);
                    int x = xAt(col) + (xAt(col + 1) - xAt(col) - metrics.stringWidth(text)) / 2;
                    g.drawString(text, x, baseline);
                }
                g.setColor(Theme.LINE);
                g.drawLine(0, getHeight() - 1, getWidth(), getHeight() - 1);
                g.dispose();
            }
        };
        header.setBackground(AXIS_BACKGROUND);
        header.setPreferredSize(new Dimension(0, 32));
        scroll.setColumnHeaderView(header);
        return scroll;
    }

    static TaskTime range(int first, int last) {
        return TaskTime.ofMinutes(Math.min(first, last) * 10, (Math.max(first, last) + 1) * 10);
    }

    private int xAt(int column) { return LABEL_WIDTH + column * Math.max(COLUMNS, getWidth() - LABEL_WIDTH) / COLUMNS; }

    int cellAt(Point point, boolean clamp) {
        if (!clamp && (point.x < LABEL_WIDTH || point.x >= getWidth() || point.y < 0 || point.y >= HOURS * ROW_HEIGHT)) return -1;
        int column = Math.max(0, Math.min(COLUMNS - 1, (point.x - LABEL_WIDTH) * COLUMNS / Math.max(COLUMNS, getWidth() - LABEL_WIDTH)));
        int hour = Math.max(0, Math.min(HOURS - 1, Math.floorDiv(point.y, ROW_HEIGHT)));
        return hour * COLUMNS + column;
    }

    private void clearSelection() {
        anchor = lead = -1;
        pressed = null;
        dragging = false;
        repaint();
    }

    private static double minute(LocalTime time) { return time.equals(LocalTime.MAX) ? 1440 : time.toNanoOfDay() / 60_000_000_000.0; }
    private static boolean overlaps(TaskTime time, int cell) {
        return time.startMinute() < (cell + 1) * 10 && time.endMinute() > cell * 10;
    }
    private boolean busy(int cell) {
        return schedule.stream().anyMatch(item -> minute(item.event().start()) < (cell + 1) * 10 && minute(item.event().end()) > cell * 10);
    }

    private static Color taskColor(Deadline task) {
        if (task.completed()) return new Color(0xE6E9ED);
        return new Color(task.color().rgb());
    }

    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(getFont());
        FontMetrics metrics = g.getFontMetrics();
        g.setColor(AXIS_BACKGROUND);
        g.fillRect(0, 0, LABEL_WIDTH, getHeight());
        Map<Deadline, Area> regions = new LinkedHashMap<>();
        for (int hour = 0; hour < HOURS; hour++) {
            int y = hour * ROW_HEIGHT;
            g.setColor(getForeground());
            String hourLabel = String.format("%02d", hour);
            g.drawString(hourLabel, (LABEL_WIDTH - metrics.stringWidth(hourLabel)) / 2,
                    y + (ROW_HEIGHT - metrics.getHeight()) / 2 + metrics.getAscent());
            for (int col = 0; col < COLUMNS; col++) {
                int cell = hour * COLUMNS + col, x = xAt(col), width = xAt(col + 1) - x;
                boolean busy = busy(cell);
                if (busy) { g.setColor(BUSY); g.fillRect(x, y, width, ROW_HEIGHT); }
                Deadline task = tasks.stream().filter(item -> overlaps(item.plannedTime(), cell)).findFirst().orElse(null);
                if (task != null) {
                    regions.computeIfAbsent(task, ignored -> new Area()).add(new Area(new Rectangle(x, y, width, ROW_HEIGHT)));
                    g.setColor(taskColor(task));
                    g.fillRect(x, y, width, ROW_HEIGHT);
                }
                if (busy && task != null) { g.setColor(new Color(0x91B1E3)); g.fillRect(x + 2, y + ROW_HEIGHT - 4, width - 4, 2); }
                if (dragging && cell >= Math.min(anchor, lead) && cell <= Math.max(anchor, lead)) {
                    g.setColor(SELECTED); g.fillRect(x + 1, y + 1, width - 2, ROW_HEIGHT - 2);
                }
            }
            g.setColor(Theme.LINE);
            g.drawLine(0, y, getWidth(), y);
        }
        g.setColor(Theme.LINE);
        for (int col = 0; col <= COLUMNS; col++) g.drawLine(xAt(col), 0, xAt(col), getHeight());
        g.drawLine(0, getHeight() - 1, getWidth(), getHeight() - 1);
        // 목표별 칸을 합친 도형의 외곽만 그려, 행을 넘어가도 내부에 굵은 경계가 생기지 않는다.
        for (var entry : regions.entrySet()) {
            Graphics2D border = (Graphics2D) g.create();
            border.clip(entry.getValue());
            border.setColor(Theme.pastelOutline(taskColor(entry.getKey())));
            border.setStroke(new BasicStroke(3));
            border.draw(entry.getValue());
            border.dispose();
        }
        g.dispose();
    }

    @Override public String getToolTipText(MouseEvent event) {
        int cell = cellAt(event.getPoint(), false);
        if (cell < 0) return null;
        TaskTime time = range(cell, cell);
        StringBuilder text = new StringBuilder("<html>").append(TimePicker.display(time.start())).append("–").append(TimePicker.display(time.end()));
        schedule.stream().filter(item -> minute(item.event().start()) < (cell + 1) * 10 && minute(item.event().end()) > cell * 10)
                .forEach(item -> text.append("<br>시간표 · ").append(Theme.html(item.event().title())));
        tasks.stream().filter(item -> overlaps(item.plannedTime(), cell)).forEach(item -> text.append("<br>목표 · ").append(Theme.html(item.title())));
        return text.append("</html>").toString();
    }

    @Override public Dimension getPreferredSize() { return new Dimension(232, HOURS * ROW_HEIGHT); }
    @Override public Dimension getPreferredScrollableViewportSize() { return new Dimension(232, 448); }
    @Override public int getScrollableUnitIncrement(Rectangle r, int orientation, int direction) { return ROW_HEIGHT; }
    @Override public int getScrollableBlockIncrement(Rectangle r, int orientation, int direction) { return Math.max(ROW_HEIGHT, r.height - ROW_HEIGHT); }
    @Override public boolean getScrollableTracksViewportWidth() { return true; }
    @Override public boolean getScrollableTracksViewportHeight() { return false; }
}
