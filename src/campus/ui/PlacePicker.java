package campus.ui;

import campus.map.CampusMap;
import campus.map.CampusMap.Building;
import campus.model.PlannerModel;
import campus.places.PlaceService;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JTextField;

/** Known campus names resolve to a building; other typed places stay as text. */
public final class PlacePicker extends JComboBox<Building> {
    public record Selection(String buildingId, String customPlace) { }
    private final campus.places.PlaceSearchService placeSearch;

    public PlacePicker(CampusMap map, PlannerModel model, JTextField query, Building initial, String customPlace) {
        this(map,model,query,initial,customPlace,new campus.places.PlaceSearchService(map,model));
    }

    public PlacePicker(CampusMap map, PlannerModel model, JTextField query, Building initial, String customPlace,
                       campus.places.PlaceSearchService placeSearch) {
        this.placeSearch=placeSearch;
        setEditable(true);
        setFont(Theme.font(13, Font.PLAIN));
        setBackground(Color.WHITE);
        setMaximumRowCount(12);
        setToolTipText("교내 건물 이름은 자동 연결됩니다. 온라인·교외 장소도 직접 입력할 수 있습니다.");
        getAccessibleContext().setAccessibleName("장소 · 선택 또는 직접 입력");
        getEditor().getEditorComponent().getAccessibleContext().setAccessibleName("장소 · 선택 또는 직접 입력");
        query.setToolTipText("입력한 이름과 일치하는 건물을 아래에서 선택하세요.");

        List<Building> choices=placeSearch.search("",false).stream().map(campus.places.PlaceSearchService.Match::building).toList();
        Set<String> names = new HashSet<>();
        Set<String> duplicates = new HashSet<>();
        for (Building building : choices) {
            if (!names.add(building.name())) duplicates.add(building.name());
        }
        setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                    boolean selected, boolean focus) {
                String text = "장소를 선택하거나 입력하세요";
                if (value instanceof Building building) {
                    text = (model.isFavorite(building.id()) ? "★ " : "") + building.name();
                    if (duplicates.contains(building.name())) text += " · " + building.id();
                } else if (value instanceof String typed && !typed.isBlank()) {
                    text = typed;
                }
                putClientProperty("html.disable", false);
                return super.getListCellRendererComponent(list,"<html>"+PlaceSearchSuggestions.highlight(text,query.getText())+"</html>",index,selected,focus);
            }
        });
        addItem(null);
        choices.forEach(this::addItem);
        setSelectedItem(customPlace.isBlank() ? initial : customPlace);
        Theme.onTextChange(query, () -> filter(query.getText()));
        new PlaceSearchSuggestions(query,text->placeSearch.search(text,false),this::setSelectedItem);
        if(getEditor().getEditorComponent() instanceof JTextField input){
            input.setName("event-place-input");new PlaceSearchSuggestions(input,text->placeSearch.search(text,false),this::setSelectedItem);
        }
    }

    private void filter(String text) {
        Object previous = getEditor().getItem();
        List<Building> matches = placeSearch.search(text, false).stream()
                .map(campus.places.PlaceSearchService.Match::building).toList();
        removeAllItems();
        addItem(null);
        matches.forEach(this::addItem);
        if (previous instanceof String typed && !typed.isBlank()) {
            setSelectedItem(typed);
        } else if (previous instanceof Building && (matches.contains(previous) || PlaceService.nameKey(text).isEmpty())) {
            setSelectedItem(previous);
        } else if (matches.size() == 1) {
            setSelectedIndex(1);
        }
    }

    public Selection selection() {
        Object selected = getEditor().getItem();
        if (selected instanceof Building building) return new Selection(building.id(), "");
        String text = Objects.toString(selected, "").strip();
        if (text.isEmpty()) throw new IllegalArgumentException("교내 장소를 선택하거나 장소를 직접 입력해 주세요.");
        List<Building> matches=placeSearch.exact(text);
        if (matches.size() == 1) return new Selection(matches.get(0).id(), "");
        if (matches.size() > 1) throw new IllegalArgumentException("같은 이름의 장소가 여러 곳입니다. 목록에서 건물을 선택해 주세요.");
        return new Selection("", text);
    }
}
