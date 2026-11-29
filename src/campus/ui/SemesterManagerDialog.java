package campus.ui;

import campus.model.PlannerModel;
import campus.model.Semester;
import java.awt.*;
import java.time.LocalDate;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.swing.*;

/** 시간표와 수업 편집창이 함께 사용하는 학기 설정. */
public final class SemesterManagerDialog extends JDialog {
    private final PlannerModel model;
    private final BooleanSupplier persist;
    private final LocalDate referenceDate;
    private final DefaultListModel<Semester> entries = new DefaultListModel<>();
    private final JList<Semester> list = new JList<>(entries);
    private final JTextField name = new JTextField();
    private final DatePicker start, end;
    private final JCheckBox assign = new JCheckBox();
    private final DefaultListModel<String> targetEntries=new DefaultListModel<>();
    private final JList<String> targets=new JList<>(targetEntries);
    private final JScrollPane targetPreview=Theme.scroll(targets);
    private final JLabel error = Theme.label(" ", 12, Theme.WARNING);
    private final JButton save = Theme.button("추가", true, this::save);
    private final JButton delete = Theme.deleteButton("학기 삭제", this::delete);
    private String editingId, lastSavedId;
    private boolean updating;

    public static Semester open(Component owner, PlannerModel model, BooleanSupplier persist,
                                LocalDate date, Semester preferred) {
        Window window = owner instanceof Window parent ? parent : SwingUtilities.getWindowAncestor(owner);
        SemesterManagerDialog dialog = new SemesterManagerDialog(window, model, persist, date, preferred);
        dialog.setVisible(true);
        return model.semester(dialog.lastSavedId);
    }

