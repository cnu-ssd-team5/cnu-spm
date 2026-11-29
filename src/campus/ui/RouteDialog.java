package campus.ui;

import java.awt.*;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import campus.map.CampusMap;
import campus.map.CampusMap.Building;
import campus.map.RouteService;
import campus.map.RouteService.Route;
import campus.model.PlannerModel;
import campus.places.PlaceService;

final class RouteDialog extends JDialog {
    record Result(Building from, Building to, Route route) { }

    private final RouteService routes;
    private final PlacePicker from;
    private final PlacePicker to;
    private final JLabel error = Theme.label(" ", 12, Theme.WARNING);
    private Result result;

    static Result open(JFrame owner, CampusMap data, RouteService routes, PlannerModel model, Building initial, Building destination) {
        RouteDialog dialog = new RouteDialog(owner, data, routes, model, initial, destination);
        dialog.setVisible(true);
        return dialog.result;
    }

    static Result open(JFrame owner,CampusMap data,RouteService routes,PlannerModel model,Building initial,Building destination,
                       campus.places.PlaceSearchService placeSearch){
        RouteDialog dialog=new RouteDialog(owner,data,routes,model,initial,destination,placeSearch);dialog.setVisible(true);return dialog.result;
    }

    private RouteDialog(JFrame owner, CampusMap data, RouteService routes, PlannerModel model, Building initial, Building destination) {
        this(owner,data,routes,model,initial,destination,new campus.places.PlaceSearchService(data,model));
    }

    private RouteDialog(JFrame owner,CampusMap data,RouteService routes,PlannerModel model,Building initial,Building destination,
                        campus.places.PlaceSearchService placeSearch){
        super(owner, "건물 간 최단거리 찾기", true);
        this.routes = routes;
        from = new PlacePicker(data,model,placeSearch);
        to = new PlacePicker(data,model,placeSearch);
        from.query.setName("route-from-search");to.query.setName("route-to-search");
        from.select(initial);
        to.select(destination);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        JPanel content = new JPanel(new BorderLayout(0, 16));
        content.setBackground(Color.WHITE);
        content.setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));
        JPanel heading = Theme.transparent(new GridLayout(2, 1, 0, 8));
        heading.add(Theme.heading("건물 사이의 길을 찾아보세요", 20));
        heading.add(Theme.label("출발지와 도착지를 선택하면 거리와 도보 경로를 보여줍니다.", 12, Theme.MUTED));
        content.add(heading, BorderLayout.NORTH);

        JPanel fields = Theme.transparent(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(0, 0, 8, 0);
        c.gridy = 0;
        fields.add(Theme.heading("출발 건물", 13), c);
        c.gridy++;
        fields.add(from, c);
        c.gridy++;
        c.insets = new Insets(4, 0, 16, 0);
        fields.add(Theme.button("출발 / 도착 바꾸기", false, this::swap), c);
        c.gridy++;
        c.insets = new Insets(0, 0, 8, 0);
        fields.add(Theme.heading("도착 건물", 13), c);
        c.gridy++;
        fields.add(to, c);
        content.add(fields, BorderLayout.CENTER);

        JPanel south = Theme.transparent(new BorderLayout(0, 8));
        south.add(error, BorderLayout.NORTH);
        JPanel buttons = Theme.transparent(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.add(Theme.button("취소", false, this::dispose));
        JButton search = Theme.button("최단거리 찾기", true, this::findRoute);
        buttons.add(search);
        south.add(buttons, BorderLayout.CENTER);
        content.add(south, BorderLayout.SOUTH);
        setContentPane(content);
        getRootPane().setDefaultButton(search);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke("ESCAPE"),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        pack();
        setSize(560, Math.max(470, getHeight()));
        setMinimumSize(new Dimension(500, 450));
        setLocationRelativeTo(owner);
    }

    private void swap() {
        Building before = from.selected();
        from.select(to.selected());
        to.select(before);
    }

    private void findRoute() {
        Building source = from.selected();
        Building destination = to.selected();
        if (source == null || destination == null) {
            error.setText("출발 건물과 도착 건물을 모두 선택해 주세요.");
            return;
        }
        result = new Result(source, destination, routes.route(source, destination));
        dispose();
    }

    private static final class PlacePicker extends JPanel {
        private final JTextField query = new JTextField();
        private final JComboBox<Building> choices = new JComboBox<>();
        private final List<Building> buildings;
        private final campus.places.PlaceSearchService placeSearch;

        PlacePicker(CampusMap data, PlannerModel model) {
            this(data,model,new campus.places.PlaceSearchService(data,model));
        }

        PlacePicker(CampusMap data,PlannerModel model,campus.places.PlaceSearchService placeSearch){
            super(new BorderLayout(0, 8));
            this.placeSearch=placeSearch;
            setOpaque(false);
            Theme.field(query);
            query.setToolTipText("건물 이름을 입력하고 아래 목록에서 선택하세요.");
            choices.setFont(Theme.font(13, Font.PLAIN));
            choices.setBackground(Color.WHITE);
            choices.setMaximumRowCount(10);
            buildings=placeSearch.search("",false).stream().map(campus.places.PlaceSearchService.Match::building).toList();
            Set<String> duplicateNames = new HashSet<>();
            Set<String> seenNames = new HashSet<>();
            for (Building building : buildings) {
                if (!seenNames.add(building.name())) duplicateNames.add(building.name());
            }
            choices.setRenderer(new DefaultListCellRenderer() {
                @Override public Component getListCellRendererComponent(JList<?> list, Object value,
                        int index, boolean selected, boolean focus) {
                    String text = "건물을 선택하세요";
                    if (value instanceof Building building) {
                        text = (model.isFavorite(building.id()) ? "★ " : "") + building.name();
                        if (duplicateNames.contains(building.name())) text += " · " + building.id();
                    }
                    return super.getListCellRendererComponent(list,"<html>"+PlaceSearchSuggestions.highlight(text,query.getText())+"</html>",index,selected,focus);
                }
            });
            refresh();
            query.getDocument().addDocumentListener(new DocumentListener() {
                public void insertUpdate(DocumentEvent e) { refresh(); }
                public void removeUpdate(DocumentEvent e) { refresh(); }
                public void changedUpdate(DocumentEvent e) { refresh(); }
            });
            new PlaceSearchSuggestions(query,text->placeSearch.search(text,false),building->choices.setSelectedItem(building));
            add(query, BorderLayout.NORTH);
            add(choices, BorderLayout.CENTER);
        }

        Building selected() {
            return (Building) choices.getSelectedItem();
        }

        void select(Building building) {
            query.setText("");
            // 지도에서 직접 고른 이름없는 건물도 기존 경로의 출발·도착지로는 보존한다.
            if (building != null && !buildings.contains(building)) choices.addItem(building);
            choices.setSelectedItem(building);
        }

        private void refresh() {
            Building previous = selected();
            String filter = PlaceService.nameKey(query.getText());
            choices.removeAllItems();
            choices.addItem(null);
            placeSearch.search(query.getText(),false).stream().map(campus.places.PlaceSearchService.Match::building).forEach(choices::addItem);
            if (previous != null && (filter.isEmpty()||placeSearch.matchesName(previous,query.getText()))) {
                if (!buildings.contains(previous)) choices.addItem(previous);
                choices.setSelectedItem(previous);
            } else if (choices.getItemCount() == 2) {
                choices.setSelectedIndex(1);
            }
        }
    }
}
