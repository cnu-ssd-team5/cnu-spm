package campus.ui;

import campus.model.PlannerModel.TaskColor;
import java.awt.*;
import java.util.EnumMap;
import javax.swing.*;

/** 이름·선택 표시와 키보드 포커스를 갖춘 여덟 가지 색상 버튼. */
public final class TaskColorPicker extends JPanel {
    private final EnumMap<TaskColor, JToggleButton> choices = new EnumMap<>(TaskColor.class);

    public TaskColorPicker(TaskColor initial) {
        super(new GridLayout(1, 8, 8, 0));
        setName("task-color-picker");
        setOpaque(false);
        getAccessibleContext().setAccessibleName("목표 색상");
        ButtonGroup group = new ButtonGroup();
        for (TaskColor color : TaskColor.values()) {
            JToggleButton button = new JToggleButton() {
                @Override protected void paintComponent(Graphics graphics) {
                    Graphics2D g = (Graphics2D) graphics.create();
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    int x = (getWidth() - 32) / 2, y = (getHeight() - 32) / 2;
                    g.setColor(new Color(color.rgb()));
                    g.fillRoundRect(x + 4, y + 4, 24, 24, 8, 8);
                    if (isSelected() || isFocusOwner()) {
                        g.setColor(isSelected() ? Theme.BLUE : Theme.MUTED);
                        g.setStroke(new BasicStroke(isSelected() ? 2 : 1));
                        g.drawRoundRect(x + 1, y + 1, 30, 30, 10, 10);
                    }
                    if (isSelected()) {
                        g.setColor(Theme.INK);
                        g.setStroke(new BasicStroke(2));
                        g.drawLine(x + 11, y + 16, x + 15, y + 20);
                        g.drawLine(x + 15, y + 20, x + 22, y + 12);
                    }
                    g.dispose();
                }
            };
            button.setName("task-color:" + color.name());
            button.setToolTipText(color.toString());
            button.getAccessibleContext().setAccessibleName(color + " 색상");
            button.setPreferredSize(new Dimension(32, 32));
            button.setContentAreaFilled(false);
            button.setBorderPainted(false);
            button.setFocusPainted(false);
            group.add(button);
            choices.put(color, button);
            add(button);
        }
        choices.get(initial).setSelected(true);
    }

    public TaskColor selectedColor() {
        return choices.entrySet().stream().filter(item -> item.getValue().isSelected()).findFirst().orElseThrow().getKey();
    }
}
