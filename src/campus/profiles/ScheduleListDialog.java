package campus.profiles;

import campus.profiles.ScheduleProfiles.Profile;
import campus.ui.Theme;
import java.awt.*;
import java.util.function.Consumer;
import javax.swing.*;

public final class ScheduleListDialog extends JDialog {
    private final JPanel rows = Theme.transparent(new GridLayout(0, 1, 0, 8));
    private final Consumer<Profile> apply;
    private final Consumer<Profile> rename;
    private final Consumer<Profile> delete;

    public ScheduleListDialog(Window owner, Consumer<Profile> apply, Runnable create, Runnable importFile,
            Consumer<Profile> rename, Consumer<Profile> delete) {
        super(owner, "시간표 목록", ModalityType.MODELESS);
        this.apply = apply;
        this.rename = rename;
        this.delete = delete;
        JPanel content = Theme.card(new BorderLayout());
        JPanel list = Theme.transparent(new BorderLayout());
        list.add(rows, BorderLayout.NORTH);
        content.add(Theme.scroll(list), BorderLayout.CENTER);
        JPanel actions = Theme.transparent(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        actions.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));
        actions.add(Theme.button("가져오기", false, importFile));
        actions.add(Theme.button("새 시간표", true, create));
        content.add(actions, BorderLayout.SOUTH);
        setContentPane(content);
        setDefaultCloseOperation(HIDE_ON_CLOSE);
        getRootPane().registerKeyboardAction(e -> setVisible(false), KeyStroke.getKeyStroke("ESCAPE"),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        setMinimumSize(new Dimension(300, 240));
        setSize(340, 330);
        setLocationRelativeTo(owner);
    }

    public void refresh(ScheduleProfiles schedules, Profile active) {
        rows.removeAll();
        rows.add(Theme.button("기본 시간표", active == null, () -> apply.accept(null)));
        for (Profile profile : schedules.all()) {
            boolean selected = active != null && active.id().equals(profile.id());
            JButton button = Theme.button("", selected, () -> {
                apply.accept(profile);
            });
            button.putClientProperty("html.disable", true);
            button.setText(profile.name());
            button.setToolTipText(profile.name());
            button.setHorizontalAlignment(SwingConstants.LEFT);
            JPanel row = Theme.transparent(new BorderLayout(6, 0));
            row.add(button, BorderLayout.CENTER);
            row.add(manageButton(profile, button), BorderLayout.EAST);
            rows.add(row);
        }
        if (!schedules.unreadableFiles().isEmpty()) {
            JLabel warning = Theme.label("읽을 수 없는 시간표 " + schedules.unreadableFiles().size() + "개",
                    12, Theme.WARNING);
            warning.setToolTipText(String.join(", ", schedules.unreadableFiles()));
            rows.add(warning);
        }
        rows.revalidate();
        rows.repaint();
    }

    /** 시간표 옆 관리 버튼과 우클릭에서 같은 "이름 변경 / 삭제" 메뉴를 엽니다. 기본 시간표에는 붙이지 않습니다. */
    private JButton manageButton(Profile profile, JButton row) {
        JPopupMenu menu = new JPopupMenu();
        menu.setName("schedule-menu:" + profile.id());
        menu.add(menuItem("schedule-rename", "이름 변경", Theme.INK, () -> rename.accept(profile)));
        menu.add(menuItem("schedule-delete", "삭제", Theme.WARNING, () -> delete.accept(profile)));
        row.setComponentPopupMenu(menu);
        JButton manage = Theme.quietButton("", "settings", () -> { });
        manage.setName("schedule-manage:" + profile.id());
        manage.setComponentPopupMenu(menu);
        manage.addActionListener(e -> menu.show(manage, 0, manage.getHeight()));
        manage.setToolTipText("시간표 관리");
        manage.getAccessibleContext().setAccessibleName(profile.name() + " 시간표 관리");
        return manage;
    }

    /** Windows 기본 메뉴는 체크 표시 자리를 비워 두어 글씨가 가운데로 밀리므로, 글씨를 왼쪽부터 직접 그립니다. */
    private static JMenuItem menuItem(String name, String text, Color color, Runnable action) {
        JMenuItem item = new JMenuItem(text) {
            @Override protected void paintComponent(Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g.setColor(isArmed() ? Theme.PALE_BLUE : Color.WHITE);
                g.fillRect(0, 0, getWidth(), getHeight());
                g.setFont(getFont());
                g.setColor(getForeground());
                FontMetrics metrics = g.getFontMetrics();
                g.drawString(getText(), 12, (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent());
                g.dispose();
            }

            @Override public Dimension getPreferredSize() {
                FontMetrics metrics = getFontMetrics(getFont());
                return new Dimension(Math.max(120, metrics.stringWidth(getText()) + 36), metrics.getHeight() + 14);
            }
        };
        item.setName(name);
        item.setForeground(color);
        item.addActionListener(e -> action.run());
        return item;
    }

}