    public SemesterManagerDialog(Window owner, PlannerModel model, BooleanSupplier persist,
                                 LocalDate date, Semester preferred) {
        super(owner, "학기 설정", ModalityType.APPLICATION_MODAL);
        this.model = model;
        this.persist = persist;
        this.referenceDate = date;
        start=new DatePicker(date);end=new DatePicker(date.plusMonths(4).minusDays(1));
        lastSavedId = preferred == null ? null : preferred.id();
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JPanel content = new JPanel(new BorderLayout(16, 16));
        content.setBackground(Color.WHITE);
        content.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        content.add(Theme.heading("학기 설정", 18), BorderLayout.NORTH);
        JPanel browser = Theme.transparent(new BorderLayout(0, 8));
        browser.setPreferredSize(new Dimension(208, 0));
        list.setName("semester-list");
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setFont(Theme.font(13, Font.PLAIN));
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> view, Object value, int index, boolean selected, boolean focus) {
                Semester semester = (Semester) value;
                return super.getListCellRendererComponent(view, "<html>" + Theme.html(semester.name())
                        + "<br><small>" + semester.start() + " ~ " + semester.end() + "</small></html>", index, selected, focus);
            }
        });
        list.addListSelectionListener(e -> { if (!updating && !e.getValueIsAdjusting()) load(list.getSelectedValue()); });
        browser.add(Theme.scroll(list), BorderLayout.CENTER);
        JButton add = Theme.button("+ 새 학기", false, () -> {
            updating = true;
            try { list.clearSelection(); } finally { updating = false; }
            load(null);
            name.requestFocusInWindow();
        });
        add.setName("semester-new");
        browser.add(add, BorderLayout.SOUTH);
        JPanel center = Theme.transparent(new BorderLayout(16, 0));
        center.add(browser, BorderLayout.WEST);
        JPanel fields = Theme.transparent(new GridBagLayout());
        GridBagConstraints row = new GridBagConstraints();
        row.gridx = 0; row.gridy = 0; row.weightx = 1; row.fill = GridBagConstraints.HORIZONTAL;
        row.insets = new Insets(0, 0, 8, 0);
        Theme.field(name);
        name.setName("semester-name"); start.setName("semester-start"); end.setName("semester-end");
        name.setToolTipText("예: 2027년 1학기, 여름 계절학기");
        fields.add(field("학기 이름", name), row); row.gridy++;
        fields.add(field("시작일", start), row); row.gridy++;
        fields.add(field("종료일", end), row); row.gridy++;
        assign.setOpaque(false);
        assign.setName("semester-assign-unassigned");
        assign.setFont(Theme.font(12, Font.PLAIN));
        assign.setToolTipText("아래 목록의 반복 수업을 모두 이 학기에 연결합니다.");
        fields.add(assign, row); row.gridy++;
        targets.setName("semester-unassigned-targets");targets.setFont(Theme.font(12,Font.PLAIN));
        targets.putClientProperty("html.disable",true);targets.setVisibleRowCount(3);targets.setFixedCellHeight(24);
        targets.setCellRenderer(new DefaultListCellRenderer(){
            @Override public Component getListCellRendererComponent(JList<?> list,Object value,int index,boolean selected,boolean focus){
                super.getListCellRendererComponent(list,value,index,selected,focus);putClientProperty("html.disable",true);
                setBorder(BorderFactory.createEmptyBorder(4,0,4,0));return this;
            }
        });
        targets.setBorder(BorderFactory.createEmptyBorder(4,8,4,8));
        targets.getAccessibleContext().setAccessibleName("연결될 미지정 반복 수업");
        targetPreview.setPreferredSize(new Dimension(0,88));fields.add(targetPreview,row);row.gridy++;
        fields.add(Theme.label("기간은 실제 학사 일정에 맞게 입력하세요.", 12, Theme.MUTED), row);
        JPanel form = Theme.transparent(new BorderLayout());form.add(fields,BorderLayout.NORTH);
        center.add(Theme.scroll(form), BorderLayout.CENTER);
        content.add(center, BorderLayout.CENTER);
        JPanel footer = Theme.transparent(new BorderLayout(0, 8));
        error.setName("semester-error"); footer.add(error, BorderLayout.NORTH);
        JPanel actions = Theme.transparent(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        delete.setName("semester-delete"); save.setName("semester-save");
        actions.add(delete); actions.add(save); actions.add(Theme.button("닫기", false, this::dispose));
        footer.add(actions, BorderLayout.SOUTH); content.add(footer, BorderLayout.SOUTH);
        setContentPane(content);
        getRootPane().setDefaultButton(save);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setSize(760, 584); setMinimumSize(new Dimension(640, 460)); setLocationRelativeTo(owner);
        reload(preferred);
    }

    private static JPanel field(String text, JComponent input) {
        JPanel panel = Theme.transparent(new BorderLayout(0, 4));
        JLabel label = Theme.label(text, 12, Theme.INK); label.setLabelFor(input);
        input.getAccessibleContext().setAccessibleName(text);
        panel.add(label, BorderLayout.NORTH); panel.add(input, BorderLayout.CENTER); return panel;
    }

    private void reload(Semester selected) {
        updating = true;
        try {
            entries.clear(); model.semesters().forEach(entries::addElement);
            list.setSelectedValue(selected, true);
        } finally { updating = false; }
        load(selected);
    }

    private void load(Semester semester) {
        editingId = semester == null ? null : semester.id();
        name.setText(semester == null ? "" : semester.name());
        start.setDate(semester == null ? referenceDate : semester.start());
        end.setDate(semester == null ? referenceDate.plusMonths(4).minusDays(1) : semester.end());
        assign.setText("미지정 반복 수업 연결 (" + model.unassignedClasses() + "개)");
        assign.setSelected(false); assign.setEnabled(model.unassignedClasses() > 0);
        targetEntries.clear();
        for(var event:model.unassignedClassEvents())targetEntries.addElement(event.title()+" · "
                +event.weekday().getDisplayName(java.time.format.TextStyle.SHORT,java.util.Locale.KOREAN)+" "
                +campus.timetable.TimePicker.display(event.start())+"–"+campus.timetable.TimePicker.display(event.end()));
        targetPreview.setVisible(!targetEntries.isEmpty());
        save.setText(semester == null ? "학기 추가" : "수정 저장");
        delete.setEnabled(semester != null); error.setText(" ");
        error.setForeground(Theme.WARNING);
    }

    private void save() {
        error.setForeground(Theme.WARNING);
        try {
            Semester semester = new Semester(editingId == null ? UUID.randomUUID().toString() : editingId,
                    name.getText(), start.date(), end.date());
            model.putSemester(semester);
            if (assign.isSelected()) model.assignUnassignedClasses(semester);
            lastSavedId = semester.id();
            boolean saved = persist.getAsBoolean();
            reload(semester);
            if (saved) error.setForeground(Theme.MUTED);
            error.setText(saved ? "저장했습니다." : "변경 내용이 앱에 남아 있습니다. 저장을 다시 시도해 주세요.");
        } catch (IllegalArgumentException ex) { error.setText(ex.getMessage()); }
    }

    private void delete() {
        Semester semester = model.semester(editingId);
        if (semester == null) return;
        int answer = JOptionPane.showConfirmDialog(this, "'" + semester.name() + "' 학기를 삭제할까요?\n"
                + "연결된 수업은 학기 미지정으로 바뀌고 자료 파일은 보존됩니다.", "학기 삭제", JOptionPane.YES_NO_OPTION);
        if (answer != JOptionPane.YES_OPTION) return;
        model.removeSemester(semester.id());
        boolean saved = persist.getAsBoolean();
        if (semester.id().equals(lastSavedId)) lastSavedId = null;
        reload(null);
        if (!saved) error.setText("변경 내용이 앱에 남아 있습니다. 저장을 다시 시도해 주세요.");
    }
}
