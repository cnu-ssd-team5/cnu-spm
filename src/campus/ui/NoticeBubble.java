package campus.ui;

import java.awt.*;
import java.awt.event.HierarchyBoundsAdapter;
import java.awt.event.HierarchyBoundsListener;
import java.awt.event.HierarchyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/**
 * 알림이 올 때 시계 아래에 잠시 보이는 말풍선입니다.
 * 별도 창이 아니라 앱 창 위에 겹쳐 그리므로 창을 따라 움직이고 입력 포커스를 빼앗지 않습니다.
 */
final class NoticeBubble extends JPanel {
    static final int VISIBLE_MS = 8000;
    private static final String NOTICE_PREFIX = "알림 · "; // NotificationCenter가 붙이는 머리말
    private static final int TEXT_WIDTH = 240;
    private static final int MAX_MESSAGE = 160;
    private static final int GAP = 6;
    private static final int MARGIN = 8;
    private static final int SHADOW = 3;

    private final JComponent anchor;
    private final JLabel title = Theme.heading("", 13);
    private final JLabel message = Theme.label("", 12, Theme.INK);
    private final javax.swing.Timer hideTimer = new javax.swing.Timer(VISIBLE_MS, e -> expire());
    private final HierarchyBoundsListener follow = new HierarchyBoundsAdapter() {
        @Override public void ancestorMoved(HierarchyEvent e) { place(); }
        @Override public void ancestorResized(HierarchyEvent e) { place(); }
    };
    private Color accent = Theme.BLUE;
    private JLayeredPane host;

    NoticeBubble(JComponent anchor) {
        super(new BorderLayout(8, 0));
        this.anchor = anchor;
        setName("notice-bubble");
        setOpaque(false);
        setBorder(new EmptyBorder(10, 16, 10 + SHADOW, 8));
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        hideTimer.setRepeats(false);

        title.setName("notice-bubble-title");
        title.putClientProperty("html.disable", true);
        message.setName("notice-bubble-message");
        JPanel text = Theme.transparent(new BorderLayout(0, 3));
        text.add(title, BorderLayout.NORTH);
        text.add(message, BorderLayout.CENTER);
        add(text, BorderLayout.CENTER);

        JButton close = Theme.button("×", false, this::dismiss);
        close.putClientProperty("button.flat", true);
        close.setName("notice-bubble-close");
        close.setBorder(new EmptyBorder(0, 6, 2, 6));
        close.setToolTipText("알림 닫기");
        close.getAccessibleContext().setAccessibleName("알림 닫기");
        JPanel side = Theme.transparent(new BorderLayout());
        side.add(close, BorderLayout.NORTH);
        add(side, BorderLayout.EAST);

        // 말풍선 아무 곳이나 누르면 닫힙니다.
        addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { dismiss(); }
        });
    }

    /** 새 알림이 오면 기존 말풍선 내용을 바꾸고 표시 시간을 다시 셉니다. */
    void show(String text) {
        String[] parts = split(text);
        accent = parts[2] == null ? Theme.BLUE : Theme.WARNING;
        title.setText(parts[0]);
        String body = parts[1].length() > MAX_MESSAGE ? parts[1].substring(0, MAX_MESSAGE) + "…" : parts[1];
        message.setText("<html><div style='width:" + TEXT_WIDTH + "px'>" + Theme.html(body) + "</div></html>");
        getAccessibleContext().setAccessibleName(parts[0]);
        getAccessibleContext().setAccessibleDescription(parts[1]);

        JRootPane root = SwingUtilities.getRootPane(anchor);
        if (root == null || !anchorVisible(root)) {
            dismiss(); // 창이 없거나 시계가 가려져 있으면 툴팁·윈도우 알림만 사용합니다.
            return;
        }
        JLayeredPane layers = root.getLayeredPane();
        if (host != layers) {
            dismiss();
            host = layers;
            host.add(this, JLayeredPane.POPUP_LAYER);
            anchor.addHierarchyBoundsListener(follow);
        }
        place();
        hideTimer.restart();
    }

    void dismiss() {
        hideTimer.stop();
        if (host == null) return;
        Rectangle area = getBounds();
        host.remove(this);
        host.repaint(area);
        host = null;
        anchor.removeHierarchyBoundsListener(follow);
    }

    boolean isDisplayed() { return host != null; }

    /** "알림 · 제목: 내용" 형식이면 제목과 내용을 나누고, 그 외 문구는 안내 메시지로 표시합니다. */
    static String[] split(String text) {
        String body = text == null ? "" : text.strip();
        if (!body.startsWith(NOTICE_PREFIX)) return new String[] {"안내", body, "plain"};
        body = body.substring(NOTICE_PREFIX.length());
        int colon = body.indexOf(": ");
        if (colon > 0 && colon <= 30) return new String[] {body.substring(0, colon), body.substring(colon + 2), null};
        return new String[] {"알림", body, null};
    }

    private void expire() {
        if (hovered()) hideTimer.restart(); // 읽는 동안에는 닫지 않습니다.
        else dismiss();
    }

    private boolean hovered() {
        return !GraphicsEnvironment.isHeadless() && isShowing() && getMousePosition(true) != null;
    }

    private boolean anchorVisible(JRootPane root) {
        for (Component part = anchor; part != null && part != root; part = part.getParent()) {
            if (!part.isVisible()) return false;
        }
        return anchor.getWidth() > 0 && anchor.getHeight() > 0;
    }

    /** 시계 오른쪽 끝에 맞춰 바로 아래에 두고, 창 밖으로 나가지 않게 합니다. */
    private void place() {
        if (host == null) return;
        Dimension size = getPreferredSize();
        Point below = SwingUtilities.convertPoint(anchor, anchor.getWidth(), anchor.getHeight() + GAP, host);
        int x = Math.max(MARGIN, Math.min(below.x - size.width, host.getWidth() - size.width - MARGIN));
        int y = Math.max(MARGIN, Math.min(below.y, host.getHeight() - size.height - MARGIN));
        Rectangle previous = getBounds();
        setBounds(x, y, size.width, size.height);
        validate();
        host.repaint(previous);
        repaint();
    }

    @Override protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int width = getWidth() - 1;
            int height = getHeight() - 1 - SHADOW;
            g.setColor(new Color(23, 35, 59, 30));
            g.fillRoundRect(1, SHADOW, width, height, 14, 14);
            g.setColor(Color.WHITE);
            g.fillRoundRect(0, 0, width, height, 14, 14);
            g.setColor(Theme.LINE);
            g.drawRoundRect(0, 0, width, height, 14, 14);
            g.setColor(accent);
            g.fillRoundRect(0, 0, 5, height + 1, 5, 5);
        } finally {
            g.dispose();
        }
    }
}
